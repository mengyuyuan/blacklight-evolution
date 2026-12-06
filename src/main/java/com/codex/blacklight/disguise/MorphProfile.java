package com.codex.blacklight.disguise;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Per-form stats, up to 6 extracted skills with per-form keybindings, and favorite lock status.
 * Encodes as a single false boolean (1 byte) when empty so legacy identity libraries remain lightweight.
 */
public record MorphProfile(MorphStatsSnapshot stats, List<CapturedSkill> skills, boolean favorite) {
    public static final int MAX_SKILLS = 6;
    public static final MorphProfile EMPTY = new MorphProfile(MorphStatsSnapshot.EMPTY, List.of(), false);

    public static final Codec<MorphProfile> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            MorphStatsSnapshot.CODEC.optionalFieldOf("stats", MorphStatsSnapshot.EMPTY).forGetter(MorphProfile::stats),
            CapturedSkill.CODEC.listOf().optionalFieldOf("skills", List.of()).forGetter(MorphProfile::skills),
            Codec.BOOL.optionalFieldOf("favorite", false).forGetter(MorphProfile::favorite)
    ).apply(instance, MorphProfile::new));

    public MorphProfile {
        stats = stats == null ? MorphStatsSnapshot.EMPTY : stats;
        if (skills == null || skills.isEmpty()) {
            skills = List.of();
        } else if (skills.size() > MAX_SKILLS) {
            skills = List.copyOf(skills.subList(0, MAX_SKILLS));
        } else {
            skills = List.copyOf(skills);
        }
    }

    public boolean isEmpty() {
        return stats.isEmpty() && skills.isEmpty() && !favorite;
    }

    public MorphProfile withFavorite(boolean fav) {
        return new MorphProfile(stats, skills, fav);
    }

    public MorphProfile withReboundKey(int skillIndex, int newKeyCode) {
        if (skillIndex < 0 || skillIndex >= skills.size() || !MorphKeyPool.isValidBind(newKeyCode)) {
            return this;
        }
        List<CapturedSkill> next = new ArrayList<>(skills.size());
        for (int i = 0; i < skills.size(); i++) {
            CapturedSkill s = skills.get(i);
            if (i == skillIndex) {
                next.add(s.withKey(newKeyCode));
            } else if (newKeyCode != 0 && s.boundKeyCode() == newKeyCode) {
                next.add(s.withKey(0));
            } else {
                next.add(s);
            }
        }
        return new MorphProfile(stats, next, favorite);
    }

    public MorphProfile withRandomizedKeys(long seed) {
        return new MorphProfile(stats, MorphKeyPool.assignRandomKeys(skills, seed), favorite);
    }

    /** Preserves user-customized keybinds and favorite status when upgrading PARTIAL -> FULL capture. */
    public MorphProfile mergePreservingPreferences(MorphProfile previous) {
        if (previous == null || previous.isEmpty()) return this;
        boolean allExplicitlyUnbound = !previous.skills().isEmpty()
                && previous.skills().stream().allMatch(s -> s.boundKeyCode() == 0);
        boolean prevMissingMouse = !allExplicitlyUnbound && previous.skills().stream()
                .noneMatch(s -> s.boundKeyCode() == MorphKeyPool.MOUSE_LEFT || s.boundKeyCode() == MorphKeyPool.MOUSE_RIGHT);
        Map<String, Integer> prevKeys = new HashMap<>();
        for (CapturedSkill old : previous.skills()) {
            int code = old.boundKeyCode();
            if (MorphKeyPool.isValidBind(code)) {
                prevKeys.putIfAbsent(old.skillId(), code);
                prevKeys.putIfAbsent(MorphSkillExtractor.stripIndexSuffix(old.skillId()), code);
            }
        }
        int[] binds = new int[skills.size()];
        boolean[] assigned = new boolean[skills.size()];
        java.util.Set<Integer> used = new java.util.HashSet<>();
        boolean restoredOneMouse = false;
        for (int i = 0; i < skills.size(); i++) {
            CapturedSkill s = skills.get(i);
            if (prevMissingMouse && !restoredOneMouse
                    && (s.boundKeyCode() == MorphKeyPool.MOUSE_LEFT || s.boundKeyCode() == MorphKeyPool.MOUSE_RIGHT)) {
                restoredOneMouse = true;
                continue;
            }
            Integer saved = prevKeys.getOrDefault(s.skillId(),
                    prevKeys.get(MorphSkillExtractor.stripIndexSuffix(s.skillId())));
            if (saved != null && MorphKeyPool.isValidBind(saved)) {
                if (saved == 0) {
                    binds[i] = 0;
                    assigned[i] = true;
                } else if (used.add(saved)) {
                    binds[i] = saved;
                    assigned[i] = true;
                }
            }
        }
        List<CapturedSkill> merged = new ArrayList<>(skills.size());
        for (int i = 0; i < skills.size(); i++) {
            CapturedSkill s = skills.get(i);
            int bind = binds[i];
            if (!assigned[i]) {
                int candidate = MorphKeyPool.isValidBind(s.boundKeyCode()) ? s.boundKeyCode() : 0;
                if (candidate == 0) {
                    bind = 0;
                } else if (used.add(candidate)) {
                    bind = candidate;
                } else {
                    bind = MorphKeyPool.allocateFreeKey(used);
                }
            }
            merged.add(s.withKey(bind));
        }
        return new MorphProfile(stats, merged, previous.favorite() || favorite);
    }

    public static void encode(FriendlyByteBuf buf, MorphProfile profile) {
        if (profile == null || profile.isEmpty()) {
            buf.writeBoolean(false);
            return;
        }
        buf.writeBoolean(true);
        MorphStatsSnapshot.encode(buf, profile.stats);
        int count = Math.min(profile.skills.size(), MAX_SKILLS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            CapturedSkill.encode(buf, profile.skills.get(i));
        }
        buf.writeBoolean(profile.favorite);
    }

    public static MorphProfile decode(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) {
            return EMPTY;
        }
        MorphStatsSnapshot stats = MorphStatsSnapshot.decode(buf);
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_SKILLS) {
            throw new DecoderException("Invalid morph skill count: " + count);
        }
        List<CapturedSkill> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(CapturedSkill.decode(buf));
        }
        boolean fav = buf.readBoolean();
        return new MorphProfile(stats, list, fav);
    }
}
