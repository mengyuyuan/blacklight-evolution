package com.codex.blacklight.client.animation;

import com.codex.blacklight.power.GuardReactionClock;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.animation.NativeLandingPose;
import com.codex.blacklight.client.renderer.WeaponMorphTracker;
import com.codex.blacklight.power.ParryPulse;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.power.ShieldGuard;
import com.codex.blacklight.power.UtilityPowerSystem;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Planted shield stance with a leading arm and counter-rotating pelvis. All offsets are in the Y-up player skeleton. */
public final class DualShieldPose {
    private DualShieldPose() {}
    // Native shield grip axes: right, up and -front, expressed as rows.
    private static final Matrix4f PLATE=new Matrix4f()
            .m00(-.5233F).m10(-.8384F).m20(.1525F)
            .m01(-.3264F).m11(.0319F).m21(-.9447F)
            .m02(.7871F).m12(-.5442F).m22(-.2904F);
    private record Guard(float yaw,float weight,float tight,float compression,float returnStroke,
                         boolean dual,float prep,float drive,float plant,float breath, Sweep sweep,Counter counter) {
        // A passive catch must not yaw the planted gait underneath a moving player.
        float pivot(){return counter.pivot*weight*(sweep==Sweep.FRONT?1F:plant);}
    }
    /** Turn in skeleton space, where forward is -Z. The feet follow the first look and
     * the sternum catches up before contact. No camera or gameplay yaw is modified. */
    private record Counter(float pivot,float twist,float gaze,float reach,float brace,float roll,
                           float step,float shake,float bias,float catchArm,float cover,float drop) {
        static final Counter NONE=new Counter(0,0,0,0,0,0,0,0,0,0,0,0);
        float near(int side){return Math.max(0,-side*bias)*catchArm;}
        float far(int side){return Math.max(0,side*bias)*cover;}
        static Counter of(ParryPulse p) {
            float t=p.age(), peak=p.ranged()?3.3F:p.heavy()?6F:4.8F;
            float first=smooth((t-.55F)/1.45F), second=smooth((t-4.6F)/2F);
            float swing=smooth((t-.45F)/(peak-.45F));
            float target=-p.turn()*p.settle();
            // Let the loaded forearm finish the rear arc. Keep the pelvis short of a
            // half turn and stagger the head, sternum and trailing foot.
            float rear=smooth((Math.abs(p.turn())-1.50F)/1.31F);
            float pivot=target*(.08F*first+.73F*swing+.045F*second)*(1-.65F*rear);
            float chest=target*(.22F*first+.72F*swing+.06F*second)*(1-.42F*rear);
            float eyes=target*(.38F*first+.56F*swing+.06F*second)*(1-.30F*rear);
            float power=p.ranged()?.61F:p.heavy()?1.18F:1F;
            float bias=Mth.clamp(-p.turn()*.76F,-1F,1F);
            float reach=p.extension()*power, brace=p.compression()*power;
            // Outside foot steps in, the other foot replants on recovery. Keep one sole down.
            float plant=(float)Math.sin(Math.PI*swing);
            float back=(float)Math.sin(Math.PI*p.settle());
            float step=(plant-back)*Math.min(1F,Math.abs(p.turn())*.7F+.22F*power);
            float lower=rear*smooth((t-peak-.1F)/(8.25F-peak))*(1-smooth((t-8.45F)/3.55F));
            float catchArm=rear*smooth(t/1.78F)*(1-smooth((t-peak)/3.4F));
            float cover=rear*smooth((t-.84F)/2.3F)*(1-smooth((t-peak)/3.6F));
            return new Counter(pivot,chest-pivot,eyes-pivot,reach,brace,
                    bias*(.125F*brace-.092F*reach),step,p.vibration(),bias,catchArm,cover,lower);
        }
    }
    /** A flank still uses the old one-arm orbit. For a rear contact the near shoulder
     * tucks behind its rim first, then the opposite hand folds in over the ribs. */
    private record Sweep(float rear,float lateral,float load,Counter fold) {
        static final Sweep FRONT=new Sweep(0,0,0,Counter.NONE);
        float turn(){return lateral*.48F;}
        float arc(int side){return 1.26F*Math.max(0,side*lateral);}
        static Sweep at(float age,float back,float across,float strength,boolean right) {
            float rear=smooth((back-.04F)/.73F);
            float flank=smooth((back+.68F)/.64F)*smooth((Math.abs(across)-.15F)/.70F);
            if(rear<=0&&flank<=0)return FRONT;
            float catchUp=smooth(age/2.20F)*(1-smooth((age-4.8F)/9.2F));
            float recoil=smooth(age/.95F)*(1-smooth((age-1.10F)/3.2F));
            float pressure=recoil*Math.max(rear,flank)*Mth.clamp(strength,.55F,1.2F);
            float lateral=catchUp*flank*Math.signum(across)*(1-rear);
            if(rear<=0)return new Sweep(0,lateral,pressure,Counter.NONE);
            // Choose one receiving wrist, never a zero blend between the two.
            float side=right?-1F:1F;
            float catchArm=rear*smooth(age/1.55F)*(1-smooth((age-5.4F)/7.8F));
            float cover=rear*smooth((age-.60F)/2.45F)*(1-smooth((age-6.25F)/7.75F));
            float step=rear*(float)Math.sin(Math.PI*smooth((age-.55F)/3.8F));
            float pivot=side*.45F*cover;
            float twist=side*(.48F*catchArm+.14F*cover);
            var fold=new Counter(pivot,twist,side*(.82F*catchArm+.10F*cover),0,
                    .68F*catchArm,side*.13F*catchArm,step,0,side,catchArm,cover,0);
            return new Sweep(catchArm,lateral,pressure,fold);
        }
    }
    private static Sweep direction(Player p,float partial,float aim) {
        var impact=ModAttachments.getData(p,ModAttachments.DEFENSE_IMPACT);
        if(!impact.shield()||!impact.braced()||ParryPulse.owns(p,impact.at()))return Sweep.FRONT;
        float age=GuardReactionClock.age(p,impact.at(),partial);
        if(age<0||age>=18)return Sweep.FRONT;
        float radians=aim*((float)Math.PI/180F);
        float sin=(float)Math.sin(radians),cos=(float)Math.cos(radians);
        float length=(float)Math.hypot(impact.x(),impact.z());
        if(length<.01F)return Sweep.FRONT;
        // Incoming is the direction of travel: alignment with our forward means a hit from behind.
        float back=(-impact.x()*sin+impact.z()*cos)/length;
        float across=(impact.x()*cos+impact.z()*sin)/length;
        float origin=GuardReactionClock.facing(p,impact.at())*((float)Math.PI/180F);
        float initial=(impact.x()*(float)Math.cos(origin)+impact.z()*(float)Math.sin(origin))/length;
        return Sweep.at(age,back,across,impact.strength(),GuardReactionClock.rightCatches(initial));
    }
    /** Share the guard sweep with the hand camera. Opposite arm stays visible on a side hit. */
    public static float handSweep(Player player,float partial,boolean right) {
        var counter=ParryPulse.sample(player,partial);
        if(counter.active()) {
            float side=right?1:-1;
            float level=smooth(counter.age()/1.95F)*counter.settle();
            float near=smooth(side*counter.turn()*.67F);
            float rear=smooth((Math.abs(counter.turn())-1.7F)/1.3F);
            return level*(.17F*near+.058F*rear*(1-.7F*near))*(1-.32F*counter.extension());
        }
        var route=direction(player,partial,Mth.rotLerp(partial,player.yRotO,player.getYRot()));
        int side=right?1:-1;
        return Mth.clamp(.14F*route.arc(side)+.18F*route.fold.near(side)+.046F*route.fold.far(side),0F,.21F);
    }
    static boolean directional(Player p,float partial) {
        if(!ShieldGuard.dual(p))return false;
        var route=direction(p,partial,Mth.rotLerp(partial,p.yRotO,p.getYRot()));
        // The single-arm additive reaction lasts 18 ticks. Suppress its tail even after
        // our own catch has settled, or the shoulder gets a second unwanted impulse.
        return route!=Sweep.FRONT;
    }
    private static float angle(Guard g,int side) {
        // Keep the resting tuck without pulling the active rim into the near shoulder.
        float catchWeight=smooth(2F*Math.max(g.sweep.rear,Math.abs(g.sweep.lateral)));
        float tuck=.112F*(1-g.tight)*(1-catchWeight);
        float opening=.40F-.23F*g.tight-tuck+.055F*g.returnStroke+.11F*g.prep+g.sweep.arc(side);
        var c=g.counter;
        opening+=c.near(side)*(1.30F-.36F*c.reach)-.21F*c.far(side)+.72F*c.drop;
        return Mth.clamp(opening+.088F*c.brace-.067F*c.reach+side*.027F*c.shake,.152F,1.91F);
    }
    private static float smooth(float x) {
        x=Mth.clamp(x,0F,1F);
        return x*x*(3-2*x);
    }
    static float catchWeight(float age) {
        return age<0||age>=2.7F ? 0 : smooth(age/.68F)*(1-smooth((age-1F)/1.7F));
    }
    static float releaseWeight(float age) {
        return age<1||age>=6 ? 0 : smooth((age-1F)/1.32F)*(1-smooth((age-2.32F)/3.68F));
    }
    private static Guard sample(Player p,float partial) {
        var state=ModAttachments.getData(p,ModAttachments.UTILITY_STATE);
        float age=p.level().getGameTime()-state.changedAt()+partial;
        float hit=GuardReactionClock.age(p,state.hitAt(),partial);
        float w=UtilityPowerSystem.visualWeight(p,PowerForm.SHIELD,partial);
        boolean active=UtilityPowerSystem.shieldReady(p), dual=ShieldGuard.dual(p);
        float aim=Mth.rotLerp(partial,p.yRotO,p.getYRot());
        float yaw=dual?Mth.clamp(Mth.wrapDegrees(BlacklightRenderPose.facing(p,partial)-aim),-48F,48F)*((float)Math.PI/180F):0;
        float ready=ShieldGuard.window(p)?1-smooth((age-4)/4):0;
        boolean owned=dual&&ParryPulse.owns(p,state.hitAt());
        float press=owned?0:catchWeight(hit)*.82F;
        float rebound=owned?0:releaseWeight(hit)*.52F;
        float prep=active?smooth(age/.75F)*(1-smooth((age-.75F)/1.65F)):0;
        float drive=active?smooth((age-1.1F)/1.8F)*(1-smooth((age-2.9F)/3.4F)):0;
        if(dual&&active) {
            // The shells grow independently. Plant the weight at 0.30 s, settle by 0.50 s.
            // A real impact takes priority over the small end-of-deploy dip.
            drive=smooth((age-1.1F)/1.8F)*(1-smooth((age-2.9F)/7.1F));
            if(hit>age)prep+=.18F*smooth((age-5F)/1F)*(1-smooth((age-6F)/4F));
        }
        float speed=Math.max(p.walkAnimation.speed(partial),(float)p.getDeltaMovement().horizontalDistance()*3.5F);
        float plant=p.onGround()?1-smooth((speed-.015F)/.38F):0;
        float breath=(float)Math.sin((p.tickCount+partial)*.113F+p.getId()*.73);
        if(dual&&active) {
            var pulse=ParryPulse.sample(p,partial);
            if(pulse.active()) {
                var c=Counter.of(pulse);
                float attack=smooth(pulse.age()/1.3F);
                float weight=Math.max(smooth(w*1.13F),attack*pulse.settle());
                float close=pulse.settle()*(1F-.7F*pulse.compression());
                float push=pulse.thrust()*(pulse.ranged()?.62F:pulse.heavy()?1.24F:1F);
                return new Guard(yaw+c.twist,weight,close,c.brace,push,true,
                        prep*(1-attack),drive*(1-attack),plant,breath,Sweep.FRONT,c);
            }
        }
        var route=dual&&active?direction(p,partial,aim):Sweep.FRONT;
        return new Guard(yaw+route.fold.twist,smooth(w*1.13F),ready,press,rebound,dual,prep,drive,
                plant,breath,route,route.fold);
    }
    private static Vector3f point(BlacklightSkeleton sk,BlacklightPose pose,BlacklightSkeleton.Bone bone) {
        return sk.getBoundTransformFor(pose,bone).getTranslation(new Vector3f());
    }
    private static void orient(BlacklightSkeleton sk,BlacklightPose pose,BlacklightSkeleton.Bone bone,
                               float yaw,float pitch,float roll) {
        var old=sk.getBoundTransformFor(pose,bone).getUnnormalizedRotation(new Quaternionf()).normalize();
        BlacklightBoneIk.turn(sk,pose,bone,new Quaternionf().rotationYXZ(yaw,pitch,roll).mul(old.invert()));
    }
    static void apply(Player player,BlacklightPose pose,float partial) {
        var g=sample(player,partial);
        if(g.weight<.001F)return;
        var sk=BlacklightSkeleton.get();
        var target=pose.copy();
        float thrust=g.drive*.64F+g.returnStroke, sink=g.prep*.75F+g.compression;
        var route=g.sweep;
        var c=g.counter;
        float turn=route.turn(), rear=route.rear, loadBack=route.load;
        if(g.plant>.001F) {
            // Preserve the terrain solver's vertical contacts while splitting the lead and rear steps.
            var left=LocomotionDetail.sole(sk,pose,sk.legL);
            var right=LocomotionDetail.sole(sk,pose,sk.legR);
            float hip=.608F-.046F*sink+.021F*thrust+.006F*g.breath-.046F*loadBack-.051F*c.reach-.043F*c.brace
                    -.052F*rear-.079F*c.drop;
            var offset=new Vector3f(-.038F-.053F*route.lateral,hip-.687F,-.045F-.058F*thrust+.042F*sink+.013F*rear-.03F*loadBack).rotateY(g.yaw);
            offset.add(new Vector3f(.063F*c.roll-.052F*c.bias*c.brace,0,
                    .067F*c.brace-.107F*c.reach+.014F*c.shake).rotateY(g.yaw));
            com.codex.blacklight.animation.WallSurfacePose.translate(target,sk,offset.x,offset.y,offset.z);
            float feet=g.yaw-c.twist;
            orient(sk,target,sk.rootJoint,feet+.19F-.075F*thrust+.51F*turn-.56F*c.roll,.018F,-.026F-.32F*c.roll);
            float step=c.bias<0?-c.step:c.step;
            leg(sk,target,true,left.y+.087F*Math.max(0,step),feet+.12F*step,c.reach,c.brace);
            leg(sk,target,false,right.y+.087F*Math.max(0,-step),feet-.12F*step,c.reach,c.brace);
            if(g.plant<1)target=BlacklightPose.interpolatePose(pose,target,g.plant);
        }
        // Hips turn away from the leading shoulder. Let the sternum drive the shove, never the head.
        float load=.026F*g.tight+.079F*thrust-.068F*sink+.010F*g.breath;
        float lead=g.dual?.145F:.365F;
        orient(sk,target,sk.torso,g.yaw-.045F-.37F*turn-.48F*c.twist,
                -.215F-load-.103F*rear-.052F*c.drop-.067F*c.reach+.055F*c.brace,.045F+.065F*route.lateral+.53F*c.roll);
        orient(sk,target,sk.chest,g.yaw-lead+.085F*sink-turn+.081F*c.reach-.66F*c.roll,
                -.335F-load-.102F*rear-.036F*c.drop-.082F*loadBack-.071F*c.reach+.077F*c.brace+.028F*c.shake,
                .058F+.045F*g.compression+.085F*route.lateral+c.roll);
        orient(sk,target,sk.head,-.028F-.60F*turn+c.gaze,-.092F-.045F*g.compression+.025F*c.reach,.028F-.49F*c.roll);
        if(g.dual && c!=Counter.NONE){
            var pulse=ParryPulse.sample(player,partial);
            if(pulse.active())OpenMotion.parry(target,pulse.age()/ParryPulse.DURATION,pulse.heavy()?1.0F:.74F);
        }
        var neck=point(sk,target,sk.head);
        for(int side=-1;side<=1;side+=2) {
            boolean free=side>0&&!g.dual;
            String suffix=side<0?"L":"R";
            var shoulder=sk.searchJointByName("Shoulder_"+suffix);
            var upper=sk.searchJointByName("Arm_"+suffix);
            var joint=point(sk,target,shoulder);
            var line=new Vector3f(side*.345F,free?-.137F:-.090F,side*lead*.35F-.038F+.078F*c.near(side)-.068F*c.far(side)+side*.105F*turn).rotateY(g.yaw);
            line.add(new Vector3f(0,.036F*c.reach-.060F*c.drop-.055F*c.near(side),-.116F*c.reach+.057F*c.brace+side*.046F*c.roll).rotateY(g.yaw));
            BlacklightBoneIk.aimJoint(sk,target,shoulder,upper,line.add(joint));
            // A weapon is mounted at the elbow. Folding its hand to the bare-knuckle guard
            // would put its entire distal mesh across the shield and face. Follow material
            // coverage so an outgoing blade also stays clear through the retraction.
            BlacklightPose carry=null;
            float armed=0;
            if(free && player instanceof AbstractClientPlayer client) {
                var morph=WeaponMorphTracker.sample(client,partial);
                armed=smooth(morph.coverage(false)/.32F);
                if(armed>0) {
                    carry=armed<1?target.copy():target;
                    float blade=smooth(morph.frame(PowerForm.BLADE).growth()/.32F);
                    lowGuard(sk,carry,blade,thrust,sink);
                    if(armed==1)continue;
                }
            }
            float depth=free?.278F-.042F*thrust:.408F+.058F*thrust-.103F*sink;
            float x=free?.227F+.037F*thrust:g.dual?side*(.264F+.028F*g.prep+.016F*g.returnStroke):-.127F-.104F*g.prep;
            float y=free?-.165F+.035F*g.breath:-.291F+.027F*g.tight-.057F*sink+.046F*thrust+(g.dual?side*.013F:0);
            if(g.dual) {
                // Arc around the shoulder, never through the chest. Near the flank the hand is
                // widest; on return the elbow folds down as the wrist comes back into view.
                float a=angle(g,side);
                float radius=.411F+.056F*thrust-.068F*sink-.067F*loadBack;
                radius+=.104F*c.reach-.031F*c.brace+.019F*c.shake-side*.079F*c.roll;
                float near=c.near(side), far=c.far(side);
                radius=Math.max(.195F,radius-.058F*near-.040F*far-.117F*c.drop);
                x=side*(.302F+radius*(float)Math.sin(a)-.113F*near-.084F*far-.054F*c.drop);
                depth=radius*(float)Math.cos(a)-.087F*near+.041F*far;
                y=-.304F+.032F*g.tight-.038F*sink+.026F*thrust-.049F*loadBack
                        +.082F*c.reach+.033F*c.brace+side*.042F*c.roll-.015F*c.shake
                        +.062F*near+.018F*far-.053F*c.drop;
                if(c.drop>0||near>0||far>0)y=Math.max(y,.842F-neck.y);
            }
            var wrist=new Vector3f(x,y,-depth).rotateY(g.yaw).add(neck);
            var pole=new Vector3f(side*(free?.54F:.42F),-1,free?.39F:.16F-.28F*c.near(side)).rotateY(g.yaw);
            solve(sk,target,suffix,wrist,pole);
            if(carry!=null) {
                target.orElseEmpty("Arm_R").rotation().slerp(carry.orElseEmpty("Arm_R").rotation(),armed);
                target.orElseEmpty("Hand_R").rotation().slerp(carry.orElseEmpty("Hand_R").rotation(),armed);
            }
        }
        if(!player.onGround()){
            airGuard(pose,target,g.weight,g.pivot());
            return;
        }
        pose.getJointTransformData().putAll(BlacklightPose.interpolatePose(pose,target,g.weight).getJointTransformData());
        // Apply the wide turn after local joint blending. Otherwise a rear turn plus
        // pre-existing body yaw can cross the quaternion short arc mid-transition.
        if(g.pivot()!=0) {
            float pivot=g.pivot();
            var hips=point(sk,pose,sk.rootJoint);
            var step=new Vector3f(hips).rotateY(pivot).sub(hips).mul(g.plant);
            com.codex.blacklight.animation.WallSurfacePose.translate(pose,sk,step.x,0,step.z);
            BlacklightBoneIk.turn(sk,pose,sk.rootJoint,new Quaternionf().rotationY(pivot));
        }
    }
    // Let the spine complete the rear arc in the air. Rotating the pelvis would
    // spin the legs and erase the asymmetry of the running jump.
    static void airGuard(BlacklightPose pose,BlacklightPose target,float weight,float pivot) {
        pose.getJointTransformData().putAll(NativeLandingPose.blendUpper(pose,target,weight).getJointTransformData());
        if(pivot!=0){
            var sk=BlacklightSkeleton.get();
            BlacklightBoneIk.turn(sk,pose,sk.torso,new Quaternionf().rotationY(pivot));
        }
    }
    /** Keep the authored wrist, roll and a little gait swing. Only adjust the upper and
     * lower arm directions, leaving space for both ends of the long blade. */
    private static void lowGuard(BlacklightSkeleton sk,BlacklightPose pose,float blade,float thrust,float sink) {
        var shoulder=point(sk,pose,sk.armR);
        var elbow=point(sk,pose,sk.handR);
        var tool=sk.searchJointByName("Tool_R");
        var wrist=point(sk,pose,tool);
        var upper=new Vector3f(.54F+.046F*blade,-.82F,.29F+.12F*thrust-.09F*sink);
        var lower=new Vector3f(.15F+.085F*blade,-.245F-.235F*blade-.055F*thrust+.043F*sink,-.94F);
        upper.lerp(new Vector3f(elbow).sub(shoulder).mul(3.3F),.23F);
        lower.lerp(wrist.sub(elbow).mul(3.6F),.135F-.07F*blade);
        BlacklightBoneIk.aimJoint(sk,pose,sk.armR,sk.handR,upper.add(shoulder));
        BlacklightBoneIk.aimJoint(sk,pose,sk.handR,tool,lower.add(point(sk,pose,sk.handR)));
    }
    private static void leg(BlacklightSkeleton sk,BlacklightPose pose,boolean left,float floor,float yaw,float reach,float brace) {
        var thigh=left?sk.thighL:sk.thighR;
        var shin=left?sk.legL:sk.legR;
        var hip=point(sk,pose,thigh);
        var ankle=new Vector3f(left?-.280F:.279F,floor+.019F,
                left?-.368F-.073F*reach+.045F*brace:.284F-.105F*reach+.025F*brace).rotateY(yaw);
        float a=hip.distance(point(sk,pose,shin)),b=.4F;
        var axis=ankle.sub(hip,new Vector3f());
        float d=Mth.clamp(axis.length(),Math.abs(a-b)+.002F,a+b-.003F);
        axis.normalize();
        var pole=new Vector3f(left?-.31F:.76F,0,-1).rotateY(yaw);
        pole.fma(-pole.dot(axis),axis);
        if(pole.lengthSquared()<1e-6F)return;
        float along=(d*d+a*a-b*b)/(2*d);
        var knee=new Vector3f(hip).fma(along,axis).fma((float)Math.sqrt(Math.max(0,a*a-along*along)),pole.normalize());
        BlacklightBoneIk.aimJoint(sk,pose,thigh,shin,knee);
        var pivot=point(sk,pose,shin);
        var from=LocomotionDetail.sole(sk,pose,shin).sub(pivot).normalize();
        var to=new Vector3f(hip).fma(d,axis).sub(pivot).normalize();
        BlacklightBoneIk.turn(sk,pose,shin,new Quaternionf().rotationTo(from,to));
    }
    // Explicit lower/outward bend plane keeps the elbow from flipping when a sprint changes phase.
    private static void solve(BlacklightSkeleton sk,BlacklightPose pose,String side,Vector3f wrist,Vector3f pole) {
        var upper=sk.searchJointByName("Arm_"+side);
        var forearm=sk.searchJointByName("Hand_"+side);
        var tool=sk.searchJointByName("Tool_"+side);
        var shoulder=point(sk,pose,upper);
        var elbow=point(sk,pose,forearm);
        float a=elbow.distance(shoulder),b=point(sk,pose,tool).distance(elbow);
        var line=wrist.sub(shoulder,new Vector3f());
        if(a<.01F||b<.01F||line.lengthSquared()<1e-6F)return;
        float d=Mth.clamp(line.length(),Math.abs(a-b)+.001F,a+b-.005F);
        line.normalize();
        float u=(a*a-b*b+d*d)/(2*d);
        pole.fma(-pole.dot(line),line);
        if(pole.lengthSquared()<1e-6F)return;
        var joint=new Vector3f(shoulder).fma(u,line).fma((float)Math.sqrt(Math.max(0,a*a-u*u)),pole.normalize());
        BlacklightBoneIk.aimJoint(sk,pose,upper,forearm,joint);
        BlacklightBoneIk.aimJoint(sk,pose,forearm,tool,new Vector3f(shoulder).fma(d,line));
    }
    /** Guard frames use rendered wrists, including retargeted skins and the final response layer. */
    public static Matrix4f singleGrip(Player player,Matrix4f[] bones,float partial) {
        var g=sample(player,partial);
        var tool=BlacklightSkeleton.get().searchJointByName("Tool_L");
        var wrist=bones[tool.getId()].getTranslation(new Vector3f());
        return new Matrix4f().translation(wrist).translate(-.011F,-.129F,-.083F)
                .rotateY(.101F+.44F*(1-g.weight)+.09F*g.compression)
                .rotateZ(-.065F+.05F*g.returnStroke).rotateX(.022F-.12F*g.compression).scale(.937F)
                .mul(PLATE).mul(DefenseImpactPose.shield(player,partial).invert());
    }

    public static Matrix4f grip(Player player,Matrix4f[] bones,float partial,boolean right) {
        var sk=BlacklightSkeleton.get();
        var g=sample(player,partial);
        int sign=right?1:-1;
        var tip=bones[sk.searchJointByName(right?"Tool_R":"Tool_L").getId()].getTranslation(new Vector3f());
        float open=angle(g,sign)+.17F*(1-g.weight);
        // Offset only along the guard normal, so the plate remains attached through the rear sweep.
        var frame=new Matrix4f().translation(tip).rotateY(g.yaw+g.pivot()-sign*open)
                .translate(0,-.095F,-.091F)
                .rotateX(.032F-.098F*g.compression+.076F*g.returnStroke-.058F*g.sweep.load
                        +.059F*g.counter.shake-.054F*g.counter.reach).rotateZ(.54F*g.counter.roll);
        // The right mesh mirrors raw X. Reflect its grip in plate space before changing the basis.
        if(right)frame.scale(-1,1,1);
        frame.mul(PLATE);
        if(right)frame.scale(-1,1,1);
        return frame.mul(DefenseImpactPose.shield(player,partial).invert());
    }
}
