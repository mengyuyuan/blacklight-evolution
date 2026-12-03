package com.codex.blacklight.military;

import com.codex.blacklight.city.CitySystem;
import com.codex.blacklight.city.CityTravel;
import com.codex.blacklight.city.CivicStadiumLayout;
import com.codex.blacklight.city.CommandAccess;
import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.city.MilitaryCampaignSystem;
import com.codex.blacklight.city.MilitaryConstructionSystem;
import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.MilitaryAttackUav;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import com.codex.blacklight.military.vehicle.VehicleThreatBridge;
import com.codex.blacklight.network.MilitaryRtsOrderPayload;
import com.codex.blacklight.registry.EncounterEntities;
import com.codex.blacklight.registry.ModAttachments;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Server-authoritative Military Commander 3D RTS command engine:
 * - Combined-arms front-line formation sorting (Armor front / Infantry mid / SPG+AA+Logistics rear)
 * - Attack-Move (A-Move), active AI vehicle driving, and PvP/faction-safe focus fire
 * - Live RTS Combat Engineer modern fortification placement (strictly bounded, mobGriefing & cooldown gated)
 * - Shared tactical fire/air/naval support cooldowns (unified with DroneReconServer)
 */
@EventBusSubscriber(modid = "blacklight")
public final class MilitaryRtsServer {
    public static final double MAX_ORDER_RANGE = 160.0;
    public static final double MAX_BUILD_RANGE = 128.0;
    private static final int SURVIVAL_BUILD_COOLDOWN = 600;
    private static final int MAX_NON_CRISIS_SITES_SURVIVAL = 4;

    private static final Map<UUID, Long> LAST_ORDER_TICK = new HashMap<>();
    private static final Map<UUID, Map<String, Long>> SUPPORT_COOLDOWNS = new HashMap<>();
    private static final Map<UUID, Long> BUILD_COOLDOWNS = new HashMap<>();

    private static final class VehicleMoveOrder {
        final UUID vehicleId;
        final Vec3 target;
        final boolean attackMove;
        final long expiresAt;
        long haltUntil;
        int stuckTicks;

        VehicleMoveOrder(UUID vehicleId, Vec3 target, boolean attackMove, long expiresAt) {
            this.vehicleId = vehicleId;
            this.target = target;
            this.attackMove = attackMove;
            this.expiresAt = expiresAt;
        }
    }
    private static final Map<ServerLevel, Map<UUID, VehicleMoveOrder>> VEHICLE_ORDERS = new WeakHashMap<>();

    /** True if the vehicle is currently executing a player Military RTS move/attack-move order (CASEVAC never hijacks it!). */
    public static boolean hasActiveRtsVehicleOrder(ServerLevel level, UUID vehicleId) {
        if (level == null || vehicleId == null) return false;
        var map = VEHICLE_ORDERS.get(level);
        return map != null && map.containsKey(vehicleId);
    }

    /** Ceiling-safe ground Y resolver: avoids snapping Nether/ceiling orders onto bedrock Y=128 roof. */
    public static int resolveGroundY(ServerLevel level, BlockPos target) {
        if (level == null || target == null) return 64;
        if (!level.dimensionType().hasCeiling()) {
            return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, target.getX(), target.getZ());
        }
        int minY = level.getMinBuildHeight() + 1;
        int maxY = Math.min(level.getMaxBuildHeight() - 2, target.getY() + 6);
        int startY = Mth.clamp(target.getY(), minY, maxY);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(target.getX(), startY, target.getZ());
        for (int dy = 0; dy <= 16 && cursor.getY() > minY; dy++) {
            var state = level.getBlockState(cursor);
            var below = level.getBlockState(cursor.below());
            if (!state.blocksMotion() && below.blocksMotion()) return cursor.getY();
            cursor.move(0, -1, 0);
        }
        return startY;
    }

    /**
     * Street-safe ground Y resolver for heavy ground vehicles (trucks, APCs, tanks, ambulances).
     * On Futian urban maps, resolves actual Y=64..66 tunnel/pitch floor under roofed Civic Stadium gates
     * (instead of top-down roof canopy Y=97), refuses walled stadium exterior corners, Checkpoint
     * gantries (Y=71), and building rooftops so ground vehicles never perch on elevated structures.
     */
    public static int resolveStreetVehicleGroundY(ServerLevel level, BlockPos approx) {
        if (level == null || approx == null) return Integer.MIN_VALUE;
        boolean isFutian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        if (!isFutian) {
            return resolveGroundY(level, approx);
        }
        int x = approx.getX();
        int z = approx.getZ();
        if (CivicStadiumLayout.bounds(x, z)) {
            if (!isInsideStadiumDriveableFloor(x, z)) {
                return Integer.MIN_VALUE;
            }
            return resolveClearFloorInBand(level, x, z, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.GROUND + 3);
        }
        int gy = resolveGroundY(level, approx);
        if (!isSafeFutianStreetY(x, gy, z)) {
            return Integer.MIN_VALUE;
        }
        return gy;
    }

    /**
     * Player-initiated convoy ground Y resolver: allows launching on elevated bridges, Fortress plazas,
     * or carrier decks within +/-4m of the commander's own deck elevation, while still rejecting
     * stadium roof canopies and overhead building rooftops.
     */
    public static int resolvePlayerConvoyGroundY(ServerLevel level, BlockPos approx, double commanderY) {
        if (level == null || approx == null) return Integer.MIN_VALUE;
        boolean isFutian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        if (!isFutian) {
            return resolveGroundY(level, approx);
        }
        if (CivicStadiumLayout.bounds(approx.getX(), approx.getZ())) {
            return resolveStreetVehicleGroundY(level, approx);
        }
        int gy = resolveGroundY(level, approx);
        if (isSafeFutianStreetY(approx.getX(), gy, approx.getZ())) {
            return gy;
        }
        if (Math.abs(gy - commanderY) <= 4.0) {
            return gy;
        }
        return Integer.MIN_VALUE;
    }

    /** Scans a narrow street/tunnel floor band for solid ground with >=4m clear headroom (3.56m truck clearance). */
    private static int resolveClearFloorInBand(ServerLevel level, int x, int z, int minY, int maxY) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(x, minY, z);
        for (int y = minY; y <= maxY; y++) {
            cursor.set(x, y, z);
            if (!level.getBlockState(cursor.below()).blocksMotion()) continue;
            boolean clear = true;
            for (int dy = 0; dy < 4; dy++) {
                cursor.set(x, y + dy, z);
                if (level.getBlockState(cursor).blocksMotion() || !level.getFluidState(cursor).isEmpty()) {
                    clear = false;
                    break;
                }
            }
            if (clear) return y;
        }
        return Integer.MIN_VALUE;
    }

    /** True only inside the open Civic Stadium pitch/track (r < 0.65) or the wide N/S vehicle gate tunnels (excludes tiered seating, canopy & walled corner plazas). */
    public static boolean isInsideStadiumDriveableFloor(int x, int z) {
        if (!CivicStadiumLayout.bounds(x, z)) return false;
        double dx = (x - CivicStadiumLayout.CX) / (double) CivicStadiumLayout.RX;
        double dz = (z - CivicStadiumLayout.CZ) / (double) CivicStadiumLayout.RZ;
        double r = Math.hypot(dx, dz);
        if (r < 0.64) return true;
        return Math.abs(x - CivicStadiumLayout.CX) <= 5
                && (z <= CivicStadiumLayout.NORTH + CivicStadiumLayout.TUNNEL_REACH
                || z >= CivicStadiumLayout.SOUTH - CivicStadiumLayout.TUNNEL_REACH);
    }

    /** Pure geometry guard: Futian street avenues/plazas sit at Y=63..67 (rejects Checkpoint gantries at Y=71, low-rise roofs Y=68+, and stadium canopies Y=95+). */
    public static boolean isSafeFutianStreetY(int x, int gy, int z) {
        if (CivicStadiumLayout.bounds(x, z)) {
            return isInsideStadiumDriveableFloor(x, z)
                    && gy >= CivicStadiumLayout.GROUND && gy <= CivicStadiumLayout.GROUND + 3;
        }
        return gy >= 63 && gy <= 67;
    }

    public enum Echelon { ARMOR_FRONT, INFANTRY_MID, SUPPORT_REAR }
    public record FormationSlot(int unitId, Echelon echelon, BlockPos pos) {}

    private MilitaryRtsServer() {}

    public static boolean canAct(ServerPlayer player) {
        return player != null && player.isAlive() && !player.isSpectator() && !player.isDeadOrDying()
                && !com.codex.blacklight.combat.GoddessStruggle.controlling(player)
                && !com.codex.blacklight.city.HydraTransport.active(player)
                && !com.codex.blacklight.power.BiomassSystem.active(player);
    }

    /** Pure authority gate: Disguised Officer OR Creative/OP Director mode (and not incapacitated). */
    public static boolean canCommandMilitaryRts(ServerPlayer player) {
        if (!canAct(player)) return false;
        return CommandAccess.wearingOfficer(player) || (player.isCreative() && player.hasPermissions(2));
    }

    /** Null = Creative+OP (commands both factions); otherwise locked to disguised officer's exact faction. */
    public static MilitaryFaction commandedFaction(ServerPlayer player) {
        if (player.isCreative() && player.hasPermissions(2)) return null;
        var id = player.getData(ModAttachments.DISGUISE_IDENTITY);
        if (id != null && MilitaryFaction.BLACKWATCH.id().equals(id.family())) return MilitaryFaction.BLACKWATCH;
        return MilitaryFaction.MILITARY;
    }

    public static boolean isBlackwatchCommander(ServerPlayer player) {
        if (player == null || !com.codex.blacklight.disguise.DisguiseSystem.active(player)) return false;
        var id = player.getData(ModAttachments.DISGUISE_IDENTITY);
        return id != null && MilitaryFaction.BLACKWATCH.id().equals(id.family());
    }

    /** Unified cooldown check shared by MilitaryRtsServer and DroneReconServer (no double-tap bypass). */
    public static int remainingSupportCooldownSec(ServerPlayer player, String key, long now) {
        var map = SUPPORT_COOLDOWNS.get(player.getUUID());
        if (map == null) return 0;
        long readyAt = map.getOrDefault(key, 0L);
        if (now >= readyAt) return 0;
        return Math.max(1, (int) Math.ceil((readyAt - now) / 20.0));
    }

    public static void markSupportCooldown(ServerPlayer player, String key, long now, int survivalCooldown) {
        int cd = (player.isCreative() && player.hasPermissions(2)) ? 30 : survivalCooldown;
        SUPPORT_COOLDOWNS.computeIfAbsent(player.getUUID(), k -> new HashMap<>()).put(key, now + cd);
    }

    /** Pure headless-testable combined-arms formation solver: Armor front (+3m fwd), Infantry mid (0m), SPG/AA rear (-5.5m back). */
    public static List<FormationSlot> planCombinedArmsLine(
            BlockPos start, BlockPos end, List<Integer> armorIds, List<Integer> infantryIds, List<Integer> supportIds) {
        if (start == null) return List.of();
        BlockPos finish = end == null ? start : end;
        double dx = finish.getX() - start.getX();
        double dz = finish.getZ() - start.getZ();
        double len = Math.hypot(dx, dz);
        double dirX = len > 1e-3 ? dx / len : 1.0;
        double dirZ = len > 1e-3 ? dz / len : 0.0;
        double fwdX = -dirZ;
        double fwdZ = dirX;

        List<FormationSlot> out = new ArrayList<>();
        appendRow(out, start, finish, dirX, dirZ, fwdX, fwdZ, armorIds, Echelon.ARMOR_FRONT, 3.0, 5.5);
        appendRow(out, start, finish, dirX, dirZ, fwdX, fwdZ, infantryIds, Echelon.INFANTRY_MID, 0.0, 2.2);
        appendRow(out, start, finish, dirX, dirZ, fwdX, fwdZ, supportIds, Echelon.SUPPORT_REAR, -5.5, 6.0);
        return out;
    }

    private static void appendRow(List<FormationSlot> out, BlockPos start, BlockPos end,
                                  double dirX, double dirZ, double fwdX, double fwdZ,
                                  List<Integer> ids, Echelon echelon, double forwardOffset, double minSpacing) {
        if (ids == null || ids.isEmpty()) return;
        int n = ids.size();
        double rawLen = Math.hypot(end.getX() - start.getX(), end.getZ() - start.getZ());
        double effectiveLen = Math.max(rawLen, (n - 1) * minSpacing);
        double cx = (start.getX() + end.getX()) * 0.5 + fwdX * forwardOffset;
        double cz = (start.getZ() + end.getZ()) * 0.5 + fwdZ * forwardOffset;
        int baseY = start.getY();
        for (int i = 0; i < n; i++) {
            double t = n == 1 ? 0.0 : ((double) i / (double) (n - 1)) - 0.5;
            int sx = (int) Math.round(cx + dirX * (t * effectiveLen));
            int sz = (int) Math.round(cz + dirZ * (t * effectiveLen));
            out.add(new FormationSlot(ids.get(i), echelon, new BlockPos(sx, baseY, sz)));
        }
    }

    public static void handle(ServerPlayer player, MilitaryRtsOrderPayload payload) {
        if (!canCommandMilitaryRts(player)) {
            if (player != null) {
                player.displayClientMessage(Component.translatable("message.blacklight.rts.military_auth_required"), true);
            }
            return;
        }
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        Long last = LAST_ORDER_TICK.get(player.getUUID());
        if (last != null && now >= last && now - last < 2L) return;
        LAST_ORDER_TICK.put(player.getUUID(), now);

        switch (payload.action()) {
            case "move", "formation_line" -> handleFormationOrder(player, level, payload, false);
            case "attack_move" -> handleFormationOrder(player, level, payload, true);
            case "hold" -> handleHoldOrder(player, level, payload);
            case "attack" -> handleFocusAttackOrder(player, level, payload);
            case "build_site" -> handleBuildSiteOrder(player, level, payload);
            case "support_artillery" -> handleSupport(player, level, payload.startPos(), "artillery", 140);
            case "support_a10" -> handleSupport(player, level, payload.startPos(), "a10", 180);
            case "support_f35" -> handleSupport(player, level, payload.startPos(), "f35", 220);
            case "support_uav" -> handleSupport(player, level, payload.startPos(), "uav", 200);
            case "support_naval" -> handleSupport(player, level, payload.startPos(), "naval", 200);
            case "support_airdrop" -> handleSupport(player, level, payload.startPos(), "airdrop", 240);
            case "support_moab" -> handleSupport(player, level, payload.startPos(), "moab", 600);
            case "support_convoy" -> handleSupport(player, level, payload.startPos(), "convoy", 1200);
            default -> {}
        }
    }

    private static boolean inRangeAndLoaded(ServerPlayer player, ServerLevel level, BlockPos pos, double maxRange) {
        if (pos == null) return false;
        if (!level.getWorldBorder().isWithinBounds(pos) || !level.hasChunkAt(pos)) return false;
        return player.position().distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= maxRange * maxRange;
    }

    private static boolean factionAllowed(MilitaryFaction req, MilitaryFaction unitFaction) {
        return req == null || req == unitFaction;
    }

    private static void handleFormationOrder(ServerPlayer player, ServerLevel level, MilitaryRtsOrderPayload payload, boolean attackMove) {
        if (!inRangeAndLoaded(player, level, payload.startPos(), MAX_ORDER_RANGE)) return;
        BlockPos endPos = inRangeAndLoaded(player, level, payload.endPos(), MAX_ORDER_RANGE)
                ? payload.endPos() : payload.startPos();
        MilitaryFaction reqFaction = commandedFaction(player);

        List<Integer> armorIds = new ArrayList<>();
        List<Integer> infantryIds = new ArrayList<>();
        List<Integer> supportIds = new ArrayList<>();
        for (int id : new LinkedHashSet<>(payload.selectedUnits())) {
            Entity e = level.getEntity(id);
            if (e == null || !e.isAlive() || e.isRemoved()) continue;
            if (e.distanceToSqr(player) > MAX_ORDER_RANGE * MAX_ORDER_RANGE) continue;
            if (e instanceof MilitarySoldier s && !s.isPassenger()
                    && !com.codex.blacklight.city.UrbanTrafficDisasterSystem.isTrafficSoldier(s)
                    && !BlacklightInfectionSystem.isInfected(s) && s.tacticsAvailable()
                    && factionAllowed(reqFaction, s.faction())) {
                infantryIds.add(id);
            } else if (e instanceof MilitaryVehicle v && v.health() > 0 && v.engineRunning() && !v.controlLocked() && v.playerOwner() == null
                    && v.getPassengers().stream().noneMatch(Player.class::isInstance)
                    && !ArmoredConvoySystem.isConvoyVehicle(level, v.getUUID())
                    && !v.getPersistentData().hasUUID(com.codex.blacklight.military.logistics.TheaterLogisticsNetwork.TAG_LOGISTICS_SHIPMENT)
                    && factionAllowed(reqFaction, v.faction())) {
                var eq = v.fieldEquipment();
                if (eq == FieldEquipment.HOWITZER || eq == FieldEquipment.AIR_DEFENCE || v.chassisId().equals("truck")) {
                    supportIds.add(id);
                } else {
                    armorIds.add(id);
                }
            }
        }
        if (armorIds.isEmpty() && infantryIds.isEmpty() && supportIds.isEmpty()) return;

        var slots = planCombinedArmsLine(payload.startPos(), endPos, armorIds, infantryIds, supportIds);
        int ordered = 0;
        long now = level.getGameTime();
        var vehicleMap = VEHICLE_ORDERS.computeIfAbsent(level, k -> new HashMap<>());
        for (var slot : slots) {
            if (!level.hasChunkAt(slot.pos()) || !level.getWorldBorder().isWithinBounds(slot.pos())) continue;
            int y = resolveGroundY(level, slot.pos());
            BlockPos ground = new BlockPos(slot.pos().getX(), y, slot.pos().getZ());
            Entity e = level.getEntity(slot.unitId());
            if (e instanceof MilitarySoldier s) {
                // Sustained 25-second RTS order lease so soldiers actually complete long marches & hold their line!
                s.orderRtsSlot(ground, attackMove ? 3 : 2, !attackMove, 500);
                MilitaryFormationSystem.navigate(s, ground.getBottomCenter(), 1.05);
                ordered++;
            } else if (e instanceof MilitaryVehicle v && !v.emplacement() && v.engineRunning()) {
                vehicleMap.put(v.getUUID(), new VehicleMoveOrder(v.getUUID(), ground.getBottomCenter(), attackMove, now + 400L));
                ordered++;
            }
        }
        if (ordered > 0) {
            emitGroundRipple(level, payload.startPos(), attackMove ? 0xFF5E66 : 0x5CE89A);
            player.displayClientMessage(Component.translatable(
                    attackMove ? "message.blacklight.rts.military_attack_move" : "message.blacklight.rts.military_ordered",
                    ordered), true);
        }
    }

    /** Crisp ground tactical ripple ring on RTS Move / Attack-Move / Focus / Airdrop orders. */
    public static void emitGroundRipple(ServerLevel level, BlockPos center, int rgb) {
        if (level == null || center == null || !level.hasChunkAt(center)) return;
        float r = ((rgb >> 16) & 255) / 255.0F;
        float g = ((rgb >> 8) & 255) / 255.0F;
        float b = (rgb & 255) / 255.0F;
        var dust = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(r, g, b), 1.35F);
        int gy = resolveGroundY(level, center);
        double cx = center.getX() + 0.5, cy = gy + 0.25, cz = center.getZ() + 0.5;
        for (int i = 0; i < 16; i++) {
            double ang = (Math.PI * 2.0 * i) / 16.0;
            level.sendParticles(dust, cx + Math.cos(ang) * 2.2, cy, cz + Math.sin(ang) * 2.2, 1, 0.0, 0.04, 0.0, 0.0);
        }
    }

    private static void handleHoldOrder(ServerPlayer player, ServerLevel level, MilitaryRtsOrderPayload payload) {
        MilitaryFaction reqFaction = commandedFaction(player);
        int count = 0;
        var vehicleMap = VEHICLE_ORDERS.get(level);
        for (int id : new LinkedHashSet<>(payload.selectedUnits())) {
            Entity e = level.getEntity(id);
            if (e == null || !e.isAlive() || e.distanceToSqr(player) > MAX_ORDER_RANGE * MAX_ORDER_RANGE) continue;
            if (e instanceof MilitarySoldier s && s.tacticsAvailable() && !s.isPassenger()
                    && !com.codex.blacklight.city.UrbanTrafficDisasterSystem.isTrafficSoldier(s)
                    && !BlacklightInfectionSystem.isInfected(s) && factionAllowed(reqFaction, s.faction())) {
                s.orderRtsSlot(s.blockPosition(), 1, true, 600);
                s.getNavigation().stop();
                count++;
            } else if (e instanceof MilitaryVehicle v && factionAllowed(reqFaction, v.faction())
                    && v.getPassengers().stream().noneMatch(Player.class::isInstance) && vehicleMap != null) {
                vehicleMap.remove(v.getUUID());
                count++;
            }
        }
        if (count > 0) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.military_hold", count), true);
        }
    }

    public static boolean validHostileTarget(ServerPlayer commander, ServerLevel level, LivingEntity target) {
        if (target == null || !target.isAlive() || target.isRemoved()) return false;
        if (ArtilleryFireSupport.isProtectedFromStrike(level, commander, target)) return false;
        return BlacklightInfectionSystem.isInfected(target) || target instanceof BlacklightHive;
    }

    private static void handleFocusAttackOrder(ServerPlayer player, ServerLevel level, MilitaryRtsOrderPayload payload) {
        Entity rawTarget = level.getEntity(payload.targetEntityId());
        if (!(rawTarget instanceof LivingEntity target) || !validHostileTarget(player, level, target)) return;
        if (target.distanceToSqr(player) > MAX_ORDER_RANGE * MAX_ORDER_RANGE) return;

        MilitaryFaction reqFaction = commandedFaction(player);
        if (reqFaction == null) {
            ReconFireNet.publish(level, target, false, player.getUUID(), 96);
            ReconFireNet.publish(level, target, true, player.getUUID(), 96);
        } else {
            ReconFireNet.publish(level, target, reqFaction == MilitaryFaction.BLACKWATCH, player.getUUID(), 96);
        }

        int count = 0;
        for (int id : new LinkedHashSet<>(payload.selectedUnits())) {
            Entity e = level.getEntity(id);
            if (e == null || !e.isAlive() || e.distanceToSqr(player) > MAX_ORDER_RANGE * MAX_ORDER_RANGE) continue;
            if (e instanceof MilitarySoldier s
                    && !com.codex.blacklight.city.UrbanTrafficDisasterSystem.isTrafficSoldier(s)
                    && !BlacklightInfectionSystem.isInfected(s) && s.tacticsAvailable()
                    && factionAllowed(reqFaction, s.faction()) && s.validTarget(target)) {
                s.setTarget(target);
                count++;
            } else if (e instanceof MilitaryVehicle v && v.health() > 0 && factionAllowed(reqFaction, v.faction())
                    && v.getPassengers().stream().noneMatch(Player.class::isInstance)) {
                if (VehicleThreatBridge.engage(v, target)) count++;
            }
        }
        level.sendParticles(ParticleTypes.FLAME, target.getX(), target.getY() + target.getBbHeight() + 0.5, target.getZ(), 10, 0.4, 0.3, 0.4, 0.04);
        player.displayClientMessage(Component.translatable("message.blacklight.rts.military_focus", Math.max(1, count), target.getDisplayName()), true);
    }

    private static void handleBuildSiteOrder(ServerPlayer player, ServerLevel level, MilitaryRtsOrderPayload payload) {
        boolean creativeOp = player.isCreative() && player.hasPermissions(2);
        if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.build_disabled"), true);
            return;
        }
        if (!MilitaryConstructionSystem.supportedDimension(level)) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.build_disabled"), true);
            return;
        }
        if (!inRangeAndLoaded(player, level, payload.startPos(), MAX_BUILD_RANGE)) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.build_out_of_range"), true);
            return;
        }
        long now = level.getGameTime();
        if (!creativeOp) {
            long readyAt = BUILD_COOLDOWNS.getOrDefault(player.getUUID(), 0L);
            if (now < readyAt) {
                int rem = Math.max(1, (int) Math.ceil((readyAt - now) / 20.0));
                player.displayClientMessage(Component.translatable("message.blacklight.rts.support_cooldown", rem), true);
                return;
            }
        }
        BlueprintKind[] kinds = BlueprintKind.values();
        int idx = payload.param();
        if (idx < 0 || idx >= kinds.length) return;
        BlueprintKind kind = kinds[idx];
        // Gate Blackwatch Bio-Containment Outpost strictly to Blackwatch officers or Creative+OP
        if (!creativeOp && kind == BlueprintKind.BLACKWATCH_OUTPOST && !isBlackwatchCommander(player)) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.military_auth_required"), true);
            return;
        }

        int surfaceY = resolveGroundY(level, payload.startPos());
        BlockPos origin = new BlockPos(payload.startPos().getX() - kind.widthX / 2, surfaceY, payload.startPos().getZ() - kind.depthZ / 2);
        BlockPos farCorner = origin.offset(kind.widthX - 1, kind.heightY - 1, kind.depthZ - 1);
        if (level.isOutsideBuildHeight(origin) || level.isOutsideBuildHeight(farCorner)) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.build_out_of_range"), true);
            return;
        }
        // Validate EVERY overlapped chunk & permission cell across the full blueprint footprint (prevents multi-chunk & spawn-protection bypass)
        int minX = origin.getX(), maxX = farCorner.getX();
        int minZ = origin.getZ(), maxZ = farCorner.getZ();
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    player.displayClientMessage(Component.translatable("message.blacklight.rts.build_out_of_range"), true);
                    return;
                }
            }
        }
        for (int sx = minX; sx <= maxX; sx += 4) {
            for (int sz = minZ; sz <= maxZ; sz += 4) {
                BlockPos sample = new BlockPos(sx, origin.getY(), sz);
                if (!level.getWorldBorder().isWithinBounds(sample) || !level.mayInteract(player, sample)) {
                    player.displayClientMessage(Component.translatable("message.blacklight.rts.build_out_of_range"), true);
                    return;
                }
            }
        }
        BlockPos[] corners = {
                origin,
                new BlockPos(maxX, origin.getY(), minZ),
                new BlockPos(minX, origin.getY(), maxZ),
                farCorner
        };
        for (BlockPos corner : corners) {
            if (!level.getWorldBorder().isWithinBounds(corner) || !level.mayInteract(player, corner)) {
                player.displayClientMessage(Component.translatable("message.blacklight.rts.build_out_of_range"), true);
                return;
            }
        }

        var sys = MilitaryConstructionSystem.get(level);
        if (!creativeOp) {
            // Count ALL non-crisis survival sites (including completed) to permanently defeat free block-eviction farming!
            long nonCrisisTotal = sys.allSites().stream().filter(s -> !s.crisisManaged).count();
            if (nonCrisisTotal >= MAX_NON_CRISIS_SITES_SURVIVAL) {
                player.displayClientMessage(Component.translatable("message.blacklight.rts.build_limit"), true);
                return;
            }
        }
        int beforeSites = sys.allSites().size();
        var site = sys.scheduleSite(level, kind, origin, false, true);
        if (site == null) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.build_limit"), true);
            return;
        }
        if (sys.allSites().size() <= beforeSites) {
            // Existing site within 4 blocks: do not burn Survival cooldown on duplicate click!
            return;
        }
        if (!creativeOp) BUILD_COOLDOWNS.put(player.getUUID(), now + SURVIVAL_BUILD_COOLDOWN);
        level.playSound(null, origin, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.9F, 1.15F);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                origin.getX() + kind.widthX * 0.5, origin.getY() + 1.5, origin.getZ() + kind.depthZ * 0.5,
                16, kind.widthX * 0.35, 0.6, kind.depthZ * 0.35, 0.02);
        player.displayClientMessage(Component.translatable("message.blacklight.rts.build_dispatched",
                Component.translatable("blueprint.blacklight." + kind.commandId), origin.getX(), origin.getY(), origin.getZ()), true);
    }

    private static void handleSupport(ServerPlayer player, ServerLevel level, BlockPos targetPos, String key, int survivalCooldown) {
        if (!inRangeAndLoaded(player, level, targetPos, MAX_ORDER_RANGE)) return;
        long now = level.getGameTime();
        int remSec = remainingSupportCooldownSec(player, key, now);
        if (remSec > 0) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.support_cooldown", remSec), true);
            return;
        }
        int groundY = resolveGroundY(level, targetPos);
        Vec3 strikePos = new Vec3(targetPos.getX() + 0.5, groundY + 0.1, targetPos.getZ() + 0.5);
        boolean watch = isBlackwatchCommander(player);
        boolean ok = switch (key) {
            case "artillery" -> ArtilleryFireSupport.scheduleArtilleryBarrage(level, strikePos, watch, player, 3) > 0;
            case "a10" -> ArtilleryFireSupport.scheduleTheaterA10Strafe(level, strikePos, player.getLookAngle(), watch, player) > 0;
            case "f35" -> ArtilleryFireSupport.scheduleTheaterF35Jdam(level, strikePos, watch, player);
            case "naval" -> ArtilleryFireSupport.scheduleNavalSalvo(level, strikePos, watch, player) > 0;
            case "airdrop" -> ArtilleryFireSupport.scheduleTacticalAirdrop(level, strikePos, watch, player);
            case "moab" -> ArtilleryFireSupport.scheduleThermobaricMoab(level, strikePos, watch, player);
            case "convoy" -> ArmoredConvoySystem.launchConvoy(player, level, targetPos, watch);
            case "uav" -> spawnStrikeUav(level, strikePos, player);
            default -> false;
        };
        if (ok) {
            markSupportCooldown(player, key, now, survivalCooldown);
            player.displayClientMessage(Component.translatable("message.blacklight.rts.support_" + key), true);
        } else if ("airdrop".equals(key) || "moab".equals(key) || "convoy".equals(key) || "uav".equals(key)) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.support_denied_busy"), true);
            level.playSound(null, player.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7F, 0.75F);
        }
    }

    private static boolean spawnStrikeUav(ServerLevel level, Vec3 targetPos, ServerPlayer player) {
        int existing = level.getEntitiesOfClass(MilitaryAttackUav.class,
                new AABB(targetPos, targetPos).inflate(128.0), LivingEntity::isAlive).size();
        if (existing >= 3) return false;
        Vec3 spawnPos = targetPos.add(0.0, 32.0, 0.0);
        BlockPos bp = BlockPos.containing(spawnPos);
        if (level.isOutsideBuildHeight(bp) || !level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp)) return false;
        var uav = EncounterEntities.STRIKE_UAV.get().create(level);
        if (uav == null) return false;
        uav.setPos(spawnPos);
        if (!level.noCollision(uav)) return false;
        uav.assignHome(spawnPos, player.getUUID());
        uav.getPersistentData().putUUID("BlacklightStrikeUavOwner", player.getUUID());
        uav.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
        return level.addFreshEntity(uav);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        LAST_ORDER_TICK.clear();
        SUPPORT_COOLDOWNS.clear();
        BUILD_COOLDOWNS.clear();
        VEHICLE_ORDERS.clear();
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            LAST_ORDER_TICK.remove(p.getUUID());
            // Prune only expired cooldowns so players cannot bypass survival cooldowns via instant relog
            long now = p.serverLevel().getGameTime();
            BUILD_COOLDOWNS.entrySet().removeIf(entry -> entry.getValue() <= now);
            SUPPORT_COOLDOWNS.values().forEach(m -> m.entrySet().removeIf(e -> e.getValue() <= now));
            SUPPORT_COOLDOWNS.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var map = VEHICLE_ORDERS.get(level);
        if (map == null || map.isEmpty()) return;
        long now = level.getGameTime();
        Iterator<Map.Entry<UUID, VehicleMoveOrder>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            var order = it.next().getValue();
            if (now >= order.expiresAt) { it.remove(); continue; }
            Entity e = level.getEntity(order.vehicleId);
            if (!(e instanceof MilitaryVehicle v) || v.isRemoved() || v.health() <= 0 || !v.engineRunning() || v.controlLocked() || v.emplacement()
                    || v.getPassengers().stream().anyMatch(Player.class::isInstance)) {
                it.remove();
                continue;
            }
            if (order.attackMove) {
                if (now < order.haltUntil) continue;
                if (now % 8L == 0L && VehicleThreatBridge.find(v).isPresent()) {
                    // Hold steady for 1.0s while engaging sighted enemies during Attack-Move!
                    order.haltUntil = now + 20L;
                    continue;
                }
            }
            Vec3 delta = order.target.subtract(v.position());
            double horizSq = delta.x * delta.x + delta.z * delta.z;
            if (horizSq <= 3.5 * 3.5) {
                it.remove();
                continue;
            }
            float desiredYaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(delta.x, delta.z)));
            float yawDiff = Mth.wrapDegrees(desiredYaw - v.getYRot());
            float yawStep = Mth.clamp(yawDiff, -4.5F, 4.5F);
            double speed = Math.abs(yawDiff) > 45.0F ? 0.04 : v.definition().maxSpeed() * 0.85;
            Vec3 beforePos = v.position();
            float beforeYaw = v.getYRot();
            v.moveVehicle(speed, yawStep);
            boolean madeProgress = Math.abs(yawDiff) > 45.0F
                    ? (Math.abs(Mth.wrapDegrees(v.getYRot() - beforeYaw)) >= 0.5F || v.position().distanceToSqr(beforePos) >= 1e-4)
                    : v.position().distanceToSqr(beforePos) >= 1e-4;
            if (!madeProgress) {
                if (++order.stuckTicks >= 24) it.remove();
            } else {
                order.stuckTicks = 0;
            }
        }
    }
}
