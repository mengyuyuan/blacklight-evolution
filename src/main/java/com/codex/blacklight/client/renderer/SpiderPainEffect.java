package com.codex.blacklight.client.renderer;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.combat.SpiderActions;
import com.codex.blacklight.combat.SpiderPainBeam;
import com.codex.blacklight.entity.EncounterMob;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/** Refract the rendered world inside the visible volume of each mouth blast. */
@net.neoforged.fml.common.EventBusSubscriber(modid="blacklight",value=net.neoforged.api.distmarker.Dist.CLIENT)
public final class SpiderPainEffect {
    private static final java.util.Map<Integer,net.minecraft.world.entity.Entity> WATCHED=new java.util.HashMap<>();
    @net.neoforged.bus.api.SubscribeEvent
    public static void onJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event){
        if(!event.getLevel().isClientSide()||!Minecraft.getInstance().isSameThread())return;
        var entity=event.getEntity();
        if(entity instanceof com.codex.blacklight.combat.PlayerGazeField||entity instanceof EncounterMob)WATCHED.put(entity.getId(),entity);
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void onLeave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event){
        if(!event.getLevel().isClientSide()||!Minecraft.getInstance().isSameThread())return;
        WATCHED.remove(event.getEntity().getId());
    }
    private record Pulse(Vec3 start, Vec3 end, float radius, float strength, float age, GoddessBubbleRenderer.Shell shell, float sonicCos,boolean thermal) {
        Pulse(Vec3 start,Vec3 end,float radius,float strength,float age,GoddessBubbleRenderer.Shell shell,float sonicCos){
            this(start,end,radius,strength,age,shell,sonicCos,false);
        }
        Pulse(Vec3 start,Vec3 end,float radius,float strength,float age,GoddessBubbleRenderer.Shell shell){
            this(start,end,radius,strength,age,shell,-1F);
        }
    }
    private static final LinkedHashMap<Integer,Pulse> pending = new LinkedHashMap<>();
    private static PostChain chain;
    private static int width = -1, height = -1;
    private static boolean failed;
    private static long lastVisible;
    private static long heatDepthFrame = -1;
    private SpiderPainEffect() {}

    static void collect(EncounterMob boss, float partial) {
        if (!boss.spider.live()) return;
        lastVisible = System.nanoTime();
        if (boss.spider.actions.move() != SpiderActions.Move.MOUTH_BEAM) return;
        float age = boss.spider.actions.age(partial);
        float opening = SpiderPainBeam.opening(age);
        if (opening < .01F || age >= SpiderPainBeam.SHUT + 7) return;
        var lane = SpiderPainBeam.lane(boss, partial);
        boolean charge = age < SpiderPainBeam.FIRE;
        float radius = charge ? 2.0F * opening : (float)lane.radius() * 1.32F;
        if (radius < .02F) return;
        Vec3 end = charge ? lane.mouth() : lane.end();
        pending.put(boss.getId(), new Pulse(lane.mouth(), end, radius, opening * (charge ? .78F : 1F), age,null));
    }

    static void shell(int id,GoddessBubbleRenderer.Shell shape,float strength,float age){
        lastVisible=System.nanoTime();
        float bound=(float)Math.max(shape.axes().x,Math.max(shape.axes().y,shape.axes().z))*1.40F;
        pending.put(id,new Pulse(shape.center(),shape.center(),bound,strength,age,shape));
    }

    // A volley incurs at most one extra world pass. Keep the most visible hot front.
    private static final int HEAT_KEY=Integer.MIN_VALUE;
    static void warmHeat(){
        if(!failed&&com.codex.blacklight.config.GunplayClientConfig.HEAT_DISTORTION.get()>0)lastVisible=System.nanoTime();
    }
    static void heat(Vec3 center,double radius,double age,double distanceSquared) {
        if(failed||age<0||age>=36||distanceSquared>108*108)return;
        float strength=(float)(com.codex.blacklight.config.GunplayClientConfig.HEAT_DISTORTION.get()
                *Math.min(1,Math.max(0,(108-Math.sqrt(distanceSquared))/36)));
        if(strength<.01f)return;
        var previous=pending.get(HEAT_KEY);
        if(previous!=null){
            var camera=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            if(previous.strength()/(1+previous.start().distanceToSqr(camera))>=strength/(1+distanceSquared))return;
        }
        warmHeat();
        pending.put(HEAT_KEY,new Pulse(center,center,(float)radius,strength,(float)age,null,-1F,true));
    }

    private static void vector(String name,Vector3f v){
        uniform(name+"X",v.x);uniform(name+"Y",v.y);uniform(name+"Z",v.z);
    }

    public static void reset() {
        pending.clear();
        WATCHED.clear();
        lastVisible = 0;
        release();
        failed = false;
    }

    private static void release() {
        heatDepthFrame = -1;
        if (chain == null) return;
        chain.close(); chain = null;
        width = height = -1;
        Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
    }

    private static void prepareChain(Minecraft mc) throws java.io.IOException {
        var main=mc.getMainRenderTarget();
        if (chain == null) {
            chain = new PostChain(mc.getTextureManager(), mc.getResourceManager(), main,
                    ResourceLocation.fromNamespaceAndPath("blacklight", "shaders/post/greene_refraction.json"));
            width = height = -1;
        }
        if (width != main.width || height != main.height) {
            width = main.width; height = main.height;
            chain.resize(width, height);
        }
    }

    /** Shader packs can composite the hand with the world, then clear depth before the HUD.
     * Borrow the existing swap target's depth attachment until our first pass overwrites it.
     * No CPU readback or extra full-resolution render target is needed. */
    public static void preserveHeatDepth(){
        heatDepthFrame=-1;
        if(failed||!pending.containsKey(HEAT_KEY)||!com.codex.blacklight.client.ShaderPackCompat.active())return;
        var mc=Minecraft.getInstance();
        var main=mc.getMainRenderTarget();
        int draw=GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int read=GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER_BINDING);
        try{
            prepareChain(mc);
            var swap=chain.getTempTarget("swap");
            if(swap==null||swap.width!=main.width||swap.height!=main.height)return;
            if(main.isStencilEnabled()&&!swap.isStencilEnabled())swap.enableStencil();
            if(swap.isStencilEnabled()!=main.isStencilEnabled())return;
            swap.copyDepthFrom(main);
            heatDepthFrame=com.codex.blacklight.client.ShaderPackCompat.renderFrame();
        }catch(Exception ex){
            failed=true;
            release();
            BlacklightNeoMod.LOGGER.error("Thermal refraction could not prepare the scene depth",ex);
        }finally{
            com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER,read);
            com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER,draw);
        }
    }

    public static boolean hasPendingWork(){
        if(!pending.isEmpty()||!WATCHED.isEmpty()||com.codex.blacklight.client.GazeInput.preview()||chain!=null)return true;
        return lastVisible!=0&&!failed&&(System.nanoTime()-lastVisible)<=2_000_000_000L;
    }
    public static void finishFrame(Matrix4f view, Matrix4f projection, Vec3 camera, float partial) {
        // The camera may see the trapped player while Greene herself is outside its frustum.
        var level=Minecraft.getInstance().level;
        if(level!=null && com.codex.blacklight.client.GazeInput.preview() && Minecraft.getInstance().player!=null){
            var p=Minecraft.getInstance().player;
            GoddessBubbleRenderer.playerField(-1,com.codex.blacklight.combat.PlayerGazeField.aim(p,partial),partial,null,true);
        }
        if(level!=null){
            WATCHED.values().removeIf(e->e.isRemoved()||e.level()!=level);
            for(var entity:WATCHED.values())
                if(entity instanceof com.codex.blacklight.combat.PlayerGazeField field){
                    GoddessBubbleRenderer.playerField(field.getId(),field.position(),field.age(partial),field.victim(),false);
                }else if(entity instanceof EncounterMob boss && boss.goddess.active()){
                    GoddessBubbleRenderer.collect(boss,partial);
                    var attack=boss.goddess.attacks;
                    if(attack.move()!=com.codex.blacklight.combat.GoddessAttacks.Move.SONIC_CRY || !attack.terrain.ready())continue;
                    float age=attack.age(partial);
                    int i=age<com.codex.blacklight.combat.GoddessTerrainCast.HOWL?0:1;
                    float r=com.codex.blacklight.combat.GoddessTerrainCast.soundRadius(age,i);
                    var m=attack.terrain.mouth(i);var axis=attack.terrain.axis(i);
                    if(r<.4 || r>com.codex.blacklight.combat.GoddessTerrainCast.soundReach(i)+4 || axis.lengthSqr()<.5)continue;
                    lastVisible=System.nanoTime();
                    pending.put(boss.getId(),new Pulse(m,m.add(axis),r,.86F,age,null,(float)Math.cos(com.codex.blacklight.combat.GoddessTerrainCast.soundAngle(i))));
                }
        }
        if (pending.isEmpty()) {
            if (lastVisible == 0 || System.nanoTime() - lastVisible > 2_000_000_000L) { release(); return; }
            if (chain != null || failed) return;
            // Compile and prime the driver while the shell is idle, before players have to dodge the first cast.
        }
        var pulses = new java.util.ArrayList<Pulse>(pending.size());
        var heat=pending.remove(HEAT_KEY);
        if(heat!=null)pulses.add(heat);
        pulses.addAll(pending.values());
        pending.clear();
        if (failed) return;
        // AFTER_LEVEL follows the shader pack's world composite and precedes vanilla's hand depth clear.
        // Use that colour/depth pair even in F1, where the GUI callback may be skipped.
        apply(pulses, view, projection, camera, partial);
    }

    private static Vector3f toView(Vec3 point, Vec3 camera, Matrix4f view) {
        return view.transformPosition(point.subtract(camera).toVector3f());
    }

    private static void uniform(String name, float value) {
        chain.setUniform(name, value);
    }

    private static void apply(List<Pulse> pulses, Matrix4f view, Matrix4f proj, Vec3 camera, float partial) {
        var mc = Minecraft.getInstance();
        var main = mc.getMainRenderTarget();
        if (GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING) != main.frameBufferId) return;
        var previousProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND), test = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean saved = false;
        try {
            mc.renderBuffers().bufferSource().endBatch();
            prepareChain(mc);
            saved = com.codex.blacklight.client.ClientSharedDepthBuffer.save(main);
            uniform("ProjX", proj.m00()); uniform("ProjY", proj.m11());
            uniform("OffsetX", proj.m20()); uniform("OffsetY", proj.m21());
            uniform("DepthA", proj.m22()); uniform("DepthB", proj.m32());
            if (pulses.isEmpty()) {
                uniform("Strength", 0);
                RenderSystem.disableBlend();
                RenderSystem.disableDepthTest();
                RenderSystem.resetTextureMatrix();
                chain.process(partial);
                com.codex.blacklight.client.ClientSharedDepthBuffer.restore(main);
            }
            for (var pulse : pulses) {
                if(pulse.thermal()&&heatDepthFrame==com.codex.blacklight.client.ShaderPackCompat.renderFrame()){
                    main.copyDepthFrom(chain.getTempTarget("swap"));
                    heatDepthFrame=-1;
                }
                var start = toView(pulse.start(), camera, view);
                var end = toView(pulse.end(), camera, view);
                var shell=pulse.shell();
                uniform("Inward",pulse.thermal()?3F:pulse.sonicCos()>=0?2F:shell==null?0F:1F);
                if(pulse.thermal()){
                    vector("Up",view.transformDirection(new Vector3f(0,1,0)));
                    vector("Right",view.transformDirection(new Vector3f(1,0,0)));
                }
                if(pulse.sonicCos()>=0)uniform("Contact",pulse.sonicCos());
                if(shell!=null){
                    vector("Axis",shell.axes().toVector3f());
                    vector("Right",view.transformDirection(shell.right().toVector3f()));
                    vector("Up",view.transformDirection(new Vector3f(0,1,0)));
                    vector("PalmR",view.transformDirection(shell.palmR().toVector3f()));
                    vector("PalmL",view.transformDirection(shell.palmL().toVector3f()));
                    vector("Knee",view.transformDirection(shell.knee().toVector3f()));
                    vector("Shoulder",view.transformDirection(shell.shoulder().toVector3f()));
                    uniform("Contact",shell.contact());uniform("Fracture",shell.rupture());
                }
                uniform("Ax", start.x); uniform("Ay", start.y); uniform("Az", start.z);
                uniform("Bx", end.x); uniform("By", end.y); uniform("Bz", end.z);
                uniform("Radius", pulse.radius()); uniform("Strength", pulse.strength()); uniform("Age", pulse.age());
                RenderSystem.disableBlend();
                RenderSystem.disableDepthTest();
                RenderSystem.resetTextureMatrix();
                chain.process(partial);
                com.codex.blacklight.client.ClientSharedDepthBuffer.restore(main);
            }
        } catch (Exception ex) {
            failed = true;
            BlacklightNeoMod.LOGGER.error("Greene mouth refraction could not render", ex);
            if (saved) com.codex.blacklight.client.ClientSharedDepthBuffer.restore(main);
            release();
        } finally {
            main.bindWrite(true);
            RenderSystem.setProjectionMatrix(previousProjection, sorting);
            RenderSystem.depthMask(depthWrite);
            RenderSystem.defaultBlendFunc();
            if (test) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
        }
    }
}
