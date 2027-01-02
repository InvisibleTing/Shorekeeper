#!/usr/bin/env bash
# Traducir con Google dentro de la app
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
python3 tools/prueba/sembrar.py semilla
python3 - <<'Y'
import json,hashlib,os
sha=lambda s: hashlib.sha1(s.encode()).hexdigest()[:24]
k=sha('prueba|magos'); d=f'semilla/files/novels/{k}'; os.makedirs(d+'/ch')
T=['清晨的阳光照在小山村里，少年背着竹篓走出家门。','他抬头看了看远处的青山，心中默默想着昨夜的那个梦。','「你要去哪裡？」老人問道。','少年笑了笑，沒有回答，只是握緊了手中的木劍。','……','御獸師協會的大門緩緩打開，一隻巨大的白虎走了出來。','她心裡有一點緊張，但還是點了點頭。']
c=[]
for n in range(100):
    c.append({'n':f'第{n+1}章 御獸師 {n+1}','p':f'/m/{n}','dl':True}); json.dump({'p':[T[(n+i)%7]+(T[(n*3+i)%7] if i%3==0 else '')+(str(i) if i%5==0 else '') for i in range(90)]},open(f"{d}/ch/{sha(f'/m/{n}')}.json",'w'))
json.dump(c,open(d+'/chapters.json','w'))
L=json.load(open('semilla/files/library.json')); L['novels'].append({**L['novels'][0],'key':k,'src':'prueba','path':'magos','title':'御獸系巫師','summary':'一個少年成為御獸師的故事。','total':100,'read':0,'dl':100,'lastCh':0,'lastAt':1799000000000}); L['history']=[k]; json.dump(L,open('semilla/files/library.json','w'))
x=open('semilla/shared_prefs/shorekeeper.xml').read().replace('<map>','<map><string name="liveBg">0</string><string name="liveMove">0</string>'); open('semilla/shared_prefs/shorekeeper.xml','w').write(x)
Y
adb push semilla /data/local/tmp/semilla >/dev/null; U=$(adb shell stat -c %U $D | tr -d '\r')
adb shell "cp -r /data/local/tmp/semilla/* $D/ && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c; echo "reproductores en Inicio"; start 30
F=/sdcard/Download/Shorekeeper
ve(){ for f in salida/*.epub; do python3 - "$f" <<'Y'
import zipfile,re,sys
z=zipfile.ZipFile(sys.argv[1]); N=[n for n in z.namelist() if re.search('x?html$',n)]; A=[re.sub('<[^>]+>',' ',z.read(n).decode()) for n in N]
print('   ',sys.argv[1],len(N),'páginas; con chino:',sum(len(re.findall('[\u4e00-\u9fff]',a))>5 for a in A),'| letras chinas',sum(len(re.findall('[\u4e00-\u9fff]',a)) for a in A)); print('   ',' '.join(A[len(A)//2].split())[:420])
Y
done; }
echo "== crear el DOCX a mano"; t Actividad 0 5; t Historial 0 5; t Ficha 0 6; t "Más opciones" 0 3; t "Recopilar y traducir (EPUB, PDF o DOCX)" 0 5; t "Más" 0 3; shot 01-mas; t "Traducir con Google a mano (DOCX)" 0 3; t EPUB 0 2; shot 02-amano; t Empezar 0 30; shot 03-dialogo; adb shell ls -la $F
echo "== Google Traductor de escritorio"; t "Abrir Google Traductor aquí" 0 20; shot 04-google; t Recargar 0 20; shot 05-recargado
esp(){ for i in $(seq 1 40); do sleep 4; adb shell ls $F | grep -q "$1" && break; done; echo "   tardó $((i*4)) s"; adb shell ls -la $F; }
trae(){ adb pull $F "salida/$1" >/dev/null 2>&1; python3 - "salida/$1" <<'Y'
import zipfile,re,glob,sys
from xml.dom import minidom
zh=lambda s: len(re.findall('[\u4e00-\u9fff]',s)); lim=lambda s: re.sub('<[^>]+>',' ',s)
for f in glob.glob(sys.argv[1]+'/*.epub'):
    z=zipfile.ZipFile(f); A=[lim(z.read(n).decode()) for n in z.namelist() if re.search('x?html$',n)]
    print('   ',f,len(A),'páginas, letras chinas',sum(map(zh,A)),'|',' '.join(A[len(A)//2].split())[:400])
for f in glob.glob(sys.argv[1]+'/*(traducido)*.docx'):
    z=zipfile.ZipFile(f); x=z.read('word/document.xml').decode(); minidom.parseString(x.encode()); s=lim(x)
    print('   ',f,len(z.namelist()),'partes,',len(re.findall('<w:p[ >]',x)),'párrafos, letras chinas',zh(s),'estilos',x.count('w:pStyle'),'enlaces',x.count('<w:hyperlink'),'|',' '.join(s.split())[:600])
Y
}
echo "== elegir el archivo en la página de Google"; t "Browse your files" 0 8; shot 06-selector; t "御獸系巫師 (para traducir).docx" 0 4; shot 07-traduciendo; esp epub; sleep 2; shot 08-listo; trae uno
adb shell "mkdir -p /sdcard/Download/aparte; cp '/sdcard/Download/Shorekeeper/御獸系巫師 (para traducir).docx' /sdcard/Download/otro.docx; mv /sdcard/Download/Shorekeeper/*.epub /sdcard/Download/aparte/"; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/otro.docx >/dev/null
echo "== un DOCX cualquiera, que no es de la app"; t Cerrar 0 2; t Recargar 0 15; t "Browse your files" 0 8; shot 09-selector; t otro.docx 0 2; adb shell input keyevent HOME; esp traducido; trae dos; start 6; shot 10-listo
echo "== importar el archivo sin traducir desde la ficha"; adb shell am force-stop io.github.invisibleting.shorekeeper; start 12; t Actividad 0 5; t Historial 0 5; t Ficha 0 6; t "Más opciones" 0 3; t "Importar traducción de Google" 0 6; shot 11-dialogo; t "Importar traducido" 0 8; t "御獸系巫師 (para traducir).docx" 0 3; esp epub; trae tres; t Atrás 0 3; t Actividad 0 4; shot 12-actividad
echo; adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -30; adb shell cat $D/files/errores.log | head -25; echo "== FIN"; exit 0
