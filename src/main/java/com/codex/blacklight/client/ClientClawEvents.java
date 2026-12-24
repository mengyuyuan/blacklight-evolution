package com.codex.blacklight.client;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.client.renderer.GroundSpikeRenderer;
import com.codex.blacklight.client.screen.UpgradeScreen;
import com.codex.blacklight.client.model.ClawArmModel;
import com.codex.blacklight.entity.GroundSpikeEntity;
import com.codex.blacklight.animation.PlayerAction;
import com.codex.blacklight.animation.PlayerMotionController;
import com.codex.blacklight.network.ClawActionPayload;
import com.codex.blacklight.network.PrototypeModePayload;
import com.codex.blacklight.mode.PrototypeSurvivalLock;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import com.codex.blacklight.forge.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, value = Dist.CLIENT)
public final class ClientClawEvents {
    public static KeyMapping targetLockKey(){return TARGET_LOCK;}
    public static KeyMapping targetInfoKey(){return TARGET_INFO;}
    public static KeyMapping upgradePanelKey(){return UPGRADE_PANEL;}
    private static final String CATEGORY = "key.categories.blacklight";
    private static final KeyMapping CYCLE_FORM = new KeyMapping("key.blacklight.cycle_form", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, CATEGORY);
    private static final KeyMapping GRAB = new KeyMapping(
            "key.blacklight.grab", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_E, CATEGORY);
    private static final KeyMapping TOGGLE_CLAWS = new KeyMapping(
            "key.blacklight.toggle_claws", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, CATEGORY);
    private static final KeyMapping PROTOTYPE_MODE = new KeyMapping(
            "key.blacklight.prototype_mode", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B, CATEGORY);
    private static final KeyMapping TARGET_LOCK = new KeyMapping(
            "key.blacklight.target_lock", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_TAB, CATEGORY);
    private static final KeyMapping TARGET_INFO = new KeyMapping(
            "key.blacklight.target_info", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_ALT, CATEGORY);
    private static final KeyMapping UPGRADE_PANEL = new KeyMapping(
            "key.blacklight.upgrades", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U, CATEGORY);
    /** Grounded left-clicks held this long become a dashing slice instead of a combo hit. */
    private static final int DASHING_SLICE_HOLD_TICKS = 4;
    private static boolean lastGrabLeft,lastGrabRight;
    private static boolean lastGrabDown;
    private static net.minecraft.client.player.LocalPlayer inputOwner;
    private static boolean leftAttackHeld;
    private static boolean leftAttackConsumed;
    private static boolean leftAttackTapSent;
    private static boolean lastPhysicalLeftDown;
    private static int leftAttackHoldTicks;
    private static boolean groundSpikeHeld;
    private static boolean groundSpikePosePaused;
    private static boolean groundSpikeAutoReleased;
    private static boolean groundSpikeReversing;
    private static int groundSpikeEruptionTicks;
    private static int groundSpikeStartupWaitTicks;
    // The authored insertion reaches contact after 11 ticks. Capture within half
    // a tick so we do not skip the last visible downward motion before holding.
    // The same 0.55 s insertion is reversed to withdraw the claw.
    private static final float GROUND_SPIKE_PLANT_TIME = 0.55F;
    private static final float GROUND_SPIKE_END_CAPTURE_WINDOW = 0.025F;

    private ClientClawEvents() {
    }

    @EventBusSubscriber(modid=BlacklightNeoMod.MOD_ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class Registration {
    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(GRAB);
        event.register(GazeInput.KEY);
        event.register(ContextActionInput.KEY);
        event.register(CYCLE_FORM);
        event.register(TOGGLE_CLAWS);
        event.register(PROTOTYPE_MODE);
        event.register(TARGET_LOCK);
        event.register(TARGET_INFO);
        event.register(UPGRADE_PANEL);
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.BLACKWATCH_HELICOPTER.get(),com.codex.blacklight.client.renderer.HelicopterRenderer::new);
        com.codex.blacklight.registry.EncounterEntities.CREATURES.forEach((kind,type)-> {
            if(kind==com.codex.blacklight.entity.EncounterKind.ELIZABETH_GREENE)
                event.registerEntityRenderer(type.get(),com.codex.blacklight.client.renderer.GreeneEncounterRenderer::new);
            else event.registerEntityRenderer(type.get(),context->new com.codex.blacklight.client.renderer.BlacklightCreatureRenderer<>(context,com.codex.blacklight.entity.EncounterMob::asset));
        });
        event.registerEntityRenderer(com.codex.blacklight.registry.EncounterEntities.UAV.get(),com.codex.blacklight.client.renderer.UavRenderer::new);
        event.registerEntityRenderer(com.codex.blacklight.registry.EncounterEntities.PROJECTILE.get(),context->new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(context));
        event.registerEntityRenderer(com.codex.blacklight.registry.EncounterEntities.GREENE_PROJECTILE.get(),com.codex.blacklight.client.renderer.GreeneProjectileRenderer::new);
        event.registerEntityRenderer(com.codex.blacklight.registry.EncounterEntities.GODDESS_COMMAND_PROJECTILE.get(),com.codex.blacklight.client.renderer.GoddessCommandRenderer::new);
        event.registerEntityRenderer(com.codex.blacklight.registry.EncounterEntities.GREENE_SPIDER.get(), com.codex.blacklight.client.renderer.GreeneSpiderRenderer::new);
        event.registerEntityRenderer(com.codex.blacklight.registry.EncounterEntities.GREENE_GODDESS.get(), com.codex.blacklight.client.renderer.GreeneGoddessRenderer::new);
        event.registerEntityRenderer(com.codex.blacklight.registry.EncounterEntities.GREENE_HOST.get(),com.codex.blacklight.client.renderer.GreeneHostRenderer::new);
        event.registerEntityRenderer(com.codex.blacklight.registry.EncounterEntities.GREENE_SEGMENT_CORPSE.get(),com.codex.blacklight.client.renderer.GreeneSegmentCorpseRenderer::new);
        event.registerEntityRenderer(ModEntities.VEHICLE_ORDNANCE.get(),com.codex.blacklight.client.renderer.OrdnanceRenderer::new);
        event.registerEntityRenderer(com.codex.blacklight.registry.EncounterEntities.PLAYER_GAZE_FIELD.get(),net.minecraft.client.renderer.entity.NoopRenderer::new);
        event.registerEntityRenderer(ModEntities.HELLFIRE_BLAST.get(),net.minecraft.client.renderer.entity.NoopRenderer::new);
        event.registerEntityRenderer(ModEntities.MILITARY_TRUCK.get(),context->new com.codex.blacklight.client.renderer.MilitaryVehicleRenderer(context,"truck"));
        event.registerEntityRenderer(ModEntities.MILITARY_APC.get(),context->new com.codex.blacklight.client.renderer.MilitaryVehicleRenderer(context,"apc"));
        event.registerEntityRenderer(ModEntities.MILITARY_TANK.get(),context->new com.codex.blacklight.client.renderer.MilitaryVehicleRenderer(context,"tank"));
        event.registerEntityRenderer(ModEntities.BLACKWATCH_TRUCK.get(),context->new com.codex.blacklight.client.renderer.MilitaryVehicleRenderer(context,"truck"));
        event.registerEntityRenderer(ModEntities.BLACKWATCH_APC.get(),context->new com.codex.blacklight.client.renderer.MilitaryVehicleRenderer(context,"apc"));
        event.registerEntityRenderer(ModEntities.BLACKWATCH_TANK.get(),context->new com.codex.blacklight.client.renderer.MilitaryVehicleRenderer(context,"tank"));
        event.registerEntityRenderer(ModEntities.BLACKWATCH_SOLDIER.get(),context->new com.codex.blacklight.client.renderer.BlackwatchRenderer(context,false));
        event.registerEntityRenderer(ModEntities.BLACKWATCH_HEAVY.get(),context->new com.codex.blacklight.client.renderer.BlackwatchRenderer(context,true));
        event.registerEntityRenderer(ModEntities.MILITARY_SOLDIER.get(),context->new com.codex.blacklight.client.renderer.BlackwatchRenderer(context,false,true));
        event.registerEntityRenderer(ModEntities.MILITARY_HEAVY.get(),context->new com.codex.blacklight.client.renderer.BlackwatchRenderer(context,true,true));
        event.registerEntityRenderer(ModEntities.MILITARY_TEAM_LEADER.get(),context->new com.codex.blacklight.client.renderer.BlackwatchRenderer(context,false,true));
        event.registerEntityRenderer(ModEntities.MILITARY_OFFICER.get(),context->new com.codex.blacklight.client.renderer.BlackwatchRenderer(context,false,true));
        event.registerEntityRenderer(ModEntities.MILITARY_COMMANDER.get(),context->new com.codex.blacklight.client.renderer.BlackwatchRenderer(context,false,true));
        event.registerEntityRenderer(ModEntities.BLACKWATCH_TEAM_LEADER.get(),context->new com.codex.blacklight.client.renderer.BlackwatchRenderer(context,false));
        event.registerEntityRenderer(ModEntities.BLACKWATCH_OFFICER.get(),context->new com.codex.blacklight.client.renderer.BlackwatchRenderer(context,false));
        event.registerEntityRenderer(ModEntities.BLACKWATCH_COMMANDER.get(),context->new com.codex.blacklight.client.renderer.BlackwatchRenderer(context,false));
        event.registerEntityRenderer(ModEntities.THROWN_BLOCK.get(),com.codex.blacklight.client.renderer.ThrownBlockRenderer::new);
        event.registerEntityRenderer(ModEntities.HYDRA_DEBRIS.get(),com.codex.blacklight.client.renderer.HydraDebrisRenderer::new);
        event.registerEntityRenderer(ModEntities.BIOMASS_HUSK.get(),com.codex.blacklight.client.renderer.BiomassHuskRenderer::new);
        event.registerEntityRenderer(ModEntities.INFECTED_HOST.get(), com.codex.blacklight.client.renderer.InfectedHostRenderer::new);
        event.registerEntityRenderer(ModEntities.COMMON_INFECTED.get(), com.codex.blacklight.client.renderer.CommonInfectedRenderer::new);
        event.registerEntityRenderer(ModEntities.GREENE_TENDRIL_POD.get(),com.codex.blacklight.client.renderer.GreeneTendrilPodRenderer::new);
        event.registerEntityRenderer(ModEntities.GREENE_SPINE_CANNON.get(),com.codex.blacklight.client.renderer.GoddessEmplacementRenderer::new);
        event.registerEntityRenderer(ModEntities.GREENE_GROUND_WRIST.get(),com.codex.blacklight.client.renderer.GoddessEmplacementRenderer::new);
        event.registerEntityRenderer(ModEntities.GROUND_SPIKE.get(), GroundSpikeRenderer::new);
        for(var type:java.util.List.of(ModEntities.BLACKLIGHT_STALKER,ModEntities.BLACKLIGHT_SPITTER,ModEntities.BLACKLIGHT_BRUTE))
            event.registerEntityRenderer(type.get(),context->new com.codex.blacklight.client.renderer.BlacklightCreatureRenderer<com.codex.blacklight.entity.BlacklightMutant>(context,com.codex.blacklight.entity.BlacklightMutant::asset));
        event.registerEntityRenderer(ModEntities.BLACKLIGHT_REAVER.get(),context->new com.codex.blacklight.client.renderer.BioHorrorRenderer<>(context,com.codex.blacklight.entity.BlacklightBioHorror::asset,0.75F));
        event.registerEntityRenderer(ModEntities.BLACKLIGHT_BROODMOTHER.get(),context->new com.codex.blacklight.client.renderer.BioHorrorRenderer<>(context,com.codex.blacklight.entity.BlacklightBioHorror::asset,1.25F));
        event.registerEntityRenderer(ModEntities.BLACKLIGHT_AMALGAM.get(),context->new com.codex.blacklight.client.renderer.BioHorrorRenderer<>(context,com.codex.blacklight.entity.BlacklightBioHorror::asset,1.05F));
        event.registerEntityRenderer(ModEntities.BLACKLIGHT_SWARMER.get(),context->new com.codex.blacklight.client.renderer.BioHorrorRenderer<>(context,com.codex.blacklight.entity.BlacklightBioHorror::asset,0.45F));
        event.registerEntityRenderer(ModEntities.BLACKLIGHT_COCOON.get(),context->new com.codex.blacklight.client.renderer.BioHorrorRenderer<>(context,com.codex.blacklight.entity.BlacklightCocoon::asset,0.65F));
        event.registerEntityRenderer(ModEntities.BLACKLIGHT_SPORE_POD.get(),com.codex.blacklight.client.renderer.SporePodRenderer::new);
        event.registerEntityRenderer(ModEntities.HIVE_TENDRIL.get(),com.codex.blacklight.client.renderer.HiveTendrilRenderer::new);
        event.registerEntityRenderer(ModEntities.TENDRIL_WEB.get(),com.codex.blacklight.client.renderer.TendrilWebRenderer::new);
        event.registerEntityRenderer(ModEntities.BLACKLIGHT_HIVE.get(),context->new com.codex.blacklight.client.renderer.BlacklightCreatureRenderer<com.codex.blacklight.entity.BlacklightHive>(context,e->"blacklight_hive"));
        event.registerEntityRenderer(ModEntities.BACKSPINE_QUILL.get(),com.codex.blacklight.client.renderer.BackspineQuillRenderer::new);
        event.registerEntityRenderer(ModEntities.QUILL_ORGAN.get(),com.codex.blacklight.client.renderer.QuillOrganRenderer::new);
        event.registerEntityRenderer(ModEntities.BLACKLIGHT_SPIT.get(),com.codex.blacklight.client.renderer.BlacklightSpitRenderer::new);
        event.registerEntityRenderer(ModEntities.EVOLVED_QUILL.get(),com.codex.blacklight.client.renderer.EvolvedQuillRenderer::new);
        event.registerEntityRenderer(ModEntities.INFECTED_TUMOR.get(),com.codex.blacklight.client.renderer.InfectedTumorRenderer::new);
        event.registerEntityRenderer(ModEntities.BLACKLIGHT_HUNTER.get(), com.codex.blacklight.client.renderer.BlacklightHunterRenderer::new);
        event.registerEntityRenderer(com.codex.blacklight.registry.EncounterEntities.LEGACY_BRAWLER.get(), com.codex.blacklight.client.renderer.BlacklightHunterRenderer::new);
        event.registerEntityRenderer(ModEntities.SUPREME_HUNTER.get(), com.codex.blacklight.client.renderer.SupremeHunterRenderer::new);
        event.registerEntityRenderer(ModEntities.SUPREME_HUNTER_DEBRIS.get(), context->new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(context,2.6F,false));
        event.registerEntityRenderer(ModEntities.BLACKLIGHT_HYDRA.get(), com.codex.blacklight.client.renderer.BlacklightHydraRenderer::new);
        event.registerEntityRenderer(ModEntities.BLACKLIGHT_VIRUS_VIAL.get(), com.codex.blacklight.client.renderer.VirusVialRenderer::new);
    }

    @SubscribeEvent
    public static void registerLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(ClawArmModel.LAYER, ClawArmModel::createLayer);
    }

    }

    @SubscribeEvent
    public static void lockConsumptionMovement(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        if (!com.codex.blacklight.registry.ModAttachments.getData(event.getEntity(), ModAttachments.CONSUMING)
                || !com.codex.blacklight.combat.ConsumeVisual.blocksInput(com.codex.blacklight.registry.ModAttachments.getData(event.getEntity(), ModAttachments.GRAB_STAGE))) return;
        var input = event.getInput();
        input.forwardImpulse = 0; input.leftImpulse = 0; input.jumping = false;
        input.up = false; input.down = false; input.left = false; input.right = false;
    }

    static boolean aimsAtConsole(Minecraft mc) {
        return mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && PrototypeSurvivalLock.canOperateConsole(mc.player, hit.getBlockPos());
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (VehicleControls.riding() && !TARGET_LOCK.matches(event.getKey(),event.getScanCode())
                || minecraft.options.keyUse.matches(event.getKey(),event.getScanCode()) && (VehicleControls.interacting() || aimsAtConsole(minecraft))) return;
        if(minecraft.screen==null && (minecraft.options.keyAttack.matches(event.getKey(),event.getScanCode()) || minecraft.options.keyUse.matches(event.getKey(),event.getScanCode()))){
            tickGrabButtons();ClientWeaponCombat.poll();
        }
        if (event.getAction() == GLFW.GLFW_RELEASE && GRAB.matches(event.getKey(),event.getScanCode())) lastGrabDown=false;
        if (event.getAction() != GLFW.GLFW_PRESS || minecraft.player == null
                || minecraft.getConnection() == null) return;

        handleKeyPress(minecraft, key->key.matches(event.getKey(),event.getScanCode()) && key.getKeyModifier().isActive(key.getKeyConflictContext()));
    }

    private static void handleKeyPress(Minecraft minecraft,java.util.function.Predicate<KeyMapping> matches){
        if(minecraft.screen==null&&ClientTargetLock.active()&&matches.test(TARGET_LOCK)){toggleTargetLock(minecraft);return;}
        if(VehicleControls.riding())return;
        var state = com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE);
        boolean morphed = com.codex.blacklight.disguise.DisguiseSystem.active(minecraft.player);
        if (minecraft.screen == null && matches.test(PROTOTYPE_MODE)) {
            if (!morphed) {
                PacketDistributor.sendToServer(new PrototypeModePayload(!state.isPrototypeMode()));
            }
            return;
        }
        if (minecraft.screen == null && matches.test(UPGRADE_PANEL) && !MorphKeyRouter.claimsMapping(UPGRADE_PANEL)) {
            minecraft.setScreen(new UpgradeScreen());
            return;
        }
        if (!state.isPrototypeMode()) return;
        ClientTargetLock.sync();
        if (minecraft.screen == null && matches.test(CYCLE_FORM)) {
            if (!morphed && !com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.CONSUMING)) {
                minecraft.setScreen(new com.codex.blacklight.client.screen.PowerWheelScreen(CYCLE_FORM));
            }
            return;
        }
        if (minecraft.screen == null && matches.test(GRAB) && !MorphKeyRouter.claimsMapping(GRAB)) {
            pollGrabPress(true);
            return;
        }

        if (minecraft.screen != null) return;

        if (matches.test(TARGET_LOCK) && !MorphKeyRouter.claimsMapping(TARGET_LOCK)) {
            toggleTargetLock(minecraft);
            return;
        }

        if (matches.test(TOGGLE_CLAWS) && !morphed) {
            PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.TOGGLE_CLAWS));
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent event){if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        com.codex.blacklight.client.audio.GreeneProjectileAudio.tick();
        ContextActionInput.poll();
        GazeInput.poll();
        resetInputOwner();
        suppressPrototypePlayerList();
        if(VehicleControls.riding()){
            clearLeftAttackHold();deferredGrabTick=-1;lastGrabDown=physicalGrabDown();
            ClientWeaponCombat.poll();return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && com.codex.blacklight.disguise.DisguiseSystem.active(mc.player)) {
            clearLeftAttackHold();
            deferredGrabTick = -1;
            lastGrabDown = physicalGrabDown();
            lastPhysicalLeftDown = mc.getWindow() != null && SkillBindings.down(mc.options.keyAttack);
            clearGroundSpikePlaybackState(mc);
            return;
        }
        pollGrabPress(physicalGrabDown());
        ClientTerrainGrab.tick();
        tickGrabButtons();
        ClientWeaponCombat.poll();
        tickDeferredGrab();
        tickPhysicalLeftAttack();
        holdGroundSpikePlantPose();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRawMouseButton(InputEvent.MouseButton.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) return;
        if (MorphKeyRouter.claimsMouse(event.getButton())) return;
        // Keyboard lock works in a vehicle too. Respect a dedicated mouse
        // binding without stealing either fire control if bindings overlap.
        if (VehicleControls.riding() && event.getAction()==GLFW.GLFW_PRESS
                && SkillBindings.mouse(TARGET_LOCK,event.getButton())
                && !SkillBindings.mouse(minecraft.options.keyAttack,event.getButton())
                && !SkillBindings.mouse(minecraft.options.keyUse,event.getButton())
                && ClientTargetLock.active()) {
            toggleTargetLock(minecraft);
            event.setCanceled(true);
            return;
        }
        if (com.codex.blacklight.disguise.DisguiseSystem.active(minecraft.player)) {
            if (event.getAction() == GLFW.GLFW_PRESS
                    && (SkillBindings.mouse(TARGET_LOCK, event.getButton()) || SkillBindings.mouse(UPGRADE_PANEL, event.getButton()))) {
                handleKeyPress(minecraft, key -> SkillBindings.mouse(key, event.getButton()));
                event.setCanceled(true);
            }
            return;
        }
        if (VehicleControls.riding() || SkillBindings.mouse(minecraft.options.keyUse,event.getButton())
                && (VehicleControls.interacting() || aimsAtConsole(minecraft))) return;
        if(event.getAction()==GLFW.GLFW_PRESS){
            boolean mapped=java.util.stream.Stream.of(PROTOTYPE_MODE,UPGRADE_PANEL,CYCLE_FORM,GRAB,TARGET_LOCK,TOGGLE_CLAWS)
                    .anyMatch(key->SkillBindings.mouse(key,event.getButton()));
            if(mapped){handleKeyPress(minecraft,key->SkillBindings.mouse(key,event.getButton()));event.setCanceled(true);return;}
        }
        if(ClientBlockThrowInput.mouseEdge(event.getButton(),event.getAction())){
            event.setCanceled(true);return;
        }
        var state = com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE);
        if (SkillBindings.mouse(minecraft.options.keyUse,event.getButton()) && com.codex.blacklight.item.GreeneTissueItem.held(minecraft.player) && !com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.CONSUMING)) return;
        if (SkillBindings.mouse(minecraft.options.keyUse,event.getButton())
                && bridgeGrabUse(minecraft,SkillBindings.down(minecraft.options.keyAttack),event.getAction()==GLFW.GLFW_PRESS)) {
            event.setCanceled(true);
            return;
        }
        if(ClientWeaponCombat.active()&&(SkillBindings.mouse(minecraft.options.keyAttack,event.getButton())||SkillBindings.mouse(minecraft.options.keyUse,event.getButton()))){
            event.setCanceled(true);ClientWeaponCombat.poll();return;
        }
        if (SkillBindings.mouse(minecraft.options.keyAttack,event.getButton())
                && event.getAction() == GLFW.GLFW_PRESS) {
            BlacklightNeoMod.LOGGER.debug(
                    "Observed physical left press infected={} prototype={} power={} ground={}",
                    state.isInfected(), state.isPrototypeMode(), state.getActivePower().id(),
                    minecraft.player.onGround());
        }
        if(state.isPrototypeMode() && com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.CONSUMING)
                && (SkillBindings.mouse(minecraft.options.keyAttack,event.getButton())||SkillBindings.mouse(minecraft.options.keyUse,event.getButton()))) {
            boolean down = event.getAction() == GLFW.GLFW_PRESS;
            boolean attack = SkillBindings.mouse(minecraft.options.keyAttack,event.getButton());
            boolean use = SkillBindings.mouse(minecraft.options.keyUse,event.getButton());
            event.setCanceled(true);
            tickGrabButtons(attack ? down : SkillBindings.down(minecraft.options.keyAttack),
                    use ? down : SkillBindings.down(minecraft.options.keyUse));
            return;
        }
        if(com.codex.blacklight.mode.PrototypeSurvivalLock.holdingPlacementItem(minecraft.player)||com.codex.blacklight.firearms.FirearmsCombat.holdingFirearm(minecraft.player)||com.codex.blacklight.item.ParasiteSyringeItem.held(minecraft.player))return;
        if (!state.isInfected() || !state.isPrototypeMode()
                || state.getActivePower() != PowerForm.CLAWS) return;

        if (SkillBindings.mouse(minecraft.options.keyAttack,event.getButton())
                && (event.getAction() == GLFW.GLFW_PRESS
                || event.getAction() == GLFW.GLFW_RELEASE)) {
            // Callbacks cover short taps; tick polling covers held inputs.
            // Both paths share the edge latch so one click sends one attack.
            event.setCanceled(true);
            if (event.getAction() == GLFW.GLFW_PRESS) {
                beginLeftAttack(minecraft);
            } else {
                finishLeftAttack(minecraft);
                lastPhysicalLeftDown = false;
            }
            return;
        }

        if (SkillBindings.mouse(minecraft.options.keyUse,event.getButton())
                && (event.getAction() == GLFW.GLFW_PRESS
                || event.getAction() == GLFW.GLFW_RELEASE)) {
            // Groundspike is a one-shot planted action. RMB-down starts the authored
            // insertion and RMB-up is deliberately ignored; the server erupts exactly
            // when the hand reaches the planted marker, then the client holds that pose
            // until the spike visual completes and reverses the hand back to neutral.
            event.setCanceled(true);
            if (event.getAction() == GLFW.GLFW_PRESS) {
                if (groundSpikeHeld || groundSpikeAutoReleased || groundSpikeReversing) return;
                groundSpikeHeld = true;
                groundSpikeStartupWaitTicks = 30;
                PacketDistributor.sendToServer(new ClawActionPayload(
                        ClawActionPayload.Action.GROUND_SPIKE_CHARGE_START));
            }
            return;
        }
    }

    /** Raw callbacks and polling share the same edge latch: one click sends one intent. */
    private static void tickGrabButtons() {
        var mc=Minecraft.getInstance();if(mc.getWindow()==null)return;
        tickGrabButtons(SkillBindings.down(mc.options.keyAttack), SkillBindings.down(mc.options.keyUse));
    }

    private static void tickGrabButtons(boolean left, boolean right) {
        var mc=Minecraft.getInstance();
        if(bridgeGrabUse(mc,left,right))return;
        if(ClientBlockThrowInput.poll(left,right)){lastGrabLeft=left;lastGrabRight=right;return;}
        if (right && !lastGrabRight && mc.player != null && mc.level != null && mc.screen == null && mc.isWindowActive()
                && !mc.level.getEntitiesOfClass(com.codex.blacklight.entity.EncounterMob.class,mc.player.getBoundingBox().inflate(70),
                    mob -> mob.goddess.active() && mob.goddess.action() == com.codex.blacklight.combat.GoddessEncounter.Action.GRIPPED
                    && mob.goddessData().hasUUID("Actor") && mc.player.getUUID().equals(mob.goddessData().getUUID("Actor"))).isEmpty()) {
            PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.CONSUME));
            lastGrabRight=true;
            lastGrabLeft=left;
            return;
        }
        if(mc.player!=null&&mc.screen==null&&mc.isWindowActive()&&com.codex.blacklight.registry.ModAttachments.getData(mc.player, ModAttachments.CONSUMING)) {
            clearLeftAttackHold();
            mc.options.keyAttack.setDown(false);mc.options.keyUse.setDown(false);
            int stage=com.codex.blacklight.registry.ModAttachments.getData(mc.player, ModAttachments.GRAB_STAGE);
            boolean holding=com.codex.blacklight.combat.ConsumeVisual.holding(stage);
            boolean throwable = com.codex.blacklight.combat.ConsumeVisual.carrying(stage)
                    || stage == com.codex.blacklight.combat.ConsumeVisual.CAPTURE;
            boolean finishing=com.codex.blacklight.combat.ConsumeVisual.consumeStage(stage);
            if(right&&!lastGrabRight&&(holding||com.codex.blacklight.combat.ConsumeVisual.acquiring(stage)||finishing)){
                if(grabThrowCharging)PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.GRAB_THROW_CANCEL));
                grabThrowCharging=false;
                PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.GRIP_CONFIRM));
            }
            else if (stage == com.codex.blacklight.combat.ConsumeVisual.MOUNT_HOLD && left && !lastGrabLeft && !right) {
                PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.THROW));
            }
            else if(throwable&&!right){
                // Hold to wind up, release to throw: same lease scheme as block throws.
                if(left&&!lastGrabLeft){ClientMovementEvents.sendAttackDirection(mc);grabThrowAimSentAt=mc.player.tickCount;PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.GRAB_THROW_START));grabThrowCharging=true;grabThrowSentAt=mc.player.tickCount;}
                else if(left&&grabThrowCharging){
                    if(mc.player.tickCount-grabThrowAimSentAt>=2){ClientMovementEvents.sendAttackDirection(mc);grabThrowAimSentAt=mc.player.tickCount;}
                    if(mc.player.tickCount-grabThrowSentAt>=10){PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.GRAB_THROW_START));grabThrowSentAt=mc.player.tickCount;}
                }
                else if(!left&&lastGrabLeft&&grabThrowCharging&&mc.getConnection()!=null){
                    boolean camOwned = com.codex.blacklight.client.camera.PrototypeChaseCamera.ownsView()
                            || com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView();
                    float aimYaw = camOwned ? com.codex.blacklight.client.camera.PrototypeChaseCamera.controlYaw() : mc.player.getYRot();
                    float aimPitch = camOwned ? com.codex.blacklight.client.camera.PrototypeChaseCamera.controlPitch() : mc.player.getXRot();
                    mc.getConnection().send(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.Rot(
                            aimYaw, aimPitch, mc.player.onGround()));
                    ClientMovementEvents.sendAttackDirection(mc);
                    ClientTargetLock.sync();
                    PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.GRAB_THROW_RELEASE));grabThrowCharging=false;
                }
            }
            if(!throwable)grabThrowCharging=false;
        } else if(grabThrowCharging){
            if(mc.getConnection()!=null)PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.GRAB_THROW_CANCEL));
            grabThrowCharging=false;
        }
        lastGrabLeft=left;lastGrabRight=right;
    }

    // Between E and the server's grip acknowledgement a fast use press belongs to the grip.
    // Holding E with a mouse button during the two-tick chord window still selects a weapon combo.
    private static int grabAckUntil=-1;
    private static boolean useClaimed;
    static boolean gripOwnsUse(){return useClaimed;}
    private static boolean bridgeGrabUse(Minecraft mc,boolean left,boolean right) {
        if(mc.player==null||mc.player!=inputOwner||mc.screen!=null||!mc.isWindowActive()||mc.getConnection()==null
                ||!mc.player.isAlive()||mc.player.isPassenger()){
            grabAckUntil=-1;
            useClaimed=false;
            return false;
        }
        if(!right){
            if(useClaimed){useClaimed=false;lastGrabRight=false;}
            return false;
        }
        if(useClaimed){
            mc.options.keyUse.setDown(false);
            return true;
        }
        if(left||lastGrabRight||ModAttachments.getData(mc.player,ModAttachments.CONSUMING)||!com.codex.blacklight.mode.PrototypeModeSystem.isActive(mc.player)
                ||com.codex.blacklight.combat.BlockThrowSystem.held(mc.player)!=null)return false;
        if(deferredGrabTick>=0){
            if(physicalGrabDown())return false;
            deferredGrabTick=-1;
            sendGrab(mc);
        }
        if(mc.player.tickCount>grabAckUntil)return false;
        grabAckUntil=-1;
        lastGrabRight=useClaimed=true;
        mc.options.keyUse.setDown(false);
        PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.GRIP_CONFIRM));
        return true;
    }

    private static int deferredGrabTick=-1,grabThrowSentAt,grabThrowAimSentAt=-10;
    private static boolean grabThrowCharging;
    private static void resetInputOwner(){
        var mc=Minecraft.getInstance();
        if(inputOwner==mc.player)return;
        if(inputOwner!=null){
            PlayerMotionController.pause(inputOwner,false);
        }
        inputOwner=mc.player;
        clearLeftAttackHold();
        groundSpikeHeld=groundSpikePosePaused=groundSpikeAutoReleased=groundSpikeReversing=false;
        groundSpikeEruptionTicks=groundSpikeStartupWaitTicks=0;
        grabAckUntil=-1;useClaimed=false;
        deferredGrabTick=-1;grabThrowCharging=false;lastGrabDown=physicalGrabDown();
        lastPhysicalLeftDown=lastGrabLeft=lastGrabRight=false;
    }
    /** Callback preserves short taps; polling covers keys swallowed by other input handlers. */
    private static void pollGrabPress(boolean down){
        var mc=Minecraft.getInstance();
        resetInputOwner();
        boolean pressed=down&&!lastGrabDown;
        lastGrabDown=down;
        if(!pressed||mc.player==null||mc.getConnection()==null||mc.screen!=null||!mc.isWindowActive()
                ||!mc.player.isAlive()||!com.codex.blacklight.mode.PrototypeModeSystem.isActive(mc.player))return;
        grabAckUntil=-1;
        if (com.codex.blacklight.client.vehicle.BoardingView.grab(mc)) {
            deferredGrabTick = -1;
        } else if(ModAttachments.getData(mc.player,ModAttachments.PLAYER_STATE).getActivePower()==PowerForm.BACKSPINES){
            deferredGrabTick=-1;
            PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.GRAB));
        }else if(ClientWeaponCombat.active())deferredGrabTick=mc.player.tickCount+2;
        else sendGrab(mc);
        mc.options.keyInventory.setDown(false);
        while(mc.options.keyInventory.consumeClick()){}
    }
    private static void sendGrab(Minecraft mc){
        ClientMovementEvents.sendAttackDirection(mc);
        ClientTargetLock.sync();
        int stage=ModAttachments.getData(mc.player,ModAttachments.GRAB_STAGE);
        boolean following=com.codex.blacklight.combat.ConsumeVisual.consumeStage(stage);
        boolean empty=stage==0 && com.codex.blacklight.combat.BlockThrowSystem.held(mc.player)==null;
        if(empty && com.codex.blacklight.combat.BlockThrowSystem.canUse(mc.player))ClientTerrainGrab.arm();
        grabAckUntil=empty||following?mc.player.tickCount+6:-1;
        PacketDistributor.sendToServer(new ClawActionPayload(following
                ?ClawActionPayload.Action.FOLLOWUP_GRAB:ClawActionPayload.Action.GRAB));
        if(empty)ClientTerrainGrab.tick();
    }
    public static KeyMapping grabBinding(){return GRAB;}
    static boolean physicalGrabDown(){return SkillBindings.down(GRAB);}
    private static void tickDeferredGrab(){
        if(deferredGrabTick<0)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null||!mc.player.isAlive()||mc.screen!=null||!mc.isWindowActive()
                ||!com.codex.blacklight.mode.PrototypeModeSystem.isActive(mc.player)){deferredGrabTick=-1;return;}
        long window=mc.getWindow().getWindow();
        if(SkillBindings.down(mc.options.keyAttack)||SkillBindings.down(mc.options.keyUse)){deferredGrabTick=-1;return;}
        if(mc.player.tickCount>=deferredGrabTick){
            deferredGrabTick=-1;
            sendGrab(mc);
        }
    }

    private static void toggleTargetLock(Minecraft minecraft) {
        ClientTargetLock.toggle();
    }

    /** Tab belongs to lock-on while Prototype mode is active, not the player-list overlay. */
    private static void suppressPrototypePlayerList() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) return;
        var state = com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE);
        if (ClientTargetLock.active() && TARGET_LOCK.isDown()) {
            minecraft.options.keyPlayerList.setDown(false);
        }
    }

    /** Used by local sprint prediction so the planted action wins immediately. */
    static boolean isGroundSpikeActionActive() {
        return groundSpikeHeld || groundSpikeAutoReleased || groundSpikeReversing;
    }

    /**
     * Polls GLFW directly so attacks remain reliable while WALK/RUN motion and Epic
     * Fight's own input engine are active. Also classifies air press, ground tap and hold.
     */
    private static void tickPhysicalLeftAttack() {
        Minecraft minecraft = Minecraft.getInstance();
        boolean physicallyDown = minecraft.getWindow() != null
                && SkillBindings.down(minecraft.options.keyAttack);
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null || VehicleControls.ownsInput()) {
            clearLeftAttackHold();
            lastPhysicalLeftDown = physicallyDown;
            return;
        }
        var state = com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE);
        if (com.codex.blacklight.mode.PrototypeSurvivalLock.holdingPlacementItem(minecraft.player)
                || com.codex.blacklight.disguise.DisguiseSystem.active(minecraft.player)
                || ClientWeaponCombat.active() || com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.CONSUMING) || !state.isInfected() || !state.isPrototypeMode()
                || state.getActivePower() != PowerForm.CLAWS) {
            clearLeftAttackHold();
            lastPhysicalLeftDown = physicallyDown;
            return;
        }

        if (physicallyDown && !lastPhysicalLeftDown) {
            beginLeftAttack(minecraft);
        }

        if (physicallyDown && leftAttackHeld && !leftAttackConsumed
                && minecraft.player.onGround()
                && ++leftAttackHoldTicks >= DASHING_SLICE_HOLD_TICKS) {
            leftAttackConsumed = true;
            PacketDistributor.sendToServer(new ClawActionPayload(
                    ClawActionPayload.Action.DASHING_SLICE));
        }

        if (!physicallyDown && lastPhysicalLeftDown) {
            finishLeftAttack(minecraft);
        }
        lastPhysicalLeftDown = physicallyDown;
    }

    private static void beginLeftAttack(Minecraft minecraft) {
        if (leftAttackHeld) return;
        clearLeftAttackHold();
        leftAttackHeld = true;
        lastPhysicalLeftDown = true;
        if (!minecraft.player.onGround()) {
            leftAttackConsumed = true;
            ClientMovementEvents.requestAirDashFromAttack(minecraft);
            return;
        }
        // While sprinting, hold the tap in a short charge window instead of sending
        // it immediately: a long press then goes STRAIGHT into the dashing slice
        // with no normal swing telegraphed first, and a quick release still fires
        // the regular chain attack.
        if (ClientMovementEvents.isRunningForAttack(minecraft)) {
            leftAttackTapSent = false;
            return;
        }
        // Send the visible attack on the press edge. Long-hold recognition remains
        // active and can blend this startup into the upgraded dashing slice later.
        sendTapAttack(minecraft);
        leftAttackTapSent = true;
    }

    private static void finishLeftAttack(Minecraft minecraft) {
        if (leftAttackHeld && !leftAttackConsumed && !leftAttackTapSent) {
            sendTapAttack(minecraft);
        }
        clearLeftAttackHold();
    }

    private static void clearLeftAttackHold() {
        leftAttackHeld = false;
        leftAttackConsumed = false;
        leftAttackTapSent = false;
        leftAttackHoldTicks = 0;
    }

    private static void sendTapAttack(Minecraft minecraft) {
        // Walking and sprinting use the same full-body three-hit chain. The old
        // SPRINT_ATTACK branch selected an empty composite placeholder while running,
        // which made the accepted click look like no attack at all. Long LMB still
        // upgrades this startup into DASHING_SLICE after the hold threshold.
        PacketDistributor.sendToServer(new ClawActionPayload(
                ClawActionPayload.Action.ATTACK));
    }

    /** Hold the own motion clock at the authored right-claw contact marker. */
    private static void holdGroundSpikePlantPose() {
        if(groundSpikeAutoReleased){tickGroundSpikeEruptionHold();return;}
        if(groundSpikeReversing){tickGroundSpikeReverse();return;}
        if(!groundSpikeHeld){releaseGroundSpikePlantPose();return;}
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null){clearGroundSpikePlaybackState(mc);return;}
        var state=com.codex.blacklight.registry.ModAttachments.getData(mc.player, ModAttachments.PLAYER_STATE);
        if(!state.isInfected()||!state.isPrototypeMode()||state.getActivePower()!=PowerForm.CLAWS){
            clearGroundSpikePlaybackState(mc);return;
        }
        var velocity=mc.player.getDeltaMovement();mc.player.setDeltaMovement(0,velocity.y,0);
        if(!groundSpikePlaying(mc)) {
            if(groundSpikeStartupWaitTicks--<=0)clearGroundSpikePlaybackState(mc);
            return;
        }
        groundSpikeStartupWaitTicks=0;
        if(PlayerMotionController.elapsed(mc.player)>=GROUND_SPIKE_PLANT_TIME-GROUND_SPIKE_END_CAPTURE_WINDOW){
            PlayerMotionController.seek(mc.player,GROUND_SPIKE_PLANT_TIME);
            PlayerMotionController.pause(mc.player,true);
            groundSpikePosePaused=groundSpikeAutoReleased=true;
            groundSpikeEruptionTicks=GroundSpikeEntity.ERUPTION_DURATION_TICKS;
        }
    }
    private static void tickGroundSpikeEruptionHold() {
        var mc=Minecraft.getInstance();
        if(!groundSpikePlaying(mc)){clearGroundSpikePlaybackState(mc);return;}
        PlayerMotionController.seek(mc.player,GROUND_SPIKE_PLANT_TIME);
        PlayerMotionController.pause(mc.player,true);
        if(groundSpikeEruptionTicks-->0)return;
        groundSpikeAutoReleased=false;groundSpikeReversing=true;groundSpikePosePaused=false;
        PlayerMotionController.reverse(mc.player,true);
        PlayerMotionController.pause(mc.player,false);
    }
    private static void tickGroundSpikeReverse() {
        var mc=Minecraft.getInstance();
        if(!groundSpikePlaying(mc)){clearGroundSpikePlaybackState(mc);return;}
        if(PlayerMotionController.elapsed(mc.player)>.001F&&!PlayerMotionController.ended(mc.player))return;
        PlayerMotionController.reverse(mc.player,false);
        PlayerMotionController.clear(mc.player);
        groundSpikeReversing=groundSpikeHeld=false;
    }
    private static void releaseGroundSpikePlantPose() {
        if(!groundSpikePosePaused)return;
        var player=Minecraft.getInstance().player;
        if(player!=null)PlayerMotionController.pause(player,false);
        groundSpikePosePaused=false;
    }
    private static void clearGroundSpikePlaybackState(Minecraft mc) {
        if(groundSpikePlaying(mc)){PlayerMotionController.pause(mc.player,false);PlayerMotionController.reverse(mc.player,false);}
        groundSpikeHeld=groundSpikePosePaused=groundSpikeAutoReleased=groundSpikeReversing=false;
        groundSpikeEruptionTicks=groundSpikeStartupWaitTicks=0;
    }
    private static boolean groundSpikePlaying(Minecraft mc) {
        return mc.player!=null&&PlayerMotionController.isPlaying(mc.player,PlayerAction.CLAW_GROUNDSPIKE);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) return;
        if (MorphKeyRouter.claimsInteraction(event.isAttack(), event.isUseItem())) {
            event.setSwingHand(false);
            event.setCanceled(true);
            return;
        }
        if (com.codex.blacklight.disguise.DisguiseSystem.active(minecraft.player)) return;
        if (VehicleControls.riding() || event.isUseItem() && (VehicleControls.interacting() || aimsAtConsole(minecraft))) return;
        var state = com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE);
        if (event.isUseItem() && com.codex.blacklight.item.GreeneTissueItem.held(minecraft.player) && !com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.CONSUMING)) return;
        if(event.isUseItem() && bridgeGrabUse(minecraft,SkillBindings.down(minecraft.options.keyAttack),true)){
            event.setSwingHand(false);event.setCanceled(true);return;
        }
        if(ClientWeaponCombat.active()) {event.setSwingHand(false);event.setCanceled(true);ClientWeaponCombat.poll();return;}
        if(state.isPrototypeMode()&&com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.CONSUMING)) {
            event.setSwingHand(false);event.setCanceled(true);tickGrabButtons();return;
        }
        if(com.codex.blacklight.mode.PrototypeSurvivalLock.holdingPlacementItem(minecraft.player)||com.codex.blacklight.firearms.FirearmsCombat.holdingFirearm(minecraft.player)||com.codex.blacklight.item.ParasiteSyringeItem.held(minecraft.player))return;
        if (!state.isInfected() || !state.isPrototypeMode()
                || state.getActivePower() != PowerForm.CLAWS) return;

        if (event.isUseItem()) {
            event.setSwingHand(false);
            event.setCanceled(true);
            return;
        }
        if (!event.isAttack()) return;

        event.setSwingHand(false);
        event.setCanceled(true);
        // Key mappings provide a remapped-input fallback; physical mouse edges
        // and mapping events share the same attack latch.
        beginLeftAttack(minecraft);
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !PrototypeSurvivalLock.isLocked(minecraft.player)
                || !(event.getNewScreen() instanceof AbstractContainerScreen<?>)
                && !(event.getNewScreen() instanceof InventoryScreen)) return;
        event.setCanceled(true);
        if (!GRAB.isDown()) PrototypeSurvivalLock.notifyClient(minecraft.player);
    }

}
