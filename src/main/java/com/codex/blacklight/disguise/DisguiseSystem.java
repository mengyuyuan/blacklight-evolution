package com.codex.blacklight.disguise;

import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.power.UtilityPowerSystem;
import com.codex.blacklight.combat.*;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.monster.*;
import net.minecraft.world.entity.monster.piglin.PiglinBrute;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import com.codex.blacklight.combat.ForgeDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import java.util.List;

/** Appearance, witnessed hostility, and Minecraft faction camouflage are separate decisions. */
public final class DisguiseSystem {
    private static final java.util.Map<java.util.UUID, DisguiseIdentity> PENDING_SELECT =
            new java.util.concurrent.ConcurrentHashMap<>();

    private DisguiseSystem(){}
    public static boolean active(Player p){
        if(p==null||!p.isAlive())return false;
        var s=ModAttachments.peekData(p,ModAttachments.PLAYER_STATE,null);
        return s!=null&&s.isInfected()&&s.isPrototypeMode()&&s.isDisguised()
                &&ModAttachments.peekData(p,ModAttachments.DISGUISE_IDENTITY,DisguiseIdentity.EMPTY).valid();
    }
    private static boolean enabled(Player p){
        if(p==null||!p.isAlive())return false;
        var s=ModAttachments.peekData(p,ModAttachments.PLAYER_STATE,null);
        return s!=null&&s.isInfected()&&s.isPrototypeMode();
    }
    public static boolean morphing(Player p) {
        return enabled(p) && ModAttachments.peekData(p,ModAttachments.DISGUISE_MORPH,DisguiseMorph.EMPTY).active(p.level().getGameTime());
    }

    static boolean canSync(ServerPlayer p) {
        return p != null && !(p instanceof net.minecraftforge.common.util.FakePlayer) && p.connection != null;
    }

    /** Cancel pending contact before another mode request can reuse it. Keep the collected identity. */
    public static void endForModeExit(ServerPlayer p) {
        if (p == null) return;
        PENDING_SELECT.remove(p.getUUID());
        boolean hadState = false;
        if (ModAttachments.peekData(p,ModAttachments.DISGUISE_MORPH,DisguiseMorph.EMPTY).started() >= 0 && canSync(p)) {
            ModAttachments.setData(p,ModAttachments.DISGUISE_MORPH, DisguiseMorph.EMPTY);
            hadState = true;
        }
        var state = ModAttachments.peekData(p,ModAttachments.PLAYER_STATE,null);
        var persistent = p.getPersistentData();
        if (state != null && (state.isDisguised() || persistent.contains(DisguiseAwareness.KEY)
                && persistent.getCompound(DisguiseAwareness.KEY).getBoolean("LastForm"))) {
            state.setDisguised(false);
            DisguiseAwareness.advanceEpoch(p);
            if (canSync(p)) syncAlert(p);
            hadState = true;
        }
        if (hadState || MorphSkillExecutor.hasAnyCooldown(p)) {
            MorphSkillExecutor.clearCooldowns(p);
        }
        MorphBodyManager.removeBody(p, true);
    }
    static boolean shouldReplaceActiveIdentity(boolean activeMorph, boolean morphing, boolean preserveActiveMorph) {
        return !(preserveActiveMorph && (activeMorph || morphing));
    }

    public static void captured(ServerPlayer p,DisguiseIdentity identity){
        captured(p, identity, false);
    }

    public static void activateCapturedPlayerDisguise(ServerPlayer p, DisguiseIdentity identity, boolean autoEquip) {
        if (!canSync(p) || identity == null || !identity.valid() || !identity.isPlayerDisguise()) return;
        identity = remember(p, identity.compact());
        if (!autoEquip || !enabled(p) || p.isSpectator()) {
            captured(p, identity, true);
            return;
        }
        PENDING_SELECT.remove(p.getUUID());
        DisguiseAwareness.rememberIdentity(p, ModAttachments.getData(p, ModAttachments.DISGUISE_IDENTITY).type());
        MorphBodyManager.removeBody(p, true);
        ModAttachments.setData(p, ModAttachments.DISGUISE_IDENTITY, identity);
        ModAttachments.syncData(p, ModAttachments.DISGUISE_IDENTITY);
        MorphSkillExecutor.clearSlots(p);
        DisguiseAwareness.newIdentity(p);
        var state = ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        state.captureIdentity(identity.type());
        state.setDisguised(false);
        ModAttachments.setData(p, ModAttachments.PLAYER_STATE, state);
        ModAttachments.syncData(p, ModAttachments.PLAYER_STATE);
        syncAlert(p);
        request(p);
    }

    public static void captured(ServerPlayer p,DisguiseIdentity identity, boolean preserveActiveMorph){
        if(!canSync(p)||identity==null||!identity.valid())return;
        identity=remember(p,identity.compact());
        if(!shouldReplaceActiveIdentity(active(p),morphing(p),preserveActiveMorph)){
            var current=ModAttachments.getData(p,ModAttachments.DISGUISE_IDENTITY);
            if(current.valid()&&current.matchesAppearance(identity)&&!current.equals(identity)){
                boolean skillsChanged = !current.profile().skills().equals(identity.profile().skills());
                ModAttachments.setData(p,ModAttachments.DISGUISE_IDENTITY,identity);
                ModAttachments.syncData(p,ModAttachments.DISGUISE_IDENTITY);
                if (skillsChanged) {
                    MorphSkillExecutor.clearSlots(p);
                    MorphSkillExecutor.restoreSlots(p,identity);
                }
            }
            int skillCount=identity.profile().skills().size();
            if(skillCount>0){
                FieldNotes.record(p,Component.translatable("message.blacklight.morph_captured_skills",
                        identity.displayName(),skillCount));
            }else{
                FieldNotes.record(p,Component.translatable("message.blacklight.identity_captured",
                        identity.displayName()));
            }
            return;
        }
        if (active(p) && !MorphBodyManager.hasSpaceForMorph(p, identity)) {
            int skillCount = identity.profile().skills().size();
            FieldNotes.record(p, skillCount > 0
                    ? Component.translatable("message.blacklight.morph_captured_skills", identity.displayName(), skillCount)
                    : Component.translatable("message.blacklight.identity_captured", identity.displayName()));
            message(p, "morph_no_space");
            return;
        }
        PENDING_SELECT.remove(p.getUUID());
        DisguiseAwareness.rememberIdentity(p,ModAttachments.getData(p,ModAttachments.DISGUISE_IDENTITY).type());
        boolean seen=active(p)&&!witnesses(p).isEmpty();
        ModAttachments.setData(p,ModAttachments.DISGUISE_IDENTITY,identity);
        ModAttachments.syncData(p,ModAttachments.DISGUISE_IDENTITY);
        MorphSkillExecutor.clearSlots(p);
        DisguiseAwareness.newIdentity(p);
        var state=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);state.captureIdentity(identity.type());
        if(seen)DisguiseAwareness.expose(p,true);
        ModAttachments.setData(p,ModAttachments.PLAYER_STATE,state);syncAlert(p);
        int skillCount = identity.profile().skills().size();
        if (skillCount > 0) {
            FieldNotes.record(p, Component.translatable("message.blacklight.morph_captured_skills",
                    identity.displayName(), skillCount));
        } else {
            FieldNotes.record(p, Component.translatable("message.blacklight.identity_captured",
                    identity.displayName()));
        }
    }
    private static DisguiseIdentity remember(ServerPlayer p,DisguiseIdentity identity) {
        if (!canSync(p)) return identity;
        var old=ModAttachments.getData(p,ModAttachments.DISGUISE_LIBRARY);var next=old.upsertCapture(identity);
        if(next!=old){
            ModAttachments.setData(p,ModAttachments.DISGUISE_LIBRARY,next);
            ModAttachments.syncData(p,ModAttachments.DISGUISE_LIBRARY);
        }
        return next.identities().stream()
                .filter(entry -> entry.matchesAppearance(identity))
                .findFirst()
                .orElse(identity);
    }
    public static void killedCapture(ServerPlayer p, DisguiseIdentity identity) {
        if (!canSync(p) || identity == null || !identity.valid()) return;
        remember(p, identity.compact());
    }
    public static void rebindSkill(ServerPlayer p, int revision, int identityIndex, int skillIndex, int newKeyCode) {
        if (!canSync(p) || !enabled(p) || p.isSpectator()) return;
        var old = ModAttachments.getData(p, ModAttachments.DISGUISE_LIBRARY);
        var next = old.rebindSkill(revision, identityIndex, skillIndex, newKeyCode);
        if (next == old) return;
        ModAttachments.setData(p, ModAttachments.DISGUISE_LIBRARY, next);
        ModAttachments.syncData(p, ModAttachments.DISGUISE_LIBRARY);
        syncActiveIdentityFromLibrary(p, next, identityIndex);
    }
    public static void libraryAction(ServerPlayer p, int revision, int identityIndex, int action) {
        if (!enabled(p) || p.isSpectator() || !canSync(p)) return;
        var old = ModAttachments.getData(p, ModAttachments.DISGUISE_LIBRARY);
        boolean deleteCurrent = false;
        if (action == 2 && identityIndex >= 0 && identityIndex < old.identities().size()) {
            var removed = old.identities().get(identityIndex);
            var current = ModAttachments.peekData(p, ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
            deleteCurrent = current.valid() && (current.equals(removed) || current.matchesAppearance(removed));
        }
        DisguiseLibrary next = switch (action) {
            case 0 -> old.randomizeKeys(revision, identityIndex, System.nanoTime() ^ p.getUUID().getLeastSignificantBits());
            case 1 -> old.toggleFavorite(revision, identityIndex);
            case 2 -> old.removeEntry(revision, identityIndex);
            case MorphLoadout.CYCLE -> busy(p) || MorphBodyManager.impactCommitted(p)
                    ? old : old.cycleOrgan(revision,identityIndex);
            default -> old;
        };
        if (next == old) return;
        ModAttachments.setData(p, ModAttachments.DISGUISE_LIBRARY, next);
        ModAttachments.syncData(p, ModAttachments.DISGUISE_LIBRARY);
        if (action == 0 || action == 1 || action == MorphLoadout.CYCLE) {
            syncActiveIdentityFromLibrary(p, next, identityIndex);
            if(action==MorphLoadout.CYCLE && active(p)) {
                var current=ModAttachments.peekData(p,ModAttachments.DISGUISE_IDENTITY,DisguiseIdentity.EMPTY);
                if(current.valid() && current.matchesAppearance(next.identities().get(identityIndex))){
                    MorphSkillExecutor.clearSlots(p);
                    MorphSkillExecutor.restoreSlots(p,current);
                }
            }
        } else if (deleteCurrent) {
            PENDING_SELECT.remove(p.getUUID());
            ModAttachments.setData(p, ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
            ModAttachments.syncData(p, ModAttachments.DISGUISE_IDENTITY);
            var state = ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
            state.captureIdentity("");
            if (state.isDisguised()) {
                state.setDisguised(false);
                DisguiseAwareness.advanceEpoch(p);
                MorphBodyManager.removeBody(p, true);
            }
            if (ModAttachments.getData(p, ModAttachments.DISGUISE_MORPH).started() >= 0) {
                ModAttachments.setData(p, ModAttachments.DISGUISE_MORPH, DisguiseMorph.EMPTY);
            }
            MorphSkillExecutor.clearSlots(p);
            ModAttachments.setData(p, ModAttachments.PLAYER_STATE, state);
            syncAlert(p);
        }
    }
    private static void syncActiveIdentityFromLibrary(ServerPlayer p, DisguiseLibrary lib, int index) {
        if (!canSync(p) || index < 0 || index >= lib.identities().size()) return;
        var updated = lib.identities().get(index);
        var current = ModAttachments.getData(p, ModAttachments.DISGUISE_IDENTITY);
        if (current.valid() && current.matchesAppearance(updated)) {
            ModAttachments.setData(p, ModAttachments.DISGUISE_IDENTITY, updated);
            ModAttachments.syncData(p, ModAttachments.DISGUISE_IDENTITY);
        }
    }
    /** Stale UI indices and arbitrary client-provided appearances cannot select a form. */
    public static void select(ServerPlayer p,int revision,int index) {
        if(!canSync(p)||!enabled(p)||p.isSpectator()||busy(p))return;
        var identity=ModAttachments.getData(p,ModAttachments.DISGUISE_LIBRARY).select(revision,index);
        if(identity==null||!identity.valid()){message(p,"disguise_selection_stale");return;}
        var old=ModAttachments.getData(p,ModAttachments.DISGUISE_IDENTITY);
        if(old.equals(identity)&&active(p))return;
        if(!MorphBodyManager.hasSpaceForMorph(p, identity)) {
            message(p, "morph_no_space");
            return;
        }
        if (active(p)) {
            PENDING_SELECT.put(p.getUUID(), identity);
            var knowledge = DisguiseAwareness.data(p);
            knowledge.putBoolean("MorphSeen", !witnesses(p).isEmpty());
            knowledge.putBoolean("MorphReported", false);
            ModAttachments.setData(p, ModAttachments.CONSUME_RECOVERY, ConsumeVisual.EMPTY);
            ModAttachments.setData(p, ModAttachments.DISGUISE_MORPH, new DisguiseMorph(p.level().getGameTime(), true));
            p.level().playSound(null, p.blockPosition(), SoundEvents.SCULK_CATALYST_BLOOM, SoundSource.PLAYERS, .75F, .68F);
            p.level().playSound(null, p.blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, .70F, .55F);
            return;
        }
        PENDING_SELECT.remove(p.getUUID());
        DisguiseAwareness.rememberIdentity(p,old.type());
        ModAttachments.setData(p,ModAttachments.DISGUISE_IDENTITY,identity);
        ModAttachments.syncData(p,ModAttachments.DISGUISE_IDENTITY);
        MorphSkillExecutor.clearSlots(p);
        var s=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);s.captureIdentity(identity.type());s.setDisguised(false);
        ModAttachments.setData(p,ModAttachments.PLAYER_STATE,s);
        DisguiseAwareness.restoreIdentity(p,identity.type());
        request(p);
    }
    static boolean busy(ServerPlayer p) {
        return morphing(p)||ModAttachments.peekData(p,ModAttachments.CONSUMING,false)||WeaponCombatSystem.busy(p)
                ||ModAttachments.getData(p,ModAttachments.CLAW_COMBAT).action()!=ClawCombatState.Action.IDLE
                ||ModAttachments.getData(p,ModAttachments.MOVEMENT_STATE).wallTraversal().attached()||p.isPassenger()
                ||com.codex.blacklight.power.BiomassSystem.active(p)||com.codex.blacklight.city.HydraTransport.active(p);
    }
    public static void request(ServerPlayer p){
        if(!canSync(p)||!enabled(p)||p.isSpectator())return;
        PENDING_SELECT.remove(p.getUUID());
        var s=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);var identity=ModAttachments.getData(p,ModAttachments.DISGUISE_IDENTITY);
        if(!identity.valid()){message(p,"disguise_missing");return;}
        if(busy(p)){
            message(p,"disguise_busy");return;
        }
        DisguiseAwareness.data(p);
        boolean entering=!s.isDisguised();
        if (entering && !MorphBodyManager.hasSpaceForMorph(p, identity)) {
            message(p, "morph_no_space");
            return;
        }
        if(entering){
            com.codex.blacklight.movement.PrototypeMovementSystem.suspendForTransport(p);
            s.activate(PowerForm.NONE);
            com.codex.blacklight.movement.WingFlightSystem.stop(p);
            ModAttachments.setData(p,ModAttachments.WING_FLIGHT,com.codex.blacklight.movement.WingFlightState.EMPTY);
            int mask=ModAttachments.getData(p,ModAttachments.UTILITY_POWERS)&~(UtilityPowerSystem.DEFENSE|PowerForm.SOVEREIGN_WINGS.bit());
            ModAttachments.setData(p,ModAttachments.UTILITY_POWERS,mask);
            ModAttachments.setData(p,ModAttachments.POWER_MORPH,com.codex.blacklight.power.PowerMorph.NONE);
        }
        var knowledge=DisguiseAwareness.data(p);
        knowledge.putBoolean("MorphSeen",!witnesses(p).isEmpty());knowledge.putBoolean("MorphReported",false);
        ModAttachments.setData(p,ModAttachments.CONSUME_RECOVERY,ConsumeVisual.EMPTY);
        ModAttachments.setData(p,ModAttachments.PLAYER_STATE,s);
        ModAttachments.setData(p,ModAttachments.DISGUISE_MORPH,new DisguiseMorph(p.level().getGameTime(),entering));
        p.level().playSound(null,p.blockPosition(),SoundEvents.SCULK_CATALYST_BLOOM,SoundSource.PLAYERS,.75F,entering?.68F:.95F);
        p.level().playSound(null,p.blockPosition(),SoundEvents.SLIME_SQUISH,SoundSource.PLAYERS,.70F,.55F);
    }
    /** Visible weapons/defence need Alex's body; returning to it is not itself a global alarm. */
    public static void visiblePower(ServerPlayer p){
        if(!canSync(p)||!enabled(p))return;
        PENDING_SELECT.remove(p.getUUID());
        var s=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);boolean changed=s.isDisguised()||morphing(p);
        boolean seen=!witnesses(p).isEmpty();
        if(seen){DisguiseAwareness.expose(p,s.isDisguised());DisguiseAwareness.expose(p,false);}
        if(changed){
            s.setDisguised(false);DisguiseAwareness.advanceEpoch(p);
            ModAttachments.setData(p,ModAttachments.DISGUISE_MORPH,DisguiseMorph.EMPTY);
            MorphSkillExecutor.clearSlots(p);
            MorphBodyManager.removeBody(p, true);
            message(p,seen?"disguise_exposed":"disguise_power_body");
        }
        ModAttachments.setData(p,ModAttachments.PLAYER_STATE,s);syncAlert(p);
    }
    /** Consumption completes without a damage event for ordinary receivers. */
    public static void consumed(ServerPlayer p,LivingEntity victim){hostileAct(p,victim,false);}
    /** Actual crew extraction uses the same victim/witness recognition as a hostile contact. */
    public static void vehicleHostileAct(ServerPlayer p,LivingEntity victim){hostileAct(p,victim);}
    public static void speciesAttack(ServerPlayer p){
        if(active(p)&&!witnesses(p).isEmpty()){DisguiseAwareness.expose(p,true);syncAlert(p);}
    }
    private static void hostileAct(ServerPlayer p,LivingEntity victim){
        hostileAct(p,victim,true);
    }
    private static void hostileAct(ServerPlayer p,LivingEntity victim,boolean retaliate){
        if(!enabled(p))return;
        var observers=witnesses(p).stream().filter(mob->mob!=victim).toList();
        // A victim recognizes its attacker even when facing away at contact.
        boolean victimKnows=retaliate&&victim.isAlive()&&!victim.isRemoved()
                &&victim instanceof Mob mob&&!mob.isNoAi()&&recognizer(mob)&&victim.distanceToSqr(p)<=24*24&&mob.hasLineOfSight(p);
        if(!victimKnows&&observers.isEmpty())return;
        com.codex.blacklight.city.BlackwatchResponse.observe(p,victim,victimKnows,observers,!retaliate);
        boolean disguised=ModAttachments.getData(p,ModAttachments.PLAYER_STATE).isDisguised();
        boolean newlyExposed=DisguiseAwareness.exposure(p,disguised)==0;
        DisguiseAwareness.expose(p,disguised);
        if(morphing(p))DisguiseAwareness.data(p).putBoolean("MorphSeen",true);
        syncAlert(p);
        if(victimKnows&&!p.isCreative()&&!p.isSpectator()&&victim instanceof Mob mob){
            mob.setLastHurtByMob(p);mob.setTarget(p);
            if(mob instanceof net.minecraft.world.entity.NeutralMob neutral){
                neutral.setPersistentAngerTarget(p.getUUID());neutral.startPersistentAngerTimer();
            }
            var brain=mob.getBrain();
            if(brain.checkMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.ATTACK_TARGET,
                    net.minecraft.world.entity.ai.memory.MemoryStatus.REGISTERED))
                brain.setMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.ATTACK_TARGET,p);
        }
        if(newlyExposed&&disguised)message(p,"disguise_exposed");
    }
    private static boolean recognizer(Mob mob){
        // A server morph body stands at its owner's eyes. It can render a guard
        // or monster but is never an independent witness, pursuer or victim.
        if (MorphBodyManager.isAnyMorphProxy(mob)) return false;
        return mob instanceof com.codex.blacklight.entity.MilitarySoldier || mob instanceof Monster&&BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getNamespace().equals("minecraft");
    }
    private static boolean sees(Mob mob,ServerPlayer p){
        if(!mob.isAlive()||mob.isNoAi()||!recognizer(mob))return false;
        Vec3 direction=p.getEyePosition().subtract(mob.getEyePosition());
        return (tracking(mob,p)||direction.lengthSqr()<4||mob.getViewVector(1).dot(direction.normalize())>=.25)&&mob.hasLineOfSight(p);
    }
    private static List<Mob> witnesses(ServerPlayer p){
        return p.serverLevel().getEntitiesOfClass(Mob.class,p.getBoundingBox().inflate(24),m->m.distanceToSqr(p)<=24*24&&sees(m,p));
    }
    private static boolean pursued(ServerPlayer p){
        return !p.serverLevel().getEntitiesOfClass(Mob.class,p.getBoundingBox().inflate(24),
                m->m.isAlive()&&!m.isNoAi()&&recognizer(m)&&tracking(m,p)&&m.distanceToSqr(p)<=24*24&&m.hasLineOfSight(p)).isEmpty();
    }
    private static boolean tracking(Mob mob,Player p){
        return mob.getTarget()==p||memory(mob,net.minecraft.world.entity.ai.memory.MemoryModuleType.ATTACK_TARGET).orElse(null)==p;
    }
    private static <T> java.util.Optional<T> memory(Mob mob,net.minecraft.world.entity.ai.memory.MemoryModuleType<T> type){
        return mob.getBrain().checkMemory(type,net.minecraft.world.entity.ai.memory.MemoryStatus.REGISTERED)
                ?mob.getBrain().getMemory(type):java.util.Optional.empty();
    }
    private static boolean factionMatches(Mob mob,Player p){
        if(mob instanceof com.codex.blacklight.entity.MilitarySoldier){
            var identity=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.DISGUISE_IDENTITY);
            return identity.family().equals("blackwatch")||identity.family().equals("military")||identity.family().equals("civilian")||identity.family().equals("human")||identity.family().equals("animal");
        }
        if(!BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getNamespace().equals("minecraft"))return false;
        var id=ModAttachments.getData(p,ModAttachments.DISGUISE_IDENTITY);
        return switch(id.family()){
            case "undead"->mob instanceof Zombie||mob instanceof AbstractSkeleton;
            case "illager"->mob instanceof AbstractIllager;
            case "animal"->mob instanceof Monster&&!(mob instanceof Guardian)&&!(mob instanceof Endermite)
                    &&!(mob instanceof Silverfish)&&!(mob instanceof PiglinBrute);
            default->mob.getType()==id.entityType();
        };
    }
    /** Called only after a server-side continuous unobstructed viral scan. */
    public static void detectedByScanner(ServerPlayer player){
        if(player.isCreative()||player.isSpectator()||!com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(player))return;
        DisguiseAwareness.expose(player,active(player));syncAlert(player);
    }
    public static boolean exposedIdentity(Player player) {
        return active(player) && DisguiseAwareness.exposure(player,true)>0;
    }
    public static boolean militaryClearance(Player p) {
        if (!active(p) || DisguiseAwareness.exposure(p,true)>0) return false;
        String family=ModAttachments.getData(p, ModAttachments.DISGUISE_IDENTITY).family();
        return family.equals("blackwatch") || family.equals("military");
    }
    public static boolean fooled(Mob mob,Player p){
        return active(p)&&DisguiseAwareness.exposure(p,true)==0&&factionMatches(mob,p);
    }
    private static void dropFooledTargets(ServerPlayer p){
        if(!active(p)||DisguiseAwareness.exposure(p,true)!=0)return;
        for(var mob:p.serverLevel().getEntitiesOfClass(Mob.class,p.getBoundingBox().inflate(24),v->factionMatches(v,p))){
            boolean pursuing=tracking(mob,p);
            if(mob.getTarget()==p)mob.setTarget(null);
            if(mob.getLastHurtByMob()==p)mob.setLastHurtByMob(null);
            if(mob instanceof net.minecraft.world.entity.NeutralMob neutral&&p.getUUID().equals(neutral.getPersistentAngerTarget())){
                neutral.setPersistentAngerTarget(null);neutral.setRemainingPersistentAngerTime(0);
            }
            var brain=mob.getBrain();var target=net.minecraft.world.entity.ai.memory.MemoryModuleType.ATTACK_TARGET;
            if(memory(mob,target).orElse(null)==p)brain.eraseMemory(target);
            var angry=net.minecraft.world.entity.ai.memory.MemoryModuleType.ANGRY_AT;
            if(memory(mob,angry).filter(p.getUUID()::equals).isPresent())brain.eraseMemory(angry);
            var hurt=net.minecraft.world.entity.ai.memory.MemoryModuleType.HURT_BY_ENTITY;
            if(memory(mob,hurt).orElse(null)==p)brain.eraseMemory(hurt);
            if(pursuing)mob.getNavigation().stop();
        }
    }
    private static void syncAlert(ServerPlayer p){
        if(!canSync(p))return;
        var s=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
        s.raiseAlert(DisguiseAwareness.exposure(p,s.isDisguised())-s.getAlert());
        ModAttachments.setData(p,ModAttachments.PLAYER_STATE,s);
    }
    @SubscribeEvent public static void target(LivingChangeTargetEvent e){
        if(e.getEntity() instanceof Mob mob&&e.getNewTarget() instanceof Player p&&fooled(mob,p))
            e.setNewTarget(null);
    }
    @SubscribeEvent public static void damage(ForgeDamageEvent.Post e){
        if(e.getNewDamage()<=0||!(e.getSource().getEntity() instanceof ServerPlayer p)||e.getEntity()==p)return;
        var direct=e.getSource().getDirectEntity();
        if(direct instanceof Projectile shot){if(!DisguiseAwareness.sameShotIdentity(shot,p))return;}
        else if(direct!=p||!e.getSource().is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK))return;
        hostileAct(p,e.getEntity());
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void projectile(EntityJoinLevelEvent e){
        if(e.getLevel() instanceof net.minecraft.server.level.ServerLevel sl&&sl.getServer().isSameThread()&&!e.isCanceled()&&!e.loadedFromDisk()
                &&e.getEntity() instanceof Projectile shot&&shot.getOwner() instanceof ServerPlayer p)
            DisguiseAwareness.shot(shot,p);
    }
    @SubscribeEvent public static void tick(PlayerTickEvent e){
        if(e.phase!=net.minecraftforge.event.TickEvent.Phase.END||!ModAttachments.available(e.player))return;
        if(!(e.player instanceof ServerPlayer p)||!canSync(p))return;
        var s=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);var m=ModAttachments.getData(p,ModAttachments.DISGUISE_MORPH);
        long now=p.level().getGameTime();
        if(!enabled(p)){
            endForModeExit(p);
            if(!s.isInfected()){
                p.getPersistentData().remove(DisguiseAwareness.KEY);
                if(ModAttachments.peekData(p,ModAttachments.DISGUISE_IDENTITY,DisguiseIdentity.EMPTY).valid()){
                    ModAttachments.setData(p,ModAttachments.DISGUISE_IDENTITY,DisguiseIdentity.EMPTY);
                }
                if(!ModAttachments.peekData(p,ModAttachments.DISGUISE_LIBRARY,DisguiseLibrary.EMPTY).identities().isEmpty()){
                    ModAttachments.setData(p,ModAttachments.DISGUISE_LIBRARY,DisguiseLibrary.EMPTY);
                }
            }
            return;
        }
        if(p.getPersistentData().contains(DisguiseAwareness.KEY)
                &&DisguiseAwareness.data(p).getBoolean("LastForm")!=s.isDisguised())DisguiseAwareness.advanceEpoch(p);
        if(active(p)&&(s.getActivePower()!=PowerForm.NONE||(ModAttachments.getData(p,ModAttachments.UTILITY_POWERS)&UtilityPowerSystem.DEFENSE)!=0)){
            visiblePower(p);return;
        }
        if(m.started()>=0){
            if(s.getActivePower()!=PowerForm.NONE||(ModAttachments.getData(p,ModAttachments.UTILITY_POWERS)&UtilityPowerSystem.DEFENSE)!=0){visiblePower(p);return;}
            var awareness=DisguiseAwareness.data(p);
            if(!awareness.getBoolean("MorphSeen")&&(p.tickCount%3==0||now-m.started()>=DisguiseMorph.CONTACT-1)&&!witnesses(p).isEmpty())awareness.putBoolean("MorphSeen",true);
            boolean seen=awareness.getBoolean("MorphSeen");
            var pendingSwitch = PENDING_SELECT.get(p.getUUID());
            if(now-m.started()>=DisguiseMorph.CONTACT&&(s.isDisguised()!=m.entering()||pendingSwitch!=null)){
                if (pendingSwitch != null) {
                    PENDING_SELECT.remove(p.getUUID(), pendingSwitch);
                    if (!pendingSwitch.valid() || !MorphBodyManager.hasSpaceForMorph(p, pendingSwitch)) {
                        ModAttachments.setData(p, ModAttachments.DISGUISE_MORPH, DisguiseMorph.EMPTY);
                        message(p, pendingSwitch.valid() ? "morph_no_space" : "disguise_missing");
                        return;
                    }
                    var prevIdentity = ModAttachments.peekData(p, ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
                    DisguiseAwareness.rememberIdentity(p, prevIdentity.type());
                    ModAttachments.setData(p, ModAttachments.DISGUISE_IDENTITY, pendingSwitch);
                    ModAttachments.syncData(p, ModAttachments.DISGUISE_IDENTITY);
                    DisguiseAwareness.restoreIdentity(p, pendingSwitch.type());
                    s.captureIdentity(pendingSwitch.type());
                    MorphBodyManager.removeBody(p, false);
                } else {
                    var commitIdentity = ModAttachments.peekData(p, ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
                    if (m.entering() && (!commitIdentity.valid() || !MorphBodyManager.hasSpaceForMorph(p, commitIdentity))) {
                        ModAttachments.setData(p, ModAttachments.DISGUISE_MORPH, DisguiseMorph.EMPTY);
                        MorphBodyManager.removeBody(p, true);
                        message(p, commitIdentity.valid() ? "morph_no_space" : "disguise_missing");
                        return;
                    }
                }
                s.setDisguised(m.entering());DisguiseAwareness.advanceEpoch(p);
                MorphSkillExecutor.clearSlots(p);
                if (!m.entering()) MorphBodyManager.removeBody(p, true);
                if(seen){DisguiseAwareness.expose(p,false);DisguiseAwareness.expose(p,true);}
                ModAttachments.setData(p,ModAttachments.PLAYER_STATE,s);syncAlert(p);
                if(!seen&&DisguiseAwareness.exposure(p,m.entering())==0)dropFooledTargets(p);
                p.level().playSound(null,p.blockPosition(),SoundEvents.WARDEN_HEARTBEAT,SoundSource.PLAYERS,.90F,m.entering()?.85F:1.15F);
                p.level().playSound(null,p.blockPosition(),SoundEvents.HONEY_BLOCK_BREAK,SoundSource.PLAYERS,.75F,.62F);
                p.level().playSound(null,p.blockPosition(),SoundEvents.SLIME_SQUISH,SoundSource.PLAYERS,.65F,m.entering()?.58F:.72F);
                p.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.ASH,
                        p.getX(),p.getY()+p.getBbHeight()*.5,p.getZ(),22,.42,.62,.42,.04);
                p.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.SQUID_INK,
                        p.getX(),p.getY()+p.getBbHeight()*.5,p.getZ(),10,.32,.50,.32,.06);
                p.serverLevel().sendParticles(new DustParticleOptions(new org.joml.Vector3f(.36F,.07F,.09F),1.05F),
                        p.getX(),p.getY()+p.getBbHeight()*.5,p.getZ(),14,.38,.55,.38,.04);
                message(p,seen?"disguise_exposed":DisguiseAwareness.exposure(p,m.entering())>0?"disguise_known"
                        :m.entering()?"disguise_enabled":"disguise_disabled");
                awareness.putBoolean("MorphReported",seen);
            }
            if(seen&&now-m.started()>=DisguiseMorph.CONTACT&&!awareness.getBoolean("MorphReported")){
                DisguiseAwareness.expose(p,false);DisguiseAwareness.expose(p,true);
                awareness.putBoolean("MorphReported",true);syncAlert(p);message(p,"disguise_exposed");
            }
            if(!m.active(now)){ModAttachments.setData(p,ModAttachments.DISGUISE_MORPH,DisguiseMorph.EMPTY);}
            else{
                float prog=m.progress(now,0F);
                double h=Math.max(1.2D,p.getBbHeight());
                double rad=Math.max(.38D,p.getBbWidth()*.55D)*(.75D+.28D*Math.sin(prog*Math.PI));
                double front=prog<.5F?prog*2.0D:(1.0D-prog)*2.0D;
                double yFront=p.getY()+net.minecraft.util.Mth.clamp(front,.08D,.96D)*h;
                var charcoal=new DustParticleOptions(new org.joml.Vector3f(.10F,.09F,.11F),1.10F);
                var arterial=new DustParticleOptions(new org.joml.Vector3f(.38F,.07F,.09F),.85F);
                var rng=p.getRandom();
                for(int k=0;k<2;k++){
                    double a=rng.nextDouble()*Math.PI*2.0D;
                    double r=rad*(.65D+rng.nextDouble()*.45D);
                    double jy=(rng.nextDouble()-.5D)*.28D*h;
                    p.serverLevel().sendParticles(k==0?charcoal:arterial,
                            p.getX()+Math.cos(a)*r,net.minecraft.util.Mth.clamp(yFront+jy,p.getY()+.05D,p.getY()+h),p.getZ()+Math.sin(a)*r,
                            1,.05,.05,.05,.01);
                }
                if(p.tickCount%2==0){
                    p.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.ASH,
                            p.getX(),yFront,p.getZ(),2,rad*.5,.18,rad*.5,.01);
                }
            }
        }
        if (active(p)) MorphBodyManager.ensureAndTickBody(p);
        else MorphBodyManager.removeBody(p, true);
        if(p.tickCount%10!=0)return;
        if(p.getPersistentData().contains(DisguiseAwareness.KEY)
                &&DisguiseAwareness.hasExposure(p)&&!pursued(p)){
            DisguiseAwareness.decay(p);
            if(s.getAlert()!=DisguiseAwareness.exposure(p,s.isDisguised()))syncAlert(p);
        }
        dropFooledTargets(p);
    }
    @SubscribeEvent public static void onLivingDeath(LivingDeathEvent e) {
        if (!(e.getEntity() instanceof Mob mob) || mob.level().isClientSide) return;
        if (MorphBodyManager.isMorphBody(mob) || MorphBodyManager.isAimAnchor(mob)) return;
        if (e.getSource().getEntity() instanceof ServerPlayer p && canSync(p) && enabled(p) && !p.isSpectator()) {
            var library = ModAttachments.getData(p, ModAttachments.DISGUISE_LIBRARY);
            var identity = DisguiseIdentity.captureForLibrary(mob, library, true);
            if (identity != null && identity.valid()) killedCapture(p, identity);
        }
    }
    @SubscribeEvent public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) {
            PENDING_SELECT.remove(p.getUUID());
        }
    }
    @SubscribeEvent public static void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent e) {
        PENDING_SELECT.clear();
    }
    @SubscribeEvent public static void clone(PlayerEvent.Clone e){
        if(e.isWasDeath())e.getEntity().getPersistentData().remove(DisguiseAwareness.KEY);
        else if(e.getOriginal().getPersistentData().contains(DisguiseAwareness.KEY))
            e.getEntity().getPersistentData().put(DisguiseAwareness.KEY,e.getOriginal().getPersistentData().getCompound(DisguiseAwareness.KEY).copy());
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e){
        if(e.getEntity() instanceof ServerPlayer p && canSync(p)){
            var identity=ModAttachments.getData(p,ModAttachments.DISGUISE_IDENTITY);if(identity.valid())remember(p,identity);
            MorphSkillUpgrade.refresh(p);
            MorphBodyManager.refreshStaleModLibraryEntries(p);
            ModAttachments.syncData(p,ModAttachments.DISGUISE_IDENTITY);
            ModAttachments.syncData(p,ModAttachments.DISGUISE_LIBRARY);DisguiseAwareness.advanceEpoch(p);syncAlert(p);
            MorphSkillExecutor.clearCooldowns(p);
        }
    }
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e){
        if(e.getEntity() instanceof ServerPlayer p && canSync(p)){
            PENDING_SELECT.remove(p.getUUID());
            if(e.isEndConquered()){MorphBodyManager.removeBody(p,false);MorphBodyManager.resetRespawnStatsTracking(p.getUUID());MorphSkillExecutor.clearCooldowns(p);DisguiseAwareness.advanceEpoch(p);syncAlert(p);return;}
            MorphBodyManager.removeBody(p, true);
            MorphSkillExecutor.clearCooldowns(p);
            var s=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);s.setDisguised(false);s.raiseAlert(-100);
            p.getPersistentData().remove(DisguiseAwareness.KEY);
            ModAttachments.setData(p,ModAttachments.PLAYER_STATE,s);
            ModAttachments.setData(p,ModAttachments.DISGUISE_MORPH,DisguiseMorph.EMPTY);
            ModAttachments.syncData(p,ModAttachments.DISGUISE_IDENTITY);
            ModAttachments.syncData(p,ModAttachments.DISGUISE_LIBRARY);
        }
    }
    private static void message(ServerPlayer p,String key){FieldNotes.record(p, Component.translatable("message.blacklight."+key));}
}
