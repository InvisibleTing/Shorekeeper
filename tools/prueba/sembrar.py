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
json.dump({'novels':nov,'history':[nov[0]['key']]},open(out+'/files/library.json','w'))
open(out+'/shared_prefs/shorekeeper.xml','w').write('''<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map><boolean name="guideSeen" value="true" /><boolean name="splash" value="false" /><boolean name="autoUpdate" value="false" /><string name="language">es</string>
<string name="aiProviders">[{&quot;id&quot;:&quot;gemini&quot;,&quot;key&quot;:&quot;CLAVE-DE-PRUEBA-123456789&quot;,&quot;enabled&quot;:false}]</string></map>''')
