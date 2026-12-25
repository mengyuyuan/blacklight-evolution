package com.codex.blacklight.client;

import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.power.CombatSkill;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.state.BlacklightState;
import java.math.BigInteger;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import static com.codex.blacklight.client.BlacklightUi.*;
import static com.codex.blacklight.client.StatusReadout.*;

/** A non-pausing, read-only view of the local player's synchronized attachments. */
public final class BlacklightStatusScreen extends Screen {
    private static final int CYAN = 0xFF86DDF7, RIGHT = WIDTH - INSET;
    private final HealthHudMotion meter = new HealthHudMotion();
    private final Component powerLabel = label("power"), alertLabel = label("alert"), stageLabel = label("stage");
    private final Component massLabel = label("biomass"), epLabel = label("ep"), hint = label("note");
    private final Component copyHint = label("copy"), copied = label("copied");
    private Component keyHint, domainKey, name, mode, health, critical, mass, points, form, alert, stage, domain;
    private BigInteger balance;
    private final MenuMotion header = new MenuMotion();
    private Component delta, epDelta;
    private long cooldownTicks;
    private int epChangedAt = -100;
    private float hp, maximum, reserve, absorption;
    private int slots, age, changedAt = -100, copiedAt = -100, direction;
    private int domainColor;
    private boolean released, hoveringBalance;
    private Snapshot last;

    private record Snapshot(float hp, float max, float reserve, int slots, BigInteger biomass, int points,
                            PowerForm form, int alert, boolean infected, boolean active, boolean masked,
                            boolean apex, int worldStage, int effectiveStage, long cooldown) {}

    public BlacklightStatusScreen() {
        super(label("title"));
    }

    private static Component label(String id, Object... args) {
        return Component.translatable("screen.blacklight.status." + id, args);
    }

    private static Component binding(String name) {
        var key = SkillBindings.find(name);
        return key == null || key.isUnbound() ? label("unbound") : key.getTranslatedKeyMessage();
    }

    @Override protected void init() {
        keyHint = label("close", binding("key.blacklight.status"));
        domainKey = label("key", binding("key.blacklight.apex_domain"), Component.translatable("key.blacklight.apex_domain"));
        released = !SkillBindings.down(ApexDomainInput.INFO);
        meter.reset();
        last = null;
        balance = null;
        epDelta = delta = null;
        changedAt = epChangedAt = -100;
        refresh();
    }

    @Override public void tick() {
        if (minecraft.player == null || minecraft.level == null || !minecraft.player.isAlive()
                || minecraft.player.isSpectator() || minecraft.player.isDeadOrDying()) {
            onClose();
            return;
        }
        age++;
        if (!released && !SkillBindings.down(ApexDomainInput.INFO)) released = true;
        refresh();
    }

    // Refresh at game tick frequency. Rebuild formatted numbers and components only on change.
    private void refresh() {
        LocalPlayer p = minecraft.player;
        if (p == null || minecraft.level == null || !ModAttachments.available(p)) return;
        BlacklightState state = ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
        var evo = ModAttachments.peekData(p, ModAttachments.APEX_EVOLUTION, null);
        slots = state.hasCombatSkill(CombatSkill.CRITICAL_MASS) ? CombatSkill.criticalMassCapacity(state.getCombatSkillMask()) : 0;
        reserve = slots == 0 ? 0 : Mth.clamp(ModAttachments.getData(p,ModAttachments.CRITICAL_MASS).reserve(), 0F, slots);
        hp = p.getHealth();
        maximum = Math.max(1F, p.getMaxHealth());
        absorption = p.getAbsorptionAmount() / maximum;
        boolean apex = ApexClientState.active();
        int world = ApexClientState.worldStage();
        int effective = Math.max(ApexClientState.effectiveMorphStage(p), state.isPrototypeMode() ? 1 : 0);
        long until = evo == null ? 0 : evo.domainCooldownUntil();
        long gameTime = minecraft.level.getGameTime();
        cooldownTicks = until <= gameTime ? 0 : until - gameTime;
        long wait = cooldown(until, gameTime);
        Snapshot next = new Snapshot(hp, maximum, reserve, slots, state.biomassBalance(), state.getEvolutionPoints(),
                state.getActivePower(), state.getAlert(), state.isInfected(), state.isPrototypeMode(),
                DisguiseSystem.active(p), apex, world, effective, wait);
        if (next.equals(last)) return;
        if (last != null && next.points != last.points) {
            long gain = (long)next.points - last.points;
            epDelta = Component.literal((gain > 0 ? "+" : "") + grouped(gain));
            epChangedAt = age;
        }
        last = next;
        name = p.getName();
        mode = label(next.masked ? "masked" : next.active ? "active" : next.infected ? "carrier" : "human");
        health = label("health", vital(hp), vital(maximum));
        critical = slots > 0 ? label("critical", charges(reserve), slots) : label("empty");
        if (!next.biomass.equals(balance)) {
            if (balance != null) {
                direction = next.biomass.compareTo(balance);
                delta = Component.literal((direction > 0 ? "+" : "-") + amount(next.biomass.subtract(balance).abs()));
                changedAt = age;
            }
            balance = next.biomass;
            mass = Component.literal(amount(balance));
        }
        points = Component.literal(grouped(next.points));
        form = Component.translatable("power.blacklight." + next.form.id());
        alert = Component.literal(next.alert + " / 100");
        stage = apex ? label("stages", stage(world), stage(effective)) : label("off");
        domain = !apex || effective < 5 ? label("locked") : next.masked ? label("unmask")
                : wait > 0 ? label("cooldown", wait) : label("ready");
        domainColor = !apex || effective < 5 || next.masked ? MUTED : wait > 0 ? GOLD : CYAN;
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g) {}

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (last == null || minecraft.player == null || minecraft.level == null) return;
        float effects = Mth.clamp(PresentationSettings.effects(), 0F, 1F);
        float t = age + partial;
        float open = 1F - (float)Math.pow(1F - Mth.clamp(t / 5F, 0F, 1F), 3) * effects;
        float s = scale(width, height);
        int x = Math.round((width - WIDTH * s) / 2F);
        int y = Math.round((height - HEIGHT * s) / 2F + (1F - open) * 5F);
        float mx = (mouseX - x) / s, my = (mouseY - y) / s;
        // Do not obscure the ability description when the cursor opens at screen center.
        hoveringBalance = mx >= INSET && mx < 153 && my >= 79 && my < 124;
        header.frame(last.form);
        var frame = meter.sample(minecraft.level.getGameTime() + (double)partial, hp, maximum, slots, reserve);
        g.fillGradient(0, 0, width, height, 0x6210121B, 0x9E09080E);
        g.pose().pushPose();
        try {
            g.pose().translate(x, y, 0);
            g.pose().scale(s, s, 1);
            float flash = effects * Mth.clamp(1F - (t - changedAt) / 8F, 0F, 1F);
            g.drawManaged(() -> surface(g, open, flash));
            NativeHealthHud.render(g, minecraft.player, INSET, 38, meterWidth(), frame, absorption);
            BlacklightUi.emblem(g, last.form, INSET, 131, 18);
            text(g, title, 39, 10, 116, 1.25F, TEXT, false);
            text(g, keyHint, RIGHT, 12, 132, 1F, MUTED, true);
            text(g, name, 49, 33, 165, 1F, TEXT, false);
            text(g, mode, RIGHT, 33, 105, 1F, last.active ? RED : MUTED, true);
            text(g, health, 49, 63, 136, 1F, TEXT, false);
            text(g, critical, RIGHT, 63, 137, 1F, slots > 0 ? CYAN : MUTED, true);
            text(g, massLabel, 24, 86, 56, 1F, RED, false);
            text(g, mass, 24, 100, 132, 1.85F, flash > .4F ? (direction > 0 ? 0xFFFFD4A3 : RED) : TEXT, false);
            text(g, epLabel, 208, 86, epDelta!=null&&t-epChangedAt<26?58:86, 1F, GOLD, false);
            text(g, points, 208, 100, 85, 1.85F, TEXT, false);
            if (delta != null && t - changedAt < 26)
                text(g, delta, 154, 86 + Math.round(flash*3), 70, 1F, direction > 0 ? GOLD : RED, true);
            if (epDelta != null && t - epChangedAt < 26)
                text(g, epDelta, 299, 86, 31, 1F, GOLD, true);
            text(g, powerLabel, 37, 135, 66, 1F, MUTED, false);
            text(g, form, 189, 135, 82, 1F, TEXT, true);
            text(g, alertLabel, 210, 135, 54, 1F, MUTED, false);
            text(g, alert, RIGHT, 135, 61, 1F, last.alert >= 75 ? RED : TEXT, true);
            text(g, stageLabel, INSET, 153, 80, 1F, MUTED, false);
            text(g, stage, RIGHT, 153, 168, 1F, TEXT, true);
            text(g, domainKey, INSET, 175, 177, 1F, TEXT, false);
            text(g, domain, RIGHT, 175, 131, 1F, domainColor, true);
            Component foot = age - copiedAt < 30 ? copied : hoveringBalance || balance.bitLength() > 60 ? copyHint : hint;
            text(g, foot, INSET, 190, RIGHT - INSET, 1F, foot == hint ? MUTED : GOLD, false);
        } finally {
            g.pose().popPose();
        }
    }

    private void surface(GuiGraphics g, float open, float flash) {
        // Stepped corners, two inks and a single opening stroke. No framebuffer or blur pass.
        g.fill(3, 5, WIDTH + 2, HEIGHT + 3, 0x55000000);
        g.fill(0, 5, WIDTH, HEIGHT - 5, LINE);
        g.fill(5, 0, WIDTH - 5, HEIGHT, LINE);
        g.fill(2, 2, WIDTH - 2, HEIGHT - 2, LINE);
        g.fill(1, 6, WIDTH - 1, HEIGHT - 6, INK);
        g.fill(6, 1, WIDTH - 6, HEIGHT - 1, INK);
        g.fillGradient(3, 3, WIDTH - 3, HEIGHT - 3, 0xFF20202A, 0xFF121319);
        MenuSkin.ribbon(g, 6, 2, WIDTH - 12, 25, .68F);
        MenuSkin.veins(g, 54, 2, 154, 25, .8F);
        MenuSkin.seal(g, 10, 3, 24, 0);
        g.fill(6, 0, 6 + Math.round(108 * open), 2, 0xFFCD3A46);
        g.fill(INSET, 27, RIGHT, 28, LINE);
        g.fill(INSET, 27, INSET + Math.round(74 * open), 28, RED);
        MenuSkin.glint(g, INSET, 27, RIGHT - INSET, header, 0xFFFFCCA8);
        MenuSkin.plate(g, INSET, 79, 196 - INSET, 45, MenuSkin.SELECTED);
        MenuSkin.plate(g, 199, 79, RIGHT - 199, 45, MenuSkin.GOLD);
        if (hoveringBalance) {
            g.fill(INSET+2, 79, 196, 124, 0x18FF9581);
            MenuSkin.corners(g, INSET, 79, 196, 124, 0xFFCB6A65);
        }
        int seal = 33 + Math.round(flash * 4);
        MenuSkin.seal(g, 175-seal/2, 101-seal/2, seal, 2);
        // The EP seal stays anchored while the signed change is visible.
        MenuSkin.seal(g, 296, 91, 29, 1);
        g.fill(INSET, 79, INSET + 2, 124, RED);
        g.fill(199, 79, 201, 124, GOLD);
        if (flash > 0) g.fill(INSET + 2, 122, INSET + 2 + Math.round(179 * flash), 124, direction > 0 ? GOLD : RED);
        // Ten precise alert cells. Partial cells never round a threshold up.
        int alertWidth = MenuMotion.notches(last.alert,100,120);
        for (int i=0;i<10;i++) {
            int x = RIGHT-119+i*12;
            int fill = Math.max(0,Math.min(10,alertWidth-i*12));
            g.fill(x,146,x+10,148,0xFF3D373F);
            if (fill > 0) g.fill(x,146,x+fill,148,i>=7?RED:GOLD);
        }
        if (last.apex) for (int i=0;i<5;i++) {
            int x=100+i*11;
            g.fill(x,155,x+9,159,i<last.effectiveStage?RED:LINE);
            g.fill(x,160,x+9,161,i<last.worldStage?GOLD:LINE);
        }
        g.fill(INSET,168,RIGHT,169,LINE);
        if (last.apex && last.effectiveStage>=5 && !last.masked) {
            long full = com.codex.blacklight.apex.ApexDomainPulse.PLAYER_COOLDOWN_TICKS;
            int filled = (int) ((RIGHT-INSET)*Math.max(0L,full-cooldownTicks)/full);
            if (filled > 0) g.fill(INSET,168,INSET+filled,169,domainColor);
            if (cooldownTicks > 0) g.fill(INSET+filled,167,INSET+filled+1,170,GOLD);
        }
    }

    private void text(GuiGraphics g, Component value, int x, int y, int limit, float size, int color, boolean right) {
        int w = Math.max(1, font.width(value));
        float zoom = Math.min(size, limit / (float)w);
        g.pose().pushPose();
        try {
            g.pose().translate(right ? x - Math.round(w * zoom) : x, y + Math.round((size - zoom) * 4), 0);
            g.pose().scale(zoom, zoom, 1);
            g.drawString(font, value, 0, 0, color, false);
        } finally {
            g.pose().popPose();
        }
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (isCopy(key) && balance != null) {
            minecraft.keyboardHandler.setClipboard(balance.toString());
            copiedAt = age;
            return true;
        }
        if (ApexDomainInput.INFO.matches(key, scan)) {
            if (released) onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean keyReleased(int key, int scan, int mods) {
        if (ApexDomainInput.INFO.matches(key, scan)) released = true;
        return super.keyReleased(key, scan, mods);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (ApexDomainInput.INFO.matchesMouse(button)) {
            if (released) onClose();
            return true;
        }
        return super.mouseClicked(x, y, button);
    }
}
