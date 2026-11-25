package com.codex.blacklight.swarm;

import java.util.Set;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class SwarmRosterTest {
    @Test void pointsAreChargedOnceAndRefundedAtOriginalCostAcrossReload() {
        var owner = UUID.randomUUID();
        var hunter = UUID.randomUUID();
        var host = UUID.randomUUID();
        var roster = new SwarmRoster();
        assertTrue(roster.claim(hunter, owner, 5, 2));
        assertFalse(roster.claim(host, owner, 4, 3));
        assertTrue(roster.claim(host, owner, 5, 3));
        var restored = SwarmRoster.load(roster.save(new CompoundTag(), RegistryAccess.EMPTY), RegistryAccess.EMPTY);
        assertEquals(2, restored.count(owner));
        assertEquals(5, restored.usedPoints(owner));
        assertFalse(restored.claim(UUID.randomUUID(), owner, 5));
        restored.release(host);
        assertEquals(2, restored.usedPoints(owner));
        assertTrue(restored.claim(UUID.randomUUID(), owner, 5, 3));
    }

    @Test void legacyUnloadedMemberReservesPointsUntilItsSpeciesIsKnown() {
        var unit = UUID.randomUUID();
        var owner = UUID.randomUUID();
        var roster = new SwarmRoster();
        assertTrue(roster.claim(unit, owner, 3));
        var old = roster.save(new CompoundTag(), RegistryAccess.EMPTY);
        old.getList("Members", 10).getCompound(0).remove("Cost");
        var restored = SwarmRoster.load(old, RegistryAccess.EMPTY);
        assertEquals(3, restored.usedPoints(owner));
        restored.reconcileCost(unit, 1);
        assertEquals(1, restored.usedPoints(owner));
        assertEquals(owner, restored.owner(unit));
    }

    @Test void mixedCompanyRetainsTwoPointSpinesAndMigratesLegacyCommonOnReload() {
        var roster = new SwarmRoster();
        var player = UUID.randomUUID();
        var host = UUID.randomUUID();
        var spine = UUID.randomUUID();
        var common = UUID.randomUUID();
        assertTrue(roster.claim(host, player, 3, 3));
        assertTrue(roster.claim(spine, host, 3, 2));
        assertTrue(roster.claim(common, host, 3, 1));
        var saved = roster.save(new CompoundTag(), RegistryAccess.EMPTY);
        for (var entry : saved.getList("Members", 10))
            if (entry instanceof CompoundTag tag && tag.getUUID("Unit").equals(common)) tag.remove("Cost");
        var loaded = SwarmRoster.load(saved, RegistryAccess.EMPTY);
        assertEquals(3, loaded.usedPoints(host));
        assertFalse(loaded.claim(UUID.randomUUID(), host, 4, 2));
        loaded.release(spine);
        assertEquals(1, loaded.usedPoints(host));
        assertEquals(3, loaded.usedPoints(player));
    }
    @Test void olderFormationsKeepDistinctSlotsAcrossRejoinsAndRefillTheirGaps() {
        var owner = UUID.randomUUID();
        var leader = UUID.randomUUID();
        var oldRoster = new SwarmRoster();
        assertTrue(oldRoster.claim(leader, owner, 24));
        var ids = new UUID[48];
        for (int i = 0; i < ids.length; i++) {
            // Swapping the two halves gives every ID the same Java hash code.
            ids[i] = new UUID(i + 1, i + 1);
            assertTrue(oldRoster.claim(ids[i], leader, 48));
        }
        var migrated = SwarmRoster.load(oldRoster.save(new CompoundTag(), RegistryAccess.EMPTY), RegistryAccess.EMPTY);
        var slots = new java.util.HashSet<Integer>();
        for (var id : ids) assertTrue(slots.add(migrated.formationSlot(id)));
        assertEquals(48, slots.size());
        assertTrue(slots.stream().allMatch(slot -> slot >= 0 && slot < 48));

        int vacancy = migrated.formationSlot(ids[23]);
        migrated.release(ids[23]);
        var afterReload = SwarmRoster.load(migrated.save(new CompoundTag(), RegistryAccess.EMPTY), RegistryAccess.EMPTY);
        for (var id : ids)
            if (!id.equals(ids[23])) assertEquals(migrated.formationSlot(id), afterReload.formationSlot(id));
        var replacement = UUID.randomUUID();
        assertTrue(afterReload.claim(replacement, leader, 48));
        assertEquals(vacancy, afterReload.formationSlot(replacement));
    }

    @Test void savedMembershipKeepsAnAbsentUnitReservedUntilRelease() {
        var roster = new SwarmRoster();
        UUID owner=UUID.randomUUID(), other=UUID.randomUUID(), unit=UUID.randomUUID(), spare=UUID.randomUUID();
        assertTrue(roster.claim(unit, owner, 1));
        var saved=SwarmRoster.load(roster.save(new CompoundTag(), RegistryAccess.EMPTY),RegistryAccess.EMPTY);
        assertEquals(owner,saved.owner(unit));
        assertEquals(Set.of(unit),saved.members(owner));
        assertFalse(saved.claim(unit,other,1));
        assertFalse(saved.claim(spare,owner,1));
        saved.release(unit);
        assertTrue(saved.claim(spare,owner,1));
        assertTrue(saved.claim(unit,other,1));
    }
}
