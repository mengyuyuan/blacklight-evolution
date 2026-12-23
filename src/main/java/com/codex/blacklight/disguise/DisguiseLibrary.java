package com.codex.blacklight.disguise;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/** Server-owned appearance & morph profile collection. Packets select by revision/index, never client NBT. */
public record DisguiseLibrary(int revision, List<DisguiseIdentity> identities) {
    public static final int LIMIT = 64;
    public static final DisguiseLibrary EMPTY = new DisguiseLibrary(0, List.of());

    private record Stored(int revision, List<DisguiseIdentity> identities) {}

    private static final Codec<Stored> STORAGE_CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("revision").forGetter(Stored::revision),
            DisguiseIdentity.CODEC.listOf().fieldOf("identities").forGetter(Stored::identities)
    ).apply(i, Stored::new));

    public static final Codec<DisguiseLibrary> CODEC = STORAGE_CODEC.flatXmap(
            stored -> stored.revision() < 0 || stored.identities().size() > LIMIT
                    ? DataResult.error(() -> "Invalid identity collection")
                    : DataResult.success(new DisguiseLibrary(stored.revision(), stored.identities())),
            library -> DataResult.success(new Stored(library.revision(), library.identities())));

    public static final StreamCodec<RegistryFriendlyByteBuf, DisguiseLibrary> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public DisguiseLibrary decode(RegistryFriendlyByteBuf buf) {
            int revision = buf.readVarInt(), size = buf.readVarInt();
            if (revision < 0 || size < 0 || size > LIMIT) throw new DecoderException("Invalid identity collection");
            var entries = new ArrayList<DisguiseIdentity>(size);
            for (int n = 0; n < size; n++) entries.add(DisguiseIdentity.STREAM_CODEC.decode(buf));
            return new DisguiseLibrary(revision, entries);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, DisguiseLibrary value) {
            buf.writeVarInt(value.revision);
            buf.writeVarInt(value.identities.size());
            value.identities.forEach(entry -> DisguiseIdentity.STREAM_CODEC.encode(buf, entry));
        }
    };

    public DisguiseLibrary {
        if (revision < 0 || identities.size() > LIMIT) throw new IllegalArgumentException("Invalid identity collection");
        identities = deduplicateIdentities(identities.stream().map(DisguiseIdentity::compact).toList());
    }

    private static List<DisguiseIdentity> deduplicateIdentities(List<DisguiseIdentity> raw) {
        if (raw.size() <= 1) return raw;
        List<DisguiseIdentity> deduped = new ArrayList<>(raw.size());
        for (DisguiseIdentity candidate : raw) {
            int found = -1;
            for (int i = 0; i < deduped.size(); i++) {
                if (deduped.get(i).matchesAppearance(candidate)) {
                    found = i;
                    break;
                }
            }
            if (found >= 0) {
                deduped.set(found, mergeDuplicate(deduped.get(found), candidate));
            } else {
                deduped.add(candidate);
            }
        }
        return deduped.size() == raw.size() ? raw : List.copyOf(deduped);
    }

    static float normalizedUnits(DisguiseIdentity id) {
        if (id == null) return 1.0F;
        float captured = id.appearance().getFloat("BlacklightCapturedUnits");
        return Float.isFinite(captured) && captured >= 1.0F ? captured : 1.0F;
    }

    static boolean hasBetterModSkills(List<CapturedSkill> existing, List<CapturedSkill> incoming) {
        if (incoming == null || incoming.isEmpty() || MorphSkillExtractor.needsSkillRefresh(incoming)) {
            return false;
        }
        if (existing == null || existing.isEmpty() || MorphSkillExtractor.needsSkillRefresh(existing)) {
            return true;
        }
        long exModCount = existing.stream().filter(MorphSkillExtractor::isRealModSpecificSkill).count();
        long inModCount = incoming.stream().filter(MorphSkillExtractor::isRealModSpecificSkill).count();
        if (inModCount > exModCount) {
            return true;
        }
        if (inModCount > 0 && inModCount == exModCount && incoming.size() >= existing.size()) {
            for (CapturedSkill sk : incoming) {
                if (MorphSkillExtractor.isRealModSpecificSkill(sk)) {
                    String base = MorphSkillExtractor.stripIndexSuffix(sk.skillId());
                    boolean present = existing.stream()
                            .anyMatch(e -> MorphSkillExtractor.stripIndexSuffix(e.skillId()).equals(base));
                    if (!present) return true;
                }
            }
        }
        return false;
    }

    static DisguiseIdentity mergeDuplicate(DisguiseIdentity existing, DisguiseIdentity incoming) {
        boolean exFull = existing.profile().stats().fullCapture();
        boolean inFull = incoming.profile().stats().fullCapture();
        if (exFull && !inFull) {
            if (existing.profile().favorite() || !incoming.profile().favorite()) {
                return existing;
            }
            return existing.withProfile(new MorphProfile(
                    existing.profile().stats(), existing.profile().skills(), true));
        }
        if (!exFull && inFull) {
            MorphProfile merged = incoming.profile().mergePreservingPreferences(existing.profile());
            return MorphLoadout.retain(existing,incoming.withProfile(merged));
        }
        var exStats = existing.profile().stats();
        var inStats = incoming.profile().stats();
        float exNormHp = exStats.maxHealth() / Math.max(1.0F, normalizedUnits(existing));
        float inNormHp = inStats.maxHealth() / Math.max(1.0F, normalizedUnits(incoming));
        boolean exNeedsSkills = MorphSkillExtractor.needsSkillRefresh(existing.profile().skills())
                || (existing.profile().skills().isEmpty() && !incoming.profile().skills().isEmpty());
        boolean incomingBetterSkills = hasBetterModSkills(existing.profile().skills(), incoming.profile().skills());
        boolean stronger = inNormHp > exNormHp + 0.05F
                || inStats.attackDamage() > exStats.attackDamage() + 0.05F
                || (!exStats.nativeInfected() && inStats.nativeInfected() && inNormHp >= exNormHp - 0.05F)
                || (exNeedsSkills && !MorphSkillExtractor.needsSkillRefresh(incoming.profile().skills()))
                || incomingBetterSkills;
        if (stronger) {
            MorphProfile merged = incoming.profile().mergePreservingPreferences(existing.profile());
            return MorphLoadout.retain(existing,incoming.withProfile(merged));
        }
        if (existing.profile().favorite() || !incoming.profile().favorite()) {
            return existing;
        }
        return existing.withProfile(new MorphProfile(
                exStats, existing.profile().skills(), true));
    }

    public DisguiseLibrary remember(DisguiseIdentity identity) {
        if (identity.type().isBlank()) return this;
        var compact = identity.compact();
        if (compact.type().isBlank()) return this;
        if (identities.stream().anyMatch(e -> e.matchesAppearance(compact))) return this;
        if (identities.size() >= LIMIT && !compact.profile().favorite()
                && identities.stream().allMatch(e -> e.profile().favorite())) {
            return this;
        }
        var entries = new ArrayList<DisguiseIdentity>();
        entries.add(compact);
        addBoundedPreservingFavorites(entries, identities, LIMIT);
        return new DisguiseLibrary((revision + 1) & Integer.MAX_VALUE, entries);
    }

    /** Inserts or upgrades a captured morph without overwriting existing customized keybinds or FULL stats with PARTIAL. */
    public DisguiseLibrary upsertCapture(DisguiseIdentity identity) {
        if (identity == null || identity.type().isBlank()) return this;
        var compact = identity.compact();
        if (compact.type().isBlank()) return this;
        int matchIdx = -1;
        for (int i = 0; i < identities.size(); i++) {
            if (identities.get(i).matchesAppearance(compact)) {
                matchIdx = i;
                break;
            }
        }
        var entries = new ArrayList<DisguiseIdentity>(Math.min(LIMIT, identities.size() + 1));
        if (matchIdx >= 0) {
            var existing = identities.get(matchIdx);
            DisguiseIdentity resolved = mergeDuplicate(existing, compact);
            if (resolved.equals(existing)) {
                return this;
            }
            entries.add(resolved);
            for (int i = 0; i < identities.size(); i++) {
                if (i != matchIdx) entries.add(identities.get(i));
            }
        } else {
            if (identities.size() >= LIMIT && !compact.profile().favorite()
                    && identities.stream().allMatch(e -> e.profile().favorite())) {
                return this;
            }
            entries.add(compact);
            addBoundedPreservingFavorites(entries, identities, LIMIT);
        }
        return new DisguiseLibrary((revision + 1) & Integer.MAX_VALUE, entries);
    }

    /** Replaces the matching entry in-place (preserving library slot order) if incoming differs. */
    public DisguiseLibrary replaceMatching(DisguiseIdentity incoming) {
        if (incoming == null || incoming.type().isBlank()) return this;
        var compact = incoming.compact();
        if (compact.type().isBlank()) return this;
        int matchIdx = -1;
        for (int i = 0; i < identities.size(); i++) {
            if (identities.get(i).matchesAppearance(compact)) {
                matchIdx = i;
                break;
            }
        }
        if (matchIdx < 0 || compact.equals(identities.get(matchIdx))) {
            return this;
        }
        return replaceAt(matchIdx, compact);
    }

    private static void addBoundedPreservingFavorites(List<DisguiseIdentity> target, List<DisguiseIdentity> existing, int limit) {
        for (var e : existing) {
            if (target.size() >= limit) break;
            if (e.profile().favorite()) target.add(e);
        }
        for (var e : existing) {
            if (target.size() >= limit) break;
            if (!e.profile().favorite()) target.add(e);
        }
    }

    public DisguiseIdentity select(int expectedRevision, int index) {
        return expectedRevision == revision && index >= 0 && index < identities.size() ? identities.get(index) : null;
    }

    public DisguiseLibrary cycleOrgan(int expectedRevision,int index) {
        var entry=select(expectedRevision,index);
        if(entry==null)return this;
        var updated=MorphLoadout.cycle(entry);
        return updated.equals(entry) || !entry.matchesAppearance(updated) ? this : replaceAt(index,updated);
    }

    public DisguiseLibrary rebindSkill(int expectedRevision, int index, int skillIndex, int newKeyCode) {
        var entry = select(expectedRevision, index);
        if (entry == null || skillIndex < 0 || skillIndex >= entry.profile().skills().size()
                || !MorphKeyPool.isValidBind(newKeyCode)) {
            return this;
        }
        var nextProfile = entry.profile().withReboundKey(skillIndex, newKeyCode);
        if (nextProfile.equals(entry.profile())) return this;
        return replaceAt(index, entry.withProfile(nextProfile));
    }

    public DisguiseLibrary randomizeKeys(int expectedRevision, int index, long seed) {
        var entry = select(expectedRevision, index);
        if (entry == null || entry.profile().skills().isEmpty()) return this;
        var nextProfile = entry.profile().withRandomizedKeys(seed);
        return replaceAt(index, entry.withProfile(nextProfile));
    }

    public DisguiseLibrary toggleFavorite(int expectedRevision, int index) {
        var entry = select(expectedRevision, index);
        if (entry == null) return this;
        var nextProfile = entry.profile().withFavorite(!entry.profile().favorite());
        return replaceAt(index, entry.withProfile(nextProfile));
    }

    public DisguiseLibrary removeEntry(int expectedRevision, int index) {
        if (expectedRevision != revision || index < 0 || index >= identities.size()) return this;
        var entries = new ArrayList<DisguiseIdentity>(identities.size() - 1);
        for (int i = 0; i < identities.size(); i++) {
            if (i != index) entries.add(identities.get(i));
        }
        return new DisguiseLibrary((revision + 1) & Integer.MAX_VALUE, entries);
    }

    private DisguiseLibrary replaceAt(int index, DisguiseIdentity updated) {
        var entries = new ArrayList<DisguiseIdentity>(identities);
        entries.set(index, updated.compact());
        return new DisguiseLibrary((revision + 1) & Integer.MAX_VALUE, entries);
    }
}
