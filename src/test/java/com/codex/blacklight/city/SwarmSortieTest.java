package com.codex.blacklight.city;

import static org.junit.jupiter.api.Assertions.*;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

final class SwarmSortieTest {
    private static UUID addBody(SwarmSortie sortie) {
        UUID id = UUID.randomUUID();
        var body = new CompoundTag();
        body.putUUID("UUID", id);
        body.putString("id", "blacklight:common_infected");
        body.putString("CustomName", "\"Scout\"");
        body.putFloat("Health", 7.5F);
        sortie.bodies.put(id, body);
        return id;
    }

    @Test void saveRestoresRosterBodiesAndOneBattleStepPerWorldTime() {
        var data = new MilitaryCampaignData();
        var op = new MilitaryCampaignData.Operation(UUID.randomUUID(), "base-a",
                MilitaryCampaignData.Kind.COLONY, new BlockPos(-17, 70, 316), null, -1);
        op.members.add(UUID.randomUUID());
        data.base(op.base);
        data.operations.put(op.id, op);
        var sortie = new SwarmSortie(op.id, UUID.randomUUID(), 3, op.target, 40);
        var unit = addBody(sortie);
        data.sorties.put(op.id, sortie);
        assertTrue(sortie.advance(100, 1));
        assertFalse(sortie.advance(100, 1));
        assertEquals(20, sortie.remaining);
        var saved = MilitaryCampaignData.load(data.save(new CompoundTag(), RegistryAccess.EMPTY), RegistryAccess.EMPTY);
        var restored = saved.sorties.get(op.id);
        assertEquals(sortie.owner, restored.owner);
        assertEquals(sortie.target, restored.target);
        assertEquals(3, restored.group);
        assertEquals(sortie.bodies.get(unit), restored.bodies.get(unit));
        assertNotSame(sortie.bodies.get(unit), restored.bodies.get(unit));
        assertFalse(restored.advance(100, 1));
        assertTrue(restored.advance(400000, 1));
        assertEquals(SwarmSortie.Result.REPELLED_ARMY, restored.result);
        assertFalse(restored.advance(400020, 1));
    }

    @Test void absentEnemyAndElapsedOfflineTimeNeverCreateBattleWork() {
        var sortie = new SwarmSortie(UUID.randomUUID(), UUID.randomUUID(), 1, BlockPos.ZERO, 60);
        addBody(sortie);
        assertFalse(sortie.advance(20, 0));
        assertTrue(sortie.advance(999000, 3));
        assertEquals(40, sortie.remaining);
        assertTrue(sortie.advance(999020, 3));
        assertTrue(sortie.advance(999040, 3));
        assertEquals(SwarmSortie.Result.OUTNUMBERED, sortie.result);
        var returned = SwarmSortie.load(sortie.save());
        assertFalse(returned.advance(999060, 1));
        assertEquals(SwarmSortie.Result.OUTNUMBERED, returned.result);
    }

    @Test void aRecallKeepsTheBodyAndAnOldCampaignLoadsWithoutSorties() {
        var sortie = new SwarmSortie(UUID.randomUUID(), UUID.randomUUID(), 4, BlockPos.ZERO, 900);
        var body = addBody(sortie);
        sortie.result = SwarmSortie.Result.RECALLED;
        var reloaded = SwarmSortie.load(sortie.save());
        assertEquals(SwarmSortie.Result.RECALLED, reloaded.result);
        assertTrue(reloaded.bodies.containsKey(body));
        assertFalse(reloaded.advance(200, 1));
        assertTrue(MilitaryCampaignData.load(new CompoundTag(), RegistryAccess.EMPTY).sorties.isEmpty());
    }

    @Test void woundsAndChangingEnemyNumbersAffectTheSameBattleAfterReload() {
        var sortie = new SwarmSortie(UUID.randomUUID(), UUID.randomUUID(), 1, BlockPos.ZERO, 120);
        var body = sortie.bodies.get(addBody(sortie));
        body.putFloat("SwarmDepartureMaxHealth", 20F);
        assertTrue(sortie.advance(20, 2));
        assertEquals(7.5F, body.getFloat("Health")); // still travelling
        assertTrue(sortie.advance(40, 2));
        assertTrue(body.getFloat("Health") < 7.5F);
        var restored = SwarmSortie.load(sortie.save());
        var healthy = new SwarmSortie(UUID.randomUUID(), UUID.randomUUID(), 1, BlockPos.ZERO, 80);
        addBody(healthy);
        for (int tick = 60; tick <= 120; tick += 20) {
            restored.advance(tick, 1);
            healthy.advance(tick, 1);
        }
        assertEquals(SwarmSortie.Result.OUTNUMBERED, restored.result);
        assertEquals(SwarmSortie.Result.REPELLED_ARMY, healthy.result);
        assertTrue(restored.bodies.values().iterator().next().getFloat("Health") >= 1F);
    }
}
