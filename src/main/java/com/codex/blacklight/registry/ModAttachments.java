package com.codex.blacklight.registry;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.combat.ClawCombatState;
import com.codex.blacklight.movement.MovementState;
import com.codex.blacklight.state.BlacklightState;
import com.codex.blacklight.state.BlacklightStateStreamCodec;
import net.minecraftforge.eventbus.api.IEventBus;
import com.codex.blacklight.forge.AttachmentType;
import com.codex.blacklight.forge.BlacklightAttachments;
import com.codex.blacklight.forge.ForgePayloadRegistrar;
import com.codex.blacklight.forge.PacketDistributor;
import com.codex.blacklight.network.AttachmentSyncPayload;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import java.util.function.Supplier;

public final class ModAttachments {
    private static final AttachmentRegistry ATTACHMENTS = new AttachmentRegistry();
    public static final Supplier<AttachmentType<Integer>> HYDRA_CARRIER=ATTACHMENTS.register("hydra_carrier",()->AttachmentType.builder(()->-1).sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_INT).build());
    public static final Supplier<AttachmentType<Long>> HYDRA_THROWN_AT=ATTACHMENTS.register("hydra_thrown_at",()->AttachmentType.builder(()->-1000L).sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_LONG).build());

    public static final Supplier<AttachmentType<BlacklightState>> PLAYER_STATE = ATTACHMENTS.register(
            "player_state",
            () -> AttachmentType.builder(BlacklightState::new)
                    .serialize(BlacklightState.CODEC)
                    .copyOnDeath()
                    .sync(BlacklightStateStreamCodec.CODEC)
                    .build());

    public static final Supplier<AttachmentType<com.codex.blacklight.power.SkillSettings>> SKILL_SETTINGS=
            ATTACHMENTS.register("skill_settings",()->AttachmentType.builder(
                    ()->com.codex.blacklight.power.SkillSettings.DEFAULT)
                    .serialize(com.codex.blacklight.power.SkillSettings.CODEC).copyOnDeath()
                    .syncOwner(com.codex.blacklight.power.SkillSettings.STREAM_CODEC).build());

    public static final Supplier<AttachmentType<ClawCombatState>> CLAW_COMBAT = ATTACHMENTS.register(
            "claw_combat",
            () -> AttachmentType.builder(ClawCombatState::new).build());

    public static final Supplier<AttachmentType<MovementState>> MOVEMENT_STATE = ATTACHMENTS.register(
            "movement_state",
            () -> AttachmentType.builder(MovementState::new).build());

    public static final Supplier<AttachmentType<com.codex.blacklight.movement.WingFlightState>> WING_FLIGHT=ATTACHMENTS.register("wing_flight",()->AttachmentType.builder(()->com.codex.blacklight.movement.WingFlightState.EMPTY).sync(com.codex.blacklight.movement.WingFlightState.CODEC).build());

    /** Action playback belongs to Blacklight and survives a new observer's tracking handshake. */
    public static final Supplier<AttachmentType<com.codex.blacklight.animation.NativeActionState>> PLAYER_ACTION =
            ATTACHMENTS.register("player_action", () -> AttachmentType.builder(
                    () -> com.codex.blacklight.animation.NativeActionState.EMPTY)
                    .sync(com.codex.blacklight.animation.NativeActionState.CODEC).build());

    /** Confirmed explicit target, used by observers to face the same actor as the server. */
    public static final Supplier<AttachmentType<Integer>> TARGET_LOCK_ID = ATTACHMENTS.register(
            "target_lock_id", () -> AttachmentType.builder(() -> -1)
                    .sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_INT).build());

    /** Logical boss health region; -1 means the whole selectable actor/core. Not saved across lives. */
    public static final Supplier<AttachmentType<Integer>> TARGET_LOCK_REGION = ATTACHMENTS.register(
            "target_lock_region", () -> AttachmentType.builder(() -> -1)
                    .sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_INT).build());

    /** Short-lived glide visual lease; expires on interruption, logout or dimension change. */
    public static final Supplier<AttachmentType<Long>> GLIDE_UNTIL = ATTACHMENTS.register(
            "glide_until", () -> AttachmentType.builder(() -> -1L)
                    .sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_LONG).build());

    /** Start of the actor's mobile absorption tail; the receiver keeps its own existing scene clock. */
    public static final Supplier<AttachmentType<Long>> MOBILE_CONSUME_START = ATTACHMENTS.register(
            "mobile_consume_start", () -> AttachmentType.builder(() -> -1L)
                    .sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_LONG).build());

    /** Server game time of infection onset; -1 denotes a pre-existing infection. */
    public static final Supplier<AttachmentType<Long>> INFECTION_START = ATTACHMENTS.register(
            "infection_start", () -> AttachmentType.builder(() -> -1L)
                    .serialize(com.mojang.serialization.Codec.LONG)
                    .sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_LONG).build());

    public static final Supplier<AttachmentType<Long>> NATIVE_INFECTION_AGE=ATTACHMENTS.register("native_infection_age",()->AttachmentType.builder(()->0L).serialize(com.mojang.serialization.Codec.LONG).sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_LONG).build());
    /** Transient bounded presentation values; canonical native tissue stays in its owned persistent compound. */
    public static final Supplier<AttachmentType<net.minecraft.nbt.CompoundTag>> NATIVE_TISSUE=ATTACHMENTS.register("native_tissue",()->AttachmentType.builder(()->new net.minecraft.nbt.CompoundTag()).sync(com.codex.blacklight.infection.NativeTissueCodec.STREAM_CODEC).build());

    /** Transient action lock; never carried through logout/death or persisted. */
    public static final Supplier<AttachmentType<Boolean>> CONSUMING = ATTACHMENTS.register(
            "consuming", () -> AttachmentType.builder(() -> false)
                    .sync(com.codex.blacklight.forge.codec.ByteBufCodecs.BOOL).build());

    public static final Supplier<AttachmentType<Integer>> GRAB_STAGE = ATTACHMENTS.register(
            "grab_stage", () -> AttachmentType.builder(() -> 0)
                    .sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_INT).build());
    /** Packed Prototype 2 Bio-Bomb host state (0 = not infected). Transient, synced to watchers for chest tendril/spike eruption. */
    public static final Supplier<AttachmentType<Long>> BIO_BOMB_HOST = ATTACHMENTS.register(
            "bio_bomb_host", () -> AttachmentType.builder(() -> 0L)
                    .sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_LONG).build());
    /** Server-set expiry shared with the owner's HUD, including respawns and reconnects. */
    public static final Supplier<AttachmentType<Long>> BIO_BOMB_READY_AT = ATTACHMENTS.register(
            "bio_bomb_ready_at", () -> AttachmentType.builder(() -> 0L)
                    .serialize(com.mojang.serialization.Codec.LONG).copyOnDeath()
                    .syncOwner(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_LONG).build());
    /** Accepted implant on the caster. High word = tick, low word = host entity ID. */
    public static final Supplier<AttachmentType<Long>> BIO_BOMB_CONTACT = ATTACHMENTS.register(
            "bio_bomb_contact", () -> AttachmentType.builder(() -> 0L)
                    .sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_LONG).build());
    public static final Supplier<AttachmentType<Integer>> QUILL_AIM_TARGET = ATTACHMENTS.register(
            "quill_aim_target", () -> AttachmentType.builder(() -> -1)
                    .sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_INT).build());

    public static final Supplier<AttachmentType<com.codex.blacklight.combat.WeaponVisual>> WEAPON_VISUAL=ATTACHMENTS.register(
            "weapon_visual",()->AttachmentType.builder(()->com.codex.blacklight.combat.WeaponVisual.EMPTY).sync(com.codex.blacklight.combat.WeaponVisual.CODEC).build());

    public static final Supplier<AttachmentType<com.codex.blacklight.state.GrowthProgress>> GROWTH=ATTACHMENTS.register(
            "growth",()->AttachmentType.builder(()->com.codex.blacklight.state.GrowthProgress.EMPTY).serialize(com.codex.blacklight.state.GrowthProgress.CODEC).copyOnDeath().sync(com.codex.blacklight.state.GrowthProgress.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.state.InfiniteProgress>> INFINITE_EVOLUTION=ATTACHMENTS.register(
            "infinite_evolution",()->AttachmentType.builder(()->com.codex.blacklight.state.InfiniteProgress.EMPTY).serialize(com.codex.blacklight.state.InfiniteProgress.CODEC).copyOnDeath().syncOwner(com.codex.blacklight.state.InfiniteProgress.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.state.EvolutionMilestones>> EVOLUTION_MILESTONES=ATTACHMENTS.register(
            "evolution_milestones",()->AttachmentType.builder(()->com.codex.blacklight.state.EvolutionMilestones.EMPTY).serialize(com.codex.blacklight.state.EvolutionMilestones.CODEC).copyOnDeath().syncOwner(com.codex.blacklight.state.EvolutionMilestones.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.state.OrganResearch>> ORGAN_RESEARCH=ATTACHMENTS.register(
            "organ_research",()->AttachmentType.builder(()->com.codex.blacklight.state.OrganResearch.EMPTY).serialize(com.codex.blacklight.state.OrganResearch.CODEC).copyOnDeath().syncOwner(com.codex.blacklight.state.OrganResearch.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.UtilityState>> UTILITY_STATE = ATTACHMENTS.register(
            "utility_state", () -> AttachmentType.builder(() -> com.codex.blacklight.power.UtilityState.EMPTY)
                    .serialize(com.codex.blacklight.power.UtilityState.CODEC)
                    .sync(com.codex.blacklight.power.UtilityState.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.BiomassState>> BIOMASS_FORM = ATTACHMENTS.register("biomass_form", () -> AttachmentType.builder(() -> com.codex.blacklight.power.BiomassState.EMPTY).serialize(com.codex.blacklight.power.BiomassState.CODEC).copyOnDeath().sync(com.codex.blacklight.power.BiomassState.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.AdaptivePassiveState>> ADAPTIVE_PASSIVES =
            ATTACHMENTS.register("adaptive_passives", () -> AttachmentType.builder(() -> com.codex.blacklight.power.AdaptivePassiveState.EMPTY)
                    .serialize(com.codex.blacklight.power.AdaptivePassiveState.CODEC).copyOnDeath()
                    .syncOwner(com.codex.blacklight.power.AdaptivePassiveState.STREAM_CODEC).build());

    public static final Supplier<AttachmentType<Long>> RICOCHET_LEVEL=ATTACHMENTS.register("ricochet_level",
            ()->AttachmentType.builder(()->0L).serialize(com.mojang.serialization.Codec.LONG).copyOnDeath().syncOwner(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_LONG).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.DefenseImpact>> DEFENSE_IMPACT=ATTACHMENTS.register("defense_impact",
            ()->AttachmentType.builder(()->com.codex.blacklight.power.DefenseImpact.EMPTY).sync(com.codex.blacklight.power.DefenseImpact.CODEC).build());

    private ModAttachments() {
    }
    public static final Supplier<AttachmentType<Integer>> JUMP_CHARGE=ATTACHMENTS.register("jump_charge",
            ()->AttachmentType.builder(()->0).sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_INT).build());
    /** Visual limb loss on a heavy killing blow (HeavyBlow.DISMEMBER_*). Transient, never saved. */
    /** Mirror of the blacklightPrototypeHunger game rule for the HUD and sprint gate. Not saved. */
    /** Game time the held-body throw wind-up started, -1 when not charging. Transient. */
    public static final Supplier<AttachmentType<Long>> GRAB_THROW_CHARGE=ATTACHMENTS.register("grab_throw_charge",()->AttachmentType.builder(()->-1L).sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_LONG).build());
    public static final Supplier<AttachmentType<Boolean>> PROTOTYPE_HUNGER=ATTACHMENTS.register("prototype_hunger",()->AttachmentType.builder(()->false).syncOwner(com.codex.blacklight.forge.codec.ByteBufCodecs.BOOL).build());
    public static final Supplier<AttachmentType<Integer>> DISMEMBER=ATTACHMENTS.register("dismember",()->AttachmentType.builder(()->0).sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_INT).build());
    /** Temporary combat injuries. Server-side penalties are transient too. */
    public static final Supplier<AttachmentType<Integer>> BATTLE_WOUNDS=ATTACHMENTS.register("battle_wounds",()->AttachmentType.builder(()->0).sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_INT).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.combat.HitReaction>> HIT_REACTION=ATTACHMENTS.register("hit_reaction",
            ()->AttachmentType.builder(()->com.codex.blacklight.combat.HitReaction.EMPTY).sync(com.codex.blacklight.combat.HitReaction.CODEC).build());
    /** ParasiteSystem bits: 1 suppressed, 2 apex. Survives death and is synced. */
    public static final Supplier<AttachmentType<Integer>> PARASITE=ATTACHMENTS.register("parasite",()->AttachmentType.builder(()->0).serialize(com.mojang.serialization.Codec.INT).copyOnDeath().syncOwner(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_INT).build());
    public static final Supplier<AttachmentType<Integer>> UTILITY_POWERS=ATTACHMENTS.register("utility_powers",()->AttachmentType.builder(()->0).sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_INT).build());
    // Ephemeral. The owner reannounces after login and respawn, and tracking supplies the snapshot.
    public static final Supplier<AttachmentType<Integer>> PUBLIC_JACKET=ATTACHMENTS.register("public_jacket",()->AttachmentType.builder(()->0).sync(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_INT).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.PowerMorph>> POWER_MORPH=ATTACHMENTS.register("power_morph",()->AttachmentType.builder(()->com.codex.blacklight.power.PowerMorph.NONE).sync(com.codex.blacklight.power.PowerMorph.CODEC).build());

    /** Successful consume overflow persists through logout, but is lost on death. */
    public static final Supplier<AttachmentType<com.codex.blacklight.power.CriticalMassState>> CRITICAL_MASS =
            ATTACHMENTS.register("critical_mass", () -> AttachmentType.builder(() -> com.codex.blacklight.power.CriticalMassState.EMPTY)
                    .serialize(com.codex.blacklight.power.CriticalMassState.CODEC)
                    .syncOwner(com.codex.blacklight.power.CriticalMassState.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.AdrenalineState>> ADRENALINE =
            ATTACHMENTS.register("adrenaline", () -> AttachmentType.builder(() -> com.codex.blacklight.power.AdrenalineState.EMPTY)
                    .syncOwner(com.codex.blacklight.power.AdrenalineState.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.PlayerAssimilationSurge>> PLAYER_ASSIMILATION_SURGE =
            ATTACHMENTS.register("player_assimilation_surge", () -> AttachmentType.builder(() -> com.codex.blacklight.power.PlayerAssimilationSurge.EMPTY)
                    .serialize(com.codex.blacklight.power.PlayerAssimilationSurge.CODEC)
                    .sync(com.codex.blacklight.power.PlayerAssimilationSurge.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.combat.DevastatorVisual>> DEVASTATOR_VISUAL =
            ATTACHMENTS.register("devastator_visual", () -> AttachmentType.builder(() -> com.codex.blacklight.combat.DevastatorVisual.EMPTY)
                    .sync(com.codex.blacklight.combat.DevastatorVisual.CODEC).build());

    public static final Supplier<AttachmentType<com.codex.blacklight.combat.ConsumeVisual>> CONSUME_RECOVERY = ATTACHMENTS.register(
            "consume_recovery", () -> AttachmentType.builder(() -> com.codex.blacklight.combat.ConsumeVisual.EMPTY)
                    .sync(com.codex.blacklight.combat.ConsumeVisual.CODEC).build());

    /** Independent shader clock on the giver, including the mobile and post-settlement tail. */
    public static final Supplier<AttachmentType<com.codex.blacklight.combat.ConsumeVisual>> CONSUME_BODY_VISUAL = ATTACHMENTS.register(
            "consume_body_visual", () -> AttachmentType.builder(() -> com.codex.blacklight.combat.ConsumeVisual.EMPTY)
                    .sync(com.codex.blacklight.combat.ConsumeVisual.CODEC).build());

    /** Last settled small receiver. A new grab can overlap its shoulder residue. */
    public static final Supplier<AttachmentType<com.codex.blacklight.combat.ConsumeVisual>> CONSUME_RESIDUE_VISUAL = ATTACHMENTS.register(
            "consume_residue_visual", () -> AttachmentType.builder(() -> com.codex.blacklight.combat.ConsumeVisual.EMPTY)
                    .sync(com.codex.blacklight.combat.ConsumeVisual.CODEC).build());

    public static final Supplier<AttachmentType<com.codex.blacklight.combat.MobileConsumeCarry>> MOBILE_CONSUME_CARRY = ATTACHMENTS.register(
            "mobile_consume_carry", () -> AttachmentType.builder(() -> com.codex.blacklight.combat.MobileConsumeCarry.EMPTY)
                    .sync(com.codex.blacklight.combat.MobileConsumeCarry.CODEC).build());

    public static final Supplier<AttachmentType<com.codex.blacklight.combat.ConsumeVisual>> CONSUME_VISUAL = ATTACHMENTS.register(
            "consume_visual", () -> AttachmentType.builder(() -> com.codex.blacklight.combat.ConsumeVisual.EMPTY)
                    .sync(com.codex.blacklight.combat.ConsumeVisual.CODEC).build());

    public static final Supplier<AttachmentType<com.codex.blacklight.disguise.DisguiseIdentity>> DISGUISE_IDENTITY=ATTACHMENTS.register(
            "disguise_identity",()->AttachmentType.builder(()->com.codex.blacklight.disguise.DisguiseIdentity.EMPTY)
                    .serialize(com.codex.blacklight.disguise.DisguiseIdentity.CODEC).copyOnDeath()
                    .sync(com.codex.blacklight.disguise.DisguiseIdentity.STREAM_CODEC).build());
    /** setData is synchronous. Suppress only this owner's automatic full library publication
     * while the confirmed edit is installed. Tracking, initial sync and all other fields stay unchanged. */
    private static final ThreadLocal<net.minecraft.server.level.ServerPlayer> EDIT_OWNER = new ThreadLocal<>();
    public static void commitLibraryEdit(net.minecraft.server.level.ServerPlayer player,
            com.codex.blacklight.disguise.DisguiseLibrary next,
            com.codex.blacklight.network.MorphPayloads.LibraryEdit edit) {
        var previous=EDIT_OWNER.get();
        EDIT_OWNER.set(player);
        try {
            setData(player, DISGUISE_LIBRARY, next);
        } finally {
            if(previous==null)EDIT_OWNER.remove();else EDIT_OWNER.set(previous);
        }
        com.codex.blacklight.forge.PacketDistributor.sendToPlayer(player,edit);
    }

    public static final Supplier<AttachmentType<com.codex.blacklight.disguise.DisguiseLibrary>> DISGUISE_LIBRARY=ATTACHMENTS.register(
            "disguise_library",()->AttachmentType.builder(()->com.codex.blacklight.disguise.DisguiseLibrary.EMPTY)
                    .serialize(com.codex.blacklight.disguise.DisguiseLibrary.CODEC).copyOnDeath()
                    .syncOwner(com.codex.blacklight.disguise.DisguiseLibrary.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<Long>> SPECIES_READY_AT=ATTACHMENTS.register(
            "species_ready_at",()->AttachmentType.builder(()->0L).serialize(com.mojang.serialization.Codec.LONG)
                    .copyOnDeath().syncOwner(com.codex.blacklight.forge.codec.ByteBufCodecs.VAR_LONG).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.disguise.DisguiseMorph>> DISGUISE_MORPH=ATTACHMENTS.register(
            "disguise_morph",()->AttachmentType.builder(()->com.codex.blacklight.disguise.DisguiseMorph.EMPTY)
                    .sync(com.codex.blacklight.disguise.DisguiseMorph.CODEC).build());

    public static final Supplier<AttachmentType<com.codex.blacklight.apex.ApexEvolutionState>> APEX_EVOLUTION = ATTACHMENTS.register(
            "apex_evolution", () -> AttachmentType.builder(com.codex.blacklight.apex.ApexEvolutionState::new)
                    .serialize(com.codex.blacklight.apex.ApexEvolutionState.CODEC)
                    .copyOnDeath()
                    .syncOwner(com.codex.blacklight.apex.ApexEvolutionState.STREAM_CODEC)
                    .build());

    public static void register(IEventBus bus) {
        bus.addListener((RegisterCapabilitiesEvent event) -> event.register(BlacklightAttachments.class));
        MinecraftForge.EVENT_BUS.register(ModAttachments.class);
    }

    public static Map<String, AttachmentType<?>> types() {
        return Collections.unmodifiableMap(ATTACHMENTS.types);
    }

    private static final ResourceLocation ENTITY_STATE_ID = new ResourceLocation(BlacklightNeoMod.MOD_ID, "entity_state");

    public static BlacklightAttachments storage(Entity entity) {
        BlacklightAttachments direct = fastStorage(entity);
        if (direct != null) return direct;
        throw new IllegalStateException("Missing Blacklight entity capability");
    }

    private static BlacklightAttachments fastStorage(Entity entity) {
        if (entity == null || entity.isRemoved()) return null;
        if (entity instanceof com.codex.blacklight.forge.BlacklightAttachmentHolder holder) {
            BlacklightAttachments direct = holder.blacklight$attachments();
            if (direct != null && direct.isValid()) return direct;
        }
        return entity.getCapability(BlacklightAttachments.CAPABILITY).resolve().orElse(null);
    }

    private static java.util.Optional<BlacklightAttachments> resolveStorage(Entity entity) {
        return java.util.Optional.ofNullable(fastStorage(entity));
    }

    public static void clearTransient(Entity entity) {
        BlacklightAttachments storage = fastStorage(entity);
        if (storage != null) storage.clearTransient();
    }

    /** Passive hooks must not create/sync state or revive missing/invalid capabilities. */
    public static <T> T peekData(Entity entity, Supplier<AttachmentType<T>> key) {
        AttachmentType<T> type = key.get();
        BlacklightAttachments storage = fastStorage(entity);
        T value = storage == null ? null : storage.peek(type, null);
        return value != null ? value : type.createDefault();
    }

    public static <T> T peekData(Entity entity,Supplier<AttachmentType<T>> key,T fallback){
        BlacklightAttachments storage = fastStorage(entity);
        return storage == null ? fallback : storage.peek(key.get(), fallback);
    }

    public static boolean available(Entity entity) {
        return fastStorage(entity) != null;
    }

    public static <T> T getData(Entity entity, Supplier<AttachmentType<T>> key) {
        AttachmentType<T> type = key.get();
        // Forge invalidates capabilities immediately on Entity#remove, and third-party entities
        // may omit or override getCapability without exposing Blacklight's capability.
        // Return a transient default instead of crashing the server tick thread.
        BlacklightAttachments storage = fastStorage(entity);
        if (storage == null) return type.createDefault();
        return storage.get(type);
    }

    public static <T> T setData(Entity entity, Supplier<AttachmentType<T>> key, T value) {
        AttachmentType<T> type = key.get();
        BlacklightAttachments storage = fastStorage(entity);
        if (storage == null) return type.createDefault();
        T previous = storage.set(type, value);
        boolean immutableUnchanged = (value instanceof Boolean || value instanceof Number || value instanceof String
                || value instanceof Enum<?> || (value != null && value.getClass().isRecord()))
                && java.util.Objects.equals(previous, value);
        // Preserve AttachmentHolder#setData: callers replacing a value need no explicit syncData call.
        if (!immutableUnchanged && !entity.level().isClientSide && !entity.isRemoved()
                && (type != BIOMASS_FORM.get() || com.codex.blacklight.power.BiomassSync.shouldSync(entity))) publish(entity, type);
        return previous;
    }

    public static boolean hasData(Entity entity, Supplier<? extends AttachmentType<?>> key) {
        BlacklightAttachments storage = fastStorage(entity);
        return storage != null && storage.has(key.get());
    }

    public static void removeData(Entity entity, Supplier<? extends AttachmentType<?>> key) {
        AttachmentType<?> type = key.get();
        var resolved = resolveStorage(entity);
        if (resolved.isEmpty()) return;
        resolved.get().remove(type);
        // Observers must clear an old replicated value even though no default is stored on the server.
        if (!entity.level().isClientSide && type.syncCodec() != null && !entity.isRemoved())
            publish(entity, type);
    }

    public static void syncData(Entity entity, Supplier<? extends AttachmentType<?>> key) {
        if (available(entity) && !entity.level().isClientSide) publish(entity, key.get());
    }

    private static void publish(Entity entity, AttachmentType<?> type) {
        if (type.syncCodec() == null || !available(entity)) return;
        if(type==DISGUISE_LIBRARY.get() && entity==EDIT_OWNER.get())return;
        if (type == BIOMASS_FORM.get() && !com.codex.blacklight.power.BiomassSync.shouldSync(entity)) return;
        String name = ATTACHMENTS.names.get(type);
        if (name == null) throw new IllegalStateException("Unregistered Blacklight attachment");
        var update=packet(entity,Map.of(name,encodeField(entity,type)));
        if(type.ownerOnly()) {
            if(entity instanceof ServerPlayer owner && !(owner instanceof net.minecraftforge.common.util.FakePlayer) && owner.connection != null) {
                PacketDistributor.sendToPlayer(owner,update);
            }
        }
        else PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity,update);
    }

    private static AttachmentSyncPayload packet(Entity entity, Map<String, byte[]> fields) {
        return new AttachmentSyncPayload(entity.getId(), entity.getUUID(), entity.level().dimension().location(), fields);
    }

    static java.util.List<Map<String, byte[]>> chunkFields(Map<String, byte[]> fields, int maxBytes) {
        java.util.List<Map<String, byte[]>> batches = new java.util.ArrayList<>();
        Map<String, byte[]> current = new LinkedHashMap<>();
        int currentBytes = 0;
        for (var entry : fields.entrySet()) {
            int entryBytes = 8 + entry.getKey().length() * 3 + entry.getValue().length;
            if (!current.isEmpty() && currentBytes + entryBytes > maxBytes) {
                batches.add(Map.copyOf(current));
                current.clear();
                currentBytes = 0;
            }
            current.put(entry.getKey(), entry.getValue());
            currentBytes += entryBytes;
        }
        if (!current.isEmpty()) batches.add(Map.copyOf(current));
        return batches;
    }

    public static void syncAll(Entity entity, ServerPlayer observer) {
        BlacklightAttachments storage = fastStorage(entity);
        if (storage == null) return;
        boolean isPlayer = entity instanceof Player;
        if (!isPlayer && storage.isEmpty()) return;
        Map<String, byte[]> fields = new LinkedHashMap<>();
        for (var entry : ATTACHMENTS.types.entrySet()) {
            AttachmentType<?> type = entry.getValue();
            if (type.syncCodec() != null && (!type.ownerOnly() || entity == observer) && (isPlayer || storage.has(type))
                    && (type != BIOMASS_FORM.get() || com.codex.blacklight.power.BiomassSync.shouldSync(entity))) {
                fields.put(entry.getKey(), encodeField(storage, type));
            }
        }
        if (fields.isEmpty()) return;
        for (var batch : chunkFields(fields, 32_768)) PacketDistributor.sendToPlayer(observer, packet(entity, batch));
    }

    private static <T> byte[] encodeField(Entity entity, AttachmentType<T> type) {
        return encodeField(storage(entity), type);
    }

    private static <T> byte[] encodeField(BlacklightAttachments storage, AttachmentType<T> type) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer(128, ForgePayloadRegistrar.MAX_S2C_PACKET_BYTES));
        try {
            type.syncCodec().encode(buffer, storage.has(type) ? storage.get(type) : type.createDefault());
            byte[] encoded = new byte[buffer.readableBytes()];
            buffer.readBytes(encoded);
            return encoded;
        } finally {
            buffer.release();
        }
    }

    /** Invoked solely by the registered PLAY_TO_CLIENT message consumer. */
    public static void applyClientUpdate(Entity entity, Map<String, byte[]> fields) {
        if (!entity.level().isClientSide) throw new IllegalStateException("Client attachment update on server");
        BlacklightAttachments storage = fastStorage(entity);
        if (storage == null) return; // A late packet cannot repopulate a removed player's state.
        fields.forEach((name, bytes) -> {
            AttachmentType<?> type = ATTACHMENTS.types.get(name);
            if (type == null || type.syncCodec() == null) throw new DecoderException("Unknown Blacklight attachment");
            decodeField(storage, type, bytes);
        });
    }

    private static <T> void decodeField(BlacklightAttachments storage, AttachmentType<T> type, byte[] bytes) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        try {
            T value = type.syncCodec().decode(buffer);
            if (buffer.isReadable()) throw new DecoderException("Trailing bytes in Blacklight attachment");
            storage.set(type, value);
        } finally {
            buffer.release();
        }
    }

    @SubscribeEvent
    public static void attach(AttachCapabilitiesEvent<Entity> event) {
        BlacklightAttachments storage = new BlacklightAttachments();
        if (event.getObject() instanceof com.codex.blacklight.forge.BlacklightAttachmentHolder holder) {
            holder.blacklight$setAttachments(storage);
        }
        event.addCapability(ENTITY_STATE_ID, storage);
        event.addListener(storage::invalidate);
    }

    @SubscribeEvent
    public static void clone(PlayerEvent.Clone event) {
        event.getOriginal().reviveCaps();
        try {
            var source = event.getOriginal().getCapability(BlacklightAttachments.CAPABILITY).resolve();
            var target = event.getEntity().getCapability(BlacklightAttachments.CAPABILITY).resolve();
            if (source.isPresent() && target.isPresent())
                target.get().copyPersistentFrom(source.get(), event.isWasDeath());
        } finally {
            event.getOriginal().invalidateCaps();
        }
    }

    @SubscribeEvent
    public static void startTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer observer) syncAll(event.getTarget(), observer);
    }

    private static final class AttachmentRegistry {
        private final Map<String, AttachmentType<?>> types = new LinkedHashMap<>();
        private final Map<AttachmentType<?>, String> names = new java.util.IdentityHashMap<>();

        private <T> Supplier<AttachmentType<T>> register(String name, Supplier<AttachmentType<T>> factory) {
            AttachmentType<T> type = factory.get();
            if (types.putIfAbsent(name, type) != null) throw new IllegalStateException("Duplicate Blacklight attachment " + name);
            names.put(type, name);
            return () -> type;
        }
    }
}
