package com.codex.blacklight.client.screen;

import com.codex.blacklight.client.BlacklightUi;
import com.codex.blacklight.client.camera.OpeningAwakeningCamera;
import com.codex.blacklight.forge.PacketDistributor;
import com.codex.blacklight.network.ApexPayloads;
import com.codex.blacklight.registry.ModAttachments;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Full-screen opening protocol choice: activate Apex Gene Mode or defer safely with a sample item. */
public final class OpeningChoiceScreen extends Screen {
    public static final boolean DEFAULT_AWAKEN_PROTOTYPE = false;
    private final List<String> detectedMods;
    private boolean awakenPrototype = DEFAULT_AWAKEN_PROTOTYPE;
    private boolean alreadyInfected;
    private boolean choiceSubmitted;

    public OpeningChoiceScreen(List<String> detectedMods) {
        super(Component.translatable("screen.blacklight.apex.title"));
        this.detectedMods = detectedMods == null ? List.of() : detectedMods;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        Minecraft mc = Minecraft.getInstance();
        alreadyInfected = mc.player != null && ModAttachments.getData(mc.player, ModAttachments.PLAYER_STATE).isInfected();
        if (alreadyInfected) awakenPrototype = false;

        int panelW = Math.min(440, width - 28);
        int panelH = Math.min(238, height - 36);
        int left = (width - panelW) / 2;
        int top = (height - panelH) / 2;
        int cardGap = 12;
        int cardW = (panelW - 28 - cardGap) / 2;
        int leftCardX = left + 14;
        int rightCardX = leftCardX + cardW + cardGap;
        int btnY = top + panelH - 32;

        if (!alreadyInfected) {
            addRenderableWidget(Button.builder(awakenLabel(), b -> {
                awakenPrototype = !awakenPrototype;
                b.setMessage(awakenLabel());
            }).bounds(leftCardX + 8, btnY - 24, cardW - 16, 18).build(TutorialButton::new));
        }

        boolean canActivate = com.codex.blacklight.client.ApexClientState.active()
                || mc.hasSingleplayerServer()
                || (mc.player != null && mc.player.hasPermissions(2));

        Button activateBtn = addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.apex.activate_btn"), b -> {
            submitChoice(true);
        }).bounds(leftCardX + 8, btnY, cardW - 16, 22).build(TutorialButton::new));
        activateBtn.active = canActivate;

        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.apex.defer_btn"), b -> {
            submitChoice(false);
        }).bounds(rightCardX + 8, btnY, cardW - 16, 22).build(TutorialButton::new));
    }

    private Component awakenLabel() {
        return Component.translatable("screen.blacklight.apex.awaken_toggle", awakenPrototype ? "✓" : " ");
    }

    private void submitChoice(boolean activate) {
        if (choiceSubmitted) return;
        choiceSubmitted = true;
        Minecraft mc = Minecraft.getInstance();
        boolean canActivate = com.codex.blacklight.client.ApexClientState.active()
                || mc.hasSingleplayerServer()
                || (mc.player != null && mc.player.hasPermissions(2));
        PacketDistributor.sendToServer(new ApexPayloads.ApexChoicePayload(activate, awakenPrototype && !alreadyInfected));
        if (activate && canActivate) {
            OpeningAwakeningCamera.beginSkyCrescendo();
        } else {
            OpeningAwakeningCamera.finishDeferred();
        }
        mc.setScreen(null);
    }

    @Override
    public void onClose() {
        submitChoice(false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fillGradient(0, 0, width, height, 0x99120A0E, 0xC809090D);

        int panelW = Math.min(440, width - 28);
        int panelH = Math.min(238, height - 36);
        int left = (width - panelW) / 2;
        int top = (height - panelH) / 2;

        BlacklightUi.panel(g, left, top, left + panelW, top + panelH);
        g.fill(left, top, left + panelW, top + 2, BlacklightUi.RED);

        int cx = width / 2;
        g.drawCenteredString(font, Component.translatable("screen.blacklight.apex.subtitle"), cx, top + 10, BlacklightUi.RED);
        g.drawCenteredString(font, title, cx, top + 24, BlacklightUi.TEXT);

        Component readout = detectedMods.isEmpty()
                ? Component.translatable("screen.blacklight.apex.no_external_mods")
                : Component.translatable("screen.blacklight.apex.detected_mods", String.join(", ", detectedMods));
        g.drawCenteredString(font, BlacklightUi.fit(font, readout.getString(), panelW - 24),
                cx, top + 40, detectedMods.isEmpty() ? BlacklightUi.MUTED : BlacklightUi.GOLD);

        int cardGap = 12;
        int cardW = (panelW - 28 - cardGap) / 2;
        int cardTop = top + 58;
        int cardBottom = top + panelH - 12;
        int leftCardX = left + 14;
        int rightCardX = leftCardX + cardW + cardGap;

        // Left card (Activate)
        g.fillGradient(leftCardX, cardTop, leftCardX + cardW, cardBottom, 0xE62E191E, 0xE6181318);
        g.fill(leftCardX, cardTop, leftCardX + cardW, cardTop + 2, BlacklightUi.RED);
        g.drawString(font, Component.translatable("screen.blacklight.apex.activate_title"),
                leftCardX + 10, cardTop + 10, BlacklightUi.RED, false);
        drawWrapped(g, Component.translatable("screen.blacklight.apex.activate_desc_1"),
                leftCardX + 10, cardTop + 26, cardW - 20, BlacklightUi.TEXT, cardBottom - 54);
        drawWrapped(g, Component.translatable("screen.blacklight.apex.activate_desc_2"),
                leftCardX + 10, cardTop + 62, cardW - 20, BlacklightUi.MUTED, cardBottom - 46);
        if (alreadyInfected) {
            String awakened = BlacklightUi.fit(font,
                    Component.translatable("screen.blacklight.apex.already_awakened").getString(), cardW - 20);
            g.drawString(font, awakened, leftCardX + 10, cardBottom - 44, BlacklightUi.GOLD, false);
        }

        // Right card (Defer)
        g.fillGradient(rightCardX, cardTop, rightCardX + cardW, cardBottom, 0xE61D1F26, 0xE614151B);
        g.fill(rightCardX, cardTop, rightCardX + cardW, cardTop + 1, BlacklightUi.LINE);
        g.drawString(font, Component.translatable("screen.blacklight.apex.defer_title"),
                rightCardX + 10, cardTop + 10, BlacklightUi.TEXT, false);
        drawWrapped(g, Component.translatable("screen.blacklight.apex.defer_desc_1"),
                rightCardX + 10, cardTop + 26, cardW - 20, BlacklightUi.MUTED, cardBottom - 40);
        drawWrapped(g, Component.translatable("screen.blacklight.apex.defer_desc_2"),
                rightCardX + 10, cardTop + 66, cardW - 20, BlacklightUi.GOLD, cardBottom - 36);

        super.render(g, mouseX, mouseY, partialTick);
    }

    private void drawWrapped(GuiGraphics g, Component text, int x, int y, int maxW, int color, int maxBottomY) {
        var lines = font.split(text, maxW);
        int cy = y;
        for (int i = 0; i < Math.min(3, lines.size()); i++) {
            if (cy + 9 > maxBottomY) break;
            g.drawString(font, lines.get(i), x, cy, color, false);
            cy += 11;
        }
    }
}
