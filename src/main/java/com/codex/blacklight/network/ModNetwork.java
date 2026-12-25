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
        event.registrar("standalone-105-library")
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
                    if(context.player() instanceof ServerPlayer p&&canAct(p)&&allowRate(DISGUISE_RATE,p,10L,6L))com.codex.blacklight.disguise.DisguiseSystem.select(p,payload.revision(),payload.index());
                }))
                .playToServer(SpeciesAbilityPayload.TYPE,SpeciesAbilityPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{
                    if(context.player() instanceof ServerPlayer p&&canAct(p)&&allowRate(SPECIES_RATE,p,4L,1L))com.codex.blacklight.disguise.SpeciesAbilities.activate(p);
                }))
                .playToClient(TerrainGrabPreviewPayload.TYPE,TerrainGrabPreviewPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->com.codex.blacklight.client.ClientTerrainGrab.accept(payload)))
                .playToServer(BlockThrowAimPayload.TYPE,BlockThrowAimPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{
                    if(context.player() instanceof ServerPlayer p){var held=com.codex.blacklight.combat.BlockThrowSystem.held(p);if(held!=null)held.acceptAim(p,new net.minecraft.world.phys.Vec3(payload.x(),payload.y(),payload.z()),payload.assist());}
                }))
                .playToServer(JacketPayload.TYPE,JacketPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{
                    if(!(context.player() instanceof ServerPlayer player) || !JacketPayload.valid(payload.choice()))return;
                    var key=com.codex.blacklight.registry.ModAttachments.PUBLIC_JACKET;
                    if(com.codex.blacklight.registry.ModAttachments.peekData(player,key,0)==payload.choice())return;
                    // Withdrawing a public choice must work even after a burst of settings changes.
                    if(payload.choice()==0 || allowSettingsPacket(player))
                        player.setData(key,payload.choice());
                }))
                .playToServer(WingSpeedPayload.TYPE,WingSpeedPayload.STREAM_CODEC,(payload,context)->context.enqueueWork(()->{
                    if(context.player() instanceof ServerPlayer player&&WingSpeedPayload.valid(payload.percent())&&allowSettingsPacket(player)){
                        var old=player.getData(com.codex.blacklight.registry.ModAttachments.SKILL_SETTINGS);
                        var next=old.withWingSpeed(payload.percent());
                        if(!next.equals(old))player.setData(com.codex.blacklight.registry.ModAttachments.SKILL_SETTINGS,next);
                    }
                }))
                .playToClient(OutbreakTuningPayloads.SyncOutbreakTuningPayload.TYPE,OutbreakTuningPayloads.SyncOutbreakTuningPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->com.codex.blacklight.client.ClientOutbreakTuning.accept(
                            payload.spawnRatePercent(),payload.infectionChancePercent(),payload.infectionSpeedPercent())))
                .playToServer(OutbreakTuningPayloads.SetOutbreakTuningPayload.TYPE,OutbreakTuningPayloads.SetOutbreakTuningPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer player&&OutbreakTuningPayloads.valid(
                                payload.spawnRatePercent(),payload.infectionChancePercent(),payload.infectionSpeedPercent())&&allowSettingsPacket(player)){
                            var data=com.codex.blacklight.infection.OutbreakData.get(player.server);
                            if(player.server.isSingleplayerOwner(player.getGameProfile())||player.hasPermissions(2)){
                                data.setTuning(payload.spawnRatePercent(),payload.infectionChancePercent(),payload.infectionSpeedPercent());
                                var sync=new OutbreakTuningPayloads.SyncOutbreakTuningPayload(
                                        data.spawnRatePercent(),data.infectionChancePercent(),data.infectionSpeedPercent());
                                for(ServerPlayer sp:player.server.getPlayerList().getPlayers()){
                                    if(!(sp instanceof net.neoforged.neoforge.common.util.FakePlayer)&&sp.connection!=null){
                                        PacketDistributor.sendToPlayer(sp,sync);
                                    }
                                }
                            }else{
                                player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.blacklight.apex.op_required"),true);
                                PacketDistributor.sendToPlayer(player,new OutbreakTuningPayloads.SyncOutbreakTuningPayload(
                                        data.spawnRatePercent(),data.infectionChancePercent(),data.infectionSpeedPercent()));
                            }
                        }
                    }))
                .playToServer(SkillSettingsPayload.TYPE,SkillSettingsPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer player&&allowSettingsPacket(player)){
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
                            else if(canAct(player)&&allowRate(DISGUISE_RATE,player,10L,6L))com.codex.blacklight.disguise.DisguiseSystem.request(player);
                        }
                    }))
                .playToServer(TargetLockPayload.TYPE,TargetLockPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer player){
                            com.codex.blacklight.combat.CombatTargeting.requestClientLock(player, payload);
                        }
                    }))
                .playToClient(TargetLockAckPayload.TYPE,TargetLockAckPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->com.codex.blacklight.client.ClientTargetLock.acceptAck(payload)))
                .playToServer(WeaponInputPayload.TYPE,WeaponInputPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer player){
                            if(payload.cancelled() || !player.isAlive() || player.isSpectator() || player.isDeadOrDying()
                                    || com.codex.blacklight.combat.GoddessStruggle.controlling(player)
                                    || com.codex.blacklight.combat.ConsumeSystem.isHeldVictim(player))
                                com.codex.blacklight.combat.WeaponCombatSystem.cancelHeldInput(player);
                            else com.codex.blacklight.combat.WeaponCombatSystem.acceptInput(player,payload.attack(),payload.special(),payload.action(),payload.jump());
                        }
                    }))
                .playToServer(PowerSelectPayload.TYPE,PowerSelectPayload.STREAM_CODEC,(payload,context)->{
                    context.enqueueWork(()->{
                        if(context.player() instanceof ServerPlayer player && canAct(player)) {
                            var forms=com.codex.blacklight.power.PowerForm.values();
                            if(payload.formId()==PowerSelectPayload.SWAP_SHIELD) {
                                com.codex.blacklight.power.PowerFormSystem.swapShield(player);
                            } else if(payload.formId()>=0 && payload.formId()<forms.length) {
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
                        if (context.player() instanceof ServerPlayer player && canAct(player) && allowRate(UPGRADE_RATE, player, 10L, 6L)) {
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
                .playToClient(ApexPayloads.ApexWorldSyncPayload.TYPE, ApexPayloads.ApexWorldSyncPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> com.codex.blacklight.client.ApexClientState.acceptWorldSync(payload)))
                .playToClient(ApexPayloads.ApexIntroTriggerPayload.TYPE, ApexPayloads.ApexIntroTriggerPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> com.codex.blacklight.client.camera.OpeningAwakeningCamera.begin(payload)))
                .playToClient(ApexPayloads.ApexStageBurstPayload.TYPE, ApexPayloads.ApexStageBurstPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> com.codex.blacklight.client.ApexClientState.acceptStageBurst(payload)))
                .playToServer(ApexPayloads.ApexChoicePayload.TYPE, ApexPayloads.ApexChoicePayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> {
                        if (context.player() instanceof ServerPlayer player
                                && player.isAlive() && !player.isDeadOrDying()
                                && allowRate(APEX_CHOICE_RATE, player, 20L, 10L)) {
                            com.codex.blacklight.apex.ApexService.handleChoice(player, payload.activate(), payload.awakenPrototype());
                        }
                    }))
                .playToServer(ApexPayloads.ApexDomainPayload.TYPE, ApexPayloads.ApexDomainPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> {
                        if (context.player() instanceof ServerPlayer player && canAct(player)
                                && allowRate(APEX_CHOICE_RATE, player, 10L, 5L)) {
                            com.codex.blacklight.apex.ApexDomainPulse.trigger(player, false);
                        }
                    }))
                .playToServer(MorphPayloads.MorphSkillTriggerPayload.TYPE, MorphPayloads.MorphSkillTriggerPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> {
                        if (context.player() instanceof ServerPlayer player && canAct(player)
                                && allowRate(MORPH_SKILL_RATE, player, 2L, 8L)) {
                            com.codex.blacklight.disguise.MorphSkillExecutor.triggerSlot(player, payload.slotIndex(), payload.chargeRatio());
                        }
                    }))
                .playToServer(MorphPayloads.MorphRebindPayload.TYPE, MorphPayloads.MorphRebindPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> {
                        if (context.player() instanceof ServerPlayer player && canAct(player)
                                && allowRate(DISGUISE_RATE, player, 10L, 8L)) {
                            if(!currentLibrary(player,payload.revision()))return;
                            com.codex.blacklight.disguise.DisguiseSystem.rebindSkill(
                                    player, payload.revision(), payload.identityIndex(), payload.skillIndex(), payload.newKeyCode());
                        }
                    }))
                .playToServer(MorphPayloads.MorphLibraryActionPayload.TYPE, MorphPayloads.MorphLibraryActionPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> {
                        if (context.player() instanceof ServerPlayer player && canAct(player)
                                && allowRate(DISGUISE_RATE, player, 10L, 6L)) {
                            if(!currentLibrary(player,payload.revision()))return;
                            com.codex.blacklight.disguise.DisguiseSystem.libraryAction(
                                    player, payload.revision(), payload.identityIndex(), payload.action());
                        }
                    }))
                .playToClient(MorphPayloads.LibraryEdit.TYPE, MorphPayloads.LibraryEdit.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> com.codex.blacklight.client.ClientMorphState.acceptLibraryEdit(payload)))
                .playToServer(MorphPayloads.LibraryRefresh.TYPE, MorphPayloads.LibraryRefresh.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> {
                        if(context.player() instanceof ServerPlayer p)refreshLibrary(p);
                    }))
                .playToClient(MorphPayloads.MorphBodySyncPayload.TYPE, MorphPayloads.MorphBodySyncPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> com.codex.blacklight.client.ClientMorphState.acceptBodySync(payload)))
                .playToClient(MorphPayloads.MorphCooldownSyncPayload.TYPE, MorphPayloads.MorphCooldownSyncPayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> com.codex.blacklight.client.ClientMorphState.acceptCooldownSync(payload)))
                .playToServer(PvpStrugglePayload.TYPE, PvpStrugglePayload.STREAM_CODEC, (payload, context) ->
                    context.enqueueWork(() -> {
                        if (context.player() instanceof ServerPlayer player
                                && player.isAlive() && !player.isDeadOrDying()
                                && allowRate(STRUGGLE_RATE, player, 4L, 4L)) {
                            com.codex.blacklight.combat.ConsumeSystem.struggle(player);
                        }
                    }))
                .playToServer(VehicleBoardingPayload.TYPE,VehicleBoardingPayload.STREAM_CODEC,(payload,context)->
                    context.enqueueWork(()->{if(context.player() instanceof ServerPlayer p)payload.handle(p);}));
    }

    private static boolean canAct(ServerPlayer player) {
        return player != null && !com.codex.blacklight.combat.GoddessStruggle.controlling(player) && !com.codex.blacklight.combat.ConsumeSystem.isHeldVictim(player) && !com.codex.blacklight.city.HydraTransport.active(player) && !com.codex.blacklight.power.BiomassSystem.active(player) && player.isAlive() && !player.isSpectator() && !player.isDeadOrDying();
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        var id = event.getEntity().getUUID();
        SETTINGS_RATE.remove(id);
        DISGUISE_RATE.remove(id);
        LIBRARY_REFRESH_RATE.remove(id);
        SPECIES_RATE.remove(id);
        MORPH_SKILL_RATE.remove(id);
        UPGRADE_RATE.remove(id);
        APEX_CHOICE_RATE.remove(id);
        STRUGGLE_RATE.remove(id);
        if(event.getEntity() instanceof ServerPlayer player)
            com.codex.blacklight.combat.CombatTargeting.requestLock(player,-1);
    }

    private static final java.util.Map<java.util.UUID, long[]> SETTINGS_RATE = new java.util.concurrent.ConcurrentHashMap<>();

    private static boolean allowSettingsPacket(ServerPlayer player) {
        return allowRate(SETTINGS_RATE, player, 10L, 8L);
    }

    private static final java.util.Map<java.util.UUID, long[]> LIBRARY_REFRESH_RATE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, long[]> DISGUISE_RATE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, long[]> SPECIES_RATE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, long[]> MORPH_SKILL_RATE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, long[]> UPGRADE_RATE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, long[]> APEX_CHOICE_RATE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, long[]> STRUGGLE_RATE = new java.util.concurrent.ConcurrentHashMap<>();

    // A client that missed the last edit may send its next request before seeing any new delta.
    // Reject stale indices and share the rate limit with explicit repair requests.
    private static boolean currentLibrary(ServerPlayer p,int revision) {
        var current=p.getData(com.codex.blacklight.registry.ModAttachments.DISGUISE_LIBRARY);
        if(current.revision()==revision)return true;
        refreshLibrary(p);
        return false;
    }

    private static void refreshLibrary(ServerPlayer p){
        if(p.connection!=null && allowRate(LIBRARY_REFRESH_RATE,p,20L,1L))
            p.syncData(com.codex.blacklight.registry.ModAttachments.DISGUISE_LIBRARY);
    }

    private static boolean allowRate(java.util.Map<java.util.UUID, long[]> bucket, ServerPlayer player, long windowTicks, long maxCount) {
        long now = player.level().getGameTime();
        long[] state = bucket.computeIfAbsent(player.getUUID(), ignored -> new long[]{now, 0L});
        if (now < state[0] || now - state[0] >= windowTicks) {
            state[0] = now;
            state[1] = 1L;
            return true;
        }
        return ++state[1] <= maxCount;
    }

    @SubscribeEvent
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        SETTINGS_RATE.clear();
        DISGUISE_RATE.clear();
        LIBRARY_REFRESH_RATE.clear();
        SPECIES_RATE.clear();
        MORPH_SKILL_RATE.clear();
        UPGRADE_RATE.clear();
        APEX_CHOICE_RATE.clear();
        STRUGGLE_RATE.clear();
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && !(player instanceof net.neoforged.neoforge.common.util.FakePlayer)
                && player.connection != null) {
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
            if (!(player instanceof net.neoforged.neoforge.common.util.FakePlayer) && player.connection != null) {
                player.setData(com.codex.blacklight.registry.ModAttachments.DISGUISE_MORPH,
                        com.codex.blacklight.disguise.DisguiseMorph.EMPTY);
            }
            com.codex.blacklight.disguise.MorphSkillExecutor.clearCooldowns(player);
            synchronizePersistentState(player);
        }
    }

    private static void synchronizePersistentState(ServerPlayer player) {
        if (player == null || player instanceof net.neoforged.neoforge.common.util.FakePlayer || player.connection == null) return;
        com.codex.blacklight.city.CityEcology.synchronize(player);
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
        player.syncData(com.codex.blacklight.registry.ModAttachments.APEX_EVOLUTION);
        com.codex.blacklight.apex.ApexService.syncPlayer(player);
        var tuning=com.codex.blacklight.infection.OutbreakData.get(player.server);
        PacketDistributor.sendToPlayer(player,new OutbreakTuningPayloads.SyncOutbreakTuningPayload(
                tuning.spawnRatePercent(),tuning.infectionChancePercent(),tuning.infectionSpeedPercent()));
    }
}

