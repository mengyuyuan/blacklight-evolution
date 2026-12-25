package com.codex.blacklight.client.screen;

import com.codex.blacklight.client.SkillArt;

import com.codex.blacklight.client.MenuSkin;
import com.codex.blacklight.client.MenuMotion;

import com.codex.blacklight.disguise.MorphLoadout;
import com.codex.blacklight.apex.ApexMorphLimits;
import com.codex.blacklight.client.ApexClientState;
import com.codex.blacklight.client.BlacklightUi;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;

/**
 * Blacklight Morph Library & Skill Keybind Editor:
 * displays absorbed creatures in a 4-column showcase grid with rich hover tooltips
 * and a click-to-open action modal for morphing, skill keybinding, favoriting, and removal.
 */
public final class DisguiseLibraryScreen extends Screen {
    public static final int GRID_COLS = 4;
    private static final int GRID_GAP = 8;

    public enum FilterMode {
        ALL("screen.blacklight.library_filter.all"),
        FAVORITES("screen.blacklight.library_filter.favorites"),
        FLIER("screen.blacklight.library_filter.flier"),
        AQUATIC("screen.blacklight.library_filter.aquatic"),
        BOSS("screen.blacklight.library_filter.boss");

        public final String langKey;

        FilterMode(String langKey) {
            this.langKey = langKey;
        }
    }

    public enum SortMode {
        RECENT("screen.blacklight.library_sort.recent"),
        FAVORITES_FIRST("screen.blacklight.library_sort.favorites_first"),
        HP_DESC("screen.blacklight.library_sort.hp_desc"),
        ATK_DESC("screen.blacklight.library_sort.atk_desc");

        public final String langKey;

        SortMode(String langKey) {
            this.langKey = langKey;
        }
    }

    public record IndexedEntry(int libraryIndex, DisguiseIdentity identity) {}

    private record PreviewKey(String type, String family, CompoundTag appearance, boolean nativeInfected) {
        static PreviewKey of(DisguiseIdentity id) {
            return new PreviewKey(id.type(), id.family(), id.appearance().copy(), id.profile().stats().nativeInfected());
        }
    }

    private final Screen parent;
    private final Map<PreviewKey, Mob> previewCache = new LinkedHashMap<>(32, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<PreviewKey, Mob> eldest) {
            return size() > 32;
        }
    };
    private Object previewLevel;
    private DisguiseLibrary library = DisguiseLibrary.EMPTY;
    private List<IndexedEntry> visibleEntries = List.of();
    private DisguiseIdentity modalTarget = DisguiseIdentity.EMPTY;
    private int organCycleSlot = -1;
    private String searchQuery = "";
    private FilterMode filterMode = FilterMode.ALL;
    private SortMode sortMode = SortMode.RECENT;
    private EditBox searchBox;
    private Button prevButton, nextButton;
    private int page, selected = -1;
    private final MenuMotion cards = new MenuMotion();
    private final MenuMotion modal = new MenuMotion();
    private final MenuMotion pages = new MenuMotion();
    private boolean actionModalOpen;
    private int gridLeft, gridTop, gridRight, gridBottom, visibleRows, gridCols = GRID_COLS, pageSize, cellW, cellH;
    private int modalLeft, modalTop, modalW, modalH;
    private int capturingSkillIndex = -1;
    private int modalSkillScroll = 0;

    public DisguiseLibraryScreen(Screen parent) {
        super(Component.translatable("screen.blacklight.identity_library"));
        this.parent = parent;
    }

    public static int gridRowsForHeight(int screenHeight) {
        int availH = Math.max(64, screenHeight - 52 - 42);
        return Math.max(1, Math.min(4, (availH + GRID_GAP) / (68 + GRID_GAP)));
    }

    static int gridColumnsForWidth(int screenWidth) {
        // Reserve space for a portrait and three labels. Card clicks use this same grid.
        return Math.max(1, Math.min(GRID_COLS,(screenWidth - 32 + GRID_GAP) / (90 + GRID_GAP)));
    }

    public static int pageCapacity(int screenHeight) {
        return GRID_COLS * gridRowsForHeight(screenHeight);
    }

    public static List<IndexedEntry> filterAndSort(
            List<DisguiseIdentity> identities, String query, FilterMode filter, SortMode sort) {
        return filterAndSort(identities, query, filter, sort,
                id -> id != null ? id.displayName().getString() : "");
    }

    public static List<IndexedEntry> filterAndSort(
            List<DisguiseIdentity> identities,
            String query,
            FilterMode filter,
            SortMode sort,
            Function<DisguiseIdentity, String> nameResolver) {
        if (identities == null || identities.isEmpty()) return List.of();
        FilterMode effectiveFilter = filter != null ? filter : FilterMode.ALL;
        SortMode effectiveSort = sort != null ? sort : SortMode.RECENT;
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<IndexedEntry> out = new ArrayList<>(identities.size());
        for (int i = 0; i < identities.size(); i++) {
            DisguiseIdentity id = identities.get(i);
            if (id == null || id.type().isBlank() || !matchesFilter(id, effectiveFilter)) continue;
            if (!q.isEmpty() && !matchesQuery(id, q, nameResolver)) continue;
            out.add(new IndexedEntry(i, id));
        }
        if (effectiveSort != SortMode.RECENT && out.size() > 1) {
            Comparator<IndexedEntry> cmp = switch (effectiveSort) {
                case FAVORITES_FIRST -> Comparator.<IndexedEntry, Boolean>comparing(
                        e -> e.identity().profile().favorite(), Comparator.reverseOrder());
                case HP_DESC -> Comparator.<IndexedEntry>comparingDouble(
                        e -> -e.identity().profile().stats().maxHealth());
                case ATK_DESC -> Comparator.<IndexedEntry>comparingDouble(
                        e -> -e.identity().profile().stats().attackDamage());
                case RECENT -> Comparator.comparingInt(IndexedEntry::libraryIndex);
            };
            out.sort(cmp.thenComparingInt(IndexedEntry::libraryIndex));
        }
        return List.copyOf(out);
    }

    private static String effectiveTypeId(DisguiseIdentity id) {
        if ("blacklight:infected_host".equals(id.type()) && id.appearance().contains("BlacklightHost", 10)) {
            String hostType = id.appearance().getCompound("BlacklightHost").getString("Type");
            if (!hostType.isBlank()) {
                return MorphMovementProfile.normalizeTypeId(hostType);
            }
        }
        return MorphMovementProfile.normalizeTypeId(id.type());
    }

    private static boolean isKnownBossType(String normalizedType) {
        return switch (normalizedType) {
            case "minecraft:ender_dragon", "minecraft:wither", "minecraft:warden", "minecraft:elder_guardian",
                 "blacklight:goliath", "blacklight:elizabeth_greene", "blacklight:greene_spider",
                 "blacklight:greene_goddess", "blacklight:leader_hunter",
                 "blacklight:alex_mercer", "blacklight:roland", "blacklight:archer",
                 "blacklight:galloway", "blacklight:koenig", "blacklight:captain_cross",
                 "blacklight:blacklight_hive" -> true;
            default -> false;
        };
    }

    private static boolean isBossIdentity(DisguiseIdentity id, String effType) {
        if (isKnownBossType(effType)) {
            return true;
        }
        if ("blacklight:infected_host".equals(id.type())) {
            return id.appearance().contains("BlacklightHost", 10)
                    && id.appearance().getCompound("BlacklightHost").getBoolean("Colossal");
        }
        if (effType.startsWith("minecraft:") || effType.startsWith("blacklight:")) {
            return false;
        }
        return MorphBodyManager.isColossalFlier(effType, id.profile().stats())
                || id.profile().stats().maxHealth() >= 300.0F;
    }

    private static boolean matchesFilter(DisguiseIdentity id, FilterMode filter) {
        String effType = effectiveTypeId(id);
        return switch (filter) {
            case ALL -> true;
            case FAVORITES -> id.profile().favorite();
            case FLIER -> MorphMovementProfile.isFullFlier(effType)
                    || "blacklight:flyer".equals(effType)
                    || "blacklight:recon_uav".equals(effType)
                    || MorphBodyManager.isColossalFlier(effType, id.profile().stats())
                    || id.profile().stats().flyingSpeed() > 0.05F;
            case AQUATIC -> MorphMovementProfile.isAquaticType(effType)
                    || id.activeSkills().stream().anyMatch(s ->
                            MorphSkillExtractor.classifyFamily(s) == MorphSkillExtractor.SkillFamily.SWIM
                                    || "preset:dolphin_dash".equals(s.skillId())
                                    || "preset:guardian_beam".equals(s.skillId())
                                    || "preset:squid_ink".equals(s.skillId()));
            case BOSS -> isBossIdentity(id, effType);
        };
    }

    private static boolean matchesQuery(DisguiseIdentity id, String q, Function<DisguiseIdentity, String> nameResolver) {
        if (id.type().toLowerCase(Locale.ROOT).contains(q)
                || id.family().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        if (id.appearance().contains("BlacklightHost", 10)
                && id.appearance().getCompound("BlacklightHost").getString("Type").toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        String resolved = nameResolver != null ? nameResolver.apply(id) : "";
        return resolved != null && resolved.toLowerCase(Locale.ROOT).contains(q);
    }

    private void refreshVisibleEntries() {
        visibleEntries = filterAndSort(library.identities(), searchQuery, filterMode, sortMode);
        int maxPage = visibleEntries.isEmpty() ? 0 : (visibleEntries.size() - 1) / Math.max(1, pageSize);
        page = Math.max(0, Math.min(page, maxPage));
    }

    private void updatePageButtonStates() {
        if (prevButton != null) prevButton.active = page > 0;
        if (nextButton != null) nextButton.active = (page + 1) * pageSize < visibleEntries.size();
    }

    public static int cardIndexAt(double mx, double my, int gridLeft, int gridTop,
                                  int cellW, int cellH, int gap,
                                  int pageStart, int pageCap, int totalCount) {
        return cardIndexAt(mx, my, gridLeft, gridTop, cellW, cellH, gap, GRID_COLS, pageStart, pageCap, totalCount);
    }

    public static int cardIndexAt(double mx, double my, int gridLeft, int gridTop,
                                  int cellW, int cellH, int gap, int gridCols,
                                  int pageStart, int pageCap, int totalCount) {
        if (mx < gridLeft || my < gridTop || cellW <= 0 || cellH <= 0 || gridCols <= 0 || pageCap <= 0 || totalCount <= 0) {
            return -1;
        }
        int stepX = cellW + gap;
        int stepY = cellH + gap;
        int col = (int) ((mx - gridLeft) / stepX);
        int row = (int) ((my - gridTop) / stepY);
        if (col < 0 || col >= gridCols || row < 0) {
            return -1;
        }
        if ((mx - gridLeft) - col * stepX >= cellW || (my - gridTop) - row * stepY >= cellH) {
            return -1;
        }
        int offset = row * gridCols + col;
        if (offset >= pageCap) {
            return -1;
        }
        int idx = pageStart + offset;
        return idx < totalCount ? idx : -1;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g) {}

    @Override
    protected void init() {
        if (minecraft.player != null) {
            library = ModAttachments.getData(minecraft.player, ModAttachments.DISGUISE_LIBRARY);
        }
        gridLeft = 16;
        gridRight = width - 16;
        gridTop = 52;
        gridBottom = height - 42;
        visibleRows = gridRowsForHeight(height);
        int availW = Math.max(80, gridRight - gridLeft);
        gridCols = gridColumnsForWidth(width);
        pageSize = gridCols * visibleRows;
        cellW = Math.max(40, (availW - GRID_GAP * (gridCols - 1)) / gridCols);
        cellH = Math.max(54, Math.min(86, (gridBottom - gridTop - GRID_GAP * (visibleRows - 1)) / visibleRows));

        modalW = Math.min(width - 28, Math.max(296, Math.min(440, width * 74 / 100)));
        modalH = Math.min(height - 24, Math.max(226, Math.min(316, height * 84 / 100)));
        modalLeft = (width - modalW) / 2;
        modalTop = (height - modalH) / 2;

        if (library.identities().isEmpty()) {
            selected = -1;
            actionModalOpen = false;
            modalTarget = DisguiseIdentity.EMPTY;
            page = 0;
        } else {
            if (selected >= library.identities().size()) {
                selected = library.identities().size() - 1;
            }
            if (actionModalOpen && (selected < 0 || selected >= library.identities().size())) {
                actionModalOpen = false;
                modalTarget = DisguiseIdentity.EMPTY;
            }
        }
        refreshVisibleEntries();
        capturingSkillIndex = -1;
        rebuild();
    }

    private void rebuild() {
        boolean keepSearchFocus = !actionModalOpen && searchBox != null && searchBox.isFocused();
        int prevCursor = searchBox != null ? searchBox.getCursorPosition() : -1;
        if (searchBox != null) {
            searchBox.setResponder(null);
        }
        clearWidgets();
        setFocused(null);
        searchBox = null;
        prevButton = null;
        nextButton = null;
        int libTotal = library.identities().size();

        if (actionModalOpen) {
            boolean hasSelected = libTotal > 0 && selected >= 0 && selected < libTotal;
            if (!hasSelected) {
                actionModalOpen = false;
                modalTarget = DisguiseIdentity.EMPTY;
            } else {
                DisguiseIdentity cur = library.identities().get(selected);
                addRenderableWidget(Button.builder(Component.literal("✕"), b -> closeModal())
                        .bounds(modalLeft + modalW - 24, modalTop + 6, 18, 18).build(TutorialButton::new));

                List<CapturedSkill> skills = cur.activeSkills();
                organCycleSlot = MorphLoadout.cycleSlot(cur);
                int skillTop = modalTop + 102;
                int skillBottom = modalTop + modalH - 56;
                int rowStep = 20;
                int maxRows = Math.max(1, (skillBottom - skillTop + 2) / rowStep);
                modalSkillScroll = Mth.clamp(modalSkillScroll, 0, Math.max(0, skills.size() - maxRows));
                int btnW = Math.min(80, Math.max(52, modalW / 4));
                for (int i = modalSkillScroll; i < skills.size(); i++) {
                    int y = skillTop + (i - modalSkillScroll) * rowStep;
                    if (y + 18 > skillBottom) break;
                    final int skillIdx = i;
                    CapturedSkill sk = skills.get(i);
                    Component keyComp = capturingSkillIndex == skillIdx
                            ? Component.translatable("screen.blacklight.morph_press_key")
                            : Component.literal("[" + MorphKeyRouter.keyLabel(sk.boundKeyCode()) + "]");
                    addRenderableWidget(Button.builder(keyComp, b -> {
                        capturingSkillIndex = (capturingSkillIndex == skillIdx) ? -1 : skillIdx;
                        rebuild();
                    }).bounds(modalLeft + modalW - btnW - 10, y + 1, btnW, 18).build(TutorialButton::new));
                    if(skillIdx==organCycleSlot) {
                        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.organ_cycle"), b -> {
                            capturingSkillIndex=-1;
                            PacketDistributor.sendToServer(new MorphPayloads.MorphLibraryActionPayload(
                                    library.revision(),selected,MorphLoadout.CYCLE));
                        }).tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(
                                "screen.blacklight.organ_cycle_hint",MorphLoadout.nextName(cur))))
                                .bounds(modalLeft + modalW - btnW - 56,y+1,43,18).build(TutorialButton::new));
                    }
                }

                int row1W = Math.max(56, (modalW - 28) / 3);
                int row1Y = modalTop + modalH - 50;
                addRenderableWidget(Button.builder(
                        Component.translatable(cur.profile().favorite() ? "screen.blacklight.morph_unfavorite" : "screen.blacklight.morph_favorite"),
                        b -> PacketDistributor.sendToServer(new MorphPayloads.MorphLibraryActionPayload(
                                library.revision(), selected, MorphPayloads.MorphLibraryActionPayload.ACTION_TOGGLE_FAVORITE)))
                        .bounds(modalLeft + 10, row1Y, row1W, 20).build(TutorialButton::new));
                var randBtn = addRenderableWidget(Button.builder(
                        Component.translatable("screen.blacklight.morph_randomize"),
                        b -> {
                            capturingSkillIndex = -1;
                            PacketDistributor.sendToServer(new MorphPayloads.MorphLibraryActionPayload(
                                    library.revision(), selected, MorphPayloads.MorphLibraryActionPayload.ACTION_RANDOMIZE_KEYS));
                        })
                        .bounds(modalLeft + 14 + row1W, row1Y, row1W, 20).build(TutorialButton::new));
                randBtn.active = !skills.isEmpty();
                addRenderableWidget(Button.builder(
                        Component.translatable("screen.blacklight.morph_delete"),
                        b -> {
                            capturingSkillIndex = -1;
                            PacketDistributor.sendToServer(new MorphPayloads.MorphLibraryActionPayload(
                                    library.revision(), selected, MorphPayloads.MorphLibraryActionPayload.ACTION_DELETE_ENTRY));
                        })
                        .bounds(modalLeft + 18 + row1W * 2, row1Y, modalW - 28 - row1W * 2, 20).build(TutorialButton::new));

                int row2Y = modalTop + modalH - 26;
                addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.identity_use"), b -> {
                    PacketDistributor.sendToServer(new DisguiseSelectPayload(library.revision(), selected));
                    minecraft.setScreen(null);
                }).bounds(modalLeft + 10, row2Y, modalW - 96, 20).build(TutorialButton::new));
                addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.morph_back_library"), b -> closeModal())
                        .bounds(modalLeft + modalW - 80, row2Y, 70, 20).build(TutorialButton::new));
                return;
            }
        }

        int availW = gridRight - gridLeft;
        int searchW = Mth.clamp(availW * 28 / 100, 72, 148);
        int rightW = availW - searchW - 6;
        int sortW = Mth.clamp(rightW * 24 / 100, 56, 84);
        int pillsAvail = rightW - sortW - 4;
        FilterMode[] filters = FilterMode.values();
        int pillGap = 2;
        int pillW = Math.max(26, (pillsAvail - pillGap * (filters.length - 1)) / filters.length);

        searchBox = addRenderableWidget(new EditBox(font, gridLeft, 27, searchW, 18,
                Component.translatable("screen.blacklight.library_search")));
        searchBox.setMaxLength(48);
        searchBox.setValue(searchQuery);
        searchBox.setHint(Component.translatable("screen.blacklight.library_search"));
        searchBox.setResponder(q -> {
            if (!q.equals(searchQuery)) {
                searchQuery = q;
                page = 0;
                refreshVisibleEntries();
                updatePageButtonStates();
            }
        });
        if (keepSearchFocus) {
            if (prevCursor >= 0) {
                searchBox.setCursorPosition(Math.min(prevCursor, searchQuery.length()));
            }
            setFocused(searchBox);
        }

        int px = gridLeft + searchW + 6;
        int minPillsW = filters.length * 26 + pillGap * (filters.length - 1);
        if (pillsAvail < minPillsW) {
            int singleW = Math.max(36, pillsAvail);
            addRenderableWidget(Button.builder(Component.translatable(filterMode.langKey), b -> {
                filterMode = filters[(filterMode.ordinal() + 1) % filters.length];
                page = 0;
                refreshVisibleEntries();
                rebuild();
            }).bounds(px, 27, singleW, 18).build(TutorialButton::new));
        } else {
            for (int i = 0; i < filters.length; i++) {
                FilterMode fm = filters[i];
                int w = (i == filters.length - 1) ? Math.max(26, (gridRight - sortW - 4) - px) : pillW;
                Button fb = addRenderableWidget(Button.builder(Component.translatable(fm.langKey), b -> {
                    if (filterMode != fm) {
                        filterMode = fm;
                        page = 0;
                        refreshVisibleEntries();
                        rebuild();
                    }
                }).bounds(px, 27, w, 18).build(TutorialButton::new));
                fb.active = fm != filterMode;
                px += w + pillGap;
            }
        }

        addRenderableWidget(Button.builder(Component.translatable(sortMode.langKey), b -> {
            SortMode[] allSorts = SortMode.values();
            sortMode = allSorts[(sortMode.ordinal() + 1) % allSorts.length];
            page = 0;
            refreshVisibleEntries();
            rebuild();
        }).bounds(gridRight - sortW, 27, sortW, 18).build(TutorialButton::new));

        prevButton = addRenderableWidget(Button.builder(Component.literal("‹"), b -> {
            page = Math.max(0, page - 1);
            updatePageButtonStates();
        }).bounds(gridLeft, height - 30, 32, 20).build(TutorialButton::new));
        nextButton = addRenderableWidget(Button.builder(Component.literal("›"), b -> {
            int maxPage = visibleEntries.isEmpty() ? 0 : (visibleEntries.size() - 1) / Math.max(1, pageSize);
            page = Math.min(maxPage, page + 1);
            updatePageButtonStates();
        }).bounds(gridLeft + 92, height - 30, 32, 20).build(TutorialButton::new));
        updatePageButtonStates();

        addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose())
                .bounds(width - 92, height - 30, 80, 20).build(TutorialButton::new));
    }

    private void closeModal() {
        actionModalOpen = false;
        modalTarget = DisguiseIdentity.EMPTY;
        capturingSkillIndex = -1;
        modalSkillScroll = 0;
        rebuild();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (capturingSkillIndex >= 0) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || MorphKeyPool.isForbiddenBind(keyCode)
                    || MorphKeyRouter.isSwitchKeyCode(keyCode)) {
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
        if (!actionModalOpen && searchBox != null && searchBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                searchBox.setFocused(false);
                setFocused(null);
                return true;
            }
            if (keyCode != GLFW.GLFW_KEY_TAB) {
                searchBox.keyPressed(keyCode, scanCode, modifiers);
                if (searchBox.canConsumeInput()) {
                    return true;
                }
            }
        }
        if (actionModalOpen && keyCode == GLFW.GLFW_KEY_ESCAPE) {
            closeModal();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (capturingSkillIndex >= 0 && button >= 0) {
            int closeX = modalLeft + modalW - 24;
            int closeY = modalTop + 6;
            boolean hitClose = mx >= closeX && mx <= closeX + 18 && my >= closeY && my <= closeY + 18;
            boolean outsideModal = mx < modalLeft || mx > modalLeft + modalW || my < modalTop || my > modalTop + modalH;
            if (hitClose || outsideModal) {
                capturingSkillIndex = -1;
                rebuild();
                return true;
            }
            if (button == 0) {
                for (var child : children()) {
                    if (child instanceof AbstractWidget widget && widget.isMouseOver(mx, my)) {
                        int skillTop = modalTop + 102;
                        int skillBottom = modalTop + modalH - 56;
                        int btnW = Math.min(80, Math.max(52, modalW / 4));
                        int rowIdx = capturingSkillIndex - modalSkillScroll;
                        int btnX = modalLeft + modalW - btnW - 10;
                        int btnY = skillTop + rowIdx * 20 + 1;
                        boolean sameButton = rowIdx >= 0 && btnY + 17 <= skillBottom
                                && mx >= btnX && mx < btnX + btnW && my >= btnY && my < btnY + 18;
                        capturingSkillIndex = -1;
                        rebuild();
                        return sameButton || super.mouseClicked(mx, my, button);
                    }
                }
            }
            int encodedBtn = MorphKeyPool.encodeMouseButton(button);
            if (MorphKeyRouter.isSwitchKeyCode(encodedBtn)) {
                capturingSkillIndex = -1;
                rebuild();
                return true;
            }
            PacketDistributor.sendToServer(new MorphPayloads.MorphRebindPayload(
                    library.revision(), selected, capturingSkillIndex, encodedBtn));
            capturingSkillIndex = -1;
            rebuild();
            return true;
        }
        if (actionModalOpen) {
            if (super.mouseClicked(mx, my, button)) {
                return true;
            }
            if (mx < modalLeft || mx > modalLeft + modalW || my < modalTop || my > modalTop + modalH) {
                closeModal();
                return true;
            }
            return true;
        }
        if (button == 0) {
            int dispIdx = cardIndexAt(mx, my, gridLeft, gridTop, cellW, cellH, GRID_GAP, gridCols,
                    page * pageSize, pageSize, visibleEntries.size());
            if (dispIdx >= 0) {
                IndexedEntry entry = visibleEntries.get(dispIdx);
                selected = entry.libraryIndex();
                modalTarget = entry.identity();
                actionModalOpen = true;
                capturingSkillIndex = -1;
                modalSkillScroll = 0;
                rebuild();
                return true;
            }
        }
        boolean handled = super.mouseClicked(mx, my, button);
        if (!handled && searchBox != null && searchBox.isFocused()) {
            searchBox.setFocused(false);
            setFocused(null);
        }
        return handled;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double vertical) {
        if (actionModalOpen && vertical != 0.0D && selected >= 0 && selected < library.identities().size()) {
            int skillCount = library.identities().get(selected).profile().skills().size();
            int skillTop = modalTop + 102;
            int skillBottom = modalTop + modalH - 56;
            int maxRows = Math.max(1, (skillBottom - skillTop + 2) / 20);
            int maxScroll = Math.max(0, skillCount - maxRows);
            int nextScroll = Mth.clamp(modalSkillScroll + (vertical < 0.0D ? 1 : -1), 0, maxScroll);
            if (nextScroll != modalSkillScroll) {
                capturingSkillIndex = -1;
                modalSkillScroll = nextScroll;
                rebuild();
                return true;
            }
        }
        if (!actionModalOpen && vertical != 0.0D && visibleEntries.size() > pageSize) {
            int maxPage = Math.max(0, (visibleEntries.size() - 1) / pageSize);
            int nextPage = Math.max(0, Math.min(maxPage, page + (vertical < 0.0D ? 1 : -1)));
            if (nextPage != page) {
                page = nextPage;
                updatePageButtonStates();
                return true;
            }
        }
        return super.mouseScrolled(mx, my, vertical);
    }

    @Override
    public void tick() {
        if (minecraft.player == null || !minecraft.player.isAlive()
                || !ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE).isPrototypeMode()) {
            minecraft.setScreen(null);
            return;
        }
        if (searchBox != null) {
            searchBox.tick();
        }
        var next = ModAttachments.getData(minecraft.player, ModAttachments.DISGUISE_LIBRARY);
        if (next.revision() != library.revision()) {
            library = next;
            if (!previewCache.isEmpty()) {
                Set<PreviewKey> activeKeys = new HashSet<>(next.identities().size());
                for (DisguiseIdentity entry : next.identities()) {
                    activeKeys.add(PreviewKey.of(entry));
                }
                previewCache.keySet().retainAll(activeKeys);
            }
            refreshVisibleEntries();
            if (actionModalOpen && !modalTarget.type().isBlank()) {
                int foundIdx = -1;
                for (int i = 0; i < library.identities().size(); i++) {
                    if (library.identities().get(i).matchesAppearance(modalTarget)) {
                        foundIdx = i;
                        break;
                    }
                }
                if (foundIdx >= 0) {
                    selected = foundIdx;
                    modalTarget = library.identities().get(foundIdx);
                } else {
                    actionModalOpen = false;
                    modalTarget = DisguiseIdentity.EMPTY;
                    capturingSkillIndex = -1;
                }
            }
            if (library.identities().isEmpty()) {
                selected = -1;
                page = 0;
            } else {
                selected = Math.max(-1, Math.min(selected, library.identities().size() - 1));
            }
            rebuild();
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        pages.frame(page);
        modal.frame(actionModalOpen);
        BlacklightUi.backdrop(g, width, height);
        BlacklightUi.title(g, font, title, 16, 12);

        Component countText = visibleEntries.size() == library.identities().size()
                ? Component.translatable("screen.blacklight.identity_count", library.identities().size(), DisguiseLibrary.LIMIT)
                : Component.literal(visibleEntries.size() + " / " + library.identities().size());
        int countW = font.width(countText);
        g.drawString(font, countText, gridRight - countW, 12, 0xFFAAA4AD, false);
        String headerHint = Component.translatable("screen.blacklight.library_header_hint").getString();
        int hintAvail = Math.max(0, gridRight - countW - (16 + font.width(title) + 42));
        if (hintAvail >= font.width(headerHint)) {
            String fittedHint = BlacklightUi.fit(font, headerHint, hintAvail);
            g.drawString(font, fittedHint, gridRight - countW - font.width(fittedHint) - 12, 12, 0xFF8E8791, false);
        }

        BlacklightUi.panel(g, gridLeft - 6, gridTop - 6, gridRight + 6, gridBottom + 6);

        DisguiseIdentity activeForm = minecraft != null && minecraft.player != null
                ? ModAttachments.getData(minecraft.player, ModAttachments.DISGUISE_IDENTITY)
                : DisguiseIdentity.EMPTY;
        int totalVisible = visibleEntries.size();
        int pageStart = page * pageSize;
        int hovered = actionModalOpen ? -1 : cardIndexAt(mx, my, gridLeft, gridTop, cellW, cellH, GRID_GAP, gridCols,
                pageStart, pageSize, totalVisible);

        cards.frame(hovered>=0 && hovered<totalVisible?visibleEntries.get(hovered).libraryIndex():-1);
        MenuSkin.glint(g,gridLeft-5,gridTop-6,gridRight-gridLeft+10,pages,MenuSkin.SCARLET);
        if (library.identities().isEmpty()) {
            MenuSkin.veins(g,gridLeft,gridTop,gridRight-gridLeft,gridBottom-gridTop,.5F);
            paragraph(g, Component.translatable("screen.blacklight.identity_empty"),
                    gridLeft + 8, gridTop + 10, gridRight - gridLeft - 16, 0xFFCEC4C9);
        } else if (totalVisible == 0) {
            paragraph(g, Component.translatable("screen.blacklight.library_empty_filtered"),
                    gridLeft + 8, gridTop + 10, gridRight - gridLeft - 16, 0xFFCEC4C9);
        } else {
            int visibleCount = Math.min(pageSize, totalVisible - pageStart);
            var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
            boolean render3D = !actionModalOpen;
            if (render3D) {
                Lighting.setupForEntityInInventory();
                dispatcher.setRenderShadow(false);
            }
            try {
                for (int offset = 0; offset < visibleCount; offset++) {
                    int dispIdx = pageStart + offset;
                    IndexedEntry entry = visibleEntries.get(dispIdx);
                    var identity = entry.identity();
                    int col = offset % gridCols;
                    int row = offset / gridCols;
                    int cx = gridLeft + col * (cellW + GRID_GAP);
                    int cy = gridTop + row * (cellH + GRID_GAP);
                    boolean isHov = dispIdx == hovered;
                    boolean isSel = actionModalOpen && entry.libraryIndex() == selected;
                    boolean isCur = activeForm.valid() && activeForm.matchesAppearance(identity);
                    boolean isFav = identity.profile().favorite();

                    int bg = isHov ? 0xF2241920 : (isSel ? 0xEE21161C : 0xE613151C);
                    int border = isHov || isSel ? 0xFFE03A4A : (isCur ? 0xFFE8BF84 : (isFav ? 0xFF9C7B48 : 0xFF3A3540));
                    int stripe = isCur ? 0xFFE8BF84 : (isHov || isSel ? 0xFFE03A4A : (identity.profile().stats().fullCapture() ? 0xFFB83546 : 0xFF544B57));

                    g.fill(cx, cy, cx + cellW, cy + cellH, bg);
                    MenuSkin.plate(g,cx+2,cy+1,cellW-3,cellH-2,
                            isCur?MenuSkin.GOLD:isSel||isHov?MenuSkin.RUBY:MenuSkin.INACTIVE);
                    if (cellH>=56) MenuSkin.specimen(g,cx+3,cy+2,cellW-5,cellH-4,isFav?.76F:.45F);
                    g.fill(cx, cy, cx + cellW, cy + 1, border);
                    g.fill(cx, cy + cellH - 1, cx + cellW, cy + cellH, border);
                    g.fill(cx, cy, cx + 1, cy + cellH, border);
                    g.fill(cx + cellW - 1, cy, cx + cellW, cy + cellH, border);
                    g.fill(cx + 1, cy + 1, cx + 3, cy + cellH - 1, stripe);

                    int pSize = Math.min(cellH - 12, Math.min(52, Math.max(22, cellW * 35 / 100)));
                    int px1 = cx + 5;
                    var stats = identity.profile().stats();
                    boolean detailed = cellH>=69 && cellW>=85 && !stats.isEmpty();
                    int bodyHeight = cellH-(detailed?12:0);
                    int py1 = cy + (bodyHeight - pSize) / 2;
                    float cardYaw = 205F + (isHov?cards.rotation(5800):0);
                    if(isHov || isSel || isCur) {
                        MenuSkin.corners(g,cx,cy,cx+cellW,cy+cellH,isCur?MenuSkin.AMBER:MenuSkin.SCARLET);
                        if(isHov) MenuSkin.glint(g,cx,cy,cellW,cards,MenuSkin.AMBER);
                    }
                    drawPortraitBox(g, identity, px1, py1, px1 + pSize, py1 + pSize, cardYaw, 10.0F, isHov || isSel, render3D, false);

                    int tx = px1 + pSize + 4;
                    int tw = Math.max(12, cx + cellW - tx - 3);
                    int textBlockH = font.lineHeight * 3 + 6;
                    int ty = cy + Math.max(4, (bodyHeight - textBlockH) / 2);
                    String nameStr = identity.displayName().getString();
                    if (isFav) {
                        int starX = detailed ? cx+6 : px1+1;
                        int starY = detailed ? cy+3 : py1+1;
                        MenuSkin.icon(g,MenuSkin.STAR,starX,starY,11,true);
                    }
                    MenuSkin.label(g,font,nameStr,tx,ty,tw,isFav ? BlacklightUi.GOLD : BlacklightUi.TEXT);
                    ty += font.lineHeight + 3;

                    MorphStatsSnapshot st = stats;
                    if (detailed) {
                        int base=cy+cellH-17;
                        g.fill(cx+7,base,cx+cellW-7,base+1,isFav?0xFF725441:0xFF45414A);
                        String damage=Float.toString(st.attackDamage());
                        if (damage.endsWith(".0")) damage=damage.substring(0,damage.length()-2);
                        String armor=Float.toString(st.armor());
                        if (armor.endsWith(".0")) armor=armor.substring(0,armor.length()-2);
                        MenuSkin.label(g,font,"ATK "+damage,cx+9,base+4,cellW/2-10,0xFFE3B9BE);
                        MenuSkin.label(g,font,"ARM "+armor,cx+cellW/2+2,base+4,cellW/2-8,0xFFADC5D2);
                    }
                    String badge = Component.translatable(st.fullCapture()
                            ? "screen.blacklight.library_badge.full"
                            : "screen.blacklight.library_badge.pending").getString();
                    if (st.nativeInfected()) {
                        badge += Component.translatable("screen.blacklight.library_badge.infected").getString();
                    }
                    int badgeCol = st.nativeInfected() ? 0xFFF27C85 : (st.fullCapture() ? 0xFFE6C27A : 0xFF9EA6B8);
                    g.drawString(font, BlacklightUi.fit(font, badge, tw), tx, ty, badgeCol, false);
                    ty += font.lineHeight + 3;

                    int skillCnt = identity.activeSkills().size();
                    String sub = !st.isEmpty()
                            ? Component.translatable("screen.blacklight.library_stats.short", Math.round(st.maxHealth()), skillCnt).getString()
                            : Component.translatable("screen.blacklight.library_stats.skills_only", skillCnt).getString();
                    if (isCur) {
                        String curTag = Component.translatable("screen.blacklight.library_tag.current").getString();
                        if (font.width(sub + " " + curTag) <= tw) {
                            sub += " " + curTag;
                        }
                    }
                    MenuSkin.label(g,font,sub,tx,ty,tw,isCur?0xFFFFD166:0xFFD4C9CD);
                }
            } finally {
                if (render3D) {
                    dispatcher.setRenderShadow(true);
                    Lighting.setupFor3DItems();
                }
            }
        }

        int maxPages = Math.max(1, (totalVisible + Math.max(1, pageSize) - 1) / Math.max(1, pageSize));
        g.drawCenteredString(font, Component.literal((page + 1) + " / " + maxPages), gridLeft + 62, height - 24, 0xFFB7ABB5);

        if (actionModalOpen && selected >= 0 && selected < library.identities().size()) {
            renderActionModal(g, library.identities().get(selected), activeForm);
        }

        super.render(g, mx, my, partial);

        if (!actionModalOpen && hovered >= 0 && hovered < totalVisible) {
            renderHoverTooltip(g, visibleEntries.get(hovered).identity(), activeForm, mx, my);
        }
    }

    private void renderActionModal(GuiGraphics g, DisguiseIdentity identity, DisguiseIdentity activeForm) {
        g.fill(0, 0, width, height, 0xC408080C);
        g.fill(modalLeft, modalTop, modalLeft + modalW, modalTop + modalH, 0xF816171F);
        MenuSkin.veins(g,modalLeft+1,modalTop+1,modalW-2,84,.46F);
        g.fill(modalLeft,modalTop,modalLeft+Math.round(modalW*modal.focus()),modalTop+2,0xFFE03A4A);
        MenuSkin.glint(g,modalLeft,modalTop,modalW,modal,MenuSkin.AMBER);
        g.fill(modalLeft, modalTop + modalH - 1, modalLeft + modalW, modalTop + modalH, 0xFF5A3B42);
        g.fill(modalLeft, modalTop, modalLeft + 1, modalTop + modalH, 0xFF5A3B42);
        g.fill(modalLeft + modalW - 1, modalTop, modalLeft + modalW, modalTop + modalH, 0xFF5A3B42);

        int boxX1 = modalLeft + 10;
        int boxY1 = modalTop + 10;
        int boxX2 = boxX1 + 76;
        int boxY2 = boxY1 + 76;
        float spinYaw = 205F + modal.rotation(7200);
        drawPortraitBox(g, identity, boxX1, boxY1, boxX2, boxY2, spinYaw, 8.0F, true, true, true);

        int infoX = boxX2 + 10;
        int infoW = Math.max(48, modalLeft + modalW - infoX - 30);
        int infoY = modalTop + 12;

        boolean isFav = identity.profile().favorite();
        boolean isCur = activeForm.valid() && activeForm.matchesAppearance(identity);
        String titleText = (isFav ? "★ " : "") + identity.displayName().getString()
                + (isCur ? " " + Component.translatable("screen.blacklight.library_tag.current_long").getString() : "");
        g.drawString(font, BlacklightUi.fit(font, titleText, infoW), infoX, infoY,
                isFav ? BlacklightUi.GOLD : BlacklightUi.TEXT, false);
        infoY += font.lineHeight + 3;

        g.drawString(font, BlacklightUi.fit(font, identityIdLabel(identity), infoW), infoX, infoY, 0xFF9EA6B8, false);
        infoY += font.lineHeight + 4;

        MorphProfile profile = identity.profile();
        MorphStatsSnapshot st = profile.stats();
        String qualityTag = Component.translatable(st.fullCapture()
                ? "screen.blacklight.library_tag.full"
                : "screen.blacklight.library_tag.pending").getString();
        String infectedTag = st.nativeInfected()
                ? "  " + Component.translatable("screen.blacklight.library_tag.infected").getString()
                : "";
        int badgeColor = st.nativeInfected() ? 0xFFF27C85 : (st.fullCapture() ? BlacklightUi.GOLD : 0xFFB0AAB4);
        g.drawString(font, BlacklightUi.fit(font, qualityTag + infectedTag, infoW), infoX, infoY, badgeColor, false);
        infoY += font.lineHeight + 4;

        if (!st.isEmpty()) {
            String statsLine1 = Component.translatable("screen.blacklight.library_stats.modal_1",
                    Math.round(st.maxHealth()),
                    String.format(Locale.ROOT, "%.1f", st.attackDamage()),
                    Math.round(st.armor())).getString();
            String statsLine2 = Component.translatable("screen.blacklight.library_stats.modal_2",
                    String.format(Locale.ROOT, "%.1f", st.width()),
                    String.format(Locale.ROOT, "%.1f", st.height()),
                    String.format(Locale.ROOT, "%.2f", st.movementSpeed())).getString();
            g.drawString(font, BlacklightUi.fit(font, statsLine1, infoW), infoX, infoY, 0xFFE3B9BE, false);
            infoY += font.lineHeight + 3;
            g.drawString(font, BlacklightUi.fit(font, statsLine2, infoW), infoX, infoY, 0xFFD5B6BC, false);
        } else {
            var trait = SpeciesTrait.of(MorphBodyManager.resolvedSpeciesType(identity));
            if (trait != SpeciesTrait.NONE) {
                g.drawString(font, BlacklightUi.fit(font,
                        Component.translatable("species.blacklight." + trait.id()).getString(), infoW),
                        infoX, infoY, 0xFFF0E5E7, false);
            }
        }

        g.fill(modalLeft + 10, modalTop + 94, modalLeft + modalW - 10, modalTop + 95, BlacklightUi.LINE);

        List<CapturedSkill> skills = identity.activeSkills();
        int maxSlots = ApexMorphLimits.forStage(ApexClientState.effectiveMorphStage(minecraft.player), ApexClientState.active()).maxSkillSlots();
        int skillTop = modalTop + 102;
        int skillBottom = modalTop + modalH - 56;
        int rowStep = 20;
        int maxRows = Math.max(1, (skillBottom - skillTop + 2) / rowStep);
        int scrollOffset = Mth.clamp(modalSkillScroll, 0, Math.max(0, skills.size() - maxRows));
        int btnW = Math.min(80, Math.max(52, modalW / 4));
        if (skills.isEmpty()) {
            g.drawString(font, Component.translatable("screen.blacklight.morph_no_skills"), modalLeft + 12, skillTop + 6, 0xFF9E959C, false);
        } else {
            int shownCount = 0;
            for (int i = scrollOffset; i < skills.size(); i++) {
                int y = skillTop + (i - scrollOffset) * rowStep;
                if (y + 18 > skillBottom) break;
                shownCount++;
                g.fill(modalLeft + 10, y, modalLeft + modalW - 10, y + 18, 0x991D202A);
                g.fill(modalLeft + 10, y, modalLeft + 12, y + 18, i < maxSlots ? 0xFFB83546 : 0xFF4A444C);

                CapturedSkill sk = skills.get(i);
                int effectiveCd = effectiveCooldownTicks(sk);
                String line = (sk.skillId().startsWith("organ:")?Component.translatable("morph.blacklight.organ").getString():kindTag(sk.kind())) + " " + MorphOrgans.skillName(sk) + " · " + String.format(Locale.ROOT, "%.1fs", effectiveCd / 20.0F);
                SkillArt.captured(g, sk, modalLeft + 14, y + 1, 16, i < maxSlots);
                int maxTextW = Math.max(16, modalW - btnW - 47 - (i==organCycleSlot?46:0));
                g.drawString(font, BlacklightUi.fit(font, line, maxTextW), modalLeft + 33, y + 5, 0xFFEDE2E4, false);
            }
            if (skills.size() > maxRows && shownCount > 0) {
                String scrollTag = "(" + (scrollOffset + 1) + "-" + (scrollOffset + shownCount) + "/" + skills.size() + ")";
                g.drawString(font, scrollTag, modalLeft + modalW - font.width(scrollTag) - 12,
                        modalTop + 94 - font.lineHeight - 1, 0xFF9EA6B8, false);
            }
        }
    }

    private void renderHoverTooltip(GuiGraphics g, DisguiseIdentity identity, DisguiseIdentity activeForm, int mx, int my) {
        List<TipLine> lines = new ArrayList<>();
        boolean isFav = identity.profile().favorite();
        boolean isCur = activeForm.valid() && activeForm.matchesAppearance(identity);
        MorphStatsSnapshot st = identity.profile().stats();

        String head = (isFav ? "★ " : "") + identity.displayName().getString()
                + (isFav ? " " + Component.translatable("screen.blacklight.library_tag.favorited").getString() : "")
                + (isCur ? " " + Component.translatable("screen.blacklight.library_tag.current_long").getString() : "");
        lines.add(new TipLine(head, isFav ? BlacklightUi.GOLD : BlacklightUi.TEXT));
        lines.add(new TipLine(identityIdLabel(identity), 0xFF8EA0B8));

        String quality = Component.translatable(st.fullCapture()
                ? "screen.blacklight.library_tip.full"
                : "screen.blacklight.library_tip.pending").getString()
                + (st.nativeInfected() ? Component.translatable("screen.blacklight.library_tip.infected").getString() : "");
        lines.add(new TipLine(quality, st.nativeInfected() ? 0xFFF27C85 : 0xFFE6C27A));

        if (!st.isEmpty()) {
            lines.add(new TipLine(Component.translatable("screen.blacklight.library_tip.stats_1",
                    Math.round(st.maxHealth()),
                    String.format(Locale.ROOT, "%.1f", st.attackDamage()),
                    Math.round(st.armor()),
                    String.format(Locale.ROOT, "%.1f", st.armorToughness())).getString(), 0xFFE6C8CD));
            lines.add(new TipLine(Component.translatable("screen.blacklight.library_tip.stats_2",
                    String.format(Locale.ROOT, "%.2f", st.movementSpeed()),
                    String.format(Locale.ROOT, "%.1f", st.width()),
                    String.format(Locale.ROOT, "%.1f", st.height()),
                    String.format(Locale.ROOT, "%.2f", st.eyeHeight())).getString(), 0xFFCDBEC4));
        }

        for(String trait:MorphOrgans.details(identity)) lines.add(new TipLine(trait,0xFF9FDFCA));
        List<CapturedSkill> skills = identity.activeSkills();
        if (!skills.isEmpty()) {
            lines.add(new TipLine(Component.translatable("screen.blacklight.library_tip.skills_header", skills.size()).getString(), 0xFFFFD166));
            for (CapturedSkill sk : skills) {
                int cd = effectiveCooldownTicks(sk);
                String skText = "  [" + MorphKeyRouter.keyLabel(sk.boundKeyCode()) + "] "
                        + Component.translatable(sk.skillId().startsWith("organ:")?"morph.blacklight.organ":"morph.blacklight.native").getString() + " " + MorphOrgans.skillName(sk)
                        + String.format(Locale.ROOT, " (%.1fs)", cd / 20.0F);
                lines.add(new TipLine(skText, 0xFFEDE2E4));
                if (sk.skillId().startsWith("organ:") && !sk.meta().isBlank()) {
                    lines.add(new TipLine("     " + MorphOrgans.skillHint(sk), 0xFFFFAC98));
                }
            }
        } else {
            var trait = SpeciesTrait.of(MorphBodyManager.resolvedSpeciesType(identity));
            if (trait != SpeciesTrait.NONE) {
                lines.add(new TipLine(Component.translatable("screen.blacklight.library_tip.trait",
                        Component.translatable("species.blacklight." + trait.id()).getString()).getString(), 0xFFFFB0AF));
            } else {
                lines.add(new TipLine(Component.translatable("screen.blacklight.library_tip.melee_only").getString(), 0xFF9C939A));
            }
        }
        lines.add(new TipLine(Component.translatable("screen.blacklight.library_tip.click_hint").getString(), 0xFF8CD9A8));

        int tipW = 0;
        for (TipLine line : lines) {
            tipW = Math.max(tipW, font.width(line.text));
        }
        tipW = Math.min(width - 20, tipW + 14);
        int tipH = lines.size() * (font.lineHeight + 2) + 10;

        int tipX = mx + 12;
        if (tipX + tipW > width - 8) {
            tipX = mx - tipW - 12;
        }
        tipX = Math.max(8, Math.min(tipX, width - tipW - 8));
        int tipY = Math.max(8, Math.min(my - 8, height - tipH - 8));

        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(0.0F, 0.0F, 400.0F);
        g.fill(tipX, tipY, tipX + tipW, tipY + tipH, 0xF512131B);
        g.fill(tipX, tipY, tipX + tipW, tipY + 1, 0xFFE03A4A);
        g.fill(tipX, tipY + tipH - 1, tipX + tipW, tipY + tipH, 0xFF5A3B42);
        g.fill(tipX, tipY, tipX + 1, tipY + tipH, 0xFF5A3B42);
        g.fill(tipX + tipW - 1, tipY, tipX + tipW, tipY + tipH, 0xFF5A3B42);

        int lineY = tipY + 6;
        for (TipLine line : lines) {
            g.drawString(font, BlacklightUi.fit(font, line.text, tipW - 12), tipX + 7, lineY, line.color, false);
            lineY += font.lineHeight + 2;
        }
        pose.popPose();
    }

    private static String identityIdLabel(DisguiseIdentity identity) {
        if (identity.hostEntityType() != null && identity.hostEntityType() != identity.entityType()) {
            return identity.type() + " -> " + BuiltInRegistries.ENTITY_TYPE.getKey(identity.hostEntityType());
        }
        return identity.type();
    }

    private static String kindTag(CapturedSkill.SkillKind kind) {
        return switch (kind) {
            case PRESET_BOSS -> Component.translatable("screen.blacklight.skill_kind.boss").getString();
            case RANGED_MOB -> Component.translatable("screen.blacklight.skill_kind.ranged").getString();
            case AI_GOAL -> Component.translatable("screen.blacklight.skill_kind.ai_goal").getString();
            case ANIM_ACTION -> Component.translatable("screen.blacklight.skill_kind.anim").getString();
            case SPECIES_TRAIT -> Component.translatable("screen.blacklight.skill_kind.trait").getString();
            case NATIVE_MELEE -> Component.translatable("screen.blacklight.skill_kind.melee").getString();
        };
    }

    private static int effectiveCooldownTicks(CapturedSkill sk) {
        return switch (sk.kind()) {
            case NATIVE_MELEE -> Math.min(sk.cooldownTicks(), 18);
            case RANGED_MOB -> Math.min(sk.cooldownTicks(), 20);
            case AI_GOAL -> Mth.clamp(sk.cooldownTicks(), 30, 60);
            case ANIM_ACTION -> Mth.clamp(sk.cooldownTicks(), 25, 45);
            default -> sk.cooldownTicks();
        };
    }

    private record TipLine(String text, int color) {}

    private void drawPortraitBox(GuiGraphics g, DisguiseIdentity identity,
                                 int x1, int y1, int x2, int y2,
                                 float yawDeg, float pitchDeg, boolean highlight,
                                 boolean renderPreview3D, boolean manageLighting) {
        g.fillGradient(x1,y1,x2,y2,highlight?0xFF43212D:0xFF25252C,0xFF0F0F16);
        if (highlight) MenuSkin.ribbon(g,x1+1,y1+1,x2-x1-2,y2-y1-2,.6F);
        g.flush();
        int border = highlight ? 0xFFE03A4A : 0xFF3A3540;
        g.fill(x1, y1, x2, y1 + 1, border);
        g.fill(x1, y2 - 1, x2, y2, border);
        g.fill(x1, y1, x1 + 1, y2, border);
        g.fill(x2 - 1, y1, x2, y2, border);

        if (!renderPreview3D) {
            return;
        }
        Mob preview = getOrCreatePreview(identity);
        // Only the detached portrait is animated. No cast, particle or cooldown is sent.
        if(preview instanceof com.codex.blacklight.entity.BlacklightInfectedHost host) {
            int tick=(int)(net.minecraft.Util.getMillis()/50L);
            int beat=Math.floorMod(tick,72);
            var core=MorphOrgans.preview(identity.profile(),Math.floorDiv(tick,72));
            boolean show=highlight && beat>=20 && beat<40;
            boolean air=show && (core==com.codex.blacklight.infection.TissueCore.PATAGIAL_WING
                    || core==com.codex.blacklight.infection.TissueCore.HYDRAULIC && beat<32
                    || core==com.codex.blacklight.infection.TissueCore.TENDON && beat>=24 && beat<34);
            host.tickCount=Math.floorMod(tick,24000);
            host.sampleMorphPosture(tick,0,air,air&&beat<26?.27F:0,show?.23F:0,show?core:null,beat-20);
        }
        if (preview != null && renderEntityPreview(g, preview, x1 + 1, y1 + 1, x2 - 1, y2 - 1, yawDeg, pitchDeg, manageLighting)) {
            return;
        }
        var fallbackType = identity.hostEntityType() != null ? identity.hostEntityType() : identity.entityType();
        var egg = fallbackType != null ? SpawnEggItem.byId(fallbackType) : null;
        int ix = (x1 + x2 - 16) / 2;
        int iy = (y1 + y2 - 16) / 2;
        if (!manageLighting) {
            Lighting.setupFor3DItems();
        }
        try {
            g.renderItem(new ItemStack(identity.isPlayerDisguise() ? Items.PLAYER_HEAD : (egg != null ? egg : Items.SPAWNER)), ix, iy);
        } finally {
            if (!manageLighting) {
                Lighting.setupForEntityInInventory();
            }
        }
    }

    private Mob getOrCreatePreview(DisguiseIdentity identity) {
        if (minecraft == null || minecraft.level == null || identity == null || !identity.valid() || identity.isPlayerDisguise()) return null;
        if (previewLevel != minecraft.level) {
            previewCache.clear();
            previewLevel = minecraft.level;
        }
        PreviewKey key = PreviewKey.of(identity);
        if (previewCache.containsKey(key)) {
            return previewCache.get(key);
        }
        Mob mob = null;
        try {
            var created = identity.entityType().create(minecraft.level);
            if (created instanceof Mob m) {
                if (!identity.appearance().isEmpty()) {
                    try {
                        m.load(identity.bodyTag());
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
                    identity.restoreNativeGenes(tissue);
                    tissue.putLong("SampledAt", minecraft.level.getGameTime());
                    ModAttachments.setData(m, ModAttachments.NATIVE_TISSUE, tissue);
                }
                mob = m;
            }
        } catch (Throwable ignored) {
            mob = null;
        }
        previewCache.put(key, mob);
        return mob;
    }

    private static boolean renderEntityPreview(GuiGraphics g, Mob mob, int x1, int y1, int x2, int y2,
                                               float yawDeg, float pitchDeg, boolean manageLighting) {
        if (x2 <= x1 || y2 <= y1) return false;
        g.enableScissor(x1, y1, x2, y2);
        PoseStack pose = g.pose();
        pose.pushPose();
        float cx = (x1 + x2) * 0.5F;
        // A ravager's head, horns and snout extend far beyond the collision cylinder.
        // Fit the entire rotation once, so a turn cannot pump the scale or clip the head.
        boolean longBody = mob instanceof net.minecraft.world.entity.monster.Ravager;
        float shape = longBody ? 2.08F : mob instanceof net.minecraft.world.entity.animal.horse.AbstractHorse ? 1.75F :
                mob instanceof net.minecraft.world.entity.animal.Animal ? 1.4F : 1.15F;
        float extent = Math.max(0.65F, Math.max(mob.getBbWidth() * shape, mob.getBbHeight()));
        float scale = Math.max(1.0F, (Math.min(x2 - x1, y2 - y1) * 0.72F) / extent);
        float cy = (y1+y2)*.5F + mob.getBbHeight()*scale*.50F;

        pose.translate(cx, cy, 80.0F);
        pose.mulPoseMatrix(new org.joml.Matrix4f().scaling(scale, scale, -scale));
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

        var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        if (manageLighting) {
            Lighting.setupForEntityInInventory();
            dispatcher.setRenderShadow(false);
        }
        try {
            dispatcher.render(mob, 0.0D, 0.0D, 0.0D, 0.0F, 1.0F, pose, g.bufferSource(), 15728880);
            g.flush();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (manageLighting) {
                dispatcher.setRenderShadow(true);
                Lighting.setupFor3DItems();
            }
            mob.yBodyRot = prevBodyYRot;
            mob.setYRot(prevYRot);
            mob.setXRot(prevXRot);
            mob.yHeadRotO = prevHeadRotO;
            mob.yHeadRot = prevHeadRot;
            pose.popPose();
            g.disableScissor();
        }
    }

    private int paragraph(GuiGraphics g, Component text, int x, int y, int w, int color) {
        for (var line : font.split(text, w)) {
            if (y + font.lineHeight > height - 48) break;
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
