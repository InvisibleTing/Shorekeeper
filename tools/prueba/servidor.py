"""Sitio de novelas falso para probar fallos: páginas lentas, listas cortadas y capítulos que no responden."""
import http.server,time,socketserver
S={'falla':False,'prologo':False}
class H(http.server.BaseHTTPRequestHandler):
    def log_message(s,*a): print(s.path,a[1],flush=True)
    def out(s,b,c=200):
        b=('<html><head><meta charset=utf-8><title>Novela del faro</title></head><body>'+b+'</body></html>').encode(); s.send_response(c); s.send_header('Content-Type','text/html; charset=utf-8'); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b)
    def do_GET(s):
        p=s.path
        if p.startswith('/poner/'): k,v=p[7:].split('/'); S[k]=v=='si'; return s.out('ok')
        if p.startswith('/pop'):
            n=int(p.split('page=')[1]); time.sleep(0 if n==1 else 12)
            return s.out(''.join(f'<div class=n><a href="/novela{n}-{i}">Libro {n}-{i}</a></div>' for i in range(1,19)) if n<5 else '')
        if p=='/novela': return s.out('<h1>Novela del faro</h1><ul class=ch>'+('<li><a href="/novela/ch-0">Prólogo</a></li>' if S['prologo'] else '')+''.join(f'<li><a href="/novela/ch-{i}">Capítulo {i}</a></li>' for i in range(1,11))+'</ul><a href="/novela/2">2</a>')
        if p=='/novela/2': return s.out('no',500) if S['falla'] else s.out('<ul class=ch>'+''.join(f'<li><a href="/novela/ch-{i}">Capítulo {i}</a></li>' for i in range(11,21))+'</ul>')
        if p.startswith('/novela/ch-'):
            i=int(p.split('-')[1])
            return s.out('no',500) if i>=17 else s.out(f'<div id=c>'+''.join(f'<p>Texto {k} del capítulo {i}.</p>' for k in range(1,5))+'</div>')
        s.out('',404)
class T(socketserver.ThreadingMixIn,http.server.HTTPServer): daemon_threads=True
T(('0.0.0.0',8123),H).serve_forever()
