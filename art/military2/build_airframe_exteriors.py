"""Original low-poly exterior studies. Metres in game space; plan-view portraits use the very same faces."""
import json, math, re
from pathlib import Path
from PIL import Image, ImageDraw

ROOT=Path(__file__).resolve().parents[2]
ASSETS=ROOT/'src/main/resources/assets/blacklight'
palette=['#808d92','#58666b','#a5afae','#29363a','#354e59','#7595a0','#373d3e','#b6bcb8','#c4af76']
profiles=Image.new('RGBA',(200,4*100))
meshes={}
for idx,(model,L,W,H) in enumerate(re.findall(r'(F35A|A10|F35C|F18E)\("[^"]+",([\d.]+),([\d.]+),([\d.]+)\)',(ROOT/'src/main/java/com/codex/blacklight/military/aircraft/Airframe.java').read_text())):
    L,W,H=map(float,(L,W,H));attack=model=='A10';hornet=model=='F18E';faces=[]
    def shell(rings,mat,cap=None):
        # Faces point out, independently of which side of the fuselage is mirrored.
        ctr=[sum(p[k] for r in rings for p in r)/sum(map(len,rings)) for k in range(3)]
        def face(ps,color):
            a,b,c=ps[:3];v=[b[j]-a[j] for j in range(3)];u=[c[j]-a[j] for j in range(3)]
            normal=[v[(j+1)%3]*u[(j+2)%3]-v[(j+2)%3]*u[(j+1)%3] for j in range(3)]
            if sum((a[j]-ctr[j])*normal[j] for j in range(3))<0:ps=ps[::-1]
            faces.append([color]+[round(q,4) for p in ps for q in p]);
        for a,b in zip(rings,rings[1:]):
            for j in range(len(a)):face([a[j-1],a[j],b[j],b[j-1]],mat)
        for r in [rings[0],rings[-1]]:
            # MC quads allow a repeated fourth vertex for triangle fans.
            for j in range(1,len(r)-1):face([r[0],r[j],r[j+1],r[j+1]],cap if cap is not None else mat)
    def tube(stations,x,mat,cap=None,n=10):
        shell([[(x+rx*math.cos(i*2*math.pi/n),y+ry*math.sin(i*2*math.pi/n),z) for i in range(n)] for z,y,rx,ry in stations],mat,cap)
    def slab(outline,y,t,mat):shell([[(x,y+dy,z) for x,z in outline] for dy in (0,t)],mat)
    def box(x,y,z,w,h,d,mat):slab([(x,z),(x+w,z),(x+w,z+d),(x,z+d)],y,h,mat)
    # Longitudinal sections: nose at +Z, the undercarriage touches Y=0.
    broad=.94 if attack else 1.52 if hornet else 1.63
    tube([(L*z,H*y,broad*b,H*r) for z,y,b,r in [(-.49,.405,.48,.09),(-.36,.44,.83,.14),(-.13,.46,1,.177),(.08,.46,.96,.18),(.245,.47,.68,.16),(.36,.46,.43,.11),(.45,.43,.22,.065),(.50,.41,.014,.009)]],0,0)
    for side in [-1,1]:
        profile=([(.055,.07),(.47,.052),(.5,.025),(.495,-.065),(.15,-.125),(.055,-.135)] if attack else
                 [(.055,.24),(.15,.13),(.49,-.088),(.50,-.132),(.475,-.205),(.15,-.17),(.06,-.22)] if not hornet else
                 [(.05,.31),(.145,.115),(.49,-.090),(.5,-.155),(.43,-.18),(.17,-.165),(.06,-.225)])
        slab([(side*x*W,z*L) for x,z in profile],H*.415,H*.035,0)
        # Flush upper-skin control panels and wing-root walk marks, all inside the existing planform.
        panel=[(.18,-.086),(.45,-.062),(.45,-.044),(.18,-.060)] if attack else [(.19,-.154),(.43,-.18),(.43,-.154),(.21,-.12)] if not hornet else [(.20,-.147),(.42,-.163),(.42,-.144),(.22,-.122)]
        slab([(side*x*W,z*L) for x,z in panel],H*.4505,.012,1)
        for j in range(3):box(side*W*.14-.09,H*.451,-L*.042+j*.24,.18,.013,.13,7)
        box(side*W*.46-.065,H*.449,-L*(.055 if attack else .14),.13,.035,.18,8)
        slab([(side*x*W,z*L) for x,z in ([(.035,-.305),(.2,-.32),(.23,-.397),(.07,-.42)] if attack else [(.045,-.24),(.135,-.30),(.235,-.42),(.212,-.485),(.055,-.435)])],H*.45,H*.032,1)
        inner=W*(.17 if attack else .075);outer=inner+(0 if attack else W*.050);a=side*inner;b=side*outer
        shell([[(x-.055,y,z1*L),(x+.055,y,z1*L),(x+.055,y,z2*L),(x-.055,y,z2*L)] for x,y,z1,z2 in [(a,H*.46,-.485,-.255),(b,H*.96,-.50,-.389),(b,H,-.48,-.404)]],1)
        if attack or hornet:
            ex=side*(1.38 if attack else .61);ey=H*(.61 if attack else .39);rad=.70 if attack else .55
            tube([(L*z,ey,rad*r,rad*r) for z,r in ([(-.40,.71),(-.37,.98),(-.19,1),(-.14,.94)] if attack else [(-.5,.79),(-.46,1),(-.28,1.03),(-.13,.92)])],ex,1,3)
        if not attack:
            slab([(side*x,z*L) for x,z in [(.55,-.23),(1.53,-.13),(1.62,.12),(1.16,.185),(.84,.10)]],H*.34,H*.14,1)
        # Wheel tire seen from the side, not a cuboid glued to the wing.
        wx=side*(1.32 if not attack else 1.88);wz=-.065*L;rad=.34
        box(wx-.065,.30,wz-.06,.13,H*.32,.12,7);box(wx-.125,.52,wz-.115,.25,.15,.23,1)
        shell([[(wx+off,rad+rad*math.sin(i*math.pi/6),wz+rad*math.cos(i*math.pi/6)) for i in range(12)] for off in (-.11,.11)],6)
    if not attack and not hornet:tube([(-L*.5,H*.405,.52,.46),(-L*.447,H*.405,.73,.60),(-L*.39,H*.415,.74,.61)],0,1,3)
    box(-.06,.21,L*.274,.12,H*.30,.13,7);rad=.245
    shell([[(off,rad+rad*math.sin(i*math.pi/6),L*.274+rad*math.cos(i*math.pi/6)) for i in range(12)] for off in (-.09,.09)],6)
    # A raised rim, single-piece glazed hood and rear bow at the real passenger's game station.
    stations=[(.105,.62,.33,.045),(.16,.64,.58,.102),(.214,.65,.62,.162),(.255,.65,.61,.16),(.304,.62,.46,.115),(.35,.57,.14,.035)]
    tube([(L*z,H*(y-.04),r+.07,H*(h+.015)) for z,y,r,h in stations],0,1)
    tube([(L*z,H*y,r,H*h) for z,y,r,h in stations],0,4)
    tube([(L*z,H*.65,.625,H*.165) for z in (.204,.211)],0,2)
    meshes[model]=faces
    tile=Image.new('RGBA',(200,100));d=ImageDraw.Draw(tile);sc=5
    for face in sorted(faces,key=lambda a:sum(a[2::3])):
        ps=list(zip(face[1::3],face[2::3],face[3::3]));d.polygon([(100+z*sc,50+x*sc) for x,y,z in ps],fill=['#e4e7d9','#a2b0a8','#d4d9cf','#556a64','#58726b','#718a80','#65746e','#bbc2b7','#cbc6b4'][face[0]])
    profiles.paste(tile,(0,idx*100))
    assert abs(max(max(f[1::3]) for f in faces)-min(min(f[1::3]) for f in faces)-W)<.002
    assert abs(max(max(f[2::3]) for f in faces)-min(min(f[2::3]) for f in faces)-H)<.002
    assert abs(max(max(f[3::3]) for f in faces)-min(min(f[3::3]) for f in faces)-L)<.002
assert len(meshes)==4
(ASSETS/'military/airframe-exteriors.json').write_text(json.dumps(meshes,separators=(',',':'))+'\n','ascii')
profiles.save(ASSETS/'textures/gui/airframe_profiles.png');im=Image.new('RGB',(16*128,128));d=ImageDraw.Draw(im)
for i,col in enumerate(palette):
    base=tuple(bytes.fromhex(col[1:]));tile=Image.new('RGB',(128,128),base);ink=ImageDraw.Draw(tile)
    tint=lambda q:tuple(max(0,min(255,c+q)) for c in base)
    if i in (0,1,2,7):
        for y in (12,30,53,78,108):ink.line([(2,y),(28,y),(35,y+3),(95,y+3),(104,y),(125,y)],fill=tint(-11))
        for x in (21,44,83,106):ink.line((x,16,x,107),fill=tint(-8))
        for x,y in [(36,57),(78,58),(54,21),(65,97)]:ink.rounded_rectangle((x,y,x+8,y+11),2,outline=tint(-16));ink.point((x+3,y+3),fill=tint(15))
    if i in (4,5):
        for y in range(128):ink.line((0,y,127,y),fill=tint(round(19*(1-y/127)-6)))
        ink.line((37,0,57,127),fill=tint(22),width=4)
    im.paste(tile,(i*128,0))
im.save(ASSETS/'textures/entity/airframe_finishes.png')
