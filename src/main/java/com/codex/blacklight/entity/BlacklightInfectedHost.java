package com.codex.blacklight.entity;

import com.codex.blacklight.combat.ConsumeSequence;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.DevourerFeedingSystem;
import com.codex.blacklight.infection.TissueOrgans;
import com.codex.blacklight.infection.TissueNiche;
import com.codex.blacklight.infection.TissueAdaptationState;
import com.codex.blacklight.infection.TissueRemodeling;
import com.codex.blacklight.infection.EvolutionLedger;
import com.codex.blacklight.infection.NativeTissueMeals;
import com.codex.blacklight.infection.TissueNicheSystem;
import com.codex.blacklight.infection.TissueGrowth;
import com.codex.blacklight.infection.TissueEvolution;
import com.codex.blacklight.infection.TissueCore;
import com.codex.blacklight.infection.TissueMetabolism;
import com.codex.blacklight.infection.TissueDigestion;
import com.codex.blacklight.infection.TissueFeeding;
import com.codex.blacklight.infection.TissueVitals;
import com.codex.blacklight.infection.TissueDefense;
import com.codex.blacklight.infection.TissueDefenseSystem;
import com.codex.blacklight.infection.TissueVitalSystem;
import com.codex.blacklight.infection.TissueInheritance;
import com.codex.blacklight.infection.TissueInheritanceCodec;
import com.codex.blacklight.infection.TissueCompetition;
import com.codex.blacklight.infection.TissueCompetitionConfig;
import com.codex.blacklight.power.CombatScale;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.*;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.DragonFireball;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** A saved host species with ordinary anatomy or an authored giant boss body. */
public final class BlacklightInfectedHost extends Monster {
    private static final EntityDataAccessor<CompoundTag> HOST=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> FEED_TARGET=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> FEED_STARTED=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.LONG);
    private static final EntityDataAccessor<CompoundTag> NURSERY=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> FEED_NODE=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DEVOURER=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.BOOLEAN);
    // Reserve stable part IDs before the spawn packet. Species data arrives after that packet.
    private static final int PART_COUNT=20;
    private final InfectedHostPart[] parts=new InfectedHostPart[PART_COUNT];
    private InfectedHostPart[] activeParts=new InfectedHostPart[0];
    private final ServerBossEvent bossBar=new ServerBossEvent(Component.empty(),BossEvent.BossBarColor.RED,BossEvent.BossBarOverlay.PROGRESS);
    // Track viewers even before growth starts: changing form does not restart entity tracking.
    private final Set<ServerPlayer> trackingPlayers=new HashSet<>();
    private Mob appearance;
    private EnderDragon dragonFightProxy;
    private int appearanceAnimationTick=Integer.MIN_VALUE;
    private boolean appearanceSwing,appearanceAirborne,appearanceFailed,appearanceTickFailed;
    private float acceptedChimeraHeight;
    private boolean navigationReady;
    private String navigationFamily="";
    private boolean bossDefeated;
    private int attackCooldown;
    private static final int TISSUE_BATCH=20;
    private int tissueClock;
    private static final String[] TISSUE_TIME_KEYS={"Natural","Fed","Integration","Cultivation"};
    private final double[] tissueTimeFractions=new double[TISSUE_TIME_KEYS.length];
    private int tissueRecoveryTicks;
    private int tissueNutritionDebt;
    private int tissueCultivationTicks;
    private int evolvedMorphTicks;
    private static final EntityDataAccessor<CompoundTag> EVOLVED_STATE=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> EVOLVED_ACTION=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    private final com.codex.blacklight.infection.EvolvedCombat evolvedCombat=new com.codex.blacklight.infection.EvolvedCombat(this);
    private static final EntityDataAccessor<CompoundTag> NATIVE_ACTION=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    private final com.codex.blacklight.infection.NativeInfectedCombat nativeCombat=new com.codex.blacklight.infection.NativeInfectedCombat(this);
    public com.codex.blacklight.infection.NativeInfectedCombat nativeCombat(){return nativeCombat;}
    public String nativeAction(){return entityData.get(NATIVE_ACTION).getString("Move");}
    public int nativeActionTarget(){return entityData.get(NATIVE_ACTION).getInt("Target");}
    public float nativeActionElapsed(float partial){var t=entityData.get(NATIVE_ACTION);return t.isEmpty()?-1:level().getGameTime()-t.getLong("At")+partial;}
    public void setNativeAction(String move,LivingEntity target){if(level().isClientSide)return;var t=new CompoundTag();if(!move.isEmpty()){t.putString("Move",move);t.putLong("At",level().getGameTime());t.putInt("Target",target==null?-1:target.getId());}entityData.set(NATIVE_ACTION,t);}
    public boolean acceptEvolvedImpact(){return !isEvolved()||evolvedCombat.acceptImpact();}
    public boolean evolvedControlProtected(){return evolvedCombat.controlProtected();}
    public boolean isEvolved(){return hostData().getBoolean("Evolved")||entityData.get(EVOLVED_STATE).getInt("Stage")==2;}
    public boolean isMetamorphosing(){int stage=entityData.get(EVOLVED_STATE).getInt("Stage");return stage==1||stage==3;}
    public java.util.Optional<com.codex.blacklight.infection.EvolvedMapping.Choice> evolvedChoice(){return com.codex.blacklight.infection.EvolvedChoiceCodec.read(hostData().getCompound("EvolvedChoice"));}
    public com.codex.blacklight.infection.EvolvedArchetype evolvedArchetype(){return com.codex.blacklight.infection.EvolvedArchetype.resolve(hostData().getCompound("EvolvedChoice").getString("Type"));}
    public boolean evolvedAirReady(LivingEntity target){return evolvedCombat.airReady(target);}
    public int evolvedSpecialTarget(){return entityData.get(EVOLVED_ACTION).getInt("Target");}
    public int[] evolvedPatients(){return entityData.get(EVOLVED_ACTION).getIntArray("Patients");}
    public int evolvedShield(){var state=entityData.get(EVOLVED_STATE);return state.contains("Shield")?state.getInt("Shield"):20;}
    public void publishEvolvedShield(int shield){if(level().isClientSide)return;var state=entityData.get(EVOLVED_STATE).copy();state.putInt("Shield",com.codex.blacklight.forge.WingMath.clamp(shield,0,20));entityData.set(EVOLVED_STATE,state);}
    public void setEvolvedPatients(int[] ids){if(level().isClientSide)return;var tag=entityData.get(EVOLVED_ACTION).copy();tag.putIntArray("Patients",ids);entityData.set(EVOLVED_ACTION,tag);}
    public float evolvedProgress(float partial){
        var state=entityData.get(EVOLVED_STATE);int stage=state.getInt("Stage");if(stage==2)return com.codex.blacklight.infection.EvolvedForm.DURATION;
        float extra=com.codex.blacklight.forge.WingMath.clamp(level().getGameTime()-state.getLong("SampledAt")+partial,0,10)*(stage==3?-2:1);
        return com.codex.blacklight.forge.WingMath.clamp(state.getInt("Elapsed")+(level().isClientSide?extra:0),0,com.codex.blacklight.infection.EvolvedForm.DURATION);
    }
    public String evolvedAction(){return entityData.get(EVOLVED_ACTION).getString("Move");}
    public boolean evolvedEngaged(){return entityData.get(EVOLVED_STATE).getBoolean("Combat");}
    public float evolvedDeployment(float partial){var state=entityData.get(EVOLVED_STATE);float t=(level().getGameTime()-state.getLong("CombatAt")+partial)/(evolvedEngaged()?6F:8F);return evolvedEngaged()?com.codex.blacklight.infection.EvolvedForm.smooth(t):1-com.codex.blacklight.infection.EvolvedForm.smooth(t);}
    public void setEvolvedEngaged(boolean combat){if(level().isClientSide||evolvedEngaged()==combat)return;var tag=entityData.get(EVOLVED_STATE).copy();tag.putBoolean("Combat",combat);tag.putLong("CombatAt",level().getGameTime());entityData.set(EVOLVED_STATE,tag);}
    public float evolvedActionElapsed(float partial){var action=entityData.get(EVOLVED_ACTION);return action.isEmpty()?-1:level().getGameTime()-action.getLong("Started")+partial;}
    public void setEvolvedAction(String action){if(level().isClientSide)return;var tag=new CompoundTag();if(!action.isEmpty()){tag.putString("Move",action);tag.putLong("Started",level().getGameTime());}entityData.set(EVOLVED_ACTION,tag);}
    public void setEvolvedAction(String action,LivingEntity target){setEvolvedAction(action);if(level().isClientSide||action.isEmpty())return;var tag=entityData.get(EVOLVED_ACTION).copy();tag.putInt("Target",target.getId());entityData.set(EVOLVED_ACTION,tag);}
    private void publishEvolvedState(int stage){var tag=new CompoundTag();tag.putInt("Stage",stage);tag.putInt("Elapsed",evolvedMorphTicks);tag.putLong("SampledAt",level().getGameTime());entityData.set(EVOLVED_STATE,tag);}
    public boolean isInfiniteChimera(){return hostData().getByte("EvolvedBranch")==com.codex.blacklight.infection.EvolvedForm.BRANCH_INFINITE_CHIMERA;}
    public boolean beginEvolvedMetamorphosis(){return beginEvolvedMetamorphosis(false,false);}
    public boolean beginGreeneEvolution(){return beginEvolvedMetamorphosis(true,false);}
    private boolean beginEvolvedMetamorphosis(boolean catalyzed,boolean naturalRoll){
        if(level().isClientSide||!isAlive()||isEvolved()||isMetamorphosing()||hasMultipartBody()||devourerIdentity()
                ||!catalyzed && !com.codex.blacklight.infection.EvolvedForm.eligible(tissueInheritance(),tissueAge()))return false;
        if(naturalRoll&&!catalyzed){
            byte prev=hostData().getByte("EvolvedBranch");
            byte next=com.codex.blacklight.infection.EvolvedForm.resolveBranch(prev,getUUID(),com.codex.blacklight.infection.EvolvedBalance.metamorphosisChance());
            if(next!=prev){var branchData=hostData().copy();branchData.putByte("EvolvedBranch",next);entityData.set(HOST,branchData);}
            if(next==com.codex.blacklight.infection.EvolvedForm.BRANCH_INFINITE_CHIMERA)return false;
        }
        if(!evolvedSpace())return false;
        var server=(net.minecraft.server.level.ServerLevel)level();
        var den=com.codex.blacklight.combat.SpiderPhase.encounterForEvolution(server,this);
        if(den!=null && !den.canStartEvolution(server) || !com.codex.blacklight.combat.GoddessAttacks.mayEvolve(server,this))return false;
        if(catalyzed){
            var variants=com.codex.blacklight.infection.EvolvedArchetype.values();
            var variant=variants[getRandom().nextInt(variants.length)];
            var base=com.codex.blacklight.infection.EvolvedMappingReload.choose(tissueInheritance(),getUUID());
            var choice=new com.codex.blacklight.infection.EvolvedMapping.Choice(base.form(),variant.id(),variant.bias(),base.table(),base.seed(),base.fallback(),base.scores());
            var data=hostData().copy();data.put("EvolvedChoice",com.codex.blacklight.infection.EvolvedChoiceCodec.write(choice));entityData.set(HOST,data);
        }else if(evolvedChoice().isEmpty()){
            var data=hostData().copy();data.put("EvolvedChoice",com.codex.blacklight.infection.EvolvedChoiceCodec.write(com.codex.blacklight.infection.EvolvedMappingReload.choose(tissueInheritance(),getUUID())));entityData.set(HOST,data);
        }
        if(den!=null)den.delayEvolution();
        evolvedMorphTicks=0;publishEvolvedState(1);nativeCombat.interrupt();clearTissueStrike();organAbilities.interrupt();getNavigation().stop();setTarget(null);return true;
    }
    private boolean evolvedSpace(){
        float scale=com.codex.blacklight.infection.EvolvedForm.scale(tissueInheritance());
        var box=EntityDimensions.scalable(.95F*1.12F*scale,2.16F*1.12F*scale).makeBoundingBox(position());
        return box.maxY<=level().getMaxBuildHeight()&&level().getWorldBorder().isWithinBounds(box)&&level().noCollision(this,box);
    }
    private boolean tickEvolvedMorph(){
        if(isMetamorphosing()){
            if(!isAlive()){publishEvolvedState(0);return false;}
            int stage=entityData.get(EVOLVED_STATE).getInt("Stage");getNavigation().stop();setTarget(null);setXxa(0);setZza(0);setDeltaMovement(getDeltaMovement().multiply(0,1,0));
            if(stage==3){evolvedMorphTicks=Math.max(0,evolvedMorphTicks-2);if(evolvedMorphTicks==0)publishEvolvedState(0);else if(tickCount%5==0)publishEvolvedState(3);return true;}
            evolvedMorphTicks++;
            if(evolvedMorphTicks==com.codex.blacklight.infection.EvolvedForm.COMMIT){
                if(!evolvedSpace()){publishEvolvedState(3);return true;}
                commitEvolvedBody();
            }
            if(evolvedMorphTicks>=com.codex.blacklight.infection.EvolvedForm.DURATION){evolvedMorphTicks=com.codex.blacklight.infection.EvolvedForm.DURATION;publishEvolvedState(2);return true;}
            if(tickCount%5==0||evolvedMorphTicks==com.codex.blacklight.infection.EvolvedForm.COMMIT)publishEvolvedState(1);return true;
        }
        if(!isEvolved()&&!isInfiniteChimera()&&tissueRecoveryTicks==0&&tickCount%20==0&&(getTarget()==null||!getTarget().isAlive()||distanceToSqr(getTarget())>24*24)
                &&ModAttachments.peekData(this,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY).active()==false&&!TissueCompetition.controls(this)&&organActionCore()==null)
            return beginEvolvedMetamorphosis(false,true);
        return false;
    }
    private void commitEvolvedBody(){
        if(isEvolved())return;var data=hostData().copy();data.put("EvolvedOrigin",data.copy());data.putString("EvolvedOriginSpecies",speciesId());
        data.putBoolean("Evolved",true);data.putByte("EvolvedBranch",com.codex.blacklight.infection.EvolvedForm.BRANCH_EVOLVED);data.putString("Type","minecraft:zombie");data.putString("Family","ground");data.putBoolean("Humanoid",true);data.putBoolean("Quadruped",false);
        data.putFloat("Width",.95F*1.12F);data.putFloat("Height",2.16F*1.12F);data.putFloat("ModelScale",1);data.put("Visual",new CompoundTag());
        entityData.set(HOST,data);entityData.set(TISSUE_BODY_SCALE,com.codex.blacklight.infection.EvolvedForm.scale(tissueInheritance()));
        if(!hasCustomName())setCustomName(Component.translatable(evolvedArchetype().translation()));
        navigationReady=false;setupNavigation();updateTissueCombat();refreshDimensions();
    }
    private static final ResourceLocation TISSUE_HEALTH=new ResourceLocation("blacklight","tissue_evolution_health");
    private static final ResourceLocation TISSUE_DAMAGE=new ResourceLocation("blacklight","tissue_evolution_damage");
    private static final ResourceLocation TISSUE_ARMOR=new ResourceLocation("blacklight","tissue_evolution_armor");
    private static final ResourceLocation TISSUE_KNOCKBACK=new ResourceLocation("blacklight","tissue_evolution_knockback");
    private static final ResourceLocation TISSUE_STEP_HEIGHT=new ResourceLocation("blacklight","tissue_colossus_step_height");
    private static final EntityDataAccessor<Boolean> COLOSSUS_STAGGERED=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.BOOLEAN);
    public boolean isColossusStaggered(){return entityData.get(COLOSSUS_STAGGERED);}
    private float colossusLegDamage;
    private int colossusStaggerTicks;
    private static final String TISSUE_MEAL="BlacklightTissueMealSettled";
    private static final EntityDataAccessor<Long> TISSUE_AGE=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Float> TISSUE_BODY_SCALE=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<org.joml.Vector3f> TISSUE_FRAME=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.VECTOR3);
    public org.joml.Vector3f tissueFrame(){return new org.joml.Vector3f(entityData.get(TISSUE_FRAME));}
    private com.codex.blacklight.infection.TissueLineage cachedLineage;
    private final com.codex.blacklight.infection.TissueFootfall footfall=new com.codex.blacklight.infection.TissueFootfall();
    public float supportPhase(float partial){return footfall.phase(partial);}
    public float supportStrength(float partial){return footfall.strength(partial);}
    public com.codex.blacklight.infection.TissueFootfall.Axis supportAxis(float partial){
        var scale=tissueFrame();
        return footfall.axis(partial,scale.x,scale.z);
    }
    // Visual calibration is published by the fitted late-body renderer.
    // It is client-only and never persisted or used for movement authority.
    private float rebuiltStride;
    private com.codex.blacklight.infection.MorphPosture morphPosture;
    public com.codex.blacklight.infection.MorphPosture morphPosture(){return morphPosture;}
    public void sampleMorphPosture(int tick,float yaw,boolean air,float vy,float speed,TissueCore core,float elapsed){
        if(!level().isClientSide)return;
        if(morphPosture==null)morphPosture=new com.codex.blacklight.infection.MorphPosture();
        morphPosture.tick(tick,yaw,air,vy,speed,core,elapsed);
    }
    public void rebuiltStride(float unit){rebuiltStride=Float.isFinite(unit)&&unit>0?unit:0;}
    /** Live morph bodies are positioned after their own tick. Render-only avatars never tick.
     * Both sample the owner's step once the renderer's body yaw has been copied. */
    public void syncMorphFootfall(Player owner){
        if(!level().isClientSide)return;
        boolean planted=owner.onGround()&&!owner.isPassenger()&&!owner.isSwimming()&&!owner.getAbilities().flying;
        boolean air=!owner.onGround()&&!owner.isInWater()&&!owner.isPassenger();
        double dx=owner.getX()-owner.xo,dz=owner.getZ()-owner.zo,dy=owner.getY()-owner.yo;
        boolean climbing=air && owner.horizontalCollision && (hostData().getBoolean("NativeClimbs")
                || speciesId().equals("minecraft:spider") || speciesId().equals("minecraft:cave_spider"));
        if(climbing){
            double yaw=Math.toRadians(yBodyRot);
            advanceFootfall(owner.tickCount,-Math.sin(yaw)*dy,Math.cos(yaw)*dy);
        }else advanceFootfall(owner.tickCount,planted?dx:0,planted?dz:0);
        if(morphPosture==null)morphPosture=new com.codex.blacklight.infection.MorphPosture();
        morphPosture.travel(owner.tickCount,owner.getYRot(),air,dx,dy,dz,organActionCore(),organActionElapsed(0),climbing);
    }
    private void advanceFootfall(int tick,double dx,double dz){
        var f=tissueLineage();
        if(f==null&&rebuiltStride<=0)return;
        float unit=f==null?rebuiltStride:com.codex.blacklight.infection.TissueFootfall.unit(f.kind(),hostData().getFloat("Height"))
                *tissueBodyScale()*entityData.get(TISSUE_FRAME).z*com.codex.blacklight.infection.TissueFootfall.depth(f.kind());
        footfall.advanceWorld(tick,dx,dz,yBodyRot,unit);
    }
    private long lineageAge=-1,lineageSeed;
    private TissueInheritance lineageGenes;
    private String lineageSpecies;
    private TissueCore lineageCore;
    public com.codex.blacklight.infection.TissueLineage tissueLineage(){
        long age=tissueAge();
        if(age<com.codex.blacklight.infection.TissueGrowth.MATURITY_TICKS||!family().equals("ground")
                ||isEvolved()||hasMultipartBody()||devourerIdentity()||giantBoss())return null;
        var genes=tissueInheritance();
        String id=speciesId();
        long seed=tissueSeed();var core=nativeTissueCore();
        if(genes!=lineageGenes||lineageAge!=age||lineageSeed!=seed||!id.equals(lineageSpecies)||core!=lineageCore){
            cachedLineage=com.codex.blacklight.infection.TissueLineage.derive(id,seed,age,core,genes);
            lineageGenes=genes;lineageAge=age;lineageSeed=seed;lineageSpecies=id;lineageCore=core;
        }
        return cachedLineage;
    }
    public com.codex.blacklight.infection.TissueBodyPlan.Frame tissueBodyPlan(){return com.codex.blacklight.infection.TissueBodyPlan.resolve(nativeTissuePlan(),nativeTissueCore(),tissueSeed(),tissueAge(),tissueInheritance());}
    private static final EntityDataAccessor<Float> TISSUE_CORE_FRACTURE=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> TISSUE_STRIKE_TARGET=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> TISSUE_STRIKE_STARTED=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> TISSUE_GRIP_RELEASE=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.LONG);
    private static final EntityDataAccessor<org.joml.Vector3f> TISSUE_STRIKE_POINT=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Integer> TISSUE_NUTRITION=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<CompoundTag> TISSUE_DIGESTION=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> TISSUE_VITALS=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> TISSUE_VASCULAR=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    private com.codex.blacklight.infection.TissueVascular vascular=new com.codex.blacklight.infection.TissueVascular();
    public com.codex.blacklight.infection.TissueVascular vascular(){return vascular;}
    public boolean hasVascularVisual(){return !entityData.get(TISSUE_VASCULAR).isEmpty();}
    public CompoundTag vascularVisual(){return entityData.get(TISSUE_VASCULAR).copy();}
    public void setVascularVisual(CompoundTag visual){if(!level().isClientSide)entityData.set(TISSUE_VASCULAR,visual);}
    private TissueVitals vitals=new TissueVitals();
    private static final EntityDataAccessor<CompoundTag> ORGAN_PULSE=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    public CompoundTag organPulse(){return entityData.get(ORGAN_PULSE);}
    public void organPulse(CompoundTag tag){if(!level().isClientSide)entityData.set(ORGAN_PULSE,tag.copy());}
    private static final EntityDataAccessor<CompoundTag> TISSUE_DEFENSE=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    private TissueDefense defense=new TissueDefense();
    public TissueDefense defense(){return defense;}
    public TissueDefense.Profile defenseProfile(){return tissueMetabolismActive()||hasMultipartBody()&&!giantBoss()&&adaptation().armored()?new TissueDefense.Profile(organPower(TissueCore.OSTEODERM),organPower(TissueCore.NACRE)):new TissueDefense.Profile(0,0);}
    public CompoundTag defenseVisual(){return entityData.get(TISSUE_DEFENSE).copy();}
    public void publishDefense(){if(!level().isClientSide){var state=defense.visual(defenseProfile());if(!state.equals(entityData.get(TISSUE_DEFENSE)))entityData.set(TISSUE_DEFENSE,state);}}
    private TissueVitals.Profile vitalsProfile;
    private long vitalsAge=Long.MIN_VALUE,vitalsRevision=Long.MIN_VALUE;
    private String vitalsCore="";
    public TissueVitals vitals(){return vitals;}
    public TissueVitals.Profile vitalsProfile(){
        if(vitals==null)return TissueVitals.Profile.EMPTY;
        long age=tissueAge()/20,revision=tissueInheritance().revision();String core=hostData().getString("NativeCore");
        if(vitalsProfile==null||vitalsAge!=age||vitalsRevision!=revision||!vitalsCore.equals(core)){
            vitalsProfile=new TissueVitals.Profile(organPower(TissueCore.GILL_LAMELLA),organPower(TissueCore.LUNG),organPower(TissueCore.AIRFLOW),organPower(TissueCore.BOOK_LUNG),organPower(TissueCore.TRACHEA),organPower(TissueCore.HEART),organPower(TissueCore.BRANCHIAL_HEART),organPower(TissueCore.SPLEEN));
            vitalsAge=age;vitalsRevision=revision;vitalsCore=core;
        }return vitalsProfile;
    }
    public CompoundTag vitalsVisual(){return entityData.get(TISSUE_VITALS).copy();}
    public void publishVitals(){if(!level().isClientSide){var p=vitalsProfile();var state=p.active()?vitals.visual(p):new CompoundTag();if(!state.equals(entityData.get(TISSUE_VITALS)))entityData.set(TISSUE_VITALS,state);}}
    @Override public int getMaxAirSupply(){return vitals==null?300:vitalsProfile().maxAir(hostData().contains("NativeMaxAir")?hostData().getInt("NativeMaxAir"):300);}
    public int recoverTissueAction(int normal){
        if(level().isClientSide||!tissueMetabolismActive())return normal;
        var recovery=vitals.recover(normal,vitalsProfile(),tissueNutrition(),getHealth()/Math.max(.001,getMaxHealth()));
        if(recovery.spent()>0){spendTissueNutrition(recovery.spent());publishVitals();}return EvolutionLedger.stats(this).recover(recovery.ticks());
    }
    private TissueDigestion digestion=new TissueDigestion();
    private long nextTissueForage;
    public TissueDigestion digestion(){return digestion;}
    public CompoundTag digestiveVisual(){return entityData.get(TISSUE_DIGESTION).copy();}
    public TissueDigestion.Profile digestiveProfile(){return new TissueDigestion.Profile(organPower(TissueCore.GIZZARD),organPower(TissueCore.FERMENT),organPower(TissueCore.ABSORPTIVE),organPower(TissueCore.PANCREAS),organPower(TissueCore.CROP),organPower(TissueCore.FAT),organPower(TissueCore.GILL_RAKER));}
    private void publishDigestion(){
        if(level().isClientSide)return;
        var previous=entityData.get(TISSUE_DIGESTION);
        var visual=digestion.visual(digestiveProfile(),previous);
        if(visual!=previous)entityData.set(TISSUE_DIGESTION,visual);
    }
    public boolean offerTissueFood(TissueDigestion.Kind kind,int nutrition){
        if(level().isClientSide||!isAlive()||hasMultipartBody()||devourerIdentity()||!digestion.offer(kind,nutrition,digestiveProfile()))return false;
        TissueNicheSystem.food(nicheMemory,kind);
        publishDigestion();return true;
    }
    private void depositTissueNutrition(int nutrition){entityData.set(TISSUE_NUTRITION,digestion.deposit(tissueNutrition(),nutrition,digestiveProfile()));publishDigestion();}
    public void feedApexSpore(int nutrition){if(!level().isClientSide&&isAlive()&&tissueMetabolismActive()&&nutrition>0)depositTissueNutrition(nutrition);}
    @Override protected net.minecraft.world.InteractionResult mobInteract(Player player,InteractionHand hand){
        if(TissueFeeding.food(this,player.getItemInHand(hand))!=null){
            if(level().isClientSide)return net.minecraft.world.InteractionResult.SUCCESS;
            if(TissueFeeding.playerFeed(this,player,hand))return net.minecraft.world.InteractionResult.CONSUME;
        }return super.mobInteract(player,hand);
    }
    private static final EntityDataAccessor<CompoundTag> TISSUE_INHERITANCE=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> CANNIBAL_TARGET=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> CANNIBAL_STARTED=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> CANNIBAL_PREY=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> CANNIBAL_DURATION=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.INT);
    private TissueInheritance inheritanceCache,serverInheritance;
    private static final EntityDataAccessor<CompoundTag> TISSUE_ACTION=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> TISSUE_NICHE=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.INT);
    private CompoundTag nicheMemory=new CompoundTag();
    private boolean nicheDamage;
    private CompoundTag remodelHistory=new CompoundTag();
    private CompoundTag cachedForm;
    private TissueAdaptationState expressed;
    public TissueAdaptationState adaptation(){
        CompoundTag data=hostData();
        if(expressed==null||data!=cachedForm){
            cachedForm=data;
            expressed=TissueAdaptationState.read(data,speciesId(),getUUID());
        }
        return expressed;
    }
    private void remodel(ServerLevel level,long age,TissueInheritance genes){
        var previous=adaptation();
        var next=TissueRemodeling.observe(this,level,remodelHistory,genes,age,previous);
        if(next==previous)return;
        var data=hostData().copy();
        data.put(TissueAdaptationState.KEY,next.write());
        entityData.set(HOST,data);
        vitalsProfile=null;
        publishDefense();
    }
    public int tissueNiche(){return entityData.get(TISSUE_NICHE);}
    private final com.codex.blacklight.infection.TissueAbilities organAbilities=new com.codex.blacklight.infection.TissueAbilities(this);
    public com.codex.blacklight.infection.TissueAbilities organAbilities(){return organAbilities;}
    public TissueCore organActionCore(){return TissueCore.byId(entityData.get(TISSUE_ACTION).getString("Core"));}
    public int organActionTarget(){return entityData.get(TISSUE_ACTION).getInt("Target");}
    public Vec3 organActionDirection(){var tag=entityData.get(TISSUE_ACTION);return new Vec3(tag.getDouble("X"),0,tag.getDouble("Z"));}
    public float organActionElapsed(float partial){return organActionCore()==null?-1:level().getGameTime()-entityData.get(TISSUE_ACTION).getLong("Started")+partial;}
    public void setOrganAction(TissueCore core,int target,Vec3 direction){
        if(level().isClientSide)return;var tag=new CompoundTag();
        if(core!=null){clearTissueStrike();tag.putString("Core",core.key());tag.putInt("Target",target);tag.putLong("Started",level().getGameTime());tag.putDouble("X",direction.x);tag.putDouble("Z",direction.z);}
        entityData.set(TISSUE_ACTION,tag);
    }
    /** Keep the same paid action and target, but begin its synchronized closing phase. */
    public void retractOrganAction(){
        var core=organActionCore();if(level().isClientSide||core==null)return;
        int closing=com.codex.blacklight.infection.TissueOrganCycle.cycle(core).retract();if(organActionElapsed(0)>=closing)return;
        var tag=entityData.get(TISSUE_ACTION).copy();tag.putLong("Started",level().getGameTime()-closing);entityData.set(TISSUE_ACTION,tag);
    }
    public boolean spendTissueNutrition(int amount){if(level().isClientSide||amount<0||tissueNutrition()<amount)return false;entityData.set(TISSUE_NUTRITION,tissueNutrition()-amount);return true;}
    public TissueInheritance tissueInheritance(){
        if(!level().isClientSide&&serverInheritance!=null)return serverInheritance;
        if(inheritanceCache==null)inheritanceCache=TissueInheritanceCodec.read(entityData.get(TISSUE_INHERITANCE));
        return inheritanceCache;
    }
    private static TissueInheritance wireProjection(TissueInheritance value){
        boolean trim=value.dormant().size()>64||value.sources().size()>8
                ||value.sources().values().stream().anyMatch(s->s.appearance().length()>8192);
        if(!trim)return value;
        var dormant=new java.util.TreeMap<String,TissueInheritance.Organ>();
        value.dormant().entrySet().stream().filter(e->e.getKey().length()<=256).sorted(java.util.Map.Entry.comparingByKey()).limit(64)
                .forEach(e->dormant.put(e.getKey(),e.getValue()));
        var bodies=new java.util.TreeMap<String,TissueInheritance.BodySource>();
        value.sources().entrySet().stream()
                .sorted((a,b)->{int c=Boolean.compare(b.getValue().plan()==0,a.getValue().plan()==0);return c!=0?c:a.getKey().compareTo(b.getKey());})
                .limit(8).forEach(e->{
                    var b=e.getValue();
                    bodies.put(e.getKey(),new TissueInheritance.BodySource(b.plan(),b.variant(),b.work(),b.portions(),
                            b.age(),b.nativeCore(),b.authored(),b.procedural(),b.genes(),b.appearance().length()>8192?"":b.appearance()));
                });
        return new TissueInheritance(value.organs(),value.meals(),value.points(),value.qualified(),
                value.lastOperation(),value.revision(),value.acquiredOrgans(),dormant,bodies);
    }
    private void publishInheritance(TissueInheritance value){
        if(value==tissueInheritance())return;
        serverInheritance=value;inheritanceCache=value;
        var tag=TissueInheritanceCodec.write(wireProjection(value));tag.putLong("SampledAt",level().getGameTime());
        entityData.set(TISSUE_INHERITANCE,tag);
    }
    public double tissueInheritanceVisualWork(float partial){
        if(!level().isClientSide)return 0;
        return com.codex.blacklight.forge.WingMath.clamp(level().getGameTime()+partial-entityData.get(TISSUE_INHERITANCE).getLong("SampledAt"),0,20)
                *TissueMetabolism.worldSpeed(level().getDayTime())*com.codex.blacklight.config.GameplayBalanceConfig.value(com.codex.blacklight.config.GameplayBalanceConfig.INTEGRATION_SPEED)
                *(tissueNutrition()>0?1:com.codex.blacklight.config.GameplayBalanceConfig.value(com.codex.blacklight.config.GameplayBalanceConfig.UNFED_INTEGRATION));
    }
    public void inheritTissue(UUID operation,TissueInheritance donor,long seed,long age){
        inheritTissue(operation,donor,seed,age,-1);
    }
    public void inheritTissue(UUID operation,TissueInheritance donor,long seed,long age,int donorPlan){
        inheritTissue(operation,donor,seed,age,donorPlan,TissueCore.forSeed(seed));
    }
    public void inheritTissue(UUID operation,TissueInheritance donor,long seed,long age,int donorPlan,TissueCore donorCore){
        inheritTissue(operation,donor,seed,age,donorPlan,donorCore,"");
    }
    public void inheritTissue(UUID operation,TissueInheritance donor,long seed,long age,int donorPlan,TissueCore donorCore,String donorSpecies){
        inheritTissue(operation,donor,seed,age,donorPlan,donorCore,donorSpecies,"");
    }
    public void inheritTissue(UUID operation,TissueInheritance donor,long seed,long age,int donorPlan,TissueCore donorCore,String donorSpecies,String donorAppearance){
        if(level().isClientSide||!isAlive())return;
        var before=tissueInheritance();var after=before.inherit(operation,donor,tissueSeed(),tissueAge(),seed,age,TissueCompetitionConfig.rules(),donorPlan,knownNativeTissueCore(),donorCore,donorSpecies,donorAppearance);
        if(before==after)return;
        publishInheritance(after);
        depositTissueNutrition(24);
    }
    /** Bounded source anatomy descriptor. Unknown species use structural proportions, not an ID whitelist. */
    public int nativeTissuePlan(){
        if(humanoid())return 0;if(quadruped()||!family().equals("ground"))return 1;
        float width=hostData().getFloat("Width"),height=hostData().getFloat("Height");
        return width>height*1.3F?2:height>width*1.8F?0:1;
    }
    public TissueEvolution.State tissueEvolution(boolean authored){
        return tissueEvolution(authored,0);
    }
    public TissueEvolution.State tissueEvolution(boolean authored,float partial){
        long seed=tissueSeed();
        return tissueInheritance().appearance(TissueEvolution.nativeState(nativeTissueCore(),seed,tissueAge(),authored),nativeTissueCore(),tissueInheritanceVisualWork(partial));
    }
    /** A morph has a fresh network UUID but retains its donor's procedural proportions. */
    public long tissueSeed(){
        var data=hostData();
        return data.contains("MorphSeed",4)?data.getLong("MorphSeed"):TissueOrgans.seed(getUUID());
    }
    public int foundingBranch(){
        var data=hostData();
        return data.contains("MorphBranch",99)?Math.max(0,Math.min(2,data.getInt("MorphBranch")))
                :com.codex.blacklight.infection.TissueVariation.select(speciesId(),getUUID());
    }
    public TissueCore nativeTissueCore(){var core=TissueCore.byId(hostData().getString("NativeCore"));return core==null?TissueCore.forSeed(tissueSeed()):core;}
    /** Unknown future IDs keep their save identity but cannot mint a random functional organ. */
    public TissueCore knownNativeTissueCore(){return hostData().getString("NativeCore").isBlank()?nativeTissueCore():TissueCore.byId(hostData().getString("NativeCore"));}
    public double organPower(TissueCore core){
        double base=tissueInheritance().power(core,knownNativeTissueCore(),tissueSeed(),tissueAge());
        if(!hostData().contains(TissueAdaptationState.KEY)||isEvolved()||isMetamorphosing())return base;
        return Math.max(base,com.codex.blacklight.infection.TissueSpecialty.expression(speciesId(),adaptation(),core,"ground".equals(family()),level().getGameTime()));
    }
    public float organExpression(TissueCore core,float partial){
        var organ=tissueInheritance().organ(core);
        float born=core==knownNativeTissueCore()?Math.max(core.legacy()?0:.35F*TissueGrowth.progress(tissueAge()),TissueEvolution.attachmentGrowth(tissueAge())):0;
        float natural=Math.max(born,com.codex.blacklight.infection.TissueGraftLayout.growth(organ,tissueInheritanceVisualWork(partial)));
        if(hostData().contains(TissueAdaptationState.KEY)&&!isEvolved()&&!isMetamorphosing()&&com.codex.blacklight.infection.TissueSpecialty.expression(speciesId(),adaptation(),core,"ground".equals(family()),level().getGameTime())>0)
            return Math.max(natural,com.codex.blacklight.infection.TissueOrganCycle.smooth(adaptation().progress(level().getGameTime(),partial)));
        return natural;
    }
    public int cannibalTargetId(){return entityData.get(CANNIBAL_TARGET);}
    public long cannibalStarted(){return entityData.get(CANNIBAL_STARTED);}
    public boolean cannibalPrey(){return entityData.get(CANNIBAL_PREY);}
    public int cannibalDuration(){return entityData.get(CANNIBAL_DURATION);}
    public void setCannibalVisual(int target,long started,boolean prey){
        setCannibalVisual(target,started,prey,TissueCompetition.END_TICKS);
    }
    public void setCannibalVisual(int target,long started,boolean prey,int duration){
        if(level().isClientSide)return;
        if(target>=0)clearTissueStrike();
        entityData.set(CANNIBAL_TARGET,target);entityData.set(CANNIBAL_STARTED,started);entityData.set(CANNIBAL_PREY,prey);
        entityData.set(CANNIBAL_DURATION,com.codex.blacklight.forge.WingMath.clamp(duration,40,200));
    }
    private static final EntityDataAccessor<CompoundTag> EVOLUTION_VIEW=SynchedEntityData.defineId(BlacklightInfectedHost.class,EntityDataSerializers.COMPOUND_TAG);
    public CompoundTag evolutionProjection(){return entityData.get(EVOLUTION_VIEW);}
    public void refreshEvolution(){if(!level().isClientSide&&isAlive())updateTissueCombat();}
    private long serverTissueAge=-1L;
    public long tissueAge() { return !level().isClientSide && serverTissueAge>=0 ? serverTissueAge : entityData.get(TISSUE_AGE); }
    public int tissueNutrition() { return entityData.get(TISSUE_NUTRITION); }
    public float tissueCoreFracture() { return entityData.get(TISSUE_CORE_FRACTURE); }
    /** Accepted, space-checked development. Multipart encounters keep their separate evolution system. */
    public float tissueBodyScale() { return hasMultipartBody()?1:entityData.get(TISSUE_BODY_SCALE); }
    public float tissueTentacles() {
        // Grip is a forelimb function. Native feet must not disappear when an unrelated donor has grasping wrists.
        return 0;
    }
    /** Folded native feet stay inside the unchanged collider; new limbs support the lowered torso. */
    public float tissueStanceOffset() { return isEvolved()?0:-getBbHeight()*.10F*tissueTentacles(); }
    public int tissueStrikeTargetId() { return entityData.get(TISSUE_STRIKE_TARGET); }
    public long tissueGripReleaseAt() { return entityData.get(TISSUE_GRIP_RELEASE); }
    public Vec3 tissueStrikePoint() { var p=entityData.get(TISSUE_STRIKE_POINT);return new Vec3(p.x,p.y,p.z); }
    public float tissueStrikeElapsed(float partial) {
        long start=entityData.get(TISSUE_STRIKE_STARTED);
        return start<0?-1:level().getGameTime()-start+partial;
    }
    public float tissueOrganReach() {
        return TissueOrgans.reach(tissueSeed(),tissueAge(),getBbWidth(),getBbHeight(),tissueBodyScale(),tissueEvolution(false));
    }
    public void advanceTissue(long ticks) {
        if (!level().isClientSide && isAlive()) {
            long nextAge=com.codex.blacklight.infection.TissueGrowth.advance(tissueAge(),ticks);
            serverTissueAge=nextAge;
            long syncedAge=entityData.get(TISSUE_AGE);
            if(nextAge==0||nextAge<200||Math.abs(nextAge-syncedAge)>=100)entityData.set(TISSUE_AGE,nextAge);
            growTissueBody();
            fitTissueFrame();
            if(nativeTissuePlan()==2)refreshDimensions();
            updateTissueCombat();
        }
    }
    private boolean tissueMetabolismActive() {
        return !hasMultipartBody()&&!devourerIdentity()&&!DevourerFeedingSystem.isDevourer(this);
    }
    private void updateTissueCombat() {
        var profile=EvolutionLedger.refresh(this);
        var inherited=tissueMetabolismActive()?tissueInheritance().combat():new TissueEvolution.Combat(0,0,0,0);
        var innate=tissueMetabolismActive()?TissueEvolution.combat(tissueSeed(),tissueAge(),nativeTissueCore()):new TissueEvolution.Combat(0,0,0,0);
        var frame=tissueFrame();
        double vitality=tissueMetabolismActive()?tissueBodyPlan().vitality(frame.x,frame.y,frame.z):1;
        double hp=((profile.healthFactor()+(tissueMetabolismActive()?profile.tissueSupport():0)+inherited.health())*vitality-1)*com.codex.blacklight.config.GameplayBalanceConfig.value(com.codex.blacklight.config.GameplayBalanceConfig.HOST_HEALTH_GROWTH);
        double attack=(profile.attackFactor()-1+inherited.damage())*com.codex.blacklight.config.GameplayBalanceConfig.value(com.codex.blacklight.config.GameplayBalanceConfig.HOST_ATTACK_GROWTH);
        double armor=(innate.armor()+inherited.armor())*com.codex.blacklight.config.GameplayBalanceConfig.value(com.codex.blacklight.config.GameplayBalanceConfig.HOST_ARMOR_GROWTH);
        // The Evolved total multipliers only enhance the chassis. De-scale absolute rewards once.
        var rules=com.codex.blacklight.infection.EvolvedBalance.rules();
        double hpUnits=isEvolved()?rules.health()*evolvedArchetype().health:1;
        double attackUnits=isEvolved()?rules.attack()*evolvedArchetype().attack:1;
        float maximum=getMaxHealth(),health=getHealth();
        var add=AttributeModifier.Operation.ADDITION;
        var life=getAttribute(Attributes.MAX_HEALTH);
        var damage=getAttribute(Attributes.ATTACK_DAMAGE);
        CombatScale.exactModifier(life,TISSUE_HEALTH,life.getBaseValue()*hp+profile.health()/hpUnits,add);
        CombatScale.exactModifier(damage,TISSUE_DAMAGE,damage.getBaseValue()*attack+profile.attack()/attackUnits,add);
        CombatScale.exactModifier(getAttribute(Attributes.ARMOR),TISSUE_ARMOR,armor+profile.armor(),add);
        CombatScale.modifier(getAttribute(Attributes.KNOCKBACK_RESISTANCE),TISSUE_KNOCKBACK,innate.knockback()+inherited.knockback(),add);
        com.codex.blacklight.infection.EvolvedBalance.apply(this);
        EvolutionLedger.apply(this,profile);
        updateColossusStepHeight();
        CombatScale.preserveHealthFraction(this,maximum,health);
        entityData.set(EVOLUTION_VIEW,EvolutionLedger.projection(this));
    }
    private void updateColossusStepHeight(){
        CombatScale.modifier(getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get()),TISSUE_STEP_HEIGHT,
                com.codex.blacklight.infection.ColossusPhysics.stepHeightBonus(tissueBodyScale()),AttributeModifier.Operation.ADDITION);
    }
    private double tissueSpeed(){
        if(!(level() instanceof ServerLevel server))return 1;
        return TissueMetabolism.worldSpeed(server.getServer().overworld().getDayTime())
                *com.codex.blacklight.apex.ApexWorldData.get(server.getServer()).tissueGrowthMultiplier()
                *com.codex.blacklight.infection.OutbreakData.infectionSpeedMultiplier(server);
    }
    private boolean tissueClockRunning(){
        return com.codex.blacklight.config.GameplayBalanceConfig.value(com.codex.blacklight.config.GameplayBalanceConfig.GROWTH_SPEED)>0
                &&(!(level() instanceof ServerLevel server)||com.codex.blacklight.infection.OutbreakData.infectionSpeedMultiplier(server)>0);
    }
    /** Advance the metabolism clock only. The world, AI and combat do not run extra ticks. */
    public void fastForwardTissue(long ticks){
        if(level().isClientSide||ticks<=0||!tissueClockRunning())return;
        while(ticks>0&&isAlive()){
            int needed=TISSUE_BATCH-tissueClock;
            if(ticks<needed){
                tissueClock+=(int)ticks;
                tissueRecoveryTicks=Math.max(0,tissueRecoveryTicks-(int)ticks);
                return;
            }
            double speed=tissueSpeed();
            int elapsed=tissueClock==0&&ticks>=TISSUE_BATCH*2?naturalBatch(ticks,speed):TISSUE_BATCH;
            int loaded=elapsed-tissueClock;
            ticks-=loaded;
            tissueRecoveryTicks=Math.max(0,tissueRecoveryTicks-loaded);
            tissueClock=0;
            digestTissue(elapsed,speed,false);
        }
    }
    // Only empty batches can share a development call. A shorter final batch never
    // earns another meal, repair or cultivation payment. Stop before physical growth
    // would require a fresh collision check or trigger a world milestone.
    private int naturalBatch(long ticks,double speed){
        if(tissueNutrition()!=0||digestion.queued()!=0||digestion.fat()!=0||EvolutionLedger.stats(this).integration()!=1)return TISSUE_BATCH;
        // Preserve the exact sequence of carry operations for fractional rates.
        double unfed=speed*com.codex.blacklight.config.GameplayBalanceConfig.value(com.codex.blacklight.config.GameplayBalanceConfig.UNFED_INTEGRATION)
                *com.codex.blacklight.config.GameplayBalanceConfig.value(com.codex.blacklight.config.GameplayBalanceConfig.INTEGRATION_SPEED);
        if(tissueTimeFractions[0]!=0||tissueTimeFractions[2]!=0||speed*TISSUE_BATCH%1!=0||unfed*TISSUE_BATCH%1!=0)
            return TISSUE_BATCH;
        var genes=tissueInheritance();
        if((!genes.qualified()&&genes.acquiredOrgans()>=TissueInheritance.MIN_ACQUIRED_ORGANS)
                ||com.codex.blacklight.infection.TissueDevelopment.integrating(genes))return TISSUE_BATCH;
        int batches=(int)(Math.min(1200L,ticks)/TISSUE_BATCH);
        if(!isEvolved()&&!hasMultipartBody()){
            float scale=tissueBodyScale(),factor=genes.scaleFactor();
            double multiplier=com.codex.blacklight.infection.EvolvedBalance.infiniteGrowthScaleMultiplier();
            while(batches>1){
                long age=TissueGrowth.advance(tissueAge(),TissueMetabolism.timeStep(tissueTimeFractions[0],batches*TISSUE_BATCH,speed).ticks());
                if(TissueEvolution.applyScaleMultiplier(TissueEvolution.desiredScale(age)*factor,multiplier)<=scale+.01F)break;
                batches/=2;
            }
        }
        return batches*TISSUE_BATCH;
    }
    private void digestTissue(int elapsed,double speed,boolean observe) {
        if(tissueMetabolismActive()){
            var processed=digestion.advance(elapsed,tissueNutrition(),digestiveProfile());entityData.set(TISSUE_NUTRITION,processed.reserve());publishDigestion();
        }
        boolean repairing=tissueRecoveryTicks==0&&getHealth()<getMaxHealth()-.01F&&!ModAttachments.peekData(this,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY).active();
        var step=com.codex.blacklight.infection.TissueDevelopment.advance(tissueAge(),tissueInheritance(),
                tissueSeed(),knownNativeTissueCore(),tissueNutrition(),tissueNutritionDebt,
                tissueCultivationTicks,tissueTimeFractions,elapsed,speed,tissueMetabolismActive(),repairing,TissueCompetitionConfig.rules(),EvolutionLedger.stats(this));
        tissueNutritionDebt=step.debt();tissueCultivationTicks=step.cultivation();
        System.arraycopy(step.fractions(),0,tissueTimeFractions,0,tissueTimeFractions.length);
        if(observe&&speed>0&&tissueMetabolismActive()&&level() instanceof ServerLevel habitat){
            var niche=TissueNicheSystem.sample(this,habitat,nicheMemory,step,knownNativeTissueCore(),nicheDamage);
            entityData.set(TISSUE_NUTRITION,niche.reserve());
            entityData.set(TISSUE_NICHE,niche.display());
            publishInheritance(niche.genes());
            remodel(habitat,step.age(),niche.genes());
        }else{
            entityData.set(TISSUE_NUTRITION,step.nutrition());
            publishInheritance(step.inheritance());
            // The four compact interceptors keep fixed dimensions and their authored combat controller.
            if(observe&&speed>0&&hasMultipartBody()&&!giantBoss()&&level() instanceof ServerLevel habitat)
                remodel(habitat,step.age(),step.inheritance());
        }
        if(observe)nicheDamage=false;
        advanceTissue(Math.max(0,step.age()-tissueAge()));
        if(step.repairFraction()>0){
            heal((float)EvolutionLedger.repair(this,CombatScale.originalMaximum(this)
                    *com.codex.blacklight.config.GameplayBalanceConfig.REPAIR_FRACTION.get(),step.repairFraction()));
            vitals.repaired(step.repairFraction());
        }
    }
    /** Vanilla invokes this only after its death event accepts the kill. A
     * rejected death, infection conversion, or live victim cannot pay a meal. */
    @Override public boolean killedEntity(ServerLevel server,LivingEntity victim) {
        boolean accepted=super.killedEntity(server,victim);
        if(accepted&&!BlacklightInfectionSystem.isInfected(victim)){
            com.codex.blacklight.apex.ApexVirusEngine.awardHostEcosystemKill(server,this,victim);
        }
        if(!accepted||!isAlive()||(!tissueMetabolismActive()&&(!hasMultipartBody()||giantBoss()))||!(victim instanceof Mob)||victim.isAlive()
                ||victim.getKillCredit()!=this||BlacklightInfectionSystem.isInfected(victim)
                ||victim.getPersistentData().getBoolean(TISSUE_MEAL))return accepted;
        int meal=TissueMetabolism.meal(CombatScale.originalMaximum(victim),nativeTissueCore());
        if(meal<=0)return accepted;
        victim.getPersistentData().putBoolean(TISSUE_MEAL,true);
        int previous=tissueNutrition();
        if(hasMultipartBody()){
            TissueRemodeling.rememberPrey(this,remodelHistory,(Mob)victim);
            entityData.set(TISSUE_NUTRITION,TissueMetabolism.add(tissueNutrition(),meal));
            if(tissueNutrition()>previous)NativeTissueMeals.accepted(this,(Mob)victim);
            return accepted;
        }
        boolean queued=false;
        if(digestiveProfile().digestive()||organPower(TissueCore.EXTRAORAL)>0)queued=offerTissueFood(TissueDigestion.Kind.MEAT,meal);
        else {
            depositTissueNutrition(meal);
            if(tissueNutrition()>previous)TissueNicheSystem.food(nicheMemory,TissueDigestion.Kind.MEAT);
        }
        if(queued||tissueNutrition()>previous)NativeTissueMeals.accepted(this,(Mob)victim);
        if(tissueNutrition()>previous)server.sendParticles(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.38F,.025F,.035F),1.1F),
                getX(),getY()+getBbHeight()*.55,getZ(),10,getBbWidth()*.2,getBbHeight()*.15,getBbWidth()*.2,.025);
        return accepted;
    }
    // A candidate may be discarded by collision checks or a cancelled join.
    // Its size can be prepared early, but only a living world actor earns credit.
    private boolean pendingGrowthMilestone;

    private void growTissueBody() {
        if(hasMultipartBody() || isMetamorphosing())return;
        float current=tissueBodyScale(),desired=desiredTissueScale();
        if(desired<=current+.01F)return;
        var candidate=EntityDimensions.scalable(getBbWidth()*desired/current,getBbHeight()*desired/current).makeBoundingBox(position());
        // Evolution continues in confined spaces, but a bigger body waits until
        // there is room. Never force a host into a wall or above build height.
        if((level().getEntity(getId())==this)&&!com.codex.blacklight.infection.ColossusPhysics.hasRoomToGrow(level(),this,candidate,desired))return;
        entityData.set(TISSUE_BODY_SCALE,desired);
        updateColossusStepHeight();
        if (desired >= 4F) settleGrowthMilestone();
    }

    private void settleGrowthMilestone() {
        if (!(level() instanceof ServerLevel server) || !isAlive() || isRemoved()) return;
        // getEntity is the live index. It does not grant a chunk ticket.
        pendingGrowthMilestone = server.getEntity(getId()) != this;
        if (pendingGrowthMilestone || com.codex.blacklight.disguise.MorphBodyManager.isAnyMorphProxy(this)) return;
        float scale = tissueBodyScale();
        var data = getPersistentData();
        if (scale >= 4F && !data.getBoolean("BlacklightApexMilestone4")) {
            data.putBoolean("BlacklightApexMilestone4",true);
            com.codex.blacklight.apex.ApexVirusEngine.awardEcosystemEvolution(server,350);
        }
        if (scale >= 8F && !data.getBoolean("BlacklightApexMilestone8")) {
            data.putBoolean("BlacklightApexMilestone8",true);
            com.codex.blacklight.apex.ApexVirusEngine.awardEcosystemEvolution(server,800);
        }
    }
    private float desiredTissueScale(){
        if(isEvolved())return com.codex.blacklight.infection.EvolvedForm.scale(tissueInheritance());
        float raw=TissueEvolution.desiredScale(tissueAge())*tissueInheritance().scaleFactor();
        return TissueEvolution.applyScaleMultiplier(raw,com.codex.blacklight.infection.EvolvedBalance.infiniteGrowthScaleMultiplier());
    }
    private void fitTissueFrame(){
        if(!tissueMetabolismActive()||bossProfile()!=null)return;
        var plan=tissueBodyPlan();var old=tissueFrame();var next=new org.joml.Vector3f(plan.width(),plan.height(),plan.depth());
        if(old.distanceSquared(next)<.0001F)return;
        float width=getBbWidth()*Math.max(next.x,next.z)/Math.max(old.x,old.z),height=getBbHeight()*next.y/old.y;
        var box=EntityDimensions.scalable(width,height).makeBoundingBox(position());
        if((level().getEntity(getId())==this)&&!com.codex.blacklight.infection.ColossusPhysics.hasRoomToGrow(level(),this,box,tissueBodyScale()))return;
        entityData.set(TISSUE_FRAME,next);
    }

    public BlacklightInfectedHost(EntityType<? extends BlacklightInfectedHost> type,Level level) {
        super(type,level);xpReward=8;
        for(int i=0;i<parts.length;i++)parts[i]=new InfectedHostPart(this);
        setId(ENTITY_COUNTER.getAndAdd(PART_COUNT+1)+1);
        configureParts();
    }
    /** Detached client visual context only. Never serializes or ticks the native mob,
     * copies a capability, publishes an entity, or changes its collision/attributes. */
    public void sampleNativeVisual(Mob source) {
        if (!level().isClientSide || source.level()!=level() || level().getEntity(getId())==this)
            throw new IllegalStateException("Native infection visual must remain detached on the client");
        setUUID(source.getUUID());copyPosition(source);tickCount=source.tickCount;
        attackAnim=source.attackAnim;oAttackAnim=source.oAttackAnim;
        swinging=source.swinging;setAggressive(source.isAggressive());setSprinting(source.isSprinting());setInvisible(source.isInvisible());
        yBodyRot=source.yBodyRot;yBodyRotO=source.yBodyRotO;yHeadRot=source.yHeadRot;yHeadRotO=source.yHeadRotO;
        setXRot(source.getXRot());xRotO=source.xRotO;setYRot(source.getYRot());yRotO=source.yRotO;
        hurtTime=source.hurtTime;deathTime=source.deathTime;
        setDeltaMovement(source.getDeltaMovement());setOnGround(source.onGround());
        var data=new CompoundTag();
        data.putString("Type",BuiltInRegistries.ENTITY_TYPE.getKey(source.getType()).toString());
        data.putString("Family",source instanceof net.minecraft.world.entity.animal.WaterAnimal?"water":
                source instanceof FlyingMob || source instanceof net.minecraft.world.entity.animal.FlyingAnimal?"air":"ground");
        data.putBoolean("Humanoid",ConsumeSequence.humanoid(source));
        data.putBoolean("Quadruped",ConsumeSequence.quadruped(source));
        data.putFloat("Width",source.getBbWidth());data.putFloat("Height",source.getBbHeight());
        data.putFloat("ModelScale",source.isBaby()?.5F:1);
        data.putBoolean("NativeVisual",true);
        var visual=new CompoundTag();visual.putBoolean("IsBaby",source.isBaby());data.put("Visual",visual);
        data.putString("NativeCore",com.codex.blacklight.infection.NativeTissue.coreId(source));
        entityData.set(HOST,data);
        entityData.set(TISSUE_AGE,com.codex.blacklight.infection.NativeInfection.age(source));
        var snapshot=com.codex.blacklight.infection.NativeTissue.snapshot(source);
        if(snapshot.contains(TissueAdaptationState.KEY,10)){
            var synced=data.copy();
            synced.put(TissueAdaptationState.KEY,snapshot.getCompound(TissueAdaptationState.KEY).copy());
            entityData.set(HOST,synced);
        }
        entityData.set(TISSUE_ACTION,snapshot.getCompound("OrganAction").copy());
        entityData.set(TISSUE_DIGESTION,snapshot.getCompound("Digestion").copy());
        entityData.set(TISSUE_VITALS,snapshot.getCompound("Vitals").copy());
        entityData.set(TISSUE_DEFENSE,snapshot.getCompound("Defense").copy());
        entityData.set(TISSUE_VASCULAR,snapshot.getCompound("Vascular").copy());
        entityData.set(CANNIBAL_TARGET,snapshot.contains("CannibalTarget")?snapshot.getInt("CannibalTarget"):-1);
        entityData.set(CANNIBAL_STARTED,snapshot.contains("CannibalStarted")?snapshot.getLong("CannibalStarted"):-1L);
        entityData.set(CANNIBAL_PREY,snapshot.getBoolean("CannibalPrey"));
        entityData.set(CANNIBAL_DURATION,Math.max(1,snapshot.getInt("CannibalDuration")));
        var genes=snapshot.getCompound("Genes").copy();genes.putLong("SampledAt",snapshot.getLong("SampledAt"));
        if(!entityData.get(TISSUE_INHERITANCE).equals(genes)){entityData.set(TISSUE_INHERITANCE,genes);inheritanceCache=null;}
        entityData.set(TISSUE_NUTRITION,com.codex.blacklight.infection.NativeTissue.nutrition(source));
        entityData.set(TISSUE_BODY_SCALE,com.codex.blacklight.infection.NativeInfection.bodyScale(source));
    }
    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH,30).add(Attributes.ATTACK_DAMAGE,5)
                .add(Attributes.MOVEMENT_SPEED,.30).add(Attributes.FLYING_SPEED,.35).add(Attributes.FOLLOW_RANGE,24)
                .add(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get(),.4).add(Attributes.KNOCKBACK_RESISTANCE,0).add(Attributes.ARMOR_TOUGHNESS,0);
    }
    @Override protected void defineSynchedData() {
        super.defineSynchedData();entityData.define(EVOLUTION_VIEW,new CompoundTag());entityData.define(TISSUE_FRAME,new org.joml.Vector3f(1));entityData.define(TISSUE_AGE,0L);entityData.define(TISSUE_BODY_SCALE,1F);entityData.define(TISSUE_CORE_FRACTURE,0F);entityData.define(COLOSSUS_STAGGERED,false);entityData.define(TISSUE_STRIKE_TARGET,-1);entityData.define(TISSUE_STRIKE_STARTED,-1L);entityData.define(TISSUE_GRIP_RELEASE,-1L);entityData.define(TISSUE_STRIKE_POINT,new org.joml.Vector3f());entityData.define(HOST,new CompoundTag());entityData.define(FEED_TARGET,-1);entityData.define(FEED_STARTED,-1L);entityData.define(DEVOURER,false);entityData.define(NURSERY,new CompoundTag());entityData.define(FEED_NODE,-1);
        entityData.define(TISSUE_NUTRITION,0);entityData.define(TISSUE_DIGESTION,new CompoundTag());entityData.define(TISSUE_VITALS,new CompoundTag());entityData.define(TISSUE_VASCULAR,new CompoundTag());entityData.define(TISSUE_DEFENSE,new CompoundTag());entityData.define(ORGAN_PULSE,new CompoundTag());
        entityData.define(TISSUE_INHERITANCE,new CompoundTag());entityData.define(CANNIBAL_TARGET,-1);entityData.define(CANNIBAL_STARTED,-1L);entityData.define(CANNIBAL_PREY,false);entityData.define(CANNIBAL_DURATION,TissueCompetition.END_TICKS);entityData.define(TISSUE_ACTION,new CompoundTag());entityData.define(TISSUE_NICHE,0);
        entityData.define(EVOLVED_STATE,new CompoundTag());entityData.define(EVOLVED_ACTION,new CompoundTag());entityData.define(NATIVE_ACTION,new CompoundTag());
    }
    public int feedingTargetId() { return entityData.get(FEED_TARGET); }
    public long feedingStarted() { return entityData.get(FEED_STARTED); }
    public boolean devourerIdentity() { return entityData.get(DEVOURER); }
    public void setFeedingVisual(int target,long started) {
        if(!level().isClientSide){entityData.set(FEED_TARGET,target);entityData.set(FEED_STARTED,started);}
    }
    public int feedingNode() { return entityData.get(FEED_NODE); }
    public CompoundTag nurseryData() { return entityData.get(NURSERY); }
    public net.minecraft.core.BlockPos nurseryHome() { return net.minecraft.core.BlockPos.of(nurseryData().getLong("Home")); }
    public void setFeedingNode(int node) { if(!level().isClientSide)entityData.set(FEED_NODE,node); }
    public void syncNursery(net.minecraft.core.BlockPos home,int nodes,boolean supplied) {
        if(level().isClientSide)return;
        CompoundTag data=new CompoundTag();data.putLong("Home",home.asLong());data.putInt("Nodes",nodes);data.putBoolean("Supplied",supplied);
        if(!data.equals(nurseryData()))entityData.set(NURSERY,data);
    }
    // Retain only the live tag, never a derived species or equipment snapshot. Some
    // integrations edit the tag in place. Both local and network replacement of HOST
    // run onSyncedDataUpdated, including the dimension/part rebuild below.
    private CompoundTag liveHost;
    public CompoundTag hostData() {
        var data = liveHost;
        if (data == null) liveHost = data = entityData.get(HOST);
        return data;
    }
    public String speciesId() { return hostData().getString("Type"); }
    public String family() { return hostData().getString("Family"); }
    public boolean humanoid() { return hostData().getBoolean("Humanoid"); }
    public boolean quadruped() { return hostData().getBoolean("Quadruped"); }
    public boolean creeper() { return speciesId().equals("minecraft:creeper"); }
    /** Authored anatomy is separate from encounter tier: these meshes also have compact variants. */
    public InfectedBossProfile bossProfile() { return InfectedBossProfile.forSpecies(speciesId()); }
    public boolean hasMultipartBody() { return bossProfile()!=null; }
    public boolean giantBoss() {
        if(!hasMultipartBody())return false;
        return hostData().contains("Colossal")?hostData().getBoolean("Colossal"):hostData().getInt("BossProfileVersion")>=1;
    }
    public boolean encounterBoss() {
        return giantBoss()||speciesId().equals("minecraft:wither")||speciesId().equals("minecraft:ender_dragon");
    }
    /** Uniform authored-mesh scale, also used by server damage parts and locomotion dimensions. */
    public float bodyScale() { return bodyScaleAt(evolutionTicks()); }
    private float baseBodyScale() {
        InfectedBossProfile profile=bossProfile();
        if(profile==null)return 1;
        if(hostData().contains("BaseBodyScale"))return Mth.clamp(hostData().getFloat("BaseBodyScale"),.005F,4);
        if(hostData().contains("BodyScale"))return Mth.clamp(hostData().getFloat("BodyScale"),.005F,4);
        float targetHeight=hostData().contains("Height")?hostData().getFloat("Height"):sourceType().getHeight()*1.12F;
        return Mth.clamp(targetHeight/profile.visualHeight(),.005F,4);
    }
    public int evolutionTicks() { return giantBoss()?18000:Mth.clamp(hostData().getInt("EvolutionTicks"),0,18000); }
    private float bodyScaleAt(int ticks) {
        if(!hasMultipartBody()||giantBoss())return 1;
        return growthScale(baseBodyScale(),ticks);
    }
    private static float growthScale(float base,int ticks) {
        float middle=Math.max(base,.35F);
        int clamped=Mth.clamp(ticks,0,18000);
        float phase=clamped<=12000?clamped/12000F:(clamped-12000)/6000F;
        float eased=phase*phase*(3-2*phase);
        return clamped<=12000?Mth.lerp(eased,base,middle):Mth.lerp(eased,middle,Math.max(base,1));
    }
    /** Persisted growth only. The encounter coordinator owns eligibility and space checks. */
    public boolean setEvolutionProgress(int ticks) {
        if(level().isClientSide||!isAlive()||!hasMultipartBody()||giantBoss())return false;
        int next=Mth.clamp(ticks,0,18000);
        if(next==evolutionTicks())return false;
        float base=baseBodyScale();CompoundTag data=hostData().copy();
        data.putFloat("BaseBodyScale",base);data.putFloat("BodyScale",base);data.putInt("EvolutionTicks",next);
        data.putBoolean("EvolutionRegressing",next<evolutionTicks());
        data.putInt("FormVersion",2);data.putBoolean("Colossal",false);
        float scale=bodyScaleAt(next);InfectedBossProfile profile=bossProfile();
        data.putFloat("Width",profile.width()*scale);data.putFloat("Height",profile.height()*scale);
        entityData.set(HOST,data);
        return true;
    }
    /** Predict the locomotion collider without changing pose, health, or synced entity data. */
    public AABB evolutionBounds(int proposedTicks) {
        InfectedBossProfile profile=bossProfile();
        if(profile==null)return getBoundingBox();
        float scale=bodyScaleAt(proposedTicks);
        return EntityDimensions.scalable(profile.width()*scale,profile.height()*scale).scale(getScale()).makeBoundingBox(position());
    }
    /** Full authored body for build-height/world-border checks; never a terrain collision volume. */
    public AABB evolutionVisualBounds(int proposedTicks) {
        InfectedBossProfile profile=bossProfile();if(profile==null)return getBoundingBox();
        AABB local=profile.localVisualBounds();float scale=bodyScaleAt(proposedTicks);
        double angle=yBodyRot*Mth.DEG_TO_RAD,cos=Math.cos(angle),sin=Math.sin(angle);
        double minX=Double.POSITIVE_INFINITY,minZ=Double.POSITIVE_INFINITY,maxX=Double.NEGATIVE_INFINITY,maxZ=Double.NEGATIVE_INFINITY;
        for(double x:new double[]{local.minX,local.maxX})for(double z:new double[]{local.minZ,local.maxZ}) {
            double rotatedX=(-x*cos+z*sin)*scale,rotatedZ=(-x*sin-z*cos)*scale;
            minX=Math.min(minX,rotatedX);maxX=Math.max(maxX,rotatedX);
            minZ=Math.min(minZ,rotatedZ);maxZ=Math.max(maxZ,rotatedZ);
        }
        return new AABB(getX()+minX,getY()+local.minY*scale,getZ()+minZ,getX()+maxX,getY()+local.maxY*scale,getZ()+maxZ);
    }
    /** Pure prospective core + limb boxes, valid immediately after moveTo and before a tick. */
    public List<AABB> evolutionCollisionBoxes(int proposedTicks) {
        InfectedBossProfile profile=bossProfile();if(profile==null)return List.of(getBoundingBox());
        float scale=bodyScaleAt(proposedTicks);List<AABB> boxes=new ArrayList<>();boxes.add(evolutionBounds(proposedTicks));
        double angle=yBodyRot*Mth.DEG_TO_RAD,cos=Math.cos(angle),sin=Math.sin(angle);
        for(var part:profile.parts()) {
            double x=(-part.x()*cos+part.z()*sin)*scale,z=(-part.x()*sin-part.z()*cos)*scale;
            boxes.add(EntityDimensions.scalable(part.width()*scale,part.height()*scale)
                    .makeBoundingBox(getX()+x,getY()+part.y()*scale,getZ()+z));
        }
        return boxes;
    }
    /** A checked encounter promotion; CombatScale's existing modifier is retained exactly once. */
    public boolean promoteToColossus() {
        InfectedBossProfile profile=bossProfile();
        if(level().isClientSide||!isAlive()||profile==null||giantBoss())return false;
        float fraction=Mth.clamp(getHealth()/getMaxHealth(),0,1);
        CompoundTag data=hostData().copy();data.putFloat("BaseBodyScale",baseBodyScale());
        data.putBoolean("Colossal",true);data.putInt("FormVersion",2);data.putInt("BossProfileVersion",2);
        data.putInt("EvolutionTicks",18000);data.putFloat("BodyScale",1);
        data.putBoolean("EvolutionRegressing",false);
        data.putFloat("Width",profile.width());data.putFloat("Height",profile.height());
        entityData.set(HOST,data);
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(profile.health());
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(profile.damage());
        applyBossAttributes(profile);setHealth(getMaxHealth()*fraction);
        setPersistenceRequired();
        updateBossBar(true);
        return true;
    }
    @Override public boolean isBaby() {
        var visual=hostData().getCompound("Visual");
        return !giantBoss()&&(visual.getInt("Age")<0||visual.getBoolean("IsBaby"));
    }
    /** Artist meshes are adult sized; slime size and juvenile scale are saved explicitly. */
    public float visualScale() {
        if(giantBoss())return 1;
        CompoundTag data=hostData();
        if(data.contains("ModelScale"))return Mth.clamp(data.getFloat("ModelScale"),.25F,16);
        var visual=data.getCompound("Visual");
        if(visual.getInt("Age")<0||visual.getBoolean("IsBaby"))return .5F;
        if(speciesId().equals("minecraft:slime")||speciesId().equals("minecraft:magma_cube"))return Mth.clamp(visual.getInt("Size")+1,1,16);
        return 1;
    }
    private com.codex.blacklight.infection.InfectionStatScaling.Rules appliedInfectionRules;
    public double infectionSourceHealth(){
        var data=hostData();
        if(data.getBoolean("InfectionNoSourceStats"))return 0;
        double value=data.contains("InfectionSourceHealth",99)?data.getDouble("InfectionSourceHealth"):getAttribute(Attributes.MAX_HEALTH).getBaseValue()/1.4;
        return com.codex.blacklight.infection.InfectionConversionMath.nonnegative(value);
    }
    public void refreshInfectionStats(){
        if(level().isClientSide||giantBoss()||hostData().getBoolean("InfectionNoSourceStats"))return;
        var rules=com.codex.blacklight.infection.InfectionStatScaling.rules();
        if(rules.equals(appliedInfectionRules))return;
        var data=hostData().copy();
        // Truly old converted hosts used fixed 1.4/1.3 base gains. Evolution uses
        // separate modifiers, so migration does not divide or discard earned growth.
        if(!data.contains("InfectionSourceHealth",99))data.putDouble("InfectionSourceHealth",infectionSourceHealth());
        if(!data.contains("InfectionSourceAttack",99))data.putDouble("InfectionSourceAttack",com.codex.blacklight.infection.InfectionConversionMath.nonnegative(getAttribute(Attributes.ATTACK_DAMAGE).getBaseValue()/1.3));
        entityData.set(HOST,data);
        float maximum=getMaxHealth(),health=getHealth();
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(com.codex.blacklight.infection.InfectionStatScaling.health(data.getDouble("InfectionSourceHealth"),rules));
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(com.codex.blacklight.infection.InfectionStatScaling.attack(data.getDouble("InfectionSourceHealth"),data.getDouble("InfectionSourceAttack"),rules));
        CombatScale.attributes(this,true);CombatScale.preserveHealthFraction(this,maximum,health);
        appliedInfectionRules=rules;
    }
    @Override public double getAttributeValue(net.minecraft.world.entity.ai.attributes.Attribute attribute){
        double value=super.getAttributeValue(attribute);
        return attribute==Attributes.ATTACK_DAMAGE?com.codex.blacklight.infection.InfectionStatScaling.attackBeyondVanillaCap(getAttribute(attribute),value):value;
    }
    public void inherit(Mob source) { inherit(source,false); }
    /** Colossal encounters require an explicit caller; infection never implies this tier. */
    public void inherit(Mob source,boolean colossal) {
        CompoundTag data=new CompoundTag();data.putInt("NativeCombatVersion",1);
        com.codex.blacklight.combat.ConsumeLastChance.inherit(source,this);
        // Preserve the combat profile, but keep transient conversion bonuses out of later transfers.
        if(!colossal)EvolutionLedger.captureSource(data,this,source);
        float originalHealth=CombatScale.originalMaximum(source);
        double originalAttack=source.getAttribute(Attributes.ATTACK_DAMAGE)==null?0:source.getAttributeValue(Attributes.ATTACK_DAMAGE);
        originalAttack=com.codex.blacklight.compat.CultivationCompatibility.inheritedAttack(source,originalAttack);
        data.putDouble("InfectionSourceHealth",com.codex.blacklight.infection.InfectionConversionMath.nonnegative(originalHealth));
        data.putDouble("InfectionSourceAttack",com.codex.blacklight.infection.InfectionConversionMath.nonnegative(originalAttack));
        String id=BuiltInRegistries.ENTITY_TYPE.getKey(source.getType()).toString();data.putString("Type",id);
        InfectedBossProfile profile=InfectedBossProfile.forSpecies(id);
        colossal=colossal&&profile!=null;
        float bodyScale=profile==null||colossal?1:Mth.clamp(source.getBbHeight()*1.12F/profile.visualHeight(),.005F,4);
        data.putBoolean("Colossal",colossal);data.putInt("FormVersion",2);data.putFloat("BodyScale",bodyScale);
        data.putFloat("BaseBodyScale",bodyScale);data.putInt("EvolutionTicks",colossal?18000:0);
        String family=source instanceof net.minecraft.world.entity.animal.WaterAnimal?"water":
                source instanceof FlyingMob||source instanceof net.minecraft.world.entity.animal.FlyingAnimal
                        ||source instanceof net.minecraft.world.entity.ambient.Bat||source instanceof net.minecraft.world.entity.monster.Vex?"air":"ground";
        if(List.of("minecraft:guardian","minecraft:elder_guardian","minecraft:axolotl","minecraft:tadpole").contains(id))family="water";
        if(List.of("minecraft:blaze","minecraft:allay").contains(id))family="air";
        if(profile!=null)family=profile.family();
        data.putString("Family",family);data.putBoolean("Humanoid",ConsumeSequence.humanoid(source));
        if(source instanceof net.minecraft.world.entity.monster.RangedAttackMob)data.putString("NativeCapability","ranged");
        data.putBoolean("NativeClimbs",source instanceof net.minecraft.world.entity.monster.Spider);
        data.putBoolean("NativeHops",source instanceof Slime||source instanceof net.minecraft.world.entity.animal.Rabbit);
        TissueVitalSystem.inherit(data,source);
        data.putBoolean("Quadruped",ConsumeSequence.quadruped(source));
        data.putFloat("Width",profile!=null?profile.width()*bodyScale:source.getBbWidth()*1.12F);
        data.putFloat("Height",profile!=null?profile.height()*bodyScale:source.getBbHeight()*1.12F);
        data.putFloat("ModelScale",source instanceof Slime slime?slime.getSize():source.isBaby()?.5F:1);
        data.putBoolean("Tamed",source instanceof TamableAnimal tame&&tame.isTame()
                ||source instanceof net.minecraft.world.entity.animal.horse.AbstractHorse horse&&com.codex.blacklight.infection.TissueEcology.domesticated(horse));
        if(colossal)data.putInt("BossProfileVersion",2);
        // Only visual variants cross into the detached proxy, never inventory/brain/UUID.
        CompoundTag saved=new CompoundTag(),visual=new CompoundTag();source.saveWithoutId(saved);
        for(String key:new String[]{"Age","IsBaby","Variant","variant","Color","Sheared","CollarColor","CatType",
                "RabbitType","Size","Type","Profession","VillagerData","PuffState","MooshroomType","MainGene","HiddenGene","Peek","AttachFace"})
            if(saved.contains(key))visual.put(key,saved.get(key).copy());
        if(source instanceof BlacklightCommonInfected civilian)visual.putInt("BlacklightCivilianAppearance",civilian.appearance());
        data.put("Visual",visual);
        // Summoned draft dragons must never claim or finish the natural End encounter.
        if(source instanceof EnderDragon dragon&&level() instanceof ServerLevel server
                &&server.getDragonFight()!=null&&source.getUUID().equals(server.getDragonFight().getDragonUUID())) {
            data.putUUID("DragonFight",source.getUUID());
            data.putInt("DragonOriginX",dragon.getFightOrigin().getX());data.putInt("DragonOriginZ",dragon.getFightOrigin().getZ());
        }
        entityData.set(HOST,data);
        data=data.copy();data.putString("NativeCore",TissueCore.forNewHost(tissueSeed(),nativeTissuePlan(),family.equals("water")).key());
        entityData.set(HOST,data);setAirSupply(com.codex.blacklight.forge.WingMath.clamp(source.getAirSupply(),-20,getMaxAirSupply()));refreshDimensions();
        if(!level().isClientSide&&!hasMultipartBody()&&tissueAge()==0&&tissueNutrition()==0)
            entityData.set(TISSUE_NUTRITION,TissueMetabolism.initialReserve(originalHealth));
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(colossal?profile.health():com.codex.blacklight.infection.InfectionStatScaling.health(originalHealth,com.codex.blacklight.infection.InfectionStatScaling.rules()));
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(colossal?profile.damage():com.codex.blacklight.infection.InfectionStatScaling.attack(originalHealth,originalAttack,com.codex.blacklight.infection.InfectionStatScaling.rules()));
        if(source.getAttribute(Attributes.MOVEMENT_SPEED)!=null)getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(Math.max(.22,source.getAttributeValue(Attributes.MOVEMENT_SPEED)*1.08));
        if(source.getAttribute(Attributes.FLYING_SPEED)!=null)getAttribute(Attributes.FLYING_SPEED).setBaseValue(Math.max(.35,source.getAttributeValue(Attributes.FLYING_SPEED)*1.08));
        for(var attribute:List.of(Attributes.ARMOR,Attributes.ARMOR_TOUGHNESS,Attributes.KNOCKBACK_RESISTANCE,net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get()))
            if(source.getAttribute(attribute)!=null&&getAttribute(attribute)!=null)getAttribute(attribute).setBaseValue(Math.max(getAttribute(attribute).getBaseValue(),source.getAttributeValue(attribute)));
        for(var slot:EquipmentSlot.values()){setItemSlot(slot,source.getItemBySlot(slot).copy());setDropChance(slot,0);}
        if(colossal)applyBossAttributes(profile);else if(encounterBoss())applyCompactEncounterAttributes(profile);
        setHealth(Math.max(1,getMaxHealth()*source.getHealth()/source.getMaxHealth()));
        appliedInfectionRules=com.codex.blacklight.infection.InfectionStatScaling.rules();
        if(encounterBoss()||hasCustomName()||data.getBoolean("Tamed")||source.isPersistenceRequired())setPersistenceRequired();setupNavigation();
        if(!level().isClientSide)updateBossBar(true);
    }
    private void applyBossAttributes(InfectedBossProfile profile) {
        getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(profile.speed());
        getAttribute(Attributes.FLYING_SPEED).setBaseValue(profile.speed());
        getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(96);
        getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get()).setBaseValue(1.4);
        xpReward=profile==InfectedBossProfile.ENDER_DRAGON?1000:150;noCulling=true;
    }
    private void restoreCompactAttributes(CompoundTag data) {
        var species = switch (data.getString("Type")) {
            case "minecraft:warden" -> EntityType.WARDEN;
            case "minecraft:iron_golem" -> EntityType.IRON_GOLEM;
            case "minecraft:wither" -> EntityType.WITHER;
            default -> EntityType.ENDER_DRAGON;
        };
        var nativeStats=net.minecraft.world.entity.ai.attributes.DefaultAttributes.getSupplier(species);
        if(!data.contains("InfectionSourceHealth",99))
            data.putDouble("InfectionSourceHealth",nativeStats.getBaseValue(Attributes.MAX_HEALTH));
        if(!data.contains("InfectionSourceAttack",99))
            data.putDouble("InfectionSourceAttack",nativeStats.hasAttribute(Attributes.ATTACK_DAMAGE)?nativeStats.getBaseValue(Attributes.ATTACK_DAMAGE):0);
        // refreshInfectionStats restores the saved attack and health after HOST is published, preserving health fraction.
        data.remove("InfectionNoSourceStats");
        getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(Math.max(.22,nativeStats.getBaseValue(Attributes.MOVEMENT_SPEED)*1.08));
        getAttribute(Attributes.FLYING_SPEED).setBaseValue(nativeStats.hasAttribute(Attributes.FLYING_SPEED)?Math.max(.35,nativeStats.getBaseValue(Attributes.FLYING_SPEED)*1.08):.35);
        getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(24);
        getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get()).setBaseValue(.4);
    }
    private void applyCompactEncounterAttributes(InfectedBossProfile profile) {
        getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(64);
        getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        xpReward=profile==InfectedBossProfile.ENDER_DRAGON?500:50;
    }
    @Override public EntityDimensions getDimensions(Pose pose) {
        if(isEvolved())return EntityDimensions.scalable(.95F*1.12F*tissueBodyScale(),2.16F*1.12F*tissueBodyScale());
        var data=hostData();InfectedBossProfile profile=bossProfile();
        if(profile!=null)return EntityDimensions.scalable(profile.width()*bodyScale(),profile.height()*bodyScale())
                ;
        if(!data.contains("Width"))return super.getDimensions(pose);
        float width=Mth.clamp(data.getFloat("Width"),.2F,16),height=Mth.clamp(data.getFloat("Height"),.2F,16);
        var frame=tissueFrame();
        if(nativeTissuePlan()==2){
            float upper=0;for(var entry:tissueInheritance().sources().entrySet())if(!entry.getKey().equals(speciesId())&&entry.getValue().plan()==0)
                upper=Math.max(upper,com.codex.blacklight.infection.TissueChimera.growth(entry.getValue(),0));
            float extra=width*upper;
            if(extra<=acceptedChimeraHeight||level()==null||level().getEntity(getId())!=this){
                acceptedChimeraHeight=extra;
            }else{
                float scale=tissueBodyScale();
                var candidate=EntityDimensions.scalable(width*Math.max(frame.x,frame.z),(height+extra)*frame.y).scale(scale).makeBoundingBox(position());
                if(level().getWorldBorder().isWithinBounds(candidate)&&level().noCollision(this,candidate))
                    acceptedChimeraHeight=extra;
            }
            height+=acceptedChimeraHeight;
        }else acceptedChimeraHeight=0;
        return EntityDimensions.scalable(width*Math.max(frame.x,frame.z),height*frame.y).scale(tissueBodyScale());
    }
    @Override protected float getStandingEyeHeight(Pose pose,EntityDimensions dimensions){
        if(isEvolved())return 1.95F*1.12F*tissueBodyScale();
        var profile=bossProfile();
        return profile==null?super.getStandingEyeHeight(pose,dimensions):profile.visualHeight()*bodyScale()*.77F;
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        if (HOST.equals(key)) liveHost = null;
        super.onSyncedDataUpdated(key);
        if(TISSUE_INHERITANCE.equals(key)){inheritanceCache=null;refreshDimensions();}
        if(TISSUE_BODY_SCALE.equals(key)||TISSUE_FRAME.equals(key))refreshDimensions();
        if(HOST.equals(key)) {
            appearance=null;appearanceAnimationTick=Integer.MIN_VALUE;appearanceSwing=false;appearanceAirborne=false;
            appearanceFailed=false;appearanceTickFailed=false;acceptedChimeraHeight=0;
            refreshDimensions();configureParts();
            // The client initially registered reserved IDs before HOST was received.
            // Drop unused parts once species is known; ordinary hordes do not need 20
            // extra entries in Forge's global multipart collision queries.
            if(level().getEntity(getId())==this)
                level().getPartEntities().removeIf(p->p instanceof InfectedHostPart part&&part.getParent()==this&&!part.active());
            if(!level().isClientSide&&bossBar!=null)updateBossBar(true);
        }
    }
    private String resolvedSpecies;
    private EntityType<?> resolvedType;
    private EntityType<?> sourceType() {
        String species=speciesId();
        if(species.equals(resolvedSpecies))return resolvedType;
        ResourceLocation id=ResourceLocation.tryParse(species);
        EntityType<?> type=id==null?null:BuiltInRegistries.ENTITY_TYPE.get(id);
        resolvedSpecies=species;
        return resolvedType=type==null||type==getType()?EntityType.PIG:type;
    }
    /** Only the two visual fields saved for an ordinary wolf. Deserializing a
     * complete tameable here also asks the server to convert a legacy owner name.
     * Custom or old tags and other species still use their own deserializer. */
    private static void restoreAppearance(Mob proxy,CompoundTag visual){
        if(proxy.getClass()==net.minecraft.world.entity.animal.Wolf.class&&proxy.getType()==EntityType.WOLF
                &&visual.size()==2&&visual.contains("Age",net.minecraft.nbt.Tag.TAG_INT)
                &&visual.contains("CollarColor",net.minecraft.nbt.Tag.TAG_BYTE)){
            int dye=visual.getByte("CollarColor");
            if(dye>=0&&dye<16){
                var wolf=(net.minecraft.world.entity.animal.Wolf)proxy;
                wolf.setAge(visual.getInt("Age"));
                wolf.setCollarColor(net.minecraft.world.item.DyeColor.byId(dye));
                return;
            }
        }
        proxy.readAdditionalSaveData(visual);
    }
    /** Detached render proxy. Never registered in the world or ticked as server AI. */
    public Mob appearance() {
        if(appearance==null&&!appearanceFailed) {
            Mob created=null;
            try{
                Entity value=sourceType().create(level());
                if(!(value instanceof Mob))value=EntityType.PIG.create(level());
                if(value instanceof Mob mob){
                    restoreAppearance(mob,hostData().getCompound("Visual"));
                    mob.setNoAi(true);
                    created=mob;
                }
            }catch(RuntimeException e){
                com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("Cannot create detached appearance proxy for {}",speciesId(),e);
                try{
                    Entity fallback=EntityType.PIG.create(level());
                    if(fallback instanceof Mob mob){mob.setNoAi(true);created=mob;}
                }catch(RuntimeException ignored){}
            }
            if(created==null)appearanceFailed=true;
            appearance=created;
        }
        return appearance;
    }
    public void advanceAppearanceAnimation() {
        if(appearance==null||appearanceAnimationTick==tickCount)return;
        appearanceAnimationTick=tickCount;
        if(appearance instanceof net.minecraft.world.entity.ambient.Bat bat){
            bat.setResting(false);
        }
        // Native client animation fields include squid tentacles, fish flops, allay wings,
        // golem attack clocks and modern AnimationStates. One client tick, never one per frame.
        if(level().isClientSide){
            boolean airborne=!onGround()&&!isInWaterOrBubble();
            if(appearance instanceof net.minecraft.world.entity.animal.Rabbit rabbit&&airborne&&!appearanceAirborne&&getDeltaMovement().y>.025)rabbit.handleEntityEvent((byte)1);
            appearanceAirborne=airborne;
            if(appearance instanceof net.minecraft.world.entity.animal.frog.Frog frog)
                frog.setPose(airborne&&getDeltaMovement().lengthSqr()>.001?Pose.LONG_JUMPING:Pose.STANDING);
            if(appearance instanceof net.minecraft.world.entity.monster.Shulker shulker)
                ((com.codex.blacklight.mixin.ShulkerPeekAccess)shulker).blacklight$peek(nativeAction().equals("SHULKER")?100:Math.floorMod(tickCount+getId(),160)<35?30:0);
            if(swinging&&!appearanceSwing&&(appearance instanceof net.minecraft.world.entity.animal.IronGolem||appearance instanceof net.minecraft.world.entity.monster.Ravager))appearance.handleEntityEvent((byte)4);
            appearanceSwing=swinging;
            if(!appearanceTickFailed){
                try{appearance.tick();}
                catch(RuntimeException e){appearanceTickFailed=true;com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("Disabling detached proxy tick for {}",speciesId(),e);}
            }
            appearance.copyPosition(this);appearance.setDeltaMovement(getDeltaMovement());
            if(appearance instanceof net.minecraft.world.entity.animal.Squid squid){
                long time=level().getGameTime(),seed=getUUID().getLeastSignificantBits();
                squid.oldTentacleMovement=com.codex.blacklight.infection.NativeSpeciesMotion.squidPhase(time-1,seed);squid.tentacleMovement=com.codex.blacklight.infection.NativeSpeciesMotion.squidPhase(time,seed);
                squid.oldTentacleAngle=com.codex.blacklight.infection.NativeSpeciesMotion.squidTentacle(time-1,seed);squid.tentacleAngle=com.codex.blacklight.infection.NativeSpeciesMotion.squidTentacle(time,seed);
            }
        }
        // Air/water anatomy must keep flapping/swimming when a locomotor organ grows.
        appearance.walkAnimation.update(walkAnimation.speed()*(family().equals("ground")?1-.55F*tissueTentacles():1),.4F);
        appearance.setAggressive(getTarget()!=null||!nativeAction().isEmpty());
        if(appearance instanceof net.minecraft.world.entity.monster.warden.Warden warden){
            if(nativeAction().equals("SONIC"))warden.sonicBoomAnimationState.startIfStopped(tickCount-(int)nativeActionElapsed(0));else warden.sonicBoomAnimationState.stop();
            if(swinging)warden.attackAnimationState.startIfStopped(tickCount);else warden.attackAnimationState.stop();
        }
        if(appearance instanceof net.minecraft.world.entity.monster.Ghast ghast)ghast.setCharging(!nativeAction().isEmpty());
        if(appearance instanceof net.minecraft.world.entity.monster.Creeper creeper)creeper.setSwellDir(nativeAction().equals("CREEPER")?1:-1);
        if(appearance instanceof net.minecraft.world.entity.monster.AbstractSkeleton skeleton)skeleton.setAggressive(!nativeAction().isEmpty());
    }
    @Override protected Component getTypeName() {
        if(devourerIdentity()||DevourerFeedingSystem.isDevourer(this))return Component.translatable("entity.blacklight.devourer");
        return Component.translatable(giantBoss()?"entity.blacklight.infected_boss_name":"entity.blacklight.infected_host_name",sourceType().getDescription());
    }
    private long yieldPlayerUntil;
    public void yieldToSpider(boolean yield){
        yieldPlayerUntil=yield?level().getGameTime()+14:0;
        if(yield && getTarget() instanceof Player){
            if(!com.codex.blacklight.combat.ConsumeControl.protectedEntity(this) && !com.codex.blacklight.combat.ConsumeSystem.inFlight(this))evolvedCombat.interrupt();
            setTarget(null);
        }
    }
    @Override public void setTarget(LivingEntity target){
        if(target instanceof Player && level().getGameTime()<yieldPlayerUntil)return;
        super.setTarget(target);
    }
    public double tissuePursuit(LivingEntity target) {
        return tissueLineage()==null?ordinaryPursuit(target):1;
    }
    private double ordinaryPursuit(LivingEntity target) {
        if(target==null||!validTarget(target))return 1;
        return com.codex.blacklight.infection.TissuePursuitSystem.converted(this,target,nicheMemory);
    }
    private boolean committedOrganPose(){
        return com.codex.blacklight.infection.TissueSpecialized.curled(this)
                ||com.codex.blacklight.infection.TissueSecretion.venting(this);
    }
    private boolean validTarget(LivingEntity target) {
        if(target==null||target==this||!target.isAlive()||target instanceof HiveTendril)return false;
        if(!com.codex.blacklight.infection.TissueEcology.permits(this,target))return false;
        if(DevourerFeedingSystem.isDevourer(this)&&!giantBoss())return false;
        if(DevourerFeedingSystem.isDevourer(this)&&(!(target instanceof Player)
                ||!DevourerFeedingSystem.withinTerritory(this,target)))return false;
        // Player infection grants powers, not allegiance to hostile infected hosts.
        if(target instanceof Player player)return level().getGameTime()>=yieldPlayerUntil && !player.isCreative()&&!player.isSpectator();
        return TissueCompetition.contender(this,target)||!BlacklightInfectionSystem.isInfected(target);
    }
    @Override protected void registerGoals() {
        targetSelector.addGoal(0,new NearestAttackableTargetGoal<>(this,Player.class,5,true,false,target->isEvolved()&&validTarget(target)){
            {setUnseenMemoryTicks(240);}
            @Override public boolean canUse(){
                if(!isEvolved())return false;
                targetConditions.range(com.codex.blacklight.infection.EvolvedBalance.PLAYER_DETECTION);
                return super.canUse();
            }
        });
        targetSelector.addGoal(1,new net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal(this){
            @Override public boolean canUse(){return getLastHurtByMob()!=null&&validTarget(getLastHurtByMob())&&super.canUse();}
            @Override public boolean canContinueToUse(){return getTarget()!=null&&validTarget(getTarget())&&super.canContinueToUse();}
        });
        goalSelector.addGoal(0,new FloatGoal(this){
            @Override public boolean canUse(){return !family().equals("water")&&super.canUse();}
        });
        goalSelector.addGoal(1,new Goal() {
            { setFlags(java.util.EnumSet.of(Goal.Flag.MOVE,Goal.Flag.LOOK)); }
            @Override public boolean canUse() {
                boolean hull=com.codex.blacklight.military.vehicle.VehicleHullAttackGoal.handles(BlacklightInfectedHost.this);
                return isMetamorphosing()||!hull&&(committedOrganPose()||!nativeAction().isEmpty()||isEvolved()&&getTarget()!=null||organActionCore()!=null)
                        ||vascular.active()||vascular.seeking()||DevourerFeedingSystem.controls(BlacklightInfectedHost.this)||TissueCompetition.controls(BlacklightInfectedHost.this);
            }
            @Override public boolean canContinueToUse() { return canUse(); }
        });
        goalSelector.addGoal(2,new MeleeAttackGoal(this,1.1,true) {
            private final com.codex.blacklight.infection.InfectedPursuit groupMove=new com.codex.blacklight.infection.InfectedPursuit(BlacklightInfectedHost.this);
            @Override public void stop(){groupMove.stop();super.stop();}
            @Override public void tick(){
                if(groupMove.steer(BlacklightInfectedHost.this.getTarget()))return;
                super.tick();
                var h=BlacklightInfectedHost.this;
                var target=h.getTarget();
                if(target==null||!target.isAlive()||h.getNavigation().isDone()||h.organActionCore()!=null
                        ||!h.nativeAction().isEmpty()||h.isColossusStaggered()||h.isMetamorphosing()
                        ||TissueCompetition.controls(h)||DevourerFeedingSystem.controls(h))return;
                var form=h.tissueLineage();
                if(form==null){
                    double pace=h.ordinaryPursuit(target);
                    if(pace!=1)h.getNavigation().setSpeedModifier(1.1*pace);
                    return;
                }
                double width=Math.max(.6,h.getBbWidth());
                double gap=(h.distanceTo(target)-(h.getBbWidth()+target.getBbWidth())*.5)/width;
                h.getNavigation().setSpeedModifier(1.1*form.pursuit(gap));
            }
            @Override public boolean canUse() { return !isEvolved()&&!nativeCombat.ownsGroundCombat()&&!isMetamorphosing()&&!DevourerFeedingSystem.controls(BlacklightInfectedHost.this)&&family().equals("ground")&&super.canUse(); }
            @Override public boolean canContinueToUse() { return !ModAttachments.peekData(BlacklightInfectedHost.this,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY).active()&&super.canContinueToUse(); }
            @Override protected void checkAndPerformAttack(LivingEntity target,double distanceSquared) {
                if(committedOrganPose()||!nativeAction().isEmpty()||nativeCombat.ownsGroundCombat()||organActionCore()!=null||vascular.active()||TissueCompetition.controls(BlacklightInfectedHost.this))return;
                if(target instanceof Mob prey&&TissueCompetition.tryStart(BlacklightInfectedHost.this,prey))return;
                if(organAbilities.tryStart(target))return;
                if(tissueStrikeElapsed(0)<0&&attackCooldown==0&&isWithinMeleeAttackRange(target)&&getSensing().hasLineOfSight(target)) {
                    resetAttackCooldown();swing(InteractionHand.MAIN_HAND);doHurtTarget(target);attackCooldown=recoverTissueAction(giantBoss()?40:20);
                }
            }
        });
        goalSelector.addGoal(6,new WaterAvoidingRandomStrollGoal(this,.8) {
            @Override public boolean canUse() { return !DevourerFeedingSystem.isDevourer(BlacklightInfectedHost.this)&&family().equals("ground")&&super.canUse(); }
        });
        targetSelector.addGoal(1,new com.codex.blacklight.infection.HiveAlarm(this));
        targetSelector.addGoal(2,new NearestAttackableTargetGoal<>(this,LivingEntity.class,10,true,false,target->validTarget(target)&&!(target instanceof BlacklightInfectedHost)&&com.codex.blacklight.infection.InfectedAirTargets.permits(this,target)));
    }
    @Override public boolean isWithinMeleeAttackRange(LivingEntity target) {
        if(!hasMultipartBody()){
            // Keep the 1.21 host's bounded physical reach. The older Mob fallback
            // squares twice its width and otherwise swallows the organ's range.
            var body=getBoundingBox();var vehicle=getVehicle();
            if(vehicle!=null){var hull=vehicle.getBoundingBox();body=new AABB(
                    Math.min(body.minX,hull.minX),body.minY,Math.min(body.minZ,hull.minZ),
                    Math.max(body.maxX,hull.maxX),body.maxY,Math.max(body.maxZ,hull.maxZ));}
            double reach=Math.sqrt(2.04F)-.6F;
            return body.inflate(reach,0,reach).intersects(target.getBoundingBox());
        }
        // Reach from nearby body/limbs, never from the full wingspan as one attack radius.
        for(AABB box:combatHitboxes())if(box.inflate(giantBoss()?1.25:.7).intersects(target.getBoundingBox()))return true;
        return false;
    }
    private void setupNavigation() {
        if(navigationReady&&navigationFamily.equals(family()))return;
        navigationReady=true;navigationFamily=family();setNoGravity(family().equals("air"));
        if(family().equals("air")) {
            moveControl=new FlyingMoveControl(this,20,true);navigation=new FlyingPathNavigation(this,level());
        } else {
            moveControl=new net.minecraft.world.entity.ai.control.MoveControl(this);
            navigation=family().equals("water")?new WaterBoundPathNavigation(this,level()):new com.codex.blacklight.infection.PursuitNavigation(this,level());
            if(navigation instanceof GroundPathNavigation ground)ground.setCanFloat(true);
        }
    }
    private Vec3 airDestination;
    private int airRoamCooldown;
    /** Idle fliers need actual flight steering; ground stroll goals never supply an air destination. */
    private void roamInAir(){
        if(!(level() instanceof ServerLevel server))return;
        getNavigation().stop();
        if(--airRoamCooldown<=0||airDestination==null||position().distanceToSqr(airDestination)<2||horizontalCollision){
            airRoamCooldown=25+random.nextInt(25);airDestination=null;
            for(int attempt=0;attempt<6;attempt++){
                var goal=position().add(random.nextDouble()*12-6,onGround()?2+random.nextDouble()*2:random.nextDouble()*4-1,random.nextDouble()*12-6);
                var box=getBoundingBox().move(goal.subtract(position()));
                if(!server.hasChunksAt(net.minecraft.core.BlockPos.containing(box.minX,box.minY,box.minZ),net.minecraft.core.BlockPos.containing(box.maxX,box.maxY,box.maxZ))
                        ||!server.noCollision(this,box)||server.containsAnyLiquid(box))continue;
                if(server.clip(new net.minecraft.world.level.ClipContext(getBoundingBox().getCenter(),goal.add(0,getBbHeight()*.5,0),net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,this)).getType()!=net.minecraft.world.phys.HitResult.Type.MISS)continue;
                airDestination=goal;break;
            }
        }
        if(airDestination!=null){
            var aim=airDestination.subtract(position());
            setDeltaMovement(getDeltaMovement().scale(.85).add(aim.normalize().scale(.055)));
            setYRot(Mth.rotLerp(.15F,getYRot(),(float)(Mth.atan2(-aim.x,aim.z)*Mth.RAD_TO_DEG)));yBodyRot=getYRot();
        }
    }
    @Override public void travel(Vec3 input){
        setNoGravity(family().equals("air")||family().equals("water")&&isInWater());
        if(family().equals("water")&&isInWater()){
            if(isControlledByLocalInstance()){moveRelative(.025F,input);move(net.minecraft.world.entity.MoverType.SELF,getDeltaMovement());setDeltaMovement(getDeltaMovement().scale(.9));}
            calculateEntityAnimation(false);
        }else if(family().equals("air")&&!isInWater()&&!isInLava()){
            if(isControlledByLocalInstance()){
                moveRelative(.02F,input);move(net.minecraft.world.entity.MoverType.SELF,getDeltaMovement());
                setDeltaMovement(getDeltaMovement().scale(.91));
            }
            calculateEntityAnimation(false);
        }else super.travel(input);
    }
    @Override public void tick() {
        super.tick();if(isRemoved()||!ModAttachments.available(this))return;updateParts();
        if(level().isClientSide){
            if(!com.codex.blacklight.disguise.MorphBodyManager.isAnyMorphProxy(this))
                advanceFootfall(tickCount,getX()-xo,getZ()-zo);
            return;
        }
        if(com.codex.blacklight.disguise.MorphBodyManager.isMorphBody(this))return;
        if (pendingGrowthMilestone) settleGrowthMilestone();
        setupNavigation();
        if(tickCount%20==0)refreshInfectionStats();
        TissueDefenseSystem.tick(this);
        if(isAlive()&&tissueClockRunning()){
            if(tissueRecoveryTicks>0)tissueRecoveryTicks--;
            if(++tissueClock>=TISSUE_BATCH){
                tissueClock=0;
                digestTissue(TISSUE_BATCH,tissueSpeed(),true);
            }
        }
        if(level() instanceof ServerLevel colossusServer){
            com.codex.blacklight.infection.ColossusPhysics.tickStride(this,colossusServer,tissueBodyScale());
            if(colossusStaggerTicks>0){
                colossusStaggerTicks--;
                if(colossusStaggerTicks>75)getNavigation().stop();
                if(colossusStaggerTicks==0)entityData.set(COLOSSUS_STAGGERED,false);
            }else if(!isEvolved()&&!hasMultipartBody()&&!com.codex.blacklight.combat.ImpactControl.stunned(this)){
                com.codex.blacklight.infection.ColossusArchetypeCombat.tick(this,colossusServer,nativeTissuePlan(),tissueInheritance(),speciesId(),tissueBodyScale(),getTarget());
            }
        }
        if(isAlive()&&tissueMetabolismActive())nextTissueForage=TissueFeeding.scavenge(this,nextTissueForage);
        if(vascular.tick(this)){nativeCombat.interrupt();return;}
        entityData.set(DEVOURER,DevourerFeedingSystem.isDevourer(this));
        DevourerFeedingSystem.tick(this);
        tickBoss();
        if(tickEvolvedMorph())return;
        if(TissueCompetition.tick(this)){nativeCombat.interrupt();if(organActionCore()!=null)organAbilities.interrupt();return;}
        if(hasMultipartBody())setAirSupply(getMaxAirSupply());
        if(ModAttachments.peekData(this,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY).active()||com.codex.blacklight.combat.ImpactControl.stunned(this)) { nativeCombat.interrupt();organAbilities.interrupt();evolvedCombat.interruptForHit();clearTissueStrike();getNavigation().stop();return; }
        // The same lawful living target now occupies a real mechanical hull. Release old
        // living-only actions before their contact callbacks, without stopping hull approach every tick.
        if(com.codex.blacklight.military.vehicle.VehicleHullAttackGoal.handles(this)){
            if(!nativeAction().isEmpty())nativeCombat.interrupt();
            if(organActionCore()!=null)organAbilities.interrupt();
            if(!evolvedAction().isEmpty()||evolvedEngaged())evolvedCombat.interrupt();
            if(attackCooldown>0)attackCooldown--;
            clearTissueStrike();return;
        }
        if(isNoAi() && getPersistentData().hasUUID("PounceCaller"))return;
        if(isEvolved()&&evolvedCombat.tick())return;
        com.codex.blacklight.infection.TissueSpecialized.tick(this);
        if(committedOrganPose())return;
        if(nativeCombat.tick())return;
        if(com.codex.blacklight.infection.InfectedAirContact.aircraft(getTarget())!=null)return;
        if(organAbilities.tick())return;
        if(attackCooldown>0)attackCooldown--;
        if(tickTissueStrike())return;
        if(com.codex.blacklight.infection.TissueEcology.move(this))return;
        if(!isAlive()||isNoAi()||level().getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL||family().equals("ground"))return;
        var target=getTarget();if(target==null||!validTarget(target)){if(family().equals("air"))roamInAir();else if(family().equals("water"))roamInWater();return;}
        if(family().equals("water")&&!isInWater())return;
        getLookControl().setLookAt(target,20,20);
        Vec3 direction=target.getBoundingBox().getCenter().subtract(getBoundingBox().getCenter());
        if(encounterBoss()) {
            // Keep the lower body above terrain; ranged basics can engage ground targets.
            double desiredY=target.getY()+3;
            Vec3 steering=new Vec3(direction.x,desiredY-getY(),direction.z);
            if(dragonFightId()!=null) {
                // The End fight keeps only its arena loaded. Do not pursue a player into
                // unloaded outer chunks and make the fight manager spawn a second dragon.
                Vec3 center=new Vec3(hostData().getInt("DragonOriginX"),desiredY,hostData().getInt("DragonOriginZ"));
                Vec3 offset=new Vec3(target.getX()-center.x,0,target.getZ()-center.z);
                if(offset.horizontalDistanceSqr()>96*96)offset=offset.normalize().scale(96);
                steering=center.add(offset).subtract(position());
            }
            double horizontal=Math.sqrt(steering.horizontalDistanceSqr());
            Vec3 acceleration=steering.normalize().scale(horizontal>(giantBoss()?28:12)?.045:0);
            acceleration=acceleration.add(0,Mth.clamp((desiredY-getY())*.004,-.025,.025),0);
            if(hasLineOfSight(target))setDeltaMovement(getDeltaMovement().scale(.92).add(acceleration));
            setYRot(Mth.rotLerp(.09F,getYRot(),(float)(Mth.atan2(-direction.x,direction.z)*Mth.RAD_TO_DEG)));yBodyRot=getYRot();
            if(attackCooldown==0&&hasLineOfSight(target)&&direction.lengthSqr()<96*96)basicBossProjectile(target);
        } else {
            Vec3 steering=direction;
            if(family().equals("air")){
                if(direction.horizontalDistanceSqr()>9)steering=steering.add(0,Math.max(1.5,getBbHeight()),0);
                if(onGround())steering=steering.add(0,2,0);
                setYRot(Mth.rotLerp(.15F,getYRot(),(float)(Mth.atan2(-direction.x,direction.z)*Mth.RAD_TO_DEG)));yBodyRot=getYRot();
            }
            if(hasLineOfSight(target))setDeltaMovement(getDeltaMovement().scale(.85).add(steering.normalize().scale(.055*tissuePursuit(target))));
            if(direction.lengthSqr()<Math.pow(getBbWidth()+target.getBbWidth()+.6,2)&&hasLineOfSight(target)&&attackCooldown==0) {
                swing(InteractionHand.MAIN_HAND);doHurtTarget(target);attackCooldown=recoverTissueAction(24);
            }
        }
    }
    private void clearTissueStrike() {
        com.codex.blacklight.infection.TissueGrapples.release(this);
        entityData.set(TISSUE_GRIP_RELEASE,-1L);
        entityData.set(TISSUE_STRIKE_STARTED,-1L);entityData.set(TISSUE_STRIKE_TARGET,-1);
    }
    private void roamInWater(){
        if(!isInWater()||!(level() instanceof ServerLevel server))return;
        if(--airRoamCooldown<=0||airDestination==null||position().distanceToSqr(airDestination)<.5||horizontalCollision){
            airRoamCooldown=25+random.nextInt(25);airDestination=null;
            for(int i=0;i<6;i++){var goal=position().add(random.nextDouble()*7-3.5,random.nextDouble()*3-1.5,random.nextDouble()*7-3.5);var pos=net.minecraft.core.BlockPos.containing(goal);
                if(server.hasChunkAt(pos)&&server.getFluidState(pos).is(net.minecraft.tags.FluidTags.WATER)&&server.noCollision(this,getBoundingBox().move(goal.subtract(position())))){airDestination=goal;break;}
            }
        }
        if(airDestination!=null){var aim=airDestination.subtract(position());setDeltaMovement(getDeltaMovement().scale(.85).add(aim.normalize().scale(.045)));setYRot(Mth.rotLerp(.12F,getYRot(),(float)(Mth.atan2(-aim.x,aim.z)*Mth.RAD_TO_DEG)));yBodyRot=getYRot();}
    }
    private void rememberTissueContact(LivingEntity target) {
        Vec3 centre=getBoundingBox().getCenter();AABB box=target.getBoundingBox();
        Vec3 point=new Vec3(Mth.clamp(centre.x,box.minX,box.maxX),Mth.clamp(centre.y,box.minY,box.maxY),Mth.clamp(centre.z,box.minZ,box.maxZ)).subtract(position());
        double limit=getBbWidth()+tissueOrganReach()*2+2;
        if(point.length()>limit)point=point.normalize().scale(limit);
        entityData.set(TISSUE_STRIKE_POINT,new org.joml.Vector3f((float)point.x,(float)point.y,(float)point.z));
    }
    private boolean inTissueRange(LivingEntity target) {
        float reach=tissueOrganReach();
        return reach>0&&getBoundingBox().inflate(reach,reach*.65,reach).intersects(target.getBoundingBox());
    }
    /** Server-owned windup/contact/retraction. Neither render frames nor attached mesh count deal damage. */
    private boolean tickTissueStrike() {
        if(!isAlive()||isNoAi()||hasMultipartBody()||devourerIdentity()
                ||level().getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL) { clearTissueStrike();return false; }
        int elapsed=(int)tissueStrikeElapsed(0);
        if(elapsed>=0) {
            var entity=level().getEntity(tissueStrikeTargetId());
            if(elapsed>=TissueOrgans.DURATION||elapsed<=TissueOrgans.HIT&&(!(entity instanceof LivingEntity target)||!validTarget(target))) {
                clearTissueStrike();return false;
            }
            getNavigation().stop();
            if(entity instanceof LivingEntity target) {
                getLookControl().setLookAt(target,30,30);
                if(elapsed==TissueOrgans.HIT) {
                    if(target instanceof Mob prey&&TissueCompetition.tryStart(this,prey))return true;
                    rememberTissueContact(target);
                    if(inTissueRange(target)&&hasLineOfSight(target)){
                        swing(InteractionHand.MAIN_HAND);
                        if(doHurtTarget(target)&&organPower(TissueCore.GRASP)>0&&com.codex.blacklight.infection.TissueGrapples.grab(this,target,TissueOrgans.GRAB_RELEASE-TissueOrgans.HIT))
                            entityData.set(TISSUE_GRIP_RELEASE,level().getGameTime()+TissueOrgans.GRAB_RELEASE-TissueOrgans.HIT);
                    }
                }
                if(elapsed>TissueOrgans.HIT) {
                    if(com.codex.blacklight.infection.TissueGrapples.owner(target)==this)rememberTissueContact(target);
                    else if(tissueGripReleaseAt()>level().getGameTime())entityData.set(TISSUE_GRIP_RELEASE,level().getGameTime());
                }
            }
            return true;
        }
        var target=getTarget();
        if(attackCooldown==0&&target!=null&&validTarget(target)&&inTissueRange(target)&&hasLineOfSight(target)) {
            rememberTissueContact(target);
            entityData.set(TISSUE_STRIKE_TARGET,target.getId());entityData.set(TISSUE_STRIKE_STARTED,level().getGameTime());
            attackCooldown=TissueOrgans.DURATION+recoverTissueAction(18);getNavigation().stop();return true;
        }
        return false;
    }
    private void basicBossProjectile(LivingEntity target) {
        Vec3 origin=position().add(0,bossProfile().visualHeight()*bodyScale()*.8,0);
        for(InfectedHostPart part:parts)if(part.active()&&part.partName().equals("head")){origin=part.getBoundingBox().getCenter();break;}
        Vec3 aim=target.getBoundingBox().getCenter().subtract(origin).normalize();
        origin=origin.add(aim.scale(Math.max(.6,7*bodyScale())));
        Entity projectile=bossProfile()==InfectedBossProfile.WITHER?new WitherSkull(level(),this,aim.x,aim.y,aim.z) {
            @Override protected boolean canHitEntity(Entity target) { return !target.is(BlacklightInfectedHost.this)&&super.canHitEntity(target); }
        }:new DragonFireball(level(),this,aim.x,aim.y,aim.z) {
            @Override protected boolean canHitEntity(Entity target) { return !target.is(BlacklightInfectedHost.this)&&super.canHitEntity(target); }
        };
        projectile.setPos(origin);level().addFreshEntity(projectile);swing(InteractionHand.MAIN_HAND);
        attackCooldown=bossProfile()==InfectedBossProfile.WITHER?60:100;
    }
    private void tickBoss() {
        if(isAlive()&&dragonFightId()!=null)refreshDragonFight();
        updateBossBar(tickCount%20==0);
    }
    private boolean hasEncounterHealthBar() {
        return encounterBoss()||DevourerFeedingSystem.isDevourer(this)||hasMultipartBody()&&evolutionTicks()>0;
    }
    private Component encounterBarName() {
        if(!giantBoss()&&evolutionTicks()==0&&!DevourerFeedingSystem.isDevourer(this))return getDisplayName();
        String stage=giantBoss()?"colossal":evolutionTicks()>0&&hostData().getBoolean("EvolutionRegressing")?"regressing":evolutionTicks()>=12000?"awakening"
                :evolutionTicks()>=6000?"incubating":evolutionTicks()>0?"malformed":"nursery";
        return Component.translatable("bossbar.blacklight.host_stage",getDisplayName(),
                Component.translatable("bossbar.blacklight.stage_"+stage));
    }
    private boolean eligibleViewer(ServerPlayer player) {
        return player.isAlive()&&!player.isSpectator()&&player.level()==level()&&player.distanceToSqr(this)<160*160;
    }
    private void updateBossBar(boolean refreshViewers) {
        boolean visible=isAlive()&&hasEncounterHealthBar()&&dragonFightId()==null;
        bossBar.setVisible(visible);
        if(!visible){bossBar.removeAllPlayers();return;}
        bossBar.setName(encounterBarName());
        bossBar.setProgress(com.codex.blacklight.util.MathCompat.clamp(getHealth()/Math.max(1,getMaxHealth()),0,1));
        if(refreshViewers) {
            for(var player:List.copyOf(bossBar.getPlayers()))
                if(!trackingPlayers.contains(player)||!eligibleViewer(player))bossBar.removePlayer(player);
            for(var player:trackingPlayers)if(eligibleViewer(player))bossBar.addPlayer(player);
        }
    }
    @Override public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        if (com.codex.blacklight.disguise.MorphBodyManager.isMorphBody(this)) return;
        trackingPlayers.add(player);updateBossBar(true);
    }
    @Override public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);trackingPlayers.remove(player);bossBar.removePlayer(player);
    }
    public UUID dragonFightId() { return hostData().hasUUID("DragonFight")?hostData().getUUID("DragonFight"):null; }
    /** Preserve the vanilla portal/gateway/respawn progression until the replacement dies. */
    public void refreshDragonFight() {
        UUID id=dragonFightId();
        if(id==null||!(level() instanceof ServerLevel server)||server.getDragonFight()==null)return;
        if(dragonFightProxy==null) {
            dragonFightProxy=EntityType.ENDER_DRAGON.create(level());if(dragonFightProxy==null)return;dragonFightProxy.setUUID(id);
        }
        dragonFightProxy.setHealth(dragonFightProxy.getMaxHealth()*getHealth()/getMaxHealth());
        dragonFightProxy.setCustomName(getDisplayName());server.getDragonFight().updateDragon(dragonFightProxy);
    }
    @Override public void die(DamageSource source) {
        super.die(source);
        // NeoForge may cancel LivingDeath (revive/totem mods). Finish the End fight
        // only after vanilla accepted death, never just because die() was invoked.
        if(!level().isClientSide&&dead){
            if(isMetamorphosing())publishEvolvedState(0);
            if(!bossDefeated) {
                DevourerFeedingSystem.release(this);
                bossDefeated=true;
                bossBar.removeAllPlayers();
                if(dragonFightId()!=null&&level() instanceof ServerLevel server&&server.getDragonFight()!=null) {
                    refreshDragonFight();if(dragonFightProxy!=null)server.getDragonFight().setDragonKilled(dragonFightProxy);
                }
            }
        }
    }
    public boolean claimGanglion() {
        if (!isEvolved() || level().isClientSide || getPersistentData().getBoolean("BlacklightGanglionClaimed")) return false;
        getPersistentData().putBoolean("BlacklightGanglionClaimed", true);
        return true;
    }
    @Override protected void dropCustomDeathLoot(DamageSource source,int looting,boolean recentlyHit) {
        super.dropCustomDeathLoot(source,looting,recentlyHit);
        if (claimGanglion()) spawnAtLocation(com.codex.blacklight.registry.ModItems.EVOLVED_GANGLION.get());
        // This hook already observes doMobLoot, drop capture, and LivingDrops cancellation.
        if(bossProfile()==InfectedBossProfile.WITHER)spawnAtLocation(net.minecraft.world.item.Items.NETHER_STAR);
    }
    @Override public void knockback(double strength,double x,double z){
        if(!evolvedControlProtected()&&!TissueCompetition.controls(this))super.knockback(strength,x,z);
    }
    /** Run after vanilla's same-hit cooldown comparison, on the accepted difference.
     * Forge supplies the accepted same-hit difference through the method argument. */
    @Override protected void actuallyHurt(DamageSource source,float amount){
        float incoming=amount;
        float shielded=level().isClientSide?incoming:evolvedCombat.protect(source,incoming),shieldReduction=Math.max(0,incoming-shielded);
        var protection=level().isClientSide?new TissueDefense.Decision(amount,0,0):TissueDefenseSystem.incoming(this,source,com.codex.blacklight.infection.TissueSpecialized.incoming(this,source,shielded));
        float before=getHealth(),absorbed=getAbsorptionAmount(),maximum=getMaxHealth();
        super.actuallyHurt(source,protection.damage());
        if(!level().isClientSide&&(getHealth()<before||getAbsorptionAmount()<absorbed)){defense.accepted(protection,maximum,level().getGameTime());evolvedCombat.acceptedShield(shieldReduction);publishDefense();}
    }
    @Override public boolean hurt(DamageSource source,float amount) {
        if(evolvedCombat.evading()&&!source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY))return false;
        if(encounterBoss()&&source.getEntity()==this)return false;
        var hitZone=com.codex.blacklight.infection.ColossusPhysics.HitZone.NONE;
        float hitMult=1.0F;
        if(!level().isClientSide&&!hasMultipartBody()&&tissueBodyScale()>=com.codex.blacklight.infection.ColossusPhysics.WEAKPOINT_MIN_SCALE
                &&!com.codex.blacklight.combat.CrossModCombat.administrative(source)&&source.getSourcePosition()!=null){
            // A missing origin (e.g. starvation) is not a chest strike. For
            // melee the vanilla source is the attacker's feet, not the blade.
            var contact=source.getSourcePosition();
            var direct=source.getDirectEntity();
            double impactY=direct instanceof LivingEntity&&direct==source.getEntity()&&contact.equals(direct.position())
                    ?direct.getEyeY():contact.y;
            hitZone=com.codex.blacklight.infection.ColossusPhysics.classifyHit(getY(),getBbHeight(),impactY,tissueBodyScale());
            hitMult=com.codex.blacklight.infection.ColossusPhysics.weakPointMultiplier(hitZone,colossusStaggerTicks>0);
            amount=com.codex.blacklight.infection.ColossusPhysics.scaleHit(amount,hitMult);
        }
        float before=getHealth(),maximum=getMaxHealth();boolean accepted=super.hurt(source,amount);
        if(accepted&&!level().isClientSide&&getHealth()<before&&hitMult>1.0F&&level() instanceof ServerLevel wpServer){
            wpServer.sendParticles(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(1F,.35F,.15F),1.6F),
                    getX(),getY()+getBbHeight()*.55,getZ(),14,getBbWidth()*.25,getBbHeight()*.18,getBbWidth()*.25,.05);
            wpServer.playSound(null,getX(),getY(),getZ(),net.minecraft.sounds.SoundEvents.AMETHYST_CLUSTER_BREAK,net.minecraft.sounds.SoundSource.HOSTILE,1.4F,.65F);
        }
        if(accepted&&!level().isClientSide&&getHealth()<before&&hitZone==com.codex.blacklight.infection.ColossusPhysics.HitZone.LEGS&&colossusStaggerTicks<=0&&maximum>0){
            colossusLegDamage+=(before-getHealth());
            if(colossusLegDamage>=maximum*com.codex.blacklight.infection.ColossusPhysics.STAGGER_THRESHOLD_FRACTION){
                colossusLegDamage=0F;
                colossusStaggerTicks=com.codex.blacklight.infection.ColossusPhysics.STAGGER_DURATION_TICKS;
                entityData.set(COLOSSUS_STAGGERED,true);
                level().playSound(null,getX(),getY(),getZ(),net.minecraft.sounds.SoundEvents.RAVAGER_ROAR,net.minecraft.sounds.SoundSource.HOSTILE,2.5F,.5F);
                if(level() instanceof ServerLevel stServer)
                    stServer.sendParticles(net.minecraft.core.particles.ParticleTypes.CAMPFIRE_COSY_SMOKE,getX(),getY()+.25,getZ(),18,getBbWidth()*.45,.3,getBbWidth()*.45,.04);
            }
        }
        if(accepted&&!level().isClientSide&&getHealth()<before){
            if(before-getHealth()>=maximum*.01F)nicheDamage=true;
            TissueRemodeling.receipt(this,source,remodelHistory);
            com.codex.blacklight.infection.TissueSpecialized.injured(this,source,before-getHealth());
            tissueRecoveryTicks=TissueMetabolism.repairDelay();TissueCompetition.damaged(this,before-getHealth());
            vitals.damaged((before-getHealth())/Math.max(.001,maximum));
            vascular.interrupt(this);
            if(before-getHealth()>=maximum*.025F)tissueRecoveryTicks=recoverTissueAction(tissueRecoveryTicks);
            publishVitals();
            if(before-getHealth()>=maximum*.1F)organAbilities.interrupt();
            if(before-getHealth()>=maximum*.1F&&isMetamorphosing()&&!isEvolved())publishEvolvedState(3);
        }
        if(accepted&&!level().isClientSide&&!hasMultipartBody()&&com.codex.blacklight.infection.TissueCore.quality(tissueAge())>=2&&maximum>0){
            float loss=Math.max(0,before-getHealth());
            float durability=nativeTissueCore()==TissueCore.CARAPACE?.5F:.3F;
            float old=tissueCoreFracture(),next=com.codex.blacklight.forge.WingMath.clamp(old+loss/maximum/durability,0,1);
            entityData.set(TISSUE_CORE_FRACTURE,next);
            if(old<1&&next>=1&&level() instanceof ServerLevel server){
                server.sendParticles(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.38F,.025F,.035F),1.4F),getX(),getY()+getBbHeight()*.6,getZ(),16,getBbWidth()*.3,getBbHeight()*.2,getBbWidth()*.3,.05);
            }
        }
        if(accepted&&!level().isClientSide&&getHealth()<before)TissueCompetition.captureAfterContact(this,source);
        return accepted;
    }
    @Override public void remove(RemovalReason reason) {
        if(!level().isClientSide){DevourerFeedingSystem.release(this);TissueCompetition.release(this);com.codex.blacklight.infection.ColossusArchetypeCombat.forget(this);}
        if(bossBar!=null)bossBar.removeAllPlayers();if(trackingPlayers!=null)trackingPlayers.clear();super.remove(reason);
    }
    @Override protected boolean shouldDespawnInPeaceful() { return !encounterBoss(); }
    @Override public boolean fireImmune() { return giantBoss()||sourceType().fireImmune(); }
    /** The movement column is not an extra damage surface between a giant's legs. */
    @Override public boolean isPickable() { return !hasMultipartBody()&&super.isPickable(); }
    @Override public boolean isPushable() { return !hasMultipartBody()&&super.isPushable(); }
    @Override protected void doPush(Entity entity) {
        if(!hasMultipartBody()||combatHitboxes().stream().anyMatch(box->box.intersects(entity.getBoundingBox())))super.doPush(entity);
    }
    @Override public boolean shouldRenderAtSqrDistance(double distance) { return giantBoss()?distance<256*256:super.shouldRenderAtSqrDistance(distance); }
    @Override public AABB getBoundingBoxForCulling() { return hasMultipartBody()?combatBounds():super.getBoundingBoxForCulling(); }
    @Override public boolean isMultipartEntity() { return true; }
    @Override public InfectedHostPart[] getParts() { return speciesId().isEmpty()?parts:activeParts; }
    @Override public void setId(int id) {
        super.setId(id);if(parts!=null)for(int i=0;i<parts.length;i++)if(parts[i]!=null)parts[i].setId(id+i+1);
    }
    private void configureParts() {
        if(parts==null)return;InfectedBossProfile profile=bossProfile();
        for(int i=0;i<parts.length;i++)if(parts[i]!=null)parts[i].configure(profile!=null&&i<profile.parts().size()?profile.parts().get(i):null,bodyScale());
        activeParts=profile==null?new InfectedHostPart[0]:java.util.Arrays.copyOf(parts,profile.parts().size());
        updateParts();
    }
    private void updateParts() {
        if(parts==null)return;
        InfectedBossProfile profile=bossProfile();double angle=yBodyRot*Mth.DEG_TO_RAD,cos=Math.cos(angle),sin=Math.sin(angle);
        if(profile==null)return;
        for(int i=0;i<parts.length;i++) {
            InfectedHostPart part=parts[i];if(part==null)continue;Vec3 old=part.position();
            if(profile!=null&&i<profile.parts().size()) {
                var local=profile.parts().get(i);
                // Mesh front is -Z; MC yaw zero faces +Z.
                double x=-local.x()*cos+local.z()*sin,z=-local.x()*sin-local.z()*cos;
                float scale=bodyScale();part.setPos(getX()+x*scale,getY()+local.y()*scale,getZ()+z*scale);
            } else part.setPos(position());
            part.xo=old.x;part.yo=old.y;part.zo=old.z;part.xOld=old.x;part.yOld=old.y;part.zOld=old.z;
        }
    }
    public List<AABB> combatHitboxes() {
        List<AABB> boxes=new ArrayList<>();
        if(parts!=null)for(InfectedHostPart part:parts)if(part!=null&&part.active())boxes.add(part.getBoundingBox());
        if(boxes.isEmpty())boxes.add(getBoundingBox());
        return boxes;
    }
    public AABB combatBounds() { AABB result=getBoundingBox();for(AABB box:combatHitboxes())result=result.minmax(box);return result; }
    @Override public void addAdditionalSaveData(CompoundTag tag) {
        tag.put("BlacklightNativeCombat",nativeCombat.save());
        tag.put("BlacklightEvolvedSpecials",evolvedCombat.saveSpecials());
        var evolution=entityData.get(EVOLVED_STATE).copy();evolution.putInt("Elapsed",evolvedMorphTicks);evolution.remove("SampledAt");tag.put("BlacklightEvolvedState",evolution);
        var frame=tissueFrame();tag.putFloat("BlacklightTissueFrameX",frame.x);tag.putFloat("BlacklightTissueFrameY",frame.y);tag.putFloat("BlacklightTissueFrameZ",frame.z);
        tag.put(TissueRemodeling.MEMORY,remodelHistory.copy());
        if(!nicheMemory.isEmpty())tag.put("BlacklightNiche",nicheMemory.copy());
        tag.put("BlacklightTissueInheritance",TissueInheritanceCodec.write(tissueInheritance()));
        tag.putInt("BlacklightTissueNutrition",tissueNutrition());tag.putInt("BlacklightTissueNutritionDebt",tissueNutritionDebt);tag.putInt("BlacklightTissueRecovery",tissueRecoveryTicks);
        tag.putInt("BlacklightTissueCultivation",tissueCultivationTicks);
        tag.put("BlacklightTissueDigestion",digestion.write());
        tag.put("BlacklightTissueVitals",vitals.write());
        tag.put("BlacklightTissueDefense",defense.write());
        tag.put("BlacklightTissueVascular",vascular.write());
        super.addAdditionalSaveData(tag);
        // Keep the projected natural age for legacy readers and appearance copies.
        // Only the server restores the pre-batch clocks to resume the unfinished work.
        var pending=TissueMetabolism.timeStep(tissueTimeFractions[0],tissueClock,tissueSpeed());
        long projectedAge=TissueGrowth.advance(tissueAge(),pending.ticks());
        if(tissueClock>0){
            var batch=new CompoundTag();
            batch.putInt("Ticks",tissueClock);
            batch.putLong("Age",tissueAge());
            batch.putLong("ProjectedAge",projectedAge);
            batch.putDouble("Natural",tissueTimeFractions[0]);
            tag.put("BlacklightTissuePending",batch);
        }else tag.remove("BlacklightTissuePending");
        var fractions=new CompoundTag();for(int i=0;i<TISSUE_TIME_KEYS.length;i++)fractions.putDouble(TISSUE_TIME_KEYS[i],i==0?pending.remainder():tissueTimeFractions[i]);
        tag.put("BlacklightTissueTimeFractions",fractions);
        tag.putLong("BlacklightTissueAge",projectedAge);tag.putFloat("BlacklightTissueScale",tissueBodyScale());tag.putFloat("BlacklightCoreFracture",tissueCoreFracture());tag.put("BlacklightHost",hostData().copy());tag.putBoolean("BlacklightBossDefeated",bossDefeated);
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        nativeCombat.load(tag.getCompound("BlacklightNativeCombat"));
        evolvedCombat.loadSpecials(tag.getCompound("BlacklightEvolvedSpecials"));
        var evolution=tag.getCompound("BlacklightEvolvedState").copy();evolvedMorphTicks=com.codex.blacklight.forge.WingMath.clamp(evolution.getInt("Elapsed"),0,com.codex.blacklight.infection.EvolvedForm.DURATION);evolution.putInt("Elapsed",evolvedMorphTicks);evolution.putLong("SampledAt",level().getGameTime());
        if(evolution.getInt("Stage")<0||evolution.getInt("Stage")>3)evolution.putInt("Stage",0);
        evolution.putBoolean("Combat",false);evolution.putLong("CombatAt",level().getGameTime()-20);entityData.set(EVOLVED_STATE,evolution);entityData.set(EVOLVED_ACTION,new CompoundTag());
        float frameX=tag.contains("BlacklightTissueFrameX")?tag.getFloat("BlacklightTissueFrameX"):1,frameY=tag.contains("BlacklightTissueFrameY")?tag.getFloat("BlacklightTissueFrameY"):1,frameZ=tag.contains("BlacklightTissueFrameZ")?tag.getFloat("BlacklightTissueFrameZ"):1;
        entityData.set(TISSUE_FRAME,new org.joml.Vector3f(Float.isFinite(frameX)?com.codex.blacklight.forge.WingMath.clamp(frameX,.75F,2):1,Float.isFinite(frameY)?com.codex.blacklight.forge.WingMath.clamp(frameY,.75F,2):1,Float.isFinite(frameZ)?com.codex.blacklight.forge.WingMath.clamp(frameZ,.75F,2):1));
        if(organActionCore()!=null)organAbilities.interrupt();
        if(!level().isClientSide){com.codex.blacklight.infection.TissueGrapples.release(this);clearTissueStrike();}
        if(!level().isClientSide)TissueCompetition.interrupt(this);
        var rawInheritance=tag.getCompound("BlacklightTissueInheritance");
        var loadedInheritance=TissueInheritanceCodec.read(rawInheritance);
        if(level().isClientSide){
            entityData.set(TISSUE_INHERITANCE,rawInheritance.copy());inheritanceCache=loadedInheritance;
        }else{
            serverInheritance=loadedInheritance;inheritanceCache=loadedInheritance;
            var wired=TissueInheritanceCodec.write(wireProjection(loadedInheritance));wired.putLong("SampledAt",level().getGameTime());
            entityData.set(TISSUE_INHERITANCE,wired);
        }
        setCannibalVisual(-1,-1,false);
        remodelHistory=tag.getCompound(TissueRemodeling.MEMORY).copy();
        cachedForm=null;expressed=null;
        nicheMemory=TissueNiche.read(tag.getCompound("BlacklightNiche"));
        nicheDamage=false;entityData.set(TISSUE_NICHE,0);
        entityData.set(TISSUE_NUTRITION,TissueMetabolism.clamp(tag.getInt("BlacklightTissueNutrition")));
        tissueNutritionDebt=com.codex.blacklight.forge.WingMath.clamp(tag.getInt("BlacklightTissueNutritionDebt"),0,TissueMetabolism.WORK_PER_UNIT-1);
        tissueCultivationTicks=com.codex.blacklight.forge.WingMath.clamp(tag.getInt("BlacklightTissueCultivation"),0,TissueMetabolism.CULTIVATION_BATCH-1);
        var fractions=tag.getCompound("BlacklightTissueTimeFractions");for(int i=0;i<TISSUE_TIME_KEYS.length;i++)tissueTimeFractions[i]=TissueMetabolism.timeFraction(fractions.getDouble(TISSUE_TIME_KEYS[i]));
        tissueRecoveryTicks=com.codex.blacklight.forge.WingMath.clamp(tag.getInt("BlacklightTissueRecovery"),0,TissueMetabolism.repairDelay());
        float fracture=tag.getFloat("BlacklightCoreFracture");entityData.set(TISSUE_CORE_FRACTURE,Float.isFinite(fracture)?com.codex.blacklight.forge.WingMath.clamp(fracture,0,1):0);
        super.readAdditionalSaveData(tag);
        long loadedAge=TissueGrowth.clamp(tag.getLong("BlacklightTissueAge"));
        tissueClock=0;
        var batch=tag.getCompound("BlacklightTissuePending");
        int pending=batch.getInt("Ticks");
        // Old saves already credited natural time. Also respect edited ages and
        // presets instead of replaying a pending batch from an unrelated snapshot.
        if(!level().isClientSide&&pending>0&&pending<TISSUE_BATCH&&batch.contains("Age",4)
                &&batch.contains("ProjectedAge",4)&&batch.getLong("ProjectedAge")==loadedAge
                &&batch.getLong("Age")>=0&&batch.getLong("Age")<=loadedAge&&batch.contains("Natural",6)){
            tissueClock=pending;
            loadedAge=batch.getLong("Age");
            tissueTimeFractions[0]=TissueMetabolism.timeFraction(batch.getDouble("Natural"));
        }
        serverTissueAge=loadedAge;entityData.set(TISSUE_AGE,loadedAge);
        bossDefeated=tag.getBoolean("BlacklightBossDefeated");CompoundTag data=tag.getCompound("BlacklightHost").copy();
        // /summon without host NBT historically displayed a pig proxy but passed
        // an empty species ID to the new morphology selector. Persist the same
        // species/anatomy metadata that potion conversion supplies, without
        // replacing command-provided attributes, health or visual variants.
        if(data.getString("Type").isBlank()) {
            CompoundTag defaults=new CompoundTag();
            defaults.putString("Family","ground");defaults.putBoolean("Quadruped",true);
            defaults.putBoolean("InfectionNoSourceStats",true);
            defaults.putBoolean("Humanoid",false);defaults.putBoolean("Colossal",false);
            defaults.putInt("FormVersion",2);
            defaults.putFloat("Width",EntityType.PIG.getWidth()*1.12F);
            defaults.putFloat("Height",EntityType.PIG.getHeight()*1.12F);
            defaults.merge(data);defaults.putString("Type","minecraft:pig");data=defaults;
        }
        // Clamping does not sanitize NaN. Reject non-finite saved geometry
        // before HOST publication can refresh collision boxes or multipart IDs.
        var sourceType=EntityType.byString(data.getString("Type")).orElse(EntityType.PIG);
        for(String key:new String[]{"Width","Height","BodyScale","BaseBodyScale","ModelScale"}){
            if(!data.contains(key)||Float.isFinite(data.getFloat(key)))continue;
            if(key.equals("Width"))data.putFloat(key,sourceType.getWidth()*1.12F);
            else if(key.equals("Height"))data.putFloat(key,sourceType.getHeight()*1.12F);
            else data.remove(key);
        }
        InfectedBossProfile profile=InfectedBossProfile.forSpecies(data.getString("Type"));
        if(profile!=null) {
            boolean wasGiant=data.contains("Colossal") ? data.getBoolean("Colossal") : data.getInt("BossProfileVersion")>=1;
            float nativeScale=Mth.clamp(sourceType.getHeight()*1.12F/profile.visualHeight(),.005F,4);
            float scale=data.contains("BaseBodyScale") ? data.getFloat("BaseBodyScale") :
                    !wasGiant && data.contains("BodyScale") ? data.getFloat("BodyScale") : nativeScale;
            // Older directly spawned giants recorded 1 as both size and baseline.
            if(wasGiant && scale>=1)scale=nativeScale;
            scale=Mth.clamp(scale,.005F,4);
            data.putBoolean("Colossal",false);data.putInt("FormVersion",2);
            data.remove("BossProfileVersion");data.remove("EvolutionRegressing");
            data.putInt("EvolutionTicks",0);data.putFloat("BaseBodyScale",scale);data.putFloat("BodyScale",scale);
            data.putString("Family",profile.family());
            data.putFloat("Width",profile.width()*scale);data.putFloat("Height",profile.height()*scale);
            if(wasGiant)restoreCompactAttributes(data);
            if(profile==InfectedBossProfile.WITHER||profile==InfectedBossProfile.ENDER_DRAGON)applyCompactEncounterAttributes(profile);
            getPersistentData().remove("BlacklightColossusLink");
            getPersistentData().remove("BlacklightDevourAccelerationCore");
        }
        if(!data.contains("NativeCore"))data.putString("NativeCore",TissueCore.forSeed(tissueSeed()).key());
        TissueVitalSystem.migrate(this,data);
        if(!data.getBoolean("Evolved")&&data.getInt("NativeCombatVersion")<1){
            // Old hosts capped every native bite/punch at 18. Restore known native
            // baselines once, without replacing earned attributes or refilling health.
            double nativeAttack=switch(data.getString("Type")){case "minecraft:warden"->30;case "minecraft:iron_golem"->15;case "minecraft:ravager"->12;default->0;};
            var attack=getAttribute(Attributes.ATTACK_DAMAGE);if(attack!=null&&nativeAttack>0)attack.setBaseValue(Math.max(attack.getBaseValue(),nativeAttack*1.3));
            if(profile==InfectedBossProfile.WARDEN||profile==InfectedBossProfile.IRON_GOLEM)getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            data.putInt("NativeCombatVersion",1);
        }
        entityData.set(HOST,data);
        float savedScale=tag.getFloat("BlacklightTissueScale");
        entityData.set(TISSUE_BODY_SCALE,hasMultipartBody()||!Float.isFinite(savedScale)?1F
                :com.codex.blacklight.forge.WingMath.clamp(savedScale,1F,desiredTissueScale()));

        digestion=TissueDigestion.read(tag.getCompound("BlacklightTissueDigestion"));publishDigestion();nextTissueForage=level().getGameTime()+Math.floorMod(getId(),40);
        vitals=TissueVitals.read(tag.getCompound("BlacklightTissueVitals"));vitalsProfile=null;publishVitals();
        defense=TissueDefense.read(tag.getCompound("BlacklightTissueDefense"));publishDefense();
        vascular=com.codex.blacklight.infection.TissueVascular.read(tag.getCompound("BlacklightTissueVascular"));setVascularVisual(new CompoundTag());
        appliedInfectionRules=null;refreshInfectionStats();
        if(!level().isClientSide)updateTissueCombat();
        refreshDimensions();if(encounterBoss()||hasCustomName()||data.getBoolean("Tamed"))setPersistenceRequired();
    }
}
