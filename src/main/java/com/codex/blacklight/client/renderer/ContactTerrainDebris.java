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
    private static final ContactMix SHATTER = new ContactMix();
    private static final class Piece {
        final BlockState state;final float size;final int life;final double born;final long bornTick;
        Vec3 prevAt,at,velocity;
        final float yaw, roll;
        Piece(BlockState state,Vec3 at,Vec3 velocity,float size,int life,double born){
            yaw=(float)Math.toDegrees(Math.atan2(velocity.x,velocity.z));
            roll=(float)((velocity.x+velocity.z<0?-1:1)*(13+size*25));
            this.state=state;this.prevAt=this.at=at;this.velocity=velocity;this.size=size;this.life=life;this.born=born;this.bornTick=(long)Math.floor(born);
        }
    }
    private ContactTerrainDebris(){}
    public static int activeCount(){return PIECES.size();}
    public static void clear(){PIECES.clear();SHATTER.clear();}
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
            for(var p:PIECES){
                double age=Math.max(0,time-p.born);
                var at=p.prevAt.lerp(p.at,partial);
                if (at.distanceToSqr(camera) > 40*40 || age >= p.life) continue;
                pose.pushPose();
                try{
                    pose.translate(at.x-camera.x,at.y-camera.y,at.z-camera.z);
                    pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(p.yaw+(float)age*9));pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees((float)age*p.roll));
                    float size=p.size*(float)Math.min(1,(p.life-age)/3);
                    pose.scale(size,size*.72F,size*.91F);pose.translate(-.5,-.5,-.5);
                    mc.getBlockRenderer().renderSingleBlock(p.state,pose,buffers,LevelRenderer.getLightColor(mc.level,BlockPos.containing(at)),OverlayTexture.NO_OVERLAY);
                }finally{pose.popPose();}
            }
            buffers.endBatch();
        }finally{pose.popPose();}
    }
    private static void shatter(Piece piece,Vec3 at){
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null || mc.player == null) return;
        double range = mc.player.distanceToSqr(at);
        int quality = switch (mc.options.particles().get()) {
            case MINIMAL -> 0;
            case DECREASED -> 1;
            default -> 2;
        };
        int stride = ContactMix.stride(range, quality);
        if (stride == 0) return;
        SHATTER.begin(level.getGameTime());
        int count = SHATTER.take(5 / stride, quality, ContactMix.Priority.DISTANT);
        if (count == 0) return;
        var chip = new BlockParticleOption(ParticleTypes.BLOCK, piece.state);
        for (int i = 0; i < count; i++) {
            level.addParticle(chip, at.x, at.y, at.z, piece.velocity.x*.23 + (level.random.nextDouble()-.5)*.12,
                    .045 + level.random.nextDouble()*.04, piece.velocity.z*.23 + (level.random.nextDouble()-.5)*.12);
        }
    }
}
