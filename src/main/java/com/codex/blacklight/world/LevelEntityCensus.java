package com.codex.blacklight.world;

import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.InfectionEcology;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Shared short-TTL per-dimension entity census to avoid scanning {@code level.getAllEntities()}
 * multiple times per second across outbreak, city population, and military maintenance systems.
 */
@Mod.EventBusSubscriber(modid = "blacklight")
public final class LevelEntityCensus {
    private static final long TTL_TICKS = 10L;

    public static final class Snapshot {
        public final long gameTime;
        // Stationary hives are sources, not occupants of either mobile population pool.
        public int totalMobs;
        public int infectedMobs;
        public final List<MilitarySoldier> soldiers = new ArrayList<>();
        public final List<Mob> infected = new ArrayList<>();
        public final List<BlacklightHive> hives = new ArrayList<>();

        Snapshot(long gameTime) {
            this.gameTime = gameTime;
        }

        private void add(Mob mob) {
            // A player's body/aim helper is not an ambient spawn or a second garrison member.
            if (com.codex.blacklight.disguise.MorphBodyManager.isAnyMorphProxy(mob)) return;
            if (mob instanceof BlacklightHive hive) {
                hives.add(hive);
                return;
            }
            totalMobs++;
            if (BlacklightInfectionSystem.isInfected(mob)) {
                infected.add(mob);
                infectedMobs++;
            }
            if (mob instanceof MilitarySoldier soldier && !soldier.isRemoved()) soldiers.add(soldier);
        }
    }

    private static final Map<ServerLevel, Snapshot> CACHE = new WeakHashMap<>();

    private LevelEntityCensus() {}

    public static Snapshot get(ServerLevel level) {
        long now = level.getGameTime();
        Snapshot cached = CACHE.get(level);
        if (cached != null && now >= cached.gameTime && now - cached.gameTime < TTL_TICKS) {
            return cached;
        }
        Snapshot snapshot = new Snapshot(now);
        for (var entity : level.getAllEntities()) {
            if (entity instanceof Mob mob && mob.isAlive()) snapshot.add(mob);
        }
        CACHE.put(level, snapshot);
        return snapshot;
    }

    /**
     * An in-place conversion has no join event. Publish it immediately so the
     * next exposure in this tick sees the consumed slot. Unpublished mobs are
     * accounted for by join() after the pending reservation has been checked.
     */
    public static void recordConversion(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || mob.isRemoved() || !mob.isAlive() || level.getEntity(mob.getUUID()) != mob) return;
        Snapshot cached = CACHE.get(level);
        if (cached == null || mob instanceof BlacklightHive
                || com.codex.blacklight.disguise.MorphBodyManager.isAnyMorphProxy(mob)
                || !BlacklightInfectionSystem.isInfected(mob)) return;
        long elapsed = level.getGameTime() - cached.gameTime;
        if (elapsed >= 0 && elapsed < TTL_TICKS && !cached.infected.contains(mob)) {
            cached.infected.add(mob);
            cached.infectedMobs++;
        }
    }

    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void join(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !(event.getEntity() instanceof Mob mob) || !mob.isAlive()) return;
        Snapshot cached = CACHE.get(level);
        if (cached == null) return;
        long now = level.getGameTime();
        if (now < cached.gameTime || now - cached.gameTime >= TTL_TICKS) {
            CACHE.remove(level);
            return;
        }
        cached.add(mob);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            CACHE.remove(level);
            InfectionEcology.unload(level);
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        CACHE.clear();
        InfectionEcology.clearAll();
    }
}
