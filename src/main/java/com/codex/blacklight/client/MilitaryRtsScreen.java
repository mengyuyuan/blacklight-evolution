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
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

/**
 * Full 3D Military Commander RTS Screen (surpassing Reign of Nether / RTS Building / Bilibili RTS mods):
 *  - Smooth WASD/Arrows/MMB pan (128m), Q/E 360° orbit rotation, wheel zoom (10-92m -> Futian 4-Layer Atlas)
 *  - LMB click & drag box-select friendly Army/Marines/Blackwatch squads & armored vehicles
 *  - Ctrl+1..4 control groups, Ctrl+A select all, Space recenter
 *  - RMB move / RMB-drag Combined-Arms Defense Line (Armor front / Infantry mid / SPG+AA rear) / RMB Focus Fire
 *  - Live RTS Combat Engineer Fortification Placement (MG Bunker / Checkpoint / Field Hospital / Evac Camp) with footprint preview
 *  - Right-hand Tactical Strike Deck (145m Curved Artillery / A-10C Strafe / F-35A JDAM / MQ-9 UAV / DDG-79 Naval)
 *  - Toggleable top Battle Scoreboard HUD ("斗蛐蛐") + 1-click switch to Drone Pod / Free Director / First-Person
 */
public final class MilitaryRtsScreen extends LiveCommandScreen {
    private static final int PAN_RADIUS = 128;
    private static final float MIN_DIST = 10.0F;
    private static final float MAX_DIST = 92.0F;

    private final Set<Integer> selected = new LinkedHashSet<>();
    @SuppressWarnings("unchecked")
    private final Set<Integer>[] controlGroups = new Set[]{new HashSet<>(), new HashSet<>(), new HashSet<>(), new HashSet<>()};
    private final Set<Integer> heldKeys = new HashSet<>();
    private final Map<Integer, WorldHudProjection.Point> unitPoints = new HashMap<>();

    private Vec3 pan = Vec3.ZERO;
    private Vec3 prevPan = Vec3.ZERO;
    private float orbitYaw;
    private float prevOrbitYaw;
    private float distance = 34.0F;
    private int zoomOutEdgeTicks;

    private Matrix4f inverse, lastView, lastProj;
    private Vec3 eye;

    private boolean leftDragging, rightDragging, middlePanning;
    private double dragX, dragY, rDragX, rDragY;
    private BlockPos rDragStart;

    // Armed mode: "" = normal, "build:0..3" = Combat Engineer blueprint, "support_artillery" / "support_a10" / "support_f35" / "support_uav" / "support_naval"
    private String armedMode = "";

    public MilitaryRtsScreen(float initialYaw) {
        super(Component.translatable("screen.blacklight.military_rts.title"));
        this.orbitYaw = this.prevOrbitYaw = initialYaw;
    }

    public Vec3 pivot(float partial) {
        if (minecraft == null || minecraft.player == null) return Vec3.ZERO;
        return minecraft.player.getPosition(partial)
                .add(0.0, minecraft.player.getEyeHeight(), 0.0)
                .add(prevPan.lerp(pan, partial));
    }

    public float distance() { return distance; }
    public float orbitYaw(float partial) { return Mth.rotLerp(partial, prevOrbitYaw, orbitYaw); }

    @Override
    protected void init() {
        int topY = 6;
        // Top-left mode switcher strip
        int lx = 6;
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_drone"),
                b -> TacticalCameraController.requestMilitaryDronePod()).bounds(lx, topY, 68, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_director"),
                b -> TacticalCameraController.enterDirectorDrone()).bounds(lx + 72, topY, 68, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_scoreboard"),
                b -> BattleScoreboardHud.toggle()).bounds(lx + 144, topY, 60, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_bestiary"), b -> {
            TacticalCameraController.exitToFirstPerson();
            minecraft.setScreen(new FieldBestiaryScreen());
        }).bounds(lx + 208, topY, 48, 18).build());

        // Top-right exit & Atlas buttons
        int rx = width - 6;
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_fps"),
                b -> onClose()).bounds(rx - 74, topY, 74, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.btn_atlas"), b -> {
            TacticalCameraController.exitToFirstPerson();
            minecraft.setScreen(new FieldDeskScreen(ClientSwarmCommands.cityDesk(minecraft), null, null, null));
        }).bounds(rx - 142, topY, 64, 18).build());

        // Right-hand Tactical Fire Support Deck
        int sX = width - 92;
        int sY = 48;
        String[][] supports = {
                {"support_artillery", "hud.blacklight.rts.strike_artillery"},
                {"support_a10", "hud.blacklight.rts.strike_a10"},
                {"support_f35", "hud.blacklight.rts.strike_f35"},
                {"support_uav", "screen.blacklight.military_rts.support_uav"},
                {"support_naval", "hud.blacklight.rts.strike_naval"}
        };
        for (int i = 0; i < supports.length; i++) {
            String action = supports[i][0];
            addRenderableWidget(Button.builder(Component.translatable(supports[i][1]), b -> {
                armedMode = armedMode.equals(action) ? "" : action;
            }).bounds(sX, sY + i * 22, 86, 18).build());
        }

        // Bottom-right Live Combat Engineer Fortification Deck (4 real blueprints!)
        BlueprintKind[] kinds = BlueprintKind.values();
        int bY = height - 46;
        int bW = 74;
        int startBX = width - 6 - kinds.length * (bW + 3);
        for (int i = 0; i < kinds.length; i++) {
            int idx = i;
            String tag = "build:" + idx;
            addRenderableWidget(Button.builder(Component.translatable("blueprint.blacklight." + kinds[i].commandId), b -> {
                armedMode = armedMode.equals(tag) ? "" : tag;
            }).bounds(startBX + i * (bW + 3), bY, bW, 18).build());
        }

        // Bottom-left quick unit actions
        int uY = height - 46;
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.select_all"),
                b -> selectAllNearby()).bounds(6, uY, 54, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.hold"),
                b -> issueHold()).bounds(64, uY, 48, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.military_rts.recenter"), b -> {
            pan = prevPan = Vec3.ZERO;
        }).bounds(116, uY, 54, 18).build());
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
    }

    public static boolean isCommandableMilitary(Entity e) {
        if (e == null || e.isRemoved()) return false;
        if (e instanceof MilitarySoldier s) return s.isAlive() && !BlacklightInfectionSystem.isInfected(s);
        if (e instanceof MilitaryVehicle v) return v.health() > 0 && !v.controlLocked();
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (minecraft == null || minecraft.level == null || minecraft.player == null) {
            onClose();
            return;
        }
        prevPan = pan;
        prevOrbitYaw = orbitYaw;

        // Smooth Q/E 360-degree battlefield orbit rotation
        if (heldKeys.contains(GLFW.GLFW_KEY_Q)) orbitYaw = Mth.wrapDegrees(orbitYaw - 3.6F);
        if (heldKeys.contains(GLFW.GLFW_KEY_E)) orbitYaw = Mth.wrapDegrees(orbitYaw + 3.6F);

        int right = ((heldKeys.contains(GLFW.GLFW_KEY_D) || heldKeys.contains(GLFW.GLFW_KEY_RIGHT)) ? 1 : 0)
                - ((heldKeys.contains(GLFW.GLFW_KEY_A) || heldKeys.contains(GLFW.GLFW_KEY_LEFT)) ? 1 : 0);
        int fwd = ((heldKeys.contains(GLFW.GLFW_KEY_W) || heldKeys.contains(GLFW.GLFW_KEY_UP)) ? 1 : 0)
                - ((heldKeys.contains(GLFW.GLFW_KEY_S) || heldKeys.contains(GLFW.GLFW_KEY_DOWN)) ? 1 : 0);
        if (right != 0 || fwd != 0) {
            double rad = Math.toRadians(orbitYaw);
            double speed = Math.max(1.1, distance * 0.055);
            Vec3 delta = new Vec3(-Math.cos(rad) * right - Math.sin(rad) * fwd, 0.0,
                    -Math.sin(rad) * right + Math.cos(rad) * fwd).normalize().scale(speed);
            Vec3 next = pan.add(delta);
            if (next.lengthSqr() > PAN_RADIUS * PAN_RADIUS) next = next.normalize().scale(PAN_RADIUS);
            BlockPos bp = BlockPos.containing(minecraft.player.position().add(next));
            if (minecraft.level.hasChunkAt(bp) && minecraft.level.getWorldBorder().isWithinBounds(bp)) {
                pan = next;
            }
        }
        selected.removeIf(id -> !isCommandableMilitary(minecraft.level.getEntity(id)));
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
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (Entity e : minecraft.level.entitiesForRendering()) {
            if (!isCommandableMilitary(e)) continue;
            Vec3 p = e.getPosition(partial).add(0.0, e.getBbHeight() * 0.65, 0.0);
            var pt = WorldHudProjection.project(view, proj, eye.x, eye.y, eye.z, p.x, p.y, p.z, width, height);
            if (pt.onScreen() && pt.y() > 26 && pt.y() < height - 50) {
                unitPoints.put(e.getId(), pt);
            }
        }
    }

    private ClientSwarmCommands.Aim rayAim(double mx, double my) {
        if (inverse == null || eye == null || minecraft == null) return new ClientSwarmCommands.Aim(-1, null);
        var clip = new Vector4f((float) (2.0 * mx / width - 1.0), (float) (1.0 - 2.0 * my / height), 0.0F, 1.0F);
        inverse.transform(clip);
        Vec3 dir = new Vec3(clip.x / clip.w, clip.y / clip.w, clip.z / clip.w).normalize();
        return ClientSwarmCommands.aim(minecraft, eye, dir, 150.0);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (minecraft == null || minecraft.level == null) return;

        // Top tactical header bar & live Battle Scoreboard
        g.fill(0, 0, width, 28, 0xB80A1216);
        g.hLine(0, width - 1, 28, 0xAA3A6068);
        BattleScoreboardHud.render(g, font, width, 32,
                Component.translatable("hud.blacklight.rts.mode_military").getString());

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
            }
            g.fill(x - half, y - half, x + half, y - half + 2, accent);
            // Compact HP bar
            float hp = 1.0F, maxHp = 1.0F;
            if (e instanceof MilitarySoldier s) { hp = s.getHealth(); maxHp = Math.max(1.0F, s.getMaxHealth()); }
            else if (e instanceof MilitaryVehicle v) { hp = v.health(); maxHp = Math.max(1.0F, v.maxHealth()); }
            int barW = isVeh ? 22 : 12;
            int fillW = Math.clamp(Math.round(barW * (hp / maxHp)), 1, barW);
            g.fill(x - barW / 2, y - half - 5, x + barW / 2, y - half - 3, 0xBB101416);
            g.fill(x - barW / 2, y - half - 5, x - barW / 2 + fillW, y - half - 3, hp / maxHp > 0.4F ? 0xFF5EE896 : 0xFFFF665E);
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
            var endGround = rayAim(mouseX, mouseY).ground();
            if (endGround != null && !rDragStart.equals(endGround)) {
                renderCombinedArmsPreview(g, rDragStart, endGround);
            }
        }

        // Armed Fortification Blueprint Footprint Preview or Strike Target Reticle
        if (!armedMode.isEmpty() && inverse != null && lastView != null && lastProj != null && eye != null) {
            var aim = rayAim(mouseX, mouseY);
            if (aim.ground() != null) {
                if (armedMode.startsWith("build:")) {
                    int idx = Integer.parseInt(armedMode.substring(6));
                    BlueprintKind[] kinds = BlueprintKind.values();
                    if (idx >= 0 && idx < kinds.length) {
                        renderBlueprintFootprintPreview(g, aim.ground(), kinds[idx]);
                    }
                } else {
                    var p = WorldHudProjection.project(lastView, lastProj, eye.x, eye.y, eye.z,
                            aim.ground().getX() + 0.5, aim.ground().getY() + 0.4, aim.ground().getZ() + 0.5, width, height);
                    if (p.onScreen()) {
                        int px = Math.round(p.x()), py = Math.round(p.y());
                        g.renderOutline(px - 14, py - 14, 28, 28, 0xFFFF8260);
                        g.hLine(px - 20, px + 20, py, 0xCCFF8260);
                        g.vLine(px, py - 20, py + 20, 0xCCFF8260);
                    }
                }
            }
        }

        // Bottom tactical status strip
        g.fill(0, height - 24, width, height, 0xCC0A1216);
        g.hLine(0, width - 1, height - 24, 0xAA3A6068);
        String status = armedMode.isEmpty()
                ? Component.translatable("screen.blacklight.military_rts.footer", selected.size()).getString()
                : Component.translatable("screen.blacklight.military_rts.armed_hint", armedLabel()).getString();
        g.drawCenteredString(font, status, width / 2, height - 16, armedMode.isEmpty() ? 0xFFCFE6EC : 0xFFFFD878);

        super.render(g, mouseX, mouseY, partial);
    }

    private String armedLabel() {
        if (armedMode.startsWith("build:")) {
            int idx = Integer.parseInt(armedMode.substring(6));
            BlueprintKind[] kinds = BlueprintKind.values();
            if (idx >= 0 && idx < kinds.length) {
                return Component.translatable("blueprint.blacklight." + kinds[idx].commandId).getString();
            }
        }
        return armedMode;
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
        for (var slot : slots) {
            var p = WorldHudProjection.project(lastView, lastProj, eye.x, eye.y, eye.z,
                    slot.pos().getX() + 0.5, slot.pos().getY() + 0.35, slot.pos().getZ() + 0.5, width, height);
            if (!p.onScreen()) continue;
            int x = Math.round(p.x()), y = Math.round(p.y());
            int col = switch (slot.echelon()) {
                case ARMOR_FRONT -> 0xFFFFD066;
                case INFANTRY_MID -> 0xFF70F0C2;
                case SUPPORT_REAR -> 0xFF88B8FF;
            };
            g.fill(x - 3, y - 3, x + 3, y + 3, col);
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

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (y < 28 || y > height - 24) return false;
        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            middlePanning = true;
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (!armedMode.isEmpty()) {
                var aim = rayAim(x, y);
                if (aim.ground() != null) {
                    if (armedMode.startsWith("build:")) {
                        int idx = Integer.parseInt(armedMode.substring(6));
                        MilitaryRtsOrderPayload.send("build_site", aim.ground(), aim.ground(), -1, idx, List.of());
                    } else {
                        MilitaryRtsOrderPayload.send(armedMode, aim.ground(), aim.ground(), aim.entity(), 0, List.of());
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
            if (aim.entity() >= 0 && minecraft != null && minecraft.level != null) {
                Entity target = minecraft.level.getEntity(aim.entity());
                if (target instanceof LivingEntity living && (BlacklightInfectionSystem.isInfected(living) || living instanceof BlacklightHive)) {
                    MilitaryRtsOrderPayload.send("attack", living.blockPosition(), living.blockPosition(), living.getId(), 0, new ArrayList<>(selected));
                    return true;
                }
            }
            if (aim.ground() != null) {
                rightDragging = true;
                rDragX = x;
                rDragY = y;
                rDragStart = aim.ground();
                return true;
            }
        }
        return false;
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
            } else {
                int bestId = -1;
                double bestD2 = 18.0 * 18.0;
                for (var entry : unitPoints.entrySet()) {
                    double dx = entry.getValue().x() - x, dy = entry.getValue().y() - y;
                    double d2 = dx * dx + dy * dy;
                    if (d2 < bestD2) { bestD2 = d2; bestId = entry.getKey(); }
                }
                if (bestId >= 0) selected.add(bestId);
            }
            return true;
        }
        if (rightDragging && button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            rightDragging = false;
            if (!selected.isEmpty() && rDragStart != null) {
                var endAim = rayAim(x, y);
                BlockPos endGround = (Math.hypot(x - rDragX, y - rDragY) >= 8.0 && endAim.ground() != null)
                        ? endAim.ground() : rDragStart;
                MilitaryRtsOrderPayload.send("formation_line", rDragStart, endGround, -1, 0, new ArrayList<>(selected));
            }
            rDragStart = null;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (middlePanning && button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            double rad = Math.toRadians(orbitYaw);
            double scale = Math.max(0.16, distance * 0.009);
            double right = -dx * scale;
            double fwd = dy * scale;
            Vec3 delta = new Vec3(-Math.cos(rad) * right - Math.sin(rad) * fwd, 0.0,
                    -Math.sin(rad) * right + Math.cos(rad) * fwd);
            Vec3 next = pan.add(delta);
            if (next.lengthSqr() > PAN_RADIUS * PAN_RADIUS) next = next.normalize().scale(PAN_RADIUS);
            pan = next;
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horiz, double vert) {
        float step = distance > 42.0F ? 5.0F : 3.0F;
        if (vert < 0 && distance >= MAX_DIST - 0.5F) {
            if (++zoomOutEdgeTicks >= 2) {
                zoomOutEdgeTicks = 0;
                TacticalCameraController.exitToFirstPerson();
                minecraft.setScreen(new FieldDeskScreen(ClientSwarmCommands.cityDesk(minecraft), null, null, null));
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
        if (key == GLFW.GLFW_KEY_SPACE) { pan = prevPan = Vec3.ZERO; return true; }
        if (key == GLFW.GLFW_KEY_A && hasControlDown()) { selectAllNearby(); return true; }
        if (key == GLFW.GLFW_KEY_H) { issueHold(); return true; }
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_4) {
            int idx = key - GLFW.GLFW_KEY_1;
            if (hasControlDown()) {
                controlGroups[idx].clear();
                controlGroups[idx].addAll(selected);
            } else if (!controlGroups[idx].isEmpty()) {
                selected.clear();
                selected.addAll(controlGroups[idx]);
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_W || key == GLFW.GLFW_KEY_S || key == GLFW.GLFW_KEY_A || key == GLFW.GLFW_KEY_D
                || key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN || key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT
                || key == GLFW.GLFW_KEY_Q || key == GLFW.GLFW_KEY_E) {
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
