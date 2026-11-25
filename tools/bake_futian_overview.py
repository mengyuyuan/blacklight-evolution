"""Bake the command map from the same bundled Futian block columns as CityChunkGenerator."""
import gzip
import json
import struct
from pathlib import Path
from PIL import Image, ImageChops, ImageFilter

root = Path(__file__).resolve().parents[1] / "src/main/resources"
tiles = root / "data/blacklight/city/futian"
palette = [p["Name"].split(":")[-1] for p in json.loads((tiles/"map.json").read_text("utf8"))["palette"]]
image = Image.new("RGB", (1440, 1232), (41, 52, 47))
roofs = Image.new("L", image.size)
elevation = Image.new("L", image.size)
green = ("grass", "leaves", "moss", "farmland", "fern", "azalea", "flower", "tulip")
for path in tiles.glob("*.bin.gz"):
    cx, cz = map(int, path.name.split(".")[0].split("_"))
    data = gzip.decompress(path.read_bytes())
    assert data[:4] == b"BFC1"
    pos = 4
    for z in range(16):
        for x in range(16):
            runs, = struct.unpack_from(">H", data, pos)
            pos += 2
            height, name = 63, "grass_block"
            for start, length, index in struct.iter_unpack(">HHH", data[pos:pos+6*runs]):
                if palette[index] not in ("air", "cave_air", "void_air"):
                    height, name = start + length - 1, palette[index]
            at = cx*16+x, cz*16+z
            elevation.putpixel(at,min(180,max(0,height-63)))
            if "water" in name: rgb = (63, 118, 135)
            elif any(s in name for s in green): rgb = (99, 139, 118) if height > 66 else (118, 153, 131)
            elif height > 68:
                shade = min(110, height-68)//4
                rgb = (152+shade, 164+shade, 164+shade)
                roofs.putpixel(at, 255)
            elif name == "white_concrete": rgb = (228,218,174)
            elif name in ("gray_concrete_powder","gray_concrete","cyan_terracotta"): rgb = (84,100,104)
            elif any(s in name for s in ("stone","gravel","concrete")): rgb = (134,147,145)
            else: rgb = (122,141,134)
            image.putpixel(at, rgb)
            pos += 6*runs
    assert pos == len(data)
output=root/"assets/blacklight/textures/gui/futian_operations.png"
shadow=ImageChops.subtract(ImageChops.offset(elevation,3,4),elevation).point(lambda h:min(95,h*3))
image.paste((27,47,54),mask=shadow)
image.paste((217,226,216), mask=ImageChops.subtract(roofs,roofs.filter(ImageFilter.MinFilter(3))))
output.parent.mkdir(exist_ok=True, parents=True)
image.save(output, optimize=True)
