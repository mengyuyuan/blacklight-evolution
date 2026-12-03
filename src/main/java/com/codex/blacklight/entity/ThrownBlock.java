package com.codex.blacklight.entity;

import com.codex.blacklight.combat.*;
import com.codex.blacklight.registry.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/** Carried terrain becomes one ballistic object; impact does not recursively break terrain. */
public final class ThrownBlock extends Projectile {
    private static final EntityDataAccessor<BlockState> BLOCK=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.BLOCK_STATE);
    private static final EntityDataAccessor<Integer> HOLDER=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> THROWING=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> SETTLED=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> CHARGE=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> TWO=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> PHASE=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.INT),TARGET=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> AIM_X=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.FLOAT),AIM_Y=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.FLOAT),AIM_Z=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<net.minecraft.core.BlockPos> SOURCE=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<CompoundTag> CARGO=SynchedEntityData.defineId(ThrownBlock.class,EntityDataSerializers.COMPOUND_TAG);
    private CompoundTag cachedCargoTag;private BlockThrowCargo cachedCargo;private int recoveryIndex;
    private long phaseAt,aimAt=-1,aimComputedAt=-1;
    private Vec3 aimPoint;
    private boolean assist=true,pendingRelease;
    private int chargeSnapshot;
    private final BlockThrowCharge charge=new BlockThrowCharge();
    private double impactKnockback=.85;
    private boolean armed,settled; private int age;private float impactDamage=8;
    public ThrownBlock(EntityType<? extends ThrownBlock> type,Level level){super(type,level);}
    public ThrownBlock(Level level,ServerPlayer owner,BlockState state){this(ModEntities.THROWN_BLOCK.get(),level);setOwner(owner);entityData.set(BLOCK,state);entityData.set(HOLDER,owner.getId());phaseAt=level.getGameTime();}
    @Override protected void defineSynchedData(){entityData.define(BLOCK,Blocks.STONE.defaultBlockState());entityData.define(HOLDER,-1);entityData.define(THROWING,false);entityData.define(SETTLED,false);entityData.define(CHARGE,0);entityData.define(TWO,false);entityData.define(CARGO,new CompoundTag());entityData.define(SOURCE,net.minecraft.core.BlockPos.ZERO);entityData.define(PHASE,0);entityData.define(TARGET,-1);entityData.define(AIM_X,0F);entityData.define(AIM_Y,0F);entityData.define(AIM_Z,0F);}
    public BlockState block(){return entityData.get(BLOCK);}
    public int holderId(){return entityData.get(HOLDER);}
    public void arm(){armed=true;}
    public boolean throwing(){return entityData.get(THROWING);}
    public boolean chargedImpact(){return chargeSnapshot >= BlockThrowTuning.MAX_CHARGE_TICKS * .75F;}
    public int chargeTicks(){return entityData.get(CHARGE);}
    private boolean validHolder(ServerPlayer p){return !level().isClientSide&&holderId()==p.getId()&&getOwner()==p&&p.level()==level()&&BlockThrowSystem.canUse(p);}
    public void setCargo(BlockThrowCargo cargo){entityData.set(CARGO,cargo.save());entityData.set(TWO,cargo.twoHanded());}
    public BlockThrowCargo cargo(){var tag=entityData.get(CARGO);if(cachedCargo==null||cachedCargoTag!=tag){cachedCargoTag=tag;cachedCargo=BlockThrowCargo.load(level(),tag,block());}return cachedCargo;}
    public boolean twoHanded(){return entityData.get(TWO);}
    public int phase(){return entityData.get(PHASE);}
    public int aimTarget(){return entityData.get(TARGET);}
    public Vec3 aimedVelocity(){return new Vec3(entityData.get(AIM_X),entityData.get(AIM_Y),entityData.get(AIM_Z));}
    public void beginPickup(ServerPlayer p,net.minecraft.core.BlockPos source){BlockThrowSystem.trackHeld(p,this);entityData.set(SOURCE,source);setPhase(p,0,"pickup");}
    public Vec3 carryCenter(Player p,Vec3 grip,float partial){
        if(phase()!=0)return grip;
        var action=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.PLAYER_ACTION);
        float t=net.minecraft.util.Mth.clamp((action.seconds(level().getGameTime()+partial)*20/BlockThrowMotion.pickupTicks(twoHanded())-.25F)/.65F,0,1);
        t=t*t*(3-2*t);return Vec3.atLowerCornerOf(entityData.get(SOURCE)).add(cargo().size().scale(.5)).lerp(grip,t);
    }
    private void setPhase(ServerPlayer p,int phase,String motion){entityData.set(PHASE,phase);phaseAt=level().getGameTime();BlockThrowMotion.play(p,twoHanded(),motion);}
    /** C uses this already claimed cargo. It never extracts or duplicates a block. */
    public void slamFrom(ServerPlayer p){
        if(!validHolder(p)||phase()!=1||pendingRelease||charge.active()||!p.onGround()||p.isInWaterOrBubble()
                ||WeaponCombatSystem.busy(p)||!BlockSlamMotion.available(twoHanded()))return;
        cancelCharge();chargeSnapshot=0;
        impactDamage=BlockThrowTuning.damage(BlockThrowSystem.level(p),0)*ThrowObjectSize.damageFactor(cargo().cells().size());
        impactKnockback=Math.min(4,1.2*ThrowObjectSize.damageFactor(cargo().cells().size()));
        entityData.set(THROWING,true);setPhase(p,BlockSlamMotion.PHASE,"slam");
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.GRAB_STAGE,ConsumeVisual.GRAB_ATTACK);
    }
    private void tickSlam(ServerPlayer p){
        var action=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.PLAYER_ACTION);long elapsed=level().getGameTime()-phaseAt;
        if(!validHolder(p)||!p.onGround()||p.isInWaterOrBubble()||elapsed<0
                ||!action.clipId().equals(BlockThrowMotion.key(twoHanded(),"slam"))||elapsed>200){drop();return;}
        p.setYRot(action.yaw());p.setYHeadRot(action.yaw());p.yBodyRot=action.yaw();
        p.setDeltaMovement(0,p.getDeltaMovement().y,0);
        Vec3 from=position(),to=anchor(p);
        if(!BlockThrowCollision.loaded(level(),from,to,cargo().half())){drop();return;}
        var wall=BlockThrowCollision.block(level(),this,from,to,cargo().half());
        int release=BlockSlamMotion.releaseTick(twoHanded());
        // Wind-up hitting a ceiling/wall cancels. It cannot deal an early remote hit.
        if(wall!=null&&elapsed<release-2){drop();return;}
        if(elapsed<release&&wall==null){setPos(to);setDeltaMovement(Vec3.ZERO);return;}
        // Let the existing swept projectile collision, damage and cargo recovery
        // handle the actual contact on the next tick. Preserve the actor's recovery.
        entityData.set(HOLDER,-1);BlockThrowSystem.clear(p);
        // Start the sweep at the previous grip, not past a creature crossed by the swing.
        Vec3 swing=to.subtract(from);
        setDeltaMovement(new Vec3(swing.x,Math.min(-1.15,swing.y),swing.z));
        hasImpulse=true;age=0;
    }
    public void acceptAim(ServerPlayer p,Vec3 point,boolean assist){
        long now=level().getGameTime();
        if(!validHolder(p)||!BlockThrowBallistics.finite(point)||point.distanceToSqr(p.getEyePosition())>128*128)return;
        aimPoint=point;this.assist=assist;aimAt=now;aimComputedAt=-1;
    }
    private void updateAim(ServerPlayer p,boolean force){
        long now=level().getGameTime();if(!force&&now-aimComputedAt<2)return;aimComputedAt=now;
        Vec3 point=aimPoint;
        if(point==null||now-aimAt>25)point=p.getEyePosition().add(Vec3.directionFromRotation(p.getXRot(),com.codex.blacklight.movement.TraversalSteering.cameraYaw(p)).scale(96));
        double speed=BlockThrowTuning.speed(BlockThrowSystem.level(p),pendingRelease?chargeSnapshot:chargeTicks())*ThrowObjectSize.speedFactor(cargo().cells().size());
        Vec3 origin=force?BlockThrowMotion.center(p,twoHanded(),0):BlockThrowMotion.launchOrigin(p,twoHanded());
        var aim=BlockThrowAim.solve(p,origin,point,assist,speed);
        entityData.set(TARGET,aim.target());entityData.set(AIM_X,(float)aim.velocity().x);entityData.set(AIM_Y,(float)aim.velocity().y);entityData.set(AIM_Z,(float)aim.velocity().z);
    }
    public void startCharge(ServerPlayer p){
        if(!validHolder(p)||pendingRelease||phase()>=4)return;
        charge.start(level().getGameTime());if(phase()==1)setPhase(p,2,"charge");
    }
    public void cancelCharge(){charge.cancel();entityData.set(CHARGE,0);}
    public void cancelInput(ServerPlayer p){
        if(pendingRelease||phase()>=4)return;cancelCharge();
        if(validHolder(p)&&phase()==2)setPhase(p,1,"hold");
    }
    public void releaseCharge(ServerPlayer p){
        if(!validHolder(p)||pendingRelease||phase()>=4)return;
        int ticks=charge.release(level().getGameTime());if(ticks>=0)commitThrow(p,ticks);
    }
    public void throwFrom(ServerPlayer p){if(validHolder(p)&&!pendingRelease&&phase()<4)commitThrow(p,0);}
    private void commitThrow(ServerPlayer p,int ticks){
        int tier=BlockThrowSystem.level(p);chargeSnapshot=ticks;
        impactDamage=BlockThrowTuning.damage(tier,ticks)*ThrowObjectSize.damageFactor(cargo().cells().size());impactKnockback=Math.min(4,BlockThrowTuning.knockback(tier,ticks)*ThrowObjectSize.damageFactor(cargo().cells().size()));
        cancelCharge();pendingRelease=true;entityData.set(THROWING,true);
        if(phase()==1)setPhase(p,2,"charge");
    }
    private Vec3 anchor(Player p){return carryCenter(p,BlockThrowMotion.center(p,twoHanded(),1),1);}
    public void drop(){
        if(level().isClientSide)return;
        cancelCharge();
        if(getOwner() instanceof ServerPlayer p&&holderId()==p.getId()&&p.level()==level()){setPos(p.position().add(0,.5,0));BlockThrowSystem.clear(p);BlockThrowMotion.clear(p);}
        entityData.set(HOLDER,-1);entityData.set(SETTLED,true);settled=true;setDeltaMovement(Vec3.ZERO);
        recover();
    }
    private static int recoveryCount(net.minecraft.world.level.block.state.BlockState state){
        var slab=net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE;
        return state.hasProperty(slab)&&state.getValue(slab)==net.minecraft.world.level.block.state.properties.SlabType.DOUBLE?2:1;
    }
    private void recover(){
        if(!armed){discard();return;}
        if(!level().getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)){discard();return;}
        // A cancelled item spawn retains the saved projectile, retrying without duplicating.
        var cells=cargo().cells();
        while(recoveryIndex<cells.size()){
            var item=new net.minecraft.world.entity.item.ItemEntity(level(),getX(),getY(),getZ(),new net.minecraft.world.item.ItemStack(cells.get(recoveryIndex).state().getBlock().asItem(), recoveryCount(cells.get(recoveryIndex).state())));item.setDefaultPickUpDelay();
            if(!level().addFreshEntity(item))return;recoveryIndex++;
        }
        armed=false;discard();
    }
    @Override public void tick(){
        super.tick();age++;
        if(holderId()>=0){
            var entity=level().getEntity(holderId());
            if(entity instanceof Player p&&p.isAlive()&&!p.isSpectator()&&!p.isPassenger()&&(level().isClientSide||getOwner()==p)){
                BlockThrowSystem.trackHeld(p,this);
                if(phase()==BlockSlamMotion.PHASE&&!level().isClientSide&&p instanceof ServerPlayer server){tickSlam(server);return;}
                setPos(anchor(p));setDeltaMovement(Vec3.ZERO);
                if(!level().isClientSide&&p instanceof ServerPlayer server){
                    if(!BlockThrowSystem.canUse(server)){drop();return;}
                    long now=level().getGameTime();
                    String expected=BlockThrowMotion.key(twoHanded(),switch(phase()){case 0->"pickup";case 2->"charge";case 4->"release";default->"hold";});
                    var action=com.codex.blacklight.registry.ModAttachments.getData(server,ModAttachments.PLAYER_ACTION);
                    if(!action.clipId().equals(expected)){
                        com.codex.blacklight.registry.ModAttachments.setData(server,ModAttachments.PLAYER_ACTION,new com.codex.blacklight.animation.NativeActionState(expected,phaseAt,0,0,com.codex.blacklight.animation.MotionLibrary.duration(expected),com.codex.blacklight.movement.TraversalSteering.cameraYaw(server),phase()==1,-1,action.revision()+1));
                    }
                    server.setYRot(com.codex.blacklight.movement.TraversalSteering.cameraYaw(server));
                    charge.tick(now);int nextCharge=charge.ticks(now);int curCharge=entityData.get(CHARGE);
                    if(nextCharge==0&&curCharge!=0||nextCharge>=com.codex.blacklight.combat.BlockThrowTuning.MAX_CHARGE_TICKS&&curCharge<com.codex.blacklight.combat.BlockThrowTuning.MAX_CHARGE_TICKS||Math.abs(nextCharge-curCharge)>=3)entityData.set(CHARGE,nextCharge);
                    if(phase()==0&&now-phaseAt>=BlockThrowMotion.pickupTicks(twoHanded())){
                        setPhase(server,1,"hold");if(pendingRelease||charge.active())setPhase(server,2,"charge");
                    }
                    if(phase()==2&&!pendingRelease&&!charge.active())setPhase(server,1,"hold");
                    if(phase()==2&&pendingRelease&&now-phaseAt>=BlockThrowMotion.windupTicks(twoHanded())){
                        setPhase(server,4,"release");com.codex.blacklight.registry.ModAttachments.setData(server,ModAttachments.GRAB_STAGE,ConsumeVisual.THROW);
                    }
                    updateAim(server,false);
                    if(phase()==4&&now-phaseAt>=BlockThrowMotion.releaseTicks(twoHanded())){
                        Vec3 start=p.getEyePosition(),end=BlockThrowMotion.center(p,twoHanded(),0);
                        var obstruction=level().clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p));
                        if(obstruction.getType()!=HitResult.Type.MISS){drop();return;}
                        updateAim(server,true);entityData.set(HOLDER,-1);BlockThrowSystem.clear(server);
                        setPos(end);setDeltaMovement(aimedVelocity());hasImpulse=true;age=0;
                    }
                }
                return;
            }
            if(!level().isClientSide)drop();return;
        }
        if(settled||entityData.get(SETTLED)){if(!level().isClientSide&&age%20==0)recover();return;}
        if(level().isClientSide){setPos(position().add(getDeltaMovement()));setDeltaMovement(BlockThrowBallistics.nextVelocity(getDeltaMovement(),isInWater()));return;}
        if(!armed){discard();return;}
        var start=position();var velocity=getDeltaMovement();var end=start.add(velocity);
        if(!Double.isFinite(velocity.lengthSqr())||velocity.lengthSqr()>64*64||!BlockThrowCollision.loaded(level(),start,end,cargo().half())||age>BlockThrowBallistics.LIFE||getY()<level().getMinBuildHeight()){drop();return;}
        var wall=BlockThrowCollision.block(level(),this,start,end,cargo().half());if(wall!=null)end=wall;
        var victim=BlockThrowCollision.entity(level(),this,start,end,cargo().half(),this::canHitEntity);
        var mechanical=com.codex.blacklight.military.vehicle.VehiclePhysicalDamageBridge.nearest((net.minecraft.server.level.ServerLevel)level(),this,start,end,cargo().half());
        double wallDistance=wall==null?Double.POSITIVE_INFINITY:start.distanceTo(wall);
        if(victim!=null&&start.distanceTo(victim.getLocation())>=wallDistance-1e-5)victim=null;
        if(mechanical!=null&&mechanical.distance()>=wallDistance-1e-5)mechanical=null;
        if(mechanical!=null&&victim!=null){if(mechanical.distance()<=start.distanceTo(victim.getLocation())+1e-5)victim=null;else mechanical=null;}
        if(victim!=null||mechanical!=null||wall!=null){
            Vec3 impact=mechanical!=null?mechanical.point():victim!=null?victim.getLocation():wall;
            setPos(impact);
            if(mechanical!=null&&getOwner() instanceof LivingEntity actor)
                com.codex.blacklight.military.vehicle.VehicleDamageBridge.hurtPhysical(actor,mechanical.vehicle(),impactDamage,this,mechanical.point());
            if(victim!=null&&victim.getEntity() instanceof BlackwatchHelicopter craft&&getOwner() instanceof ServerPlayer owner){
                com.codex.blacklight.military.vehicle.VehicleDamageBridge.hurtPhysicalAircraft(owner,craft,impactDamage,this,impact,
                        ()->!isRemoved()&&getOwner()==owner&&level()==craft.level());
            }
            boolean directHit=false;
            if(victim!=null&&victim.getEntity() instanceof LivingEntity target&&allowed(target)){
                if(BlockThrowCollision.hurt(victim,damageSources().thrown(this,getOwner()),impactDamage)){
                    directHit=true;
                    var push=velocity.normalize().scale(impactKnockback);
                    if(!com.codex.blacklight.combat.CombatTargeting.anchoredBody(target)
                            &&!(target instanceof EncounterMob mother && mother.goddess.active())){
                        target.push(push.x,Math.min(.65,.2+impactKnockback*.15),push.z);
                        target.hurtMarked=true;
                    }
                    com.codex.blacklight.combat.WeaponImpact.contact(
                            getOwner() instanceof net.minecraft.server.level.ServerPlayer owner && owner.level()==level() ? owner : null,
                            target,
                            impactDamage>=20?com.codex.blacklight.combat.ImpactTier.FINISHER:com.codex.blacklight.combat.ImpactTier.HEAVY,true,
                            com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HAMMER_SLAM);
                    // A charged block that kills outright bursts the body like a full-charge blow.
                    if(chargeSnapshot>=com.codex.blacklight.combat.BlockThrowTuning.MAX_CHARGE_TICKS*.9||impactDamage>=target.getMaxHealth()*1.5F)
                        com.codex.blacklight.combat.HeavyBlow.shatter(target,velocity);
                }
            }
            var debrisLevel=(net.minecraft.server.level.ServerLevel)level();
            debrisLevel.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK,block()),getX(),getY(),getZ(),24,.35,.35,.35,.12);
            // The thrown block breaks apart: real block chunks scatter off the contact, more for a bigger charge.
            double charge=Math.min(1,chargeSnapshot/(double)com.codex.blacklight.combat.BlockThrowTuning.MAX_CHARGE_TICKS);
            for(int i=0;i<8;i++){
                double a=i*Math.PI/4,dx=Math.cos(a),dz=Math.sin(a);
                debrisLevel.sendParticles(ModParticles.HAMMER_WAVE_DUST.get(),impact.x+dx*.45,impact.y+.1,impact.z+dz*.45,0,dx*(.12+.08*charge),0,dz*(.12+.08*charge),1);
            }
            debrisLevel.sendParticles(ModParticles.HAMMER_BURST_DUST.get(),impact.x,impact.y+.1,impact.z,4+(int)Math.round(4*charge),.35,.12,.35,.08);
            int chunks=4+(int)Math.round(4*charge)+Math.min(4,cargo().cells().size()/3);
            var back=velocity.lengthSqr()<1e-6?Vec3.ZERO:velocity.normalize().scale(-.18);
            for(int i=0;i<chunks;i++){
                var rnd=new Vec3(random.nextDouble()-.5,random.nextDouble()*.5+.15,random.nextDouble()-.5);
                com.codex.blacklight.movement.LandingDebrisSystem.fragment(debrisLevel,position().add(rnd.scale(cargo().half().length())),cargo().cells().isEmpty()?block():cargo().cells().get(random.nextInt(cargo().cells().size())).state(),
                        back.add(rnd.scale(.35+.25*charge)),(float)(.14+random.nextDouble()*.18),22+random.nextInt(12));
            }
            level().playSound(null,blockPosition(),block().getSoundType().getBreakSound(),net.minecraft.sounds.SoundSource.PLAYERS,1.1F,.7F);
            level().playSound(null,blockPosition(),net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE,net.minecraft.sounds.SoundSource.PLAYERS,(float)(.42+.25*charge),(float)(.62-.10*charge));
            float shakeBase=(float)(.75+.45*charge);
            for(var nearby:debrisLevel.players()){
                if(directHit&&nearby==getOwner())continue;
                double dist=nearby.position().distanceTo(impact);
                if(dist<=18D){
                    float falloff=(float)Math.max(.18,1D-dist/18D);
                    com.codex.blacklight.forge.PacketDistributor.sendToPlayer(nearby,new com.codex.blacklight.network.PhysicalFeedbackPayload(
                            com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HAMMER_SLAM,shakeBase*falloff));
                }
            }
            drop();return;
        }
        setPos(end);setDeltaMovement(BlockThrowBallistics.nextVelocity(velocity,isInWater()));
    }
    private boolean allowed(LivingEntity target){
        return getOwner()!=target&&(getOwner()==null||!getOwner().isAlliedTo(target))
                &&(!(getOwner() instanceof Player p)||!(target instanceof Player q)||p.canHarmPlayer(q));
    }
    @Override protected boolean canHitEntity(Entity e){
        if(e instanceof BlackwatchHelicopter craft)return craft.health()>0&&super.canHitEntity(e)&&getOwner()!=null&&craft!=getOwner().getRootVehicle();
        var living=CombatTargeting.resolveTarget(e);return living!=null&&super.canHitEntity(e)&&living!=getOwner()&&allowed(living);}
    @Override protected void addAdditionalSaveData(CompoundTag tag){super.addAdditionalSaveData(tag);tag.put("Block",NbtUtils.writeBlockState(block()));tag.putBoolean("Armed",armed);tag.putBoolean("Recover",settled||holderId()>=0);tag.putInt("Age",age);tag.putInt("ImpactCharge",chargeSnapshot);tag.putFloat("Damage",impactDamage);tag.putBoolean("TwoHanded",twoHanded());tag.put("Cargo",cargo().save());tag.putInt("Recovered",recoveryIndex);tag.putDouble("Knockback",impactKnockback);}
    @Override protected void readAdditionalSaveData(CompoundTag tag){super.readAdditionalSaveData(tag);entityData.set(BLOCK,NbtUtils.readBlockState(level().holderLookup(Registries.BLOCK),tag.getCompound("Block")));setCargo(BlockThrowCargo.load(level(),tag.getCompound("Cargo"),block()));recoveryIndex=Math.max(0,Math.min(cargo().cells().size(),tag.getInt("Recovered")));armed=tag.getBoolean("Armed");settled=tag.getBoolean("Recover");entityData.set(SETTLED,settled);age=tag.getInt("Age");chargeSnapshot=Math.max(0, Math.min(BlockThrowTuning.MAX_CHARGE_TICKS,tag.getInt("ImpactCharge")));float savedDamage=tag.getFloat("Damage");impactDamage=Float.isFinite(savedDamage)?Math.max(0,Math.min(100,savedDamage)):0;double savedKnockback=tag.getDouble("Knockback");impactKnockback=Double.isFinite(savedKnockback)?Math.max(0,Math.min(4,savedKnockback)):0;}
}
