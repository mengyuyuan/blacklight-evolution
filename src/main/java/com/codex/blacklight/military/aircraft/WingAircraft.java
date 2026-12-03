package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.city.HarborCondition;
import com.codex.blacklight.city.HarborLayout;
import com.codex.blacklight.city.MilitaryCampaignData;
import com.codex.blacklight.city.ReliefAirfield;
import com.codex.blacklight.city.UrbanSurvey;
import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.EncounterKind;
import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.ArtilleryFireSupport;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.ReconFireNet;
import com.codex.blacklight.military.logistics.OrdnanceType;
import com.codex.blacklight.military.logistics.TheaterOrdnanceLedger;
import com.codex.blacklight.military.vehicle.VehicleRegistry;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Fixed-wing military sortie aircraft (F-35A/C fighter & A-10C attacker) with real multi-pylon
 * ordnance stores, disciplined sortie passes (never loitering/bombing endlessly), honest base/carrier
 * rearm cycles, and a 5-tier emergency diversion/last-stand/exfil policy when home carriers sink
 * or airfields fall (zero infinite hover deadlocks).
 */
public final class WingAircraft extends PathfinderMob {
    public enum Leg { BERTH, LAUNCH, OUT, ATTACK_RUN, HOME, LAND, REARMING, DIVERTING, LAST_STAND, EXFIL }

    private Leg leg = Leg.BERTH;
    private final boolean fighter;
    private final WingOrdnanceLoadout loadout;
    private static final EntityDataAccessor<Boolean> DECK =
            SynchedEntityData.defineId(WingAircraft.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> GEAR =
            SynchedEntityData.defineId(WingAircraft.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<CompoundTag> ORDNANCE_SYNC =
            SynchedEntityData.defineId(WingAircraft.class, EntityDataSerializers.COMPOUND_TAG);

    private int lastGear = 12;
    private boolean afloat;
    private boolean signalPrepared;
    private BlockPos berth, goal, alternate;
    private String divertedNodeId = "";
    private Vec3 exfilDir;
    private int attackPassesDone;
    private int attackCooldown;
    private int rearmTicks;
    private int stuckTicks;
    private boolean lastStandUsed;
    private static FlightDeck decks;
    private UUID hull;
    private BlockPos slot;
    private double cruiseY;

    public static void installDecks(FlightDeck provider) { decks = provider; }

    public WingAircraft(EntityType<? extends WingAircraft> type, Level level, boolean fighter) {
        super(type, level);
        this.fighter = fighter;
        this.loadout = new WingOrdnanceLoadout(fighter);
        setNoGravity(true);
        setPersistenceRequired();
        if (!level.isClientSide) syncLoadout();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(DECK, false);
        b.define(GEAR, 12);
        b.define(ORDNANCE_SYNC, new CompoundTag());
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 80)
                .add(Attributes.MOVEMENT_SPEED, 0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1);
    }

    public float gear(float partial) { return Mth.lerp(partial, lastGear, entityData.get(GEAR)) / 12f; }
    public UUID hull() { return hull; }
    public boolean fighter() { return fighter; }
    public boolean fleet() { return entityData != null && entityData.get(DECK); }
    public Airframe airframe() { return Airframe.of(fighter, fleet()); }
    public UUID crewId() { return pilot() == null ? null : pilot().getUUID(); }
    public boolean store() { return signalPrepared; }
    public WingOrdnanceLoadout loadout() { return loadout; }
    public BlockPos berth() { return berth; }
    public Leg leg() { return leg; }
    public String status() { return leg.name().toLowerCase(Locale.ROOT); }
    public String divertedNodeId() { return divertedNodeId; }

    private void syncLoadout() {
        if (level().isClientSide) return;
        CompoundTag tag = new CompoundTag();
        tag.putIntArray("Counts", loadout.toIntArray());
        tag.putString("Leg", leg.name());
        if (!divertedNodeId.isEmpty()) tag.putString("Divert", divertedNodeId);
        entityData.set(ORDNANCE_SYNC, tag);
    }

    public String ordnanceSummary() {
        if (level().isClientSide) {
            WingOrdnanceLoadout copy = new WingOrdnanceLoadout(fighter);
            copy.fromIntArray(entityData.get(ORDNANCE_SYNC).getIntArray("Counts"));
            return copy.summary();
        }
        return loadout.summary();
    }

    public boolean boardDeck(ServerLevel level, UUID ship, BlockPos pad) {
        if (hull != null || !afloat || leg != Leg.BERTH || pilot() == null || decks == null || berth == null) return false;
        var deck = decks.locate(level, ship, pad, getUUID());
        if (deck == null || position().distanceToSqr(deck.touchdown()) > 128 * 128) return false;
        if (position().distanceToSqr(deck.touchdown()) > 9) {
            var at = BlockPos.containing(deck.touchdown());
            double high = clearance(level, at, position());
            if (!Double.isFinite(high)) return false;
            goal = at;
            cruiseY = high;
            leg = Leg.HOME;
        }
        hull = ship;
        slot = pad.immutable();
        syncLoadout();
        return true;
    }

    private FlightDeck.Frame deck(ServerLevel l) {
        if (!divertedNodeId.isEmpty()) {
            var ledger = TheaterOrdnanceLedger.getIfPresent(l);
            var node = ledger == null ? null : ledger.node(divertedNodeId);
            if (node == null || !node.operational || node.destroyed) return null;
            return new FlightDeck.Frame(Vec3.atBottomCenterOf(node.pos.above()), getYRot(), node.pos.east());
        }
        if (alternate != null) {
            return new FlightDeck.Frame(alternate.above().getBottomCenter(), getYRot(), alternate.east());
        }
        if (berth == null) return null;
        return hull == null
                ? new FlightDeck.Frame(berth.above().getBottomCenter(), getYRot(), berth.east())
                : decks == null ? null : decks.locate(l, hull, slot, getUUID());
    }

    public String report(ServerLevel l) {
        if (crewId() == null) return "uncrewed";
        if (leg == Leg.EXFIL) return "exfil";
        if (leg == Leg.LAST_STAND) return "last_stand";
        if (leg == Leg.REARMING) return "rearming";
        if ((alternate != null || !divertedNodeId.isEmpty()) && (leg == Leg.HOME || leg == Leg.LAND || leg == Leg.DIVERTING)) return "divert";
        if (berth == null) return "unknown";
        var frame = deck(l);
        if (frame == null) return "no_contact";
        if (!operational(l, frame)) return "closed";
        if (leg == Leg.BERTH) {
            if (!frame.laneOpen()) return "queued";
            if (!loadout.readyForSortie() && !hasAvailableStoresAt(l, frame)) return "no_stores";
        }
        return alternate != null && leg == Leg.BERTH ? "shore" : status();
    }

    private MilitarySoldier pilot() {
        return getFirstPassenger() instanceof MilitarySoldier s && s.isAlive() && !s.isRemoved() ? s : null;
    }

    @Override
    public void die(net.minecraft.world.damagesource.DamageSource source) {
        var person = pilot();
        if (level() instanceof ServerLevel l && person != null && leg != Leg.BERTH && leg != Leg.REARMING
                && !isInWaterOrBubble() && l.noCollision(this, getBoundingBox().move(0, -3, 0))) {
            person.stopRiding();
            person.setPos(getX(), getBoundingBox().maxY + .25, getZ());
            person.setDeltaMovement(0, .12, 0);
            person.openCanopy();
        }
        if (alternate != null && level() instanceof ServerLevel l) ReliefAirfield.release(l, getUUID());
        super.die(source);
    }

    public boolean belongs(boolean watch) {
        return pilot() != null && (pilot().faction() == MilitaryFaction.BLACKWATCH) == watch;
    }

    /** A registered flight-line member can service one stationary aircraft with actual carried spares. */
    public boolean serviceAtBerth(ServerLevel l, MilitarySoldier mechanic) {
        if (berth == null || (leg != Leg.BERTH && leg != Leg.REARMING) || getHealth() >= getMaxHealth()
                || !mechanic.tacticsAvailable() || mechanic.getTarget() != null) return false;
        var deck = deck(l);
        if (deck == null || !operational(l, deck) || position().distanceToSqr(deck.touchdown()) > 9
                || mechanic.distanceToSqr(this) > 18 * 18 || !mechanic.hasLineOfSight(this)
                || !l.hasChunkAt(deck.store())
                || !(l.getBlockEntity(deck.store()) instanceof Container bin)) return false;
        var parts = VehicleRegistry.item("vehicle_repair_parts");
        int slotIdx = 0;
        while (slotIdx < bin.getContainerSize() && !bin.getItem(slotIdx).is(parts)) slotIdx++;
        if (slotIdx == bin.getContainerSize()) return false;
        if (getBoundingBox().inflate(1).distanceToSqr(mechanic.position()) > 16) {
            var edge = com.codex.blacklight.combat.CombatTargeting.positionNear(mechanic.position(), this);
            mechanic.walkToWork(BlockPos.containing(edge));
            return false;
        }
        bin.removeItem(slotIdx, 1);
        bin.setChanged();
        heal(8);
        return true;
    }

    /** Flight-line crew loads real pylon ordnance & sortie flare from berth container / TheaterOrdnanceLedger. */
    public boolean prepareStore(ServerLevel l, MilitarySoldier crew) {
        if ((signalPrepared && loadout.isFull()) || berth == null || (leg != Leg.BERTH && leg != Leg.REARMING)
                || !crew.tacticsAvailable() || crew.getTarget() != null
                || getBoundingBox().inflate(1).distanceToSqr(crew.position()) > 16
                || !crew.hasLineOfSight(this)) return false;
        var deck = deck(l);
        if (deck == null || !operational(l, deck) || position().distanceToSqr(deck.touchdown()) > 9) return false;
        boolean loadedAny = rearmFromBerth(l, deck, true) > 0;
        if (loadedAny) syncLoadout();
        return loadedAny;
    }

    @Override protected boolean canAddPassenger(Entity e) { return getPassengers().isEmpty() && e instanceof MilitarySoldier; }
    @Override public LivingEntity getControllingPassenger() { return null; }
    @Override public void travel(Vec3 input) { setDeltaMovement(Vec3.ZERO); }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction move) {
        var frame = airframe();
        var offset = new Vec3(0, frame.height * .76 - passenger.getBbHeight() - .15, frame.length * .232)
                .yRot((float) Math.toRadians(-getYRot()));
        move.accept(passenger, getX() + offset.x, getY() + offset.y, getZ() + offset.z);
    }

    @Override
    protected AABB makeBoundingBox() {
        var frame = airframe();
        double a = Math.toRadians(getYRot()), c = Math.abs(Math.cos(a)), s = Math.abs(Math.sin(a));
        double w = (frame.span * c + frame.length * s) * .5;
        double d = (frame.length * c + frame.span * s) * .5;
        return new AABB(getX() - w, getY(), getZ() - d, getX() + w, getY() + frame.height, getZ() + d);
    }

    @Override public AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(4.5); }
    @Override public boolean isPushable() { return false; }

    /** Issues a real combat sortie if the airframe is berthed, fueled-free, crewed, operational, and has pylon ordnance. */
    public boolean issue(ServerLevel l, BlockPos destination) {
        if ((leg != Leg.BERTH && leg != Leg.REARMING) || pilot() == null || berth == null
                || destination == null || !l.isPositionEntityTicking(destination)) return false;
        var deck = deck(l);
        if (deck == null || !deck.laneOpen() || position().distanceToSqr(deck.touchdown()) > 9 || !operational(l, deck)) return false;
        double high = clearance(l, destination, deck.touchdown());
        if (!Double.isFinite(high)) return false;
        if (!signalPrepared || !loadout.readyForSortie()) {
            rearmFromBerth(l, deck, !signalPrepared);
            if (!loadout.readyForSortie()) return false;
        }
        goal = destination.immutable();
        cruiseY = high;
        attackPassesDone = 0;
        attackCooldown = 0;
        lastStandUsed = false;
        leg = Leg.LAUNCH;
        syncLoadout();
        return true;
    }

    private boolean hasAvailableStoresAt(ServerLevel l, FlightDeck.Frame frame) {
        var ledger = TheaterOrdnanceLedger.getIfPresent(l);
        if (frame != null && l.hasChunkAt(frame.store()) && l.getBlockEntity(frame.store()) instanceof Container bin) {
            for (int i = 0; i < bin.getContainerSize(); i++) {
                ItemStack st = bin.getItem(i);
                if (st.isEmpty()) continue;
                if (st.is(Items.FIREWORK_ROCKET) && (ledger == null || !ledger.hasNodes())) return true;
                var key = BuiltInRegistries.ITEM.getKey(st.getItem());
                if ("blacklight".equals(key.getNamespace())) {
                    OrdnanceType ot = OrdnanceType.byId(key.getPath());
                    if (ot != null && loadout.deficits().containsKey(ot)) return true;
                }
            }
        }
        if (ledger != null) {
            String nodeId = resolveCurrentNodeId();
            var node = ledger.node(nodeId);
            if (node != null && node.operational && !node.destroyed && node.hasAirOrdnance()) return true;
        }
        return false;
    }

    /** Rearms aircraft pylons honestly from berth container first, then base TheaterOrdnanceLedger (zero chunk loading). */
    private int rearmFromBerth(ServerLevel l, FlightDeck.Frame frame, boolean consumeSignal) {
        int loaded = 0;
        boolean pulledRealOrdnance = false;
        var ledger = TheaterOrdnanceLedger.getIfPresent(l);
        if (frame != null && l.hasChunkAt(frame.store()) && l.getBlockEntity(frame.store()) instanceof Container bin) {
            // 1) Load real multi-pylon ordnance items (JDAM, AAM, GAU-8, AGM, 70mm, 25/30mm cannon)
            for (int i = 0; i < bin.getContainerSize() && !loadout.isFull(); i++) {
                ItemStack st = bin.getItem(i);
                if (st.isEmpty()) continue;
                var key = BuiltInRegistries.ITEM.getKey(st.getItem());
                if ("blacklight".equals(key.getNamespace())) {
                    OrdnanceType ot = OrdnanceType.byId(key.getPath());
                    if (ot != null) {
                        int accepted = loadout.addOrdnance(ot, st.getCount());
                        if (accepted > 0) {
                            bin.removeItem(i, accepted);
                            bin.setChanged();
                            loaded += accepted;
                            pulledRealOrdnance = true;
                        }
                    }
                }
            }
            // 2) Sortie authorization flare (slot 0 compatibility with WingStationGameTest; NEVER mints free modern ordnance when a theater ledger exists!)
            if (consumeSignal && !signalPrepared) {
                for (int i = 0; i < bin.getContainerSize(); i++) {
                    if (bin.getItem(i).is(Items.FIREWORK_ROCKET)) {
                        bin.removeItem(i, 1);
                        bin.setChanged();
                        signalPrepared = true;
                        loaded += 1;
                        // Standalone legacy test world without any TheaterOrdnanceLedger or real ordnance items
                        if (!pulledRealOrdnance && !loadout.readyForSortie() && (ledger == null || !ledger.hasNodes())) {
                            loadout.fillStandard();
                        }
                        break;
                    }
                }
            }
        }
        if (!loadout.isFull() && ledger != null) {
            int fromLedger = ledger.rearmWingFromNode(resolveCurrentNodeId(), loadout);
            if (fromLedger > 0) {
                loaded += fromLedger;
            }
        }
        return loaded;
    }

    private String resolveCurrentNodeId() {
        if (!divertedNodeId.isEmpty()) return divertedNodeId;
        if (alternate != null) {
            return (alternate.getX() < 730 && alternate.getZ() >= 1350)
                    ? TheaterOrdnanceLedger.NODE_HARBOR_AIRFIELD : TheaterOrdnanceLedger.NODE_AIRPORT_MAIN;
        }
        if (afloat) return TheaterOrdnanceLedger.NODE_CVN78_CARRIER;
        if (berth != null && berth.getX() < 730 && berth.getZ() >= 1350) return TheaterOrdnanceLedger.NODE_HARBOR_AIRFIELD;
        return TheaterOrdnanceLedger.NODE_AIRPORT_MAIN;
    }

    private double clearance(ServerLevel l, BlockPos to, Vec3 start) {
        var space = HelicopterAirspace.forLevel(l);
        double highest = start.y + 12;
        var end = to.getCenter();
        int steps = Math.max(1, (int) Math.ceil(start.distanceTo(end) / 10));
        float width = (float) Math.ceil(Math.hypot(airframe().length, airframe().span)) + 2;
        for (int i = 0; i <= steps; i++) {
            float floor = space.areaHeight(start.lerp(end, i / (double) steps), width);
            if (!Float.isFinite(floor)) return Double.NaN;
            highest = Math.max(highest, floor + 8);
        }
        return highest;
    }

    private boolean operational(ServerLevel l, FlightDeck.Frame deck) {
        if (deck == null) return false;
        if (!divertedNodeId.isEmpty()) {
            var ledger = TheaterOrdnanceLedger.getIfPresent(l);
            var n = ledger == null ? null : ledger.node(divertedNodeId);
            return n != null && n.operational && !n.destroyed;
        }
        if (alternate != null) return ReliefAirfield.accepts(l, alternate, getUUID());
        if (afloat && HarborCondition.isShipLost(l, false)) return false;
        return deck.operational()
                && l.isPositionEntityTicking(BlockPos.containing(deck.touchdown()))
                && (hull != null || !HarborCondition.deckClosed(l, berth)
                        && l.getBlockState(berth).is(Blocks.LODESTONE)
                        && l.getBlockState(berth.below()).is(afloat ? Blocks.BLUE_CONCRETE : Blocks.GREEN_CONCRETE))
                && !MilitaryCampaignData.get(l).occupied(berth);
    }

    /** Chunk-safe airborne check: an unloaded home base is NEVER treated as destroyed unless its ledger/harbor/campaign state says so! */
    private boolean homeOperationalWhileAirborne(ServerLevel l, FlightDeck.Frame deck) {
        if (deck == null) return false;
        if (!divertedNodeId.isEmpty()) {
            var ledger = TheaterOrdnanceLedger.getIfPresent(l);
            var n = ledger == null ? null : ledger.node(divertedNodeId);
            return n != null && n.operational && !n.destroyed;
        }
        if (alternate != null) {
            if (!l.isPositionEntityTicking(alternate)) {
                return !MilitaryCampaignData.get(l).occupied(alternate);
            }
            return ReliefAirfield.accepts(l, alternate, getUUID());
        }
        if (afloat && HarborCondition.isShipLost(l, false)) return false;
        if (hull != null) return deck.operational();
        if (berth == null || HarborCondition.deckClosed(l, berth) || MilitaryCampaignData.get(l).occupied(berth)) {
            return false;
        }
        var ledger = TheaterOrdnanceLedger.getIfPresent(l);
        if (ledger != null) {
            var n = ledger.node(resolveCurrentNodeId());
            if (n != null && (n.destroyed || !n.operational)) return false;
        }
        if (l.isPositionEntityTicking(berth)) {
            return l.getBlockState(berth).is(Blocks.LODESTONE)
                    && l.getBlockState(berth.below()).is(afloat ? Blocks.BLUE_CONCRETE : Blocks.GREEN_CONCRETE);
        }
        return deck.operational();
    }

    @Override
    public void tick() {
        lastGear = entityData.get(GEAR);
        super.tick();
        if (!(level() instanceof ServerLevel l) || !isAlive()) return;
        if (berth == null) {
            var at = blockPosition().below();
            if (l.getBlockState(at).is(Blocks.LODESTONE)) {
                berth = at;
                afloat = l.getBlockState(at.below()).is(Blocks.BLUE_CONCRETE);
                entityData.set(DECK, afloat);
            }
            return;
        }

        var deck = deck(l);
        boolean down = leg == Leg.BERTH || leg == Leg.REARMING || leg == Leg.LAND
                || (leg == Leg.HOME || leg == Leg.DIVERTING) && deck != null && position().subtract(deck.touchdown()).horizontalDistanceSqr() < 24 * 24
                || leg == Leg.LAUNCH && deck != null && getY() - deck.touchdown().y < 3;
        entityData.set(GEAR, Math.clamp(lastGear + (down ? 1 : -1), 0, 12));

        // Airborne emergency home-base loss monitoring (every 20 ticks): chunk-safe, NEVER deadlocks or aborts on unloaded home chunks!
        if (leg != Leg.BERTH && leg != Leg.REARMING && leg != Leg.EXFIL && leg != Leg.LAST_STAND
                && pilot() != null && tickCount % 20 == 0) {
            if (deck == null || !homeOperationalWhileAirborne(l, deck)) {
                if (handleLostHomeBase(l)) {
                    deck = deck(l);
                }
            }
        }

        if (leg == Leg.EXFIL) {
            tickExfil(l);
            return;
        }

        if (leg == Leg.LAST_STAND) {
            tickLastStand(l);
            return;
        }

        if (leg == Leg.REARMING) {
            rearmTicks++;
            if (deck != null && operational(l, deck)) {
                if (hull != null && position().distanceToSqr(deck.touchdown()) < 9) {
                    setPos(deck.touchdown());
                    setYRot(deck.yaw());
                    yBodyRot = yHeadRot = getYRot();
                }
                if (rearmTicks >= 60) {
                    int loaded = rearmFromBerth(l, deck, false);
                    if (loaded > 0) {
                        l.sendParticles(ParticleTypes.HAPPY_VILLAGER, getX(), getY() + 1.5, getZ(), 6, 1.0, 0.4, 1.0, 0.02);
                    }
                    rearmTicks = 0;
                    leg = Leg.BERTH;
                    syncLoadout();
                }
            } else {
                // Base fell while rearming on deck -> scramble off or exfil
                handleLostHomeBase(l);
            }
            return;
        }

        if (leg == Leg.BERTH) {
            if (deck != null && hull != null && position().distanceToSqr(deck.touchdown()) < 9) {
                setPos(deck.touchdown());
                setYRot(deck.yaw());
                yBodyRot = yHeadRot = getYRot();
            }
            return;
        }

        if (pilot() == null) return;
        if (deck == null) {
            handleLostHomeBase(l);
            return;
        }

        Vec3 homeVec = resolveReturnTarget(l, deck);
        if (homeVec == null) {
            beginExfil();
            return;
        }

        if (leg == Leg.LAND && (deck == null || !operational(l, deck))) {
            handleLostHomeBase(l);
            return;
        }

        var space = HelicopterAirspace.forLevel(l);
        if (cruiseY == 0) {
            BlockPos refGoal = goal != null ? goal : BlockPos.containing(homeVec);
            double value = clearance(l, refGoal, homeVec);
            cruiseY = Double.isFinite(value) ? value : Math.max(getY(), homeVec.y + 24.0);
        }

        if (leg == Leg.ATTACK_RUN) {
            tickAttackRun(l);
            return;
        }

        Vec3 next = switch (leg) {
            case LAUNCH, HOME, DIVERTING -> new Vec3(homeVec.x, cruiseY, homeVec.z);
            case OUT -> goal != null ? new Vec3(goal.getX() + .5, cruiseY, goal.getZ() + .5) : new Vec3(homeVec.x, cruiseY, homeVec.z);
            default -> homeVec;
        };

        var delta = next.subtract(position());
        double arriveSq = leg == Leg.LAND ? 0.36 : 1.2;
        if (delta.lengthSqr() < arriveSq) {
            stuckTicks = 0;
            switch (leg) {
                case LAUNCH -> {
                    leg = Leg.OUT;
                    syncLoadout();
                }
                case OUT -> {
                    signalPrepared = false;
                    leg = Leg.ATTACK_RUN;
                    attackPassesDone = 0;
                    attackCooldown = 0;
                    syncLoadout();
                }
                case HOME, DIVERTING -> {
                    if (!divertedNodeId.isEmpty() && !l.isPositionEntityTicking(BlockPos.containing(homeVec))) {
                        handoffOffscreenRearm(l, divertedNodeId, 200);
                        return;
                    }
                    if (deck == null || deck.laneOpen()) {
                        leg = Leg.LAND;
                        syncLoadout();
                    }
                }
                case LAND -> {
                    setPos(homeVec);
                    space.releaseVolume(this);
                    goal = null;
                    rearmTicks = 0;
                    if (!divertedNodeId.isEmpty()) {
                        var ledger = TheaterOrdnanceLedger.getIfPresent(l);
                        var node = ledger == null ? null : ledger.node(divertedNodeId);
                        if (node != null && node.operational && !node.destroyed) {
                            berth = node.pos.immutable();
                            hull = null;
                            slot = null;
                            afloat = node.kind == TheaterOrdnanceLedger.NodeKind.CARRIER_DECK;
                            entityData.set(DECK, afloat);
                        }
                    }
                    leg = loadout.isFull() ? Leg.BERTH : Leg.REARMING;
                    syncLoadout();
                }
                default -> {}
            }
            return;
        }

        double speed = fighter ? .72 : .54;
        Vec3 step = delta.normalize().scale(Math.min(speed, delta.length()));
        var dest = position().add(step);
        var point = BlockPos.containing(dest);

        // If returning/diverting to an unloaded airbase, hand off cleanly to TheaterOrdnanceLedger offscreen queue
        if ((leg == Leg.HOME || leg == Leg.DIVERTING) && (!l.isPositionEntityTicking(point) || !l.getWorldBorder().isWithinBounds(point))) {
            handoffOffscreenRearm(l, resolveCurrentNodeId(), Mth.clamp((int) Math.ceil(delta.length() / speed) + 80, 120, 1000));
            return;
        }
        if (!l.isPositionEntityTicking(point) || !l.getWorldBorder().isWithinBounds(point)) {
            if (++stuckTicks > 60) {
                leg = Leg.HOME;
                stuckTicks = 0;
                syncLoadout();
            }
            return;
        }
        if (!space.pointAvailable(dest, 2, this) || !l.noCollision(this, getBoundingBox().move(step))) {
            if (++stuckTicks > 80) {
                if (leg == Leg.OUT || leg == Leg.LAUNCH) {
                    leg = Leg.HOME;
                } else {
                    beginExfil();
                }
                stuckTicks = 0;
                syncLoadout();
            }
            return;
        }
        if (!space.reservePosition(this, dest, 2)) return;
        stuckTicks = 0;
        if (step.horizontalDistanceSqr() > .001) {
            setYRot((float) Math.toDegrees(Math.atan2(-step.x, step.z)));
            yBodyRot = yHeadRot = getYRot();
        }
        move(MoverType.SELF, step);
        if (tickCount % 4 == 0) {
            l.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD, getX(), getY() + 0.4, getZ(), 1, 0.15, 0.1, 0.15, 0.01);
        }
    }

    /** Executes disciplined, ordnance-backed attack passes over the target zone, then RTBs to rearm when done/Winchester. */
    private void tickAttackRun(ServerLevel l) {
        if (attackCooldown > 0) {
            attackCooldown--;
            // Keep smooth forward flight arc instead of frozen hovering
            double rad = Math.toRadians(getYRot());
            Vec3 glide = new Vec3(-Math.sin(rad), 0.0, Math.cos(rad)).scale(fighter ? 0.52 : 0.40);
            Vec3 dest = position().add(glide);
            BlockPos destBp = BlockPos.containing(dest);
            if (l.isPositionEntityTicking(destBp) && l.getWorldBorder().isWithinBounds(destBp)
                    && l.noCollision(this, getBoundingBox().move(glide))) {
                move(MoverType.SELF, glide);
            }
            return;
        }
        int maxPasses = fighter ? 2 : 3;
        boolean fired = observeAndEngage(l, false);
        attackPassesDone++;
        if (loadout.isWinchester() || !fired || attackPassesDone >= maxPasses) {
            leg = Leg.HOME;
            syncLoadout();
            return;
        }
        attackCooldown = fighter ? 36 : 44;
    }

    /** Tier-4 emergency protocol: all carriers & airfields lost — expend remaining ordnance on highest-value hostile then exfil. */
    private void tickLastStand(ServerLevel l) {
        var pilot = pilot();
        if (pilot == null || loadout.isWinchester() || attackPassesDone >= 3 || ++stuckTicks > 240) {
            beginExfil();
            return;
        }
        LivingEntity target = findHighValueHostile(l, 112.0);
        if (target == null) {
            beginExfil();
            return;
        }
        Vec3 aimOrbit = new Vec3(target.getX(), Math.max(target.getY() + 22.0, cruiseY), target.getZ());
        Vec3 delta = aimOrbit.subtract(position());
        if (delta.horizontalDistanceSqr() > 28.0 * 28.0) {
            Vec3 step = delta.normalize().scale(fighter ? 0.78 : 0.58);
            Vec3 dest = position().add(step);
            BlockPos destBp = BlockPos.containing(dest);
            if (!l.isPositionEntityTicking(destBp) || !l.getWorldBorder().isWithinBounds(destBp)) {
                beginExfil();
                return;
            }
            if (!l.noCollision(this, getBoundingBox().move(step))) {
                // Clear skyscraper obstruction by climbing over roofline; never stall against a building wall
                Vec3 climb = new Vec3(0.0, 0.55, 0.0);
                if (l.noCollision(this, getBoundingBox().move(climb))) {
                    move(MoverType.SELF, climb);
                    cruiseY = Math.max(cruiseY, getY() + 8.0);
                } else {
                    beginExfil();
                }
                return;
            }
            setYRot((float) Math.toDegrees(Math.atan2(-step.x, step.z)));
            yBodyRot = yHeadRot = getYRot();
            move(MoverType.SELF, step);
            return;
        }
        // Expend ALL remaining combat ordnance in one decisive last-stand strike
        boolean any = observeAndEngage(l, true);
        attackPassesDone++;
        if (!any || loadout.isWinchester()) {
            beginExfil();
        }
    }

    /** Tier-5 emergency protocol: climb and fly cleanly off-map to preserve aircrew & airframe (never circles endlessly). */
    private void tickExfil(ServerLevel l) {
        if (exfilDir == null || exfilDir.horizontalDistanceSqr() < 1e-4) {
            double rad = Math.toRadians(getYRot());
            exfilDir = new Vec3(-Math.sin(rad), 0.0, Math.cos(rad)).normalize();
        }
        double speed = fighter ? 0.80 : 0.62;
        Vec3 step = exfilDir.scale(speed).add(0.0, getY() < l.getMaxBuildHeight() - 24 ? 0.18 : 0.0, 0.0);
        Vec3 dest = position().add(step);
        BlockPos bp = BlockPos.containing(dest);
        if (stuckTicks++ > 220 || !l.isPositionEntityTicking(bp) || !l.getWorldBorder().isWithinBounds(bp)) {
            var ledger = TheaterOrdnanceLedger.getIfPresent(l);
            if (ledger != null) {
                ledger.recordOffscreenAir(getUUID(),
                        afloat ? AirDiversionPolicy.AirframeClass.FIXED_WING_CARRIER : AirDiversionPolicy.AirframeClass.FIXED_WING_LAND,
                        belongs(true) ? MilitaryFaction.BLACKWATCH : MilitaryFaction.MILITARY, "", true, 0);
            }
            if (alternate != null) ReliefAirfield.release(l, getUUID());
            HelicopterAirspace.forLevel(l).releaseVolume(this);
            for (var p : java.util.List.copyOf(getPassengers())) p.discard();
            discard();
            return;
        }
        // Skyscraper obstacle avoidance during off-map exfil (try angled climb, then pure vertical climb over sheer walls!)
        if (!l.noCollision(this, getBoundingBox().move(step))) {
            Vec3 climb = new Vec3(step.x * 0.25, 0.65, step.z * 0.25);
            if (l.noCollision(this, getBoundingBox().move(climb))) {
                step = climb;
            } else {
                Vec3 pureUp = new Vec3(0.0, 0.65, 0.0);
                if (l.noCollision(this, getBoundingBox().move(pureUp))) {
                    step = pureUp;
                }
            }
        }
        if (step.horizontalDistanceSqr() > 1e-4) {
            setYRot((float) Math.toDegrees(Math.atan2(-step.x, step.z)));
            yBodyRot = yHeadRot = getYRot();
        }
        move(MoverType.SELF, step);
        if (tickCount % 4 == 0) {
            l.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD, getX(), getY() + 0.4, getZ(), 1, 0.15, 0.1, 0.15, 0.01);
        }
    }

    private void beginExfil() {
        double rad = Math.toRadians(getYRot());
        exfilDir = new Vec3(-Math.sin(rad), 0.0, Math.cos(rad));
        if (exfilDir.horizontalDistanceSqr() < 1e-4) exfilDir = new Vec3(1.0, 0.0, 0.0);
        exfilDir = exfilDir.normalize();
        stuckTicks = 0;
        leg = Leg.EXFIL;
        syncLoadout();
    }

    private void handoffOffscreenRearm(ServerLevel l, String targetBaseId, int etaTicks) {
        var ledger = TheaterOrdnanceLedger.get(l);
        CompoundTag airNbt = new CompoundTag();
        this.save(airNbt); // includes riding pilot in Passengers so loadEntityRecursive restores exact airframe + pilot UUIDs
        if (alternate != null) {
            airNbt.putLong("WingBerth", alternate.asLong());
            airNbt.putBoolean("WingDeck", false);
            airNbt.remove("WingHull");
            airNbt.remove("WingSlot");
            airNbt.remove("WingAlternate");
        }
        ledger.recordOffscreenAir(getUUID(),
                (afloat && alternate == null) ? AirDiversionPolicy.AirframeClass.FIXED_WING_CARRIER : AirDiversionPolicy.AirframeClass.FIXED_WING_LAND,
                belongs(true) ? MilitaryFaction.BLACKWATCH : MilitaryFaction.MILITARY,
                targetBaseId, false, fighter, etaTicks, airNbt, null);
        if (alternate != null) ReliefAirfield.release(l, getUUID());
        HelicopterAirspace.forLevel(l).releaseVolume(this);
        for (var rider : java.util.List.copyOf(getPassengers())) rider.discard();
        discard();
    }

    /** Runs AirDiversionPolicy whenever the home carrier sinks or home airfield is overrun. */
    private boolean handleLostHomeBase(ServerLevel l) {
        // 1) Try local ReliefAirfield physical pad first
        if (alternate == null) {
            var spare = ReliefAirfield.reserve(l, this);
            if (spare != null) {
                double safe = clearance(l, spare, position());
                if (Double.isFinite(safe)) {
                    alternate = spare;
                    divertedNodeId = "";
                    goal = spare;
                    leg = Leg.DIVERTING;
                    cruiseY = Math.max(getY(), safe);
                    syncLoadout();
                    return true;
                } else {
                    ReliefAirfield.release(l, getUUID());
                }
            }
        }
        // 2) Evaluate theater-wide airbase/carrier/emergency network via AirDiversionPolicy
        var ledger = TheaterOrdnanceLedger.getIfPresent(l);
        String failedId = resolveCurrentNodeId();
        var candidates = ledger != null ? ledger.airbaseCandidates(position(), failedId) : java.util.List.<AirDiversionPolicy.AirbaseCandidate>of();
        LivingEntity highThreat = findHighValueHostile(l, 112.0);
        var airClass = afloat ? AirDiversionPolicy.AirframeClass.FIXED_WING_CARRIER : AirDiversionPolicy.AirframeClass.FIXED_WING_LAND;
        var decision = AirDiversionPolicy.evaluate(airClass, false,
                loadout.hasAnyCombatOrdnance() && !lastStandUsed, highThreat != null, candidates);
        switch (decision.action()) {
            case DIVERT_AIRBASE, EMERGENCY_LAND -> {
                var target = decision.targetBase();
                if (alternate != null) {
                    ReliefAirfield.release(l, getUUID());
                    alternate = null;
                }
                divertedNodeId = target.baseId();
                goal = new BlockPos(target.x(), target.y(), target.z());
                cruiseY = Math.max(getY(), target.y() + 26.0);
                leg = Leg.DIVERTING;
                syncLoadout();
                return true;
            }
            case LAST_STAND_STRIKE -> {
                lastStandUsed = true;
                attackPassesDone = 0;
                stuckTicks = 0;
                leg = Leg.LAST_STAND;
                syncLoadout();
                return true;
            }
            case EXFIL_OFFMAP -> {
                beginExfil();
                return true;
            }
            default -> { return false; }
        }
    }

    private Vec3 resolveReturnTarget(ServerLevel l, FlightDeck.Frame deck) {
        if (!divertedNodeId.isEmpty()) {
            var ledger = TheaterOrdnanceLedger.getIfPresent(l);
            var node = ledger == null ? null : ledger.node(divertedNodeId);
            if (node != null && node.operational && !node.destroyed) {
                return Vec3.atBottomCenterOf(node.pos.above());
            }
            return null;
        }
        return deck != null ? deck.touchdown() : null;
    }

    private LivingEntity findHighValueHostile(ServerLevel l, double radius) {
        return l.getEntitiesOfClass(Mob.class, getBoundingBox().inflate(radius, 72.0, radius),
                        m -> m.isAlive() && (m instanceof BlacklightHive || BlacklightInfectionSystem.isInfected(m))
                                && (hasLineOfSight(m) || l.canSeeSky(m.blockPosition().above())))
                .stream()
                .max(Comparator.comparingInt(WingAircraft::targetWeight)
                        .thenComparingDouble(m -> -distanceToSqr(m)))
                .orElse(null);
    }

    private static int targetWeight(Mob m) {
        if (m instanceof BlacklightHive) return 100;
        if (m instanceof EncounterMob em && em.kind() == EncounterKind.FLYER) return 96;
        if (m instanceof EncounterMob em && em.kind() == EncounterKind.GOLIATH) return 94;
        if (m instanceof EncounterMob em && em.kind() == EncounterKind.JUGGERNAUT) return 90;
        return 60;
    }

    /** Executes authentic multi-pylon weapon employment matching F-35 / A-10 real armament. */
    private boolean observeAndEngage(ServerLevel l, boolean expendAll) {
        var pilot = pilot();
        if (pilot == null) return false;
        UrbanSurvey.reportRecon(l, berth, blockPosition(), 1, belongs(true));
        if (loadout.isWinchester()) return false;
        boolean watch = belongs(true);
        boolean firedAny = false;

        if (fighter) {
            // 1) F-35 AIM-120 Anti-Air Sweep against hostile Flyers
            if (loadout.aam() > 0) {
                int maxAam = expendAll ? loadout.aam() : 1;
                int hits = ArtilleryFireSupport.scheduleF35AirIntercept(l, position(), position(), maxAam, pilot);
                for (int i = 0; i < hits; i++) loadout.consumeAam();
                if (hits > 0) firedAny = true;
            }
            // 2) F-35 Precision JDAM drop on highest-value ground target/hive
            LivingEntity enemy = findHighValueHostile(l, 56.0);
            if (enemy != null) {
                ReconFireNet.publish(l, enemy, watch, pilot.getUUID(), 95);
                if (loadout.jdam() > 0) {
                    int drops = expendAll ? loadout.jdam() : 1;
                    for (int i = 0; i < drops; i++) {
                        if (ArtilleryFireSupport.scheduleF35Jdam(l, enemy.position(), watch, pilot)) {
                            loadout.consumeJdam();
                            firedAny = true;
                        }
                    }
                } else if (loadout.cannonRounds() >= 30) {
                    Vec3 runDir = Vec3.directionFromRotation(0F, getYRot());
                    if (ArtilleryFireSupport.scheduleA10Strafe(l, enemy.position(), runDir, watch, pilot) > 0) {
                        loadout.consumeFighterCannonBurst();
                        firedAny = true;
                    }
                }
            }
        } else {
            // A-10C Warthog: AGM-65 Mavericks for heavy/hives, GAU-8 30mm strafe corridor, 70mm Hydra rocket pod salvos
            LivingEntity enemy = findHighValueHostile(l, 56.0);
            if (enemy != null) {
                ReconFireNet.publish(l, enemy, watch, pilot.getUUID(), 95);
                boolean heavyTarget = enemy instanceof BlacklightHive
                        || (enemy instanceof EncounterMob em && (em.kind() == EncounterKind.JUGGERNAUT || em.kind() == EncounterKind.GOLIATH));
                if (heavyTarget && loadout.agmMissiles() > 0) {
                    int salvos = expendAll ? loadout.agmMissiles() : 1;
                    for (int i = 0; i < salvos; i++) {
                        if (ArtilleryFireSupport.scheduleA10AgmStrike(l, position(), enemy.position(), watch, pilot)) {
                            loadout.consumeAgm();
                            firedAny = true;
                        }
                    }
                }
                if ((!firedAny || expendAll) && loadout.gau8Bursts() > 0) {
                    Vec3 runDir = Vec3.directionFromRotation(0F, getYRot());
                    if (ArtilleryFireSupport.scheduleA10Strafe(l, enemy.position(), runDir, watch, pilot) > 0) {
                        loadout.consumeGau8Burst();
                        firedAny = true;
                    }
                }
                if ((!firedAny || expendAll) && loadout.rockets70mm() >= 2) {
                    int want = expendAll ? Math.min(7, loadout.rockets70mm()) : Math.min(4, loadout.rockets70mm());
                    int sent = ArtilleryFireSupport.scheduleA10RocketBarrage(l, position(), enemy.position(), want, watch, pilot);
                    if (sent > 0) {
                        loadout.consumeRocketSalvo(sent);
                        firedAny = true;
                    }
                }
            }
        }
        if (firedAny) syncLoadout();
        return firedAny;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag n) {
        super.addAdditionalSaveData(n);
        n.putInt("WingGear", entityData.get(GEAR));
        if (alternate != null) n.putLong("WingAlternate", alternate.asLong());
        if (!divertedNodeId.isEmpty()) n.putString("WingDivertNode", divertedNodeId);
        if (hull != null) {
            n.putUUID("WingHull", hull);
            n.putLong("WingSlot", slot.asLong());
        }
        if (berth != null) n.putLong("WingBerth", berth.asLong());
        if (goal != null) n.putLong("WingGoal", goal.asLong());
        n.putDouble("WingCruise", cruiseY);
        n.putString("WingLeg", leg.name());
        n.putBoolean("WingDeck", afloat);
        n.putBoolean("WingStore", signalPrepared);
        n.putIntArray("WingOrdnance", loadout.toIntArray());
        n.putInt("WingPasses", attackPassesDone);
        n.putBoolean("WingLastStand", lastStandUsed);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag n) {
        super.readAdditionalSaveData(n);
        berth = n.contains("WingBerth") ? BlockPos.of(n.getLong("WingBerth")) : null;
        goal = n.contains("WingGoal") ? BlockPos.of(n.getLong("WingGoal")) : null;
        alternate = n.contains("WingAlternate", 4) ? BlockPos.of(n.getLong("WingAlternate")) : null;
        divertedNodeId = n.getString("WingDivertNode");
        lastGear = n.contains("WingGear") ? Math.clamp(n.getInt("WingGear"), 0, 12) : "OUT".equals(n.getString("WingLeg")) ? 0 : 12;
        entityData.set(GEAR, lastGear);
        hull = n.hasUUID("WingHull") && n.contains("WingSlot", 4) ? n.getUUID("WingHull") : null;
        slot = hull == null ? null : BlockPos.of(n.getLong("WingSlot"));
        leg = Leg.BERTH;
        String savedLeg = n.getString("WingLeg");
        for (var v : Leg.values()) {
            if (v.name().equals(savedLeg) && (goal != null || v == Leg.REARMING || v == Leg.EXFIL || v == Leg.LAST_STAND)) {
                leg = v;
            }
        }
        double rawCruise = n.getDouble("WingCruise");
        cruiseY = Double.isFinite(rawCruise) ? Mth.clamp(rawCruise, -64.0, 512.0) : 0.0;
        afloat = n.getBoolean("WingDeck");
        entityData.set(DECK, afloat);
        signalPrepared = n.getBoolean("WingStore");
        if (n.contains("WingOrdnance", 11)) {
            loadout.fromIntArray(n.getIntArray("WingOrdnance"));
        } else if (signalPrepared) {
            loadout.fillStandard();
        } else {
            loadout.clear();
        }
        attackPassesDone = Math.max(0, n.getInt("WingPasses"));
        lastStandUsed = n.getBoolean("WingLastStand");
        syncLoadout();
    }
}
