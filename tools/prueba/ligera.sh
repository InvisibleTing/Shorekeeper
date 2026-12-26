#!/usr/bin/env bash
# Prueba lo que el optimizador (R8) podría romper: plugins, traductores, voces sin internet, PDF, copias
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
S='<string name=\"liveBg\">0</string><string name=\"targetLang\">en</string>'
start 20; pref "$S"; start 15
abrir(){ t Biblioteca 0 4; for i in 1 2 3 4; do adb shell input swipe 360 1150 360 500 400; sleep 1; done; sleep 2; t "$1" -1 5; }
rec(){ t "Más opciones" 0 3; t "Recopilar y traducir (EPUB, PDF o DOCX)" 0 5; }
DL=/sdcard/Download/Shorekeeper
echo "== tiempo de arranque"; for i in 1 2 3; do adb shell am force-stop $P; sleep 2; adb shell am start -W -n $P/.MainActivity | grep TotalTime; sleep 6; done
echo "== traductor del teléfono, EPUB"; abrir "Novela de prueba 12"; shot 01-novela; rec; t Teléfono 0 2; shot 02-ventana; t Empezar 0 5
for i in $(seq 30); do adb shell "ls $DL" 2>/dev/null | grep -q epub && break; sleep 6; done; adb shell ls -la $DL
echo "== Google, PDF"; rec; t Google 0 1; t PDF 0 1; t Empezar 0 5; for i in $(seq 15); do adb shell "ls $DL" | grep -q pdf && break; sleep 5; done
echo "== DOCX"; rec; t DOCX 0 1; t Empezar 0 5; for i in $(seq 15); do adb shell "ls $DL" | grep -q docx && break; sleep 5; done; adb shell ls -la $DL
echo "== importar PDF"; adb shell am force-stop $P; start 12; t Biblioteca 0 4; t "Más opciones" 0 3; t "Importar archivos (EPUB, TXT o PDF)" 0 8; shot 03-elegir-pdf
F=$(adb shell ls $DL | tr -d '\r' | grep pdf | head -1); t "$F" 0 15; shot 04-pdf-importado; adb shell "grep -o 'pdf' $D/files/library.json | wc -l"
echo "== plugin"; adb shell am force-stop $P; start 12; t Explorar 0 4; t Plugins 0 15; adb shell input tap 360 330; sleep 2; adb shell input text "Royal"; sleep 4; shot 05-plugins; t Instalar 0 15; shot 06-instalado; back 2; t "Royal Road" 0 30; shot 07-fuente
echo "== voces sin internet"
voz(){ curl -sSL --retry 3 -o v.tar.bz2 https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$1.tar.bz2; rm -rf voz; mkdir voz; tar xjf v.tar.bz2 -C voz; rm -rf voz/*/espeak-ng-data voz/*/test_wavs; adb shell "mkdir -p $D/files/piper"; adb push voz/$1 $D/files/piper/ >/dev/null; adb shell "chown -R $U:$U $D/files/piper; restorecon -R $D/files/piper; ls $D/files/piper/$1"; }
leer(){ adb shell am force-stop $P; adb shell "sed -i -E 's#<string name=.(ttsEngine|piperVoice).>[^<]*</string>##g' $D/shared_prefs/shorekeeper.xml"; pref "<string name=\\\"ttsEngine\\\">piper</string><string name=\\\"piperVoice\\\">$1</string>"; start 12; t Escuchar 0 5; adb shell input tap 360 1438; sleep ${3:-45}; shot $2; adb shell dumpsys media_session | grep -E "state=PlaybackState" | head -2; adb shell input keyevent MEDIA_PAUSE; }
voz vits-piper-es_ES-carlfm-x_low; leer vits-piper-es_ES-carlfm-x_low 08-voz-piper
voz sherpa-onnx-supertonic-3-tts-int8-2026-05-11; leer supertonic-F1 09-voz-supertonic 70
echo "== copia"; adb shell am force-stop $P; start 12; t Ajustes; t "Biblioteca y descargas" 0 4; adb shell input swipe 360 1200 360 300 300; sleep 2; t "Crear copia" 0 8; shot 10-copia; adb shell ls -la $DL/Copias
echo "== entrada"; adb shell am force-stop $P; adb shell "sed -i 's#name=.splash. value=.false.#name=\"splash\" value=\"true\"#' $D/shared_prefs/shorekeeper.xml"; (adb shell screenrecord --time-limit 14 /sdcard/e.mp4 &) ; sleep 1; adb shell am start -n $P/.MainActivity >/dev/null; sleep 17; adb pull /sdcard/e.mp4 salida/entrada.mp4 >/dev/null
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A22 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal signal|DEBUG" > salida/fallos.txt; adb shell "cat $D/files/errores.log $D/files/cierre.log" > salida/errores.txt 2>&1
echo "== FALLOS"; head -60 salida/fallos.txt; echo "== ERRORES APP"; head -70 salida/errores.txt; echo "== FIN"
exit 0
