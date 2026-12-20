package com.codex.blacklight.world;

import com.codex.blacklight.infection.OutbreakConfig;
import com.codex.blacklight.registry.ModWorldgen;
import com.mojang.serialization.MapCodec;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

/** Replaces the fixed rarity and in-square steps, before heightmap and biome lookups. */
public final class SurfaceHivePlacement extends PlacementModifier {
    public static final SurfaceHivePlacement INSTANCE = new SurfaceHivePlacement();
    public static final MapCodec<SurfaceHivePlacement> CODEC = MapCodec.unit(INSTANCE);
    private SurfaceHivePlacement() {}

    @Override public Stream<BlockPos> getPositions(PlacementContext context, RandomSource random, BlockPos origin) {
        double chance = OutbreakConfig.surfaceHiveChance();
        if (!(chance > 0)) return Stream.empty();
        int distance = OutbreakConfig.surfaceHiveMinDistance();
        if (distance == 0) {
            // Preserve the original rarity_filter + in_square random sequence at 1/64.
            if (random.nextFloat() >= chance) return Stream.empty();
            return Stream.of(origin.offset(random.nextInt(16), 0, random.nextInt(16)));
        }
        int cx = origin.getX() >> 4, cz = origin.getZ() >> 4;
        int site = HiveSiting.surface(context.getLevel().getSeed(), cx, cz, chance, distance);
        if (site < 0) return Stream.empty();
        return Stream.of(new BlockPos(cx * 16 + (site & 15), origin.getY(), cz * 16 + (site >> 4)));
    }

    @Override public PlacementModifierType<?> type() {
        return ModWorldgen.SURFACE_HIVE.get();
    }
}
