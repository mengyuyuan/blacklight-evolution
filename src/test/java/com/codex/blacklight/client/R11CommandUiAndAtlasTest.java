package com.codex.blacklight.client;

import com.codex.blacklight.city.FutianDistricts;
import com.codex.blacklight.network.FormationBook;
import com.codex.blacklight.network.MindWeb;
import com.codex.blacklight.network.SwarmCampaignStatePayload;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class R11CommandUiAndAtlasTest {

    @Test
    void equipmentGroupsPartitionAllVehicleTypesWithExactCounts() {
        var hulls = List.of(
                new FormationBook.Hull(0, FormationBook.Type.TANK, FormationBook.Station.FIELD, 100, 100, 40, 4, UUID.randomUUID()),
                new FormationBook.Hull(1, FormationBook.Type.APC, FormationBook.Station.FIELD, 80, 100, 30, 4, UUID.randomUUID()),
                new FormationBook.Hull(2, FormationBook.Type.HUMVEE, FormationBook.Station.FIELD, 60, 100, 120, 2, UUID.randomUUID()),
                new FormationBook.Hull(3, FormationBook.Type.TRUCK, FormationBook.Station.FIELD, 25, 100, 0, 2, UUID.randomUUID()),
                new FormationBook.Hull(4, FormationBook.Type.SPG, FormationBook.Station.LOST, 0, 100, 0, 0, null),
                new FormationBook.Hull(5, FormationBook.Type.AA, FormationBook.Station.PAPER, -1, -1, -1, -1, null),
                new FormationBook.Hull(6, FormationBook.Type.GUN, FormationBook.Station.FIELD, 100, 100, 20, 3, UUID.randomUUID()),
                new FormationBook.Hull(7, FormationBook.Type.HELI, FormationBook.Station.FIELD, 90, 100, 100, 2, UUID.randomUUID()),
                new FormationBook.Hull(8, FormationBook.Type.RECON_UAV, FormationBook.Station.FIELD, 100, 100, 0, 0, UUID.randomUUID()),
                new FormationBook.Hull(9, FormationBook.Type.STRIKE_UAV, FormationBook.Station.FIELD, 95, 100, 4, 0, UUID.randomUUID())
        );
        var grouped = FormationCanvas.groupHullIndices(hulls);
        assertEquals(List.of(0, 1), grouped.get(FormationCanvas.EquipmentGroup.ARMOR));
        assertEquals(List.of(2, 3), grouped.get(FormationCanvas.EquipmentGroup.MOBILITY));
        assertEquals(List.of(4, 5, 6), grouped.get(FormationCanvas.EquipmentGroup.FIRE_AA));
        assertEquals(List.of(7, 8, 9), grouped.get(FormationCanvas.EquipmentGroup.AIR_RECON));
        assertEquals("XXX", FormationCanvas.echelonCode(6));
        assertEquals("XX", FormationCanvas.echelonCode(5));
        assertEquals("X", FormationCanvas.echelonCode(4));
        assertEquals("II", FormationCanvas.echelonCode(3));
        assertEquals("I", FormationCanvas.echelonCode(2));
    }

    @Test
    void mindWebSpeciesDockAggregatesThousandsOfCommonInfectedIntoSingleSlot() {
        var nodes = new ArrayList<MindWeb.Node>();
        UUID protoId = UUID.randomUUID();
        nodes.add(new MindWeb.Node(protoId, BlockPos.ZERO, "entity.minecraft.player", MindWeb.Mind.PROTOTYPE, 0L, false, 100, 100, -1, -1, 1, 0, "follow", "player", "owned", 1200));
        UUID evolvedId = UUID.randomUUID();
        nodes.add(new MindWeb.Node(evolvedId, BlockPos.ZERO, "entity.blacklight.choir_arbiter", MindWeb.Mind.EVOLVED, 0L, false, 120, 120, -1, -1, 2, 1, "follow", "choir_arbiter", "owned", 48));
        for (int i = 0; i < 1000; i++) {
            nodes.add(new MindWeb.Node(UUID.randomUUID(), BlockPos.ZERO, "entity.blacklight.common_infected", MindWeb.Mind.PACK, 0L, false, 15, 20, -1, -1, 10 + i, 1 + (i % 4), "follow", "common_infected", "owned", 0));
        }
        var strength = new MindWeb.Strength(1002, false, 1001, 24000, 0, 24000, 0, 0, 0, List.of());
        var web = new MindWeb(nodes, List.of(), strength, List.of());

        var dock = MindWebCanvas.buildSpeciesDock(web, nodes);
        assertEquals(3, dock.size(), "Prototype + Evolved Commanders (no duplicate!) + 1 merged Common Infected slot");
        assertTrue(dock.get(0).isPrototype());
        assertTrue(dock.get(1).isEvolved());
        assertEquals(1, dock.get(1).count());
        // Strict disjointness: NO entity UUID may ever appear in two dock slots (prevents double-highlighting!)
        var seenMembers = new HashSet<UUID>();
        for (var slot : dock) {
            for (UUID member : slot.members()) {
                assertTrue(seenMembers.add(member), "Duplicate MindWeb dock member UUID across slots: " + member);
            }
        }
        // Verify Evolved Commander node synthesizes live uplink + subordinate hubs (never an empty isolated dot!)
        var evolvedHubs = MindWebCanvas.buildVirtualHubs(web, nodes.get(1), List.of(), 4);
        assertTrue(evolvedHubs.size() >= 2, "Evolved Commander must link back to Prototype + subordinate pack");
        assertTrue(evolvedHubs.stream().anyMatch(h -> protoId.equals(h.targetNodeId())),
                "Evolved Commander must synthesize an interactive neural uplink back to Prototype");
        // Verify Prototype with ONLY already-linked real peers never fabricates a duplicate "Nearby" hub!
        var singlePeerWeb = new MindWeb(List.of(nodes.get(0), nodes.get(1)), List.of(),
                new MindWeb.Strength(2, false, 1, 0, 0, 0, 0, 0, 0, List.of()), List.of());
        var dupCheckHubs = MindWebCanvas.buildVirtualHubs(singlePeerWeb, nodes.get(0), List.of(evolvedId), 5);
        assertTrue(dupCheckHubs.isEmpty(), "Already-linked real peers must not produce a duplicate Nearby hub");
        var commonSlot = dock.stream().filter(s -> s.key().equals("entity.blacklight.common_infected")).findFirst().orElseThrow();
        assertEquals(25000, commonSlot.count(), "1,000 observed + 24,000 strategic horde merged into one clean card");
        assertEquals(75, commonSlot.avgHpPct());

        // Also verify small positive strategic horde (<= observed count) is never dropped
        var smallWeb = new MindWeb(nodes.subList(0, 22), List.of(),
                new MindWeb.Strength(22, false, 21, 15, 0, 15, 0, 0, 0, List.of()), List.of());
        var smallDock = MindWebCanvas.buildSpeciesDock(smallWeb, nodes.subList(0, 22));
        var smallCommon = smallDock.stream().filter(s -> s.key().equals("entity.blacklight.common_infected")).findFirst().orElseThrow();
        assertEquals(35, smallCommon.count(), "20 observed + 15 strategic horde must sum cleanly to 35");
    }

    @Test
    void musterSpeciesCapsAndPresetsStrictlyRespectRealServerBroodInventory() {
        // Real HordeBrood.born(24000) ratios: ~93.75% common (22,500) + 6.25% specialists (1,500 total across 9 kinds)
        List<Integer> broodReady = List.of(281, 281, 187, 187, 187, 94, 94, 94, 95);
        int specTotal = broodReady.stream().mapToInt(Integer::intValue).sum();
        assertEquals(1500, specTotal);
        var horde = new SwarmCampaignStatePayload.Horde(
                24000, 0, 0, 0, 0L, null, null, null, 64, -1, 0, "overwhelm", broodReady);
        int[] caps = MusterScreen.computeSpeciesCaps(horde);
        assertEquals(22500, caps[0], "Common cap must equal ready - sum(broodReady)");
        for (int i = 0; i < 9; i++) {
            assertEquals(broodReady.get(i), caps[1 + i]);
        }
        // Every single preset must stay strictly within server-synced speciesCaps AND conserve 100% of total 24,000!
        for (var preset : MusterScreen.Preset.values()) {
            int[] draft = MusterScreen.computePresetCounts(preset, 24000, caps);
            int sum = 0;
            for (int i = 0; i < 10; i++) {
                assertTrue(draft[i] >= 0 && draft[i] <= caps[i],
                        "Preset " + preset + " slot " + i + " exceeded real server stock: " + draft[i] + " > " + caps[i]);
                sum += draft[i];
            }
            assertEquals(24000, sum, "Preset " + preset + " must spill excess specialist weight cleanly into available stock");
        }
    }

    @Test
    void infantryBreakdownDoesNotInflateBattalionStrengthWhenReadyAndDeployedOverlap() {
        var b = FormationCanvas.computeInfantryBreakdown(770, 770, 420, false);
        assertEquals(770, b.total(), "770-man battalion must report 770 total, never 770+420=1190");
        assertEquals(770, b.active());
        assertEquals(770, b.rifle() + b.carbine() + b.heavy() + b.grenadier() + b.atRto());
        // Healthy split battalion (256 reserve + 256 deployed = 512 living) must report 100% readiness, not 50%!
        var split = FormationCanvas.computeInfantryBreakdown(512, 256, 256, false);
        assertEquals(512, split.total());
        assertEquals(512, split.active());
    }

    @Test
    void musterRightCapFormatterAndNativeAtlasScalePreventBlur() {
        assertEquals("/24,000", MusterScreen.formatCapLabel(24000, 24000, false));
        assertEquals("/24.0k", MusterScreen.formatCapLabel(24000, 24000, true));
        assertEquals(1.0F, CityAtlasCanvas.districtLabelScale(), 1e-6F);
        assertEquals(12, FutianDistricts.all().size());
        for (var d : FutianDistricts.all()) {
            assertTrue(d.shortNameKey().endsWith(".short"));
        }
    }
}
