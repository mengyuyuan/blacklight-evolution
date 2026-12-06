package com.codex.blacklight.disguise;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Server-safe GLFW key code pool for automatic non-colliding random skill key assignment on capture.
 * Uses numeric GLFW constants so dedicated servers never touch LWJGL native classes.
 */
public final class MorphKeyPool {
    // R=82, I=73, O=79, 0=48, -=45, ==61, [=91, ]=93, ;=59, '=39 (excludes Y=89 used by Species Ability)
    // Avoids Vanilla (WASD, Space, Shift, Ctrl, E, Q, F, T, /, 1-9, Tab, Esc) and Blacklight (B, V, Z, X, Y, G, H, C, J, K, U, M, N).
    private static final int[] SAFE_KEY_POOL = {82, 73, 79, 48, 45, 61, 91, 93, 59, 39};
    public static final int MOUSE_LEFT = encodeMouseButton(0);
    public static final int MOUSE_RIGHT = encodeMouseButton(1);

    private MorphKeyPool() {}

    public static List<CapturedSkill> assignDefaultKeys(List<CapturedSkill> skills) {
        return assignKeys(skills, SAFE_KEY_POOL);
    }

    public static List<CapturedSkill> assignRandomKeys(List<CapturedSkill> skills, long seed) {
        if (skills == null || skills.isEmpty()) return List.of();
        List<Integer> pool = new ArrayList<>(SAFE_KEY_POOL.length);
        for (int k : SAFE_KEY_POOL) pool.add(k);
        Collections.shuffle(pool, new Random(seed));
        int[] shuffled = new int[pool.size()];
        for (int i = 0; i < pool.size(); i++) shuffled[i] = pool.get(i);
        return assignKeys(skills, shuffled);
    }

    private static List<CapturedSkill> assignKeys(List<CapturedSkill> skills, int[] keyOrder) {
        if (skills == null || skills.isEmpty()) return List.of();
        int leftIndex = -1;
        int rightIndex = -1;
        for (int i = 0; i < skills.size(); i++) {
            if (skills.get(i).kind() == CapturedSkill.SkillKind.NATIVE_MELEE) {
                leftIndex = i;
                break;
            }
        }
        if (leftIndex < 0) {
            for (int i = 0; i < skills.size(); i++) {
                if (skills.get(i).kind() == CapturedSkill.SkillKind.ANIM_ACTION) {
                    leftIndex = i;
                    break;
                }
            }
        }
        if (leftIndex < 0) {
            for (int i = 0; i < skills.size(); i++) {
                if (skills.get(i).kind() == CapturedSkill.SkillKind.RANGED_MOB) {
                    leftIndex = i;
                    break;
                }
            }
        }
        if (leftIndex < 0) {
            leftIndex = 0;
        }
        for (int i = 0; i < skills.size(); i++) {
            if (i == leftIndex) continue;
            CapturedSkill sk = skills.get(i);
            if (sk.kind() == CapturedSkill.SkillKind.PRESET_BOSS
                    && !sk.skillId().startsWith("preset:mod_")) {
                rightIndex = i;
                break;
            }
        }
        if (rightIndex < 0) {
            for (int i = 0; i < skills.size(); i++) {
                if (i == leftIndex) continue;
                if (skills.get(i).kind() == CapturedSkill.SkillKind.RANGED_MOB) {
                    rightIndex = i;
                    break;
                }
            }
        }
        if (rightIndex < 0) {
            for (int i = 0; i < skills.size(); i++) {
                if (i == leftIndex) continue;
                CapturedSkill sk = skills.get(i);
                if (sk.kind() == CapturedSkill.SkillKind.ANIM_ACTION && MorphSkillExtractor.isRealModSpecificSkill(sk)) {
                    rightIndex = i;
                    break;
                }
            }
        }
        if (rightIndex < 0) {
            for (int i = 0; i < skills.size(); i++) {
                if (i == leftIndex) continue;
                CapturedSkill sk = skills.get(i);
                if (sk.kind() == CapturedSkill.SkillKind.AI_GOAL && MorphSkillExtractor.isRealModSpecificSkill(sk)) {
                    rightIndex = i;
                    break;
                }
            }
        }
        if (rightIndex < 0) {
            for (int i = 0; i < skills.size(); i++) {
                if (i == leftIndex) continue;
                if (skills.get(i).kind() == CapturedSkill.SkillKind.PRESET_BOSS) {
                    rightIndex = i;
                    break;
                }
            }
        }
        if (rightIndex < 0) {
            for (int i = 0; i < skills.size(); i++) {
                if (i == leftIndex) continue;
                CapturedSkill.SkillKind k = skills.get(i).kind();
                if (k == CapturedSkill.SkillKind.ANIM_ACTION
                        || k == CapturedSkill.SkillKind.AI_GOAL
                        || k == CapturedSkill.SkillKind.SPECIES_TRAIT) {
                    rightIndex = i;
                    break;
                }
            }
        }
        if (rightIndex < 0 && skills.size() > 1) {
            for (int i = 0; i < skills.size(); i++) {
                if (i != leftIndex) {
                    rightIndex = i;
                    break;
                }
            }
        }

        List<CapturedSkill> out = new ArrayList<>(skills.size());
        Set<Integer> used = new HashSet<>();
        int cursor = 0;
        for (int i = 0; i < skills.size(); i++) {
            CapturedSkill skill = skills.get(i);
            int key = 0;
            if (i == leftIndex) {
                key = MOUSE_LEFT;
                used.add(key);
            } else if (i == rightIndex) {
                key = MOUSE_RIGHT;
                used.add(key);
            } else {
                while (cursor < keyOrder.length) {
                    int candidate = keyOrder[cursor++];
                    if (used.add(candidate)) {
                        key = candidate;
                        break;
                    }
                }
            }
            out.add(skill.withKey(key));
        }
        return List.copyOf(out);
    }

    public static boolean isPoolKey(int keyCode) {
        if (keyCode == MOUSE_LEFT || keyCode == MOUSE_RIGHT) return true;
        for (int k : SAFE_KEY_POOL) {
            if (k == keyCode) return true;
        }
        return false;
    }

    /** Mouse buttons encoded as negative (-100 - button), e.g. Mouse4 -> -103. */
    public static int encodeMouseButton(int button) {
        return -100 - Math.max(0, button);
    }

    public static int decodeMouseButton(int encoded) {
        return encoded <= -100 && encoded >= -107 ? (-100 - encoded) : -1;
    }

    /** Movement, escape, morph toggle, and function keys must never be hijacked by skill binds. */
    public static boolean isForbiddenBind(int keyCode) {
        if (keyCode == 87 || keyCode == 65 || keyCode == 83 || keyCode == 68 // W A S D
                || keyCode == 32 // Space
                || keyCode == 340 || keyCode == 344 // L/R Shift
                || keyCode == 341 || keyCode == 345 // L/R Ctrl
                || keyCode == 256 || keyCode == 258 || keyCode == 257 // Esc, Tab, Enter
                || keyCode == 88) { // X (morph wheel/toggle)
            return true;
        }
        return keyCode >= 290 && keyCode <= 301; // F1-F12
    }

    public static boolean isValidBind(int keyCode) {
        if (isForbiddenBind(keyCode)) return false;
        if (keyCode == 0) return true;
        if (keyCode >= 32 && keyCode <= 348) return true;
        return keyCode >= -107 && keyCode <= -100;
    }

    public static int allocateFreeKey(Set<Integer> used) {
        for (int k : SAFE_KEY_POOL) {
            if (used == null || used.add(k)) return k;
        }
        return 0;
    }

    public static String fallbackKeyLabel(int keyCode) {
        if (keyCode == 0) return "--";
        if (keyCode == MOUSE_LEFT) return "左键";
        if (keyCode == MOUSE_RIGHT) return "右键";
        if (keyCode == encodeMouseButton(2)) return "中键";
        if (keyCode <= -100) return "M" + (decodeMouseButton(keyCode) + 1);
        return switch (keyCode) {
            case 82 -> "R";
            case 70 -> "F";
            case 71 -> "G";
            case 90 -> "Z";
            case 67 -> "C";
            case 86 -> "V";
            case 66 -> "B";
            case 84 -> "T";
            case 72 -> "H";
            case 78 -> "N";
            case 89 -> "Y";
            case 85 -> "U";
            case 73 -> "I";
            case 74 -> "J";
            case 76 -> "L";
            case 77 -> "M";
            case 79 -> "O";
            case 80 -> "P";
            case 45 -> "-";
            case 61 -> "=";
            case 91 -> "[";
            case 93 -> "]";
            case 59 -> ";";
            case 39 -> "'";
            case 44 -> ",";
            case 46 -> ".";
            case 47 -> "/";
            case 96 -> "`";
            default -> keyCode >= 48 && keyCode <= 57 ? String.valueOf((char) keyCode)
                    : keyCode >= 65 && keyCode <= 90 ? String.valueOf((char) keyCode)
                    : "K" + keyCode;
        };
    }
}
