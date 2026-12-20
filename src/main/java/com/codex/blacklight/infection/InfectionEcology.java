package com.codex.blacklight.infection;

import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.city.*;
import com.codex.blacklight.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import java.util.*;

/** Local sources and eligibility; no terrain writes, chunk requests or population removal. */
public final class InfectionEcology {
    private record Release(BlockPos pos,long until){}
    /** A nearby candidate, never an answer shared between positions. */
    private record SourceCell(long time,BlockPos source){}
    private static final Map<ServerLevel,Deque<Release>> RELEASES=new WeakHashMap<>();
    private static final Map<ServerLevel,Map<Long,SourceCell>> SOURCE_CELLS=new WeakHashMap<>();
    private InfectionEcology(){}
    public static void unload(ServerLevel level){RELEASES.remove(level);SOURCE_CELLS.remove(level);}
    public static void clearAll(){RELEASES.clear();SOURCE_CELLS.clear();}
    public static void released(ServerLevel level,BlockPos pos){
        var entries=RELEASES.computeIfAbsent(level,k->new ArrayDeque<>());prune(entries,level.getGameTime());
        entries.removeIf(r->r.pos().distSqr(pos)<=16);entries.addLast(new Release(pos.immutable(),level.getGameTime()+1200));
        while(entries.size()>128)entries.removeFirst();
    }
    private static void prune(Deque<Release> entries,long now){entries.removeIf(r->r.until()<=now);}
    public static boolean naturalEligible(LivingEntity target){
        if(!BlacklightInfectionSystem.canInfect(target)||!(target.level() instanceof ServerLevel level)
                ||!InfectionEcologyConfig.naturalDimension(level)||!com.codex.blacklight.compat.NaturalInfectionProtection.allowed(level,target.blockPosition())||target.isInvulnerable()
                ||target.getPersistentData().getBoolean("BlacklightNaturalInfectionProtected"))return false;
        if(InfectionEcologyConfig.value(InfectionEcologyConfig.PROTECT_NAMED)&&target.hasCustomName())return false;
        if(InfectionEcologyConfig.value(InfectionEcologyConfig.PROTECT_PETS)&&target instanceof OwnableEntity pet&&pet.getOwnerUUID()!=null)return false;
        return !InfectionEcologyConfig.value(InfectionEcologyConfig.PROTECT_TRADERS)||!(target instanceof AbstractVillager)||target.getTags().contains("BlacklightCityPopulation");
    }
    static boolean withinHiveReach(BlockPos origin, BlockPos surface, int radius, int maxRise) {
        long rise = (long) surface.getY() - origin.getY();
        if (radius <= 0 || rise <= 0 || rise > maxRise) return false;
        long dx = (long) surface.getX() - origin.getX(), dz = (long) surface.getZ() - origin.getZ();
        return dx * dx + dz * dz <= (long) radius * radius;
    }

    /** Only ordinary, already budgeted surface spawns can use a buried hive as their source.
     * Exposure, building spread and direct contact still require their own local source. */
    static boolean ambientSource(ServerLevel level, BlockPos pos, com.codex.blacklight.world.LevelEntityCensus.Snapshot census) {
        if (hasSource(level, pos)) return true;
        int radius = InfectionEcologyConfig.value(InfectionEcologyConfig.HIVE_SURFACE_RADIUS);
        if (radius <= 0 || census.hives.isEmpty() || !level.dimensionType().hasSkyLight() || !level.canSeeSky(pos)) return false;
        int rise = com.codex.blacklight.config.GameplayBalanceConfig.SPAWN_HEIGHT.get();
        for (var hive : census.hives) {
            if (!withinHiveReach(hive.blockPosition(), pos, radius, rise)) continue;
            if (!hive.isAlive() || hive.isRemoved() || hive.isNoAi() || level.getEntity(hive.getUUID()) != hive
                    || !BlacklightInfectionSystem.isInfected(hive)) continue;
            if (com.codex.blacklight.compat.NaturalInfectionProtection.allowed(level, hive.blockPosition())) return true;
        }
        return false;
    }

    static boolean hasLivingSource(ServerLevel level, BlockPos pos, int radius) {
        // A single live source is sufficient. Stop the spatial query after the first
        // match, and re-evaluate on every exposure so death or a cure is immediate.
        var centre=pos.getCenter();
        var nearbySources=new ArrayList<Mob>(1);
        level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(Mob.class),
                new AABB(pos).inflate(radius),m->m.isAlive()&&m.distanceToSqr(centre)<=(double)radius*radius
                        &&BlacklightInfectionSystem.isInfected(m),nearbySources,1);
        return !nearbySources.isEmpty();
    }

    public static boolean hasSource(ServerLevel level,BlockPos pos){
        if(!InfectionEcologyConfig.value(InfectionEcologyConfig.LOCAL_SOURCE))return true;
        int radius=InfectionEcologyConfig.value(InfectionEcologyConfig.SOURCE_RADIUS);
        var releases=RELEASES.get(level);if(releases!=null){prune(releases,level.getGameTime());for(var r:releases)if(r.pos().distSqr(pos)<=(double)radius*radius)return true;}
        if (hasLivingSource(level, pos, radius)) return true;
        // Existing colony metadata provides a bounded path to physically verified cores.
        for(var colony:BuildingInfectionData.get(level).colonies)if(!colony.dead&&colony.origin.distSqr(pos)<=(double)radius*radius
                &&level.getChunkSource().getChunkNow(colony.origin.getX()>>4,colony.origin.getZ()>>4)!=null&&level.getBlockState(colony.origin).is(ModBlocks.BUILDING_CORE.get()))return true;
        if(CityTravel.isCity(level.dimension())){var city=CityData.get(level);for(int i=0;i<2;i++){
            var port=CitySystem.port(level,i,0);
            if(!city.destroyed(i)&&CityHiveSupply.ready(city,i)&&port.distSqr(pos)<=(double)radius*radius
                    &&level.getChunkSource().getChunkNow(port.getX()>>4,port.getZ()>>4)!=null&&level.getBlockState(port).is(CityBlocks.HATCH.get()))return true;
        }}
        int r=InfectionEcologyConfig.value(InfectionEcologyConfig.TISSUE_RADIUS);
        long now=level.getGameTime();
        long cellKey=BlockPos.asLong(pos.getX()>>4,pos.getY()>>3,pos.getZ()>>4);
        var cache=SOURCE_CELLS.computeIfAbsent(level,ignored->new HashMap<>());
        var cached=cache.get(cellKey);
        if(cached!=null && now>=cached.time() && now-cached.time()<100
                && cached.source().distSqr(pos)<=(double)r*r && loadedTissue(level,cached.source())) return true;

        // Never cache a negative result. The live section palette skips unrelated terrain
        // while still observing a new source placed in the same tick, even by another mod.
        BlockPos found=findTissue(level,pos,r);
        if(found==null)return false;
        if(cache.size()>=1024)cache.clear();
        cache.put(cellKey,new SourceCell(now,found));
        return true;
    }

    /** Only physical contact at the feet or directly below them. No proximity or outbreak checks. */
    public static boolean rooted(ServerLevel level, BlockPos pos) {
        if(!level.isInWorldBounds(pos))return false;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null)return false;
        if(rootBlock(chunk.getBlockState(pos)))return true;
        return pos.getY()>level.getMinBuildHeight() && rootBlock(chunk.getBlockState(pos.below()));
    }

    private static boolean rootBlock(BlockState state) {
        return tissue(state)||state.is(CityBlocks.HATCH.get());
    }

    private static boolean loadedTissue(ServerLevel level,BlockPos pos) {
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk!=null && tissue(chunk.getBlockState(pos));
    }

    private static boolean tissue(BlockState state) {
        return state.is(CityBlocks.FLESH.get())||state.is(ModBlocks.BUILDING_CORE.get())
                ||state.is(ModBlocks.TISSUE_ATTACHMENT.get())||state.is(ModBlocks.HIVE_FLESH.get())
                ||state.is(ModBlocks.INFECTED_SOIL.get())||state.is(ModBlocks.INFECTED_STONE.get())
                ||state.is(ModBlocks.HIVE_VEIN.get())||state.is(ModBlocks.TISSUE_FIBER.get())
                ||state.is(ModBlocks.BUILDING_BIOMASS.get());
    }

    /** Radius is configured in [0,8]. Visit at most four loaded chunks and eight sections. */
    private static BlockPos findTissue(ServerLevel level,BlockPos pos,int radius) {
        int x=pos.getX(),y=pos.getY(),z=pos.getZ();
        int minY=Math.max(y-radius,level.getMinBuildHeight());
        int maxY=Math.min(y+radius,level.getMaxBuildHeight()-1);
        if(minY>maxY)return null;
        for(int cx=(x-radius)>>4;cx<=(x+radius)>>4;cx++){
            for(int cz=(z-radius)>>4;cz<=(z+radius)>>4;cz++){
                var chunk=level.getChunkSource().getChunkNow(cx,cz);
                if(chunk==null)continue;
                int minX=Math.max(x-radius,cx<<4),maxX=Math.min(x+radius,(cx<<4)+15);
                int minZ=Math.max(z-radius,cz<<4),maxZ=Math.min(z+radius,(cz<<4)+15);
                for(int sy=minY>>4;sy<=maxY>>4;sy++){
                    var section=chunk.getSection(chunk.getSectionIndexFromSectionY(sy));
                    if(section.hasOnlyAir()||!section.maybeHas(InfectionEcology::tissue))continue;
                    int bottom=Math.max(minY,sy<<4),top=Math.min(maxY,(sy<<4)+15);
                    for(int by=bottom;by<=top;by++){
                        int dy=by-y,remaining=radius*radius-dy*dy;
                        for(int bz=minZ;bz<=maxZ;bz++){
                            int dz=bz-z,span=remaining-dz*dz;
                            if(span<0)continue;
                            for(int bx=minX;bx<=maxX;bx++){
                                int dx=bx-x;
                                if(dx*dx<=span && tissue(section.getBlockState(bx&15,by&15,bz&15))){
                                    BlockPos candidate=new BlockPos(bx,by,bz);
                                    if(level.isInWorldBounds(candidate))return candidate;
                                }
                            }
                        }
                    }
                }
            }
        }
        return null;
    }
}
