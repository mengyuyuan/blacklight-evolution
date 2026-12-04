package com.codex.blacklight.disguise;

import com.codex.blacklight.infection.NativeInfection;
import com.codex.blacklight.infection.NativeTissue;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.AbstractVillager;

/**
 * Captured morph appearance, stats snapshot, extracted skill list, and per-form keybindings.
 * Preserves the legacy 3-argument constructor for saved libraries and unit-test contracts.
 */
public record DisguiseIdentity(String type, String family, CompoundTag appearance, MorphProfile profile) {
    public static final DisguiseIdentity EMPTY = new DisguiseIdentity("", "", new CompoundTag(), MorphProfile.EMPTY);

    public DisguiseIdentity(String type, String family, CompoundTag appearance) {
        this(type, family, appearance, MorphProfile.EMPTY);
    }

    public static final Codec<DisguiseIdentity> CODEC = RecordCodecBuilder.create(i -> i.group(
            boundedString(128).fieldOf("type").forGetter(DisguiseIdentity::type),
            boundedString(32).fieldOf("family").forGetter(DisguiseIdentity::family),
            CompoundTag.CODEC.fieldOf("appearance").forGetter(DisguiseIdentity::appearance),
            MorphProfile.CODEC.optionalFieldOf("morph_profile", MorphProfile.EMPTY).forGetter(DisguiseIdentity::profile)
    ).apply(i, DisguiseIdentity::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, DisguiseIdentity> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public DisguiseIdentity decode(RegistryFriendlyByteBuf buf) {
            String t = ByteBufCodecs.STRING_UTF8.decode(buf);
            String f = ByteBufCodecs.STRING_UTF8.decode(buf);
            CompoundTag app = ByteBufCodecs.COMPOUND_TAG.decode(buf);
            MorphProfile p = MorphProfile.decode(buf);
            return new DisguiseIdentity(t, f, app, p);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, DisguiseIdentity value) {
            ByteBufCodecs.STRING_UTF8.encode(buf, value.type);
            ByteBufCodecs.STRING_UTF8.encode(buf, value.family);
            ByteBufCodecs.COMPOUND_TAG.encode(buf, value.appearance);
            MorphProfile.encode(buf, value.profile);
        }
    };

    private static Codec<String> boundedString(int max) {
        return Codec.STRING.flatXmap(
                s -> s.length() <= max && s.chars().allMatch(c -> c < 128)
                        ? DataResult.success(s)
                        : DataResult.error(() -> "Identity string too long"),
                s -> s.length() <= max && s.chars().allMatch(c -> c < 128)
                        ? DataResult.success(s)
                        : DataResult.error(() -> "Identity string too long"));
    }

    private static final String[] APPEARANCE_KEYS = {
        "Age", "IsBaby", "Baby", "Variant", "variant", "Color", "Sheared",
        "CatType", "CollarColor", "Tame", "RabbitType", "Type", "Size", "VillagerData",
        "HandItems", "ArmorItems", "CustomName", "CustomNameVisible", "Profession",
        "Pumpkin", "player_created", "carriedBlockState", "HasChest", "MainGene", "HiddenGene",
        "MooshroomType", "Strength", "DecorItem", "SaddleItem", "Saddle", "ArmorItem", "BodyArmorItem",
        "MilitaryRank", "MilitaryRole", "MilitaryEquipped", "EvolvedArchetype"
    };

    private static final String[] HOST_PRESERVED_KEYS = {
        "Type", "Family", "Humanoid", "Quadruped", "Width", "Height",
        "BaseBodyScale", "BodyScale", "ModelScale", "NativeCore", "Evolved",
        "Colossal", "FormVersion", "EvolvedOriginSpecies", "Tamed",
        "NativeClimbs", "NativeHops", "Visual"
    };

    public DisguiseIdentity {
        profile = profile == null ? MorphProfile.EMPTY : profile;
    }

    public EntityType<?> entityType() {
        var id = ResourceLocation.tryParse(type);
        return id == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
    }

    public EntityType<?> hostEntityType() {
        if (appearance.contains("BlacklightHost", 10)) {
            var host = appearance.getCompound("BlacklightHost");
            var hostId = ResourceLocation.tryParse(host.getString("Type"));
            if (hostId != null) {
                var resolved = BuiltInRegistries.ENTITY_TYPE.getOptional(hostId).orElse(null);
                if (resolved != null) return resolved;
            }
        }
        return entityType();
    }

    public Component displayName() {
        EntityType<?> primary = entityType();
        EntityType<?> host = hostEntityType();
        if (host != null && primary != null && host != primary) {
            return Component.literal("黑光感染 · ").append(host.getDescription());
        }
        return primary != null ? primary.getDescription() : Component.literal(type);
    }

    public boolean valid() {
        return entityType() != null && !type.isBlank();
    }

    public DisguiseIdentity withProfile(MorphProfile nextProfile) {
        return new DisguiseIdentity(type, family, appearance, nextProfile);
    }

    public boolean matchesAppearance(DisguiseIdentity other) {
        return other != null && type.equals(other.type) && family.equals(other.family)
                && appearance.equals(other.appearance);
    }

    /** Bound collection packets even for command-created mobs carrying huge cosmetic item NBT. */
    public DisguiseIdentity compact() {
        if (type.length() > 128 || family.length() > 32
                || type.chars().anyMatch(c -> c >= 128) || family.chars().anyMatch(c -> c >= 128)) {
            return EMPTY;
        }
        var tag = appearance.copy();
        if (!fits(tag)) {
            for (String key : new String[]{
                "HandItems", "ArmorItems", "CustomName", "CustomNameVisible",
                "DecorItem", "ArmorItem", "BodyArmorItem"
            }) {
                tag.remove(key);
            }
            if (!fits(tag)) tag = new CompoundTag();
        }
        return new DisguiseIdentity(type, family, tag, profile);
    }

    private static boolean fits(CompoundTag tag) {
        if (tag.sizeInBytes() > 4096) return false;
        try {
            var bytes = new java.io.ByteArrayOutputStream();
            net.minecraft.nbt.NbtIo.write(tag, new java.io.DataOutputStream(bytes));
            return bytes.size() <= 1024;
        } catch (java.io.IOException | RuntimeException error) {
            return false;
        }
    }

    public static DisguiseIdentity capture(Mob mob) {
        return capture(mob, true);
    }

    public static DisguiseIdentity capture(Mob mob, boolean fullCapture) {
        if (mob == null) return EMPTY;
        var persistent = mob.getPersistentData();
        if (persistent.getBoolean("BlacklightMorphBody") || persistent.getBoolean("BlacklightMorphAimTarget")) {
            return EMPTY;
        }
        var id = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        if (id == null) return EMPTY;

        var source = mob.saveWithoutId(new CompoundTag());
        var appearance = new CompoundTag();
        for (var key : APPEARANCE_KEYS) {
            if (source.contains(key)) appearance.put(key, source.get(key).copy());
        }
        if (mob instanceof net.minecraft.world.entity.animal.Sheep sheep) {
            appearance.putByte("Color", (byte) sheep.getColor().getId());
            appearance.putBoolean("Sheared", sheep.isSheared());
        }
        if (mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost && source.contains("BlacklightHost", 10)) {
            CompoundTag rawHost = source.getCompound("BlacklightHost");
            CompoundTag compactHost = new CompoundTag();
            for (String hostKey : HOST_PRESERVED_KEYS) {
                if ("Visual".equals(hostKey)) {
                    if (rawHost.contains("Visual", 10)) {
                        compactHost.put("Visual", rawHost.getCompound("Visual").copy());
                    }
                } else if (rawHost.contains(hostKey)) {
                    compactHost.put(hostKey, rawHost.get(hostKey).copy());
                }
            }
            if (!compactHost.isEmpty()) {
                appearance.put("BlacklightHost", compactHost);
            }
            if (source.contains("BlacklightTissueAge")) {
                appearance.putLong("BlacklightTissueAge", source.getLong("BlacklightTissueAge"));
            }
            if (source.contains("BlacklightTissueScale")) {
                appearance.putFloat("BlacklightTissueScale", source.getFloat("BlacklightTissueScale"));
            }
            if (source.contains("BlacklightEvolvedState", 10)) {
                CompoundTag rawEv = source.getCompound("BlacklightEvolvedState");
                CompoundTag compactEv = new CompoundTag();
                for (String evKey : new String[]{"Stage", "Variant", "Archetype"}) {
                    if (rawEv.contains(evKey)) compactEv.put(evKey, rawEv.get(evKey).copy());
                }
                if (!compactEv.isEmpty()) {
                    appearance.put("BlacklightEvolvedState", compactEv);
                }
            }
        }
        if (mob instanceof com.codex.blacklight.entity.BlacklightCommonInfected civilian) {
            appearance.putInt("BlacklightCivilianAppearance", source.contains("BlacklightCivilianAppearance")
                    ? source.getInt("BlacklightCivilianAppearance") : civilian.appearance());
        }
        if (NativeInfection.active(mob)) {
            appearance.putString("BlacklightNativeCore", NativeTissue.coreId(mob));
            appearance.putLong("BlacklightNativeAge", NativeInfection.age(mob));
        }

        String family = mob instanceof com.codex.blacklight.entity.MilitarySoldier soldier
                ? soldier.faction().id()
                : mob instanceof Zombie || mob instanceof AbstractSkeleton ? "undead"
                : mob instanceof AbstractIllager ? "illager"
                : mob instanceof AbstractVillager ? "civilian"
                : mob instanceof Animal ? "animal"
                : !id.getNamespace().equals("minecraft") ? id.getNamespace() : "other";
        if (family.length() > 32) family = family.substring(0, 32);

        long seed = mob.getUUID().getMostSignificantBits() ^ mob.getUUID().getLeastSignificantBits() ^ System.nanoTime();
        MorphStatsSnapshot stats = MorphStatsSnapshot.capture(mob, fullCapture);
        var skills = MorphSkillExtractor.extract(mob, fullCapture, seed);
        MorphProfile profile = new MorphProfile(stats, skills, false);
        return new DisguiseIdentity(id.toString(), family, appearance, profile).compact();
    }
}
