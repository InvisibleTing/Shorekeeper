"""Crea datos de prueba (novelas locales) para el teléfono virtual."""
import json,hashlib,os,sys
out=sys.argv[1]; sha=lambda s: hashlib.sha1(s.encode()).hexdigest()[:24]
os.makedirs(out+'/files',exist_ok=True); os.makedirs(out+'/shared_prefs',exist_ok=True)
nov=[]
for i in range(12):
    path=f'paste:prueba{i}'; k=sha('local|'+path); d=f'{out}/files/novels/{k}'; os.makedirs(d+'/ch',exist_ok=True)
    chs=[]
    for c in range(120 if i==0 else 8):
        p=f'local:txt:{c}'; chs.append({'n':f'Capítulo {c+1}: La orilla','p':p,'dl':True})
        json.dump({'p':[f'Párrafo {x+1}. La luna caía despacio sobre la orilla y el viento no respondió. ¿Quién eres?, preguntó ella.' for x in range(30)]},open(f'{d}/ch/{sha(p)}.json','w'))
    json.dump(chs,open(d+'/chapters.json','w'))
    nov.append({'key':k,'src':'local','path':path,'title':f'Novela de prueba {i+1}','author':'Autora','cover':'','summary':'Una historia de prueba junto al mar.','genres':'','status':'','lib':True,'cat':'','added':1700000000000+i,'lastAt':1766000000000 if i==0 else 0,'lastCh':0 if i==0 else -1,'lastPos':0,'total':len(chs),'read':0,'dl':len(chs),'new':0,'checked':0,'origin':''})
# Una novela de internet con capítulos y traducciones guardadas (para probar «Liberar espacio»)
k=sha('prueba|web'); d=f'{out}/files/novels/{k}'; os.makedirs(d+'/ch',exist_ok=True); os.makedirs(d+'/tr',exist_ok=True); chs=[]
for c in range(30):
    p=f'/web/{c}'; chs.append({'n':f'Capítulo {c+1}','p':p,'dl':True}); t={'p':['El mar volvió a la orilla. '*20 for x in range(60)]}
    json.dump(t,open(f'{d}/ch/{sha(p)}.json','w')); json.dump({'v':2,**t},open(f"{d}/tr/{sha('es|'+p)}.json",'w'))
json.dump(chs,open(d+'/chapters.json','w'))
nov.append({**nov[0],'key':k,'src':'prueba','path':'web','title':'Novela de internet','total':30,'read':0,'dl':30})
# Una novela en tres partes: la 1 va por el final (capítulo corto), la 2 tiene la mejor portada y la 3 la trae en blanco
import zlib,struct
def png(p,w,h,f):
    raw=b''.join(b'\0'+b''.join(bytes(f(x,y)) for x in range(w)) for y in range(h)); c=lambda t,d: struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d))
    open(p,'wb').write(b'\x89PNG\r\n\x1a\n'+c(b'IHDR',struct.pack('>IIBBBBB',w,h,8,2,0,0,0))+c(b'IDAT',zlib.compress(raw))+c(b'IEND',b''))
mar=lambda w,h: (lambda x,y:(20+60*y//h,60+120*x//w,150+90*y//h) if (x*6//w+y*8//h)%2 else (230*x//w,150,90+140*y//h))
png(out+'/files/p1.png',150,200,mar(150,200)); png(out+'/files/p2.png',450,640,mar(450,640)); png(out+'/files/p3.png',300,420,lambda x,y:(246,246,246) if 120<y<200 and 80<x<220 else (250,250,250))
F='file:///data/data/io.github.invisibleting.shorekeeper/files/'
for i,(r,c) in enumerate((('(1-8)','p1.png'),('(9-16)','p2.png'),('(17-24)','p3.png'))):
    n=nov[4+i]; n.update(title='Mascotas del mar '+r,cover=F+c)
    if i==0: n.update(lastCh=7,lastAt=1765000000000); json.dump({'p':['Ya casi amanece.','Fin de la primera parte.']},open(f"{out}/files/novels/{n['key']}/ch/{sha('local:txt:7')}.json",'w'))
json.dump({'novels':nov,'history':[nov[0]['key']]},open(out+'/files/library.json','w'))
open(out+'/shared_prefs/shorekeeper.xml','w').write('''<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map><boolean name="guideSeen" value="true" /><boolean name="splash" value="false" /><boolean name="autoUpdate" value="false" /><string name="language">es</string>
<string name="aiProviders">[{&quot;id&quot;:&quot;gemini&quot;,&quot;key&quot;:&quot;CLAVE-DE-PRUEBA-123456789&quot;,&quot;enabled&quot;:false}]</string></map>''')
