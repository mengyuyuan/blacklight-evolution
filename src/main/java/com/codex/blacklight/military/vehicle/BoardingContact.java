package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.combat.HitReaction;
import com.codex.blacklight.combat.ImpactControl;
import com.codex.blacklight.combat.ImpactProfile;
import com.codex.blacklight.entity.MilitarySoldier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/** The local hint and authoritative request check the same handle. Never trust client-provided hit points. */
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
        return reachable(p,vehicle,b);
    }
    public static boolean reachable(Entity p,Entity vehicle,VehicleBoarding b) {
        var grip=GroundRail.point(b);
        var point=world(vehicle,grip);
        var eye=p.getEyePosition();
        // The handle is the animation destination. The first reachable surface
        // may be below the cabin or on the near side of a long vehicle.
        double toHandle=eye.distanceToSqr(point);
        if(toHandle>6.75*6.75 || !visible(p,eye,point))return false;
        if(toHandle>3.5*3.5 && BoardingReach.surface(p,vehicle)==null)return false;
        // A wall touching the handle may lie just behind the first point of contact.
        var inside=world(vehicle,new Vec3(grip.x*.69,grip.y,grip.z*.78));
        return visible(p,point,inside);
    }
    public static boolean visible(Entity rider,Vec3 start,Vec3 end) {
        var level=rider.level();
        return (level.isClientSide||VehicleKinematics.loaded(level,new AABB(start,end).inflate(.1)))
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
    private static void metal(Entity vehicle,ServerLevel level,Vec3 local,String cue,float gain,float pitch){
        if(vehicle.isSilent())return;
        var point=world(vehicle,local);
        level.playSound(null,point.x,point.y,point.z,VehicleSounds.event(cue),vehicle.getSoundSource(),gain,pitch);
    }

    static void resisted(Entity vehicle,VehicleBoarding b){
        if(vehicle.level() instanceof ServerLevel level)
            metal(vehicle,level,b.port(),"turret_strain",.52F,1.08F);
    }

    /** Each contact sounds once at its actual location, regardless of input timing. */
    public static void beats(Entity vehicle,VehicleBoarding b,int previous,int tick) {
        if(!(vehicle.level() instanceof ServerLevel level))return;
        int contact=b.catchAt();
        if(previous<contact&&tick>=contact&&!vehicle.isSilent()&&level.getEntity(b.actor()) instanceof ServerPlayer player)
            com.codex.blacklight.registry.ModWeaponSounds.spatial(player,"vehicle.boarding_grab",player.position(),.54F,1F);
        if(b.departing())return;
        if(previous<b.approach()&&tick>=b.approach())
            metal(vehicle,level,BoardingPath.actor(b,b.approach()),"boarding_plant",b.roof()?.84F:.59F,b.tank()?.91F:1.06F);
        if(b.tank()){
            if(previous<b.firstPull()&&tick>=b.firstPull())
                metal(vehicle,level,b.port(),"turret_strain",b.early()>=0?.90F:.75F,1.04F);
            if(previous<b.secondPull()&&tick>=b.secondPull())
                metal(vehicle,level,b.port(),"turret_strain",b.late()>=0?1.06F:.90F,.88F);
            if(previous<b.impact()-5&&tick>=b.impact()-5)
                metal(vehicle,level,b.port(),"turret_load",b.late()>=0?.75F:.61F,1F);
        }
        if(previous<b.impact()&&tick>=b.impact()) {
            var at=b.roof()?b.port():b.port().add(0,b.air()?.65:1.19,b.air()?.26:-.44);
            metal(vehicle,level,at,b.roof()?"turret_latch":"canopy_latch",
                    b.early()>=0?1.14F:1F,b.tank()?.94F:b.air()?1.04F:b.cab()?1.23F:1.16F);
        }
        if(previous<b.stop()&&tick>=b.stop())
            metal(vehicle,level,b.port(),"hinge_stop",b.tank()?1.02F:.71F,b.tank()?.88F:b.cab()?1.31F:1.13F);
        if(b.tank()){
            // The separate internal sound is emitted only by successful assimilation.
            if(previous<b.release()&&tick>=b.release())
                metal(vehicle,level,b.port(),"turret_close",.91F,.95F);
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
        if(previous<close&&tick>=close)
            metal(vehicle,level,b.port(),"turret_close",b.roof()?.78F:.6F,b.roof()?1.05F:b.air()?1.17F:1.28F);
    }
}
