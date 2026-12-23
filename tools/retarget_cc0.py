"""Build Blacklight's additive joint tracks from the CC0 standard GLBs, Python 3.10+.

Run from the project root: python tools/retarget_cc0.py UAL1_Standard.glb UAL2_Standard.glb
Only rotation deltas are retained. No mesh, skin, translation or input game clips are exported.
"""
from pathlib import Path
import bisect,hashlib,json,math,struct,sys
from math import sqrt
HASHES=['69591853d817488edaa8fd9bf8fc1d821eaeaf789f8627b3cd23b41c4ed67997',
        '8cee20ab1bc55130092447e810e26df22dd2803eccc54f52137a7d54d7ab88a8']
CLIPS=[(1,'ClimbUp_1m'),(1,'Slide_Start'),(0,'Jump_Land'),(0,'Hit_Chest'),(1,'Shield_OneShot'),(1,'Hit_Knockback')]
BONES={'Torso':('pelvis','spine_01'),'Chest':('spine_02','spine_03'),'Head':('neck_01','Head')}
for side in ('l','r'):
    for src,dst in (('upperarm','Arm'),('lowerarm','Hand'),('thigh','Thigh'),('calf','Leg')):
        BONES[dst+'_'+side.upper()]=(src+'_'+side,)
UNIT=(0.,0.,0.,1.)
def mul(a,b):
    x,y,z,w=a;i,j,k,l=b
    return (w*i+x*l+y*k-z*j,w*j-x*k+y*l+z*i,w*k+x*j-y*i+z*l,w*l-x*i-y*j-z*k)
def inv(q):
    x,y,z,w=q
    return -x,-y,-z,w
def normalized(q):
    n=sqrt(sum(x*x for x in q))
    return tuple(x/n for x in q)
def logvec(q):
    x,y,z,w=normalized(q)
    n=sqrt(x*x+y*y+z*z)
    if n<1e-8:return (0,0,0)
    scale=2*math.atan2(n,abs(w))/n * (1 if w>=0 else -1)
    return x*scale,y*scale,z*scale
def bind_rotation(m):
    # Recover a unit quaternion from the row-major bind basis, including half turns.
    x0,x1,x2,_,y0,y1,y2,_,z0,z1,z2,*_=m
    return normalized(max([(1+x0-y1-z2,x1+y0,z0+x2,z1-y2),
                           (x1+y0,1-x0+y1-z2,y2+z1,x2-z0),
                           (z0+x2,y2+z1,1-x0-y1+z2,y0-x1),
                           (z1-y2,x2-z0,y0-x1,1+x0+y1+z2)],key=lambda q:sum(x*x for x in q)))
def target_rig(path):
    bind={}
    def walk(node,parent):
        world=mul(parent,bind_rotation(node['transform']))
        bind[node['name']]=world
        for child in node.get('children',[]):walk(child,world)
    walk(json.loads(path.read_text('utf8'))['hierarchy'][0],(-sqrt(.5),0,0,sqrt(.5)))
    return bind
class Library:
    def __init__(self,path,digest):
        data=path.read_bytes()
        if hashlib.sha256(data).hexdigest()!=digest:raise ValueError(f'Unexpected source digest for {path}')
        n,kind=struct.unpack_from('<II',data,12)
        assert kind==0x4e4f534a and data[:4]==b'glTF'
        self.g=json.loads(data[20:20+n])
        self.blob=memoryview(data)[28+n:]
        self.nodes=self.g['nodes']
        self.ids={n['name']:i for i,n in enumerate(self.nodes)}
        self.parent={child:i for i,n in enumerate(self.nodes)for child in n.get('children',[])}
    def read(self,index):
        a=self.g['accessors'][index]
        b=self.g['bufferViews'][a['bufferView']]
        assert a['componentType']==5126 and b.get('buffer',0)==0
        fmt=struct.Struct('<'+{'SCALAR':'f','VEC3':'3f','VEC4':'4f'}[a['type']])
        start=b.get('byteOffset',0)+a.get('byteOffset',0)
        return [fmt.unpack_from(self.blob,start+i*b.get('byteStride',fmt.size))for i in range(a['count'])]
    def sample(self,name,target):
        clip=next(a for a in self.g['animations'] if a['name']==name)
        curves={}
        for c in clip['channels']:
            if c['target']['path']!='rotation':continue
            s=clip['samplers'][c['sampler']]
            assert s.get('interpolation','LINEAR')=='LINEAR'
            curves[c['target']['node']]=([v[0]for v in self.read(s['input'])],self.read(s['output']))
        def rot(i,t):
            if i not in curves:return self.nodes[i].get('rotation',UNIT)
            times,qs=curves[i]
            j=bisect.bisect_right(times,t)
            if j==0 or j>=len(qs):return qs[0 if j==0 else -1]
            a,b=qs[j-1:j+1]
            f=(t-times[j-1])/(times[j]-times[j-1])
            sign=-1 if sum(x*y for x,y in zip(a,b))<0 else 1
            return normalized([x*(1-f)+y*sign*f for x,y in zip(a,b)])
        def world(i):
            return mul(world(self.parent[i]) if i in self.parent else UNIT,rot(i,0))
        def channel(bone,t):
            q=UNIT
            for part in BONES[bone]:q=mul(q,rot(self.ids[part],t))
            return q
        # GLB faces +Z with anatomical left at +X. Blacklight faces -Z with left at -X.
        axes={b:mul(inv(target[b]),mul((0,1,0,0),world(self.ids[parts[-1]]))) for b,parts in BONES.items()}
        duration=max(t[-1] for t,_ in curves.values())
        count=max(2,round(duration*30)+1)
        values=[]
        for i in range(count):
            frame=[]
            for bone in BONES:
                basis=axes[bone]
                delta=mul(inv(channel(bone,0)),channel(bone,duration*i/(count-1)))
                vector=logvec(mul(mul(basis,delta),inv(basis)))
                frame.extend(round(x*10000)for x in vector)
            values.append(frame)
        assert not any(values[0]) and any(any(frame)for frame in values)
        print(name,count,'frames, peak rad',round(max(abs(x)for row in values for x in row)/10000,3))
        return values
def build(sources,project):
    resources=project/'src/main/resources/assets/blacklight/animation'
    tar=target_rig(resources/'player_bind.json')
    libs=[Library(path,digest)for path,digest in zip(sources,HASHES)]
    data=bytearray(b'BLA1'+bytes([len(CLIPS),len(BONES)]))
    for src,clip in CLIPS:
        frames=libs[src].sample(clip,tar)
        data.append(len(frames))
        for row in frames:data.extend(struct.pack('>'+str(len(row))+'h',*row))
    return bytes(data)
if __name__=='__main__':
    if len(sys.argv)!=3:sys.exit(__doc__)
    dest=Path('src/main/resources/assets/blacklight/animation/ual_additive.bin')
    dest.write_bytes(build(list(map(Path,sys.argv[1:])),Path('.')))
