package com.codex.blacklight.combat;

import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.forge.PacketDistributor;
import com.codex.blacklight.network.PhysicalFeedbackPayload;
import com.codex.blacklight.registry.ModParticles;
import com.codex.blacklight.world.BossSiteData;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import java.util.UUID;

/** The airborne outbreak is played on the original site owner, including all three executions. */
public final class GoddessEncounter {
    public enum Action { FLYING, STAGGER, FALLING, DOWN, GRIPPED, EXTRACTING, RISING }
    private final EncounterMob boss;
    private final GoddessSceneClock scene = new GoddessSceneClock();
    private int sceneSequence;
    private long serverTickOffset;
    private boolean receivedTimeline;
    public final GoddessAttacks attacks;
    private final GoddessVitals life = new GoddessVitals();
    private Action action = Action.FLYING;
    private UUID actor;
    private Vec3 grabFrom=Vec3.ZERO;
    static final int EXTRACTION_TICKS = 139;
    private int gripLead;
    private float gripYaw;

    private static final java.util.Map<net.minecraft.world.level.Level, java.util.Set<EncounterMob>> CLIENT_ACTIVE = new java.util.WeakHashMap<>();
    public void trackClient() {
        if (boss.level().isClientSide && !boss.isRemoved() && active())
            CLIENT_ACTIVE.computeIfAbsent(boss.level(), ignored -> java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>())).add(boss);
    }
    public static boolean hasClientActive(net.minecraft.world.level.Level level) {
        var set = CLIENT_ACTIVE.get(level);
        if (set == null || set.isEmpty()) return false;
        set.removeIf(b -> b.isRemoved() || b.level() != level || !b.goddess.active());
        return !set.isEmpty();
    }
    public static void clearClientTracker(net.minecraft.world.level.Level level) { CLIENT_ACTIVE.remove(level); }
    public static void clearAllClientTrackers() { CLIENT_ACTIVE.clear(); }

    public static EncounterMob paired(Player p){
        return actorOwner(p, false);
    }
    public static EncounterMob actorOwner(Player p, boolean includeGrip){
        if (p.level().isClientSide) {
            var set = CLIENT_ACTIVE.get(p.level());
            if (set == null || set.isEmpty()) return null;
            for (var it = set.iterator(); it.hasNext();) {
                var b = it.next();
                if (b.isRemoved() || b.level() != p.level() || !b.goddess.active()) { it.remove(); continue; }
                if (b.distanceToSqr(p) <= 78.0 * 78.0
                        && (b.goddess.action() == Action.EXTRACTING || includeGrip && b.goddess.action() == Action.GRIPPED)
                        && b.goddess.isActor(p)) return b;
            }
            return null;
        }
        return p.level().getEntitiesOfClass(EncounterMob.class,p.getBoundingBox().inflate(76),b->b.goddess.active() &&
                (b.goddess.action()==Action.EXTRACTING || includeGrip && b.goddess.action()==Action.GRIPPED) && b.goddess.isActor(p)).stream().findFirst().orElse(null);
    }
    boolean isActor(Player p){
        if(!boss.level().isClientSide)return p.getUUID().equals(actor);
        var state=boss.goddessData();return state.hasUUID("Actor")&&state.getUUID("Actor").equals(p.getUUID());
    }
    private boolean initialized, committed;
    private long formedAt=-1;
    private int age, part, previousMask;
    private float facing, entryYaw, fallFrom;
    private boolean staggerLocked;
    static final int LOWER_TICKS = 20, OPEN_TICKS = 80, RECOVER_TICKS = 24;
    private static float fraction(float value) { return Float.isFinite(value) ? Math.max(0, Math.min(1, value)) : 0F; }
    private static float ease(float t) {
        t = fraction(t);
        return t*t*(3-2*t);
    }
    private static float gripBlend(Action action, int lead, float ticks) {
        return ease((action==Action.GRIPPED ? Math.min(6,ticks) : lead+ticks)/12F);
    }
    private int confirmedGripLead() {
        return boss.level().isClientSide ? boss.goddessData().getInt("GripLead") : gripLead;
    }
    static float actorBlend(Action action, int lead, float ticks) {
        return gripBlend(action,lead,ticks) * (action==Action.GRIPPED ? 1 : ease((EXTRACTION_TICKS-ticks)/10F));
    }
    public float actorBlend(float partial) {
        return actorBlend(action(),confirmedGripLead(),age(partial));
    }
    public float actorFacing(float partial, float ordinaryYaw) {
        float target = GoddessActor.yaw(boss, partial);
        if (action() == Action.GRIPPED) return net.minecraft.util.Mth.rotLerp(gripBlend(action(),confirmedGripLead(),age(partial)), ordinaryYaw, target);
        var data = boss.goddessData();
        float start = boss.level().isClientSide ? (data.contains("GripYaw") ? data.getFloat("GripYaw") : target) : gripYaw;
        // The actor hands back the final heading. Feeding stale locomotion yaw into the release
        // rotates the body again every tick even when the player has supplied no turn input.
        return net.minecraft.util.Mth.rotLerp(gripBlend(action(),confirmedGripLead(),age(partial)), start, target);
    }
    public float lowered(float partial) {
        float t = age(partial);
        return switch (action()) {
            case FLYING -> 0;
            case STAGGER -> Math.min(fraction(t / LOWER_TICKS), fraction((LOWER_TICKS + OPEN_TICKS + RECOVER_TICKS - t) / RECOVER_TICKS));
            case FALLING -> {
                float start = boss.level().isClientSide ? boss.goddessData().getFloat("FallFrom") : fallFrom;
                yield start + (1 - start) * fraction(t / 38F);
            }
            case RISING -> 1 - fraction(t / 50F);
            default -> 1;
        };
    }
    private double lift, fallEntryLift;
    private Vec3 approach;
    public Vec3 approach(){return approach;}
    float braceTilt(float partial) {
        if(action()==Action.STAGGER) return lowered(partial);
        if(action()!=Action.FALLING) return 0;
        float start=boss.level().isClientSide ? boss.goddessData().getFloat("FallFrom") : fallFrom;
        float t=fraction(age(partial)/38F);
        return start*(1-t*t*(3-2*t));
    }
    public double lift(float partial){
        double dy=boss.level().isClientSide?boss.goddessData().getDouble("LandingLift"):lift;
        if(action()==Action.FALLING) {
            double from=boss.level().isClientSide?boss.goddessData().getDouble("FallEntryLift"):fallEntryLift;
            return from+(dy-from)*fraction(age(partial)/38F);
        }
        return dy * lowered(partial);
    }
    private void site(int exposed){
        var site=GoddessLanding.find(boss,exposed,facing,false);
        if(site!=null){facing=site.yaw();lift=site.lift();approach=site.approach();}
        else {lift=0;approach=null;}
    }
    private record SurfaceSample(long tick,float partial,Vec3 origin,float yaw,int pose,int mask,Action action,CompoundTag snapshot,
                                 java.util.List<HydraContact.Region> regions) {}
    private final SurfaceSample[] skin = new SurfaceSample[3];
    public java.util.List<HydraContact.Region> regions(Vec3 origin,float partial){
        int slot=partial==0?0:partial==1?1:2;
        var cached=skin[slot];
        long tick=boss.level().getGameTime();
        float yaw=facing(partial);
        int frame=(int)age(0),mask=removed();
        var action=action();
        var snapshot=boss.goddessData();
        if(cached!=null && cached.snapshot==snapshot && cached.tick==tick && cached.partial==partial && cached.origin.equals(origin)
                && cached.yaw==yaw && cached.pose==frame && cached.mask==mask && cached.action==action)return cached.regions;
        var result=GoddessRig.regions(boss,origin,partial);
        skin[slot]=new SurfaceSample(tick,partial,origin,yaw,frame,mask,action,snapshot,result);
        return result;
    }

    public GoddessEncounter(EncounterMob boss) { this.boss = boss; this.attacks = new GoddessAttacks(boss); }
    public boolean active() { return boss.greeneOutbreak() && boss.greeneBattle().armourWave() > 1; }
    public int removed() { return boss.level().isClientSide ? boss.goddessData().getInt("Removed") : life.removed(); }
    public int part() { return boss.level().isClientSide ? boss.goddessData().getInt("Part") : part; }
    public int poseMask() {
        return action() == Action.EXTRACTING || action() == Action.RISING
                ? (boss.level().isClientSide ? boss.goddessData().getInt("Before") : previousMask) : removed();
    }
    public Action action() {
        if (!boss.level().isClientSide) return action;
        return readAction(boss.goddessData());
    }
    private static Action readAction(CompoundTag tag) {
        int index = tag.getInt("Action");
        return index >= 0 && index < Action.values().length ? Action.values()[index] : Action.FLYING;
    }
    public float age(float partial) {
        return boss.level().isClientSide ? scene.age(boss.tickCount, partial) : age + partial;
    }
    public void receiveTimeline(CompoundTag data) {
        if (!data.contains("Start")) return;
        long published = data.getLong("Start") + data.getInt("Age");
        long observed = Math.max(published, boss.level().getGameTime());
        if (!receivedTimeline) {
            serverTickOffset = observed - boss.tickCount;
            receivedTimeline = true;
        }
        scene.synchronize(data.getInt("SceneSequence"), data.getInt("Action"), data.getLong("Start"), observed, boss.tickCount);
        attacks.receiveTimeline(data.getCompound("Offense"), observed);
        trackClient();
    }
    long visualServerTick() {
        return boss.tickCount + serverTickOffset;
    }
    public float facing(float partial) {
        if(action()==Action.FLYING && attacks.move()==GoddessAttacks.Move.RUSH)return attacks.rush.bodyYaw(attacks.age(partial));
        if (action() == Action.FLYING) return net.minecraft.util.Mth.rotLerp(partial,boss.yBodyRotO,boss.yBodyRot);
        var data = boss.goddessData();
        float start = boss.level().isClientSide ? data.getFloat("EntryYaw") : entryYaw;
        float end = boss.level().isClientSide ? data.getFloat("Facing") : facing;
        return net.minecraft.util.Mth.rotLerp(action()==Action.FALLING ? fraction(age(partial)/38F) : lowered(partial), start, end);
    }
    public boolean terminal() { return life.finished(); }
    public boolean headExtractionComplete() {
        return active() && life.finished() && action==Action.EXTRACTING && part==GoddessVitals.HEAD
                && committed && age>=EXTRACTION_TICKS;
    }
    public boolean zeroOnBar() { return (removed() & 3) == 3 && part() == GoddessVitals.HEAD && action()!=Action.FLYING && action()!=Action.STAGGER && action()!=Action.RISING; }
    public boolean damageable() { return action() == Action.FLYING || action() == Action.STAGGER; }

    public void born() {
        formedAt=boss.level().getGameTime();
        initialized = true;
        life.restore(0,false,0);
        boss.spider.synchronizeShellHealth();
        boss.setHealth(boss.getMaxHealth());
        change(Action.FLYING);
    }
    private void migrate() {
        float fraction = boss.getHealth()/boss.getMaxHealth();
        boss.spider.synchronizeShellHealth();
        initialized = true;
        float hp = life.healthAfterHit(boss.getMaxHealth(), fraction * boss.getMaxHealth());
        boss.setHealth(hp);
        if (life.waiting()) fall();
        else change(Action.FLYING);
    }
    public float healthWrite(float proposed) {
        return life.healthAfterHit(boss.getHealth(),proposed);
    }
    public void paid(float amount) {
        if (!damageable() || amount <= 0) return;
        boss.setHealth(healthWrite(boss.getHealth()-amount));
        afterDamage();
    }
    public void afterDamage() {
        if (life.waiting() && damageable()) fall();
    }
    private int nextPart() {
        if ((removed() & GoddessVitals.LEFT_ARM) == 0) return GoddessVitals.LEFT_ARM;
        return (removed() & GoddessVitals.RIGHT_ARM) == 0 ? GoddessVitals.RIGHT_ARM : GoddessVitals.HEAD;
    }
    int supportingWrist() {
        return switch (nextPart()) {
            case GoddessVitals.LEFT_ARM -> 5;
            case GoddessVitals.RIGHT_ARM -> 9;
            default -> -1;
        };
    }
    public boolean groundWeakSpot(net.minecraft.world.damagesource.DamageSource source, HydraHurtContact.Contact hit) {
        boolean inverted=action==Action.FLYING && attacks.move()==GoddessAttacks.Move.INVERTED_ACID && attacks.crown.acting()
                && attacks.age(0)>=GoddessCrownCast.OPEN && attacks.age(0)<GoddessCrownCast.RISE && hit!=null && GoddessRig.PARTS.get(0).equals(hit.bone());
        boolean staggered=action==Action.STAGGER && age>=LOWER_TICKS && age<LOWER_TICKS+OPEN_TICKS;
        if ((!staggered && !inverted) || hit == null
                || !(source.getDirectEntity() instanceof ServerPlayer player)) return false;
        if (!player.onGround() && (player.getDeltaMovement().y > .01
                || !player.level().getBlockCollisions(player,player.getBoundingBox().move(0,-.04,0)).iterator().hasNext())) return false;
        int slot = GoddessRig.PARTS.indexOf(hit.bone());
        if (!groundOpening(slot)) return false;
        double reach = player.getAttributeValue(net.minecraftforge.common.ForgeMod.ENTITY_REACH.get()) + 0.5;
        return player.getEyePosition().distanceToSqr(hit.point()) <= reach * reach
                && HydraHurtContact.clear(boss, player.getEyePosition(), hit.point());
    }
    boolean groundOpening(int slot) {
        int wrist=supportingWrist();
        return slot==0 || slot==1 || wrist>=0 && slot>=wrist-1 && slot<=wrist+1;
    }
    public void rockImpact(com.codex.blacklight.entity.ThrownBlock rock, HydraHurtContact.Contact hit) {
        if (hit==null || !rock.chargedImpact() || !(rock.getOwner() instanceof ServerPlayer thrower)) return;
        int highlighted=attacks.strainingSlot();
        if (highlighted>=0 && GoddessRig.PARTS.get(highlighted).equals(hit.bone())) stagger(hit,thrower);
    }
    public void aerialImpact(HydraHurtContact.Contact hit) {
        if (hit != null && attacks.strainingSlot() == GoddessRig.PARTS.indexOf(hit.bone()) && attacks.strainingSlot() >= 0) stagger(hit);
    }
    void finishedAttack() { staggerLocked = false; }
    void stagger(HydraHurtContact.Contact hit) { stagger(hit,boss.level().getNearestPlayer(boss,112)); }
    private void stagger(HydraHurtContact.Contact hit, Player opponent) {
        if (action != Action.FLYING || life.waiting() || staggerLocked) return;
        var landing = GoddessLanding.forStagger(boss, boss.yBodyRot,opponent);
        if (landing == null) {
            // A player can remove the entire floor. A genuine counter still interrupts the cast.
            staggerLocked = true;
            attacks.cancel();
            SpiderFoley.play(boss, hit.point(), SpiderFoley.Cue.STRAIN, 1.6F);
            return;
        }
        entryYaw = boss.yBodyRot;
        facing = landing.yaw();
        lift = landing.lift();
        approach = landing.approach();
        staggerLocked = true;
        attacks.cancel();
        change(Action.STAGGER);
        SpiderFoley.play(boss, hit.point(), SpiderFoley.Cue.STRAIN, 1.6F);
    }
    private void fall() {
        boolean continuing = action == Action.STAGGER;
        fallFrom = continuing ? lowered(0) : 0;
        fallEntryLift = lift(0);
        entryYaw = facing(0);
        attacks.cancel();
        boss.cancelAttack();
        previousMask = life.removed();
        part = nextPart();
        facing=entryYaw;
        site(part);
        change(Action.FALLING);
        boss.playSound(SoundEvents.RAVAGER_ROAR, 2F,.65F);
    }
    private void change(Action next) {
        sceneSequence++;
        action = next;
        age = 0;
        publish();
    }
    /** Validate both presses against the same exposed part and player, including after a reconnect. */
    public static boolean input(ServerPlayer player,boolean confirm) {
        var nearby = player.level().getEntitiesOfClass(EncounterMob.class, player.getBoundingBox().inflate(70),
                mob -> mob.goddess.active() && (mob.goddess.action == Action.DOWN || mob.goddess.action == Action.GRIPPED));
        for (var mob : nearby) {
            var fight = mob.goddess;
            if (fight.action == Action.GRIPPED && player.getUUID().equals(fight.actor)) {
                if (!confirm || !fight.nearPart(player)) fight.release();
                else {
                    fight.committed = false;
                    fight.grabFrom=player.position();
                    fight.gripLead = Math.min(6, fight.age);
                    fight.gripYaw = player.yBodyRot;
                    fight.change(Action.EXTRACTING);
                    player.displayClientMessage(Component.empty(),true);
                }
                return true;
            }
            if (!confirm && fight.action == Action.DOWN && fight.nearPart(player)) {
                fight.actor = player.getUUID();
                BossSiteData.participant(mob,player);
                fight.change(Action.GRIPPED);
                player.displayClientMessage(Component.translatable("message.blacklight.goddess_confirm",Component.keybind("key.use")),true);
                return true;
            }
        }
        return false;
    }
    private boolean nearPart(Player player) {
        return !player.isSpectator() && player.isAlive() && GoddessRig.reachable(boss,player,part);
    }
    private void release() {
        actor=null;
        change(Action.DOWN);
    }
    public void tick() {
        if (!initialized) { migrate(); return; }
        age++;
        if (action == Action.FLYING) attacks.tick();
        var player = actor == null ? null : boss.level().getPlayerByUUID(actor);
        if (action == Action.FALLING && age >= 38) {
            change(Action.DOWN);
            boss.playSound(SoundEvents.GENERIC_EXPLODE,2,.65F);
        } else if (action == Action.DOWN) {
            if (approach == null) {
                if (age > 0 && age % 40 == 0) {
                    site(part);
                    if (approach != null) publish();
                }
                if (approach == null && age >= 160) change(Action.RISING);
            }
        } else if (action == Action.GRIPPED && (player == null || !nearPart(player) || age >= 100)) release();
        else if (action == Action.EXTRACTING) tickExecution(player);
        else if (action == Action.RISING && age >= 50) {
            if (life.waiting() && GoddessLanding.find(boss, nextPart(), facing, false) != null) fall();
            else change(Action.FLYING);
        } else if (action == Action.STAGGER) {
            if (age == LOWER_TICKS && approach != null) SpiderFoley.ground(boss,approach,1.8F,SpiderFoley.Cue.BRACE);
            if (age >= LOWER_TICKS + OPEN_TICKS + RECOVER_TICKS) change(Action.FLYING);
        }
        if (action == Action.DOWN && age % 20 == 1) {
            for (var p : boss.level().players()) if (nearPart(p))
                p.displayClientMessage(Component.translatable("message.blacklight.goddess_grab",Component.keybind("key.blacklight.grab")),true);
        }
    }
    public Vec3 actorPosition(float partial){
        Vec3 origin=grabFrom;
        if(boss.level().isClientSide){
            var data=boss.goddessData();
            origin=new Vec3(data.getDouble("GripX"),data.getDouble("GripY"),data.getDouble("GripZ"));
        }
        float t=fraction(age(partial)/12F);
        return origin.lerp(GoddessActor.point(boss,0,partial),t*t*(3-2*t));
    }
    // Terrain correction for the authored feet. Sweep a short ramp around a ledge so a low
    // floor crossing cannot freeze the actor for several metres and then teleport them free.
    private Vec3 supportedActorPosition(Player p,float partial){
        Vec3 at=actorPosition(partial);
        var box=p.getBoundingBox().move(at.subtract(p.position()));
        var feet=new net.minecraft.world.phys.AABB(box.minX-1.6,box.minY-.08,box.minZ-1.6,
                box.maxX+1.6,box.minY+1.65,box.maxZ+1.6);
        double y=at.y;
        for(var shape:p.level().getBlockCollisions(p,feet)){
            for(var step:shape.toAabbs()){
                double height=step.maxY-at.y;
                if(height<=0 || height>1.65 || step.minY>at.y+.55)continue;
                double dx=Math.max(0,Math.max(box.minX-step.maxX,step.minX-box.maxX));
                double dz=Math.max(0,Math.max(box.minZ-step.maxZ,step.minZ-box.maxZ));
                y=Math.max(y,step.maxY-Math.hypot(dx,dz));
            }
        }
        var target=new Vec3(at.x,y,at.z);
        return p.level().getBlockCollisions(p,box.move(0,y-at.y,0)).iterator().hasNext()?null:target;
    }
    public Vec3 drawnActorOffset(Player p,float partial){
        var to=supportedActorPosition(p,partial);
        return to==null?Vec3.ZERO:to.subtract(p.getPosition(partial));
    }
    public void placeActor(Player p){
        if(action()!=Action.EXTRACTING || !isActor(p) || !p.isAlive())return;
        Vec3 next=supportedActorPosition(p,0);
        if(next!=null){
            p.setPos(next.x,next.y,next.z);
            if(p instanceof ServerPlayer server)GoddessHeldMovement.commit(server,boss);
        }
        p.setDeltaMovement(Vec3.ZERO);p.fallDistance=0;
        float yaw=actorFacing(0,p.yBodyRot);
        p.setYRot(yaw);p.yBodyRot=yaw;p.yHeadRot=yaw;
    }
    private void sendExecutionFeedback(Player player, PhysicalFeedbackPayload.Effect effect, float intensity) {
        if (player instanceof ServerPlayer server && server.isAlive()) {
            PacketDistributor.sendToPlayer(server, new PhysicalFeedbackPayload(effect, intensity));
        }
        if (boss.level() instanceof ServerLevel srv) {
            float nearbyIntensity = intensity * 0.65F;
            for (ServerPlayer other : srv.players()) {
                if (other != player && other.isAlive() && other.distanceToSqr(boss) <= 28.0D * 28.0D) {
                    PacketDistributor.sendToPlayer(other, new PhysicalFeedbackPayload(effect, nearbyIntensity));
                }
            }
        }
    }
    private Vec3 rupturePoint(int stage) {
        int joint = stage == 0 ? 7 : stage == 1 ? 21 : 0;
        int capTick = Math.min(age, GoddessExecutionCurve.separationTick(stage));
        float frame = 80F + GoddessExecutionCurve.executionDelta(stage, capTick);
        var offset = stage == 2 ? new Vector3f(-.14974F, 1.05882F, -.93772F) : new Vector3f();
        var local = GoddessRig.executionOffset(stage, joint, frame)
                .mul(GoddessRig.idle(joint, 0))
                .transformPosition(offset);
        return boss.position().add(new Vec3(GoddessRig.root(boss, 0).transformPosition(local)));
    }
    private void tickExecution(Player player) {
        if (!committed && (player == null || player.isRemoved() || !player.isAlive() || player.isSpectator())) { release(); return; }
        if(player instanceof ServerPlayer p && p.isAlive())placeActor(p);
        int stage=Integer.bitCount(previousMask & 3);
        float power=GoddessExecutionCurve.stagePower(stage);
        int braceTick=GoddessExecutionCurve.braceTick(stage);
        int tearTick=GoddessExecutionCurve.tearTick(stage);
        int separationTick=GoddessExecutionCurve.separationTick(stage);
        Vec3 glovePos=GoddessActor.point(boss,1,0);
        Vec3 rupturePos=rupturePoint(stage);
        Vec3 playerPos=player!=null?player.position():GoddessActor.point(boss,0,0);
        Vec3 pullDir=glovePos.subtract(rupturePos);

        if (age == braceTick) {
            SpiderFoley.play(boss,glovePos,SpiderFoley.Cue.CATCH,1.55F);
            SpiderFoley.ground(boss,playerPos,1.35F*power,SpiderFoley.Cue.BRACE);
            sendExecutionFeedback(player,PhysicalFeedbackPayload.Effect.SHIELD_BRACE,0.72F*power);
        } else if (age > braceTick && age < tearTick) {
            if (age == braceTick + 9 || age == tearTick - 7) {
                SpiderFoley.play(boss,glovePos,SpiderFoley.Cue.STRAIN,1.48F);
                if (player != null) TerrainImpactEffects.heldBodyFloor(player, 5);
            }
            for (int ti = 0; ti < GoddessExecutionCurve.TUG_COUNT; ti++) {
                if (age == GoddessExecutionCurve.tugTick(stage, ti)) {
                    SpiderFoley.play(boss,rupturePos,ti == 0 ? SpiderFoley.Cue.STRAIN : SpiderFoley.Cue.TEAR,(1.55F+0.25F*ti)*power);
                    SpiderFoley.strands(boss,rupturePos,pullDir,10);
                    if (player != null) TerrainImpactEffects.heldBodyFloor(player, 6);
                    if (boss.level() instanceof ServerLevel level) {
                        level.sendParticles(ModParticles.BIOMASS_SLASH.get(),rupturePos.x,rupturePos.y,rupturePos.z,8,.28,.28,.28,.12);
                    }
                    sendExecutionFeedback(player,PhysicalFeedbackPayload.Effect.MUSCLE_IMPACT,(0.85F+0.15F*ti)*power);
                }
            }
            if ((age - braceTick) % 3 == 0 && boss.level() instanceof ServerLevel level) {
                SpiderFoley.strands(boss,rupturePos,pullDir,6);
                level.sendParticles(ModParticles.BIOMASS_SLASH.get(),rupturePos.x,rupturePos.y,rupturePos.z,4,.22,.22,.22,.08);
            }
        } else if (age == tearTick) {
            SpiderFoley.play(boss,rupturePos,SpiderFoley.Cue.TEAR,2.0F);
            SpiderFoley.play(boss,rupturePos,SpiderFoley.Cue.RUPTURE,1.6F);
            SpiderFoley.strands(boss,rupturePos,pullDir,16);
            if (boss.level() instanceof ServerLevel level) {
                level.sendParticles(ModParticles.BIOMASS_SLASH.get(),rupturePos.x,rupturePos.y,rupturePos.z,14,.32,.32,.32,.14);
                level.sendParticles(ParticleTypes.CRIMSON_SPORE,rupturePos.x,rupturePos.y,rupturePos.z,18,.35,.3,.35,.12);
                level.sendParticles(ModParticles.IMPACT_SMOKE.get(),rupturePos.x,rupturePos.y,rupturePos.z,6,.25,.2,.25,.05);
            }
            sendExecutionFeedback(player,PhysicalFeedbackPayload.Effect.BOSS_WEAK,1.05F*power);
        }

        if (!committed && age >= separationTick) {
            previousMask = life.removed();
            float hp = life.absorb(part,boss.getHealth());
            committed = true;
            boss.setHealth(Math.max(1,hp));
            SpiderFoley.play(boss,rupturePos,SpiderFoley.Cue.FRACTURE,1.85F);
            SpiderFoley.play(boss,rupturePos,SpiderFoley.Cue.RUPTURE,1.9F);
            SpiderFoley.ground(boss,playerPos,1.95F*power,SpiderFoley.Cue.PLANT);
            SpiderFoley.strands(boss,rupturePos,pullDir,24);
            if (boss.level() instanceof ServerLevel level) {
                if (!boss.isSilent()) level.playSound(null,rupturePos.x,rupturePos.y,rupturePos.z,
                        SoundEvents.GENERIC_EXPLODE,SoundSource.HOSTILE,0.95F*power,0.58F);
                level.sendParticles(ModParticles.DESTRUCTION_BURST.get(),rupturePos.x,rupturePos.y,rupturePos.z,6,.28,.28,.28,.08);
                level.sendParticles(ModParticles.SPRINT_SHOCKWAVE.get(),rupturePos.x,rupturePos.y,rupturePos.z,2,.1,.1,.1,.02);
                level.sendParticles(ModParticles.BIOMASS_SLASH.get(),rupturePos.x,rupturePos.y,rupturePos.z,20,.42,.42,.42,.18);
                level.sendParticles(ModParticles.IMPACT_SMOKE.get(),rupturePos.x,rupturePos.y,rupturePos.z,10,.35,.28,.35,.07);
            }
            sendExecutionFeedback(player,PhysicalFeedbackPayload.Effect.BOSS_BREAK,1.38F*power);
            publish();
        }

        for (int i = 0; i < GoddessExecutionCurve.GULP_COUNT; i++) {
            if (age == GoddessExecutionCurve.gulpTick(stage, i)) {
                SpiderFoley.play(boss,glovePos,SpiderFoley.Cue.GULP,1.50F+0.16F*i);
                SpiderFoley.strands(boss,rupturePos.lerp(glovePos,0.55),pullDir,10+4*i);
                if (boss.level() instanceof ServerLevel level) {
                    level.sendParticles(ModParticles.BIOMASS_SLASH.get(),glovePos.x,glovePos.y,glovePos.z,8+4*i,.25,.25,.25,.10);
                    if (i == GoddessExecutionCurve.GULP_COUNT - 1) {
                        level.sendParticles(ModParticles.SPRINT_SHOCKWAVE.get(),glovePos.x,glovePos.y,glovePos.z,2,.12,.12,.12,.03);
                        level.sendParticles(ModParticles.DESTRUCTION_BURST.get(),glovePos.x,glovePos.y,glovePos.z,4,.22,.22,.22,.06);
                    }
                }
                if (i == GoddessExecutionCurve.GULP_COUNT - 1) {
                    SpiderFoley.ground(boss,playerPos,1.42F*power,SpiderFoley.Cue.BRACE);
                    sendExecutionFeedback(player,stage==2?PhysicalFeedbackPayload.Effect.BOSS_BREAK:PhysicalFeedbackPayload.Effect.HAMMER_IMPACT,
                            (stage==2?1.45F:1.15F)*power);
                } else {
                    sendExecutionFeedback(player,PhysicalFeedbackPayload.Effect.CHARGE_SURGE,(0.78F+0.16F*i)*power);
                }
            }
        }

        if (age < EXTRACTION_TICKS) return;
        // The paired actor is driven on both sides during the shot. Send one final authoritative position.
        if(player instanceof ServerPlayer p)GoddessHeldMovement.release(p,boss);
        if (life.finished()) {
            var source = player == null ? boss.damageSources().generic() : boss.damageSources().playerAttack(player);
            boss.setHealth(0);
            boss.die(source);
            if (boss.isAlive()) {
                life.restore(life.removed() & ~GoddessVitals.HEAD, false, 0);
                boss.setHealth(Math.max(1F, boss.getHealth()));
                actor = null;
                committed = false;
                change(Action.RISING);
            }
        } else {
            actor=null;
            committed=false;
            // Carry-over damage can queue another fall. Finish this rise before starting its fall track.
            change(Action.RISING);
        }
    }
    void publish() {
        var tag = save();
        tag.putLong("Start",boss.level().getGameTime()-age);
        boss.goddessData(tag);
    }
    public CompoundTag save() {
        var t=new CompoundTag();
        t.put("Offense",attacks.save());
        t.putBoolean("Initialized",initialized);
        if(formedAt>=0)t.putLong("FormedAt",formedAt);
        t.putInt("Action",action.ordinal());
        t.putInt("SceneSequence",sceneSequence);
        t.putInt("Age",age);
        t.putInt("Part",part);
        t.putInt("Removed",life.removed());
        t.putInt("Before",previousMask);
        t.putInt("GripLead",gripLead);
        t.putFloat("GripYaw",gripYaw);
        t.putFloat("Remainder",life.remainder());
        t.putBoolean("Waiting",life.waiting());
        t.putBoolean("Committed",committed);
        t.putBoolean("StaggerLocked",staggerLocked);
        t.putFloat("EntryYaw",entryYaw);
        t.putFloat("FallFrom",fallFrom);t.putDouble("FallEntryLift",fallEntryLift);
        t.putFloat("Facing",facing);t.putDouble("LandingLift",lift);
        if(approach!=null){t.putDouble("FloorX",approach.x);t.putDouble("FloorY",approach.y);t.putDouble("FloorZ",approach.z);}
        if (actor!=null){t.putUUID("Actor",actor);t.putDouble("GripX",grabFrom.x);t.putDouble("GripY",grabFrom.y);t.putDouble("GripZ",grabFrom.z);}
        return t;
    }
    public void load(CompoundTag t) {
        attacks.load(t.getCompound("Offense"));
        initialized=t.getBoolean("Initialized");
        formedAt=t.contains("FormedAt")?t.getLong("FormedAt"):-1;
        action=readAction(t);
        sceneSequence=t.getInt("SceneSequence");
        age=Math.max(0,t.getInt("Age"));
        part=t.getInt("Part");
        previousMask=t.getInt("Before") & 7;
        gripLead=Math.max(0,Math.min(6,t.getInt("GripLead")));
        float loadedFacing=t.getFloat("Facing");
        facing=Float.isFinite(loadedFacing)?loadedFacing:0F;
        double loadedLift=t.getDouble("LandingLift");
        lift=Double.isFinite(loadedLift)?loadedLift:0D;
        float loadedGripYaw=t.contains("GripYaw")?t.getFloat("GripYaw"):facing;
        gripYaw=Float.isFinite(loadedGripYaw)?loadedGripYaw:facing;
        staggerLocked=t.getBoolean("StaggerLocked") || action==Action.STAGGER;
        float loadedEntryYaw=t.contains("EntryYaw")?t.getFloat("EntryYaw"):facing;
        entryYaw=Float.isFinite(loadedEntryYaw)?loadedEntryYaw:facing;
        fallFrom=fraction(t.getFloat("FallFrom"));
        double loadedFallEntry=t.contains("FallEntryLift")?t.getDouble("FallEntryLift"):lift*fallFrom;
        fallEntryLift=Double.isFinite(loadedFallEntry)?loadedFallEntry:0D;
        if(t.contains("FloorX")){
            double fx=t.getDouble("FloorX"),fy=t.getDouble("FloorY"),fz=t.getDouble("FloorZ");
            approach=Double.isFinite(fx)&&Double.isFinite(fy)&&Double.isFinite(fz)?new Vec3(fx,fy,fz):null;
        }else approach=null;
        committed=t.getBoolean("Committed");
        actor=t.hasUUID("Actor") ? t.getUUID("Actor") : null;
        double gx=t.getDouble("GripX"),gy=t.getDouble("GripY"),gz=t.getDouble("GripZ");
        grabFrom=Double.isFinite(gx)&&Double.isFinite(gy)&&Double.isFinite(gz)?new Vec3(gx,gy,gz):Vec3.ZERO;
        life.restore(t.getInt("Removed"), t.getBoolean("Waiting"), t.getFloat("Remainder"));
        publish();
    }
}
