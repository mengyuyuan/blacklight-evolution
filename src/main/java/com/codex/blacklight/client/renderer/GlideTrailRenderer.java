package com.codex.blacklight.client.renderer;

import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.client.ShaderPackCompat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import java.util.*;

/** World-space biomass slipstream: history follows turns instead of rotating with the camera. */
@EventBusSubscriber(modid="blacklight", value=Dist.CLIENT)
public final class GlideTrailRenderer {
    private static final Map<Player,TrailSampling> TRAILS=new WeakHashMap<>();
    private static Object level;
    private static final class Edge {
        double x,y,z,wx,wz,wy;
        int dark,red;
        void set(TrailSampling.Node node,Vec3 camera,double now,int sign,int strand,double visibility) {
            double age=now-node.time;
            double fade=Math.max(0,Math.min(1,1-age/node.life));
            double side=sign*(.32+strand*.15+age*.025);
            x=(node.x-camera.x)+node.sx*side;
            y=(node.y-camera.y)+strand*.32+Math.sin(node.time*.8+strand)*age*.012;
            z=(node.z-camera.z)+node.sz*side;
            wx=node.sx*.045*fade;wz=node.sz*.045*fade;wy=.026*fade;
            dark=(int)(210*fade*visibility)<<24|0x211016;
            red=(int)(165*fade*visibility)<<24|0xa32a2b;
        }
    }
    private static final Edge A=new Edge(),B=new Edge();

    public static void clearClientState(){TRAILS.clear();level=null;}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES || ShaderPackCompat.shadowPass()
                || VisionPowerRenderer.drawingSilhouettes())return;
        var mc=Minecraft.getInstance();
        if(level!=mc.level){clearClientState();level=mc.level;}
        if(mc.level==null)return;
        float partial=e.getPartialTick();
        double now=TrailSampling.time(mc.level.getGameTime(),partial);
        var camera=e.getCamera().getPosition();
        TRAILS.entrySet().removeIf(entry->{
            var player=entry.getKey();
            entry.getValue().trim(now);
            return entry.getValue().size()==0 || !player.isAlive() || player.isRemoved()
                    || player.isInvisible() || player.isSpectator() || player.level()!=mc.level
                    || player.distanceToSqr(camera)>64*64;
        });
        for(var player:mc.level.players()){
            double distanceSq=player.distanceToSqr(camera);
            if(distanceSq>64*64 || player.isInvisible() || !player.isAlive() || player.isSpectator()
                    || player.onGround() || player.isInWater() || player.isPassenger()
                    ||com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.GLIDE_UNTIL)<now
                    ||com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL).spec()!=null) continue;
            if(TRAILS.size()>=16 && !TRAILS.containsKey(player))continue;
            var velocity=player.isControlledByLocalInstance()?player.getDeltaMovement():
                    player.position().subtract(player.xo,player.yo,player.zo);
            double speed=Math.hypot(velocity.x,velocity.z);
            if(speed<.025)continue;
            double dx=velocity.x/speed,dz=velocity.z/speed;
            var p=player.getPosition(partial);
            TRAILS.computeIfAbsent(player,k->new TrailSampling()).sample(now,
                    p.x-dx*.30,p.y+.85,p.z-dz*.30,-dz,dx,1,6,false,distanceSq>32*32);
        }
        if(TRAILS.isEmpty())return;
        var stack=e.getPoseStack();
        var type=RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);
        var buffers=ShaderPackCompat.buffers();
        VertexConsumer out=null;
        try {
            for(var entry:TRAILS.entrySet()){
                var samples=entry.getValue();
                int n=samples.size();
                if(n<2)continue;
                if(out==null)out=buffers.getBuffer(type);
                double detail=TrailSampling.detail(entry.getKey().distanceToSqr(camera));
                for(int strand=0;strand<2;strand++){
                    double visibility=strand==0?1:detail;
                    if(visibility<.01)continue;
                    for(int sign=-1;sign<=1;sign+=2){
                        Edge a=A,b=B;
                        a.set(samples.get(0),camera,now,sign,strand,visibility);
                        for(int i=1;i<n;i++){
                            b.set(samples.get(i),camera,now,sign,strand,visibility);
                            quad(out,stack,a,b,false);
                            quad(out,stack,a,b,true);
                            Edge tmp=a;a=b;b=tmp;
                        }
                    }
                }
            }
        } finally {if(out!=null)buffers.endBatch(type);}
    }

    private static void quad(VertexConsumer out,PoseStack stack,Edge a,Edge b,boolean vertical) {
        vertex(out,stack,a,-1,vertical);vertex(out,stack,a,1,vertical);
        vertex(out,stack,b,1,vertical);vertex(out,stack,b,-1,vertical);
    }
    private static void vertex(VertexConsumer out,PoseStack stack,Edge p,int sign,boolean vertical) {
        float x=(float)(p.x+(vertical?0:sign*p.wx));
        float y=(float)(p.y+(vertical?sign*p.wy:0));
        float z=(float)(p.z+(vertical?0:sign*p.wz));
        int color=vertical?p.red:p.dark;
        out.vertex((stack.last()).pose(),x,y,z).color(color).uv(.5F,.5F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(0xf000f0).normal((stack.last()).normal(),0,1,0).endVertex();
    }
}
