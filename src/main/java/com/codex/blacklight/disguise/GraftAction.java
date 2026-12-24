package com.codex.blacklight.disguise;

import com.codex.blacklight.combat.BossSkillDamage;
import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.disguise.MorphOrgans.Ability;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Comparator;

/** Discrete, authoritative organ actions. Targeting and spending never trust a client entity id. */
final class GraftAction {
    private GraftAction() {}
    static boolean extended(Ability action) { return windup(action)>0; }
    static int windup(Ability action) {
        return switch (action) {
            case LEAP, SCENT, RAM, GLIDE, SWIM, SPRING -> 0;
            case CLUB, FLARE, ARC -> 7;
            case BRACE, VEIL, PING, CLOUD, KNIT -> 2;
            case REEL, STING, WEB -> 3;
            case VOLLEY, VENOM, ACID, SCYTHE -> 5;
        };
    }
    static boolean available(Ability action, ServerPlayer player) {
        return switch (action) {
            case CLUB -> player.onGround() && !player.isInWater();
            case KNIT -> player.getHealth()+.01F<player.getMaxHealth() && !player.hasEffect(MobEffects.REGENERATION);
            case VEIL -> !player.hasEffect(MobEffects.INVISIBILITY);
            case BRACE -> !player.hasEffect(MobEffects.DAMAGE_RESISTANCE);
            case FLARE -> !player.isUnderWater();
            default -> true;
        };
    }
    static void charge(ServerPlayer player, Ability action, Vec3 direction) {
        var point = player.getEyePosition().add(direction.scale(.42));
        player.serverLevel().sendParticles(particle(action),point.x,point.y,point.z,5,.12,.12,.12,.012);
        player.serverLevel().playSound(null,player.blockPosition(),SoundEvents.SPIDER_STEP,SoundSource.PLAYERS,.65F,.68F);
    }
    private record Hit(LivingEntity entity, Vec3 point, double distance2, double angle) {}
    record Reach(double range, double cosine, int cap, float damage, boolean aimed) {
        boolean includes(double d2,double alignment) {
            return d2<=range*range && alignment >= cosine;
        }
    }
    static Reach reach(Ability action, boolean wet) {
        return switch(action) {
            case SCYTHE -> new Reach(3.9,.32,3,1.42F,false);
            case CLUB -> new Reach(4,-1,5,1.45F,false);
            case REEL -> new Reach(11,.90,1,.71F,true);
            case STING -> new Reach(4.5,.66,1,1.12F,false);
            case ARC -> new Reach(wet?7.5:4.5,-1,5,1.10F,false);
            case VOLLEY -> new Reach(16,.86,5,.82F,false);
            case VENOM -> new Reach(13,.90,1,.75F,true);
            case ACID -> new Reach(6.7,.78,4,1.05F,false);
            case FLARE -> new Reach(7.5,.80,4,1.15F,false);
            case WEB -> new Reach(12,.90,1,.58F,true);
            case CLOUD -> new Reach(5,-1,5,.42F,false);
            case PING -> new Reach(22,-1,24,0,false);
            default -> null;
        };
    }
    static void release(ServerPlayer p, Ability action, Vec3 aim, float charge) {
        if(!available(action,p) && (action==Ability.CLUB || action==Ability.FLARE))return;
        var level=p.serverLevel();
        var origin=p.getEyePosition();
        var where=p.position().add(0,Math.min(.85,p.getBbHeight()*.5),0);
        var type=particle(action);
        var area=reach(action,p.isInWater());
        var sound=switch(action){
            case ARC -> SoundEvents.TRIDENT_HIT;
            case CLUB -> SoundEvents.GOAT_RAM_IMPACT;
            case SCYTHE -> SoundEvents.PLAYER_ATTACK_SWEEP;
            case VOLLEY -> SoundEvents.ARROW_SHOOT;
            case PING -> SoundEvents.BAT_AMBIENT;
            case BRACE -> SoundEvents.SHIELD_BLOCK;
            case FLARE -> SoundEvents.FIRECHARGE_USE;
            case KNIT -> com.codex.blacklight.registry.ModWeaponSounds.event("consume.weave");
            default -> com.codex.blacklight.registry.ModWeaponSounds.event("skill.tendril");
        };
        level.playSound(null,p.blockPosition(),sound,SoundSource.PLAYERS,.8F,1.02F);
        level.sendParticles(type,where.x,where.y,where.z,action==Ability.CLOUD?32:9,.48,.37,.48,.08);
        if (area==null) {
            switch(action) {
                case KNIT -> p.addEffect(new MobEffectInstance(MobEffects.REGENERATION,80,1,false,true));
                case VEIL -> p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY,78,0,false,false));
                case BRACE -> {
                    p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,42,1,false,true));
                    p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,42,1,false,true));
                }
                default -> {}
            }
            return;
        }

        var hits=new ArrayList<Hit>();
        var end=origin.add(aim.scale(area.range));
        for (var e:level.getEntitiesOfClass(LivingEntity.class,p.getBoundingBox().inflate(area.range),
                victim -> MorphSkillExecutor.isValidSkillTarget(p,victim))) {
            var box=e.getBoundingBox();
            Vec3 point=MorphContact.closest(box,origin);
            double d2=origin.distanceToSqr(point);
            if(d2>area.range*area.range)continue;
            Vec3 to=box.getCenter().subtract(origin);
            double angle=to.lengthSqr()<.01 ? 1 : to.normalize().dot(aim);
            if(area.aimed) {
                var target=box.inflate(.23);
                if (!target.contains(origin)) {
                    var intersection=target.clip(origin,end);
                    if(intersection.isEmpty())continue;
                    point=MorphContact.closest(box,intersection.get());
                    d2=point.distanceToSqr(origin);
                }
            } else if(!area.includes(d2,angle) && !box.contains(origin))continue;
            if(action==Ability.PING) {
                if(e.isInvisibleTo(p) || e instanceof Player && !p.hasLineOfSight(e))continue;
            } else if(!MorphContact.clear(level,p,origin,point))continue;
            hits.add(new Hit(e,point,d2,angle));
        }
        hits.sort(action==Ability.VOLLEY?Comparator.comparingDouble(Hit::angle).reversed()
                .thenComparingDouble(Hit::distance2):Comparator.comparingDouble(Hit::distance2));
        if(action==Ability.PING){
            var note=hits.isEmpty()?Component.translatable("message.blacklight.graft_no_echo")
                    :Component.translatable("message.blacklight.graft_echo",hits.size(),
                        MorphOrgans.direction(p.getYRot(),hits.get(0).point.subtract(origin)),
                        Math.round(Math.sqrt(hits.get(0).distance2)));
            p.displayClientMessage(note,true);
            return;
        }
        if(hits.isEmpty() && area.aimed) {
            var trace=level.clip(new net.minecraft.world.level.ClipContext(origin,end,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,p));
            trail(p,type,origin,trace.getLocation());
        }
        float damage=Math.max(4,(float)p.getAttributeValue(Attributes.ATTACK_DAMAGE))*area.damage*(1+.35F*charge);
        for(int i=0;i<Math.min(area.cap,hits.size());i++){
            var hit=hits.get(i);
            var victim=hit.entity;
            if(!MorphSkillExecutor.isValidSkillTarget(p,victim))continue;
            trail(p,type,origin,hit.point);
            if(!victim.hurt(p.damageSources().playerAttack(p),damage) || !victim.isAlive()
                    || BossSkillDamage.applies(victim) || CombatTargeting.anchoredBody(victim))continue;
            boolean duel=victim instanceof Player;
            switch(action){
                case REEL, CLUB, SCYTHE -> {
                    var dir=victim.position().subtract(p.position()).multiply(1,0,1).normalize();
                    double strength=(action==Ability.REEL?-1.1:action==Ability.CLUB?.95:.42)
                            * (duel?.44:1) * Math.max(0,1-victim.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
                    if(strength!=0) {
                        victim.push(dir.x*strength,(action==Ability.CLUB?.42:.14)*(duel?.5:1),dir.z*strength);
                        victim.hurtMarked=true;
                    }
                }
                case ARC, WEB, STING -> victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,
                        duel?14:action==Ability.WEB?52:24,duel?0:action==Ability.WEB?3:1),p);
                case VENOM -> victim.addEffect(new MobEffectInstance(MobEffects.POISON,duel?42:90,0),p);
                case ACID -> victim.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,duel?28:80,0),p);
                case FLARE -> { victim.setSecondsOnFire(3); }
                case CLOUD -> {
                    if(victim instanceof Mob mob && mob.getTarget()==p){
                        mob.setTarget(null);mob.getNavigation().stop();
                    }
                    victim.addEffect(new MobEffectInstance(MobEffects.BLINDNESS,duel?14:44,0),p);
                }
                default -> {}
            }
        }
    }
    private static SimpleParticleType particle(Ability action){
        return switch (action) {
            case VOLLEY, REEL -> ParticleTypes.CRIT;
            case ARC, STING -> ParticleTypes.ELECTRIC_SPARK;
            case ACID, VENOM -> ParticleTypes.ITEM_SLIME;
            case FLARE -> ParticleTypes.FLAME;
            case CLUB -> ParticleTypes.CLOUD;
            case CLOUD -> ParticleTypes.SQUID_INK;
            case WEB, VEIL -> ParticleTypes.POOF;
            case KNIT -> ParticleTypes.HAPPY_VILLAGER;
            default -> ParticleTypes.CRIMSON_SPORE;
        };
    }
    private static void trail(ServerPlayer p,SimpleParticleType type,Vec3 start,Vec3 end) {
        int steps=Math.max(1,Math.min(9,(int)(start.distanceTo(end)*1.7)));
        for(int step=1;step<=steps;step++){
            var v=start.lerp(end,step/(double)steps);
            p.serverLevel().sendParticles(type,v.x,v.y,v.z,1,.025,.025,.025,.005);
        }
    }
}
