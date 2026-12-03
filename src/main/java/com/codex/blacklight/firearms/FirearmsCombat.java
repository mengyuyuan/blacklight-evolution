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
        if(entity instanceof com.codex.blacklight.entity.NavalSupplyBarge barge)return !barge.isSinking()&&barge.health()>0;
        var target=com.codex.blacklight.combat.CombatTargeting.resolveTarget(entity);
        return target!=null&&target!=owner&&target.isAlive()&&!target.isRemoved()
                &&(entity!=target||com.codex.blacklight.combat.AnimatedHurtBody.of(target)==null
                    ||!com.codex.blacklight.combat.CombatTargeting.multipart(target));
    }
    public static EntityHitResult firstBulletBody(ServerLevel level,LivingEntity owner,Vec3 from,Vec3 to){
        return firstBulletBody(level,owner,owner,from,to,e->true);
    }
    public static EntityHitResult firstBulletBody(ServerLevel level,LivingEntity owner,Entity emitter,Vec3 from,Vec3 to,java.util.function.Predicate<Entity> allowed){
        return firstSurface(level,emitter,from,to,e->e!=owner.getRootVehicle()&&allowed.test(e)&&bulletCandidate(owner,e));
    }
    public static EntityHitResult firstSurface(ServerLevel level,Entity emitter,Vec3 from,Vec3 to,java.util.function.Predicate<Entity> allowed){
        var query=new AABB(from,to).inflate(.3);
        var nearest=ProjectileUtil.getEntityHitResult(level,emitter,from,to,query,
                e->!(e instanceof com.codex.blacklight.entity.BlackwatchHelicopter)&&allowed.test(e));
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
        return target==owner||owner!=null&&owner.isAlliedTo(target)||target instanceof Player p&&(p.isCreative()||p.isSpectator());
    }
    public static void fire(LivingEntity owner,WeaponDefinition definition,Vec3 direction,float scale){
        if(!(owner.level() instanceof ServerLevel level))return;
        if(com.codex.blacklight.military.vehicle.VehicleDamageBridge.interceptOrdinaryBullet(owner,definition,direction,scale))return;
        Vec3 start=owner.getEyePosition().add(0,-.18,0),visualEnd=start.add(direction.normalize().scale(12)),normal=direction.normalize().scale(-1);int impact=0;
        if(definition.kind()!=WeaponDefinition.Kind.BULLET){
            var projectile=new OrdnanceProjectile(level,owner,definition.kind());
            projectile.setPos(start);projectile.shoot(direction.x,direction.y,direction.z,
                    definition.kind()==WeaponDefinition.Kind.ROCKET||definition.kind()==WeaponDefinition.Kind.MISSILE?2.2F:1.15F,0);
            level.addFreshEntity(projectile);
        }else{
            Vec3 end=start.add(direction.normalize().scale(definition.range()));
            var wall=level.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,owner));
            if(wall.getType()!=HitResult.Type.MISS)end=wall.getLocation();
            var hit=firstBulletBody(level,owner,start,end);
            if(hit!=null){
                Vec3 rayEnd=end;
                end=hit.getLocation();
                if(hit.getEntity() instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft
                        &&!com.codex.blacklight.military.vehicle.VehicleDamageBridge.protectedAircraft(owner,craft))
                    craft.hurtAt(owner.damageSources().mobProjectile(owner,owner),definition.damage()*scale,end);
                else if(hit.getEntity() instanceof com.codex.blacklight.entity.NavalSupplyBarge barge)
                    barge.hurt(owner.damageSources().mobProjectile(owner,owner),definition.damage()*scale*0.65F);
                var target=com.codex.blacklight.combat.CombatTargeting.resolveTarget(hit.getEntity());
                if(target!=null&&!protectedTarget(owner,target)
                        &&(!(owner instanceof Player attacker)||!(target instanceof Player playerTarget)
                            ||level.getServer().isPvpAllowed()&&attacker.canHarmPlayer(playerTarget))){
                    float damage=definition.damage()*scale;
                    if(owner instanceof com.codex.blacklight.entity.MilitarySoldier soldier
                            &&soldier.faction()==com.codex.blacklight.military.MilitaryFaction.BLACKWATCH){
                        boolean specialTarget=target instanceof com.codex.blacklight.entity.BlacklightHunter
                                ||target instanceof com.codex.blacklight.entity.BlacklightMutant
                                ||target instanceof com.codex.blacklight.entity.EncounterMob
                                ||target instanceof com.codex.blacklight.entity.SpineBeast
                                ||target instanceof com.codex.blacklight.entity.Reclaimer
                                ||target instanceof com.codex.blacklight.entity.ChoirMind
                                ||target instanceof com.codex.blacklight.entity.BlacklightHive
                                ||target instanceof com.codex.blacklight.entity.BlacklightHydra
                                ||target instanceof com.codex.blacklight.entity.BlacklightSupremeHunter;
                        damage*=specialTarget?1.35F:1.15F;
                    }
                    if(!(target instanceof net.minecraft.server.level.ServerPlayer defender)||!com.codex.blacklight.power.ProjectileDefenseSystem.hitscan(defender,start,end,damage,4)){
                        if(!(target instanceof Player)&&owner instanceof com.codex.blacklight.entity.MilitarySoldier){
                            // Prevent vanilla 10-tick damage immunity from swallowing 70% of modern rifle/SAW squad volleys.
                            target.invulnerableTime=Math.min(target.invulnerableTime,1);
                            hit.getEntity().invulnerableTime=Math.min(hit.getEntity().invulnerableTime,1);
                        }
                        var source=owner.damageSources().mobProjectile(owner,owner);
                        var body=com.codex.blacklight.combat.AnimatedHurtBody.of(target);
                        if(body!=null){
                            var contact=com.codex.blacklight.combat.HydraHurtContact.ray(body.hurtRegions(0),start,rayEnd,com.codex.blacklight.infection.InfectedAttackStyle.PIERCE);
                            if(contact!=null)body.hurtAt(source,damage,contact);
                        }else hit.getEntity().hurt(source,damage);
                    }
                }
            }
            if(hit==null&&wall.getType()==HitResult.Type.BLOCK&&level.hasChunkAt(wall.getBlockPos()))FirearmBlockDamage.bullet(owner,definition,wall);
            visualEnd=end;
            if(hit!=null)impact=(hit.getEntity() instanceof com.codex.blacklight.entity.BlackwatchHelicopter
                    ||hit.getEntity() instanceof com.codex.blacklight.entity.NavalSupplyBarge)?3:2;
            else if(wall.getType()==HitResult.Type.BLOCK)impact=1;
            if(impact==1)normal=Vec3.atLowerCornerOf(wall.getDirection().getNormal());
        }
        GunplayEffects.shot(owner,definition,GunplayEffects.muzzle(owner,direction),visualEnd,impact,normal);
    }
    private FirearmsCombat(){}
}
