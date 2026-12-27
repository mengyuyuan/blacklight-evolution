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

    private static void pierce(ServerPlayer player, Vec3 point, float pitch) {
        ModWeaponSounds.spatial(player,"consume.pierce",point,1F,pitch);
        // Ground spikes can land beyond the 28-block spatial sound radius.
        // Keep one restrained confirmation for the caster, never one per victim.
        double distance=player.position().distanceTo(point);
        float gain=near(distance)*.61F;
        if (distance<12) ModWeaponSounds.spatial(player,"consume.crush",point,gain,.94F);
        else if (gain>.02F) player.playNotifySound(ModWeaponSounds.event("consume.crush"),
                net.minecraft.sounds.SoundSource.PLAYERS,gain,.94F);
    }

    static void spike(ServerPlayer player, Vec3 point, int bodies, int hulls, float charge, boolean piercedFlesh) {
        if (bodies>0 && piercedFlesh) pierce(player,point,1.09F);
        pulse(player,point,Effect.GROUND_SPIKE,spikeForce(bodies,hulls,charge));
    }

    /** Exactly one primary contact per cast, even when the secondary track arrives first. */
    static void firstWave(ServerPlayer owner, int kind, Vec3 point, boolean flesh) {
        if (kind == 0) {
            if (flesh) pierce(owner,point,.97F);
            pulse(owner,point,Effect.GROUND_SPIKE,1.32F);
        } else if (kind == 1) {
            if (flesh) ModWeaponSounds.spatial(owner,"consume.tear",point,.78F,1.07F);
            pulse(owner,point,Effect.WEB_PULL,1.14F);
        } else if (kind == 2) {
            pulse(owner,point,Effect.WAVE_LIFT,1.1F);
        }
    }

    static void rupture(ServerPlayer owner, Vec3 center, boolean connected) {
        ModWeaponSounds.spatial(owner,"skill.tendril",center,.76F,1.10F);
        if (!connected) return;
        ModWeaponSounds.spatial(owner,"consume.cleave",center,1.02F,.96F);
        pulse(owner,center,Effect.HOST_RUPTURE,1.08F);
    }

    /** Repeated web pressure can be heard locally. Only the first actual squeeze tugs the camera. */
    public static void squeeze(ServerPlayer owner, Vec3 center, int hurt, boolean first) {
        if (owner == null || hurt <= 0) return;
        ModWeaponSounds.spatial(owner,first?"consume.crush":"consume.grip",center,first?.89F:.36F,first?.99F:1.07F);
        if (first) pulse(owner,center,Effect.WEB_PULL,.49F + .06F*accents(hurt));
    }

    /** Reuse the normal tissue receipt. Tension and release have opposite directions.
     * A web is distinct from a second weapon swing, even if the player is already attacking. */
    static Vec3 strandAxis(Vec3 anchor, Vec3 receiver, boolean snap) {
        Vec3 inward=anchor.subtract(receiver);
        if(inward.lengthSqr()<1.e-6)inward=new Vec3(0,1,0);
        return inward.normalize().scale(snap?-1:1);
    }

    public static void strand(ServerPlayer owner, net.minecraft.world.entity.LivingEntity target,
                              Vec3 anchor, boolean snap, int tier) {
        var box=target.getBoundingBox();
        Vec3 receiver=box.getCenter();
        Vec3 point=box.clip(anchor,receiver).orElse(receiver);
        var axis=strandAxis(anchor,receiver,snap);
        float size=snap ? tier>=3 ? 1.65F : tier==2 ? 1.38F : .92F : tier>=2 ? .85F : .58F;
        var style=snap ? com.codex.blacklight.infection.InfectedAttackStyle.BURST :
                com.codex.blacklight.infection.InfectedAttackStyle.TEAR;
        PlayerHitEffects.surface(owner,target,style,size,FleshStrike.GENERIC,false,point,axis,0);
    }

    public static void snap(ServerPlayer owner, Vec3 center, int hurt, boolean bomb, int tier) {
        if (owner == null) return;
        if (hurt <= 0) {
            ModWeaponSounds.spatial(owner,"consume.lash_recoil",center,.33F,1.04F);
            return;
        }
        ModWeaponSounds.spatial(owner,bomb?"consume.finish":"consume.tear",center,tier>=2?.93F:.69F,bomb?.98F:1.05F);
        pulse(owner,center,bomb?Effect.REMOTE_SLAM:Effect.WEB_TEAR,
                (bomb?1.10F:tier>=2?.84F:.50F)+.09F*accents(hurt));
    }
}
