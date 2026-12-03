package com.codex.blacklight.city;

import com.codex.blacklight.registry.ModWorldgen;
import com.codex.blacklight.world.BossSiteBlock;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.placement.*;
import net.minecraft.world.level.levelgen.structure.pools.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import java.util.Optional;

/** One seeded street scene in the Futian district of the Blacklight world. */
public final class MotherPlazaStructure extends Structure {
    public static final MapCodec<MotherPlazaStructure> CODEC=simpleCodec(MotherPlazaStructure::new);
    // Surveyed 33 x 33 street lots: flat, dry and clear of civic landmarks and hive entrances.
    private static final BlockPos[] LOTS = {
            new BlockPos(144,63,912), new BlockPos(176,63,1088), new BlockPos(112,63,240), new BlockPos(1088,63,960),
            new BlockPos(1328,63,960), new BlockPos(1200,63,656), new BlockPos(1088,63,432), new BlockPos(800,63,448),
            new BlockPos(1328,63,192), new BlockPos(96,63,416), new BlockPos(384,63,1168), new BlockPos(1088,63,80),
            new BlockPos(288,63,672), new BlockPos(864,63,272), new BlockPos(784,63,64), new BlockPos(560,63,64),
            new BlockPos(192,63,80), new BlockPos(352,63,496), new BlockPos(496,63,368), new BlockPos(1216,63,1168)
    };
    // Keep the original structure-start chunks so an existing world's recorded start stays authoritative.
    // The offsets fit the complete 33 x 77 delivery street on dry ground, below an open skyline.
    private static final int[][] STREET_OFFSETS = {
            {28,-116}, {0,-44}, {0,-8}, {0,0}, {0,0},
            {0,-40}, {-44,0}, {-72,-112}, {-84,20}, {16,-12},
            {0,-24}, {20,-16}, {0,0}, {-12,-40}, {8,-40},
            {-4,-16}, {88,-36}, {-24,-4}, {0,-40}, {36,-24}
    };
    private static int index(long seed){return Math.floorMod(CityLayout.hash(seed,378551,37),LOTS.length);}
    private static BlockPos anchor(long seed){return LOTS[index(seed)];}
    public static BlockPos origin(long seed){
        int i=index(seed);
        return LOTS[i].offset(STREET_OFFSETS[i][0],0,STREET_OFFSETS[i][1]);
    }
    public static boolean matchesLot(long seed, BlockPos pos){
        return origin(seed).equals(pos) || anchor(seed).equals(pos);
    }
    private static boolean hasPump(ServerLevel level, BlockPos at){
        if(level.getChunkSource().getChunkNow(at.getX()>>4, at.getZ()>>4)==null) return false;
        var state=level.getBlockState(at);
        return state.getBlock() instanceof BossSiteBlock && state.getValue(BossSiteBlock.MOTHER)
                && level.getBlockEntity(at) instanceof com.codex.blacklight.world.PumpStation;
    }
    private static BlockPos installedOrigin(ServerLevel level){
        var data=CityData.get(level);
        var legacy=anchor(level.getSeed());
        var surveyed=origin(level.getSeed());
        if(data.motherPlazaCharted) return data.motherPlazaLegacy && !legacy.equals(surveyed) ? legacy : surveyed;
        return !legacy.equals(surveyed) && hasPump(level,legacy.offset(16,1,28)) ? legacy : surveyed;
    }
    private static void markCharted(ServerLevel level, CityData data, BlockPos resolvedOrigin){
        var legacy=anchor(level.getSeed());
        var surveyed=origin(level.getSeed());
        data.motherPlazaLegacy=resolvedOrigin.equals(legacy) && !legacy.equals(surveyed);
        data.motherPlazaCharted=true;
        data.setDirty();
    }
    public static BlockPos console(ServerLevel level){return installedOrigin(level).offset(16,1,28);}
    public static BlockPos console(long worldSeed){return origin(worldSeed).offset(16,1,28);}
    private static final ResourceLocation ID=ResourceLocation.fromNamespaceAndPath("blacklight","mother_plaza");

    public MotherPlazaStructure(StructureSettings settings){super(settings);}
    public static final class Placement extends RandomSpreadStructurePlacement {
        public static final MapCodec<Placement> CODEC=MapCodec.unit(Placement::new);
        private Placement(){ super(1,0,RandomSpreadType.LINEAR,378551); }
        @Override public ChunkPos getPotentialStructureChunk(long seed,int x,int z){return new ChunkPos(anchor(seed));}
        @Override public StructurePlacementType<?> type(){return ModWorldgen.PLAZA_LOCATION.get();}
    }
    @Override public Optional<GenerationStub> findGenerationPoint(GenerationContext context){
        var origin=origin(context.seed());
        if(!(context.chunkGenerator() instanceof BlacklightWorldGenerator) || !new ChunkPos(anchor(context.seed())).equals(context.chunkPos()))
            return Optional.empty();
        var element=StructurePoolElement.single("blacklight:mother_plaza").apply(StructureTemplatePool.Projection.RIGID);
        var manager=context.structureTemplateManager();
        return Optional.of(new GenerationStub(origin,builder->builder.addPiece(new PoolElementStructurePiece(
                manager,element,origin,0,Rotation.NONE,element.getBoundingBox(manager,origin,Rotation.NONE),net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings.IGNORE_WATERLOGGING))));
    }
    @Override public StructureType<?> type(){return ModWorldgen.MOTHER_PLAZA.get();}

    /** Existing saves can have fully explored this fixed city block before the encounter was added. */
    public static boolean chart(ServerLevel level){
        if(!level.dimension().equals(CityTravel.WORLD) || !level.getServer().getWorldData().worldGenOptions().generateStructures()
                || !(level.getChunkSource().getGenerator() instanceof BlacklightWorldGenerator generator)) return false;
        var data=CityData.get(level);
        if(data.motherPlazaCharted) return true;
        var candidate=origin(level.getSeed());
        var border=level.getWorldBorder();
        if(!border.isWithinBounds(candidate) || !border.isWithinBounds(candidate.offset(32,0,76))) return false;
        var origin=installedOrigin(level);
        if(!border.isWithinBounds(origin) || !border.isWithinBounds(origin.offset(32,0,76))) return false;
        var console=origin.offset(16,1,28);
        var startChunk=new ChunkPos(anchor(level.getSeed()));
        var structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(ID);
        var start=level.getChunk(startChunk.x,startChunk.z).getStartForStructure(structure);
        boolean existing=hasPump(level,console);
        if(existing && level.getBlockState(origin.offset(8,1,68)).is(com.codex.blacklight.registry.ModBlocks.FIELD_POST.get())){
            markCharted(level, data, origin);
            return true;
        }
        if(!existing && start!=null && start.isValid()) return false;
        var template=level.getStructureManager().get(ID).orElse(null);
        if(template==null) return false;
        var size=template.getSize();
        // Only retrofit intact atlas terrain; comparison includes air, pavement and block entities.
        var cursor=new BlockPos.MutableBlockPos();
        for(int x=0;x<size.getX();x++) for(int z=existing?33:0;z<size.getZ();z++){
            int wx=origin.getX()+x, wz=origin.getZ()+z;
            var column=generator.getBaseColumn(wx,wz,level,level.getChunkSource().randomState());
            for(int y=origin.getY();y<origin.getY()+size.getY();y++){
                cursor.set(wx,y,wz);
                if(level.getBlockEntity(cursor)!=null || level.getBlockState(cursor)!=column.getBlock(y)) return existing;
            }
        }
        var settings=new StructurePlaceSettings().setIgnoreEntities(true);
        if(existing) settings.setBoundingBox(BoundingBox.fromCorners(origin.offset(0,0,33),origin.offset(size.getX()-1,size.getY()-1,size.getZ()-1)));
        boolean placed=template.placeInWorld(level,origin,origin,settings,level.random,2);
        if(placed){markCharted(level, data, origin);}
        return placed;
    }

    private static final net.minecraft.server.level.TicketType<ChunkPos> CHART_TICKET =
            net.minecraft.server.level.TicketType.create("blacklight_plaza_chart", java.util.Comparator.comparingLong(ChunkPos::toLong));
    private static final java.util.Map<ServerLevel, ChartJob> CHART_JOBS = new java.util.WeakHashMap<>();

    public static void requestChart(ServerLevel level, java.util.UUID playerId,
            java.util.function.Consumer<BlockPos> onReady, Runnable onUnavailable) {
        if (!level.dimension().equals(CityTravel.WORLD) || !level.getServer().getWorldData().worldGenOptions().generateStructures()
                || !(level.getChunkSource().getGenerator() instanceof BlacklightWorldGenerator generator)) {
            onUnavailable.run();
            return;
        }
        var data = CityData.get(level);
        if (data.motherPlazaCharted) {
            onReady.accept(console(level));
            return;
        }
        var candidate = origin(level.getSeed());
        var anchorPos = anchor(level.getSeed());
        var border = level.getWorldBorder();
        if (!border.isWithinBounds(candidate) || !border.isWithinBounds(candidate.offset(32, 0, 76))) {
            onUnavailable.run();
            return;
        }
        var template = level.getStructureManager().get(ID).orElse(null);
        var structure = level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(ID);
        if (template == null || structure == null) {
            onUnavailable.run();
            return;
        }
        var job = CHART_JOBS.computeIfAbsent(level, ignored ->
                new ChartJob(level, generator, template, structure, candidate, anchorPos));
        if (job.waiters.stream().noneMatch(w -> w.playerId().equals(playerId))) {
            job.waiters.add(new ChartWaiter(playerId, onReady, onUnavailable));
        }
    }

    public static void tickCharts(net.minecraft.server.MinecraftServer server) {
        if (CHART_JOBS.isEmpty()) return;
        for (var level : java.util.List.copyOf(CHART_JOBS.keySet())) {
            var job = CHART_JOBS.get(level);
            if (job != null && job.step()) {
                job.releaseTickets();
                CHART_JOBS.remove(level, job);
            }
        }
    }

    public static void unloadChart(ServerLevel level) {
        var job = CHART_JOBS.remove(level);
        if (job != null) job.releaseTickets();
    }

    public static void stoppingCharts(net.minecraft.server.MinecraftServer server) {
        var it = CHART_JOBS.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (entry.getKey().getServer() == server) {
                entry.getValue().releaseTickets();
                it.remove();
            }
        }
    }

    private record ChartWaiter(java.util.UUID playerId, java.util.function.Consumer<BlockPos> onReady, Runnable onUnavailable) {}

    private static final class ChartJob {
        final ServerLevel level;
        final BlacklightWorldGenerator generator;
        final net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate template;
        final Structure structure;
        final ChunkPos startChunk;
        final java.util.List<ChunkPos> chunks;
        final java.util.Set<ChunkPos> heldTickets = new java.util.HashSet<>();
        final java.util.List<ChartWaiter> waiters = new java.util.ArrayList<>();
        ChunkPos loadingChunk;
        int requestedTick;
        int nextChunkIndex;
        boolean prepared;
        BlockPos origin;
        BlockPos console;
        boolean existing;
        net.minecraft.core.Vec3i size;
        int scanX;
        int scanZ;

        ChartJob(ServerLevel level, BlacklightWorldGenerator generator,
                 net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate template,
                 Structure structure, BlockPos candidate, BlockPos anchorPos) {
            this.level = level;
            this.generator = generator;
            this.template = template;
            this.structure = structure;
            this.startChunk = new ChunkPos(anchorPos);
            var set = new java.util.LinkedHashSet<ChunkPos>();
            set.add(this.startChunk);
            addFootprint(set, candidate, template.getSize());
            addFootprint(set, anchorPos, template.getSize());
            this.chunks = java.util.List.copyOf(set);
        }

        private static void addFootprint(java.util.Set<ChunkPos> set, BlockPos base, net.minecraft.core.Vec3i sz) {
            int minX = base.getX() >> 4, maxX = (base.getX() + sz.getX()) >> 4;
            int minZ = base.getZ() >> 4, maxZ = (base.getZ() + sz.getZ()) >> 4;
            for (int cx = minX; cx <= maxX; cx++) {
                for (int cz = minZ; cz <= maxZ; cz++) {
                    set.add(new ChunkPos(cx, cz));
                }
            }
        }

        boolean step() {
            waiters.removeIf(w -> {
                var p = level.getServer().getPlayerList().getPlayer(w.playerId());
                return p == null || p.isRemoved() || !p.isAlive() || p.level() != level;
            });
            if (waiters.isEmpty()) return true;
            var data = CityData.get(level);
            if (data.motherPlazaCharted) {
                finishReady(console(level));
                return true;
            }
            if (!prepared) {
                if (loadingChunk != null) {
                    if (level.getChunkSource().getChunkNow(loadingChunk.x, loadingChunk.z) != null) {
                        loadingChunk = null;
                        nextChunkIndex++;
                    } else if (level.getServer().getTickCount() - requestedTick > 600) {
                        failAll();
                        return true;
                    } else {
                        return false;
                    }
                }
                while (nextChunkIndex < chunks.size()) {
                    var cp = chunks.get(nextChunkIndex);
                    if (heldTickets.add(cp)) {
                        level.getChunkSource().addRegionTicket(CHART_TICKET, cp, 0, cp);
                    }
                    if (level.getChunkSource().getChunkNow(cp.x, cp.z) != null) {
                        nextChunkIndex++;
                    } else {
                        loadingChunk = cp;
                        requestedTick = level.getServer().getTickCount();
                        return false;
                    }
                }
                var border = level.getWorldBorder();
                origin = installedOrigin(level);
                if (!border.isWithinBounds(origin) || !border.isWithinBounds(origin.offset(32, 0, 76))) {
                    failAll();
                    return true;
                }
                console = origin.offset(16, 1, 28);
                var loadedStart = level.getChunkSource().getChunkNow(startChunk.x, startChunk.z);
                var start = loadedStart == null ? null : loadedStart.getStartForStructure(structure);
                existing = hasPump(level, console);
                if (existing && level.getBlockState(origin.offset(8, 1, 68)).is(com.codex.blacklight.registry.ModBlocks.FIELD_POST.get())) {
                    markCharted(level, data, origin);
                    finishReady(console);
                    return true;
                }
                if (!existing && start != null && start.isValid()) {
                    failAll();
                    return true;
                }
                size = template.getSize();
                scanX = 0;
                scanZ = existing ? 33 : 0;
                prepared = true;
            }
            var cursor = new BlockPos.MutableBlockPos();
            int budget = 256;
            while (scanX < size.getX() && budget-- > 0) {
                int wx = origin.getX() + scanX, wz = origin.getZ() + scanZ;
                var column = generator.getBaseColumn(wx, wz, level, level.getChunkSource().randomState());
                for (int y = origin.getY(); y < origin.getY() + size.getY(); y++) {
                    cursor.set(wx, y, wz);
                    if (level.getBlockEntity(cursor) != null || level.getBlockState(cursor) != column.getBlock(y)) {
                        if (existing) {
                            markCharted(level, data, origin);
                            finishReady(console);
                        } else failAll();
                        return true;
                    }
                }
                scanZ++;
                if (scanZ >= size.getZ()) {
                    scanZ = existing ? 33 : 0;
                    scanX++;
                }
            }
            if (scanX < size.getX()) return false;
            var settings = new StructurePlaceSettings().setIgnoreEntities(true);
            if (existing) settings.setBoundingBox(BoundingBox.fromCorners(origin.offset(0, 0, 33), origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1)));
            boolean placed = template.placeInWorld(level, origin, origin, settings, level.random, 2);
            if (placed) {
                markCharted(level, data, origin);
                finishReady(console);
            } else {
                failAll();
            }
            return true;
        }

        private void finishReady(BlockPos dest) {
            releaseTickets();
            for (var waiter : java.util.List.copyOf(waiters)) {
                waiter.onReady().accept(dest);
            }
            waiters.clear();
        }

        private void failAll() {
            releaseTickets();
            for (var waiter : java.util.List.copyOf(waiters)) {
                waiter.onUnavailable().run();
            }
            waiters.clear();
        }

        void releaseTickets() {
            for (var cp : heldTickets) {
                level.getChunkSource().removeRegionTicket(CHART_TICKET, cp, 0, cp);
            }
            heldTickets.clear();
            loadingChunk = null;
        }
    }
}
