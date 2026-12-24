#!/usr/bin/env bash
# Recorre la app en el teléfono virtual y guarda capturas y errores en ./salida
P=io.github.invisibleting.shorekeeper; mkdir -p salida
shot(){ adb exec-out screencap -p > "salida/$1.png"; echo "$1 pid=$(adb shell pidof $P)"; }
tap(){ adb shell input tap $1 $2; sleep ${3:-2}; }
start(){ adb shell am start -W -n $P/.MainActivity >/dev/null; sleep ${1:-6}; }
adb wait-for-device; adb root; sleep 3; adb wait-for-device
adb shell settings put global window_animation_scale 1
adb install -r -g app/build/outputs/apk/debug/app-x86_64-debug.apk
python3 tools/prueba/sembrar.py semilla
adb push semilla /data/local/tmp/semilla >/dev/null
U=$(adb shell stat -c %U /data/data/$P)
adb shell "cp -r /data/local/tmp/semilla/* /data/data/$P/ && chown -R $U:$U /data/data/$P/files /data/data/$P/shared_prefs && restorecon -R /data/data/$P"
adb logcat -c; adb shell wm size; adb shell wm density
start 8; shot 01-inicio
Y=2190; T(){ echo $((47 + 197*$1 + 98)); }
tap $(T 1) $Y 3; shot 02-biblioteca
for i in 1 2 3; do adb shell input swipe 540 1700 540 700 300; sleep 1; done; shot 03-biblioteca-abajo
tap 200 1000 4; shot 04-novela
adb shell input swipe 540 1800 540 500 200; adb shell input swipe 540 1800 540 500 200; sleep 2; shot 05-capitulos
tap 500 1300 4; shot 06-lector
adb shell input keyevent BACK; sleep 3; shot 07-capitulos-al-volver
adb shell input keyevent BACK; sleep 3; shot 08-biblioteca-al-volver
tap $(T 2) $Y 3; shot 09-explorar
adb shell am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://example.com/novel/x" -n $P/.MainActivity >/dev/null; sleep 8; shot 10-enlace
adb shell input keyevent BACK; sleep 2
tap 800 900 4; shot 11-sitios
tap 300 900 3; shot 12-lista-sitios
tap 500 900 15; shot 13-navegador
echo "== matar el motor web"; adb shell "ps -A | grep -i sandboxed"; adb shell "ps -A -o PID,NAME | grep -iE 'sandboxed|webview'; for x in \$(ps -A -o PID,NAME | grep -i sandboxed | sed 's/^ *//' | cut -d' ' -f1); do kill -9 \$x; done"; sleep 8; shot 14-tras-caida-web
adb shell input keyevent BACK; adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 2; shot 15-tras-volver
echo "== copia de claves"; adb shell "cat /data/data/$P/shared_prefs/claves.xml; grep -c aiProviders /data/data/$P/shared_prefs/shorekeeper.xml"
adb shell am force-stop $P; start 6; tap $(T 4) $Y 3; shot 16-ajustes
adb shell input swipe 540 1700 540 900 300; sleep 2; shot 17-ajustes-abajo
echo "== cuadros con el teléfono quieto en Inicio"; tap $(T 0) $Y 3; adb shell dumpsys gfxinfo $P reset >/dev/null; sleep 10; adb shell dumpsys gfxinfo $P | grep -E "Total frames|Janky|50th|90th|99th" | head -6
adb shell input tap 700 1960; sleep 4; shot 18-tras-escuchar
echo "== biblioteca dañada"; adb shell am force-stop $P
adb shell "ls -la /data/data/$P/files/ | grep library; echo basura > /data/data/$P/files/library.json"
start 8; shot 19-biblioteca-recuperada; adb shell "ls /data/data/$P/files/ | grep library; head -c 400 /data/data/$P/files/errores.log"
echo "== toques al azar"; adb shell monkey -p $P --throttle 120 --pct-syskeys 0 --pct-appswitch 0 --pct-majornav 5 -s 7 3000 2>&1 | tail -5
shot 20-tras-monkey
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A25 salida/logcat.txt > salida/fallos.txt; adb shell "cat /data/data/$P/files/errores.log /data/data/$P/files/cierre.log" > salida/errores.txt 2>&1
echo "== FALLOS"; head -60 salida/fallos.txt; echo "== ERRORES APP"; head -60 salida/errores.txt
exit 0
