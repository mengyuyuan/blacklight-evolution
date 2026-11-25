package com.codex.blacklight.city;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;

/**
 * Lossless schemaVersion=2 spatial ledger and automatic legacy save migrator for Futian urban saves.
 * Unifies 128-block CrisisDistrict wards, 256-block MilitaryCampaignData territories/households/policies,
 * and 256-block CityEcologyData cells under FutianSpatialKey while preserving all legacy NBT keys
 * and verifying pre/post SHA-256 conservation fingerprints.
 */
public final class SpatialLedgerMigrator {
    public static final int SCHEMA_VERSION = 2;
    public static final String VERSION_TAG = "spatialSchemaVersion";
    public static final String LEDGER_TAG = "spatialLedger";
    private static final int MAX_INDEX_ENTRIES = 4096;

    public record Audit(
            boolean migrated,
            int sourceVersion,
            int targetVersion,
            int sourceCount,
            int migratedCount,
            String preFingerprint,
            String postFingerprint,
            boolean conservationOk,
            int[] districtCounts) {
        public Audit {
            districtCounts = districtCounts == null ? new int[FutianSpatialKey.DISTRICT_SLOTS]
                    : Arrays.copyOf(districtCounts, FutianSpatialKey.DISTRICT_SLOTS);
        }

        public CompoundTag save() {
            var t = new CompoundTag();
            t.putBoolean("migrated", migrated);
            t.putInt("sourceVersion", sourceVersion);
            t.putInt("targetVersion", targetVersion);
            t.putInt("sourceCount", sourceCount);
            t.putInt("migratedCount", migratedCount);
            t.putString("preFingerprint", preFingerprint == null ? "" : preFingerprint);
            t.putString("postFingerprint", postFingerprint == null ? "" : postFingerprint);
            t.putBoolean("conservationOk", conservationOk);
            t.putIntArray("districtCounts", districtCounts);
            return t;
        }

        public static Audit load(CompoundTag t) {
            if (t == null || t.isEmpty()) return null;
            int[] counts = t.getIntArray("districtCounts");
            if (counts.length != FutianSpatialKey.DISTRICT_SLOTS) counts = new int[FutianSpatialKey.DISTRICT_SLOTS];
            return new Audit(
                    t.getBoolean("migrated"),
                    t.getInt("sourceVersion"),
                    t.contains("targetVersion") ? t.getInt("targetVersion") : SCHEMA_VERSION,
                    t.getInt("sourceCount"),
                    t.getInt("migratedCount"),
                    t.getString("preFingerprint"),
                    t.getString("postFingerprint"),
                    t.getBoolean("conservationOk"),
                    counts);
        }
    }

    public static final class Ledger {
        private int schemaVersion = SCHEMA_VERSION;
        private Audit audit;
        private final Map<String, FutianSpatialKey> entries = new LinkedHashMap<>();
        private final int[] districtCounts = new int[FutianSpatialKey.DISTRICT_SLOTS];
        private final long[] districtPopulations = new long[FutianSpatialKey.DISTRICT_SLOTS];

        public int schemaVersion() { return schemaVersion; }
        public Audit audit() { return audit; }
        public Map<String, FutianSpatialKey> entries() { return Collections.unmodifiableMap(entries); }
        public int[] districtCounts() { return districtCounts.clone(); }
        public long[] districtPopulations() { return districtPopulations.clone(); }
        public long totalPopulation() {
            long sum = 0;
            for (long v : districtPopulations) sum += v;
            return sum;
        }
        public boolean hasContent() { return audit != null || !entries.isEmpty() || totalPopulation() > 0; }

        void resetIndex() {
            entries.clear();
            Arrays.fill(districtCounts, 0);
            Arrays.fill(districtPopulations, 0);
        }

        void put(String id, FutianSpatialKey key) {
            if (id == null || key == null) return;
            if (entries.size() < MAX_INDEX_ENTRIES) entries.put(id, key);
            districtCounts[key.districtId()]++;
        }

        void addPopulation(long[] split) {
            for (int i = 0; i < FutianSpatialKey.DISTRICT_SLOTS && i < split.length; i++) {
                districtPopulations[i] += split[i];
            }
        }

        public CompoundTag save() {
            var tag = new CompoundTag();
            tag.putInt("version", schemaVersion);
            tag.putIntArray("districtCounts", districtCounts);
            if (totalPopulation() > 0) tag.putLongArray("districtPopulations", districtPopulations);
            if (audit != null) tag.put("migrationAudit", audit.save());
            var list = new ListTag();
            for (var e : entries.entrySet()) {
                var row = e.getValue().save();
                row.putString("k", e.getKey());
                list.add(row);
            }
            tag.put("entries", list);
            return tag;
        }

        public void load(CompoundTag tag) {
            resetIndex();
            audit = null;
            if (tag == null || tag.isEmpty()) return;
            schemaVersion = tag.contains("version") ? Math.max(SCHEMA_VERSION, tag.getInt("version")) : SCHEMA_VERSION;
            int[] counts = tag.getIntArray("districtCounts");
            if (counts.length == FutianSpatialKey.DISTRICT_SLOTS) {
                System.arraycopy(counts, 0, districtCounts, 0, counts.length);
            }
            long[] pops = tag.getLongArray("districtPopulations");
            if (pops.length == FutianSpatialKey.DISTRICT_SLOTS) {
                System.arraycopy(pops, 0, districtPopulations, 0, pops.length);
            }
            if (tag.contains("migrationAudit", Tag.TAG_COMPOUND)) {
                audit = Audit.load(tag.getCompound("migrationAudit"));
            }
            for (var raw : tag.getList("entries", Tag.TAG_COMPOUND)) {
                var row = (CompoundTag) raw;
                String k = row.getString("k");
                if (!k.isEmpty() && entries.size() < MAX_INDEX_ENTRIES) {
                    entries.put(k, FutianSpatialKey.load(row));
                }
            }
        }
    }

    private SpatialLedgerMigrator() {}

    /**
     * Reconcile CrisisDistrict (128-block wards + freight sectors) on load.
     * Returns true iff a non-empty legacy save was upgraded to schemaVersion=2 (caller should mark dirty once).
     */
    static boolean reconcileCrisis(CompoundTag rawTag, CrisisDistrict data) {
        int sourceVersion = rawTag == null ? 0 : rawTag.getInt(VERSION_TAG);
        if (rawTag != null && rawTag.contains(LEDGER_TAG, Tag.TAG_COMPOUND)) {
            data.spatial.load(rawTag.getCompound(LEDGER_TAG));
        }
        var preRecords = new ArrayList<String>();
        if (rawTag != null) {
            for (var raw : rawTag.getList("wards", Tag.TAG_COMPOUND)) {
                var r = (CompoundTag) raw;
                var counts = r.getIntArray("counts");
                if (counts.length != 8) continue;
                var center = BlockPos.of(r.getLong("center"));
                preRecords.add("ward:" + CrisisDistrict.sector(center) + ":" + center.asLong() + ":" + counts[0] + ":" + counts[1]);
            }
        }
        var postRecords = refreshCrisis(data);
        return finalizeAudit(data.spatial, sourceVersion, preRecords, postRecords, true);
    }

    static List<String> refreshCrisis(CrisisDistrict data) {
        data.spatial.resetIndex();
        var postRecords = new ArrayList<String>();
        for (var w : data.allWards()) {
            long sec = CrisisDistrict.sector(w.center);
            var key = FutianSpatialKey.fromBlock(w.center, 128);
            data.spatial.put("ward:" + sec, key);
            postRecords.add("ward:" + sec + ":" + w.center.asLong() + ":" + w.stage + ":" + w.score);
        }
        return postRecords;
    }

    /**
     * Reconcile MilitaryCampaignData (256-block territories, 10M households, posts) on load.
     * Never alters legacy keys or CityHouseholds conservation.
     */
    static boolean reconcileCampaign(CompoundTag rawTag, MilitaryCampaignData data) {
        int sourceVersion = rawTag == null ? 0 : rawTag.getInt(VERSION_TAG);
        if (rawTag != null && rawTag.contains(LEDGER_TAG, Tag.TAG_COMPOUND)) {
            data.spatial.load(rawTag.getCompound(LEDGER_TAG));
        }
        var preRecords = new ArrayList<String>();
        long prePop = 0;
        if (rawTag != null) {
            for (var raw : rawTag.getList("territories", Tag.TAG_COMPOUND)) {
                var t = (CompoundTag) raw;
                if (!t.hasUUID("post")) continue;
                long cell = t.contains("anchor", Tag.TAG_LONG)
                        ? DistrictTerritory.cell(BlockPos.of(t.getLong("anchor")))
                        : resolvePostCell(data, t.getUUID("post"));
                if (cell != Long.MIN_VALUE) {
                    preRecords.add("territory:" + cell + ":" + t.getUUID("post") + ":" + t.getBoolean("occupied"));
                }
            }
            var hh = rawTag.getCompound("cityHouseholds");
            for (var k : hh.getAllKeys()) {
                if (!hh.contains(k, Tag.TAG_INT_ARRAY)) continue;
                int[] v = hh.getIntArray(k);
                if (v.length == 5 && Arrays.stream(v).allMatch(n -> n >= 0)) {
                    long cell;
                    try {
                        cell = Long.parseLong(k);
                    } catch (NumberFormatException ignored) {
                        continue;
                    }
                    long sum = (long) v[0] + v[1] + v[2] + v[3] + v[4];
                    prePop += sum;
                    preRecords.add("household:" + cell + ":" + sum);
                }
            }
        }
        var postRecords = refreshCampaign(data);
        boolean popConserved = data.spatial.totalPopulation() == prePop;
        return finalizeAudit(data.spatial, sourceVersion, preRecords, postRecords, popConserved);
    }

    private static long resolvePostCell(MilitaryCampaignData data, UUID postId) {
        var p = DistrictOperations.post(data, postId);
        return p == null ? Long.MIN_VALUE : DistrictTerritory.cell(p.box);
    }

    static List<String> refreshCampaign(MilitaryCampaignData data) {
        data.spatial.resetIndex();
        var postRecords = new ArrayList<String>();
        for (var entry : data.territories.entrySet()) {
            long cell = entry.getKey();
            var t = entry.getValue();
            var key = t.anchor != null ? FutianSpatialKey.fromBlock(t.anchor, 256)
                    : FutianSpatialKey.fromLegacyPacked(cell, 256);
            data.spatial.put("territory:" + cell, key);
            postRecords.add("territory:" + cell + ":" + t.post + ":" + t.occupied);
        }
        for (long cell : data.households.sectors()) {
            int[] c = data.households.counts(cell);
            if (c == null) continue;
            long sum = (long) c[0] + c[1] + c[2] + c[3] + c[4];
            int cx = ChunkPos.getX(cell), cz = ChunkPos.getZ(cell);
            var key = FutianSpatialKey.fromCell(cx, cz, 256);
            data.spatial.put("household:" + cell, key);
            data.spatial.addPopulation(FutianSpatialKey.allocateByDistrict(sum, cx, cz, 256));
            postRecords.add("household:" + cell + ":" + sum);
        }
        for (var post : data.posts().toList()) {
            var key = FutianSpatialKey.fromBlock(post.box, 256);
            data.spatial.put("post:" + post.id, key);
        }
        return postRecords;
    }

    /**
     * Reconcile CityEcologyData (256-block per-city ecology cells) on load.
     * Maps Futian cells to FutianDistricts (1..12) and non-Futian/off-map cells cleanly to 0 (OUTSIDE_FUTIAN).
     */
    static boolean reconcileEcology(CompoundTag rawTag, CityEcologyData data) {
        int sourceVersion = rawTag == null ? 0 : rawTag.getInt(VERSION_TAG);
        if (rawTag != null && rawTag.contains(LEDGER_TAG, Tag.TAG_COMPOUND)) {
            data.spatial.load(rawTag.getCompound(LEDGER_TAG));
        }
        var preRecords = new ArrayList<String>();
        if (rawTag != null) {
            int seen = 0;
            var seenKeys = new LinkedHashMap<String, String>();
            for (var raw : rawTag.getList("districts", Tag.TAG_COMPOUND)) {
                if (seen >= CityEcologyData.MAX_DISTRICTS) break;
                var row = (CompoundTag) raw;
                String city = row.getString("city");
                if (city.isEmpty() || city.length() > 160) continue;
                seen++;
                String k = city + ":" + row.getInt("x") + ":" + row.getInt("z");
                seenKeys.put(k, "eco:" + k + ":" + Math.max(0, row.getLong("exposure")) + ":" + Math.max(0, row.getInt("cleared")));
            }
            preRecords.addAll(seenKeys.values());
        }
        var postRecords = refreshEcology(data);
        return finalizeAudit(data.spatial, sourceVersion, preRecords, postRecords, true);
    }

    static List<String> refreshEcology(CityEcologyData data) {
        data.spatial.resetIndex();
        var postRecords = new ArrayList<String>();
        for (var entry : data.allDistricts().entrySet()) {
            var k = entry.getKey();
            var d = entry.getValue();
            boolean isFutian = isFutianCityId(k.city());
            var sk = isFutian
                    ? FutianSpatialKey.fromCell(k.x(), k.z(), CityEcologyData.CELL)
                    : new FutianSpatialKey(FutianSpatialKey.OUTSIDE_FUTIAN, k.x(), k.z(), CityEcologyData.CELL);
            data.spatial.put("eco:" + k.city() + ":" + k.x() + ":" + k.z(), sk);
            postRecords.add("eco:" + k.city() + ":" + k.x() + ":" + k.z() + ":" + d.exposure() + ":" + d.cleared());
        }
        return postRecords;
    }

    static boolean isFutianCityId(String city) {
        if (city == null) return false;
        String lower = city.toLowerCase(Locale.ROOT);
        return lower.equals("futian") || lower.equals("shenzhen") || lower.equals("shenzhen_futian")
                || lower.equals("blacklight:crisis_sandbox") || lower.equals("blacklight:crisis_story")
                || lower.equals("blacklight:city");
    }

    private static boolean finalizeAudit(
            Ledger ledger,
            int sourceVersion,
            List<String> preRecords,
            List<String> postRecords,
            boolean extraConservation) {
        boolean legacyUpgrade = sourceVersion < SCHEMA_VERSION && !preRecords.isEmpty();
        if (!legacyUpgrade) {
            // Preserve any existing migration audit from prior v2 reload, and never dirty clean/empty data.
            return false;
        }
        String preHash = fingerprint(preRecords);
        String postHash = fingerprint(postRecords);
        boolean ok = extraConservation && preRecords.size() == postRecords.size() && preHash.equals(postHash);
        ledger.audit = new Audit(
                true,
                Math.max(1, sourceVersion),
                SCHEMA_VERSION,
                preRecords.size(),
                postRecords.size(),
                preHash,
                postHash,
                ok,
                ledger.districtCounts());
        return true;
    }

    static String fingerprint(List<String> records) {
        var sorted = new ArrayList<>(records);
        Collections.sort(sorted);
        try {
            var md = MessageDigest.getInstance("SHA-256");
            for (String row : sorted) {
                md.update(row.getBytes(StandardCharsets.UTF_8));
                md.update((byte) '\n');
            }
            byte[] digest = md.digest();
            var sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
