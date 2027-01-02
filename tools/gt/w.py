import time,json,re,http.server,threading
from playwright.sync_api import sync_playwright
PAGE=r'''<!doctype html><html><head><meta charset=utf-8><meta name=viewport content="width=device-width"><style>#sk_gt{display:none}body{font-size:2px;line-height:1;margin:0}</style></head><body><div id=sk_gt class=notranslate></div><div id=b></div>
<script>
document.cookie='googtrans=/auto/es;path=/';
function init(){ new google.translate.TranslateElement({pageLanguage:'auto',autoDisplay:false},'sk_gt'); }
window.put=function(a){ var b=document.getElementById('b'); b.textContent=''; a.forEach(function(t){var p=document.createElement('p');p.textContent=t;b.appendChild(p);}); };
window.st=function(){ var p=[].slice.call(document.querySelectorAll('#b p')); return {n:p.length,ok:p.filter(function(x){return x.querySelector('font')}).length,cls:document.documentElement.className,c:(document.querySelector('select.goog-te-combo')||{}).value}; };
window.get=function(){ return [].slice.call(document.querySelectorAll('#b p')).map(function(x){return x.textContent}); };
</script><script src="https://translate.google.com/translate_a/element.js?cb=init"></script></body></html>'''
class H(http.server.BaseHTTPRequestHandler):
    def log_message(s,*a): pass
    def do_GET(s): b=PAGE.encode(); s.send_response(200); s.send_header('Content-Type','text/html; charset=utf-8'); s.end_headers(); s.wfile.write(b)
threading.Thread(target=http.server.HTTPServer(('127.0.0.1',8000),H).serve_forever,daemon=True).start()
L=['清晨的阳光照在小山村里，少年背着竹篓走出家门。','他抬头看了看远处的青山，心中默默想着昨夜的那个梦。','「你要去哪裡？」老人問道。','少年笑了笑，沒有回答，只是握緊了手中的木劍。','……','御獸師協會的大門緩緩打開，一隻巨大的白虎走了出來。','她心裡有一點緊張，但還是點了點頭。']
with sync_playwright() as pw:
    br=pw.chromium.launch(); g=br.new_page(viewport={'width':412,'height':915}); R=[]
    g.on('response',lambda r: R.append((r.status,r.url[:110],r.request.method)) if 'translate' in r.url else None)
    g.goto('http://127.0.0.1:8000/'); time.sleep(5); print('##',g.evaluate('st()'),R); R.clear()
    T=time.time(); tot=0
    for n in range(120):
        a=[f'第{n}章 山村少年 {n}']+[f'{L[(n+i)%7]}{"" if i%3 else L[(n*3+i)%7]}{i}' for i in range(90)]
        tot+=sum(map(len,a)); g.evaluate('a=>put(a)',a); t=time.time()
        while time.time()-t<20:
            s=g.evaluate('st()')
            if s['ok']>=s['n']: break
            time.sleep(.15)
        o=g.evaluate('get()'); zh=sum(bool(re.search('[\u4e00-\u9fff]',x)) for x in o)
        if n<4 or n%15==0 or s['ok']<s['n'] or zh: print('##',n,round(time.time()-t,1),'s',s,'con chino',zh,o[:3] if n<4 else '',R[-2:],flush=True)
        if n>8 and zh>80: break
    print('## total',tot,'letras',round(time.time()-T),'s',len(R),'pedidos',sorted({(r[0],r[1].split('?')[0],r[2]) for r in R}))
