#!/usr/bin/env python3
"""One-off check: do some stations play a canned ad (pre-roll) at the start of every connection?

For each non-HLS stream address (built-in ones plus any extra addresses for the same station
found in the radio-browser.info directory), it connects twice, about 45 s apart, and records:
  - how fast audio arrives (a burst much faster than real time vs. normal pace),
  - the ICY song titles announced during the first seconds,
  - whether the opening audio bytes of both connections are the same (a canned clip) or
    different (live audio).
No audio is saved. Usage: python3 tools/preroll_probe.py stations.json report.md
"""
import json, ssl, sys, threading, time, urllib.parse, urllib.request

UA = "OnAir/2.0 (Android)"
READ_SECONDS = 20
GAP_SECONDS = 45
KEEP = 400_000  # audio bytes kept in memory per connection for comparison
CTX = ssl.create_default_context()
EXTRA_NAMES = {"eco99": ["eco 99", "eco99", "99fm", "99 fm"], "fm102": ["102fm", "102 fm", "tel aviv 102"]}


def connect(url):
    """Reads ~READ_SECONDS of a stream. Returns dict with timing, titles and audio bytes."""
    out = {"url": url, "error": None, "marks": {}, "titles": [], "audio": b"", "type": ""}
    try:
        req = urllib.request.Request(url, headers={"User-Agent": UA, "Icy-MetaData": "1"})
        r = urllib.request.urlopen(req, timeout=12, context=CTX)
        out["type"] = r.headers.get("Content-Type", "")
        out["final"] = r.geturl()
        metaint = int(r.headers.get("icy-metaint") or 0)
        start = time.time()
        total = 0
        audio = bytearray()

        def read_exact(n):
            buf = bytearray()
            while len(buf) < n and time.time() - start < READ_SECONDS:
                c = r.read(n - len(buf))
                if not c:
                    break
                buf += c
            return bytes(buf)

        while time.time() - start < READ_SECONDS:
            chunk = read_exact(metaint) if metaint else r.read(4096)
            if not chunk:
                break
            if len(audio) < KEEP:
                audio += chunk
            total += len(chunk)
            if metaint:
                ln = read_exact(1)
                if not ln:
                    break
                meta = read_exact(ln[0] * 16)
                t = meta.split(b"StreamTitle='", 1)
                if len(t) == 2:
                    title = t[1].split(b"';", 1)[0].decode("utf-8", "replace").strip()
                    if title:
                        out["titles"].append((round(time.time() - start, 1), title))
            el = time.time() - start
            for m in (1, 2, 5, 10, 15):
                if el >= m and m not in out["marks"]:
                    out["marks"][m] = total
        out["marks"]["end"] = total
        out["audio"] = bytes(audio)
        r.close()
    except Exception as e:  # noqa: BLE001
        out["error"] = f"{type(e).__name__}: {e}"[:160]
    return out


def common_prefix(a, b):
    n = min(len(a), len(b))
    i = 0
    while i < n and a[i] == b[i]:
        i += 1
    return i


def shared_block(a, b):
    """True if a 16 KB block from early in a appears anywhere in the first part of b."""
    for off in (8_000, 32_000, 64_000):
        blk = a[off:off + 16_000]
        if len(blk) == 16_000 and blk in b:
            return True
    return False


def directory_urls(names):
    found = []
    for n in names:
        q = urllib.parse.quote(n)
        try:
            data = json.load(urllib.request.urlopen(urllib.request.Request(
                f"https://de1.api.radio-browser.info/json/stations/search?name={q}&countrycode=IL&limit=20",
                headers={"User-Agent": UA}), timeout=15, context=CTX))
            for s in data:
                for u in (s.get("url_resolved"), s.get("url")):
                    if u and u not in found:
                        found.append(u)
        except Exception:  # noqa: BLE001
            pass
    return found


def probe(sid, url, results):
    a = connect(url)
    time.sleep(GAP_SECONDS)
    b = connect(url)
    results.append((sid, url, a, b))


def main():
    cat = json.load(open(sys.argv[1], encoding="utf-8"))
    jobs = []
    for s in cat["stations"]:
        urls = [u for u in s.get("streams", []) if ".m3u8" not in u]
        for u in directory_urls(EXTRA_NAMES.get(s["id"], [])):
            if u not in urls and ".m3u8" not in u and not u.endswith((".pls", ".m3u")):
                urls.append(u)
        for u in urls:
            jobs.append((s["id"], u))
    results = []
    threads = [threading.Thread(target=probe, args=(sid, u, results)) for sid, u in jobs]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    lines = ["# Pre-roll probe", "", f"Two connections per address, {GAP_SECONDS} s apart, {READ_SECONDS} s each. "
             "Pace = audio bytes after 2 s vs after 15 s (a burst arrives early).", "",
             "| Station | Address | Result | Same opening | Pace 2s/15s (KB) | Titles in first 15 s (conn 1 / conn 2) |",
             "|---|---|---|---|---|---|"]
    for sid, url, a, b in sorted(results, key=lambda r: (r[0], r[1])):
        if a["error"] or b["error"]:
            lines.append(f"| {sid} | {url} | error: {a['error'] or b['error']} | | | |")
            continue
        cp = common_prefix(a["audio"], b["audio"])
        same = "yes" if cp > 20_000 or shared_block(a["audio"], b["audio"]) else "no"
        pace = f"{a['marks'].get(2, 0)//1000}/{a['marks'].get(15, 0)//1000}"
        t1 = "; ".join(f"{t}s {x}" for t, x in a["titles"] if t <= 15)[:120]
        t2 = "; ".join(f"{t}s {x}" for t, x in b["titles"] if t <= 15)[:120]
        lines.append(f"| {sid} | {url} | ok ({a['type']}) | {same} (prefix {cp//1000} KB) | {pace} | {t1} / {t2} |")
    text = "\n".join(lines) + "\n"
    open(sys.argv[2], "w", encoding="utf-8").write(text)
    print(text)


if __name__ == "__main__":
    main()
