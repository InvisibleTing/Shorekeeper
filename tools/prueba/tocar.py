"""Toca en la pantalla el elemento con ese texto. Uso: tocar.py TEXTO [cuál: 0 = primero, -1 = último]"""
import re,subprocess,sys,time
txt,which=sys.argv[1],int(sys.argv[2])
for _ in range(4):
    x=subprocess.run('adb exec-out uiautomator dump /dev/tty',shell=True,capture_output=True,text=True).stdout
    m=[b for a,c,b in re.findall(r'text="([^"]*)"[^>]*?content-desc="([^"]*)"[^>]*?bounds="(\[[^"]*)"',x) if txt.lower() in (a.lower(),c.lower())]
    if m:
        a=list(map(int,re.findall(r'\d+',m[which]))); subprocess.run(f'adb shell input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}',shell=True); print('toqué',txt,a); sys.exit()
    time.sleep(2)
print('NO ENCONTRÉ',txt, '| pantalla vacía' if 'hierarchy' not in x else re.findall(r'text="([^"]+)"',x)[:25])
