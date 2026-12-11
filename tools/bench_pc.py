"""Benchmark de ASR no PC (PHASE_08 item 2): mesmo corpus, mesma normalização, WER por arquivo.
Uso: python -I bench_pc.py <pasta_corpus> <pasta_modelos> <saida.tsv> [modelo ...] [--hotwords arquivo]
Tempo medido aqui é do PC (só para comparar modelos entre si).
"""
import sys, time, unicodedata, re, glob, os
import numpy as np, soundfile as sf, sherpa_onnx

def norm(s):
    s = unicodedata.normalize("NFD", s.lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    return [w for w in (re.sub(r"[^a-z0-9]", "", t) for t in s.split()) if w]

def wer(ref, hyp):
    r, h = norm(ref), norm(hyp)
    d = list(range(len(h) + 1))
    for i in range(1, len(r) + 1):
        prev, d[0] = d[0], i
        for j in range(1, len(h) + 1):
            cur = min(d[j] + 1, d[j - 1] + 1, prev + (r[i - 1] != h[j - 1]))
            prev, d[j] = d[j], cur
    return d[len(h)], len(r)

def build(name, mdir, hotwords):
    t = 4
    if name == "nemo-pt":
        return "off", sherpa_onnx.OfflineRecognizer.from_nemo_ctc(model=f"{mdir}/nemo-pt/model.int8.onnx", tokens=f"{mdir}/nemo-pt/tokens.txt", num_threads=t)
    if name.startswith("parakeet"):
        kw = dict(decoding_method="modified_beam_search", hotwords_file=hotwords, hotwords_score=2.0) if hotwords else {}
        return "off", sherpa_onnx.OfflineRecognizer.from_transducer(
            encoder=f"{mdir}/parakeet-ptbr/encoder.int8.onnx", decoder=f"{mdir}/parakeet-ptbr/decoder.int8.onnx",
            joiner=f"{mdir}/parakeet-ptbr/joiner.int8.onnx", tokens=f"{mdir}/parakeet-ptbr/tokens.txt",
            model_type="nemo_transducer", num_threads=t, **kw)
    if name.startswith("kroko"):
        kw = dict(decoding_method="modified_beam_search", hotwords_file=hotwords, hotwords_score=2.0) if hotwords else {}
        return "on", sherpa_onnx.OnlineRecognizer.from_transducer(
            tokens=f"{mdir}/kroko-pt/tokens.txt", encoder=f"{mdir}/kroko-pt/encoder.onnx",
            decoder=f"{mdir}/kroko-pt/decoder.onnx", joiner=f"{mdir}/kroko-pt/joiner.onnx", num_threads=t, **kw)
    raise SystemExit("modelo desconhecido: " + name)

def decode(kind, rec, wav):
    a, sr = sf.read(wav, dtype="float32")
    t0 = time.perf_counter()
    if kind == "off":
        s = rec.create_stream(); s.accept_waveform(sr, a); rec.decode_stream(s); txt = s.result.text
    else:
        s = rec.create_stream(); s.accept_waveform(sr, a)
        s.accept_waveform(sr, np.zeros(int(float(os.environ.get("TAIL_S", "0.66")) * sr), dtype="float32")); s.input_finished()
        while rec.is_ready(s): rec.decode_stream(s)
        txt = rec.get_result(s)
    return txt.strip(), (time.perf_counter() - t0) * 1000, len(a) / sr

def main():
    args = sys.argv[1:]
    hot = None
    if "--hotwords" in args:
        k = args.index("--hotwords"); hot = args[k + 1]; del args[k:k + 2]
    corpus, mdir, out, names = args[0], args[1], args[2], args[3:]
    wavs = sorted(glob.glob(os.path.join(corpus, "cmd_*.wav")) + glob.glob(os.path.join(corpus, "dit_*.wav")))
    with open(out, "w", encoding="utf-8") as f:
        f.write("modelo\tarquivo\tdur_s\tms\terros\tpalavras\tref\thip\n")
        for n in names:
            kind, rec = build(n, mdir, hot)
            tot = {"cmd": [0, 0, 0.0], "dit": [0, 0, 0.0]}
            for w in wavs:
                ref = open(w[:-4] + ".txt", encoding="utf-8").read().strip()
                hyp, ms, dur = decode(kind, rec, w)
                e, nw = wer(ref, hyp)
                g = tot[os.path.basename(w)[:3]]; g[0] += e; g[1] += nw; g[2] += ms
                f.write(f"{n}\t{os.path.basename(w)}\t{dur:.1f}\t{ms:.0f}\t{e}\t{nw}\t{ref}\t{hyp}\n")
            for g, (e, nw, ms) in tot.items():
                print(f"{n}{' +hotwords' if hot else ''}\t{g}\tWER={100 * e / max(nw, 1):.1f}% ({e}/{nw})\tdecod. total PC={ms:.0f} ms")

main()
