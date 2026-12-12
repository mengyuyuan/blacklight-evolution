package com.codex.blacklight.client.screen;

import com.codex.blacklight.client.BlacklightUi;
import com.codex.blacklight.client.SkillBindings;
import com.codex.blacklight.disguise.DisguiseIdentity;
import com.codex.blacklight.disguise.DisguiseLibrary;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.network.DisguiseSelectPayload;
import com.codex.blacklight.network.DisguiseTogglePayload;
import com.codex.blacklight.network.PowerSelectPayload;
import com.codex.blacklight.power.BiomassSystem;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.neoforge.network.PacketDistributor;

/** X-only morph choices with quick favorite sectors. Supports mouse direction + scroll selection. */
public final class MorphWheelScreen extends Screen {
    public static final int MAX_WHEEL_FAVORITES = 4;
    private static final int SEGMENTS = 40;
    private static final int HUB_SEGMENTS = 48;

    public record FavoriteSlot(int libraryIndex, DisguiseIdentity identity) {}

    private final KeyMapping binding;
    private List<FavoriteSlot> favorites = List.of();
    private DisguiseLibrary librarySnapshot = DisguiseLibrary.EMPTY;
    private int selected = -1;
    private boolean scrollSelection;
    private boolean submitted;
    private int ageTicks;

    public MorphWheelScreen(KeyMapping binding) {
        super(Component.translatable("screen.blacklight.morph_wheel"));
        this.binding = binding;
    }

    /** Pure sector-angle resolver: 0 = Top, clockwise around circle, -1 = Deadzone. */
    public static int sectorForOffset(double dx, double dy, float deadzone) {
        return sectorForOffset(dx, dy, deadzone, 3);
    }

    public static int sectorForOffset(double dx, double dy, float deadzone, int sectorCount) {
        int count = Math.max(1, sectorCount);
        if (!Double.isFinite(dx) || !Double.isFinite(dy)) return -1;
        double dz = Math.max(0.0D, deadzone);
        if (dx * dx + dy * dy < dz * dz) return -1;
        double tau = Math.PI * 2.0D;
        double sectorAngle = tau / count;
        double shifted = Math.atan2(dy, dx) + Math.PI / 2.0D + sectorAngle * 0.5D;
        shifted = ((shifted % tau) + tau) % tau;
        return Math.floorMod((int) Math.floor(shifted / sectorAngle), count);
    }

    public static List<FavoriteSlot> collectFavorites(DisguiseLibrary library, int maxCount) {
        if (library == null || maxCount <= 0) return List.of();
        List<DisguiseIdentity> ids = library.identities();
        List<FavoriteSlot> out = new ArrayList<>(Math.min(maxCount, ids.size()));
        for (int i = 0; i < ids.size(); i++) {
            DisguiseIdentity entry = ids.get(i);
            if (!entry.type().isBlank() && entry.profile().favorite()) {
                out.add(new FavoriteSlot(i, entry));
                if (out.size() >= maxCount) break;
            }
        }
        return List.copyOf(out);
    }

    private void refreshFavorites() {
        if (minecraft == null || minecraft.player == null) {
            librarySnapshot = DisguiseLibrary.EMPTY;
            favorites = List.of();
            selected = 1;
            return;
        }
        librarySnapshot = minecraft.player.getData(ModAttachments.DISGUISE_LIBRARY);
        DisguiseIdentity prevFav = (selected >= 3 && selected - 3 < favorites.size())
                ? favorites.get(selected - 3).identity()
                : null;
        if (BiomassSystem.active(minecraft.player)) {
            favorites = List.of();
            selected = 1;
            return;
        }
        favorites = collectFavorites(librarySnapshot, MAX_WHEEL_FAVORITES);
        if (prevFav != null) {
            int restored = -1;
            for (int i = 0; i < favorites.size(); i++) {
                if (favorites.get(i).identity().matchesAppearance(prevFav)) {
                    restored = 3 + i;
                    break;
                }
            }
            selected = restored >= 0 ? restored : Mth.clamp(selected, 0, sectorCount() - 1);
        }
    }

    private int sectorCount() {
        return 3 + favorites.size();
    }

    @Override
    protected void init() {
        super.init();
        refreshFavorites();
        if (selected < 0 && minecraft != null && minecraft.player != null) {
            if (BiomassSystem.active(minecraft.player)) {
                selected = 1;
            } else if (minecraft.player.getData(ModAttachments.DISGUISE_IDENTITY).valid()) {
                selected = 0;
            } else {
                selected = 2;
            }
        } else if (selected < 0) {
            selected = 1;
        }
        selected = Mth.clamp(selected, 0, sectorCount() - 1);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int x, int y, float partial) {
    }

    private boolean enabled(int slot) {
        if (minecraft == null || minecraft.player == null) return false;
        var slime = BiomassSystem.state(minecraft.player);
        if (slime.active()) return slot == 1 && slime.recallable();
        if (slot == 2) return true;
        if (slot >= 3) return slot - 3 < favorites.size();
        return slot == 0
                ? minecraft.player.getData(ModAttachments.DISGUISE_IDENTITY).valid()
                : minecraft.player.getData(ModAttachments.PLAYER_STATE).hasUnlocked(PowerForm.BIOMASS);
    }

    private Component shortLabel(int slot) {
        if (minecraft == null || minecraft.player == null) {
            return Component.translatable("screen.blacklight.morph_codex");
        }
        if (slot >= 3 && slot - 3 < favorites.size()) {
            return Component.literal("★ " + favorites.get(slot - 3).identity().displayName().getString());
        }
        return switch (slot) {
            case 0 -> Component.translatable(DisguiseSystem.active(minecraft.player)
                    ? "screen.blacklight.morph_disguise_off"
                    : "screen.blacklight.morph_disguise_on");
            case 1 -> Component.translatable(BiomassSystem.active(minecraft.player)
                    ? "screen.blacklight.morph_recall"
                    : "power.blacklight.biomass");
            default -> Component.translatable("screen.blacklight.morph_codex");
        };
    }

    private String subtitle(int slot) {
        if (minecraft == null || minecraft.player == null) return "";
        if (slot >= 3 && slot - 3 < favorites.size()) {
            DisguiseIdentity favId = favorites.get(slot - 3).identity();
            DisguiseIdentity active = minecraft.player.getData(ModAttachments.DISGUISE_IDENTITY);
            if (DisguiseSystem.active(minecraft.player) && active.valid() && active.matchesAppearance(favId)) {
                return Component.translatable("screen.blacklight.morph_active").getString();
            }
            return Component.translatable("screen.blacklight.morph_quick_fav").getString();
        }
        if (slot == 0) {
            DisguiseIdentity id = minecraft.player.getData(ModAttachments.DISGUISE_IDENTITY);
            return id.valid() ? id.displayName().getString()
                    : Component.translatable("screen.blacklight.morph_empty_gene").getString();
        }
        if (slot == 1) {
            if (BiomassSystem.active(minecraft.player)) {
                return Component.translatable("screen.blacklight.morph_active").getString();
            }
            return Component.translatable(enabled(1)
                    ? "screen.blacklight.morph_ready"
                    : "screen.blacklight.morph_locked").getString();
        }
        int count = librarySnapshot.identities().size();
        return Component.translatable("screen.blacklight.morph_codex_count", count).getString();
    }

    @Override
    public void tick() {
        ageTicks++;
        if (minecraft == null || minecraft.player == null || !minecraft.player.isAlive()
                || !minecraft.player.getData(ModAttachments.PLAYER_STATE).isPrototypeMode()
                || minecraft.player.getData(ModAttachments.CONSUMING) || !minecraft.isWindowActive()) {
            onClose();
            return;
        }
        refreshFavorites();
        selected = Mth.clamp(selected, 0, sectorCount() - 1);
        if (!SkillBindings.down(binding)) {
            confirm();
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        if (minecraft == null || minecraft.player == null) return;
        if (selected < 0) init();
        refreshFavorites();
        int count = sectorCount();
        selected = Mth.clamp(selected, 0, count - 1);

        float raw = Mth.clamp((ageTicks + partial) / 4.0F, 0.0F, 1.0F);
        float ease = 1.0F - (1.0F - raw) * (1.0F - raw);
        float scale = 0.86F + 0.14F * ease;

        int cx = width / 2;
        int cy = height / 2;
        float maxOuter = count > 4 ? 132.0F : 120.0F;
        float baseOuter = Math.min(maxOuter, Math.min(width * 0.36F, height * 0.34F)) * scale;
        float inner = baseOuter * (count > 4 ? 0.38F : 0.43F);

        if (!scrollSelection) {
            int hovered = sectorForOffset(mx - cx, my - cy, inner * 0.82F, count);
            if (hovered >= 0) {
                selected = hovered;
            }
        }

        g.fill(0, 0, width, height, 0x7806070B);
        g.flush();

        float pulse = 0.5F + 0.5F * Mth.sin((ageTicks + partial) * 0.22F);
        int selectedRim = lerpArgb(0xFFE0454C, 0xFFFF7A70, pulse);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            var mesh = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            var matrix = g.pose().last().pose();

            // Soft radial vignette halo behind the wheel
            float haloR = baseOuter + 14.0F;
            for (int n = 0; n < HUB_SEGMENTS; n++) {
                double a = n * Math.PI * 2.0D / HUB_SEGMENTS;
                double b = (n + 1) * Math.PI * 2.0D / HUB_SEGMENTS;
                vertex(mesh, matrix, cx, cy, 0x880B080D);
                vertex(mesh, matrix, cx + haloR * (float) Math.cos(a), cy + haloR * (float) Math.sin(a), 0x000B080D);
                vertex(mesh, matrix, cx + haloR * (float) Math.cos(b), cy + haloR * (float) Math.sin(b), 0x000B080D);
            }

            // Dynamic layered sector arcs (3 core + up to 4 pinned favorites)
            double sectorAngle = Math.PI * 2.0D / count;
            double span = sectorAngle * 0.5D - (count >= 6 ? 0.032D : 0.050D);
            int arcSegs = Math.max(18, SEGMENTS / Math.max(1, count - 2));
            for (int slot = 0; slot < count; slot++) {
                boolean available = enabled(slot);
                boolean isSel = slot == selected;
                boolean isFavSlot = slot >= 3;
                float segOuter = isSel ? baseOuter + 5.0F : baseOuter;
                int innerCol = isSel
                        ? (available ? (isFavSlot ? 0xEE4A3318 : 0xEE4A1B24) : 0xE02A2228)
                        : (available ? (isFavSlot ? 0xE0221C16 : 0xE017181F) : 0xD4121318);
                int outerCol = isSel
                        ? (available ? (isFavSlot ? 0xF48A6228 : 0xF48E2836) : 0xE63D2B31)
                        : (available ? (isFavSlot ? 0xE833291E : 0xE824262F) : 0xDC191A20);
                int rimCol = isSel
                        ? (available ? (isFavSlot ? 0xFFFFD166 : (slot == 1 && BiomassSystem.active(minecraft.player) ? 0xFFE8BF84 : selectedRim)) : 0xCC704B52)
                        : (available ? (isFavSlot ? 0xD88F713F : 0xD868474E) : 0xAA35363E);
                int collarCol = isSel && available ? (isFavSlot ? 0xE8FFD166 : 0xE8F16D61) : 0xB83C343A;

                double middle = -Math.PI / 2.0D + slot * sectorAngle;
                for (int j = 0; j < arcSegs; j++) {
                    double a = middle - span + 2.0D * span * j / arcSegs;
                    double b = middle - span + 2.0D * span * (j + 1) / arcSegs;
                    float ax = (float) Math.cos(a), ay = (float) Math.sin(a);
                    float bx = (float) Math.cos(b), by = (float) Math.sin(b);

                    // Radial gradient sector fill
                    quad(mesh, matrix, cx, cy, ax, ay, bx, by, inner, segOuter, innerCol, outerCol);
                    // Outer glowing accent rim
                    quad(mesh, matrix, cx, cy, ax, ay, bx, by, segOuter - 2.6F, segOuter, rimCol, rimCol);
                    // Inner collar highlight
                    quad(mesh, matrix, cx, cy, ax, ay, bx, by, inner, inner + 1.5F, collarCol, collarCol);
                }
            }

            // Double-ringed obsidian center hub
            float hubR = inner - 2.5F;
            for (int n = 0; n < HUB_SEGMENTS; n++) {
                double a = n * Math.PI * 2.0D / HUB_SEGMENTS;
                double b = (n + 1) * Math.PI * 2.0D / HUB_SEGMENTS;
                float ax = (float) Math.cos(a), ay = (float) Math.sin(a);
                float bx = (float) Math.cos(b), by = (float) Math.sin(b);
                vertex(mesh, matrix, cx, cy, 0xF6111015);
                vertex(mesh, matrix, cx + ax * hubR, cy + ay * hubR, 0xF21F1B24);
                vertex(mesh, matrix, cx + bx * hubR, cy + by * hubR, 0xF21F1B24);
                int hubRim = enabled(selected) ? 0xE8D1424A : 0xAA4A3C42;
                quad(mesh, matrix, cx, cy, ax, ay, bx, by, hubR - 1.4F, hubR, hubRim, hubRim);
            }
            BufferUploader.drawWithShader(mesh.buildOrThrow());
        } finally {
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }

        // Sector icons & concise clamped labels
        boolean showSectorSub = !(baseOuter < 80.0F && count >= 6);
        float baseRadial = baseOuter * (count >= 6 ? 0.71F : 0.72F);
        int chordW = Math.max(24, (int) (2.0D * baseRadial * Math.sin(Math.PI / count) - 6.0D));
        int maxTextW = Math.min(chordW, Math.max(24, (int) (baseOuter * (count >= 6 ? 0.50F : 0.72F))));
        for (int slot = 0; slot < count; slot++) {
            double angle = -Math.PI / 2.0D + slot * Math.PI * 2.0D / count;
            float radial = (slot == selected ? baseOuter + 4.0F : baseOuter) * (count >= 6 ? 0.71F : 0.72F);
            int x = cx + Math.round((float) Math.cos(angle) * radial);
            int y = cy + Math.round((float) Math.sin(angle) * radial);
            boolean avail = enabled(slot);

            renderSlotIcon(g, slot, x, showSectorSub ? y - 10 : y - 8, slot == selected, avail);

            String titleText = BlacklightUi.fit(font, shortLabel(slot).getString(), maxTextW);
            int titleCol = avail ? (slot >= 3 ? BlacklightUi.GOLD : BlacklightUi.TEXT) : BlacklightUi.MUTED;
            g.drawCenteredString(font, titleText, x, showSectorSub ? y + 4 : y + 5, titleCol);

            if (showSectorSub) {
                String sub = BlacklightUi.fit(font, subtitle(slot), maxTextW);
                int subCol = avail ? (slot == selected ? BlacklightUi.GOLD : 0xFFBEB3B5) : 0xFF7B7376;
                g.drawCenteredString(font, sub, x, y + 15, subCol);
            }
        }

        // Top wheel title bar with crimson brackets
        int titleY = cy - Math.round(baseOuter) - 27;
        int tw = font.width(title);
        g.fill(cx - tw / 2 - 10, titleY - 3, cx + tw / 2 + 10, titleY + 11, 0xD8151117);
        g.fill(cx - tw / 2 - 10, titleY - 3, cx - tw / 2 - 8, titleY + 11, 0xFFE0454C);
        g.fill(cx + tw / 2 + 8, titleY - 3, cx + tw / 2 + 10, titleY + 11, 0xFFE0454C);
        g.drawCenteredString(font, title, cx, titleY, 0xFFFF98A6);

        // Center hub live status
        int hubMaxW = Math.max(40, (int) (inner * 1.62F));
        String hubTitle = BlacklightUi.fit(font, shortLabel(selected).getString(), hubMaxW);
        String hubSub = BlacklightUi.fit(font, subtitle(selected), hubMaxW);
        g.drawCenteredString(font, hubTitle, cx, cy - 9, enabled(selected) ? BlacklightUi.TEXT : BlacklightUi.MUTED);
        g.drawCenteredString(font, hubSub, cx, cy + 3, enabled(selected) ? BlacklightUi.GOLD : 0xFF8C8285);

        String hint = BiomassSystem.state(minecraft.player).fatal()
                ? "screen.blacklight.morph_fatal"
                : !enabled(selected) ? "screen.blacklight.morph_unavailable" : "screen.blacklight.morph_hint";
        BlacklightUi.wheelHint(g, font, Component.translatable(hint, binding.getTranslatedKeyMessage()),
                cx, cy + Math.round(baseOuter) + 12, Math.min(360, width - 24));
        super.render(g, mx, my, partial);
    }

    private void renderSlotIcon(GuiGraphics g, int slot, int x, int y, boolean sel, boolean avail) {
        if (slot >= 3 && slot - 3 < favorites.size()) {
            DisguiseIdentity fav = favorites.get(slot - 3).identity();
            int frame = sel ? 0xFFFFD166 : 0xAA8F713F;
            g.fill(x - 10, y - 10, x + 10, y + 10, 0xCC18130E);
            g.fill(x - 10, y - 10, x + 10, y - 9, frame);
            g.fill(x - 10, y + 9, x + 10, y + 10, frame);
            g.fill(x - 10, y - 10, x - 9, y + 10, frame);
            g.fill(x + 9, y - 10, x + 10, y + 10, frame);
            var fallbackType = fav.hostEntityType() != null ? fav.hostEntityType() : fav.entityType();
            var egg = fallbackType != null ? SpawnEggItem.byId(fallbackType) : null;
            g.renderItem(new ItemStack(fav.isPlayerDisguise() ? Items.PLAYER_HEAD : (egg != null ? egg : Items.NETHER_STAR)), x - 8, y - 8);
            return;
        }
        if (slot == 0) {
            int frame = sel ? 0xCCF16D61 : 0x775A3C42;
            g.fill(x - 12, y - 12, x + 12, y + 12, 0xAA161219);
            g.fill(x - 12, y - 12, x + 12, y - 11, frame);
            g.fill(x - 12, y + 11, x + 12, y + 12, frame);
            BlacklightUi.emblem(g, PowerForm.INFECTED_VISION, x - 11, y - 11, 22);
        } else if (slot == 1) {
            int frame = sel ? 0xCCF16D61 : (avail ? 0x775A3C42 : 0x5535353C);
            g.fill(x - 12, y - 12, x + 12, y + 12, 0xAA161219);
            g.fill(x - 12, y - 12, x + 12, y - 11, frame);
            g.fill(x - 12, y + 11, x + 12, y + 12, frame);
            BlacklightUi.emblem(g, PowerForm.BIOMASS, x - 11, y - 11, 22);
        } else {
            // Stylized crimson/gold DNA helix gene-codex vector badge
            int border = sel ? 0xFFF16D61 : 0xFF8A444D;
            g.fill(x - 10, y - 10, x + 10, y + 10, 0xEE1A1318);
            g.fill(x - 10, y - 10, x + 10, y - 9, border);
            g.fill(x - 10, y + 9, x + 10, y + 10, border);
            g.fill(x - 10, y - 10, x - 9, y + 10, border);
            g.fill(x + 9, y - 10, x + 10, y + 10, border);
            int[] offsets = {-4, 3, -3, 4};
            for (int i = 0; i < 4; i++) {
                int ry = y - 6 + i * 4;
                int span = Math.abs(offsets[i]);
                g.fill(x - span, ry, x + span + 1, ry + 1, (i % 2 == 0) ? 0xFFE8BF84 : 0xFFF16D61);
                g.fill(x - span - 1, ry, x - span + 1, ry + 2, 0xFFF16D61);
                g.fill(x + span - 1, ry, x + span + 1, ry + 2, 0xFFE8BF84);
            }
        }
    }

    private static void quad(BufferBuilder mesh, org.joml.Matrix4f m, int cx, int cy,
                             float ax, float ay, float bx, float by,
                             float rIn, float rOut, int colIn, int colOut) {
        vertex(mesh, m, cx + ax * rIn, cy + ay * rIn, colIn);
        vertex(mesh, m, cx + ax * rOut, cy + ay * rOut, colOut);
        vertex(mesh, m, cx + bx * rOut, cy + by * rOut, colOut);
        vertex(mesh, m, cx + ax * rIn, cy + ay * rIn, colIn);
        vertex(mesh, m, cx + bx * rOut, cy + by * rOut, colOut);
        vertex(mesh, m, cx + bx * rIn, cy + by * rIn, colIn);
    }

    private static int lerpArgb(int c0, int c1, float t) {
        int a0 = (c0 >>> 24) & 0xFF, r0 = (c0 >>> 16) & 0xFF, g0 = (c0 >>> 8) & 0xFF, b0 = c0 & 0xFF;
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
        int a = Math.round(a0 + (a1 - a0) * t);
        int r = Math.round(r0 + (r1 - r0) * t);
        int g = Math.round(g0 + (g1 - g0) * t);
        int b = Math.round(b0 + (b1 - b0) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static void vertex(BufferBuilder b, org.joml.Matrix4f m, float x, float y, int color) {
        b.addVertex(m, x, y, 0).setColor(color);
    }

    private void confirm() {
        if (submitted) return;
        submitted = true;
        refreshFavorites();
        selected = Mth.clamp(selected, 0, Math.max(0, sectorCount() - 1));
        if (minecraft != null && minecraft.player != null && enabled(selected)) {
            if (selected >= 3 && selected - 3 < favorites.size()) {
                FavoriteSlot fav = favorites.get(selected - 3);
                PacketDistributor.sendToServer(new DisguiseSelectPayload(librarySnapshot.revision(), fav.libraryIndex()));
                onClose();
                return;
            }
            if (selected == 2) {
                minecraft.setScreen(new DisguiseLibraryScreen(null));
                return;
            }
            if (selected == 0 || BiomassSystem.active(minecraft.player)) {
                PacketDistributor.sendToServer(new DisguiseTogglePayload());
            } else {
                PacketDistributor.sendToServer(new PowerSelectPayload(PowerForm.BIOMASS.ordinal(), false));
            }
        }
        onClose();
    }

    @Override
    public void onClose() {
        submitted = true;
        super.onClose();
    }

    @Override
    public void mouseMoved(double x, double y) {
        scrollSelection = false;
        super.mouseMoved(x, y);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0) return false;
        scrollSelection = true;
        selected = Math.floorMod(selected + (vertical > 0 ? -1 : 1), sectorCount());
        return true;
    }

    @Override
    public boolean keyReleased(int key, int scan, int mods) {
        if (binding.matches(key, scan)) {
            confirm();
            return true;
        }
        return super.keyReleased(key, scan, mods);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (binding.matchesMouse(button)) {
            confirm();
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) {
            refreshFavorites();
            int count = sectorCount();
            float maxOuter = count > 4 ? 132.0F : 120.0F;
            float baseOuter = Math.min(maxOuter, Math.min(width * 0.36F, height * 0.34F));
            float inner = baseOuter * (count > 4 ? 0.38F : 0.43F);
            int hit = sectorForOffset(x - width / 2.0D, y - height / 2.0D, inner * 0.82F, count);
            if (hit >= 0) selected = hit;
            confirm();
            return true;
        }
        if (button == 1) {
            onClose();
            return true;
        }
        return super.mouseClicked(x, y, button);
    }
}
