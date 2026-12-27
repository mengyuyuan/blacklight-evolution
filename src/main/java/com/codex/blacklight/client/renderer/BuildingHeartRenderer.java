package com.codex.blacklight.client.renderer;

import com.codex.blacklight.infection.BuildingBiomassField;
import com.codex.blacklight.registry.ModBlockEntities;
import com.codex.blacklight.world.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Coherent lobed tissue grown around the root, with a firm attachment and a slow double beat. */
@EventBusSubscriber(modid="blacklight",bus=EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class BuildingHeartRenderer implements BlockEntityRenderer<BuildingHeartBlockEntity> {
    private record Vertex(float x,float y,float z,float u,float v,float nx,float ny,float nz) {
        static Vertex bake(BuildingBiomassField.Point p,BuildingBiomassField.Point normal) {
            return new Vertex((float)p.x(),(float)p.y(),(float)p.z(),(float)(p.x()*.35+.5),
                    (float)(1-(p.y()+.5)/2.5),(float)normal.x(),(float)normal.y(),(float)normal.z());
        }
    }
    private static final ResourceLocation FLESH=ResourceLocation.fromNamespaceAndPath("blacklight","textures/block/hive_sac.png");
    private static final ResourceLocation SKIN=ResourceLocation.fromNamespaceAndPath("blacklight","textures/block/hive_flesh.png");
    private static final Vertex[][] BODY=body(4), DISTANT=body(2);
    public BuildingHeartRenderer(BlockEntityRendererProvider.Context context) {}
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntities.BUILDING_HEART.get(),BuildingHeartRenderer::new);
    }
    private static double ellipsoid(double x,double y,double z,double cx,double cy,double cz,double rx,double ry,double rz) {
        return Math.pow((x-cx)/rx,2)+Math.pow((y-cy)/ry,2)+Math.pow((z-cz)/rz,2)-1;
    }
    private static double density(double x,double y,double z) {
        return Math.min(ellipsoid(x,y,z,-.24,.80,.36,.65,1.05,.53),
                Math.min(ellipsoid(x,y,z,.35,.56,.38,.52,.74,.48),ellipsoid(x,y,z,0,.14,-.03,.40,.49,.40)));
    }
    private static Vertex[][] body(int scale) {
        var flesh=new ArrayList<Vertex>();
        var skin=new ArrayList<Vertex>();
        double step=1.0/scale;
        for(int x=-scale;x<scale;x++)for(int y=-scale/2;y<scale*2;y++)for(int z=-scale/2;z<=scale;z++) {
            int mask=0;
            for(int corner=0;corner<8;corner++)if(density((x+(corner&1))*step,(y+((corner>>1)&1))*step,(z+((corner>>2)&1))*step)<=0)mask|=1<<corner;
            for(var face:BuildingBiomassField.mesh(mask)) {
                var offset=new BuildingBiomassField.Point(x,y,z);
                var a=face.a().add(offset).mul(step);var b=face.b().add(offset).mul(step);var c=face.c().add(offset).mul(step);
                double angle=Math.atan2(a.x(),a.z()-.25);
                var out=Math.sin(angle*4+a.y()*1.2)>.5 ? skin : flesh;
                out.add(Vertex.bake(a,face.normal()));
                out.add(Vertex.bake(b,face.normal()));
                var last=Vertex.bake(c,face.normal());
                out.add(last);
                out.add(last);
            }
        }
        return new Vertex[][]{flesh.toArray(Vertex[]::new),skin.toArray(Vertex[]::new)};
    }
    @Override public void render(BuildingHeartBlockEntity entity,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay) {
        var level=entity.getLevel();var state=entity.getBlockState();
        if(level==null||!state.hasProperty(TissueAttachmentBlock.AGE))return;
        int age=state.getValue(TissueAttachmentBlock.AGE);if(age==0)return;
        // Reduce the integer clock before conversion so a long-running server never freezes the pulse.
        double phase=(Math.floorMod(level.getGameTime()+Math.floorMod(entity.getBlockPos().asLong(),43),43)+partial)/43;
        double beat=Math.exp(-Math.pow((phase-.20)/.085,2))+.5*Math.exp(-Math.pow((phase-.39)/.07,2));
        float size=age==1?.42F:age==2?.78F:1.16F;
        poses.pushPose();poses.translate(.5,.20,.5);poses.mulPose(Axis.YP.rotationDegrees(-state.getValue(BuildingInfectionCoreBlock.FACING).toYRot()));
        poses.scale(size*(float)(1-beat*.018),size*(float)(1+beat*.045),size*(float)(1+beat*.035));
        var pose=poses.last();
        var camera=net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        var at=entity.getBlockPos();
        var mesh=camera.distanceToSqr(at.getX()+.5,at.getY()+.5,at.getZ()+.5)>24*24 ? DISTANT : BODY;
        for(int material=0;material<mesh.length;material++) {
            var out=buffers.getBuffer(RenderType.entityCutoutNoCull(material==1?SKIN:FLESH));
            for(var v:mesh[material]) {
                out.addVertex(pose,v.x,v.y,v.z).setColor(255,255,255,255)
                        .setUv(v.u,v.v).setOverlay(overlay).setLight(light)
                        .setNormal(pose,v.nx,v.ny,v.nz);
            }
        }
        poses.popPose();
    }
    @Override public int getViewDistance() { return 64; }
    @Override public net.minecraft.world.phys.AABB getRenderBoundingBox(BuildingHeartBlockEntity entity) { return new net.minecraft.world.phys.AABB(entity.getBlockPos()).inflate(3); }
}
