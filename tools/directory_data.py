#!/usr/bin/env python3
"""Downloads station-directory data (radio-browser, TuneIn's country tree) to pick and check the
collections and country pages against real listings. Usage: directory_data.py OUTDIR"""
import json, sys, time, urllib.parse, urllib.request, pathlib, concurrent.futures as cf
OUT = pathlib.Path(sys.argv[1]); OUT.mkdir(parents=True, exist_ok=True)
UA = "OnAir-directory-check/1.0 (https://github.com/jeremy344309/OnAir)"
HOSTS = ["de1", "fi1"]
def get(url, t=30):
    return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": UA}), timeout=t).read().decode("utf-8", "replace")
def rb(path, **p):
    for i in range(4):
        try:
            return json.loads(get(f"https://{HOSTS[i%2]}.api.radio-browser.info/json/{path}?" + urllib.parse.urlencode(p)))
        except Exception as e: err = e; time.sleep(2)
    print("FAILED", path, p, err); return []
KEEP = ["stationuuid","name","url_resolved","url","homepage","favicon","tags","countrycode","state","language","votes","codec","bitrate","hls","clickcount","clicktrend"]
slim = lambda l: [{k: s.get(k) for k in KEEP} for s in l]
def save(name, data): (OUT / name).write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")))
q = dict(hidebroken="true", order="clickcount", reverse="true")
save("top.json", slim(rb("stations/search", limit=600, **q)))
for cc in ["IL","UG","KE","TH","US","GB","FR","AR","MT","JP"]:
    save(f"country_{cc}.json", slim(rb("stations/search", countrycode=cc, limit=300, **q)))
for t in ["top 40","hits","pop","classic rock","rock","jazz","smooth jazz","80s","chillout","lounge","chill","ambient","news","talk","jewish","judaism","torah","classical","dance","edm","house","oldies","60s","70s","classic hits","mizrahi","easy listening","soft rock","israeli music","hebrew","country","hiphop","soul"]:
    save("tag_" + t.replace(" ", "_") + ".json", slim(rb("stations/search", tag=t, tagExact="true", limit=120, **q)))
save("lang_hebrew.json", slim(rb("stations/search", language="hebrew", limit=200, **q)))
# TuneIn: region tree → countries
def ti(i):
    for _ in range(3):
        try: return json.loads(get(f"https://opml.radiotime.com/Browse.ashx?id={i}&render=json"))
        except Exception as e: err = e; time.sleep(1)
    print("TI FAILED", i, err); return {"body": []}
def links(b):
    for e in b:
        if e.get("type") == "link" and str(e.get("guide_id", "")).startswith("r"): yield e["guide_id"], e["text"]
        yield from links(e.get("children", []))
tree = {}
for cid, cont in links(ti("r0")["body"]):
    tree[cont] = [(i, n) for i, n in links(ti(cid)["body"])]
save("tunein_tree.json", tree)
want = {"Uganda", "Israel", "Kenya", "Thailand"}
for cont, l in tree.items():
    for i, n in l:
        if n in want: save(f"tunein_{n}.json", ti(i))
print("done", len(list(OUT.iterdir())))
