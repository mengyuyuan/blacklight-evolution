package com.codex.blacklight.client;

import com.codex.blacklight.network.HordeVistaPayload;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

/** Marching reserves on connected, loaded street surfaces. Geometry has no entity, collision or combat ownership. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class HordeVista {
    private static final ResourceLocation SKIN_TEX = ResourceLocation.fromNamespaceAndPath("blacklight","textures/entity/horde_march.png");
    private static RenderType skinCache;
    private static RenderType skin(){if(skinCache==null)skinCache=RenderType.entityCutoutNoCull(SKIN_TEX);return skinCache;}
    private static final int CAP=1536, EXTENT=90;
    private static final List<Body> bodies=new ArrayList<>(CAP);
    private static final BitSet obstructed=new BitSet(CAP);
    private static final Map<Long,BlockPos> parent=new HashMap<>();
    private static final ArrayDeque<BlockPos> edge=new ArrayDeque<>();
    private record Body(BlockPos floor,BlockPos next,float x,float z,int style,int light,AABB bounds){}
    private static HordeVistaPayload front;
    private static long received;
    private static int drawn,frame;
    private static ClientLevel world;
    private static final java.text.NumberFormat NUM=java.text.NumberFormat.getIntegerInstance(Locale.ROOT);
    static {
        com.codex.blacklight.config.BattlefieldVisualConfig.addChangeListener(() -> {
            if (!CrowdProxySimulation.isEnabledNow()) {
                bodies.clear();
                obstructed.clear();
                edge.clear();
                parent.clear();
                drawn = 0;
            }
        });
    }
    private HordeVista(){}
    public static int drawn(){return drawn;}
    /** Explicit handoff boundary: HordeVista covers [17, 56)m when Tier 1 CrowdProxy owns [56, 140]m, eliminating 56-125m double-draw. */
    public static double maxDrawDistance(boolean crowdProxyActive) {
        return crowdProxyActive ? CrowdProxySimulation.TIER1_MIN_DIST : 125.0;
    }
    public static boolean shouldDrawBodyAtDistSq(double distSq, boolean crowdProxyActive) {
        double maxDist = maxDrawDistance(crowdProxyActive);
        return distSq >= 17.0 * 17.0 && distSq < maxDist * maxDist;
    }
    /** Smooth edge transition height factor across [17..21]m and [maxDist-5..maxDist] preventing hard fringe pop-in. */
    public static float edgeHeightScale(double dist, double maxDist) {
        if (dist < 17.0 || dist >= maxDist) return 0.0F;
        if (dist < 21.0) return 0.35F + 0.65F * (float) ((dist - 17.0) / 4.0);
        if (dist > maxDist - 5.0) return 0.35F + 0.65F * (float) ((maxDist - dist) / 5.0);
        return 1.0F;
    }
    static HordeVistaPayload activeFront(){return front;}
    public static void accept(HordeVistaPayload p){
        var l=Minecraft.getInstance().level;
        if(l==null||!p.dimension().equals(l.dimension().location())||p.engaged()+p.approaching()==0){clear();return;}
        boolean enableMesh=CrowdProxySimulation.isEnabledNow();
        if(world!=l||front==null||front.seed()!=p.seed()||!front.center().equals(p.center())){
            clear();world=l;
            if(enableMesh){edge.add(p.center());parent.put(column(p.center()),p.center());}
        }
        front=p;received=l.getGameTime();
    }
    private static long column(BlockPos p){return net.minecraft.world.level.ChunkPos.asLong(p.getX(),p.getZ());}
    private static void clear(){front=null;world=null;drawn=frame=0;bodies.clear();obstructed.clear();edge.clear();parent.clear();}
    @SubscribeEvent public static void disconnected(ClientPlayerNetworkEvent.LoggingOut e){clear();}
    private static boolean ground(ClientLevel l,BlockPos p){
        return l.hasChunkAt(p)&&l.getBlockState(p.below()).isFaceSturdy(l,p.below(),Direction.UP)
                &&l.getBlockState(p).getCollisionShape(l,p).isEmpty()&&l.getFluidState(p).isEmpty()
                &&l.getBlockState(p.above()).getCollisionShape(l,p.above()).isEmpty()&&l.getFluidState(p.above()).isEmpty();
    }
    @SubscribeEvent public static void update(ClientTickEvent.Post e){
        var mc=Minecraft.getInstance();var l=mc.level;
        if(front==null)return;
        if(l==null||l!=world||l.getGameTime()-received>50){clear();return;}
        if(!CrowdProxySimulation.isEnabledNow()){
            if(!bodies.isEmpty()||!edge.isEmpty()||!parent.isEmpty()){bodies.clear();obstructed.clear();edge.clear();parent.clear();drawn=0;}
            return;
        }
        if(edge.isEmpty()&&parent.isEmpty()){edge.add(front.center());parent.put(column(front.center()),front.center());}
        int cfgCap=com.codex.blacklight.config.BattlefieldVisualConfig.isLoaded()
                ?Math.min(CAP,Math.max(0,com.codex.blacklight.config.BattlefieldVisualConfig.CROWD_PROXY_CAP.get())):CAP;
        int want=Math.min(cfgCap,front.approaching()/2);
        if(want<32)return;
        // A bounded flood fill around the front follows connected roads instead of placing bodies on roofs.
        if(edge.size()==1&&edge.peek().equals(front.center())&&!ground(l,edge.peek())){
            var c=edge.remove();for(var d:Direction.Plane.HORIZONTAL)if(ground(l,c.relative(d))){var start=c.relative(d);edge.add(start);parent.put(column(start),start);break;}
            if(edge.isEmpty()){edge.add(c);return;}
        }
        for(int work=0;work<100&&!edge.isEmpty()&&bodies.size()<want;work++){
            var p=edge.remove();int dx=p.getX()-front.center().getX(),dz=p.getZ()-front.center().getZ();
            int mix=Mth.murmurHash3Mixer((int)(p.asLong()^(p.asLong()>>>32)^front.seed()));
            float rim=19+5*Mth.sin(dx*.16F)+3*Mth.sin(dx*.37F+(front.seed()&7));
            float depth=dz-rim;
            float stream=.68F+.19F*Mth.sin(dx*.25F+dz*.076F)+.11F*Mth.sin(dz*.29F-dx*.09F);
            float density=Mth.clamp((depth+10)/20F,.035F,1F)*stream;
            if(dz>4&&depth>-13&&dx*dx+dz*dz>=14*14&&((mix>>>1)&1023)<density*1024&&ground(l,p)){
                float x=p.getX()+.22F+((mix>>>4)&15)*.035F,z=p.getZ()+.24F+((mix>>>9)&15)*.033F;
                var next=parent.get(column(p));
                bodies.add(new Body(p,next,x,z,mix,LevelRenderer.getLightColor(l,p),new AABB(p).minmax(new AABB(next)).inflate(1,2.4,1)));
            }
            for(var dir:Direction.Plane.HORIZONTAL){
                var n=p.relative(dir);if(Math.abs(n.getX()-front.center().getX())>EXTENT||n.getZ()<front.center().getZ()-7
                        ||n.getZ()-front.center().getZ()>EXTENT||!l.hasChunkAt(n)||parent.containsKey(column(n)))continue;
                for(int dy:new int[]{0,1,-1}){var at=n.above(dy);if(Math.abs(at.getY()-front.center().getY())>6||!ground(l,at))continue;
                    parent.put(column(at),p);edge.add(at);break;}
            }
        }
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES)return;
        drawn=0;if(front==null||world==null)return;
        if(!CrowdProxySimulation.isEnabledNow())return;
        var mc=Minecraft.getInstance();var cam=e.getCamera().getPosition();var pose=e.getPoseStack();
        if(mc.level!=world||front.approaching()<64)return;
        float yaw=e.getCamera().getYRot()*Mth.DEG_TO_RAD,rx=Mth.cos(yaw),rz=Mth.sin(yaw);
        float phase=(world.getGameTime()%8192)+e.getPartialTick().getGameTimeDeltaPartialTick(false);
        int cfgCap=com.codex.blacklight.config.BattlefieldVisualConfig.isLoaded()
                ?Math.min(CAP,Math.max(0,com.codex.blacklight.config.BattlefieldVisualConfig.CROWD_PROXY_CAP.get())):CAP;
        int limit=Math.min(cfgCap,Math.min(bodies.size(),front.approaching()/2));
        var buffers=mc.renderBuffers().bufferSource();var skinType=skin();var out=buffers.getBuffer(skinType);
        pose.pushPose();pose.translate(-cam.x,-cam.y,-cam.z);var matrix=pose.last();frame++;
        boolean proxyActive = CrowdProxySimulation.isEnabledNow();
        double maxDist = maxDrawDistance(proxyActive);
        for(int i=0;i<limit;i++){
            var b=bodies.get(i);double dist=b.bounds.distanceToSqr(cam);
            if(!shouldDrawBodyAtDistSq(dist,proxyActive)||!e.getFrustum().isVisible(b.bounds)||!world.hasChunkAt(b.floor))continue;
            if((i&63)==(frame&63))obstructed.set(i,!ground(world,b.floor)||!ground(world,b.next));
            if(obstructed.get(i))continue;
            int seed=b.style,step=((int)(phase*.22F)+(seed>>>12))&3;
            float v=((seed>>>20)&3)*.25F,u=step*.25F;
            float edgeScale=edgeHeightScale(Math.sqrt(dist),maxDist);
            float width=.61F,height=(1.91F+((seed>>>16)&7)*.039F)*edgeScale;
            float wave=Mth.sin(phase*.048F+(seed&255));
            float progress=(phase*.037F+((seed>>>8)&31)/32F)%1F;
            float x=b.x+progress*(b.next.getX()-b.floor.getX())+.06F*wave,z=b.z+progress*(b.next.getZ()-b.floor.getZ());
            float y=Mth.lerp(progress,b.floor.getY(),b.next.getY())+(step%2==0?.045F:0);
            float sx=rx*width,sz=rz*width;
            vertex(out,matrix,x-sx,y,z-sz,u,v+.25F,b.light);vertex(out,matrix,x+sx,y,z+sz,u+.25F,v+.25F,b.light);
            vertex(out,matrix,x+sx,y+height,z+sz,u+.25F,v,b.light);vertex(out,matrix,x-sx,y+height,z-sz,u,v,b.light);drawn++;
        }
        pose.popPose();buffers.endBatch(skinType);
    }
    private static void vertex(VertexConsumer out,com.mojang.blaze3d.vertex.PoseStack.Pose matrix,float x,float y,float z,float u,float v,int light){
        out.addVertex(matrix,x,y,z).setColor(-1).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(matrix,0,1,0);
    }
    @SubscribeEvent public static void hud(RenderGuiEvent.Post e){
        var mc=Minecraft.getInstance();if(front==null||mc.level!=world||mc.screen!=null||mc.options.hideGui)return;
        var g=e.getGuiGraphics();var f=mc.font;
        var a=Component.translatable("vista.blacklight.contact",NUM.format(front.engaged()));
        var b=Component.translatable("vista.blacklight.column",NUM.format(front.approaching()));
        int w=Math.max(f.width(a),f.width(b))+20,x=mc.getWindow().getGuiScaledWidth()-w-8,y=8;
        g.fill(x,y,x+w,y+29,0xe6182326);g.fill(x,y,x+2,y+29,0xffdf7864);
        g.drawString(f,a,x+7,y+4,0xfff4e9db,false);g.drawString(f,b,x+7,y+17,0xffffb1a0,false);
    }
}
