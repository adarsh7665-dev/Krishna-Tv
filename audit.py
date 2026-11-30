import concurrent.futures, re, json
from urllib.parse import urljoin
import requests
from bs4 import BeautifulSoup
from pathlib import Path

def get(url):
    r=requests.get(url,timeout=8,stream=True)
    r.raise_for_status()
    with r:
        return next(r.iter_content(131072),b'').decode(errors='replace')
def probe(row):
    name,url=row
    try:
        manifest=get(url)
        variants=[]
        lines=manifest.splitlines()
        for i,line in enumerate(lines[:-1]):
            m=re.search(r'RESOLUTION=\d+x(\d+)',line)
            if m and int(m[1])>=720 and not lines[i+1].startswith('#'):
                variants.append((int(m[1]),urljoin(url,lines[i+1])))
        for height,variant in sorted(variants,reverse=True):
            media=get(variant)
            segment=next((line for line in media.splitlines() if line and not line.startswith('#')),None)
            if segment and media.startswith('#EXTM3U'):
                with requests.get(urljoin(variant,segment),timeout=8,stream=True) as res:
                    res.raise_for_status()
                    if next(res.iter_content(64),b''):
                        return [name,height,"manifest and segment reachable",variant] if '?' not in variant else [name,height,"manifest and segment reachable"]
        return [name,None,"no confirmed HD variant"]
    except Exception as e:
        return [name,None,type(e).__name__]
rows=set()
pattern=re.compile(r'Mazhavil|Surya (Comedy|Movies)|Asianet Movies|Movies Now|Star Movies|Sony Pix|Zee Cinema|Sun Movies|Channel V\\b',re.I)
for url in ['https://iptv-org.github.io/iptv/languages/'+l+'.m3u' for l in ['mal','tam','hin','eng']] + ['https://raw.githubusercontent.com/iptv-org/iptv/master/streams/in.m3u']:
    body=requests.get(url,timeout=15).text
    name=''
    for line in body.splitlines():
        if line.startswith('#EXTINF:'): name=line.split(',')[-1]
        elif line.startswith('http') and pattern.search(name): rows.add((name,line))
report=list(concurrent.futures.ThreadPoolExecutor(10).map(probe,sorted(rows)))
for page in ['live/mollywood-plus/','live/mollywood-tv/','live/mazhavil-hd/','channel/international-tv/']:
    try:
        url='https://bhoomtv.org/'+page
        doc=BeautifulSoup(get(url),'html.parser')
        choices=doc.select('li[data-post][data-nume]')
        report.append([page,'options',len(choices),'tiles',len(doc.select('article'))])
        for el in choices:
            title=el.select_one('.title')
            if title and pattern.search(title.get_text()):
                try:
                    r=requests.post(urljoin(url,'/wp-admin/admin-ajax.php'),data={'action':'doo_player_ajax','post':el.get('data-post'),'type':el.get('data-type'),'nume':el.get('data-nume')},headers={'Referer':url},timeout=6)
                    embed=r.json().get('embed_url','')
                    report.append(probe((title.get_text(),embed)) if '.m3u8' in embed and embed.startswith('http') else [title.get_text(),'embedded player; no direct HLS verified'])
                except Exception as e: report.append([title.get_text(),type(e).__name__])
    except Exception as e: report.append([page,type(e).__name__])
Path('audit-result.json').write_text(json.dumps(report,indent=2))
