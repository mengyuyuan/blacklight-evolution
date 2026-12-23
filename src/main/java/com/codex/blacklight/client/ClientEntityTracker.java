package com.codex.blacklight.client;

import com.codex.blacklight.combat.BlockThrowSystem;
import com.codex.blacklight.entity.ThrownBlock;
import com.codex.blacklight.entity.BlacklightHydra;
import com.codex.blacklight.entity.TendrilWebEntity;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.entity.GreeneProjectile;
import com.codex.blacklight.entity.MilitaryUav;
import com.codex.blacklight.entity.MilitaryVehicle;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Centralized per-type client entity index eliminating repeated full-world entity scans. */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ClientEntityTracker {
    private static ClientLevel trackedLevel;
    private static final Set<ThrownBlock> CARRIED_BLOCKS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<TendrilWebEntity> WEBS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final java.util.List<LivingEntity> BOMB_HOSTS = new java.util.ArrayList<>();
    private static long bombTick = Long.MIN_VALUE;
    private static final Set<LivingEntity> LIVING = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<BlacklightHydra> HYDRAS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<GreeneProjectile> GREENE_PROJECTILES = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<BlackwatchHelicopter> HELICOPTERS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<MilitaryUav> UAVS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<MilitaryVehicle> VEHICLES = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<BlacklightInfectedHost> HOSTS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<EncounterMob> ENCOUNTER_MOBS = Collections.newSetFromMap(new IdentityHashMap<>());

    private ClientEntityTracker() {}

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() || !Minecraft.getInstance().isSameThread()) return;
        if (event.getLevel() instanceof ClientLevel level) {
            ensureLevel(level);
            track(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() || !Minecraft.getInstance().isSameThread()) return;
        if (event.getLevel() == trackedLevel) {
            untrack(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() == trackedLevel) {
            clearClientState();
        }
    }

    public static void clearClientState() {
        trackedLevel = null;
        clearSets();
    }

    private static void clearSets() {
        CARRIED_BLOCKS.clear();
        BlockThrowSystem.clientBlockInventory(null,false);
        LIVING.clear();
        WEBS.clear();
        BOMB_HOSTS.clear();
        bombTick = Long.MIN_VALUE;
        HYDRAS.clear();
        GREENE_PROJECTILES.clear();
        HELICOPTERS.clear();
        UAVS.clear();
        VEHICLES.clear();
        HOSTS.clear();
        ENCOUNTER_MOBS.clear();
    }

    private static void ensureLevel(ClientLevel level) {
        if (trackedLevel == level) return;
        clearSets();
        trackedLevel = level;
        if (level != null) {
            for (Entity entity : level.entitiesForRendering()) {
                track(entity);
            }
            BlockThrowSystem.clientBlockInventory(level,CARRIED_BLOCKS.isEmpty());
        }
    }

    private static void track(Entity entity) {
        if (entity instanceof ThrownBlock block && CARRIED_BLOCKS.add(block) && CARRIED_BLOCKS.size()==1)
            BlockThrowSystem.clientBlockInventory(trackedLevel,false);
        if (entity instanceof LivingEntity living && LIVING.add(living)) bombTick = Long.MIN_VALUE;
        if (entity instanceof TendrilWebEntity web) WEBS.add(web);
        if (entity instanceof BlacklightHydra hydra) HYDRAS.add(hydra);
        if (entity instanceof GreeneProjectile proj) GREENE_PROJECTILES.add(proj);
        if (entity instanceof BlackwatchHelicopter heli) HELICOPTERS.add(heli);
        if (entity instanceof MilitaryUav uav) UAVS.add(uav);
        if (entity instanceof MilitaryVehicle vehicle) VEHICLES.add(vehicle);
        if (entity instanceof BlacklightInfectedHost host) HOSTS.add(host);
        if (entity instanceof EncounterMob boss) ENCOUNTER_MOBS.add(boss);
    }

    private static void untrack(Entity entity) {
        if (entity instanceof ThrownBlock block && CARRIED_BLOCKS.remove(block) && CARRIED_BLOCKS.isEmpty())
            BlockThrowSystem.clientBlockInventory(trackedLevel,true);
        if (entity instanceof LivingEntity living && LIVING.remove(living)) bombTick = Long.MIN_VALUE;
        if (entity instanceof TendrilWebEntity web) WEBS.remove(web);
        if (entity instanceof BlacklightHydra hydra) HYDRAS.remove(hydra);
        if (entity instanceof GreeneProjectile proj) GREENE_PROJECTILES.remove(proj);
        if (entity instanceof BlackwatchHelicopter heli) HELICOPTERS.remove(heli);
        if (entity instanceof MilitaryUav uav) UAVS.remove(uav);
        if (entity instanceof MilitaryVehicle vehicle) VEHICLES.remove(vehicle);
        if (entity instanceof BlacklightInfectedHost host) HOSTS.remove(host);
        if (entity instanceof EncounterMob boss) ENCOUNTER_MOBS.remove(boss);
    }

    public static Collection<TendrilWebEntity> webs(ClientLevel level) {
        ensureLevel(level);
        return WEBS;
    }

    /** Attachments arrive on living entities. Scan once per tick, then check only
     * marked hosts during each render pass so cancellation is immediate. */
    public static Collection<LivingEntity> bombHosts(ClientLevel level) {
        if (level == null) return Set.of();
        ensureLevel(level);
        long now = level.getGameTime();
        if (bombTick != now) {
            BOMB_HOSTS.clear();
            for (var living : LIVING) {
                if (!living.isRemoved() && ModAttachments.peekData(living, ModAttachments.BIO_BOMB_HOST, 0L) != 0L)
                    BOMB_HOSTS.add(living);
            }
            bombTick = now;
        }
        return BOMB_HOSTS;
    }

    public static Collection<LivingEntity> living(ClientLevel level) {
        if (level == null) return Set.of();
        ensureLevel(level);
        return LIVING;
    }

    public static Collection<BlacklightHydra> hydras(ClientLevel level) {
        if (level == null) return Set.of();
        ensureLevel(level);
        return HYDRAS;
    }

    public static Collection<GreeneProjectile> greeneProjectiles(ClientLevel level) {
        if (level == null) return Set.of();
        ensureLevel(level);
        return GREENE_PROJECTILES;
    }

    /** Check the tracked aircraft before doing any spatial work. Rendering a platoon
     * used to run one 80-block entity query per soldier, including each shadow pass. */
    public static boolean rappelling(com.codex.blacklight.entity.MilitarySoldier soldier) {
        if (!(soldier.level() instanceof ClientLevel level))
            return com.codex.blacklight.military.aircraft.HelicopterRappel.clientActive(soldier);
        ensureLevel(level);
        if (HELICOPTERS.isEmpty()) return false;
        int id = soldier.getId();
        for (var craft : HELICOPTERS) {
            if (craft.isRemoved() || craft.level() != level || craft.isSpectator()) continue;
            var data = craft.deploymentData();
            if (!data.contains("Troops", 11)) continue;
            for (int rider : data.getIntArray("Troops"))
                if (rider == id && craft.getBoundingBox().intersects(soldier.getBoundingBox().inflate(40))) return true;
        }
        return false;
    }

    public static Collection<BlackwatchHelicopter> helicopters(ClientLevel level) {
        if (level == null) return Set.of();
        ensureLevel(level);
        return HELICOPTERS;
    }

    public static Collection<MilitaryUav> uavs(ClientLevel level) {
        if (level == null) return Set.of();
        ensureLevel(level);
        return UAVS;
    }

    public static Collection<MilitaryVehicle> vehicles(ClientLevel level) {
        if (level == null) return Set.of();
        ensureLevel(level);
        return VEHICLES;
    }

    public static Collection<BlacklightInfectedHost> hosts(ClientLevel level) {
        if (level == null) return Set.of();
        ensureLevel(level);
        return HOSTS;
    }

    public static Collection<EncounterMob> encounterMobs(ClientLevel level) {
        if (level == null) return Set.of();
        ensureLevel(level);
        return ENCOUNTER_MOBS;
    }
}
