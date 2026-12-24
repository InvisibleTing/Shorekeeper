#!/usr/bin/env bash
# Recorre la app en el teléfono virtual y guarda capturas y errores en ./salida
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
adb install -r -g app/build/outputs/apk/debug/app-x86_64-debug.apk
python3 tools/prueba/sembrar.py semilla
adb push semilla /data/local/tmp/semilla >/dev/null
U=$(adb shell stat -c %U $D)
adb shell "cp -r /data/local/tmp/semilla/* $D/ && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c
start 25; shot 01-inicio
adb shell am force-stop $P; adb shell "sed -i 's#<map>#<map><string name=\"liveBg\">0</string><string name=\"palette\">bosque</string>#' $D/shared_prefs/shorekeeper.xml"; start 12
t Ajustes; t "Biblioteca y descargas" 0 4; adb shell input swipe 360 1200 360 300 300; sleep 2; t "Crear copia" 0 8
echo "== se vacía la app y se restaura"; adb shell am force-stop $P; adb shell "rm -rf $D/files/library.json* $D/files/novels; sed -i 's#bosque#shorekeeper#' $D/shared_prefs/shorekeeper.xml"; start 12; shot 02-vacia
t Ajustes; t "Biblioteca y descargas" 0 4; adb shell input swipe 360 1200 360 300 300; sleep 2; t Restaurar 0 6
t "Show roots" 0 3; t Downloads -1 4; t Shorekeeper 0 3; t Copias 0 3; shot 03-elegir
F=$(adb shell ls /sdcard/Download/Shorekeeper/Copias/ | tr -d '\r' | head -1); t "$F" 0 5; shot 04-confirmar; t Restaurar -1 25; shot 05-restaurada
adb shell "ls $D/files/novels | wc -l; ls $D/files | grep library; grep -c bosque $D/shared_prefs/shorekeeper.xml"
t Biblioteca 0 4; shot 06-biblioteca; t Inicio 0 3; t Leer 0 6; shot 07-lector
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A22 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal signal" > salida/fallos.txt
echo "== FALLOS"; head -40 salida/fallos.txt; adb shell "cat $D/files/errores.log"; echo "== FIN"; exit 0
