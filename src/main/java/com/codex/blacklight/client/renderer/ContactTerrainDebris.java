package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import java.util.*;

/** The same short ballistic block fragments, born on the displayed contact frame.
 * Fixed game-tick integration, bounded count and terrain collision; no persistent entities. */
public final class ContactTerrainDebris {
    private static final List<Piece> PIECES=new ArrayList<>();
    private static final class Piece {
        final BlockState state;final float size;final int life;final double born;final long bornTick;
        Vec3 prevAt,at,velocity;
        Piece(BlockState state,Vec3 at,Vec3 velocity,float size,int life,double born){
            this.state=state;this.prevAt=this.at=at;this.velocity=velocity;this.size=size;this.life=life;this.born=born;this.bornTick=(long)Math.floor(born);
        }
    }
    private ContactTerrainDebris(){}
    public static int activeCount(){return PIECES.size();}
    public static void clear(){PIECES.clear();}
    public static void spawn(BlockState state,Vec3 at,Vec3 velocity,float size,int life,double born){
        if(PIECES.size()<64)PIECES.add(new Piece(state,at,velocity,size,life,born));
    }
    public static void tick(){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null){clear();return;}
        if(mc.isPaused()||PIECES.isEmpty())return;
        long now=mc.level.getGameTime();
        PIECES.removeIf(p->{
            p.prevAt=p.at;
            long age=now-p.bornTick;if(age<0)return true;
            if(age>=p.life){shatter(p,p.at);return true;}
            p.velocity=p.velocity.add(0,-.04,0);var next=p.at.add(p.velocity);
            var hit=mc.level.clip(new ClipContext(p.at,next,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));
            if(hit.getType()!=HitResult.Type.MISS){shatter(p,hit.getLocation());return true;}
            p.at=next;
            return false;
        });
    }
    public static void render(PoseStack pose,Vec3 camera,double time){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null){clear();return;}
        if(PIECES.isEmpty())return;
        float partial=(float)Math.max(0,Math.min(1,time-Math.floor(time)));
        var buffers=com.codex.blacklight.client.ShaderPackCompat.buffers();pose.pushPose();
        try{
            pose.translate(-camera.x,-camera.y,-camera.z);
            for(var p:PIECES){
                double age=Math.max(0,time-p.born);
                var at=p.prevAt.lerp(p.at,partial);
                pose.pushPose();
                try{
                    pose.translate(at.x,at.y,at.z);
                    pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees((float)age*19));pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees((float)age*11));
                    pose.scale(p.size,p.size,p.size);pose.translate(-.5,-.5,-.5);
                    mc.getBlockRenderer().renderSingleBlock(p.state,pose,buffers,LevelRenderer.getLightColor(mc.level,BlockPos.containing(at)),OverlayTexture.NO_OVERLAY);
                }finally{pose.popPose();}
            }
            buffers.endBatch();
        }finally{pose.popPose();}
    }
    private static void shatter(Piece piece,Vec3 at){
        var level=Minecraft.getInstance().level;if(level==null)return;
        for(int i=0;i<6;i++)level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK,piece.state),at.x,at.y,at.z,(level.random.nextDouble()-.5)*.12,.06,(level.random.nextDouble()-.5)*.12);
        for(int i=0;i<2;i++)level.addParticle(ParticleTypes.CLOUD,at.x,at.y,at.z,0,.015,0);
    }
}
