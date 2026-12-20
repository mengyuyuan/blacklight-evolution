package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.FlightAnimationClips;
import com.codex.blacklight.animation.NativeLandingPose;
import com.codex.blacklight.animation.SovereignFlightMotion;
import com.codex.blacklight.movement.WingFlightState;
import com.codex.blacklight.movement.WingFlightTuning;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Observer-local contact response. Collision, movement, and LAND duration stay server-owned. */
public final class WingLandingMotion {
    public enum Style {
        SOFT(.23F,.24F), RUN_OUT(.45F,.48F), HEAVY(.95F,1.05F);

        public final float pulse,dust;
        Style(float pulse,float dust){this.pulse=pulse;this.dust=dust;}
    }

    private static final Map<Player,Approach> APPROACHES=new WeakHashMap<>();

    static final class Approach {
        private int lastAirTick;
        private boolean ready;
        private double horizontal,down;
        private long contact=Long.MIN_VALUE;
        private Style style=Style.SOFT;

        void record(int tick,boolean grounded,double planar,double vertical){
            // A collision can zero the local velocity several ticks before LAND arrives.
            if(grounded)return;
            contact=Long.MIN_VALUE;
            ready=planar>=0&&Math.hypot(planar,vertical)<=WingFlightTuning.tier(3).boostSpeed()*1.5;
            lastAirTick=tick;
            horizontal=planar;
            down=Math.max(0,-vertical);
        }

        Style touchdown(int tick,long started){
            if(contact==started)return style;
            contact=started;
            int elapsed=tick-lastAirTick;
            // Discard stale approaches when entering tracking range or rejoining mid-landing.
            if(!ready||elapsed<0||elapsed>8)style=Style.SOFT;
            else if(down>=.85&&down>=horizontal*.75)style=Style.HEAVY;
            else style=horizontal>=.30?Style.RUN_OUT:Style.SOFT;
            ready=false;
            return style;
        }
    }

    public static Style observe(Player p,WingFlightState state,Vec3 velocity){
        if(!state.flying()&&state.phase()!=WingFlightState.LAND){
            APPROACHES.remove(p);
            return Style.SOFT;
        }
        var approach=APPROACHES.computeIfAbsent(p,ignored->new Approach());
        if(state.phase()==WingFlightState.LAND)return approach.touchdown(p.tickCount,state.started());
        approach.record(p.tickCount,p.onGround(),velocity.horizontalDistance(),velocity.y);
        return Style.SOFT;
    }

    public static BlacklightPose sample(Player p,long started,float age,BlacklightPose original){
        var approach=APPROACHES.get(p);
        Style style=approach==null?Style.SOFT:approach.touchdown(p.tickCount,started);
        double stride=Math.hypot(p.getX()-p.xo,p.getZ()-p.zo);
        return pose(style,age,stride,original);
    }

    static BlacklightPose pose(Style style,float age,double stride,BlacklightPose original){
        if(age>=.8F)return original.copy();
        // The capture reaches its deepest crouch at .20 s. A gentle touch uses
        // just the flexed-knee recovery, and a running landing keeps the live gait.
        if(style==Style.RUN_OUT){
            float weight=.68F*(1-SovereignFlightMotion.smooth((age-.08F)/.24F));
            return NativeLandingPose.blendUpper(original,FlightAnimationClips.sample("landing",age),weight);
        }
        boolean heavy=style==Style.HEAVY;
        float release=heavy?SovereignFlightMotion.smooth((age-.48F)/.32F)
                :SovereignFlightMotion.smooth((age-.09F)/.27F);
        if(release>=1)return original.copy();
        float weight=(heavy?1F:.68F)*(1-release);
        var cushion=FlightAnimationClips.sample("landing",heavy?age:.42F+age*.65F);
        var full=BlacklightPose.interpolatePose(original,cushion,weight);
        // If the player starts running during recovery, release the hips and feet first.
        float moving=SovereignFlightMotion.smooth((float)((stride-.035)/.16))
                *SovereignFlightMotion.smooth((age-.07F)/.14F);
        if(moving<=0)return full;
        return BlacklightPose.interpolatePose(full,NativeLandingPose.blendUpper(original,cushion,weight),moving);
    }

    /** Fade only the last visible wing contribution, leaving the base camera FOV live. */
    public static final class Lens {
        private double lastTime=Double.NaN,extra;
        public void reset(){lastTime=Double.NaN;extra=0;}
        public double sample(double now,boolean flying,double addedDegrees){
            if(flying){
                lastTime=now;
                extra=addedDegrees;
                return extra;
            }
            double age=now-lastTime;
            if(!Double.isFinite(age)||age<0||age>=6){reset();return 0;}
            return extra*(1-SovereignFlightMotion.smooth((float)(age/6)));
        }
    }
    private WingLandingMotion(){}
}
