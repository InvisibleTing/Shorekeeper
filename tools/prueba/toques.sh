#!/usr/bin/env bash
# A 1440×3200: toca dos pestañas muy seguidas y mira si se queda en la segunda. Compara la versión publicada con la nueva.
P=io.github.invisibleting.shorekeeper; D=/data/data/$P; mkdir -p salida
shot(){ adb exec-out screencap -p > "salida/$1.png"; }
adb wait-for-device; adb root; sleep 3; adb wait-for-device
adb shell setprop ro.hw_timeout_multiplier 20; adb shell stop; sleep 3; adb shell start; sleep 5; adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop init.svc.bootanim | tr -d '\r')" = stopped ] && adb shell pm path android >/dev/null 2>&1 && break; sleep 3; done; sleep 15; adb shell input keyevent 82
adb shell settings put secure immersive_mode_confirmations confirmed; adb shell settings put global animator_duration_scale 1
adb shell wm size 1440x3200; adb shell wm density 560
curl -sL -o vieja.apk https://github.com/InvisibleTing/Shorekeeper/releases/download/v0.13.2/$(curl -s https://api.github.com/repos/InvisibleTing/Shorekeeper/releases/tags/v0.13.2 | grep -oE '"name": "[^"]*x86_64[^"]*apk"' | cut -d'"' -f4); ls -la vieja.apk
python3 tools/prueba/sembrar.py semilla; adb push semilla /data/local/tmp/semilla >/dev/null
X=(194 457 720 983 1246); tap(){ adb shell input tap ${X[$1]} 2920; }
probar(){ # $1 nombre, $2 apk
  adb uninstall $P >/dev/null 2>&1; adb install -g "$2"; U=$(adb shell stat -c %U $D | tr -d '\r')
  adb shell "cp -r /data/local/tmp/semilla/* $D/ && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
  adb logcat -c; adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 25; shot $1-0-inicio
  adb shell dumpsys gfxinfo $P reset >/dev/null; sleep 12
  echo "== $1 cuadros en reposo (12 s)"; adb shell dumpsys gfxinfo $P | grep -E "Total frames|Janky frames:|50th|90th" | head -4
  n=1; for c in "1 2 .5" "3 4 .9" "0 1 1.3" "2 3 1.7" "4 2 .7" "1 0 1.1"; do set -- $1 $2 $c
    adb shell "input tap ${X[$3]} 2920; sleep $5; input tap ${X[$4]} 2920"; sleep 9; shot $1-$n-debe-ser-$4; n=$((n+1)); done
  adb logcat -d > salida/log-$1.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A12 salida/log-$1.txt | head -30; adb shell cat $D/files/errores.log | tail -8
}
probar vieja vieja.apk
probar nueva app/build/outputs/apk/release/app-x86_64-release.apk
echo "== entrada"; adb shell am force-stop $P; adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $P/.MainActivity >/dev/null
for i in $(seq -w 1 16); do shot entrada-$i; done
echo "== intensidad 0"; adb shell am force-stop $P; adb shell "grep -o 'name=\"artStrength[^/]*' $D/shared_prefs/shorekeeper.xml"
echo "== FIN"; exit 0
