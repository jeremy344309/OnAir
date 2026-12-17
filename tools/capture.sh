#!/bin/bash
# Saves sample answers from the public music sites used for song details (for parser tests).
set -u
UA="OnAir/fixture-capture (https://github.com/jeremy344309/OnAir)"
mkdir -p out
g() { curl -sS -L --max-time 30 -A "$UA" -o "out/$1" -w "$1 %{http_code} %{size_download}\n" "$2"; sleep 1.2; }
W=https://he.wikipedia.org/w/api.php
enc() { python3 -c "import urllib.parse,sys;print(urllib.parse.quote(sys.argv[1]))" "$1"; }
for t in "עינב_(שיר)" "יהיה_לנו_טוב" "לעיתים" "ואם_פרידה" "ג'יין_בורדו_(אלבום)" "מוזיקה_ושקט" "רעש_רק_רעש._ק." "ירושלים_של_זהב" "אני_ואתה_(שיר)"; do
  n=$(echo "$t" | md5sum | cut -c1-6)
  g "wt_$n.json" "$W?action=parse&format=json&prop=wikitext|revid&redirects=1&page=$(enc "$t")"
  g "html_$n.json" "$W?action=parse&format=json&prop=text|revid&redirects=1&page=$(enc "$t")"
  echo "$n $t" >> out/index.txt
done
for q in "עינב ג'יין בורדו" "יהיה לנו טוב דיקלה" "לעיתים רעש" "אני ואתה אריק איינשטיין" "ירח שלמה ארצי"; do
  n=$(echo "$q" | md5sum | cut -c1-6)
  g "search_$n.json" "$W?action=query&format=json&generator=search&gsrnamespace=0&gsrlimit=6&prop=pageprops&ppprop=wikibase_item&gsrsearch=$(enc "$q")"
  echo "$n search:$q" >> out/index.txt
done
g wd_items.json "https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=labels|aliases|claims|sitelinks&languages=he|en&sitefilter=hewiki&ids=Q97214224|Q55267022|Q115120619|Q20502554|Q12405808|Q97211988"
g wd_search.json "https://www.wikidata.org/w/api.php?action=query&format=json&list=search&srnamespace=0&srsearch=$(enc 'haswbstatement:P175=Q12405808')"
g mb_isrc.json "https://musicbrainz.org/ws/2/isrc/IL5841516070?fmt=json&inc=artist-credits+releases"
g mb_raash.json "https://musicbrainz.org/ws/2/recording?fmt=json&limit=8&query=$(enc 'recording:"לעיתים" AND artist:"רעש"')"
g it_lookup.json "https://itunes.apple.com/lookup?id=1113042040&country=IL"
g it_dikla.json "https://itunes.apple.com/search?country=IL&entity=song&limit=15&term=$(enc 'דיקלה יהיה לנו טוב')"
g it_raash.json "https://itunes.apple.com/search?country=IL&entity=song&limit=15&term=$(enc 'רעש לעיתים')"
g zr_robots.txt "https://www.zemereshet.co.il/robots.txt"
curl -sS --max-time 30 -A "$UA" -o out/zr_search.html -w "zr_search %{http_code}\n" --data-urlencode "searchtxt=ערב של שושנים" https://www.zemereshet.co.il/search.asp; sleep 2
g zr_song.html "https://www.zemereshet.co.il/song.asp?id=370&perf_id=361"
curl -sS -I --max-time 30 -A "$UA" "https://coverartarchive.org/release/c314d15d-d702-4ca5-9e77-400060893a48/front-500" | head -5 > out/caa_head.txt
