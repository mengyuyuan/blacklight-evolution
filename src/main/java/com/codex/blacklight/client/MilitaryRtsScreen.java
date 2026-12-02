package com.codex.blacklight.client;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.MilitaryRtsServer;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import com.codex.blacklight.network.MilitaryRtsOrderPayload;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

/**
 * Full 3D Military Commander RTS Screen (M3 + M3.5 Surpassing RTS Edition):
 *  - Smooth WASD/Arrows/MMB pan + Mouse Screen-Edge Scrolling (128m), Q/E 360° orbit, R/F Total War pitch tilt (28°..78°),
 *    wheel zoom (10-92m -> Futian 4-Layer Atlas), V Close-Up Unit Follow Action-Cam, Esc 0.1s return to First-Person
 *  - LMB click, drag box-select, Double-Click unit to select all same-class on screen, Bottom Selected-Unit Type Filter Cards
 *  - Ctrl+1..4 control groups + clickable [1..4] badges + Double-Tap 1..4 smooth camera snap to group centroid
 *  - Clickable Bottom-Left Tactical Minimap (M toggle): LMB jump camera / RMB dispatch reinforcement order
 *  - A+LMB Attack-Move, RMB move/focus/RMB-drag Combined-Arms Defense Line (Armor front / Infantry mid / SPG+AA rear)
 *    with animated expanding ground order rings and dashed unit march lines
 *  - Live RTS Combat Engineer Fortification Placement (6 blueprints) with 3D footprint preview + Right Fire Support Deck
 */
public final class MilitaryRtsScreen extends LiveCommandScreen {
    public static final int PAN_RADIUS = 128;
    public static final float MIN_DIST = 10.0F;
    public static final float MAX_DIST = 105.0F;
    public static final float MIN_PITCH = 18.0F;
    public static final float MAX_PITCH = 82.0F;
    public static final int EDGE_SCROLL_MARGIN = 10;

    public enum UnitCategory {
        ARMOR("armor", 0xFF72E2D8),
        SPG("spg", 0xFFFFC970),
        AA("aa", 0xFF88B8FF),
        RECON("recon", 0xFFA2E88B),
        BLACKWATCH("blackwatch", 0xFFE67A72),
        ARMY_INF("army", 0xFF8BE29E);

        public final String id;
        public final int color;
        UnitCategory(String id, int color) { this.id = id; this.color = color; }
    }

    private record OrderMarker(Vec3 pos, int color, long createdTick, boolean attack) {}
    private record TypeCardRect(UnitCategory category, int x0, int y0, int x1, int y1, int count) {}

    private static Object persistedLevel;
    @SuppressWarnings("unchecked")
    private static final Set<Integer>[] persistedGroups = new Set[]{new HashSet<>(), new HashSet<>(), new HashSet<>(), new HashSet<>()};
    private static boolean hasPersistedAngles;
    private static float persistedYaw;
    private static float persistedPitch = 56.0F;

    public static void clearPersistedState() {
        persistedLevel = null;
        for (var g : persistedGroups) g.clear();
        hasPersistedAngles = false;
        persistedYaw = 0.0F;
        persistedPitch = 56.0F;
    }

    private final Set<Integer> selected = new LinkedHashSet<>();
    @SuppressWarnings("unchecked")
    private final Set<Integer>[] controlGroups = new Set[]{new HashSet<>(), new HashSet<>(), new HashSet<>(), new HashSet<>()};
    private final Set<Integer> heldKeys = new HashSet<>();
    private final Map<Integer, WorldHudProjection.Point> unitPoints = new HashMap<>();
    private final Map<Integer, WorldHudProjection.Point> airPoints = new HashMap<>();
    private final List<OrderMarker> orderMarkers = new ArrayList<>();
    private final List<TypeCardRect> typeCards = new ArrayList<>();

    private Vec3 pan = Vec3.ZERO;
    private Vec3 prevPan = Vec3.ZERO;
    private float orbitYaw;
    private float prevOrbitYaw;
    private float pitchAngle = 56.0F;
    private float prevPitchAngle = 56.0F;
    private float distance = 34.0F;
    private int zoomOutEdgeTicks;

    private boolean edgeScrollEnabled = true;
    private boolean minimapVisible = true;
    private int followEntityId = -1;
    private Vec3 lastOrderPos;
    private int lastOrderEntityId = -1;
    private long lastOrderDisplayUntil;

    private Matrix4f inverse, lastView, lastProj;
    private Vec3 eye;

    private boolean leftDragging, rightDragging, middlePanning;
    private double dragX, dragY, rDragX, rDragY;
    private BlockPos rDragStart;
    private int lastClickUnitId = -1;
    private long lastClickMs;
    private int lastGroupTap = -1;
    private long lastGroupTapMs;

    // Armed mode: "", "attack_move", "build:0..5", "support_artillery" / "support_a10" / "support_f35" / "support_uav" / "support_naval"
    private String armedMode = "";

    public MilitaryRtsScreen(float initialYaw) {
        super(Component.translatable("screen.blacklight.military_rts.title"));
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc != null && mc.level != null && mc.level == persistedLevel) {
            for (int i = 0; i < 4; i++) controlGroups[i].addAll(persistedGroups[i]);
            if (hasPersistedAngles) {
                this.orbitYaw = this.prevOrbitYaw = persistedYaw;
                this.pitchAngle = this.prevPitchAngle = clampPitch(persistedPitch);
            } else {
                this.orbitYaw = this.prevOrbitYaw = initialYaw;
            }
        } else {
            clearPersistedState();
            if (mc != null) persistedLevel = mc.level;
            this.orbitYaw = this.prevOrbitYaw = initialYaw;
        }
    }

    /** Pure headless-testable pitch clamp [28° Total War vista .. 78° Warcraft top-down]. */
    public static float clampPitch(float pitchDeg) {
        if (!Float.isFinite(pitchDeg)) return 56.0F;
        return Mth.clamp(pitchDeg, MIN_PITCH, MAX_PITCH);
    }

    /** Pure headless-testable screen-edge scrolling direction (right in [-1..1], forward in [-1..1]). */
    public static float[] edgePanAxis(double mouseX, double mouseY, int screenW, int screenH) {
        if (screenW <= EDGE_SCROLL_MARGIN * 3 || screenH <= EDGE_SCROLL_MARGIN * 3) return new float[]{0F, 0F};
        float right = 0F, fwd = 0F;
        if (mouseX >= 0 && mouseX <= EDGE_SCROLL_MARGIN) right = -1F;
        else if (mouseX >= screenW - EDGE_SCROLL_MARGIN && mouseX <= screenW) right = 1F;
        if (mouseY >= 0 && mouseY <= EDGE_SCROLL_MARGIN) fwd = 1F;
        else if (mouseY >= screenH - EDGE_SCROLL_MARGIN && mouseY <= screenH) fwd = -1F;
        return new float[]{right, fwd};
    }

    /** Pure headless-testable minimap click -> battlefield pan offset conversion. */
    public static Vec3 minimapToPanOffset(double mx, double my, int mapX, int mapY, int mapSize, int radius) {
        if (mapSize <= 4 || radius <= 0) return Vec3.ZERO;
        double nx = Mth.clamp(((mx - mapX) / mapSize) * 2.0 - 1.0, -1.0, 1.0);
        double nz = Mth.clamp(((my - mapY) / mapSize) * 2.0 - 1.0, -1.0, 1.0);
        Vec3 off = new Vec3(nx * radius, 0.0, nz * radius);
        return off.lengthSqr() > (double) radius * radius ? off.normalize().scale(radius) : off;
    }

    /** Pure headless-testable centroid calculator for double-tap control group snap. */
    public static Vec3 computeCentroid(List<Vec3> positions) {
        if (positions == null || positions.isEmpty()) return null;
        double sx = 0, sy = 0, sz = 0;
        int n = 0;
        for (Vec3 p : positions) {
            if (p != null && Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z)) {
                sx += p.x; sy += p.y; sz += p.z; n++;
            }
        }
        return n == 0 ? null : new Vec3(sx / n, sy / n, sz / n);
    }

    public static UnitCategory categorize(Entity e) {
        if (e instanceof MilitaryVehicle v) {
            var eq = v.fieldEquipment();
            if (eq == FieldEquipment.HOWITZER) return UnitCategory.SPG;
            if (eq == FieldEquipment.AIR_DEFENCE) return UnitCategory.AA;
            if (eq == FieldEquipment.RECON_HUMVEE || v.chassisId().equals("humvee") || v.chassisId().equals("truck")) return UnitCategory.RECON;
            return UnitCategory.ARMOR;
        }
        if (e instanceof MilitarySoldier s) {
            return s.faction() == MilitaryFaction.BLACKWATCH ? UnitCategory.BLACKWATCH : UnitCategory.ARMY_INF;
        }
        return UnitCategory.ARMY_INF;
    }

    public Vec3 pivot(float partial) {
        if (minecraft == null || minecraft.player == null) return Vec3.ZERO;
        Vec3 base = minecraft.player.getPosition(partial)
                .add(0.0, minecraft.player.getEyeHeight(), 0.0)
                .add(prevPan.lerp(pan, partial));
        if (minecraft.level != null) {
            int wx = Mth.floor(base.x);
            int wz = Mth.floor(base.z);
            if (minecraft.level.hasChunkAt(new BlockPos(wx, Mth.floor(base.y), wz))) {
                int surf = minecraft.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz);
                // Pure render-frame target Y reaching skyscraper roofs cleanly; TacticalCameraController applies dt-based smoothing!
                double targetY = surf > minecraft.level.getMinBuildHeight() + 2
                        ? Mth.clamp(surf + 1.5, base.y - 16.0, minecraft.level.getMaxBuildHeight() - 8.0)
                        : base.y;
                return new Vec3(base.x, targetY, base.z);
            }
        }
        return base;
    }

    public float distance() { return distance; }
    public float orbitYaw(float partial) { return Mth.rotLerp(partial, prevOrbitYaw, orbitYaw); }
    public float pitch(float partial) { return Mth.lerp(partial, prevPitchAngle, pitchAngle); }

    private int minimapSize() { return width >= 1000 && height >= 520 ? 116 : (width >= 800 && height >= 420 ? 104 : (width >= 540 && height >= 310 ? 84 : 68)); }
    private int minimapX() { return 6; }
    private int minimapY() { return height - 48 - minimapSize() - 22; }
    private boolean showMinimapNow() { return minimapVisible && width >= 390 && height >= 236; }

    private String fitText(String text, int maxW) {
        if (maxW <= 8) return "";
        if (font.width(text) <= maxW) return text;
        int ell = font.width("…");
        return font.plainSubstrByWidth(text, Math.max(4, maxW - ell)) + "…";
    }

    @Override
    protected void init() {
        int topY = 5;
        boolean compact = width < 520;
        boolean ultraCompact = width < 380;
        int gap = ultraCompact ? 2 : 3;
        int lx = 5;
        int b1 = ultraCompact ? 46 : (compact ? 52 : 66);
        int b2 = ultraCompact ? 46 : (compact ? 52 : 66);
        int b3 = ultraCompact ? 40 : (compact ? 44 : 58);
        int b4 = ultraCompact ? 36 : (compact ? 40 : 48);
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_drone"),
                b -> TacticalCameraController.requestMilitaryDronePod()).bounds(lx, topY, b1, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_director"),
                b -> TacticalCameraController.enterDirectorDrone()).bounds(lx + b1 + gap, topY, b2, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_scoreboard"),
                b -> BattleScoreboardHud.toggle()).bounds(lx + b1 + b2 + gap * 2, topY, b3, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_bestiary"), b -> {
            TacticalCameraController.exitToFirstPerson();
            minecraft.setScreen(new FieldBestiaryScreen());
        }).bounds(lx + b1 + b2 + b3 + gap * 3, topY, b4, 18).build());

        // Top-right exit & Atlas buttons
        int rx = width - 5;
        int fpsW = ultraCompact ? 56 : (compact ? 62 : 76);
        int atlasW = ultraCompact ? 44 : (compact ? 50 : 62);
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_fps"),
                b -> onClose()).bounds(rx - fpsW, topY, fpsW, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_atlas"), b -> {
            TacticalCameraController.exitToFirstPerson();
            minecraft.setScreen(FieldDeskScreen.withZoomBack(
                    ClientSwarmCommands.cityDesk(minecraft), null, null, null,
                    TacticalCameraController::enterMilitaryRts));
        }).bounds(rx - fpsW - atlasW - gap, topY, atlasW, 18).build());

        // Right-hand Tactical Fire Support Deck — strictly below BattleScoreboardHud (y = 66+) so ZERO overlap!
        // Fold into 2x4 grid on short viewports (height < 260, e.g. 1280x720 @ guiScale=4) to clear bottom bar.
        boolean twoColSupport = height < 260;
        int sW = twoColSupport ? Math.min(64, Math.max(46, width / 7)) : (compact ? 74 : 86);
        int sY = 66;
        int sH = twoColSupport ? 14 : (height < 320 ? 14 : 15);
        int sGap = twoColSupport ? 16 : (height < 320 ? 15 : 17);
        String[][] supports = {
                {"support_artillery", "hud.blacklight.rts.strike_artillery"},
                {"support_a10", "hud.blacklight.rts.strike_a10"},
                {"support_f35", "hud.blacklight.rts.strike_f35"},
                {"support_uav", "screen.blacklight.military_rts.support_uav"},
                {"support_naval", "hud.blacklight.rts.strike_naval"},
                {"support_airdrop", "hud.blacklight.rts.strike_airdrop"},
                {"support_moab", "hud.blacklight.rts.strike_moab"},
                {"support_convoy", "screen.blacklight.military_rts.support_convoy"}
        };
        for (int i = 0; i < supports.length; i++) {
            String action = supports[i][0];
            int bx = twoColSupport
                    ? (width - 5 - (2 - (i % 2)) * sW - (i % 2 == 0 ? 3 : 0))
                    : (width - sW - 5);
            int by = twoColSupport ? (sY + (i / 2) * sGap) : (sY + i * sGap);
            addRenderableWidget(Button.builder(Component.translatable(supports[i][1]), b -> {
                armedMode = armedMode.equals(action) ? "" : action;
            }).bounds(bx, by, sW, sH).build());
        }

        // Bottom bar (y = height - 44): Left unit actions + Right 6 Combat Engineer blueprints (dynamically sized, ZERO overlap!)
        int uY = height - 44;
        int uW = compact ? 38 : 48;
        int uX = 5;
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.select_all"),
                b -> selectAllNearby()).bounds(uX, uY, uW, 17).build());
        uX += uW + 3;
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_amove"),
                b -> armedMode = "attack_move".equals(armedMode) ? "" : "attack_move").bounds(uX, uY, uW, 17).build());
        uX += uW + 3;
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.hold"),
                b -> issueHold()).bounds(uX, uY, compact ? 34 : 42, 17).build());
        uX += (compact ? 34 : 42) + 3;
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_follow"),
                b -> toggleFollowUnit()).bounds(uX, uY, compact ? 36 : 44, 17).build());
        uX += (compact ? 36 : 44) + 3;
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_map"),
                b -> minimapVisible = !minimapVisible).bounds(uX, uY, compact ? 32 : 38, 17).build());
        int leftEnd = uX + (compact ? 32 : 38) + 6;

        BlueprintKind[] kinds = BlueprintKind.values();
        int gapB = compact ? 2 : 3;
        int rightAvail = Math.max(80, (width - 5) - leftEnd);
        int bW = Math.min(64, Math.max(14, (rightAvail - (kinds.length - 1) * gapB) / kinds.length));
        int startBX = Math.max(leftEnd, width - 5 - kinds.length * bW - (kinds.length - 1) * gapB);
        for (int i = 0; i < kinds.length; i++) {
            int idx = i;
            String tag = "build:" + idx;
            addRenderableWidget(Button.builder(Component.translatable("blueprint.blacklight." + kinds[i].commandId), b -> {
                armedMode = armedMode.equals(tag) ? "" : tag;
            }).bounds(startBX + i * (bW + gapB), uY, bW, 17).build());
        }
    }

    @Override
    public void removed() {
        heldKeys.clear();
        leftDragging = rightDragging = middlePanning = false;
        if (minecraft != null && minecraft.level != null) {
            persistedLevel = minecraft.level;
            for (int i = 0; i < 4; i++) {
                persistedGroups[i].clear();
                persistedGroups[i].addAll(controlGroups[i]);
            }
            persistedYaw = orbitYaw;
            persistedPitch = pitchAngle;
            hasPersistedAngles = true;
        }
        super.removed();
    }

    private void selectAllNearby() {
        if (minecraft == null || minecraft.level == null || minecraft.player == null) return;
        selected.clear();
        for (Entity e : minecraft.level.entitiesForRendering()) {
            if (isCommandableMilitary(e) && e.distanceToSqr(minecraft.player) <= PAN_RADIUS * PAN_RADIUS) {
                selected.add(e.getId());
                if (selected.size() >= MilitaryRtsOrderPayload.MAX_UNITS) break;
            }
        }
    }

    private void issueHold() {
        if (selected.isEmpty()) return;
        MilitaryRtsOrderPayload.send("hold", BlockPos.ZERO, BlockPos.ZERO, -1, 0, new ArrayList<>(selected));
        lastOrderPos = null;
        lastOrderEntityId = -1;
    }

    private void toggleFollowUnit() {
        if (followEntityId >= 0) {
            followEntityId = -1;
            return;
        }
        if (minecraft == null || minecraft.level == null) return;
        for (int id : selected) {
            Entity e = minecraft.level.getEntity(id);
            if (isCommandableMilitary(e)) {
                followEntityId = id;
                distance = Math.min(distance, 18.0F);
                pitchAngle = clampPitch(36.0F);
                return;
            }
        }
    }

    private boolean applyPanClamped(Vec3 candidate) {
        if (minecraft == null || minecraft.level == null || minecraft.player == null || candidate == null) return false;
        Vec3 next = candidate;
        if (next.lengthSqr() > (double) PAN_RADIUS * PAN_RADIUS) next = next.normalize().scale(PAN_RADIUS);
        BlockPos bp = BlockPos.containing(minecraft.player.position().add(next));
        if (minecraft.level.hasChunkAt(bp) && minecraft.level.getWorldBorder().isWithinBounds(bp)) {
            pan = next;
            return true;
        }
        return false;
    }

    private void snapCameraToEntityIds(Set<Integer> ids) {
        if (minecraft == null || minecraft.level == null || minecraft.player == null || ids.isEmpty()) return;
        List<Vec3> pts = new ArrayList<>();
        for (int id : ids) {
            Entity e = minecraft.level.getEntity(id);
            if (isCommandableMilitary(e)) pts.add(e.position());
        }
        Vec3 c = computeCentroid(pts);
        if (c != null) {
            followEntityId = -1;
            Vec3 offset = new Vec3(c.x - minecraft.player.getX(), 0.0, c.z - minecraft.player.getZ());
            applyPanClamped(offset);
        }
    }

    public static boolean isCommandableMilitary(Entity e) {
        if (e == null || e.isRemoved()) return false;
        if (e instanceof MilitarySoldier s) return s.isAlive() && !s.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(s);
        if (e instanceof MilitaryVehicle v) return v.health() > 0 && !v.controlLocked();
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (minecraft == null || !ClientSwarmCommands.canCommand(minecraft) || !TacticalCameraController.canMilitaryRtsClient(minecraft)) {
            onClose();
            return;
        }
        if (!minecraft.isWindowActive()) {
            heldKeys.clear();
            leftDragging = rightDragging = middlePanning = false;
            rDragStart = null;
        }
        prevPan = pan;
        prevOrbitYaw = orbitYaw;
        prevPitchAngle = pitchAngle;

        // Smooth Q/E 360-degree battlefield orbit & R/F Total War pitch tilt (28°..78°)
        if (heldKeys.contains(GLFW.GLFW_KEY_Q)) orbitYaw = Mth.wrapDegrees(orbitYaw - 3.6F);
        if (heldKeys.contains(GLFW.GLFW_KEY_E)) orbitYaw = Mth.wrapDegrees(orbitYaw + 3.6F);
        if (heldKeys.contains(GLFW.GLFW_KEY_R)) pitchAngle = clampPitch(pitchAngle - 2.4F);
        if (heldKeys.contains(GLFW.GLFW_KEY_F)) pitchAngle = clampPitch(pitchAngle + 2.4F);

        float right = ((heldKeys.contains(GLFW.GLFW_KEY_D) || heldKeys.contains(GLFW.GLFW_KEY_RIGHT)) ? 1F : 0F)
                - ((heldKeys.contains(GLFW.GLFW_KEY_A) || heldKeys.contains(GLFW.GLFW_KEY_LEFT)) ? 1F : 0F);
        float fwd = ((heldKeys.contains(GLFW.GLFW_KEY_W) || heldKeys.contains(GLFW.GLFW_KEY_UP)) ? 1F : 0F)
                - ((heldKeys.contains(GLFW.GLFW_KEY_S) || heldKeys.contains(GLFW.GLFW_KEY_DOWN)) ? 1F : 0F);

        // Mouse Screen-Edge Scrolling when cursor touches viewport edge (and not dragging)
        if (edgeScrollEnabled && right == 0F && fwd == 0F && !leftDragging && !rightDragging && !middlePanning
                && minecraft.isWindowActive()
                && minecraft.getWindow().getScreenWidth() > 0 && minecraft.getWindow().getScreenHeight() > 0) {
            double scaledX = minecraft.mouseHandler.xpos() * width / minecraft.getWindow().getScreenWidth();
            double scaledY = minecraft.mouseHandler.ypos() * height / minecraft.getWindow().getScreenHeight();
            float[] edge = edgePanAxis(scaledX, scaledY, width, height);
            right = edge[0] * 0.78F;
            fwd = edge[1] * 0.78F;
        }

        if (right != 0F || fwd != 0F) {
            followEntityId = -1;
            double rad = Math.toRadians(orbitYaw);
            double speed = Math.max(1.1, distance * 0.055);
            Vec3 raw = new Vec3(-Math.cos(rad) * right - Math.sin(rad) * fwd, 0.0,
                    -Math.sin(rad) * right + Math.cos(rad) * fwd);
            if (raw.lengthSqr() > 1e-6) {
                applyPanClamped(pan.add(raw.normalize().scale(speed)));
            }
        } else if (followEntityId >= 0) {
            Entity followed = minecraft.level.getEntity(followEntityId);
            if (isCommandableMilitary(followed)) {
                Vec3 desired = new Vec3(followed.getX() - minecraft.player.getX(), 0.0, followed.getZ() - minecraft.player.getZ());
                applyPanClamped(pan.lerp(desired, 0.35));
            } else {
                followEntityId = -1;
            }
        }

        selected.removeIf(id -> !isCommandableMilitary(minecraft.level.getEntity(id)));
        for (var grp : controlGroups) {
            grp.removeIf(id -> !isCommandableMilitary(minecraft.level.getEntity(id)));
        }
        long now = minecraft.level.getGameTime();
        orderMarkers.removeIf(m -> now - m.createdTick() > 22L || now < m.createdTick());
    }

    public void capture(RenderLevelStageEvent event) {
        if (minecraft == null || minecraft.level == null) return;
        var view = event.getModelViewMatrix();
        var proj = event.getProjectionMatrix();
        eye = event.getCamera().getPosition();
        lastView = new Matrix4f(view);
        lastProj = new Matrix4f(proj);
        inverse = new Matrix4f(proj).mul(view).invert();
        unitPoints.clear();
        airPoints.clear();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (Entity e : minecraft.level.entitiesForRendering()) {
            if (isCommandableMilitary(e)) {
                Vec3 p = e.getPosition(partial).add(0.0, e.getBbHeight() * 0.65, 0.0);
                var pt = WorldHudProjection.project(view, proj, eye.x, eye.y, eye.z, p.x, p.y, p.z, width, height);
                if (pt.onScreen() && pt.y() > 28 && pt.y() < height - 48) {
                    unitPoints.put(e.getId(), pt);
                }
            } else if (e instanceof com.codex.blacklight.entity.BlackwatchHelicopter heli && heli.health() > 0) {
                Vec3 p = e.getPosition(partial).add(0.0, e.getBbHeight() * 0.75, 0.0);
                var pt = WorldHudProjection.project(view, proj, eye.x, eye.y, eye.z, p.x, p.y, p.z, width, height);
                if (pt.onScreen() && pt.y() > 28 && pt.y() < height - 48) {
                    airPoints.put(e.getId(), pt);
                }
            }
        }
    }

    private ClientSwarmCommands.Aim rayAim(double mx, double my) {
        if (inverse == null || eye == null || minecraft == null || minecraft.level == null || width <= 0 || height <= 0) {
            return new ClientSwarmCommands.Aim(-1, null);
        }
        var clip = new Vector4f((float) (2.0 * mx / width - 1.0), (float) (1.0 - 2.0 * my / height), 0.0F, 1.0F);
        inverse.transform(clip);
        if (!Float.isFinite(clip.w) || Math.abs(clip.w) < 1e-6F) {
            return new ClientSwarmCommands.Aim(-1, null);
        }
        Vec3 dir = new Vec3(clip.x / clip.w, clip.y / clip.w, clip.z / clip.w);
        double lenSq = dir.lengthSqr();
        if (!Double.isFinite(lenSq) || lenSq < 1e-8) {
            return new ClientSwarmCommands.Aim(-1, null);
        }
        return ClientSwarmCommands.aim(minecraft, eye, dir.normalize(), 150.0);
    }

    private int parseBuildIndex() {
        if (!armedMode.startsWith("build:")) return -1;
        try {
            int idx = Integer.parseInt(armedMode.substring(6));
            return (idx >= 0 && idx < BlueprintKind.values().length) ? idx : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private void recordOrderVisual(Vec3 pos, int color, boolean attack, int entityId) {
        if (minecraft == null || minecraft.level == null || pos == null) return;
        long now = minecraft.level.getGameTime();
        orderMarkers.add(new OrderMarker(pos, color, now, attack));
        if (orderMarkers.size() > 16) orderMarkers.removeFirst();
        lastOrderPos = pos;
        lastOrderEntityId = entityId;
        lastOrderDisplayUntil = now + 50L;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (minecraft == null || minecraft.level == null) return;
        long nowTick = minecraft.level.getGameTime();

        // Top tactical header bar (scoreboard renders AFTER world markers so markers never paint over it!)
        g.fill(0, 0, width, 28, 0xB80A1216);
        g.hLine(0, width - 1, 28, 0xAA3A6068);

        // Dashed march/focus lines from selected units to recent destination/target
        if (lastView != null && lastProj != null && eye != null && nowTick <= lastOrderDisplayUntil && !selected.isEmpty()) {
            Vec3 dest = lastOrderPos;
            if (lastOrderEntityId >= 0) {
                Entity t = minecraft.level.getEntity(lastOrderEntityId);
                if (t != null && t.isAlive()) dest = t.position().add(0.0, t.getBbHeight() * 0.5, 0.0);
            }
            if (dest != null) {
                var dp = WorldHudProjection.project(lastView, lastProj, eye.x, eye.y, eye.z, dest.x, dest.y, dest.z, width, height);
                if (dp.onScreen()) {
                    int dx = Math.round(dp.x()), dy = Math.round(dp.y());
                    int lineCol = lastOrderEntityId >= 0 ? 0xAAFF7068 : 0xAA6AE8B8;
                    int drawn = 0;
                    for (int id : selected) {
                        var up = unitPoints.get(id);
                        if (up == null) continue;
                        drawDashedLine(g, Math.round(up.x()), Math.round(up.y()), dx, dy, lineCol);
                        if (++drawn >= 14) break;
                    }
                }
            }
        }

        // Animated expanding ground order rings
        if (lastView != null && lastProj != null && eye != null) {
            for (var marker : orderMarkers) {
                float age = Mth.clamp((nowTick - marker.createdTick() + partial) / 22.0F, 0.0F, 1.0F);
                var p = WorldHudProjection.project(lastView, lastProj, eye.x, eye.y, eye.z,
                        marker.pos().x, marker.pos().y + 0.15, marker.pos().z, width, height);
                if (!p.onScreen()) continue;
                int px = Math.round(p.x()), py = Math.round(p.y());
                int r = Math.max(4, Math.round(5 + age * 18));
                int alpha = Math.clamp(Math.round((1.0F - age) * 230.0F), 20, 230);
                int col = (alpha << 24) | (marker.color() & 0x00FFFFFF);
                g.renderOutline(px - r, py - r / 2, r * 2, Math.max(4, r), col);
                if (marker.attack()) {
                    g.hLine(px - 6, px + 6, py, col);
                    g.vLine(px, py - 6, py + 6, col);
                }
            }
        }

        // Project friendly military unit markers & HP bars
        for (var entry : unitPoints.entrySet()) {
            Entity e = minecraft.level.getEntity(entry.getKey());
            if (e == null) continue;
            var pt = entry.getValue();
            int x = Math.round(pt.x()), y = Math.round(pt.y());
            boolean sel = selected.contains(entry.getKey());
            boolean isVeh = e instanceof MilitaryVehicle;
            boolean isWatch = (e instanceof MilitarySoldier s && s.faction() == MilitaryFaction.BLACKWATCH)
                    || (e instanceof MilitaryVehicle v && v.faction() == MilitaryFaction.BLACKWATCH);
            int accent = sel ? 0xFFFFE07A : (isWatch ? 0xFFE67A72 : (isVeh ? 0xFF72E2D8 : 0xFF8BE29E));
            int half = isVeh ? 9 : 5;
            if (sel) {
                g.renderOutline(x - half - 2, y - half - 2, (half + 2) * 2, (half + 2) * 2, 0xFFFFE07A);
                if (entry.getKey() == followEntityId) {
                    g.renderOutline(x - half - 4, y - half - 4, (half + 4) * 2, (half + 4) * 2, 0xCC70F0FF);
                }
            }
            g.fill(x - half, y - half, x + half, y - half + 2, accent);
            float hp = 1.0F, maxHp = 1.0F;
            if (e instanceof MilitarySoldier s) { hp = s.getHealth(); maxHp = Math.max(1.0F, s.getMaxHealth()); }
            else if (e instanceof MilitaryVehicle v) { hp = v.health(); maxHp = Math.max(1.0F, v.maxHealth()); }
            int barW = isVeh ? 22 : 12;
            int fillW = Math.clamp(Math.round(barW * (hp / maxHp)), 1, barW);
            g.fill(x - barW / 2, y - half - 5, x + barW / 2, y - half - 3, 0xBB101416);
            g.fill(x - barW / 2, y - half - 5, x - barW / 2 + fillW, y - half - 3, hp / maxHp > 0.4F ? 0xFF5EE896 : 0xFFFF665E);
        }

        // Project friendly airborne BlackwatchHelicopter markers & HP bars
        for (var entry : airPoints.entrySet()) {
            Entity e = minecraft.level.getEntity(entry.getKey());
            if (!(e instanceof com.codex.blacklight.entity.BlackwatchHelicopter heli) || heli.health() <= 0) continue;
            var pt = entry.getValue();
            int x = Math.round(pt.x()), y = Math.round(pt.y());
            float ratio = Mth.clamp(heli.health() / 360.0F, 0.0F, 1.0F);
            int barW = 24;
            int fillW = Math.clamp(Math.round(barW * ratio), 1, barW);
            g.fill(x - 10, y - 10, x + 10, y - 8, 0xFF7CE8FF);
            g.fill(x - barW / 2, y - 15, x + barW / 2, y - 13, 0xBB101416);
            g.fill(x - barW / 2, y - 15, x - barW / 2 + fillW, y - 13, ratio > 0.4F ? 0xFF66E8B8 : 0xFFFF665E);
        }

        // LMB Box-select rectangle
        if (leftDragging) {
            int x0 = (int) Math.min(mouseX, dragX), y0 = (int) Math.min(mouseY, dragY);
            int x1 = (int) Math.max(mouseX, dragX), y1 = (int) Math.max(mouseY, dragY);
            g.fill(x0, y0, x1, y1, 0x3072E2C2);
            g.renderOutline(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0), 0xEE98F5D4);
        }

        // RMB-drag Combined-Arms Defense Line Preview (Armor Front / Infantry Mid / SPG+AA Rear!)
        if (rightDragging && rDragStart != null && inverse != null && lastView != null && lastProj != null && eye != null
                && Math.hypot(mouseX - rDragX, mouseY - rDragY) >= 8) {
            var endGround = resolveAimGround(rayAim(mouseX, mouseY));
            if (endGround != null && !rDragStart.equals(endGround)) {
                renderCombinedArmsPreview(g, rDragStart, endGround);
            }
        }

        // Armed Fortification Blueprint Footprint Preview or Strike / Attack-Move Reticle
        if (!armedMode.isEmpty() && inverse != null && lastView != null && lastProj != null && eye != null) {
            var aim = rayAim(mouseX, mouseY);
            BlockPos aimGround = resolveAimGround(aim);
            if (aimGround != null) {
                int bIdx = parseBuildIndex();
                if (bIdx >= 0) {
                    renderBlueprintFootprintPreview(g, aimGround, BlueprintKind.values()[bIdx]);
                } else {
                    var p = WorldHudProjection.project(lastView, lastProj, eye.x, eye.y, eye.z,
                            aimGround.getX() + 0.5, aimGround.getY() + 0.4, aimGround.getZ() + 0.5, width, height);
                    if (p.onScreen()) {
                        int px = Math.round(p.x()), py = Math.round(p.y());
                        int col = "attack_move".equals(armedMode) ? 0xFFFF5E66
                                : "support_airdrop".equals(armedMode) ? 0xFF68F0A8
                                : "support_moab".equals(armedMode) ? 0xFFFF5228
                                : "support_convoy".equals(armedMode) ? 0xFFFFD860 : 0xFFFF9A56;
                        g.renderOutline(px - 14, py - 14, 28, 28, col);
                        g.hLine(px - 20, px + 20, py, col);
                        g.vLine(px, py - 20, py + 20, col);
                    }
                }
            }
        }

        // Render live Battle Scoreboard cleanly ABOVE world markers & box-select
        BattleScoreboardHud.render(g, font, width, 32,
                Component.translatable("hud.blacklight.rts.mode_military").getString());

        // Bottom-Left Clickable Tactical Minimap (M toggle)
        if (showMinimapNow()) {
            renderTacticalMinimap(g, minimapX(), minimapY(), minimapSize());
        }

        // Control Group [1..4] Badges + Selected-Unit Type Filter Cards (above bottom action bar!)
        renderControlGroupsAndTypeCards(g, mouseX, mouseY);

        // Bottom tactical status strip
        g.fill(0, height - 24, width, height, 0xCC0A1216);
        g.hLine(0, width - 1, height - 24, 0xAA3A6068);
        String rawStatus = armedMode.isEmpty()
                ? Component.translatable("screen.blacklight.military_rts.footer",
                        selected.size(), Math.round(pitchAngle),
                        Component.translatable(edgeScrollEnabled ? "options.on" : "options.off").getString()).getString()
                : Component.translatable("screen.blacklight.military_rts.armed_hint", armedLabel()).getString();
        String status = fitText(rawStatus, width - 16);
        g.drawCenteredString(font, status, width / 2, height - 16, armedMode.isEmpty() ? 0xFFCFE6EC : 0xFFFFD878);

        super.render(g, mouseX, mouseY, partial);
    }

    private void drawDashedLine(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        double dist = Math.hypot(x1 - x0, y1 - y0);
        int steps = Math.min(48, Math.max(4, (int) (dist / 6.0)));
        for (int i = 0; i <= steps; i += 2) {
            int px = x0 + (x1 - x0) * i / steps;
            int py = y0 + (y1 - y0) * i / steps;
            if (py > 28 && py < height - 48) {
                g.fill(px - 1, py - 1, px + 1, py + 1, color);
            }
        }
    }

    private void renderTacticalMinimap(GuiGraphics g, int mx, int my, int size) {
        g.fill(mx, my, mx + size, my + size, 0xCC091216);
        g.renderOutline(mx, my, size, size, 0xCC487882);
        // Subtle radar crosshair
        int cx = mx + size / 2, cy = my + size / 2;
        g.hLine(mx + 2, mx + size - 3, cy, 0x33407078);
        g.vLine(cx, my + 2, my + size - 3, 0x33407078);
        g.drawString(font, "N", cx - 2, my + 2, 0xAA9AC8D0, false);

        if (minecraft == null || minecraft.level == null || minecraft.player == null) return;
        double px = minecraft.player.getX(), pz = minecraft.player.getZ();
        double invR = (size * 0.5 - 3.0) / PAN_RADIUS;

        for (Entity e : minecraft.level.entitiesForRendering()) {
            if (e == null || e.isRemoved()) continue;
            double dx = e.getX() - px, dz = e.getZ() - pz;
            if (Math.abs(dx) > PAN_RADIUS || Math.abs(dz) > PAN_RADIUS) continue;
            int dotX = Mth.clamp(cx + (int) Math.round(dx * invR), mx + 2, mx + size - 3);
            int dotY = Mth.clamp(cy + (int) Math.round(dz * invR), my + 2, my + size - 3);
            if (isCommandableMilitary(e)) {
                boolean sel = selected.contains(e.getId());
                int col = sel ? 0xFFFFE47A : (e instanceof MilitaryVehicle ? 0xFF68E8E0 : 0xFF66E298);
                int r = e instanceof MilitaryVehicle ? 1 : 0;
                g.fill(dotX - r, dotY - r, dotX + r + 1, dotY + r + 1, col);
            } else if ((e instanceof LivingEntity living && living.isAlive() && BlacklightInfectionSystem.isInfected(living))
                    || e instanceof BlacklightHive) {
                int col = e instanceof BlacklightHive ? 0xFFFF3850 : 0xCCEE585E;
                g.fill(dotX, dotY, dotX + 1, dotY + 1, col);
            }
        }
        // Camera viewport focus rectangle + 360° camera heading cone strictly clamped inside minimap frame
        int boxR = Math.clamp(Math.round(distance * 0.14F), 4, Math.min(12, size / 4));
        int camX = Mth.clamp(cx + (int) Math.round(pan.x * invR), mx + 1 + boxR, mx + size - 2 - boxR);
        int camY = Mth.clamp(cy + (int) Math.round(pan.z * invR), my + 1 + boxR, my + size - 2 - boxR);
        double lookRad = Math.toRadians(orbitYaw);
        double fx = -Math.sin(lookRad), fz = Math.cos(lookRad);
        for (int step = 2; step <= boxR + 5; step += 2) {
            int hx = Mth.clamp(camX + (int) Math.round(fx * step), mx + 2, mx + size - 3);
            int hy = Mth.clamp(camY + (int) Math.round(fz * step), my + 2, my + size - 3);
            g.fill(hx, hy, hx + 1, hy + 1, 0xCC7CE8FF);
        }
        g.renderOutline(camX - boxR, camY - boxR, boxR * 2, boxR * 2, 0xEEFFF0A8);
    }

    private void renderControlGroupsAndTypeCards(GuiGraphics g, int mouseX, int mouseY) {
        int barY = height - 64;
        // 1. Control Group [1..4] badges on bottom-left above action bar
        int gx = 5;
        for (int i = 0; i < 4; i++) {
            int cnt = controlGroups[i].size();
            String txt = "[" + (i + 1) + "]" + (cnt > 0 ? "×" + cnt : "");
            int bw = Math.max(22, font.width(txt) + 6);
            boolean hov = mouseX >= gx && mouseX <= gx + bw && mouseY >= barY && mouseY <= barY + 15;
            int bg = cnt > 0 ? (hov ? 0xDD1F444E : 0xCC122830) : 0x8810181C;
            int border = cnt > 0 ? 0xCC68C4D4 : 0x66385058;
            g.fill(gx, barY, gx + bw, barY + 15, bg);
            g.renderOutline(gx, barY, bw, 15, border);
            g.drawString(font, txt, gx + 3, barY + 4, cnt > 0 ? 0xFFE6FAFF : 0xFF708892, false);
            gx += bw + 3;
        }

        // 2. Selected-Unit Type Filter Cards (Warcraft III style) right beside group badges
        typeCards.clear();
        if (selected.isEmpty() || minecraft == null || minecraft.level == null) return;
        Map<UnitCategory, Integer> counts = new EnumMap<>(UnitCategory.class);
        for (int id : selected) {
            Entity e = minecraft.level.getEntity(id);
            if (e != null) counts.merge(categorize(e), 1, Integer::sum);
        }
        int cx = gx + 6;
        int supportLeft = (height < 260 && 66 + 3 * 16 + 14 > barY)
                ? (width - 8 - 2 * Math.min(64, Math.max(46, width / 7)))
                : (width - 98);
        int maxX = supportLeft - 4;
        for (var entry : counts.entrySet()) {
            UnitCategory cat = entry.getKey();
            String label = Component.translatable("screen.blacklight.military_rts.cat_" + cat.id, entry.getValue()).getString();
            int cw = font.width(label) + 10;
            if (cx + cw > maxX) break;
            boolean hov = mouseX >= cx && mouseX <= cx + cw && mouseY >= barY && mouseY <= barY + 15;
            g.fill(cx, barY, cx + cw, barY + 15, hov ? 0xDD22363E : 0xCC121E24);
            g.fill(cx, barY, cx + 3, barY + 15, cat.color);
            g.renderOutline(cx, barY, cw, 15, hov ? 0xFFFFE07A : (cat.color & 0x00FFFFFF) | 0xAA000000);
            g.drawString(font, label, cx + 6, barY + 4, 0xFFF0F8FA, false);
            typeCards.add(new TypeCardRect(cat, cx, barY, cx + cw, barY + 15, entry.getValue()));
            cx += cw + 3;
        }
    }

    private String armedLabel() {
        int bIdx = parseBuildIndex();
        if (bIdx >= 0) {
            return Component.translatable("blueprint.blacklight." + BlueprintKind.values()[bIdx].commandId).getString();
        }
        return switch (armedMode) {
            case "attack_move" -> Component.translatable("screen.blacklight.military_rts.btn_amove").getString();
            case "support_artillery" -> Component.translatable("hud.blacklight.rts.strike_artillery").getString();
            case "support_a10" -> Component.translatable("hud.blacklight.rts.strike_a10").getString();
            case "support_f35" -> Component.translatable("hud.blacklight.rts.strike_f35").getString();
            case "support_uav" -> Component.translatable("screen.blacklight.military_rts.support_uav").getString();
            case "support_naval" -> Component.translatable("hud.blacklight.rts.strike_naval").getString();
            case "support_airdrop" -> Component.translatable("hud.blacklight.rts.strike_airdrop").getString();
            case "support_moab" -> Component.translatable("hud.blacklight.rts.strike_moab").getString();
            case "support_convoy" -> Component.translatable("screen.blacklight.military_rts.support_convoy").getString();
            default -> armedMode;
        };
    }

    private void renderCombinedArmsPreview(GuiGraphics g, BlockPos start, BlockPos end) {
        List<Integer> armor = new ArrayList<>(), inf = new ArrayList<>(), sup = new ArrayList<>();
        for (int id : selected) {
            Entity e = minecraft.level.getEntity(id);
            if (e instanceof MilitarySoldier) inf.add(id);
            else if (e instanceof MilitaryVehicle v) {
                var eq = v.fieldEquipment();
                if (eq == FieldEquipment.HOWITZER || eq == FieldEquipment.AIR_DEFENCE || v.chassisId().equals("truck")) sup.add(id);
                else armor.add(id);
            }
        }
        var slots = MilitaryRtsServer.planCombinedArmsLine(start, end, armor, inf, sup);
        int[][] prevByEchelon = new int[3][];
        int legendX = -1, legendY = -1;
        for (var slot : slots) {
            var p = WorldHudProjection.project(lastView, lastProj, eye.x, eye.y, eye.z,
                    slot.pos().getX() + 0.5, slot.pos().getY() + 0.35, slot.pos().getZ() + 0.5, width, height);
            if (!p.onScreen()) continue;
            int x = Math.round(p.x()), y = Math.round(p.y());
            int eIdx = slot.echelon().ordinal();
            int col = switch (slot.echelon()) {
                case ARMOR_FRONT -> 0xFFFFD066;
                case INFANTRY_MID -> 0xFF5CE89A;
                case SUPPORT_REAR -> 0xFF66D8FF;
            };
            if (prevByEchelon[eIdx] != null) {
                drawDashedLine(g, prevByEchelon[eIdx][0], prevByEchelon[eIdx][1], x, y, (col & 0x00FFFFFF) | 0x99000000);
            }
            prevByEchelon[eIdx] = new int[]{x, y};
            int r = slot.echelon() == MilitaryRtsServer.Echelon.ARMOR_FRONT ? 4 : 3;
            g.fill(x - r, y - r, x + r, y + r, col);
            g.renderOutline(x - r - 1, y - r - 1, r * 2 + 2, r * 2 + 2, 0xEE0B1216);
            if (legendX < 0) { legendX = x; legendY = y; }
        }
        if (legendX >= 0) {
            String leg = Component.translatable("screen.blacklight.military_rts.echelon_legend").getString();
            int lw = font.width(leg) + 10;
            int lx = Mth.clamp(legendX - lw / 2, 6, Math.max(6, width - lw - 6));
            int ly = Mth.clamp(legendY - 20, 32, Math.max(32, height - 80));
            g.fill(lx, ly, lx + lw, ly + 12, 0xCC0A1216);
            g.renderOutline(lx, ly, lw, 12, 0xAA68A8B8);
            g.drawString(font, leg, lx + 5, ly + 2, 0xFFE6F4F8, false);
        }
    }

    private void renderBlueprintFootprintPreview(GuiGraphics g, BlockPos center, BlueprintKind kind) {
        int x0 = center.getX() - kind.widthX / 2;
        int z0 = center.getZ() - kind.depthZ / 2;
        int y = center.getY() + 1;
        boolean inRange = minecraft.player != null
                && minecraft.player.position().distanceToSqr(center.getX(), center.getY(), center.getZ())
                <= MilitaryRtsServer.MAX_BUILD_RANGE * MilitaryRtsServer.MAX_BUILD_RANGE;
        int col = inRange ? 0xEE5CE89C : 0xEEFF5E5E;
        int[][] corners = {{x0, z0}, {x0 + kind.widthX, z0}, {x0 + kind.widthX, z0 + kind.depthZ}, {x0, z0 + kind.depthZ}};
        int[] px = new int[4], py = new int[4];
        for (int i = 0; i < 4; i++) {
            var p = WorldHudProjection.project(lastView, lastProj, eye.x, eye.y, eye.z, corners[i][0], y, corners[i][1], width, height);
            if (!p.onScreen()) return;
            px[i] = Math.round(p.x());
            py[i] = Math.round(p.y());
        }
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            int steps = Math.max(4, (int) (Math.hypot(px[j] - px[i], py[j] - py[i]) / 4));
            for (int s = 0; s <= steps; s++) {
                int dx = px[i] + (px[j] - px[i]) * s / steps;
                int dy = py[i] + (py[j] - py[i]) * s / steps;
                g.fill(dx - 1, dy - 1, dx + 1, dy + 1, col);
            }
        }
        int cx = (px[0] + px[2]) / 2, cy = (py[0] + py[2]) / 2;
        g.drawCenteredString(font, Component.translatable("blueprint.blacklight." + kind.commandId).getString()
                + " (" + kind.widthX + "×" + kind.depthZ + ")", cx, cy - 4, col);
    }

    /** Always resolves a valid ground BlockPos even when the ray lands directly on a Hive, Tank, or Soldier! */
    private BlockPos resolveAimGround(ClientSwarmCommands.Aim aim) {
        if (aim == null) return null;
        if (aim.ground() != null) return aim.ground();
        if (aim.entity() >= 0 && minecraft != null && minecraft.level != null) {
            Entity target = minecraft.level.getEntity(aim.entity());
            if (target != null) return target.blockPosition();
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;

        // 1. Check Clickable Minimap (LMB jump camera / RMB order reinforcement)
        if (showMinimapNow()) {
            int mx = minimapX(), my = minimapY(), ms = minimapSize();
            if (x >= mx && x <= mx + ms && y >= my && y <= my + ms) {
                Vec3 offset = minimapToPanOffset(x, y, mx, my, ms, PAN_RADIUS);
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    followEntityId = -1;
                    applyPanClamped(offset);
                } else if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && !selected.isEmpty()
                        && minecraft != null && minecraft.level != null && minecraft.player != null) {
                    int wx = Mth.floor(minecraft.player.getX() + offset.x);
                    int wz = Mth.floor(minecraft.player.getZ() + offset.z);
                    BlockPos probe = new BlockPos(wx, minecraft.player.blockPosition().getY(), wz);
                    if (minecraft.level.hasChunkAt(probe) && minecraft.level.getWorldBorder().isWithinBounds(probe)) {
                        int wy = minecraft.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz);
                        BlockPos dest = new BlockPos(wx, wy, wz);
                        MilitaryRtsOrderPayload.send("attack_move", dest, dest, -1, 0, new ArrayList<>(selected));
                        recordOrderVisual(dest.getCenter(), 0xFF70F0C2, false, -1);
                    }
                }
                return true;
            }
        }

        // 2. Check Control Group Badges [1..4] & Unit Type Filter Cards
        int barY = height - 64;
        if (y >= barY && y <= barY + 15) {
            int gx = 5;
            for (int i = 0; i < 4; i++) {
                int cnt = controlGroups[i].size();
                String txt = "[" + (i + 1) + "]" + (cnt > 0 ? "×" + cnt : "");
                int bw = Math.max(22, font.width(txt) + 6);
                if (x >= gx && x <= gx + bw && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    activateControlGroup(i, hasControlDown());
                    return true;
                }
                gx += bw + 3;
            }
            for (var card : typeCards) {
                if (x >= card.x0() && x <= card.x1() && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && minecraft != null && minecraft.level != null) {
                    if (hasShiftDown()) {
                        selected.removeIf(id -> {
                            Entity e = minecraft.level.getEntity(id);
                            return e != null && categorize(e) == card.category();
                        });
                    } else {
                        selected.removeIf(id -> {
                            Entity e = minecraft.level.getEntity(id);
                            return e == null || categorize(e) != card.category();
                        });
                    }
                    return true;
                }
            }
        }

        if (y < 28 || y > height - 46) return false;
        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            middlePanning = true;
            followEntityId = -1;
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (!armedMode.isEmpty()) {
                var aim = rayAim(x, y);
                BlockPos aimGround = resolveAimGround(aim);
                if (aimGround != null || ("attack_move".equals(armedMode) && aim.entity() >= 0)) {
                    int bIdx = parseBuildIndex();
                    if (bIdx >= 0 && aimGround != null) {
                        MilitaryRtsOrderPayload.send("build_site", aimGround, aimGround, -1, bIdx, List.of());
                        recordOrderVisual(aimGround.getCenter(), 0xFF5CE89C, false, -1);
                    } else if ("attack_move".equals(armedMode)) {
                        if (!selected.isEmpty()) {
                            Entity target = (aim.entity() >= 0 && minecraft != null && minecraft.level != null)
                                    ? minecraft.level.getEntity(aim.entity()) : null;
                            if (target instanceof LivingEntity living && (BlacklightInfectionSystem.isInfected(living) || living instanceof BlacklightHive)) {
                                MilitaryRtsOrderPayload.send("attack", living.blockPosition(), living.blockPosition(), living.getId(), 0, new ArrayList<>(selected));
                                recordOrderVisual(living.position(), 0xFFFF6860, true, living.getId());
                            } else if (aimGround != null) {
                                MilitaryRtsOrderPayload.send("attack_move", aimGround, aimGround, aim.entity(), 0, new ArrayList<>(selected));
                                recordOrderVisual(aimGround.getCenter(), 0xFFFF6860, true, -1);
                            }
                        }
                    } else if (aimGround != null) {
                        MilitaryRtsOrderPayload.send(armedMode, aimGround, aimGround, aim.entity(), 0, List.of());
                        int vCol = "support_airdrop".equals(armedMode) ? 0xFF68F0A8
                                : "support_moab".equals(armedMode) ? 0xFFFF5228
                                : "support_convoy".equals(armedMode) ? 0xFFFFD860 : 0xFFFF9A56;
                        recordOrderVisual(aimGround.getCenter(), vCol, true, aim.entity());
                    }
                    if (!hasShiftDown()) armedMode = "";
                }
                return true;
            }
            leftDragging = true;
            dragX = x;
            dragY = y;
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            if (!armedMode.isEmpty()) {
                armedMode = "";
                return true;
            }
            var aim = rayAim(x, y);
            if (!selected.isEmpty() && aim.entity() >= 0 && minecraft != null && minecraft.level != null) {
                Entity target = minecraft.level.getEntity(aim.entity());
                if (target instanceof LivingEntity living && (BlacklightInfectionSystem.isInfected(living) || living instanceof BlacklightHive)) {
                    MilitaryRtsOrderPayload.send("attack", living.blockPosition(), living.blockPosition(), living.getId(), 0, new ArrayList<>(selected));
                    recordOrderVisual(living.position(), 0xFFFF5E66, true, living.getId());
                    return true;
                }
            }
            BlockPos startGround = resolveAimGround(aim);
            if (startGround != null) {
                rightDragging = true;
                rDragX = x;
                rDragY = y;
                rDragStart = startGround;
                return true;
            }
        }
        return false;
    }

    private void activateControlGroup(int idx, boolean assign) {
        if (assign) {
            controlGroups[idx].clear();
            controlGroups[idx].addAll(selected);
            return;
        }
        if (controlGroups[idx].isEmpty()) return;
        long nowMs = System.currentTimeMillis();
        boolean doubleTap = idx == lastGroupTap && nowMs - lastGroupTapMs <= 360L;
        lastGroupTap = idx;
        lastGroupTapMs = nowMs;
        selected.clear();
        selected.addAll(controlGroups[idx]);
        if (doubleTap) {
            snapCameraToEntityIds(selected);
        }
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (middlePanning && button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            middlePanning = false;
            return true;
        }
        if (leftDragging && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            leftDragging = false;
            if (!hasShiftDown()) selected.clear();
            boolean box = Math.hypot(x - dragX, y - dragY) >= 6.0;
            if (box) {
                double x0 = Math.min(x, dragX), x1 = Math.max(x, dragX);
                double y0 = Math.min(y, dragY), y1 = Math.max(y, dragY);
                for (var entry : unitPoints.entrySet()) {
                    var pt = entry.getValue();
                    if (pt.x() >= x0 && pt.x() <= x1 && pt.y() >= y0 && pt.y() <= y1) {
                        selected.add(entry.getKey());
                        if (selected.size() >= MilitaryRtsOrderPayload.MAX_UNITS) break;
                    }
                }
                lastClickUnitId = -1;
            } else {
                int bestId = -1;
                double bestD2 = 18.0 * 18.0;
                for (var entry : unitPoints.entrySet()) {
                    double dx = entry.getValue().x() - x, dy = entry.getValue().y() - y;
                    double d2 = dx * dx + dy * dy;
                    if (d2 < bestD2) { bestD2 = d2; bestId = entry.getKey(); }
                }
                if (bestId >= 0) {
                    long nowMs = System.currentTimeMillis();
                    boolean doubleClick = bestId == lastClickUnitId && nowMs - lastClickMs <= 360L;
                    lastClickUnitId = bestId;
                    lastClickMs = nowMs;
                    Entity clicked = minecraft != null && minecraft.level != null ? minecraft.level.getEntity(bestId) : null;
                    if (!hasShiftDown() && doubleClick && clicked != null) {
                        // Double-click unit -> select ALL visible friendly units of the same tactical category on screen!
                        UnitCategory targetCat = categorize(clicked);
                        for (int id : unitPoints.keySet()) {
                            Entity cand = minecraft.level.getEntity(id);
                            if (cand != null && categorize(cand) == targetCat) {
                                selected.add(id);
                                if (selected.size() >= MilitaryRtsOrderPayload.MAX_UNITS) break;
                            }
                        }
                    } else {
                        if (hasShiftDown() && !selected.add(bestId)) selected.remove(bestId);
                        else selected.add(bestId);
                    }
                } else {
                    lastClickUnitId = -1;
                }
            }
            return true;
        }
        if (rightDragging && button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            rightDragging = false;
            if (!selected.isEmpty() && rDragStart != null) {
                BlockPos endAimGround = resolveAimGround(rayAim(x, y));
                BlockPos endGround = (Math.hypot(x - rDragX, y - rDragY) >= 8.0 && endAimGround != null)
                        ? endAimGround : rDragStart;
                MilitaryRtsOrderPayload.send("formation_line", rDragStart, endGround, -1, 0, new ArrayList<>(selected));
                Vec3 mid = rDragStart.getCenter().lerp(endGround.getCenter(), 0.5);
                recordOrderVisual(mid, 0xFF70F0C2, false, -1);
            }
            rDragStart = null;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (middlePanning && button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            if (hasShiftDown()) {
                // Shift + Middle-Drag: smooth tactical map pan
                double rad = Math.toRadians(orbitYaw);
                double scale = Math.max(0.16, distance * 0.009);
                double right = -dx * scale;
                double fwd = dy * scale;
                Vec3 delta = new Vec3(-Math.cos(rad) * right - Math.sin(rad) * fwd, 0.0,
                        -Math.sin(rad) * right + Math.cos(rad) * fwd);
                applyPanClamped(pan.add(delta));
            } else {
                // Plain Middle-Drag (hold scroll wheel + drag): smooth Total War 360° orbit yaw + pitch tilt!
                orbitYaw = Mth.wrapDegrees(orbitYaw + (float) dx * 0.45F);
                pitchAngle = clampPitch(pitchAngle + (float) dy * 0.35F);
            }
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horiz, double vert) {
        // Horizontal scroll wheel (trackpad / tilt wheel) or Alt + Scroll: 360° orbit rotation!
        if (Math.abs(horiz) > 0.01) {
            orbitYaw = Mth.wrapDegrees(orbitYaw + (float) horiz * 14.0F);
            if (Math.abs(vert) <= 0.01) return true;
        }
        if (hasAltDown() && Math.abs(vert) > 0.01) {
            orbitYaw = Mth.wrapDegrees(orbitYaw - (float) vert * 14.0F);
            return true;
        }
        // Ctrl + Scroll: smooth camera pitch tilt (18° street-level action .. 82° overhead tactical)
        if (hasControlDown() && Math.abs(vert) > 0.01) {
            pitchAngle = clampPitch(pitchAngle - (float) vert * 6.0F);
            return true;
        }
        float step = distance > 42.0F ? 5.5F : 3.2F;
        if (vert < 0 && distance >= MAX_DIST - 0.5F) {
            if (++zoomOutEdgeTicks >= 2) {
                zoomOutEdgeTicks = 0;
                TacticalCameraController.exitToFirstPerson();
                minecraft.setScreen(FieldDeskScreen.withZoomBack(
                        ClientSwarmCommands.cityDesk(minecraft), null, null, null,
                        TacticalCameraController::enterMilitaryRts));
                return true;
            }
        } else {
            zoomOutEdgeTicks = 0;
        }
        distance = Mth.clamp(distance - (float) vert * step, MIN_DIST, MAX_DIST);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (!armedMode.isEmpty()) { armedMode = ""; return true; }
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_TAB) { BattleScoreboardHud.toggle(); return true; }
        if (key == GLFW.GLFW_KEY_SPACE) { followEntityId = -1; pan = prevPan = Vec3.ZERO; return true; }
        if (key == GLFW.GLFW_KEY_M) { minimapVisible = !minimapVisible; return true; }
        if (key == GLFW.GLFW_KEY_B) { edgeScrollEnabled = !edgeScrollEnabled; return true; }
        if (key == GLFW.GLFW_KEY_V) { toggleFollowUnit(); return true; }
        if (key == GLFW.GLFW_KEY_A && hasControlDown()) { selectAllNearby(); return true; }
        if (key == GLFW.GLFW_KEY_X) {
            armedMode = "attack_move".equals(armedMode) ? "" : "attack_move";
            return true;
        }
        if (key == GLFW.GLFW_KEY_H) { issueHold(); return true; }
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_4) {
            activateControlGroup(key - GLFW.GLFW_KEY_1, hasControlDown());
            return true;
        }
        if (key == GLFW.GLFW_KEY_W || key == GLFW.GLFW_KEY_S || key == GLFW.GLFW_KEY_A || key == GLFW.GLFW_KEY_D
                || key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN || key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT
                || key == GLFW.GLFW_KEY_Q || key == GLFW.GLFW_KEY_E
                || key == GLFW.GLFW_KEY_R || key == GLFW.GLFW_KEY_F) {
            heldKeys.add(key);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean keyReleased(int key, int scan, int mods) {
        return heldKeys.remove(key) || super.keyReleased(key, scan, mods);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) {}

    @Override
    public void onClose() {
        heldKeys.clear();
        TacticalCameraController.exitToFirstPerson();
    }
}
