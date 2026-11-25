"""Project the placed chassis authoring and the carrier's authored outline into the desk art."""
from pathlib import Path
import json,re,math
from PIL import Image,ImageDraw
root=Path(__file__).resolve().parents[2];out=root/'src/main/resources/assets/blacklight/textures/gui'
models=json.loads((root/'art/military-vehicles/vehicle-authoring.json').read_text('utf8'))['chassis'];im=Image.new('RGBA',(128,192));mats={'rubber':76,'metal':127,'hub':171,'armor':198,'armor_dark':156,'armor_light':216,'glass':97,'canvas':182}
for i,key in enumerate(('apc','tank','truck')):
    v=models[key];faces=[]
    for p in v['parts']:
        x,y,z,w,h,l=p['box'];col=mats.get(p['material'],180)
        a,b,c=x+w,y+h,z+l
        for vertices,light in [([(x,b,z),(x,b,c),(a,b,c),(a,b,z)],22), ([(a,y,z),(a,y,c),(a,b,c),(a,b,z)],0), ([(x,y,c),(a,y,c),(a,b,c),(x,b,c)],-28)]:
            if 'rotation' in p:
                rx,ry,rz=map(math.radians,p['rotation']);rot=[]
                for X,Y,Z in vertices:
                    X-=x+w/2;Y-=y+h/2;Z-=z+l/2;Y,Z=Y*math.cos(rx)-Z*math.sin(rx),Y*math.sin(rx)+Z*math.cos(rx);X,Z=X*math.cos(ry)+Z*math.sin(ry),-X*math.sin(ry)+Z*math.cos(ry);X,Y=X*math.cos(rz)-Y*math.sin(rz),X*math.sin(rz)+Y*math.cos(rz);rot.append((X+x+w/2,Y+y+h/2,Z+z+l/2))
                vertices=rot
            faces.append((sum(X+.26*Y+.12*Z for X,Y,Z in vertices),[(Z-.12*X,Y+.22*X+.025*Z) for X,Y,Z in vertices],max(40,min(246,col+light))))
    xs=[x for _,f,_ in faces for x,y in f];off=64-(max(xs)+min(xs))/2*11.7;tile=Image.new('RGBA',(512,256));d=ImageDraw.Draw(tile)
    for _,face,c in sorted(faces,key=lambda r:r[0]):d.polygon([(round((off+x*11.7)*4),round((54-y*11.7)*4)) for x,y in face],fill=(c,c,c,255))
    im.paste(tile.resize((128,64),Image.Resampling.LANCZOS),(0,i*64))
variants=Image.new('RGBA',(128,320));variants.paste(im,(0,0))
for at,base in [(3,0),(4,1)]:
    tile=im.crop((0,base*64,128,(base+1)*64));d=ImageDraw.Draw(tile)
    if at==3:d.line((57,22,57,7),fill='#adb9b3',width=2);d.line((48,10,68,10),fill='#c8d0c6',width=2);[d.line((xx,6,xx,14),fill='#c8d0c6',width=2) for xx in range(48,69,4)]
    else:d.polygon([(38,27),(38,20),(53,17),(62,20),(64,28)],fill='#adb9b3');d.line((58,21,105,11),fill='#cad2c8',width=3)
    variants.paste(tile,(0,64*at))
variants.save(out/'chassis_profiles.png')
s=(root/'src/main/java/com/codex/blacklight/city/HarborLayout.java').read_text('utf8');rim=[tuple(map(int,m)) for m in re.findall(r'\{(\d+),(\d+),(\d+)\}',s[s.index('int[][] RIM'):s.index('static int rail')])];assert len(rim)>10
ships=Image.new('RGBA',(256,128));d=ImageDraw.Draw(ships);proj=lambda x,z:(round(252-z*.74),round(3+x*.74));d.polygon([proj(a,z) for z,a,b in rim]+[proj(b,z) for z,a,b in reversed(rim)],fill='#cbd4c9');
for off in (0,17):d.line([proj(13+off,70),proj(42+off,325)],fill='#71877c',width=1)
d.rectangle((*proj(59,239),*proj(73,195)),fill='#617a72');d.line([proj(66,225),proj(66,202)],fill='#edf1df',width=2)
# The escort has a fine entry, parallel midbody and transom. Its tile uses its own beam/length ratio.
d.polygon([(252,95),(212,87),(166,80),(58,80),(3,83),(3,109),(58,112),(166,112),(212,105)],fill='#cbd4c9');d.polygon([(167,96),(157,86),(99,86),(91,91),(91,102),(100,106),(157,106)],fill='#70857d');d.rectangle((62,91,85,100),fill='#91a59c');ships.save(out/'ship_profiles.png')
