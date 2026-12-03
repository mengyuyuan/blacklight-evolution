package com.codex.blacklight.gametest;

import com.codex.blacklight.combat.DevastatorDamage;
import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.NativeInfection;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.BlacklightState;
import com.fake.srparasites.FakeParasiteMod;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class ParasiteSupremacyGameTest {
    private static Vec3 center(GameTestHelper h) {
        return h.absolutePos(new BlockPos(5, 130, 5)).getCenter();
    }

    private static FakePlayer prototypePlayer(ServerLevel level, Vec3 pos) {
        FakePlayer p = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "ApexProto"));
        p.setPos(pos);
        p.setHealth(p.getMaxHealth());
        BlacklightInfectionSystem.awaken(p);
        BlacklightState state = ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        state.setPrototypeMode(true);
        ModAttachments.setData(p, ModAttachments.PLAYER_STATE, state);
        return p;
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void bossesAndUnitsRejectCallOfTheHiveNormalAndForced(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var supreme = ModEntities.SUPREME_HUNTER.get().create(level);
        var hydra = ModEntities.BLACKLIGHT_HYDRA.get().create(level);
        var hive = ModEntities.BLACKLIGHT_HIVE.get().create(level);
        var hunter = ModEntities.BLACKLIGHT_HUNTER.get().create(level);
        var infected = ModEntities.COMMON_INFECTED.get().create(level);
        var proto = prototypePlayer(level, pos);
        List<LivingEntity> units = List.of(supreme, hydra, hive, hunter, infected, proto);
        for (net.minecraft.world.entity.Mob e : List.of(supreme, hydra, hive, hunter, infected)) {
            e.setNoAi(true);
            e.setPos(pos);
            level.addFreshEntity(e);
        }
        try {
            for (LivingEntity unit : units) {
                boolean accepted = FakeParasiteMod.tryApplyCoth(unit);
                h.assertTrue(!accepted && !unit.hasEffect(FakeParasiteMod.coth()),
                        "Blacklight unit/prototype must reject COTH even via forceAddEffect: " + unit.getType());
            }
            h.succeed();
        } finally {
            for (LivingEntity e : List.of(supreme, hydra, hive, hunter, infected)) {
                e.discard();
            }
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void externalForcedDiscardAndSetHealthZeroBlockedWhileVanillaKillWorks(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var supreme = ModEntities.SUPREME_HUNTER.get().create(level);
        var hydra = ModEntities.BLACKLIGHT_HYDRA.get().create(level);
        supreme.setNoAi(true);
        hydra.setNoAi(true);
        supreme.setPos(pos);
        hydra.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(supreme);
        level.addFreshEntity(hydra);
        try {
            FakeParasiteMod.tryForceDiscard(supreme);
            FakeParasiteMod.tryForceSetHealthZero(supreme);
            FakeParasiteMod.tryForceDiscard(hydra);
            FakeParasiteMod.tryForceSetHealthZero(hydra);

            h.assertTrue(!supreme.isRemoved() && supreme.isAlive() && supreme.getHealth() > 0F,
                    "External parasite discard/setHealth(0) must be blocked on Supreme Hunter");
            h.assertTrue(!hydra.isRemoved() && hydra.isAlive() && hydra.getHealth() > 0F,
                    "External parasite discard/setHealth(0) must be blocked on Hydra");

            // Legitimate Blacklight own discard and vanilla genericKill must still work.
            supreme.discard();
            hydra.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
            h.assertTrue(supreme.isRemoved(), "Own Blacklight discard must still remove entity");
            h.assertTrue(hydra.isDeadOrDying() || hydra.getHealth() <= 0F, "Vanilla /kill must still kill");
            h.succeed();
        } finally {
            if (!supreme.isRemoved()) supreme.discard();
            if (!hydra.isRemoved()) hydra.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void bossSixTimesDamagePiercesParasiteTenHpCap(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var boss = ModEntities.SUPREME_HUNTER.get().create(level);
        var parasite = FakeParasiteMod.adaptedType.create(level);
        boss.setNoAi(true);
        parasite.setNoAi(true);
        boss.setPos(pos);
        parasite.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(boss);
        level.addFreshEntity(parasite);
        try {
            boss.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(20.0D);
            float before = parasite.getHealth();
            boolean hit = boss.doHurtTarget(parasite);
            float after = parasite.getHealth();
            h.assertTrue(hit, "Boss melee attack must be accepted");
            h.assertTrue(before - after >= 119.0F,
                    "Expected 6x melee damage (120 HP) piercing 10 HP cap, but dealt " + (before - after) + " (hp=" + after + ")");

            parasite.invulnerableTime = 0;
            float before2 = parasite.getHealth();
            boolean skillHit = ParasiteSupremacy.hurt(parasite, level.damageSources().mobAttack(boss), 20.0F);
            float after2 = parasite.getHealth();
            h.assertTrue(skillHit, "Boss skill attack must be accepted");
            h.assertTrue(before2 - after2 >= 119.0F,
                    "Expected 6x skill damage (120 HP) piercing 10 HP cap, but dealt " + (before2 - after2) + " (hp=" + after2 + ")");
            h.succeed();
        } finally {
            boss.discard();
            parasite.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void prototypePlayerSixTimesDamagePiercesParasiteTenHpCap(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var proto = prototypePlayer(level, pos);
        var parasite = FakeParasiteMod.adaptedType.create(level);
        parasite.setNoAi(true);
        parasite.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(parasite);
        try {
            float before = parasite.getHealth();
            boolean skillHit = ParasiteSupremacy.hurt(parasite, level.damageSources().playerAttack(proto), 15.0F);
            float after = parasite.getHealth();
            h.assertTrue(skillHit, "Prototype skill attack must be accepted");
            h.assertTrue(before - after >= 89.0F,
                    "Expected 6x player skill damage (90 HP) piercing 10 HP cap, but dealt " + (before - after) + " (hp=" + after + ")");

            parasite.invulnerableTime = 0;
            float before2 = parasite.getHealth();
            boolean devHit = DevastatorDamage.hurt(proto, parasite, 15.0F);
            float after2 = parasite.getHealth();
            h.assertTrue(devHit, "Prototype devastator attack must be accepted");
            h.assertTrue(before2 - after2 >= 89.0F,
                    "Expected 6x player devastator damage (90 HP) piercing 10 HP cap, but dealt " + (before2 - after2) + " (hp=" + after2 + ")");
            h.succeed();
        } finally {
            parasite.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 60, batch = "parasite_supremacy")
    public static void blacklightInfectionPenetratesEffectImmuneParasiteAndFlipsAllegiance(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var boss = ModEntities.SUPREME_HUNTER.get().create(level);
        var parasiteA = FakeParasiteMod.adaptedType.create(level);
        var parasiteB = FakeParasiteMod.adaptedType.create(level);
        boss.setNoAi(true);
        boss.setPos(pos);
        parasiteA.setPos(pos.add(2, 0, 0));
        parasiteB.setPos(pos.add(4, 0, 0));
        level.addFreshEntity(boss);
        level.addFreshEntity(parasiteA);
        level.addFreshEntity(parasiteB);
        try {
            boolean infected = BlacklightInfectionSystem.infect(parasiteA, boss);
            h.assertTrue(infected, "Blacklight must infect effect-immune parasite");
            h.assertTrue(BlacklightInfectionSystem.isInfected(parasiteA), "ParasiteA must report isInfected == true");
            h.assertTrue(NativeInfection.active(parasiteA), "ParasiteA must activate NativeInfection");

            parasiteA.setTarget(boss);
            h.assertTrue(parasiteA.getTarget() == null, "Infected parasite must refuse targeting Blacklight boss");

            h.runAfterDelay(25, () -> {
                try {
                    h.assertTrue(parasiteA.getTarget() == parasiteB,
                            "Infected parasite must turn against uninfected parasiteB, target=" + parasiteA.getTarget());
                    h.succeed();
                } finally {
                    boss.discard();
                    parasiteA.discard();
                    parasiteB.discard();
                }
            });
        } catch (Throwable failure) {
            boss.discard();
            parasiteA.discard();
            parasiteB.discard();
            throw failure;
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void bossIncomingDefenseProtectsSupremeHunterAgainstParasiteSpike(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var boss = ModEntities.SUPREME_HUNTER.get().create(level);
        var parasite = FakeParasiteMod.adaptedType.create(level);
        boss.setNoAi(true);
        parasite.setNoAi(true);
        boss.setPos(pos);
        parasite.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(boss);
        level.addFreshEntity(parasite);
        try {
            float maxHp = boss.getMaxHealth();
            float before = boss.getHealth();
            boss.hurt(level.damageSources().mobAttack(parasite), 1000.0F);
            float dealt = before - boss.getHealth();
            h.assertTrue(boss.isAlive() && dealt <= maxHp * 0.16F,
                    "External 1000 HP spike on Supreme Hunter must be capped (dealt=" + dealt + ", maxHp=" + maxHp + ")");
            h.succeed();
        } finally {
            boss.discard();
            parasite.discard();
        }
    }
}
