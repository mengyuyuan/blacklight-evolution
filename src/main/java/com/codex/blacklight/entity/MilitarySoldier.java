package com.codex.blacklight.entity;

import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.*;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.combat.ConsumeControl;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.*;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.*;
import java.util.EnumSet;
import com.codex.blacklight.firearms.*;
import net.minecraft.world.item.*;

/** Separate aiming, weapon-rate fire, recovery, finite reload and contact-timed melee. */
public abstract class MilitarySoldier extends Monster {
    @Override protected EntityDimensions getDefaultDimensions(Pose pose){
        var standing=super.getDefaultDimensions(pose);
        return pose==Pose.CROUCHING?standing.scale(1,.78F):standing;
    }
    private static final EntityDataAccessor<Long> RADIO_STARTED=SynchedEntityData.defineId(MilitarySoldier.class,EntityDataSerializers.LONG);
    public long radioStarted(){return entityData.get(RADIO_STARTED);}
    public void beginRadio(){entityData.set(RADIO_STARTED,level().getGameTime());entityData.set(PHASE,6);}
    public void cancelRadio(){entityData.set(RADIO_STARTED,-1L);}
    @Override public void setTarget(@javax.annotation.Nullable LivingEntity target) {
        if (target instanceof net.minecraft.server.level.ServerPlayer player && !com.codex.blacklight.world.FutianDispatch.allowsTarget(this,player)) target=null;
        var previous = getTarget();
        super.setTarget(target);
        // Target-change listeners can veto or replace the requested contact.
        if (!level().isClientSide && previous != getTarget() && radioStarted() >= 0) cancelRadio();
    }
    private static final EntityDataAccessor<Long> HIT_STARTED=SynchedEntityData.defineId(MilitarySoldier.class,EntityDataSerializers.LONG);
    public long hitStarted(){return entityData.get(HIT_STARTED);}
    @Override public boolean hurt(net.minecraft.world.damagesource.DamageSource source,float amount){boolean hit=super.hurt(source,amount);if(hit){com.codex.blacklight.military.MilitaryTactics.hurt(this,amount);if(!level().isClientSide&&isAlive()&&amount>0)entityData.set(HIT_STARTED,level().getGameTime());}return hit;}
    private static final EntityDataAccessor<Float> GUN_AIM_YAW=SynchedEntityData.defineId(MilitarySoldier.class,EntityDataSerializers.FLOAT);
    private float previousGunAimYaw=Float.NaN;
    /** World bearing shared by the server firing gate and the visible two-hand gun rig. */
    public float gunAimYaw(float partial){return MilitaryAimControl.interpolate(previousGunAimYaw,entityData.get(GUN_AIM_YAW),partial);}
    private boolean rifleAimBank(){
        return weaponDefinition().kind()==WeaponDefinition.Kind.BULLET
                &&commandRole()!=MilitaryRole.OFFICER&&commandRole()!=MilitaryRole.COMMANDER;
    }
    private double firingRange(){
        var w=weaponDefinition();
        if(w.kind()!=WeaponDefinition.Kind.BULLET)return 42.0;
        if(w.id().equals(WeaponCatalog.MACHINE_GUN.id()))return 56.0;
        return 48.0;
    }
    public boolean isMarine(){return faction()==MilitaryFaction.MILITARY&&getPersistentData().getBoolean("BlacklightMarine");}
    public void setMarine(boolean marine){if(!level().isClientSide){getPersistentData().putBoolean("BlacklightMarine",marine);refreshCombatAttributes();}}
    public boolean isFieldMedic(){return civicUniform()==2||getPersistentData().getBoolean("BlacklightFieldMedic");}
    public void setFieldMedic(boolean medic){if(!level().isClientSide){getPersistentData().putBoolean("BlacklightFieldMedic",medic);}}
    private long officerAuraUntil=Long.MIN_VALUE;
    public boolean hasOfficerAura(){return level()!=null&&level().getGameTime()<=officerAuraUntil;}
    public void grantOfficerAura(long until){if(until>officerAuraUntil)officerAuraUntil=until;}
    private long nextOverwhelmCheck=Long.MIN_VALUE;
    private boolean cachedHordeOverwhelm;
    private boolean hordeOverwhelm(long now){
        if(now<nextOverwhelmCheck)return cachedHordeOverwhelm;
        nextOverwhelmCheck=now+10L;
        int hostiles=level().getEntitiesOfClass(LivingEntity.class,getBoundingBox().inflate(28.0),
                e->e.isAlive()&&BlacklightInfectionSystem.isInfected(e)).size();
        cachedHordeOverwhelm=hostiles>=6;
        return cachedHordeOverwhelm;
    }
    private boolean withinFiringRange(LivingEntity target){double range=firingRange();return distanceToSqr(target)<=range*range;}
    private boolean rifleAimReady(LivingEntity target){
        if(!rifleAimBank())return true;
        Vec3 delta=target.getBoundingBox().getCenter().subtract(getEyePosition().add(0,-.18,0));
        return MilitaryAimControl.aligned(entityData.get(GUN_AIM_YAW),delta.x,delta.z);
    }
    private void clearGunAim(){entityData.set(GUN_AIM_YAW,Float.NaN);}
    private static final EntityDataAccessor<Integer> PHASE=SynchedEntityData.defineId(MilitarySoldier.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> MELEE_STARTED=SynchedEntityData.defineId(MilitarySoldier.class,EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> RANK=SynchedEntityData.defineId(MilitarySoldier.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> EQUIPPED=SynchedEntityData.defineId(MilitarySoldier.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> CANOPY=SynchedEntityData.defineId(MilitarySoldier.class,EntityDataSerializers.BOOLEAN);
    public boolean underCanopy(){return entityData.get(CANOPY);}
    private static final EntityDataAccessor<Integer> CIVIC_UNIFORM=SynchedEntityData.defineId(MilitarySoldier.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> TRAFFIC_CREW=SynchedEntityData.defineId(MilitarySoldier.class,EntityDataSerializers.BOOLEAN);
    public int civicUniform(){return entityData.get(CIVIC_UNIFORM);}
    public void setCivicUniform(int duty){entityData.set(CIVIC_UNIFORM,Math.clamp(duty,0,3));}
    public boolean isTrafficCrew(){return entityData.get(TRAFFIC_CREW)||getPersistentData().getBoolean("BlacklightTrafficResident");}
    public void setTrafficCrew(boolean traffic){entityData.set(TRAFFIC_CREW,traffic);if(traffic)getPersistentData().putBoolean("BlacklightTrafficResident",true);else getPersistentData().remove("BlacklightTrafficResident");}
    public void openCanopy(){entityData.set(CANOPY,true);fallDistance=0;suspendTactics();}
    public boolean issueCrewKit(String assignment){
        return initializeLoadout(MilitaryLoadoutProfile.forDuty(MilitaryLoadoutProfile.Duty.CARBINE),assignment);
    }
    private static final EntityDataAccessor<Integer> COMMAND_ROLE=SynchedEntityData.defineId(MilitarySoldier.class,EntityDataSerializers.INT);
    private final MilitaryRole entityDefaultRole;
    private final MilitaryCover cover=new MilitaryCover(this);
    private SoldierTemper temper;
    public SoldierTemper temper(){if(temper==null)temper=SoldierTemper.issue(getUUID(),faction());return temper;}
    @Override protected net.minecraft.world.InteractionResult mobInteract(Player p,net.minecraft.world.InteractionHand hand){
        if(hand!=net.minecraft.world.InteractionHand.MAIN_HAND||!p.isShiftKeyDown()||!p.getMainHandItem().isEmpty()||p.isSpectator())
            return super.mobInteract(p,hand);
        if(p instanceof net.minecraft.server.level.ServerPlayer viewer&&p.distanceToSqr(this)<=36&&p.hasLineOfSight(this))
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(viewer,com.codex.blacklight.network.SoldierFilePayload.of(this,reloadingWeapon()));
        return net.minecraft.world.InteractionResult.sidedSuccess(level().isClientSide);
    }
    public MilitaryCover cover(){return cover;}
    public MilitaryRole commandRole(){int ordinal=entityData.get(COMMAND_ROLE);return ordinal>=0&&ordinal<MilitaryRole.values().length?MilitaryRole.values()[ordinal]:MilitaryRole.TROOPER;}
    /** Identity changes neither reissue equipment nor change finite ammunition. */
    public void setCommandRole(MilitaryRole role){
        if(level().isClientSide)return;
        var chosen=role==null?MilitaryRole.TROOPER:role;entityData.set(COMMAND_ROLE,chosen.ordinal());
        if(rank().ordinal()<chosen.defaultRank().ordinal())setRank(chosen.defaultRank());
        MilitaryOrganizationSystem.roleChanged(this);
    }
    private ItemStack stowedWeapon=ItemStack.EMPTY,stowedSecondary=ItemStack.EMPTY;
    private boolean weaponInitialized;
    private MilitaryLoadoutInventory loadoutInventory=new MilitaryLoadoutInventory();
    public boolean equipped(){return entityData.get(EQUIPPED);}
    /** Move the actual stack; toggling never copies a weapon or refills ammunition. */
    public void setEquipped(boolean value){
        if(level().isClientSide||equipped()==value)return;
        entityData.set(EQUIPPED,value);
        if(!value){
            stowedWeapon=getMainHandItem();stowedSecondary=getOffhandItem();
            setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);setItemSlot(EquipmentSlot.OFFHAND,ItemStack.EMPTY);suspendTactics();
        }else{
            if(!stowedWeapon.isEmpty()){setItemSlot(EquipmentSlot.MAINHAND,stowedWeapon);stowedWeapon=ItemStack.EMPTY;}
            if(!stowedSecondary.isEmpty()){setItemSlot(EquipmentSlot.OFFHAND,stowedSecondary);stowedSecondary=ItemStack.EMPTY;}
        }
        updateEquipmentProtection();
    }
    private void updateEquipmentProtection(){
        var armour=getAttribute(Attributes.ARMOR);if(armour!=null)armour.setBaseValue(equipped()?profile().armour():0);
        var knockback=getAttribute(Attributes.KNOCKBACK_RESISTANCE);if(knockback!=null)knockback.setBaseValue(equipped()?profile().knockbackResistance():0);
    }
    private ItemStack ammunitionWeapon(){return equipped()?getMainHandItem():stowedWeapon;}
    private ItemStack secondaryWeapon(){return equipped()?getOffhandItem():stowedSecondary;}
    private static WeaponDefinition definition(ItemStack stack){return stack.getItem() instanceof FirearmItem gun?gun.definition():null;}
    private WeaponDefinition weaponDefinition(){var d=definition(ammunitionWeapon());return d==null?defaultWeapon():d;}
    private WeaponDefinition defaultWeapon(){return commandRole()==MilitaryRole.OFFICER||commandRole()==MilitaryRole.COMMANDER?WeaponCatalog.CARBINE:heavy()?WeaponCatalog.MACHINE_GUN:WeaponCatalog.RIFLE;}
    public boolean initializeNativeLoadout(String assignment){
        if(level().isClientSide||assignment==null||assignment.isBlank()||assignment.length()>256)return false;
        return initializeLoadout(MilitaryLoadoutProfile.forNative(getUUID(),assignment,faction(),heavy(),commandRole()),assignment);
    }
    /** Explicit finite issue for a new native slot or a newly assigned patrol; never a replenishment operation. */
    public boolean initializeLoadout(MilitaryLoadoutProfile loadout,String assignment){
        if(level().isClientSide||weaponInitialized||!equipped()||!getMainHandItem().isEmpty()||!getOffhandItem().isEmpty()
                ||!stowedWeapon.isEmpty()||!stowedSecondary.isEmpty()||!loadoutInventory.claimNative(getUUID(),assignment,loadout))return false;
        weaponInitialized=true;setItemSlot(EquipmentSlot.MAINHAND,issuedGun(loadout.primary()));
        if(loadout.secondary()!=null)setItemSlot(EquipmentSlot.OFFHAND,issuedGun(loadout.secondary()));
        return true;
    }
    private static ItemStack issuedGun(MilitaryLoadoutProfile.Gun issue){
        var stack=new ItemStack(FirearmsRegistry.weapon(issue.weaponId()));FirearmItem.store(stack,new AmmoState(issue.magazine(),0,0));return stack;
    }
    public int reserveAmmo(String ammunition){return loadoutInventory.reserve(ammunition);}
    /** Only a real carried weapon can accept its matching ammunition from a finite external inventory. */
    public int receiveAmmo(Item ammunition,int offered){
        if(level().isClientSide||offered<=0)return 0;
        for(ItemStack stack:java.util.List.of(ammunitionWeapon(),secondaryWeapon())){
            var d=definition(stack);if(d!=null&&FirearmsRegistry.ammo(d.ammoId())==ammunition){loadoutInventory.allow(d);return loadoutInventory.receive(d.ammoId(),offered);}
        }return 0;
    }
    /** The deterministic M5 default remains separate from explicit native weighted assignment. */
    public void initializeWeapon(){
        if(level().isClientSide||weaponInitialized||!equipped())return;
        weaponInitialized=true;
        if(getMainHandItem().isEmpty()&&getOffhandItem().isEmpty()){
            var d=defaultWeapon();ItemStack gun=new ItemStack(FirearmsRegistry.weapon(d.id()));
            FirearmItem.store(gun,new AmmoState(d.capacity(),0,0));setItemSlot(EquipmentSlot.MAINHAND,gun);
            loadoutInventory=MilitaryLoadoutInventory.legacy(d,d.capacity()*3);
        }else loadoutInventory=MilitaryLoadoutInventory.legacy(definition(ammunitionWeapon()),0);
    }
    private String supplyAmmo(){
        String first=null;
        for(ItemStack stack:java.util.List.of(ammunitionWeapon(),secondaryWeapon())){
            var d=definition(stack);if(d==null)continue;loadoutInventory.allow(d);if(first==null)first=d.ammoId();
            if(loadoutInventory.deficit(d.ammoId())>0)return d.ammoId();
        }return first;
    }
    public Item requiredAmmoItem(){String ammo=supplyAmmo();return FirearmsRegistry.ammo(ammo==null?defaultWeapon().ammoId():ammo);}
    public int ammoDeficit(){String ammo=supplyAmmo();return ammo==null?0:loadoutInventory.deficit(ammo);}
    public int reserveAmmo(){var d=definition(ammunitionWeapon());return d==null?0:reserveAmmo(d.ammoId());}
    /** Caller must debit precisely the returned amount from its matching finite supply inventory. */
    public int receiveAmmo(int offered){return receiveAmmo(requiredAmmoItem(),offered);}
    public int magazineAmmo(){return FirearmItem.state(ammunitionWeapon(),reserveAmmo()).magazine();}
    public long meleeStarted(){return entityData.get(MELEE_STARTED);}
    private boolean reloadingWeapon(){
        var stack=getMainHandItem();var d=definition(stack);
        return d!=null&&MilitaryFireControl.reloading(FirearmItem.state(stack,0),d,FirearmReloadSystem.started(stack),level().getGameTime());
    }
    private boolean readyWeapon(){
        if(!equipped()||!(getMainHandItem().getItem() instanceof FirearmItem))return false;
        var d=weaponDefinition();long now=level().getGameTime();var state=FirearmItem.state(getMainHandItem(),reserveAmmo(d.ammoId()));
        if(state.magazine()==0){
            var reloaded=state.reload(d,now);int debit=state.reserve()-reloaded.reserve();
            if(debit>0&&loadoutInventory.consume(d.ammoId(),debit))com.codex.blacklight.firearms.FirearmReloadSystem.begin(getMainHandItem(),reloaded,now);
            return false;
        }return state.canFire(now);
    }
    private boolean hasAmmunition(ItemStack stack){var d=definition(stack);return d!=null&&(FirearmItem.state(stack,0).magazine()>0||reserveAmmo(d.ammoId())>0);}
    public boolean hasBattleAmmunition(){return equipped()&&(hasAmmunition(getMainHandItem())||hasAmmunition(getOffhandItem()));}

    /** A campaign core is a real block hit with a real carried rifle, never a timed objective deletion. */
    public boolean fireAtCampaignCore(BlockPos at){
        if(!(level() instanceof ServerLevel server)||!tacticsAvailable()
                ||!com.codex.blacklight.city.MilitaryCampaignSystem.authorizedCore(this,at))return false;
        ItemStack main=getMainHandItem(),other=getOffhandItem();
        var d=definition(main);
        if(d==null||d.kind()!=WeaponDefinition.Kind.BULLET||!hasAmmunition(main)){
            var second=definition(other);
            if(second==null||second.kind()!=WeaponDefinition.Kind.BULLET||!hasAmmunition(other))return false;
            setItemSlot(EquipmentSlot.MAINHAND,other);setItemSlot(EquipmentSlot.OFFHAND,main);d=second;
        }
        Vec3 start=getEyePosition().add(0,-.18,0),end=Vec3.atCenterOf(at);
        if(start.distanceToSqr(end)>28*28||!com.codex.blacklight.military.vehicle.VehicleDamageBridge.loaded(server,start,end))return false;
        var wall=server.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
        if(wall.getType()!=HitResult.Type.BLOCK||!wall.getBlockPos().equals(at))return false;
        var hit=FirearmsCombat.firstBulletBody(server,this,start,wall.getLocation());
        if(hit!=null)return false;
        if(com.codex.blacklight.military.vehicle.VehicleDamageBridge.nearest(server,this,null,start,wall.getLocation())!=null)return false;
        long now=server.getGameTime();var plan=MilitaryFireControl.plan(d,profile());int age=(int)Math.floorMod(now,plan.cycleTicks());
        boolean ready=readyWeapon();entityData.set(PHASE,reloadingWeapon()?MilitaryFireControl.RELOAD:plan.phase(age));
        if(!ready||!plan.canShoot(age,FirearmItem.state(getMainHandItem(),0),now))return true;
        var state=FirearmItem.state(getMainHandItem(),reserveAmmo(d.ammoId()));
        FirearmItem.store(getMainHandItem(),state.fire(d,now));
        FirearmsCombat.fire(this,d,end.subtract(start).normalize(),profile().damage()/d.damage());return true;
    }
    private void selectWeapon(LivingEntity target){
        if(!equipped())return;
        var main=getMainHandItem();var other=getOffhandItem();var a=definition(main);var b=definition(other);ItemStack selected=main;
        // Prefer the real finite launcher only when its shot and splash are safe; otherwise use the real bullet gun.
        if(b!=null&&b.kind()!=WeaponDefinition.Kind.BULLET&&hasAmmunition(other)&&safeExplosion(target,b))selected=other;
        else if(a!=null&&a.kind()!=WeaponDefinition.Kind.BULLET&&hasAmmunition(main)&&safeExplosion(target,a))selected=main;
        else if(b!=null&&b.kind()==WeaponDefinition.Kind.BULLET&&hasAmmunition(other))selected=other;
        if(selected==other){setItemSlot(EquipmentSlot.MAINHAND,other);setItemSlot(EquipmentSlot.OFFHAND,main);}
    }
    private java.util.UUID unitId;
    private boolean automaticUnitJoin=true;
    private String deployment="";
    private Vec3 deploymentOffset=Vec3.ZERO;
    private int deploymentCapacity=8;
    public String deployment(){return deployment;}
    public int deploymentCapacity(){return deploymentCapacity;}
    public MilitaryOrder.Point deploymentOrigin(){
        double angle=Math.toRadians(getYRot()-180),cos=Math.cos(angle),sin=Math.sin(angle);
        return new MilitaryOrder.Point(Math.rint((getX()+deploymentOffset.x*cos-deploymentOffset.z*sin)*2)/2,
                Math.rint((getY()+deploymentOffset.y)*2)/2,Math.rint((getZ()+deploymentOffset.x*sin+deploymentOffset.z*cos)*2)/2);
    }
    public void finishDeployment(){deployment="";deploymentOffset=Vec3.ZERO;}
    public abstract MilitaryFaction faction();
    /** Entity.getName still gives an explicit CustomName priority over this role-dependent default. */
    @Override protected net.minecraft.network.chat.Component getTypeName(){
        String suffix=commandRole()==MilitaryRole.TROOPER?(heavy()?"heavy":"soldier"):commandRole().id();
        return net.minecraft.network.chat.Component.translatable("entity.blacklight."+faction().id()+"_"+suffix);
    }
    public MilitaryRank rank() { int ordinal=entityData.get(RANK); return ordinal>=0&&ordinal<MilitaryRank.values().length?MilitaryRank.values()[ordinal]:MilitaryRank.PRIVATE; }
    public void setRank(MilitaryRank rank) { entityData.set(RANK,(rank==null?MilitaryRank.PRIVATE:rank).ordinal()); refreshCombatAttributes(); }
    public java.util.UUID unitId() { return unitId; }
    public void setUnitId(java.util.UUID id) { unitId=id; }
    public boolean automaticUnitJoin(){return automaticUnitJoin;}
    public void setAutomaticUnitJoin(boolean value){automaticUnitJoin=value;}
    public MilitaryCombatProfile profile() { return MilitaryCombatProfile.effective(faction(),heavy(),isMarine(),rank()); }
    private void refreshCombatAttributes(){
        if(level()==null||level().isClientSide)return;
        var p=profile();
        var maxHp=getAttribute(Attributes.MAX_HEALTH);
        if(maxHp!=null&&Math.abs(maxHp.getBaseValue()-p.health())>0.01){
            double prevMax=Math.max(1.0,maxHp.getBaseValue());
            float ratio=getHealth()/(float)prevMax;
            maxHp.setBaseValue(p.health());
            if(isAlive())setHealth(Math.min((float)p.health(),Math.max(1.0F,(float)(p.health()*ratio))));
        }
        var spd=getAttribute(Attributes.MOVEMENT_SPEED);if(spd!=null)spd.setBaseValue(p.speed());
        updateEquipmentProtection();
    }
    private BlockPos home;
    private FireTeamGoal fireTeamGoal;
    private String homeDimension = "";
    public MilitarySoldier(EntityType<? extends MilitarySoldier> type,Level level){this(type,level,MilitaryRole.TROOPER);}
    protected MilitarySoldier(EntityType<? extends MilitarySoldier> type,Level level,MilitaryRole role){
        super(type,level);xpReward=10;entityDefaultRole=role==null?MilitaryRole.TROOPER:role;
        entityData.set(COMMAND_ROLE,entityDefaultRole.ordinal());setRank(entityDefaultRole.defaultRank());
    }
    @Override protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level){return new MilitaryGroundNavigation(this,level);}
    public boolean heavy(){return getType()==com.codex.blacklight.registry.ModEntities.BLACKWATCH_HEAVY.get()||getType()==com.codex.blacklight.registry.ModEntities.MILITARY_HEAVY.get();}
    public int phase(){return entityData.get(PHASE);}
    /** Separate bank sampling permits deterministic actor fixtures without bypassing geometry. */
    protected double firingPostureSample(){return getRandom().nextDouble();}
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder){super.defineSynchedData(builder);builder.define(PHASE,0);builder.define(GUN_AIM_YAW,Float.NaN);builder.define(MELEE_STARTED,-1L);builder.define(RADIO_STARTED,-1L);builder.define(HIT_STARTED,-1L);builder.define(RANK,0);builder.define(EQUIPPED,true);builder.define(COMMAND_ROLE,0);builder.define(CANOPY,false);builder.define(CIVIC_UNIFORM,0);builder.define(TRAFFIC_CREW,false);}
    public static AttributeSupplier.Builder attributes(boolean heavy){return attributes(MilitaryFaction.BLACKWATCH,heavy);}
    public static AttributeSupplier.Builder attributes(MilitaryFaction faction,boolean heavy){
        var p=MilitaryCombatProfile.of(faction,heavy);
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH,p.health()).add(Attributes.MOVEMENT_SPEED,p.speed())
                .add(Attributes.ARMOR,p.armour()).add(Attributes.ATTACK_DAMAGE,heavy?4:2).add(Attributes.FOLLOW_RANGE,56)
                .add(Attributes.KNOCKBACK_RESISTANCE,p.knockbackResistance());
    }
    @Override protected void registerGoals(){
        goalSelector.addGoal(0,new FloatGoal(this));fireTeamGoal=new FireTeamGoal();goalSelector.addGoal(2,fireTeamGoal);
        goalSelector.addGoal(3,new DistrictMarchGoal());
        goalSelector.addGoal(6,new PatrolGoal());
        goalSelector.addGoal(7,new LookAtPlayerGoal(this,Player.class,10));goalSelector.addGoal(8,new RandomLookAroundGoal(this));
        targetSelector.addGoal(1,new HurtByTargetGoal(this,MilitarySoldier.class).setAlertOthers());
        targetSelector.addGoal(2,new NearestAttackableTargetGoal<>(this,LivingEntity.class,10,true,false,this::enemy));
    }
    private boolean enemy(LivingEntity target){
        return validTarget(target) && BlacklightInfectionSystem.isInfected(target);
    }
    public boolean validTarget(LivingEntity target) {
        return target != null && target.isAlive() && !target.isRemoved() && target != this
                && target.level() == level() && !isAlliedTo(target)
                && (!(target instanceof Player p) || !p.isCreative() && !p.isSpectator() && !DisguiseSystem.fooled(this, p));
    }
    @Override public boolean canBeAffected(net.minecraft.world.effect.MobEffectInstance effect){
        return !(BlacklightInfectionSystem.infectionImmune(this)&&effect.getEffect().value()==com.codex.blacklight.registry.ModEffects.BLACKLIGHT_INFECTION.value())
                &&super.canBeAffected(effect);
    }
    public boolean tacticsAvailable() {
        return isAlive() && !isRemoved() && !isNoAi() && !isPassenger() && !underCanopy()
                && !com.codex.blacklight.military.CasualtyRescueSystem.isDowned(this)
                && !com.codex.blacklight.combat.ImpactControl.stunned(this)
                && !BlacklightInfectionSystem.isInfected(this)
                && !ModAttachments.peekData(this, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY).active()
                && !ConsumeControl.ownsMotion(this);
    }
    public BlockPos home() {
        String dimension = level().dimension().location().toString();
        if (home == null || !dimension.equals(homeDimension)) { home = blockPosition().immutable(); homeDimension = dimension; }
        return home;
    }
    /** A delivered squad's territory starts at its real dismount position, not its former airborne spawn. */
    public void adoptFieldPost() {
        if(level().isClientSide||isPassenger()||!isAlive())return;
        BlackwatchSquadSystem.release(this);home=blockPosition().immutable();homeDimension=level().dimension().location().toString();
        // The home patrol service has its own persistent anchor, captured when this troop spawned in the air.
        com.codex.blacklight.city.MilitaryHomeSystem.chooseField(this);
    }
    private CompoundTag saveLoadout(){
        var snapshot=loadoutInventory.snapshot();var result=new CompoundTag();
        result.putInt("Schema",snapshot.schemaVersion());result.putBoolean("Initialized",snapshot.initialized());result.putBoolean("NativeIssued",snapshot.nativeIssued());
        if(snapshot.owner()!=null)result.putUUID("Owner",snapshot.owner());result.putString("Assignment",snapshot.assignment());
        var stocks=new CompoundTag();var limits=new CompoundTag();snapshot.reserves().forEach(stocks::putInt);snapshot.capacities().forEach(limits::putInt);
        result.put("Reserves",stocks);result.put("Capacities",limits);return result;
    }
    private static MilitaryLoadoutInventory loadLoadout(CompoundTag tag){
        try{
            if(!tag.contains("Schema",3)||!tag.contains("Initialized",1)||!tag.contains("NativeIssued",1)
                    ||!tag.contains("Assignment",8)||!tag.contains("Reserves",10)||!tag.contains("Capacities",10))throw new IllegalArgumentException("Missing typed ammunition fields");
            var stocks=tag.getCompound("Reserves");var limits=tag.getCompound("Capacities");
            if(stocks.getAllKeys().size()>WeaponCatalog.ALL.size()||limits.getAllKeys().size()>WeaponCatalog.ALL.size())throw new IllegalArgumentException("Too many ammunition kinds");
            var reserves=new java.util.LinkedHashMap<String,Integer>();var capacities=new java.util.LinkedHashMap<String,Integer>();
            for(String key:stocks.getAllKeys()){if(!stocks.contains(key,3))throw new IllegalArgumentException("Invalid stock type");reserves.put(key,stocks.getInt(key));}
            for(String key:limits.getAllKeys()){if(!limits.contains(key,3))throw new IllegalArgumentException("Invalid capacity type");capacities.put(key,limits.getInt(key));}
            return MilitaryLoadoutInventory.restore(new MilitaryLoadoutInventory.Snapshot(tag.getInt("Schema"),tag.getBoolean("Initialized"),tag.getBoolean("NativeIssued"),
                    tag.hasUUID("Owner")?tag.getUUID("Owner"):null,tag.getString("Assignment"),reserves,capacities));
        }catch(IllegalArgumentException failure){return MilitaryLoadoutInventory.legacy(null,0);}
    }
    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if(underCanopy())tag.putBoolean("PilotCanopy",true);
        if(civicUniform()>0)tag.putInt("CivicUniform",civicUniform());
        if(isTrafficCrew())tag.putBoolean("TrafficCrew",true);
        tag.putBoolean("MilitaryEquipped",equipped());tag.putBoolean("MilitaryWeaponInitialized",weaponInitialized);
        tag.putInt("MilitaryAmmoReserve",reserveAmmo());
        tag.put("MilitaryLoadout",saveLoadout());
        if(!stowedWeapon.isEmpty())tag.put("MilitaryStowedWeapon",stowedWeapon.save(registryAccess()));
        if(!stowedSecondary.isEmpty())tag.put("MilitaryStowedSecondary",stowedSecondary.save(registryAccess()));
        tag.putString("MilitaryRole",commandRole().id());
        tag.put("MilitaryTemper",temper().save());
        tag.putString("MilitaryRank",rank().id()); if(unitId!=null)tag.putUUID("MilitaryUnit",unitId);
        tag.putBoolean("MilitaryAutomaticJoin",automaticUnitJoin);
        if(!deployment.isEmpty()){tag.putString("MilitaryDeployment",deployment);tag.putInt("MilitaryDeploymentCapacity",deploymentCapacity);tag.putDouble("MilitaryDeploymentX",deploymentOffset.x);tag.putDouble("MilitaryDeploymentY",deploymentOffset.y);tag.putDouble("MilitaryDeploymentZ",deploymentOffset.z);}
        tag.putLong("BlackwatchHome", home().asLong()); tag.putString("BlackwatchHomeDimension", homeDimension);
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        if(fireTeamGoal!=null)fireTeamGoal.interrupt();
        cancelRadio();
        cover.clear();entityData.set(HIT_STARTED,-1L);
        super.readAdditionalSaveData(tag);
        entityData.set(CANOPY,tag.getBoolean("PilotCanopy"));
        setCivicUniform(tag.getInt("CivicUniform"));
        entityData.set(TRAFFIC_CREW,tag.getBoolean("TrafficCrew")||getPersistentData().getBoolean("BlacklightTrafficResident"));
        temper=tag.contains("MilitaryTemper",10)?SoldierTemper.load(tag.getCompound("MilitaryTemper")):null;
        // Vanilla bare /summon calls load before finalizeSpawn; only persisted equipment closes new issue.
        if(!tag.contains("HandItems")&&tag.getAllKeys().stream().noneMatch(key->key.startsWith("Military")||key.startsWith("Blackwatch")))return;
        entityData.set(EQUIPPED,!tag.contains("MilitaryEquipped")||tag.getBoolean("MilitaryEquipped"));
        // Loading an old missing/lost gun is not a new equipment issue.
        weaponInitialized=true;
        stowedWeapon=tag.contains("MilitaryStowedWeapon")?ItemStack.parseOptional(registryAccess(),tag.getCompound("MilitaryStowedWeapon")):ItemStack.EMPTY;
        stowedSecondary=tag.contains("MilitaryStowedSecondary")?ItemStack.parseOptional(registryAccess(),tag.getCompound("MilitaryStowedSecondary")):ItemStack.EMPTY;
        if(!equipped()){
            if(stowedWeapon.isEmpty())stowedWeapon=getMainHandItem();
            if(stowedSecondary.isEmpty())stowedSecondary=getOffhandItem();
            setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);setItemSlot(EquipmentSlot.OFFHAND,ItemStack.EMPTY);
        }
        if(tag.contains("MilitaryLoadout",10))loadoutInventory=loadLoadout(tag.getCompound("MilitaryLoadout"));
        else loadoutInventory=MilitaryLoadoutInventory.legacy(definition(ammunitionWeapon()),Math.max(0,Math.min(4096,tag.getInt("MilitaryAmmoReserve"))));
        updateEquipmentProtection();
        setRank(tag.contains("MilitaryRank")?MilitaryRank.fromId(tag.getString("MilitaryRank")):entityDefaultRole.defaultRank());
        var savedRole=MilitaryRole.parse(tag.getString("MilitaryRole"));
        var loadedRole=savedRole.orElseGet(()->MilitaryRole.migrate(rank(),entityDefaultRole));
        entityData.set(COMMAND_ROLE,loadedRole.ordinal());
        if(savedRole.isEmpty()&&rank().ordinal()<loadedRole.defaultRank().ordinal())setRank(loadedRole.defaultRank());
        unitId=tag.hasUUID("MilitaryUnit")?tag.getUUID("MilitaryUnit"):null;
        automaticUnitJoin=!tag.contains("MilitaryAutomaticJoin")||tag.getBoolean("MilitaryAutomaticJoin");
        deployment=tag.getString("MilitaryDeployment");deploymentCapacity=Math.max(1,Math.min(32,tag.getInt("MilitaryDeploymentCapacity")));
        deploymentOffset=new Vec3(tag.getDouble("MilitaryDeploymentX"),tag.getDouble("MilitaryDeploymentY"),tag.getDouble("MilitaryDeploymentZ"));
        if(!Double.isFinite(deploymentOffset.lengthSqr())||deploymentOffset.lengthSqr()>64*64)finishDeployment();
        home = tag.contains("BlackwatchHome", 4) ? BlockPos.of(tag.getLong("BlackwatchHome")) : null;
        homeDimension = tag.getString("BlackwatchHomeDimension");
    }
    @Override public void tick() {
        previousGunAimYaw=entityData.get(GUN_AIM_YAW);
        if (!level().isClientSide) {
            if(underCanopy()){
                if(onGround()||isInWaterOrBubble()||isPassenger()||!isAlive()){
                    entityData.set(CANOPY,false);
                    if(!isPassenger()&&isAlive())adoptFieldPost();
                }else{
                    var motion=getDeltaMovement();
                    setDeltaMovement(motion.x*.85,Math.max(-.16,motion.y),motion.z*.85);
                    fallDistance=0;
                }
            }
            BlacklightInfectionSystem.preserveBlackwatch(this);
            initializeWeapon();
            if(fireTeamGoal!=null)fireTeamGoal.recoverPosture();
            home();
            com.codex.blacklight.military.MilitaryOrganizationSystem.ensureMember(this);
            if (!tacticsAvailable()) suspendTactics();
            else {
                BlackwatchSquadSystem.tick(this);
                temper().observe(this,(ServerLevel)level());
                if ((tickCount + getId()) % 20 == 0) tickOfficerAndMedicSupport((ServerLevel) level());
            }
        }
        super.tick();
    }
    private void tickOfficerAndMedicSupport(ServerLevel server){
        if(isTrafficCrew())return;
        long now=server.getGameTime();
        // Officer rank aura (Sergeant+): steadies morale & reduces suppression for allies within 16-24m
        if(rank().ordinal()>=MilitaryRank.SERGEANT.ordinal()){
            double radius=commandRole()==MilitaryRole.COMMANDER?24.0:commandRole()==MilitaryRole.OFFICER?20.0:16.0;
            for(var ally:server.getEntitiesOfClass(MilitarySoldier.class,getBoundingBox().inflate(radius),
                    s->s.isAlive()&&!s.isTrafficCrew()&&!BlacklightInfectionSystem.isInfected(s)&&s.faction()==faction())){
                ally.grantOfficerAura(now+30L);
            }
        }
        // Field Medic duty: heals wounded standing nearby allies within 10m every 40t (never bypasses downed rescue!)
        if(isFieldMedic()&&(tickCount+getId())%40==0){
            MilitarySoldier patient=null;
            float worstRatio=0.92F;
            for(var ally:server.getEntitiesOfClass(MilitarySoldier.class,getBoundingBox().inflate(10.0),
                    s->s.isAlive()&&!s.isTrafficCrew()&&!BlacklightInfectionSystem.isInfected(s)&&!CasualtyRescueSystem.isDowned(s)
                            &&s.faction()==faction()&&s.getHealth()<s.getMaxHealth())){
                float r=ally.getHealth()/Math.max(1.0F,ally.getMaxHealth());
                if(r<worstRatio){worstRatio=r;patient=ally;}
            }
            if(patient!=null){
                patient.heal(3.5F);
                server.sendParticles(net.minecraft.core.particles.ParticleTypes.HEART,patient.getX(),patient.getY()+1.9,patient.getZ(),2,0.25,0.2,0.25,0.02);
            }
        }
    }
    /** Control can begin between entity ticks; clear both the visible and internal gun cycle now. */
    public void suspendTactics() {
        if (level().isClientSide) return;
        cover.clear();entityData.set(HIT_STARTED,-1L);
        cancelRadio();
        if (fireTeamGoal != null) fireTeamGoal.interrupt();
        entityData.set(PHASE, 0); getNavigation().stop(); setTarget(null);
        BlackwatchSquadSystem.release(this); BlackwatchSquadSystem.tick(this);
    }
    @Override public boolean isAlliedTo(Entity other){return other instanceof MilitarySoldier&&!BlacklightInfectionSystem.isInfected((LivingEntity)other)&&!BlacklightInfectionSystem.isInfected(this)||super.isAlliedTo(other);}
    @Override public boolean removeWhenFarAway(double distance){return !isPersistenceRequired();}
    private BlockPos districtDestination;
    private int districtRadius;
    private long districtLease;
    private long districtRetreat;
    private long formationLease=-1;
    private long rtsOrderUntil;
    private long casevacBoardUntil;
    public void holdDistrictSlot(BlockPos destination,boolean withdrawing){
        marchForDistrict(destination,2);formationLease=districtLease;districtRetreat=withdrawing?districtLease:0;
    }
    /** Dedicated RTS / CASEVAC sustained march or hold lease (survives full marches instead of expiring after 1.5s!). */
    public void orderRtsSlot(BlockPos destination,int radius,boolean holdPosition,int durationTicks){
        if(destination==null)return;
        long until=level().getGameTime()+Math.clamp(durationTicks,30,1200);
        districtDestination=destination.immutable();
        districtRadius=Math.max(1,radius);
        districtLease=until;
        formationLease=holdPosition?until:-1;
        districtRetreat=0;
        rtsOrderUntil=until;
    }
    public boolean hasActiveRtsOrder(){return level()!=null&&level().getGameTime()<=rtsOrderUntil&&districtDestination!=null;}
    public void clearRtsOrder(){rtsOrderUntil=0;}
    public BlockPos districtSlot(){return formationLease>=level().getGameTime()&&formationLease==districtLease?districtDestination:null;}
    public void withdrawForDistrict(BlockPos destination){
        marchForDistrict(destination,5);
        districtRetreat=level().getGameTime()+30;
    }
    public void withdrawForDistrict(BlockPos destination,int durationTicks){
        if(destination==null)return;
        long until=level().getGameTime()+Math.clamp(durationTicks,30,1200);
        formationLease=-1;
        districtDestination=destination.immutable();
        districtRadius=5;
        districtLease=until;
        districtRetreat=until;
    }
    /** Non-RTS sustained district march (does not clobber player RTS orders or block CASEVAC boarding). */
    public void marchForDistrict(BlockPos destination,int radius,int durationTicks){
        if(destination==null)return;
        formationLease=-1;
        districtDestination=destination.immutable();
        districtRadius=Math.max(1,radius);
        districtLease=level().getGameTime()+Math.clamp(durationTicks,30,1200);
        districtRetreat=0;
    }
    public void marchForCasevac(BlockPos destination,int radius){
        if(destination==null)return;
        long until=level().getGameTime()+40;
        formationLease=-1;
        districtDestination=destination.immutable();
        districtRadius=Math.max(1,radius);
        districtLease=until;
        districtRetreat=0;
        casevacBoardUntil=until;
    }
    public boolean retreatingForDistrict(){
        return districtRetreat>level().getGameTime() && districtDestination!=null
                && !districtDestination.closerToCenterThan(position(),5)
                && !com.codex.blacklight.city.MilitaryHomeSystem.ordered(this);
    }
    /** The saved campaign renews this local order. It owns MOVE ahead of idle/home patrol, but yields to combat. */
    public void marchForDistrict(BlockPos destination,int radius){
        formationLease=-1;
        districtDestination=destination.immutable();districtRadius=radius;districtLease=level().getGameTime()+30;districtRetreat=0;
    }
    /** Work requires standing at the actual bench or block, not the formation's two-block standoff. */
    public void walkToWork(BlockPos stand){marchForDistrict(stand,1);formationLease=districtLease;districtRetreat=0;}
    private final class DistrictMarchGoal extends Goal {
        private int countdown;
        DistrictMarchGoal(){setFlags(EnumSet.of(Flag.MOVE));}
        @Override public boolean canUse(){return districtDestination!=null && level().getGameTime()<=districtLease
                && tacticsAvailable() && getTarget()==null
                && (hasActiveRtsOrder() || level().getGameTime()<=casevacBoardUntil || !com.codex.blacklight.city.MilitaryHomeSystem.ordered(MilitarySoldier.this));}
        @Override public boolean canContinueToUse(){return canUse();}
        @Override public boolean requiresUpdateEveryTick(){return true;}
        @Override public void start(){countdown=0;}
        @Override public void stop(){getNavigation().stop();}
        @Override public void tick(){
            if(distanceToSqr(districtDestination.getCenter())<=districtRadius*districtRadius){getNavigation().stop();return;}
            if(--countdown>0)return;countdown=10;
            // MilitaryGroundNavigation only enqueues raw moveTo calls. Use the fleet's budgeted service to execute them.
            var center=districtDestination.getBottomCenter();
            var nearSide=position().subtract(center).multiply(1,0,1).normalize().scale(2);
             MilitaryFormationSystem.navigate(MilitarySoldier.this,districtSlot()!=null?center:center.add(nearSide),1);
        }
    }
    private final class PatrolGoal extends Goal {
        PatrolGoal() { setFlags(EnumSet.of(Flag.MOVE)); }
        @Override public boolean canUse() {
            long now = level().getGameTime();
            return tacticsAvailable() && getTarget() == null && !hasActiveRtsOrder()
                    && now > casevacBoardUntil
                    && ((districtDestination == null || (now > districtLease && now > districtRetreat))
                    || com.codex.blacklight.city.MilitaryHomeSystem.ordered(MilitarySoldier.this));
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() { BlackwatchSquadSystem.patrol(MilitarySoldier.this); }
        @Override public void stop() { getNavigation().stop(); }
    }
    private final class FireTeamGoal extends Goal {
        private long burstAt=-1,readyAt,meleeReadyAt;
        private MilitaryFireControl.Plan plan;
        private String firingWeapon="";
        private java.util.UUID meleeTarget;
        private ItemStack meleeWeapon=ItemStack.EMPTY;
        private Vec3 meleeDirection=Vec3.ZERO;
        private long meleeMotionAge;
        private Vec3 meleeWrist;
        private boolean meleeHit,coverPose,firingCrouch;
        private final MilitaryRiflePosture riflePosture=new MilitaryRiflePosture();
        private final InfantrySpacing spacing=new InfantrySpacing();
        private java.util.UUID postureTarget;
        private ItemStack postureWeapon=ItemStack.EMPTY;
        private long postureChangedAt=-1;
        private java.util.UUID aimingTarget;
        FireTeamGoal(){setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
        @Override public boolean canUse(){return equipped() && tacticsAvailable() && validTarget(getTarget());}
        @Override public void stop(){spacing.clear();cover.clear();cancelRadio();interrupt();entityData.set(PHASE,0);getNavigation().stop();}
        @Override public boolean requiresUpdateEveryTick(){return true;}
        @Override public void tick(){
            var target=getTarget();if(target==null)return;
            if (!tacticsAvailable() || !validTarget(target) || !BlackwatchSquadSystem.withinTerritory(MilitarySoldier.this, position())) {
                setTarget(null); stop(); return;
            }
            long now = level().getGameTime();
            if(aimingTarget!=null&&!aimingTarget.equals(target.getUUID()))interrupt();
            if(meleeStarted()>=0){tickMelee(target,now);return;}
            boolean hold=canFinishBeforeContact(target,now);
            var room=hold?InfantrySpacing.Choice.NORMAL:spacing.choose(MilitarySoldier.this,target,getHealth()<getMaxHealth()*.45F||reloadingWeapon()||magazineAmmo()==0,now);
            if(hold){spacing.clear();getNavigation().stop();}
            if(room==InfantrySpacing.Choice.MAKE_ROOM){
                temper().decision(temper().shaken()?"break_contact":"make_room");
                cancelRadio();interrupt();readyWeapon();getLookControl().setLookAt(target,30,30);
                entityData.set(PHASE,reloadingWeapon()?MilitaryFireControl.RELOAD:MilitaryFireControl.RECOVER);return;
            }
            boolean cornered=room==InfantrySpacing.Choice.NO_EXIT&&distanceToSqr(target)<=MilitaryFireControl.MELEE_RANGE*MilitaryFireControl.MELEE_RANGE;
            boolean sight=getSensing().hasLineOfSight(target);
            temper().decision(cornered?"no_exit":hold?"hold_shot":sight?"engaged":"reported");
            if(!cornered&&com.codex.blacklight.military.MilitaryTactics.tick(MilitarySoldier.this,target)){interrupt();entityData.set(PHASE,radioStarted()>=0?6:MilitaryFireControl.RECOVER);return;}
            selectWeapon(target);
            if(burstAt>=0&&!weaponDefinition().id().equals(firingWeapon))interrupt();
            double distance=distanceToSqr(target);
            var station=districtSlot();if(station!=null&&com.codex.blacklight.city.MilitaryHomeSystem.ordered(MilitarySoldier.this))station=null;
            if(!hold&&station!=null&&distance>9&&!spacing.delayFormation(now,station,target)){
                if(!station.closerToCenterThan(position(),2.5)){
                    interrupt();getLookControl().setLookAt(target,30,30);
                    if((now+getId())%8==0)MilitaryFormationSystem.navigate(MilitarySoldier.this,station.getBottomCenter(),1);
                    return;
                }
                if(!sight||!withinFiringRange(target)){setTarget(null);stop();return;}
            }
            var contact = BlackwatchSquadSystem.contact(MilitarySoldier.this);
            if (!sight || !withinFiringRange(target)) {
                interrupt(); entityData.set(PHASE,reloadingWeapon()?MilitaryFireControl.RELOAD:MilitaryFireControl.IDLE);
                if (contact.isPresent()) {
                    var point = BlackwatchSquadSystem.vector(contact.get().position());
                    getLookControl().setLookAt(point.x, point.y + 1, point.z, 30, 30);
                    BlackwatchSquadSystem.navigate(MilitarySoldier.this, point, 1);
                } else { setTarget(null); getNavigation().stop(); }
                return;
            }
            if (!BlackwatchSquadSystem.withinTerritory(MilitarySoldier.this, target.position())) { setTarget(null); stop(); return; }
            getLookControl().setLookAt(target,30,30);
            if(cornered&&now>=meleeReadyAt&&getMainHandItem().getItem() instanceof FirearmItem
                    &&!FirearmsCombat.protectedTarget(MilitarySoldier.this,target)&&clearLine(target)){
                interrupt();getNavigation().stop();meleeTarget=target.getUUID();meleeHit=false;meleeMotionAge=0;meleeWrist=null;
                meleeWeapon=getMainHandItem();
                meleeDirection=target.position().subtract(position()).multiply(1,0,1).normalize();
                setYRot((float)Math.toDegrees(Math.atan2(-meleeDirection.x,meleeDirection.z)));setYBodyRot(getYRot());
                entityData.set(MELEE_STARTED,now);entityData.set(PHASE,MilitaryFireControl.MELEE);
                meleeReadyAt=now+MilitaryFireControl.MELEE_COOLDOWN;return;
            }
            readyWeapon(); // Only an empty magazine initiates reload; shot cooldown is not reload.
            if(reloadingWeapon()){
                interrupt(false);entityData.set(PHASE,MilitaryFireControl.RELOAD);
                if(nearLowCover(target)){firingCrouch=false;coverPose=true;setPose(Pose.CROUCHING);getNavigation().stop();}
                else {leaveFiringCrouch();leaveCoverPose();BlackwatchSquadSystem.reposition(MilitarySoldier.this,target);}return;
            }
            if(!hasBattleAmmunition()){
                interrupt();entityData.set(PHASE,MilitaryFireControl.IDLE);
                BlackwatchSquadSystem.reposition(MilitarySoldier.this,target);return;
            }
            updateGunAim(target);
            updateFiringPosture(target,distance,now);
            boolean holdingPosture=firingCrouch&&riflePosture.stance()==MilitaryRiflePosture.Stance.CROUCHING;
            if(holdingPosture)getNavigation().stop();
            else if (!hold&&distance < 5 * 5) BlackwatchSquadSystem.reposition(MilitarySoldier.this, target);
            else if (station==null && distance > 14 * 14 && contact.isPresent())
                BlackwatchSquadSystem.reposition(MilitarySoldier.this,target);
            else if (burstAt >= 0 && now - burstAt < plan.leaseTicks()) getNavigation().stop();
            var squad = BlackwatchSquadSystem.squad(MilitarySoldier.this);
            if (burstAt >= 0 && now >= readyAt) {
                burstAt = -1; BlackwatchSquadSystem.release(MilitarySoldier.this);
            }
            boolean overwhelm = hordeOverwhelm(now);
            if (burstAt >= 0) {
                int age = (int) (now - burstAt);
                if (age < plan.leaseTicks() && ((!overwhelm && !squad.hasFirePermit(getUUID(), now)) || !clearShot(target))) {
                    interrupt(); entityData.set(PHASE,MilitaryFireControl.IDLE); return;
                }
                if(age<plan.leaseTicks()&&!rifleAimReady(target)){
                    // The native bank loses its AimingAtTarget condition. Release
                    // this MC squad lease without spending ammunition or snapping
                    // the gun; reacquisition must earn a fresh aiming window.
                    burstAt=-1;readyAt=now;BlackwatchSquadSystem.release(MilitarySoldier.this);
                    entityData.set(PHASE,MilitaryFireControl.AIM);getNavigation().stop();return;
                }
                entityData.set(PHASE,plan.phase(age));
                if(plan.canShoot(age,FirearmItem.state(getMainHandItem(),0),now)
                        &&(postureChangedAt<0||now-postureChangedAt>=MilitaryRiflePosture.TRANSITION_TICKS))fire(target);
                if(age>=plan.leaseTicks()){
                    BlackwatchSquadSystem.release(MilitarySoldier.this);if(!holdingPosture)BlackwatchSquadSystem.reposition(MilitarySoldier.this,target);
                }
                return;
            }
            if (now < readyAt) { entityData.set(PHASE,MilitaryFireControl.RECOVER); return; }
            if (!clearShot(target)) { BlackwatchSquadSystem.release(MilitarySoldier.this); entityData.set(PHASE, 0); BlackwatchSquadSystem.reposition(MilitarySoldier.this,target); return; }
            if(!rifleAimReady(target)){
                BlackwatchSquadSystem.release(MilitarySoldier.this);
                entityData.set(PHASE,MilitaryFireControl.AIM);getNavigation().stop();return;
            }
            plan=MilitaryFireControl.plan(weaponDefinition(),profile());
            if (overwhelm || squad.requestFire(getUUID(), now, plan.leaseTicks())) {
                firingWeapon=weaponDefinition().id();burstAt=now;readyAt=now+plan.cycleTicks();entityData.set(PHASE,MilitaryFireControl.AIM);
                if (distance >= 5 * 5) getNavigation().stop();
            } else {
                entityData.set(PHASE, 0);
                if(!holdingPosture)BlackwatchSquadSystem.reposition(MilitarySoldier.this, target);
            }
        }
        private boolean canFinishBeforeContact(LivingEntity enemy,long now){
            if(!(enemy instanceof BlacklightCommonInfected ordinary)||enemy.isInvulnerable()||temper().shaken()||temper().contacts()>1
                    ||retreatingForDistrict()||reloadingWeapon()||!(getMainHandItem().getItem() instanceof FirearmItem))return false;
            double distance=distanceTo(enemy);if(distance<=MilitaryFireControl.MELEE_RANGE||distance>11||!hasLineOfSight(enemy))return false;
            var gun=weaponDefinition();if(gun.kind()!=WeaponDefinition.Kind.BULLET)return false;
            double damage=profile().damage()*(1-Math.min(.8,enemy.getArmorValue()*.04));
            int hits=(int)Math.ceil((enemy.getHealth()+enemy.getAbsorptionAmount())/damage);
            if(hits<1||hits>4)return false;
            var ammo=FirearmItem.state(getMainHandItem(),0);
            if(ammo.magazine()<hits||!clearShot(enemy))return false;
            var towards=position().subtract(enemy.position()).multiply(1,0,1).normalize();
            double closing=towards.x*(enemy.getX()-enemy.xOld)+towards.z*(enemy.getZ()-enemy.zOld);
            int window=(int)Math.min(60,(distance-MilitaryFireControl.MELEE_RANGE)/Math.max(.065,closing));
            if(ordinary.attackStarted()>=0)window=Math.min(window,6);
            window-=1+(100-temper().training)/11+temper().pressure()/12;
            if(window<=0)return false;
            var fire=MilitaryFireControl.plan(gun,profile());long start=burstAt>=0?burstAt:Math.max(now,readyAt)+(rifleAimReady(enemy)?0:3);
            long next=Math.max(now,ammo.readyAt());next=Math.max(next,now+Math.max(0,enemy.invulnerableTime-10));
            if(!BlackwatchSquadSystem.squad(MilitarySoldier.this).canTakeTurn(getUUID(),now))return false;
            for(long t=Math.max(next,start);t<=now+window;t++){
                if(fire.phase((int)((t-start)%fire.cycleTicks()))!=MilitaryFireControl.FIRE)continue;
                if(--hits==0)return true;t+=Math.max(10,gun.cooldownTicks())-1;
            }return false;
        }
        private void updateGunAim(LivingEntity target){
            if(!rifleAimBank()){clearGunAim();aimingTarget=null;return;}
            aimingTarget=target.getUUID();
            Vec3 delta=target.getBoundingBox().getCenter().subtract(getEyePosition().add(0,-.18,0));
            float desired=MilitaryAimControl.bearing(delta.x,delta.z);
            if(!Float.isFinite(desired)){clearGunAim();return;}
            // The source uses a posed R_Wrist_Grapple. Our retargeted MC gun has
            // an authoritative world bearing instead; 30 degrees/tick preserves
            // the prior LookControl limit. Stationary feet turn with the gun.
            float rawOld = entityData.get(GUN_AIM_YAW);
            float old = Float.isFinite(rawOld) ? rawOld : yBodyRot;
            if(getNavigation().isDone()){
                setYRot(MilitaryAimControl.turn(getYRot(),desired));
                setYBodyRot(MilitaryAimControl.turn(yBodyRot,desired));
            }
            // MC anatomical adapter: a running soldier cannot rotate his torso
            // through 180 degrees. Waiting stops navigation so his feet can turn.
            float traverse=yBodyRot+Math.max(-75,Math.min(75,MilitaryAimControl.wrap(desired-yBodyRot)));
            float next=MilitaryAimControl.turn(old,traverse);
            if(!Float.isFinite(rawOld)||Math.abs(MilitaryAimControl.wrap(next-rawOld))>=2.0F)entityData.set(GUN_AIM_YAW,next);
        }
        private void interrupt() {
            interrupt(true);
        }
        private void interrupt(boolean releasePose) {
            long now = level().getGameTime();
            if (burstAt >= 0 && now - burstAt < profile().aimTicks()) readyAt = now;
            burstAt = -1; BlackwatchSquadSystem.release(MilitarySoldier.this);
            clearGunAim();aimingTarget=null;
            entityData.set(MELEE_STARTED,-1L);meleeTarget=null;meleeWeapon=ItemStack.EMPTY;
            meleeWrist=null;
            riflePosture.clear();postureTarget=null;postureWeapon=ItemStack.EMPTY;
            if(releasePose){leaveFiringCrouch();leaveCoverPose();}
        }
        private void updateFiringPosture(LivingEntity target,double distance,long now){
            // The authored rifleSoldier bank also admits SAW/sniper. This port's
            // bullet rifles/carbine/SAW map here; launchers and commanders do not.
            boolean supported=weaponDefinition().kind()==WeaponDefinition.Kind.BULLET
                    &&commandRole()!=MilitaryRole.OFFICER&&commandRole()!=MilitaryRole.COMMANDER;
            // MC firing band and grounded movement remain authoritative. Do not
            // kneel during a retreat, approach, impact, reload or ownership handoff.
            if(!supported||!onGround()||isInWaterOrBubble()||distance<25||distance>196||coverPose){
                riflePosture.clear();postureTarget=null;postureWeapon=ItemStack.EMPTY;leaveFiringCrouch();return;
            }
            if(!target.getUUID().equals(postureTarget)||postureWeapon!=getMainHandItem()){
                riflePosture.clear();leaveFiringCrouch();postureTarget=target.getUUID();postureWeapon=getMainHandItem();
            }
            if(riflePosture.stance()==MilitaryRiflePosture.Stance.CROUCHING
                    &&(!awayFromLedge()||!clearCrouchedLine(target)))riflePosture.stand(now,MilitarySoldier.this::firingPostureSample);
            var selected=riflePosture.choose(now,this::awayFromLedge,()->clearCrouchedLine(target),MilitarySoldier.this::firingPostureSample);
            if(selected==MilitaryRiflePosture.Stance.CROUCHING){
                if(getPose()!=Pose.CROUCHING){setPose(Pose.CROUCHING);postureChangedAt=now;}
                firingCrouch=true;getNavigation().stop();
            }else leaveFiringCrouch();
        }
        private boolean awayFromLedge(){
            if(!(level() instanceof ServerLevel server)||!onGround()||isInWaterOrBubble())return false;
            var box=getDimensions(Pose.STANDING).makeBoundingBox(position()).inflate(1);
            if(!com.codex.blacklight.military.vehicle.VehicleKinematics.loaded(server,box)
                    ||!level().getWorldBorder().isWithinBounds(box))return false;
            // Native NearRoofsEdge uses navigation geometry. The MC adapter
            // conservatively requires a supported nearby footprint, never a
            // new chunk or a teleport away from a ledge.
            for(double dx:new double[]{-.75,0,.75})for(double dz:new double[]{-.75,0,.75}){
                var below=BlockPos.containing(position().add(dx*getScale(),-.05,dz*getScale()));
                if(!level().getFluidState(below).isEmpty()||!level().getBlockState(below).isFaceSturdy(level(),below,net.minecraft.core.Direction.UP))return false;
            }
            return true;
        }
        private boolean clearCrouchedLine(LivingEntity target){
            if(!(level() instanceof ServerLevel server))return false;
            var box=getDimensions(Pose.CROUCHING).makeBoundingBox(position());
            if(!com.codex.blacklight.military.vehicle.VehicleKinematics.loaded(server,box.inflate(1))||!level().noCollision(MilitarySoldier.this,box))return false;
            // Keep the source lowered LoF probe, then test the actual MC muzzle
            // after changing dimensions. A standing-only sightline cannot admit kneeling.
            double standingEye=getDimensions(Pose.STANDING).eyeHeight(),crouchedEye=getDimensions(Pose.CROUCHING).eyeHeight();
            return clearLine(target,position().add(0,standingEye-.25,0))
                    &&clearLine(target,position().add(0,crouchedEye-.18,0));
        }
        private void leaveFiringCrouch(){
            if(!firingCrouch)return;
            if(getPose()!=Pose.CROUCHING){firingCrouch=false;return;}
            var box=getDimensions(Pose.STANDING).makeBoundingBox(position());
            if(com.codex.blacklight.military.vehicle.VehicleKinematics.loaded(level(),box.inflate(1))&&level().noCollision(MilitarySoldier.this,box)){
                firingCrouch=false;setPose(Pose.STANDING);postureChangedAt=level().getGameTime();
            }
        }
        private void recoverPosture(){
            // A canceled goal may no longer tick (disarmed, no target). Keep
            // retrying only safe collision expansion after its low beam clears.
            if(riflePosture.stance()==null)leaveFiringCrouch();
            if(coverPose&&!reloadingWeapon())leaveCoverPose();
        }
        private void leaveCoverPose(){
            if(!coverPose)return;
            if(getPose()!=Pose.CROUCHING){coverPose=false;return;}
            if(level().noCollision(MilitarySoldier.this,getDimensions(Pose.STANDING).makeBoundingBox(position()))){coverPose=false;setPose(Pose.STANDING);}
        }
        private boolean nearLowCover(LivingEntity target){
            if(!onGround()||isInWaterOrBubble()||isPassenger()||distanceToSqr(target)<36||weaponDefinition().kind()!=WeaponDefinition.Kind.BULLET)return false;
            Vec3 low=position().add(0,.55*getScale(),0),towards=target.getBoundingBox().getCenter();
            if(!com.codex.blacklight.military.vehicle.VehicleDamageBridge.loaded((ServerLevel)level(),low,towards))return false;
            var hit=level().clip(new ClipContext(low,towards,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,MilitarySoldier.this));
            if(hit.getType()!=HitResult.Type.BLOCK||low.distanceToSqr(hit.getLocation())>2.5*2.5)return false;
            Vec3 high=position().add(0,getDimensions(Pose.STANDING).eyeHeight(),0);
            return level().clip(new ClipContext(high,towards,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,MilitarySoldier.this)).getType()==HitResult.Type.MISS;
        }
        private void tickMelee(LivingEntity target,long now){
            long age=now-meleeStarted();getNavigation().stop();
            if(getMainHandItem()!=meleeWeapon){interrupt();entityData.set(PHASE,MilitaryFireControl.IDLE);return;}
            if(age<0||age>=MilitaryFireControl.MELEE_TICKS||!target.getUUID().equals(meleeTarget)){
                interrupt();entityData.set(PHASE,MilitaryFireControl.RECOVER);return;
            }
            entityData.set(PHASE,MilitaryFireControl.MELEE);
            var original=com.codex.blacklight.animation.P1MilitaryMotion.local();
            Vec3 previousWrist=meleeWrist;
            if(original!=null){
                var pose=original.sample("melee",Math.min(44,age*2.25));
                var before=original.sample("melee",Math.min(44,meleeMotionAge*2.25));
                var step=new org.joml.Vector3d(pose.joint("Motion_Root").position()).sub(before.joint("Motion_Root").position());
                Vec3 desired=originalWorldVector(step.x,0,step.z);
                // Native collision clips the authored stride; never teleport through blocks or force-load terrain.
                if(desired.lengthSqr()<=1&&BlackwatchSquadSystem.withinTerritory(MilitarySoldier.this,position().add(desired))
                        &&com.codex.blacklight.military.vehicle.VehicleDamageBridge.loaded((ServerLevel)level(),position(),position().add(desired)))
                    move(net.minecraft.world.entity.MoverType.SELF,desired);
                meleeMotionAge=age;
                var start=original.sample("melee",0).joint("Motion_Root").position();
                var wrist=new org.joml.Vector3d(pose.joint("Wrist_R").position()).sub(pose.joint("Motion_Root").position()).add(start);
                meleeWrist=position().add(originalWorldVector(wrist.x,wrist.y,wrist.z));
                if(previousWrist==null)previousWrist=meleeWrist;
            }
            if(meleeHit||!MilitaryFireControl.meleeContact(age)||!clearLine(target)
                    ||FirearmsCombat.protectedTarget(MilitarySoldier.this,target))return;
            // P1 uses Wrist_R with radius 1. Without the user's local curves, keep the authored fallback.
            Vec3 from=original!=null?previousWrist:getEyePosition().add(0,-.3,0),to=original!=null?meleeWrist:from.add(meleeDirection.scale(2.1));
            double radius=original!=null?getScale():.25;
            LivingEntity first=null;double nearest=Double.POSITIVE_INFINITY;
            for(var other:level().getEntitiesOfClass(LivingEntity.class,new AABB(from,to).inflate(radius+.15),e->e!=MilitarySoldier.this&&e.isAlive())){
                var box=other.getBoundingBox().inflate(radius);var contact=box.contains(from)?java.util.Optional.of(from):box.clip(from,to);
                if(contact.isPresent()&&from.distanceToSqr(contact.get())<nearest){nearest=from.distanceToSqr(contact.get());first=other;}
            }
            if(first!=target)return;
            meleeHit=true;
            if(target.hurt(damageSources().mobAttack(MilitarySoldier.this),profile().damage()*2.5F)){
                target.knockback(.35,-meleeDirection.x,-meleeDirection.z);
                playSound(net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_STRONG,.7F,1);
            }
        }
        private Vec3 originalWorldVector(double x,double y,double z){
            double side=getMainArm()==net.minecraft.world.entity.HumanoidArm.LEFT?1:-1;
            return new Vec3(meleeDirection.z*side*x-meleeDirection.x*z,y,-meleeDirection.x*side*x-meleeDirection.z*z).scale(getScale());
        }
    }
    private boolean clearShot(LivingEntity target) {
        if(!validTarget(target)||!clearLine(target))return false;
        var d=definition(getMainHandItem());return d!=null&&(d.kind()==WeaponDefinition.Kind.BULLET||safeExplosion(target,d));
    }
    private boolean clearLine(LivingEntity target){
        return clearLine(target,getEyePosition().add(0,-.18,0));
    }
    private boolean clearLine(LivingEntity target,Vec3 start){
        if(!(level() instanceof ServerLevel server)||!validTarget(target))return false;
        Vec3 end=target.getBoundingBox().getCenter();
        if(!com.codex.blacklight.military.vehicle.VehicleDamageBridge.loaded(server,start,end))return false;
        var wall=level().clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
        if(wall.getType()!=HitResult.Type.MISS)return false;
        var mechanical=com.codex.blacklight.military.vehicle.VehicleDamageBridge.nearest(server,this,null,start,end);
        // Source rifle LoF gates (startup315356/316044) must see the same
        // receiving bodies as the actual gun. LivingEntity-only picking misses
        // friendly aircraft and animated parts, wasting an otherwise safe burst.
        var hit=FirearmsCombat.firstBulletBody(server,this,start,end);
        // Match ordinary-bullet ordering: a farther protected chassis cannot
        // veto a nearer legitimate body that would already receive the shot.
        if(mechanical!=null&&(hit==null||mechanical.distance()<=start.distanceTo(hit.getLocation())+.001))
            return !com.codex.blacklight.military.vehicle.VehicleDamageBridge.protectedHull(this,mechanical.vehicle());
        if(hit==null)return true;
        if(hit.getEntity() instanceof BlackwatchHelicopter craft)
            return !com.codex.blacklight.military.vehicle.VehicleDamageBridge.protectedAircraft(this,craft);
        var receiver=com.codex.blacklight.combat.CombatTargeting.resolveTarget(hit.getEntity());
        return receiver!=null&&validTarget(receiver);
    }
    private Vec3 aimDirection(LivingEntity target,WeaponDefinition d){
        Vec3 delta=target.getBoundingBox().getCenter().subtract(getEyePosition().add(0,-.18,0));
        if(d.kind()==WeaponDefinition.Kind.BULLET||d.kind()==WeaponDefinition.Kind.ROCKET||d.kind()==WeaponDefinition.Kind.MISSILE)return delta.normalize();
        // ThrowableProjectile: dry drag .99, gravity .03 after each movement. Solve the low arc using that discrete drag sum.
        double horizontal=Math.sqrt(delta.x*delta.x+delta.z*delta.z),time=Math.max(1,horizontal/1.15),vx=0,vy=0;
        if(horizontal<1e-6)return delta.normalize();
        for(int i=0;i<8;i++){
            double sum=(1-Math.pow(.99,time))/.01;
            vx=horizontal/sum;vy=(delta.y+3*(time-sum))/sum;
            time=Math.max(1,Math.min(40,time*Math.sqrt(vx*vx+vy*vy)/1.15));
        }
        return new Vec3(delta.x/horizontal*vx,vy,delta.z/horizontal*vx).normalize();
    }
    private Vec3 explosiveImpact(LivingEntity target,WeaponDefinition d){
        if(!(level() instanceof ServerLevel server))return null;
        boolean straight=d.kind()==WeaponDefinition.Kind.ROCKET||d.kind()==WeaponDefinition.Kind.MISSILE;
        Vec3 from=getEyePosition().add(0,-.18,0),velocity=aimDirection(target,d).scale(straight?2.2F:1.15F);
        for(int step=0;step<40;step++){
            Vec3 to=from.add(velocity);
            if(!com.codex.blacklight.military.vehicle.VehicleDamageBridge.loaded(server,from,to)
                    ||!level().getFluidState(BlockPos.containing(from)).isEmpty()
                    ||!level().getFluidState(BlockPos.containing(to)).isEmpty())return null;
            var wall=level().clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
            Vec3 end=wall.getType()==HitResult.Type.MISS?to:wall.getLocation();
            var entityHit=ProjectileUtil.getEntityHitResult(level(),this,from,end,new AABB(from,end).inflate(.3),entity->entity!=this&&entity.isAlive()&&entity.isPickable());
            if(entityHit!=null)end=entityHit.getLocation();
            var mechanical=com.codex.blacklight.military.vehicle.VehicleDamageBridge.nearest(server,this,null,from,end);
            if(mechanical!=null)return mechanical.point();
            if(entityHit!=null||wall.getType()!=HitResult.Type.MISS)return end;
            from=to;velocity=velocity.scale(.99F);if(!straight)velocity=velocity.add(0,-.03,0);
        }
        return null;
    }
    private java.util.UUID cachedExplosiveTarget;
    private String cachedExplosiveWeapon;
    private long cachedExplosiveTick = Long.MIN_VALUE;
    private boolean cachedExplosiveSafe;

    private boolean safeExplosion(LivingEntity target,WeaponDefinition d){
        if(d.kind()==WeaponDefinition.Kind.BULLET||!validTarget(target)||distanceToSqr(target)<10*10||!clearLine(target))return false;
        long now = level().getGameTime();
        // Only short-circuit cached UNSAFE verdicts so a friendly stepping into the blast zone is always checked live!
        if (!cachedExplosiveSafe && cachedExplosiveTick != Long.MIN_VALUE && now >= cachedExplosiveTick && now - cachedExplosiveTick < 6L
                && target.getUUID().equals(cachedExplosiveTarget) && d.id().equals(cachedExplosiveWeapon)) {
            return false;
        }
        Vec3 center=explosiveImpact(target,d);
        boolean safe = false;
        if(center!=null&&center.distanceToSqr(getEyePosition().add(0,-.18,0))>=10*10){
            // Radius margin covers the living body's height and projectile collision inflation.
            double radius=d.radius()+1;
            safe = true;
            for(LivingEntity nearby:level().getEntitiesOfClass(LivingEntity.class,new AABB(center,center).inflate(radius),LivingEntity::isAlive)){
                if(nearby.getBoundingBox().getCenter().distanceToSqr(center)<=radius*radius&&!validTarget(nearby)){safe=false;break;}
            }
        }
        cachedExplosiveTarget = target.getUUID();
        cachedExplosiveWeapon = d.id();
        cachedExplosiveTick = now;
        cachedExplosiveSafe = safe;
        return safe;
    }
    private void fire(LivingEntity target){
        if(!(level() instanceof ServerLevel level) || !tacticsAvailable() || !validTarget(target)
                || !hasLineOfSight(target) || !withinFiringRange(target) || !clearShot(target) || !rifleAimReady(target)) return;
        if(!readyWeapon())return;
        var d=weaponDefinition();var state=FirearmItem.state(getMainHandItem(),reserveAmmo(d.ammoId()));
        FirearmItem.store(getMainHandItem(),state.fire(d,level.getGameTime()));
        Vec3 aim=aimDirection(target,d);
        if(d.kind()==WeaponDefinition.Kind.BULLET)aim=aim.add((random.nextDouble()-.5)*.035,(random.nextDouble()-.5)*.025,(random.nextDouble()-.5)*.035).normalize();
        FirearmsCombat.fire(this,d,aim,d.kind()==WeaponDefinition.Kind.BULLET?profile().damage()/d.damage():1);
    }
}
