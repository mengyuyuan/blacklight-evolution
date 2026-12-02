package com.codex.blacklight.swarm;

import com.codex.blacklight.city.SwarmCampaignSystem;
import com.codex.blacklight.mode.PrototypeModeSystem;
import com.codex.blacklight.network.SwarmStatePayload;
import com.codex.blacklight.power.EvolutionProgression;
import com.codex.blacklight.power.GrowthUpgrade;
import com.codex.blacklight.registry.ModAttachments;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

public final class SwarmController {
    static final String KEY = "BlacklightSwarm";
    public static final int MAX_WAYPOINTS = 4;
    public static final int FRENZY_BIOMASS_COST = 15;
    public static final int AMBUSH_BIOMASS_COST = 10;
    public static final int FRENZY_COOLDOWN_TICKS = 240;
    public static final int AMBUSH_COOLDOWN_TICKS = 200;
    private static final java.util.Map<java.util.UUID, java.util.Map<String, Long>> SKILL_COOLDOWNS = new java.util.HashMap<>();
    private static final Set<String> ORDERS = Set.of("follow", "hold", "move", "attack_move", "charge_all", "waypoint", "attack", "group", "release", "aggregate", "separate", "frenzy", "ambush");
    private static final Set<String> OFFICER_ACTIONS = Set.of("officer_gunship", "officer_strike", "officer_mark", "officer_divert");
    private static final Set<String> ESCORT_ORDERS = Set.of("recruit", "follow", "release");
    private static final int GUARD_RADIUS = 14;
    private static final int ATTACK_MOVE_SCAN_RADIUS = 16;
    private static final int ATTACK_MOVE_LEASH_RADIUS = 24;

    private SwarmController() {}

    /** Evenly spread N formation slots along a drawn ground front. */
    public static List<BlockPos> formationLine(BlockPos start, BlockPos end, int count) {
        if (count <= 0 || start == null) return List.of();
        if (count == 1 || end == null || start.equals(end)) return List.of(start.immutable());
        var slots = new ArrayList<BlockPos>(count);
        for (int i = 0; i < count; i++) {
            double t = i / (double) (count - 1);
            int x = (int) Math.round(start.getX() + (end.getX() - start.getX()) * t);
            int y = (int) Math.round(start.getY() + (end.getY() - start.getY()) * t);
            int z = (int) Math.round(start.getZ() + (end.getZ() - start.getZ()) * t);
            slots.add(new BlockPos(x, y, z));
        }
        return slots;
    }

    public static boolean enqueueWaypoint(CompoundTag tag, BlockPos next) {
        if (tag == null || next == null) return false;
        long[] existing = tag.getLongArray("Waypoints");
        if (existing.length >= MAX_WAYPOINTS) return false;
        long encoded = next.asLong();
        if (existing.length > 0 && existing[existing.length - 1] == encoded) return false;
        long[] updated = java.util.Arrays.copyOf(existing, existing.length + 1);
        updated[existing.length] = encoded;
        tag.putLongArray("Waypoints", updated);
        return true;
    }

    public static BlockPos pollWaypoint(CompoundTag tag) {
        if (tag == null || !tag.contains("Waypoints", 12)) return null;
        long[] existing = tag.getLongArray("Waypoints");
        if (existing.length == 0) { tag.remove("Waypoints"); return null; }
        BlockPos head = BlockPos.of(existing[0]);
        if (existing.length == 1) tag.remove("Waypoints");
        else tag.putLongArray("Waypoints", java.util.Arrays.copyOfRange(existing, 1, existing.length));
        return head;
    }

    public static boolean bound(Mob unit) {
        return unit.getPersistentData().contains(KEY, 10) && order(unit).hasUUID("Owner");
    }

    public static CompoundTag order(Mob unit) {
        return unit.getPersistentData().getCompound(KEY);
    }

    public static int groupOf(Mob unit) {
        return bound(unit) ? Math.clamp(order(unit).getInt("Group"), 1, 4) : 0;
    }

    public static String stanceOf(Mob unit) { return SwarmStance.mode(order(unit)); }
    public static boolean stancePaused(Mob unit) { return order(unit).getBoolean("StancePaused"); }
    public static BlockPos stanceAnchor(Mob unit) {
        var tag = order(unit);
        if ("delegate".equals(SwarmStance.mode(tag))) {
            return SwarmDelegation.sameDimension(unit, tag) ? SwarmDelegation.anchor(tag) : null;
        }
        return SwarmStance.sameDimension(unit, tag) ? SwarmStance.anchor(tag) : null;
    }

    public static boolean active(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.isPassenger() && PrototypeModeSystem.isActive(player);
    }

    public static int tier(ServerPlayer player) {
        if (EvolutionProgression.infiniteUnlocked(player)) return 2;
        return player.getData(ModAttachments.GROWTH).owns(GrowthUpgrade.ASSIMILATION_II) ? 1 : 0;
    }

    private static int range(int tier) {
        return tier == 2 ? 96 : tier == 1 ? 48 : 24;
    }
    public static int sendScout(ServerPlayer p,BlockPos at){
        int tier=tier(p);var level=p.serverLevel();
        if(!active(p)||tier<1||!at.closerToCenterThan(p.position(),range(tier))||!level.isPositionEntityTicking(at))return 0;
        var scouts=nearby(p,tier).stream().filter(m->(m instanceof com.codex.blacklight.entity.ChoirMind c&&!c.arbiter()||m instanceof com.codex.blacklight.entity.Lurker)
                &&!m.isNoAi()&&!m.isPassenger()&&!m.isLeashed()&&m.getTarget()==null&&order(m).getString("Order").equals("follow"))
                .sorted(Comparator.comparingDouble(m->m.distanceToSqr(at.getCenter()))).toList();
        for(var scout:scouts){var path=scout.getNavigation().createPath(at,2);if(path==null||!path.canReach())continue;
            SwarmStance.pause(scout);setOrder(scout,"move",at,null);order(scout).putBoolean("CheckTrace",true);return 1;}return 0;
    }

    private static int capacity(int tier) {
        return tier == 2 ? SwarmRoster.MAX_COMMAND_POINTS : tier == 1 ? 10 : 3;
    }

    private static List<Mob> nearby(ServerPlayer player, int tier) {
        var result = new ArrayList<Mob>();
        var ids = SwarmRoster.get(player.serverLevel()).members(player.getUUID());
        int radius = range(tier);
        for (var id : ids) {
            if (player.serverLevel().getEntity(id) instanceof Mob mob && mob.isAlive() && bound(mob)
                    && order(mob).getUUID("Owner").equals(player.getUUID()) && mob.distanceToSqr(player) <= radius * radius) {
                result.add(mob);
            }
        }
        result.sort(Comparator.comparingInt(Entity::getId));
        return result;
    }

    public static SwarmStatePayload snapshot(ServerPlayer player) {
        var level = player.serverLevel();
        var roster = SwarmRoster.get(level);
        int ownedCount = roster.count(player.getUUID());
        int usedPoints = roster.usedPoints(player.getUUID());
        if (!active(player)) return new SwarmStatePayload(false, 0, 0, ownedCount, usedPoints, List.of());
        int tier = tier(player);
        var members = nearby(player, tier).stream().map(mob -> {
            var tag = order(mob);
            String action = tag.getString("Order");
            BlockPos destination = ("move".equals(action) || "attack_move".equals(action) || "hold".equals(action)) && tag.contains("Pos", 4)
                    ? BlockPos.of(tag.getLong("Pos")) : null;
            Entity target = switch (action) {
                case "attack" -> tag.hasUUID("Target") ? level.getEntity(tag.getUUID("Target")) : null;
                case "attack_move" -> tag.hasUUID("AttackMoveTarget") ? level.getEntity(tag.getUUID("AttackMoveTarget")) : null;
                case "campaign" -> mob.getTarget();
                default -> null;
            };
            int targetId = target instanceof LivingEntity living && permits(mob, living) ? target.getId() : -1;
            int aggId = (mob instanceof com.codex.blacklight.entity.BlacklightCommonInfected common && common.aggregate != null)
                    ? common.aggregate.leaderId() : -1;
            return new SwarmStatePayload.Member(mob.getId(), groupOf(mob), action, destination, targetId,
                    stanceOf(mob), stancePaused(mob), stanceAnchor(mob),
                    tier == 2 && SwarmHierarchy.commander(mob)
                            ? SwarmHierarchy.subordinates(level, mob.getUUID()) : -1,
                    aggId, SwarmUnits.anchored(mob));
        }).toList();
        return new SwarmStatePayload(true, tier, capacity(tier), ownedCount, usedPoints, members);
    }

    private static void message(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable("message.blacklight.swarm." + key, args), true);
    }

    /** Same server assessment for the species book and the actual claim; never exposes another owner's identity. */
    public static String claimStatus(ServerPlayer player,Mob mob){
        if(!active(player))return "inactive";
        if(!SwarmUnits.isEligible(mob))return "reserved_body";
        var roster=SwarmRoster.get(player.serverLevel());if(bound(mob)||roster.owner(mob.getUUID())!=null)return "unavailable";
        int tier=tier(player),cost=SwarmUnits.commandCost(mob);
        if(tier==0&&(mob instanceof com.codex.blacklight.entity.BlacklightHunter||mob instanceof com.codex.blacklight.entity.HiveVariant||cost>1&&!(mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost)))return "heavy_locked";
        boolean apex=SwarmUnits.apex(mob)||SwarmUnits.anchored(mob);
        if(tier<2&&(apex||SwarmHierarchy.commander(mob)))return "commander_locked";
        if((tier==0||apex)&&SwarmUnits.needsWeakening(player,mob))return "weaken";
        if(mob.distanceToSqr(player)>64||!player.hasLineOfSight(mob))return "approach";
        if(cost+roster.usedPoints(player.getUUID())>capacity(tier))return "points_needed";return "ready";
    }
    /**
     * Aerial consciousness-projection order handler: validates 160m range & LoS from the airborne Flyer host
     * (never the hidden player body!), excludes the piloted Flyer itself, and falls back terrain mark_attack to attack_move.
     */
    public static int handleAerialOrder(ServerPlayer player, Mob host, String rawAction, int targetId, BlockPos groundPos) {
        if (player == null || host == null || !active(player)) return 0;
        ServerLevel level = player.serverLevel();
        int maxAerialRange = 160;
        var allOwned = SwarmRoster.get(level).members(player.getUUID());
        List<Mob> units = new ArrayList<>();
        for (var id : allOwned) {
            if (id.equals(host.getUUID())) continue;
            if (level.getEntity(id) instanceof Mob mob && mob.isAlive() && bound(mob)
                    && order(mob).getUUID("Owner").equals(player.getUUID())
                    && mob.distanceToSqr(host) <= (double) maxAerialRange * maxAerialRange) {
                units.add(mob);
            }
        }
        if (units.isEmpty()) {
            message(player, "empty");
            return 0;
        }
        String action = rawAction;
        Entity rawTarget = targetId >= 0 ? level.getEntity(targetId) : null;
        LivingEntity enemy = rawTarget instanceof LivingEntity living && living != player && living != host
                && !player.isAlliedTo(living) && !living.isAlliedTo(player)
                && living.distanceToSqr(host) <= (double) maxAerialRange * maxAerialRange
                && host.hasLineOfSight(living) ? living : null;
        if ("focus".equals(action)) {
            if (enemy != null) {
                action = "attack";
            } else if (groundPos != null && !groundPos.equals(BlockPos.ZERO)) {
                action = "attack_move";
            } else {
                message(player, "enemy");
                return 0;
            }
        }
        if ("attack_move".equals(action)) {
            if (groundPos == null || groundPos.equals(BlockPos.ZERO)
                    || !groundPos.closerToCenterThan(host.position(), maxAerialRange)
                    || !level.isInWorldBounds(groundPos) || !level.getWorldBorder().isWithinBounds(groundPos)
                    || !level.hasChunkAt(groundPos)) {
                message(player, "outside");
                return 0;
            }
        }
        Map<Mob, BlockPos> rallies = "attack_move".equals(action)
                ? SwarmHierarchy.rallyPoints(level, host.position(), units, groundPos, maxAerialRange) : Map.of();
        int accepted = 0;
        for (var unit : units) {
            if (SwarmUnits.anchored(unit) && !"attack".equals(action)) continue;
            if ("attack".equals(action)) {
                if (!SwarmUnits.validTarget(unit, enemy)) continue;
                SwarmStance.pause(unit);
                setOrder(unit, "attack", unit.blockPosition(), enemy);
                order(unit).putBoolean("FieldFocus", true);
                accepted++;
            } else if ("attack_move".equals(action)) {
                SwarmStance.pause(unit);
                setOrder(unit, "attack_move", rallies.getOrDefault(unit, groundPos), null);
                accepted++;
            } else if ("follow".equals(action)) {
                SwarmStance.pause(unit);
                setOrder(unit, "follow", unit.blockPosition(), null);
                accepted++;
            }
        }
        if (accepted > 0) {
            if ("attack".equals(action) && enemy != null) message(player, "charge_all", accepted);
            else if ("attack_move".equals(action)) message(player, "attack_move", accepted);
            else message(player, "accepted", accepted);
        }
        return accepted;
    }

    public static void handle(ServerPlayer player, String action, int group, int targetId, BlockPos ground, List<Integer> selected) {
        if (OFFICER_ACTIONS.contains(action)) {
            com.codex.blacklight.city.TheaterCommand.handleFieldOfficerAction(player, action, targetId, ground);
            return;
        }
        if (SwarmStance.ACTIONS.contains(action)) {
            setStance(player, action, group, ground, selected);
            return;
        }
        if ("delegate".equals(action)) {
            setStance(player, "stance_delegate", group, ground, selected);
            return;
        }
        if ("undelegate".equals(action)) {
            setStance(player, "stance_off", group, ground, selected);
            return;
        }
        if (!active(player)) { message(player, "inactive"); return; }
        if (group < 1 || group > 4) return;
        int tier = tier(player);
        if (tier == 0 && (group != 1 || !ESCORT_ORDERS.contains(action))) {
            message(player, "squad_locked");
            return;
        }
        boolean focus = "focus".equals(action);
        if (focus) action = "attack";
        var level = player.serverLevel();
        var target = level.getEntity(targetId);
        if(action.equals("rescue")){var chosen=recipients(player,tier,group,selected);if(tier<1||selected.size()!=1||chosen.size()!=1||!(chosen.getFirst() instanceof com.codex.blacklight.entity.Reclaimer carrier)||!(target instanceof com.codex.blacklight.entity.BlacklightHunter patient)||!player.getUUID().equals(SwarmRoster.get(level).owner(patient.getUUID()))||patient.distanceToSqr(player)>range(tier)*range(tier)||!player.hasLineOfSight(patient)||!carrier.canCarryOrder(patient)){message(player,"rescue_refused");return;}
            SwarmStance.pause(carrier);setOrder(carrier,"hold",player.blockPosition(),null);order(carrier).putUUID("Patient",patient.getUUID());message(player,"rescue_sent");return;}
        if ("recruit".equals(action)) {
            if(!(target instanceof Mob mob)||mob.distanceToSqr(player)>64||!player.hasLineOfSight(mob)){message(player,"approach");return;}
            var roster = SwarmRoster.get(level);
            int cost = SwarmUnits.commandCost(mob);
            String status=claimStatus(player,mob);if(!status.equals("ready")){if(status.equals("weaken"))message(player,status,Math.round(SwarmUnits.recruitHealthLimit(player)*100));else if(status.equals("points_needed"))message(player,status,cost,capacity(tier)-roster.usedPoints(player.getUUID()));else message(player,status);return;}
            if (!roster.claim(mob.getUUID(), player.getUUID(), capacity(tier), cost)) {
                message(player, "points_needed", cost, Math.max(0, capacity(tier) - roster.usedPoints(player.getUUID())));
                return;
            }
            var tag = new CompoundTag();
            tag.putUUID("Owner", player.getUUID());
            tag.putInt("Group", group);
            mob.getPersistentData().put(KEY, tag);
            if (mob instanceof com.codex.blacklight.entity.BlacklightCommonInfected common && common.aggregate != null) common.aggregate.shed(common);
            SwarmUnits.attach(mob);
            setOrder(mob,SwarmUnits.anchored(mob)?"hold":"follow", mob.blockPosition(), null);
            if(tier==0)message(player,"escort_ready",group,Component.keybind("key.blacklight.swarm_recall"));
            else message(player,"squad_ready",group,Component.keybind("key.blacklight.swarm_focus"),Component.keybind("key.blacklight.swarm_recall"));
            return;
        }
        if (!ORDERS.contains(action) || ("group".equals(action) && selected.isEmpty())) return;
        boolean chargeAll = "charge_all".equals(action);
        var units = chargeAll ? nearby(player, tier) : recipients(player, tier, group, selected);
        if (units.isEmpty()) { message(player, "empty"); return; }
        if ("aggregate".equals(action)) {
            message(player, AggregateFormation.form(units, player.getYRot()) ? "aggregate_formed" : "aggregate_short");
            return;
        }
        if ("separate".equals(action)) {
            message(player, AggregateFormation.disband(units) > 0 ? "aggregate_open" : "aggregate_none");
            return;
        }
        if ("frenzy".equals(action)) {
            handleBiomassFrenzy(player, level, units);
            return;
        }
        if ("ambush".equals(action)) {
            handleBiomassAmbush(player, level, tier, units, ground);
            return;
        }
        if (chargeAll) {
            int chargeRadius = range(tier);
            LivingEntity chargeEnemy = target instanceof LivingEntity living && living != player
                    && !SwarmUnits.ownEscort(player, living)
                    && living.distanceToSqr(player) <= (double) chargeRadius * chargeRadius
                    && !player.isAlliedTo(living) && !living.isAlliedTo(player)
                    && units.stream().anyMatch(u -> SwarmUnits.validTarget(u, living)) ? living : null;
            action = chargeEnemy != null ? "attack" : "attack_move";
            if ("attack_move".equals(action) && (ground == null || ground.equals(BlockPos.ZERO))) {
                ground = player.blockPosition();
            }
        }
        if (Set.of("move", "attack_move", "waypoint", "hold", "attack", "follow").contains(action))
            units = AggregateFormation.includeLinked(units, player, range(tier));
        int radius = range(tier);
        boolean groundOrder = "move".equals(action) || "attack_move".equals(action) || "waypoint".equals(action);
        if (groundOrder && (ground == null || !ground.closerToCenterThan(player.position(), radius)
                || !level.isInWorldBounds(ground) || !level.getWorldBorder().isWithinBounds(ground) || !level.hasChunkAt(ground))) {
            message(player, "outside");
            return;
        }
        LivingEntity enemy = target instanceof LivingEntity living ? living : null;
        if ("attack".equals(action) && (enemy == null || enemy.distanceToSqr(player) > radius * radius
                || player.isAlliedTo(enemy) || enemy.isAlliedTo(player) || (!chargeAll && !player.hasLineOfSight(enemy)))) {
            message(player, "enemy");
            return;
        }
        Map<Mob, BlockPos> rallies = groundOrder ? SwarmHierarchy.rallyPoints(player, units, ground, radius) : Map.of();
        int accepted = 0;
        for (var unit : units) {
            if(SwarmUnits.anchored(unit)&&!(action.equals("hold")||action.equals("release")||action.equals("group")||action.equals("attack")))continue;
            switch (action) {
                case "release" -> release(unit);
                case "group" -> order(unit).putInt("Group", group);
                case "waypoint" -> {
                    var spot = rallies.getOrDefault(unit, ground);
                    var utag = order(unit);
                    String curOrder = utag.getString("Order");
                    if ("move".equals(curOrder) || "attack_move".equals(curOrder)) {
                        if (!enqueueWaypoint(utag, spot)) continue;
                    } else {
                        SwarmStance.pause(unit);
                        setOrder(unit, "move", spot, null);
                    }
                }
                case "attack" -> {
                    if (!SwarmUnits.validTarget(unit, enemy)) continue;
                    if (focus && !unit.hasLineOfSight(enemy)) continue;
                    SwarmStance.pause(unit);
                    setOrder(unit, action, unit.blockPosition(), enemy);
                    if (focus) order(unit).putBoolean("FieldFocus", true);
                }
                case "attack_move" -> {
                    SwarmStance.pause(unit);
                    setOrder(unit, "attack_move", rallies.getOrDefault(unit, ground), null);
                }
                default -> {
                    SwarmStance.pause(unit);
                    setOrder(unit, action, "move".equals(action) ? rallies.getOrDefault(unit, ground) : unit.blockPosition(), null);
                }
            }
            accepted++;
        }
        if (chargeAll && accepted > 0) message(player, "charge_all", accepted);
        else if (focus && accepted > 0) message(player, "focus", group, accepted, enemy.getDisplayName());
        else if (accepted > 0 && "attack_move".equals(action)) message(player, "attack_move", accepted);
        else if (accepted > 0 && action.equals("follow") && selected.isEmpty()) message(player,"recalling",group,accepted);
        else if (accepted > 0 && "waypoint".equals(action)) message(player, "waypoint_queued", accepted);
        else if (accepted > 0) message(player, "accepted", accepted);
        else if ("waypoint".equals(action)) message(player, "waypoint_full", MAX_WAYPOINTS);
        else message(player, "enemy");
    }

    /** Pure headless-testable Swarm RTS active skill cost lookup. */
    public static int swarmSkillBiomassCost(String skillAction) {
        return "frenzy".equals(skillAction) ? FRENZY_BIOMASS_COST : "ambush".equals(skillAction) ? AMBUSH_BIOMASS_COST : 0;
    }

    /** Clears skill cooldowns on server stop so state never leaks across singleplayer worlds. */
    public static void clearSkillCooldowns() {
        SKILL_COOLDOWNS.clear();
    }

    /** Prunes only expired Swarm RTS skill cooldowns on logout (prevents relog cooldown-bypass exploits). */
    public static void pruneExpiredSkillCooldowns(java.util.UUID playerId, long now) {
        if (playerId == null) return;
        var map = SKILL_COOLDOWNS.get(playerId);
        if (map == null) return;
        map.values().removeIf(readyAt -> readyAt == null || readyAt <= now);
        if (map.isEmpty()) SKILL_COOLDOWNS.remove(playerId);
    }

    private static int remainingSkillCdSec(ServerPlayer player, String key, long now) {
        var map = SKILL_COOLDOWNS.get(player.getUUID());
        if (map == null) return 0;
        long ready = map.getOrDefault(key, 0L);
        return now >= ready ? 0 : Math.max(1, (int) Math.ceil((ready - now) / 20.0));
    }

    private static void handleBiomassFrenzy(ServerPlayer player, ServerLevel level, List<Mob> units) {
        long now = level.getGameTime();
        int rem = remainingSkillCdSec(player, "frenzy", now);
        if (rem > 0) { message(player, "skill_cooldown", rem); return; }
        if (!player.isCreative()) {
            var state = player.getData(ModAttachments.PLAYER_STATE);
            if (!state.spendBiomass(FRENZY_BIOMASS_COST)) {
                message(player, "biomass_needed", FRENZY_BIOMASS_COST);
                return;
            }
            com.codex.blacklight.combat.QuillHarvest.sync(player);
        }
        SKILL_COOLDOWNS.computeIfAbsent(player.getUUID(), k -> new java.util.HashMap<>())
                .put("frenzy", now + (player.isCreative() ? 40L : FRENZY_COOLDOWN_TICKS));
        var crimson = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.96F, 0.14F, 0.22F), 1.4F);
        int affected = 0;
        for (var u : units) {
            if (!u.isAlive()) continue;
            u.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED, 160, 1));
            u.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST, 160, 0));
            level.sendParticles(crimson, u.getX(), u.getY() + 1.1, u.getZ(), 8, 0.45, 0.5, 0.45, 0.04);
            affected++;
        }
        level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.RAVAGER_ROAR,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.9F, 1.35F);
        message(player, "frenzy_ok", affected);
    }

    private static void handleBiomassAmbush(ServerPlayer player, ServerLevel level, int tier, List<Mob> units, BlockPos ground) {
        int radius = range(tier);
        if (ground == null || ground.equals(BlockPos.ZERO) || !ground.closerToCenterThan(player.position(), radius)
                || !level.isInWorldBounds(ground) || !level.getWorldBorder().isWithinBounds(ground) || !level.hasChunkAt(ground)) {
            message(player, "outside");
            return;
        }
        var mobile = units.stream().filter(u -> u.isAlive() && !SwarmUnits.anchored(u)).toList();
        if (mobile.isEmpty()) {
            message(player, "empty");
            return;
        }
        long now = level.getGameTime();
        int rem = remainingSkillCdSec(player, "ambush", now);
        if (rem > 0) { message(player, "skill_cooldown", rem); return; }
        if (!player.isCreative()) {
            var state = player.getData(ModAttachments.PLAYER_STATE);
            if (!state.spendBiomass(AMBUSH_BIOMASS_COST)) {
                message(player, "biomass_needed", AMBUSH_BIOMASS_COST);
                return;
            }
            com.codex.blacklight.combat.QuillHarvest.sync(player);
        }
        SKILL_COOLDOWNS.computeIfAbsent(player.getUUID(), k -> new java.util.HashMap<>())
                .put("ambush", now + (player.isCreative() ? 40L : AMBUSH_COOLDOWN_TICKS));
        Map<Mob, BlockPos> rallies = SwarmHierarchy.rallyPoints(player, mobile, ground, radius);
        int affected = 0;
        for (var u : mobile) {
            SwarmStance.pause(u);
            setOrder(u, "attack_move", rallies.getOrDefault(u, ground), null);
            u.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED, 120, 0));
            if (!SwarmUnits.apex(u)) {
                u.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.INVISIBILITY, 100, 0, true, false));
            }
            affected++;
        }
        com.codex.blacklight.military.MilitaryRtsServer.emitGroundRipple(level, ground, 0xD83A52);
        level.playSound(null, ground, net.minecraft.sounds.SoundEvents.SCULK_SHRIEKER_SHRIEK,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.75F, 1.3F);
        message(player, "ambush_ok", affected);
    }

    /** Server-authoritative single-packet formation command handler verifying ownership, range, bounds, and terrain-snapped slots. */
    public static int handleFormation(ServerPlayer player, String action, int group, BlockPos start, BlockPos end, List<Integer> selected) {
        if (!active(player)) { message(player, "inactive"); return 0; }
        if (group < 1 || group > 4) return 0;
        int tier = tier(player);
        if (tier < 1) { message(player, "squad_locked"); return 0; }
        if (!"move".equals(action) && !"attack_move".equals(action)) return 0;
        var level = player.serverLevel();
        int radius = range(tier);
        if (start == null || end == null
                || !start.closerToCenterThan(player.position(), radius)
                || !end.closerToCenterThan(player.position(), radius)
                || !level.isInWorldBounds(start) || !level.isInWorldBounds(end)
                || !level.getWorldBorder().isWithinBounds(start) || !level.getWorldBorder().isWithinBounds(end)
                || !level.hasChunkAt(start) || !level.hasChunkAt(end)) {
            message(player, "outside");
            return 0;
        }
        var units = AggregateFormation.includeLinked(recipients(player, tier, group, selected), player, radius);
        var mobile = units.stream().filter(u -> !SwarmUnits.anchored(u)).toList();
        if (mobile.isEmpty()) { message(player, "empty"); return 0; }
        var snapped = SwarmFormationPlanner.assignSnapped(level, start, end, mobile);
        int accepted = 0;
        for (var unit : mobile) {
            var slot = snapped.get(unit.getId());
            if (slot == null || !slot.closerToCenterThan(player.position(), radius)
                    || !level.isInWorldBounds(slot) || !level.getWorldBorder().isWithinBounds(slot)
                    || !level.hasChunkAt(slot)) {
                continue;
            }
            SwarmStance.pause(unit);
            setOrder(unit, action, slot, null);
            accepted++;
        }
        if (accepted > 0) message(player, "attack_move".equals(action) ? "attack_move" : "accepted", accepted);
        else message(player, "outside");
        return accepted;
    }

    private static List<Mob> recipients(ServerPlayer player, int tier, int group, List<Integer> selected) {
        var ids = new HashSet<>(selected);
        return nearby(player, tier).stream().filter(mob ->
                ids.isEmpty() ? tier == 0 || groupOf(mob) == group : ids.contains(mob.getId())).toList();
    }

    public static int setStance(ServerPlayer player, String action, int group, BlockPos ground, List<Integer> selected) {
        if (!active(player)) { message(player, "inactive"); return 0; }
        if (!SwarmStance.ACTIONS.contains(action) || group < 1 || group > 4) return 0;
        int tier = tier(player);
        boolean anchored = action.equals("stance_defend") || action.equals("stance_advance");
        boolean delegated = action.equals("stance_delegate");
        if (tier == 0 && (group != 1 || anchored || delegated)) { message(player, "squad_locked"); return 0; }
        if (delegated && tier < 2) { message(player, "commander_locked"); return 0; }
        var level = player.serverLevel();
        boolean explicitDelegatedAnchor = delegated && ground != null && !ground.equals(BlockPos.ZERO);
        if ((anchored || explicitDelegatedAnchor) && (ground == null || !ground.closerToCenterThan(player.position(), range(tier))
                || !level.isInWorldBounds(ground) || !level.getWorldBorder().isWithinBounds(ground) || !level.hasChunkAt(ground))) {
            message(player, "outside"); return 0;
        }
        var units = recipients(player, tier, group, selected);
        Map<Mob, BlockPos> rallies = anchored ? SwarmHierarchy.rallyPoints(player, units, ground, range(tier)) : Map.of();
        int count = 0;
        for (var unit : units) {
            if (SwarmStance.configure(unit, player, action, rallies.getOrDefault(unit, ground))) count++;
        }
        if (count == 0) message(player, delegated ? "delegate_none" : "empty");
        else if (delegated) message(player, "delegated", count);
        else message(player, "accepted", count);
        return count;
    }

    static void setOrder(Mob unit, String action, BlockPos pos, LivingEntity enemy) {
        var tag = order(unit);
        tag.putString("Order", action);
        tag.remove("FieldFocus");
        tag.remove("CheckTrace");
        tag.remove("Patient");
        tag.remove("Waypoints");
        tag.putLong("Pos", pos.asLong());
        tag.remove("Target");
        tag.remove("GuardTarget");
        tag.remove("AttackMoveTarget");
        tag.remove("AttackMoveArrived");
        SwarmCampaignSystem.leaveField(unit);
        if (enemy != null) tag.putUUID("Target", enemy.getUUID());
        SwarmUnits.cancelAttack(unit);
        unit.getNavigation().stop();
        SwarmUnits.setTarget(unit, enemy);
    }

    static void release(Mob unit) {
        if (unit instanceof com.codex.blacklight.entity.BlacklightCommonInfected common && common.aggregate != null) common.aggregate.shed(common);
        SwarmCampaignSystem.leaveField(unit);
        if (unit.level() instanceof ServerLevel level) {
            if (SwarmHierarchy.commander(unit)) SwarmHierarchy.disband(unit, level);
            SwarmRoster.get(level).release(unit.getUUID());
        }
        unit.getPersistentData().remove(KEY);
        SwarmUnits.detach(unit);
    }

    public static void removed(Mob unit, Entity.RemovalReason reason) {
        if (reason.shouldDestroy() && unit.level() instanceof ServerLevel level && bound(unit)) {
            SwarmCampaignSystem.leaveField(unit);
            if (SwarmHierarchy.commander(unit)) SwarmHierarchy.disband(unit, level);
            SwarmRoster.get(level).release(unit.getUUID());
        }
    }

    public static boolean permits(Mob unit, LivingEntity target) {
        if (!bound(unit)) return true;
        if (target == null || !target.isAlive() || target.level() != unit.level()) return false;
        if (SwarmHierarchy.subordinate(unit)) return SwarmHierarchy.permits(unit, target);
        if (SwarmDelegation.isDelegated(unit) && !stancePaused(unit)) return SwarmDelegation.permitsCommander(unit, target);
        if (SwarmCampaignSystem.fieldEnemy(unit, target)) return true;
        var tag = order(unit);
        String key = switch (tag.getString("Order")) {
            case "attack" -> "Target";
            case "attack_move" -> "AttackMoveTarget";
            case "follow" -> "GuardTarget";
            default -> "";
        };
        if (key.isEmpty() || !tag.hasUUID(key) || !target.getUUID().equals(tag.getUUID(key))) return false;
        return unit.level().getPlayerByUUID(tag.getUUID("Owner")) instanceof ServerPlayer owner && active(owner)
                && !owner.isAlliedTo(target) && !target.isAlliedTo(owner) && SwarmUnits.validTarget(unit, target)
                && SwarmStance.allows(unit, owner, target, tag);
    }

    public static void updateAttack(Mob unit) {
        if (!(unit.level() instanceof ServerLevel level) || !unit.isAlive() || !bound(unit)) return;
        if (SwarmHierarchy.subordinate(unit)) {
            if (Math.floorMod(unit.tickCount + unit.getId(), 10) == 0) SwarmHierarchy.sync(unit);
            return;
        }
        if (unit instanceof com.codex.blacklight.entity.BlacklightInfectedHost host && host.isEvolved()
                && Math.floorMod(unit.tickCount + unit.getId(), 40) == 0) SwarmHierarchy.update(host);
        if (SwarmCampaignSystem.updateFieldOrder(unit)) { SwarmStance.pause(unit); return; }
        if (SwarmDelegation.tickCommander(unit, level)) return;
        var tag = order(unit);
        if (SwarmStance.update(unit, level, tag)) return;
        String action = tag.getString("Order");
        if(tag.getBoolean("CheckTrace")&&action.equals("move")&&BlockPos.of(tag.getLong("Pos")).closerToCenterThan(unit.position(),3.5)
                &&level.getPlayerByUUID(tag.getUUID("Owner")) instanceof ServerPlayer keeper&&active(keeper)&&tier(keeper)>0){
            com.codex.blacklight.city.StreetTrails.checked(keeper,unit);setOrder(unit,"hold",unit.blockPosition(),null);return;
        }
        if (!"follow".equals(action) && Math.floorMod(unit.tickCount + unit.getId(), 20) == 0
                && level.getPlayerByUUID(tag.getUUID("Owner")) instanceof ServerPlayer player && active(player)
                && tier(player) == 0) {
            setOrder(unit, "follow", unit.blockPosition(), null);
            return;
        }
        if ("attack".equals(action)) {
            boolean focus = tag.getBoolean("FieldFocus");
            if (!tag.hasUUID("Target") || !(level.getEntity(tag.getUUID("Target")) instanceof LivingEntity target)
                    || !(level.getPlayerByUUID(tag.getUUID("Owner")) instanceof ServerPlayer owner)
                    || !permits(unit, target) || target.distanceToSqr(owner) > Math.pow(range(tier(owner)), 2)
                    || focus && (!unit.hasLineOfSight(target) || unit.distanceToSqr(owner) > Math.pow(range(tier(owner)), 2))) {
                setOrder(unit, focus && !SwarmUnits.anchored(unit) ? "follow" : "hold", unit.blockPosition(), null);
            } else if (unit.getTarget() != target) SwarmUnits.setTarget(unit, target);
            boostAlleyPursuit(unit);
        } else if ("attack_move".equals(action)) {
            updateAttackMove(unit, level, tag);
            boostAlleyPursuit(unit);
        } else if ("follow".equals(action)) {
            updateGuard(unit, level, tag);
            boostAlleyPursuit(unit);
        }
    }

    private static void updateAttackMove(Mob unit, ServerLevel level, CompoundTag tag) {
        if (!(level.getPlayerByUUID(tag.getUUID("Owner")) instanceof ServerPlayer owner) || !active(owner)) return;
        BlockPos anchor = BlockPos.of(tag.getLong("Pos"));
        Vec3 anchorCenter = Vec3.atBottomCenterOf(anchor);
        boolean arrived = tag.getBoolean("AttackMoveArrived");
        double leashSq = ATTACK_MOVE_LEASH_RADIUS * ATTACK_MOVE_LEASH_RADIUS;
        if (tag.hasUUID("AttackMoveTarget")) {
            if (level.getEntity(tag.getUUID("AttackMoveTarget")) instanceof Mob target
                    && target.isAlive() && !target.isRemoved()
                    && target.distanceToSqr(unit) <= leashSq
                    && (!arrived || target.position().distanceToSqr(anchorCenter) <= leashSq)
                    && !owner.isAlliedTo(target) && !target.isAlliedTo(owner)
                    && SwarmUnits.validTarget(unit, target)) {
                if (unit.getTarget() != target) SwarmUnits.setTarget(unit, target);
                return;
            }
            tag.remove("AttackMoveTarget");
            SwarmUnits.cancelAttack(unit);
            SwarmUnits.setTarget(unit, null);
        }
        if (Math.floorMod(unit.tickCount + unit.getId(), 10) != 0) return;
        var scanBox = arrived ? new net.minecraft.world.phys.AABB(anchor).inflate(ATTACK_MOVE_SCAN_RADIUS) : unit.getBoundingBox().inflate(ATTACK_MOVE_SCAN_RADIUS);
        var candidate = level.getEntitiesOfClass(Mob.class, scanBox,
                mob -> !owner.isAlliedTo(mob) && !mob.isAlliedTo(owner)
                        && SwarmUnits.validTarget(unit, mob)
                        && (!arrived || mob.position().distanceToSqr(anchorCenter) <= leashSq)
                        && unit.hasLineOfSight(mob)
                        && (mob instanceof com.codex.blacklight.entity.MilitarySoldier
                            || mob instanceof net.minecraft.world.entity.monster.Enemy
                            || mob.getTarget() == owner || mob.getTarget() == unit
                            || (SwarmAlphaSynergy.activeAlphaMark(owner.getUUID(), level.getGameTime()) != null
                                && mob.getUUID().equals(SwarmAlphaSynergy.activeAlphaMark(owner.getUUID(), level.getGameTime())))))
                .stream()
                .max(Comparator.comparingDouble(mob -> SwarmAlphaSynergy.scoreCandidate(unit, owner, mob)))
                .orElse(null);
        if (candidate != null) {
            tag.putUUID("AttackMoveTarget", candidate.getUUID());
            SwarmUnits.setTarget(unit, candidate);
        }
    }

    /** Player-commanded common infected close the gap briskly when chasing kiting soldiers in narrow streets. */
    private static void boostAlleyPursuit(Mob unit) {
        if (!(unit instanceof com.codex.blacklight.entity.BlacklightCommonInfected)
                || !(unit.getTarget() instanceof com.codex.blacklight.entity.MilitarySoldier soldier)
                || !soldier.isAlive() || !permits(unit, soldier)) return;
        double d2 = unit.distanceToSqr(soldier);
        if (d2 >= 3.5 * 3.5 && d2 <= 14.0 * 14.0 && unit.onGround()) {
            unit.getNavigation().setSpeedModifier(1.24D);
            if (Math.floorMod(unit.tickCount + unit.getId(), 6) == 0 && unit.getNavigation().isDone()) {
                unit.getNavigation().moveTo(soldier, 1.24D);
            }
        }
    }

    private static void updateGuard(Mob unit, ServerLevel level, CompoundTag tag) {
        var owner = level.getPlayerByUUID(tag.getUUID("Owner"));
        boolean nearby = owner instanceof ServerPlayer player && active(player) && unit.distanceToSqr(owner) <= 16 * 16;
        if (tag.hasUUID("GuardTarget")) {
            if (nearby && level.getEntity(tag.getUUID("GuardTarget")) instanceof Mob guardTarget
                    && threat(unit, owner, guardTarget)) {
                if (unit.getTarget() != guardTarget) SwarmUnits.setTarget(unit, guardTarget);
                return;
            }
            tag.remove("GuardTarget");
            SwarmUnits.cancelAttack(unit);
            SwarmUnits.setTarget(unit, null);
        }
        if (!nearby || Math.floorMod(unit.tickCount + unit.getId(), 10) != 0) return;
        ServerPlayer serverOwner = (ServerPlayer) owner;
        Mob target = level.getEntitiesOfClass(Mob.class, owner.getBoundingBox().inflate(GUARD_RADIUS),
                mob -> threat(unit, owner, mob))
                .stream()
                .max(Comparator.comparingDouble(mob -> SwarmAlphaSynergy.scoreCandidate(unit, serverOwner, mob)))
                .orElse(null);
        if (target != null) {
            tag.putUUID("GuardTarget", target.getUUID());
            SwarmUnits.setTarget(unit, target);
        }
    }

    private static boolean threat(Mob unit, LivingEntity owner, Mob candidate) {
        boolean alphaMarked = owner instanceof ServerPlayer sp
                && candidate.getUUID().equals(SwarmAlphaSynergy.activeAlphaMark(sp.getUUID(), sp.serverLevel().getGameTime()));
        boolean attackedOwner = owner.getLastHurtByMob() == candidate && owner.tickCount - owner.getLastHurtByMobTimestamp() < 100;
        boolean antiInterrupt = SwarmAlphaSynergy.isAntiInterruptThreat(candidate)
                && candidate.distanceToSqr(owner) <= GUARD_RADIUS * GUARD_RADIUS;
        return (alphaMarked || candidate.getTarget() == owner || attackedOwner || antiInterrupt)
                && candidate.distanceToSqr(owner) <= GUARD_RADIUS * GUARD_RADIUS
                && !owner.isAlliedTo(candidate) && !candidate.isAlliedTo(owner) && SwarmUnits.validTarget(unit, candidate)
                && unit.hasLineOfSight(candidate);
    }
}
