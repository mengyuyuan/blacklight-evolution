package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.codex.blacklight.swarm.SwarmRoster;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class SwarmHostReserveGameTest {
    @GameTest(template = "blackwatch_arena", batch = "swarm_panel_missions")
    public static void squadFourAndReserveChooseAndRecallSeparateMissions(GameTestHelper h) {
        var level = h.getLevel();
        var owner = owner(level, h.absolutePos(new BlockPos(4, 2, 4)));
        var data = MilitaryCampaignData.get(level);
        var outbreak = OutbreakData.get(level.getServer());
        var original = outbreak.save(new CompoundTag(), level.registryAccess());
        var squad = h.spawn(ModEntities.COMMON_INFECTED.get(), 5, 2, 4);
        var spare = h.spawn(ModEntities.COMMON_INFECTED.get(), 4, 2, 5);
        squad.setNoAi(false);
        spare.setNoAi(false);
        var target = new BlockPos(100000, 0, -100000);
        var left = new MilitaryCampaignData.Operation(UUID.randomUUID(), "panel-1", MilitaryCampaignData.Kind.COLONY, target, null, -1);
        var right = new MilitaryCampaignData.Operation(UUID.randomUUID(), "panel-2", MilitaryCampaignData.Kind.COLONY, target.east(512), null, -1);
        try {
            outbreak.start(level.getGameTime());
            for (var op : java.util.List.of(left, right)) {
                op.members.add(UUID.randomUUID());
                data.operations.put(op.id, op);
                data.survey.noteSite(owner.getUUID(),op.id);
            }
            com.codex.blacklight.swarm.SwarmController.handle(owner, "recruit", 4, squad.getId(), null, java.util.List.of());
            SwarmCampaignSystem.control(owner, new SwarmCampaignRequestPayload(Action.GATHER, 4, null));
            var s = SwarmCampaignSystem.control(owner, new SwarmCampaignRequestPayload(Action.DISPATCH_SQUAD, 4, left.id));
            h.assertTrue(left.id.equals(s.squadMission()) && s.hostMission() == null, "only the squad departs");
            s = SwarmCampaignSystem.control(owner, new SwarmCampaignRequestPayload(Action.DISPATCH_HOST, 4, right.id));
            h.assertTrue(right.id.equals(s.hostMission()) && left.target.equals(s.squadPos()) && right.target.equals(s.hostPos()), "reopened state preserves both mission destinations");
            s = SwarmCampaignSystem.control(owner, new SwarmCampaignRequestPayload(Action.RECALL_SQUAD, 4, right.id));
            h.assertTrue(s.affected() == 0 && right.id.equals(s.hostMission()), "a stale or mismatched recall cannot recall the other force");
            s = SwarmCampaignSystem.control(owner, new SwarmCampaignRequestPayload(Action.RECALL_HOST, 4, right.id));
            h.assertTrue(s.hostMission() == null && left.id.equals(s.squadMission()) && data.hosts.get(owner.getUUID()).bodies.containsKey(spare.getUUID()), "only the original reserve returned");
            h.succeed();
        } finally {
            for (var op : java.util.List.of(left, right)) { data.sorties.remove(op.id); data.operations.remove(op.id); }
            data.hosts.remove(owner.getUUID());
            SwarmRoster.get(level).release(squad.getUUID());
            if (!squad.isRemoved()) squad.discard();
            if (!spare.isRemoved()) spare.discard();
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
            var restored = OutbreakData.load(original, level.registryAccess());
            level.getServer().overworld().getDataStorage().set("blacklight_outbreak", restored);
            restored.setDirty();
        }
    }

    private static ServerPlayer owner(ServerLevel level, BlockPos at) {
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "host-owner"));
        owner.setGameMode(GameType.SURVIVAL);
        owner.setPos(at.getBottomCenter());
        level.addNewPlayer(owner);
        var state = owner.getData(ModAttachments.PLAYER_STATE);
        state.infect();
        state.setPrototypeMode(true);
        owner.setData(ModAttachments.PLAYER_STATE, state);
        owner.setData(ModAttachments.EVOLUTION_MILESTONES, new EvolutionMilestones(EvolutionMilestones.PERCENT));
        return owner;
    }

    @GameTest(template = "blackwatch_arena", batch = "swarm_host_gather")
    public static void gathersWildBodiesAndCallsAtMostFour(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(6, 4, 6));
        var owner = owner(level, at);
        var data = MilitaryCampaignData.get(level);
        var roster = SwarmRoster.get(level);
        var names = new LinkedHashMap<UUID, String>();
        var occupiedSlots = new ArrayList<UUID>();
        try {
            for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) {
                var stand = at.offset(x, 0, z);
                level.setBlockAndUpdate(stand.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(stand, Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(stand.above(), Blocks.AIR.defaultBlockState());
            }
            for (int i = 0; i < 17; i++) {
                var mob = ModEntities.COMMON_INFECTED.get().create(level);
                mob.setPos(at.offset(i % 5 - 2, 0, i / 5 - 2).getBottomCenter());
                String name = "Reserve scout " + i;
                mob.setCustomName(Component.literal(name));
                mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STICK));
                names.put(mob.getUUID(), name);
                h.assertTrue(level.addFreshEntity(mob), "wild fixture joins before recruitment");
            }
            h.assertTrue(SwarmHostReserve.gather(owner, false) == 16 && SwarmHostReserve.gather(owner, false) == 1,
                    "seventeen independent entities enter the reserve in two batches");
            var saved = MilitaryCampaignData.load(data.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            var reserve = saved.hosts.get(owner.getUUID());
            h.assertTrue(reserve != null && reserve.bodies.keySet().equals(names.keySet())
                    && names.keySet().stream().noneMatch(id -> level.getEntity(id) != null), "original bodies persisted exactly once");
            data.hosts.put(owner.getUUID(), reserve);
            h.assertTrue(SwarmHostReserve.call(owner) == 4 && roster.count(owner.getUUID()) == 4
                    && reserve.bodies.size() == 13, "one call fills four nearby slots");
            for (var entry : names.entrySet()) {
                var entity = level.getEntity(entry.getKey());
                if (reserve.bodies.containsKey(entry.getKey())) {
                    h.assertTrue(entity == null, "reserve entry is not simultaneously loaded");
                } else {
                    h.assertTrue(entity instanceof BlacklightCommonInfected mob && mob.hasCustomName()
                            && entry.getValue().equals(mob.getCustomName().getString()) && mob.getMainHandItem().is(Items.STICK)
                            && owner.getUUID().equals(roster.owner(entry.getKey())), "original name, item, UUID and owner restored");
                }
            }
            // Occupied nonlocal slots model members in unloaded chunks without spawning extra fixtures.
            for (int i = 0; i < 22; i++) {
                var id = UUID.randomUUID();
                h.assertTrue(roster.claim(id, owner.getUUID(), 72, 3), "unloaded host occupies three points");
                occupiedSlots.add(id);
            }
            var scout = UUID.randomUUID();
            h.assertTrue(roster.claim(scout, owner.getUUID(), 72), "one common member leaves one free point");
            occupiedSlots.add(scout);
            h.assertTrue(SwarmHostReserve.call(owner) == 1 && SwarmHostReserve.call(owner) == 0
                    && roster.usedPoints(owner.getUUID()) == 72 && reserve.bodies.size() == 12,
                    "one free slot calls exactly one body; a full roster preserves all remaining bodies");
            h.succeed();
        } finally {
            for (var id : occupiedSlots) roster.release(id);
            for (var id : names.keySet()) {
                if (level.getEntity(id) instanceof BlacklightCommonInfected mob) mob.discard();
                roster.release(id);
            }
            data.hosts.remove(owner.getUUID());
            data.setDirty();
            owner.discard();
        }
    }

    @GameTest(template = "blackwatch_arena", batch = "swarm_host_campaign")
    public static void thousandRecordFormationSurvivesRecallAndBattle(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(5, 4, 5));
        var target = at.offset(120000, 0, -120000);
        var owner = owner(level, at);
        var data = MilitaryCampaignData.get(level);
        var colony = new BuildingInfectionData.Colony(target);
        var colonies = BuildingInfectionData.get(level);
        var outbreak = OutbreakData.get(level.getServer());
        var before = outbreak.save(new CompoundTag(), level.registryAccess());
        var op = new MilitaryCampaignData.Operation(UUID.randomUUID(), "host-test:" + UUID.randomUUID(),
                MilitaryCampaignData.Kind.COLONY, target, null, -1);
        var soldier = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
        try {
            outbreak.start(level.getGameTime());
            colonies.colonies.add(colony);
            soldier.setPos(at.getBottomCenter().add(3, 0, 0));
            h.assertTrue(level.addFreshEntity(soldier), "military opponent joined");
            op.expedition = true;
            op.members.add(soldier.getUUID());
            data.base(op.base);
            data.operations.put(op.id, op);
            // Use a saved unit as a template for the strategic load test. The other test recruits live mobs.
            data.survey.noteSite(owner.getUUID(),op.id);
            var template = new CompoundTag();
            var mob = ModEntities.COMMON_INFECTED.get().create(level);
            h.assertTrue(mob.save(template), "registry-backed unit snapshot");
            var reserve = new SwarmHostReserve();
            data.hosts.put(owner.getUUID(), reserve);
            for (int i = 0; i < 1024; i++) {
                UUID id = UUID.randomUUID();
                var row = template.copy();
                row.putUUID("UUID", id);
                reserve.bodies.put(id, row);
            }
            var allIds = Set.copyOf(reserve.bodies.keySet());
            h.assertTrue(SwarmCampaignSystem.dispatchHost(owner, op.id) == 1024 && reserve.bodies.isEmpty(),
                    "whole roster assigned once");
            var reload = MilitaryCampaignData.load(data.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            var sortie = reload.sorties.get(op.id);
            h.assertTrue(sortie != null && sortie.host && sortie.bodies.keySet().equals(allIds),
                    "all 1024 records and their type survive the in-transit save");
            data.sorties.put(op.id, sortie);
            h.assertTrue(SwarmCampaignSystem.recall(owner, 4) == 1 && reserve.bodies.keySet().equals(allIds)
                    && !data.sorties.containsKey(op.id), "recall returns every record");
            h.assertTrue(SwarmCampaignSystem.dispatchHost(owner, op.id) == 1024, "second dispatch accepted");
            var active = data.sorties.get(op.id);
            active.remaining = 20;
            SwarmCampaignSystem.tick(level);
            h.assertTrue(active.remaining == 20, "loaded opponent pauses offscreen resolution");
            soldier.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            SwarmCampaignSystem.tick(level);
            h.assertTrue(op.swarmEngaged && op.phase == MilitaryCampaignData.Phase.RETURN
                    && !data.sorties.containsKey(op.id) && reserve.bodies.keySet().equals(allIds),
                    "resolved encounter returns its original roster");
            h.assertTrue(allIds.stream().noneMatch(id -> level.getEntity(id) != null)
                    && level.getChunkSource().getChunkNow(target.getX() >> 4, target.getZ() >> 4) == null,
                    "thousand-record battle neither materialized units nor loaded the target");
            h.succeed();
        } finally {
            if (!soldier.isRemoved()) soldier.discard();
            owner.discard();
            data.hosts.remove(owner.getUUID());
            data.operations.remove(op.id);
            data.sorties.remove(op.id);
            data.bases.remove(op.base);
            data.setDirty();
            colonies.colonies.remove(colony);
            var restored = OutbreakData.load(before, level.registryAccess());
            level.getServer().overworld().getDataStorage().set("blacklight_outbreak", restored);
            restored.setDirty();
        }
    }
}
