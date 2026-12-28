#!/usr/bin/env bash
# Partes de una novela juntas y cambio de portada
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
U=$(adb shell stat -c %U $D | tr -d '\r'); IMG=https://raw.githubusercontent.com/InvisibleTing/Shorekeeper/main/app/src/main/res/drawable-nodpi/ic_launcher_art.png
adb shell "cp -r /data/local/tmp/semilla/* $D/ && sed -i 's#<map>#<map><string name=\"liveBg\">0</string><string name=\"liveMove\">0</string><string name=\"coverSearch\">$IMG</string>#' $D/shared_prefs/shorekeeper.xml && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c; start 25; t Biblioteca 0 6; shot 01-biblioteca
for i in 1 2; do adb shell input swipe 360 1150 360 450 500; sleep 2; done; shot 02-coleccion
t "Mascotas del mar" -1 4; shot 03-partes; t Continuar 0 8; shot 04-fin-parte-1
echo "== voz de una parte a otra"; adb shell input tap 360 1000; sleep 3; shot 05-barra; t Escuchar 0 45; shot 06-voz-parte-2; back; sleep 1; back; sleep 2; shot 07-tras-voz
adb shell am force-stop $P; start 20; t Biblioteca 0 5
echo "== portadas"; t "Más opciones" 0 3; shot 08-menu; t "Portadas por mejorar" 0 4; shot 09-por-mejorar; t "Mascotas del mar (17-24)" 0 3; shot 10-buscar; t Buscar 0 25; shot 11-navegador
adb shell input swipe 360 800 360 800 1300; sleep 10; shot 12-usar; t Usar 0 6; shot 13-tras-usar
echo "== agrupar a mano"; t "Más opciones" 0 3; t "Seleccionar novelas" 0 3; for i in 1 2; do adb shell input swipe 360 1100 360 400 500; sleep 2; done; shot 14-seleccion
t "Novela de prueba 2" -1 2; t "Novela de prueba 3" -1 2; t Agrupar 0 3; shot 15-nombre; t Agrupar -1 4; shot 16-agrupadas
echo "== guardado"; adb shell am force-stop $P; adb shell "grep -o '\"title\":\"[^\"]*\"[^}]*\"grp\":\"[^\"]\+\"' $D/files/library.json | grep -o '\"title\":\"[^\"]*\"\|\"grp.*'; ls $D/files/novels/*/cover_custom*"
echo "== apariencia"; start 15; t Ajustes 0 4; t Apariencia 0 4; adb shell input swipe 360 1100 360 700 400; sleep 2; shot 17-apariencia
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -40; adb shell cat $D/files/errores.log | tail -30; echo "== FIN"; exit 0
