package com.codex.blacklight.item;

import com.codex.blacklight.entity.EncounterKind;
import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.registry.EncounterEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockSource;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.ForgeEventFactory;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Spawn egg that directly summons either outbreak phase of Elizabeth Greene
 * without overwriting the base EntityType lookup in ForgeSpawnEggItem.
 */
public final class GreenePhaseSpawnEggItem extends SpawnEggItem {
    private final boolean goddessPhase;

    public GreenePhaseSpawnEggItem(boolean goddessPhase, int backgroundColor, int highlightColor, Properties properties) {
        super(null, backgroundColor, highlightColor, properties);
        com.codex.blacklight.mixin.SpawnEggItemAccessor.blacklight$byId().remove(null);
        this.goddessPhase = goddessPhase;
    }

    @Override
    protected EntityType<?> getDefaultType() {
        return EncounterEntities.CREATURES.get(EncounterKind.ELIZABETH_GREENE).get();
    }

    @Override
    public EntityType<?> getType(@Nullable CompoundTag tag) {
        return getDefaultType();
    }

    @Nullable
    public EncounterMob spawnPhase(ServerLevel level, ItemStack stack, @Nullable Player player,
                                   BlockPos pos, boolean shouldOffsetYMore, float yaw) {
        EncounterMob boss = EncounterEntities.CREATURES.get(EncounterKind.ELIZABETH_GREENE).get().create(level);
        if (boss == null) return null;
        double y = pos.getY();
        VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
        if (!shape.isEmpty()) {
            y += shape.max(Direction.Axis.Y);
        } else if (shouldOffsetYMore) {
            VoxelShape below = level.getBlockState(pos.below()).getCollisionShape(level, pos.below());
            if (!below.isEmpty()) y += below.max(Direction.Axis.Y) - 1.0;
        }
        boss.moveTo(pos.getX() + 0.5, y, pos.getZ() + 0.5, yaw, 0.0F);
        boss.yBodyRot = boss.yBodyRotO = yaw;
        boss.yHeadRot = boss.yHeadRotO = yaw;
        ForgeEventFactory.onFinalizeSpawn(
                boss, level, level.getCurrentDifficultyAt(pos), MobSpawnType.SPAWN_EGG, null, null);
        if (boss.isSpawnCancelled()) {
            boss.discard();
            return null;
        }
        boss.setPersistenceRequired();
        if (stack.hasCustomHoverName()) {
            boss.setCustomName(stack.getHoverName());
        }
        if (goddessPhase) {
            boss.startGreeneGoddess();
        } else {
            boss.startGreeneOutbreak();
        }
        if (!level.addFreshEntity(boss)) {
            boss.discard();
            return null;
        }
        boss.playAmbientSound();
        return boss;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }
        ItemStack stack = context.getItemInHand();
        BlockPos clickedPos = context.getClickedPos();
        if (serverLevel.getBlockEntity(clickedPos) instanceof SpawnerBlockEntity) {
            return InteractionResult.PASS;
        }
        Direction direction = context.getClickedFace();
        var state = serverLevel.getBlockState(clickedPos);
        BlockPos spawnPos = state.getCollisionShape(serverLevel, clickedPos).isEmpty()
                ? clickedPos
                : clickedPos.relative(direction);
        boolean shouldOffsetYMore = !Objects.equals(clickedPos, spawnPos) && direction == Direction.UP;
        Player player = context.getPlayer();
        float yaw = player != null
                ? Mth.wrapDegrees(player.getYRot() + 180.0F)
                : serverLevel.random.nextFloat() * 360.0F;
        if (spawnPhase(serverLevel, stack, player, spawnPos, shouldOffsetYMore, yaw) != null) {
            if (player == null || !player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            serverLevel.gameEvent(player, GameEvent.ENTITY_PLACE, clickedPos);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.FAIL;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        var hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK) {
            return InteractionResultHolder.pass(stack);
        }
        BlockPos pos = hit.getBlockPos();
        if (!(level.getBlockState(pos).getBlock() instanceof LiquidBlock)) {
            return InteractionResultHolder.pass(stack);
        }
        if (!level.mayInteract(player, pos) || !player.mayUseItemAt(pos, hit.getDirection(), stack)) {
            return InteractionResultHolder.fail(stack);
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResultHolder.success(stack);
        }
        float yaw = Mth.wrapDegrees(player.getYRot() + 180.0F);
        if (spawnPhase(serverLevel, stack, player, pos, false, yaw) == null) {
            return InteractionResultHolder.pass(stack);
        }
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        player.awardStat(Stats.ITEM_USED.get(this));
        level.gameEvent(player, GameEvent.ENTITY_PLACE, pos);
        return InteractionResultHolder.consume(stack);
    }

    public static DispenseItemBehavior dispenseBehavior() {
        return (BlockSource source, ItemStack stack) -> {
            Direction face = source.getBlockState().getValue(DispenserBlock.FACING);
            if (stack.getItem() instanceof GreenePhaseSpawnEggItem egg) {
                BlockPos at = source.getPos().relative(face);
                float yaw = face.getAxis().isHorizontal() ? face.toYRot() : source.getLevel().random.nextFloat() * 360.0F;
                if (egg.spawnPhase(source.getLevel(), stack, null, at, face != Direction.DOWN, yaw) != null) {
                    stack.shrink(1);
                    source.getLevel().gameEvent(null, GameEvent.ENTITY_PLACE, source.getPos());
                }
            }
            return stack;
        };
    }
}
