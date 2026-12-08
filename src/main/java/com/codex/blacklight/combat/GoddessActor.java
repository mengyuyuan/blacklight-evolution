package com.codex.blacklight.combat;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.entity.EncounterMob;
import java.io.*;
import java.util.zip.GZIPInputStream;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Companion track from the same Blender frame as the receiving skeleton, in native mesh units. */
public final class GoddessActor {
    private static final String[] JOINTS={"Chest","Head","Arm_R","Hand_R","Tool_R","Arm_L","Hand_L","Tool_L","Thigh_R","Leg_R","Thigh_L","Leg_L"};
    private static final int STRIDE=23+JOINTS.length*4;
    private static final float[][] clips=new float[3][249*STRIDE];
    static {
        try(var raw=GoddessActor.class.getResourceAsStream("/assets/blacklight/models/greene_execution_actor.pose.gz");
            var in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(java.util.Objects.requireNonNull(raw))))){
            if(in.readInt()!=0x47504131 || in.readInt()!=3 || in.readInt()!=249 || in.readInt()!=JOINTS.length)throw new IOException("Unexpected Greene actor clip");
            for(var clip:clips)for(int i=0;i<clip.length;i++)clip[i]=in.readFloat();
        }catch(IOException ex){throw new ExceptionInInitializerError(ex);}
    }
    private record Sample(float[] clip,int a,int b,float mix){
        float at(int i){return clip[a+i]+(clip[b+i]-clip[a+i])*mix;}
        Quaternionf rotation(int i){return new Quaternionf(clip[a+i],clip[a+i+1],clip[a+i+2],clip[a+i+3]).slerp(new Quaternionf(clip[b+i],clip[b+i+1],clip[b+i+2],clip[b+i+3]),mix);}
    }
    private static Sample sample(EncounterMob boss,float partial){
        int clip=Integer.bitCount(boss.goddess.poseMask()&3);
        float frame=boss.goddess.action()==GoddessEncounter.Action.GRIPPED ? 79
                : Math.min(248,79+GoddessExecutionCurve.executionDelta(clip,boss.goddess.age(partial)));
        int index=(int)frame;
        return new Sample(clips[clip],index*STRIDE,Math.min(248,index+1)*STRIDE,frame-index);
    }
    public static Vec3 localPoint(EncounterMob boss,int joint,float partial){
        var s=sample(boss,partial);
        return new Vec3(s.at(joint*3),s.at(joint*3+1),s.at(joint*3+2));
    }
    public static Vec3 framePoint(int stage,int joint,int frame){
        int i=(frame-1)*STRIDE+joint*3;
        return new Vec3(clips[stage][i],clips[stage][i+1],clips[stage][i+2]);
    }
    public static Vec3 point(EncounterMob boss,int joint,float partial){
        return boss.getPosition(partial).add(new Vec3(GoddessRig.root(boss,partial)
                .transformPosition(localPoint(boss,joint,partial).toVector3f())));
    }
    /** The intake meets the skinned MC glove, including the actual collision-limited render position. */
    public static org.joml.Vector3f gloveLocal(EncounterMob boss,float partial){
        var state=boss.goddessData();
        var player=state.hasUUID("Actor")?boss.level().getPlayerByUUID(state.getUUID("Actor")):null;
        if(player==null)return localPoint(boss,1,partial).toVector3f();
        var local=BlockThrowMotion.palm(pose(boss,partial),"R");
        var skin=BlockThrowMotion.world(player,local,yaw(boss,partial),partial).add(boss.goddess.drawnActorOffset(player,partial));
        return GoddessRig.root(boss,partial).invert().transformPosition(skin.subtract(boss.getPosition(partial)).toVector3f());
    }
    public static float yaw(EncounterMob boss,float partial){
        var s=sample(boss,partial);
        var d=GoddessRig.root(boss,partial).transformDirection(new org.joml.Vector3f(s.at(21),0,s.at(22)));
        return (float)Math.toDegrees(Math.atan2(-d.x,d.z));
    }
    public static BlacklightPose pose(EncounterMob boss,float partial){
        var s=sample(boss,partial);var pose=new BlacklightPose();
        for(int i=0;i<JOINTS.length;i++)pose.orElseEmpty(JOINTS[i]).rotation().set(s.rotation(23+i*4));
        if(boss.goddess.action()==GoddessEncounter.Action.EXTRACTING){
            int stage=Integer.bitCount(boss.goddess.poseMask()&3);
            applyKineticWeight(pose,stage,boss.goddess.age(partial));
        }
        return pose;
    }
    private static void applyKineticWeight(BlacklightPose pose,int stage,float age){
        float env=GoddessExecutionCurve.entryFade(age)*GoddessExecutionCurve.exitFade(age);
        if(env<=0.0001F)return;
        float power=GoddessExecutionCurve.stagePower(stage)*env;
        float strain=GoddessExecutionCurve.strain(stage,age);
        float tug=GoddessExecutionCurve.tugPulse(stage,age);
        float tear=GoddessExecutionCurve.tearImpulse(stage,age);
        float sev=GoddessExecutionCurve.severanceImpulse(stage,age);
        float gulp=GoddessExecutionCurve.gulpWave(stage,age);
        float follow=GoddessExecutionCurve.followThrough(stage,age);
        float t1=GoddessExecutionCurve.tremor(stage,age,0.7F);
        float t2=GoddessExecutionCurve.tremor(stage,age,2.9F);
        float side=stage==1?-1F:1F;

        pose.orElseEmpty("Chest").rotation().rotateXYZ(
                (-0.13F*strain-0.16F*tug-0.16F*tear-0.28F*sev-0.12F*gulp+0.08F*follow)*power+0.018F*t1*env,
                side*(0.09F*strain+0.11F*tug-0.15F*sev+0.05F*gulp)*power,
                side*(-0.06F*strain-0.07F*tug+0.13F*sev)*power+0.014F*t2*env);

        float tugLag=GoddessExecutionCurve.tugPulse(stage,age-1.4F);
        float tearLag=GoddessExecutionCurve.tearImpulse(stage,age-1.8F);
        float sevLag=GoddessExecutionCurve.severanceImpulse(stage,age-1.8F);
        float gulpLag=GoddessExecutionCurve.gulpWave(stage,age-1.2F);
        pose.orElseEmpty("Head").rotation().rotateXYZ(
                (0.11F*strain-0.12F*tugLag-0.18F*tearLag-0.31F*sevLag-0.10F*gulpLag)*power+0.022F*t2*env,
                -side*(0.08F*strain-0.12F*sevLag)*power,
                0F);

        pose.orElseEmpty("Arm_R").rotation().rotateXYZ(
                (-0.10F*strain-0.18F*tug-0.18F*tear-0.30F*sev-0.16F*gulp)*power+0.028F*t1*env,
                0F,
                (-0.08F*sev-0.07F*gulp)*power+0.020F*t2*env);
        pose.orElseEmpty("Hand_R").rotation().rotateX(
                (-0.10F*tug-0.14F*sev-0.18F*gulp)*power+0.032F*GoddessExecutionCurve.tremor(stage,age,5.1F)*env);

        pose.orElseEmpty("Arm_L").rotation().rotateXYZ(
                (0.08F*strain+0.11F*tug+0.14F*sev)*power+0.016F*t2*env,
                0F,
                (0.11F*strain+0.10F*tug+0.20F*sev)*power);

        float stance=(strain+0.65F*tug+0.95F*sev+0.42F*gulp)*power;
        pose.orElseEmpty("Thigh_R").rotation().rotateX(-0.11F*stance);
        pose.orElseEmpty("Thigh_L").rotation().rotateX(-0.11F*stance);
        pose.orElseEmpty("Leg_R").rotation().rotateX(0.18F*stance);
        pose.orElseEmpty("Leg_L").rotation().rotateX(0.18F*stance);
    }
    private GoddessActor(){}
}
