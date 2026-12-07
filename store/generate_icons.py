import os, numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont, ImageChops

ROOT='.'
SRC='store/logo-x-source.jpg'  # logo source (noir sur blanc)
CY=(0,212,245); VI=(123,92,255); PK=(255,77,109)

# ---- 1. clean mask from the uploaded logo (black -> opaque) ----
g=np.array(Image.open(SRC).convert('L')).astype(np.float32)
alpha=np.clip((255-g)*1.0,0,255); alpha=np.clip((alpha-12)*255/(255-12),0,255).astype(np.uint8)
ys,xs=np.where(alpha>20)
M=Image.fromarray(alpha).crop((xs.min(),ys.min(),xs.max()+1,ys.max()+1))   # L mask, tight bbox
ASPECT=M.height/M.width
print('mask',M.size,'aspect',round(ASPECT,3))

def gradient(w,h):
    y,x=np.mgrid[0:h,0:w].astype(np.float32); t=(x/w+y/h)/2
    c=np.zeros((h,w,3),np.float32)
    for i in range(3):
        c[...,i]=np.where(t<.55, CY[i]+(VI[i]-CY[i])*(t/.55), VI[i]+(PK[i]-VI[i])*((t-.55)/.45))
    return Image.fromarray(np.clip(c,0,255).astype(np.uint8),'RGB')

def place(canvas_px,width_px,mode='color',glow=True,color=None,opacity=1.0,dy=0):
    """RGBA canvas with the X centred. mode color|white|solid"""
    w=int(width_px); h=int(round(w*ASPECT))
    m=M.resize((w,h),Image.LANCZOS)
    if opacity<1: m=m.point(lambda v:int(v*opacity))
    if mode=='color': fill=gradient(w,h)
    else: fill=Image.new('RGB',(w,h),color or (255,255,255))
    layer=Image.new('RGBA',(canvas_px,canvas_px) if isinstance(canvas_px,int) else canvas_px,(0,0,0,0))
    cw,ch=layer.size; ox=(cw-w)//2; oy=(ch-h)//2+dy
    if glow:
        gl=Image.new('L',layer.size,0); gl.paste(m,(ox,oy))
        gl=gl.filter(ImageFilter.GaussianBlur(w*0.035)).point(lambda v:int(v*0.9))
        glc=Image.new('RGBA',layer.size,CY+(0,)); glc.putalpha(gl.point(lambda v:int(v*0.55)))
        layer=Image.alpha_composite(layer,glc)
    x=fill.convert('RGBA'); x.putalpha(m)
    tmp=Image.new('RGBA',layer.size,(0,0,0,0)); tmp.paste(x,(ox,oy))
    return Image.alpha_composite(layer,tmp)

U=10; S=108*U
def fg(mode='color'):
    if mode=='color': return place(S,56*U,'color',glow=True)
    return place(S,56*U,'solid',glow=False,color=(255,255,255))

def background():
    y,x=np.mgrid[0:S,0:S].astype(np.float32)/S; t=(x+y)/2
    c0=np.array([7,12,22],np.float32); c1=np.array([15,40,72],np.float32); c2=np.array([10,70,92],np.float32)
    k=np.clip(t*2,0,1)[...,None]
    base=np.where(t[...,None]<.5,c0+(c1-c0)*k,c1+(c2-c1)*np.clip(t*2-1,0,1)[...,None])
    gl=np.exp(-(((x-.5)**2+(y-.5)**2)/0.10))[...,None]*np.array([0,120,170],np.float32)*0.45
    pk=np.exp(-(((x-1.0)**2+(y-0.0)**2)/0.06))[...,None]*np.array([255,77,109],np.float32)*0.25
    rgb=np.clip(base+gl+pk,0,255).astype(np.uint8)
    return Image.fromarray(np.dstack([rgb,np.full((S,S),255,np.uint8)]),'RGBA')

BG=background(); FG=fg('color'); MONO=fg('mono'); FULL=Image.alpha_composite(BG,FG)
sz=lambda im,px: im.resize((px,px),Image.LANCZOS)
dens={'mdpi':1,'hdpi':1.5,'xhdpi':2,'xxhdpi':3,'xxxhdpi':4}
def mask_shape(px,kind):
    m=Image.new('L',(px*4,px*4),0); d=ImageDraw.Draw(m)
    if kind=='round': d.ellipse([0,0,px*4-1,px*4-1],fill=255)
    else: d.rounded_rectangle([0,0,px*4-1,px*4-1],radius=int(px*4*0.22),fill=255)
    return m.resize((px,px),Image.LANCZOS)
def legacy(px,kind):
    crop=84*U; o=(S-crop)//2
    c=FULL.crop((o,o,o+crop,o+crop)).resize((px,px),Image.LANCZOS); c.putalpha(mask_shape(px,kind)); return c
def save(im,p):
    os.makedirs(os.path.dirname(p),exist_ok=True); im.save(p,optimize=True)

for mod in ('app','wearos'):
    for n,f in dens.items():
        b=f'{ROOT}/{mod}/src/main/res/mipmap-{n}'
        save(sz(FG,int(108*f)),f'{b}/ic_launcher_foreground.png')
        save(legacy(int(48*f),'square'),f'{b}/ic_launcher.png')
        save(legacy(int(48*f),'round'),f'{b}/ic_launcher_round.png')
        save(sz(BG,int(108*f)),f'{b}/ic_launcher_bg.png')
        save(sz(MONO,int(108*f)),f'{b}/ic_launcher_monochrome.png')
    save(sz(FULL,512),f'{ROOT}/{mod}/src/main/ic_launcher-playstore.png')
save(sz(FULL,512),f'{ROOT}/app/src/main/ic_launcher-web.png')

# status-bar icon: white X filling a 24dp box (width 22dp)
for n,f in dens.items():
    px=int(24*f); big=place(px*8,int(22*f*8),'solid',glow=False,color=(255,255,255))
    save(big.resize((px,px),Image.LANCZOS),f'{ROOT}/app/src/main/res/drawable-{n}/ic_stat_wheel.png')

res=f'{ROOT}/app/src/main/res'
# splash logo (100dp @xxhdpi)
save(place(300,270,'color',glow=True),f'{res}/drawable-xxhdpi/splash.png')
# background watermark (nodpi) – white-cyan X at low opacity
save(place((760,590),700,'solid',glow=False,color=(190,235,255),opacity=0.10),f'{res}/drawable-nodpi/x_watermark.png')
# brand logo for About / privacy screens
save(place((440,340),400,'color',glow=True),f'{res}/drawable-nodpi/x_logo.png')
# wear watermark
save(place((400,320),360,'solid',glow=False,color=(190,235,255),opacity=0.12),f'{ROOT}/wearos/src/main/res/drawable-nodpi/x_watermark_wear.png')

# Play Store feature graphic 1024x500
fgw=Image.new('RGBA',(1024,500)); 
yy,xx=np.mgrid[0:500,0:1024].astype(np.float32); t=(xx/1024*0.8+yy/500*0.2)
c0=np.array([7,12,22],np.float32); c1=np.array([15,40,72],np.float32); c2=np.array([10,70,92],np.float32)
kk=np.clip(t*2,0,1)[...,None]; base=np.where(t[...,None]<.5,c0+(c1-c0)*kk,c1+(c2-c1)*np.clip(t*2-1,0,1)[...,None])
glow=np.exp(-(((xx-300)**2/180000)+((yy-250)**2/60000)))[...,None]*np.array([0,150,200],np.float32)*0.5
fgw=Image.fromarray(np.dstack([np.clip(base+glow,0,255).astype(np.uint8),np.full((500,1024),255,np.uint8)]),'RGBA')
lx=place((520,500),420,'color',glow=True); fgw.alpha_composite(lx,(40,0))
d=ImageDraw.Draw(fgw)
fp=None
for c in ['/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf','/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf']:
    if os.path.exists(c): fp=c;break
if fp:
    d.text((520,185),'XTREMWHEEL',font=ImageFont.truetype(fp,76),fill=(255,255,255,255))
    d.text((524,275),'E U C',font=ImageFont.truetype(fp,64),fill=CY+(255,))
    d.text((524,365),'Télémétrie pour monoroues électriques',font=ImageFont.truetype(fp,26),fill=(200,220,235,255))
os.makedirs('/home/claude/icongen/store',exist_ok=True)
fgw.convert('RGB').save('/home/claude/icongen/store/feature-graphic-1024x500.png')

# preview sheet
prev=Image.new('RGBA',(1160,600),(30,34,44,255))
prev.paste(sz(FULL,512),(20,20))
prev.paste(legacy(256,'round'),(560,20)); prev.paste(legacy(256,'square'),(840,20))
bw=Image.new('RGBA',(256,256),(0,0,0,255)); prev.paste(sz(MONO,256),(560,300),sz(MONO,256)); 
prev.paste(Image.open(f'{res}/drawable-xxhdpi/splash.png').resize((256,256)).convert('RGBA'),(840,300),Image.open(f'{res}/drawable-xxhdpi/splash.png').resize((256,256)).convert('RGBA'))
prev.convert('RGB').save('/home/claude/icongen/preview2.png')
print('ok')
