#!/usr/bin/env python3
"""Original procedural art + synthesized audio for XYQEN Missile Sim."""
import math, os, random, struct, wave
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.abspath(__file__))
ART = os.path.join(ROOT, "app/src/main/assets/art")
AUD = os.path.join(ROOT, "app/src/main/assets/audio")
RES = os.path.join(ROOT, "app/src/main/res")
random.seed(66)

def lerp(a,b,t): return tuple(int(a[i]+(b[i]-a[i])*t) for i in range(3))

def sky(name, top, mid, bot, glow, seed):
    random.seed(seed); W,H=1600,1000
    im=Image.new("RGB",(W,H)); d=ImageDraw.Draw(im,"RGBA")
    for y in range(H):
        t=y/H
        c=lerp(top,mid,t*2) if t<.5 else lerp(mid,bot,(t-.5)*2)
        d.line([(0,y),(W,y)],fill=c)
    # stars / particles
    for _ in range(900):
        x,y=random.random()*W,random.random()*H*.72
        r=random.random()*1.8+.4; a=int(40+random.random()*170*(1-y/H))
        d.ellipse([x-r,y-r,x+r,y+r],fill=(255,255,255,a))
    # glow sun/moon
    gx,gy=W*.78,H*.24
    for r in range(340,0,-8):
        a=int(46*(1-r/340)); d.ellipse([gx-r,gy-r,gx+r,gy+r],fill=glow+(a,))
    d.ellipse([gx-54,gy-54,gx+54,gy+54],fill=glow+(235,))
    # distant ridges
    for layer,(base,amp,col) in enumerate([(.68,70,(18,32,54,190)),(.78,95,(10,20,38,225)),(.9,60,(4,8,16,255))]):
        pts=[(0,H)]
        for x in range(0,W+40,40):
            y=H*base+math.sin(x*.004+seed+layer*2)*amp*.5+math.sin(x*.011+layer)*amp*.3+random.uniform(-14,14)
            pts.append((x,y))
        pts.append((W,H)); d.polygon(pts,fill=col)
    # trajectory arc + vehicle silhouette (generic fictional)
    pts=[]
    for i in range(161):
        t=i/160; x=W*.08+t*W*.8; y=H*.84-math.sin(t*math.pi)*H*.52
        pts.append((x,y))
    for w,a in [(13,28),(7,70),(3,220)]:
        d.line(pts,fill=(0,229,255,a),width=w)
    x,y=pts[112]; ang=math.atan2(pts[113][1]-pts[111][1],pts[113][0]-pts[111][0])
    for s,col in [(1.25,(255,140,40,120)),(1.0,(240,248,255,255))]:
        L=92*s; Wd=15*s
        nose=(x+math.cos(ang)*L*.62,y+math.sin(ang)*L*.62)
        tail=(x-math.cos(ang)*L*.38,y-math.sin(ang)*L*.38)
        px,py=-math.sin(ang),math.cos(ang)
        d.polygon([nose,(tail[0]+px*Wd,tail[1]+py*Wd),(tail[0]-px*Wd,tail[1]-py*Wd)],fill=col)
    # grain for texture richness
    noise=Image.effect_noise((W,H),22).convert("L")
    im=Image.blend(im,Image.merge("RGB",(noise,noise,noise)),0.055)
    im=im.filter(ImageFilter.GaussianBlur(.4))
    im.save(os.path.join(ART,name),quality=90)

sky("hero_dawn.jpg",(3,8,24),(12,42,78),(46,24,44),(255,176,92),11)
sky("hero_night.jpg",(0,2,10),(4,18,42),(8,10,28),(170,220,255),22)
sky("hero_storm.jpg",(8,12,22),(28,44,62),(18,22,30),(255,210,120),33)
sky("hero_aurora.jpg",(1,10,18),(4,42,54),(10,20,34),(80,255,190),44)
sky("hero_desert.jpg",(16,10,28),(72,38,52),(92,52,34),(255,190,100),55)
sky("hero_ocean.jpg",(2,10,30),(6,48,82),(4,26,48),(140,230,255),66)

# dotted globe texture
W,H=1600,1000; im=Image.new("RGB",(W,H),(0,4,12)); d=ImageDraw.Draw(im,"RGBA")
cx,cy,R=W//2,H//2,430
for r in range(R,0,-6):
    t=1-r/R; d.ellipse([cx-r,cy-r,cx+r,cy+r],fill=lerp((2,14,34),(16,72,120),t)+(255,))
for lat in range(-75,76,15):
    pts=[]
    for lon in range(-180,181,3):
        la,lo=math.radians(lat),math.radians(lon)
        x=cx+R*math.cos(la)*math.sin(lo); y=cy-R*math.sin(la)
        pts.append((x,y))
    d.line(pts,fill=(0,229,255,52),width=2)
for lon in range(-180,181,15):
    pts=[]
    for lat in range(-90,91,3):
        la,lo=math.radians(lat),math.radians(lon)
        x=cx+R*math.cos(la)*math.sin(lo); y=cy-R*math.sin(la)
        pts.append((x,y))
    d.line(pts,fill=(0,229,255,40),width=2)
random.seed(7)
for _ in range(2600):
    a=random.random()*math.tau; rr=R*math.sqrt(random.random())
    x,y=cx+rr*math.cos(a),cy+rr*math.sin(a)
    # fake continents via blobs
    if math.sin(x*.006)*math.cos(y*.008)+math.sin((x+y)*.003)>.25:
        d.ellipse([x-2,y-2,x+2,y+2],fill=(120,255,220,150))
d.ellipse([cx-R,cy-R,cx+R,cy+R],outline=(0,229,255,220),width=4)
im.save(os.path.join(ART,"globe.jpg"),quality=92)

# icon
for folder,size in [("mipmap-mdpi",48),("mipmap-hdpi",72),("mipmap-xhdpi",96),("mipmap-xxhdpi",144),("mipmap-xxxhdpi",192)]:
    os.makedirs(os.path.join(RES,folder),exist_ok=True)
    s=size*4; im=Image.new("RGBA",(s,s),(0,0,0,255)); d=ImageDraw.Draw(im)
    for i in range(s):
        d.line([(0,i),(s,i)],fill=lerp((0,4,14),(8,34,64),i/s)+(255,))
    d.arc([s*.08,s*.18,s*.92,s*.98],start=180,end=355,fill=(0,229,255,255),width=max(4,s//36))
    # generic dart
    cx,cy=s*.66,s*.30; ang=-.55; L=s*.52; Wd=s*.075
    nose=(cx+math.cos(ang)*L*.62,cy+math.sin(ang)*L*.62); tail=(cx-math.cos(ang)*L*.38,cy-math.sin(ang)*L*.38)
    px,py=-math.sin(ang),math.cos(ang)
    d.polygon([nose,(tail[0]+px*Wd,tail[1]+py*Wd),(tail[0]-px*Wd,tail[1]-py*Wd)],fill=(245,250,255,255))
    d.polygon([tail,(tail[0]-math.cos(ang)*L*.18+px*Wd*1.7,tail[1]-math.sin(ang)*L*.18+py*Wd*1.7),(tail[0]-math.cos(ang)*L*.1,tail[1]-math.sin(ang)*L*.1)],fill=(255,150,50,255))
    im=im.resize((size,size),Image.LANCZOS)
    im.save(os.path.join(RES,folder,"ic_launcher.png")); im.save(os.path.join(RES,folder,"ic_launcher_round.png"))
big=Image.open(os.path.join(RES,"mipmap-xxxhdpi/ic_launcher.png")).resize((512,512),Image.LANCZOS)
big.save(os.path.join(ART,"icon-512.png"))

# audio synth
SR=44100
def wav(name, samples):
    path=os.path.join(AUD,name)
    with wave.open(path,"wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        frames=b"".join(struct.pack("<h",max(-32767,min(32767,int(s*32767)))) for s in samples)
        w.writeframes(frames)

def tone(dur,f0,f1,amp=.5,noise=0.0,seed=1):
    random.seed(seed); out=[]; ph=0
    for i in range(int(SR*dur)):
        t=i/SR; f=f0+(f1-f0)*(i/(SR*dur)); ph+=math.tau*f/SR
        env=math.sin(math.pi*min(1,i/(SR*dur)))**.7
        out.append(amp*env*(math.sin(ph)+noise*random.uniform(-1,1)))
    return out

wav("launch.wav",tone(1.6,90,620,.55,.55,3))
wav("intercept.wav",tone(.8,1400,320,.5,.25,4))
wav("boom.wav",tone(1.2,160,38,.8,.9,5))
wav("success.wav",tone(.55,660,1320,.4,0,6))
wav("click.wav",tone(.09,900,700,.25,0,7))
wav("alarm.wav",tone(.7,880,880,.32,0,8))
# ambient loop 24s stereo-ish mono pad
out=[]
for i in range(SR*24):
    t=i/SR; env=.75+.25*math.sin(math.tau*t/24)
    out.append(.16*env*(math.sin(math.tau*55*t)+.6*math.sin(math.tau*82.5*t+math.sin(t*.3))+.35*math.sin(math.tau*110*t)))
wav("ambient.wav",out)
print("assets done")
for root,_,files in os.walk(os.path.join(ROOT,"app/src/main/assets")):
    for f in files:
        p=os.path.join(root,f); print(os.path.relpath(p,ROOT),os.path.getsize(p))
