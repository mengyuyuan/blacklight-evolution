package com.codex.blacklight.infection;

import com.codex.blacklight.config.GameplayBalanceConfig;
import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.MilitaryFaction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/** Blackwatch infantry versus the simulated wild population. No global health changes. */
public final class OutbreakBalance {
    private OutbreakBalance() {}

    public static float scale(LivingEntity actor, LivingEntity target, float damage, int stage) {
        if (!(actor instanceof MilitarySoldier soldier) || soldier.faction()!=MilitaryFaction.BLACKWATCH
                || !(target instanceof Mob mob) || controlled(actor) || controlled(mob)
                || BlacklightInfectionSystem.isInfected(soldier)) return damage;
        boolean wild = mob instanceof BlacklightCommonInfected
                || (mob instanceof BlacklightInfectedHost host
                    ? !host.hasMultipartBody() && !host.devourerIdentity()
                    : NativeInfection.active(mob));
        return wild ? (float)(damage*GameplayBalanceConfig.blackwatchDamage(stage)) : damage;
    }

    private static boolean controlled(LivingEntity entity) {
        return MorphBodyManager.isMorphBody(entity) || MorphBodyManager.ownerOf(entity)!=null;
    }
}
