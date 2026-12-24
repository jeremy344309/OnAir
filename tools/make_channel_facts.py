"""Makes the small channel facts table from the public-domain iptv-org database (Unlicense).
usage: python3 -I make_channel_facts.py <dir with channels.csv feeds.csv logos.csv> <out: app/src/main/assets/tv/channel_facts.bin (gzip)>
Files: https://raw.githubusercontent.com/iptv-org/database/master/data/{channels,feeds,logos}.csv
Columns: id, names (;), country, categories (;), languages (;), feeds with their own language (feed=lang,...), logo link.
Left out: adult channels, closed channels."""
import csv,gzip,sys,collections
d,out=sys.argv[1:3]
R=lambda n:csv.DictReader(open(f'{d}/{n}.csv',encoding='utf-8'))
feeds=collections.defaultdict(list)
for r in R('feeds'): feeds[r['channel']].append(r)
logos={}
for r in R('logos'):
    # The first plain picture in use; the channel's own before one feed's.
    if r['in_use']!='TRUE' or r['format'] in('SVG',''): continue
    k=r['channel']
    if k not in logos or (logos[k][1] and not r['feed']): logos[k]=(r['url'],r['feed'])
n=0
with gzip.GzipFile(out,'wb',9,mtime=0) as g:
    for r in R('channels'):
        if r['is_nsfw']=='TRUE' or 'xxx' in r['categories'] or r['closed']: continue
        f=feeds[r['id']]; main=next((x for x in f if x['is_main']=='TRUE'),f[0] if f else None)
        lang=main['languages'] if main else ''
        own=','.join(f"{x['id']}={x['languages']}" for x in f if x['languages']!=lang)
        names=';'.join(x for x in [r['name']]+r['alt_names'].split(';') if x)
        g.write(('\t'.join(s.replace('\t',' ') for s in(r['id'],names,r['country'],r['categories'],lang,own,logos.get(r['id'],('',''))[0]))+'\n').encode()); n+=1
print(n,'channels')
