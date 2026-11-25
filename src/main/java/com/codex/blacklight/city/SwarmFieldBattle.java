package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.swarm.SwarmRoster;
import com.codex.blacklight.swarm.SwarmUnits;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** Hands each saved body back to vanilla chunk ownership as soon as that body really joins. */
final class SwarmFieldBattle {
    private static final String ORDER_TAG = "BlacklightSwarm", OPERATION = "FieldOperation";
    private static final int OBSERVER_RADIUS = 96, ENGAGEMENT_RADIUS = 32;
    private static final int[] HEIGHTS = {0, 1, -1, 2, -2, 3, -3};
    private static final int[][] DIRECTIONS = {{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}};
    private SwarmFieldBattle() {}

    static boolean observed(ServerLevel level, BlockPos destination) {
        return SwarmCampaignSystem.returnPositionLoaded(level, destination)
                && level.players().stream().anyMatch(p -> p.isAlive()
                        && p.distanceToSqr(Vec3.atCenterOf(destination)) <= OBSERVER_RADIUS * OBSERVER_RADIUS);
    }

    static List<BlockPos> ground(ServerLevel level, BlockPos target) {
        var result = new ArrayList<BlockPos>();
        for (int radius : new int[]{3, 5, 8, 11}) {
            for (int[] direction : DIRECTIONS) {
                var column = target.offset(radius * direction[0], 0, radius * direction[1]);
                if (!SwarmCampaignSystem.returnPositionLoaded(level, column)) continue;
                for (int dy : HEIGHTS) {
                    var stand = column.above(dy);
                    if (level.isOutsideBuildHeight(stand.below()) || level.isOutsideBuildHeight(stand.above())
                            || !level.getBlockState(stand.below()).isFaceSturdy(level, stand.below(), Direction.UP)
                            || !level.getBlockState(stand).getCollisionShape(level, stand).isEmpty()
                            || !level.getBlockState(stand.above()).getCollisionShape(level, stand.above()).isEmpty()
                            || !level.getFluidState(stand).isEmpty() || !level.getFluidState(stand.above()).isEmpty()) continue;
                    result.add(stand);
                    break;
                }
            }
        }
        return result;
    }

    static void deploy(ServerLevel level, MilitaryCampaignData data, SwarmSortie sortie,
                       MilitaryCampaignData.Operation op, BlockPos target) {
        var roster = SwarmRoster.get(level);
        if (sortie.host && roster.usedPoints(sortie.owner) >= SwarmRoster.MAX_COMMAND_POINTS) return;
        var spots = ground(level, target);
        int placed = 0;
        for (var it = sortie.bodies.entrySet().iterator(); it.hasNext();) {
            if (spots.isEmpty() || sortie.host && (placed >= 4 || roster.usedPoints(sortie.owner) >= SwarmRoster.MAX_COMMAND_POINTS)) break;
            var entry = it.next();
            var id = entry.getKey();
            if ((sortie.host ? roster.owner(id) == null : sortie.owner.equals(roster.owner(id)))
                    && SwarmCampaignSystem.existing(level, id) == null) {
                // Initialize at the loaded destination. Custom load hooks must never query an unloaded staging point.
                var body = entry.getValue().copy();
                var from = spots.getFirst().getBottomCenter();
                var coords = new net.minecraft.nbt.ListTag();
                for (double value : new double[]{from.x, from.y, from.z}) coords.add(net.minecraft.nbt.DoubleTag.valueOf(value));
                body.put("Pos", coords);
                if (!(EntityType.create(body, level).orElse(null) instanceof BlacklightCommonInfected mob)
                        || !mob.getUUID().equals(id)) continue;
                boolean spawned = false;
                for (var positions = spots.iterator(); positions.hasNext();) {
                    var stand = positions.next();
                    positions.remove();
                    mob.setPos(stand.getBottomCenter());
                    if (!level.noCollision(mob) || !level.getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox()).isEmpty()) continue;
                    if (sortie.host) {
                        if (!roster.claim(id, sortie.owner, SwarmRoster.MAX_COMMAND_POINTS)) break;
                        var binding = new net.minecraft.nbt.CompoundTag();
                        binding.putUUID("Owner", sortie.owner);
                        binding.putInt("Group", sortie.group);
                        mob.getPersistentData().put(ORDER_TAG, binding);
                    }
                    var order = mob.getPersistentData().getCompound(ORDER_TAG);
                    boolean fighting = sortie.result == SwarmSortie.Result.FIELD && op != null
                            && op.phase == MilitaryCampaignData.Phase.ADVANCE;
                    order.putString("Order", fighting ? "campaign" : "hold");
                    order.putLong("Pos", stand.asLong());
                    order.remove("Target");
                    order.remove("GuardTarget");
                    order.remove(OPERATION);
                    if (fighting) {
                        order.putUUID(OPERATION, op.id);
                        op.fieldSwarm.add(id);
                    }
                    mob.setDeltaMovement(Vec3.ZERO);
                    mob.fallDistance = 0;
                    spawned = level.addFreshEntity(mob);
                    if (!spawned && sortie.host) roster.release(id);
                    if (!spawned && fighting) op.fieldSwarm.remove(id);
                    if (spawned && fighting) {
                        op.swarmEngaged = true;
                        update(mob);
                    }
                    break;
                }
                if (!spawned) continue;
                placed++;
            }
            // A loaded body or a successful insertion already owns this UUID. Never recreate it at staging.
            it.remove();
            data.setDirty();
        }
        if (placed > 0 && level.getPlayerByUUID(sortie.owner) instanceof net.minecraft.server.level.ServerPlayer owner)
            owner.sendSystemMessage(Component.literal("第 " + sortie.group + " 组有 " + placed + " 名成员抵达 "
                    + target.toShortString() + "，现在可以现场指挥。"));
        if (sortie.bodies.isEmpty()) {
            data.sorties.remove(sortie.operation);
            data.setDirty();
        }
    }

    private static MilitaryCampaignData.Operation operation(ServerLevel level, Mob unit) {
        var tag = unit.getPersistentData().getCompound(ORDER_TAG);
        if (!tag.hasUUID(OPERATION) || !tag.hasUUID("Owner") || !SwarmCampaignSystem.battleEnabled(level)
                || !tag.getUUID("Owner").equals(SwarmRoster.get(level).owner(unit.getUUID()))) return null;
        var op = MilitaryCampaignData.get(level).operations.get(tag.getUUID(OPERATION));
        return op != null && op.phase == MilitaryCampaignData.Phase.ADVANCE && op.fieldSwarm.contains(unit.getUUID()) ? op : null;
    }

    static boolean enemy(Mob unit, LivingEntity target) {
        if (!(unit instanceof BlacklightCommonInfected) || !(target instanceof MilitarySoldier)
                || !(unit.level() instanceof ServerLevel level)
                || !"campaign".equals(unit.getPersistentData().getCompound(ORDER_TAG).getString("Order"))) return false;
        var op = operation(level, unit);
        return op != null && eligible(level, unit, target, op);
    }

    private static boolean eligible(ServerLevel level, Mob unit, LivingEntity target, MilitaryCampaignData.Operation op) {
        if (!(target instanceof MilitarySoldier) || !op.members.contains(target.getUUID()) || op.lost.contains(target.getUUID())
                || unit.distanceToSqr(target) > ENGAGEMENT_RADIUS * ENGAGEMENT_RADIUS || !SwarmUnits.validTarget(unit, target)) return false;
        var owner = level.getPlayerByUUID(unit.getPersistentData().getCompound(ORDER_TAG).getUUID("Owner"));
        return owner == null || !owner.isAlliedTo(target) && !target.isAlliedTo(owner);
    }

    static boolean update(Mob unit) {
        if (!(unit instanceof BlacklightCommonInfected) || !(unit.level() instanceof ServerLevel level)) return false;
        var tag = unit.getPersistentData().getCompound(ORDER_TAG);
        if (!"campaign".equals(tag.getString("Order"))) return false;
        var op = operation(level, unit);
        if (op == null) {
            tag.putString("Order", "hold");
            tag.putLong("Pos", unit.blockPosition().asLong());
            SwarmCampaignSystem.leaveField(unit);
            SwarmUnits.cancelAttack(unit);
            SwarmUnits.setTarget(unit, null);
            unit.getNavigation().stop();
            return true;
        }
        if (unit.getTarget() != null) {
            if (eligible(level, unit, unit.getTarget(), op)) return true;
            SwarmUnits.setTarget(unit, null);
        }
        if (unit.tickCount != 0 && Math.floorMod(unit.tickCount + unit.getId(), 10) != 0) return true;
        op.members.stream().filter(id -> !op.lost.contains(id)).map(level::getEntity)
                .filter(MilitarySoldier.class::isInstance).map(MilitarySoldier.class::cast)
                .filter(enemy -> eligible(level, unit, enemy, op) && unit.hasLineOfSight(enemy))
                .min(Comparator.comparingDouble(unit::distanceToSqr)).ifPresent(enemy -> SwarmUnits.setTarget(unit, enemy));
        return true;
    }
}
