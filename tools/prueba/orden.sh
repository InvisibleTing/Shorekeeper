#!/usr/bin/env bash
# Buscador de Ajustes, copia automática y bloqueo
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
adb logcat -c; start 25; echo "reproductores en Inicio"; t Ajustes 0 6; shot 01-ajustes; t "Buscar en Ajustes" 0 2; adb shell input text margen; sleep 3; shot 02-busqueda; adb shell input keyevent BACK; sleep 2; t Márgenes 0 5; shot 03-pagina; back; back
t "Buscar en Ajustes" 0 2; adb shell input text automatica; sleep 2; adb shell input keyevent BACK; sleep 2; t "Copia automática cada semana" 0 5; for i in 1 2 3; do adb shell input swipe 360 1300 360 500 400; sleep 1; done; shot 04-copia
t "Copia automática cada semana" 0 12; shot 05-copia-hecha; adb shell ls -la /sdcard/Download/Shorekeeper/Copias; adb pull "/sdcard/Download/Shorekeeper/Copias/$(adb shell ls /sdcard/Download/Shorekeeper/Copias | head -1 | tr -d '\r')" c.zip; unzip -l c.zip | tail -4
echo "== tres últimas"; for i in 1 2 3; do adb shell am force-stop $P; adb shell "sed -i 's#copiaFecha\">[0-9]*#copiaFecha\">1#' $D/shared_prefs/shorekeeper.xml"; start 40; done; adb shell ls /sdcard/Download/Shorekeeper/Copias
echo "== bloqueo"; adb shell locksettings set-pin 1234; t Ajustes 0 6; for i in 1 2 3; do adb shell input swipe 360 1300 360 400 400; sleep 1; done; shot 06-interruptor; t "Bloqueo con huella" 0 6; shot 07-pide; adb shell input text 1234; adb shell input keyevent ENTER; sleep 6; shot 08-activado
adb shell am force-stop $P; start 10; shot 09-bloqueada; adb shell input keyevent BACK; sleep 3; shot 10-cancelada; t Desbloquear 0 5; adb shell input text 1234; adb shell input keyevent ENTER; sleep 10; shot 11-abierta
t Leer 0 8; adb shell input keyevent HOME; sleep 8; start 8; shot 12-vuelve-pronto; adb shell input keyevent HOME; sleep 70; start 10; shot 13-vuelve-tarde; adb shell input text 1234; adb shell input keyevent ENTER; sleep 10; shot 14-sigue-leyendo
adb shell "grep -o 'copia[A-Za-z]*\">[^<]*\|bloqueo\">[^<]*' $D/shared_prefs/shorekeeper.xml"
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -40; adb shell cat $D/files/errores.log | tail -30; echo "== FIN"; exit 0
