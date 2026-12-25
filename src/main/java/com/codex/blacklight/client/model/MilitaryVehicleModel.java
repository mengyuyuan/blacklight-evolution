package com.codex.blacklight.client.model;

import com.codex.blacklight.military.vehicle.VehicleAccessMotion;
import com.codex.blacklight.military.vehicle.VehicleSuspension;
import com.codex.blacklight.military.vehicle.VehicleAccessMotion.Port;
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
    private final BlackwatchParts[] renderParts;
    private final Map<ModelPart,BlackwatchParts> byPart;
    private final Map<String,ModelPart> bones=new LinkedHashMap<>();
    private final Map<String,String> parents=new LinkedHashMap<>();
    private final Map<String,Vec3> pivots=new LinkedHashMap<>();
    private final Map<String,List<ModelPart>> skin=new LinkedHashMap<>();
    private List<com.codex.blacklight.military.vehicle.VehicleDeformation.Dent> dents=List.of();
    private final JsonObject anchors;
    private final List<ModelPart> primaryBarrel=new ArrayList<>(),secondaryBarrel=new ArrayList<>(),grounded=new ArrayList<>();
    private record Wheel(ModelPart part,double radius,boolean sprung) {}
    private final List<Wheel> leftWheels=new ArrayList<>(),rightWheels=new ArrayList<>();
    private final double steeringRatio;
    private final VehicleSuspension.Layout runningGear;
    public VehicleSuspension.Layout runningGear(){return runningGear;}
    private final TrackLoop leftBelt,rightBelt;
    private final Map<String,List<String>> children=new HashMap<>();
    private final List<ModelPart> resetParts=new ArrayList<>();
    private final List<ModelPart> flaps=new ArrayList<>();
    private ModelPart aerial;
    private final List<ModelPart> fasteners=new ArrayList<>();
    private boolean far;
    private final ModelPart frontLeftWheel,frontRightWheel;
    private final double wheelRadius,treadPitch;
    private double primaryRecoil,secondaryRecoil;

    private static final JsonObject DOCUMENT=readDocument();
    private static JsonObject readDocument() {
        try(var input=MilitaryVehicleModel.class.getResourceAsStream("/assets/blacklight/military/vehicle-models.json")) {
            if(input==null)throw new IllegalArgumentException("Missing vehicle model asset");
            return JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject();
        } catch(java.io.IOException failure) { throw new IllegalArgumentException("Cannot read vehicle model asset",failure); }
    }

    public MilitaryVehicleModel(String chassis) {
        this(chassis, true);
    }

    MilitaryVehicleModel(String chassis, boolean articulated) {
        var document=DOCUMENT;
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
            children.computeIfAbsent(parent,key->new ArrayList<>()).add(name);
            parents.put(name,parent);pivots.put(name,pivots.get(parent).add(offset.scale(1/16.0)));
        }
        wheelRadius=asset.get("wheelRadius").getAsDouble();
        if(!Double.isFinite(wheelRadius)||wheelRadius<.05)throw new IllegalArgumentException("Invalid wheel radius");
        var track=asset.getAsJsonObject("track");
        leftBelt=track==null?null:new TrackLoop(track,pivots.get("track_left").y);
        rightBelt=track==null?null:new TrackLoop(track,pivots.get("track_right").y);
        treadPitch=leftBelt==null?0:leftBelt.pitch;

        // A shoe and its grip are one rigid ModelPart. No matrix or vertex
        // duplication is needed to orbit the two materials together.
        var bindings=new HashMap<String,List<JsonObject>>();
        for(var raw:asset.getAsJsonArray("parts")) {
            var p=raw.getAsJsonObject();
            if(p.has("bind"))bindings.computeIfAbsent(p.get("bind").getAsString(),key->new ArrayList<>()).add(p);
        }
        for(var raw:asset.getAsJsonArray("parts")) {
            var part=raw.getAsJsonObject();
            if(part.has("bind"))continue;
            String name=part.get("name").getAsString();
            var owner=definitions.get(part.get("parent").getAsString());
            if(owner==null)throw new IllegalArgumentException("Unknown geometry owner");
            Vec3 origin=part.has("origin")?vector(part.getAsJsonArray("origin")):Vec3.ZERO;
            var pose=PartPose.ZERO;
            if(part.has("rotation")){
                var rot=vector(part.getAsJsonArray("rotation")).scale(Math.PI/180);
                pose=PartPose.offsetAndRotation((float)origin.x,(float)origin.y,(float)origin.z,(float)rot.x,(float)rot.y,(float)rot.z);
            }
            var cubes=CubeListBuilder.create();
            addBox(cubes,part,origin);
            for(var bound:bindings.getOrDefault(name,List.of()))addBox(cubes,bound,origin);
            owner.addOrReplaceChild(name,cubes,pose);
        }
        root=LayerDefinition.create(mesh,document.get("textureWidth").getAsInt(),document.get("textureHeight").getAsInt()).bakeRoot();
        bones.put("root",root);
        for(var entry:parents.entrySet())bones.put(entry.getKey(),bones.get(entry.getValue()).getChild(entry.getKey()));
        for(var raw:asset.getAsJsonArray("parts")){
            var p=raw.getAsJsonObject();
            if(p.has("bind"))continue;
            String name=p.get("name").getAsString();
            String parent=p.get("parent").getAsString();
            ModelPart child=bones.get(parent).getChild(name);
            skin.computeIfAbsent(parent,key->new ArrayList<>()).add(child);
            if(p.has("link")){
                var loop=switch(parent){
                    case "track_left" -> leftBelt;
                    case "track_right" -> rightBelt;
                    default -> throw new IllegalArgumentException("Unknown belt "+parent);
                };
                loop.attach(p.get("link").getAsInt(),child);
            }
            if(name.endsWith("_mudguard"))flaps.add(child);
            if(name.contains("_lug_")||name.contains("_spoke_")||name.contains("_tooth_")||name.endsWith("_index")||name.contains("_hinge_")
                    ||name.contains("_clasp_")||name.contains("_latch_")||name.endsWith("_wiper")
                    ||name.startsWith("cooler_shutter_")||name.startsWith("radiator_slat_")
                    ||name.startsWith("main_barrel_coupler_")||name.contains("_rim_bevel_")){
                fasteners.add(child);
            }
            if(name.equals("antenna")||name.equals("whip_aerial"))aerial=child;
            if(!parent.equals("gun_pitch"))continue;
            if(name.startsWith("main_barrel")||name.equals("main_muzzle"))primaryBarrel.add(child);
            if(name.startsWith("roof_gun_barrels")||name.equals("roof_gun_muzzle"))secondaryBarrel.add(child);
        }
        if(leftBelt!=null){leftBelt.checkComplete();rightBelt.checkComplete();}
        resetParts.addAll(bones.values());
        resetParts.addAll(primaryBarrel);
        resetParts.addAll(secondaryBarrel);
        resetParts.addAll(flaps);
        if(aerial!=null)resetParts.add(aerial);
        for(var e:parents.entrySet()){
            String bName=e.getKey();
            if(e.getValue().equals("body")&&(bName.startsWith("track_")||bName.contains("wheel")))grounded.add(bones.get(bName));
        }
        for(var raw:asset.getAsJsonArray("bones")){
            var spec=raw.getAsJsonObject();
            if(!spec.has("rollingRadius"))continue;
            String name=spec.get("name").getAsString();
            boolean drive=spec.has("mount")&&spec.get("mount").getAsString().equals("drive");
            // Drive exactly one tooth per passing link even after a long run.
            double radius=drive?leftBelt.pitchRadius():spec.get("rollingRadius").getAsDouble();
            if(!(radius>.05&&Double.isFinite(radius)))throw new IllegalArgumentException("Invalid axle "+name);
            var side=name.contains("left_")?leftWheels:rightWheels;
            side.add(new Wheel(bones.get(name),radius,!spec.has("mount")));
        }
        if(leftWheels.size()!=rightWheels.size())throw new IllegalArgumentException("Unpaired vehicle wheels");
        String leftPrefix=leftBelt==null?"left_wheel_":"track_left_wheel_";
        double[] z=new double[leftWheels.size()];
        for(int i=0;i<z.length;i++){
            var name=leftPrefix+(i+1);
            if(bones.get(name)!=leftWheels.get(i).part)
                throw new IllegalArgumentException("Axles must be in station order");
            z[i]=pivots.get(name).z;
        }
        runningGear=new VehicleSuspension.Layout(leftBelt!=null,Math.abs(pivots.get(leftPrefix+1).x),z);
        frontLeftWheel=bones.get("left_wheel_1");
        frontRightWheel=bones.get("right_wheel_1");
        if(frontLeftWheel==null)steeringRatio=0;
        else {
            var front=pivots.get("left_wheel_1");
            double rear=(pivots.get("left_wheel_2").z+pivots.get("left_wheel_3").z)*.5;
            steeringRatio=Math.abs(front.x)/(front.z-rear);
        }
        renderParts=articulated && (Object)root instanceof com.codex.blacklight.mixin.client.ModelPartChildrenAccessor
                ?BlackwatchParts.collect(List.of(root),List.of()):null;
        byPart=BlackwatchParts.index(renderParts);
    }
    private static void addBox(CubeListBuilder cubes,JsonObject part,Vec3 origin){
        var uv=part.getAsJsonArray("uv");
        var box=part.getAsJsonArray("box");
        cubes.texOffs(uv.get(0).getAsInt(),uv.get(1).getAsInt())
                .addBox((float)(box.get(0).getAsDouble()-origin.x),(float)(box.get(1).getAsDouble()-origin.y),
                        (float)(box.get(2).getAsDouble()-origin.z),box.get(3).getAsFloat(),box.get(4).getAsFloat(),box.get(5).getAsFloat());
    }
    public double wheelRadius() { return wheelRadius; }
    public double treadPitch() { return treadPitch; }
    private static Vec3 vector(JsonArray value) { return new Vec3(value.get(0).getAsDouble(),value.get(1).getAsDouble(),value.get(2).getAsDouble()); }
    private static void finite(double value) { if(!Double.isFinite(value) || Math.abs(value)>360000)throw new IllegalArgumentException("Invalid vehicle model pose"); }
    public ModelPart root() { return root; }
    private final Map<String,List<com.codex.blacklight.military.vehicle.VehicleDeformation.Dent>> impacts=new java.util.HashMap<>();

    public void deformation(List<com.codex.blacklight.military.vehicle.VehicleDeformation.Dent> value) {
        if (dents == value) return;
        dents = List.copyOf(value);
        impacts.clear();
        for (var hit : dents)
            impacts.computeIfAbsent(hit.bone(), key -> new ArrayList<>()).add(hit);
    }
    public void render(PoseStack stack,com.mojang.blaze3d.vertex.VertexConsumer out,int light,int overlay){
        if(dents.isEmpty()){
            if(renderParts!=null&&com.codex.blacklight.client.renderer.ShaderQuads.vehicleConsumer(out)){
                try(var page=com.codex.blacklight.client.renderer.ShaderQuads.beginModel(out)){
                    if(page!=null||com.codex.blacklight.client.renderer.ShaderQuads.plain(out)){
                        boolean far=page!=null&&com.codex.blacklight.client.renderer.CrowdDetail.distant(out,stack.last().pose());
                        boolean cull=page!=null && com.codex.blacklight.client.renderer.CrowdDetail.opaqueView(out,stack.last().pose());
                        for (var part : renderParts) part.drawHull(stack,out,light,overlay,far,cull);
                        return;
                    }
                }
            }
            root.render(stack,out,light,overlay);
            return;
        }
        // The output material stays constant across articulated bones. The
        // dent mesh converts to posed vertices before appending to this page.
        boolean nativeParts=renderParts!=null && out instanceof com.mojang.blaze3d.vertex.BufferBuilder;
        try (var page = nativeParts ? com.codex.blacklight.client.renderer.ShaderQuads.beginModel(out) : null) {
            boolean cull=page!=null && com.codex.blacklight.client.renderer.CrowdDetail.opaqueView(out,stack.last().pose());
            renderBone("root",stack,out,light,overlay,nativeParts,page,cull);
        }
    }

    private void renderBone(String name, PoseStack stack, com.mojang.blaze3d.vertex.VertexConsumer out,
                            int light, int overlay, boolean nativeParts, com.codex.blacklight.client.renderer.ShaderQuads page, boolean cull) {
        var bone=bones.get(name);
        if (!bone.visible) return;
        stack.pushPose();
        try {
            bone.translateAndRotate(stack);
            var local=impacts.get(name);
            var deformed=local==null ? out : new com.codex.blacklight.client.vehicle.VehicleDentMesh(out,stack,local,page);
            for (var part : skin.getOrDefault(name,List.of())) {
                var node=nativeParts ? byPart.get(part) : null;
                if (node != null) node.drawHull(stack,deformed,light,overlay,false,cull && local==null);
                else {
                    com.codex.blacklight.client.renderer.ShaderQuads.beforeVanilla(deformed);
                    part.render(stack,deformed,light,overlay);
                }
            }
            for (var child : children.getOrDefault(name,List.of()))
                renderBone(child,stack,out,light,overlay,nativeParts,page,cull);
        } finally {
            stack.popPose();
        }
    }

    private static void roll(List<Wheel> wheels,double travel,double phase,double amplitude) {
        for(int i=0;i<wheels.size();i++){
            var wheel=wheels.get(i);
            wheel.part.xRot=(float)((travel/wheel.radius)%(2*Math.PI));
            if(amplitude>0&&wheel.sprung)
                wheel.part.y+=(float)(Math.sin(phase+i*1.73)*amplitude*16);
        }
    }
    public void pose(double turretYaw,double pitch,double wheelTravel) {
        pose(turretYaw,pitch,wheelTravel,wheelTravel,0,0,0);
    }
    public void pose(double turretYaw,double pitch,double leftTravel,double rightTravel,double steerRad,double jitterPhase,double jitterAmp) {
        pose(turretYaw,pitch,leftTravel,rightTravel,steerRad,jitterPhase,jitterAmp,null);
    }
    public void pose(double turretYaw,double pitch,double leftTravel,double rightTravel,double steerRad,
                     double jitterPhase,double jitterAmp,VehicleSuspension suspension) {
        if(suspension!=null&&suspension.layout()!=runningGear)throw new IllegalArgumentException("Wrong vehicle suspension");
        finite(turretYaw);finite(pitch);
        if(!Double.isFinite(leftTravel)||!Double.isFinite(rightTravel)||Math.abs(leftTravel)>1e12||Math.abs(rightTravel)>1e12)
            throw new IllegalArgumentException("Invalid odometer");
        finite(steerRad);finite(jitterPhase);finite(jitterAmp);
        // Static plates stay put. Wreck poses, recoil offsets and sprung
        // details must never carry over to the next vehicle in this renderer.
        for(var p:resetParts)p.resetPose();
        primaryRecoil=secondaryRecoil=0;
        if(bones.containsKey("turret_yaw"))bones.get("turret_yaw").yRot=(float)Math.toRadians(turretYaw);
        if(bones.containsKey("gun_pitch"))bones.get("gun_pitch").xRot=(float)Math.toRadians(pitch);
        // Ground samples supersede the fallback vibration on wheels.
        double vibration=suspension==null?jitterAmp:0;
        roll(leftWheels,leftTravel,jitterPhase,vibration);
        roll(rightWheels,rightTravel,jitterPhase+.85,vibration);
        if(suspension!=null&&suspension.active()){
            for(int i=0;i<leftWheels.size();i++){
                leftWheels.get(i).part.y+=16*suspension.travel(false,i);
                rightWheels.get(i).part.y+=16*suspension.travel(true,i);
            }
        }
        if(frontLeftWheel!=null&&frontRightWheel!=null&&Math.abs(steerRad)>1e-4){
            // Ackermann steering about the midpoint of the rear bogie.
            double tangent=Math.tan(net.minecraft.util.Mth.clamp(steerRad,-.55,.55));
            frontLeftWheel.yRot=(float)Math.atan(tangent/(1+steeringRatio*tangent));
            frontRightWheel.yRot=(float)Math.atan(tangent/(1-steeringRatio*tangent));
        }
        if(leftBelt!=null){
            leftBelt.pose(leftTravel,suspension,false);
            rightBelt.pose(rightTravel,suspension,true);
        }
        if(jitterAmp>0){
            for(int i=0;i<flaps.size();i++){
                flaps.get(i).xRot+=(float)(jitterAmp*(1.8+Math.sin(jitterPhase+i*.61)*2.4));
            }
            if(aerial!=null){
                aerial.xRot-=(float)(jitterAmp*(2.4+Math.sin(jitterPhase*.42)*3.1));
                aerial.zRot+=(float)(jitterAmp*Math.sin(jitterPhase*.65)*2.7);
            }
        }
    }
    /** Omit only sub-pixel fittings at a distance. Track links, lighting,
     * turret and silhouette remain fully articulated. The model is shared
     * across vehicles, so the result must be independent of draw order. */
    public void distanceDetail(double squared){
        boolean next=squared>64*64;
        if(far==next)return;
        far=next;
        for(var part:fasteners)part.skipDraw=next;
    }

    /** Local first-person passes leave the configured optic clear. */
    public void boarding(com.codex.blacklight.military.vehicle.VehicleBoarding b,float t){
        float open=b.open(t);
        if(frontLeftWheel!=null){
            bones.get("door_left").yRot=b.side()<0?open*1.34f:0;
            bones.get("door_right").yRot=b.side()>0?-open*1.34f:0;
            bones.get("door_rear").xRot=b.route()==com.codex.blacklight.military.vehicle.VehicleBoarding.Route.STERN
                    ?-1.03f*com.codex.blacklight.military.vehicle.VehicleBoarding.pulse(t,b.approach()*.31f,b.approach()*.31f):0;
        }else{
            var hatch=bones.getOrDefault("hatch_commander",bones.get("hatch_gunner"));
            if(hatch!=null)hatch.xRot=com.codex.blacklight.military.vehicle.BoardingPath.hatchAngle(b,t);
        }
    }
    public void access(VehicleAccessMotion motion,int tick,float partial){
        if(frontLeftWheel!=null){
            bones.get("door_left").yRot=motion.openness(Port.LEFT,tick,partial)*1.08f;
            bones.get("door_right").yRot=-motion.openness(Port.RIGHT,tick,partial)*1.08f;
            bones.get("door_rear").xRot=-motion.openness(Port.REAR,tick,partial)*1.64f;
        }else{
            if(bones.containsKey("door_rear"))bones.get("door_rear").yRot=-motion.openness(Port.REAR,tick,partial)*1.38f;
            var hatch=bones.getOrDefault("hatch_commander",bones.get("hatch_gunner"));
            float lift=Math.max(motion.openness(Port.HATCH,tick,partial),motion.openness(Port.LEFT,tick,partial));
            if(hatch!=null)hatch.xRot=-lift*1.16f;
        }
    }
    public void feedback(com.codex.blacklight.military.vehicle.VehicleFeedbackMotion.Pose pose){
        primaryRecoil=pose.primaryRecoil();secondaryRecoil=pose.secondaryRecoil();
        for(var part:primaryBarrel)part.z-=(float)(primaryRecoil*16);
        for(var part:secondaryBarrel)part.z-=(float)(secondaryRecoil*16);
        if(aerial!=null){
            aerial.xRot-=(float)(Math.toRadians(pose.pitch())*1.3+primaryRecoil*.46);
            aerial.zRot-=(float)Math.toRadians(pose.roll());
        }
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
        return anchorWorld(name,origin,bodyYaw,0,0);
    }
    public Vec3 anchorWorld(String name,Vec3 origin,double bodyYaw,double terrainPitch,double terrainRoll) {
        finite(bodyYaw);finite(terrainPitch);finite(terrainRoll);
        if(origin==null || !Double.isFinite(origin.x) || !Double.isFinite(origin.y) || !Double.isFinite(origin.z) || !anchors.has(name))throw new IllegalArgumentException("Invalid vehicle model mount: "+name);
        var anchor=anchors.getAsJsonObject(name);String frame=anchor.get("frame").getAsString();
        var point=vector(anchor.getAsJsonArray("position")).subtract(pivots.get(frame));
        if(name.equals("muzzle_primary"))point=point.add(0,0,-primaryRecoil);
        if(name.equals("muzzle_secondary")&&!secondaryBarrel.isEmpty())point=point.add(0,0,-secondaryRecoil);
        var chain=new ArrayDeque<String>();for(String current=frame;current!=null;current=parents.get(current))chain.addFirst(current);
        var stack=new PoseStack();stack.mulPose(Axis.YP.rotationDegrees((float)bodyYaw));
        if(terrainPitch!=0)stack.mulPose(Axis.XP.rotationDegrees((float)terrainPitch));
        if(terrainRoll!=0)stack.mulPose(Axis.ZP.rotationDegrees((float)terrainRoll));
        for(String bone:chain)bones.get(bone).translateAndRotate(stack);
        var local=stack.last().pose().transformPosition(new Vector3f((float)point.x,(float)point.y,(float)point.z));
        return origin.add(local.x,local.y,local.z);
    }
    static JsonObject breakupAsset(String id){return DOCUMENT.getAsJsonObject("chassis").getAsJsonObject(id);}
    ModelPart breakupRoot(float yaw,float pitch){distanceDetail(0);pose(yaw,pitch,0);return root;}

}
