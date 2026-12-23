package com.codex.blacklight.infection;

import java.util.ArrayList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

/** Hard crowd limits around players and per chunk, plus slow trimming of idle ambient spawns far from everyone. */
public final class PopulationGuard {
    private PopulationGuard(){}
    public static final String AMBIENT="blacklight:outbreak_spawn";
    static boolean below(int count,int cap){return cap<=0||count<cap;}
    /** Only unnamed, idle natural births that no player is near may be removed. */
    static boolean trimmable(boolean ambient,boolean named,boolean hasTarget,boolean passenger,double nearestPlayerSq,int trimDistance){
        return ambient&&!named&&!hasTarget&&!passenger&&nearestPlayerSq>(double)trimDistance*trimDistance;
    }
    static boolean occupant(Mob mob) {
        return mob.isAlive() && !(mob instanceof com.codex.blacklight.entity.BlacklightHive)
                && !com.codex.blacklight.disguise.MorphBodyManager.isAnyMorphProxy(mob);
    }
    static boolean infected(Mob mob) {
        return occupant(mob) && BlacklightInfectionSystem.isInfected(mob);
    }
    /** Stop on the deciding entity. Below the limit the result remains complete,
     * including native infections and excluding hives, dead mobs and player proxies. */
    static ArrayList<Mob> infectedUpTo(ServerLevel level, AABB area, int limit) {
        var result = new ArrayList<Mob>(Math.min(16,Math.max(0,limit)));
        if (limit > 0)
            level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(Mob.class),
                    area, PopulationGuard::infected, result, limit);
        return result;
    }

    static boolean room(ServerLevel level, AABB area, int remaining) {
        return remaining > 0 && infectedUpTo(level,area,remaining).size() < remaining;
    }

    public static boolean allowsPlayerCrowd(ServerLevel level,net.minecraft.core.BlockPos pos){
        double spawnMult=OutbreakData.spawnRateMultiplier(level);
        if(spawnMult<=0.0D)return false;
        int rawCrowd=OutbreakConfig.PLAYER_CROWD_CAP.get();
        int crowdCap=rawCrowd<=0?0:OutbreakData.scaleCap(rawCrowd,spawnMult);
        if(crowdCap<=0)return true;
        var centre=pos.getCenter();
        for(Player player:level.players()){
            if(player.isSpectator()||player.distanceToSqr(centre)>64*64)continue;
            if(!room(level,player.getBoundingBox().inflate(48),crowdCap))return false;
        }
        return true;
    }
    public static boolean allows(ServerLevel level,net.minecraft.core.BlockPos pos){
        double spawnMult=OutbreakData.spawnRateMultiplier(level);
        if(spawnMult<=0.0D)return false;
        int rawChunk=OutbreakConfig.CHUNK_CAP.get();
        int chunkCap=rawChunk<=0?0:OutbreakData.scaleCap(rawChunk,spawnMult);
        if(chunkCap<=0)return allowsPlayerCrowd(level,pos);
        int cx=pos.getX()>>4,cz=pos.getZ()>>4;
        var chunk=new AABB(cx<<4,level.getMinBuildHeight(),cz<<4,(cx<<4)+16,level.getMaxBuildHeight(),(cz<<4)+16);
        if(!room(level,chunk,chunkCap))return false;
        return allowsPlayerCrowd(level,pos);
    }
    /** Every ten seconds, discard at most a few idle ambient births beyond the trim distance. */
    public static void trim(ServerLevel level){
        if(level.getGameTime()%200!=0||level.players().isEmpty())return;
        int distance=OutbreakConfig.TRIM_DISTANCE.get();if(distance<=0)return;
        var toRemove = new ArrayList<Mob>(16);
        for(var entity:level.getAllEntities()){
            if(!(entity instanceof Mob mob)||!infected(mob))continue;
            var nearest=level.getNearestPlayer(mob,-1);
            double sq=nearest==null?Double.MAX_VALUE:nearest.distanceToSqr(mob);
            if(trimmable(mob.getPersistentData().getBoolean(AMBIENT),mob.hasCustomName(),mob.getTarget()!=null,mob.isPassenger()||mob.isVehicle(),sq,distance)){
                toRemove.add(mob);
                if (toRemove.size() == 16) break;
            }
        }
        // Discard updates the live entity index returned by getAllEntities().
        for (Mob mob : toRemove) mob.discard();
    }
}
