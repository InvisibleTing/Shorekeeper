import time
from playwright.sync_api import sync_playwright
MOB='Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36'
DES='Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36'
V="[...document.querySelectorAll('button')].filter(b=>b.offsetParent&&b.offsetWidth).map(b=>(b.innerText||b.ariaLabel||'').trim().replace(/\\n/g,' ')).filter(x=>x).slice(0,16)"
with sync_playwright() as pw:
  for n,ua,w in(('movil',MOB,412),('escritorio 412',DES,412),('escritorio 980',DES,980)):
    br=pw.chromium.launch(); c=br.new_context(user_agent=ua,viewport={'width':w,'height':900},locale='es-ES',is_mobile=True,has_touch=True); g=c.new_page()
    g.goto('https://translate.google.com/?sl=auto&tl=es&op=docs'); time.sleep(4); print('##',n,'abre',g.url,g.evaluate(V),'archivo',g.locator('input[type=file]').count())
    g.reload(); time.sleep(4); print('##',n,'refresca',g.url,g.evaluate(V),'archivo',g.locator('input[type=file]').count())
    g.goto('https://translate.google.com/?sl=auto&tl=es&op=translate'); time.sleep(4); print('##',n,'texto',g.url,g.evaluate(V)); br.close()
