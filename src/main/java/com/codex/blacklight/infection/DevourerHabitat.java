package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.registry.ModBlocks;
import com.codex.blacklight.world.ColossalHiveLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.phys.AABB;

/** Physical nursery supply. Breaking nodes stops feeding; no hidden virtual energy source. */
public final class DevourerHabitat {
    public static final int REQUIRED_NODES = 2;
    private record Supply(long at, boolean canFeed, int mask) {}
    private static final java.util.Map<BlacklightInfectedHost, Supply> CACHE = new java.util.WeakHashMap<>();
    private DevourerHabitat() {}

    public static void clear(BlacklightInfectedHost host) { CACHE.remove(host); }
    public static void unload(ServerLevel level) { CACHE.keySet().removeIf(h -> h.level() == level); }
    public static void clearAll() { CACHE.clear(); }

    private static Supply sample(BlacklightInfectedHost host) {
        if (!(host.level() instanceof ServerLevel level)) return new Supply(0L, false, 0);
        long now = level.getGameTime();
        Supply cached = CACHE.get(host);
        if (cached != null && now >= cached.at() && now - cached.at() < 10L) return cached;
        int mask = computeNodeMask(host);
        boolean feed = computeCanFeed(host, mask);
        Supply next = new Supply(now, feed, mask);
        CACHE.put(host, next);
        return next;
    }

    /** Unknown supply must pause progression, never count as destruction. */
    public static boolean suppliesLoaded(BlacklightInfectedHost host) {
        if (!(host.level() instanceof ServerLevel level)) return false;
        BlockPos floor = DevourerFeedingSystem.home(host).below();
        if (!level.hasChunkAt(floor.offset(ColossalHiveLayout.CORE_X, ColossalHiveLayout.CORE_Y,
                ColossalHiveLayout.CORE_Z))) return false;
        for (int[] offset : ColossalHiveLayout.NUTRIENT_NODES)
            if (!level.hasChunkAt(floor.offset(offset[0], offset[1], offset[2]))) return false;
        return true;
    }

    public static int nodeMask(BlacklightInfectedHost host) {
        return sample(host).mask();
    }

    /** The active port is gameplay-critical even while the rest of the supply
     * network is cached. Never load terrain to validate a live feeding claim. */
    static boolean activePortPresent(BlacklightInfectedHost host,int index) {
        if (!(host.level() instanceof ServerLevel level) || index<0 || index>=ColossalHiveLayout.NUTRIENT_NODES.length) return false;
        BlockPos port=HiveFeedingMotion.node(DevourerFeedingSystem.home(host),index);
        var chunk=level.getChunkSource().getChunkNow(port.getX()>>4,port.getZ()>>4);
        if(chunk!=null&&chunk.getBlockState(port).is(ModBlocks.NUTRIENT_NODE.get()))return true;
        clear(host);
        return false;
    }

    private static int computeNodeMask(BlacklightInfectedHost host) {
        if (!(host.level() instanceof ServerLevel level) || !suppliesLoaded(host)) return 0;
        int mask = 0;
        for (int i=0;i<ColossalHiveLayout.NUTRIENT_NODES.length;i++)
            if (level.getBlockState(HiveFeedingMotion.node(DevourerFeedingSystem.home(host),i)).is(ModBlocks.NUTRIENT_NODE.get())) mask |= 1<<i;
        return mask;
    }

    public static int liveNodes(BlacklightInfectedHost host) {
        if (!(host.level() instanceof ServerLevel level) || !DevourerFeedingSystem.isDevourer(host)) return 0;
        BlockPos floor = DevourerFeedingSystem.home(host).below();
        int count = 0;
        for (int[] offset : ColossalHiveLayout.NUTRIENT_NODES) {
            BlockPos pos = floor.offset(offset[0], offset[1], offset[2]);
            if (level.hasChunkAt(pos) && level.getBlockState(pos).is(ModBlocks.NUTRIENT_NODE.get())) count++;
        }
        return count;
    }

    public static boolean canFeed(BlacklightInfectedHost host) {
        return sample(host).canFeed();
    }

    private static boolean computeCanFeed(BlacklightInfectedHost host, int mask) {
        if (!(host.level() instanceof ServerLevel level) || level.getDifficulty() == Difficulty.PEACEFUL
                || !host.isAlive() || !DevourerFeedingSystem.isDevourer(host) || Integer.bitCount(mask) < REQUIRED_NODES) return false;
        BlockPos home = DevourerFeedingSystem.home(host);
        return !level.getEntitiesOfClass(BlacklightHive.class, new AABB(home).inflate(48),
                hive -> hive.isAlive() && !hive.isNoAi() && !hive.isInvulnerable()
                        && hive.getPersistentData().getBoolean("BlacklightColossalHive")
                        && hive.getPersistentData().getLong("BlacklightHiveHome") == home.asLong()
                        && hive.distanceToSqr(home.getX()+.5, home.getY(), home.getZ()+.5) <= 48*48).isEmpty();
    }
}
