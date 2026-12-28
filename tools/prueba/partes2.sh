#!/usr/bin/env bash
# Voz de una parte a otra, agrupar a mano y fondo en movimiento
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
adb shell "cp -r /data/local/tmp/semilla/* $D/ && sed -i 's#<map>#<map><string name=\"liveBg\">0</string><string name=\"liveMove\">0</string>#' $D/shared_prefs/shorekeeper.xml && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c; start 25; t Biblioteca 0 6
for i in 1 2; do adb shell input swipe 360 1150 360 450 500; sleep 2; done
echo "== voz de una parte a otra"; t "Mascotas del mar" -1 4; t Continuar 0 8; adb shell input tap 360 1000; sleep 3; adb shell input tap 298 1470; sleep 10; shot 01-voz-parte-1; sleep 40; shot 02-voz-parte-2
adb shell input keyevent MEDIA_PAUSE; sleep 3; adb shell am force-stop $P; adb shell "grep -o 'lastListen\">[^<]*' $D/shared_prefs/shorekeeper.xml; grep -o '\"key\":\"[^\"]*\"[^}]*Mascotas del mar (9' $D/files/library.json | tail -c 200"
start 20; t Biblioteca 0 5; for i in 1 2; do adb shell input swipe 360 1150 360 450 500; sleep 2; done
t "Mascotas del mar" -1 4; shot 03-partes; t Separar 0 5; shot 04-separadas
echo "== agrupar a mano"; adb shell input swipe 360 400 360 1300 200; sleep 1; adb shell input swipe 360 400 360 1300 200; sleep 1; adb shell input swipe 360 400 360 1300 200; sleep 3
t "Más opciones" 0 3; t "Seleccionar novelas" 0 3; for i in 1 2 3 4; do adb shell input swipe 360 1000 360 300 500; sleep 2; done; shot 05-seleccion
adb shell input tap 120 500; sleep 2; adb shell input tap 360 500; sleep 2; shot 06-dos; t Agrupar 0 3; shot 07-nombre; t Agrupar -1 4; shot 08-agrupadas
adb shell am force-stop $P; adb shell "grep -o '\"grp\":\"[^\"]*\"' $D/files/library.json | sort | uniq -c"
echo "== fondo en movimiento"; adb shell "sed -i 's#name=\"liveMove\">0#name=\"liveMove\">1#' $D/shared_prefs/shorekeeper.xml"; start 30; shot 09-fondo; sleep 5; shot 10-fondo; adb shell cat $D/files/errores.log | tail -5
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -40; echo "== FIN"; exit 0
