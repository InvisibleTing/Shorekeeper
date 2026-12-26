#!/usr/bin/env bash
# Desde la versión anterior: borrar archivos de verdad, selección múltiple, liberar espacio, fondo vivo y sonido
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
adb install -g vieja.apk
python3 tools/prueba/sembrar.py semilla
adb push semilla /data/local/tmp/semilla >/dev/null
U=$(adb shell stat -c %U $D)
adb shell "cp -r /data/local/tmp/semilla/* $D/ && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c
DL=/sdcard/Download/Shorekeeper; python3 tools/prueba/epubs.py libros; adb shell mkdir -p $DL; for f in libros/*.epub; do adb push "$f" $DL/ >/dev/null; done; adb shell ls -la $DL
largo(){ adb shell input swipe $1 $2 $1 $2 1100; sleep ${3:-3}; }
echo "== versión anterior: elegir la carpeta"; start 20; adb shell am force-stop $P; adb shell "sed -i 's#<map>#<map><string name=\"liveBg\">0</string><string name=\"liveMove\">0</string>#' $D/shared_prefs/shorekeeper.xml"; start 15
t Biblioteca 0 20; t SHOREKEEPER 0 4; t "Revisar la carpeta Shorekeeper" 0 6; t "Elegir la carpeta" 0 8; shot 01-elegir; t "Use this folder" 0 4; t Allow 0 12; shot 02-carpeta
adb shell "grep -o 'Libro [A-Z][a-z]*' $D/files/library.json | sort | uniq -c"
echo "== actualizar a la nueva"; adb shell am force-stop $P; adb install -r -g app/build/outputs/apk/release/app-x86_64-release.apk; start 25; shot 03-inicio
echo "== liberar espacio"; t Ajustes 0 4; shot 06-ajustes; t "Liberar espacio" 0 5; shot 07-espacio; adb shell "du -s $D/files/novels"; t Borrar 0 3; shot 08-confirmar; t Borrar -1 5; shot 09-espacio; adb shell "du -s $D/files/novels"; back 3
echo "== borrar uno para siempre"; t Biblioteca 0 15; t SHOREKEEPER 0 5; adb shell input swipe 360 1000 360 700 500; sleep 2; shot 10-carpeta
python3 - <<'PY'
import re,subprocess
x=subprocess.run('adb exec-out uiautomator dump /dev/tty',shell=True,capture_output=True,text=True).stdout
m=re.findall(r'text="(Libro \w+)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x); print(m)
open('pos.txt','w').write('\n'.join(f'{(int(a)+int(c))//2} {(int(b)+int(d))//2}' for _,a,b,c,d in m))
PY
sort -u pos.txt > pos2.txt; largo $(sed -n 1p pos2.txt) 3; shot 11-opciones; t "Eliminar para siempre (también el archivo)" 0 5; shot 12-confirmar; t "Eliminar para siempre" 0 6; shot 13-permiso; t Continuar 0 8; shot 14-selector; t "Use this folder" 0 4; t Allow 0 8; shot 15-borrado; adb shell ls -la $DL
echo "== seleccionar varias"; t "Más opciones" 0 3; t "Seleccionar novelas" 0 3; adb shell input tap $(sed -n 1p pos2.txt); sleep 1; adb shell input tap $(sed -n 2p pos2.txt); sleep 2; shot 16-seleccion; t "Eliminar para siempre" 0 5; shot 17-confirmar; t "Eliminar para siempre" -1 8; shot 18-borradas; adb shell ls -la $DL
echo "== quitar varias de la app"; start 12; t Biblioteca 0 3; t "Más opciones" 0 3; t "Seleccionar novelas" 0 3; t Todas -1 2; shot 19-todas; t "Quitar de la app" 0 3; shot 20-quitar; t Quitar -1 5; shot 21-vacia; adb shell "wc -c $D/files/library.json"
echo "== fondo vivo"; adb shell am force-stop $P; adb shell "sed -i 's#<string name=.liveMove.>0</string>##' $D/shared_prefs/shorekeeper.xml"; start 15; for i in a b c d; do shot 21$i-fondo; sleep 2; done
echo "== entrada con sonido"; adb shell am force-stop $P; adb shell settings put global animator_duration_scale 1; adb shell "sed -i 's#name=.splash. value=.false.#name=\"splash\" value=\"true\"#' $D/shared_prefs/shorekeeper.xml"
adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $P/.MainActivity >/dev/null; sleep 6; adb shell dumpsys audio | grep -iE "$P|piid" | tail -5; sleep 12; shot 22-tras-entrada
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A22 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal signal|DEBUG" > salida/fallos.txt; adb shell "cat $D/files/errores.log $D/files/cierre.log" > salida/errores.txt 2>&1
echo "== FALLOS"; head -60 salida/fallos.txt; echo "== ERRORES APP"; head -70 salida/errores.txt; echo "== FIN"
exit 0
