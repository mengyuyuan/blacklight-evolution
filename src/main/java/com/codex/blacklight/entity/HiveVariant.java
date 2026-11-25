package com.codex.blacklight.entity;

import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.swarm.SwarmController;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Server actions and their start times are shared by tracked clients. */
public abstract class HiveVariant extends Monster {
    private com.codex.blacklight.city.StrategicHordeSystem.FieldOrder strategic;
    public com.codex.blacklight.city.StrategicHordeSystem.FieldOrder strategicOrder(){return strategic;}
    public void bindStrategicOrder(com.codex.blacklight.city.StrategicHordeSystem.FieldOrder order){strategic=order;}
    private static final EntityDataAccessor<Integer> ACTION = SynchedEntityData.defineId(HiveVariant.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> START = SynchedEntityData.defineId(HiveVariant.class, EntityDataSerializers.LONG);

    protected HiveVariant(EntityType<? extends Monster> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder attributes(double health, double speed, double attack) {
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, health)
                .add(Attributes.MOVEMENT_SPEED, speed).add(Attributes.ATTACK_DAMAGE, attack)
                .add(Attributes.FOLLOW_RANGE, 32).add(Attributes.STEP_HEIGHT, 1);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ACTION, 0);
        builder.define(START, 0L);
    }

    public int action() { return entityData.get(ACTION); }
    public float actionAge(float partial) { return Math.max(0, level().getGameTime() - entityData.get(START) + partial); }
    protected void setAction(int action) {
        if (action == action()) return;
        entityData.set(START, level().getGameTime());
        entityData.set(ACTION, action);
    }

    public void cancelVariantAction() { setAction(0); }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(7, new WaterAvoidingRandomStrollGoal(this, .7));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, LivingEntity.class, 15, true, false, this::validTarget));
    }

    public boolean validTarget(LivingEntity target) {
        if (target == null || target == this || !target.isAlive() || target.level() != level() || isAlliedTo(target)) return false;
        if(strategic!=null)return strategic.permits(this,target);
        if (SwarmController.bound(this)) return SwarmController.permits(this, target);
        if (target instanceof Player player) return !player.isCreative() && !player.isSpectator() && !DisguiseSystem.fooled(this, player);
        return target instanceof Mob && (!BlacklightInfectionSystem.isInfected(target)||ChoirMind.opponents(this,target));
    }

    @Override public boolean isAlliedTo(Entity other) {
        return other instanceof Mob mob && BlacklightInfectionSystem.isInfected(mob) && !ChoirMind.opponents(this,other) || super.isAlliedTo(other);
    }
}
