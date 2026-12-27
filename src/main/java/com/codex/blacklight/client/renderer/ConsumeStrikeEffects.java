package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ShaderPackCompat;
import com.codex.blacklight.client.camera.CameraCompatibility;
import com.codex.blacklight.client.camera.HydraCinematicCamera;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.ConsumeGroundSurface;
import com.codex.blacklight.combat.ConsumeWound;
import com.codex.blacklight.combat.FleshStrike;
import com.codex.blacklight.combat.PlayerHitEffects;
import com.codex.blacklight.config.PassiveHudConfig;
import com.codex.blacklight.infection.InfectedAttackStyle;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** One world-space emitter per accepted contact. Landing dust belongs to the touched block. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class ConsumeStrikeEffects {
    private record Burst(Vec3 point, Vec3 axis, SprayEmitterPath path, FleshStrike strike, float size,
                         boolean rupture, boolean metal, long seed, double born) {}
    private record Ground(Vec3 point, int color, float size, long seed, double born, int victim, long scene) {}
    private static final List<Burst> bursts=new ArrayList<>();
    private static final List<Ground> landings=new ArrayList<>();
    private static ClientLevel level;
    private static int kickOwner=-1;
    private static double kickTime, kickPitch, kickRoll, kickYaw;

    private ConsumeStrikeEffects() {}
    public static void clearClientState() { world(null); }
    private static void world(ClientLevel current) {
        if(current!=level){level=current;bursts.clear();landings.clear();kickOwner=-1;}
    }
    private static double now(ClientLevel level) {
        return (double)level.getGameTime()+Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
    }
    private static long seed(int victim,long started,int ordinal) {
        return started*1000003L+victim*179L+ordinal*31L;
    }
    public static boolean landing(ClientLevel current,Vec3 at,int victim,long started) {
        world(current);
        return ground(at,ConsumeGroundSurface.Load.BODY,victim,started,seed(victim,started,-2),null);
    }
    private static boolean ground(Vec3 at,ConsumeGroundSurface.Load load,int victim,long scene,long seed,Vec3 support) {
        double time=now(level);
        for(var other:landings){
            if(other.victim==victim&&other.scene==scene&&time-other.born>=0&&time-other.born<1.35
                    &&other.point.distanceToSqr(at)<.66)return false;
        }
        var surface=ConsumeGroundSurface.sample(level,at,load);
        if(surface==null)return false;
        at=surface.contact();
        var source=surface.tiles().get(0);var pos=source.pos();var state=source.state();
        TerrainRipple.consume(level,surface,load,seed,time,support);
        float size=load==ConsumeGroundSurface.Load.BODY?.88F:load==ConsumeGroundSurface.Load.MAUL?1.44F:1.22F;
        int color=state.getMapColor(level,pos).col;
        if(color==0)color=0x8b8176;
        if(landings.size()>=32)landings.remove(0);
        landings.add(new Ground(at,color,size,seed,time,victim,scene));
        var debris=new BlockParticleOption(ParticleTypes.BLOCK,state);
        var random=net.minecraft.util.RandomSource.create(seed);
        for(int i=0;i<(load==ConsumeGroundSurface.Load.BODY?6:load==ConsumeGroundSurface.Load.MAUL?15:11);i++){
            double angle=random.nextDouble()*Math.PI*2, speed=(.035+.09*random.nextDouble())*size;
            level.addParticle(debris,at.x,at.y+.045,at.z,Math.cos(angle)*speed,.04+random.nextDouble()*.09,Math.sin(angle)*speed);
        }
        return true;
    }
    static ConsumePresentation.FloorBeat hit(ClientLevel current,LivingEntity victim,ConsumeVisual scene,int ordinal,String cue,
                    Vec3 point,boolean head,boolean intercepted) {
        world(current);
        var owner=current.getEntity(scene.consumerId());
        if(!(owner instanceof LivingEntity actor) || victim.isInvisible())return null;
        Vec3 floorContact=null;
        var wound=ConsumeWound.forCue(cue);
        var front=Vec3.directionFromRotation(0,scene.facing());
        var side=new Vec3(-front.z,0,front.x);
        double hand=(ordinal%2==0?1:-1);
        Vec3 axis=switch(cue) {
            case "blade_split","claw_shear","mount_blade","mount_claw","beat_hook","throat_rip" -> side.scale(hand).add(front.scale(.36)).add(0,.24,0);
            case "hook_rend","lash_recoil","arm_wrench","heart_grab","mount_cable","hunter_rend" -> front.scale(-.82).add(side.scale(.52)).add(0,.39,0);
            case "knee_bump","mount_heave" -> front.scale(.48).add(0,1,0);
            case "heel_stamp","head_drop","hammer_press","beat_crush","mount_maul" -> side.scale(hand*.65).add(front.scale(.32)).add(0,.36,0);
            default -> front.add(side.scale(.34*hand)).add(0,.19,0);
        };
        boolean paired = scene.stage()==ConsumeVisual.HUNTER_CONSUME
                && !(victim instanceof net.minecraft.world.entity.player.Player)
                && com.codex.blacklight.combat.HeavyConsume.braced(victim);
        if (paired) {
            // Keep the spray in the direction of the second load, including
            // when a shared sound cue is used for very different actions.
            axis = switch (scene.heavyMove()) {
                case CRUSH -> ordinal == 0 ? front.scale(.48).add(0,.83,0)
                        : side.scale(hand*.68).add(front.scale(.38)).add(0,.18,0);
                case KNEE -> front.scale(.59).add(0,ordinal==0?.18:.89,0);
                case VAULT, PRESS -> side.scale(hand*.84).add(front.scale(.22)).add(0,.21,0);
                case LASH, FLURRY, BIND -> front.scale(ordinal==0?.62:-.88).add(side.scale(.32*hand)).add(0,.28,0);
                case ORIGINAL, RAKE -> side.scale(hand).add(0,ordinal==0?.31:-.32,0);
            };
        }
        var viewer = Minecraft.getInstance();
        boolean nearGrip = scene.stage()==ConsumeVisual.HUNTER_CONSUME && viewer.getCameraEntity()==actor
                && viewer.options.getCameraType().isFirstPerson();
        if (nearGrip) axis = side.scale(hand).add(front.scale(.45)).add(0, .2, 0);
        axis=axis.normalize();
        boolean headBurst=head && (wound==ConsumeWound.HEAD_CRUSH || wound==ConsumeWound.FINISHING_CRUSH);
        boolean metal=PlayerHitEffects.metalAt(victim,point);
        long random=seed(victim.getId(),scene.started(),ordinal);
        boolean quietGrip=(wound==ConsumeWound.COMPRESSION && !cue.equals("hunter_jaw")) || cue.equals("neck_snap");
        boolean mounted=com.codex.blacklight.combat.ConsumeSequence.mountedStage(scene.stage());
        if(!quietGrip){
            FleshStrike strike=switch(wound) {
                case CUT -> cue.contains("claw")?FleshStrike.CLAW:FleshStrike.EDGE;
                case LACERATION -> FleshStrike.LASH;
                case HEAD_CRUSH,FINISHING_CRUSH -> headBurst||mounted?FleshStrike.HAMMER:FleshStrike.FIST;
                case PUNCTURE -> FleshStrike.QUILL;
                default -> cue.equals("hunter_jaw")?FleshStrike.CLAW:FleshStrike.FIST;
            };
            if (paired) strike = switch (scene.heavyMove()) {
                case RAKE -> FleshStrike.CLAW;
                case ORIGINAL -> FleshStrike.EDGE;
                case LASH, FLURRY, BIND -> FleshStrike.LASH;
                case CRUSH -> FleshStrike.HAMMER;
                case PRESS, VAULT, KNEE -> FleshStrike.FIST;
            };
            float size=intercepted?.58F:headBurst?1.48F:wound==ConsumeWound.JAB?.63F:
                    wound==ConsumeWound.LACERATION?1.24F:.95F;
            size*=net.minecraft.util.Mth.clamp((float)Math.sqrt(Math.max(.6,victim.getBbWidth())),.9F,1.85F);
            if (nearGrip) size *= .52F;
            else if(mounted && ordinal>=2)size*=1.22F;
            if(bursts.size()>=64)bursts.remove(0);
            bursts.add(new Burst(point,axis,new SprayEmitterPath(point,axis,false),strike,size,headBurst||mounted,metal,random,now(current)));
            if(!nearGrip && ((mounted&&ordinal>=1)||headBurst)){
                Vec3 crossAxis=axis.scale(-.55).add(side.scale(-hand*.45)).add(0,.68,0).normalize();
                if(bursts.size()>=64)bursts.remove(0);
                bursts.add(new Burst(point,crossAxis,new SprayEmitterPath(point,crossAxis,false),
                        mounted?FleshStrike.HAMMER:FleshStrike.CLAW,size*.85F,true,metal,random+13L,now(current)));
            }
        }
        // Ground shockwave on slam/stomp/crush and heavy mounted impacts.
        boolean heavyGround=cue.equals("heel_stamp")||cue.equals("beat_crush")||cue.equals("head_drop")||cue.equals("hammer_press")
                ||cue.equals("mount_maul")||cue.equals("mount_heave")||cue.equals("mount_fist")||cue.equals("mount_blade")
                ||cue.equals("mount_claw")||cue.equals("hunter_rend");
        boolean maul=cue.equals("head_drop")||cue.equals("hammer_press")||cue.equals("mount_maul")||cue.equals("mount_heave")||cue.equals("hunter_rend");
        if (paired) {
            heavyGround = HeavySeparation.floorImpact(scene.heavyMove(),ordinal);
            maul = scene.heavyMove() == com.codex.blacklight.combat.HeavyConsumeMove.CRUSH;
        }
        if(heavyGround){
            Vec3 probeOrigin=mounted?victim.position().add(0,.35,0):point.add(0,.045,0);
            if (paired) probeOrigin = new Vec3(point.x,victim.getY()+.35,point.z);
            double reach=mounted?1.15:Math.min(.45,Math.max(.21,victim.getBbWidth()*.52+.06));
            var floor=current.clip(new ClipContext(probeOrigin,probeOrigin.add(0,-reach,0),
                    ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,victim));
            if(floor.getType()==HitResult.Type.BLOCK && floor.getDirection()==Direction.UP){
                var load=maul?ConsumeGroundSurface.Load.MAUL:ConsumeGroundSurface.Load.STAMP;
                var at=floor.getLocation();
                if(ground(at,load,victim.getId(),scene.started(),random,paired?actor.position():null)){
                    floorContact=at;
                }
            }
        }
        var mc=Minecraft.getInstance();
        if(mc.player==actor && mc.getCameraEntity()==actor){
            kickOwner=actor.getId();kickTime=now(current);
            double mountScale=mounted?(cue.equals("mount_maul")||cue.equals("mount_heave")||cue.equals("hunter_rend")||cue.equals("mount_blade")?1.65:1.38):1.0;
            if(mounted)mountScale*=ordinal==0?0.80:ordinal==1?1.0:1.22;
            kickPitch=(quietGrip?.32:headBurst?2.55:cue.equals("knee_bump")?-1.58:1.18)*mountScale;
            if (paired) kickPitch = switch (scene.heavyMove()) {
                case CRUSH -> ordinal==0 ? -1.24 : 2.03;
                case KNEE -> ordinal==0 ? .67 : -1.38;
                case PRESS, VAULT -> 1.19;
                case BIND, FLURRY, LASH -> ordinal==0 ? .62 : -.83;
                case RAKE, ORIGINAL -> .72;
            };
            kickRoll=hand*(wound==ConsumeWound.CUT||wound==ConsumeWound.LACERATION?1.55:quietGrip?.18:.75)*mountScale;
            kickYaw=hand*(mounted?0.75:0.42)*mountScale;
        }
        return ConsumePresentation.floorBeat(floorContact,mounted,ordinal,maul);
    }
    @SubscribeEvent public static void camera(ViewportEvent.ComputeCameraAngles event){
        var mc=Minecraft.getInstance();
        if(mc.level!=level || level==null || mc.player==null || mc.player.getId()!=kickOwner ||
                event.getCamera().getEntity()!=mc.player ||
                CameraCompatibility.externalOwnsView() || HydraCinematicCamera.active() || !PassiveHudConfig.CINEMATIC_COMBAT.get())return;
        double age=(double)level.getGameTime()+event.getPartialTick()-kickTime;
        if(age<0 || age>=6.5)return;
        double viewScale=mc.options.getCameraType().isFirstPerson()?1.0:0.88;
        double envelope=Math.sin(Math.min(1,age/.55)*Math.PI*.5)*Math.exp(-age*.58)*(1.0+0.14*Math.sin(age*4.5))*mc.options.damageTiltStrength().get()*viewScale;
        event.setPitch(event.getPitch()+(float)(kickPitch*envelope));
        event.setRoll(event.getRoll()+(float)(kickRoll*envelope));
        event.setYaw(event.getYaw()+(float)(kickYaw*envelope));
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=ShaderPackCompat.effectStage()||ShaderPackCompat.shadowPass()||VisionPowerRenderer.drawingSilhouettes())return;
        world(Minecraft.getInstance().level);
        if(level==null || (bursts.isEmpty()&&landings.isEmpty()))return;
        double time=(double)level.getGameTime()+event.getPartialTick().getGameTimeDeltaPartialTick(false);
        bursts.removeIf(b->time-b.born()>14);
        landings.removeIf(g->time-g.born()>20);
        var camera=event.getCamera().getPosition();
        var pose=event.getPoseStack();pose.pushPose();
        try{
            pose.translate(-camera.x,-camera.y,-camera.z);
            var buffers=ShaderPackCompat.buffers();var type=ImpactSprayMaterial.contact();var out=buffers.getBuffer(type);
            try(var spray=ShaderQuads.beginSpray(out)){
                for(var b:bursts){
                    double age=time-b.born();
                    if(age<0 || camera.distanceToSqr(b.point())>40*40)continue;
                    double distance=camera.distanceTo(b.point());
                    float visibleSize=(float)(b.size()*ConsumePresentation.lens(distance));
                    int light=LevelRenderer.getLightColor(level,BlockPos.containing(b.point()));
                    if(b.metal())ImpactSpray.sparks(pose,out,b.point(),b.axis(),camera,age,visibleSize,b.seed(),light);
                    else {
                        ImpactSpray.flesh(pose,out,b.path(),camera,b.rupture()?InfectedAttackStyle.BURST:InfectedAttackStyle.TEAR,
                                b.strike(),false,false,age,visibleSize,b.seed(),false,light);
                        if(b.rupture()&&distance>.6&&distance<24)ImpactSpray.flesh(pose,out,b.point().add(0,-.075,0),b.axis().scale(-.6).add(0,.62,0),camera,
                                InfectedAttackStyle.PIERCE,age-.76,visibleSize*.72F,b.seed()+17,true,light);
                    }
                }
                for(var g:landings){
                    if(camera.distanceToSqr(g.point())<=40*40)ImpactSpray.groundDust(pose,out,camera,g.point(),time-g.born(),
                            g.color(),g.size(),g.seed(),LevelRenderer.getLightColor(level,BlockPos.containing(g.point().add(0,.06,0))));
                }
            }
            buffers.endBatch(type);
        }finally{pose.popPose();}
    }
}
