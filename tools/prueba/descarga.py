"""Traduce files/prueba.docx (lo crea la versión de prueba con DocxBuilder) en Google Traductor dentro del navegador de la app y lo descarga (necesita la app con depuración web)."""
import json,subprocess,sys,time,urllib.request,websocket
P='io.github.invisibleting.shorekeeper'; sh=lambda c: subprocess.run(c,shell=True,capture_output=True,text=True).stdout.strip()
D=f'/data/data/{P}/files/prueba.docx'; sh(f'adb pull {D} salida/original.docx'); print('original',sh('ls -la salida/original.docx'))
sh(f'adb forward tcp:9222 localabstract:webview_devtools_remote_{sh("adb shell pidof "+P)}')
for _ in range(20):
    try:
        L=[p for p in json.load(urllib.request.urlopen('http://127.0.0.1:9222/json')) if 'google' in p['url']]
        if L: break
    except Exception as e: print('espero',e)
    time.sleep(3)
print('página',L[0]['url'][:120]); ws=websocket.create_connection(L[0]['webSocketDebuggerUrl'],suppress_origin=True,timeout=60); n=0
red={}
def ve(r):
    m,q=r.get('method',''),r.get('params',{})
    if m=='Network.requestWillBeSent' and q['request']['method']=='POST': red[q['requestId']]=[q['request']['url'],q['request'].get('postData','')[:300],0,0]
    if m=='Network.responseReceived' and q['requestId'] in red: red[q['requestId']][2]=q['response']['status']
    if m=='Network.loadingFinished' and q['requestId'] in red: red[q['requestId']][3]=q['encodedDataLength']
def cdp(m,**a):
    global n; n+=1; ws.send(json.dumps({'id':n,'method':m,'params':a}))
    while True:
        r=json.loads(ws.recv())
        if r.get('id')==n: return r.get('result') or r
        ve(r)
js=lambda s: cdp('Runtime.evaluate',expression=s,returnByValue=True,userGesture=True).get('result',{}).get('value')
cdp('Log.enable'); cdp('Runtime.enable'); print('motor',js('navigator.userAgent')); print('conserva blobs:',js('!!window.__skBlobs'))
# avisa cuándo la página suelta el archivo
js("(function(){var r=URL.revokeObjectURL;window.__rev=[];URL.revokeObjectURL=function(u){window.__rev.push(Math.round(performance.now())+' '+u);return r.apply(URL,arguments)}})()")
btn="(function(t){return [].slice.call(document.querySelectorAll('button')).filter(function(b){return b.offsetParent&&t.test(b.innerText+' '+(b.ariaLabel||''))})[0]})"
def una(sl,tl,D=D,n=''):
    red.clear(); js(f"location.href='https://translate.google.com/?sl={sl}&tl={tl}&op=docs'"); time.sleep(12); print('=====',n,sl,tl,js('location.href'))
    root=cdp('DOM.getDocument',depth=-1)['root']['nodeId']
    for x in cdp('DOM.querySelectorAll',nodeId=root,selector='input[type=file]')['nodeIds']:
        a=cdp('DOM.getAttributes',nodeId=x).get('attributes',[])
        if any('openxml' in str(v) for v in a): cdp('DOM.setFileInputFiles',nodeId=x,files=[D]); break
    time.sleep(3); print('botones',js("JSON.stringify([].slice.call(document.querySelectorAll('button')).filter(function(b){return b.offsetParent}).map(function(b){return b.innerText+'|'+(b.ariaLabel||'')}))"))
    if not espera(r'/^\s*(Traducir|Translate)\s*$/i',20): return
    cdp('Network.enable',maxPostDataSize=2000)
    print('traducir',js(btn+r"(/^\s*(Traducir|Translate)\s*$/i).outerHTML.slice(0,160)")); js(btn+r'(/^\s*(Traducir|Translate)\s*$/i).click()')
    if not espera('/Descargar trad|Download trans/i',90): return
    print('idiomas',js("document.body.innerText")[:400].replace(chr(10),' / '))
    js(btn+'(/Descargar trad|Download trans/i).click()'); time.sleep(1.5); subprocess.run(f'adb exec-out screencap -p > salida/02-aviso-{sl}.png',shell=True); time.sleep(6)
    for k,v in list(red.items()):
        if 'batchexecute' in v[0]:
            q=str(cdp('Network.getRequestPostData',requestId=k).get('postData','')); b=str(cdp('Network.getResponseBody',requestId=k).get('body','')); print('  pide',len(q),q[:120],'...',q[-260:]); print('  responde',len(b),b[:160].replace(chr(10),' '),'...',b[-260:].replace(chr(10),' '))
    print('conservados',js("JSON.stringify(Object.keys(window.__skBlobs||{}).map(function(u){return u+' '+window.__skBlobs[u].size}))"))
    f='"/sdcard/Download/Shorekeeper/Prueba (traducido).docx"'; sh(f"adb pull {f} salida/traducido-{n}{sl}-{tl}.docx"); print(sh(f"unzip -p salida/traducido-{n}{sl}-{tl}.docx word/document.xml | sed 's/<[^>]*>/ /g' | tr -s ' ' | cut -c1-500")); sh(f"adb shell 'rm {f}'")
def espera(rx,s):
    for _ in range(s):
        if js(btn+f'({rx}) ? 1 : 0'): return True
        time.sleep(1)
    print('no apareció',rx,js("document.body.innerText")[:500])
from docx import Document
T=['喬桑把手機放在桌上，看見窗外的雨越下越大。','她點了點頭，心裡卻有一點緊張。','比賽明天早上九點開始，所有人都必須準時到場。']; I=['She put the phone on the table and looked at the rain.','He did not answer and slowly opened the letter.','The match starts tomorrow at nine in the morning.']
for nom,t,c in (('word',T,'第1章 新的開始'),('ingles',I,'Chapter 1 A new start')):
    d=Document(); d.add_heading(c,1); [d.add_paragraph(x) for x in t*4]; d.save(nom+'.docx'); X=f'/data/data/{P}/files/{nom}.docx'; sh(f'adb push {nom}.docx /data/local/tmp/p.docx'); sh(f'adb shell "cp /data/local/tmp/p.docx {X}; chown $(adb shell stat -c %U /data/data/{P}) {X}; restorecon {X}; chmod 644 {X}"')
    una('auto','es',X,nom)
una('auto','es',D,'app')
js("location.href='https://translate.google.com/?sl=zh-TW&tl=es&op=translate&text=%E5%A5%B9%E9%BB%9E%E4%BA%86%E9%BB%9E%E9%A0%AD'"); time.sleep(12); print('texto suelto:',js("document.body.innerText")[:400].replace(chr(10),' / '))
