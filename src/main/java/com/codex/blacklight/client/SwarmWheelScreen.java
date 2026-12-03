package com.codex.blacklight.client;

import com.codex.blacklight.city.CommandAccess;
import com.codex.blacklight.network.SwarmCommandPayload;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * Non-pausing RTS radial command wheel mirroring PowerWheelScreen's tactile feel.
 * Hold COMMAND_WHEEL to open, flick mouse or scroll to pick, release key to dispatch.
 * Press Tab to flip between Swarm Combat and Officer Tactics when wearing an officer disguise.
 */
public final class SwarmWheelScreen extends Screen {
    public record Slot(String id, String langKey, int accent) {
        public String descKey() { return langKey + ".desc"; }
    }

    public static final List<Slot> SWARM_SLOTS = List.of(
            new Slot("smart_order", "wheel.blacklight.rts.smart_order", 0xFFFF8E7A),
            new Slot("charge_all", "wheel.blacklight.rts.charge_all", 0xFFFF665E),
            new Slot("hold", "wheel.blacklight.rts.hold", 0xFFFFD087),
            new Slot("follow", "wheel.blacklight.rts.follow", 0xFF8CE8C6),
            new Slot("stance_delegate", "wheel.blacklight.rts.delegate", 0xFFF2B249),
            new Slot("next_group", "wheel.blacklight.rts.next_group", 0xFFC5B0E8),
            new Slot("open_flyer_proj", "wheel.blacklight.rts.flyer_proj", 0xFFFF728A),
            new Slot("open_tactical", "wheel.blacklight.rts.overhead", 0xFF8BE0E6)
    );

    public static final List<Slot> OFFICER_SLOTS = List.of(
            new Slot("open_military_rts", "wheel.blacklight.rts.military_rts", 0xFF7AE8B8),
            new Slot("open_drone_pod", "wheel.blacklight.rts.drone_pod", 0xFF8AE2FF),
            new Slot("officer_gunship", "wheel.blacklight.rts.gunship", 0xFF9BE8CC),
            new Slot("officer_strike", "wheel.blacklight.rts.strike", 0xFFFFB27A),
            new Slot("officer_divert", "wheel.blacklight.rts.divert", 0xFFF0D484),
            new Slot("open_atlas", "wheel.blacklight.rts.atlas", 0xFF8BE0E6),
            new Slot("open_army", "wheel.blacklight.rts.army", 0xFFB8DCA8),
            new Slot("open_tactical", "wheel.blacklight.rts.overhead", 0xFFE8B498)
    );

    private final KeyMapping binding;
    private final ClientSwarmCommands.Aim capturedAim;
    private boolean officerAvailable;
    private boolean officerPage;
    private boolean scrollSelection;
    private double scrollAnchorX = Double.NaN, scrollAnchorY = Double.NaN;
    private boolean submitted;
    private int selected = -1;
    private Button swarmTabBtn, officerTabBtn;

    SwarmWheelScreen(KeyMapping binding, ClientSwarmCommands.Aim aim, boolean officerAvailable, boolean startOfficerPage) {
        super(Component.translatable("wheel.blacklight.rts.title"));
        this.binding = binding;
        this.capturedAim = aim;
        this.officerAvailable = officerAvailable;
        this.officerPage = officerAvailable && startOfficerPage;
    }

    /** Pure angle-to-sector mapping (12 o'clock = slot 0, clockwise), shared with offline unit tests. */
    public static int sector(double dx, double dy, float inner, float outer, int count) {
        if (count <= 0) return -1;
        double r = Math.hypot(dx, dy);
        if (r < inner || r > outer) return -1;
        double angle = Math.atan2(dy, dx) + Math.PI / 2.0;
        if (angle < 0) angle += Math.PI * 2.0;
        double step = Math.PI * 2.0 / count;
        int idx = (int) Math.floor((angle + step * 0.5) / step) % count;
        return Math.floorMod(idx, count);
    }

    public record LabelLayout(float labelRadius, float textScale, int maxFontWidth, float chordPx) {}

    /** Pure radial label layout guaranteeing non-overlapping adjacent sector labels across GUI scales (including guiScale=4). */
    public static LabelLayout labelLayout(float outer, int count) {
        float labelRadius = outer * 0.74F;
        int sectors = Math.max(3, count);
        float chordPx = (float) (2.0 * labelRadius * Math.sin(Math.PI / sectors));
        float textScale = outer < 88.0F ? Math.clamp(outer / 88.0F, 0.72F, 1.0F) : 1.0F;
        float maxScreenPx = Math.max(18.0F, chordPx - 8.0F);
        int maxFontWidth = Math.max(20, (int) Math.floor(maxScreenPx / textScale));
        return new LabelLayout(labelRadius, textScale, maxFontWidth, chordPx);
    }

    /** Pure non-overlapping vertical anchor for the plain-language action description banner directly below the wheel rim. */
    public static int descriptionBannerY(int cy, float outer, int height) {
        int belowRim = cy + (int) Math.ceil(outer) + 6;
        return Math.min(belowRim, height - 20);
    }

    private List<Slot> activeSlots() {
        return officerPage ? OFFICER_SLOTS : SWARM_SLOTS;
    }

    @Override protected void init() {
        swarmTabBtn = officerTabBtn = null;
        if (officerAvailable) {
            int bw = Math.min(132, (width - 28) / 2);
            swarmTabBtn = addRenderableWidget(Button.builder(Component.translatable("wheel.blacklight.rts.tab_swarm"), b -> {
                officerPage = false;
                selected = -1;
            }).bounds(width / 2 - bw - 4, 8, bw, 18).build());
            officerTabBtn = addRenderableWidget(Button.builder(Component.translatable("wheel.blacklight.rts.tab_officer"), b -> {
                officerPage = true;
                selected = -1;
            }).bounds(width / 2 + 4, 8, bw, 18).build());
        }
    }

    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) {}
    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() {
        if (minecraft == null || !ClientSwarmCommands.canCommand(minecraft)) {
            onClose();
            return;
        }
        if (officerAvailable && !CommandAccess.wearingOfficer(minecraft.player)) {
            officerAvailable = false;
            officerPage = false;
            selected = -1;
            if (swarmTabBtn != null) swarmTabBtn.visible = swarmTabBtn.active = false;
            if (officerTabBtn != null) officerTabBtn.visible = officerTabBtn.active = false;
        }
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (minecraft == null || minecraft.player == null) return;
        var slots = activeSlots();
        int count = slots.size();
        int cx = width / 2, cy = height / 2;
        float outer = Math.min(126, Math.min(width * 0.34F, height * 0.32F));
        float inner = outer * 0.40F;
        if (!scrollSelection) {
            if (officerAvailable && mouseY <= 30) {
                selected = -1;
            } else {
                selected = sector(mouseX - cx, mouseY - cy, inner, outer + 18, count);
            }
        }
        g.fill(0, 0, width, height, 0x58060A0E);
        g.flush();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var mesh = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        var matrix = g.pose().last().pose();

        int activeFill = officerPage ? 0xEF2D5C54 : 0xEF733239;
        int idleFill = officerPage ? 0xE218282B : 0xE2241F26;
        int idleEdge = officerPage ? 0xEB4E7A76 : 0xEB725055;
        for (int slot = 0; slot < count; slot++) {
            boolean hot = slot == selected;
            int fill = hot ? activeFill : idleFill;
            int edge = hot ? slots.get(slot).accent() : idleEdge;
            double middle = -Math.PI / 2.0 + slot * Math.PI * 2.0 / count;
            double span = Math.PI / count - 0.032;
            for (int j = 0; j < 18; j++) {
                double a = middle - span + 2.0 * span * j / 18.0;
                double b = middle - span + 2.0 * span * (j + 1) / 18.0;
                float ax = (float) Math.cos(a), ay = (float) Math.sin(a);
                float bx = (float) Math.cos(b), by = (float) Math.sin(b);
                vertex(mesh, matrix, cx + ax * inner, cy + ay * inner, fill);
                vertex(mesh, matrix, cx + ax * outer, cy + ay * outer, fill);
                vertex(mesh, matrix, cx + bx * outer, cy + by * outer, fill);
                vertex(mesh, matrix, cx + ax * inner, cy + ay * inner, fill);
                vertex(mesh, matrix, cx + bx * outer, cy + by * outer, fill);
                vertex(mesh, matrix, cx + bx * inner, cy + by * inner, fill);
                float rim = outer - 2.4F;
                vertex(mesh, matrix, cx + ax * rim, cy + ay * rim, edge);
                vertex(mesh, matrix, cx + ax * outer, cy + ay * outer, edge);
                vertex(mesh, matrix, cx + bx * outer, cy + by * outer, edge);
                vertex(mesh, matrix, cx + ax * rim, cy + ay * rim, edge);
                vertex(mesh, matrix, cx + bx * outer, cy + by * outer, edge);
                vertex(mesh, matrix, cx + bx * rim, cy + by * rim, edge);
            }
        }
        for (int n = 0; n < 48; n++) {
            double a = n * Math.PI / 24.0, b = (n + 1) * Math.PI / 24.0;
            float radius = inner - 2.0F;
            vertex(mesh, matrix, cx, cy, officerPage ? 0xED131F22 : 0xED1A151B);
            vertex(mesh, matrix, cx + radius * (float) Math.cos(a), cy + radius * (float) Math.sin(a), officerPage ? 0xE925393B : 0xE932262C);
            vertex(mesh, matrix, cx + radius * (float) Math.cos(b), cy + radius * (float) Math.sin(b), officerPage ? 0xE925393B : 0xE932262C);
        }
        BufferUploader.drawWithShader(mesh.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();

        var layout = labelLayout(outer, count);
        float maxSectorPx = Math.max(18.0F, layout.chordPx() - 6.0F);
        float wedgeInnerR = Math.max(inner + 4.0F, layout.labelRadius() - 5.0F);
        float verticalSpanPx = (float) (2.0 * wedgeInnerR * Math.sin(Math.max(0.12, Math.PI / count - 0.032))) - 6.0F;
        for (int slot = 0; slot < count; slot++) {
            var entry = slots.get(slot);
            double angle = -Math.PI / 2.0 + slot * Math.PI * 2.0 / count;
            int sx = cx + Math.round((float) Math.cos(angle) * layout.labelRadius());
            int sy = cy + Math.round((float) Math.sin(angle) * layout.labelRadius());
            String text = Component.translatable(entry.langKey()).getString();
            int rawW = Math.max(1, font.width(text));
            boolean verticalWedge = slot == 0 || (count % 2 == 0 && slot == count / 2);
            float slotMaxPx = verticalWedge ? Math.max(18.0F, Math.min(maxSectorPx, verticalSpanPx)) : maxSectorPx;
            float drawScale = rawW * layout.textScale() <= slotMaxPx
                    ? layout.textScale()
                    : Math.clamp(slotMaxPx / rawW, 0.54F, layout.textScale());
            int effectiveLimit = Math.max(16, (int) Math.floor(slotMaxPx / drawScale + 1e-3F));
            String fitted = rawW <= effectiveLimit ? text : font.plainSubstrByWidth(text, Math.max(8, effectiveLimit - font.width("…"))) + "…";
            int color = slot == selected ? 0xFFFFF8EE : 0xFFD9D0CC;
            g.pose().pushPose();
            g.pose().translate(sx, sy, 0);
            g.pose().scale(drawScale, drawScale, 1.0F);
            g.drawCenteredString(font, fitted, 0, -4, color);
            g.pose().popPose();
            if (slot == selected) {
                g.fill(sx - 8, sy + 7, sx + 8, sy + 9, entry.accent());
            }
        }

        if (officerAvailable) {
            int bw = Math.min(132, (width - 28) / 2);
            int left = officerPage ? cx + 4 : cx - bw - 4;
            g.fill(left, 26, left + bw, 28, officerPage ? 0xFF8BE0E6 : 0xFFE85A55);
        }

        int hubMaxW = Math.max(20, (int) (inner * 1.42F));
        if (selected < 0) {
            var state = ClientSwarmCommands.lastState();
            int squad = Math.clamp(ClientSwarmCommands.group, 1, 4);
            int live = 0;
            if (state != null) {
                for (var m : state.members()) if (m.group() == squad) live++;
            }
            String head = officerPage
                    ? Component.translatable("wheel.blacklight.rts.tab_officer").getString()
                    : Component.translatable("wheel.blacklight.rts.squad_badge", squad, live).getString();
            String cancelTxt = Component.translatable("wheel.blacklight.rts.cancel").getString();
            float headScale = font.width(head) > hubMaxW ? Math.clamp((float) hubMaxW / font.width(head), 0.48F, 1.0F) : 1.0F;
            float cancelScale = font.width(cancelTxt) > hubMaxW ? Math.clamp((float) hubMaxW / font.width(cancelTxt), 0.48F, 1.0F) : 1.0F;
            g.pose().pushPose();
            g.pose().translate(cx, cy - 5, 0);
            g.pose().scale(headScale, headScale, 1.0F);
            g.drawCenteredString(font, head, 0, -4, officerPage ? 0xFF9BE8CC : 0xFFFFC6A5);
            g.pose().popPose();
            g.pose().pushPose();
            g.pose().translate(cx, cy + 7, 0);
            g.pose().scale(cancelScale, cancelScale, 1.0F);
            g.drawCenteredString(font, cancelTxt, 0, -4, 0xFFAFA7A4);
            g.pose().popPose();
        } else {
            var entry = slots.get(selected);
            var name = Component.translatable(entry.langKey());
            float hubScale = inner < 38.0F ? Math.clamp(inner / 38.0F, 0.68F, 1.0F) : 1.0F;
            int wrapW = Math.max(30, (int) (hubMaxW / hubScale));
            var lines = font.split(name, wrapW);
            g.pose().pushPose();
            g.pose().translate(cx, cy, 0);
            g.pose().scale(hubScale, hubScale, 1.0F);
            int y = -lines.size() * 5;
            for (var line : lines) {
                g.drawCenteredString(font, line, 0, y, 0xFFFFF5EA);
                y += 10;
            }
            g.fill(-14, y + 1, 14, y + 2, entry.accent());
            g.pose().popPose();
        }

        int descY = descriptionBannerY(cy, outer, height);
        boolean drewDesc = false;
        if (selected >= 0) {
            var entry = slots.get(selected);
            String desc = Component.translatable(entry.descKey()).getString();
            if (!desc.isEmpty()) {
                int maxBannerW = Math.max(120, width - 20);
                int pad = 12;
                int bw = Math.min(maxBannerW, Math.max(168, font.width(desc) + pad * 2));
                int bx = cx - bw / 2;
                g.fill(bx, descY, bx + bw, descY + 16, 0xE612171D);
                g.fill(bx, descY, bx + 2, descY + 16, entry.accent());
                g.fill(bx + bw - 2, descY, bx + bw, descY + 16, entry.accent());
                g.hLine(bx, bx + bw - 1, descY, 0x90485662);
                g.hLine(bx, bx + bw - 1, descY + 15, 0x90485662);
                String fittedDesc = font.width(desc) <= bw - 12 ? desc : font.plainSubstrByWidth(desc, Math.max(20, bw - 18)) + "…";
                g.drawCenteredString(font, fittedDesc, cx, descY + 4, 0xFFF3ECE6);
                drewDesc = true;
            }
        }

        Component keyMsg = binding != null ? binding.getTranslatedKeyMessage() : Component.literal("V");
        var hint = officerAvailable
                ? Component.translatable("wheel.blacklight.rts.hint_dual", keyMsg)
                : Component.translatable("wheel.blacklight.rts.hint", keyMsg);
        int hintY = drewDesc ? descY + 19 : Math.min(height - 28, cy + (int) outer + 8);
        if (hintY + 9 <= height - 2) {
            String hintStr = hint.getString();
            int maxPillW = Math.max(60, width - 16);
            String fittedHint = font.width(hintStr) <= maxPillW - 14
                    ? hintStr
                    : font.plainSubstrByWidth(hintStr, Math.max(16, maxPillW - 20)) + "…";
            int pillW = Math.min(maxPillW, font.width(fittedHint) + 14);
            int pillX = cx - pillW / 2;
            int pillY = hintY - 2;
            g.fill(pillX, pillY, pillX + pillW, pillY + 13, 0xCC0F141A);
            g.renderOutline(pillX, pillY, pillW, 13, 0x66485662);
            g.drawCenteredString(font, fittedHint, cx, hintY, 0xFFD8D0CB);
        }
        super.render(g, mouseX, mouseY, partial);
    }

    private static void vertex(BufferBuilder b, Matrix4f m, float x, float y, int color) {
        b.addVertex(m, x, y, 0).setColor(color);
    }

    private void confirm() {
        if (!submitted && selected >= 0 && minecraft != null && minecraft.player != null) {
            submitted = true;
            var slot = activeSlots().get(selected);
            dispatchSlot(slot.id());
            return;
        }
        onClose();
    }

    private void dispatchSlot(String id) {
        if (minecraft == null || minecraft.player == null) { onClose(); return; }
        int grp = Math.clamp(ClientSwarmCommands.group, 1, 4);
        switch (id) {
            case "smart_order" -> {
                onClose();
                ClientSwarmCommands.dispatchSmartPing(minecraft, capturedAim, false);
            }
            case "charge_all" -> {
                SwarmCommandPayload.send("charge_all", grp, capturedAim.entity(), capturedAim.ground(), List.of());
                onClose();
            }
            case "hold" -> {
                SwarmCommandPayload.send("hold", grp, -1, capturedAim.ground(), List.of());
                onClose();
            }
            case "follow" -> {
                SwarmCommandPayload.send("follow", grp, -1, null, List.of());
                onClose();
            }
            case "stance_delegate" -> {
                var pos = capturedAim.ground() != null ? capturedAim.ground() : minecraft.player.blockPosition();
                SwarmCommandPayload.send("stance_delegate", grp, -1, pos, List.of());
                onClose();
            }
            case "next_group" -> {
                ClientSwarmCommands.requestNextSquad();
                onClose();
            }
            case "open_flyer_proj" -> {
                onClose();
                TacticalCameraController.requestFlyerProjection();
            }
            case "open_military_rts" -> {
                TacticalCameraController.enterMilitaryRts();
                if (minecraft.screen == this) onClose();
            }
            case "open_drone_pod" -> {
                onClose();
                TacticalCameraController.requestMilitaryDronePod();
            }
            case "open_tactical" -> {
                var screen = new SwarmCommandScreen(capturedAim, null, false);
                screen.openDirectlyOverhead();
                minecraft.setScreen(screen);
            }
            case "officer_gunship", "officer_strike", "officer_divert" -> {
                var pos = capturedAim.ground() != null ? capturedAim.ground() : minecraft.player.blockPosition();
                SwarmCommandPayload.send(id, grp, capturedAim.entity(), pos, List.of());
                onClose();
            }
            case "open_atlas" -> minecraft.setScreen(new FieldDeskScreen(ClientSwarmCommands.cityDesk(minecraft), null, null, null));
            case "open_army" -> minecraft.setScreen(new FieldDeskScreen(SwarmReservePanel.Desk.ARMY, null, null, null));
            default -> onClose();
        }
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            onClose();
            return true;
        }
        if (super.mouseClicked(mx, my, button)) {
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && selected >= 0) {
            confirm();
            return true;
        }
        return false;
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        if (binding != null && binding.matchesMouse(button)) {
            confirm();
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0) return false;
        scrollSelection = true;
        scrollAnchorX = x;
        scrollAnchorY = y;
        int n = activeSlots().size();
        selected = selected < 0 ? (vertical > 0 ? n - 1 : 0) : Math.floorMod(selected + (vertical > 0 ? -1 : 1), n);
        return true;
    }

    @Override public void mouseMoved(double x, double y) {
        if (scrollSelection) {
            if (!Double.isFinite(scrollAnchorX) || Math.hypot(x - scrollAnchorX, y - scrollAnchorY) >= 6.0) {
                scrollSelection = false;
            }
        }
        super.mouseMoved(x, y);
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_TAB && officerAvailable) {
            officerPage = !officerPage;
            selected = -1;
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean keyReleased(int key, int scan, int mods) {
        if (binding != null && binding.matches(key, scan)) {
            confirm();
            return true;
        }
        return super.keyReleased(key, scan, mods);
    }
}
