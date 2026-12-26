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
adb install -r -g app/build/outputs/apk/release/app-x86_64-release.apk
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
echo "== pausar (con el traductor del teléfono, que es más lento)"
abrir "Novela de prueba 1"; t "Más opciones" 0 3; t "Recopilar y traducir (EPUB, PDF o DOCX)" 0 5; t Todos 0 2; t Teléfono 0 2; shot 21-telefono; t Empezar 0 6; back; t Actividad 0 4; shot 22-actividad
t "Tareas •" 0 1; for i in $(seq 20); do [ "$(adb shell "ls $D/files/novels/*/tr 2>/dev/null | wc -l" | tr -d '\r')" -gt 6 ] && break; sleep 5; done; shot 23-en-marcha; t Pausar 0 6; shot 24-pausada; est; sleep 20; est
adb shell am force-stop $P; start 14; t Actividad 0 4; shot 25-pausada-tras-cerrar; t Continuar 0 15; shot 26-continua; est; t Cancelar 0 6; shot 27-cancelada; est
echo "== navegador"; t Explorar 0 4; t Sitios 0 5; adb shell input tap 360 260; sleep 2; adb shell input text "https://es.wikipedia.org/wiki/Luna"; adb shell input keyevent ENTER; sleep 25; shot 31-google
t "文→EN" 0 3; t Microsoft 0 25; shot 32-microsoft; t "文→EN" 0 3; t "Sin traducir" 0 12; shot 33-original; t Traducir 0 3; t "Teléfono (sin internet)" 0 60; shot 34-telefono
echo "== plugin"; adb shell am force-stop $P; start 12; t Explorar 0 4; t Plugins 0 15; adb shell input tap 360 330; sleep 2; adb shell input text "Royal"; sleep 4; t Instalar 0 15; adb shell am force-stop $P; start 12; t Explorar 0 4; for i in 1 2; do adb shell input swipe 360 1100 360 500 400; sleep 2; done; shot 41-explorar; t "Royal Road" 0 35; shot 42-fuente; adb shell input tap 180 700; sleep 20; shot 43-novela-plugin
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A22 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal signal|DEBUG" > salida/fallos.txt; adb shell "cat $D/files/errores.log $D/files/cierre.log" > salida/errores.txt 2>&1
echo "== FALLOS"; head -60 salida/fallos.txt; echo "== ERRORES APP"; head -70 salida/errores.txt; echo "== FIN"
exit 0
