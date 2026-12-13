package com.codex.blacklight.infection;

/** Client animation state only. Integrating displacement once per tick keeps
 * the sole at its world contact while the host moves past it. One stride is
 * five local pixels: three of backward travel during 60% of the cycle. */
public final class TissueFootfall {
    private static final double TURN=Math.PI*2;
    private float previous,phase,oldStrength,strength;
    public static float unit(int kind,float height){
        return Math.max(.1F,height)/switch(kind){
            case TissueCranium.HUMAN -> 18.7F;
            case TissueCranium.BIRD -> 12.7F;
            case TissueCranium.BULL -> 13.8F;
            case TissueCranium.HOG -> 11.6F;
            default -> 12.5F;
        };
    }
    public static float depth(int kind){return kind==TissueCranium.HUMAN?.79F:1;}
    private int lastSampleTick=Integer.MIN_VALUE;

    /** Sample actual displacement in the rendered body's frame. A paused client or a
     * second render pass can present the same owner tick more than once. */
    public void advanceWorld(int tick,double dx,double dz,float bodyYaw,float unit){
        if(lastSampleTick==tick)return;
        lastSampleTick=tick;
        double angle=Math.toRadians(bodyYaw),cos=Math.cos(angle),sin=Math.sin(angle);
        advance(dz*cos-dx*sin,dz*sin+dx*cos,unit);
    }

    public void advance(double forward,double lateral,float unit){
        if(Math.abs(phase)>256)phase=(float)(phase%TURN);
        previous=phase;oldStrength=strength;
        double dist=Math.hypot(forward,lateral);
        if(!Double.isFinite(dist)||!(unit>0)||dist>Math.max(2,unit*6)){
            previous=phase=oldStrength=strength=0;return;
        }
        double local=dist/unit;
        // Take shorter steps at a creep. Limit the frequency during knockback.
        float target=(float)Math.min(1,local*8);
        // Network interpolation may shorten one step while moving at a
        // steady pace. Keep the full landing until speed drops decisively.
        if(strength>=.999F&&local>=.0875)target=1;
        strength+=Math.max(-.32F,Math.min(.48F,target-strength));
        if(local<.00001)return;
        double step=TURN*local/(5*Math.max(.24F,strength));
        phase+=(float)Math.copySign(Math.min(1.48,step),forward<-.4*dist?-1:1);
    }
    public float phase(float partial){return previous+(phase-previous)*partial;}
    public float strength(float partial){return oldStrength+(strength-oldStrength)*partial;}
}
