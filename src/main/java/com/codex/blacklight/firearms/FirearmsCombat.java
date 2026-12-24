package com.codex.blacklight.firearms;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

public final class FirearmsCombat {
    /** Damage policy is checked on the parent after picking: friendly bodies still stop a bullet. */
    public static boolean bulletCandidate(LivingEntity owner,Entity entity){
        if(entity==owner||entity.isRemoved()||!entity.isPickable())return false;
        if(entity instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft)return craft.health()>0;
        var target=com.codex.blacklight.combat.CombatTargeting.resolveTarget(entity);
        return target!=null&&target!=owner&&target.isAlive()&&!target.isRemoved()
                &&(entity!=target||com.codex.blacklight.combat.AnimatedHurtBody.of(target)==null
                    ||!com.codex.blacklight.combat.CombatTargeting.multipart(target));
    }
    public static EntityHitResult firstBulletBody(ServerLevel level,LivingEntity owner,Vec3 from,Vec3 to){
        return firstBulletBody(level,owner,owner,from,to,e->true);
    }
    public static EntityHitResult firstBulletBody(ServerLevel level,LivingEntity owner,Entity emitter,Vec3 from,Vec3 to,java.util.function.Predicate<Entity> allowed){
        boolean playerShot = owner instanceof net.minecraft.server.level.ServerPlayer;
        var body = firstSurface(level, emitter, from, to, e -> e != owner.getRootVehicle()
                && allowed.test(e) && bulletCandidate(owner, e)
                && (!playerShot || !com.codex.blacklight.combat.ExternalOrdnance.passenger(e)));
        return owner instanceof net.minecraft.server.level.ServerPlayer shooter
                ? com.codex.blacklight.combat.ExternalOrdnance.first(shooter, from, to, allowed, body) : body;
    }
    /**
     * The vanilla Level overload chooses a target using a ray but returns its position
     * (usually its feet). Reconstruct the point on that same ray for convergence, blockers,
     * hit sparks and blast placement. Respect a precise point supplied by a multipart or mod.
     */
    public static EntityHitResult surfacePoint(EntityHitResult hit,Vec3 from,Vec3 to){
        var entity=hit.getEntity();
        if(!hit.getLocation().equals(entity.position())
                ||com.codex.blacklight.combat.AnimatedHurtBody.of(com.codex.blacklight.combat.CombatTargeting.resolveTarget(entity))!=null)return hit;
        var box=entity.getBoundingBox().inflate(.3F);
        Vec3 point=box.contains(from)||OrdnanceTuning.entersAtStart(box,from,to)?from:box.clip(from,to).orElse(null);
        return point==null?hit:new EntityHitResult(entity,point);
    }

    public static EntityHitResult firstSurface(ServerLevel level,Entity emitter,Vec3 from,Vec3 to,java.util.function.Predicate<Entity> allowed){
        var query=new AABB(from,to).inflate(.3);
        var nearest=ProjectileUtil.getEntityHitResult(level,emitter,from,to,query,
                e->!(e instanceof com.codex.blacklight.entity.BlackwatchHelicopter)&&allowed.test(e));
        if(nearest!=null)nearest=surfacePoint(nearest,from,to);
        double distance=nearest==null?Double.POSITIVE_INFINITY:from.distanceToSqr(nearest.getLocation());
        for(var craft:level.getEntitiesOfClass(com.codex.blacklight.entity.BlackwatchHelicopter.class,query,
                c->c!=emitter&&allowed.test(c))){
            var point=com.codex.blacklight.military.aircraft.HelicopterSkinContact.raycast(craft,from,to);
            if(point.isPresent()&&from.distanceToSqr(point.get())<distance){
                nearest=new EntityHitResult(craft,point.get());
                distance=from.distanceToSqr(point.get());
            }
        }
        return nearest;
    }
    public static boolean holdingFirearm(LivingEntity owner){return owner!=null&&(owner.getMainHandItem().getItem() instanceof FirearmItem||owner.getOffhandItem().getItem() instanceof FirearmItem);}
    public static boolean protectedTarget(LivingEntity owner,LivingEntity target){
        return target==owner||owner!=null&&owner.isAlliedTo(target)
                ||owner instanceof Player allyOwner&&com.codex.blacklight.combat.MultiplayerRules.areAllies(allyOwner,target)
                ||target instanceof Player p&&(p.isCreative()||p.isSpectator());
    }
    public static void firePlayer(net.minecraft.server.level.ServerPlayer player,WeaponDefinition definition,float scale){
        var shot=FirearmAim.resolve(player,definition);
        fire(player,definition,shot.direction(),scale,definition==WeaponCatalog.MISSILE?shot:null);
    }
    public static void fire(LivingEntity owner,WeaponDefinition definition,Vec3 direction,float scale){
        fire(owner,definition,direction,scale,null);
    }
    private static void fire(LivingEntity owner,WeaponDefinition definition,Vec3 direction,float scale,FirearmAim.Shot shot){
        if(!(owner.level() instanceof ServerLevel level))return;
        if(com.codex.blacklight.military.vehicle.VehicleDamageBridge.interceptOrdinaryBullet(owner,definition,direction,scale))return;
        Vec3 start=owner.getEyePosition().add(0,-.18,0),visualEnd=start.add(direction.normalize().scale(12)),normal=direction.normalize().scale(-1);int impact=0;
        if(definition.kind()!=WeaponDefinition.Kind.BULLET){
            var projectile=new OrdnanceProjectile(level,owner,definition.kind());
            projectile.setPos(start);projectile.shoot(direction.x,direction.y,direction.z,
                    OrdnanceTuning.speed(definition.kind()),0);
            if(shot==null)projectile.configureFlight(start);
            else projectile.configurePlayerFlight(start,shot);
            if(!level.addFreshEntity(projectile))return;
        }else{
            Vec3 end=com.codex.blacklight.military.aircraft.HelicopterShotPath.loadedEnd(level,start,start.add(direction.normalize().scale(definition.range())));
            var wall=level.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,owner));
            if(wall.getType()!=HitResult.Type.MISS)end=wall.getLocation();
            var hit=firstBulletBody(level,owner,start,end);
            if(hit!=null){
                Vec3 rayEnd=end;
                end=hit.getLocation();
                if (owner instanceof net.minecraft.server.level.ServerPlayer player
                        && com.codex.blacklight.combat.ExternalHull.matches(hit.getEntity())) {
                    com.codex.blacklight.combat.ExternalOrdnance.hit(player, hit.getEntity(), player, start, end,
                            definition.damage() * scale, false);
                }
                if(hit.getEntity() instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft
                        &&com.codex.blacklight.military.vehicle.VehicleDamageBridge.aircraftPermitted(owner,craft))
                    craft.hurtAt(owner.damageSources().mobProjectile(owner,owner),definition.damage()*scale,end);
                var target=com.codex.blacklight.combat.CombatTargeting.resolveTarget(hit.getEntity());
                if(target!=null&&!protectedTarget(owner,target)
                        &&(!(owner instanceof Player attacker)||!(target instanceof Player playerTarget)
                            ||level.getServer().isPvpAllowed()&&attacker.canHarmPlayer(playerTarget))){
                    float damage=definition.damage()*scale;
                    if(owner instanceof com.codex.blacklight.entity.MilitarySoldier)
                        damage=com.codex.blacklight.infection.OutbreakBalance.scale(owner,target,damage,
                                com.codex.blacklight.infection.WorldOutbreakSystem.stage(level));
                    if(!(target instanceof net.minecraft.server.level.ServerPlayer defender)||!com.codex.blacklight.power.ProjectileDefenseSystem.hitscan(defender,owner,start,end,damage,4)){
                        var source=owner.damageSources().mobProjectile(owner,owner);
                        boolean damaged;
                        var body=com.codex.blacklight.combat.AnimatedHurtBody.of(target);
                        if(body!=null){
                            var contact=com.codex.blacklight.combat.HydraHurtContact.ray(body.hurtRegions(0),start,rayEnd,com.codex.blacklight.infection.InfectedAttackStyle.PIERCE);
                            damaged=contact!=null&&body.hurtAt(source,damage,contact);
                        }else damaged=AutomaticFire.hit(hit.getEntity(),source,definition,damage);
                        if(damaged)com.codex.blacklight.combat.ContactAudio.bulletBody(owner,definition,target,end);
                    }
                }
            }
            if(hit==null&&wall.getType()==HitResult.Type.BLOCK&&level.hasChunkAt(wall.getBlockPos())){
                com.codex.blacklight.combat.ContactAudio.bulletBlock(owner,definition,wall,direction);
                FirearmBlockDamage.bullet(owner,definition,wall);
            }
            visualEnd=end;
            if (hit != null) impact = hit.getEntity() instanceof com.codex.blacklight.entity.BlackwatchHelicopter
                    || com.codex.blacklight.combat.ExternalHull.matches(hit.getEntity()) ? 3 : 2;
            else if(wall.getType()==HitResult.Type.BLOCK)impact=1;
            if(impact==1)normal=Vec3.atLowerCornerOf(wall.getDirection().getNormal());
        }
        GunplayEffects.shot(owner,definition,GunplayEffects.muzzle(owner,direction),visualEnd,impact,normal);
    }
    private FirearmsCombat(){}
}
