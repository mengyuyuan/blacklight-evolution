"""Separate early-response uniforms on the existing authored soldier UV layout."""
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parents[1] / "src/main/resources/assets/blacklight/textures/entity"
base = Image.open(root / "military_soldier_layered.png").convert("RGBA")
for name, low, high in [
    ("police", (17,29,51), (95,133,164)),
    ("constabulary", (27,44,32), (115,130,91)),
    ("militia", (54,46,37), (175,147,108)),
]:
    image = base.copy()
    for y in range(image.height):
        for x in range(image.width):
            r,g,b,a = base.getpixel((x,y))
            if not a or r>g*1.16 and r>b*1.3 or max(r,g,b)<19: continue
            t = min(1,(r+g+b)/470)
            image.putpixel((x,y),tuple(round(l+(h-l)*t) for l,h in zip(low,high))+(a,))
    image.save(root/f"civic_{name}.png")
