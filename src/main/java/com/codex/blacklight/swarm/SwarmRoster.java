package com.codex.blacklight.swarm;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** World-wide membership. Unloading a member or crossing dimensions keeps its slot. */
public final class SwarmRoster extends SavedData {
    public static final int EVOLVED_HOST_COST = 3;
    public static final int MAX_COMMAND_POINTS = 24 * EVOLVED_HOST_COST;
    private final Map<UUID,UUID> owners = new HashMap<>();
    private final Map<UUID,Set<UUID>> byOwner = new HashMap<>();
    private final Map<UUID,Integer> formationSlots = new HashMap<>();
    private final Map<UUID,Integer> costs = new HashMap<>();

    public static SwarmRoster get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                new Factory<>(SwarmRoster::new, SwarmRoster::load), "blacklight_swarm_roster");
    }

    public UUID owner(UUID unit) { return owners.get(unit); }
    public int count(UUID owner) { return byOwner.getOrDefault(owner, Set.of()).size(); }
    public Set<UUID> members(UUID owner) { return Set.copyOf(byOwner.getOrDefault(owner, Set.of())); }

    public int usedPoints(UUID owner) {
        int points = 0;
        for (var unit : byOwner.getOrDefault(owner, Set.of())) points += costs.get(unit);
        return points;
    }

    void reconcileCost(UUID unit, int cost) {
        if (costs.containsKey(unit) && costs.get(unit) != cost) {
            costs.put(unit, cost);
            setDirty();
        }
    }

    int formationSlot(UUID unit) {
        Integer assigned = formationSlots.get(unit);
        if (assigned != null) return assigned;
        var siblings = byOwner.get(owners.get(unit));
        if (siblings == null) return -1;
        var occupied = new BitSet(SwarmHierarchy.CAPACITY);
        for (var sibling : siblings) {
            var slot = formationSlots.get(sibling);
            if (slot != null) occupied.set(slot);
        }
        int slot = occupied.nextClearBit(0);
        if (slot >= SwarmHierarchy.CAPACITY) return -1;
        formationSlots.put(unit, slot);
        setDirty();
        return slot;
    }

    public boolean claim(UUID unit, UUID owner, int capacity) {
        return claim(unit, owner, capacity, 1);
    }

    public boolean claim(UUID unit, UUID owner, int capacity, int cost) {
        if (owners.containsKey(unit) || cost < 1 || cost > EVOLVED_HOST_COST || usedPoints(owner) + cost > capacity) return false;
        add(unit, owner, cost);
        setDirty();
        return true;
    }

    private void add(UUID unit, UUID owner, int cost) {
        owners.put(unit,owner);
        costs.put(unit, cost);
        byOwner.computeIfAbsent(owner, ignored -> new HashSet<>()).add(unit);
    }

    public void release(UUID unit) {
        UUID owner = owners.remove(unit);
        if(owner == null) return;
        formationSlots.remove(unit);
        costs.remove(unit);
        var members = byOwner.get(owner);
        members.remove(unit);
        if(members.isEmpty()) byOwner.remove(owner);
        setDirty();
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        owners.forEach((id,owner) -> {
            var entry = new CompoundTag();
            entry.putUUID("Unit",id);
            entry.putUUID("Owner",owner);
            entry.putInt("Cost", costs.get(id));
            var slot = formationSlots.get(id);
            if (slot != null) entry.putInt("FormationSlot", slot);
            list.add(entry);
        });
        tag.put("Members",list);
        return tag;
    }

    static SwarmRoster load(CompoundTag tag, HolderLookup.Provider registries) {
        var roster = new SwarmRoster();
        var legacyCosts = new HashSet<UUID>();
        var members = tag.getList("Members", Tag.TAG_COMPOUND);
        for(int i=0;i<members.size();i++){
            var entry=members.getCompound(i);
            if(entry.hasUUID("Unit") && entry.hasUUID("Owner") && !roster.owners.containsKey(entry.getUUID("Unit")))
            {
                UUID id = entry.getUUID("Unit");
                // Old direct members have no saved species. Reserve the largest cost until the mob loads.
                int cost = entry.contains("Cost", Tag.TAG_INT) ? Math.clamp(entry.getInt("Cost"), 1, EVOLVED_HOST_COST) : EVOLVED_HOST_COST;
                if (!entry.contains("Cost", Tag.TAG_INT)) legacyCosts.add(id);
                roster.add(id,entry.getUUID("Owner"), cost);
                int slot = entry.getInt("FormationSlot");
                if (entry.contains("FormationSlot", Tag.TAG_INT) && slot >= 0 && slot < SwarmHierarchy.CAPACITY)
                    roster.formationSlots.put(id, slot);
            }
        }
        // Older saves contain both ownership links and no formation coordinates.
        // Migrate unloaded members too, independent of chunk arrival or tag order.
        roster.byOwner.forEach((commander, unitIds) -> {
            if (!roster.owners.containsKey(commander)) return;
            // Saves predating explicit costs could only contain ordinary infected under a commander.
            for (var id : unitIds) if (legacyCosts.contains(id)) roster.costs.put(id, 1);
            var seen = new BitSet(SwarmHierarchy.CAPACITY);
            var ordered = unitIds.stream().sorted().toList();
            for (var id : ordered) {
                var slot = roster.formationSlots.get(id);
                if (slot == null) continue;
                if (seen.get(slot)) roster.formationSlots.remove(id);
                else seen.set(slot);
            }
            for (var id : ordered) roster.formationSlot(id);
        });
        return roster;
    }
}
