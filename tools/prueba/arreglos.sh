#!/usr/bin/env bash
# Los arreglos de la 0.23.1, mirando lo que queda guardado en el teléfono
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
echo "== 11 instaladores (debe quedar solo 9.9.9)"; adb shell ls $A
echo "== 9 capítulo cortado a la mitad: se baja de nuevo"; libros faro; t Leer 0 12; shot 01-cortado; back; libros faro; python3 -c "import glob;[print('   guardado ahora:',open(f).read()[:120]) for f in glob.glob('lib/novels/*/ch/*') if 'Texto' in open(f).read()]"
echo "== 2 lista cortada"; curl -s localhost:8123/poner/falla/si >/dev/null; t Actividad 0 5; t Historial 0 5; t Ficha 0 6; shot 03-ficha; t Actualizar 0 25; shot 04-ficha; libros faro
curl -s localhost:8123/poner/falla/no >/dev/null; curl -s localhost:8123/poner/prologo/si >/dev/null; t Actualizar 0 12; echo "   con un prólogo nuevo:"; libros faro; back
echo "== 5 explorar: subir mientras carga"; t Explorar 0 5; t "Fuentes para buscar" 0 6; t "Sitio lento" 0 8; shot 05-fuente; for i in 1 2; do adb shell input swipe 360 1300 360 250 250; sleep 1; done; for i in 1 2 3; do adb shell input swipe 360 400 360 1400 200; sleep 1; done; sleep 20; shot 06-arriba; for i in 1 2 3 4 5; do adb shell input swipe 360 1300 360 250 200; sleep 1; done; sleep 30; shot 07-mas; for i in 1 2 3 4 5 6; do adb shell input swipe 360 1300 360 250 200; sleep 1; done; sleep 20; shot 08-mas; grep '^/pop' salida/servidor.txt | tr '\n' ' '; echo
echo "== 1, 6 y 7 importar y volver a revisar la carpeta"; adb shell am force-stop $P; start 25; t Biblioteca 0 6; t SHOREKEEPER 0 5; shot 09-carpeta; t "Revisar la carpeta Shorekeeper" 0 8; shot 10-permiso; t "Elegir la carpeta" 0 10; shot 11-selector; t "Use this folder" 0 5; t Allow 0 25; shot 12-importado
libros cuentos; libros viejo
adb shell am force-stop $P; python3 - <<'Y'
import json,subprocess
D='/data/data/io.github.invisibleting.shorekeeper/files'
L=json.load(open('lib/library.json'))
for n in L['novels']:
    if n['title'] in('Cuentos del mar','Viejo chino'):
        f=f"novels/{n['key']}/chapters.json"; c=json.load(open('lib/'+f)); [x.update(r=True) for x in c[:2]]; json.dump(c,open('c.json','w')); subprocess.run(f'adb push c.json /data/local/tmp/c.json >/dev/null; adb shell "cat /data/local/tmp/c.json > {D}/{f}"',shell=True); n['lastCh']=1
json.dump(L,open('l.json','w')); subprocess.run(f'adb push l.json /data/local/tmp/l.json >/dev/null; adb shell "cat /data/local/tmp/l.json > {D}/library.json"',shell=True)
Y
echo "   2 capítulos marcados; se revisa la carpeta otra vez"; start 25; t Biblioteca 0 8; t SHOREKEEPER 0 5; t "Revisar la carpeta Shorekeeper" 0 30; shot 13-revisada; adb shell logcat -d -s nada >/dev/null; libros cuentos; libros viejo
echo "== 3 voz: el capítulo 17 no responde"; adb shell am force-stop $P; start 25; t Escuchar 0 6; t "Reproducir o pausar" 0 12; echo "   leyendo: $(adb shell dumpsys power | grep -c 'Shorekeeper:voz')"; shot 14-voz; for i in $(seq 1 14); do sleep 10; adb shell dumpsys power | grep -q 'Shorekeeper:voz' || break; done; sleep 2; echo "   tras $((i*10)) s, despierto: $(adb shell dumpsys power | grep -c 'Shorekeeper:voz')"; shot 15-voz-fin
echo "== 13 perfil"; adb shell am force-stop $P; start 25; t Ajustes 0 5; t Ting 0 12; shot 16-perfil
echo "== 15 copia de Android"; libros faro; adb shell input keyevent HOME; sleep 5; adb shell bmgr enable true; adb shell bmgr list transports | tr '\n' ' '; adb shell bmgr transport com.android.localtransport/.LocalTransport; adb shell settings put secure backup_local_transport_parameters 'is_encrypted=true'; adb shell bmgr backupnow $P | tail -4; K=$(adb shell dumpsys backup | grep -m1 -i "ancestral\|Current:" ); echo "$K"
adb uninstall $P; adb install -g app/build/outputs/apk/release/app-x86_64-release.apk; sleep 12; adb shell ls $D/files 2>/dev/null | tr '\n' ' '; adb shell "[ -f $D/files/library.json ]" || { adb shell bmgr list sets; adb shell bmgr restore 1 $P; sleep 10; }
adb shell "ls $D/files $D/shared_prefs" | tr '\n' ' '; echo; start 30; shot 17-restaurada; libros faro; libros cuentos; adb shell "ls $D/files; find $D/files/novels -name ch | wc -l" | tr '\n' ' '
echo; adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -30; adb shell cat $D/files/errores.log | head -25; echo "== FIN"; exit 0
