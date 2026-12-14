#!/usr/bin/env python3
"""Download the 12 official station logos (SVGs rasterized) so they can be built into the app."""
import json, os, ssl, subprocess, sys, urllib.request
subprocess.run("sudo apt-get install -y -qq librsvg2-bin >/dev/null 2>&1", shell=True)
OUT = "probe-out"; os.makedirs(OUT, exist_ok=True)
ctx = ssl.create_default_context()
UAS = ["Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36", "okhttp/4.12.0"]
cat = json.load(open("app/src/main/assets/stations.json"))
res = {}
for s in cat["stations"]:
    url = s.get("logo")
    if not url: continue
    for ua in UAS:
        try:
            r = urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": ua, "Accept": "image/png,image/svg+xml,image/*;q=0.8"}), timeout=25, context=ctx)
            b = r.read(10_000_000); ct = r.headers.get("Content-Type", "")
            if "svg" in ct or url.split("?")[0].endswith(".svg"):
                open("/tmp/" + s["id"] + ".svg", "wb").write(b)
                subprocess.run(["rsvg-convert", "-w", "1024", "-o", os.path.join(OUT, s["id"] + ".png"), "/tmp/" + s["id"] + ".svg"], check=True)
            else:
                open(os.path.join(OUT, s["id"] + ".src"), "wb").write(b)
            res[s["id"]] = [r.status, ct, len(b), ua[:12]]
            break
        except Exception as e:
            res[s["id"]] = str(e)
json.dump(res, open(os.path.join(OUT, "report.json"), "w"), indent=1); print(res)
