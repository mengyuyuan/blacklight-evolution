package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ShaderPackCompat;

import com.codex.blacklight.client.model.BlockShieldModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.*;
import org.joml.Vector3f;
import java.util.*;

/** Short-lived pieces taken from the authored shield's currently posed surface. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class ShieldShardEffects {

    private static final int MAX_SHARDS=128, LIFETIME=18, TILE_COUNT=9;
    // The 144 x 16 weapon atlas has one row. Stay half a pixel inside each tile.
    private static final float UV_MIN=.03125F, UV_MAX=.96875F;
    private record Shard(double born, Vec3 center, Vec3 velocity, Vector3f[] offsets, Vector3f[] normals,
                         int reversed, int material, int light, float spin) {}
    private static final List<Shard> shards=new ArrayList<>();
    private static net.minecraft.client.multiplayer.ClientLevel level;
    private static final int[][] FACES={{0,3,2,1},{4,5,6,7},{0,4,7,3},{1,2,6,5},{3,7,6,2},{0,1,5,4}};

    private static boolean finite(Vector3f p) {
        return p!=null && Float.isFinite(p.x) && Float.isFinite(p.y) && Float.isFinite(p.z);
    }
    private static boolean finite(Vec3 p) {
        return Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z);
    }
    private static void syncLevel(net.minecraft.client.multiplayer.ClientLevel current) {
        if(current!=level){shards.clear();level=current;}
    }
    public static void capture(AbstractClientPlayer player,PoseStack stack,Vector3f[] vertices,int material,int light,float partial,boolean broken) {
        if(vertices==null || vertices.length!=8 || material<0 || material>=TILE_COUNT || !Float.isFinite(partial)
                || VisionPowerRenderer.drawingSilhouettes() || ShaderPackCompat.shadowPass())return;
        var mc=Minecraft.getInstance();
        syncLevel(mc.level);
        if(level==null || player.level()!=level || shards.size()>=MAX_SHARDS)return;
        var cam=mc.gameRenderer.getMainCamera();
        var camera=cam.getPosition();
        var inverse=com.mojang.blaze3d.systems.RenderSystem.getInverseViewRotationMatrix();

        boolean nativeHand=StandalonePlayerRendering.nativeHandPass();
        Vector3f[] points=new Vector3f[8];
        Vector3f mean=new Vector3f();
        for(int i=0;i<8;i++) {
            if(!finite(vertices[i]))return;
            if(nativeHand) {
                points[i]=stack.last().pose().transformPosition(new Vector3f(vertices[i]));
                cam.rotation().transform(points[i]);
            } else points[i]=BlacklightBoneRendering.entityWorldRelative(stack.last().pose(),vertices[i],inverse);

            if(!finite(points[i]))return;
            mean.add(points[i]);
        }
        mean.div(8F);
        for(var point:points) {
            point.sub(mean).mul(broken?.6F:.25F);
            if(!finite(point))return;
        }
        Vec3 center=new Vec3(mean.x,mean.y,mean.z).add(camera);
        Vec3 velocity=center.subtract(player.position().add(0,1,0)).normalize().scale(broken?.07:.025).add(0,.045,0);
        if(!finite(center)||!finite(velocity))return;

        // Both the grip and a mirrored wrist can reverse winding. Orient each face once
        // in the captured frame. A collapsed growth cell has no usable surface normal.
        int reversed=0, visible=0;
        var normals=new Vector3f[FACES.length];
        var edge=new Vector3f();
        for(int f=0;f<FACES.length;f++) {
            var face=FACES[f];
            var a=points[face[0]];
            var normal=new Vector3f(points[face[1]]).sub(a).cross(edge.set(points[face[2]]).sub(a));
            float area2=normal.lengthSquared();
            if(!Float.isFinite(area2)||area2<=1E-20F)continue;
            normal.mul(1F/(float)Math.sqrt(area2));
            if(normal.dot(a)<0) {
                reversed|=1<<f;
                normal.negate();
            }
            normals[f]=normal;
            visible++;
        }
        if(visible==0)return;
        int packed=material>=7?LightTexture.FULL_BRIGHT:light;
        shards.add(new Shard((double)level.getGameTime()+partial,center,velocity,points,normals,reversed,material,packed,
                (material%3-1)*.08F+.025F));
    }
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;

        syncLevel(Minecraft.getInstance().level);
        if(level!=null)shards.removeIf(s->level.getGameTime()-s.born>LIFETIME);
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES || shards.isEmpty()
                || VisionPowerRenderer.drawingSilhouettes() || ShaderPackCompat.shadowPass())return;
        var mc=Minecraft.getInstance();
        if(level==null || level!=mc.level)return;
        double now=(double)level.getGameTime()+event.getPartialTick();

        var camera=event.getCamera().getPosition();
        if(!Double.isFinite(now)||!finite(camera))return;
        var pose=event.getPoseStack().last();
        var buffers=ShaderPackCompat.buffers();
        var type=RenderType.entityTranslucent(BlockShieldModel.SKIN);
        var out=buffers.getBuffer(type);
        Vector3f[] points=new Vector3f[8];
        for(int i=0;i<8;i++)points[i]=new Vector3f();
        var normal=new Vector3f();
        for(var s:shards) {
            float age=(float)(now-s.born);
            if(age<0||age>=LIFETIME)continue;
            // Subtract the camera in doubles before submitting vertices, even at world limits.
            float x=(float)(s.center.x-camera.x+s.velocity.x*age);
            float y=(float)(s.center.y-camera.y+s.velocity.y*age-.004*age*age);
            float z=(float)(s.center.z-camera.z+s.velocity.z*age);
            if(!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(z))continue;
            int alpha=(int)(255*Math.min(1F,(LIFETIME-age)*.1F));
            float angle=s.spin*age;
            for(int i=0;i<8;i++)points[i].set(s.offsets[i]).rotateY(angle);
            for(int f=0;f<FACES.length;f++) {
                if(s.normals[f]==null)continue;
                normal.set(s.normals[f]).rotateY(angle);
                for(int corner=0;corner<4;corner++) {
                    int i=(s.reversed&(1<<f))==0?corner:3-corner;
                    var p=points[FACES[f][i]];
                    float u=(s.material+(i==1||i==2?UV_MAX:UV_MIN))/TILE_COUNT;
                    float v=i<2?UV_MIN:UV_MAX;
                    out.vertex(pose.pose(),x+p.x,y+p.y,z+p.z).color(255,255,255,alpha)
                            .uv(u,v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(s.light)
                            .normal(pose.normal(),normal.x,normal.y,normal.z).endVertex();
                }
            }
        }
        buffers.endBatch(type);
    }
}
