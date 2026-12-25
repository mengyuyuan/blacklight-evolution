package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ShaderPackCompat;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import java.util.IdentityHashMap;

/** Render thread only. Batches live for the world entity phase, never a GUI, shadow or capture. */
public final class BattleFrames {
    private static final boolean FULL=Boolean.getBoolean("blacklight.fullCrowdDetail");
    private static final boolean NO_BATCH=Boolean.getBoolean("blacklight.disableCrowdBatch");
    private static final Pressure LOAD=new Pressure();
    private static final Density DENSITY=new Density();

    // Stay in the same detail tier while actors straddle the frustum boundary.
    static final class Density {
        private int hold;
        void update(int visible){
            if(visible>=48)hold=12;
            else if(visible<32&&hold>0)hold--;
        }
        boolean dense(){return hold>0;}
        void observe(int count){if(count==48)hold=12;}
        void reset(){hold=0;}
    }
    public static boolean dense(){return world&&!FULL&&DENSITY.dense();}
    // In 1.21 a BufferBuilder owns one draw. Keep its backing memory between
    // frames, and close it on reload or disconnect even when a frame was cancelled.
    private static final class Group implements AutoCloseable {
        private final RenderType type;
        private final com.mojang.blaze3d.vertex.ByteBufferBuilder bytes =
                new com.mojang.blaze3d.vertex.ByteBufferBuilder(65536);
        private BufferBuilder builder;
        private final int[] page;
        Group(RenderType type) {
            this.type = type;
            page = CrowdStream.accepts(type.mode(),type.format()) && CrowdStream.available()
                    ? new int[1024 * 9] : null;
        }
        VertexConsumer buffer(){
            if(builder==null)builder=page==null?new BufferBuilder(bytes,type.mode(),type.format()):new CrowdStream(bytes,page);
            return builder;
        }
        void finish(){
            if(builder==null)return;
            var mesh=builder.build();
            builder=null;
            if(mesh!=null)type.draw(mesh);
        }
        void abandon(){
            if(builder==null)return;
            builder=null;
            bytes.clear();
        }
        @Override public void close(){builder=null;bytes.close();}
    }
    private static void releaseGroups(){
        GROUPS.values().forEach(Group::close);
        GROUPS.clear();
    }
    private static final IdentityHashMap<RenderType,Group> GROUPS=new IdentityHashMap<>();
    private static boolean world,levelPass,pack;
    // Oculus owns its extended vertex format and flush order. Detail selection only
    // needs the camera and actor count, and must not replace the shader's buffers.
    public static boolean shaderView(){return world&&pack&&!ShaderPackCompat.shadowPass();}
    static boolean privateBatches(boolean scene,boolean shader,boolean disabled){
        return scene&&!shader&&!disabled;
    }
    private static int seen;
    private static int previous;
    private static boolean massed;
    // Only the completed world pass can change this tier. Both shadow passes then
    // see the same decision regardless of entity order or the light frustum.
    static boolean massed(boolean was,int actors){
        return actors>=(was?80:96);
    }
    public static boolean massed(){return !FULL&&massed;}
    private static boolean groupVisible;
    static boolean smallGroup(){return world&&!FULL&&(previous>=8||seen>=8||smallGroupVisible);}
    private static boolean smallGroupVisible;
    static boolean groupView(){return world&&!FULL&&(groupVisible||DENSITY.dense()||previous>=16||seen>=16);}
    private static long checkedCrowd=Long.MIN_VALUE;

    // Seed the first crowded frame before the first actor is drawn. Only scan
    // on a new tick, with a hard bound. The actual draw count remains authoritative.
    private static void anticipate(Minecraft mc,RenderLevelStageEvent event){
        if(FULL||DENSITY.dense()||mc.isPaused()||event.getFrustum()==null){groupVisible=smallGroupVisible=false;return;}
        long tick=mc.level.getGameTime();
        if(checkedCrowd==tick)return;
        checkedCrowd=tick;
        groupVisible=smallGroupVisible=false;
        var camera=event.getCamera().getPosition();
        int visited=0,visible=0;
        for(var actor:mc.level.entitiesForRendering()){
            if(++visited>384)break;
            if(!(actor instanceof com.codex.blacklight.entity.BlacklightInfectedHost
                    ||actor instanceof com.codex.blacklight.entity.BlacklightCommonInfected
                    ||actor instanceof com.codex.blacklight.entity.BlacklightMutant
                    ||actor instanceof com.codex.blacklight.entity.MilitarySoldier))continue;
            if(actor.isAlive()&&!actor.isInvisible()&&actor.distanceToSqr(camera)<=64*64
                    &&event.getFrustum().isVisible(actor.getBoundingBox())){
                // Apply the existing distance test even to the first actor of a group.
                // Do not change the observed draw count or large-crowd hysteresis.
                if(++visible==8)smallGroupVisible=true;
                if(visible==16)groupVisible=true;
                if(visible==48){DENSITY.observe(visible);break;}
            }
        }
    }
    private static long began;
    private static Object level;
    private BattleFrames(){}

    static final class Pressure {
        private int debt,mode;
        int update(int count,long nanos){
            if(count<12||nanos<0||nanos>500_000_000L)debt=Math.max(0,debt-3);
            else if(nanos>16_500_000L)debt=Math.min(48,debt+3);
            else if(nanos<13_000_000L)debt=Math.max(0,debt-1);
            if(debt>=30)mode=2;
            else if((debt>=12&&mode==0)||(debt<18&&mode==2))mode=1;
            if(debt<5)mode=0;
            return mode;
        }
        void reset(){debt=mode=0;}
    }
    public static void stage(RenderLevelStageEvent event){
        var stage=event.getStage();
        if(stage==RenderLevelStageEvent.Stage.AFTER_SKY
                ||(stage==RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS&&!world&&ShaderPackCompat.active())){
            if(ShaderPackCompat.shadowPass())return;
            var mc=Minecraft.getInstance();
            if(world)GROUPS.values().forEach(Group::abandon); // a cancelled frame must never be replayed
            levelPass=world=false;
            if(level!=mc.level){clear();level=mc.level;}
            pack=ShaderPackCompat.active();
            if(mc.level==null){
                DENSITY.reset();LOAD.reset();previous=seen=0;massed=false;
                return;
            }
            anticipate(mc,event);
            if(!mc.isPaused()&&!busy()&&seen<12)AnatomicalTissue.warmNext();
            CrowdOcclusion.frame();world=true;levelPass=!pack;seen=0;began=System.nanoTime();
        }else if(event.getStage()==RenderLevelStageEvent.Stage.AFTER_LEVEL){
            levelPass=false;
            if(pack)world=false;
        }else if(stage==RenderLevelStageEvent.Stage.AFTER_ENTITIES&&world){
            world=false;
            try{
                for(var group:GROUPS.values())group.finish();
            }catch(RuntimeException error){releaseGroups();throw error;}
            if(!Minecraft.getInstance().isPaused()){
                previous=seen;
                massed=massed(massed,seen);
                long elapsed=System.nanoTime()-began;
                LOAD.update(seen,elapsed);
                com.codex.blacklight.client.diagnostics.FrameDiagnostics.scene(seen,elapsed);
                DENSITY.update(seen);
            }
        }
    }
    public static void clear(){
        checkedCrowd=Long.MIN_VALUE;groupVisible=smallGroupVisible=false;
        previous=0;massed=false;
        level=null;pack=levelPass=world=false;seen=0;releaseGroups();LOAD.reset();DENSITY.reset();CrowdOcclusion.clear();
    }
    static int pressure(){return FULL?0:LOAD.mode;}
    static boolean inWorld(){return world&&!pack;}
    static boolean levelPass(){return levelPass;}
    static boolean busy(){return !FULL&&DENSITY.dense();}
    public static boolean trimShadow(LivingEntity actor){
        if(FULL||!ShaderPackCompat.shadowPass())return false;
        var mc=Minecraft.getInstance();
        return actor.level()==mc.level&&actor!=mc.crosshairPickEntity&&!mc.shouldEntityAppearGlowing(actor)
                &&!actor.hasCustomName()&&!actor.isInvisible()
                &&actor.distanceToSqr(mc.gameRenderer.getMainCamera().getPosition())>20*20;
    }
    public static float secondary(double d2){
        if(busy()&&d2>16*16)return d2>26*26?.36F:.62F;
        return d2<=12*12?1F:pressure()==2?(d2>24*24?.40F:.7F):pressure()==1?.8F:1F;
    }
    public static boolean pace(LivingEntity e){
        if(!world||(!dense()&&pressure()==0)||e.isInvisible()||e.isPassenger()||e.isBaby()||e.hurtTime>0||e.deathTime>0)return false;
        var mc=Minecraft.getInstance();
        return mc.crosshairPickEntity!=e&&!mc.shouldEntityAppearGlowing(e)
                &&mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(e.position())>(dense()||pressure()==2?24*24:36*36)
                &&com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix().m11()<1.65F;
    }

    /** Only callers owning a finite, opaque material may opt in. Keep all other types on the
     * supplied source, including outlines, glows, held items and modded buffer decorators. */
    static VertexConsumer solid(MultiBufferSource source,RenderType type){
        if(type.sortOnUpload()||!type.canConsolidateConsecutiveGeometry()||!privateBatches(world,pack,NO_BATCH)||source!=Minecraft.getInstance().renderBuffers().bufferSource())
            return source.getBuffer(type);
        var group=GROUPS.get(type);
        if(group==null){
            if(GROUPS.size()>=32)return source.getBuffer(type);
            group=new Group(type);
            GROUPS.put(type,group);
        }
        return group.buffer();
    }
    static boolean sceneBuffer(MultiBufferSource source){
        var scene=Minecraft.getInstance().renderBuffers().bufferSource();
        if(source==scene)return true;
        if(source==null||!shaderView())return false;
        // Preserve the actual decorator so shader entity IDs and flush order survive.
        return (source.getClass().isSynthetic()
                &&source.getClass().getNestHost()==net.minecraft.client.renderer.entity.EntityRenderDispatcher.class)
                ||IrisSceneBuffer.wraps(source,scene);
    }
    static MultiBufferSource actor(MultiBufferSource source,net.minecraft.resources.ResourceLocation skin){
        if(!world||!sceneBuffer(source))return source;
        count();
        if(pack||NO_BATCH)return source;
        var material=RenderType.entityCutoutNoCull(skin);
        return type->type==material?solid(source,type):source.getBuffer(type);
    }
    static void count(){if(world)DENSITY.observe(++seen);}
}
