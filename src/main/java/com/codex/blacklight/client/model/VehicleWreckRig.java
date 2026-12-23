package com.codex.blacklight.client.model;

import com.codex.blacklight.client.vehicle.VehicleBreakup;
import com.codex.blacklight.client.vehicle.VehicleBreakup.Piece;
import com.codex.blacklight.client.vehicle.VehicleWreckShape;
import com.codex.blacklight.military.vehicle.VehicleDestruction.Chassis;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.codex.blacklight.client.vehicle.VehicleBreakup.Piece.*;

/** Partitions the posed production meshes without copying their cubes or drawing
 * a second copy of the parts left on the vehicle. Meshes become read-only after posing. */
public final class VehicleWreckRig {
    public record Assembly(Piece id,ModelPart mesh,VehicleWreckShape shape,int cubes) {}
    /** Render-thread only. No entities, level, timers, positions or body state are shared.
     * Exact angles preserve turret & barrel registration. Rotor phase varies every crash,
     * so helicopters do not churn the ground-vehicle cache. */
    public static final class Cache {
        private record Key(Chassis type,int side,int axle,float turret,float pitch) {}
        private final Map<Key,List<Assembly>> templates=new LinkedHashMap<>(16,.75f,true);

        public List<Assembly> get(VehicleBreakup b,float turret,float pitch,float rotor){
            var kind=b.type();
            if(kind==Chassis.HELICOPTER)return new VehicleWreckRig(b,turret,pitch,rotor).assemblies();
            var key=new Key(kind,kind==Chassis.UAV?0:b.side(),kind==Chassis.TANK?axle(b):0,turret,pitch);
            var cached=templates.get(key);
            if(cached!=null)return cached;
            var result=new VehicleWreckRig(b,turret,pitch,rotor).assemblies();
            if(templates.size()>=8)templates.remove(templates.keySet().iterator().next());
            templates.put(key,result);
            return result;
        }
        public void clear(){templates.clear();}
    }
    private static int axle(VehicleBreakup event){return 4+(int)Math.round(event.hit().lengthHit()*2);}
    private final VehicleBreakup event;
    private final String side,track;
    private final Map<Piece,Map<String,ModelPart>> parts=new EnumMap<>(Piece.class);
    private final List<Assembly> assemblies;

    public VehicleWreckRig(VehicleBreakup event,float turret,float pitch,float rotorAngle){
        this.event=event;
        side=event.side()<0?"left":"right";
        track="track_"+side;
        switch(event.type()){
            case HELICOPTER -> {
                var helicopter=new HelicopterModel(false);
                air(helicopter.breakupRoot(turret,pitch,rotorAngle),HelicopterModel.breakupAsset());
            }
            case UAV -> {
                var drone=new UavWreckModel();
                ModelPart root=drone.breakupRoot();
                add(HULL,"body",root.getChild("body"));
                add(ROTOR,"rotor",root.getChild("rotor"));
                add(SENSOR,"sensor",root.getChild("sensor"));
            }
            default -> {
                var model=new MilitaryVehicleModel(event.type().id,false);
                ground(model.breakupRoot(turret,pitch),MilitaryVehicleModel.breakupAsset(event.type().id));
            }
        }
        var built=new ArrayList<Assembly>();
        for(var entry:parts.entrySet()){
            ModelPart group=new ModelPart(List.of(),entry.getValue());
            var builder=new VehicleWreckShape.Builder();
            var v=new Vector3f();
            group.visit(new PoseStack(),(pose,path,index,cube)->{
                double mass=(cube.maxX-cube.minX)*(cube.maxY-cube.minY)*(cube.maxZ-cube.minZ)/4096.;
                for(int i=0;i<8;i++){
                    v.set((i&1)==0?cube.minX:cube.maxX,(i&2)==0?cube.minY:cube.maxY,(i&4)==0?cube.minZ:cube.maxZ);
                    pose.pose().transformPosition(v.mul(1/16f));
                    builder.point(v.x,v.y,v.z,mass);
                }
            });
            built.add(new Assembly(entry.getKey(),group,builder.build(),builder.cubes()));
        }
        assemblies=List.copyOf(built);
        parts.clear();
    }
    public List<Assembly> assemblies(){return assemblies;}
    private void add(Piece id,String name,ModelPart part){
        if(parts.computeIfAbsent(id,k->new LinkedHashMap<>()).put(name,part)!=null)
            throw new IllegalArgumentException("duplicate wreck part "+name);
    }
    /** Reuse the original local-to-chassis transform for a subset of children. */
    private void group(Piece id,String name,ModelPart parent,Map<String,ModelPart> children){
        var local=new ModelPart(List.of(),children);
        local.copyFrom(parent);
        add(id,name,local);
    }

    private void ground(ModelPart root,JsonObject asset){
        var type=event.type();
        ModelPart body=root.getChild("body");
        var cut=new EnumMap<Piece,Map<String,ModelPart>>(Piece.class);
        ModelPart belt=type==Chassis.TANK?body.getChild(track):null;
        for(var raw:asset.getAsJsonArray("parts")){
            var spec=raw.getAsJsonObject();
            if(spec.has("bind"))continue; // the grip already rides on the shoe's ModelPart
            String name=spec.get("name").getAsString();
            String parent=spec.get("parent").getAsString();
            if(parent.equals("body"))add(plate(name),name,body.getChild(name));
            else if(belt!=null&&parent.equals(track)){
                var shoe=belt.getChild(name);
                Piece piece=HULL;
                if(spec.has("link")&&shoe.y>0)
                    piece=shoe.z>18?TRACK_FRONT:shoe.z< -18?TRACK_BACK:TRACK_MIDDLE;
                cut.computeIfAbsent(piece,k->new LinkedHashMap<>()).put(name,shoe);
            }
        }
        int axle=axle(event);
        for(var raw:asset.getAsJsonArray("bones")){
            var bone=raw.getAsJsonObject();
            String name=bone.get("name").getAsString();
            if(name.equals("root"))continue;
            String parent=bone.get("parent").getAsString();
            if(belt!=null&&parent.equals(track)){
                Piece piece=name.equals(track+"_wheel_"+axle)?WHEEL:HULL;
                cut.computeIfAbsent(piece,k->new LinkedHashMap<>()).put(name,belt.getChild(name));
            }
            if(!parent.equals("body"))continue;
            if(belt!=null&&name.equals(track))continue;
            var branch=body.getChild(name);
            Piece piece=HULL;
            if(type==Chassis.TANK&&name.equals("turret_yaw"))piece=TURRET;
            if(type==Chassis.APC){
                if(name.equals("door_rear"))piece=RAMP;
                if(name.equals("turret_yaw")){
                    branch.getChild("gun_pitch").xRot+=.23f;
                    branch.getChild("hatch_gunner").xRot=-1.08f;
                    branch.zRot=-.099f*event.side();
                }
                // The damaged bogie folds into the wheel well. Its shorter support
                // height lets the rigid hull actually list toward that side.
                if(name.equals(track)){branch.y+=3.3f;branch.yScale=.57f;}
            }
            if(type==Chassis.TRUCK){
                if(name.equals("door_"+side))piece=DOOR;
                if(name.equals(side+"_wheel_1"))piece=WHEEL;
                else if(name.endsWith("_wheel_1"))branch.y+=4.6f;
                if(name.equals("door_rear"))branch.xRot=-.78f;
            }
            add(piece,name,branch);
        }
        if(belt!=null)cut.forEach((piece,map)->group(piece,track,belt,map));
    }

    private Piece plate(String name){
        if(event.type()==Chassis.TRUCK){
            if(name.equals("hood_facet")||name.startsWith("grille")||name.startsWith("radiator_slat")
                    ||name.equals("front_bumper")||name.equals("winch_drum"))return BONNET;
            if(name.equals("canopy_top")||name.startsWith("canopy_")||name.startsWith(side+"_canopy_")
                    ||name.equals(side+"_canvas_side"))return TARP;
            return HULL;
        }
        if(!name.startsWith(side+"_"))return HULL;
        String suffix=name.substring(side.length()+1);
        if(event.type()==Chassis.TANK) {
            if(suffix.equals("fender_fore"))return SKIRT_FRONT;
            if(suffix.equals("fender_aft"))return SKIRT_REAR;
            if(suffix.startsWith("skirt_")){
                int slot=Character.digit(suffix.charAt(suffix.length()-1),10);
                return slot<2?SKIRT_REAR:slot>3?SKIRT_FRONT:SKIRT;
            }
            return HULL;
        }
        if(suffix.startsWith("skirt_")||suffix.equals("front_shield"))return ARMOUR_FRONT;
        if(suffix.startsWith("passenger_armour_")||suffix.startsWith("firing_port_")||suffix.startsWith("port_brow_"))
            return suffix.endsWith("_0")?ARMOUR_REAR:ARMOUR_MIDDLE;
        if(suffix.equals("rear_shield")||suffix.startsWith("ramp_bolt_"))return ARMOUR_REAR;
        return HULL;
    }

    private void air(ModelPart root,JsonObject asset){
        var body=root.getChild("body");
        var rotor=root.getChild("rotor");
        var hub=new LinkedHashMap<String,ModelPart>();
        for(var raw:asset.getAsJsonArray("parts")){
            var spec=raw.getAsJsonObject();
            String parent=spec.get("parent").getAsString();
            String name=spec.get("name").getAsString();
            if(parent.equals("body")){
                boolean tail=name.startsWith("tail_")||name.contains("tailplane")||name.contains("_tail_")
                        ||name.equals("fin_root")||name.equals("trailing_fin");
                boolean wing=name.equals("wing_spar_"+event.side())||name.startsWith(event.side()+"_spar_")
                        ||name.equals(event.side()+"_wing_lamp");
                add(tail?TAIL:wing?POD:HULL,name,body.getChild(name));
            }else if(parent.equals("rotor")&&rotor.hasChild(name))hub.put(name,rotor.getChild(name));
        }
        group(HUB,"hub",rotor,hub);
        var blades=List.of(BLADE_0,BLADE_1,BLADE_2,BLADE_3);
        for(int i=0;i<blades.size();i++){
            String name="spoke_"+i;
            group(blades.get(i),name,rotor,Map.of(name,rotor.getChild(name)));
        }
        for(String bone:asset.getAsJsonObject("bones").keySet()){
            if(bone.equals("body")||bone.equals("rotor"))continue;
            if(bone.startsWith("hellfire_")){
                int mount=bone.startsWith("hellfire_-")?-1:1;
                int slot=Character.digit(bone.charAt(bone.length()-1),10);
                if(!com.codex.blacklight.military.aircraft.HelicopterHellfireRack.loaded(mount,slot,event.hit().remainingMissiles()))continue;
            }
            var branch=root.getChild(bone);
            Piece piece=HULL;
            if(bone.equals("tail_rotor"))piece=TAIL;
            if(bone.equals("door_"+side))piece=DOOR;
            if(bone.equals("pod_"+side)||bone.equals("rapid_"+side)
                    ||bone.startsWith("hellfire_"+event.side()+"_"))piece=POD;
            if(bone.equals("cockpit_"+side))branch.yRot=-event.side()*.8f;
            if(bone.startsWith("gear_")){branch.y+=3;branch.yScale=.65f;}
            add(piece,bone,branch);
        }
    }
}
