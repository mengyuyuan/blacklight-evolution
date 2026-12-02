package com.codex.blacklight.world;

import com.codex.blacklight.network.BestiarySyncPayload;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server-owned per-player combat encounter/kill ledger for the 3-Faction 3D Field Bestiary.
 * Persisted cleanly inside player PersistentData (survives death/respawn) and synced to client for medal display.
 */
@EventBusSubscriber(modid = "blacklight")
public final class BestiaryLedger {
    private static final String TAG_KEY = "BlacklightBestiaryKills";
    private static final java.util.Set<String> CATALOG_IDS = java.util.Set.of(
            "blacklight:military_soldier", "blacklight:military_heavy", "blacklight:military_officer",
            "blacklight:military_tank", "blacklight:military_apc", "blacklight:military_humvee",
            "blacklight:military_howitzer", "blacklight:military_air_defence", "blacklight:military_truck",
            "blacklight:strike_plane", "blacklight:strike_uav",
            "blacklight:blackwatch_soldier", "blacklight:blackwatch_heavy", "blacklight:blackwatch_commander",
            "blacklight:super_soldier", "blacklight:loiter_uav", "blacklight:blackwatch_helicopter",
            "blacklight:blackwatch_tank", "blacklight:blackwatch_apc", "blacklight:blackwatch_howitzer",
            "blacklight:blackwatch_air_defence",
            "blacklight:common_infected", "blacklight:infected_host", "blacklight:blacklight_stalker",
            "blacklight:blacklight_spitter", "blacklight:blacklight_brute", "blacklight:blacklight_hunter",
            "blacklight:flyer", "blacklight:spine_beast", "blacklight:reclaimer", "blacklight:lurker",
            "blacklight:relay_host", "blacklight:choir_arbiter", "blacklight:trail_seer",
            "blacklight:juggernaut", "blacklight:goliath", "blacklight:blacklight_hydra",
            "blacklight:blacklight_hive", "blacklight:elizabeth_greene", "blacklight:supreme_hunter");

    private BestiaryLedger() {}

    public static void syncTo(ServerPlayer player) {
        if (player == null) return;
        PacketDistributor.sendToPlayer(player, new BestiarySyncPayload(readMap(player)));
    }

    public static Map<String, Integer> readMap(ServerPlayer player) {
        Map<String, Integer> out = new LinkedHashMap<>();
        CompoundTag root = player.getPersistentData().getCompound(TAG_KEY);
        for (String key : root.getAllKeys()) {
            if (CATALOG_IDS.contains(key)) {
                out.put(key, Math.max(0, root.getInt(key)));
            }
        }
        return out;
    }

    /** Normalizes variant entity IDs onto their canonical BestiaryCatalog entry ID so kills always award medals truthfully. */
    public static String canonicalId(String rawId) {
        if (rawId == null) return "";
        return switch (rawId) {
            case "blacklight:patrol_fighter" -> "blacklight:strike_plane";
            case "blacklight:military_field_gun" -> "blacklight:military_howitzer";
            case "blacklight:blackwatch_field_gun" -> "blacklight:blackwatch_howitzer";
            case "blacklight:military_flak_post" -> "blacklight:military_air_defence";
            case "blacklight:blackwatch_flak_post" -> "blacklight:blackwatch_air_defence";
            case "blacklight:military_team_leader", "blacklight:military_commander" -> "blacklight:military_officer";
            case "blacklight:blackwatch_team_leader", "blacklight:blackwatch_officer" -> "blacklight:blackwatch_commander";
            case "blacklight:blackwatch_humvee" -> "blacklight:military_humvee";
            case "blacklight:blackwatch_truck" -> "blacklight:military_truck";
            default -> rawId;
        };
    }

    public static void recordKill(ServerPlayer player, String entityId) {
        String id = canonicalId(entityId);
        if (player == null || !CATALOG_IDS.contains(id)) return;
        CompoundTag root = player.getPersistentData().getCompound(TAG_KEY);
        int next = Math.min(99999, root.getInt(id) + 1);
        root.putInt(id, next);
        player.getPersistentData().put(TAG_KEY, root);
        syncTo(player);
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.isCanceled()) return;
        LivingEntity victim = event.getEntity();
        if (victim == null || victim.level().isClientSide) return;
        // Never allow farming kill medals from temporary projection Flyers or Drone Recon pods!
        var pdata = victim.getPersistentData();
        if (pdata.getBoolean(com.codex.blacklight.swarm.FlyerProjectionServer.TEMP_SUMMON_TAG)) return;
        if (pdata.hasUUID(com.codex.blacklight.military.DroneReconServer.POD_OWNER_TAG)) return;
        if (pdata.hasUUID("BlacklightStrikeUavOwner")) return;
        if (pdata.getBoolean("BlacklightAirdropQrf")) return;
        if (pdata.getBoolean(com.codex.blacklight.military.FieldMedicalEvacSystem.TAG_HOSPITAL_AMBULANCE)) return;
        if (pdata.getBoolean(com.codex.blacklight.military.ArmoredConvoySystem.TAG_CONVOY_ASSET)) return;
        if (pdata.hasUUID(com.codex.blacklight.military.logistics.TheaterLogisticsNetwork.TAG_LOGISTICS_SHIPMENT)) return;
        if (victim instanceof com.codex.blacklight.city.CityResident) return;
        if (com.codex.blacklight.city.UrbanTrafficDisasterSystem.isTrafficSoldier(victim)) return;
        if (pdata.getBoolean(com.codex.blacklight.military.ArmoredConvoySystem.TAG_CONVOY_AMBUSH)) return;
        var key = BuiltInRegistries.ENTITY_TYPE.getKey(victim.getType());
        if (key == null || !"blacklight".equals(key.getNamespace())) return;
        String id = key.toString();
        if (event.getSource().getEntity() instanceof ServerPlayer killer) {
            recordKill(killer, id);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) syncTo(p);
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer oldP && event.getEntity() instanceof ServerPlayer newP) {
            CompoundTag data = oldP.getPersistentData().getCompound(TAG_KEY);
            if (!data.isEmpty()) {
                newP.getPersistentData().put(TAG_KEY, data.copy());
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) syncTo(p);
    }
}
