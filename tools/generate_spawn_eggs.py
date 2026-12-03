#!/usr/bin/env python3
"""
Slices and chroma-keys the 4 generated Blacklight 3x3 sprite sheets into crisp,
32x32 quantized Minecraft pixel-art textures + models for all 35 spawn eggs,
and generates build/spawn_egg_contact_sheet.png for visual verification.
"""

from __future__ import annotations

import json
import math
import pathlib
from collections import deque
from PIL import Image, ImageDraw, ImageEnhance

SHEETS: list[tuple[str, list[str | None]]] = [
    (
        "bosses_and_hive.jpg",
        [
            "elizabeth_greene_spawn_egg",
            "greene_spider_spawn_egg",
            "greene_goddess_spawn_egg",
            "goliath_spawn_egg",
            "juggernaut_spawn_egg",
            "supreme_hunter_spawn_egg",
            "blacklight_hydra_spawn_egg",
            "blacklight_hive_spawn_egg",
            "blacklight_hunter_spawn_egg",
        ],
    ),
    (
        "infected_and_evolved.jpg",
        [
            "brawler_spawn_egg",
            "leader_hunter_spawn_egg",
            "blacklight_brute_spawn_egg",
            "blacklight_stalker_spawn_egg",
            "blacklight_spitter_spawn_egg",
            "flyer_spawn_egg",
            "common_infected_spawn_egg",
            "infected_host_spawn_egg",
            "alex_mercer_spawn_egg",
        ],
    ),
    (
        "characters_and_military.jpg",
        [
            "roland_spawn_egg",
            "archer_spawn_egg",
            "galloway_spawn_egg",
            "koenig_spawn_egg",
            "captain_cross_spawn_egg",
            "military_soldier_spawn_egg",
            "military_heavy_spawn_egg",
            "military_team_leader_spawn_egg",
            "military_officer_spawn_egg",
        ],
    ),
    (
        "blackwatch_and_specops.jpg",
        [
            "military_commander_spawn_egg",
            "blackwatch_soldier_spawn_egg",
            "blackwatch_heavy_spawn_egg",
            "blackwatch_team_leader_spawn_egg",
            "blackwatch_officer_spawn_egg",
            "blackwatch_commander_spawn_egg",
            "super_soldier_spawn_egg",
            "recon_uav_spawn_egg",
            None,
        ],
    ),
]


def is_chroma_blue(r: int, g: int, b: int) -> bool:
    return b > 120 and (b - max(r, g)) > 58 and r < 115 and g < 120


def find_grid_cuts(im: Image.Image) -> tuple[list[int], list[int]]:
    w, h = im.size
    px = im.load()

    def fg_col(x: int) -> int:
        return sum(0 if is_chroma_blue(*px[x, y][:3]) else 1 for y in range(h))

    def fg_row(y: int) -> int:
        return sum(0 if is_chroma_blue(*px[x, y][:3]) else 1 for x in range(w))

    x1 = min(range(w // 3 - 45, w // 3 + 46), key=fg_col)
    x2 = min(range((2 * w) // 3 - 45, (2 * w) // 3 + 46), key=fg_col)
    y1 = min(range(h // 3 - 45, h // 3 + 46), key=fg_row)
    y2 = min(range((2 * h) // 3 - 45, (2 * h) // 3 + 46), key=fg_row)
    return [0, x1, x2, w], [0, y1, y2, h]


def remove_blue_chroma(cell: Image.Image) -> Image.Image:
    w, h = cell.size
    src = cell.convert("RGBA")
    px = src.load()

    bg = [[False] * w for _ in range(h)]
    # Seed pure blue background everywhere (captures interior holes between legs/claws/tendrils)
    for y in range(h):
        for x in range(w):
            r, g, b, _ = px[x, y]
            if is_chroma_blue(r, g, b):
                bg[y][x] = True

    # Strip JPEG anti-aliased blue fringe touching background (2 passes)
    for _ in range(2):
        strip: list[tuple[int, int]] = []
        for y in range(h):
            for x in range(w):
                if bg[y][x]:
                    continue
                r, g, b, _ = px[x, y]
                touches_bg = any(
                    0 <= nx < w and 0 <= ny < h and bg[ny][nx]
                    for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1))
                )
                if not touches_bg:
                    continue
                # Dark JPEG anti-alias pixel blended between black outline and #0000FF
                if b - max(r, g) > 22 and max(r, g) < 70:
                    strip.append((x, y))
        for x, y in strip:
            bg[y][x] = True

    # Remove tiny disconnected blue-ish noise specks (< 12 px)
    visited = [[False] * w for _ in range(h)]
    for sy in range(h):
        for sx in range(w):
            if bg[sy][sx] or visited[sy][sx]:
                continue
            comp: list[tuple[int, int]] = []
            q = deque([(sx, sy)])
            visited[sy][sx] = True
            while q:
                cx, cy = q.popleft()
                comp.append((cx, cy))
                for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (1, -1), (-1, 1), (1, 1)):
                    nx, ny = cx + dx, cy + dy
                    if 0 <= nx < w and 0 <= ny < h and not bg[ny][nx] and not visited[ny][nx]:
                        visited[ny][nx] = True
                        q.append((nx, ny))
            if len(comp) < 12:
                avg_b_diff = sum(px[x, y][2] - max(px[x, y][0], px[x, y][1]) for x, y in comp) / len(comp)
                if avg_b_diff > 5:
                    for x, y in comp:
                        bg[y][x] = True

    # Apply transparent alpha and clamp any subtle edge blue spill
    for y in range(h):
        for x in range(w):
            if bg[y][x]:
                px[x, y] = (0, 0, 0, 0)
            else:
                r, g, b, _ = px[x, y]
                touches_bg = any(
                    not (0 <= nx < w and 0 <= ny < h) or bg[ny][nx]
                    for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1))
                )
                if touches_bg and b > max(r, g) + 8 and g < 110 and r < 110:
                    b = min(b, max(r, g))
                px[x, y] = (r, g, b, 255)
    return src


def to_crisp_pixel_32x32(sprite: Image.Image) -> Image.Image:
    bbox = sprite.getbbox()
    if bbox is None:
        raise ValueError("Extracted empty spawn egg sprite")
    cropped = sprite.crop(bbox)
    cw, ch = cropped.size
    target_max = 28
    scale = min(target_max / cw, target_max / ch)
    nw = max(1, int(round(cw * scale)))
    nh = max(1, int(round(ch * scale)))

    # Box-filter downsample for clean 32x32 pixel clusters, un-premultiply edge alpha, then snap binary alpha
    resized = cropped.resize((nw, nh), Image.Resampling.BOX)
    rpx = resized.load()
    opaque_coords: list[tuple[int, int]] = []
    for y in range(nh):
        for x in range(nw):
            r, g, b, a = rpx[x, y]
            if a < 110:
                rpx[x, y] = (0, 0, 0, 0)
            else:
                if a < 255:
                    inv = 255.0 / a
                    r = min(255, int(round(r * inv)))
                    g = min(255, int(round(g * inv)))
                    b = min(255, int(round(b * inv)))
                if a < 245 and b > max(r, g) + 12 and g < 110:
                    b = min(b, max(r, g))
                rpx[x, y] = (r, g, b, 255)
                opaque_coords.append((x, y))

    # Crisp Minecraft pixel-art contrast/saturation boost + 14-color hard palette quantization on opaque pixels only
    if opaque_coords:
        fg_rgb = Image.new("RGB", (len(opaque_coords), 1))
        fg_rgb.putdata([rpx[x, y][:3] for x, y in opaque_coords])
        fg_rgb = ImageEnhance.Contrast(fg_rgb).enhance(1.18)
        fg_rgb = ImageEnhance.Color(fg_rgb).enhance(1.12)
        fg_quant = fg_rgb.quantize(colors=14, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE).convert("RGB")
        qdata = list(fg_quant.getdata())
        for idx, (x, y) in enumerate(opaque_coords):
            qr, qg, qb = qdata[idx]
            rpx[x, y] = (qr, qg, qb, 255)

    out = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    ox = (32 - nw) // 2
    oy = (32 - nh) // 2
    out.paste(resized, (ox, oy))

    # Subtle 1px dark rim ONLY adjacent to bright highlights so light eggs pop without cartoon outlines
    opx = out.load()
    rim_pixels: list[tuple[int, int]] = []
    for y in range(32):
        for x in range(32):
            if opx[x, y][3] != 0:
                continue
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < 32 and 0 <= ny < 32:
                    nr, ng, nb, na = opx[nx, ny]
                    if na == 255 and (0.299 * nr + 0.587 * ng + 0.114 * nb) > 105:
                        rim_pixels.append((x, y))
                        break
    for x, y in rim_pixels:
        opx[x, y] = (20, 20, 24, 255)
    return out


def main() -> None:
    repo = pathlib.Path(__file__).resolve().parents[1]
    sheet_dir = repo / "build/spawn_egg_sheets"
    tex_dir = repo / "src/main/resources/assets/blacklight/textures/item"
    model_dir = repo / "src/main/resources/assets/blacklight/models/item"
    tex_dir.mkdir(parents=True, exist_ok=True)
    model_dir.mkdir(parents=True, exist_ok=True)

    extracted: list[tuple[str, Image.Image]] = []
    for filename, egg_ids in SHEETS:
        sheet_path = sheet_dir / filename
        if not sheet_path.is_file():
            raise FileNotFoundError(f"Missing sprite sheet: {sheet_path}")
        with Image.open(sheet_path) as im:
            im_rgb = im.convert("RGB")
            x_cuts, y_cuts = find_grid_cuts(im_rgb)
            for idx, egg_id in enumerate(egg_ids):
                if egg_id is None:
                    continue
                row = idx // 3
                col = idx % 3
                cell = im_rgb.crop((x_cuts[col], y_cuts[row], x_cuts[col + 1], y_cuts[row + 1]))
                keyed = remove_blue_chroma(cell)
                icon32 = to_crisp_pixel_32x32(keyed)
                icon32.save(tex_dir / f"{egg_id}.png", optimize=True)

                model = {
                    "parent": "minecraft:item/generated",
                    "textures": {
                        "layer0": f"blacklight:item/{egg_id}",
                    },
                }
                (model_dir / f"{egg_id}.json").write_text(json.dumps(model, indent=2) + "\n", encoding="utf-8")
                extracted.append((egg_id, icon32))

    cols = 7
    rows = math.ceil(len(extracted) / cols)
    cell_w, cell_h = 160, 158
    preview = Image.new("RGBA", (cols * cell_w, rows * cell_h), (28, 30, 36, 255))
    draw = ImageDraw.Draw(preview)

    for idx, (egg_id, icon32) in enumerate(extracted):
        c_i = idx % cols
        r_i = idx // cols
        ox = c_i * cell_w
        oy = r_i * cell_h
        slot_x = ox + 16
        slot_y = oy + 8
        draw.rectangle([slot_x - 2, slot_y - 2, slot_x + 129, slot_y + 129], fill=(56, 58, 66, 255), outline=(92, 96, 108, 255))
        scaled = icon32.resize((128, 128), Image.Resampling.NEAREST)
        preview.alpha_composite(scaled, (slot_x, slot_y))
        draw.text((ox + 8, oy + 140), egg_id.replace("_spawn_egg", ""), fill=(230, 232, 238, 255))

    out_preview = repo / "build/spawn_egg_contact_sheet.png"
    preview.save(out_preview, optimize=True)
    print(f"Extracted {len(extracted)} 32x32 pixel spawn egg textures and preview at {out_preview}")


if __name__ == "__main__":
    main()
