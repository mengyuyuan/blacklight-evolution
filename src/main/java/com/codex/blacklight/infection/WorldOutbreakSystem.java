package com.codex.blacklight.infection;

import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.city.*;
import com.codex.blacklight.config.GameplayBalanceConfig;
import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.registry.*;
import com.codex.blacklight.world.TissueAttachmentBlock;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@EventBusSubscriber(modid="blacklight")
public final class WorldOutbreakSystem {
    @SubscribeEvent public static void serverStarting(net.neoforged.neoforge.event.server.ServerStartingEvent event) {
        GameplayBalanceConfig.migrateOutbreakSchedule();
        GameplayBalanceConfig.migrateDensityDefaults();
        OutbreakConfig.migrateDensityDefaults();
        InfectionEcologyConfig.migrateDensityDefaults();
    }

    private static final java.util.Map<ServerLevel,BirthWindow> BIRTHS=new java.util.WeakHashMap<>();
    private static final java.util.Map<ServerLevel,Long> PROMOTED_AT=new java.util.WeakHashMap<>();
    private static final java.util.Map<ServerLevel,Integer> PROMOTED_AFTER=new java.util.WeakHashMap<>();
    private static final class BirthWindow {
        long window;int births;
        long infWindow;int infBirths;
        final java.util.Set<Mob> infections=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        // EntityJoinLevel fires before the new mob is visible in the level. Keep
        // its slot reserved while other producers run inside that callback.
        final java.util.Map<Mob,Boolean> pending=new java.util.IdentityHashMap<>();
        BirthWindow(long window,long infWindow){this.window=window;this.infWindow=infWindow;}
    }
    private static BirthWindow births(ServerLevel level){
        double spawnMult=OutbreakData.spawnRateMultiplier(level);
        int baseInterval=Math.max(20,OutbreakConfig.INTERVAL.get());
        int interval=spawnMult>0.0D?Math.max(20,OutbreakData.scaleInterval(baseInterval,spawnMult)):baseInterval;
        long gameTime=level.getGameTime();
        long window=Math.floorDiv(gameTime,interval);
        long infWindow=Math.floorDiv(gameTime,baseInterval);
        var value=BIRTHS.computeIfAbsent(level,l->new BirthWindow(window,infWindow));
        if(value.window!=window){value.window=window;value.births=0;}
        if(value.infWindow!=infWindow){value.infWindow=infWindow;value.infBirths=0;}
        return value;
    }
    private WorldOutbreakSystem(){}
    public static boolean active(ServerLevel level){return OutbreakConfig.ENABLED.get()&&OutbreakData.get(level.getServer()).active();}
    public static int stage(ServerLevel level){return OutbreakRules.stage(OutbreakData.get(level.getServer()).elapsed(level.getServer().overworld().getGameTime()),OutbreakConfig.DAY_TICKS.get());}
    public static void release(ServerLevel level,BlockPos pos){
        if(!OutbreakConfig.ENABLED.get())return;
        if(OutbreakData.get(level.getServer()).start(level.getServer().overworld().getGameTime()))
            for(var p:level.getServer().getPlayerList().getPlayers())FieldNotes.record(p, Component.translatable("message.blacklight.outbreak_started"));
        OutbreakData.get(level.getServer()).markSeeded(level.dimension().location().toString());
        CityEcology.release(level,pos);InfectionEcology.released(level,pos);seed(level,pos);
        if (com.codex.blacklight.apex.ApexWorldData.get(level).active()) {
            com.codex.blacklight.apex.ApexTerrainSpread.seedWave(level, pos);
        }
    }
    /** Start the global outbreak clock without dropping tissue directly under the player;
     *  immediately tries to seed a safe origin 24-40 blocks away (retrying every 100 ticks if needed). */
    public static boolean startRemoteOutbreak(ServerLevel level){
        if(level==null||!OutbreakConfig.ENABLED.get())return false;
        var server=level.getServer();
        boolean started=OutbreakData.get(server).start(server.overworld().getGameTime());
        if(started)
            for(var p:server.getPlayerList().getPlayers())FieldNotes.record(p, Component.translatable("message.blacklight.outbreak_started"));
        seedDimensionNow(level);
        return started;
    }
    /** The outbreak clock is shared by every dimension, but local sources are not. The first time a
     * natural dimension is visited after the release, a small source (tissue plus a few fresh
     * infected) appears 24-40 blocks from a player, as if the virus had already reached it. */
    private static void seedDimension(ServerLevel level){
        if(level.getGameTime()%100!=0)return;
        seedDimensionNow(level);
    }
    private static void seedDimensionNow(ServerLevel level){
        if(!active(level)||!InfectionEcologyConfig.naturalDimension(level)||level.getDifficulty()==Difficulty.PEACEFUL
                ||!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)||OutbreakData.spawnRateMultiplier(level)<=0.0D)return;
        var data=OutbreakData.get(level.getServer());String key=level.dimension().location().toString();
        boolean repair=data.seeded(key);
        if(repair&&(!data.unconfirmed(key)||!com.codex.blacklight.compat.NaturalInfectionProtection.checkLegacySeed()))return;
        if(CityTravel.isCity(level.dimension())&&(!CityConfig.SPAWNS.get()||!CityData.get(level).population))return;
        var players=level.players().stream().filter(p->p.isAlive()&&!p.isSpectator()).toList();if(players.isEmpty())return;
        // Cocoons and stationary tendrils can appear in the infected census.
        // Their presence doesn't prove the first mobile group was ever admitted.
        if(repair&&com.codex.blacklight.world.LevelEntityCensus.get(level).infected.stream().anyMatch(mob->
                mob.isAlive() && (mob.getPersistentData().getBoolean("blacklight:outbreak_spawn")
                ||mob instanceof com.codex.blacklight.entity.BlacklightCommonInfected
                ||mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost))){
            data.markSeeded(key);
            return;
        }
        var player=players.get(level.random.nextInt(players.size()));
        boolean apexOverworld=com.codex.blacklight.apex.ApexWorldData.get(level).active()
                &&level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD);
        BlockPos spawn=apexOverworld?level.getSharedSpawnPos():BlockPos.ZERO;
        boolean nearSpawn=apexOverworld
                &&((long)(player.getBlockX()-spawn.getX())*(player.getBlockX()-spawn.getX())
                    +(long)(player.getBlockZ()-spawn.getZ())*(player.getBlockZ()-spawn.getZ())<=52L*52L);
        BlockPos origin=null;int born=0;
        for(int attempt=0;attempt<24&&born<3;attempt++){
            int x,z;
            if(origin==null){
                double a=level.random.nextDouble()*Math.PI*2;
                int d=(nearSpawn?52:24)+level.random.nextInt(17);
                x=player.getBlockX()+(int)Math.round(Math.cos(a)*d);z=player.getBlockZ()+(int)Math.round(Math.sin(a)*d);
                if(apexOverworld){
                    long sdx=(long)x-spawn.getX(),sdz=(long)z-spawn.getZ();
                    if(sdx*sdx+sdz*sdz<=48L*48L)continue;
                }
            }
            else{x=origin.getX()+level.random.nextInt(9)-4;z=origin.getZ()+level.random.nextInt(9)-4;}
            var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);if(chunk==null)continue;
            var pos=new BlockPos(x,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x&15,z&15)+1,z);
            if(!ready(level,pos)||sanctuary(level,pos)||!level.isPositionEntityTicking(pos)||!level.getFluidState(pos.below()).isEmpty()
                    ||!level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),net.minecraft.core.Direction.UP))continue;
            // Permission, collisions, population caps and entity-join vetoes all precede
            // committing an origin. If none pass, the ordinary 100-tick retry remains live.
            if(spawnAt(level,pos,OutbreakRules.Tier.FRESH)==null)continue;
            born++;
            if(origin==null){
                origin=pos;
                data.markSeeded(key);
                InfectionEcology.released(level,pos);
                if(!repair){
                    CityEcology.release(level,pos);
                    seed(level,pos);
                    if(com.codex.blacklight.apex.ApexWorldData.get(level).active())
                        com.codex.blacklight.apex.ApexTerrainSpread.seedWave(level,pos);
                }
                com.codex.blacklight.BlacklightNeoMod.LOGGER.info("Blacklight outbreak {} {} at {}",
                        repair?"restored in":"reached",key,pos);
            }
        }
    }
    /** Brood sacs (Lairs, colonies) keep their own per-sac cap, so the ambient chunk and crowd
     * budgets do not stall them. Only the dimension cap and a local ceiling apply. */
    public static boolean broodRoom(ServerLevel level,BlockPos pos){
        if(!active(level)||!InfectionEcologyConfig.naturalDimension(level)||level.getDifficulty()==Difficulty.PEACEFUL||sanctuary(level,pos)
                ||!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                ||!com.codex.blacklight.compat.NaturalInfectionProtection.allowed(level,pos))return false;
        if(CityTravel.isCity(level.dimension())&&(!CityConfig.SPAWNS.get()||!CityData.get(level).population))return false;
        double spawnMult=OutbreakData.spawnRateMultiplier(level);
        if(spawnMult<=0.0D)return false;
        // An unfinished birth (ambient or another sac) still owns its ticket until its join event returns.
        if(pendingInfected(level)>0)return false;
        if(!PopulationGuard.allowsPlayerCrowd(level,pos))return false;
        int infected=com.codex.blacklight.world.LevelEntityCensus.get(level).infectedMobs;
        if(infected+pendingConversions(level,null)>=OutbreakData.scaleCap(InfectionEcologyConfig.dimensionCap(level),spawnMult))return false;
        var area=new AABB(pos).inflate(48);
        return pendingConversions(level,area)+level.getEntitiesOfClass(Mob.class,area,PopulationGuard::infected).size()<OutbreakData.scaleCap(BROOD_LOCAL_CAP,spawnMult);
    }
    public static final int BROOD_LOCAL_CAP=14;
    public static boolean addBrood(ServerLevel level,Mob mob){
        if(!level.getServer().isSameThread()||mob==null||mob.level()!=level||!mob.isAlive()||mob.isRemoved()
                ||level.getEntity(mob.getUUID())!=null||!broodRoom(level,mob.blockPosition()))return false;
        var box=mob.getBoundingBox();
        if(!level.isInWorldBounds(mob.blockPosition())||!level.getWorldBorder().isWithinBounds(box))return false;
        for(int x=net.minecraft.util.Mth.floor(box.minX)>>4;x<=net.minecraft.util.Mth.floor(box.maxX)>>4;x++)
            for(int z=net.minecraft.util.Mth.floor(box.minZ)>>4;z<=net.minecraft.util.Mth.floor(box.maxZ)>>4;z++)
                if(level.getChunkSource().getChunkNow(x,z)==null)return false;
        var window=births(level);if(window.pending.containsKey(mob))return false;
        window.pending.put(mob,nativeMob(mob));
        try{return level.addFreshEntity(mob);}finally{window.pending.remove(mob);}
    }
    public static boolean sanctuary(ServerLevel level,BlockPos pos){
        if(!CityTravel.isCity(level.dimension()))return false;
        return CitySystem.futian(level)?FutianMap.inside(pos.getX(),pos.getZ())&&FutianLayout.sanctuary(pos.getX(),pos.getZ()):
                CityLayout.inside(pos.getX(),pos.getZ())&&CityLayout.sanctuary(Math.floorDiv(pos.getX(),64),Math.floorDiv(pos.getZ(),64));
    }
    private static boolean nativeMob(Mob mob){return PopulationGuard.infected(mob);}
    public static OutbreakRules.Tier tierForPopulation(ServerLevel level,BlockPos pos,int roll){
        return tierForPopulation(level,pos,Math.floorMod(roll,100)/100D);
    }
    public static OutbreakRules.Tier tierForPopulation(ServerLevel level,BlockPos pos,double roll){
        var local=level.getEntitiesOfClass(Mob.class,new AABB(pos).inflate(96),PopulationGuard::infected);
        int common=0,developed=0,mature=0,ancient=0;
        for(var mob:local){
            if(mob instanceof com.codex.blacklight.entity.BlacklightCommonInfected)common++;
            if(mob instanceof BlacklightInfectedHost host&&!host.hasMultipartBody()){
                developed++;if(host.tissueAge()>=TissueGrowth.MATURITY_TICKS)mature++;
                if(host.tissueAge()>=TissueGrowth.ANCIENT_TICKS)ancient++;
            }
        }
        return OutbreakRules.populationTier(CityEcology.stage(level,pos),common,developed,mature,ancient,
                OutbreakConfig.COMMON_RESERVE.get(),CityEcology.populationCap(level,pos),roll);
    }
    /** Repair saturated early cohorts without culling, adding population, or awarding captures. */
    public static BlacklightInfectedHost developSurplusCommon(ServerLevel level,BlockPos pos){
        if(!GameplayBalanceConfig.LINEAGE_GUARANTEES.get()||!level.getServer().isSameThread()||!active(level)||level.getDifficulty()==Difficulty.PEACEFUL
                ||!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)||sanctuary(level,pos)||!ready(level,pos)
                ||!level.isPositionEntityTicking(pos)||PROMOTED_AT.getOrDefault(level,Long.MIN_VALUE)==level.getGameTime()
                ||CityTravel.isCity(level.dimension())&&(!CityConfig.SPAWNS.get()||!CityData.get(level).population))return null;
        var local=level.getEntitiesOfClass(Mob.class,new AABB(pos).inflate(96),PopulationGuard::infected);
        var common=local.stream().filter(m->m instanceof com.codex.blacklight.entity.BlacklightCommonInfected).map(m->(com.codex.blacklight.entity.BlacklightCommonInfected)m).toList();
        long developed=local.stream().filter(m->m instanceof BlacklightInfectedHost host&&!host.hasMultipartBody()).count();
        int reserve=Math.min(OutbreakConfig.COMMON_RESERVE.get(),OutbreakConfig.LOCAL_CAP.get());
        if(common.size()<=reserve||developed>=OutbreakRules.lineageFloor(CityEcology.stage(level,pos),reserve,OutbreakConfig.LOCAL_CAP.get()))return null;
        var candidates=common.stream().filter(candidate->candidate.tickCount>=200&&!candidate.isNoAi()&&!candidate.hasCustomName()&&candidate.getPersistentData().getBoolean("blacklight:outbreak_spawn"))
                .sorted(java.util.Comparator.comparingInt(Entity::getId)).toList();
        if(!candidates.isEmpty()){
            int after=PROMOTED_AFTER.getOrDefault(level,Integer.MIN_VALUE);
            var candidate=candidates.stream().filter(m->m.getId()>after).findFirst().orElse(candidates.getFirst());
            // Reserve before the real join event, including vetoed attempts and reentrant callbacks.
            PROMOTED_AT.put(level,level.getGameTime());
            PROMOTED_AFTER.put(level,candidate.getId());
            return candidate.promote();
        }
        return null;
    }
    /** All scheduled brood and ambient births share the actual loaded population. */
    public static boolean populationRoom(ServerLevel level,BlockPos pos){
        return populationAdmission(level,pos,true)==Admission.ACCEPTED;
    }
    enum Admission { ACCEPTED, DENIED, CAPACITY }

    private static Admission populationAdmission(ServerLevel level,BlockPos pos,boolean mobBirth){
        double spawnMult=OutbreakData.spawnRateMultiplier(level);
        if(mobBirth&&spawnMult<=0.0D)return Admission.DENIED;
        double capScale=mobBirth?spawnMult:Math.max(1.0D,spawnMult);
        if(!active(level)||!InfectionEcologyConfig.naturalDimension(level)||!com.codex.blacklight.compat.NaturalInfectionProtection.allowed(level,pos)||level.getDifficulty()==Difficulty.PEACEFUL||sanctuary(level,pos)
                ||!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING))return Admission.DENIED;
        var bw=births(level);
        if(mobBirth){
            if(bw.births+pendingInfected(level)+bw.infections.size()>=OutbreakData.scaleCap(OutbreakConfig.BATCH.get(),capScale))return Admission.CAPACITY;
        }else{
            int infCap=OutbreakData.scaleCap(OutbreakConfig.BATCH.get(),Math.max(1.0D,OutbreakData.infectionChanceMultiplier(level)));
            if(bw.infBirths+bw.infections.size()>=infCap)return Admission.CAPACITY;
        }
        if(mobBirth&&!PopulationGuard.allows(level,pos))return Admission.DENIED;
        if(CityTravel.isCity(level.dimension())&&(!CityConfig.SPAWNS.get()||!CityData.get(level).population))return Admission.DENIED;
        var census=com.codex.blacklight.world.LevelEntityCensus.get(level);
        int mobs=census.totalMobs,infected=census.infectedMobs;
        var area=new AABB(pos).inflate(96);int localPending=0;
        for(var entry:births(level).pending.entrySet())if(unpublished(level,entry.getKey())){
            mobs++;if(entry.getValue()){infected++;if(entry.getKey().getBoundingBox().intersects(area))localPending++;}
        }
        infected+=pendingConversions(level,null);
        if(infected>=OutbreakData.scaleCap(InfectionEcologyConfig.dimensionCap(level),capScale)
                ||CityTravel.isCity(level.dimension())&&com.codex.blacklight.city.CityPopulationRules.slots(mobs,infected,CityConfig.MOB_LIMIT.get(),OutbreakData.scaleCap(OutbreakConfig.DIMENSION_CAP.get(),capScale),true)==0)return Admission.CAPACITY;
        int localMobs=0,localNative=0;
        for(var m:level.getEntitiesOfClass(Mob.class,area,PopulationGuard::occupant)){
            localMobs++;
            if(nativeMob(m))localNative++;
        }
        int reserved=pendingConversions(level,area);
        return localPending+reserved+localNative<OutbreakData.scaleCap(InfectionEcologyConfig.regionalCap(level,localMobs+localPending,CityEcology.populationCap(level,pos)),capScale)
                ?Admission.ACCEPTED:Admission.CAPACITY;
    }
    /** Includes unpublished reservations held through real entity-join callbacks. */
    public static int cityPopulationSlots(ServerLevel level,boolean infectedBirth){
        var census=com.codex.blacklight.world.LevelEntityCensus.get(level);
        int total=census.totalMobs,infected=census.infectedMobs;
        for(var entry:births(level).pending.entrySet())if(unpublished(level,entry.getKey())){total++;if(entry.getValue())infected++;}
        if(infectedBirth)infected+=pendingConversions(level,null);
        int dimCap=infectedBirth?OutbreakData.scaleCap(OutbreakConfig.DIMENSION_CAP.get(),OutbreakData.spawnRateMultiplier(level)):OutbreakConfig.DIMENSION_CAP.get();
        return com.codex.blacklight.city.CityPopulationRules.slots(total,infected,CityConfig.MOB_LIMIT.get(),dimCap,infectedBirth);
    }
    /** Infection is a population transition, so its slot is reserved before addEffect callbacks. */
    public static boolean infectScheduled(ServerLevel level,Mob mob,java.util.function.BooleanSupplier infection){
        return attemptInfection(level, mob, false, infection)==Admission.ACCEPTED;
    }
    static Admission attemptInfection(ServerLevel level, Mob mob, boolean directContact, java.util.function.BooleanSupplier infection) {
        if (!level.getServer().isSameThread() || births(level).infections.contains(mob)) return Admission.DENIED;
        if (directContact) {
            // Only guaranteed parasite melee reaches this branch. Keep all location,
            // protection and world opt-outs, including explicitly disabled populations.
            if (!active(level) || level.getDifficulty() == Difficulty.PEACEFUL
                    || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                    || sanctuary(level,mob.blockPosition()) || InfectionEcologyConfig.dimensionCap(level) <= 0
                    || CityEcology.populationCap(level,mob.blockPosition()) <= 0
                    || (CityTravel.isCity(level.dimension()) && (!CityConfig.SPAWNS.get() || !CityData.get(level).population))) return Admission.DENIED;
        } else {
            var room=populationAdmission(level,mob.blockPosition(),false);
            if(room!=Admission.ACCEPTED)return room;
        }
        var window = births(level);
        window.infections.add(mob);
        boolean accepted = false;
        try {
            accepted = infection.getAsBoolean();
            return accepted?Admission.ACCEPTED:Admission.DENIED;
        } finally {
            window.infections.remove(mob);
            if (accepted && !directContact) births(level).infBirths++;
        }
    }
    private static boolean unpublished(ServerLevel level,Mob mob){return mob.isAlive()&&!mob.isRemoved()&&level.getEntity(mob.getUUID())!=mob;}
    // A conversion reserves one infected slot before the effect makes it visible to the ordinary mob count.
    private static int pendingConversions(ServerLevel level,AABB area){
        int count=0;
        for(var mob:births(level).infections){
            // Count a reservation until it is visible in the corresponding view.
            // Effect callbacks may re-enter before the dimension census is updated.
            if(area==null){
                if(!com.codex.blacklight.world.LevelEntityCensus.get(level).infected.contains(mob))count++;
            }else if(area.intersects(mob.getBoundingBox())&&!nativeMob(mob))count++;
        }
        return count;
    }
    private static int pendingInfected(ServerLevel level){int count=0;for(boolean infected:births(level).pending.values())if(infected)count++;return count;}
    /** All scheduled producers commit or release the same slot around the real join event. */
    public static boolean addScheduled(ServerLevel level,Mob mob){
        return addScheduled(level,mob,false);
    }
    private static boolean addScheduled(ServerLevel level,Mob mob,boolean roomChecked){
        if(!level.getServer().isSameThread()||mob==null||mob.level()!=level||!mob.isAlive()||mob.isRemoved()
                ||level.getEntity(mob.getUUID())!=null||!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING))return false;
        var box=mob.getBoundingBox();
        if(!level.isInWorldBounds(mob.blockPosition())||!level.getWorldBorder().isWithinBounds(box))return false;
        int minX=net.minecraft.util.Mth.floor(box.minX)>>4,maxX=net.minecraft.util.Mth.floor(box.maxX)>>4;
        int minZ=net.minecraft.util.Mth.floor(box.minZ)>>4,maxZ=net.minecraft.util.Mth.floor(box.maxZ)>>4;
        if(maxX-minX>8||maxZ-minZ>8)return false;
        for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++)if(level.getChunkSource().getChunkNow(x,z)==null)return false;
        var window=births(level);if(window.pending.containsKey(mob))return false;
        boolean infected=nativeMob(mob);
        if(infected){if(!roomChecked&&!populationRoom(level,mob.blockPosition()))return false;}
        else if(CityTravel.isCity(level.dimension())){
            if(!CityConfig.SPAWNS.get()||!CityData.get(level).population)return false;
            if(cityPopulationSlots(level,false)==0)return false;
        }
        window.pending.put(mob,infected);boolean accepted=false;
        try{accepted=level.addFreshEntity(mob);return accepted;}
        finally{window.pending.remove(mob);if(accepted&&infected)births(level).births++;}
    }
    private static void wildHydra(ServerLevel level,net.minecraft.server.level.ServerPlayer player){
        double spawnMult=OutbreakData.spawnRateMultiplier(level);
        if(spawnMult<=0.0D||level.random.nextDouble()>=OutbreakData.scaleChance(com.codex.blacklight.city.CityConfig.WILD_HYDRA_CHANCE.get(),spawnMult))return;
        var at=player.blockPosition();
        if(CityEcology.stage(level,at)<3||CityEcology.zone(level,at)!=DistrictThreat.Zone.RED)return;
        if(!level.getEntitiesOfClass(com.codex.blacklight.entity.BlacklightHydra.class,player.getBoundingBox().inflate(96)).isEmpty())return;
        for(int attempt=0;attempt<6;attempt++){
            double angle=level.random.nextDouble()*Math.PI*2;int distance=20+level.random.nextInt(21);
            int x=player.getBlockX()+(int)Math.round(Math.cos(angle)*distance),z=player.getBlockZ()+(int)Math.round(Math.sin(angle)*distance);
            var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);if(chunk==null)continue;
            var pos=new BlockPos(x,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x&15,z&15)+1,z);
            if(Math.abs(pos.getY()-player.getY())>12||!level.isPositionEntityTicking(pos))continue;
            var hydra=spawnAt(level,pos,OutbreakRules.Tier.ANCIENT,true);
            if(hydra!=null){level.playSound(null,pos,net.minecraft.sounds.SoundEvents.RAVAGER_ROAR,net.minecraft.sounds.SoundSource.HOSTILE,3F,.45F);return;}
        }
    }
    private static EntityType<? extends Mob> hostSpecies(int roll){
        return switch(Math.floorMod(roll,10)){
            case 0->EntityType.COW;case 1->EntityType.SHEEP;case 2->EntityType.SPIDER;
            case 3->EntityType.PIG;case 4->EntityType.CHICKEN;case 5->EntityType.RABBIT;
            case 6->EntityType.GOAT;case 7->EntityType.WOLF;case 8->EntityType.SKELETON;
            default->EntityType.ZOMBIE;
        };
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGH)
    public static void naturalGuard(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event){
        if(!(event.getLevel() instanceof ServerLevel level)||event.loadedFromDisk()
                ||!(event.getEntity() instanceof Mob mob)||mob instanceof com.codex.blacklight.entity.BlacklightHive
                ||!mob.getPersistentData().getBoolean("BlacklightColossalHive"))return;
        // Chunk decoration can run off-thread. Never read SavedData there;
        // the loaded-area scheduler can populate this dormant building later.
        if(!level.getServer().isSameThread()||level.getServer().overworld()==null||!active(level)
                ||!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)||level.getDifficulty()==Difficulty.PEACEFUL
                ||sanctuary(level,mob.blockPosition())
                ||mob.getPersistentData().getBoolean("BlacklightDevourer")&&CityEcology.stage(level,mob.blockPosition())<3)event.setCanceled(true);
    }
    private static boolean ready(ServerLevel level,BlockPos pos){
        if(!level.isInWorldBounds(pos)||!level.getWorldBorder().isWithinBounds(pos))return false;
        for(int x:new int[]{-1,1})for(int z:new int[]{-1,1})if(level.getChunkSource().getChunkNow((pos.getX()+x)>>4,(pos.getZ()+z)>>4)==null)return false;
        return true;
    }
    public static void seed(ServerLevel level,BlockPos pos){
        if(!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)||!BuildingInfectionConfig.ENABLED.get()||sanctuary(level,pos)||!ready(level,pos))return;
        for(var p:new BlockPos[]{pos,pos.above(),pos.below(),pos.east(2),pos.west(2),pos.north(2),pos.south(2)}){
            if(!ready(level,p)||!level.getBlockState(p).canBeReplaced()||level.getBlockState(p).hasBlockEntity()||!level.getFluidState(p).isEmpty()
                    ||!level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP))continue;
            // A newly born host can occupy the seeding point. Growing a solid
            // root inside its feet would trap the creature immediately.
            if(!level.getEntitiesOfClass(LivingEntity.class,new AABB(p),LivingEntity::isAlive).isEmpty())continue;
            if(NaturalInfectionPlacement.place(level,p,ModBlocks.TISSUE_ATTACHMENT.get().defaultBlockState().setValue(TissueAttachmentBlock.VARIANT,level.random.nextInt(3))))
                BuildingInfectionSystem.considerNaturalCore(level,p,level.random);
            return;
        }
    }
    /** Bounded caller-selected spawn; still validates real support, fluid and whole-body collision. */
    public static Mob spawnAt(ServerLevel level,BlockPos pos,OutbreakRules.Tier tier){
        return spawnAt(level,pos,tier,false);
    }
    public static Mob spawnFromBuilding(ServerLevel level,BlockPos pos,OutbreakRules.Tier tier){return spawnAt(level,pos,tier,false,true);}
    public static Mob spawnHydraAt(ServerLevel level,BlockPos pos){return CityEcology.stage(level,pos)<3?null:spawnAt(level,pos,OutbreakRules.Tier.ANCIENT,true);}
    private static Mob spawnAt(ServerLevel level,BlockPos pos,OutbreakRules.Tier tier,boolean hydra){
        return spawnAt(level,pos,tier,hydra,false);
    }
    private static Mob spawnAt(ServerLevel level,BlockPos pos,OutbreakRules.Tier tier,boolean hydra,boolean requireExit){
        if(!active(level)||level.getDifficulty()==Difficulty.PEACEFUL||!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                ||sanctuary(level,pos)||!ready(level,pos)||!populationRoom(level,pos)
                ||!level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP))return null;
        Mob mob;
        if(hydra)mob=ModEntities.BLACKLIGHT_HYDRA.get().create(level);
        else if(tier==OutbreakRules.Tier.HUNTER){
            int bioRoll=level.random.nextInt(100);
            int stage=CityEcology.stage(level,pos);
            if(bioRoll<14)mob=ModEntities.BLACKLIGHT_SWARMER.get().create(level);
            else if(bioRoll<28)mob=ModEntities.BLACKLIGHT_REAVER.get().create(level);
            else if(bioRoll<36&&stage>=2)mob=ModEntities.BLACKLIGHT_BROODMOTHER.get().create(level);
            else if(bioRoll<42&&stage>=3)mob=ModEntities.BLACKLIGHT_AMALGAM.get().create(level);
            else mob=ModEntities.BLACKLIGHT_HUNTER.get().create(level);
        }
        else if(tier==OutbreakRules.Tier.FRESH)mob=ModEntities.COMMON_INFECTED.get().create(level);
        else{
            var host=ModEntities.INFECTED_HOST.get().create(level);if(host==null)return null;
            // Growth fits the body to its surroundings. Fit at the real birth
            // location, never the entity constructor's temporary world origin.
            host.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
            EntityType<? extends Mob> species=hostSpecies(level.random.nextInt(10));
            Mob donor=species.create(level);if(donor==null)return null;host.inherit(donor);host.advanceTissue(OutbreakRules.tissueAge(tier));mob=host;
        }
        if(mob==null)return null;mob.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,level.random.nextFloat()*360,0);
        var box=mob.getBoundingBox();int minX=net.minecraft.util.Mth.floor(box.minX)>>4,maxX=net.minecraft.util.Mth.floor(box.maxX)>>4;
        int minZ=net.minecraft.util.Mth.floor(box.minZ)>>4,maxZ=net.minecraft.util.Mth.floor(box.maxZ)>>4;
        if(maxX-minX>8||maxZ-minZ>8)return null;
        for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++)if(level.getChunkSource().getChunkNow(x,z)==null)return null;
        if(!level.noCollision(mob)||level.containsAnyLiquid(mob.getBoundingBox())){
            com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Outbreak spawn rejected tier={} pos={} body={} collision={} fluid={}",tier,pos,mob.getBoundingBox(),!level.noCollision(mob),level.containsAnyLiquid(mob.getBoundingBox()));
            return null;
        }
        if(requireExit&&!hasWalkout(level,mob))return null;
        mob.getPersistentData().putBoolean("blacklight:outbreak_spawn",true);
        return addScheduled(level,mob,true)?mob:null;
    }
    /** A structural hatch cannot publish into a body-sized sealed pocket. No chunk requests. */
    public static boolean hasWalkout(ServerLevel level,Mob mob){
        double distance=Math.max(2,Math.min(4,mob.getBbWidth()+.5));
        for(var direction:Direction.Plane.HORIZONTAL){
            double dx=direction.getStepX()*distance,dz=direction.getStepZ()*distance;var swept=mob.getBoundingBox().expandTowards(dx,0,dz);
            if(!level.getWorldBorder().isWithinBounds(swept))continue;
            boolean loaded=true;for(int x=net.minecraft.util.Mth.floor(swept.minX)>>4;x<=net.minecraft.util.Mth.floor(swept.maxX)>>4;x++)for(int z=net.minecraft.util.Mth.floor(swept.minZ)>>4;z<=net.minecraft.util.Mth.floor(swept.maxZ)>>4;z++)if(level.getChunkSource().getChunkNow(x,z)==null)loaded=false;
            if(!loaded||!level.noCollision(mob,swept)||level.containsAnyLiquid(swept))continue;
            boolean supported=true;for(double step=.5;step<=distance;step+=.5){var floor=BlockPos.containing(mob.getX()+direction.getStepX()*step,mob.getY()-.05,mob.getZ()+direction.getStepZ()*step);if(!level.getBlockState(floor).isFaceSturdy(level,floor,Direction.UP)){supported=false;break;}}
            if(supported)return true;
        }return false;
    }
    @SubscribeEvent public static void tick(LevelTickEvent.Post event){
        if(event.getLevel() instanceof ServerLevel trimmed){PopulationGuard.trim(trimmed);seedDimension(trimmed);}
        if(!(event.getLevel() instanceof ServerLevel level)||!active(level)||!InfectionEcologyConfig.naturalDimension(level)||level.players().isEmpty())return;
        double spawnMult=OutbreakData.spawnRateMultiplier(level),chanceMult=OutbreakData.infectionChanceMultiplier(level);
        int baseInterval=Math.max(20,OutbreakConfig.INTERVAL.get());
        boolean baseTick=level.getGameTime()%baseInterval==0;
        boolean spawnTick=spawnMult>0.0D&&level.getGameTime()%OutbreakData.scaleInterval(baseInterval,spawnMult)==0;
        if((!baseTick&&!spawnTick)||level.getDifficulty()==Difficulty.PEACEFUL
                ||!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING))return;
        if(CityTravel.isCity(level.dimension())&&(!CityConfig.SPAWNS.get()||!CityData.get(level).population))return;
        var census=com.codex.blacklight.world.LevelEntityCensus.get(level);
        var players=level.players().stream().filter(p->p.isAlive()&&!p.isSpectator()).toList();if(players.isEmpty())return;
        if(baseTick)CityEcology.advanceBatch(level,players.stream().map(Entity::blockPosition).toList());
        int births=0,offset=level.random.nextInt(players.size());
        // Give existing wildlife the first chance at a free slot. The conversion is
        // recorded in the census before this tick's replenishment counts the room left.
        if (baseTick && chanceMult > 0.0D) exposeNearby(level, players.get(offset), chanceMult);
        if(spawnTick){
        int batchLimit=OutbreakData.scaleCap(OutbreakConfig.BATCH.get(),spawnMult);
        int dimCap=OutbreakData.scaleCap(InfectionEcologyConfig.dimensionCap(level),spawnMult);
        int cityDimCap=OutbreakData.scaleCap(OutbreakConfig.DIMENSION_CAP.get(),spawnMult);
        var visited=new java.util.HashSet<CityEcologyData.Key>();
        for(int index=0;index<players.size()&&births<batchLimit;index++){
            var player=players.get((index+offset)%players.size());
            if(!visited.add(CityEcology.key(level,player.blockPosition())))continue;
            var local=level.getEntitiesOfClass(Mob.class,player.getBoundingBox().inflate(96),PopulationGuard::infected);
            if(developSurplusCommon(level,player.blockPosition())!=null)
                local=level.getEntitiesOfClass(Mob.class,player.getBoundingBox().inflate(96),PopulationGuard::infected);
            if(census.infectedMobs>=dimCap
                    ||CityTravel.isCity(level.dimension())&&com.codex.blacklight.city.CityPopulationRules.slots(census.totalMobs,census.infectedMobs,CityConfig.MOB_LIMIT.get(),cityDimCap,true)==0)continue;
            int localCap=OutbreakData.scaleCap(CityEcology.populationCap(level,player.blockPosition()),spawnMult);
            if(local.size()>=localCap)continue;
            long common=local.stream().filter(m->m instanceof com.codex.blacklight.entity.BlacklightCommonInfected).count();
            int developed=0,mature=0,ancient=0;
            for(var mob:local)if(mob instanceof BlacklightInfectedHost host&&!host.hasMultipartBody()){
                developed++;if(host.tissueAge()>=TissueGrowth.MATURITY_TICKS)mature++;
                if(host.tissueAge()>=TissueGrowth.ANCIENT_TICKS)ancient++;
            }
            // Probability belongs to the batch, not to each placement retry.
            int batchRoll=level.random.nextInt(100);
            int spawnChance=OutbreakData.scalePercentChance(DistrictThreat.ambientChance(CityEcology.zone(level,player.blockPosition())),spawnMult);
            if(Math.floorMod(batchRoll,100)>=spawnChance)continue;
            int flyerRoll=level.random.nextInt(100);
            int playerBirths = 0;
            int quota = Math.min(localCap - local.size(), OutbreakData.scaleCap(
                    GameplayBalanceConfig.birthsPerPlayer(CityEcology.zone(level,player.blockPosition())), spawnMult));
            for(int attempt=0;attempt<GameplayBalanceConfig.SPAWN_ATTEMPTS.get()&&playerBirths<quota;attempt++){
            int minimum=GameplayBalanceConfig.SPAWN_MIN.get(),maximum=Math.max(minimum,GameplayBalanceConfig.SPAWN_MAX.get());
            double angle=level.random.nextDouble()*Math.PI*2;int distance=minimum+level.random.nextInt(maximum-minimum+1);
            int x=player.getBlockX()+(int)Math.round(Math.cos(angle)*distance),z=player.getBlockZ()+(int)Math.round(Math.sin(angle)*distance);
            var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);if(chunk==null)continue;
            var near=new BlockPos(x,player.getBlockY(),z);
            BlockPos pos=ready(level,near)&&level.getBlockState(near).isAir()&&level.getBlockState(near.below()).isFaceSturdy(level,near.below(),Direction.UP)
                    ?near:new BlockPos(x,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x&15,z&15)+1,z);
            int safety=GameplayBalanceConfig.SPAWN_SAFETY.get();
            if(!ready(level,pos)||!level.isPositionEntityTicking(pos)||!InfectionEcology.ambientSource(level,pos,census)||Math.abs(pos.getY()-player.getY())>GameplayBalanceConfig.SPAWN_HEIGHT.get()
                    ||players.stream().anyMatch(p->p.distanceToSqr(pos.getCenter())<(double)safety*safety))continue;
            var tier=OutbreakRules.ambientTier(CityEcology.stage(level,pos),(int)common,developed,mature,ancient,
                    OutbreakConfig.COMMON_RESERVE.get(),CityEcology.populationCap(level,pos),level.random.nextDouble());
            boolean airborne=AirPopulation.wantsFlyer(CityEcology.stage(level,pos),flyerRoll)
                    &&AirPopulation.spawnFlyer(level,pos);
            if(airborne)flyerRoll=100;
            if(airborne||spawnAt(level,pos,tier)!=null){births++;playerBirths++;if(CityEcology.zone(level,pos)!=DistrictThreat.Zone.GREEN&&level.random.nextDouble()<OutbreakData.scaleChance(GameplayBalanceConfig.SEED_CHANCE.get(),chanceMult))seed(level,pos);if(births>=batchLimit || playerBirths>=quota)break;
                var newborn=level.getEntitiesOfClass(Mob.class,player.getBoundingBox().inflate(96),PopulationGuard::infected);
                if (newborn.size() >= localCap) break;
                common=newborn.stream().filter(m->m instanceof com.codex.blacklight.entity.BlacklightCommonInfected).count();developed=0;mature=0;ancient=0;
                for(var body:newborn)if(body instanceof BlacklightInfectedHost host&&!host.hasMultipartBody()){developed++;if(host.tissueAge()>=TissueGrowth.MATURITY_TICKS)mature++;if(host.tissueAge()>=TissueGrowth.ANCIENT_TICKS)ancient++;}
            }
            }
        }
        // Original P1: hydras are not hatched; late in the outbreak they erupt from the ground in
        // red zones of both the overworld and the city dimension.
        wildHydra(level,players.get(offset));
        }
    }

    private static void exposeNearby(ServerLevel level, net.minecraft.server.level.ServerPlayer player, double multiplier) {
        int stage = CityEcology.stage(level, player.blockPosition());
        // Roll once, before the entity query. One exposure can affect at most one mob.
        if (level.random.nextDouble() >= OutbreakData.scaleChance(GameplayBalanceConfig.exposureChance(stage), multiplier)) return;
        var area = player.getBoundingBox().inflate(GameplayBalanceConfig.EXPOSURE_RADIUS.get());
        var targets = level.getEntitiesOfClass(Mob.class, area,
                m -> InfectionEcology.naturalEligible(m) && !sanctuary(level, m.blockPosition()));
        if (targets.isEmpty()) return;
        // A cave or ocean full of distant mobs must not absorb every surface exposure.
        // Bound tissue / colony lookups even when a mod adds hundreds of animals.
        // Further candidates only use the live entity index. Never retry a veto or a failed roll.
        int start = level.random.nextInt(targets.size());
        int radius = InfectionEcologyConfig.value(InfectionEcologyConfig.SOURCE_RADIUS);
        for (int i = 0; i < Math.min(32, targets.size()); ++i) {
            var target = targets.get((start + i) % targets.size());
            var pos = target.blockPosition();
            boolean exposed = i < 8 ? InfectionEcology.hasSource(level, pos)
                    : InfectionEcology.hasLivingSource(level, pos, radius);
            if (!exposed) continue;
            if (CityEcology.ambientAllowed(level, pos, level.random.nextInt(100)))
                BlacklightInfectionSystem.infectNaturally(target, null);
            return;
        }
    }
}
