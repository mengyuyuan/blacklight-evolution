"""Six original UI plan views; no imported model or source pixels."""
from pathlib import Path
from PIL import Image, ImageDraw

im=Image.new('RGBA',(160,240));d=ImageDraw.Draw(im)
planes=[[(39,20),(29,17),(23,12),(11,4),(8,4),(13,16),(7,16),(3,10),(1,10),(3,20)],
        [(39,20),(34,17),(22,17),(20,1),(15,1),(15,16),(12,14),(5,14),(5,7),(1,7),(2,20)],
        [(39,20),(29,17),(24,12),(12,2),(8,2),(12,16),(7,16),(3,10),(1,10),(2,20)],
        [(39,20),(31,18),(20,16),(15,4),(10,3),(12,15),(8,16),(4,8),(1,8),(3,18),(2,20)]]
for n,half in enumerate(planes):
    y=n*40;d.polygon([(x,y+v) for x,v in half]+[(x,y+40-v) for x,v in reversed(half)],fill='#eeefdf');d.line((10,y+20,28,y+20),fill='#869182');d.line((25,y+20,30,y+20),fill='#43574e',width=2)
d.polygon([(3,166),(25,164),(65,160),(88,161),(148,172),(159,178),(152,183),(105,191),(78,197),(32,198),(3,191)],fill='#eef0db');d.line((15,169,139,181),fill='#64796a');d.line((18,181,139,185),fill='#9aa498');d.rectangle((44,189,57,193),fill='#475c54')
d.polygon([(2,212),(58,204),(111,205),(158,220),(111,233),(59,235),(2,226)],fill='#eef0db');d.polygon([(54,215),(91,210),(108,219),(88,227),(54,224)],fill='#697e75')
im.save(Path(__file__).resolve().parents[2]/'src/main/resources/assets/blacklight/textures/gui/joint_shapes.png')
