"""Original pixel-art insignia and broadside identification plates for the in-game desk."""
from pathlib import Path
from PIL import Image, ImageDraw

out = Path(__file__).resolve().parents[1] / "src/main/resources/assets/blacklight/textures/gui"
sheet = Image.new("RGBA", (320, 128))
d = ImageDraw.Draw(sheet)
shadow, hull, steel, light, line, glass = "#364E5C", "#819AA7", "#A9C2CC", "#D7E9E9", "#51707F", "#30505E"
# Carrier: flared bow, deck overhang and scalloped catwalks, island well aft of the deck center.
d.polygon([(6,35),(277,35),(309,30),(301,42),(287,53),(21,53),(9,46)],fill=hull)
d.polygon([(7,41),(184,46),(288,46),(309,32),(301,43),(285,54),(20,54)],fill=shadow)
d.polygon([(3,32),(266,32),(308,27),(316,29),(278,36),(4,37)],fill=steel)
d.line([(4,33),(267,33),(310,28)],fill=light,width=2)
for x in (14,33,56,79,106,141,170,198,219,248):
    d.polygon([(x,37),(x+17,37),(x+14,42),(x+3,42)],fill=line)
    d.line([(x+2,38),(x+14,38)],fill=steel)
for x in (31,81,143,199):
    d.rectangle((x,42,x+22,46),fill=glass)
    d.line([(x+1,42),(x+21,42)],fill=light)
d.polygon([(101,31),(101,23),(106,22),(107,15),(123,14),(128,18),(128,24),(136,27),(136,31)],fill=hull)
d.rectangle((104,20,131,22),fill=light);d.rectangle((108,16,126,18),fill=glass)
d.line((116,15,116,5),fill=light,width=2);d.line((109,8,123,8),fill=steel,width=2);d.line((125,19,125,9),fill=steel)
# Escort broadside: open stern flight deck, angular hangar, split funnels, bridge and mast.
def poly(points,color):
    d.polygon([(x,y+64) for x,y in points],fill=color)
poly([(8,37),(240,37),(310,29),(300,45),(285,52),(22,52)],hull)
poly([(14,45),(220,47),(300,41),(285,53),(23,53)],shadow)
poly([(46,37),(48,24),(90,24),(95,29),(120,29),(122,22),(130,21),(133,14),(143,14),(146,23),(157,24),(161,17),(171,17),(174,26),(186,25),(189,18),(213,18),(220,30),(234,32),(236,37)],steel)
poly([(46,37),(48,28),(90,28),(94,37)],line)
poly([(186,26),(188,21),(212,21),(216,25)],glass)
d.line((190,83,213,83),fill=light,width=2);d.line((197,82,193,67),fill=light,width=2)
d.line((193,68,183,85),fill=hull,width=2);d.line((186,74,203,74),fill=steel,width=2)
poly([(246,35),(249,30),(257,30),(263,34),(263,36)],light)
d.line((258,95,277,91),fill=steel,width=2);d.line((6,101,48,101),fill=light)
for x in (62,69,76,103,110,180,186,192,198): d.rectangle((x,95,x+2,97),fill=glass)
sheet.save(out/"fleet_elevations.png")

# Bow faces left. Match the campaign's authored deck outlines. The four equal
# longitudinal UV spans are the same sections the harbor survey reports.
plans=Image.new("RGBA",(256,128));pen=ImageDraw.Draw(plans)
ford=[(0,32,54),(7,28,60),(27,26,63),(57,24,64),(78,15,64),(98,2,66),(116,0,70),
      (147,0,73),(164,0,77),(203,7,77),(221,9,75),(251,12,75),(267,17,72),(294,18,69),(326,18,68),(336,22,64)]
rim=[(round(z*255/336),round(port*.75)+2) for z,port,star in ford]
rim+= [(round(z*255/336),round(star*.75)+2) for z,port,star in reversed(ford)]
pen.polygon(rim,fill="#bad0d6",outline="#fdffff")
pen.line([(31,28),(89,29),(221,45)],fill="#eef5f4",width=2)
pen.line([(76,14),(224,33)],fill="#f4f7f0",width=2)
pen.line([(31,39),(111,40)],fill="#617687",width=2)
pen.rounded_rectangle((148,47,183,54),radius=3,fill="#354959",outline="#ecf0ec")
pen.rectangle((157,48,170,51),fill="#819499")
pen.polygon([(0,96),(25,87),(63,81),(110,79),(212,80),(255,84),(255,107),(212,111),(100,112),(54,109),(23,103)],fill="#bbccd1",outline="#ffffff")
pen.polygon([(65,90),(76,85),(130,85),(144,90),(144,101),(129,105),(76,104),(65,99)],fill="#6a818d",outline="#e5eeee")
pen.rectangle((151,88,196,104),fill="#6a818d",outline="#e5eeee")
pen.ellipse((215,85,237,106),outline="#eef4f2");pen.line((221,91,221,101),fill="white");pen.line((229,91,229,101),fill="white");pen.line((221,96,229,96),fill="white")
plans=plans.resize((512,256),Image.Resampling.NEAREST)
pen=ImageDraw.Draw(plans)
def coords(points): return [(round(2*x),round(2*y)) for x,y in points]
def rect(x,y,w,h,color): pen.rectangle((round(2*x),round(2*y),round(2*(x+w)),round(2*(y+h))),fill=color)
def stroke(points,color,w=1): pen.line(coords(points),fill=color,width=w)
def raised(points):
    pen.polygon(coords([(x+1.4,y+1.6) for x,y in points]),fill="#495d66")
    pen.polygon(coords(points),fill="#84979f",outline="#dce6e8",width=2)
def vent(x,y,w,h):
    rect(x,y,w,h,"#526573")
    for u in range(1,int(w),2):stroke([(x+u,y+.6),(x+u,y+h-.6)],"#b5c5cb",2)
def cap(x,y,r):
    pen.ellipse((round(2*(x-r)),round(2*(y-r)),round(2*(x+r)),round(2*(y+r))),fill="#556773",outline="#d9e4e5",width=2)
    stroke([(x-r*.5,y-r*.3),(x+r*.4,y-r*.3)],"#f0f2ee",2)
# Deck edge platforms, lift wells, arrestor stripes, contrasting raised island terraces.
for x,y,w,h in [(74,7,12,4),(107,5,12,4),(137,52,14,4),(195,51,15,4),(170,12,13,5)]:
    raised([(x,y),(x+w,y),(x+w,y+h),(x,y+h)])
    for i in range(2,w-1,3):stroke([(x+i,y+1),(x+i,y+h-1)],"#5e717d")
for x in range(65,222,8):
    y=18+(x-65)*.099
    stroke([(x,y),(x+4,y+.4)],"#eff2e8",2)
for x in (190,195,200,205):
    stroke([(x,27),(x-2,40)],"#475b65",2)
for x in range(38,197,12):
    stroke([(x,40),(x+4,40)],"#e3e9e7",1)
for x in (17,38,59):
    stroke([(x,25),(x+29,26)],"#789098");stroke([(x,32),(x+29,32)],"#e3e9e7",2)
raised([(147,47),(154,45),(178,46),(184,49),(180,54),(151,55)])
raised([(153,47),(172,47),(177,49),(174,52),(152,52)])
rect(157,48,9,2,"#3b5261");cap(169,49,2.7);stroke([(169,44),(169,55)],"#f6fbfc",2)
for x in (184,199,214,229):rect(x,47,5,.7,"#e4e6d8")
pen.text((33,54),"78",fill="#faf9e9",stroke_width=0)
# Escort forecastle, bridge glazing, a stepped deckhouse, split uptake shadows and aft hangar.
stroke([(16,96),(46,88),(93,84),(166,84),(207,85),(248,88)],"#eef4f2",2)
stroke([(16,97),(46,104),(93,109),(166,108),(207,107),(248,105)],"#72858e",2)
for x,y in [(24,94),(24,99),(52,86),(52,105),(183,82),(182,109)]:cap(x,y,1)
raised([(36,93),(40,91),(47,91),(50,94),(49,99),(45,101),(38,100)])
stroke([(42,96),(25,96)],"#e6eef0",4);stroke([(42,97),(26,97)],"#71828b",1)
vent(55,89,8,12);raised([(76,88),(89,85),(108,85),(115,89),(115,102),(105,106),(84,105),(76,101)])
raised([(81,90),(89,88),(103,88),(109,91),(109,100),(101,102),(85,101)])
for y in (89.5,92,94.5,97,99.5):rect(81,y,2.2,1.1,"#314f61")
cap(99,95,3);stroke([(99,86),(99,104)],"#ebf2f0",2);stroke([(93,95),(106,95)],"#d3dfe2",2)
for x in (123,146):
    raised([(x,90),(x+3,88),(x+11,89),(x+13,93),(x+12,100),(x+3,102),(x,99)])
    for y in (92,97):vent(x+3,y,6,2.5)
for x in (110,133,156):
    for y in (83,106):
        raised([(x,y+1),(x+2,y),(x+9,y+.4),(x+10,y+1.8),(x+8,y+3),(x+2,y+2.7)])
raised([(166,89),(169,87),(190,88),(197,91),(197,102),(171,105),(166,101)])
vent(171,91,10,9);cap(187,96,2.6)
for x in range(200,249,4):rect(x,86.5,2,.6,"#e1e8e4");rect(x,105,2,.6,"#d4dedf")
stroke([(204,96),(214,96)],"#f4f4e9",2);stroke([(237,96),(250,96)],"#f4f4e9",2)
plans.save(out/"hull_survey_plans.png")

# Square service patches. Drawn in one ink; palette and background come from the active desk.
img=Image.new("RGBA",(160,32));d=ImageDraw.Draw(img)
def mark(i,coords,weight=2):
    d.line([(i*32+x,y) for x,y in coords],fill="white",width=weight)
for i in range(5):
    mark(i,[(3,3),(28,3),(28,18),(25,23),(16,29),(7,23),(3,18),(3,3)],1)
mark(0,[(7,17),(16,10),(25,17)]);mark(0,[(7,22),(16,15),(25,22)])
mark(1,[(16,9),(16,23),(7,17),(7,14)]);mark(1,[(16,23),(25,17),(25,14)]);mark(1,[(11,13),(21,13)])
d.ellipse((45,5,51,11),outline="white",width=2)
for i in (0,1,2):
    mark(2,[(5+i*2,9+i*4),(11+i*2,10+i*4),(15,14+i*3)],2)
    mark(2,[(26-i*2,9+i*4),(20-i*2,10+i*4),(17,14+i*3)],2)
mark(3,[(6,15),(12,11),(20,11),(26,15),(20,20),(12,20),(6,15)])
mark(3,[(6,23),(12,21),(17,23),(25,20)],1);mark(3,[(16,6),(16,18)])
mark(4,[(6,16),(12,10),(20,10),(26,16),(20,20),(12,20),(6,16)]);mark(4,[(16,11),(16,20)],3)
img.save(out/"branch_insignia.png")
