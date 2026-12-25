import subprocess, time, sys, io, os
from PIL import Image, ImageChops
os.environ['DISPLAY']=':99'
def shot():
    p=subprocess.run(['import','-window','root','png:-'],capture_output=True)
    return Image.open(io.BytesIO(p.stdout)).convert('RGB').crop((372,150,920,260))
def x(*a): subprocess.run(['xdotool',*a],check=True)
def ghost_latency(text, timeout=15):
    x('mousemove','640','450','click','1'); time.sleep(0.5)
    x('key','ctrl+a'); x('key','BackSpace'); time.sleep(0.5)
    x('type','--delay','60',text)
    t0=time.time(); frames=[]; first=None
    while time.time()-t0<timeout:
        im=full(); el=time.time()-t0
        pop=im.crop((480,196,810,408))
        if first is None and sum(1 for x in range(0,330,6) for y in range(0,212,6) if pop.getpixel((x,y))==(51,135,197))>=10: first=round(el,2)
        frames.append((el,pop.tobytes()))
    im.save(os.environ.get('SHOT',os.path.join(os.environ.get('RIG','/tmp/sqlghost-stand'),'last.png')))
    final=frames[-1][1]; k=len(frames)
    while k>0 and frames[k-1][1]==final: k-=1
    return (first, round(frames[k][0],2) if k<len(frames) else 0)
def full():
    p=subprocess.run(['import','-window','root','png:-'],capture_output=True)
    return Image.open(io.BytesIO(p.stdout)).convert('RGB')
if __name__=='__main__':
    print(ghost_latency(sys.argv[1]))
