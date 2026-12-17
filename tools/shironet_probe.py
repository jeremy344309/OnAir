#!/usr/bin/env python3
"""One-off check: can the app read song credits from Shironet the way it's allowed to?

Path (no use of Shironet's search, which its robots.txt disallows):
  artist name -> Wikidata item -> "Shironet artist ID" (P4034)
  -> Shironet artist song list (/artist?type=works&lang=1&prfid=N&page=P, allowed)
  -> the song's page (/artist?type=lyrics&lang=1&prfid=N&wrkid=W, allowed)
  -> the "מילים:" / "לחן:" lines. Lyrics are not read or stored.
Requests are spaced out (one at a time, ~1.5 s apart).
"""
import html, json, re, sys, time, urllib.parse, urllib.request

UA = "OnAir/2.0 (Android; https://github.com/jeremy344309/OnAir)"
SONGS = [  # (artist as a station sends it, Hebrew name, song title)
    ("Jane Bordeaux", "ג'יין בורדו", "עינב"),
    ("Ra'ash", "רעש", "לעיתים"),
    ("Yehudit Ravitz", "יהודית רביץ", "נעמיד פני יתומים"),
    ("Yehudit Ravitz", "יהודית רביץ", "בך לא נוגע"),
    ("Aviv Geffen", "אביב גפן", "מליארד טועים"),
    ("Shlomo Artzi", "שלמה ארצי", "תרצה"),
    ("Uzi Fox", "עוזי פוקס", "אור"),
    ("Idan Raichel", "עידן רייכל", "ממעמקים"),
    ("Arik Einstein", "אריק איינשטיין", "אוהב להיות בבית"),
    ("Omer Adam", "עומר אדם", "נמס ממך"),
]
last = [0.0]


def get(url, timeout=20):
    wait = last[0] + 1.5 - time.time()
    if wait > 0:
        time.sleep(wait)
    last[0] = time.time()
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept-Language": "he,en;q=0.8"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.status, r.headers.get("Content-Type", ""), r.read().decode("utf-8", "replace")


def wikidata_prfid(name):
    q = urllib.parse.quote(name)
    for lang in ("he", "en"):
        _, _, t = get(f"https://www.wikidata.org/w/api.php?action=wbsearchentities&search={q}&language={lang}&format=json&limit=5")
        for hit in json.loads(t).get("search", []):
            _, _, c = get(f"https://www.wikidata.org/w/api.php?action=wbgetclaims&entity={hit['id']}&property=P4034&format=json")
            claims = json.loads(c).get("claims", {}).get("P4034", [])
            if claims:
                return hit["id"], claims[0]["mainsnak"]["datavalue"]["value"]
    return None, None


def norm(s):
    s = html.unescape(s)
    s = re.sub(r"[\u0591-\u05C7]", "", s)  # niqqud
    s = re.sub(r"[^\w\u05D0-\u05EA ]", " ", s)
    return re.sub(r"\s+", " ", s).strip().lower()


def find_song(prfid, title):
    want = norm(title)
    for page in range(1, 9):
        url = f"https://shironet.mako.co.il/artist?type=works&lang=1&prfid={prfid}" + (f"&page={page}" if page > 1 else "")
        status, ctype, t = get(url)
        if page == 1:
            info = f"list HTTP {status}, {len(t)} chars, {'html' if 'html' in ctype else ctype}"
            if "wrkid=" not in t:
                return None, info + ", no song links (blocked or different page)", t[:300]
        for m in re.finditer(r'href="(/artist\?type=lyrics[^"]*?wrkid=(\d+)[^"]*)"[^>]*>(.*?)</a>', t, re.S):
            text = norm(re.sub("<[^>]+>", "", m.group(3)))
            if text and text == want:
                return m.group(2), info + f", found on page {page}", ""
        if f"page={page + 1}" not in t:
            break
    return None, info + ", song not in the list", ""


def credits(prfid, wrkid):
    status, _, t = get(f"https://shironet.mako.co.il/artist?type=lyrics&lang=1&prfid={prfid}&wrkid={wrkid}")
    found = re.findall(r"<b>\s*((?:מילים ולחן|מילים|לחן|תרגום|עיבוד)\s*:\s*[^<]{1,120})</b>", t)
    return status, [html.unescape(re.sub(r"\s+", " ", f)).strip() for f in found]


def main():
    out = ["| Song | Wikidata → Shironet ID | Song list | Credits |", "|---|---|---|---|"]
    ids = {}
    for en, he, title in SONGS:
        try:
            if en not in ids:
                ids[en] = wikidata_prfid(en)
                if ids[en][1] is None:
                    ids[en] = wikidata_prfid(he)
            qid, prfid = ids[en]
            if not prfid:
                out.append(f"| {he} – {title} | none on Wikidata | | |")
                continue
            wrkid, info, sample = find_song(prfid, title)
            if not wrkid:
                out.append(f"| {he} – {title} | {qid} → {prfid} | {info} {html.escape(sample[:120])} | |")
                continue
            status, cr = credits(prfid, wrkid)
            out.append(f"| {he} – {title} | {qid} → {prfid} | {info} | HTTP {status}: {'; '.join(cr) or 'none found'} |")
        except Exception as e:  # noqa: BLE001
            out.append(f"| {he} – {title} | error | {type(e).__name__}: {str(e)[:120]} | |")
    text = "\n".join(out) + "\n"
    open(sys.argv[1], "w", encoding="utf-8").write(text)
    print(text)


if __name__ == "__main__":
    main()
