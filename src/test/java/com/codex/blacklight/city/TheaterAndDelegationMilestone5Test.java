package com.codex.blacklight.city;

import com.codex.blacklight.network.TheaterView;
import com.codex.blacklight.swarm.SwarmDelegation;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class TheaterAndDelegationMilestone5Test {
    @Test
    void theaterStrategyPrioritizesCorrectlyAndBlocksOffensivesUnderAmmoOrRationShortage() {
        var healthyBw = TheaterStrategyPlanner.assess(new TheaterStrategyPlanner.Input(
                true, 8, 8, 240, 12, 8, 0, 0, 4, false, false, FutianDistricts.Role.CIVIC));
        assertEquals(TheaterStrategyPlanner.SupplyState.HEALTHY, healthyBw.supply());
        assertTrue(healthyBw.allowOffensive());
        assertEquals(TheaterStrategyPlanner.Priority.REINFORCE_DISTRICT, healthyBw.priority());

        var starved = TheaterStrategyPlanner.assess(new TheaterStrategyPlanner.Input(
                true, 8, 8, 240, 10, 0, 140, 3, 2, true, false, FutianDistricts.Role.LOGISTICS));
        assertEquals(TheaterStrategyPlanner.SupplyState.LOW_RATIONS, starved.supply());
        assertFalse(starved.allowOffensive());
        assertEquals(TheaterStrategyPlanner.Priority.ESCORT_CONVOY, starved.priority());

        var outOfAmmo = TheaterStrategyPlanner.assess(new TheaterStrategyPlanner.Input(
                false, 8, 2, 0, 0, 8, 0, 0, 5, false, true, FutianDistricts.Role.MILITARY_BASE));
        assertEquals(TheaterStrategyPlanner.SupplyState.LOW_AMMO, outOfAmmo.supply());
        assertFalse(outOfAmmo.allowOffensive());
        assertEquals(TheaterStrategyPlanner.Priority.DEFEND_BASE, outOfAmmo.priority());

        assertTrue(TheaterStrategyPlanner.canLaunchCounterattack(false, 4, 4, 8, 0, 12));
        assertFalse(TheaterStrategyPlanner.canLaunchCounterattack(false, 4, 1, 8, 0, 12));
        assertFalse(TheaterStrategyPlanner.canLaunchCounterattack(true, 4, 4, 8, 130, 12));
    }

    @Test
    void officerCareerLedgerPersistsAcrossReloadWithoutAlteringTheaterConservation() {
        var army = new TheaterArmy(false);
        var postId = UUID.randomUUID();
        var front = army.register(postId, new BlockPos(670, 64, 820));
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        assertTrue(army.appoint(front.leaf, TheaterArmy.Grade.BATTALION, first));
        assertTrue(army.career.record(first, 100L, OfficerCareerLedger.Kind.APPOINTED, 3, front.leaf, new BlockPos(670, 64, 820), null, ""));
        assertTrue(army.career.record(first, 400L, OfficerCareerLedger.Kind.BATTLE, 3, front.leaf, new BlockPos(670, 64, 820), null, "contact:5"));
        assertFalse(army.career.record(first, 500L, OfficerCareerLedger.Kind.BATTLE, 3, front.leaf, new BlockPos(670, 64, 820), null, "throttled"));
        assertEquals(2, army.career.history(first).size(), "Consecutive battle entries within 2400t must throttle");
        army.career.record(first, 3000L, OfficerCareerLedger.Kind.KIA, 3, front.leaf, new BlockPos(680, 64, 830), null, "");
        army.lostOfficer(first);
        assertTrue(army.appoint(front.leaf, TheaterArmy.Grade.BATTALION, second));
        army.career.record(second, 3100L, OfficerCareerLedger.Kind.APPOINTED, 3, front.leaf, new BlockPos(670, 64, 820), first, "");
        army.career.record(first, 3100L, OfficerCareerLedger.Kind.REPLACED, 3, front.leaf, new BlockPos(670, 64, 820), second, "");

        var reloaded = TheaterArmy.load(army.save());
        assertEquals(army.establishment, reloaded.living() + reloaded.fallen);
        assertEquals(4, reloaded.career.history(first).size());
        assertEquals(1, reloaded.career.search(first.toString().substring(0, 6)).size());
        assertEquals(first, reloaded.career.search("#" + first.toString().substring(0, 8)).getFirst());
        assertFalse(reloaded.career.summaryLines(first, 4).isEmpty());
    }

    @Test
    void theaterViewPersonRoundTripsCareerHistorySymmetrically() {
        var person = new TheaterView.Person(
                UUID.randomUUID(), "major", "officer", 3, true, 20, 20, 30, 90, "hold",
                new BlockPos(670, 64, 820), 12, UUID.randomUUID(),
                List.of("APPOINTED G3 @670,820", "BATTLE G3 @670,820 contact:4"));
        var station = new TheaterView.Station(UUID.randomUUID(), "army", List.of(person), false, null, List.of(), null, null, false, -1L, -1, -1L);
        var view = new TheaterView(List.of(), com.codex.blacklight.network.CensusAtlas.EMPTY, List.of(), List.of(),
                TheaterView.Relief.NONE, List.of(), List.of(station), List.of());
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            view.write(buf);
            var decoded = TheaterView.read(buf);
            assertEquals(person, decoded.stations().getFirst().people().getFirst());
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }

    @Test
    void swarmDelegationEnforcesJunctionSlotsLeashCoreReserveFloorAndBreachThrottling() {
        var anchor = new BlockPos(670, 64, 820);
        var n = SwarmDelegation.junctionGuardSlot(anchor, 0, 18);
        var e = SwarmDelegation.junctionGuardSlot(anchor, 1, 18);
        var s = SwarmDelegation.junctionGuardSlot(anchor, 2, 18);
        var w = SwarmDelegation.junctionGuardSlot(anchor, 3, 18);
        assertTrue(n.getZ() < anchor.getZ() && e.getX() > anchor.getX() && s.getZ() > anchor.getZ() && w.getX() < anchor.getX());

        assertFalse(SwarmDelegation.exceedsLeash(anchor, anchor.offset(10, 0, 0), anchor.offset(16, 0, 0), 18));
        assertTrue(SwarmDelegation.exceedsLeash(anchor, anchor.offset(24, 0, 0), anchor.offset(10, 0, 0), 18));
        assertTrue(SwarmDelegation.exceedsLeash(anchor, anchor.offset(6, 0, 0), anchor.offset(0, 0, 26), 18));

        // Never violate BuildingOccupation.growthReserve floor
        assertEquals(0, SwarmDelegation.availableCoreSurplus(20, 20, 12));
        assertEquals(0, SwarmDelegation.availableCoreSurplus(30, 20, 12));
        assertEquals(1, SwarmDelegation.availableCoreSurplus(32, 20, 12));
        assertEquals(3, SwarmDelegation.availableCoreSurplus(60, 20, 12));

        // Breach alert triggers only on real collapse/injury under attack and respects cooldown
        assertFalse(SwarmDelegation.shouldAlertBreach(0.30F, 1, 6, false, 1000L, -1L));
        assertFalse(SwarmDelegation.shouldAlertBreach(0.80F, 6, 6, true, 1000L, -1L));
        assertTrue(SwarmDelegation.shouldAlertBreach(0.40F, 5, 6, true, 1000L, -1L));
        assertTrue(SwarmDelegation.shouldAlertBreach(0.90F, 2, 6, true, 1000L, -1L));
        assertFalse(SwarmDelegation.shouldAlertBreach(0.30F, 1, 6, true, 1200L, 1000L));
        assertTrue(SwarmDelegation.shouldAlertBreach(0.30F, 1, 6, true, 1500L, 1000L));

        // Delegation NBT helper round-trip & clear
        var tag = new CompoundTag();
        tag.putBoolean("Delegated", true);
        tag.putLong("DelegationAnchor", anchor.asLong());
        tag.putString("Stance", "delegate");
        assertTrue(SwarmDelegation.isDelegated(tag));
        assertEquals(anchor, SwarmDelegation.anchor(tag));
        SwarmDelegation.clear(tag);
        assertFalse(SwarmDelegation.isDelegated(tag));
        assertFalse(tag.contains("Stance"));
    }

    @Test
    void theaterViewPostRoundTripsStrategyAndSupplyStateSymmetrically() {
        var post = new TheaterView.Post(
                UUID.randomUUID(), true, 12, 512, 128, 32, 4, 8,
                3, "AUTO", List.of(0, 1, 2, 3), 2, 240, 2048, 4, 0, 1, 1,
                16, 2, 6, true, new BlockPos(670, 64, 820), 2, false,
                "ESCORT_CONVOY", "LOW_RATIONS");
        var normalized = new TheaterView.Post(
                UUID.randomUUID(), false, 0, -1, -1, 0, -1, 0,
                0, "AUTO", List.of(), 0, 0, 512, 0, 0, 0, 0,
                -1, 0, 0, false, null, 0, false, "CORRUPTED_OVER_24_CHARACTER_STRATEGY_VALUE", "UNKNOWN_SUPPLY_TAG_OVER_24_CHARS");
        assertEquals("DEFEND_BASE", normalized.strategy());
        assertEquals("HEALTHY", normalized.supplyState());
        assertEquals("DEFEND_BASE", TheaterStrategyPlanner.normalizePriority(""));
        assertEquals("HEALTHY", TheaterStrategyPlanner.normalizeSupply(null));

        var view = new TheaterView(List.of(post, normalized), com.codex.blacklight.network.CensusAtlas.EMPTY,
                List.of(), List.of(), TheaterView.Relief.NONE);
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            view.write(buf);
            var decoded = TheaterView.read(buf);
            assertEquals(2, decoded.posts().size());
            assertEquals("ESCORT_CONVOY", decoded.posts().get(0).strategy());
            assertEquals("LOW_RATIONS", decoded.posts().get(0).supplyState());
            assertEquals("DEFEND_BASE", decoded.posts().get(1).strategy());
            assertEquals("HEALTHY", decoded.posts().get(1).supplyState());
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }
}
