#!/usr/bin/env bash
# La entrada en video, con el fondo de la poza y con otro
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
adb shell "grep -c . $X; grep -o 'fondoTipo[^/]*' $X"
sp 's#<map>#<map><string name=\"liveMove\">1</string>#'
adb logcat -c
for id in poza jardin; do sp "s#fondoTipo\\\\\">[a-z]*#fondoTipo\\\\\">$id#"; adb shell "grep -o 'fondoTipo[^/]*' $X"
adb shell am start -n $P/.MainActivity >/dev/null; for i in $(seq -w 1 26); do adb exec-out screencap -p > salida/$id-$i.png; done; sleep 15; shot $id-fin; done
echo "== se salta con un toque"; adb shell am force-stop $P; adb shell am start -n $P/.MainActivity >/dev/null; sleep 6; adb shell input tap 360 800; sleep 9; shot toque
echo "== salir y volver"; adb shell am force-stop $P; adb shell am start -n $P/.MainActivity >/dev/null; sleep 5; adb shell input keyevent HOME; sleep 4; adb shell am start -n $P/.MainActivity >/dev/null; sleep 9; shot volver
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -40; adb shell cat $D/files/errores.log | tail -30; echo "== FIN"; exit 0
