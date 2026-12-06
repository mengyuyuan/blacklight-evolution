package com.codex.blacklight.item;

import com.codex.blacklight.apex.ApexService;
import java.util.List;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

/** Sealed DX-1118 Apex Gene Sample that re-opens the Apex Gene Mode activation protocol on use. */
public final class ApexGeneSampleItem extends Item {
    private static final DustParticleOptions DARK_SPORE =
            new DustParticleOptions(new Vector3f(0.05F, 0.03F, 0.06F), 0.75F);
    private static final DustParticleOptions CRIMSON_PULSE =
            new DustParticleOptions(new Vector3f(0.98F, 0.10F, 0.18F), 0.55F);

    public ApexGeneSampleItem(Properties properties) {
        super(properties);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (level.isClientSide && entity instanceof Player player
                && (isSelected || player.getOffhandItem() == stack)
                && (player.tickCount % 4 == 0)) {
            var rng = level.random;
            double ox = (rng.nextDouble() - 0.5D) * 0.45D;
            double oy = 0.75D + rng.nextDouble() * 0.45D;
            double oz = (rng.nextDouble() - 0.5D) * 0.45D;
            level.addParticle(DARK_SPORE, player.getX() + ox, player.getY() + oy, player.getZ() + oz,
                    0.0D, 0.015D, 0.0D);
            level.addParticle(CRIMSON_PULSE, player.getX() - ox * 0.7D, player.getY() + oy + 0.06D,
                    player.getZ() - oz * 0.7D, 0.0D, 0.02D, 0.0D);
        }
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        level.playSound(player, player.getX(), player.getY(), player.getZ(),
                SoundEvents.SCULK_CATALYST_BLOOM, SoundSource.PLAYERS, 0.7F, 0.75F);
        if (player instanceof ServerPlayer serverPlayer) {
            if (player.isShiftKeyDown()) {
                ApexService.triggerIntro(serverPlayer, true);
            } else {
                serverPlayer.displayClientMessage(com.codex.blacklight.apex.ApexVirusEngine.statusSummary(serverPlayer), false);
            }
        }
        player.getCooldowns().addCooldown(this, 20);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context,
                                List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.blacklight.apex_gene_sample.1"));
        tooltip.add(Component.translatable("tooltip.blacklight.apex_gene_sample.2"));
    }
}
