package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.NativeInfection;
import com.codex.blacklight.registry.ModEntities;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.model.EntityModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/** The native renderer retains its own animation and equipment. Tissue is fitted to
 * its actual posed ModelParts using the same growth pipeline as converted hosts. */
public final class NativeInfectionVisuals {
    private static final Map<Mob,BlacklightInfectedHost> VIEWS=new WeakHashMap<>();
    private static final Map<Mob,Float> CLIENT_SCALE=new WeakHashMap<>();
    private static java.lang.ref.WeakReference<net.minecraft.world.level.Level> lastLevel=new java.lang.ref.WeakReference<>(null);
    private static final EntityModel<Mob> ENVELOPE_MODEL=new EntityModel<>() {
        @Override public void setupAnim(Mob entity,float limbSwing,float limbSwingAmount,float ageInTicks,float netHeadYaw,float headPitch){}
        @Override public void renderToBuffer(PoseStack poseStack,com.mojang.blaze3d.vertex.VertexConsumer vertexConsumer,int packedLight,int packedOverlay,float red,float green,float blue,float alpha){}
    };
    private NativeInfectionVisuals() {}
    public static void combat(net.minecraft.world.entity.Entity entity,PoseStack stack,net.minecraft.client.renderer.MultiBufferSource buffers,float partial,int light){
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass())return;
        if(entity instanceof Mob mob&&!(mob instanceof BlacklightInfectedHost)&&!mob.isRemoved()&&mob.level().isClientSide&&NativeInfection.active(mob))
            InfectionCombatVisuals.nativeMob(mob,partial,stack,buffers,light);
    }
    public static final class BreathScope implements AutoCloseable {
        private final PoseStack stack;private final PoseStack.Pose baseline;
        private BreathScope(Mob mob,PoseStack stack,float partial){
            this.stack=stack;baseline=stack.last();stack.pushPose();
            float bodyScale=NativeInfection.bodyScale(mob);
            if(Math.abs(CLIENT_SCALE.getOrDefault(mob,1F)-bodyScale)>.02F){
                CLIENT_SCALE.put(mob,bodyScale);mob.refreshDimensions();
            }
            if(bodyScale>1.001F)stack.scale(bodyScale,bodyScale,bodyScale);
            var genes=com.codex.blacklight.infection.NativeTissue.inheritance(mob);
            if(!mob.isSleeping()&&mob.deathTime==0&&mob.isAlive()&&!"ground".equals(com.codex.blacklight.infection.TissueActions.family(mob))
                    &&com.codex.blacklight.infection.TissueChimera.apexTier(genes)>=2
                    &&com.codex.blacklight.infection.TissueChimera.apexArchetype(com.codex.blacklight.infection.ColossusArchetypeCombat.hostPlan(mob),genes)==com.codex.blacklight.infection.TissueChimera.ARCHETYPE_SERAPH){
                double hover=.28+.08*Math.sin((mob.tickCount+partial)*.08);
                stack.translate(0,hover,0);
            }
            long age=NativeInfection.age(mob);
            if(!mob.isSleeping()&&mob.deathTime==0&&age>=6000){
                float beat=TissueShading.heartbeat(mob.level().getGameTime()+partial,(mob.getUUID().getLeastSignificantBits()&1023)/1023F);
                float breath=1F+.018F*beat*com.codex.blacklight.infection.TissueGrowth.progress(age);
                stack.scale(breath,1F/(float)Math.sqrt(breath),breath);
            }
        }
        @Override public void close(){while(stack.last()!=baseline)stack.popPose();}
    }
    public static BreathScope breath(net.minecraft.world.entity.Entity entity,PoseStack stack,float partial){
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass())return null;
        if(entity instanceof Mob mob&&!(mob instanceof BlacklightInfectedHost)&&!mob.isRemoved()&&mob.level().isClientSide
                &&NativeInfection.active(mob)&&(NativeInfection.bodyScale(mob)>1.001F||(!mob.isSleeping()&&mob.deathTime==0&&NativeInfection.age(mob)>=6000)))
            return new BreathScope(mob,stack,partial);
        return null;
    }
    public static void vascular(net.minecraft.world.entity.Entity entity,PoseStack stack,net.minecraft.client.renderer.MultiBufferSource buffers,float partial,int light){
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass())return;
        if(entity instanceof Mob mob&&!(mob instanceof BlacklightInfectedHost)&&!mob.isRemoved()&&mob.level().isClientSide&&NativeInfection.active(mob))
            TissueVascularFx.render(mob,com.codex.blacklight.infection.NativeTissue.snapshot(mob).getCompound("Vascular"),partial,stack,buffers,light);
    }
    public static net.minecraft.client.renderer.MultiBufferSource buffers(net.minecraft.client.renderer.MultiBufferSource source){return new InfectedSkinBuffers(source);}
    /** Scoped around the actual source renderer, including Gecko/custom paths. */
    public static final class CompetitionScene implements AutoCloseable {
        private final PoseStack stack;private final PoseStack.Pose baseline;
        private final net.minecraft.client.renderer.MultiBufferSource source;
        private CompetitionScene(Mob mob,PoseStack stack,net.minecraft.client.renderer.MultiBufferSource buffers,float partial,int light){
            this.stack=stack;baseline=stack.last();stack.pushPose();boolean retained=false;
            try{
                TissueCompetitionFx.render(mob,partial,stack,buffers,light);
                source=TissueCompetitionFx.prey(mob)?new CannibalCoverBuffers(buffers,mob,stack,partial,TissueCompetitionFx.started(mob)):buffers;
                TissueCompetitionFx.apply(mob,partial,stack);retained=true;
            }finally{if(!retained)while(stack.last()!=baseline)stack.popPose();}
        }
        public net.minecraft.client.renderer.MultiBufferSource buffers(){return source;}
        @Override public void close(){while(stack.last()!=baseline)stack.popPose();}
    }
    public static CompetitionScene competition(net.minecraft.world.entity.Entity entity,PoseStack stack,
            net.minecraft.client.renderer.MultiBufferSource buffers,float partial,int light){
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass())return null;
        return entity instanceof Mob mob&&!(mob instanceof BlacklightInfectedHost)&&!mob.isRemoved()
                &&mob.level().isClientSide&&TissueCompetitionFx.active(mob)?new CompetitionScene(mob,stack,buffers,partial,light):null;
    }
    private static final ClassValue<java.util.Optional<java.lang.reflect.Field>> MODELS=new ClassValue<>() {
        @Override protected java.util.Optional<java.lang.reflect.Field> computeValue(Class<?> type){
            for(Class<?> c=type;c!=null&&c!=Object.class;c=c.getSuperclass())
                for(var field:c.getDeclaredFields())
                    if(!java.lang.reflect.Modifier.isStatic(field.getModifiers())&&EntityModel.class.isAssignableFrom(field.getType())&&field.trySetAccessible())
                        return java.util.Optional.of(field);
            return java.util.Optional.empty();
        }
    };
    private static volatile java.util.List<NativeVisualAdapter> ADAPTERS=java.util.List.of(new GeoNativeVisualAdapter());
    /** Shared by native mobs and the detached render proxies of converted hosts. */
    static NativeVisualAdapter.Binding bindAdapter(Mob mob,net.minecraft.client.renderer.entity.EntityRenderer<?> renderer,
                                                    PoseStack stack,float partial){
        for(var adapter:ADAPTERS){
            try{
                var binding=adapter.bind(mob,renderer,stack,partial);
                if(binding!=null)return binding;
            }catch(RuntimeException|LinkageError unsupported){
                // Keep the original renderer when the optional geometry API is absent.
            }
        }
        return null;
    }
    public static synchronized void register(NativeVisualAdapter adapter){
        java.util.Objects.requireNonNull(adapter);java.util.Objects.requireNonNull(adapter.id());
        if(ADAPTERS.size()>=24||ADAPTERS.stream().anyMatch(a->a.id().equals(adapter.id())))throw new IllegalArgumentException("Duplicate or excessive native visual adapter: "+adapter.id());
        var next=new java.util.ArrayList<>(ADAPTERS);next.add(adapter);ADAPTERS=java.util.List.copyOf(next);
    }
    public static void maintainWorld(net.minecraft.world.level.Level level){
        if(lastLevel.get()!=level){invalidateModels();lastLevel=new java.lang.ref.WeakReference<>(level);}
    }
    public static void invalidateModels(){AdaptiveTissueRig.clear();VIEWS.clear();CLIENT_SCALE.clear();GeoNativeVisualAdapter.clearModelCache();CitadelNativeGeometry.clearCache();}
    public static final class Frame implements AutoCloseable {
        private final InfectedMorphology tissue;private final NativeVisualAdapter.Scope geometry;
        Frame(InfectedMorphology tissue,NativeVisualAdapter.Scope geometry){this.tissue=tissue;this.geometry=geometry;}
        @Override public void close(){try{tissue.close();}finally{geometry.close();}}
    }
    private static final ClassValue<Boolean> OVERRIDES_RENDER=new ClassValue<>(){
        @Override protected Boolean computeValue(Class<?> type){
            try{
                for(var c=type;c!=null&&c!=net.minecraft.client.renderer.entity.LivingEntityRenderer.class;c=c.getSuperclass()){
                    if(c.getName().startsWith("net.minecraft."))continue;
                    for(var m:c.getDeclaredMethods()){
                        if(m.isSynthetic()||m.getReturnType()!=void.class||m.getParameterCount()!=6)continue;
                        var p=m.getParameterTypes();
                        if(LivingEntity.class.isAssignableFrom(p[0])&&p[1]==float.class&&p[2]==float.class
                                &&p[3]==PoseStack.class&&p[4]==net.minecraft.client.renderer.MultiBufferSource.class&&p[5]==int.class)return true;
                    }
                }
            }catch(SecurityException|LinkageError unsupported){return false;}
            return false;
        }
    };
    @SuppressWarnings({"rawtypes","unchecked"})
    public static Frame beginCustom(net.minecraft.world.entity.Entity entity,net.minecraft.client.renderer.entity.EntityRenderer<?> renderer,
            PoseStack stack,float partial){
        if(!(entity instanceof Mob mob)||!NativeInfection.active(mob))return null;
        if(renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?,?> living){
            // Foreign renderers may implement the entire pipeline themselves.
            // Bind at dispatch in that case. A delegated super.render reuses
            // this context and its wrapped buffer instead of layering it twice.
            if(!OVERRIDES_RENDER.get(renderer.getClass()))return null;
            var ctx=begin(mob,living.getModel(),()->((net.minecraft.client.renderer.entity.EntityRenderer)renderer).getTextureLocation(entity),stack,partial);
            return ctx==null?null:new Frame(ctx,NativeVisualAdapter.Scope.NONE);
        }
        maintainWorld(mob.level());
        NativeVisualAdapter.Binding selected=bindAdapter(mob,renderer,stack,partial);
        if(selected==null){
            var field=MODELS.get(renderer.getClass());
            if(field.isPresent()){
                try{
                    var model=(EntityModel<?>)field.get().get(renderer);
                    if(model!=null)selected=new NativeVisualAdapter.Binding(model,((net.minecraft.client.renderer.entity.EntityRenderer)renderer).getTextureLocation(entity),NativeVisualAdapter.Scope.NONE);
                }catch(IllegalAccessException|RuntimeException ignored){}
            }
        }
        if(selected==null){
            ResourceLocation tex=null;
            try{tex=((net.minecraft.client.renderer.entity.EntityRenderer)renderer).getTextureLocation(entity);}catch(RuntimeException ignored){}
            selected=new NativeVisualAdapter.Binding(ENVELOPE_MODEL,tex!=null?tex:ConsumedMobVisuals.WHITE,NativeVisualAdapter.Scope.NONE);
        }
        var binding=selected;boolean retained=false;
        try{
            var tissue=begin(mob,binding.model(),binding::texture,stack,partial);
            if(tissue==null)return null;
            retained=true;return new Frame(tissue,binding.scope());
        }finally{if(!retained)binding.scope().close();}
    }
    public static InfectedMorphology begin(LivingEntity entity,EntityModel<?> model,java.util.function.Supplier<ResourceLocation> skin,
            PoseStack stack,float partial) {
        if(entity==null||CrowdSkin.bound(entity)||InfectedMorphology.boundTo(entity)||model==null||skin==null||stack==null||entity.isRemoved()||com.codex.blacklight.client.ShaderPackCompat.shadowPass())return null;
        maintainWorld(entity.level());
        if (!(entity instanceof Mob mob) || !entity.level().isClientSide || !NativeInfection.active(entity)) {
            if(entity instanceof Mob mob)VIEWS.remove(mob);
            return null;
        }
        var view=VIEWS.get(mob);
        if(view==null){
            view=ModEntities.INFECTED_HOST.get().create(mob.level());
            if(view==null)return null;
            VIEWS.put(mob,view);
        }
        ResourceLocation texture=null;
        try{texture=skin.get();}catch(RuntimeException ignored){}
        if(texture==null)texture=ConsumedMobVisuals.WHITE;
        view.sampleNativeVisual(mob);
        var effective=CitadelNativeGeometry.adapt(model);
        return new InfectedMorphology(view,mob,effective,texture,stack.last(),partial,new org.joml.Matrix4f(stack.last().pose()));
    }
}
