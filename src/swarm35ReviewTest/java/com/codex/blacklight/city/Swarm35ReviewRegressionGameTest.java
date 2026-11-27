package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.military.CasualtyRescueSystem;
import com.codex.blacklight.military.FrontlineLogisticsSystem;
import com.codex.blacklight.military.MilitaryLoadoutProfile;
import com.codex.blacklight.military.MilitaryRole;
import com.codex.blacklight.military.ReconFireNet;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.codex.blacklight.swarm.SwarmAlphaSynergy;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmFormationPlanner;
import com.codex.blacklight.swarm.SwarmRoster;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class Swarm35ReviewRegressionGameTest {

    private static ServerPlayer makeCommander(ServerLevel level, BlockPos at, String name) {
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), name));
        player.setPos(at.getBottomCenter());
        player.setGameMode(GameType.CREATIVE);
        level.addNewPlayer(player);
        var state = player.getData(ModAttachments.PLAYER_STATE);
        state.infect();
        state.setPrototypeMode(true);
        player.setData(ModAttachments.PLAYER_STATE, state);
        player.setData(ModAttachments.EVOLUTION_MILESTONES, new EvolutionMilestones(EvolutionMilestones.INFINITE));
        return player;
    }

    private static void flatStone(ServerLevel level, BlockPos center, int r) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                level.setBlockAndUpdate(center.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
                for (int dy = 0; dy <= 5; dy++) {
                    level.setBlockAndUpdate(center.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // P1-01: Pure ration truck must NOT rearm low-ammo soldier; real ammo truck reconciles & survives save/reload
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p1_01", timeoutTicks = 200)
    public static void p1_01_rationTruckDoesNotRearmAndAmmoTruckReconcilesAcrossReload(GameTestHelper h) {
        var level = h.getLevel();
        var data = MilitaryCampaignData.get(level);
        var at = h.absolutePos(new BlockPos(6, 2, 6));
        flatStone(level, at, 6);

        var truck = ModEntities.MILITARY_TRUCK.get().create(level);
        var soldier = ModEntities.MILITARY_SOLDIER.get().create(level);
        var line = new DistrictCampaign(at.west(3), truck.getUUID(), UUID.randomUUID(), UUID.randomUUID(), at.west(2));
        try {
            truck.setPos(at.getBottomCenter());
            soldier.setPos(at.east(3).getBottomCenter());
            soldier.setNoAi(true);
            soldier.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                    new ItemStack(com.codex.blacklight.firearms.FirearmsRegistry.weapon("military_rifle")));
            soldier.initializeWeapon();
            level.addFreshEntity(truck);
            level.addFreshEntity(soldier);

            // Case A: Pure ration truck (24 bread, 0 ammo)
            line.cargo = 24;
            line.ammoCargo = 0;
            truck.getPersistentData().putInt(DistrictOperations.CARGO, 24);
            truck.getPersistentData().putInt(DistrictOperations.AMMO_CARGO, 0);
            data.lines.add(line);

            int ammoBeforeA = soldier.reserveAmmo();
            int deficitBeforeA = soldier.ammoDeficit();
            h.assertTrue(deficitBeforeA >= 30, "Fixture soldier must need ammo (deficit=" + deficitBeforeA + ")");
            h.assertFalse(MilitaryCampaignData.hasConvoyAmmo(level, truck.getUUID()),
                    "Pure ration truck must report hasConvoyAmmo=false");
            truck.tickCount = 40 - Math.floorMod(truck.getId(), 40);
            FrontlineLogisticsSystem.onVehicleTick(new EntityTickEvent.Post(truck));
            h.assertTrue(soldier.reserveAmmo() == ammoBeforeA, "Pure ration truck must NOT increase soldier ammo");
            h.assertTrue(line.cargo == 24 && truck.getPersistentData().getInt(DistrictOperations.CARGO) == 24,
                    "Pure ration truck bread must remain untouched");

            // Case B: Real military ammo truck (16 bread + 120 rifle rounds)
            line.cargo = 16;
            line.ammoCargo = 120;
            truck.getPersistentData().putInt(DistrictOperations.CARGO, 16);
            truck.getPersistentData().putInt(DistrictOperations.AMMO_CARGO, 120);
            h.assertTrue(MilitaryCampaignData.hasConvoyAmmo(level, truck.getUUID()),
                    "Ammo truck must report hasConvoyAmmo=true");
            truck.tickCount = 80 - Math.floorMod(truck.getId(), 40);
            FrontlineLogisticsSystem.onVehicleTick(new EntityTickEvent.Post(truck));

            int gained = soldier.reserveAmmo() - ammoBeforeA;
            h.assertTrue(gained > 0 && gained <= 30, "Ammo truck must grant real rounds (gained=" + gained + ")");
            h.assertTrue(line.ammoCargo == 120 - gained && truck.getPersistentData().getInt(DistrictOperations.AMMO_CARGO) == 120 - gained,
                    "Ammo ledger and truck NBT must reconcile exactly: line=" + line.ammoCargo + " gained=" + gained);
            h.assertTrue(line.cargo == 16 && truck.getPersistentData().getInt(DistrictOperations.CARGO) == 16,
                    "Ammo resupply must NEVER consume bread rations");

            // Save/load round-trip preserves exact reconciled ammo without double-deduction
            var reloaded = DistrictCampaign.load(line.save());
            h.assertTrue(reloaded.ammoCargo == 120 - gained && reloaded.cargo == 16,
                    "Reloaded convoy must preserve exact post-resupply ammo and bread");

            // Case C (Codex R2 counterexample): Real mixed-faction route [Regular(watch=false), Blackwatch(watch=true)]
            // Departs to Blackwatch post -> draws 360 from Blackwatch -> partial rearm -> save/load -> delivers -> RTB returns leftover STRICTLY to Blackwatch!
            var server = level.getServer();
            var prevOutbreak = OutbreakData.get(server).save(new CompoundTag(), level.registryAccess());
            var prevRegArmy = data.theaters.get(false);
            var prevBwArmy = data.theaters.get(true);
            var depotPos = at.west(5);
            var regPostPos = at.north(4);
            var bwPostPos = at.east(5);
            var mixTruck = ModEntities.MILITARY_TRUCK.get().create(level);
            var mixDriver = ModEntities.MILITARY_SOLDIER.get().create(level);
            var mixBwSoldier = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
            var mixRegBystander = ModEntities.MILITARY_SOLDIER.get().create(level);
            var mixObserver = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "ConvoyObserver"));
            mixObserver.setPos(at.getBottomCenter());
            mixObserver.setGameMode(GameType.CREATIVE);
            level.addNewPlayer(mixObserver);
            UUID mixFleet = null;
            DistrictCampaign mixLine = null;
            try {
                OutbreakData.get(server).start(level.getGameTime());
                flatStone(level, at, 9);
                var regArmy = new TheaterArmy(false);
                var bwArmy = new TheaterArmy(true);
                data.theaters.put(false, regArmy);
                data.theaters.put(true, bwArmy);
                int regRoundsBefore = regArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()];
                int bwRoundsBefore = bwArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()];

                level.setBlockAndUpdate(depotPos, Blocks.BARREL.defaultBlockState());
                level.setBlockAndUpdate(regPostPos, Blocks.BARREL.defaultBlockState());
                level.setBlockAndUpdate(bwPostPos, Blocks.BARREL.defaultBlockState());
                DistrictOperations.box(level, depotPos).setItem(0, new ItemStack(Items.BREAD, 32));
                DistrictOperations.box(level, regPostPos).setItem(0, new ItemStack(Items.BREAD, 16)); // full -> need == 0
                DistrictOperations.box(level, bwPostPos).setItem(0, ItemStack.EMPTY); // empty -> need > 0

                mixTruck.setPos(DistrictOperations.dock(depotPos).getBottomCenter());
                mixDriver.setPos(mixTruck.position());
                mixDriver.setNoAi(false);
                mixDriver.initializeWeapon();
                level.addFreshEntity(mixTruck);
                level.addFreshEntity(mixDriver);
                mixDriver.startRiding(mixTruck, true);
                mixFleet = com.codex.blacklight.military.vehicle.VehicleFleetSystem.civicTransport(level, mixTruck, mixDriver).orElseThrow();

                mixLine = new DistrictCampaign(depotPos, mixTruck.getUUID(), mixDriver.getUUID(), mixFleet, mixTruck.blockPosition());
                mixLine.natural = true;
                var regPost = new DistrictCampaign.Post(UUID.randomUUID(), regPostPos, false);
                regPost.guards.add(UUID.randomUUID());
                regPost.stock = 16;
                var bwPost = new DistrictCampaign.Post(UUID.randomUUID(), bwPostPos, true);
                bwPost.guards.add(UUID.randomUUID());
                bwPost.stock = 0;
                mixLine.posts.add(regPost); // index 0 = Regular Army!
                mixLine.posts.add(bwPost);  // index 1 = Blackwatch!
                data.lines.add(mixLine);

                // 1) Depart toward Blackwatch post
                mixLine.lastTick = Long.MIN_VALUE;
                DistrictOperations.tick(level, data);
                h.assertTrue(bwPost.id.equals(mixLine.target), "Mixed route must dispatch to needy Blackwatch post");
                h.assertTrue(mixLine.ammoCargo == DistrictOperations.CONVOY_AMMO_LOAD && mixLine.ammoSourceTheater == 1,
                        "Departure to Blackwatch post must draw 360 and record ammoSourceTheater=1 (got ammo=" + mixLine.ammoCargo + " src=" + mixLine.ammoSourceTheater + ")");
                h.assertTrue(regArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()] == regRoundsBefore,
                        "Regular depot must NOT be touched when dispatching to Blackwatch post");
                h.assertTrue(bwArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()] == bwRoundsBefore - DistrictOperations.CONVOY_AMMO_LOAD,
                        "Blackwatch depot must deduct exact 360 rounds on departure");

                // 2) En-route partial rearm: Blackwatch-sourced ammo must rearm the Blackwatch soldier and NEVER leak into a nearby Regular Army bystander!
                mixRegBystander.setPos(mixTruck.position().add(1.5, 0.0, 0.0));
                mixRegBystander.setNoAi(true);
                mixRegBystander.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                        new ItemStack(com.codex.blacklight.firearms.FirearmsRegistry.weapon("military_rifle")));
                mixRegBystander.initializeWeapon();
                mixBwSoldier.setPos(mixTruck.position().add(2.5, 0.0, 0.0));
                mixBwSoldier.setNoAi(true);
                mixBwSoldier.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                        new ItemStack(com.codex.blacklight.firearms.FirearmsRegistry.weapon("military_rifle")));
                mixBwSoldier.initializeWeapon();
                level.addFreshEntity(mixRegBystander);
                level.addFreshEntity(mixBwSoldier);
                int regBystanderBefore = mixRegBystander.reserveAmmo();
                int bwSoldierBefore = mixBwSoldier.reserveAmmo();
                mixTruck.tickCount = 40 - Math.floorMod(mixTruck.getId(), 40);
                h.assertTrue(mixLine.travellingBody == null && !mixTruck.isRemoved(),
                        "Observed convoy truck must remain live on-screen for frontline rearm");
                FrontlineLogisticsSystem.onVehicleTick(new EntityTickEvent.Post(mixTruck));
                int mixGained = mixBwSoldier.reserveAmmo() - bwSoldierBefore;
                h.assertTrue(mixRegBystander.reserveAmmo() == regBystanderBefore,
                        "Blackwatch depot ammo carried on mixed route must NEVER rearm a Regular Army soldier");
                h.assertTrue(mixGained > 0, "En-route partial rearm must grant rounds to matching Blackwatch soldier (got " + mixGained + ")");
                int expectedLeftover = DistrictOperations.CONVOY_AMMO_LOAD - mixGained;
                h.assertTrue(mixLine.ammoCargo == expectedLeftover && mixLine.ammoSourceTheater == 1,
                        "Post-rearm ledger must keep leftover=" + expectedLeftover + " and source=1");

                // 3) Save/reload mid-trip preserving ammoCargo + ammoSourceTheater
                var savedLine = DistrictCampaign.load(mixLine.save());
                h.assertTrue(savedLine.ammoCargo == expectedLeftover && savedLine.ammoSourceTheater == 1,
                        "Reloaded mixed-route convoy must preserve ammoCargo and ammoSourceTheater=1");
                data.lines.remove(mixLine);
                mixLine = savedLine;
                data.lines.add(mixLine);

                // 4) Dock at Blackwatch post -> delivers bread & starts RTB
                mixTruck.setPos(DistrictOperations.dock(bwPostPos).getBottomCenter());
                mixLine.lastTick = Long.MIN_VALUE;
                DistrictOperations.tick(level, data);
                h.assertTrue(mixLine.returning && mixLine.cargo == 0 && mixLine.ammoCargo == expectedLeftover && mixLine.ammoSourceTheater == 1,
                        "After delivery at Blackwatch post, convoy must head home retaining leftover ammo & source=1");

                // 5) Dock back at depot -> RTB must return leftover STRICTLY to Blackwatch (NOT Regular first post!)
                mixTruck.setPos(DistrictOperations.dock(depotPos).getBottomCenter());
                mixLine.lastTick = Long.MIN_VALUE;
                DistrictOperations.tick(level, data);
                h.assertTrue(!mixLine.returning && mixLine.ammoCargo == 0 && mixLine.ammoSourceTheater == -1,
                        "RTB must clear onboard ammoCargo and ammoSourceTheater");
                h.assertTrue(regArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()] == regRoundsBefore,
                        "Regular depot must stay IDENTICAL after Blackwatch trip RTB (no cross-faction ammo leak!)");
                h.assertTrue(bwArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()] == bwRoundsBefore - mixGained,
                        "Blackwatch depot must receive exact leftover back: expected " + (bwRoundsBefore - mixGained)
                                + " got " + bwArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()]);

                // 6) Case D (Codex R3 counterexample): Authentic R2 (594d06f3) multi-trip returning mixed-route NBT
                // (returning=true, target=null, ammoCargo=330, BOTH posts have delivered=8, NO ammoSourceTheater tag, NO truck AMMO_THEATER tag;
                // disambiguated by persisted DELIVERED report from step 4!)
                // En-route rearm must STILL only rearm Blackwatch, and RTB must return exact leftover STRICTLY to Blackwatch!
                int bwRoundsCaseD = bwArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()];
                int regRoundsCaseD = regArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()];
                mixLine.posts.getFirst().delivered = 8; // Regular Army also delivered previously -> forces report-based resolution!
                var r2Tag = mixLine.save();
                r2Tag.remove("target");
                r2Tag.remove("ammoSourceTheater");
                r2Tag.putBoolean("returning", true);
                r2Tag.putInt("cargo", 0);
                r2Tag.putInt("ammoCargo", 330);
                var r2Loaded = DistrictCampaign.load(r2Tag);
                h.assertTrue(r2Loaded.returning && r2Loaded.target == null && r2Loaded.ammoCargo == 330 && r2Loaded.ammoSourceTheater == -1,
                        "Authentic R2 returning NBT must load with returning=true, target=null, ammoSourceTheater=-1");
                data.lines.remove(mixLine);
                mixLine = r2Loaded;
                data.lines.add(mixLine);
                mixTruck.setPos(at.getBottomCenter());
                mixTruck.getPersistentData().putInt(DistrictOperations.CARGO, 0);
                mixTruck.getPersistentData().putInt(DistrictOperations.AMMO_CARGO, 330);
                mixTruck.getPersistentData().remove(DistrictOperations.AMMO_THEATER);
                // Put Regular bystander & a single fresh 0-reserve Blackwatch soldier right next to the R2 returning truck
                // (discard earlier mixBwSoldier so it cannot compete for the single rearm slot per tick)
                if (!mixBwSoldier.isRemoved()) mixBwSoldier.discard();
                mixRegBystander.setPos(mixTruck.position().add(1.5, 0.0, 0.0));
                int regBeforeD = mixRegBystander.reserveAmmo();
                var r2BwSoldier = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
                try {
                    r2BwSoldier.setPos(mixTruck.position().add(2.5, 0.0, 0.0));
                    r2BwSoldier.setNoAi(true);
                    r2BwSoldier.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                            new ItemStack(com.codex.blacklight.firearms.FirearmsRegistry.weapon("military_rifle")));
                    r2BwSoldier.initializeWeapon();
                    level.addFreshEntity(r2BwSoldier);
                    int r2BwBefore = r2BwSoldier.reserveAmmo();
                    mixTruck.tickCount = 80 - Math.floorMod(mixTruck.getId(), 40);
                    FrontlineLogisticsSystem.onVehicleTick(new EntityTickEvent.Post(mixTruck));
                    int r2Gained = r2BwSoldier.reserveAmmo() - r2BwBefore;
                    h.assertTrue(mixRegBystander.reserveAmmo() == regBeforeD,
                            "R2 returning Blackwatch ammo must NEVER rearm Regular Army bystander");
                    h.assertTrue(r2Gained > 0, "R2 returning Blackwatch ammo must rearm Blackwatch soldier (got " + r2Gained + ")");
                    h.assertTrue(mixLine.ammoSourceTheater == 1, "Convoy ammo theater must latch to Blackwatch (1) after R2 resolution");

                    // Dock back at depot -> leftover (330 - r2Gained) must return STRICTLY to Blackwatch depot!
                    mixTruck.setPos(DistrictOperations.dock(depotPos).getBottomCenter());
                    mixLine.lastTick = Long.MIN_VALUE;
                    DistrictOperations.tick(level, data);
                    h.assertTrue(regArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()] == regRoundsCaseD,
                            "Regular depot must stay IDENTICAL after R2 returning convoy RTB");
                    h.assertTrue(bwArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()] == bwRoundsCaseD + (330 - r2Gained),
                            "Blackwatch depot must receive exact R2 returning leftover: expected " + (bwRoundsCaseD + 330 - r2Gained)
                                    + " got " + bwArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()]);
                } finally {
                    if (!r2BwSoldier.isRemoved()) r2BwSoldier.discard();
                }
            } finally {
                if (mixLine != null) data.lines.remove(mixLine);
                if (mixFleet != null) com.codex.blacklight.military.vehicle.VehicleFleetSystem.remove(level, mixFleet);
                if (prevRegArmy == null) data.theaters.remove(false); else data.theaters.put(false, prevRegArmy);
                if (prevBwArmy == null) data.theaters.remove(true); else data.theaters.put(true, prevBwArmy);
                for (Entity e : List.of(mixTruck, mixDriver, mixBwSoldier, mixRegBystander)) if (!e.isRemoved()) e.discard();
                level.removePlayerImmediately(mixObserver, Entity.RemovalReason.DISCARDED);
                for (BlockPos bp : List.of(depotPos, regPostPos, bwPostPos)) level.setBlockAndUpdate(bp, Blocks.AIR.defaultBlockState());
                server.overworld().getDataStorage().set("blacklight_outbreak", OutbreakData.load(prevOutbreak, level.registryAccess()));
            }
            h.succeed();
        } finally {
            data.lines.remove(line);
            data.setDirty();
            truck.discard();
            soldier.discard();
        }
    }

    // -------------------------------------------------------------------------
    // P1-02: Starve siege drains real loaded barrels and flushes unloaded queued drain once across save/reload
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p1_02", timeoutTicks = 200)
    public static void p1_02_starveDrainMutatesRealLoadedBarrelsAndFlushesQueuedUnloadedDrainOnce(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var prevOutbreak = OutbreakData.get(server).save(new CompoundTag(), level.registryAccess());
        var data = MilitaryCampaignData.get(level);
        var depotPos = h.absolutePos(new BlockPos(3, 2, 3));
        var postPos = h.absolutePos(new BlockPos(9, 2, 3));
        var unloadedDepot = depotPos.offset(80_000, 0, 80_000);
        var unloadedPost = postPos.offset(80_000, 0, 80_000);
        var line = new DistrictCampaign(depotPos, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), depotPos.east());
        var post = new DistrictCampaign.Post(UUID.randomUUID(), postPos, false);
        line.posts.add(post);
        var unloadedLine = new DistrictCampaign(unloadedDepot, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), unloadedDepot.east());
        var unloadedPostObj = new DistrictCampaign.Post(UUID.randomUUID(), unloadedPost, false);
        unloadedLine.posts.add(unloadedPostObj);
        try {
            OutbreakData.get(server).start(level.getGameTime());
            level.setBlockAndUpdate(depotPos, Blocks.BARREL.defaultBlockState());
            level.setBlockAndUpdate(postPos, Blocks.BARREL.defaultBlockState());
            var depotBox = DistrictOperations.box(level, depotPos);
            var postBox = DistrictOperations.box(level, postPos);
            depotBox.setItem(0, new ItemStack(Items.BREAD, 20));
            postBox.setItem(0, new ItemStack(Items.BREAD, 10));
            line.depotStock = 20;
            post.stock = 10;
            data.lines.add(line);

            int drained = DistrictOperations.applyStarveDrain(level, data, post, 1, 2);
            h.assertTrue(drained == 3, "Loaded starve drain must deduct 1 post + 2 depot = 3 (got " + drained + ")");
            h.assertTrue(DistrictOperations.stock(postBox) == 9 && post.stock == 9, "Real post barrel must drop 10 -> 9");
            h.assertTrue(DistrictOperations.stock(depotBox) == 18 && line.depotStock == 18, "Real depot barrel must drop 20 -> 18");

            // Unloaded queue -> save/reload -> swap onto loaded barrels -> flush strictly once
            unloadedLine.depotStock = 18;
            unloadedPostObj.stock = 9;
            data.lines.add(unloadedLine);
            int queued = DistrictOperations.applyStarveDrain(level, data, unloadedPostObj, 2, 3);
            h.assertTrue(queued == 5 && unloadedPostObj.pendingSiegeDrain == 2 && unloadedLine.pendingDepotDrain == 3,
                    "Unloaded starve must queue pending drains");
            var reloaded = DistrictCampaign.load(unloadedLine.save());
            h.assertTrue(reloaded.pendingDepotDrain == 3 && reloaded.posts.getFirst().pendingSiegeDrain == 2,
                    "Pending drains must survive NBT save/reload");

            // Rebind reloaded pending drains onto our loaded barrels to verify single-execution flush
            post.pendingSiegeDrain = reloaded.posts.getFirst().pendingSiegeDrain;
            line.pendingDepotDrain = reloaded.pendingDepotDrain;
            line.lastTick = Long.MIN_VALUE;
            DistrictOperations.tick(level, data);
            int postAfterFlush1 = DistrictOperations.stock(postBox);
            int depotAfterFlush1 = DistrictOperations.stock(depotBox);
            h.assertTrue(postAfterFlush1 == 7 && post.pendingSiegeDrain == 0,
                    "Post barrel must drop 9 -> 7 once on flush (got " + postAfterFlush1 + ")");
            h.assertTrue(depotAfterFlush1 == 15 && line.pendingDepotDrain == 0,
                    "Depot barrel must drop 18 -> 15 once on flush (got " + depotAfterFlush1 + ")");

            // Second tick must NOT re-deduct!
            line.lastTick = Long.MIN_VALUE;
            DistrictOperations.tick(level, data);
            h.assertTrue(DistrictOperations.stock(postBox) == 7 && DistrictOperations.stock(depotBox) == 15,
                    "Pending drain must never double-apply on subsequent ticks");

            // Broken/missing barrel in a LOADED chunk must NOT queue fake pending drain
            level.setBlockAndUpdate(postPos, Blocks.AIR.defaultBlockState());
            int brokenDrain = DistrictOperations.applyStarveDrain(level, data, post, 2, 0);
            h.assertTrue(brokenDrain == 0 && post.pendingSiegeDrain == 0,
                    "Missing barrel in loaded chunk must return 0 and never queue pending drain (got " + brokenDrain + ")");

            // Codex R2 P1-02 edge case: pre-existing pending debt must be FORGIVEN when chunk loads with broken barrel,
            // so a newly placed barrel later is NEVER taxed by old debt!
            post.pendingSiegeDrain = 3;
            line.pendingDepotDrain = 4;
            level.setBlockAndUpdate(postPos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(depotPos, Blocks.AIR.defaultBlockState());
            line.lastTick = Long.MIN_VALUE;
            DistrictOperations.tick(level, data);
            h.assertTrue(post.pendingSiegeDrain == 0 && line.pendingDepotDrain == 0,
                    "Loaded missing barrels must clear stale pending siege/depot debt during normal tick");

            // Now place fresh barrels with 20 bread and tick again -> MUST stay 20 bread untouched!
            level.setBlockAndUpdate(postPos, Blocks.BARREL.defaultBlockState());
            level.setBlockAndUpdate(depotPos, Blocks.BARREL.defaultBlockState());
            var freshPostBox = DistrictOperations.box(level, postPos);
            var freshDepotBox = DistrictOperations.box(level, depotPos);
            freshPostBox.setItem(0, new ItemStack(Items.BREAD, 20));
            freshDepotBox.setItem(0, new ItemStack(Items.BREAD, 20));
            line.lastTick = Long.MIN_VALUE;
            DistrictOperations.tick(level, data);
            h.assertTrue(DistrictOperations.stock(freshPostBox) == 20 && DistrictOperations.stock(freshDepotBox) == 20,
                    "Fresh replacement barrels must NEVER be drained by cleared stale debt");

            // R4 P1-02 fallen-sector debt clearing: queued siege/depot debt must be cleared immediately on sector capture,
            // AND any pre-existing saved debt on an occupied post/depot must be forgiven without touching barrels!
            post.pendingSiegeDrain = 5;
            line.pendingDepotDrain = 6;
            DistrictTerritory.capture(level, data, post, 100, 0);
            h.assertTrue(data.occupied(postPos), "Post sector must be occupied after capture");
            h.assertTrue(post.pendingSiegeDrain == 0 && line.pendingDepotDrain == 0,
                    "Sector capture must immediately clear pending siege & same-sector depot debt");
            // Even if an occupied post reloads with stale saved debt, tick/applyStarveDrain must forgive it and keep 20 bread intact!
            post.pendingSiegeDrain = 4;
            line.pendingDepotDrain = 5;
            h.assertTrue(DistrictOperations.applyStarveDrain(level, data, post, 2, 3) == 0
                    && post.pendingSiegeDrain == 0 && line.pendingDepotDrain == 0,
                    "applyStarveDrain on occupied post/depot must return 0 and clear debt");
            post.pendingSiegeDrain = 4;
            line.pendingDepotDrain = 5;
            line.lastTick = Long.MIN_VALUE;
            DistrictOperations.tick(level, data);
            h.assertTrue(post.pendingSiegeDrain == 0 && line.pendingDepotDrain == 0
                    && DistrictOperations.stock(freshPostBox) == 20 && DistrictOperations.stock(freshDepotBox) == 20,
                    "Tick on occupied post/depot must clear stale debt without draining barrels");
            h.succeed();
        } finally {
            data.territories.remove(DistrictTerritory.cell(postPos));
            data.territories.remove(DistrictTerritory.cell(depotPos));
            data.lines.remove(line);
            data.lines.remove(unloadedLine);
            data.setDirty();
            level.setBlockAndUpdate(depotPos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(postPos, Blocks.AIR.defaultBlockState());
            server.overworld().getDataStorage().set("blacklight_outbreak", OutbreakData.load(prevOutbreak, level.registryAccess()));
        }
    }

    // -------------------------------------------------------------------------
    // P1-03 & P2-12: Consolidate 1,000 -> 150 keep + 850 advance (0 to ready) & contactLoss cleared before battle 2
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p1_03_p2_12", timeoutTicks = 200)
    public static void p1_03_p2_12_consolidateKeeps150Advances850AndClearsContactLoss(GameTestHelper h) {
        var level = h.getLevel();
        var data = MilitaryCampaignData.get(level);
        var server = level.getServer();
        var prevOutbreak = OutbreakData.get(server).save(new CompoundTag(), level.registryAccess());
        var owner = UUID.randomUUID();
        var p1Pos = h.absolutePos(new BlockPos(2, 2, 2)).offset(60_000, 0, 60_000);
        var p2Pos = p1Pos.east(512);
        var post1 = new DistrictCampaign.Post(UUID.randomUUID(), p1Pos, false);
        var post2 = new DistrictCampaign.Post(UUID.randomUUID(), p2Pos, false);
        post2.guards.add(UUID.randomUUID()); // post2 still has enemy garrison
        var army = new StrategicHorde();
        try {
            OutbreakData.get(server).start(level.getGameTime());
            data.crisisPosts.put(post1.id, post1);
            data.crisisPosts.put(post2.id, post2);
            army.ready = 1000;
            army.brood.born(1000);
            var wing = army.send(post1.id, 1000, 0);
            wing.mandate = "consolidate";
            wing.contact = 200;
            wing.contactLoss = 60;
            wing.lastBattleLoss = 60;
            wing.siegeCommitted = true;
            data.hordes.put(owner, army);

            // post1 has 0 guards and travel==0 -> StrategicHordeSystem.step triggers real won(...) path
            StrategicHordeSystem.step(level, data);

            var stationed = army.ordered(post1.id);
            var advancing = army.ordered(post2.id);
            h.assertTrue(stationed != null && stationed.stationed && stationed.held() == 150,
                    "Consolidate must garrison 150 at captured post1 (got " + (stationed == null ? "null" : stationed.held()) + ")");
            h.assertTrue(advancing != null && !advancing.stationed && advancing.marching == 850,
                    "Consolidate must advance 850 directly to post2 (got " + (advancing == null ? "null" : advancing.marching) + ")");
            h.assertTrue(army.ready == 0 && army.living() == 1000,
                    "Ready must stay 0 and total living stay 1000 (ready=" + army.ready + " living=" + army.living() + ")");
            h.assertTrue(advancing.contactLoss == 0 && advancing.contact == 0 && !advancing.siegeCommitted,
                    "Advancing wing must reset contactLoss/contact/siegeCommitted before battle 2");

            var reloaded = StrategicHorde.load(army.save());
            var reloadedAdv = reloaded.ordered(post2.id);
            h.assertTrue(reloadedAdv != null && reloadedAdv.marching == 850 && reloadedAdv.contactLoss == 0,
                    "Mid-chain save/reload must keep 850 advancing and 0 contactLoss");
            h.succeed();
        } finally {
            data.hordes.remove(owner);
            data.crisisPosts.remove(post1.id);
            data.crisisPosts.remove(post2.id);
            data.territories.remove(DistrictTerritory.cell(p1Pos));
            data.setDirty();
            server.overworld().getDataStorage().set("blacklight_outbreak", OutbreakData.load(prevOutbreak, level.registryAccess()));
        }
    }

    // -------------------------------------------------------------------------
    // P1-03 (R3 counterexample): Mixed 60 troops (20 live field entities + 40 abstract marching) -> 9 stationed, 51 advancing across mid-chain reload
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r3_p1_03_mixed", timeoutTicks = 220)
    public static void p1_03_mixedPhysicalAndAbstractConsolidateKeeps9Advances51AcrossReload(GameTestHelper h) {
        var level = h.getLevel();
        var data = MilitaryCampaignData.get(level);
        var server = level.getServer();
        var prevOutbreak = OutbreakData.get(server).save(new CompoundTag(), level.registryAccess());
        var at = h.absolutePos(new BlockPos(6, 2, 6));
        flatStone(level, at, 8);
        var observer = makeCommander(level, at, "MixedConsolidateObs");
        var owner = observer.getUUID();
        var post1 = new DistrictCampaign.Post(UUID.randomUUID(), at, false);
        var post2 = new DistrictCampaign.Post(UUID.randomUUID(), at.east(512), false);
        post2.guards.add(UUID.randomUUID()); // post2 still enemy-held
        var army = new StrategicHorde();
        var spawned = new ArrayList<BlacklightCommonInfected>();
        try {
            OutbreakData.get(server).start(level.getGameTime());
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true, server);
            data.crisisPosts.put(post1.id, post1);
            data.crisisPosts.put(post2.id, post2);

            army.ready = 60;
            army.brood.born(60);
            var wing = army.send(post1.id, 60, 0);
            wing.mandate = "consolidate";
            data.hordes.put(owner, army);

            // Spawn 20 real healthy live field entities into wing.field (leaving 40 abstract in wing.marching)
            for (int i = 0; i < 20; i++) {
                var mob = ModEntities.COMMON_INFECTED.get().create(level);
                mob.setPos(at.offset(-4 + (i % 5) * 2, 0, -4 + (i / 5) * 2).getBottomCenter());
                mob.setNoAi(false);
                mob.setHealth(mob.getMaxHealth());
                h.assertTrue(wing.deploy(mob.getUUID(), null), "Must deploy field entity #" + i);
                mob.getPersistentData().putUUID("BlacklightStrategicOwner", owner);
                mob.getPersistentData().putUUID("BlacklightStrategicMission", post1.id);
                mob.setPersistenceRequired();
                h.assertTrue(level.addFreshEntity(mob), "Must add live field entity #" + i);
                spawned.add(mob);
            }
            h.assertTrue(wing.field.size() == 20 && wing.marching == 40 && army.ready == 0,
                    "Fixture must start with 20 live field + 40 marching = 60 total");

            // Step 1: post1 has 0 guards & travel == 0 while player observes -> won() splits 9 stationed / 51 advancing!
            wing.lastStep = Long.MIN_VALUE;
            StrategicHordeSystem.step(level, data);

            var stationed = army.ordered(post1.id);
            var advancing = army.ordered(post2.id);
            h.assertTrue(stationed != null && stationed.stationed && stationed.held() == 9 && stationed.field.size() == 9,
                    "Stationed wing must keep exactly 9 at post1 (got held=" + (stationed == null ? "null" : stationed.held())
                            + " field=" + (stationed == null ? -1 : stationed.field.size()) + ")");
            h.assertTrue(advancing != null && !advancing.stationed && advancing.marching == 40 && advancing.field.size() == 11,
                    "Advancing wing must immediately own 40 marching + 11 transferred live entities = 51");
            h.assertTrue(army.ready == 0 && army.living() == 60,
                    "0 troops may dump into ready reserve (ready=" + army.ready + " living=" + army.living() + ")");

            // Step 2: First regroup tick recalls BATCH=8 of the 11 transferred healthy entities into advance.marching (40 -> 48, 3 still in field)
            for (var w : army.wings()) w.lastStep = Long.MIN_VALUE;
            StrategicHordeSystem.step(level, data);
            h.assertTrue(advancing.marching == 48 && advancing.field.size() == 3 && army.ready == 0,
                    "First regroup batch must absorb 8 healthy entities directly into advance.marching (got m="
                            + advancing.marching + " f=" + advancing.field.size() + " r=" + army.ready + ")");

            // Step 3: Mid-chain save/reload! Replace horde with NBT-reloaded copy, re-run EntityJoinLevelEvent,
            // then advance 2 real server ticks so BattlefieldBudget.takeReturn resets for the second regroup batch!
            var reloaded = StrategicHorde.load(army.save());
            data.hordes.put(owner, reloaded);
            for (var mob : spawned) {
                if (mob.isAlive() && !mob.isRemoved()) {
                    StrategicHordeSystem.join(new net.neoforged.neoforge.event.entity.EntityJoinLevelEvent(mob, level));
                }
            }
            h.runAfterDelay(2, () -> {
                try {
                    for (var w : reloaded.wings()) w.lastStep = Long.MIN_VALUE;
                    StrategicHordeSystem.step(level, data);

                    var relStationed = reloaded.ordered(post1.id);
                    var relAdvancing = reloaded.ordered(post2.id);
                    h.assertTrue(relStationed != null && relStationed.stationed && relStationed.held() == 9 && relStationed.field.size() == 9,
                            "After mid-chain reload, stationed wing must still hold 9 live guards at observed post1");
                    h.assertTrue(relAdvancing != null && relAdvancing.marching == 51 && relAdvancing.field.isEmpty(),
                            "After mid-chain reload + second regroup batch, advancing wing must have 51 marching and 0 pending field (got m="
                                    + (relAdvancing == null ? -1 : relAdvancing.marching) + " f=" + (relAdvancing == null ? -1 : relAdvancing.field.size()) + ")");
                    h.assertTrue(reloaded.ready == 0 && reloaded.living() == 60,
                            "Final total conservation must hold: 9 stationed + 51 advancing, 0 ready, 60 living");
                    h.succeed();
                } finally {
                    data.hordes.remove(owner);
                    data.crisisPosts.remove(post1.id);
                    data.crisisPosts.remove(post2.id);
                    data.territories.remove(DistrictTerritory.cell(at));
                    data.setDirty();
                    for (var m : spawned) if (!m.isRemoved()) m.discard();
                    level.removePlayerImmediately(observer, Entity.RemovalReason.DISCARDED);
                    server.overworld().getDataStorage().set("blacklight_outbreak", OutbreakData.load(prevOutbreak, level.registryAccess()));
                }
            });
        } catch (Throwable ex) {
            data.hordes.remove(owner);
            data.crisisPosts.remove(post1.id);
            data.crisisPosts.remove(post2.id);
            data.territories.remove(DistrictTerritory.cell(at));
            data.setDirty();
            for (var m : spawned) if (!m.isRemoved()) m.discard();
            level.removePlayerImmediately(observer, Entity.RemovalReason.DISCARDED);
            server.overworld().getDataStorage().set("blacklight_outbreak", OutbreakData.load(prevOutbreak, level.registryAccess()));
            throw ex;
        }
    }

    // -------------------------------------------------------------------------
    // P1-04: Unattended theater-registered bleedout (fallen +1 once), through-wall rejection,
    // 1 same-squad vs 2 diff-squad vs 2 qualified same-squad buddy rescue, mid-rescue kill
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p1_04", timeoutTicks = 280)
    public static void p1_04_casualtyRescueBleedsOutUnattendedRejectsWallAndCountsDeathOnce(GameTestHelper h) {
        var level = h.getLevel();
        var data = MilitaryCampaignData.get(level);
        var at = h.absolutePos(new BlockPos(5, 2, 5));
        flatStone(level, at, 8);

        var prevRegArmy = data.theaters.get(false);
        var army = new TheaterArmy(false);
        var frontId = UUID.randomUUID();

        var unattended = ModEntities.MILITARY_SOLDIER.get().create(level);
        var walledPatient = ModEntities.MILITARY_SOLDIER.get().create(level);
        var walledAllyA = ModEntities.MILITARY_SOLDIER.get().create(level);
        var walledAllyB = ModEntities.MILITARY_SOLDIER.get().create(level);
        var rescuePatient = ModEntities.MILITARY_SOLDIER.get().create(level);
        var sameSquadA = ModEntities.MILITARY_SOLDIER.get().create(level);
        var sameSquadB = ModEntities.MILITARY_SOLDIER.get().create(level);
        var otherSquadA = ModEntities.MILITARY_SOLDIER.get().create(level);
        var otherSquadB = ModEntities.MILITARY_SOLDIER.get().create(level);
        var midKillPatient = ModEntities.MILITARY_SOLDIER.get().create(level);

        AtomicInteger unattendedDeaths = new AtomicInteger();
        AtomicInteger midKillDeaths = new AtomicInteger();
        java.util.function.Consumer<LivingDeathEvent> deathListener = e -> {
            if (e.getEntity() == unattended) unattendedDeaths.incrementAndGet();
            if (e.getEntity() == midKillPatient) midKillDeaths.incrementAndGet();
        };
        NeoForge.EVENT_BUS.addListener(deathListener);

        try {
            data.theaters.put(false, army);
            var front = army.registerLeaf(frontId, 0);
            h.assertTrue(army.mobilize(front, TheaterArmy.Grade.SECTION, 8) == 8, "Must mobilize section for theater casualty test");
            h.assertTrue(army.embody(front, unattended.getUUID()), "Must embody unattended soldier into TheaterArmy.field");
            int fallenBefore = army.fallen;

            long now = level.getGameTime();
            // Case A: Theater-registered unattended soldier expires -> bleeds out, dies once, and increments TheaterArmy.fallen strictly once (+1)
            unattended.setPos(at.west(5).getBottomCenter());
            unattended.setNoAi(true);
            unattended.setHealth(3.0F);
            unattended.getPersistentData().putLong(CasualtyRescueSystem.DOWNED_UNTIL, now);
            level.addFreshEntity(unattended);
            CasualtyRescueSystem.onSoldierTick(new EntityTickEvent.Post(unattended));
            // Tick through vanilla LivingEntity.tickDeath() (20 ticks) so EntityLeaveLevelEvent -> MilitaryCampaignSystem.left -> TheaterCommand.removed fires!
            for (int t = 0; t < 25 && !unattended.isRemoved(); t++) {
                unattended.tick();
            }
            h.assertTrue(!unattended.isAlive() && unattended.isRemoved(), "Unattended expired downed soldier must bleed out and be removed as KILLED");
            h.assertTrue(unattendedDeaths.get() == 1, "Unattended bleedout LivingDeathEvent must fire strictly once (got " + unattendedDeaths.get() + ")");
            h.assertTrue(army.fallen == fallenBefore + 1,
                    "TheaterArmy.fallen must increment strictly once (+1) on bleedout (before=" + fallenBefore + " after=" + army.fallen + ")");
            h.assertTrue(army.living() + army.fallen == army.totalAuthorized(), "Theater personnel must remain conserved after bleedout");
            // Re-notifying TheaterCommand.removed must never double-count fallen
            TheaterCommand.removed(data, unattended);
            h.assertTrue(army.fallen == fallenBefore + 1, "Duplicate removal notification must not double-increment TheaterArmy.fallen");

            // Case B: Through-wall rescue must be rejected even with 2 same-squad allies on the far side of the wall
            var wallSquad = UUID.randomUUID();
            var wallBase = at.north(3);
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 0; dy <= 3; dy++) {
                    level.setBlockAndUpdate(wallBase.offset(0, dy, dz), Blocks.STONE.defaultBlockState());
                }
            }
            walledPatient.setPos(wallBase.west(1).getBottomCenter());
            walledAllyA.setPos(wallBase.east(1).getBottomCenter());
            walledAllyB.setPos(wallBase.east(2).getBottomCenter());
            for (var s : List.of(walledPatient, walledAllyA, walledAllyB)) {
                s.setAutomaticUnitJoin(false);
                s.setUnitId(wallSquad);
                s.setNoAi(true);
                level.addFreshEntity(s);
            }
            walledPatient.setHealth(3.0F);
            walledPatient.getPersistentData().putLong(CasualtyRescueSystem.DOWNED_UNTIL, now + 200L);
            h.assertFalse(CasualtyRescueSystem.hasUnobstructedRescueAccess(level, walledAllyA, walledPatient),
                    "Solid wall must block rescue access");
            for (int i = 0; i < 30; i++) {
                walledPatient.tickCount++;
                CasualtyRescueSystem.onSoldierTick(new EntityTickEvent.Post(walledPatient));
            }
            h.assertTrue(walledPatient.getPersistentData().getInt(CasualtyRescueSystem.RESCUE_PROGRESS) == 0,
                    "Through-wall rescue must NOT accumulate rescue progress");

            // Case C (3-way comparison): 1 same-squad vs 2 different-squad vs 2 qualified same-squad!
            var squadA = UUID.randomUUID();
            var squadB = UUID.randomUUID();
            rescuePatient.setPos(at.south(4).getBottomCenter());
            rescuePatient.setAutomaticUnitJoin(false);
            rescuePatient.setUnitId(squadA);
            rescuePatient.setNoAi(false);
            rescuePatient.setHealth(3.0F);
            rescuePatient.getPersistentData().putLong(CasualtyRescueSystem.DOWNED_UNTIL, now + 400L);
            level.addFreshEntity(rescuePatient);

            // C1: 2 DIFFERENT-squad allies right beside patient -> MUST NOT advance rescue progress!
            otherSquadA.setPos(at.south(4).east(1).getBottomCenter());
            otherSquadB.setPos(at.south(4).west(1).getBottomCenter());
            for (var s : List.of(otherSquadA, otherSquadB)) {
                s.setAutomaticUnitJoin(false);
                s.setUnitId(squadB);
                s.setNoAi(false);
                level.addFreshEntity(s);
            }
            h.assertFalse(CasualtyRescueSystem.sameSquad(otherSquadA, rescuePatient), "Different unitIds must not pass sameSquad");
            for (int i = 0; i < 40; i++) {
                rescuePatient.tickCount++;
                CasualtyRescueSystem.onSoldierTick(new EntityTickEvent.Post(rescuePatient));
            }
            h.assertTrue(rescuePatient.getPersistentData().getInt(CasualtyRescueSystem.RESCUE_PROGRESS) == 0 && CasualtyRescueSystem.isDowned(rescuePatient),
                    "2 different-squad allies must NOT advance buddy rescue progress (got "
                            + rescuePatient.getPersistentData().getInt(CasualtyRescueSystem.RESCUE_PROGRESS) + ")");

            // C2: 1 SAME-squad ally alone (alongside the 2 different-squad bystanders) -> MUST STILL NOT advance rescue progress!
            sameSquadA.setPos(at.south(3).getBottomCenter());
            sameSquadA.setAutomaticUnitJoin(false);
            sameSquadA.setUnitId(squadA);
            sameSquadA.setNoAi(false);
            level.addFreshEntity(sameSquadA);
            for (int i = 0; i < 40; i++) {
                rescuePatient.tickCount++;
                CasualtyRescueSystem.onSoldierTick(new EntityTickEvent.Post(rescuePatient));
            }
            h.assertTrue(rescuePatient.getPersistentData().getInt(CasualtyRescueSystem.RESCUE_PROGRESS) == 0 && CasualtyRescueSystem.isDowned(rescuePatient),
                    "1 same-squad ally alone must NOT solo-complete 2-man squad buddy rescue (got "
                            + rescuePatient.getPersistentData().getInt(CasualtyRescueSystem.RESCUE_PROGRESS) + ")");

            // C3: Add 2nd qualified SAME-squad ally -> 2-man same-squad buddy rescue stabilizes and revives patient!
            sameSquadB.setPos(at.south(5).getBottomCenter());
            sameSquadB.setAutomaticUnitJoin(false);
            sameSquadB.setUnitId(squadA);
            sameSquadB.setNoAi(false);
            level.addFreshEntity(sameSquadB);
            h.assertTrue(CasualtyRescueSystem.sameSquad(sameSquadA, rescuePatient) && CasualtyRescueSystem.sameSquad(sameSquadB, rescuePatient),
                    "Both same-squad allies must pass sameSquad check");
            for (int i = 0; i < 90 && CasualtyRescueSystem.isDowned(rescuePatient); i++) {
                rescuePatient.tickCount++;
                CasualtyRescueSystem.onSoldierTick(new EntityTickEvent.Post(rescuePatient));
            }
            h.assertTrue(rescuePatient.isAlive() && !CasualtyRescueSystem.isDowned(rescuePatient) && rescuePatient.getHealth() > 5.0F,
                    "2 qualified same-squad allies must stabilize and revive downed soldier (hp=" + rescuePatient.getHealth() + ")");

            // Case D: Mid-rescue kill clears downed tags and counts death strictly once
            midKillPatient.setPos(at.east(5).getBottomCenter());
            midKillPatient.setNoAi(true);
            midKillPatient.setHealth(3.0F);
            midKillPatient.getPersistentData().putLong(CasualtyRescueSystem.DOWNED_UNTIL, now + 200L);
            midKillPatient.getPersistentData().putInt(CasualtyRescueSystem.RESCUE_PROGRESS, 20);
            level.addFreshEntity(midKillPatient);
            midKillPatient.kill();
            h.assertTrue(!midKillPatient.isAlive() && midKillDeaths.get() == 1
                    && !midKillPatient.getPersistentData().contains(CasualtyRescueSystem.DOWNED_UNTIL),
                    "Mid-rescue kill must clean downed state and count death exactly once");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(deathListener);
            if (prevRegArmy == null) data.theaters.remove(false); else data.theaters.put(false, prevRegArmy);
            data.setDirty();
            for (Entity e : List.of(unattended, walledPatient, walledAllyA, walledAllyB, rescuePatient,
                    sameSquadA, sameSquadB, otherSquadA, otherSquadB, midKillPatient)) {
                if (!e.isRemoved()) e.discard();
            }
        }
    }

    // -------------------------------------------------------------------------
    // P1-05: Direct-owned non-delegated unit retains attack_move alert after arrival, engages enemy, and returns
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p1_05", timeoutTicks = 260)
    public static void p1_05_attackMoveRetainsAlertAfterArrivalEngagesAndReturns(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(5, 2, 5));
        flatStone(level, at, 6);
        var owner = makeCommander(level, at, "AMoveOwner");
        var unit = ModEntities.COMMON_INFECTED.get().create(level);
        var enemy = ModEntities.MILITARY_SOLDIER.get().create(level);
        var dest = at.east(3);
        try {
            unit.setPos(dest.getBottomCenter());
            unit.setNoAi(false);
            level.addFreshEntity(unit);
            SwarmController.handle(owner, "recruit", 1, unit.getId(), null, List.of());
            h.assertTrue(SwarmController.bound(unit), "Unit must be directly owned");

            // Issue attack_move right at dest -> arrives -> must STAY attack_move with AttackMoveArrived=true
            SwarmController.handle(owner, "attack_move", 1, -1, dest, List.of(unit.getId()));
            // Tick the goal until arrival marks AttackMoveArrived
            unit.setPos(dest.getBottomCenter());
            for (int t = 0; t < 15; t++) {
                unit.tick();
                SwarmController.updateAttack(unit);
            }
            var tag = SwarmController.order(unit);
            h.assertTrue("attack_move".equals(tag.getString("Order")),
                    "Attack-move must NEVER degrade to hold on arrival (was " + tag.getString("Order") + ")");
            h.assertTrue(tag.getBoolean("AttackMoveArrived"), "AttackMoveArrived must be set on arrival");

            // New enemy enters alert circle -> unit engages!
            enemy.setPos(dest.east(4).getBottomCenter());
            enemy.setNoAi(true);
            enemy.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
            enemy.setHealth(200);
            level.addFreshEntity(enemy);
            for (int t = 0; t < 25; t++) {
                unit.tickCount++;
                SwarmController.updateAttack(unit);
                if (tag.hasUUID("AttackMoveTarget")) break;
            }
            h.assertTrue(tag.hasUUID("AttackMoveTarget") && enemy.getUUID().equals(tag.getUUID("AttackMoveTarget"))
                    && unit.getTarget() == enemy, "Post-arrival attack_move unit must engage new enemy entering alert circle");

            // Enemy leaves leash circle (> 24 blocks from anchor) -> clears target and returns to Pos
            enemy.setPos(dest.east(40).getBottomCenter());
            SwarmController.updateAttack(unit);
            h.assertTrue(!tag.hasUUID("AttackMoveTarget") && unit.getTarget() == null
                    && "attack_move".equals(tag.getString("Order"))
                    && BlockPos.of(tag.getLong("Pos")).equals(dest),
                    "When enemy leaves alert circle, target clears and anchor Pos stays intact for return");
            h.succeed();
        } finally {
            unit.discard();
            enemy.discard();
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
        }
    }

    // -------------------------------------------------------------------------
    // P1-06: Formal consume of officer triggers escort pulse strictly once; ordinary trooper does not
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p1_06", timeoutTicks = 200)
    public static void p1_06_formalConsumeOfOfficerFiresEscortPulseOnce(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(5, 2, 5));
        flatStone(level, at, 5);
        SwarmAlphaSynergy.clearRuntimeStateForTest();
        var owner = makeCommander(level, at, "ConsumePulseOwner");
        var escort = ModEntities.COMMON_INFECTED.get().create(level);
        var trooper = ModEntities.MILITARY_SOLDIER.get().create(level);
        var officer = ModEntities.MILITARY_SOLDIER.get().create(level);
        var evolved = ModEntities.INFECTED_HOST.get().create(level);
        try {
            escort.setPos(at.east(2).getBottomCenter());
            escort.setNoAi(false);
            escort.setHealth(escort.getMaxHealth() - 6.0F);
            level.addFreshEntity(escort);
            SwarmController.handle(owner, "recruit", 1, escort.getId(), null, List.of());
            h.assertTrue(SwarmController.bound(escort), "Escort must be recruited before testing officer consume pulse");

            // 1) Ordinary trooper consume -> NO escort pulse
            trooper.setPos(at.south(2).getBottomCenter());
            trooper.setCommandRole(MilitaryRole.TROOPER);
            level.addFreshEntity(trooper);
            float hpBeforeTrooper = escort.getHealth();
            MilitaryCampaignSystem.consumed(owner, trooper);
            h.assertTrue(!escort.hasEffect(MobEffects.MOVEMENT_SPEED) && escort.getHealth() == hpBeforeTrooper,
                    "Consuming an ordinary trooper must NOT fire officer escort pulse");

            // 2) Officer formal consume -> fires escort pulse ONCE
            officer.setPos(at.south(3).getBottomCenter());
            officer.setCommandRole(MilitaryRole.OFFICER);
            level.addFreshEntity(officer);
            MilitaryCampaignSystem.consumed(owner, officer);
            h.assertTrue(escort.hasEffect(MobEffects.MOVEMENT_SPEED) && escort.getHealth() > hpBeforeTrooper,
                    "Consuming an officer must fire Speed + heal escort pulse");

            // Re-notifying the same officer UUID (e.g. death + consume) must NOT double-settle
            h.assertFalse(SwarmAlphaSynergy.onTargetConsumed(owner, officer),
                    "Duplicate consume notification for same officer must be deduplicated");

            // 3) Boss/Evolved target firing BOTH LivingDeathEvent and consumed() settles strictly once
            SwarmAlphaSynergy.clearRuntimeStateForTest();
            evolved.setPos(at.north(2).getBottomCenter());
            evolved.hostData().putBoolean("Evolved", true);
            level.addFreshEntity(evolved);
            h.assertTrue(SwarmAlphaSynergy.isHighValueTarget(evolved), "Evolved host must be high-value");
            SwarmAlphaSynergy.onHighValueKill(new LivingDeathEvent(evolved, level.damageSources().playerAttack(owner)));
            h.assertFalse(SwarmAlphaSynergy.onTargetConsumed(owner, evolved),
                    "Target settled via LivingDeathEvent must NOT fire a second pulse on consumed()");
            h.succeed();
        } finally {
            SwarmAlphaSynergy.clearRuntimeStateForTest();
            for (Entity e : List.of(escort, trooper, officer, evolved)) if (!e.isRemoved()) e.discard();
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
        }
    }

    // -------------------------------------------------------------------------
    // P1-07 & P2-01: Reroute existing wing with 0 and >0 reserve; reject non-owner & stale doctrine ID
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p1_07_p2_01", timeoutTicks = 200)
    public static void p1_07_p2_01_reroutePreservesSourceWingAndStaleDoctrineDoesNotBroadcast(GameTestHelper h) {
        var level = h.getLevel();
        var data = MilitaryCampaignData.get(level);
        var server = level.getServer();
        var prevOutbreak = OutbreakData.get(server).save(new CompoundTag(), level.registryAccess());
        var at = h.absolutePos(new BlockPos(5, 2, 5));
        var owner = makeCommander(level, at, "RerouteOwner");
        var intruder = makeCommander(level, at.east(4), "RerouteIntruder");
        var postA = new DistrictCampaign.Post(UUID.randomUUID(), at.east(120), false);
        var postB = new DistrictCampaign.Post(UUID.randomUUID(), at.south(120), false);
        var postC = new DistrictCampaign.Post(UUID.randomUUID(), at.west(120), false);
        postA.guards.add(UUID.randomUUID());
        postB.guards.add(UUID.randomUUID());
        postC.guards.add(UUID.randomUUID());
        var army = new StrategicHorde();
        try {
            OutbreakData.get(server).start(level.getGameTime());
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true, server);
            data.crisisPosts.put(postA.id, postA);
            data.crisisPosts.put(postB.id, postB);
            data.crisisPosts.put(postC.id, postC);
            data.survey.noteSite(owner.getUUID(), postA.id);
            data.survey.noteSite(owner.getUUID(), postB.id);
            data.survey.noteSite(owner.getUUID(), postC.id);
            data.survey.noteSite(intruder.getUUID(), postB.id);

            army.ready = 300;
            army.brood.born(300);
            var wing = army.send(postA.id, 300, 400);
            wing.mandate = "overwhelm";
            data.hordes.put(owner.getUUID(), army);
            h.assertTrue(army.ready == 0, "Case 1 starts with 0 ready reserve");

            // Case 1: Reroute with ready == 0 moves original wing A -> B
            var res1 = SwarmCampaignSystem.control(owner, new SwarmCampaignRequestPayload(Action.HORDE_REROUTE, 1, postB.id, null, postA.id));
            h.assertTrue(res1.affected() == 300 && army.ready == 0 && army.wings().size() == 1
                    && army.ordered(postA.id) == null && army.ordered(postB.id) == wing,
                    "Reroute with 0 reserve must move original wing without spawning new troops");

            // Case 2: Reroute with ready == 500 moves original wing B -> C without spending reserve
            army.ready = 500;
            army.brood.born(500);
            var res2 = SwarmCampaignSystem.control(owner, new SwarmCampaignRequestPayload(Action.HORDE_REROUTE, 1, postC.id, null, postB.id));
            h.assertTrue(res2.affected() == 300 && army.ready == 500 && army.wings().size() == 1
                    && army.ordered(postC.id) == wing,
                    "Reroute with 500 reserve must NOT dispatch new troops from ready");

            // Case 3: Non-owner cannot reroute owner's wing
            var resIntruder = SwarmCampaignSystem.control(intruder, new SwarmCampaignRequestPayload(Action.HORDE_REROUTE, 1, postB.id, null, postC.id));
            h.assertTrue(resIntruder.affected() == 0 && army.ordered(postC.id) == wing,
                    "Non-owner reroute must be rejected");

            // P2-01: Explicit stale wing ID doctrine request returns 0 and leaves wing mandate untouched
            var resStale = SwarmCampaignSystem.control(owner, new SwarmCampaignRequestPayload(Action.HORDE_DOCTRINE_STARVE, 1, UUID.randomUUID()));
            h.assertTrue(resStale.affected() == 0 && "overwhelm".equals(wing.mandate),
                    "Stale wing ID must return 0 and NEVER broadcast doctrine change");
            h.succeed();
        } finally {
            data.hordes.remove(owner.getUUID());
            data.crisisPosts.remove(postA.id);
            data.crisisPosts.remove(postB.id);
            data.crisisPosts.remove(postC.id);
            data.setDirty();
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
            level.removePlayerImmediately(intruder, Entity.RemovalReason.DISCARDED);
            server.overworld().getDataStorage().set("blacklight_outbreak", OutbreakData.load(prevOutbreak, level.registryAccess()));
        }
    }

    // -------------------------------------------------------------------------
    // P1-08: Low-HP piloted support helicopter latches forcedRtb and NEVER re-enters PURSUIT from DEPART
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p1_08", timeoutTicks = 240)
    public static void p1_08_lowHpPilotedSupportHelicopterLatchesForcedRtbAndCannotReenterPursuit(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(8, 2, 8));
        flatStone(level, at, 10);
        // Clear full vertical takeoff shaft up to cruise + rotor clearance (dy=0..28) so arena walls/ceilings never block DEPART climb
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                for (int dy = 6; dy <= 28; dy++) {
                    level.setBlockAndUpdate(at.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
        var craft = ModEntities.BLACKWATCH_HELICOPTER.get().create(level);
        var pilot = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
        var caller = ModEntities.BLACKWATCH_OFFICER.get().create(level);
        var horde = new ArrayList<BlacklightCommonInfected>();
        try {
            craft.setPos(at.getX() + 0.5, at.getY() + 4.0, at.getZ() + 0.5);
            level.addFreshEntity(craft);
            pilot.setPos(craft.position());
            pilot.setNoAi(false);
            pilot.setInvulnerable(true);
            level.addFreshEntity(pilot);
            pilot.startRiding(craft, true);

            // Deploy onto clear ground pad BEFORE spawning horde underneath so home/landing initialize cleanly
            h.assertTrue(craft.deployTo(at.getBottomCenter()), "deployTo must succeed on clear flat pad");

            for (int i = 0; i < 10; i++) {
                var mob = ModEntities.COMMON_INFECTED.get().create(level);
                mob.setPos(at.getX() + 0.5 + (i % 4) - 1.5, at.getY(), at.getZ() + 0.5 + (i / 4) - 1.0);
                mob.setNoAi(true);
                level.addFreshEntity(mob);
                horde.add(mob);
            }
            caller.setPos(at.east(9).getBottomCenter());
            caller.setNoAi(false);
            caller.setInvulnerable(true);
            level.addFreshEntity(caller);
            caller.setTarget(horde.getFirst());

            // Enable real support sortie, place low hover in DESCEND at 4m clearance with 155 HP
            // (tickCount increments to 15 -> lands ~147.5 HP inside 121..161 HP, latches forcedRtb & enters DEPART -> RETURN!)
            craft.combat().supportCall(caller);
            var tag = new CompoundTag();
            craft.saveWithoutId(tag);
            tag.putInt("FlightPhase", BlackwatchHelicopter.Phase.DESCEND.ordinal());
            tag.putInt("PhaseAge", 5);
            tag.putFloat("MechanicalHealth", 155.0F);
            craft.load(tag);
            craft.tickCount = 14;

            boolean sawDepart = false;
            boolean sawReturn = false;
            for (int tick = 0; tick < 450; tick++) {
                craft.tickCount++;
                craft.tick();
                if (craft.phase() == BlackwatchHelicopter.Phase.DEPART) {
                    sawDepart = true;
                    // Even a fresh radio supportCall during DEPART must be blocked by forcedRtb
                    craft.combat().supportCall(caller);
                }
                if (craft.phase() == BlackwatchHelicopter.Phase.RETURN) { sawReturn = true; break; }
                h.assertFalse(sawDepart && craft.phase() == BlackwatchHelicopter.Phase.PURSUIT,
                        "Forced-RTB helicopter MUST NEVER re-enter PURSUIT after DEPART (hp=" + craft.health() + ")");
            }
            System.out.println("R2_P108 phase=" + craft.phase() + " hp=" + craft.health() + " y=" + craft.getY()
                    + " forcedRtb=" + craft.forcedRtb() + " sawDepart=" + sawDepart + " sawReturn=" + sawReturn);
            h.assertTrue(craft.forcedRtb(), "Low-hover abort must latch forcedRtb=true (phase=" + craft.phase() + " hp=" + craft.health() + ")");
            h.assertTrue(craft.health() >= 121.0F && craft.health() <= 161.0F,
                    "Test exercises the 121..161 HP vulnerable range (actual hp=" + craft.health() + ")");
            h.assertTrue(sawDepart && sawReturn,
                    "Aborted low-HP helicopter must transition DEPART -> RETURN (depart=" + sawDepart + " return=" + sawReturn + ")");
            h.assertFalse(craft.combat().start(), "combat.start() must refuse while forcedRtb is latched");

            // Verify forcedRtb persists across save/load
            var saved = new CompoundTag();
            craft.saveWithoutId(saved);
            var craft2 = ModEntities.BLACKWATCH_HELICOPTER.get().create(level);
            craft2.load(saved);
            h.assertTrue(craft2.forcedRtb(), "forcedRtb latch must survive NBT save/load");
            craft2.discard();
            h.succeed();
        } finally {
            craft.discard();
            pilot.discard();
            caller.discard();
            horde.forEach(Entity::discard);
        }
    }

    // -------------------------------------------------------------------------
    // P2-02: Consumed officer reveals ONLY scoped jurisdiction into 120s temp ledger (never permanent knownSites)
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p2_02", timeoutTicks = 200)
    public static void p2_02_consumedOfficerGrantsScoped120sTempIntelOnly(GameTestHelper h) {
        var level = h.getLevel();
        var data = MilitaryCampaignData.get(level);
        var server = level.getServer();
        var prevOutbreak = OutbreakData.get(server).save(new CompoundTag(), level.registryAccess());
        var at = h.absolutePos(new BlockPos(5, 2, 5));
        var player = makeCommander(level, at, "IntelConsumer");
        var officer = ModEntities.MILITARY_SOLDIER.get().create(level);
        // Keep inSectorPost at the exact officer block so random GameTest world offsets can NEVER split them across a 256-block DistrictTerritory cell boundary
        var inSectorPost = new DistrictCampaign.Post(UUID.randomUUID(), at, false);
        var farSectorPost = new DistrictCampaign.Post(UUID.randomUUID(), at.east(512), false);
        try {
            OutbreakData.get(server).start(level.getGameTime());
            data.crisisPosts.put(inSectorPost.id, inSectorPost);
            data.crisisPosts.put(farSectorPost.id, farSectorPost);

            officer.setPos(at.getBottomCenter());
            officer.setCommandRole(MilitaryRole.OFFICER);
            level.addFreshEntity(officer);

            long now = level.getGameTime();
            MilitaryCampaignSystem.consumed(player, officer);

            h.assertTrue(data.survey.knows(player.getUUID(), inSectorPost.id, now),
                    "Consumed officer must reveal same-sector post in timed temp intel");
            h.assertFalse(data.survey.knowsPermanent(player.getUUID(), inSectorPost.id),
                    "Officer intel must NEVER enter permanent knownSites");
            h.assertFalse(data.survey.knows(player.getUUID(), farSectorPost.id, now),
                    "Unposted officer must NOT reveal posts outside their sector");
            h.assertTrue(data.survey.knows(player.getUUID(), inSectorPost.id, now + UrbanSurvey.OFFICER_INTEL_TICKS - 1L),
                    "Officer intel must stay valid through tick 2399");
            h.assertFalse(data.survey.knows(player.getUUID(), inSectorPost.id, now + UrbanSurvey.OFFICER_INTEL_TICKS),
                    "Officer intel must expire strictly AT 120 seconds (tick +2400)");
            h.succeed();
        } finally {
            data.crisisPosts.remove(inSectorPost.id);
            data.crisisPosts.remove(farSectorPost.id);
            data.setDirty();
            officer.discard();
            level.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            server.overworld().getDataStorage().set("blacklight_outbreak", OutbreakData.load(prevOutbreak, level.registryAccess()));
        }
    }

    // -------------------------------------------------------------------------
    // P2-03 & P2-04: ReconFireNet prunes dead high-priority mark & EvolvedFieldCommand targets active rescuer + stores posture
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p2_03_04", timeoutTicks = 200)
    public static void p2_03_p2_04_reconPrunesDeadMarkAndEvolvedCommandTargetsRescuer(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var prevOutbreak = OutbreakData.get(server).save(new CompoundTag(), level.registryAccess());
        var at = h.absolutePos(new BlockPos(6, 2, 6));
        flatStone(level, at, 6);

        var deadHigh = ModEntities.COMMON_INFECTED.get().create(level);
        var liveLow = ModEntities.COMMON_INFECTED.get().create(level);
        var leader = ModEntities.INFECTED_HOST.get().create(level);
        var minion = ModEntities.COMMON_INFECTED.get().create(level);
        var downedSoldier = ModEntities.MILITARY_SOLDIER.get().create(level);
        var rescuerSoldier = ModEntities.MILITARY_SOLDIER.get().create(level);
        try {
            OutbreakData.get(server).start(level.getGameTime());

            // P2-04: High-priority dead target must NOT shadow live lower-priority target
            deadHigh.setPos(at.east(2).getBottomCenter());
            liveLow.setPos(at.west(2).getBottomCenter());
            level.addFreshEntity(deadHigh);
            level.addFreshEntity(liveLow);
            ReconFireNet.publish(level, deadHigh, false, UUID.randomUUID(), 95);
            ReconFireNet.publish(level, liveLow, false, UUID.randomUUID(), 50);
            deadHigh.kill();
            var resolved = ReconFireNet.resolveHighestPriority(level, at.getCenter(), 48.0, false);
            h.assertTrue(resolved == liveLow, "ReconFireNet must prune dead high-priority mark and resolve live lower-priority target");

            // P2-03: EvolvedFieldCommand persists posture and directs minions onto the active rescuer (not downed body)
            leader.setPos(at.getBottomCenter());
            leader.hostData().putBoolean("Evolved", true);
            leader.setNoAi(false);
            minion.setPos(at.north(1).getBottomCenter());
            minion.setNoAi(false);
            downedSoldier.setPos(at.south(4).getBottomCenter());
            downedSoldier.setNoAi(true);
            downedSoldier.getPersistentData().putLong(CasualtyRescueSystem.DOWNED_UNTIL, level.getGameTime() + 200L);
            rescuerSoldier.setPos(at.south(5).east(1).getBottomCenter());
            rescuerSoldier.setNoAi(true);
            downedSoldier.getPersistentData().putUUID(CasualtyRescueSystem.RESCUER_UUID, rescuerSoldier.getUUID());
            level.addFreshEntity(leader);
            level.addFreshEntity(minion);
            level.addFreshEntity(downedSoldier);
            level.addFreshEntity(rescuerSoldier);

            EvolvedFieldCommand.command(leader);
            h.assertTrue(EvolvedFieldCommand.readPreviousPosture(leader) != null,
                    "EvolvedFieldCommand must persist last posture for utility hysteresis");
            h.assertTrue(minion.getTarget() == rescuerSoldier,
                    "Under AMBUSH_RESCUE, minions must target the active rescuer, not the downed body (got " + minion.getTarget() + ")");

            // P2-03 runtime FLANK_LOGISTICS check: closer bystander near a non-convoy truck must NOT be flagged logistics;
            // minions MUST pick the actual convoy truck driver/crew instead!
            downedSoldier.discard();
            rescuerSoldier.discard();
            leader.getPersistentData().remove(EvolvedFieldCommand.LAST_POSTURE_TAG);
            minion.setTarget(null);

            var data = MilitaryCampaignData.get(level);
            var idleTruck = ModEntities.MILITARY_TRUCK.get().create(level);
            var bystander = ModEntities.MILITARY_SOLDIER.get().create(level);
            var convoyTruck = ModEntities.MILITARY_TRUCK.get().create(level);
            var convoyDriver = ModEntities.MILITARY_SOLDIER.get().create(level);
            var flanker = ModEntities.BLACKLIGHT_HUNTER.get().create(level);
            DistrictCampaign convoyLine = null;
            try {
                idleTruck.setPos(at.east(3).getBottomCenter());
                bystander.setPos(at.east(4).getBottomCenter()); // closer to leader (4m), right beside idle non-convoy truck!
                bystander.setNoAi(true);
                convoyTruck.setPos(at.south(5).getBottomCenter()); // inside clear arena so LOS is 100% unobstructed
                convoyDriver.setPos(at.south(6).getBottomCenter()); // further from leader (6m), real convoy driver!
                convoyDriver.setNoAi(true);
                flanker.setPos(at.west(3).getBottomCenter());
                flanker.setNoAi(true);
                level.addFreshEntity(idleTruck);
                level.addFreshEntity(bystander);
                level.addFreshEntity(convoyTruck);
                level.addFreshEntity(convoyDriver);
                level.addFreshEntity(flanker);
                convoyLine = new DistrictCampaign(at.south(20), convoyTruck.getUUID(), convoyDriver.getUUID(), UUID.randomUUID(), convoyTruck.blockPosition());
                convoyLine.cargo = 8;
                data.lines.add(convoyLine);

                EvolvedFieldCommand.command(leader);
                h.assertTrue(EvolvedFieldCommand.readPreviousPosture(leader) == TacticalUtilityEvaluator.InfectedPosture.FLANK_LOGISTICS,
                        "Active supply convoy must trigger FLANK_LOGISTICS posture (got " + EvolvedFieldCommand.readPreviousPosture(leader) + ")");
                h.assertTrue(minion.getTarget() == convoyDriver,
                        "FLANK_LOGISTICS must target real convoy driver/crew, NOT closer bystander near idle truck (got " + minion.getTarget() + ")");

                // R4 P2-03 cross-truck escort isolation: two active trucks (truckA -> postA with guardA, truckB -> postB with guardB).
                // guardA stands 2m beside truckB (and closer to leader than guardB!), while truckA is >16m away -> MUST target guardB, NOT guardA!
                var truckA = ModEntities.MILITARY_TRUCK.get().create(level);
                var guardA = ModEntities.MILITARY_SOLDIER.get().create(level);
                var guardB = ModEntities.MILITARY_SOLDIER.get().create(level);
                DistrictCampaign lineA = null;
                try {
                    convoyDriver.discard();
                    bystander.discard();
                    idleTruck.discard();
                    leader.getPersistentData().remove(EvolvedFieldCommand.LAST_POSTURE_TAG);
                    minion.setTarget(null);

                    // Place truckA far away (18m west, within 36m scan of leader, >16m from guardA!)
                    truckA.setPos(at.west(18).getBottomCenter());
                    // guardA belongs to truckA's target post, but stands right beside convoyTruck (truckB) and closer to leader!
                    guardA.setPos(at.south(3).getBottomCenter());
                    guardA.setNoAi(true);
                    // guardB belongs to convoyTruck (truckB)'s target post and stands 1m south of convoyTruck (further from leader than guardA!)
                    guardB.setPos(at.south(6).getBottomCenter());
                    guardB.setNoAi(true);
                    level.addFreshEntity(truckA);
                    level.addFreshEntity(guardA);
                    level.addFreshEntity(guardB);

                    var postA = new DistrictCampaign.Post(UUID.randomUUID(), at.west(24), false);
                    postA.guards.add(guardA.getUUID());
                    lineA = new DistrictCampaign(at.west(30), truckA.getUUID(), UUID.randomUUID(), UUID.randomUUID(), truckA.blockPosition());
                    lineA.cargo = 8;
                    lineA.posts.add(postA);
                    lineA.target = postA.id;
                    data.lines.add(lineA);

                    var postB = new DistrictCampaign.Post(UUID.randomUUID(), at.south(24), false);
                    postB.guards.add(guardB.getUUID());
                    convoyLine.posts.add(postB);
                    convoyLine.target = postB.id;
                    convoyLine.returning = false;

                    EvolvedFieldCommand.command(leader);
                    h.assertTrue(EvolvedFieldCommand.readPreviousPosture(leader) == TacticalUtilityEvaluator.InfectedPosture.FLANK_LOGISTICS,
                            "Two-truck scenario must stay in FLANK_LOGISTICS posture");
                    h.assertTrue(minion.getTarget() == guardB,
                            "Cross-truck guardA standing beside truckB must NOT beat truckB's own escort guardB (got " + minion.getTarget() + ")");
                } finally {
                    if (lineA != null) data.lines.remove(lineA);
                    for (Entity e : List.of(truckA, guardA, guardB)) if (!e.isRemoved()) e.discard();
                }
            } finally {
                if (convoyLine != null) data.lines.remove(convoyLine);
                for (Entity e : List.of(idleTruck, bystander, convoyTruck, convoyDriver, flanker)) if (!e.isRemoved()) e.discard();
            }
            h.succeed();
        } finally {
            for (Entity e : List.of(deadHigh, liveLow, leader, minion, downedSoldier, rescuerSoldier)) {
                if (!e.isRemoved()) e.discard();
            }
            server.overworld().getDataStorage().set("blacklight_outbreak", OutbreakData.load(prevOutbreak, level.registryAccess()));
        }
    }

    // -------------------------------------------------------------------------
    // P2-05 & Perf 05: 5 infected across 2-block bucket seam trigger climb + co-located players share 1 query
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p2_05_perf_05", timeoutTicks = 200)
    public static void p2_05_perf_05_bodyPileSeamTriggersClimbAndMergesPlayerQueries(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(6, 2, 6));
        flatStone(level, at, 6);
        // Align seam onto an exact 3-block bucket boundary so x=seamX-0.35 and x=seamX+0.30 fall in DIFFERENT buckets!
        int seamX = Math.floorDiv(at.getX(), com.codex.blacklight.city.BodyPileClimbSystem.HORIZONTAL_BUCKET_STRIDE)
                * com.codex.blacklight.city.BodyPileClimbSystem.HORIZONTAL_BUCKET_STRIDE
                + com.codex.blacklight.city.BodyPileClimbSystem.HORIZONTAL_BUCKET_STRIDE;
        var p1 = makeCommander(level, at, "PileObserverA");
        var p2 = makeCommander(level, at.east(4), "PileObserverB");
        var target = ModEntities.MILITARY_SOLDIER.get().create(level);
        var horde = new ArrayList<BlacklightCommonInfected>();
        try {
            // Build 2-block stone barricade just south of the infected seam
            int wallZ = at.getZ() + 1;
            for (int dx = -2; dx <= 2; dx++) {
                level.setBlockAndUpdate(new BlockPos(seamX + dx, at.getY(), wallZ), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(seamX + dx, at.getY() + 1, wallZ), Blocks.STONE.defaultBlockState());
            }
            target.setPos(seamX, at.getY(), wallZ + 4.0);
            target.setNoAi(true);
            level.addFreshEntity(target);

            // Split 5 infected 3 + 2 across seamX
            double[] xs = { seamX - 0.35, seamX - 0.20, seamX - 0.10, seamX + 0.10, seamX + 0.30 };
            for (double x : xs) {
                var mob = ModEntities.COMMON_INFECTED.get().create(level);
                mob.setPos(x, at.getY(), wallZ - 0.55);
                mob.setTarget(target);
                mob.setDeltaMovement(Vec3.ZERO);
                level.addFreshEntity(mob);
                horde.add(mob);
            }

            // Wait/advance to gameTime % 10 == 2, place seam cluster cleanly facing wall, and fire BodyPileClimbSystem.onLevelTick
            long delta = (12L - (level.getGameTime() % 10L)) % 10L;
            Runnable triggerSeam = () -> {
                for (int i = 0; i < horde.size(); i++) {
                    var mob = horde.get(i);
                    mob.setPos(xs[i], at.getY(), wallZ - 0.55);
                    mob.setTarget(target);
                    mob.setDeltaMovement(Vec3.ZERO);
                }
                BodyPileClimbSystem.onLevelTick(new LevelTickEvent.Post(() -> true, level));
                try {
                    boolean boosted = horde.stream().anyMatch(m -> m.getDeltaMovement().y >= 0.20);
                    int queries = BodyPileClimbSystem.lastEntityQueryCount();
                    System.out.println("R2_PERF05 coLocatedPlayers=2 mergedQueries=" + queries + " seamClimbTriggered=" + boosted);
                    h.assertTrue(queries == 1, "Two co-located players must merge into 1 entity query (got " + queries + ")");
                    h.assertTrue(boosted, "5 infected split 3+2 across a 2-block bucket seam must trigger climb velocity");
                    h.succeed();
                } finally {
                    horde.forEach(Entity::discard);
                    target.discard();
                    level.removePlayerImmediately(p1, Entity.RemovalReason.DISCARDED);
                    level.removePlayerImmediately(p2, Entity.RemovalReason.DISCARDED);
                }
            };
            if (delta == 0) {
                triggerSeam.run();
            } else {
                h.runAfterDelay((int) delta, triggerSeam);
            }
        } catch (Throwable ex) {
            horde.forEach(Entity::discard);
            target.discard();
            level.removePlayerImmediately(p1, Entity.RemovalReason.DISCARDED);
            level.removePlayerImmediately(p2, Entity.RemovalReason.DISCARDED);
            throw ex;
        }
    }

    // -------------------------------------------------------------------------
    // Perf 02, 04, 06: MilitaryCover 24-point budget, TheaterSkylineSync dimension cache, single formation packet
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_perf_02_04_06", timeoutTicks = 200)
    public static void perf_02_04_06_coverBudgetSkylineSyncCacheAndSingleFormationCommand(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(6, 2, 6));
        flatStone(level, at, 8);
        var owner = makeCommander(level, at, "PerfCommander");
        var enemy = ModEntities.COMMON_INFECTED.get().create(level);
        var soldiers = new ArrayList<MilitarySoldier>();
        var ownedUnits = new ArrayList<BlacklightCommonInfected>();
        var wildUnit = ModEntities.COMMON_INFECTED.get().create(level);
        try {
            // Perf 02: 6 active soldiers scan for cover facing a visible enemy inside the cleared arena -> <= 24 candidates/soldier/scan
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlockAndUpdate(at.offset(1, 0, dz), Blocks.STONE.defaultBlockState());
            }
            enemy.setPos(at.east(7).getBottomCenter());
            enemy.setNoAi(true);
            level.addFreshEntity(enemy);
            com.codex.blacklight.military.MilitaryCover.resetMetricsForTest();
            long t0 = System.nanoTime();
            for (int i = 0; i < 6; i++) {
                var s = ModEntities.MILITARY_SOLDIER.get().create(level);
                s.setPos(at.offset(-4, 0, i - 2).getBottomCenter());
                s.setNoAi(false);
                s.initializeWeapon();
                level.addFreshEntity(s);
                soldiers.add(s);
                var cover = new com.codex.blacklight.military.MilitaryCover(s);
                cover.move(enemy);
            }
            long elapsedNs = System.nanoTime() - t0;
            var metrics = com.codex.blacklight.military.MilitaryCover.metricsSnapshot();
            double candsPerSoldier = metrics.candidatesEvaluated() / 6.0;
            System.out.println("R2_PERF02 soldiers=6 candidatesTotal=" + metrics.candidatesEvaluated()
                    + " candidatesPerSoldier=" + candsPerSoldier
                    + " rayClips=" + metrics.rayClips()
                    + " vehicleQueries=" + metrics.vehicleQueries()
                    + " elapsedMs=" + String.format(java.util.Locale.ROOT, "%.3f", elapsedNs / 1e6));
            h.assertTrue(metrics.candidatesEvaluated() > 0 && candsPerSoldier <= com.codex.blacklight.military.MilitaryCover.CANDIDATE_BUDGET_PER_SCAN,
                    "Candidates per soldier scan must be >0 and <= 24 (got " + candsPerSoldier + ")");

            // Perf 04: TheaterSkylineSync caches snapshot per dimension window (3 reads -> 1 build) and skips when 0 subscribed
            TheaterSkylineSync.resetMetricsForTest();
            var snap1 = TheaterSkylineSync.getOrBuildSnapshot(level);
            var snap2 = TheaterSkylineSync.getOrBuildSnapshot(level);
            var snap3 = TheaterSkylineSync.getOrBuildSnapshot(level);
            h.assertTrue(snap1 == snap2 && snap2 == snap3 && TheaterSkylineSync.snapshotBuildCount() == 1,
                    "3 requests in the same 40-tick window must build exactly 1 cached snapshot (got "
                            + TheaterSkylineSync.snapshotBuildCount() + ")");
            TheaterSkylineSync.resetMetricsForTest();
            TheaterSkylineSync.setSubscribed(owner.getUUID(), false);
            int sentOff = TheaterSkylineSync.syncLevel(level);
            h.assertTrue(sentOff == 0 && TheaterSkylineSync.snapshotBuildCount() == 0,
                    "Unsubscribed dimension must build 0 snapshots and send 0 packets");
            TheaterSkylineSync.setSubscribed(owner.getUUID(), true);
            System.out.println("R2_PERF04 cachedBuildsFor3Calls=1 unsubscribedBuilds=0 unsubscribedPackets=0");

            // Perf 06: Single formation command verifies ownership and assigns exact SwarmFormationPlanner snapped slots
            var ids = new ArrayList<Integer>();
            for (int i = 0; i < 8; i++) {
                var u = ModEntities.COMMON_INFECTED.get().create(level);
                u.setPos(at.offset(-4 + (i % 4), 0, -4 + (i / 4)).getBottomCenter());
                u.setNoAi(false);
                level.addFreshEntity(u);
                SwarmController.handle(owner, "recruit", 1, u.getId(), null, List.of());
                ownedUnits.add(u);
                ids.add(u.getId());
            }
            wildUnit.setPos(at.north(5).getBottomCenter());
            wildUnit.setNoAi(true);
            level.addFreshEntity(wildUnit);
            ids.add(wildUnit.getId()); // Unowned intruder ID must be rejected by server!

            var start = at.offset(-3, 0, 3);
            var end = at.offset(5, 0, 3);
            com.codex.blacklight.network.SwarmFormationPayload.resetMetricsForTest();
            new com.codex.blacklight.network.SwarmFormationPayload("move", 1, start, end, ids).handle(owner);
            int accepted = com.codex.blacklight.network.SwarmFormationPayload.lastAcceptedUnits();
            int received = com.codex.blacklight.network.SwarmFormationPayload.receivedPacketCount();
            h.assertTrue(received == 1 && accepted == 8,
                    "Single formation payload handle must record received=1 and accept only the 8 owned units (recv=" + received + " acc=" + accepted + ")");
            h.assertFalse(SwarmController.bound(wildUnit), "Unowned unit must remain unaffected");
            var expectedSlots = SwarmFormationPlanner.assignSnapped(level, start, end, new ArrayList<>(ownedUnits));
            for (var u : ownedUnits) {
                var actualPos = BlockPos.of(SwarmController.order(u).getLong("Pos"));
                h.assertTrue(actualPos.equals(expectedSlots.get(u.getId())),
                        "Unit " + u.getId() + " assigned pos " + actualPos + " must match preview/planner slot " + expectedSlots.get(u.getId()));
            }
            System.out.println("R3_PERF06 units=8 directServerHandleInvocations=" + received + " accepted=" + accepted + " unownedRejected=1 slotsMatched=8/8");
            h.succeed();
        } finally {
            enemy.discard();
            soldiers.forEach(Entity::discard);
            ownedUnits.forEach(Entity::discard);
            wildUnit.discard();
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
        }
    }

    // -------------------------------------------------------------------------
    // P1-13 (R3): Legacy Tier 3 save migration -> CORPS -> Reinforcement Div -> Escalated Bde -> partial Bn -> FormationDesk.inspect
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r3_p1_13_drilldown", timeoutTicks = 200)
    public static void p1_13_legacyTier3MigrationAndCorpsToPartialBattalionDrillDown(GameTestHelper h) {
        var level = h.getLevel();
        var data = MilitaryCampaignData.get(level);
        var at = h.absolutePos(new BlockPos(6, 2, 6));
        flatStone(level, at, 6);
        var prevRegArmy = data.theaters.get(false);
        var commander = makeCommander(level, at, "Tier3CorpsCmd");
        var officer = ModEntities.MILITARY_COMMANDER.get().create(level);
        var post = new DistrictCampaign.Post(UUID.randomUUID(), at, false);
        try {
            // Construct a genuine legacy 6829da30 Tier 3 save (reinforcedTotal = 86,530 stuffed into base pools, fallen = 120, NO escalatedPools)
            var base = new TheaterArmy(false);
            var baseFront = base.registerLeaf(post.id, 0);
            h.assertTrue(base.mobilize(baseFront, TheaterArmy.Grade.CORPS, 2000) == 2000, "Must mobilize base front");
            h.assertTrue(base.casualty(baseFront, 120) == 120, "Must record 120 legacy casualties");
            var legacyTag = base.save();
            int extra = TheaterEscalationSystem.targetAuthorized(false, 3) - FutianForce.TOTAL; // 86,530
            int[] res = legacyTag.getIntArray("reserve");
            // Reproduce authentic 6829da30 incremental-pulse reinforcement loop (21 x 4096 + 514), skewing pools 0..7 vs 10..27!
            int remPulse = extra;
            while (remPulse > 0) {
                int pulse = Math.min(4096, remPulse);
                int per = pulse / FutianForce.POOLS, rem = pulse % FutianForce.POOLS;
                for (int i = 0; i < FutianForce.POOLS; i++) res[i] += per + (i < rem ? 1 : 0);
                remPulse -= pulse;
            }
            legacyTag.putIntArray("reserve", res);
            legacyTag.putInt("escalationTier", 3);
            legacyTag.putInt("reinforcedTotal", extra);
            h.assertFalse(legacyTag.contains("escalatedPools"), "Legacy 6829da30 tag must not have escalatedPools");

            var migrated = TheaterArmy.load(legacyTag);
            h.assertTrue(migrated.totalAuthorized() == 102_400 && migrated.fallen == 120
                    && migrated.living() + migrated.fallen == 102_400
                    && migrated.packages.length == FutianForce.POOLS + 170,
                    "Legacy Tier 3 incremental-pulse save must migrate into 198 pools conserving all 102,400 personnel and 120 fallen");
            var migratedFront = migrated.fronts.get(post.id);
            for (int p = 0; p < migrated.packages.length; p++) {
                int liveP = migrated.reserve[p] + migratedFront.reinforcements[p];
                h.assertTrue(liveP >= 0 && liveP <= migrated.poolCapacity(p),
                        "Migrated pool #" + p + " live strength (" + liveP + ") must NEVER exceed poolCapacity (" + migrated.poolCapacity(p) + ")");
            }

            data.theaters.put(false, migrated);
            data.crisisPosts.put(post.id, post);
            var front = migrated.fronts.get(post.id);

            // Equip real CORPS commander office on player via DisguiseIdentity + TheaterCommand.post
            officer.setPos(at.east(3).getBottomCenter());
            officer.setNoAi(true);
            TheaterCommand.post(officer, migrated, front, TheaterArmy.Grade.CORPS);
            level.addFreshEntity(officer);
            var identity = com.codex.blacklight.disguise.DisguiseIdentity.capture(officer);
            com.codex.blacklight.disguise.DisguiseSystem.captured(commander, identity);
            var st = commander.getData(ModAttachments.PLAYER_STATE);
            st.setDisguised(true);
            st.raiseAlert(-100);
            commander.setData(ModAttachments.PLAYER_STATE, st);

            var office = CommandAccess.current(commander);
            h.assertTrue(office != null && office.grade() == TheaterArmy.Grade.CORPS,
                    "Commander must hold live CORPS CommandAccess.Office");
            var view = TheaterCommand.view(level, data, commander, office);
            var postView = view.posts().stream().filter(p -> p.id().equals(post.id)).findFirst().orElse(null);
            h.assertTrue(postView != null && postView.authorized() == 102_400 && postView.pools() == 198,
                    "TheaterView.Post must transmit authorized=102400 and pools=198 to player UI");

            // Round-trip TheaterView over FriendlyByteBuf to verify wire serialization too!
            var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            com.codex.blacklight.network.TheaterView.Post decodedPost;
            try {
                view.write(buf);
                decodedPost = com.codex.blacklight.network.TheaterView.read(buf).posts().stream()
                        .filter(p -> p.id().equals(post.id)).findFirst().orElseThrow();
            } finally {
                buf.release();
            }
            h.assertTrue(decodedPost.authorized() == 102_400 && decodedPost.pools() == 198,
                    "Wire-decoded TheaterView.Post must preserve authorized=102400 and pools=198");

            // Drill from CORPS(6) -> 11th Reinforcement Div(5) -> 3rd Escalated Bde(4) -> last partial Escalated Bn #197(3)
            // using the exact dist-independent FormationTree shared by client FormationCanvas!
            var corpsBranches = com.codex.blacklight.network.FormationTree.visibleBranches(decodedPost, 6, 0);
            h.assertTrue(corpsBranches.size() == 2 + 11,
                    "CORPS root must expose base Army Div + Marine Regt + 11 Reinforcement Divisions (got " + corpsBranches.size() + ")");
            var lastDiv = corpsBranches.getLast();
            var divBranches = com.codex.blacklight.network.FormationTree.visibleBranches(decodedPost, lastDiv.grade(), lastDiv.id());
            var lastBde = divBranches.getLast();
            var bdeBranches = com.codex.blacklight.network.FormationTree.visibleBranches(decodedPost, lastBde.grade(), lastBde.id());
            var lastBn = bdeBranches.getLast();
            h.assertTrue(lastBn.grade() == 3 && lastBn.id() == 197 && lastBn.size() == 2
                    && com.codex.blacklight.network.FormationTree.unitSize(decodedPost, 3, lastBn.id()) == 2,
                    "Drill-down must reach partial escalated battalion #197 with strength 2 (got " + lastBn + ")");

            // Server FormationDesk.inspect on escalated battalions #196 (394 ready after 120 fallen) and partial #197 (cap=2, 0 ready with 120 fallen) must return valid FormationBooks & organic APCs!
            var book196 = FormationDesk.inspect(commander, new com.codex.blacklight.network.FormationBook.Query(post.id, lastBn.id() - 1, -1));
            var book197 = FormationDesk.inspect(commander, new com.codex.blacklight.network.FormationBook.Query(post.id, lastBn.id(), -1));
            h.assertTrue(book196 != null && book196.battalion() == 196 && book196.ready() == 394 && !book196.hulls().isEmpty(),
                    "FormationDesk.inspect must return valid FormationBook for migrated escalated battalion #196 (book=" + book196 + ")");
            h.assertTrue(book197 != null && book197.battalion() == 197 && book197.ready() == 0 && !book197.hulls().isEmpty(),
                    "FormationDesk.inspect must return valid FormationBook for migrated partial battalion #197 (book=" + book197 + ")");
            h.succeed();
        } finally {
            data.crisisPosts.remove(post.id);
            if (prevRegArmy == null) data.theaters.remove(false); else data.theaters.put(false, prevRegArmy);
            data.setDirty();
            if (!officer.isRemoved()) officer.discard();
            level.removePlayerImmediately(commander, Entity.RemovalReason.DISCARDED);
        }
    }

    // -------------------------------------------------------------------------
    // P2-10 (R3): Preview participants match server handleFormation for coalesced AggregateFormation + anchored units
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r3_p2_10_coalesced", timeoutTicks = 200)
    public static void p2_10_formationPreviewMatchesServerForCoalescedAndAnchoredUnits(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(6, 2, 6));
        flatStone(level, at, 8);
        var owner = makeCommander(level, at, "CoalescedFormOwner");
        var commons = new ArrayList<BlacklightCommonInfected>();
        var hive = ModEntities.BLACKLIGHT_HIVE.get().create(level);
        try {
            for (int i = 0; i < 6; i++) {
                var u = ModEntities.COMMON_INFECTED.get().create(level);
                u.setPos(at.offset(-2 + (i % 3), 0, -2 + (i / 3)).getBottomCenter());
                u.setNoAi(false);
                level.addFreshEntity(u);
                SwarmController.handle(owner, "recruit", 1, u.getId(), null, List.of());
                h.assertTrue(SwarmController.bound(u), "Common unit #" + i + " must be recruited");
                commons.add(u);
            }
            hive.setPos(at.east(4).getBottomCenter());
            hive.setNoAi(false);
            hive.setHealth(10.0F); // High-HP apex/anchored hive requires weakening before recruit (SwarmUnits.needsWeakening)
            level.addFreshEntity(hive);
            SwarmController.handle(owner, "recruit", 1, hive.getId(), null, List.of());
            h.assertTrue(SwarmController.bound(hive), "Anchored Hive must be recruited");

            // Form a real 6-unit AggregateFormation among the 6 common infected
            var commonIds = commons.stream().map(Entity::getId).toList();
            SwarmController.handle(owner, "aggregate", 1, -1, null, commonIds);
            h.assertTrue(commons.getFirst().aggregate != null, "6 common infected must link into an AggregateFormation");

            // Select ONLY 1 coalesced member + 1 anchored Hive!
            var partialSelection = List.of(commons.getFirst().getId(), hive.getId());
            var snapshot = SwarmController.snapshot(owner);
            var previewParticipants = SwarmFormationPlanner.resolveFormationParticipants(
                    snapshot.members(), m -> partialSelection.contains(m.entityId()));
            h.assertTrue(previewParticipants.size() == 6,
                    "Client preview participants must expand single selected coalesced member to 6 and exclude anchored Hive (got "
                            + previewParticipants.size() + ")");

            var start = at.offset(-3, 0, 4);
            var end = at.offset(3, 0, 4);
            var previewSlots = SwarmFormationPlanner.previewSnappedSlots(level, start, end, previewParticipants.size());
            int accepted = SwarmController.handleFormation(owner, "move", 1, start, end, partialSelection);
            h.assertTrue(accepted == previewSlots.size() && accepted == 6,
                    "Server accepted units (" + accepted + ") must exactly equal client preview slot count (" + previewSlots.size() + ")");
            h.succeed();
        } finally {
            for (var u : commons) if (!u.isRemoved()) u.discard();
            if (!hive.isRemoved()) hive.discard();
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
        }
    }

    // -------------------------------------------------------------------------
    // Perf 05 (R3): Merged intersecting diagonal player boxes (0,0)+(120,120) must reject out-of-range corner mob at (0,120)
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r3_perf_05_corner", timeoutTicks = 200)
    public static void perf_05_mergedPlayerBoxesRejectOutOfRangeCornerMobs(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(6, 2, 6));
        flatStone(level, at, 6);
        // Place corner mob right inside loaded arena at `at`; place player A 120 blocks north (0,-120) and player B 120 blocks east (+120,0).
        // Their 64m boxes intersect at (+60,-60), so mergePlayerBoxes merges them into 1 AABB covering `at`, YET `at` is outside BOTH raw boxes!
        var pA = makeCommander(level, at.north(120), "DiagPlayerA");
        var pB = makeCommander(level, at.east(120), "DiagPlayerB");
        var target = ModEntities.MILITARY_SOLDIER.get().create(level);
        var cornerHorde = new ArrayList<BlacklightCommonInfected>();
        try {
            int wallZ = at.getZ() + 1;
            for (int dx = -2; dx <= 2; dx++) {
                level.setBlockAndUpdate(new BlockPos(at.getX() + dx, at.getY(), wallZ), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(at.getX() + dx, at.getY() + 1, wallZ), Blocks.STONE.defaultBlockState());
            }
            target.setPos(at.getX(), at.getY(), wallZ + 4.0);
            target.setNoAi(true);
            level.addFreshEntity(target);
            for (int i = 0; i < 5; i++) {
                var mob = ModEntities.COMMON_INFECTED.get().create(level);
                mob.setPos(at.getX() - 0.4 + i * 0.2, at.getY(), wallZ - 0.55);
                mob.setTarget(target);
                mob.setDeltaMovement(Vec3.ZERO);
                level.addFreshEntity(mob);
                cornerHorde.add(mob);
            }
            long delta = (12L - (level.getGameTime() % 10L)) % 10L;
            Runnable checkCorner = () -> {
                for (int i = 0; i < cornerHorde.size(); i++) {
                    var mob = cornerHorde.get(i);
                    mob.setPos(at.getX() - 0.4 + i * 0.2, at.getY(), wallZ - 0.55);
                    mob.setTarget(target);
                    mob.setDeltaMovement(Vec3.ZERO);
                }
                BodyPileClimbSystem.onLevelTick(new LevelTickEvent.Post(() -> true, level));
                try {
                    boolean anyBoosted = cornerHorde.stream().anyMatch(m -> m.getDeltaMovement().y >= 0.20);
                    int queries = BodyPileClimbSystem.lastEntityQueryCount();
                    int candidates = BodyPileClimbSystem.lastCandidateMobCount();
                    System.out.println("R3_PERF05_CORNER mergedQueries=" + queries + " candidateMobs=" + candidates + " anyBoosted=" + anyBoosted);
                    h.assertTrue(queries == 1, "Two diagonally overlapping players must merge into 1 query (got " + queries + ")");
                    h.assertTrue(candidates == 0 && !anyBoosted,
                            "Corner horde outside both raw player boxes must be rejected (candidates=" + candidates + " boosted=" + anyBoosted + ")");
                    h.succeed();
                } finally {
                    cornerHorde.forEach(Entity::discard);
                    target.discard();
                    level.removePlayerImmediately(pA, Entity.RemovalReason.DISCARDED);
                    level.removePlayerImmediately(pB, Entity.RemovalReason.DISCARDED);
                }
            };
            if (delta == 0) checkCorner.run();
            else h.runAfterDelay((int) delta, checkCorner);
        } catch (Throwable ex) {
            cornerHorde.forEach(Entity::discard);
            target.discard();
            level.removePlayerImmediately(pA, Entity.RemovalReason.DISCARDED);
            level.removePlayerImmediately(pB, Entity.RemovalReason.DISCARDED);
            throw ex;
        }
    }
}
