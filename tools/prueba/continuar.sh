#!/usr/bin/env bash
# Prueba de elegir traductor y de continuar tareas pausadas o cortadas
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
pref(){ adb shell am force-stop $P; adb shell "sed -i 's#<map>#<map>$1#' $D/shared_prefs/shorekeeper.xml"; }
S='<string name=\"liveBg\">0</string><string name=\"targetLang\">en</string><string name=\"exportTranslate\">1</string>'
start 20; pref "$S"; start 15
N=$(adb shell "ls -t $D/files/novels" | tr -d '\r')
est(){ echo "  traducidos: $(adb shell "ls $D/files/novels/*/tr 2>/dev/null | wc -l" | tr -d '\r')   trabajos: $(adb shell "cat $D/shared_prefs/trabajos.xml" | grep -o 'state&quot;:&quot;[a-z]*' | sed 's/.*;//' | tr '\n' ' ')"; }
abrir(){ t Biblioteca 0 4; for i in 1 2 3 4; do adb shell input swipe 360 1150 360 500 400; sleep 1; done; sleep 2; t "$1" -1 5; }
abrir "Novela de prueba 1"; shot 01-novela; t "Más opciones" 0 3; t "Recopilar y traducir (EPUB, PDF o DOCX)" 0 5; shot 02-ventana
t Todos 0 2; adb shell input swipe 360 1200 360 300 400; sleep 2; shot 03-ventana-abajo; t Empezar 0 9; est
echo "== la app se cierra a la mitad"; adb shell am force-stop $P; est; adb shell "ls $D/files/novels/*/tr | head -1" ; start 14; shot 04-al-volver
t Actividad 0 4; shot 05-sin-terminar; t Historial 0 3; shot 06-historial; t Tareas 0 3
adb shell "touch /data/local/tmp/marca"; ANTES=$(adb shell "ls $D/files/novels/*/tr | wc -l" | tr -d '\r')
t Continuar 0 5; shot 07-continuando; est; t Pausar 0 6; shot 08-pausada; est; t Continuar 0 4
for i in $(seq 40); do sleep 6; adb shell "ls /sdcard/Download/Shorekeeper/" | grep -q epub && break; done; sleep 3; shot 09-terminada; est; adb shell "ls -la /sdcard/Download/Shorekeeper/"
echo "  ya estaban antes: $ANTES; reescritos después de continuar: $(adb shell "find $D/files/novels -path '*tr*' -name '*.json' -newer /data/local/tmp/marca | wc -l")"
echo "== sin internet"; adb shell svc wifi disable; adb shell svc data disable; sleep 4
abrir "Novela de prueba 12"; t "Más opciones" 0 3; t "Recopilar y traducir (EPUB, PDF o DOCX)" 0 5; adb shell input swipe 360 1200 360 300 400; sleep 2; t Microsoft 0 1; t Empezar 0 45; t Actividad 0 4; t Tareas 0 3; shot 10-sin-internet; est
for i in 1 2 3 4 5 6; do adb shell "cat $D/shared_prefs/trabajos.xml" | grep -q failed && break; sleep 20; done; shot 11-se-detuvo; est
adb shell svc wifi enable; adb shell svc data enable; sleep 20; t Continuar 0 40; shot 12-tras-volver-internet; est; adb shell "ls /sdcard/Download/Shorekeeper/"
echo "== navegador"; t Explorar 0 4; t Sitios 0 5; t Todos 0 4; adb shell input tap 360 800; sleep 25; shot 13-navegador; t "文→EN" 0 3; shot 14-menu; t Microsoft 0 20; shot 15-microsoft; t "文→EN" 0 3; t "Sin traducir" 0 15; shot 16-original
echo "== ajustes"; back; back; back; t Ajustes 0 4; shot 17-ajustes; t "Traducción" 0 4; shot 18-traduccion
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A22 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal signal|DEBUG" > salida/fallos.txt; adb shell "cat $D/files/errores.log $D/files/cierre.log" > salida/errores.txt 2>&1
echo "== FALLOS"; head -60 salida/fallos.txt; echo "== ERRORES APP"; head -70 salida/errores.txt; echo "== FIN"
exit 0
