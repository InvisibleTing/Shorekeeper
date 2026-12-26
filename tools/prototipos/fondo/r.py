import sys,asyncio,base64,os
from playwright.async_api import async_playwright
VW,VH=map(int,sys.argv[1].split('x')); ts=[float(x) for x in sys.argv[2].split(',')] if ',' in sys.argv[2] else [i/30 for i in range(int(float(sys.argv[2])*30))]
async def m():
    async with async_playwright() as p:
        b=await p.chromium.launch(executable_path='/usr/bin/google-chrome',args=['--allow-file-access-from-files','--no-sandbox','--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader'])
        g=await b.new_page(); g.on('console',lambda e:print(e.text)); g.on('pageerror',lambda e:print('E',e))
        await g.add_init_script(f'window.VW={VW};window.VH={VH}'); await g.goto('file:///tmp/bg/p.html'); await g.wait_for_function('window.ready',timeout=30000)
        os.makedirs('/tmp/bg/f',exist_ok=True)
        for i,t in enumerate(ts):
            d=await g.evaluate('t=>R(t)',t); open(f'/tmp/bg/f/{i:04}.jpg','wb').write(base64.b64decode(d.split(',')[1]))
        await b.close()
asyncio.run(m())
