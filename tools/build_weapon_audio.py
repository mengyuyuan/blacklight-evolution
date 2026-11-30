"""Build Blacklight cues from the approved recorded sample libraries.

Requires Python + numpy + FFmpeg. Sources and their attribution are retained
in art/weapon-audio; no procedural oscillator/noise layer is added.
"""
from pathlib import Path
import argparse, functools, hashlib, io, json, subprocess, zipfile
import numpy as np

parser = argparse.ArgumentParser()
parser.add_argument('--repo', type=Path, default=Path(__file__).resolve().parents[1])
parser.add_argument('--output', type=Path, default=Path('build/sample-audio'))
parser.add_argument('--backspines-only', action='store_true', help='Build the shoulder organ variations only')
parser.add_argument('--skip-backspines', action='store_true', help='Skip regenerating shoulder organ variations')
parser.add_argument('--ffmpeg', default='ffmpeg', help='Path to ffmpeg binary')
args = parser.parse_args()
sources = args.repo/'art/weapon-audio'
out = args.output; out.mkdir(parents=True, exist_ok=True)
assets = args.repo/'src/main/resources/assets/blacklight'
SR = 44100

@functools.lru_cache(None)
def recording(kind, name):
    archive = {'sword':'swords-0.zip','clash':'swords-1.zip','body':'combat-0.zip','air':'swishes-0.zip'}[kind]
    with zipfile.ZipFile(sources/archive) as z:
        matches = [p for p in z.namelist() if p.endswith('/'+name) or p==name]
        matches = [p for p in matches if '__MACOSX' not in p]
        assert len(matches)==1, (archive,name,matches)
        data=z.read(matches[0])
    raw=subprocess.check_output([args.ffmpeg,'-v','error','-i','pipe:0','-ac','1','-ar',str(SR),'-f','f32le','pipe:1'],input=data)
    x=np.frombuffer(raw,dtype='<f4').copy(); assert len(x) and np.isfinite(x).all()
    active=np.flatnonzero(np.abs(x)>.002)
    if len(active): x=x[max(0,active[0]-132):min(len(x),active[-1]+2205)]
    x-=x.mean()
    x*=min(3,.5/max(.0001,float(np.max(np.abs(x)))))
    return x

def sample(kind, index=1, speed=1):
    name = {'sword':f'sword.{index}.ogg','clash':f'sword_clash.{index}.ogg','air':f'swish-{index}.wav'}.get(kind)
    if kind=='body':name='Socapex - '+index+'.wav'
    a=recording(kind,name)
    return np.interp(np.arange(0,len(a),speed),np.arange(len(a)),a).astype('float32')

def mix(layers, level=.56, limit=1.5):
    n=min(int(limit*SR),max(int(delay*SR)+len(a) for a,gain,delay in layers))
    x=np.zeros(n,dtype='float32')
    for a,gain,delay in layers:
        start=int(delay*SR);count=min(len(a),n-start)
        if count>0:x[start:start+count]+=a[:count]*gain
    fade=min(110,len(x)//2);x[:fade]*=np.linspace(0,1,fade);tail=min(1323,len(x)//2);x[-tail:]*=np.linspace(1,0,tail)
    peak=float(np.max(np.abs(x)));x*=min(1.3,level/max(.0001,peak))
    return x

def weapon(form,cue,v):
    speed=[.94,1,1.06][v]
    air=sample('air',[4,8,12][v],speed)
    cut=sample('sword',[1,4,7][v],speed*(.82 if form=='blade' else 1.06))
    flesh_names=['new_hits_3','new_hits_4','Swordsmall_1'] if form=='blade' else (['new_hits_3','new_hits_4','new_hits_9'] if form in ('claws','whipfist') else ['new_hits_5','new_hits_6','new_hits_7'])
    flesh=sample('body',flesh_names[v],speed)
    thud=sample('body',['big punch','new_hits_1','new_hits_6'][v],speed*(.72 if form=='hammerfists' else .86 if form=='muscle_mass' else 1))
    wet=sample('body','slow squish',speed*(.9 if form=='hammerfists' else 1.12))
    metal=sample('clash',v+1,speed*.85)
    if cue=='morph':
        if form=='blade':return mix([(wet,.75,0),(cut,.24,.09),(metal,.14,.22)],.48,1.25)
        if form=='claws':return mix([(wet,.72,0),(sample('body','small knock',speed*1.15),.35,.06),(sample('air',[4,8,12][v],speed*1.18),.45,.09)],.48,1.15)
        if form=='hammerfists':return mix([(wet,.78,0),(thud,.44,.08),(sample('body','new_hits_7',speed*.72),.30,.18)],.48,1.20)
        if form=='whipfist':return mix([(wet,.65,0),(sample('air',[4,8,12][v],speed*1.25),.55,.07),(sample('body','small knock',speed*1.35),.28,.14)],.48,1.10)
        if form=='muscle_mass':return mix([(wet,.72,0),(thud,.46,.06),(sample('body','new_hits_5',speed*.82),.32,.16)],.48,1.15)
        return mix([(wet[::-1],.68,0),(sample('air',[8,9,10][v],speed*1.05),.35,.06)],.45,0.95)
    if cue=='swing':
        if form=='blade':return mix([(cut,.8,0),(air,.35,0)],.43,.8)
        if form=='claws':return mix([(sample('air',[4,12,8][v],speed*1.22),.78,0),(sample('body','small knock',speed*1.45),.18,.018),(sample('air',[12,4,10][v],speed*1.32),.42,.055)],.42,.55)
        if form=='whipfist':return mix([(sample('air',[4,8,12][v],speed*1.18),.92,0),(sample('body','small knock',speed*1.55),.30,.042)],.46,.60)
        return mix([(sample('air',8+v,speed*(.68 if form=='hammerfists' else .82 if form=='muscle_mass' else 1)),.9,0)],.40,.8)
    if cue=='hit':
        if form=='blade':return mix([(flesh,.9,0),(cut,.32,.015)],.55,.85)
        if form=='claws':return mix([(flesh,.92,0),(sample('air',[4,12,8][v],speed*1.28),.45,0),(sample('body','small knock',speed*1.35),.24,.018)],.55,.75)
        if form=='whipfist':return mix([(flesh,.75,0),(air,.45,0)],.55,.8)
        return mix([(thud,1,0),(flesh,.16,.015)],.56,.9)
    if cue=='heavy':
        if form=='blade':return mix([(thud,.9,0),(flesh,.6,.025),(cut,.22,0)],.65,1.2)
        if form=='claws':return mix([(thud,.88,0),(flesh,.65,.02),(sample('air',[4,12,8][v],speed*1.15),.42,0)],.65,1.05)
        if form=='whipfist':return mix([(thud,.82,0),(flesh,.62,.02),(sample('air',[4,8,12][v],speed*1.2),.50,0)],.65,1.05)
        return mix([(thud,1.0,0),(flesh,.34,.022),(sample('body','new_hits_7',speed*(.72 if form=='hammerfists' else .85)),.28,.045)],.65,1.15)
    if form=='blade':return mix([(thud,1,0),(cut,.22,.01),(metal,.18,.045),(flesh,.20,.10)],.67,1.30)
    return mix([(thud,1.0,0),(sample('body','new_hits_7',speed*(.70 if form=='hammerfists' else .86 if form=='muscle_mass' else .95)),.48,.035),(flesh,.22,.08)],.67,1.20)

def defense(form,cue,v):
    speed=[.94,1,1.06][v]*(.8 if form=='armor' else 1)
    metal=sample('clash',v+4,speed)
    wet=sample('body','slow squish',speed)
    thud=sample('body','big punch',speed*.85)
    snap=sample('body','small knock',speed*1.15)
    if cue=='deploy':return mix([(wet,.55,0),(thud,.45,.04),(snap,.38,.15),(metal,.18,.26)],.53,1.45)
    if cue=='retract':return mix([(wet[::-1],.55,0),(snap[::-1],.32,.05),(thud,.25,.11)],.43,1.05)
    if cue=='deflect':return mix([(metal,.80,0),(snap,.25,.01)],.48,.65)
    if cue=='hit':return mix([(metal,.5,0),(thud,.35,0)],.49,.7)
    if cue=='heavy':return mix([(thud,.8,0),(metal,.55,0),(wet,.15,.05)],.61,1.0)
    return mix([(metal,.6,0),(wet,.65,.02),(snap,.45,.09),(thud,.4,.16)],.61,1.1)

events=json.loads((assets/'sounds.json').read_text(encoding='utf8')) if (assets/'sounds.json').exists() else {}
def build_backspines():
    # Short, dry joints lead the swish. On a heavy launch the lower body layer arrives as the valve opens.
    folder = assets / 'sounds/weapon/backspines'
    folder.mkdir(parents=True, exist_ok=True)
    for cue in ('draw', 'swing', 'heavy'):
        names = [f'blacklight:weapon/backspines/{cue}']
        for i in range(2):
            rate = (.94, 1.06)[i]
            flex = sample('body', 'slow squish', 1.6 * rate)
            joint = sample('body', ('new_hits_3', 'new_hits_4')[i], 1.45 * rate)
            air = sample('air', (4, 12)[i], 1.2 * rate)
            if cue == 'draw':
                sound = mix([(flex, .55, 0), (joint, .24, .056)], .42, .23)
            elif cue == 'swing':
                sound = mix([(joint, .68, 0), (air, .64, .013)], .46, .29)
            else:
                thump = sample('body', ('big punch', 'new_hits_6')[i], .85 * rate)
                sound = mix([(joint, .71, 0), (thump, .68, .016), (air, .53, .026)], .59, .43)
            name = f'{cue}_{i + 2}'
            target = folder / (name + '.ogg')
            subprocess.run([args.ffmpeg, '-v', 'error', '-y', '-f', 'f32le', '-ar', str(SR), '-ac', '1',
                            '-i', 'pipe:0', '-c:a', 'libvorbis', '-q:a', '5', str(target)],
                           input=sound.astype('<f4').tobytes(), check=True)
            names.append(f'blacklight:weapon/backspines/{name}')
        events[f'weapon.backspines.{cue}']['sounds'] = names
    (assets / 'sounds.json').write_text(json.dumps(events, indent=2) + '\n', encoding='utf8')

if not args.skip_backspines:
    build_backspines()
if args.backspines_only:
    raise SystemExit(0)

report=[]; previews={}
for group,forms,cues,fn in [
    ('weapon',['none','claws','blade','hammerfists','whipfist','muscle_mass'],['swing','hit','heavy','ground','morph'],weapon),
    ('defense',['armor','shield'],['deploy','retract','hit','heavy','deflect','break'],defense)]:
    folder=assets/'sounds'/('weapons' if group=='weapon' else 'defense');folder.mkdir(parents=True,exist_ok=True)
    for form in forms:
        preview=[]
        for cue in cues:
            if form=='armor' and cue=='break':continue
            names=[]
            for v in range(3):
                a=fn(form,cue,v);name=f'{form}_{cue}_{v+1}';target=folder/(name+'.ogg')
                subprocess.run([args.ffmpeg,'-v','error','-y','-f','f32le','-ar',str(SR),'-ac','1','-i','pipe:0','-c:a','libvorbis','-q:a','5',str(target)],input=a.astype('<f4').tobytes(),check=True)
                decoded=np.frombuffer(subprocess.check_output([args.ffmpeg,'-v','error','-i',str(target),'-f','f32le','-ac','1','pipe:1']),dtype='<f4')
                peak=float(np.max(np.abs(decoded)));assert np.isfinite(decoded).all() and peak<.95
                report.append({'event':f'{group}.{form}.{cue}','file':str(target.relative_to(assets)),'seconds':len(a)/SR,'peak':peak,'sha256':hashlib.sha256(target.read_bytes()).hexdigest()})
                names.append({'name':f'blacklight:{folder.name}/{name}','volume':1,'pitch':1,'attenuation_distance':20 if cue=='swing' else 24})
                if v==0:preview.extend([a,np.zeros(int(SR*.35))])
            events[f'{group}.{form}.{cue}']={'subtitle':f'subtitle.blacklight.{group}.{form}.{cue}','sounds':names}
        data=np.concatenate(preview).astype('<f4')
        subprocess.run([args.ffmpeg,'-v','error','-y','-f','f32le','-ar',str(SR),'-ac','1','-i','pipe:0','-c:a','libmp3lame','-q:a','2',str(out/(form+'.mp3'))],input=data.tobytes(),check=True)
(assets/'sounds.json').write_text(json.dumps(events,indent=2)+'\n',encoding='utf8')
(out/'validation.json').write_text(json.dumps(report,indent=2),encoding='utf8')
print(f'Validated {len(report)} recorded-sample cues; peak {max(r["peak"] for r in report):.3f}')
