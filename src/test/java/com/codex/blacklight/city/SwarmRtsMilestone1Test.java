package com.codex.blacklight.city;

import com.codex.blacklight.network.MindWeb;
import com.codex.blacklight.network.WingRoll;
import com.codex.blacklight.swarm.SwarmController;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class SwarmRtsMilestone1Test {

    @Test void nineSpecialistPoolPreservesTotalsAndLegacySixKindCompatibility() {
        var army = new StrategicHorde();
        army.ready = 1_000_000;
        army.brood.born(army.ready);
        assertEquals(9, HordeBrood.COUNT);
        assertEquals(62_500, Arrays.stream(army.brood.ready).sum());
        assertEquals(3906, army.brood.count(HordeBrood.Kind.ARBITER));
        for (var kind : HordeBrood.Kind.values()) {
            assertTrue(army.brood.count(kind) > 0, "Expected nonzero specialist count for " + kind);
        }

        // Select custom mix including all three newly added specialists (RECLAIMER, RELAY, SEER).
        var target = UUID.randomUUID();
        var wing = army.send(target, 20, 100);
        assertNotNull(wing);
        int[] nineMix = {1, 1, 1, 1, 1, 1, 2, 1, 1}; // sum = 10 specialists + 10 common = 20
        assertTrue(army.selectComposition(wing, nineMix, 10));
        assertEquals(2, wing.brood.march[HordeBrood.Kind.RECLAIMER.ordinal()]);
        assertEquals(1, wing.brood.march[HordeBrood.Kind.RELAY.ordinal()]);
        assertEquals(1, wing.brood.march[HordeBrood.Kind.SEER.ordinal()]);
        assertTrue(wing.brood.coordinated());

        // Verify legacy 6-kind NBT WingRoll expands safely to 9 kinds without throwing.
        var legacyTag = new CompoundTag();
        legacyTag.putUUID("id", target);
        legacyTag.putString("order", "march");
        legacyTag.putInt("ranks", 8);
        legacyTag.putInt("lost", 1);
        legacyTag.putIntArray("types", new int[]{1, 0, 2, 0, 0, 1});
        legacyTag.putIntArray("fallen", new int[]{0, 0, 0, 0, 0, 1});
        var upgraded = WingRoll.load(legacyTag);
        assertEquals(9, upgraded.types().size());
        assertEquals(9, upgraded.fallen().size());
        assertEquals(1, upgraded.fallen().get(5));
        assertEquals(0, upgraded.types().get(6));

        // Verify MindWeb codec round-trips 18-int (9 current + 9 lost) specialist summary + 9-kind WingRoll.
        var special18 = List.of(10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0, 1, 0, 0, 1, 0, 0, 0);
        var strength = new MindWeb.Strength(20, false, 5, 1, 0, 500, 20, 4, 1, special18);
        var web = new MindWeb(List.of(), List.of(), strength, List.of(wing.roll(false, false)));
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            web.write(buf);
            var decoded = MindWeb.read(buf);
            assertEquals(web, decoded);
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }

    @Test void formationLineSpreadsUnitsEvenlyAlongFront() {
        var start = new BlockPos(10, 64, 20);
        var end = new BlockPos(22, 64, 20);
        var slots = SwarmController.formationLine(start, end, 5);
        assertEquals(5, slots.size());
        assertEquals(new BlockPos(10, 64, 20), slots.get(0));
        assertEquals(new BlockPos(13, 64, 20), slots.get(1));
        assertEquals(new BlockPos(16, 64, 20), slots.get(2));
        assertEquals(new BlockPos(19, 64, 20), slots.get(3));
        assertEquals(new BlockPos(22, 64, 20), slots.get(4));

        assertEquals(List.of(start), SwarmController.formationLine(start, end, 1));
        assertTrue(SwarmController.formationLine(start, end, 0).isEmpty());
    }

    @Test void waypointQueueEnforcesMaxFourDeduplicatesTailAndPollsFifo() {
        var tag = new CompoundTag();
        var a = new BlockPos(1, 64, 1);
        var b = new BlockPos(5, 64, 1);
        var c = new BlockPos(5, 64, 6);
        var d = new BlockPos(1, 64, 6);
        var e = new BlockPos(9, 64, 9);

        assertTrue(SwarmController.enqueueWaypoint(tag, a));
        assertFalse(SwarmController.enqueueWaypoint(tag, a), "Consecutive duplicate tail should be ignored");
        assertTrue(SwarmController.enqueueWaypoint(tag, b));
        assertTrue(SwarmController.enqueueWaypoint(tag, c));
        assertTrue(SwarmController.enqueueWaypoint(tag, d));
        assertFalse(SwarmController.enqueueWaypoint(tag, e), "Queue must cap at MAX_WAYPOINTS (4)");

        assertEquals(a, SwarmController.pollWaypoint(tag));
        assertEquals(b, SwarmController.pollWaypoint(tag));
        assertEquals(c, SwarmController.pollWaypoint(tag));
        assertEquals(d, SwarmController.pollWaypoint(tag));
        assertNull(SwarmController.pollWaypoint(tag));
        assertFalse(tag.contains("Waypoints"));
    }
}
