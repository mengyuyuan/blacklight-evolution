package com.codex.blacklight.city;

import com.codex.blacklight.combat.ImpactControl;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.infection.WorldOutbreakSystem;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.network.SwarmCampaignStatePayload;
import com.codex.blacklight.network.CityFrontView;
import com.codex.blacklight.power.BiomassSystem;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.city.MilitaryCampaignData.*;

public final class SwarmCampaignSystem {
    private SwarmCampaignSystem() {}

    public static SwarmCampaignStatePayload control(ServerPlayer player, SwarmCampaignRequestPayload request) {
        var level = player.serverLevel();
        var group = request.group();
        var action = request.action();
        boolean unlocked=SwarmHostReserve.unlocked(player);
        boolean staff=action==SwarmCampaignRequestPayload.Action.ARMY_DESK||action==SwarmCampaignRequestPayload.Action.MILITARY_ATLAS;
        boolean map=action==SwarmCampaignRequestPayload.Action.PERSONAL_ATLAS||action==SwarmCampaignRequestPayload.Action.CITY_MAP;
        boolean edit=ConvoyManagement.handles(action)||TheaterCommand.handles(action);
        if(staff||map||edit||action==SwarmCampaignRequestPayload.Action.TRACE_SCOUT){
            boolean incidentMap=map&&CrisisDistrict.lab(level.dimension());
            boolean incidentStaff=(staff||TheaterCommand.handles(action))&&CrisisDistrict.lab(level.dimension())&&CommandAccess.commandEnabled(level);
            if(group<1||group>4||!player.isAlive()||player.isSpectator()||(!incidentMap&&!incidentStaff&&!MilitaryCampaignSystem.enabled(level)))
                return new SwarmCampaignStatePayload(group,false,false,0,0,0,false,List.of(),null,null,null,null,action,0);
            var data=get(level);
            if(incidentMap)data.survey.observe(level,data);
            var office=staff||edit?CommandAccess.current(player):null;
            if(edit&&office!=null&&office.grade()==TheaterArmy.Grade.SECTION&&!TheaterCommand.handles(action))
                return new SwarmCampaignStatePayload(group,false,false,0,0,0,false,List.of(),null,null,null,null,action,0);
            if(staff&&office==null)return new SwarmCampaignStatePayload(group,false,false,0,0,0,false,List.of(),null,null,null,null,action,0);
            if(staff){data.survey.remember(player.getUUID(),office,data);data.setDirty();}
            int changed=staff?1:action==SwarmCampaignRequestPayload.Action.TRACE_SCOUT?data.trails.investigate(player,request.sector()):TheaterCommand.handles(action)?TheaterCommand.issue(player,action,request.operation(),request.sector(),request.receiver()):
                    ConvoyManagement.handles(action)?ConvoyManagement.edit(player,action,request.operation()):0;
            return new SwarmCampaignStatePayload(group,unlocked,battleEnabled(level),0,0,SwarmHostReserve.CAPACITY,false,
                     List.of(),null,null,null,null,action,changed,map?StrategicHordeSystem.snapshot(data,player.getUUID()):SwarmCampaignStatePayload.Horde.EMPTY,
                    staff||map?DistrictOperations.snapshot(level,data,player,office):CityFrontView.EMPTY);
        }
        if (group < 1 || group > 4 || !unlocked)
            return new SwarmCampaignStatePayload(group, false, false, 0, 0, SwarmHostReserve.CAPACITY, false,
                    List.of(), null, null, null, null, action, 0);
        var data = get(level);
        var owner = player.getUUID();
        var operation = request.operation();
        int affected = switch (action) {
            case TRACE_SCOUT,HQ_OUTSIDE,HQ_REROUTE,HQ_RETURN,CIVIL_FALLBACK,HQ_AIR,HQ_COVER,HQ_GUNS,CIVIL_CAMP_PAIR,CIVIL_EVAC_PAIR,CIVIL_MORE,CIVIL_NETWORK -> 0;
            case REFRESH,CITY_MAP,PERSONAL_ATLAS,ARMY_DESK,MILITARY_ATLAS,ROUTE_PAUSE,ROUTE_RESUME,ROUTE_MOVE_DEPOT,ROUTE_REMOVE_POST,ROUTE_RETIRE,HQ_AUTO,HQ_RELIEF,HQ_CLEAR,HQ_HOLD,HQ_WORKS,HQ_WARD,HQ_RECON,HQ_SWEEP,CIVIL_ROUTINE,CIVIL_HOME,CIVIL_CAMP,CIVIL_EVACUATE,CIVIL_RATIONS -> 0;
            case GATHER -> SwarmHostReserve.gather(player, false);
            case CALL -> SwarmHostReserve.call(player);
            case AUTO_ON, AUTO_OFF -> {
                var reserve = data.hosts.computeIfAbsent(owner, key -> new SwarmHostReserve());
                reserve.recruiting = action == SwarmCampaignRequestPayload.Action.AUTO_ON;
                data.setDirty();
                yield 1;
            }
            case DISPATCH_SQUAD -> operation == null ? 0 : dispatch(player, group, operation);
            case DISPATCH_HOST -> operation == null ? 0 : dispatchHost(player, operation);
            case HORDE_LINK, HORDE_UNLINK, HORDE_RALLY, HORDE_VANGUARD, HORDE_MARCH, HORDE_RECALL, HORDE_HALF,HORDE_GUARD,STATION_ONE,STATION_SQUAD,STATION_COMPANY,HORDE_ELITES,
                 HORDE_DOCTRINE_OVERWHELM, HORDE_DOCTRINE_STARVE, HORDE_DOCTRINE_CONSOLIDATE ->
                    StrategicHordeSystem.order(player, action, operation);
            case HORDE_REROUTE -> StrategicHordeSystem.reroute(player, request.receiver(), operation);
            case RECALL_SQUAD, RECALL_HOST -> {
                boolean host = action == SwarmCampaignRequestPayload.Action.RECALL_HOST;
                var sortie = data.sorties.get(operation);
                yield sortie != null && sortie.owner.equals(owner) && sortie.host == host && (host || sortie.group == group)
                        ? recall(player, data, sortie) : 0;
            }
        };
        var reserve = data.hosts.get(owner);
        boolean enabled = battleEnabled(level);
        var targets = enabled ? data.operations.values().stream().filter(op -> available(data, op)&&DistrictOperations.knowsOperation(player,data,op))
                .limit(SwarmCampaignStatePayload.MAX_TARGETS)
                .map(op -> new SwarmCampaignStatePayload.Target(op.id, op.target, (int)op.members.stream().map(level::getEntity)
                        .filter(e->e instanceof com.codex.blacklight.entity.MilitarySoldier s&&s.isAlive()&&s.distanceToSqr(player)<=48*48&&player.hasLineOfSight(s)).count(),-1))
                .toList() : List.<SwarmCampaignStatePayload.Target>of();
        var squad = mission(data, owner, group, false);
        var host = mission(data, owner, 4, true);
        return new SwarmCampaignStatePayload(group, true, enabled, reserve == null ? 0 : reserve.bodies.size(),
                SwarmHostReserve.away(data, owner), SwarmHostReserve.CAPACITY, reserve != null && reserve.recruiting, targets,
                squad == null ? null : squad.operation, host == null ? null : host.operation,
                missionPosition(data, squad), missionPosition(data, host), action, affected, StrategicHordeSystem.snapshot(data, owner),
                CityFrontView.EMPTY);
    }

    private static SwarmSortie mission(MilitaryCampaignData data, UUID owner, int group, boolean host) {
        return data.sorties.values().stream().filter(s -> owner.equals(s.owner) && s.host == host && s.group == group)
                .findFirst().orElse(null);
    }

    private static BlockPos missionPosition(MilitaryCampaignData data, SwarmSortie sortie) {
        if (sortie == null) return null;
        var op = data.operations.get(sortie.operation);
        return op == null ? sortie.target : op.target;
    }

    static void commands(CommandDispatcher<CommandSourceStack> dispatcher) {
        SwarmHostReserve.commands(dispatcher);
        var root = Commands.literal("swarmcampaign")
                .then(DistrictScenarios.commands())
                .then(Commands.literal("scenario_million").requires(s -> s.hasPermission(2))
                        .executes(c -> StrategicHordeSystem.startScenario(c.getSource().getPlayerOrException())))
                .then(Commands.literal("targets").executes(c -> targets(c.getSource().getPlayerOrException(), 1))
                        .then(Commands.argument("group", IntegerArgumentType.integer(1, 4))
                                .executes(c -> targets(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "group")))))
                .then(Commands.literal("status").executes(c -> status(c.getSource().getPlayerOrException())))
                .then(Commands.literal("recall").then(Commands.argument("group", IntegerArgumentType.integer(1, 4))
                        .executes(c -> recall(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "group")))))
                .then(Commands.literal("dispatch").then(Commands.argument("group", IntegerArgumentType.integer(1, 4))
                        .then(Commands.argument("operation", UuidArgument.uuid())
                                .suggests((c, builder) -> SharedSuggestionProvider.suggest(
                                        get(c.getSource().getLevel()).operations.values().stream()
                                                 .filter(op -> available(get(c.getSource().getLevel()), op)&&
                                                         c.getSource().getEntity() instanceof ServerPlayer p&&DistrictOperations.knowsOperation(p,get(p.serverLevel()),op))
                                                .map(op -> op.id.toString()), builder))
                                .executes(c -> dispatch(c.getSource().getPlayerOrException(),
                                        IntegerArgumentType.getInteger(c, "group"), UuidArgument.getUuid(c, "operation"))))));
        dispatcher.register(Commands.literal("blacklight").then(root));
    }

    private static boolean enemyMission(Operation op) {
        return op != null && op.phase == Phase.ADVANCE && op.kind != Kind.PATROL && !op.objectiveKilled
                && !op.swarmEngaged && op.members.size() > op.lost.size();
    }

    static boolean available(MilitaryCampaignData data, Operation op) {
        return enemyMission(op) && !data.sorties.containsKey(op.id) && !StrategicHordeSystem.committed(data, op.id);
    }

    static boolean battleEnabled(ServerLevel level) {
        return (MilitaryCampaignSystem.enabled(level)&&WorldOutbreakSystem.active(level)
                ||CrisisDistrict.lab(level.dimension())&&MilitaryCampaignConfig.ENABLED.get()&&com.codex.blacklight.infection.OutbreakConfig.ENABLED.get()&&CityConfig.SPAWNS.get())
                && level.getDifficulty() != Difficulty.PEACEFUL;
    }

    /** Check the entire 256-block district, including partially loaded borders, without creating a ticket. */
    static boolean offscreen(ServerLevel level, Operation op) {
        if(!districtUnloaded(level,op.target))return false;
        if (op.entity != null && level.getEntity(op.entity) != null) return false;
        for (UUID id : op.members)
            if (!op.lost.contains(id) && level.getEntity(id) != null) return false;
        return true;
    }
    static boolean districtUnloaded(ServerLevel level, BlockPos pos) {
        int chunks = CityEcologyData.CELL / 16;
        int left = Math.floorDiv(pos.getX(), CityEcologyData.CELL) * chunks;
        int top = Math.floorDiv(pos.getZ(), CityEcologyData.CELL) * chunks;
        for (int x = left; x < left + chunks; x++) for (int z = top; z < top + chunks; z++)
            if (level.getChunkSource().getChunkNow(x, z) != null || level.areEntitiesLoaded(ChunkPos.asLong(x, z))) return false;
        return true;
    }

    private static int targets(ServerPlayer player, int group) {
        var level = player.serverLevel();
        if (!battleEnabled(level)) return tell(player, "当前维度没有启用感染与军方战役。");
        var data = get(level);
        int count = 0;
        for (var op : data.operations.values()) {
            if (!available(data, op)||!DistrictOperations.knowsOperation(player,data,op)) continue;
            String location = op.target.toShortString();
            String mode = SwarmFieldBattle.observed(level, op.target) ? "可现场增援"
                    : offscreen(level, op) ? "可远战" : "战区部分加载，可预派";
            player.sendSystemMessage(Component.literal(location+"｜"+mode+"｜"+op.id).withStyle(s -> s.withClickEvent(
                            new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/blacklight swarmcampaign dispatch " + group + " " + op.id))));
            count++;
        }
        if (count == 0) tell(player, "当前没有可增援的感染目标。军方从基地或红区出击攻击感染巢穴时，再查看 targets。");
        return count;
    }

    static int dispatch(ServerPlayer player, int group, UUID id) {
        return dispatch(player, group, id, false);
    }

    static int dispatchHost(ServerPlayer player, UUID id) {
        return dispatch(player, 4, id, true);
    }

    private static int dispatch(ServerPlayer player, int group, UUID id, boolean host) {
        var level = player.serverLevel();
        var state = SwarmController.snapshot(player);
        if (!state.active() || SwarmController.tier(player) != 2) return tell(player, "远程派遣需要处于原型体模式并解锁后期意识指挥。");
        if (!battleEnabled(level)) return tell(player, "当前维度没有启用感染与军方战役。");
        var data = get(level);
        var op = data.operations.get(id);
        if (!available(data, op)||!DistrictOperations.knowsOperation(player,data,op)) return tell(player, "没有可用于这次派遣的行动情报。");
        if (mission(data, player.getUUID(), group, host) != null)
            return tell(player, "这组还有未归队的成员，请查看 status。");
        var roster = SwarmRoster.get(level).members(player.getUUID());
        int travel = Math.clamp((int) Math.ceil(Math.sqrt(player.distanceToSqr(Vec3.atCenterOf(op.target))) / 20) * 20, 200, 1200);
        var sortie = new SwarmSortie(id, player.getUUID(), group, op.target, travel);
        if (host) {
            var reserve = data.hosts.get(player.getUUID());
            if (reserve == null || reserve.bodies.isEmpty()) return tell(player, "没有待命的集群后备。");
            sortie.host = true;
            sortie.bodies.putAll(reserve.bodies);
            reserve.bodies.clear();
            data.sorties.put(id, sortie);
            data.setDirty();
            tell(player, "感染集群 " + sortie.bodies.size() + " 名成员已向 " + op.target.toShortString() + " 出发。");
            return sortie.bodies.size();
        }
        var departing = new ArrayList<Mob>();
        for (var member : state.members()) {
            if (member.group() != group || !(level.getEntity(member.entityId()) instanceof BlacklightCommonInfected mob)
                    || !roster.contains(mob.getUUID()) || !mob.isAlive() || mob.isRemoved() || mob.isNoAi()
                    || mob.isPassenger() || mob.isVehicle() || mob.isLeashed() || mob.getTarget() != null
                    || mob.hurtTime > 0 || ImpactControl.stunned(mob) || BiomassSystem.claimant(mob) != null
                    || mob.getData(ModAttachments.CONSUME_VISUAL).active()) continue;
            var body = new CompoundTag();
            if (!mob.save(body)) continue;
            body.putFloat("SwarmDepartureMaxHealth", mob.getMaxHealth());
            sortie.bodies.put(mob.getUUID(), body);
            departing.add(mob);
        }
        if (departing.isEmpty()) return tell(player, "请在身边集合该组的普通感染者，脱离战斗和载具后再派遣。");
        data.sorties.put(id, sortie);
        data.setDirty();
        // Same lifecycle as transferring the body to another level: no death, loot, or chunk copy.
        for (var mob : departing) mob.remove(Entity.RemovalReason.CHANGED_DIMENSION);
        tell(player, "第 " + group + " 组已有 " + departing.size() + " 名普通感染者出发，目标 "
                + op.target.toShortString() + "。玩家进入目标附近后小组将到场，可用 status 查询或 recall 召回。");
        return departing.size();
    }

    public static void leaveField(Mob unit) {
        var order = unit.getPersistentData().getCompound("BlacklightSwarm");
        if (!order.hasUUID("FieldOperation") || !(unit.level() instanceof ServerLevel level)) return;
        var data = get(level);
        var op = data.operations.get(order.getUUID("FieldOperation"));
        if (op != null && op.fieldSwarm.remove(unit.getUUID())) data.setDirty();
        order.remove("FieldOperation");
    }

    static void tick(ServerLevel level) {
        var data = get(level);
        SwarmHostReserve.tick(level, data);
        DistrictOperations.tick(level,data);
        StrategicHordeSystem.step(level, data);
        if (data.sorties.isEmpty()) return;
        var roster = SwarmRoster.get(level);
        for (var sortie : new ArrayList<>(data.sorties.values())) {
            var op = data.operations.get(sortie.operation);
            BlockPos destination = op == null ? sortie.target : op.target;
            if (sortie.result == SwarmSortie.Result.ACTIVE) {
                if (!battleEnabled(level) || !enemyMission(op) || !sourceStillExists(level, data, op)
                        || !sortie.host && sortie.bodies.keySet().stream().anyMatch(id -> !sortie.owner.equals(roster.owner(id))
                                || existing(level, id) != null)) {
                    sortie.result = SwarmSortie.Result.MISSION_ENDED;
                    data.setDirty();
                } else if (sortie.remaining > 100) {
                    if (level.getGameTime() > sortie.lastStep) {
                        // Older saves can have a partial second left before contact.
                        sortie.remaining = Math.max(sortie.remaining, 120);
                        if (sortie.advance(level.getGameTime(), op.members.size() - op.lost.size())) data.setDirty();
                    }
                } else if (level.getGameTime() > sortie.lastStep && SwarmFieldBattle.observed(level, destination)) {
                    sortie.result = SwarmSortie.Result.FIELD;
                    data.setDirty();
                } else if (offscreen(level, op) && sortie.advance(level.getGameTime(), op.members.size() - op.lost.size())) {
                    if (sortie.result == SwarmSortie.Result.REPELLED_ARMY) {
                        op.phase = Phase.RETURN;
                        op.result = "SWARM_REPELLED";
                        op.swarmEngaged = true;
                        op.absent = 0;
                        if (level.getPlayerByUUID(sortie.owner) instanceof ServerPlayer owner)
                            tell(owner, "第 " + sortie.group + " 组已逼退军方，在 " + destination.toShortString()
                                    + " 驻守。可前往会合或在上场前召回。");
                    } else if (sortie.result == SwarmSortie.Result.OUTNUMBERED) {
                        op.work = Math.min(240000, op.work + 200);
                        op.swarmEngaged = true;
                        op.absent = 0;
                    }
                    data.setDirty();
                }
            }
            if (sortie.host && (sortie.result == SwarmSortie.Result.REPELLED_ARMY
                    || sortie.result == SwarmSortie.Result.FIELD && (op == null || op.phase != Phase.ADVANCE
                    || !battleEnabled(level) || op.members.size() == op.lost.size() && op.formation.reserves.isEmpty()))) {
                returnBodies(level, data, sortie);
                continue;
            }
            switch (sortie.result) {
                case FIELD, REPELLED_ARMY -> {
                    if (SwarmFieldBattle.observed(level, destination))
                        SwarmFieldBattle.deploy(level, data, sortie, op, destination);
                }
                case RECALLED, MISSION_ENDED, OUTNUMBERED -> returnBodies(level, data, sortie);
                default -> { }
            }
        }
    }

    static boolean sourceStillExists(ServerLevel level, MilitaryCampaignData data, Operation op) {
        return switch (op.kind) {
            case HIVE -> data.hives.containsKey(op.entity);
            case CITY_HIVE -> !CityData.get(level).destroyed(op.hive);
            case COLONY -> com.codex.blacklight.infection.BuildingInfectionData.get(level).colonies.stream()
                    .anyMatch(colony -> !colony.dead && colony.origin.equals(op.target));
            case PATROL -> false;
        };
    }

    static Entity existing(ServerLevel level, UUID id) {
        for (var dimension : level.getServer().getAllLevels()) {
            var entity = dimension.getEntity(id);
            if (entity != null) return entity;
        }
        return null;
    }

    private static Vec3 departure(CompoundTag body) {
        var pos = body.getList("Pos", Tag.TAG_DOUBLE);
        return new Vec3(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2));
    }

    static boolean returnPositionLoaded(ServerLevel level, BlockPos at) {
        if (!level.getWorldBorder().isWithinBounds(at) || !level.isPositionEntityTicking(at)
                || !level.areEntitiesLoaded(new ChunkPos(at).toLong())) return false;
        for (int x = (at.getX() - 2) >> 4; x <= (at.getX() + 2) >> 4; x++)
            for (int z = (at.getZ() - 2) >> 4; z <= (at.getZ() + 2) >> 4; z++)
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
        return true;
    }

    private static void returnBodies(ServerLevel level, MilitaryCampaignData data, SwarmSortie sortie) {
        if (sortie.host) {
            var reserve = data.hosts.computeIfAbsent(sortie.owner, id -> new SwarmHostReserve());
            int returned = sortie.bodies.size();
            sortie.bodies.forEach(reserve.bodies::putIfAbsent);
            sortie.bodies.clear();
            data.sorties.remove(sortie.operation);
            data.setDirty();
            if (level.getPlayerByUUID(sortie.owner) instanceof ServerPlayer p)
                tell(p, "感染集群：" + description(sortie.result) + "。归入后备 " + returned + " 名。");
            return;
        }
        if (!(level.getPlayerByUUID(sortie.owner) instanceof ServerPlayer owner)) return;
        var roster = SwarmRoster.get(level);
        var it = sortie.bodies.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var uuid = entry.getKey();
            if (sortie.owner.equals(roster.owner(uuid)) && existing(level, uuid) == null) {
                var pos = departure(entry.getValue());
                if (!returnPositionLoaded(level, BlockPos.containing(pos))) continue;
                var restored = EntityType.create(entry.getValue(), level).orElse(null);
                if (!(restored instanceof Mob mob) || !mob.getUUID().equals(uuid)) continue;
                // Try the original position first. A new wall must never suffocate a returning unit.
                boolean added = false;
                for (int[] offset : RETURN_OFFSETS) {
                    mob.setPos(pos.x + offset[0], pos.y + offset[1], pos.z + offset[2]);
                    if (!returnPositionLoaded(level, mob.blockPosition()) || !level.noCollision(mob)) continue;
                    added = level.addFreshEntity(mob);
                    break;
                }
                if (!added) continue;
            }
            it.remove();
            data.setDirty();
        }
        if (sortie.bodies.isEmpty()) {
            tell(owner, "第 " + sortie.group + " 组远战结束，" + description(sortie.result) + "。");
            data.sorties.remove(sortie.operation);
            data.setDirty();
        }
    }

    private static final int[][] RETURN_OFFSETS = {{0,0,0}, {1,0,0}, {-1,0,0}, {0,0,1}, {0,0,-1}, {0,1,0}};

    private static String description(SwarmSortie.Result result) {
        return switch (result) {
            case ACTIVE -> "行动中";
            case REPELLED_ARMY -> "感染群逼退了军方出击部队";
            case OUTNUMBERED -> "军方占优，感染群带伤撤回，敌军行动损耗 10 秒";
            case MISSION_ENDED -> "战场状态改变，行动终止";
            case RECALLED -> "已奉命撤回";
            case FIELD -> "已转入现场作战";
        };
    }

    private static int status(ServerPlayer player) {
        var level = player.serverLevel();
        var data = get(level);
        int count = 0;
        for (var sortie : data.sorties.values()) {
            if (!sortie.owner.equals(player.getUUID())) continue;
            var op = data.operations.get(sortie.operation);
            String progress;
            if (sortie.result == SwarmSortie.Result.FIELD || sortie.result == SwarmSortie.Result.REPELLED_ARMY) {
                progress = description(sortie.result) + "，余下成员等待战区加载及安全落点，可召回";
            } else if (sortie.result != SwarmSortie.Result.ACTIVE) {
                var first = sortie.bodies.values().iterator().next();
                progress = description(sortie.result) + "，请靠近归队点 " + BlockPos.containing(departure(first)).toShortString();
            } else if (sortie.remaining > 100) {
                progress = "前往战区，约 " + ((sortie.remaining - 100 + 19) / 20) + " 秒后抵达";
            } else if (op != null && !offscreen(level, op)) {
                progress = "接近目标可转入现场，战区和军人卸载后可远战";
            } else {
                progress = "远程交锋，剩余 " + ((sortie.remaining + 19) / 20) + " 秒";
            }
            tell(player, "第 " + sortie.group + " 组 " + sortie.bodies.size() + " 人｜目标 "
                    + sortie.target.toShortString() + "｜" + progress);
            count++;
        }
        if (count == 0) tell(player, "当前维度没有你的远战小组。用 /blacklight swarmcampaign targets 查看战场。");
        return count;
    }

    static int recall(ServerPlayer player, int group) {
        var data = get(player.serverLevel());
        var sortie = mission(data, player.getUUID(), group, false);
        // The older chat menu used recall 4 for reserves, too.
        if (sortie == null && group == 4) return recallHost(player);
        return sortie == null ? tell(player, "这组在当前维度没有远战派遣。") : recall(player, data, sortie);
    }

    static int recallHost(ServerPlayer player) {
        var data = get(player.serverLevel());
        var sortie = mission(data, player.getUUID(), 4, true);
        return sortie == null ? tell(player, "当前维度没有后备远征。") : recall(player, data, sortie);
    }

    private static int recall(ServerPlayer player, MilitaryCampaignData data, SwarmSortie sortie) {
        if (sortie.result == SwarmSortie.Result.ACTIVE || sortie.result == SwarmSortie.Result.FIELD
                || sortie.result == SwarmSortie.Result.REPELLED_ARMY) {
            sortie.result = SwarmSortie.Result.RECALLED;
            data.setDirty();
        }
        returnBodies(player.serverLevel(), data, sortie);
        if (!sortie.bodies.isEmpty()) status(player);
        return 1;
    }

    private static int tell(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.literal(message));
        return 0;
    }

    public static boolean fieldEnemy(Mob unit, net.minecraft.world.entity.LivingEntity target) {
        return SwarmFieldBattle.enemy(unit, target);
    }

    public static boolean updateFieldOrder(Mob unit) {
        return SwarmFieldBattle.update(unit);
    }
}
