package com.codex.blacklight.client.model;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.client.vehicle.VehicleDentMesh;
import com.codex.blacklight.military.vehicle.VehicleDeformation.Dent;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.google.gson.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.geom.builders.*;

/** Positive-Y authored cabin with separate main/tail rotors and sliding doors. */
public final class HelicopterModel {
    private final ModelPart root;
    private final ModelPart[] resetParts;
    private final ModelPart[] blades=new ModelPart[4];
    private final ModelPart[] wheels=new ModelPart[3];
    private final ModelPart[] missiles=new ModelPart[8];
    private final ModelPart mainRotor,tailRotor,gun,barrels,leftDoor,rightDoor;
    private final BlackwatchParts[] renderParts;
    private final Map<ModelPart,BlackwatchParts> byPart;
    private final Map<String,ModelPart> bones=new LinkedHashMap<>();
    private static final JsonObject DOCUMENT=readDocument();
    static JsonObject breakupAsset(){return DOCUMENT;}
    private static JsonObject readDocument(){
        try(var input=HelicopterModel.class.getResourceAsStream("/assets/blacklight/military/helicopter-model.json")){
            if(input==null)throw new IllegalStateException("Missing helicopter mesh");
            return JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject();
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
    ModelPart breakupRoot(float yaw,float pitch,float angle){
        mainRotor.yRot=angle;
        tailRotor.xRot=-angle*2.1f;
        gun.yRot=(float)Math.toRadians(yaw);
        gun.xRot=(float)Math.toRadians(pitch);
        return root;
    }
    public HelicopterModel(){
        this(true);
    }

    HelicopterModel(boolean articulated) {
        var data=DOCUMENT;
        var mesh=new MeshDefinition();var bones=new HashMap<String,PartDefinition>();
        for(var entry:data.getAsJsonObject("bones").entrySet()){
            var v=entry.getValue().getAsJsonArray();bones.put(entry.getKey(),mesh.getRoot().addOrReplaceChild(entry.getKey(),CubeListBuilder.create(),PartPose.offset(v.get(0).getAsFloat()*16,v.get(1).getAsFloat()*16,v.get(2).getAsFloat()*16)));
        }
        var feather=new PartDefinition[4];
        for(int i=0;i<4;i++){
            var spoke=bones.get("rotor").addOrReplaceChild("spoke_"+i,CubeListBuilder.create(),
                    PartPose.rotation(0,(float)(Math.PI*.5*i),0));
            feather[i]=spoke.addOrReplaceChild("feather",CubeListBuilder.create(),PartPose.ZERO);
        }
        var drum=bones.get("gun").addOrReplaceChild("drum",CubeListBuilder.create(),PartPose.ZERO);
        for(var raw:data.getAsJsonArray("parts")){
            var p=raw.getAsJsonObject();var b=p.getAsJsonArray("box").deepCopy();var uv=p.getAsJsonArray("uv");var pose=PartPose.ZERO;
            if(p.has("rotation")){
                var r=p.getAsJsonObject("rotation");float angle=(float)Math.toRadians(r.get("degrees").getAsFloat());String axis=r.get("axis").getAsString();
                pose=PartPose.rotation(axis.equals("x")?angle:0,axis.equals("y")?angle:0,axis.equals("z")?angle:0);
                if(r.has("origin")){
                    var origin=r.getAsJsonArray("origin");float x=origin.get(0).getAsFloat()*16,y=origin.get(1).getAsFloat()*16,z=origin.get(2).getAsFloat()*16;
                    b.set(0,new JsonPrimitive(b.get(0).getAsFloat()-x));b.set(1,new JsonPrimitive(b.get(1).getAsFloat()-y));b.set(2,new JsonPrimitive(b.get(2).getAsFloat()-z));
                    pose=PartPose.offsetAndRotation(x,y,z,axis.equals("x")?angle:0,axis.equals("y")?angle:0,axis.equals("z")?angle:0);
                }
            }
            String name=p.get("name").getAsString();
            var owner=bones.get(p.get("parent").getAsString());
            if(name.startsWith("rotor_blade_")||name.startsWith("rotor_tip_")||name.startsWith("blade_mark_")||name.startsWith("blade_spar_")){
                owner=feather[Integer.parseInt(name.substring(name.lastIndexOf('_')+1))];
                pose=PartPose.ZERO; // azimuth now lives on the spoke
            }
            if(name.startsWith("gun_barrel_")||name.equals("gun_band")||name.equals("gun_flange")||name.equals("gun_forward_collar"))owner=drum;
            owner.addOrReplaceChild(name,CubeListBuilder.create().texOffs(uv.get(0).getAsInt(),uv.get(1).getAsInt())
                    .addBox(b.get(0).getAsFloat(),b.get(1).getAsFloat(),b.get(2).getAsFloat(),b.get(3).getAsFloat(),b.get(4).getAsFloat(),b.get(5).getAsFloat()),pose);
        }
        // A fixed rung under the cheek and a short grab rail ahead of
        // the opening. Both stay on the fuselage as the canopy swings.
        var body=bones.get("body");
        for(int side:new int[]{-1,1}){
            var rung=CubeListBuilder.create();
            float plate=side<0?-30.6f:19.3f;
            rung.texOffs(531,2).addBox(plate,9.34f,40.2f,11.3f,1.04f,11.7f);
            rung.texOffs(62,346).addBox(side<0?-30.8f:29.45f,9.23f,40.1f,1.35f,1.22f,11.9f);
            for(float z:new float[]{41.08f,49.15f})
                rung.texOffs(838,318).addBox(side<0?-22.1f:18.36f,10.31f,z,3.74f,8.77f,1.82f);
            for(float z:new float[]{42.1f,45.7f,49.3f})
                rung.texOffs(418,237).addBox(plate+.34f,10.36f,z,9.96f,.24f,.79f);
            float bar=side<0?-24.6f:23.15f;
            rung.texOffs(62,346).addBox(bar,26.4f,44.5f,1.45f,9.62f,1.38f);
            for(float y:new float[]{26.2f,34.53f})
                rung.texOffs(838,318).addBox(side<0?-24.84f:19.1f,y,43.65f,5.74f,1.65f,2.53f);
            body.addOrReplaceChild("entry_rail_"+side,rung,PartPose.ZERO);
        }
        root=LayerDefinition.create(mesh,data.get("textureWidth").getAsInt(),data.get("textureHeight").getAsInt()).bakeRoot();
        for(String name:data.getAsJsonObject("bones").keySet())this.bones.put(name,root.getChild(name));
        mainRotor=root.getChild("rotor");tailRotor=root.getChild("tail_rotor");
        gun=root.getChild("gun");barrels=gun.getChild("drum");
        leftDoor=root.getChild("door_left");rightDoor=root.getChild("door_right");
        wheels[0]=root.getChild("gear_nose");wheels[1]=root.getChild("gear_port");wheels[2]=root.getChild("gear_starboard");
        for(int i=0;i<4;i++){
            blades[i]=mainRotor.getChild("spoke_"+i).getChild("feather");
            missiles[i]=root.getChild("hellfire_-1_"+i);
            missiles[4+i]=root.getChild("hellfire_1_"+i);
        }
        var dynamic=new ArrayList<>(this.bones.values());
        dynamic.add(root);dynamic.add(barrels);Collections.addAll(dynamic,blades);
        resetParts=dynamic.toArray(ModelPart[]::new);
        renderParts=articulated && (Object)root instanceof com.codex.blacklight.mixin.client.ModelPartChildrenAccessor
                ?BlackwatchParts.collect(List.of(root),List.of()):null;
        byPart=BlackwatchParts.index(renderParts);
    }
    public ModelPart pose(BlackwatchHelicopter entity,float partial){
        for(var part:resetParts)part.resetPose();
        var motion=entity.mechanics();
        float angle=motion.main(partial),load=motion.load(partial);
        mainRotor.yRot=angle;
        tailRotor.xRot=-angle*2.1F;
        // Feather and cone in each blade's own radial frame. The swashplate
        // raises the advancing and retreating sides in opposite phases.
        float bank=(float)Math.toRadians(entity.bank());
        float cyclic=Math.max(-.026f,Math.min(.026f,bank*.085f));
        for(int i=0;i<blades.length;i++){
            double phase=angle+i*Math.PI*.5;
            float wave=(float)Math.sin(phase);
            blades[i].zRot=-.032f+load*(.081f+cyclic*wave-motion.nose(partial)*.42f*(float)Math.cos(phase));
            blades[i].xRot=load*(.124f+.028f*(float)Math.cos(phase));
        }
        float door=motion.door(partial);
        float standOff=Math.min(1,door*5)*1.28f;
        leftDoor.z-=31*door;rightDoor.z-=31*door;
        leftDoor.x-=standOff;rightDoor.x+=standOff;
        for(int i=0;i<wheels.length;i++){
            wheels[i].y+=motion.gear(partial,i==0);
            wheels[i].xRot=motion.wheels(partial)*(i==0?.425f/.35f:1);
        }
        gun.yRot=(float)Math.toRadians(motion.yaw(partial));
        gun.xRot=(float)Math.toRadians(motion.pitch(partial));
        barrels.zRot=motion.barrel(partial);
        barrels.z-=motion.recoil();
        boolean owned=entity.pilot().owned();
        int rockets=entity.controlData().getInt("Rockets");
        for(int i=0;i<missiles.length;i++){
            missiles[i].visible=!owned||com.codex.blacklight.military.aircraft.HelicopterHellfireRack.loaded(i<4?-1:1,i%4,rockets);
        }
        var hijack=entity.pilot().hijack();
        if(hijack.active()){
            var canopy=root.getChild(hijack.side()<0?"cockpit_left":"cockpit_right");
            float hinge=hijack.side()*1.86f*hijack.openness(partial);
            // Swing around the upper frame. The lower hinge in the mesh would intersect the seated pilot.
            canopy.zRot=hinge;
            canopy.x+=20.48F*(float)Math.sin(hinge);
            canopy.y+=20.48F*(1-(float)Math.cos(hinge));
        }
        return root;
    }
    public void render(PoseStack stack,VertexConsumer out,int light,int overlay,List<Dent> dents){
        // Rigid, undamaged geometry only. Dents need the per-bone vertex decorator.
        if(dents.isEmpty()){
            if(renderParts!=null&&com.codex.blacklight.client.renderer.ShaderQuads.vehicleConsumer(out)){
                try(var page=com.codex.blacklight.client.renderer.ShaderQuads.beginModel(out)){
                    if(page!=null||com.codex.blacklight.client.renderer.ShaderQuads.plain(out)){
                        boolean far=page!=null&&com.codex.blacklight.client.renderer.CrowdDetail.distant(out,stack.last().pose());
                        boolean cull=page!=null && com.codex.blacklight.client.renderer.CrowdDetail.opaqueView(out,stack.last().pose());
                        for(var part:renderParts)part.drawHull(stack,out,light,overlay,far,cull);
                        return;
                    }
                }
            }
            root.render(stack,out,light,overlay);
            return;
        }
        var local=new java.util.ArrayList<Dent>();
        for(var entry:bones.entrySet()){
            var bone=entry.getValue();if(!bone.visible)continue;
            local.clear();
            for(var dent:dents)if(dent.bone().equals(entry.getKey()))local.add(dent);
            var prepared=byPart.get(bone);
            boolean baked=prepared!=null&&out instanceof com.mojang.blaze3d.vertex.BufferBuilder;
            // The downstream consumer owns the shader layout. Deform first, then
            // append each complete quad to that page, including the bent cells.
            try(var page=baked?com.codex.blacklight.client.renderer.ShaderQuads.beginModel(out):null){
                var vertices=out;
                if(!local.isEmpty()){
                    stack.pushPose();
                    try{
                        bone.translateAndRotate(stack);
                        vertices=new VehicleDentMesh(out,stack,local,page);
                    }finally{stack.popPose();}
                }
                if(baked)prepared.draw(stack,vertices,light,overlay,1,1,1,1,false,false);
                else bone.render(stack,vertices,light,overlay);
            }
        }
    }
}
