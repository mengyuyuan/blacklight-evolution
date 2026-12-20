package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import net.minecraft.world.phys.Vec3;

/** Measured travel drives the planted leg, shoulder lead and jacket panels on the same tick. */
public final class TravelInertia {
    public record Frame(float turn,float brake,float hem,float twist){
        public static final Frame REST=new Frame(0,0,0,0);
        public float panel(float side,boolean front){
            float base=hem+(front?.16F:.07F)*brake;
            return Math.max(0,Math.min(1,base+twist*side*(front?.27F:.11F)));
        }
        public void support(BlacklightPose pose){
            if(Math.abs(turn)+brake<.001F)return;
            pose.orElseEmpty("Chest").rotation().rotateY(-.19F*turn).rotateZ(-.083F*turn);
            pose.orElseEmpty("Torso").rotation().rotateX(.12F*brake).rotateZ(-.08F*turn);
            pose.orElseEmpty("Head").rotation().rotateX(-.09F*brake).rotateY(-.06F*turn);
            pose.orElseEmpty("Thigh_R").rotation().rotateX(.28F*brake).rotateZ(-.10F*brake);
            pose.orElseEmpty("Thigh_L").rotation().rotateX(-.16F*brake).rotateZ(.075F*brake);
            pose.orElseEmpty("Leg_R").rotation().rotateX(-.24F*brake);
            pose.orElseEmpty("Arm_L").rotation().rotateZ(.20F*brake);
        }
    }
    private Frame previous=Frame.REST,current=Frame.REST;
    private Vec3 last=Vec3.ZERO;
    private boolean supported;
    private static float mix(float a,float b,float t){return a+(b-a)*t;}
    private static float settle(float value){return Math.abs(value)<.007F?0:value;}
    public void reset(){previous=current=Frame.REST;last=Vec3.ZERO;supported=false;}
    public void commit(Vec3 travel,boolean ground,boolean vault,boolean crouch,boolean wall){
        if(!Double.isFinite(travel.lengthSqr())||travel.lengthSqr()>16){reset();return;}
        previous=current;
        double speed=travel.horizontalDistance(),old=last.horizontalDistance();
        boolean connected=supported&&ground&&!wall&&!vault;
        double steer=0;
        if(connected&&old>.11&&speed>.11){
            double cross=last.x*travel.z-last.z*travel.x;
            double dot=last.x*travel.x+last.z*travel.z;
            steer=Math.tanh(Math.atan2(cross,dot)*1.95)*Math.min(1,speed*2.2);
        }
        float turn=connected?settle(mix(current.turn,(float)steer,.65F)):0;
        float brake=connected?Math.max(0,current.brake-.18F):0;
        if(connected&&old>.38&&speed<old*.62){
            brake=Math.max(brake,(float)Math.min(1,(old-speed)*1.65));
        }else if(speed>old+.035)brake=0;
        float lift=(float)Math.min(1,Math.max(0,speed-.045)*2.2+Math.abs(travel.y)*.74);
        if(vault||crouch)lift=Math.max(lift,vault?.95F:.64F);
        if(wall&&!vault)lift*=.55F;
        float hem=settle(mix(current.hem,lift,lift>current.hem?.53F:.56F));
        current=new Frame(turn,brake,hem,settle(mix(current.twist,turn,.50F)));
        supported=ground&&!wall&&!vault;last=travel;
    }
    public Frame sample(float partial){
        float t=Math.max(0,Math.min(1,partial));
        if(t==1)return current;
        if(t==0)return previous;
        return new Frame(mix(previous.turn,current.turn,t),mix(previous.brake,current.brake,t),
                mix(previous.hem,current.hem,t),mix(previous.twist,current.twist,t));
    }
}
