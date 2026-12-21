#!/usr/bin/env python3
"""Looks stations up by name, and checks that the picked ones play from a US server.
Usage: directory_data.py OUTDIR"""
import json, sys, time, urllib.parse, urllib.request, pathlib, ssl
OUT = pathlib.Path(sys.argv[1]); OUT.mkdir(parents=True, exist_ok=True)
UA = "OnAir-directory-check/1.0 (https://github.com/jeremy344309/OnAir)"
def get(url, t=30):
    return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": UA}), timeout=t).read().decode("utf-8", "replace")
def rb(path, **p):
    for i in range(4):
        try: return json.loads(get(f"https://{['de1','fi1'][i%2]}.api.radio-browser.info/json/{path}?" + urllib.parse.urlencode(p)))
        except Exception as e: err = e; time.sleep(2)
    print("FAILED", path, p, err); return []
q = dict(hidebroken="true", order="clickcount", reverse="true")
print("== names")
for n in ["Capital FM London","KISS FM UK","Kiss Fresh","LBC","CNN","WQXR","KUSC","WBGO","KCSM","Absolute 80s","Absolute Classic Rock","Absolute Radio","Bloomberg","Radio FG","Smooth Radio","Gold","Classic Hits","Heart 70s","Heart 90s","K-EARTH","CBS News","ABC News","WNYC","1010 WINS","KQED","Times Radio","BBC World Service","Hit Music","Hot 97","Power 105","Kiss 108","Capital Dance","FIP","WWOZ","Linn Classical","1.FM","Venice Classic","Lev Hamedina","לב המדינה","מזרחית","mizrahi","ים תיכוני","Kol Hayam","Radio Darom","Kol Play","Kol Chai","Galey Israel","Hai FM","Jewish","Torah","Shalom","Nachum","Chabad"]:
    for s in rb("stations/search", name=n, limit=6, **q):
        print(n, "|", s["stationuuid"], s["clickcount"], s["countrycode"], s["bitrate"], s["name"][:46], "|", (s["tags"] or "")[:50])
print("== tunein")
for n in ["mizrahi","mizrahit","מזרחית","ים תיכונית","israeli music","hebrew music","jewish music","torah"]:
    try:
        for e in json.loads(get("https://opml.radiotime.com/Search.ashx?" + urllib.parse.urlencode(dict(query=n, types="station", render="json"))))["body"][:8]:
            print(n, "|", e.get("guide_id"), e.get("text"), "|", e.get("subtext"), e.get("bitrate"), e.get("reliability"))
    except Exception as e: print(n, "FAILED", e)
