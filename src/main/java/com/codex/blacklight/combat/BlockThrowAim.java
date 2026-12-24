package com.codex.blacklight.combat;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.*;
/** Server chooses exposed, reachable targets. Aim assist changes launch velocity only, never homes in flight. */
public final class BlockThrowAim {
 public record Result(Vec3 velocity,int target){}
 private BlockThrowAim(){}
 public static Result solve(ServerPlayer p,Vec3 origin,Vec3 aim,boolean assist,double speed){
  Vec3 direction=aim.subtract(p.getEyePosition()).normalize();
  if(direction.lengthSqr()<.5)direction=p.getLookAngle();
  if(assist){
   var selection=CombatTargeting.lockedSelection(p);
   if(selection!=null){
    var locked=selection.target();
    if(selection.visibleWithinRange(p,96)){
     if(locked instanceof LivingEntity living){
      var result=target(p,origin,living,speed);
      if(result!=null)return result;
     }else if(ExplicitTarget.mechanical(locked)){
      var shot=BlockThrowBallistics.solve(origin,selection.point(p),locked.getDeltaMovement(),speed);
      if(shot!=null&&clear(p,origin,shot))return new Result(shot.velocity(),locked.getId());
     }
    }
    // The existing lock owns the intent even if its trajectory is currently blocked.
    return unassisted(origin,aim,direction,speed);
   }
   var held=BlockThrowSystem.held(p);
   int preferred=held==null?-1:held.aimTarget();
   double range=Math.min(96,p.getEyePosition().distanceTo(aim));
   var sight=new ReticleAssist.Ray(p.getEyePosition(),direction,range,ReticleAssist.Profile.RANGED);
   var best=sight.first(p,preferred,e->CombatTargeting.selectable(p,e));
   if(best!=null && (preferred<0 || preferred==best.target().getId() || best.match().direct())){
    // Solve a single physical arc for the indicated body. An obstruction must
    // never make the throw jump across a crowd looking for a reachable victim.
    var result=target(p,origin,best.target(),speed);
    if(result!=null)return result;
   }
  }
  return unassisted(origin,aim,direction,speed);
 }
 private static Result unassisted(Vec3 origin,Vec3 aim,Vec3 direction,double speed){
  var shot=BlockThrowBallistics.solve(origin,aim,Vec3.ZERO,speed);
  return new Result(shot==null?direction.scale(speed):shot.velocity(),-1);
 }
 private static Result target(ServerPlayer p,Vec3 origin,LivingEntity target,double speed){
  if(!CombatTargeting.selectable(p,target)||!CombatTargeting.visibleWithinRange(p,target,96))return null;
  Vec3 point=CombatTargeting.lockPoint(p,target),motion=target.getDeltaMovement();
  var cargo=BlockThrowSystem.held(p);if(cargo!=null&&AnimatedHurtBody.of(target)==null)point=new Vec3(point.x,Math.max(point.y,target.getBoundingBox().minY+cargo.cargo().half().y+.1),point.z);
  if(target.onGround())motion=new Vec3(motion.x,0,motion.z);
  var shot=BlockThrowBallistics.solve(origin,point,motion,speed);
  if(shot==null||!clear(p,origin,shot))return null;
  return new Result(shot.velocity(),target.getId());
 }
 static boolean clear(ServerPlayer p,Vec3 origin,BlockThrowBallistics.Shot shot){
  Vec3 a=origin;var held=BlockThrowSystem.held(p);Vec3 half=held==null?new Vec3(.45,.45,.45):held.cargo().half();
  for(int t=1;t<=Math.ceil(shot.ticks());t++){
   Vec3 b=BlockThrowBallistics.at(origin,shot.velocity(),Math.min(t,shot.ticks()));
   if(!BlockThrowCollision.loaded(p.level(),a,b,half)||p.level().getFluidState(net.minecraft.core.BlockPos.containing(b)).is(net.minecraft.tags.FluidTags.WATER)||!p.level().hasChunkAt(net.minecraft.core.BlockPos.containing(b))||BlockThrowCollision.block(p.level(),p,a,b,half)!=null)return false;
   a=b;
  }
  return true;
 }
}
