package com.codex.blacklight.client;

import com.codex.blacklight.combat.*;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent;

/** Held bodies share the carrier's interpolation instead of lagging several network ticks behind. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class ClientCarryPlacement {
    private static volatile boolean anyConsume;
    private static final java.util.Set<LivingEntity> ACTIVE_CONSUMES=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    public static boolean hasActiveConsume(){return anyConsume;}
    public static java.util.Collection<LivingEntity> activeConsumes(){return ACTIVE_CONSUMES;}
    public static void clearClientState(){anyConsume=false;ACTIVE_CONSUMES.clear();ENTER_SEEN.clear();}
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ClientTickEvent event){if(event.phase != net.minecraftforge.event.TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null){anyConsume=false;ACTIVE_CONSUMES.clear();return;}
        boolean active=false;
        ACTIVE_CONSUMES.clear();
        for(var victim:ClientEntityTracker.living(mc.level)){
            var visual=ModAttachments.peekData(victim,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
            if(visual.active()){active=true;ACTIVE_CONSUMES.add(victim);}
            if(ConsumeSequence.bruteMount(victim)&&ConsumeSequence.mountedStage(visual.stage())){
                ConsumeSequence.mountFacing(victim,visual.facing());
                if(visual.stage()!=ConsumeVisual.MOUNT&&mc.level.getEntity(visual.consumerId()) instanceof LivingEntity rider)
                    ConsumeSequence.mountFacing(rider,visual.facing());
                victim.setDeltaMovement(Vec3.ZERO);victim.walkAnimation.setSpeed(0);
                continue;
            }
            if(visual.stage()==ConsumeVisual.CONSUME||visual.stage()==ConsumeVisual.GRAB_ATTACK){
                victim.setYRot(visual.facing());victim.yRotO=visual.facing();
                victim.setYHeadRot(visual.facing());victim.yHeadRotO=visual.facing();victim.yBodyRot=visual.facing();victim.yBodyRotO=visual.facing();
                victim.setDeltaMovement(Vec3.ZERO);victim.walkAnimation.setSpeed(0);
                continue;
            }
            if(visual.stage()!=ConsumeVisual.HOLD&&visual.stage()!=ConsumeVisual.AIR_HOLD&&visual.stage()!=ConsumeVisual.THROW&&visual.stage()!=ConsumeVisual.AIR_THROW)continue;
            var carrier=mc.level.getEntity(visual.consumerId());if(!(carrier instanceof LivingEntity owner))continue;
            boolean throwFacing = visual.stage()==ConsumeVisual.AIR_THROW || visual.stage()==ConsumeVisual.THROW;
            float yaw=throwFacing?visual.facing():owner.getYRot();
            float previousYaw=throwFacing?visual.facing():owner.yRotO;
            var next=carryAnchor(owner.position(),yaw,owner.getXRot(),owner,victim,visual,1);
            var offset=next.subtract(victim.position());
            // Never predict through obstacles or bridge a broken/teleported restraint.
            double limit=correctionLimit(owner);
            if(limit<=0||offset.lengthSqr()>limit*limit)continue;
            var allowed=net.minecraft.world.entity.Entity.collideBoundingBox(victim,offset,victim.getBoundingBox(),mc.level,java.util.List.of());
            if(allowed.subtract(offset).lengthSqr()>1e-8)continue;
            var old=carryAnchor(owner.getPosition(0),previousYaw,owner.xRotO,owner,victim,visual,0);
            victim.setPos(next);victim.xo=old.x;victim.yo=old.y;victim.zo=old.z;
            float turn=GrappleMotion.receiverTurn(victim,visual);
            // Retire the stale independent receiver interpolation while the server
            // explicitly assigns this body to its carrier. New release packets resume it.
            victim.lerpTo(next.x,next.y,next.z,yaw+turn,victim.getXRot(),0,false);
            victim.setYRot(yaw+turn);victim.yRotO=previousYaw+turn;
            victim.setYHeadRot(victim.getYRot());victim.yHeadRotO=victim.yRotO;victim.yBodyRot=victim.getYRot();victim.yBodyRotO=victim.yRotO;
        }
        anyConsume=active;
    }
    private static final java.util.Map<LivingEntity,long[]> ENTER_SEEN=new java.util.WeakHashMap<>();
    /** Render-time pairing avoids the receiver's network interpolation trailing the actor. */
    public static Vec3 consumeOffset(LivingEntity victim,float partial){
        var visual=ModAttachments.peekData(victim,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
        if(visual.stage()==ConsumeVisual.MOBILE_CONSUME){
            var mobile=MobileConsumeCarry.state(victim,visual);
            if(mobile!=null&&victim.level().getEntity(visual.consumerId()) instanceof LivingEntity owner)
                return mobile.predictedFeet(victim,owner,visual,partial).subtract(victim.getPosition(partial));
            return Vec3.ZERO;
        }
        if(visual.stage()!=ConsumeVisual.CONSUME&&visual.stage()!=ConsumeVisual.HOLD&&visual.stage()!=ConsumeVisual.AIR_HOLD&&visual.stage()!=ConsumeVisual.THROW&&visual.stage()!=ConsumeVisual.AIR_THROW&&visual.stage()!=ConsumeVisual.GRAB_ATTACK)return Vec3.ZERO;
        var carrier=victim.level().getEntity(visual.consumerId());if(!(carrier instanceof LivingEntity owner))return Vec3.ZERO;
        var form=PowerForm.values()[net.minecraft.util.Mth.clamp(visual.form(),0,PowerForm.values().length-1)];
        Vec3 current=victim.getPosition(partial);
        if(visual.stage()==ConsumeVisual.GRAB_ATTACK){
            float t=HeldSlamMotion.progress(visual,victim.level().getGameTime(),partial);
            Vec3 goal=ConsumePlacementTrack.pairedGoal(HeldSlamMotion.victim(visual.origin(),visual.facing(),victim,t),
                    owner.getPosition(partial),HeldSlamMotion.actor(visual.origin(),visual.facing(),t));
            Vec3 correction=goal.subtract(current);
            if(correction.lengthSqr()>4)return Vec3.ZERO;
            var hit=victim.level().clip(new net.minecraft.world.level.ClipContext(current.add(0,.5,0),goal.add(0,.5,0),net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,victim));
            return hit.getType()==net.minecraft.world.phys.HitResult.Type.MISS?correction:Vec3.ZERO;
        }
        Vec3 goal=ConsumeVisual.holding(visual.stage())||visual.stage()==ConsumeVisual.THROW||visual.stage()==ConsumeVisual.AIR_THROW
                ?carryAnchor(owner.getPosition(partial),GrappleMotion.facing(victim,visual,partial),
                    net.minecraft.util.Mth.lerp(partial,owner.xRotO,owner.getXRot()),owner,victim,visual,partial)
                :ConsumePlacementTrack.anchor(visual.origin(),visual.facing(),victim,form,visual.motionProgress(victim.level().getGameTime(),partial),visual.variant()).orElse(current);
        float motion=visual.motionProgress(victim.level().getGameTime(),partial);
        if(visual.stage()==ConsumeVisual.CONSUME && visual.grip()!=0)
            goal=com.codex.blacklight.combat.ConsumeGrip.anchor(owner.getPosition(partial),visual.facing(),victim.getBbWidth(),victim.getBbHeight(),visual.grip(),visual.progress(victim.level().getGameTime(),partial));
        else if(visual.stage()==ConsumeVisual.CONSUME)
            goal=ConsumePlacementTrack.pairedGoal(goal,owner.getPosition(partial),ConsumePlacementTrack.actorAnchor(visual.origin(),visual.facing(),form,motion,false,visual.variant()));
        int gate=com.codex.blacklight.combat.ConsumeVisual.groundGate(visual.form(),visual.variant());
        if(visual.stage()==ConsumeVisual.CONSUME && gate>=0 && visual.elapsed(victim.level().getGameTime(),partial)>=gate){
            var surface=ConsumePlacementTrack.landingSurface(victim,goal,visual.facing(),visual.variant(),motion,owner.getY());
            if(surface.isPresent())goal=new Vec3(goal.x,surface.getAsDouble(),goal.z);
            if(visual.landingDelay()<0)goal=new Vec3(goal.x,current.y,goal.z);
        }
        // A consume scene's goal is the server's own scripted track; fast whip lifts outrun the
        // receiver's 3-tick interpolation by up to ~4 blocks, so the teleport guard stays wider there.
        Vec3 delta=goal.subtract(current);double limit=visual.stage()==ConsumeVisual.CONSUME?Math.max(10,correctionLimit(owner)):correctionLimit(owner);
        if(limit<=0||delta.lengthSqr()>limit*limit)return Vec3.ZERO;
        if(visual.grip()!=0){
            var corrected=victim.getBoundingBox().move(goal.subtract(victim.position())).deflate(.015);
            if(victim.level().getBlockCollisions(victim,corrected).iterator().hasNext())return Vec3.ZERO;
        }
        var hit=victim.level().clip(new net.minecraft.world.level.ClipContext(current.add(0,victim.getBbHeight()*.5,0),goal.add(0,victim.getBbHeight()*.5,0),net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,victim));
        if(hit.getType()!=net.minecraft.world.phys.HitResult.Type.MISS)return Vec3.ZERO;
        // Blend from the frame this client first drew the phase, not the server's start tick:
        // the visual arrives a few ticks late and the blend was already complete, so the
        // receiver jumped from its hold pose to the scene in one frame.
        long phase=visual.started()*16+visual.stage(),now=victim.level().getGameTime();
        var seen=ENTER_SEEN.get(victim);if(seen==null||seen[0]!=phase){seen=new long[]{phase,now};ENTER_SEEN.put(victim,seen);}
        float enter=(float)Math.max(0,Math.min(1,(now-seen[1]+partial)/4.0));
        return delta.scale(enter);
    }
    private static double correctionLimit(LivingEntity owner){
        return com.codex.blacklight.movement.CarryInterpolation.correctionLimit(
                owner.getDeltaMovement().horizontalDistance(),owner.position().subtract(owner.getPosition(0)).length());
    }
    private static Vec3 anchor(Vec3 feet,float yaw,float pitch,LivingEntity victim,int form){
        return form==PowerForm.BLADE.ordinal()?GrabPlacement.bladeAnchor(feet,yaw,pitch,victim.getBbHeight(),0)
                :GrabPlacement.anchor(feet,yaw,pitch,victim.getBbWidth(),victim.getBbHeight());
    }
    private static Vec3 carryAnchor(Vec3 feet,float yaw,float pitch,LivingEntity owner,LivingEntity victim,ConsumeVisual visual,float partial){
        long chargeAt=ModAttachments.getData(owner, ModAttachments.GRAB_THROW_CHARGE);
        if(visual.stage()==ConsumeVisual.HOLD&&chargeAt>=0&&visual.form()!=PowerForm.BLADE.ordinal()&&!GrappleMotion.greeneGrip(victim,visual)){
            return GrabThrowMotion.palmAnchor(feet,yaw,victim,GrabThrowMotion.CHARGE_KEY,GrabThrowMotion.chargeSeconds(chargeAt,owner.level().getGameTime(),partial));
        }
        if(visual.stage()==ConsumeVisual.THROW&&visual.form()!=PowerForm.BLADE.ordinal()){
            return GrabThrowMotion.palmAnchor(feet,visual.facing(),victim,GrabThrowMotion.RELEASE_KEY,Math.max(0.0F,(owner.level().getGameTime()-visual.started()+partial)/20.0F));
        }
        if(GrappleMotion.active(visual))return GrappleMotion.carryAnchor(owner,victim,visual,feet,yaw,partial).orElseGet(()->anchor(feet,yaw,pitch,victim,visual.form()));
        return anchor(feet,yaw,pitch,victim,visual.form());
    }
}
