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
vivo(){ timeout 20 adb shell true || { echo "== EL EMULADOR SE CAYÓ en $1"; exit 0; }; }
start 20; pref '<string name=\"liveBg\">0</string><float name=\"ttsRate\" value=\"1.55\" />'; start 15
echo "== escuchar"; t Escuchar 0 6; shot 03-reproductor
t "Reproducir o pausar" -1 40; shot 04-reproduciendo; t "Ver las palabras volar" 0 6; shot 05-vuelo; sleep 2; shot 06-vuelo; sleep 2; shot 07-vuelo; sleep 15; shot 07b-vuelo; vivo vuelo
adb shell input tap 360 700; sleep 2; adb shell input tap 360 1375; sleep 3; shot 08-vuelo-controles; shot 08b-pausa; t "Frase siguiente" 0 3; shot 08c-siguiente; t "Capítulo siguiente" 0 12; shot 08d-capitulo; adb shell input swipe 360 500 360 1000 300; sleep 3; shot 09-reproductor
adb shell input swipe 90 1300 560 1160 1200; sleep 4; shot 10-saltar; t "Voz y temporizador" 0 4; shot 11-voz; back 2; t Detener 0 3; shot 12-detenido; vivo reproductor
echo "== modo día y pantalla ancha"; pref '<string name=\"themeMode\">claro</string>'; start 12; t Escuchar 0 5; shot 13-dia; adb shell wm size 1600x1100; sleep 6; shot 14-ancha; adb shell wm size 720x1600; sleep 5; shot 15-vuelta; vivo ancha
echo "== carrusel"; adb shell am force-stop $P; adb shell "sed -i 's#<string name=.themeMode.>claro</string>##; s#<string name=.liveBg.>0</string>##' $D/shared_prefs/shorekeeper.xml"; start 15; shot 01-inicio; sleep 3; shot 01b-fondo; sleep 3; shot 01c-fondo; vivo fondo
t Biblioteca 0 4; shot 02-biblioteca; (adb shell input swipe 600 620 150 620 6000 &); sleep 1; for i in a b c d; do shot 02$i-carrusel; done; sleep 4; vivo carrusel
echo "== entrada en cámara lenta"; adb shell am force-stop $P; adb shell settings put global animator_duration_scale 10; adb shell "sed -i 's#name=.splash. value=.false.#name=\"splash\" value=\"true\"#' $D/shared_prefs/shorekeeper.xml"
adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $P/.MainActivity >/dev/null; for i in $(seq -w 1 34); do shot 30-entrada-$i; sleep 0.8; done; vivo entrada
adb shell settings put global animator_duration_scale 1; adb shell am force-stop $P; adb shell "sed -i 's#name=.splash. value=.false.#name=\"splash\" value=\"true\"#' $D/shared_prefs/shorekeeper.xml"; adb shell dumpsys gfxinfo $P reset >/dev/null; adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $P/.MainActivity >/dev/null; sleep 15; shot 40-tras-entrada
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A22 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal signal|DEBUG" > salida/fallos.txt; adb shell "cat $D/files/errores.log $D/files/cierre.log" > salida/errores.txt 2>&1
echo "== FALLOS"; head -60 salida/fallos.txt; echo "== ERRORES APP"; head -70 salida/errores.txt; echo "== FIN"
exit 0
