#!/usr/bin/env bash
# Entrada con el capullo, fondo en movimiento, borde de vidrio, reproductor en arco y vuelo de la mariposa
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
pref(){ adb shell am force-stop $P; adb shell "sed -i 's#<map>#<map>$1#' $D/shared_prefs/shorekeeper.xml"; }
rec(){ (adb shell screenrecord --bit-rate 6000000 --time-limit $2 /sdcard/$1.mp4 &); sleep 1.5; }
sacar(){ sleep 3; adb pull /sdcard/$1.mp4 salida/$1.mp4 >/dev/null; }
adb shell settings put global animator_duration_scale 1
start 20
echo "== entrada"; adb shell am force-stop $P; adb shell "grep -o '[^<]*splash[^/]*' $D/shared_prefs/shorekeeper.xml; sed -i 's#name=.splash. value=.false.#name=\"splash\" value=\"true\"#' $D/shared_prefs/shorekeeper.xml"
rec entrada 25; adb shell am start -n $P/.MainActivity >/dev/null; sleep 25; sacar entrada
echo "== inicio y carrusel"; shot 01-inicio; rec fondo 12; sleep 11; sacar fondo
t Biblioteca 0 4; shot 02-biblioteca; rec carrusel 14; for i in 1 2 3; do adb shell input swipe 600 620 200 620 900; done; sleep 6; sacar carrusel
echo "== escuchar"; pref '<string name=\"liveBg\">0</string>'; start 15; t Escuchar 0 6; shot 03-reproductor
t "Reproducir o pausar" -1 40; shot 04-reproduciendo; t "Ver las palabras volar" 0 6; shot 05-vuelo; sleep 2; shot 06-vuelo; sleep 2; shot 07-vuelo; rec vuelo 20; sleep 20; sacar vuelo
adb shell input tap 360 700; sleep 1; shot 08-vuelo-controles; back 3; shot 09-reproductor
adb shell input swipe 90 1300 560 1160 1200; sleep 4; shot 10-saltar; t "Voz y temporizador" 0 4; shot 11-voz; back 2; t Detener 0 3; shot 12-detenido
echo "== modo día y pantalla ancha"; pref '<string name=\"themeMode\">claro</string>'; start 12; t Escuchar 0 5; shot 13-dia; adb shell wm size 1600x1100; sleep 6; shot 14-ancha; adb shell wm size 720x1600; sleep 5; shot 15-vuelta
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A22 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal signal|DEBUG" > salida/fallos.txt; adb shell "cat $D/files/errores.log $D/files/cierre.log" > salida/errores.txt 2>&1
echo "== FALLOS"; head -60 salida/fallos.txt; echo "== ERRORES APP"; head -70 salida/errores.txt; echo "== FIN"
exit 0
