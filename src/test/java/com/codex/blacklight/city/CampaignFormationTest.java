package com.codex.blacklight.city;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CampaignFormationTest {
    @Test void multipleCommandersFieldMembersSurviveBattleReload() {
        var data = new MilitaryCampaignData();
        var op = new MilitaryCampaignData.Operation(UUID.randomUUID(), "base", MilitaryCampaignData.Kind.COLONY,
                BlockPos.ZERO, null, -1);
        op.members.add(UUID.randomUUID());
        for (int i = 0; i < 144; i++) op.fieldSwarm.add(UUID.randomUUID());
        data.base(op.base);
        data.operations.put(op.id, op);
        var loaded = MilitaryCampaignData.load(data.save(new CompoundTag(), RegistryAccess.EMPTY), RegistryAccess.EMPTY);
        assertEquals(op.fieldSwarm, loaded.operations.get(op.id).fieldSwarm);
    }
    @Test void aThousandRecordedSoldiersKeepSixteenFieldSlotsThroughReload() {
        var data = new MilitaryCampaignData();
        for (int n = 0; n < 4; n++) {
            var op = new MilitaryCampaignData.Operation(UUID.randomUUID(), "base-" + n,
                    MilitaryCampaignData.Kind.COLONY, BlockPos.ZERO, null, -1);
            op.formation.frontage = 4;
            for (int i = 0; i < 4; i++) op.members.add(UUID.randomUUID());
            for (int i = 4; i < 256; i++) assertTrue(op.formation.addReserve(op, UUID.randomUUID()));
            assertFalse(op.formation.addReserve(op, UUID.randomUUID()));
            data.base(op.base);
            data.operations.put(op.id, op);
        }
        var saved = MilitaryCampaignData.load(data.save(new CompoundTag(), RegistryAccess.EMPTY), RegistryAccess.EMPTY);
        assertEquals(1008, saved.operations.values().stream().mapToInt(o -> o.formation.reserves.size()).sum());
        assertEquals(16, saved.operations.values().stream().mapToInt(o -> o.formation.soldiers(o)).sum());
        var op = saved.operations.values().iterator().next();
        var replacement = op.formation.reserves.iterator().next();
        assertFalse(op.formation.reinforce(op, replacement));
        op.lost.add(op.members.getFirst());
        assertTrue(op.formation.reinforce(op, replacement));
        assertEquals(4, op.formation.soldiers(op));
        assertEquals(251, op.formation.reserves.size());
        assertFalse(op.formation.reinforce(op, replacement));
    }

    @Test void observedDefendersCanRepelAFieldSquadOnceWithoutInventingDeaths() {
        var op = new MilitaryCampaignData.Operation(UUID.randomUUID(), "base", MilitaryCampaignData.Kind.HIVE,
                BlockPos.ZERO, UUID.randomUUID(), -1);
        op.members.add(UUID.randomUUID());
        op.members.add(UUID.randomUUID());
        var leader = UUID.randomUUID();
        var defender = UUID.randomUUID();
        assertTrue(op.formation.enlist(leader, defender));
        assertFalse(op.formation.enlist(leader, defender));
        assertFalse(op.formation.enlist(UUID.randomUUID(), UUID.randomUUID()));
        for (int i = 0; i < 9; i++) assertTrue(op.formation.advanceUnobserved(op));
        assertEquals(MilitaryCampaignData.Phase.ADVANCE, op.phase);
        var data = new MilitaryCampaignData();
        data.base(op.base);
        data.operations.put(op.id, op);
        var restored = MilitaryCampaignData.load(data.save(new CompoundTag(), RegistryAccess.EMPTY), RegistryAccess.EMPTY).operations.get(op.id);
        assertEquals(leader, restored.formation.leader);
        assertTrue(restored.formation.advanceUnobserved(restored));
        assertEquals(MilitaryCampaignData.Phase.RETURN, restored.phase);
        assertEquals("INFECTED_COUNTERATTACK", restored.result);
        assertFalse(restored.formation.advanceUnobserved(restored));
        assertTrue(restored.lost.isEmpty());
        assertEquals(op.members, restored.members);
        op.formation.regrouping = true;
        assertTrue(op.formation.advanceUnobserved(op));
        assertEquals(MilitaryCampaignData.Phase.ADVANCE, op.phase);
        assertTrue(op.formation.disengaged);
    }
}
