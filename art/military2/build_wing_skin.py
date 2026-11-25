"""Original riveted gray airframe, pale service bands and blue cockpit glazing."""
from PIL import Image
from pathlib import Path

im=Image.new('RGB',(256,128)); p=im.load()
for y in range(128):
    for x in range(256):
        if y>=90:
            t=((x+y)//6)%5;p[x,y]=(36+t*3,77+t*4,92+t*5);continue
        seam=x%18==0 or y%13==0
        q=(x//19+y//15)%3*4+(4 if x%18==2 and y%4==1 else 0)-(19 if seam else 0)
        if 62<=y<85 and 3<((x+y)//3)%15<7:q+=25
        p[x,y]=(109+q,119+q,120+q)
im.save(Path(__file__).resolve().parents[2]/'src/main/resources/assets/blacklight/textures/entity/wing_airframe.png',optimize=True)
