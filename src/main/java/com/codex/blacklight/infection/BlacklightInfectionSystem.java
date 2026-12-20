package com.codex.blacklight.infection;

import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.world.LevelEntityCensus;
import com.codex.blacklight.config.GameplayBalanceConfig;
import com.codex.blacklight.compat.ParasiteSupremacy;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.tags.DamageTypeTags;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEffects;
import com.codex.blacklight.state.BlacklightState;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import com.codex.blacklight.combat.ForgeDamageEvent;
import com.codex.blacklight.combat.ForgeEntityTickEvent;


public final class BlacklightInfectionSystem {
    private static final double HUNT_RADIUS = 14.0D;
    public static final String FORCED_INFECTION_TAG = "BlacklightForcedInfection";
    // Entity publication and inventory drops invoke synchronous third-party
    // callbacks. Reserve the source for the complete conversion transaction.
    private static final java.util.Set<Mob> CONVERTING = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    private BlacklightInfectionSystem() {
    }

    public static boolean infect(LivingEntity target, Entity source) {
        if (!canInfect(target)) return false;
        boolean applied = target.addEffect(new MobEffectInstance(
                ModEffects.BLACKLIGHT_INFECTION.get(),
                MobEffectInstance.INFINITE_DURATION,
                0,
                false,
                false,
                false), source);
        if (!applied && !target.isRemoved()
                && com.codex.blacklight.config.CrossModCombatConfig.value(com.codex.blacklight.config.CrossModCombatConfig.FORCE_INFECT_EXTERNAL)) {
            target.forceAddEffect(new MobEffectInstance(
                    ModEffects.BLACKLIGHT_INFECTION.get(),
                    MobEffectInstance.INFINITE_DURATION,
                    0,
                    false,
                    false,
                    false), source);
            applied = target.hasEffect(ModEffects.BLACKLIGHT_INFECTION.get());
            if (!applied) {
                target.getPersistentData().putBoolean(FORCED_INFECTION_TAG, true);
                applied = true;
            }
        }
        // Vanilla dragons reject every status effect. Their saved onset marker drives the
        // same mutation timeline; immunity must not prevent the dedicated boss replacement.
        boolean dedicatedBoss=com.codex.blacklight.entity.InfectedBossProfile.forSpecies(
                net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).toString())!=null;
        if ((applied || dedicatedBoss) && ModAttachments.available(target)) {
            com.codex.blacklight.registry.ModAttachments.setData(target,ModAttachments.INFECTION_START, target.level().getGameTime());
            com.codex.blacklight.compat.ParasiteSupremacy.purgeBlockedEffects(target);
        }
        if ((applied || dedicatedBoss) && target instanceof Mob mob) {
            LevelEntityCensus.recordConversion(mob);
            com.codex.blacklight.power.CombatScale.synchronizeMob(mob);
        }
        return applied || dedicatedBoss;
    }

    @SubscribeEvent
    public static void dropWitherCore(net.minecraftforge.event.entity.living.LivingDropsEvent event) {
        LivingEntity victim = event.getEntity();
        boolean infectedWither = victim instanceof com.codex.blacklight.entity.BlacklightInfectedHost host
                && host.bossProfile() == com.codex.blacklight.entity.InfectedBossProfile.WITHER
                || victim instanceof net.minecraft.world.entity.boss.wither.WitherBoss && NativeInfection.active(victim);
        if (!infectedWither || !(victim.level() instanceof ServerLevel level)
                || !level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBLOOT)) return;
        var core = new net.minecraft.world.entity.item.ItemEntity(level, victim.getX(), victim.getY(), victim.getZ(),
                new net.minecraft.world.item.ItemStack(com.codex.blacklight.registry.ModItems.WITHER_CORE.get()));
        core.setDefaultPickUpDelay();
        event.getDrops().add(core);
    }

    /** Eligibility is checked before random exposure/cooldown; players awaken voluntarily. */
    public static boolean canInfect(LivingEntity target) {
        return target != null && ModAttachments.available(target) && !target.level().isClientSide && target.isAlive()
                && target instanceof Mob && !infectionImmune(target)
                && !(target instanceof com.codex.blacklight.entity.HiveTendril)
                && !com.codex.blacklight.disguise.MorphBodyManager.isMorphBody(target)
                && !com.codex.blacklight.disguise.MorphBodyManager.isAimAnchor(target)
                && !isInfected(target);
    }

    public static boolean infectionImmune(LivingEntity target){
        return target instanceof com.codex.blacklight.world.GreeneHost || target instanceof com.codex.blacklight.entity.MilitaryUav || target instanceof com.codex.blacklight.entity.EncounterMob encounter && encounter.kind().military || target instanceof com.codex.blacklight.entity.MilitarySoldier soldier
                &&soldier.faction()==com.codex.blacklight.military.MilitaryFaction.BLACKWATCH
                || com.codex.blacklight.config.InfectionEcologyConfig.immune(target);
    }
    /** Migrate still-native saved soldiers before any infection conversion/AI tick. */
    public static void preserveBlackwatch(LivingEntity target){
        if(target.level().isClientSide||!ModAttachments.available(target)||!infectionImmune(target))return;
        if(target.hasEffect(ModEffects.BLACKLIGHT_INFECTION.get()))target.removeEffect(ModEffects.BLACKLIGHT_INFECTION.get());
        target.getPersistentData().remove(FORCED_INFECTION_TAG);
        if(ModAttachments.peekData(target,ModAttachments.INFECTION_START,-1L)>=0){
            com.codex.blacklight.registry.ModAttachments.setData(target,ModAttachments.INFECTION_START,-1L);
        }
    }

    public static boolean infectNaturally(LivingEntity target, Entity source) {
        return tryNaturalInfection(target, source, false)==WorldOutbreakSystem.Admission.ACCEPTED;
    }

    private static WorldOutbreakSystem.Admission tryNaturalInfection(LivingEntity target, Entity source, boolean directContact) {
        if(!InfectionEcology.naturalEligible(target)||!(target.level() instanceof ServerLevel level)
                ||(!directContact && !InfectionEcology.hasSource(level,target.blockPosition())))return WorldOutbreakSystem.Admission.DENIED;
        return WorldOutbreakSystem.attemptInfection(level,(Mob)target,directContact,()->{var event=new NaturalInfectionEvent(target,source);net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(event);
            return !event.isCanceled()&&InfectionEcology.naturalEligible(target)&&infect(target,source);});
    }

    public static boolean awaken(Player player) {
        if (player.level().isClientSide || player.isSpectator() || !player.isAlive()) return false;
        BlacklightState state = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
        if (state.isInfected()) return false;
        state.infect();
        com.codex.blacklight.registry.ModAttachments.setData(player,ModAttachments.PLAYER_STATE, state);
        FieldNotes.record(player, Component.translatable("message.blacklight.infected"));
        FieldNotes.record(player, com.codex.blacklight.world.SurvivalGuide.consumeHint());
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            com.codex.blacklight.power.GrowthSystem.award(serverPlayer, "awakening");
        }
        return true;
    }

    public static boolean isInfected(LivingEntity entity) {
        if(infectionImmune(entity))return false;
        if(entity instanceof Mob mob&&entity.level().isClientSide&&NativeInfection.active(mob))return true;
        if (entity instanceof Player player) {
            return ModAttachments.peekData(player, ModAttachments.PLAYER_STATE).isInfected();
        }
        return entity instanceof com.codex.blacklight.entity.EncounterMob encounter && !encounter.kind().military || entity instanceof com.codex.blacklight.entity.BlacklightCommonInfected || entity instanceof com.codex.blacklight.entity.BlacklightHydra || entity instanceof com.codex.blacklight.entity.HiveTendril || entity instanceof com.codex.blacklight.entity.BlacklightInfectedHost || entity instanceof com.codex.blacklight.entity.BlacklightHunter || entity instanceof com.codex.blacklight.entity.BlacklightSupremeHunter || entity instanceof com.codex.blacklight.entity.BlacklightMutant || entity instanceof com.codex.blacklight.entity.BlacklightBioHorror || entity instanceof com.codex.blacklight.entity.BlacklightCocoon || entity instanceof com.codex.blacklight.entity.BlacklightHive || entity.hasEffect(ModEffects.BLACKLIGHT_INFECTION.get())
                || (ModAttachments.peekData(entity, ModAttachments.INFECTION_START, -1L)>=0
                    && (entity instanceof Mob && entity.getPersistentData().getBoolean(FORCED_INFECTION_TAG)
                        || com.codex.blacklight.entity.InfectedBossProfile.forSpecies(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString())!=null));
    }

    public static void notifyBurstOwner(Entity owner, int exposedCount) {
        if (owner instanceof Player player) {
            FieldNotes.record(player, Component.translatable(
                    "message.blacklight.vial_burst", exposedCount));
        }
    }

    @SubscribeEvent
    public static void onContactDamage(ForgeDamageEvent.Post event) {
        if (event.getNewDamage() > 0.0F) tryContact(event.getEntity(), event.getSource());
    }

    /** Damage-cap piercing can bypass Forge's damage notification. Both paths share the
     * victim's saved exposure window, including failed rolls and canceled events. */
    public static void tryContact(LivingEntity victim, DamageSource damage) {
        if (!(victim.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !GameplayBalanceConfig.CONTACT_ENABLED.get()
                || !(damage.getEntity() instanceof LivingEntity attacker) || attacker instanceof Player
                || attacker.level() != level || attacker == victim
                || damage.is(DamageTypeTags.IS_PROJECTILE) || damage.is(DamageTypeTags.IS_EXPLOSION)
                || damage.is(DamageTypes.THORNS)
                || (damage.getDirectEntity() != attacker && !ParasiteSupremacy.isBlacklightBoss(attacker))
                || !(damage.is(DamageTypes.MOB_ATTACK) || damage.is(DamageTypes.MOB_ATTACK_NO_AGGRO)
                     || com.codex.blacklight.combat.CrossModCombat.nativeAttack(damage))
                || !isInfected(attacker) || !canInfect(victim)) return;
        long now = level.getGameTime();
        var data = victim.getPersistentData();
        boolean parasite = ParasiteSupremacy.isParasiteEntity(victim);
        boolean externalEnemy = !parasite && victim instanceof net.minecraft.world.entity.monster.Enemy
                && com.codex.blacklight.combat.CrossModDamageRules.externalNamespace(ParasiteSupremacy.entityNamespace(victim));
        double chance = InfectionRules.contactChance(GameplayBalanceConfig.CONTACT_CHANCE.get(),
                GameplayBalanceConfig.EXTERNAL_HOSTILE_FLOOR.get(), GameplayBalanceConfig.PARASITE_CONTACT_CHANCE.get(),
                externalEnemy, parasite, OutbreakData.infectionChanceMultiplier(level));
        if (chance <= 0.0D) return;
        // The infected attacker is the source. As in 1.1.1 a guaranteed parasite takeover
        // changes an existing victim without waiting for a vacant ambient slot.
        if (parasite && chance >= 1.0D && !victim.hasCustomName()
                && !(victim instanceof net.minecraft.world.entity.OwnableEntity pet && pet.getOwnerUUID() != null)) {
            tryNaturalInfection(victim, attacker, true);
            return;
        }
        if (data.getLong(InfectionRules.NEXT_CONTACT_EXPOSURE) > now) return;
        // Reserve before posting any event. Only an otherwise successful roll denied by
        // population pressure gets a short retry. No timer spawns or infects a victim.
        int cooldown=GameplayBalanceConfig.CONTACT_COOLDOWN.get();
        data.putLong(InfectionRules.NEXT_CONTACT_EXPOSURE, now+cooldown);
        if (attacker.getRandom().nextFloat() >= (float) chance) return;
        if (tryNaturalInfection(victim, attacker, false)==WorldOutbreakSystem.Admission.CAPACITY
                && data.getLong(InfectionRules.NEXT_CONTACT_EXPOSURE)==now+cooldown) {
            int delay=InfectionRules.capacityRetry(cooldown,GameplayBalanceConfig.CONTACT_CAPACITY_RETRY.get());
            data.putLong(InfectionRules.NEXT_CONTACT_EXPOSURE, now+delay);
        }
    }

    @SubscribeEvent
    public static void filterFlightTarget(net.minecraftforge.event.entity.living.LivingChangeTargetEvent event) {
        if (event.getEntity() instanceof Mob actor && !InfectedAirTargets.permits(actor, event.getNewTarget())) {
            event.setNewTarget(null);
        }
    }

    @SubscribeEvent
    public static void protectFlightCrew(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (event.getEntity().isPassenger() && event.getSource().getEntity() instanceof Mob attacker
                && InfectedAirContact.intercepts(attacker, event.getEntity()) && isInfected(attacker)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onInfectedMobTick(com.codex.blacklight.combat.ForgeEntityTickEvent.Post event) {
        if(event.getEntity() instanceof Mob actor && !actor.level().isClientSide) InfectedAirTargets.tick(actor);
        if(event.getEntity() instanceof LivingEntity immune&&infectionImmune(immune)){preserveBlackwatch(immune);return;}
        if (com.codex.blacklight.disguise.MorphBodyManager.isMorphBody(event.getEntity())
                || com.codex.blacklight.disguise.MorphBodyManager.isAimAnchor(event.getEntity())) {
            return;
        }
        if (!(event.getEntity() instanceof Mob mob)
                || !(mob.level() instanceof ServerLevel serverLevel)
                || !ModAttachments.available(mob) || !mob.isAlive() || mob instanceof com.codex.blacklight.entity.EncounterMob || mob instanceof com.codex.blacklight.entity.BlacklightCommonInfected || mob instanceof com.codex.blacklight.entity.BlacklightHydra || mob instanceof com.codex.blacklight.entity.HiveTendril || mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost || mob instanceof com.codex.blacklight.entity.BlacklightHunter || mob instanceof com.codex.blacklight.entity.BlacklightSupremeHunter || mob instanceof com.codex.blacklight.entity.BlacklightMutant || mob instanceof com.codex.blacklight.entity.BlacklightHive) return;
        // These native infected own their metamorphosis. Converting them again discards
        // the active combat AI or replaces the cocoon before it can hatch.
        if (mob instanceof com.codex.blacklight.entity.BlacklightBioHorror
                || mob instanceof com.codex.blacklight.entity.BlacklightCocoon) return;
        // A cure during capability invalidation is reconciled on the first live tick.
        if(!isInfected(mob)){if(mob.getPersistentData().contains(NativeInfection.DATA,10))NativeInfection.clear(mob);return;}
        if(NativeInfection.preserve(mob)){NativeInfection.tick(mob,serverLevel);return;}
        if(mob.getPersistentData().contains(NativeInfection.DATA,10))TissuePursuitSystem.clear(mob);
        if(!com.codex.blacklight.config.GameplayBalanceConfig.value(com.codex.blacklight.config.GameplayBalanceConfig.CONVERSION_ENABLED))return;
        long onset=ModAttachments.peekData(mob, ModAttachments.INFECTION_START, -1L);
        // Migrate existing saved infections too, without removing infection or other effects.
        var infection=mob.getEffect(ModEffects.BLACKLIGHT_INFECTION.get());
        if(infection!=null&&infection.isVisible())mob.addEffect(new MobEffectInstance(
                infection.getEffect(),infection.getDuration(),infection.getAmplifier(),infection.isAmbient(),false,false));
        if(com.codex.blacklight.combat.ImpactControl.stunned(mob)
                || ModAttachments.peekData(mob, ModAttachments.CONSUME_VISUAL).active())return;
        if(onset>=0 && serverLevel.getGameTime()-onset<InfectionTimeline.DURATION) {
            mob.getNavigation().stop();
            return;
        }
        if (mob.getPersistentData().getLong("BlacklightConversionRetry") > serverLevel.getGameTime()) return;
        if(InfectionConversionWork.acquire(serverLevel))convertHost(mob, serverLevel);
    }

    private static void convertHost(Mob source, ServerLevel level) {
        if (!level.getServer().isSameThread() || source.level() != level || !source.isAlive()
                || source.isRemoved() || !CONVERTING.add(source)) return;
        try {
            publishReplacement(source, level);
        } finally {
            CONVERTING.remove(source);
        }
    }

    private static boolean liveReplacement(Mob source, com.codex.blacklight.entity.BlacklightInfectedHost infected, ServerLevel level) {
        return source.isAlive() && !source.isRemoved() && source.level() == level && isInfected(source)
                && infected.isAlive() && !infected.isRemoved() && infected.level() == level;
    }

    private static void publishReplacement(Mob source, ServerLevel level) {
        var infected = com.codex.blacklight.registry.ModEntities.INFECTED_HOST.get().create(level);
        if (infected == null) return;
        try {
            // This calls the original mod's attribute and save hooks. No world
            // publication, inventory transfer or source removal has happened yet.
            infected.inherit(source);
        } catch (RuntimeException failure) {
            // Vanilla wraps entity-save failures, including fatal JVM errors.
            Throwable cause=failure;
            for(int depth=0;cause!=null&&depth<32;depth++){
                if(cause instanceof VirtualMachineError fatal)throw fatal;
                if(cause instanceof ThreadDeath fatal)throw fatal;
                Throwable next=cause.getCause();if(next==cause)break;cause=next;
            }
            infected.discard();
            int delay=com.codex.blacklight.config.GameplayBalanceConfig.value(com.codex.blacklight.config.GameplayBalanceConfig.CONVERSION_RETRY_TICKS);
            source.getPersistentData().putLong("BlacklightConversionRetry",level.getGameTime()+delay);
            if(InfectionConversionWork.reportFailure(level,source.getType()))
                com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("Infection conversion preparation failed for {} [{}]; original creature and possessions retained, retry in {} ticks. Repeated failures of this type are rate limited.",
                        net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(source.getType()),source.getUUID(),delay,failure);
            return;
        }
        // inherit() also prepares equipment for standalone authored fixtures.
        // During a real replacement the source owns those stacks until commit;
        // a join callback must never be able to take a second copy from the host.
        for (var slot : net.minecraft.world.entity.EquipmentSlot.values())
            infected.setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
        infected.copyPosition(source);
        infected.yBodyRot=source.yBodyRot;infected.yHeadRot=source.yHeadRot;
        infected.setDeltaMovement(source.getDeltaMovement());
        infected.setNoAi(source.isNoAi()); infected.setInvulnerable(source.isInvulnerable());
        infected.setCustomName(source.getCustomName()); infected.setCustomNameVisible(source.isCustomNameVisible());
        source.getTags().forEach(infected::addTag);
        // The source and its inventory survive if another mod vetoes replacement.
        if (!level.addFreshEntity(infected)) return;
        if (!liveReplacement(source, infected, level)) {
            infected.discard();
            return;
        }
        // Conversion is not a kill: return stored possessions even with doMobLoot=false.
        // Never clear them before the replacement joins, and retain the source if an
        // item-spawn veto prevents returning a slot. Earlier accepted drops stay dropped.
        if (source.isLeashed()) source.dropLeash(true, true);
        if (!releaseStoredItems(source, level) || !liveReplacement(source, infected, level)) {
            infected.discard();
            source.getPersistentData().putLong("BlacklightConversionRetry", level.getGameTime() + 200);
            return;
        }
        for (var slot : net.minecraft.world.entity.EquipmentSlot.values()) {
            var item = source.getItemBySlot(slot).copyAndClear();
            if (!item.isEmpty()) {
                infected.setItemSlot(slot, item);
                infected.setGuaranteedDrop(slot);
            }
        }
        if (source.getVehicle() != null) infected.startRiding(source.getVehicle(), true);
        for (var passenger : java.util.List.copyOf(source.getPassengers())) passenger.startRiding(infected, true);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.SCULK_SOUL,
                infected.getX(),infected.getY()+infected.getBbHeight()*.5,infected.getZ(),
                12,infected.getBbWidth()*.35,infected.getBbHeight()*.25,infected.getBbWidth()*.35,.025);
        level.playSound(null,infected.blockPosition(),net.minecraft.sounds.SoundEvents.SCULK_CATALYST_BLOOM,
                net.minecraft.sounds.SoundSource.HOSTILE,.8F,.65F);
        source.discard();
    }

    /** Public vanilla inventory APIs; no detached visual NBT is used as item storage. */
    private static boolean releaseStoredItems(Mob source, ServerLevel level) {
        if (source instanceof net.minecraft.world.entity.animal.horse.AbstractHorse horse) {
            if (!releaseStoredSlot(source, level, horse.getSlot(400))) return false;
            if (!releaseStoredSlot(source, level, horse.getSlot(401))) return false;
            for (int index = 500; ; index++) {
                var slot=horse.getSlot(index);
                if(slot==net.minecraft.world.entity.SlotAccess.NULL)break;
                if (!releaseStoredSlot(source, level, slot)) return false;
            }
            // Remove the chest last: clearing slot 499 rebuilds/shrinks the inventory.
            if (horse instanceof net.minecraft.world.entity.animal.horse.AbstractChestedHorse chested
                    && chested.hasChest() && !releaseStoredSlot(source, level, horse.getSlot(499))) return false;
        } else {
            net.minecraft.world.Container inventory = source instanceof net.minecraft.world.entity.npc.InventoryCarrier carrier
                    ? carrier.getInventory() : source instanceof net.minecraft.world.Container container ? container : null;
            if (inventory != null) {
                for (int index = 0; index < inventory.getContainerSize(); index++) {
                    if (!releaseStoredSlot(source, level, net.minecraft.world.entity.SlotAccess.forContainer(inventory, index))) return false;
                }
            }
        }
        // These two vanilla species store only a saddle flag, not an inventory stack.
        // Transfer the flag before item publication, just like a real inventory slot.
        // A join listener may invalidate conversion after accepting the returned item.
        if ((source instanceof net.minecraft.world.entity.animal.Pig
                || source instanceof net.minecraft.world.entity.monster.Strider)
                && source instanceof net.minecraft.world.entity.Saddleable saddled && saddled.isSaddled()) {
            var drop = new net.minecraft.world.entity.item.ItemEntity(level, source.getX(), source.getY(), source.getZ(),
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SADDLE));
            drop.setDefaultPickUpDelay();
            var steering=((SaddleSteeringAccess)source).blacklight$steering();
            steering.setSaddle(false);
            if (!level.addFreshEntity(drop)) {steering.setSaddle(true);return false;}
        }
        return true;
    }

    private static boolean releaseStoredSlot(Mob source, ServerLevel level, net.minecraft.world.entity.SlotAccess slot) {
        var stack = slot.get();
        if (stack.isEmpty()) return true;
        var stored = stack.copy();
        // Clear first so synchronous entity-join callbacks never see both copies.
        if (!slot.set(net.minecraft.world.item.ItemStack.EMPTY)) return false;
        var drop = new net.minecraft.world.entity.item.ItemEntity(level, source.getX(), source.getY(), source.getZ(), stored.copy());
        drop.setDefaultPickUpDelay();
        if (level.addFreshEntity(drop)) return true;
        slot.set(stored);
        return false;
    }

    private static boolean isValidTarget(Mob attacker, LivingEntity candidate) {
        if (candidate == null || candidate == attacker || !candidate.isAlive() || isInfected(candidate)) return false;
        return !(candidate instanceof Player player)
                || (!player.isCreative() && !player.isSpectator()
                    && (attacker.level().getServer() == null
                        || !attacker.level().getServer().isPvpAllowed()));
    }
}
