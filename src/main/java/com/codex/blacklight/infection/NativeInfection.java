package com.codex.blacklight.infection;

import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.power.CombatScale;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import java.util.*;

/** Infection attached to the original entity. Never serializes, replaces or ticks a duplicate native AI.
 * Attributes use owned IDs and native effective baselines; save/reload cannot compound bonuses.
 * Advanced anatomical replacement requires an explicit species adapter, not a fabricated capability copy. */
public final class NativeInfection {
    static final String DATA="BlacklightNativeInfection";
    private static final ResourceLocation HEALTH=new ResourceLocation("blacklight","native_infection_health"),ATTACK=new ResourceLocation("blacklight","native_infection_attack"),ARMOR=new ResourceLocation("blacklight","native_infection_armor"),STEP=new ResourceLocation("blacklight","native_colossus_step_height");
    private static final Map<Mob,Integer> TICKED=new WeakHashMap<>();
    private static final Map<Mob,Float> APPLIED_SCALE=new WeakHashMap<>();
    private record PreserveCache(boolean external,List<? extends String> rules,java.util.Map<EntityType<?>,Boolean> results){}
    private static volatile PreserveCache PRESERVE_CACHE=new PreserveCache(true,List.of(),new java.util.concurrent.ConcurrentHashMap<>());
    private NativeInfection(){}
    public static boolean preserve(LivingEntity mob){
        if(!(mob instanceof Mob))return false;
        EntityType<?> type=mob.getType();
        boolean external=InfectionEcologyConfig.value(InfectionEcologyConfig.PRESERVE_EXTERNAL);
        List<? extends String> rules=InfectionEcologyConfig.value(InfectionEcologyConfig.PRESERVE);
        PreserveCache cache=PRESERVE_CACHE;
        if(cache.external()!=external||(cache.rules()!=rules&&!Objects.equals(cache.rules(),rules))){
            cache=new PreserveCache(external,List.copyOf(rules),new java.util.concurrent.ConcurrentHashMap<>());
            PRESERVE_CACHE=cache;
        }
        Boolean cached=cache.results().get(type);
        if(cached!=null)return cached;
        String ns=BuiltInRegistries.ENTITY_TYPE.getKey(type).getNamespace();
        boolean result=!ns.equals("blacklight")&&(external&&!ns.equals("minecraft")||InfectionEcologyConfig.matches(mob,cache.rules()));
        cache.results().putIfAbsent(type,result);
        return result;
    }
    public static boolean active(LivingEntity mob){
        // Non-player effect state and server-only preserve policy are not a
        // reliable render handshake. Only the server publishes this schema;
        // cure clears the entire projection, and no client decision grants AI,
        // damage, nutrients, organs or infection on the authoritative server.
        if(mob instanceof Mob nativeMob&&mob.level().isClientSide)
            return !mob.isRemoved()&&NativeTissue.snapshot(nativeMob).getInt("Schema")==1;
        return BlacklightInfectionSystem.isInfected(mob)&&preserve(mob);
    }
    public static long age(Mob mob){return Math.max(0,ModAttachments.peekData(mob,ModAttachments.NATIVE_INFECTION_AGE,0L));}
    public static float desiredBodyScale(Mob mob){
        if(mob==null||mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost||!active(mob))return 1F;
        float raw=TissueEvolution.desiredScale(age(mob))*NativeTissue.inheritance(mob).scaleFactor();
        return TissueEvolution.applyScaleMultiplier(raw,EvolvedBalance.infiniteGrowthScaleMultiplier());
    }
    public static float bodyScale(Mob mob){
        if(mob==null||mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost||!active(mob))return 1F;
        var tag=mob.level().isClientSide?NativeTissue.snapshot(mob):mob.getPersistentData().getCompound(DATA);
        float scale=tag.getFloat("BodyScale");
        return Float.isFinite(scale)&&scale>1F?scale:1F;
    }
    public static long seed(Mob mob){var id=mob.getUUID();return id.getMostSignificantBits()^id.getLeastSignificantBits();}
    public static TissueCore core(Mob mob){var known=NativeTissue.knownCore(mob);return known!=null?known:TissueCore.forNewHost(seed(mob),0,mob instanceof net.minecraft.world.entity.animal.WaterAnimal);}
    private static double baseline(AttributeInstance attribute,ResourceLocation id){
        return com.codex.blacklight.compat.NativeAttributeBaseline.without(attribute,id);
    }
    public static void clear(Mob mob){
        if(mob==null)return;
        TissuePursuitSystem.clear(mob);
        if(!mob.level().isClientSide)TissueCompetition.forget(mob);
        ColossusArchetypeCombat.forget(mob);
        NativeTissueAbilityGoal.clear(mob);NativeTissueCompetitionGoal.clear(mob);NativeInfectionCombat.clear(mob);NativeTissue.forget(mob);TICKED.remove(mob);TissueSpecialized.clear(mob);
        if(!ModAttachments.available(mob))return;
        if(!mob.getPersistentData().contains(DATA))return;
        float maximum=mob.getMaxHealth(),health=mob.getHealth();
        CombatScale.modifier(mob.getAttribute(Attributes.MAX_HEALTH),HEALTH,0,AttributeModifier.Operation.MULTIPLY_TOTAL);
        CombatScale.modifier(mob.getAttribute(Attributes.ATTACK_DAMAGE),ATTACK,0,AttributeModifier.Operation.MULTIPLY_TOTAL);
        CombatScale.modifier(mob.getAttribute(Attributes.ARMOR),ARMOR,0,AttributeModifier.Operation.ADDITION);
        CombatScale.modifier(mob.getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get()),STEP,0,AttributeModifier.Operation.ADDITION);
        ModAttachments.setData(mob,ModAttachments.NATIVE_TISSUE,new CompoundTag());
        EvolutionLedger.clear(mob);
        mob.getPersistentData().remove(DATA);mob.getPersistentData().remove(BlacklightInfectionSystem.FORCED_INFECTION_TAG);ModAttachments.setData(mob,ModAttachments.NATIVE_INFECTION_AGE,0L);ModAttachments.setData(mob,ModAttachments.INFECTION_START,-1L);TICKED.remove(mob);APPLIED_SCALE.remove(mob);mob.refreshDimensions();CombatScale.preserveHealthFraction(mob,maximum,health);
    }
    public static void tick(Mob mob,ServerLevel level){
        if(mob==null||level==null||mob.level()!=level||!mob.isAlive()||!ModAttachments.available(mob)||!active(mob))return;
        NativeTissueCompetitionGoal.update(mob);
        TissueCompetition.tick(mob);
        NativeTissueAbilityGoal.maintain(mob);
        NativeTissueDefense.tick(mob);
        NativeTissueFeeding.tick(mob);
        NativeTissueVascular.tick(mob);
        ColossusPhysics.tickStride(mob,level,bodyScale(mob));
        ColossusArchetypeCombat.tick(mob,level,ColossusArchetypeCombat.hostPlan(mob),NativeTissue.inheritance(mob),BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString(),bodyScale(mob),NativeInfectionCombat.target(mob));
        Integer previous=TICKED.put(mob,mob.tickCount);
        if(previous==null||previous!=mob.tickCount){TissuePursuitSystem.nativeTick(mob);TissueSpecialized.tick(mob);}
        // Count actual loaded entity ticks, never offline time or duplicate callbacks.
        int elapsed=previous==null?0:Math.max(0,Math.min(20,mob.tickCount-previous));
        var data=mob.getPersistentData().getCompound(DATA);
        data.putInt("PendingTicks",Math.min(40,Math.max(0,data.getInt("PendingTicks"))+elapsed));
        mob.getPersistentData().put(DATA,data);
        if(previous!=null&&data.getInt("PendingTicks")<20)return;
        // A partial saved batch is not a new feeding opportunity. Initialize
        // attributes on load, but pay/integrate only complete loaded-tick batches.
        int work=data.getInt("PendingTicks")>=20?20:0;
        data.putInt("PendingTicks",data.getInt("PendingTicks")-work);
        long age=NativeTissue.advance(mob,level,data,work);
        long prevAge=ModAttachments.peekData(mob,ModAttachments.NATIVE_INFECTION_AGE,-1L);
        if(prevAge<0||(age<200?prevAge!=age:Math.abs(age-prevAge)>=100))ModAttachments.setData(mob,ModAttachments.NATIVE_INFECTION_AGE,age);
        float currentScale=bodyScale(mob);
        float desiredScale=TissueEvolution.applyScaleMultiplier(
                TissueEvolution.desiredScale(age)*NativeTissue.inheritance(mob).scaleFactor(),
                EvolvedBalance.infiniteGrowthScaleMultiplier());
        if(Float.isFinite(desiredScale)&&desiredScale>currentScale+.01F){
            var candidate=EntityDimensions.scalable(mob.getBbWidth()*desiredScale/currentScale,mob.getBbHeight()*desiredScale/currentScale).makeBoundingBox(mob.position());
            if(ColossusPhysics.hasRoomToGrow(level,mob,candidate,desiredScale))currentScale=desiredScale;
        }
        data.putFloat("BodyScale",Math.max(1F,currentScale));
        if(currentScale>=4.0F&&!data.getBoolean("BlacklightApexMilestone4")){
            data.putBoolean("BlacklightApexMilestone4",true);
            com.codex.blacklight.apex.ApexVirusEngine.awardEcosystemEvolution(level,350);
        }
        if(currentScale>=8.0F&&!data.getBoolean("BlacklightApexMilestone8")){
            data.putBoolean("BlacklightApexMilestone8",true);
            com.codex.blacklight.apex.ApexVirusEngine.awardEcosystemEvolution(level,800);
        }
        mob.getPersistentData().put(DATA,data);
        if(Math.abs(APPLIED_SCALE.getOrDefault(mob,1F)-currentScale)>.02F){APPLIED_SCALE.put(mob,currentScale);mob.refreshDimensions();}
        NativeInfectionCombat.update(mob);
        refreshStats(mob);
    }
    static void refreshStats(Mob mob){
        float currentScale=bodyScale(mob);
        float maximum=mob.getMaxHealth(),health=mob.getHealth();
        var profile=EvolutionLedger.refresh(mob);
        var growth=NativeTissue.combat(mob);
        var genes=NativeTissue.inheritance(mob).combat();
        var rules=InfectionStatScaling.rules();
        // Keep foreign attributes intact. Evaluate their baseline without our own previous projection.
        double baseHealth=baseline(mob.getAttribute(Attributes.MAX_HEALTH),HEALTH);
        double baseAttack=baseline(mob.getAttribute(Attributes.ATTACK_DAMAGE),ATTACK);
        double hp=InfectionStatScaling.health(baseHealth,rules)*(profile.healthFactor()+profile.tissueSupport()+genes.health())-baseHealth+profile.health();
        double atk=InfectionStatScaling.attack(baseHealth,baseAttack,rules)*(profile.attackFactor()+genes.damage())-baseAttack+profile.attack();
        var add=AttributeModifier.Operation.ADDITION;
        CombatScale.exactModifier(mob.getAttribute(Attributes.MAX_HEALTH),HEALTH,
                com.codex.blacklight.compat.NativeAttributeBaseline.additive(mob.getAttribute(Attributes.MAX_HEALTH),hp),add);
        CombatScale.exactModifier(mob.getAttribute(Attributes.ATTACK_DAMAGE),ATTACK,
                com.codex.blacklight.compat.NativeAttributeBaseline.additive(mob.getAttribute(Attributes.ATTACK_DAMAGE),atk),add);
        CombatScale.exactModifier(mob.getAttribute(Attributes.ARMOR),ARMOR,
                com.codex.blacklight.compat.NativeAttributeBaseline.additive(mob.getAttribute(Attributes.ARMOR),growth.armor()+profile.armor()),add);
        EvolutionLedger.apply(mob,profile);
        CombatScale.modifier(mob.getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get()),STEP,ColossusPhysics.stepHeightBonus(currentScale),AttributeModifier.Operation.ADDITION);
        CombatScale.preserveHealthFraction(mob,maximum,health);
        var data=mob.getPersistentData().getCompound(DATA);
        data.put(EvolutionLedger.VIEW,EvolutionLedger.projection(mob));
        NativeTissue.publish(mob,data);
    }
}
