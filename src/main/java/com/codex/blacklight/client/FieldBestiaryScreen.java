package com.codex.blacklight.client;

import com.codex.blacklight.client.BestiaryCatalog.Entry;
import com.codex.blacklight.client.BestiaryCatalog.Faction;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.network.BestiarySyncPayload;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * 3-Faction Interactive 3D Field Bestiary Encyclopedia:
 * - Regular Military (Army, Marines, Air Force, Navy, Armor, Artillery, AA)
 * - Blackwatch Special Operations (Troopers, Super Soldiers, Apache, Switchblade, Armor)
 * - Blacklight Infected, Evolved & Apex Bosses (Common -> Supreme Hunter & Elizabeth Greene)
 * Full Appreciation Mode is active by default (all 44 entries live-rotatable in 3D from tick 0)
 * while tracking real encounter/kill medals per entry.
 */
public final class FieldBestiaryScreen extends Screen {
    private static Map<String, Integer> clientKills = Map.of();

    public static void acceptSync(BestiarySyncPayload payload) {
        clientKills = payload == null ? Map.of() : payload.kills();
    }

    public static int killsFor(String entityId) {
        return clientKills.getOrDefault(entityId, 0);
    }

    private Faction activeFaction = Faction.REGULAR_MILITARY;
    private List<Entry> visibleEntries = List.of();
    private int selectedIndex;
    private int scrollOffset;
    private String searchQuery = "";

    private EditBox searchBox;
    private final Map<String, Entity> previewCache = new HashMap<>();
    private Object cacheLevel;

    private float modelYaw = 215.0F;
    private float modelPitch = 12.0F;
    private float modelZoom = 1.0F;
    private boolean autoSpin = true;
    private boolean draggingModel;
    private double lastDragX, lastDragY;

    public FieldBestiaryScreen() {
        super(Component.translatable("screen.blacklight.bestiary.title"));
    }

    public FieldBestiaryScreen(Faction startFaction) {
        super(Component.translatable("screen.blacklight.bestiary.title"));
        this.activeFaction = startFaction == null ? Faction.REGULAR_MILITARY : startFaction;
    }

    public void selectFaction(Faction faction) {
        this.activeFaction = faction == null ? Faction.REGULAR_MILITARY : faction;
        this.selectedIndex = 0;
        this.scrollOffset = 0;
        this.modelZoom = 1.0F;
        rebuildList();
    }

    public void selectEntryById(String entryId) {
        for (Faction f : Faction.values()) {
            var list = BestiaryCatalog.byFaction(f);
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).id().equals(entryId)) {
                    activeFaction = f;
                    searchQuery = "";
                    if (searchBox != null) searchBox.setValue("");
                    rebuildList();
                    selectedIndex = i;
                    ensureVisible();
                    return;
                }
            }
        }
    }

    @Override
    protected void init() {
        int topY = 8;
        int tabW = Math.min(118, (width - 210) / 3);
        int tabX = 12;
        for (int i = 0; i < Faction.values().length; i++) {
            Faction f = Faction.values()[i];
            int count = BestiaryCatalog.byFaction(f).size();
            addRenderableWidget(Button.builder(
                    Component.translatable("bestiary.blacklight.faction." + f.id, count),
                    b -> selectFaction(f)).bounds(tabX + i * (tabW + 4), topY, tabW, 18).build());
        }

        int searchW = Math.min(130, Math.max(82, width - (tabX + 3 * (tabW + 4)) - 76));
        searchBox = new EditBox(font, width - searchW - 64, topY + 1, searchW, 16,
                Component.translatable("screen.blacklight.bestiary.search"));
        searchBox.setHint(Component.translatable("screen.blacklight.bestiary.search"));
        searchBox.setValue(searchQuery);
        searchBox.setResponder(text -> {
            searchQuery = text;
            selectedIndex = 0;
            scrollOffset = 0;
            rebuildList();
        });
        addRenderableWidget(searchBox);

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width - 58, topY, 48, 18).build());

        // Bottom viewport spin toggle
        int stageLeft = listRight() + 8;
        int stageW = detailLeft() - stageLeft - 8;
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.bestiary.spin"), b -> autoSpin = !autoSpin)
                .bounds(stageLeft + 6, height - 28, Math.min(82, Math.max(58, stageW / 3)), 16).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.bestiary.reset_view"), b -> {
            modelYaw = 215.0F;
            modelPitch = 12.0F;
            modelZoom = 1.0F;
        }).bounds(stageLeft + 6 + Math.min(82, Math.max(58, stageW / 3)) + 4, height - 28, Math.min(72, Math.max(52, stageW / 3)), 16).build());

        rebuildList();
    }

    private void rebuildList() {
        visibleEntries = BestiaryCatalog.filter(activeFaction, searchQuery, this::entryTitle);
        if (selectedIndex >= visibleEntries.size()) selectedIndex = Math.max(0, visibleEntries.size() - 1);
        ensureVisible();
    }

    private String entryTitle(Entry e) {
        return Component.translatable("bestiary.blacklight.entry." + e.id() + ".name").getString();
    }

    private int listLeft() { return 12; }
    private int listRight() { return Math.min(188, Math.max(126, (int) (width * 0.25F))); }
    private int detailLeft() { return width - Math.min(248, Math.max(176, (int) (width * 0.36F))) - 12; }
    private int contentTop() { return 34; }
    private int contentBottom() { return height - 10; }

    private int rowHeight() { return 20; }
    private int visibleRows() { return Math.max(1, (contentBottom() - contentTop() - 8) / rowHeight()); }

    private void ensureVisible() {
        int rows = visibleRows();
        if (selectedIndex < scrollOffset) scrollOffset = selectedIndex;
        if (selectedIndex >= scrollOffset + rows) scrollOffset = selectedIndex - rows + 1;
        scrollOffset = Mth.clamp(scrollOffset, 0, Math.max(0, visibleEntries.size() - rows));
    }

    private Entry currentEntry() {
        if (visibleEntries.isEmpty()) return null;
        return visibleEntries.get(Mth.clamp(selectedIndex, 0, visibleEntries.size() - 1));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (autoSpin && !draggingModel) {
            modelYaw = Mth.wrapDegrees(modelYaw + 0.55F);
        }

        // Deep tactical dossier backdrop
        g.fill(0, 0, width, height, 0xEC090E13);
        g.fill(0, 0, width, 30, 0xFF0E161E);
        g.hLine(0, width - 1, 30, activeFaction.accentColor);

        int top = contentTop(), bot = contentBottom();
        int l0 = listLeft(), l1 = listRight();
        int s0 = l1 + 8, s1 = detailLeft() - 8;
        int d0 = detailLeft(), d1 = width - 12;

        // 1. Left Roster List Panel
        g.fill(l0, top, l1, bot, 0xD80D141B);
        g.renderOutline(l0, top, l1 - l0, bot - top, 0xAA354A56);
        int rows = visibleRows();
        int rh = rowHeight();
        for (int i = 0; i < rows && scrollOffset + i < visibleEntries.size(); i++) {
            int idx = scrollOffset + i;
            Entry e = visibleEntries.get(idx);
            int ry = top + 4 + i * rh;
            boolean sel = idx == selectedIndex;
            boolean hov = mouseX >= l0 + 2 && mouseX <= l1 - 2 && mouseY >= ry && mouseY < ry + rh - 2;
            int bg = sel ? activeFaction.headerBg : (hov ? 0x661E2C36 : 0x40121B22);
            g.fill(l0 + 3, ry, l1 - 3, ry + rh - 2, bg);
            if (sel) g.fill(l0 + 3, ry, l0 + 6, ry + rh - 2, activeFaction.accentColor);

            String title = entryTitle(e);
            int maxW = (l1 - l0) - 24;
            if (font.width(title) > maxW) title = font.plainSubstrByWidth(title, Math.max(16, maxW - 6)) + "…";
            g.drawString(font, title, l0 + 10, ry + 5, sel ? 0xFFFFFFFF : 0xFFC5D4DC, false);

            int tier = BestiaryCatalog.medalTier(killsFor(e.entityId()));
            if (tier > 0) {
                int mCol = tier == 3 ? 0xFFFFD85A : (tier == 2 ? 0xFFDCE6EE : 0xFFD28B56);
                g.fill(l1 - 11, ry + 6, l1 - 6, ry + 11, mCol);
            }
        }
        // Scrollbar thumb
        if (visibleEntries.size() > rows) {
            int trackH = bot - top - 8;
            int thumbH = Math.max(16, trackH * rows / visibleEntries.size());
            int thumbY = top + 4 + (trackH - thumbH) * scrollOffset / Math.max(1, visibleEntries.size() - rows);
            g.fill(l1 - 3, thumbY, l1 - 1, thumbY + thumbH, activeFaction.accentColor);
        }

        // 2. Center Interactive 3D Specimen Viewport
        g.fill(s0, top, s1, bot, 0xD80A1016);
        g.renderOutline(s0, top, s1 - s0, bot - top, activeFaction.accentColor);
        // Subtle technical pedestal grid inside stage
        int stageMidX = (s0 + s1) / 2;
        int stageFloorY = top + (int) ((bot - top) * 0.72F);
        g.fill(s0 + 12, stageFloorY, s1 - 12, stageFloorY + 2, 0x6640606C);
        g.fill(stageMidX - 36, stageFloorY + 2, stageMidX + 36, stageFloorY + 4, (activeFaction.accentColor & 0x00FFFFFF) | 0x55000000);

        Entry entry = currentEntry();
        if (entry != null) {
            g.drawString(font, Component.translatable("screen.blacklight.bestiary.appreciation_badge"),
                    s0 + 8, top + 6, activeFaction.accentColor, false);
            String zoomStr = String.format(java.util.Locale.ROOT, "3D · %.0f%%", modelZoom * 100.0F);
            g.drawString(font, zoomStr, s1 - font.width(zoomStr) - 8, top + 6, 0xFF9FB5C0, false);

            render3dSpecimen(g, entry, s0 + 4, top + 18, s1 - 4, bot - 34, stageMidX, stageFloorY - 4);
            g.drawCenteredString(font, Component.translatable("screen.blacklight.bestiary.drag_hint"),
                    stageMidX, bot - 42, 0xFF8EA4B0);

            // 3. Right Technical Dossier Card
            renderDossierCard(g, entry, d0, top, d1, bot);
        }

        super.render(g, mouseX, mouseY, partial);
    }

    private void render3dSpecimen(GuiGraphics g, Entry entry, int x0, int y0, int x1, int y1, int cx, int floorY) {
        if (entry.variantFlag() == BestiaryCatalog.VARIANT_NAVAL_SCHEMATIC) {
            renderNavalSchematic(g, x0, y0, x1, y1, cx, floorY);
            return;
        }
        Entity entity = previewEntity(entry);
        if (entity == null) return;

        g.enableScissor(x0, y0, x1, y1);
        try {
            float scale = entry.previewScale() * modelZoom * Math.min(1.15F, Math.max(0.68F, (x1 - x0) / 170.0F));
            var pose = g.pose();
            pose.pushPose();
            pose.translate(cx, floorY - entry.previewYOffset() * scale, 180.0F);
            pose.scale(scale, scale, -scale);

            Quaternionf flipZ = new Quaternionf().rotateZ((float) Math.PI);
            Quaternionf pitchQ = new Quaternionf().rotateX((float) Math.toRadians(modelPitch));
            Quaternionf yawQ = new Quaternionf().rotateY((float) Math.toRadians(modelYaw));
            flipZ.mul(pitchQ).mul(yawQ);
            pose.mulPose(flipZ);

            Lighting.setupForEntityInInventory();
            var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
            dispatcher.setRenderShadow(false);
            MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
            RenderSystem.runAsFancy(() -> dispatcher.render(entity, 0.0, 0.0, 0.0, 0.0F, 1.0F, pose, buffers, 0xF000F0));
            buffers.endBatch();
            dispatcher.setRenderShadow(true);
            pose.popPose();
            Lighting.setupFor3DItems();
        } catch (Throwable ignored) {
            // Never crash UI on any custom entity model edge case
        } finally {
            g.disableScissor();
        }
    }

    private void renderNavalSchematic(GuiGraphics g, int x0, int y0, int x1, int y1, int cx, int floorY) {
        int midY = (y0 + y1) / 2;
        int w = Math.min(180, (x1 - x0) - 24);
        int sx = cx - w / 2;
        // CVN-78 Gerald R. Ford elevation blueprint
        g.fill(sx + 8, midY - 26, sx + w - 8, midY - 12, 0xFF4D6270);
        g.fill(sx, midY - 28, sx + w, midY - 24, 0xFF7B94A4); // flat CATOBAR flight deck
        g.fill(sx + (int) (w * 0.72), midY - 46, sx + (int) (w * 0.84), midY - 28, 0xFF6B8494); // aft stealth island
        g.hLine(sx + 4, sx + w - 4, midY - 26, 0xFFE8C868); // catapult track stripe
        g.drawCenteredString(font, "CVN-78 USS Gerald R. Ford (337×78)", cx, midY - 6, 0xFF9EE4F5);
        // DDG-79 Arleigh Burke destroyer elevation blueprint
        int dw = (int) (w * 0.68);
        int dx = cx - dw / 2;
        g.fill(dx + 8, midY + 24, dx + dw - 6, midY + 34, 0xFF435866);
        g.fill(dx + (int) (dw * 0.30), midY + 12, dx + (int) (dw * 0.62), midY + 24, 0xFF5D7686);
        g.vLine(dx + (int) (dw * 0.45), midY + 2, midY + 12, 0xFFA2C8D8);
        g.drawCenteredString(font, "DDG-79 Arleigh Burke Guided-Missile Destroyer", cx, midY + 40, 0xFF8BE2C4);
    }

    private Entity previewEntity(Entry entry) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        if (cacheLevel != mc.level) {
            previewCache.clear();
            cacheLevel = mc.level;
        }
        return previewCache.computeIfAbsent(entry.id(), id -> {
            ResourceLocation rl = ResourceLocation.tryParse(entry.entityId());
            if (rl == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) return null;
            Entity created = BuiltInRegistries.ENTITY_TYPE.get(rl).create(mc.level);
            if (created instanceof MilitarySoldier soldier) {
                if (entry.variantFlag() == BestiaryCatalog.VARIANT_ENGINEER) {
                    soldier.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.IRON_PICKAXE));
                } else if (entry.variantFlag() == BestiaryCatalog.VARIANT_MEDIC) {
                    soldier.setCivicUniform(2);
                }
            }
            return created;
        });
    }

    private void renderDossierCard(GuiGraphics g, Entry e, int x0, int y0, int x1, int y1) {
        g.fill(x0, y0, x1, y1, 0xD80D141B);
        g.renderOutline(x0, y0, x1 - x0, y1 - y0, 0xAA354A56);
        int pad = 8;
        int w = (x1 - x0) - pad * 2;
        int cy = y0 + 8;

        // Header banner
        g.fill(x0 + 2, y0 + 2, x1 - 2, y0 + 34, e.faction().headerBg);
        g.drawString(font, entryTitle(e), x0 + pad, cy, 0xFFFFFFFF, false);
        cy += 11;
        int kills = killsFor(e.entityId());
        String sub = Component.translatable(e.branchKey()).getString()
                + "  ·  " + Component.translatable("screen.blacklight.bestiary.kills", kills).getString();
        g.drawString(font, font.plainSubstrByWidth(sub, w), x0 + pad, cy, e.faction().accentColor, false);
        cy = y0 + 40;

        // 5 Live Code-Driven Stat Bars
        cy = drawStatBar(g, x0 + pad, cy, w, Component.translatable("screen.blacklight.bestiary.stat_hp").getString(),
                formatNum(e.hp()), (float) Math.min(1.0, Math.log1p(e.hp()) / Math.log1p(1400.0)), 0xFF56DC92);
        cy = drawStatBar(g, x0 + pad, cy, w, Component.translatable("screen.blacklight.bestiary.stat_armor").getString(),
                formatNum(e.armor()), (float) Math.min(1.0, e.armor() / 30.0), 0xFF66B8F2);
        cy = drawStatBar(g, x0 + pad, cy, w, Component.translatable("screen.blacklight.bestiary.stat_dmg").getString(),
                formatNum(e.damage()), (float) Math.min(1.0, e.damage() / 64.0), 0xFFFF7A66);
        cy = drawStatBar(g, x0 + pad, cy, w, Component.translatable("screen.blacklight.bestiary.stat_range").getString(),
                formatNum(e.range()) + "m", (float) Math.min(1.0, e.range() / 160.0), 0xFFFFD06E);
        cy = drawStatBar(g, x0 + pad, cy, w, Component.translatable("screen.blacklight.bestiary.stat_speed").getString(),
                formatNum(e.speed()), (float) Math.min(1.0, e.speed() / 14.0), 0xFFB898F8);

        cy += 4;
        cy = drawSection(g, x0 + pad, cy, w, y1 - 8,
                Component.translatable("screen.blacklight.bestiary.sec_armament").getString(),
                Component.translatable(e.armamentKey()).getString(), 0xFFE8D08A);
        cy = drawSection(g, x0 + pad, cy, w, y1 - 8,
                Component.translatable("screen.blacklight.bestiary.sec_counter").getString(),
                Component.translatable(e.counterKey()).getString(), 0xFF8BE5C4);
        drawSection(g, x0 + pad, cy, w, y1 - 8,
                Component.translatable("screen.blacklight.bestiary.sec_lore").getString(),
                Component.translatable(e.loreKey()).getString(), 0xFFD0DCE4);
    }

    private int drawStatBar(GuiGraphics g, int x, int y, int w, String label, String value, float ratio, int color) {
        g.drawString(font, label, x, y, 0xFFAABBC6, false);
        g.drawString(font, value, x + w - font.width(value), y, 0xFFFFFFFF, false);
        int barY = y + 9;
        g.fill(x, barY, x + w, barY + 4, 0xFF1A242D);
        int fill = Math.clamp(Math.round(w * Mth.clamp(ratio, 0.03F, 1.0F)), 2, w);
        g.fill(x, barY, x + fill, barY + 4, color);
        return y + 16;
    }

    private int drawSection(GuiGraphics g, int x, int y, int w, int maxY, String heading, String body, int headColor) {
        if (y + 18 >= maxY) return y;
        g.drawString(font, heading, x, y, headColor, false);
        y += 10;
        List<FormattedCharSequence> lines = font.split(Component.literal(body), w);
        for (var line : lines) {
            if (y + 9 > maxY) break;
            g.drawString(font, line, x, y, 0xFFD4E0E8, false);
            y += 10;
        }
        return y + 5;
    }

    private static String formatNum(double v) {
        return Math.abs(v - Math.rint(v)) < 0.05
                ? Integer.toString((int) Math.rint(v))
                : String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        int top = contentTop(), bot = contentBottom();
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (x >= listLeft() && x <= listRight() && y >= top + 4 && y <= bot) {
                int idx = scrollOffset + (int) ((y - (top + 4)) / rowHeight());
                if (idx >= 0 && idx < visibleEntries.size()) {
                    selectedIndex = idx;
                    modelZoom = 1.0F;
                    return true;
                }
            }
            if (x >= listRight() + 8 && x <= detailLeft() - 8 && y >= top && y <= bot - 30) {
                draggingModel = true;
                autoSpin = false;
                lastDragX = x;
                lastDragY = y;
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && draggingModel) {
            draggingModel = false;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (draggingModel && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            modelYaw = Mth.wrapDegrees(modelYaw + (float) (x - lastDragX) * 1.4F);
            modelPitch = Mth.clamp(modelPitch + (float) (y - lastDragY) * 0.75F, -40.0F, 55.0F);
            lastDragX = x;
            lastDragY = y;
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horiz, double vert) {
        if (x >= listLeft() && x <= listRight()) {
            scrollOffset = Mth.clamp(scrollOffset - (int) Math.signum(vert) * 2, 0, Math.max(0, visibleEntries.size() - visibleRows()));
            return true;
        }
        if (x >= listRight() + 8 && x <= detailLeft() - 8) {
            modelZoom = Mth.clamp(modelZoom + (float) vert * 0.12F, 0.55F, 1.85F);
            return true;
        }
        return super.mouseScrolled(x, y, horiz, vert);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (searchBox != null && searchBox.isFocused()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) { searchBox.setFocused(false); return true; }
            return super.keyPressed(key, scan, mods);
        }
        if (key == GLFW.GLFW_KEY_UP && selectedIndex > 0) { selectedIndex--; ensureVisible(); return true; }
        if (key == GLFW.GLFW_KEY_DOWN && selectedIndex + 1 < visibleEntries.size()) { selectedIndex++; ensureVisible(); return true; }
        if (key == GLFW.GLFW_KEY_1) { selectFaction(Faction.REGULAR_MILITARY); return true; }
        if (key == GLFW.GLFW_KEY_2) { selectFaction(Faction.BLACKWATCH); return true; }
        if (key == GLFW.GLFW_KEY_3) { selectFaction(Faction.INFECTED_SWARM); return true; }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) {}
}
