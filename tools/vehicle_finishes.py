"""Per-face pixel finishes for the Blacklight vehicle workshop.

Texture space is the Minecraft cuboid net, not a repeating tile. Dimensions
may be fractional. Assign texels by pixel centre so thin lips do not bleed
into the next face. The model's Y axis points up.
"""
import math
from functools import lru_cache


@lru_cache(None)
def tone(rgb, delta):
    return bytes(max(0, min(255, c + delta)) for c in rgb)


def cube_faces(w, h, d, u, v):
    return {
        "north": (u+d, v+d, u+d+w, v+d+h),
        "east": (u, v+d, u+d, v+d+h),
        "south": (u+d+w+d, v+d, u+d+w+d+w, v+d+h),
        "west": (u+d+w, v+d, u+d+w+d, v+d+h),
        "up": (u+d, v, u+d+w, v+d),
        "down": (u+d+w, v, u+d+w+w, v+d),
    }


# Small three-by-five fleet stencils. Reserve one panel on each side.
DIGITS = {"0": (7, 5, 5, 5, 7), "2": (7, 1, 7, 4, 7),
          "4": (5, 5, 7, 1, 1), "7": (7, 1, 2, 2, 2),
          "1": (2, 6, 2, 2, 7), "3": (7, 1, 3, 1, 7)}
CODES = {"tank": "07", "apc": "24", "truck": "12", "air": "03", "pump": "41"}


def finish(pixels, stride, faces, palette, faction, chassis, name, material, seed=0):
    """Write RGB into an existing atlas. No image or game assets are sampled."""
    pal = {k: bytes.fromhex(c.lstrip("#")) for k, c in palette.items()}
    base = pal[material]
    bw = faction == "blackwatch"
    paint = material in {"armor", "armor_light", "armor_dark", "hub", "panel", "hull"}
    steel = material in ("metal", "hub", "steel", "sprocket", "gun")
    lens = material in ("glass", "window", "optic")
    light = material in ("lamp", "light", "tail_lamp", "hazard", "red", "green", "beacon")
    mark = pal.get("marker", b"\xd6\xe1\xe0")
    signal = pal.get("hazard", b"\xee\xac\x3a")
    dark = pal.get("vent", b"\x12\x1a\x20")
    raised = pal.get("steel", b"\x7f\x8c\x94")
    slate = pal.get("armor_dark", dark)
    stencil = name.endswith(("_skirt_3", "_door_number", "_unit_plate", "_tail_board"))
    if chassis == "apc":
        stencil = name.endswith("_skirt_1")
    stripe = name.endswith(("_skirt_4", "_turret_cassette_2", "_cargo_board", "_tail_stripe"))
    if chassis == "apc":
        stripe = name.endswith(("_skirt_2", "_passenger_armour_0"))
    for side, uv in faces.items():
        a, b, c, e = (math.ceil(q - .5) for q in uv)
        w, h = c - a, e - b
        if min(w, h) < 1:
            continue
        flank = side in ("east", "west")
        fwd = side == "south"
        vertical = flank or fwd or side == "north"
        # +X/+Y in model space correspond to descending image coordinates
        # when viewed from the outside of the positive-Y vehicle mesh.
        def put(x, y, rgb):
            if 0 <= x < w and 0 <= y < h:
                pos = ((e - 1 - y)*stride + c - 1 - x)*3
                pixels[pos:pos+3] = rgb

        for y in range(h):
            for x in range(w):
                border = min(x, y, w-1-x, h-1-y)
                value = 0
                if paint:
                    # Large, quiet fields with a single rolled edge. Military
                    # disruptive shapes are angular blocks at panel scale.
                    if not bw and w >= 13 and h >= 6 and material != "hub":
                        step = ((x + (y//3)*3 + seed % 19)//7 + y//8) % 7
                        value = (-11 if step in (0, 1) else 5 if step == 4 else 0)
                    elif min(w, h) > 7:
                        value = 2 if y < h//3 else -3 if y > h*3//4 else 0
                    if min(w, h) >= 4:
                        if y == h-1:
                            value -= 22
                        elif y == 0:
                            value += 18
                        elif x in (0, w-1):
                            value += 7 if x == 0 else -12
                        elif y == h-2 and h > 7:
                            value -= 6
                    if min(w, h) >= 7 and x in (1, w-2) and y in (1, h-2):
                        value = -27
                    if min(w, h) >= 10 and x in (1, w-2) and y in (2, h-3):
                        value = 17
                elif steel:
                    # Directional steel band. A transverse seam appears only
                    # at the end of a sleeve, never all along the long axis.
                    v, high = (y, h) if w >= h else (x, w)
                    value = (15 if high > 1 and v == 0 else -13 if v == high-1 else
                             7 if high > 3 and v == 1 else -3)
                    if min(w, h) >= 4 and (x if w >= h else y) in (0, max(w, h)-1):
                        value -= 9
                elif material == "canvas":
                    fold = (x + (y//10 if x % 23 > 9 else 0)) % 17
                    value = -14 if fold < 2 else -6 if fold == 2 else 8 if fold == 3 else 0
                    if y < 2 or y >= h-2:
                        value = -12 if y in (1, h-1) else 6
                elif material in ("rubber", "tread"):
                    value = 6 if y == 0 else -7 if y == h-1 else 0
                    if "tire" in name and not flank and min(w, h) >= 4:
                        value += -7 if (x+abs(y-h//2)) % 5 == 0 else 2
                    if material == "tread" and not vertical and x in (1, w-2):
                        value = -13
                elif material == "master":
                    # One service shoe per loop. The outboard ends and
                    # replaceable pin carry inspection paint, not a full band.
                    if flank or (w > 4 and x in (0, w-1)):
                        put(x, y, signal)
                        continue
                    value = 6 if y == 0 else -12
                elif material == "link":
                    value = -13 if y == h-1 else 9
                    if flank and x in (0, w-1):
                        value = -27
                    if flank and x == w//2:
                        value = 39 if y == 0 else -5
                    if not vertical and x in (1, w-2):
                        value = -24
                elif material == "vent":
                    value = (21 if y % 3 == 0 else -6) if w >= h else (18 if x % 3 == 0 else -6)
                    if border == 0:
                        value = 10 if y == 0 else -4
                elif lens:
                    value = -18 if y < h//4 else 13 if y >= h*2//3 else -2
                    if (x + y) % 19 in (3, 4) and min(w, h) >= 4:
                        value += 22
                    if y == h-1 and h >= 4:
                        value = 32
                    if min(w, h) <= 3:
                        value = 35 if y == 0 else 9
                elif light:
                    value = 24 if y == 0 else -18
                put(x, y, tone(base, value))

        if flank and min(w, h) >= 4:
            if stripe:
                offset = w - (9 if w > 24 else 5)
                for yy in range(1, h-1):
                    xx = offset - (yy-1)//2 if side == "west" else w-offset + (yy-1)//2
                    for t in range(2 if bw else 1):
                        put(xx+t, yy, signal if bw else mark)
                    put(xx+3, yy, mark if bw else slate)
            if stencil and w >= 9 and h >= 7:
                code = CODES[chassis]
                for n, digit in enumerate(code):
                    for j, bits in enumerate(DIGITS[digit]):
                        for t in range(3):
                            if bits & (4 >> t):
                                put((w-7)//2+n*4+t, (h-5)//2+j, mark)
            if name.endswith("_door_number") and h >= 8:
                for xx in range(2, w-2):
                    put(xx, h-1, slate)
            if name.endswith("_cab_patch"):
                for j in range(3):
                    for t in range(5):
                        if j == abs(t-2):
                            put(w//2-2+t, j+1, signal if bw else mark)
            if "_rim_" in name and h >= 5 and w >= 3:
                for yy in (1, h-2):
                    put(w//2, yy, dark)
                    put(w//2, yy-1, raised)
            if "lug_" in name:
                put(0, 0, tone(base, 12))
        if fwd and ("muzzle" in name or "launcher_" in name and "port" in name):
            for yy in range(1, h-1):
                for xx in range(1, w-1):
                    put(xx, yy, b"\x08\x0c\x10")
        if vertical and "vent_jacket" in name and w > 9:
            for xx in range(2, w-1, 3):
                put(xx, h//2, dark)
                put(xx+1, h//2, dark)
        if flank and "cheek_blade" in name and w >= 5:
            for yy in range(1, h-1):
                put(w//2, yy, signal if bw else mark)
