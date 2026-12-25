package com.codex.blacklight.client.renderer;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.client.model.BlackwatchModel;
import com.codex.blacklight.infection.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/** Resolve the shared battle pipeline while the resource reload is still on screen.
 * Does not construct entities, run AI, touch an animation clock or draw into the level. */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid="blacklight",value=net.minecraftforge.api.distmarker.Dist.CLIENT)
public final class CombatPreparation {
    private static final boolean SKIP=Boolean.getBoolean("blacklight.skipCombatPreparation");
    private static boolean linked,readyForFrame;
    // A cached material or pose may depend on an optional renderer. An unavailable
    // provider must never block a pack reload or suppress normal on-demand loading.
    private CombatPreparation(){}

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onFrame(net.minecraftforge.event.TickEvent.RenderTickEvent event){
        if(!readyForFrame||event.phase!=net.minecraftforge.event.TickEvent.Phase.START)return;
        var mc=Minecraft.getInstance();
        if(!mc.isSameThread()||mc.getOverlay()!=null)return;
        readyForFrame=false;
        UavRenderer.finishReload();
        if(net.minecraftforge.fml.ModList.get().isLoaded("oculus")&&ShaderQuads.prepare()){
            try{AnatomicalGeoRenderer.prepareCommon();}
            catch(RuntimeException|LinkageError failure){
                BlacklightNeoMod.LOGGER.warn("Deferred animated model preparation to first draw",failure);
            }
        }
    }

    public static void prepare(ResourceManager resources){
        readyForFrame=false;
        InfectedSkinBuffers.reload();
        AnatomicalGeoRenderer.clearPrepared();
        com.codex.blacklight.client.model.BlacklightCreatureModel.prepareClips(null);
        if(SKIP)return;
        try{
            prepareNow(resources);
        }catch(RuntimeException|LinkageError unavailable){
            BlacklightNeoMod.LOGGER.warn("Some battle resources will be resolved when first needed",unavailable);
        }finally{readyForFrame=true;}
    }
    private static void prepareNow(ResourceManager resources){
        long start=System.nanoTime();
        if(!linked){
            linked=true;
            bind();
            BlackwatchModel.prepareMotion();
            if(net.minecraftforge.fml.ModList.get().isLoaded("oculus")&&ShaderQuads.prepare())
                ShaderQuads.prepareSorting();
        }
        com.codex.blacklight.client.model.BlacklightCreatureModel.prepareClips(resources);
        var textures=Minecraft.getInstance().getTextureManager();
        for(int i=0;i<4;i++)textures.getTexture(CommonInfectedRenderer.skin(i));
        for(String id:new String[]{"blackwatch_soldier_layered","military_soldier_layered","lineage_tiles",
                "blacklight_stalker_mc","blacklight_spitter_mc","blacklight_brute_mc","blackwatch_helicopter"}){
            var key=new ResourceLocation("blacklight","textures/entity/"+id+".png");
            if(resources.getResource(key).isPresent())textures.getTexture(key);
        }
        BlackwatchModel.checkUniforms(resources);
        UavRenderer.prepare(resources);
        for(String id:new String[]{"cow","pig","sheep","wolf"}){
            var key=new ResourceLocation("minecraft","textures/entity/"+id+"/"+id+".png");
            if(resources.getResource(key).isPresent()){
                InfectedSkinBuffers.prepare(key);
                InfectedWoundTextures.prepare(key,id);
            }
        }
        BlacklightNeoMod.LOGGER.info("Prepared battle materials and poses in {} ms",(System.nanoTime()-start)/1_000_000);
    }

    // Class literals link only this mod's common code. Nested value types have to
    // pass through the same transforming loader, so resolve them here as well.
    private static void bind(){
        Class<?>[] common={
            // The first glowing vehicle links the dual writer and the outline generator.
            // Resolve metadata during reload, without opening buffers, requesting a target or drawing.
            net.minecraft.client.renderer.OutlineBufferSource.class,
            com.mojang.blaze3d.vertex.VertexMultiConsumer.class,
            com.codex.blacklight.client.ClientTargetOutline.class,
            com.codex.blacklight.client.TargetLockHud.class,
            com.codex.blacklight.network.TargetLockPayload.class,
            // Shared first-contact and line-of-fire types in integrated worlds.
            // Resolve class metadata only. Their static initializers still run on demand.
            com.codex.blacklight.client.WorldHudProjection.class,QuillSkinContact.class,
            com.codex.blacklight.power.ConsumeProgression.class,
            com.codex.blacklight.combat.DevastatorDamage.class,
            com.codex.blacklight.combat.BlockThrowBallistics.class,
            com.codex.blacklight.city.CityData.class,ColonySupply.class,
            WorldOutbreakSystem.class,NaturalInfectionPlacement.class,InfectionEcology.class,
            ColossusArchetypeCombat.class,com.codex.blacklight.entity.VehicleHullPart.class,
            com.codex.blacklight.military.aircraft.HelicopterShotPath.class,
            com.codex.blacklight.military.vehicle.VehicleDamageBridge.class,
            com.codex.blacklight.military.vehicle.VehicleKinematics.class,
            com.codex.blacklight.military.vehicle.VehicleFleet.class,
            net.minecraftforge.network.PlayMessages.class,
            net.minecraft.client.renderer.block.ModelBlockRenderer.class,
            NativeRenderScope.class,ChestConsumeReceiver.class,TissueShading.class,
            DevourerFeedingFx.class,TissueCompetitionFx.class,CrowdSkin.class,TissueVascularFx.class,
            BioBombReaction.class,ImpactSprayMaterial.class,NativeVisualAdapter.class,RigidGeoParts.class,
            TissueRigLayout.class,BlackwatchModel.class,com.codex.blacklight.client.model.BlackwatchGait.class,
            com.codex.blacklight.client.animation.NativeReceiverPose.class,com.codex.blacklight.client.animation.ReflectedBoneRoots.class,
            com.codex.blacklight.combat.NativeBossBodyControl.class,com.codex.blacklight.combat.FlyerPhysics.class,
            com.codex.blacklight.combat.GrappleMotion.class,TissueOrgans.class,TissueVitalMotion.class,TissueDigestiveMotion.class,
            CommonInfectedMotion.class,TerrainRipple.class,InfectionCombatVisuals.class,
            ParasiticFrame.class,CitadelNativeGeometry.class,AuthoredInfectionParts.class,InfectedImpactVisuals.class,
            ConsumeFracture.class,SurfaceTissue.class,InfectedSkinBuffers.class,EvolvedDonorCapture.class,LineageRenderer.class,InfectedMorphology.class,AnatomicalTissue.class,
            NativeInfectionVisuals.class,NativeEnvelopeVisuals.class,ImpactSpray.class,GunplayGeometry.class,
            SprayEmitterPath.class,BloodFlight.class,TissueBoxMesh.class,AdaptiveTissueRig.class,
            TissueVascular.class,TissueEvolution.class,CommonInfectedLeap.class,EvolutionLedger.class,
            EvolvedCombat.class,EvolvedSpecials.class,NativeInfectedCombat.class,TissueLineage.class,TissueAdaptation.class,TissueMolt.class,TissueForm.class,TissueOrganLayout.class,
            TissueSkeleton.class,TissueMorphProfile.class,TissueOrganCycle.class,TissueStride.class,
            TissueTopology.class,TissueCranium.class,TissueMotion.class,TissueFootfall.class,
            com.codex.blacklight.combat.HunterContactPose.class,com.codex.blacklight.combat.SpitterMouth.class,
            com.codex.blacklight.combat.CreatureAttack.class,com.codex.blacklight.client.animation.HitBodyPose.class,
            com.codex.blacklight.firearms.GunplayEffects.class,com.codex.blacklight.military.MilitaryTactics.class,
            com.codex.blacklight.military.MilitaryFireControl.class,com.codex.blacklight.military.MilitaryOrder.class,
            com.codex.blacklight.military.MilitaryFormationSystem.class,com.codex.blacklight.military.MilitaryRank.class,
            com.codex.blacklight.military.MilitaryUnitType.class,com.codex.blacklight.military.MilitaryRole.class,
            DevourerHabitat.class,com.codex.blacklight.military.MilitaryOrganization.class,
            TissueEcology.class,com.codex.blacklight.combat.CrossModCombat.class,TissuePursuit.class,
            ContactMix.class,com.codex.blacklight.combat.BruteContact.class,
            com.codex.blacklight.entity.BlackwatchSquad.class,
            com.codex.blacklight.combat.NativeHitObservation.class,
            com.codex.blacklight.combat.PlayerHitEffects.class,
            com.codex.blacklight.combat.ContactEffects.class,
            com.codex.blacklight.client.animation.BruteHitPose.class,
            com.codex.blacklight.military.MilitaryAimControl.class,ContactEffectsPresentation.class,
            TissueRemodeling.class,TissueSecondaryMotion.class,
            com.codex.blacklight.registry.ModInfectedSounds.class,NativeTissue.class,TissueDefense.class,
            GunplayVisuals.class,com.codex.blacklight.combat.FleshStrike.class,TissuePursuitSystem.class,
            com.codex.blacklight.combat.ConsumeContactDamage.class,
            com.codex.blacklight.combat.CombatOwnership.class,
            com.codex.blacklight.combat.ContactEffectsQueue.class,NativeTissueDigestion.class,
            com.codex.blacklight.firearms.FirearmViewState.class,TissueGraftLayout.class,
            AdaptiveRagdoll.class,InfectionConversionWork.class,
            // Link the first wound's nested geometry types behind the reload overlay.
            // No entities, colliders or render buffers are created here.
            SweptBladeSurface.class,FiniteMeshCut.class,CombatSurfaceWounds.class,ImpactChip.class,
            VertexPage.class,BoundSkin.class,RagdollSurface.class,RagdollPoints.class,
            com.codex.blacklight.network.ContactEffectsPayload.class,TissueAttackSource.class,
            HostGripRig.class,WolfStance.class,InfectedLimbTrails.class,
            com.codex.blacklight.client.SceneDetail.class,
            com.codex.blacklight.combat.CrossModDamageRules.class,InfectedAttackStyle.class,
            TissueRebody.class,com.codex.blacklight.combat.BossImpactFeedback.class,
            com.codex.blacklight.military.MilitaryRiflePosture.class,InfectedSoundBudget.class,
            com.codex.blacklight.compat.NativeAttributeBaseline.class,NativeTissueAbilityGoal.class,
            TissueSpecialty.class,TissueVitals.class,TissueCompetition.class,InfectedPursuit.class,
            TissueDigestion.class,TissueAbilities.class,TissueNativePattern.class,TissueInheritanceCodec.class,
            TissueAggregate.class,TissueInheritance.class,TissueFeeding.class,TissueNiche.class,
            com.codex.blacklight.entity.InfectedBossProfile.class,EvolutionView.class,ThreatRating.class,
            com.codex.blacklight.combat.MutantMove.class,
            com.codex.blacklight.city.MilitaryHomeSystem.class,
            net.minecraft.world.level.PathNavigationRegion.class,
            net.minecraft.world.entity.ai.util.LandRandomPos.class,
            net.minecraft.world.entity.ai.util.DefaultRandomPos.class,
            net.minecraft.world.level.pathfinder.Path.class,
            net.minecraft.world.damagesource.CombatEntry.class,
            net.minecraft.world.damagesource.CombatRules.class,
            MorphPosture.class,TissueNicheSystem.class,
            TissueMetabolism.class,TissueBodyPlan.class,TissueAdaptationState.class,TissueVariation.class,TissueDevelopment.class,
            EvolutionStats.class,EvolvedBalance.class,EvolvedPoise.class,FlatGroundPathFinder.class,
            InfectedAirContact.class,InfectedAirTargets.class,InfectedAttackEffects.class,InfectedSoundCue.class,
            InfectionConversionMath.class,InfectionStatScaling.class,NativeInfectedProfile.class,NativeInfectionCombat.class,
            NativeTissueFeeding.class,NativeTissueVascular.class,TissueSubject.class,TissueSensory.class,
            TissueActions.class,TissueDefenseSystem.class,TissueSecretion.class,TissueSpecialized.class,TissueMorphogenesis.class,
            com.codex.blacklight.entity.BlacklightCommonInfected.class,com.codex.blacklight.entity.BlackwatchSquadSystem.class,
            com.codex.blacklight.military.MilitaryCover.class,com.codex.blacklight.military.MilitaryLoadoutInventory.class,
            com.codex.blacklight.military.MilitaryWorkBudget.class,com.codex.blacklight.military.MilitaryOrganizationSystem.class,
            com.codex.blacklight.compat.NativeCombatAccess.class,com.codex.blacklight.compat.DamageMechanismAdapter.class
        };
        for(var type:common)type.getNestMembers();
        TissueMorphogenesis.prepareRenderTypes();
        // Link GeckoLib's shared animation types without advancing an entity or
        // baking a second animation controller. Older supported builds can differ.
        try{
            for(Class<?> api:new Class<?>[]{
                    software.bernie.geckolib.core.object.Color.class,
                    software.bernie.geckolib.core.object.Axis.class,
                    software.bernie.geckolib.core.object.PlayState.class,
                    software.bernie.geckolib.model.data.EntityModelData.class,
                    software.bernie.geckolib.core.keyframe.KeyframeLocation.class,
                    software.bernie.geckolib.util.GeckoLibUtil.class,
                    software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache.class,
                    software.bernie.geckolib.core.animatable.instance.InstancedAnimatableInstanceCache.class,
                    software.bernie.geckolib.core.animation.AnimationController.class,
                    software.bernie.geckolib.core.animation.AnimatableManager.class,
                    software.bernie.geckolib.core.animation.AnimationState.class,
                    software.bernie.geckolib.core.animation.AnimationProcessor.class,
                    software.bernie.geckolib.core.state.BoneSnapshot.class,
                    software.bernie.geckolib.core.keyframe.BoneAnimationQueue.class,
                    software.bernie.geckolib.core.keyframe.AnimationPointQueue.class,
                    software.bernie.geckolib.core.keyframe.AnimationPoint.class,
                    software.bernie.geckolib.constant.DataTickets.class,
                    software.bernie.geckolib.network.SerializableDataTicket.class})api.getNestMembers();
        }catch(LinkageError missing){BlacklightNeoMod.LOGGER.debug("Deferred animation type lookup",missing);}
    }
}
