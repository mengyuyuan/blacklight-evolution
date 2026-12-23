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
    public static final String PLAYER_TYPE = "minecraft:player";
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
        "MilitaryRank", "MilitaryRole", "MilitaryEquipped", "EvolvedArchetype", "BlacklightGreeneForm",
        "BlacklightPlayerUuid", "BlacklightPlayerName", "BlacklightReplaceName"
    };

    private static final String[] HOST_PRESERVED_KEYS = {
        "Type", "Family", "Humanoid", "Quadruped", "Width", "Height",
        "BaseBodyScale", "BodyScale", "ModelScale", "NativeCore", "Evolved",
        "Colossal", "FormVersion", "EvolvedOriginSpecies", "Tamed",
        "NativeClimbs", "NativeHops", "InfectionSourceHealth", "InfectionNoSourceStats",
        "Visual"
    };

    public DisguiseIdentity {
        profile = profile == null ? MorphProfile.EMPTY : profile;
        if (profile.stats().nativeInfected() && appearance != null) {
            profile = MorphOrgans.restore(profile, appearance);
        }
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

    public int greeneForm() {
        if (!"blacklight:elizabeth_greene".equals(type)) return 0;
        int f = appearance.getInt("BlacklightGreeneForm");
        return f <= 0 ? 0 : Math.min(2, f);
    }

    public boolean isPlayerDisguise() {
        return PLAYER_TYPE.equals(type);
    }

    public java.util.UUID disguisedPlayerUuid() {
        if (!isPlayerDisguise()) return null;
        String raw = appearance.getString("BlacklightPlayerUuid");
        if (raw == null || raw.isBlank()) return null;
        try { return java.util.UUID.fromString(raw); } catch (IllegalArgumentException ignored) { return null; }
    }

    public String disguisedPlayerName() {
        return isPlayerDisguise() ? appearance.getString("BlacklightPlayerName") : "";
    }

    public boolean replacesNameTag() {
        return isPlayerDisguise() && appearance.getBoolean("BlacklightReplaceName");
    }

    public static DisguiseIdentity capturePlayer(net.minecraft.world.entity.player.Player victim, boolean replaceNameTag) {
        if (victim == null) return EMPTY;
        CompoundTag app = new CompoundTag();
        app.putString("BlacklightPlayerUuid", victim.getUUID().toString());
        app.putString("BlacklightPlayerName", victim.getGameProfile().getName());
        app.putBoolean("BlacklightReplaceName", replaceNameTag);
        return new DisguiseIdentity(PLAYER_TYPE, "human", app, MorphProfile.EMPTY);
    }

    public Component displayName() {
        if (isPlayerDisguise()) {
            String name = disguisedPlayerName();
            if (!name.isBlank()) return Component.literal(name);
        }
        if ("blacklight:elizabeth_greene".equals(type)) {
            return switch (greeneForm()) {
                case 1 -> Component.translatable("entity.blacklight.greene_spider");
                case 2 -> Component.translatable("entity.blacklight.greene_goddess");
                default -> Component.translatable("entity.blacklight.elizabeth_greene");
            };
        }
        EntityType<?> primary = entityType();
        EntityType<?> host = hostEntityType();
        Component organ = profile.stats().nativeInfected() ? MorphOrgans.label(appearance) : null;
        if (organ != null && primary != null) {
            return (host == null ? primary : host).getDescription().copy().append(" · ").append(organ);
        }
        if (host != null && primary != null && host != primary) {
            return Component.translatable("entity.blacklight.infected_host_name", host.getDescription());
        }
        return primary != null ? primary.getDescription() : Component.literal(type);
    }

    public boolean valid() {
        if (isPlayerDisguise()) return disguisedPlayerUuid() != null;
        return entityType() != null && !type.isBlank();
    }

    /** Unpack only when creating the actor or its preview. Stored identities remain compact. */
    public CompoundTag bodyTag() {
        var tag=appearance.copy();
        if (profile.stats().nativeInfected() && tag.contains("BlacklightHost",10)) {
            MorphGrafts.restore(appearance,tag,"BlacklightTissueInheritance");
        }
        tag.remove(MorphGrafts.KEY);
        tag.remove(MorphLoadout.KEY);
        return tag;
    }

    public void restoreNativeGenes(CompoundTag tissue) {
        if (!profile.stats().nativeInfected()) return;
        if (appearance.contains("BlacklightNativeSeed",4)) tissue.putLong("MorphSeed",appearance.getLong("BlacklightNativeSeed"));
        MorphGrafts.restore(appearance,tissue,"Genes");
    }

    public java.util.List<CapturedSkill> activeSkills() {
        return MorphLoadout.active(this);
    }

    public DisguiseIdentity withProfile(MorphProfile nextProfile) {
        return new DisguiseIdentity(type, family, appearance, nextProfile);
    }

    private static final String[] CANONICAL_DEDUPE_KEYS = {
        "Variant", "variant", "Color", "Sheared", "CatType", "RabbitType",
        "Type", "VillagerData", "CustomName", "Profession", "MooshroomType",
        "MilitaryRank", "MilitaryRole", "EvolvedArchetype", "BlacklightGreeneForm",
        "BlacklightCivilianAppearance", "BlacklightEvolvedState", "BlacklightPlayerUuid"
    };

    private static final String[] CANONICAL_HOST_VISUAL_KEYS = {
        "IsBaby", "Variant", "variant", "Color", "Sheared",
        "CatType", "RabbitType", "Profession", "MooshroomType"
    };

    private static void copyCoreIdentity(CompoundTag from, CompoundTag to, String key) {
        // Old unregistered labels were volatile. Recognised short and qualified IDs are equivalent.
        var core = com.codex.blacklight.infection.TissueCore.byId(from.getString(key));
        if (core != null) to.putString(key, core.key());
    }

    public static CompoundTag canonicalDedupeTag(CompoundTag raw) {
        CompoundTag out = new CompoundTag();
        if (raw == null || raw.isEmpty()) return out;
        copyCoreIdentity(raw, out, "BlacklightNativeCore");
        MorphGrafts.identify(raw,out);
        boolean baby = raw.getBoolean("IsBaby") || raw.getBoolean("Baby")
                || (raw.contains("Age", 99) && raw.getInt("Age") < 0);
        if (baby) {
            out.putBoolean("IsBaby", true);
        }
        for (String key : CANONICAL_DEDUPE_KEYS) {
            if (raw.contains(key)) {
                out.put(key, raw.get(key).copy());
            }
        }
        if (raw.contains("Size", 1) || raw.contains("Size", 2) || raw.contains("Size", 3) || raw.contains("Size", 4)) {
            out.putInt("Size", raw.getInt("Size"));
        }
        if (raw.contains("BlacklightHost", 10)) {
            CompoundTag srcHost = raw.getCompound("BlacklightHost");
            CompoundTag hostOut = new CompoundTag();
            copyCoreIdentity(srcHost, hostOut, "NativeCore");
            for (String hk : new String[]{"Type", "Evolved", "Colossal", "EvolvedOriginSpecies", "Remodel"}) {
                if (srcHost.contains(hk)) {
                    hostOut.put(hk, srcHost.get(hk).copy());
                }
            }
            if (srcHost.contains("Visual", 10)) {
                CompoundTag srcVis = srcHost.getCompound("Visual");
                CompoundTag visOut = new CompoundTag();
                for (String vk : CANONICAL_HOST_VISUAL_KEYS) {
                    if (srcVis.contains(vk)) {
                        visOut.put(vk, srcVis.get(vk).copy());
                    }
                }
                if (!visOut.isEmpty()) {
                    hostOut.put("Visual", visOut);
                }
            }
            if (!hostOut.isEmpty()) {
                out.put("BlacklightHost", hostOut);
            }
        }
        return out;
    }

    public boolean matchesAppearance(DisguiseIdentity other) {
        if (this == other) return true;
        if (other == null || !type.equals(other.type) || !family.equals(other.family)) return false;
        if (appearance == other.appearance) return true;
        return canonicalDedupeTag(appearance).equals(canonicalDedupeTag(other.appearance));
    }

    private record CapturedMeta(String typeId, String family, CompoundTag compactAppearance) {}

    private static final class CountingDataOutput implements java.io.DataOutput {
        int count;

        @Override public void write(int b) { count++; }
        @Override public void write(byte[] b) { count += b.length; }
        @Override public void write(byte[] b, int off, int len) { count += len; }
        @Override public void writeBoolean(boolean v) { count += 1; }
        @Override public void writeByte(int v) { count += 1; }
        @Override public void writeShort(int v) { count += 2; }
        @Override public void writeChar(int v) { count += 2; }
        @Override public void writeInt(int v) { count += 4; }
        @Override public void writeLong(long v) { count += 8; }
        @Override public void writeFloat(float v) { count += 4; }
        @Override public void writeDouble(double v) { count += 8; }
        @Override public void writeBytes(String s) { count += s.length(); }
        @Override public void writeChars(String s) { count += s.length() * 2; }
        @Override public void writeUTF(String s) {
            count += 2;
            int len = s.length();
            for (int i = 0; i < len; i++) {
                int c = s.charAt(i);
                if (c >= 0x0001 && c <= 0x007F) count += 1;
                else if (c > 0x07FF) count += 3;
                else count += 2;
            }
        }
    }

    /** Bound collection packets even for command-created mobs carrying huge cosmetic item NBT. */
    public DisguiseIdentity compact() {
        if (type.length() > 128 || family.length() > 32
                || type.chars().anyMatch(c -> c >= 128) || family.chars().anyMatch(c -> c >= 128)) {
            return EMPTY;
        }
        if (appearance == null || appearance.isEmpty()) {
            return this == EMPTY ? EMPTY : new DisguiseIdentity(type, family, new CompoundTag(), profile);
        }
        var tag = compactAppearance(appearance);
        return new DisguiseIdentity(type, family, tag, profile);
    }

    private static CompoundTag compactAppearance(CompoundTag raw) {
        if (raw == null || raw.isEmpty()) return new CompoundTag();
        if (fits(raw)) return raw.copy();
        var tag = raw.copy();
        for (String key : new String[]{
            "HandItems", "ArmorItems", "CustomName", "CustomNameVisible",
            "DecorItem", "ArmorItem", "BodyArmorItem"
        }) {
            tag.remove(key);
        }
        if (fits(tag)) return tag;
        if (tag.contains("BlacklightHost", 10)) {
            var host = tag.getCompound("BlacklightHost");
            host.remove("Visual");
            if (fits(tag)) return tag;
            var reduced = new CompoundTag();
            for (String key : HOST_PRESERVED_KEYS) {
                if (host.contains(key) && !"Visual".equals(key)) reduced.put(key, host.get(key).copy());
            }
            for (String key : new String[]{"MorphSeed", "MorphBranch", "Remodel"}) {
                if (host.contains(key)) reduced.put(key, host.get(key).copy());
            }
            var fallback = new CompoundTag();
            fallback.put("BlacklightHost", reduced);
            for (String key : new String[]{"BlacklightTissueAge", "BlacklightTissueScale", "BlacklightEvolvedState", MorphGrafts.KEY, MorphLoadout.KEY}) {
                if (tag.contains(key)) fallback.put(key, tag.get(key).copy());
            }
            if (fits(fallback)) return fallback;
            // Oversized cosmetic metadata cannot evict the functional identity.
            var essentials = new CompoundTag();
            for(String key:new String[]{"Type","Family","NativeCore","MorphSeed","MorphBranch","Quadruped","Humanoid",
                    "Width","Height","Evolved","Colossal","NativeClimbs","NativeHops"}) {
                if(reduced.contains(key))essentials.put(key,reduced.get(key).copy());
            }
            fallback.put("BlacklightHost",essentials);
            if (fits(fallback)) return fallback;
        }
        if (!tag.contains("BlacklightNativeCore", 8)) return new CompoundTag();
        // Oversized third-party visuals must not strip the functional morph identity.
        var minimal = new CompoundTag();
        for (String key : new String[]{"BlacklightNativeCore", "BlacklightNativeSeed", "BlacklightNativeAge", MorphGrafts.KEY, MorphLoadout.KEY}) {
            if (tag.contains(key)) minimal.put(key, tag.get(key).copy());
        }
        return fits(minimal) ? minimal : new CompoundTag();
    }

    private static boolean fits(CompoundTag tag) {
        if (tag.isEmpty()) return true;
        if (tag.sizeInBytes() > 4096) return false;
        try {
            var counter = new CountingDataOutput();
            net.minecraft.nbt.NbtIo.write(tag, counter);
            return counter.count <= 1024;
        } catch (java.io.IOException | RuntimeException error) {
            return false;
        }
    }

    public static DisguiseIdentity capture(Mob mob) {
        return capture(mob, true);
    }

    static boolean shouldSkipRedundantCapture(DisguiseIdentity entry, boolean fullCapture,
                                              float mobMaxHealth, float mobUnits, float mobAttackDamage, boolean mobInfected) {
        MorphStatsSnapshot stats = entry.profile().stats();
        if (!stats.fullCapture() || MorphSkillExtractor.needsSkillRefresh(entry.profile().skills())) {
            return false;
        }
        String type = entry.type();
        if (type != null && !type.isBlank() && !type.startsWith("minecraft:") && !type.startsWith("blacklight:")
                && entry.profile().skills().stream().noneMatch(MorphSkillExtractor::isRealModSpecificSkill)) {
            return false;
        }
        if (fullCapture) {
            float entryNormHp = stats.maxHealth() / Math.max(1.0F, DisguiseLibrary.normalizedUnits(entry));
            float safeMobUnits = Float.isFinite(mobUnits) && mobUnits >= 1.0F ? mobUnits : 1.0F;
            float mobNormHp = (Float.isFinite(mobMaxHealth) ? mobMaxHealth : 0.0F) / safeMobUnits;
            float mobAtk = Float.isFinite(mobAttackDamage) ? mobAttackDamage : 0.0F;
            if (mobNormHp > entryNormHp + 0.05F) {
                return false;
            }
            if (mobAtk > stats.attackDamage() + 0.05F) {
                return false;
            }
            if (mobInfected && !stats.nativeInfected() && mobNormHp >= entryNormHp - 0.05F) {
                return false;
            }
        }
        return true;
    }

    public static DisguiseIdentity captureForLibrary(Mob mob, DisguiseLibrary existingLibrary, boolean fullCapture) {
        CapturedMeta meta = extractAppearanceAndFamily(mob);
        if (meta == null) return null;
        if (existingLibrary != null) {
            boolean mobInfected = NativeInfection.active(mob)
                    || mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost
                    || com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(mob);
            float mobUnits = com.codex.blacklight.power.CombatScale.units(mob);
            var atkInst = mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
            float mobAtk = atkInst != null && Double.isFinite(atkInst.getValue()) ? (float) Math.max(0.0D, atkInst.getValue()) : 2.0F;
            CompoundTag candidateDedupe = canonicalDedupeTag(meta.compactAppearance());
            for (DisguiseIdentity entry : existingLibrary.identities()) {
                if (entry.type().equals(meta.typeId())
                        && entry.family().equals(meta.family())
                        && canonicalDedupeTag(entry.appearance()).equals(candidateDedupe)
                        && shouldSkipRedundantCapture(entry, fullCapture, mob.getMaxHealth(), mobUnits, mobAtk, mobInfected)) {
                    return null;
                }
            }
        }
        long seed = mob.getUUID().getMostSignificantBits() ^ mob.getUUID().getLeastSignificantBits() ^ System.nanoTime();
        MorphStatsSnapshot stats = MorphStatsSnapshot.capture(mob, fullCapture);
        var skills = MorphSkillExtractor.extract(mob, fullCapture, seed);
        if(stats.nativeInfected()) skills=MorphOrgans.fresh(skills,meta.compactAppearance());
        MorphProfile profile = new MorphProfile(stats, skills, false);
        return new DisguiseIdentity(meta.typeId(), meta.family(), meta.compactAppearance(), profile);
    }

    public static DisguiseIdentity capture(Mob mob, boolean fullCapture) {
        CapturedMeta meta = extractAppearanceAndFamily(mob);
        if (meta == null) return EMPTY;
        long seed = mob.getUUID().getMostSignificantBits() ^ mob.getUUID().getLeastSignificantBits() ^ System.nanoTime();
        MorphStatsSnapshot stats = MorphStatsSnapshot.capture(mob, fullCapture);
        var skills = MorphSkillExtractor.extract(mob, fullCapture, seed);
        if(stats.nativeInfected()) skills=MorphOrgans.fresh(skills,meta.compactAppearance());
        MorphProfile profile = new MorphProfile(stats, skills, false);
        return new DisguiseIdentity(meta.typeId(), meta.family(), meta.compactAppearance(), profile);
    }

    private static CapturedMeta extractAppearanceAndFamily(Mob mob) {
        if (mob == null) return null;
        if (mob instanceof com.codex.blacklight.entity.HiveTendril
                || mob instanceof com.codex.blacklight.entity.GreeneTendrilPod
                || mob instanceof com.codex.blacklight.entity.GoddessEmplacement
                || mob instanceof com.codex.blacklight.entity.BiomassHusk) {
            return null;
        }
        var persistent = mob.getPersistentData();
        if (persistent.getBoolean("BlacklightMorphBody") || persistent.getBoolean("BlacklightMorphAimTarget")) {
            return null;
        }
        var id = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        if (id == null) return null;
        String typeId = id.toString();
        if (typeId.length() > 128 || typeId.chars().anyMatch(c -> c >= 128)) {
            return null;
        }

        var source = mob.saveWithoutId(new CompoundTag());
        var appearance = new CompoundTag();
        for (var key : APPEARANCE_KEYS) {
            if (source.contains(key)) appearance.put(key, source.get(key).copy());
        }
        if (mob instanceof net.minecraft.world.entity.animal.Sheep sheep) {
            appearance.putByte("Color", (byte) sheep.getColor().getId());
            appearance.putBoolean("Sheared", sheep.isSheared());
        }
        if (mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost infected && source.contains("BlacklightHost", 10)) {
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
            if(!rawHost.getBoolean("Colossal")) {
                MorphGrafts.capture(appearance,infected.tissueInheritance());
            }
            compactHost.putLong("MorphSeed", infected.tissueSeed());
            compactHost.putByte("MorphBranch", (byte) infected.foundingBranch());
            if (infected.adaptation().active()) {
                var remodel = infected.adaptation().write();
                remodel.remove("Started");
                remodel.remove("Donor");
                compactHost.put("Remodel", remodel);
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
            MorphGrafts.capture(appearance,NativeTissue.inheritance(mob));
            appearance.putString("BlacklightNativeCore", NativeTissue.coreId(mob));
            appearance.putLong("BlacklightNativeSeed", NativeInfection.seed(mob));
            appearance.putLong("BlacklightNativeAge", NativeInfection.age(mob));
        }
        if (mob instanceof com.codex.blacklight.entity.EncounterMob encounter
                && encounter.kind() == com.codex.blacklight.entity.EncounterKind.ELIZABETH_GREENE) {
            int form = encounter.greeneMorphForm();
            if (form > 0) {
                appearance.putInt("BlacklightGreeneForm", form);
            }
        }
        float capturedUnits = com.codex.blacklight.power.CombatScale.units(mob);
        if (Float.isFinite(capturedUnits) && capturedUnits >= 1.0F) {
            appearance.putFloat("BlacklightCapturedUnits", capturedUnits);
        }

        String family = mob instanceof com.codex.blacklight.entity.MilitarySoldier soldier
                ? soldier.faction().id()
                : mob instanceof Zombie || mob instanceof AbstractSkeleton ? "undead"
                : mob instanceof AbstractIllager ? "illager"
                : mob instanceof AbstractVillager ? "civilian"
                : mob instanceof Animal ? "animal"
                : !id.getNamespace().equals("minecraft") ? id.getNamespace() : "other";
        if (family.length() > 32) family = family.substring(0, 32);
        if (family.chars().anyMatch(c -> c >= 128)) return null;

        return new CapturedMeta(typeId, family, compactAppearance(appearance));
    }
}
