package com.codex.blacklight.swarm;

import com.codex.blacklight.client.FieldContextHintHud;
import com.codex.blacklight.client.SwarmWheelScreen;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SwarmPhase1ControlTest {
    @Test
    void radialWheelSectorMapsTwelveOClockAndClockwiseAngles() {
        // 12 o'clock (dx=0, dy=-80) => slot 0
        assertEquals(0, SwarmWheelScreen.sector(0, -80, 40F, 130F, 7));
        // Inside deadzone => -1
        assertEquals(-1, SwarmWheelScreen.sector(10, 10, 40F, 130F, 7));
        // Outside outer rim => -1
        assertEquals(-1, SwarmWheelScreen.sector(0, -160, 40F, 130F, 7));
        // 6 o'clock on 6-slot officer wheel => slot 3
        assertEquals(3, SwarmWheelScreen.sector(0, 80, 40F, 130F, 6));
        // 3 o'clock on 4-slot wheel => slot 1; 9 o'clock => slot 3
        assertEquals(1, SwarmWheelScreen.sector(80, 0, 40F, 130F, 4));
        assertEquals(3, SwarmWheelScreen.sector(-80, 0, 40F, 130F, 4));

        // R5: Radial label layout guarantees adjacent sector labels never touch across compact (320x180) and desktop (640x360) viewports
        for (float outer : new float[]{57.6F, 72.0F, 115.2F, 126.0F}) {
            for (int count : new int[]{SwarmWheelScreen.SWARM_SLOTS.size(), SwarmWheelScreen.OFFICER_SLOTS.size()}) {
                var layout = SwarmWheelScreen.labelLayout(outer, count);
                float maxRenderedWidth = layout.maxFontWidth() * layout.textScale();
                assertTrue(maxRenderedWidth <= layout.chordPx() - 4.5F,
                        "Rendered label width " + maxRenderedWidth + " must leave >=4.5px gap inside chord " + layout.chordPx()
                                + " (outer=" + outer + ", count=" + count + ")");
                assertTrue(layout.textScale() >= 0.72F && layout.textScale() <= 1.0F);
            }
        }
    }

    @Test
    void multiRankFormationPlacesFrontVanguardAheadOfRearCommanders() {
        var start = new BlockPos(0, 64, 0);
        var end = new BlockPos(6, 64, 0); // width = 6 => maxCols = 4, 10 units => 3 rows
        var specs = List.of(
                new SwarmFormationPlanner.UnitSpec(101, SwarmFormationPlanner.RANK_REAR),
                new SwarmFormationPlanner.UnitSpec(102, SwarmFormationPlanner.RANK_REAR),
                new SwarmFormationPlanner.UnitSpec(201, SwarmFormationPlanner.RANK_MID),
                new SwarmFormationPlanner.UnitSpec(202, SwarmFormationPlanner.RANK_MID),
                new SwarmFormationPlanner.UnitSpec(1, SwarmFormationPlanner.RANK_FRONT),
                new SwarmFormationPlanner.UnitSpec(2, SwarmFormationPlanner.RANK_FRONT),
                new SwarmFormationPlanner.UnitSpec(3, SwarmFormationPlanner.RANK_FRONT),
                new SwarmFormationPlanner.UnitSpec(4, SwarmFormationPlanner.RANK_FRONT),
                new SwarmFormationPlanner.UnitSpec(5, SwarmFormationPlanner.RANK_FRONT),
                new SwarmFormationPlanner.UnitSpec(6, SwarmFormationPlanner.RANK_FRONT)
        );
        var slots = SwarmFormationPlanner.previewSlots(start, end, specs.size());
        assertEquals(10, slots.size());
        assertTrue(slots.getLast().totalRows() >= 2 && slots.getLast().totalRows() <= 4);

        var assigned = SwarmFormationPlanner.assignRanks(start, end, specs);
        assertEquals(10, assigned.size());
        // With start=(0,0) -> end=(6,0), backZ = -1, so row 0 has z=0 and rear rows have z < 0.
        assertEquals(0, assigned.get(1).getZ());
        assertEquals(0, assigned.get(2).getZ());
        assertTrue(assigned.get(101).getZ() < assigned.get(1).getZ(),
                "Rear commander should be positioned behind front vanguard row");
        assertTrue(assigned.get(102).getZ() < assigned.get(2).getZ(),
                "Rear commander should be positioned behind front vanguard row");
    }

    @Test
    void alphaSynergyScoresAntiInterruptAndAlphaMarkAbovePlainTarget() {
        double plain = SwarmAlphaSynergy.computeThreatScore(false, false, false, false, 8.0);
        double alpha = SwarmAlphaSynergy.computeThreatScore(true, false, false, false, 8.0);
        double rpg = SwarmAlphaSynergy.computeThreatScore(false, false, true, false, 10.0);
        double both = SwarmAlphaSynergy.computeThreatScore(true, true, true, true, 5.0);
        assertTrue(alpha > plain + 40.0);
        assertTrue(rpg > alpha);
        assertTrue(both > rpg + 70.0);

        UUID owner = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        SwarmAlphaSynergy.recordAlphaMark(owner, target, 1000L);
        assertEquals(target, SwarmAlphaSynergy.activeAlphaMark(owner, 1079L));
        assertNull(SwarmAlphaSynergy.activeAlphaMark(owner, 1081L));
    }

    @Test
    void contextHintResolverOnlyShowsMatchingOfficerOrSupplyHints() {
        assertEquals("hud.blacklight.hint_staff_bench",
                FieldContextHintHud.resolveHintKey(true, false, true, false, true, false, false));
        assertEquals("hud.blacklight.hint_release_bench",
                FieldContextHintHud.resolveHintKey(true, true, false, false, false, true, false));
        assertEquals("hud.blacklight.hint_stake_defense",
                FieldContextHintHud.resolveHintKey(true, false, false, true, false, false, false));
        assertEquals("hud.blacklight.hint_survey_supply",
                FieldContextHintHud.resolveHintKey(false, false, true, false, false, false, true));
        assertNull(FieldContextHintHud.resolveHintKey(false, false, false, true, false, false, false));
    }

    @Test
    void p1_07_hordeReroutePayloadRoundTripsSourceWingAndDestination() {
        var sourceWing = UUID.randomUUID();
        var destination = UUID.randomUUID();
        var payload = new com.codex.blacklight.network.SwarmCampaignRequestPayload(
                com.codex.blacklight.network.SwarmCampaignRequestPayload.Action.HORDE_REROUTE,
                1, destination, null, sourceWing);
        var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        com.codex.blacklight.network.SwarmCampaignRequestPayload.STREAM_CODEC.encode(buf, payload);
        var decoded = com.codex.blacklight.network.SwarmCampaignRequestPayload.STREAM_CODEC.decode(buf);
        assertEquals(com.codex.blacklight.network.SwarmCampaignRequestPayload.Action.HORDE_REROUTE, decoded.action());
        assertEquals(destination, decoded.operation());
        assertEquals(sourceWing, decoded.receiver());
    }

    @Test
    void p2_10_formationPreviewMatchesActualWorldSlotsAcrossScale() {
        var start = new BlockPos(100, 64, 200);
        var end = new BlockPos(112, 68, 200);
        var preview = SwarmFormationPlanner.previewSnappedSlots(null, start, end, 9);
        var specs = new java.util.ArrayList<SwarmFormationPlanner.UnitSpec>();
        for (int i = 1; i <= 9; i++) specs.add(new SwarmFormationPlanner.UnitSpec(i, SwarmFormationPlanner.RANK_FRONT));
        var assigned = SwarmFormationPlanner.assignRanks(start, end, specs);
        assertEquals(preview.size(), assigned.size());
        for (int i = 0; i < preview.size(); i++) {
            assertEquals(preview.get(i).pos(), assigned.get(i + 1),
                    "Ghost preview slot #" + i + " must match exact world landing BlockPos");
        }

        // Coalesced AggregateFormation expansion + anchored exclusion must match server handleFormation!
        var members = List.of(
                new com.codex.blacklight.network.SwarmStatePayload.Member(10, 1, "follow", null, -1, "off", false, null, -1, 10, false),
                new com.codex.blacklight.network.SwarmStatePayload.Member(11, 1, "follow", null, -1, "off", false, null, -1, 10, false),
                new com.codex.blacklight.network.SwarmStatePayload.Member(12, 1, "follow", null, -1, "off", false, null, -1, 10, false),
                new com.codex.blacklight.network.SwarmStatePayload.Member(13, 1, "follow", null, -1, "off", false, null, -1, 10, false),
                new com.codex.blacklight.network.SwarmStatePayload.Member(14, 1, "follow", null, -1, "off", false, null, -1, 10, false),
                new com.codex.blacklight.network.SwarmStatePayload.Member(15, 1, "follow", null, -1, "off", false, null, -1, 10, false),
                new com.codex.blacklight.network.SwarmStatePayload.Member(99, 1, "hold", null, -1, "off", false, null, -1, -1, true)
        );
        // Selecting ONLY 1 coalesced member (#10) + 1 anchored hive (#99) -> 6 mobile participants (all 6 coalesced, 0 anchored)
        var participants = com.codex.blacklight.client.SwarmCommandScreen.resolveFormationParticipants(
                members, m -> m.entityId() == 10 || m.entityId() == 99);
        assertEquals(6, participants.size(), "Preview must expand single selected coalesced unit to all 6 linked members and drop anchored units");
        assertTrue(participants.stream().noneMatch(m -> m.entityId() == 99));
        // Selecting ONLY an anchored unit -> 0 participants
        assertEquals(0, com.codex.blacklight.client.SwarmCommandScreen.resolveFormationParticipants(
                members, m -> m.entityId() == 99).size());
    }

    @Test
    void p2_11_heldAKeySuppressesRepeatsWhilePreservingCtrlAAndAltA() {
        // First press of plain A arms attack_move
        var press1 = com.codex.blacklight.client.SwarmCommandScreen.resolveKeyPressA("", false, false, false, false);
        assertEquals("attack_move", press1.armed());
        assertTrue(press1.attackMoveKeyDown());
        // Repeated keyPressed while physically held MUST NOT disarm
        var repeat1 = com.codex.blacklight.client.SwarmCommandScreen.resolveKeyPressA(press1.armed(), press1.attackMoveKeyDown(), false, false, false);
        assertEquals("attack_move", repeat1.armed());
        assertTrue(repeat1.attackMoveKeyDown());
        var repeat2 = com.codex.blacklight.client.SwarmCommandScreen.resolveKeyPressA(repeat1.armed(), repeat1.attackMoveKeyDown(), false, false, false);
        assertEquals("attack_move", repeat2.armed());
        // After keyReleased (alreadyDown=false), next press cleanly disarms
        var press2 = com.codex.blacklight.client.SwarmCommandScreen.resolveKeyPressA(repeat2.armed(), false, false, false, false);
        assertEquals("", press2.armed());
        assertTrue(press2.attackMoveKeyDown());
        // Ctrl+A selects all, clears armed, and marks A held so releasing Ctrl before A does NOT arm attack_move on OS repeat!
        var ctrlA = com.codex.blacklight.client.SwarmCommandScreen.resolveKeyPressA("attack_move", false, true, false, false);
        assertTrue(ctrlA.selectAll());
        assertEquals("", ctrlA.armed());
        assertTrue(ctrlA.attackMoveKeyDown(), "Ctrl+A must record A physically held");
        var afterCtrlReleasedRepeat = com.codex.blacklight.client.SwarmCommandScreen.resolveKeyPressA(
                ctrlA.armed(), ctrlA.attackMoveKeyDown(), false, false, false);
        assertEquals("", afterCtrlReleasedRepeat.armed(), "Releasing Ctrl while still holding A must NOT arm attack_move");
        assertTrue(afterCtrlReleasedRepeat.attackMoveKeyDown());
        // Alt+A triggers camera pan and marks A held so releasing Alt before A does NOT toggle armed on OS repeat!
        var altA = com.codex.blacklight.client.SwarmCommandScreen.resolveKeyPressA("attack_move", false, false, true, false);
        assertTrue(altA.altPan());
        assertEquals("attack_move", altA.armed());
        assertTrue(altA.attackMoveKeyDown(), "Alt+A must record A physically held");
        var afterAltReleasedRepeat = com.codex.blacklight.client.SwarmCommandScreen.resolveKeyPressA(
                altA.armed(), altA.attackMoveKeyDown(), false, false, false);
        assertEquals("attack_move", afterAltReleasedRepeat.armed(), "Releasing Alt while still holding A must NOT toggle armed");
        // After keyReleased(A) resets alreadyDown=false, a fresh bare A press toggles cleanly again
        var freshPress = com.codex.blacklight.client.SwarmCommandScreen.resolveKeyPressA("", false, false, false, false);
        assertEquals("attack_move", freshPress.armed());
    }

    @Test
    void perf_06_singleBoundedFormationPayloadRoundTripsAndRejectsOversizedSelection() {
        var selected = java.util.stream.IntStream.rangeClosed(1, 24).boxed().toList();
        var start = new BlockPos(100, 64, 200);
        var end = new BlockPos(120, 64, 200);
        var payload = new com.codex.blacklight.network.SwarmFormationPayload("move", 2, start, end, selected);
        var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            com.codex.blacklight.network.SwarmFormationPayload.STREAM_CODEC.encode(buf, payload);
            var decoded = com.codex.blacklight.network.SwarmFormationPayload.STREAM_CODEC.decode(buf);
            assertEquals("move", decoded.action());
            assertEquals(2, decoded.group());
            assertEquals(start, decoded.start());
            assertEquals(end, decoded.end());
            assertEquals(selected, decoded.selected());
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
        var tooMany = java.util.stream.IntStream.rangeClosed(1, com.codex.blacklight.network.SwarmFormationPayload.MAX_SELECTION + 1)
                .boxed().toList();
        assertThrows(IllegalArgumentException.class,
                () -> new com.codex.blacklight.network.SwarmFormationPayload("move", 1, start, end, tooMany));
    }
}
