#!/usr/bin/env bash
# Números de capítulo, lista con buscador, marcadores, barra, información y búsqueda en la novela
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
adb logcat -c; start 25; echo "reproductores en Inicio"; t Biblioteca 0 8; shot 01-biblioteca; for i in 1 2; do adb shell input swipe 360 1200 360 300 400; sleep 3; done; shot 02-avance; t Inicio 0 5
t Leer 0 10; adb shell input tap 360 800; sleep 4; shot 03-barras; t Marcador 0 3; shot 04-marcado
adb shell input tap 420 1410; sleep 4; shot 05-barra-mitad; t Marcador 0 3; t Capítulos 0 5; shot 06-capitulos; t "Invertir el orden" 0 4; shot 07-invertido; t "Invertir el orden" 0 3
t "Nombre o número de capítulo" 0 2; adb shell input text llamada; sleep 3; shot 08-filtro; adb shell input keyevent BACK; sleep 2; python3 tools/prueba/tocar.py "Marcadores 2" 0; sleep 3; shot 09-marcadores
t "Capítulo 1: La era del océano" 0 5; shot 10-en-marcador
adb shell input tap 360 800; sleep 3; t "Más opciones" 0 3; shot 11-menu; t "Información del libro" 0 12; shot 12-info; back
adb shell input tap 360 800; sleep 2; adb shell input tap 360 800; sleep 3; t "Más opciones" 0 3; t "Buscar en la novela" 0 4; t "Un nombre, una frase…" 0 1; adb shell input text "lin%syue"; adb shell input keyevent ENTER; sleep 12; shot 13-busqueda; t "Capítulo 17: La forma" 0 6; shot 14-resultado
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -40; adb shell cat $D/files/errores.log | tail -30; echo "== FIN"; exit 0
