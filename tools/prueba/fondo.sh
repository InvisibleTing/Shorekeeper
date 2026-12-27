#!/usr/bin/env bash
# El fondo a tres distancias y las pantallas principales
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
U=$(adb shell stat -c %U $D)
adb shell "cp -r /data/local/tmp/semilla/* $D/ && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c
start 25; shot 01-inicio; sleep 3; shot 02-inicio
for d in 0.0 1.0; do adb shell am force-stop $P; adb shell "sed -i 's#<float name=.artDistance. value=.[0-9.]*. */>##; s#</map>#<float name=\"artDistance\" value=\"$d\" /></map>#' $D/shared_prefs/shorekeeper.xml"; start 15; shot 03-distancia-$d; done
adb shell am force-stop $P; adb shell "sed -i 's#<float name=.artDistance. value=.[0-9.]*. />##; s#</map>#<string name=\"liveMove\">0</string></map>#' $D/shared_prefs/shorekeeper.xml"; start 15; shot 04-quieto
t Ajustes 0 4; t "Tu perfil de lector" 0 5; shot 05-perfil; back 3; t Traducción 0 5; shot 06-traduccion; t Automático 0 3; shot 07-automatico; back 3; t Apariencia 0 4; shot 08-apariencia
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A22 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal signal|DEBUG" > salida/fallos.txt; adb shell "cat $D/files/errores.log $D/files/cierre.log" > salida/errores.txt 2>&1
echo "== FALLOS"; head -60 salida/fallos.txt; echo "== ERRORES APP"; head -70 salida/errores.txt; echo "== FIN"
exit 0
