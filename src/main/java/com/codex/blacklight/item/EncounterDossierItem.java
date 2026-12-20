package com.codex.blacklight.item;

import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.world.SurvivalGuide;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Decode each document in the dimension its chart describes. */
@EventBusSubscriber(modid = "blacklight")
public final class EncounterDossierItem extends Item {
    private record SiteKey(ResourceKey<Level> dimension, String site) {}
    private record Candidate(ChunkPos chunk, Holder<Structure> structure, RandomSpreadStructurePlacement placement, long distSqr) {}
    private static final class SearchJob {
        final ServerLevel level;
        final UUID playerId;
        final EncounterDossierItem item;
        final ItemStack document;
        long nextNotice;
        final List<Candidate> candidates;
        int checked;
        SearchJob(ServerLevel level, UUID playerId, EncounterDossierItem item, ItemStack document, List<Candidate> candidates) {
            this.level = level; this.playerId = playerId; this.item = item; this.document = document; this.candidates = candidates;
            this.nextNotice = level.getGameTime() + 40;
        }
        boolean step() {
            var player = level.getServer().getPlayerList().getPlayer(playerId);
            if (player == null || player.isRemoved()) return true;
            if (!player.isAlive() || player.isSpectator() || player.level() != level) {
                player.displayClientMessage(Component.translatable("survival.blacklight.survey_interrupted"), true);
                return true;
            }
            if (documentSlot(player, item, document) < 0) {
                player.displayClientMessage(Component.translatable("survival.blacklight.document_missing"), true);
                return true;
            }
            // Another reader may have found the destination while this request waited.
            var cached = CACHE.get(new SiteKey(level.dimension(), item.site));
            if (cached != null && cached.distSqr(player.blockPosition()) <= 4096.0 * 4096.0) {
                deliverMap(level, player, item, document, cached);
                return true;
            }
            if (level.getGameTime() >= nextNotice) {
                player.displayClientMessage(Component.translatable("survival.blacklight.survey_progress", checked, candidates.size()), true);
                nextNotice = level.getGameTime() + 40;
            }
            for (int budget = 0; budget < DossierSchedule.CANDIDATES_PER_PLAYER && checked < candidates.size(); budget++) {
                Candidate candidate = candidates.get(checked++);
                ChunkPos pos = candidate.chunk();
                var genState = level.getChunkSource().getGeneratorState();
                if (!candidate.placement().isStructureChunk(genState, pos.x, pos.z)) continue;
                var loaded = level.getChunkSource().getChunkNow(pos.x, pos.z);
                StructureCheckResult presence;
                if (loaded != null) {
                    var start = loaded.getStartForStructure(candidate.structure().value());
                    if (start == null || !start.isValid()) continue;
                    presence = StructureCheckResult.START_PRESENT;
                } else {
                    presence = level.structureManager().checkStructurePresence(pos, candidate.structure().value(), candidate.placement(), false);
                }
                if (presence == StructureCheckResult.START_NOT_PRESENT) continue;
                if (presence != StructureCheckResult.START_PRESENT) {
                    var generator = level.getChunkSource().getGenerator();
                    var context = new Structure.GenerationContext(level.registryAccess(), generator, generator.getBiomeSource(),
                            level.getChunkSource().randomState(), level.getStructureManager(), level.getSeed(), pos, level,
                            candidate.structure().value().biomes()::contains);
                    var stub = candidate.structure().value().findValidGenerationPoint(context);
                    if (stub.isEmpty()) continue;
                }
                // A rotated jigsaw's reference block may fall outside its start chunk.
                // Match the native locator for both existing and newly validated starts.
                BlockPos dest = candidate.placement().getLocatePos(pos);
                CACHE.put(new SiteKey(level.dimension(), item.site), dest.immutable());
                deliverMap(level, player, item, document, dest);
                return true;
            }
            if (checked >= candidates.size()) {
                FieldNotes.record(player, Component.translatable("survival.blacklight.no_site"));
                player.displayClientMessage(Component.translatable("survival.blacklight.no_site"), true);
                return true;
            }
            return false;
        }
    }

    private static final Map<SiteKey, BlockPos> CACHE = new HashMap<>();
    private static final LinkedHashMap<UUID, SearchJob> JOBS = new LinkedHashMap<>();
    private final String site;
    private final TagKey<Structure> destinations;

    public EncounterDossierItem(Properties properties, String site) {
        super(properties);
        this.site = site;
        destinations = TagKey.create(Registries.STRUCTURE, ResourceLocation.fromNamespaceAndPath("blacklight", site));
    }

    @Override public void appendHoverText(ItemStack stack, Item.TooltipContext context,
            List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("survival.blacklight.read." + site));
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (!(level instanceof ServerLevel server) || !(player instanceof ServerPlayer reader))
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        boolean plaza = "mother_plaza".equals(site);
        var dimension = plaza ? com.codex.blacklight.city.CityTravel.WORLD : Level.OVERWORLD;
        if (level.dimension() != dimension || player.isSpectator()) {
            FieldNotes.record(player, Component.translatable(plaza ? "survival.blacklight.enter_futian" : "survival.blacklight.return_overworld"));
            return InteractionResultHolder.fail(stack);
        }
        player.getCooldowns().addCooldown(this, 40);
        if (plaza) {
            if (com.codex.blacklight.city.CityData.get(server).motherPlazaCharted) {
                SurvivalGuide.remember(reader, site, com.codex.blacklight.city.MotherPlazaStructure.console(server));
                return InteractionResultHolder.success(stack);
            }
            reader.displayClientMessage(Component.translatable("survival.blacklight.locating"), true);
            com.codex.blacklight.city.MotherPlazaStructure.requestChart(server, reader.getUUID(),
                    dest -> {
                        var active = server.getServer().getPlayerList().getPlayer(reader.getUUID());
                        if (active != null && active.isAlive() && active.level() == server) {
                            SurvivalGuide.remember(active, site, dest);
                        }
                    },
                    () -> {
                        var active = server.getServer().getPlayerList().getPlayer(reader.getUUID());
                        if (active != null && active.level() == server) {
                            FieldNotes.record(active, Component.translatable("survival.blacklight.city_site_unavailable"));
                        }
                    });
            return InteractionResultHolder.consume(stack);
        }
        if (JOBS.containsKey(reader.getUUID())) {
            reader.displayClientMessage(Component.translatable("survival.blacklight.locating"), true);
            return InteractionResultHolder.consume(stack);
        }
        if (!server.getServer().getWorldData().worldGenOptions().generateStructures()) {
            reader.displayClientMessage(Component.translatable("survival.blacklight.survey_disabled"), true);
            return InteractionResultHolder.fail(stack);
        }
        BlockPos cached = CACHE.get(new SiteKey(level.dimension(), site));
        boolean nearby = cached != null && cached.distSqr(player.blockPosition()) <= 4096.0 * 4096.0;
        var candidates = nearby ? List.<Candidate>of() : collectCandidates(server, reader.blockPosition());
        if (!nearby && candidates.isEmpty()) {
            FieldNotes.record(player, Component.translatable("survival.blacklight.no_site"));
            reader.displayClientMessage(Component.translatable("survival.blacklight.no_site"), true);
            return InteractionResultHolder.fail(stack);
        }
        JOBS.put(reader.getUUID(), new SearchJob(server, reader.getUUID(), this, stack, candidates));
        reader.displayClientMessage(Component.translatable("survival.blacklight.locating"), true);
        return InteractionResultHolder.consume(player.getItemInHand(hand));
    }

    private List<Candidate> collectCandidates(ServerLevel level, BlockPos originPos) {
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var tag = registry.getTag(destinations);
        if (tag.isEmpty()) return List.of();
        var genState = level.getChunkSource().getGeneratorState();
        ChunkPos origin = new ChunkPos(originPos);
        List<Candidate> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        long seed = genState.getLevelSeed();
        for (Holder<Structure> holder : tag.get()) {
            for (var placement : genState.getPlacementsForStructure(holder)) {
                if (!(placement instanceof RandomSpreadStructurePlacement spread)) continue;
                int spacing = spread.spacing();
                int originCellX = Math.floorDiv(origin.x, spacing);
                int originCellZ = Math.floorDiv(origin.z, spacing);
                for (int dx = -8; dx <= 8; dx++) {
                    for (int dz = -8; dz <= 8; dz++) {
                        ChunkPos chunk = spread.getPotentialStructureChunk(seed, (originCellX + dx) * spacing, (originCellZ + dz) * spacing);
                        if (!level.getWorldBorder().isWithinBounds(chunk) || !seen.add(chunk.toLong())) continue;
                        long x = chunk.getMiddleBlockX() - (long) originPos.getX();
                        long z = chunk.getMiddleBlockZ() - (long) originPos.getZ();
                        result.add(new Candidate(chunk, holder, spread, x * x + z * z));
                    }
                }
            }
        }
        result.sort(Comparator.comparingLong(Candidate::distSqr));
        return result.size() > 289 ? List.copyOf(result.subList(0, 289)) : List.copyOf(result);
    }

    private static ItemStack buildMap(ServerLevel server, BlockPos dest, String site) {
        var map = MapItem.create(server, dest.getX(), dest.getZ(), (byte) 2, true, true);
        MapItem.renderBiomePreviewMap(server, map);
        MapItemSavedData.addTargetDecoration(map, dest, "+", net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_X);
        map.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.translatable("survival.blacklight.map." + site));
        return map;
    }

    private static int documentSlot(ServerPlayer player, EncounterDossierItem item, ItemStack document) {
        if (document.isEmpty() || !document.is(item)) return -1;
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i) == document) return i;
        }
        return -1;
    }

    private static boolean consumeDossier(ServerPlayer player, EncounterDossierItem item, ItemStack document, ItemStack map) {
        // Documents are unstackable. Replace the exact copy, including in a full
        // offhand inventory. Never spend a different dossier or drop the reward.
        int slot = documentSlot(player, item, document);
        if (slot < 0) {
            player.displayClientMessage(Component.translatable("survival.blacklight.document_missing"), true);
            return false;
        }
        var inventory = player.getInventory();
        if (!player.getAbilities().instabuild && document.getCount() == 1) {
            inventory.setItem(slot, map);
        } else {
            if (!inventory.add(map)) {
                player.displayClientMessage(Component.translatable("survival.blacklight.map_full"), true);
                return false;
            }
            if (!player.getAbilities().instabuild) document.shrink(1);
        }
        inventory.setChanged();
        return true;
    }

    private static void deliverMap(ServerLevel server, ServerPlayer player, EncounterDossierItem item, ItemStack document, BlockPos dest) {
        if ((player.getAbilities().instabuild || document.getCount() > 1) && player.getInventory().getFreeSlot() < 0) {
            player.displayClientMessage(Component.translatable("survival.blacklight.map_full"), true);
            return;
        }
        if (!consumeDossier(player, item, document, buildMap(server, dest, item.site))) return;
        SurvivalGuide.remember(player, item.site, dest);
        player.displayClientMessage(Component.translatable("survival.blacklight.survey_complete"), true);
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        com.codex.blacklight.city.MotherPlazaStructure.tickCharts(event.getServer());
        DossierSchedule.tick(JOBS, SearchJob::step, System::nanoTime);
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        com.codex.blacklight.city.MotherPlazaStructure.unloadChart(level);
        CACHE.keySet().removeIf(k -> k.dimension().equals(level.dimension()));
        JOBS.values().removeIf(j -> j.level == level);
    }

    @SubscribeEvent public static void stop(ServerStoppingEvent event) {
        com.codex.blacklight.city.MotherPlazaStructure.stoppingCharts(event.getServer());
        CACHE.clear();
        JOBS.clear();
    }
}
