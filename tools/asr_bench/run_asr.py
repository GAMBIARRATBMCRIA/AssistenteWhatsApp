"""Executa UM modelo sobre o corpus (mesmos arquivos 16 kHz para todos) e grava hipóteses + métricas do processo.

Uso: python -I run_asr.py <modelo> <corpus.tsv> <pasta_modelos.json> <saida_dir> [--passes N] [--threads T]
Cada modelo roda num processo próprio, para o pico de memória (peak working set no Windows) ser só dele.

Adaptadores (isolados; não tocam o app):
  nemo-pt          sherpa-onnx OfflineRecognizer, NeMo CTC int8 (= produção, mesmo arquivo md5)
  parakeet-v3      sherpa-onnx OfflineRecognizer, nemo_transducer (TDT 0.6B v3 multilíngue oficial, int8), greedy
  parakeet-ptbr    idem, fine-tune pt-BR da comunidade (referência; não é o v3 oficial)
  kroko-pt         sherpa-onnx OnlineRecognizer (Zipformer2 streaming), greedy, 2 s de silêncio no fim para esvaziar
  whisper-<s>-sherpa  sherpa-onnx Whisper int8 (configuração da avaliação anterior, TD-04)
  whispercpp-<s>   whisper.cpp (whisper-cli, GGML q8_0), -l pt, beam padrão do CLI; um processo por arquivo
"""
import csv, json, os, re, subprocess, sys, time
import numpy as np, soundfile as sf, psutil

args = sys.argv[1:]
def opt(name, default):
    if name in args:
        k = args.index(name); v = args[k + 1]; del args[k:k + 2]; return v
    return default
PASSES = int(opt("--passes", "1"))
THREADS = int(opt("--threads", "4"))
model, corpus, paths_json, out_dir = args[:4]
P = json.load(open(paths_json, encoding="utf-8"))
os.makedirs(out_dir, exist_ok=True)
proc = psutil.Process()
CPP_PEAK = [0.0]

def mem_mb():
    mi = proc.memory_info()
    return mi.rss / 2**20, getattr(mi, "peak_wset", mi.rss) / 2**20


def build():
    import sherpa_onnx as so
    if model == "nemo-pt":
        d = P["nemo-pt"]
        return "off", so.OfflineRecognizer.from_nemo_ctc(model=f"{d}/model.int8.onnx", tokens=f"{d}/tokens.txt", num_threads=THREADS)
    if model in ("parakeet-v3-beam", "parakeet-v3-hot", "parakeet-ptbr-beam", "parakeet-ptbr-hot"):
        # Viés contextual (hotwords) = nomes da agenda de teste A + apelidos; modified_beam_search (exige bpe.vocab).
        # O fine-tune pt-BR usa o MESMO tokens.txt do v3 (byte a byte) → usa o bpe.vocab do v3.
        d = P["parakeet-ptbr" if "ptbr" in model else "parakeet-v3"]
        kw = dict(decoding_method="modified_beam_search", max_active_paths=4)
        if model.endswith("hot"):
            kw.update(hotwords_file=P["hotwords"], hotwords_score=float(os.environ.get("HOT_SCORE", "1.5")),
                      modeling_unit="bpe", bpe_vocab=f"{P['parakeet-v3']}/bpe.vocab")
        return "off", so.OfflineRecognizer.from_transducer(
            encoder=f"{d}/encoder.int8.onnx", decoder=f"{d}/decoder.int8.onnx", joiner=f"{d}/joiner.int8.onnx",
            tokens=f"{d}/tokens.txt", model_type="nemo_transducer", num_threads=THREADS, **kw)
    if model in ("parakeet-v3", "parakeet-ptbr"):
        d = P[model]
        return "off", so.OfflineRecognizer.from_transducer(
            encoder=f"{d}/encoder.int8.onnx", decoder=f"{d}/decoder.int8.onnx", joiner=f"{d}/joiner.int8.onnx",
            tokens=f"{d}/tokens.txt", model_type="nemo_transducer", num_threads=THREADS)
    if model == "kroko-pt":
        d = P[model]
        return "on", so.OnlineRecognizer.from_transducer(
            tokens=f"{d}/tokens.txt", encoder=f"{d}/encoder.onnx", decoder=f"{d}/decoder.onnx", joiner=f"{d}/joiner.onnx",
            num_threads=THREADS, sample_rate=16000, feature_dim=80)
    m = re.fullmatch(r"whisper-(base|small)-sherpa", model)
    if m:
        s, d = m.group(1), P[f"whisper-{m.group(1)}-sherpa"]
        return "off", so.OfflineRecognizer.from_whisper(
            encoder=f"{d}/{s}-encoder.int8.onnx", decoder=f"{d}/{s}-decoder.int8.onnx", tokens=f"{d}/{s}-tokens.txt",
            language="pt", task="transcribe", num_threads=THREADS)
    m = re.fullmatch(r"whispercpp-(base|small)", model)
    if m:
        return "cpp", (P["whispercpp-cli"], P[f"whispercpp-{m.group(1)}"])
    raise SystemExit("modelo desconhecido: " + model)


def decode(kind, rec, wav):
    if kind == "cpp":
        cli, ggml = rec
        t0 = time.perf_counter()
        pr = subprocess.Popen([cli, "-m", ggml, "-f", wav, "-l", "pt", "-t", str(THREADS), "-nt"],
                              stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        child = psutil.Process(pr.pid)
        import threading
        def poll():
            while pr.poll() is None:
                try:
                    mi = child.memory_info(); CPP_PEAK[0] = max(CPP_PEAK[0], getattr(mi, "peak_wset", mi.rss) / 2**20)
                except psutil.Error:
                    break
                time.sleep(0.02)
        th = threading.Thread(target=poll); th.start()
        so_, se_ = pr.communicate(); th.join()
        wall = (time.perf_counter() - t0) * 1000
        stdout, stderr = so_.decode("utf-8", "replace"), se_.decode("utf-8", "replace")
        txt = " ".join(l.strip() for l in stdout.splitlines() if l.strip())
        tot = re.search(r"total time\s*=\s*([\d.]+) ms", stderr)
        load = re.search(r"load time\s*=\s*([\d.]+) ms", stderr)
        # Latência = tempo total do whisper menos o carregamento do modelo (o app manteria o modelo carregado).
        ms = (float(tot.group(1)) - float(load.group(1))) if tot and load else wall
        return txt, ms, float(load.group(1)) if load else None
    a, sr = sf.read(wav, dtype="float32")
    t0 = time.perf_counter()
    if kind == "off":
        s = rec.create_stream(); s.accept_waveform(sr, a); rec.decode_stream(s); txt = s.result.text
    else:
        s = rec.create_stream(); s.accept_waveform(sr, a)
        s.accept_waveform(sr, np.zeros(int(2.0 * sr), dtype="float32")); s.input_finished()
        while rec.is_ready(s): rec.decode_stream(s)
        txt = rec.get_result(s)
    return txt.strip(), (time.perf_counter() - t0) * 1000, None


def main():
    rows = list(csv.DictReader(open(corpus, encoding="utf-8"), delimiter="\t"))
    rss0, _ = mem_mb()
    t0 = time.perf_counter()
    kind, rec = build()
    load_ms = (time.perf_counter() - t0) * 1000
    rss_loaded, _ = mem_mb()
    cpp_loads = []
    # Aquecimento (não contado), como no VoiceBench do app.
    decode(kind, rec, rows[0]["wav"])
    out = open(os.path.join(out_dir, f"hyp_{model}.tsv"), "w", encoding="utf-8", newline="")
    wr = csv.writer(out, delimiter="\t", lineterminator="\n")
    wr.writerow(["modelo", "passada", "id", "ms", "dur_s", "hip"])
    first = {}; changed = 0; lat = {p: [] for p in range(PASSES)}
    for p in range(PASSES):
        sel = rows if p == 0 else [r for r in rows if r["conjunto"].startswith("real")]
        for r in sel:
            hyp, ms, cl = decode(kind, rec, r["wav"])
            if cl is not None: cpp_loads.append(cl)
            dur = sf.info(r["wav"]).duration
            wr.writerow([model, p + 1, r["id"], f"{ms:.0f}", f"{dur:.2f}", hyp])
            lat[p].append(ms)
            if p == 0: first[r["id"]] = hyp
            elif first.get(r["id"]) != hyp: changed += 1
        out.flush()
    rss_end, peak = mem_mb()
    del rec
    rss_after_release, _ = mem_mb()
    if kind == "cpp":
        load_ms = float(np.median(cpp_loads)) if cpp_loads else load_ms
    summary = dict(modelo=model, threads=THREADS, carga_ms=round(load_ms), rss_inicial_mb=round(rss0),
                   rss_carregado_mb=round(rss_loaded), rss_fim_mb=round(rss_end), pico_wset_mb=round(peak),
                   rss_apos_liberar_mb=round(rss_after_release), passadas=PASSES, saidas_diferentes_entre_passadas=changed,
                   lat_media_passada=[round(float(np.mean(v))) for v in lat.values() if v],
                   pico_filho_whispercpp_mb=round(CPP_PEAK[0]) if kind == "cpp" else None)
    json.dump(summary, open(os.path.join(out_dir, f"sum_{model}.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print(json.dumps(summary, ensure_ascii=False))


main()
