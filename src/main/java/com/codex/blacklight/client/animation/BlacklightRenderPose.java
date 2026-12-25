package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.*;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.world.entity.LivingEntity;

/** Applies gameplay-driven pose constraints once, before any skin, armour or limb layer samples it. */
public final class BlacklightRenderPose {
    private static final class WallRunSmooth {
        float right, up;
        double sampleTime;
        WallRunSmooth(float right, float up, double sampleTime) { this.right = right; this.up = up; this.sampleTime = sampleTime; }
    }
    private static final java.util.Map<LivingEntity, WallRunSmooth> WALL_RUN_DIR = new java.util.WeakHashMap<>();
    private BlacklightRenderPose() { }
    public static boolean mouthStruggle(LivingEntity entity,float partial){
        var action=ModAttachments.getData(entity,ModAttachments.PLAYER_ACTION);
        return action.clipId().startsWith("greene_mouth_") && action.active(PlayerMotionController.actionTime(entity,partial));
    }
    public static BlacklightPose sample(LivingEntity entity, float partial) {
        if(entity instanceof net.minecraft.world.entity.player.Player player){
            var paired=com.codex.blacklight.combat.GoddessEncounter.actorOwner(player,true);
            if(paired!=null){
                float weight=paired.goddess.actorBlend(partial);
                if(weight<=0)return ordinaryPose(entity,partial);
                var authored=com.codex.blacklight.combat.GoddessActor.pose(paired,partial);
                return weight>=1 ? authored : BlacklightPose.interpolatePose(ordinaryPose(entity,partial),authored,weight);
            }
        }
        return ordinaryPose(entity,partial);
    }
    private static BlacklightPose ordinaryPose(LivingEntity entity,float partial){
        if(entity instanceof net.minecraft.world.entity.player.Player player){
            var compression=GoddessPressurePose.owner(player);
            if(compression!=null)return GoddessPressurePose.sample(compression.goddess.attacks,partial);
        }
        if (entity instanceof net.minecraft.client.player.AbstractClientPlayer player) {
            var cell=com.codex.blacklight.world.WeaveCell.channelOf(player);
            if (cell!=null) return WeaveBrace.pose(player,cell,partial);
        }
        if(mouthStruggle(entity,partial)){
            var action=ModAttachments.getData(entity,ModAttachments.PLAYER_ACTION);
            return MotionLibrary.pose(action.clipId(),action.seconds(PlayerMotionController.actionTime(entity,partial)),false);
        }
        if(entity instanceof net.minecraft.world.entity.player.Player&&entity.getVehicle() instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft)return com.codex.blacklight.client.vehicle.HelicopterPose.skeleton(craft,entity,partial);
        if(entity instanceof net.minecraft.world.entity.player.Player&&entity.getVehicle() instanceof com.codex.blacklight.entity.MilitaryVehicle vehicle){
            if(vehicle.onGrip(entity.getUUID()))return com.codex.blacklight.client.vehicle.BoardingPose.skeleton(
                    vehicle.boarding(),vehicle.boarding().time(vehicle.level().getGameTime(),partial));
            String seat=vehicle.seatOf(entity.getUUID());
            boolean driver=vehicle.definition().seats().stream().anyMatch(s->s.id().equals(seat)&&s.job()==com.codex.blacklight.military.vehicle.VehicleDefinition.Job.DRIVER);
            return com.codex.blacklight.client.vehicle.VehicleSeatPose.skeleton(driver,net.minecraft.util.Mth.wrapDegrees(entity.getViewYRot(partial)+vehicle.getYRot()),entity.getViewXRot(partial),com.codex.blacklight.client.vehicle.VehicleSeatPose.drop(vehicle.definition()));
        }
        if(entity instanceof net.minecraft.world.entity.player.Player p){var hydra=HydraPlayerPose.sample(p,partial);if(hydra!=null)return hydra;}
        var skeleton = PlayerMotionController.skeleton();
        var pose = PlayerMotionController.pose(entity, partial);
        if(entity instanceof net.minecraft.world.entity.player.Player p){var throwing=BlockThrowPose.sample(p,partial);if(throwing!=null)return throwing;}
        if(entity instanceof net.minecraft.world.entity.player.Player p){var mobThrow=GrabThrowPose.sample(p,partial);if(mobThrow!=null)return mobThrow;}
        braceLean(entity,pose,partial);
        NativeHeadLook.apply(entity,pose,partial);
        if (!NativeHitPose.apply(entity, skeleton, pose, partial)) ConsumeVictimPose.epic(entity, pose, partial);
        boolean actorOwns=NativeConsumePose.actor(entity, pose, partial);
        if (!actorOwns && ConsumeVisual.carrying(com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.GRAB_STAGE))) {
            String key = com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.PLAYER_STATE).getActivePower() == PowerForm.BLADE && (!(entity instanceof net.minecraft.world.entity.player.Player p)||com.codex.blacklight.combat.BlockThrowSystem.held(p)==null) ? "grab_blade_hold" : "grab_hold";
            var held = MotionLibrary.pose(key, (entity.tickCount + partial) / 20F, true);
            pose=CarryPoseLayer.holdCreature(held,pose,!entity.onGround(),key.equals("grab_blade_hold"));
        }
        ConsumeGripPose.apply(entity, skeleton, pose, partial);
        var wall=com.codex.blacklight.movement.WallPoseState.get(entity);
        if(wall!=null) {
            var velocity=entity.getDeltaMovement();
            if(wall.mode()==com.codex.blacklight.movement.WallTraversal.Mode.RUN) {
                double right=velocity.x*wall.normalZ()-velocity.z*wall.normalX();
                double up=WallSurfacePose.normalizeRunVertical(right,velocity.y,entity.onGround(),wall.retiring());
                // A paused editor frame has an authored direction, rather than the
                // player's residual gravity. Live wall travel still uses authority velocity.
                String preview=PlayerMotionController.previewKey(entity);
                if(preview!=null) {
                    switch(preview) {
                        case "basic_wall_run_up" -> {right=0;up=1;}
                        case "basic_wall_run_right" -> {right=1;up=0;}
                        case "basic_wall_run_left" -> {right=-1;up=0;}
                        case "basic_wall_run_diag_right" -> {right=1;up=1;}
                        case "basic_wall_run_diag_left" -> {right=-1;up=1;}
                        default -> { }
                    }
                } else {
                    if (up > -0.14 && up < 0.04 && Math.abs(right) < 0.08) {
                        up = 0.5;
                    }
                    double sampleTime = entity.tickCount + com.codex.blacklight.util.MathCompat.clamp(partial, 0.0F, 1.0F);
                    WallRunSmooth smoothed = WALL_RUN_DIR.get(entity);
                    if (Math.hypot(right, up) < 0.04) {
                        if (smoothed != null) {
                            right = smoothed.right;
                            up = smoothed.up;
                        } else {
                            right = 0.0;
                            up = 1.0;
                        }
                    }
                    if (smoothed == null || sampleTime - smoothed.sampleTime < -0.5 || sampleTime - smoothed.sampleTime > 5.0) {
                        WALL_RUN_DIR.put(entity, new WallRunSmooth((float)right, (float)up, sampleTime));
                    } else {
                        double dt = com.codex.blacklight.util.MathCompat.clamp(sampleTime - smoothed.sampleTime, 0.0, 2.0);
                        float alpha = (float)(1.0 - Math.exp(-dt * 0.45));
                        if (alpha > 0.0F) {
                            smoothed.right += (float)((right - smoothed.right) * alpha);
                            smoothed.up += (float)((up - smoothed.up) * alpha);
                            smoothed.sampleTime = sampleTime;
                        }
                        right = smoothed.right;
                        up = smoothed.up;
                    }
                }
                WallSurfacePose.orientRun(pose,skeleton,right,up,entity.getBbWidth()*.5F);
            } else {
                WALL_RUN_DIR.remove(entity);
            }
            if(wall.mode()!=com.codex.blacklight.movement.WallTraversal.Mode.TOP
                    &&wall.mode()!=com.codex.blacklight.movement.WallTraversal.Mode.PARKOUR)
                WallSurfacePose.clearSkin(pose,skeleton,entity.getBbWidth()*.5F);
            WallSurfacePose.faceWall(pose,skeleton,new org.joml.Matrix4f()
                    .rotationY((float)Math.toRadians(180-facing(entity,partial))).scale(.9375F),wall.normalX(),wall.normalZ());
        } else {
            WALL_RUN_DIR.remove(entity);
        }
        WallContactPose.apply(entity, skeleton, pose, partial);
        var weapon=ModAttachments.getData(entity,ModAttachments.WEAPON_VISUAL);
        if(wall==null&&!actorOwns&&weapon.spec()!=null&&PlayerMotionController.previewKey(entity)==null)
            StrikeResponse.apply(entity,weapon,pose,partial,false);
        if(wall==null&&entity.onGround()&&weapon.spec()==com.codex.blacklight.combat.WeaponMove.HAMMER_RAM
                &&!weapon.charging())HammerGroundContact.apply(pose);
        boolean downpunch=wall==null&&!actorOwns&&entity.onGround()&&!weapon.charging()
                &&com.codex.blacklight.combat.HullImpact.brace(weapon.spec())
                &&PlayerMotionController.previewKey(entity)==null&&!HammerPlatePose.active(entity,weapon);
        if(wall==null&&!weapon.charging()&&weapon.spec()!=null
                &&(downpunch||weapon.spec().hammerComboSlam()||entity.onGround()&&com.codex.blacklight.combat.HammerQuakeContact.owns(weapon.spec()))){
            var clock=WeaponMotionClock.sample(weapon,entity.level().getGameTime()+(double)partial);
            if(clock!=null){
                var shapes=entity instanceof net.minecraft.client.player.AbstractClientPlayer player
                        ?com.codex.blacklight.client.renderer.WeaponScaleRenderer.sample(player,partial)
                        :new com.codex.blacklight.combat.WeaponAttackScales.Shape[]{com.codex.blacklight.combat.WeaponAttackScales.sample(clock.key(),clock.seconds(),false),com.codex.blacklight.combat.WeaponAttackScales.sample(clock.key(),clock.seconds(),true)};
                if(downpunch)com.codex.blacklight.combat.HammerStroke.fit(entity,pose,entity.getPosition(partial),
                        BlacklightRenderPose.facing(entity,partial),shapes[0],shapes[1]);
                else com.codex.blacklight.combat.HammerGroundPose.quake(entity,pose,clock.key(),clock.seconds(),entity.getPosition(partial),BlacklightRenderPose.facing(entity,partial),shapes[0],shapes[1]);
            }
        }
        if(wall==null)WhipAimPose.apply(entity,skeleton,pose);
        // Fit after locomotion/wall constraints and to the receiver's rendered
        // position. Holding no longer skips contact correction just because a
        // paired actor clip was found.
        if(!actorOwns||ConsumeVisual.carrying(com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.GRAB_STAGE))||com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.GRAB_STAGE)==ConsumeVisual.CAPTURE)
            GrabHoldPose.apply(entity,skeleton,pose,partial);
        if(wall==null) com.codex.blacklight.client.renderer.BioBombContact.fit(entity,skeleton,pose,partial);
        return pose;
    }
    private static void braceLean(LivingEntity entity,BlacklightPose pose,float partial){
        var action=ModAttachments.getData(entity,ModAttachments.PLAYER_ACTION);
        String key=action.clipId();
        if(!key.startsWith("spines_")||!key.endsWith("_draw")||!action.active(PlayerMotionController.actionTime(entity,partial)))return;
        var travel=new net.minecraft.world.phys.Vec3(entity.getX()-entity.xo,0,entity.getZ()-entity.zo);
        var local=travel.yRot((float)Math.toRadians(entity.getYRot()));
        float drive=(float)Math.tanh(local.z*7),side=(float)Math.tanh(local.x*7);
        float turn=net.minecraft.util.Mth.clamp(net.minecraft.util.Mth.wrapDegrees(entity.yHeadRot-entity.yHeadRotO)/35,-1,1);
        pose.orElseEmpty("Torso").rotation().rotateX(-.19F*drive).rotateZ(.14F*side+.09F*turn);
        pose.orElseEmpty("Chest").rotation().rotateY(-.12F*turn);
        pose.orElseEmpty("Head").rotation().rotateX(.09F*drive);
        if(key.startsWith("spines_air_")){
            pose.orElseEmpty("Thigh_L").rotation().rotateX(-.095F*drive).rotateZ(.065F*side);
            pose.orElseEmpty("Thigh_R").rotation().rotateX(.085F*drive).rotateZ(.06F*side);
            pose.orElseEmpty("Leg_R").rotation().rotateX(-.055F*drive);
        }
    }
    public static float facing(LivingEntity entity,float partial) {
        if(entity instanceof net.minecraft.world.entity.player.Player player){
            var paired=com.codex.blacklight.combat.GoddessEncounter.actorOwner(player,true);
            if(paired!=null)return paired.goddess.actorFacing(partial, PlayerMotionController.facing(entity,partial));
            var pressure=GoddessPressurePose.owner(player);
            if(pressure!=null)return pressure.goddess.attacks.actorYaw();
        }
        if (entity instanceof net.minecraft.client.player.AbstractClientPlayer player) {
            var cell=com.codex.blacklight.world.WeaveCell.channelOf(player);
            if (cell!=null) return (float)Math.toDegrees(Math.atan2(-cell.inward().x,cell.inward().z));
        }
        if(mouthStruggle(entity,partial))return ModAttachments.getData(entity,ModAttachments.PLAYER_ACTION).yaw();
        var boarding=com.codex.blacklight.client.vehicle.BoardingPose.action(entity);
        if(boarding!=null)return com.codex.blacklight.client.vehicle.BoardingPose.heading(entity,boarding,partial);
        if(entity.getVehicle() instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft)return -net.minecraft.util.Mth.rotLerp(partial,craft.yRotO,craft.getYRot());
        if(entity.getVehicle() instanceof com.codex.blacklight.entity.MilitaryVehicle vehicle)return -net.minecraft.util.Mth.rotLerp(partial,vehicle.yRotO,vehicle.getYRot());
        if(entity instanceof net.minecraft.world.entity.player.Player p){var h=com.codex.blacklight.city.HydraTransport.carrier(p);if(h!=null)return h.getYRot();}
        if(entity instanceof net.minecraft.world.entity.player.Player p&&com.codex.blacklight.combat.BlockThrowMotion.active(p))return com.codex.blacklight.combat.BlockThrowMotion.yaw(p,partial);
        if(entity instanceof net.minecraft.world.entity.player.Player p&&com.codex.blacklight.combat.GrabThrowMotion.active(p,partial))return com.codex.blacklight.combat.GrabThrowMotion.yaw(p,partial);
        return PlayerMotionController.facing(entity,partial);
    }
    public static float rawFacing(LivingEntity entity,float partial) {
        if(entity instanceof net.minecraft.world.entity.player.Player player){
            var paired=com.codex.blacklight.combat.GoddessEncounter.paired(player);
            if(paired!=null)return paired.goddess.actorFacing(partial,player.yBodyRot);
            var pressure=GoddessPressurePose.owner(player);
            if(pressure!=null)return pressure.goddess.attacks.actorYaw();
        }
        var dodge=com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.PLAYER_ACTION);
        if(dodge.clipId().startsWith("spines_")&&!dodge.clipId().startsWith("spines_scapula")
                &&dodge.active(PlayerMotionController.actionTime(entity,partial)))
            return net.minecraft.util.Mth.rotLerp(partial,entity.yHeadRotO,entity.yHeadRot);
        if((dodge.clipId().equals("basic_dodge_roll")||entity.onGround()
                &&com.codex.blacklight.animation.LandingMotionPolicy.ROLL.equals(dodge.clipId()))
                &&dodge.active(com.codex.blacklight.animation.PlayerMotionController.actionTime(entity,partial)))return dodge.yaw();
        float body=net.minecraft.util.Mth.rotLerp(partial,entity.yBodyRotO,entity.yBodyRot);
        var weapon=com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.WEAPON_VISUAL);
        float facing=NativeConsumePose.facing(entity,weapon.spec()==null?entity.getYRot():weapon.yaw(),partial);
        if(entity instanceof net.minecraft.client.player.AbstractClientPlayer player) {
            Float movement=com.codex.blacklight.client.PrototypeAnimationController.movementFacing(player,partial);
            var morph=com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.POWER_MORPH);
            if(morph.visible(player,partial))movement=morph.facing();
            else if(weapon.spec()==null && player.onGround() && !player.isPassenger()
                    && ModAttachments.getData(player, ModAttachments.GRAB_STAGE)==0 && !ModAttachments.getData(player, ModAttachments.CONSUMING)
                    && com.codex.blacklight.movement.WallPoseState.get(player)==null
                    && com.codex.blacklight.power.UtilityPowerSystem.shieldReady(player)
                    && (com.codex.blacklight.power.ShieldGuard.dual(player)
                        || player.getDeltaMovement().horizontalDistanceSqr()<=.0064)) {
                float facingGuard=net.minecraft.util.Mth.rotLerp(partial,player.yRotO,player.getYRot());
                float raised=com.codex.blacklight.power.UtilityPowerSystem.visualWeight(player,
                        com.codex.blacklight.power.PowerForm.SHIELD,partial);
                return net.minecraft.util.Mth.rotLerp(raised,movement==null?body:movement,facingGuard);
            }
            if(com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.GRAB_STAGE)==0&&weapon.spec()==null&&movement!=null)return movement;
            if(com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.GRAB_STAGE)==0&&weapon.spec()==null&&!morph.visible(player,partial))return body;
        }
        return facing;
    }
}
