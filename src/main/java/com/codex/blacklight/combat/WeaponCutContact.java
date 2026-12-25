package com.codex.blacklight.combat;

import com.codex.blacklight.animation.*;
import com.codex.blacklight.entity.BlacklightHydra;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.network.RagdollImpactPayload.BladeSpan;
import com.google.gson.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import org.joml.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.lang.Math;

/** Sharp faces from the shipped visible mesh, sampled on the authoritative attack clock.
 * Authored combat contact authorizes damage; sharp contact separately authorizes cuts. */
public final class WeaponCutContact {
    public enum Kind { NONE, SLICE, PUNCTURE, BLUNT }

    public static boolean clawBlade(String edge){
        return !edge.endsWith(" [blunt]") && (edge.contains("long blade /")||edge.startsWith("Thumb short blade /"));
    }

    /** Only a confirmed rake against the actual spine of this digit can compress its hit surface.
     * A second pass still requires the moving, visible sharp triangles and an unobstructed ray. */
    static boolean pressedBy(Report impact,String blade,int region,Vec3 point){
        if(impact.kind()!=Kind.NONE || !clawBlade(blade))return false;
        int split=blade.indexOf(" [edge ");
        String spine=(split<0?blade:blade.substring(0,split))+" [blunt]";
        for(var c:impact.contacts()){
            if(c.region()==region && spine.equals(c.edge()) && c.point().distanceToSqr(point)<=.20*.20)return true;
        }
        return false;
    }
    public record Contact(int region,String edge,Vec3 point,Vec3 travel,Vec3 normal,long stroke,List<BladeSpan> path,String receivingBone) {
        public Contact {path=List.copyOf(path);}
        public Contact(int region,String edge,Vec3 point,Vec3 travel,Vec3 normal,long stroke,List<BladeSpan> path){this(region,edge,point,travel,normal,stroke,path,null);}
        public Contact(int region,String edge,Vec3 point,Vec3 travel,Vec3 normal){this(region,edge,point,travel,normal,0,List.of(),null);}
        /** Logical receiver from the actual sub-tick skin intersection, not an
         * anatomical dismemberment bit or a client supplied lock selection. */
        public Contact onBody(String bone){return new Contact(region,edge,point,travel,normal,stroke,path,bone);}
        public Contact path(long id,List<BladeSpan> spans){return new Contact(region,edge,point,travel,normal,id,spans,receivingBone);}
    }
    public record Report(Kind kind,List<Contact> contacts){
        public static final Report NONE=new Report(Kind.NONE,List.of());
        public int severMask(){
            if(kind!=Kind.SLICE)return 0;
            int mask=0;for(var contact:contacts)if(contact.travel().lengthSqr()>.0009)mask|=contact.region();
            return mask&63;
        }
        public Vec3 direction(){Vec3 v=Vec3.ZERO;for(var c:contacts)v=v.add(c.travel());return v.normalize();}
        public Report stroke(long id){return new Report(kind,contacts.stream().map(c->c.path(id,c.path())).toList());}
    }
    record Face(String edge,String bone,Vec3 a,Vec3 b,Vec3 c,Vec3 root,Vec3 tip,List<Vec3> profile,boolean sharp) {
        Face(String edge,String bone,Vec3 a,Vec3 b,Vec3 c,Vec3 root,Vec3 tip,List<Vec3> profile){this(edge,bone,a,b,c,root,tip,profile,true);}
        Face(String edge,String bone,Vec3 a,Vec3 b,Vec3 c,Vec3 root,Vec3 tip){this(edge,bone,a,b,c,root,tip,List.of(root,tip));}
    }
    record Triangle(String edge,Vec3 a,Vec3 b,Vec3 c,Vec3 root,Vec3 tip,List<Vec3> profile,boolean sharp){
        Vec3 center(){return a.add(b).add(c).scale(1.0/3);}
    }
    private record Frame(double alpha,List<Triangle> faces,List<Vec3> lash) {}
    private record Zone(int bit,AABB box) {}
    // An actor can translate and turn between samples. Test both endpoints
    // relative to the moving origin, using a yaw-independent envelope. Reject
    // only if the six points all lie beyond one common separating plane.
    record SweepBounds(double radius, double bottom, double top) {
        static SweepBounds of(AABB local,double scale) {
            double x=Math.max(Math.abs(local.minX),Math.abs(local.maxX));
            double z=Math.max(Math.abs(local.minZ),Math.abs(local.maxZ));
            // Allow for float rotation and the game's trigonometric lookup table.
            return new SweepBounds(Math.hypot(x,z)*scale*1.001+.002,
                    local.minY*scale-.002,local.maxY*scale+.002);
        }
        private int planes(Vec3 p,Vec3 origin) {
            double x=p.x-origin.x,y=p.y-origin.y,z=p.z-origin.z;
            return (x < -radius ? 1 : x > radius ? 2 : 0)
                    | (y < bottom ? 4 : y > top ? 8 : 0)
                    | (z < -radius ? 16 : z > radius ? 32 : 0);
        }
        boolean outside(Vec3 a,Vec3 b,Vec3 c,Vec3 start,Vec3 d,Vec3 e,Vec3 f,Vec3 end) {
            int common=planes(a,start)&planes(b,start)&planes(c,start);
            return common!=0 && (common&planes(d,end)&planes(e,end)&planes(f,end))!=0;
        }
    }

    // The built-in contact mesh is authoritative. Never use the local resource
    // pack's rendered positions, even for an integrated server. Publish the
    // surfaces, ordered profiles and sweep index together after a single read.
    private record Surfaces(List<Face> sharp, List<Face> blunt, SweepMesh sweep,
                            Map<String,Map<String,List<Vec3>>> byJoint) {}
    private static final Map<PowerForm,Surfaces> SURFACES=new EnumMap<>(PowerForm.class);

    private static synchronized Surfaces surfaces(PowerForm form) {
        return SURFACES.computeIfAbsent(form,WeaponCutContact::load);
    }

    /** Shared by dedicated servers and clients. Contains no runtime world state. */
    public static void prepare() {
        for (var form : List.of(PowerForm.CLAWS,PowerForm.BLADE,PowerForm.WHIPFIST)) sweepMesh(form);
    }

    static SweepMesh sweepMesh(PowerForm form) {
        return surfaces(form).sweep();
    }

    private static final List<Zone> ZONES=List.of(
            new Zone(1,new AABB(-.25,1.50,-.25,.25,2.02,.25)),
            new Zone(2,new AABB(.25,.72,-.15,.51,1.52,.15)),
            new Zone(4,new AABB(-.51,.72,-.15,-.25,1.52,.15)),
            new Zone(8,new AABB(.005,0,-.15,.25,.76,.15)),
            new Zone(16,new AABB(-.25,0,-.15,-.005,.76,.15)),
            new Zone(32,new AABB(-.25,.76,-.15,.25,1.50,.15)));
    private WeaponCutContact() {}
    // Adult PigModel, including its rotated horizontal torso and short legs. Never a scaled human.
    private static final List<Zone> PIG_ZONES=List.of(
            new Zone(1,new AABB(-.25,.501,-.938,.25,1.001,-.375)),
            new Zone(2,new AABB(.0625,.001,-.4375,.3125,.376,-.1875)),
            new Zone(4,new AABB(-.3125,.001,-.4375,-.0625,.376,-.1875)),
            new Zone(8,new AABB(.0625,.001,.3125,.3125,.376,.5625)),
            new Zone(16,new AABB(-.3125,.001,.3125,-.0625,.376,.5625)),
            new Zone(32,new AABB(-.3125,.376,-.5,.3125,.876,.5)));
    private static List<Zone> zones(LivingEntity v){
        if(!RagdollImpact.legacyBody(v)){
            double r=v.getBbWidth()*.5;
            return List.of(new Zone(32,new AABB(-r,0,-r,r,v.getBbHeight(),r)));
        }
        return v instanceof net.minecraft.world.entity.animal.Pig?PIG_ZONES:ZONES;
    }
    private static double bodyScale(LivingEntity v){return !RagdollImpact.legacyBody(v)||v instanceof net.minecraft.world.entity.animal.Pig?1:v.getBbHeight()/1.95;}

    public static final String WHIP_HOOK="whip-hook-rake";
    public static final String WHIP_WAIST="whip-sweep-waist";
    static boolean waistFinisher(WeaponMove move,LivingEntity victim){
        if(move.uncharged()!=WeaponMove.WHIP_SWEEP || !victim.isDeadOrDying() ||
                victim.isBaby() || !RagdollImpact.supportedBody(victim) || CombatTargeting.anchoredBody(victim))return false;
        return RagdollImpact.legacyBody(victim) && !(victim instanceof net.minecraft.world.entity.animal.Pig)
                || victim instanceof net.minecraft.world.entity.npc.AbstractVillager
                || victim instanceof net.minecraft.world.entity.monster.AbstractIllager;
    }
    /** P1 hitreaction's horiz_01 preset. Damage has already been accepted for this receiver. */
    static Report waistSection(LivingEntity victim,Report impact,Vec3 direction){
        var hit=impact.contacts().get(0);
        Vec3 point=victim.position().add(0,victim.getBbHeight()*.46,0);
        var travel=hit.travel().lengthSqr()>.0009?hit.travel():direction;
        return new Report(Kind.SLICE,List.of(new Contact(32,WHIP_WAIST,point,travel,new Vec3(0,1,0),hit.stroke(),List.of())));
    }
    static Kind contactKind(WeaponMove move){
        return switch(move.uncharged()){
            case WHIP_LASH, WHIP_COMBO_C -> Kind.BLUNT;
            case WHIP_LONGSHOT, WHIP_LUNGE -> Kind.PUNCTURE;
            default -> Kind.SLICE;
        };
    }

    /** Created once per strike tick, shared across its victims. Nothing here trusts client hit reports. */
    public static Sweep sweep(ServerPlayer player,WeaponMove move,double from,double to,Vec3 oldFeet,float oldYaw,float yaw,WhipCurve whip){
        if(move.quake()||move.groundSpike()||!(move.form==PowerForm.CLAWS||move.form==PowerForm.BLADE||move.form==PowerForm.WHIPFIST))return Sweep.EMPTY;
        var geometry=sweepMesh(move.form);
        boolean hook=move.uncharged()==WeaponMove.WHIP_RETURN || move.uncharged()==WeaponMove.WHIP_SWEEP;
        if(whip==null && (geometry.isEmpty() || MotionLibrary.find(move.id).isEmpty()))return Sweep.EMPTY;
        Kind kind=contactKind(move);
        // Eight intervals per tick plus authored whip reversals. No future/recovery frames.
        var alphas=new TreeSet<Double>();for(int i=0;i<=8;i++)alphas.add(i/8.0);
        if(whip!=null&&to>from)for(var sample:whip.samples())if(sample.time()>from&&sample.time()<to)alphas.add((sample.time()-from)/(to-from));
        float pitch=whip==null?0:WhipCurveContact.aimPitch(player);
        Vec3 tipTarget=whip==null?null:WhipCurveContact.straightTarget(player);
        var frames=new ArrayList<Frame>();
        for(double alpha:alphas){
            double time=from+(to-from)*alpha;
            Vec3 feet=oldFeet.lerp(player.position(),alpha);float facing=oldYaw+net.minecraft.util.Mth.wrapDegrees(yaw-oldYaw)*(float)alpha;
            List<Triangle> triangles=List.of();
            List<Vec3> lash=List.of();
            if(whip!=null){
                var points=WhipCurveContact.worldPoints(whip,time,feet,facing,player,pitch,tipTarget);
                var visible=WhipCurveContact.visiblePoints(points,player.level(),player);
                lash=visible;
                // A wall truncating the curve must not manufacture a cutting tip at the wall.
                if(visible.get(visible.size()-1).distanceToSqr(points.get(points.size()-1))<1e-8&&visible.size()==points.size()){
                    Vec3 tip=points.get(points.size()-1),axis=tip.subtract(points.get(points.size()-2)).normalize();
                    if(axis.lengthSqr()>.1){
                        var transform=new Matrix4f().rotate(new Quaternionf().rotationTo(new Vector3f(0,1,0),vector(axis)));
                        triangles=geometry.pose(tip,ignored->transform,null,hook);
                    }
                }
            }else{
                var skeleton=BlacklightSkeleton.get();
                var visual=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL);
                if(visual.spec()==move&&visual.attackPose()>=0)time=visual.attackPose();
                var matrices=skeleton.getPoseMatrices(MotionLibrary.pose(move.id,(float)time,false));
                var world=new Matrix4f().rotateY((float)Math.toRadians(180-facing)).scale(.9375F*player.getScale());
                float sampleTime=(float)time;
                triangles=geometry.pose(feet,
                        bone->new Matrix4f(world).mul(matrices[skeleton.searchJointByName(bone).getId()]),
                        bone->WeaponAttackScales.sample(move.id,sampleTime,bone.endsWith("_L")),hook);
            }
            frames.add(new Frame(alpha,triangles,lash));
        }
        // The receiver orders blade samples by absolute tick. A brand-new world reports
        // game time 0, so "one tick ago" must never mint a negative sample time: a span at
        // -1 reads as untimed while its neighbour at -0.5..0 reads as timed, and the
        // payload's own consistency check then rejects the whole cut plane.
        return new Sweep(kind,List.copyOf(frames),Math.max(0L,player.level().getGameTime()-1));
    }
    public static final class Sweep {
        private static final Sweep EMPTY=new Sweep(Kind.NONE,List.of(),0);
        private final Kind kind;private final List<Frame> frames;private final long fromTick;
        private Sweep(Kind kind,List<Frame> frames,long fromTick){this.kind=kind;this.frames=frames;this.fromTick=fromTick;}
        public boolean sharp(){return kind!=Kind.NONE;}
        AABB bounds(AABB search){
            // Include actual moving blade faces outside the authored wrist window.
            double minX=search.minX, minY=search.minY, minZ=search.minZ;
            double maxX=search.maxX, maxY=search.maxY, maxZ=search.maxZ;
            for(var frame:frames)for(var t:frame.faces){
                minX=Math.min(minX,Math.min(t.a.x,Math.min(t.b.x,t.c.x)));
                minY=Math.min(minY,Math.min(t.a.y,Math.min(t.b.y,t.c.y)));
                minZ=Math.min(minZ,Math.min(t.a.z,Math.min(t.b.z,t.c.z)));
                maxX=Math.max(maxX,Math.max(t.a.x,Math.max(t.b.x,t.c.x)));
                maxY=Math.max(maxY,Math.max(t.a.y,Math.max(t.b.y,t.c.y)));
                maxZ=Math.max(maxZ,Math.max(t.a.z,Math.max(t.b.z,t.c.z)));
            }
            return new AABB(minX,minY,minZ,maxX,maxY,maxZ);
        }
        HydraHurtContact.Contact lashContact(ServerPlayer player,AnimatedHurtBody body,double radius){
            for(var frame:frames){
                if(frame.lash.size()<2)continue;
                var regions=body.hurtRegions((float)frame.alpha-1);
                for(int i=1;i<frame.lash.size();i++){
                    var from=frame.lash.get(i-1);
                    var to=frame.lash.get(i);
                    var hull=new AABB(from,to).inflate(radius+1e-6);
                    ProjectileSphereContact.Hit first=null;
                    String bone=null;
                    for(var region:regions){
                        if(!region.bounds().intersects(hull))continue;
                        for(var box:region.boxes()){
                            if(!box.bounds.intersects(hull))continue;
                            var hit=ProjectileSphereContact.sweep(from,to,radius,box);
                            if(hit!=null && (first==null || hit.fraction()<first.fraction())
                                    && CombatTargeting.clearRay(player,hit.center(),hit.point())){
                                first=hit;
                                bone=region.bone();
                            }
                        }
                    }
                    if(first!=null)return new HydraHurtContact.Contact(bone,first.point(),first.normal(),
                            com.codex.blacklight.infection.InfectedAttackStyle.CRUSH);
                }
            }
            return null;
        }
        /** Project the travel of the closest material point, using the same
         * consecutive samples that produced the hull test. Never extend a hit
         * or advance the animation clock to obtain an effect direction. */
        Vec3 plateTravel(Vec3 contact) { return sampleTravel(contact,false); }
        Vec3 contactVelocity(Vec3 contact) { return sampleTravel(contact,true); }
        private Vec3 sampleTravel(Vec3 contact,boolean perTick) {
            double best = Double.POSITIVE_INFINITY;
            Vec3 travel = Vec3.ZERO;
            for (int i=1;i<frames.size();i++) {
                var now=frames.get(i);
                var prev=frames.get(i-1);
                if (!now.lash.isEmpty()) {
                    if (now.lash.size()!=prev.lash.size()) continue;
                    for (int j=1;j<now.lash.size();j++) {
                        var a=now.lash.get(j-1);
                        var b=now.lash.get(j);
                        var axis=b.subtract(a);
                        if (axis.lengthSqr()<1e-8) continue;
                        double t=Math.max(0,Math.min(1,contact.subtract(a).dot(axis)/axis.lengthSqr()));
                        var point=a.lerp(b,t);
                        double dist=point.distanceToSqr(contact);
                        if (dist>=best) continue;
                        var delta=point.subtract(prev.lash.get(j-1).lerp(prev.lash.get(j),t));
                        if (delta.lengthSqr()<1e-8) continue;
                        best=dist;
                        travel=perTick?delta.scale(1/Math.max(1.e-6,now.alpha-prev.alpha)):delta;
                    }
                } else if (now.faces.size()==prev.faces.size()) {
                    for (int j=0;j<now.faces.size();j++) {
                        var next=now.faces.get(j);
                        if (!next.sharp) continue;
                        var old=prev.faces.get(j);
                        if (!next.edge.equals(old.edge)) continue;
                        // Adjacent triangles of a blade share the same root and tip.
                        if (j>0 && next.edge.equals(now.faces.get(j-1).edge) && now.faces.get(j-1).sharp) continue;
                        var axis=next.tip.subtract(next.root);
                        double t=Math.max(0,Math.min(1,contact.subtract(next.root).dot(axis)/Math.max(1e-9,axis.lengthSqr())));
                        var point=next.root.lerp(next.tip,t);
                        double dist=point.distanceToSqr(contact);
                        if (dist>=best) continue;
                        var delta=point.subtract(old.root.lerp(old.tip,t));
                        if (delta.lengthSqr()<1e-8) continue;
                        best=dist;
                        travel=perTick?delta.scale(1/Math.max(1.e-6,now.alpha-prev.alpha)):delta;
                    }
                }
            }
            return travel;
        }
        Vec3 hullContact(ServerPlayer actor,List<HydraContact.Box> skin,double lashRadius){
            for(var frame:frames){
                for(int i=1;i<frame.lash.size();i++){
                    var from=frame.lash.get(i-1);
                    var to=frame.lash.get(i);
                    var path=new AABB(from,to).inflate(lashRadius+1e-6);
                    for(var box:skin){
                        if(!box.bounds.intersects(path))continue;
                        var hit=ProjectileSphereContact.sweep(from,to,lashRadius,box);
                        if(hit!=null&&CombatTargeting.clearRay(actor,actor.getEyePosition(),hit.point()))return hit.point();
                    }
                }
                for(var face:frame.faces){
                    var area=new AABB(face.a,face.b).minmax(new AABB(face.c,face.c)).inflate(1e-6);
                    for(var box:skin){
                        if(!area.intersects(box.bounds))continue;
                        var point=box.triangle(face.a,face.b,face.c);
                        if(point.isPresent()&&CombatTargeting.clearRay(actor,actor.getEyePosition(),point.get()))return point.get();
                    }
                }
            }
            return null;
        }
        /** The cable can brush a shoulder well before its terminal passes that depth.
         * Sample the contacted material point on consecutive world-space curves. */
        Report lashStroke(ServerPlayer actor,LivingEntity victim,Vec3 previousPosition,double radius){
            double scale=bodyScale(victim);
            var surfaces=zones(victim);
            boolean bodyLocal=RagdollImpact.legacyBody(victim);
            for(int f=1;f<frames.size();f++){
                var before=frames.get(f-1);var now=frames.get(f);
                Vec3 origin=previousPosition.lerp(victim.position(),now.alpha());
                float yaw=bodyLocal?net.minecraft.util.Mth.rotLerp((float)now.alpha(),victim.yBodyRotO,victim.yBodyRot):180F;
                int count=Math.min(before.lash.size(),now.lash.size());
                for(int i=count-1;i>0;i--){
                    Vec3 a=now.lash.get(i-1),b=now.lash.get(i);
                    Vec3 start=local(a,origin,yaw,scale),end=local(b,origin,yaw,scale);
                    var segment=end.subtract(start);
                    if(segment.lengthSqr()<1e-8)continue;
                    Contact first=null;double nearest=Double.POSITIVE_INFINITY;
                    for(var zone:surfaces){
                        var cover=zone.box().inflate(radius/scale);
                        Vec3 entry=cover.contains(start)?start:cover.clip(start,end).orElse(null);
                        if(entry==null)continue;
                        double u=entry.subtract(start).dot(segment)/segment.lengthSqr();
                        if(u>=nearest)continue;
                        Vec3 point=closest(entry,zone.box()).scale(scale).yRot((float)Math.toRadians(180-yaw)).add(origin);
                        Vec3 old=before.lash.get(i-1).lerp(before.lash.get(i),u);
                        Vec3 travel=a.lerp(b,u).subtract(old).scale(1/Math.max(.001,now.alpha()-before.alpha()));
                        if(travel.lengthSqr()<.0009 || !CombatTargeting.clearRay(actor,actor.getEyePosition(),point))continue;
                        nearest=u;first=new Contact(zone.bit(),"whip-cable",point,travel,Vec3.ZERO);
                    }
                    if(first!=null)return new Report(Kind.BLUNT,List.of(first));
                }
            }
            return Report.NONE;
        }
        public Kind kind(){return kind;}
        /** Receiver-local ribbon samples, including the exit after the last triangle contact. */
        public List<BladeSpan> path(String edge,LivingEntity victim,Vec3 previousPosition){
            var spans=new ArrayList<BladeSpan>();
            double tick=Math.max(0.0,fromTick);
            for(var frame:frames)for(var face:frame.faces())if(face.sharp()&&face.edge().equals(edge)){
                Vec3 origin=previousPosition.lerp(victim.position(),frame.alpha());
                float yaw=net.minecraft.util.Mth.rotLerp((float)frame.alpha(),victim.yBodyRotO,victim.yBodyRot);
                if(!Double.isFinite(origin.x)||!Double.isFinite(origin.y)||!Double.isFinite(origin.z)
                        ||Math.abs(origin.x)>32_000_000||Math.abs(origin.y)>32_000_000||Math.abs(origin.z)>32_000_000
                        ||!Float.isFinite(yaw))continue;
                var profile=face.profile().stream().map(p->local(p,origin,yaw,1))
                        .filter(p->Double.isFinite(p.x)&&Double.isFinite(p.y)&&Double.isFinite(p.z)&&p.lengthSqr()<=16384.0).toList();
                if(profile.size()<2)continue;
                spans.add(new BladeSpan(profile,tick+Math.max(0.0,frame.alpha()),origin,yaw));break;
            }
            return List.copyOf(spans);
        }
        public Report trace(ServerPlayer attacker,LivingEntity victim,Vec3 previousPosition){
            return trace(attacker,victim,previousPosition,true,null);
        }
        /** The visible blade's back/flat can hit, but never supplies cutting planes. */
        public Report bluntContact(ServerPlayer attacker,LivingEntity victim,Vec3 previousPosition){
            return trace(attacker,victim,previousPosition,false,null);
        }
        Report pressedClaw(ServerPlayer attacker, LivingEntity victim, Vec3 previousPosition, Report impact){
            if(kind!=Kind.SLICE || !victim.isDeadOrDying() || impact.kind()!=Kind.NONE
                    || impact.contacts().isEmpty() || impact.contacts().stream().noneMatch(c->c.edge().endsWith(" [blunt]"))
                    || AnimatedHurtBody.of(victim)!=null || CombatTargeting.multipart(victim))return Report.NONE;
            return trace(attacker,victim,previousPosition,true,impact);
        }
        private Report trace(ServerPlayer attacker,LivingEntity victim,Vec3 previousPosition,boolean sharp,Report pressure){
            var animated=AnimatedHurtBody.of(victim);
            if(kind==Kind.NONE || animated==null && !RagdollImpact.supportedBody(victim))return Report.NONE;
            Map<String,Contact> found=new LinkedHashMap<>();
            double scale=bodyScale(victim);
            boolean generic=animated==null && !RagdollImpact.legacyBody(victim);
            var receiverZones=generic?List.of(new Zone(32,victim.getBoundingBox().move(victim.position().scale(-1)))):zones(victim);
            // Preserve the insertion order of actual hits. A bit is set only
            // after the original triangle test and the unobstructed ray succeed.
            var hitBits=new HashMap<String,Integer>();
            Zone[] padded=new Zone[receiverZones.size()];
            AABB bounds=null;
            int all=0;
            for(int z=0;z<padded.length;z++) {
                Zone zone=receiverZones.get(z);
                // One additional model pixel of give, solely for the already lethal contact.
                AABB box=zone.box.inflate(.025+(pressure==null?0:1.0/16));
                padded[z]=new Zone(zone.bit,box);
                bounds=bounds==null ? box : bounds.minmax(box);
                all|=zone.bit;
            }
            var envelope=animated==null && bounds!=null && scale>0 ? SweepBounds.of(bounds,scale) : null;
            Map<Double,List<HydraContact.Region>> hydraPoses=new HashMap<>();
            var open=GoliathLockPart.openOn(animated);
            Map<Double,List<HydraContact.Region>> weakPoses=new HashMap<>();
            for(int i=1;i<frames.size();i++){
                Frame a=frames.get(i-1),b=frames.get(i);
                if(a.faces().size()!=b.faces().size())continue;
                Vec3 start=previousPosition.lerp(victim.position(),a.alpha());
                Vec3 end=previousPosition.lerp(victim.position(),b.alpha());
                for(int j=0;j<b.faces().size();j++){
                    Triangle first=a.faces().get(j),last=b.faces().get(j);
                    if(last.sharp()!=sharp)continue;
                    int known=hitBits.getOrDefault(last.edge(),0);
                    if(known==all || envelope!=null && envelope.outside(first.a,first.b,first.c,start,
                            last.a,last.b,last.c,end))continue;
                    Vec3 travel=last.center().subtract(first.center()).scale(1/Math.max(.001,b.alpha()-a.alpha()));
                    if(travel.lengthSqr()<.0009)continue;
                    // Subdivide fast tip travel; sample the moving sharp triangles, not a swept AABB.
                    int steps=net.minecraft.util.Mth.clamp((int)Math.ceil(Math.max(first.a().distanceTo(last.a()),Math.max(first.b().distanceTo(last.b()),first.c().distanceTo(last.c())))/.04),1,32);
                    for(int step=0;step<=steps;step++){
                        double t=step/(double)steps,alpha=a.alpha()+(b.alpha()-a.alpha())*t;
                        Vec3 origin=previousPosition.lerp(victim.position(),alpha);
                        float facing=net.minecraft.util.Mth.rotLerp((float)alpha,victim.yBodyRotO,victim.yBodyRot);
                        Vec3 wa=first.a().lerp(last.a(),t),wb=first.b().lerp(last.b(),t),wc=first.c().lerp(last.c(),t);
                        if(victim instanceof AnimatedHurtBody hydra&&hydra.animatedHurtBody()){
                            String key="32:"+last.edge();
                            var prior=found.get(key);
                            if(prior!=null && (open==null || open.acceptsDamage(prior.receivingBone())))continue;
                            var regions=hydraPoses.computeIfAbsent(alpha,k->hydra.hurtRegions(k.floatValue()-1));
                            var style=com.codex.blacklight.infection.InfectedAttackStyle.TEAR;
                            HydraHurtContact.Contact touch=null;
                            if(open!=null){
                                var weak=weakPoses.computeIfAbsent(alpha,k->regions.stream().filter(r->open.acceptsDamage(r.bone())).toList());
                                touch=HydraHurtContact.triangle(weak,wa,wb,wc,travel,style);
                                if(touch!=null&&!CombatTargeting.clearRay(attacker,attacker.getEyePosition(),touch.point()))touch=null;
                            }
                            if(touch==null&&prior==null)touch=HydraHurtContact.triangle(regions,wa,wb,wc,travel,style);
                            if(touch!=null&&CombatTargeting.clearRay(attacker,attacker.getEyePosition(),touch.point())){
                                Vec3 edge=first.tip().lerp(last.tip(),t).subtract(first.root().lerp(last.root(),t));
                                Vec3 normal=edge.cross(travel).normalize();
                                if(normal.lengthSqr()<.5)normal=wb.subtract(wa).cross(wc.subtract(wa)).normalize();
                                found.put(key,new Contact(32,last.edge(),touch.point(),travel,normal).onBody(touch.bone()));
                            }continue;
                        }
                        float zoneYaw=generic?180:facing;
                        Vec3 la=local(wa,origin,zoneYaw,scale),lb=local(wb,origin,zoneYaw,scale),lc=local(wc,origin,zoneYaw,scale);
                        for(var zone:padded){
                            if((known&zone.bit)!=0||!triangleBox(la,lb,lc,zone.box))continue;
                            Vec3 localPoint=intersectionCenter(la,lb,lc,zone.box);
                            Vec3 point=localPoint.scale(scale).yRot((float)Math.toRadians(180-zoneYaw)).add(origin);
                            if(pressure!=null && !pressedBy(pressure,last.edge(),zone.bit(),point))continue;
                            if(!CombatTargeting.clearRay(attacker,attacker.getEyePosition(),point))continue;
                            // A tessellation diagonal is not the long axis of a blade. Use the
                            // full exported sharp part so adjacent faces cannot invent crossing cuts.
                            Vec3 edge=first.tip().lerp(last.tip(),t).subtract(first.root().lerp(last.root(),t));
                            Vec3 normal=edge.cross(travel).normalize();
                            if(normal.lengthSqr()<.5)normal=wb.subtract(wa).cross(wc.subtract(wa)).normalize();
                            found.put(zone.bit()+":"+last.edge(),new Contact(zone.bit(),last.edge(),point,travel,normal));
                            known|=zone.bit;
                            hitBits.put(last.edge(),known);
                        }
                        if(known==all)break;
                    }
                }
            }
            return found.isEmpty()?Report.NONE:new Report(sharp?kind:Kind.NONE,found.values().stream().map(c->c.path(0,sharp&&kind==Kind.SLICE?path(c.edge(),victim,previousPosition):List.of())).toList());
        }
    }
    /** Ordinary items have no shared animated mesh: use the actual aimed contact, never a fixed limb. */
    public static Report ordinary(ServerPlayer player,LivingEntity victim){
        if(victim instanceof AnimatedHurtBody hydra&&hydra.animatedHurtBody()){
            var c=hydra.incomingContact();
            return c==null?Report.NONE:new Report(Kind.SLICE,List.of(new Contact(32,"item-edge",c.point(),player.getLookAngle().scale(.25),new Vec3(0,1,0)).onBody(c.bone())));
        }
        Vec3 eye=player.getEyePosition(),end=eye.add(player.getLookAngle().scale(4));
        Vec3 hit=victim.getBoundingBox().inflate(.04).clip(eye,end).orElse(null);
        if(hit==null||!CombatTargeting.clearRay(player,eye,hit))return Report.NONE;
        Vec3 p=local(hit,victim.position(),victim.yBodyRot,bodyScale(victim));
        for(var zone:zones(victim))if(zone.box().inflate(.06).contains(p))return new Report(Kind.SLICE,List.of(new Contact(zone.bit(),"item-edge",hit,player.getLookAngle().scale(.25),new Vec3(0,1,0))));
        return Report.NONE;
    }
    /** Only a body over the fist's confirmed floor contact can be pinned by a ground slam. */
    static Report hammerPress(LivingEntity victim,Vec3 floor,double scale){
        var body=victim.getBoundingBox();
        var point=closest(floor,body);
        double radius=.52*scale;
        if(point.subtract(floor).horizontalDistanceSqr()>radius*radius
                ||body.minY-floor.y>.24*scale || floor.y-body.minY>.30*scale)return Report.NONE;
        Vec3 top=new Vec3(point.x,body.maxY,point.z);
        double modelScale=bodyScale(victim);
        Vec3 localTop=local(top,victim.position(),victim.yBodyRot,modelScale);
        Zone best=null;
        double nearest=Double.POSITIVE_INFINITY;
        for(var zone:zones(victim)){
            Vec3 surface=closest(localTop,zone.box());
            double distance=surface.distanceToSqr(localTop);
            if(distance<nearest){nearest=distance;best=zone;}
        }
        if(best==null)return Report.NONE;
        Vec3 skin=closest(localTop,best.box()).scale(modelScale)
                .yRot((float)Math.toRadians(180-victim.yBodyRot)).add(victim.position());
        return new Report(Kind.BLUNT,List.of(new Contact(best.bit(),"hammer-floor-press",skin,new Vec3(0,-.55,0),new Vec3(0,1,0))));
    }

    /** A visible arm can lie outside the standing entity box. Trace the actual anatomical
     * boxes first, then fall back to the general accepted-impact contact on a miss. */
    static Report aimedBlunt(ServerPlayer player,LivingEntity victim,Vec3 direction){
        if(!RagdollImpact.legacyBody(victim))return impact(player,victim,direction);
        double scale=bodyScale(victim);
        Vec3 eye=player.getEyePosition(),look=player.getLookAngle();
        Vec3 from=local(eye,victim.position(),victim.yBodyRot,scale);
        Vec3 to=local(eye.add(look.scale(4*AttackReach.scale(player))),victim.position(),victim.yBodyRot,scale);
        Zone nearest=null;Vec3 surface=null;double distance=Double.POSITIVE_INFINITY;
        for(var zone:zones(victim)){
            Vec3 point=zone.box().clip(from,to).orElse(null);
            if(point==null)continue;
            double d=from.distanceToSqr(point);
            if(d<distance){nearest=zone;surface=point;distance=d;}
        }
        if(nearest==null)return impact(player,victim,direction);
        Vec3 at=surface.scale(scale).yRot((float)Math.toRadians(180-victim.yBodyRot)).add(victim.position());
        Vec3 travel=(direction.lengthSqr()>.001?direction:look).normalize().scale(.25);
        return new Report(Kind.BLUNT,List.of(new Contact(nearest.bit(),"body-strike",at,travel,Vec3.ZERO)));
    }
    /** Accepted blunt contact gets a local wound, but can never authorize a slice. */
    public static Report impact(ServerPlayer player,LivingEntity victim,Vec3 direction){
        if(!RagdollImpact.supportedBody(victim))return Report.NONE;
        if(victim instanceof AnimatedHurtBody hydra&&hydra.animatedHurtBody())return new Report(Kind.NONE,List.of(new Contact(32,"impact",hydra.incomingPoint(),direction.normalize().scale(.25),Vec3.ZERO)));
        Vec3 eye=player.getEyePosition(),center=victim.getBoundingBox().getCenter();
        Vec3 aimed=victim.getBoundingBox().clip(eye,eye.add(player.getLookAngle().scale(4))).orElse(null);
        Vec3 hit=aimed==null?victim.getBoundingBox().clip(eye,center).orElse(center):aimed;
        Vec3 travel=direction.lengthSqr()>.001?direction.normalize().scale(.25):center.subtract(eye).normalize().scale(.25);
        return nearestImpact(victim,hit,travel);
    }

    /** Resolve the incoming shape against the receiver. Looking away or
     * moving after release must not relocate a thrown impact onto another limb. */
    static Report projectile(LivingEntity victim,Vec3 center,Vec3 incoming){
        Vec3 hit=closest(center,victim.getBoundingBox());
        Vec3 travel=incoming.normalize().scale(.25);
        if(RagdollImpact.supportedBody(victim)) {
            var result=nearestImpact(victim,hit,travel);
            if(!result.contacts().isEmpty())return result;
        }
        return new Report(Kind.NONE,List.of(new Contact(0,"impact",hit,travel,Vec3.ZERO)));
    }

    private static Report nearestImpact(LivingEntity victim,Vec3 hit,Vec3 travel){
        Vec3 point=local(hit,victim.position(),victim.yBodyRot,bodyScale(victim));
        Zone nearest=null;double distance=Double.POSITIVE_INFINITY;
        for(var zone:zones(victim)){double d=closest(point,zone.box()).distanceToSqr(point);if(d<distance){distance=d;nearest=zone;}}
        if(nearest==null)return Report.NONE;
        Vec3 skin=closest(point,nearest.box()).scale(bodyScale(victim)).yRot((float)Math.toRadians(180-victim.yBodyRot)).add(victim.position());
        return new Report(Kind.NONE,List.of(new Contact(nearest.bit(),"impact",skin,travel,Vec3.ZERO)));
    }
    /** Entry surface of the touched anatomical box, in body-local metres, for blood attachment. */
    public static Vec3 woundPoint(LivingEntity victim,Contact contact){
        if(AnimatedHurtBody.of(victim)!=null)return local(contact.point(),victim.position(),victim.yBodyRot,1);
        double scale=bodyScale(victim);float angle=(float)Math.toRadians(victim.yBodyRot-180);
        Vec3 p=local(contact.point(),victim.position(),victim.yBodyRot,scale);
        Vec3 travel=contact.travel().yRot(angle).normalize();
        for(var zone:zones(victim))if(zone.bit()==contact.region()){
            Vec3 inside=closest(p,zone.box().deflate(.001));
            return zone.box().clip(inside.subtract(travel.scale(4)),inside).orElse(inside).scale(scale);
        }
        return p.scale(scale);
    }
    static List<Face> geometry(PowerForm form){return surfaces(form).sharp();}
    static List<Face> bluntGeometry(PowerForm form){
        return form==PowerForm.CLAWS||form==PowerForm.BLADE?surfaces(form).blunt():List.of();
    }
    /** Local profiles of independent sharpened patches, shared with rendered consume contact. */
    public static Map<String,List<Vec3>> sharpProfiles(PowerForm form,String joint){
        if(joint==null||form!=PowerForm.CLAWS&&form!=PowerForm.BLADE&&form!=PowerForm.WHIPFIST)return Map.of();
        return surfaces(form).byJoint().getOrDefault(joint,Map.of());
    }
    private static Surfaces load(PowerForm form){
        String file=form==PowerForm.CLAWS?"claw_blender":form==PowerForm.BLADE?"form_blade":"whip_tip";
        String path="/assets/blacklight/models/"+file+".json";
        try(var input=WeaponCutContact.class.getResourceAsStream(path)){
            if(input==null)throw new IllegalStateException("Missing cutting geometry: "+path);
            var json=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject();
            // ClawArmModel applies this approved display shape while loading.
            // Derive profiles from those same vertices, so render barycentric
            // bindings include the long blade instead of silently losing it.
            if(form==PowerForm.BLADE&&!json.has("approvedProportions"))for(var element:json.getAsJsonObject("joints").getAsJsonArray("Hand_R")){
                var positions=element.getAsJsonObject().getAsJsonArray("p");
                for(int i=0;i<positions.size();i++){var p=positions.get(i).getAsJsonArray();var shaped=com.codex.blacklight.client.model.BladeShape.point(p.get(0).getAsFloat(),p.get(1).getAsFloat(),p.get(2).getAsFloat());
                    var value=new JsonArray();value.add((float)shaped.x);value.add((float)shaped.y);value.add((float)shaped.z);positions.set(i,value);}
            }
            var sharp=new ArrayList<Face>();
            var blunt=new ArrayList<Face>();
            if(form==PowerForm.WHIPFIST){
                var faces=json.getAsJsonObject("joints").getAsJsonArray("Hand_R");
                add(sharp,null,"hook-tip","Hand_R",faces,0,faces.size(),false);
            }else for(var entry:json.getAsJsonObject("parts").entrySet()){
                String name=entry.getKey();
                boolean cutting=form==PowerForm.CLAWS?clawBlade(name):name.startsWith("Continuous sculpted blade /");
                if(!cutting)continue;
                var part=entry.getValue().getAsJsonObject();String joint=part.get("joint").getAsString();
                var faces=json.getAsJsonObject("joints").getAsJsonArray(joint);
                int start=part.get("start").getAsInt(),count=part.get("count").getAsInt();
                add(sharp,blunt,name,joint,faces,start,count,false);
                if(form==PowerForm.CLAWS)add(sharp,blunt,name.replace("_R","_L"),joint.replace("_R","_L"),faces,start,count,true);
            }
            if(sharp.isEmpty()||form!=PowerForm.WHIPFIST&&blunt.isEmpty())
                throw new IllegalStateException("Missing weapon surfaces in "+path);
            var byJoint=new LinkedHashMap<String,Map<String,List<Vec3>>>();
            for(var face:sharp)byJoint.computeIfAbsent(face.bone(),ignored->new LinkedHashMap<>())
                    .putIfAbsent(face.edge(),face.profile());
            byJoint.replaceAll((key,edges)->Collections.unmodifiableMap(edges));
            // Preserve the original order, including all sharp faces ahead of
            // the spine. Ties in contact time resolve in this order.
            var ordered=new ArrayList<Face>(sharp.size()+blunt.size());
            ordered.addAll(sharp);
            ordered.addAll(blunt);
            return new Surfaces(List.copyOf(sharp),List.copyOf(blunt),new SweepMesh(ordered),Map.copyOf(byJoint));
        }catch(IOException error){throw new IllegalStateException("Cannot read cutting geometry",error);}
    }
    private static void add(List<Face> out,List<Face> blunt,String name,String bone,JsonArray faces,int start,int count,boolean mirror){
        var selected=new ArrayList<Face>();
        String spine=name+" [blunt]";
        for(int i=start;i<start+count;i++){
            var face=faces.get(i).getAsJsonObject();var color=face.getAsJsonArray("c");
            // The hook has only sharpened contact. Keep its other materials out.
            boolean sharp=color.get(0).getAsInt()==156&&color.get(1).getAsInt()==166&&color.get(2).getAsInt()==157;
            if(!sharp&&blunt==null)continue;
            var p=face.getAsJsonArray("p");var a=read(p,0,mirror);var b=read(p,1,mirror);var c=read(p,2,mirror);
            if(sharp)selected.add(new Face(name,bone,a,b,c,a,b));
            else blunt.add(new Face(spine,bone,a,b,c,a,b,List.of(a,b),false));
        }
        var groups=connectedSharpFaces(selected);
        for(int index=0;index<groups.size();index++){
            String edge=groups.size()==1?name:name+" [edge "+(index+1)+"]";
            addAxis(out,edge,bone,groups.get(index));
        }
    }
    /** Sharpened surfaces separated by a blunt hilt/spine cannot form one cutting span. */
    private static List<List<Face>> connectedSharpFaces(List<Face> faces){
        var result=new ArrayList<List<Face>>();var remaining=new LinkedHashSet<>(faces);
        while(!remaining.isEmpty()){
            var group=new ArrayList<Face>();var queue=new ArrayDeque<Face>();queue.add(remaining.iterator().next());
            while(!queue.isEmpty()){
                var face=queue.removeFirst();if(!remaining.remove(face))continue;group.add(face);
                for(var other:remaining){
                    boolean a=hasVertex(other,face.a()),b=hasVertex(other,face.b());
                    if((a&&b)||((a||b)&&hasVertex(other,face.c())))queue.add(other);
                }
            }result.add(group);
        }return result;
    }
    private static boolean hasVertex(Face face,Vec3 p){
        return p.distanceToSqr(face.a())<1e-12||p.distanceToSqr(face.b())<1e-12||p.distanceToSqr(face.c())<1e-12;
    }
    private static void addAxis(List<Face> out,String name,String bone,List<Face> faces){
        var vertices=new ArrayList<Vec3>();for(var face:faces){vertices.add(face.a());vertices.add(face.b());vertices.add(face.c());}
        if(vertices.isEmpty())return;
        Vec3 root=vertices.get(0),tip=root;double longest=0;
        for(int i=0;i<vertices.size();i++)for(int j=i+1;j<vertices.size();j++){
            double length=vertices.get(i).distanceToSqr(vertices.get(j));if(length>longest){longest=length;root=vertices.get(i);tip=vertices.get(j);}
        }
        var axis=tip.subtract(root).normalize();double low=root.dot(axis),high=tip.dot(axis),band=(high-low)*.12;
        Vec3 lowMean=Vec3.ZERO,highMean=Vec3.ZERO;int lows=0,highs=0;
        for(var p:vertices){double projection=p.dot(axis);if(projection<=low+band){lowMean=lowMean.add(p);lows++;}if(projection>=high-band){highMean=highMean.add(p);highs++;}}
        if(lows>0&&highs>0){root=lowMean.scale(1.0/lows);tip=highMean.scale(1.0/highs);root=root.add(axis.scale(low-root.dot(axis)));tip=tip.add(axis.scale(high-tip.dot(axis)));}
        // Averaging the two narrow end bands can slightly change the axis. Refit
        // its endpoints against that final direction, not the preceding diagonal.
        axis=tip.subtract(root).normalize();low=Double.POSITIVE_INFINITY;high=Double.NEGATIVE_INFINITY;
        for(var p:vertices){low=Math.min(low,p.dot(axis));high=Math.max(high,p.dot(axis));}
        root=root.add(axis.scale(low-root.dot(axis)));tip=tip.add(axis.scale(high-tip.dot(axis)));
        var profile=sharpProfile(faces,axis,low,high);
        for(var f:faces)out.add(new Face(name,bone,f.a(),f.b(),f.c(),profile.get(0),profile.get(profile.size()-1),profile));
    }
    private static List<Vec3> sharpProfile(List<Face> faces,Vec3 axis,double low,double high){
        var profile=new ArrayList<Vec3>();
        for(int index=0;index<com.codex.blacklight.network.RagdollImpactPayload.MAX_BLADE_POINTS;index++){
            double section=low+(high-low)*index/(com.codex.blacklight.network.RagdollImpactPayload.MAX_BLADE_POINTS-1);
            var points=new ArrayList<Vec3>();
            for(var face:faces){var vertices=List.of(face.a(),face.b(),face.c());
                for(int i=0;i<3;i++){
                    var a=vertices.get(i);var b=vertices.get((i+1)%3);double da=a.dot(axis)-section,db=b.dot(axis)-section;
                    Vec3 point=Math.abs(da)<1e-7?a:da*db<0?a.lerp(b,da/(da-db)):null;
                    if(point!=null&&points.stream().noneMatch(v->v.distanceToSqr(point)<1e-12))points.add(point);
                }
            }
            if(points.isEmpty())throw new IllegalStateException("Sharp profile section misses its own mesh");
            Vec3 center=Vec3.ZERO;for(var point:points)center=center.add(point);center=center.scale(1.0/points.size());
            // Stay inside the sharpened bevel. A concave cross-section must not
            // bridge empty space just because its samples average to that point.
            var probe=new AABB(center,center).inflate(.02);boolean near=false;
            for(var face:faces)if(triangleBox(face.a(),face.b(),face.c(),probe)){near=true;break;}
            if(!near){Vec3 mean=center;center=points.stream().min(Comparator.comparingDouble(p->p.distanceToSqr(mean))).orElseThrow();}
            profile.add(center);
        }return List.copyOf(profile);
    }
    private static Vec3 read(JsonArray p,int i,boolean mirror){var v=p.get(i).getAsJsonArray();return new Vec3(v.get(0).getAsFloat()*(mirror?-1:1),v.get(1).getAsFloat(),v.get(2).getAsFloat());}
    private static Vector3f vector(Vec3 p){return new Vector3f((float)p.x,(float)p.y,(float)p.z);}
    static Vec3 surface(Vec3 point,PowerForm form,String bone,WeaponAttackScales.Shape shape){
        if(!bone.startsWith("Hand_"))return point;
        var p=shape.point(vector(point));return new Vec3(p.x,p.y,p.z);
    }
    private static Vec3 reach(ServerPlayer p,Vec3 origin,Vec3 point){var d=point.subtract(origin);return origin.add(d.x*AttackReach.scale(p),d.y,d.z*AttackReach.scale(p));}
    private static Vec3 local(Vec3 p,Vec3 origin,float yaw,double scale){return p.subtract(origin).yRot((float)Math.toRadians(yaw-180)).scale(1/scale);}
    private static Vec3 closest(Vec3 p,AABB b){return new Vec3(net.minecraft.util.Mth.clamp(p.x,b.minX,b.maxX),net.minecraft.util.Mth.clamp(p.y,b.minY,b.maxY),net.minecraft.util.Mth.clamp(p.z,b.minZ,b.maxZ));}
    static Vec3 intersectionCenter(Vec3 a,Vec3 b,Vec3 c,AABB box){
        List<Vec3> polygon=List.of(a,b,c);
        for(int axis=0;axis<3;axis++)for(int side=0;side<2;side++){
            final int index=axis;double boundary=side==0?box.min(axis==0?net.minecraft.core.Direction.Axis.X:axis==1?net.minecraft.core.Direction.Axis.Y:net.minecraft.core.Direction.Axis.Z):box.max(axis==0?net.minecraft.core.Direction.Axis.X:axis==1?net.minecraft.core.Direction.Axis.Y:net.minecraft.core.Direction.Axis.Z);
            int sign=side==0?1:-1;var result=new ArrayList<Vec3>();if(polygon.isEmpty())break;
            Vec3 prev=polygon.get(polygon.size()-1);double before=(component(prev,index)-boundary)*sign;
            for(Vec3 next:polygon){double after=(component(next,index)-boundary)*sign;
                if((before>=0)!=(after>=0))result.add(prev.lerp(next,before/(before-after)));
                if(after>=0)result.add(next);prev=next;before=after;
            }polygon=result;
        }
        if(polygon.isEmpty())return closest(a.add(b).add(c).scale(1.0/3),box);
        Vec3 sum=Vec3.ZERO;for(Vec3 p:polygon)sum=sum.add(p);return sum.scale(1.0/polygon.size());
    }
    private static double component(Vec3 p,int axis){return axis==0?p.x:axis==1?p.y:p.z;}

    /** Triangle/AABB separating-axis test: box normals, triangle normal, and nine edge cross axes. */
    static boolean triangleBox(Vec3 a,Vec3 b,Vec3 c,AABB box){
        if(Math.min(a.x,Math.min(b.x,c.x))>box.maxX||Math.max(a.x,Math.max(b.x,c.x))<box.minX
                ||Math.min(a.y,Math.min(b.y,c.y))>box.maxY||Math.max(a.y,Math.max(b.y,c.y))<box.minY
                ||Math.min(a.z,Math.min(b.z,c.z))>box.maxZ||Math.max(a.z,Math.max(b.z,c.z))<box.minZ)return false;
        Vec3 center=box.getCenter(),half=new Vec3(box.getXsize()*.5,box.getYsize()*.5,box.getZsize()*.5);
        a=a.subtract(center);b=b.subtract(center);c=c.subtract(center);
        Vec3[] axes={new Vec3(1,0,0),new Vec3(0,1,0),new Vec3(0,0,1)};
        for(var axis:axes)if(separated(a,b,c,axis,half))return false;
        Vec3[] edges={b.subtract(a),c.subtract(b),a.subtract(c)};
        if(separated(a,b,c,edges[0].cross(edges[1]),half))return false;
        for(var edge:edges)for(var axis:axes)if(separated(a,b,c,edge.cross(axis),half))return false;
        return true;
    }
    private static boolean separated(Vec3 a,Vec3 b,Vec3 c,Vec3 axis,Vec3 half){
        if(axis.lengthSqr()<1e-14)return false;
        double x=a.dot(axis),y=b.dot(axis),z=c.dot(axis),r=half.x*Math.abs(axis.x)+half.y*Math.abs(axis.y)+half.z*Math.abs(axis.z);
        return Math.min(x,Math.min(y,z))>r+1e-8||Math.max(x,Math.max(y,z))<-r-1e-8;
    }
}
