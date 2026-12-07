package com.codex.blacklight.client.model;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.world.phys.Vec3;
import com.google.gson.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.joml.Vector3f;

/** Bakes the authored vehicle resource directly; all mounts share the server's coordinate system. */
public final class MilitaryVehicleModel {
    private final ModelPart root;
    private final Map<String,ModelPart> bones=new LinkedHashMap<>();
    private final Map<String,String> parents=new LinkedHashMap<>();
    private final Map<String,Vec3> pivots=new LinkedHashMap<>();
    private final Map<String,List<ModelPart>> skin=new LinkedHashMap<>();
    private List<com.codex.blacklight.military.vehicle.VehicleDeformation.Dent> dents=List.of();
    private final JsonObject anchors;
    private final List<ModelPart> primaryBarrel=new ArrayList<>(),secondaryBarrel=new ArrayList<>(),grounded=new ArrayList<>();
    private final List<ModelPart> leftWheels=new ArrayList<>(),rightWheels=new ArrayList<>();
    private final List<ModelPart> leftTreads=new ArrayList<>(),rightTreads=new ArrayList<>();
    private final ModelPart frontLeftWheel,frontRightWheel;
    private final double wheelRadius,treadPitch;
    private double primaryRecoil,secondaryRecoil;

    public MilitaryVehicleModel(String chassis) {
        JsonObject document;
        try(var input=MilitaryVehicleModel.class.getResourceAsStream("/assets/blacklight/military/vehicle-models.json")) {
            if(input==null)throw new IllegalArgumentException("Missing vehicle model asset");
            document=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject();
        } catch(java.io.IOException failure) { throw new IllegalArgumentException("Cannot read vehicle model asset",failure); }
        var entries=document.getAsJsonObject("chassis");
        if(document.get("schemaVersion").getAsInt()!=1 || !entries.has(chassis))throw new IllegalArgumentException("Unknown vehicle model: "+chassis);
        var asset=entries.getAsJsonObject(chassis);anchors=asset.getAsJsonObject("anchors");
        var mesh=new MeshDefinition();var definitions=new LinkedHashMap<String,PartDefinition>();
        definitions.put("root",mesh.getRoot());pivots.put("root",Vec3.ZERO);
        for(var raw:asset.getAsJsonArray("bones")) {
            var bone=raw.getAsJsonObject();String name=bone.get("name").getAsString();
            if(name.equals("root"))continue;
            String parent=bone.get("parent").getAsString();var offset=vector(bone.getAsJsonArray("pivot"));
            var owner=definitions.get(parent);
            if(owner==null || definitions.containsKey(name))throw new IllegalArgumentException("Invalid bone hierarchy: "+name);
            definitions.put(name,owner.addOrReplaceChild(name,CubeListBuilder.create(),PartPose.offset((float)offset.x,(float)offset.y,(float)offset.z)));
            parents.put(name,parent);pivots.put(name,pivots.get(parent).add(offset.scale(1/16.0)));
        }
        double detectedRadius=0;
        var leftTreadEntries=new ArrayList<Map.Entry<Integer,ModelPart>>();
        var rightTreadEntries=new ArrayList<Map.Entry<Integer,ModelPart>>();
        double leftTreadZ0=Double.NaN,leftTreadZ1=Double.NaN;
        for(var raw:asset.getAsJsonArray("parts")) {
            var part=raw.getAsJsonObject();var box=part.getAsJsonArray("box");var uv=part.getAsJsonArray("uv");
            var owner=definitions.get(part.get("parent").getAsString());
            if(owner==null)throw new IllegalArgumentException("Unknown geometry owner");
            owner.addOrReplaceChild(part.get("name").getAsString(),CubeListBuilder.create().texOffs(uv.get(0).getAsInt(),uv.get(1).getAsInt())
                    .addBox(box.get(0).getAsFloat(),box.get(1).getAsFloat(),box.get(2).getAsFloat(),box.get(3).getAsFloat(),box.get(4).getAsFloat(),box.get(5).getAsFloat()),PartPose.ZERO);
            if(detectedRadius==0 && part.get("name").getAsString().endsWith("_tire_vertical")) {
                detectedRadius=box.get(4).getAsDouble()/32.0;
            }
            String pName=part.get("name").getAsString();
            if(pName.equals("track_left_tread_0"))leftTreadZ0=box.get(2).getAsDouble();
            if(pName.equals("track_left_tread_1"))leftTreadZ1=box.get(2).getAsDouble();
        }
        this.wheelRadius=detectedRadius>0.05?detectedRadius:0.5;
        this.treadPitch=(Double.isFinite(leftTreadZ0)&&Double.isFinite(leftTreadZ1)&&Math.abs(leftTreadZ1-leftTreadZ0)>0.1)?Math.abs(leftTreadZ1-leftTreadZ0):0.0;
        root=LayerDefinition.create(mesh,document.get("textureWidth").getAsInt(),document.get("textureHeight").getAsInt()).bakeRoot();
        bones.put("root",root);
        for(var entry:parents.entrySet())bones.put(entry.getKey(),bones.get(entry.getValue()).getChild(entry.getKey()));
        for(var raw:asset.getAsJsonArray("parts")){
            var p=raw.getAsJsonObject();String name=p.get("name").getAsString();
            String parent=p.get("parent").getAsString();
            ModelPart child=bones.get(parent).getChild(name);
            skin.computeIfAbsent(parent,key->new ArrayList<>()).add(child);
            if(name.startsWith("track_left_tread_")){
                leftTreadEntries.add(Map.entry(Integer.parseInt(name.substring("track_left_tread_".length())),child));
            } else if(name.startsWith("track_right_tread_")){
                rightTreadEntries.add(Map.entry(Integer.parseInt(name.substring("track_right_tread_".length())),child));
            }
            if(!parent.equals("gun_pitch"))continue;
            if(name.startsWith("main_barrel")||name.equals("main_muzzle"))primaryBarrel.add(child);
            if(name.equals("roof_gun_barrels")||name.equals("roof_gun_muzzle"))secondaryBarrel.add(child);
        }
        leftTreadEntries.sort(Map.Entry.comparingByKey());
        rightTreadEntries.sort(Map.Entry.comparingByKey());
        for(var e:leftTreadEntries)leftTreads.add(e.getValue());
        for(var e:rightTreadEntries)rightTreads.add(e.getValue());
        for(var e:parents.entrySet()){
            String bName=e.getKey();
            if(e.getValue().equals("body")&&(bName.startsWith("track_")||bName.contains("wheel")))grounded.add(bones.get(bName));
            if(bName.startsWith("left_wheel_")||bName.startsWith("track_left_wheel_"))leftWheels.add(bones.get(bName));
            else if(bName.startsWith("right_wheel_")||bName.startsWith("track_right_wheel_"))rightWheels.add(bones.get(bName));
        }
        frontLeftWheel=bones.get("left_wheel_1");
        frontRightWheel=bones.get("right_wheel_1");
    }
    public double wheelRadius() { return wheelRadius; }
    public double treadPitch() { return treadPitch; }
    private static Vec3 vector(JsonArray value) { return new Vec3(value.get(0).getAsDouble(),value.get(1).getAsDouble(),value.get(2).getAsDouble()); }
    private static void finite(double value) { if(!Double.isFinite(value) || Math.abs(value)>360000)throw new IllegalArgumentException("Invalid vehicle model pose"); }
    public ModelPart root() { return root; }
    public void deformation(List<com.codex.blacklight.military.vehicle.VehicleDeformation.Dent> value){dents=value;}
    public void render(PoseStack stack,com.mojang.blaze3d.vertex.VertexConsumer out,int light,int overlay){
        if(dents.isEmpty()){root.render(stack,out,light,overlay);return;}
        renderBone("root",stack,out,light,overlay);
    }
    private void renderBone(String name,PoseStack stack,com.mojang.blaze3d.vertex.VertexConsumer out,int light,int overlay){
        var bone=bones.get(name);if(!bone.visible)return;
        stack.pushPose();bone.translateAndRotate(stack);
        var local=dents.stream().filter(d->d.bone().equals(name)).toList();
        var deformed=local.isEmpty()?out:new com.codex.blacklight.client.vehicle.VehicleDentMesh(out,stack,local);
        for(var part:skin.getOrDefault(name,List.of()))part.render(stack,deformed,light,overlay);
        for(var child:parents.entrySet())if(child.getValue().equals(name))renderBone(child.getKey(),stack,out,light,overlay);
        stack.popPose();
    }
    public void pose(double turretYaw,double pitch,double wheelTravel) {
        pose(turretYaw,pitch,wheelTravel,wheelTravel,0,0,0);
    }
    public void pose(double turretYaw,double pitch,double leftTravel,double rightTravel,double steerRad,double jitterPhase,double jitterAmp) {
        finite(turretYaw);finite(pitch);finite(leftTravel);finite(rightTravel);finite(steerRad);finite(jitterPhase);finite(jitterAmp);
        root.getAllParts().forEach(ModelPart::resetPose);
        primaryRecoil=secondaryRecoil=0;
        if(bones.containsKey("turret_yaw"))bones.get("turret_yaw").yRot=(float)Math.toRadians(turretYaw);
        if(bones.containsKey("gun_pitch"))bones.get("gun_pitch").xRot=(float)Math.toRadians(pitch);
        float leftRot=(float)(leftTravel/wheelRadius),rightRot=(float)(rightTravel/wheelRadius);
        for(int i=0;i<leftWheels.size();i++){
            var w=leftWheels.get(i);w.xRot=leftRot;
            if(jitterAmp>0)w.y+=(float)(Math.sin(jitterPhase+i*1.73)*jitterAmp*16.0);
        }
        for(int i=0;i<rightWheels.size();i++){
            var w=rightWheels.get(i);w.xRot=rightRot;
            if(jitterAmp>0)w.y+=(float)(Math.sin(jitterPhase+i*1.73+.85)*jitterAmp*16.0);
        }
        if(frontLeftWheel!=null&&frontRightWheel!=null&&Math.abs(steerRad)>1e-4){
            double clamped=net.minecraft.util.Mth.clamp(steerRad,-.55,.55);
            if(clamped>0){
                frontRightWheel.yRot=(float)(clamped*1.12);
                frontLeftWheel.yRot=(float)(clamped*.90);
            } else {
                frontLeftWheel.yRot=(float)(clamped*1.12);
                frontRightWheel.yRot=(float)(clamped*.90);
            }
        }
        if(treadPitch>0){
            double leftShift=wrapCentered(-leftTravel*16.0,treadPitch);
            for(var p:leftTreads)p.z+=(float)leftShift;
            double rightShift=wrapCentered(-rightTravel*16.0,treadPitch);
            for(var p:rightTreads)p.z+=(float)rightShift;
        }
    }
    private static double wrapCentered(double value,double period) {
        double m=value%period;
        if(m>=period*.5)m-=period;
        else if(m<-period*.5)m+=period;
        return m;
    }
    public void feedback(com.codex.blacklight.military.vehicle.VehicleFeedbackMotion.Pose pose){
        primaryRecoil=pose.primaryRecoil();secondaryRecoil=pose.secondaryRecoil();
        for(var part:primaryBarrel)part.z-=(float)(primaryRecoil*16);
        for(var part:secondaryBarrel)part.z-=(float)(secondaryRecoil*16);
        var body=bones.get("body");if(body==null)return;
        body.xRot=(float)Math.toRadians(pose.pitch());body.zRot=(float)Math.toRadians(pose.roll());body.y=(float)(pose.heave()*16);
        // Suspension moves the sprung body; tracks and wheels keep their contact with the ground.
        var inverse=new org.joml.Quaternionf().rotationZYX(body.zRot,0,body.xRot).invert();
        for(var part:grounded){
            var at=inverse.transform(new Vector3f(part.x,part.y-body.y,part.z));part.setPos(at.x,at.y,at.z);
            var q=new org.joml.Quaternionf(inverse).mul(new org.joml.Quaternionf().rotationZYX(part.zRot,part.yRot,part.xRot));
            var m=new org.joml.Matrix3f().set(q);float y=(float)Math.asin(net.minecraft.util.Mth.clamp(-m.m02(),-1,1));
            part.setRotation((float)Math.atan2(m.m12(),m.m22()),y,(float)Math.atan2(m.m01(),m.m00()));
        }
    }
    public Vec3 anchorWorld(String name,Vec3 origin,double bodyYaw) {
        finite(bodyYaw);
        if(origin==null || !Double.isFinite(origin.x) || !Double.isFinite(origin.y) || !Double.isFinite(origin.z) || !anchors.has(name))throw new IllegalArgumentException("Invalid vehicle model mount: "+name);
        var anchor=anchors.getAsJsonObject(name);String frame=anchor.get("frame").getAsString();
        var point=vector(anchor.getAsJsonArray("position")).subtract(pivots.get(frame));
        if(name.equals("muzzle_primary"))point=point.add(0,0,-primaryRecoil);
        if(name.equals("muzzle_secondary")&&!secondaryBarrel.isEmpty())point=point.add(0,0,-secondaryRecoil);
        var chain=new ArrayDeque<String>();for(String current=frame;current!=null;current=parents.get(current))chain.addFirst(current);
        var stack=new PoseStack();stack.mulPose(Axis.YP.rotationDegrees((float)bodyYaw));
        for(String bone:chain)bones.get(bone).translateAndRotate(stack);
        var local=stack.last().pose().transformPosition(new Vector3f((float)point.x,(float)point.y,(float)point.z));
        return origin.add(local.x,local.y,local.z);
    }
    /** Destruction uses the authored mesh; detached pieces never become inventory or entities. */
    public ModelPart wreckPose(float age,float turret,float pitch,long seed){
        pose(turret,pitch,0);float side=(seed&1)==0?1:-1;
        bones.get("body").yScale=.82F;
        for(String name:new String[]{"door_left","door_right","door_rear"})if(bones.containsKey(name)){
            var part=bones.get(name);float direction=name.equals("door_left")?-1:1;
            VehicleWreckPose.fragment(part,age,new Vec3(direction*2.1,2.9,-.7),-.45F,direction*1.1F);
        }
        for(String name:new String[]{"left_wheel_1","right_wheel_3"})if(bones.containsKey(name))
            VehicleWreckPose.fragment(bones.get(name),age,new Vec3(name.startsWith("left")?-2:2,2.2,1),0,.85F);
        if(bones.containsKey("turret_yaw"))VehicleWreckPose.fragment(bones.get("turret_yaw"),age,new Vec3(side*.9,2.5,-.5),-.18F,side*.23F);
        for(String name:new String[]{"hatch_commander","hatch_gunner"})if(bones.containsKey(name))bones.get(name).xRot=-1.35F;
        if(bones.containsKey("track_left")){bones.get("track_left").x-=5;bones.get("track_left").zRot=.12F;}
        if(bones.containsKey("gun_pitch"))bones.get("gun_pitch").xRot+=.2F;
        return root;
    }
}
