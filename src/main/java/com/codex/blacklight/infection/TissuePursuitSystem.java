package com.codex.blacklight.infection;

import com.codex.blacklight.combat.ConsumeControl;
import com.codex.blacklight.combat.ImpactControl;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.TissuePursuit.Medium;
import com.codex.blacklight.power.BiomassSystem;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.WaterBoundPathNavigation;

/** Server thread only. Neither cache retains a mob, a goal, a target or a world. */
public final class TissuePursuitSystem {
    private TissuePursuitSystem() {}
    private record Sample(int tick, Medium medium, TissueInheritance genes, TissuePursuit gait) {}
    private static final Map<Mob, Sample> SAMPLES = new WeakHashMap<>();
    private record Applied(boolean air, AttributeModifier modifier) {}
    private static final Map<Mob, Applied> APPLIED = new WeakHashMap<>();
    private static final net.minecraft.resources.ResourceLocation ID =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("blacklight", "tissue_pursuit");

    private static boolean available(Mob mob, LivingEntity target) {
        return !mob.level().isClientSide && mob.isAlive() && !mob.isRemoved() && !mob.isNoAi()
                && mob.level().getDifficulty() != Difficulty.PEACEFUL && !mob.isBaby()
                && !mob.isPassenger() && !mob.isVehicle() && !mob.isLeashed() && !mob.isInLava()
                && !(mob instanceof OwnableEntity owned && owned.getOwnerUUID() != null)
                && !(mob instanceof TamableAnimal pet && pet.isTame()) && !BiomassSystem.isBoss(mob)
                && target != null && target != mob && target.isAlive() && !target.isRemoved()
                && !target.isPassenger() && !target.isVehicle() && target.level() == mob.level()
                && !ImpactControl.stunned(mob) && !ConsumeControl.ownsMotion(mob);
    }

    private static Medium environment(Mob mob) {
        if (mob.isInWater()) return Medium.WATER;
        String family = TissueActions.family(mob);
        if ("water".equals(family) || mob.getNavigation() instanceof WaterBoundPathNavigation) return null;
        if ("air".equals(family) || mob.getNavigation() instanceof FlyingPathNavigation) return Medium.AIR;
        return "ground".equals(family) ? Medium.GROUND : null;
    }

    /** Converted hosts use their own movement commands. Keep scripted actions independent. */
    public static double converted(BlacklightInfectedHost host, LivingEntity target, CompoundTag memory) {
        if (host.tissueAge() < TissueGrowth.MATURITY_TICKS || !available(host, target)
                || host.getTarget() != target || host.hostData().getBoolean("Tamed")
                || host.isEvolved() || host.isMetamorphosing() || host.hasMultipartBody()
                || host.devourerIdentity() || DevourerFeedingSystem.isDevourer(host)
                || host.isColossusStaggered() || host.vascular().active() || host.organActionCore() != null
                || !host.nativeAction().isEmpty() || host.tissueStrikeElapsed(0) >= 0) return 1;
        var medium = environment(host);
        if (medium == null) return 1;
        var genes = host.tissueInheritance();
        var gait = cached(host, medium, genes);
        if (gait == null) gait = sample(host, medium, genes, host.nativeTissuePlan(), host.tissueAge(),
                host.tissueBodyScale(), host.knownNativeTissueCore(), memory);
        return gait.factor(gap(host, target));
    }

    private static double gap(Mob mob, LivingEntity target) {
        return (mob.distanceTo(target) - .5 * (mob.getBbWidth() + target.getBbWidth()))
                / Math.max(.6, mob.getBbWidth());
    }

    private static TissuePursuit cached(Mob mob, Medium medium, TissueInheritance genes) {
        var old = SAMPLES.get(mob);
        return old != null && old.genes == genes && old.medium == medium
                && mob.tickCount - old.tick >= 0 && mob.tickCount - old.tick < 20 ? old.gait : null;
    }

    private static TissuePursuit sample(Mob mob, Medium medium, TissueInheritance genes,
                                        int plan, long age, float scale, TissueCore core, CompoundTag memory) {
        TissueCore learned = memory.contains("Bud") && TissueNicheSystem.enabled()
                ? TissueCore.byId(memory.getString("Bud")) : null;
        var gait = TissuePursuit.derive(medium, plan, age, scale, core, genes, learned);
        SAMPLES.put(mob, new Sample(mob.tickCount, medium, genes, gait));
        return gait;
    }

    /** Caller already validated the native infection and the current goal's prey. */
    static double nativeFactor(Mob mob, LivingEntity prey) {
        var data = mob.getPersistentData().getCompound(NativeInfection.DATA);
        long age = data.getLong("Age");
        if (age < TissueGrowth.MATURITY_TICKS) return 1;
        var medium = environment(mob);
        if (medium == null || mob.isMultipartEntity() || !available(mob, prey)
                || NativeTissueVascular.active(mob) || TissueActions.core(mob) != null) return 1;
        var genes = NativeTissue.inheritance(mob);
        var gait = cached(mob, medium, genes);
        if (gait == null) gait = sample(mob, medium, genes, ColossusArchetypeCombat.hostPlan(mob),
                age, NativeInfection.bodyScale(mob), NativeTissue.knownCore(mob), data.getCompound("Niche"));
        return gait.factor(gap(mob, prey));
    }

    /** No direct orders to another mod's navigator. A target alone isn't a pursuit:
     * require a live route ending at that prey. Strafing, idling and autonomous
     * controllers with no such route keep their original speed. The cooperative
     * fallback has no getTarget() and applies its own factor in moveTo instead. */
    static void nativeTick(Mob mob) {
        var target = mob.getTarget();
        if (target == null || mob.getNavigation().isDone()) {
            revoke(mob);
            return;
        }
        var end = mob.getNavigation().getTargetPos();
        if (end == null || end.distSqr(target.blockPosition()) > 4) {
            revoke(mob);
            return;
        }
        double amount = Math.rint((nativeFactor(mob, target) - 1) * 100) / 100;
        if (amount == 0 || !NativeInfectionCombat.validTarget(mob, target)) {
            revoke(mob);
            return;
        }
        boolean air = environment(mob) == Medium.AIR && !mob.onGround();
        var previous = APPLIED.get(mob);
        if (previous != null && previous.air != air) revoke(mob);
        var speed = mob.getAttribute(air ? Attributes.FLYING_SPEED : Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        var old = speed.getModifier(ID);
        // A foreign modifier under the same ID, even a replacement after we
        // applied ours, is never removed or overwritten.
        if (old != null && (previous == null || old != previous.modifier)) return;
        if (old != null && old.amount() == amount) return;
        if (old != null) speed.removeModifier(ID);
        var modifier = new AttributeModifier(ID, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        speed.addTransientModifier(modifier);
        APPLIED.put(mob, new Applied(air, modifier));
    }

    private static void revoke(Mob mob) {
        var applied = APPLIED.remove(mob);
        if (applied == null) return;
        var speed = mob.getAttribute(applied.air ? Attributes.FLYING_SPEED : Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.getModifier(ID) == applied.modifier) speed.removeModifier(ID);
    }

    static void clear(Mob mob) {
        if (mob.level().isClientSide) return;
        revoke(mob);
        SAMPLES.remove(mob);
    }
}
