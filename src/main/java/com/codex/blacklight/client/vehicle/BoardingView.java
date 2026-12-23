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
        float catchUp=ease(t,0,b.approach()+.76f);
        float push=b.departing()?ease(b.leapPhase(t),0,.73f):0;
        float entering=ease(t,b.entryStart(),b.complete());
        float cast=b.absorbs()?0:peak(t,b.wrench(),b.extract()-.45f,b.complete());
        float punch=kick&&!b.departing()?pulse(t,b.impact()+1,2.8f)*(1+.27f*b.firstEffort(t)):0;
        float yank=0;
        if(kick&&b.absorbs()&&!b.departing()){
            // Small, short translation along the viewing ray. Keep the reticle
            // stable and honour the same camera-kick switch as gunplay.
            punch=(peak(t,b.impact()-.18f,b.impact()+.56f,b.stop()+.77f)
                    -.34f*pulse(t,b.stop()+.75f,1.59f))*(1+.15f*b.firstEffort(t));
            yank=(peak(t,b.release()-.18f,b.release()+.81f,b.release()+2.74f)
                    -.26f*pulse(t,b.release()+3,1.22f))*(1+.19f*b.secondEffort(t));
            if(b.tank()){
                // Keep the camera behind the action. Follow the lid into the hard stop just once.
                punch+=.27f*TankHatch.tension(b,t-.17f)-.12f*TankHatch.recoil(b,t-.08f)
                        -.36f*pulse(t,b.stop()+.18f,1.01f)+.13f*peak(t,b.stop()+.91f,b.stop()+2.04f,b.entryStart()+2);
                yank=.55f*pulse(t,b.release()+.31f,1.21f)+.52f*pulse(t,b.extract()+.46f,1.53f);
            }
        }
        int s=b.side();
        // Pick one side of the action. During the effort compose around
        // the contact point, not the rising and falling pelvis.
        float room=b.tank()?ease(t,b.secondPull()+1,b.impact()+1)
                *(1-ease(t,b.entryStart()-.04f,b.entryStart()+6.27f)):0;
        float thread=ease(t,b.entryStart()-1,b.entryEnd());
        var actor=BoardingPath.actor(b,t).add(0,1.01,0);
        var centre=b.tank()?BoardingPath.hatch(b,s*(.28-.24*thread),.615+.175*room-.318*thread,.12):
                b.air()?b.port().add(s*(.35-.39*thread),.541-.17*thread,.434):
                b.cab()?b.port().add(s*(.46+.31*cast-.42*thread),.54+.04*cast,-.27+.42*cast):
                b.port().add(s*(.32+.55*cast-.32*thread),.56+.22*cast-.21*thread,.12*cast);
        // Limit the initial orbit on long approaches. Lift the camera
        // with the vault and arrive before either hand takes the weight.
        float lock=ease(t,b.approach()*.18f,b.approach()+.38f);
        float blend=(.137f+.863f*lock)*(1-push*.97f);
        var local=actor.lerp(centre,blend);
        if(b.tank())local=local.add(0,.22*pulse(t,b.approach()-1.8f,4.34f),0);
        float rotation=(float)Math.toRadians(heading);
        var pivot=origin.add(local.yRot(rotation));
        float start=s*switch(b.route()){
            case TAIL,STERN -> 137f;
            case BOW,NOSE -> 37f;
            case UNDER_GUN -> 69f;
            default -> b.air()?109f:b.cab()?114f:b.tank()?46f:58f;
        };
        float end=b.tank()?(float)Math.toDegrees(BoardingPath.hatchYaw(b))-s*32f:
                s*(b.air()?99f:b.cab()?103f:33f);
        float sweep=Mth.wrapDegrees(end-start);
        // Use the same signed arc all the way through a turret seam.
        // Set up further around the hull on an opposite-side approach.
        float angle=(float)Math.toRadians(start+sweep*Mth.lerp(catchUp,b.tank()?.32f:.08f,1))
                +rotation;
        double distance=b.tank()?2.84+.35*room+.61*entering:
                b.air()?2.79+.62*entering:b.cab()?3.25+.65*cast:3.45+.96*cast;
        double elevation=b.tank()?1.04+.66*thread:
                b.air()?.58+.36*thread:b.cab()?.61+.10*cast:1.49+.57*thread;
        distance=Mth.lerp(catchUp,4.67,distance)+.103*punch-.069*yank+.83*push;
        elevation=Mth.lerp(catchUp,b.roof()?2.18:1.23,elevation)+.04*punch-.017*yank+.33*push;
        var arm=new Vec3(Math.sin(angle)*distance,elevation,Math.cos(angle)*distance);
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
