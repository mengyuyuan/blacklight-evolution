package com.codex.blacklight.client.vehicle;

import net.neoforged.neoforge.network.PacketDistributor;
import com.codex.blacklight.client.VehicleHudPanels;
import com.codex.blacklight.military.vehicle.BoardingAccess;
import com.codex.blacklight.military.vehicle.BoardingContact;
import com.codex.blacklight.military.vehicle.BoardingReach;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import net.minecraft.world.entity.Entity;
import com.codex.blacklight.military.vehicle.BoardingPath;
import com.codex.blacklight.military.vehicle.GroundRail;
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
    private static final class Follow {
        final java.util.UUID host;
        final long began;
        final float start;
        final VehicleCamera.View before;
        final BoardingTransition enter=new BoardingTransition(),exit=new BoardingTransition();
        Follow(net.minecraft.world.entity.Entity vehicle,VehicleBoarding b,float raw,VehicleCamera.View before){
            this.host=vehicle.getUUID();this.began=b.began();this.start=raw;this.before=before;
        }
        float incoming(VehicleBoarding b,float raw){
            return before==null?1:BoardingTransition.intoShot(b,raw-start);
        }
    }
    private static Follow follow;

    /** Capture the last actual on-foot view before vanilla resets the camera. Keep the
     * actor hidden when the lens is close to either first-person eye point. */
    public static boolean prepare(Camera camera,net.minecraft.world.entity.Entity rider,float partial,boolean otherShot){
        var mc=Minecraft.getInstance();
        if(mc.gameRenderer==null||camera!=mc.gameRenderer.getMainCamera())return false;
        var b=BoardingPose.action(rider);
        if(otherShot||rider!=mc.player||mc.level==null||b==null||!b.actor(rider.getUUID())
                ||com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView()){
            follow=null;return false;
        }
        var host=rider.getVehicle();
        long now=mc.level.getGameTime();
        float raw=(now-b.began())+partial;
        if(follow==null||follow.began!=b.began()||!follow.host.equals(host.getUUID())){
            VehicleCamera.View from=null;
            if(camera.isInitialized()&&camera.getEntity()==rider&&camera.getPosition().distanceToSqr(rider.position())<=256){
                // Store offsets only; a moving host follows through the catch without leaving the camera behind.
                var origin=host.getPosition(partial);
                var at=camera.getPosition().subtract(origin);
                var eye=rider.getEyePosition(partial).subtract(origin);
                from=new VehicleCamera.View(eye,eye,at,camera.getYRot(),camera.getXRot(),false);
            }
            follow=new Follow(host,b,raw,from);
        }
        if(!mc.options.getCameraType().isFirstPerson())return true;
        return follow.incoming(b,raw)>.24f&&BoardingTransition.toSeat(b,b.time(now,partial),true)<.62f;
    }

    private static VehicleCamera.View released(VehicleBoarding b,float t,Vec3 origin,float heading,float partial){
        var mc=Minecraft.getInstance();
        var type=mc.options.getCameraType();
        var eye=origin.add(BoardingPath.actor(b,t).yRot((float)Math.toRadians(heading))).add(0,mc.player.getEyeHeight(),0);
        float yaw=mc.player.getViewYRot(partial)+(type.isMirrored()?180:0);
        float pitch=mc.player.getViewXRot(partial)*(type.isMirrored()?-1:1);
        var at=type.isFirstPerson()?eye:eye.subtract(Vec3.directionFromRotation(pitch,yaw).scale(4));
        return new VehicleCamera.View(eye,eye,at,yaw,pitch,false);
    }

    public static boolean apply(Camera camera,float partial){
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null||camera.getEntity()!=mc.player||!BoardingPose.attacking(mc.player))return false;
        // Other camera controllers keep their own setup. Never fall back to the internal cockpit mid-grab.
        if(follow==null||camera!=mc.gameRenderer.getMainCamera())return true;
        var host=mc.player.getVehicle();
        var b=BoardingPose.action(mc.player);
        float heading=Mth.rotLerp(partial,host.yRotO,host.getYRot());
        long now=mc.level.getGameTime();
        float t=b.time(now,partial);
        boolean first=mc.options.getCameraType().isFirstPerson();
        var origin=host.getPosition(partial);
        var desired=shot(b,t,origin,heading,com.codex.blacklight.config.GunplayClientConfig.CAMERA_KICK.get());
        float toward=BoardingTransition.toSeat(b,t,first);
        if(toward>0){
            VehicleCamera.View next;
            Vec3 opening=null;
            if(b.departing()){
                next=released(b,t,origin,heading,partial);
            }else if(host instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft){
                next=HelicopterView.seat(craft,partial,0);
                if(first)opening=origin.add(VehicleRide.airPoint(b.port().add(0,.78,.184),craft,partial,heading));
            }else{
                var ground=(com.codex.blacklight.entity.MilitaryVehicle)host;
                boolean sight=!ground.definition().weapons().isEmpty()&&!mc.options.getCameraType().isMirrored();
                next=VehicleCamera.seat(ground,"driver",partial,sight);
                if(first)opening=origin.add(b.port().add(0,b.roof()?.89:1.04,0).yRot((float)Math.toRadians(heading)));
            }
            desired=follow.exit.blend(desired,next,toward,!first,opening);
        }else{
            float into=follow.incoming(b,(now-b.began())+partial);
            if(into<1){
                var from=follow.before;
                var prior=new VehicleCamera.View(origin.add(from.eye()),origin.add(from.pivot()),
                        origin.add(from.position()),from.yaw(),from.pitch(),false);
                desired=follow.enter.blend(prior,desired,into,!first,null);
            }
        }
        if(toward>=1&&!b.departing()){
            VehicleCamera.place(camera,desired);return true;
        }
        var position=VehicleCamera.clear(desired.pivot(),desired.position(),(from,to)->{
            var hit=mc.level.clip(new ClipContext(from,to,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,mc.player));
            return hit.getType()==HitResult.Type.MISS?null:hit.getLocation();
        });
        VehicleCamera.place(camera,new VehicleCamera.View(desired.eye(),desired.pivot(),position,desired.yaw(),desired.pitch(),false));
        return true;
    }

    static VehicleCamera.View shot(VehicleBoarding b,float t,Vec3 origin,float heading,boolean kick){
        boolean ground=GroundRail.live(b);
        float catchUp=ground?ease(t,GroundRail.at(b),b.approach()):ease(t,0,b.approach()+.76f);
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
        if(ground){
            float rail=GroundRail.weight(b,t);
            if(rail>0)local=local.lerp(actor.lerp(GroundRail.point(b),.29),rail);
        }
        if(b.tank())local=local.add(0,.22*pulse(t,b.approach()-1.8f,4.34f),0);
        float rotation=(float)Math.toRadians(heading);
        var pivot=origin.add(local.yRot(rotation));
        float start=s*switch(b.route()){
            case TAIL,STERN -> 137f;
            case BOW,NOSE -> 37f;
            case UNDER_GUN -> 69f;
            default -> b.air()?109f:b.cab()?114f:b.tank()?46f:58f;
        };
        if(ground){
            if(b.route()==Route.TOP)start=s*57;
            else if(GroundRail.end(b))start=s*(b.start().z>0?31:149);
            else start=s*(b.start().z>0?69:111);
        }
        float end=b.tank()?(float)Math.toDegrees(BoardingPath.hatchYaw(b))-s*32f:
                s*(b.air()?99f:b.cab()?103f:33f);
        float sweep=Mth.wrapDegrees(end-start);
        if(ground&&b.tank()){
            // Both quarters see the hands from across the lid. A rear
            // approach need not orbit all the way around a rotated turret.
            float rear=Mth.wrapDegrees(end-s*116-start);
            if(Math.abs(rear)+18<Math.abs(sweep))sweep=rear;
        }
        // Use the same signed arc all the way through a turret seam.
        // Set up further around the hull on an opposite-side approach.
        float angle=(float)Math.toRadians(start+sweep*Mth.lerp(catchUp,ground?0:b.tank()?.32f:.08f,1))
                +rotation;
        double distance=b.tank()?2.84+.35*room+.61*entering:
                b.air()?2.79+.62*entering:b.cab()?3.25+.65*cast:3.45+.96*cast;
        double elevation=b.tank()?(ground?1.27:1.04)+.66*thread:
                b.air()?.58+.36*thread:b.cab()?.61+.10*cast:1.49+.57*thread;
        distance=Mth.lerp(catchUp,4.67,distance)+.103*punch-.069*yank+.83*push;
        elevation=Mth.lerp(catchUp,b.roof()?2.18:1.23,elevation)+.04*punch-.017*yank+.33*push;
        var arm=new Vec3(Math.sin(angle)*distance,elevation,Math.cos(angle)*distance);
        var position=pivot.add(arm);
        float yaw=(float)Math.toDegrees(Math.atan2(arm.x,-arm.z));
        float pitch=(float)Math.toDegrees(Math.atan2(arm.y,arm.horizontalDistance()));
        return new VehicleCamera.View(pivot,pivot,position,yaw,pitch,false);
    }

    /** Resolve the actual vehicle first. A denied grab must not fall through to
     * another creature or rip the block behind the hull out of the ground. */
    private static Entity hintActor, hintHost;
    private static int hintTick;
    private static BoardingAccess.Offer hintOffer=BoardingAccess.Offer.NONE;

    public static void clearClientState(){
        hintActor=hintHost=null;hintOffer=BoardingAccess.Offer.NONE;follow=null;
    }

    private static Entity aimed(Minecraft mc) {
        var p=mc.player;
        if(p==null||p.isPassenger()||p.isSpectator()||!p.isAlive()||mc.screen!=null||mc.level==null
                ||mc.getCameraEntity()!=p)return null;
        var state=ModAttachments.peekData(p,ModAttachments.PLAYER_STATE,null);
        if(state==null||!state.isInfected()||!state.isPrototypeMode()
                ||ModAttachments.peekData(p,ModAttachments.GRAB_STAGE,0)!=0
                ||com.codex.blacklight.combat.BlockThrowSystem.held(p)!=null)return null;
        if(mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit){
            Entity target=hit.getEntity();
            // A pedestrian under the reticle keeps priority over a nearby car.
            if(target instanceof com.codex.blacklight.entity.MilitarySoldier && target.isPassenger())
                target=target.getVehicle();
            if(target instanceof BlackwatchHelicopter)return target;
            return com.codex.blacklight.military.vehicle.VehicleDamageBridge.vehicle(target);
        }
        if(p.isShiftKeyDown()||!p.getMainHandItem().isEmpty())return null;
        Vec3 eye=p.getEyePosition();
        var view=p.getViewVector(1);
        if(com.codex.blacklight.client.camera.PrototypeChaseCamera.ownsView()
                ||com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView())
            view=Vec3.directionFromRotation(com.codex.blacklight.client.camera.PrototypeChaseCamera.controlPitch(),
                    com.codex.blacklight.client.camera.PrototypeChaseCamera.controlYaw());
        Entity best=null;
        double score=Double.POSITIVE_INFINITY;
        var nearby=mc.level.getEntities(p,p.getBoundingBox().inflate(9,6,9),
                e->e instanceof MilitaryVehicle || e instanceof BlackwatchHelicopter);
        for(var host:nearby){
            if(BoardingAccess.offer(p,host)==BoardingAccess.Offer.NONE)continue;
            Vec3 panel=BoardingReach.surface(p,host);
            if(panel==null)continue;
            double value=BoardingReach.score(view,panel.subtract(eye),host.position().add(0,1.4,0).subtract(eye));
            if(value<score){score=value;best=host;}
        }
        return best;
    }

    private static BoardingAccess.Offer offer(Minecraft mc,net.minecraft.world.entity.Entity host){
        var p=mc.player;
        if(p.isShiftKeyDown())
            return BoardingAccess.Offer.NONE;
        var option=BoardingAccess.offer(p,host);
        if(option==BoardingAccess.Offer.DRIVER)
            return BoardingAccess.emptyReach(p,host)?option:BoardingAccess.Offer.NONE;
        if(option!=BoardingAccess.Offer.GRIP)return BoardingAccess.Offer.NONE;
        var from=BoardingContact.local(host,p.position());
        long now=mc.level.getGameTime();
        VehicleBoarding action;
        if(host instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft){
            var pilot=craft.pilot();
            var member=pilot.occupant(from.x<=0?0:1);
            if(member==null)member=pilot.occupant(from.x<=0?1:0);
            if(member==null)return BoardingAccess.Offer.NONE;
            action=VehicleBoarding.air(p.getUUID(),member.getUUID(),from,now,pilot.slot(member.getUUID())==1);
        }else{
            var ground=(com.codex.blacklight.entity.MilitaryVehicle)host;
            var driver=ground.getPassengers().stream().filter(e->"driver".equals(ground.seatOf(e.getUUID())))
                    .findFirst().orElse(null);
            if(driver==null)return BoardingAccess.Offer.NONE;
            switch(ground.chassisId()){
                case "truck","apc","tank" -> action=VehicleBoarding.ground(p.getUUID(),driver.getUUID(),
                        ground.chassisId(),from,Vec3.ZERO,ground.turretYaw(),now).awaitTakeover();
                default -> {return BoardingAccess.Offer.NONE;}
            }
        }
        return BoardingContact.reachable(p,host,action)?option:BoardingAccess.Offer.NONE;
    }

    /** Grab and ordinary use are independent, including when rebound. */
    public static boolean grab(Minecraft mc) {
        if(mc.gameMode==null||mc.player==null)return false;
        var host=aimed(mc);
        if(host==null)return false;
        // The crew list and the seat map can arrive in different packets. Use the
        // live server decision even if the local hint is still waiting for the seat map.
        if(mc.player.getMainHandItem().isEmpty()&&!mc.player.isShiftKeyDown())
            PacketDistributor.sendToServer(com.codex.blacklight.network.VehicleBoardingPayload.mount(host.getUUID()));
        return true;
    }

    private static void invite(Minecraft mc,GuiGraphics g) {
        if(mc.options.hideGui||mc.player==null)return;
        var item=mc.player.getMainHandItem();
        if(!item.isEmpty()&&!item.is(com.codex.blacklight.registry.ModItems.SURVIVAL_MANUAL.get()))return;
        // Sample once per client tick for the hint. A real E press always repicks.
        if(hintActor!=mc.player || hintTick!=mc.player.tickCount){
            hintActor=mc.player;hintTick=mc.player.tickCount;
            hintHost=aimed(mc);
            hintOffer=hintHost==null?BoardingAccess.Offer.NONE:offer(mc,hintHost);
        }
        var host=hintHost;
        if(host==null || host.isRemoved() || host.level()!=mc.level)return;
        var offer=hintOffer;
        if(offer==BoardingAccess.Offer.NONE)return;
        var grab=com.codex.blacklight.client.ClientClawEvents.grabBinding();
        var key=grab.isUnbound()?Component.translatable("tutorial.blacklight.unbound"):grab.getTranslatedKeyMessage();
        boolean tank=host instanceof com.codex.blacklight.entity.MilitaryVehicle vehicle&&"tank".equals(vehicle.chassisId());
        String prompt=offer==BoardingAccess.Offer.DRIVER?"driver":tank?"tank":"invite";
        var text=item.isEmpty()?Component.translatable("hud.blacklight.board."+prompt,key)
                :Component.translatable("hud.blacklight.board.empty");
        int x = g.guiWidth() / 2, y = g.guiHeight() / 2 + 29;
        int width=mc.font.width(text),limit=Math.max(1,g.guiWidth()-28);
        if(width<=limit){
            int half=width/2+6;
            g.fill(x-half,y-3,x+half,y+12,0xbd0b1016);
            g.drawCenteredString(mc.font,text,x,y,0xffffcf80);
        }else{
            var rows=mc.font.split(text,limit);
            int step=mc.font.lineHeight+2;
            y=Math.max(g.guiHeight()/2+9,Math.min(y,g.guiHeight()-75-rows.size()*step));
            g.fill(8,y-3,g.guiWidth()-8,y+rows.size()*step+1,0xbd0b1016);
            for(int i=0;i<rows.size();i++){
                var row=rows.get(i);
                g.drawString(mc.font,row,x-mc.font.width(row)/2,y+i*step,0xffffcf80,true);
            }
        }
    }

    public static boolean hud(GuiGraphics g){
        var mc=Minecraft.getInstance();
        if(!BoardingPose.attacking(mc.player)) {
            invite(mc, g);
            return false;
        }
        if(mc.options.hideGui||mc.level==null)return true;
        var b=BoardingPose.action(mc.player);
        long now=mc.level.getGameTime();
        float t=b.tick(now);
        boolean waiting=b.awaitingTakeover(),ready=b.canTakeover(now);
        // Keep tank resistance implicit. No generic takeover timer, stroke
        // prompt, percentage or progress marks during any part of the climb.
        if(b.tank()){
            if(waiting||b.pulling(now))VehicleHudPanels.hatch(g,mc.font,mc.options.keyUse,t>=b.approach());
            return true;
        }
        var stage=b.stage(t);
        var cue=b.window(t);
        int accent=cue==Stroke.NONE?0xffe7ddd2:0xffffbd52;
        String key=stage.name().toLowerCase(java.util.Locale.ROOT);
        var label=Component.translatable("hud.blacklight.board."+key);
        var hotkey=cue==Stroke.NONE?mc.options.keyShift:mc.options.keyAttack;
        var message=Component.translatable("hud.blacklight.board."+(cue==Stroke.NONE?"leave":"press"),hotkey.getTranslatedKeyMessage());
        if(waiting){
            var use=mc.options.keyUse;
            var bind=use.isUnbound()?Component.translatable("tutorial.blacklight.unbound"):use.getTranslatedKeyMessage();
            if(ready){
                int left=(int)Math.max(0,b.began()+b.catchAt()+VehicleBoarding.GRIP_TIMEOUT-now);
                label=Component.translatable("hud.blacklight.board.steady",(left+19)/20);
                accent=0xff90f4c4;
            }else label=Component.translatable("hud.blacklight.board.catch");
            String prompt=!ready?"after_grab":com.codex.blacklight.client.SkillBindings.down(use)?"repress":"takeover";
            message=Component.translatable("hud.blacklight.board."+prompt,bind);
        }
        Component leap=null;
        if(waiting||b.canLeap(t)&&cue==Stroke.NONE){
            if(!waiting)message=Component.empty();
            leap=Component.translatable("hud.blacklight.board.jump",mc.options.keyJump.getTranslatedKeyMessage(),
                    mc.options.keyShift.getTranslatedKeyMessage());
        }
        if(b.departing())message=Component.empty();
        float progress=b.departing()?b.leapPhase(t):t/b.complete();
        if(waiting)progress=ready?Mth.clamp(1-(now-b.began()-b.catchAt())/(float)VehicleBoarding.GRIP_TIMEOUT,0,1):t/b.catchAt();
        VehicleHudPanels.boarding(g,mc.font,b,progress,label,message,leap,accent);
        return true;
    }
}
