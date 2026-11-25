package com.codex.blacklight.swarm;

import com.codex.blacklight.city.EvolvedFieldCommand;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.RelayHost;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.AABB;

/** A stationary relay sends a fresh observation or a recall to each listener in hearing order. */
public final class RelaySignal {
    private static final int CAPACITY = 8;
    private static final int GUARD_RADIUS = 12;
    private final RelayHost host;
    private List<UUID> listeners = List.of();
    private int age;
    private long ready;
    private BlockPos wildPost;
    private UUID reportedContact;
    private long lastReport;

    public RelaySignal(RelayHost host) { this.host = host; }

    private static BlockPos guardPost(RelayHost host) {
        if (!SwarmController.bound(host)) return host.signal.wildPost;
        var tag = SwarmController.order(host);
        if ("defend".equals(SwarmController.stanceOf(host)) && !SwarmController.stancePaused(host))
            return SwarmController.stanceAnchor(host);
        return "hold".equals(tag.getString("Order")) ? BlockPos.of(tag.getLong("Pos")) : null;
    }

    public boolean atPost() {
        var pos = guardPost(host);
        return pos != null && pos.closerToCenterThan(host.position(), 2.5);
    }

    public void cancel() {
        listeners = List.of();
        age = 0;
    }

    public void interrupt() {
        cancel();
        host.showSignal(3);
        ready = host.level().getGameTime() + 40;
    }

    private static ServerPlayer owner(RelayHost host) {
        if (!SwarmController.bound(host) || !(host.level() instanceof ServerLevel level)) return null;
        UUID id = SwarmController.order(host).getUUID("Owner");
        return level.getPlayerByUUID(id) instanceof ServerPlayer player && SwarmController.active(player)
                && SwarmController.tier(player) >= 2 && id.equals(SwarmRoster.get(level).owner(host.getUUID())) ? player : null;
    }

    public void tick() {
        if (!(host.level() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        if (host.isNoAi() || host.isPassenger() || host.getData(com.codex.blacklight.registry.ModAttachments.CONSUME_VISUAL).active()
                || com.codex.blacklight.combat.ImpactControl.stunned(host)
                || com.codex.blacklight.power.BiomassSystem.claimant(host) != null) {
            cancel();
            host.showSignal(0);
            return;
        }
        boolean bound = SwarmController.bound(host);
        if (bound) wildPost = null;
        else if (wildPost == null || !wildPost.closerToCenterThan(host.position(), 5)) wildPost = host.blockPosition();
        if (!atPost() || bound && owner(host) == null) {
            cancel();
            host.showSignal(0);
            return;
        }
        if (host.hurtTime > 0 || now < ready) {
            if (now + 30 < ready && host.action() == 3) return;
            host.showSignal(0);
            return;
        }
        if (listeners.isEmpty()) {
            if (bound) enlist(level);
            var recipients = listeners(level, bound);
            if (recipients.isEmpty()) { ready = now + 30; return; }
            if (!bound) for (var listener : recipients) {
                if (!(listener instanceof BlacklightCommonInfected child) || child.wildRelay != null) continue;
                child.wildRelay = host;
                child.relayRecall = child.blockPosition();
                child.relayContact = null;
                child.relayUntil = now + 110;
                child.cancelAttack();
                child.setTarget(null);
                child.getNavigation().stop();
            }
            listeners = recipients.stream().map(Mob::getUUID).toList();
            host.showSignal(1);
            host.playSound(SoundEvents.FOX_SNIFF, .95F, .62F);
            age = 0;
        }
        int beat = age++ - 9;
        if (beat < 0) return;
        host.showSignal(2);
        int slot = beat / 5;
        if (slot >= listeners.size()) {
            cancel();
            host.showSignal(0);
            ready = now + 26;
            return;
        }
        if (!(level.getEntity(listeners.get(slot)) instanceof Mob child) || !child.isAlive()
                || child.distanceToSqr(host) > 32 * 32 || !eligibleListener(child, bound)) return;
        if (beat % 5 == 0) {
            child.getLookControl().setLookAt(host, 60, 60);
            if (slot == 0) child.playSound(SoundEvents.FOX_SNIFF, .8F, .85F);
        }
        if (beat % 5 != 3) return;
        var post = guardPost(host);
        if (post == null) return;
        var target = post.closerToCenterThan(child.position(), GUARD_RADIUS) ? observed(level, child, post, bound) : null;
        if (bound) {
            var tag = SwarmController.order(child);
            var offset = guardSlot(post, SwarmRoster.get(level).formationSlot(child.getUUID()));
            tag.putInt("Group", SwarmController.groupOf(host));
            String action = target == null ? "hold" : "attack";
            if (!action.equals(tag.getString("Order")) || child.getTarget() != target || tag.getLong("Pos") != offset.asLong())
                SwarmController.setOrder(child, action, offset, target);
            if(target!=null)reportContact(target,post,now);
        } else if (child instanceof BlacklightCommonInfected common) {
            common.wildRelay = host;
            common.relayRecall = guardSlot(post, slot);
            common.relayContact = target;
            common.relayUntil = now + 110;
            common.cancelAttack();
            common.setTarget(target);
        }
    }
    private void reportContact(LivingEntity contact,BlockPos post,long now){
        var commander=owner(host);
        if(commander==null||commander.distanceToSqr(host)<=32*32)return;
        long elapsed=now-lastReport;
        if(reportedContact!=null&&elapsed>=0&&(elapsed<100||contact.getUUID().equals(reportedContact)&&elapsed<1200))return;
        var sighting=contact.blockPosition();
        if(contact instanceof Mob mob)com.codex.blacklight.city.StreetTrails.relay(commander,mob);
        commander.sendSystemMessage(net.minecraft.network.chat.Component.translatable("message.blacklight.swarm.relay_report",
                post.getX(),post.getZ(),contact.getType().getDescription(),sighting.getX(),sighting.getY(),sighting.getZ()));
        reportedContact=contact.getUUID();
        lastReport=now;
    }

    private static BlockPos guardSlot(BlockPos post, int slot) {
        int index = Math.floorMod(slot, CAPACITY);
        double angle = index * Math.PI / 4;
        return post.offset((int)Math.round(2 * Math.sin(angle)), 0, (int)Math.round(2 * Math.cos(angle)));
    }

    private boolean eligibleListener(Mob mob, boolean bound) {
        if (bound) {
            var tag = SwarmController.order(mob);
            return tag.hasUUID("Commander") && host.getUUID().equals(tag.getUUID("Commander"))
                    && host.getUUID().equals(SwarmRoster.get((ServerLevel)host.level()).owner(mob.getUUID()));
        }
        if (!(mob instanceof BlacklightCommonInfected common) || SwarmController.bound(mob)
                || !common.combatAvailable() || mob.isPassenger() || common.aggregate != null) return false;
        return common.wildRelay == host || common.wildRelay == null && EvolvedFieldCommand.availableToCommander(common);
    }

    private List<Mob> listeners(ServerLevel level, boolean bound) {
        var found = new ArrayList<Mob>();
        if (bound) {
            for (var id : SwarmRoster.get(level).members(host.getUUID())) {
                if (level.getEntity(id) instanceof Mob child && SwarmHierarchy.fieldSpecies(child) && child.distanceToSqr(host) <= 32 * 32)
                    found.add(child);
            }
        } else {
            found.addAll(level.getEntitiesOfClass(BlacklightCommonInfected.class, host.getBoundingBox().inflate(18),
                    child -> child.distanceToSqr(host) <= 18 * 18 && eligibleListener(child, false) && host.hasLineOfSight(child)));
        }
        found.sort(Comparator.comparingDouble(host::distanceToSqr));
        return found.stream().limit(CAPACITY).toList();
    }

    private void enlist(ServerLevel level) {
        var roster = SwarmRoster.get(level);
        int remaining = CAPACITY - roster.usedPoints(host.getUUID());
        if (remaining <= 0) return;
        var candidates = level.getEntitiesOfClass(Mob.class, host.getBoundingBox().inflate(16),
                mob -> SwarmHierarchy.fieldSpecies(mob) && mob.distanceToSqr(host) <= 256 && mob.hurtTime == 0
                        && host.hasLineOfSight(mob) && SwarmHierarchy.availableMember(mob));
        candidates.sort(Comparator.comparingDouble(host::distanceToSqr));
        for (var mob : candidates) {
            if (!SwarmHierarchy.enlist(host, mob, roster, CAPACITY)) continue;
            SwarmController.setOrder(mob, "hold", mob.blockPosition(), null);
            remaining -= SwarmUnits.commandCost(mob);
            if (remaining == 0) break;
        }
    }

    private LivingEntity observed(ServerLevel level, Mob child, BlockPos post, boolean bound) {
        var commander = bound ? owner(host) : null;
        var enemies = level.getEntitiesOfClass(LivingEntity.class, new AABB(post).inflate(GUARD_RADIUS),
                candidate -> candidate != host && candidate != child && candidate.isAlive()
                        && post.closerToCenterThan(candidate.position(), GUARD_RADIUS)
                        && (host.hasLineOfSight(candidate) || child.hasLineOfSight(candidate)));
        return enemies.stream().filter(candidate -> {
            if (!bound) return (candidate == host.getTarget() || candidate == child.getTarget()) && host.validTarget(candidate);
            if (commander == null || commander.isAlliedTo(candidate) || candidate.isAlliedTo(commander)
                    || !SwarmUnits.validTarget(child, candidate) || !(candidate instanceof Mob enemy)) return false;
            var victim = enemy.getTarget();
            return enemy instanceof MilitarySoldier || victim == commander || victim == host || victim == child
                    || victim instanceof Mob ally && SwarmController.bound(ally)
                    && commander.getUUID().equals(SwarmController.order(ally).getUUID("Owner"));
        }).min(Comparator.comparingDouble(child::distanceToSqr)).orElse(null);
    }

    static boolean permits(RelayHost relay, Mob child, LivingEntity enemy) {
        var player = owner(relay);
        var post = guardPost(relay);
        var tag = SwarmController.order(child);
        return player != null && post != null && post.closerToCenterThan(child.position(), GUARD_RADIUS)
                && post.closerToCenterThan(enemy.position(), GUARD_RADIUS) && tag.hasUUID("Target")
                && tag.getUUID("Target").equals(enemy.getUUID()) && !player.isAlliedTo(enemy) && !enemy.isAlliedTo(player)
                && (relay.hasLineOfSight(enemy) || child.hasLineOfSight(enemy)) && SwarmUnits.validTarget(child, enemy);
    }

    static void maintain(RelayHost relay, Mob child) {
        var target = child.getTarget();
        if (guardPost(relay) == null && owner(relay) != null) {
            var tag = SwarmController.order(child);
            var point = guardSlot(relay.blockPosition(), SwarmRoster.get((ServerLevel)relay.level()).formationSlot(child.getUUID()));
            if (!"move".equals(tag.getString("Order")) || tag.getLong("Pos") != point.asLong())
                SwarmController.setOrder(child, "move", point, null);
            return;
        }
        if (target != null && !permits(relay, child, target))
            SwarmController.setOrder(child, "hold", child.blockPosition(), null);
        if ("attack".equals(SwarmController.order(child).getString("Order")) && child.getTarget() == null)
            SwarmController.setOrder(child, "hold", child.blockPosition(), null);
    }

    public static void updateWild(BlacklightCommonInfected child) {
        if (child.wildRelay == null) return;
        if (!child.wildRelay.isAlive() || child.wildRelay.isRemoved() || child.level() != child.wildRelay.level()
                || SwarmController.bound(child) || SwarmController.bound(child.wildRelay)
                || child.level().getGameTime() > child.relayUntil) {
            child.wildRelay = null;
            child.relayContact = null;
            child.relayRecall = null;
        } else if (child.relayContact != null && (!child.relayContact.isAlive()
                || !child.relayRecall.closerToCenterThan(child.position(), GUARD_RADIUS)
                || !child.relayRecall.closerToCenterThan(child.relayContact.position(), GUARD_RADIUS)
                || !(child.hasLineOfSight(child.relayContact) || child.wildRelay.hasLineOfSight(child.relayContact)))) {
            child.relayContact = null;
            child.setTarget(null);
        }
    }

    public static final class WildRecall extends Goal {
        private final BlacklightCommonInfected child;
        public WildRecall(BlacklightCommonInfected child) {
            this.child = child;
            setFlags(EnumSet.of(Flag.MOVE));
        }
        @Override public boolean canUse() {
            return child.wildRelay != null && child.relayRecall != null && child.relayContact == null;
        }
        @Override public void tick() {
            if (child.tickCount % 5 != 0) return;
            var point = child.relayRecall.getBottomCenter();
            if (child.distanceToSqr(point) > 1.8) child.getNavigation().moveTo(point.x, point.y, point.z, 1);
            else child.getNavigation().stop();
        }
        @Override public void stop() { child.getNavigation().stop(); }
    }
}
