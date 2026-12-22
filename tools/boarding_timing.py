"""Read animation headers only from a local, extracted P1 directory.

The two releases consume the same small table of frame counts. No source rig,
geometry, animation samples, textures or sounds are exported. The frame counts
are resource lengths at 30 Hz, not durations of game-logic events.
"""
from pathlib import Path
import argparse
import sys
from inspect_prototype_animations import inspect, read_payload


def lengths(path):
    records = inspect(read_payload(path))["animations"]
    return {r["name"].lower(): r for r in records}


def read(directory):
    actors = lengths(directory / "alex.p3d.rz")
    crew = lengths(directory / "Soldier.p3d.rz")

    def count(name, table=actors):
        r = table[name]
        if r["fps"] != 30 or int(r["frames"]) != r["frames"] or not 0 < r["frames"] < 1500:
            raise ValueError(f"unexpected timing metadata for {name}")
        return int(r["frames"])

    def ground(variant):
        return count("alex_loco_tank_" + variant)

    def air(variant):
        return count("alex_heli_bhawk_" + variant)

    if ground("abrams_struggle_first") != ground("abrams_struggle_cam2"):
        raise ValueError("hatch struggle and its camera disagree")
    if air("enter_r") != air("enter_r_cam1"):
        raise ValueError("right entry and its camera disagree")
    for suffix in ("", "_mir"):
        if air("struggle" + suffix) != count("pilot_throw_blackhawk_rcv" + suffix, crew):
            raise ValueError("the operator reaction is not paired with the attacker")
    for side in ("cockpit", "roof", "tail", "wing"):
        if air("grabon_" + side) != air("grabon_" + side + "_mir"):
            raise ValueError(f"check mirrored {side} timing before use")

    return {
        "TANK_FLANK_L": ground("abrams_jump_side_l"),
        "TANK_FLANK_R": ground("abrams_jump_side"),
        "TANK_BOW_L": ground("abrams_jump_l"),
        "TANK_BOW_R": ground("abrams_jump"),
        "TANK_STERN": ground("abrams_jump_rear"),
        "TANK_UNDER": ground("abrams_jump_undercannon"),
        "TANK_STRUGGLE": ground("abrams_struggle_first"),
        "TANK_ENTER": ground("enter"),
        "APC_BOW": ground("bradley_jump_front"),
        "APC_STERN": ground("bradley_jump_rear"),
        "CABIN": air("grabon_cockpit"),
        "BOOM": air("grabon_tail"),
        "SPAR": air("grabon_wing"),
        "ROOF_GRIP": air("grabon_roof"),
        "TO_CABIN": air("trans_cockpit"),
        "OVER_NOSE": air("trans_nose"),
        "OVER_ROOF": air("trans_roof"),
        "OVER_WING": air("trans_wing"),
        "PILOT_PAIR_L": air("struggle"),
        "PILOT_PAIR_R": air("struggle_mir"),
        "PILOT_ENTER_L": air("enter_l"),
        "PILOT_ENTER_R": air("enter_r"),
        "IDLE_CABIN": air("idle_cockpit"),
        "IDLE_SPAR": air("idle_wing"),
        "IDLE_ROOF": air("idle_roof"),
        "IDLE_BOOM": air("idle_tail"),
        "LEAP_CABIN": air("jumpoff_cockpit"),
        "LEAP_SPAR": air("jumpoff_wing"),
        "LEAP_ROOF": air("jumpoff_roof"),
        "LEAP_BOOM": air("jumpoff_tail"),
        "LEAP_NOSE": count("exp_alex_heli_jumpoff_nose"),
    }


def source(values):
    fields = "".join(f"    static final int {k} = {v};\n" for k, v in values.items())
    return """package com.codex.blacklight.military.vehicle;

/** 30 fps resource lengths. Regenerate with tools/boarding_timing.py, never with game assets at runtime. */
final class BoardingFrames {
    private BoardingFrames() {}
""" + fields + "}\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--write", action="store_true", help="refresh the generated Java constants")
    args = parser.parse_args()
    out = Path(__file__).resolve().parents[1] / "src/main/java/com/codex/blacklight/military/vehicle/BoardingFrames.java"
    values = read(args.directory)
    text = source(values)
    if args.write:
        out.write_bytes(text.encode("utf-8"))
    if not out.exists() or out.read_text(encoding="utf-8") != text:
        sys.exit("timing metadata changed, inspect before refreshing")
    print(f"Checked {len(values)} 30 Hz lengths, two operator pairs, two camera lengths and four mirrored grips.")


if __name__ == "__main__":
    main()
