package com.codex.blacklight.firearms;

import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.military.vehicle.VehicleDamageBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/**
 * A server-side, short-lived wave following a single committed projectile hit.
 * The primary blast owns its core. The moving front only owns the new outer shell.
 * Never replay a saved projectile, load terrain, place fire or run block destruction here.
 */
public final class ThermobaricWave {
    public static final int DURATION=10;
    public static final double LIMIT=15;
    private static final int MAX_ACTIVE=32, MAX_CONTACTS=256;
    private static final Map<ServerLevel,ArrayDeque<ThermobaricWave>> ACTIVE=new IdentityHashMap<>();
    private final OrdnanceProjectile source;
    private final LivingEntity shooter;
    private final Vec3 center;
    private final long start;
    private long last;
    private final Set<UUID> touched;
    private final boolean submerged;

    private ThermobaricWave(ServerLevel level,LivingEntity shooter,OrdnanceProjectile source,Vec3 at,Set<UUID> touched,boolean submerged){
        this.shooter=shooter;
        this.source=source;
        this.center=at;
        this.touched=touched;
        this.submerged=submerged;
        this.start=this.last=level.getGameTime();
    }
    public static double front(double age){
        double t=Math.max(0,Math.min(1,age/DURATION));
        double core=WeaponCatalog.THERMOBARIC.radius();
        return core+(LIMIT-core)*t*(1.5-.5*t);
    }
    public static boolean crosses(double distance,double previous,double now){
        return previous>=0 && now>previous && distance>front(previous) && distance<=front(now);
    }
    public static float heat(double distance){
        double core=WeaponCatalog.THERMOBARIC.radius();
        return (float)Math.max(0,Math.min(1,(LIMIT-distance)/(LIMIT-core)));
    }
    static boolean submerged(ServerLevel level,Vec3 point){
        BlockPos pos=BlockPos.containing(point);
        return level.hasChunkAt(pos)&&level.getFluidState(pos).is(FluidTags.WATER);
    }
    static void burn(LivingEntity target,int seconds){
        if(seconds>0&&target.isAlive()&&!target.isRemoved()&&!target.fireImmune()&&!target.isInWaterRainOrBubble()
                &&!target.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE))
            target.setSecondsOnFire(seconds);
    }
    static void launch(ServerLevel level,LivingEntity owner,OrdnanceProjectile projectile,Vec3 center,Set<UUID> contacts,boolean submerged){
        if(!VehicleDamageBridge.valid(owner,level)||projectile.isRemoved()||!Double.isFinite(center.lengthSqr())
                ||!level.hasChunkAt(BlockPos.containing(center)))return;
        var queue=ACTIVE.computeIfAbsent(level,l->new ArrayDeque<>());
        // A simultaneous mass barrage cannot keep a world or its projectile owners alive indefinitely.
        if(queue.size()<MAX_ACTIVE)queue.addLast(new ThermobaricWave(level,owner,projectile,center,contacts,submerged));
    }
    static void tick(ServerLevel level){
        var queue=ACTIVE.get(level);
        if(queue==null)return;
        // A hit hook may schedule another blast. Its first step belongs to the next tick.
        for(int n=queue.size();n>0&&!queue.isEmpty();n--){
            var wave=queue.removeFirst();
            if(wave.step(level))queue.addLast(wave);
        }
        if(queue.isEmpty())ACTIVE.remove(level);
    }
    static void unload(ServerLevel level){ACTIVE.remove(level);}
    static void clear(){ACTIVE.clear();}
    private boolean exposed(ServerLevel level,Vec3 point,double radius){
        return center.distanceToSqr(point)<=radius*radius && VehicleDamageBridge.loaded(level,center,point)
                &&level.clip(new ClipContext(center,point,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,source)).getType()==HitResult.Type.MISS;
    }
    private boolean step(ServerLevel level){
        long now=level.getGameTime(),age=now-start;
        if(now<last||age>DURATION||!VehicleDamageBridge.valid(shooter,level)
                ||!level.hasChunkAt(BlockPos.containing(center)))return false;
        if(now==last)return true;
        long previous=last-start;
        last=now;
        double radius=front(age);
        var area=new AABB(center,center).inflate(radius);
        for(var target:CombatTargeting.candidates(source,area,e->e.isAlive()&&!touched.contains(e.getUUID()))){
            if(touched.size()>=MAX_CONTACTS||!VehicleDamageBridge.valid(shooter,level))return false;
            if(!OrdnanceProjectile.allowedLiving(level,shooter,target))continue;
            var surface=OrdnanceBodyContact.nearest(target,center,p->exposed(level,p,radius));
            if(surface==null)continue;
            double distance=surface.point().distanceTo(center);
            if(!crosses(distance,previous,age)||!touched.add(target.getUUID()))continue;
            float energy=heat(distance);
            float damage=WeaponCatalog.THERMOBARIC.damage()*(.10F+.35F*energy)*(submerged?.5F:1F);
            if(!surface.hurt(level.damageSources().explosion(source,shooter),damage)||!target.isAlive()||target.level()!=level)continue;
            VehicleOrdnanceProjectile.impactImpulse(target,target.getBoundingBox().getCenter().subtract(center),.38+1.06*energy);
            if(!submerged)burn(target,1+(int)(energy*3));
        }
        return age<DURATION;
    }
}
