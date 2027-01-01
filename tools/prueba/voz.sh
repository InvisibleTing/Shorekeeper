#!/usr/bin/env bash
# La voz se corta por un error: el teléfono debe poder dormirse
P=io.github.invisibleting.shorekeeper; D=/data/data/$P; mkdir -p salida
shot(){ adb exec-out screencap -p > "salida/$1.png"; echo "$1 pid=$(adb shell pidof $P)"; }
start(){ adb shell am start -W -n $P/.MainActivity >/dev/null; sleep ${1:-8}; }
back(){ adb shell input keyevent BACK; sleep ${1:-3}; }
t(){ python3 tools/prueba/tocar.py "$1" "${2:-0}"; sleep ${3:-3}; }
libros(){ rm -rf lib; adb pull $D/files lib >/dev/null 2>&1; python3 - "$@" <<'Y'
import json,sys,os
for n in json.load(open('lib/library.json'))['novels']:
    if sys.argv[1].lower() in n['title'].lower():
        f=f"lib/novels/{n['key']}/chapters.json"; c=json.load(open(f)) if os.path.exists(f) else []
        print(f"   {n['title']}: {len(c)} capítulos, {sum(x.get('r',False) for x in c)} leídos, {sum(x.get('dl',False) for x in c)} descargados, último={n['lastCh']} «{c[n['lastCh']]['n'] if 0<=n['lastCh']<len(c) else ''}» {[x['n'] for x in c][:4]}")
Y
}
adb wait-for-device; adb root; sleep 3; adb wait-for-device
adb shell setprop ro.hw_timeout_multiplier 20; adb shell stop; sleep 3; adb shell start; sleep 5; adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop init.svc.bootanim | tr -d '\r')" = stopped ] && adb shell pm path android >/dev/null 2>&1 && break; sleep 3; done; sleep 15; adb shell input keyevent 82
adb shell settings put secure immersive_mode_confirmations confirmed; adb shell settings put secure show_ime_with_hard_keyboard 0
adb shell wm size 720x1600; adb shell wm density 280
adb install -r -g app/build/outputs/apk/release/app-x86_64-release.apk
python3 tools/prueba/servidor.py > salida/servidor.txt 2>&1 &
python3 tools/prueba/sembrar.py semilla
python3 - <<'Y'
import json,hashlib,os,zipfile
sha=lambda s: hashlib.sha1(s.encode()).hexdigest()[:24]
u='http://10.0.2.2:8123/'; k=sha(f'rule:lenta|{u}novela'); d=f'semilla/files/novels/{k}'; os.makedirs(d+'/ch')
c=[{'n':f'Capítulo {i}','p':f'{u}novela/ch-{i}',**({'r':True} if i<=15 else {}),**({'dl':True} if i==15 else {})} for i in range(1,21)]
json.dump(c,open(d+'/chapters.json','w')); open(f"{d}/ch/{sha(u+'novela/ch-15')}.json",'w').write('{"p":["Texto cort')
L=json.load(open('semilla/files/library.json')); L['novels'].append({**L['novels'][0],'key':k,'src':'rule:lenta','path':u+'novela','title':'Novela del faro','total':20,'read':15,'dl':1,'lastCh':14,'lastAt':1790000000000}); L['history']=[k]; json.dump(L,open('semilla/files/library.json','w'))
json.dump([{'id':'lenta','name':'Sitio lento','lang':'es','site':u,'popular':{'url':'{site}pop?page={page}','item':'.n'},'chapters':'ul.ch a','content':'#c'}],open('semilla/files/reglas.json','w'))
x=open('semilla/shared_prefs/shorekeeper.xml').read().replace('<map>','<map><string name="liveBg">0</string><string name="liveMove">0</string><string name="pinned">rule:lenta</string><string name="readerName">Ting</string>'); open('semilla/shared_prefs/shorekeeper.xml','w').write(x)
os.makedirs('libros',exist_ok=True)
t='La marea subió despacio sobre las piedras. '*6
with zipfile.ZipFile('libros/Cuentos del mar.epub','w') as z:
    z.writestr('mimetype','application/epub+zip'); z.writestr('META-INF/container.xml','<?xml version="1.0"?><container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0"><rootfiles><rootfile full-path="O E/c.opf" media-type="application/oebps-package+xml"/></rootfiles></container>')
    N=[('cap%C3%ADtulo%201.xhtml','O E/capítulo 1.xhtml'),('Cap 2.xhtml','O E/cap 2.xhtml'),('cap3.xhtml','O E/cap3.xhtml')]
    z.writestr('O E/c.opf','<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" xmlns:dc="http://purl.org/dc/elements/1.1/" version="2.0"><metadata><dc:title>Cuentos del mar</dc:title></metadata><manifest>'+''.join(f'<item id="c{i}" href="{h}" media-type="application/xhtml+xml"/>' for i,(h,_) in enumerate(N))+'</manifest><spine>'+''.join(f'<itemref idref="c{i}"/>' for i in range(3))+'</spine></package>')
    for i,(_,f) in enumerate(N): z.writestr(f,f'<html><body><h1>Capítulo {i+1}: Cuento</h1><p>{t}</p></body></html>')
zh=''.join(f'第{i}章 山村少年\n清晨的阳光照在小山村里，少年背着竹篓走出家门，他抬头看了看远处的青山，心中默默想着昨夜的那个梦。\n' for i in range(1,6)); open('libros/Viejo chino.txt','wb').write(zh.encode('gb18030'))
open('libros/Viejo latino.txt','wb').write(''.join(f'Capítulo {i}\n¿Quién eres?, preguntó la niña con emoción mientras el barco se alejaba de la orilla.\n' for i in range(1,5)).encode('cp1252'))
Y
adb push semilla /data/local/tmp/semilla >/dev/null; U=$(adb shell stat -c %U $D | tr -d '\r')
adb shell "cp -r /data/local/tmp/semilla/* $D/ && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb shell mkdir -p /sdcard/Download/Shorekeeper; adb push libros/. /sdcard/Download/Shorekeeper/ >/dev/null
A=/sdcard/Android/data/$P/files/Download; adb shell "mkdir -p $A; echo x > $A/Shorekeeper-0.23.0.apk; echo x > $A/Shorekeeper-9.9.9.apk; UU=\$(stat -c %u $D); chown -R \$UU /data/media/0/Android/data/$P"
adb logcat -c; echo "reproductores en Inicio"; start 30
H(){ adb shell dumpsys power | grep -c "PARTIAL_WAKE_LOCK.*Shorekeeper:voz"; }
t Leer 0 12; back
echo "== voz: el capítulo 17 no responde"; t Escuchar 0 6; t "Reproducir o pausar" 0 6; echo "   leyendo: retenido=$(H)"; for i in $(seq 1 20); do sleep 8; [ "$(H)" = 0 ] && break; done; sleep 3; echo "   tras $((i*8)) s: retenido=$(H)"; adb shell dumpsys power | grep "Shorekeeper:voz"; shot 01-voz
echo; adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -30; adb shell cat $D/files/errores.log | head -25; echo "== FIN"; exit 0
