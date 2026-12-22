package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.military.vehicle.BoardingPath;
import com.codex.blacklight.military.vehicle.TankHatch;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.military.vehicle.VehicleBoarding;
import static com.codex.blacklight.military.vehicle.VehicleBoarding.*;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A moving two-person composition. Never writes the user's camera type, mouse, FOV or aim. */
public final class BoardingView {
    private BoardingView() {}
    public static boolean apply(Camera camera,float partial){
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null||camera.getEntity()!=mc.player||!BoardingPose.attacking(mc.player))return false;
        var host=mc.player.getVehicle();
        var b=BoardingPose.action(mc.player);
        float heading=Mth.rotLerp(partial,host.yRotO,host.getYRot());
        float t=b.time(mc.level.getGameTime(),partial);
        boolean kick=com.codex.blacklight.config.GunplayClientConfig.CAMERA_KICK.get()
                &&!com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView();
        var desired=shot(b,t,host.getPosition(partial),heading,kick);
        var position=VehicleCamera.clear(desired.pivot(),desired.position(),(from,to)->{
            var hit=mc.level.clip(new ClipContext(from,to,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,mc.player));
            return hit.getType()==HitResult.Type.MISS?null:hit.getLocation();
        });
        VehicleCamera.place(camera,new VehicleCamera.View(desired.eye(),desired.pivot(),position,desired.yaw(),desired.pitch(),false));
        return true;
    }

    static VehicleCamera.View shot(VehicleBoarding b,float t,Vec3 origin,float heading,boolean kick){
        float race=ease(t,0,b.approach());
        float push=b.departing()?ease(b.leapPhase(t),0,.73f):0;
        float entering=ease(t,b.entryStart()-1,b.complete());
        float cast=b.tank()?0:pulse(t,b.extract()-1,b.fast()?4:10);
        float catchUp=ease(t,b.approach()*.23f,b.approach()+1);
        float punch=kick&&!b.departing()?pulse(t,b.impact()+1,2.8f)*(b.early()>=0?1.3f:1):0;
        float yank=0;
        if(kick&&b.absorbs()&&!b.departing()){
            // Small, short translation along the viewing ray. Keep the reticle
            // stable and honour the same camera-kick switch as gunplay.
            punch=(peak(t,b.impact()-.18f,b.impact()+.56f,b.stop()+.77f)
                    -.34f*pulse(t,b.stop()+.75f,1.59f))*(b.early()>=0?1.18f:1);
            yank=(peak(t,b.release()-.18f,b.release()+.81f,b.release()+2.74f)
                    -.26f*pulse(t,b.release()+3,1.22f))*(b.late()>=0?1.16f:1);
            if(b.tank()){
                punch+=.40f*TankHatch.tension(b,t)-.23f*TankHatch.recoil(b,t);
                yank=.55f*pulse(t,b.release()+.31f,1.21f)+.52f*pulse(t,b.extract()+.46f,1.53f);
            }
        }
        var port=b.port().add(0,b.roof()?.58:1.01,0);
        var actor=BoardingPath.actor(b,t).add(0,1.03,0);
        // Let the camera follow the shoulders over the rim, then hold on the
        // closing hatch. Never send the exterior lens down to the driver's feet.
        if(b.tank())actor=actor.lerp(b.port().add(0,.35,0),ease(TankHatch.descent(b,t),.18f,.53f));
        var local=actor.lerp(port,.16+.29*catchUp+.55*entering)
                .add(.32*b.side()*cast,.05*punch+.15*cast,.14*cast);
        float focus=b.tank()?ease(t,b.approach()*.25f,b.approach()+1.93f)
                *(1-ease(t,b.entryStart()+.16f,b.entryEnd()+.64f)):
                b.air()&&!b.departing()?ease(t,b.approach()*.48f,b.impact()+.27f)
                *(1-ease(t,b.release()+1,b.complete()-.35f)):0;
        if(focus>0){
            var near=actor.lerp(port,b.tank()?.59:.49).add(0,b.tank()?-.135+.081*b.heave(t):-.062,0);
            local=local.lerp(near,focus);
        }
        if(b.departing())local=local.lerp(actor,push*.93);
        var pivot=origin.add(local.yRot((float)Math.toRadians(heading)));
        // Track from the gripping side to see both bodies and the moving hatch.
        double z=switch(b.route()){
            case TAIL,STERN -> -3.25;
            case BOW,NOSE -> 3.7;
            case UNDER_GUN -> Mth.clamp(b.start().z,-3.6,3.6);
            default -> b.air()?-1.7:1.16;
        };
        double az=Mth.lerp(race,z,b.air()?-2.08:b.cab()?-2.88:3.94);
        double out=4.06-(b.roof()?2.73:b.air()?.96:1.55)*race+.51*cast+.84*entering+.14*punch;
        double y=(b.roof()?1.66:b.air()?1.24:.95)+.86*entering+.52*(1-race)+.08*punch;
        var arm=new Vec3((out+.75*push)*b.side(),y+.27*push,az-1.35*push).yRot((float)Math.toRadians(heading));
        if(focus>0){
            // Look across the pair. On a rotated turret orbit around the target, so even
            // a rear-facing gun cannot drag the camera through the attacker's head.
            var across=b.tank()?new Vec3(-b.side()*.73,1.27,2.36).yRot(BoardingPath.hatchYaw(b)):
                    new Vec3(2.48*b.side(),.53,-1.34);
            // Choose an orbit once in chassis space. Recomputing the shortest
            // arc from the moving boom can reverse the orbit at +/-180 degrees.
            float reference=(b.tank()?19:124)*b.side();
            float start=Mth.wrapDegrees((float)Math.toDegrees(Math.atan2(arm.x,arm.z))-heading-reference);
            float end=Mth.wrapDegrees((float)Math.toDegrees(Math.atan2(across.x,across.z))-reference);
            float angle=(float)Math.toRadians(heading+reference+Mth.lerp(focus,start,end));
            double distance=Mth.lerp(focus,arm.horizontalDistance(),across.horizontalDistance())+.14*punch-.116*yank;
            arm=new Vec3(Math.sin(angle)*distance,Mth.lerp(focus,arm.y,across.y)+.073*punch-.038*yank,Math.cos(angle)*distance);
        }
        var position=pivot.add(arm);
        float yaw=(float)Math.toDegrees(Math.atan2(arm.x,-arm.z));
        float pitch=(float)Math.toDegrees(Math.atan2(arm.y,arm.horizontalDistance()));
        return new VehicleCamera.View(pivot,pivot,position,yaw,pitch,false);
    }

    /** Only claim an aimed NPC vehicle. Pickups, locked victims, empty vehicles and riders keep their usual actions. */
    private static net.minecraft.world.entity.Entity target(Minecraft mc) {
        var p = mc.player;
        if (p == null || p.isPassenger() || p.isSpectator() || !p.isAlive() || mc.screen != null
                || mc.level == null || p.isShiftKeyDown()
                || !(mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit)) return null;
        var ground = com.codex.blacklight.military.vehicle.VehicleDamageBridge.vehicle(hit.getEntity());
        var host = ground == null ? hit.getEntity() : ground;
        if (host instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft) {
            if (craft.health() <= 0 || craft.pilot().owned() || craft.pilot().hijack().active()
                    || craft.phase() == com.codex.blacklight.entity.BlackwatchHelicopter.Phase.CRASH) return null;
        } else if (ground == null || ground.health() <= 0 || ground.boarding() != null || p.distanceToSqr(ground) > 36) return null;
        if (p.getEyePosition().distanceToSqr(hit.getLocation()) > 16 || host.getPassengers().isEmpty()) return null;
        for (var member : host.getPassengers()) {
            if (!(member instanceof com.codex.blacklight.entity.MilitarySoldier) || !member.isAlive()) return null;
        }
        var state = ModAttachments.peekData(p, ModAttachments.PLAYER_STATE, null);
        if (state == null || !state.isInfected() || !state.isPrototypeMode()) return null;
        if (ModAttachments.peekData(p, ModAttachments.GRAB_STAGE, 0) != 0
                || com.codex.blacklight.client.ClientTargetLock.entityTarget() instanceof net.minecraft.world.entity.LivingEntity) return null;
        return hit.getEntity();
    }

    /** Use the ordinary entity-interaction packet. The server still checks reach, ownership and crew. */
    public static boolean grab(Minecraft mc) {
        if (mc.gameMode == null || mc.player == null || !mc.player.getMainHandItem().isEmpty()) return false;
        var hit = target(mc);
        if (hit == null || com.codex.blacklight.combat.BlockThrowSystem.held(mc.player) != null) return false;
        return mc.gameMode.interact(mc.player, hit, net.minecraft.world.InteractionHand.MAIN_HAND).consumesAction();
    }

    private static void invite(Minecraft mc, GuiGraphics g) {
        if (mc.options.hideGui || target(mc) == null) return;
        var item = mc.player.getMainHandItem();
        if (!item.isEmpty() && !item.is(com.codex.blacklight.registry.ModItems.SURVIVAL_MANUAL.get())) return;
        var keys = mc.options.keyUse.getTranslatedKeyMessage();
        var grab = com.codex.blacklight.client.ClientClawEvents.grabBinding();
        if (!grab.isUnbound() && !grab.same(mc.options.keyUse)) {
            keys = grab.getTranslatedKeyMessage().copy().append(" / ").append(keys);
        }
        var text = item.isEmpty() ? Component.translatable("hud.blacklight.board.invite", keys)
                : Component.translatable("hud.blacklight.board.empty");
        int x = g.guiWidth() / 2, y = g.guiHeight() / 2 + 29;
        int half = mc.font.width(text) / 2 + 6;
        g.fill(x - half, y - 3, x + half, y + 12, 0xbd0b1016);
        g.drawCenteredString(mc.font, text, x, y, 0xffffcf80);
    }

    public static boolean hud(GuiGraphics g){
        var mc=Minecraft.getInstance();
        if(!BoardingPose.attacking(mc.player)) {
            invite(mc, g);
            return false;
        }
        if(mc.options.hideGui||mc.level==null)return true;
        var b=BoardingPose.action(mc.player);
        float t=b.tick(mc.level.getGameTime());
        var stage=b.stage(t);
        var cue=b.window(t);
        int w=Math.min(150,g.guiWidth()-28);
        int x=13, y=Math.max(37,Math.min(56,g.guiHeight()/4));
        int accent=cue==Stroke.NONE?0xffe7ddd2:0xffffbd52;
        String key=stage.name().toLowerCase(java.util.Locale.ROOT);
        if(b.tank())key=switch(stage){
            case BREAK -> "rip";
            case ENTER -> "descend";
            case ABSORB -> "inside";
            default -> key;
        };
        var label=Component.translatable("hud.blacklight.board."+key);
        var hotkey=cue==Stroke.NONE?mc.options.keyShift:mc.options.keyAttack;
        var message=Component.translatable("hud.blacklight.board."+(cue==Stroke.NONE?"leave":"press"),hotkey.getTranslatedKeyMessage());
        if(b.canLeap(t)&&cue==Stroke.NONE){
            var use=mc.options.keyUse.getTranslatedKeyMessage();
            message=b.holdAvailable(mc.level.getGameTime())
                    ? Component.translatable("hud.blacklight.board."+(b.hanging(t)?"unhold":"hold"),use)
                    : Component.empty();
            var leap=Component.translatable("hud.blacklight.board.jump",mc.options.keyJump.getTranslatedKeyMessage(),
                    mc.options.keyShift.getTranslatedKeyMessage());
            g.fill(x-6,y+15,x+w+6,y+29,0xb20a1015);
            g.drawString(mc.font,mc.font.plainSubstrByWidth(leap.getString(),w),x,y+17,0xffffd789,false);
        }
        if(b.departing())message=Component.empty();
        g.fill(x-6,y-5,x+w+6,y+15,0xc50a1015);
        g.fill(x-6,y-5,x-4,y+15,accent);
        g.fill(x,y+10,x+w,y+12,0xff444647);
        float progress=b.departing()?b.leapPhase(t):t/b.complete();
        g.fill(x,y+10,x+Math.round(w*progress),y+12,accent);
        if(!b.departing())for(int mark:b.tank()?new int[]{b.firstPull(),b.secondPull(),b.impact(),b.release()}:new int[]{b.approach(),b.impact(),b.wrench(),b.extract()}){
            int px=x+w*mark/b.complete();
            g.fill(px,y+9,px+1,y+13,0xfff2a847);
        }
        g.drawString(mc.font,label,x,y,0xfff2f0ea,false);
        int room=w-mc.font.width(label)-6;
        if(room>8)g.drawString(mc.font,mc.font.plainSubstrByWidth(message.getString(),room),
                x+w-Math.min(room,mc.font.width(message)),y,accent,false);
        return true;
    }
}
