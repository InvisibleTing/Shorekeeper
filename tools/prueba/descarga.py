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
def una(sl,tl):
    red.clear(); js(f"location.href='https://translate.google.com/?sl={sl}&tl={tl}&op=docs'"); time.sleep(12); print('=====',sl,tl,js('location.href'))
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
    for v in red.values(): print('  red',v[2],v[3],v[0][:230],'|',v[1][:200])
    print('conservados',js("JSON.stringify(Object.keys(window.__skBlobs||{}).map(function(u){return u+' '+window.__skBlobs[u].size}))"))
    f='"/sdcard/Download/Shorekeeper/Prueba (traducido).docx"'; sh(f"adb pull {f} salida/traducido-{sl}-{tl}.docx"); print(sh(f"unzip -p salida/traducido-{sl}-{tl}.docx word/document.xml | sed 's/<[^>]*>/ /g' | tr -s ' ' | cut -c1-500")); sh(f"adb shell 'rm {f}'")
def espera(rx,s):
    for _ in range(s):
        if js(btn+f'({rx}) ? 1 : 0'): return True
        time.sleep(1)
    print('no apareció',rx,js("document.body.innerText")[:500])
una('auto','es'); una('zh-TW','es'); una('zh-CN','en')
