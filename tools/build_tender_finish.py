"""Paint the 4x4 Bloodtox service tender atlas in PumpTruckModel material order."""
from pathlib import Path
from math import cos, sin, pi
from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/blacklight/textures/block/bloodtox_tender.png'
PAINT, STEEL, RUBBER, GLASS, TANK, STRIPE, GRILLE, LIVERY, WHITE, RED, AMBER, HOSE, DIAL, PLATE, SCRAPE, RIM = range(16)
colors = ['#35424e','#738693','#171d23','#1e3e51','#c1b995','#1e272f','#141b20','#35424e',
          '#dfede5','#d63829','#e99f28','#202b33','#c6c2aa','#bdbfa4','#35424e','#495864']
glyphs = {
    'B':(6,5,6,5,6),'W':(5,5,5,7,5),'0':(7,5,5,5,7),'7':(7,1,2,2,2),
    '4':(5,5,7,1,1),'1':(2,6,2,2,7),'T':(7,2,2,2,2),'X':(5,5,2,5,5),
    'O':(7,5,5,5,7),'L':(4,4,4,4,7),'D':(6,5,5,5,6),'U':(5,5,5,5,7),
    'N':(5,7,7,7,5),'I':(7,2,2,2,7),'P':(7,5,7,4,4),'S':(7,4,7,1,7),
    ' ':(0,0,0,0,0),'-':(0,0,7,0,0)
}


def label(draw, text, y, color, scale):
    x = (64 - (4*len(text)-1)*scale)//2
    for ch in text:
        for j, row in enumerate(glyphs[ch]):
            for column in range(3):
                if row & (4 >> column):
                    l,t = x+column*scale,y+j*scale
                    draw.rectangle((l,t,l+scale-1,t+scale-1),fill=color)
        x += 4*scale


def atlas():
    result=Image.new('RGB',(256,256))
    for i,c in enumerate(colors):
        tile=Image.new('RGB',(64,64),c)
        d=ImageDraw.Draw(tile)
        if i in (PAINT,LIVERY):
            d.line((1,1,62,1),fill='#52626c',width=2)
            d.line((1,61,62,61),fill='#1b252f',width=2)
            for x in (4,57):
                for y in (5,56):
                    d.rectangle((x,y,x+2,y+2),fill='#202a34')
                    d.point((x,y),fill='#8395a0')
        if i in (STEEL, TANK, WHITE, RED, AMBER):
            base=tile.getpixel((0,0))
            for y in range(64):
                level = 13 if y<7 else 7 if y<16 else -9 if y>51 else 0
                d.line((0,y,63,y),fill=tuple(min(255,max(0,k+level)) for k in base))
        if i==GLASS:
            d.rectangle((0,36,63,62),fill='#335c6d')
            d.rectangle((0,1,63,9),fill='#102531')
            for x in (-35,-21,19):
                d.polygon([(x,0),(x+7,0),(x+44,64),(x+37,64)],fill='#3e6373')
            d.line((0,61,63,61),fill='#638997')
        if i==STRIPE:
            for x in range(-54,80,20):
                d.polygon([(x,0),(x+9,0),(x+42,64),(x+33,64)],fill='#cc8a2f')
        if i==GRILLE:
            for y in range(3,61,7):
                d.rectangle((3,y,60,y+2),fill='#43525c')
                d.line((3,y,60,y),fill='#56636c')
        if i==LIVERY:
            for x in (19,30):
                d.polygon([(x,10),(x+7,10),(x+18,30),(x+11,30)],fill='#ebac44' if x==19 else '#d3dedb')
            label(d,'BW-07',37,'#ccd9d9',2)
            d.rectangle((11,51,53,53),fill='#b68232')
        if i==DIAL:
            for r,co in ((31,'#25303b'),(28,'#75838a'),(26,'#ece8cc')):
                d.ellipse((32-r,32-r,32+r,32+r),fill=co)
            for j in range(17):
                angle=pi*(.86+j*.08)
                a,b=cos(angle),sin(angle)
                d.line((32+a*19,32+b*19,32+a*25,32+b*25),width=2,fill='#c84429' if j>12 else '#202a34')
            label(d,'PSI',40,'#192b36',2)
        if i==PLATE:
            d.rectangle((2,3,61,60),outline='#283342',width=2)
            d.rectangle((6,7,57,15),fill='#813524')
            label(d,'BLOODTOX',23,'#233441',1)
            label(d,'UNIT 07',37,'#253540',2)
        if i==SCRAPE:
            for x,y in ((9,29),(18,16),(15,42),(32,31),(37,21)):
                d.line((x,y,x+13,y+11,x+21,y+14),fill='#9b927b',width=2)
        if i==RIM:
            for r,co in ((29,'#778790'),(24,'#273340'),(20,'#435460')):
                d.ellipse((32-r,32-r,32+r,32+r),outline=co,width=3)
        result.paste(tile,(i%4*64,i//4*64))
    return result


if __name__=='__main__':
    atlas().save(OUT)
