package com.codex.blacklight.gametest;

import com.codex.blacklight.mode.PrototypeModeSystem;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class PrototypeBenefitGameTest {
    private static ServerPlayer player(GameTestHelper h) {
        var p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "ModeTest"));
        var state = ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        state.infect();
        state.setPrototypeMode(true);
        ModAttachments.setData(p, ModAttachments.PLAYER_STATE, state);
        return p;
    }

    private static void tick(ServerPlayer p) {
        PrototypeModeSystem.onPlayerTick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END, p));
    }

    @GameTest(template = "wall_test", timeoutTicks = 40)
    public static void modeGrantsAndReleasesOnlyItsOwnBenefits(GameTestHelper h) {
        var p = player(h);
        tick(p);
        var vision = p.getEffect(MobEffects.NIGHT_VISION);
        var haste = p.getEffect(MobEffects.DIG_SPEED);
        h.assertTrue(vision != null && vision.getDuration() > 200 && !vision.isVisible(), "steady night vision without particles");
        h.assertTrue(haste != null && haste.getAmplifier() == 0 && !haste.isVisible(), "vanilla haste I");
        for (int i = 0; i < 400; i++) {
            vision.tick(p, () -> {});
            tick(p);
            h.assertTrue(vision.getDuration() > 200, "renew before night vision flashes");
        }
        p.removeAllEffects();
        tick(p);
        h.assertTrue(p.hasEffect(MobEffects.NIGHT_VISION) && p.hasEffect(MobEffects.DIG_SPEED), "active after milk");
        PrototypeModeSystem.handle(p, false);
        h.assertTrue(!p.hasEffect(MobEffects.NIGHT_VISION) && !p.hasEffect(MobEffects.DIG_SPEED), "mode exit removes both");
        tick(p);
        h.assertTrue(!p.hasEffect(MobEffects.NIGHT_VISION) && !p.hasEffect(MobEffects.DIG_SPEED), "no benefits outside mode");
        h.succeed();
    }

    @GameTest(template = "wall_test", timeoutTicks = 40)
    public static void preexistingAndIncomingVanillaEffectsSurviveModeExit(GameTestHelper h) {
        var p = player(h);
        var potion = new MobEffectInstance(MobEffects.NIGHT_VISION, 3400, 0);
        p.addEffect(potion);
        tick(p);
        h.assertTrue(p.getEffect(MobEffects.NIGHT_VISION) == potion, "keep existing potion");
        var beacon = new MobEffectInstance(MobEffects.DIG_SPEED, 180, 0, true, false, true);
        p.addEffect(beacon);
        tick(p);
        PrototypeModeSystem.handle(p, false);
        h.assertTrue(p.getEffect(MobEffects.DIG_SPEED) == beacon && beacon.getDuration() == 180, "keep shorter beacon");
        h.assertTrue(p.getEffect(MobEffects.NIGHT_VISION) == potion && potion.getDuration() == 3400, "potion untouched");
        h.succeed();
    }

    @GameTest(template = "wall_test", timeoutTicks = 40)
    public static void strongerHasteNeverHidesAModeEffect(GameTestHelper h) {
        var p = player(h);
        tick(p);
        var stronger = new MobEffectInstance(MobEffects.DIG_SPEED, 60, 1);
        p.addEffect(stronger);
        tick(p);
        PrototypeModeSystem.handle(p, false);
        h.assertTrue(p.getEffect(MobEffects.DIG_SPEED) == stronger && stronger.getAmplifier() == 1, "keep haste II");
        h.assertTrue(!p.hasEffect(MobEffects.NIGHT_VISION), "remove only mode vision");
        for (int i = 0; i < 60; i++) stronger.tick(p, () -> {});
        h.assertTrue(stronger.getDuration() == 0, "no hidden haste I after disabling");
        h.succeed();
    }
}
