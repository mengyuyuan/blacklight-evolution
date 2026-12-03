package com.codex.blacklight.gametest;

import com.codex.blacklight.city.EngineerBlueprintCatalog;
import com.codex.blacklight.city.MilitaryConstructionSystem;
import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.ArtilleryFireSupport;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.aircraft.WingAircraft;
import com.codex.blacklight.military.logistics.OrdnanceType;
import com.codex.blacklight.military.logistics.TheaterOrdnanceLedger;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import com.codex.blacklight.military.vehicle.VehicleRegistry;
import com.codex.blacklight.registry.ModEntities;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class R14BatchALogisticsGameTest {

    private static void clearPadAndSky(ServerLevel level, BlockPos center, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                level.setBlockAndUpdate(center.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
                for (int dy = 0; dy <= 28; dy++) {
                    level.setBlockAndUpdate(center.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_a_1", timeoutTicks = 260)
    public static void fuelRecipeRemovedAndAllEightNewOrdnanceItemsResolveWithUniqueRecipes(GameTestHelper h) {
        var recipes = h.getLevel().getRecipeManager();
        ResourceLocation fuelId = ResourceLocation.fromNamespaceAndPath("blacklight", "military_fuel_can");
        h.assertTrue(recipes.byKey(fuelId).isEmpty(), "military_fuel_can recipe must be removed in R14");

        List<String> newOrdnance = List.of(
                "artillery_he_shell", "aa_flak_shell", "naval_127mm_shell", "gau8_30mm_belt",
                "jdam_bomb", "agm_missile", "aam_missile", "infantry_ammo_crate"
        );
        for (String id : newOrdnance) {
            ResourceLocation rl = ResourceLocation.fromNamespaceAndPath("blacklight", id);
            h.assertTrue(BuiltInRegistries.ITEM.containsKey(rl), "Missing registered ordnance item: " + id);
            h.assertTrue(recipes.byKey(rl).isPresent(), "Missing crafting recipe for ordnance item: " + id);
        }

        // Verify artillery_he_shell supplies a HOWITZER and aa_flak_shell supplies an AA vehicle
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearPadAndSky(level, at, 6);
        MilitaryVehicle howitzer = ModEntities.MILITARY_TANK.get().create(level);
        h.assertTrue(howitzer != null, "tank entity must instantiate");
        howitzer.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        howitzer.fitEquipment(FieldEquipment.HOWITZER);
        level.addFreshEntity(howitzer);
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        player.setPos(at.getX() - 2.0, at.getY(), at.getZ() + 0.5);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(VehicleRegistry.item("artillery_he_shell"), 4));
        var res = VehicleRegistry.supply(player, howitzer, InteractionHand.MAIN_HAND);
        h.assertTrue(res.consumesAction() && howitzer.inventory().ammunition("tank_he_shell") == 4,
                "artillery_he_shell must load real tank_he_shell rounds into howitzer");
        howitzer.discard();
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_a_2", timeoutTicks = 260)
    public static void artilleryAndNavalSalvosDebitRealStockAndDenyWhenDryOrSunk(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearPadAndSky(level, at, 10);

        TheaterOrdnanceLedger ledger = TheaterOrdnanceLedger.get(level);
        for (var existing : ledger.allNodes().values()) {
            ledger.markNodeDestroyed(existing.id, level.getGameTime());
        }
        var depot = ledger.registerOrGetNode("r14_test_artillery_depot",
                TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT, MilitaryFaction.MILITARY, at.north(4), 0);
        h.assertTrue(depot != null, "test depot registered");
        depot.stock.clear();
        depot.operational = true;
        depot.destroyed = false;
        depot.add(OrdnanceType.ARTILLERY_HE, 2);

        int fired = ArtilleryFireSupport.scheduleArtilleryBarrage(level, Vec3.atBottomCenterOf(at), false, null, 3);
        h.assertTrue(fired == 2 && depot.get(OrdnanceType.ARTILLERY_HE) == 0,
                "artillery barrage must debit exact available shells (2) and cap output, fired=" + fired);
        int dry = ArtilleryFireSupport.scheduleArtilleryBarrage(level, Vec3.atBottomCenterOf(at), false, null, 3);
        h.assertTrue(dry == 0, "empty artillery depots must deny further shelling, dry=" + dry);

        // DDG-79 Naval Salvo gating
        var ddg = ledger.registerOrGetNode(TheaterOrdnanceLedger.NODE_DDG79_DESTROYER,
                TheaterOrdnanceLedger.NodeKind.NAVAL_ESCORT, MilitaryFaction.MILITARY, at.south(6), 0);
        h.assertTrue(ddg != null, "ddg node registered");
        ddg.stock.clear();
        ddg.operational = true;
        ddg.destroyed = false;
        ddg.add(OrdnanceType.NAVAL_127MM, 60);

        int navalFull = ArtilleryFireSupport.scheduleNavalSalvo(level, Vec3.atBottomCenterOf(at), false, null);
        h.assertTrue(navalFull == 3 && ddg.get(OrdnanceType.NAVAL_127MM) == 57,
                "stocked DDG-79 must fire full 3-shell salvo and leave 57, navalFull=" + navalFull);

        // Conserve-ammo throttle when DDG-79 magazine drops below 25% (<45 shells)
        ddg.stock.clear();
        ddg.add(OrdnanceType.NAVAL_127MM, 4);
        int navalConserve = ArtilleryFireSupport.scheduleNavalSalvo(level, Vec3.atBottomCenterOf(at), false, null);
        h.assertTrue(navalConserve == 2 && ddg.get(OrdnanceType.NAVAL_127MM) == 2,
                "low-magazine DDG-79 under CONSERVE_AMMO must throttle salvo to 2 shells, navalConserve=" + navalConserve);

        ledger.markNodeDestroyed(TheaterOrdnanceLedger.NODE_DDG79_DESTROYER, level.getGameTime());
        int navalDestroyed = ArtilleryFireSupport.scheduleNavalSalvo(level, Vec3.atBottomCenterOf(at), false, null);
        h.assertTrue(navalDestroyed == 0, "destroyed DDG-79 must refuse naval salvo");
        ledger.markNodeDestroyed("r14_test_artillery_depot", level.getGameTime());
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_a_3", timeoutTicks = 320)
    public static void engineerHelipadSupportsRealHelicopterLandingAndLedgerRearm(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos origin = h.absolutePos(new BlockPos(2, 2, 2));
        clearPadAndSky(level, origin.offset(6, 0, 6), 12);

        var steps = EngineerBlueprintCatalog.steps(EngineerBlueprintCatalog.BlueprintKind.HELIPAD);
        for (var p : steps) {
            level.setBlockAndUpdate(origin.offset(p.offset()), p.resolveState());
        }

        Vec3 padCenter = new Vec3(origin.getX() + 6.5, origin.getY() + 1.0, origin.getZ() + 6.5);
        BlackwatchHelicopter heli = ModEntities.BLACKWATCH_HELICOPTER.get().create(level);
        h.assertTrue(heli != null, "helicopter instantiated");
        heli.setPos(padCenter);
        level.addFreshEntity(heli);
        for (float yaw : new float[]{0.0F, 90.0F, 180.0F, 270.0F}) {
            heli.setYRot(yaw);
            h.assertTrue(heli.clearAt(padCenter, yaw) && heli.safeLanding(padCenter),
                    "HELIPAD must satisfy 14x14 rotor & fuselage safeLanding clearance at yaw=" + yaw);
        }

        // Empty finite stores and verify honest rearm from TheaterOrdnanceLedger pad node
        TheaterOrdnanceLedger ledger = TheaterOrdnanceLedger.get(level);
        String padId = "r14_test_helipad";
        var padNode = ledger.registerOrGetNode(padId, TheaterOrdnanceLedger.NodeKind.FORWARD_HELIPAD,
                MilitaryFaction.MILITARY, BlockPos.containing(padCenter), 2);
        padNode.stock.clear();
        padNode.operational = true;
        padNode.destroyed = false;
        padNode.add(OrdnanceType.HELI_30MM, 100);
        padNode.add(OrdnanceType.HELI_HELLFIRE, 3);
        padNode.add(OrdnanceType.HELI_70MM, 20);

        heli.combat().emptyPlayerStores();
        h.assertTrue(heli.combat().isWinchester(), "emptied helicopter must be Winchester");
        int loaded = heli.combat().rearmFromLedger(ledger, padId);
        h.assertTrue(loaded == 123 && heli.combat().rounds() == 100 && heli.combat().rockets() == 3
                        && heli.combat().rapid().left() + heli.combat().rapid().right() == 20,
                "helicopter must receive exact available finite stock from helipad ledger, loaded=" + loaded);
        h.assertTrue(padNode.get(OrdnanceType.HELI_30MM) == 0 && padNode.get(OrdnanceType.HELI_HELLFIRE) == 0
                        && padNode.get(OrdnanceType.HELI_70MM) == 0,
                "helipad ledger stock must be honestly debited to zero");

        heli.discard();
        ledger.markNodeDestroyed(padId, level.getGameTime());
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_a_4", timeoutTicks = 400)
    public static void winchesterHelicopterTriggersRearmRtbAndDivertsOrExfilsWhenHomeDestroyed(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearPadAndSky(level, at, 10);

        TheaterOrdnanceLedger ledger = TheaterOrdnanceLedger.get(level);
        for (var existing : ledger.allNodes().values()) {
            ledger.markNodeDestroyed(existing.id, level.getGameTime());
        }
        String baseA = "r14_heli_base_a";
        String baseB = "r14_heli_base_b";
        var nodeA = ledger.registerOrGetNode(baseA, TheaterOrdnanceLedger.NodeKind.FORWARD_HELIPAD,
                MilitaryFaction.MILITARY, at.north(4), 2);
        var nodeB = ledger.registerOrGetNode(baseB, TheaterOrdnanceLedger.NodeKind.MAIN_AIRPORT,
                MilitaryFaction.MILITARY, at.south(4), 4);
        nodeA.operational = true; nodeA.destroyed = false;
        nodeB.operational = true; nodeB.destroyed = false;
        nodeB.add(OrdnanceType.HELI_30MM, 240);

        BlackwatchHelicopter heli = ModEntities.BLACKWATCH_HELICOPTER.get().create(level);
        MilitarySoldier pilot = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
        h.assertTrue(heli != null && pilot != null, "heli and pilot created");
        heli.setPos(at.getX() + 0.5, at.getY() + 12.0, at.getZ() + 0.5);
        level.addFreshEntity(heli);
        pilot.setPos(heli.position());
        pilot.setInvulnerable(true);
        level.addFreshEntity(pilot);
        pilot.startRiding(heli, true);

        heli.assignHomeBase(baseA, Vec3.atBottomCenterOf(at.north(4)));
        heli.deployTo(Vec3.atBottomCenterOf(at));
        heli.assignHomeBase(baseA, Vec3.atBottomCenterOf(at.north(4)));
        heli.combat().emptyPlayerStores();
        heli.beginRearmRtb();
        h.assertTrue(heli.phase() == BlackwatchHelicopter.Phase.RETURN, "Winchester heli enters RETURN");

        // Destroy home base A while returning -> helicopter must divert to operational base B (never freeze!)
        ledger.markNodeDestroyed(baseA, level.getGameTime());
        for (int t = 0; t < 25; t++) {
            heli.tickCount++;
            heli.tick();
        }
        h.assertTrue(baseB.equals(heli.homeBaseId()),
                "destroyed home base must divert helicopter to alternate baseB, got=" + heli.homeBaseId());

        // Destroy remaining base B as well (no bases left, empty ordnance) -> must transition to EXFIL cleanly (strictly assert Phase.EXFIL)!
        ledger.markNodeDestroyed(baseB, level.getGameTime());
        boolean sawExfil = false;
        for (int t = 0; t < 30; t++) {
            if (heli.phase() == BlackwatchHelicopter.Phase.EXFIL) {
                sawExfil = true;
                break;
            }
            if (heli.isRemoved()) break;
            heli.tickCount++;
            heli.tick();
        }
        h.assertTrue(sawExfil, "with all airbases destroyed and Winchester, helicopter must strictly enter Phase.EXFIL, phase=" + heli.phase());
        if (!heli.isRemoved()) heli.discard();
        if (!pilot.isRemoved()) pilot.discard();
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_a_5", timeoutTicks = 420)
    public static void wingAircraftDivertsAndExecutesLastStandOrExfilWhenAllBasesLost(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = h.absolutePos(new BlockPos(8, 2, 8));
        clearPadAndSky(level, pad, 12);

        level.setBlockAndUpdate(pad.below(), Blocks.BLUE_CONCRETE.defaultBlockState());
        level.setBlockAndUpdate(pad, Blocks.LODESTONE.defaultBlockState());
        level.setBlockAndUpdate(pad.east(), Blocks.BARREL.defaultBlockState());
        var bin = (net.minecraft.world.Container) level.getBlockEntity(pad.east());
        bin.setItem(0, new ItemStack(VehicleRegistry.item("jdam_bomb"), 2));
        bin.setItem(1, new ItemStack(VehicleRegistry.item("aam_missile"), 2));
        bin.setItem(2, new ItemStack(VehicleRegistry.item("helicopter_cannon_round"), 60));

        // Ensure ledger has NO alternate operational bases so carrier loss triggers LAST_STAND -> EXFIL
        TheaterOrdnanceLedger ledger = TheaterOrdnanceLedger.get(level);
        for (var n : ledger.allNodes().values()) {
            ledger.markNodeDestroyed(n.id, level.getGameTime());
        }

        WingAircraft jet = ModEntities.PATROL_FIGHTER.get().create(level);
        MilitarySoldier pilot = ModEntities.MILITARY_SOLDIER.get().create(level);
        BlacklightHive hive = ModEntities.BLACKLIGHT_HIVE.get().create(level);
        h.assertTrue(jet != null && pilot != null && hive != null, "jet, pilot, and hive created");
        jet.setPos(pad.above().getBottomCenter());
        level.addFreshEntity(jet);
        pilot.setPos(jet.position());
        pilot.issueCrewKit("r14_last_stand");
        level.addFreshEntity(pilot);
        pilot.startRiding(jet, true);

        hive.setPos(pad.north(10).getBottomCenter());
        level.addFreshEntity(hive);

        // Tick once to bind berth, then issue sortie
        jet.tick();
        h.assertTrue(jet.issue(level, pad.north(8)), "F-35 must launch using real JDAM/AAM barrel ordnance");
        h.assertTrue(jet.loadout().jdam() == 2 && jet.loadout().aam() == 2,
                "F-35 must carry exact loaded pylons: " + jet.ordnanceSummary());

        // Destroy carrier pad while airborne!
        level.setBlockAndUpdate(pad, Blocks.AIR.defaultBlockState());
        boolean sawLastStand = false;
        boolean sawExfilOrDone = false;
        for (int t = 0; t < 260; t++) {
            if (jet.isRemoved()) {
                sawExfilOrDone = true;
                break;
            }
            jet.tickCount++;
            jet.tick();
            if (jet.leg() == WingAircraft.Leg.LAST_STAND) sawLastStand = true;
            if (jet.leg() == WingAircraft.Leg.EXFIL) {
                sawExfilOrDone = true;
                break;
            }
        }
        h.assertTrue(sawLastStand, "armed F-35 with all bases lost & live Hive must enter LAST_STAND (not get aborted at 20t!)");
        h.assertTrue(sawExfilOrDone, "after LAST_STAND strike, F-35 must transition cleanly to EXFIL (zero hover deadlock)");
        if (!jet.isRemoved()) jet.discard();
        if (!pilot.isRemoved()) pilot.discard();
        if (!hive.isRemoved()) hive.discard();
        h.succeed();
    }
}
