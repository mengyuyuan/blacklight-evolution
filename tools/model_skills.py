"""Build Blacklight's original modelled UI miniatures in a headless Blender 4.2+.
blender -b --factory-startup --python-exit-code 1 -P model_skills.py -- --out build/icons
The unit is 1/100 of a tile. Each collectible has its own collection.
"""
from pathlib import Path
from math import pi,cos,sin,radians
import argparse,json,sys
import bpy,bmesh
from mathutils import Vector, Matrix, Euler

sc=bpy.context.scene
mats={}
sets={}
V=Vector
def setup():
    # Headless factory session, only the default datablocks exist.
    for obj in list(sc.objects):
        bpy.data.objects.remove(obj,do_unlink=True)
    sc.render.engine='CYCLES'
    sc.render.threads_mode='FIXED'
    sc.render.threads=6
    sc.cycles.max_bounces=3
    sc.cycles.diffuse_bounces=1
    sc.cycles.glossy_bounces=2
    sc.cycles.use_denoising=True
    sc.cycles.use_adaptive_sampling=True
    sc.cycles.seed=510
    sc.render.film_transparent=True
    sc.render.resolution_percentage=100
    sc.render.image_settings.file_format='PNG'
    sc.render.image_settings.color_mode='RGBA'
    sc.view_settings.view_transform='AgX'
    sc.view_settings.look='AgX - Medium High Contrast'
    sc.view_settings.exposure=-0.04
    sc.world.use_nodes=True
    bg=sc.world.node_tree.nodes.get('Background')
    bg.inputs['Color'].default_value=(.37,.405,.49,1)
    bg.inputs['Strength'].default_value=.56
    data=bpy.data.cameras.new('Badge orthographic')
    data.type='ORTHO'
    data.clip_end=3000
    cam=bpy.data.objects.new('Badge camera',data)
    sc.collection.objects.link(cam)
    sc.camera=cam
    cam.location=(0,0,600)
    for name,color,rough,metal,glow in [
        ('chitin',(0.039,0.041,0.065),.32,.52,0),
        ('basalt',(.012,.009,.018),.43,.18,0),
        ('steel',(.188,.191,.246),.31,.55,0),
        ('ivory',(.88,.745,.54),.34,.29,0),
        ('bone',(.98,.9,.72),.26,.24,.1),
        ('sinew',(.41,.018,.025),.37,.16,.08),
        ('muscle',(.61,.019,.021),.37,.18,.04),
        ('tendon',(.96,.119,.047),.3,.15,.38),
        ('vein',(.97,.017,.006),.33,.16,.95),
        ('edge',(.68,.724,.761),.23,.69,.12),
        ('gold',(.94,.47,.15),.26,.5,.33),
        ('cold',(.054,.76,.92),.31,.19,1.15),
        ('ice',(.034,.32,.68),.24,.48,.13),
        ('marrow',(.24,.095,.081),.34,.22,0),
        ('grip',(.085,.049,.047),.5,.16,0)]:
        m=bpy.data.materials.new(name)
        m.use_nodes=True
        m.diffuse_color=(*color,1)
        node=m.node_tree.nodes.get('Principled BSDF')
        for key,val in [('Base Color',(*color,1)),('Roughness',rough),('Metallic',metal),('Emission Color',(*color,1)),('Emission Strength',glow)]:
            node.inputs[key].default_value=val
        if name not in ('cold','vein','tendon'):
            # Project the same coarse, square pigment scale across each block.
            n=m.node_tree.nodes
            link=m.node_tree.links.new
            tex=n.new('ShaderNodeTexCoord')
            scale=n.new('ShaderNodeVectorMath')
            scale.operation='SCALE'
            scale.inputs['Scale'].default_value=.245
            cells=n.new('ShaderNodeVectorMath')
            cells.operation='FLOOR'
            noise=n.new('ShaderNodeTexWhiteNoise')
            ramp=n.new('ShaderNodeValToRGB')
            ramp.color_ramp.interpolation='CONSTANT'
            ramp.color_ramp.elements[1].position=.81
            ramp.color_ramp.elements[1].color=(*(v*1.25 for v in color),1)
            ramp.color_ramp.elements[0].color=(*(v*.57 for v in color),1)
            ramp.color_ramp.elements.new(.20).color=(*color,1)
            link(tex.outputs['Object'],scale.inputs[0])
            link(scale.outputs[0],cells.inputs[0])
            link(cells.outputs[0],noise.inputs['Vector'])
            link(noise.outputs[0],ramp.inputs[0])
            link(ramp.outputs[0],node.inputs['Base Color'])
        mats[name]=m
    def sun(name,pos,color,energy,soft):
        ld=bpy.data.lights.new(name,'SUN')
        ld.energy=energy
        ld.color=color
        ld.angle=radians(soft)
        ob=bpy.data.objects.new(name,ld)
        ob.location=pos
        ob.rotation_euler=(-V(pos)).to_track_quat('-Z','Y').to_euler()
        sc.collection.objects.link(ob)
    sun('Softbox',(-38,42,55),(1,.86,.70),4.3,32)
    sun('Ivory rim',(8,81,-26),(1,.95,.88),6.8,29)
    sun('Glacial',(50,-10,12),(.51,.69,1),2.7,25)
    sun('Carmine',(-46,-56,-14),(1,.09,.025),10.5,35)

def group(key):
    global collection
    collection=bpy.data.collections.new(key)
    sc.collection.children.link(collection)
    sets[key]=collection

def mesh(name,verts,faces,paint,bevel=0,smooth=False,colors=None):
    me=bpy.data.meshes.new(name)
    me.from_pydata(verts,[],faces)
    me.validate()
    me.update()
    ob=bpy.data.objects.new(name,me)
    collection.objects.link(ob)
    palette=[paint]
    if colors:
        for c in colors:
            if c not in palette:palette.append(c)
    for c in palette:me.materials.append(mats[c])
    if colors:
        for poly,c in zip(me.polygons,colors):poly.material_index=palette.index(c)
    for face in me.polygons:face.use_smooth=smooth
    if bevel>0:
        b=ob.modifiers.new('Honed borders','BEVEL')
        b.segments=2
        b.width=bevel
        b.limit_method='ANGLE'
        b.angle_limit=radians(28)
        b.harden_normals=True
        b.use_clamp_overlap=True
    return ob

def rotation(ang):
    return Euler(tuple(radians(a) for a in ang),'XYZ').to_matrix()

def transform(items,pos=(0,0,0),angle=(0,0,0),scale=1):
    mo=rotation(angle)
    for ob in items:
        ob.data.transform(Matrix.Translation(V(pos))@mo.to_4x4()@Matrix.Scale(scale,4))
        ob.data.update()

def component(fn,pos=(0,0,0),angle=(0,0,0),scale=1):
    n=len(collection.objects)
    fn()
    transform(list(collection.objects)[n:],pos,angle,scale)

def cube(pos,size,paint,a=(0,0,0),b=1.0,name='Facet'):
    mat=rotation(a)
    verts=[V(pos)+mat@V((u*size[0]*.5,v*size[1]*.5,w*size[2]*.5)) for w in (-1,1)for u,v in [(-1,-1),(1,-1),(1,1),(-1,1)]]
    return mesh(name,verts,[[3,2,1,0],[4,5,6,7]]+[[i,(i+1)%4,4+(i+1)%4,4+i]for i in range(4)],paint,b)

def tube(nodes,paint,facets=9,depth=1,smooth=False,band=None,name='Tendon',angle=0):
    pts=[V(it[:3]) for it in nodes]
    verts=[]
    prev=None
    for i,p in enumerate(pts):
        u=(pts[min(i+1,len(pts)-1)]-pts[max(i-1,0)]).normalized()
        if prev is None:
            prev=V((0,0,1)) if abs(u.z)<.94 else V((0,1,0))
        side=u.cross(prev).normalized()
        up=side.cross(u).normalized()
        prev=up
        assert side.length>.8
        r=nodes[i][3]
        rz=nodes[i][4] if len(nodes[i])>4 else r*depth
        for j in range(facets):
            a=2*pi*(j+angle)/facets
            verts.append(p+r*cos(a)*side-rz*sin(a)*up)
    offset=(len(nodes)-1)*facets
    faces=[list(range(facets-1,-1,-1)),list(range(offset,offset+facets))]
    colors=[paint,paint]
    for i in range(len(pts)-1):
        for j in range(facets):
            a=facets*i+j
            b=facets*i+(j+1)%facets
            faces.append([a,b,b+facets,a+facets])
            colors.append(band.get(j,paint) if band else paint)
    return mesh(name,verts,faces,paint,smooth=smooth,colors=colors)

def bladepath(path,paint='ivory',dark='steel',edge='bone',depth=.47):
    return tube(path,paint,6,depth,band={0:dark,1:'chitin',2:dark,3:edge,4:paint,5:dark},angle=.5,name='Cutting planes')


# Block-built hero poses. All positions are local, from the knuckle outward.
def block(x,y,z,w,h,d,mat,turn=0,lean=0,pitch=0,b=.45,name='Voxel'):
    return cube((x,y,z),(w,h,d),mat,(pitch,lean,turn),b,name)

def knuckles(heavy=False):
    # Inside of a closed fist. The thumb crosses the folded index and middle fingers.
    block(0,0,-3,42,39,23,'grip',b=2)
    block(-2,-19,-4,33,15,22,'chitin',b=1.2)
    for i,(x,y) in enumerate([(-17,7),(-6,10),(5,10),(16,7)]):
        block(x,y,5,10,24,14,'steel' if heavy else 'ivory',lean=3*i-5,pitch=-9,b=.9,name='Knuckle')
        block(x,y+6,9,9.6,10,10,'bone' if not heavy else 'edge',pitch=8,b=.65,name='Ridge')
        block(x,y-8,9,9.4,11,11,'grip' if not heavy else 'chitin',pitch=3,b=.7,name='Folded digit')
    block(-16,-9,11,16,24,13,'steel',-22,pitch=-13,b=.9,name='Thumb base')
    block(-7,-3,18,26,11,9,'ivory',20,3,b=.8,name='Thumb')
    block(4,1,18,10,11.4,9.4,'bone',16,b=.74,name='Thumb tip')
    block(-6,-13,10,22,5,5,'sinew',19)
    block(13,-14,8,10,12,8,'grip',-6)
def naked():
    block(-3,-34,-4,32,29,25,'chitin',lean=-8,b=1.1)
    block(-3,-28,-3,37,11,29,'steel',lean=-7,b=.9)
    block(-8,-39,9,12,18,5,'grip',turn=-7)
    block(4,-38,10,7,17,5,'marrow',turn=-8)
    block(-4,-32,12,24,4,4,'sinew',turn=1)
    component(knuckles,(0,14,0),(7,-15,-5),1.52)
def flex():
    # Shoulder, triceps, elbow, flexor and knuckle form one continuous L.
    block(5,-25,-4,61,25,26,'grip',10,b=.8)
    block(27,-14,-4,28,32,31,'chitin',8,-17,b=1.15,name='Deltoid')
    block(32,-15,8,13,26,15,'steel',7,-23,b=.86)
    block(24,-5,10,14,14,17,'muscle',11,-16,8,b=.8)
    block(36,-4,5,8,9,16,'bone',8,-18)
    block(2,-27,6,45,16,17,'sinew',8,b=1)
    block(1,-32,15,31,5,5,'muscle',8)
    block(-19,-33,11,17,7,8,'marrow',-7)
    block(-22,-25,2,22,24,25,'chitin',-12,b=1.05,name='Elbow')
    block(-31,-22,11,11,22,10,'ivory',-14)
    # Stepped upper arm, high peak and three distinct red fibre planes.
    block(1,-14,6,39,22,28,'sinew',13,-9,b=1.1,name='Biceps long head')
    block(6,-7,9,29,26,27,'muscle',8,-11,b=1.05,name='Flexed biceps')
    block(6,5,9,25,12,23,'muscle',4,-11,b=.65)
    block(7,11,10,15,8,19,'tendon',6,-12,b=.75)
    block(4,12,17,7,5,8,'ivory',5,-11,b=.47)
    block(12,6,20,9,5,6,'tendon',5,-13,b=.34)
    block(-8,0,16,11,9,12,'muscle',19,-14)
    block(-6,5,19,8,5,8,'tendon',19,-14)
    block(-7,-11,17,22,14,11,'muscle',21,-7,b=.72)
    block(7,-5,22,17,4,4,'tendon',17,-9)
    block(0,-16,21,25,4,4,'sinew',13,-10)
    block(-11,-22,19,19,4,5,'tendon',18)
    block(19,-15,18,7,21,7,'grip',-12,-24,b=.63)
    # Forearm curves in towards the clenched hand.
    block(-29,-6,-1,23,41,23,'sinew',-12,7,b=1.1)
    block(-31,0,7,16,33,14,'muscle',-13,9,b=.81)
    block(-34,-3,14,6,27,5,'tendon',-14)
    block(-23,-10,13,8,31,10,'grip',-21,2,b=.7)
    block(-25,15,1,19,24,20,'chitin',-29,b=.6)
    block(-25,16,9,22,7,8,'steel',-28,b=.65)
    block(-19,15,13,8,6,4,'bone',-28)
    component(knuckles,(-15,32,3),(14,-14,-29),.66)
def cuff():
    block(0,-29,0,26,30,22,'chitin',lean=-7,b=.83)
    block(0,-28,10,9,29,8,'steel',-7,b=.76)
    block(9,-31,8,7,21,10,'grip',8,-19,b=.7)
    block(-9,-27,9,4,25,6,'sinew',6)
    block(0,-19,-1,32,12,27,'steel',b=1.05)
    block(1,-18,10,29,4,7,'vein',turn=2,b=.51)
    block(0,-13,0,34,8,29,'chitin',b=.69)
def hammer():
    # A broad piledriver, not a glove silhouette. Three striking blocks.
    block(0,-31,0,43,41,36,'chitin',lean=5,b=1.6)
    block(1,-30,17,31,30,8,'steel',lean=4,b=1)
    block(2,-32,21,10,29,5,'grip')
    block(0,-26,20,37,5,5,'sinew')
    block(0,-16,0,55,14,45,'basalt',b=1)
    block(0,-12,0,60,7,47,'vein')
    block(0,14,0,78,49,53,'chitin',b=1.5)
    for i,(x,y) in enumerate([(-26,18),(0,23),(26,18)]):
        block(x,y,2,24,42,58,'steel',turn=(1-i)*3,b=1.55,name='Impact carapace')
        block(x,y+11,13,23.5,20,41,'edge',turn=(1-i)*3,b=.96)
        block(x,y+12,28,17,12,13,'ivory',turn=(1-i)*3,b=.8)
        block(x,y-10,25,21,21,18,'chitin',b=.95)
        block(x,y-7,34,14,4,4,'sinew' if i!=1 else 'vein',turn=(1-i)*9)
    block(-35,1,11,17,29,33,'steel',-17,b=1)
    block(-32,-5,21,15,17,16,'chitin',-17)
    block(0,-8,28,22,13,14,'chitin',b=.9)
    block(0,-7,36,10,9,3,'vein',turn=45)

    for s in (-1,1):
        for j in range(3):
            block(s*39,8+j*11,-4,7,9,38-j*5,'chitin' if j!=2 else 'steel',pitch=-6,b=1.2)
            block(s*42.6,8+j*11,3,2.5,4,16-j*2,'sinew' if j!=1 else 'vein',pitch=-6)
        block(s*22,-28,8,7,17,18,'steel',turn=-s*8,b=.8)
        block(s*22,-22,15,7,5,8,'ivory')
        block(s*25,31,33,12,7,4,'bone')
        block(s*6.5,-34,22,3,11,3,'grip')


def talon(length,width=1,offset=0):
    # Notched cuboid roots resolve to three honed facets at the point.
    block(0,3,0,width*12,13,11,'steel',b=.77)
    block(-2,4,4,width*9,11,7,'chitin',b=.68)
    block(-1,7,7,width*4,8,4,'sinew')
    path=[(0,5,0,5.1*width,4.4),(0,length*.38,1,5.8*width,4),(3,length*.64,3,4.65*width,3.6),
          (7,length*.83,5,2.95*width,2.5),(14+offset,length,7,.28,.28)]
    bladepath(path,'bone','steel','edge')
    block(-3,length*.34,3,4*width,length*.35,4,'ivory',-1,9,-4)
    block(-1,length*.58,4,3*width,length*.17,3,'bone',-14)
    block(3,12,4,4,12,4,'sinew',-12)

def palm():
    block(0,-4,0,42,27,24,'basalt',b=1.7)
    block(0,-11,8,36,14,12,'chitin',b=1)
    for s in (-1,1):
        block(15*s,-2,9,10,25,11,'steel',-18*s,b=.85)
        block(12*s,-7,14,7,19,7,'ivory',-24*s,b=.56)
        block(7*s,-8,15,5,22,6,'sinew',-17*s)
    block(0,-12,15,6,17,8,'vein')

def claws():
    component(cuff,(0,-4,0),scale=1.12)
    palm()
    for x,y,z,ang,size in [(-20,1,-3,25,46),(-8,7,1,7,57),(7,5,3,-12,51),(20,1,3,-34,40)]:
        component(lambda:talon(size), (x,y,z),(3,-8,ang))
    block(25,-8,5,11,19,12,'steel',-36)
    component(lambda:talon(26,.81,2),(29,-4,7),(-8,7,-65),.81)

def sword():
    component(cuff,(0,-19,0),scale=.95)
    block(0,-20,0,32,30,26,'basalt',b=1)
    # Broad shed blade, with a stepped dorsal edge and a broken red inlay.
    bladepath([(0,-22,5,10,7),(0,-9,4,17,8.9),(-2,16,5,16,9),
        (-1,38,5,12.5,7.6),(4,59,4,7,4.4),(14,80,3,.33,.31)],'edge','chitin','bone',.49)
    for i,(x,y,w,h,a) in enumerate([(-12,-8,11,24,3),(-13,9,10,21,0),(-10,26,8,18,-9),(-5,40,7,14,-12),(0,52,5,12,-19)]):
        block(x,y,9,w,h,8,'ivory' if i<2 else 'bone',a,b=.51)
        block(x+5,y,12,4,h,4,'steel' if i%2==0 else 'edge',a)
    for x,y,w,h,a in [(7,-3,14,24,12),(9,12,11,26,7),(6,27,9,21,-2),(6,41,6,19,-8)]:
        block(x,y,8,w,h,9,'chitin',a,b=.51)
    for x,y,h,a in [(-2,-6,22,-12),(3,11,19,0),(1,24,14,12),(2,37,11,-11)]:
        block(x,y,14,3.8,h,4,'vein' if y<25 else 'sinew',a,b=.28)
    for s in (-1,1):
        block(s*12,-21,8,10,30,12,'steel',-25*s,b=.74)
        block(s*11,-25,14,7,18,7,'edge',-26*s)
        block(s*6,-29,14,6,16,7,'sinew',-21*s)
    block(0,-18,16,9,12,6,'vein',turn=45)

def cord(points,thick=8,colors=('chitin','steel','ivory'),stripe='vein'):
    for i,(a,b) in enumerate(zip(points,points[1:])):
        u=V(b)-V(a)
        center=(V(a)+V(b))*.5
        r=thick*(1-.35*i/len(points))
        # Basis tracks the bend with the top face kept towards the viewer.
        z=V((0,0,1))
        y=u.normalized()
        x=y.cross(z).normalized()
        z=x.cross(y)
        mtx=Matrix([x,y,z]).transposed()
        def box(loc,size,paint,e):
            ob=cube((0,0,0),size,paint,b=e)
            ob.data.transform(Matrix.Translation(loc)@mtx.to_4x4())
        box(center,(r,u.length+r*.44,r*.92),colors[i%len(colors)],.38)
        box(center+z*r*.46+x*r*.12,(r*.33,u.length+r*.33,r*.19),stripe,.18)
        if i%2==0:
            box(V(a),(r*1.12,r*.38,r*1.13),colors[(i+1)%len(colors)],.36)

def whip():
    component(cuff,(-14,-12,0),(3,-7,-10),.85)
    component(palm,(-15,-23,2),(4,9,-12),.78)
    # The lash returns over the cuff, leaving a deliberate gap between the
    # deeply forked barb and the rest of the arm.
    cord([(-11,-22,3),(13,-31,2),(34,-22,-3),(39,-6,-7),(30,6,-6),(10,10,-4),
          (-12,7,1),(-33,9,6),(-42,21,10),(-38,34,12),(-24,42,12)],13,('steel','chitin','steel','ivory'))
    block(-21,42,13,17,12,12,'steel',-9,b=.8)
    block(-17,42,19,11,7,6,'sinew',-5)
    bladepath([(-21,44,16,8),(-8,50,15,7),(11,50,15,5),(27,43,14,.4)],'bone','steel','ivory')
    bladepath([(-21,39,13,5),(-11,34,15,6),(7,32,16,.4)],'bone','steel','ivory')
    block(-26,41,20,6,8,5,'edge',11)
def tendrils():
    component(cuff,(-1,-13,0),scale=1)
    component(palm,(0,-21,0),scale=.96)
    paths=[
        [(-16,-24,-4),(-37,-9,-5),(-45,7,-3),(-42,23,-1),(-34,29,0)],
        [(-11,-21,3),(0,1,1),(-11,16,-2),(-17,35,-1),(-7,51,3)],
        [(6,-25,6),(21,-7,5),(17,13,4),(24,32,-1),(37,38,-4)],
        [(14,-17,5),(35,-27,7),(51,-17,11),(53,-4,10),(47,5,10)]]
    for i,points in enumerate(paths):
        cord(points,12 if i<3 else 10,('chitin','sinew','grip'),'vein')
        last=V(points[-1])
        dx=1 if i!=3 else -1
        u=[-1,1,-1,-1][i]
        bladepath([(*last,6),(*(last+V((8*dx,5*u,0))),6),(*(last+V((15*dx,3*u,1))),3.8),(*(last+V((18*dx,-5*u,2))),.32)],'bone','steel','ivory')
        node=points[1]
        block(*node,10,11,10,'steel',-16*dx,b=.7)
        block(node[0],node[1],node[2]+5,5,6,4,'tendon',24*dx)
        block(*last,9,9,9,'edge',-15*dx,b=.74)

def quill_piece(size=1):
    block(0,0,0,14,17,14,'chitin',b=.8)
    block(0,7,1,13,7,15,'sinew')
    bladepath([(0,6,1,6,5),(0,17,2,7,6),(0,31*size,4,5,4),(3,54*size,5,.36,.27)],'ivory','steel','bone')
    block(-2,15,5,5,14,6,'bone')
    block(2,11,6,4,14,4,'vein')

def backspines():
    block(0,-13,-4,49,36,24,'chitin',b=1.55)
    for s in (-1,1):
        block(26*s,-9,-3,26,26,25,'steel',-17*s,b=1.26)
        for x,y,a,k in [(11,7,14,1.00),(25,4,34,.82),(35,-6,57,.62)]:
            component(quill_piece,(x*s,y,-2),(4,6*s,-a*s),k)
        for i in range(3):
            block((17-i*2)*s,-11-i*10,11,32-i*6,9,13,'steel' if i else 'edge',s*(21+i*4),b=.73)
            block((10-i*2)*s,-12-i*10,19,13-i*2,4,4,'sinew',s*19)
    for i in range(4):
        block(0,-3-11*i,17,11-i,9,13,'ivory' if i==0 else 'chitin',b=.73)
        block(0,-3-11*i,24,4,6,3,'vein')
    block(0,7,2,19,16,20,'grip',b=.94)
    block(0,16,1,19,6,18,'steel',b=.87)


# Alternate wheel: defense and senses
def shield():
    block(0,4,-2,49,66,23,'chitin',b=1)
    block(0,9,0,68,42,19,'chitin',b=1)
    block(0,-25,0,35,22,23,'steel',b=.92)
    block(0,-34,0,20,18,17,'chitin',b=1)
    for s in (-1,1):
        for x,y,w,h,material in [(12,34,24,13,'ivory'),(30,26,17,12,'bone'),(35,8,9,30,'edge'),
                                   (29,-14,11,21,'steel'),(22,-24,8,13,'ivory'),(12,-33,10,13,'steel')]:
            block(x*s,y,5,w,h,13,material,-s*10 if y>18 else s*6,b=.87)
        for i in range(3):
            block((18-i*3)*s,15-15*i,14,26-i*5,12,9,'steel' if i!=1 else 'chitin',s*24,lean=s*16,b=.77)
            block((18-i*3)*s,11-15*i,18,24-i*5,4,5,'vein' if i==1 else 'sinew',s*23,lean=s*12)
    block(0,4,17,10,69,14,'chitin',b=.84)
    block(0,5,25,5,56,6,'ivory')
    block(0,3,29,15,15,7,'steel',45,b=.64)
    block(0,3,33,10,10,4,'vein',45)
    block(0,38,9,14,9,16,'bone')
    block(0,-40,7,12,11,13,'edge',45)
def double_guard():
    for s in (-1,1):
        component(shield,(s*26,-5,0),(7,s*18,s*7),.58)
        for x,y,a in [(14,16,6),(33,12,17),(45,0,27)]:
            component(quill_piece,(s*x,y,4),(10,s*12,-s*a),.44)
    block(0,24,22,15,15,8,'gold',45)
    block(0,24,28,6,34,4,'bone')
    block(0,24,28,32,5,4,'bone')
def armour():
    block(0,6,1,54,51,28,'basalt',b=1)
    block(0,-26,0,37,21,25,'chitin')
    block(0,31,-2,25,13,24,'chitin',b=1)
    block(0,39,-1,20,5,22,'steel')
    for s in (-1,1):
        block(s*32,15,0,23,32,33,'steel',s*-17,b=.89)
        block(s*34,22,5,23,16,25,'chitin',s*-17,b=.89)
        block(s*33,29,9,24,7,20,'edge',s*-17,b=.68)
        block(s*39,11,14,8,16,10,'sinew',s*-17)
        block(s*14,14,13,27,24,16,'steel',s*18,lean=s*9,b=.94)
        block(s*14,20,21,24,8,6,'edge',s*19,lean=s*9)
        block(s*15,8,18,24,10,10,'chitin',s*23,lean=s*19)
        block(s*15,5,22,19,4,4,'vein',s*22,lean=s*18)
        for i in range(3):
            block(s*(11-i),-6-i*11,12-i,21-i*2,10,9,'chitin',s*21,lean=s*14)
            block(s*(10-i),-3-i*11,16-i,19-i*2,4,7,'steel' if i else 'edge',s*23,lean=s*14)
    block(0,8,22,8,22,7,'sinew')
    block(0,5,26,5,18,5,'tendon')
def eye_iris(thermal=False):
    glow='gold' if thermal else 'vein'
    for i,(w,h) in enumerate([(84,17),(68,32),(51,47)]):
        block(0,0,i*2,w,h,19,'ivory',b=.88)
    for s in (-1,1):
        for x,y,d in [(12,24,26),(31,16,15),(42,7,9)]:
            block(x*s,y,11,d,9,14,'chitin',turn=-s*17)
            block(x*s,-y,8,d,6,12,'steel',turn=s*17)
        for i in range(3):
            x=19+i*8
            if thermal:
                block(s*x,31-i*6-1,3,6,18-i*3,7,'tendon',turn=22)
                block(s*x,39-i*6,4,4,10-i*2,6,'gold',turn=-14)
                block(s*(x-5),-34+i*3,3,9,6,5,'sinew' if i else 'tendon',turn=s*30)
            else:
                for sign in (-1,1):
                    block(s*x,(22-i*4)*sign,4,7,27-i*4,10,'muscle',turn=-s*sign*24)
                    block(s*(x+4),(34-i*6)*sign,6,5,9,7,'ivory',turn=-s*sign*24)
    for size,z,mat in [(40,12,'basalt'),(33,16,'sinew'),(26,19,glow),(18,22,'chitin')]:
        block(0,0,z,size,size,10,mat,45 if size==26 else 0,b=.72)
    block(0,0,28,7,22,5,'basalt' if thermal else 'tendon')
    block(-9,9,29,8,8,5,'bone')
    block(8,-9,29,5,5,5,'ivory')
    if thermal:
        block(0,28,5,9,23,11,'vein',-18)
        block(3,41,7,7,13,9,'gold',21)
        for s in (-1,1):
            block(11*s,33,2,8,15,9,'sinew',s*-18)
            block(9*s,12,20,9,12,6,'gold',-s*17)
def gaze():
    block(0,0,0,52,52,44,'ice',45,b=2)
    block(0,0,0,62,62,40,'steel',b=1.76)
    block(0,0,14,57,54,22,'cold')
    block(0,0,18,49,50,26,'ice')
    block(0,0,26,44,26,19,'basalt')
    block(0,0,29,24,34,14,'chitin',45)
    block(0,0,36,19,19,8,'cold',45)
    block(0,1,40,7,24,4,'bone')
    for x,y,size in [(-32,-30,13),(37,11,12),(-18,36,8),(26,-34,7),(40,32,6)]:
        block(x,y,21,size,size,size,'cold',23,26,16)
    block(-19,21,34,10,10,7,'bone')
def wings():
    for s in (-1,1):
        for i in range(4):
            x=(25-i*3)*s
            y=14-12*i
            block(x,y,-i*2,36-i*4,12,11,'steel',s*(46-i*6),b=.78)
            block(x,y-4,6-i*2,32-i*4,6,5,'sinew' if i%2 else 'tendon',s*(45-i*6))
            block(x+6*s,y+9,6-i*2,30-i*3,6,7,'ivory',s*(47-i*6))
        block(39*s,33,4,10,23,10,'bone',s*31)
        block(9*s,8,6,13,27,14,'chitin',16*s)
        block(6*s,-5,14,7,22,7,'muscle',16*s)
    component(quill_piece,(0,-8,9),(0,0,0),.77)
    block(0,-18,6,13,27,13,'chitin')
    block(0,-23,15,6,27,7,'vein')
def mass():
    for x,y,z,r in [(-29,-19,1,27),(12,-17,4,36),(30,-22,-2,24),(-6,1,1,51),(-32,29,8,12),(31,26,5,14),(10,38,-3,8)]:
        block(x,y,z,r,r,r,'sinew',-12,16,11,b=.9)
        block(x-2,y+2,z+.32*r,.72*r,.72*r,.51*r,'muscle',-11,12,13)
        block(x-r*.20,y+r*.23,z+r*.58,r*.25,r*.21,r*.22,'ivory',-11,12,13)
    for s in (-1,1):
        block(14*s,-4,29,32,8,10,'basalt',s*25)
        block(14*s,-8,32,24,5,8,'vein',s*25)
    block(0,-33,7,73,6,40,'grip')
    block(0,-36,6,87,5,36,'sinew')


# Action miniatures. A distinct shell, joint and end block per segment.
def skull(generic=False):
    block(0,0,0,21,20,20,'chitin' if not generic else 'steel',b=.5)
    block(0,5,0,22,12,21,'ivory' if not generic else 'steel',b=.48)
    for sign in (-1,1):
        block(9*sign,-1,3,4,12,16,'edge' if not generic else 'steel')
    block(0,-1,10,15,15,4,'grip' if not generic else 'marrow',b=.2)
    block(0,-5,12,13,6,3,'marrow' if not generic else 'ivory',b=.19)
    for s in (-1,1):
        block(4*s,-1,13,4,3,2,'basalt',b=.13)
        block(5*s,0,14,2.5,2.5,1.6,'ivory' if not generic else 'cold',b=.12)
        block(5*s,4,12,6,4.5,4,'basalt' if not generic else 'grip',b=.12)
    block(-2,4,13,4,6,4,'chitin',b=.12)
    block(0,-7,12,12,3,5,'sinew' if not generic else 'steel',b=.17)
    block(0,7,9,21,5,10,'bone' if not generic else 'edge')
    block(-5,10,3,8,3,14,'bone' if not generic else 'steel')
def small_body():
    block(0,-1,0,22,19,14,'chitin')
    block(0,3,5,25,8,10,'steel')
    for s in (-1,1):
        block(s*6,3,11,12,4,4,'ivory',s*23)
    block(0,6,9,16,5,5,'sinew',-9)
def portrait():
    component(skull,(0,6,0),(-5,18,0),2.54)
    component(small_body,(1,-31,0),(6,8,0),3.04)
def disguise():
    component(lambda:skull(True),(-15,11,-18),(6,-18,-5),2.41)
    component(small_body,(-18,-17,-20),(4,-18,-5),2.46)
    component(skull,(16,-1,15),(5,21,4),2.32)
    component(small_body,(14,-31,14),(10,21,0),2.58)
    block(-9,9,48,6,71,6,'vein',-12)
    block(-13,24,48,12,8,6,'tendon',-12)
def pt(x,y,z=0):
    return V((x-48,48-y,z))
def rod(a,b,w,d,paint,trim=None):
    v=b-a
    x=v.cross(V((0,0,1))).normalized()
    if x.length==0:x=V((1,0,0))
    q=Matrix((x,v.normalized(),x.cross(v.normalized()))).transposed()
    def place_rod(center,size,mat,bevel):
        ob=cube((0,0,0),size,mat,b=bevel)
        ob.data.transform(Matrix.Translation(center)@q.to_4x4())
    place_rod((a+b)*.5,(w,v.length+w*.37,d),paint,.45)
    if trim:
        place_rod(a.lerp(b,.22)+q@V((0,0,d*.47)),(w*1.05,max(3,w*.41),d*.27),trim,.21)
def limb(a,b,c,back=False,leg=False,shoe=0):
    w=11 if leg else 9.8
    base=pt(*a)
    joint=pt(*b)
    end=pt(*c)
    rod(base,joint,w,w,'steel' if back else 'ivory','grip' if back else 'bone')
    cube(joint,(w*.95,w*.95,w*.97),'chitin',b=.51)
    rod(joint,end,w*.89,w*.94,'chitin' if back else ('steel' if leg else 'sinew'),'muscle' if back else 'tendon')
    if leg:
        center=end+rotation((0,0,shoe))@V((3,-1,0))
        cube(center,(16,10,11),'steel' if back else 'edge',(0,0,shoe),.66)
        cube(center+rotation((0,0,shoe))@V((1,-3,2)),(16,4,10),'sinew' if back else 'chitin',(0,0,shoe),.29)
    else:
        cube(end,(11,11,11),'steel' if back else 'ivory',(9,12,shoe),.72)
def person(hips,shoulder,head,farleg,nearleg,fararm,neararm,yaw=43,pose=0):
    h=pt(*hips)
    s=pt(*shoulder)
    rod(h,s,17,15,'chitin','sinew')
    rod(h.lerp(s,.45),s,21,19,'steel','ivory')
    cube(h,(16,12,14),'chitin',(0,9,pose),.71)
    cube(s,(22,12,20),'sinew',(0,6,pose),.7)
    for ends,back,is_leg in [(farleg,True,True),(fararm,True,False),(nearleg,False,True),(neararm,False,False)]:
        z=(-10 if back else 10) if not is_leg else (-6 if back else 6)
        joint,end,a=ends
        source=hips if is_leg else shoulder
        limb((*source,z),(*joint,z),(*end,z-2 if back else z+2),back,is_leg,a)
    component(skull,pt(*head,5),(4,yaw,pose),.91)
def speed(x,y,z,length,ang=0,shade='vein',h=3.2):
    cube(pt(x,y,z),(length,h,3.3),shade,(0,0,ang),.18)
def rubble():
    for x,y,z,w,a in [(19,84,-5,9,24),(73,88,12,8,-21),(12,69,8,5,-14),(61,78,-4,6,-37)]:
        cube(pt(x,y,z),(w,w,w),'steel' if w>6 else 'ivory',(14,12,a),.39)
def leap():
    for x,y,h in [(27,64,41),(42,72,41),(54,72,26),(71,75,21)]:
        speed(x,y,-19,h,73,'sinew' if x!=42 else 'vein',5)
    rubble()
    person((43,53),(45,31),(51,17),((36,68),(25,81),-24),((66,48),(65,65),-14),
           ((66,26),(77,8),15),((28,38),(17,52),18),34,9)
def run():
    speed(23,37,-15,47,2)
    speed(30,46,-13,42,6,'sinew',6)
    speed(21,74,-14,30,0,'tendon',3)
    speed(32,83,0,55,0,'sinew')
    person((42,54),(60,35),(74,22),((28,67),(11,57),-112),((68,57),(58,76),-8),
           ((72,47),(86,31),-8),((39,30),(25,45),13),43,-12)
def climb():
    for i in range(4):
        block(43,34-i*23,0,13,21,22,'steel' if i%2 else 'grip',lean=13)
        block(37,34-i*23,8,4,20,9,'ivory',lean=13)
    speed(66,71,-16,37,78,'vein',5)
    speed(52,83,-13,21,70,'tendon',3)
    person((45,47),(41,30),(52,18),((41,68),(55,78),21),((61,41),(74,58),80),
           ((62,22),(77,10),12),((25,42),(13,34),10),38,11)
def glide():
    for s in (-1,1):
        for i in range(3):
            block(s*(19+10*i),3+i*4,-10,14,37-i*7,8,'muscle' if i%2 else 'sinew',s*17)
            block(s*(19+10*i),-6+i*7,-6,6,31-i*6,7,'chitin',s*17)
        block(30*s,20,0,43,8,10,'ivory',s*16)
        block(41*s,16,-3,9,17,10,'steel',s*16)
        block(s*7,-24,-2,10,30,11,'chitin',s*8)
        block(s*9,-37,-1,9,9,10,'edge',s*6)
    block(0,-5,5,18,27,16,'chitin')
    component(small_body,(0,2,5),scale=1.12)
    component(skull,(0,13,17),(-11,0,0),1.26)
    for s in (-1,1):
        limb((48+s*9,41,12),(48+s*24,33,13),(48+s*40,27,13),False,False,25*s)
        speed(48+s*38,59,-5,24,58*s,'vein')
def dash():
    for x,y,z,w,a in [(21,20,-16,44,-15),(28,33,-15,54,-3),(18,52,-18,37,0),(28,81,-14,47,15)]:
        speed(x,y,z,w,a,'sinew',6)
        speed(x-3,y-2,z+2,w-7,a,'vein',3)
    person((40,53),(57,40),(71,33),((26,42),(11,42),-118),((30,63),(15,71),-93),
           ((74,44),(88,43),0),((44,51),(31,45),12),51,-23)
def flight():
    for s in (-1,1):
        for i in range(3):
            block(s*(26-i*5),18-i*12,0,10,56-i*8,13,'steel' if i!=1 else 'sinew',s*31)
            block(s*(29-i*5),22-i*12,6,6,48-i*8,9,'bone' if i!=1 else 'tendon',s*31)
        block(s*13,-13,4,9,26,12,'chitin',s*17)
        block(s*15,-27,6,6,28,6,'vein',s*6)
        block(s*7,-22,4,6,42,7,'sinew',s*4)
        block(s*6,-37,6,4,22,6,'tendon')
    component(small_body,(0,1,11),scale=1.2)
    component(skull,(0,14,16),(-12,-8,0),1.1)

def populate():
    for key,fun,rot in [
        ('claws',claws,(-8,7,-13)),('blade',sword,(12,8,-38)),('hammerfists',hammer,(19,-28,-22)),('whipfist',whip,(8,7,16)),
        ('muscle_mass',flex,(9,-9,-6)),('none',naked,(8,12,14)),('backspines',backspines,(-14,5,0)),('tendrils',tendrils,(6,-12,7))]:
        group(key)
        component(fun,angle=rot)
    for key,fun,rot in [
        ('shield',shield,(8,-22,-6)),('armor',armour,(-9,-12,0)),('thermal_vision',lambda:eye_iris(True),(-8,-12,0)),('infected_vision',eye_iris,(10,16,-8)),
        ('sovereign_wings',wings,(-7,-6,0)),('gaze_vacuole',gaze,(14,-24,9)),('biomass',mass,(9,-16,0)),('heller_shield_parry',double_guard,(8,-9,0))]:
        group(key)
        component(fun,angle=rot)
    for key,fun,rot in [
        ('jump_1',leap,(-6,7,1)),('sprint_1',run,(5,8,0)),('wall_1',climb,(-3,4,1)),('glide_1',glide,(10,0,0)),
        ('air_dash_plus',dash,(3,8,-5)),('wing_speed_1',flight,(9,-5,0)),('mode',portrait,(8,-6,0)),('disguise',disguise,(8,8,2))]:
        group(key)
        component(fun,angle=rot)


def relief_profiles(out):
    # Lift contours into varying depths. Adjacent spans with the same
    # height share a block and leave a very narrow groove at the seams.
    data=json.loads((out/'profiles.json').read_text(encoding='utf8'))
    colors=['basalt','chitin','steel','edge','ivory','bone','grip','sinew','muscle','tendon','gold','chitin','ice','cold','marrow']
    heights=[.3,1.5,2,2.5,3,3.8,1,1.9,2.6,3.15,3.7,1.6,2.35,3.25,1.45]
    n=data['res']
    for name,rows in data['art'].items():
        group(name)
        vertices,faces,shades=[],[],[]
        for y,row in enumerate(rows):
            x=0
            while x<n:
                start=x
                x+=1
                ch=row[start]
                if ch==' ':continue
                while x<n and row[x]==ch:x+=1
                idx=int(ch,16)
                color=colors[idx]
                h=heights[idx]
                # Model the inked key line as a recessed frame around the pigment.
                k=len(vertices)
                for z in [-2.2,h]:
                    for u,v in [(start+.003,y+.997),(x-.003,y+.997),(x-.003,y+.003),(start+.003,y+.003)]:
                        vertices.append((u-n*.5,n*.5-v,z))
                faces.extend(([k+3,k+2,k+1,k],[k+4,k+5,k+6,k+7]))
                shades.extend(('chitin',color))
                for t in range(4):
                    b=(t+1)%4
                    faces.append([k+t,k+b,k+b+4,k+t+4])
                    shades.append(color if t>=2 else ('sinew' if idx in (8,9) else 'steel' if idx in (4,5) else 'chitin'))
        ob=mesh(name,vertices,faces,'basalt',colors=shades)
        ob.data.transform(rotation((7,-10,0)).to_4x4())


def arrange(keys,cols):
    rows=(len(keys)+cols-1)//cols
    for name,col in sets.items():
        col.hide_render=name not in keys
    for i,key in enumerate(keys):
        items=list(sets[key].objects)
        points=[v.co for ob in items for v in ob.data.vertices]
        lo=V([min(p[a] for p in points) for a in range(3)])
        hi=V([max(p[a] for p in points) for a in range(3)])
        mid=(lo+hi)*.5
        k=91/max(hi.x-lo.x,hi.y-lo.y)
        origin=V(((i%cols-(cols-1)/2)*100,((rows-1)/2-i//cols)*100,0))
        for ob in items:
            ob.matrix_world=Matrix.Translation(origin-mid*k)@Matrix.Scale(k,4)
    bpy.context.view_layer.update()
    return rows

def draw(keys,cols,px,samples,file):
    rows=arrange(keys,cols)
    sc.camera.data.ortho_scale=max(cols,rows)*100
    sc.render.resolution_x=cols*px
    sc.render.resolution_y=rows*px
    sc.cycles.samples=samples
    sc.render.filepath=str(file)
    assert bpy.ops.render.render.poll()
    bpy.ops.render.render(write_still=True)

def audit(keys,out,audit_dir):
    if audit_dir:
        sys.path.insert(0,audit_dir)
        import bx_audit
    reports={}
    for key in keys:
        stats=dict(parts=0,triangles=0,open=0,flipped=0,zero=0,loose=0)
        for o in sets[key].objects:
            stats['parts']+=1
            stats['triangles']+=sum(len(f.vertices)-2 for f in o.data.polygons)
            if audit_dir:
                report=bx_audit.audit(o)
                for a,b in [('open','non_manifold_edges'),('flipped','flipped_faces'),('zero','zero_area_faces'),('loose','loose_verts')]:
                    stats[a]+=report[b]
            else:
                bm=bmesh.new()
                bm.from_mesh(o.data)
                stats['open']+=sum(not ed.is_manifold for ed in bm.edges)
                stats['flipped']+=sum(not ed.is_contiguous for ed in bm.edges)
                stats['zero']+=sum(f.calc_area()<1e-8 for f in bm.faces)
                stats['loose']+=sum(not v.link_faces for v in bm.verts)
                bm.free()
        reports[key]=stats
    out.write_text(json.dumps(reports,indent=1),encoding='utf8')
    return reports

def review(key,folder,scripts):
    sys.path.insert(0,scripts)
    import bx_review
    # Workbench 4.2 still separates images/movies with the format setting.
    if not hasattr(sc.render.image_settings,'media_type'):
        import inspect
        t=inspect.getsource(bx_review).replace('sc.render.image_settings.media_type = "IMAGE"','pass')
        exec(compile(t,'bx_review_42','exec'),vars(bx_review))
    bx_review.review(list(sets[key].objects),str(folder),views=('top','right','threequarter','low'),modes=('silhouette','matcap','wire'),res=186)

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument('--out',type=Path,required=True)
    ap.add_argument('--name',default='hero')
    ap.add_argument('--scripts',default='')
    ap.add_argument('--check',default='')
    ap.add_argument('--size',type=int,default=288)
    ap.add_argument('--samples',type=int,default=32)
    ap.add_argument('--cols',type=int,default=6)
    ap.add_argument('--relief',action='store_true')
    ap.add_argument('--save',action='store_true')
    args=ap.parse_args(sys.argv[sys.argv.index('--')+1:])
    out=args.out.resolve()
    out.mkdir(parents=True,exist_ok=True)
    setup()
    if args.relief:relief_profiles(out)
    else:populate()
    keys=list(sets)
    reports=audit(keys,out/(args.name+'.json'),args.scripts)
    draw(keys,args.cols,args.size,args.samples,out/(args.name+'.png'))
    if args.save:
        assert bpy.ops.wm.save_as_mainfile.poll()
        bpy.ops.wm.save_as_mainfile(filepath=str(out/(args.name+'.blend')),copy=True,compress=True)
    if args.check and args.scripts:
        review(args.check,out/(args.name+'-review'),args.scripts)
    print("RESULT "+json.dumps({'version':list(bpy.app.version),'mesh_count':sum(r['parts'] for r in reports.values()),'bad':[k for k,r in reports.items() if any(r[m] for m in ('open','flipped','zero','loose'))],'name':args.name}))

if __name__=='__main__':
    main()
