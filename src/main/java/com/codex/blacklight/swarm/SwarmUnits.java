package com.codex.blacklight.swarm;

import com.codex.blacklight.combat.CombatOwnership;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.InfectedBossProfile;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.NativeInfection;
import com.codex.blacklight.power.ConsumeProgression;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobDespawnEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Adapts the original mob in place for the duration of its swarm membership. */
@EventBusSubscriber(modid = "blacklight")
public final class SwarmUnits {
    private static final TagKey<EntityType<?>> RECRUITABLE = TagKey.create(
            Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("blacklight", "swarm_recruitable"));

    private SwarmUnits() {}

    public static int commandCost(Mob unit) {
        if(apex(unit)||anchored(unit))return SwarmRoster.EVOLVED_HOST_COST;
        if(unit instanceof com.codex.blacklight.entity.BlacklightMutant||unit instanceof com.codex.blacklight.entity.EncounterMob)return 2;
        if (unit instanceof BlacklightInfectedHost host && host.isEvolved()) return SwarmRoster.EVOLVED_HOST_COST;
        if (unit instanceof com.codex.blacklight.entity.RelayHost || unit instanceof com.codex.blacklight.entity.ChoirMind) return SwarmRoster.EVOLVED_HOST_COST;
        if (unit instanceof BlacklightHunter || unit instanceof com.codex.blacklight.entity.HiveVariant) return 2;
        return 1;
    }

    public static float recruitHealthLimit(Player commander) {
        return ConsumeProgression.healthLimit(ConsumeProgression.progress(commander));
    }

    public static boolean needsWeakening(Player commander, Mob target) {
        float maximum = target.getMaxHealth();
        return maximum * 3.0 > commander.getMaxHealth() && target.getHealth() > maximum * recruitHealthLimit(commander);
    }

    public static boolean isPlayerOwned(Mob mob) {
        return mob instanceof OwnableEntity owned && owned.getOwnerUUID() != null
                || mob instanceof TamableAnimal pet && pet.isTame()
                || mob instanceof AbstractHorse horse && horse.isTamed()
                || mob.getBrain().hasMemoryValue(MemoryModuleType.LIKED_PLAYER)
                || CombatOwnership.player(mob) != null;
    }

    /** Capture source-only facts before conversion discards the foreign class. */
    public static boolean protectedSource(Mob mob) {
        return mob.isMultipartEntity() || protectedType(mob.getType()) || isPlayerOwned(mob);
    }

    private static boolean protectedType(EntityType<?> type) {
        return type.is(Tags.EntityTypes.BOSSES) || type.is(Tags.EntityTypes.CAPTURING_NOT_SUPPORTED);
    }
    public static boolean anchored(Mob mob){return mob instanceof com.codex.blacklight.entity.BlacklightHive||mob instanceof com.codex.blacklight.entity.BlacklightHydra||mob instanceof com.codex.blacklight.entity.EncounterMob e&&e.kind()==com.codex.blacklight.entity.EncounterKind.ELIZABETH_GREENE;}
    public static boolean apex(Mob mob){return mob instanceof com.codex.blacklight.entity.BlacklightSupremeHunter||mob instanceof com.codex.blacklight.entity.EncounterMob e&&e.kind().boss;}

    public static boolean isEligible(Mob mob) {
        if (mob == null || !mob.isAlive() || mob.isRemoved() || mob.isNoAi()
                || com.codex.blacklight.city.StrategicHordeSystem.member(mob)) return false;
        return recruitableSpecies(mob);
    }

    private static boolean recruitableSpecies(Mob mob) {
        var tags=mob.getPersistentData();if(tags.getBoolean(FlyerProjectionServer.TEMP_SUMMON_TAG)||tags.hasUUID("BlacklightGreeneOwner")||tags.hasUUID("GreeneMoltOwner")||tags.hasUUID("BlacklightHiveGuard")||tags.hasUUID("EncounterOwner")||isPlayerOwned(mob))return false;
        if (mob instanceof BlacklightInfectedHost host) {
            return !host.hasMultipartBody() && !host.devourerIdentity() && !host.hostData().getBoolean("Tamed")
                    && !host.hostData().getBoolean("SwarmProtectedSource") && !protectedType(host.getType())
                    && EntityType.byString(host.speciesId()).filter(SwarmUnits::protectedType).isEmpty();
        }
        if(mob instanceof com.codex.blacklight.entity.BlacklightHydra hydra)return hydra.freeWild();
        if(mob instanceof com.codex.blacklight.entity.EncounterMob encounter)return encounter.kind().enabled()&&!encounter.kind().military&&!encounter.greeneOutbreak();
        if(mob instanceof com.codex.blacklight.entity.BlacklightSupremeHunter s)return !s.isBeingConsumed()&&s.heldId()<0;
        if(mob instanceof com.codex.blacklight.entity.BlacklightHive)return true;
        if (protectedSource(mob)) return false;
        if (mob instanceof BlacklightCommonInfected || mob instanceof com.codex.blacklight.entity.HiveVariant) return true;
        if (mob instanceof BlacklightHunter hunter) {
            var data = hunter.getPersistentData();
            return !hunter.parasite() && !hunter.isBeingConsumed() && !hunter.isConsumeRemains()
                    && !com.codex.blacklight.combat.ConsumeControl.protectedEntity(hunter)
                    && !com.codex.blacklight.combat.ConsumeControl.ownsMotion(hunter)
                    && !data.hasUUID("BlacklightGreeneOwner") && !data.hasUUID("BlacklightHiveGuard")
                    && !data.hasUUID("EncounterOwner");
        }
        var id = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        if(InfectedBossProfile.forSpecies(id.toString())!=null)return false;
        return mob.getType().is(RECRUITABLE)||BlacklightInfectionSystem.isInfected(mob)||NativeInfection.active(mob);
    }

    /** Candidate check shared by escorts and explicit orders, independent of the current order. */
    public static boolean validTarget(Mob mob, LivingEntity candidate) {
        return candidate instanceof Mob other && other != mob && other.isAlive() && !other.isRemoved()
                && other.level() == mob.level() && !mob.isAlliedTo(other) && mob.canAttack(other)
                && !SwarmController.bound(other) && !isPlayerOwned(other)
                && (!other.getType().is(RECRUITABLE) && !BlacklightInfectionSystem.isInfected(other)
                    || com.codex.blacklight.entity.ChoirMind.opponents(mob,other));
    }

    public static boolean ownEscort(Player player, LivingEntity unit){
        return unit instanceof Mob mob && (SwarmController.bound(mob) && player.getUUID().equals(SwarmController.order(mob).getUUID("Owner"))
                ||com.codex.blacklight.city.StrategicHordeSystem.belongsTo(mob,player.getUUID()));
    }

    public static void attach(Mob mob) {
        if (mob instanceof BlacklightCommonInfected) return;
        if (mob.goalSelector.getAvailableGoals().stream().noneMatch(goal -> goal.getGoal() instanceof SwarmOrderGoal)) {
            mob.goalSelector.addGoal(-1, new SwarmOrderGoal(mob));
        }
    }

    public static void cancelAttack(Mob mob) {
        if (mob instanceof com.codex.blacklight.entity.HiveVariant variant) variant.cancelVariantAction();
        if (mob instanceof BlacklightCommonInfected common) common.cancelAttack();
        if (mob instanceof BlacklightHunter hunter && hunter.committedAttack()) hunter.cancelAttack();
        if (mob instanceof BlacklightInfectedHost host) host.cancelSwarmCombat();
        if(mob instanceof com.codex.blacklight.entity.BlacklightMutant mutant)mutant.cancelAttack();
        if(mob instanceof com.codex.blacklight.entity.EncounterMob encounter)encounter.cancelAttack();
    }

    /** Goal-driven mobs store their target in Mob. Brain-driven mobs use a registered memory. */
    public static void setTarget(Mob mob, LivingEntity target) {
        mob.setTarget(target);
        var brain = mob.getBrain();
        if (!brain.checkMemory(MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED)) return;
        if (target == null) {
            brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
        } else {
            var change = net.neoforged.neoforge.common.CommonHooks.onLivingChangeTarget(
                    mob, target, LivingChangeTargetEvent.LivingTargetType.BEHAVIOR_TARGET);
            if (!change.isCanceled() && change.getNewAboutToBeSetTarget() == target) {
                brain.setMemory(MemoryModuleType.ATTACK_TARGET, target);
            }
        }
    }

    public static void detach(Mob mob) {
        if (!(mob instanceof BlacklightCommonInfected)) {
            for (var wrapped : List.copyOf(mob.goalSelector.getAvailableGoals())) {
                if (wrapped.getGoal() instanceof SwarmOrderGoal) mob.goalSelector.removeGoal(wrapped.getGoal());
            }
        }
        cancelAttack(mob);
        setTarget(mob, null);
        mob.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        mob.getNavigation().stop();
    }

    @SubscribeEvent
    public static void joined(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof Mob mob && SwarmController.bound(mob)) {
            SwarmRoster.get(level).reconcileCost(mob.getUUID(), commandCost(mob));
            attach(mob);
        }
    }

    @SubscribeEvent
    public static void left(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof Mob mob
                && !(mob instanceof BlacklightCommonInfected) && mob.getRemovalReason() != null) {
            SwarmController.removed(mob, mob.getRemovalReason());
        }
    }

    @SubscribeEvent
    public static void despawn(MobDespawnEvent event) {
        if (SwarmController.bound(event.getEntity())) event.setResult(MobDespawnEvent.Result.DENY);
    }

    @SubscribeEvent
    public static void tick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Mob mob) || mob instanceof BlacklightCommonInfected
                || mob.level().isClientSide() || !SwarmController.bound(mob) || !mob.isAlive()) return;
        if (!recruitableSpecies(mob)) {
            SwarmController.release(mob);
            return;
        }
        SwarmController.updateAttack(mob);
        var target = mob.getTarget();
        if (target != null && !SwarmController.permits(mob, target)) {
            setTarget(mob, null);
        }
        // Brain-based mobs consume the attack memory independently of the goal selector.
        var brain = mob.getBrain();
        if (brain.hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && !SwarmController.permits(mob, brain.getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null))) {
            brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void target(LivingChangeTargetEvent event) {
        var candidate = event.getNewAboutToBeSetTarget();
        if (candidate != null && event.getEntity() instanceof Mob mob && !mob.level().isClientSide()
                && (SwarmController.bound(mob) && !SwarmController.permits(mob, candidate)
                ||!com.codex.blacklight.city.StrategicHordeSystem.allowedTarget(mob,candidate))) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onPlayerLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            SwarmController.pruneExpiredSkillCooldowns(sp.getUUID(), sp.serverLevel().getGameTime());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void damage(LivingIncomingDamageEvent event) {
        if(event.getSource().getEntity() instanceof Player player && ownEscort(player,event.getEntity())){event.setCanceled(true);return;}
        if (event.getSource().getEntity() instanceof Mob attacker && !attacker.level().isClientSide()
                && (SwarmController.bound(attacker) && !SwarmController.permits(attacker, event.getEntity())
                ||!com.codex.blacklight.city.StrategicHordeSystem.allowedTarget(attacker,event.getEntity()))) {
            event.setCanceled(true);
        }
    }
}
