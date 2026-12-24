package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.combat.HydraContact;
import com.codex.blacklight.combat.ProjectileSphereContact;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.google.gson.*;
import com.codex.blacklight.military.vehicle.VehicleDeformation;
import com.codex.blacklight.military.vehicle.VehicleCollisionGeometry;
import com.codex.blacklight.military.vehicle.VehicleCollisionShapes;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** MC receiving adapter for the exact authored rigid airframe cuboids, using
 * HelicopterModel/Renderer's parent offset, door/gun/canopy pose, yaw and bank.
 * Locally phased rotor blades and expendable missiles are not structural hull.
 * This is not a reconstruction of the original game's melee damage tuning. */
public final class HelicopterSkinContact {
    private record Cube(String parent,Vec3 bone,Vec3 center,Vec3 half,Matrix4f local){}
    private static final List<Cube> CUBES=load();
    private static final Set<String> DAMAGE_BONES=CUBES.stream().map(Cube::parent).collect(java.util.stream.Collectors.toUnmodifiableSet());
    public static boolean damageBone(String name){return DAMAGE_BONES.contains(name);}
    private record Pose(Vec3 position,float yaw,float bank,float gunYaw,float gunPitch,float doors,float nose,float heave,float front,float rear,boolean hijack,int side,int age){}
    private record Cached(Pose pose,List<HydraContact.Box> boxes,Map<String,Matrix4f> parents){}
    private static final Map<BlackwatchHelicopter,Cached> CACHE=Collections.synchronizedMap(new WeakHashMap<>());
    private static Vec3 vector(JsonArray a){return new Vec3(a.get(0).getAsDouble(),a.get(1).getAsDouble(),a.get(2).getAsDouble());}
    private static List<Cube> load(){
        try(var in=Objects.requireNonNull(HelicopterSkinContact.class.getResourceAsStream("/assets/blacklight/military/helicopter-model.json"));var reader=new InputStreamReader(in,StandardCharsets.UTF_8)){
            var data=JsonParser.parseReader(reader).getAsJsonObject();var bones=data.getAsJsonObject("bones");var cubes=new ArrayList<Cube>();
            for(var raw:data.getAsJsonArray("parts")){
                var part=raw.getAsJsonObject();String parent=part.get("parent").getAsString();
                if(parent.equals("rotor")||parent.equals("tail_rotor")||parent.startsWith("hellfire_"))continue;
                var b=part.getAsJsonArray("box");Vec3 size=new Vec3(b.get(3).getAsDouble(),b.get(4).getAsDouble(),b.get(5).getAsDouble());
                Vec3 center=vector(b).add(size.scale(.5)).scale(1/16d);var local=new Matrix4f();
                if(part.has("rotation")){
                    var rotation=part.getAsJsonObject("rotation");var origin=rotation.has("origin")?vector(rotation.getAsJsonArray("origin")):Vec3.ZERO;
                    float angle=(float)Math.toRadians(rotation.get("degrees").getAsDouble());
                    local.translate((float)origin.x,(float)origin.y,(float)origin.z);
                    switch(rotation.get("axis").getAsString()){case "x"->local.rotateX(angle);case "y"->local.rotateY(angle);case "z"->local.rotateZ(angle);default->throw new IllegalStateException("Unknown helicopter part axis");}
                    local.translate((float)-origin.x,(float)-origin.y,(float)-origin.z);
                }
                cubes.add(new Cube(parent,vector(bones.getAsJsonArray(parent)),center,size.scale(1/32d),local));
            }return List.copyOf(cubes);
        }catch(Exception e){throw new IllegalStateException("Invalid helicopter receiving mesh",e);}
    }
    /** These parents have fixed positions on the airframe. In the bone's local frame
     * the only authored transform on a cube is a rotation around a pivot. */
    static List<Vec3> lockSites(List<Vec3> seeds) {
        var panels=new ArrayList<HydraContact.Box>();
        for(var cube:CUBES){
            if(!cube.parent.equals("body")&&!cube.parent.startsWith("pod_")&&!cube.parent.startsWith("rapid_"))continue;
            var c=cube.local.transformPosition(cube.center.toVector3f());
            var x=cube.local.transformDirection(new Vector3f(1,0,0));
            var y=cube.local.transformDirection(new Vector3f(0,1,0));
            var z=cube.local.transformDirection(new Vector3f(0,0,1));
            panels.add(HydraContact.oriented(cube.bone.add(c.x,c.y,c.z),cube.half,
                    new Vec3(x.x,x.y,x.z),new Vec3(y.x,y.y,y.z),new Vec3(z.x,z.y,z.z)));
        }
        if(panels.isEmpty())throw new IllegalStateException("Missing structural aircraft panels");
        var points=new LinkedHashSet<Vec3>();
        for(var seed:seeds){
            Vec3 nearest=null;
            double best=Double.POSITIVE_INFINITY;
            for(var panel:panels){
                if(panel.bounds.distanceToSqr(seed)>=best)continue;
                var p=panel.nearest(seed);
                double d=p.distanceToSqr(seed);
                if(d<best){nearest=p;best=d;}
            }
            if(nearest!=null)points.add(nearest);
        }
        return List.copyOf(points);
    }

    public static List<HydraContact.Box> boxes(BlackwatchHelicopter craft){
        var hijack=craft.pilot().hijack();
        var pose=new Pose(craft.position(),craft.getYRot(),craft.bank(),craft.gunYaw(),craft.gunPitch(),craft.mechanics().door(1),craft.mechanics().nose(1),
                craft.mechanics().heave(1),craft.mechanics().gear(1,true),craft.mechanics().gear(1,false),hijack.active(),hijack.side(),hijack.ticks());
        var cached=CACHE.get(craft);if(cached!=null&&cached.pose.equals(pose))return cached.boxes;
        var base=new Matrix4f().rotateY((float)Math.toRadians(craft.getYRot())).rotateZ((float)Math.toRadians(craft.bank()))
                .translate(0,pose.heave(),0).rotateX(pose.nose());
        var result=new ArrayList<HydraContact.Box>();var parents=new HashMap<String,Matrix4f>();
        for(var cube:CUBES){
            var parent=parents.computeIfAbsent(cube.parent,name->{
                Vec3 at=cube.bone;
                if(name.startsWith("gear_"))at=at.add(0,(name.equals("gear_nose")?pose.front():pose.rear())/16d,0);
                if(name.equals("door_left")||name.equals("door_right"))
                    at=at.add((name.equals("door_left")?-1:1)*Math.min(1,pose.doors()*5)*.08,0,-31/16d*pose.doors());
                var m=new Matrix4f(base).translate((float)at.x,(float)at.y,(float)at.z);
                if(name.equals("gun"))m.rotateY((float)Math.toRadians(craft.gunYaw())).rotateX((float)Math.toRadians(craft.gunPitch()));
                if(hijack.active()&&name.equals(hijack.side()<0?"cockpit_left":"cockpit_right"))
                    m.translate(0,1.28f,0).rotateZ(hijack.side()*1.86f*hijack.openness(0)).translate(0,-1.28f,0);
                return m;
            });
            var matrix=new Matrix4f(parent).mul(cube.local);var c=matrix.transformPosition(cube.center.toVector3f());
            var x=matrix.transformDirection(new Vector3f(1,0,0));var y=matrix.transformDirection(new Vector3f(0,1,0));var z=matrix.transformDirection(new Vector3f(0,0,1));
            result.add(HydraContact.affine(craft.position().add(c.x,c.y,c.z),cube.half,new Vec3(x.x,x.y,x.z),new Vec3(y.x,y.y,y.z),new Vec3(z.x,z.y,z.z)));
        }var boxes=List.copyOf(result);CACHE.put(craft,new Cached(pose,boxes,parents));return boxes;
    }
    public static VehicleDeformation.Dent dent(BlackwatchHelicopter craft,Vec3 contact,Vec3 incoming,float damage){
        if(damage<=0||!Double.isFinite(contact.lengthSqr())||!Double.isFinite(incoming.lengthSqr())||incoming.lengthSqr()<1e-8)return null;
        var skin=boxes(craft);
        var direction=incoming.normalize();
        var from=contact.subtract(direction.scale(1.5));
        var to=contact.add(direction.scale(1.5));
        int nearest=-1;double best=Double.POSITIVE_INFINITY;Vec3 surface=null;
        for(int i=0;i<skin.size();i++){
            var box=skin.get(i);
            if(box.bounds.distanceToSqr(contact)>=best)continue;
            var crossing=box.clip(from,to);
            var point=crossing.orElseGet(()->box.nearest(contact));
            double distance=point.distanceToSqr(contact);
            if(distance<best){best=distance;nearest=i;surface=point;}
        }
        if(nearest<0||best>2.25)return null;
        var bone=CUBES.get(nearest).parent;
        var inverse=new Matrix4f(CACHE.get(craft).parents.get(bone)).invert();
        var point=inverse.transformPosition(surface.subtract(craft.position()).toVector3f());
        var push=inverse.transformDirection(direction.toVector3f());
        return VehicleDeformation.dent(bone,new Vec3(point.x,point.y,point.z),new Vec3(push.x,push.y,push.z),damage,BlackwatchHelicopter.MAX_HEALTH);
    }
    private record WalkHull(List<HydraContact.Box> pose, VehicleCollisionGeometry geometry) {}
    private static final Map<BlackwatchHelicopter, WalkHull> WALK_HULLS=Collections.synchronizedMap(new WeakHashMap<>());

    private static VehicleDefinition.Vec3 vector(Vec3 v){
        return new VehicleDefinition.Vec3(v.x,v.y,v.z);
    }

    public static VoxelShape walkingShape(BlackwatchHelicopter craft,AABB query){
        var skin=boxes(craft);
        var cached=WALK_HULLS.get(craft);
        if(cached==null||cached.pose()!=skin){
            var parts=new ArrayList<VehicleCollisionGeometry.Box>(skin.size());
            for(var box:skin){
                // Opposite face centres in the authored 3x3x3 sampling grid.
                var right=box.points.get(22).subtract(box.center);
                var up=box.points.get(16).subtract(box.center);
                var forward=box.points.get(14).subtract(box.center);
                parts.add(new VehicleCollisionGeometry.Box(vector(box.center.subtract(craft.position())),
                        new VehicleDefinition.Vec3(right.length(),up.length(),forward.length()),
                        vector(right.normalize()),vector(up.normalize()),vector(forward.normalize())));
            }
            cached=new WalkHull(skin,new VehicleCollisionGeometry(parts));
            WALK_HULLS.put(craft,cached);
        }
        var pos=craft.position();
        return VehicleCollisionShapes.shape(cached.geometry(),query.move(-pos.x,-pos.y,-pos.z).inflate(1e-7)).move(pos.x,pos.y,pos.z);
    }

    /** The enclosing airframe box contains large empty corners. Sweep the projectile
     * against posed structural panels and retain both entry time and actual skin point. */
    public static ProjectileSphereContact.Hit sweep(BlackwatchHelicopter craft, Vec3 from, Vec3 to, Vec3 half) {
        return firstContact(boxes(craft), from, to, half);
    }

    static ProjectileSphereContact.Hit firstContact(List<HydraContact.Box> panels, Vec3 from, Vec3 to, Vec3 half) {
        var path = new AABB(from, to).inflate(half.x + 1e-6, half.y + 1e-6, half.z + 1e-6);
        ProjectileSphereContact.Hit first = null;
        for (var panel : panels) {
            if (!path.intersects(panel.bounds)) continue;
            var hit = panel.sweepBox(from, to, half);
            if (hit != null && (first == null || hit.fraction() < first.fraction())) first = hit;
        }
        return first;
    }

    public static Optional<Vec3> raycast(BlackwatchHelicopter craft,Vec3 from,Vec3 to){
        Vec3 nearest=null;
        double distance=Double.POSITIVE_INFINITY;
        var line=new AABB(from,to).inflate(1e-6);
        for(var box:boxes(craft)){
            if(!line.intersects(box.bounds))continue;
            var hit=box.clip(from,to);
            if(hit.isPresent()&&from.distanceToSqr(hit.get())<distance){
                nearest=hit.get();
                distance=from.distanceToSqr(nearest);
            }
        }
        return Optional.ofNullable(nearest);
    }

    public static Vec3 closestPoint(BlackwatchHelicopter craft,Vec3 from){return boxes(craft).stream().map(b->b.nearest(from)).min(Comparator.comparingDouble(from::distanceToSqr)).orElse(craft.position());}
    /** Start with the tightest lower bound, then refine only the panels that
     * could still win. Keep the original last-panel tie break for sight rays. */
    static Vec3 nearestWithin(List<HydraContact.Box> panels,Vec3 from,double limit){
        int first=-1;
        double lower=limit+1e-6;
        for(int i=0;i<panels.size();i++){
            double bound=panels.get(i).bounds.distanceToSqr(from);
            if(bound<=lower){first=i;lower=bound;}
        }
        if(first<0)return null;
        Vec3 result=panels.get(first).nearest(from);
        double best=from.distanceToSqr(result);
        if(!(best<=limit)){best=limit;result=null;}
        int winner=result==null?-1:first;
        for(int i=0;i<panels.size();i++){
            var box=panels.get(i);
            if(i==first||box.bounds.distanceToSqr(from)>best+1e-6)continue;
            Vec3 point=box.nearest(from);
            double distance=from.distanceToSqr(point);
            if(distance<best||(distance==best&&i>winner)){
                result=point;best=distance;winner=i;
            }
        }
        return result;
    }

    public static Vec3 visiblePoint(net.minecraft.world.entity.player.Player player,BlackwatchHelicopter craft,double range){
        var from=player.getEyePosition();
        var panels=boxes(craft);
        double best=range*range+1e-6;
        var nearest=nearestWithin(panels,from,best);
        if(nearest==null)return null;
        var hit=CombatTargeting.firstObstacle(player,from,nearest);
        if(hit==null)return nearest;

        // Cover belongs to this one observer and this one query. Partial or
        // uncertain cover preserves the full set of authored surface samples.
        var cover=SolidCover.at(player,from,hit);
        Vec3 result=null;
        for(var box:panels){
            if(box.bounds.distanceToSqr(from)>best+1e-6||cover!=null&&cover.hides(box.bounds))continue;
            var point=box.nearest(from);
            double distance=from.distanceToSqr(point);
            if(distance>best)continue;
            if(!point.equals(nearest)&&CombatTargeting.clearRay(player,from,point)){
                result=point;best=distance;
            }else for(var corner:box.points){
                distance=from.distanceToSqr(corner);
                if(distance<=best&&CombatTargeting.clearRay(player,from,corner)){result=corner;best=distance;}
            }
        }
        return result;
    }
    private HelicopterSkinContact(){}
}
