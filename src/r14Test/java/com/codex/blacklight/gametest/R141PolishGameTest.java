package com.codex.blacklight.gametest;

import com.codex.blacklight.city.CityPowerGridSystem;
import com.codex.blacklight.city.HordeHydrationBridge;
import com.codex.blacklight.city.UrbanApocalypseRules.PowerState;
import com.codex.blacklight.city.UrbanOutbreakDeepeningSystem;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.NavalSupplyBarge;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.logistics.AmmoDepotCookoffSystem;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.SupplyCorridor;
import com.codex.blacklight.military.logistics.OrdnanceType;
import com.codex.blacklight.military.logistics.TheaterLogisticsNetwork;
import com.codex.blacklight.military.logistics.TheaterLogisticsSync;
import com.codex.blacklight.military.logistics.TheaterOrdnanceLedger;
import com.codex.blacklight.network.LogisticsMapOverlayPayload;
import com.codex.blacklight.registry.ModEntities;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EndRodBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class R141PolishGameTest {

    private static void clearFlatArena(ServerLevel level, BlockPos center, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                level.setBlockAndUpdate(center.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
                for (int dy = 0; dy <= 18; dy++) {
                    level.setBlockAndUpdate(center.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_d_1", timeoutTicks = 240)
    public static void tacticalLogisticsOverlaySnapshotReflectsLiveOrdnanceShipmentsPowerAndHordes(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatArena(level, at, 8);

        var ord = TheaterOrdnanceLedger.get(level);
        var net = TheaterLogisticsNetwork.get(level);
        var grid = CityPowerGridSystem.get(level);
        var horde = HordeHydrationBridge.get(level);
        net.clearAllForTest(level);
        horde.clearAllForTest(level);

        String testNodeId = "r141_map_node";
        var mapNode = ord.registerOrGetNode(testNodeId, TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT, MilitaryFaction.MILITARY, at, 0);
        mapNode.operational = true;
        mapNode.destroyed = false;
        ord.resupplyNode(testNodeId, OrdnanceType.TANK_HE, 24);
        var ship = net.dispatchShipment(level, testNodeId, "land");
        h.assertTrue(ship != null, "Land shipment must dispatch toward registered node");
        grid.setManualOverride(1, PowerState.BLACKOUT);
        horde.seedMacroFront(at.east(4), 10, 760);

        LogisticsMapOverlayPayload snap = TheaterLogisticsSync.buildSnapshot(level);
        h.assertTrue(snap.findNode(testNodeId) != null, "Overlay snapshot must include active ordnance node");
        h.assertTrue(!snap.shipments().isEmpty(), "Overlay snapshot must include active shipment");
        h.assertTrue(snap.districtPowerState(1) == 2, "Overlay snapshot must report District #1 blackout");
        h.assertTrue(snap.totalMacroLiving() >= 10, "Overlay snapshot must report seeded macro-horde reserve");

        // Binary StreamCodec roundtrip on real RegistryFriendlyByteBuf
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        try {
            LogisticsMapOverlayPayload.CODEC.encode(buf, snap);
            LogisticsMapOverlayPayload decoded = LogisticsMapOverlayPayload.CODEC.decode(buf);
            h.assertTrue(decoded.dimension().equals(snap.dimension()), "Decoded dimension matches");
            h.assertTrue(decoded.findNode(testNodeId) != null
                            && decoded.findNode(testNodeId).totalOrdnance() == snap.findNode(testNodeId).totalOrdnance(),
                    "Decoded node ordnance matches");
            h.assertTrue(decoded.shipments().size() == snap.shipments().size(), "Decoded shipments match");
            h.assertTrue(decoded.districtPowerState(1) == 2, "Decoded district blackout matches");
            h.assertTrue(decoded.totalMacroLiving() == snap.totalMacroLiving(), "Decoded macro-horde count matches");
        } finally {
            buf.release();
            net.clearAllForTest(level);
            horde.clearAllForTest(level);
            ord.markNodeDestroyed(testNodeId, level.getGameTime());
            grid.setManualOverride(0, PowerState.POWERED);
        }
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_d_2", timeoutTicks = 280)
    public static void navalSupplyBargeSailsBlocksFriendlyFireAndSinksWithCookoffAndDangerSpike(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatArena(level, at, 10);

        // Build a 17x17 water basin for the physical NavalSupplyBarge
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                level.setBlockAndUpdate(at.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(at.offset(dx, 0, dz), Blocks.WATER.defaultBlockState());
            }
        }

        var ord = TheaterOrdnanceLedger.get(level);
        var net = TheaterLogisticsNetwork.get(level);
        net.clearAllForTest(level);

        String portNode = "r141_port_node";
        var pNode = ord.registerOrGetNode(portNode, TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT, MilitaryFaction.MILITARY, at.north(6), 0);
        pNode.operational = true;
        pNode.destroyed = false;
        NavalSupplyBarge barge = net.spawnBargeOnWaterLane(level, at.south(4), at.north(5), portNode);
        h.assertTrue(barge != null && barge.isAlive() && !barge.isSinking(), "NavalSupplyBarge must spawn and hydrate on water lane");
        h.assertTrue(Math.abs(barge.getY() - (at.getY() + 0.05)) < 1.0,
                "NavalSupplyBarge must float at actual basin water surface Y=" + at.getY() + ", got=" + barge.getY());

        // 1) Sailing movement & NaN damage immunity test
        h.assertFalse(barge.hurt(level.damageSources().generic(), Float.NaN), "NaN damage must be rejected without corrupting HP");
        h.assertTrue(Float.isFinite(barge.health()) && barge.health() > 0.0F, "Barge HP must remain finite after NaN input");
        Vec3 beforePos = barge.position();
        for (int i = 0; i < 6; i++) {
            barge.steerToward(Vec3.atBottomCenterOf(at.north(5)), 0.30);
            barge.tick();
        }
        h.assertTrue(barge.position().z < beforePos.z - 0.5 && barge.lastActualMoveSq() > 1.0E-4,
                "NavalSupplyBarge must steer smoothly toward north harbor waypoint (beforeZ="
                        + beforePos.z + " afterZ=" + barge.position().z + ")");

        // 2) Friendly-fire immunity from non-infected military soldiers
        MilitarySoldier friendly = ModEntities.MILITARY_SOLDIER.get().create(level);
        h.assertTrue(friendly != null, "Friendly soldier instantiated");
        friendly.moveTo(at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5, 0.0F, 0.0F);
        level.addFreshEntity(friendly);
        float hpBeforeFriendly = barge.health();
        boolean friendlyHurt = barge.hurt(level.damageSources().mobAttack(friendly), 60.0F);
        h.assertFalse(friendlyHurt, "Non-infected military fire must not damage friendly NavalSupplyBarge");
        h.assertTrue(Math.abs(barge.health() - hpBeforeFriendly) < 0.01F, "Barge HP must be unchanged after friendly fire");
        friendly.discard();

        // 3) Hostile lethal damage sinks barge, triggers cook-off, increments lost shipments & spikes sea corridor danger!
        int lostBefore = net.totalLostShipments();
        int dangerBefore = net.corridorDanger(SupplyCorridor.SEA_HARBOR_RORO);
        boolean sunkHit = barge.hurt(level.damageSources().generic(), NavalSupplyBarge.MAX_HEALTH + 20.0F);
        h.assertTrue(sunkHit && barge.isSinking(), "Hostile lethal strike must put NavalSupplyBarge into sinking sequence");
        h.assertTrue(net.totalLostShipments() > lostBefore, "Sinking barge must increment totalLostShipments");
        h.assertTrue(net.corridorDanger(SupplyCorridor.SEA_HARBOR_RORO) >= dangerBefore + 30,
                "Sinking barge must spike SEA_HARBOR_RORO corridor danger, now=" + net.corridorDanger(SupplyCorridor.SEA_HARBOR_RORO));
        h.assertTrue(AmmoDepotCookoffSystem.activeCookoffCount(level) >= 1,
                "Sinking cargo barge must trigger real AmmoDepotCookoffSystem deck cargo cook-off");

        barge.discard();
        ord.markNodeDestroyed(portNode, level.getGameTime());
        net.clearAllForTest(level);
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_d_3", timeoutTicks = 280)
    public static void verticalAssaultInsertsRooftopBreachersKicksDoorsAndGrapplesUpFloors(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatArena(level, at, 10);

        // Build a compact 2-floor + rooftop high-rise mock structure inside the arena:
        // Floor 1 at Y = at.getY(), Floor 2 at Y = at.getY() + 5, Rooftop pad at Y = at.getY() + 10
        int y1 = at.getY();
        int y2 = y1 + 5;
        int yRoof = y1 + 10;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                level.setBlockAndUpdate(new BlockPos(at.getX() + dx, y1 - 1, at.getZ() + dz), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(at.getX() + dx, y2 - 1, at.getZ() + dz), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(at.getX() + dx, yRoof - 1, at.getZ() + dz), Blocks.STONE.defaultBlockState());
            }
        }
        // Closed wooden oak door + glass pane right next to lower-floor breacher
        BlockPos doorPos = new BlockPos(at.getX() + 1, y1, at.getZ());
        level.setBlockAndUpdate(doorPos, Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER).setValue(DoorBlock.OPEN, false));
        level.setBlockAndUpdate(doorPos.above(), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER).setValue(DoorBlock.OPEN, false));
        BlockPos panePos = new BlockPos(at.getX(), y1, at.getZ() + 1);
        level.setBlockAndUpdate(panePos, Blocks.GLASS_PANE.defaultBlockState());

        var spawnRule = level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean prevSpawn = spawnRule.get();

        UrbanOutbreakDeepeningSystem sys = UrbanOutbreakDeepeningSystem.get(level);
        BlockPos colonyOrigin = new BlockPos(at.getX(), y2, at.getZ());
        // Wait deterministically until chunk entity-ticking & BattlefieldBudget settle post-startup (matches r14_c_4)
        h.succeedWhen(() -> {
            if (!level.isPositionEntityTicking(colonyOrigin)
                    || com.codex.blacklight.city.BattlefieldBudget.remaining(level.getServer()) < 2) {
                h.fail("Waiting for chunk entity-ticking & BattlefieldBudget to settle post-startup");
            }
            MilitarySoldier breacher = ModEntities.MILITARY_SOLDIER.get().create(level);
            try {
                spawnRule.set(true, level.getServer());
                h.assertTrue(breacher != null, "Breacher soldier instantiated");
                breacher.moveTo(at.getX() + 0.5, y1, at.getZ() + 0.5, 0.0F, 0.0F);
                breacher.initializeWeapon();
                level.addFreshEntity(breacher);

                // 1) Rooftop fast-rope insertion onto real rooftop pad above colony origin (y2)
                int inserted = sys.insertRooftopAssaultTeam(level, colonyOrigin, 2);
                h.assertTrue(inserted >= 1, "Rooftop fast-rope assault team must spawn onto walkable roof pad, inserted=" + inserted);

                // 2) Pulse 1: kicks open closed oak door & shatters glass pane (stallCount -> 1)
                sys.assistVerticalBreacher(level, breacher, colonyOrigin);
                h.assertTrue(level.getBlockState(doorPos).getValue(DoorBlock.OPEN), "Vertical breacher must kick open closed oak door");
                h.assertTrue(level.getBlockState(panePos).isAir(), "Vertical breacher must shatter blocking interior glass pane");

                // 3) Pulse 2: still vertically stalled with |targetY - y| >= 4 -> grapples cleanly up to Y2 floor!
                sys.assistVerticalBreacher(level, breacher, colonyOrigin);
                h.assertTrue(breacher.getBlockY() >= y2 - 1,
                        "Stalled vertical breacher must grapple up onto next walkable floor landing (expected ~"
                                + y2 + ", actual=" + breacher.getBlockY() + ")");
            } finally {
                spawnRule.set(prevSpawn, level.getServer());
                for (MilitarySoldier s : level.getEntitiesOfClass(MilitarySoldier.class, new AABB(at).inflate(16.0, 24.0, 16.0))) {
                    s.discard();
                }
            }
        });
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_d_4", timeoutTicks = 280)
    public static void multiLightBlackoutExtinguishesAndRestoresAllTenLightTypesWithAntiDupe(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatArena(level, at, 10);

        // Place all 10 Futian municipal/building light block types inside the viewer sweep
        BlockPos[] p = new BlockPos[10];
        for (int i = 0; i < 10; i++) {
            p[i] = at.offset(-4 + (i % 5) * 2, 1, -1 + (i / 5) * 2);
        }
        BlockPos antiDupePos = at.offset(0, 1, 3);
        CityPowerGridSystem grid = CityPowerGridSystem.get(level);
        try {
            level.setBlockAndUpdate(p[0], Blocks.SEA_LANTERN.defaultBlockState());
            level.setBlockAndUpdate(p[1], Blocks.GLOWSTONE.defaultBlockState());
            level.setBlockAndUpdate(p[2], Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT, true));
            level.setBlockAndUpdate(p[3], Blocks.OCHRE_FROGLIGHT.defaultBlockState());
            level.setBlockAndUpdate(p[4], Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState());
            level.setBlockAndUpdate(p[5], Blocks.VERDANT_FROGLIGHT.defaultBlockState());
            level.setBlockAndUpdate(p[6], Blocks.SHROOMLIGHT.defaultBlockState());
            level.setBlockAndUpdate(p[7], Blocks.END_ROD.defaultBlockState().setValue(EndRodBlock.FACING, Direction.EAST));
            level.setBlockAndUpdate(p[8].below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(p[8], Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false));
            level.setBlockAndUpdate(p[9].above(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(p[9], Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
            level.setBlockAndUpdate(antiDupePos, Blocks.SEA_LANTERN.defaultBlockState());

            grid.setManualOverride(0, PowerState.BLACKOUT);
            int edited = 0;
            for (int step = 0; step < 8 && grid.extinguishedLampCount() < 11; step++) {
                edited += grid.tickLocalLamps(level, List.of(at));
            }
            h.assertTrue(edited >= 11, "Blackout must extinguish all 10 city light types + anti-dupe slot, edited=" + edited);
            h.assertTrue(level.getBlockState(p[0]).is(Blocks.GRAY_STAINED_GLASS), "SEA_LANTERN -> GRAY_STAINED_GLASS");
            h.assertTrue(level.getBlockState(p[1]).is(Blocks.GRAY_STAINED_GLASS), "GLOWSTONE -> GRAY_STAINED_GLASS");
            h.assertTrue(level.getBlockState(p[2]).is(Blocks.REDSTONE_LAMP) && !level.getBlockState(p[2]).getValue(RedstoneLampBlock.LIT),
                    "REDSTONE_LAMP[lit=true] -> REDSTONE_LAMP[lit=false]");
            h.assertTrue(level.getBlockState(p[3]).is(Blocks.GRAY_STAINED_GLASS), "OCHRE_FROGLIGHT -> GRAY_STAINED_GLASS");
            h.assertTrue(level.getBlockState(p[4]).is(Blocks.GRAY_STAINED_GLASS), "PEARLESCENT_FROGLIGHT -> GRAY_STAINED_GLASS");
            h.assertTrue(level.getBlockState(p[5]).is(Blocks.GRAY_STAINED_GLASS), "VERDANT_FROGLIGHT -> GRAY_STAINED_GLASS");
            h.assertTrue(level.getBlockState(p[6]).is(Blocks.GRAY_STAINED_GLASS), "SHROOMLIGHT -> GRAY_STAINED_GLASS");
            h.assertTrue(level.getBlockState(p[7]).is(Blocks.IRON_BARS), "END_ROD -> IRON_BARS");
            h.assertTrue(level.getBlockState(p[8]).is(Blocks.CHAIN), "LANTERN[standing] -> CHAIN");
            h.assertTrue(level.getBlockState(p[9]).is(Blocks.CHAIN), "LANTERN[hanging] -> CHAIN");
            h.assertTrue(level.getBlockState(antiDupePos).is(Blocks.GRAY_STAINED_GLASS), "Anti-dupe test lamp must extinguish first");

            // Verify NBT persistence of multi-light kinds & EndRod direction metadata
            CompoundTag nbt = grid.save(new CompoundTag(), level.registryAccess());
            CityPowerGridSystem reloaded = CityPowerGridSystem.load(nbt, level.registryAccess());
            h.assertTrue(reloaded.extinguishedLampCount() == grid.extinguishedLampCount(),
                    "NBT reload must preserve all tracked multi-light entries");

            // Anti-dupe check: overwrite the extinguished 11th slot with COBBLESTONE while keeping all 10 lamps (including END_ROD[EAST]) intact!
            level.setBlockAndUpdate(antiDupePos, Blocks.COBBLESTONE.defaultBlockState());

            // Restore power -> verify ALL 10 exact original blocks & properties (including END_ROD facing=EAST!) return, while COBBLESTONE stays untouched!
            grid.setManualOverride(0, PowerState.POWERED);
            grid.tickLocalLamps(level, List.of(at));
            h.assertTrue(level.getBlockState(p[0]).is(Blocks.SEA_LANTERN), "SEA_LANTERN restored");
            h.assertTrue(level.getBlockState(p[1]).is(Blocks.GLOWSTONE), "GLOWSTONE restored");
            h.assertTrue(level.getBlockState(p[2]).is(Blocks.REDSTONE_LAMP) && level.getBlockState(p[2]).getValue(RedstoneLampBlock.LIT),
                    "REDSTONE_LAMP[lit=true] restored");
            h.assertTrue(level.getBlockState(p[3]).is(Blocks.OCHRE_FROGLIGHT), "OCHRE_FROGLIGHT restored");
            h.assertTrue(level.getBlockState(p[4]).is(Blocks.PEARLESCENT_FROGLIGHT), "PEARLESCENT_FROGLIGHT restored");
            h.assertTrue(level.getBlockState(p[5]).is(Blocks.VERDANT_FROGLIGHT), "VERDANT_FROGLIGHT restored");
            h.assertTrue(level.getBlockState(p[6]).is(Blocks.SHROOMLIGHT), "SHROOMLIGHT restored");
            h.assertTrue(level.getBlockState(p[7]).is(Blocks.END_ROD) && level.getBlockState(p[7]).getValue(EndRodBlock.FACING) == Direction.EAST,
                    "END_ROD[facing=EAST] restored with exact direction");
            h.assertTrue(level.getBlockState(antiDupePos).is(Blocks.COBBLESTONE), "Anti-dupe guard must NOT overwrite replaced COBBLESTONE");
            h.assertTrue(level.getBlockState(p[8]).is(Blocks.LANTERN) && !level.getBlockState(p[8]).getValue(LanternBlock.HANGING),
                    "Standing LANTERN restored with hanging=false");
            h.assertTrue(level.getBlockState(p[9]).is(Blocks.LANTERN) && level.getBlockState(p[9]).getValue(LanternBlock.HANGING),
                    "Hanging LANTERN restored with hanging=true");
        } finally {
            grid.setManualOverride(0, PowerState.POWERED);
            for (BlockPos bp : p) level.removeBlock(bp, false);
            level.removeBlock(p[8].below(), false);
            level.removeBlock(p[9].above(), false);
            level.removeBlock(antiDupePos, false);
        }
        h.succeed();
    }
}
