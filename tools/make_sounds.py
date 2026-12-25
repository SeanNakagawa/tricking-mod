import numpy as np,subprocess,os,wave
R=44100; rng=np.random.default_rng(7); D=os.path.dirname(os.path.abspath(__file__))
T=lambda s:np.arange(int(R*s))/R
def filt(x,lo,hi):
    f=np.fft.rfftfreq(len(x),1/R); X=np.fft.rfft(x); g=1/np.sqrt(1+(f/hi)**6)
    if lo: g=g/np.sqrt(1+(lo/np.maximum(f,1))**6)
    return np.fft.irfft(X*g,len(x))
noise=lambda s,lo,hi:(lambda n:n/np.abs(n).max())(filt(rng.standard_normal(int(R*s)),lo,hi))
env=lambda s,d,a=.002:np.minimum(T(s)/a,1)*np.exp(-T(s)/d)
def drop(s,f0,f1,k,d): t=T(s); return np.sin(2*np.pi*(f1*t+(f0-f1)*k*(1-np.exp(-t/k))))*env(s,d,.001)
def bell(f,s,d,part=((1,1),(2.76,.35),(5.4,.12))): return sum(a*np.sin(2*np.pi*f*r*T(s))*env(s,d/r**.6) for r,a in part)
def brass(f,s,d): return filt(sum(np.sin(2*np.pi*f*k*(1+v)*T(s))/k for k in range(1,9) for v in(-.002,.002)),0,2600)*env(s,d,.03)*.5
def mix(s,*p):
    o=np.zeros(int(R*s))
    for at,g,x in p: i=int(at*R); n=min(len(x),len(o)-i); o[i:i+n]+=g*x[:n]
    return o
def room(x,d,w): n=len(x)+int(R*d*3); h=noise(d*3,200,6000)*np.exp(-T(d*3)/d); h/=np.sqrt((h**2).sum()); y=np.fft.irfft(np.fft.rfft(x,n+len(h))*np.fft.rfft(h,n+len(h)))[:n]; y[:len(x)]+=0; o=np.zeros(n); o[:len(x)]=x; return o+w*y
def save(n,x,peak,drive=0):
    if drive: x=np.tanh(x/np.abs(x).max()*drive)
    x=x/np.abs(x).max()*peak*.85; k=np.where(np.abs(x)>.0015)[0][-1]+1; x=x[:k].copy(); f=min(len(x),R//50); x[-f:]*=np.linspace(1,0,f)
    w=wave.open(f"{D}/{n}.wav","wb"); w.setparams((1,2,R,0,"NONE","")); w.writeframes((x*32767).astype("<i2").tobytes()); w.close()
    for e,c in(("ogg",["-c:a","libvorbis","-q:a","5"]),("mp3",["-c:a","libmp3lame","-b:a","96k"])): subprocess.run(["ffmpeg","-v","error","-y","-i",f"{D}/{n}.wav",*c,f"{D}/{n}.{e}"],check=True)
    print(f"{n:10} {len(x)/R:.2f}s peak {np.abs(x).max():.2f} rms {np.sqrt((x**2).mean()):.3f}")
C=523.25; N=lambda n,b=C:b*2**(n/12)
t=T(.3); save("open",noise(.3,500,5000)*np.sin(np.pi*t/.3)**2*(t/.3),.16)
save("trick",mix(.35,(0,1,bell(C,.35,.07,((1,1),(3.9,.3)))),(0,.35,noise(.02,1500,7000)*env(.02,.004))),.34)
save("elite",room(mix(.9,(0,1.1,drop(.3,210,65,.03,.09)),(0,.4,noise(.05,1200,6000)*env(.05,.01)),(0,.55,bell(C,.8,.25)),(.035,.5,bell(N(7),.8,.3)),(.07,.5,bell(N(12),.8,.35)),(.07,.1,noise(.6,6000,14000)*env(.6,.15,.02))),.18,.35),.6)
save("crash",mix(.7,(0,1,drop(.4,130,45,.05,.12)),(0,.6,noise(.25,80,900)*env(.25,.05)),(.13,.45,drop(.35,95,40,.05,.09)),(.13,.25,noise(.2,80,600)*env(.2,.04)),(.02,.3,bell(N(-13),.4,.12,((1,1),(1.06,.8))))),.5)
p=[(.7*(1-(1-i/14)**1.0),.4+.5*i/14,bell(N([0,2,4,7,9][i%5]+12*(i//5)),.12,.03,((1,1),(3.9,.25)))) for i in range(14)]
q=T(.7); save("count",mix(.72,*p,(0,.35,noise(.7,900,7000)*(q/.7)**2.5)),.36)
save("whack_pad",room(mix(.6,(0,1,drop(.5,240,58,.025,.11)),(0,1.1,noise(.12,900,5200)*env(.12,.018,.0005)),(.006,.5,noise(.2,250,1200)*env(.2,.04))),.09,.3),.92,2.2)
save("whack_drum",room(mix(1.1,(0,1.2,drop(1.1,150,62,.04,.3)),(0,.5,drop(.6,260,98,.03,.13)),(0,.45,noise(.12,200,2600)*env(.12,.022,.0005))),.22,.3),.92,1.8)
save("whack_slam",room(mix(1.2,(0,1.2,drop(1.1,170,42,.06,.28)),(0,.9,noise(.8,150,5000)*env(.8,.09,.0005)),(.05,.4,noise(.7,100,1500)*env(.7,.16)),(0,.22,sum(np.sin(2*np.pi*f*T(1))*env(1,.18) for f in(311,467,733,1040)))),.3,.35),.92,2.6)
save("rank_x",mix(.9,(.12,1,brass(N(-17),.3,.16)),(.38,1,brass(N(-18),.5,.2))),.3)
save("rank_mid",mix(.7,(.1,1,bell(N(-12),.6,.18)),(.1,.4,bell(N(-5),.6,.16))),.3)
save("rank_epic",room(mix(1.1,(.1,.7,bell(N(-12),.9,.3)),(.1,.8,bell(C,.9,.35)),(.22,1,bell(N(7),.8,.4))),.25,.4),.38)
ch=lambda b,s,d:sum(brass(N(k+b),s,d) for k in(-24,-12,-5,0,4))
save("rank_legendary",room(mix(1.7,(.06,.9,brass(N(-12),.16,.08)),(.2,.6,ch(0,1.5,.55)),(.2,.6,bell(N(12),1.2,.5))),.35,.45),.46)
save("rank_mythic",room(mix(2.2,(.06,.7,brass(N(-5),.14,.08)),(.2,.6,ch(0,1.9,.7)),*[(.2+i*.08,.55,bell(N(k+12),1,.45)) for i,k in enumerate((0,4,7,12,16))],(.3,.08,noise(1.4,6000,14000)*env(1.4,.4,.1))),.45,.5),.5)
gong=sum(a*np.sin(2*np.pi*98*r*T(3.2)+i)*env(3.2,d,.01) for i,(r,a,d) in enumerate(((1,1,1.2),(1.48,.7,.9),(2.03,.6,.8),(2.71,.4,.6),(3.42,.3,.45),(4.6,.2,.3))))
save("rank_shosei",room(mix(3.3,(0,.8,gong),(.2,.35,ch(-7,.3,.18)),(.42,.35,ch(-5,.3,.18)),(.66,.6,ch(0,2.4,1)),*[(.66+i*.07,.5,bell(N(k+12),1.3,.55)) for i,k in enumerate((0,4,7,12,16,19,24))],(.7,.1,noise(2,6000,15000)*env(2,.6,.15))),.6,.5),.56)
