package com.codex.blacklight.swarm;

import com.codex.blacklight.city.EvolvedFieldCommand;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.RelayHost;
import com.codex.blacklight.entity.SpineBeast;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** The roster stores player → commander → field members; the entity tag retains its player's identity. */
public final class SwarmHierarchy {
    public static final int CAPACITY = 48;
    private static final List<BlockPos> OFFSETS = BlockPos.betweenClosedStream(-3, 0, -3, 3, 0, 3)
            .filter(pos -> !pos.equals(BlockPos.ZERO)).map(BlockPos::immutable)
            .sorted(Comparator.comparingDouble(pos -> pos.distSqr(BlockPos.ZERO))).toList();
    private SwarmHierarchy() {}

    static boolean commander(Mob mob) {
        return mob instanceof RelayHost || mob instanceof com.codex.blacklight.entity.ChoirMind || mob instanceof BlacklightInfectedHost host && host.isEvolved();
    }

    public static int subordinates(ServerLevel level, UUID leader) {
        return SwarmRoster.get(level).count(leader);
    }

    /** Lay out commanded companies around one rally point, once when the order is issued. */
    static Map<Mob, BlockPos> rallyPoints(ServerPlayer owner, List<Mob> recipients, BlockPos center, int range) {
        return rallyPoints(owner.serverLevel(), owner.position(), recipients, center, range);
    }

    /** Anchor-aware overload so aerial Flyer Projection orders validate rally slots from the Flyer host, not the distant player. */
    static Map<Mob, BlockPos> rallyPoints(ServerLevel level, Vec3 anchorPos, List<Mob> recipients, BlockPos center, int range) {
        if (center == null || recipients.size() < 2) return Map.of();
        var commanders = recipients.stream().filter(mob -> commander(mob) && subordinates(level, mob.getUUID()) > 0).toList();
        if (commanders.size() < 2) return Map.of();

        // Each full company occupies seven columns by seven rows including its host.
        var result = new HashMap<Mob, BlockPos>();
        var free = new ArrayList<>(commanders);
        var first = free.stream().min(Comparator.comparingDouble(host -> host.distanceToSqr(center.getBottomCenter()))).orElseThrow();
        free.remove(first);
        result.put(first, center);
        for (var offset : OFFSETS) {
            var candidate = center.offset(offset.getX() * 7, 0, offset.getZ() * 7);
            var footing = findFooting(level, candidate);
            if (footing == null || !footing.closerToCenterThan(anchorPos, range)) continue;
            var nearest = free.stream().min(Comparator.comparingDouble(host -> host.distanceToSqr(footing.getBottomCenter()))).orElseThrow();
            free.remove(nearest);
            result.put(nearest, footing);
            if (free.isEmpty()) break;
        }
        return result;
    }

    static boolean subordinate(Mob mob) {
        return fieldSpecies(mob) && SwarmController.order(mob).hasUUID("Commander");
    }

    static boolean fieldSpecies(Mob member) {
        return !commander(member)&&!SwarmUnits.anchored(member)&&!SwarmUnits.apex(member)&&(member instanceof BlacklightCommonInfected||com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(member));
    }

    static boolean availableMember(Mob member) {
        if (member instanceof BlacklightCommonInfected common) return EvolvedFieldCommand.availableToCommander(common);
        if (!fieldSpecies(member)||!SwarmUnits.isEligible(member) || SwarmController.bound(member)
                || member.isVehicle() || member.isPassenger() || member.isLeashed()
                || com.codex.blacklight.combat.ConsumeControl.ownsMotion(member)
                || com.codex.blacklight.combat.ImpactControl.stunned(member)) return false;
        var data = member.getPersistentData();
        return !data.hasUUID("BlacklightHiveGuard") && !data.hasUUID("BlacklightGreeneOwner") && !data.hasUUID("EncounterOwner");
    }

    static boolean enlist(Mob host, Mob member, SwarmRoster roster, int capacity) {
        java.util.Set<UUID> pack=null;
        if(member instanceof com.codex.blacklight.entity.BlacklightHunter){
            if(!(host instanceof BlacklightInfectedHost evolved)||!evolved.isEvolved())return false;
            pack=new java.util.LinkedHashSet<>();
            for(var n:host.getPersistentData().getList("BlacklightHuntPack",net.minecraft.nbt.Tag.TAG_INT_ARRAY)){
                var id=net.minecraft.nbt.NbtUtils.loadUUID(n);
                if(host.getUUID().equals(roster.owner(id)))pack.add(id);
            }
            if(pack.size()>=2)return false;
        }
        if (!roster.claim(member.getUUID(), host.getUUID(), capacity, SwarmUnits.commandCost(member))) return false;
        if(pack!=null){
            pack.add(member.getUUID());var ids=new net.minecraft.nbt.ListTag();pack.forEach(id->ids.add(net.minecraft.nbt.NbtUtils.createUUID(id)));
            host.getPersistentData().put("BlacklightHuntPack",ids);
        }
        var tag = new CompoundTag();
        tag.putUUID("Commander", host.getUUID());
        tag.putUUID("Owner", SwarmController.order(host).getUUID("Owner"));
        tag.putInt("Group", SwarmController.groupOf(host));
        member.getPersistentData().put(SwarmController.KEY, tag);
        SwarmUnits.attach(member);
        return true;
    }

    public static void update(BlacklightInfectedHost host) {
        if(host.isEvolved()&&!host.isMetamorphosing())updateCommander(host);
    }
    public static void updateCommander(Mob host) {
        if (!(host.level() instanceof ServerLevel level) || !commander(host) || !SwarmController.bound(host)
                || !host.isAlive() || host.isPassenger() || host.isNoAi()) return;
        var leaderId = host.getUUID();
        var ownerId = SwarmController.order(host).getUUID("Owner");
        var roster = SwarmRoster.get(level);
        if (!ownerId.equals(roster.owner(leaderId)) || !(level.getPlayerByUUID(ownerId) instanceof ServerPlayer owner)
                || !SwarmController.active(owner) || SwarmController.tier(owner) < 2) return;
        int capacity=host instanceof com.codex.blacklight.entity.ChoirMind mind?(mind.arbiter()?24:8):CAPACITY;
        int remaining = Math.min(4, capacity - roster.usedPoints(leaderId));
        if (remaining <= 0) return;
        var nearby = level.getEntitiesOfClass(Mob.class, host.getBoundingBox().inflate(16), SwarmHierarchy::fieldSpecies);
        for (var mob : nearby) {
            if (mob.distanceToSqr(host) > 256 || !availableMember(mob)
                    || mob.getTarget() != null || mob.hurtTime > 0 || !host.hasLineOfSight(mob)
                    || !enlist(host, mob, roster, capacity)) continue;
            sync(mob);
            if (--remaining == 0) break;
        }
    }

    static void disband(Mob host, ServerLevel level) {
        var roster = SwarmRoster.get(level);
        for (var id : roster.members(host.getUUID())) {
            roster.release(id);
            for (var dimension : level.getServer().getAllLevels()) {
                if (dimension.getEntity(id) instanceof Mob member && subordinate(member)) {
                    member.getPersistentData().remove(SwarmController.KEY);
                    SwarmUnits.detach(member);
                    break;
                }
            }
        }
    }

    private static Mob leader(Mob member, ServerLevel level) {
        var tag = SwarmController.order(member);
        if (!tag.hasUUID("Commander")) return null;
        return level.getEntity(tag.getUUID("Commander")) instanceof Mob host && host.isAlive()
                && commander(host) && SwarmController.bound(host)
                && SwarmController.order(host).getUUID("Owner").equals(tag.getUUID("Owner")) ? host : null;
    }

    static boolean permits(Mob member, LivingEntity target) {
        if (!(member.level() instanceof ServerLevel level)) return false;
        var host = leader(member, level);
        if (host instanceof RelayHost relay) return RelaySignal.permits(relay, member, target);
        if (host != null && SwarmDelegation.isDelegated(host)) return SwarmDelegation.permitsSubordinate(host, member, target);
        return host != null && host.getTarget() == target && SwarmController.permits(host, target)
                && SwarmUnits.validTarget(member, target);
    }

    public static void sync(Mob member) {
        if (!(member.level() instanceof ServerLevel level) || !subordinate(member)) return;
        var tag = SwarmController.order(member);
        UUID leaderId = tag.getUUID("Commander"), ownerId = tag.getUUID("Owner");
        var roster = SwarmRoster.get(level);
        if (!leaderId.equals(roster.owner(member.getUUID())) || !ownerId.equals(roster.owner(leaderId))) {
            if (leaderId.equals(roster.owner(member.getUUID()))) roster.release(member.getUUID());
            member.getPersistentData().remove(SwarmController.KEY);
            SwarmUnits.detach(member);
            return;
        }
        var host = leader(member, level);
        if (host instanceof RelayHost relay) {
            RelaySignal.maintain(relay, member);
            return;
        }
        if (host != null && SwarmDelegation.syncSubordinate(host, member, level, roster)) {
            return;
        }
        String action = "hold";
        var destination = member.blockPosition();
        LivingEntity target = null;
        if (host != null && level.getPlayerByUUID(ownerId) instanceof ServerPlayer owner
                && SwarmController.active(owner) && SwarmController.tier(owner) >= 2) {
            var command = SwarmController.order(host);
            tag.putInt("Group", SwarmController.groupOf(host));
            if (host.getTarget() != null && permits(member, host.getTarget())) {
                target = host.getTarget();
                action = "attack";
            } else {
                boolean stationary = "hold".equals(command.getString("Order"));
                boolean moving = "move".equals(command.getString("Order"));
                var center = stationary || moving ? BlockPos.of(command.getLong("Pos")) : host.blockPosition();
                int slot = roster.formationSlot(member.getUUID());
                if (slot >= 0) {
                    var offset = center.offset(OFFSETS.get(slot));
                    var footing = findFooting(level, offset);
                    if (footing != null) {
                        destination = footing;
                        action = stationary ? "hold" : "move";
                    }
                }
            }
        }
        if (!tag.getString("Order").equals(action) || target != member.getTarget()
                || target == null && tag.getLong("Pos") != destination.asLong())
            SwarmController.setOrder(member, action, destination, target);
    }

    static BlockPos findFooting(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos) || !level.hasChunkAt(pos)) return null;
        if (canStand(level, pos)) return pos;
        if (canStand(level, pos.above())) return pos.above();
        if (canStand(level, pos.below())) return pos.below();
        return null;
    }

    private static boolean canStand(ServerLevel level, BlockPos pos) {
        return level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above()) && level.getBlockState(pos.below()).isSolid();
    }
}
