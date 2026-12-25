package com.codex.blacklight.infection;

import com.codex.blacklight.combat.MutantMove;
import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.entity.*;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;

/** Server AI only. A helicopter operator supplies a living aim handle, never a second hit. */
public final class InfectedAirTargets {
    private InfectedAirTargets() {}

    public static boolean airborne(LivingEntity target) {
        if (target == null) return false;
        if (target instanceof MilitaryUav || InfectedAirContact.aircraft(target) != null) return true;
        if (target.onGround() || target.isInWaterOrBubble() || target.isPassenger()) return false;
        if (target instanceof Player p) {
            return p.isFallFlying() || p.getAbilities().flying
                    || ModAttachments.peekData(p, ModAttachments.WING_FLIGHT, com.codex.blacklight.movement.WingFlightState.EMPTY).flying()
                    || com.codex.blacklight.movement.GlideWindow.active(ModAttachments.peekData(p, ModAttachments.GLIDE_UNTIL, 0L), p.level().getGameTime());
        }
        return target instanceof FlyingMob || target instanceof FlyingAnimal flying && flying.isFlying()
                || target instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon;
    }

    private static boolean managed(Mob mob) {
        return !(mob instanceof EncounterMob encounter && encounter.kind() == EncounterKind.ELIZABETH_GREENE)
                && !MorphBodyManager.isAnyMorphProxy(mob) && BlacklightInfectionSystem.isInfected(mob);
    }

    private static boolean spitter(Mob mob) {
        return mob instanceof BlacklightMutant mutant && mutant.kind() == BlacklightMutant.Kind.SPITTER;
    }

    private static boolean hasRange(Mob actor, LivingEntity target, BlackwatchHelicopter craft) {
        double distance = craft == null ? actor.distanceTo(target)
                : actor.getBoundingBox().getCenter().distanceTo(craft.getBoundingBox().getCenter());
        if (actor instanceof BlacklightMutant mutant && spitter(actor))
            return distance <= MutantMove.SPITTER_SHOT.initiationRange() && mutant.airShotReady(target);
        if (actor instanceof BlacklightInfectedHost host) {
            if (host.isMetamorphosing() || DevourerFeedingSystem.isDevourer(host)) return false;
            if (host.isEvolved()) {
                return host.evolvedArchetype() == EvolvedSpecialMove.VOLLEY.type
                        && host.evolvedAirReady(target) && distance >= 5 && distance <= EvolvedSpecialMove.VOLLEY.range + host.getBbWidth();
            }
            if (host.nativeCombat().canEngageAir(target, craft != null, distance)) return true;
        }
        if (craft != null) return false;
        if (actor instanceof RangedAttackMob && NativeInfection.active(actor)) return distance <= 16;
        return distance < 9 && (actor instanceof BlacklightInfectedHost || NativeInfection.active(actor))
                && TissueSecretion.canEngageAir(actor, target);
    }

    public static boolean permits(Mob actor, LivingEntity target) {
        if (!airborne(target) || !managed(actor)) return true;
        if (actor == target || !target.isAlive() || target.isRemoved() || actor.level() != target.level()
                || actor.isAlliedTo(target) || target.isAlliedTo(actor)) return false;
        var craft = InfectedAirContact.aircraft(target);
        if (!hasRange(actor, target, craft)) return false;
        if (craft != null && (craft.combat().operator() != target || !InfectedAirContact.hostile(actor, craft))) return false;
        return actor.hasLineOfSight(craft != null ? craft : target);
    }

    // Vanilla nearest-target goals search a shallow vertical band. Look above it only for
    // idle ranged mobs, staggered across ticks. Never replace an existing ground target.
    public static void tick(Mob mob) {
        if (mob.isNoAi() || mob.isPassenger() || !mob.isAlive() || !(mob.level() instanceof ServerLevel level)
                || level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) return;
        var current = mob.getTarget();
        if (current != null) {
            if (airborne(current) && !permits(mob, current)) {
                mob.setTarget(null);
                mob.getNavigation().stop();
            }
            return;
        }
        if ((mob.tickCount + mob.getId()) % 12 != 0) return;
        double range;
        if (spitter(mob)) range = MutantMove.SPITTER_SHOT.initiationRange();
        else if (mob instanceof BlacklightInfectedHost host) {
            if (host.isMetamorphosing() || DevourerFeedingSystem.controls(host) || TissueCompetition.controls(host)) return;
            range = host.isEvolved() ? (host.evolvedArchetype() == EvolvedSpecialMove.VOLLEY.type
                    ? EvolvedSpecialMove.VOLLEY.range + host.getBbWidth() : 0)
                    : host.nativeCombat().profile().ranged() ? host.nativeCombat().profile().range + Math.min(8,host.getBbWidth()) : 7;
        } else if (NativeInfection.active(mob) && mob instanceof RangedAttackMob) range = 16;
        else if (NativeInfection.active(mob) && (TissueActions.power(mob, TissueCore.BIPARTITE_REACTOR) > 0
                || TissueActions.power(mob, TissueCore.ELECTRIC_ORGAN) > 0)) range = 7;
        else return;
        if (range <= 0 || !managed(mob)) return;
        LivingEntity best = null;
        double nearest = Double.MAX_VALUE;
        for (var candidate : level.getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(range), InfectedAirTargets::airborne)) {
            double d = mob.distanceToSqr(candidate);
            if (d >= nearest || !candidate.isAlive() || candidate.isSpectator() || candidate.isInvisible()
                    || BlacklightInfectionSystem.isInfected(candidate) || !mob.isWithinRestriction(candidate.blockPosition())
                    || !mob.canAttack(candidate) || !permits(mob, candidate)) continue;
            if (mob instanceof BlacklightInfectedHost host && !TissueEcology.permits(host,candidate)) continue;
            best = candidate;
            nearest = d;
        }
        if (best != null) mob.setTarget(best);
    }
}
