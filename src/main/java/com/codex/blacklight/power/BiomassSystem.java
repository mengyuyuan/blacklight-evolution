package com.codex.blacklight.power;

import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.combat.*;
import com.codex.blacklight.entity.BiomassHusk;
import com.codex.blacklight.world.GreeneHost;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.DamageTypeTags;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;

/** Same player and inventory throughout. Only the server may claim/kill a victim or restore a body. */
public final class BiomassSystem {
    private BiomassSystem(){}
    private static final net.minecraft.tags.TagKey<net.minecraft.world.entity.EntityType<?>> BOSSES=net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ENTITY_TYPE,new net.minecraft.resources.ResourceLocation("c","bosses"));
    private static final net.minecraft.tags.TagKey<net.minecraft.world.entity.EntityType<?>> FORGE_BOSSES=net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ENTITY_TYPE,new net.minecraft.resources.ResourceLocation("forge","bosses"));
    public static boolean isBoss(LivingEntity target) {
        return ConsumeSequence.boss(target) || target.getType().is(BOSSES) || target.getType().is(FORGE_BOSSES);
    }

    private record RejectedPrey(java.util.UUID target,long until){}
    private static final java.util.Map<ServerPlayer,RejectedPrey> REJECTED=new java.util.WeakHashMap<>();
    private static final java.util.Map<ServerPlayer,Long> TOGGLE_AT=new java.util.WeakHashMap<>();
    private static final java.util.Map<ServerPlayer,Long> RECALL_AT=new java.util.WeakHashMap<>();
    private static final java.util.Set<ServerPlayer> STARTING=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    // The claim owns the original donor snapshot only until this absorption ends.
    private static final java.util.Map<ServerPlayer,AssimilationSystem.Snapshot> SERVER_ABSORBING=new java.util.IdentityHashMap<>();
    private static java.lang.ref.WeakReference<net.minecraft.world.level.Level> clientClaimLevel=new java.lang.ref.WeakReference<>(null);
    private static long clientClaimTick=Long.MIN_VALUE;
    private static final it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<Player> CLIENT_CLAIMS=new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>();
    public static BiomassState state(Entity p){return ModAttachments.peekData(p,ModAttachments.BIOMASS_FORM,BiomassState.EMPTY);}
    public static boolean active(Entity p){return state(p).active();}
    private static void publish(ServerPlayer p,BiomassState value){
        var previous=state(p);
        if(!value.consumed())BiomassReformation.clear(p);
        if(!value.active())REJECTED.remove(p);
        if(value.phase()!=BiomassState.ABSORBING||previous.victim()!=value.victim())BiomassAttachment.clear(p);
        boolean resize=previous.active()!=value.active();
        if(previous.victim()!=value.victim()&&p.level().getEntity(previous.victim()) instanceof Mob oldTarget)
            oldTarget.removeEffect(com.codex.blacklight.registry.ModEffects.BIOMASS_CONTACT.get());
        ModAttachments.setData(p,ModAttachments.BIOMASS_FORM,value);
        if(value.phase()==BiomassState.ABSORBING){
            ConsumeControl.releaseControls(p);p.setDeltaMovement(Vec3.ZERO);
            if(p.level().getEntity(value.victim()) instanceof Mob target){
                SERVER_ABSORBING.put(p,AssimilationSystem.Snapshot.capture(p,target));
                BiomassAttachment.attach(p,target);
                ConsumeControl.releaseControls(target);target.setDeltaMovement(Vec3.ZERO);
                target.addEffect(new net.minecraft.world.effect.MobEffectInstance(com.codex.blacklight.registry.ModEffects.BIOMASS_CONTACT.get(),8,0,false,true,true));
            }
        } else {
            SERVER_ABSORBING.remove(p);
        }
        if(resize)p.refreshDimensions();
    }
    public static boolean begin(ServerPlayer p,boolean fatal){
        if(!ModAttachments.available(p)||p.server==null||!p.server.isSameThread()||!STARTING.add(p))return false;
        try{return beginReserved(p,fatal);}finally{STARTING.remove(p);}
    }
    private static boolean canBegin(ServerPlayer p,boolean fatal){
        if(!ModAttachments.available(p))return false;
        var power=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        if(active(p)||!power.isInfected()||!power.isPrototypeMode()||p.isSpectator()||p.isRemoved())return false;
        if(!fatal&&(com.codex.blacklight.city.HydraTransport.active(p)||com.codex.blacklight.combat.GoddessStruggle.controlling(p)
                ||!p.isAlive()||p.isPassenger()||p.isSleeping()||p.isFallFlying()
                ||com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING)||WeaponCombatSystem.busy(p)||DevastatorSystem.busy(p)))return false;
        return true;
    }
    private static boolean beginReserved(ServerPlayer p,boolean fatal){
        if(!canBegin(p,fatal))return false;
        var power=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        if(fatal){
            int cost=Math.max(0,Math.min(1000,p.level().getGameRules().getInt(BiomassRules.COST)));
            if(!power.spendBiomass(cost))return false;
            if(!DeathProtection.restore(p,Math.max(1,p.getMaxHealth()*.05F))){
                power.addBiomass(cost);
                return false;
            }
            var carrier=com.codex.blacklight.city.HydraTransport.carrier(p);
            if(carrier!=null)carrier.abortTransport(p);
        }
        String oldPower=power.getActivePower().id(),shell="";
        if(!fatal){
            long now=p.level().getGameTime();
            Long last=TOGGLE_AT.get(p);
            if(last!=null&&now>=last&&now-last<4)return false;
            var husk=new BiomassHusk(ModEntities.BIOMASS_HUSK.get(),p.level());
            husk.initialize(p);if(!p.serverLevel().addFreshEntity(husk))return false;
            // Join listeners can remove the shell or change the owner's mode,
            // level, life or action. Commit only to the still-valid separation.
            if(!husk.isAlive()||husk.isRemoved()||husk.erupted()||husk.level()!=p.level()
                    ||com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE)!=power||!canBegin(p,false)){
                husk.discard();return false;
            }
            shell=husk.getUUID().toString();
        }
        var heldBlock=BlockThrowSystem.held(p);if(heldBlock!=null)heldBlock.drop();
        ConsumeSystem.cancelTails(p);ConsumeSystem.cancel(p);WeaponCombatSystem.cancel(p);WeaponCombatSystem.cancelHeldInput(p);
        com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CLAW_COMBAT).reset();com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).reset();
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.JUMP_CHARGE,0);
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.PLAYER_ACTION,com.codex.blacklight.animation.NativeActionState.EMPTY);
        power.activate(PowerForm.NONE);power.setDisguised(false);com.codex.blacklight.registry.ModAttachments.syncData(p, ModAttachments.PLAYER_STATE);
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.UTILITY_POWERS,0);
        p.stopRiding();p.stopUsingItem();p.getAbilities().flying=false;p.onUpdateAbilities();p.setSprinting(false);p.setDeltaMovement(Vec3.ZERO);p.fallDistance=0;
        if(fatal){p.clearFire();p.invulnerableTime=40;}
        p.getPersistentData().remove("blacklightSlimeTrail");
        if(!fatal){
            TOGGLE_AT.put(p,p.level().getGameTime());
            RECALL_AT.remove(p); // Every new voluntary shell permits one immediate recall.
        }
        publish(p,new BiomassState(fatal?BiomassState.SHATTERING:BiomassState.CRAWLING,p.level().getGameTime(),fatal,shell,oldPower,-1));
        return true;
    }
    /** Recall a voluntary separation. No healing, kill, reward or eruption occurs. */
    public static boolean cancel(ServerPlayer p){
        var s=state(p);
        if(!s.active()||!p.isAlive()||p.isSpectator())return false;
        if(!s.recallable()){
            FieldNotes.record(p, Component.translatable(s.fatal()?"message.blacklight.biomass_need_prey":"message.blacklight.biomass_reforming"));
            return false;
        }
        long now=p.level().getGameTime();
        Long last=RECALL_AT.get(p);
        if(last!=null&&now>=last&&now-last<4)return false;
        RECALL_AT.put(p,now);
        BiomassHusk husk=null;
        try{var found=p.serverLevel().getEntity(java.util.UUID.fromString(s.shell()));if(found instanceof BiomassHusk h)husk=h;}catch(IllegalArgumentException ignored){}
        if(husk==null||!husk.isAlive()||husk.erupted()||!p.getUUID().equals(husk.owner())){
            FieldNotes.record(p, Component.translatable("message.blacklight.biomass_no_shell"));return false;
        }
        Vec3 at=husk.position();
        if(!p.level().noCollision(p,new AABB(at.x-.3,at.y,at.z-.3,at.x+.3,at.y+1.8,at.z+.3))){
            FieldNotes.record(p, Component.translatable("message.blacklight.biomass_blocked_shell"));return false;
        }
        // Removing the shell before publishing HUMAN avoids its automatic burst.
        // Clearing the transient claim immediately releases an unfinished victim.
        husk.discard();p.teleportTo(at.x,at.y,at.z);p.setDeltaMovement(Vec3.ZERO);p.fallDistance=0;
        var power=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);power.activate(PowerForm.byId(s.previousPower()));
        publish(p,BiomassState.EMPTY);com.codex.blacklight.registry.ModAttachments.syncData(p, ModAttachments.PLAYER_STATE);
        TOGGLE_AT.put(p,now);
        FieldNotes.record(p, Component.translatable("message.blacklight.biomass_recalled"));
        return true;
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST) public static void death(LivingDeathEvent e){
        if(e.isCanceled()||!(e.getEntity() instanceof ServerPlayer p))return;
        if(active(p)){publish(p,BiomassState.EMPTY);return;}
        if(!e.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)&&begin(p,true))e.setCanceled(true);
    }
    public static boolean edible(ServerPlayer p,Mob victim){
        var rejected=REJECTED.get(p);
        if(rejected!=null){
            if(p.level().getGameTime()>=rejected.until())REJECTED.remove(p);
            else if(rejected.target().equals(victim.getUUID()))return false;
        }
        return !(victim instanceof BiomassHusk) && (!(victim instanceof GreeneHost host) || host.stage()==GreeneHost.SPENT)
                && ConsumeSystem.eligibleBiomass(victim)
                && healthReady(p,victim)
                &&CombatTargeting.damageable(p,victim)
                &&inContact(p,victim)&&!claimedByOther(p,victim)
                &&(CombatTargeting.multipart(victim)?CombatTargeting.visibleContact(p,victim,p.getBoundingBox().inflate(1.15,.65,1.15))
                    :CombatTargeting.visible(p,p.getEyePosition(),victim.getBoundingBox()));
    }
    // Restored players can already hold an ABSORBING attachment before their
    // transient reward snapshot exists. Check these only for nearby edible prey,
    // never on the per-hit or per-frame fast path used by claimant().
    private static boolean claimedByOther(ServerPlayer player, Mob victim) {
        var live=claimant(victim);
        if(live!=null)return live!=player;
        for(var other:player.serverLevel().players()){
            if(other==player||other.isRemoved()||!other.isAlive()||!ModAttachments.available(other))continue;
            var claim=state(other);
            if(claim.phase()==BiomassState.ABSORBING&&claim.victim()==victim.getId()
                    &&BiomassAttachment.claimInReach(other,victim))return true;
        }
        return false;
    }
    public static boolean healthReady(Player player, Mob victim) {
        if(ConsumeSystem.isGreeneShell(victim))return false;
        if(victim instanceof GreeneHost host && host.stage()!=GreeneHost.SPENT)return false;
        if(!AssimilationSystem.ready(victim))return false;
        if(victim instanceof com.codex.blacklight.entity.EncounterMob boss&&boss.kind()==com.codex.blacklight.entity.EncounterKind.GOLIATH)return boss.goliathFinisherReady();
        if(victim instanceof com.codex.blacklight.entity.BlacklightHunter hunter && hunter.parasite() && !hunter.parasiteLocked())return false;
        if(victim instanceof com.codex.blacklight.entity.BlacklightSupremeHunter hunter && !hunter.consumable())return false;
        float units=CombatScale.units(victim);
        long rank=InfiniteEvolutionSystem.effectiveRank(player,EvolutionAttribute.BIOMASS_CONSUMPTION);
        return ConsumeProgression.withinBiomassLimit(victim.getHealth()/units, victim.getMaxHealth()/units, rank,
                isBoss(victim),
                ConsumeProgression.healthLimit(ConsumeProgression.progress(player)));
    }
    private static boolean inContact(Player player,LivingEntity victim){
        var contact=player.getBoundingBox().inflate(1.15,.65,1.15);
        return CombatTargeting.hitboxes(victim).stream().anyMatch(contact::intersects);
    }
    /** A claim is transient and valid only while its live player is absorbing nearby. */
    public static Player claimant(Entity victim){
        if(!(victim instanceof Mob mob)||!mob.isAlive()||mob.isRemoved())return null;
        var level=victim.level();
        if(!level.isClientSide){
            if(SERVER_ABSORBING.isEmpty())return null;
            for(var p:SERVER_ABSORBING.keySet()){
                if(p.level()!=level||p.isRemoved()||!p.isAlive()||!ModAttachments.available(p))continue;
                var s=state(p);
                if(s.phase()==BiomassState.ABSORBING&&s.victim()==victim.getId()&&BiomassAttachment.claimInReach(p,mob))return p;
            }
            return null;
        }
        long now=level.getGameTime();
        if(clientClaimLevel.get()!=level||clientClaimTick!=now){
            clientClaimLevel=new java.lang.ref.WeakReference<>(level);
            clientClaimTick=now;
            CLIENT_CLAIMS.clear();
            for(var p:level.players()){
                if(!p.isAlive()||!ModAttachments.available(p))continue;
                var s=state(p);
                if(s.phase()==BiomassState.ABSORBING&&s.victim()>=0)CLIENT_CLAIMS.put(s.victim(),p);
            }
        }
        if(CLIENT_CLAIMS.isEmpty())return null;
        Player p=CLIENT_CLAIMS.get(victim.getId());
        if(p==null||!p.isAlive()||p.level()!=level)return null;
        var s=state(p);
        return s.phase()==BiomassState.ABSORBING&&s.victim()==victim.getId()&&BiomassAttachment.claimInReach(p,mob)?p:null;
    }
    @SubscribeEvent public static void tick(PlayerTickEvent e){if(e.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        if(!com.codex.blacklight.registry.ModAttachments.available(e.player))return;
        if(!(e.player instanceof ServerPlayer p)||!active(p))return;
        try(var motion=ConsumeControl.motion(p,p.level().getEntity(state(p).victim()))) {tickPlayer(p);}
    }
    private static void tickPlayer(ServerPlayer p){
        if(!ModAttachments.available(p))return;
        if(!p.isAlive())return;
        if(!com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).isInfected()) {publish(p,BiomassState.EMPTY);return;}
        var s=state(p);long now=p.level().getGameTime();
        if(s.phase()==BiomassState.SHATTERING){
            p.setDeltaMovement(0,Math.min(0,p.getDeltaMovement().y),0);p.fallDistance=0;p.invulnerableTime=Math.max(p.invulnerableTime,10);
            if(now-s.changedAt()>=BiomassState.SHATTER_TICKS)publish(p,s.crawl(now));
            return;
        }
        if(!s.consumed()){
            float before=BiomassEvolution.scale(p);
            s=s.aged();BiomassSync.storeAge(p,s);
            if(before!=BiomassEvolution.scale(p))p.refreshDimensions();
            int lifetime=BiomassEvolution.lifetime(p);
            if(lifetime>=0&&s.age()>=lifetime){
                if(s.recallable()&&cancel(p))return;
                FieldNotes.record(p, Component.translatable("message.blacklight.biomass_expired"));
                // Real damage/death events preserve other mods' resurrection and death vetoes.
                p.hurt(p.damageSources().genericKill(),Float.MAX_VALUE);return;
            }
            if(s.fatal()&&s.phase()==BiomassState.CRAWLING)BiomassTerrain.trail(p);
        }
        p.fallDistance=0;p.setSprinting(false);p.stopUsingItem();
        com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).reset();
        if(s.immobilized())p.setDeltaMovement(0,p.getDeltaMovement().y,0);
        if(s.phase()==BiomassState.CRAWLING){
            // Serial server ticks plus the claim below prevent two players consuming one mob.
            var prey=new java.util.ArrayList<Mob>();
            for(var candidate:CombatTargeting.candidates(p,p.getBoundingBox().inflate(1.15,.65,1.15),
                    v->v instanceof Mob mob&&edible(p,mob)))prey.add((Mob)candidate);
            prey.sort(java.util.Comparator.comparingDouble(p::distanceToSqr));
            if(!prey.isEmpty()){
                Mob target=prey.get(0);
                if(now-s.changedAt()>=12){publish(p,s.absorb(target.getId(),now));
                    FieldNotes.record(p, Component.translatable("message.blacklight.biomass_contact",target.getDisplayName()));}
            }
        }else if(s.phase()==BiomassState.ABSORBING){
            Entity entity=p.level().getEntity(s.victim());
            if(!(entity instanceof Mob target)||!BiomassAttachment.follow(p,target)||!edible(p,target)){publish(p,s.crawl(now));return;}
            var snapshot=SERVER_ABSORBING.get(p);
            if(snapshot!=null&&!snapshot.matches(p,target)){publish(p,s.crawl(now));return;}
            target.getNavigation().stop();target.setDeltaMovement(Vec3.ZERO);
            target.addEffect(new net.minecraft.world.effect.MobEffectInstance(com.codex.blacklight.registry.ModEffects.BIOMASS_CONTACT.get(),8,0,false,true,true));
            if(now-s.changedAt()<ConsumeProgression.absorbTicks(p))return;
            BiomassReformation.prepare(p);
            if(target instanceof GreeneHost host) {
                if(!host.beginEscape(p)) { publish(p,s.crawl(now)); return; }
                // The torn tissue is enough to reform. Greene herself remains alive and grants no identity.
            } else {
                var capturedIdentity=com.codex.blacklight.disguise.DisguiseIdentity.capture(target,true);
                // Reconstructed claims without a live snapshot still sample before death callbacks.
                var consumeReward=snapshot==null?AssimilationSystem.quote(p,target):AssimilationSystem.quote(p,target,snapshot);
                float execution=(float)Math.min(Float.MAX_VALUE,Math.max(10000D,(double)target.getMaxHealth()*20));
                boolean accepted=ConsumeSystem.executeConsumption(p,target,execution);
                // hurt/die dispatch synchronous external callbacks. The player may
                // die, travel, recall or leave this form while the prey is dying.
                // Do not overwrite that newer state with the old scene's full heal.
                if(!p.isAlive()||p.isRemoved()||p.isSpectator()||p.level()!=target.level()||!state(p).equals(s))return;
                // Respect invulnerability, region protections, death vetoes and resurrection mods.
                boolean dragonDying=target instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon
                        &&dragon.getPhaseManager().getCurrentPhase().getPhase()
                                ==net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase.DYING;
                boolean deathAccepted=((com.codex.blacklight.mixin.LivingDeathAccess)target).blacklight$deathAccepted()
                        &&(dragonDying||!target.isAlive());
                if(!accepted||!deathAccepted){
                    // Do not immediately reclaim the same immune target and starve other nearby prey.
                    REJECTED.put(p,new RejectedPrey(target.getUUID(),now+BiomassState.ABSORB_TICKS));
                    publish(p,s.crawl(now));return;
                }
                if(!AssimilationSystem.settle(p,target,consumeReward,false)){publish(p,s.crawl(now));return;}
                com.codex.blacklight.disguise.DisguiseSystem.captured(p,capturedIdentity);
                target.setInvisible(true);
            }
            Vec3 destination=BiomassReformation.completionPosition(p,target.position());
            p.teleportTo(destination.x,destination.y,destination.z);
            p.setHealth(p.getMaxHealth());p.clearFire();p.invulnerableTime=40;
            publish(p,s.reform(now));
            burstLoadedHusk(p,s);
        }else if(now-s.changedAt()>=BiomassState.REFORM_TICKS){
            Vec3 room=standingRoom(p);
            if(room==null){if(s.phase()!=BiomassState.READY)publish(p,s.ready(now));return;}
            p.teleportTo(room.x,room.y,room.z);
            var power=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);power.activate(PowerForm.byId(s.previousPower()));
            publish(p,BiomassState.EMPTY);com.codex.blacklight.registry.ModAttachments.syncData(p, ModAttachments.PLAYER_STATE);
            FieldNotes.record(p, Component.translatable("message.blacklight.biomass_restored"));
        }
    }
    private static Vec3 standingRoom(ServerPlayer p){
        return BiomassReformation.standingRoom(p);
    }

    private static void burstLoadedHusk(ServerPlayer p,BiomassState s){
        if(s.shell().isEmpty())return;
        try {var uuid=java.util.UUID.fromString(s.shell());for(var level:p.server.getAllLevels())
            if(level.getEntity(uuid) instanceof BiomassHusk husk)husk.burst(p);
        }catch(IllegalArgumentException ignored){}
    }
    private static void recoverSession(ServerPlayer p){
        var s=state(p);
        if(s.active()){
            // A committed kill must never need a second victim after relogging.
            publish(p,s.phase()==BiomassState.SHATTERING?new BiomassState(s.phase(),p.level().getGameTime(),s.fatal(),s.shell(),s.previousPower(),-1,s.age()):s.consumed()?s.reform(p.level().getGameTime()):s.crawl(p.level().getGameTime()));
            p.refreshDimensions();
        }
    }
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e){
        if(e.getEntity() instanceof ServerPlayer p&&state(p).active()){
            publish(p,state(p).afterRespawn(p.level().getGameTime()));p.refreshDimensions();
        }
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e){if(e.getEntity() instanceof ServerPlayer p)recoverSession(p);}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e){if(e.getEntity() instanceof ServerPlayer p)recoverSession(p);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){
        if(e.getEntity() instanceof ServerPlayer p){SERVER_ABSORBING.remove(p);BiomassAttachment.clear(p);BiomassReformation.clear(p);REJECTED.remove(p);TOGGLE_AT.remove(p);RECALL_AT.remove(p);}
    }
    @SubscribeEvent public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent e){
        SERVER_ABSORBING.clear();CLIENT_CLAIMS.clear();clientClaimTick=Long.MIN_VALUE;REJECTED.clear();TOGGLE_AT.clear();RECALL_AT.clear();STARTING.clear();BiomassAttachment.clearAll();
    }
}
