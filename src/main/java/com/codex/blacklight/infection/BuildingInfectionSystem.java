package com.codex.blacklight.infection;

import com.codex.blacklight.city.*;
import com.codex.blacklight.registry.*;
import com.codex.blacklight.world.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.eventbus.api.SubscribeEvent;
/** Surface-connected building colonisation. Work, storage and brood all have independent bounds. */
public final class BuildingInfectionSystem {
    private static final ThreadLocal<java.util.Set<ServerLevel>> ADVANCING=ThreadLocal.withInitial(java.util.HashSet::new);
    private BuildingInfectionSystem() {}

    public static boolean allowedSite(ServerLevel level, BlockPos p) {
        if (!CityTravel.isCity(level.dimension())) return true;
        if (!CityConfig.SPREAD.get() || !CityData.get(level).spread) return false;
        if (WorldOutbreakSystem.sanctuary(level,p)) return false;
        // The authored hives already have their own seven-port lifecycle. Never create a second
        // invisible producer on the same building, even after that original hive was destroyed.
        for (int hive = 0; hive < 2; hive++)
            if (CitySystem.port(level, hive, 0).distSqr(p) < 96 * 96) return false;
        return true;
    }
    private static boolean ready(ServerLevel level, BlockPos p) {
        if (level.isOutsideBuildHeight(p) || !level.getWorldBorder().isWithinBounds(p) || !level.hasChunkAt(p)) return false;
        // Support tests and collision queries may touch a neighbour; guard the full footprint.
        for (int x : new int[]{-1, 1}) for (int z : new int[]{-1, 1})
            if (!level.hasChunkAt(p.offset(x, 0, z))) return false;
        return true;
    }
    public enum PlacementReject {
        SANCTUARY, CITY_SPREAD_OFF, NEAR_AUTHORED_HIVE, NEAR_COLONY, NEAR_CLEARED, COLONY_LIMIT, CLEARED_LIMIT, TERRAIN_INHIBITOR;
        public String translationKey() {
            return "building.blacklight.reject." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }
    public static PlacementReject diagnosePlacement(ServerLevel level, BlockPos pos, boolean manual) {
        if (TerrainWards.protects(level, pos)) return PlacementReject.TERRAIN_INHIBITOR;
        var data = BuildingInfectionData.get(level);
        data.compactCleared();
        if (data.colonies.size() >= 64 || data.activeColonies() >= BuildingInfectionConfig.COLONIES.get())
            return PlacementReject.COLONY_LIMIT;
        if (!manual && data.clearedSites.size() >= BuildingInfectionData.MAX_CLEARED)
            return PlacementReject.CLEARED_LIMIT;
        if (CityTravel.isCity(level.dimension())) {
            if (!CityConfig.SPREAD.get() || !CityData.get(level).spread) return PlacementReject.CITY_SPREAD_OFF;
            if (WorldOutbreakSystem.sanctuary(level, pos)) return PlacementReject.SANCTUARY;
            for (int hive = 0; hive < 2; hive++)
                if (CitySystem.port(level, hive, 0).distSqr(pos) < 96 * 96) return PlacementReject.NEAR_AUTHORED_HIVE;
        }
        int span = BuildingInfectionConfig.RADIUS.get() * 2;
        for (var c : data.colonies)
            if ((!manual || !c.dead) && Math.abs(c.origin.getX() - pos.getX()) <= span
                    && Math.abs(c.origin.getZ() - pos.getZ()) <= span) return PlacementReject.NEAR_COLONY;
        if (!manual) {
            for (long site : data.clearedSites) {
                var cleared = BlockPos.of(site);
                if (Math.abs(cleared.getX() - pos.getX()) <= span
                        && Math.abs(cleared.getZ() - pos.getZ()) <= span) return PlacementReject.NEAR_CLEARED;
            }
        }
        return null;
    }
    public static boolean canRegister(ServerLevel level, BlockPos pos) {
        return diagnosePlacement(level, pos, false) == null;
    }
    public static boolean register(ServerLevel level, BlockPos pos) {
        return register(level, pos, false);
    }
    public static boolean register(ServerLevel level, BlockPos pos, boolean manual) {
        if (diagnosePlacement(level, pos, manual) != null) return false;
        var data = BuildingInfectionData.get(level);
        if (manual) {
            int span = BuildingInfectionConfig.RADIUS.get() * 2;
            data.clearedSites.removeIf(site -> {
                var cleared = BlockPos.of(site);
                return Math.abs(cleared.getX() - pos.getX()) <= span && Math.abs(cleared.getZ() - pos.getZ()) <= span;
            });
            data.colonies.removeIf(c -> c.dead && Math.abs(c.origin.getX() - pos.getX()) <= span
                    && Math.abs(c.origin.getZ() - pos.getZ()) <= span);
        }
        data.compactCleared();
        var colony = new BuildingInfectionData.Colony(pos);
        neighbours(colony, pos);
        data.colonies.add(colony); data.setDirty(); return true;
    }
    public static void destroy(ServerLevel level, BlockPos pos) {
        var data = BuildingInfectionData.get(level);
        for (var c : data.colonies) if (c.origin.equals(pos) && !c.dead) {
            c.dead = true; c.frontier.clear(); data.rememberCleared(c); data.setDirty();
            CityEcology.cleared(level,pos);
        }
    }
    public static void considerNaturalCore(ServerLevel level, BlockPos tissue, RandomSource random) {
        if (!BuildingInfectionConfig.ENABLED.get() || !BuildingInfectionConfig.NATURAL_SEEDS.get()
                || !WorldOutbreakSystem.active(level)
                || !level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)
                || random.nextDouble() >= OutbreakData.scaleChance(com.codex.blacklight.config.GameplayBalanceConfig.CORE_CHANCE.get(), OutbreakData.infectionChanceMultiplier(level))
                || !ready(level, tissue) || !allowedSite(level, tissue)) return;
        var state = level.getBlockState(tissue);
        if (!state.is(ModBlocks.TISSUE_ATTACHMENT.get())) return;
        Direction support=null;
        // A floor patch beside an ordinary building must be able to climb that building too;
        // using only the patch's existing support would require the wall to be infected already.
        for(var side:Direction.Plane.HORIZONTAL) {
            boolean wallFound=true;
            for(int y=0;y<=2;y++) {
                var wall=tissue.relative(side).above(y);
                if(!ready(level,wall)||!validSupport(level,wall,side.getOpposite())) { wallFound=false;break; }
            }
            if(wallFound) { support=side;break; }
        }
        if(support==null) return;
        if (!canRegister(level,tissue)) return;
        if(NaturalInfectionPlacement.place(level,tissue, ModBlocks.BUILDING_CORE.get().defaultBlockState()
                .setValue(BuildingInfectionCoreBlock.FACING, support.getOpposite()))) BuildingOccupation.establish(level,tissue);
    }

    /** Stage III+ remote spore-sac building core seeding, reusing full support & sanctuary guards. */
    public static boolean trySeedRemoteApexCore(ServerLevel level, BlockPos tissue) {
        if (!BuildingInfectionConfig.ENABLED.get() || !BuildingInfectionConfig.NATURAL_SEEDS.get()
                || !WorldOutbreakSystem.active(level)
                || !level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)
                || !ready(level, tissue) || !allowedSite(level, tissue)
                || CityEcology.zone(level, tissue) == DistrictThreat.Zone.GREEN) {
            return false;
        }
        var current = level.getBlockState(tissue);
        if (!current.isAir() && !current.canBeReplaced()) return false;
        Direction support = null;
        for (var side : Direction.Plane.HORIZONTAL) {
            boolean wallFound = true;
            for (int y = 0; y <= 2; y++) {
                var wall = tissue.relative(side).above(y);
                if (!ready(level, wall) || !validSupport(level, wall, side.getOpposite())) {
                    wallFound = false;
                    break;
                }
            }
            if (wallFound) { support = side; break; }
        }
        if (support == null || !canRegister(level, tissue)) return false;
        if (NaturalInfectionPlacement.place(level, tissue, ModBlocks.BUILDING_CORE.get().defaultBlockState()
                .setValue(BuildingInfectionCoreBlock.FACING, support.getOpposite()))) {
            BuildingOccupation.establish(level, tissue);
            return true;
        }
        return false;
    }
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.LevelTickEvent event){if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        if (!(event.level instanceof ServerLevel level)) return;
        if (level.getGameTime() % 5L == 0L) advance(level);
    }
    /** One scheduled batch; public for dedicated-server acceptance without speeding up world time. */
    public static int advance(ServerLevel level) {
        var active=ADVANCING.get();if(!active.add(level))return 0;
        try{return advanceOnce(level);}finally{active.remove(level);if(active.isEmpty())ADVANCING.remove();}
    }
    private static int advanceOnce(ServerLevel level) {
        if (!BuildingInfectionConfig.ENABLED.get()
                || !level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) return 0;
        var data = BuildingInfectionData.get(level);
        if (data.colonies.isEmpty()) return 0;
        int recovered=BuildingAssimilation.recover(level,data,BuildingInfectionConfig.WORK.get());
        if(data.colonies.isEmpty()||!WorldOutbreakSystem.active(level))return recovered;
        int speed = com.codex.blacklight.apex.ApexWorldData.get(level).effectiveGrowthSpeed();
        double speedMult = OutbreakData.infectionSpeedMultiplier(level);
        double spawnMult = OutbreakData.spawnRateMultiplier(level);
        boolean immediateDirty=false,periodicDirty=false;
        for (var c : java.util.List.copyOf(data.colonies)) {
            c.sustained=false;
            if (c.dead || c.assimilating || c.brooding || !ready(level, c.origin) || !level.isPositionEntityTicking(c.origin) || !allowedSite(level, c.origin)) continue;
            var core = level.getBlockState(c.origin);
            if (!core.is(ModBlocks.BUILDING_CORE.get())) { destroy(level,c.origin); immediateDirty=true; continue; }
            BuildingOccupation.tick(level,c);
            ColonyFeeding.tick(level,c);
            if (speed > 1 && speedMult > 0.0D) {
                c.supply.receive((int) Math.max(1L, Math.round(speed * 6.0D * speedMult)));
            }
            if(!c.supply.maintain(5,c.massBlocks)){periodicDirty=true;continue;}
            c.sustained=true;
            if (speedMult > 0.0D) {
                c.activeTicks = (int)Math.min(Integer.MAX_VALUE, (long)c.activeTicks + Math.max(1L, Math.round(5.0D * speed * speedMult)));
            }
            int maturity = BuildingInfectionConfig.MATURITY.get() * 20;
            int next = c.activeTicks >= maturity && c.surfaces.size() >= 256 ? 3
                    : c.activeTicks >= maturity / 2 && c.surfaces.size() >= 96 ? 2
                    : c.activeTicks >= maturity / 6 && c.surfaces.size() >= 24 ? 1 : 0;
            int prevStage = c.stage;
            c.stage = Math.max(c.stage, next);
            if (prevStage < 3 && c.stage >= 3) {
                com.codex.blacklight.apex.ApexVirusEngine.awardColonyAssimilation(level, 250);
            }
            if (core.getValue(TissueAttachmentBlock.AGE) != c.stage && !TerrainWards.protects(level, c.origin)) {
                level.setBlock(c.origin, core.setValue(TissueAttachmentBlock.AGE, c.stage), 2);
                immediateDirty=true;
            }
            if (spawnMult > 0.0D) {
                int broodInterval=OutbreakData.scaleInterval(com.codex.blacklight.config.GameplayBalanceConfig.BROOD_TICKS.get(), spawnMult);
                if (c.stage == 3 && (c.broodTicks=Math.min(broodInterval,c.broodTicks+5*Math.min(2,speed))) >= broodInterval) {
                    // Every roll consumes an interval; a failed roll cannot reroll each five ticks.
                    c.broodTicks=0;
                    if(level.random.nextDouble()<com.codex.blacklight.config.GameplayBalanceConfig.BROOD_CHANCE.get()&&hatch(level,c))immediateDirty=true;
                }
            }
            periodicDirty=true;
        }
        int used = recovered, attempts = 0, budget = speedMult <= 0.0D ? 0 : OutbreakData.scaleCap(Math.min(64, BuildingInfectionConfig.WORK.get() * Math.min(4, speed)), speedMult);
        while (used < budget && attempts++ < budget * data.colonies.size()) {
            var c = data.colonies.get(Math.floorMod(data.cursor++, data.colonies.size()));
            if (c.dead || c.assimilating || c.brooding || !ready(level,c.origin) || !level.isPositionEntityTicking(c.origin) || !allowedSite(level,c.origin)) continue;
            // Reopen one own obstructing cell per shared operation, including old starved cores.
            if(BuildingBiomassSystem.openMouth(level,c)){used++;immediateDirty=true;continue;}
            if(!c.sustained||c.supply.reserve()==0)continue;
            if(c.autonomous&&c.supply.reserve()<BuildingOccupation.growthReserve(level,c)+3)continue;
            // Surface expansion, volume, surface aging, volume share this dimension's budget.
            if(c.workTurns==3&&BuildingInfectionConfig.ASSIMILATE.get())BuildingAssimilation.step(level,c);
            else if((c.workTurns&1)==1&&BuildingInfectionConfig.VOLUME.get())BuildingBiomassSystem.step(level,c);
            else if(c.workTurns==2||c.frontier.isEmpty()||c.surfaces.size()>=BuildingInfectionConfig.SURFACES.get())ageSurface(level,c);
            else growSurface(level,c);
            c.workTurns=(c.workTurns+1)%4;
            used++; immediateDirty=true;
        }
        if(immediateDirty||(periodicDirty&&level.getGameTime()%200==0))data.setDirty();
        return used;
    }

    /** Instant server-side fast-forward for nearby active building colonies (works cleanly on both 1.20.1 & 1.21.1). */
    public static int fastForward(ServerLevel level, int seconds) {
        if (!BuildingInfectionConfig.ENABLED.get() || !level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) return 0;
        int sec = net.minecraft.util.Mth.clamp(seconds, 1, 600);
        var data = BuildingInfectionData.get(level);
        if (data.colonies.isEmpty()) return 0;
        var loaded = new java.util.ArrayList<BuildingInfectionData.Colony>();
        for (var c : java.util.List.copyOf(data.colonies)) {
            if (c.dead || c.assimilating || c.brooding || !ready(level, c.origin)
                    || !level.isPositionEntityTicking(c.origin) || !allowedSite(level, c.origin)) continue;
            var core = level.getBlockState(c.origin);
            if (!core.is(ModBlocks.BUILDING_CORE.get())) continue;
            c.activeTicks = (int) Math.min(Integer.MAX_VALUE, (long) c.activeTicks + sec * 20L);
            c.supply.receive(Math.min(40000, sec * 40));
            c.sustained = true;
            if (c.stage < 1) c.stage = 1;
            int maturity = BuildingInfectionConfig.MATURITY.get() * 20;
            int next = c.activeTicks >= maturity ? 3 : c.activeTicks >= maturity / 2 ? 2 : 1;
            c.stage = Math.max(c.stage, next);
            if (core.getValue(TissueAttachmentBlock.AGE) != c.stage && !TerrainWards.protects(level, c.origin)) {
                level.setBlock(c.origin, core.setValue(TissueAttachmentBlock.AGE, c.stage), 2);
            }
            if (c.mass == null && core.hasProperty(BuildingInfectionCoreBlock.FACING)) {
                c.mass = BuildingBiomassPlan.find(level, c.origin, core.getValue(BuildingInfectionCoreBlock.FACING));
            }
            loaded.add(c);
        }
        if (loaded.isEmpty()) return 0;
        int placed = 0;
        int maxSteps = Math.min(3000, sec * 15);
        for (int i = 0; i < maxSteps; i++) {
            var c = loaded.get(i % loaded.size());
            if ((i % 3) == 0 && !c.frontier.isEmpty() && c.surfaces.size() < BuildingInfectionConfig.SURFACES.get()) {
                growSurface(level, c);
            }
            if (BuildingInfectionConfig.VOLUME.get() && BuildingBiomassSystem.step(level, c)) {
                placed++;
            }
            BuildingBiomassSystem.openMouth(level, c);
        }
        data.setDirty();
        int terrainConverted = com.codex.blacklight.apex.ApexTerrainSpread.stepWave(level, Math.min(1500, sec * 10), true);
        return placed + terrainConverted;
    }
    private static boolean validSupport(ServerLevel level, BlockPos pos, Direction face) {
        var block = level.getBlockState(pos);
        return !TerrainWards.protects(level, pos) && !block.hasBlockEntity() && block.getFluidState().isEmpty() && block.getDestroySpeed(level,pos) >= 0
                && block.isFaceSturdy(level, pos, face);
    }
    private static Direction support(ServerLevel level, BlockPos pos) {
        // Prefer walls over the floor, so growth climbs the facade instead of staying a carpet.
        for (var face : new Direction[]{Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST,Direction.DOWN,Direction.UP})
            if (validSupport(level, pos.relative(face), face.getOpposite())) return face;
        return null;
    }
    private static boolean inRange(BuildingInfectionData.Colony c, BlockPos pos) {
        return Math.abs(pos.getX()-c.origin.getX()) <= BuildingInfectionConfig.RADIUS.get()
                && Math.abs(pos.getZ()-c.origin.getZ()) <= BuildingInfectionConfig.RADIUS.get()
                && Math.abs(pos.getY()-c.origin.getY()) <= BuildingInfectionConfig.HEIGHT.get();
    }
    private static void neighbours(BuildingInfectionData.Colony c, BlockPos pos) {
        for (int x=-1;x<=1;x++) for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++) {
            int distance=Math.abs(x)+Math.abs(y)+Math.abs(z);
            if (distance==0 || distance>2) continue; // surface edge/corner turns, never a detached jump
            var next=pos.offset(x,y,z);
            if (inRange(c,next)) c.offer(next);
        }
    }
    private static void growSurface(ServerLevel level, BuildingInfectionData.Colony c) {
        if (c.frontier.isEmpty()) return;
        long key = c.frontier.removeFirst(); var pos=BlockPos.of(key);
        if (!ready(level,pos) || !level.isPositionEntityTicking(pos)) { c.frontier.addLast(key); return; }
        if (!inRange(c,pos) || !allowedSite(level,pos)) return;
        // Keep the edge available after removal, without spending nutrients or losing it to seen.
        if (TerrainWards.protects(level, pos)) { c.frontier.addLast(key); return; }
        var previous=level.getBlockState(pos);
        if (!previous.isAir() && !previous.is(ModBlocks.TISSUE_ATTACHMENT.get())) return;
        var direction=support(level,pos); if(direction==null) return;
        int u=direction.getAxis()==Direction.Axis.X?pos.getZ()-c.origin.getZ():pos.getX()-c.origin.getX();
        int v=direction.getAxis()==Direction.Axis.Y?pos.getZ()-c.origin.getZ():pos.getY()-c.origin.getY();
        var pattern=BuildingTissuePattern.at(c.origin.asLong() ^ level.getSeed(),u,v,direction.getAxis()!=Direction.Axis.Y);
        neighbours(c,pos); // Traverse the bounded facade, leaving designed gaps in its coverage.
        if(!pattern.covered()&&previous.isAir()) return;
        var tissue=ModBlocks.TISSUE_ATTACHMENT.get().defaultBlockState()
                .setValue(TissueAttachmentBlock.FACING,direction)
                .setValue(TissueAttachmentBlock.AGE,0)
                .setValue(TissueAttachmentBlock.VARIANT,pattern.variant());
        // Do not erase an older patch when the frontier encounters it.
        if(previous.isAir()){
            if(!c.supply.pay(1)){c.frontier.addFirst(key);return;}
            if(!NaturalInfectionPlacement.place(level,pos,tissue)){c.supply.refund(1);return;}
        }
        c.surfaces.add(key);
    }
    private static void ageSurface(ServerLevel level, BuildingInfectionData.Colony c) {
        if(c.surfaces.isEmpty()) return;
        var pos=BlockPos.of(c.surfaces.get(Math.floorMod(c.ageCursor++,c.surfaces.size())));
        if(!ready(level,pos)||!level.isPositionEntityTicking(pos)) return;
        var state=level.getBlockState(pos);
        if (TerrainWards.blocksGrowth(level, pos, state)) return;
        if(state.is(ModBlocks.TISSUE_ATTACHMENT.get())&&state.getValue(TissueAttachmentBlock.AGE)<c.stage)
            level.setBlock(pos,state.setValue(TissueAttachmentBlock.AGE,c.stage),3);
    }
    public static boolean hatch(ServerLevel level, BuildingInfectionData.Colony c) {
        if(c.brooding||c.assimilating)return false;int before=c.broodTicks;c.brooding=true;c.broodTicks=0;boolean accepted=false;
        try{accepted=hatchOnce(level,c);return accepted;}
        finally{c.brooding=false;if(!accepted)c.broodTicks=before;}
    }
    private static boolean hatchOnce(ServerLevel level, BuildingInfectionData.Colony c) {
        if(c.dead || c.stage<3 || !WorldOutbreakSystem.active(level)
                || !BuildingInfectionConfig.ENABLED.get() || !BuildingInfectionConfig.SPAWNS.get()
                || !level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                || level.getDifficulty()==Difficulty.PEACEFUL || !ready(level,c.origin)
                || !level.isPositionEntityTicking(c.origin) || !allowedSite(level,c.origin)
                || !level.getBlockState(c.origin).is(ModBlocks.BUILDING_CORE.get())) return false;
        double spawnMult=OutbreakData.spawnRateMultiplier(level);
        if(spawnMult<=0.0D)return false;
        if(CityTravel.isCity(level.dimension())&&(!CityConfig.SPAWNS.get()||!CityData.get(level).population)) return false;
        if(level.getEntitiesOfClass(Mob.class,new AABB(c.origin).inflate(48),PopulationGuard::occupant).size()>=OutbreakData.scaleCap(BuildingInfectionConfig.MOB_LIMIT.get(),spawnMult)) return false;
        if(!WorldOutbreakSystem.populationRoom(level,c.origin)) return false;
        int worldStage=CityEcology.stage(level,c.origin);
        int hunterEvery=com.codex.blacklight.config.GameplayBalanceConfig.HUNTER_EVERY.get();
        var tier=hunterEvery>0&&c.births%hunterEvery==0&&worldStage>=2?OutbreakRules.Tier.HUNTER
                :WorldOutbreakSystem.tierForPopulation(level,c.origin,level.random.nextDouble());
        int cost=ColonySupply.broodCost(tier);if(c.supply.reserve()<cost)return false;
        var direction=level.getBlockState(c.origin).getValue(BuildingInfectionCoreBlock.FACING);
        // A mature root can occupy the old straight-ahead outlet. Search flanking
        // ground as well, so a successful volumetric colony cannot seal its own brood.
        for(int lateral:new int[]{0,-3,3,-5,5,-7,7})for(int distance=2;distance<=8;distance++) for(int down=0;down<=3;down++) {
            var p=c.origin.relative(direction,distance).relative(direction.getClockWise(),lateral).below(down);
            if(!ready(level,p)||!level.isPositionEntityTicking(p)||!level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP)
                    || !level.getBlockState(p).getFluidState().isEmpty()) continue;
            if(!c.supply.pay(cost))return false;
            boolean joined=false;
            try{var child=WorldOutbreakSystem.spawnFromBuilding(level,p,tier);if(child!=null&&(c.dead||!level.getBlockState(c.origin).is(ModBlocks.BUILDING_CORE.get()))){child.discard();return false;}joined=child!=null;if(joined) {
                c.births++; BuildingInfectionData.get(level).setDirty();
                level.playSound(null,c.origin,net.minecraft.sounds.SoundEvents.SLIME_SQUISH,net.minecraft.sounds.SoundSource.HOSTILE,1,.6f);
                return true;
            }}finally{if(!joined)c.supply.refund(cost);}
        }
        return false;
    }
}
