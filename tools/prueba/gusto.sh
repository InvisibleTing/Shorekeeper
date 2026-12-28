#!/usr/bin/env bash
# Temas propios, márgenes, letra, barra a tu gusto, orientación y elegir texto
P=io.github.invisibleting.shorekeeper; D=/data/data/$P; mkdir -p salida
shot(){ adb exec-out screencap -p > "salida/$1.png"; echo "$1 pid=$(adb shell pidof $P)"; }
start(){ adb shell am start -W -n $P/.MainActivity >/dev/null; sleep ${1:-8}; }
back(){ adb shell input keyevent BACK; sleep ${1:-3}; }
# Toca un elemento por su texto (o descripción)
t(){ python3 tools/prueba/tocar.py "$1" "${2:-0}"; sleep ${3:-3}; }
adb wait-for-device; adb root; sleep 3; adb wait-for-device
# Sin tarjeta gráfica todo va muy lento: se multiplica por 20 el tiempo que Android espera antes de decir «no responde».
adb shell setprop ro.hw_timeout_multiplier 20; adb shell stop; sleep 3; adb shell start; sleep 5; adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop init.svc.bootanim | tr -d '\r')" = stopped ] && adb shell pm path android >/dev/null 2>&1 && break; sleep 3; done; sleep 15; adb shell input keyevent 82
adb shell getprop ro.hw_timeout_multiplier; adb shell settings put secure immersive_mode_confirmations confirmed; adb shell settings put secure show_ime_with_hard_keyboard 0
adb shell wm size 720x1600; adb shell wm density 280
adb install -r -g app/build/outputs/apk/release/app-x86_64-release.apk
python3 tools/prueba/sembrar.py semilla
python3 - <<'P'
import json,hashlib
sha=lambda s: hashlib.sha1(s.encode()).hexdigest()[:24]; k=sha('local|paste:prueba0'); f=f'semilla/files/novels/{k}/chapters.json'
c=json.load(open(f)); N=['Capítulo 1: La era del océano','Capítulo 2: Adivinación','Capítulo Tres:','Capítulo 4: ¡Volcán en movimiento!','Capítulo siete: ¡Plan!','Capítulo Trece: La Llamada','Capítulo XVII: La forma','Capítulo dos mundos','Capítulo ciento veintitrés: Lejos','Capítulo treinta y uno: Mar','Chapter Twenty-One: Sea','Capítulo final']
for i,x in enumerate(N): c[i]['n']=x
json.dump(c,open(f,'w'))
json.dump({'p':[f'Párrafo {i}. La marea subía.' if i!=14 else 'Allí estaba Lin Yué, junto al faro.' for i in range(30)]},open(f"semilla/files/novels/{k}/ch/{sha('local:txt:6')}.json",'w'))
x=open('semilla/shared_prefs/shorekeeper.xml').read().replace('<map>','<map><string name="liveBg">0</string><string name="liveMove">0</string><string name="fondoTipo">dia</string>'); open('semilla/shared_prefs/shorekeeper.xml','w').write(x)
P
adb push semilla /data/local/tmp/semilla >/dev/null; U=$(adb shell stat -c %U $D | tr -d '\r')
adb shell "cp -r /data/local/tmp/semilla/* $D/ && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c; start 25; echo "reproductores en Inicio"
python3 -c "
import zlib,struct
c=lambda t,d: struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d)); w,h=360,640
open('foto.png','wb').write(b'\\x89PNG\\r\\n\\x1a\\n'+c(b'IHDR',struct.pack('>IIBBBBB',w,h,8,2,0,0,0))+c(b'IDAT',zlib.compress(b''.join(b'\\0'+b''.join(bytes((40+x*180//w,90+y*120//h,200-x*90//w)) for x in range(w)) for y in range(h))))+c(b'IEND',b''))"
adb push foto.png /sdcard/Download/foto.png; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/foto.png >/dev/null
t Leer 0 10; adb shell input tap 360 800; sleep 4; shot 01-barras; t "Ajustes de lectura" 0 5; shot 02-ajustes; t "Crear tema" 0 5; shot 03-editor
adb shell input swipe 360 1200 360 600 500; sleep 3; shot 04-editor-abajo; t "Elegir imagen" 0 8; shot 05-selector; adb shell input tap 90 490; sleep 9; shot 06-con-imagen; t "Guardar tema" 0 5; shot 07-guardado
t Negrita 0 2; t Garamond 0 2; back 4; shot 08-lector-tema
adb shell input tap 360 800; sleep 3; t "Ajustes de lectura" 0 5; for i in 1 2; do adb shell input swipe 360 1300 360 600 500; sleep 2; done; shot 09-margenes; t "Botones de la barra de lectura" 0 4; shot 10-barra
t "Capítulo anterior" 0 1; python3 - <<'P'
import subprocess,re,time
def ui(): return subprocess.run('adb exec-out uiautomator dump /dev/tty',shell=True,capture_output=True,text=True).stdout
x=ui(); b=[tuple(map(int,m)) for m in re.findall(r'checkable="true"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]',x)]; print('casillas',len(b))
def tap(a): subprocess.run(f'adb shell input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}',shell=True); time.sleep(2)
if b: tap(b[0])
P
t "Bajar Capítulos" 0 3; shot 11-barra-cambiada; back 3; back 3; adb shell input tap 360 800; sleep 3; shot 12-lector; adb shell input tap 360 800; sleep 3
echo "== elegir texto"; adb shell input swipe 360 700 360 700 900; sleep 8; shot 13-palabra; t "Elegir un trozo de texto" 0 5; shot 14-trozo; t Copiar 0 3; shot 15-copiado
echo "== girar"; adb shell input tap 360 800; sleep 3; t "Más opciones" 0 3; shot 16-menu; t "Orientación de la pantalla" 0 4; shot 17-fija
adb shell am force-stop $P; adb shell "sed -i 's#orientacion\">[a-z]*#orientacion\">horizontal#; s#<map>#<map><string name=\"nada\">1</string>#' $D/shared_prefs/shorekeeper.xml; grep -o 'barra\">[^<]*\|temasMios\">[^<]*\|orientacion\">[^<]*' $D/shared_prefs/shorekeeper.xml; ls $D/files/temas"; start 15; t Leer 0 12; shot 18-horizontal; back 6; shot 19-de-vuelta
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -40; adb shell cat $D/files/errores.log | tail -30; echo "== FIN"; exit 0
