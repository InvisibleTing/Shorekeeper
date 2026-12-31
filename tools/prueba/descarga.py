"""Traduce un DOCX en Google Traductor dentro del navegador de la app y lo descarga (necesita la app con depuración web)."""
import json,subprocess,sys,time,urllib.request,zipfile,websocket
P='io.github.invisibleting.shorekeeper'; sh=lambda c: subprocess.run(c,shell=True,capture_output=True,text=True).stdout.strip()
w='xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"'
ps=[('Heading1' if i%8==0 else '',f'第{i//8+1}章 神寵' if i%8==0 else '月光落在海岸上，少女安靜地看著遠方的大海。') for i in range(80)]
doc=f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document {w}><w:body>'+''.join(f'<w:p><w:pPr><w:pStyle w:val="{s}"/></w:pPr><w:r><w:t>{t}</w:t></w:r></w:p>' if s else f'<w:p><w:r><w:t>{t}</w:t></w:r></w:p>' for s,t in ps)+'</w:body></w:document>'
with zipfile.ZipFile('prueba.docx','w',zipfile.ZIP_DEFLATED) as z:
    z.writestr('[Content_Types].xml','<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>')
    z.writestr('_rels/.rels','<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>')
    z.writestr('word/document.xml',doc)
D=f'/data/data/{P}/files/prueba.docx'; sh(f'adb push prueba.docx /data/local/tmp/p.docx'); sh(f'adb shell "cp /data/local/tmp/p.docx {D}; chown $(adb shell stat -c %U /data/data/{P}) {D}; restorecon {D}; chmod 644 {D}"')
sh(f'adb forward tcp:9222 localabstract:webview_devtools_remote_{sh("adb shell pidof "+P)}')
for _ in range(20):
    try:
        L=[p for p in json.load(urllib.request.urlopen('http://127.0.0.1:9222/json')) if 'google' in p['url']]
        if L: break
    except Exception as e: print('espero',e)
    time.sleep(3)
print('página',L[0]['url'][:120]); ws=websocket.create_connection(L[0]['webSocketDebuggerUrl'],suppress_origin=True,timeout=60); n=0
def cdp(m,**a):
    global n; n+=1; ws.send(json.dumps({'id':n,'method':m,'params':a}))
    while True:
        r=json.loads(ws.recv())
        if r.get('id')==n: return r.get('result') or r
        if r.get('method','').startswith(('Log.','Runtime.console')): print('  consola:',json.dumps(r['params'],ensure_ascii=False)[:400])
js=lambda s: cdp('Runtime.evaluate',expression=s,returnByValue=True,userGesture=True).get('result',{}).get('value')
cdp('Log.enable'); cdp('Runtime.enable'); print('motor',js('navigator.userAgent')); print('conserva blobs:',js('!!window.__skBlobs'))
# avisa cuándo la página suelta el archivo
js("(function(){var r=URL.revokeObjectURL;window.__rev=[];URL.revokeObjectURL=function(u){window.__rev.push(Math.round(performance.now())+' '+u);return r.apply(URL,arguments)}})()")
btn="(function(t){return [].slice.call(document.querySelectorAll('button')).filter(function(b){return b.offsetParent&&t.test(b.innerText+' '+(b.ariaLabel||''))})[0]})"
root=cdp('DOM.getDocument',depth=-1)['root']['nodeId']; f=cdp('DOM.querySelectorAll',nodeId=root,selector='input[type=file]')['nodeIds']; print('campos de archivo',len(f))
for x in f:
    a=cdp('DOM.getAttributes',nodeId=x).get('attributes',[]); print('  ',a[:12])
    if any('doc' in str(v) for v in a): print(cdp('DOM.setFileInputFiles',nodeId=x,files=[D])); break
def espera(rx,s):
    for _ in range(s):
        if js(btn+f'({rx}) ? 1 : 0'): return True
        time.sleep(1)
    print('no apareció',rx,js("document.body.innerText")[:500])
if espera('/^\\s*(Traducir|Translate)/i',20): print('traducir',js(btn+'(/^\\s*(Traducir|Translate)/i).click()'))
if espera('/Descargar trad|Download trans/i',90):
    print('descargar',js("window.__t0=Math.round(performance.now());"+btn+'(/Descargar trad|Download trans/i).click()')); time.sleep(1.5)
    subprocess.run('adb exec-out screencap -p > salida/02-aviso.png',shell=True); time.sleep(5); print('clic en',js('window.__t0'),'conservados',js('JSON.stringify(Object.keys(window.__skBlobs||{}))'))
