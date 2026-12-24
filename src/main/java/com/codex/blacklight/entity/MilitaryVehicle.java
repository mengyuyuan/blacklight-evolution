package com.codex.blacklight.entity;

import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.combat.ConsumeControl;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.ImpactControl;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.vehicle.*;
import com.codex.blacklight.registry.ModAttachments;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Mechanical identity, physical passengers and the only durable vehicle inventory.
 * Chassis coordinates are x right/y up/z front: yaw 0 is +Z and yaw +90 is +X.
 * The control boundary accepts native Minecraft player yaw and converts it here.
 */
public final class MilitaryVehicle extends Entity {
    private static final EntityDataAccessor<CompoundTag> STATE = SynchedEntityData.defineId(MilitaryVehicle.class, EntityDataSerializers.COMPOUND_TAG);
    private static final VehicleCatalog CATALOG = VehicleCatalog.loadDefault();
    private final VehicleDefinition definition;
    private final MilitaryFaction faction;
    private VehicleHullPart[] collisionParts;
    private final VehicleCollisionShapes collisionShapes=new VehicleCollisionShapes();
    private VehicleInventory inventory;
    private VehicleSeats seats;
    private VehicleControlAuthority authority;
    private final Map<UUID, UUID> leases = new HashMap<>();
    private final Map<UUID, String> restoredSeatHints = new HashMap<>();
    private final Map<UUID, Integer> previousActions = new HashMap<>();
    private long leaseRevision = -1;
    private boolean reconciling;
    private boolean destroyed;
    private long destructionEpoch;
    private float mechanicalHealth;
    private float turretYaw;
    private float gunPitch;
    private String nativeOrigin = "";
    private String nativeDimension = "";
    private String currentHome = "";
    private UUID playerOwner;
    private long primaryShot=-1,secondaryShot=-1;
    private long driveAt=Long.MIN_VALUE;
    private double lastTravel;
    /** Signed distance actually swept by the server, including AI driving and reversing. */
    public double recentTravel(){
        long now=level().getGameTime();
        return driveAt!=Long.MIN_VALUE&&driveAt<=now&&now-driveAt<=1?lastTravel:0;
    }
    private float driveLoad;
    private double driveSpeed;
    private float driveTurnRate;
    /** This mod's vehicles are fuel-free; dormant fuel inventory must not mute engines. */
    public boolean engineRunning(){return level().isClientSide?entityData.get(STATE).getBoolean("EngineRunning"):
            !destroyed&&!isRemoved()&&mechanicalHealth>0&&!controlLocked()&&crewOperational(occupant(VehicleDefinition.Job.DRIVER));}
    public float driveLoad(){return level().isClientSide?entityData.get(STATE).getFloat("DriveLoad"):
            driveAt!=Long.MIN_VALUE&&level().getGameTime()-driveAt<=1?driveLoad:0;}
    public void recordDrive(double distance,float yaw){if(level().isClientSide)return;driveAt=level().getGameTime();lastTravel=distance;driveLoad=VehicleAudioState.load(distance,yaw,definition.maxSpeed());}
    private String lastPrimaryWeapon="";
    private long impactAt=-100;
    private float impactStrength;
    private Vec3 impactPush=Vec3.ZERO,impactPoint=Vec3.ZERO,impactLever=Vec3.ZERO;
    private List<VehicleDeformation.Dent> dents=List.of(),clientDents=List.of();
    private net.minecraft.nbt.ListTag clientDentTag;
    private long lastAiAimTick=Long.MIN_VALUE;
    private String selectedPrimary;
    private VehicleKinematics.StopReason stopReason = VehicleKinematics.StopReason.NONE;
    private record SyncSignature(long primaryShot, long secondaryShot, float health, long hurtAt, float turretYaw, float gunPitch,
                                 String shotWeapon, long impactAt, float impactStrength, Vec3 impactPush, Vec3 impactLever, Vec3 impactPoint,
                                 List<VehicleDeformation.Dent> dents, boolean engineRunning, float driveLoad, String selectedPrimary,
                                 VehicleKinematics.StopReason stopReason, VehicleInventory.Snapshot inventory,
                                 Map<String, UUID> seats, Map<UUID, UUID> leases) {}
    private SyncSignature lastSyncSignature;

    public MilitaryVehicle(EntityType<? extends MilitaryVehicle> type, Level level, String chassis, MilitaryFaction faction) {
        super(type, level);
        definition = CATALOG.require(chassis);
        this.faction = Objects.requireNonNull(faction);
        inventory = new VehicleInventory(definition);
        seats = new VehicleSeats(definition);
        if(level.isClientSide)accessMotion.snapshot(new CompoundTag(),0);
        mechanicalHealth = (float) definition.maxHealth();
        selectedPrimary = defaultPrimary();
        setNoGravity(true);
        setPos(getX(), getY(), getZ());
        collisionParts=new VehicleHullPart[]{new VehicleHullPart(this)};
        setId(ENTITY_COUNTER.getAndAdd(collisionParts.length+1)+1);updateHullPart();
        syncVehicleState();
    }
    private final com.codex.blacklight.military.vehicle.VehicleAccessMotion accessMotion =
            new com.codex.blacklight.military.vehicle.VehicleAccessMotion();
    public com.codex.blacklight.military.vehicle.VehicleAccessMotion accessMotion() { return accessMotion; }
    public String chassisId() { return definition.id(); }
    public MilitaryFaction faction() { return faction; }
    public VehicleDefinition definition() { return definition; }
    public VehicleInventory inventory() {
        if (level().isClientSide) {
            try { return readInventory(entityData.get(STATE).getCompound("Inventory")); }
            catch (IllegalArgumentException failure) { return new VehicleInventory(definition); }
        }
        return inventory;
    }
    /** Reticle polling reads the synchronized tags without rebuilding an
     * editable inventory and checking every cooldown group for every frame. */
    public int ammunition(String id) {
        return level().isClientSide ? entityData.get(STATE).getCompound("Inventory").getCompound("Ammunition").getInt(id)
                : inventory.ammunition(id);
    }
    public long cooldownUntil(String weapon) {
        return level().isClientSide ? entityData.get(STATE).getCompound("Inventory").getCompound("CooldownUntil").getLong(weapon)
                : inventory.cooldownUntil(weapon);
    }
    public float health() { return level().isClientSide ? entityData.get(STATE).getFloat("Health") : mechanicalHealth; }
    public float maxHealth() { return (float) definition.maxHealth(); }
    public long fuelTicks() { return level().isClientSide ? entityData.get(STATE).getCompound("Inventory").getLong("FuelTicks") : inventory.fuelTicks(); }
    public float turretYaw() { return level().isClientSide ? entityData.get(STATE).getFloat("TurretYaw") : turretYaw; }
    public float gunPitch() { return level().isClientSide ? entityData.get(STATE).getFloat("GunPitch") : gunPitch; }
    public String selectedPrimaryWeapon() { return level().isClientSide ? entityData.get(STATE).getString("SelectedPrimary") : selectedPrimary; }
    public String secondaryWeapon() { return chassisId().equals("apc") ? "vehicle_rocket" : chassisId().equals("tank") ? "coaxial_machine_gun" : ""; }
    public String nativeOrigin() { return nativeOrigin; }
    public String nativeDimension() { return nativeDimension; }
    public String currentHome() { return currentHome; }
    public long primaryShot(){return level().isClientSide?(entityData.get(STATE).contains("PrimaryShot")?entityData.get(STATE).getLong("PrimaryShot"):-1):primaryShot;}
    public long secondaryShot(){return level().isClientSide?(entityData.get(STATE).contains("SecondaryShot")?entityData.get(STATE).getLong("SecondaryShot"):-1):secondaryShot;}
    public void recordShot(String weapon){if(level().isClientSide)return;if(weapon.equals(secondaryWeapon()))secondaryShot=level().getGameTime();else {primaryShot=level().getGameTime();lastPrimaryWeapon=weapon;}syncVehicleState();}
    public String lastPrimaryWeapon(){return level().isClientSide?entityData.get(STATE).getString("ShotWeapon"):lastPrimaryWeapon;}
    public long impactAt(){return level().isClientSide?(entityData.get(STATE).contains("ImpactAt")?entityData.get(STATE).getLong("ImpactAt"):-100):impactAt;}
    public float impactStrength(){return level().isClientSide?entityData.get(STATE).getFloat("ImpactStrength"):impactStrength;}
    public Vec3 impactPush(){var s=entityData.get(STATE);return level().isClientSide?new Vec3(s.getFloat("ImpactX"),s.getFloat("ImpactY"),s.getFloat("ImpactZ")):impactPush;}
    public Vec3 impactPoint(){var s=entityData.get(STATE);return level().isClientSide?new Vec3(s.getDouble("ContactX"),s.getDouble("ContactY"),s.getDouble("ContactZ")):impactPoint;}
    public Vec3 impactLever(){var s=entityData.get(STATE);return level().isClientSide?new Vec3(s.getFloat("ImpactLeverX"),0,s.getFloat("ImpactLeverZ")):impactLever;}
    public List<VehicleDeformation.Dent> dents(){
        if(!level().isClientSide)return dents;
        var tag=entityData.get(STATE).getList("Dents",10);
        if(tag!=clientDentTag){clientDentTag=tag;clientDents=VehicleDeformation.read(chassisId(),tag);}
        return clientDents;
    }
    public VehicleFeedbackMotion.Pose feedback(float partial){
        double now=level().getGameTime()+partial;
        var pose=VehicleFeedbackMotion.sample(lastPrimaryWeapon(),primaryShot()<0?-1:now-primaryShot(),secondaryShot()<0?-1:now-secondaryShot(),turretYaw(),now-impactAt(),impactStrength(),impactPush(),impactLever());
        return boarding==null?pose:VehicleFeedbackMotion.boarding(pose,boarding,boarding.time(level().getGameTime(),partial));
    }
    public boolean restoreResourcesIfUnchanged(VehicleInventory.Snapshot before,VehicleInventory.Snapshot expected){
        if(level().isClientSide||!inventory.snapshot().equals(expected))return false;
        inventory=VehicleInventory.restore(definition,before);syncVehicleState();return true;
    }
    /** Trusted server service restores real remaining durability, never revives a removed chassis. */
    public float repair(float amount){
        if(level().isClientSide||destroyed||isRemoved()||mechanicalHealth<=0||!Float.isFinite(amount)||amount<=0)return 0;
        float before=mechanicalHealth;mechanicalHealth=Math.min(maxHealth(),mechanicalHealth+amount);
        if(mechanicalHealth!=before){dents=VehicleDeformation.repair(dents,(mechanicalHealth-before)/(maxHealth()-before));syncVehicleState();}return mechanicalHealth-before;
    }
    // The exterior grip is never a crew seat. Only an accepted handoff enters the lease system.
    private VehicleBoarding boarding;
    public VehicleBoarding boarding(){return boarding;}
    public boolean onGrip(UUID id){return boarding!=null&&boarding.actor(id);}
    public void boarding(VehicleBoarding next){
        if(level().isClientSide||boarding==next)return;
        boarding=next;
        lastSyncSignature=null;
        reconcileCrew();
        syncVehicleState();
    }
    public boolean controlLocked(){return VehicleHijackSystem.claimed(this);}
    public boolean aimAiWeapon(MilitarySoldier actor,LivingEntity target){
        return aimAiWeapon(actor,target,selectedPrimary);
    }
    public boolean aimAiWeapon(MilitarySoldier actor,LivingEntity target,String weapon){
        if(level().isClientSide||controlLocked()||playerOwner!=null||target==null||target.level()!=level()||!target.isAlive()
                ||actor==null||weaponOperator()!=actor||actor.getVehicle()!=this||!crewOperational(actor)
                ||getPassengers().stream().anyMatch(Player.class::isInstance)||!actor.validTarget(target)||!definition.weapons().containsKey(weapon))return false;
        var origin=new VehicleDefinition.Vec3(getX(),getY(),getZ());
        var anchor=definition.mountWorld(VehicleWeaponDefinition.require(weapon).breech(),origin,getYRot(),turretYaw,gunPitch);
        var delta=target.getBoundingBox().getCenter().subtract(anchor.x(),anchor.y(),anchor.z());
        float desiredYaw=net.minecraft.util.Mth.wrapDegrees((float)Math.toDegrees(Math.atan2(delta.x,delta.z))-getYRot());
        float desiredPitch=(float)-Math.toDegrees(Math.atan2(delta.y,Math.sqrt(delta.x*delta.x+delta.z*delta.z)));
        if(desiredPitch < -25||desiredPitch > 15)return false;
        if(lastAiAimTick==level().getGameTime())return Math.abs(net.minecraft.util.Mth.wrapDegrees(desiredYaw-turretYaw))<.5&&Math.abs(desiredPitch-gunPitch)<.5;
        lastAiAimTick=level().getGameTime();
        float nextYaw=turretYaw+net.minecraft.util.Mth.clamp(net.minecraft.util.Mth.wrapDegrees(desiredYaw-turretYaw),-3,3);
        float nextPitch=gunPitch+net.minecraft.util.Mth.clamp(desiredPitch-gunPitch,-2,2);
        if(VehicleKinematics.clearArticulation(this,turretYaw,nextYaw,gunPitch,nextPitch)!=VehicleKinematics.StopReason.NONE)return false;
        turretYaw=net.minecraft.util.Mth.wrapDegrees(nextYaw);gunPitch=nextPitch;setBoundingBox(makeBoundingBox());updateHullPart();syncVehicleState();
        return Math.abs(net.minecraft.util.Mth.wrapDegrees(desiredYaw-turretYaw))<.5 && Math.abs(desiredPitch-gunPitch)<.5;
    }
    public UUID playerOwner(){
        if(!level().isClientSide)return playerOwner;
        var state=entityData.get(STATE);
        return state.hasUUID("VehiclePlayerOwner")?state.getUUID("VehiclePlayerOwner"):null;
    }
    public void setPlayerOwner(UUID owner){
        if(!level().isClientSide&&!Objects.equals(playerOwner,owner)){
            playerOwner=owner;lastSyncSignature=null;
        }
    }
    /** Native issuance belongs to a separate garage ledger; changing current home cannot rewrite it. */
    public boolean initializeNativeOrigin(String base, String dimension) {
        if (level().isClientSide || !nativeOrigin.isEmpty() || !validReference(base) || !validReference(dimension)) return false;
        nativeOrigin = base; nativeDimension = dimension; return true;
    }
    public boolean setCurrentHome(String base) {
        if (level().isClientSide || base == null || base.length() > 256) return false;
        currentHome = base; return true;
    }
    private static boolean validReference(String value) { return value != null && !value.isBlank() && value.length() <= 256; }
    public VehicleKinematics.StopReason stopReason() { return level().isClientSide ? parseStop(entityData.get(STATE).getString("StopReason")) : stopReason; }
    private static VehicleKinematics.StopReason parseStop(String id) {
        try { return VehicleKinematics.StopReason.valueOf(id); } catch (IllegalArgumentException failure) { return VehicleKinematics.StopReason.INVALID; }
    }
    public void setStopReason(VehicleKinematics.StopReason reason) { if (!level().isClientSide) stopReason = Objects.requireNonNull(reason); }

    public String seatOf(UUID occupant) {
        if (!level().isClientSide) return seats.seatOf(occupant);
        var saved = entityData.get(STATE).getCompound("Seats");
        for (String id : saved.getAllKeys()) if (saved.hasUUID(id) && saved.getUUID(id).equals(occupant)) return id;
        return null;
    }
    public UUID controlLease(UUID occupant) {
        if (occupant == null) return null;
        if (level().isClientSide) { var tag = entityData.get(STATE).getCompound("Leases"); return tag.hasUUID(occupant.toString()) ? tag.getUUID(occupant.toString()) : null; }
        reconcileCrew(); return leases.get(occupant);
    }
    public Entity occupant(VehicleDefinition.Job job) {
        for (var seat : definition.seats()) if (seat.job() == job) {
            UUID id = seats.occupant(seat.id());
            for (Entity passenger : getPassengers()) if (passenger.getUUID().equals(id)) return passenger;
        }
        return null;
    }
    public Entity weaponOperator() {
        Entity gunner = occupant(VehicleDefinition.Job.GUNNER);
        return gunner != null ? gunner : occupant(VehicleDefinition.Job.DRIVER);
    }
    /** Mounted infantry tactics are suspended, but riding itself is not a crew disability. */
    public static boolean crewOperational(Entity occupant) {
        if (!(occupant instanceof LivingEntity living) || !living.isAlive() || living.isRemoved()) return false;
        if (living instanceof Player player && player.isSpectator()) return false;
        if (living instanceof Mob mob && (mob.isNoAi() || ImpactControl.stunned(mob))) return false;
        return (living instanceof Player || !BlacklightInfectionSystem.isInfected(living))
                && !ModAttachments.peekData(living, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY).active()
                && !ConsumeControl.ownsMotion(living) && !ConsumeControl.protectedEntity(living);
    }
    private Set<UUID> actualPassengers() {
        Set<UUID> result = new HashSet<>();
        for (Entity passenger : getPassengers()) if (passenger.getVehicle() == this && !passenger.isRemoved() && !onGrip(passenger.getUUID())) result.add(passenger.getUUID());
        return result;
    }
    private VehicleControlAuthority authority() {
        if (authority == null) authority = new VehicleControlAuthority(getUUID(), level().dimension().location().toString(), seats);
        return authority;
    }
    private VehicleControlAuthority.Session session(ServerPlayer player) {
        return new VehicleControlAuthority.Session(player.getUUID(), player.level().dimension().location().toString(),
                player.getVehicle() == this && player.level() == level() ? getUUID() : null, crewOperational(player));
    }
    private void reconcileCrew() {
        if (level().isClientSide || reconciling || seats == null) return;
        reconciling = true;
        try {
            var actual = actualPassengers(); seats.reconcile(actual);
            for (Entity passenger : List.copyOf(getPassengers())) if (!onGrip(passenger.getUUID()) && seats.seatOf(passenger.getUUID()) == null) {
                String hinted = restoredSeatHints.remove(passenger.getUUID());
                boolean assigned = hinted != null && seats.board(passenger.getUUID(), hinted, actual);
                if (!assigned) for (var seat : definition.seats()) if (seats.board(passenger.getUUID(), seat.id(), actual)) { assigned = true; break; }
                if (!assigned) passenger.stopRiding();
            }
            if (leaseRevision != seats.revision()) {
                authority().revokeAll(); leases.clear(); pendingSeatSwitch.clear(); previousActions.keySet().retainAll(actual); leaseRevision = seats.revision();
            }
            Set<UUID> operational = new HashSet<>();
            for (Entity passenger : getPassengers()) if (passenger instanceof ServerPlayer player && !onGrip(player.getUUID()) && crewOperational(player)) {
                operational.add(player.getUUID());
                if (!leases.containsKey(player.getUUID())) { UUID token = authority().grant(session(player)); if (token != null) leases.put(player.getUUID(), token); }
            }
            for (UUID id : List.copyOf(leases.keySet())) if (!operational.contains(id)) { authority().revoke(id); leases.remove(id); previousActions.remove(id); pendingSeatSwitch.remove(id); }
        } finally { reconciling = false; }
    }
    /** Inputs contain no client position, player identity, ammunition or damage. aimYaw is native MC yaw. */
    public boolean acceptControl(ServerPlayer player, UUID lease, long sequence, double forward, double steering,
                                 double aimYaw, double aimPitch, int actions) {
        if (level().isClientSide || destroyed || controlLocked() || player == null || player.level() != level() || player.getVehicle() != this || !crewOperational(player)) return false;
        reconcileCrew();
        if (!Double.isFinite(aimYaw) || !Double.isFinite(aimPitch)) return false;
        double vehicleYaw = net.minecraft.util.Mth.wrapDegrees(-aimYaw);
        var input = new VehicleControlAuthority.Input(getUUID(), lease, sequence, forward, steering, vehicleYaw, aimPitch, actions);
        if (!authority().accept(session(player), input, level().getGameTime())) return false;
        int previous = previousActions.getOrDefault(player.getUUID(), 0); previousActions.put(player.getUUID(), actions);
        if ((actions & VehicleControlAuthority.NEXT_AMMUNITION) != 0 && (previous & VehicleControlAuthority.NEXT_AMMUNITION) == 0
                && weaponOperator() == player && chassisId().equals("tank")) selectedPrimary = selectedPrimary.equals("tank_he") ? "tank_ap" : "tank_he";
        if ((actions & VehicleControlAuthority.NEXT_SEAT) != 0 && (previous & VehicleControlAuthority.NEXT_SEAT) == 0) requestNextSeat(player);
        syncVehicleState(); return true;
    }
    public VehicleControlAuthority.State controlState(ServerPlayer player) {
        reconcileCrew(); return authority().state(session(player), level().getGameTime());
    }
    public boolean switchSeat(ServerPlayer player, String seatId) {
        if (level().isClientSide || controlLocked() || player == null || player.level() != level() || player.getVehicle() != this || !crewOperational(player)) return false;
        reconcileCrew();
        if (!seats.switchSeat(player.getUUID(), seatId, actualPassengers())) return false;
        reconcileCrew(); positionRider(player); syncVehicleState(); return true;
    }
    private final Map<UUID, Long> lastSeatSwitch = new HashMap<>();
    private static final int SEAT_INTERVAL = 4;
    // At most one new press per occupant during cooldown. Seat revisions invalidate
    // it along with the old lease, including changes made by another passenger.
    private final Set<UUID> pendingSeatSwitch = new LinkedHashSet<>();
    public boolean requestNextSeat(ServerPlayer player) {
        if (level().isClientSide || destroyed || controlLocked() || player == null || player.level() != level()
                || player.getVehicle() != this || !crewOperational(player)) return false;
        reconcileCrew();
        UUID id = player.getUUID();
        if (seatOf(id) == null) return false;
        long now = level().getGameTime();
        Long last = lastSeatSwitch.get(id);
        if (last != null && now >= last && now - last < SEAT_INTERVAL) {
            pendingSeatSwitch.add(id);
            return true;
        }
        pendingSeatSwitch.remove(id);
        String current = seatOf(player.getUUID()); int index = -1;
        for (int i = 0; i < definition.seats().size(); i++) if (definition.seats().get(i).id().equals(current)) index = i;
        for (int n = 1; n <= definition.seats().size(); n++) if (switchSeat(player, definition.seats().get((index+n) % definition.seats().size()).id())) {
            lastSeatSwitch.put(player.getUUID(), now);
            return true;
        }
        return false;
    }
    private void tickSeatSwitches() {
        if (pendingSeatSwitch.isEmpty()) return;
        long now = level().getGameTime();
        for (Entity passenger : getPassengers()) {
            UUID id = passenger.getUUID();
            if (!pendingSeatSwitch.contains(id)) continue;
            long elapsed = now - lastSeatSwitch.getOrDefault(id, now);
            if (elapsed >= 0 && elapsed < SEAT_INTERVAL) continue;
            pendingSeatSwitch.remove(id);
            if (elapsed >= SEAT_INTERVAL && elapsed <= SEAT_INTERVAL + 1
                    && passenger instanceof ServerPlayer player) requestNextSeat(player);
        }
    }
    @Override protected boolean canAddPassenger(Entity passenger) { return !destroyed && passenger instanceof LivingEntity &&
                (onGrip(passenger.getUUID()) || !controlLocked() && getPassengers().size() < definition.seats().size()); }
    @Override protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if (!level().isClientSide) { reconcileCrew(); if (passenger instanceof MilitarySoldier soldier) soldier.suspendTactics(); syncVehicleState(); }
    }
    @Override protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (!level().isClientSide) { seats.remove(passenger.getUUID()); leases.remove(passenger.getUUID()); previousActions.remove(passenger.getUUID()); pendingSeatSwitch.remove(passenger.getUUID()); lastSeatSwitch.remove(passenger.getUUID()); authority().revoke(passenger.getUUID()); reconcileCrew(); syncVehicleState(); }
    }
    @Override protected void positionRider(Entity passenger, Entity.MoveFunction callback) {
        if (boarding != null && (boarding.actor(passenger.getUUID()) || boarding.driver(passenger.getUUID()))) {
            boolean actor=boarding.actor(passenger.getUUID());
            float tick=boarding.time(level().getGameTime(),0);
            Vec3 local=actor?BoardingPath.actor(boarding,tick):BoardingPath.driver(boarding,boarding.seat(),tick);
            var world=BoardingContact.world(this,local);
            callback.accept(passenger,world.x,world.y,world.z);
            if(passenger instanceof LivingEntity living){
                float heading=net.minecraft.util.Mth.wrapDegrees(-getYRot()+BoardingPath.yaw(boarding,tick,actor));
                living.setYBodyRot(heading);
                if(!actor){living.setYRot(heading);living.setYHeadRot(heading);}
            }
            return;
        }
        String id = seatOf(passenger.getUUID());
        var seat = definition.seats().stream().filter(s -> s.id().equals(id)).findFirst().orElse(null);
        if (seat == null) { super.positionRider(passenger, callback); return; }
        var point = definition.mountWorld(seat.anchorId(), new VehicleDefinition.Vec3(getX(), getY(), getZ()), getYRot(), turretYaw(), gunPitch());
        callback.accept(passenger, point.x(), point.y(), point.z());
        if(passenger instanceof LivingEntity living){
            float heading=net.minecraft.util.Mth.wrapDegrees(-getYRot());
            living.setYBodyRot(heading);living.yBodyRotO=heading;
            if(passenger instanceof MilitarySoldier){living.setYRot(heading);living.setYHeadRot(heading);}
        }
    }
    /** Returning a player here would authorize vanilla client-position MoveVehicle packets. */
    @Override public LivingEntity getControllingPassenger() { return null; }
    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || destroyed || player.distanceToSqr(this) > 36) return InteractionResult.PASS;
        if (player.getItemInHand(hand).getItem() instanceof com.codex.blacklight.firearms.FirearmItem) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (!level().mayInteract(player, blockPosition())) return InteractionResult.FAIL;
        if (hand==InteractionHand.MAIN_HAND && player instanceof ServerPlayer operator && com.codex.blacklight.world.FutianDispatch.intercept(this,operator)) return InteractionResult.CONSUME;
        var supply=com.codex.blacklight.military.vehicle.VehicleRegistry.supply(player,this,hand);
        if(supply!=InteractionResult.PASS)return supply;
        // Ordinary use remains available for passengers and supplies. Only a grab may latch onto enemy armour.
        if (player.getVehicle() == this) return player instanceof ServerPlayer server && requestNextSeat(server) ? InteractionResult.CONSUME : InteractionResult.PASS;
        if (getPassengers().stream().anyMatch(MilitarySoldier.class::isInstance)) return InteractionResult.FAIL;
        if (playerOwner != null && !playerOwner.equals(player.getUUID())
                && getPassengers().stream().noneMatch(e -> playerOwner.equals(e.getUUID()))) return InteractionResult.FAIL;
        return player.startRiding(this) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }
    // Vanilla Entity snaps incoming positions before its tick. Staging the
    // target until the tick preserves both endpoints for render interpolation,
    // including the wheel and passenger samples. Never extrapolate a target.
    private Vec3 clientDestination;
    private float clientHeading,clientTilt;
    private int clientSteps;

    @Override public void lerpTo(double x,double y,double z,float yaw,float pitch,int steps){
        if(!level().isClientSide||tickCount<1||steps<=0||distanceToSqr(x,y,z)>6.25){
            clientSteps=0;
            clientDestination=null;
            super.lerpTo(x,y,z,yaw,pitch,steps);
            return;
        }
        clientDestination=new Vec3(x,y,z);
        clientHeading=yaw;
        clientTilt=pitch;
        // Preserve immediate response for drivers and for vertical steps.
        boolean direct=Math.abs(y-getY())>.04;
        if(!direct)for(var p:getPassengers())if(p instanceof Player){direct=true;break;}
        clientSteps=direct?1:Math.min(2,steps);
    }

    private void advanceClientPose(){
        if(clientSteps<=0)return;
        double fraction=1d/clientSteps;
        var pos=position().lerp(clientDestination,fraction);
        setPos(pos.x,pos.y,pos.z);
        setYRot(getYRot()+(float)(net.minecraft.util.Mth.wrapDegrees(clientHeading-getYRot())*fraction));
        setXRot(getXRot()+(float)((clientTilt-getXRot())*fraction));
        if(--clientSteps==0)clientDestination=null;
    }
    /** Trusted server movement primitive used by actual AI and terrain QA; never accepts a client position. */
    public VehicleKinematics.MoveResult moveVehicle(double distance, float yawDelta) { if(controlLocked())return new VehicleKinematics.MoveResult(0,0,VehicleKinematics.StopReason.BLOCKED); return VehicleKinematics.advance(this, distance, yawDelta); }
    @Override public void tick() {
        super.tick();
        if (level().isClientSide) { advanceClientPose(); setBoundingBox(makeBoundingBox()); updateHullPart(); return; }
        // A committed destruction restored from a save is terminal, not a new
        // damage event. Retire it without sending a second wreck or blast sound.
        if (destroyed) {
            long epoch=destructionEpoch;
            if(level() instanceof net.minecraft.server.level.ServerLevel server)VehicleGarageService.onDestroyed(server,this);
            if(currentDestruction(epoch))discard();return;
        }
        if (mechanicalHealth <= 0) { destroyOnce(); return; }
        reconcileCrew();
        if(controlLocked()){pendingSeatSwitch.clear();driveSpeed=0;driveTurnRate=0;setDeltaMovement(Vec3.ZERO);syncVehicleState();return;}
        tickSeatSwitches();
        Entity driver = occupant(VehicleDefinition.Job.DRIVER);
        com.codex.blacklight.world.FutianDispatch.drive(this,driver);
        if (driver instanceof ServerPlayer player && crewOperational(player)) {
            var input = controlState(player);
            double maxFwd = definition.maxSpeed(), maxRev = maxFwd * 0.65;
            double accelRate = chassisId().equals("tank") ? maxFwd / 16.0 : chassisId().equals("apc") ? maxFwd / 12.0 : maxFwd / 9.0;
            double coastDecel = chassisId().equals("tank") ? maxFwd / 8.0 : chassisId().equals("apc") ? maxFwd / 9.0 : maxFwd / 11.0;
            double brakeDecel = maxFwd / 3.0;
            float turnAccel = chassisId().equals("tank") ? 0.55F : chassisId().equals("apc") ? 0.70F : 0.85F;
            if (input.brake()) {
                driveSpeed = approachDouble(driveSpeed, 0, brakeDecel);
                driveTurnRate = approachFloat(driveTurnRate, 0F, turnAccel * 1.4F);
            } else {
                if (input.throttle() != 0) {
                    double target = input.throttle() > 0 ? input.throttle() * maxFwd : input.throttle() * maxRev;
                    double rate = (Math.signum(target) != 0 && Math.signum(driveSpeed) != 0 && Math.signum(target) != Math.signum(driveSpeed))
                            ? brakeDecel : accelRate;
                    driveSpeed = approachDouble(driveSpeed, target, rate);
                } else {
                    driveSpeed = approachDouble(driveSpeed, 0, coastDecel);
                }
                driveTurnRate = approachFloat(driveTurnRate, (float)(input.steering() * 3.0), turnAccel);
            }
            if (Math.abs(driveSpeed) < 1e-4) driveSpeed = 0;
            if (Math.abs(driveTurnRate) < 1e-3F) driveTurnRate = 0F;
            if (driveSpeed != 0 || driveTurnRate != 0) {
                double prevSpeed = driveSpeed;
                var res = moveVehicle(driveSpeed, driveTurnRate);
                if (res.reason() == VehicleKinematics.StopReason.BLOCKED
                        || res.reason() == VehicleKinematics.StopReason.UNSUPPORTED
                        || res.reason() == VehicleKinematics.StopReason.WATER) {
                    if (Math.abs(prevSpeed) > maxFwd * 0.45 && level().getGameTime() - impactAt >= 6) {
                        impactAt = level().getGameTime();
                        impactStrength = (float)net.minecraft.util.Mth.clamp(Math.abs(prevSpeed) / maxFwd * 0.35, 0.12, 0.35);
                        impactPush = new Vec3(0, 0, -Math.signum(prevSpeed));
                        impactLever = new Vec3(0, 0, Math.signum(prevSpeed));
                    }
                    driveSpeed = 0;
                }
                if (res.reason() == VehicleKinematics.StopReason.ROTATION_BLOCKED) driveTurnRate = 0F;
            } else {
                setDeltaMovement(Vec3.ZERO);
            }
        } else { driveSpeed = 0; driveTurnRate = 0; setDeltaMovement(Vec3.ZERO); }
        Entity operator = weaponOperator();
        if (operator instanceof ServerPlayer player && crewOperational(player) && !definition.weapons().isEmpty()) {
            var input = controlState(player);
            // A held parking brake still permits aiming. A timed-out lease has
            // brake=true but no live action bits and must never slew the turret.
            if (!input.brake() || (input.actions() & VehicleControlAuthority.BRAKE)!=0) {
                var motion=VehicleAim.traverse(chassisId().equals("tank"),turretYaw,gunPitch,
                        input.aimYaw()-getYRot(),input.aimPitch());
                if(motion.yaw()!=turretYaw || motion.pitch()!=gunPitch){
                    if(!traverseClear(motion.yaw(),motion.pitch()) && motion.yaw()!=turretYaw && motion.pitch()!=gunPitch){
                        // Let the other axis move out of an obstruction. Every candidate is swept.
                        if(!traverseClear(turretYaw,motion.pitch()))traverseClear(motion.yaw(),gunPitch);
                    }
                }
            }
            if(input.primaryFire()&&!selectedPrimary.isEmpty())VehicleAttackService.fire(this,player,selectedPrimary);
            if(input.secondaryFire()&&!secondaryWeapon().isEmpty())VehicleAttackService.fire(this,player,secondaryWeapon());
        }
        syncVehicleState();
    }
    private boolean traverseClear(float yaw,float pitch) {
        if(VehicleKinematics.clearArticulation(this,turretYaw,yaw,gunPitch,pitch)!=VehicleKinematics.StopReason.NONE)return false;
        turretYaw=net.minecraft.util.Mth.wrapDegrees(yaw);gunPitch=pitch;
        setBoundingBox(makeBoundingBox());updateHullPart();
        return true;
    }
    public net.minecraft.world.phys.shapes.VoxelShape contactCollisionShape(AABB query){return collisionShapes.query(this,query);}
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key){
        super.onSyncedDataUpdated(key);
        if(STATE.equals(key)&&definition!=null){
            if(level().isClientSide){
                var state=entityData.get(STATE);
                boolean wasBoarding=boarding!=null;
                boarding=state.contains("Boarding")?VehicleBoarding.read(state.getCompound("Boarding")):null;
                accessMotion.snapshot(state.getCompound("Seats"),wasBoarding||boarding!=null?0:tickCount);
            }
            setBoundingBox(makeBoundingBox());
            updateHullPart();
        }
    }
    @Override protected AABB makeBoundingBox() {
        if (definition == null) return super.makeBoundingBox();
        var b = VehicleHullShape.from(definition,turretYaw(),gunPitch()).bounds(new VehicleDefinition.Vec3(getX(),getY(),getZ()),getYRot());
        return new AABB(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ());
    }
    @Override public void setYRot(float yaw) { super.setYRot(yaw); if (definition != null) {setBoundingBox(makeBoundingBox());updateHullPart();} }
    @Override public void setPos(double x,double y,double z) {super.setPos(x,y,z);updateHullPart();}
    @Override public void setId(int id) {super.setId(id);if(collisionParts!=null)collisionParts[0].setId(id+1);}
    @Override public boolean isMultipartEntity() {return true;}
    @Override public VehicleHullPart[] getParts() {return collisionParts==null?new VehicleHullPart[0]:collisionParts;}
    private void updateHullPart() {if(collisionParts!=null)collisionParts[0].followParent();}
    @Override public boolean canCollideWith(Entity other) {return !other.is(this)&&super.canCollideWith(other);}

    @Override public boolean isPickable() { return !isRemoved(); }
    @Override public boolean canBeCollidedWith() { return !isRemoved(); }
    @Override public boolean isPushable() { return false; }
    @Override public void push(double x, double y, double z) { /* Mechanical movement goes through the terrain sweep. */ }
    @Override public boolean hurt(DamageSource source, float amount) {
        var kind=source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)?VehicleFeedbackMotion.Impact.EXPLOSIVE
                :source.is(net.minecraft.tags.DamageTypeTags.IS_PROJECTILE)?VehicleFeedbackMotion.Impact.BULLET:VehicleFeedbackMotion.Impact.HEAVY;
        return hurtAt(source,amount,null,null,kind);
    }
    /** Server-resolved surface contact; absent contact uses the actual articulated hull. */
    public boolean hurtAt(DamageSource source,float amount,Vec3 contact,Vec3 incoming,VehicleFeedbackMotion.Impact kind){
        return hurtAt(source,amount,contact,incoming,kind,null);
    }
    public boolean hurtAt(DamageSource source,float amount,Vec3 contact,Vec3 incoming,
                          VehicleFeedbackMotion.Impact kind,PlateImpact strike){
        if (level().isClientSide || destroyed || isRemoved() || isInvulnerableTo(source) || !Float.isFinite(amount) || amount <= 0) return false;
        for(Entity passenger:getPassengers())if(passenger instanceof Player victim){
            if(victim.isCreative()||victim.isSpectator())return false;
            if(source.getEntity() instanceof Player attacker&&victim!=attacker&&(!attacker.canHarmPlayer(victim)
                    ||level() instanceof net.minecraft.server.level.ServerLevel server&&!server.getServer().isPvpAllowed()))return false;
        }
        mechanicalHealth = Math.max(0, mechanicalHealth-amount); markHurt(); lastHurt=level().getGameTime();
        hitFeedback(source,amount,contact,incoming,kind,strike);
        if (mechanicalHealth == 0) destroyOnce(); else syncVehicleState();
        return true;
    }
    private long lastHurt=-100;
    /** Legacy receipt window retained for integrations; the hull renderer uses metallic contact feedback. */
    public boolean hurtFlash(float partial){return level().getGameTime()+partial-entityData.get(STATE).getLong("HurtAt")<8;}
    private void hitFeedback(DamageSource source,float amount,Vec3 contact,Vec3 incoming,
                             VehicleFeedbackMotion.Impact kind,PlateImpact strike){
        if(!(level() instanceof net.minecraft.server.level.ServerLevel server))return;
        var direct=source.getDirectEntity();var from=direct!=null&&direct!=source.getEntity()?direct.position():source.getSourcePosition();
        if(from==null||!Double.isFinite(from.lengthSqr()))from=position().add(0,definition.height()+1,0);
        if(contact==null||!Double.isFinite(contact.lengthSqr())||contact.distanceToSqr(position())>1024){
            var p=VehicleHullShape.from(definition,turretYaw,gunPitch).closestPoint(new VehicleDefinition.Vec3(getX(),getY(),getZ()),getYRot(),new VehicleDefinition.Vec3(from.x,from.y,from.z));
            contact=new Vec3(p.x(),p.y(),p.z());
        }
        if(incoming==null||!Double.isFinite(incoming.lengthSqr())||incoming.lengthSqr()<1e-8)incoming=contact.subtract(from);
        if(incoming.lengthSqr()<1e-8&&direct!=null)incoming=direct.getDeltaMovement();
        if(incoming.lengthSqr()<1e-8)incoming=position().add(0,definition.height()*.5,0).subtract(contact);
        incoming=incoming.normalize();
        if(source.getEntity()!=null||source.getSourcePosition()!=null){
            Vec3 p=contact.subtract(position()).yRot((float)Math.toRadians(-getYRot()));
            Vec3 push=incoming.yRot((float)Math.toRadians(-getYRot()));
            var panel=VehicleDeformation.contact(chassisId(),p,push,turretYaw,gunPitch,amount,maxHealth());
            dents=VehicleDeformation.add(dents,strike==null ? panel : strike.press(panel));
        }
        double strength=VehicleFeedbackMotion.strength(amount,maxHealth(),kind);
        // A grazing bullet cannot erase the heavy impulse that just rocked this hull.
        if(level().getGameTime()-impactAt>=5||strength>=impactStrength*.55){
            impactAt=level().getGameTime();impactStrength=(float)strength;
            impactPush=incoming.yRot((float)Math.toRadians(-getYRot()));impactPoint=contact;
            var local=contact.subtract(position()).yRot((float)Math.toRadians(-getYRot()));
            impactLever=new Vec3(local.x/(definition.width()*.5),0,local.z/(definition.length()*.5));
        }
        // Weapon strikes carry their own plate contact and sound. Keep the real
        // deformation and suspension impulse, without a second cannon flash.
        if (kind != VehicleFeedbackMotion.Impact.WEAPON)
            com.codex.blacklight.firearms.GunplayEffects.vehicleImpact(this,contact,incoming.scale(-1),(float)strength,kind==VehicleFeedbackMotion.Impact.BULLET);
        if(source.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
            FieldNotes.record(player, net.minecraft.network.chat.Component.translatable("message.blacklight.vehicle_hull",getDisplayName(),
                    (int)Math.ceil(mechanicalHealth),(int)maxHealth()));
    }
    private void destroyOnce() {
        if (destroyed || isRemoved()) return;
        destroyed = true; mechanicalHealth = 0;long epoch=++destructionEpoch;
        com.codex.blacklight.military.vehicle.VehicleDestructionEffects.emit(this,
                com.codex.blacklight.military.vehicle.VehicleDestruction.Chassis.ground(chassisId()),
                faction().id().equals("blackwatch"),turretYaw(),gunPitch(),false);
        if(!currentDestruction(epoch))return;
        if(level() instanceof net.minecraft.server.level.ServerLevel server)VehicleGarageService.onDestroyed(server,this);
        if(!currentDestruction(epoch))return;
        if (authority != null) authority.revokeAll(); leases.clear(); previousActions.clear(); pendingSeatSwitch.clear(); lastSeatSwitch.clear();
        var passengers=List.copyOf(getPassengers());
        for(int i=passengers.size()-1;i>=0;i--){
            passengers.get(i).stopRiding();
            if(!currentDestruction(epoch))return;
        }
        syncVehicleState();if(currentDestruction(epoch))discard();
    }
    private boolean currentDestruction(long epoch){return destroyed&&destructionEpoch==epoch&&!isRemoved();}
    /** Real safe exit query shared by dismount and the later validated extraction transaction. */
    public Optional<Vec3> safeExit(LivingEntity passenger) {
        double[][] points = {{-definition.width()/2-1,0},{definition.width()/2+1,0},{0,-definition.length()/2-1},{0,definition.length()/2+1}};
        double angle = Math.toRadians(getYRot()), c = Math.cos(angle), s = Math.sin(angle);
        for (double[] point : points) {
            double x=getX()+point[0]*c+point[1]*s,z=getZ()+point[1]*c-point[0]*s;
            for (int dy=1;dy>=-1;dy--) {
                Vec3 candidate=new Vec3(x,Math.floor(getY())+dy,z);
                AABB box=passenger.getDimensions(passenger.getPose()).makeBoundingBox(candidate);
                if (!VehicleKinematics.loaded(level(),box.inflate(.01)) || !level().noCollision(passenger,box)) continue;
                var at=BlockPos.containing(x,candidate.y-.05,z);
                if (!level().getBlockState(at).getCollisionShape(level(),at).isEmpty() && level().getFluidState(at.above()).isEmpty()) return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }
    @Override public Vec3 getDismountLocationForPassenger(LivingEntity passenger) { return safeExit(passenger).orElseGet(() -> new Vec3(getX(),getBoundingBox().maxY+.05,getZ())); }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) { builder.define(STATE,new CompoundTag()); }
    public void syncVehicleState() {
        if (definition == null || level().isClientSide) return;
        boolean running=engineRunning();
        float curLoad=running?driveLoad():0F;
        var snap = inventory.snapshot();
        if (lastSyncSignature != null
                && lastSyncSignature.primaryShot == primaryShot && lastSyncSignature.secondaryShot == secondaryShot
                && Float.compare(lastSyncSignature.health, mechanicalHealth) == 0 && lastSyncSignature.hurtAt == lastHurt
                && Math.abs(net.minecraft.util.Mth.wrapDegrees(turretYaw - lastSyncSignature.turretYaw)) < (leases.isEmpty()?.5F:.018F)
                && Math.abs(gunPitch - lastSyncSignature.gunPitch) < (leases.isEmpty()?.5F:.018F)
                && Objects.equals(lastSyncSignature.shotWeapon, lastPrimaryWeapon)
                && lastSyncSignature.impactAt == impactAt && Float.compare(lastSyncSignature.impactStrength, impactStrength) == 0
                && lastSyncSignature.impactPush.equals(impactPush) && lastSyncSignature.impactLever.equals(impactLever)
                && lastSyncSignature.impactPoint.equals(impactPoint) && lastSyncSignature.dents.equals(dents)
                && lastSyncSignature.engineRunning == running
                && (Math.abs(curLoad - lastSyncSignature.driveLoad) < 0.05F && !(curLoad == 0F && lastSyncSignature.driveLoad != 0F))
                && Objects.equals(lastSyncSignature.selectedPrimary, selectedPrimary)
                && lastSyncSignature.stopReason == stopReason
                && lastSyncSignature.seats.equals(seats.occupants())
                && lastSyncSignature.leases.equals(leases)
                && lastSyncSignature.inventory.equals(snap)) {
            return;
        }
        lastSyncSignature = new SyncSignature(primaryShot, secondaryShot, mechanicalHealth, lastHurt,
                turretYaw, gunPitch, lastPrimaryWeapon, impactAt, impactStrength,
                impactPush, impactLever, impactPoint, List.copyOf(dents), running, curLoad,
                selectedPrimary, stopReason, snap, Map.copyOf(seats.occupants()), Map.copyOf(leases));
        var tag=new CompoundTag();tag.putLong("PrimaryShot",primaryShot);tag.putLong("SecondaryShot",secondaryShot);tag.putFloat("Health",mechanicalHealth);tag.putLong("HurtAt",lastHurt);tag.putFloat("TurretYaw",turretYaw);tag.putFloat("GunPitch",gunPitch);
        tag.putString("ShotWeapon",lastPrimaryWeapon);tag.putLong("ImpactAt",impactAt);tag.putFloat("ImpactStrength",impactStrength);
        tag.putFloat("ImpactX",(float)impactPush.x);tag.putFloat("ImpactY",(float)impactPush.y);tag.putFloat("ImpactZ",(float)impactPush.z);
        tag.putFloat("ImpactLeverX",(float)impactLever.x);tag.putFloat("ImpactLeverZ",(float)impactLever.z);
        tag.putDouble("ContactX",impactPoint.x);tag.putDouble("ContactY",impactPoint.y);tag.putDouble("ContactZ",impactPoint.z);
        tag.put("Dents",VehicleDeformation.write(dents));
        if(boarding!=null)tag.put("Boarding",boarding.write());
        if(playerOwner!=null)tag.putUUID("VehiclePlayerOwner",playerOwner);
        tag.putBoolean("EngineRunning",running);tag.putFloat("DriveLoad",curLoad);
        tag.putString("SelectedPrimary",selectedPrimary);tag.putString("StopReason",stopReason.name());tag.put("Inventory",writeInventory(snap));
        var occupants=new CompoundTag();seats.occupants().forEach(occupants::putUUID);tag.put("Seats",occupants);
        var tokens=new CompoundTag();leases.forEach((id,token)->tokens.putUUID(id.toString(),token));tag.put("Leases",tokens);entityData.set(STATE,tag);
    }
    private String defaultPrimary() { return definition.id().equals("tank") ? "tank_he" : definition.id().equals("apc") ? "autocannon" : ""; }
    private CompoundTag writeInventory() { return writeInventory(inventory.snapshot()); }
    private CompoundTag writeInventory(VehicleInventory.Snapshot snapshot) {
        var tag=new CompoundTag();tag.putInt("SchemaVersion",snapshot.schemaVersion());tag.putString("VehicleId",snapshot.vehicleId());
        tag.putBoolean("InitialLoadoutIssued",snapshot.initialLoadoutIssued());tag.putLong("FuelTicks",snapshot.fuelTicks());
        var ammo=new CompoundTag();snapshot.ammunition().forEach(ammo::putInt);tag.put("Ammunition",ammo);
        var cooldown=new CompoundTag();snapshot.cooldownUntil().forEach(cooldown::putLong);tag.put("CooldownUntil",cooldown);return tag;
    }
    private VehicleInventory readInventory(CompoundTag tag) {
        var ammo=new HashMap<String,Integer>();var a=tag.getCompound("Ammunition");for(String id:a.getAllKeys())ammo.put(id,a.getInt(id));
        var cooldown=new HashMap<String,Long>();var c=tag.getCompound("CooldownUntil");for(String id:c.getAllKeys())cooldown.put(id,c.getLong(id));
        return VehicleInventory.restore(definition,new VehicleInventory.Snapshot(tag.getInt("SchemaVersion"),tag.getString("VehicleId"),tag.getBoolean("InitialLoadoutIssued"),tag.getLong("FuelTicks"),ammo,cooldown));
    }
    @Override public void addAdditionalSaveData(CompoundTag tag) {
        tag.put("VehicleDents",VehicleDeformation.write(dents));
        tag.putBoolean("VehicleDestructionCommitted",destroyed);
        tag.putInt("VehicleSchemaVersion",1);tag.putString("VehicleChassis",chassisId());tag.putString("VehicleFaction",faction.id());tag.putFloat("VehicleHealth",mechanicalHealth);
        if(playerOwner!=null)tag.putUUID("VehiclePlayerOwner",playerOwner);
        tag.putFloat("VehicleTurretYaw",turretYaw);tag.putFloat("VehicleGunPitch",gunPitch);tag.putString("VehicleSelectedPrimary",selectedPrimary);tag.put("VehicleInventory",writeInventory());
        tag.putString("VehicleNativeOrigin",nativeOrigin);tag.putString("VehicleNativeDimension",nativeDimension);tag.putString("VehicleCurrentHome",currentHome);
        var occupants=new CompoundTag();seats.occupants().forEach(occupants::putUUID);tag.put("VehicleSeatHints",occupants);
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        // A same-object load replaces the old destruction transaction, including
        // loads invoked by dismount, sound or damage callbacks.
        destructionEpoch++;
        // Vanilla supplies no owned vehicle fields for an ordinary new /summon.
        // Any partial vehicle record still takes the strict schema path below.
        if(tag.getAllKeys().stream().noneMatch(key->key.startsWith("Vehicle"))){
            lastSyncSignature=null;setNoGravity(true);setBoundingBox(makeBoundingBox());syncVehicleState();return;
        }
        boolean valid=tag.getInt("VehicleSchemaVersion")==1 && chassisId().equals(tag.getString("VehicleChassis")) && faction.id().equals(tag.getString("VehicleFaction"));
        float hp=tag.getFloat("VehicleHealth");mechanicalHealth=valid && Float.isFinite(hp)?net.minecraft.util.Mth.clamp(hp,0,maxHealth()):0;
        dents=valid?VehicleDeformation.read(chassisId(),tag.getList("VehicleDents",10)):List.of();
        try { inventory=valid?readInventory(tag.getCompound("VehicleInventory")):new VehicleInventory(definition); }
        catch (IllegalArgumentException failure) { inventory=new VehicleInventory(definition); }
        float yaw=tag.getFloat("VehicleTurretYaw"),pitch=tag.getFloat("VehicleGunPitch");turretYaw=Float.isFinite(yaw)?net.minecraft.util.Mth.wrapDegrees(yaw):0;gunPitch=Float.isFinite(pitch)?net.minecraft.util.Mth.clamp(pitch,-25,15):0;
        selectedPrimary=tag.getString("VehicleSelectedPrimary");if(!definition.weapons().containsKey(selectedPrimary)||selectedPrimary.equals(secondaryWeapon()))selectedPrimary=defaultPrimary();
        nativeOrigin=tag.getString("VehicleNativeOrigin");nativeDimension=tag.getString("VehicleNativeDimension");currentHome=tag.getString("VehicleCurrentHome");
        if(nativeOrigin.length()>256||nativeDimension.length()>256){nativeOrigin="";nativeDimension="";}if(currentHome.length()>256)currentHome="";
        seats=new VehicleSeats(definition);authority=null;leases.clear();previousActions.clear();pendingSeatSwitch.clear();lastSeatSwitch.clear();restoredSeatHints.clear();leaseRevision=-1;
        var hints=tag.getCompound("VehicleSeatHints");for(var seat:definition.seats())if(hints.hasUUID(seat.id()))restoredSeatHints.put(hints.getUUID(seat.id()),seat.id());
        playerOwner=tag.hasUUID("VehiclePlayerOwner")?tag.getUUID("VehiclePlayerOwner"):null;
        destroyed=valid&&tag.getBoolean("VehicleDestructionCommitted");
        if(destroyed)mechanicalHealth=0;
        driveSpeed=0;driveTurnRate=0;
        lastSyncSignature=null;setNoGravity(true);setBoundingBox(makeBoundingBox());syncVehicleState();
    }
    private static double approachDouble(double current,double target,double maxDelta){
        double delta=target-current;return Math.abs(delta)<=maxDelta?target:current+Math.signum(delta)*maxDelta;
    }
    private static float approachFloat(float current,float target,float maxDelta){
        float delta=target-current;return Math.abs(delta)<=maxDelta?target:current+Math.signum(delta)*maxDelta;
    }
}
