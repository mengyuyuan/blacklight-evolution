"""Paint the 128px skin atlases used by HiveVariantModel, one palette per silhouette."""
from math import sin
from pathlib import Path

from PIL import Image, ImageDraw

DEST = Path(__file__).resolve().parents[2] / "src/main/resources/assets/blacklight/textures/entity"
PALETTES = {
    "spine_beast": ("#53323d", "#312835", "#a04c4a", "#dac3a6", "#cd625e"),
    "reclaimer": ("#643d36", "#443036", "#b85e51", "#bd9c7c", "#a84b47"),
    "lurker": ("#39454a", "#29373c", "#79505e", "#998c82", "#a45861"),
    "relay_host": ("#573137", "#332632", "#a5414c", "#d2b5a2", "#e65452"),
    "choir_arbiter": ("#513c45", "#483b4b", "#96585c", "#deceb1", "#ecbb94"),
    "trail_seer": ("#405454", "#30454a", "#7b7068", "#bbcab5", "#79cbbb"),
}


def shade(hex_color, shift):
    return tuple(max(0, min(255, int(hex_color[i:i + 2], 16) + shift)) for i in (1, 3, 5))


def atlas(colors):
    hide, plate, muscle, bone, chest = colors
    image = Image.new("RGB", (128, 128))
    for y in range(128):
        for x in range(128):
            if y >= 88 and x < 64:
                # Long keratin facets, edged with dark growth bands near the roots.
                facet = (x + (y - 91) // 11) % 9
                value = 14 if facet < 2 else -17 if facet == 8 else 0
                color = shade(bone, value - (8 if y % 17 < 2 else 0))
            elif x >= 64 and y >= 70:
                fiber = (x * 2 + y + round(3 * sin(y / 6))) % 13
                color = shade(muscle, -29 if fiber < 3 else 18 if fiber == 3 else 2)
            elif x >= 65 and y >= 40:
                fold = (x - 2 * y + round(4 * sin(y / 8))) % 17
                color = shade(chest, -49 if fold < 4 else 28 if fold < 6 else 0)
            elif y >= 40:
                lip = (y + abs((x % 18) - 9) // 2) % 11
                color = shade(plate, -19 if lip < 2 else 20 if lip == 2 else 4 if lip < 5 else 0)
            else:
                grain = (y + round(3 * sin(x / 8)) - x // 5) % 15
                color = shade(hide, 13 if grain == 3 else -12 if grain < 3 else 0)
            image.putpixel((x, y), color)
    draw = ImageDraw.Draw(image)
    for i in range(5):
        x, y = 7 + i * 16, 4 + i % 3 * 7
        draw.line([(x, y), (x + 4, y + 2), (x + 6, y + 6), (x + 11, y + 7)], fill=shade(muscle, -7))
        draw.line([(x + 6, y + 6), (x + 4, y + 8)], fill=shade(muscle, -16))
    return image


if __name__ == "__main__":
    for name, palette in PALETTES.items():
        atlas(palette).save(DEST / f"{name}.png")
