package com.codex.blacklight.combat;

import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.entity.QuillOrgan;
import com.codex.blacklight.entity.BackspineQuill;
import com.codex.blacklight.power.*;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.state.BlacklightState;
import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import com.codex.blacklight.combat.ForgeDamageEvent;
import com.codex.blacklight.combat.ForgeEntityTickEvent;
import static com.codex.blacklight.config.GameplayBalanceConfig.*;

@EventBusSubscriber(modid="blacklight")
public final class QuillHarvest {
    private static final String MARK = "BlacklightQuillParasite";
    private static final String VOLLEY = "BlacklightNextQuillSortie";
    private static final String EXTRACT_UNTIL = "BlacklightQuillExtractUntil";
    private static final long HARVEST_RETRY_COOLDOWN = 100L;
    private static final int MAX_HARVEST_FAILURES = 2;
    public static final ResourceKey<DamageType> DRAIN = ResourceKey.create(Registries.DAMAGE_TYPE,
            new ResourceLocation("blacklight", "quill_drain"));
    public static final ResourceKey<DamageType> VOLLEY_DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,
            new ResourceLocation("blacklight","quill_volley"));
    private static final Map<ServerPlayer, Long> EMPTY_HINT = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> NEXT_FORMATION = new WeakHashMap<>();
    private QuillHarvest() {}
    @SubscribeEvent public static void serverStarted(net.minecraftforge.event.server.ServerStartedEvent event) {
        updateQuillDefaults();
    }

    public static BlacklightState state(ServerPlayer p) { return ModAttachments.getData(p,ModAttachments.PLAYER_STATE); }
    public static void sync(ServerPlayer p) { ModAttachments.syncData(p,ModAttachments.PLAYER_STATE); }
    public static boolean active(ServerPlayer p) {
        return p != null && p.isAlive() && !p.isSpectator() && state(p).isInfected() && state(p).isPrototypeMode();
    }
    public static boolean payShot(ServerPlayer p, boolean heavy, boolean charged, boolean combo) {
        int cost = !heavy ? QUILL_LIGHT.get() : charged ? QUILL_CHARGED.get() : combo ? QUILL_COMBO.get() : QUILL_QUICK.get();
        if (state(p).spendBiomass(cost)) {
            if (cost > 0) sync(p);
            return true;
        }
        long now = p.level().getGameTime();
        if (now >= EMPTY_HINT.getOrDefault(p, 0L)) {
            FieldNotes.record(p, Component.translatable("message.blacklight.quill_empty"));
            EMPTY_HINT.put(p, now + 20);
        }
        return false;
    }

    public static void plant(ServerPlayer p, LivingEntity target, Vec3 entry, int socket) {
        if (!(target instanceof Mob mob) || protectedPet(mob) || !CombatTargeting.damageable(p,mob)) return;
        attach(p,mob,entry,socket);
    }

    static boolean allowsBossImpactHarvest(boolean isBoss, boolean healthReady, boolean hasAutoHarvestSkill) {
        return !isBoss || healthReady || hasAutoHarvestSkill;
    }

    static boolean shouldAutoHarvest(boolean hasAutoHarvestSkill, boolean available, boolean retryBlocked) {
        return hasAutoHarvestSkill && available && !retryBlocked;
    }

    static boolean isDefeatedTarget(LivingEntity target) {
        if (target == null) return false;
        if (!target.isAlive()) return true;
        return target instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon
                && dragon.getPhaseManager().getCurrentPhase().getPhase()
                        == net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase.DYING;
    }

    private static boolean applyDrainDamage(Mob mob, DamageSource source, float damage) {
        if (mob instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon) {
            return dragon.hurt(dragon.head, source, damage);
        }
        return mob.hurt(source, damage);
    }

    /** Capture eligibility before hurt(), while pet, grapple and boss protections can still be checked. */
    public static boolean canHarvestImpact(ServerPlayer p,LivingEntity target){
        return target instanceof Mob mob && !(mob instanceof com.codex.blacklight.world.GreeneHost) && active(p) && CombatTargeting.damageable(p,mob) && !protectedPet(mob)
                && ConsumeSystem.eligible(mob) && AssimilationSystem.ready(mob)
                && allowsBossImpactHarvest(ConsumeSequence.boss(mob), ConsumeSystem.healthReady(p, mob),
                        state(p).hasCombatSkill(CombatSkill.QUILL_HARVEST));
    }

    /** Freeze the donor before damage can clear native tissue or unload the body. */
    public static AssimilationSystem.Snapshot impactSnapshot(ServerPlayer p,LivingEntity target){
        return target instanceof Mob mob&&canHarvestImpact(p,mob)?AssimilationSystem.Snapshot.capture(p,mob):null;
    }
    public static void impact(ServerPlayer p,LivingEntity target,Vec3 entry,int socket,boolean harvestable){
        impact(p,target,entry,socket,harvestable&&target instanceof Mob mob?AssimilationSystem.Snapshot.capture(p,mob):null);
    }
    public static void impact(ServerPlayer p,LivingEntity target,Vec3 entry,int socket,AssimilationSystem.Snapshot snapshot){
        if(!isDefeatedTarget(target)){
            if (target instanceof Mob mob && !protectedPet(mob) && CombatTargeting.damageable(p, mob)) {
                var organ = attach(p, mob, entry, socket);
                var mark = mark(mob);
                long now = mob.level() != null ? mob.level().getGameTime() : 0L;
                if (organ != null && organ.phase() == QuillOrgan.ROOT
                        && shouldAutoHarvest(state(p).hasCombatSkill(CombatSkill.QUILL_HARVEST),
                                available(p, mob),
                                isRetryBlocked(mark.getBoolean("harvestRejected"), now, mark.getLong("harvestCooldownUntil")))) {
                    organ.harvest(false);
                }
            }
        }else if(snapshot!=null && target instanceof Mob mob
                && ((com.codex.blacklight.mixin.LivingDeathAccess)mob).blacklight$deathAccepted()){
            var carrier=attach(p,mob,entry,socket);
            if(carrier!=null && carrier.collect(p,mob,AssimilationSystem.quote(p,mob,snapshot)))carrier.harvest(true);
        }
    }

    static void plantHeld(ServerPlayer player,Mob held){
        if(active(player) && !protectedPet(held) && mark(held).getInt("layers")==0)
            attach(player,held,held.getBoundingBox().getCenter(),0);
    }
    private static QuillOrgan attach(ServerPlayer p,Mob mob,Vec3 entry,int socket){
        CompoundTag mark = mob.getPersistentData().getCompound(MARK);
        if (mark.hasUUID("owner") && !p.getUUID().equals(mark.getUUID("owner"))) return null;
        if (!mark.hasUUID("owner") && mob.level() != null && mob.level().getGameTime() >= mark.getLong("harvestCooldownUntil")) {
            mark.remove("harvestRejected");
            mark.remove("harvestFailures");
        }
        mark.putUUID("owner", p.getUUID());
        mark.putInt("layers", Math.min(QUILL_LAYERS.get(), mark.getInt("layers")+1));
        if (!mark.contains("x")) {
            mark.putInt("socket",Math.max(0,Math.min(5,socket)));
            Vec3 relative = entry.subtract(mob.position()).yRot((float)Math.toRadians(mob.yBodyRot));
            mark.putDouble("x",relative.x); mark.putDouble("y",relative.y); mark.putDouble("z",relative.z);
        }
        mark.putDouble("attack", attack(p));
        mob.getPersistentData().put(MARK,mark);
        if(!(mob.level() instanceof ServerLevel mobLevel))return null;
        return organ(mobLevel,mob,mark);
    }
    public static Vec3 anchor(Mob mob, CompoundTag mark) {
        return mob.position().add(new Vec3(mark.getDouble("x"),mark.getDouble("y"),mark.getDouble("z"))
                .yRot((float)Math.toRadians(-mob.yBodyRot)));
    }
    public static void transferTumor(Mob previous,Mob next,ServerLevel level){
        if(!previous.getPersistentData().getBoolean(SpiderPhase.TUMOR))return;
        next.getPersistentData().putBoolean(SpiderPhase.TUMOR,true);next.addTag(SpiderPhase.TUMOR);
        var tissue=mark(previous).copy();if(!tissue.hasUUID("owner"))return;
        next.getPersistentData().put(MARK,tissue);
        if(tissue.hasUUID("organ") && level.getEntity(tissue.getUUID("organ")) instanceof QuillOrgan organ && organ.transferRoot(previous,next))return;
        tissue.remove("organ");organ(level,next,tissue);
    }
    public static CompoundTag mark(Mob mob) { return mob.getPersistentData().getCompound(MARK); }
    public static boolean protectedPet(Entity entity) {
        return entity instanceof OwnableEntity pet && pet.getOwnerUUID()!=null
                || entity instanceof TamableAnimal tame && tame.isTame()
                || entity instanceof AbstractHorse horse && horse.isTamed();
    }
    private static QuillOrgan organ(ServerLevel level, Mob mob, CompoundTag mark) {
        if (mark.hasUUID("organ") && level.getEntity(mark.getUUID("organ")) instanceof QuillOrgan q && !q.isRemoved()) return q;
        var q = new QuillOrgan(level, mob, mark.getUUID("owner"), anchor(mob,mark));
        if (!level.addFreshEntity(q)) return null;
        mark.putUUID("organ",q.getUUID());
        return q;
    }
    private static double attack(net.minecraft.world.entity.player.Player p) {
        return EvolutionAttribute.attackMultiplier(InfiniteEvolutionSystem.effectiveRank(p,EvolutionAttribute.STRENGTH));
    }
    public static double drainFraction(int layers, double percent, double growth, double attack) {
        return layers * (percent / 100.0) * (1 + growth * Math.max(0,attack-1));
    }
    public static double drainPercent(net.minecraft.world.entity.player.Player player,int layers) {
        return 100*configuredDrain(layers,attack(player));
    }
    private static double configuredDrain(int layers,double attack) {
        return drainFraction(Math.min(layers,value(QUILL_LAYERS)),value(QUILL_DRAIN),value(QUILL_GROWTH),attack);
    }
    public static int harvestRange(BlacklightState state) { return state.hasCombatSkill(CombatSkill.QUILL_REACH) ? QUILL_RANGE_UP.get() : QUILL_RANGE.get(); }
    static double range(ServerPlayer p) { return harvestRange(state(p)); }
    public static boolean available(ServerPlayer p, Mob mob) {
        double r = range(p);
        double r2 = r * r;
        return active(p) && p.level()==mob.level()
                && (mob.distanceToSqr(p)<=r2 || CombatTargeting.distanceSquared(p.getEyePosition(), mob) <= r2)
                && eligibleHost(p,mob);
    }
    private static boolean eligibleHost(ServerPlayer p, Mob mob) {
        return !(mob instanceof com.codex.blacklight.world.GreeneHost) && active(p) && p.level()==mob.level() && !protectedPet(mob) && ConsumeSystem.eligible(mob) && CombatTargeting.damageable(p,mob)
                && ConsumeSystem.healthReady(p,mob);
    }
    private static boolean eligibleHostForFinish(ServerPlayer p, Mob mob) {
        return !(mob instanceof com.codex.blacklight.world.GreeneHost) && active(p) && p.level()==mob.level() && !protectedPet(mob) && ConsumeSystem.eligible(mob) && CombatTargeting.damageable(p,mob)
                && (ConsumeSystem.healthReady(p,mob) || (isExtracting(mob) && mob.getHealth() <= mob.getMaxHealth() * 0.25F));
    }
    static boolean canRecallFallback(ServerPlayer p, Mob mob, long now) {
        if (!available(p, mob) || isExtracting(mob)) return false;
        var mark = mark(mob);
        if (isRetryBlocked(mark.getBoolean("harvestRejected"), now, mark.getLong("harvestCooldownUntil"))) {
            return false;
        }
        return !mark.hasUUID("owner") || p.getUUID().equals(mark.getUUID("owner"));
    }
    public static boolean isExtracting(Entity entity) {
        return entity instanceof Mob mob && mob.level() != null && !mob.level().isClientSide
                && mob.isAlive() && mob.getPersistentData().getLong(EXTRACT_UNTIL) > mob.level().getGameTime();
    }
    public static void markExtracting(Mob mob, long untilTick) {
        if (mob != null) mob.getPersistentData().putLong(EXTRACT_UNTIL, untilTick);
    }
    public static void clearExtracting(Mob mob) {
        if (mob != null) mob.getPersistentData().remove(EXTRACT_UNTIL);
    }
    public static boolean blockHarvestHealWrite(LivingEntity entity, float nextHealth) {
        if (ConsumeLastChance.isSettingFinisherHealth()) return false;
        // A death listener may cancel the execution and restore a living HP value.
        // Blocking that write leaves a zero-HP mob that dies on the next tick.
        if (entity instanceof Mob victim && nextHealth > 0 && victim.getHealth() <= 0
                && ConsumeLastChance.executing(victim)) return false;
        return entity != null && entity.level() != null && !entity.level().isClientSide
                && !(entity instanceof net.minecraft.world.entity.player.Player)
                && Float.isFinite(nextHealth) && nextHealth > entity.getHealth() + 0.01F
                && (isExtracting(entity) || ConsumeLastChance.awaitingFinisher(entity));
    }
    static boolean shouldGiveUpAfterFailure(int failureCount) {
        return failureCount >= MAX_HARVEST_FAILURES;
    }
    static boolean isRetryBlocked(boolean rejected, long now, long cooldownUntil) {
        return rejected || now < cooldownUntil;
    }
    private static void recordHarvestFailure(Mob mob, QuillOrgan q) {
        clearExtracting(mob);
        var mark = mark(mob);
        long now = mob.level().getGameTime();
        mark.putBoolean("harvestRejected", true);
        mark.putLong("harvestCooldownUntil", now + HARVEST_RETRY_COOLDOWN);
        int failures = mark.getInt("harvestFailures") + 1;
        mark.putInt("harvestFailures", failures);
        if (shouldGiveUpAfterFailure(failures)) {
            mark.remove("owner");
            mark.remove("organ");
            mark.remove("layers");
            mark.remove("x");
            mark.remove("y");
            mark.remove("z");
            mark.remove("socket");
            if (q != null && !q.isRemoved()) q.discard();
        }
    }
    public static void recall(ServerPlayer p) {
        double radius = range(p);
        long now = p.level().getGameTime();
        var selected=new ArrayList<QuillOrgan>();
        long retryAfter=Long.MAX_VALUE;
        for (Mob mob : p.serverLevel().getEntitiesOfClass(Mob.class,p.getBoundingBox().inflate(radius))) {
            var mark = mark(mob);
            if (!mark.hasUUID("owner") || !p.getUUID().equals(mark.getUUID("owner"))
                    || !available(p,mob)) continue;
            long until=mark.getLong("harvestCooldownUntil");
            if(now<until){
                retryAfter=Math.min(retryAfter,until-now);
                continue;
            }
            var q = organ(p.serverLevel(),mob,mark);
            if(q!=null && q.phase()==QuillOrgan.ROOT) selected.add(q);
        }
        selected.sort(Comparator.comparingDouble(q->q.distanceToSqr(p)));
        if (selected.isEmpty()) {
            double fallbackRange = Math.min(12.0D, radius);
            Mob fallback = null;
            var lock=CombatTargeting.lockedSelection(p);
            if (lock != null) {
                if (lock.target() instanceof Mob locked && canRecallFallback(p,locked,now)
                        && lock.visibleWithinRange(p,fallbackRange)) fallback=locked;
            } else {
                var sight=new ReticleAssist.Ray(p.getEyePosition(),ReticleAssist.look(p),fallbackRange,ReticleAssist.Profile.GRAB);
                var pick=sight.first(p,-1,e->e instanceof Mob mob && canRecallFallback(p,mob,now));
                if(pick!=null)fallback=(Mob)pick.target();
            }
            if (fallback != null) {
                var q = attach(p, fallback, CombatTargeting.closestPoint(p.getEyePosition(), fallback), 0);
                if (q != null && q.phase() == QuillOrgan.ROOT) selected.add(q);
            }
        }
        if(selected.isEmpty()) {
            if (retryAfter!=Long.MAX_VALUE) {
                FieldNotes.record(p, Component.translatable("message.blacklight.quill_retry",1+(retryAfter-1)/20));
                return;
            }
            FieldNotes.record(p, Component.translatable("message.blacklight.no_quill_recall",(int)radius));
            return;
        }
        Vec3 first=selected.get(0).position().subtract(p.position()).yRot((float)Math.toRadians(p.yBodyRot));
        boolean right=first.x<0;
        BackspineCombat.prepareReception(p,right);
        for(int i=0;i<selected.size();i++){
            var q=selected.get(i);
            q.routeShoulder(i%2==0?right:!right,i==0);
            q.harvest(false);
        }
    }
    @SubscribeEvent public static void tick(ForgeEntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !mob.isAlive() || mob.tickCount % 20 != 0 || !mob.getPersistentData().contains(MARK)) return;
        if(protectedPet(mob)){
            mob.getPersistentData().remove(MARK);
            return;
        }
        var mark = mark(mob);
        long now = level.getGameTime();
        if (now >= mark.getLong("harvestCooldownUntil") && mob.getHealth() > mob.getMaxHealth() * 0.25F
                && !ConsumeLastChance.awaitingFinisher(mob)) {
            mark.remove("harvestRejected");
            mark.remove("harvestFailures");
        }
        if (!mark.hasUUID("owner") || mark.getInt("layers") < 1) {
            if (!mark.getBoolean("harvestRejected") && now >= mark.getLong("harvestCooldownUntil")) {
                mob.getPersistentData().remove(MARK);
            }
            return;
        }
        var q = organ(level,mob,mark);
        if(q==null || q.phase()!=QuillOrgan.ROOT) return;
        var owner = level.getServer().getPlayerList().getPlayer(mark.getUUID("owner"));
        if(owner!=null) mark.putDouble("attack",attack(owner));
        boolean harvest = owner!=null && available(owner,mob) && state(owner).hasCombatSkill(CombatSkill.QUILL_HARVEST);
        if (owner!=null && owner.level()==level && !CombatTargeting.damageable(owner,mob)) return;
        boolean harvestBlocked = isRetryBlocked(mark.getBoolean("harvestRejected"), now, mark.getLong("harvestCooldownUntil"));
        if (harvestBlocked) return;
        if (ConsumeLastChance.awaitingFinisher(mob)) {
            if (shouldAutoHarvest(harvest, true, harvestBlocked)) q.harvest(false);
            return;
        }
        if (shouldAutoHarvest(harvest, true, harvestBlocked)) {
            q.harvest(false);
            return;
        }
        double amount = mob.getMaxHealth()*configuredDrain(mark.getInt("layers"),mark.getDouble("attack"));
        if(!Double.isFinite(amount)||amount<=0) return;
        var type=level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DRAIN);
        var source=new DamageSource(type, null, owner!=null&&owner.level()==level?owner:null);
        var reward=harvest ? AssimilationSystem.quote(owner,mob) : null;
        float damage=(float)Math.min(Float.MAX_VALUE,amount/CombatScale.units(mob));
        // 1.20 has no damage-type tag for knockback. A parasite's pulse adds no external impulse.
        Vec3 before=mob.getDeltaMovement();
        boolean hit=harvest && ConsumeSystem.smallHealthTarget(mob) ? ConsumeLastChance.execute(mob,()->applyDrainDamage(mob,source,damage)) : applyDrainDamage(mob,source,damage);
        if(hit && mob.isAlive())mob.setDeltaMovement(before);
        if(hit && harvest && !harvestBlocked && ConsumeLastChance.awaitingFinisher(mob)) q.harvest(false);
        if(hit && harvest && isDefeatedTarget(mob) && ((com.codex.blacklight.mixin.LivingDeathAccess)mob).blacklight$deathAccepted()
                && q.collect(owner,mob,reward)) q.harvest(true);
    }
    public static boolean finish(ServerPlayer p, Mob mob, QuillOrgan q) {
        if (!eligibleHostForFinish(p,mob)) {
            recordHarvestFailure(mob, q);
            return false;
        }
        if (mob instanceof com.codex.blacklight.entity.BlacklightHunter hunter && !hunter.claim(p)) {
            recordHarvestFailure(mob, q);
            return false;
        }
        if (mob instanceof com.codex.blacklight.entity.BlacklightSupremeHunter supreme && !supreme.claim(p)) {
            recordHarvestFailure(mob, q);
            return false;
        }
        var reward=AssimilationSystem.quote(p,mob);
        if(!ConsumeSystem.defeatForConsume(p,mob)){
            recordHarvestFailure(mob, q);
            return false;
        }
        if (!q.collect(p,mob,reward)) {
            recordHarvestFailure(mob, q);
            return false;
        }
        clearExtracting(mob);
        return true;
    }
    static TargetSelection attackTarget(ServerPlayer p, double range, boolean orbit) {
        return attackTarget(p,range,orbit,-1);
    }
    static TargetSelection attackTarget(ServerPlayer p, double range, boolean orbit,int preferredId) {
        var lock = CombatTargeting.lockedSelection(p);
        if (lock != null) {
            if (protectedPet(lock.target()) || !lock.visibleWithinRange(p,range)
                    || orbit && (ConsumeLastChance.awaitingFinisher(lock.target()) || isExtracting(lock.target())))return null;
            return lock;
        }
        // Hand-fired attacks follow the sight, independently of autonomous orbit defence.
        if(!orbit)return aimedQuill(p,range,preferredId,false);
        var candidates = p.serverLevel().getEntitiesOfClass(Mob.class,p.getBoundingBox().inflate(range),
                mob -> (mob instanceof Enemy || mob.getTarget()==p) && ExplicitTarget.exposed(mob)
                        && CombatTargeting.selectable(p, mob) && !protectedPet(mob)
                        && !ConsumeLastChance.awaitingFinisher(mob) && !isExtracting(mob));

        if (candidates.isEmpty()) return null;
        Set<UUID> incoming = new HashSet<>();
        var search = p.getBoundingBox().inflate(range + QUILL_ORBIT_RADIUS.get());
        for (var shot : p.serverLevel().getEntitiesOfClass(BackspineQuill.class,search,
                shot -> shot.aimTarget()!=null && shot.getOwner()==p)) incoming.add(shot.aimTarget());
        for (var shard : p.serverLevel().getEntitiesOfClass(QuillOrgan.class,search,
                shard -> shard.strikeTarget()!=null && p.getUUID().equals(shard.owner()))) incoming.add(shard.strikeTarget());

        TargetSelection selected = null;
        int bestPriority = Integer.MAX_VALUE;
        float lowest = Float.POSITIVE_INFINITY;
        double nearest = Double.POSITIVE_INFINITY;
        for (var mob : candidates) {
            int priority = 0;
            if (mob.getPersistentData().contains(MARK) && mark(mob).hasUUID("owner")) priority = 4;
            else if (incoming.contains(mob.getUUID())) priority = 2;
            float hp = mob.getHealth();
            double distance=p.distanceToSqr(mob);
            if (priority>bestPriority || priority==bestPriority && (hp>lowest || hp==lowest
                    && (distance>nearest || distance==nearest && selected!=null && mob.getId()>=selected.target().getId()))) continue;
            var visible = TargetSelection.choices(p,mob).stream().filter(part -> part.visibleWithinRange(p,range)).findFirst().orElse(null);
            if (visible==null) continue;
            selected=visible;
            bestPriority=priority;
            lowest=hp;
            nearest=distance;
        }
        return selected;
    }

    private static TargetSelection aimedQuill(ServerPlayer p, double range, int preferredId, boolean orbit) {
        var sight=new ReticleAssist.Ray(p.getEyePosition(),ReticleAssist.look(p),range,
                orbit?ReticleAssist.Profile.DIRECT:ReticleAssist.Profile.RANGED);
        var choice=sight.first(p,preferredId,e->CombatTargeting.selectable(p,e)
                && (!orbit || !ConsumeLastChance.awaitingFinisher(e) && !isExtracting(e)));
        // Real hull intersections take precedence over a soft shoulder correction.
        double limit=choice!=null&&choice.match().direct()?choice.match().depth():range;
        Entity hull=null;
        for(var actor:ExplicitTarget.hullsIn(p,new net.minecraft.world.phys.AABB(sight.eye,sight.end).inflate(.01))){
            for(var box:ExplicitTarget.hullBoxes(actor)){
                Vec3 hit=box.clip(sight.eye,sight.end).orElse(null);
                if(hit==null)continue;
                double depth=sight.eye.distanceTo(hit);
                if(depth>=limit || !CombatTargeting.clearRay(p,sight.eye,hit))continue;
                limit=depth;
                hull=actor;
            }
        }
        if(hull!=null){
            var result=new TargetSelection(hull,-1);
            return result.visibleWithinRange(p,range)?result:null;
        }
        if(choice==null)return null;
        if(preferredId>=0 && preferredId!=choice.target().getId() && !choice.match().direct())return null;
        var selection=new TargetSelection(choice.target(),-1);
        if(selection.regional())
            return TargetSelection.aimedBoss(p,List.of(choice.target()),sight.eye,sight.end,0,range);
        return selection;
    }

    static TargetSelection focus(ServerPlayer p, double range) {
        var lock=CombatTargeting.lockedSelection(p);
        if(lock==null)return aimedQuill(p,range,-1,true);
        return !protectedPet(lock.target()) && !isExtracting(lock.target())
                && (!ConsumeLastChance.awaitingFinisher(lock.target()) || CombatTargeting.orderedFinisher(p,lock))
                && lock.visibleWithinRange(p,range)?lock:null;
    }
    public static void dispatch(ServerPlayer p) {
        long now=p.level().getGameTime();
        var clock=p.getPersistentData();
        boolean cooling=now<clock.getLong(VOLLEY);
        if(cooling && now<NEXT_FORMATION.getOrDefault(p,0L))return;
        NEXT_FORMATION.put(p,now+4);
        var organs=QuillOrgan.orbiting(p);
        organs.sort(Comparator.comparingInt(Entity::getId));
        arrange(organs);
        if(cooling)return;
        clock.putLong(VOLLEY,now+4);
        if(!active(p) || state(p).getActivePower()!=PowerForm.BACKSPINES)return;
        if(organs.isEmpty())return;
        var focused=focus(p,QUILL_AUTO_RANGE.get());
        var target=focused!=null?focused:attackTarget(p,QUILL_AUTO_RANGE.get(),true);
        if(target==null)return;
        clock.putLong(VOLLEY,now+QUILL_AUTO_INTERVAL.get());
        int first=Math.floorMod(clock.getInt("BlacklightQuillFirst"),organs.size());
        int shots=QuillFormation.volleySize(organs.size(),focused!=null?100:QUILL_AUTO_PERCENT.get());
        for(int i=0;i<shots;i++)
            organs.get((int)(((long)first+i)%organs.size())).launch(target,i==0);
        clock.putInt("BlacklightQuillFirst",(int)(((long)first+shots)%organs.size()));
        arrange(organs);
    }
    private static void arrange(List<QuillOrgan> organs){
        int total=(int)Math.min(QuillFormation.VISIBLE_SLOTS,organs.stream().filter(q->q.phase()==QuillOrgan.ORBIT).count());
        int slot=0;
        for(var q:organs){
            if(q.phase()!=QuillOrgan.ORBIT)continue;
            q.arrange(slot<total?slot:-1,total);
            slot++;
        }
    }
    @SubscribeEvent public static void wounded(ForgeDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getNewDamage()<=0 || !active(p) || p.getHealth()>=p.getMaxHealth()) return;
        var shards=p.serverLevel().getEntitiesOfClass(QuillOrgan.class,p.getBoundingBox().inflate(Math.max(5,QUILL_ORBIT_RADIUS.get()+1.5)),
                q->q.phase()==QuillOrgan.ORBIT && q.supply()>0 && p.getUUID().equals(q.owner()));
        if (!shards.isEmpty()) shards.get(p.getRandom().nextInt(shards.size())).liquefy();
    }
}
