"""Original Blacklight sky sound design. Run with numpy, scipy and soundfile.
No game recordings, copyrighted samples or calls to external synthesizers.
"""
from pathlib import Path
import numpy as np
from scipy.signal import butter, sosfilt
import soundfile as sf

SR = 44100
ROOT = Path(__file__).resolve().parents[1]/'src/main/resources/assets/blacklight/sounds/sky'
ROOT.mkdir(parents=True, exist_ok=True)
rng = np.random.default_rng(0x1118)


class Stem:
    def __init__(self, name, duration):
        self.name = name
        self.mix = np.zeros((round(duration*SR), 2))

    def layer(self, at, duration, level, pitch, attack=.006, decay=3.1, pan=0, drift=0, trem=0):
        k = round(at*SR)
        t = np.arange(min(round(duration*SR),len(self.mix)-k))/SR
        u = t/duration
        if isinstance(pitch, list):
            y = sosfilt(butter(3,pitch,'bandpass',fs=SR,output='sos'),rng.standard_normal(len(t)))
            y /= 2.7*np.std(y)+1e-8
        else:
            start,end = pitch if isinstance(pitch,tuple) else (pitch,pitch)
            hz = end+(start-end)*(1-u)**4
            y = np.sin(2*np.pi*np.cumsum(hz*(1+.013*np.sin(t*17)*trem))/SR)
        env = (1-np.exp(-t/attack))**2*np.exp(-decay*u)*np.minimum(1, np.maximum(0,(1-u)*6))**2
        env *= (1-trem*.35+trem*.35*np.cos(t*2*np.pi*(9.2+3*np.sin(u*3))))
        angle = np.clip(pan+drift*u,-1,1)*np.pi/4+np.pi/4
        self.mix[k:k+len(t)] += (y*env*level)[:,None]*np.array([np.cos(angle),np.sin(angle)]).T

    def signal(self, t, freq, pan, mix=1):
        self.layer(t,.14,.17*mix,freq,.004,6,pan)
        self.layer(t,.075,.09*mix,freq*2,.003,5,pan)
        self.layer(t,.025,.16*mix,[1700,5500],.001,4,pan)
        self.layer(t+.12,.46,.05*mix,freq,.008,4,-pan*.6)

    def heart(self,t,amt=1):
        self.layer(t,1.47,amt*.76,(113,39),.006,5.9)
        self.layer(t+.012,1.4,amt*.30,(184,78),.01,6.1)
        self.layer(t,.72,amt*.37,[68,214],.004,6)
        self.layer(t+.185,.68,amt*.33,(83,42),.021,5.6)

    def wind(self,t,d,amt,attack=.2):
        for i in [-1,1]:
            self.layer(t,d,amt,[140,680],attack,1.49,i*.89,-i*.45)
            self.layer(t,d,amt*.42,[1000,3780],attack*1.3,1.4,-i*.71,i*.47)
            self.layer(t,d,.66*amt,(217+i*1.6,139+i*.8),attack*1.8,1.76,i*.52)

    def fibre(self,t,d,pan,amount):
        self.layer(t,d,.65*amount,[160,440],.043,2,pan,-pan*.39,.87)
        self.layer(t,d,.40*amount,(273,97),.067,2.9,pan,0,.76)
        for u in np.cumsum(np.linspace(.018,.090,16)):
            if u>d*.84:break
            self.layer(t+u,.069,.24*amount,[540,2400],.0014,6,pan*(1-u))
            self.layer(t+u,.095,.21*amount,(rng.uniform(360,420),128),.0014,5,pan)

    def write(self,peak=.69,mono=False):
        # Short, decorrelated reflections keep each shot in one acoustic space.
        x = self.mix.copy()
        for t,gain in ((.043,.105),(.081,.071),(.162,.062),(.257,.049),(.386,.021)):
            n = round(t*SR)
            x[n:] += self.mix[:-n,::-1]*gain
        if mono: x=x.mean(axis=1)
        x = sosfilt(butter(2,34,'highpass',fs=SR,output='sos'), x, axis=0)
        x = np.tanh(x/max(1e-7,np.max(np.abs(x)))*1.6)*peak
        x[-2300:] *= np.linspace(1,0,2300).reshape([-1]+[1]*(x.ndim-1))
        sf.write(ROOT/(self.name+'.ogg'), x, SR, subtype='VORBIS')


s=Stem('telemetry',1.59)
s.wind(0,1.48,.127,.06)
s.layer(.04,1.50,.11,(56,48),.22,.8)
s.signal(.095,1232,-.57)
s.signal(.216,1644,-.45,.68)
s.write(.52)

s=Stem('approach',1.39)
s.wind(0,1.34,.41,.30)
s.layer(.06,1.28,.49,(86,129),.56,.47,-.95,1.31)
s.layer(.1,1.24,.4,[410,1770],.65,.33,-.94,1.12,.25)
s.layer(.17,1.12,.24,(401,281),.56,.31,-.74,.80,.37)
s.write(.47)

s=Stem('contact',2.28)
s.heart(0,1.2)
s.layer(.001,.51,.48,[1100,4890],.0025,6)
s.layer(.09,2.1,.22,(118,57),.18,1.6)
s.fibre(.26,.91,-.49,.46)
s.fibre(.56,1.38,.64,.45)
s.wind(.43,1.78,.29,.29)
s.write()

s=Stem('umbra',2.93)
s.layer(.09,2.7,.24,(101,61),.27,1,-.66,1.21,.26)
s.wind(.06,2.68,.29,.29)
s.fibre(.56,.95,-.71,.25)
s.fibre(1.33,1.22,.47,.29)
s.layer(.44,2.42,.078,(444,399),.38,1,.53)
s.layer(.75,2.01,.072,(437,394),.47,1,-.53)
s.write(.39)

s=Stem('orbit',3.70)
s.signal(.05,1644,.42,.74)
s.signal(.17,1232,.15,.47)
s.wind(0,3.58,.36,.23)
s.layer(.18,3.51,.29,(73,91),.51,1.7,.18,0,.15)
s.fibre(.54,.97,-.2,.27)
s.wind(1.75,1.78,.79,.52)
s.layer(1.93,1.53,.47,[215,1155],.6,.57,-.63,1.16)
s.write(.56)

s=Stem('return',1.92)
s.wind(0,1.85,.52,.046)
s.layer(.01,1.44,.19,(190,91),.12,2.16)
s.layer(.08,1.25,.19,[1500,3100],.39,3,-.38,.72)
s.signal(.79,822,.12,.27)
s.write(.37)

s=Stem('stage_1',1.66)
s.heart(.038)
s.write(.70)

s=Stem('stage_2',2.84)
s.wind(.01,1.21,.59,.27)
s.layer(.29,.89,.33,(172,312),.39,.28,.91,-1.26)
s.wind(1.71,1.13,.29,.22)
s.write(.45)

s=Stem('stage_3',3.17)
s.wind(.14,2.65,.24,.48)
for i in range(7):
    s.layer(.18+i*.27,.99,.40,[330,1460+i*180],.14,2,-.97+i*.26,.25,.35)
s.layer(.33,2.79,.27,(134,61),.55,1.46,-1,1.98)
s.write(.44)

s=Stem('stage_4',3.18)
s.fibre(.16,1.29,0,.72)
s.fibre(.75,1.91,0,.71)
s.layer(.39,2.54,.46,(145,74),.12,1.52,0,0,.72)
s.layer(.96,1.63,.29,[121,221],.15,1.6)
s.write(.59,True)

s=Stem('stage_5',3.84)
s.wind(.03,2.12,.45,.55)
s.layer(.05,2.4,.53,(94,61),.47,1.23,-1,2)
s.layer(.09,2.49,.42,(96,60),.34,1.35,1,-2)
s.heart(1.29,1.28)
for i in [-1,1]:
    s.layer(1.45,2.32,.38,[74,331],.085,2,i*.88,-i*.59,.34)
    s.layer(1.31,2.35,.34,(84+i,38),.044,1.97,i*.7)
s.wind(1.53,2.27,.34,.27)
s.write(.78)
