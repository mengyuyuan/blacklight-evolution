package com.codex.blacklight.network;

import com.codex.blacklight.client.ClientPhysicalFeedback;
import com.codex.blacklight.client.ClientClawAnimation;
import com.codex.blacklight.client.ClientLandingVisuals;
import com.codex.blacklight.combat.ClawCombatSystem;
import com.codex.blacklight.movement.PrototypeMovementSystem;
import com.codex.blacklight.movement.MovementTuningSettings;
import com.codex.blacklight.mode.PrototypeModeSystem;
import com.codex.blacklight.power.UpgradeSystem;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class ModNetwork {
    private ModNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        // Configurable ecology, consume variants and military payloads share one negotiated layout.
        event.registrar("standalone-120-sandbox-goddess")
                .playToClient(SandboxBoard.TYPE,SandboxBoard.CODEC,(p,c)->c.enqueueWork(()->com.codex.blacklight.client.ClientSwarmCommands.sandbox(p)))
                .playToServer(MindWeb.Query.TYPE,MindWeb.Query.CODEC,(payload,ctx)->ctx.enqueueWork(()->{
                    if(ctx.player() instanceof ServerPlayer p)PacketDistributor.sendToPlayer(p,com.codex.blacklight.city.InfectedIntelligence.listen(p));}))
                .playToClient(MindWeb.TYPE,MindWeb.CODEC,(payload,ctx)->ctx.enqueueWork(()->com.codex.blacklight.client.ClientSwarmCommands.acceptMind(payload)))
                .playToServer(FormationBook.Query.TYPE,FormationBook.Query.CODEC,(payload,ctx)->ctx.enqueueWork(()->{
                    if(ctx.player() instanceof ServerPlayer p)com.codex.blacklight.city.FormationDesk.handle(p,payload);}))
                .playToClient(FormationBook.TYPE,FormationBook.CODEC,(payload,ctx)->ctx.enqueueWork(()->com.codex.blacklight.client.ClientSwarmCommands.acceptBook(payload)))
                .playToClient(SoldierFilePayload.TYPE,SoldierFilePayload.CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.SoldierFileScreen.open(payload)))
                .playToClient(HordeVistaPayload.TYPE,HordeVistaPayload.CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.HordeVista.accept(payload)))
                .playToClient(TheaterSkylinePayload.TYPE,TheaterSkylinePayload.CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.CityMassingData.acceptSkyline(payload)))
                .playToServer(BattlefieldVisualSubPayload.TYPE,BattlefieldVisualSubPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{if(context.player() instanceof ServerPlayer player)payload.handle(player);}))
                .playToServer(SwarmFormationPayload.TYPE,SwarmFormationPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{if(context.player() instanceof ServerPlayer player)payload.handle(player);}))
                .playToServer(SwarmCampaignRequestPayload.TYPE, SwarmCampaignRequestPayload.STREAM_CODEC, (payload, context) ->
                        context.enqueueWork(() -> {
                            if (context.player() instanceof ServerPlayer player) payload.handle(player);
                        }))
                .playToClient(SwarmCampaignStatePayload.TYPE, SwarmCampaignStatePayload.STREAM_CODEC, (payload, context) ->
                        context.enqueueWork(() -> com.codex.blacklight.client.ClientSwarmCommands.acceptReserve(payload)))
                .playToServer(SwarmCommandPayload.TYPE, SwarmCommandPayload.STREAM_CODEC, (payload, context) ->
                        context.enqueueWork(() -> {
                            if (context.player() instanceof ServerPlayer player) payload.handle(player);
                        }))
                .playToClient(SwarmStatePayload.TYPE, SwarmStatePayload.STREAM_CODEC, (payload, context) ->
                        context.enqueueWork(() -> com.codex.blacklight.client.ClientSwarmCommands.accept(payload)))
                .playToClient(ContactEffectsPayload.TYPE,ContactEffectsPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.renderer.ContactEffectsPresentation.accept(payload)))
                .playToServer(ContextActionPayload.TYPE,ContextActionPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{if(context.player() instanceof ServerPlayer player&&canAct(player))com.codex.blacklight.combat.ContextActionSystem.request(player);}))
                .playToClient(RagdollImpactPayload.TYPE,RagdollImpactPayload.CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.animation.ImpactRagdoll.accept(payload)))
                .playToServer(FirearmReloadPayload.TYPE,FirearmReloadPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{if(context.player() instanceof ServerPlayer player&&canAct(player))payload.handle(player);}))
                .playToClient(GunplayFeedbackPayload.TYPE,GunplayFeedbackPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.renderer.GunplayVisuals.accept(payload)))
                .playToClient(VehicleDestructionPayload.TYPE,VehicleDestructionPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.renderer.VehicleDestructionVisuals.accept(payload)))
                .playToClient(InfectedImpactPayload.TYPE,InfectedImpactPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.renderer.InfectedImpactVisuals.accept(payload)))
                .playToClient(ManualPagesPayload.TYPE,ManualPagesPayload.STREAM_CODEC,(msg,ctx)->ctx.enqueueWork(()->com.codex.blacklight.client.ManualReader.open(msg)))
                .playToClient(GreeneSignalPayload.TYPE,GreeneSignalPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.TargetLockHud.greeneSignal(payload.site())))
                .playToClient(DistrictZonePayload.TYPE,DistrictZonePayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.DistrictZoneHud.accept(payload)))
                .playToServer(HelicopterControlPayload.TYPE,HelicopterControlPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{if(context.player() instanceof ServerPlayer p)payload.handle(p);}))
                .playToServer(VehicleControlPayload.TYPE,VehicleControlPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{if(context.player() instanceof ServerPlayer p)payload.handle(p);}))
                .playToServer(VehicleSeatPayload.TYPE,VehicleSeatPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{if(context.player() instanceof ServerPlayer p)payload.handle(p);}))
                .playToServer(DisguiseSelectPayload.TYPE,DisguiseSelectPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{
                    if(context.player() instanceof ServerPlayer p&&canAct(p))com.codex.blacklight.disguise.DisguiseSystem.select(p,payload.revision(),payload.index());
                }))
                .playToServer(SpeciesAbilityPayload.TYPE,SpeciesAbilityPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{
                    if(context.player() instanceof ServerPlayer p&&canAct(p))com.codex.blacklight.disguise.SpeciesAbilities.activate(p);
                }))
                .playToClient(TerrainGrabPreviewPayload.TYPE,TerrainGrabPreviewPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.ClientTerrainGrab.accept(payload)))
                .playToServer(BlockThrowAimPayload.TYPE,BlockThrowAimPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{
                    if(context.player() instanceof ServerPlayer p){var held=com.codex.blacklight.combat.BlockThrowSystem.held(p);if(held!=null)held.acceptAim(p,new net.minecraft.world.phys.Vec3(payload.x(),payload.y(),payload.z()),payload.assist());}
                }))
                .playToServer(WingSpeedPayload.TYPE,WingSpeedPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{
                    if(context.player() instanceof ServerPlayer player&&WingSpeedPayload.valid(payload.percent())){
                        var old=player.getData(com.codex.blacklight.registry.ModAttachments.SKILL_SETTINGS);
                        var next=old.withWingSpeed(payload.percent());
                        if(!next.equals(old))player.setData(com.codex.blacklight.registry.ModAttachments.SKILL_SETTINGS,next);
                    }
                }))
                .playToServer(SkillSettingsPayload.TYPE,SkillSettingsPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer player){
                            var old=player.getData(com.codex.blacklight.registry.ModAttachments.SKILL_SETTINGS);
                            var next=payload.apply(old);
                            if(!next.equals(old)){
                                player.setData(com.codex.blacklight.registry.ModAttachments.SKILL_SETTINGS,next);
                                if(payload.setting()==SkillSettingsPayload.Setting.BULLETDIVE_BLOCKS)
                                    com.codex.blacklight.combat.BulletdiveTerrain.settingsChanged(player);
                            }
                        }
                    }))
                .playToClient(NativeRootMotionPayload.TYPE, NativeRootMotionPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> com.codex.blacklight.animation.PlayerMotionController.acceptRootMotion(payload)))
                .playToServer(DisguiseTogglePayload.TYPE,DisguiseTogglePayload.CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer player){
                            if(com.codex.blacklight.power.BiomassSystem.active(player))com.codex.blacklight.power.BiomassSystem.cancel(player);
                            else if(canAct(player))com.codex.blacklight.disguise.DisguiseSystem.request(player);
                        }
                    }))
                .playToServer(TargetLockPayload.TYPE,TargetLockPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer player){
                            com.codex.blacklight.combat.CombatTargeting.requestLock(player,payload.entityId(),payload.region());
                            PacketDistributor.sendToPlayer(player,new TargetLockAckPayload(payload.requestId(),
                                    player.getData(com.codex.blacklight.registry.ModAttachments.TARGET_LOCK_ID),player.getData(com.codex.blacklight.registry.ModAttachments.TARGET_LOCK_REGION)));
                        }
                    }))
                .playToClient(TargetLockAckPayload.TYPE,TargetLockAckPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->com.codex.blacklight.client.ClientTargetLock.acceptAck(payload)))
                .playToServer(WeaponInputPayload.TYPE,WeaponInputPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer player){
                            if(payload.cancelled() || !player.isAlive() || player.isSpectator() || player.isDeadOrDying()
                                    || com.codex.blacklight.combat.GoddessStruggle.controlling(player))
                                com.codex.blacklight.combat.WeaponCombatSystem.cancelHeldInput(player);
                            else com.codex.blacklight.combat.WeaponCombatSystem.acceptInput(player,payload.attack(),payload.special(),payload.action(),payload.jump());
                        }
                    }))
                .playToServer(PowerSelectPayload.TYPE,PowerSelectPayload.STREAM_CODEC,(payload,context)->{
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer player && canAct(player)) {
                            var forms=com.codex.blacklight.power.PowerForm.values();
                            if(payload.formId()>=0 && payload.formId()<forms.length) {
                                var form=forms[payload.formId()];
                                var before=player.getData(com.codex.blacklight.registry.ModAttachments.PLAYER_STATE).getActivePower();
                                if(com.codex.blacklight.power.PowerFormSystem.select(player,form,false)&&before!=form&&form!=com.codex.blacklight.power.PowerForm.BIOMASS&&payload.longTransform())
                                    com.codex.blacklight.power.PowerMorph.begin(player,form);
                            }
                        }
                    });
                })
                .playToClient(WeaponAnimationPayload.TYPE,WeaponAnimationPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->com.codex.blacklight.client.ClientWeaponCombat.animate(payload)))
                .playToClient(CombatImpactPayload.TYPE,CombatImpactPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->com.codex.blacklight.client.renderer.CombatImpactRenderer.accept(payload)))
                .playToServer(ClawActionPayload.TYPE, ClawActionPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> {
                        if (context.player() instanceof ServerPlayer player && canAct(player)) {
                            ClawCombatSystem.handle(player, payload.action());
                        }
                    }))
                .playToServer(MovementInputPayload.TYPE, MovementInputPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> {
                        if (context.player() instanceof ServerPlayer player && canAct(player)) {
                            if (!PrototypeModeSystem.isActive(player)) return;
                            player.getData(com.codex.blacklight.registry.ModAttachments.MOVEMENT_STATE).setCameraYaw(payload.cameraYaw());
                            PrototypeMovementSystem.acceptInput(player, payload.jumpHeld(),
                                    payload.dashPressed(), payload.forward(), payload.sideways(), payload.sprinting(), payload.detach(),payload.airEvade());
                        }
                    }))
                .playToServer(PrototypeModePayload.TYPE, PrototypeModePayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> {
                        if (context.player() instanceof ServerPlayer player && canAct(player)) {
                            PrototypeModeSystem.handle(player, payload.enabled());
                        }
                    }))
                .playToServer(UpgradePurchasePayload.TYPE, UpgradePurchasePayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> {
                        if (context.player() instanceof ServerPlayer player && canAct(player)) {
                            UpgradeSystem.purchase(player, payload.upgradeId());
                        }
                    }))
                .playToClient(MovementTuningPayload.TYPE, MovementTuningPayload.STREAM_CODEC, (payload, context) -> {
                    context.enqueueWork(() -> com.codex.blacklight.client.ClientMovementTuning.receive(payload.snapshot()));
                })
                .playToClient(ConsumeContactSoundPayload.TYPE, ConsumeContactSoundPayload.STREAM_CODEC, (payload, context) -> {
                    context.enqueueWork(() -> com.codex.blacklight.client.renderer.ConsumeContactAudio.receive(payload));
                })
                .playToClient(PhysicalFeedbackPayload.TYPE, PhysicalFeedbackPayload.STREAM_CODEC, (payload, context) -> {
                    context.enqueueWork(() -> ClientPhysicalFeedback.accept(payload));
                })
                .playToClient(ClawAnimationPayload.TYPE, ClawAnimationPayload.STREAM_CODEC, (payload, context) -> {
                    context.enqueueWork(() -> ClientClawAnimation.accept(payload));
                })
                .playToClient(WallMotionPayload.TYPE, WallMotionPayload.STREAM_CODEC, (payload, context) -> {
                    context.enqueueWork(() -> com.codex.blacklight.client.ClientWallMotion.accept(payload));
                })
                .playToClient(LandingVisualPayload.TYPE, LandingVisualPayload.STREAM_CODEC, (payload, context) -> {
                    context.enqueueWork(() -> ClientLandingVisuals.accept(payload));
                })
                .playToServer(GoddessStrugglePayload.TYPE,GoddessStrugglePayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer p)
                            com.codex.blacklight.combat.GoddessStruggle.input(p,payload.entityId(),payload.sequence(),payload.controls());
                    }))
                .playToServer(MilitaryRtsOrderPayload.TYPE,MilitaryRtsOrderPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer p)payload.handle(p);
                    }))
                .playToServer(FlyerProjectionPayload.TYPE,FlyerProjectionPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer p)payload.handle(p);
                    }))
                .playToClient(FlyerProjectionStatePayload.TYPE,FlyerProjectionStatePayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->com.codex.blacklight.client.TacticalCameraController.acceptFlyerState(payload)))
                .playToServer(DroneReconPayload.TYPE,DroneReconPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer p)payload.handle(p);
                    }))
                .playToClient(DroneStatePayload.TYPE,DroneStatePayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->com.codex.blacklight.client.TacticalCameraController.acceptDroneState(payload)))
                .playToClient(TacticalModeOpenPayload.TYPE,TacticalModeOpenPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->com.codex.blacklight.client.TacticalCameraController.acceptOpenMode(payload)))
                .playToClient(BestiarySyncPayload.TYPE,BestiarySyncPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->com.codex.blacklight.client.FieldBestiaryScreen.acceptSync(payload)))
                .playToClient(C130FlyoverPayload.TYPE,C130FlyoverPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->com.codex.blacklight.client.BattlefieldSkylineRenderer.acceptC130Flyover(payload)))
                .playToClient(LogisticsMapOverlayPayload.TYPE,LogisticsMapOverlayPayload.CODEC,(payload,context)->
                    context.enqueueWork(()->com.codex.blacklight.client.ClientLogisticsOverlay.accept(payload)))
                .playToServer(CivilianDrivePayload.TYPE,CivilianDrivePayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer p)payload.handle(p);
                    }));
    }

    private static boolean canAct(ServerPlayer player) {
        return player != null && !com.codex.blacklight.combat.GoddessStruggle.controlling(player) && !com.codex.blacklight.city.HydraTransport.active(player) && !com.codex.blacklight.power.BiomassSystem.active(player) && player.isAlive() && !player.isSpectator() && !player.isDeadOrDying();
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.getEntity() instanceof ServerPlayer player)
            com.codex.blacklight.combat.CombatTargeting.requestLock(player,-1);
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            synchronizePersistentState(player);
            PacketDistributor.sendToPlayer(player,
                    new MovementTuningPayload(MovementTuningSettings.snapshot()));
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) synchronizePersistentState(player);
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            player.getPersistentData().remove("GreeneGrasp");
            synchronizePersistentState(player);
        }
    }

    private static void synchronizePersistentState(ServerPlayer player) {
        com.codex.blacklight.city.CityEcology.synchronize(player);
        com.codex.blacklight.military.logistics.TheaterLogisticsSync.syncPlayerNow(player);
        com.codex.blacklight.animation.NativePlayerActionBackend.clear(player);
        com.codex.blacklight.power.GrowthSystem.updateHealth(player);
        // Copy-on-death restores server data; explicitly publish it for the new client
        // entity as well. Client mode reconciliation tolerates either packet order.
        player.syncData(com.codex.blacklight.registry.ModAttachments.PLAYER_STATE);
        player.syncData(com.codex.blacklight.registry.ModAttachments.SKILL_SETTINGS);
        player.syncData(com.codex.blacklight.registry.ModAttachments.GROWTH);
        player.syncData(com.codex.blacklight.registry.ModAttachments.ORGAN_RESEARCH);
        player.syncData(com.codex.blacklight.registry.ModAttachments.UTILITY_STATE);
        player.syncData(com.codex.blacklight.registry.ModAttachments.DISGUISE_IDENTITY);
        player.syncData(com.codex.blacklight.registry.ModAttachments.DISGUISE_MORPH);
        player.syncData(com.codex.blacklight.registry.ModAttachments.CRITICAL_MASS);
        player.syncData(com.codex.blacklight.registry.ModAttachments.ADRENALINE);
        player.syncData(com.codex.blacklight.registry.ModAttachments.DEVASTATOR_VISUAL);
    }
}
