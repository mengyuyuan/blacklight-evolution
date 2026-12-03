package com.codex.blacklight.gametest;

import com.codex.blacklight.city.CityPowerGridSystem;
import com.codex.blacklight.city.CityResident;
import com.codex.blacklight.city.EngineerBlueprintCatalog;
import com.codex.blacklight.city.HordeHydrationBridge;
import com.codex.blacklight.city.MilitaryConstructionSystem;
import com.codex.blacklight.city.UrbanApocalypseRules.PowerState;
import com.codex.blacklight.city.UrbanOutbreakDeepeningSystem;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.registry.ModEntities;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class R14BatchCUrbanDeepeningGameTest {

    private static void clearFlatArena(ServerLevel level, BlockPos center, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                level.setBlockAndUpdate(center.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
                for (int dy = 0; dy <= 16; dy++) {
                    level.setBlockAndUpdate(center.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_c_1", timeoutTicks = 280)
    public static void cityPowerGridExtinguishesRestoresLampsAndRespectsMilitaryGeneratorIsland(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatArena(level, at, 10);

        BlockPos lampA = at.east(2).above(2);
        BlockPos lampB = at.west(2).above(2);
        level.setBlockAndUpdate(lampA, Blocks.SEA_LANTERN.defaultBlockState());
        level.setBlockAndUpdate(lampB, Blocks.SEA_LANTERN.defaultBlockState());

        CityPowerGridSystem grid = CityPowerGridSystem.get(level);
        grid.setManualOverride(0, PowerState.BLACKOUT);
        int edited = grid.tickLocalLamps(level, List.of(at));
        h.assertTrue(edited >= 2
                        && level.getBlockState(lampA).is(Blocks.GRAY_STAINED_GLASS)
                        && level.getBlockState(lampB).is(Blocks.GRAY_STAINED_GLASS),
                "Blackout must extinguish SEA_LANTERN lamps into reversible GRAY_STAINED_GLASS, edited=" + edited);

        // NBT save/load preserves blackout state and extinguished lamp ledger
        CompoundTag saved = grid.save(new CompoundTag(), level.registryAccess());
        CityPowerGridSystem reloaded = CityPowerGridSystem.load(saved, level.registryAccess());
        h.assertTrue(reloaded.districtState(0) == PowerState.BLACKOUT && reloaded.extinguishedLampCount() >= 2,
                "Power grid NBT roundtrip must preserve blackout state & extinguished lamp coordinates");

        // Restoring grid power reversibly turns lamps back into SEA_LANTERN!
        grid.setManualOverride(0, PowerState.POWERED);
        grid.tickLocalLamps(level, List.of(at));
        h.assertTrue(level.getBlockState(lampA).is(Blocks.SEA_LANTERN)
                        && level.getBlockState(lampB).is(Blocks.SEA_LANTERN),
                "Restoring grid power must reversibly restore tracked lamps to SEA_LANTERN");

        // Operational Military Field Hospital creates a 44m Emergency Power Island: lamps RE-LIGHT even while district stays in BLACKOUT!
        grid.setManualOverride(0, PowerState.BLACKOUT);
        grid.tickLocalLamps(level, List.of(at));
        h.assertTrue(level.getBlockState(lampA).is(Blocks.GRAY_STAINED_GLASS),
                "Lamp must darken again before military generator island is active");
        var mcs = MilitaryConstructionSystem.get(level);
        // Place Field Hospital inside the loaded entity-ticking GameTest chunk without overlapping lampA/lampB!
        BlockPos hospOrigin = at.west(8).north(8);
        var site = mcs.scheduleSite(level, EngineerBlueprintCatalog.BlueprintKind.FIELD_HOSPITAL, hospOrigin, false, false);
        h.assertTrue(site != null, "Field Hospital site scheduled");
        // Materialize REAL blueprint blocks so isSiteOperational(level, site) is genuinely true!
        for (var step : EngineerBlueprintCatalog.steps(EngineerBlueprintCatalog.BlueprintKind.FIELD_HOSPITAL)) {
            BlockPos wp = site.origin.offset(step.offset());
            if (!wp.equals(lampA) && !wp.equals(lampB)) {
                level.setBlockAndUpdate(wp, step.resolveState());
            }
        }
        site.placedCount = site.totalBlocks;
        site.everCompleted = true;
        h.assertTrue(mcs.isSiteOperational(level, site), "Completed real Field Hospital must report operational");
        grid.tickLocalLamps(level, List.of(at));
        h.assertTrue(level.getBlockState(lampA).is(Blocks.SEA_LANTERN)
                        && level.getBlockState(lampB).is(Blocks.SEA_LANTERN),
                "Lamps within 44m of an operational military Field Hospital must stay LIT even during BLACKOUT");

        // Demolishing the Field Hospital blocks must drop its emergency power island so lamps darken again!
        for (var step : EngineerBlueprintCatalog.steps(EngineerBlueprintCatalog.BlueprintKind.FIELD_HOSPITAL)) {
            BlockPos wp = site.origin.offset(step.offset());
            if (!wp.equals(lampA) && !wp.equals(lampB)) {
                level.setBlockAndUpdate(wp, Blocks.AIR.defaultBlockState());
            }
        }
        h.assertFalse(mcs.isSiteOperational(level, site), "Demolished Field Hospital must NOT report operational");
        grid.setManualOverride(0, PowerState.BLACKOUT);
        grid.tickLocalLamps(level, List.of(at));
        h.assertTrue(level.getBlockState(lampA).is(Blocks.GRAY_STAINED_GLASS),
                "Demolished hospital must lose its 44m emergency power island and let blackout extinguish lamps");

        mcs.clearAllSites(level);
        grid.setManualOverride(0, PowerState.POWERED);
        level.removeBlock(lampA, false);
        level.removeBlock(lampB, false);
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_c_2", timeoutTicks = 300)
    public static void latentIncubationEruptsAndOverloadedHospitalCollapsesOrganically(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatArena(level, at, 10);

        UrbanOutbreakDeepeningSystem sys = UrbanOutbreakDeepeningSystem.get(level);
        var spawnRule = level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);
        boolean prevSpawn = spawnRule.get();
        spawnRule.set(true, level.getServer());
        com.codex.blacklight.infection.OutbreakData.get(level.getServer()).start(level.getServer().overworld().getGameTime());

        List<CityResident> crowd = new java.util.ArrayList<>();
        CityResident latent = null;
        try {
            // 1) Latent resident incubation countdown -> silent while >0, erupts naturally via BlacklightInfectionSystem at 0!
            latent = ModEntities.CITY_RESIDENT.get().create(level);
            h.assertTrue(latent != null, "CityResident created");
            latent.addTag("BlacklightCityPopulation");
            latent.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
            level.addFreshEntity(latent);
            h.assertTrue(UrbanOutbreakDeepeningSystem.exposeResidentLatent(latent, 80), "Resident enters latent incubation");
            h.assertTrue(UrbanOutbreakDeepeningSystem.isLatentCarrier(latent) && !BlacklightInfectionSystem.isInfected(latent),
                    "Latent resident must stay visually normal during incubation");
            int[] step1 = sys.tickResidentIncubationInBox(level, new AABB(at).inflate(12.0), 40);
            h.assertTrue(step1[0] == 1 && step1[1] == 0 && !BlacklightInfectionSystem.isInfected(latent),
                    "Mid-incubation resident must not erupt prematurely");
            int[] step2 = sys.tickResidentIncubationInBox(level, new AABB(at).inflate(12.0), 40);
            h.assertTrue(step2[1] == 1 && BlacklightInfectionSystem.isInfected(latent),
                    "Expired incubation timer must organically infect the resident");
            latent.discard();

            // 2) Overloaded hospital (6 patients >= bedCap 4, 2 pre-screened-missed latent carriers, 0 security) -> triggers organic collapse!
            BlockPos hospCenter = at.east(4);
            for (int i = 0; i < 6; i++) {
                CityResident c = ModEntities.CITY_RESIDENT.get().create(level);
                c.addTag("BlacklightCityPopulation");
                c.moveTo(hospCenter.getX() + (i % 3) - 1 + 0.5, hospCenter.getY(), hospCenter.getZ() + (i / 3) + 0.5, 0.0F, 0.0F);
                level.addFreshEntity(c);
                if (i < 2) {
                    UrbanOutbreakDeepeningSystem.exposeResidentLatent(c, 2400);
                    // Simulate recently screened-and-missed during overload so collapse test is 100% deterministic
                    c.getPersistentData().putLong(UrbanOutbreakDeepeningSystem.TAG_NEXT_SCREEN_TICK, level.getGameTime() + 600L);
                }
                crowd.add(c);
            }
            var eval = sys.evaluateHospitalAt(level, hospCenter, 4);
            var rec = sys.hospitals().get(hospCenter.asLong());
            h.assertTrue(eval.overloaded() && eval.collapseTriggered() && rec != null && rec.collapsed,
                    "Overloaded hospital with missed latent carriers & low security must collapse organically");
            h.assertTrue(BlacklightInfectionSystem.isInfected(crowd.get(0)) && BlacklightInfectionSystem.isInfected(crowd.get(1)),
                    "Hospital collapse must erupt internal latent carriers");
        } finally {
            spawnRule.set(prevSpawn, level.getServer());
            if (latent != null && !latent.isRemoved()) latent.discard();
            for (CityResident c : crowd) if (!c.isRemoved()) c.discard();
        }
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_c_3", timeoutTicks = 300)
    public static void verticalClearingOrdersDispatchIdleTacticalSquadsToHighRiseColony(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatArena(level, at, 10);

        // Build a continuous high-rise floor + walkable staircase from Y=70 up to colony at Y=73 so ground pathing can ascend!
        BlockPos squadFloor = new BlockPos(at.getX() - 4, 70, at.getZ());
        for (int dx = -2; dx <= 12; dx++) {
            int stepY = dx <= 2 ? 70 : Math.min(73, 70 + (dx - 2) / 2);
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlockAndUpdate(new BlockPos(squadFloor.getX() + dx, stepY - 1, squadFloor.getZ() + dz),
                        Blocks.STONE.defaultBlockState());
                for (int clear = 0; clear <= 3; clear++) {
                    level.setBlockAndUpdate(new BlockPos(squadFloor.getX() + dx, stepY + clear, squadFloor.getZ() + dz),
                            Blocks.AIR.defaultBlockState());
                }
            }
        }
        BlockPos colonyOrigin = new BlockPos(squadFloor.getX() + 10, 73, squadFloor.getZ());
        var bData = BuildingInfectionData.get(level);
        var col = new BuildingInfectionData.Colony(colonyOrigin);
        bData.colonies.add(col);

        MilitarySoldier squad1 = ModEntities.MILITARY_SOLDIER.get().create(level);
        h.assertTrue(squad1 != null, "Soldier instantiated");
        squad1.moveTo(squadFloor.getX() + 0.5, squadFloor.getY(), squadFloor.getZ() + 0.5, 0.0F, 0.0F);
        squad1.initializeWeapon();
        level.addFreshEntity(squad1);

        UrbanOutbreakDeepeningSystem sys = UrbanOutbreakDeepeningSystem.get(level);
        double initDistSq = squad1.distanceToSqr(colonyOrigin.getX() + 0.5, colonyOrigin.getY(), colonyOrigin.getZ() + 0.5);
        int ordered = sys.tickVerticalClearingSquads(level);
        h.assertTrue(ordered >= 1, "Idle tactical soldier within 56m must receive 3D vertical clearing order to high-rise colony, ordered=" + ordered);
        // Verify sustained marchForDistrict lease survives PatrolGoal ticks & drives real pathing/movement up the staircase!
        h.runAfterDelay(25, () -> {
            double afterDistSq = squad1.distanceToSqr(colonyOrigin.getX() + 0.5, colonyOrigin.getY(), colonyOrigin.getZ() + 0.5);
            h.assertTrue(squad1.isAlive() && !squad1.isRemoved()
                            && (afterDistSq < initDistSq - 0.1 || squad1.getNavigation().isInProgress()),
                    "Dispatched vertical clearing soldier must retain order or advance toward colony (before="
                            + initDistSq + " after=" + afterDistSq + ")");
            bData.colonies.remove(col);
            squad1.discard();
            h.succeed();
        });
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_c_4", timeoutTicks = 300)
    public static void macroHordeHydrationBridgeConservesPopulationAcrossHydrateKillDehydrateAndReload(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatArena(level, at, 10);

        HordeHydrationBridge bridge = HordeHydrationBridge.get(level);
        bridge.clearAllForTest(level);

        // Verify non-diagonal WardSimLedger X/Z decoding (Huanggang x=1280, z=960 -> sx=10, sz=7, NOT transposed!)
        var wardSim = com.codex.blacklight.city.WardSimLedger.get(level);
        BlockPos eastGate = new BlockPos(1280, 64, 960);
        long eastKey = net.minecraft.world.level.ChunkPos.asLong(Math.floorDiv(1280, 128), Math.floorDiv(960, 128));
        wardSim.updateSector(eastKey, new com.codex.blacklight.city.WardSimRules.WardState(
                720, 2, 200, 10, 0, 2, 100, 100, 50, 50, 20, 80, level.getGameTime()));
        bridge.syncFromWardSim(level);
        var eastPool = bridge.pool(eastKey);
        h.assertTrue(eastPool != null && eastPool.anchor.getX() >= 1280 && eastPool.anchor.getZ() < 1024,
                "syncFromWardSim must decode ChunkPos X-low/Z-high accurately without transposing east districts, pool="
                        + (eastPool == null ? "null" : eastPool.anchor));
        bridge.clearAllForTest(level);

        // Enable RULE_DOMOBSPAWNING (GameTestServer defaults false) and wait deterministically until chunk & BattlefieldBudget settle!
        var spawnRule = level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);
        boolean prevSpawn = spawnRule.get();
        h.succeedWhen(() -> {
            if (!level.isPositionEntityTicking(at)
                    || com.codex.blacklight.city.BattlefieldBudget.remaining(level.getServer()) < 4) {
                h.fail("Waiting for chunk entity-ticking & BattlefieldBudget to settle post-startup");
            }
            try {
                spawnRule.set(true, level.getServer());
                bridge.clearAllForTest(level);
                var pool = bridge.seedMacroFront(at, 12, 780);
                h.assertTrue(pool != null && pool.totalSeeded == 12 && pool.reserve == 12 && pool.hydrated == 0 && pool.killed == 0,
                        "Macro-horde pool seeded with exact finite reserve=12");

                // 1) Viewer enters <56m -> hydrates 2..4 mobs and conserves reserve + hydrated + killed == 12!
                Vec3 closeViewer = Vec3.atBottomCenterOf(at.west(8));
                bridge.tickHydrationStep(level, List.of(closeViewer));
                h.assertTrue(pool.hydrated >= 2 && pool.hydrated <= 4,
                        "Close viewer must hydrate bounded batch (2..4), hydrated=" + pool.hydrated
                                + " budget=" + com.codex.blacklight.city.BattlefieldBudget.remaining(level.getServer()));
                h.assertTrue(pool.reserve + pool.hydrated + pool.killed == pool.totalSeeded,
                        "Strict population conservation after hydration");

                // 2) Normal combat kill (LivingDeathEvent) -> permanently increments killed=1 & decrements hydrated!
                var mobIt = pool.activeMobIds.iterator();
                UUID victim1Id = mobIt.next();
                UUID victim2Id = mobIt.next();
                Entity victim1 = level.getEntity(victim1Id);
                Entity victim2 = level.getEntity(victim2Id);
                h.assertTrue(victim1 instanceof Mob && victim2 instanceof Mob, "Hydrated macro-horde mobs exist in level");
                int hydratedBeforeKills = pool.hydrated;
                ((Mob) victim1).hurt(level.damageSources().genericKill(), 10000.0F);
                h.assertTrue(pool.killed == 1 && pool.hydrated == hydratedBeforeKills - 1,
                        "Combat kill must permanently decrement hydrated & increment killed, killed=" + pool.killed + " hydrated=" + pool.hydrated);

                // 3) ConsumeSystem-style discard() (zero LivingDeathEvent!) -> EntityLeaveLevelEvent STILL permanently increments killed=2!
                victim2.discard();
                h.assertTrue(pool.killed == 2 && pool.hydrated == hydratedBeforeKills - 2,
                        "Consume/discard removal must permanently count as killed (zero phantom respawn!), killed=" + pool.killed + " hydrated=" + pool.hydrated);
                h.assertTrue(pool.reserve + pool.hydrated + pool.killed == pool.totalSeeded,
                        "Strict population conservation after real kill + consume discard");

                // 4) Viewer departs >84m -> remaining hydrated mobs cleanly dehydrate back into pool.reserve!
                Vec3 farViewer = Vec3.atBottomCenterOf(at.west(140));
                bridge.tickHydrationStep(level, List.of(farViewer));
                h.assertTrue(pool.hydrated == 0 && pool.reserve == 10 && pool.killed == 2 && pool.activeMobIds.isEmpty(),
                        "Viewer departure (>84m) must dehydrate all survivors losslessly back to reserve=10, killed=2");

                // 5) NBT save/load roundtrip preserves exact finite reserve & permanent kill count!
                CompoundTag saved = bridge.save(new CompoundTag(), level.registryAccess());
                HordeHydrationBridge reloaded = HordeHydrationBridge.load(saved, level.registryAccess());
                var reloadedPool = reloaded.pool(pool.sectorKey);
                h.assertTrue(reloadedPool != null && reloadedPool.totalSeeded == 12
                                && reloadedPool.reserve == 10 && reloadedPool.killed == 2 && reloadedPool.hydrated == 0,
                        "NBT roundtrip must preserve exact macro-horde conservation counts");
            } finally {
                spawnRule.set(prevSpawn, level.getServer());
                bridge.clearAllForTest(level);
            }
        });
    }
}
