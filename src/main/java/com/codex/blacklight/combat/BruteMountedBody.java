package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;

/** Brute keeps its planted creature rig under a rider; recoil stays at the struck back. */
public final class BruteMountedBody {
    private BruteMountedBody(){}
    public static float[][] pose(ConsumeVisual visual,long gameTime,float partial,int ticks){
        var table=CreaturePoseTable.BRUTE;
        var pose=table.sample("idle",(ticks+partial)%(table.seconds("idle")*20));
        if(!visual.consuming()){
            float time=gameTime+partial;
            float buck=(float)Math.sin(time*.42F), sway=(float)Math.sin(time*.67F+.9F);
            for(int i=0;i<table.bones.length;i++)switch(table.bones[i]){
                case "torso"->{pose[i][0]+=.14F*buck;pose[i][1]+=.12F*sway;}
                case "head"->{pose[i][0]-=.22F*buck;pose[i][1]-=.18F*sway;}
                case "right_arm","left_arm"->pose[i][0]-=.25F*Math.abs(buck);
            }
            return pose;
        }
        var forms=PowerForm.values();var form=forms[net.minecraft.util.Mth.clamp(visual.form(),0,forms.length-1)];
        float t=visual.motionProgress(gameTime,partial);
        float snap=ConsumeSequence.mountedImpactPulse(form,t);
        float side=(form==PowerForm.CLAWS||form==PowerForm.BLADE)?1F:-1F;
        for(int i=0;i<table.bones.length;i++)switch(table.bones[i]){
            case "torso"->{pose[i][0]+=.28F*snap;pose[i][1]+=side*.20F*snap;}
            case "head"->pose[i][0]-=.48F*snap;
            case "right_arm","left_arm"->pose[i][0]-=.42F*Math.max(-.4F,snap);
        }
        return pose;
    }
}
