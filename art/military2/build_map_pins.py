"""Low-resolution field signs; isolated outlines make each readable without its hue."""
from pathlib import Path
from PIL import Image,ImageDraw
out=Image.new('RGBA',(160,16));dark='#182c2b';white='#fff3da'
for i,col in enumerate(['#94dcb6','#e6bd76','#dfb474','#89c1dc','#a7c5d9','#eed283','#d18788','#deaa74','#a9c9ba','#d4a4b6']):
    tile=Image.new('RGBA',(16,16));d=ImageDraw.Draw(tile)
    if i==0:
        d.polygon([(0,12),(7,1),(9,1),(15,12),(15,15),(0,15)],fill=dark);d.line([(2,12),(8,3),(13,12)],fill=col,width=2);d.rectangle((7,7,8,12),fill=white);d.rectangle((5,9,10,10),fill=white)
    elif i==1:
        d.polygon([(0,4),(8,0),(15,4),(15,12),(8,15),(0,12)],fill=dark);d.line([(1,4),(8,1),(14,4),(8,8),(1,4),(1,11),(8,14),(14,11),(14,4)],fill=col);d.line((8,8,8,14),fill=white);d.line((4,3,10,6),fill=col)
    elif i==2:
        d.rounded_rectangle((0,2,15,14),2,fill=dark);d.rectangle((1,4,9,9),fill=col);d.polygon([(10,6),(12,6),(15,9),(15,11),(1,11),(1,10),(10,10)],fill=col);d.point((12,8),fill=dark);d.rectangle((3,11,5,13),fill=white);d.rectangle((11,11,13,13),fill=white)
    elif i in (3,4):
        d.ellipse((0,0,15,15),fill=dark,outline=col)
        if i==3:d.polygon([(8,2),(9,6),(14,10),(9,9),(9,12),(11,13),(5,13),(7,12),(7,9),(2,10),(7,6)],fill=white)
        else:d.ellipse((6,2,10,6),outline=white);d.line((8,6,8,12),fill=white,width=2);d.line([(3,8),(4,11),(8,13),(12,11),(13,8)],fill=white,width=2)
    elif i==5:
        d.polygon([(1,0),(14,0),(14,10),(8,15),(1,10)],fill=dark,outline=col);d.line((5,3,5,11),fill=white,width=2);d.polygon([(6,3),(12,3),(10,6),(6,6)],fill=col)
    elif i==6:
        d.polygon([(8,0),(15,6),(13,13),(8,15),(2,13),(0,6)],fill=dark,outline=col);d.polygon([(3,11),(5,5),(7,8),(8,3),(10,8),(12,5),(13,11),(8,13)],fill=col)
    elif i==7:
        d.polygon([(5,0),(11,0),(15,4),(15,11),(11,15),(5,15),(0,11),(0,4)],fill=dark,outline=col);d.rectangle((3,6,12,9),fill=white)
    elif i==8:d.rectangle((1,1,14,14),fill=dark,outline=col);d.line([(3,10),(8,5),(12,10)],fill=white,width=2)
    else:d.polygon([(8,0),(15,8),(8,15),(0,8)],fill=dark,outline=col);d.rectangle((6,6,9,9),fill=white)
    out.paste(tile,(16*i,0))
out.save(Path(__file__).resolve().parents[2]/'src/main/resources/assets/blacklight/textures/gui/service_pins.png')
