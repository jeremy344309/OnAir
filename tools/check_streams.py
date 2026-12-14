#!/usr/bin/env python3
"""Checks every built-in station stream from the build machine (a US server).

Usage: python3 tools/check_streams.py app/src/main/assets/stations.json report.md
Writes a Markdown report and never fails the build (a station can be briefly down).
"""
import json, ssl, sys, time, urllib.parse, urllib.request

UA = "IsraeliRadio-check/1.0"
ctx = ssl.create_default_context()


def check(url, seconds=6):
    t0 = time.time()
    try:
        req = urllib.request.Request(url, headers={"User-Agent": UA})
        r = urllib.request.urlopen(req, timeout=12, context=ctx)
        first = r.read(4096)
        ttfb = time.time() - t0
        ctype = r.headers.get("content-type", "")
        if "mpegurl" in ctype or first.lstrip().startswith(b"#EXTM3U"):
            text = (first + r.read(60000)).decode("utf-8", "replace")
            lines = [l.strip() for l in text.splitlines() if l.strip() and not l.startswith("#")]
            if "#EXTINF" not in text:
                # Master playlist: follow the first variant.
                if not lines:
                    return False, "empty HLS master"
                sub = urllib.parse.urljoin(r.geturl(), lines[0])
                text = urllib.request.urlopen(urllib.request.Request(sub, headers={"User-Agent": UA}), timeout=12, context=ctx).read(60000).decode("utf-8", "replace")
                lines = [l.strip() for l in text.splitlines() if l.strip() and not l.startswith("#")]
                base = sub
            else:
                base = r.geturl()
            if not lines:
                return False, "no HLS segments"
            seg_url = urllib.parse.urljoin(base, lines[-1])
            seg = urllib.request.urlopen(urllib.request.Request(seg_url, headers={"User-Agent": UA}), timeout=12, context=ctx).read()
            return len(seg) > 8000, f"HLS, segment {len(seg) // 1024} KB ({ttfb:.1f}s)"
        total = len(first)
        t1 = time.time()
        while time.time() - t1 < seconds:
            chunk = r.read(16384)
            if not chunk:
                break
            total += len(chunk)
        kbps = total * 8 / 1000 / max(time.time() - t1, 0.1)
        return kbps > 24, f"{kbps:.0f} kbps ({ttfb:.1f}s to start)"
    except Exception as e:
        return False, f"{type(e).__name__}: {str(e)[:80]}"


def main():
    data = json.load(open(sys.argv[1], encoding="utf-8"))
    lines = ["| Station | Stream | Result |", "|---|---|---|"]
    bad_primary = []
    for st in data["stations"]:
        for i, url in enumerate(st["streams"] + st.get("lowStreams", [])):
            ok, info = check(url)
            label = "main" if i == 0 else ("backup" if i < len(st["streams"]) else "data saver")
            lines.append(f"| {st['name']} | {label} | {'✅' if ok else '❌'} {info} |")
            if i == 0 and not ok:
                bad_primary.append(st["name"])
            print(st["id"], label, ok, info, flush=True)
    summary = "All main streams played from a US server." if not bad_primary else \
        "Main stream failed (backups will be used): " + ", ".join(bad_primary)
    with open(sys.argv[2], "w", encoding="utf-8") as f:
        f.write("### Stream check from a US server\n\n" + summary + "\n\n" + "\n".join(lines) + "\n")


if __name__ == "__main__":
    main()
