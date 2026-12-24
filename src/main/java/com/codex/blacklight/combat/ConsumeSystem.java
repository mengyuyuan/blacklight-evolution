package com.codex.blacklight.combat;

import com.codex.blacklight.movement.WaterRunning;
import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.animation.PlayerAction;
import com.codex.blacklight.animation.PlayerActions;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.Vec3;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.entity.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import com.codex.blacklight.combat.ForgeDamageEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;
import java.util.*;

/** Server owns claims and rewards. Clients send intent only, never a target ID or reward. */
public final class ConsumeSystem {
    public static final int DURATION = 46;
    public static final double WHIP_GRAB_RANGE = 12;
    public static final float HEALTH_LIMIT = .15F;
    public static final float DIRECT_GRAB_MAX_HEALTH = 50F;
    public static boolean smallHealthTarget(net.minecraft.world.entity.LivingEntity target) {
        return com.codex.blacklight.power.CombatScale.originalMaximum(target)<DIRECT_GRAB_MAX_HEALTH;
    }

    private static final Map<ServerPlayer, Session> ACTIVE = new HashMap<>();
    private record Absorbing(ServerPlayer owner,Session scene) {}
    private static final Map<LivingEntity,Absorbing> ABSORBING=new IdentityHashMap<>();
    private static final Set<LivingEntity> VISUAL_MOBS=Collections.newSetFromMap(new IdentityHashMap<>());
    public static final TagKey<EntityType<?>> CONSUMABLE = TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation("blacklight", "consumable"));
    public static final TagKey<EntityType<?>> UNCONSUMABLE = TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation("blacklight", "unconsumable"));
    public static final TagKey<EntityType<?>> PASSIVE = TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation("blacklight", "consumable_without_weakening"));
    private static final Map<Mob, Thrown> THROWN = new HashMap<>();
    @SubscribeEvent public static void settleSpiderMouths(net.minecraftforge.event.TickEvent.LevelTickEvent event){
        if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        if(event.level instanceof ServerLevel level)SpiderPhase.settle(level);
    }
    public static boolean inFlight(LivingEntity mob){return mob instanceof Mob m && THROWN.containsKey(m);}
    private record Thrown(ServerPlayer owner, int remaining, Vec3 velocity,float damage,float charge) {}
    /** Same scale as block throws so the two charge bars feel alike. */
    public static final int THROW_CHARGE_TICKS=BlockThrowTuning.MAX_CHARGE_TICKS;
    static float chargeFraction(int ticks){return Math.max(0,Math.min(1,ticks/(float)THROW_CHARGE_TICKS));}
    /** Implant key while holding a body keeps the host in hand (Prototype 2); sneak+implant targets nearby enemies. */
    public static void implantHeld(ServerPlayer player){
        var s=ACTIVE.get(player);
        if(s!=null && !s.large && ConsumeVisual.carrying(s.stage) && valid(player,s)){
            if(s.victim instanceof Mob mob && SpiderPhase.edible(mob)){
                if(SpiderPhase.implant(mob)){
                    QuillHarvest.plantHeld(player,mob);
                    FieldNotes.record(player, net.minecraft.network.chat.Component.translatable("message.blacklight.greene_implanted"));
                }
                return;
            }
            if(!BioBombSystem.implantInHand(player, s.victim)) BioBombSystem.reject(player);
            else if(player.isShiftKeyDown()) cancel(player);
            return;
        }
        if(s==null && player.isShiftKeyDown()){
            LivingEntity target=BioBombSystem.findStealthTarget(player);
            if(target==null || !BioBombSystem.implantStealth(player, target)) BioBombSystem.reject(player);
        }
    }
    /** Release a carried host cleanly without cancel feedback when Bio-Bomb enters convulsion/detonation. */
    public static void releaseForBioBomb(LivingEntity victim){
        if(victim==null)return;
        for(var entry:List.copyOf(ACTIVE.entrySet())){
            if(entry.getValue().victim==victim){
                ServerPlayer owner=entry.getKey();
                Session session=ACTIVE.remove(owner);
                if(session!=null)clearThrowCharge(owner,session);
                release(victim);
                unlock(owner);
                if(ModAttachments.available(owner)&&owner.isAlive()&&ModAttachments.getData(owner,ModAttachments.PLAYER_STATE).isPrototypeMode())
                    play(owner,PlayerAction.CLAW_IDLE);
                break;
            }
        }
    }
    /** Remove a mob from ballistic THROWN tracking (e.g. when a Bio-Bomb enters convulsion or detonates). */
    public static void cancelThrown(LivingEntity victim){
        if(victim instanceof Mob mob && THROWN.remove(mob)!=null){
            release(mob);
        }
    }
    public static void startThrowCharge(ServerPlayer player){
        var s=ACTIVE.get(player);if (s == null || s.large || s.consumeQueued || s.throwAim != null
                || !(s.stage == ConsumeVisual.CAPTURE || ConsumeVisual.carrying(s.stage)) || !valid(player,s)) return;
        float aimYaw = com.codex.blacklight.movement.TraversalSteering.cameraYaw(player);
        player.setYRot(aimYaw); player.setYHeadRot(aimYaw); player.yBodyRot = aimYaw;
        long now=player.level().getGameTime();
        if(s.chargeStart<0||now-s.chargeInput>25){
            s.chargeStart=now;
            com.codex.blacklight.registry.ModAttachments.setData(player,ModAttachments.GRAB_THROW_CHARGE,now);
            if(s.lastThrowSoundTick<0||now<s.lastThrowSoundTick||now-s.lastThrowSoundTick>=5){
                s.lastThrowSoundTick=now;
                com.codex.blacklight.registry.ModWeaponSounds.spatial(player,"skill.charge",player.getEyePosition(),.57F,1.02F);
            }
        }
        s.chargeInput=now;
    }
    public static void releaseThrowCharge(ServerPlayer player){
        var s=ACTIVE.get(player);if(s==null)return;
        long now=player.level().getGameTime();
        if (s.chargeStart < 0 || now - s.chargeInput > 25 || !valid(player,s)
                || !(s.stage == ConsumeVisual.CAPTURE || ConsumeVisual.carrying(s.stage))) {
            clearThrowCharge(player,s);
            return;
        }
        signalFullCharge(player, s, now);
        s.throwCharge = (int)Math.min(THROW_CHARGE_TICKS, Math.max(0, now - s.chargeStart));
        clearThrowCharge(player,s);
        s.throwAim = selectThrowAim(player, s.victim);
        if (ConsumeVisual.carrying(s.stage)) throwTarget(player);
    }
    public static void cancelThrowCharge(ServerPlayer player){var s=ACTIVE.get(player);if(s!=null)clearThrowCharge(player,s);}
    private static void signalFullCharge(ServerPlayer player, Session s, long now) {
        if (s.inputTiming.signalFull(s.chargeStart, now)) {
            com.codex.blacklight.registry.ModWeaponSounds.spatial(player,"move.jump_ready",player.getEyePosition(),.72F,1.13F);
        }
    }
    private static void clearThrowCharge(ServerPlayer player,Session s){
        s.chargeStart=-1;s.chargeInput=-1;
        if(com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.GRAB_THROW_CHARGE)>=0){com.codex.blacklight.registry.ModAttachments.setData(player,ModAttachments.GRAB_THROW_CHARGE,-1L);}
    }
    // One bit of handedness per owner, never shared across worlds or written to a save.
    private static final java.util.Map<ServerPlayer,Integer> LAST_GRIP=new java.util.WeakHashMap<>();
    private static final class Session {
        final ConsumeContactDamage contactDamage = new ConsumeContactDamage();
        final int approach;
        int grip;
        boolean classicPair;
        final GrabInputTiming inputTiming = new GrabInputTiming();
        final LivingEntity victim; final PowerForm form; final float heal; final int biomass, ep; final boolean large, smallDirect; float facing;
        final com.codex.blacklight.power.AssimilationSystem.Yield reward;
        Vec3 start,lastPosition,consumeTargetStart; int started, stage=ConsumeVisual.CAPTURE,stuckTicks,variant;double pullSpeed;boolean releaseLogged,consumeQueued;
        /** Held-throw charge, server game time; repeat START packets renew the lease like block throws. */
        boolean travelRequested, bodyWeaveStarted;
        final GrabFollowUp<Mob> nextGrab = new GrabFollowUp<>();
        ThrowAim throwAim;
        long chargeStart=-1,chargeInput=-1,lastThrowSoundTick=-10;int throwCharge; int landingDelay; int struggleTaps;
        Session(LivingEntity v, ServerPlayer p, PowerForm f) {
            victim=v; form=f; start=p.position(); started=p.tickCount; large=ConsumeSequence.large(v);
            facing=ConsumeSequence.bruteMount(v)?v.yBodyRot:p.getYRot();
            if (large && HeavyConsume.grounded(v)) facing=HeavyConsume.approach(p.position(), v.position(), facing);
            smallDirect=!(v instanceof ServerPlayer) && smallDirectReceiver(v);
            approach=ConsumeGrip.approach(p,v);
            reward=v instanceof Mob mob ? com.codex.blacklight.power.AssimilationSystem.quote(p,mob) : new com.codex.blacklight.power.AssimilationSystem.Yield(0,60,0,null,0);
            heal=reward.healing();biomass=reward.biomass();ep=reward.ep();
        }
        LivingEntity victim(){return victim;} PowerForm form(){return form;}
        Vec3 start(){return start;} int started(){return started;}
        boolean gripSound,absorbSound,fractureSound;
        int returnSoundTick;
        String sound(String phase){
            int audioStage=hunterPair() ? ConsumeVisual.HUNTER_CONSUME : stage;
            return ConsumeImpactKind.forPhase(form,large,audioStage,variant,phase);
        }
        boolean hunterPair() { return victim instanceof BlacklightHunter || large && HeavyConsume.braced(victim)
                    && ConsumeSequence.paired(PowerForm.NONE,true); }
        PowerForm animationForm(){return stage==ConsumeVisual.HUNTER_CONSUME?PowerForm.NONE:form;}
        int duration(){return stage==ConsumeVisual.AIR_HOLD?AerialCarryMotion.holdDuration():stage==ConsumeVisual.AIR_THROW?AerialCarryMotion.duration():stage==ConsumeVisual.GRAB_ATTACK?HeldSlamMotion.duration():stage==ConsumeVisual.HUNTER_CONSUME?HunterConsume.ACTOR_TICKS:ConsumeSequence.duration(animationForm(),large,variant);}
        int completionTick(){return stage==ConsumeVisual.HUNTER_CONSUME?HunterConsume.COMPLETE_TICKS:ConsumeSequence.completionTick(animationForm(),large,variant);}
        boolean committed(){return ConsumeVisual.consumeStage(stage);}
        float heal(){return heal;} int biomass(){return biomass;} int ep(){return ep;}
    }
    /** Travel input is sampled while the source strike still owns the body. */
    public static void travelIntent(ServerPlayer player,boolean moving){
        var s=ACTIVE.get(player);
        if(s!=null)s.travelRequested=moving;
    }
    /** Direct-grab class, evaluated before the receiver starts shrinking or moving. */
    public static boolean smallDirectReceiver(LivingEntity target) {
        if (target instanceof net.minecraft.world.entity.player.Player) return false;
        return !ConsumeSequence.large(target)&&!ConsumeSequence.boss(target)
                &&!(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host
                    &&com.codex.blacklight.power.AssimilationSystem.requiresCoreWeakening(host))
                &&canGrabAtFullHealth(target);
    }

    private static boolean canGrabAtFullHealth(LivingEntity target) {
        if(target instanceof com.codex.blacklight.entity.MilitarySoldier
                &&!com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(target))return true;
        return smallHealthTarget(target)
                &&!(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&host.isEvolved());
    }
    private static boolean smallDirectScene(Session s) {
        return s.smallDirect&&s.stage==ConsumeVisual.CONSUME&&!ConsumeVariant.stealth(s.form,s.variant);
    }
    private static int mobileAt(Session s) {
        if(!smallDirectScene(s)||s.landingDelay<0)return Integer.MAX_VALUE;
        var profile=ConsumeReceiverScene.profile(s.form,false,s.variant);
        double at=ConsumeReceiverScene.absorptionSeconds(s.form,s.variant);
        if(profile!=null)for(float hit:profile.hitSeconds())at=Math.max(at,hit);
        return Double.isFinite(at)&&at>0?(int)Math.ceil(at*20-1e-4):Integer.MAX_VALUE;
    }
    private static void startTail(ServerPlayer p,Session s){
        if (!(s.victim instanceof Mob mob)) return;
        var visual=ModAttachments.getData(mob,ModAttachments.CONSUME_VISUAL).mobileTail();
        var occupied=new java.util.BitSet();
        for(var old:ABSORBING.values())if(old.owner()==p){
            var existing=ModAttachments.getData(old.scene().victim,ModAttachments.MOBILE_CONSUME_CARRY);
            if(existing.ownerId()==p.getId())occupied.set(existing.slot());
        }
        int slot=occupied.nextClearBit(0);
        var carry=MobileConsumeCarry.start(p,mob,visual,slot);
        ModAttachments.setData(mob,ModAttachments.MOBILE_CONSUME_CARRY,carry);
        ACTIVE.remove(p);ABSORBING.put(mob,new Absorbing(p,s));
        s.stage=ConsumeVisual.MOBILE_CONSUME;
        ModAttachments.setData(mob,ModAttachments.CONSUME_VISUAL,visual);
        VISUAL_MOBS.add(mob);
        ModAttachments.setData(p,ModAttachments.MOBILE_CONSUME_START,p.level().getGameTime());
        unlock(p);
        if (!resumeGrab(p,s)) play(p,PlayerAction.CLAW_IDLE);
    }
    private static void tickTails(ServerPlayer p){
        if(ABSORBING.isEmpty())return;
        for(var tail:List.copyOf(ABSORBING.values())){
            if(tail.owner()!=p)continue;
            var s=tail.scene();
            if (!(s.victim instanceof Mob mob)) { ABSORBING.remove(s.victim); continue; }
            if(!ModAttachments.available(mob)){ABSORBING.remove(mob);continue;}
            var visual=ModAttachments.getData(mob,ModAttachments.CONSUME_VISUAL);
            if(!p.isAlive()||p.isRemoved()||p.isSpectator()||!ModAttachments.getData(p,ModAttachments.PLAYER_STATE).isPrototypeMode()
                    ||p.isPassenger()||!mob.isAlive()||mob.isRemoved()||mob.level()!=p.level()||mob.isInvulnerable()||mob.isPassenger()||mob.isVehicle()||mob.isLeashed()
                    ||visual.consumerId()!=p.getId()||visual.stage()!=ConsumeVisual.MOBILE_CONSUME){
                ABSORBING.remove(mob);
                if(visual.consumerId()==p.getId()&&visual.stage()==ConsumeVisual.MOBILE_CONSUME)release(mob);
                continue;
            }
            var carry=MobileConsumeCarry.state(mob,visual);
            if(carry!=null){
                Vec3 goal=carry.feet(p.position(),p.yBodyRot,p,mob,visual,p.level().getGameTime());
                Vec3 delta=goal.subtract(mob.position());
                try(var owned=ConsumeControl.motion(mob)){
                    mob.move(MoverType.SELF,delta.lengthSqr()>9?delta.normalize().scale(3):delta);
                    mob.setDeltaMovement(Vec3.ZERO);mob.fallDistance=0;
                }
                mob.setYRot(p.yBodyRot);mob.setYHeadRot(p.yBodyRot);mob.yBodyRot=p.yBodyRot;
            }
            int elapsed=(int)ConsumeGrip.clock(s.grip,p.tickCount-s.started-s.landingDelay);
            triggerBodyWeave(p,s,elapsed);
            if(elapsed>=s.completionTick()&&ABSORBING.remove(mob,tail))finish(p,s);
        }
    }
    public static void cancelTails(ServerPlayer p){
        if(!p.isRemoved() && ModAttachments.getData(p,ModAttachments.CONSUME_BODY_VISUAL).active()){
            ModAttachments.setData(p,ModAttachments.CONSUME_BODY_VISUAL,ConsumeVisual.EMPTY);
        }
        if (!p.isRemoved() && ModAttachments.getData(p,ModAttachments.CONSUME_RESIDUE_VISUAL).active()) {
            ModAttachments.setData(p,ModAttachments.CONSUME_RESIDUE_VISUAL, ConsumeVisual.EMPTY);
        }
        for(var tail:List.copyOf(ABSORBING.values()))if(tail.owner()==p){
            ABSORBING.remove(tail.scene().victim);release(tail.scene().victim);
        }
        if(!p.isRemoved()&&ModAttachments.getData(p,ModAttachments.MOBILE_CONSUME_START)>=0){
            ModAttachments.setData(p,ModAttachments.MOBILE_CONSUME_START,-1L);
        }
    }
    public static boolean active(ServerPlayer player){return ACTIVE.containsKey(player);}
    public static boolean isHeldVictim(LivingEntity entity) {
        if (entity == null || !entity.isAlive() || entity.isRemoved()) return false;
        var visual = ModAttachments.peekData(entity, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
        return visual.active() && visual.consumerId() >= 0 && visual.consumerId() != entity.getId()
                && visual.stage() != ConsumeVisual.FLIGHT;
    }
    static int mealStage(ServerPlayer player,LivingEntity prey){
        var active=ACTIVE.get(player);
        if(active!=null && active.victim==prey)return active.stage;
        var mobile=ABSORBING.get(prey);
        return mobile!=null && mobile.owner()==player ? ConsumeVisual.MOBILE_CONSUME : ConsumeVisual.NONE;
    }
    public static int sessionAge(ServerPlayer player){var s=ACTIVE.get(player);return s==null?-1:player.tickCount-s.started;}
    public static boolean holding(ServerPlayer player) {
        var session=ACTIVE.get(player);return session!=null&&ConsumeVisual.holding(session.stage);
    }
    /** Existing E claim -> C attack. No acquisition, healing, biomass or assimilation here. */
    public static void attackHeld(ServerPlayer player){
        var s=ACTIVE.get(player);
        if(s==null||s.stage!=ConsumeVisual.HOLD||s.large||s.victim instanceof ServerPlayer||!valid(player,s)||!player.onGround()
                ||player.isInWaterOrBubble()||!ConsumeSequence.humanoid(s.victim)||s.victim.isBaby()
                ||s.form!=PowerForm.NONE&&s.form!=PowerForm.MUSCLE_MASS||!HeldSlamMotion.available()
                ||WeaponCombatSystem.busy(player)||com.codex.blacklight.power.BiomassSystem.active(player)
                ||com.codex.blacklight.city.HydraTransport.active(player))return;
        clearThrowCharge(player,s);clearRecovery(player);s.consumeQueued=false;
        s.variant=ConsumeVariant.DEFAULT;s.facing=player.getYRot();s.consumeTargetStart=s.victim.position();
        phase(player,s,ConsumeVisual.GRAB_ATTACK);
        PlayerActions.get().playVisual(player,"consume_leg_slam_actor",0);
    }
    private static void phase(ServerPlayer p,Session s,int stage) {
        phase(p,s,stage,0);
    }
    private static void phase(ServerPlayer p,Session s,int stage,int offset) {
        s.stage=stage;s.started=p.tickCount-offset;s.start=p.position();
        if(ConsumeSequence.bruteMount(s.victim)&&ConsumeSequence.mountedStage(stage))ConsumeSequence.mountFacing(s.victim,s.facing);
        int duration=stage==ConsumeVisual.MOUNT?40:stage==ConsumeVisual.WHIP_PULL?100:stage==ConsumeVisual.CAPTURE?ConsumeVisual.captureDuration(s.form):stage==ConsumeVisual.THROW?GrabThrowMotion.RELEASE_DURATION_TICKS:s.duration();
        com.codex.blacklight.registry.ModAttachments.setData(s.victim,ModAttachments.CONSUME_VISUAL,new ConsumeVisual(p.getId(),p.level().getGameTime()-offset,duration,s.animationForm().ordinal(),stage,s.facing,s.start,s.variant,s.landingDelay,s.grip));
        VISUAL_MOBS.add(s.victim);
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.GRAB_STAGE,stage);
        ConsumeControl.releaseControls(p);ConsumeControl.releaseControls(s.victim);
        if(!s.gripSound&&(ConsumeVisual.holding(stage)||s.committed())){
            s.gripSound=true;
            ConsumeSounds.phase(p,s.sound("grip"),ConsumeSequence.contact(s.victim),.94F,1F);
        }
        if(s.committed())p.setDeltaMovement(Vec3.ZERO);
    }
    private static void play(ServerPlayer player, PlayerAction action) {
        PlayerActions.get().play(player, action, 0);
    }
    /** Only network inputs are debounced. A queued confirmation must run as soon as the grip closes. */
    static void confirmConsume(ServerPlayer player) {
        var s = ACTIVE.get(player);
        if (s == null) return;
        if (s.committed()) {
            if(s.nextGrab.confirm(player.tickCount))
                player.displayClientMessage(Component.translatable("message.blacklight.followup_confirm"),true);
        }
        else if (s.inputTiming.confirm(s.stage, player.level().getGameTime())) consume(player);
    }
    /** Right click confirms a held target. It can never acquire or auto-consume a new target. */
    public static void consume(ServerPlayer player) {
        var s=ACTIVE.get(player);if(s==null||s.victim instanceof com.codex.blacklight.world.GreeneHost||!valid(player,s))return;
        if (ConsumeVisual.acquiring(s.stage)) {
            clearThrowCharge(player,s);
            s.throwAim = null;
            s.consumeQueued = true;
            return;
        }
        if(!ConsumeVisual.holding(s.stage))return;
        s.consumeQueued=false;
        // Recheck at confirmation: healing or changed attributes must not bypass the gate.
        if (!healthReady(player,s.victim)) { weakenMessage(player, s.victim, "consume_weaken"); return; }
        int selected=ConsumeVariant.choose(s.form,s.large,player.getRandom());
        if(ConsumeVariant.qaForced<0 && s.form==PowerForm.NONE && !s.large && !ConsumeSequence.boss(s.victim)){
            boolean cramped=ConsumeGrip.cramped(player)||ConsumeGrip.cramped(s.victim);
            s.grip=ConsumeGrip.select(s.victim,s.approach,cramped);
            if(s.grip!=0){
                int picked=AbsorbStyle.pick(player,ConsumeGrip.upright(s.grip) && !cramped && player.onGround()
                        && !player.isInWaterOrBubble() && !WaterRunning.onSurface(player));
                if(picked!=AbsorbStyle.FITTED){
                    s.grip=0;
                    s.classicPair=true;
                    selected=picked;
                }else{
                    s.grip=ConsumeGrip.vary(s.grip,LAST_GRIP.getOrDefault(player,0));
                    LAST_GRIP.put(player,s.grip);
                    selected=ConsumeVariant.DEFAULT;
                }
            }
        }
        beginConsume(player,s,selected);
    }
    /** Called when a gripped PvP player taps jump to escape before confirmation. */
    public static void struggle(ServerPlayer victim) {
        if (victim == null || !victim.isAlive()) return;
        ServerPlayer consumer = null;
        Session session = null;
        for (var entry : List.copyOf(ACTIVE.entrySet())) {
            if (entry.getValue().victim == victim) {
                consumer = entry.getKey();
                session = entry.getValue();
                break;
            }
        }
        if (consumer == null || session == null || !ConsumeVisual.holding(session.stage) || session.committed()) return;
        session.struggleTaps++;
        int required = Math.max(1, com.codex.blacklight.config.MultiplayerConfig.pvpConsumeStruggleTaps());
        if (session.struggleTaps < required) {
            FieldNotes.record(victim, Component.translatable("message.blacklight.pvp_struggle_progress", session.struggleTaps, required));
            return;
        }
        ACTIVE.remove(consumer, session);
        clearRecovery(consumer);
        clearThrowCharge(consumer, session);
        BioBombSystem.disarmHeld(consumer, victim);
        release(victim);
        unlock(consumer);
        if (ModAttachments.available(consumer) && consumer.isAlive()
                && ModAttachments.getData(consumer, ModAttachments.PLAYER_STATE).isPrototypeMode()) {
            play(consumer, PlayerAction.CLAW_IDLE);
        }
        MultiplayerRules.recordRegrabImmunity(victim.getUUID(), victim.level().getGameTime());
        Vec3 push = victim.position().subtract(consumer.position()).multiply(1, 0, 1);
        Vec3 dir = push.lengthSqr() > 1e-4 ? push.normalize() : Vec3.directionFromRotation(0, consumer.getYRot());
        victim.setDeltaMovement(dir.scale(0.55D).add(0, 0.22D, 0));
        victim.hurtMarked = true;
        consumer.setDeltaMovement(dir.scale(-0.32D).add(0, 0.12D, 0));
        consumer.hurtMarked = true;
        com.codex.blacklight.forge.PacketDistributor.sendToPlayer(consumer,
                new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HIT, 0.85F));
        com.codex.blacklight.forge.PacketDistributor.sendToPlayer(victim,
                new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HIT, 0.85F));
        FieldNotes.record(victim, Component.translatable("message.blacklight.pvp_struggle_escaped"));
        FieldNotes.record(consumer, Component.translatable("message.blacklight.pvp_struggle_escaped_consumer", victim.getDisplayName()));
        victim.level().playSound(null, victim.blockPosition(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 0.9F, 1.05F);
    }
    private static void escapeFromGrip(ServerPlayer player, Session s, com.codex.blacklight.world.GreeneHost host) {
        if(!host.beginEscape(player)) { cancel(player); return; }
        ACTIVE.remove(player);
        clearThrowCharge(player,s);
        clearRecovery(player);
        release(host);
        unlock(player);
        play(player,PlayerAction.GRAB_REACH);
    }
    private static void beginConsume(ServerPlayer player,Session s,int variant){
        if(!ConsumeSequence.bruteMount(s.victim) && !(s.large && HeavyConsume.grounded(s.victim)))s.facing=player.getYRot();
        s.consumeTargetStart=s.victim.position();
        s.variant=variant;
        if(s.classicPair)s.lastPosition=player.position();
        if(s.form==PowerForm.NONE&&(!ConsumeSequence.humanoid(s.victim)||s.victim.isBaby())
                ||!ConsumeSequence.paired(s.form,s.large,s.variant))s.variant=ConsumeVariant.DEFAULT;
        int gate=ConsumeVisual.groundGate(s.form.ordinal(),s.variant);
        // A water carry has no reliable floor for the two ground-strike variants.
        if(!s.large && gate>=0 && (player.isInWaterOrBubble() || WaterRunning.onSurface(player))){
            s.variant=ConsumeVariant.DEFAULT;
            gate=-1;
        }
        s.landingDelay=!s.large && gate>=0?-1:0;
        // Capture direction belongs to the start of the grab, before the receiver turns.
        if (s.hunterPair()) s.variant = HeavyConsumeMove.choose(s.form, s.victim, s.approach).id();
        clearThrowCharge(player,s);
        phase(player,s,s.hunterPair()?ConsumeVisual.HUNTER_CONSUME:s.large?ConsumeVisual.MOUNT_CONSUME:ConsumeVisual.CONSUME);
        s.returnSoundTick=ConsumeSequence.returnSoundTick(s.animationForm(),s.variant,s.stage,s.duration(),s.completionTick());
        if(!s.large&&ConsumeVariant.alternatives(s.form))
            PlayerActions.get().playVisual(player,"consume_"+ConsumeSequence.clipKey(s.animationForm(),false,s.variant)+"_actor",0);
        else play(player,s.large?PlayerAction.consumeLarge(s.animationForm()):PlayerAction.consume(s.form));
        com.codex.blacklight.BlacklightNeoMod.LOGGER.info("Consume scene started: form={} target={} large={} clip={} duration={} origin={}",s.form,s.victim.getType(),s.large,s.hunterPair() && s.variant != 0 ? HeavyConsumeMove.byId(s.variant).name() : ConsumeSequence.clipKey(s.animationForm(),s.large,s.variant),s.duration(),s.start);
    }
    /** Primary attack starts the throw. The arm swing owns the physical release frame. */
    public static void throwTarget(ServerPlayer player) {
        var s=ACTIVE.get(player);if(s==null||!ConsumeVisual.holding(s.stage)||!valid(player,s))return;
        if(s.large){cancel(player);return;}
        if (s.throwAim == null) s.throwAim = selectThrowAim(player,s.victim);
        // Face the intended target through the wind-up, even on a quick release
        // during capture. Flight is ballistic once the body leaves the hand.
        Vec3 direction=s.throwAim.look();
        if(s.throwAim.selected()!=null && s.throwAim.selected().visibleWithinRange(player,BodyThrowMotion.RANGE))
            direction=s.throwAim.selected().point(player).subtract(player.getEyePosition());
        float throwYaw=direction.horizontalDistanceSqr()<1e-6?player.getYRot():(float)Math.toDegrees(Math.atan2(-direction.x,direction.z));
        player.setYRot(throwYaw);player.setYHeadRot(throwYaw);player.yBodyRot=throwYaw;
        boolean aerial=AerialCarryMotion.airborne(player)&&ConsumeSequence.humanoid(s.victim)&&!s.victim.isBaby()
                &&(s.form==PowerForm.NONE||s.form==PowerForm.MUSCLE_MASS)&&AerialCarryMotion.available();
        if(aerial){
            clearRecovery(player);s.facing=player.getYRot();s.variant=ConsumeVariant.DEFAULT;
            phase(player,s,ConsumeVisual.AIR_THROW);
            PlayerActions.get().playVisual(player,"consume_air_throw_actor",0);
        }else{
            s.facing = throwYaw;
            phase(player,s,ConsumeVisual.THROW);play(player,s.form==PowerForm.BLADE?PlayerAction.GRAB_BLADE_THROW:PlayerAction.GRAB_THROW);
        }
    }
    private static boolean valid(ServerPlayer p,Session s) {
        if(!ModAttachments.available(p)||s==null||!ModAttachments.available(s.victim))return false;
        if (!ModAttachments.available(p) || !ModAttachments.available(s.victim)) return false;
        var v=s.victim;var state=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
        return p.isAlive()&&!p.isSpectator()&&!p.isPassenger()&&state.isInfected()&&state.isPrototypeMode()
                &&state.getActivePower()==s.form&&v.isAlive()&&!v.isRemoved()&&v.level()==p.level()
                &&(!(v instanceof ServerPlayer other) || MultiplayerRules.mayHoldPlayer(p, other))
                &&!v.isInvulnerable()&&!v.isPassenger()&&!v.isVehicle()&&!(v instanceof Mob leashMob&&leashMob.isLeashed())
                &&ModAttachments.peekData(v, ModAttachments.CONSUME_VISUAL).consumerId()==p.getId()
                &&(s.committed() || (s.large ? p.position().distanceToSqr(HeavyConsume.grounded(v)?HeavyConsume.stance(v,s.facing):ConsumeSequence.mount(v))<=196 && hasGrabSight(p,v) : grabInReach(p,v,s.form==PowerForm.WHIPFIST && (s.stage==ConsumeVisual.CAPTURE||s.stage==ConsumeVisual.WHIP_PULL) ? WHIP_GRAB_RANGE+.5+com.codex.blacklight.power.AssimilationSystem.grabBonus(p) : s.stage==ConsumeVisual.CONSUME&&ConsumeSequence.paired(s.form,false)?10:3.5+com.codex.blacklight.power.AssimilationSystem.grabBonus(p))&&hasGrabSight(p,v)));
    }
    private static boolean hasGrabSight(ServerPlayer player,LivingEntity target) {
        if (AnimatedHurtBody.of(target) != null) {
            return player.level() == target.level() && CombatTargeting.visible(player, target);
        }
        // Use the ability's explicit range, followed by a real block ray trace.
        // LivingEntity.hasLineOfSight has a shorter built-in distance cutoff.
        if(player.level()!=target.level())return false;
        var end=ConsumeSequence.large(target)?ConsumeSequence.contact(target):target.getEyePosition();
        return clearGrabRay(player,end);
    }
    private static boolean clearGrabRay(ServerPlayer player,Vec3 end) {
        var ray=new ClipContext(player.getEyePosition(),end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player) {
            @Override public VoxelShape getBlockShape(BlockState state, BlockGetter level, net.minecraft.core.BlockPos pos) {
                // Fluid.NONE still sees the runner's temporary collision surface. Keep waterlogged solids.
                if(state.getBlock() instanceof LiquidBlock && state.getFluidState().is(net.minecraft.tags.FluidTags.WATER))
                    return Shapes.empty();
                return super.getBlockShape(state,level,pos);
            }
        };
        return player.level().clip(ray).getType()==net.minecraft.world.phys.HitResult.Type.MISS;
    }
    private static boolean grabInReach(ServerPlayer player,LivingEntity target,double range){
        if (AnimatedHurtBody.of(target) != null) {
            double r2 = range * range + 1e-6;
            return player.level() == target.level()
                    && (CombatTargeting.distanceSquared(player.getEyePosition(), target) <= r2
                        || player.getEyePosition().distanceToSqr(ConsumeSequence.contact(target)) <= r2);
        }
        return player.level()==target.level()&&(ConsumeSequence.large(target)?player.getEyePosition().distanceToSqr(ConsumeSequence.contact(target)):
                CombatTargeting.distanceSquared(player.getEyePosition(),target.getBoundingBox()))<=range*range+1e-6;
    }
    private static boolean grabCandidate(ServerPlayer p,LivingEntity target,double range){
        if (target instanceof ServerPlayer victim) {
            return !victim.isInvisibleTo(p) && MultiplayerRules.canPvpGrab(p, victim) && grabInReach(p, victim, range) && hasGrabSight(p, victim);
        }
        if (target instanceof Mob mob) {
            return !(mob instanceof com.codex.blacklight.entity.EncounterMob boss && boss.spider.live())
                    && eligible(mob) && CombatTargeting.selectable(p,mob) && grabInReach(p,mob,range) && hasGrabSight(p,mob);
        }
        return false;
    }
    private static boolean inSpiderFight(ServerPlayer p){
        return !p.serverLevel().getEntitiesOfClass(com.codex.blacklight.entity.EncounterMob.class,
                p.getBoundingBox().inflate(60),b->b.spider.live()).isEmpty();
    }
    private static boolean readyToGrab(ServerPlayer p,LivingEntity mob){
        return healthReady(p,mob) || (mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost host
                && host.isEvolved() && !host.giantBoss() && host.getHealth()<=host.getMaxHealth()*.35F && inSpiderFight(p));
    }
    private static boolean canStartOrdinaryGrab(ServerPlayer player) {
        if(player.onGround())return true;
        if(player.isInLava()||player.getAbilities().flying||player.isFallFlying())return false;
        // Surface support can precede vanilla's onGround update by a tick.
        if(player.isInWaterOrBubble()||WaterRunning.onSurface(player))return true;
        // Paired root motion can leave onGround false through the entire
        // transition, even with the player's feet directly on the floor.
        if(grappleSupported(player))return true;
        // Arrow knockback can briefly clear onGround without being an aerial move.
        if(player.hurtTime<=0||Math.abs(player.getDeltaMovement().y)>.45)return false;
        var feet=player.getBoundingBox();
        var support=new net.minecraft.world.phys.AABB(feet.minX+.05,feet.minY-.65,feet.minZ+.05,
                feet.maxX-.05,feet.minY+.01,feet.maxZ-.05);
        return player.level().getBlockCollisions(player,support).iterator().hasNext();
    }
    private record ThrowAim(Vec3 look, Entity target, TargetSelection selected) {}

    /** Take one sight picture on button release, before the hand starts moving. */
    private static ThrowAim selectThrowAim(ServerPlayer player, LivingEntity body) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = Vec3.directionFromRotation(player.getXRot(),
                com.codex.blacklight.movement.TraversalSteering.cameraYaw(player));
        var intent = CombatTargeting.lockedSelection(player);
        Entity locked=intent==null ? null : intent.target();
        int range=body instanceof Mob ? BodyThrowMotion.RANGE : 48;
        Vec3 end = eye.add(look.scale(range));
        if (locked!=null && locked!=body && (body instanceof Mob || locked instanceof LivingEntity)
                && intent.visibleWithinRange(player,range)){
            var part=intent;
            if(locked instanceof com.codex.blacklight.entity.EncounterMob boss && boss.spider.feeding()
                    && part!=null && part.region()==SpiderAnatomy.RIM && body instanceof Mob mobBody && SpiderPhase.evolved(mobBody)
                    && body.getPersistentData().getBoolean(SpiderPhase.TUMOR)){
                var sight=TargetSelection.aimedBoss(player,List.of(boss),eye,end,1,range);
                if(sight!=null && sight.region()==SpiderAnatomy.MOUTH)part=sight;
            }
            return new ThrowAim(look,locked,part);
        }

        // If the indicated destination is behind cover or out of range, throw free.
        // Never silently transfer a carry release to a different target beside it.
        if(intent!=null && intent.target()!=body)return new ThrowAim(look,null,null);
        var sight=new ReticleAssist.Ray(eye,look,range,ReticleAssist.Profile.RANGED);
        var choice=sight.first(player,-1,v->v!=body && CombatTargeting.selectable(player,v));
        LivingEntity aimed=choice==null?null:choice.target();
        if(aimed instanceof com.codex.blacklight.entity.EncounterMob boss && boss.spider.live()){
            var part=TargetSelection.aimedBoss(player,List.of(boss),eye,end,1,range);
            // An aimed offer must go to the sighted skin, including when the player has no lock.
            return new ThrowAim(look,part==null?null:boss,part);
        }
        return new ThrowAim(look,aimed,null);
    }

    static Vec3 freeThrowVelocity(Vec3 look, Vec3 carried, double speed, float charge, boolean grounded) {
        Vec3 unit = look.lengthSqr() > 1e-6 ? look.normalize() : new Vec3(0, 0, 1);
        Vec3 horiz = new Vec3(unit.x, 0, unit.z);
        double horizLen = horiz.length();
        Vec3 flat = horizLen > 1e-6 ? horiz.scale(1.0 / horizLen) : new Vec3(0, 0, 1);
        if (grounded && unit.y < 0.0) {
            if (unit.y >= -0.50) {
                double t = -unit.y / 0.50;
                double loft = (0.30 + 0.06 * charge) * (1.0 - 0.35 * t);
                return flat.scale(speed).add(carried).add(0, loft, 0);
            }
            double steep = Math.min(1.0, Math.max(0.0, (-unit.y - 0.50) / 0.28));
            double dirY = unit.y * steep;
            double dirH = Math.sqrt(Math.max(0.0, 1.0 - dirY * dirY));
            Vec3 dir = flat.scale(dirH).add(0, dirY, 0);
            double loft = (0.195 + 0.039 * charge) * (1.0 - steep);
            return dir.scale(speed).add(carried).add(0, loft, 0);
        }
        double loft = (0.30 + 0.06 * charge) * Math.max(0.0, 1.0 - Math.abs(unit.y));
        return unit.scale(speed).add(carried).add(0, loft, 0);
    }

    /** The body starts at the moving hand, with gravity and drag applied once per game tick. */
    private static Vec3 aimThrow(ServerPlayer p,LivingEntity body,ThrowAim intent,double speed,float charge){
        Vec3 from=body.position().add(0,body.getBbHeight()*.5,0),look=intent.look();
        Vec3 carried=p.getDeltaMovement().multiply(.5,0,.5);
        boolean projectile=body instanceof Mob;
        Vec3 free = projectile ? BodyThrowMotion.free(look,carried,speed,charge,p.onGround())
                : freeThrowVelocity(look,carried,speed,charge,p.onGround());
        Entity target=intent.target();
        if(target==null || target==body || target.isRemoved() || target.level()!=p.level())return free;
        int range=projectile ? BodyThrowMotion.RANGE : 48;
        Vec3 aim;
        if(intent.selected()!=null) {
            if(!intent.selected().visibleWithinRange(p,range))return free;
            aim=intent.selected().point(p);
        } else if(target instanceof LivingEntity living && CombatTargeting.selectable(p,living)
                && CombatTargeting.visibleWithinRange(p,living,range)){
            aim=CombatTargeting.lockPoint(p,living);
        }else return free;
        if(target instanceof com.codex.blacklight.entity.EncounterMob boss && boss.spider.live()
                && intent.selected()!=null && intent.selected().regional()){
            if(intent.selected().region()==SpiderAnatomy.MOUTH)aim=boss.spider.mouth(1);
            // Reach the selected surface of the giant with a low arc while still sweeping all intervening obstacles.
            speed=Math.max(speed,Math.min(3.0,from.distanceTo(aim)/9.0));
        } else if (target instanceof LivingEntity living && AnimatedHurtBody.of(living) == null) {
            aim = new Vec3(aim.x, Math.max(aim.y, target.getBoundingBox().minY + body.getBbHeight() * 0.5 + 0.08), aim.z);
        }
        Vec3 motion=target.onGround()?target.getDeltaMovement().multiply(1,0,1):Vec3.ZERO;
        if(projectile){
            // A walking mob may have zero steering velocity after travel. Prefer a
            // measured step and reject discontinuities such as teleports.
            var step=target.position().subtract(target.xo,target.yo,target.zo);
            if(step.lengthSqr()>1e-6 && step.lengthSqr()<=1)
                motion=target.onGround()?step.multiply(1,0,1):step;
            else if(!target.onGround() && target.getDeltaMovement().lengthSqr()<=1)
                motion=target.getDeltaMovement();
            return BodyThrowMotion.lead(from,aim,motion,speed,free);
        }
        // Player victims still use vanilla player gravity and the original PvP speed.
        double sum=0,drop=0,pow=1,fall=0;
        for(int n=1;n<=40;n++){
            sum+=pow;drop+=fall;pow*=.98;fall=(fall+.08)*.98;
            Vec3 need=aim.add(motion.scale(n)).subtract(from).add(0,drop,0).scale(1/sum);
            if(need.length()<=speed)return need;
        }
        // Out of reach: throw along the camera, never straight into the floor at the player's feet.
        return free;
    }
    private static Vec3 anchor(ServerPlayer p,LivingEntity victim) {
        var s=ACTIVE.get(p);
        var visual=ModAttachments.peekData(victim, ModAttachments.CONSUME_VISUAL);
        if (s != null && s.stage == ConsumeVisual.HOLD && s.chargeStart >= 0 && s.form != PowerForm.BLADE && !GrappleMotion.greeneGrip(victim, visual)) {
            return GrabThrowMotion.palmAnchor(p.position(), p.getYRot(), victim,
                    GrabThrowMotion.CHARGE_KEY, GrabThrowMotion.chargeSeconds(s.chargeStart, p.level().getGameTime(), 0.0F));
        }
        if (s != null && s.stage == ConsumeVisual.THROW && s.form != PowerForm.BLADE) {
            return GrabThrowMotion.palmAnchor(p.position(), s.facing, victim,
                    GrabThrowMotion.RELEASE_KEY, Math.max(0.0F, (p.tickCount - s.started) / 20.0F));
        }
        if(GrappleMotion.active(visual)){
            var nativeAnchor=GrappleMotion.carryAnchor(p,victim,visual,p.position(),p.getYRot(),0);
            if(nativeAnchor.isPresent())return nativeAnchor.get();
        }
        if(s!=null&&s.form==PowerForm.BLADE) {
            float progress=s.stage==ConsumeVisual.CONSUME?(p.tickCount-s.started)/(float)s.duration():0;
            return GrabPlacement.bladeAnchor(p.position(),p.getYRot(),p.getXRot(),victim.getBbHeight(),progress);
        }
        return GrabPlacement.anchor(p.position(),p.getYRot(),p.getXRot(),victim.getBbWidth(),victim.getBbHeight());
    }
    private static void carry(ServerPlayer p,LivingEntity v,double speed) {
        Vec3 delta=anchor(p,v).subtract(v.position());
        v.move(MoverType.SELF,delta.length()>speed?delta.normalize().scale(speed):delta);
        v.setDeltaMovement(Vec3.ZERO);v.fallDistance=0;
        v.setYRot(p.getYRot()+GrappleMotion.receiverTurn(v,ModAttachments.peekData(v, ModAttachments.CONSUME_VISUAL)));v.setYHeadRot(v.getYRot());v.yBodyRot=v.getYRot();
        if (v instanceof ServerPlayer sp && delta.lengthSqr() > 0.0025D) {
            sp.connection.teleport(sp.getX(), sp.getY(), sp.getZ(), sp.getYRot(), sp.getXRot());
        }
    }

    /** Ordinary human soldiers retain their grab class regardless of armour/health tuning. */
    public static boolean isGreeneShell(LivingEntity target) {
        return target instanceof com.codex.blacklight.entity.EncounterMob boss
                && boss.kind()==com.codex.blacklight.entity.EncounterKind.ELIZABETH_GREENE;
    }

    private static boolean withinBiomassAssimilation(net.minecraft.world.entity.player.Player consumer, LivingEntity target) {
        if (consumer == null || target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host && host.isEvolved()) return false;
        float units = com.codex.blacklight.power.CombatScale.units(target);
        long rank = com.codex.blacklight.power.InfiniteEvolutionSystem.effectiveRank(consumer, com.codex.blacklight.power.EvolutionAttribute.BIOMASS_CONSUMPTION);
        return com.codex.blacklight.power.ConsumeProgression.withinHumanAssimilation(
                target.getHealth() / units, target.getMaxHealth() / units, rank,
                com.codex.blacklight.power.BiomassSystem.isBoss(target));
    }

    public static boolean healthReady(LivingEntity target) { return healthReady(null,target); }
    public static boolean healthReady(net.minecraft.world.entity.player.Player consumer,LivingEntity target) {
        if(isGreeneShell(target))return false;
        if(target instanceof net.minecraft.world.entity.player.Player victim)return MultiplayerRules.pvpHealthReady(victim);
        // The claimant keeps the window it opened; claim() itself marks the boss as being consumed.
        if(target instanceof BlacklightHunter infected&&infected.parasite())return infected.parasiteLocked()||consumer!=null&&infected.isAlive()&&infected.consumerId()==consumer.getId();
        if(target instanceof com.codex.blacklight.entity.BlacklightSupremeHunter supreme)return supreme.consumable()||consumer!=null&&supreme.isAlive()&&supreme.consumerId()==consumer.getId();
        if(target instanceof com.codex.blacklight.entity.EncounterMob boss&&boss.kind()==com.codex.blacklight.entity.EncounterKind.GOLIATH)return boss.goliathFinisherReady();
        float maximum=target.getMaxHealth();
        return target.isAlive() && Float.isFinite(maximum) && maximum>0
                && (canGrabAtFullHealth(target)
                    || withinBiomassAssimilation(consumer, target)
                    || target.getHealth()<=maximum*(consumer==null?HEALTH_LIMIT:com.codex.blacklight.power.ConsumeProgression.healthLimit(com.codex.blacklight.power.ConsumeProgression.progress(consumer))))
                && com.codex.blacklight.power.AssimilationSystem.ready(target);
    }

    public static boolean eligible(Mob mob) {return com.codex.blacklight.power.BiomassSystem.claimant(mob)==null&&eligibleBiomass(mob);}
    public static boolean eligibleBiomass(Mob mob) {
        return eligibleBody(mob,false);
    }
    private static boolean eligibleBody(Mob mob,boolean operator) {
        if(isGreeneShell(mob))return false;
        if(com.codex.blacklight.infection.TissueCompetition.controls(mob))return false;
        if(mob instanceof com.codex.blacklight.entity.BlacklightHydra hydra&&hydra.planted())return false;
        if(mob instanceof com.codex.blacklight.entity.HiveTendril)return false;
        return ModAttachments.available(mob) && !THROWN.containsKey(mob) && mob.isAlive() && !mob.isRemoved() && !mob.isInvulnerable() && !mob.getType().is(UNCONSUMABLE)
                && !(mob instanceof net.minecraft.world.entity.boss.wither.WitherBoss wither && wither.getInvulnerableTicks()>0)
                && !(mob instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon && dragon.getPhaseManager().getCurrentPhase().getPhase()==net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase.DYING)
                && !ModAttachments.peekData(mob, ModAttachments.CONSUME_VISUAL).active()
                && !(mob instanceof BlacklightHunter h && h.isBeingConsumed())
                && (operator || !mob.isPassenger()) && !mob.isVehicle() && !mob.isLeashed()
                && !(mob instanceof TamableAnimal pet && pet.isTame())
                && !(mob instanceof net.minecraft.world.entity.animal.horse.AbstractHorse horse && horse.isTamed());
    }
    private ConsumeSystem() {}

    private static boolean ordinaryMob(LivingEntity target) {
        return target instanceof Mob && !(target instanceof com.codex.blacklight.world.GreeneHost);
    }

    private static LivingEntity grabTarget(ServerPlayer player,double range,boolean mobOnly) {
        var locked=CombatTargeting.locked(player);
        var previous=ABSORBING.get(locked);
        if(previous!=null&&previous.owner()==player)locked=null;
        // A boss part can remain the throw destination while the hand picks up nearby cargo.
        LivingEntity target = null;
        if (locked != null && (!mobOnly || ordinaryMob(locked)) && grabCandidate(player, locked, range)) target = locked;
        if(target==null){
            // A deliberate grab may still collect cargo for an ungrabbable boss.
            // Don't let a blocked lock silently pick up a bystander instead.
            boolean obstructed = locked != null && !hasGrabSight(player, locked);
            var profile = obstructed ? ReticleAssist.Profile.DIRECT
                    : range >= WHIP_GRAB_RANGE ? ReticleAssist.Profile.WHIP_GRAB : ReticleAssist.Profile.GRAB;
            var sight=new ReticleAssist.Ray(player.getEyePosition(),ReticleAssist.look(player),range,profile);
            var nearby=sight.ranked(player,-1,e->mobOnly ? ordinaryMob(e) : e instanceof Mob || e instanceof ServerPlayer);
            for(var choice:nearby){
                var candidate=choice.target();
                if(!grabCandidate(player,candidate,range) || !clearGrabRay(player,choice.match().point()))continue;
                if(!choice.match().direct() && !clearGrabRay(player,sight.eye.add(sight.direction.scale(choice.match().depth()))))continue;
                if(target==null)target=candidate;
                // A high-health actor under the reticle must give its weaken prompt.
                // A softer hint may prefer an eligible nearby victim instead.
                if(choice.match().direct() || readyToGrab(player,candidate)){target=candidate;break;}
            }
            // A distant, visible throw destination is independent of the body
            // picked up at arm's length. Do not turn a free grab into a side snap.
            if (locked != null && !obstructed && !grabInReach(player, locked, range)
                    && (target == null || !readyToGrab(player, target))) {
                double reach = Math.min(range, 2.5);
                double best = reach * reach;
                for (var body : player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(reach))) {
                    var delta = body.position().subtract(player.position());
                    double d = delta.lengthSqr();
                    if (d > best || delta.dot(sight.direction) <= .2 * Math.sqrt(d)
                            || !grabCandidate(player, body, reach) || !readyToGrab(player, body)) continue;
                    if (d < best || target == null || body.getId() < target.getId()) {
                        target = body;
                        best = d;
                    }
                }
            }
        }
        return target;
    }

    /** A delayed client packet during a tail must never act as a second E (release). */
    static void requestFollowUp(ServerPlayer player) {
        request(player,true,null);
    }

    private static boolean resumeGrab(ServerPlayer player,Session previous) {
        var press=previous.nextGrab.take(player.tickCount);
        if(press==null || ACTIVE.containsKey(player) || BlockThrowSystem.held(player)!=null) return false;
        request(player,true,press.target());
        var next=ACTIVE.get(player);
        if(next==null || next.victim!=press.target())return false;
        if(press.confirm() && ConsumeVisual.acquiring(next.stage)) confirmConsume(player);
        return true;
    }

    public static void request(ServerPlayer player) {request(player,false,null);}
    private static void request(ServerPlayer player,boolean queuedGrab,Mob requested) {
        if(com.codex.blacklight.power.BiomassSystem.active(player))return;
        var acquiring=ACTIVE.get(player);
        if(acquiring!=null && acquiring.committed()){
            if(!(acquiring.victim instanceof Mob))return;
            int elapsed=(int)ConsumeGrip.clock(acquiring.grip,player.tickCount-acquiring.started-Math.max(0,acquiring.landingDelay));
            if(GrabFollowUp.inWindow(elapsed,mobileAt(acquiring),acquiring.completionTick())){
                double range=(acquiring.form==PowerForm.WHIPFIST?WHIP_GRAB_RANGE:3)
                        +com.codex.blacklight.power.AssimilationSystem.grabBonus(player);
                var choice=grabTarget(player,range,true);
                acquiring.nextGrab.offer(choice instanceof Mob m ? m : null,player.tickCount);
                if(choice!=null)
                    player.displayClientMessage(Component.translatable("message.blacklight.followup_grab",choice.getDisplayName()),true);
                else player.displayClientMessage(Component.translatable("message.blacklight.consume_no_target"),true);
            }else player.displayClientMessage(Component.translatable("message.blacklight.grab_busy"),true);
            return;
        }
        if(queuedGrab && acquiring!=null)return;
        if(acquiring!=null&&ConsumeVisual.acquiring(acquiring.stage)){cancel(player);return;}
        if (acquiring != null && ConsumeVisual.holding(acquiring.stage)) {
            cancel(player);
            return;
        }
        var state = com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_STATE);
        if (!player.isAlive() || player.isSpectator() || !state.isInfected() || !state.isPrototypeMode()
                || ACTIVE.containsKey(player) || player.isPassenger()) return;
        var storyTarget = queuedGrab ? null : com.codex.blacklight.world.GreeneHost.aimedForGrab(player);
        if (storyTarget != null && !grabCandidate(player, storyTarget, 3)) return;
        if (storyTarget == null && state.getActivePower() == PowerForm.BACKSPINES) {
            if(!queuedGrab)QuillHarvest.recall(player);
            return;
        }
        if (com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.CLAW_COMBAT).action() != ClawCombatState.Action.IDLE
                || WeaponCombatSystem.busy(player)
                || com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.MOVEMENT_STATE).chargeTicks() > 0
                || com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.MOVEMENT_STATE).dashTicks() > 0
                || com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.MOVEMENT_STATE).wallTraversal().attached()) {
            message(player,"grab_busy");return;
        }
        var form = state.getActivePower();
        double range = (form == PowerForm.WHIPFIST ? WHIP_GRAB_RANGE : 3)+com.codex.blacklight.power.AssimilationSystem.grabBonus(player);
        // A lock supplies combat aim; it must not steal an explicit terrain grab.
        // A real creature intersecting the view ray before that block keeps grab priority.
        if(storyTarget==null&&!queuedGrab&&BlockThrowSystem.canUse(player)&&TerrainGrabSelection.targetsTerrain(player)){
            if(!TerrainGrabSelection.start(player))message(player,TerrainGrabSelection.failureMessage(player));
            return;
        }
        LivingEntity target = storyTarget;
        if (queuedGrab && requested != null) {
            // The next body was chosen on E. A death, dimension change or obstruction
            // must not retarget an already confirmed action onto a bystander.
            if (requested.level()!=player.level() || !grabCandidate(player,requested,range)) {
                player.displayClientMessage(Component.translatable("message.blacklight.consume_no_target"),true);
                return;
            }
            target=requested;
        }
        if (target == null) target=grabTarget(player,range,queuedGrab);
        if (target == null) {
            if(queuedGrab)return;
            if(BlockThrowSystem.canUse(player)){
                if(TerrainGrabSelection.start(player))return;
                message(player,TerrainGrabSelection.failureMessage(player));
            }else message(player,"consume_no_target");
            return;
        }
        if (!readyToGrab(player,target)) {
            weakenMessage(player, target, target instanceof Mob mobTarget && SpiderPhase.evolved(mobTarget) && inSpiderFight(player) ? "greene_grab_weaken" : "consume_weaken");
            return;
        }
        if(!canStartOrdinaryGrab(player)&&!ConsumeSequence.large(target)) {
            message(player,"grab_ground");return;
        }
        if (target instanceof BlacklightHunter hunter && !hunter.claim(player)) return;
        if (target instanceof com.codex.blacklight.entity.BlacklightSupremeHunter supreme && !supreme.claim(player)) return;
        // Check awareness before clearing the target/attack state for the claim.
        boolean stealth=!(target instanceof com.codex.blacklight.world.GreeneHost) && target instanceof Mob mobStealth && StealthConsume.canStart(player,mobStealth,form);
        ImpactControl.cancel(target);
        if(target instanceof com.codex.blacklight.entity.BlacklightCommonInfected civilian)civilian.cancelAttack();
        if(target instanceof com.codex.blacklight.entity.BlacklightMutant mutant)mutant.cancelAttack();
        if(target instanceof com.codex.blacklight.entity.EncounterMob encounter)encounter.cancelAttack();
        clearRecovery(player);
        Session session=new Session(target,player,form);ACTIVE.put(player,session);
        var travel=ModAttachments.getData(player,ModAttachments.MOVEMENT_STATE).wallInput();
        session.travelRequested=travel.forward()!=0||travel.sideways()!=0;
        if(target instanceof Mob mobTarget){mobTarget.getNavigation().stop();mobTarget.setTarget(null);}
        var selected=CombatTargeting.selectionFor(player,target);
        boolean pull=form==PowerForm.WHIPFIST&&player.distanceTo(target)>2.5
                &&(target instanceof BlacklightHunter||target.getBbWidth()*target.getBbWidth()*target.getBbHeight()>4)
                &&!ConsumeSequence.boss(target)&&(selected==null||!selected.regional());
        phase(player,session,pull?ConsumeVisual.WHIP_PULL:session.large?ConsumeVisual.MOUNT:ConsumeVisual.CAPTURE);session.lastPosition=player.position();
        com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.MOVEMENT_STATE).reset();
        com.codex.blacklight.registry.ModAttachments.setData(player,ModAttachments.CONSUMING, true);
        var direction = (session.large?ConsumeSequence.contact(target):target.position()).subtract(player.position());
        player.setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
        player.setYHeadRot(player.getYRot()); player.yBodyRot = player.getYRot();
        if(stealth){
            beginConsume(player,session,ConsumeVariant.chooseStealth(player.getRandom()));
            return;
        }
        if(!session.large){target.setYRot(player.getYRot()+180); target.setYHeadRot(target.getYRot()); target.yBodyRot=target.getYRot();}
        play(player,target instanceof com.codex.blacklight.world.GreeneHost?PlayerAction.GRAB_REACH:form==PowerForm.BLADE?PlayerAction.GRAB_BLADE:form==PowerForm.WHIPFIST?PlayerAction.GRAB_WHIP:PlayerAction.GRAB_REACH);
        if (form == PowerForm.WHIPFIST)
            com.codex.blacklight.registry.ModWeaponSounds.play(player, form, "swing", player.getEyePosition(), .52F, 1.16F);

    }

    @SubscribeEvent public static void tick(PlayerTickEvent event) {
        if (!com.codex.blacklight.registry.ModAttachments.available(event.player)) { if (event.player instanceof net.minecraft.server.level.ServerPlayer removed) cancel(removed); return; }
        if(event.phase != net.minecraftforge.event.TickEvent.Phase.END)return;
        if (!(event.player instanceof ServerPlayer player)) return;
        Session claimed=ACTIVE.get(player);
        if(claimed==null){
            tickPlayer(player);
        }else{
            try(var motion=ConsumeControl.motion(player,claimed.victim)) {tickPlayer(player);}
        }
        // New paired motion may move this same player before the old receiver settles.
        tickTails(player);
    }
    private static void tickPlayer(ServerPlayer player) {
        var body=ModAttachments.getData(player,ModAttachments.CONSUME_BODY_VISUAL);
        if(body.active() && (!player.isAlive() || !ModAttachments.getData(player,ModAttachments.PLAYER_STATE).isPrototypeMode()
                ||body.elapsed(player.level().getGameTime(),0)>ConsumeGiverEffect.tick(ConsumeGiverEffect.bodyEnd(body)))){
            ModAttachments.setData(player,ModAttachments.CONSUME_BODY_VISUAL,ConsumeVisual.EMPTY);
        }
        var residue = ModAttachments.getData(player,ModAttachments.CONSUME_RESIDUE_VISUAL);
        if (residue.active() && (!player.isAlive() || !ModAttachments.getData(player,ModAttachments.PLAYER_STATE).isPrototypeMode()
                || residue.elapsed(player.level().getGameTime(), 0) >= ConsumeGiverEffect.tick(ConsumeGiverEffect.residueEnd(residue)))) {
            ModAttachments.setData(player,ModAttachments.CONSUME_RESIDUE_VISUAL, ConsumeVisual.EMPTY);
        }
        var recovery=com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.CONSUME_RECOVERY);
        if(recovery.active() && (recovery.phaseProgress(player.level().getGameTime(),0)>=1
                ||!player.isAlive()||!com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_STATE).isPrototypeMode()
                ||com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.WEAPON_VISUAL).spec()!=null||ModAttachments.peekData(player, ModAttachments.CONSUMING)))clearRecovery(player);
        Session session = ACTIVE.get(player); if (session == null) return;
        LivingEntity target = session.victim();
        // Capture locks travel input, so drift here comes from outside: explosion lift, a launch,
        // another player's heavy hit. Pull the actor back before the reach check instead of dropping the grab.
        if(!session.large && session.stage==ConsumeVisual.CAPTURE && player.isAlive() && player.position().distanceToSqr(session.start)>1){
            // setPos moves the server body; teleportTo also corrects the owning client.
            player.setPos(session.start);player.teleportTo(session.start.x,session.start.y,session.start.z);
            player.setDeltaMovement(Vec3.ZERO);player.fallDistance=0;
        }
        if (!valid(player,session)) {
            cancel(player);return;
        }
        // Charging may begin before the grip closes. Its cue is independent of the particle cadence.
        if (session.chargeStart >= 0 && (session.stage == ConsumeVisual.CAPTURE || ConsumeVisual.carrying(session.stage))) {
            long now = player.level().getGameTime();
            if (now - session.chargeInput > 25) clearThrowCharge(player, session);
            else signalFullCharge(player, session, now);
        }
        // Publish the airborne entry once. The source float is a transition, not
        // a loop; both clients hold its final pose until landing or throwing.
        if(session.stage==ConsumeVisual.HOLD||session.stage==ConsumeVisual.AIR_HOLD){
            boolean airborne=AerialCarryMotion.airborne(player);
            if(airborne&&session.stage==ConsumeVisual.HOLD)phase(player,session,ConsumeVisual.AIR_HOLD);
            else if(!airborne&&session.stage==ConsumeVisual.AIR_HOLD)phase(player,session,ConsumeVisual.HOLD);
        }
        int elapsed=player.tickCount-session.started;
        if(ConsumeVisual.blocksTravel(session.stage))player.setDeltaMovement(0,player.getDeltaMovement().y,0);
        target.setDeltaMovement(Vec3.ZERO);
        if(session.stage==ConsumeVisual.GRAB_ATTACK){tickHeldAttack(player,session,elapsed);return;}
        if (session.form == PowerForm.WHIPFIST && elapsed == 14
                && (session.stage == ConsumeVisual.WHIP_PULL || session.stage == ConsumeVisual.CAPTURE)
                && player.hasLineOfSight(target)) {
            com.codex.blacklight.registry.ModWeaponSounds.play(player, session.form, "hit", target.getBoundingBox().getCenter(), .64F, .82F);
            com.codex.blacklight.forge.PacketDistributor.sendToPlayer(player,new com.codex.blacklight.network.PhysicalFeedbackPayload(
                    com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.WHIP_SNAP, 0.85F));
            emitStrikeBurst(player.serverLevel(), target.getBoundingBox().getCenter(), false);
        }
        if(session.stage==ConsumeVisual.WHIP_PULL){
            String branch=target instanceof BlacklightHunter?"hunter":"heavy";
            int limit=(int)Math.ceil(CombatMotion.whip(branch,"TimeEnd",5)*20)+14;
            if(elapsed>limit){cancel(player);return;}
            if(elapsed<14)return; // The extending arm must reach before hauling its owner.
            var delta=target.position().subtract(player.position());double distance=delta.horizontalDistance();
            float desired=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
            float yaw=CombatPursuit.turn(player.getYRot(),player.getYRot(),desired,(float)(CombatMotion.whip(branch,"FaceTargetMaxTurnRate",180)/20),180);
            player.setYRot(yaw);player.setYHeadRot(yaw);player.yBodyRot=yaw;
            double stop=Math.max(1.2,(target.getBbWidth()+player.getBbWidth())*.5+.1);
            if(distance<stop+.25&&Math.abs(delta.y)<Math.max(1,target.getBbHeight()*.5)){
                player.setDeltaMovement(Vec3.ZERO);player.hurtMarked=true;
                session.stuckTicks=0;
                com.codex.blacklight.forge.PacketDistributor.sendToPlayer(player,new com.codex.blacklight.network.PhysicalFeedbackPayload(
                        com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.SPRINT_COLLISION, session.large ? 0.95F : 0.72F));
                if(session.large)phase(player,session,ConsumeVisual.MOUNT);
                else phase(player,session,ConsumeVisual.CAPTURE,14);
                return;
            }
            if(player.horizontalCollision||player.position().distanceToSqr(session.lastPosition)<.0001)session.stuckTicks++;else session.stuckTicks=0;
            session.lastPosition=player.position();
            if(session.stuckTicks>=Math.ceil(CombatMotion.whip(branch,"MaxStuckTime",.5)*20)){cancel(player);return;}
            // The fixed source pull window must allow a clear, in-range hunter to be reached.
            // Seed just enough speed to close the remaining gap within that time budget.
            if(session.pullSpeed==0)session.pullSpeed=Math.max(0,distance-stop)/Math.max(1,limit-elapsed);
            session.pullSpeed=Math.min(CombatMotion.whip(branch,"Velocity",40)*.87/20,
                    session.pullSpeed+CombatMotion.whip(branch,"Acceleration",10)*.87/400);
            var horizontal=CombatMotion.chase(delta,stop,session.pullSpeed);
            // Bounded arc clears terrain; collision and LOS remain authoritative.
            double arc=Math.min(1.2,CombatMotion.whip(branch,"ParabolicConstant",.7)*Math.min(distance,4));
            player.setDeltaMovement(horizontal.x,com.codex.blacklight.util.MathCompat.clamp((delta.y+arc)*.2,-.5,.4),horizontal.z);player.fallDistance=0;player.hurtMarked=true;
            return;
        }
        if(session.large) {
            if(!mountTick(player,session,elapsed))return;
            finish(player,session);return;
        }
        if(session.stage==ConsumeVisual.CAPTURE) {
            if(session.form==PowerForm.BLADE) {
                // Approach with the shoulder before the thrust; do not tow the victim during anticipation.
                if(elapsed<6) {
                    var approach=target.position().subtract(anchor(player,target)).multiply(1,0,1);
                    if(approach.length()>.35)player.move(MoverType.SELF,approach.normalize().scale(Math.min(.16,approach.length()-.35)));
                } else carry(player,target,.38);
            } else if(session.form!=PowerForm.WHIPFIST||elapsed>=14) {
                double speed=.24;
                if(session.form==PowerForm.WHIPFIST) {
                    // Reach, wrap, then reel in. The maximum-range target must arrive
                    // before HOLD, including vertical displacement to the hand anchor.
                    int remaining=Math.max(1,ConsumeVisual.captureDuration(session.form)-elapsed);
                    speed=com.codex.blacklight.util.MathCompat.clamp(target.position().distanceTo(anchor(player,target))/remaining,.65,
                            CombatMotion.whip("extend","VelocityMin",45)*.87/20);
                }
                carry(player,target,speed);
            }
            boolean actionable=session.smallDirect && (session.consumeQueued || session.throwAim!=null
                    || session.chargeStart>=0 || session.travelRequested);
            if(elapsed>=ConsumeVisual.captureDuration(session.form) || actionable
                    && GrabInputTiming.gripClosed(session.form,elapsed,target.position().distanceToSqr(anchor(player,target)))) {
                if(target.position().distanceToSqr(anchor(player,target))>.36){cancel(player);return;}
                if (target instanceof com.codex.blacklight.world.GreeneHost host) {
                    escapeFromGrip(player, session, host);
                    return;
                }
                phase(player,session,ConsumeVisual.HOLD);
                com.codex.blacklight.forge.PacketDistributor.sendToPlayer(player,new com.codex.blacklight.network.PhysicalFeedbackPayload(
                        com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HIT, 0.52F));
                if(target instanceof Mob mobTarget && SpiderPhase.edible(mobTarget))FieldNotes.record(player, net.minecraft.network.chat.Component.translatable("message.blacklight.greene_grip_hint",net.minecraft.network.chat.Component.keybind("key.blacklight.disguise")));
                else if(!session.consumeQueued && session.throwAim==null)message(player,"grab_held");
                if(session.consumeQueued)consume(player);
                else if(session.throwAim != null)throwTarget(player);
            }
            return;
        }
        if(session.stage==ConsumeVisual.HOLD||session.stage==ConsumeVisual.AIR_HOLD) {
            if (session.chargeStart >= 0) {
                float aimYaw = com.codex.blacklight.movement.TraversalSteering.cameraYaw(player);
                player.setYRot(aimYaw); player.setYHeadRot(aimYaw); player.yBodyRot = aimYaw;
            }
            carry(player,target,3.2);
            if(session.chargeStart>=0){
                long now=player.level().getGameTime();
                if(player.level() instanceof net.minecraft.server.level.ServerLevel level&&(now-session.chargeStart)%4==0){
                    // Wind-up: the held body strains and bleeds a little more as the charge grows.
                    float f=chargeFraction((int)(now-session.chargeStart));var c=target.position().add(0,target.getBbHeight()*.5,0);
                    level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK,net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK.defaultBlockState()),c.x,c.y,c.z,2+(int)(6*f),.2,.2,.2,.05);
                }
            }
            double dropLimit = session.chargeStart >= 0 ? 2.25 : 1.0;
            if(target.position().distanceToSqr(anchor(player,target))>dropLimit){cancel(player);return;}
            return;
        }
        if(session.stage==ConsumeVisual.THROW||session.stage==ConsumeVisual.AIR_THROW) {
            boolean aerial=session.stage==ConsumeVisual.AIR_THROW;
            player.setYRot(session.facing);player.setYHeadRot(session.facing);player.yBodyRot=session.facing;
            carry(player,target,3.2);
            // A wall must not leave the body behind while the animation releases it remotely.
            if(aerial&&target.position().distanceToSqr(anchor(player,target))>1){cancel(player);return;}
            int releaseTick = aerial ? AerialCarryMotion.releaseTick() : (session.form == PowerForm.BLADE ? 6 : GrabThrowMotion.RELEASE_TICK);
            if(elapsed>=releaseTick) {
                if(aerial){
                    com.codex.blacklight.registry.ModAttachments.setData(player,ModAttachments.CONSUME_RECOVERY,com.codex.blacklight.registry.ModAttachments.getData(target,ModAttachments.CONSUME_VISUAL));
                }
                ACTIVE.remove(player);release(target);unlock(player);clearThrowCharge(player,session);
                if(aerial)play(player,PlayerAction.CLAW_IDLE);
                double minReleaseY = player.getY() + 0.45;
                if (target.getY() < minReleaseY) {
                    target.move(MoverType.SELF, new Vec3(0, minReleaseY - target.getY(), 0));
                }
                boolean muscle=session.form==PowerForm.MUSCLE_MASS;float charge=chargeFraction(session.throwCharge);
                double speed=target instanceof Mob ? BodyThrowMotion.speed(muscle,charge) : (muscle?2.3:1.55)*(1+.6*charge);
                float damage=(muscle?12:6)*(1+1.5F*charge);
                Vec3 launch = aimThrow(player,target,session.throwAim,speed,charge);
                if (target instanceof ServerPlayer thrownPlayer) {
                    MultiplayerRules.recordRegrabImmunity(thrownPlayer.getUUID(), player.level().getGameTime());
                    thrownPlayer.hurt(thrownPlayer.damageSources().thrown(thrownPlayer, player), damage * 0.5F);
                    thrownPlayer.setOnGround(false);
                    thrownPlayer.setDeltaMovement(launch);
                    thrownPlayer.hurtMarked = true;
                    BioBombSystem.onHostThrown(player, thrownPlayer);
                } else if (target instanceof Mob mobTarget) {
                    mobTarget.setOnGround(false);mobTarget.setDeltaMovement(launch);mobTarget.hurtMarked=true;
                    THROWN.put(mobTarget,new Thrown(player,BodyThrowMotion.LIFE,launch,damage,charge));
                    if(charge>=.9F&&player.level() instanceof net.minecraft.server.level.ServerLevel)
                        com.codex.blacklight.forge.PacketDistributor.sendToPlayer(player,new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HEAVY,1.2F));
                    com.codex.blacklight.registry.ModAttachments.setData(mobTarget,ModAttachments.CONSUME_VISUAL,new ConsumeVisual(player.getId(),player.level().getGameTime(),BodyThrowMotion.LIFE,session.form.ordinal(),ConsumeVisual.FLIGHT));
                    VISUAL_MOBS.add(mobTarget);
                    BioBombSystem.onHostThrown(player, mobTarget);
                    if(!BioBombSystem.isArmed(mobTarget)){
                        RagdollImpact.send(mobTarget,ImpactProfile.FALL,55,false,launch);
                    }
                }
                if (session.form == PowerForm.WHIPFIST)
                    com.codex.blacklight.registry.ModWeaponSounds.play(player, session.form, "swing", target.getBoundingBox().getCenter(), .58F, 1.28F);
                else com.codex.blacklight.registry.ModWeaponSounds.play(player, muscle?PowerForm.MUSCLE_MASS:PowerForm.NONE, "swing",
                        target.getBoundingBox().getCenter(), .60F+.23F*charge, .94F+.12F*charge);
            }
            return;
        }
        if(target instanceof BlacklightHunter hunter)hunter.setConsumeTicks(elapsed);
        if(ConsumeSequence.paired(session.form,false,session.variant)) {
            if(session.classicPair && (player.position().distanceToSqr(session.lastPosition)>4
                    || player.distanceToSqr(target)>16 || !hasGrabSight(player,target))){
                cancel(player);return;
            }
            player.setYRot(session.facing);player.setYHeadRot(session.facing);player.yBodyRot=session.facing;
            if(session.landingDelay<0){
                int gate=ConsumeVisual.groundGate(session.form.ordinal(),session.variant);
                if(elapsed>=gate){
                    pairedPlacement(player,session,gate);
                    float t=ConsumeSequence.motionProgress(session.form,gate/(float)session.duration(),session.duration(),false,session.variant);
                    var floor=ConsumePlacementTrack.landingContact(target,target.position(),session.facing,session.variant,t,player.getY());
                    if(floor.isPresent()){
                        double delta=floor.get().y-target.getY();
                        target.move(MoverType.SELF,new Vec3(0,Math.max(-.32,Math.min(.32,delta)),0));
                    }
                    if(floor.isEmpty() || Math.abs(target.getY()-floor.get().y)>.055){
                        if(elapsed-gate>=10)cancel(player);
                        return;
                    }
                    session.landingDelay=elapsed-gate;
                    var landed=ModAttachments.peekData(target,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY).landed(session.landingDelay);
                    ModAttachments.setData(target,ModAttachments.CONSUME_VISUAL,landed);
                    Vec3 at=floor.get();
                    TerrainImpactEffects.heldBodyFloor(target, 16);
                    com.codex.blacklight.forge.PacketDistributor.sendToPlayer(player,new com.codex.blacklight.network.PhysicalFeedbackPayload(
                            com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HEAVY_LANDING, 0.92F));
                    var landing=new com.codex.blacklight.network.ConsumeContactSoundPayload(target.getId(),player.getId(),
                            landed.started(),com.codex.blacklight.network.ConsumeContactSoundPayload.LANDING,"body_land",at);
                    for (ServerPlayer listener:player.serverLevel().players())
                        if(listener==player || listener.position().distanceToSqr(at)<32*32)com.codex.blacklight.forge.PacketDistributor.sendToPlayer(listener,landing);
                    return;
                }
            }
            elapsed=(int)ConsumeGrip.clock(session.grip,elapsed-Math.max(0,session.landingDelay));
            if(session.grip!=0 && (player.position().distanceToSqr(session.start)>4
                    || player.distanceToSqr(target)>12.25 || !hasGrabSight(player,target))){
                cancel(player);return;
            }
            pairedPlacement(player,session,elapsed);
            if(session.grip!=0 && !ConsumeGrip.inContact(player,target,session.grip,session.facing,elapsed/(float)session.duration())){
                if(++session.stuckTicks>=3||elapsed>=session.completionTick())cancel(player);
                return;
            }
            session.stuckTicks=0;
            triggerBodyWeave(player,session,elapsed);
            consumeEffects(player,session,elapsed);
            if(elapsed>=session.completionTick())finish(player,session);
            else if((session.travelRequested||session.nextGrab.pending(player.tickCount))&&elapsed>=mobileAt(session))startTail(player,session);
            return;
        }
        triggerBodyWeave(player,session,elapsed);
        // The body follows the strike, instead of sinking before the wind-up has finished.
        int impact=ConsumeVisual.impactTick(session.form);
        int settleStart=impact-(session.form==PowerForm.HAMMERFISTS?3:1);
        if(session.form==PowerForm.BLADE)carry(player,target,.38);
        if(session.form!=PowerForm.BLADE && elapsed>=settleStart && elapsed<=impact+5) {
            Vec3 delta=player.position().subtract(target.position()).multiply(1,0,1);
            if(delta.length()>1.05)target.move(MoverType.SELF,delta.normalize().scale(Math.min(.18,delta.length()-1.05)));
            double drop=Math.min(session.form==PowerForm.HAMMERFISTS?.32:.16,Math.max(0,target.getY()-player.getY()));
            target.move(MoverType.SELF,new Vec3(0,-drop,0));
        }
        consumeEffects(player,session,elapsed);
        if (session.form() == PowerForm.HAMMERFISTS && elapsed == impact) {
            TerrainImpactEffects.heldBodyFloor(target, 26);
        }
        // Range and sight were checked when committing; scene motion cannot cancel absorption.
        if(elapsed>=session.completionTick())finish(player,session);
        else if((session.travelRequested||session.nextGrab.pending(player.tickCount))&&elapsed>=mobileAt(session))startTail(player,session);
    }
    private static void triggerBodyWeave(ServerPlayer player,Session session,int elapsed){
        if (!session.fractureSound && session.stage == ConsumeVisual.HUNTER_CONSUME
                && elapsed >= 30 && elapsed < HunterConsume.COMPLETE_TICKS
                && !(session.victim instanceof net.minecraft.world.entity.player.Player)
                && HeavyConsume.braced(session.victim)
                && elapsed >= HeavyConsumeMove.byId(session.variant).separationTick()) {
            session.fractureSound = true;
            var point = HeavyConsume.impact(session.victim, session.facing);
            ConsumeSounds.phase(player,"tear",point,.74F,.93F);
        }
        if (!session.absorbSound && elapsed>=session.returnSoundTick) {
            session.absorbSound=true;
            ConsumeSounds.phase(player,session.sound("absorb"),ConsumeSequence.contact(session.victim),1F,1F);
        }
        if (session.bodyWeaveStarted || !session.smallDirect && session.grip==0) return;
        var scene = ModAttachments.getData(session.victim,ModAttachments.CONSUME_VISUAL);
        float start = ConsumeGiverEffect.exteriorStart(scene);
        if (!Float.isFinite(start) || elapsed < ConsumeGiverEffect.tick(start)) return;
        session.bodyWeaveStarted = true;
        publishCoat(player, scene);
    }
    private static void publishCoat(ServerPlayer player,ConsumeVisual scene){
        var current=ModAttachments.getData(player,ModAttachments.CONSUME_BODY_VISUAL);
        // A slower receiver from a chain must never replace its successor on the player.
        if(current.active() && current.started()>=scene.started())return;
        ConsumeSounds.phase(player,"weave",player.position().add(0,player.getBbHeight()*.7,0),.54F,1F);
        ModAttachments.setData(player,ModAttachments.CONSUME_BODY_VISUAL,scene);
    }
    // Horizontal motion in the paired scene can clear the vanilla ground flag for a tick.
    // Only accept an actual supporting block just under the feet, never the captive or a wall.
    private static boolean grappleSupported(ServerPlayer player) {
        if (player.onGround()) return true;
        if (player.isInWaterOrBubble() || player.isInLava() || Math.abs(player.getDeltaMovement().y) > .1) return false;
        var box = player.getBoundingBox();
        var contact = new net.minecraft.world.phys.AABB(box.minX + .01, box.minY - .0625, box.minZ + .01,
                box.maxX - .01, box.minY, box.maxZ - .01);
        return player.level().getBlockCollisions(player, contact).iterator().hasNext();
    }

    private static void tickHeldAttack(ServerPlayer player,Session session,int elapsed){
        var target=session.victim;
        if(!grappleSupported(player)||player.position().distanceToSqr(session.start)>9){cancel(player);return;}
        var visual=com.codex.blacklight.registry.ModAttachments.getData(target,ModAttachments.CONSUME_VISUAL);
        float t=HeldSlamMotion.progress(visual,player.level().getGameTime(),0);
        Vec3 actorGoal=HeldSlamMotion.actor(session.start,session.facing,t);
        Vec3 delta=actorGoal.subtract(player.position());
        player.move(MoverType.SELF,delta.length()>.6?delta.normalize().scale(.6):delta);
        player.setDeltaMovement(Vec3.ZERO);player.fallDistance=0;
        player.setYRot(session.facing);player.setYHeadRot(session.facing);player.yBodyRot=session.facing;
        if(delta.lengthSqr()>.000001)player.connection.teleport(player.getX(),player.getY(),player.getZ(),session.facing,player.getXRot());
        Vec3 goal=ConsumePlacementTrack.pairedGoal(HeldSlamMotion.victim(session.start,session.facing,target,t),player.position(),actorGoal);
        Vec3 travel=goal.subtract(target.position());
        target.move(MoverType.SELF,travel.length()>1.25?travel.normalize().scale(1.25):travel);
        target.setDeltaMovement(Vec3.ZERO);target.fallDistance=0;
        target.setYRot(session.facing);target.setYHeadRot(session.facing);target.yBodyRot=session.facing;
        // A wall must not create a remote hit at an unreachable authored position.
        if(goal.distanceToSqr(target.position())>1.5*1.5){cancel(player);return;}
        if(elapsed<HeldSlamMotion.IMPACT_TICK)return;
        // Detach first: damage/death callbacks may otherwise re-enter and cancel this scene.
        ACTIVE.remove(player);clearThrowCharge(player,session);
        com.codex.blacklight.registry.ModAttachments.setData(player,ModAttachments.CONSUME_RECOVERY,visual);
        release(target);unlock(player);play(player,PlayerAction.CLAW_IDLE);
        Vec3 center=target.position();float damage=session.form==PowerForm.MUSCLE_MASS?18:10;
        if(com.codex.blacklight.compat.ParasiteSupremacy.hurt(target,target.damageSources().playerAttack(player),damage)){
            if(target.isAlive())ImpactControl.begin(target,new ImpactProfile(HitReaction.DOWN,ImpactProfile.DOWN,32,0,0,true),session.facing);
            RagdollImpact.send(target,ImpactProfile.FALL,45,false,new Vec3(0,-.25,0));
        }
        // Small, server-selected splash. The held body is explicitly excluded.
        for(var other:player.serverLevel().getEntitiesOfClass(LivingEntity.class,target.getBoundingBox().inflate(2,.65,2),
                e->e!=target&&e!=player&&CombatTargeting.damageable(player,e))){
            if(other.position().distanceToSqr(center)>4||!CombatTargeting.visible(player,other))continue;
            if(com.codex.blacklight.compat.ParasiteSupremacy.hurt(other,other.damageSources().playerAttack(player),damage*.35F))
                WeaponImpact.contact(player,other,ImpactTier.HEAVY,false,com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HEAVY);
        }
        TerrainImpactEffects.heldBodyFloor(target, 18);
        com.codex.blacklight.forge.PacketDistributor.sendToPlayer(player,new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HEAVY,.7F));
    }
    private static boolean mountTick(ServerPlayer player,Session session,int elapsed) {
        LivingEntity target=session.victim;
        boolean fixedFacing=ConsumeSequence.bruteMount(target);
        if(fixedFacing)ConsumeSequence.mountFacing(target,session.facing);
        if (target instanceof BlacklightHunter) {
            float turn = net.minecraft.util.Mth.wrapDegrees(session.facing + 180F - target.yBodyRot);
            ConsumeSequence.mountFacing(target, target.yBodyRot + net.minecraft.util.Mth.clamp(turn, -36F, 36F));
        }
        var visual=ModAttachments.peekData(target, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
        long now = session.stage == ConsumeVisual.HUNTER_CONSUME ? visual.started() + elapsed : player.level().getGameTime();
        Vec3 goal=HeavyConsume.goal(player,target,visual,now);
        Vec3 delta=goal.subtract(player.position());
        if(delta.lengthSqr()>196){cancel(player);return false;}
        // Collision-aware ascent, never teleport through blocks or tow a giant to the hand.
        Vec3 before=player.position();
        double speed=session.stage==ConsumeVisual.MOUNT?.48:.65;
        player.move(MoverType.SELF,delta.length()>speed?delta.normalize().scale(speed):delta);
        player.fallDistance=0;player.setDeltaMovement(Vec3.ZERO);
        Vec3 facing=ConsumeSequence.contact(target).subtract(player.position());
        float yaw=HeavyConsume.grounded(target)||(fixedFacing&&session.stage!=ConsumeVisual.MOUNT)?session.facing:(float)Math.toDegrees(Math.atan2(-facing.x,facing.z));
        player.setYRot(yaw);player.setYHeadRot(yaw);player.yBodyRot=yaw;
        // A server-owned attachment must also place the controlling client, not only observers.
        player.connection.teleport(player.getX(),player.getY(),player.getZ(),yaw,player.getXRot());
        if(!session.committed() && goal.distanceToSqr(player.position())>.25) {
            if(player.position().distanceToSqr(before)<.0001)session.stuckTicks++;else session.stuckTicks=0;
            if(session.stuckTicks>10||session.stage==ConsumeVisual.MOUNT&&elapsed>60)cancel(player);
            return false;
        }
        session.stuckTicks=0;
        if(session.stage==ConsumeVisual.MOUNT) {
            phase(player,session,ConsumeVisual.MOUNT_HOLD);message(player,HeavyConsume.grounded(target)?"grab_held":"grab_mounted");
            com.codex.blacklight.forge.PacketDistributor.sendToPlayer(player,new com.codex.blacklight.network.PhysicalFeedbackPayload(
                    com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HEAVY_LANDING, 0.72F));
            if(session.consumeQueued)consume(player);
            return false;
        }
        if(session.stage==ConsumeVisual.MOUNT_HOLD)return false;
        consumeEffects(player,session,elapsed);
        triggerBodyWeave(player,session,elapsed);
        return elapsed>=session.completionTick();
    }
    private static void pairedPlacement(ServerPlayer player,Session session,int elapsed) {
        LivingEntity target=session.victim;
        float t=ConsumeSequence.motionProgress(session.form,elapsed/(float)session.duration(),session.duration(),false,session.variant);
        Vec3 actorGoal=session.grip==0?ConsumePlacementTrack.actorAnchor(session.start,session.facing,session.form,t,false,session.variant):session.start;
        Vec3 before=player.position(),actorDelta=actorGoal.subtract(before);
        player.move(MoverType.SELF,actorDelta.length()>.8?actorDelta.normalize().scale(.8):actorDelta);
        player.fallDistance=0;player.setDeltaMovement(Vec3.ZERO);
        if(before.distanceToSqr(player.position())>.000001)player.connection.teleport(player.getX(),player.getY(),player.getZ(),session.facing,player.getXRot());
        if(session.classicPair)session.lastPosition=player.position();
        Vec3 goal=session.grip!=0?ConsumeGrip.anchor(session.start,session.facing,target.getBbWidth(),target.getBbHeight(),session.grip,elapsed/(float)session.duration())
                :ConsumePlacementTrack.anchor(session.start,session.facing,target,session.form,t,session.variant).orElse(session.consumeTargetStart==null?target.position():session.consumeTargetStart);
        goal=ConsumePlacementTrack.pairedGoal(goal,player.position(),actorGoal);
        int gate=ConsumeVisual.groundGate(session.form.ordinal(),session.variant);
        if(gate>=0 && elapsed>=gate){
            var surface=ConsumePlacementTrack.landingSurface(target,goal,session.facing,session.variant,t,player.getY());
            if(surface.isPresent())goal=new Vec3(goal.x,surface.getAsDouble(),goal.z);
        }
        Vec3 delta=goal.subtract(target.position());
        target.move(MoverType.SELF,delta.length()>1.25?delta.normalize().scale(1.25):delta);
        target.setDeltaMovement(Vec3.ZERO);target.fallDistance=0;
        float receiverFacing=session.grip==0?session.facing:session.facing+ConsumeGrip.turn(session.grip,elapsed/(float)session.duration());
        target.setYRot(receiverFacing);target.setYHeadRot(receiverFacing);target.yBodyRot=receiverFacing;
        if (target instanceof ServerPlayer sp && delta.lengthSqr() > 0.0001D) {
            sp.connection.teleport(sp.getX(), sp.getY(), sp.getZ(), sp.getYRot(), sp.getXRot());
        }
        if(!session.releaseLogged&&t>=ConsumePlacementTrack.gripEnd(session.form)){
            session.releaseLogged=true;
            com.codex.blacklight.BlacklightNeoMod.LOGGER.info("Consume receiver released: form={} target={} actorDisplacement={} receiverDisplacement={}",session.form,target.getType(),player.position().subtract(session.start),target.position().subtract(session.consumeTargetStart));
        }
    }
    private static void consumeEffects(ServerPlayer player,Session session,int elapsed) {
        float t=elapsed/(float)session.duration();
        PowerForm animationForm=session.animationForm();
        // Hunter camera-shake cue is at 1.2 s; sound/particles are Minecraft equivalents.
        int contact=session.stage==ConsumeVisual.HUNTER_CONSUME?24:Math.round(session.duration()*ConsumeSequence.contact(animationForm,session.large))-1;
        var receiverScene=ConsumeReceiverScene.profile(animationForm,session.large,session.variant);
        Vec3 point=session.large && HeavyConsume.braced(session.victim)
                ?HeavyConsume.impact(session.victim,session.facing):ConsumeSequence.contact(session.victim);
        if(!session.large && !ConsumeSequence.paired(session.form,false,session.variant)){
            receiverScene=null;
            contact=ConsumeVisual.impactTick(session.form);
        } else if (receiverScene == null && !session.large && animationForm == PowerForm.BLADE)
            contact = Math.round(20 * ConsumeSequence.splitSeconds(animationForm, false, session.variant));
        var scene=ModAttachments.getData(session.victim,ModAttachments.CONSUME_VISUAL);
        int ordinal = session.contactDamage.strike(player, session.victim, receiverScene, contact, elapsed, scene);
        boolean pair = session.stage == ConsumeVisual.HUNTER_CONSUME;
        if (ordinal >= 0) {
            Vec3 shockCenter = point;
            if (pair && scene.heavyMove() != HeavyConsumeMove.ORIGINAL) {
                point = HeavyConsume.impact(session.victim, session.facing);
            } else if (pair) {
                var sockets = HunterConsume.sockets(player, session.victim, session.facing, elapsed / 20F, 1F);
                if (sockets != null) point = sockets.wrist();
            }
            String sound=ConsumeImpactKind.forContact(scene,ordinal);
            if (!session.large && ConsumeSequence.paired(animationForm,false,session.variant)){
                var socket=ConsumePlacementTrack.impactSocket(player,scene,0);
                if(socket!=null && socket.distanceToSqr(session.victim.position())<9)point=socket;
            }
            var audio=new com.codex.blacklight.network.ConsumeContactSoundPayload(session.victim.getId(),player.getId(),
                    scene.started(),ordinal,sound,point);
            for (ServerPlayer listener:player.serverLevel().players())
                if(listener==player || listener.position().distanceToSqr(point)<32*32)com.codex.blacklight.forge.PacketDistributor.sendToPlayer(listener,audio);
            var strikeFx=strikeFeedback(animationForm,session.large,session.stage,session.variant,ordinal);
            if(strikeFx!=null)com.codex.blacklight.forge.PacketDistributor.sendToPlayer(player,strikeFx);
            boolean heavyBlow=session.large||animationForm==PowerForm.HAMMERFISTS||session.variant==ConsumeVariant.HEAD_STOMP
                    ||(session.variant==ConsumeVariant.BEATDOWN&&ordinal>=4);
            if(heavyBlow){
                // Paired hits already spray from the skinned wound on the client.
                // A second cloud at eye height obscures both hands at close range.
                if (!pair) emitStrikeBurst(player.serverLevel(),point,session.large);
                double weight = session.large ? InjuryRules.impactFactor(session.victim.getBbWidth(),
                            session.victim.getBbHeight(), session.victim.getDeltaMovement().length()) : 1;
                    boolean groundedStrike = !session.hunterPair() || ordinal > 0 && switch (HeavyConsumeMove.byId(session.variant)) {
                        case PRESS, VAULT, CRUSH -> true;
                        default -> false;
                    };
                    if (groundedStrike) TerrainImpactEffects.heldBodyFloor(session.victim,
                            (int)Math.round((session.large && ordinal >= 2 ? 26 : session.large ? 18 : 12) * weight));
                staggerNearbyHostiles(player, session.victim, shockCenter,
                            session.large ? Math.min(6.0, (ordinal >= 2 ? 5.2 : 4.0) * Math.sqrt(weight)) : 2.6,
                            session.large ? (ordinal >= 2 ? .58 : .44) * weight : .28);
            }
        }
        // The paired skin and tendrils already travel from the grip to the chest.
        if(!pair && ConsumeSequence.mountedStage(session.stage)
                && (receiverScene!=null ? elapsed>=receiverScene.effectSeconds()*20 : t>.55F) && elapsed%2==0) {
            Vec3 chest=player.position().add(0,1.1,0),toward=chest.subtract(point);
            for(int i=0;i<6;i++) {
                double frac=((elapsed%10)+i*1.6)/10.0;
                Vec3 p=point.add(toward.scale(frac)).add(0,Math.sin(frac*Math.PI)*.25,0);
                boolean crimson=(i&1)==0;
                player.serverLevel().sendParticles(new net.minecraft.core.particles.DustParticleOptions(
                        new org.joml.Vector3f(crimson?.48F:.12F,crimson?.03F:.02F,crimson?.04F:.04F),crimson?1.35F:1.10F),
                        p.x,p.y,p.z,1,.04,.04,.04,0);
            }
        }
    }
    private static com.codex.blacklight.network.PhysicalFeedbackPayload strikeFeedback(PowerForm form,boolean large,int stage,int variant,int ordinal) {
        if (stage == ConsumeVisual.HUNTER_CONSUME) {
            PowerForm weapon = HeavyConsumeMove.byId(variant).weapon();
            if (weapon != PowerForm.NONE) return strikeFeedback(weapon, true, ConsumeVisual.MOUNT_CONSUME, 0, ordinal);
        }
        if (stage == ConsumeVisual.HUNTER_CONSUME)
            return new com.codex.blacklight.network.PhysicalFeedbackPayload(
                    ordinal == 0 ? com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HEAVY
                            : com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.BOSS_BREAK,
                    ordinal == 0 ? 1.22F : 1.60F);
        if (large) {
            if (ordinal == 0) {
                return switch (form) {
                    case HAMMERFISTS -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HAMMER_IMPACT, 1.15F);
                    case BLADE -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.BLADE_CUT, 1.05F);
                    case CLAWS -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HIT, 1.05F);
                    case WHIPFIST -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.WHIP_SNAP, 1.05F);
                    case MUSCLE_MASS -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.MUSCLE_IMPACT, 1.10F);
                    default -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HEAVY, 1.05F);
                };
            }
            if (ordinal == 1) {
                return switch (form) {
                    case HAMMERFISTS -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HAMMER_SLAM, 1.48F);
                    case BLADE -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.BLADE_RETURN, 1.42F);
                    case CLAWS -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_RETURN, 1.38F);
                    case WHIPFIST -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.WHIP_RETURN_SNAP, 1.32F);
                    case MUSCLE_MASS -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.MUSCLE_IMPACT, 1.45F);
                    default -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.BOSS_STRIKE, 1.38F);
                };
            }
            return new com.codex.blacklight.network.PhysicalFeedbackPayload(
                    (form == PowerForm.HAMMERFISTS || form == PowerForm.MUSCLE_MASS)
                            ? com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HAMMER_SLAM
                            : com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.BOSS_BREAK,
                    (form == PowerForm.HAMMERFISTS || form == PowerForm.MUSCLE_MASS) ? 1.65F : 1.58F);
        }
        if (ConsumeVariant.stealth(form, variant))
            return new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HIT, 0.62F);
        return switch (form) {
            case HAMMERFISTS -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HAMMER_SLAM, 1.30F);
            case BLADE -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.BLADE_HEAVY, 1.15F);
            case CLAWS -> new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HEAVY, 1.12F);
            case WHIPFIST -> {
                if (variant == ConsumeVariant.CLASSIC)
                    yield new com.codex.blacklight.network.PhysicalFeedbackPayload(
                            ordinal == 0 ? com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.WHIP_SNAP
                                    : com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.WHIP_RETURN_SNAP,
                            ordinal == 0 ? 0.95F : 1.32F);
                yield new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.WHIP_SNAP, 1.08F);
            }
            case MUSCLE_MASS -> {
                if (variant == ConsumeVariant.CLASSIC)
                    yield new com.codex.blacklight.network.PhysicalFeedbackPayload(
                            ordinal == 0 ? com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HIT
                                    : com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HAMMER_SLAM,
                            ordinal == 0 ? 0.85F : 1.35F);
                yield new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.MUSCLE_IMPACT, 1.18F);
            }
            default -> {
                if (variant == ConsumeVariant.BEATDOWN)
                    yield new com.codex.blacklight.network.PhysicalFeedbackPayload(
                            ordinal >= 4 ? com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HAMMER_SLAM
                                    : (ordinal % 2 == 0 ? com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HIT
                                            : com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_RETURN),
                            ordinal >= 4 ? 1.35F : (ordinal % 2 == 0 ? 0.78F : 0.88F));
                if (variant == ConsumeVariant.HEAD_STOMP)
                    yield new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HAMMER_SLAM, 1.30F);
                if (variant == ConsumeVariant.KNEE_HEAD)
                    yield new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.MUSCLE_IMPACT, 0.98F);
                yield new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HEAVY, 1.00F);
            }
        };
    }
    private static void emitStrikeBurst(ServerLevel level,Vec3 point,boolean large) {
        int crimsonCount=large?12:7,darkCount=large?6:3;
        level.sendParticles(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.58F,.04F,.05F),large?1.65F:1.25F),
                point.x,point.y,point.z,crimsonCount,.35,.28,.35,.04);
        level.sendParticles(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.10F,.02F,.03F),large?1.40F:1.05F),
                point.x,point.y,point.z,darkCount,.28,.22,.28,.03);
    }
    private static void staggerNearbyHostiles(ServerPlayer player,LivingEntity victim,Vec3 center,double radius,double force) {
        var box=new net.minecraft.world.phys.AABB(center,center).inflate(radius);
        for(var other:player.serverLevel().getEntitiesOfClass(LivingEntity.class,box)){
            if(other==victim||!CombatTargeting.damageable(player,other)||grappleProtected(other))continue;
            Vec3 away=other.position().subtract(center);
            double distSq=away.horizontalDistanceSqr();
            if(distSq>radius*radius)continue;
            Vec3 dir=distSq<1e-5?Vec3.directionFromRotation(0,player.getYRot()):new Vec3(away.x,0,away.z).normalize();
            double scale=1.0-Math.sqrt(distSq)/(radius*1.25);
            other.push(dir.x*force*scale,0.14*scale,dir.z*force*scale);
            other.hurtMarked=true;
        }
    }
    private static void finish(ServerPlayer player,Session session) {
        LivingEntity target=session.victim;
        var identity = target instanceof ServerPlayer vp
                ? com.codex.blacklight.disguise.DisguiseIdentity.capturePlayer(vp, com.codex.blacklight.config.MultiplayerConfig.pvpDisguiseReplaceNameTag())
                : target instanceof Mob mobTarget
                        ? com.codex.blacklight.disguise.DisguiseIdentity.capture(mobTarget)
                        : com.codex.blacklight.disguise.DisguiseIdentity.EMPTY;
        com.codex.blacklight.BlacklightNeoMod.LOGGER.info("Consume scene finished: form={} target={} large={} elapsed={}",session.form,target.getType(),session.large,player.tickCount-session.started);
        // Release before death callbacks; rewards are only paid once after successful completion.
        boolean paired=session.stage!=ConsumeVisual.MOBILE_CONSUME;
        if(paired){
            ACTIVE.remove(player,session);
            var recovery=ModAttachments.getData(target,ModAttachments.CONSUME_VISUAL);
            ModAttachments.setData(player,ModAttachments.CONSUME_RECOVERY,recovery);
            unlock(player);
        }
        var settledScene = ModAttachments.getData(target,ModAttachments.CONSUME_VISUAL);
        release(target);
        com.codex.blacklight.power.PlayerAssimilationSurgeSystem.PendingConsume pendingPvp =
                target instanceof ServerPlayer victimPlayer
                        ? com.codex.blacklight.power.PlayerAssimilationSurgeSystem.preDeductVictimEp(player, victimPlayer)
                        : null;
        boolean defeated=false;
        try{
            defeated=defeatForConsume(player,target);
        }finally{
            if (!defeated && target instanceof ServerPlayer victimPlayer)
                com.codex.blacklight.power.PlayerAssimilationSurgeSystem.cancelPlayerConsume(player, victimPlayer, pendingPvp);
        }
        if(!defeated){
            if(paired)clearRecovery(player);
            message(player,"consume_cancelled");return;
        }
        boolean continuing=paired && session.nextGrab.pending(player.tickCount);
        if(paired && !continuing)play(player,PlayerAction.CLAW_IDLE);
        if (target instanceof ServerPlayer victimPlayer) {
            var outcome = com.codex.blacklight.power.PlayerAssimilationSurgeSystem.settlePlayerConsume(player, victimPlayer, pendingPvp);
            com.codex.blacklight.forge.PacketDistributor.sendToPlayer(player, new com.codex.blacklight.network.PhysicalFeedbackPayload(
                    com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CHARGE_SURGE, 0.95F));
            Vec3 absorbCenter = player.position().add(0, 1.1, 0);
            player.serverLevel().sendParticles(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.75F, .12F, .08F), 1.45F),
                    absorbCenter.x, absorbCenter.y, absorbCenter.z, 18, .45, .45, .45, .04);
            if (com.codex.blacklight.config.MultiplayerConfig.pvpPlayerDisguiseEnabled()) {
                com.codex.blacklight.disguise.DisguiseSystem.activateCapturedPlayerDisguise(player, identity, com.codex.blacklight.config.MultiplayerConfig.pvpConsumeAutoDisguise());
            }
            ConsumeSounds.phase(player, session.sound("finish"), player.position().add(0, 1, 0), .96F, 1F);
            FieldNotes.record(player, Component.translatable(outcome.sameTargetCooldown()
                            ? "message.blacklight.pvp_consume_cooldown" : "message.blacklight.pvp_consume_complete",
                    outcome.stolenEp(), outcome.victimLostEp(), outcome.grantedEp(), outcome.biomass(), outcome.durationTicks() / 20));
            FieldNotes.record(victimPlayer, Component.translatable("message.blacklight.pvp_consume_victim",
                    player.getDisplayName(), outcome.victimLostEp()));
            return;
        }
        if(!(target instanceof Mob mobTarget) || !com.codex.blacklight.power.AssimilationSystem.settle(player,mobTarget,session.reward,true)){
            if(continuing)play(player,PlayerAction.CLAW_IDLE);
            return;
        }
        com.codex.blacklight.forge.PacketDistributor.sendToPlayer(player,new com.codex.blacklight.network.PhysicalFeedbackPayload(
                session.large?com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.BOSS_BREAK:com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CHARGE_SURGE,
                session.large?1.35F:0.68F));
        if(session.large){
            TerrainImpactEffects.heldBodyFloor(mobTarget,28);
            staggerNearbyHostiles(player,mobTarget,mobTarget.position(),5.6,0.62);
        }
        Vec3 absorbCenter=player.position().add(0,1.1,0);
        boolean pairedGrip = session.stage == ConsumeVisual.HUNTER_CONSUME;
        int burstCount=pairedGrip ? 6 : session.large ? 24 : 10;
        double spread = pairedGrip ? .16 : .45;
        float dustSize = pairedGrip ? .74F : session.large ? 1.6F : 1.15F;
        player.serverLevel().sendParticles(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.55F,.03F,.04F), dustSize),
                absorbCenter.x,absorbCenter.y,absorbCenter.z,burstCount,spread,spread,spread,.04);
        GoddessBrood.settled(player,mobTarget);
        if (session.smallDirect && Float.isFinite(ConsumeGiverEffect.exteriorStart(settledScene))
                && settledScene.started() >= ModAttachments.getData(player,ModAttachments.CONSUME_RESIDUE_VISUAL).started()) {
            ModAttachments.setData(player,ModAttachments.CONSUME_RESIDUE_VISUAL, settledScene);
        }
        assimilated(player,mobTarget,identity,session.reward,session.sound("finish"));
        if(continuing && !resumeGrab(player,session))play(player,PlayerAction.CLAW_IDLE);
    }

    private static void assimilated(ServerPlayer player,Mob mobTarget,com.codex.blacklight.disguise.DisguiseIdentity identity,
                                    com.codex.blacklight.power.AssimilationSystem.Yield reward,String sound) {
        com.codex.blacklight.city.MilitaryCampaignSystem.consumed(player,mobTarget);
        com.codex.blacklight.disguise.DisguiseSystem.consumed(player,mobTarget);
        com.codex.blacklight.disguise.DisguiseSystem.captured(player,identity);
        com.codex.blacklight.apex.ApexVirusEngine.awardEvolutionProgress(player, mobTarget, true);
        if(sound!=null)ConsumeSounds.phase(player,sound,player.position().add(0,1,0),.96F,1F);
        FieldNotes.record(player, Component.translatable("message.blacklight.consume_complete", reward.healing()*com.codex.blacklight.power.CombatScale.units(player), reward.biomass(), reward.ep()));
    }

    /** Boarding owns both roots. Only its locked operator is exempt from the ordinary passenger check. */
    public static boolean boardingTarget(com.codex.blacklight.entity.MilitarySoldier soldier) {
        return eligibleBody(soldier,true) && !ConsumeControl.protectedEntity(soldier)
                && com.codex.blacklight.power.BiomassSystem.claimant(soldier)==null
                && !com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(soldier);
    }

    /** Called on the server after checking the other crew's exits and before granting a seat. */
    public static boolean finishBoarding(ServerPlayer player,com.codex.blacklight.entity.MilitarySoldier soldier,
                                         com.codex.blacklight.military.vehicle.VehicleBoarding b) {
        var host=player.getVehicle();
        if(host==null || host!=soldier.getVehicle() || host.isRemoved() || host.level()!=player.serverLevel()
                || b==null || !b.absorbs() || b.departing() || !b.actor(player.getUUID()) || !b.driver(soldier.getUUID())
                || b.tick(host.level().getGameTime())<b.extract() || !boardingTarget(soldier)
                || !com.codex.blacklight.military.vehicle.VehicleHijackSystem.hijackEligible(player,true))return false;
        if(host instanceof com.codex.blacklight.entity.MilitaryVehicle tank) {
            if(!b.tank() || tank.boarding()!=b || tank.health()<=0 || tank.playerOwner()!=null
                    || tank.occupant(com.codex.blacklight.military.vehicle.VehicleDefinition.Job.DRIVER)!=soldier)return false;
        } else if(host instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft) {
            if(!b.air() || craft.pilot().hijack().boarding()!=b || craft.health()<=0 || craft.pilot().owned()
                    || craft.pilot().occupant(0)!=soldier && craft.pilot().occupant(1)!=soldier)return false;
        } else return false;
        var identity=com.codex.blacklight.disguise.DisguiseIdentity.capture(soldier);
        var reward=com.codex.blacklight.power.AssimilationSystem.quote(player,soldier);
        if(!defeatForConsume(player,soldier) || !com.codex.blacklight.power.AssimilationSystem.settle(player,soldier,reward,true))return false;
        assimilated(player,soldier,identity,reward,b.tank()?null:"finish");
        if(b.tank()){
            var at=com.codex.blacklight.military.vehicle.BoardingContact.world(host,b.seat()).add(0,.66,0);
            player.serverLevel().playSound(null,at.x,at.y,at.z,
                    com.codex.blacklight.military.vehicle.VehicleSounds.event("turret_inside"),
                    net.minecraft.sounds.SoundSource.PLAYERS,1.16F,1F);
        }
        return true;
    }
    /** Run the death callback while the absorber and the type of execution are still known. */
    public static boolean executeConsumption(ServerPlayer player, Mob target, float damage) {
        if(isGreeneShell(target) || target instanceof com.codex.blacklight.world.GreeneHost)return false;
        var source = target.damageSources().playerAttack(player);
        target.invulnerableTime = 0;
        return ConsumeLastChance.execute(target, () -> {
            if (target instanceof com.codex.blacklight.entity.BlacklightSupremeHunter supreme)
                return supreme.finishConsumption(player, source, damage);
            if (target instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon)
                return dragon.hurt(dragon.head, source, damage);
            return com.codex.blacklight.compat.ParasiteSupremacy.hurt(target, source, damage);
        });
    }

    static boolean defeatForConsume(ServerPlayer player,LivingEntity rawTarget) {
        if (rawTarget instanceof ServerPlayer victim) {
            MultiplayerRules.recordRegrabImmunity(victim.getUUID(), victim.level().getGameTime());
            if (com.codex.blacklight.config.MultiplayerConfig.pvpConsumeLethal()) {
                victim.invulnerableTime = 0;
                float lethalDamage = Math.max(1000.0F, victim.getMaxHealth() * 20.0F + victim.getAbsorptionAmount());
                victim.hurt(victim.damageSources().playerAttack(player), lethalDamage);
                return !victim.isAlive();
            }
            victim.setHealth(Math.max(1.0F, Math.min(victim.getHealth(), 2.0F)));
            victim.hurtMarked = true;
            return true;
        }
        if (!(rawTarget instanceof Mob target)) return false;
        if(ConsumeSequence.boss(target) || target instanceof com.codex.blacklight.entity.BlacklightHive) {
            boolean accepted = executeConsumption(player, target, (float)Math.min(Float.MAX_VALUE, Math.max(1000.0, (double)target.getMaxHealth()*20.0)));
            // Zero HP (or the dragon's DYING phase) alone does not prove death was accepted.
            if(!accepted||!((com.codex.blacklight.mixin.LivingDeathAccess)target).blacklight$deathAccepted()){
                return false;
            }
        } else if(target instanceof BlacklightHunter hunter){
            if(hunter.parasite())com.codex.blacklight.power.ParasiteSystem.consumedInfectedHunter(player);
            hunter.beginConsumeRemains();
        }
        else {
            if(target instanceof com.codex.blacklight.world.GreeneHost) return false;
            target.discard();
            if(target.isAlive() && !target.isRemoved()){
                com.codex.blacklight.compat.ParasiteSupremacy.executeBypassingFakeDeath(target, player);
            }
            if(target.isAlive() && !target.isRemoved()){
                target.setAbsorptionAmount(0F);
                target.setHealth(0F);
                target.remove(Entity.RemovalReason.DISCARDED);
            }
            if(target.isAlive() && !target.isRemoved()){
                return false;
            }
        }
        return true;
    }
    private static void clearRecovery(ServerPlayer player) {
        if (!ModAttachments.available(player)) return;
        if(!com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.CONSUME_RECOVERY).active())return;
        com.codex.blacklight.registry.ModAttachments.setData(player,ModAttachments.CONSUME_RECOVERY,ConsumeVisual.EMPTY);
    }
    /** Super armor starts when a target is claimed, not only after consume confirmation. */
    public static boolean grappleProtected(LivingEntity entity) {
        if (!entity.isAlive() || entity.isRemoved()) return false;
        int stage=ModAttachments.peekData(entity, ModAttachments.GRAB_STAGE);
        return ModAttachments.peekData(entity, ModAttachments.CONSUMING)
                && (ConsumeVisual.acquiring(stage)||ConsumeVisual.holding(stage)
                    ||ConsumeVisual.consumeStage(stage)||stage==ConsumeVisual.THROW||stage==ConsumeVisual.GRAB_ATTACK||stage==ConsumeVisual.AIR_THROW);
    }
    public static boolean committed(LivingEntity entity) {
        if (!entity.isAlive() || entity.isRemoved()) return false;
        int stage=ModAttachments.peekData(entity, ModAttachments.GRAB_STAGE);
        return ModAttachments.peekData(entity, ModAttachments.CONSUMING)&&ConsumeVisual.consumeStage(stage);
    }
    public static void cancel(ServerPlayer player) {
        clearRecovery(player);
        Session session = ACTIVE.remove(player);
        if (session == null) return;
        var visibleCoat=ModAttachments.getData(player,ModAttachments.CONSUME_BODY_VISUAL);
        if(session.bodyWeaveStarted && visibleCoat.active() && session.victim!=null && visibleCoat.started()==ModAttachments.getData(session.victim,ModAttachments.CONSUME_VISUAL).started()){
            ModAttachments.setData(player,ModAttachments.CONSUME_BODY_VISUAL,ConsumeVisual.EMPTY);
        }
        clearThrowCharge(player,session);
        if (session.victim instanceof ServerPlayer vp && !session.committed()) {
            MultiplayerRules.recordRegrabImmunity(vp.getUUID(), vp.level().getGameTime());
        }
        release(session.victim());
        BioBombSystem.onHostReleased(player, session.victim());
        unlock(player);
        if (ModAttachments.available(player) && player.isAlive() && com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_STATE).isPrototypeMode())
            play(player, PlayerAction.CLAW_IDLE);
        message(player, "consume_cancelled");
    }
    /** Escape a pending grapple without interrupting a committed consume scene. */
    static void cancelPendingCapture(ServerPlayer player){
        var session=ACTIVE.get(player);
        if(session!=null&&ConsumeVisual.acquiring(session.stage))cancel(player);
    }
    public static boolean releaseUncommitted(ServerPlayer player,boolean onlyMounted){
        var session=ACTIVE.get(player);
        if(session==null||onlyMounted&&!session.large)return false;
        if(session.committed()){
            // Sneak may withdraw a pending second grab, never the current reward.
            if(!onlyMounted && session.nextGrab.take(player.tickCount)!=null){
                player.displayClientMessage(Component.translatable("message.blacklight.followup_cancel"),true);
                return true;
            }
            return false;
        }
        cancel(player);return true;
    }
    private static void release(LivingEntity victim) {
        if (victim == null || !ModAttachments.available(victim)) return;
        if(ModAttachments.getData(victim,ModAttachments.MOBILE_CONSUME_CARRY).ownerId()>=0){
            ModAttachments.setData(victim,ModAttachments.MOBILE_CONSUME_CARRY,MobileConsumeCarry.EMPTY);
        }
        if(victim instanceof BlacklightHunter hunter)hunter.release();
        if(victim instanceof com.codex.blacklight.entity.BlacklightSupremeHunter supreme)supreme.release();
        com.codex.blacklight.registry.ModAttachments.setData(victim,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
        VISUAL_MOBS.remove(victim);
        if(!victim.isRemoved())com.codex.blacklight.registry.ModAttachments.syncData(victim,ModAttachments.CONSUME_VISUAL);
    }
    private static void unlock(ServerPlayer p) {
        if (!ModAttachments.available(p)) return;
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.CONSUMING,false);
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.GRAB_STAGE,ConsumeVisual.NONE);
    }
    /** Own the brief ballistic step so navigation and pre-existing NoAI cannot swallow launch velocity. */
    @SubscribeEvent public static void thrown(com.codex.blacklight.combat.ForgeEntityTickEvent.Pre event) {
        if(THROWN.isEmpty())return;
        if(!(event.getEntity() instanceof Mob mob)||mob.level().isClientSide)return;
        var shot=THROWN.get(mob);if(shot==null)return;
        if(mob.isRemoved()||!mob.isAlive()||shot.remaining()<=0||!shot.owner().isAlive()||shot.owner().isRemoved()||shot.owner().isSpectator()||shot.owner().level()!=mob.level()) {
            THROWN.remove(mob);release(mob);return;
        }
        event.setCanceled(true);
        Vec3 before=mob.position();
        Vec3 from=before.add(0,mob.getBbHeight()*.5,0),requested=from.add(shot.velocity());
        Vec3 half=new Vec3(mob.getBbWidth()*.5,mob.getBbHeight()*.5,mob.getBbWidth()*.5);
        if(!Double.isFinite(shot.velocity().lengthSqr())||shot.velocity().lengthSqr()>64*64||!BlockThrowCollision.loaded(mob.level(),from,requested,half)){
            THROWN.remove(mob);release(mob);mob.setDeltaMovement(Vec3.ZERO);return;
        }
        Vec3 wall=BlockThrowCollision.block(mob.level(),mob,from,requested,half),to=wall==null?requested:wall;
        var hit=BlockThrowCollision.entity(mob.level(),mob,from,to,half,
                entity->entity instanceof LivingEntity living&&entity!=mob&&CombatTargeting.damageable(shot.owner(),living));
        var mechanical=com.codex.blacklight.military.vehicle.VehiclePhysicalDamageBridge.nearest((net.minecraft.server.level.ServerLevel)mob.level(),mob,from,to,half);
        double wallDistance=wall==null?Double.POSITIVE_INFINITY:from.distanceTo(wall);
        if(hit!=null&&from.distanceTo(hit.getLocation())>=wallDistance-1e-5)hit=null;
        if(mechanical!=null&&mechanical.distance()>=wallDistance-1e-5)mechanical=null;
        if(mechanical!=null&&hit!=null){if(mechanical.distance()<=from.distanceTo(hit.getLocation())+1e-5)hit=null;else mechanical=null;}
        Vec3 contact=mechanical!=null?mechanical.point():hit!=null?hit.getLocation():to;
        mob.move(MoverType.SELF,contact.subtract(from));
        if(mob.isRemoved()||!mob.isAlive()||THROWN.get(mob)!=shot||mob.level()!=shot.owner().level()){
            THROWN.remove(mob);release(mob);return;
        }
        mob.setDeltaMovement(shot.velocity());mob.hurtMarked=true;mob.fallDistance=0;
        // Ignore minor initial anchor-graze on the very first flight tick; trigger on real obstacle/entity collision.
        boolean stoppedBeforeContact=shot.remaining()<BodyThrowMotion.LIFE-1
                && mob.position().add(0,mob.getBbHeight()*.5,0).distanceToSqr(contact)>.05*.05;
        if(stoppedBeforeContact){hit=null;mechanical=null;}
        if(stoppedBeforeContact||hit!=null||mechanical!=null||wall!=null||mob.horizontalCollision||mob.verticalCollision) {
            THROWN.remove(mob);release(mob);mob.setDeltaMovement(Vec3.ZERO);mob.hurtMarked=true;
            if(hit instanceof BlockThrowCollision.AnimatedHit posed && hit.getEntity() instanceof com.codex.blacklight.entity.EncounterMob boss && boss.spider.live()){
                int part=SpiderAnatomy.NAMES.indexOf(posed.contact().bone());
                if(part>=0 && boss.spider.receiveThrown(mob,part,mob.damageSources().thrown(mob,shot.owner()),from.distanceTo(contact)/Math.max(1e-6,shot.velocity().length())))return;
            }
            boolean full=shot.charge()>=.9F;var tier=full?ImpactTier.FINISHER:ImpactTier.HEAVY;
            if(hit!=null&&BlockThrowCollision.hurt(hit,mob.damageSources().thrown(mob,shot.owner()),shot.damage())&&hit.getEntity() instanceof LivingEntity struck){
                boolean physical=RagdollImpact.supportedBody(struck)&&ImpactControl.begin(struck,
                        new ImpactProfile(HitReaction.HEAVY,ImpactProfile.FALL,40,.5,.25,true),mob.getYRot());
                if(physical){
                    double resist=net.minecraft.util.Mth.clamp(1-struck.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE),0,1);
                    Vec3 push=shot.velocity().scale(.35*resist);
                    struck.setDeltaMovement(push.x,Math.max(.15*resist,push.y),push.z);struck.setOnGround(false);struck.hurtMarked=true;
                }
                WeaponImpact.contact(shot.owner(),struck,tier,true,com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HEAVY);
                if(physical||!struck.isAlive())RagdollImpact.send(struck,ImpactProfile.FALL,45,false,HitStop.launchVelocity(struck));
                if(!RagdollImpact.supportedBody(struck)&&(full||shot.damage()>=struck.getMaxHealth()*1.5F))HeavyBlow.shatter(struck,shot.velocity());
            }
            if(mechanical!=null)com.codex.blacklight.military.vehicle.VehicleDamageBridge.hurtPhysical(shot.owner(),mechanical.vehicle(),shot.damage(),mob,mechanical.point());
            boolean slam=hit!=null||mechanical!=null||mob.horizontalCollision&&shot.velocity().horizontalDistance()>.65;
            if(BioBombSystem.isArmed(mob)){
                BioBombSystem.triggerImpactConvulsion(mob);
            }else if(!slam){
                float tumble=Math.min(shot.damage()*.35F,Math.max(0F,mob.getHealth()-1F));
                if(tumble>.05F)mob.hurt(mob.damageSources().thrown(mob,shot.owner()),tumble);
            }else{
                float selfDamage=shot.damage()*(full?.90F:.60F);
                mob.hurt(mob.damageSources().thrown(mob,shot.owner()),selfDamage);
            }
            if(!BioBombSystem.isArmed(mob)){
                if(mob.isAlive())ImpactControl.begin(mob,new ImpactProfile(HitReaction.DOWN,ImpactProfile.DOWN,32,0,0,true),mob.getYRot());
                RagdollImpact.send(mob,ImpactProfile.FALL,48,false,shot.velocity().scale(.18));
                if(!RagdollImpact.supportedBody(mob)&&shot.charge()>=.5F&&(slam||full))HeavyBlow.shatter(mob,shot.velocity());
            }
            if(full)com.codex.blacklight.forge.PacketDistributor.sendToPlayer(shot.owner(),new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.CLAW_HEAVY,1.6F));
            mob.level().playSound(null,mob.blockPosition(),SoundEvents.GENERIC_BIG_FALL,SoundSource.PLAYERS,.8F+.5F*shot.charge(),.8F-.2F*shot.charge());
        } else THROWN.put(mob,new Thrown(shot.owner(),shot.remaining()-1,BodyThrowMotion.next(shot.velocity()),shot.damage(),shot.charge()));
    }
    private static void weakenMessage(ServerPlayer player, LivingEntity target, String mobKey) {
        if (target instanceof ServerPlayer) {
            double fraction = com.codex.blacklight.config.MultiplayerConfig.pvpConsumeHealthFraction();
            FieldNotes.record(player, Component.translatable("message.blacklight.pvp_consume_weaken",
                    MultiplayerRules.healthPercent(fraction)));
        } else message(player, mobKey);
    }
    private static void message(ServerPlayer p, String key) { FieldNotes.record(p, Component.translatable("message.blacklight." + key)); }
    @SubscribeEvent public static void hurt(ForgeDamageEvent.Post event) {
        if (event.getNewDamage() <= 0) return;
        // Ordinary damage cannot silently discard capture/hold. Death still ends it.
        if (event.getEntity() instanceof ServerPlayer p) {
            if (!p.isAlive()) {
                cancel(p);
            } else if (event.getNewDamage() >= 4.0F) {
                Session held = ACTIVE.get(p);
                if (held != null && held.victim instanceof ServerPlayer victim && !held.committed()
                        && event.getSource().getEntity() instanceof LivingEntity rescuer
                        && rescuer != p && rescuer != victim) {
                    BioBombSystem.disarmHeld(p, victim);
                    cancel(p);
                    if (rescuer instanceof ServerPlayer savior) {
                        FieldNotes.record(savior, Component.translatable("message.blacklight.pvp_rescue_savior", victim.getDisplayName()));
                        FieldNotes.record(victim, Component.translatable("message.blacklight.pvp_rescue_victim", savior.getDisplayName()));
                    }
                }
            }
        }
        if (ModAttachments.peekData(event.getEntity(), ModAttachments.CONSUME_VISUAL).active()) {
            for (var entry : List.copyOf(ACTIVE.entrySet())) if (entry.getValue().victim() == event.getEntity() && !event.getEntity().isAlive()) cancel(entry.getKey());
        }
    }
    /** Keep a confirmed scene intact. The actor still takes damage and can die. */
    private static boolean isActiveVictim(Entity target, boolean committedOnly) {
        if (ACTIVE.isEmpty()) return false;
        for (var s : ACTIVE.values()) {
            if (s.victim == target && (!committedOnly || s.committed())) return true;
        }
        return false;
    }
    @SubscribeEvent public static void protectReceiver(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if(ConsumeContactDamage.owns(event.getEntity(), event.getSource())) return;
        if(ABSORBING.containsKey(event.getEntity())||isActiveVictim(event.getEntity(),true)) {
            event.setCanceled(true);
            return;
        }
        if (event.getSource().getEntity() instanceof net.minecraft.world.entity.player.Player attacker
                && event.getEntity() != null && attacker != event.getEntity()
                && MultiplayerRules.areAllies(attacker, event.getEntity())) {
            event.setCanceled(true);
            return;
        }
        if (event.getEntity() instanceof net.minecraft.world.entity.player.Player p
                && com.codex.blacklight.config.MultiplayerConfig.bossExecutionProtectActor()
                && GoddessEncounter.actorOwner(p, false) != null
                && event.getSource().getEntity() instanceof net.minecraft.world.entity.player.Player attacker
                && attacker != p) {
            event.setCanceled(true);
        }
    }
    @SubscribeEvent public static void knockback(net.minecraftforge.event.entity.living.LivingKnockBackEvent event) {
        if(ABSORBING.containsKey(event.getEntity())||grappleProtected(event.getEntity())
                ||isActiveVictim(event.getEntity(),false)
                ||(event.getEntity() instanceof net.minecraft.world.entity.player.Player p
                        && com.codex.blacklight.config.MultiplayerConfig.bossExecutionProtectActor()
                        && GoddessEncounter.actorOwner(p, false) != null)) {
            event.setCanceled(true);
        }
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) { if (e.getEntity() instanceof ServerPlayer p){cancelTails(p);cancel(p);} }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e) { if (e.getEntity() instanceof ServerPlayer p){cancelTails(p);cancel(p);} }
    /** Freeze the captured mob without writing NoAI, gravity, or invulnerability into its saved NBT. */
    @SubscribeEvent public static void freeze(com.codex.blacklight.combat.ForgeEntityTickEvent.Pre event) {
        if (VISUAL_MOBS.isEmpty() || event.getEntity().level().isClientSide || !(event.getEntity() instanceof Mob mob)) return;
        if (!VISUAL_MOBS.contains(mob)) return;
        var visual = ModAttachments.peekData(mob, ModAttachments.CONSUME_VISUAL);
        if(visual.stage()==ConsumeVisual.FLIGHT) return;
        if (!visual.active()) { VISUAL_MOBS.remove(mob); return; }
        boolean claimed = ABSORBING.containsKey(mob)||isActiveVictim(mob,false);
        if (claimed) event.setCanceled(true);
        else {
            com.codex.blacklight.registry.ModAttachments.setData(mob,ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
            VISUAL_MOBS.remove(mob);
            if (mob instanceof BlacklightHunter hunter) hunter.release();
        }
    }
    @SubscribeEvent public static void removed(net.minecraftforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        THROWN.remove(event.getEntity());
        if (event.getEntity() instanceof LivingEntity m) VISUAL_MOBS.remove(m);
        if(event.getEntity() instanceof ServerPlayer p)cancelTails(p);
        else if(event.getEntity() instanceof LivingEntity living && ABSORBING.remove(living)!=null)release(living);
        for (var entry : List.copyOf(ACTIVE.entrySet()))
            if (entry.getValue().victim() == event.getEntity() || entry.getKey() == event.getEntity()) cancel(entry.getKey());
    }
    @SubscribeEvent public static void unload(net.minecraftforge.event.level.LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        VISUAL_MOBS.removeIf(m -> m.level() == level);
        SpiderPhase.clearPending(level);
        THROWN.keySet().removeIf(m -> m.level() == level);
        for (var player : List.copyOf(ACTIVE.keySet())) if (player.level() == level) { cancelTails(player); cancel(player); }
        for (var mob : List.copyOf(ABSORBING.keySet())) if (mob.level() == level && ABSORBING.remove(mob) != null) release(mob);
    }
    @SubscribeEvent public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        SpiderPhase.clearAllPending();
        for (var player : List.copyOf(ACTIVE.keySet())) cancel(player);
        for(var tail:List.copyOf(ABSORBING.values()))cancelTails(tail.owner());
        THROWN.clear();
        MultiplayerRules.clearRuntimeState();
    }
}
