package com.codex.blacklight.world;

import com.codex.blacklight.registry.ModBlocks;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class InhibitorConduitBlock extends Block {
    private static final BooleanProperty N = BlockStateProperties.NORTH, E = BlockStateProperties.EAST,
            S = BlockStateProperties.SOUTH, W = BlockStateProperties.WEST;
    private static final VoxelShape[] SHAPES = shapes();

    private static VoxelShape[] shapes() {
        var shapes = new VoxelShape[16];
        for (int mask = 0; mask < 16; mask++) {
            var shape = box(2, 0, 2, 14, 5, 14);
            if ((mask & 1) != 0) shape = Shapes.or(shape, box(3, 0, 0, 13, 4, 2));
            if ((mask & 2) != 0) shape = Shapes.or(shape, box(14, 0, 3, 16, 4, 13));
            if ((mask & 4) != 0) shape = Shapes.or(shape, box(3, 0, 14, 13, 4, 16));
            if ((mask & 8) != 0) shape = Shapes.or(shape, box(0, 0, 3, 2, 4, 13));
            shapes[mask] = shape.optimize();
        }
        return shapes;
    }

    private static final com.mojang.serialization.MapCodec<InhibitorConduitBlock> CODEC = simpleCodec(InhibitorConduitBlock::new);
    @Override protected com.mojang.serialization.MapCodec<InhibitorConduitBlock> codec() { return CODEC; }

    public InhibitorConduitBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(N, false).setValue(E, false).setValue(S, false).setValue(W, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(N, E, S, W);
    }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[(state.getValue(N) ? 1 : 0) | (state.getValue(E) ? 2 : 0)
                | (state.getValue(S) ? 4 : 0) | (state.getValue(W) ? 8 : 0)];
    }

    private boolean connects(BlockState s) {
        return s.is(this) || s.is(ModBlocks.TERRAIN_INHIBITOR.get()) || s.is(ModBlocks.INHIBITOR_TANK.get());
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        var l = context.getLevel();
        var p = context.getClickedPos();
        return defaultBlockState().setValue(N, connects(l.getBlockState(p.north())))
                .setValue(E, connects(l.getBlockState(p.east()))).setValue(S, connects(l.getBlockState(p.south())))
                .setValue(W, connects(l.getBlockState(p.west())));
    }

    @Override public BlockState updateShape(BlockState state, Direction side, BlockState adjacent, LevelAccessor level,
            BlockPos pos, BlockPos neighbor) {
        return switch (side) {
            case NORTH -> state.setValue(N, connects(adjacent));
            case EAST -> state.setValue(E, connects(adjacent));
            case SOUTH -> state.setValue(S, connects(adjacent));
            case WEST -> state.setValue(W, connects(adjacent));
            default -> state;
        };
    }

    @Override public BlockState rotate(BlockState state, Rotation rotation) {
        return switch (rotation) {
            case NONE -> state;
            case CLOCKWISE_90 -> sides(state, W, N, E, S);
            case CLOCKWISE_180 -> sides(state, S, W, N, E);
            case COUNTERCLOCKWISE_90 -> sides(state, E, S, W, N);
        };
    }

    @Override public BlockState mirror(BlockState state, Mirror mirror) {
        return switch (mirror) {
            case NONE -> state;
            case LEFT_RIGHT -> sides(state, S, E, N, W);
            case FRONT_BACK -> sides(state, N, W, S, E);
        };
    }

    private static BlockState sides(BlockState state, BooleanProperty n, BooleanProperty e,
            BooleanProperty s, BooleanProperty w) {
        return state.setValue(N, state.getValue(n)).setValue(E, state.getValue(e))
                .setValue(S, state.getValue(s)).setValue(W, state.getValue(w));
    }

    @Override public void onPlace(BlockState state, Level level, BlockPos pos, BlockState previous, boolean moving) {
        if (!previous.is(this)) InhibitorStation.component(level, pos, true, true);
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this)) InhibitorStation.component(level, pos, true, false);
        super.onRemove(state, level, pos, next, moving);
    }

    @Override public void appendHoverText(ItemStack stack, net.minecraft.world.item.Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("ward.blacklight.tip.pipe").withStyle(ChatFormatting.GOLD));
    }
}
