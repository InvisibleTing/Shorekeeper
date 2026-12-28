#!/usr/bin/env bash
# Solo nombres y voz: Nombres, filtro de voz, luz cálida, gestos, lectura enfocada, calendario y diccionario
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
python3 - <<'P'
import json,hashlib,datetime
sha=lambda s: hashlib.sha1(s.encode()).hexdigest()[:24]; k=sha('local|paste:prueba0')
p=['La luna caía sobre la orilla y Wei Xiao miró el mar.','* * * ~~~ ★★★','Visita novelasligeras.com para leer más capítulos gratis.','Al amanecer, Wei Shao tomó la espada y saludó a Lin Yue.','[N/T: una nota del traductor]','Entonces Lin Yue sonrió, y Wei Xiao también.']+[f'Párrafo {i}. Dijo que Wei Shao volvería pronto a la orilla.' for i in range(20)]
json.dump({'p':p},open(f"semilla/files/novels/{k}/ch/{sha('local:txt:0')}.json",'w'))
h=datetime.date.today(); d={str(h-datetime.timedelta(i)):[(i*37%90)*60000,(i*53%120)*60000,i%7] for i in range(1,24) if i%6}
x=open('semilla/shared_prefs/shorekeeper.xml').read().replace('<map>','<map><string name="calMode">on</string><string name="liveBg">0</string><string name="liveMove">0</string><string name="stDiario">'+json.dumps(d).replace('"','&quot;')+'</string>'); open('semilla/shared_prefs/shorekeeper.xml','w').write(x)
P
adb push semilla /data/local/tmp/semilla >/dev/null; U=$(adb shell stat -c %U $D | tr -d '\r')
adb shell "cp -r /data/local/tmp/semilla/* $D/ && chown -R $U:$U $D/files $D/shared_prefs && chmod -R u+rwX,go-rwx $D/files $D/shared_prefs && restorecon -R $D"
adb logcat -c; start 25; t Leer 0 10; shot 01-lector
echo "== palabra"; Y=$(python3 -c "
import subprocess,re
x=subprocess.run('adb exec-out uiautomator dump /dev/tty',shell=True,capture_output=True,text=True).stdout
b=re.search(r'text=\"La luna ca[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',x); a=list(map(int,b.groups())); print(a[0]+130,a[1]+30)"); echo "en $Y"
adb shell input swipe $Y $Y 900; sleep 14; shot 02-significado; t "Corregir este nombre en la novela" 0 4; shot 03-nombres
sleep 1
python3 - <<'P'
import subprocess,re,time
def ui(): return subprocess.run('adb exec-out uiautomator dump /dev/tty',shell=True,capture_output=True,text=True).stdout
x=ui(); e=[tuple(map(int,m)) for m in re.findall(r'class="android.widget.EditText"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]',x)]; print('campos',e)
def put(i,t):
    a=e[i]; subprocess.run(f'adb shell input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}',shell=True); time.sleep(1); subprocess.run('adb shell "input keyevent MOVE_END; for i in $(seq 40); do input keyevent DEL; done"',shell=True); subprocess.run(f"adb shell input text '{t}'",shell=True); time.sleep(1)
if len(e)>1: put(0,'Wei%sShao'); put(1,'Wei%sXiao')
P
shot 05-escrito; t Corregir 0 4; shot 06-corregido
echo "== voz"; adb shell input tap 360 800; sleep 3; t "Leer en voz alta" 0 6; shot 07-voz; sleep 7; shot 08-voz; sleep 9; shot 09-voz; adb shell input keyevent MEDIA_PAUSE; sleep 2; adb shell am force-stop $P
adb logcat -d > salida/logcat.txt; grep -E "FATAL EXCEPTION|ANR in|Fatal signal" -A14 salida/logcat.txt | grep -E "AndroidRuntime|ANR in|Fatal" | head -40; adb shell cat $D/files/errores.log | tail -30; echo "== FIN"; exit 0
