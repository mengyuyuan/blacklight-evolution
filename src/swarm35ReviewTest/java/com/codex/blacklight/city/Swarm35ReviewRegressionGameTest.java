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
            h.succeed();
        } finally {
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
    // P1-04: Unattended bleedout death, through-wall rescue rejection, effective 2-ally rescue, single death count
    // -------------------------------------------------------------------------
    @GameTest(template = "blackwatch_arena", batch = "r2_p1_04", timeoutTicks = 260)
    public static void p1_04_casualtyRescueBleedsOutUnattendedRejectsWallAndCountsDeathOnce(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(5, 2, 5));
        flatStone(level, at, 6);

        var unattended = ModEntities.MILITARY_SOLDIER.get().create(level);
        var walledPatient = ModEntities.MILITARY_SOLDIER.get().create(level);
        var walledAlly = ModEntities.MILITARY_SOLDIER.get().create(level);
        var rescuePatient = ModEntities.MILITARY_SOLDIER.get().create(level);
        var rescuerA = ModEntities.MILITARY_SOLDIER.get().create(level);
        var rescuerB = ModEntities.MILITARY_SOLDIER.get().create(level);
        var midKillPatient = ModEntities.MILITARY_SOLDIER.get().create(level);

        AtomicInteger unattendedDeaths = new AtomicInteger();
        AtomicInteger midKillDeaths = new AtomicInteger();
        java.util.function.Consumer<LivingDeathEvent> deathListener = e -> {
            if (e.getEntity() == unattended) unattendedDeaths.incrementAndGet();
            if (e.getEntity() == midKillPatient) midKillDeaths.incrementAndGet();
        };
        NeoForge.EVENT_BUS.addListener(deathListener);

        try {
            long now = level.getGameTime();
            // Case A: Unattended expires immediately
            unattended.setPos(at.west(4).getBottomCenter());
            unattended.setNoAi(true);
            unattended.setHealth(3.0F);
            unattended.getPersistentData().putLong(CasualtyRescueSystem.DOWNED_UNTIL, now);
            level.addFreshEntity(unattended);
            CasualtyRescueSystem.onSoldierTick(new EntityTickEvent.Post(unattended));
            h.assertTrue(!unattended.isAlive(), "Unattended expired downed soldier must bleed out and die");
            h.assertTrue(unattendedDeaths.get() == 1, "Unattended bleedout death must be recorded exactly once (got " + unattendedDeaths.get() + ")");

            // Case B: Through-wall rescue must be rejected
            var wallBase = at.north(2);
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 0; dy <= 3; dy++) {
                    level.setBlockAndUpdate(wallBase.offset(0, dy, dz), Blocks.STONE.defaultBlockState());
                }
            }
            walledPatient.setPos(wallBase.west(1).getBottomCenter());
            walledAlly.setPos(wallBase.east(1).getBottomCenter());
            walledPatient.setNoAi(true);
            walledAlly.setNoAi(true);
            walledPatient.setHealth(3.0F);
            walledPatient.getPersistentData().putLong(CasualtyRescueSystem.DOWNED_UNTIL, now + 200L);
            level.addFreshEntity(walledPatient);
            level.addFreshEntity(walledAlly);
            h.assertFalse(CasualtyRescueSystem.hasUnobstructedRescueAccess(level, walledAlly, walledPatient),
                    "Solid wall must block rescue access");
            for (int i = 0; i < 12; i++) {
                CasualtyRescueSystem.onSoldierTick(new EntityTickEvent.Post(walledPatient));
            }
            h.assertTrue(walledPatient.getPersistentData().getInt(CasualtyRescueSystem.RESCUE_PROGRESS) == 0,
                    "Through-wall rescue must NOT accumulate rescue progress");

            // Case C: Effective 2-ally open-ground rescue stabilizes patient (real AI allies, incrementing tickCount)
            rescuePatient.setPos(at.south(3).getBottomCenter());
            rescuerA.setPos(at.south(3).east(1).getBottomCenter());
            rescuerB.setPos(at.south(3).west(1).getBottomCenter());
            rescuePatient.setNoAi(false);
            rescuerA.setNoAi(false);
            rescuerB.setNoAi(false);
            rescuePatient.setHealth(3.0F);
            rescuePatient.getPersistentData().putLong(CasualtyRescueSystem.DOWNED_UNTIL, now + 300L);
            level.addFreshEntity(rescuePatient);
            level.addFreshEntity(rescuerA);
            level.addFreshEntity(rescuerB);
            h.assertTrue(CasualtyRescueSystem.hasUnobstructedRescueAccess(level, rescuerA, rescuePatient),
                    "Open-ground ally must have unobstructed rescue access");
            for (int i = 0; i < 80 && CasualtyRescueSystem.isDowned(rescuePatient); i++) {
                rescuePatient.tickCount++;
                CasualtyRescueSystem.onSoldierTick(new EntityTickEvent.Post(rescuePatient));
            }
            h.assertTrue(rescuePatient.isAlive() && !CasualtyRescueSystem.isDowned(rescuePatient) && rescuePatient.getHealth() > 5.0F,
                    "Effective 2-ally rescue must stabilize and revive downed soldier (hp=" + rescuePatient.getHealth() + ")");

            // Case D: Mid-rescue kill clears downed tags and counts death strictly once
            midKillPatient.setPos(at.east(4).getBottomCenter());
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
            for (Entity e : List.of(unattended, walledPatient, walledAlly, rescuePatient, rescuerA, rescuerB, midKillPatient)) {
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
            h.assertFalse(data.survey.knows(player.getUUID(), inSectorPost.id, now + UrbanSurvey.OFFICER_INTEL_TICKS + 1L),
                    "Officer intel must expire strictly after 120 seconds (2400 ticks)");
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
            int accepted = SwarmController.handleFormation(owner, "move", 1, start, end, ids);
            h.assertTrue(accepted == 8, "Single formation packet must accept only the 8 owned units (got " + accepted + ")");
            h.assertFalse(SwarmController.bound(wildUnit), "Unowned unit must remain unaffected");
            var expectedSlots = SwarmFormationPlanner.assignSnapped(level, start, end, new ArrayList<>(ownedUnits));
            for (var u : ownedUnits) {
                var actualPos = BlockPos.of(SwarmController.order(u).getLong("Pos"));
                h.assertTrue(actualPos.equals(expectedSlots.get(u.getId())),
                        "Unit " + u.getId() + " assigned pos " + actualPos + " must match preview/planner slot " + expectedSlots.get(u.getId()));
            }
            System.out.println("R2_PERF06 units=8 packets=1 unownedRejected=1 slotsMatched=8/8");
            h.succeed();
        } finally {
            enemy.discard();
            soldiers.forEach(Entity::discard);
            ownedUnits.forEach(Entity::discard);
            wildUnit.discard();
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
        }
    }
}
