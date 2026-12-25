package com.codex.blacklight.power;

import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** One server contact drives body, shield, and hand camera. No render callback changes combat state. */
public record ParryPulse(float age, float turn, boolean heavy, boolean ranged, float compression,
                         float thrust, float extension, float vibration, float settle) {
    private static final ParryPulse NONE = new ParryPulse(-1,0,false,false,0,0,0,0,0);
    public static final int DURATION = 12;
    public boolean active() { return age >= 0 && age < DURATION; }

    /** Only the success clock, world heading, starting yaw and attack kind cross the wire. */
    public record Contact(long at, float heading, float yaw, boolean heavy, boolean ranged) {
        public static final Contact EMPTY = new Contact(-1,0,0,false,false);
        public static Contact from(long at, Vec3 toward, float yawDegrees, boolean heavy, boolean ranged) {
            float yaw=(float)Math.toRadians(Mth.wrapDegrees(yawDegrees));
            float heading=toward.horizontalDistanceSqr()<1e-8?yaw:(float)Math.atan2(-toward.x,toward.z);
            return new Contact(at,heading,yaw,heavy,ranged);
        }
        public ParryPulse sample(float ticks,float yawDegrees,DefenseImpact impact) {
            return interrupted(at,impact.at(),impact.shield(),impact.braced())?NONE:sample(ticks,yawDegrees);
        }
        public ParryPulse sample(float ticks,float yawDegrees) {
            if(at<0||ticks<0||ticks>=DURATION||!Float.isFinite(ticks))return NONE;
            // Hold the chosen side as the player turns across the +/-180 seam during a rear catch.
            float initial=wrap(heading-yaw);
            float drift=wrap((float)Math.toRadians(Mth.wrapDegrees(yawDegrees))-yaw);
            float turn=Mth.clamp(initial-drift,-(float)Math.PI,(float)Math.PI);
            float peak=ranged?3.3F:heavy?6F:4.8F;
            float loaded=ranged?.95F:heavy?2.5F:1.65F;
            // Compress quickly, carry the weight to the authored peak, then drive both rims out.
            float caught=ranged?.84F:heavy?1.65F:1.28F;
            float thrust=ease((ticks-loaded)/(peak-loaded));
            float brace=ease(ticks/caught)*(1-thrust);
            float push=thrust*(1-ease((ticks-peak)/(heavy?5.8F:4.4F)));
            float spikes=ease((ticks-loaded*.82F)/(peak-loaded*.82F))*(1-ease((ticks-peak-.4F)/3.7F));
            float shake=wave(ticks,.78F)+wave(ticks-peak,heavy?1F:.65F);
            return new ParryPulse(ticks,turn,heavy,ranged,brace,push,spikes,shake,1-ease((ticks-7F)/5F));
        }
    }
    private static float wave(float t,float power) {
        return t<0||t>=4?0:power*(float)Math.sin(t*4.75F)*(1-ease(t/4));
    }
    private static float ease(float t) {
        t=Math.max(0,Math.min(1,t));
        return t*t*(3-2*t);
    }
    private static float wrap(float a) {
        float pi=(float)Math.PI;
        a%=pi*2;
        return a<=-pi?a+2*pi:a>pi?a-2*pi:a;
    }
    // Contact ownership outlives the turn. Otherwise the 14-tick arm catch and
    // 18-tick spring would restart when this 12-tick counter releases the pose.
    public static boolean owns(long success,long impactAt) {
        return success>=0 && impactAt>=0 && impactAt<=success;
    }
    public static boolean owns(Player p,long impactAt) {
        var state=ModAttachments.getData(p, ModAttachments.UTILITY_STATE);
        return superseded(state.guard().success(),state.changedAt(),impactAt);
    }
    static boolean superseded(long success,long raisedAt,long impactAt) {
        return owns(success,impactAt) || (impactAt>=0 && impactAt<raisedAt);
    }
    public static boolean interrupted(long success,long impactAt,boolean shield,boolean braced) {
        return success>=0 && shield && braced && impactAt>success;
    }
    public static ParryPulse sample(Player p,float partial) {
        var c=ModAttachments.getData(p, ModAttachments.UTILITY_STATE).guard().pulse();
        if(c.at()<0)return NONE;
        float elapsed=GuardReactionClock.counterAge(p,c.at(),partial);
        if(elapsed<0||elapsed>=DURATION||!ShieldGuard.dual(p)||!UtilityPowerSystem.shieldReady(p))return NONE;
        var impact=ModAttachments.getData(p, ModAttachments.DEFENSE_IMPACT);
        return c.sample(elapsed,Mth.rotLerp(partial,p.yRotO,p.getYRot()),impact);
    }
}
