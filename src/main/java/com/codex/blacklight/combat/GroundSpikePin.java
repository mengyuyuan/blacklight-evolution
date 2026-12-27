package com.codex.blacklight.combat;

import com.codex.blacklight.registry.ModAttachments;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The shaft is fixed to a collision face. A surviving mob can be held only at that shaft. */
final class GroundSpikePin {
    private record Hold(Vec3 root,Vec3 feet,long start,long release,java.util.UUID owner,long session,Vec3 impulse) {}
    private static final Map<Mob,Hold> HELD=new IdentityHashMap<>();
    private GroundSpikePin() {}

    static Vec3 groundAt(ServerPlayer player,Vec3 feet) {
        var hit=ClawSpikeField.floor(player,feet);
        if(!ClawSpikeField.supported(hit))return null;
        double above=feet.y-hit.getLocation().y;
        return above>=-.1&&above<=1.8?hit.getLocation():null;
    }

    static boolean touches(LivingEntity target,Vec3 root) {
        if(root==null)return false;
        var shaft=new AABB(root.x-.24,root.y-.05,root.z-.24,root.x+.24,root.y+1.8,root.z+.24);
        return CombatTargeting.hitboxes(target).stream().anyMatch(shaft::intersects);
    }

    static boolean catchMob(LivingEntity target,Vec3 root,int ticks,float yaw,ServerPlayer owner,long session,
                            Vec3 center,float charge) {
        if(!(target instanceof Mob mob)||ticks<=0||!mob.isAlive()||mob.isRemoved()||mob.isPassenger()
                ||CombatTargeting.anchoredBody(mob)||!touches(mob,root))return false;
        if(held(mob))return true;
        if(!ImpactControl.begin(mob,new ImpactProfile(HitReaction.HEAVY,ImpactProfile.UP,ticks,0,0,false),yaw))return false;
        long now=mob.level().getGameTime();
        // Keep the shaft planted during the strike, then give movement back to travel.
        // End before the existing control expires. Never extend the victim's stun.
        var outward=ImpactTransfer.flat(mob.position().subtract(center),Vec3.directionFromRotation(0,yaw));
        var impulse=ImpactTransfer.spike(outward,ImpactTransfer.mobility(mob),charge,false);
        int control=ModAttachments.peekData(mob,ModAttachments.HIT_REACTION,HitReaction.EMPTY).duration();
        int pinTicks=Math.min(12,Math.max(1,Math.min(ticks,control)-1));
        HELD.put(mob,new Hold(root,mob.position(),now,now+pinTicks,owner==null?null:owner.getUUID(),session,impulse));
        mob.setJumping(false);mob.setDeltaMovement(Vec3.ZERO);mob.hurtMarked=true;
        return true;
    }

    static void releaseSession(ServerPlayer owner,long session) {
        for(var mob:java.util.List.copyOf(HELD.keySet())){
            var h=HELD.get(mob);
            if(h!=null&&owner.getUUID().equals(h.owner())&&session==h.session())ImpactControl.cancel(mob);
        }
    }
    static boolean held(LivingEntity entity){return entity instanceof Mob mob&&HELD.containsKey(mob);}
    static void forget(Mob mob){
        var hold=HELD.remove(mob);
        if(hold!=null) LANDINGS.remove(mob);
        if(hold!=null && mob.isNoAi() && mob.getY()>hold.feet().y+.001
                && mob.position().distanceToSqr(hold.feet())<=.68*.68)
            PassiveImpactFall.start(mob,Vec3.ZERO);
    }
    private record Drop(Vec3 feet, long release) {}
    private static final Map<Mob,Drop> LANDINGS=new java.util.WeakHashMap<>();

    // Only the lead victim can add a landing accent. Releasing over a pit or a
    // removed support must not play a thud in thin air.
    static void watchLanding(LivingEntity target) {
        if (!(target instanceof Mob mob)) return;
        var hold=HELD.get(mob);
        if (hold!=null) LANDINGS.put(mob,new Drop(hold.feet(),hold.release()));
    }
    static void landing(Mob mob) {
        if (LANDINGS.isEmpty()) return;
        var drop=LANDINGS.get(mob);
        if (drop==null) return;
        long age=mob.level().getGameTime()-drop.release();
        if (age>24 || !mob.isAlive() || mob.isRemoved() || mob.isPassenger() || mob.isInWater()
                || mob.position().distanceToSqr(drop.feet())>36 || age<0 && !held(mob)) {
            LANDINGS.remove(mob);return;
        }
        if (age<0 || held(mob) || !mob.onGround()) return;
        LANDINGS.remove(mob);
        var level=(net.minecraft.server.level.ServerLevel)mob.level();
        var feet=mob.position();
        var hit=level.clip(new net.minecraft.world.level.ClipContext(feet.add(0,.08,0),feet.add(0,-.16,0),
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE,mob));
        if (!ClawSpikeField.supported(hit)) return;
        var floor=level.getBlockState(hit.getBlockPos());
        level.playSound(null,feet.x,feet.y,feet.z,floor.getSoundType(level,hit.getBlockPos(),mob).getFallSound(),
                net.minecraft.sounds.SoundSource.HOSTILE,.69F,.85F);
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                net.minecraft.core.particles.ParticleTypes.BLOCK,floor),feet.x,feet.y+.04,feet.z,5,.18,.04,.18,.06);
    }
    static void unload(net.minecraft.server.level.ServerLevel level){
        HELD.keySet().removeIf(m->m.level()==level);LANDINGS.keySet().removeIf(m->m.level()==level);
    }
    static void clearAll(){HELD.clear();LANDINGS.clear();}

    private static boolean clearFor(Mob mob,Vec3 feet) {
        var body=mob.getBoundingBox().move(feet.subtract(mob.position()));
        return !mob.level().getBlockCollisions(mob,body).iterator().hasNext();
    }
    static boolean tick(Mob mob) {
        var hold=HELD.get(mob);
        if(hold==null)return false;
        long now=mob.level().getGameTime();
        // End for external teleports, dismount/capture transitions and loss of support.
        var root=hold.root();
        var support=new AABB(root.x-.01,root.y-.035,root.z-.01,root.x+.01,root.y-.005,root.z+.01);
        if(now>hold.release()||!mob.isAlive()||mob.isRemoved()||mob.isPassenger()||mob.position().distanceToSqr(hold.feet())>4
                ||!mob.level().getBlockCollisions(mob,support).iterator().hasNext()){
            forget(mob);return false;
        }
        if(now==hold.release()){
            if(HitStop.held(mob)||ConsumeSystem.grappleProtected(mob)||mob.isNoGravity()
                    ||mob.isInWater()||mob.isInLava()){
                forget(mob);return false;
            }
            HELD.remove(mob);
            var impulse=hold.impulse();
            var above=mob.getBoundingBox().expandTowards(0,impulse.y,0);
            if(mob.level().getBlockCollisions(mob,above).iterator().hasNext())
                impulse=impulse.multiply(1,0,1);
            mob.fallDistance=0;
            if(mob.isNoAi()) PassiveImpactFall.start(mob,impulse);
            else {
                mob.setDeltaMovement(impulse);
                if(impulse.y>0)mob.setOnGround(false);
                mob.hurtMarked=true;
            }
            return false;
        }
        // Do not lower the body just before it is launched.
        double lift=SkillImpact.pinLift(now-hold.start(),3,mob.getBbHeight());
        Vec3 feet=hold.feet(),at=feet.add(0,lift,0);
        // Test the path as well as the endpoint for tiny mobs underneath thin geometry.
        var swept=mob.getBoundingBox().move(feet.subtract(mob.position())).expandTowards(0,lift,0);
        if(mob.level().getBlockCollisions(mob,swept).iterator().hasNext()){
            at=feet;LANDINGS.remove(mob);
        }
        if(clearFor(mob,at)){
            mob.setPos(at.x,at.y,at.z);
        }else{
            forget(mob);return false;
        }
        mob.getNavigation().stop();mob.setXxa(0);mob.setZza(0);mob.setJumping(false);
        mob.setDeltaMovement(Vec3.ZERO);mob.fallDistance=0;
        return true;
    }
}
