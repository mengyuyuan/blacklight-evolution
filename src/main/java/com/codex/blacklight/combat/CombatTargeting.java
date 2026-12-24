package com.codex.blacklight.combat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.entity.player.Player;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.network.TargetLockPayload;
import com.codex.blacklight.network.TargetLockAckPayload;
import com.codex.blacklight.forge.PacketDistributor;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.BlacklightHydra;
import net.minecraftforge.entity.PartEntity;

/** Selection is independent of camera pitch when the player explicitly locks a target. */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid="blacklight")
public final class CombatTargeting {
    private record TrackedLock(TargetSelection selection, TargetSight sight, boolean lockedDuringOpening) {}
    private static final Map<ServerPlayer, TrackedLock> LOCKS = new WeakHashMap<>();
    private record LockIntent(TargetLockPayload request, java.util.UUID identity) {}
    private static final Map<ServerPlayer, LockRequestBuffer<LockIntent>> LOCK_REQUESTS = new WeakHashMap<>();
    private static final Map<net.minecraft.world.level.Level, java.util.Set<LivingEntity>> MULTIPARTS = new WeakHashMap<>();
    private static final class LoadedBlockGetter implements net.minecraft.world.level.BlockGetter {
        private net.minecraft.server.level.ServerLevel level;
        private int lastChunkX, lastChunkZ;
        private net.minecraft.world.level.chunk.LevelChunk lastChunk;
        LoadedBlockGetter begin(net.minecraft.server.level.ServerLevel level) { this.level = level; this.lastChunk = null; return this; }
        void end() { this.level = null; this.lastChunk = null; }
        private net.minecraft.world.level.chunk.LevelChunk chunk(net.minecraft.core.BlockPos pos) {
            int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
            var c = lastChunk;
            if (c != null && cx == lastChunkX && cz == lastChunkZ) return c;
            lastChunkX = cx; lastChunkZ = cz;
            return lastChunk = level.getChunkSource().getChunkNow(cx, cz);
        }
        @Override public net.minecraft.world.level.block.state.BlockState getBlockState(net.minecraft.core.BlockPos pos) {
            var c = chunk(pos);
            return c == null ? net.minecraft.world.level.block.Blocks.BEDROCK.defaultBlockState() : c.getBlockState(pos);
        }
        @Override public net.minecraft.world.level.material.FluidState getFluidState(net.minecraft.core.BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(net.minecraft.core.BlockPos pos) {
            var c = chunk(pos);
            return c == null ? null : c.getBlockEntity(pos);
        }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }
    private static final ThreadLocal<LoadedBlockGetter> BLOCK_GETTER = ThreadLocal.withInitial(LoadedBlockGetter::new);
    private CombatTargeting() {}
    @net.minecraftforge.eventbus.api.SubscribeEvent public static void join(net.minecraftforge.event.entity.EntityJoinLevelEvent event){
        if(event.getLevel() instanceof net.minecraft.server.level.ServerLevel sl&&sl.getServer().isSameThread()
                &&event.getEntity() instanceof LivingEntity living&&multipart(living))
            MULTIPARTS.computeIfAbsent(event.getLevel(),k->java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>())).add(living);
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent public static void leave(net.minecraftforge.event.entity.EntityLeaveLevelEvent event){
        if(event.getLevel().isClientSide())return;
        if(event.getEntity() instanceof ServerPlayer p){LOCKS.remove(p);LOCK_REQUESTS.remove(p);}
        // A departing player can also be someone else's target. Clear observers'
        // attachments here even if nobody attacks or queries the lost target again.
        if (!LOCKS.isEmpty()) {
            LOCKS.entrySet().removeIf(entry -> {
                if (entry.getValue().selection().target() != event.getEntity()) return false;
                if (ModAttachments.available(entry.getKey())) syncLock(entry.getKey(), -1, -1);
                return true;
            });
        }
        if(event.getEntity() instanceof LivingEntity living){
            var set=MULTIPARTS.get(event.getLevel());if(set!=null)set.remove(living);
        }
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent public static void logout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event){
        if(event.getEntity() instanceof ServerPlayer p){LOCKS.remove(p);LOCK_REQUESTS.remove(p);}
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent public static void unload(net.minecraftforge.event.level.LevelEvent.Unload event){
        if(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level){
            MULTIPARTS.remove(level);
            LOCK_REQUESTS.keySet().removeIf(p->p.level()==level);
            LOCKS.entrySet().removeIf(entry->entry.getKey().level()==level||entry.getValue().selection().target().level()==level);
        }
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent public static void stop(net.minecraftforge.event.server.ServerStoppingEvent event){
        LOCKS.clear();LOCK_REQUESTS.clear();MULTIPARTS.clear();
    }
    /** Search loaded, visible actors. This does not enlarge a weapon's contact volume. */
    public static double viewRange(ServerPlayer player) {
        return com.codex.blacklight.util.MathCompat.clamp(player.serverLevel().getServer().getPlayerList().getViewDistance()*16.0,32,256);
    }
    public static boolean inFrontView(ServerPlayer player,LivingEntity target) {
        return !target.isInvisibleTo(player)&&aimScore(player,target)>.5;
    }
    public static LivingEntity locked(ServerPlayer player) {
        return lockedEntity(player) instanceof LivingEntity living?living:null;
    }
    public static Entity lockedEntity(ServerPlayer player) {
        var selection=lockedSelection(player);return selection==null?null:selection.target();
    }
    /** Intent survives a brief obstruction, but cannot authorize an attack through it. */
    public static TargetSelection lockedSelection(ServerPlayer player) {
        var lock = LOCKS.get(player);
        if (lock == null) return null;
        var selection = lock.selection();
        if (ExplicitTarget.enabled(player) && selection.selectable(player)
                && withinLockRange(player,selection,viewRange(player))) return selection;
        LOCKS.remove(player);
        syncLock(player,-1,-1);
        return null;
    }

    /** Preserve the high-altitude dive's horizontal range, never weapon reach. */
    public static boolean withinLockRange(Player player, TargetSelection selection, double range) {
        // Range never recasts a visibility ray. The aircraft may still be retained
        // during brief cover, even though it cannot guide the HUD or any weapon.
        if(selection.target() instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft)
            return com.codex.blacklight.military.aircraft.AirframeSight.inRange(player.getEyePosition(),craft,range);
        return selection.distanceSquared(player) <= range*range+1e-6
                || !selection.regional() && selection.target() instanceof LivingEntity
                && BulletdiveSteering.retainAltitudeLock(player.position(),player.onGround(),selection.target().position(),range);
    }

    public static boolean lockVisible(Player player, TargetSelection selection, double range) {
        if(selection.target() instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft)
            return selection.selectable(player)
                    && com.codex.blacklight.military.aircraft.AirframeSight.visible(player,craft,range)!=null;
        if (selection.visibleWithinRange(player,range)) return true;
        return !selection.regional() && selection.target() instanceof LivingEntity living
                && altitudeAcquirable(player,living,range);
    }

    /** A fresh line-of-sight check for callers that need a live weapon target. */
    public static TargetSelection visibleLock(ServerPlayer player) {
        var selection=lockedSelection(player);
        return selection!=null && selection.visibleWithinRange(player,viewRange(player)) ? selection : null;
    }

    public static Entity diveTarget(ServerPlayer player) {
        var selection=lockedSelection(player);
        return selection!=null && lockVisible(player,selection,viewRange(player)) ? selection.target() : null;
    }
    /** Capture identity before deferral so entity-ID reuse cannot redirect a pending lock. */
    public static void requestClientLock(ServerPlayer player, TargetLockPayload request) {
        if (!ModAttachments.available(player)) return;
        var buffer = LOCK_REQUESTS.computeIfAbsent(player, p -> new LockRequestBuffer<>());
        if (request.entityId() < 0) requestLock(player, -1); // Never delay release.
        Entity entity = request.entityId() < 0 ? null : player.serverLevel().getEntity(request.entityId());
        var intent = new LockIntent(request, entity == null ? null : entity.getUUID());
        settleRequest(player, buffer.submit(player.level().getGameTime(), intent));
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void flushLocks(net.minecraftforge.event.TickEvent.PlayerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        var buffer = LOCK_REQUESTS.get(player);
        if (buffer == null && !LOCKS.containsKey(player) || !ModAttachments.available(player)) return;
        long now = player.level().getGameTime();
        if (buffer != null) settleRequest(player, buffer.poll(now));
        var lock = LOCKS.get(player);
        if (lock == null) return;
        var current = lockedSelection(player);
        if (current == null) return;
        boolean visible = lockVisible(player,current,viewRange(player));
        boolean aircraft = current.target() instanceof com.codex.blacklight.entity.BlackwatchHelicopter;
        if (!lock.sight().retain(visible,aircraft,now)) {
            LOCKS.remove(player);
            syncLock(player,-1,-1);
        }
    }

    private static void settleRequest(ServerPlayer player, LockIntent intent) {
        if (intent == null) return;
        var request = intent.request();
        if (request.entityId() >= 0) {
            var target = player.serverLevel().getEntity(request.entityId());
            applySelection(player, target != null && target.getUUID().equals(intent.identity())
                    ? ExplicitTarget.resolve(target) : null, request.region());
        }
        var accepted = LOCKS.get(player);
        var selected = accepted == null ? null : accepted.selection();
        PacketDistributor.sendToPlayer(player, new TargetLockAckPayload(request.requestId(),
                selected == null ? -1 : selected.target().getId(), selected == null ? -1 : selected.region()));
    }

    public static void requestLock(ServerPlayer player,int entityId){requestLock(player,entityId,-1);}
    /** Direct server actions (including death and mode exit) supersede any queued input. */
    public static void requestLock(ServerPlayer player,int entityId,int region) {
        var buffer = LOCK_REQUESTS.get(player);
        if (buffer != null) buffer.cancel();
        if(entityId<0){ConsumeSystem.releaseUncommitted(player,true);LOCKS.remove(player);syncLock(player,-1,-1);return;}
        applySelection(player, ExplicitTarget.resolve(player.serverLevel().getEntity(entityId)), region);
    }
    /** Stable parent ID plus a validated region. Recheck visibility and allegiance at execution. */
    private static void applySelection(ServerPlayer player, Entity entity, int region) {
        var selection=new TargetSelection(entity,region);
        if(ExplicitTarget.enabled(player)&&selection.selectable(player)
                &&lockVisible(player,selection,viewRange(player))){
            LOCKS.put(player,new TrackedLock(selection,new TargetSight(),ConsumeLastChance.awaitingFinisher(entity)));syncLock(player,entity.getId(),region);
        }else{LOCKS.remove(player);syncLock(player,-1,-1);}
    }
    /** A lock already held when the target staggered is not a new finish order. */
    static boolean orderedFinisher(ServerPlayer player, TargetSelection selection) {
        var lock = LOCKS.get(player);
        return lock != null && lock.selection() == selection && lock.lockedDuringOpening();
    }
    private static void syncLock(ServerPlayer player,int id,int region) {
        if(ModAttachments.getData(player,ModAttachments.TARGET_LOCK_REGION)!=region)ModAttachments.setData(player,ModAttachments.TARGET_LOCK_REGION,region);
        if(ModAttachments.getData(player,ModAttachments.TARGET_LOCK_ID)!=id)ModAttachments.setData(player,ModAttachments.TARGET_LOCK_ID,id);
    }
    /** Observer pose and aim helpers retain the server's logical health region. */
    public static TargetSelection selectionFor(Player player,Entity target){
        if(player==null||target==null)return null;
        if(player instanceof ServerPlayer server){var selected=lockedSelection(server);return selected!=null&&selected.target()==target?selected:null;}
        if(ModAttachments.peekData(player,ModAttachments.TARGET_LOCK_ID,-1)!=target.getId())return null;
        var selected=new TargetSelection(target,ModAttachments.peekData(player,ModAttachments.TARGET_LOCK_REGION,-1));
        return selected.selectable(player)?selected:null;
    }
    /** Only aim assistance changes. Physical attack volumes still choose the actual skin they touch. */
    public static Vec3 aimPoint(Player player,Vec3 from,LivingEntity target){
        var selected=selectionFor(player,target);
        return selected!=null&&selected.regional()?selected.point(player):positionNear(from,target);
    }
    public static boolean damageable(Player player, LivingEntity target) {
        return damageableFrom(player,target,player);
    }
    /** Persistent owned attacks resolve in their origin's world even after the owner travels. */
    public static boolean damageableFrom(Player player, LivingEntity target, Entity origin) {
        return player!=null && origin!=null && target!=null && target!=player && target.level()==origin.level()
                && !com.codex.blacklight.disguise.MorphBodyManager.isAnyMorphProxy(target)
                && target.isAlive() && !target.isRemoved() && !target.isSpectator() && !target.isInvulnerable()
                && !MultiplayerRules.areAllies(player, target)
                && !ModAttachments.peekData(target, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY).active()
                && (!(target instanceof Player other) || MultiplayerRules.canPvpDamage(player, other));
    }
    public static boolean selectable(Player player, LivingEntity target) {
        return damageable(player,target) && !target.isInvisibleTo(player);
    }
    public static java.util.Comparator<LivingEntity> contactPriority(ServerPlayer player) {
        var target=locked(player);
        return java.util.Comparator.comparingInt((LivingEntity v)->v==target?0:1)
                .thenComparingDouble(v->distanceSquared(player.getEyePosition(),v)).thenComparingInt(LivingEntity::getId);
    }
    public static LivingEntity resolveTarget(Entity entity) {
        if(entity instanceof PartEntity<?> part)entity=part.getParent();
        return entity instanceof LivingEntity living?living:null;
    }
    public static boolean multipart(LivingEntity target) {
        return target instanceof com.codex.blacklight.entity.GoddessEmplacement || target instanceof BlacklightInfectedHost host&&host.hasMultipartBody()
                || target.isMultipartEntity() && target.getParts()!=null && target.getParts().length>0;
    }
    /** Query proxies alone must not make a light flying body immune to knockback. */
    public static boolean anchoredBody(LivingEntity target){return multipart(target)&&!(target instanceof com.codex.blacklight.entity.EncounterMob mob&&mob.kind()==com.codex.blacklight.entity.EncounterKind.FLYER);}
    public static List<AABB> hitboxes(LivingEntity target) {
        if(target instanceof AnimatedHurtBody hydra&&hydra.animatedHurtBody())return hydra.hurtRegions(0).stream().flatMap(r->r.boxes().stream()).map(b->b.bounds).toList();
        if(target instanceof BlacklightInfectedHost host&&host.hasMultipartBody())return host.combatHitboxes();
        if(target.isMultipartEntity() && target.getParts()!=null) {
            var boxes=new ArrayList<AABB>();
            for(var part:target.getParts())if(part!=null&&!part.isRemoved()&&part.isPickable()) {
                var box=part.getBoundingBox();
                if(box.getXsize()>0&&box.getYsize()>0&&box.getZsize()>0)boxes.add(box);
            }
            if(!boxes.isEmpty())return boxes;
        }
        return List.of(target.getBoundingBox());
    }
    private static boolean anyHitboxIntersects(LivingEntity target, AABB query) {
        if (!multipart(target)) return target.getBoundingBox().intersects(query);
        for (var box : hitboxes(target)) if (box.intersects(query)) return true;
        return false;
    }
    /** Broad phase finds loaded parent entities; the original query must still
     * intersect a real limb. The large search margin never becomes weapon reach. */
    public static List<LivingEntity> candidates(Entity origin,AABB query,Predicate<LivingEntity> predicate) {
        var result=new LinkedHashSet<LivingEntity>();
        // Uncapped dive energy can span thousands of chunks. Walking the spatial
        // index's coordinate range scales with empty space. Visit loaded actors
        // once instead, retaining the same real hitbox/predicate contract.
        if(origin.level() instanceof net.minecraft.server.level.ServerLevel level
                && Math.max(query.getXsize(),Math.max(query.getYsize(),query.getZsize()))>512) {
            for(var entity:level.getAllEntities())
                if(entity instanceof LivingEntity target && anyHitboxIntersects(target, query)
                        && predicate.test(target))result.add(target);
            return new ArrayList<>(result);
        }
        for(var target:origin.level().getEntitiesOfClass(LivingEntity.class,query,predicate))
            if(anyHitboxIntersects(target, query))result.add(target);
        if(origin.level() instanceof net.minecraft.server.level.ServerLevel level){
            var set=MULTIPARTS.get(level);
            if(set!=null&&!set.isEmpty()){
                var inflated=query.inflate(80);
                for(var it=set.iterator();it.hasNext();){
                    var target=it.next();
                    if(target.isRemoved()||target.level()!=level){it.remove();continue;}
                    if(target.getBoundingBox().intersects(inflated)&&multipart(target)&&predicate.test(target)
                            &&anyHitboxIntersects(target, query))result.add(target);
                }
            }
        }else{
            for(var target:origin.level().getEntitiesOfClass(LivingEntity.class,query.inflate(80),
                    host->multipart(host)&&predicate.test(host)))
                if(anyHitboxIntersects(target, query))result.add(target);
        }
        return new ArrayList<>(result);
    }
    public static Vec3 closestPoint(Vec3 point,AABB box) {
        return new Vec3(com.codex.blacklight.util.MathCompat.clamp(point.x,box.minX,box.maxX),com.codex.blacklight.util.MathCompat.clamp(point.y,box.minY,box.maxY),
                com.codex.blacklight.util.MathCompat.clamp(point.z,box.minZ,box.maxZ));
    }
    public static Vec3 closestPoint(Vec3 point,LivingEntity target) {
        if(target instanceof AnimatedHurtBody hydra&&hydra.animatedHurtBody()){
            Vec3 best=null;double bestDist=Double.POSITIVE_INFINITY;
            for(var r:hydra.hurtRegions(0))for(var b:r.boxes()){
                var near=b.nearest(point);double d=point.distanceToSqr(near);
                if(d<bestDist){bestDist=d;best=near;}
            }
            return best!=null?best:target.position();
        }
        Vec3 result=target.getBoundingBox().getCenter();double best=Double.POSITIVE_INFINITY;
        for(var box:hitboxes(target)) {
            var candidate=closestPoint(point,box);double distance=point.distanceToSqr(candidate);
            if(distance<best){best=distance;result=candidate;}
        }
        return result;
    }
    /** Pursuit retains ordinary foot destinations, but approaches a boss's local
     * surface instead of dragging the attacker through it toward the root. */
    public static Vec3 positionNear(Vec3 point,LivingEntity target) {
        return multipart(target)?closestPoint(point,target):target.position();
    }
    public static double distanceSquared(Vec3 point,LivingEntity target) {
        if(AnimatedHurtBody.of(target)!=null)return point.distanceToSqr(closestPoint(point,target));
        double distance=Double.POSITIVE_INFINITY;
        for(var box:hitboxes(target))distance=Math.min(distance,distanceSquared(point,box));
        return distance;
    }
    public static double distanceSquared(Vec3 point,AABB box) {
        double x=com.codex.blacklight.util.MathCompat.clamp(point.x,box.minX,box.maxX),y=com.codex.blacklight.util.MathCompat.clamp(point.y,box.minY,box.maxY),z=com.codex.blacklight.util.MathCompat.clamp(point.z,box.minZ,box.maxZ);
        return point.distanceToSqr(new Vec3(x,y,z));
    }
    public static boolean inReach(ServerPlayer player,LivingEntity target,double range) {
        var selected=selectionFor(player,target);if(selected!=null&&selected.regional())return selected.distanceSquared(player)<=range*range+1e-6;
        return target!=null&&player.level()==target.level()&&distanceSquared(player.getEyePosition(),target)<=range*range+1e-6;
    }
    public static boolean visible(Player player,Vec3 from,AABB box) {
        return clearRay(player,from,closestPoint(from,box));
    }
    /** Bulletdive from any height: an airborne player may lock a visible target below inside the
     * horizontal view radius. Vertical distance is unbounded; the same rule keeps the lock (retainAltitudeLock). */
    public static boolean altitudeAcquirable(Player player,LivingEntity target,double range) {
        if(target==null||target.level()!=player.level()||player.onGround()||!selectable(player,target))return false;
        Vec3 eye=player.getEyePosition(),centre=target.getBoundingBox().getCenter();
        return BulletdiveSteering.retainAltitudeLock(player.position(),false,target.position(),range)
                &&Math.hypot(eye.x-centre.x,eye.z-centre.z)<=range&&visible(player,target);
    }
    public static boolean visibleWithinRange(Player player,LivingEntity target,double range) {
        var selected=selectionFor(player,target);if(selected!=null&&selected.regional())return selected.visibleWithinRange(player,range);
        if(target==null||target.level()!=player.level()||range<0)return false;
        Vec3 eye=player.getEyePosition();double limit=range*range+1e-6;
        if(target instanceof AnimatedHurtBody hydra&&hydra.animatedHurtBody())return hydraVisibleWithinRange(player,eye,hydra,limit);
        if(!multipart(target))return distanceSquared(eye,target)<=limit&&visible(player,target);
        // The exposed part must itself be in range: a hidden nearby foot must
        // not borrow visibility from an out-of-range wing on the other side.
        for(AABB box:hitboxes(target))if(distanceSquared(eye,box)<=limit){
            Vec3 point=visiblePoint(player,eye,box);
            if(point!=null&&eye.distanceToSqr(point)<=limit)return true;
        }
        return false;
    }
    /** A root column can be underground or between legs while a limb is visible.
     * Probe only points on the actual damage box, never its enclosing empty space. */
    private static Vec3 visiblePoint(Player player,Vec3 from,AABB box) {
        Vec3 nearest=closestPoint(from,box);
        if(clearRay(player,from,nearest))return nearest;
        Vec3 centre=box.getCenter();
        Vec3[] points={centre,new Vec3(box.minX,centre.y,centre.z),new Vec3(box.maxX,centre.y,centre.z),
                new Vec3(centre.x,box.minY,centre.z),new Vec3(centre.x,box.maxY,centre.z),
                new Vec3(centre.x,centre.y,box.minZ),new Vec3(centre.x,centre.y,box.maxZ)};
        Vec3 result=null;double best=Double.POSITIVE_INFINITY;
        for(Vec3 point:points){double distance=from.distanceToSqr(point);
            if(distance<best&&clearRay(player,from,point)){best=distance;result=point;}}
        return result;
    }
    /** Stable focus on the closest exposed body surface. Ordinary mob framing is unchanged. */
    private static boolean hydraVisibleWithinRange(Player player,Vec3 from,AnimatedHurtBody hydra,double limit){
        for(var r:hydra.hurtRegions(0))for(var b:r.boxes()){
            var nearest=b.nearest(from);
            if(from.distanceToSqr(nearest)>limit)continue;
            if(clearRay(player,from,nearest))return true;
            for(var p:b.points)if(from.distanceToSqr(p)<=limit&&clearRay(player,from,p))return true;
        }
        return false;
    }
    private static boolean hydraAnyVisible(Player player,Vec3 from,AnimatedHurtBody hydra){
        for(var r:hydra.hurtRegions(0))for(var b:r.boxes()){
            var nearest=b.nearest(from);
            if(clearRay(player,from,nearest))return true;
            for(var p:b.points)if(clearRay(player,from,p))return true;
        }
        return false;
    }
    private static Vec3 hydraClosestVisiblePoint(Player player,Vec3 from,AnimatedHurtBody hydra){
        Vec3 best=null;double bestDist=Double.POSITIVE_INFINITY;
        for(var r:hydra.hurtRegions(0))for(var b:r.boxes()){
            var nearest=b.nearest(from);
            double nd=from.distanceToSqr(nearest);
            if(nd>=bestDist)continue;
            if(clearRay(player,from,nearest)){best=nearest;bestDist=nd;continue;}
            for(var p:b.points){
                double pd=from.distanceToSqr(p);
                if(pd<bestDist&&clearRay(player,from,p)){best=p;bestDist=pd;}
            }
        }
        return best;
    }
    public static Vec3 lockPoint(Player player,LivingEntity target) {
        var selected=selectionFor(player,target);if(selected!=null&&selected.regional())return selected.point(player);
        if(target instanceof AnimatedHurtBody hydra&&hydra.animatedHurtBody()){
            var point=hydraClosestVisiblePoint(player,player.getEyePosition(),hydra);
            return point!=null?point:closestPoint(player.getEyePosition(),target);
        }
        if(!multipart(target))return target.getBoundingBox().getCenter();
        Vec3 eye=player.getEyePosition(),result=null;double best=Double.POSITIVE_INFINITY;
        for(AABB box:hitboxes(target)){
            if(distanceSquared(eye,box)>=best)continue;
            Vec3 point=visiblePoint(player,eye,box);
            if(point!=null&&eye.distanceToSqr(point)<best){result=point;best=eye.distanceToSqr(point);}
        }
        return result==null?closestPoint(eye,target):result;
    }
    public static boolean visibleContact(Player player,LivingEntity target,AABB contact) {
        if(target instanceof AnimatedHurtBody hydra&&hydra.animatedHurtBody()){
            var eye=player.getEyePosition();
            for(var r:hydra.hurtRegions(0))for(var b:r.boxes())if(b.touches(contact)&&clearRay(player,eye,b.contact(contact)))return true;
            return false;
        }
        if(!multipart(target))return visible(player,target);
        for(var box:hitboxes(target))if(box.intersects(contact)&&visible(player,player.getEyePosition(),box))return true;
        return false;
    }
    public static boolean clearRay(Player player,Vec3 from,Vec3 to) {
        return firstObstacle(player,from,to)==null;
    }

    /** The same loaded-only sight ray, including the blocking cell for exact hull tests. */
    public static BlockHitResult firstObstacle(Player player,Vec3 from,Vec3 to) {
        // Nothing can occupy block space above the dimension's build height.
        // Clip that empty prefix before DDA; a retained high-altitude lock must
        // not walk millions of air blocks on either logical side.
        double ceiling=player.level().getMaxBuildHeight();
        if(from.y>ceiling){
            if(to.y>=ceiling)return null;
            from=from.lerp(to,(from.y-ceiling)/(from.y-to.y));
        }
        BlockHitResult hit;
        if(player.level() instanceof net.minecraft.server.level.ServerLevel level) {
            // A visibility check must not synchronously generate chunks between
            // distant loaded players. Treat missing terrain as an opaque boundary.
            var blocks=BLOCK_GETTER.get().begin(level);
            try {
                hit=blocks.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
            } finally {
                blocks.end();
            }
        }else{
            hit=player.level().clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        }
        return hit.getType()==HitResult.Type.MISS?null:hit;
    }
    public static boolean visible(Player player,LivingEntity target) {
        var selected=selectionFor(player,target);if(selected!=null&&selected.regional())return selected.visibleWithinRange(player,Double.MAX_VALUE);
        if(target==null||target.level()!=player.level())return false;
        if(target instanceof AnimatedHurtBody hydra&&hydra.animatedHurtBody())return hydraAnyVisible(player,player.getEyePosition(),hydra);
        if(!multipart(target))return clearRay(player,player.getEyePosition(),target.getBoundingBox().getCenter());
        for(var box:hitboxes(target))if(visible(player,player.getEyePosition(),box))return true;
        return false;
    }
    public static double aimScore(ServerPlayer player,LivingEntity target) {
        if(target instanceof AnimatedHurtBody hydra&&hydra.animatedHurtBody()){
            var eye=player.getEyePosition();var look=player.getLookAngle();double best=-1;
            for(var r:hydra.hurtRegions(0))for(var b:r.boxes()){
                var nearest=b.nearest(eye);
                if(clearRay(player,eye,nearest)){
                    best=Math.max(best,look.dot(nearest.subtract(eye).normalize()));
                }else{
                    for(var p:b.points)if(clearRay(player,eye,p))best=Math.max(best,look.dot(p.subtract(eye).normalize()));
                }
            }
            return best;
        }
        if(!multipart(target))return player.getLookAngle().dot(target.getBoundingBox().getCenter().subtract(player.getEyePosition()).normalize());
        double best=-1;var eye=player.getEyePosition();
        for(var box:hitboxes(target))if(visible(player,eye,box)) {
            var delta=closestPoint(eye,box).subtract(eye);
            best=Math.max(best,delta.lengthSqr()<1e-6?1:player.getLookAngle().dot(delta.normalize()));
        }
        return best;
    }
}
