package com.codex.blacklight.client.renderer;

import com.codex.blacklight.infection.*;

/** Use the same shoulder and spine joints for steering, takeoff, contact and recovery.
 * Pitch the chest about its support, with zero displacement at the soles. */
final class MorphStance implements TissueSkeleton.Rig {
    private final TissueSkeleton.Rig rig;
    private final boolean bull,bird;
    private final float brace,turn,spread,settle,pace;
    MorphStance(TissueSkeleton.Rig rig,int kind,MorphPosture pose,float partial,float pace) {
        this.rig=rig;this.pace=pace;
        bull=kind==TissueCranium.BULL;bird=kind==TissueCranium.BIRD;
        brace=bull?pose.brace(partial):0;
        spread=bird?pose.wings(partial):0;
        settle=pose.landing(partial);
        turn=pose.turn(partial);
    }
    @Override public float wingSpread(){return spread;}
    @Override public TissueFootfall.Axis strideAxis(){return rig.strideAxis();}
    @Override public void head(float x,float y,float z,float pitch,float yaw,float roll,float size,float open){
        float down=bull?.046F+.065F*pace+.265F*brace:.035F*spread;
        rig.head(x-turn*.76F,y*(1-down-.095F*settle),z+brace*1.12F+spread*.34F,
                pitch+down*.86F-.09F*spread,yaw-turn*.24F,roll+turn*.084F,size,open);
    }
    @Override public void box(float x,float y,float z,float dx,float dy,float dz,float pitch,float yaw,float roll,int rgb){
        float front=TissueLineage.ramp((z+4.5F)/9);
        float high=TissueLineage.ramp(y/6);
        float lean=turn*high;
        float down=(bull?.027F+.041F*pace+.216F*brace:.018F*spread)*front+.08F*settle;
        float tuck=spread*(1-high);
        float shift=lean*(front-.28F);
        rig.box(x-shift*.88F,y*(1-down)+1.18F*tuck,z+brace*front*high-.7F*tuck,
                dx,dy*(1-down*(1-high)-tuck*.14F),dz,
                pitch+down*(1-high)*.81F-.23F*tuck,yaw-shift*.17F,roll+.13F*lean,rgb);
    }
}
