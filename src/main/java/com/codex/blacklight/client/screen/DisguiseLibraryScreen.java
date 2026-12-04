package com.codex.blacklight.client.screen;

import com.codex.blacklight.apex.ApexMorphLimits;
import com.codex.blacklight.client.ApexClientState;
import com.codex.blacklight.client.BlacklightUi;
import com.codex.blacklight.client.DisguiseControls;
import com.codex.blacklight.client.MorphKeyRouter;
import com.codex.blacklight.disguise.*;
import com.codex.blacklight.forge.PacketDistributor;
import com.codex.blacklight.infection.NativeInfection;
import com.codex.blacklight.infection.NativeTissue;
import com.codex.blacklight.network.DisguiseSelectPayload;
import com.codex.blacklight.network.MorphPayloads;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;

/**
 * Blacklight Morph Library & Skill Keybind Editor:
 * displays live 3D entity portraits, rotating showcase, stats/dimensions, favorite toggles,
 * one-click key randomization, and per-form click-to-rebind keycaps persisted server-side.
 */
public final class DisguiseLibraryScreen extends Screen {
    private final Screen parent;
    private final Map<DisguiseIdentity, Mob> previewCache = new HashMap<>();
    private Object previewLevel;
    private DisguiseLibrary library = DisguiseLibrary.EMPTY;
    private int page, selected, rows, left, listWidth, right, detailWidth;
    private int capturingSkillIndex = -1;

    public DisguiseLibraryScreen(Screen parent) {
        super(Component.translatable("screen.blacklight.identity_library"));
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g) {}

    @Override
    protected void init() {
        if (minecraft.player != null) library = ModAttachments.getData(minecraft.player, ModAttachments.DISGUISE_LIBRARY);
        rows = Math.max(1, Math.min(8, (height - 104) / 28));
        left = 12;
        listWidth = Math.min(200, Math.max(116, width * 38 / 100));
        right = left + listWidth + 12;
        detailWidth = Math.max(120, width - right - 12);
        selected = Math.max(0, Math.min(selected, library.identities().size() - 1));
        page = rows > 0 ? selected / rows : 0;
        capturingSkillIndex = -1;
        rebuild();
    }

    private void rebuild() {
        clearWidgets();
        int start = page * rows;
        for (int i = start; i < Math.min(start + rows, library.identities().size()); i++) {
            final int index = i;
            var identity = library.identities().get(i);
            String prefix = identity.profile().favorite() ? "★ " : "";
            int skillCnt = identity.profile().skills().size();
            String suffix = skillCnt > 0 ? " [" + skillCnt + "技]" : "";
            int btnW = listWidth - 28;
            String rawLabel = prefix + identity.displayName().getString() + suffix;
            Component label = Component.literal(BlacklightUi.fit(font, rawLabel, Math.max(24, btnW - 8)));
            addRenderableWidget(Button.builder(label, b -> {
                selected = index;
                capturingSkillIndex = -1;
                rebuild();
            }).bounds(left + 28, 38 + (i - start) * 28, btnW, 24).build(TutorialButton::new));
        }

        var previous = addRenderableWidget(Button.builder(Component.literal("‹"), b -> {
            page--;
            capturingSkillIndex = -1;
            rebuild();
        }).bounds(left, height - 54, 28, 20).build(TutorialButton::new));
        var next = addRenderableWidget(Button.builder(Component.literal("›"), b -> {
            page++;
            capturingSkillIndex = -1;
            rebuild();
        }).bounds(left + listWidth - 28, height - 54, 28, 20).build(TutorialButton::new));
        previous.active = page > 0;
        next.active = (page + 1) * rows < library.identities().size();

        boolean hasSelected = !library.identities().isEmpty() && selected >= 0 && selected < library.identities().size();
        DisguiseIdentity cur = hasSelected ? library.identities().get(selected) : DisguiseIdentity.EMPTY;

        int actionW = Math.max(48, (detailWidth - 12) / 3);
        var favBtn = addRenderableWidget(Button.builder(
                Component.translatable(cur.profile().favorite() ? "screen.blacklight.morph_unfavorite" : "screen.blacklight.morph_favorite"),
                b -> PacketDistributor.sendToServer(new MorphPayloads.MorphLibraryActionPayload(
                        library.revision(), selected, MorphPayloads.MorphLibraryActionPayload.ACTION_TOGGLE_FAVORITE)))
                .bounds(right, height - 80, actionW, 20).build(TutorialButton::new));
        var randBtn = addRenderableWidget(Button.builder(
                Component.translatable("screen.blacklight.morph_randomize"),
                b -> {
                    capturingSkillIndex = -1;
                    PacketDistributor.sendToServer(new MorphPayloads.MorphLibraryActionPayload(
                            library.revision(), selected, MorphPayloads.MorphLibraryActionPayload.ACTION_RANDOMIZE_KEYS));
                })
                .bounds(right + actionW + 6, height - 80, actionW, 20).build(TutorialButton::new));
        var delBtn = addRenderableWidget(Button.builder(
                Component.translatable("screen.blacklight.morph_delete"),
                b -> {
                    capturingSkillIndex = -1;
                    PacketDistributor.sendToServer(new MorphPayloads.MorphLibraryActionPayload(
                            library.revision(), selected, MorphPayloads.MorphLibraryActionPayload.ACTION_DELETE_ENTRY));
                })
                .bounds(right + (actionW + 6) * 2, height - 80, detailWidth - (actionW + 6) * 2, 20).build(TutorialButton::new));

        favBtn.active = hasSelected;
        randBtn.active = hasSelected && !cur.profile().skills().isEmpty();
        delBtn.active = hasSelected;

        if (hasSelected) {
            List<CapturedSkill> skills = cur.profile().skills();
            int skillTop = 134;
            int maxBottom = height - 88;
            int btnW = Math.min(76, Math.max(48, detailWidth / 4));
            for (int i = 0; i < skills.size(); i++) {
                int y = skillTop + i * 22;
                if (y + 20 > maxBottom) break;
                final int skillIdx = i;
                CapturedSkill sk = skills.get(i);
                Component keyComp = capturingSkillIndex == skillIdx
                        ? Component.translatable("screen.blacklight.morph_press_key")
                        : Component.literal("[" + MorphKeyRouter.keyLabel(sk.boundKeyCode()) + "]");
                addRenderableWidget(Button.builder(keyComp, b -> {
                    capturingSkillIndex = (capturingSkillIndex == skillIdx) ? -1 : skillIdx;
                    rebuild();
                }).bounds(right + detailWidth - btnW - 4, y + 1, btnW, 18).build(TutorialButton::new));
            }
        }

        var choose = addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.identity_use"), b -> {
            PacketDistributor.sendToServer(new DisguiseSelectPayload(library.revision(), selected));
            minecraft.setScreen(null);
        }).bounds(right, height - 54, detailWidth, 20).build(TutorialButton::new));
        choose.active = hasSelected;

        addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose())
                .bounds(width - 92, height - 28, 80, 20).build(TutorialButton::new));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (capturingSkillIndex >= 0) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                capturingSkillIndex = -1;
                rebuild();
                return true;
            }
            int bind = (keyCode == GLFW.GLFW_KEY_BACKSPACE || keyCode == GLFW.GLFW_KEY_DELETE) ? 0 : keyCode;
            PacketDistributor.sendToServer(new MorphPayloads.MorphRebindPayload(
                    library.revision(), selected, capturingSkillIndex, bind));
            capturingSkillIndex = -1;
            rebuild();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (capturingSkillIndex >= 0 && button >= 0) {
            PacketDistributor.sendToServer(new MorphPayloads.MorphRebindPayload(
                    library.revision(), selected, capturingSkillIndex, MorphKeyPool.encodeMouseButton(button)));
            capturingSkillIndex = -1;
            rebuild();
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void tick() {
        if (minecraft.player == null || !minecraft.player.isAlive()
                || !ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE).isPrototypeMode()) {
            minecraft.setScreen(null);
            return;
        }
        var next = ModAttachments.getData(minecraft.player, ModAttachments.DISGUISE_LIBRARY);
        if (next.revision() != library.revision()) {
            library = next;
            selected = Math.max(0, Math.min(selected, library.identities().size() - 1));
            page = rows > 0 ? selected / rows : 0;
            rebuild();
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        BlacklightUi.backdrop(g, width, height);
        BlacklightUi.panel(g, left - 4, 36, left + listWidth + 4, height - 57);
        BlacklightUi.panel(g, right - 4, 36, width - 7, height - 57);
        BlacklightUi.title(g, font, title, 12, 14);
        g.drawString(font, Component.translatable("screen.blacklight.identity_count",
                library.identities().size(), DisguiseLibrary.LIMIT), right, 14, 0xFFAAA4AD, false);

        for (int i = page * rows; i < Math.min((page + 1) * rows, library.identities().size()); i++) {
            int y = 38 + (i - page * rows) * 28;
            boolean isSel = i == selected;
            if (isSel) {
                g.fill(left - 2, y - 1, left + listWidth + 2, y + 25, 0x33E03A4A);
            }
            var identity = library.identities().get(i);
            drawPortraitBox(g, identity, left + 1, y + 1, left + 25, y + 25, 205.0F, 10.0F, isSel);
        }

        if (library.identities().isEmpty()) {
            paragraph(g, Component.translatable("screen.blacklight.identity_empty"), right, 44, detailWidth, 0xFFCEC4C9);
        } else {
            var identity = library.identities().get(selected);
            int boxX1 = right + 4;
            int boxY1 = 42;
            int boxX2 = boxX1 + 80;
            int boxY2 = boxY1 + 80;
            float spinYaw = (System.currentTimeMillis() % 7200L) * 0.05F;
            drawPortraitBox(g, identity, boxX1, boxY1, boxX2, boxY2, spinYaw, 8.0F, true);

            int infoX = boxX2 + 10;
            int infoW = Math.max(48, right + detailWidth - infoX - 4);
            int infoY = 44;

            String titleText = BlacklightUi.fit(font, identity.displayName().getString(), infoW);
            g.drawString(font, titleText, infoX, infoY, BlacklightUi.TEXT, false);
            infoY += font.lineHeight + 3;

            String idText = identity.hostEntityType() != null && identity.hostEntityType() != identity.entityType()
                    ? identity.type() + " -> " + net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(identity.hostEntityType())
                    : identity.type();
            g.drawString(font, BlacklightUi.fit(font, idText, infoW), infoX, infoY, 0xFF9EA6B8, false);
            infoY += font.lineHeight + 4;

            MorphProfile profile = identity.profile();
            MorphStatsSnapshot st = profile.stats();
            String qualityTag = st.fullCapture() ? "[完整基因]" : "[基础击杀]";
            String infectedTag = st.nativeInfected() ? "  [黑光强化]" : "";
            int badgeColor = st.nativeInfected() ? 0xFFF27C85 : (st.fullCapture() ? BlacklightUi.GOLD : 0xFFB0AAB4);
            g.drawString(font, BlacklightUi.fit(font, qualityTag + infectedTag, infoW), infoX, infoY, badgeColor, false);
            infoY += font.lineHeight + 5;

            if (!st.isEmpty()) {
                String line1 = String.format("HP %.0f   |   ATK %.1f", st.maxHealth(), st.attackDamage());
                String line2 = String.format("ARM %.0f   |   体型 %.1fx%.1f", st.armor(), st.width(), st.height());
                g.drawString(font, BlacklightUi.fit(font, line1, infoW), infoX, infoY, 0xFFE3B9BE, false);
                infoY += font.lineHeight + 3;
                g.drawString(font, BlacklightUi.fit(font, line2, infoW), infoX, infoY, 0xFFD5B6BC, false);
            } else {
                var trait = SpeciesTrait.of(identity.type());
                infoY = paragraph(g, Component.translatable("species.blacklight." + trait.id()), infoX, infoY, infoW, 0xFFF0E5E7) + 2;
                if (trait != SpeciesTrait.NONE) {
                    paragraph(g, Component.translatable("screen.blacklight.species_key",
                            DisguiseControls.ABILITY.getTranslatedKeyMessage(), trait.cooldown / 20F), infoX, infoY, infoW, 0xFFFFB0AF);
                }
            }

            g.fill(right + 3, 128, right + detailWidth - 3, 129, BlacklightUi.LINE);

            List<CapturedSkill> skills = profile.skills();
            int maxSlots = ApexMorphLimits.forStage(ApexClientState.worldStage(), ApexClientState.active()).maxSkillSlots();
            int skillTop = 134;
            int maxBottom = height - 88;
            int btnW = Math.min(76, Math.max(48, detailWidth / 4));
            for (int i = 0; i < skills.size(); i++) {
                int y = skillTop + i * 22;
                if (y + 20 > maxBottom) break;
                g.fill(right + 2, y, right + detailWidth - 2, y + 20, 0x99151720);
                g.fill(right + 2, y, right + 4, y + 20, i < maxSlots ? 0xFFB83546 : 0xFF4A444C);

                CapturedSkill sk = skills.get(i);
                boolean locked = i >= maxSlots;
                String kindTag = switch (sk.kind()) {
                    case PRESET_BOSS -> "[BOSS]";
                    case RANGED_MOB -> "[远程]";
                    case AI_GOAL -> "[AI招式]";
                    case ANIM_ACTION -> "[动作]";
                    case SPECIES_TRAIT -> "[特性]";
                    case NATIVE_MELEE -> "[近战]";
                };
                String lockNote = locked ? " (" + ApexMorphLimits.requiredStageForSlot(i) + "阶解锁)" : "";
                String line = kindTag + " " + sk.displayName() + " · " + String.format("%.1fs", sk.cooldownTicks() / 20.0F) + lockNote;
                int maxTextW = Math.max(40, detailWidth - btnW - 14);
                g.drawString(font, BlacklightUi.fit(font, line, maxTextW), right + 8, y + 6, locked ? 0xFF8C7E84 : 0xFFEDE2E4, false);
            }

            if (skillTop + Math.min(skills.size(), 5) * 22 + 10 < maxBottom) {
                paragraph(g, Component.translatable("screen.blacklight.identity_note"),
                        right + 4, maxBottom - 18, detailWidth - 8, 0xFF928A94);
            }
        }

        g.drawCenteredString(font, Component.literal((page + 1) + " / " + Math.max(1, (library.identities().size() + rows - 1) / rows)),
                left + listWidth / 2, height - 48, 0xFFB7ABB5);
        super.render(g, mx, my, partial);
    }

    private void drawPortraitBox(GuiGraphics g, DisguiseIdentity identity,
                                 int x1, int y1, int x2, int y2,
                                 float yawDeg, float pitchDeg, boolean highlight) {
        g.fill(x1, y1, x2, y2, 0xE60D0F14);
        int border = highlight ? 0xFFE03A4A : 0xFF3A3540;
        g.fill(x1, y1, x2, y1 + 1, border);
        g.fill(x1, y2 - 1, x2, y2, border);
        g.fill(x1, y1, x1 + 1, y2, border);
        g.fill(x2 - 1, y1, x2, y2, border);

        Mob preview = getOrCreatePreview(identity);
        if (preview != null && renderEntityPreview(g, preview, x1 + 1, y1 + 1, x2 - 1, y2 - 1, yawDeg, pitchDeg)) {
            return;
        }
        var fallbackType = identity.hostEntityType() != null ? identity.hostEntityType() : identity.entityType();
        var egg = fallbackType != null ? SpawnEggItem.byId(fallbackType) : null;
        int ix = (x1 + x2 - 16) / 2;
        int iy = (y1 + y2 - 16) / 2;
        g.renderItem(new ItemStack(egg != null ? egg : Items.SPAWNER), ix, iy);
    }

    private Mob getOrCreatePreview(DisguiseIdentity identity) {
        if (minecraft == null || minecraft.level == null || identity == null || !identity.valid()) return null;
        if (previewLevel != minecraft.level) {
            previewCache.clear();
            previewLevel = minecraft.level;
        }
        if (previewCache.containsKey(identity)) {
            return previewCache.get(identity);
        }
        Mob mob = null;
        try {
            var created = identity.entityType().create(minecraft.level);
            if (created instanceof Mob m) {
                if (!identity.appearance().isEmpty()) {
                    try {
                        m.load(identity.appearance().copy());
                    } catch (Throwable ignored) {}
                }
                m.setNoAi(true);
                m.setCustomName(null);
                m.setCustomNameVisible(false);
                m.setInvisible(false);
                m.refreshDimensions();
                if (identity.profile().stats().nativeInfected() && NativeInfection.preserve(m)) {
                    CompoundTag tissue = new CompoundTag();
                    tissue.putInt("Schema", 1);
                    tissue.putLong("Age", Math.max(200L, identity.appearance().getLong("BlacklightNativeAge")));
                    String coreId = identity.appearance().getString("BlacklightNativeCore");
                    if (coreId.isBlank()) coreId = NativeTissue.coreId(m);
                    tissue.putString("Core", coreId);
                    tissue.putLong("SampledAt", minecraft.level.getGameTime());
                    ModAttachments.setData(m, ModAttachments.NATIVE_TISSUE, tissue);
                }
                mob = m;
            }
        } catch (Throwable ignored) {
            mob = null;
        }
        previewCache.put(identity, mob);
        return mob;
    }

    private static boolean renderEntityPreview(GuiGraphics g, Mob mob, int x1, int y1, int x2, int y2,
                                               float yawDeg, float pitchDeg) {
        if (x2 <= x1 || y2 <= y1) return false;
        g.enableScissor(x1, y1, x2, y2);
        PoseStack pose = g.pose();
        pose.pushPose();
        float cx = (x1 + x2) * 0.5F;
        float cy = y2 - Math.max(3.0F, (y2 - y1) * 0.12F);
        float extent = Math.max(0.65F, Math.max(mob.getBbWidth() * 1.15F, mob.getBbHeight()));
        float scale = Math.max(6.0F, (Math.min(x2 - x1, y2 - y1) * 0.72F) / extent);

        pose.translate(cx, cy, 80.0F);
        pose.scale(scale, scale, -scale);
        Quaternionf qZ = Axis.ZP.rotationDegrees(180.0F);
        Quaternionf qX = Axis.XP.rotationDegrees(pitchDeg);
        qZ.mul(qX);
        pose.mulPose(qZ);
        pose.mulPose(Axis.YP.rotationDegrees(yawDeg));

        float prevBodyYRot = mob.yBodyRot;
        float prevYRot = mob.getYRot();
        float prevXRot = mob.getXRot();
        float prevHeadRotO = mob.yHeadRotO;
        float prevHeadRot = mob.yHeadRot;
        mob.yBodyRot = 0.0F;
        mob.setYRot(0.0F);
        mob.setXRot(0.0F);
        mob.yHeadRot = 0.0F;
        mob.yHeadRotO = 0.0F;

        Lighting.setupForEntityInInventory();
        var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        dispatcher.setRenderShadow(false);
        try {
            dispatcher.render(mob, 0.0D, 0.0D, 0.0D, 0.0F, 1.0F, pose, g.bufferSource(), 15728880);
            g.flush();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            dispatcher.setRenderShadow(true);
            mob.yBodyRot = prevBodyYRot;
            mob.setYRot(prevYRot);
            mob.setXRot(prevXRot);
            mob.yHeadRotO = prevHeadRotO;
            mob.yHeadRot = prevHeadRot;
            pose.popPose();
            Lighting.setupFor3DItems();
            g.disableScissor();
        }
    }

    private int paragraph(GuiGraphics g, Component text, int x, int y, int w, int color) {
        for (var line : font.split(text, w)) {
            if (y + font.lineHeight > height - 62) break;
            g.drawString(font, line, x, y, color, false);
            y += font.lineHeight + 2;
        }
        return y;
    }

    @Override
    public void removed() {
        previewCache.clear();
        previewLevel = null;
        super.removed();
    }

    @Override
    public void onClose() {
        previewCache.clear();
        previewLevel = null;
        minecraft.setScreen(parent);
    }
}
