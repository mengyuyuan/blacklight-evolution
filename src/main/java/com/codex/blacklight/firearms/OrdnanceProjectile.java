package com.codex.blacklight.firearms;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.*;
import net.minecraft.network.syncher.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import com.codex.blacklight.combat.*;
import com.codex.blacklight.infection.InfectedAttackStyle;
import com.codex.blacklight.military.vehicle.VehicleDamageBridge;
import java.util.HashSet;
import java.util.UUID;

/** One committed impact; the thermal round adds an outer pressure front without igniting terrain. */
public final class OrdnanceProjectile extends ThrowableItemProjectile {
    private static final EntityDataAccessor<Integer> KIND=SynchedEntityData.defineId(OrdnanceProjectile.class,EntityDataSerializers.INT);
    private boolean detonated;
    private long impactEpoch;
    public OrdnanceProjectile(EntityType<? extends OrdnanceProjectile> type,Level level){super(type,level);}
    public OrdnanceProjectile(Level level,LivingEntity owner,WeaponDefinition.Kind kind){
        super(com.codex.blacklight.registry.ModEntities.MILITARY_ORDNANCE.get(),owner,level);
        entityData.set(KIND,kind.ordinal());setItem(new ItemStack(FirearmsRegistry.ammo(definition().ammoId())));
        setNoGravity(!OrdnanceTuning.curved(kind));
    }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder){super.defineSynchedData(builder);builder.define(KIND,WeaponDefinition.Kind.GRENADE.ordinal());}
    public WeaponDefinition definition(){return WeaponCatalog.projectileByIndex(entityData.get(KIND));}
    @Override protected Item getDefaultItem(){return Items.FIRE_CHARGE;}
    @Override protected boolean canHitEntity(Entity entity){return entity!=getOwner()&&super.canHitEntity(entity);}
    @Override protected void onHit(HitResult result){
        if(!(level() instanceof ServerLevel level)){super.onHit(result);return;}
        if(isRemoved()||detonated)return;
        // Commit before block hooks, infection callbacks, hurt/loot callbacks or
        // effects can reenter/save this projectile. A spent save never replays.
        detonated=true;long epoch=impactEpoch;
        Vec3 incomingFrom=position(),incomingDirection=getDeltaMovement();
        Vec3 center=result.getLocation();
        if(result instanceof BlockHitResult block)center=center.add(Vec3.atLowerCornerOf(block.getDirection().getNormal()).scale(.04));
        setPos(center);
        super.onHit(result);if(!currentImpact(epoch))return;
        var d=definition();LivingEntity owner=getOwner() instanceof LivingEntity living&&living.isAlive()&&!living.isRemoved()&&living.level()==level?living:null;
        if(d.kind()==WeaponDefinition.Kind.INFECTION&&owner instanceof net.minecraft.world.entity.player.Player)com.codex.blacklight.infection.WorldOutbreakSystem.release(level,blockPosition());
        if(!currentImpact(epoch))return;
        boolean thermal=d.kind()==WeaponDefinition.Kind.THERMOBARIC;
        boolean submerged=thermal&&ThermobaricWave.submerged(level,center);
        var direct=result instanceof EntityHitResult hit?CombatTargeting.resolveTarget(hit.getEntity()):null;
        var directBody=AnimatedHurtBody.of(direct);
        var directContact=directBody==null?null:HydraHurtContact.ray(directBody.hurtRegions(0),incomingFrom,
                center.add(incomingDirection.normalize().scale(.0001)),InfectedAttackStyle.CRUSH);
        final Vec3 blastCenter=center;double radius=d.radius();var receipts=new HashSet<UUID>();
        for(LivingEntity target:CombatTargeting.candidates(this,new AABB(center,center).inflate(radius),LivingEntity::isAlive)){
            if(!currentImpact(epoch)||owner!=null&&!ownsImpact(level,owner))return;
            if(owner==null||!allowedLiving(level,owner,target)||receipts.contains(target.getUUID()))continue;
            // A direct part keeps its already narrowed contact, but still receives
            // only this one ordinary blast debit, never a second direct-hit bonus.
            OrdnanceBodyContact.Surface surface=target==direct&&directContact!=null&&exposed(level,blastCenter,directContact.point(),radius)
                    ?new OrdnanceBodyContact.Surface(target,directContact.point(),directContact)
                    :OrdnanceBodyContact.nearest(target,center,point->exposed(level,blastCenter,point,radius));
            if(surface==null||!receipts.add(target.getUUID()))continue;
            if(d.kind()==WeaponDefinition.Kind.INFECTION){
                if(owner instanceof net.minecraft.world.entity.player.Player)com.codex.blacklight.infection.BlacklightInfectionSystem.infect(target,this);
                else com.codex.blacklight.infection.BlacklightInfectionSystem.infectNaturally(target,this);
            }
            else {
                float fraction=OrdnanceTuning.falloff(d,center.distanceTo(surface.point()));
                if(surface.hurt(damageSources().explosion(this,owner),d.damage()*fraction)
                        &&currentImpact(epoch)&&ownsImpact(level,owner)&&target.isAlive()&&target.level()==level){
                    Vec3 outward=target.getBoundingBox().getCenter().subtract(center);
                    VehicleOrdnanceProjectile.impactImpulse(target,outward,OrdnanceTuning.impulse(d)*fraction);
                    if(thermal&&!submerged)ThermobaricWave.burn(target,4);
                }
            }
        }
        if(!currentImpact(epoch)||owner!=null&&!ownsImpact(level,owner))return;
        if(owner!=null)VehicleDamageBridge.blast(level,owner,d,center,this,null);
        if (owner instanceof net.minecraft.server.level.ServerPlayer player && currentImpact(epoch) && ownsImpact(level, owner))
            com.codex.blacklight.combat.ExternalOrdnance.blast(player, d, center, this);
        if(!currentImpact(epoch)||owner!=null&&!ownsImpact(level,owner))return;
        if(owner!=null)FirearmBlockDamage.blast(level,owner,d,center);
        if(!currentImpact(epoch)||owner!=null&&!ownsImpact(level,owner))return;
        GunplayEffects.explosion(level,owner,d,center,result instanceof BlockHitResult block?Vec3.atLowerCornerOf(block.getDirection().getNormal()):new Vec3(0,1,0));
        if(currentImpact(epoch)){
            if(thermal&&owner!=null&&ownsImpact(level,owner))ThermobaricWave.launch(level,owner,this,center,receipts,submerged);
            discard();
        }
    }
    private boolean currentImpact(long epoch){return detonated&&impactEpoch==epoch&&!isRemoved();}
    private boolean ownsImpact(ServerLevel level,LivingEntity owner){return getOwner()==owner&&VehicleDamageBridge.valid(owner,level);}
    private boolean exposed(ServerLevel level,Vec3 center,Vec3 surface,double radius){
        return radius>0&&center.distanceToSqr(surface)<=radius*radius&&VehicleDamageBridge.loaded(level,center,surface)
                &&level.clip(new ClipContext(center,surface,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this)).getType()==HitResult.Type.MISS;
    }
    static boolean allowedLiving(ServerLevel level,LivingEntity owner,LivingEntity target){
        if (owner instanceof net.minecraft.server.level.ServerPlayer
                && com.codex.blacklight.combat.ExternalOrdnance.passenger(target)) return false;
        if(!target.isAlive()||target.isRemoved()||target.level()!=level||FirearmsCombat.protectedTarget(owner,target))return false;
        return !(owner instanceof net.minecraft.world.entity.player.Player a&&target instanceof net.minecraft.world.entity.player.Player b)
                ||level.getServer().isPvpAllowed()&&a.canHarmPlayer(b);
    }
    private Vec3 shotStart;
    private UUID guidedTarget;

    void configureFlight(Vec3 origin){
        configurePlayerFlight(origin,null);
    }

    void configurePlayerFlight(Vec3 origin,FirearmAim.Shot shot){
        shotStart=origin;
        guidedTarget=null;
        var weapon=definition();
        if(weapon.kind()!=WeaponDefinition.Kind.MISSILE||!(getOwner() instanceof net.minecraft.server.level.ServerPlayer player))return;
        var selected=CombatTargeting.lockedSelection(player);
        if(selected==null)return;
        Vec3 point;
        if(shot!=null&&shot.origin().equals(origin)){
            // Same trigger pull only. Never transfer a result to a new lock or to a later tick.
            if(shot.lock()!=selected||shot.aim()==null)return;
            point=shot.aim();
        }else{
            point=selected.visibleAimPoint(player,weapon.range());
            if(point==null||!FirearmAim.mayGuide(player,FirearmAim.view(player),origin,point))return;
        }
        Vec3 heading=point.subtract(origin).normalize();
        if(getDeltaMovement().normalize().dot(heading)>.75)guidedTarget=selected.target().getUUID();
    }
    private void guide(ServerLevel level){
        if(guidedTarget==null||tickCount%2!=0)return;
        var weapon=definition();
        if(!(getOwner() instanceof net.minecraft.server.level.ServerPlayer player)
                ||!VehicleDamageBridge.valid(player,level)||weapon.kind()!=WeaponDefinition.Kind.MISSILE){guidedTarget=null;return;}
        var lock=CombatTargeting.lockedSelection(player);
        if(lock==null||lock.target()==null||!guidedTarget.equals(lock.target().getUUID())){guidedTarget=null;return;}
        Vec3 aim=lock.visibleAimPoint(player,weapon.range()),from=position();
        if(aim==null||!com.codex.blacklight.military.aircraft.HelicopterShotPath.loadedEnd(level,from,aim).equals(aim)
                ||level.clip(new ClipContext(from,aim,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this)).getType()!=HitResult.Type.MISS){
            guidedTarget=null;return;
        }
        Vec3 v=getDeltaMovement();
        double speed=v.length();
        double ahead=Math.min(12,from.distanceTo(aim)/Math.max(1,speed));
        Vec3 wanted=aim.add(OrdnanceTuning.leadVelocity(lock.target()).scale(ahead)).subtract(from);
        if(wanted.lengthSqr()<1e-6){guidedTarget=null;return;}
        Vec3 desired=wanted.normalize(),current=v.normalize();
        if(desired.dot(current)<.65){guidedTarget=null;return;}
        setDeltaMovement(current.lerp(desired,.38).normalize().scale(speed));
    }
    private boolean ready(ServerLevel level){
        if(detonated||tickCount>=100||!Double.isFinite(position().lengthSqr()))return false;
        if(shotStart==null)shotStart=position();
        guide(level);
        var step=getDeltaMovement();
        double fraction=OrdnanceTuning.remaining(position().subtract(shotStart),step,definition().range());
        if(fraction<=1e-6)return false;
        if(fraction<1)setDeltaMovement(step.scale(fraction));
        var end=position().add(getDeltaMovement());
        return com.codex.blacklight.military.aircraft.HelicopterShotPath.loadedEnd(level,position(),end).equals(end);
    }
    // Small native projectile bounds otherwise fade long before the tracer reaches its target.
    @Override public boolean shouldRenderAtSqrDistance(double distance){
        double visible=definition().range()+24;
        return distance<visible*visible;
    }
    @Override public void tick(){
        if(level() instanceof ServerLevel level&&!ready(level)){discard();return;}
        super.tick();
        // The final shortened segment must still get the normal impact/cancellation event.
        if(!level().isClientSide&&!isRemoved()&&OrdnanceTuning.reachedLimit(shotStart,position(),definition().range()))discard();
        if(level().isClientSide&&!isRemoved())OrdnanceTrail.tick(this,definition().kind());
    }
    @Override public void addAdditionalSaveData(CompoundTag tag){
        super.addAdditionalSaveData(tag);
        tag.putInt("OrdnanceKind",entityData.get(KIND));tag.putInt("OrdnanceAge",tickCount);tag.putBoolean("OrdnanceDetonated",detonated);
        if(shotStart!=null){
            tag.putDouble("LaunchX",shotStart.x);tag.putDouble("LaunchY",shotStart.y);tag.putDouble("LaunchZ",shotStart.z);
        }
        if(guidedTarget!=null)tag.putUUID("GuidedTarget",guidedTarget);
    }
    @Override public void readAdditionalSaveData(CompoundTag tag){
        impactEpoch++;
        super.readAdditionalSaveData(tag);
        entityData.set(KIND,tag.getInt("OrdnanceKind"));tickCount=Math.max(0,tag.getInt("OrdnanceAge"));detonated=tag.getBoolean("OrdnanceDetonated");
        shotStart=tag.contains("LaunchX",6)&&tag.contains("LaunchY",6)&&tag.contains("LaunchZ",6)
                ?new Vec3(tag.getDouble("LaunchX"),tag.getDouble("LaunchY"),tag.getDouble("LaunchZ")):null;
        guidedTarget=tag.hasUUID("GuidedTarget")?tag.getUUID("GuidedTarget"):null;
    }
}
