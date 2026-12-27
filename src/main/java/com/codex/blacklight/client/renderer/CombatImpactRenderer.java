package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ShaderPackCompat;

import com.codex.blacklight.network.CombatImpactPayload;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import java.util.*;
import java.util.function.Predicate;

/** Ground cracks retain their terrain presentation; body contacts use directional spray. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class CombatImpactRenderer {
    private record Crack(Vec3 a,Vec3 b,Vec3 side,double from,double to,GroundPulse.Footing footing){}
    private record Burst(ClientLevel level,CombatImpactPayload event,double started,double speed,List<Crack> cracks){}
    private static final List<Burst> BURSTS=new ArrayList<>();
    public static void clearClientState(){
        BURSTS.clear();
        com.codex.blacklight.client.audio.DiveDebrisAudio.clear();
    }
    public static void accept(CombatImpactPayload p){
        var level=Minecraft.getInstance().level;if(level!=null)acceptAt(p,level.getGameTime());
    }
    public static void acceptAt(CombatImpactPayload p,double started){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null||!Double.isFinite(started)||!Double.isFinite(p.x()+p.y()+p.z()))return;
        var center=new Vec3(p.x(),p.y()+.016,p.z());var cracks=new ArrayList<Crack>();
        double range=mc.gameRenderer.getMainCamera().getPosition().distanceTo(center);
        if(p.ground()&&range>64+p.radius()*1.2)return;
        float detail=com.codex.blacklight.client.PresentationSettings.effects();
        if(p.ground()&&!p.slash()){
            // A dive has server-side material foley from the original surface.
            // Sampling here would play whatever is at the bottom of the new crater.
            if(p.diveWave())com.codex.blacklight.client.audio.DiveDebrisAudio.landed(mc.level,p);
            else if(p.movementImpulse())com.codex.blacklight.client.audio.MovementAudio.ground(p.x(),p.y(),p.z(),p.radius());
            if(CityImpactVisuals.accept(p,started)||detail<=0)return;
        }
        int rays=Math.max(2,Math.round((range>28?6:13)*detail));
        float strength=p.dx()>0?p.dx():(float)Math.max(.12,Math.min(.5,p.radius()/7.0));
        double rotation=(Double.hashCode(p.x())^Double.hashCode(p.z())^(long)started)*.137;
        boolean dive=p.diveWave();
        if(p.ground()&&!p.slash())for(int ray=0;ray<rays;ray++){
            Vec3 prior=center;double priorLength=0,angle=rotation+ray*Math.PI*2/rays;
            for(int step=1;step<=4;step++){
                double length=p.radius()*step/4.0*(.72+.18*Math.sin(ray*4.7));double a=angle+Math.sin(ray*7+step*4.1)*.13;
                var at=center.add(Math.cos(a)*length,0,Math.sin(a)*length);
                if(!mc.level.hasChunkAt(net.minecraft.core.BlockPos.containing(at)))break;
                var surface=mc.level.clip(new ClipContext(at.add(0,.22,0),at.add(0,-.25,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));
                if(surface.getType()!=HitResult.Type.BLOCK||surface.getDirection()!=net.minecraft.core.Direction.UP)break;
                var next=surface.getLocation().add(0,.018,0);
                var along=next.subtract(prior);
                var side=new Vec3(-along.z,0,along.x).normalize().scale(.034*(1-length/(p.radius()*1.4)));
                cracks.add(new Crack(prior,next,side,priorLength,length,
                        dive?new GroundPulse.Footing(prior,next):null));
                prior=next;
                priorLength=length;
            }
        }
        if(BURSTS.size()>=40)BURSTS.remove(0);
        if(p.ground()&&!p.slash()){
            // dx carries an explicit shockwave strength (0 = derive from the contact size).
            TerrainRipple.acceptAt(p.x(),p.y(),p.z(),p.dx()>0?p.radius():Math.min(12,p.radius()*1.7),strength,started);
        }
        BURSTS.add(new Burst(mc.level,p,started,GroundPulse.speed(strength,p.radius()),List.copyOf(cracks)));
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=ShaderPackCompat.effectStage() || ShaderPackCompat.shadowPass())return;
        var mc=Minecraft.getInstance();if(mc.level==null){BURSTS.clear();return;}
        double time=com.codex.blacklight.combat.ContactEffectsQueue.renderTime(mc.level.getGameTime(),e.getPartialTick());
        TerrainRipple.render(e.getPoseStack(),e.getCamera().getPosition(),time);
        BURSTS.removeIf(b->b.level!=mc.level||time-b.started>(b.event.ground()?18:b.event.slash()?14:7));
        if(BURSTS.isEmpty())return;
        boolean rich=com.codex.blacklight.config.PassiveHudConfig.CINEMATIC_COMBAT.get();
        var type=RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);var buffers=ShaderPackCompat.buffers();
        var sprayType=ImpactSprayMaterial.contact();
        var stack=e.getPoseStack();var camera=e.getCamera().getPosition();stack.pushPose();
        try{
            stack.translate(-camera.x,-camera.y,-camera.z);
            // Store a contact once, not a separate collection and boxed colour per triangle.
            ArrayList<Burst> glows=null;
            Predicate<net.minecraft.core.BlockPos> solid=pos->{
                if(!mc.level.hasChunkAt(pos))return false;
                var state=mc.level.getBlockState(pos);
                return !state.isAir() && !(state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock);
            };
            for(var b:BURSTS){
                var p=b.event;double age=Math.max(0,time-b.started);var center=new Vec3(p.x(),p.y()+(p.ground()?.02:0),p.z());
                int seed=(int)(b.started*31+Double.hashCode(p.x())*7+Double.hashCode(p.z()));
                double bounds=p.ground()?Math.max(2,p.radius()*1.25):2;
                if(center.distanceToSqr(camera)>(64+bounds)*(64+bounds)||!e.getFrustum().isVisible(
                        new AABB(center.add(-bounds,-2,-bounds),center.add(bounds,2,bounds))))continue;
                var out=buffers.getBuffer(p.ground()?type:sprayType);
                try(var spray=p.ground()?null:ShaderQuads.beginSpray(out)){
                    if(p.slash()){
                        int light=net.minecraft.client.renderer.LevelRenderer.getLightColor(mc.level,net.minecraft.core.BlockPos.containing(center));
                        ImpactSpray.flesh(stack,out,center,new Vec3(p.dx(),p.dy(),p.dz()),camera,
                                com.codex.blacklight.infection.InfectedAttackStyle.TEAR,age,p.radius(),seed,false,light);
                    }else if(p.ground()){
                        double front=b.speed*(age+.18);
                        int alpha=(int)(210*Math.min(1,Math.max(0,(18-age)/7)));
                        for(var crack:b.cracks){
                            double shown=GroundPulse.reveal(front,crack.from,crack.to);
                            if(shown<=0 || crack.footing!=null&&!crack.footing.supported(solid))continue;
                            var end=shown>=1?crack.b:crack.a.lerp(crack.b,shown);
                            var side=crack.side;
                            quad(stack,out,alpha<<24|0x1d1512,crack.a.add(side),end.add(side),end.subtract(side),crack.a.subtract(side));
                            // Heat travels with the crack tip, then cools to a dark scar.
                            int hot=rich?(int)(184*GroundPulse.heat((front-crack.from)/b.speed)):0;
                            if(hot>1){
                                var inner=side.scale(.36);
                                var a=crack.a.add(0,.003,0);var z=end.add(0,.003,0);
                                quad(stack,out,hot<<24|0xc42729,a.add(inner),z.add(inner),z.subtract(inner),a.subtract(inner));
                            }
                        }
                        double reach=p.radius()*1.15;
                        double progress=front/reach;
                        if(progress<1){
                            int segments=center.distanceToSqr(camera)>28*28?18:36;
                            int opacity=(int)(82*(1-progress*progress));
                            for(int i=0;i<segments;i++){
                                double a=i*Math.PI*2/segments,c=a+Math.PI*1.72/segments;
                                double r=front*(1+.035*Math.sin(i*3+seed));
                                double inner=Math.max(0,r-.15-.27*progress);
                                quad(stack,out,opacity<<24|0xc7b6a6,point(center,a,inner),point(center,a,r),point(center,c,r),point(center,c,inner));
                            }
                        }
                        if(rich&&age<3&&center.distanceToSqr(camera)<28*28){
                            if(glows==null)glows=new ArrayList<>();
                            glows.add(b);
                        }
                    }else{
                        int light=net.minecraft.client.renderer.LevelRenderer.getLightColor(mc.level,net.minecraft.core.BlockPos.containing(center));
                        ImpactSpray.sparks(stack,out,center,new Vec3(p.dx(),p.dy(),p.dz()),camera,age,p.radius(),seed,light);
                    }
                }
            }
            buffers.endBatch(type);
            if(sprayType!=type)buffers.endBatch(sprayType);
            if(glows!=null){
                var glowType=RenderType.lightning();var glow=buffers.getBuffer(glowType);
                for(var b:glows){
                    var p=b.event;double age=Math.max(0,time-b.started),fade=1-age/3;
                    double r=Math.min(1.65,p.radius()*.52)*(.65+.35*(1-fade));
                    int color=(int)(100*fade*fade)<<24|0xff7546;
                    var core=new Vec3(p.x(),p.y()+.05,p.z());
                    var last=point(core,0,r);
                    for(int i=1;i<=16;i++){
                        var next=point(core,i*Math.PI/8,r);
                        glowVertex(stack,glow,core,color);
                        glowVertex(stack,glow,last,0x00ff4724);
                        glowVertex(stack,glow,next,0x00ff4724);
                        glowVertex(stack,glow,core,color);
                        last=next;
                    }
                }
                buffers.endBatch(glowType);
            }
        }finally{stack.popPose();}
    }
    private static Vec3 point(Vec3 c,double a,double r){return c.add(Math.cos(a)*r,0,Math.sin(a)*r);}
    private static void glowVertex(PoseStack stack,VertexConsumer out,Vec3 p,int color){
        out.vertex(stack.last().pose(),(float)p.x,(float)p.y,(float)p.z).color(color).endVertex();
    }
    private static void quad(PoseStack stack,VertexConsumer out,int color,Vec3... points){
        for(var p:points)out.vertex((stack.last()).pose(),(float)p.x,(float)p.y,(float)p.z).color(color).uv(.5F,.5F)
            .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(0xf000f0).normal((stack.last()).normal(),0,1,0).endVertex();
    }
}
