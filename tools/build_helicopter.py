"""Authored Blackwatch transport mesh and UV atlas. No extracted game meshes or textures."""
from pathlib import Path
import json
import math
from PIL import Image

ROOT=Path(__file__).resolve().parents[1]
bones={'body':[0,0,0],'rotor':[0,4.05,0],'tail_rotor':[-.45,2.85,-5.8],
       'door_left':[-1.46,1.15,-.2],'door_right':[1.46,1.15,-.2],
       'cockpit_left':[-1.4,1.4,2.6],'cockpit_right':[1.4,1.4,2.6],
       'gun':[0,.705,4.0],'pod_left':[-1.9,1.4,1.3],'pod_right':[1.9,1.4,1.3],
       'rapid_left':[-2.66,1.4,1.3],'rapid_right':[2.66,1.4,1.3]}
parts=[]
colors={'armor':'#35424E','armor_dark':'#202931','armor_light':'#52616C','edge':'#58676F','dark':'#161E25','glass':'#224857',
        'rubber':'#13171D','metal':'#687985','seat':'#384444','white':'#C8D1D0','red':'#F34831','green':'#48CB99','yellow':'#D19F44',
        'hub':'#404E58','steel':'#839299','marker':'#CAD9DC','hazard':'#E6A638','vent':'#101820'}

def box(name,lo,hi,material='armor',bone='body',rotation=None):
    pivot=bones[bone]
    row={'name':name,'parent':bone,'box':[round((lo[i]-pivot[i])*16,4) for i in range(3)]+[round((hi[i]-lo[i])*16,4) for i in range(3)],'material':material}
    if rotation:row['rotation']=rotation
    parts.append(row)

box('belly',[-1.25,.7,-2.7],[1.25,1.15,2.9])
box('cabin_floor',[-1.45,1.05,-2.4],[1.45,1.25,2.6],'edge')
box('cabin_roof',[-1.48,2.65,-2.55],[1.48,2.9,2.7])
box('rear_bulkhead',[-1.43,1.2,-2.65],[1.43,2.65,-2.35])
box('nose_lower',[-1.25,1.15,2.6],[1.25,1.65,3.65])
box('nose_tip',[-.95,1.45,3.65],[.95,1.75,3.8],'dark')
box('instrument_panel',[-1.12,1.8,2.48],[1.12,2.05,2.82],'dark')
for side in (-1,1):
    x0,x1=(.05,1.3) if side>0 else (-1.3,-.05)
    box(f'windshield_{side}',[x0,1.85,2.8],[x1,2.61,2.88],'glass',rotation={'axis':'x','degrees':-22.5,'origin':[0,2.3,2.8]})
    box(f'nose_shoulder_{side}',[x0,1.65,2.6],[x1,1.9,3.35])
    box(f'windshield_pillar_{side}',[side*1.3-.06,1.7,2.6],[side*1.3+.06,2.7,2.92],'edge')
    cockpit='cockpit_left' if side<0 else 'cockpit_right'
    box(f'cockpit_side_glass_{side}',[side*1.4-.04,1.9,1.25],[side*1.4+.04,2.62,2.6],'glass',cockpit)
    box(f'cockpit_door_lower_{side}',[side*1.4-.07,1.2,1.15],[side*1.4+.07,1.9,2.6],bone=cockpit)
    box(f'cockpit_door_handle_{side}',[side*1.5-.04,1.75,1.4],[side*1.5+.04,1.85,1.72],'metal',cockpit)
    box(f'cabin_rear_side_{side}',[side*1.42-.07,1.2,-2.4],[side*1.42+.07,2.65,-1.85])
    box(f'door_front_pillar_{side}',[side*1.43-.07,1.2,.95],[side*1.43+.07,2.7,1.15],'edge')
    box(f'door_track_{side}',[side*1.5-.05,2.64,-2.45],[side*1.5+.05,2.78,1.12],'metal')
    bone='door_left' if side<0 else 'door_right'
    box(f'sliding_door_lower_{side}',[side*1.46-.06,1.2,-1.82],[side*1.46+.06,1.95,.94],bone=bone)
    box(f'sliding_door_window_{side}',[side*1.46-.04,1.95,-1.65],[side*1.46+.04,2.52,.7],'glass',bone)
    for z in (-1.82,.7):box(f'door_frame_{side}_{z}',[side*1.46-.07,1.95,z],[side*1.46+.07,2.65,z+.16],'edge',bone)
    box(f'sliding_door_handle_{side}',[side*1.56-.04,1.73,.55],[side*1.56+.04,1.85,.82],'white',bone)
    box(f'engine_nacelle_{side}',[side*.72-.42,2.9,-1.25],[side*.72+.42,3.45,1.55])
    box(f'engine_intake_{side}',[side*.72-.36,3.0,1.55],[side*.72+.36,3.35,1.75],'dark')
    for j in range(4):box(f'intake_grille_{side}_{j}',[side*.72-.29+j*.17,3.02,1.75],[side*.72-.25+j*.17,3.33,1.79],'edge')
    box(f'engine_exhaust_{side}',[side*.72-.32,3.0,-1.65],[side*.72+.32,3.33,-1.22],'metal')
    box(f'exhaust_bore_{side}',[side*.72-.25,3.05,-1.7],[side*.72+.25,3.28,-1.64],'dark')
    box(f'landing_strut_{side}',[side*1.15-.1,.35,-1.9],[side*1.15+.1,1.2,-1.67],'metal')
    box(f'landing_axle_{side}',[min(side*1.15,side*1.58),.38,-1.92],[max(side*1.15,side*1.58),.55,-1.66],'metal')
    # Tie the visible step into the belly at both ends.
    for j,z in enumerate((-1.53,.73)):
        box(f'step_bracket_{side}_{j}',[min(side*1.17,side*1.6),.79,z],
            [max(side*1.17,side*1.6),.88,z+.09],'dark')
    for j,z in enumerate((1.32,2.32)):
        box(f'canopy_hinge_{side}_{j}',[side*1.45-.055,1.82,z],[side*1.45+.055,1.99,z+.14],'edge',cockpit)
    box(f'wheel_fairing_{side}',[side*1.1-.20,.90,-2.08],[side*1.1+.20,1.22,-1.54])
    box(f'nacelle_shoulder_{side}',[side*.72-.47,2.86,-1.32],[side*.72+.47,3.10,1.37],'edge')
    box(f'cabin_step_{side}',[side*1.6-.08,.75,-1.7],[side*1.6+.08,.9,.9],'metal')
    for j,z in enumerate((-.55,-1.55)):
        box(f'troop_seat_{side}_{j}',[side*.8-.4,1.15,z-.3],[side*.8+.4,1.35,z+.3],'seat')
        box(f'troop_seat_back_{side}_{j}',[side*1.08-.15,1.35,z-.3],[side*1.08+.15,2,z+.3],'seat')
    box(f'pilot_seat_{side}',[side*.65-.4,1.15,1.65],[side*.65+.4,1.35,2.3],'seat')
    box(f'pilot_back_{side}',[side*.65-.4,1.35,1.6],[side*.65+.4,2.25,1.8],'seat')
    box(f'nav_lamp_{side}',[side*1.55-.06,2.5,-2.3],[side*1.55+.06,2.65,-2.08],'red' if side<0 else 'green')
    box(f'unit_stripe_{side}',[side*1.5-.025,1.4,-2.27],[side*1.5+.025,2.3,-2.12],'white')
box('windshield_center',[-.065,1.8,2.77],[.065,2.67,2.95],'edge',rotation={'axis':'x','degrees':-22.5,'origin':[0,2.3,2.8]})
box('cockpit_brow',[-1.4,2.57,2.55],[1.4,2.73,2.83],'edge')
box('main_transmission',[-.48,3.05,-.3],[.48,3.7,.5],'dark')
box('rotor_mast',[-.12,3.55,-.12],[.12,4.05,.12],'metal')
box('main_hub',[-.45,3.95,-.45],[.45,4.2,.45],'edge','rotor')
for i in range(4):
    angle=i*90
    box(f'rotor_blade_{i}',[.35,4.01,-.17],[5.55,4.09,.22],'armor_dark','rotor',{'axis':'y','degrees':angle})
    box(f'rotor_tip_{i}',[5.55,4.01,-.17],[6.05,4.09,.22],'hub','rotor',{'axis':'y','degrees':angle})
    box(f'rotor_pitch_link_{i}',[.15,3.9,-.08],[.85,4.01,.08],'metal','rotor',{'axis':'y','degrees':angle})
for i in range(4):
    radius=.62-i*.11;z=-2.55-i*.8
    box(f'tail_boom_{i}',[-radius,1.65+i*.18,z-.8],[radius,2.65+i*.08,z])
box('tail_root_shoulder',[-.91,1.68,-2.98],[.91,2.67,-2.46])
box('tail_root_crown',[-.66,2.64,-2.89],[.66,2.79,-2.48],'edge')
box('fin_root',[-.25,2.43,-5.98],[.25,2.83,-5.31])
box('mast_flange',[-.29,3.65,-.24],[.29,3.76,.24],'edge')
box('tail_fin',[-.13,2.1,-6.25],[.13,3.72,-5.65])
box('tailplane',[-1.4,2.1,-5.7],[1.4,2.23,-5.05],'edge')
box('tail_rotor_hub',[-.6,2.71,-5.94],[-.25,2.99,-5.66],'metal','tail_rotor')
for i in range(4):
    box(f'tail_rotor_blade_{i}',[-.48,2.88,-5.9],[-.4,3.85,-5.72],'dark','tail_rotor',{'axis':'x','degrees':i*90})
box('front_gear_strut',[-.09,.35,2.25],[.09,1.15,2.46],'metal')
box('searchlight_body',[-.32,1.03,3.3],[.32,1.42,3.66],'dark')
box('searchlight_lens',[-.24,1.08,3.66],[.24,1.36,3.7],'white')
box('roof_beacon',[-.1,2.9,-2.3],[.1,3.1,-2.1],'red')
box('nose_sensor',[-.2,1.75,3.45],[.2,2.0,3.72],'dark')

# The cradle hangs below the searchlight. Keep the pivot just forward of
# the bracket and the drum free of the socket at full traverse and recoil.
box('chin_gun_mount',[-.28,.764,3.476],[.28,1.064,3.906],'edge')
def chin(name,lo,hi,material):
    offset=bones['gun']
    box(name,[x+d for x,d in zip(lo,offset)],[x+d for x,d in zip(hi,offset)],material,'gun')

chin('gun_receiver',[-.19,-.19,-.129],[.19,.19,.321],'dark')
for i in range(6):
    angle=i*math.pi/3;x=math.cos(angle)*.105;y=math.sin(angle)*.105
    chin(f'gun_barrel_{i}',[x-.035,y-.035,.3],[x+.035,y+.035,1.2],'metal')
chin('gun_forward_collar',[-.16,-.16,.9],[.16,.16,1.01],'dark')
# Source TOD attaches inner Hellfire racks and outboard rapid pods separately.
# Preserve the authored transport hull; retain the original D1/D2 lateral ratio.
# Detail remains authored geometry, not extracted original mesh/texture data.
hellfire_slots=[(.162815,.134876,.010615),(.162933,-.134876,-.010615),(-.162933,-.134876,-.010615),(-.162933,.134876,.010615)]
for side in (-1,1):
    x=side*1.9;bone='pod_left' if side<0 else 'pod_right'
    box(f'wing_spar_{side}',[min(side*1.35,side*2.86),1.68,.6],[max(side*1.35,side*2.86),1.79,1.8],'edge')
    box(f'inner_pylon_{side}',[x-.09,1.46,1.12],[x+.09,1.74,1.48],'dark',bone)
    for dx in (-.095,.095):
        box(f'rack_rail_{side}_{dx}',[x+dx-.028,1.40,.67],[x+dx+.028,1.47,1.93],'metal',bone)
    for z in (.88,1.72):box(f'rack_crossbeam_{side}_{z}',[x-.2,1.30,z-.035],[x+.2,1.50,z+.035],'edge',bone)
    for slot,(dx,dy,dz) in enumerate(hellfire_slots):
        xx=x+dx;yy=1.4+dy;zz=1.3+dz;missile=f'hellfire_{side}_{slot}';bones[missile]=[xx,yy,zz]
        # Stepped pixel hull, cap and fins fit the rack's free space.
        box(missile+'_body',[xx-.055,yy-.055,zz-.70],[xx+.055,yy+.055,zz+.48],'armor',missile)
        for i,(begin,end,radius) in enumerate(((.48,.58,.048),(.58,.66,.036),(.66,.70,.02))):
            box(missile+f'_nose_{i}',[xx-radius,yy-radius,zz+begin],[xx+radius,yy+radius,zz+end],'dark',missile)
        box(missile+'_band',[xx-.057,yy-.057,zz+.25],[xx+.057,yy+.057,zz+.29],'yellow',missile)
        box(missile+'_nozzle',[xx-.044,yy-.044,zz-.706],[xx+.044,yy+.044,zz-.681],'dark',missile)
        box(missile+'_tail_horizontal',[xx-.12,yy-.012,zz-.63],[xx+.12,yy+.012,zz-.40],'edge',missile)
        box(missile+'_tail_vertical',[xx-.012,yy-.15,zz-.63],[xx+.012,yy+.15,zz-.40],'edge',missile)
        for z in (-.3,.13):box(missile+f'_clip_{z}',[xx-.062,yy+.052,zz+z-.03],[xx+.062,yy+.10,zz+z+.03],'metal',missile)
    px=side*2.66;pod='rapid_left' if side<0 else 'rapid_right'
    box(f'rapid_pylon_{side}',[px-.08,1.52,1.1],[px+.08,1.75,1.5],'dark',pod)
    box(f'rapid_core_{side}',[px-.17,1.23,.552],[px+.17,1.57,2.048],'armor',pod)
    for k in range(8):
        box(f'rapid_shell_{side}_{k}',[px-.078,1.575,.552],[px+.078,1.602,2.048],'edge',pod,{'axis':'z','degrees':k*45,'origin':[0,0,0]})
    box(f'rapid_front_recess_{side}',[px-.155,1.245,2.049],[px+.155,1.555,2.06],'dark',pod)
    # Authored honeycomb face; original pod identity/bounds are verified, this
    # cuboid port tessellation is not claimed to reproduce the original topology.
    n=0
    for row in range(-2,3):
        count=5-abs(row)
        for col in range(count):
            tx=px+(col-(count-1)/2)*.06;ty=1.4+row*.052
            box(f'rapid_port_lip_{side}_{n}',[tx-.026,ty-.026,2.057],[tx+.026,ty+.026,2.079],'metal',pod)
            box(f'rapid_port_dark_{side}_{n}',[tx-.018,ty-.018,2.079],[tx+.018,ty+.018,2.082],'dark',pod);n+=1

# Tubular, staggered main undercarriage. Gear pivots are at the axle, so
# rolling the wheels and stroking the oleos never shifts the cabin or gun.
for side in (-1, 0, 1):
    front = side == 0
    x, y, z = (0,.35,2.325) if front else (side*1.48,.425,-1.79)
    width = .24 if front else .326
    bone = 'gear_nose' if front else 'gear_port' if side < 0 else 'gear_starboard'
    bones[bone] = [x,y,z]
    for j in range(4):
        w = width-j*.004
        box(bone+f'_tire_{j}', [x-w/2,y-y,z-y*.4142], [x+w/2,y+y,z+y*.4142],
            'rubber',bone,{'axis':'x','degrees':45*j})
    for j in (0,1):
        r = .187 if front else .226
        l = width/2+.024-.003*j
        box(bone+f'_rim_{j}',[x-l,y-r,z-r*.42],[x+l,y+r,z+r*.42],
            'hub',bone,{'axis':'x','degrees':45*j})
        box(bone+f'_rim_side_{j}',[x-l+.009,y-r*.42,z-r],[x+l-.009,y+r*.42,z+r],
            'hub',bone,{'axis':'x','degrees':45*j})
    box(bone+'_cap',[x-width/2-.041,y-.082,z-.082],[x+width/2+.041,y+.082,z+.082],'metal',bone)
    box(bone+'_stop',[x-width/2-.035,y+.09,z-.029],[x+width/2+.035,y+.16,z+.029],'steel',bone)

box('front_gear_fork',[-.179,.279,2.257],[.179,.792,2.39],'hub')
box('front_gear_collar',[-.144,.654,2.196],[.144,.841,2.534],'armor_dark')
box('radar_well',[-.411,1.636,3.272],[.411,1.946,3.692],'hub')
box('radar_hood',[-.325,1.945,3.35],[.325,2.036,3.722],'armor')
box('radar_optic',[-.13,1.806,3.714],[.13,1.929,3.767],'glass')
box('nose_ridge',[-.88,1.55,3.636],[.88,1.679,3.837],'hub')
box('chin_turret_base',[-.452,.93,3.15],[.452,1.168,3.662],'metal')
chin('gun_block',[-.243,-.23,.087],[.243,.23,.27],'armor')
chin('gun_band',[-.172,-.172,.545],[.172,.172,.661],'hub')
chin('gun_flange',[-.165,-.165,1.036],[.165,.165,1.089],'steel')
box('radar_mast',[-.155,2.88,1.245],[.155,3.238,1.517],'armor_dark')
box('mast_head',[-.234,3.175,1.158],[.234,3.306,1.562],'edge')
for side in (-1,1):
    def panel(name, cx, y, z, w, h, d, material='armor', bone='body', axis='x', angle=0):
        x = side*cx
        center = [x,y+h/2,z+d/2]
        if angle:
            r = {'axis':axis, 'degrees':angle, 'origin':[round(q-p,5) for q,p in zip(center,bones[bone])]}
        else:
            r = None
        box(str(side)+'_'+name,[x-w/2,y,z],[x+w/2,y+h,z+d],material,bone,r)

    door = 'door_left' if side<0 else 'door_right'
    cockpit = 'cockpit_left' if side<0 else 'cockpit_right'
    panel('nose_bevel',1.208,1.259,2.61,.438,.465,1.032,'armor','body','y',side*-22.5)
    panel('nose_chine',.988,1.631,2.804,.424,.248,.839,'armor_light','body','x',22.5)
    panel('cheek_optics',.893,1.397,3.606,.302,.152,.165,'glass')
    panel('canopy_lintel',1.391,2.499,1.152,.177,.201,1.681,'armor_dark',cockpit)
    panel('canopy_strip',1.446,1.81,1.744,.103,.113,.852,'hub',cockpit)
    panel('canopy_pillar',1.442,1.91,2.263,.086,.692,.072,'armor_dark',cockpit,'x',-22.5)
    panel('canopy_sill',1.442,1.227,1.25,.104,.125,1.308,'edge',cockpit)
    panel('cowl',1.244,2.625,-1.818,.671,.334,3.748,'armor','body','z',-side*22.5)
    panel('door_sill',1.483,1.204,-1.799,.117,.126,2.727,'hub',door)
    panel('door_mullion',1.475,1.929,-.489,.14,.679,.094,'edge',door)
    panel('door_brow',1.488,2.475,-1.812,.115,.153,2.733,'armor',door)
    panel('door_gusset',1.533,1.372,-1.65,.062,.478,.417,'armor_dark',door)
    panel('unit_plate',1.537,1.355,-1.139,.064,.525,.957,'armor',door)
    panel('belly_chine',1.289,.805,-1.993,.374,.359,4.312,'armor_dark','body','z',side*-22.5)
    panel('oleo',1.156,.456,-1.93,.268,.428,.258,'hub')
    panel('drag_brace',1.137,.412,-1.778,.115,.711,.154,'steel','body','x',45)
    panel('fuel_fairing',1.218,1.26,-2.788,.533,1.075,.517,'armor_dark','body','x',-22.5)
    panel('exhaust_shield',.865,3.131,-1.805,.803,.339,.772,'armor_light','body','x',-22.5)
    panel('exhaust_nozzle',.727,2.994,-1.844,.612,.367,.308,'metal')
    panel('exhaust_recess',.727,3.041,-1.861,.49,.246,.038,'vent')
    panel('turbine_cap',.741,3.349,-1.033,.669,.193,2.359,'armor_light')
    panel('compressor_lip',.726,3.336,1.325,.844,.162,.477,'hub')
    panel('cowling_access',1.154,3.044,-.699,.095,.329,1.747,'armor_dark')
    for j in range(5):
        panel('turbine_slit_'+str(j),1.199,3.056,-.594+j*.209,.084,.284,.086,'steel','body','x',22.5)
    panel('spar_cap',2.165,1.729,.668,1.154,.151,.281,'armor')
    panel('spar_fence',2.819,1.636,.569,.097,.26,1.26,'armor_dark')
    panel('wing_lamp',2.835,1.765,1.694,.117,.101,.16,'red' if side<0 else 'green')
    panel('tail_rail',.383,2.279,-5.235,.126,.203,1.943,'armor_dark')
    panel('tail_stripe',.442,2.271,-4.463,.072,.406,.628,'hub')
    panel('tailplane_tip',1.342,2.019,-5.806,.141,.337,.907,'armor','body','x',-22.5)
    panel('tailplane_lamp',1.344,2.241,-5.886,.15,.104,.183,'red' if side<0 else 'green')
box('rear_spine',[-.23,2.581,-4.917],[.23,2.828,-2.593],'hub')
box('trailing_fin',[-.112,2.742,-6.433],[.112,3.776,-5.905],'armor',
    rotation={'axis':'x','degrees':-22.5,'origin':[0,3.15,-6.14]})
box('tail_cap',[-.152,3.65,-6.509],[.152,3.787,-5.834],'hub')
box('tail_beacon',[-.089,3.784,-6.228],[.089,3.926,-6.034],'red')
box('rotor_swash',[-.376,3.752,-.376],[.376,3.861,.376],'hub','rotor')
box('rotor_crown',[-.261,4.189,-.261],[.261,4.283,.261],'armor_dark','rotor')
for i in range(4):
    r={'axis':'y','degrees':i*90}
    box(f'blade_grip_{i}',[.328,3.948,-.212],[1.021,4.146,.222],'hub','rotor',r)
    box(f'blade_spar_{i}',[1.009,4.043,-.193],[5.471,4.094,-.131],'steel','rotor',r)
    box(f'blade_mark_{i}',[5.239,4.006,-.175],[5.411,4.103,.228],'hazard','rotor',r)
    box(f'blade_pin_{i}',[.62,3.941,-.104],[.8,4.201,.104],'steel','rotor',r)
    box(f'blade_link_{i}',[.276,3.786,-.081],[.369,4.015,.081],'metal','rotor',r)
    box(f'tail_rotor_tip_{i}',[-.49,3.692,-5.91],[-.39,3.855,-5.702],'hazard','tail_rotor',
        {'axis':'x','degrees':i*90})

# Use the real fractional MC net, not a six-face layout rounded to whole blocks.
# The shared workshop palette keeps the same glass, dark steel and unit markings.
import hashlib
from vehicle_finishes import cube_faces, finish
pixels=bytearray(b'\x14\x20\x28'*(1024*1024))
x=y=2
row_h=0
for part in sorted(parts,key=lambda p:-(p['box'][4]+p['box'][5])):
    w,h,d=part['box'][3:]
    uw,uh=math.ceil(2*w+2*d),math.ceil(h+d)
    if x+uw+2>1024:x=2;y+=row_h+3;row_h=0
    if y+uh+2>1024:raise ValueError('Helicopter atlas overflow')
    part['uv']=[x,y]
    seed=int(hashlib.sha256(part['name'].encode('ascii')).hexdigest()[:4],16)
    finish(pixels,1024,cube_faces(w,h,d,x,y),colors,'blackwatch','air',part['name'],part['material'],seed)
    x+=uw+3;row_h=max(row_h,uh)
# The two fixed handholds sit outside the sweep of the chin gun. Reuse matching
# stock tube and bracket UVs so existing texture packs still line up exactly.
def fitting(name, stock, centre, degrees=0):
    ref=next(p for p in parts if p['name']==stock)
    half=[n/32 for n in ref['box'][3:]]
    rotation={'axis':'y','degrees':degrees,'origin':centre} if degrees else None
    box(name,[x-r for x,r in zip(centre,half)],[x+r for x,r in zip(centre,half)],ref['material'],'body',rotation)
    parts[-1]['uv']=ref['uv']

for side in (-1,1):
    fitting(f'nose_handhold_{side}','rotor_pitch_link_0',[side*1.25,1.66,3.775],side*45)
    fitting(f'nose_inner_bracket_{side}','rapid_pylon_-1',[side*1.067,1.566,3.759])
    fitting(f'nose_outer_bracket_{side}','rapid_pylon_-1',[side*1.433,1.566,3.393])
image=Image.frombytes('RGB',(1024,1024),bytes(pixels))
model={'schemaVersion':1,'textureWidth':1024,'textureHeight':1024,'bones':bones,'parts':parts}
for root in (ROOT,):
    asset=root/'src/main/resources/assets/blacklight';(asset/'military').mkdir(parents=True,exist_ok=True)
    (asset/'military/helicopter-model.json').write_bytes((json.dumps(model,indent=2)+'\n').encode('utf8'))
    image.save(asset/'textures/entity/blackwatch_helicopter.png')
