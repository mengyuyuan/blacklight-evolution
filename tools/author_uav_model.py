"""Project-designed drone chassis, struts, sensor and procedural pixel atlas."""
from pathlib import Path
import json,math
from PIL import Image,ImageDraw
ROOT=Path(__file__).resolve().parents[1]
ASSETS=ROOT/'src/main/resources/assets/blacklight'
colors={'shell':(55,68,79),'edge':(88,104,115),'dark':(23,31,39),'steel':(121,138,146),
        'rubber':(17,22,27),'grille':(50,64,72),'panel':(68,82,94),'green':(47,240,151),
        'yellow':(255,202,55),'red':(255,53,33),'sensor':(24,56,69),'alloy':(156,163,157),
        'chevron':(221,159,57),'iris':(70,171,199),'inset':(34,46,54),'shaft':(88,97,103)}
texture=Image.new('RGBA',(256,256),(0,0,0,0))
glow=Image.new('RGBA',(256,256),(0,0,0,0))
tiles={}
for i,(name,rgb) in enumerate(colors.items()):
 x=(i%8)*32;y=(i//8)*32;tiles[name]=(x,y)
 for dx in range(32):
  for dy in range(32):
   delta=0
   if name in ('sensor','iris'):
    delta=-16 if dy<8 else 15 if dy>24 else 0
    if 14<=dx+dy<=18:delta+=26
   elif name in ('green','red','yellow'):
    delta=23 if min(dx,dy,31-dx,31-dy)>6 else -27
   elif name=='grille':
    delta=-32 if dy%6 in (2,3,4) else 3
   elif name in ('steel','shaft','alloy'):
    delta=15 if 5<=dx<=10 else -18 if dx>22 else 0
   elif name=='panel':
    delta=10 if dy<=3 else -12 if dy>=26 else 0
    if min(dx,31-dx) in (4,5,6) and min(dy,31-dy) in (4,5,6):delta=-27
   else:delta=6 if dy<=3 else -8 if dy>=28 else 0
   color=tuple(max(0,min(255,v+delta)) for v in rgb)+(255,)
   texture.putpixel((x+dx,y+dy),color)
   if name in ('red','yellow','green','iris'):glow.putpixel((x+dx,y+dy),color)
bones=[];by={}
def bone(name,parent='root',pivot=(0,0,0)):
 b={'name':name,'pivot':list(pivot),'cubes':[]}
 if parent:b['parent']=parent
 bones.append(b);by[name]=b;return b
def box(owner,center,size,material,rotation=None):
 x,y=tiles[material];cube={'origin':[round(c-s*.5,6) for c,s in zip(center,size)],'size':list(size),'uv':{face:{'uv':[x+1,y+1],'uv_size':[30,30]} for face in ['north','south','east','west','up','down']}}
 # Input angles describe the measured positive-Y authoring space. Gecko bakes
 # JSON into mirrored-X vertices with Euler(-X,-Y,+Z), then applies Rz*Ry*Rx.
 # Encoding (-X,+Y,-Z) makes that runtime transform equal the intended mirrored
 # authoring transform. Raw mathematical X/Z previously inverted the struts.
 if rotation:cube.update(pivot=list(center),rotation=[-rotation[0],rotation[1],-rotation[2]])
 by[owner]['cubes'].append(cube)
def beam(owner,a,b,width,material):
 d=[b[i]-a[i] for i in range(3)];length=math.sqrt(sum(v*v for v in d))
 box(owner,[(a[i]+b[i])*.5 for i in range(3)],[width,length,width],material,[math.degrees(math.asin(d[2]/length)),0,-math.degrees(math.atan2(d[0],d[1]))])
bone('root',None);bone('torso');bone('head','torso',(0,24.4,0))
# The source outer shell is 1.8919 wide. Three narrow bands form the rounded annular shroud.
for radius,y,height,depth,material in [(14.45,3.7,1.1,1.35,'edge'),(14.05,5.85,3.4,2.1,'shell'),(13.25,8.05,1.1,2.8,'edge'),(10.85,7,3,1.0,'dark')]:
 for i in range(32):
  a=i*math.tau/32;box('torso',[math.sin(a)*radius,y,math.cos(a)*radius],[radius*math.tau/32+.06,height,depth],material,[0,math.degrees(a),0])
# Recessed vents, access seams, fasteners and the internal duct/drive supports.
for i in range(12):
 a=i*math.tau/12;box('torso',[math.sin(a)*15.10,5.75,math.cos(a)*15.10],[1.75,1.25,.18],'grille',[0,math.degrees(a),0])
 box('torso',[math.sin(a)*14.2,8.64,math.cos(a)*14.2],[.24,.18,.24],'steel')
for a in [0,math.tau/3,math.tau*2/3]:
 beam('torso',[0,7.8,0],[math.sin(a)*10.5,7.8,math.cos(a)*10.5],.65,'steel')
box('torso',[0,8.35,0],[2.1,1.9,2.1],'dark')
# Integral motor, three spokes and a protected camera pod, all in model pixels.
rotor_y=9.25
bone('rotor_0','torso',(0,rotor_y,0))
# Four pitched, cropped paddles. The outer ends clear the three fixed
# support arms even at full pitch. The stator and spindle stay stationary.
box('torso',[0,7.86,0],[3.24,1.44,3.24],'shaft',[0,45,0])
box('rotor_0',[0,rotor_y,0],[2.93,1.05,2.93],'dark',[0,45,0])
box('rotor_0',[0,rotor_y+.55,0],[1.68,.63,1.68],'alloy')
for j in range(4):
 a=math.tau*j/4
 for r,w,d,offset,m in [(3.03,3.68,1.28,0,'shaft'),(6.05,4.71,1.82,.23,'dark'),(8.36,.54,1.73,.23,'chevron')]:
  box('rotor_0',[math.cos(a)*r+math.sin(a)*offset,rotor_y,-math.sin(a)*r+math.cos(a)*offset],
      [w,.33,d],m,[11,90*j,0])
for i in range(6):
 a=i*math.tau/6
 for r,h,w,d,t,m in [(12.51,8.68,3.83,2.5,.62,'panel'),(12.52,9.07,2.49,1.63,.34,'grille'),
                     (14.87,5.55,1.38,1.04,4.86,'inset'),(15.47,5.58,.72,.24,1.72,'chevron')]:
  box('torso',[math.sin(a)*r,h,math.cos(a)*r],[w,t,d],m,[0,math.degrees(a),0])
for i in range(3):
 angle=i*math.tau/3
 start=[math.sin(angle)*10.15,8.15,math.cos(angle)*10.15]
 end=[math.sin(angle)*1.3,23.75,math.cos(angle)*1.3]
 beam('torso',start,end,.65,'steel')
 for lo,hi in [(0,.12),(.89,1)]:
  beam('torso',[x+(y-x)*lo for x,y in zip(start,end)],[x+(y-x)*hi for x,y in zip(start,end)],.98,'panel')
# Stationary fork and two bearings carry the pan/tilt optical assembly.
box('torso',[0,22.78,0],[4.63,.92,3.61],'shaft')
box('torso',[0,23.19,0],[3.7,.65,3.04],'dark',[0,45,0])
box('head',[0,24.4,-.25],[6.8,2.87,4.12],'panel')
box('head',[0,25.774,-.42],[6.26,.67,4.56],'edge')
box('head',[0,24.39,-2.52],[5.72,2.69,1.31],'rubber')
box('head',[0,24.53,-3.16],[5.14,2.09,.45],'sensor')
box('head',[0,25.802,-2.68],[5.98,.36,1.96],'dark',[8,0,0])
for side in (-1,1):
 box('head',[side*3.41,24.4,-.05],[.65,2.66,3.1],'edge')
 box('head',[side*3.84,24.4,-.25],[.43,1.84,1.84],'shaft',[45,0,0])
 box('head',[side*4.03,24.4,-.25],[.41,1,1],'chevron')
 box('head',[side*2.47,24.39,-3.33],[.32,2.14,.52],'steel')
box('head',[-.93,24.42,-3.41],[2.06,2.06,.77],'inset',[0,0,45])
box('head',[-.93,24.42,-3.86],[1.61,1.59,.35],'sensor')
box('head',[-.93,24.42,-4.09],[.98,.97,.22],'iris',[0,0,45])
box('head',[1.23,24.79,-3.43],[1.44,.47,.29],'iris')
box('head',[1.23,24.04,-3.46],[1.56,.38,.28],'edge')
box('head',[0,24.6,2.07],[4.9,1.85,1.16],'grille')
# Curved underside guard/skid frames, approximated with connected short segments.
for a in [0,math.tau/3,2*math.tau/3]:
 for side in [-1,1]:
  points=[]
  for r,y in [(13.5,3.8),(14.1,2.1),(13.4,.45),(11.7,.12),(10.3,1.4),(9.2,3.8)]:
   points.append([math.sin(a)*r+math.cos(a)*side*1.0,y,math.cos(a)*r-math.sin(a)*side*1.0])
  for p,q in zip(points,points[1:]):beam('torso',p,q,.33,'steel')
# FIG Effect offsets are source XYZ (-.155,.428,-.964), converted to Bedrock's mirrored X.
lamp=[.155*16,.428*16,-.964*16]
box('torso',[lamp[0],lamp[1],lamp[2]+.30],[2.4,2.3,.55],'panel')
# Open bezel: a full rubber cuboid here used to occlude the source-located glass.
for side in [-1,1]:
 box('torso',[lamp[0]+side*.6,lamp[1],lamp[2]+.04],[.2,1.4,.32],'rubber')
 box('torso',[lamp[0],lamp[1]+side*.6,lamp[2]+.04],[1.0,.2,.32],'rubber')
for state in ['green','yellow','red']:
 bone('lamp_'+state,'torso',lamp);box('lamp_'+state,lamp,[.92,.92,.22],state)
geometry={'format_version':'1.12.0','minecraft:geometry':[{'description':{'identifier':'geometry.blacklight.recon_uav','texture_width':256,'texture_height':256,'visible_bounds_width':4,'visible_bounds_height':4,'visible_bounds_offset':[0,.9,0]},'bones':bones}]}
files={ASSETS/'geo/recon_uav_mc.geo.json':json.dumps(geometry,indent=2)+'\n',ASSETS/'animations/recon_uav.animation.json':json.dumps({'format_version':'1.8.0','animations':{'idle':{'loop':True,'animation_length':1,'bones':{}}}},indent=2)+'\n'}
for path,content in files.items():path.write_text(content,encoding='utf8')
texture.save(ASSETS/'textures/entity/recon_uav_mc.png');glow.save(ASSETS/'textures/entity/recon_uav_mc_glowmask.png')
# Native positive-Y cosmetic wreck, authored from exactly the same cubes.
wreck_tex=Image.new('RGBA',(512,128),(0,0,0,0));wreck_parts=[]
for i,(name,rgb) in enumerate(colors.items()):
 ImageDraw.Draw(wreck_tex).rectangle(((i%8)*64,(i//8)*64,(i%8)*64+63,(i//8)*64+63),fill=rgb+(255,))
for b in bones:
 if b['name'].startswith('lamp_'):continue
 parent='rotor' if b['name']=='rotor_0' else 'sensor' if b['name']=='head' else 'body'
 pivot=[0,rotor_y,0] if parent=='rotor' else [0,24.4,0] if parent=='sensor' else [0,0,0]
 for c in b['cubes']:
  o=c['origin'];sz=c['size'];p=c.get('pivot',[(o[i]+sz[i]*.5) for i in range(3)])
  uv=c['uv']['north']['uv'];idx=int(uv[1]//32)*8+int(uv[0]//32)
  wreck_parts.append({'parent':parent,'box':[-o[0]-sz[0]+p[0],o[1]-p[1],o[2]-p[2],*sz],
   'pivot':[-p[0],p[1]-pivot[1],p[2]],'rotation':[-c.get('rotation',[0,0,0])[0],-c.get('rotation',[0,0,0])[1],c.get('rotation',[0,0,0])[2]],'uv':[(idx%8)*64+1,(idx//8)*64+1]})
wreck={'bones':{'body':[0,0,0],'rotor':[0,rotor_y,0],'sensor':[0,24.4,0]},'parts':wreck_parts}
(ASSETS/'military/recon-uav-wreck.json').write_text(json.dumps(wreck,indent=2)+'\n',encoding='utf8')
wreck_tex.save(ASSETS/'textures/entity/recon_uav_wreck.png')
print('Built live drone and wreck:',len(wreck_parts),'body pieces')
