#!/usr/bin/env python3
"""Follow-up: what is the short page Shironet returned? Slow pace (8 s), titles only."""
import re, time, urllib.request
UA = "OnAir/2.0 (Android; https://github.com/jeremy344309/OnAir)"
urls = [
    "https://shironet.mako.co.il/artist?type=works&lang=1&prfid=462",
    "https://shironet.mako.co.il/artist?type=lyrics&lang=1&prfid=462&wrkid=11565",
    "https://shironet.mako.co.il/artist?type=works&lang=1&prfid=34",
    "https://shironet.mako.co.il/artist?type=lyrics&lang=1&prfid=462&wrkid=11564",
]
for u in urls:
    try:
        r = urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=20)
        t = r.read().decode("utf-8", "replace")
        title = re.search(r"<title>(.*?)</title>", t, re.S)
        hints = [w for w in ("captcha", "incapsula", "imperva", "_Incapsula_Resource", "challenge", "robot", "cloudflare", "Request unsuccessful", "hcaptcha", "recaptcha") if w.lower() in t.lower()]
        cred = re.findall(r"<b>\s*((?:מילים|לחן)[^<]{0,60})</b>", t)
        print(f"{u.split('?')[1]} | HTTP {r.status} | {len(t)} chars | title: {(title.group(1).strip()[:80] if title else '-')} | protection words: {hints} | credits: {cred} | cookies set: {[c.split(';')[0].split('=')[0] for c in r.headers.get_all('Set-Cookie') or []]}")
    except Exception as e:
        print(u.split('?')[1], "error", e)
    time.sleep(8)
