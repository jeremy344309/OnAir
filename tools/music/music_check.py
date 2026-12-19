"""
Music-analysis check (runs on GitHub Actions, see .github/workflows/music-check.yml).

  prep       downloads freely licensed MTG-Jamendo tracks (many genres) and records short clips from the
             built-in radio stations; writes 16 kHz mono float32 clips + clips.tsv
  reference  the reference results with Essentia's own code (mel, key, tempo) + the original ONNX model
  final      runs the phone's converted model on the mel computed by the app's Kotlin code and compares
             everything; writes report.md
Audio is only used during the run; only numbers and names are saved.
"""
import csv, json, os, random, re, struct, subprocess, sys, tarfile, time, urllib.request
import numpy as np

W = os.environ.get("MC_DIR", "/tmp/mc")
ASSETS = os.environ.get("MC_ASSETS", "app/src/main/assets")
CLIPS = f"{W}/clips"; os.makedirs(CLIPS, exist_ok=True)
UA = {"User-Agent": "OnAir-check/1.0"}


def get(url, timeout=60):
    return urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=timeout).read()


def decode(src, dst, sr=16000, start=None, dur=30, extra_in=None):
    cmd = ["ffmpeg", "-nostdin", "-loglevel", "error", "-y"] + (extra_in or [])
    if start is not None: cmd += ["-ss", str(start)]
    cmd += ["-i", src, "-t", str(dur), "-ac", "1", "-ar", str(sr), "-f", "f32le", dst]
    try:
        r = subprocess.run(cmd, capture_output=True, text=True, timeout=dur + 60)
    except subprocess.TimeoutExpired:
        return False
    return r.returncode == 0 and os.path.exists(dst) and os.path.getsize(dst) > sr * 4 * 8


def prep():
    rows = []
    # --- MTG-Jamendo: one or more archives (~550 tracks each), pick a spread of genres ---
    tsv = get("https://raw.githubusercontent.com/MTG/mtg-jamendo-dataset/master/data/raw_30s_cleantags_50artists.tsv").decode()
    tags = {}
    for line in tsv.splitlines()[1:]:
        p = line.split("\t")
        if len(p) >= 6: tags[p[3]] = p[5:]
    n_tars = int(os.environ.get("MC_TARS", "1"))
    picked = []
    for t in range(n_tars):
        tar_path = f"{W}/j{t}.tar"
        name = f"raw_30s_audio-low-{t:02d}.tar"
        ok = False
        for url in [f"https://cdn.freesound.org/mtg-jamendo/raw_30s/audio-low/{name}",
                    f"https://essentia.upf.edu/documentation/datasets/mtg-jamendo/raw_30s/audio-low/{name}"]:
            print("downloading", url, flush=True)
            r = subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", tar_path, url])
            if r.returncode == 0 and tarfile.is_tarfile(tar_path): ok = True; break
            print("  failed:", r.returncode, os.path.getsize(tar_path) if os.path.exists(tar_path) else 0, flush=True)
        if not ok: continue
        with tarfile.open(tar_path) as tf:
            members = [m for m in tf.getmembers() if m.name.endswith(".mp3")]
            by_genre = {}
            for m in members:
                key = re.sub(r"\.low\.mp3$", ".mp3", "/".join(m.name.split("/")[-2:]))
                tg = tags.get(key, [])
                g = [x.split("---")[1] for x in tg if x.startswith("genre---")]
                if not g: continue
                by_genre.setdefault(g[0], []).append((m, tg))
            print(len(members), "tracks in archive,", len(by_genre), "genres", flush=True)
            random.seed(7)
            per = int(os.environ.get("MC_PER_GENRE", "4"))
            for g, lst in sorted(by_genre.items()):
                random.shuffle(lst)
                for m, tg in lst[:per]: picked.append((tf.extractfile(m).read(), tg, m.name))
        os.remove(tar_path)
    for k, (data, tg, name) in enumerate(picked):
        cid = f"j{k:03d}"
        src = f"{W}/tmp.mp3"; open(src, "wb").write(data)
        if decode(src, f"{CLIPS}/{cid}.f32", start=30, dur=30) or decode(src, f"{CLIPS}/{cid}.f32", dur=30):
            decode(src, f"{CLIPS}/{cid}.44k.f32", sr=44100, start=30, dur=30) or decode(src, f"{CLIPS}/{cid}.44k.f32", sr=44100, dur=30)
            rows.append({"id": cid, "source": "jamendo", "name": name, "tags": ",".join(tg)})
    print(len(rows), "jamendo clips", flush=True)
    # --- Radio stations: a few clips each, minutes apart ---
    st = json.load(open(f"{ASSETS}/stations.json"))["stations"]
    rounds = int(os.environ.get("MC_ROUNDS", "2"))
    for r in range(rounds):
        for s in st:
            if not s.get("streams"): continue
            cid = f"r{r}_{s['id']}"
            title = icy_title(s["streams"][0])
            ok = False
            for u in s["streams"][:2]:
                if decode(u, f"{CLIPS}/{cid}.f32", dur=30, extra_in=["-rw_timeout", "15000000"]):
                    decode(u, f"{CLIPS}/{cid}.44k.f32", sr=44100, dur=20, extra_in=["-rw_timeout", "15000000"])
                    ok = True; break
            if ok: rows.append({"id": cid, "source": "radio", "name": f"{s.get('name')} / {title or ''}", "tags": ",".join(s.get("tags", []))})
        if r + 1 < rounds: time.sleep(150)
    print(len(rows), "clips total", flush=True)
    with open(f"{W}/clips.tsv", "w") as f:
        f.write("id\tsource\tname\ttags\n")
        for r in rows: f.write(f"{r['id']}\t{r['source']}\t{r['name'].replace(chr(9), ' ')}\t{r['tags']}\n")


def icy_title(url):
    try:
        req = urllib.request.Request(url, headers={**UA, "Icy-MetaData": "1"})
        r = urllib.request.urlopen(req, timeout=8)
        mi = int(r.headers.get("icy-metaint") or 0)
        if not mi: return None
        r.read(mi); n = r.read(1)[0] * 16
        meta = r.read(n).decode("utf-8", "replace")
        m = re.search(r"StreamTitle='(.*?)';", meta)
        return m.group(1).strip() if m else None
    except Exception:
        return None


def clips():
    with open(f"{W}/clips.tsv") as f:
        return list(csv.DictReader(f, delimiter="\t"))


def load(cid, sr=16000):
    p = f"{CLIPS}/{cid}.f32" if sr == 16000 else f"{CLIPS}/{cid}.44k.f32"
    return np.fromfile(p, dtype=np.float32) if os.path.exists(p) else None


# ---------- heads (same file format the app reads) ----------
def load_heads():
    idx = json.load(open(f"{ASSETS}/models/heads.json")); blob = open(f"{ASSETS}/models/heads.bin", "rb").read()
    heads = {}
    for h in idx["heads"]:
        off = h["offset"]; layers = []
        for _ in range(h["layers"]):
            i, o, a = struct.unpack_from("<iii", blob, off); off += 12
            Wt = np.frombuffer(blob, dtype=np.float16, count=i * o, offset=off).astype(np.float32).reshape(i, o); off += i * o * 2
            b = np.frombuffer(blob, dtype=np.float32, count=o, offset=off).copy(); off += o * 4
            layers.append((Wt, b, a))
        heads[h["name"]] = (h["classes"], layers)
    return heads


def run_head(layers, x):
    for Wt, b, a in layers:
        x = x @ Wt + b
        if a == 1: x = np.maximum(x, 0)
        elif a == 2: x = 1 / (1 + np.exp(-x))
        elif a == 3: e = np.exp(x - x.max(-1, keepdims=True)); x = e / e.sum(-1, keepdims=True)
        elif a == 4: x = np.tanh(x)
    return x


KEYS = ["C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"]


def key_index(name):
    alias = {"Db": "C#", "D#": "Eb", "Gb": "F#", "G#": "Ab", "A#": "Bb"}
    return KEYS.index(alias.get(name, name))


def yamnet_interp():
    from ai_edge_litert.interpreter import Interpreter
    it = Interpreter(model_path=f"{ASSETS}/models/yamnet.tflite"); it.allocate_tensors()
    d = it.get_input_details()[0]; o = it.get_output_details()[0]

    def run(x):
        out = []
        for s in range(0, len(x) - 15600, 16000):
            it.set_tensor(d["index"], x[s:s + 15600].astype(np.float32)); it.invoke()
            out.append(it.get_tensor(o["index"]).reshape(-1).copy())
        return np.array(out)
    return run


def reference():
    import essentia.standard as es
    import onnxruntime as ort
    sess = ort.InferenceSession(f"{W}/effnet.onnx")
    heads = load_heads()
    ym = yamnet_interp()
    ref, fixtures = {}, []
    for c in clips():
        cid = c["id"]; x = load(cid)
        if x is None or len(x) < 16000 * 8: continue
        try:
            fc = es.FrameCutter(frameSize=512, hopSize=256, startFromZero=True, lastFrameToEndOfFile=False, validFrameThresholdRatio=1)
            tim = es.TensorflowInputMusiCNN()
            frames = []
            while True:
                fr = fc(x)
                if len(fr) == 0: break
                frames.append(tim(fr))
            mel = np.array(frames, dtype=np.float32)
            patches = [mel[i:i + 128] for i in range(0, len(mel) - 127, 128)]
            if not patches: continue
            act, emb = sess.run(None, {"melspectrogram": np.stack(patches)})
            hs = {n: run_head(l, emb).mean(0).tolist() for n, (cls, l) in heads.items()}
            k, scale, strength = es.KeyExtractor(sampleRate=16000, profileType="bgate")(x)
            k2, scale2, strength2 = es.KeyExtractor(sampleRate=16000, profileType="temperley")(x)
            x44 = load(cid, 44100)
            bpm, beats, bconf, _, _ = es.RhythmExtractor2013(method="multifeature")(x44 if x44 is not None else x)
            yam = ym(x)
            ref[cid] = {"styles": act.mean(0).tolist(), "heads": hs, "key": [key_index(k), scale == "minor", float(strength)],
                        "key_temperley": [key_index(k2), scale2 == "minor", float(strength2)], "bpm": float(bpm), "bpm_conf": float(bconf),
                        "yamnet_mean": yam.mean(0).tolist(), "yamnet_max": yam.max(0).tolist(), "patches": len(patches)}
            np.save(f"{W}/ref_mel_{cid}.npy", mel[:len(patches) * 128])
            if len(fixtures) < 3 and c["source"] == "jamendo":
                fixtures.append({"id": cid, "mel": mel[:128].round(5).tolist(), "embedding": emb[0].tolist(),
                                 "heads": {n: run_head(l, emb[:1])[0].tolist() for n, (cls, l) in heads.items()}})
            print(cid, k, scale, round(float(bpm), 1), flush=True)
        except Exception as e:
            print("reference failed for", cid, e, flush=True)
    json.dump(ref, open(f"{W}/reference.json", "w"))
    json.dump(fixtures, open(f"{W}/fixtures.json", "w"))


def fmt_key(k):
    if not k: return "-"
    return f"{KEYS[k[0]]}{'m' if k[1] else ''}"


FAM = {"vocals": ["Singing", "Choir", "Rapping", "Vocal music"], "guitar": ["Guitar", "Electric guitar", "Acoustic guitar", "Strum"],
       "drums": ["Drum kit", "Drum machine", "Drum", "Snare drum", "Bass drum", "Cymbal", "Hi-hat"],
       "keys": ["Piano", "Electric piano", "Keyboard (musical)", "Organ"], "synth": ["Synthesizer", "Sampler"],
       "strings": ["Orchestra", "Bowed string instrument", "String section", "Violin, fiddle", "Cello"],
       "brass": ["Brass instrument", "Trumpet", "Trombone", "French horn"],
       "woodwinds": ["Flute", "Saxophone", "Clarinet", "Wind instrument, woodwind instrument"], "bass": ["Bass guitar", "Double bass"]}
TAGFAM = {"vocals": ["voice"], "guitar": ["guitar", "acousticguitar", "electricguitar", "classicalguitar"], "drums": ["drums", "drummachine", "beat"],
          "keys": ["piano", "electricpiano", "keyboard", "organ"], "synth": ["synthesizer", "pad"], "strings": ["strings", "violin", "cello", "orchestra"],
          "brass": ["brass", "trumpet", "horn", "trombone"], "woodwinds": ["flute", "saxophone", "clarinet"], "bass": ["bass"]}


def yamnet_calibration(ref, rows, labels):
    out = ["| family | tagged: p25 / median / p75 (n) | untagged: median / p90 (n) |", "|---|---|---|"]
    for fam, names in FAM.items():
        ids = [labels.index(n) for n in names if n in labels]
        tagged, untagged = [], []
        for cid, r in ref.items():
            c = rows.get(cid)
            if not c or c["source"] != "jamendo": continue
            inst = [t.split("---")[1] for t in c["tags"].split(",") if t.startswith("instrument---")]
            if not inst: continue
            v = float(max(r["yamnet_mean"][i] for i in ids))
            (tagged if set(inst) & set(TAGFAM[fam]) else untagged).append(v)
        q = lambda a, p: f"{np.percentile(a, p):.3f}" if a else "-"
        out.append(f"| {fam} | {q(tagged, 25)} / {q(tagged, 50)} / {q(tagged, 75)} ({len(tagged)}) | {q(untagged, 50)} / {q(untagged, 90)} ({len(untagged)}) |")
    return out


def final():
    from ai_edge_litert.interpreter import Interpreter
    ref = json.load(open(f"{W}/reference.json"))
    kt = json.load(open(f"{W}/kotlin.json"))
    heads = load_heads()
    styles = json.load(open(f"{ASSETS}/models/effnet_labels.json"))
    ylabels = json.load(open(f"{ASSETS}/models/yamnet_labels.json"))
    it = Interpreter(model_path=f"{ASSETS}/models/effnet.tflite"); it.allocate_tensors()
    di = it.get_input_details()[0]; do = it.get_output_details()
    rows = {c["id"]: c for c in clips()}
    s = {"top1": 0, "top3": 0.0, "n": 0, "mel": [], "head": [], "kx": 0, "kc": 0, "kt": 0, "kn": 0, "bok": 0, "boct": 0, "bn": 0,
         "ih": 0, "in": 0, "gh": 0, "gn": 0, "speech_radio": 0}
    per = []
    for cid, r in ref.items():
        k = kt.get(cid)
        if not k or not os.path.exists(f"{W}/kotlin/{cid}.mel.f32"): continue
        mel16 = np.fromfile(f"{W}/kotlin/{cid}.mel.f32", dtype=np.float32).reshape(-1, 96)
        rmel = np.load(f"{W}/ref_mel_{cid}.npy")
        n = min(len(mel16), len(rmel)); s["mel"].append(float(np.max(np.abs(mel16[:n] - rmel[:n]))))
        # The model runs on the mel of the phone's own path (44.1 kHz through the app's resampler) when available.
        pp = f"{W}/kotlin/{cid}.phone.mel.f32"
        mel = np.fromfile(pp, dtype=np.float32).reshape(-1, 96) if os.path.exists(pp) else mel16
        n = len(mel)
        acts, embs = [], []
        for p in range(0, n - 127, 128):
            it.set_tensor(di["index"], mel[p:p + 128][None]); it.invoke()
            outs = {int(d["shape"][-1]): it.get_tensor(d["index"])[0] for d in do}
            acts.append(outs[400]); embs.append(outs[1280])
        if not acts: continue
        a = np.mean(acts, 0); e = np.array(embs)
        ra = np.array(r["styles"])
        top_app = list(np.argsort(-a)[:3]); top_ref = list(np.argsort(-ra)[:3])
        s["n"] += 1; s["top1"] += int(top_app[0] == top_ref[0]); s["top3"] += len(set(top_app) & set(top_ref)) / 3
        for name, (cls, l) in heads.items():
            if name in r["heads"]:
                s["head"].append(float(np.max(np.abs(run_head(l, e).mean(0) - np.array(r["heads"][name])))))
        inst_cls, inst_l = heads["mtg_jamendo_instrument"]; inst = run_head(inst_l, e).mean(0)
        gen_cls, gen_l = heads["mtg_jamendo_genre"]; gen = run_head(gen_l, e).mean(0)
        c = rows[cid]
        if c["source"] == "jamendo":
            tg = c["tags"].split(",")
            ti = [t.split("---")[1] for t in tg if t.startswith("instrument---")]
            tgn = [t.split("---")[1] for t in tg if t.startswith("genre---")]
            top_i = [inst_cls[i] for i in np.argsort(-inst)[:3]]; top_g = [gen_cls[i] for i in np.argsort(-gen)[:3]]
            if ti: s["in"] += 1; s["ih"] += int(bool(set(ti) & set(top_i)))
            if tgn: s["gn"] += 1; s["gh"] += int(bool(set(tgn) & set(top_g)))
        rk = r["key"]
        if k.get("key") is not None and rk[2] > 0.3:
            s["kn"] += 1
            exact = k["key"][0] == rk[0] and k["key"][1] == rk[1]
            rel = (k["key"][1] != rk[1]) and ((k["key"][0] - rk[0]) % 12 in (9, 3))
            fifth = k["key"][1] == rk[1] and (k["key"][0] - rk[0]) % 12 in (5, 7)
            s["kx"] += int(exact); s["kc"] += int(exact or rel or fifth)
            tk = r["key_temperley"]; s["kt"] += int(tk[0] == rk[0] and tk[1] == rk[1])
        if k.get("bpm") and r["bpm"] > 0 and r["bpm_conf"] > 1.5:
            s["bn"] += 1
            ratio = k["bpm"] / r["bpm"]
            ok = abs(ratio - 1) < 0.04
            octv = any(abs(ratio - m) < 0.04 for m in (0.5, 2, 1.5, 2 / 3))
            s["bok"] += int(ok); s["boct"] += int(ok or octv)
        ym = np.array(r["yamnet_mean"]); ytop = [f"{ylabels[i]} {ym[i]:.2f}" for i in np.argsort(-ym)[:4]]
        per.append(f"| {cid} | {c['name'][:48]} | {', '.join(styles[i].split('---')[-1] for i in top_app)} | "
                   f"{', '.join(styles[i].split('---')[-1] for i in top_ref)} | {', '.join(inst_cls[i] for i in np.argsort(-inst)[:3])} | "
                   f"{', '.join(gen_cls[i] for i in np.argsort(-gen)[:2])} | {fmt_key(k.get('key'))} / {fmt_key(rk)} | "
                   f"{(k.get('bpm') or 0):.0f} / {r['bpm']:.0f} | {k.get('kind', '-')} | {', '.join(ytop)} | {c['tags'][:60]} |")
    n = max(s["n"], 1)
    out = ["# Music analysis check", "", f"Clips compared: {s['n']}",
           f"- Mel (Kotlin vs Essentia): worst max abs diff {max(s['mel'] or [0]):.4f}, median {np.median(s['mel'] or [0]):.4f}",
           f"- Heads (phone pipeline vs reference): worst {max(s['head'] or [0]):.4f}, median {np.median(s['head'] or [0]):.4f}",
           f"- Top style same as reference: {s['top1']}/{s['n']}; top-3 overlap {s['top3'] / n:.2f}",
           f"- Jamendo instrument tag in phone's top 3: {s['ih']}/{s['in']}",
           f"- Jamendo genre tag in phone's top 3: {s['gh']}/{s['gn']}",
           f"- Key (phone DSP vs Essentia bgate, confident only): exact {s['kx']}/{s['kn']}, exact or related {s['kc']}/{s['kn']} (Essentia temperley vs bgate exact: {s['kt']}/{s['kn']})",
           f"- Tempo (phone vs Essentia multifeature, confident only): within 4% {s['bok']}/{s['bn']}, incl. half/double {s['boct']}/{s['bn']}",
           "", "## YAMNet family scores (mean over the clip) for Jamendo clips tagged with that family vs not", ""]
    out += yamnet_calibration(ref, rows, ylabels)
    out += ["", "## Per clip (phone / reference)", "",
            "| id | name | styles (phone) | styles (ref) | instruments | genres | key | bpm | sound kind | YAMNet | tags |",
            "|---|---|---|---|---|---|---|---|---|---|---|"] + per
    open(f"{W}/report.md", "w").write("\n".join(out) + "\n")
    print("\n".join(out[:14]))


if __name__ == "__main__":
    {"prep": prep, "reference": reference, "final": final}[sys.argv[1]]()
