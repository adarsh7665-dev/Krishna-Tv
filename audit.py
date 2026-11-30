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
# Discover each directory page and include every listed channel page in the audit.
pages={'live/mollywood-plus/','live/mollywood-tv/','live/mazhavil-hd/'}
for language in ['malayalam','tamil','hindi','international-tv']:
    start='https://bhoomtv.org/channel/'+language+'/'
    pending=[start]
    seen=set()
    while pending:
        listing=pending.pop()
        if listing in seen: continue
        seen.add(listing)
        try:
            response=requests.get(listing,timeout=10)
            response.raise_for_status()
            doc=BeautifulSoup(response.content,'html.parser')
            channels=set()
            for anchor in doc.select('article a[href]'):
                url=urljoin(listing,anchor['href'])
                if url.startswith('https://bhoomtv.org/live/'): channels.add(url.split('bhoomtv.org/')[1])
            pages.update(channels)
            report.append([listing,'directory entries',len(channels)])
            for anchor in doc.select('a[href]'):
                url=urljoin(listing,anchor['href'])
                if re.fullmatch(re.escape(start)+r'page/\d+/',url) and url not in seen: pending.append(url)
        except requests.RequestException as e:
            report.append([listing,'directory failed',str(e).split(' for url')[0]])
for page in sorted(pages):
    try:
        url='https://bhoomtv.org/'+page
        doc=BeautifulSoup(get(url),'html.parser')
        choices=doc.select('li[data-post][data-nume]')
        report.append([page,'options',len(choices),'tiles',len(doc.select('article'))])
        for el in choices:
            title=el.select_one('.title')
            if title:
                try:
                    r=requests.post(urljoin(url,'/wp-admin/admin-ajax.php'),data={'action':'doo_player_ajax','post':el.get('data-post'),'type':el.get('data-type'),'nume':el.get('data-nume')},headers={'Referer':url},timeout=6)
                    embed=r.json().get('embed_url','')
                    report.append(probe((title.get_text(),embed)) if '.m3u8' in embed and embed.startswith('http') else [title.get_text(),'embedded player; no direct HLS verified'])
                except Exception as e: report.append([title.get_text(),type(e).__name__])
    except Exception as e: report.append([page,type(e).__name__])
Path('audit-result.json').write_text(json.dumps(report,indent=2))
