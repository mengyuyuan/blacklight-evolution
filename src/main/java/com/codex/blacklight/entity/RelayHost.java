package com.codex.blacklight.entity;

import com.codex.blacklight.swarm.RelaySignal;
import java.util.EnumSet;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;

public final class RelayHost extends HiveVariant {
    public final RelaySignal signal = new RelaySignal(this);

    public RelayHost(EntityType<? extends Monster> type, Level level) { super(type, level); }

    public void showSignal(int phase) { setAction(phase); }

    @Override protected void registerGoals() {
        super.registerGoals();
        goalSelector.addGoal(3, new net.minecraft.world.entity.ai.goal.MeleeAttackGoal(this, 1.0, false));
        goalSelector.addGoal(-2, new Goal() {
            { setFlags(EnumSet.of(Flag.MOVE)); }
            @Override public boolean canUse() { return signal != null && signal.atPost(); }
            @Override public boolean requiresUpdateEveryTick() { return true; }
            @Override public void tick() { getNavigation().stop(); }
        });
    }

    @Override public void tick() {
        super.tick();
        if (!level().isClientSide && isAlive() && !isRemoved()) signal.tick();
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        boolean applied = super.hurt(source, amount);
        if (applied && !level().isClientSide) signal.interrupt();
        return applied;
    }

    @Override public void cancelVariantAction() {
        super.cancelVariantAction();
        if (signal != null) signal.cancel();
    }
}
