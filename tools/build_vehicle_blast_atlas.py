"""Bake the vehicle fireball and pressure-cloud atlas. No external art or libraries."""
from pathlib import Path
import math
import struct
import zlib

TILE = 40
DEST = Path(__file__).resolve().parents[1] / "src/main/resources/assets/blacklight/textures/effect/armor_cloud.png"


def clamp(x):
    return max(0, min(1, x))


def grid(x, y):
    v = (x * 35643 + y * 72817) & 0xffffffff
    v = ((v ^ (v >> 16)) * 0x45d9f3b) & 0xffffffff
    v = ((v ^ (v >> 16)) * 0x45d9f3b) & 0xffffffff
    return ((v ^ (v >> 16)) & 65535) / 32767.5 - 1


def noise(x, y):
    i, j = math.floor(x), math.floor(y)
    a, b = x - i, y - j
    a, b = a*a*(3-2*a), b*b*(3-2*b)
    return ((1-b) * ((1-a)*grid(i,j) + a*grid(i+1,j))
            + b * ((1-a)*grid(i,j+1) + a*grid(i+1,j+1)))


# Heat moves from pale ignition through orange into dark soot.
PALETTE = (0x241f22, 0x3f3630, 0x612e1c, 0xa0350d, 0xd74c0b, 0xfb6a0a,
           0xff8d13, 0xffb42a, 0xffd657, 0xffe897, 0xfffac6, 0xfffee5)


def texel(tile, x, y):
    r = math.hypot(x,y)
    if r >= .985:
        return bytes(4)
    if tile == 28:
        return bytes((255, 184, 64, round(237*(1-r*r)**4)))
    if tile == 29:
        beams = abs(math.cos(6*math.atan2(y,x)+.6))**14
        return bytes((255, 245, 177, round(253*clamp((1-r)**2*(1.9+5*beams)))))
    if tile == 31:
        return bytes((255, 231, 190, round(229*clamp(1-abs(r-.82)*8)**1.4)))
    smoke = tile >= 24
    t = (tile % 24)/23 if not smoke else .75
    # Advect the contour and fine detail at different speeds. Off-centre
    # vortices keep the billows rolling while the whole volume rises.
    u,v = x*(2.3-.55*t)+37+(tile if smoke else 0), y*(2.3-.55*t)+18+1.28*t
    u += .32*math.sin(3.7*y+4*t+2*x)
    v += .29*math.cos(3.9*x+4.8*t-y)
    w = noise(u,v)
    a = noise(u*2.6+.77*w, v*2.6-.64*w+t)
    b = noise(u*6.4, v*6.4-.6*t)
    f = .60*w+.33*a+.16*b
    rim = .76-r+.23*f+.09*noise(6*x+8,6*y+2*t)
    opacity = clamp(rim*7+.2)*clamp((.99-r)*9)
    if opacity <= .005:
        return bytes(4)
    if smoke:
        q = clamp(.45+f*.55-.17*y)
        rgb = (0x332f2e,0x46403c,0x544f4b,0x625c56,0x756e65,0x888178,0xa29c91)
        if tile == 30:
            rgb = (0x7d7061,0x968875,0xaa9d8d,0xb7aa99,0xd3c8b6,0xdbd0bf,0xe4ddcb)
        color = rgb[round(q*6)]
        opacity *= clamp((rim+.12)*1.66)*(.86+.19*f)
    else:
        heat = 1.33-1.24*t-.67*r+.46*f+.19*a
        color = PALETTE[round(11*clamp(heat))]
        if heat<.065:
            color = (0x302b29,0x3d3632,0x49403a,0x554d46,0x645a51)[round(clamp(.39+.6*f-.23*y)*4)]
        opacity *= (1-.29*t)*clamp(.91+rim+.13*f)
    return bytes((color>>16, (color>>8)&255, color&255, round(255*clamp(opacity))))


def chunk(name, data):
    return struct.pack(">I",len(data))+name+data+struct.pack(">I",zlib.crc32(name+data))


def main():
    width, height = TILE*8, TILE*4
    raw=bytearray()
    for y in range(height):
        raw.append(0)
        for x in range(width):
            raw.extend(texel(x//TILE+8*(y//TILE),2*(x%TILE+.5)/TILE-1,2*(y%TILE+.5)/TILE-1))
    header = struct.pack(">IIBBBBB",width,height,8,6,0,0,0)
    DEST.parent.mkdir(parents=True,exist_ok=True)
    DEST.write_bytes(b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",header)+chunk(b"IDAT",zlib.compress(raw,9))+chunk(b"IEND",b""))


if __name__ == "__main__":
    main()
