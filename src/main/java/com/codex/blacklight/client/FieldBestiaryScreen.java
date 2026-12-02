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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;

/**
 * 3-Faction Interactive 3D Field Bestiary Encyclopedia:
 * - Regular Military (Army, Marines, Air Force, Navy, Armor, Artillery, AA)
 * - Blackwatch Special Operations (Troopers, Super Soldiers, Apache, Switchblade, Armor)
 * - Blacklight Infected, Evolved & Apex Bosses (Common -> Supreme Hunter & Elizabeth Greene)
 * Full Appreciation Mode is active by default (all 44 entries live-rotatable in 3D from tick 0)
 * while tracking real encounter/kill medals per entry.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class FieldBestiaryScreen extends Screen {
    private static Map<String, Integer> clientKills = Map.of();

    public static void acceptSync(BestiarySyncPayload payload) {
        clientKills = payload == null ? Map.of() : payload.kills();
    }

    public static int killsFor(String entityId) {
        return clientKills.getOrDefault(entityId, 0);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clientKills = Map.of();
    }

    private Faction activeFaction = Faction.REGULAR_MILITARY;
    private List<Entry> visibleEntries = List.of();
    private int selectedIndex;
    private int scrollOffset;
    private int dossierScroll;
    private int lastDossierContentH;
    private String searchQuery = "";

    private EditBox searchBox;
    private final Map<String, Entity> previewCache = new HashMap<>();
    private Object cacheLevel;

    private float modelYaw = 212.0F;
    private float modelPitch = -14.0F;
    private float modelZoom = 1.0F;
    private boolean autoSpin = true;
    private boolean marchingPose = false;
    private Button poseButton;
    private double poseAccum;
    private int lastPoseTick;
    private long lastRenderNanos;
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
        this.dossierScroll = 0;
        this.modelYaw = 212.0F;
        this.modelPitch = -14.0F;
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
                    dossierScroll = 0;
                    modelYaw = 212.0F;
                    modelPitch = -14.0F;
                    modelZoom = 1.0F;
                    ensureVisible();
                    return;
                }
            }
        }
    }

    @Override
    protected void init() {
        int topY = 8;
        int doneW = width < 360 ? 38 : 44;
        int searchW = Math.min(116, Math.max(width < 360 ? 52 : 64, width / 5));
        int tabsRoom = Math.max(66, width - 24 - searchW - doneW - 14);
        int tabW = Math.min(118, Math.max(20, (tabsRoom - 8) / 3));
        int tabX = 12;
        for (int i = 0; i < Faction.values().length; i++) {
            Faction f = Faction.values()[i];
            int count = BestiaryCatalog.byFaction(f).size();
            addRenderableWidget(Button.builder(
                    Component.translatable("bestiary.blacklight.faction." + f.id, count),
                    b -> selectFaction(f)).bounds(tabX + i * (tabW + 4), topY, tabW, 18).build());
        }

        int searchX = Math.max(tabX + 3 * (tabW + 4) + 2, width - searchW - doneW - 16);
        int actualSearchW = Math.max(24, (width - doneW - 16) - searchX);
        searchBox = new EditBox(font, searchX, topY + 1, actualSearchW, 16,
                Component.translatable("screen.blacklight.bestiary.search"));
        searchBox.setHint(Component.translatable("screen.blacklight.bestiary.search"));
        searchBox.setValue(searchQuery);
        searchBox.setResponder(text -> {
            searchQuery = text;
            selectedIndex = 0;
            scrollOffset = 0;
            dossierScroll = 0;
            modelYaw = 212.0F;
            modelPitch = -14.0F;
            modelZoom = 1.0F;
            rebuildList();
        });
        addRenderableWidget(searchBox);

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width - doneW - 12, topY, doneW, 18).build());

        // Bottom viewport spin, pose (Idle/March) & reset buttons fitted strictly inside [stageLeft + 2 .. detailLeft - 10]
        int stageLeft = listRight() + 8;
        int stageW = Math.max(36, detailLeft() - stageLeft - 8);
        int gap = 3;
        int btnW = Math.min(72, Math.max(10, (stageW - 12 - gap * 2) / 3));
        int totalBtnW = btnW * 3 + gap * 2;
        int btnStartX = stageLeft + Math.max(2, (stageW - totalBtnW) / 2);
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.bestiary.spin"), b -> autoSpin = !autoSpin)
                .bounds(btnStartX, height - 28, btnW, 16).build());
        poseButton = addRenderableWidget(Button.builder(poseLabel(), b -> {
            marchingPose = !marchingPose;
            b.setMessage(poseLabel());
        }).bounds(btnStartX + btnW + gap, height - 28, btnW, 16).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.bestiary.reset_view"), b -> {
            modelYaw = 212.0F;
            modelPitch = -14.0F;
            modelZoom = 1.0F;
        }).bounds(btnStartX + (btnW + gap) * 2, height - 28, btnW, 16).build());

        rebuildList();
    }

    @Override
    public void removed() {
        previewCache.clear();
        cacheLevel = null;
        super.removed();
    }

    private Component poseLabel() {
        return Component.translatable(marchingPose
                ? "screen.blacklight.bestiary.pose_march"
                : "screen.blacklight.bestiary.pose_idle");
    }

    private void rebuildList() {
        visibleEntries = BestiaryCatalog.filter(activeFaction, searchQuery, this::entryTitle);
        if (selectedIndex >= visibleEntries.size()) selectedIndex = Math.max(0, visibleEntries.size() - 1);
        ensureVisible();
    }

    private String entryTitle(Entry e) {
        return Component.translatable("bestiary.blacklight.entry." + e.id() + ".name").getString();
    }

    private String fitText(String text, int maxW) {
        if (maxW <= 8) return "";
        if (font.width(text) <= maxW) return text;
        int ell = font.width("…");
        return font.plainSubstrByWidth(text, Math.max(4, maxW - ell)) + "…";
    }

    private int listLeft() { return 12; }
    private int listRight() { return Math.min(204, Math.max(84, (int) (width * 0.255F))); }
    private int detailLeft() { return width - Math.min(248, Math.max(114, (int) (width * 0.355F))) - 12; }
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
        long nowNanos = System.nanoTime();
        double dt = lastRenderNanos == 0L ? 0.016 : Math.min(0.1, (nowNanos - lastRenderNanos) * 1e-9);
        lastRenderNanos = nowNanos;
        if (minecraft != null && !minecraft.isWindowActive()) {
            draggingModel = false;
        }
        if (autoSpin && !draggingModel) {
            modelYaw = Mth.wrapDegrees(modelYaw + (float) (32.0 * dt));
        }
        poseAccum += dt;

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

            String title = fitText(entryTitle(e), (l1 - l0) - 24);
            g.drawString(font, title, l0 + 10, ry + 5, sel ? 0xFFFFFFFF : 0xFFC5D4DC, false);

            int tier = BestiaryCatalog.medalTier(killsFor(e.entityId()));
            if (tier > 0) {
                int mCol = tier == 3 ? 0xFFFFD85A : (tier == 2 ? 0xFFDCE6EE : 0xFFD28B56);
                g.fill(l1 - 11, ry + 6, l1 - 6, ry + 11, mCol);
            }
        }
        if (visibleEntries.size() > rows) {
            int trackH = bot - top - 8;
            int thumbH = Math.max(16, trackH * rows / visibleEntries.size());
            int thumbY = top + 4 + (trackH - thumbH) * scrollOffset / Math.max(1, visibleEntries.size() - rows);
            g.fill(l1 - 3, thumbY, l1 - 1, thumbY + thumbH, activeFaction.accentColor);
        }

        // 2. Center Interactive 3D Specimen Viewport
        g.fill(s0, top, s1, bot, 0xD80A1016);
        g.renderOutline(s0, top, s1 - s0, bot - top, activeFaction.accentColor);
        int stageW = Math.max(20, s1 - s0);
        int stageMidX = (s0 + s1) / 2;
        int stageFloorY = top + (int) ((bot - top) * 0.72F);
        g.fill(s0 + 12, stageFloorY, s1 - 12, stageFloorY + 2, 0x6640606C);
        int pedHalf = Math.min(36, Math.max(12, stageW / 4));
        g.fill(stageMidX - pedHalf, stageFloorY + 2, stageMidX + pedHalf, stageFloorY + 4, (activeFaction.accentColor & 0x00FFFFFF) | 0x55000000);

        Entry entry = currentEntry();
        if (entry != null) {
            String zoomStr = String.format(java.util.Locale.ROOT, "3D · %.0f%%", modelZoom * 100.0F);
            int zoomW = font.width(zoomStr);
            String badgeStr = fitText(Component.translatable("screen.blacklight.bestiary.appreciation_badge").getString(),
                    Math.max(24, stageW - zoomW - 22));
            g.drawString(font, badgeStr, s0 + 8, top + 6, activeFaction.accentColor, false);
            g.drawString(font, zoomStr, s1 - zoomW - 8, top + 6, 0xFF9FB5C0, false);

            render3dSpecimen(g, entry, s0 + 4, top + 18, s1 - 4, bot - 46, stageMidX, stageFloorY - 4);
            String dragHint = fitText(Component.translatable("screen.blacklight.bestiary.drag_hint").getString(), stageW - 12);
            g.drawCenteredString(font, dragHint, stageMidX, bot - 42, 0xFF8EA4B0);

            // 3. Right Scrollable Technical Dossier Card
            renderDossierCard(g, entry, d0, top, d1, bot);
        }

        super.render(g, mouseX, mouseY, partial);
    }

    private void render3dSpecimen(GuiGraphics g, Entry entry, int x0, int y0, int x1, int y1, int cx, int floorY) {
        if (x1 <= x0 || y1 <= y0) return;
        if (entry.variantFlag() == BestiaryCatalog.VARIANT_NAVAL_SCHEMATIC) {
            g.enableScissor(x0, y0, x1, y1);
            try {
                renderNavalSchematic(g, x0, y0, x1, y1, cx, floorY);
            } finally {
                g.disableScissor();
            }
            return;
        }
        g.enableScissor(x0, y0, x1, y1);
        var pose = g.pose();
        var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        boolean pushed = false;
        boolean shadowDisabled = false;
        try {
            Entity entity = previewEntity(entry);
            if (entity == null || dispatcher.getRenderer(entity) == null) return;
            if (entity instanceof net.minecraft.world.entity.LivingEntity living) {
                if (marchingPose) {
                    int curTick = (int) (poseAccum * 20.0);
                    living.tickCount = curTick;
                    int steps = Math.min(3, Math.max(0, curTick - lastPoseTick));
                    for (int s = 0; s < steps; s++) {
                        living.walkAnimation.update(0.82F, 0.35F);
                    }
                    lastPoseTick = curTick;
                } else {
                    living.walkAnimation.setSpeed(0.0F);
                    lastPoseTick = (int) (poseAccum * 20.0);
                }
            } else if (marchingPose) {
                entity.tickCount = (int) (poseAccum * 20.0);
            }
            float scale = entry.previewScale() * modelZoom * Math.min(1.15F, Math.max(0.60F, (x1 - x0) / 170.0F));
            pose.pushPose();
            pushed = true;
            pose.translate(cx, floorY - entry.previewYOffset() * scale, 180.0F);
            pose.scale(scale, scale, -scale);

            Quaternionf flipZ = new Quaternionf().rotateZ((float) Math.PI);
            Quaternionf pitchQ = new Quaternionf().rotateX((float) Math.toRadians(modelPitch));
            Quaternionf yawQ = new Quaternionf().rotateY((float) Math.toRadians(modelYaw));
            flipZ.mul(pitchQ).mul(yawQ);
            pose.mulPose(flipZ);

            Lighting.setupForEntityInInventory();
            dispatcher.overrideCameraOrientation(new Quaternionf(flipZ).conjugate());
            dispatcher.setRenderShadow(false);
            shadowDisabled = true;
            MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
            RenderSystem.runAsFancy(() -> dispatcher.render(entity, 0.0, 0.0, 0.0, 0.0F, 1.0F, pose, buffers, 0xF000F0));
            buffers.endBatch();
        } catch (Throwable ignored) {
            // Never crash UI or leave PoseStack / GL scissor / lighting unbalanced on any custom renderer edge case
        } finally {
            if (shadowDisabled) dispatcher.setRenderShadow(true);
            if (pushed) pose.popPose();
            Lighting.setupFor3DItems();
            g.disableScissor();
        }
    }

    private void renderNavalSchematic(GuiGraphics g, int x0, int y0, int x1, int y1, int cx, int floorY) {
        int midY = (y0 + y1) / 2;
        int availW = Math.max(40, (x1 - x0) - 16);
        int w = Math.min(180, availW);
        int sx = cx - w / 2;
        // CVN-78 Gerald R. Ford elevation blueprint
        g.fill(sx + 8, midY - 26, sx + w - 8, midY - 12, 0xFF4D6270);
        g.fill(sx, midY - 28, sx + w, midY - 24, 0xFF7B94A4);
        g.fill(sx + (int) (w * 0.72), midY - 46, sx + (int) (w * 0.84), midY - 28, 0xFF6B8494);
        g.hLine(sx + 4, sx + w - 4, midY - 26, 0xFFE8C868);
        String cvn = fitText(Component.translatable("screen.blacklight.bestiary.naval_cvn78").getString(), availW);
        g.drawCenteredString(font, cvn, cx, midY - 6, 0xFF9EE4F5);
        // DDG-79 Arleigh Burke destroyer elevation blueprint
        int dw = (int) (w * 0.68);
        int dx = cx - dw / 2;
        g.fill(dx + 8, midY + 24, dx + dw - 6, midY + 34, 0xFF435866);
        g.fill(dx + (int) (dw * 0.30), midY + 12, dx + (int) (dw * 0.62), midY + 24, 0xFF5D7686);
        g.vLine(dx + (int) (dw * 0.45), midY + 2, midY + 12, 0xFFA2C8D8);
        String ddg = fitText(Component.translatable("screen.blacklight.bestiary.naval_ddg79").getString(), availW);
        g.drawCenteredString(font, ddg, cx, midY + 40, 0xFF8BE2C4);
    }

    private Entity previewEntity(Entry entry) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        if (cacheLevel != mc.level) {
            previewCache.clear();
            cacheLevel = mc.level;
        }
        return previewCache.computeIfAbsent(entry.id(), id -> {
            ResourceLocation rl = entry.variantFlag() == BestiaryCatalog.VARIANT_MARINE
                    ? ResourceLocation.fromNamespaceAndPath("blacklight", "military_team_leader")
                    : ResourceLocation.tryParse(entry.entityId());
            if (rl == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) return null;
            Entity created = BuiltInRegistries.ENTITY_TYPE.get(rl).create(mc.level);
            if (created instanceof MilitarySoldier soldier) {
                if (entry.variantFlag() == BestiaryCatalog.VARIANT_ENGINEER) {
                    // Distinct militia/engineer utility uniform + compact tactical carbine visibly rendered by BlackwatchRenderer/BlackwatchModel
                    soldier.setCivicUniform(3);
                    soldier.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(
                            com.codex.blacklight.firearms.FirearmsRegistry.weapon(com.codex.blacklight.firearms.WeaponCatalog.CARBINE.id())));
                } else if (entry.variantFlag() == BestiaryCatalog.VARIANT_MEDIC) {
                    soldier.setCivicUniform(2);
                } else if (entry.variantFlag() == BestiaryCatalog.VARIANT_MARINE) {
                    // Marine: Team-Leader helmet stripe + radio pack + heavy SAW machine gun visibly distinct from Army Trooper!
                    soldier.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(
                            com.codex.blacklight.firearms.FirearmsRegistry.weapon(com.codex.blacklight.firearms.WeaponCatalog.MACHINE_GUN.id())));
                }
            }
            return created;
        });
    }

    private void renderDossierCard(GuiGraphics g, Entry e, int x0, int y0, int x1, int y1) {
        g.fill(x0, y0, x1, y1, 0xD80D141B);
        g.renderOutline(x0, y0, x1 - x0, y1 - y0, 0xAA354A56);
        int pad = 8;
        int w = Math.max(40, (x1 - x0) - pad * 2);

        // Fixed header banner
        g.fill(x0 + 2, y0 + 2, x1 - 2, y0 + 34, e.faction().headerBg);
        g.drawString(font, fitText(entryTitle(e), w), x0 + pad, y0 + 8, 0xFFFFFFFF, false);
        int kills = killsFor(e.entityId());
        String sub = Component.translatable(e.branchKey()).getString()
                + "  ·  " + Component.translatable("screen.blacklight.bestiary.kills", kills).getString();
        g.drawString(font, fitText(sub, w), x0 + pad, y0 + 19, e.faction().accentColor, false);

        // Always-visible tactical counter highlight pill right below header (no scroll needed!)
        String counterSummary = Component.translatable(e.counterKey()).getString();
        String counterTag = Component.translatable("screen.blacklight.bestiary.counter_pill", counterSummary).getString();
        g.fill(x0 + 4, y0 + 36, x1 - 4, y0 + 49, 0xCC112622);
        g.fill(x0 + 4, y0 + 36, x0 + 6, y0 + 49, 0xFF5CE8B0);
        g.drawString(font, fitText(counterTag, Math.max(24, w - 2)), x0 + 10, y0 + 39, 0xFFAEF8DC, false);

        // Scrollable dossier body (stat bars + armament + counter + lore — never clipped off at GUI scale 3!)
        int bodyTop = y0 + 53;
        int bodyBot = y1 - 6;
        int viewH = Math.max(20, bodyBot - bodyTop);
        int maxScroll = Math.max(0, lastDossierContentH - viewH);
        dossierScroll = Mth.clamp(dossierScroll, 0, maxScroll);

        g.enableScissor(x0 + 2, bodyTop, x1 - 2, bodyBot);
        try {
            int startY = bodyTop - dossierScroll;
            int cy = startY;
            cy = drawStatBar(g, x0 + pad, cy, w - 4, Component.translatable("screen.blacklight.bestiary.stat_hp").getString(),
                    formatNum(e.hp()), (float) Math.min(1.0, Math.log1p(e.hp()) / Math.log1p(1400.0)), 0xFF56DC92);
            cy = drawStatBar(g, x0 + pad, cy, w - 4, Component.translatable("screen.blacklight.bestiary.stat_armor").getString(),
                    formatNum(e.armor()), (float) Math.min(1.0, e.armor() / 30.0), 0xFF66B8F2);
            cy = drawStatBar(g, x0 + pad, cy, w - 4, Component.translatable("screen.blacklight.bestiary.stat_dmg").getString(),
                    formatNum(e.damage()), (float) Math.min(1.0, e.damage() / 64.0), 0xFFFF7A66);
            cy = drawStatBar(g, x0 + pad, cy, w - 4, Component.translatable("screen.blacklight.bestiary.stat_range").getString(),
                    formatNum(e.range()) + "m", (float) Math.min(1.0, e.range() / 160.0), 0xFFFFD06E);
            cy = drawStatBar(g, x0 + pad, cy, w - 4, Component.translatable("screen.blacklight.bestiary.stat_speed").getString(),
                    formatNum(e.speed()), (float) Math.min(1.0, e.speed() / 14.0), 0xFFB898F8);

            cy += 4;
            cy = drawSection(g, x0 + pad, cy, w - 4,
                    Component.translatable("screen.blacklight.bestiary.sec_armament").getString(),
                    Component.translatable(e.armamentKey()).getString(), 0xFFE8D08A);
            cy = drawSection(g, x0 + pad, cy, w - 4,
                    Component.translatable("screen.blacklight.bestiary.sec_counter").getString(),
                    Component.translatable(e.counterKey()).getString(), 0xFF8BE5C4);
            cy = drawSection(g, x0 + pad, cy, w - 4,
                    Component.translatable("screen.blacklight.bestiary.sec_lore").getString(),
                    Component.translatable(e.loreKey()).getString(), 0xFFD0DCE4);
            lastDossierContentH = cy - startY;
        } finally {
            g.disableScissor();
        }
        if (lastDossierContentH > viewH) {
            int thumbH = Math.max(14, viewH * viewH / lastDossierContentH);
            int thumbY = bodyTop + (viewH - thumbH) * dossierScroll / Math.max(1, lastDossierContentH - viewH);
            g.fill(x1 - 4, thumbY, x1 - 2, thumbY + thumbH, activeFaction.accentColor);
        }
    }

    private int drawStatBar(GuiGraphics g, int x, int y, int w, String label, String value, float ratio, int color) {
        g.drawString(font, fitText(label, Math.max(20, w - font.width(value) - 6)), x, y, 0xFFAABBC6, false);
        g.drawString(font, value, x + w - font.width(value), y, 0xFFFFFFFF, false);
        int barY = y + 9;
        g.fill(x, barY, x + w, barY + 4, 0xFF1A242D);
        int fill = Math.clamp(Math.round(w * Mth.clamp(ratio, 0.03F, 1.0F)), 2, w);
        g.fill(x, barY, x + fill, barY + 4, color);
        return y + 16;
    }

    private int drawSection(GuiGraphics g, int x, int y, int w, String heading, String body, int headColor) {
        g.drawString(font, heading, x, y, headColor, false);
        y += 10;
        List<FormattedCharSequence> lines = font.split(Component.literal(body), Math.max(30, w));
        for (var line : lines) {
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
                    dossierScroll = 0;
                    modelYaw = 212.0F;
                    modelPitch = -14.0F;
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
            modelPitch = Mth.clamp(modelPitch - (float) (y - lastDragY) * 0.75F, -55.0F, 35.0F);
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
        if (x >= detailLeft() && x <= width - 12) {
            int viewH = Math.max(20, (contentBottom() - 6) - (contentTop() + 53));
            dossierScroll = Mth.clamp(dossierScroll - (int) Math.round(vert * 22.0), 0, Math.max(0, lastDossierContentH - viewH));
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
        if (key == GLFW.GLFW_KEY_UP && selectedIndex > 0) { selectedIndex--; dossierScroll = 0; modelYaw = 212.0F; modelPitch = -14.0F; modelZoom = 1.0F; ensureVisible(); return true; }
        if (key == GLFW.GLFW_KEY_DOWN && selectedIndex + 1 < visibleEntries.size()) { selectedIndex++; dossierScroll = 0; modelYaw = 212.0F; modelPitch = -14.0F; modelZoom = 1.0F; ensureVisible(); return true; }
        if (key == GLFW.GLFW_KEY_1) { selectFaction(Faction.REGULAR_MILITARY); return true; }
        if (key == GLFW.GLFW_KEY_2) { selectFaction(Faction.BLACKWATCH); return true; }
        if (key == GLFW.GLFW_KEY_3) { selectFaction(Faction.INFECTED_SWARM); return true; }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) {}
}
