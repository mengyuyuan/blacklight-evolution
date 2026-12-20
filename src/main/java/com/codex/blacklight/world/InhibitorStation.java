package com.codex.blacklight.world;

import com.codex.blacklight.infection.StationPlan;
import com.codex.blacklight.infection.TerrainWards;
import com.codex.blacklight.registry.ModBlocks;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

/** Only block changes and explicit inspections touch the assembly. There is no block entity tick. */
public final class InhibitorStation {
    private static final DustParticleOptions CYAN = new DustParticleOptions(new Vector3f(.04F, .98F, .84F), 1.3F);
    private static final DustParticleOptions GOLD = new DustParticleOptions(new Vector3f(1F, .56F, .06F), 1.3F);

    private InhibitorStation() {}

    static BlockPos control(Level level, BlockPos pos) {
        if (level.getBlockState(pos).is(ModBlocks.TERRAIN_INHIBITOR.get())) return pos;
        for (int i = 0; i < 2; i++) {
            if (!level.getBlockState(pos).is(ModBlocks.INHIBITOR_TANK.get())) break;
            pos = pos.below();
            if (level.getBlockState(pos).is(ModBlocks.TERRAIN_INHIBITOR.get())) return pos;
        }
        return null;
    }

    static TerrainWards.Field inspect(ServerLevel level, BlockPos pos, UUID placer) {
        var field = readParts(level, pos, placer);
        if (level.getBlockState(pos).getValue(TerrainInhibitorBlock.ACTIVE) != field.assembled())
            level.scheduleTick(pos, ModBlocks.TERRAIN_INHIBITOR.get(), 1);
        return field;
    }

    static TerrainWards.Field readParts(ServerLevel level, BlockPos pos, UUID placer) {
        var wards = TerrainWards.get(level);
        var old = wards.install(pos, placer);
        int parts = old.parts();
        for (var slot : StationPlan.SLOTS) {
            var target = slot.position(pos);
            if (!level.hasChunkAt(target)) continue;
            boolean matches = level.getBlockState(target).is(slot.pipe()
                    ? ModBlocks.INHIBITOR_CONDUIT.get() : ModBlocks.INHIBITOR_TANK.get());
            parts = matches ? parts | slot.bit() : parts & ~slot.bit();
        }
        return wards.setParts(old, parts);
    }

    /** Reverse offsets let a missing part shrink its field even across an unloaded chunk boundary. */
    static void component(Level world, BlockPos part, boolean pipe, boolean placed) {
        if (!(world instanceof ServerLevel level)) return;
        var wards = TerrainWards.get(level);
        for (var slot : StationPlan.SLOTS) {
            if (pipe != slot.pipe()) continue;
            var origin = slot.origin(part);
            var field = wards.at(origin);
            if (field == null) continue;
            int mask = placed ? field.parts() | slot.bit() : field.parts() & ~slot.bit();
            var updated = wards.setParts(field, mask);
            if (field.assembled() != updated.assembled() && level.hasChunkAt(origin))
                level.scheduleTick(origin, ModBlocks.TERRAIN_INHIBITOR.get(), 1);
        }
    }

    static void display(ServerPlayer player, BlockPos origin) {
        var level = player.serverLevel();
        var field = inspect(level, origin, null);
        int missing = StationPlan.missing(field.parts());
        if (!player.isShiftKeyDown() || missing == 0) {
            WardSurvey.report(player, field);
            return;
        }
        int tanks = Integer.bitCount(missing & StationPlan.TANKS);
        int pipes = Integer.bitCount(missing) - tanks;
        var text = Component.translatable("ward.blacklight.missing",
                Component.translatable("ward.blacklight.tanks", tanks).withStyle(ChatFormatting.AQUA),
                Component.translatable("ward.blacklight.pipes", pipes).withStyle(ChatFormatting.GOLD));
        player.displayClientMessage(text, true);
        for (var slot : StationPlan.SLOTS) {
            if ((missing & slot.bit()) == 0) continue;
            var p = slot.position(origin);
            level.sendParticles(player, slot.pipe() ? GOLD : CYAN, true, p.getX() + .5,
                    p.getY() + (slot.pipe() ? .2 : .47), p.getZ() + .5, 14, .15, slot.pipe() ? .035 : .25, .15, 0);
        }
    }
}
