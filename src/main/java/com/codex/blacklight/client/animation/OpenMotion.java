package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import java.io.DataInputStream;
import java.io.IOException;

/** CC0 additive rotations. Shared phase with the motor, no independent animation clock, root or IK targets. */
public final class OpenMotion {
    enum Clip { CLIMB, SKID, LAND, CHEST, SHIELD, STUMBLE }
    private static final String[] JOINTS = {"Torso","Chest","Head","Arm_L","Hand_L","Thigh_L","Leg_L",
            "Arm_R","Hand_R","Thigh_R","Leg_R"};
    private static final int STRIDE = JOINTS.length*3;
    private static final float[][] CURVES=load();
    private OpenMotion() {}

    private static float[][] load() {
        var curves = new float[Clip.values().length][];
        var source=OpenMotion.class.getResourceAsStream("/assets/blacklight/animation/ual_additive.bin");
        if(source==null)return curves;
        try(var in=new DataInputStream(source)) {
            if(in.readInt()!=0x424C4131 || in.readUnsignedByte()!=curves.length
                    || in.readUnsignedByte()!=JOINTS.length)throw new IOException("Wrong additive skeleton");
            for(int c=0;c<curves.length;c++){
                int count=in.readUnsignedByte();
                if(count<2 || count>90)throw new IOException("Invalid frame count");
                var raw=new float[count*STRIDE];
                for(int i=0;i<raw.length;i++)raw[i]=in.readShort()*.0001F;
                // Three-sample low-pass in rotation-vector space. Avoid a one-tick kick on compressed clips.
                curves[c]=raw.clone();
                for(int i=STRIDE;i<raw.length-STRIDE;i++)
                    curves[c][i]=.25F*(raw[i-STRIDE]+2*raw[i]+raw[i+STRIDE]);
            }
            if(in.read()!=-1)throw new IOException("Trailing track data");
            return curves;
        } catch(IOException malformed) {
            com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("Additive motion disabled",malformed);
            return new float[curves.length][];
        }
    }
    static int frames(Clip clip) {
        var data=CURVES[clip.ordinal()];return data==null?0:data.length/STRIDE;
    }
    static float sample(Clip clip,int channel,float phase) {
        int count=frames(clip);
        if(count==0 || !Float.isFinite(phase))return 0;
        var data=CURVES[clip.ordinal()];
        float at=Math.max(0,Math.min(1,phase))*(count-1);
        int index=Math.min(count-2,(int)at);
        float t=at-index;
        int a=index*STRIDE+channel;
        return data[a]+(data[a+STRIDE]-data[a])*t;
    }
    static void layer(BlacklightPose pose,Clip clip,float phase,float weight,float arms,float legs) {
        if(!(phase>0 && phase<1 && weight>0) || frames(clip)==0)return;
        float fade=Math.max(0,Math.min(1,Math.min(phase*7,(1-phase)*4)));
        float value=weight*fade*fade*(3-2*fade);
        for(int j=0;j<JOINTS.length;j++){
            float gain=value*(j==2?.54F:j<3?1:((j-3)&3)<2?arms:legs);
            if(gain<=.0001F)continue;
            int a=3*j;
            float x=sample(clip,a,phase),y=sample(clip,a+1,phase),z=sample(clip,a+2,phase);
            float length=(float)Math.sqrt(x*x+y*y+z*z);
            if(length<.0001F)continue;
            // Limit angular contribution to protect the authored contact even on extreme source poses.
            float angle=Math.min(j<3?.24F:.36F,gain*length);
            pose.orElseEmpty(JOINTS[j]).rotation().rotateAxis(angle,x/length,y/length,z/length).normalize();
        }
    }
    public static void locomotion(BlacklightPose pose,String key,float fraction,boolean armored) {
        float w=armored?.88F:1;
        switch(key) {
            case "basic_parkour_small", "basic_wall_vault", "basic_wall_top" ->
                layer(pose,Clip.CLIMB,fraction,.27F*w,.29F,.72F);
            case "basic_sprint_brake" -> layer(pose,Clip.SKID,fraction,.25F*w,.54F,.50F);
            case "basic_land_light", "basic_land_moving" -> layer(pose,Clip.LAND,fraction,.12F*w,.66F,.30F);
            case "basic_land_heavy", "basic_land_devastating" -> layer(pose,Clip.LAND,fraction,.24F*w,.65F,.44F);
            default -> {}
        }
    }
    static void hit(BlacklightPose pose,float age,boolean guarded,float strength) {
        if(guarded)layer(pose,Clip.CHEST,age/8F,Math.min(.57F,strength*.46F),.15F,0);
        else layer(pose,Clip.STUMBLE,age/11F,Math.min(.20F,strength*.15F),.24F,.14F);
    }
    static void parry(BlacklightPose pose,float phase,float strength) {
        // Shoulder and wrist solvers run afterwards and retain both physical guard anchors.
        layer(pose,Clip.SHIELD,phase,strength*.21F,0,0);
    }
}
