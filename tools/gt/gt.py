import re,zipfile,io,time,docx
from playwright.sync_api import sync_playwright
src=open('app/src/main/java/io/github/invisibleting/shorekeeper/DocxBuilder.kt').read()
NS='xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"'
HDR='<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
def part(name):
    s=src[src.index(f'add("{name}", """')+len(f'add("{name}", """'):]; s=s[:s.index('""")')]
    return re.sub(r'\$\{if.*?\}\n','\n',s.replace('$hdr',HDR).replace('$ns',NS))
T='清晨的阳光照在小山村里，少年背着竹篓走出家门，他抬头看了看远处的青山，心中默默想着昨夜的那个梦。'
def p(t,st=None): return '<w:p>'+(f'<w:pPr><w:pStyle w:val="{st}"/></w:pPr>' if st else '')+f'<w:r><w:t xml:space="preserve">{t}</w:t></w:r></w:p>'
def ours(links=True,chs=3,es=True,pars=12):
    b=p('御獸系巫師','Title')+p('作者')
    if es: b+=p('Creado con Shorekeeper')+p('Sinopsis','Heading1')+p(T)+p('Índice','Heading1')
    if links: b+=''.join(f'<w:p><w:hyperlink w:anchor="cap{i}"><w:r><w:t>第{i}章 少年</w:t></w:r></w:hyperlink></w:p>' for i in range(1,chs+1))
    for i in range(1,chs+1): b+=p(f'第{i}章 少年','Heading1')+p(T)*pars
    b+='<w:sectPr><w:pgSz w:w="11906" w:h="16838"/></w:sectPr>'
    o=io.BytesIO(); z=zipfile.ZipFile(o,'w',zipfile.ZIP_DEFLATED)
    for n in('[Content_Types].xml','_rels/.rels','word/_rels/document.xml.rels','word/styles.xml'): z.writestr(n,part(n))
    z.writestr('word/document.xml',f'{HDR}\n<w:document {NS}><w:body>{b}</w:body></w:document>'); z.close(); return o.getvalue()
def simple(t=T):
    d=docx.Document(); d.add_heading('第一章',1); [d.add_paragraph(t) for _ in range(12)]; o=io.BytesIO(); d.save(o); return o.getvalue()
def text(b):
    x=zipfile.ZipFile(io.BytesIO(b)).read('word/document.xml').decode('utf-8','replace'); return ' '.join(re.sub('<[^>]+>',' ',x).split())
MOB='Mozilla/5.0 (Linux; Android 15; motorola edge 60 fusion) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36'
def run(pw,name,data,sl='auto',mobile=False,net=False):
    br=pw.chromium.launch(args=['--disable-blink-features=AutomationControlled']); c=br.new_context(accept_downloads=True,locale='es-ES',**({'user_agent':MOB,'viewport':{'width':412,'height':915},'is_mobile':True,'has_touch':True} if mobile else {'viewport':{'width':1280,'height':900}})); g=c.new_page()
    log=[]
    def rs(r):
        if r.request.method=='POST' and 'google' in r.url and 'log' not in r.url.split('?')[0]:
            try: n=len(r.body())
            except Exception: n=-1
            log.append((r.status,r.url[:230],n,(r.request.post_data_buffer or b'')[:500] if net else ''))
    g.on('response',rs)
    try:
        g.goto(f'https://translate.google.com/?sl={sl}&tl=es&op=docs',wait_until='load'); time.sleep(4)
        for b in('Aceptar todo','Rechazar todo','Accept all'):
            q=g.get_by_role('button',name=b)
            if q.count(): q.first.click(); time.sleep(4); break
        g.set_input_files('input[type=file]',{'name':'御獸系巫師 (para traducir).docx','mimeType':'application/vnd.openxmlformats-officedocument.wordprocessingml.document','buffer':data}); time.sleep(3)
        g.get_by_role('button',name=re.compile('^(Traducir|Translate)$')).last.click()
        q=g.get_by_role('button',name=re.compile('Descargar traducción|Download translation')); q.last.wait_for(timeout=90000)
        with g.expect_download(timeout=40000) as d: q.last.click()
        r=open(d.value.path(),'rb').read(); tx=text(r); zh=len(re.findall('[\u4e00-\u9fff]',tx))
        print('##',name,'| sl',sl,'| móvil',mobile,'| entra',len(data),'sale',len(r),'iguales' if r==data else 'distintos','| chino restante',zh,'|',tx[:130],flush=True)
    except Exception as e: print('##',name,'ERROR',str(e)[:300].replace('\n',' '),flush=True); print('   ',g.inner_text('body')[:400].replace('\n',' / '))
    for l in log: print('    ',l)
    br.close()

def run2(pw,name,data,fn,mime,sl='auto',tl='es'):
    br=pw.chromium.launch(channel='chrome',args=['--disable-blink-features=AutomationControlled']); c=br.new_context(accept_downloads=True,locale='es-ES',viewport={'width':1280,'height':900}); g=c.new_page()
    try:
        g.goto(f'https://translate.google.com/?sl={sl}&tl={tl}&op=docs',wait_until='load'); time.sleep(4)
        g.set_input_files('input[type=file]',{'name':fn,'mimeType':mime,'buffer':data}); time.sleep(3)
        g.get_by_role('button',name=re.compile('^(Traducir|Translate)$')).last.click()
        q=g.get_by_role('button',name=re.compile('Descargar traducción|Download translation|Ver traducción')); q.last.wait_for(timeout=60000)
        with g.expect_download(timeout=40000) as d: q.last.click()
        r=open(d.value.path(),'rb').read(); print('##',name,sl,tl,'entra',len(data),'sale',len(r),'IGUAL' if r==data else 'DISTINTO',flush=True)
        if r!=data and r[:2]==b'PK':
            z=zipfile.ZipFile(io.BytesIO(r)); print('   ',[re.sub('<[^>]+>',' ',z.read(n).decode('utf8','replace'))[:250] for n in z.namelist() if re.search('sharedStrings|slide1.xml$|document.xml$|sheet1.xml$',n)])
        elif r!=data: open('o.pdf','wb').write(r); import subprocess; print('   ',subprocess.run('pdftotext o.pdf - | head -12',shell=True,capture_output=True,text=True).stdout)
    except Exception as e: print('##',name,'ERROR',str(e)[:200].replace('\n',' ')); print('   ',g.inner_text('body')[:500].replace('\n',' / '),flush=True)
    br.close()
import openpyxl,pptx,subprocess
E='The boy left the house in the morning and looked at the distant mountains.'
def xl(t):
    w=openpyxl.Workbook(); a=w.active; [a.append([t]) for _ in range(12)]; o=io.BytesIO(); w.save(o); return o.getvalue()
def pp(t):
    w=pptx.Presentation(); a=w.slides.add_slide(w.slide_layouts[1]); a.shapes.title.text=t; a.placeholders[1].text=t; o=io.BytesIO(); w.save(o); return o.getvalue()
open('a.html','w').write('<meta charset=utf8>'+f'<p>{E}</p>'*10)
with sync_playwright() as pw:
    b=pw.chromium.launch(); g=b.new_page(); g.goto('file:///'+__import__('os').getcwd()+'/a.html'); g.pdf(path='a.pdf'); b.close()
    O='application/vnd.openxmlformats-officedocument.'
    run2(pw,'xlsx',xl(E),'a.xlsx',O+'spreadsheetml.sheet','en'); run2(pw,'xlsx zh',xl(T),'a.xlsx',O+'spreadsheetml.sheet')
    run2(pw,'pptx',pp(E),'a.pptx',O+'presentationml.presentation','en')
    run2(pw,'pdf',open('a.pdf','rb').read(),'a.pdf','application/pdf','en')
    run2(pw,'docx a frances',simple(E),'a.docx',O+'wordprocessingml.document','en','fr')
