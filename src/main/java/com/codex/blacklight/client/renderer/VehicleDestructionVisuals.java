package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ShaderPackCompat;

import com.codex.blacklight.client.model.*;
import com.codex.blacklight.military.vehicle.VehicleDestruction;
import com.codex.blacklight.network.VehicleDestructionPayload;
import com.codex.blacklight.client.vehicle.VehicleBreakup;
import com.codex.blacklight.military.vehicle.VehicleWreckImpulse;
import com.codex.blacklight.military.vehicle.VehicleDestruction.Chassis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.*;
import java.util.*;

/** Server receipts drive bounded local wrecks. No block edits, collision damage, inventory or salvage. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class VehicleDestructionVisuals {
    private static final VehicleWreckRig.Cache MESHES=new VehicleWreckRig.Cache();
    private static final java.util.Map<net.minecraft.client.model.geom.ModelPart,WreckSurface> SURFACES=new java.util.WeakHashMap<>();
    private static final VehicleWreckTerrain TERRAIN=new VehicleWreckTerrain();
    private static final class Scene {
        final VehicleDestructionPayload data;
        final long start;
        final Chassis kind;
        final VehicleWreck wreck;
        final VehicleWreckEffects effects;
        final float[] opacity;
        final VehicleWreckShadows shadows=new VehicleWreckShadows();
        final ResourceLocation texture;
        Vec3 origin;
        int lastTick=-1;
        boolean wet;

        Scene(VehicleDestructionPayload p,long now){
            data=p;
            start=now;
            kind=Chassis.values()[p.chassis()];
            origin=new Vec3(p.x(),p.y(),p.z());
            wet=p.submerged();
            var impulse=VehicleWreckImpulse.decode(p.seed());
            var breakup=new VehicleBreakup(kind,impulse);
            boolean uav=kind==Chassis.UAV,air=kind==Chassis.HELICOPTER;
            float yaw=uav?180-p.yaw():p.yaw();
            float rotor=air&&world.getEntity(p.actor()) instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft
                    ?craft.mechanics().main(1):impulse.variation()*.017f;
            wreck=new VehicleWreck(breakup,origin,yaw,p.turret(),p.pitch(),rotor,MESHES);
            effects=new VehicleWreckEffects(wreck,p.seed());
            opacity=new float[wreck.components().size()];
            texture=new ResourceLocation("blacklight",uav?"textures/entity/recon_uav_wreck.png":
                    air?"textures/entity/blackwatch_helicopter.png":
                    "textures/entity/military_vehicles_"+(p.blackwatch()?"blackwatch":"military")+".png");
        }

        void advance(int age){
            if(lastTick==age)return;
            boolean first=lastTick<0;
            lastTick=age;
            var fluid=BlockPos.containing(origin.add(0,kind==Chassis.UAV?.37:.75,0));
            wet=data.submerged()||world.hasChunkAt(fluid)&&!world.getFluidState(fluid).isEmpty();
            // Never integrate a second time for a duplicate tick or simulate a
            // whole network time jump in one frame.
            if(first)effects.tick(world,0,wet,null);
            for(int n=0;n<4&&wreck.age()<age;n++){
                var strike=wreck.advance(TERRAIN,wet);
                origin=wreck.hull().point(Vec3.ZERO);
                effects.tick(world,wreck.age(),wet,strike);
            }
            if(!wet&&Minecraft.getInstance().player.position().distanceToSqr(origin)<66*66)shadows.sample(wreck,TERRAIN);
        }
    }
    private record Receipt(int actor,long tick){}
    private static final ArrayDeque<Scene> SCENES=new ArrayDeque<>();
    private static final LinkedHashMap<Receipt,Long> SEEN=new LinkedHashMap<>();
    private static ClientLevel world;
    private static long received;
    public static long received(){return received;}
    /** Only the strongest local pressure pulse contributes. A convoy
     * exploding together cannot multiply the camera displacement. */
    public static float pressure(net.minecraft.client.Camera camera,double partial){
        if(SCENES.isEmpty()||world==null||world!=Minecraft.getInstance().level)return 0;
        var eye=camera.getPosition();
        double strongest=0;
        for(var s:SCENES){
            double t=world.getGameTime()-s.start+partial-s.wreck.breakup().burst();
            if(s.wet||t<0||t>=10)continue;
            double beat=VehicleDestruction.pressure(s.kind,t,s.origin.distanceTo(eye));
            if(Math.abs(beat)>Math.abs(strongest))strongest=beat;
        }
        return (float)strongest;
    }
    @SubscribeEvent public static void shock(ViewportEvent.ComputeCameraAngles event){
        if(SCENES.isEmpty())return;
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level!=world||mc.screen!=null||mc.isPaused()
                ||event.getCamera().getEntity()!=mc.player||mc.player.isPassenger()
                ||!com.codex.blacklight.config.GunplayClientConfig.CAMERA_KICK.get()
                ||com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView()
                ||com.codex.blacklight.client.camera.OpeningAwakeningCamera.active())return;
        float kick=pressure(event.getCamera(),event.getPartialTick())*com.codex.blacklight.client.PresentationSettings.shake();
        event.setPitch(event.getPitch()-kick);
        event.setRoll(event.getRoll()+kick*.42f);
    }
    public static int active(){return SCENES.size();}
    public static void accept(VehicleDestructionPayload p){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null||!p.valid())return;
        if(world!=mc.level){clear();world=mc.level;}
        if(mc.player.position().distanceToSqr(p.x(),p.y(),p.z())>128*128)return;
        var key=new Receipt(p.actor(),p.tick());if(SEEN.containsKey(key))return;
        while(SEEN.size()>=64)SEEN.remove(SEEN.keySet().iterator().next());SEEN.put(key,world.getGameTime());
        while(SCENES.size()>=VehicleDestruction.MAX_SCENES)SCENES.removeFirst();
        SCENES.addLast(new Scene(p,world.getGameTime()));received++;
    }
    private static void clear(){SCENES.clear();SEEN.clear();MESHES.clear();SURFACES.clear();TERRAIN.begin(null);world=null;}
    @SubscribeEvent public static void unload(net.minecraftforge.event.level.LevelEvent.Unload event){if(event.getLevel()==world)clear();}
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ClientTickEvent event){
        if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();
        if(mc.level!=world){clear();world=mc.level;}
        if(world==null||mc.isPaused()||mc.player==null)return;
        long now=world.getGameTime();
        SEEN.values().removeIf(t->now<t||now-t>VehicleDestruction.wreckTicks(Chassis.UAV)+40);
        SCENES.removeIf(s->now<s.start||now-s.start>=VehicleDestruction.wreckTicks(s.kind));
        if(SCENES.isEmpty())return;
        TERRAIN.begin(world);
        for(var s:SCENES)s.advance((int)(now-s.start));
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES)return;
        var mc=Minecraft.getInstance();
        if(world==null||mc.level!=world||SCENES.isEmpty())return;
        var stack=event.getPoseStack();
        var camera=event.getCamera().getPosition();
        boolean sun=ShaderPackCompat.shadowPass();
        var buffers=sun?mc.renderBuffers().bufferSource():ShaderPackCompat.buffers();
        float partial=event.getPartialTick();
        Vec3 focus=camera;
        if(mc.player!=null&&event.getCamera().getEntity()==mc.player&&event.getCamera().isDetached()
                &&!mc.player.isPassenger()){
            var head=mc.player.getEyePosition(partial);
            if(head.distanceToSqr(camera)<=8*8)focus=head;
        }
        var frustum=sun?null:event.getFrustum();
        for(var s:SCENES){
            float age=(world.getGameTime()-s.start)+partial;
            float fade=VehicleDestruction.fade(s.kind,age);
            double distance=s.origin.distanceToSqr(camera);
            if(fade<=0||distance>128*128)continue;
            var at=BlockPos.containing(s.origin.add(0,1,0));
            if(!world.hasChunkAt(at))continue;
            int light=LevelRenderer.getLightColor(world,at);
            float detonation=age-s.wreck.breakup().burst();
            float flash=s.wet||detonation<0?0:Math.max(0,1-detonation/6);
            if(flash>0)light=(light&0xffff0000)|Math.max(light&0xffff,(int)(240*flash));
            float soot=Math.min(1,age/29f);
            float hullVisibility=1;
            var parts=s.wreck.components();
            boolean solid=false,blended=false;
            for(int i=0;i<parts.size();i++){
                var b=parts.get(i).body();
                float visible=b.visibility(camera,focus,partial);
                if(b==s.wreck.hull())hullVisibility=visible;
                // Off-screen steel can be expensive in a shader pack. Test the
                // individual moving component, never the original explosion site.
                // Keep debris, smoke, ground shadows, impacts and simulation live.
                if(frustum!=null&&!frustum.isVisible(b.renderBounds(partial))){
                    s.opacity[i]=0;
                    continue;
                }
                float opacity=s.opacity[i]=visible*fade;
                if(opacity>=1)solid=true;
                else if(opacity>=1f/255)blended=true;
            }
            // Keep solid armour in the depth pass. Iris can composite the
            // ground through an opaque mesh if it shares the smoke pass.
            // Only a near-camera or expiring component needs alpha blending.
            for(int pass=0;pass<2;pass++){
                boolean opaque=pass==0;
                if(opaque ? !solid : sun || !blended)continue;
                var type=opaque?RenderType.entityCutoutNoCull(s.texture):RenderType.entityTranslucent(s.texture);
                var out=buffers.getBuffer(type);
                // AFTER_ENTITIES runs after BattleFrames closes the normal
                // scene batch. Submit all compatible pieces of this material
                // together, before the translucent pass or its sort begins.
                try(var page=ShaderQuads.beginEntity(type,out)){
                    for(int i=0;i<parts.size();i++){
                        float opacity=s.opacity[i];
                        if(opacity<1f/255||opaque!=(opacity>=1))continue;
                        var c=parts.get(i);
                        var b=c.body();
                        float dark=soot*(s.wet?.65f:1)*(b==s.wreck.hull()?1:.78f);
                        int red=Math.min(255,(int)(242-dark*108+flash*42)),green=(int)(236-dark*111-38*flash),blue=(int)(230-dark*106-88*flash);
                        stack.pushPose();
                        try{
                            VehicleWreckPose.apply(stack,b,camera,partial);
                            if (!(out instanceof com.mojang.blaze3d.vertex.BufferBuilder)
                                    || !SURFACES.computeIfAbsent(c.mesh(),WreckSurface::bake)
                                            .draw(stack.last(),out,page,light,OverlayTexture.NO_OVERLAY,red/255f,green/255f,blue/255f,opacity)) {
                                ShaderQuads.beforeVanilla(out);
                                c.mesh().render(stack,out,light,OverlayTexture.NO_OVERLAY,red/255f,green/255f,blue/255f,opacity);
                            }
                        }finally{stack.popPose();}
                    }
                }
                buffers.endBatch(type);
            }
            // Keep real armour shadows. Never draw smoke, fire or a second shadow decal in the sun pass.
            if(sun)continue;
            if(!s.wet&&distance<64*64){
                var shadow=RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);
                s.shadows.render(stack,buffers.getBuffer(shadow),camera,fade);
                buffers.endBatch(shadow);
            }
            s.effects.render(mc,stack,buffers,camera,partial,age,fade,light,s.wet,distance<64*64,hullVisibility);
        }
    }
    private VehicleDestructionVisuals(){}
}
