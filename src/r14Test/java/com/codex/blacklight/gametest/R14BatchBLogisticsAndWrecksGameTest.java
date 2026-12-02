package com.codex.blacklight.gametest;

import com.codex.blacklight.city.PersistentDisasterSiteLedger;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.ChoirMind;
import com.codex.blacklight.entity.CivilianVehicle;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.FieldMedicalEvacSystem;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.logistics.AmmoDepotCookoffSystem;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.EscortTier;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.SupplyCorridor;
import com.codex.blacklight.military.logistics.LogisticsInterdictionAI;
import com.codex.blacklight.military.logistics.OrdnanceType;
import com.codex.blacklight.military.logistics.TheaterLogisticsNetwork;
import com.codex.blacklight.military.logistics.TheaterOrdnanceLedger;
import com.codex.blacklight.registry.ModEntities;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class R14BatchBLogisticsAndWrecksGameTest {

    private static void clearFlatPad(ServerLevel level, BlockPos center, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                level.setBlockAndUpdate(center.offset(dx, -1, dz), Blocks.GRAY_CONCRETE.defaultBlockState());
                for (int dy = 0; dy <= 16; dy++) {
                    level.setBlockAndUpdate(center.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_b_1", timeoutTicks = 320)
    public static void landAndSeaShipmentsDeliverToLedgerAndBackhaulWoundedSoldiers(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatPad(level, at, 10);

        TheaterOrdnanceLedger ledger = TheaterOrdnanceLedger.get(level);
        for (var n : ledger.allNodes().values()) {
            ledger.markNodeDestroyed(n.id, level.getGameTime());
        }
        String depotId = "r14_b_front_depot";
        var depot = ledger.registerOrGetNode(depotId, TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT,
                MilitaryFaction.MILITARY, at, 0);
        depot.stock.clear();
        depot.operational = true;
        depot.destroyed = false;

        TheaterLogisticsNetwork net = TheaterLogisticsNetwork.get(level);
        net.clearAllForTest(level);
        int deliveredBefore = net.totalDeliveredShipments();
        var landShip = net.dispatchShipment(level, depotId, "land");
        h.assertTrue(landShip != null && landShip.corridor.land && landShip.totalCargoCount() > 0,
                "Land highway shipment must dispatch with positive ordnance cargo");
        // Shorten waypoints into the loaded arena for fast deterministic offscreen delivery verification
        landShip.waypoints.clear();
        landShip.waypoints.add(at.west(6));
        landShip.waypoints.add(at);
        landShip.waypointIndex = 0;
        landShip.currentPos = at.west(6);
        net.tickSimulationStep(level, level.getGameTime() + 40L, List.of());
        h.assertTrue(net.totalDeliveredShipments() == deliveredBefore + 1
                        && depot.get(OrdnanceType.INFANTRY_AMMO) >= 300
                        && depot.get(OrdnanceType.ARTILLERY_HE) >= 18,
                "Land shipment delivery must deposit real ordnance into TheaterOrdnanceLedger");

        // Sea Ro-Ro/Barge shipment delivers double maritime ordnance manifest
        int ammoBeforeSea = depot.get(OrdnanceType.INFANTRY_AMMO);
        var seaShip = net.dispatchShipment(level, depotId, "sea");
        h.assertTrue(seaShip != null && !seaShip.corridor.land && seaShip.corridor != SupplyCorridor.AIR_VERTREP,
                "Sea maritime shipment must dispatch via port/harbor corridor");
        seaShip.waypoints.clear();
        seaShip.waypoints.add(at.south(6));
        seaShip.waypoints.add(at);
        seaShip.waypointIndex = 0;
        seaShip.currentPos = at.south(6);
        net.tickSimulationStep(level, level.getGameTime() + 80L, List.of());
        h.assertTrue(depot.get(OrdnanceType.INFANTRY_AMMO) >= ammoBeforeSea + 600,
                "Sea Ro-Ro shipment must deposit 2x maritime cargo into ledger");

        // Backhaul CASEVAC boarding test on a real supply truck
        MilitaryVehicle truck = ModEntities.MILITARY_TRUCK.get().create(level);
        MilitarySoldier wounded = ModEntities.MILITARY_SOLDIER.get().create(level);
        h.assertTrue(truck != null && wounded != null, "Supply truck and wounded soldier created");
        truck.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        level.addFreshEntity(truck);
        wounded.moveTo(at.getX() + 3.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        wounded.setHealth(wounded.getMaxHealth() * 0.45F);
        wounded.getPersistentData().putLong(FieldMedicalEvacSystem.TAG_AWAITING_CASEVAC_SINCE, level.getGameTime());
        level.addFreshEntity(wounded);

        int boarded = TheaterLogisticsNetwork.boardBackhaulCasualties(level, truck);
        h.assertTrue(boarded == 1 && wounded.isPassenger() && wounded.getVehicle() == truck
                        && wounded.getPersistentData().getBoolean(FieldMedicalEvacSystem.TAG_CASEVAC_PASSENGER),
                "Returning supply truck must board nearby wounded soldier for Backhaul CASEVAC");

        wounded.stopRiding();
        wounded.discard();
        truck.discard();
        net.clearAllForTest(level);
        ledger.markNodeDestroyed(depotId, level.getGameTime());
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_b_2", timeoutTicks = 300)
    public static void ammoDepotCookoffShattersCratesScorchesRoadWithoutCrateringAndZeroesStock(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatPad(level, at, 10);

        // Place depot barrel, glass pane window, concrete road surface, and a structural pillar above
        BlockPos barrelPos = at.east(1);
        BlockPos glassPos = at.west(1).above(1);
        BlockPos structuralWall = at.north(2).above(2);
        level.setBlockAndUpdate(barrelPos, Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(glassPos, Blocks.GLASS_PANE.defaultBlockState());
        level.setBlockAndUpdate(structuralWall, Blocks.IRON_BLOCK.defaultBlockState());

        TheaterOrdnanceLedger ledger = TheaterOrdnanceLedger.get(level);
        String depotId = "r14_b_cookoff_depot";
        var depot = ledger.registerOrGetNode(depotId, TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT,
                MilitaryFaction.MILITARY, at, 0);
        depot.stock.clear();
        depot.operational = true;
        depot.destroyed = false;
        depot.depotIntegrity = 100;
        depot.add(OrdnanceType.ARTILLERY_HE, 36);
        depot.add(OrdnanceType.JDAM_BOMB, 8);
        depot.add(OrdnanceType.INFANTRY_AMMO, 600);

        // Adjacent second stocked depot 4m away to verify sympathetic chain-reaction without ConcurrentModificationException!
        String chainId = "r14_b_chain_depot";
        var chainDepot = ledger.registerOrGetNode(chainId, TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT,
                MilitaryFaction.MILITARY, at.north(4), 0);
        chainDepot.stock.clear();
        chainDepot.operational = true;
        chainDepot.destroyed = false;
        chainDepot.depotIntegrity = 40;
        chainDepot.add(OrdnanceType.ARTILLERY_HE, 12);

        boolean ignited = AmmoDepotCookoffSystem.triggerNodeCookoff(level, depotId);
        h.assertTrue(ignited && depot.destroyed && depot.totalOrdnance() == 0,
                "Igniting stocked depot must immediately zero ledger ordnance and schedule cook-off");

        // Dry depot must NOT trigger explosive cook-off and must NOT be silently destroyed on refusal
        String dryId = "r14_b_dry_depot";
        var dryDepot = ledger.registerOrGetNode(dryId, TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT,
                MilitaryFaction.MILITARY, at.south(9), 0);
        dryDepot.stock.clear();
        dryDepot.operational = true;
        dryDepot.destroyed = false;
        h.assertFalse(AmmoDepotCookoffSystem.triggerNodeCookoff(level, dryId),
                "Dry depot must never produce explosive cook-off");
        h.assertTrue(!dryDepot.destroyed && dryDepot.operational,
                "Refused cook-off command on dry depot must not silently destroy it");

        // Wait 65 ticks past the 40-tick warning stage + main blast + early secondaries
        h.runAfterDelay(65, () -> {
            h.assertTrue(chainDepot.destroyed && chainDepot.totalOrdnance() == 0,
                    "Adjacent stocked depot within blast radius must chain-react cleanly without CME");
            h.assertTrue(level.isEmptyBlock(barrelPos) || level.getBlockState(barrelPos).is(Blocks.FIRE),
                    "Depot barrel must shatter in sympathetic cook-off, got=" + level.getBlockState(barrelPos));
            h.assertTrue(level.isEmptyBlock(glassPos) || level.getBlockState(glassPos).is(Blocks.FIRE),
                    "Nearby glass window must shatter in cook-off, got=" + level.getBlockState(glassPos));
            h.assertTrue(level.getBlockState(structuralWall).is(Blocks.IRON_BLOCK),
                    "Load-bearing structural blocks must NOT collapse during cook-off");
            // Verify pavement scorched without digging crater holes into roadbed!
            int scorched = 0;
            int craterHoles = 0;
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    var st = level.getBlockState(at.offset(dx, -1, dz));
                    if (st.isAir()) craterHoles++;
                    if (st.is(Blocks.BLACKSTONE) || st.is(Blocks.BASALT) || st.is(Blocks.COBBLED_DEEPSLATE)) scorched++;
                }
            }
            h.assertTrue(craterHoles == 0, "Cook-off must NOT carve impassable road craters, holes=" + craterHoles);
            h.assertTrue(scorched > 0, "Cook-off must scorch concrete road surface around depot, scorched=" + scorched);
            ledger.markNodeDestroyed(dryId, level.getGameTime());
            h.succeed();
        });
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_b_3", timeoutTicks = 280)
    public static void organicSmartInfectedAmbushRalliesExistingMobsSpikesDangerAndReroutesToSea(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatPad(level, at, 10);

        ChoirMind choir = ModEntities.CHOIR_ARBITER.get().create(level);
        BlacklightCommonInfected z1 = ModEntities.COMMON_INFECTED.get().create(level);
        BlacklightCommonInfected z2 = ModEntities.COMMON_INFECTED.get().create(level);
        h.assertTrue(choir != null && z1 != null && z2 != null, "Smart ChoirMind and existing infected created");
        choir.moveTo(at.getX() + 4.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        z1.moveTo(at.getX() + 6.5, at.getY(), at.getZ() + 1.5, 0.0F, 0.0F);
        z2.moveTo(at.getX() + 5.5, at.getY(), at.getZ() - 1.5, 0.0F, 0.0F);
        level.addFreshEntity(choir);
        level.addFreshEntity(z1);
        level.addFreshEntity(z2);

        AABB scan = new AABB(at).inflate(24.0);
        int infectedBefore = level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, scan).size();
        int rallied = LogisticsInterdictionAI.alertOrganicAmbush(level, Vec3.atBottomCenterOf(at),
                Vec3.atBottomCenterOf(at.west(8)), 32.0);
        int infectedAfter = level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, scan).size();

        h.assertTrue(rallied >= 3, "ChoirMind must organically rally itself + nearby free infected, rallied=" + rallied);
        h.assertTrue(infectedAfter == infectedBefore,
                "Pure organic interdiction must spawn ZERO scripted zombies, before=" + infectedBefore + " after=" + infectedAfter);

        // Spike all 4 land highway corridors to critical ambush danger -> network must reroute to sea corridor & escalate escorts!
        TheaterOrdnanceLedger ledger = TheaterOrdnanceLedger.get(level);
        String depotId = "r14_b_reroute_depot";
        var depot = ledger.registerOrGetNode(depotId, TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT,
                MilitaryFaction.MILITARY, at, 0);
        depot.stock.clear();
        depot.operational = true;
        depot.destroyed = false;

        TheaterLogisticsNetwork net = TheaterLogisticsNetwork.get(level);
        net.clearAllForTest(level);
        for (SupplyCorridor c : SupplyCorridor.values()) {
            if (c.land) net.recordAmbushDanger(c, at, 96);
        }
        var rerouted = net.dispatchShipment(level, depotId, null);
        h.assertTrue(rerouted != null && !rerouted.corridor.land,
                "Critical ambush danger across land highways must automatically shift resupply to maritime sea lane");

        // Escalation check on medium-high sea danger
        net.recordAmbushDanger(SupplyCorridor.SEA_PORT_BARGE, at, 60);
        net.recordAmbushDanger(SupplyCorridor.SEA_HARBOR_RORO, at, 60);
        String depot2Id = "r14_b_escort_depot";
        var depot2 = ledger.registerOrGetNode(depot2Id, TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT,
                MilitaryFaction.MILITARY, at.east(4), 0);
        depot2.operational = true;
        depot2.destroyed = false;
        var heavy = net.dispatchShipment(level, depot2Id, "sea");
        h.assertTrue(heavy != null && heavy.escortTier == EscortTier.HEAVY_ARMOR_AND_AIR_COVER,
                "High ambush danger must escalate convoy escort tier to HEAVY_ARMOR_AND_AIR_COVER");

        choir.discard();
        z1.discard();
        z2.discard();
        net.clearAllForTest(level);
        ledger.markNodeDestroyed(depotId, level.getGameTime());
        ledger.markNodeDestroyed(depot2Id, level.getGameTime());
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_b_4", timeoutTicks = 280)
    public static void combatConvoyLossCooksOffWhileDehydrationDoesNotCountAsLoss(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatPad(level, at, 10);

        TheaterOrdnanceLedger ledger = TheaterOrdnanceLedger.get(level);
        String depotId = "r14_b_loss_depot";
        var depot = ledger.registerOrGetNode(depotId, TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT,
                MilitaryFaction.MILITARY, at, 0);
        depot.operational = true;
        depot.destroyed = false;

        TheaterLogisticsNetwork net = TheaterLogisticsNetwork.get(level);
        net.clearAllForTest(level);
        var ship = net.dispatchShipment(level, depotId, "land");
        h.assertTrue(ship != null, "Shipment dispatched");
        ship.waypoints.clear();
        ship.waypoints.add(at);
        ship.waypoints.add(at.east(8));
        ship.currentPos = at;

        int lostBefore = net.totalLostShipments();
        h.assertTrue(net.forceHydrateShipment(level, ship.id), "Shipment hydrated cleanly on flat arena");
        // Simulate viewer departure -> dehydration must NOT count as combat loss!
        net.tickSimulationStep(level, level.getGameTime() + 40L, List.of());
        h.assertTrue(!ship.hydrated && net.totalLostShipments() == lostBefore,
                "Player departure dehydration must NOT count as combat loss or trigger cargo cook-off");

        // Re-hydrate and destroy the cargo truck in combat -> must increment loss, spike danger, & ignite cargo cook-off!
        h.assertTrue(net.forceHydrateShipment(level, ship.id), "Shipment re-hydrated cleanly");
        MilitaryVehicle truck = (MilitaryVehicle) level.getEntity(ship.cargoTruckUuid);
        h.assertTrue(truck != null, "Hydrated cargo truck exists");
        int dangerBefore = net.corridorDanger(ship.corridor);
        int cookoffsBefore = AmmoDepotCookoffSystem.activeCookoffCount(level);
        truck.hurt(level.damageSources().explosion(null, null), 10000.0F);
        h.assertTrue(net.totalLostShipments() == lostBefore + 1,
                "Combat destruction of cargo truck must increment totalLostShipments");
        h.assertTrue(net.corridorDanger(ship.corridor) > dangerBefore,
                "Combat loss of convoy must spike corridor ambush danger");
        h.assertTrue(AmmoDepotCookoffSystem.activeCookoffCount(level) > cookoffsBefore,
                "Combat loss of loaded ammo truck must ignite vehicle cargo cook-off");

        net.clearAllForTest(level);
        ledger.markNodeDestroyed(depotId, level.getGameTime());
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_b_5", timeoutTicks = 300)
    public static void persistentDisasterWrecksSurviveLongDurationDehydrationRehydrationAndSaveLoad(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatPad(level, at, 8);

        PersistentDisasterSiteLedger ledger = PersistentDisasterSiteLedger.get(level);
        ledger.clearWrecksInRadius(level, at, 32.0);

        CivilianVehicle car = ModEntities.CIVILIAN_VEHICLE.get().create(level);
        h.assertTrue(car != null, "CivilianVehicle instantiated");
        car.configure(CivilianVehicle.Variant.EVAC_BUS, 2, true);
        car.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 42.0F, 0.0F);
        level.addFreshEntity(car);
        car.hurt(level.damageSources().explosion(null, null), 1000.0F);
        h.assertTrue(car.isWrecked(), "Fatal blast must transition CivilianVehicle into wrecked state");
        UUID siteId = ledger.registerCivilianWreck(level, car);
        h.assertTrue(siteId != null && ledger.site(siteId) != null, "Wreck registered permanently in SavedData");
        float expectedRoll = car.wreckRoll();

        // Simulate 10,000 ticks elapsed + viewer leaves (>96m via empty anchors) -> lossless dehydration + blackstone slab marker!
        long farFuture = level.getGameTime() + 10000L;
        ledger.tickDualLayerSync(level, farFuture, List.of());
        var site = ledger.site(siteId);
        h.assertTrue(site != null && !site.hydrated && car.isRemoved(),
                "Wreck entity must cleanly dehydrate when viewer departs while preserving SavedData record");
        h.assertTrue(site.staticMarkerPos != null && level.getBlockState(site.staticMarkerPos).is(Blocks.POLISHED_BLACKSTONE_SLAB),
                "Dehydrated wreck must place lightweight charred roadblock marker");

        // Verify NBT save/load roundtrip preserves exact site geometry, variant & cooldown metadata
        CompoundTag saved = ledger.save(new CompoundTag(), level.registryAccess());
        PersistentDisasterSiteLedger reloaded = PersistentDisasterSiteLedger.load(saved, level.registryAccess());
        var reloadedSite = reloaded.site(siteId);
        h.assertTrue(reloadedSite != null
                        && reloadedSite.variantOrdinal == CivilianVehicle.Variant.EVAC_BUS.ordinal()
                        && Math.abs(reloadedSite.yaw - 42.0F) < 0.01F
                        && Math.abs(reloadedSite.wreckRoll - expectedRoll) < 0.01F,
                "SavedData NBT roundtrip must preserve wreck variant, yaw, and roll losslessly");

        // Viewer returns after 10,000 ticks -> exact rehydration as cooled charred permanent hulk (fire == 0), marker removed!
        ledger.tickDualLayerSync(level, farFuture + 2000L, List.of(Vec3.atBottomCenterOf(at)));
        h.assertTrue(site.hydrated && site.activeEntityId != null, "Returning viewer must rehydrate persistent wreck");
        CivilianVehicle restored = (CivilianVehicle) level.getEntity(site.activeEntityId);
        h.assertTrue(restored != null && restored.isWrecked()
                        && restored.variant() == CivilianVehicle.Variant.EVAC_BUS
                        && restored.wreckFireRemaining() == 0
                        && Math.abs(restored.wreckRoll() - expectedRoll) < 0.01F,
                "Rehydrated wreck must preserve variant & roll and advance fire cooldown cleanly to permanent cooled hulk");
        h.assertTrue(site.staticMarkerPos == null && level.isEmptyBlock(at),
                "Static marker must be cleanly removed upon entity rehydration");

        // Explicit clearing removes BOTH SavedData record and live entity!
        int cleared = ledger.clearWrecksInRadius(level, at, 12.0);
        h.assertTrue(cleared == 1 && ledger.site(siteId) == null && restored.isRemoved(),
                "Explicit engineer/salvage clear must remove both SavedData record and live wreck entity");
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_b_6", timeoutTicks = 280)
    public static void cookoffConfigToggleAndSneakPickaxeSalvageRespectModeGuards(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatPad(level, at, 8);

        // 1) Verify Sneak + Pickaxe salvage clears both entity and SavedData record in Survival, but is denied when mayBuild is false!
        PersistentDisasterSiteLedger wLedger = PersistentDisasterSiteLedger.get(level);
        wLedger.clearWrecksInRadius(level, at, 24.0);
        CivilianVehicle car = ModEntities.CIVILIAN_VEHICLE.get().create(level);
        h.assertTrue(car != null, "CivilianVehicle created");
        car.configure(CivilianVehicle.Variant.SEDAN, 0, true);
        car.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        level.addFreshEntity(car);
        car.hurt(level.damageSources().explosion(null, null), 1000.0F);
        UUID wid = wLedger.registerCivilianWreck(level, car);
        h.assertTrue(wid != null && wLedger.site(wid) != null, "Wreck registered");

        var fakePlayer = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        fakePlayer.setPos(at.getX() + 2.0, at.getY(), at.getZ() + 0.5);
        fakePlayer.setShiftKeyDown(true);
        fakePlayer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE));
        fakePlayer.getAbilities().mayBuild = false;
        fakePlayer.getAbilities().instabuild = false;
        var denied = car.interact(fakePlayer, net.minecraft.world.InteractionHand.MAIN_HAND);
        h.assertTrue(denied == net.minecraft.world.InteractionResult.FAIL && !car.isRemoved() && wLedger.site(wid) != null,
                "Adventure/no-build player must NOT be able to salvage permanent disaster wrecks");

        fakePlayer.getAbilities().mayBuild = true;
        var salvaged = car.interact(fakePlayer, net.minecraft.world.InteractionHand.MAIN_HAND);
        h.assertTrue(salvaged == net.minecraft.world.InteractionResult.CONSUME && car.isRemoved() && wLedger.site(wid) == null,
                "Survival Sneak+Pickaxe salvage must remove both live wreck entity and SavedData record");
        fakePlayer.setShiftKeyDown(false);
        fakePlayer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);

        // 1b) Verify 3-hit left-click hurt() salvage also enforces mayBuild & clears SavedData (zero respawn/iron exploit!)
        CivilianVehicle car2 = ModEntities.CIVILIAN_VEHICLE.get().create(level);
        h.assertTrue(car2 != null, "Second CivilianVehicle created");
        car2.configure(CivilianVehicle.Variant.TAXI, 1, true);
        car2.moveTo(at.getX() + 3.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        level.addFreshEntity(car2);
        car2.hurt(level.damageSources().explosion(null, null), 1000.0F);
        UUID wid2 = wLedger.registerCivilianWreck(level, car2);
        h.assertTrue(wid2 != null && wLedger.site(wid2) != null, "Second wreck registered");
        fakePlayer.setGameMode(net.minecraft.world.level.GameType.ADVENTURE);
        fakePlayer.getAbilities().mayBuild = false;
        h.assertFalse(car2.hurt(level.damageSources().playerAttack(fakePlayer), 2.0F),
                "Adventure/no-build player must be blocked from left-click wreck salvage");
        fakePlayer.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        h.assertTrue(car2.hurt(level.damageSources().playerAttack(fakePlayer), 2.0F),
                "Creative/build-allowed player left-click salvage must succeed");
        h.assertTrue(car2.isRemoved() && wLedger.site(wid2) == null,
                "Left-click wreck salvage must clear PersistentDisasterSiteLedger so wreck never respawns");
        fakePlayer.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);

        // 2) Verify CityConfig.AMMO_COOKOFF_BLOCK_DAMAGE = false keeps depot barrel & concrete untouched during cook-off!
        BlockPos barrelPos = at.east(1);
        level.setBlockAndUpdate(barrelPos, Blocks.BARREL.defaultBlockState());
        TheaterOrdnanceLedger ledger = TheaterOrdnanceLedger.get(level);
        String id = "r14_b_nodmg_depot";
        var depot = ledger.registerOrGetNode(id, TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT,
                MilitaryFaction.MILITARY, at, 0);
        depot.stock.clear();
        depot.operational = true;
        depot.destroyed = false;
        depot.add(OrdnanceType.ARTILLERY_HE, 16);

        boolean prevFlag = com.codex.blacklight.city.CityConfig.AMMO_COOKOFF_BLOCK_DAMAGE.get();
        com.codex.blacklight.city.CityConfig.AMMO_COOKOFF_BLOCK_DAMAGE.set(false);
        h.assertTrue(AmmoDepotCookoffSystem.triggerNodeCookoff(level, id), "Cook-off ignited with block damage disabled");
        h.runAfterDelay(55, () -> {
            try {
                h.assertTrue(level.getBlockState(barrelPos).is(Blocks.BARREL),
                        "When AMMO_COOKOFF_BLOCK_DAMAGE is false, depot barrel must remain intact");
                h.assertTrue(level.getBlockState(at.below()).is(Blocks.GRAY_CONCRETE),
                        "When AMMO_COOKOFF_BLOCK_DAMAGE is false, pavement must remain unscorched");
            } finally {
                com.codex.blacklight.city.CityConfig.AMMO_COOKOFF_BLOCK_DAMAGE.set(prevFlag);
            }
            h.succeed();
        });
    }

    @GameTest(template = "blackwatch_arena", batch = "r14_b_7", timeoutTicks = 280)
    public static void excessWrecksBeyondBudgetCapDehydrateLosslesslyWithoutDeletingRecords(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(8, 2, 8));
        clearFlatPad(level, at, 10);

        PersistentDisasterSiteLedger ledger = PersistentDisasterSiteLedger.get(level);
        ledger.clearWrecksInRadius(level, at, 64.0);
        int baseTotal = ledger.totalSites();

        // Spawn 26 distinct wrecked vehicles spaced >= 2m apart inside arena
        for (int i = 0; i < 26; i++) {
            int gx = (i % 6) * 3 - 7;
            int gz = (i / 6) * 3 - 7;
            CivilianVehicle car = ModEntities.CIVILIAN_VEHICLE.get().create(level);
            h.assertTrue(car != null, "Car " + i + " instantiated");
            car.configure(CivilianVehicle.Variant.SEDAN, i % 4, true);
            car.moveTo(at.getX() + gx + 0.5, at.getY(), at.getZ() + gz + 0.5, i * 12.0F, 0.0F);
            level.addFreshEntity(car);
            car.hurt(level.damageSources().explosion(null, null), 1000.0F);
            h.assertTrue(ledger.registerCivilianWreck(level, car) != null, "Wreck " + i + " registered");
        }
        // Viewer sits 55m away (>44m non-pop threshold, <76m hydrate radius) -> cap dehydrates excess down to <=24!
        Vec3 farAnchor = new Vec3(at.getX() + 55.0, at.getY(), at.getZ());
        ledger.tickDualLayerSync(level, level.getGameTime() + 80L, List.of(farAnchor));
        h.assertTrue(ledger.hydratedCount() <= PersistentDisasterSiteLedger.MAX_HYDRATED_WRECKS,
                "Active hydrated wrecks must cap at <=24, got=" + ledger.hydratedCount());
        h.assertTrue(ledger.totalSites() >= baseTotal + 26,
                "All 26 disaster wreck records must remain permanently preserved in SavedData, total=" + ledger.totalSites());

        ledger.clearWrecksInRadius(level, at, 32.0);
        h.succeed();
    }
}
