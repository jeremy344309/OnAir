#!/usr/bin/env python3
"""Turns tools/picks.txt into the app's assets/picks.json: looks each station up in its directory,
plays a few seconds' worth of every stream, checks every logo, and leaves out what doesn't work.
Usage: picks.py picks.txt stations.json OUTDIR"""
import concurrent.futures as cf, io, json, pathlib, re, sys, time, urllib.parse, urllib.request
from PIL import Image

OUT = pathlib.Path(sys.argv[3]); OUT.mkdir(parents=True, exist_ok=True)
UA = "OnAir-directory-check/1.0 (https://github.com/jeremy344309/OnAir)"
BUILTIN = {s["id"] for s in json.load(open(sys.argv[2]))["stations"]}

def get(url, n=None, t=20, ua=UA):
    r = urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": ua, "Icy-MetaData": "0"}), timeout=t)
    return r.geturl(), r.headers.get("Content-Type", ""), (r.read(n) if n else r.read())

def rb(path, **p):
    err = None
    for i in range(6):
        try: return json.loads(get(f"https://{['de1','fi1'][i%2]}.api.radio-browser.info/json/{path}?" + urllib.parse.urlencode(p))[2])
        except Exception as e: err = e; time.sleep(2 + i)
    raise err

def plays(url, depth=0):
    """True if audio arrives. HLS lists are followed down to a media segment."""
    try:
        if url.startswith("tunein:"):
            sid, n = url[7:].split("#")
            body = json.loads(get(f"https://opml.radiotime.com/Tune.ashx?id={sid}&formats=mp3,aac,ogg,hls&render=json")[2])["body"]
            urls = [b["url"] for b in body if b.get("url", "").startswith("http") and "nostream" not in b["url"]]
            return int(n) < len(urls) and plays(urls[int(n)], depth + 1)
        final, ct, data = get(url, 60_000, 12, "Mozilla/5.0")
        head = data[:4000]
        if head.lstrip().startswith(b"#EXTM3U") or b"[playlist]" in head.lower():
            if depth > 3: return False
            lines = [l.strip() for l in data.decode("utf-8", "replace").splitlines()]
            links = [l.split("=", 1)[-1] if l.lower().startswith("file") else l for l in lines if l and not l.startswith("#") and not l.startswith("[")]
            links = [l for l in links if "://" in l or "." in l]
            return bool(links) and plays(urllib.parse.urljoin(final, links[-1]), depth + 1)
        if "text/html" in ct: return False
        return len(data) >= 20_000
    except Exception:
        return False

def logo_ok(url):
    if not url or not url.startswith("http"): return 0
    try:
        _, ct, data = get(url, 3_000_000, 12, "Mozilla/5.0")
        if "svg" in ct or data.lstrip()[:5] in (b"<svg ", b"<?xml"): return 512
        im = Image.open(io.BytesIO(data)); return min(im.size)
    except Exception: return 0

words = lambda s: {w for w in re.sub(r"[\W_]+", " ", s.lower()).split() if w not in ("fm", "radio", "the", "live", "radios")}

def tunein_logo(name):
    """The station's TuneIn logo, when a search finds a station whose name has all the words of ours."""
    short = re.split(r" [-|–(] ?|\s\d+\.\d", name)[0].strip()
    for q in dict.fromkeys([name, short]):
        try: body = json.loads(get("https://opml.radiotime.com/Search.ashx?" + urllib.parse.urlencode(dict(query=q, types="station", render="json")))[2])["body"]
        except Exception: continue
        for b in body[:6]:
            if b.get("item") == "station" and words(q) and words(q) <= words(b.get("text", "")):
                u = f"https://cdn-radiotime-logos.tunein.com/{b['guide_id']}q.png"
                if logo_ok(u) >= 96: return u
    return None

def site_logo(home):
    """The icon the station's own website gives phones."""
    if not home: return None
    try:
        final, _, data = get(home, 600_000, 12, "Mozilla/5.0")
        html = data.decode("utf-8", "replace")
        found = re.findall(r"<link[^>]+rel=[\"'][^\"']*apple-touch-icon[^\"']*[\"'][^>]*>", html, re.I) + re.findall(r"<link[^>]+rel=[\"']icon[\"'][^>]*>", html, re.I)
        links = {urllib.parse.urljoin(final, m) for m in re.findall(r"href=[\"']([^\"']+)", " ".join(found))}
        best = max([(logo_ok(u), u) for u in links], default=(0, None))
        return best[1] if best[0] >= 96 else None
    except Exception: return None

lists, NAMES, HE, TRUST = {}, {}, {}, set()
for line in open(sys.argv[1], encoding="utf-8"):
    line = line.split("#")[0].strip()
    if line.startswith("name "): k, v = line[5:].split(":", 1); NAMES[k] = v.strip(); continue
    if line.startswith("he "): k, v = line[3:].split(":", 1); HE[k] = v.strip(); continue
    if line.startswith("trust:"): TRUST |= set(line[6:].split()); continue
    if line: k, v = line.split(":", 1); lists[k] = v.split()
wanted = sorted({i for v in lists.values() for i in v} - BUILTIN)

# radio-browser needs whole ids; short ones are completed from the lists of the last directory download.
known = {}
for f in pathlib.Path("directory-data").glob("*.json"):
    try:
        for s in json.load(open(f)):
            if isinstance(s, dict) and "stationuuid" in s: known[s["stationuuid"][:8]] = s["stationuuid"]
    except Exception: pass
for line in open("tools/picks_ids.txt"): known[line.strip()[:8]] = line.strip()

def clean(name):
    name = re.sub(r"\s+", " ", name).strip()
    name = re.sub(r"^[\W_]+(?=\w)", "", name)
    name = re.sub(r"\s*[\(\[][^)\]]*(kbps|kb|\d+k|mp3|aac|hls)[^)\]]*[\)\]]", "", name, flags=re.I)
    name = re.sub(r"\s+\d+\s?k(bps)?( aac\+?| mp3)?$", "", name, flags=re.I)
    return name.strip(" -|")

def station(i):
    if re.fullmatch(r"s\d+", i):
        d = json.loads(get(f"https://opml.radiotime.com/Describe.ashx?id={i}&render=json")[2])["body"][0]
        st = dict(id="ti:" + i, name=d["name"], streams=[f"tunein:{i}#{n}" for n in range(3)], logo=f"https://cdn-radiotime-logos.tunein.com/{i}q.png",
                  tags=[d["genre_name"].lower()] if d.get("genre_name") else [], homepage=f"https://tunein.com/radio/{i}/")
        if "israel" in (d.get("location") or "").lower() or "israel" in (d.get("country_region") or "").lower(): st["countryCode"] = "IL"
    else:
        if i not in known: print("UNKNOWN", i); return None
        r = rb("stations/byuuid", uuids=known[i])
        if not r: print("GONE", i); return None
        o = r[0]
        urls = [u for u in dict.fromkeys([o["url_resolved"] or o["url"], o["url"]]) if u.startswith("http")]
        st = dict(id="rb:" + o["stationuuid"], name=clean(o["name"]), streams=urls, logo=o["favicon"] or None, countryCode=o["countrycode"] or None,
                  tags=[t.strip() for t in o["tags"].split(",") if t.strip()][:12], homepage=o["homepage"] or None, codec=o["codec"] if o["codec"] != "UNKNOWN" else None,
                  bitrate=o["bitrate"], language=", ".join(l.strip().capitalize() for l in o["language"].split(",") if l.strip()) or None, region=o["state"] or None,
                  votes=o["votes"], clicks=o["clickcount"], hls=o["hls"] == 1)
    if i in NAMES: st["name"] = NAMES[i]
    if i in HE: st["nameHe"] = HE[i]
    ok = st["streams"] if i in TRUST else [u for u in st["streams"] if plays(u)]
    if not ok: time.sleep(3); ok = [u for u in st["streams"] if plays(u)]
    size = logo_ok(st.get("logo"))
    if size < 96:
        better = tunein_logo(st["name"]) or site_logo(st.get("homepage"))
        if better: st["logo"] = better; size = 145
        elif size < 32: st["logo"] = None
    print(("OK  " if ok else "FAIL"), i, st["name"], "| logo", size, "|", st["streams"][0][:80], flush=True)
    if not ok: return None
    if not st["id"].startswith("ti:"): st["streams"] = ok
    return {k: v for k, v in st.items() if v not in (None, [], "", 0, False)}

with cf.ThreadPoolExecutor(6) as ex: got = dict(zip(wanted, ex.map(lambda i: (lambda: station(i))() if True else None, wanted)))
out = dict(version=1, lists={}, stations=[])
used = {}
for k, ids in lists.items():
    out["lists"][k] = []
    for i in ids:
        if i in BUILTIN: out["lists"][k].append(i)
        elif got.get(i): out["lists"][k].append(got[i]["id"]); used[got[i]["id"]] = got[i]
    print(k, len(out["lists"][k]), "of", len(ids))
out["stations"] = list(used.values())
(OUT / "picks.json").write_text(json.dumps(out, ensure_ascii=False, indent=0, separators=(",", ":")), encoding="utf-8")
