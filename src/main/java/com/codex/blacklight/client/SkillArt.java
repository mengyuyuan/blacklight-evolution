package com.codex.blacklight.client;

import com.codex.blacklight.disguise.CapturedSkill;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** One tinted quad per silhouette. The transparent gaps are cut in the atlas, not overpainted. */
public final class SkillArt {
    private static final ResourceLocation MODELS = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/gui/power_models.png");
    private static final ResourceLocation RELIEFS = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/gui/skill_art.png");

    private static final int BONE = 0xFFFFEEDC;
    private static final int DIM = 0xFFB9B1BA;

    private SkillArt() {}

    public static void draw(GuiGraphics g, String id, int x, int y, int size, boolean lit) {
        int slot = SkillArtIndex.slot(id);
        if (slot < 0) slot = SkillArtIndex.slot("codex");
        paint(g, slot, x, y, size, lit);
    }

    /** An unknown mod capability gets an action-class glyph. Never key by translated name. */
    public static void captured(GuiGraphics g, CapturedSkill skill, int x, int y, int size, boolean lit) {
        int slot = SkillArtIndex.slot(skill.skillId());
        if (slot < 0) {
            slot = SkillArtIndex.slot(switch (skill.kind()) {
                case PRESET_BOSS -> "kind_boss";
                case RANGED_MOB -> "kind_ranged";
                case AI_GOAL -> "kind_goal";
                case ANIM_ACTION -> "kind_animation";
                case NATIVE_MELEE -> "kind_melee";
                case SPECIES_TRAIT -> "species";
            });
        }
        paint(g, slot, x, y, size, lit);
    }

    private static void paint(GuiGraphics g, int index, int x, int y, int size, boolean lit) {
        if (size <= 0 || index < 0 || index >= SkillArtIndex.COUNT) return;
        boolean model = index < SkillArtIndex.MODEL_COUNT;
        int slot = model ? index : index - SkillArtIndex.MODEL_COUNT;
        int cell = model ? SkillArtIndex.MODEL_CELL : SkillArtIndex.CELL;
        int columns = model ? SkillArtIndex.MODEL_COLUMNS : SkillArtIndex.COLUMNS;
        int rows = model ? SkillArtIndex.MODEL_COUNT / SkillArtIndex.MODEL_COLUMNS : SkillArtIndex.ROWS;
        MenuSkin.sprite(g, model ? MODELS : RELIEFS, cell * columns, cell * rows,
                x, y, size, size, (slot % columns) * cell, (slot / columns) * cell,
                cell, cell, lit ? BONE : DIM);
    }

    /** Status stays outside the silhouette's centre even at minimum GUI size. */
    public static void badge(GuiGraphics g, int glyph, int x, int y) {
        g.fill(x, y, x + 9, y + 9, 0xF2141019);
        MenuSkin.icon(g, glyph, x, y, 9, true);
    }
}
