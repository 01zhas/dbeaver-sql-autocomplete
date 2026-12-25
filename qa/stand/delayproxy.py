import asyncio, sys
D=float(sys.argv[1])/1000
async def pipe(r,w):
    try:
        while (b:=await r.read(65536)):
            await asyncio.sleep(D); w.write(b); await w.drain()
    except Exception: pass
    finally: w.close()
async def h(r,w):
    ur,uw=await asyncio.open_connection('127.0.0.1',9030)
    await asyncio.gather(pipe(r,uw),pipe(ur,w))
async def main():
    s=await asyncio.start_server(h,'127.0.0.1',3309); await s.serve_forever()
asyncio.run(main())
