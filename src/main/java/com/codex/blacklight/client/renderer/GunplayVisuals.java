package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ShaderPackCompat;

import com.codex.blacklight.firearms.GunplayEffects;
import com.codex.blacklight.firearms.HelicopterCannonTrace;
import com.codex.blacklight.network.GunplayFeedbackPayload;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import java.util.*;

/** Bounded local geometry from server receipts; no damage, collision or client-to-server messages. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class GunplayVisuals {
    private record Effect(GunplayFeedbackPayload data,double at,float yaw,ThermalCloud heat,Vec3 origin,Vec3 end){}
    private static final ArrayDeque<Effect> ACTIVE=new ArrayDeque<>();
    private record Muzzle(int weapon,Vec3 position,long tick){}
    private static final Map<com.codex.blacklight.entity.MilitarySoldier,Muzzle> MILITARY_MUZZLES=new WeakHashMap<>();
    private static final Map<com.codex.blacklight.entity.MilitaryVehicle,Map<Integer,Muzzle>> VEHICLE_MUZZLES=new WeakHashMap<>();
    public static void vehicleMuzzle(com.codex.blacklight.entity.MilitaryVehicle vehicle,com.codex.blacklight.firearms.WeaponDefinition weapon,Vec3 position){
        if(vehicle.level()!=Minecraft.getInstance().level||!Double.isFinite(position.lengthSqr())||position.distanceToSqr(vehicle.position())>1024)return;
        int id=GunplayEffects.weapon(weapon);VEHICLE_MUZZLES.computeIfAbsent(vehicle,v->new HashMap<>()).put(id,new Muzzle(id,position,vehicle.level().getGameTime()));
    }
    /** The actual rendered weapon basis, after body, arm IK and model transforms. */
    public static void militaryMuzzle(com.codex.blacklight.entity.MilitarySoldier actor,com.codex.blacklight.firearms.WeaponDefinition weapon,Vec3 position){
        if(actor.level()!=Minecraft.getInstance().level||!Double.isFinite(position.lengthSqr())||position.distanceToSqr(actor.position())>25)return;
        MILITARY_MUZZLES.put(actor,new Muzzle(GunplayEffects.weapon(weapon),position,actor.level().getGameTime()));
    }
    private static ClientLevel world;
    private static Muzzle viewMuzzle;
    private static float worldScaleX,worldScaleY;

    /** The hand model may use a different FOV from the world. Keep its projected
     * barrel tip for two ticks at most, for the local machine gun only. */
    public static void machineGunMuzzle(PoseStack hand,Vec3 tip){
        var mc=Minecraft.getInstance();
        if(mc.level==null||mc.level!=world||mc.player==null||worldScaleX<=0||worldScaleY<=0)return;
        var v=hand.last().pose().transformPosition(new org.joml.Vector3f((float)tip.x,(float)tip.y,(float)tip.z));
        if(v.z>=-.05f)return;
        var projection=com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix();
        double x=v.x*projection.m00()/(-v.z*worldScaleX);
        double y=v.y*projection.m11()/(-v.z*worldScaleY);
        var camera=mc.gameRenderer.getMainCamera();
        var f=camera.getLookVector();var l=camera.getLeftVector();var u=camera.getUpVector();
        Vec3 ray=AutomaticTracer.barrelRay(new Vec3(f.x,f.y,f.z),new Vec3(l.x,l.y,l.z),new Vec3(u.x,u.y,u.z),x,y);
        viewMuzzle=ray==null?null:new Muzzle(2,camera.getPosition().add(ray),mc.player.tickCount);
    }
    private static Vec3 muzzleAtShot(Minecraft mc,GunplayFeedbackPayload p,Vec3 origin,Vec3 end){
        if(p.event()!=0||p.weapon()!=2||p.actor()!=mc.player.getId()||viewMuzzle==null||
                !mc.options.getCameraType().isFirstPerson()||mc.getCameraEntity()!=mc.player)return origin;
        long age=mc.player.tickCount-viewMuzzle.tick();
        var muzzle=viewMuzzle.position();
        if(age<0||age>2||muzzle.distanceToSqr(origin)>1.0||origin.distanceToSqr(end)<4)return origin;
        return muzzle;
    }
    private static long preparedAt=Long.MIN_VALUE;
    private static void primeLauncher(Minecraft mc){
        long tick=mc.level.getGameTime();
        if(mc.player==null||preparedAt==tick)return;
        preparedAt=tick;
        var main=mc.player.getMainHandItem().getItem();
        var off=mc.player.getOffhandItem().getItem();
        var gun=main instanceof com.codex.blacklight.firearms.FirearmItem first?first:
                off instanceof com.codex.blacklight.firearms.FirearmItem second?second:null;
        if(gun==null||gun.definition().kind()==com.codex.blacklight.firearms.WeaponDefinition.Kind.BULLET)return;
        if(com.codex.blacklight.config.GunplayClientConfig.EFFECT_LIMIT.get()<=0)return;
        if(tick%10==0)ArmorCloud.preload();
        if(gun.definition().kind()==com.codex.blacklight.firearms.WeaponDefinition.Kind.THERMOBARIC
                &&com.codex.blacklight.client.PresentationSettings.effects()>0)SpiderPainEffect.warmHeat();
    }
    private static long window=-1,received;
    private static int count, strikes;
    private static double kickAt=-1000,kickStrength;
    public static long received(){return received;}
    public static void accept(GunplayFeedbackPayload p){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null||!p.valid())return;
        if(world!=mc.level){ACTIVE.clear();world=mc.level;viewMuzzle=null;window=-1;kickAt=-1000;}
        var point=new Vec3(p.x(),p.y(),p.z());
        boolean own=p.actor()==mc.player.getId()||mc.player.getVehicle()!=null&&p.actor()==mc.player.getVehicle().getId();
        var end=new Vec3(p.endX(),p.endY(),p.endZ());
        if(!own&&!HelicopterCannonTrace.visibleFrom(mc.player.position(),point,end,116))return;
        long now=mc.level.getGameTime();if(window!=now){window=now;count=0;strikes=0;}
        if(p.event()==0 && p.weapon()==15 && mc.level.getEntity(p.actor()) instanceof com.codex.blacklight.entity.BlackwatchHelicopter helicopter)
            helicopter.mechanics().cannonShot();
        if(p.event()==0&&!own&&count++>=32)return;
        if(p.event()==0&&p.weapon()==6&&point.distanceToSqr(mc.player.position())<68*68
                &&com.codex.blacklight.client.PresentationSettings.effects()>0)SpiderPainEffect.warmHeat();
        boolean contact = p.event()==GunplayFeedbackPayload.HULL_STRIKE;
        var hull = contact ? mc.level.getEntity(p.actor()) : null;
        if (contact) {
            com.codex.blacklight.client.vehicle.HullKinetics.receive(hull,p,now);
            com.codex.blacklight.client.animation.StrikeResponse.plate(mc.level,p);
            com.codex.blacklight.client.camera.ContactCamera.plate(p);
            if (com.codex.blacklight.combat.HullImpact.byId(p.weapon()) == com.codex.blacklight.combat.HullImpact.HAMMER)
                com.codex.blacklight.client.animation.HammerPlatePose.hit(mc.level,p,now);
            if (strikes++ >= 12 && (int)(p.seed()>>>32)!=mc.player.getId()) return;
            if(strikes<=4 && point.distanceToSqr(mc.player.position())<42*42)
                HullStrikeVisuals.looseDust(mc.level,hull,p);
        }
        int limit=com.codex.blacklight.config.GunplayClientConfig.EFFECT_LIMIT.get();
        if(limit<=0)return;
        if(ACTIVE.size()>=limit){
            // Let the local strike survive concurrent tracers, without raising the global cap.
            var head=ACTIVE.peekFirst();
            if(head!=null && head.data().event()==GunplayFeedbackPayload.HULL_STRIKE
                    && (int)(head.data().seed()>>>32)==mc.player.getId()){
                var it=ACTIVE.iterator();
                while(it.hasNext()){
                    var e=it.next().data();
                    if(e.event()==0){it.remove();break;}
                }
            }
            var first=ACTIVE.size()>=limit?ACTIVE.peekFirst():null;
            if(first!=null&&first.heat()!=null){
                var it=ACTIVE.iterator();
                while(it.hasNext())if(it.next().heat()==null){it.remove();break;}
            }
            while(ACTIVE.size()>=limit)ACTIVE.removeFirst();
        }
        var heat=p.event()==1&&p.weapon()==6?new ThermalCloud(p):null;
        // Server time corrections after joining can skip, rewind or prematurely expire an effect.
        // Keep presentation on the local tick timeline. Hull simulation still uses world time above.
        ACTIVE.addLast(new Effect(p,mc.player.tickCount,hull==null?Float.NaN:hull.getYRot(),heat,muzzleAtShot(mc,p,point,end),end));received++;
        if(own&&p.event()==0&&!(mc.player.getVehicle() instanceof com.codex.blacklight.entity.MilitaryVehicle)){
            kickAt=mc.player.tickCount;kickStrength=BallisticVisuals.kick(p.weapon());
        }
    }
    @SubscribeEvent public static void unload(net.neoforged.neoforge.event.level.LevelEvent.Unload e){if(e.getLevel()==world){ACTIVE.clear();MILITARY_MUZZLES.clear();VEHICLE_MUZZLES.clear();viewMuzzle=null;world=null;kickAt=-1000;}}
    @SubscribeEvent public static void camera(ViewportEvent.ComputeCameraAngles e){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.level!=world||mc.player==null||mc.screen!=null||mc.isPaused()||!com.codex.blacklight.config.GunplayClientConfig.CAMERA_KICK.get()
                ||!mc.options.getCameraType().isFirstPerson())return;
        double age=(double)mc.player.tickCount+e.getPartialTick()-kickAt;
        if(age>=0&&age<6){
            float kick=(float)(Math.exp(-age*.76)*kickStrength);
            e.setPitch(e.getPitch()-kick);
        }
        double heat=0;
        for(var fx:ACTIVE)if(fx.heat()!=null)heat=Math.max(heat,fx.heat().cameraPulse(
                mc.gameRenderer.getMainCamera().getPosition(),(double)mc.player.tickCount+e.getPartialTick()-fx.at()));
        if(heat>0)e.setPitch(e.getPitch()-(float)heat);
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        if(!ShaderPackCompat.entityEffectPass(e))return;
        var mc=Minecraft.getInstance();if(mc.level==null||mc.level!=world){ACTIVE.clear();world=mc.level;preparedAt=Long.MIN_VALUE;return;}
        if(mc.player==null)return;
        worldScaleX=e.getProjectionMatrix().m00();
        worldScaleY=e.getProjectionMatrix().m11();
        primeLauncher(mc);
        double now=(double)mc.player.tickCount+e.getPartialTick().getGameTimeDeltaPartialTick(false);ACTIVE.removeIf(f->now<f.at||now-f.at>(f.data.event()==GunplayFeedbackPayload.HULL_STRIKE?HullStrikeVisuals.LIFE:f.data.event()==1?(f.heat()!=null?40:f.data.weapon()==13?60:f.data.weapon()==7?36:f.data.weapon()==5?31:f.data.weapon()==14?20:24):f.data.weapon()==15?30:24));
        if(ACTIVE.isEmpty())return;
        var pose=e.getPoseStack();var camera=e.getCamera().getPosition();var buffers=ShaderPackCompat.buffers();var type=RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);var out=buffers.getBuffer(type);
        pose.pushPose();
        try(var effects=ShaderQuads.beginSpray(out)){
            pose.translate(-camera.x,-camera.y,-camera.z);
            for(var fx:ACTIVE){var p=fx.data;double age=now-fx.at;Vec3 start=fx.origin,end=fx.end;
                if(p.event()!=1&&!HelicopterCannonTrace.visibleFrom(camera,start,end,120))continue;
                if(p.event()==1&&start.distanceToSqr(camera)>300*300)continue;
                if (p.event() == GunplayFeedbackPayload.HULL_STRIKE) {
                    HullStrikeVisuals.draw(pose, out, mc.level, p, start, end, camera, age, fx.yaw, (float)(now - mc.player.tickCount));
                    continue;
                }
                if(p.event()==1){
                    if(fx.heat()!=null)fx.heat().pressure(pose,out,camera,age,com.codex.blacklight.client.PresentationSettings.effects()>0);
                    else explosion(pose,out,end,p,age);
                    continue;
                }
                if(p.event()==2){if(age<10)impact(pose,out,end,p,age);continue;}
                if(mc.level.getEntity(p.actor()) instanceof com.codex.blacklight.entity.MilitarySoldier soldier){
                    var muzzle=MILITARY_MUZZLES.get(soldier);
                    if(muzzle!=null&&muzzle.weapon()==p.weapon()&&mc.level.getGameTime()>=muzzle.tick()&&mc.level.getGameTime()-muzzle.tick()<=1)start=muzzle.position();
                }
                if(mc.level.getEntity(p.actor()) instanceof com.codex.blacklight.entity.MilitaryVehicle vehicle){
                    var mounts=VEHICLE_MUZZLES.get(vehicle);var muzzle=mounts==null?null:mounts.get(p.weapon());
                    if(muzzle!=null&&mc.level.getGameTime()-muzzle.tick()<=1)start=muzzle.position();
                }
                var axis=end.subtract(start).normalize();if(axis.lengthSqr()<.01)axis=new Vec3(0,0,1);
                boolean local=mc.player!=null&&p.actor()==mc.player.getId()&&mc.options.getCameraType().isFirstPerson();
                if(p.weapon()>=8&&p.weapon()<=12){
                    var released=fx.origin;
                    ArmorBlast.muzzle(pose,out,start,released,end.subtract(released).normalize(),p.weapon(),
                            age,p.seed(),camera.distanceToSqr(released)<56*56);
                }else if(age<1.9&&!local&&camera.distanceToSqr(start)<96*96)
                    BallisticVisuals.flash(pose,out,start,axis,p.weapon(),age/1.9,p.seed(),false);
                if(GunplayEffects.bullet(p.weapon())){
                    // The flash follows the rendered barrel. Keep the burst on its
                    // fired ray as the player strafes or the turret slews.
                    boolean automatic=AutomaticTracer.applies(p.weapon());
                    if(com.codex.blacklight.config.GunplayClientConfig.TRACERS.get()){
                        if(automatic)AutomaticTracer.draw(pose,out,fx.origin,end,p.weapon(),age,camera,local);
                        else BallisticVisuals.tracer(pose,out,start,end,axis,p.weapon(),age,camera);
                    }
                    if(p.weapon()!=15&&camera.distanceToSqr(start)<28*28&&com.codex.blacklight.config.GunplayClientConfig.CASINGS.get())
                        casing(pose,out,start,axis,p.seed(),age);
                    double impactAge=age-BallisticVisuals.flightTime(p.weapon(),(automatic?fx.origin:start).distanceTo(end));
                    if(p.impact()>0&&impactAge>=0&&impactAge<10)impact(pose,out,end,p,impactAge);
                }
            }
        }finally{pose.popPose();buffers.endBatch(type);}
        // Keep the atlas separate from the packed white-geometry batch.
        // Only bind a second texture for a visible, active shell or muzzle.
        if(com.codex.blacklight.client.PresentationSettings.effects()<=0)return;
        ArmorCloud gas=null;
        for(var fx:ACTIVE){
            var p=fx.data;
            double age=now-fx.at;
            if(age<0||p.event()>1||p.event()==0&&age>=14)continue;
            if(p.event()==0&&GunplayEffects.bullet(p.weapon())){
                if(p.impact()==0)continue;
                Vec3 hit=fx.end;
                double impact=age-BallisticVisuals.flightTime(p.weapon(),hit.distanceTo(fx.origin));
                double distance=hit.distanceTo(camera);
                if(impact>=0&&impact<6&&distance<=270){
                    if(gas==null)gas=new ArmorCloud(pose,buffers);
                    double t=impact/6,scale=(p.weapon()==15?1.7:p.weapon()==2||p.weapon()==12?1.17:.9)*(1+Math.min(1.6,distance*.014));
                    var at=hit.subtract(camera).add(0,.06+t*.24,0);
                    if(p.impact()!=2&&impact<2)gas.sprite(at,scale*1.14,.83,0,29,0xffe3ae,.87*(1-impact/2),false);
                    gas.sprite(at,scale*(.3+.64*t),.65+t*.42,(p.seed()&7)+t*.8,30,
                            p.impact()==2?0xa0282a:p.impact()==3?0xffb350:0xf7ecdb,(1-t)*.89,false);
                }
                continue;
            }
            if(p.event()==0&&(p.weapon()<8||p.weapon()>11))continue;
            var start=new Vec3(p.x(),p.y(),p.z());
            var end=new Vec3(p.endX(),p.endY(),p.endZ());
            if(p.event()==1){
                if(end.distanceToSqr(camera)>300*300)continue;
                var normal=new Vec3(p.nx(),p.ny(),p.nz()).normalize();
                if(normal.lengthSqr()<.01)normal=new Vec3(0,1,0);
                if(gas==null)gas=new ArmorCloud(pose,buffers);
                if(fx.heat()!=null)fx.heat().gas(gas,camera,age);
                else BallisticVisuals.detonation(gas,end.subtract(camera),normal,p,age);
            }else if(start.distanceToSqr(camera)<56*56){
                if(gas==null)gas=new ArmorCloud(pose,buffers);
                gas.muzzle(start.subtract(camera),end.subtract(start).normalize(),p.weapon(),age,p.seed());
            }
        }
        if(gas!=null)buffers.endBatch(ArmorCloud.pass());
    }
    private static void casing(PoseStack pose,VertexConsumer out,Vec3 start,Vec3 axis,long seed,double age){
        var right=axis.cross(new Vec3(0,1,0)).normalize();double t=age/20;
        double scale=.68+(seed&3)*.04;
        var p=start.subtract(axis.scale(.25)).add(right.scale(.13+t*(1.38+(seed&3)*.12))).add(0,.033+t*1.05-t*t*3.65,0);
        if(t>.78)return;
        double roll=(seed&255)+age*1.26;
        var spin=axis.scale(Math.cos(roll)).add(right.scale(Math.sin(roll)*.74)).add(0,Math.sin(roll)*.65,0);
        var tail=p.subtract(spin.scale(.036*scale));
        var nose=p.add(spin.scale(.031*scale));
        double fade=Math.min(1,(.78-t)*6);
        GunplayGeometry.rod(pose,out,tail,nose,.011*scale,.009*scale,GunplayGeometry.alpha(0xd7a049,fade),0x00c000a0);
        GunplayGeometry.rod(pose,out,tail,tail.add(spin.scale(.008*scale)),.013*scale,.013*scale,
                GunplayGeometry.alpha(0xffdf91,fade),0x00e000b0);
    }
    private static void impact(PoseStack pose,VertexConsumer out,Vec3 end,GunplayFeedbackPayload p,double age){
        var n=new Vec3(p.nx(),p.ny(),p.nz()).normalize();if(n.lengthSqr()<.01)n=new Vec3(0,1,0);
        var u=n.cross(new Vec3(0,1,0));if(u.lengthSqr()<.01)u=new Vec3(1,0,0);u=u.normalize();var v=n.cross(u);double t=age/20;
        boolean hotMetal=p.impact()==3 && ShaderPackCompat.active();
        int rgb=p.impact()==2?0x872b34:p.impact()==3?0xffd490:0xa19b8c;
        double force=p.impact()==3?Math.clamp(p.size(),.5,3):1;
        if(p.event()==0){
            double bore=p.weapon()==15?2.0:p.weapon()==2||p.weapon()==12?1.3:p.weapon()==1?.98:1.19;
            double distance=end.distanceTo(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
            force*=bore*(1+Math.min(1.4,distance/90.0));
            if(age<1.75){
                double core=(1-age/1.75)*force*.17;
                GunplayGeometry.box(pose,out,end.add(n.scale(.035)),core,core,core,
                        GunplayGeometry.alpha(p.impact()==2?0xbd4941:0xffe6ab,.82),LightTexture.FULL_BRIGHT);
            }
        }
        for(int i=0;i<(p.impact()==3?6+(int)(force*4):p.weapon()==15?12:6);i++){
            double a=i*2.399+(p.seed()&15),speed=(.55+i*.12)*force;var d=u.scale(Math.cos(a)*speed).add(v.scale(Math.sin(a)*speed)).add(n.scale(.8*force));
            var head=end.add(n.scale(.025)).add(d.scale(t)).add(0,-t*t*1.8,0);
            if(p.impact()==3){
                int spark=hotMetal&&i%3!=0?(i%2==0?0xff731b:0xe04e0a):rgb;
                GunplayGeometry.rod(pose,out,head.subtract(d.scale(hotMetal?.103:.084)),head,
                        (hotMetal?.026:.019)*force,0,GunplayGeometry.alpha(spark,1-age/10),LightTexture.FULL_BRIGHT);
            }
            else GunplayGeometry.box(pose,out,head,.059*force,.043*force,.047*force,GunplayGeometry.alpha(rgb,1-age/10),0x00b000b0);
        }
        if(p.impact()==3&&age<2){double flash=(1-age/2)*.09*force;
            GunplayGeometry.rod(pose,out,end.add(n.scale(.025)),end.add(n.scale(.10*force)),flash,0,GunplayGeometry.alpha(0xffeed0,1-age/2),LightTexture.FULL_BRIGHT);}
        // Heavy hull contacts shed short-lived visual chips; bullets retain their small spark response.
        if(p.event()==2&&p.impact()==3&&p.weapon()==10&&force>1){
            for(int i=0;i<6;i++){
                double angle=i*2.399+(p.seed()&15),fade=Math.max(0,1-age/10);
                var velocity=n.scale(1.2*force).add(u.scale(Math.cos(angle)*force)).add(v.scale(Math.sin(angle)*force)).add(0,.6,0);
                var at=end.add(n.scale(.04)).add(velocity.scale(t)).add(0,-t*t*3,0);
                double size=(.018+.009*(i%3))*Math.min(force,2);
                GunplayGeometry.box(pose,out,at,size,size*.45,size*.75,GunplayGeometry.alpha(i%2==0?0x777b79:0x333b39,fade),0x00b000b0);
            }
        }
    }
    private static void explosion(PoseStack pose,VertexConsumer out,Vec3 at,GunplayFeedbackPayload p,double age){
        var normal=new Vec3(p.nx(),p.ny(),p.nz()).normalize();
        if(normal.lengthSqr()<.01)normal=new Vec3(0,1,0);
        boolean close=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(at)<60*60;
        BallisticVisuals.fragments(pose,out,at,normal,p.weapon(),age,p.seed(),close);
        if(p.weapon()!=13&&p.weapon()!=14)return;
        boolean rapid=p.weapon()==14;
        if(rapid?age>=9&&age<12:age<7){
            double head=rapid?2+4*Math.min(1,age-9):hellfireFront(age);
            double fade=rapid?(12-age)/3:1-age/7;
            for(int i=0;i<16;i++){
                var radial=new Vec3(Math.cos(i*Math.PI/8),0,Math.sin(i*Math.PI/8));
                GunplayGeometry.rod(pose,out,at.add(radial.scale(head*.73)).add(0,.07,0),
                        at.add(radial.scale(head)).add(0,.07,0),.044,.009,GunplayGeometry.alpha(0xffd8af,fade),LightTexture.FULL_BRIGHT);
            }
        }
    }
    /** Source Hit radius knots; cosmetics interpolate between the authored boundaries. */
    private static double hellfireFront(double age){
        if(age<2.0/3)return 1+3*Math.max(0,age)/(2.0/3);
        if(age<2)return 4+3*(age-2.0/3)/(4.0/3);
        return 7+2*Math.min(1,(age-2)/2);
    }
    private GunplayVisuals(){}
}
