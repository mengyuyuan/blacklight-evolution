package com.codex.blacklight.state;

import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.power.ClawUpgrade;
import com.codex.blacklight.power.MovementUpgrade;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BlacklightStateTest {
    @Test void oldFreeShoulderUnlockKeepsItsBitAndDoesNotChargeAgain() {
        var old = JsonParser.parseString("""
                {"infected":true,"unlocked":2049,"active_power":"backspines","prototype_mode":true,"evolution_points":200}
                """);
        var loaded = BlacklightState.CODEC.parse(JsonOps.INSTANCE, old).result().orElseThrow();
        assertEquals(PowerForm.BACKSPINES, loaded.getActivePower());
        assertTrue(loaded.hasUnlocked(PowerForm.BACKSPINES));
        assertFalse(loaded.buy(PowerForm.BACKSPINES));
        assertEquals(200, loaded.getEvolutionPoints());
        assertTrue(loaded.buyCombatSkill(com.codex.blacklight.power.CombatSkill.QUILL_RELAY_1));
        assertEquals(0, loaded.getEvolutionPoints());
    }

    @Test void shoulderSpecializationsRequireTheirFormAndSurviveSaving() {
        var state = new BlacklightState();
        state.infect();
        state.addEvolutionPoints(1750);
        var relay = com.codex.blacklight.power.CombatSkill.QUILL_RELAY_1;
        var retain = com.codex.blacklight.power.CombatSkill.QUILL_RELAY_2;
        var wedge = com.codex.blacklight.power.CombatSkill.QUILL_WEDGE_1;
        var pierce = com.codex.blacklight.power.CombatSkill.QUILL_WEDGE_2;
        assertFalse(state.buyCombatSkill(wedge));
        assertTrue(state.buy(PowerForm.BACKSPINES));
        assertFalse(state.buyCombatSkill(pierce));
        for (var skill : java.util.List.of(relay, retain, wedge, pierce)) assertTrue(state.buyCombatSkill(skill));
        assertEquals(0, state.getEvolutionPoints());
        var json = BlacklightState.CODEC.encodeStart(JsonOps.INSTANCE, state).result().orElseThrow();
        var loaded = BlacklightState.CODEC.parse(JsonOps.INSTANCE, json).result().orElseThrow();
        assertTrue(loaded.hasUnlocked(PowerForm.BACKSPINES));
        assertTrue(loaded.hasCombatSkill(retain) && loaded.hasCombatSkill(pierce));
    }

    @Test
    void infectionUnlocksClawsButKeepsVanillaModeByDefault() {
        BlacklightState state = new BlacklightState();
        state.infect();
        assertTrue(state.isInfected());
        assertTrue(state.hasUnlocked(PowerForm.CLAWS));
        assertFalse(state.isPrototypeMode());
        assertEquals(PowerForm.NONE, state.getActivePower());
        assertEquals(250, state.getBiomass());
    }

    @Test
    void prototypeModeDeploysClawsAndVanillaModeRestoresNoActivePower() {
        BlacklightState state = new BlacklightState();
        assertFalse(state.setPrototypeMode(true));
        state.infect();

        assertTrue(state.setPrototypeMode(true));
        assertTrue(state.isPrototypeMode());
        assertEquals(PowerForm.CLAWS, state.getActivePower());

        assertTrue(state.setPrototypeMode(false));
        assertFalse(state.isPrototypeMode());
        assertEquals(PowerForm.NONE, state.getActivePower());
    }

    @Test
    void modeSwitchRestoresTheLastWeaponEvenAfterReload() {
        var state=new BlacklightState();
        state.infect();
        for(var weapon:java.util.List.of(PowerForm.BACKSPINES,PowerForm.HAMMERFISTS,PowerForm.BLADE,PowerForm.NONE)){
            state.setPrototypeMode(true);
            state.unlock(weapon);
            assertTrue(state.activate(weapon));
            state.setPrototypeMode(false);
            state.setPrototypeMode(false);
            assertEquals(PowerForm.NONE,state.getActivePower());
            var save=BlacklightState.CODEC.encodeStart(JsonOps.INSTANCE,state).result().orElseThrow();
            state=BlacklightState.CODEC.parse(JsonOps.INSTANCE,save).result().orElseThrow();
            state.setPrototypeMode(true);
            state.setPrototypeMode(true);
            assertEquals(weapon,state.getActivePower());
        }
    }

    @Test
    void biomassCanExceedTheOldCapAndCannotBeOverspent() {
        var state = new BlacklightState();
        state.infect();
        state.addBiomass(5000);
        assertEquals(5250,state.getBiomass());
        assertFalse(state.spendBiomass(5251));
        assertFalse(state.spendBiomass(-4));
        assertTrue(state.spendBiomass(300));
        assertEquals(4950,state.getBiomass());
    }

    @Test
    void integerSizedRewardsDoNotOverflowOrEraseBiomass() {
        BlacklightState state=new BlacklightState();state.infect();
        state.addBiomass(Integer.MAX_VALUE);
        assertEquals("2147483897",state.biomassBalance().toString());
        state.addEvolutionPoints(100);state.addEvolutionPoints(Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE,state.getEvolutionPoints());
        state.raiseAlert(30);state.raiseAlert(Integer.MAX_VALUE);assertEquals(100,state.getAlert());
        state.addBiomass(Integer.MIN_VALUE);state.addEvolutionPoints(Integer.MIN_VALUE);state.raiseAlert(Integer.MIN_VALUE);
        assertEquals(249,state.getBiomass());assertEquals(0,state.getEvolutionPoints());assertEquals(0,state.getAlert());
        state.addBiomass(-300);assertEquals(0,state.getBiomass());
    }

    @Test void oldNumericSavesAndBalancesLargerThanLongRoundTrip(){
        var old=JsonParser.parseString("{\"infected\":true,\"biomass\":1000}");
        var state=BlacklightState.CODEC.parse(JsonOps.INSTANCE,old).result().orElseThrow();
        assertEquals(1000,state.getBiomass());
        state.addBiomass(31);
        var saved=BlacklightState.CODEC.encodeStart(JsonOps.INSTANCE,state).result().orElseThrow();
        assertTrue(saved.getAsJsonObject().get("biomass").getAsJsonPrimitive().isNumber());
        assertEquals(1031,BlacklightState.CODEC.parse(JsonOps.INSTANCE,saved).result().orElseThrow().getBiomass());
        var huge=java.math.BigInteger.ONE.shiftLeft(148).add(java.math.BigInteger.TEN);
        saved.getAsJsonObject().addProperty("biomass",huge.toString());
        state=BlacklightState.CODEC.parse(JsonOps.INSTANCE,saved).result().orElseThrow();
        assertTrue(state.hasBiomass(Integer.MAX_VALUE));
        assertTrue(state.spendBiomass(777));
        state.infect();
        state.addBiomass(10);
        var nbt=BlacklightState.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE,state).result().orElseThrow();
        var restored=BlacklightState.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE,nbt).result().orElseThrow();
        assertEquals(huge.subtract(java.math.BigInteger.valueOf(767)),restored.biomassBalance());
        restored.cure();
        assertEquals(java.math.BigInteger.ZERO,restored.biomassBalance());
    }

    @Test void biomassWireUsesLegacyVarIntWhenPossibleAndLeavesNextFieldAligned(){
        var buf=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            for(var n:java.util.List.of(java.math.BigInteger.ZERO,java.math.BigInteger.valueOf(1000),
                    java.math.BigInteger.valueOf(Integer.MAX_VALUE),java.math.BigInteger.ONE.shiftLeft(31),
                    java.math.BigInteger.ONE.shiftLeft(120).add(java.math.BigInteger.valueOf(321)))) {
                buf.clear();
                BlacklightStateStreamCodec.writeBiomass(buf,n);
                buf.writeVarInt(18000);
                if(n.bitLength()<=31) {
                    assertEquals(n.intValue(),buf.readVarInt());
                    buf.readerIndex(0);
                }
                assertEquals(n,BlacklightStateStreamCodec.readBiomass(buf));
                assertEquals(18000,buf.readVarInt());
                assertEquals(0,buf.readableBytes());
            }
            buf.clear();
            buf.writeVarInt(-1);buf.writeVarInt(50);buf.writeByte(1);
            assertThrows(IllegalArgumentException.class,()->BlacklightStateStreamCodec.readBiomass(buf));
        } finally {buf.release();}
    }

    @Test
    void purchasesRequireInfectionAndEnoughEvolutionPoints() {
        BlacklightState state = new BlacklightState();
        assertFalse(state.buy(PowerForm.HAMMERFISTS));
        state.infect();
        state.addEvolutionPoints(249);
        assertFalse(state.buy(PowerForm.HAMMERFISTS));
        state.addEvolutionPoints(1);
        assertTrue(state.buy(PowerForm.HAMMERFISTS));
        assertEquals(0, state.getEvolutionPoints());
    }

    @Test
    void alertTracksExposureWithoutForcingAnAppearanceChange() {
        BlacklightState state = new BlacklightState();
        state.infect();
        state.setPrototypeMode(true);
        state.captureIdentity("minecraft:villager");
        assertTrue(state.toggleDisguise());
        state.raiseAlert(30);
        assertEquals(30,state.getAlert());
        assertTrue(state.isDisguised());
        assertTrue(state.toggleDisguise());
        assertFalse(state.isDisguised());
        assertTrue(state.toggleDisguise());
    }

    @Test
    void clawUpgradesSpendEpOnceAndPersistAsFlags() {
        BlacklightState state = new BlacklightState();
        state.infect();
        state.addEvolutionPoints(350);

        assertTrue(state.buyClawUpgrade(ClawUpgrade.RANGE));
        assertTrue(state.hasClawUpgrade(ClawUpgrade.RANGE));
        assertEquals(200, state.getEvolutionPoints());
        assertFalse(state.buyClawUpgrade(ClawUpgrade.RANGE));
        assertTrue(state.buyClawUpgrade(ClawUpgrade.DAMAGE));
        assertEquals(0, state.getEvolutionPoints());
    }

    @Test
    void movementUpgradesSpendEpRespectTierOrderAndPersist() {
        BlacklightState state = new BlacklightState();
        state.infect();
        state.addEvolutionPoints(500);

        // Tier II refuses to sell before tier I.
        assertFalse(state.buyMovementUpgrade(MovementUpgrade.JUMP_2));
        assertTrue(state.buyMovementUpgrade(MovementUpgrade.JUMP_1));
        assertTrue(state.buyMovementUpgrade(MovementUpgrade.JUMP_2));
        assertEquals(200, state.getEvolutionPoints());
        assertFalse(state.buyMovementUpgrade(MovementUpgrade.JUMP_2));
        assertTrue(state.hasMovementUpgrade(MovementUpgrade.JUMP_2));
        assertFalse(state.hasMovementUpgrade(MovementUpgrade.JUMP_3));
    }

    @Test
    void movementUpgradesSurviveTheCodecRoundTrip() {
        BlacklightState state = new BlacklightState();
        state.infect();
        state.addEvolutionPoints(600);
        state.buyMovementUpgrade(MovementUpgrade.SPRINT_1);
        state.buyMovementUpgrade(MovementUpgrade.AIR_DASH_PLUS);

        var encoded = BlacklightState.CODEC.encodeStart(JsonOps.INSTANCE, state).getOrThrow(false, message -> { throw new AssertionError(message); });
        BlacklightState decoded = BlacklightState.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow(false, message -> { throw new AssertionError(message); });

        assertTrue(decoded.hasMovementUpgrade(MovementUpgrade.SPRINT_1));
        assertTrue(decoded.hasMovementUpgrade(MovementUpgrade.AIR_DASH_PLUS));
        assertEquals(250, decoded.getEvolutionPoints());
    }

    @Test
    void curingAlwaysReturnsToVanillaMode() {
        BlacklightState state = new BlacklightState();
        state.infect();
        state.setPrototypeMode(true);

        state.cure();

        assertFalse(state.isInfected());
        assertFalse(state.isPrototypeMode());
        assertEquals(PowerForm.NONE, state.getActivePower());
        assertFalse(state.hasMovementUpgrade(MovementUpgrade.JUMP_1));
    }

    @Test
    void prototypeModeSurvivesPersistentCodecRoundTrip() {
        BlacklightState state = new BlacklightState();
        state.infect();
        state.setPrototypeMode(true);

        var encoded = BlacklightState.CODEC.encodeStart(JsonOps.INSTANCE, state).getOrThrow(false, message -> { throw new AssertionError(message); });
        BlacklightState decoded = BlacklightState.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow(false, message -> { throw new AssertionError(message); });

        assertTrue(decoded.isPrototypeMode());
        assertEquals(PowerForm.CLAWS, decoded.getActivePower());
    }

    @Test
    void legacySaveWithoutModeFieldLoadsInSafeVanillaMode() {
        var legacy = JsonParser.parseString("""
                {"infected":true,"biomass":250,"unlocked":1,"active_power":"claws"}
                """);

        BlacklightState decoded = BlacklightState.CODEC.parse(JsonOps.INSTANCE, legacy).getOrThrow(false, message -> { throw new AssertionError(message); });

        assertTrue(decoded.isInfected());
        assertFalse(decoded.isPrototypeMode());
        assertEquals(PowerForm.NONE, decoded.getActivePower());
    }
}
