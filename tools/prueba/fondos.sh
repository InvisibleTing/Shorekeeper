#!/usr/bin/env bash
# Elegir fondo y al azar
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
adb push semilla /data/local/tmp/semilla >/dev/null
U=$(adb shell stat -c %U $D | tr -d '\r'); X=$D/shared_prefs/shorekeeper.xml
adb shell "cp -r /data/local/tmp/semilla/* $D/ && sed -i 's#<map>#<map><string name=\"liveBg\">0</string><string name=\"fondoTipo\">dia</string><string name=\"themeMode\">oscuro</string>#' $X && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
sp(){ adb shell am force-stop $P; for e in "$@"; do adb shell "sed -i '$e' $X"; done; }
sp 's#<map>#<map><string name=\"liveMove\">0</string>#'
adb logcat -c; start 25; echo "reproductores en Inicio"; t Ajustes 0 6; t Apariencia 0 6; adb shell input swipe 360 1200 360 700 500; sleep 3; shot 01-selector
for n in "Sueño de mariposas" "Jardín de violetas" "Poza de luna" "Al azar" "Aurora en la orilla" "Orilla del cosmos"; do t "$n" 0 4; done; shot 02-selector; adb shell am force-stop $P; adb shell "grep -o 'fondoTipo\">[^<]*\|fondoUltimo\">[^<]*' $X"
for id in orilla sueno aurora jardin poza; do sp "s#fondoTipo\\\">[a-z]*#fondoTipo\\\">$id#" 's#liveMove\">[01]#liveMove\">1#' 's#themeMode\">[a-z]*#themeMode\">oscuro#'; start 14; shot 1-$id-inicio; sleep 3; adb exec-out screencap -p > b.png
python3 -c "
import subprocess;f=lambda p:subprocess.run(['ffmpeg','-v','error','-i',p,'-vf','crop=720:400:0:80,scale=180:100','-f','rawvideo','-pix_fmt','gray','-'],capture_output=True).stdout
a,b=f('salida/1-$id-inicio.png'),f('b.png');print('MOVIMIENTO $id',sum(abs(x-y) for x,y in zip(a,b))/max(1,len(a)))"
adb shell input tap 220 1470; sleep 7; shot 2-$id-biblioteca; done
for id in sueno jardin poza; do sp "s#fondoTipo\\\">[a-z]*#fondoTipo\\\">$id#" 's#themeMode\">[a-z]*#themeMode\">claro#'; start 14; shot 3-$id-dia; adb shell input tap 220 1470; sleep 7; shot 4-$id-dia-bib; done
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -40; adb shell cat $D/files/errores.log | tail -30; echo "== FIN"; exit 0
