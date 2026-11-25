package com.codex.blacklight.city;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Bounded persistent officer service-history ledger stored inside TheaterArmy.
 * Tracks appointments, promotions, transfers, combat engagements, KIA losses, and replacements
 * without modifying theater personnel establishment or conservation counts.
 */
public final class OfficerCareerLedger {
    public static final int MAX_OFFICERS = 256;
    public static final int MAX_ENTRIES = 12;

    public enum Kind { APPOINTED, PROMOTED, TRANSFERRED, BATTLE, KIA, REPLACED }

    public record Entry(
            long time,
            Kind kind,
            int grade,
            int leaf,
            BlockPos post,
            UUID relatedOfficer,
            String note) {}

    private final Map<UUID, List<Entry>> records = new LinkedHashMap<>();

    public boolean record(
            UUID officer,
            long time,
            Kind kind,
            int grade,
            int leaf,
            BlockPos post,
            UUID relatedOfficer,
            String note) {
        if (officer == null || kind == null) return false;
        var list = records.get(officer);
        if (list == null) {
            if (records.size() >= MAX_OFFICERS) {
                var oldest = records.keySet().iterator().next();
                records.remove(oldest);
            }
            list = new ArrayList<>(4);
            records.put(officer, list);
        }
        BlockPos immutablePost = post == null ? null : post.immutable();
        String safeNote = note == null ? "" : (note.length() > 32 ? note.substring(0, 32) : note);
        if (!list.isEmpty()) {
            var last = list.getLast();
            if (last.kind == kind && last.grade == grade && last.leaf == leaf
                    && Objects.equals(last.post, immutablePost)
                    && Objects.equals(last.relatedOfficer, relatedOfficer)
                    && (kind != Kind.BATTLE || Math.abs(time - last.time) < 2400)) {
                return false;
            }
            if (kind == Kind.BATTLE && last.kind == Kind.BATTLE && Math.abs(time - last.time) < 2400) {
                return false;
            }
        }
        if (list.size() >= MAX_ENTRIES) list.removeFirst();
        list.add(new Entry(time, kind, grade, leaf, immutablePost, relatedOfficer, safeNote));
        return true;
    }

    public List<Entry> history(UUID officer) {
        var list = records.get(officer);
        return list == null ? List.of() : List.copyOf(list);
    }

    public boolean hasOfficer(UUID officer) {
        return officer != null && records.containsKey(officer);
    }

    public int officerCount() {
        return records.size();
    }

    /** Match exact UUID or case-insensitive prefix (e.g., 4-8 hex chars shown in HQ dossier). */
    public List<UUID> search(String query) {
        if (query == null || query.isBlank()) return recent(12);
        String needle = query.trim().toLowerCase(Locale.ROOT);
        if (needle.startsWith("#")) needle = needle.substring(1);
        var out = new ArrayList<UUID>();
        for (var id : records.keySet()) {
            String full = id.toString().toLowerCase(Locale.ROOT);
            if (full.equals(needle) || full.startsWith(needle)) out.add(id);
        }
        return out;
    }

    public List<UUID> recent(int limit) {
        if (limit <= 0 || records.isEmpty()) return List.of();
        var ids = new ArrayList<>(records.keySet());
        ids.sort(Comparator.comparingLong((UUID id) -> {
            var list = records.get(id);
            return list == null || list.isEmpty() ? Long.MIN_VALUE : list.getLast().time();
        }).reversed());
        return ids.size() <= limit ? List.copyOf(ids) : List.copyOf(ids.subList(0, limit));
    }

    public List<String> summaryLines(UUID officer, int maxLines) {
        var list = records.get(officer);
        if (list == null || list.isEmpty() || maxLines <= 0) return List.of();
        int start = Math.max(0, list.size() - maxLines);
        var out = new ArrayList<String>(list.size() - start);
        for (int i = list.size() - 1; i >= start; i--) {
            var e = list.get(i);
            var sb = new StringBuilder();
            sb.append(e.kind.name());
            if (e.grade >= 0 && e.grade < TheaterArmy.Grade.values().length) {
                sb.append(" G").append(e.grade);
            }
            if (e.post != null) {
                sb.append(" @").append(e.post.getX()).append(",").append(e.post.getZ());
            }
            if (e.relatedOfficer != null) {
                sb.append(" #").append(e.relatedOfficer.toString(), 0, 6);
            }
            if (!e.note.isEmpty()) {
                sb.append(" ").append(e.note);
            }
            String line = sb.toString();
            out.add(line.length() > 60 ? line.substring(0, 60) : line);
        }
        return List.copyOf(out);
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        var officers = new ListTag();
        for (var entry : records.entrySet()) {
            var row = new CompoundTag();
            row.putUUID("id", entry.getKey());
            var events = new ListTag();
            for (var e : entry.getValue()) {
                var ev = new CompoundTag();
                ev.putLong("t", e.time);
                ev.putByte("k", (byte) e.kind.ordinal());
                ev.putByte("g", (byte) e.grade);
                ev.putInt("l", e.leaf);
                if (e.post != null) ev.putLong("p", e.post.asLong());
                if (e.relatedOfficer != null) ev.putUUID("r", e.relatedOfficer);
                if (!e.note.isEmpty()) ev.putString("n", e.note);
                events.add(ev);
            }
            row.put("events", events);
            officers.add(row);
        }
        tag.put("officers", officers);
        return tag;
    }

    public void load(CompoundTag tag) {
        records.clear();
        if (tag == null || !tag.contains("officers", Tag.TAG_LIST)) return;
        for (var raw : tag.getList("officers", Tag.TAG_COMPOUND)) {
            if (records.size() >= MAX_OFFICERS) break;
            var row = (CompoundTag) raw;
            if (!row.hasUUID("id")) continue;
            UUID id = row.getUUID("id");
            var list = new ArrayList<Entry>();
            for (var rawEv : row.getList("events", Tag.TAG_COMPOUND)) {
                if (list.size() >= MAX_ENTRIES) break;
                var ev = (CompoundTag) rawEv;
                int ko = ev.getByte("k");
                if (ko < 0 || ko >= Kind.values().length) continue;
                BlockPos pos = ev.contains("p", Tag.TAG_LONG) ? BlockPos.of(ev.getLong("p")) : null;
                UUID rel = ev.hasUUID("r") ? ev.getUUID("r") : null;
                list.add(new Entry(ev.getLong("t"), Kind.values()[ko], ev.getByte("g"), ev.getInt("l"), pos, rel, ev.getString("n")));
            }
            if (!list.isEmpty()) records.put(id, list);
        }
    }
}
