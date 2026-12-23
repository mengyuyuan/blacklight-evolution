package com.codex.blacklight.combat;

import com.codex.blacklight.config.CrossModCombatConfig;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;

/** Some bosses count hurt calls even when they reject damage. Their own hurt
 * method also owns phase changes and damage limits. No optional mod classes. */
public final class BossSkillDamage {
    private BossSkillDamage() {}

    public static boolean applies(LivingEntity target) {
        return !(target instanceof Player) && CrossModCombatConfig.playerSkillBoss(target.getType());
    }

    /** Preserve player attribution, damage caps and rejected hits through both
     * cross-mod hooks. Leave projectiles, spells and completed consumes alone. */
    public static boolean useBossRules(LivingEntity target, DamageSource source) {
        return source != null && source.getEntity() instanceof Player player
                && source.getDirectEntity() == player && source.is(DamageTypes.PLAYER_ATTACK)
                && applies(target) && !(target instanceof Mob mob && ConsumeLastChance.executing(mob));
    }
}
