package com.codex.blacklight.registry;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.combat.ClawCombatState;
import com.codex.blacklight.movement.MovementState;
import com.codex.blacklight.state.BlacklightState;
import com.codex.blacklight.state.BlacklightStateStreamCodec;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

public final class ModAttachments {
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, BlacklightNeoMod.MOD_ID);
    public static final Supplier<AttachmentType<Integer>> HYDRA_CARRIER=ATTACHMENTS.register("hydra_carrier",()->AttachmentType.builder(()->-1).sync(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    public static final Supplier<AttachmentType<Long>> HYDRA_THROWN_AT=ATTACHMENTS.register("hydra_thrown_at",()->AttachmentType.builder(()->-1000L).sync(net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());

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
                    .sync((holder,to)->holder==to,com.codex.blacklight.power.SkillSettings.STREAM_CODEC).build());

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
                    .sync(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());

    /** Logical boss health region; -1 means the whole selectable actor/core. Not saved across lives. */
    public static final Supplier<AttachmentType<Integer>> TARGET_LOCK_REGION = ATTACHMENTS.register(
            "target_lock_region", () -> AttachmentType.builder(() -> -1)
                    .sync(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());

    /** Short-lived glide visual lease; expires on interruption, logout or dimension change. */
    public static final Supplier<AttachmentType<Long>> GLIDE_UNTIL = ATTACHMENTS.register(
            "glide_until", () -> AttachmentType.builder(() -> -1L)
                    .sync(net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());

    /** Start of the actor's mobile absorption tail; the receiver keeps its own existing scene clock. */
    public static final Supplier<AttachmentType<Long>> MOBILE_CONSUME_START = ATTACHMENTS.register(
            "mobile_consume_start", () -> AttachmentType.builder(() -> -1L)
                    .sync(net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());

    /** Server game time of infection onset; -1 denotes a pre-existing infection. */
    public static final Supplier<AttachmentType<Long>> INFECTION_START = ATTACHMENTS.register(
            "infection_start", () -> AttachmentType.builder(() -> -1L)
                    .serialize(com.mojang.serialization.Codec.LONG)
                    .sync(net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());

    /** Chunk: already rolled for a post-outbreak Lair. */
    public static final Supplier<AttachmentType<Boolean>> LAIR_ROLLED=ATTACHMENTS.register("lair_rolled",()->AttachmentType.builder(()->false).serialize(com.mojang.serialization.Codec.BOOL).build());
    public static final Supplier<AttachmentType<Long>> NATIVE_INFECTION_AGE=ATTACHMENTS.register("native_infection_age",()->AttachmentType.builder(()->0L).serialize(com.mojang.serialization.Codec.LONG).sync(net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());
    /** Transient bounded presentation values; canonical native tissue stays in its owned persistent compound. */
    public static final Supplier<AttachmentType<net.minecraft.nbt.CompoundTag>> NATIVE_TISSUE=ATTACHMENTS.register("native_tissue",()->AttachmentType.builder(()->new net.minecraft.nbt.CompoundTag()).sync(com.codex.blacklight.infection.NativeTissueCodec.STREAM_CODEC).build());

    /** Transient action lock; never carried through logout/death or persisted. */
    public static final Supplier<AttachmentType<Boolean>> CONSUMING = ATTACHMENTS.register(
            "consuming", () -> AttachmentType.builder(() -> false)
                    .sync(net.minecraft.network.codec.ByteBufCodecs.BOOL).build());

    /** Game time the held-body throw wind-up started, -1 when not charging. Transient. */
    public static final Supplier<AttachmentType<Long>> GRAB_THROW_CHARGE=ATTACHMENTS.register("grab_throw_charge",()->AttachmentType.builder(()->-1L).sync(net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());
    public static final Supplier<AttachmentType<Integer>> GRAB_STAGE = ATTACHMENTS.register(
            "grab_stage", () -> AttachmentType.builder(() -> 0)
                    .sync(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    /** Packed Prototype 2 Bio-Bomb host state (0 = not infected). Transient, synced to watchers for chest tendril/spike eruption. */
    public static final Supplier<AttachmentType<Long>> BIO_BOMB_HOST = ATTACHMENTS.register(
            "bio_bomb_host", () -> AttachmentType.builder(() -> 0L)
                    .sync(net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());
    /** Server-set expiry shared with the owner's HUD, including respawns and reconnects. */
    public static final Supplier<AttachmentType<Long>> BIO_BOMB_READY_AT = ATTACHMENTS.register(
            "bio_bomb_ready_at", () -> AttachmentType.builder(() -> 0L)
                    .serialize(com.mojang.serialization.Codec.LONG).copyOnDeath()
                    .sync((holder,to)->holder==to,net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());
    /** Accepted implant on the caster. High word = tick, low word = host entity ID. */
    public static final Supplier<AttachmentType<Long>> BIO_BOMB_CONTACT = ATTACHMENTS.register(
            "bio_bomb_contact", () -> AttachmentType.builder(() -> 0L)
                    .sync(net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());
    public static final Supplier<AttachmentType<Integer>> QUILL_AIM_TARGET = ATTACHMENTS.register(
            "quill_aim_target", () -> AttachmentType.builder(() -> -1)
                    .sync(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());

    public static final Supplier<AttachmentType<com.codex.blacklight.combat.WeaponVisual>> WEAPON_VISUAL=ATTACHMENTS.register(
            "weapon_visual",()->AttachmentType.builder(()->com.codex.blacklight.combat.WeaponVisual.EMPTY).sync(com.codex.blacklight.combat.WeaponVisual.CODEC).build());

    public static final Supplier<AttachmentType<com.codex.blacklight.state.GrowthProgress>> GROWTH=ATTACHMENTS.register(
            "growth",()->AttachmentType.builder(()->com.codex.blacklight.state.GrowthProgress.EMPTY).serialize(com.codex.blacklight.state.GrowthProgress.CODEC).copyOnDeath().sync(com.codex.blacklight.state.GrowthProgress.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.state.InfiniteProgress>> INFINITE_EVOLUTION=ATTACHMENTS.register(
            "infinite_evolution",()->AttachmentType.builder(()->com.codex.blacklight.state.InfiniteProgress.EMPTY).serialize(com.codex.blacklight.state.InfiniteProgress.CODEC).copyOnDeath().sync((holder,to)->holder==to,com.codex.blacklight.state.InfiniteProgress.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.state.EvolutionMilestones>> EVOLUTION_MILESTONES=ATTACHMENTS.register(
            "evolution_milestones",()->AttachmentType.builder(()->com.codex.blacklight.state.EvolutionMilestones.EMPTY).serialize(com.codex.blacklight.state.EvolutionMilestones.CODEC).copyOnDeath().sync((holder,to)->holder==to,com.codex.blacklight.state.EvolutionMilestones.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.state.OrganResearch>> ORGAN_RESEARCH=ATTACHMENTS.register(
            "organ_research",()->AttachmentType.builder(()->com.codex.blacklight.state.OrganResearch.EMPTY).serialize(com.codex.blacklight.state.OrganResearch.CODEC).copyOnDeath().sync((holder,to)->holder==to,com.codex.blacklight.state.OrganResearch.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.UtilityState>> UTILITY_STATE = ATTACHMENTS.register(
            "utility_state", () -> AttachmentType.builder(() -> com.codex.blacklight.power.UtilityState.EMPTY)
                    .serialize(com.codex.blacklight.power.UtilityState.CODEC)
                    .sync(com.codex.blacklight.power.UtilityState.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.BiomassState>> BIOMASS_FORM = ATTACHMENTS.register("biomass_form", () -> AttachmentType.builder(() -> com.codex.blacklight.power.BiomassState.EMPTY).serialize(com.codex.blacklight.power.BiomassState.CODEC).copyOnDeath().sync((holder, observer) -> com.codex.blacklight.power.BiomassSync.shouldSync(holder), com.codex.blacklight.power.BiomassState.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.AdaptivePassiveState>> ADAPTIVE_PASSIVES =
            ATTACHMENTS.register("adaptive_passives", () -> AttachmentType.builder(() -> com.codex.blacklight.power.AdaptivePassiveState.EMPTY)
                    .serialize(com.codex.blacklight.power.AdaptivePassiveState.CODEC).copyOnDeath()
                    .sync((holder,to)->holder==to,com.codex.blacklight.power.AdaptivePassiveState.STREAM_CODEC).build());

    public static final Supplier<AttachmentType<Long>> RICOCHET_LEVEL=ATTACHMENTS.register("ricochet_level",
            ()->AttachmentType.builder(()->0L).serialize(com.mojang.serialization.Codec.LONG).copyOnDeath().sync((holder,to)->holder==to,net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.DefenseImpact>> DEFENSE_IMPACT=ATTACHMENTS.register("defense_impact",
            ()->AttachmentType.builder(()->com.codex.blacklight.power.DefenseImpact.EMPTY).sync(com.codex.blacklight.power.DefenseImpact.CODEC).build());

    private ModAttachments() {
    }
    public static final Supplier<AttachmentType<Integer>> JUMP_CHARGE=ATTACHMENTS.register("jump_charge",
            ()->AttachmentType.builder(()->0).sync(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    /** Visual limb loss on a heavy killing blow (HeavyBlow.DISMEMBER_*). Transient, never saved. */
    /** Mirror of the blacklightPrototypeHunger game rule for the HUD and sprint gate. Not saved. */
    public static final Supplier<AttachmentType<Boolean>> PROTOTYPE_HUNGER=ATTACHMENTS.register("prototype_hunger",()->AttachmentType.builder(()->false).sync((holder,to)->holder==to,net.minecraft.network.codec.ByteBufCodecs.BOOL).build());
    public static final Supplier<AttachmentType<Integer>> DISMEMBER=ATTACHMENTS.register("dismember",()->AttachmentType.builder(()->0).sync(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    /** Temporary combat injuries. Server-side penalties are transient too. */
    public static final Supplier<AttachmentType<Integer>> BATTLE_WOUNDS=ATTACHMENTS.register("battle_wounds",()->AttachmentType.builder(()->0).sync(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.combat.HitReaction>> HIT_REACTION=ATTACHMENTS.register("hit_reaction",
            ()->AttachmentType.builder(()->com.codex.blacklight.combat.HitReaction.EMPTY).sync(com.codex.blacklight.combat.HitReaction.CODEC).build());
    /** ParasiteSystem bits: 1 suppressed, 2 apex. Survives death and is synced for the HUD. */
    public static final Supplier<AttachmentType<Integer>> PARASITE=ATTACHMENTS.register("parasite",()->AttachmentType.builder(()->0).serialize(com.mojang.serialization.Codec.INT).copyOnDeath().sync((holder,to)->holder==to,net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    public static final Supplier<AttachmentType<Integer>> UTILITY_POWERS=ATTACHMENTS.register("utility_powers",()->AttachmentType.builder(()->0).sync(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    // Ephemeral. The owner reannounces after login and respawn, and tracking supplies the snapshot.
    public static final Supplier<AttachmentType<Integer>> PUBLIC_JACKET=ATTACHMENTS.register("public_jacket",()->AttachmentType.builder(()->0).sync(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.PowerMorph>> POWER_MORPH=ATTACHMENTS.register("power_morph",()->AttachmentType.builder(()->com.codex.blacklight.power.PowerMorph.NONE).sync(com.codex.blacklight.power.PowerMorph.CODEC).build());

    /** Successful consume overflow persists through logout, but is lost on death. */
    public static final Supplier<AttachmentType<com.codex.blacklight.power.CriticalMassState>> CRITICAL_MASS =
            ATTACHMENTS.register("critical_mass", () -> AttachmentType.builder(() -> com.codex.blacklight.power.CriticalMassState.EMPTY)
                    .serialize(com.codex.blacklight.power.CriticalMassState.CODEC)
                    .sync((holder,to)->holder==to,com.codex.blacklight.power.CriticalMassState.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.power.AdrenalineState>> ADRENALINE =
            ATTACHMENTS.register("adrenaline", () -> AttachmentType.builder(() -> com.codex.blacklight.power.AdrenalineState.EMPTY)
                    .sync((holder,to)->holder==to,com.codex.blacklight.power.AdrenalineState.STREAM_CODEC).build());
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
            player.setData(DISGUISE_LIBRARY, next);
        } finally {
            if(previous==null)EDIT_OWNER.remove();else EDIT_OWNER.set(previous);
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,edit);
    }

    public static final Supplier<AttachmentType<com.codex.blacklight.disguise.DisguiseLibrary>> DISGUISE_LIBRARY=ATTACHMENTS.register(
            "disguise_library",()->AttachmentType.builder(()->com.codex.blacklight.disguise.DisguiseLibrary.EMPTY)
                    .serialize(com.codex.blacklight.disguise.DisguiseLibrary.CODEC).copyOnDeath()
                    .sync((holder,to)->holder==to && to!=EDIT_OWNER.get(),com.codex.blacklight.disguise.DisguiseLibrary.STREAM_CODEC).build());
    public static final Supplier<AttachmentType<Long>> SPECIES_READY_AT=ATTACHMENTS.register(
            "species_ready_at",()->AttachmentType.builder(()->0L).serialize(com.mojang.serialization.Codec.LONG)
                    .copyOnDeath().sync((holder,to)->holder==to,net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());
    public static final Supplier<AttachmentType<com.codex.blacklight.disguise.DisguiseMorph>> DISGUISE_MORPH=ATTACHMENTS.register(
            "disguise_morph",()->AttachmentType.builder(()->com.codex.blacklight.disguise.DisguiseMorph.EMPTY)
                    .sync(com.codex.blacklight.disguise.DisguiseMorph.CODEC).build());

    public static final Supplier<AttachmentType<com.codex.blacklight.apex.ApexEvolutionState>> APEX_EVOLUTION = ATTACHMENTS.register(
            "apex_evolution", () -> AttachmentType.builder(com.codex.blacklight.apex.ApexEvolutionState::new)
                    .serialize(com.codex.blacklight.apex.ApexEvolutionState.CODEC)
                    .copyOnDeath()
                    .sync((holder, to) -> holder == to, com.codex.blacklight.apex.ApexEvolutionState.STREAM_CODEC)
                    .build());

    /** Observe transient state without allocating or syncing attachments on unrelated entities. */
    public static <T> T peekData(net.minecraft.world.entity.Entity entity,
                                 Supplier<AttachmentType<T>> key, T fallback) {
        return entity!=null && !entity.isRemoved() && entity.hasData(key) ? entity.getData(key) : fallback;
    }

    public static boolean available(net.minecraft.world.entity.Entity entity){return entity!=null&&!entity.isRemoved();}

    public static void register(IEventBus bus) {
        ATTACHMENTS.register(bus);
    }
}
