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
adb shell "cp -r /data/local/tmp/semilla/* $D/ && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c; start 25; shot 01-inicio; sleep 5; shot 02-inicio
vivo(){ adb shell dumpsys media.player | grep -c "pid($(adb shell pidof $P | tr -d '\r'))"; }
echo "reproductores en Inicio: $(vivo)"
adb shell input tap 220 1470; sleep 6; shot 03-biblioteca; adb shell input tap 622 1470; sleep 6; shot 04-ajustes
adb shell input tap 140 455; sleep 6; shot 05-apariencia; adb shell input tap 300 1000; adb shell input swipe 360 1200 360 900 400; sleep 3; shot 06-apariencia
echo "== lector: se cierra"; adb shell am force-stop $P; start 20; adb shell input tap 300 1316; sleep 10; shot 07-lector; echo "reproductores en el lector: $(vivo)"; back 8; shot 08-de-vuelta; sleep 4; shot 09-de-vuelta
echo "== salir y volver"; adb shell input keyevent HOME; sleep 6; echo "reproductores fuera: $(vivo)"; adb shell am start -n $P/.MainActivity >/dev/null; sleep 10; shot 10-volver; sleep 5; shot 11-volver
echo "== bucle"; sleep 20; shot 12-tras-bucle; sleep 5; shot 13-tras-bucle
echo "== entrada"; adb shell am force-stop $P; adb shell "sed -i 's#name=\"splash\" value=\"false\"#name=\"splash\" value=\"true\"#' $D/shared_prefs/shorekeeper.xml"; adb shell settings put global animator_duration_scale 1; adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $P/.MainActivity >/dev/null; for i in 1 2 3 4 5 6 7; do sleep 2; shot 14-entrada-$i; done; sleep 15; shot 15-tras-entrada
echo "== fondo anterior"; adb shell am force-stop $P; adb shell "sed -i 's#<map>#<map><string name=\"fondoTipo\">vivo</string>#' $D/shared_prefs/shorekeeper.xml; sed -i 's#name=\"splash\" value=\"true\"#name=\"splash\" value=\"false\"#' $D/shared_prefs/shorekeeper.xml"; start 25; shot 16-anterior
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -40; grep -iE "MediaPlayer|MediaCodec" salida/logcat.txt | grep -iE " E | W " | cut -c1-160 | sort | uniq -c | sort -rn | head -8; adb shell cat $D/files/errores.log | tail -30; echo "== FIN"; exit 0
