package com.codex.blacklight.world;

import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The same inventory block makes a storage column or the controller's central emitter. */
public final class InhibitorTankBlock extends Block {
    public enum Section implements StringRepresentable {
        SINGLE, BASE, TANK, COIL, CROWN, CHARGED_COIL, CHARGED_CROWN;
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public static final EnumProperty<Section> PART = EnumProperty.create("section", Section.class);
    private static final VoxelShape FOOT = Shapes.or(box(0, 0, 0, 16, 4, 16), box(1, 4, 1, 15, 16, 15));
    private static final VoxelShape TOP = Shapes.or(box(1, 0, 1, 15, 13, 15), box(3, 13, 3, 13, 16, 13));
    private static final VoxelShape HEAD = Shapes.or(box(1, 0, 1, 15, 6, 15), box(5, 6, 5, 11, 14, 11),
            box(5, 6, 1, 11, 16, 4), box(5, 6, 12, 11, 16, 15),
            box(1, 6, 5, 4, 16, 11), box(12, 6, 5, 15, 16, 11));

    private static final com.mojang.serialization.MapCodec<InhibitorTankBlock> CODEC = simpleCodec(InhibitorTankBlock::new);
    @Override protected com.mojang.serialization.MapCodec<InhibitorTankBlock> codec() { return CODEC; }

    public InhibitorTankBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(PART, Section.SINGLE));
    }

    public static int light(BlockState state) {
        return switch (state.getValue(PART)) {
            case CHARGED_CROWN -> 15;
            case CHARGED_COIL -> 12;
            case COIL, CROWN -> 3;
            default -> 6;
        };
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART);
    }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(PART)) {
            case TANK -> TOP;
            case CROWN, CHARGED_CROWN -> HEAD;
            default -> FOOT;
        };
    }

    private BlockState form(BlockState below, BlockState above) {
        Section next;
        if (below.getBlock() instanceof TerrainInhibitorBlock) {
            next = below.getValue(TerrainInhibitorBlock.ACTIVE) ? Section.CHARGED_COIL : Section.COIL;
        } else if (below.is(this)) {
            next = switch (below.getValue(PART)) {
                case COIL -> Section.CROWN;
                case CHARGED_COIL -> Section.CHARGED_CROWN;
                default -> Section.TANK;
            };
        } else next = above.is(this) ? Section.BASE : Section.SINGLE;
        return defaultBlockState().setValue(PART, next);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        var pos = context.getClickedPos();
        return form(context.getLevel().getBlockState(pos.below()), context.getLevel().getBlockState(pos.above()));
    }

    @Override public BlockState updateShape(BlockState state, Direction side, BlockState adjacent, LevelAccessor level,
            BlockPos pos, BlockPos neighbor) {
        if (!side.getAxis().isVertical()) return state;
        return form(level.getBlockState(pos.below()), level.getBlockState(pos.above()));
    }

    @Override public void onPlace(BlockState state, Level level, BlockPos pos, BlockState previous, boolean moving) {
        if (!previous.is(this)) InhibitorStation.component(level, pos, false, true);
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this)) InhibitorStation.component(level, pos, false, false);
        super.onRemove(state, level, pos, next, moving);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        var origin = InhibitorStation.control(level, pos);
        if (origin == null) return InteractionResult.PASS;
        if (player instanceof ServerPlayer reader && !player.isSpectator()) InhibitorStation.display(reader, origin);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (state.getValue(PART) != Section.CHARGED_CROWN) return;
        double x = pos.getX() + .5, y = pos.getY() + .86, z = pos.getZ() + .5;
        level.addParticle(ParticleTypes.END_ROD, x, y, z, 0, .024 + random.nextDouble() * .02, 0);
        if (random.nextInt(8) == 0) level.addParticle(ParticleTypes.CLOUD, x, y, z, 0, .025, 0);
    }

    @Override public void appendHoverText(ItemStack stack, net.minecraft.world.item.Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("ward.blacklight.tip.tank").withStyle(ChatFormatting.AQUA));
    }
}
