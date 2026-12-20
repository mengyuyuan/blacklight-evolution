package com.codex.blacklight.infection;

import com.codex.blacklight.world.TissueAttachmentBlock;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Per-dimension emitter records, indexed by the chunks that intersect each field.
 * Only construction, removal and calibration change the index. A query never fetches
 * the emitter's chunk: a loaded edge stays protected while the centre is unloaded.
 */
public final class TerrainWards extends SavedData {
    private static final String ID = "blacklight_terrain_wards";
    /** Retain the chosen rectangle while the station is incomplete. Only area participates in lookups. */
    public record Field(BlockPos source, UUID owner, WardArea selection, int parts, WardArea area) {
        private static Field create(BlockPos source, UUID owner, WardArea selection, int parts) {
            int radius = StationPlan.complete(parts) ? WardArea.MAX_REACH : WardArea.DEFAULT_RADIUS;
            int x = source.getX(), z = source.getZ();
            WardArea bounds = selection == null ? WardArea.centered(x, z, radius) : selection.within(x, z, radius);
            return new Field(source.immutable(), owner, selection, parts, bounds);
        }

        public boolean assembled() { return StationPlan.complete(parts); }
        public int reach() { return assembled() ? WardArea.MAX_REACH : WardArea.DEFAULT_RADIUS; }
    }
    private final Long2ObjectOpenHashMap<Field> sources = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<ArrayList<Field>> chunks = new Long2ObjectOpenHashMap<>();

    private static final Factory<TerrainWards> FACTORY = new Factory<>(TerrainWards::new, TerrainWards::load);

    public static TerrainWards get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, ID);
    }

    public static boolean protects(ServerLevel level, BlockPos pos) {
        return get(level).covers(pos.getX(), pos.getZ());
    }

    /** A patch in adjacent air can still coat the outer face of a protected wall. */
    public static boolean blocksGrowth(ServerLevel level, BlockPos pos, BlockState next) {
        var wards = get(level);
        if (wards.sources.isEmpty()) return false;
        if (wards.covers(pos.getX(), pos.getZ())) return true;
        if (!(next.getBlock() instanceof TissueAttachmentBlock)) return false;
        var face = next.getValue(TissueAttachmentBlock.FACING);
        return face.getAxis().isHorizontal()
                && wards.covers(pos.getX() + face.getStepX(), pos.getZ() + face.getStepZ());
    }

    public boolean covers(int x, int z) {
        if (sources.isEmpty()) return false;
        var fields = chunks.get(ChunkPos.asLong(x >> 4, z >> 4));
        if (fields == null) return false;
        for (int i = 0; i < fields.size(); i++) {
            if (fields.get(i).area.contains(x, z)) return true;
        }
        return false;
    }

    /** Used only when choosing a new underground lair site, before any excavation. */
    public boolean overlaps(int x1, int z1, int x2, int z2) {
        if (sources.isEmpty()) return false;
        for (int x = x1 >> 4; x <= x2 >> 4; x++) for (int z = z1 >> 4; z <= z2 >> 4; z++) {
            var fields = chunks.get(ChunkPos.asLong(x, z));
            if (fields == null) continue;
            for (int i = 0; i < fields.size(); i++) {
                if (fields.get(i).area.intersects(x1, z1, x2, z2)) return true;
            }
        }
        return false;
    }

    public Field at(BlockPos source) { return sources.get(source.asLong()); }

    public Field install(BlockPos source, UUID owner) {
        Field old = at(source);
        // Forge may defer onPlace until after setPlacedBy during captured placements.
        if (old != null && (owner == null || old.owner != null)) return old;
        return replace(Field.create(source, owner, old == null ? null : old.selection, old == null ? 0 : old.parts));
    }

    public Field setParts(Field old, int parts) {
        if (old == null || at(old.source) != old) return null;
        parts &= StationPlan.ALL;
        if (old.parts == parts) return old;
        return replace(Field.create(old.source, old.owner, old.selection, parts));
    }

    public void remove(BlockPos source) {
        Field old = sources.remove(source.asLong());
        if (old == null) return;
        index(old, false);
        setDirty();
    }

    public Field calibrate(Field original, BlockPos a, BlockPos b) {
        // Identity also rejects a stale selection after replacing a block at the same coordinates.
        if (at(original.source) != original) return null;
        var pos = original.source;
        var area = WardArea.select(pos.getX(), pos.getZ(), a.getX(), a.getZ(), b.getX(), b.getZ());
        if (area == null || !area.within(pos.getX(), pos.getZ(), original.reach()).equals(area)) return null;
        return replace(Field.create(pos, original.owner, area, original.parts));
    }

    private Field replace(Field next) {
        Field previous = sources.put(next.source.asLong(), next);
        if (previous != null) index(previous, false);
        index(next, true);
        setDirty();
        return next;
    }

    private void index(Field field, boolean add) {
        WardArea a = field.area;
        for (int x = a.minX() >> 4; x <= a.maxX() >> 4; x++) {
            for (int z = a.minZ() >> 4; z <= a.maxZ() >> 4; z++) {
                long key = ChunkPos.asLong(x, z);
                if (add) {
                    chunks.computeIfAbsent(key, ignored -> new ArrayList<>()).add(field);
                } else {
                    var bucket = chunks.get(key);
                    bucket.remove(field);
                    if (bucket.isEmpty()) chunks.remove(key);
                }
            }
        }
    }

    static TerrainWards load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        TerrainWards wards = new TerrainWards();
        var records = tag.getList("Fields", Tag.TAG_COMPOUND);
        for (int i = 0; i < records.size(); i++) {
            var row = records.getCompound(i);
            if (!row.contains("Source", Tag.TAG_LONG)) continue;
            var pos = BlockPos.of(row.getLong("Source"));
            var corners = row.getIntArray("Bounds");
            if (corners.length != 4 || wards.at(pos) != null) continue;
            var area = WardArea.select(pos.getX(), pos.getZ(), corners[0], corners[1], corners[2], corners[3]);
            if (area == null) continue;
            var field = Field.create(pos, row.hasUUID("Owner") ? row.getUUID("Owner") : null,
                    row.getBoolean("Automatic") ? null : area, row.getInt("Parts") & StationPlan.ALL);
            wards.sources.put(pos.asLong(), field);
            wards.index(field, true);
        }
        return wards;
    }

    @Override public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        ListTag records = new ListTag();
        for (Field field : sources.values()) {
            var row = new CompoundTag();
            WardArea a = field.selection == null ? field.area : field.selection;
            row.putBoolean("Automatic", field.selection == null);
            row.putInt("Parts", field.parts);
            row.putLong("Source", field.source.asLong());
            if (field.owner != null) row.putUUID("Owner", field.owner);
            row.putIntArray("Bounds", new int[]{a.minX(), a.minZ(), a.maxX(), a.maxZ()});
            records.add(row);
        }
        tag.put("Fields", records);
        return tag;
    }
}
