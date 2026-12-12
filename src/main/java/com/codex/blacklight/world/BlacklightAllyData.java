package com.codex.blacklight.world;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** World-wide symmetric Blacklight co-op ally registry, persisted in Overworld storage. */
public final class BlacklightAllyData extends SavedData {
    private static final String DATA_NAME = "blacklight_allies";
    private static final long INVITE_EXPIRY_TICKS = 1200L;

    public enum RequestOutcome { INVITED, ALLIED, ALREADY_ALLIED }

    private final Map<UUID, Set<UUID>> allies = new HashMap<>();
    private final Map<UUID, Map<UUID, Long>> pendingInvites = new HashMap<>();

    public static BlacklightAllyData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(new Factory<>(BlacklightAllyData::new, BlacklightAllyData::load), DATA_NAME);
    }

    public boolean areAllied(UUID a, UUID b) {
        if (a == null || b == null) return false;
        if (a.equals(b)) return true;
        Set<UUID> set = allies.get(a);
        return set != null && set.contains(b);
    }

    public Set<UUID> alliesOf(UUID player) {
        Set<UUID> set = allies.get(player);
        return set == null ? Set.of() : Collections.unmodifiableSet(new HashSet<>(set));
    }

    /** If {@code to} already invited {@code from}, mutually ally both; otherwise record a 60s invite. */
    public RequestOutcome requestOrAccept(UUID from, UUID to, long gameTime) {
        if (areAllied(from, to)) return RequestOutcome.ALREADY_ALLIED;
        Map<UUID, Long> incomingForFrom = pendingInvites.get(from);
        if (incomingForFrom != null) {
            Long expiresAt = incomingForFrom.remove(to);
            if (expiresAt != null && expiresAt >= gameTime) {
                allies.computeIfAbsent(from, k -> new HashSet<>()).add(to);
                allies.computeIfAbsent(to, k -> new HashSet<>()).add(from);
                setDirty();
                return RequestOutcome.ALLIED;
            }
        }
        Map<UUID, Long> targetInbox = pendingInvites.computeIfAbsent(to, k -> new HashMap<>());
        targetInbox.values().removeIf(exp -> exp < gameTime);
        targetInbox.put(from, gameTime + INVITE_EXPIRY_TICKS);
        return RequestOutcome.INVITED;
    }

    public boolean unally(UUID a, UUID b) {
        boolean removed = false;
        Set<UUID> setA = allies.get(a);
        if (setA != null) {
            removed |= setA.remove(b);
            if (setA.isEmpty()) allies.remove(a);
        }
        Set<UUID> setB = allies.get(b);
        if (setB != null) {
            removed |= setB.remove(a);
            if (setB.isEmpty()) allies.remove(b);
        }
        Map<UUID, Long> inboxA = pendingInvites.get(a);
        if (inboxA != null) inboxA.remove(b);
        Map<UUID, Long> inboxB = pendingInvites.get(b);
        if (inboxB != null) inboxB.remove(a);
        if (removed) setDirty();
        return removed;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        ListTag pairs = new ListTag();
        Set<String> seen = new HashSet<>();
        for (var entry : allies.entrySet()) {
            UUID a = entry.getKey();
            for (UUID b : entry.getValue()) {
                String key = a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
                if (!seen.add(key)) continue;
                CompoundTag p = new CompoundTag();
                p.putUUID("A", a);
                p.putUUID("B", b);
                pairs.add(p);
            }
        }
        tag.put("Pairs", pairs);
        return tag;
    }

    public static BlacklightAllyData load(CompoundTag tag, HolderLookup.Provider provider) {
        BlacklightAllyData data = new BlacklightAllyData();
        ListTag pairs = tag.getList("Pairs", Tag.TAG_COMPOUND);
        for (int i = 0; i < pairs.size(); i++) {
            CompoundTag p = pairs.getCompound(i);
            if (!p.hasUUID("A") || !p.hasUUID("B")) continue;
            UUID a = p.getUUID("A");
            UUID b = p.getUUID("B");
            if (a.equals(b)) continue;
            data.allies.computeIfAbsent(a, k -> new HashSet<>()).add(b);
            data.allies.computeIfAbsent(b, k -> new HashSet<>()).add(a);
        }
        return data;
    }
}
