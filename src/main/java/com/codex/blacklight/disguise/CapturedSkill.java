package com.codex.blacklight.disguise;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.Mth;

/** Single captured skill slot with a per-form customizable keybinding. */
public record CapturedSkill(
        String skillId,
        String displayName,
        SkillKind kind,
        int cooldownTicks,
        int boundKeyCode,
        String meta) {

    public enum SkillKind {
        PRESET_BOSS,
        RANGED_MOB,
        AI_GOAL,
        ANIM_ACTION,
        NATIVE_MELEE,
        SPECIES_TRAIT;

        public static final Codec<SkillKind> CODEC = Codec.STRING.xmap(
                s -> {
                    for (SkillKind k : values()) {
                        if (k.name().equalsIgnoreCase(s)) return k;
                    }
                    return NATIVE_MELEE;
                },
                Enum::name);
    }

    public static final int MAX_ID_LEN = 48;
    public static final int MAX_NAME_LEN = 48;
    public static final int MAX_META_LEN = 192;

    public static final Codec<CapturedSkill> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(CapturedSkill::skillId),
            Codec.STRING.optionalFieldOf("name", "Skill").forGetter(CapturedSkill::displayName),
            SkillKind.CODEC.optionalFieldOf("kind", SkillKind.NATIVE_MELEE).forGetter(CapturedSkill::kind),
            Codec.INT.optionalFieldOf("cooldown", 40).forGetter(CapturedSkill::cooldownTicks),
            Codec.INT.optionalFieldOf("key", 0).forGetter(CapturedSkill::boundKeyCode),
            Codec.STRING.optionalFieldOf("meta", "").forGetter(CapturedSkill::meta)
    ).apply(instance, CapturedSkill::new));

    public CapturedSkill {
        skillId = clampAscii(skillId, MAX_ID_LEN);
        displayName = clampStr(displayName, MAX_NAME_LEN);
        kind = kind == null ? SkillKind.NATIVE_MELEE : kind;
        cooldownTicks = Mth.clamp(cooldownTicks, 10, 1200);
        meta = clampStr(meta, MAX_META_LEN);
    }

    private static String clampStr(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static String clampAscii(String s, int max) {
        if (s == null) return "";
        String trimmed = s.length() > max ? s.substring(0, max) : s;
        StringBuilder sb = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < 128 && c >= 32) sb.append(c);
        }
        return sb.toString();
    }

    public CapturedSkill withKey(int newKeyCode) {
        return new CapturedSkill(skillId, displayName, kind, cooldownTicks, newKeyCode, meta);
    }

    public static void encode(FriendlyByteBuf buf, CapturedSkill s) {
        buf.writeUtf(s.skillId, MAX_ID_LEN);
        buf.writeUtf(s.displayName, MAX_NAME_LEN);
        buf.writeVarInt(s.kind.ordinal());
        buf.writeVarInt(s.cooldownTicks);
        buf.writeInt(s.boundKeyCode);
        buf.writeUtf(s.meta, MAX_META_LEN);
    }

    public static CapturedSkill decode(FriendlyByteBuf buf) {
        String id = buf.readUtf(MAX_ID_LEN);
        String name = buf.readUtf(MAX_NAME_LEN);
        SkillKind[] kinds = SkillKind.values();
        int ord = Mth.clamp(buf.readVarInt(), 0, kinds.length - 1);
        int cd = Mth.clamp(buf.readVarInt(), 10, 1200);
        int key = buf.readInt();
        String meta = buf.readUtf(MAX_META_LEN);
        return new CapturedSkill(id, name, kinds[ord], cd, key, meta);
    }
}
