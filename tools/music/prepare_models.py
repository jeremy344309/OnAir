"""
Downloads the music-analysis models, converts them for the phone and checks the conversion.

Outputs (in OUT dir):
  effnet.tflite         Discogs-EffNet (MTG-UPF Essentia models, CC BY-NC-SA 4.0), batch 1, float16 weights
  effnet_labels.json    the 400 Discogs style names
  heads.bin             small classifier heads (instruments, genres, moods, ...) as plain dense layers
  heads.json            names, class labels, layer shapes of each head
  yamnet.tflite         Google YAMNet (Apache 2.0), 521 AudioSet classes
  yamnet_labels.json
  report.md             shapes, node names, conversion error vs the originals
"""
import json, os, struct, subprocess, sys, urllib.request, zipfile, io, traceback
import numpy as np

OUT = sys.argv[1] if len(sys.argv) > 1 else "out"
WORK = "work"
os.makedirs(OUT, exist_ok=True); os.makedirs(WORK, exist_ok=True)
report = []
def log(*a):
    s = " ".join(str(x) for x in a); print(s, flush=True); report.append(s)

def fetch(urls, dest):
    if os.path.exists(dest) and os.path.getsize(dest) > 0: return dest
    for u in urls if isinstance(urls, list) else [urls]:
        try:
            with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": "OnAir-build/1.0"}), timeout=120) as r:
                data = r.read()
            open(dest, "wb").write(data); log(f"downloaded {u} ({len(data)//1024} KB)"); return dest
        except Exception as e:
            log(f"  failed {u}: {e}")
    return None

M = "https://essentia.upf.edu/models"
EFF_DIRS = [f"{M}/feature-extractors/discogs-effnet", f"{M}/music-style-classification/discogs-effnet"]

# ---------- Essentia-compatible mel frontend (numpy), used to make realistic test inputs ----------
def hz2mel(hz):
    hz = np.asarray(hz, dtype=np.float64)
    lin = hz * 3 / 200.0
    logstep = np.log(6.4) / 27.0
    return np.where(hz < 1000, lin, 15.0 + np.log(np.maximum(hz, 1e-9) / 1000.0) / logstep)
def mel2hz(mel):
    mel = np.asarray(mel, dtype=np.float64)
    logstep = np.log(6.4) / 27.0
    return np.where(mel < 15.0, mel * 200 / 3.0, 1000.0 * np.exp(logstep * (mel - 15.0)))
def filterbank(n_bands=96, sr=16000, n_fft=512):
    lo, hi = hz2mel(0.0), hz2mel(sr / 2)
    freqs = [float(mel2hz(lo + (hi - lo) / (n_bands + 1) * i)) for i in range(n_bands + 2)]
    size = n_fft // 2 + 1; scale = (sr / 2.0) / (size - 1)
    fb = np.zeros((n_bands, size))
    for i in range(n_bands):
        f0, f1, f2 = freqs[i], freqs[i + 1], freqs[i + 2]
        for j in range(int(np.ceil(f0 / scale)), int(np.floor(f2 / scale)) + 1):
            b = j * scale
            fb[i, j] = (b - f0) / (f1 - f0) if b < f1 else (f2 - b) / (f2 - f1)
        fb[i] /= ((f1 - f0) + (f2 - f1)) / 2.0
    return fb
FB = filterbank()
WIN = 0.5 - 0.5 * np.cos(2 * np.pi * np.arange(512) / 511)
def mel_frames(x):
    n = 1 + (len(x) - 512) // 256
    out = np.zeros((n, 96), dtype=np.float32)
    for k in range(n):
        spec = np.abs(np.fft.rfft(x[k * 256:k * 256 + 512] * WIN))
        out[k] = np.log10(1 + 10000 * (FB @ (spec ** 2)))
    return out

def synth(seconds=8, sr=16000, seed=0):
    rng = np.random.default_rng(seed); t = np.arange(int(seconds * sr)) / sr
    x = np.zeros_like(t)
    for f in [220, 277.2, 329.6, 440]: x += 0.1 * np.sin(2 * np.pi * f * t) * (1 + 0.3 * np.sin(2 * np.pi * 0.5 * t))
    beat = (np.mod(t, 0.5) < 0.03) * rng.normal(0, 0.5, len(t)); x += beat
    return (x / np.max(np.abs(x)) * 0.8).astype(np.float32)

test_mels = [mel_frames(synth(seed=s))[:128] for s in range(3)]

# ---------- EffNet ----------
eff_pb = fetch([f"{d}/discogs-effnet-bs64-1.pb" for d in EFF_DIRS], f"{WORK}/effnet.pb")
eff_json = fetch([f"{d}/discogs-effnet-bs64-1.json" for d in EFF_DIRS], f"{WORK}/effnet.json")
eff_onnx = fetch([f"{d}/discogs-effnet-bsdynamic-1.onnx" for d in EFF_DIRS], f"{WORK}/effnet.onnx")
if eff_json:
    meta = json.load(open(eff_json)); log("effnet schema:", json.dumps(meta.get("schema")))
    json.dump(meta.get("classes", []), open(f"{OUT}/effnet_labels.json", "w"), ensure_ascii=False)
    log("effnet classes:", len(meta.get("classes", [])), "e.g.", meta.get("classes", [])[:5])

import onnxruntime as ort
ref_outputs = None
if eff_onnx:
    sess = ort.InferenceSession(eff_onnx)
    for i in sess.get_inputs(): log("onnx input", i.name, i.shape, i.type)
    for o in sess.get_outputs(): log("onnx output", o.name, o.shape, o.type)
    in_name = sess.get_inputs()[0].name
    batch = np.stack(test_mels)
    shape = sess.get_inputs()[0].shape
    feed = batch if len(shape) == 3 else batch[:, None, :, :]
    ref_outputs = sess.run(None, {in_name: feed.astype(np.float32)})
    for o, v in zip(sess.get_outputs(), ref_outputs): log("onnx", o.name, "->", v.shape, "range", float(v.min()), float(v.max()))
    # Convert with onnx2tf, keeping the input layout as is.
    cmd = ["onnx2tf", "-i", eff_onnx, "-o", f"{WORK}/eff_tf", "-ois", f"{in_name}:1," + ",".join(str(s) for s in (shape[1:] if len(shape) == 3 else shape[1:])), "-kat", in_name, "-osd", "-coion"]
    log("running:", " ".join(cmd))
    r = subprocess.run(cmd, capture_output=True, text=True); log("onnx2tf exit", r.returncode); print(r.stdout[-4000:], r.stderr[-4000:])
    if r.returncode != 0: report.append("onnx2tf stderr tail:\n" + r.stderr[-3000:])

def check_tflite(path, label):
    from ai_edge_litert.interpreter import Interpreter
    it = Interpreter(model_path=path); it.allocate_tensors()
    ins, outs = it.get_input_details(), it.get_output_details()
    log(label, "inputs", [(d["name"], list(d["shape"]), str(d["dtype"])) for d in ins])
    log(label, "outputs", [(d["name"], list(d["shape"]), str(d["dtype"])) for d in outs])
    worst = {}
    for k, m in enumerate(test_mels):
        x = m[None].astype(np.float32)
        if list(ins[0]["shape"]) != list(x.shape): x = x.reshape(ins[0]["shape"])
        it.set_tensor(ins[0]["index"], x); it.invoke()
        for d in outs:
            y = it.get_tensor(d["index"])[0]
            for j, ref in enumerate(ref_outputs):
                if ref.shape[-1] == y.shape[-1]:
                    err = float(np.max(np.abs(ref[k].reshape(-1) - y.reshape(-1))))
                    worst[(d["name"], j)] = max(worst.get((d["name"], j), 0), err)
    for (n, j), e in worst.items(): log(f"  {label} output {n} vs onnx output {j}: max abs diff {e:.5f}")
    return worst

if ref_outputs is not None and os.path.isdir(f"{WORK}/eff_tf"):
    for f in sorted(os.listdir(f"{WORK}/eff_tf")):
        if f.endswith(".tflite"):
            log("tflite file", f, os.path.getsize(f"{WORK}/eff_tf/{f}") // 1024, "KB")
            try: check_tflite(f"{WORK}/eff_tf/{f}", f)
            except Exception as e: log("  check failed", e)
    fp16 = [f for f in os.listdir(f"{WORK}/eff_tf") if f.endswith("float16.tflite")]
    if fp16:
        import shutil; shutil.copy(f"{WORK}/eff_tf/{fp16[0]}", f"{OUT}/effnet.tflite")

# ---------- Heads ----------
HEADS = ["mtg_jamendo_instrument", "mtg_jamendo_genre", "mtg_jamendo_moodtheme", "mood_happy", "mood_sad",
         "mood_relaxed", "mood_aggressive", "mood_party", "mood_acoustic", "mood_electronic", "danceability",
         "voice_instrumental", "gender", "timbre", "tonal_atonal", "approachability_regression",
         "engagement_regression", "nsynth_instrument", "nsynth_acoustic_electronic", "nsynth_bright_dark",
         "deam", "emomusic", "muse"]
import tensorflow as tf
def load_graph(pb):
    gd = tf.compat.v1.GraphDef(); gd.ParseFromString(open(pb, "rb").read()); return gd

def extract_mlp(gd, out_name):
    """Walks back from the output and returns dense layers [(W, b, act)] if the head is a plain MLP."""
    nodes = {n.name: n for n in gd.node}
    def const(name):
        name = name.split(":")[0].lstrip("^")
        n = nodes[name]
        while n.op in ("Identity", "ReadVariableOp") and n.input: n = nodes[n.input[0].split(":")[0]]
        if n.op != "Const": raise ValueError(f"not const: {n.name} {n.op}")
        return tf.make_ndarray(n.attr["value"].tensor)
    layers = []; act = "linear"; cur = nodes[out_name.split(":")[0]]
    pending_bias = None
    while True:
        op = cur.op
        if op in ("Identity",): cur = nodes[cur.input[0].split(":")[0]]; continue
        if op in ("Softmax", "Sigmoid", "Relu", "Tanh"):
            act = op.lower(); cur = nodes[cur.input[0].split(":")[0]]; continue
        if op in ("BiasAdd", "Add", "AddV2"):
            a, b = cur.input[0], cur.input[1]
            try: pending_bias = const(b); cur = nodes[a.split(":")[0]]
            except Exception: pending_bias = const(a); cur = nodes[b.split(":")[0]]
            continue
        if op == "MatMul":
            W = const(cur.input[1])
            if cur.attr["transpose_b"].b: W = W.T
            bias = pending_bias if pending_bias is not None else np.zeros(W.shape[1])
            layers.append((W.astype(np.float32), bias.astype(np.float32), act)); act = "linear"; pending_bias = None
            cur = nodes[cur.input[0].split(":")[0]]; continue
        if op == "Placeholder": break
        raise ValueError(f"unsupported op {op} at {cur.name}")
    return list(reversed(layers))

def run_mlp(layers, x):
    for W, b, act in layers:
        x = x @ W + b
        if act == "relu": x = np.maximum(x, 0)
        elif act == "sigmoid": x = 1 / (1 + np.exp(-x))
        elif act == "tanh": x = np.tanh(x)
        elif act == "softmax": e = np.exp(x - x.max(-1, keepdims=True)); x = e / e.sum(-1, keepdims=True)
    return x

heads_meta = []; blob = bytearray()
emb_dim = 1280
rng = np.random.default_rng(1)
for h in HEADS:
    base = f"{M}/classification-heads/{h}/{h}-discogs-effnet-1"
    pb = fetch(base + ".pb", f"{WORK}/{h}.pb"); js = fetch(base + ".json", f"{WORK}/{h}.json")
    if not pb or not js: continue
    meta = json.load(open(js)); sch = meta.get("schema", {})
    inp = sch.get("inputs", [{}])[0].get("name"); outs = sch.get("outputs", [])
    out = next((o["name"] for o in outs if o.get("output_purpose") == "predictions"), outs[0]["name"] if outs else None)
    try:
        gd = load_graph(pb)
        layers = extract_mlp(gd, out)
        # Check against TensorFlow on random embeddings shaped like real ones.
        x = np.abs(rng.normal(0, 0.05, (4, layers[0][0].shape[0]))).astype(np.float32)
        g = tf.Graph()
        with g.as_default():
            tf.compat.v1.import_graph_def(gd, name="")
            with tf.compat.v1.Session(graph=g) as s:
                ref = s.run(out if ":" in out else out + ":0", {(inp if ":" in inp else inp + ":0"): x})
        err = float(np.max(np.abs(run_mlp(layers, x) - ref)))
        sizes = [l[0].shape for l in layers]
        log(f"head {h}: layers {sizes} acts {[l[2] for l in layers]} classes {meta.get('classes')} maxdiff {err:.2e}")
        if err > 1e-3: log(f"  head {h} skipped: mismatch"); continue
        off = len(blob)
        for W, b, act in layers:
            blob += struct.pack("<iii", W.shape[0], W.shape[1], ["linear", "relu", "sigmoid", "softmax", "tanh"].index(act))
            blob += W.astype(np.float16).tobytes(); blob += b.astype(np.float32).tobytes()
        heads_meta.append({"name": h, "offset": off, "layers": len(layers), "classes": meta.get("classes", []),
                           "type": meta.get("type"), "description": meta.get("description", "")[:200]})
    except Exception as e:
        log(f"head {h} failed: {e}"); traceback.print_exc()
open(f"{OUT}/heads.bin", "wb").write(bytes(blob))
json.dump({"embedding": emb_dim, "heads": heads_meta}, open(f"{OUT}/heads.json", "w"), ensure_ascii=False, indent=1)
log("heads.bin", len(blob) // 1024, "KB,", len(heads_meta), "heads")

# ---------- YAMNet ----------
yam = fetch(["https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/latest/yamnet.tflite",
             "https://huggingface.co/litert-community/MediaPipe-AudioClassifier-YAMNet/resolve/main/yamnet.tflite"], f"{WORK}/yamnet.tflite")
if yam:
    import shutil; shutil.copy(yam, f"{OUT}/yamnet.tflite")
    labels = []
    try:
        z = zipfile.ZipFile(yam)
        for n in z.namelist():
            log("yamnet embedded file", n)
            if n.endswith(".txt"): labels = [l.strip() for l in z.read(n).decode().splitlines() if l.strip()]
    except Exception as e: log("yamnet metadata", e)
    json.dump(labels, open(f"{OUT}/yamnet_labels.json", "w"), ensure_ascii=False)
    log("yamnet labels", len(labels), labels[:5])
    from ai_edge_litert.interpreter import Interpreter
    it = Interpreter(model_path=yam); it.allocate_tensors()
    log("yamnet inputs", [(d["name"], list(d["shape"]), str(d["dtype"])) for d in it.get_input_details()])
    log("yamnet outputs", [(d["name"], list(d["shape"]), str(d["dtype"])) for d in it.get_output_details()])
    x = synth(1)[:15600]
    d = it.get_input_details()[0]
    it.set_tensor(d["index"], x.reshape(d["shape"]).astype(np.float32)); it.invoke()
    y = it.get_tensor(it.get_output_details()[0]["index"]).reshape(-1)
    top = np.argsort(-y)[:5]; log("yamnet synth top:", [(labels[i] if i < len(labels) else i, round(float(y[i]), 3)) for i in top])

for f in sorted(os.listdir(OUT)): log("OUT", f, os.path.getsize(f"{OUT}/{f}") // 1024, "KB")
open(f"{OUT}/report.md", "w").write("\n".join(report) + "\n")
