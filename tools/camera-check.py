"""Asks each public camera service once: does its list still answer, what does an entry look like, do a few pictures load?
Only open data of public agencies whose terms allow use in an app (named in the app beside the pictures)."""
import json, random, time, urllib.request
UA = {"User-Agent": "OnAir/camera-check (https://github.com/jeremy344309/OnAir)", "Digitraffic-User": "OnAir/camera-check", "Accept-Encoding": "gzip"}
def get(u, n=30_000_000):
    r = urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=40); b = r.read(n)
    if r.headers.get("Content-Encoding") == "gzip":
        import gzip; b = gzip.decompress(b)
    return r, b
LISTS = {
  "finland": "https://tie.digitraffic.fi/api/weathercam/v1/stations",
  "london": "https://api.tfl.gov.uk/Place/Type/JamCam",
  "singapore": "https://api.data.gov.sg/v1/transport/traffic-images",
  "hongkong": "https://static.data.gov.hk/td/traffic-snapshot-images/code/Traffic_Camera_Locations_En.csv",
  "bc": "https://catalogue.data.gov.bc.ca/dataset/6b39a910-6c77-476f-ac96-7b4f18849b1c/resource/a9d52d85-8402-4ce7-b2ac-a2779837c48a/download/webcams.csv",
  "volcanoes": "https://volcview.wr.usgs.gov/ashcam-api/webcamApi/webcams",
  "hawaii": "https://volcanoes.usgs.gov/vsc/api/hvoWebcamsApi/cams",
  **{f"california{d}": f"https://cwwp2.dot.ca.gov/data/d{d}/cctv/cctvStatusD{d:02d}.json" for d in (4, 7, 11)},
}
PICTURES = ["https://weathercam.digitraffic.fi/C0450701.jpg"]
for name, u in LISTS.items():
    t = time.time()
    try:
        r, b = get(u); s = b.decode("utf-8", "replace"); print(f"\n== {name}: {r.status} {r.headers.get('Content-Type')} {len(b)} bytes, {time.time()-t:.1f} s")
        if s.lstrip()[:1] in "[{":
            o = json.loads(s); l = o if isinstance(o, list) else next((v for v in o.values() if isinstance(v, list)), [o]); print("entries", len(l), "keys", list(o)[:12] if isinstance(o, dict) else "")
            for e in l[:2]: print(json.dumps(e)[:1500])
            if name == "singapore": print("cameras", len(l[0].get("cameras", [])))
            if name.startswith("california"):
                live = [x["cctv"] for x in l if x["cctv"]["imageData"].get("streamingVideoURL", "").startswith("http")]; print("with video", len(live), "in service", sum(x["cctv"].get("inService") == "true" for x in l))
                for c in random.sample(live, min(2, len(live))): PICTURES += [c["imageData"]["streamingVideoURL"], c["imageData"]["static"]["currentImageURL"]]
        else: print(len(s.splitlines()), "lines"); print(s[:900])
    except Exception as e: print(f"\n== {name}: {type(e).__name__} {e}")
    time.sleep(1)
print("\n== pictures")
for u in PICTURES:
    try: r, b = get(u, 400_000); print(r.status, r.headers.get("Content-Type"), len(b), u[:120], b[:90] if b[:1] == b"#" else "")
    except Exception as e: print(type(e).__name__, e, u[:120])
