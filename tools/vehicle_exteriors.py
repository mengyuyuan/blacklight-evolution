"""Original cosmetic shells in block units. All four use the existing articulated game mounts."""
from copy import deepcopy

def variants(source):
    result = {}
    for name, chassis, fixed, radar in [
        ("howitzer","tank",False,False), ("field_gun","tank",True,False),
        ("air_defence","apc",False,True), ("flak_post","apc",True,True)
    ]:
        base = deepcopy(source["chassis"][chassis])
        loc = {b["name"]:b["pivot"] for b in base["bones"]}
        parts = base["parts"]
        parts[:] = [p for p in parts if
                    (not fixed and (p["bone"]=="body" or "track" in p["bone"] or p["bone"]=="door_rear"))
                    or (p["bone"]=="gun_pitch" and p["name"] in ("main_barrel","main_muzzle","main_barrel_sleeve"))]
        def add(n,bone,mat,box,rot=None):
            p=dict(name=n,bone=bone,material=mat,box=box)
            if rot:p["rotation"]=rot
            parts.append(p)
        ty=loc["turret_yaw"][1]; py=loc["gun_pitch"][1]; pz=loc["gun_pitch"][2]
        if fixed:
            base["bones"]=[b for b in base["bones"] if not b["name"].startswith("track_")]
            add("turntable_foot","body","metal",[-1.04,.16,-1.15,2.08,.30,2.3])
            for x in (-1,1):
                for z in (-1,1):
                    tag=f"{x}_{z}"
                    add("outrigger"+tag,"body","armor_dark",[x*1.05-.17,.24,z*1.13-.73,.34,.32,1.46],[0,34*x*z,0])
                    add("pad"+tag,"body","metal",[x*1.45-.36,.03,z*1.68-.37,.72,.19,.74])
            add("rotating_plinth","body","armor",[-.69,.43,-.71,1.38,ty-.36,1.42])
            add("ring","turret_yaw","metal",[-.89,ty,-.87,1.78,.16,1.74])
        if radar:
            add("cradle","turret_yaw","armor",[-.93,ty+.10,-.84,1.86,.51,1.63])
            for s in (-1,1):
                add("pod"+str(s),"turret_yaw","armor_light",[s*.91-.19,ty+.32,-.57,.38,.48,1.22],[0,0,-8*s])
                for i in range(4):
                    add(f"vent{s}_{i}","turret_yaw","metal",[s*1.09-.04,ty+.4+i*.075,-.48,.08,.045,.94])
            add("mast","turret_yaw","metal",[-.18,ty+.55,-.79,.36,1.04,.3])
            base["bones"].append(dict(name="scanner",parent="turret_yaw",pivot=[0,ty+1.62,-.72]))
            add("scanner_back","scanner","armor_dark",[-.94,ty+1.42,-.83,1.88,.62,.18],[-10,0,0])
            for i in range(9):
                add("scanner_tile"+str(i),"scanner","metal" if i%3==0 else "armor_light",[-.9+i*.205,ty+1.46,-.66,.17,.54,.045],[-10,0,0])
            for s in (-1,1):
                add(f"fairing{s}","gun_pitch","metal",[s*.14-.055,py-.12,pz+.32,.11,.24,.50])
        else:
            length=2.15 if not fixed else 1.25
            add("casemate","turret_yaw","armor",[-1.04,ty+.08,-length,2.08,.64,length+1.15])
            for s in (-1,1):
                add("sloped_cheek"+str(s),"turret_yaw","armor_light",[s*1.03-.12,ty+.26,-length+.12,.24,.67,length+.7],[0,0,-14*s])
            add("mantlet","gun_pitch","armor_dark",[-.47,py-.27,pz-.15,.94,.54,.8])
            add("rear_door","turret_yaw","armor_dark",[-.53,ty+.16,-length-.09,1.06,.53,.1])
            add("roof_hatch","turret_yaw","armor_light",[-.82,ty+.75,-1.02,.72,.12,.74])
            for i in range(5):
                add("rack"+str(i),"turret_yaw","metal",[-.9+i*.44,ty+.24,-length-.22,.075,.54,.09])
            add("rack_rail","turret_yaw","metal",[-.94,ty+.75,-length-.22,1.92,.08,.09])
            if fixed:
                for s in (-1,1):
                    add("crew_deck"+str(s),"body","metal",[s*1.12-.39,.38,-1.8,.78,.12,1.64])
        result[name]=base
    return result
