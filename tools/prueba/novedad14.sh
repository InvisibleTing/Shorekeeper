#!/usr/bin/env bash
# Portada pequeña, desplazamiento automático y widget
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
U=$(adb shell stat -c %U $D | tr -d '\r')
adb push app/src/main/res/drawable-nodpi/ic_launcher_art.png /data/local/tmp/semilla/files/cov.png >/dev/null
adb shell "cp -r /data/local/tmp/semilla/* $D/ && sed -i 's#\"cover\": \"\"#\"cover\": \"file://$D/files/cov.png\"#' $D/files/library.json && sed -i 's#<map>#<map><string name=\"liveBg\">0</string><string name=\"liveMove\">0</string>#' $D/shared_prefs/shorekeeper.xml && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c; start 25
t Biblioteca 0 5; shot 01-biblioteca; t Inicio 0 4
echo "== desplazamiento automático"; t Leer 0 8; shot 02-lector
adb shell input tap 360 800; sleep 3; shot 03-barra; t "Desplazamiento automático" 0 8; shot 04-bajando; sleep 12; shot 05-bajando-mas
adb shell input tap 360 800; sleep 3; shot 06-velocidad; adb shell input swipe 250 1340 560 1340 400; sleep 1; shot 07-mas-rapido
adb shell input tap 360 700; for i in 1 2 3 4 5; do sleep 25; shot 08-$i; done
adb shell input swipe 360 900 360 1100 300; sleep 6; shot 08-6-tras-dedo
adb logcat -d -s skauto | cut -c20- | tail -60
adb shell input tap 360 700; sleep 3; t Detener 0 2; shot 09-detenido; sleep 6; shot 10-sigue-quieto; back; back
echo "== widget"; adb shell am force-stop $P; start 15; t Ajustes 0 4; t Apariencia 0 4; for i in 1 2 3; do adb shell input swipe 360 1250 360 300 400; sleep 1; done; shot 11-ajuste
t "Añadir widget" 0 6; shot 12-dialogo; python3 - <<'P'
import subprocess,re
x=subprocess.run('adb exec-out uiautomator dump /dev/tty',shell=True,capture_output=True,text=True).stdout
print(re.findall(r'text="([^"]+)"',x)[:20])
for b in re.findall(r'text="(?:Add to home screen|Add automatically|ADD AUTOMATICALLY|Add)"[^>]*?bounds="(\[[^"]*)"',x)[:1]:
    a=list(map(int,re.findall(r'\d+',b))); subprocess.run(f'adb shell input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}',shell=True)
P
sleep 6; adb shell input keyevent HOME; sleep 5; shot 13-inicio; adb shell dumpsys appwidget | grep -A4 "$P" | head -12
adb shell am force-stop $P; sleep 2; t Leer 0 15; shot 14-leer-desde-widget
adb shell input keyevent HOME; sleep 5; t Escuchar 0 14; shot 15-escuchando; adb shell dumpsys activity services $P | grep -E "ServiceRecord|isForeground" | head
t Pausar 0 6; shot 16-pausado
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal|AppWidgetHostView|Error inflating" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal|idget" | head -40; adb shell cat $D/files/errores.log | tail -30; echo "== FIN"; exit 0
