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
        identities = identities.stream().map(DisguiseIdentity::compact).toList();
    }

    public DisguiseLibrary remember(DisguiseIdentity identity) {
        if (identity.type().isBlank()) return this;
        var compact = identity.compact();
        if (identities.contains(compact)) return this;
        var entries = new ArrayList<DisguiseIdentity>();
        entries.add(compact);
        addBoundedPreservingFavorites(entries, identities, LIMIT);
        return new DisguiseLibrary((revision + 1) & Integer.MAX_VALUE, entries);
    }

    /** Inserts or upgrades a captured morph without overwriting existing customized keybinds or FULL stats with PARTIAL. */
    public DisguiseLibrary upsertCapture(DisguiseIdentity identity) {
        if (identity == null || identity.type().isBlank()) return this;
        var compact = identity.compact();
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
            boolean existingFull = existing.profile().stats().fullCapture();
            boolean incomingFull = compact.profile().stats().fullCapture();
            DisguiseIdentity resolved;
            if (existingFull && !incomingFull) {
                resolved = existing;
            } else {
                MorphProfile mergedProfile = compact.profile().mergePreservingPreferences(existing.profile());
                resolved = compact.withProfile(mergedProfile);
            }
            if (resolved.equals(existing) && matchIdx == 0) {
                return this;
            }
            entries.add(resolved);
            for (int i = 0; i < identities.size(); i++) {
                if (i != matchIdx) entries.add(identities.get(i));
            }
        } else {
            entries.add(compact);
            addBoundedPreservingFavorites(entries, identities, LIMIT);
        }
        return new DisguiseLibrary((revision + 1) & Integer.MAX_VALUE, entries);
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
