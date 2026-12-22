"""Synthesize the mono pressure, fracture and mechanical cues for mounted weapons.
Run with Python, NumPy, SciPy and SoundFile. No audio source files are used.
"""
from pathlib import Path
import math
import numpy as np
from scipy.signal import butter, sosfilt
import soundfile as sf

RATE=44100
OUT=Path(__file__).resolve().parents[1]/'src/main/resources/assets/blacklight/sounds/vehicles'
OUT.mkdir(parents=True,exist_ok=True)

class Sound:
    def __init__(self,length,seed):
        self.x=np.zeros(round(length*RATE))
        self.rng=np.random.default_rng(seed)
    def layer(self,at,duration,level,start,end=None,attack=.002,fall=5,wobble=0):
        pos=round(RATE*at)
        n=min(len(self.x)-pos,round(duration*RATE))
        if n<=0:return
        t=np.arange(n)/RATE
        u=t/duration
        curve=(1-np.exp(-t/attack))*np.exp(-fall*u)*np.minimum(1,(1-u)*8)
        if isinstance(start,tuple):
            signal=sosfilt(butter(2,start,btype='bandpass',fs=RATE,output='sos'),self.rng.standard_normal(n))
            signal/=np.std(signal)+1e-8
        else:
            f=start if end is None else end+(start-end)*np.exp(-u*6)
            f=f*(1+wobble*np.sin(t*31))
            signal=np.sin(np.cumsum(2*math.pi/RATE*f))
        self.x[pos:pos+n]+=curve*level*signal
    def clang(self,at,tone,amp,length=.31):
        self.layer(at,.055,amp*.21,(650,6100),attack=.00045)
        for i,m in enumerate([1,1.83,2.68,4.18,5.91]):
            self.layer(at,length/(1+i*.2),amp/(1+i*.5),tone*m,tone*m*.965,attack=.0007,wobble=.004)
    def blast(self,t,bass,amp,span,air=1.0):
        self.layer(t,.072,.65*amp,(1500,8400),attack=.00045)
        self.layer(t,.19,.54*amp,(265,1600),attack=.0012)
        self.layer(t,.45*span,1.35*amp,bass*3.1,bass,attack=.003,fall=3.9)
        self.layer(t+.012,.74*span,.91*amp,(bass*.8,bass*2.55),attack=.006)
        self.layer(t+.038,1.04*span,.39*amp,(100,480),attack=.012,fall=4)
        self.layer(t+.069,1.28*span,.125*amp*air,(190,2400),attack=.032)
        for i,lag in enumerate([.077,.138,.247,.435]):
            self.layer(t+lag,.57*span,amp*.15/(1+i*.7),(100,900),attack=.006)
    def shatter(self,t,size,count,amp):
        for i in range(count):
            d=t+self.rng.uniform(0,.84)**1.55
            self.clang(d,self.rng.uniform(120,710)/size,amp*self.rng.uniform(.4,1.2)*math.exp(-1.7*(d-t)),.11+size*.25)
    def file(self,name):
        x=sosfilt(butter(2,31,btype='highpass',output='sos',fs=RATE),self.x)
        x=np.tanh(x*1.15)
        x=x*.858/max(.5,np.max(np.abs(x)))
        x[-1200:]*=np.linspace(1,0,1200)
        # Leave room for reconstructed peaks introduced by the Vorbis encoder.
        path=OUT/(name+'.ogg')
        for _ in range(5):
            sf.write(path,x,RATE,format='OGG',subtype='VORBIS')
            peak=np.max(np.abs(sf.read(path)[0]))
            if peak<=.94:return
            x*=.89/peak
        raise ValueError('Decoded audio clipped: '+name)

for i in [1,2]:
    s=Sound(1.72,7730+i)
    s.clang(0,146+i*8,.36,.23)
    s.blast(.008,66-i*4,1.03,1.05)
    s.layer(.019,.235,.35,(65,1750),attack=.003)
    s.layer(.119,.33,.22,258,78,wobble=.04)
    s.clang(.212,213,.21,.3)
    s.clang(.337,124,.26,.3)
    s.layer(.35,.44,.14,(380,2600),attack=.025)
    s.clang(.532,192,.12,.3)
    s.file('main_report_'+str(i))

s=Sound(2.32,719)
s.blast(0,47,1.11,1.56)
s.blast(.073,70,.63,.87)
s.layer(.009,.58,.65,(90,220),attack=.012)
s.clang(.094,113,.48,.95)
s.clang(.228,172,.31,.82)
s.shatter(.132,1.18,18,.15)
s.file('wreck_tank')
s=Sound(1.9,795)
s.blast(0,71,.87,1.19)
for i in range(3):
    s.clang(.045+.085*i,256-i*38,.48-i*.05,.54)
    s.layer(.06+i*.085,.15,.22,(360,5100))
s.blast(.349,88,.53,.69)
s.shatter(.28,.79,12,.17)
s.file('wreck_apc')
s=Sound(1.73,717)
s.blast(.004,86,.82,.91,1.4)
s.layer(.04,1.32,.32,(180,1250),attack=.068)
s.clang(.075,235,.36,.48)
s.layer(.11,.71,.24,990,160,wobble=.083)
s.shatter(.17,.55,18,.112)
s.file('wreck_truck')
s=Sound(2.47,137)
s.blast(.024,55,.97,1.59)
for i in range(4):
    s.layer(.015+.085*i,.167,.38/(1+i*.4),(95,1900),attack=.009)
    s.clang(.029+.085*i,143+i*40,.38/(1+i*.23),.5)
s.layer(0,1.62,.248,1550,125,attack=.015,fall=4,wobble=.081)
s.blast(.29,63,.69,.94)
s.shatter(.30,.84,21,.159)
s.file('wreck_helicopter')
s=Sound(1.06,51)
s.blast(0,144,.61,.42)
s.layer(0,.79,.22,2410,194,wobble=.113)
for t in (0,.05,.088,.158,.263):
    s.layer(t,.028,.42,(1100,7600),attack=.00034)
s.shatter(.048,.47,7,.104)
s.file('wreck_uav')
s=Sound(1.27,800)
s.layer(0,.65,1.0,177,44)
s.layer(0,1.05,.45,(48,280))
for i in range(41):
    s.layer(.021+i*.018,.069,.089,s.rng.uniform(180,440),s.rng.uniform(600,1150),attack=.005)
s.file('wreck_water')
s=Sound(.52,843)
s.layer(.0,.15,.29,(118,950),attack=.035,fall=1.75)
s.clang(.092,167,.41,.286)
s.layer(.105,.2,.56,201,78)
s.clang(.164,279,.18,.19)
s.file('breech_ready')

# Impact and secondary detonation have different weight and distance.
s=Sound(1.33,729)
s.blast(.0,71,.84,1.02)
s.layer(.054,.37,.36,(220,2400),attack=.012)
s.layer(.039,.51,.41,166,46,wobble=.031)
s.shatter(.027,.78,15,.139)
s.file('he_burst')
s=Sound(.94,768)
s.layer(.0,.111,.79,(1200,7400),attack=.00042)
s.layer(.002,.25,.98,270,92)
s.clang(.008,198,.77,.43)
s.clang(.025,405,.41,.42)
s.layer(.041,.26,.23,2570,730,attack=.003,wobble=.038)
s.shatter(.066,.74,10,.17)
s.file('ap_hit')
s=Sound(.46,769)
s.layer(.0,.078,.71,(720,6700),attack=.00038)
s.layer(.014,.186,.74,305,106)
s.layer(.03,.32,.34,(90,510))
s.clang(.011,302,.33,.26)
s.file('auto_hit')
