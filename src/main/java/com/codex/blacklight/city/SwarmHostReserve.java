package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;
import com.codex.blacklight.swarm.SwarmUnits;
import com.mojang.brigadier.CommandDispatcher;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/** Strategic reserves belong to this dimension. Each entry holds one actual recruited body. */
final class SwarmHostReserve {
    static final int CAPACITY = 1024;
    final Map<UUID, CompoundTag> bodies = new LinkedHashMap<>();
    boolean recruiting;

    static void commands(CommandDispatcher<CommandSourceStack> dispatcher) {
        var host = Commands.literal("swarmhost").executes(c -> menu(c.getSource().getPlayerOrException()));
        host.then(Commands.literal("gather").executes(c -> gather(c.getSource().getPlayerOrException(), true)));
        host.then(Commands.literal("auto").executes(c -> {
            var p = c.getSource().getPlayerOrException();
            if (!unlocked(p)) return 0;
            var data = MilitaryCampaignData.get(p.serverLevel());
            var reserve = data.hosts.computeIfAbsent(p.getUUID(), id -> new SwarmHostReserve());
            reserve.recruiting = !reserve.recruiting;
            data.setDirty();
            return menu(p);
        }));
        host.then(Commands.literal("call").executes(c -> call(c.getSource().getPlayerOrException())));
        host.then(Commands.literal("recall").executes(c -> SwarmCampaignSystem.recallHost(c.getSource().getPlayerOrException())));
        host.then(Commands.literal("dispatch").then(Commands.argument("operation", UuidArgument.uuid())
                .executes(c -> SwarmCampaignSystem.dispatchHost(c.getSource().getPlayerOrException(), UuidArgument.getUuid(c, "operation")))));
        dispatcher.register(Commands.literal("blacklight").then(host));
    }

    static boolean unlocked(ServerPlayer p) {
        return (MilitaryCampaignSystem.supported(p.serverLevel())||CrisisDistrict.lab(p.level().dimension())) && SwarmController.tier(p) == 2
                && com.codex.blacklight.mode.PrototypeModeSystem.isActive(p)
                && p.isAlive() && !p.isSpectator() && !p.isPassenger();
    }

    private static Component button(String title, String cmd) {
        return Component.literal(" [" + title + "] ").withStyle(s -> s.withColor(0xE8AC94)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/blacklight " + cmd)));
    }

    private static int menu(ServerPlayer p) {
        if (!unlocked(p)) { p.sendSystemMessage(Component.literal("解锁无限进化后，在主世界或城市维度以原型体形态徒步打开集群。")); return 0; }
        var data = MilitaryCampaignData.get(p.serverLevel());
        var reserve = data.hosts.get(p.getUUID());
        int inField = away(data, p.getUUID()), home = reserve == null ? 0 : reserve.bodies.size();
        p.sendSystemMessage(Component.literal("感染集群 · 本维度后备 " + home + "　远征途中 " + inField + "　总编制 " + CAPACITY));
        p.sendSystemMessage(button("就近征召", "swarmhost gather").copy()
                .append(button(reserve != null && reserve.recruiting ? "停止随行征召" : "沿途自动征召", "swarmhost auto"))
                .append(button("增援身边第4队", "swarmhost call")));
        if (inField > 0) p.sendSystemMessage(button("召回远征后备", "swarmhost recall"));
        if (home > 0) {
            boolean found = false;
            if (SwarmCampaignSystem.battleEnabled(p.serverLevel())) for (var op : data.operations.values()) {
                if (!SwarmCampaignSystem.available(data, op)) continue;
                p.sendSystemMessage(button("全军增援 " + op.target.toShortString(), "swarmhost dispatch " + op.id));
                found = true;
            }
            if (!found) p.sendSystemMessage(Component.literal("目前没有可增援的战区。"));
        }
        return 1;
    }

    static int away(MilitaryCampaignData data, UUID owner) {
        return data.sorties.values().stream().filter(s -> s.host && s.owner.equals(owner)).mapToInt(s -> s.bodies.size()).sum();
    }

    static void tick(net.minecraft.server.level.ServerLevel level, MilitaryCampaignData data) {
        if (data.hosts.isEmpty() || level.getGameTime() % 100 != 0) return;
        for (var player : level.players()) {
            var reserve = data.hosts.get(player.getUUID());
            if (reserve != null && reserve.recruiting && unlocked(player)) gather(player, false);
        }
    }

    static int gather(ServerPlayer p, boolean notify) {
        if (!unlocked(p)) return 0;
        var level = p.serverLevel();
        var data = MilitaryCampaignData.get(level);
        var reserve = data.hosts.computeIfAbsent(p.getUUID(), id -> new SwarmHostReserve());
        int space = Math.min(16, CAPACITY - reserve.bodies.size() - away(data, p.getUUID()));
        int taken = 0;
        if (space > 0) for (var mob : level.getEntitiesOfClass(BlacklightCommonInfected.class, p.getBoundingBox().inflate(16))) {
            if (taken >= space) break;
            if (!EvolvedFieldCommand.available(mob) || !SwarmUnits.isEligible(mob) || mob.getTarget() != null
                    || mob.hurtTime > 0 || mob.distanceToSqr(p) > 256 || !p.hasLineOfSight(mob)
                    || SwarmRoster.get(level).owner(mob.getUUID()) != null
                    || data.operations.values().stream().anyMatch(op -> op.formation.defenders.contains(mob.getUUID()))) continue;
            var body = new CompoundTag();
            if (!mob.save(body) || reserve.bodies.putIfAbsent(mob.getUUID(), body) != null) continue;
            body.putFloat("SwarmDepartureMaxHealth", mob.getMaxHealth());
            mob.remove(Entity.RemovalReason.CHANGED_DIMENSION);
            taken++;
        }
        if (taken > 0) data.setDirty();
        if (notify) p.sendSystemMessage(Component.literal("已从附近征召 " + taken + " 名空闲普通感染者，后备 " + reserve.bodies.size() + "。"));
        return taken;
    }

    static int call(ServerPlayer p) {
        if (!unlocked(p)) return 0;
        var level = p.serverLevel();
        var data = MilitaryCampaignData.get(level);
        var reserve = data.hosts.get(p.getUUID());
        if (reserve == null || reserve.bodies.isEmpty()) { p.sendSystemMessage(Component.literal("后备为空。")); return 0; }
        var batch = new SwarmSortie(UUID.randomUUID(), p.getUUID(), 4, p.blockPosition(), 0);
        batch.host = true;
        reserve.bodies.entrySet().stream().limit(4).forEach(e -> batch.bodies.put(e.getKey(), e.getValue()));
        var ids = java.util.List.copyOf(batch.bodies.keySet());
        SwarmFieldBattle.deploy(level, data, batch, null, p.blockPosition());
        int count = 0;
        for (var id : ids) if (!batch.bodies.containsKey(id)) { reserve.bodies.remove(id); count++; }
        if (count == 0) p.sendSystemMessage(Component.literal("暂时没有近卫名额或安全落点。"));
        return count;
    }

    CompoundTag save() {
        var row = new CompoundTag();
        row.putBoolean("auto", recruiting);
        var list = new ListTag();
        bodies.values().forEach(body -> list.add(body.copy()));
        row.put("bodies", list);
        return row;
    }

    static SwarmHostReserve load(CompoundTag row) {
        var reserve = new SwarmHostReserve();
        reserve.recruiting = row.getBoolean("auto");
        for (var t : row.getList("bodies", Tag.TAG_COMPOUND)) {
            var body = (CompoundTag)t;
            if (body.hasUUID("UUID") && reserve.bodies.size() < CAPACITY)
                reserve.bodies.putIfAbsent(body.getUUID("UUID"), body.copy());
        }
        return reserve;
    }
}
