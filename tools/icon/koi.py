"""Draws Koi's app icon: python3 tools/icon/koi.py (needs numpy and Pillow). The fish and its shadow are the front
layer of the adaptive icon, the water is the back one. Launchers show the middle 72 of 108 dp: -1..1 here."""
import numpy as np, os
from PIL import Image
OUT=os.path.join(os.path.dirname(os.path.abspath(__file__)),'../../app/src/main/res/'); SIZE=432; N=SIZE*2
g=((np.arange(N)+.5)/N*2-1)*1.5; X,Y=np.meshgrid(g,g); px=3/N
def ss(a,b,x): t=np.clip((x-a)/(b-a),0,1); return t*t*(3-2*t)
def cov(d): return np.clip(.5-d/px/1.5,0,1)
def hexc(h): return np.array([int(h[i:i+2],16)/255 for i in (0,2,4)])**2.2
def mix(a,b,t): return a+(b-a)*(t[...,None] if np.ndim(t)==2 else t)
def grad(stops,t):
    t=np.clip(t,0,1); out=np.zeros(t.shape+(3,)); ks=[s[0] for s in stops]; cs=np.array([hexc(s[1]) for s in stops])
    for c in range(3): out[...,c]=np.interp(t,ks,cs[:,c])
    return out
def blur(a,s):
    k=int(s*N/3*3)|1; x=np.arange(-k,k+1); w=np.exp(-x*x/2/(s*N/3)**2); w/=w.sum()
    p=np.pad(a,k,mode='edge'); L=p.shape[1]+2*k+1
    n=int(2**np.ceil(np.log2(L))); W=np.fft.rfft(w,n)
    f=lambda m: np.fft.irfft(np.fft.rfft(m,n,axis=1)*W,n,axis=1)[:,2*k:2*k+N]
    return f(f(p).T).T if False else f(np.pad(f(p)[k:-k].T,((0,0),(k,k)),mode='edge')).T
def koi(back):
    t=np.linspace(0,1,260); A0=np.radians(-62); A1=np.radians(172); a=A0+(A1-A0)*t
    rad=.50+.035*np.sin(t*6.0); sx=rad*np.cos(a)-.07; sy=rad*np.sin(a)-.02
    w=np.interp(t,[0,.03,.10,.24,.40,.60,.78,.90,1],[.045,.105,.165,.205,.196,.140,.077,.045,.036])
    from numpy import gradient as G
    tx,ty=G(sx),G(sy); m=np.hypot(tx,ty); tx/=m; ty/=m
    best=np.full(X.shape,9.); T=np.zeros_like(X); side=np.zeros_like(X); W=np.zeros_like(X)
    for i in range(len(t)):
        dx=X-sx[i]; dy=Y-sy[i]; d=np.hypot(dx,dy)-w[i]*.0; k=d-w[i]; b=k<best
        best=np.where(b,k,best); T=np.where(b,t[i],T); W=np.where(b,w[i],W); side=np.where(b,(tx[i]*dy-ty[i]*dx)/w[i],side)
    bg=grad([(0,'1F6F6B'),(.5,'0F4A50'),(1,'07272F')],np.hypot(X+.35,Y+.55)/1.9)
    def ca(x,y):
        o=np.zeros_like(x)
        for k,(fx,fy,ph) in enumerate([(5.1,2.2,0),(-3.0,5.6,1.7),(2.0,-6.3,4.1),(6.4,4.0,2.6)]): x2=x+.10*np.sin(fy*y+ph); y2=y+.10*np.sin(fx*x-ph); o+=np.sin(fx*x2+fy*y2+ph)
        return np.exp(-np.abs(o)*3.2)
    bg+= (ca(X,Y)*.16)[...,None]*np.array([.45,1,.85])*ss(1.5,.2,np.hypot(X+.3,Y+.5))[...,None]
    water=bg
    for R0,am in ((.90,.16),):
        r=np.hypot(X,Y+.02)-R0; water=water+(np.exp(-(r/.012)**2)*am*(.45+.55*np.clip(-(X*.6+Y*.8),-1,1)))[...,None]*np.array([.7,1,.95])
    def fan(ox,oy,ang,L,spr,n,ph=0,fork=0):
        L=L*1.08
        dx=X-ox; dy=Y-oy; r=np.hypot(dx,dy); th=(np.arctan2(dy,dx)-ang+np.pi)%(2*np.pi)-np.pi
        th2=th-.35*ph*r/L; e=L*(1-.16*(th2/spr)**2-fork*np.exp(-(th2/spr/.35)**2)+.018*np.cos(th2*n*2))
        s=cov(r-e)*ss(spr,spr*.90,np.abs(th2)); ray=.62+.38*np.abs(np.cos(th2*n)); return s, ray*(1-.35*r/L)
    def at(tt,sd):
        i=int(tt*259); return sx[i]-ty[i]*w[i]*sd, sy[i]+tx[i]*w[i]*sd, np.arctan2(ty[i],tx[i])
    fins=[]
    x0,y0,h=at(.99,0); fins.append(fan(x0,y0,h,.36,.62,16,.9,.34))
    x0,y0,h=at(.24,.8); fins.append(fan(x0,y0,h+1.02,.27,.52,13,-.6))
    x0,y0,h=at(.24,-.8); fins.append(fan(x0,y0,h-1.02,.29,.52,13,.6))
    x0,y0,h=at(.58,.75); fins.append(fan(x0,y0,h+.72,.15,.42,9,-.4))
    x0,y0,h=at(.58,-.75); fins.append(fan(x0,y0,h-.72,.15,.42,9,.4))
    body=cov(best); allm=np.maximum.reduce([body]+[f[0]*.7 for f in fins])
    k=int(.075*N/3); s=np.roll(np.roll(blur(allm,.045),k*2,0),k,1); c=mix(water if back is None else np.full_like(water,back),hexc('021419'),s*.62)
    for f,ray in fins: c=mix(c,mix(hexc('F58A3C'),hexc('FFF3E4'),ss(.35,.95,ray)),f*(.50+.40*ray))
    sd=np.clip(side,-1,1); hgt=np.sqrt(np.maximum(1-sd*sd,0))
    white=hexc('FFF8EE'); org=hexc('F2571A')
    P=lambda t0,s0,rt,rs: ((T-t0)/rt)**2+((side-s0)/rs)**2+.16*np.sin(T*40+side*3)+.10*np.sin(side*6-T*23)
    patch=np.minimum.reduce([P(.085,0,.062,.72),P(.33,.25,.115,.95),P(.62,-.2,.10,1.1),P(.88,0,.055,1.3)])
    o=ss(1.08,.94,patch); col=mix(np.broadcast_to(white,X.shape+(3,)),org,o)
    sc=np.abs(np.sin(T*95+np.pi*(np.floor(side*4.5)%2)*.5))*np.abs(np.cos(side*4.5*np.pi)); col=col*(1-.10*sc*ss(.2,.28,T)*ss(1,.7,np.abs(sd)))[...,None]
    i=np.clip((T*259).astype(int),0,259); nx=-ty[i]*sd; ny=tx[i]*sd
    li=np.clip(nx*-.45+ny*-.65+hgt*.72,0,1); col=col*(.40+.78*li)[...,None]
    sp=np.clip(nx*-.36+ny*-.50+hgt*.80,0,1)**38; col+=sp[...,None]*.55
    dor=cov(np.abs(side)*W-.018*ss(.26,.36,T)*ss(.70,.52,T))*ss(.26,.30,T)*ss(.72,.66,T); col=mix(col,hexc('FFE3C8'),dor*.75)
    for q in (.80,-.80):
        ex,ey,_=at(.075,q*.92); e=np.hypot(X-ex,Y-ey); col=mix(col,hexc('0B1418'),cov(e-.021)); col=mix(col,np.ones(3),cov(np.hypot(X-ex+.007,Y-ey+.008)-.006))
    c=mix(c,col,body)
    return c, water, np.maximum(body*(1-.55*o), np.maximum.reduce([f[0] for f in fins])*.7*(1-body))

def srgb(c): return np.clip(c,0,1)**(1/2.2)
def save(a,name):
    a=np.concatenate([a[...,:3]*a[...,3:],a[...,3:]],-1).reshape(SIZE,2,SIZE,2,4).mean((1,3))
    a[...,:3]/=np.maximum(a[...,3:],1e-6)
    path=OUT+name+'.webp'; os.makedirs(os.path.dirname(path),exist_ok=True)
    Image.fromarray((np.clip(a,0,1)*255+.5).astype('uint8')).save(path,quality=92,method=6,exact=False)
black,water,mono=koi(0.); white,_,_=koi(1.)
# What shows through differs between black and white; the rest is the fish.
b,w=srgb(black),srgb(white); alpha=np.clip(1-(w-b).mean(-1,keepdims=True),0,1)
save(np.concatenate([np.clip(b/np.maximum(alpha,1e-4),0,1),alpha],-1),'mipmap-xxxhdpi/ic_launcher_foreground')
save(np.concatenate([srgb(water),np.ones_like(alpha)],-1),'mipmap-xxxhdpi/ic_launcher_background')
save(np.concatenate([np.ones_like(water),mono[...,None]],-1),'mipmap-xxxhdpi/ic_launcher_monochrome')
