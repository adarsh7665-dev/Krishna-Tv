(()=>{
if(document.getElementById('krishna-tv-style'))return;
const style=document.createElement('style');style.id='krishna-tv-style';
style.textContent=':focus-visible,.dooplay_player_option:focus{outline:5px solid #ffdb88!important;outline-offset:1px!important}#kt{background:#101f22;color:white;min-height:100vh;padding:22px 4vw;font:18px sans-serif}#kt h1{color:#ffdb88;font:600 26px sans-serif;margin:0 0 20px}#kt section{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:14px}#kt a{display:block;background:#21383a;color:white;border-radius:8px;text-align:center;text-decoration:none;padding:9px;line-height:1.3}#kt img{height:75px;width:100%;object-fit:contain;margin-bottom:6px}#kt footer{display:flex;gap:9px;margin:20px 0}';
document.head.appendChild(style);
if(location.pathname.startsWith('/channel/')){
 const records=new Map();
 for(const card of document.querySelectorAll('article')){
 const a=card.querySelector('h3 a[href*="/live/"],a[href*="/live/"]'), img=card.querySelector('img');
 if(!a)continue;
 const title=card.querySelector('h3')?.textContent.trim()||img?.alt||a.textContent.trim();if(title)records.set(a.href,[title,img?.dataset.src||img?.dataset.lazySrc||img?.currentSrc||img?.src]);}
 if(!records.size)return;
 const pages=[...new Set([...document.querySelectorAll('a[href]')].map(a=>a.href).filter(h=>new URL(h).origin===location.origin && new URL(h).pathname.replace(/\/page\/\d+\/?$/,'/').replace(/\/$/,'')===location.pathname.replace(/\/page\/\d+\/?$/,'/').replace(/\/$/,'') && h!==location.href && !h.includes('#')))];
 const panel=document.createElement('main');panel.id='kt';const heading=document.createElement('h1');heading.textContent=({'movie-channels':'Movies',malayalam:'Malayalam',tamil:'Tamil',hindi:'Hindi'})[location.pathname.split('/')[2]];panel.append(heading);
 const section=document.createElement('section');panel.append(section);
 for(const [url,[name,logo]] of records){const a=document.createElement('a');a.href=url;if(logo){const i=document.createElement('img');i.src=logo;i.alt='';a.append(i);}a.append(document.createTextNode(name));section.append(a);}
 const footer=document.createElement('footer');for(const url of pages){let a=document.createElement('a');a.href=url;a.textContent='Page '+(url.match(/\/page\/(\d+)/)?.[1]||'1');footer.append(a);}panel.append(footer);
 document.body.replaceChildren(panel);document.body.style.cssText='margin:0;background:#101f22;overflow:auto';(Array.from(section.children).find(a=>a.href===window.krishnaFocus)||section.firstElementChild)?.focus();
}else{
 const options=Array.from(document.querySelectorAll('.dooplay_player_option,li[data-post][data-nume]'));options.forEach((el,i)=>{el.tabIndex=0;el.setAttribute('role','button');el.addEventListener('keydown',e=>{if(e.key==='Enter'){e.preventDefault();el.click();}if(['ArrowDown','ArrowUp'].includes(e.key)){let next=options[i+(e.key==='ArrowDown'?1:-1)];if(next){e.preventDefault();next.focus();}}});});if(options.length)options[0].focus();
}
})();