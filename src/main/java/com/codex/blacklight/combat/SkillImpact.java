package com.codex.blacklight.combat;

import com.codex.blacklight.network.PhysicalFeedbackPayload;
import com.codex.blacklight.network.PhysicalFeedbackPayload.Effect;
import com.codex.blacklight.registry.ModWeaponSounds;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Shape feedback on the contact clock without adding a second damage or stun window. */
public final class SkillImpact {
    private SkillImpact() {}

    /** Fast penetration, a short elastic settlement, then let gravity take the released body. */
    static double pinLift(long age, long remaining, double height) {
        if (age <= 0 || remaining <= 0) return 0;
        double size = Math.min(1, Math.max(.60, height / 1.65));
        double rise = 1 - Math.pow(1 - Math.min(1, age / 3.0), 3);
        double settle = BioBombBeat.smooth((age - 3) / 4.0);
        return size * rise * (.67 - .28*settle) * (.60 + .40*BioBombBeat.smooth(remaining/3.0));
    }

    static float near(double distance) {
        if (!Double.isFinite(distance)) return 0;
        return (float)(1 - BioBombBeat.smooth((distance - 6) / 47));
    }

    static float spikeForce(int bodies, int hulls, float held) {
        if (bodies <= 0 && hulls <= 0) return 0;
        float charge = Float.isFinite(held) ? Math.max(0,Math.min(1,held)) : 0;
        return Math.min(1.45F, .91F + .23F*charge + (hulls>0?.16F:0)
                + .075F*Math.min(3,Math.max(0,bodies+hulls-1)));
    }

    static int accents(int targets) {
        return targets <= 0 ? 0 : Math.min(3,targets);
    }

    static void pulse(ServerPlayer owner, Vec3 point, Effect effect, float force) {
        if (owner == null || !owner.isAlive() || owner.isSpectator() || point == null) return;
        float strength = force * near(owner.position().distanceTo(point));
        if (strength > .025F)
            PacketDistributor.sendToPlayer(owner, new PhysicalFeedbackPayload(effect,strength));
    }

    static void spike(ServerPlayer player, Vec3 point, int bodies, int hulls, float charge) {
        if (bodies>0) ModWeaponSounds.spatial(player,"consume.pierce",point,.80F,1.09F);
        pulse(player,point,Effect.GROUND_SPIKE,spikeForce(bodies,hulls,charge));
    }

    /** Exactly one primary contact per cast, even when the secondary track arrives first. */
    static void firstWave(ServerPlayer owner, int kind, Vec3 point, boolean flesh) {
        if (kind == 0) {
            if (flesh) ModWeaponSounds.spatial(owner,"consume.pierce",point,.86F,.97F);
            pulse(owner,point,Effect.GROUND_SPIKE,1.32F);
        } else if (kind == 1) {
            if (flesh) ModWeaponSounds.spatial(owner,"consume.tear",point,.78F,1.07F);
            pulse(owner,point,Effect.WHIP_RETURN_SNAP,1.14F);
        } else if (kind == 2) {
            pulse(owner,point,Effect.UPPERCUT_LAUNCH,1.1F);
        }
    }

    static void rupture(ServerPlayer owner, Vec3 center, boolean connected) {
        ModWeaponSounds.spatial(owner,"skill.tendril",center,.76F,1.10F);
        if (!connected) return;
        ModWeaponSounds.spatial(owner,"consume.cleave",center,1.02F,.96F);
        pulse(owner,center,Effect.HAMMER_IMPACT,1.08F);
    }

    /** Repeated web pressure can be heard locally. Only the first actual squeeze tugs the camera. */
    public static void squeeze(ServerPlayer owner, Vec3 center, int hurt, boolean first) {
        if (owner == null || hurt <= 0) return;
        ModWeaponSounds.spatial(owner,first?"consume.crush":"consume.grip",center,first?.89F:.36F,first?.99F:1.07F);
        if (first) pulse(owner,center,Effect.WHIP_RETURN_SNAP,.49F + .06F*accents(hurt));
    }

    public static void snap(ServerPlayer owner, Vec3 center, int hurt, boolean bomb, int tier) {
        if (owner == null) return;
        ModWeaponSounds.spatial(owner,"consume.tear",center,hurt==0?.39F:.85F,bomb?1.14F:1.06F);
        if (hurt <= 0) return;
        ModWeaponSounds.spatial(owner,bomb?"consume.finish":"consume.dent",center,tier>=2?.9F:.62F,bomb?.95F:1.09F);
        pulse(owner,center,bomb?Effect.HAMMER_SLAM:Effect.WHIP_SNAP,
                (bomb?1.10F:tier>=2?.84F:.50F)+.09F*accents(hurt));
    }
}
