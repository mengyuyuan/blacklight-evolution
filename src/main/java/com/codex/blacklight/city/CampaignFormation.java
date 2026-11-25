package com.codex.blacklight.city;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

/** Real personnel committed to an operation; a UUID in this ledger never authorizes spawning an entity. */
final class CampaignFormation {
    static final int CAPACITY = 256, INFECTED_FRONTAGE = 6;
    final Set<UUID> reserves = new LinkedHashSet<>();
    final Set<UUID> defenders = new LinkedHashSet<>();
    UUID leader;
    int frontage, remoteTicks;
    boolean regrouping, disengaged;

    int soldiers(MilitaryCampaignData.Operation op) {
        return op.members.size() - op.lost.size();
    }

    boolean addReserve(MilitaryCampaignData.Operation op, UUID id) {
        return op.members.size() + reserves.size() < CAPACITY && !op.members.contains(id) && reserves.add(id);
    }

    boolean reinforce(MilitaryCampaignData.Operation op, UUID id) {
        if (frontage < 1 || soldiers(op) >= frontage || !reserves.remove(id)) return false;
        op.members.add(id);
        return true;
    }

    boolean enlist(UUID commander, UUID member) {
        if (disengaged || leader != null && !leader.equals(commander) || defenders.size() >= CAPACITY) return false;
        leader = commander;
        return defenders.add(member);
    }

    /** Unobserved contact consumes actual active time and changes the mission, never the health of a chunk-owned body. */
    boolean advanceUnobserved(MilitaryCampaignData.Operation op) {
        if (leader == null || defenders.isEmpty() || disengaged || op.phase != MilitaryCampaignData.Phase.ADVANCE) return false;
        remoteTicks += 20;
        if (remoteTicks >= 200) {
            // The same six front positions used by the physical command. Reserves have not reached the line.
            if (!regrouping && Math.min(defenders.size(), INFECTED_FRONTAGE) + 1 >= soldiers(op)) {
                op.phase = MilitaryCampaignData.Phase.RETURN;
                op.result = "INFECTED_COUNTERATTACK";
            }
            disengaged = true;
        }
        return true;
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        if (leader != null) tag.putUUID("leader", leader);
        tag.put("reserves", ids(reserves));
        tag.put("defenders", ids(defenders));
        tag.putInt("frontage", frontage);
        tag.putInt("remoteTicks", remoteTicks);
        tag.putBoolean("regrouping", regrouping);
        tag.putBoolean("disengaged", disengaged);
        return tag;
    }

    void load(CompoundTag tag, MilitaryCampaignData.Operation op, Set<UUID> assigned) {
        frontage = Math.clamp(tag.getInt("frontage"), 0, 8);
        remoteTicks = Math.clamp(tag.getInt("remoteTicks"), 0, 200);
        regrouping = tag.getBoolean("regrouping");
        disengaged = tag.getBoolean("disengaged");
        if (tag.hasUUID("leader")) leader = tag.getUUID("leader");
        for (var id : readIds(tag, "reserves")) {
            if (op.members.size() + reserves.size() >= CAPACITY) break;
            if (assigned.add(id)) reserves.add(id);
        }
        if (leader != null) defenders.addAll(readIds(tag, "defenders"));
    }

    private static ListTag ids(Set<UUID> ids) {
        var list = new ListTag();
        for (var id : ids) list.add(NbtUtils.createUUID(id));
        return list;
    }

    private static Set<UUID> readIds(CompoundTag tag, String name) {
        var ids = new LinkedHashSet<UUID>();
        for (var value : tag.getList(name, Tag.TAG_INT_ARRAY)) {
            if (value instanceof IntArrayTag uuid && uuid.size() == 4) ids.add(NbtUtils.loadUUID(uuid));
            if (ids.size() >= CAPACITY) break;
        }
        return ids;
    }
}
