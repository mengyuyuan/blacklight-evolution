package com.codex.blacklight.client;

import com.codex.blacklight.client.BestiaryCatalog.Entry;
import com.codex.blacklight.client.BestiaryCatalog.Faction;
import com.codex.blacklight.client.BestiaryCatalog.SubFilter;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.network.BestiarySyncPayload;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;

/**
 * 3-Faction Interactive 3D Field Bestiary Encyclopedia (R14.2.2 Dual-Mode Codex Edition):
 * - Mode 1 (Grid Roster Wall): 4-column visual 3D unit cards with live model previews, faction tabs,
 *   dynamic sub-branch filters (Army/Marines/Vehicles/Air/Navy/Blackwatch/Swarm), and instant search.
 * - Mode 2 (50/50 Hero Inspection): Left 50% full-height 3D showcase (~70% fill) with 360-degree drag,
 *   wheel zoom, Idle/March pose toggle & prev/next cycling; Right 50% calm, zero-truncation technical dossier.
 * All buttons use custom flat tactical chrome (zero vanilla stone buttons).
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class FieldBestiaryScreen extends Screen {
    private static final int PAPER = 0xFFF2F6F8;
    private static final int MUTED = 0xFF94AAB6;
    private static final int CARD_BG = 0xE8101820;
    private static final int CARD_HOVER = 0xF2182532;
    private static final int STAGE_BG = 0xEB0A1016;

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

    private final Screen parent;
    private Faction activeFaction = Faction.REGULAR_MILITARY;
    private SubFilter activeSubFilter = SubFilter.ALL;
    private List<Entry> visibleEntries = List.of();
    private boolean inspecting = false;
    private int selectedIndex;
    private int gridScroll;
    private int gridExtent;
    private int dossierScroll;
    private int lastDossierContentH;
    private String searchQuery = "";

    private EditBox searchBox;
    private final Map<String, Entity> previewCache = new HashMap<>();
    private Object cacheLevel;

    private float modelYaw = 212.0F;
    private float modelPitch = -12.0F;
    private float modelZoom = 1.0F;
    private float hoverSpinYaw = 212.0F;
    private int hoveredCardIndex = -1;
    private boolean autoSpin = true;
    private boolean marchingPose = false;
    private TacticalFlatButton spinButton;
    private TacticalFlatButton poseButton;
    private double poseAccum;
    private int lastPoseTick;
    private long lastRenderNanos;
    private boolean draggingModel;
    private double lastDragX, lastDragY;

    public FieldBestiaryScreen() {
        this(Faction.REGULAR_MILITARY, null);
    }

    public FieldBestiaryScreen(Faction startFaction) {
        this(startFaction, null);
    }

    public FieldBestiaryScreen(Screen parent) {
        this(Faction.REGULAR_MILITARY, parent);
    }

    public FieldBestiaryScreen(Faction startFaction, Screen parent) {
        super(Component.translatable("screen.blacklight.bestiary.title"));
        this.activeFaction = startFaction == null ? Faction.REGULAR_MILITARY : startFaction;
        this.parent = parent;
    }

    public void selectFaction(Faction faction) {
        this.activeFaction = faction == null ? Faction.REGULAR_MILITARY : faction;
        this.activeSubFilter = SubFilter.ALL;
        this.selectedIndex = 0;
        this.gridScroll = 0;
        this.dossierScroll = 0;
        resetView();
        rebuildList();
        if (minecraft != null) rebuildWidgets();
    }

    public void selectSubFilter(SubFilter sub) {
        this.activeSubFilter = sub == null ? SubFilter.ALL : sub;
        this.selectedIndex = 0;
        this.gridScroll = 0;
        this.dossierScroll = 0;
        rebuildList();
        if (minecraft != null) rebuildWidgets();
    }

    public void setInspecting(boolean inspect) {
        this.inspecting = inspect && !visibleEntries.isEmpty();
        this.dossierScroll = 0;
        resetView();
        if (minecraft != null) rebuildWidgets();
    }

    public boolean isInspecting() {
        return inspecting;
    }

    public void selectEntryById(String entryId) {
        for (Faction f : Faction.values()) {
            var list = BestiaryCatalog.byFaction(f);
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).id().equals(entryId)) {
                    activeFaction = f;
                    activeSubFilter = SubFilter.ALL;
                    searchQuery = "";
                    if (searchBox != null) searchBox.setValue("");
                    rebuildList();
                    selectedIndex = i;
                    inspecting = true;
                    dossierScroll = 0;
                    resetView();
                    if (minecraft != null) rebuildWidgets();
                    return;
                }
            }
        }
    }

    private void resetView() {
        draggingModel = false;
        modelYaw = 212.0F;
        modelPitch = -12.0F;
        modelZoom = 1.0F;
    }

    private void inspectEntry(int index) {
        if (visibleEntries.isEmpty()) return;
        selectedIndex = Mth.clamp(index, 0, visibleEntries.size() - 1);
        inspecting = true;
        dossierScroll = 0;
        resetView();
        if (minecraft != null) rebuildWidgets();
    }

    private void cycleInspected(int step) {
        if (visibleEntries.isEmpty()) return;
        selectedIndex = Math.floorMod(selectedIndex + step, visibleEntries.size());
        dossierScroll = 0;
        resetView();
        if (minecraft != null) rebuildWidgets();
    }

    @Override
    protected void init() {
        rebuildList();
        if (inspecting && visibleEntries.isEmpty()) inspecting = false;
        if (inspecting) {
            initInspectionWidgets();
        } else {
            initGridWidgets();
        }
    }

    private void initGridWidgets() {
        int topY = 7;
        int doneW = width < 360 ? 38 : 48;
        int modeW = width < 380 ? 48 : 66;
        int tabCount = Faction.values().length;
        int tabGap = 3;
        int searchW = Math.min(104, Math.max(width < 360 ? 44 : 60, width / 7));
        int rightClusterW = searchW + modeW + doneW + 10;
        int tabsRoom = Math.max(100, width - 24 - rightClusterW - 6);
        int tabW = Math.min(104, Math.max(24, (tabsRoom - tabGap * (tabCount - 1)) / tabCount));
        int tabX = 12;

        for (int i = 0; i < tabCount; i++) {
            Faction f = Faction.values()[i];
            int count = BestiaryCatalog.byFaction(f).size();
            var btn = new TacticalFlatButton(
                    tabX + i * (tabW + tabGap), topY, tabW, 18,
                    Component.translatable("bestiary.blacklight.faction." + f.id, count),
                    f.accentColor, f.headerBg, b -> selectFaction(f));
            btn.setSelected(f == activeFaction);
            addRenderableWidget(btn);
        }

        int doneX = width - doneW - 12;
        int modeX = doneX - modeW - 4;
        int searchX = Math.max(tabX + tabCount * (tabW + tabGap) + 2, modeX - searchW - 4);
        int actualSearchW = Math.max(24, modeX - 4 - searchX);

        searchBox = new EditBox(font, searchX, topY + 1, actualSearchW, 16,
                Component.translatable("screen.blacklight.bestiary.search"));
        searchBox.setHint(Component.translatable("screen.blacklight.bestiary.search"));
        searchBox.setValue(searchQuery);
        searchBox.setResponder(text -> {
            if (text.equals(searchQuery)) return;
            searchQuery = text;
            selectedIndex = 0;
            gridScroll = 0;
            dossierScroll = 0;
            rebuildList();
        });
        addRenderableWidget(searchBox);

        var inspectBtn = new TacticalFlatButton(
                modeX, topY, modeW, 18,
                Component.translatable("screen.blacklight.bestiary.mode_inspect"),
                activeFaction.accentColor, activeFaction.headerBg,
                b -> setInspecting(true));
        inspectBtn.active = !visibleEntries.isEmpty();
        addRenderableWidget(inspectBtn);

        addRenderableWidget(new TacticalFlatButton(
                doneX, topY, doneW, 18,
                Component.translatable("gui.done"),
                0xFF9EB4C2, 0xFF1D2C36, b -> onClose()));

        // Second row: Dynamic Sub-Branch Filter Pills for the active faction
        List<SubFilter> subs = BestiaryCatalog.subFiltersFor(activeFaction);
        int subY = 35;
        int subX = 12;
        int maxPillW = Math.min(92, Math.max(40, (width - 24 - (subs.size() - 1) * 4) / Math.max(1, subs.size())));
        for (SubFilter sf : subs) {
            int subCount = BestiaryCatalog.filter(activeFaction, sf, "", this::entryTitle).size();
            Component label = Component.translatable("bestiary.blacklight.subfilter_count",
                    Component.translatable(sf.langKey()), subCount);
            int pillW = Math.min(maxPillW, Math.max(36, font.width(label) + 12));
            if (subX + pillW > width - 12) break;
            var btn = new TacticalFlatButton(
                    subX, subY, pillW, 16, label,
                    activeFaction.accentColor, activeFaction.headerBg,
                    b -> selectSubFilter(sf));
            btn.setSelected(sf == activeSubFilter);
            addRenderableWidget(btn);
            subX += pillW + 4;
        }
    }

    private void initInspectionWidgets() {
        searchBox = null;
        int topY = 7;
        int backW = width < 380 ? 64 : 84;
        addRenderableWidget(new TacticalFlatButton(
                12, topY, backW, 18,
                Component.translatable("screen.blacklight.bestiary.back_grid"),
                activeFaction.accentColor, activeFaction.headerBg,
                b -> setInspecting(false)));

        int doneW = width < 360 ? 38 : 48;
        int doneX = width - doneW - 12;
        addRenderableWidget(new TacticalFlatButton(
                doneX, topY, doneW, 18,
                Component.translatable("gui.done"),
                0xFF9EB4C2, 0xFF1D2C36, b -> onClose()));

        if (visibleEntries.size() > 1) {
            int nextX = doneX - 28;
            int prevX = nextX - 26;
            addRenderableWidget(new TacticalFlatButton(
                    prevX, topY, 22, 18, Component.literal("‹"),
                    activeFaction.accentColor, activeFaction.headerBg,
                    b -> cycleInspected(-1)));
            addRenderableWidget(new TacticalFlatButton(
                    nextX, topY, 22, 18, Component.literal("›"),
                    activeFaction.accentColor, activeFaction.headerBg,
                    b -> cycleInspected(1)));
        }

        // Bottom left-stage controls cleanly anchored inside the 50% Hero 3D studio
        Entry cur = currentEntry();
        boolean isBlueprint = cur != null && BestiaryCatalog.blueprintKindFor(cur.variantFlag()) != null;
        boolean hidePose = isBlueprint || (cur != null && BestiaryCatalog.civilianVehicleVariantFor(cur.variantFlag()) != null);
        int split = width / 2;
        int stageLeft = 12;
        int stageRight = split - 5;
        int stageW = Math.max(60, stageRight - stageLeft);
        int gap = 4;
        int btnCount = hidePose ? 2 : 3;
        int btnW = Math.min(82, Math.max(24, (stageW - 16 - gap * (btnCount - 1)) / btnCount));
        int totalBtnW = btnW * btnCount + gap * (btnCount - 1);
        int btnStartX = stageLeft + Math.max(4, (stageW - totalBtnW) / 2);
        int btnY = height - 30;

        spinButton = new TacticalFlatButton(
                btnStartX, btnY, btnW, 16,
                Component.translatable("screen.blacklight.bestiary.spin"),
                activeFaction.accentColor, activeFaction.headerBg,
                b -> {
                    autoSpin = !autoSpin;
                    if (spinButton != null) spinButton.setSelected(autoSpin);
                });
        spinButton.setSelected(autoSpin);
        addRenderableWidget(spinButton);

        if (!hidePose) {
            poseButton = new TacticalFlatButton(
                    btnStartX + btnW + gap, btnY, btnW, 16,
                    poseLabel(),
                    activeFaction.accentColor, activeFaction.headerBg,
                    b -> {
                        marchingPose = !marchingPose;
                        b.setMessage(poseLabel());
                        if (poseButton != null) poseButton.setSelected(marchingPose);
                    });
            poseButton.setSelected(marchingPose);
            addRenderableWidget(poseButton);
        } else {
            poseButton = null;
        }

        int resetX = hidePose ? (btnStartX + btnW + gap) : (btnStartX + (btnW + gap) * 2);
        addRenderableWidget(new TacticalFlatButton(
                resetX, btnY, btnW, 16,
                Component.translatable("screen.blacklight.bestiary.reset_view"),
                0xFF9EB4C2, 0xFF1D2C36,
                b -> resetView()));
    }

    @Override
    public void removed() {
        previewCache.clear();
        cacheLevel = null;
        super.removed();
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            minecraft.setScreen(parent);
        }
    }

    private Component poseLabel() {
        return Component.translatable(marchingPose
                ? "screen.blacklight.bestiary.pose_march"
                : "screen.blacklight.bestiary.pose_idle");
    }

    private void rebuildList() {
        visibleEntries = BestiaryCatalog.filter(activeFaction, activeSubFilter, searchQuery, this::entryTitle);
        if (selectedIndex >= visibleEntries.size()) selectedIndex = Math.max(0, visibleEntries.size() - 1);
        clampGridScroll();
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

    private int gridColumns() { return width >= 430 ? 4 : width >= 290 ? 3 : 2; }
    private int gridCardHeight() { return height >= 280 ? 112 : 92; }
    private int gridTop() { return 56; }
    private int gridBottom() { return height - 10; }
    private int gridGap() { return 6; }

    private int gridCardWidth() {
        int cols = gridColumns();
        return Math.max(60, (width - 24 - (cols - 1) * gridGap() - 6) / cols);
    }

    private void clampGridScroll() {
        int cols = gridColumns();
        int rows = (visibleEntries.size() + cols - 1) / cols;
        int ch = gridCardHeight();
        gridExtent = Math.max(0, rows * (ch + gridGap()) - gridGap());
        int viewH = Math.max(20, gridBottom() - gridTop());
        gridScroll = Mth.clamp(gridScroll, 0, Math.max(0, gridExtent - viewH));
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
        if (inspecting && autoSpin && !draggingModel) {
            modelYaw = Mth.wrapDegrees(modelYaw + (float) (30.0 * dt));
        }
        if (!inspecting && hoveredCardIndex >= 0) {
            hoverSpinYaw = Mth.wrapDegrees(hoverSpinYaw + (float) (48.0 * dt));
        } else {
            hoverSpinYaw = 212.0F;
        }
        poseAccum += dt;

        // Deep matte tactical studio backdrop
        g.fill(0, 0, width, height, 0xF2090E13);
        g.fill(0, 0, width, 31, 0xFF0E161E);
        g.hLine(0, width - 1, 31, activeFaction.accentColor);

        if (inspecting && currentEntry() != null) {
            renderInspectionView(g, currentEntry(), mouseX, mouseY);
        } else {
            renderGridView(g, mouseX, mouseY);
        }

        super.render(g, mouseX, mouseY, partial);
    }

    private void renderGridView(GuiGraphics g, int mouseX, int mouseY) {
        // Sub-filter strip background
        g.fill(0, 32, width, 53, 0xE60B1218);
        g.hLine(0, width - 1, 53, 0x88243642);

        String countHint = Component.translatable("screen.blacklight.bestiary.grid_hint", visibleEntries.size()).getString();
        int hintW = font.width(countHint);
        if (width >= 480) {
            g.drawString(font, countHint, width - 14 - hintW, 39, MUTED, false);
        }

        int top = gridTop(), bot = gridBottom();
        int cols = gridColumns();
        int cw = gridCardWidth();
        int ch = gridCardHeight();
        int gap = gridGap();
        clampGridScroll();

        hoveredCardIndex = -1;
        g.enableScissor(10, top, width - 10, bot);
        try {
            if (visibleEntries.isEmpty()) {
                g.drawCenteredString(font, Component.translatable("screen.blacklight.bestiary.empty_filter"),
                        width / 2, top + 36, MUTED);
            } else {
                for (int i = 0; i < visibleEntries.size(); i++) {
                    int col = i % cols;
                    int row = i / cols;
                    int cx0 = 12 + col * (cw + gap);
                    int cy0 = top + row * (ch + gap) - gridScroll;
                    int cx1 = cx0 + cw;
                    int cy1 = cy0 + ch;
                    if (cy1 <= top || cy0 >= bot) continue;

                    Entry e = visibleEntries.get(i);
                    boolean hover = mouseX >= cx0 && mouseX < cx1 && mouseY >= Math.max(top, cy0) && mouseY < Math.min(bot, cy1);
                    if (hover) hoveredCardIndex = i;
                    boolean selected = i == selectedIndex;

                    g.fill(cx0, cy0, cx1, cy1, hover ? CARD_HOVER : CARD_BG);
                    g.fill(cx0, cy0, cx1, cy0 + 2, hover || selected ? activeFaction.accentColor : activeFaction.headerBg);
                    g.renderOutline(cx0, cy0, cw, ch, hover ? activeFaction.accentColor : (selected ? 0xAA6A8C9C : 0x77293B47));

                    // Card Header: Name + Kill Medal Pip
                    int tier = BestiaryCatalog.medalTier(killsFor(e.entityId()));
                    int nameRoom = cw - (tier > 0 ? 18 : 10);
                    g.drawString(font, fitText(entryTitle(e), nameRoom), cx0 + 5, cy0 + 5, PAPER, false);
                    if (tier > 0) {
                        int mCol = tier == 3 ? 0xFFFFD85A : (tier == 2 ? 0xFFDCE6EE : 0xFFD28B56);
                        g.fill(cx1 - 10, cy0 + 6, cx1 - 5, cy0 + 11, mCol);
                    }
                    String branch = Component.translatable(e.branchKey()).getString();
                    g.drawString(font, fitText(branch, cw - 10), cx0 + 5, cy0 + 15, activeFaction.accentColor, false);

                    // Card Embedded 3D Preview Box (subtle vertical studio gradient so dark models pop cleanly!)
                    int ty0 = cy0 + 26;
                    int ty1 = cy1 - 21;
                    g.fillGradient(cx0 + 4, ty0, cx1 - 4, ty1, 0xE615202B, 0xE60D141C);
                    int floorY = ty0 + (int) ((ty1 - ty0) * 0.84F);
                    g.hLine(cx0 + 10, cx1 - 10, floorY, 0x664B6F7E);

                    int clipY0 = Math.max(top, ty0 + 1);
                    int clipY1 = Math.min(bot, ty1 - 1);
                    if (clipY1 - clipY0 >= 12) {
                        float yaw = hover ? hoverSpinYaw : 212.0F;
                        render3dSpecimen(g, e, cx0 + 5, clipY0, cx1 - 5, clipY1,
                                (cx0 + cx1) / 2, floorY - 2,
                                ty1 - ty0, cw - 10, yaw, -10.0F, 1.0F, false);
                    }

                    // Card Footer: Localized stats (zero raw English ARM/B abbreviations!) + Inspect cue
                    var bpKind = BestiaryCatalog.blueprintKindFor(e.variantFlag());
                    String statStr = bpKind != null
                            ? Component.translatable("screen.blacklight.bestiary.card_stat_bp",
                                    bpKind.widthX, bpKind.depthZ, bpKind.heightY,
                                    com.codex.blacklight.city.EngineerBlueprintCatalog.steps(bpKind).size()).getString()
                            : e.damage() > 0.05
                                    ? Component.translatable("screen.blacklight.bestiary.card_stat_atk",
                                            formatNum(e.hp()), formatNum(e.damage())).getString()
                                    : Component.translatable("screen.blacklight.bestiary.card_stat_arm",
                                            formatNum(e.hp()), formatNum(e.armor())).getString();
                    String cue = Component.translatable("screen.blacklight.bestiary.card_inspect").getString();
                    int cueW = font.width(cue);
                    g.drawString(font, fitText(statStr, Math.max(20, cw - cueW - 14)), cx0 + 5, cy1 - 14, MUTED, false);
                    g.drawString(font, cue, cx1 - cueW - 5, cy1 - 14, hover ? activeFaction.accentColor : 0xFF748B98, false);
                }
            }
        } finally {
            g.disableScissor();
        }

        // Scrollbar
        int viewH = Math.max(20, bot - top);
        if (gridExtent > viewH) {
            int thumbH = Math.max(18, viewH * viewH / gridExtent);
            int thumbY = top + (viewH - thumbH) * gridScroll / Math.max(1, gridExtent - viewH);
            g.fill(width - 7, top, width - 4, bot, 0x881A2630);
            g.fill(width - 7, thumbY, width - 4, thumbY + thumbH, activeFaction.accentColor);
        }
    }

    private void renderInspectionView(GuiGraphics g, Entry entry, int mouseX, int mouseY) {
        int backW = width < 380 ? 64 : 84;
        int doneW = width < 360 ? 38 : 48;
        int rightReserved = visibleEntries.size() > 1 ? (doneW + 68) : (doneW + 16);
        int titleX = 12 + backW + 10;
        String indexBadge = (selectedIndex + 1) + " / " + visibleEntries.size();
        int idxW = font.width(indexBadge);
        int titleRoom = Math.max(40, (width - rightReserved - idxW - 20) - titleX);

        g.fill(titleX - 4, 9, titleX - 2, 23, activeFaction.accentColor);
        g.drawString(font, fitText(entryTitle(entry), titleRoom), titleX + 2, 12, PAPER, false);
        g.drawString(font, indexBadge, width - rightReserved - idxW - 6, 12, MUTED, false);

        int split = width / 2;
        int top = 37, bot = height - 10;
        int s0 = 12, s1 = split - 5;
        int d0 = split + 5, d1 = width - 12;

        // Left 50%: Hero 3D Specimen Studio (subtle lit studio gradient for crisp contrast on dark units)
        g.fillGradient(s0, top, s1, bot, 0xEC141F2A, 0xEC0C131B);
        g.renderOutline(s0, top, s1 - s0, bot - top, activeFaction.accentColor);
        // Subtle corner tactical brackets
        int brk = 10;
        g.fill(s0, top, s0 + brk, top + 2, activeFaction.accentColor);
        g.fill(s0, top, s0 + 2, top + brk, activeFaction.accentColor);
        g.fill(s1 - brk, top, s1, top + 2, activeFaction.accentColor);
        g.fill(s1 - 2, top, s1, top + brk, activeFaction.accentColor);

        int stageW = Math.max(40, s1 - s0);
        int stageBodyTop = top + 18;
        int stageBodyBot = bot - 36;
        int stageH = Math.max(40, stageBodyBot - stageBodyTop);
        int stageMidX = (s0 + s1) / 2;
        int stageFloorY = stageBodyTop + (int) (stageH * 0.84F);

        // Pedestal disc & grid horizon
        g.fill(s0 + 14, stageFloorY, s1 - 14, stageFloorY + 2, 0x6640606C);
        int pedHalf = Math.min(54, Math.max(18, stageW / 4));
        g.fill(stageMidX - pedHalf, stageFloorY + 2, stageMidX + pedHalf, stageFloorY + 4,
                (activeFaction.accentColor & 0x00FFFFFF) | 0x66000000);

        String zoomStr = String.format(Locale.ROOT, "3D · %.0f%%", modelZoom * 100.0F);
        int zoomW = font.width(zoomStr);
        String badgeStr = fitText(Component.translatable("screen.blacklight.bestiary.appreciation_badge").getString(),
                Math.max(24, stageW - zoomW - 22));
        g.drawString(font, badgeStr, s0 + 8, top + 6, activeFaction.accentColor, false);
        g.drawString(font, zoomStr, s1 - zoomW - 8, top + 6, MUTED, false);

        render3dSpecimen(g, entry, s0 + 4, stageBodyTop, s1 - 4, stageBodyBot,
                stageMidX, stageFloorY - 4, stageH, stageW - 8, modelYaw, modelPitch, modelZoom, true);

        String dragHint = fitText(Component.translatable("screen.blacklight.bestiary.drag_hint").getString(), stageW - 14);
        g.drawCenteredString(font, dragHint, stageMidX, bot - 34, 0xFF8EA4B0);

        // Right 50%: Calm Structured Technical Dossier Card
        renderDossierCard(g, entry, d0, top, d1, bot);
    }

    private void render3dSpecimen(GuiGraphics g, Entry entry, int clipX0, int clipY0, int clipX1, int clipY1,
                                  int cx, int floorY, int boxH, int boxW,
                                  float yawDeg, float pitchDeg, float zoom, boolean heroMode) {
        if (clipX1 <= clipX0 || clipY1 <= clipY0) return;
        if (entry.variantFlag() == BestiaryCatalog.VARIANT_NAVAL_SCHEMATIC) {
            g.enableScissor(clipX0, clipY0, clipX1, clipY1);
            try {
                renderNavalSchematic(g, clipX0, clipY0, clipX1, clipY1, cx, boxH, boxW, heroMode);
            } finally {
                g.disableScissor();
            }
            return;
        }
        var bpKind = BestiaryCatalog.blueprintKindFor(entry.variantFlag());
        if (bpKind != null) {
            g.enableScissor(clipX0, clipY0, clipX1, clipY1);
            try {
                renderBlueprintVoxel3d(g, bpKind, clipX0, clipY0, clipX1, clipY1, cx,
                        (clipY0 + clipY1) / 2, boxH, boxW, yawDeg, pitchDeg, zoom, heroMode);
            } finally {
                g.disableScissor();
            }
            return;
        }
        g.enableScissor(clipX0, clipY0, clipX1, clipY1);
        var pose = g.pose();
        var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        boolean pushed = false;
        boolean shadowDisabled = false;
        try {
            Entity entity = previewEntity(entry);
            if (entity == null || dispatcher.getRenderer(entity) == null) return;
            boolean animate = heroMode && marchingPose;
            if (entity instanceof net.minecraft.world.entity.LivingEntity living) {
                if (animate) {
                    int curTick = (int) (poseAccum * 20.0);
                    living.tickCount = curTick;
                    int steps = Math.min(3, Math.max(0, curTick - lastPoseTick));
                    for (int s = 0; s < steps; s++) {
                        living.walkAnimation.update(0.82F, 0.35F);
                    }
                    lastPoseTick = curTick;
                } else {
                    living.walkAnimation.setSpeed(0.0F);
                    if (heroMode) lastPoseTick = (int) (poseAccum * 20.0);
                }
            } else if (animate) {
                entity.tickCount = (int) (poseAccum * 20.0);
            }
            // Calibrated hero (~70% fill) vs card thumbnail (~76% fill) scaling from BestiaryCatalog baseline
            float targetSpan = heroMode
                    ? Math.min(boxW * 0.68F, boxH * 0.72F)
                    : Math.min(boxW * 0.74F, boxH * 0.80F);
            float normDiv = heroMode ? 94.0F : 98.0F;
            float scale = entry.previewScale() * zoom * Mth.clamp(targetSpan / normDiv, 0.28F, 2.25F);

            pose.pushPose();
            pushed = true;
            pose.translate(cx, floorY - entry.previewYOffset() * scale, 180.0F);
            pose.scale(scale, scale, -scale);

            Quaternionf flipZ = new Quaternionf().rotateZ((float) Math.PI);
            Quaternionf pitchQ = new Quaternionf().rotateX((float) Math.toRadians(pitchDeg));
            Quaternionf yawQ = new Quaternionf().rotateY((float) Math.toRadians(yawDeg));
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
            // Never crash UI or leave PoseStack / GL scissor / lighting unbalanced
        } finally {
            if (shadowDisabled) dispatcher.setRenderShadow(true);
            if (pushed) pose.popPose();
            Lighting.setupFor3DItems();
            g.disableScissor();
        }
    }

    private void renderNavalSchematic(GuiGraphics g, int x0, int y0, int x1, int y1, int cx,
                                      int boxH, int boxW, boolean heroMode) {
        int midY = (y0 + y1) / 2;
        int availW = Math.max(36, boxW - 14);
        int w = heroMode ? Math.min(230, (int) (availW * 0.88F)) : Math.min(116, (int) (availW * 0.86F));
        int sx = cx - w / 2;
        if (!heroMode) {
            // Compact twin-hull silhouette inside grid card
            g.fill(sx + 4, midY - 11, sx + w - 4, midY - 4, 0xFF4D6270);
            g.fill(sx, midY - 12, sx + w, midY - 10, 0xFF7B94A4);
            g.fill(sx + (int) (w * 0.72), midY - 20, sx + (int) (w * 0.84), midY - 12, 0xFF6B8494);
            g.hLine(sx + 2, sx + w - 2, midY - 11, 0xFFE8C868);
            int dw = (int) (w * 0.68);
            int dx = cx - dw / 2;
            g.fill(dx + 4, midY + 8, dx + dw - 4, midY + 13, 0xFF435866);
            g.fill(dx + (int) (dw * 0.30), midY + 2, dx + (int) (dw * 0.62), midY + 8, 0xFF5D7686);
            g.vLine(dx + (int) (dw * 0.45), midY - 3, midY + 2, 0xFFA2C8D8);
            return;
        }
        // Full detailed CVN-78 + DDG-79 elevation blueprint in 50/50 Hero stage
        g.fill(sx + 8, midY - 34, sx + w - 8, midY - 18, 0xFF4D6270);
        g.fill(sx, midY - 36, sx + w, midY - 32, 0xFF7B94A4);
        g.fill(sx + (int) (w * 0.72), midY - 56, sx + (int) (w * 0.84), midY - 36, 0xFF6B8494);
        g.hLine(sx + 4, sx + w - 4, midY - 34, 0xFFE8C868);
        String cvn = fitText(Component.translatable("screen.blacklight.bestiary.naval_cvn78").getString(), availW);
        g.drawCenteredString(font, cvn, cx, midY - 12, 0xFF9EE4F5);

        int dw = (int) (w * 0.68);
        int dx = cx - dw / 2;
        g.fill(dx + 8, midY + 28, dx + dw - 6, midY + 40, 0xFF435866);
        g.fill(dx + (int) (dw * 0.30), midY + 14, dx + (int) (dw * 0.62), midY + 28, 0xFF5D7686);
        g.vLine(dx + (int) (dw * 0.45), midY + 4, midY + 14, 0xFFA2C8D8);
        String ddg = fitText(Component.translatable("screen.blacklight.bestiary.naval_ddg79").getString(), availW);
        g.drawCenteredString(font, ddg, cx, midY + 46, 0xFF8BE2C4);
    }

    private void renderBlueprintVoxel3d(GuiGraphics g, com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind kind,
                                        int x0, int y0, int x1, int y1, int cx, int cy,
                                        int boxH, int boxW, float yawDeg, float pitchDeg, float zoom, boolean heroMode) {
        var steps = com.codex.blacklight.city.EngineerBlueprintCatalog.steps(kind);
        if (steps.isEmpty()) return;
        float midX = (kind.widthX - 1) * 0.5F;
        float midY = (kind.heightY - 1) * 0.5F;
        float midZ = (kind.depthZ - 1) * 0.5F;
        float yawRad = (float) Math.toRadians(yawDeg + 35.0F);
        float pitchRad = (float) Math.toRadians(Mth.clamp(pitchDeg + 36.0F, 10.0F, 68.0F));
        float cosY = Mth.cos(yawRad), sinY = Mth.sin(yawRad);
        float cosP = Mth.cos(pitchRad), sinP = Mth.sin(pitchRad);

        float diag = (float) Math.sqrt(kind.widthX * kind.widthX + kind.depthZ * kind.depthZ + kind.heightY * kind.heightY * 0.6F);
        float fillFactor = heroMode ? 0.88F : 1.16F;
        float voxPx = Mth.clamp(Math.min(boxW * fillFactor, boxH * fillFactor) / Math.max(6.5F, diag) * zoom, 1.8F, heroMode ? 12.0F : 5.6F);
        int halfW = Math.max(1, Math.round(voxPx * 0.58F));
        int halfH = Math.max(1, Math.round(voxPx * 0.52F));

        int n = steps.size();
        float[] pxArr = new float[n];
        float[] pyArr = new float[n];
        float[] depthArr = new float[n];
        int[] colArr = new int[n];
        Integer[] order = new Integer[n];
        int centerY = heroMode ? cy - 4 : cy;

        for (int i = 0; i < n; i++) {
            var s = steps.get(i);
            float dx = s.offset().getX() - midX;
            float dy = s.offset().getY() - midY;
            float dz = s.offset().getZ() - midZ;
            float rx = dx * cosY - dz * sinY;
            float rz = dx * sinY + dz * cosY;
            float ry = dy * cosP - rz * sinP;
            float depth = dy * sinP + rz * cosP;
            pxArr[i] = cx + rx * voxPx;
            pyArr[i] = centerY - ry * voxPx;
            depthArr[i] = depth;
            colArr[i] = blueprintVoxelColor(s.blockTag());
            order[i] = i;
        }
        java.util.Arrays.sort(order, (a, b) -> Float.compare(depthArr[a], depthArr[b]));

        for (int k = 0; k < n; k++) {
            int i = order[k];
            int sx = Math.round(pxArr[i]);
            int sy = Math.round(pyArr[i]);
            if (sx + halfW < x0 || sx - halfW > x1 || sy + halfH < y0 || sy - halfH > y1) continue;
            int base = colArr[i];
            int topCol = shadeRgb(base, 1.18F);
            int sideCol = shadeRgb(base, 0.82F);
            int topSplit = Math.max(1, halfH / 2);
            g.fill(sx - halfW, sy - halfH, sx + halfW + 1, sy - halfH + topSplit + 1, topCol);
            g.fill(sx - halfW, sy - halfH + topSplit + 1, sx + halfW + 1, sy + halfH + 1, sideCol);
            if (halfW >= 3) {
                g.fill(sx + 1, sy - halfH + topSplit + 1, sx + halfW + 1, sy + halfH + 1, shadeRgb(base, 0.66F));
            }
        }
        if (heroMode) {
            String spec = Component.translatable("screen.blacklight.bestiary.blueprint_spec",
                    kind.widthX, kind.depthZ, kind.heightY, steps.size()).getString();
            int sw = font.width(spec) + 10;
            g.fill(x0 + 4, y1 - 15, x0 + 4 + sw, y1 - 2, 0xCC101A22);
            g.fill(x0 + 4, y1 - 15, x0 + 6, y1 - 2, activeFaction.accentColor);
            g.drawString(font, spec, x0 + 9, y1 - 12, 0xFFCCF0FF, false);
        }
    }

    private static int blueprintVoxelColor(String tag) {
        if (tag == null) return 0xFF7A868E;
        String t = tag.toLowerCase(Locale.ROOT);
        if (t.contains("red") || t.contains("crimson")) return 0xFFD83E46;
        if (t.contains("yellow") || t.contains("hazard") || t.contains("gold")) return 0xFFE6BE46;
        if (t.contains("light") || t.contains("lantern") || t.contains("lamp") || t.contains("glow") || t.contains("beacon")) return 0xFFFFEA92;
        if (t.contains("glass") || t.contains("pane")) return 0xFF72C4DC;
        if (t.contains("green") || t.contains("olive") || t.contains("wool") || t.contains("tent") || t.contains("canvas")) return 0xFF5D7A52;
        if (t.contains("sand") || t.contains("bag") || t.contains("planks") || t.contains("wood") || t.contains("oak") || t.contains("spruce")) return 0xFFB89E72;
        if (t.contains("white") || t.contains("quartz") || t.contains("iron") || t.contains("steel")) return 0xFFD0DCE2;
        if (t.contains("obsidian") || t.contains("black") || t.contains("blackwatch") || t.contains("deepslate")) return 0xFF3E4952;
        if (t.contains("wire") || t.contains("bar") || t.contains("fence") || t.contains("chain") || t.contains("ladder") || t.contains("cobweb")) return 0xFF94A4AE;
        return 0xFF828E96;
    }

    private static int shadeRgb(int argb, float factor) {
        int r = Mth.clamp(Math.round(((argb >> 16) & 0xFF) * factor), 0, 255);
        int gr = Mth.clamp(Math.round(((argb >> 8) & 0xFF) * factor), 0, 255);
        int b = Mth.clamp(Math.round((argb & 0xFF) * factor), 0, 255);
        return (argb & 0xFF000000) | (r << 16) | (gr << 8) | b;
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
                    soldier.setCivicUniform(3);
                    soldier.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(
                            com.codex.blacklight.firearms.FirearmsRegistry.weapon(com.codex.blacklight.firearms.WeaponCatalog.CARBINE.id())));
                } else if (entry.variantFlag() == BestiaryCatalog.VARIANT_MEDIC) {
                    soldier.setCivicUniform(2);
                } else if (entry.variantFlag() == BestiaryCatalog.VARIANT_MARINE) {
                    soldier.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(
                            com.codex.blacklight.firearms.FirearmsRegistry.weapon(com.codex.blacklight.firearms.WeaponCatalog.MACHINE_GUN.id())));
                } else if (entry.variantFlag() == BestiaryCatalog.VARIANT_POLICE) {
                    soldier.setCivicUniform(1);
                    soldier.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(
                            com.codex.blacklight.firearms.FirearmsRegistry.weapon(com.codex.blacklight.firearms.WeaponCatalog.CARBINE.id())));
                } else if (entry.variantFlag() == BestiaryCatalog.VARIANT_CONSTABULARY) {
                    soldier.setCivicUniform(2);
                    soldier.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(
                            com.codex.blacklight.firearms.FirearmsRegistry.weapon(com.codex.blacklight.firearms.WeaponCatalog.RIFLE.id())));
                } else if (entry.variantFlag() == BestiaryCatalog.VARIANT_MILITIA) {
                    soldier.setCivicUniform(3);
                    soldier.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(
                            com.codex.blacklight.firearms.FirearmsRegistry.weapon(com.codex.blacklight.firearms.WeaponCatalog.CARBINE.id())));
                }
            }
            if (created instanceof com.codex.blacklight.entity.BlacklightInfectedHost host) {
                var tag = new net.minecraft.nbt.CompoundTag();
                tag.putLong("BlacklightTissueAge", 72000L);
                var hData = new net.minecraft.nbt.CompoundTag();
                hData.putString("Type", "minecraft:zombie");
                hData.putString("Family", "ground");
                hData.putBoolean("Humanoid", true);
                hData.putBoolean("Quadruped", false);
                hData.putFloat("Width", 0.68F);
                hData.putFloat("Height", 2.02F);
                hData.putInt("FormVersion", 2);
                tag.put("BlacklightHost", hData);
                host.readAdditionalSaveData(tag);
            }
            if (created instanceof com.codex.blacklight.entity.CivilianVehicle civVeh) {
                var cv = BestiaryCatalog.civilianVehicleVariantFor(entry.variantFlag());
                if (cv != null) {
                    civVeh.configure(cv, cv.id, cv.emergency);
                }
            }
            return created;
        });
    }

    private void renderDossierCard(GuiGraphics g, Entry e, int x0, int y0, int x1, int y1) {
        g.fill(x0, y0, x1, y1, 0xE60D141B);
        g.renderOutline(x0, y0, x1 - x0, y1 - y0, 0xAA354A56);
        int pad = 10;
        int w = Math.max(40, (x1 - x0) - pad * 2);

        // Header Banner (category-aware subtitle for combat units vs civilian vehicles vs preset buildings)
        var bpKind = BestiaryCatalog.blueprintKindFor(e.variantFlag());
        var civVeh = BestiaryCatalog.civilianVehicleVariantFor(e.variantFlag());
        g.fill(x0 + 1, y0 + 1, x1 - 1, y0 + 36, e.faction().headerBg);
        g.fill(x0 + 1, y0 + 1, x0 + 4, y0 + 36, e.faction().accentColor);
        g.drawString(font, fitText(entryTitle(e), w), x0 + pad, y0 + 7, 0xFFFFFFFF, false);
        String sub;
        if (bpKind != null) {
            sub = Component.translatable(e.branchKey()).getString()
                    + "  ·  " + Component.translatable("screen.blacklight.bestiary.blueprint_spec",
                            bpKind.widthX, bpKind.depthZ, bpKind.heightY,
                            com.codex.blacklight.city.EngineerBlueprintCatalog.steps(bpKind).size()).getString();
        } else if (civVeh != null) {
            sub = Component.translatable(e.branchKey()).getString()
                    + "  ·  " + Component.translatable("screen.blacklight.bestiary.veh_seats", civVeh.seats).getString();
        } else {
            int kills = killsFor(e.entityId());
            int tier = BestiaryCatalog.medalTier(kills);
            String medalKey = switch (tier) {
                case 3 -> "screen.blacklight.bestiary.medal_gold";
                case 2 -> "screen.blacklight.bestiary.medal_silver";
                case 1 -> "screen.blacklight.bestiary.medal_bronze";
                default -> "screen.blacklight.bestiary.medal_none";
            };
            sub = Component.translatable(e.branchKey()).getString()
                    + "  ·  " + Component.translatable("screen.blacklight.bestiary.kills", kills).getString()
                    + "  ·  " + Component.translatable(medalKey).getString();
        }
        g.drawString(font, fitText(sub, w), x0 + pad, y0 + 21, e.faction().accentColor, false);

        // Multi-line Zero-Truncation CJK-Aware Highlight Box (no premature ASCII-space breaks!)
        String counterSummary = Component.translatable(e.counterKey()).getString();
        String pillKey = bpKind != null ? "screen.blacklight.bestiary.fort_pill" : "screen.blacklight.bestiary.counter_pill";
        String counterFull = Component.translatable(pillKey, counterSummary).getString();
        List<String> counterLines = wrapCjkAware(counterFull, Math.max(40, w - 8));
        int counterBoxTop = y0 + 40;
        int counterBoxH = Math.max(15, counterLines.size() * 10 + 6);
        g.fill(x0 + 6, counterBoxTop, x1 - 6, counterBoxTop + counterBoxH, 0xCC102521);
        g.fill(x0 + 6, counterBoxTop, x0 + 8, counterBoxTop + counterBoxH, 0xFF5CE8B0);
        int cyLine = counterBoxTop + 3;
        for (String line : counterLines) {
            g.drawString(font, line, x0 + 12, cyLine, 0xFFAEF8DC, false);
            cyLine += 10;
        }

        // Scrollable dossier body (5 metrics + Armament/Structure + Lore)
        int bodyTop = counterBoxTop + counterBoxH + 6;
        int bodyBot = y1 - 8;
        int viewH = Math.max(20, bodyBot - bodyTop);
        int maxScroll = Math.max(0, lastDossierContentH - viewH);
        dossierScroll = Mth.clamp(dossierScroll, 0, maxScroll);

        g.enableScissor(x0 + 2, bodyTop, x1 - 2, bodyBot);
        try {
            int startY = bodyTop - dossierScroll;
            int cy = startY;
            cy = drawStatBar(g, x0 + pad, cy, w - 4,
                    Component.translatable(bpKind != null ? "screen.blacklight.bestiary.stat_struct_hp" : "screen.blacklight.bestiary.stat_hp").getString(),
                    formatNum(e.hp()), e.hp(), (float) Math.min(1.0, Math.log1p(e.hp()) / Math.log1p(1400.0)), 0xFF56DC92);
            cy = drawStatBar(g, x0 + pad, cy, w - 4,
                    Component.translatable(bpKind != null ? "screen.blacklight.bestiary.stat_struct_arm" : "screen.blacklight.bestiary.stat_armor").getString(),
                    formatNum(e.armor()), e.armor(), (float) Math.min(1.0, e.armor() / 30.0), 0xFF66B8F2);
            cy = drawStatBar(g, x0 + pad, cy, w - 4,
                    Component.translatable(bpKind != null ? "screen.blacklight.bestiary.stat_struct_dmg" : "screen.blacklight.bestiary.stat_dmg").getString(),
                    formatNum(e.damage()), e.damage(), (float) Math.min(1.0, e.damage() / 64.0), 0xFFFF7A66);
            cy = drawStatBar(g, x0 + pad, cy, w - 4,
                    Component.translatable(bpKind != null ? "screen.blacklight.bestiary.stat_struct_rad" : "screen.blacklight.bestiary.stat_range").getString(),
                    formatNum(e.range()) + "m", e.range(), (float) Math.min(1.0, e.range() / 160.0), 0xFFFFD06E);
            if (bpKind == null) {
                cy = drawStatBar(g, x0 + pad, cy, w - 4, Component.translatable("screen.blacklight.bestiary.stat_speed").getString(),
                        formatNum(e.speed()), e.speed(), (float) Math.min(1.0, e.speed() / 14.0), 0xFFB898F8);
            }

            var temper = BestiaryCatalog.temperRangeFor(e);
            if (temper != null) {
                cy += 2;
                cy = drawTemperRangeBlock(g, x0 + pad, cy, w - 4, temper);
            }

            cy += 6;
            String armHeadingKey = bpKind != null
                    ? "screen.blacklight.bestiary.sec_fort_arch"
                    : civVeh != null ? "screen.blacklight.bestiary.sec_veh_spec" : "screen.blacklight.bestiary.sec_armament";
            cy = drawSection(g, x0 + pad, cy, w - 4,
                    Component.translatable(armHeadingKey).getString(),
                    Component.translatable(e.armamentKey()).getString(), 0xFFE8D08A);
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
            g.fill(x1 - 5, bodyTop, x1 - 3, bodyBot, 0x661A2630);
            g.fill(x1 - 5, thumbY, x1 - 3, thumbY + thumbH, activeFaction.accentColor);
        }
    }

    private int drawStatBar(GuiGraphics g, int x, int y, int w, String label, String value, double rawValue, float ratio, int color) {
        g.drawString(font, fitText(label, Math.max(20, w - font.width(value) - 6)), x, y, 0xFFAABBC6, false);
        g.drawString(font, value, x + w - font.width(value), y, 0xFFFFFFFF, false);
        int barY = y + 10;
        g.fill(x, barY, x + w, barY + 4, 0xFF1A242D);
        if (rawValue > 0.001) {
            int fill = Math.clamp(Math.round(w * Mth.clamp(ratio, 0.03F, 1.0F)), 2, w);
            g.fill(x, barY, x + fill, barY + 4, color);
        }
        return y + 18;
    }

    private int drawTemperRangeBlock(GuiGraphics g, int x, int y, int w, BestiaryCatalog.TemperRange t) {
        int boxStart = y;
        String heading = Component.translatable("screen.blacklight.bestiary.temper_heading").getString();
        String note = Component.translatable("screen.blacklight.bestiary.temper_note", t.minShake(), t.maxShake()).getString();
        List<String> noteLines = wrapCjkAware(note, Math.max(36, w - 10));
        int boxH = 14 + 17 + 17 + noteLines.size() * 10 + 6;
        g.fill(x, boxStart, x + w, boxStart + boxH, 0xCC101E26);
        g.fill(x, boxStart, x + 2, boxStart + boxH, 0xFF66D8C8);
        int ix = x + 6, iw = Math.max(28, w - 10);
        int cy = boxStart + 4;
        g.drawString(font, fitText(heading, iw), ix, cy, 0xFF8BE8DC, false);
        cy += 11;
        cy = drawRangeBar(g, ix, cy, iw,
                Component.translatable("screen.blacklight.bestiary.temper_training").getString(),
                t.minTrain() + "–" + t.maxTrain(), t.minTrain() / 100.0F, t.maxTrain() / 100.0F, 0xFF6CC8F2);
        cy = drawRangeBar(g, ix, cy, iw,
                Component.translatable("screen.blacklight.bestiary.temper_composure").getString(),
                t.minComp() + "–" + t.maxComp(), t.minComp() / 100.0F, t.maxComp() / 100.0F, 0xFF5CE8B0);
        for (String line : noteLines) {
            g.drawString(font, line, ix, cy, 0xFFAEC4CE, false);
            cy += 10;
        }
        return boxStart + boxH + 4;
    }

    private int drawRangeBar(GuiGraphics g, int x, int y, int w, String label, String rangeText, float lo, float hi, int color) {
        g.drawString(font, fitText(label, Math.max(20, w - font.width(rangeText) - 6)), x, y, 0xFFAABBC6, false);
        g.drawString(font, rangeText, x + w - font.width(rangeText), y, 0xFFFFFFFF, false);
        int barY = y + 10;
        g.fill(x, barY, x + w, barY + 4, 0xFF1A242D);
        int x0 = Math.clamp(Math.round(w * lo), 0, w - 2);
        int x1 = Math.clamp(Math.round(w * hi), x0 + 2, w);
        g.fill(x + x0, barY, x + x1, barY + 4, color);
        return y + 17;
    }

    private int drawSection(GuiGraphics g, int x, int y, int w, String heading, String body, int headColor) {
        g.drawString(font, heading, x, y, headColor, false);
        y += 11;
        for (String line : wrapCjkAware(body, Math.max(36, w))) {
            g.drawString(font, line, x, y, 0xFFD4E0E8, false);
            y += 11;
        }
        return y + 6;
    }

    /**
     * CJK-aware line wrapper avoiding Minecraft StringSplitter's premature break after ASCII spaces
     * before long CJK runs, while keeping short ASCII words unbroken and preventing orphan closing punctuation.
     */
    private List<String> wrapCjkAware(String text, int maxW) {
        List<String> lines = new java.util.ArrayList<>();
        if (text == null || text.isEmpty()) return lines;
        StringBuilder cur = new StringBuilder();
        int n = text.length();
        int i = 0;
        while (i < n) {
            char ch = text.charAt(i);
            if (ch == '\n') {
                lines.add(cur.toString().stripTrailing());
                cur.setLength(0);
                i++;
                continue;
            }
            // Group contiguous ASCII alphanumeric/unit tokens (e.g. "155mm", "CVN-78", "65%", "17×13×8") so they don't split mid-token
            int end = i + 1;
            if (isAsciiTokenChar(ch)) {
                while (end < n && isAsciiTokenChar(text.charAt(end))) end++;
            }
            String token = text.substring(i, end);
            if (cur.isEmpty() && token.equals(" ")) {
                i = end;
                continue;
            }
            if (font.width(cur + token) <= maxW) {
                cur.append(token);
                i = end;
                continue;
            }
            // Prevent orphan closing punctuation alone on next line: pull 1 char from previous line if needed
            if (token.length() == 1 && isNoLineStartPunct(ch) && cur.length() > 1) {
                if (font.width(cur + token) <= maxW + 6) {
                    cur.append(token);
                    i = end;
                    continue;
                }
                char moved = cur.charAt(cur.length() - 1);
                cur.setLength(cur.length() - 1);
                lines.add(cur.toString().stripTrailing());
                cur.setLength(0);
                cur.append(moved).append(token);
                i = end;
                continue;
            }
            if (!cur.isEmpty()) {
                lines.add(cur.toString().stripTrailing());
                cur.setLength(0);
                if (token.equals(" ")) {
                    i = end;
                    continue;
                }
            }
            // Token itself wider than maxW: split character-by-character
            if (font.width(token) > maxW) {
                for (int k = 0; k < token.length(); k++) {
                    String s = String.valueOf(token.charAt(k));
                    if (!cur.isEmpty() && font.width(cur + s) > maxW) {
                        lines.add(cur.toString());
                        cur.setLength(0);
                    }
                    cur.append(s);
                }
            } else {
                cur.append(token);
            }
            i = end;
        }
        if (!cur.isEmpty()) {
            lines.add(cur.toString().stripTrailing());
        }
        return lines;
    }

    private static boolean isAsciiTokenChar(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '-' || c == '.' || c == '%' || c == '/' || c == '×' || c == '+';
    }

    private static boolean isNoLineStartPunct(char c) {
        return c == '。' || c == '，' || c == '、' || c == '；' || c == '：' || c == '！' || c == '？'
                || c == '）' || c == '】' || c == '》' || c == '”' || c == ')' || c == ']' || c == ',' || c == '.';
    }

    private static String formatNum(double v) {
        return Math.abs(v - Math.rint(v)) < 0.05
                ? Integer.toString((int) Math.rint(v))
                : String.format(Locale.ROOT, "%.1f", v);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;

        if (!inspecting) {
            int top = gridTop(), bot = gridBottom();
            if (y >= top && y <= bot && x >= 12 && x <= width - 12) {
                int cols = gridColumns();
                int cw = gridCardWidth();
                int ch = gridCardHeight();
                int gap = gridGap();
                int col = (int) ((x - 12) / (cw + gap));
                int relX = (int) ((x - 12) - col * (cw + gap));
                int logicalY = (int) (y - top) + gridScroll;
                int row = logicalY / (ch + gap);
                int relY = logicalY - row * (ch + gap);
                int idx = row * cols + col;
                if (col >= 0 && col < cols && relX >= 0 && relX < cw && relY >= 0 && relY < ch
                        && idx >= 0 && idx < visibleEntries.size()) {
                    inspectEntry(idx);
                    return true;
                }
            }
            return false;
        }

        // Hero Inspection mode: drag inside left 50% stage
        int split = width / 2;
        if (x >= 12 && x <= split - 5 && y >= 37 && y <= height - 34) {
            draggingModel = true;
            autoSpin = false;
            if (spinButton != null) spinButton.setSelected(false);
            lastDragX = x;
            lastDragY = y;
            return true;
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
        if (inspecting && draggingModel && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            modelYaw = Mth.wrapDegrees(modelYaw + (float) (x - lastDragX) * 1.35F);
            modelPitch = Mth.clamp(modelPitch - (float) (y - lastDragY) * 0.70F, -55.0F, 35.0F);
            lastDragX = x;
            lastDragY = y;
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horiz, double vert) {
        if (!inspecting) {
            int viewH = Math.max(20, gridBottom() - gridTop());
            gridScroll = Mth.clamp(gridScroll - (int) Math.round(vert * 36.0), 0, Math.max(0, gridExtent - viewH));
            return true;
        }
        int split = width / 2;
        if (x >= 12 && x <= split - 5) {
            modelZoom = Mth.clamp(modelZoom + (float) vert * 0.14F, 0.55F, 2.0F);
            return true;
        }
        if (x >= split + 5 && x <= width - 12) {
            int viewH = Math.max(20, (height - 18) - 105);
            dossierScroll = Mth.clamp(dossierScroll - (int) Math.round(vert * 24.0), 0, Math.max(0, lastDossierContentH - viewH));
            return true;
        }
        return super.mouseScrolled(x, y, horiz, vert);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (searchBox != null && searchBox.isFocused()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                searchBox.setFocused(false);
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (inspecting) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                setInspecting(false);
                return true;
            }
            if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_UP) {
                cycleInspected(-1);
                return true;
            }
            if (key == GLFW.GLFW_KEY_RIGHT || key == GLFW.GLFW_KEY_DOWN) {
                cycleInspected(1);
                return true;
            }
            if (key == GLFW.GLFW_KEY_Q || key == GLFW.GLFW_KEY_E) {
                autoSpin = false;
                if (spinButton != null) spinButton.setSelected(false);
                modelYaw = Mth.wrapDegrees(modelYaw + (key == GLFW.GLFW_KEY_Q ? -20.0F : 20.0F));
                return true;
            }
            if (key == GLFW.GLFW_KEY_R) {
                resetView();
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (key == GLFW.GLFW_KEY_1) { selectFaction(Faction.REGULAR_MILITARY); return true; }
        if (key == GLFW.GLFW_KEY_2) { selectFaction(Faction.BLACKWATCH); return true; }
        if (key == GLFW.GLFW_KEY_3) { selectFaction(Faction.INFECTED_SWARM); return true; }
        if (key == GLFW.GLFW_KEY_4) { selectFaction(Faction.CIVILIAN_AND_WORKS); return true; }
        if (key == GLFW.GLFW_KEY_PAGE_DOWN) {
            gridScroll += 96;
            clampGridScroll();
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP) {
            gridScroll -= 96;
            clampGridScroll();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) {}

    /** Flat tactical button matching Blacklight dark-slate UI — zero vanilla stone textures. */
    private static final class TacticalFlatButton extends Button {
        private final int accent;
        private final int selectedBg;
        private boolean selected;

        TacticalFlatButton(int x, int y, int w, int h, Component message, int accent, int selectedBg, OnPress onPress) {
            super(x, y, w, h, message, onPress, DEFAULT_NARRATION);
            this.accent = accent;
            this.selectedBg = selectedBg;
        }

        void setSelected(boolean selected) {
            this.selected = selected;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hover = active && isHovered();
            int bg = !active ? 0xCC11171D
                    : selected ? selectedBg
                    : hover ? 0xF21E2D3A
                    : 0xE6131C24;
            int border = !active ? 0x662C3B44
                    : (selected || hover || isFocused()) ? accent
                    : 0x88384D5B;
            g.fill(x, y, x + w, y + h, bg);
            g.renderOutline(x, y, w, h, border);
            if (selected) {
                g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, accent);
            }
            var font = Minecraft.getInstance().font;
            String raw = getMessage().getString();
            int avail = Math.max(8, w - 8);
            String shown = font.width(raw) <= avail ? raw
                    : font.plainSubstrByWidth(raw, Math.max(4, avail - font.width("…"))) + "…";
            int textCol = !active ? 0xFF6B7D88 : (selected || hover ? 0xFFFFFFFF : 0xFFD2E0E8);
            g.drawCenteredString(font, shown, x + w / 2, y + (h - font.lineHeight) / 2 + 1, textCol);
        }
    }
}
