package com.codex.blacklight.infection;

import com.codex.blacklight.apex.ApexTerrainSpread;
import com.codex.blacklight.registry.ModBlocks;
import com.codex.blacklight.registry.ModItems;
import com.codex.blacklight.world.WardSurvey;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class TerrainWardGameTest {
    private static boolean use(ServerPlayer player, BlockPos point) {
        var hit = new BlockHitResult(Vec3.atCenterOf(point).add(0, .5, 0), Direction.UP, point, false);
        player.getCooldowns().removeCooldown(player.getMainHandItem().getItem());
        return player.getMainHandItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit)).consumesAction();
    }

    @GameTest(template="wall_test", batch="terrain_ward", timeoutTicks=50)
    public static void inhibitorSurvivalPlacementAndScanner(GameTestHelper h) {
        var level = h.getLevel();
        var registry = TerrainWards.get(level);
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "WardOwner"));
        var pos = h.absolutePos(new BlockPos(4, 2, 4));
        var a = pos.offset(-2, -1, -1);
        var b = pos.offset(1, -1, 2);
        player.moveTo(Vec3.atBottomCenterOf(pos.west(2)));
        for (var p : new BlockPos[]{pos.below(), a, b, a.west()}) level.setBlock(p, Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        try {
            h.assertTrue(level.getRecipeManager().byKey(net.minecraft.resources.ResourceLocation.tryParse(
                    "blacklight:terrain_inhibitor")).isPresent(), "Missing survival recipe");
            player.setItemInHand(InteractionHand.MAIN_HAND, ModItems.TERRAIN_INHIBITOR.get().getDefaultInstance());
            h.assertTrue(use(player, pos.below()) && player.getMainHandItem().isEmpty()
                    && level.getBlockState(pos).is(ModBlocks.TERRAIN_INHIBITOR.get()), "Actual block item did not place");
            var initial = registry.at(pos);
            h.assertTrue(initial != null && player.getUUID().equals(initial.owner()), "Placement lost ownership");
            h.assertTrue(TerrainWards.protects(level, pos.offset(32, 150, -32))
                    && !TerrainWards.protects(level, pos.east(33)), "Wrong default boundary");
            player.setItemInHand(InteractionHand.MAIN_HAND, ModItems.FIELD_SCANNER.get().getDefaultInstance());
            player.setShiftKeyDown(true);
            h.assertTrue(use(player, pos) && use(player, a) && use(player, a.west()), "Scanner interactions failed");
            h.assertTrue(registry.at(pos) == initial, "Invalid second corner changed field");
            h.assertTrue(use(player, b), "Scanner failed to confirm");
            var selected = registry.at(pos);
            h.assertTrue(selected != initial && selected.area().width() == 4 && selected.area().depth() == 4
                    && TerrainWards.protects(level, a) && TerrainWards.protects(level, b)
                    && !TerrainWards.protects(level, a.west()) && !TerrainWards.protects(level, b.south()),
                    "Changing the footprint left stale columns");
            use(player, pos);
            use(player, a);
            h.assertTrue(WardSurvey.cancel(player) && selected == registry.at(pos), "Cancelling lost coverage");
            var stranger = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "WardVisitor"));
            WardSurvey.mark(stranger, pos);
            WardSurvey.mark(stranger, a.west());
            WardSurvey.mark(stranger, b);
            h.assertTrue(registry.at(pos) == selected, "Visitor changed another player's field");
            use(player, pos);
            use(player, a);
            level.removeBlock(pos, false);
            h.assertTrue(registry.at(pos) == null && !TerrainWards.protects(level, a), "Removal left a field");
            level.setBlock(pos, ModBlocks.TERRAIN_INHIBITOR.get().defaultBlockState(), 3);
            var replacement = registry.at(pos);
            use(player, b);
            h.assertTrue(replacement == registry.at(pos) && replacement.area().width() == 65, "Old scan changed replacement");
        } finally {
            WardSurvey.cancel(player);
            level.removeBlock(pos, false);
        }
        h.succeed();
    }

    @GameTest(template="wall_test", batch="terrain_ward", timeoutTicks=50)
    public static void rejectedInhibitorDoesNotLeaveGhostProtection(GameTestHelper h) {
        var level = h.getLevel();
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "WardVeto"));
        var pos = h.absolutePos(new BlockPos(4, 2, 4));
        player.moveTo(Vec3.atBottomCenterOf(pos.west(2)));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        player.setItemInHand(InteractionHand.MAIN_HAND, ModItems.TERRAIN_INHIBITOR.get().getDefaultInstance());
        boolean[] seen = {false};
        Consumer<BlockEvent.EntityPlaceEvent> veto = event -> {
            if (event.getPos().equals(pos) && event.getEntity() == player) {
                seen[0] = true;
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, BlockEvent.EntityPlaceEvent.class, veto);
        try {
            use(player, pos.below());
            h.assertTrue(seen[0] && level.getBlockState(pos).isAir() && player.getMainHandItem().getCount() == 1,
                    "Cancelled placement did not roll back");
            h.assertTrue(!TerrainWards.protects(level, pos), "Cancelled item left a ghost field");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
            level.removeBlock(pos, false);
            TerrainWards.get(level).remove(pos);
        }
        h.succeed();
    }

    @GameTest(template="wall_test", batch="terrain_ward", timeoutTicks=50)
    public static void terrainWardStopsGrowthButAllowsRecovery(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(3, 2, 3));
        var inside = pos.east();
        var outside = pos.east(2);
        var wards = TerrainWards.get(level);
        var stone = Blocks.STONE.defaultBlockState();
        var soil = ModBlocks.INFECTED_SOIL.get().defaultBlockState();
        for (var p : new BlockPos[]{inside, outside}) level.setBlock(p, stone, 3);
        try {
            level.setBlock(pos, ModBlocks.TERRAIN_INHIBITOR.get().defaultBlockState(), 3);
            wards.calibrate(wards.at(pos), pos.north(), inside.south());
            h.assertTrue(!WorldOutbreakSystem.sanctuary(level, inside)
                    && BuildingInfectionSystem.allowedSite(level, inside), "Terrain field became a general safe zone");
            h.assertTrue(!NaturalInfectionPlacement.place(level, inside, soil)
                    && !NaturalInfectionPlacement.place(level, inside, Blocks.AIR.defaultBlockState())
                    && level.getBlockState(inside).equals(stone), "Protected block changed");
            level.setBlock(outside, Blocks.AIR.defaultBlockState(), 3);
            var wallPatch = ModBlocks.TISSUE_ATTACHMENT.get().defaultBlockState()
                    .setValue(com.codex.blacklight.world.TissueAttachmentBlock.FACING, Direction.WEST);
            h.assertTrue(!NaturalInfectionPlacement.place(level, outside, wallPatch)
                    && level.getBlockState(outside).isAir(), "Outside patch coated the protected wall");
            level.setBlock(outside, stone, 3);
            h.assertTrue(NaturalInfectionPlacement.place(level, outside, soil), "Outside growth was suppressed");
            h.assertTrue(BuildingInfectionSystem.diagnosePlacement(level, inside, true)
                    == BuildingInfectionSystem.PlacementReject.TERRAIN_INHIBITOR
                    && !BuildingInfectionSystem.canRegister(level, inside), "Allowed a new core");
            h.assertTrue(ApexTerrainSpread.isProtectedGreenZone(level, inside, true), "Rival counter-growth bypassed ward");
            level.setBlock(inside, ModBlocks.HIVE_CARAPACE.get().defaultBlockState(), 3);
            var colony = new BuildingInfectionData.Colony(pos.north());
            colony.dead = true;
            colony.assimilation.remember(inside, stone, 0);
            var data = new BuildingInfectionData();
            data.colonies.add(colony);
            BuildingAssimilation.recover(level, data, 1);
            h.assertTrue(level.getBlockState(inside).equals(stone) && colony.assimilation.empty(),
                    "Field prevented the dead colony's normal restoration");
            level.removeBlock(pos, false);
            h.assertTrue(NaturalInfectionPlacement.place(level, inside, soil), "Growth did not resume on removal");
        } finally {
            level.removeBlock(pos, false);
            level.setBlock(inside, stone, 3);
            level.setBlock(outside, stone, 3);
        }
        h.succeed();
    }

    @GameTest(template="wall_test", batch="terrain_ward", timeoutTicks=50)
    public static void protectedFacadeIsNotAnAnchorFromOutside(GameTestHelper h) {
        var level = h.getLevel();
        var wards = TerrainWards.get(level);
        var root = h.absolutePos(new BlockPos(5, 56, 5));
        var emitter = root.south(2);
        var backups = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        try {
            for (int x = -8; x <= 8; x++) for (int y = 0; y <= 13; y++) {
                var p = root.offset(x, y, 1);
                backups.put(p, level.getBlockState(p));
                level.setBlock(p, Blocks.STONE_BRICKS.defaultBlockState(), 2);
            }
            var plan = BuildingBiomassPlan.find(level, root, Direction.NORTH, 123L);
            h.assertTrue(plan != null, "Fixture needs a usable wall");
            level.setBlock(emitter, ModBlocks.TERRAIN_INHIBITOR.get().defaultBlockState(), 3);
            wards.calibrate(wards.at(emitter), emitter.west(8), root.east(8).south());
            h.assertTrue(!TerrainWards.protects(level, root) && TerrainWards.protects(level, root.south())
                    && BuildingBiomassPlan.find(level, root, Direction.NORTH, 123L) == null,
                    "Growth anchored to a protected wall from the outside");
            level.removeBlock(emitter, false);
            h.assertTrue(BuildingBiomassPlan.find(level, root, Direction.NORTH, 123L) != null, "Wall remained locked");
        } finally {
            level.removeBlock(emitter, false);
            backups.forEach((p, state) -> level.setBlock(p, state, 2));
        }
        h.succeed();
    }

    @GameTest(template="wall_test", batch="terrain_ward", timeoutTicks=50)
    public static void terrainWardRoundTripAndOverlap(GameTestHelper h) {
        var level = h.getLevel();
        var source = new BlockPos(-1000001, 65, -1000049);
        var other = source.east(40);
        int cx = source.getX() >> 4, cz = source.getZ() >> 4;
        var owner = UUID.randomUUID();
        var data = new TerrainWards();
        var field = data.setParts(data.install(source, owner), StationPlan.TANKS | StationPlan.EAST_WEST);
        var selected = data.calibrate(field, source.offset(-64, -30, -64), source.offset(64, 50, 64));
        data.install(other, UUID.randomUUID());
        h.assertTrue(data.calibrate(field, source, other) == null && data.at(source) == selected,
                "A stale selection changed the field");
        var copy = TerrainWards.load(data.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
        h.assertTrue(copy.at(source).equals(selected) && copy.at(other).equals(data.at(other)),
                "Lost field, bounds or owner when reloading");
        h.assertTrue(copy.covers(source.getX() - 64, source.getZ() + 64)
                && !copy.covers(source.getX() - 65, source.getZ() + 64), "Negative chunk edge failed");
        copy.remove(source);
        h.assertTrue(!copy.covers(source.getX(), source.getZ()) && copy.covers(other.getX(), other.getZ()),
                "A neighbour lost protection on removal");
        h.assertTrue(level.getChunkSource().getChunkNow(cx, cz) == null, "Query loaded the distant chunk");
        h.succeed();
    }

    @GameTest(template="wall_test", batch="station_assembly", timeoutTicks=100)
    public static void stationCanBeBuiltControllerLastAndRepaired(GameTestHelper h) {
        var level = h.getLevel();
        var origin = h.absolutePos(new BlockPos(5, 48, 5));
        var wards = TerrainWards.get(level);
        var core = ModBlocks.TERRAIN_INHIBITOR.get();
        var tank = ModBlocks.INHIBITOR_TANK.get();
        var pipe = ModBlocks.INHIBITOR_CONDUIT.get();
        for (var slot : StationPlan.SLOTS) {
            if ((slot.bit() & (StationPlan.TANKS | StationPlan.NORTH_SOUTH)) != 0)
                level.setBlock(slot.position(origin), (slot.pipe() ? pipe : tank).defaultBlockState(), 3);
        }
        h.assertTrue(wards.at(origin) == null, "Parts without a controller created protection");
        level.setBlock(origin, core.defaultBlockState(), 3);
        var assembled = wards.at(origin);
        h.assertTrue(assembled != null && assembled.assembled() && assembled.area().width() == 129
                && assembled.area().depth() == 129, "Prebuilt north/south station did not activate");
        h.runAfterDelay(3, () -> {
            h.assertTrue(level.getBlockState(origin).getValue(com.codex.blacklight.world.TerrainInhibitorBlock.ACTIVE)
                    && level.getBlockState(origin.above(2)).getValue(com.codex.blacklight.world.InhibitorTankBlock.PART)
                    == com.codex.blacklight.world.InhibitorTankBlock.Section.CHARGED_CROWN, "Unlit emitter");
            var custom = wards.calibrate(assembled, origin.offset(-62, 0, -31), origin.offset(58, 0, 61));
            h.assertTrue(custom != null && custom.area().width() == 121, "Expanded calibration failed");
            level.removeBlock(origin.north(), false);
            var small = wards.at(origin);
            h.assertTrue(!small.assembled() && small.area().width() == 65
                    && small.selection().equals(custom.area()), "Disconnected pipe lost the saved rectangle");
            h.runAfterDelay(3, () -> {
                h.assertTrue(!level.getBlockState(origin).getValue(com.codex.blacklight.world.TerrainInhibitorBlock.ACTIVE),
                        "Broken station still lit");
                level.setBlock(origin.north(), pipe.defaultBlockState(), 3);
                h.assertTrue(wards.at(origin).equals(custom), "Repair failed to restore coverage");
                level.removeBlock(origin.offset(2, 1, -2), false);
                h.assertTrue(!wards.at(origin).assembled(), "A missing upper tank did not break the station");
                level.removeBlock(origin, false);
                for (var slot : StationPlan.SLOTS) level.removeBlock(slot.position(origin), false);
                h.assertTrue(wards.at(origin) == null, "Controller left ghost protection");
                h.succeed();
            });
        });
    }

    @GameTest(template="wall_test", batch="station_veto", timeoutTicks=70)
    public static void stationVetoedFinalPipeCannotExpandProtection(GameTestHelper h) {
        var level = h.getLevel();
        var origin = h.absolutePos(new BlockPos(5, 42, 5));
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "StationOwner"));
        player.moveTo(Vec3.atBottomCenterOf(origin.south(3)));
        var wards = TerrainWards.get(level);
        var last = origin.west();
        var north = net.minecraft.world.level.block.state.properties.BlockStateProperties.NORTH;
        var east = net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST;
        var south = net.minecraft.world.level.block.state.properties.BlockStateProperties.SOUTH;
        var west = net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST;
        var t = ModBlocks.INHIBITOR_CONDUIT.get().defaultBlockState()
                .setValue(north, true).setValue(east, true).setValue(south, true);
        var rotated = t.rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_90);
        h.assertTrue(!rotated.getValue(north) && rotated.getValue(east) && rotated.getValue(south)
                && rotated.getValue(west), "Blueprint junction must rotate with the station");
        var pipe = ModBlocks.INHIBITOR_CONDUIT.get();
        var tank = ModBlocks.INHIBITOR_TANK.get();
        var core = ModBlocks.TERRAIN_INHIBITOR.get();
        boolean[] seen = {false};
        Consumer<BlockEvent.EntityPlaceEvent> veto = event -> {
            if (event.getPos().equals(last) && event.getEntity() == player) {
                seen[0] = true;
                event.setCanceled(true);
            }
        };
        level.setBlock(origin, core.defaultBlockState(), 3);
        level.setBlock(last.below(), Blocks.STONE.defaultBlockState(), 3);
        for (var slot : StationPlan.SLOTS) {
            if ((slot.bit() & (StationPlan.TANKS | StationPlan.EAST_WEST)) != 0 && !slot.position(origin).equals(last))
                level.setBlock(slot.position(origin), (slot.pipe() ? pipe : tank).defaultBlockState(), 3);
        }
        try {
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, BlockEvent.EntityPlaceEvent.class, veto);
            player.setItemInHand(InteractionHand.MAIN_HAND, ModItems.INHIBITOR_CONDUIT.get().getDefaultInstance());
            use(player, last.below());
            h.assertTrue(seen[0] && level.getBlockState(last).isAir() && !wards.at(origin).assembled()
                    && player.getMainHandItem().getCount() == 1, "Rejected pipe expanded the field");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
            level.removeBlock(origin, false);
            for (var slot : StationPlan.SLOTS) level.removeBlock(slot.position(origin), false);
            level.removeBlock(last.below(), false);
        }
        h.succeed();
    }
}
