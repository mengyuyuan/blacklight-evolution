package com.codex.blacklight.client;

import com.codex.blacklight.network.SwarmCommandPayload;
import com.codex.blacklight.network.SwarmCampaignStatePayload;
import com.codex.blacklight.network.SwarmStatePayload;
import com.codex.blacklight.swarm.SwarmUnits;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

/** Commands operate on the living world behind the panel, including in single player. */
public final class SwarmCommandScreen extends LiveCommandScreen {
    private static final int MARGIN = 5, TOP = 29;
    private static final int PAN_RADIUS_MAX = 128;
    private static final float MAX_OVERHEAD_DISTANCE = 76.0F;
    private static final List<String> ESCORT_ACTIONS = List.of("recruit", "follow", "release");
    private static final List<String> SQUAD_ACTIONS = List.of("recruit", "follow", "hold", "move", "attack_move", "attack", "frenzy", "ambush", "select");
    private static final List<String> SQUAD_MANAGEMENT = List.of("group", "release", "aggregate", "separate");
    private static final List<String> STANCES = List.of("stance_guard", "stance_defend", "stance_advance", "stance_delegate", "stance_resume", "stance_off");
    private static final List<String> ESCORT_STANCES = List.of("stance_guard", "stance_resume", "stance_off");
    private final Map<String, Button> actions = new LinkedHashMap<>();
    private final Button[] groups = new Button[4];
    private final Set<Integer> selection = new LinkedHashSet<>();
    private final Set<Integer> panKeys = new LinkedHashSet<>();
    private final Map<Integer, WorldHudProjection.Point> points = new LinkedHashMap<>();
    private final SwarmFieldOverlay overlay = new SwarmFieldOverlay();
    private final SwarmTacticalMap localMap = new SwarmTacticalMap();
    private final SwarmReservePanel reservePanel = new SwarmReservePanel(SwarmReservePanel.Desk.HIVE);
    private final MindCommandScreen parent;
    private boolean openHorde, wantOverheadOnOpen;
    private Boolean mapPreference;
    private ClientSwarmCommands.Aim aim;
    private final ClientSwarmCommands.Aim bodyAim;
    private SwarmStatePayload state;
    private boolean overhead, explicitSelection, choosingGroup, dragging, rightDragging, middlePanning, more, auto, extendSelection, lockOverhead, attackMoveKeyDown;
    private String armed = "";
    private double dragX, dragY, rDragX, rDragY;
    private BlockPos rDragStart;
    private int ticks, pickLayer, hurtAlertTicks, lastSelectUnitId = -1;
    private long lastSelectMillis;
    private long altPanGraceUntilMs;
    private float lastPlayerHealth = -1F;
    private float distance = 22;
    private float orbitYawOffset, prevOrbitYawOffset;
    private float pitchOffset, prevPitchOffset;
    private int lastGroupTap = -1;
    private long lastGroupTapMs;
    private Vec3 pan = Vec3.ZERO, previousPan = Vec3.ZERO;
    private Matrix4f inverse, lastView, lastProj;
    private Vec3 eye;
    private Button tactical, expedition, cityBoard, moreButton, mapToggle, lockToggle, layerToggle, flyerProjButton, directTab, autoTab;

    SwarmCommandScreen(ClientSwarmCommands.Aim aim,MindCommandScreen parent,boolean horde) {
        super(label("title"));
        this.bodyAim = aim;
        this.aim = aim;
        this.parent=parent;openHorde=horde;
    }

    void openDirectlyOverhead() {
        this.wantOverheadOnOpen = true;
    }

    private int panRadius() {
        return state != null && state.tier() >= 2 ? PAN_RADIUS_MAX : 48;
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("screen.blacklight.swarm." + key, args);
    }

    @Override protected void init() {
        actions.clear();
        for (int i = 0; i < groups.length; i++) {
            int group = i + 1;
            groups[i] = addRenderableWidget(SwarmHudVisuals.button(label("current", group), b -> chooseGroup(group), "group"));
        }
        for (String name : SQUAD_ACTIONS) addAction(name);
        for (String name : SQUAD_MANAGEMENT) addAction(name);
        actions.get("recruit").setTooltip(Tooltip.create(label("recruit_costs")));
        actions.get("aggregate").setTooltip(Tooltip.create(label("aggregate_tip")));
        actions.get("separate").setTooltip(Tooltip.create(label("separate_tip")));
        actions.get("frenzy").setTooltip(Tooltip.create(label("frenzy_tip")));
        actions.get("ambush").setTooltip(Tooltip.create(label("ambush_tip")));
        addAction("host");
        actions.get("host").setTooltip(Tooltip.create(label("host_tip")));
        for (String name : STANCES) {
            addAction(name);
            actions.get(name).setTooltip(Tooltip.create(label(name + "_tip")));
        }
        tactical = addRenderableWidget(SwarmHudVisuals.button(label("tactical"), b -> {
            overhead = !overhead;
            resetField();
            if (!overhead) aim = bodyAim;
            choosingGroup = more = false;
            armed = "";
            refresh();
        }, "tactical"));
        expedition = addRenderableWidget(SwarmHudVisuals.button(label("expedition"),
                button -> openReserve(SwarmReservePanel.Tab.TARGETS), "expedition"));
        cityBoard=addRenderableWidget(SwarmHudVisuals.button(CommandDesk.txt("mind_room"),
                button->onClose(),"nerve"));
        directTab = addRenderableWidget(SwarmHudVisuals.button(label("direct"), b -> page(false, false), "direct"));
        autoTab = addRenderableWidget(SwarmHudVisuals.button(label("auto"), b -> page(true, false), "auto"));
        autoTab.setTooltip(Tooltip.create(label("auto_tip")));
        moreButton = addRenderableWidget(SwarmHudVisuals.button(label("more"), b -> page(false, true), "group"));
        mapToggle = addRenderableWidget(SwarmHudVisuals.button(label("map"), b -> toggleMap(), "map"));
        mapToggle.setTooltip(Tooltip.create(label("map_tip")));
        lockToggle = addRenderableWidget(SwarmHudVisuals.button(label("lock_view"), b -> toggleLock(), ""));
        lockToggle.setTooltip(Tooltip.create(label("lock_view_tip")));
        layerToggle = addRenderableWidget(SwarmHudVisuals.button(label("layer_0"), b -> cycleLayer(1), ""));
        layerToggle.setTooltip(Tooltip.create(label("layer_tip")));
        flyerProjButton = addRenderableWidget(SwarmHudVisuals.button(Component.translatable("screen.blacklight.swarm.flyer_proj"), b -> {
            onClose();
            TacticalCameraController.requestFlyerProjection();
        }, "tactical"));
        flyerProjButton.setTooltip(Tooltip.create(Component.translatable("screen.blacklight.swarm.flyer_proj_tip")));
        reservePanel.init(this::addRenderableWidget, this::refresh, this::closeReserve);
        reservePanel.setZoomBackToOverhead(() -> {
            closeReserve();
            overhead = true;
            distance = 62.0F;
            refresh();
        });
        for(var child:children())if(child instanceof Button b)SwarmHudVisuals.organic(b,true);
        refresh();
        requestState();
    }

    private void openReserve(SwarmReservePanel.Tab tab) {
        if (state == null || !state.tactical()) return;
        dragging = rightDragging = middlePanning = attackMoveKeyDown = false;
        rDragStart = null;
        panKeys.clear();
        setFocused(null);
        reservePanel.open(tab);
        refresh();
    }

    private void closeReserve() {
        reservePanel.close();
        setFocused(null);
        refresh();
    }

    void updateReserve(SwarmCampaignStatePayload payload) { reservePanel.accept(payload); }

    private void addAction(String name) {
        actions.put(name, addRenderableWidget(SwarmHudVisuals.button(label(name), b -> action(name), name)));
    }

    private void page(boolean autonomous, boolean management) {
        auto = autonomous;
        more = management;
        armed = "";
        choosingGroup = false;
        refresh();
    }

    void update(SwarmStatePayload fresh) {
        state = fresh;
        selection.removeIf(id -> !member(id));
        if (!fresh.active() || !fresh.tactical()) {
            reservePanel.close();
            if (overhead) aim = bodyAim;
            overhead = false;
            resetField();
        }
        if (!fresh.active() || fresh.tier() == 0) {
            choosingGroup = false;
            explicitSelection = false;
            selection.clear();
        }
        if (wantOverheadOnOpen && fresh.active() && fresh.tactical()) {
            wantOverheadOnOpen = false;
            overhead = true;
            resetField();
        }
        refresh();
        if(openHorde){openHorde=false;if(fresh.tactical())openReserve(SwarmReservePanel.Tab.CITY);}
    }

    @Override public void tick() {
        if (!ClientSwarmCommands.canCommand(minecraft)) { onClose(); return; }
        if (minecraft.player != null) {
            float hp = minecraft.player.getHealth();
            boolean hit = minecraft.player.hurtTime > 0 || (lastPlayerHealth > 0F && hp < lastPlayerHealth - 0.5F);
            lastPlayerHealth = hp;
            if (hit && tactical()) {
                hurtAlertTicks = 30;
                if (!lockOverhead) {
                    overhead = false;
                    resetField();
                    aim = bodyAim;
                    choosingGroup = more = false;
                    armed = "";
                    minecraft.player.displayClientMessage(label("hurt_pullback"), true);
                    refresh();
                    return;
                }
            }
        }
        if (hurtAlertTicks > 0) hurtAlertTicks--;
        if (reservePanel.isOpen()) reservePanel.tick();
        else if (tactical()) moveCamera();
        if (++ticks % 20 == 0) requestState();
    }

    private void requestState() {
        SwarmCommandPayload.send("status", ClientSwarmCommands.group, -1, null, List.of());
    }

    private boolean member(int id) {
        return state != null && state.members().stream().anyMatch(m -> m.entityId() == id);
    }

    private List<Integer> assignable() {
        if (explicitSelection) return List.copyOf(selection);
        if (!overhead && member(aim.entity())) return List.of(aim.entity());
        if (state == null) return List.of();
        return state.members().stream().filter(m -> m.group() == ClientSwarmCommands.group)
                .map(SwarmStatePayload.Member::entityId).toList();
    }

    private void chooseGroup(int group) {
        if (state == null || !state.active() || state.tier() < 1) return;
        if (choosingGroup) {
            var ids = assignable();
            if (!ids.isEmpty()) SwarmCommandPayload.send("group", group, -1, null, ids);
            more = false;
        }
        choosingGroup = false;
        armed = "";
        explicitSelection = false;
        selection.clear();
        ClientSwarmCommands.group = group;
        refresh();
    }

    private void action(String name) {
        if (tactical() && (pointOrder(name) || "attack".equals(name) || "recruit".equals(name))) {
            armed = name.equals(armed) ? "" : name;
            choosingGroup = false;
            refresh();
            return;
        }
        armed = "";
        switch (name) {
            case "select" -> {
                selection.clear();
                if (member(aim.entity())) selection.add(aim.entity());
                explicitSelection = true;
                choosingGroup = false;
            }
            case "group" -> choosingGroup = !choosingGroup;
            case "host" -> openReserve(SwarmReservePanel.Tab.RESERVE);
            case "recruit" -> SwarmCommandPayload.send(name, ClientSwarmCommands.group, aim.entity(), null, List.of());
            default -> issue(name);
        }
        refresh();
    }

    private static boolean pointOrder(String name) {
        return "move".equals(name) || "attack_move".equals(name) || "ambush".equals(name)
                || "stance_advance".equals(name) || "stance_defend".equals(name) || "stance_delegate".equals(name);
    }

    private void issue(String name) {
        if (state == null || !state.active() || explicitSelection && selection.isEmpty()) return;
        if (tactical() && state.members().stream().noneMatch(this::isSelected)) return;
        var selected = state.tier() == 0 && "release".equals(name) ? List.of(aim.entity()) : List.copyOf(selection);
        SwarmCommandPayload.send(name, ClientSwarmCommands.group, aim.entity(), aim.ground(), selected);
        if (tactical()) {
            if ("waypoint".equals(name) && aim.ground() != null) {
                overlay.mark("move", aim.ground().getBottomCenter(), minecraft.level.getGameTime());
                overlay.addTrail(aim.ground().getBottomCenter());
            } else {
                overlay.clearTrail();
                if (pointOrder(name) && aim.ground() != null) {
                    String markKind = ("attack_move".equals(name) || "ambush".equals(name)) ? "attack_move"
                            : ("stance_defend".equals(name) || "stance_delegate".equals(name)) ? "hold" : "move";
                    overlay.mark(markKind, aim.ground().getBottomCenter(), minecraft.level.getGameTime());
                    if ("move".equals(name) || "attack_move".equals(name) || "ambush".equals(name)) overlay.setTrail(aim.ground().getBottomCenter());
                }
                if ("attack".equals(name) && minecraft.level.getEntity(aim.entity()) instanceof LivingEntity enemy)
                    overlay.mark(name, enemy.getBoundingBox().getCenter(), minecraft.level.getGameTime());
                if ("hold".equals(name)) {
                    for (var m : state.members()) if (isSelected(m) && minecraft.level.getEntity(m.entityId()) instanceof LivingEntity unit)
                        overlay.mark(name, unit.position(), minecraft.level.getGameTime());
                }
            }
        }
    }

    private boolean isSelected(SwarmStatePayload.Member member) {
        return explicitSelection ? selection.contains(member.entityId()) : member.group() == ClientSwarmCommands.group;
    }

    private int deckWidth() { return Math.min(490, width - 2 * MARGIN); }
    private int deckLeft() { return (width - deckWidth()) / 2; }
    private int deckTop() { return height - 83; }
    private int cardWidth() { return Math.min(51, Math.max(15, (deckWidth() - 12) / 8)); }
    private int cardLeft() { return deckLeft() + deckWidth() - 4 * cardWidth() - 4; }
    private int compactWidth() { return Math.min(206, Math.max(128, width / 2 - 9)); }
    private int bodyTabY() { return MARGIN + (state.tier() >= 1 ? 51 : 31); }
    private int belowBodyActions() {
        int count = bodyActions(state.tier()>=1).size();
        return bodyTabY() + 20 + (count + 1) / 2 * 19;
    }
    private List<String> bodyActions(boolean squads) {
        if(auto)return squads?STANCES:ESCORT_STANCES;
        if(!squads)return ESCORT_ACTIONS;
        return more?SQUAD_MANAGEMENT:SQUAD_ACTIONS;
    }
    private boolean mapShown() { return tactical() && (mapPreference == null ? width >= 420 : mapPreference); }
    private void toggleMap() { mapPreference = !mapShown(); refresh(); }
    private void toggleLock() { lockOverhead = !lockOverhead; refresh(); }
    private void cycleLayer(int delta) { pickLayer = Math.floorMod(pickLayer + delta, 3); refresh(); }
    private ScreenRectangle mapBounds() {
        int size = Math.clamp(width / 6, 54, 84);
        return new ScreenRectangle(width - MARGIN - size, TOP + 1, size, Math.min(size, Math.max(1, deckTop() - TOP - 3)));
    }
    private boolean battlefield(double x, double y) {
        return !reservePanel.isOpen() && tactical() && x >= 0 && x < width && y >= TOP && y < deckTop()
                && !(mapShown() && mapBounds().containsPoint((int)x,(int)y));
    }
    private static void place(Button button, int x, int y, int width, int height) {
        button.setX(x); button.setY(y); button.setWidth(width); button.setHeight(height);
    }

    private void refresh() {
        if (tactical == null) return;
        reservePanel.layout(width, height, state);
        if (reservePanel.isOpen()) {
            for (var child : children()) if (child instanceof Button button && !reservePanel.owns(button)) {
                button.visible = button.active = false;
            }
            return;
        }
        boolean active = state != null && state.active();
        boolean squads = active && state.tier() >= 1;
        boolean field = tactical();
        int[] counts = new int[4];
        float[] hp = new float[4], maxHp = new float[4];
        if (state != null && minecraft != null && minecraft.level != null) for (var member : state.members()) {
            int i = member.group() - 1;
            if (i < 0 || i >= 4) continue;
            counts[i]++;
            if (minecraft.level.getEntity(member.entityId()) instanceof LivingEntity unit) {
                hp[i] += unit.getHealth();
                maxHp[i] += unit.getMaxHealth();
            }
        }
        for (int i = 0; i < groups.length; i++) {
            groups[i].active = groups[i].visible = squads;
            int cell = field ? cardWidth() : (compactWidth() - 8) / 4;
            place(groups[i], (field ? cardLeft() : MARGIN + 4) + i * cell,
                    field ? deckTop() + 6 : MARGIN + 31, cell - 2, 17);
            SwarmHudVisuals.style(groups[i], !explicitSelection && ClientSwarmCommands.group == i + 1,
                    i + 1, counts[i], maxHp[i] > 0 ? hp[i] / maxHp[i] : -1);
            groups[i].setTooltip(Tooltip.create(label("group_tip", i + 1, counts[i])));
        }
        boolean hasUnits = active && (explicitSelection ? !selection.isEmpty()
                : squads ? counts[ClientSwarmCommands.group - 1] > 0 : !state.members().isEmpty());
        List<String> shown = auto ? (squads ? STANCES : ESCORT_STANCES)
                : field ? (more ? List.of("recruit","group","release","host","aggregate","separate") : List.of("follow","hold","move","attack_move","attack","frenzy","ambush"))
                : bodyActions(squads);
        int index = 0, compactCell = (compactWidth() - 8) / 2;
        int fieldCell = (deckWidth() - 8) / shown.size();
        for (var entry : actions.entrySet()) {
            var button = entry.getValue();
            String name = entry.getKey();
            button.visible = active && shown.contains(name);
            if (button.visible) {
                if (field) {
                    place(button, deckLeft() + 4 + shown.indexOf(name) * fieldCell,
                            deckTop() + 48, fieldCell - 2, 18);
                } else {
                    place(button, MARGIN + 4 + index % 2 * compactCell,
                            bodyTabY() + 20 + index / 2 * 19, compactCell - 2, 17);
                }
                index++;
            }
            button.active = button.visible && switch (name) {
                case "select" -> active && member(aim.entity());
                case "recruit" -> field || aim.entity() >= 0 && !member(aim.entity());
                case "host" -> field;
                case "group" -> active && !assignable().isEmpty();
                case "move", "attack_move", "ambush", "stance_defend", "stance_advance" -> hasUnits && (field || aim.ground() != null);
                case "stance_delegate" -> active && state.tier() >= 2 && hasUnits;
                case "stance_resume" -> state.members().stream().anyMatch(m -> isSelected(m) && m.paused() && !"off".equals(m.stance()));
                case "stance_off" -> state.members().stream().anyMatch(m -> isSelected(m) && !"off".equals(m.stance()));
                case "attack" -> hasUnits && (field || aim.entity() >= 0 && !member(aim.entity()));
                case "release" -> squads ? hasUnits : member(aim.entity());
                default -> hasUnits;
            };
            var selectedStance = auto && hasUnits && state.members().stream().filter(this::isSelected)
                    .allMatch(m -> !m.paused() && name.equals("stance_" + m.stance()));
            SwarmHudVisuals.style(button, name.equals(armed) || choosingGroup && "group".equals(name) || selectedStance, null, 0, -1);
        }
        tactical.visible = tactical.active = active && state.tactical();
        expedition.visible = expedition.active = tactical.active;
        cityBoard.visible=cityBoard.active=active;
        tactical.setMessage(label(field ? "body" : "tactical"));
        boolean compactTop = width < 560;
        boolean ultraCompact = width < 440;
        int topGap = ultraCompact ? 2 : 3;
        int topCell = ultraCompact ? 40 : (compactTop ? 52 : Math.min(72, (width - 18) / 4));
        int afterActions = active ? belowBodyActions() : MARGIN;
        place(tactical, field ? width - MARGIN - topCell : MARGIN + 4,
                field ? MARGIN : afterActions, field ? topCell : compactCell - 2, 18);
        place(expedition, field ? width - MARGIN - 2 * topCell - topGap : MARGIN + 4 + compactCell,
                field ? MARGIN : afterActions, field ? topCell : compactCell - 2, 18);
        mapToggle.visible = mapToggle.active = field;
        int mapWidth = ultraCompact ? 30 : (compactTop ? 36 : Math.max(33, topCell * 2 / 3));
        place(mapToggle, expedition.getX() - mapWidth - topGap, MARGIN, mapWidth, 18);
        SwarmHudVisuals.style(mapToggle, mapShown(), null, 0, -1);
        lockToggle.visible = lockToggle.active = field;
        int lockWidth = ultraCompact ? 32 : (compactTop ? 38 : Math.min(48, Math.max(36, topCell * 2 / 3)));
        place(lockToggle, mapToggle.getX() - lockWidth - topGap, MARGIN, lockWidth, 18);
        lockToggle.setMessage(label(lockOverhead ? "lock_view_on" : "lock_view"));
        SwarmHudVisuals.style(lockToggle, lockOverhead, null, 0, -1);
        layerToggle.visible = layerToggle.active = field;
        int layerWidth = ultraCompact ? 34 : (compactTop ? 42 : Math.min(54, Math.max(40, topCell * 3 / 4)));
        place(layerToggle, lockToggle.getX() - layerWidth - topGap, MARGIN, layerWidth, 18);
        layerToggle.setMessage(label("layer_" + pickLayer));
        SwarmHudVisuals.style(layerToggle, pickLayer != 0, null, 0, -1);
        flyerProjButton.visible = flyerProjButton.active = field;
        int fpW = ultraCompact ? 38 : (compactTop ? 52 : Math.min(68, Math.max(48, topCell)));
        place(flyerProjButton, layerToggle.getX() - fpW - topGap, MARGIN, fpW, 18);
        place(cityBoard,field ? MARGIN : MARGIN+compactWidth()+4,field ? TOP+2 : MARGIN,77,18);
        int tabX = field ? deckLeft() + 4 : MARGIN + 4;
        int tabY = field ? deckTop() + 27 : active ? bodyTabY() : MARGIN;
        int tabWidth = field ? Math.min(66, deckWidth()/5) : squads?(compactWidth()-8)/3:compactCell;
        directTab.active = directTab.visible = autoTab.active = autoTab.visible = active;
        place(directTab, tabX, tabY, tabWidth - 2, 17);
        place(autoTab, tabX + tabWidth, tabY, tabWidth - 2, 17);
        SwarmHudVisuals.style(directTab, !auto && !more, null, 0, -1);
        SwarmHudVisuals.style(autoTab, auto, null, 0, -1);
        moreButton.active = moreButton.visible = field||squads;
        place(moreButton, tabX + 2 * tabWidth, tabY, tabWidth - 2, 17);
        SwarmHudVisuals.style(moreButton, more, null, 0, -1);
        describeSelection();
    }

    boolean tactical() { return overhead && state != null && state.active() && state.tactical(); }
    boolean reserveOpen() { return reservePanel.isOpen(); }
    float distance() { return distance; }
    float orbitYaw(float baseYaw, float partial) {
        return net.minecraft.util.Mth.wrapDegrees(baseYaw + net.minecraft.util.Mth.rotLerp(partial, prevOrbitYawOffset, orbitYawOffset));
    }
    private float basePitch() {
        float zoomRatio = Math.clamp((distance - 8.0F) / 64.0F, 0.0F, 1.0F);
        return 56.0F + zoomRatio * 18.0F;
    }
    /** Pure dynamic clamp keeping effective pitch strictly inside [MIN_PITCH, MAX_PITCH] with zero dead-zone lockup. */
    public static float clampPitchOffsetForBase(float offset, float basePitch) {
        if (!Float.isFinite(offset)) return 0.0F;
        return Math.clamp(offset, MilitaryRtsScreen.MIN_PITCH - basePitch, MilitaryRtsScreen.MAX_PITCH - basePitch);
    }
    private float clampPitchOffset(float offset) {
        return clampPitchOffsetForBase(offset, basePitch());
    }
    float pitch(float partial) {
        return MilitaryRtsScreen.clampPitch(basePitch() + net.minecraft.util.Mth.lerp(partial, prevPitchOffset, pitchOffset));
    }
    Vec3 pan(float partial) { return previousPan.lerp(pan, partial); }

    private void snapCameraToGroup(int group) {
        if (state == null || minecraft == null || minecraft.level == null || minecraft.player == null) return;
        java.util.List<Vec3> pts = new java.util.ArrayList<>();
        for (var m : state.members()) {
            if (m.group() != group) continue;
            var e = minecraft.level.getEntity(m.entityId());
            if (e != null && e.isAlive()) pts.add(e.position());
        }
        Vec3 c = MilitaryRtsScreen.computeCentroid(pts);
        if (c != null) {
            Vec3 next = new Vec3(c.x - minecraft.player.getX(), 0.0, c.z - minecraft.player.getZ());
            int limit = panRadius();
            if (next.lengthSqr() > limit * limit) next = next.normalize().scale(limit);
            if (canFocus(next)) pan = next;
        }
    }

    private void moveCamera() {
        previousPan = pan;
        prevOrbitYawOffset = orbitYawOffset;
        prevPitchOffset = pitchOffset;
        if (panKeys.contains(GLFW.GLFW_KEY_Q)) orbitYawOffset = net.minecraft.util.Mth.wrapDegrees(orbitYawOffset - 3.6F);
        if (panKeys.contains(GLFW.GLFW_KEY_E)) orbitYawOffset = net.minecraft.util.Mth.wrapDegrees(orbitYawOffset + 3.6F);
        if (panKeys.contains(GLFW.GLFW_KEY_R)) pitchOffset = clampPitchOffset(pitchOffset - 2.4F);
        if (panKeys.contains(GLFW.GLFW_KEY_F)) pitchOffset = clampPitchOffset(pitchOffset + 2.4F);
        if (!canFocus(pan)) pan = previousPan = Vec3.ZERO;
        if (!minecraft.isWindowActive()) {
            panKeys.clear();
            dragging = rightDragging = middlePanning = attackMoveKeyDown = false;
            rDragStart = null;
            return;
        }
        float right = ((panKeys.contains(GLFW.GLFW_KEY_RIGHT) || panKeys.contains(GLFW.GLFW_KEY_D)) ? 1F : 0F)
                - ((panKeys.contains(GLFW.GLFW_KEY_LEFT) || panKeys.contains(GLFW.GLFW_KEY_A)) ? 1F : 0F);
        float forward = ((panKeys.contains(GLFW.GLFW_KEY_UP) || panKeys.contains(GLFW.GLFW_KEY_W)) ? 1F : 0F)
                - ((panKeys.contains(GLFW.GLFW_KEY_DOWN) || panKeys.contains(GLFW.GLFW_KEY_S)) ? 1F : 0F);
        if (right == 0F && forward == 0F && !dragging && !rightDragging && !middlePanning
                && minecraft.getWindow().getScreenWidth() > 0 && minecraft.getWindow().getScreenHeight() > 0) {
            double sx = minecraft.mouseHandler.xpos() * width / minecraft.getWindow().getScreenWidth();
            double sy = minecraft.mouseHandler.ypos() * height / minecraft.getWindow().getScreenHeight();
            float[] edge = MilitaryRtsScreen.edgePanAxis(sx, sy, width, height);
            right = edge[0] * 0.78F;
            forward = edge[1] * 0.78F;
        }
        if (right == 0F && forward == 0F) return;
        double yaw = Math.toRadians(minecraft.player.getYRot() + orbitYawOffset);
        double speed = Math.max(1.0, distance / 20.0);
        var raw = new Vec3(-Math.cos(yaw) * right - Math.sin(yaw) * forward, 0,
                -Math.sin(yaw) * right + Math.cos(yaw) * forward);
        if (raw.lengthSqr() < 1e-6) return;
        var delta = raw.normalize().scale(speed);
        var next = pan.add(delta);
        int limit = panRadius();
        if (next.lengthSqr() > limit * limit) next = next.normalize().scale(limit);
        if (canFocus(next)) pan = next;
    }

    private boolean canFocus(Vec3 offset) {
        var at = BlockPos.containing(minecraft.player.position().add(offset));
        return minecraft.level.hasChunkAt(at) && minecraft.level.getWorldBorder().isWithinBounds(at);
    }

    private void resetField() {
        dragging = false;
        rightDragging = false;
        middlePanning = false;
        attackMoveKeyDown = false;
        rDragStart = null;
        pan = previousPan = Vec3.ZERO;
        orbitYawOffset = prevOrbitYawOffset = 0.0F;
        pitchOffset = prevPitchOffset = 0.0F;
        panKeys.clear();
        inverse = null;
        lastView = null;
        lastProj = null;
        points.clear();
        overlay.clear();
    }

    void capture(RenderLevelStageEvent event) {
        if (minecraft.level == null || !tactical()) return;
        var view = event.getModelViewMatrix();
        var projection = event.getProjectionMatrix();
        eye = event.getCamera().getPosition();
        lastView = new Matrix4f(view);
        lastProj = new Matrix4f(projection);
        inverse = new Matrix4f(projection).mul(view).invert();
        points.clear();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        overlay.capture(view, projection, eye, width, height, minecraft.level.getGameTime(), partial);
        for (var member : state.members()) {
            var unit = minecraft.level.getEntity(member.entityId());
            if (unit == null || !unit.isAlive()) continue;
            var pos = unit.getPosition(partial).add(0, unit.getBbHeight() * .58, 0);
            var point = WorldHudProjection.project(view, projection, eye.x, eye.y, eye.z,
                    pos.x, pos.y, pos.z, width, height);
            if (point.onScreen() && battlefield(point.x(), point.y())) points.put(unit.getId(), point);
        }
    }

    private ClientSwarmCommands.Aim fieldAim(double x, double y) {
        if (inverse == null || eye == null || minecraft == null || minecraft.level == null || width <= 0 || height <= 0) {
            return new ClientSwarmCommands.Aim(-1, null);
        }
        var clip = new Vector4f((float)(2 * x / width - 1), (float)(1 - 2 * y / height), 0, 1);
        inverse.transform(clip);
        if (!Float.isFinite(clip.w) || Math.abs(clip.w) < 1e-6F) {
            return new ClientSwarmCommands.Aim(-1, null);
        }
        var direction = new Vec3(clip.x / clip.w, clip.y / clip.w, clip.z / clip.w);
        double lenSq = direction.lengthSqr();
        if (!Double.isFinite(lenSq) || lenSq < 1e-8) {
            return new ClientSwarmCommands.Aim(-1, null);
        }
        return ClientSwarmCommands.aimLayer(minecraft, eye, direction.normalize(), 96, pickLayer);
    }

    private void finishSelection(double x, double y) {
        dragging = false;
        if (!extendSelection) selection.clear();
        else if (!explicitSelection) {
            for (var m : state.members()) if (m.group() == ClientSwarmCommands.group) selection.add(m.entityId());
        }
        explicitSelection = true;
        choosingGroup = false;
        if (Math.hypot(x - dragX, y - dragY) < 4) {
            aim = fieldAim(x, y);
            int bestId = member(aim.entity()) ? aim.entity() : -1;
            if (bestId < 0) {
                double nearest = 8;
                for (var entry : points.entrySet()) {
                    var p = entry.getValue();
                    double delta = Math.hypot(p.x() - x, p.y() - y);
                    if (delta < nearest) { bestId = entry.getKey(); nearest = delta; }
                }
            }
            if (bestId >= 0) {
                long nowMs = System.currentTimeMillis();
                boolean doubleClick = bestId == lastSelectUnitId && nowMs - lastSelectMillis <= 340L;
                lastSelectUnitId = bestId;
                lastSelectMillis = nowMs;
                var clickedUnit = minecraft.level.getEntity(bestId);
                if (!extendSelection && doubleClick && clickedUnit != null) {
                    var targetType = clickedUnit.getType();
                    for (var entry : points.entrySet()) {
                        var candidate = minecraft.level.getEntity(entry.getKey());
                        if (candidate != null && candidate.getType() == targetType) {
                            selection.add(entry.getKey());
                        }
                    }
                    overlay.mark("select", clickedUnit.position(), minecraft.level.getGameTime());
                } else {
                    if (!extendSelection || !selection.remove(bestId)) selection.add(bestId);
                    if (clickedUnit != null) overlay.mark("select", clickedUnit.position(), minecraft.level.getGameTime());
                }
            } else {
                lastSelectUnitId = -1;
            }
        } else {
            for (var entry : points.entrySet()) {
                var p = entry.getValue();
                if (p.x() >= Math.min(dragX,x) && p.x() <= Math.max(dragX,x)
                        && p.y() >= Math.min(dragY,y) && p.y() <= Math.max(dragY,y)) {
                    selection.add(entry.getKey());
                }
            }
        }
        refresh();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (reservePanel.isOpen()) return reservePanel.mapClick(x,y,button) || super.mouseClicked(x, y, button);
        if (mapShown() && mapBounds().containsPoint((int)x,(int)y)) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                var next = localMap.offset(x, y, mapBounds(), panRadius() * 2);
                int limit = panRadius();
                if (next.lengthSqr() > limit * limit) next = next.normalize().scale(limit);
                if (canFocus(next)) pan = previousPan = next;
            }
            return true;
        }
        if (battlefield(x, y) && inverse != null) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
                middlePanning = true;
                return true;
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                if (!armed.isEmpty()) {
                    aim = fieldAim(x, y);
                    String order = armed;
                    boolean livingAim = aim.entity() >= 0 && minecraft.level.getEntity(aim.entity()) instanceof LivingEntity;
                    if ("attack_move".equals(order) && livingAim && !member(aim.entity())) {
                        issue("attack");
                        armed = ""; more = false; refresh();
                        return true;
                    }
                    boolean valid = switch (order) {
                        case "move", "attack_move", "ambush", "stance_advance", "stance_defend", "stance_delegate" -> aim.ground() != null;
                        case "attack", "recruit" -> livingAim && !member(aim.entity());
                        default -> false;
                    };
                    if (valid) {
                        if ("recruit".equals(order))
                            SwarmCommandPayload.send(order, ClientSwarmCommands.group, aim.entity(), null, List.of());
                        else if ("attack_move".equals(order) && hasShiftDown())
                            issue("waypoint");
                        else issue(order);
                        armed = ""; more = false; refresh();
                    }
                    return true;
                }
                extendSelection = hasShiftDown();
                dragX = x; dragY = y; dragging = true;
                return true;
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                aim = fieldAim(x, y);
                armed = ""; choosingGroup = false;
                refresh();
                boolean livingAim = aim.entity() >= 0 && minecraft.level.getEntity(aim.entity()) instanceof LivingEntity;
                if (livingAim && !member(aim.entity())) {
                    issue("attack");
                } else if (aim.ground() != null) {
                    rightDragging = true;
                    rDragX = x;
                    rDragY = y;
                    rDragStart = aim.ground();
                }
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (reservePanel.isOpen() && reservePanel.mapRelease(button)) {
            return true;
        }
        if (middlePanning && button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            middlePanning = false;
            return true;
        }
        if (dragging && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (inverse != null) finishSelection(x, y);
            else dragging = false;
            return true;
        }
        if (rightDragging && button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            rightDragging = false;
            if (inverse != null) {
                var endAim = fieldAim(x, y);
                var endGround = endAim.ground();
                if (Math.hypot(x - rDragX, y - rDragY) >= 8 && rDragStart != null && endGround != null && !rDragStart.equals(endGround)) {
                    issueFormationLine(rDragStart, endGround);
                } else {
                    aim = endGround != null ? endAim : new ClientSwarmCommands.Aim(-1, rDragStart);
                    if (aim.ground() != null) issue(hasShiftDown() ? "waypoint" : "move");
                }
            }
            rDragStart = null;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    /** Resolve exact formation participants matching server SwarmController.handleFormation (delegates to dist-safe SwarmFormationPlanner). */
    public static java.util.List<SwarmStatePayload.Member> resolveFormationParticipants(
            java.util.List<SwarmStatePayload.Member> allMembers,
            java.util.function.Predicate<SwarmStatePayload.Member> selected) {
        return com.codex.blacklight.swarm.SwarmFormationPlanner.resolveFormationParticipants(allMembers, selected);
    }

    private void issueFormationLine(BlockPos start, BlockPos end) {
        if (state == null || !state.active() || explicitSelection && selection.isEmpty()) return;
        var selectedIds = new java.util.ArrayList<Integer>();
        for (var m : state.members()) {
            if (!isSelected(m)) continue;
            selectedIds.add(m.entityId());
            if (selectedIds.size() >= com.codex.blacklight.network.SwarmFormationPayload.MAX_SELECTION) break;
        }
        if (selectedIds.isEmpty()) return;
        var participants = resolveFormationParticipants(state.members(), this::isSelected);
        // Single bounded formation packet replacing N per-unit SwarmCommandPayload packets.
        com.codex.blacklight.network.SwarmFormationPayload.send("move", ClientSwarmCommands.group, start, end, selectedIds);
        overlay.clearTrail();
        if (participants.isEmpty()) return;
        long now = minecraft.level.getGameTime();
        var preview = com.codex.blacklight.swarm.SwarmFormationPlanner.previewSnappedSlots(
                minecraft.level, start, end, participants.size());
        for (var slot : preview) {
            overlay.mark("move", slot.pos().getBottomCenter(), now);
        }
    }

    private int zoomOutEdgeNotches;

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if(reservePanel.mapScroll(x,y,vertical))return true;
        if (!battlefield(x,y)) return super.mouseScrolled(x, y, horizontal, vertical);
        if (Math.abs(horizontal) > 0.01) {
            orbitYawOffset = net.minecraft.util.Mth.wrapDegrees(orbitYawOffset + (float) horizontal * 14.0F);
            if (Math.abs(vertical) <= 0.01) return true;
        }
        if (hasAltDown() && Math.abs(vertical) > 0.01) {
            orbitYawOffset = net.minecraft.util.Mth.wrapDegrees(orbitYawOffset - (float) vertical * 14.0F);
            return true;
        }
        if (hasControlDown() && Math.abs(vertical) > 0.01) {
            pitchOffset = clampPitchOffset(pitchOffset - (float) vertical * 6.0F);
            return true;
        }
        float step = distance > 36.0F ? 4.5F : 2.8F;
        if (vertical < 0 && distance >= MAX_OVERHEAD_DISTANCE - 0.5F) {
            if (++zoomOutEdgeNotches >= 2) {
                zoomOutEdgeNotches = 0;
                reservePanel.setZoomBackToOverhead(() -> {
                    closeReserve();
                    overhead = true;
                    distance = 62.0F;
                    refresh();
                });
                openReserve(SwarmReservePanel.Tab.CITY);
                return true;
            }
        } else {
            zoomOutEdgeNotches = 0;
        }
        distance = Math.clamp(distance - (float) vertical * step, 8.0F, MAX_OVERHEAD_DISTANCE);
        return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if (middlePanning && tactical() && button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            if (hasShiftDown()) {
                double yaw = Math.toRadians(minecraft.player.getYRot() + orbitYawOffset);
                double scale = Math.max(0.14, distance * 0.0085);
                double right = -dx * scale;
                double forward = dy * scale;
                var delta = new Vec3(-Math.cos(yaw) * right - Math.sin(yaw) * forward, 0,
                        -Math.sin(yaw) * right + Math.cos(yaw) * forward);
                var next = pan.add(delta);
                int limit = panRadius();
                if (next.lengthSqr() > limit * limit) next = next.normalize().scale(limit);
                if (canFocus(next)) pan = next;
            } else {
                // Hold scroll wheel + drag: free 360° orbit yaw + pitch tilt!
                orbitYawOffset = net.minecraft.util.Mth.wrapDegrees(orbitYawOffset + (float) dx * 0.45F);
                pitchOffset = clampPitchOffset(pitchOffset + (float) dy * 0.35F);
            }
            return true;
        }
        return reservePanel.mapDrag(x,y,button,dx,dy)||super.mouseDragged(x,y,button,dx,dy);
    }

    public record KeyState(String armed, boolean attackMoveKeyDown, boolean selectAll, boolean altPan, boolean handled) {}

    /** Pure key-transition solver preventing OS key-repeat thrashing on held A (including Ctrl+A / Alt+A when modifier releases before A). */
    public static KeyState resolveKeyPressA(String currentArmed, boolean alreadyDown, boolean ctrl, boolean alt, boolean shift) {
        if (ctrl) {
            return new KeyState("", true, true, false, true);
        }
        if (alt) {
            return new KeyState(currentArmed, true, false, true, true);
        }
        if (shift) {
            return new KeyState(currentArmed, true, false, false, false);
        }
        if (alreadyDown) {
            // Suppress repeated GLFW_REPEAT presses while A is physically held down (including post-Ctrl+A / post-Alt+A release).
            return new KeyState(currentArmed, true, false, false, true);
        }
        String next = "attack_move".equals(currentArmed) ? "" : "attack_move";
        return new KeyState(next, true, false, false, true);
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (ClientSwarmCommands.PANEL.matches(key, scan)) { onClose(); return true; }
        if(key==GLFW.GLFW_KEY_G||ClientSwarmCommands.ATLAS.matches(key,scan)){
            minecraft.setScreen(new FieldDeskScreen(SwarmReservePanel.Desk.CITY,this,reservePanel.mapLocation(),null));return true;}
        if (reservePanel.isOpen()) {
        if (key == GLFW.GLFW_KEY_ESCAPE) { closeReserve(); return true; }
            if(reservePanel.mapKey(key))return true;
            return super.keyPressed(key, scan, mods);
        }
        if (tactical() && key == GLFW.GLFW_KEY_ESCAPE && (!armed.isEmpty() || choosingGroup || more)) {
            armed = ""; choosingGroup = more = false; refresh(); return true;
        }
        if (tactical() && key == GLFW.GLFW_KEY_SPACE) {
            pan = previousPan = Vec3.ZERO; panKeys.clear(); return true;
        }
        if (tactical() && key == GLFW.GLFW_KEY_A) {
            var res = resolveKeyPressA(armed, attackMoveKeyDown, hasControlDown(), hasAltDown(), hasShiftDown());
            attackMoveKeyDown = res.attackMoveKeyDown();
            if (res.selectAll()) {
                selection.clear();
                for (var m : state.members()) selection.add(m.entityId());
                explicitSelection = true;
                choosingGroup = false;
                armed = res.armed();
                refresh();
                return true;
            }
            if (res.altPan()) {
                panKeys.add(key);
                return true;
            }
            if (res.handled()) {
                boolean changed = !armed.equals(res.armed());
                armed = res.armed();
                if (changed) {
                    choosingGroup = false;
                    refresh();
                }
                return true;
            }
        }
        if (tactical() && hasAltDown() && (key == GLFW.GLFW_KEY_W || key == GLFW.GLFW_KEY_S || key == GLFW.GLFW_KEY_D)) {
            panKeys.add(key);
            altPanGraceUntilMs = System.currentTimeMillis() + 220L;
            return true;
        }
        if (tactical() && (key == GLFW.GLFW_KEY_H || (key == GLFW.GLFW_KEY_S && !hasAltDown()
                && !panKeys.contains(GLFW.GLFW_KEY_S) && System.currentTimeMillis() > altPanGraceUntilMs))) {
            armed = "";
            issue("hold");
            refresh();
            return true;
        }
        if (tactical() && key == GLFW.GLFW_KEY_M) { toggleMap(); return true; }
        if (tactical() && key == GLFW.GLFW_KEY_L) { toggleLock(); return true; }
        if (tactical() && key == GLFW.GLFW_KEY_PAGE_UP) { cycleLayer(1); return true; }
        if (tactical() && key == GLFW.GLFW_KEY_PAGE_DOWN) { cycleLayer(-1); return true; }
        if (tactical() && key == GLFW.GLFW_KEY_TAB) { BattleScoreboardHud.toggle(); return true; }
        if (tactical() && (key == GLFW.GLFW_KEY_Q || key == GLFW.GLFW_KEY_E || key == GLFW.GLFW_KEY_R || key == GLFW.GLFW_KEY_F)) { panKeys.add(key); return true; }
        if (tactical() && (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT
                || key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN)) {
            panKeys.add(key);
            return true;
        }
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_4 && state != null && state.active() && state.tier() >= 1) {
            int grp = key - GLFW.GLFW_KEY_0;
            if (hasControlDown() && !assignable().isEmpty()) {
                choosingGroup = true;
                chooseGroup(grp);
            } else {
                long nowMs = System.currentTimeMillis();
                boolean doubleTap = tactical() && grp == lastGroupTap && nowMs - lastGroupTapMs <= 360L;
                lastGroupTap = grp;
                lastGroupTapMs = nowMs;
                chooseGroup(grp);
                if (doubleTap) snapCameraToGroup(grp);
            }
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean keyReleased(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_LEFT_ALT || key == GLFW.GLFW_KEY_RIGHT_ALT) {
            altPanGraceUntilMs = System.currentTimeMillis() + 180L;
        }
        boolean clearedA = false;
        if (key == GLFW.GLFW_KEY_A && attackMoveKeyDown) {
            attackMoveKeyDown = false;
            clearedA = true;
        }
        return panKeys.remove(key) || clearedA || super.keyReleased(key, scan, mods);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() {
        panKeys.clear();
        dragging = rightDragging = middlePanning = attackMoveKeyDown = false;
        rDragStart = null;
        TacticalCameraController.resetSwarmCameraSmoothing();
        super.removed();
    }
    @Override public void onClose(){attackMoveKeyDown = false; panKeys.clear(); TacticalCameraController.resetSwarmCameraSmoothing(); minecraft.setScreen(parent);}
    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) {}

    private String selectionName = "", selectionOrder = "", selectionStance = "";

    private void describeSelection() {
        if (state == null || !state.active() || minecraft == null || minecraft.level == null) { selectionName = selectionOrder = selectionStance = ""; return; }
        var selected = state.members().stream().filter(this::isSelected).toList();
        if (selected.isEmpty()) {
            selectionName = label(explicitSelection ? "none" : "current", ClientSwarmCommands.group).getString();
            selectionOrder = label("none_hint").getString();
            selectionStance = "";
            return;
        }
        var first = selected.getFirst();
        boolean shared = selected.stream().allMatch(m -> m.stance().equals(first.stance()) && m.paused() == first.paused());
        if (!shared) selectionStance = label("stance_mixed").getString();
        else if ("off".equals(first.stance())) selectionStance = label("stance_inactive").getString();
        else {
            String mode = label("stance_" + first.stance()).getString();
            selectionStance = label(first.paused() ? "stance_paused" : "stance_running", mode).getString();
            if (first.anchor() != null && selected.stream().allMatch(m -> first.anchor().equals(m.anchor())))
                selectionStance += " · " + first.anchor().toShortString();
        }
        var entity = minecraft.level.getEntity(first.entityId());
        boolean sameKind = entity != null && selected.stream().map(m -> minecraft.level.getEntity(m.entityId()))
                .allMatch(unit -> unit != null && entity.getType() == unit.getType());
        String kind = selected.size() == 1 && entity != null ? entity.getDisplayName().getString()
                : sameKind ? entity.getType().getDescription().getString() : label("mixed").getString();
        selectionName = label("unit_count", kind, selected.size()).getString();
        if (selected.stream().anyMatch(m -> m.subordinates() >= 0)) {
            int followers = selected.stream().mapToInt(m -> Math.max(0, m.subordinates())).sum();
            selectionName = label("command_strength", selected.size(), followers).getString();
        }
        boolean sameOrder = selected.stream().allMatch(m -> m.order().equals(first.order()));
        if (!sameOrder) { selectionOrder = label("mixed_orders").getString(); return; }
        selectionOrder = label(first.order().equals("campaign") ? "field_order" : first.order()).getString();
        if (first.destination() != null && selected.stream().allMatch(m -> first.destination().equals(m.destination()))) {
            selectionOrder += " · " + first.destination().toShortString();
        } else if (first.targetId() >= 0 && selected.stream().allMatch(m -> m.targetId() == first.targetId())
                && minecraft.level.getEntity(first.targetId()) instanceof LivingEntity enemy) {
            selectionOrder += " · " + enemy.getDisplayName().getString();
        }
    }

    private void line(GuiGraphics g, String text, int x, int y, int room, int color) {
        if (room <= 0) return;
        String shown = text;
        if (font.width(text) > room) shown = font.plainSubstrByWidth(text, Math.max(0, room - font.width("…"))) + "…";
        g.drawString(font, shown, x, y, color, false);
    }

    private void fieldHud(GuiGraphics g, int mouseX, int mouseY) {
        int top = deckTop(), left = deckLeft(), right = left + deckWidth();
        var view = new ScreenRectangle(0, TOP, width, Math.max(1, top - TOP));
        int scoreMinX = cityBoard.getX() + cityBoard.getWidth() + 4;
        int scoreMaxX = mapShown() ? mapBounds().left() - 4 : width - 6;
        BattleScoreboardHud.renderInBounds(g, font, scoreMinX, scoreMaxX, TOP + 2,
                Component.translatable("hud.blacklight.rts.mode_swarm").getString());
        overlay.render(g, font, points, state.members(), this::isSelected, view);
        if (dragging) {
            int mx = Math.clamp(mouseX, 0, Math.max(0, width - 1)), my = Math.clamp(mouseY, TOP, Math.max(TOP, top - 1));
            int x0 = (int)Math.min(mx, dragX), y0 = (int)Math.min(my, dragY);
            int w = Math.max(1, (int)Math.max(mx, dragX) - x0), h = Math.max(1, (int)Math.max(my, dragY) - y0);
            g.fill(x0, y0, x0 + w, y0 + h, 0x3189C7AB);
            g.renderOutline(x0, y0, w, h, 0xEABDE3CD);
        }
        if (rightDragging && rDragStart != null && inverse != null && lastView != null && lastProj != null && eye != null
                && Math.hypot(mouseX - rDragX, mouseY - rDragY) >= 8) {
            var endGround = fieldAim(mouseX, mouseY).ground();
            if (endGround != null && !rDragStart.equals(endGround)) {
                var participants = resolveFormationParticipants(state.members(), this::isSelected);
                var slots = participants.isEmpty()
                        ? java.util.List.<com.codex.blacklight.swarm.SwarmFormationPlanner.Slot>of()
                        : com.codex.blacklight.swarm.SwarmFormationPlanner.previewSnappedSlots(
                                minecraft.level, rDragStart, endGround, participants.size());
                var p0 = WorldHudProjection.project(lastView, lastProj, eye.x, eye.y, eye.z,
                        rDragStart.getX() + 0.5, rDragStart.getY() + 0.25, rDragStart.getZ() + 0.5, width, height);
                var p1 = WorldHudProjection.project(lastView, lastProj, eye.x, eye.y, eye.z,
                        endGround.getX() + 0.5, endGround.getY() + 0.25, endGround.getZ() + 0.5, width, height);
                if (p0.onScreen() && p1.onScreen()) {
                    double lenLine = Math.max(1.0, Math.hypot(p1.x() - p0.x(), p1.y() - p0.y()));
                    int steps = Math.max(4, (int) (lenLine / 5));
                    for (int s = 0; s <= steps; s++) {
                        int px = (int) Math.round(p0.x() + (p1.x() - p0.x()) * s / steps);
                        int py = (int) Math.round(p0.y() + (p1.y() - p0.y()) * s / steps);
                        if (py >= TOP && py < top) g.fill(px, py, px + 1, py + 1, 0xBB8CE5C4);
                    }
                }
                // World-space forward facing arrow perpendicular to start -> end.
                double dxW = endGround.getX() - rDragStart.getX();
                double dzW = endGround.getZ() - rDragStart.getZ();
                double wLen = Math.max(1.0, Math.hypot(dxW, dzW));
                double fwdX = -dzW / wLen, fwdZ = dxW / wLen;
                double midX = (rDragStart.getX() + endGround.getX()) * 0.5 + 0.5;
                double midY = (rDragStart.getY() + endGround.getY()) * 0.5 + 0.35;
                double midZ = (rDragStart.getZ() + endGround.getZ()) * 0.5 + 0.5;
                for (int a = 1; a <= 4; a++) {
                    var ap = WorldHudProjection.project(lastView, lastProj, eye.x, eye.y, eye.z,
                            midX + fwdX * (a * 0.8), midY, midZ + fwdZ * (a * 0.8), width, height);
                    if (ap.onScreen() && ap.y() >= TOP && ap.y() < top) {
                        int ax = (int) Math.round(ap.x()), ay = (int) Math.round(ap.y());
                        g.fill(ax - 1, ay - 1, ax + 1, ay + 1, 0xEEFF8C7A);
                    }
                }
                for (var slot : slots) {
                    var sp = slot.pos();
                    var proj = WorldHudProjection.project(lastView, lastProj, eye.x, eye.y, eye.z,
                            sp.getX() + 0.5, sp.getY() + 0.25, sp.getZ() + 0.5, width, height);
                    if (!proj.onScreen()) continue;
                    int px = (int) Math.round(proj.x()), py = (int) Math.round(proj.y());
                    if (py < TOP || py >= top) continue;
                    int dotColor = slot.row() == 0 ? 0xFFFFD18B
                            : slot.row() == slot.totalRows() - 1 ? 0xFFFF8C7A : 0xFF9BE8CC;
                    g.fill(px - 2, py - 2, px + 3, py + 3, 0xEE182B27);
                    g.fill(px - 1, py - 1, px + 2, py + 2, dotColor);
                }
            }
        }
        if (hurtAlertTicks > 0) {
            int alpha = Math.min(160, hurtAlertTicks * 6);
            int pulse = alpha << 24 | 0xE84242;
            g.fill(0, TOP, width, TOP + 3, pulse);
            g.fill(0, top - 3, width, top, pulse);
            g.fill(0, TOP, 3, top, pulse);
            g.fill(width - 3, TOP, width, top, pulse);
        }
        int headerWidth = Math.min(182, Math.max(0, flyerProjButton.getX() - MARGIN - 3));
        if (headerWidth >= 52) {
            SwarmHudVisuals.panel(g, MARGIN, MARGIN, MARGIN + headerWidth, TOP - 2);
            boolean showPips = headerWidth >= 96;
            line(g, label("tier_2").getString(), MARGIN + 5, MARGIN + 3, showPips ? headerWidth - 58 : headerWidth - 9, 0xFFFFC6A5);
            if (showPips) {
                SwarmTierRibbon.drawCompactPips(g, font, MARGIN + headerWidth - 4, MARGIN + 2, state.tier(), state.active());
            }
            line(g, capacityText(headerWidth - 9), MARGIN + 5, MARGIN + 13, headerWidth - 9, 0xFFDBCFC9);
        }
        if (mapShown()) localMap.render(g, minecraft, state, pan, mapBounds(), this::isSelected,
                panRadius() * 2, minecraft.player != null ? minecraft.player.getYRot() + orbitYawOffset : 0.0F);
        if (!armed.isEmpty() && battlefield(mouseX, mouseY)) {
            int color = ("attack".equals(armed) || "attack_move".equals(armed) || "ambush".equals(armed)) ? 0xFFE9807C : 0xFFB0E6CD;
            g.renderOutline(mouseX - 4, mouseY - 4, 9, 9, color);
            g.fill(mouseX, mouseY, mouseX + 1, mouseY + 1, color);
        }
        SwarmHudVisuals.panel(g, left, top, right, height - MARGIN);
        int infoWidth = cardLeft() - left - 9;
        line(g, selectionName, left + 6, top + 5, infoWidth, 0xFFF6E8DA);
        line(g, selectionOrder, left + 6, top + 16, infoWidth, 0xFFB8AAA4);
        int stanceX = moreButton.getX() + moreButton.getWidth() + 5;
        line(g, selectionStance, stanceX, top + 32, right - stanceX - 4, 0xFFEDB7A6);
        String hint = !armed.isEmpty() ? "aim_" + armed : choosingGroup ? "choose_group" : more ? "manage_hint" : auto ? "auto_hint" : "controls_hint";
        Component instruction = label(hint);
        if ("recruit".equals(armed) && inverse != null && battlefield(mouseX, mouseY)) {
            var hovered = fieldAim(mouseX, mouseY);
            if (minecraft.level.getEntity(hovered.entity()) instanceof Mob mob && SwarmUnits.isEligible(mob))
                instruction = label("aim_recruit_cost", SwarmUnits.commandCost(mob), mob.getDisplayName());
        }
        line(g, instruction.getString(), left + 6, top + 68, deckWidth() - 12,
                !armed.isEmpty() || choosingGroup ? 0xFFFFC781 : 0xFFC9BDB9);
    }

    private String capacityText(int room) {
        int nearby = state.members().size();
        String full = label("field_capacity", nearby, state.usedPoints(), state.capacity(), state.ownedCount()).getString();
        if (font.width(full) <= room) return full;
        return label("compact_capacity", nearby, state.usedPoints(), state.capacity()).getString();
    }

    private void bodyHud(GuiGraphics g) {
        boolean active = state != null && state.active(), squads = active && state.tier() >= 1;
        int w = compactWidth();
        int targetY = active ? belowBodyActions() - MARGIN + (state.tactical() ? 22 : 3) : 0;
        int hintY = !active ? 32 : targetY + 24;
        var hint = !active ? label(state == null ? "waiting" : "inactive") :
                choosingGroup ? label("choose_group") : label(auto ? "auto_body_hint" : !squads ? "escort_hint" : "body_hint");
        var lines = font.split(hint, w - 12);
        int bottom = Math.min(height - MARGIN, MARGIN + hintY + 5 + lines.size() * (font.lineHeight + 1));
        SwarmHudVisuals.panel(g, MARGIN, MARGIN, MARGIN + w, bottom);
        line(g, active ? label("tier_" + state.tier()).getString() : title.getString(),
                MARGIN + 5, MARGIN + 4, w - 58, 0xFFFFC6A5);
        SwarmTierRibbon.drawCompactPips(g, font, MARGIN + w - 4, MARGIN + 3, active ? state.tier() : 0, active);
        if (active) line(g, capacityText(w - 10), MARGIN + 5, MARGIN + 17, w - 10, 0xFFDBCFC9);
        if (active) {
            var target = minecraft.level.getEntity(aim.entity());
            Component info = label("target", aim.label(minecraft));
            if (target instanceof Mob mob && SwarmUnits.isEligible(mob)) {
                int cost = SwarmUnits.commandCost(mob);
                boolean weaken = state.tier() == 0 && cost == 1 && !member(mob.getId())
                        && SwarmUnits.needsWeakening(minecraft.player, mob);
                info = weaken ? label("target_weaken", cost, Math.round(100 * SwarmUnits.recruitHealthLimit(minecraft.player)), mob.getDisplayName())
                        : label("target_cost", cost, mob.getDisplayName());
            }
            line(g, info.getString(), MARGIN + 5, MARGIN + targetY, w - 10, 0xFFF0DBC0);
        }
        if (active) line(g, selectionStance, MARGIN + 5, MARGIN + targetY + 12, w - 10, 0xFFEDB7A6);
        int y = MARGIN + hintY;
        for (var text : lines) {
            if (y + font.lineHeight > bottom) break;
            g.drawString(font, text, MARGIN + 5, y, 0xFFC9BDB9, false);
            y += font.lineHeight + 1;
        }
    }

    @Override public void render(GuiGraphics g, int x, int y, float partial) {
        if (minecraft.level == null) return;
        if (reservePanel.isOpen()) reservePanel.render(g,font,x,y);
        else if (tactical()) fieldHud(g, x, y);
        else bodyHud(g);
        super.render(g, x, y, partial);
    }
}
