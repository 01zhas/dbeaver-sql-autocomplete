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
    pre=os.environ.get('PRE')
    if pre:  # typed first, then a pause (the relation is read in the background while the user goes on typing)
        x('type','--delay','60',pre); time.sleep(float(os.environ.get('PRE_WAIT','3')))
    x('type','--delay','60',text)
    t0=time.time(); frames=[]; first=None; base=None; xend=None; seen=0
    while time.time()-t0<timeout:
        im=full(); el=time.time()-t0
        pop=im.crop((480,196,810,408))
        if xend is None:
            # the text typed so far ends where the line stops differing from its background (monospace editor, line 1)
            bg=im.getpixel((905,163)); row=[im.getpixel((px,163)) for px in range(372,905)]
            xs=[372+i for i,c in enumerate(row) if c!=bg]
            xend=(max(xs) if xs else 372)
            base=im.crop((xend+8,154,920,172)).tobytes()
        line=im.crop((xend+8,154,920,172)).tobytes()
        ghost=line!=base
        seen=seen+1 if ghost else 0
        popup=sum(1 for X in range(0,330,6) for Y in range(0,212,6) if pop.getpixel((X,Y))==(51,135,197))>=10
        if first is None and (popup or seen>=2): first=round(el,2)
        if os.environ.get('FRAMES') and (not frames or frames[-1][1]!=pop.tobytes()+line) and len(frames)<400:
            im.crop((372,150,920,420)).save('%s_%05.2f.png'%(os.environ['FRAMES'],el))
        frames.append((el,pop.tobytes()+line))
    im.save(os.environ.get('SHOT',os.path.join(os.environ.get('RIG','/tmp/sqlghost-stand'),'last.png')))
    final=frames[-1][1]; k=len(frames)
    while k>0 and frames[k-1][1]==final: k-=1
    return (first, round(frames[k][0],2) if k<len(frames) else 0)
def full():
    p=subprocess.run(['import','-window','root','png:-'],capture_output=True)
    return Image.open(io.BytesIO(p.stdout)).convert('RGB')
if __name__=='__main__':
    print(ghost_latency(sys.argv[1]))
