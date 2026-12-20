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
    public static boolean allowsPlayerCrowd(ServerLevel level,net.minecraft.core.BlockPos pos){
        double spawnMult=OutbreakData.spawnRateMultiplier(level);
        if(spawnMult<=0.0D)return false;
        int rawCrowd=OutbreakConfig.PLAYER_CROWD_CAP.get();
        int crowdCap=rawCrowd<=0?0:OutbreakData.scaleCap(rawCrowd,spawnMult);
        for(Player player:level.players()){
            if(player.isSpectator()||player.distanceToSqr(pos.getCenter())>64*64)continue;
            if(!below(level.getEntitiesOfClass(Mob.class,player.getBoundingBox().inflate(48),PopulationGuard::infected).size(),crowdCap))return false;
        }
        return true;
    }
    public static boolean allows(ServerLevel level,net.minecraft.core.BlockPos pos){
        double spawnMult=OutbreakData.spawnRateMultiplier(level);
        if(spawnMult<=0.0D)return false;
        int rawChunk=OutbreakConfig.CHUNK_CAP.get();
        int chunkCap=rawChunk<=0?0:OutbreakData.scaleCap(rawChunk,spawnMult);
        int cx=pos.getX()>>4,cz=pos.getZ()>>4;
        var chunk=new AABB(cx<<4,level.getMinBuildHeight(),cz<<4,(cx<<4)+16,level.getMaxBuildHeight(),(cz<<4)+16);
        if(!below(level.getEntitiesOfClass(Mob.class,chunk,PopulationGuard::infected).size(),chunkCap))return false;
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
