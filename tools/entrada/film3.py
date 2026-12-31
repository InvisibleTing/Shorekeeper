import asyncio,sys,os
from playwright.async_api import async_playwright
fps=int(sys.argv[1]); ts=[float(x) for x in sys.argv[3:]] or [i/fps for i in range(452)]; out=sys.argv[2]; os.makedirs(out,exist_ok=True)
async def main():
    async with async_playwright() as p:
        b=await p.chromium.launch(args=["--allow-file-access-from-files"]); pg=await b.new_page(viewport={"width":1080,"height":2340}); pg.on("pageerror",lambda e:print("ERR",e))
        await pg.goto("file:///tmp/en/entrada_app.html"); await pg.wait_for_function("window.ready===true",timeout=20000); await pg.wait_for_timeout(500)
        for i,t in enumerate(ts): await pg.evaluate("([t,i])=>new Promise((r,x)=>{const g=new Image();g.onload=()=>{window.BGI=g;try{render(t);r()}catch(e){x(e)}};g.onerror=()=>x(new Error('falta '+i));g.src='bg/'+String(i).padStart(4,'0')+'.jpg'})",[t,min(451,round(t*60))]); await pg.screenshot(path=f"{out}/{i:04d}.jpg",type="jpeg",quality=96)
        await b.close()
asyncio.run(main())
