"""Author the second Blackwatch field issue on the project's existing two-hand rig atlas."""
from pathlib import Path
from PIL import Image

textures = Path(__file__).resolve().parents[2] / 'src/main/resources/assets/blacklight/textures/entity'
im = Image.open(textures / 'blackwatch_soldier_layered.png').convert('RGBA')
px = im.load()
for y in range(im.height):
    for x in range(im.width):
        r, g, b, a = px[x, y]
        if not a:
            continue
        u, v = 256*x/im.width, 256*y/im.height
        light = (r*3+g*5+b*2)//10
        if 2<=u<34 and 2<=v<18:
            tone=27+light//10+(x//3+y//4)%4;rgb=(tone,tone+2,tone+5)
        elif 62 <= u < 73 and 32 <= v < 36:
            # Continuous amber eyepiece; a highlight along the upper edge reads at street scale.
            rgb = (249, 168 if v < 34 else 111, 49)
        elif (v < 18 and u >= 34) or (201 <= v < 220):
            # Ash-grey broken twill over dark fatigues, on the cloth regions only.
            step = ((x//5 + (y//7)*3) ^ (x//13-y//5)) % 5
            tone = min(166, 43 + light//3 + (0, 17, 28, 40, 9)[step]); rgb = (tone, tone+2, tone+4)
        elif 147 <= u < 239 and 20 <= v < 31 or 113 <= u < 132 and 32 <= v < 43:
            tone = min(178,light//2+81); rgb = (tone+4,tone+3,tone)
        else:
            continue
        px[x,y] = (*rgb,a)
# Dedicated islands for the helmet shell, visor and gorget; no transparent cube faces.
for u,v,w,h,kind in ((144,75,36,12,'shell'),(184,75,18,4,'glass'),(184,82,20,5,'collar')):
    for x in range(w*2):
        for y in range(h*2):
            if kind == 'glass':
                pane=x%16; glow=max(0,7-abs(pane-8));rgb=(147+glow*11,60+glow*9,27+glow*3) if 2<pane<14 and 1<y<6 else (43,46,47)
            else:
                shade = (110 if kind=='shell' else 72)+(x//4+y//2)%9-(19 if y>h else 0)
                rgb = (shade,shade+3,shade+4)
            px[u*2+x,v*2+y] = (*rgb,255)
im.save(textures / 'blackwatch_soldier_issue2.png', optimize=True)
