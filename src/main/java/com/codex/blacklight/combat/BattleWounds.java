package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** A single bounded state per wounded mob. No permanent NBT or equipment changes. */
public final class BattleWounds {
    private static final Map<Mob, Timers> ACTIVE = new WeakHashMap<>();
    private static final ResourceLocation ID = new ResourceLocation("blacklight", "battle_wound");
    private static final class Timers { long armor, strain, exposed; }
    private BattleWounds() {}

    public static int state(LivingEntity mob) {
        return ModAttachments.peekData(mob, ModAttachments.BATTLE_WOUNDS, 0);
    }

    static void contact(LivingEntity v, WeaponMove move, WeaponCutContact.Report cut, float before, boolean charged) {
        if (!(v instanceof Mob mob) || !(v.level() instanceof ServerLevel level)
                || !(before > v.getHealth()) || !v.isAlive() || v.isRemoved() || mob.isBaby()
                || (mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost host && host.evolvedControlProtected())
                || !RagdollImpact.supportedBody(v) || CombatTargeting.anchoredBody(v)
                || BossSkillDamage.applies(v) || ConsumeSequence.boss(v) || NativeBossBodyControl.ownsPose(v)
                || mob instanceof com.codex.blacklight.entity.BlacklightHive || ConsumeLastChance.awaitingFinisher(mob)) return;
        int old = state(mob), next = old;
        long now = level.getGameTime();
        boolean heavy = charged || ImpactTier.of(move).atLeast(ImpactTier.HEAVY);
        float hp = mob.getHealth() / Math.max(1F, mob.getMaxHealth());
        switch (move.form) {
            case CLAWS, BLADE, WHIPFIST -> {
                if (cut.kind() != WeaponCutContact.Kind.SLICE || cut.severMask() == 0) return;
                boolean humanoid = RagdollImpact.legacyBody(mob) && ConsumeSequence.humanoid(mob);
                int region = 0;
                for (var contact : cut.contacts()) {
                    if (contact.travel().lengthSqr() <= .0009) continue;
                    region = contact.region();
                    if ((region & (InjuryRules.ARMS | InjuryRules.LEGS)) != 0) break;
                }
                next = InjuryRules.cut(old, region, humanoid, hp, heavy);
                if ((next & InjuryRules.EXPOSED) != 0 && (heavy || hp <= .45F)) timer(mob).exposed = now + 120;
            }
            case HAMMERFISTS -> {
                if (!heavy && hp > .65F) return;
                next |= InjuryRules.FRACTURE;
                Timers t = timer(mob);
                t.armor = Math.max(t.armor, now + (charged ? 180 : 110));
            }
            case TENDRILS -> {
                next |= InjuryRules.STRAIN;
                Timers t = timer(mob);
                t.strain = Math.max(t.strain, now + (move == WeaponMove.TENDRIL_CROSS_TEAR || charged ? 100 : 52));
            }
            default -> { return; }
        }
        if (next == old) return;
        timer(mob);
        write(mob, old, next);
        boolean plate = (next & ~old & InjuryRules.FRACTURE) != 0 && mob.getArmorValue() > 0;
        var point = cut.contacts().isEmpty() ? mob.getBoundingBox().getCenter() : cut.contacts().get(0).point();
        level.sendParticles(plate ? ParticleTypes.CRIT : ParticleTypes.CRIMSON_SPORE,
                point.x, point.y, point.z, 7, .09, .10, .09, .055);
        level.playSound(null, point.x, point.y, point.z,
                plate ? SoundEvents.SHIELD_BREAK : com.codex.blacklight.registry.ModWeaponSounds.event("consume.tear"),
                SoundSource.HOSTILE, plate ? .42F : .26F, plate ? .98F : 1.09F);
    }

    private static Timers timer(Mob mob) { return ACTIVE.computeIfAbsent(mob, ignored -> new Timers()); }

    static void tick(net.minecraft.world.entity.Entity entity) {
        if (!(entity instanceof Mob mob) || mob.level().isClientSide || ACTIVE.isEmpty()) return;
        Timers timer = ACTIVE.get(mob);
        if (timer == null) return;
        int old = state(mob), next = old;
        long now = mob.level().getGameTime();
        if (!mob.isAlive() || mob.isRemoved()) next = 0;
        else {
            if (timer.armor <= now) next &= ~InjuryRules.FRACTURE;
            if (timer.strain <= now) next &= ~InjuryRules.STRAIN;
            if (timer.exposed <= now) next &= ~InjuryRules.EXPOSED;
            if (mob.getHealth() >= mob.getMaxHealth() * .9F) next &= ~(InjuryRules.ARMS | InjuryRules.LEGS);
        }
        if (next == 0) ACTIVE.remove(mob);
        if (old != next && !mob.isRemoved()) write(mob, old, next);
    }

    private static void write(Mob mob, int old, int next) {
        if (InjuryRules.movement(old) != InjuryRules.movement(next))
            update(mob.getAttribute(Attributes.MOVEMENT_SPEED), InjuryRules.movement(next));
        if (InjuryRules.attack(old) != InjuryRules.attack(next))
            update(mob.getAttribute(Attributes.ATTACK_DAMAGE), InjuryRules.attack(next));
        if (InjuryRules.armor(old) != InjuryRules.armor(next))
            update(mob.getAttribute(Attributes.ARMOR), InjuryRules.armor(next));
        ModAttachments.setData(mob, ModAttachments.BATTLE_WOUNDS, next);
    }

    private static void update(AttributeInstance attribute, double amount) {
        if (attribute == null) return;
        var key = com.codex.blacklight.power.CombatScale.modifierId(ID);
        attribute.removeModifier(key);
        if (amount != 0) attribute.addTransientModifier(new AttributeModifier(key, ID.toString(), amount,
                AttributeModifier.Operation.MULTIPLY_TOTAL));
    }
}
