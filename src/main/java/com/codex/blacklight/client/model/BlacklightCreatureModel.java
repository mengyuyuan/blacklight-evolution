package com.codex.blacklight.client.model;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.model.GeoModel;
import java.util.function.Function;
public final class BlacklightCreatureModel<T extends LivingEntity & GeoEntity> extends GeoModel<T> {
    private final Function<T,String> asset;
    public BlacklightCreatureModel(Function<T,String> asset){this.asset=asset;}
    // A renderer usually sees the same species many times in the shadow and
    // main passes. Resolve its key for every actor, cache only the resource names.
    private record Assets(String name,ResourceLocation model,ResourceLocation texture,ResourceLocation animation){
        Assets(String name){
            this(name,ResourceLocation.fromNamespaceAndPath("blacklight","geo/"+name+"_mc.geo.json"),
                    ResourceLocation.fromNamespaceAndPath("blacklight","textures/entity/"+name+"_mc.png"),
                    ResourceLocation.fromNamespaceAndPath("blacklight","animations/"+name+".animation.json"));
        }
    }
    private Assets last;
    private Assets resources(T entity){
        String name=asset.apply(entity);
        var match=last;
        if(match!=null&&java.util.Objects.equals(match.name,name))return match;
        return last=new Assets(name);
    }
    @Override public ResourceLocation getModelResource(T entity){return resources(entity).model;}
    @Override public ResourceLocation getTextureResource(T entity){return resources(entity).texture;}
    @Override public ResourceLocation getAnimationResource(T entity){return resources(entity).animation;}
    private static java.util.Set<ResourceLocation> numericClips=java.util.Set.of();

    /** GeckoLib normally binds world, motion and health queries once per pass.
     * Only the three bundled numeric animation sets can bypass those suppliers.
     * Check the active JSON at every reload and keep the default for overlays,
     * expressions, unknown models and malformed resources. */
    public static void prepareClips(net.minecraft.server.packs.resources.ResourceManager resources){
        numericClips=java.util.Set.of();
        if(resources==null||Boolean.getBoolean("blacklight.fullAnimationQueries"))return;
        var ready=new java.util.HashSet<ResourceLocation>();
        for(String kind:new String[]{"blacklight_stalker","blacklight_spitter","blacklight_brute"}){
            var key=new Assets(kind).animation();
            try{
                var stack=resources.getResourceStack(key);
                if(stack.size()!=1)continue;
                try(var reader=stack.get(0).openAsReader()){
                    var json=com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
                    if(numericAnimations(json.get("animations"),0))ready.add(key);
                }
            }catch(java.io.IOException|RuntimeException unsupported){
                com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Keeping animation queries for {}",key,unsupported);
            }
        }
        numericClips=java.util.Set.copyOf(ready);
        com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Prepared {} numeric creature animation sets",ready.size());
    }

    static boolean numericAnimations(com.google.gson.JsonElement node,int depth){
        if(node==null||depth>12)return false;
        if(node.isJsonObject()){
            var values=node.getAsJsonObject().entrySet();
            if(values.isEmpty())return false;
            for(var entry:values)if(!numericAnimations(entry.getValue(),depth+1))return false;
            return true;
        }
        if(depth==0)return false;
        if(node.isJsonArray()){
            if(node.getAsJsonArray().isEmpty())return false;
            for(var item:node.getAsJsonArray())if(!numericAnimations(item,depth+1))return false;
            return true;
        }
        if(!node.isJsonPrimitive())return false;
        var value=node.getAsJsonPrimitive();
        return value.isBoolean()||value.isNumber()&&Double.isFinite(value.getAsDouble());
    }

    @Override public void applyMolangQueries(software.bernie.geckolib.animation.AnimationState<T> state,double time){
        T entity=state.getAnimatable();
        if(entity instanceof com.codex.blacklight.entity.BlacklightMutant
                &&numericClips.contains(getAnimationResource(entity)))return;
        super.applyMolangQueries(state,time);
    }
    /** Heartbeat swell of the bulb, and the crown flaps peeling open while a brood hatches. */
    private void hive(com.codex.blacklight.entity.BlacklightHive hive,float partial){
        float t=(hive.tickCount+partial)*1.6F;float beat=(float)Math.pow(Math.max(0,Math.sin(t*.16F)),6)+.5F*(float)Math.pow(Math.max(0,Math.sin(t*.16F-.9F)),8);
        float age=hive.hatchAge(partial);float open=age<0||age>50?0:age<hive.RELEASE_TICK?age/hive.RELEASE_TICK:age>20?(50-age)/30F:1;
        var torso=getAnimationProcessor().getBone("torso");
        float ripe=.6F+.9F*hive.growth();
        if(torso!=null){float s=1+.05F*ripe*beat;torso.setScaleX(s);torso.setScaleZ(s);torso.setScaleY(1+.035F*ripe*beat);}
        for(int i=0;i<6;i++){var petal=getAnimationProcessor().getBone("petal"+i);if(petal==null)continue;
            double a=i*Math.PI/3;float tilt=.12F*beat+1.1F*open;
            // Tip each flap outward around the horizontal axis tangent to the rim.
            petal.setRotX((float)(Math.sin(a)*tilt));petal.setRotZ((float)(-Math.cos(a)*tilt));}
    }
    @Override public void setCustomAnimations(T entity,long instance,software.bernie.geckolib.animation.AnimationState<T> state){
        super.setCustomAnimations(entity,instance,state);
        com.codex.blacklight.client.animation.NativeReceiverPose.resetRoot(this);
        if(entity instanceof com.codex.blacklight.entity.BlacklightHive hive){hive(hive,state.getPartialTick());return;}
        if(entity instanceof com.codex.blacklight.entity.EncounterMob mob)EncounterPose.apply(this,mob,state.getPartialTick());
        if(entity instanceof com.codex.blacklight.entity.MilitaryUav drone){EncounterPose.drone(this,drone,state.getPartialTick());return;}
        if(entity instanceof com.codex.blacklight.entity.BlacklightMutant mutant&&mutant.committedAttack()){
            var table=com.codex.blacklight.combat.CreaturePoseTable.mutant(mutant.kind().name());
            var pose=mutant.attackPose(state.getPartialTick());
            for(int i=0;i<table.bones.length;i++){
                var bone=getAnimationProcessor().getBone(table.bones[i]);if(bone==null)continue;
                var p=pose[i];bone.updateRotation(p[0],p[1],p[2]);bone.setPosX(p[3]);bone.setPosY(p[4]);bone.setPosZ(p[5]);
                if(p.length>=9){bone.setScaleX(p[6]);bone.setScaleY(p[7]);bone.setScaleZ(p[8]);}
            }
        }
        if(entity instanceof com.codex.blacklight.entity.BlacklightMutant mutant&&com.codex.blacklight.client.animation.BruteHitPose.apply(this,mutant,state.getPartialTick()))return;
        var mounted=com.codex.blacklight.registry.ModAttachments.peekData(entity,com.codex.blacklight.registry.ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY);
        if(com.codex.blacklight.combat.ConsumeSequence.bruteMount(entity)&&com.codex.blacklight.combat.ConsumeSequence.mountedStage(mounted.stage())){
            var table=com.codex.blacklight.combat.CreaturePoseTable.BRUTE;
            var pose=com.codex.blacklight.combat.BruteMountedBody.pose(mounted,entity.level().getGameTime(),state.getPartialTick(),entity.tickCount);
            for(int i=0;i<table.bones.length;i++){var b=getAnimationProcessor().getBone(table.bones[i]);if(b==null)continue;var p=pose[i];
                b.updateRotation(p[0],p[1],p[2]);b.setPosX(p[3]);b.setPosY(p[4]);b.setPosZ(p[5]);b.setScaleX(p[6]);b.setScaleY(p[7]);b.setScaleZ(p[8]);}
            return;
        }
        if(entity instanceof com.codex.blacklight.entity.EncounterMob mob&&mob.sourcePoseCommitted())return;
        if(com.codex.blacklight.client.animation.NativeReceiverPose.apply(this,entity,state.getPartialTick()))return;
        var visual=entity.getData(com.codex.blacklight.registry.ModAttachments.CONSUME_VISUAL);
        if(!visual.active()){
            var hit=entity.getData(com.codex.blacklight.registry.ModAttachments.HIT_REACTION);
            float w=hit.weight(entity.level().getGameTime(),state.getPartialTick());if(w<=0)return;
            var head=getAnimationProcessor().getBone("head");if(head!=null)head.setRotX(head.getRotX()-.25F*w);
            for(String side:new String[]{"right","left"}){
                var arm=getAnimationProcessor().getBone(side+"_arm");if(arm!=null)arm.setRotX(-.45F*w);
                var leg=getAnimationProcessor().getBone(side+"_leg");if(leg!=null)leg.setRotX((side.equals("right")?.45F:-.30F)*w);
            }
            return;
        }
        if(com.codex.blacklight.client.animation.NativeGeckoConsume.apply(this,entity,state.getPartialTick()))return;
        var reaction=com.codex.blacklight.client.animation.ConsumeVictimPose.reaction(entity,state.getPartialTick());
        for(String side:new String[]{"right","left"}){
            var arm=getAnimationProcessor().getBone(side+"_arm");if(arm!=null)arm.setRotX(-reaction.brace()*1.3F);
            var leg=getAnimationProcessor().getBone(side+"_leg");if(leg!=null)leg.setRotX(reaction.kick()*(side.equals("right")?.8F:-.8F));
        }
        var head=getAnimationProcessor().getBone("head");if(head!=null)head.setRotX(reaction.head());
    }
}
