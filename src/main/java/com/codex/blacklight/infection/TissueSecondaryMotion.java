package com.codex.blacklight.infection;

import com.codex.blacklight.infection.TissueAdaptation.Shift;
import java.util.List;
import static com.codex.blacklight.infection.TissueTopology.*;

/** Read-only overlay sampled once per actor and render pass. Angles are radians
 * in the animated joint's local axes, with no offsets to the actor or its feet. */
public final class TissueSecondaryMotion {
    private static final Shift REST = new Shift(1,1,1,0,0,0);
    private final Mode mode;
    private final int lead;
    private final float weight, lean, breath, step, tread, spring, load, bite, settle, swim, fin, flap;

    private static float finite(float x) { return Float.isFinite(x) ? x : 0; }
    private static float unit(float x) { return Math.min(1, Math.max(0,finite(x))); }
    private static float sin(float x) { return (float)Math.sin(x); }
    private static float arc(float x,float start,float peak,float end) {
        float t=unit(x<peak?(x-start)/(peak-start):(end-x)/(end-peak));
        return t*t*(3-2*t);
    }

    /** 0 rest, .3 loaded, .5 actual contact, .76 retract, 1 returned. */
    public static float phase(float age,int windup,int contact,int retract,int end) {
        if (!(age>0 && age<end && windup>0 && windup<contact && contact<retract && retract<end)) return 0;
        if (age<windup) return .30F*age/windup;
        if (age<contact) return .30F+.20F*(age-windup)/(contact-windup);
        if (age<retract) return .50F+.26F*(age-contact)/(retract-contact);
        return .76F+.24F*(age-retract)/(end-retract);
    }

    /** Called once at bind time. A parent transformation would move every foot
     * under it, even if the parent happens to be labelled "chest" or "wing". */
    public static boolean[] supports(List<Node> nodes,Plan plan) {
        boolean[] result = new boolean[nodes.size()];
        for (var joint:plan.joints()) if(joint.role()==Role.LEG) {
            int child=joint.index();
            while(child>=0 && child<nodes.size()) {
                int parent=nodes.get(child).parent();
                if(parent<0 || parent>=child || result[parent]) break;
                result[parent]=true;
                child=parent;
            }
        }
        return result;
    }

    public TissueSecondaryMotion(Mode mode,TissueLineage shape,float stage,float clock,
                                 float walk,float speed,float phase,float water) {
        this.mode=mode;
        lead=shape.side();
        float age=unit(stage), pace=unit(speed);
        weight=age*(2-age);
        lean=.62F+.25F*shape.grip()+.13F*shape.bulk();
        spring=.56F+.44F*shape.spring();
        float t=finite(clock), stride=finite(walk), action=unit(phase);
        load=arc(action,0,.30F,.50F);
        bite=arc(action,.30F,.50F,.79F);
        settle=arc(action,.50F,.76F,1);
        // Speed changes amplitude only. Multiplying an accumulated clock by
        // changing speed would skip cycles when a mature host starts walking.
        breath=sin(t*.135F+lead)*(.68F+.32F*shape.heart())*(1-.57F*pace)*(1-.68F*bite);
        step=sin(stride-.52F)*pace*(1-.65F*bite);
        tread=(.5F+.5F*sin(2*stride-.8F))*pace;
        swim=t*.147F+stride*.68F;
        fin=.46F+.27F*unit(water)+.27F*pace;
        flap=sin(t*.31F+stride*.57F)*(.52F+.48F*pace);
    }

    public Shift apply(Joint joint,Shift base,boolean layered,boolean parentOfFoot) {
        if(layered || parentOfFoot || mode==Mode.PRESERVE || joint.role()==Role.SKIP) return REST;
        if(weight==0) return base;
        float x=base.sx(),y=base.sy(),z=base.sz(),p=base.pitch(),a=base.yaw(),r=base.roll();
        int side=joint.side();
        float primary=side==lead?1:.42F;
        switch(joint.role()) {
            case LEG -> {
                // Keep all scripted joint angles, knee pivots and sole height native.
                if(mode==Mode.MANY_LEGGED || mode==Mode.WINGED) return REST;
                return new Shift(x,1,z,0,0,0);
            }
            case TRUNK -> {
                switch(mode) {
                    case UPRIGHT,QUADRUPED,MANY_LEGGED -> {
                        float depth=mode==Mode.UPRIGHT?1:mode==Mode.QUADRUPED?.84F:.55F;
                        float dip=.065F*lean+.022F*breath+.047F*tread+.025F*load+.084F*bite-.034F*settle;
                        p=.45F*p+weight*depth*dip;
                        a+=weight*depth*(.050F*step+lead*(.038F*lean-.11F*load+.133F*bite-.04F*settle));
                        r+=weight*depth*(.033F*step-lead*(.056F*lean+.027F*breath+.066F*load-.03F*bite));
                    }
                    case SWIMMER -> a+=weight*fin*(.10F*sin(swim)-lead*.072F*load+lead*.086F*bite);
                    case MANTLE -> y*=1+weight*(.043F*breath-.085F*load+.055F*bite);
                    case WINGED -> {
                        p+=weight*(.049F*flap-.084F*load+.155F*bite);
                        r+=weight*(.045F*step+.054F*lead*load);
                    }
                    case ORBITAL -> r+=weight*lead*(.047F*breath-.075F*load+.11F*bite);
                    case LIMBLESS,SEGMENTED -> a+=weight*(.056F*step+.046F*breath);
                    case SHELLED,ELASTIC -> y=1;
                    default -> { }
                }
            }
            case HEAD -> {
                if(mode==Mode.SHELLED || mode==Mode.ORBITAL) return REST;
                p=.60F*p+weight*(.034F*lean-.041F*tread-.11F*load+.154F*bite-.031F*settle);
                a+=weight*(-.040F*step+lead*(.052F*load-.065F*bite));
                r+=weight*lead*(.024F*breath-.05F*load);
            }
            case ARM -> {
                p+=weight*(side*.11F*step*spring+primary*(.043F*breath+.25F*load-.33F*bite+.096F*settle));
                a+=weight*side*primary*(.061F-.086F*load+.13F*bite);
                r-=weight*side*primary*(.085F*load+.024F*breath);
            }
            case WING -> {
                r+=weight*side*(.16F*flap-.21F*load+.086F*bite);
                a+=weight*side*(.10F*load-.13F*bite+.047F*settle);
            }
            case TAIL -> a+=weight*(mode==Mode.SWIMMER?.26F*fin*sin(swim-1.15F):-.116F*step);
            case FIN -> r+=weight*side*fin*(.18F*sin(swim-.52F)+.11F*load-.12F*bite);
            case TENTACLE -> p+=weight*(fin*.12F*sin(swim-.61F*joint.order())+.15F*load-.26F*bite);
            case SEGMENT -> a+=weight*.067F*sin(swim-.66F*joint.order());
            default -> { }
        }
        return new Shift(x,y,z,p,a,r);
    }
}
