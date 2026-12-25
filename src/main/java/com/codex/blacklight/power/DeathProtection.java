package com.codex.blacklight.power;

import com.codex.blacklight.apex.ApexVirusEngine;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.util.FakePlayer;

/** A lethal event may be cancelled only if the entity actually survived the health write. */
public final class DeathProtection {
    private DeathProtection() {}

    /** Transient marker on this particular player instance, never copied to a new life. */
    public interface SavedPlayer {
        void blacklight$markDeathPrevented();
    }

    public static boolean confirmSurvival(LivingEntity entity) {
        if (!recovered(entity)) return false;
        if (entity instanceof SavedPlayer player) player.blacklight$markDeathPrevented();
        return true;
    }

    public static boolean handles(ServerPlayer player) {
        if (player instanceof FakePlayer || player.isSpectator() || player.isRemoved()
                || !ModAttachments.available(player)) return false;
        // At zero HP PrototypeMetabolism.active() is already false.
        var state = ModAttachments.peekData(player, ModAttachments.PLAYER_STATE, null);
        return (state != null && state.isInfected() && state.isPrototypeMode())
                || BiomassSystem.active(player) || ApexVirusEngine.effectiveStage(player) >= 5;
    }

    static boolean positiveHealth(float value) {
        return Float.isFinite(value) && value > 0F;
    }

    public static boolean recovered(LivingEntity entity) {
        return !entity.isRemoved() && entity.isAlive() && positiveHealth(entity.getHealth());
    }

    static boolean restore(ServerPlayer player, float health) {
        if (player.isRemoved() || !positiveHealth(health)) return false;
        player.setHealth(health);
        return confirmSurvival(player);
    }
}
