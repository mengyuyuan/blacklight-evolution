package com.codex.blacklight.world;

import com.codex.blacklight.infection.TerrainWards;
import com.codex.blacklight.infection.WardArea;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A passive device. The coverage index is independent of chunk ticking and redstone. */
public final class TerrainInhibitorBlock extends Block {
    public static final BooleanProperty ACTIVE = BlockStateProperties.LIT;
    private static final VoxelShape SHAPE = Shapes.or(
            box(0, 0, 0, 16, 4, 16), box(1, 4, 1, 15, 13, 15),
            box(0, 13, 0, 16, 15, 16), box(4, 15, 4, 12, 16, 12));

    private static final com.mojang.serialization.MapCodec<TerrainInhibitorBlock> CODEC = simpleCodec(TerrainInhibitorBlock::new);
    @Override protected com.mojang.serialization.MapCodec<TerrainInhibitorBlock> codec() { return CODEC; }

    public TerrainInhibitorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(ACTIVE, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ACTIVE);
    }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override public void onPlace(BlockState state, Level level, BlockPos pos, BlockState previous, boolean moving) {
        if (!previous.is(this) && level instanceof ServerLevel server) InhibitorStation.inspect(server, pos, null);
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (level instanceof ServerLevel server && placer instanceof ServerPlayer player) {
            InhibitorStation.inspect(server, pos, player.getUUID());
            // Do not announce protection or add a journal entry if a claim mod rolls placement back.
            server.scheduleTick(pos, this, 1);
        }
    }

    @Override public void tick(BlockState state, ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        var field = InhibitorStation.readParts(level, pos, null);
        boolean running = field.assembled();
        if (running != state.getValue(ACTIVE)) {
            level.setBlock(pos, state.setValue(ACTIVE, running), 3);
            level.playSound(null, pos, running ? SoundEvents.PISTON_EXTEND : SoundEvents.PISTON_CONTRACT,
                    SoundSource.BLOCKS, .55F, running ? 1.15F : .82F);
            if (running) level.sendParticles(ParticleTypes.END_ROD, pos.getX() + .5, pos.getY() + 2.9,
                    pos.getZ() + .5, 9, .25, .14, .25, .023);
        }
        if (field.owner() != null && level.getPlayerByUUID(field.owner()) instanceof ServerPlayer owner) {
            if (!running && state.getValue(ACTIVE)) {
                owner.displayClientMessage(Component.translatable("ward.blacklight.partial",
                        field.area().width(), field.area().depth()).withStyle(ChatFormatting.GOLD), true);
                FieldNotes.record(owner, Component.translatable("ward.blacklight.area",
                        field.area().width(), field.area().depth(), field.area().minX(), field.area().maxX(),
                        field.area().minZ(), field.area().maxZ()));
            } else if (owner.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) < 256)
                WardSurvey.report(owner, field);
        }
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this) && level instanceof ServerLevel server) TerrainWards.get(server).remove(pos);
        super.onRemove(state, level, pos, next, moving);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        if (level instanceof ServerLevel server && player instanceof ServerPlayer reader && !player.isSpectator()) {
            InhibitorStation.display(reader, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override public void appendHoverText(ItemStack stack, net.minecraft.world.item.Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        int side = WardArea.DEFAULT_RADIUS * 2 + 1;
        lines.add(Component.translatable("ward.blacklight.tip.area", side, side).withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("ward.blacklight.tip.scope").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("ward.blacklight.tip.station").withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("ward.blacklight.tip.survey").withStyle(ChatFormatting.GRAY));
    }
}
