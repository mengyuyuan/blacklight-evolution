package com.codex.blacklight.world;

import com.codex.blacklight.infection.TerrainWards;
import com.codex.blacklight.registry.ModBlocks;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Local surface seeding; eligible walls may establish a budgeted building colony. */
public final class TissueSourceBlock extends Block {
    public static final MapCodec<TissueSourceBlock> CODEC = simpleCodec(TissueSourceBlock::new);
    public TissueSourceBlock(Properties properties) { super(properties.randomTicks()); }
    @Override protected MapCodec<? extends Block> codec() { return CODEC; }
    private static final int MAX_SPREAD_PER_TICK = 4;
    private static final java.util.Map<ServerLevel, long[]> SPREAD_BUDGET = new java.util.WeakHashMap<>();

    private static synchronized boolean tryConsumeBudget(ServerLevel level) {
        long now = level.getGameTime();
        long[] bucket = SPREAD_BUDGET.computeIfAbsent(level, ignored -> new long[]{now, 0L});
        if (bucket[0] != now) {
            bucket[0] = now;
            bucket[1] = 0L;
        }
        if (bucket[1] >= MAX_SPREAD_PER_TICK) return false;
        bucket[1]++;
        return true;
    }

    @Override protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!com.codex.blacklight.infection.WorldOutbreakSystem.active(level)
                || !level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)
                || random.nextInt(16) != 0) return;
        Direction outward = Direction.values()[random.nextInt(6)];
        BlockPos target = pos.relative(outward);
        if (!level.hasChunkAt(target) || !level.getWorldBorder().isWithinBounds(target)
                || level.isOutsideBuildHeight(target) || !level.isEmptyBlock(target)
                || !state.isFaceSturdy(level, pos, outward)) return;
        if (TerrainWards.protects(level, pos) || TerrainWards.protects(level, target) || !tryConsumeBudget(level)) return;
        if (!com.codex.blacklight.infection.NaturalInfectionPlacement.place(level,target, ModBlocks.TISSUE_ATTACHMENT.get().defaultBlockState()
                .setValue(TissueAttachmentBlock.FACING, outward.getOpposite())
                .setValue(TissueAttachmentBlock.VARIANT, random.nextInt(3)))) return;
        com.codex.blacklight.infection.BuildingInfectionSystem.considerNaturalCore(level,target,random);
    }
}
