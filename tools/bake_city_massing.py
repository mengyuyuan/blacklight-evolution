#!/usr/bin/env python3
"""Offline baker for Blacklight City Massing LOD (.bin.gz).

Reads the bundled deterministic Futian and Los Angeles chunk archives and emits
ultra-compact 8x8 block building massing tables (<= 50 KB total) for instant
zero-wait skyline rendering outside loaded chunks.
"""
from __future__ import annotations

from collections import deque
import gzip
import json
import math
import pathlib
import struct

MAGIC = 0x424C4D31  # "BLM1"
VERSION = 1
CELL = 8
ROAD_W = 1440 // 4  # 360
ROAD_H = 1232 // 4  # 308

# Futian district hubs (exact match to FutianDistricts.java)
FUTIAN_HUBS = [
    (1, 670, 560),
    (2, 670, 820),
    (3, 1024, 860),
    (4, 303, 149),
    (5, 640, 220),
    (6, 1160, 260),
    (7, 256, 520),
    (8, 256, 858),
    (9, 820, 1100),
    (10, 1280, 960),
]


def build_authoritative_futian_grid(repo: pathlib.Path) -> bytes:
    """Exact port of ReliefRoads.build() + FutianDistricts.Baked road-constrained BFS."""
    roads = (repo / "src/main/resources/data/blacklight/city/relief_roads.bin").read_bytes()
    total = ROAD_W * ROAD_H
    if len(roads) != total:
        raise ValueError(f"Unexpected relief_roads.bin length: {len(roads)} != {total}")

    # Step 1: ReliefRoads.build() — multi-source BFS from connected city-edge roads
    parent = [-1] * total
    q: deque[int] = deque()
    for i in range(total):
        if roads[i] != 0 and (i % ROAD_W == 0 or i % ROAD_W == ROAD_W - 1 or i // ROAD_W == 0 or i // ROAD_W == ROAD_H - 1):
            parent[i] = i
            q.append(i)
    while q:
        p = q.popleft()
        px = p % ROAD_W
        for n in (p - 1, p + 1, p - ROAD_W, p + ROAD_W):
            if 0 <= n < total and abs((n % ROAD_W) - px) <= 1 and roads[n] != 0 and parent[n] < 0:
                parent[n] = p
                q.append(n)

    def nearest_road(wx: int, wz: int) -> int:
        cx = max(0, min(ROAD_W - 1, wx // 4))
        cz = max(0, min(ROAD_H - 1, wz // 4))
        best_conn = -1
        best_conn_d2 = 1 << 60
        best_any = -1
        best_any_d2 = 1 << 60
        for rz in range(max(0, cz - 48), min(ROAD_H - 1, cz + 48) + 1):
            row = rz * ROAD_W
            dz = rz * 4 + 2 - wz
            dz2 = dz * dz
            for rx in range(max(0, cx - 48), min(ROAD_W - 1, cx + 48) + 1):
                idx = row + rx
                if roads[idx] == 0:
                    continue
                dx = rx * 4 + 2 - wx
                d2 = dx * dx + dz2
                if parent[idx] >= 0 and d2 < best_conn_d2:
                    best_conn_d2 = d2
                    best_conn = idx
                if d2 < best_any_d2:
                    best_any_d2 = d2
                    best_any = idx
        if best_conn >= 0:
            return best_conn
        return best_any if best_any >= 0 else cz * ROAD_W + cx

    # Step 2: Phase 1 — seed 10 urban districts onto nearest connected roads and flood along roads
    grid = bytearray(total)
    q.clear()
    for did, hx, hz in FUTIAN_HUBS:
        seed = nearest_road(hx, hz)
        if seed >= 0 and grid[seed] == 0:
            grid[seed] = did
            q.append(seed)
    while q:
        k = q.popleft()
        owner = grid[k]
        kx = k % ROAD_W
        for n in (k - 1, k + 1, k - ROAD_W, k + ROAD_W):
            if 0 <= n < total and abs((n % ROAD_W) - kx) <= 1 and roads[n] != 0 and grid[n] == 0:
                grid[n] = owner
                q.append(n)

    # Step 3: Phase 2 — flood from labeled road tiles into non-road building/park interiors
    for i in range(total):
        if grid[i] != 0:
            q.append(i)
    while q:
        k = q.popleft()
        owner = grid[k]
        kx = k % ROAD_W
        for n in (k - 1, k + 1, k - ROAD_W, k + ROAD_W):
            if 0 <= n < total and abs((n % ROAD_W) - kx) <= 1 and grid[n] == 0:
                grid[n] = owner
                q.append(n)

    # Step 4: Fallback for any isolated corner without road adjacency
    for i in range(total):
        if grid[i] != 0:
            continue
        wx = (i % ROAD_W) * 4 + 2
        wz = (i // ROAD_W) * 4 + 2
        best_id = 1
        best_d2 = 1 << 60
        for did, hx, hz in FUTIAN_HUBS:
            d2 = (wx - hx) * (wx - hx) + (wz - hz) * (wz - hz)
            if d2 < best_d2:
                best_d2 = d2
                best_id = did
        grid[i] = best_id

    return bytes(grid)


def authoritative_futian_district(grid: bytes, wx: int, wz: int) -> int:
    if wz >= 1232:
        return 11 if 220 <= wx <= 760 else 12
    rx = max(0, min(ROAD_W - 1, wx // 4))
    rz = max(0, min(ROAD_H - 1, wz // 4))
    return grid[rz * ROAD_W + rx]


def classify_palette(palette: list[dict]) -> tuple[list[bool], list[bool], list[int]]:
    is_air = []
    is_glass = []
    shade = []
    for entry in palette:
        name = entry.get("Name", "minecraft:air")
        air = name in ("minecraft:air", "minecraft:cave_air", "minecraft:void_air", "minecraft:water")
        is_air.append(air)
        glass = "glass" in name or "cyan_terracotta" in name or "light_blue" in name
        is_glass.append(glass)
        if "white" in name or "quartz" in name or "snow" in name:
            s = 215
        elif "light_gray" in name or "iron" in name or "smooth_stone" in name:
            s = 175
        elif "glass" in name or "cyan" in name:
            s = 148
        elif "gray" in name or "andesite" in name or "stone" in name:
            s = 132
        elif "black" in name or "deepslate" in name or "obsidian" in name or "coal" in name:
            s = 78
        elif "brick" in name or "terracotta" in name or "red" in name or "brown" in name:
            s = 118
        elif "grass" in name or "leaves" in name or "green" in name:
            s = 96
        else:
            s = 145
        shade.append(s)
    return is_air, is_glass, shade


def read_chunk_tops(path: pathlib.Path, is_air: list[bool], is_glass: list[bool], shade: list[int], max_h: int):
    raw = gzip.decompress(path.read_bytes())
    magic = struct.unpack_from(">I", raw, 0)[0]
    if magic != 0x42464331:
        raise ValueError(f"Bad chunk magic in {path}: {magic:#x}")
    pos = 4
    tops = [63] * 256
    top_glass = [False] * 256
    top_shade = [140] * 256
    for col in range(256):
        (runs,) = struct.unpack_from(">H", raw, pos)
        pos += 2
        best_y = 63
        best_id = 0
        for _ in range(runs):
            start, length, bid = struct.unpack_from(">HHH", raw, pos)
            pos += 6
            end_y = start + length - 1
            if bid < len(is_air) and not is_air[bid] and end_y > best_y:
                best_y = end_y
                best_id = bid
        tops[col] = min(max_h - 1, best_y)
        if best_id < len(is_glass):
            top_glass[col] = is_glass[best_id]
            top_shade[col] = shade[best_id]
    return tops, top_glass, top_shade


def bake_futian(repo: pathlib.Path, out_path: pathlib.Path) -> int:
    root = repo / "src/main/resources/data/blacklight/city/futian"
    meta = json.loads((root / "map.json").read_text("utf-8"))
    is_air, is_glass, shade = classify_palette(meta["palette"])
    auth_grid = build_authoritative_futian_grid(repo)
    # Include harbor south extension up to Z=1792 (CVN-78, DDG-79, South Airfield)
    width, depth = 1440, 1792
    gw, gd = width // CELL, depth // CELL
    base_y = 63
    heights = bytearray(gw * gd)
    flags = bytearray(gw * gd)
    shades = bytearray([140] * (gw * gd))

    # Pre-populate authoritative district IDs for every cell (urban + waterfront/harbor)
    for gz in range(gd):
        wz = gz * CELL + 4
        row = gz * gw
        for gx in range(gw):
            wx = gx * CELL + 4
            flags[row + gx] = authoritative_futian_district(auth_grid, wx, wz) & 0x0F

    chunks_x = 1440 // 16
    chunks_z = 1232 // 16
    for cx in range(chunks_x):
        for cz in range(chunks_z):
            f = root / f"{cx}_{cz}.bin.gz"
            if not f.exists():
                continue
            tops, tglass, tshade = read_chunk_tops(f, is_air, is_glass, shade, 320)
            for subx in range(2):
                for subz in range(2):
                    gx = cx * 2 + subx
                    gz = cz * 2 + subz
                    vals = []
                    glass_votes = 0
                    shade_sum = 0
                    for lx in range(subx * 8, subx * 8 + 8):
                        for lz in range(subz * 8, subz * 8 + 8):
                            col = lz * 16 + lx
                            y = tops[col]
                            if y > base_y + 2:
                                vals.append(y)
                                if tglass[col]:
                                    glass_votes += 1
                                shade_sum += tshade[col]
                    idx = gz * gw + gx
                    wx = gx * CELL + 4
                    wz = gz * CELL + 4
                    did = authoritative_futian_district(auth_grid, wx, wz)
                    if len(vals) >= 12:
                        vals.sort()
                        # Use 80th percentile height for crisp rooftop silhouette without tree noise
                        top_y = vals[int(len(vals) * 0.80)]
                        off = max(0, min(255, top_y - base_y))
                        heights[idx] = off
                        fl = did & 0x0F
                        if off >= 62:
                            fl |= 0x10  # rooftop aviation beacon
                        if glass_votes >= len(vals) // 4 or off >= 38:
                            fl |= 0x20  # commercial/highrise window lights
                        flags[idx] = fl
                        shades[idx] = max(55, min(230, shade_sum // len(vals)))
                    else:
                        flags[idx] = did & 0x0F

    # Stamp static Harbor landmarks (CVN-78 Ford, DDG-79 Escort, South Airfield hangars/tower)
    def stamp_box(x0: int, z0: int, x1: int, z1: int, h_off: int, sh: int, beacon: bool = False):
        for wx in range(x0, x1, CELL):
            for wz in range(z0, z1, CELL):
                gx, gz = wx // CELL, wz // CELL
                if 0 <= gx < gw and 0 <= gz < gd:
                    idx = gz * gw + gx
                    if h_off > heights[idx]:
                        heights[idx] = min(255, h_off)
                        did = authoritative_futian_district(auth_grid, gx * CELL + 4, gz * CELL + 4)
                        fl = (did & 0x0F) | 0x40
                        if beacon:
                            fl |= 0x10
                        flags[idx] = fl
                        shades[idx] = sh

    # CVN-78 hull + flight deck (WEST=384, NORTH=1376, LENGTH=337, BEAM=78, DECK=83 => off=20)
    stamp_box(392, 1384, 460, 1704, 20, 136, False)
    # CVN-78 island superstructure (off=48 + mast beacon)
    stamp_box(436, 1568, 462, 1620, 50, 168, True)
    # DDG-79 destroyer hull + superstructure (x=530..550, z=1481..1636)
    stamp_box(530, 1488, 552, 1632, 10, 152, False)
    stamp_box(532, 1524, 548, 1588, 24, 172, True)
    # South Airfield hangars & ATC tower (AIRPORT=640, 1440)
    stamp_box(680, 1520, 704, 1568, 14, 165, False)
    stamp_box(680, 1480, 696, 1496, 24, 180, True)
    # R10 Dual-Use International Airport (x=768..1344, z=1344..1760)
    stamp_box(888, 1368, 1128, 1448, 18, 182, False)  # North glass international passenger terminal
    stamp_box(1148, 1388, 1172, 1412, 46, 196, True)  # 45m Air Traffic Control tower + aviation beacon
    for hx0 in (832, 964, 1096):
        stamp_box(hx0, 1618, hx0 + 92, 1732, 19, 148, False)  # 3 reinforced military airlift hangars
    # R11 Enlarged Futian Civic Stadium (208x168: x=1064..1272, z=920..1088, CX=1168, CZ=1004, RX=98, RZ=78)
    # Stamp ONLY the hollow elliptical grandstand bowl + roof ring (0.65 <= r <= 1.00) and explicitly clear open pitch & outer plaza corners!
    for wz in range(920, 1088, CELL):
        for wx in range(1064, 1272, CELL):
            gx, gz = wx // CELL, wz // CELL
            if 0 <= gx < gw and 0 <= gz < gd:
                cx_w, cz_w = gx * CELL + 4, gz * CELL + 4
                r = math.hypot((cx_w - 1168.0) / 98.0, (cz_w - 1004.0) / 78.0)
                idx = gz * gw + gx
                did = authoritative_futian_district(auth_grid, cx_w, cz_w)
                if r < 0.65:
                    heights[idx] = 0
                    flags[idx] = (did & 0x0F)
                    shades[idx] = 110
                elif r <= 1.00:
                    roof_h = 32 + round(5.0 * math.sin((r - 0.65) / 0.35 * math.pi))
                    heights[idx] = min(255, roof_h)
                    flags[idx] = (did & 0x0F) | 0x40
                    shades[idx] = 192
                else:
                    heights[idx] = 0
                    flags[idx] = (did & 0x0F)
                    shades[idx] = 148
    for px in (1092, 1244):
        for pz in (944, 1064):
            gx, gz = px // CELL, pz // CELL
            if 0 <= gx < gw and 0 <= gz < gd:
                idx = gz * gw + gx
                did = authoritative_futian_district(auth_grid, gx * CELL + 4, gz * CELL + 4)
                heights[idx] = 44
                flags[idx] = (did & 0x0F) | 0x40 | 0x10
                shades[idx] = 218  # 4 towering 44m corner floodlight masts (exact CX±76, CZ±60)
    # R10 South Fortress Bastion (x=104..216, z=1544..1656 — strictly inside x < 220)
    stamp_box(112, 1564, 208, 1576, 10, 128, False)  # 96m concrete curtain wall
    stamp_box(138, 1606, 182, 1638, 16, 146, False)  # 2-story reinforced Command Bunker HQ + helipad
    for sx in (112, 144, 168, 200):
        stamp_box(sx, 1572, sx + 8, 1580, 24, 184, True)  # 4 towering 22m searchlight towers

    buf = bytearray(struct.pack(">IIiiIIII", MAGIC, VERSION, 0, 0, CELL, gw, gd, base_y))
    for i in range(gw * gd):
        buf.append(heights[i])
        buf.append(flags[i])
        buf.append(shades[i])
    compressed = gzip.compress(bytes(buf), compresslevel=9)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_bytes(compressed)
    return len(compressed)


def bake_los_angeles(repo: pathlib.Path, out_path: pathlib.Path) -> int:
    root = repo / "src/main/resources/data/blacklight/city/los_angeles"
    meta = json.loads((root / "map.json").read_text("utf-8"))
    is_air, is_glass, shade = classify_palette(meta["palette"])
    width, depth = int(meta["width"]), int(meta["depth"])
    base_y = 63

    # First decode local block tops/glass/shade across the 922x834 LosAngelesMap grid.
    local_top = [base_y] * (width * depth)
    local_glass = bytearray(width * depth)
    local_shade = bytearray([142] * (width * depth))

    chunks_x = (width + 15) // 16
    chunks_z = (depth + 15) // 16
    for cx in range(chunks_x):
        for cz in range(chunks_z):
            f = root / f"{cx}_{cz}.bin.gz"
            if not f.exists():
                continue
            tops, tglass, tshade = read_chunk_tops(f, is_air, is_glass, shade, int(meta["height"]))
            for lx in range(16):
                wx = cx * 16 + lx
                if wx >= width:
                    continue
                for lz in range(16):
                    wz = cz * 16 + lz
                    if wz >= depth:
                        continue
                    col = lz * 16 + lx
                    idx = wz * width + wx
                    local_top[idx] = tops[col]
                    local_glass[idx] = tglass[col]
                    local_shade[idx] = tshade[col]

    # Resample directly into uniform 8x8 world-space cells matching LosAngelesMap.java (1029 x 835 world blocks).
    la_origin_x = 13129400
    la_origin_z = -1281009
    la_world_w = 1029
    la_world_d = 835
    la_world_base_y = 164
    gw = (la_world_w + CELL - 1) // CELL
    gd = (la_world_d + CELL - 1) // CELL
    heights = bytearray(gw * gd)
    flags = bytearray([1] * (gw * gd))
    shades = bytearray([142] * (gw * gd))

    for gz in range(gd):
        for gx in range(gw):
            vals = []
            glass_votes = 0
            shade_sum = 0
            for dx in range(CELL):
                ox = gx * CELL + dx
                if ox >= la_world_w:
                    continue
                lx = (ox * width) // la_world_w
                for dz in range(CELL):
                    oz = gz * CELL + dz
                    if oz >= la_world_d:
                        continue
                    lz = (oz * depth) // la_world_d
                    lidx = lz * width + lx
                    y = local_top[lidx]
                    if y > base_y + 2:
                        vals.append(y)
                        if local_glass[lidx]:
                            glass_votes += 1
                        shade_sum += local_shade[lidx]
            idx = gz * gw + gx
            if len(vals) >= 12:
                vals.sort()
                top_y = vals[int(len(vals) * 0.80)]
                off = max(0, min(255, top_y - base_y))
                heights[idx] = off
                fl = 1
                if off >= 62:
                    fl |= 0x10
                if glass_votes >= len(vals) // 4 or off >= 38:
                    fl |= 0x20
                flags[idx] = fl
                shades[idx] = max(55, min(230, shade_sum // len(vals)))

    buf = bytearray(struct.pack(">IIiiIIII", MAGIC, VERSION, la_origin_x, la_origin_z, CELL, gw, gd, la_world_base_y))
    for i in range(gw * gd):
        buf.append(heights[i])
        buf.append(flags[i])
        buf.append(shades[i])
    compressed = gzip.compress(bytes(buf), compresslevel=9)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_bytes(compressed)
    return len(compressed)


def main():
    repo = pathlib.Path(__file__).resolve().parent.parent
    out_dir = repo / "src/main/resources/assets/blacklight/city_lod"
    f_bytes = bake_futian(repo, out_dir / "futian_massing.bin.gz")
    la_bytes = bake_los_angeles(repo, out_dir / "los_angeles_massing.bin.gz")
    print(f"Baked City Massing LOD: futian={f_bytes:,} B, los_angeles={la_bytes:,} B, total={f_bytes + la_bytes:,} B")


if __name__ == "__main__":
    main()
