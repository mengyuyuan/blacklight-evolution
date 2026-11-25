"""Build the middle-distance walking atlas from the same four civilian skins used by live actors."""
from pathlib import Path
from PIL import Image

textures = Path(__file__).resolve().parents[1] / "src/main/resources/assets/blacklight/textures"
atlas = Image.new("RGBA", (96, 144))
for skin in range(4):
    image = Image.open(textures / f"entity/infected_civilian_{skin}.png").convert("RGBA")
    for step, stride in enumerate((-2, 0, 2, 0)):
        body = Image.new("RGBA", (24, 36))
        def part(box, x, y):
            body.alpha_composite(image.crop(box), (x, y))
        lean = (skin + step) % 2
        part((4, 20, 8, 32), 8+stride, 23-abs(stride)//2)
        part((20, 52, 24, 64), 12-stride, 23)
        part((44, 20, 48, 32), 4+lean, 10-stride)
        part((36, 52, 40, 64), 16+lean, 10+stride)
        part((20, 20, 28, 32), 8+lean, 11)
        part((8, 8, 16, 16), 8+lean, 3+abs(stride)//2)
        atlas.alpha_composite(body, (step*24, skin*36))
atlas.save(textures / "entity/horde_march.png", optimize=True)
