package com.codex.blacklight.military;

import com.codex.blacklight.city.CommandAccess;
import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.city.MilitaryConstructionSystem;
import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.MilitaryAttackUav;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import com.codex.blacklight.network.MilitaryRtsOrderPayload;
import com.codex.blacklight.registry.EncounterEntities;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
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
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Server-authoritative Military Commander 3D RTS command engine:
 * - Combined-arms front-line formation sorting (Armor front / Infantry mid / SPG+AA+Logistics rear)
 * - Active AI vehicle driving toward RTS waypoints
 * - Live RTS Combat Engineer modern fortification placement (MG Bunker / Checkpoint / Hospital / Evac Camp)
 * - Tactical fire/air/naval support call-ins (Curved Artillery / A-10C / F-35A / MQ-9 / DDG-79)
 */
@EventBusSubscriber(modid = "blacklight")
public final class MilitaryRtsServer {
    public static final double MAX_ORDER_RANGE = 160.0;
    public static final double MAX_BUILD_RANGE = 128.0;

    private static final Map<UUID, Long> LAST_ORDER_TICK = new HashMap<>();
    private static final Map<UUID, Map<String, Long>> SUPPORT_COOLDOWNS = new HashMap<>();

    private record VehicleMoveOrder(UUID vehicleId, Vec3 target, long expiresAt) {}
    private static final Map<ServerLevel, Map<UUID, VehicleMoveOrder>> VEHICLE_ORDERS = new WeakHashMap<>();

    /** Combined-arms echelon role used to auto-sort RTS defense lines: front Armor, mid Infantry, rear Fire/AA/Support. */
    public enum Echelon { ARMOR_FRONT, INFANTRY_MID, SUPPORT_REAR }

    public record FormationSlot(int unitId, Echelon echelon, BlockPos pos) {}

    private MilitaryRtsServer() {}

    /** Pure headless-testable authority gate: Disguised Officer OR Creative/OP Director mode. */
    public static boolean canCommandMilitaryRts(ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) return false;
        return CommandAccess.wearingOfficer(player)
                || (player.isCreative() && player.hasPermissions(2));
    }

    /** Pure headless-testable combined-arms formation solver: Armor front (+3m fwd), Infantry mid (0m), SPG/AA rear (-5m back). */
    public static List<FormationSlot> planCombinedArmsLine(
            BlockPos start, BlockPos end, List<Integer> armorIds, List<Integer> infantryIds, List<Integer> supportIds) {
        if (start == null) return List.of();
        BlockPos finish = end == null ? start : end;
        double dx = finish.getX() - start.getX();
        double dz = finish.getZ() - start.getZ();
        double len = Math.hypot(dx, dz);
        double dirX = len > 1e-3 ? dx / len : 1.0;
        double dirZ = len > 1e-3 ? dz / len : 0.0;
        // Perpendicular normal facing the threat (left-hand normal of drag vector)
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
            player.displayClientMessage(Component.translatable("message.blacklight.rts.military_auth_required"), true);
            return;
        }
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        Long last = LAST_ORDER_TICK.get(player.getUUID());
        if (last != null && now >= last && now - last < 2L) return;
        LAST_ORDER_TICK.put(player.getUUID(), now);

        switch (payload.action()) {
            case "move", "formation_line" -> handleFormationOrder(player, level, payload);
            case "hold" -> handleHoldOrder(player, level, payload);
            case "attack" -> handleFocusAttackOrder(player, level, payload);
            case "build_site" -> handleBuildSiteOrder(player, level, payload);
            case "support_artillery" -> handleSupport(player, level, payload.startPos(), "artillery", 140);
            case "support_a10" -> handleSupport(player, level, payload.startPos(), "a10", 180);
            case "support_f35" -> handleSupport(player, level, payload.startPos(), "f35", 220);
            case "support_uav" -> handleSupport(player, level, payload.startPos(), "uav", 200);
            case "support_naval" -> handleSupport(player, level, payload.startPos(), "naval", 200);
            default -> {}
        }
    }

    private static boolean inRangeAndLoaded(ServerPlayer player, ServerLevel level, BlockPos pos, double maxRange) {
        if (pos == null) return false;
        if (!level.getWorldBorder().isWithinBounds(pos) || !level.hasChunkAt(pos)) return false;
        return player.position().distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= maxRange * maxRange;
    }

    private static void handleFormationOrder(ServerPlayer player, ServerLevel level, MilitaryRtsOrderPayload payload) {
        if (!inRangeAndLoaded(player, level, payload.startPos(), MAX_ORDER_RANGE)) return;
        BlockPos endPos = inRangeAndLoaded(player, level, payload.endPos(), MAX_ORDER_RANGE)
                ? payload.endPos() : payload.startPos();

        List<Integer> armorIds = new ArrayList<>();
        List<Integer> infantryIds = new ArrayList<>();
        List<Integer> supportIds = new ArrayList<>();
        for (int id : payload.selectedUnits()) {
            Entity e = level.getEntity(id);
            if (e == null || !e.isAlive() || e.isRemoved()) continue;
            if (e.distanceToSqr(player) > MAX_ORDER_RANGE * MAX_ORDER_RANGE) continue;
            if (e instanceof MilitarySoldier s && !BlacklightInfectionSystem.isInfected(s) && s.tacticsAvailable()) {
                infantryIds.add(id);
            } else if (e instanceof MilitaryVehicle v && v.health() > 0 && !v.controlLocked() && v.playerOwner() == null) {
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
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, slot.pos().getX(), slot.pos().getZ());
            BlockPos ground = new BlockPos(slot.pos().getX(), y, slot.pos().getZ());
            Entity e = level.getEntity(slot.unitId());
            if (e instanceof MilitarySoldier s) {
                s.holdDistrictSlot(ground, false);
                MilitaryFormationSystem.navigate(s, ground.getBottomCenter(), 1.05);
                ordered++;
            } else if (e instanceof MilitaryVehicle v && !v.emplacement()) {
                vehicleMap.put(v.getUUID(), new VehicleMoveOrder(v.getUUID(), ground.getBottomCenter(), now + 320L));
                ordered++;
            }
        }
        if (ordered > 0) {
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                    payload.startPos().getX() + 0.5, payload.startPos().getY() + 1.0, payload.startPos().getZ() + 0.5,
                    8, 0.8, 0.2, 0.8, 0.02);
            player.displayClientMessage(Component.translatable("message.blacklight.rts.military_ordered", ordered), true);
        }
    }

    private static void handleHoldOrder(ServerPlayer player, ServerLevel level, MilitaryRtsOrderPayload payload) {
        int count = 0;
        var vehicleMap = VEHICLE_ORDERS.get(level);
        for (int id : payload.selectedUnits()) {
            Entity e = level.getEntity(id);
            if (e == null || !e.isAlive() || e.distanceToSqr(player) > MAX_ORDER_RANGE * MAX_ORDER_RANGE) continue;
            if (e instanceof MilitarySoldier s && !BlacklightInfectionSystem.isInfected(s)) {
                s.holdDistrictSlot(s.blockPosition(), false);
                s.getNavigation().stop();
                count++;
            } else if (e instanceof MilitaryVehicle v && vehicleMap != null) {
                vehicleMap.remove(v.getUUID());
                count++;
            }
        }
        if (count > 0) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.military_hold", count), true);
        }
    }

    private static void handleFocusAttackOrder(ServerPlayer player, ServerLevel level, MilitaryRtsOrderPayload payload) {
        Entity rawTarget = level.getEntity(payload.targetEntityId());
        if (!(rawTarget instanceof LivingEntity target) || !target.isAlive() || target.isRemoved()) return;
        if (!BlacklightInfectionSystem.isInfected(target) && !(target instanceof BlacklightHive)) return;
        if (target.distanceToSqr(player) > MAX_ORDER_RANGE * MAX_ORDER_RANGE) return;

        // Publish to BOTH Regular & Blackwatch ReconFireNet so artillery, tanks, MQ-9s, and infantry converge fire!
        ReconFireNet.publish(level, target, false, player.getUUID(), 96);
        ReconFireNet.publish(level, target, true, player.getUUID(), 96);

        int count = 0;
        for (int id : payload.selectedUnits()) {
            Entity e = level.getEntity(id);
            if (e == null || !e.isAlive() || e.distanceToSqr(player) > MAX_ORDER_RANGE * MAX_ORDER_RANGE) continue;
            if (e instanceof MilitarySoldier s && !BlacklightInfectionSystem.isInfected(s) && s.tacticsAvailable()) {
                s.setTarget(target);
                count++;
            } else if (e instanceof MilitaryVehicle v && v.health() > 0) {
                com.codex.blacklight.military.vehicle.VehicleThreatBridge.engage(v, target);
                count++;
            }
        }
        level.sendParticles(ParticleTypes.FLAME, target.getX(), target.getY() + target.getBbHeight() + 0.5, target.getZ(), 10, 0.4, 0.3, 0.4, 0.04);
        player.displayClientMessage(Component.translatable("message.blacklight.rts.military_focus", Math.max(1, count), target.getDisplayName()), true);
    }

    private static void handleBuildSiteOrder(ServerPlayer player, ServerLevel level, MilitaryRtsOrderPayload payload) {
        if (!inRangeAndLoaded(player, level, payload.startPos(), MAX_BUILD_RANGE)) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.build_out_of_range"), true);
            return;
        }
        if (!level.mayInteract(player, payload.startPos())) return;
        BlueprintKind[] kinds = BlueprintKind.values();
        int idx = payload.param();
        if (idx < 0 || idx >= kinds.length) return;
        BlueprintKind kind = kinds[idx];

        // Snap site origin cleanly to terrain surface
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, payload.startPos().getX(), payload.startPos().getZ());
        BlockPos origin = new BlockPos(payload.startPos().getX() - kind.widthX / 2, surfaceY, payload.startPos().getZ() - kind.depthZ / 2);
        if (!level.hasChunkAt(origin) || !level.getWorldBorder().isWithinBounds(origin)) return;

        var sys = MilitaryConstructionSystem.get(level);
        var site = sys.scheduleSite(level, kind, origin, false, true);
        if (site == null) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.build_limit"), true);
            return;
        }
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
        var cdMap = SUPPORT_COOLDOWNS.computeIfAbsent(player.getUUID(), k -> new HashMap<>());
        long readyAt = cdMap.getOrDefault(key, 0L);
        int cd = player.isCreative() ? 30 : survivalCooldown;
        if (now < readyAt) {
            int remSec = Math.max(1, (int) Math.ceil((readyAt - now) / 20.0));
            player.displayClientMessage(Component.translatable("message.blacklight.rts.support_cooldown", remSec), true);
            return;
        }
        int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, targetPos.getX(), targetPos.getZ());
        Vec3 strikePos = new Vec3(targetPos.getX() + 0.5, groundY + 0.1, targetPos.getZ() + 0.5);
        boolean watch = false;
        boolean ok = switch (key) {
            case "artillery" -> ArtilleryFireSupport.scheduleArtilleryBarrage(level, strikePos, watch, player, 3) > 0;
            case "a10" -> ArtilleryFireSupport.scheduleA10Strafe(level, strikePos, player.getLookAngle(), watch, player) > 0;
            case "f35" -> ArtilleryFireSupport.scheduleF35Jdam(level, strikePos, watch, player);
            case "naval" -> ArtilleryFireSupport.scheduleNavalSalvo(level, strikePos, watch, player) > 0;
            case "uav" -> spawnStrikeUav(level, strikePos, player);
            default -> false;
        };
        if (ok) {
            cdMap.put(key, now + cd);
            player.displayClientMessage(Component.translatable("message.blacklight.rts.support_" + key), true);
        }
    }

    private static boolean spawnStrikeUav(ServerLevel level, Vec3 targetPos, ServerPlayer player) {
        int existing = level.getEntitiesOfClass(MilitaryAttackUav.class,
                new AABB(targetPos, targetPos).inflate(128.0), LivingEntity::isAlive).size();
        if (existing >= 3) return false;
        var uav = EncounterEntities.STRIKE_UAV.get().create(level);
        if (uav == null) return false;
        Vec3 spawnPos = targetPos.add(0.0, 32.0, 0.0);
        uav.setPos(spawnPos);
        uav.assignHome(spawnPos, player.getUUID());
        return level.addFreshEntity(uav);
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
            if (now >= order.expiresAt()) { it.remove(); continue; }
            Entity e = level.getEntity(order.vehicleId());
            if (!(e instanceof MilitaryVehicle v) || v.isRemoved() || v.health() <= 0 || v.controlLocked() || v.emplacement()) {
                it.remove();
                continue;
            }
            if (v.occupant(VehicleDefinition.Job.DRIVER) instanceof ServerPlayer) {
                it.remove();
                continue;
            }
            Vec3 delta = order.target().subtract(v.position());
            double horizSq = delta.x * delta.x + delta.z * delta.z;
            if (horizSq <= 3.5 * 3.5) {
                it.remove();
                continue;
            }
            float desiredYaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(delta.x, delta.z)));
            float yawDiff = Mth.wrapDegrees(desiredYaw - v.getYRot());
            float yawStep = Mth.clamp(yawDiff, -4.5F, 4.5F);
            double speed = Math.abs(yawDiff) > 45.0F ? 0.04 : v.definition().maxSpeed() * 0.85;
            v.moveVehicle(speed, yawStep);
        }
    }
}
