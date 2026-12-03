package com.codex.blacklight.world;

import com.codex.blacklight.infection.BuildingInfectionSystem;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;

/** Fixed core, separate from the Hydra gateway and from authored city hive ports. */
public final class BuildingInfectionCoreBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final MapCodec<BuildingInfectionCoreBlock> CODEC = simpleCodec(BuildingInfectionCoreBlock::new);
    public BuildingInfectionCoreBlock(Properties p) {
        super(p); registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(TissueAttachmentBlock.AGE, 0));
    }
    @Override protected MapCodec<? extends HorizontalDirectionalBlock> codec() { return CODEC; }
    @Override public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos,BlockState state) { return new BuildingHeartBlockEntity(pos,state); }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, TissueAttachmentBlock.AGE); }
    @Override public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
            java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(net.minecraft.network.chat.Component.translatable("building.blacklight.tooltip.warning")
                .withStyle(net.minecraft.ChatFormatting.DARK_RED, net.minecraft.ChatFormatting.BOLD));
        tooltip.add(net.minecraft.network.chat.Component.translatable("building.blacklight.tooltip.effect")
                .withStyle(net.minecraft.ChatFormatting.RED));
        tooltip.add(net.minecraft.network.chat.Component.translatable("building.blacklight.tooltip.usage")
                .withStyle(net.minecraft.ChatFormatting.GRAY));
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext c) {
        if(c.getLevel() instanceof ServerLevel server) {
            var reject = BuildingInfectionSystem.diagnosePlacement(server, c.getClickedPos(), true);
            if (reject != null) {
                var msg = net.minecraft.network.chat.Component.translatable(reject.translationKey());
                if (c.getPlayer() != null) {
                    c.getPlayer().displayClientMessage(msg.copy().withStyle(net.minecraft.ChatFormatting.RED), true);
                    FieldNotes.record(c.getPlayer(), msg);
                    if (c.getPlayer() instanceof net.minecraft.server.level.ServerPlayer sp) {
                        sp.containerMenu.sendAllDataToRemote();
                    }
                }
                return null;
            }
        }
        return defaultBlockState().setValue(FACING, c.getClickedFace().getAxis().isHorizontal() ? c.getClickedFace() : c.getHorizontalDirection().getOpposite());
    }
    @Override protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack,BlockState state,Level level,BlockPos pos,
            net.minecraft.world.entity.player.Player player,net.minecraft.world.InteractionHand hand,net.minecraft.world.phys.BlockHitResult hit){
        if(com.codex.blacklight.infection.ColonyFeeding.food(stack)!=null){
            if(level.isClientSide)return net.minecraft.world.ItemInteractionResult.SUCCESS;
            if(level instanceof ServerLevel server&&com.codex.blacklight.infection.ColonyFeeding.feed(server,pos,player,hand))return net.minecraft.world.ItemInteractionResult.CONSUME;
        }
        return net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }
    @Override protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
            net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if(level instanceof ServerLevel server) {
            var colony=com.codex.blacklight.infection.BuildingInfectionData.get(server).colonies.stream().filter(c->c.origin.equals(pos)).findFirst();
            if(colony.isPresent()) {
                var c=colony.get();
                int percent=(int)Math.min(100,100L*c.activeTicks/(com.codex.blacklight.infection.BuildingInfectionConfig.MATURITY.get()*20L));
                var status = net.minecraft.network.chat.Component.translatable("building.blacklight.supply_status",c.stage+1,percent,c.surfaces.size(),c.supply.reserve(),c.supply.queued());
                player.displayClientMessage(status, true);
                FieldNotes.record(player, status);
            } else {
                var msg = net.minecraft.network.chat.Component.translatable("building.blacklight.site_unavailable");
                player.displayClientMessage(msg.copy().withStyle(net.minecraft.ChatFormatting.RED), true);
                FieldNotes.record(player, msg);
            }
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        if (!old.is(this) && level instanceof ServerLevel server
                && !com.codex.blacklight.infection.NaturalInfectionPlacement.defersRegistration(server, pos))
            BuildingInfectionSystem.register(server, pos, true);
    }
    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this) && level instanceof ServerLevel server) BuildingInfectionSystem.destroy(server, pos);
        super.onRemove(state, level, pos, next, moving);
    }
}
