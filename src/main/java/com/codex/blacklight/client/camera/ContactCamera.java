package com.codex.blacklight.client.camera;

import com.codex.blacklight.client.ClientTargetLock;
import com.codex.blacklight.client.PresentationSettings;
import com.codex.blacklight.combat.WeaponMove;
import com.codex.blacklight.network.PhysicalFeedbackPayload;
import com.codex.blacklight.network.PhysicalFeedbackPayload.Effect;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** One view-only impact shared by vanilla first/third person and the chase rig.
 * No entity angles, lock coordinates or ballistic inputs are written here. */
public final class ContactCamera {
    private static final ImpactEnvelope KICK=new ImpactEnvelope();
    private static int owner;
    private static double expires;
    private ContactCamera() {}

    public static boolean accepts(PhysicalFeedbackPayload p) {
        return p.combatImpact() || p.effect()==Effect.HEAVY_LANDING || p.effect()==Effect.DEVASTATING_LANDING;
    }

    static double peak(Effect effect, double amount) {
        if (!Double.isFinite(amount) || amount<=0) return 0;
        boolean heavy=switch (effect) {
            case HAMMER_SLAM, HEAVY_LANDING, DEVASTATING_LANDING, GROUND_SPIKE, UPPERCUT_LAUNCH,
                 BOSS_STRIKE, BOSS_BREAK, BOSS_WEAK, SHIELD_PARRY -> true;
            case CLAW_HEAVY, BLADE_HEAVY, HAMMER_IMPACT, MUSCLE_IMPACT, SPINE_VOLLEY, SHIELD_BRACE -> amount>=.82;
            default -> false;
        };
        return heavy ? Math.min(1,amount*.72) : Math.min(1D/3,amount*.43);
    }

    static int side(WeaponMove move, int fallback) {
        if (move==null) return fallback;
        return switch (move.uncharged()) {
            case CLAW_AUTO2, HAMMER_HOOK, HAMMER_COMBO_D, MUSCLE_CROSS, AIR_AUTO2, BLADE_RETURN,
                 BLADE_COMBO_C2, WHIP_RETURN, TENDRIL_SLASH_1 -> -1;
            case HAMMER_JAB, HAMMER_COMBO_C, MUSCLE_JAB, AIR_AUTO1, AIR_AUTO3, TENDRIL_SLASH_2 -> 1;
            case AIR_AUTO4, HAMMER_QUAKE, HAMMER_DROP, HAMMER_COMBO_SPECIAL, TENDRIL_CROSS_TEAR -> 0;
            default -> fallback;
        };
    }

    public static void accept(PhysicalFeedbackPayload p) {
        var player=Minecraft.getInstance().player;
        double magnitude=peak(p.effect().pattern(),p.intensity());
        if (player==null || magnitude<=0) return;
        double now=System.nanoTime()*1.e-9;
        if (owner!=player.getId()) {KICK.clear();owner=player.getId();}
        boolean heavy=magnitude>1D/3;
        double lateral=p.lateralSign();
        double pitch=switch(p.effect().pattern()){
            case MUSCLE_IMPACT, UPPERCUT_LAUNCH, SPINE_SHOT_LEFT, SPINE_SHOT_RIGHT, SPINE_VOLLEY -> -.92;
            case CLAW_HIT, CLAW_RETURN, BLADE_RETURN, BLADE_CUT, WHIP_SNAP, WHIP_RETURN_SNAP -> -.32;
            default -> .82;
        };
        switch(p.effect()) {
            case SHIELD_BRACE, SHIELD_PARRY -> {
                var load=ModAttachments.getData(player, ModAttachments.DEFENSE_IMPACT);
                // Incoming direction is projectile travel, hence positive forward means a rear catch.
                if (Math.abs(player.level().getGameTime()-load.at())<=5) {
                    double yaw=Math.toRadians(player.getYRot());
                    lateral=Math.cos(yaw)*load.x()+Math.sin(yaw)*load.z();
                    pitch=-.85*(-Math.sin(yaw)*load.x()+Math.cos(yaw)*load.z());
                }
            }
            case CLAW_HIT, CLAW_RETURN, CLAW_HEAVY, HAMMER_IMPACT, HAMMER_SLAM, UPPERCUT_LAUNCH,
                 WHIP_SNAP, WHIP_RETURN_SNAP, BLADE_CUT, BLADE_RETURN, BLADE_HEAVY, MUSCLE_IMPACT ->
                lateral=side(ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL).spec(),p.lateralSign());
            default -> {}
        }
        KICK.hit(now,magnitude,lateral,pitch,heavy?.028:.017,heavy?.016:.004,heavy?.154:.088);
        expires=now+.21;
    }

    /** Share the existing peak limiter with the combat cue on the same frame. */
    public static void plate(com.codex.blacklight.network.GunplayFeedbackPayload hit) {
        var player=Minecraft.getInstance().player;
        if (player==null || player.getId()!=(int)(hit.seed()>>>32) ||
                !com.codex.blacklight.config.GunplayClientConfig.CAMERA_KICK.get())return;
        double distance=player.getEyePosition().distanceToSqr(hit.x(),hit.y(),hit.z());
        double gain=Math.min(1,.34+.43*hit.size())/Math.max(1,Math.sqrt(distance)*.071);
        if (gain<.17)return;
        if (owner!=player.getId()) {KICK.clear();owner=player.getId();}
        double now=System.nanoTime()*1.e-9;
        double yaw=Math.toRadians(player.getYRot());
        double side=hit.nx()*Math.cos(yaw)+hit.nz()*Math.sin(yaw);
        // Top hits drive down. Horizontal hits kick back off the plate.
        KICK.hit(now,gain,side,hit.ny()>.52?.95:-.85,.018,.026,.157);
        expires=now+.21;
    }

    public static Vec3 rotation(boolean first) {
        if (expires==0) return Vec3.ZERO;
        double now=System.nanoTime()*1.e-9;
        if(now>=expires) {expires=0;return Vec3.ZERO;}
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.player.getId()!=owner || mc.screen!=null) return Vec3.ZERO;
        double amount=KICK.value(now);
        if (amount<=.0001) return Vec3.ZERO;
        double scale=mc.options.screenEffectScale().get()*PresentationSettings.shake();
        return angles(first, ClientTargetLock.hasValidLock(), scale, amount, KICK.direction(now), KICK.weight(now));
    }

    static Vec3 angles(boolean first, boolean locked, double scale, double amount, double side, double pitch) {
        if (scale<=0 || amount<=0 || !Double.isFinite(scale+amount+side+pitch)) return Vec3.ZERO;
        double x=Math.max(-1,Math.min(1,pitch));
        double y=first || locked ? 0 : Math.max(-1,Math.min(1,side))*.34;
        double z=Math.max(-1,Math.min(1,side))*.78;
        double cap=(first?.45:.80) * (locked?.5:1) * Math.min(1,scale) * Math.min(1,amount);
        double k=cap/Math.max(1,Math.sqrt(x*x+y*y+z*z));
        return new Vec3(x*k,y*k,z*k);
    }
}
