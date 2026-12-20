package com.codex.blacklight.client.animation;

import com.codex.blacklight.power.PowerForm;

/** Continuous material amounts survive a retarget; no rendered-frame history or wall clock. */
public final class WeaponMorphTimeline {
    /** The sleeve stays occupied while an outgoing silhouette collapses into the arm.
     * On each arm at most one form can own the outer surface, even after an interrupt. */
    public record Limb(PowerForm form,float growth,float coverage) {
        static final Limb EMPTY=new Limb(PowerForm.NONE,0,0);
        static Limb full(PowerForm form,boolean left){
            return WeaponMorphTiming.arm(form,left)?new Limb(form,1,1):EMPTY;
        }
        public float lining(){
            // The interior must be solid before the player skin is hidden.
            return smooth((coverage-.12F)/.57F)*smooth((1-growth)/.22F);
        }
        Limb toward(PowerForm next,boolean left,float t){
            if(t<=0)return this;
            if(t>=1)return full(next,left);
            if(!WeaponMorphTiming.arm(next,left)){
                float keep=1-smooth(t/.72F);
                return keep<=0?EMPTY:new Limb(form,growth*keep,coverage*keep);
            }
            float blend=smooth(t),coat=coverage+(1-coverage)*blend;
            if(form==next)return new Limb(form,growth+(1-growth)*blend,coat);
            // A partly folded shape needs less time to withdraw. A switch at the
            // crossover can go directly into regrowth, without an extra pause.
            float fold=.44F*growth;
            if(t<fold)return new Limb(form,growth*(1-smooth(t/fold)),coat);
            return new Limb(next,smooth((t-fold)/(1-fold)),coat);
        }
    }
    private Limb right,left;
    private float shoulder;
    private PowerForm target,from;
    private double onset,retargetedAt;
    private float duration,initialFlow;
    private boolean longTransform;
    public WeaponMorphTimeline(PowerForm initialForm,double now) {
        target=from=initialForm;onset=now;duration=0;
        right=Limb.full(initialForm,false);left=Limb.full(initialForm,true);
        shoulder=initialForm==PowerForm.BACKSPINES?1:0;
    }
    public void retarget(PowerForm next,double now,double requestedOnset,float ticks,boolean longTransform) {
        float carriedFlow=flow(now);
        right=arm(false,now);left=arm(true,now);shoulder=shoulder(now);
        var largest=right.growth()>=left.growth()?right:left;
        from=shoulder>largest.growth()?PowerForm.BACKSPINES:largest.growth()>0?largest.form():PowerForm.NONE;
        target=next;retargetedAt=now;onset=Math.max(now,requestedOnset);duration=Math.max(1,ticks);this.longTransform=longTransform;initialFlow=carriedFlow;
    }
    public float phase(double now){return duration<=0?1:clamp((float)((now-onset)/duration));}
    public boolean transitioning(double now){return now<onset+duration&&duration>0;}
    public PowerForm target(){return target;}
    public PowerForm from(){return from;}
    public boolean longTransform(){return longTransform;}
    public float flow(double now) {
        if(!transitioning(now))return 0;
        float phase=phase(now);
        // A delayed source cue must not freeze the previous liquid pulse for the
        // entire preparation. Settle the carried flow without moving its mesh.
        float carried=initialFlow*(1-smooth((float)((now-retargetedAt)/Math.min(6,duration))));
        return Math.max(4*phase*(1-phase),carried);
    }
    public Limb arm(boolean isLeft,double now){
        return (isLeft?left:right).toward(target,isLeft,phase(now));
    }
    public float shoulder(double now){
        float t=phase(now);
        return target==PowerForm.BACKSPINES?shoulder+(1-shoulder)*smooth(t):shoulder*(1-smooth(t/.72F));
    }
    public float[] weights(double now) {
        float[] result=new float[PowerForm.values().length];
        var a=arm(false,now);var b=arm(true,now);
        result[a.form().ordinal()]=a.growth();
        result[b.form().ordinal()]=Math.max(result[b.form().ordinal()],b.growth());
        result[PowerForm.BACKSPINES.ordinal()]=shoulder(now);
        return result;
    }
    private static float smooth(float value){float t=clamp(value);return t*t*(3-2*t);}
    private static float clamp(float value){return Math.max(0,Math.min(1,value));}
}
