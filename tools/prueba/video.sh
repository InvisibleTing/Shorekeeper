#!/usr/bin/env bash
# Fondo en video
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
adb shell "cp -r /data/local/tmp/semilla/* $D/ && sed -i 's#<map>#<map><string name=\"liveBg\">0</string>#' $D/shared_prefs/shorekeeper.xml && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c; start 25; echo "reproductores en Inicio"
for i in 1 2 3 4 5; do shot 01-inicio-$i; sleep 2; done
adb shell input tap 622 1470; sleep 6; adb shell input tap 140 455; sleep 5; for i in 1 2; do shot 02-apariencia-$i; sleep 3; done; back 4; adb shell input tap 100 1470; sleep 5; for i in 1 2; do shot 03-inicio-$i; sleep 3; done
adb shell input tap 300 1316; sleep 8; shot 04-lector; back 6; for i in 1 2 3; do shot 05-de-vuelta-$i; sleep 2; done
adb shell input keyevent HOME; sleep 6; adb shell am start -n $P/.MainActivity >/dev/null; sleep 6; for i in 1 2 3; do shot 06-volver-$i; sleep 2; done
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -40; grep -iE "MediaPlayer|MediaCodec" salida/logcat.txt | grep -iE " E | W " | cut -c1-160 | sort | uniq -c | sort -rn | head -8; adb shell cat $D/files/errores.log | tail -30; echo "== FIN"; exit 0
