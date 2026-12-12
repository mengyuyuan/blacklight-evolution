package com.codex.blacklight.client;

import com.codex.blacklight.disguise.CapturedSkill;
import java.util.List;

/** One physical hold owns one captured skill. A change of identity or binding invalidates it. */
final class MorphSkillInput {
    static final int MAX_TICKS = 24;
    private int slot = -1;
    private int button = -1;
    private int ticks;
    private String type;
    private String skill;

    record Cast(int slot, float charge) {}

    int slot() { return slot; }
    int button() { return button; }
    float progress() { return Math.max(0, ticks - 4) / (float)(MAX_TICKS - 4); }

    void begin(int slot, int button, String type, String skill) {
        this.slot = slot;
        this.button = button;
        this.type = type;
        this.skill = skill;
        ticks = 0;
    }

    void cancel() {
        slot = button = -1;
        ticks = 0;
        type = skill = null;
    }

    // Both the GLFW release callback and the end-of-tick poll may observe the same release.
    Cast update(boolean held, int boundSlot, String currentType, String currentSkill) {
        if (slot < 0) return null;
        if (slot != boundSlot || !type.equals(currentType) || !skill.equals(currentSkill)) {
            cancel();
            return null;
        }
        if (held && ++ticks < MAX_TICKS) return null;
        Cast result = new Cast(slot, progress());
        cancel();
        return result;
    }

    // Rebinding changes the key, not the server's slot cooldown.
    static boolean sameCooldownSlots(List<CapturedSkill> prior, List<CapturedSkill> current) {
        if (prior == current) return true;
        if (prior.size() != current.size()) return false;
        for (int i = 0; i < prior.size(); i++) {
            CapturedSkill before = prior.get(i), after = current.get(i);
            if (!before.skillId().equals(after.skillId()) || before.kind() != after.kind()) return false;
        }
        return true;
    }

    // The dedicated shift modifier preserves mining and vanilla interactions. A normal
    // press on a bound button stays a skill even when the crosshair passes over a cow or door.
    static boolean passThrough(int button, boolean shift, boolean block, boolean entity, boolean usableItem) {
        if (!shift) return false;
        return button == 0 && block || button == 1 && (block || entity || usableItem);
    }
}
