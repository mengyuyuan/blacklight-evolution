package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.*;
import com.codex.blacklight.client.model.BladeShape;
import com.codex.blacklight.power.PowerForm;
import com.google.gson.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Arm-local biological geometry attached after Minecraft's native hand transform. */
public final class FirstPersonPose {
    public record Result(Matrix4f[] matrices,float nearestDepth,float maximumProjectedX,float maximumProjectedY) { }
    private record Surface(String bone, Vector3f point, boolean distal, int id, boolean left, boolean hand) {
        Surface(String bone, Vector3f point, boolean distal) {
            this(bone, point, distal, BlacklightSkeleton.get().searchJointByName(bone).getId(),
                    bone.endsWith("_L"), bone.startsWith("Hand_"));
        }
    }

    /** Retain only primitive scratch coordinates. The result has no reference to this reusable workspace. */
    private static final class EyeBounds {
        private float[] coordinates = new float[4096];
        private final Vector3f point = new Vector3f();
        private int size;
        private float shift;
        void reset() { size=0; shift=0; }
        void project(Matrix4f bone, Matrix4f eye, float x,float y,float z,boolean distal,float margin) {
            bone.transformPosition(point.set(x,y,z));
            eye.transformPosition(point);
            shift=Math.max(shift,point.z+.15F+margin);
            if (size+4>coordinates.length) coordinates=java.util.Arrays.copyOf(coordinates,coordinates.length*2);
            coordinates[size++]=point.x;
            coordinates[size++]=point.y;
            coordinates[size++]=point.z;
            coordinates[size++]=distal?1F:0F;
        }
    }

    private static final ThreadLocal<EyeBounds> EYE = ThreadLocal.withInitial(EyeBounds::new);
    private static final class Bind {
        private static final Matrix4f[] NEUTRAL=BlacklightSkeleton.get().getPoseMatrices(new BlacklightPose());
        private static final Matrix4f LEFT=alignment("Arm_L"), RIGHT=alignment("Arm_R");
        private static final int[] LEFT_IDS=chain("_L"), RIGHT_IDS=chain("_R");

        private static int[] chain(String suffix) {
            return BlacklightSkeleton.get().bones().stream().filter(b->b.getName().endsWith(suffix))
                    .mapToInt(BlacklightSkeleton.Bone::getId).toArray();
        }

        private static Matrix4f alignment(String joint) {
            var rig=BlacklightSkeleton.get();
            var root=new Matrix4f(NEUTRAL[rig.rootJoint.getId()]).invert();
            var arm=root.mul(NEUTRAL[rig.searchJointByName(joint).getId()]);
            // The source frame is X-left/Y-down/Z-forward. Keep the original
            // order so the palm, thumb and grip remain aligned on both hands.
            return new Matrix4f().scaling(-1,-1,1).mul(new Matrix4f(arm).setTranslation(0,0,0))
                    .mul(new Matrix4f(arm).invert());
        }
    }
    private static final Map<PowerForm,List<Surface>> BIO=new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<PowerForm,Surface[]> LEFT_POINTS=new EnumMap<>(PowerForm.class);
    private static final Map<PowerForm,Surface[]> RIGHT_POINTS=new EnumMap<>(PowerForm.class);

    private static Surface[] half(PowerForm form,boolean left) {
        var side=left?LEFT_POINTS:RIGHT_POINTS;
        var result=side.get(form);
        if (result==null) {
            result=biological(form).stream().filter(point->point.left==left).toArray(Surface[]::new);
            side.put(form,result);
        }
        return result;
    }

    private static List<Surface> armor,shield;
    private FirstPersonPose() { }
    public static String idle(PowerForm form){return PlayerStance.REST;}
    public static Result convertArm(Matrix4f[] source,PowerForm form,boolean plated,boolean shielded,Matrix4f shieldGrip,
                                   float width,float talons,Matrix4f projection,Matrix4f nativeArmFrame,float hammerScale,boolean left) {
        return convertArm(source,form,plated,shielded,shieldGrip,width,talons,projection,nativeArmFrame,hammerScale,left,List.of(form),0);
    }
    /** All still-visible forms share this native arm frame. The depth envelope
     * includes their outgoing geometry and bounded liquid motion, so choosing a
     * smaller target cannot expose an old fingertip to the near clipping plane. */
    public static Result convertArm(Matrix4f[] source,PowerForm form,boolean plated,boolean shielded,Matrix4f shieldGrip,
                                   float width,float talons,Matrix4f projection,Matrix4f nativeArmFrame,float hammerScale,boolean left,
                                   Collection<PowerForm> visibleBounds,float liquidMargin) {
        return convertArm(source,form,plated,shielded,shieldGrip,width,talons,projection,nativeArmFrame,
                hammerScale,left,visibleBounds,liquidMargin,0);
    }

    public static Result convertArm(Matrix4f[] source,PowerForm form,boolean plated,boolean shielded,Matrix4f shieldGrip,
                                   float width,float talons,Matrix4f projection,Matrix4f nativeArmFrame,float hammerScale,boolean left,
                                   Collection<PowerForm> visibleBounds,float liquidMargin,float tetherWeight) {
        var result=new Matrix4f[source.length];
        for(int i=0;i<source.length;i++)result[i]=new Matrix4f(source[i]);
        var bounds=EnumSet.of(form);
        if(visibleBounds!=null)for(var candidate:visibleBounds)if(candidate!=null)bounds.add(candidate);
        return project(result,plated,shielded,shieldGrip,width,talons,projection,nativeArmFrame,
                hammerScale,left,bounds,liquidMargin,tetherWeight);
    }

    /** Takes ownership of the renderer's freshly evaluated matrices. Shared
     * animation data and external callers use the copying convertArm API. */
    public static Result projectArm(Matrix4f[] owned,boolean plated,float width,float talons,
                                    Matrix4f projection,Matrix4f frame,float hammerScale,boolean left,
                                    EnumSet<PowerForm> bounds,float margin,float tether) {
        return project(owned,plated,false,null,width,talons,projection,frame,hammerScale,left,bounds,margin,tether);
    }

    private static Result project(Matrix4f[] result,boolean plated,boolean shielded,Matrix4f shieldGrip,
                                  float width,float talons,Matrix4f projection,Matrix4f nativeArmFrame,
                                  float hammerScale,boolean left,EnumSet<PowerForm> bounds,
                                  float liquidMargin,float tetherWeight) {
        var rig=BlacklightSkeleton.get();
        int[] chain=left?Bind.LEFT_IDS:Bind.RIGHT_IDS;
        var mapping=new Matrix4f(left?Bind.LEFT:Bind.RIGHT).mul(new Matrix4f(result[rig.rootJoint.getId()]).invert());
        for (int id : chain) mapping.mul(result[id],result[id]);
        float margin=Float.isFinite(liquidMargin)?com.codex.blacklight.util.MathCompat.clamp(liquidMargin,0,.045F):0;
        var eye=EYE.get();
        eye.reset();
        for(var boundedForm:bounds)if(WeaponMorphTiming.arm(boundedForm,left)) {
            for(var surface:half(boundedForm,left)) {
                var p=surface.point;
                float x=p.x,y=p.y,z=p.z;
                if(boundedForm==PowerForm.CLAWS) {
                    x*=width;z*=width;
                    if(surface.hand && y>.30F)y=.30F+(y-.30F)*talons;
                }
                var matrix=result[surface.id];
                eye.project(matrix,nativeArmFrame,x,y,z,surface.distal,margin);
                if(boundedForm==PowerForm.HAMMERFISTS && surface.hand && hammerScale!=1F) {
                    for(int c=1;c<8;c++)eye.project(matrix,nativeArmFrame,
                            (c&1)==0?x:x*hammerScale, (c&2)==0?y:y*hammerScale, (c&4)==0?z:z*hammerScale,
                            surface.distal,margin);
                }
            }
        }
        if(plated)for(var s:armor())if(s.left==left)
            eye.project(result[s.id],nativeArmFrame,s.point.x,s.point.y,s.point.z,s.distal,margin);
        if(left&&shielded) {
            var grip=new Matrix4f(result[rig.searchJointByName("Tool_L").getId()]).mul(shieldGrip);
            for(var s:shield()) eye.project(grip,nativeArmFrame,s.point.x,s.point.y,s.point.z,true,margin);
        }
        float shift=eye.shift;
        float[] points=eye.coordinates;
        // A cinch can push both long claws directly in front of the eye.
        // Move each whole limb with its own tether, using the existing projected
        // vertex envelope. Leave ordinary attacks and the world rig untouched.
        float clear = 0;
        if (tetherWeight > 0 && projection.m00() > .001F) {
            int sign = left ? -1 : 1;
            for (int i=0;i<eye.size;i+=4) {
                float depth = shift - points[i+2];
                float y = points[i+1] * projection.m11() / depth;
                float band = Math.max(0, Math.min(1, (y + .39F) / .24F));
                float edge = .135F * depth / projection.m00();
                clear = Math.max(clear, (edge - sign*points[i]) * band*band*(3 - 2*band));
            }
            clear = sign * Math.min(clear, .40F) * tetherWeight;
        }
        var localShift=new Matrix4f(nativeArmFrame).invert().transformDirection(new Vector3f(clear,0,-shift));
        for(int id:chain)result[id].translateLocal(localShift);
        float near=Float.POSITIVE_INFINITY,maxX=0,maxY=0;
        for(int i=0;i<eye.size;i+=4) {
            float depth=shift-points[i+2];
            near=Math.min(near,depth);
            if(points[i+3]!=0) {
                maxX=Math.max(maxX,Math.abs((points[i]+clear)*projection.m00()/depth));
                maxY=Math.max(maxY,Math.abs(points[i+1]*projection.m11()/depth));
            }
        }
        return new Result(result,near,maxX,maxY);
    }
    private record ArmSurface(Vector3f local,float x,float y,double penalty) {
        double score(double targetX,double targetY){
            double dx=x-targetX,dy=y-targetY;
            return dx*dx+dy*dy+penalty;
        }
    }
    /** Two camera-facing points on the transformed hand's own mesh. The limb skeleton can be below the screen
     * while its gauntlet or organic forearm is still visible. Select those surfaces for the settled tissue. */
    public static Vector3f[] consumeSurface(PowerForm form,boolean plated,boolean left,Matrix4f[] poses,Matrix4f camera,Matrix4f projection,
                                            float width,float talons,float hammer){
        var surfaces=WeaponMorphTiming.arm(form,left)?biological(form):plated?armor():List.<Surface>of();
        String suffix=left?"_L":"_R";
        var rig=BlacklightSkeleton.get();
        var towardsWrist=poses[rig.searchJointByName("Hand"+suffix).getId()].getTranslation(new Vector3f())
                .sub(poses[rig.searchJointByName("Arm"+suffix).getId()].getTranslation(new Vector3f()));
        if(towardsWrist.lengthSquared()<1e-7F)return null;
        towardsWrist.normalize();
        var visible=new ArrayList<ArmSurface>();
        ArmSurface focus=null;
        double bestScore=Double.POSITIVE_INFINITY;
        for(var surface:surfaces){
            if(!surface.bone.endsWith(suffix))continue;
            var local=new Vector3f(surface.point);
            if(form==PowerForm.CLAWS){local.x*=width;local.z*=width;if(surface.bone.startsWith("Hand_")&&local.y>.30F)local.y=.30F+(local.y-.30F)*talons;}
            if(form==PowerForm.HAMMERFISTS&&surface.bone.startsWith("Hand_"))local.mul(hammer);
            poses[rig.searchJointByName(surface.bone).getId()].transformPosition(local);
            var eye=camera.transformPosition(local,new Vector3f());
            if(eye.z>-.10F)continue;
            var screen=projection.transformProject(eye,new Vector3f());
            if(!Float.isFinite(screen.x+screen.y)||Math.abs(screen.x)>1.20||screen.y< -1.50||screen.y>.28)continue;
            var candidate=new ArmSurface(local,screen.x*(left?-1:1),screen.y,.095*(-eye.z)+(surface.distal?.09:0));
            visible.add(candidate);
            double score=candidate.score(.62,-.61);
            if(Math.abs(screen.x)<=1.12&&screen.y>=-1.17&&score<bestScore){bestScore=score;focus=candidate;}
        }
        if(focus==null)return null;
        ArmSurface other=null;
        bestScore=Double.POSITIVE_INFINITY;
        for(var candidate:visible){
            // Choose a second mesh vertex with useful separation along the *posed* anatomical axis.
            // A screen-space ordering alone can run towards the fingers when a weapon turns over.
            double along=candidate.local.dot(towardsWrist)-focus.local.dot(towardsWrist);
            double distance=candidate.local.distance(focus.local);
            if(Math.abs(along)<.035||distance>.46)continue;
            double score=candidate.score(.75,-.85)+4*Math.pow(distance-.22,2)+1.7*Math.max(0,.15-Math.abs(along));
            if(score<bestScore){other=candidate;bestScore=score;}
        }
        if(other==null)return null;
        return focus.local.dot(towardsWrist)>=other.local.dot(towardsWrist)
                ? new Vector3f[]{focus.local,other.local} : new Vector3f[]{other.local,focus.local};
    }
    private static JsonObject read(String name) {
        try(var in=FirstPersonPose.class.getResourceAsStream("/assets/blacklight/models/"+name+".json")) {
            if(in==null)throw new IllegalStateException("Missing viewmodel geometry: "+name);
            return JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
        }catch(java.io.IOException e){throw new IllegalStateException("Cannot read viewmodel geometry",e);}
    }
    private static Vector3f vector(JsonArray data){return new Vector3f(data.get(0).getAsFloat(),data.get(1).getAsFloat(),data.get(2).getAsFloat());}
    /** Use the same parsed resource as the model. Only detached points survive the
     * bake, so a second player renderer or a resource reload cannot pin the JSON. */
    public static void prepareWeapon(String asset,JsonObject mesh) {
        PowerForm form=asset.equals("claw_blender") ? PowerForm.CLAWS
                :asset.startsWith("form_") ? PowerForm.byId(asset.substring(5)) : PowerForm.NONE;
        if(WeaponMorphTiming.weapon(form)&&asset.equals(assetName(form))) {
            BIO.computeIfAbsent(form,f->points(f,mesh));
        }
    }

    private static String assetName(PowerForm form) {
        return form==PowerForm.CLAWS?"claw_blender":"form_"+form.id();
    }

    // Headless poses and viewers may run before a player renderer is baked.
    static List<Surface> biological(PowerForm form) {
        return BIO.computeIfAbsent(form,f->points(f,read(assetName(f))));
    }

    static List<Surface> points(PowerForm form,JsonObject mesh) {
        var vertices=new LinkedHashSet<Surface>();
        for(var entry:mesh.getAsJsonObject("joints").entrySet()) {
            String bone=entry.getKey();
            boolean tip=bone.equals("Tip_R");
            if(tip)bone="Hand_R";
            if(!bone.startsWith("Arm_")&&!bone.startsWith("Hand_"))continue;
            boolean stretch=!mesh.has("approvedProportions")&&form==PowerForm.BLADE&&bone.equals("Hand_R");
            for(var face:entry.getValue().getAsJsonArray())for(var vertex:face.getAsJsonObject().getAsJsonArray("p")) {
                var p=vector(vertex.getAsJsonArray());
                if(stretch){p.x*=BladeShape.WIDTH;p.z*=BladeShape.WIDTH;p.y=BladeShape.length(p.y);}
                vertices.add(new Surface(bone,p,tip||bone.startsWith("Hand_")&&p.y>.30F));
            }
        }
        return List.copyOf(vertices);
    }
    private static List<Surface> armor() {
        if(armor==null){var points=new ArrayList<Surface>();for(var item:read("armor_block").getAsJsonArray("parts")){var part=item.getAsJsonObject();String bone=part.get("joint").getAsString();if(bone.startsWith("Arm_")||bone.startsWith("Hand_"))for(var p:part.getAsJsonArray("points"))points.add(new Surface(bone,vector(p.getAsJsonArray()),bone.startsWith("Hand_")));}armor=List.copyOf(points);}
        return armor;
    }
    private static List<Surface> shield() {
        if(shield==null){var points=new ArrayList<Surface>();for(var item:read("shield_block").getAsJsonArray("parts"))for(var p:item.getAsJsonObject().getAsJsonArray("points"))points.add(new Surface("Tool_L",vector(p.getAsJsonArray()),true));shield=List.copyOf(points);}
        return shield;
    }
}
