package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.combat.HitReaction;
import com.codex.blacklight.combat.ImpactControl;
import com.codex.blacklight.combat.ImpactProfile;
import com.codex.blacklight.entity.MilitarySoldier;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/** Server-only contact gates. No chunk generation and no client-provided hit points. */
public final class BoardingContact {
    private BoardingContact() {}
    public static Vec3 local(Entity vehicle,Vec3 world) {
        return world.subtract(vehicle.position()).yRot((float)Math.toRadians(-vehicle.getYRot()));
    }
    public static Vec3 world(Entity vehicle,Vec3 local) {
        return local.yRot((float)Math.toRadians(vehicle.getYRot())).add(vehicle.position());
    }
    public static boolean reach(ServerPlayer p,Entity vehicle,VehicleBoarding b) {
        if(p.level()!=vehicle.level()||vehicle.isRemoved()||!vehicle.level().mayInteract(p,vehicle.blockPosition()))return false;
        var grip=b.grip();
        var point=world(vehicle,grip);
        var eye=p.getEyePosition();
        if(eye.distanceToSqr(point)>3.5*3.5 || !visible(p,eye,point))return false;
        // A wall touching the handle may lie just behind the first point of contact.
        var inside=world(vehicle,new Vec3(grip.x*.69,grip.y,grip.z*.78));
        return visible(p,point,inside);
    }
    public static boolean visible(Entity rider,Vec3 start,Vec3 end) {
        var level=rider.level();
        return VehicleKinematics.loaded(level,new AABB(start,end).inflate(.1))
                &&level.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,rider)).getType()==HitResult.Type.MISS;
    }
    public static boolean passage(ServerPlayer player,Entity vehicle,VehicleBoarding b,int previous,int current) {
        if(player.getVehicle()!=vehicle||!vehicle.hasPassenger(player)||player.level()!=vehicle.level()||vehicle.isRemoved())return false;
        Vec3 old=world(vehicle,BoardingPath.actor(b,Math.max(0,previous)));
        Vec3 next=world(vehicle,BoardingPath.actor(b,current));
        if(player.position().distanceToSqr(next)>12.25)return false;
        var box=new AABB(old,next).inflate(.25,0,.25).expandTowards(0,1.65,0).move(0,.055,0);
        var level=vehicle.level();
        return level.getWorldBorder().isWithinBounds(box)&&VehicleKinematics.loaded(level,box)
                &&!level.getBlockCollisions(player,box).iterator().hasNext();
    }
    /** The exterior rider can be outside the ordinary hull sweep. Stop coasting before pushing them into terrain. */
    public static boolean clearCarry(ServerPlayer player,Entity vehicle,VehicleBoarding b,int tick,Vec3 step) {
        var at=world(vehicle,BoardingPath.actor(b,tick));
        var box=player.getDimensions(player.getPose()).makeBoundingBox(at).deflate(.001).expandTowards(step);
        var level=vehicle.level();
        return level.getWorldBorder().isWithinBounds(box)&&VehicleKinematics.loaded(level,box)
                &&level.mayInteract(player,net.minecraft.core.BlockPos.containing(vehicle.position().add(step)))
                &&!level.getBlockCollisions(player,box).iterator().hasNext();
    }

    /** Validate the complete jump, including the exterior passenger, before committing to release. */
    public static boolean clearLeap(ServerPlayer p,Entity craft,VehicleBoarding b) {
        if(!b.departing()||p.getVehicle()!=craft)return false;
        var level=p.level();
        var dimensions=p.getDimensions(net.minecraft.world.entity.Pose.STANDING);
        var last=dimensions.makeBoundingBox(world(craft,BoardingPath.actor(b,b.leapAt())));
        for(int n=1;n<=b.leapLength();n++){
            var next=dimensions.makeBoundingBox(world(craft,BoardingPath.actor(b,b.leapAt()+n)));
            var sweep=last.minmax(next).deflate(.001);
            if(!level.getWorldBorder().isWithinBounds(sweep)||!VehicleKinematics.loaded(level,sweep)
                    ||level.getBlockCollisions(p,sweep).iterator().hasNext()
                    ||!level.getEntities(p,sweep,e->e!=craft&&!craft.hasPassenger(e)&&e.isAlive()
                    &&(e.canBeCollidedWith()||e instanceof net.minecraft.world.entity.LivingEntity)).isEmpty())return false;
            last=next;
        }
        return true;
    }

    /** Hand off to ordinary gravity, landing and recovery. Never inflict an extra hit or toggle NoAI. */
    public static void released(Entity member, Vec3 out, boolean thrown, boolean airborne) {
        if (!(member instanceof MilitarySoldier soldier) || member.isPassenger() || !member.isAlive()) return;
        float yaw = (float) Math.toDegrees(Math.atan2(-out.x, out.z));
        boolean tumble = thrown || airborne;
        var reaction = tumble
                ? new ImpactProfile(HitReaction.HEAVY, ImpactProfile.FALL, airborne ? 48 : 20, 0, 0, true)
                : new ImpactProfile(HitReaction.STAGGER, ImpactProfile.BODY, 8, 0, 0, false);
        ImpactControl.begin(soldier, reaction, yaw);
    }
    /** Play once per crossed event, including a two-frame strong stroke. */
    public static void beats(Entity vehicle,VehicleBoarding b,int previous,int tick) {
        if(!(vehicle.level() instanceof ServerLevel level))return;
        if(previous<2&&tick>=2)vehicle.playSound(SoundEvents.CHAIN_STEP,.81F,1.04F);
        if(b.tank()){
            if(previous<b.firstPull()&&tick>=b.firstPull())
                vehicle.playSound(VehicleSounds.event("turret_strain"),b.early()>=0?.98F:.81F,.92F);
            if(previous<b.secondPull()&&tick>=b.secondPull())
                vehicle.playSound(VehicleSounds.event("turret_strain"),b.late()>=0?1.12F:.97F,1.09F);
        }
        if(previous<b.impact()&&tick>=b.impact()) {
            var at=world(vehicle,b.port().add(0,b.roof()?.06:.81,0));
            if(b.absorbs()){
                vehicle.playSound(VehicleSounds.event(b.tank()?"turret_latch":"canopy_latch"),
                        b.early()>=0?1.11F:.92F,b.early()>=0?.95F:1.0F);
            }else{
                vehicle.playSound(SoundEvents.ANVIL_HIT,.74F,b.early()>=0?.67F:.84F);
                vehicle.playSound(SoundEvents.IRON_TRAPDOOR_OPEN,.92F,b.roof()?.72F:1.04F);
            }
            level.sendParticles(ParticleTypes.CRIT,at.x,at.y,at.z,b.early()>=0?11:6,.11,.09,.11,.14);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK,at.x,at.y,at.z,4,.07,.05,.07,.075);
        }
        if(b.absorbs()&&previous<b.stop()&&tick>=b.stop())
            vehicle.playSound(VehicleSounds.event("hinge_stop"),b.tank()?.97F:.71F,b.tank()?.88F:1.21F);
        if(b.tank()){
            // The separate internal sound is emitted only by successful assimilation.
            if(previous<b.release()&&tick>=b.release())
                vehicle.playSound(VehicleSounds.event("turret_close"),.96F,.95F);
            return;
        }
        if(b.air() && level.getEntity(b.actor()) instanceof ServerPlayer actor) {
            var at=world(vehicle,b.port().add(0,.68,0));
            if(previous<b.wrench()&&tick>=b.wrench())
                com.codex.blacklight.combat.ConsumeSounds.phase(actor,"grip",at,.94F,1.14F);
            if(previous<b.release()&&tick>=b.release())
                com.codex.blacklight.combat.ConsumeSounds.phase(actor,"absorb",at,b.late()>=0?1.13F:1.0F,1.20F);
        } else {
            if(previous<b.wrench()&&tick>=b.wrench())vehicle.playSound(SoundEvents.PLAYER_ATTACK_STRONG,.94F,.77F);
            if(previous<b.release()&&tick>=b.release())vehicle.playSound(SoundEvents.PLAYER_ATTACK_SWEEP,.81F,.77F);
        }
        int close=b.complete()-(b.absorbs()?1:2);
        if(previous<close&&tick>=close)vehicle.playSound(SoundEvents.IRON_TRAPDOOR_CLOSE,.84F,b.roof()?.78F:1.02F);
    }
}
