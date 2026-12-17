"""Pontua o experimento: junta hipóteses (run_asr.py) + NLU real (AsrBenchNluHarness) e gera o CSV por gravação e modelo.

Uso:
  python -I score.py prep  <corpus.tsv> <exp_out> <app/build/asr_bench/nlu_in.tsv>
  (rodar: ./gradlew :app:testDebugUnitTest --tests '*AsrBenchNluHarness*')
  python -I score.py final <corpus.tsv> <exp_out> <app/build/asr_bench/nlu_out.tsv> <ASR_BENCHMARK_RESULTS.csv> [<origem>]

Expectativa: sint_dev/real_final = rótulos do manifest.tsv; real_dev = NLU aplicado à frase de referência
(mede o quanto o ASR preserva o que o NLU entenderia; os rótulos antigos têm lacunas).
"""
import csv, glob, json, os, re, sys, unicodedata
from collections import defaultdict
import numpy as np

FILLERS = {"e", "eh", "ah", "ha", "hum", "hm", "ahn", "an"}
NUM = {"0": "zero", "1": "um", "2": "dois", "3": "tres", "4": "quatro", "5": "cinco", "6": "seis", "7": "sete", "8": "oito",
       "9": "nove", "10": "dez", "11": "onze", "12": "doze", "15": "quinze", "20": "vinte", "30": "trinta"}


def toks(s, accents=False):
    s = s.lower()
    if not accents:
        s = "".join(c for c in unicodedata.normalize("NFD", s) if unicodedata.category(c) != "Mn")
    out = []
    for t in re.split(r"\s+", s):
        t = re.sub(r"[^\w]", "", t)
        if t:
            out.append(NUM.get(t, t))
    return out


def edits(r, h):
    d = list(range(len(h) + 1))
    for i in range(1, len(r) + 1):
        prev, d[0] = d[0], i
        for j in range(1, len(h) + 1):
            cur = min(d[j] + 1, d[j - 1] + 1, prev + (r[i - 1] != h[j - 1]))
            prev, d[j] = d[j], cur
    return d[len(h)]


def wer_pair(ref, hyp, hesit):
    r, h = toks(ref), toks(hyp)
    if hesit:  # hesitação sintetizada ("É... manda um ...") — o "é" inicial não faz parte do comando
        while h and h[0] in FILLERS and not (r and r[0] == h[0]):
            h = h[1:]
    return edits(r, h), len(r)


def load_corpus(p):
    return list(csv.DictReader(open(p, encoding="utf-8"), delimiter="\t"))


def load_hyps(exp_out):
    hy = {}
    for f in glob.glob(os.path.join(exp_out, "hyp_*.tsv")):
        for r in csv.DictReader(open(f, encoding="utf-8"), delimiter="\t"):
            hy[(r["modelo"], r["passada"], r["id"])] = r
    return hy


def prep(corpus, exp_out, nlu_in):
    rows = load_corpus(corpus); by = {r["id"]: r for r in rows}
    os.makedirs(os.path.dirname(nlu_in), exist_ok=True)
    with open(nlu_in, "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, delimiter="\t", lineterminator="\n")
        w.writerow(["chave", "agenda", "modo", "texto"])
        for r in rows:
            w.writerow([f"ref|{r['id']}", r["agenda"], r["modo"], r["ref"]])
        for (m, p, i), h in sorted(load_hyps(exp_out).items()):
            if p == "1" and i in by:
                c = by[i]; w.writerow([f"{m}|{i}", c["agenda"], c["modo"], h["hip"].replace("\t", " ")])


def contact_class(exp, n):
    """Classe do destinatário após a regra de decisão do diálogo."""
    dec, top, sec = n["decisao"], n["top_id"], n["segundo_id"]
    if exp.startswith("ASK"):
        allowed = set(exp.split(":")[1].split(",")) if ":" in exp else set()
        if dec == "ONE":
            return "ERRADO_DIRETO"  # escolheu sozinho onde devia perguntar
        if allowed and dec == "AMBIG" and {top, sec} == allowed:
            return "certo_pergunta"
        return "certo_pergunta" if not allowed else "pergunta_incompleta"
    if dec in ("NOTFOUND", "NOCONTACT"):
        return "nao_achou"
    if dec == "ONE":
        return "certo_direto" if top == exp else "ERRADO_DIRETO"
    if dec == "UNCERTAIN":
        return "certo_confirma" if top == exp else "errado_confirma"
    if dec == "AMBIG":
        return "certo_confirma" if exp in (top, sec) else "errado_confirma"
    return "?"


def final(corpus, exp_out, nlu_out, csv_out, origem="PC"):
    rows = load_corpus(corpus)
    nlu = {r["chave"]: r for r in csv.DictReader(open(nlu_out, encoding="utf-8"), delimiter="\t")}
    hyps = load_hyps(exp_out)
    models = sorted({m for (m, _, _) in hyps})
    sums = {}
    for f in glob.glob(os.path.join(exp_out, "sum_*.json")):
        s = json.load(open(f, encoding="utf-8")); sums[s["modelo"]] = s
    cols = ["origem", "modelo", "id", "conjunto", "voz", "condicao", "dur_s", "latencia_ms", "ref", "hip", "erros", "palavras",
            "nomes_esperados", "nomes_certos_sem_acento", "nomes_certos_grafia_exata", "intent_esperada", "intent_hip", "intent_ok",
            "contato_esperado", "decisao", "contato_top", "contato_score", "classe_contato", "ordinal_ok", "corpo_ok", "comando_completo_ok",
            "saida_igual_na_2a_passada"]
    agg = defaultdict(lambda: defaultdict(list))
    with open(csv_out, "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, lineterminator="\n"); w.writerow(cols)
        for m in models:
            for r in rows:
                h = hyps.get((m, "1", r["id"]))
                if not h:
                    continue
                n = nlu[f"{m}|{r['id']}"]; nref = nlu[f"ref|{r['id']}"]
                e, nw = wer_pair(r["ref"], h["hip"], r["condicao"] == "hesitacao")
                names = [x for x in r["nomes"].split("|") if x and x != "-"]
                ht_loose, ht_exact = set(toks(h["hip"])), set(toks(h["hip"], accents=True))
                n_loose = sum(1 for x in names if all(t in ht_loose for t in toks(x)))
                n_exact = sum(1 for x in names if all(t in ht_exact for t in toks(x, accents=True)))
                if r["conjunto"] == "real_dev":
                    if r["modo"] == "DICT":
                        exp_int, exp_ct, exp_ord, exp_body = "-", "-", "-", "-"
                    else:
                        exp_int, exp_ord = nref["intent"], nref["ordinal"]
                        exp_ct = nref["top_id"] if nref["decisao"] in ("ONE", "UNCERTAIN") else "-"
                        exp_body = nref["corpo"]
                else:
                    exp_int, exp_ct, exp_ord, exp_body = r["intent"], r["contato"], r["ordinal"], r["corpo"]
                    if r["id"].startswith("sint_h01") or "_h01" in r["id"]:
                        exp_int, exp_ct = "-", "-"  # correção "Não, X" é do DialogManager, não do NLU
                int_ok = "" if exp_int == "-" else str(n["intent"] == exp_int)
                cls = "" if exp_ct == "-" else contact_class(exp_ct, n)
                ord_ok = "" if exp_ord == "-" else str(n["ordinal"] == exp_ord)
                body_ok = "" if exp_body == "-" else str(n["corpo"] != "-" and edits(toks(exp_body), toks(n["corpo"])) == 0)
                complete = ""
                if exp_int != "-":
                    complete = str(int_ok == "True" and (cls in ("", "certo_direto", "certo_confirma", "certo_pergunta"))
                                   and ord_ok in ("", "True") and body_ok in ("", "True"))
                h2 = hyps.get((m, "2", r["id"]))
                same2 = "" if not h2 else str(h2["hip"] == h["hip"])
                w.writerow([origem, m, r["id"], r["conjunto"], r["voz"], r["condicao"], h["dur_s"], h["ms"], r["ref"], h["hip"], e, nw,
                            len(names), n_loose, n_exact, exp_int, n["intent"], int_ok, exp_ct, n["decisao"], n["top_id"], n["contato_score"] if "contato_score" in n else n["top_score"],
                            cls, ord_ok, body_ok, complete, same2])
                for key in (r["conjunto"], r["conjunto"] + "/" + r["condicao"] if r["conjunto"] == "sint_dev" else None, "todos"):
                    if key is None:
                        continue
                    a = agg[(m, key)]
                    a["e"].append(e); a["nw"].append(nw); a["ms"].append(float(h["ms"])); a["dur"].append(float(h["dur_s"]))
                    a["names"].append(len(names)); a["nl"].append(n_loose); a["ne"].append(n_exact)
                    if int_ok: a["int"].append(int_ok == "True")
                    if cls: a["cls"].append(cls)
                    if complete: a["cmp"].append(complete == "True")
                    if same2: a["same2"].append(same2 == "True")
    # resumo
    out = []
    for (m, key), a in sorted(agg.items()):
        ms = np.array(a["ms"]); cl = a["cls"]
        ok = sum(c in ("certo_direto", "certo_confirma", "certo_pergunta") for c in cl)
        out.append(dict(modelo=m, conjunto=key, n=len(a["e"]), wer=round(100 * sum(a["e"]) / max(1, sum(a["nw"])), 1),
                        nomes=f"{sum(a['nl'])}/{sum(a['names'])}", nomes_grafia=f"{sum(a['ne'])}/{sum(a['names'])}",
                        contato_ok=f"{ok}/{len(cl)}", errado_direto=sum(c == "ERRADO_DIRETO" for c in cl),
                        errado_confirma=sum(c == "errado_confirma" for c in cl), nao_achou=sum(c == "nao_achou" for c in cl),
                        intent=f"{sum(a['int'])}/{len(a['int'])}", completo=f"{sum(a['cmp'])}/{len(a['cmp'])}",
                        lat_media=round(float(ms.mean())), p50=round(float(np.percentile(ms, 50))), p95=round(float(np.percentile(ms, 95))),
                        rtf=round(float((ms / 1000 / np.array(a["dur"])).mean()), 3),
                        estavel_2a=f"{sum(a['same2'])}/{len(a['same2'])}" if a["same2"] else ""))
    json.dump(dict(resumo=out, processos=sums), open(csv_out[:-4] + "_resumo.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    keys = list(out[0].keys())
    print("\t".join(keys))
    for o in out:
        print("\t".join(str(o[k]) for k in keys))


if __name__ == "__main__":
    cmd = sys.argv[1]
    if cmd == "prep":
        prep(*sys.argv[2:5])
    else:
        final(*sys.argv[2:7])
