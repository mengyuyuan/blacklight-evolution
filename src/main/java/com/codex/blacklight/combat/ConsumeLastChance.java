package com.codex.blacklight.combat;

import com.codex.blacklight.config.GameplayBalanceConfig;
import com.codex.blacklight.entity.BackspineQuill;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.damagesource.DamageTypes;
import com.codex.blacklight.registry.ModAttachments;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/** One saved opportunity on the first qualifying lethal hit from any weapon. */
@EventBusSubscriber(modid="blacklight")
public final class ConsumeLastChance {
    private static final String USED="BlacklightConsumeLastChanceUsed";
    private static final String WAITING="BlacklightConsumeAwaitingFinisher";
    private static final String LAST_ATTACK="BlacklightConsumeOpeningAttack";
    private static boolean protectable(Mob mob) {
        float maximum=mob.getMaxHealth();
        return Float.isFinite(maximum) && !ConsumeSystem.smallHealthTarget(mob);
    }
    public static boolean awaitingFinisher(Entity entity) {
        return entity instanceof Mob mob && mob.getHealth() <= 1
                && mob.getPersistentData().getBoolean(WAITING)
                && GameplayBalanceConfig.value(GameplayBalanceConfig.CONSUME_LAST_CHANCE)
                && protectable(mob);
    }
    private static UUID actionId(DamageSource source) {
        if (source.getDirectEntity() instanceof BackspineQuill quill) return quill.volleyId();
        if (source.getDirectEntity() instanceof ServerPlayer player && source.is(DamageTypes.PLAYER_ATTACK))
            return WeaponCombatSystem.currentAttackId(player);
        return null;
    }
    private record Hit(DamageSource source,long tick) {}
    private static final Map<Mob,Hit> HITS=new WeakHashMap<>();
    private static final ThreadLocal<Set<Mob>> EXECUTING=ThreadLocal.withInitial(()->Collections.newSetFromMap(new IdentityHashMap<>()));
    private static final ThreadLocal<Boolean> SETTING_FINISHER_HEALTH=ThreadLocal.withInitial(()->Boolean.FALSE);
    private ConsumeLastChance() {}

    public static boolean isSettingFinisherHealth() {
        return Boolean.TRUE.equals(SETTING_FINISHER_HEALTH.get());
    }
    public static boolean isBlockedSameAttack(LivingEntity entity, DamageSource source) {
        if (!(entity instanceof Mob target) || source == null || !awaitingFinisher(target) || executing(target)) return false;
        UUID attack = actionId(source);
        return attack != null && target.getPersistentData().hasUUID(LAST_ATTACK)
                && target.getPersistentData().getUUID(LAST_ATTACK).equals(attack);
    }

    public static boolean executing(Mob target){return EXECUTING.get().contains(target);}
    public static boolean used(Mob target){return target.getPersistentData().getBoolean(USED);}
    /** Infection replaces an entity; it must not renew its spent opportunity. */
    public static void inherit(Mob source,Mob replacement){if(used(source))replacement.getPersistentData().putBoolean(USED,true);}
    /** A completed absorption executes normally, including bosses and slime prey.
     * The scope ends even if another mod throws or cancels the execution. */
    public static boolean execute(Mob target,BooleanSupplier execution){
        var scope=EXECUTING.get();boolean added=scope.add(target);
        try{return execution.getAsBoolean();}
        finally{if(added)scope.remove(target);if(scope.isEmpty())EXECUTING.remove();}
    }
    public static boolean shouldGuardForConsume(
            boolean isBoss,
            boolean isNewSpecies,
            boolean isLockedTarget,
            boolean isQuillMarked,
            boolean playerNeedsHeal,
            boolean isDevastator) {
        if (isBoss || isLockedTarget || isQuillMarked) return true;
        if (isDevastator) return false;
        return isNewSpecies || playerNeedsHeal;
    }

    private static boolean hasCapturedSpecies(ServerPlayer player, Mob target) {
        String typeId = BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).toString();
        if (ModAttachments.getData(player, ModAttachments.DISGUISE_IDENTITY).type().equals(typeId)) return true;
        for (var entry : ModAttachments.getData(player, ModAttachments.DISGUISE_LIBRARY).identities()) {
            if (entry.type().equals(typeId)) return true;
        }
        return false;
    }

    public static boolean shouldProtectHit(Mob target, DamageSource source) {
        if (!GameplayBalanceConfig.value(GameplayBalanceConfig.CONSUME_LAST_CHANCE)
                || !protectable(target) || used(target) || executing(target)
                || CrossModCombat.administrative(source) || !ownedHit(target, source)
                || !ConsumeSystem.eligibleBiomass(target)) {
            return false;
        }
        if (source.getEntity() instanceof ServerPlayer player) {
            boolean isBoss = ConsumeSequence.boss(target)
                    || com.codex.blacklight.power.BiomassSystem.isBoss(target);
            if (!isBoss && source.getDirectEntity() instanceof BackspineQuill
                    && QuillHarvest.canHarvestImpact(player, target)) {
                return false;
            }
            boolean isLocked = CombatTargeting.lockedEntity(player) == target;
            boolean isQuillMarked = QuillHarvest.mark(target).hasUUID("owner");
            boolean isNewSpecies = !hasCapturedSpecies(player, target);
            boolean playerNeedsHeal = player.getHealth() < player.getMaxHealth() * 0.70F;
            boolean isDevastator = DevastatorSystem.active(player);
            return shouldGuardForConsume(isBoss, isNewSpecies, isLocked, isQuillMarked, playerNeedsHeal, isDevastator);
        }
        return QuillHarvest.mark(target).hasUUID("owner");
    }

    private static void enterFinisherWindow(Mob target, DamageSource source) {
        target.getPersistentData().putBoolean(USED, true);
        UUID attack = actionId(source);
        if (attack != null) target.getPersistentData().putUUID(LAST_ATTACK, attack);
        SETTING_FINISHER_HEALTH.set(Boolean.TRUE);
        try {
            target.setHealth(1);
        } finally {
            SETTING_FINISHER_HEALTH.remove();
        }
        target.getPersistentData().putBoolean(WAITING, true);
        float yaw = source.getEntity() == null ? target.getYRot() : source.getEntity().getYRot();
        ImpactControl.consumeOpening(target, yaw);
    }

    public static boolean tryInterceptLethalBypass(LivingEntity entity, DamageSource source) {
        if (!(entity instanceof Mob target) || target.level().isClientSide || executing(target)) return false;
        if (isBlockedSameAttack(target, source)) return true;
        if (!awaitingFinisher(target) && source != null && shouldProtectHit(target, source)) {
            enterFinisherWindow(target, source);
            return true;
        }
        return false;
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void attack(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (!(event.getEntity() instanceof Mob target) || target.level().isClientSide) return;
        if (isBlockedSameAttack(target, event.getSource())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void incoming(LivingHurtEvent event){
        if(!(event.getEntity() instanceof Mob target)||target.level().isClientSide)return;
        HITS.remove(target);
        if (isBlockedSameAttack(target, event.getSource())) {
            event.setCanceled(true);
            return;
        }
        if(event.isCanceled()||event.getAmount()<=0)return;
        if(target.getHealth()>0 && shouldProtectHit(target, event.getSource()))
            HITS.put(target,new Hit(event.getSource(),target.level().getGameTime()));
    }
    private static boolean ownedHit(Mob target,DamageSource source) {
         if (source.getEntity() instanceof ServerPlayer player)
             return player.isAlive() && !player.isSpectator() && player.level()==target.level()
                     && ModAttachments.available(player) && ModAttachments.getData(player,ModAttachments.PLAYER_STATE).isInfected();
         // A saved parasite still ticks when its owner logs out or changes dimensions.
         return source.getEntity()==null && source.is(QuillHarvest.DRAIN) && QuillHarvest.mark(target).hasUUID("owner");
     }
     @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void death(LivingDeathEvent event){
        if(!(event.getEntity() instanceof Mob target)||target.level().isClientSide)return;
        var hit=HITS.remove(target);
        if(event.isCanceled()||hit==null||hit.source()!=event.getSource()||hit.tick()!=target.level().getGameTime()
                ||!protectable(target)||used(target)||EXECUTING.get().contains(target)
                ||!GameplayBalanceConfig.value(GameplayBalanceConfig.CONSUME_LAST_CHANCE))return;
        enterFinisherWindow(target, hit.source());
        event.setCanceled(true);
    }
    @SubscribeEvent public static void heal(net.minecraftforge.event.entity.living.LivingHealEvent event) {
        if (!event.getEntity().level().isClientSide && (awaitingFinisher(event.getEntity()) || QuillHarvest.isExtracting(event.getEntity()))) event.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void finish(net.minecraftforge.event.entity.living.LivingDamageEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof Mob target) || target.level().isClientSide) return;
        if (ConsumeContactDamage.owns(target, event.getSource()) || !awaitingFinisher(target) || executing(target)) return;
        if (event.getAmount() <= 0) return;
        if ((event.getSource().getEntity() != null || ownedHit(target, event.getSource())) && event.getAmount() < 1) {
            event.setAmount(1);
        }
        if (ownedHit(target, event.getSource())) {
            target.getPersistentData().remove(WAITING);
        }
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){HITS.keySet().removeIf(m->m.getServer()==event.getServer());}
}
