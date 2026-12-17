"""Monta o corpus do experimento ASR (ASR_TEST_CORPUS.md).

Uso: python -I build_corpus.py <pasta_bench_real> <pasta_modelos_tts> <saida>
  <pasta_bench_real>: gravações reais (cmd_XX/dit_XX/nom_XX .wav + .txt), como em files/bench do aparelho.
  <pasta_modelos_tts>: contém tts-*/ (Piper) e espeak-ng-data/.
Saída: <saida>/wav/*.wav (16 kHz mono PCM16) e <saida>/corpus.tsv.

Conjuntos:
  real_dev   gravações reais já usadas em avaliações anteriores (TD-04, PHASE_08 inc. 2) → NÃO são independentes.
  sint_dev   frases do manifest.tsv sintetizadas com vozes Piper (só experimentação; voz sintética ≠ voz humana).
  real_final gravações reais novas (nom_XX), reservadas para a avaliação final; nunca usadas para ajustar nada.
"""
import csv, glob, os, sys
import numpy as np, soundfile as sf
from scipy.signal import resample_poly

HERE = os.path.dirname(os.path.abspath(__file__))
RATE = 16000
CONDITIONS = ["lenta", "baixa", "hesitacao"]  # além de "normal", uma por voz em rodízio


def read_tsv(path):
    with open(path, encoding="utf-8") as f:
        return [l.rstrip("\n").split("\t") for l in f if l.strip() and not l.startswith("#")]


def golden_labels():
    """Rótulos das gravações reais antigas = corpus dourado do NLU (mesma frase)."""
    lab = {}
    for row in read_tsv(os.path.join(HERE, "..", "..", "app", "src", "test", "resources", "nlu", "golden_intents.tsv")):
        mode, text, intent, contact, ordinal, body = (row + ["-"] * 6)[:6]
        lab.setdefault(text.strip().lower().rstrip(".?!"), (mode, intent, contact, ordinal, body))
    return lab


def to16k(x, sr):
    if x.ndim > 1:
        x = x.mean(axis=1)
    if sr != RATE:
        d = np.gcd(sr, RATE)
        x = resample_poly(x, RATE // d, sr // d)
    return x.astype(np.float32)


def hesitate(text):
    w = text.split()
    k = max(1, len(w) // 2)
    return "É... " + " ".join(w[:k]) + "... " + " ".join(w[k:])


def main():
    real_dir, tts_dir, out = sys.argv[1:4]
    os.makedirs(os.path.join(out, "wav"), exist_ok=True)
    rng = np.random.default_rng(20261216)
    rows = []
    cols = ["id", "conjunto", "frase", "voz", "condicao", "wav", "ref", "agenda", "modo", "intent", "contato", "ordinal", "corpo", "nomes"]

    lab = golden_labels()
    manifest = {r[0]: r for r in read_tsv(os.path.join(HERE, "manifest.tsv"))}
    for w in sorted(glob.glob(os.path.join(real_dir, "*.wav"))):
        base = os.path.basename(w)[:-4]
        if not base[:4] in ("cmd_", "dit_", "nom_"):
            continue
        txt = os.path.join(real_dir, base + ".txt")
        if not os.path.exists(txt):
            continue
        ref = open(txt, encoding="utf-8").read().strip()
        a, sr = sf.read(w, dtype="float32")
        dst = os.path.join(out, "wav", f"real_{base}.wav")
        sf.write(dst, to16k(a, sr), RATE, subtype="PCM_16")
        if base.startswith("nom_"):  # nom_<id do manifest>[_<voz>]
            m = manifest[base.split("_")[1]]
            _, agenda, mode, _t, intent, contact, ordinal, body, names = m
            conj, voz = "real_final", (base.split("_")[2] if base.count("_") > 1 else "usuario")
        elif base.startswith("dit_"):
            conj, voz, agenda, mode, intent, contact, ordinal, body, names = "real_dev", "usuario", "A", "DICT", "-", "-", "-", "-", "-"
        else:
            g = lab.get(ref.lower().rstrip(".?!"))
            mode, intent, contact, ordinal, body = g if g else ("IDLE", "-", "-", "-", "-")
            conj, voz, agenda, names = "real_dev", "usuario", "A", "-"
        rows.append([f"real_{base}", conj, base, voz, "natural", dst, ref, agenda, mode, intent, contact, ordinal, body, names])

    import sherpa_onnx
    voices = sorted(d for d in glob.glob(os.path.join(tts_dir, "tts-*")) if os.path.isdir(d))
    for vi, vdir in enumerate(voices):
        vname = os.path.basename(vdir).replace("tts-", "")
        onnx = [f for f in glob.glob(os.path.join(vdir, "*.onnx"))][0]
        tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
            vits=sherpa_onnx.OfflineTtsVitsModelConfig(model=onnx, tokens=os.path.join(vdir, "tokens.txt"),
                                                       data_dir=os.path.join(tts_dir, "espeak-ng-data")),
            num_threads=4)))
        for pi, (pid, m) in enumerate(manifest.items()):
            _, agenda, mode, text, intent, contact, ordinal, body, names = m
            for cond in ["normal", CONDITIONS[(pi + vi) % len(CONDITIONS)]]:
                say = hesitate(text) if cond == "hesitacao" else text
                speed = 0.7 if cond == "lenta" else 1.0
                g = tts.generate(say, sid=0, speed=speed)
                x = to16k(np.asarray(g.samples, dtype=np.float32), g.sample_rate)
                if cond == "baixa":
                    x *= 0.1  # −20 dB
                x = np.concatenate([np.zeros(int(0.3 * RATE), np.float32), x, np.zeros(int(0.6 * RATE), np.float32)])
                x += rng.normal(0, 10 ** (-55 / 20), x.size).astype(np.float32)  # piso de ruído −55 dBFS
                sid = f"sint_{pid}_{vname}_{cond}"
                dst = os.path.join(out, "wav", sid + ".wav")
                sf.write(dst, np.clip(x, -1, 1), RATE, subtype="PCM_16")
                rows.append([sid, "sint_dev", pid, vname, cond, dst, text, agenda, mode, intent, contact, ordinal, body, names])
        print("voz", vname, "ok")

    with open(os.path.join(out, "corpus.tsv"), "w", encoding="utf-8", newline="") as f:
        wr = csv.writer(f, delimiter="\t", lineterminator="\n")
        wr.writerow(cols)
        wr.writerows(rows)
    from collections import Counter
    print(len(rows), "itens", Counter(r[1] for r in rows))


main()
