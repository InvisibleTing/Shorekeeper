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
adb install -r -g app/build/outputs/apk/release/app-x86_64-release.apk
python3 tools/prueba/sembrar.py semilla
adb push semilla /data/local/tmp/semilla >/dev/null
U=$(adb shell stat -c %U $D)
adb shell "cp -r /data/local/tmp/semilla/* $D/ && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c
start 25; shot 01-inicio
pref(){ adb shell am force-stop $P; adb shell "sed -i 's#<map>#<map><string name=\"$1\">$2</string>#' $D/shared_prefs/shorekeeper.xml"; }
echo "== resto del recorrido con el fondo quieto (para poder leer la pantalla)"; pref liveBg 0; start 15
t Biblioteca 0 4; shot 02-biblioteca
for i in 1 2 3 4; do adb shell input swipe 360 1150 360 500 400; sleep 1; done; sleep 2; shot 03-biblioteca-abajo
t "Novela de prueba 1" -1 5; shot 04-novela
for i in 1 2 3 4; do adb shell input swipe 360 1150 360 400 300; sleep 1; done; sleep 2; shot 05-capitulos
adb shell input tap 330 800; sleep 6; shot 06-lector
back; shot 07-capitulos-al-volver; back; shot 08-biblioteca-al-volver
t Explorar; shot 09-explorar
t Sitios 0 5; shot 10-sitios; t Todos 0 4; for i in 1 2 3; do adb shell input swipe 360 1150 360 500 400; sleep 1; done; sleep 1; shot 11-lista-sitios
adb shell input tap 360 800; sleep 25; shot 12-navegador
echo "== matar el motor web"; adb shell 'for x in $(ps -A -o PID,NAME | grep sandboxed_process | sed "s/^ *//" | cut -d" " -f1); do echo mato $x; kill -9 $x; done'; sleep 15; shot 13-tras-caida-web
adb shell 'ps -A -o PID,NAME | grep sandboxed_process'
back; back; back; shot 14-tras-cerrar-navegador
echo "== claves aparte"; adb shell "grep -c gemini $D/shared_prefs/claves.xml; grep -c aiProviders $D/shared_prefs/shorekeeper.xml"
adb shell am force-stop $P; start 12
t Ajustes; shot 15-ajustes; t "Biblioteca y descargas" 0 4; shot 16-ajustes-biblioteca
adb shell input swipe 360 1200 360 300 300; sleep 2; t "Crear copia" 0 8; shot 17-copia; adb shell "ls -la /sdcard/Download/Shorekeeper/Copias/"
back; adb shell am force-stop $P; start 12
t Escuchar 0 5; adb shell input tap 360 1438; sleep 50; shot 18-escuchando
echo "== reproductores abiertos por la app"; adb shell dumpsys media.player | grep -c "pid($(adb shell pidof $P | tr -d '\r'))" ; adb shell dumpsys media_session | grep -A14 "Shorekeeper" | grep -E "state=|description" | head -3
adb shell input keyevent MEDIA_PAUSE; sleep 2; back
echo "== modo día"; pref themeMode claro; start 12; shot 19-dia-inicio; t Ajustes; shot 20-dia-ajustes
echo "== biblioteca dañada"; adb shell am force-stop $P; adb shell "ls $D/files/ | grep library; echo basura > $D/files/library.json"
start 12; shot 21-biblioteca-recuperada; adb shell "ls $D/files/ | grep library"
echo "== restaurar la copia con la biblioteca vacía"; adb shell am force-stop $P; adb shell "rm -rf $D/files/library.json* $D/files/novels"; start 10
t Ajustes; t "Biblioteca y descargas" 0 4; adb shell input swipe 360 1200 360 300 300; sleep 2; t Restaurar 0 6; shot 23-elegir-copia
F=$(adb shell ls /sdcard/Download/Shorekeeper/Copias/ | tr -d '\r' | head -1); t "$F" 0 4; t Restaurar -1 15; shot 24-restaurada; adb shell "ls $D/files/novels | wc -l"
echo "== toques al azar"; adb shell settings put system accelerometer_rotation 0
adb shell monkey -p $P --throttle 150 --pct-syskeys 0 --pct-appswitch 0 --pct-rotation 0 --pct-flip 0 --pct-majornav 5 -s 7 2500 2>&1 | grep -E "injected|CRASH|crash|NOT RESP" | head
adb shell am start -n $P/.MainActivity >/dev/null; sleep 5; shot 22-tras-monkey
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A22 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal signal|DEBUG" > salida/fallos.txt; adb shell "cat $D/files/errores.log $D/files/cierre.log" > salida/errores.txt 2>&1
echo "== FALLOS"; head -60 salida/fallos.txt; echo "== ERRORES APP"; head -70 salida/errores.txt; echo "== FIN"
exit 0
