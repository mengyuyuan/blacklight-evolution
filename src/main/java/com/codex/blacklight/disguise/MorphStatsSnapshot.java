package com.codex.blacklight.disguise;

import com.codex.blacklight.infection.NativeInfection;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * Compact stat and dimension snapshot captured from any vanilla, Blacklight, or external mod creature.
 * Ordinary kill captures keep 70% combat power; Consume captures preserve 100% plus NativeInfection metadata.
 */
public record MorphStatsSnapshot(
        float maxHealth,
        float attackDamage,
        float armor,
        float armorToughness,
        float movementSpeed,
        float knockbackResistance,
        float flyingSpeed,
        float width,
        float height,
        float eyeHeight,
        boolean nativeInfected,
        boolean fullCapture) {

    public static final MorphStatsSnapshot EMPTY =
            new MorphStatsSnapshot(0F, 0F, 0F, 0F, 0F, 0F, 0F, 0.6F, 1.8F, 1.62F, false, false);

    public static final Codec<MorphStatsSnapshot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.FLOAT.optionalFieldOf("max_health", 0F).forGetter(MorphStatsSnapshot::maxHealth),
            Codec.FLOAT.optionalFieldOf("attack_damage", 0F).forGetter(MorphStatsSnapshot::attackDamage),
            Codec.FLOAT.optionalFieldOf("armor", 0F).forGetter(MorphStatsSnapshot::armor),
            Codec.FLOAT.optionalFieldOf("armor_toughness", 0F).forGetter(MorphStatsSnapshot::armorToughness),
            Codec.FLOAT.optionalFieldOf("movement_speed", 0F).forGetter(MorphStatsSnapshot::movementSpeed),
            Codec.FLOAT.optionalFieldOf("knockback_resistance", 0F).forGetter(MorphStatsSnapshot::knockbackResistance),
            Codec.FLOAT.optionalFieldOf("flying_speed", 0F).forGetter(MorphStatsSnapshot::flyingSpeed),
            Codec.FLOAT.optionalFieldOf("width", 0.6F).forGetter(MorphStatsSnapshot::width),
            Codec.FLOAT.optionalFieldOf("height", 1.8F).forGetter(MorphStatsSnapshot::height),
            Codec.FLOAT.optionalFieldOf("eye_height", 1.62F).forGetter(MorphStatsSnapshot::eyeHeight),
            Codec.BOOL.optionalFieldOf("native_infected", false).forGetter(MorphStatsSnapshot::nativeInfected),
            Codec.BOOL.optionalFieldOf("full_capture", false).forGetter(MorphStatsSnapshot::fullCapture)
    ).apply(instance, MorphStatsSnapshot::new));

    public MorphStatsSnapshot {
        maxHealth = finiteNonNeg(maxHealth, 1_000_000F);
        attackDamage = finiteNonNeg(attackDamage, 100_000F);
        armor = finiteNonNeg(armor, 1000F);
        armorToughness = finiteNonNeg(armorToughness, 1000F);
        movementSpeed = finiteNonNeg(movementSpeed, 2.0F);
        knockbackResistance = Mth.clamp(Float.isFinite(knockbackResistance) ? knockbackResistance : 0F, 0F, 1F);
        flyingSpeed = finiteNonNeg(flyingSpeed, 3.0F);
        width = Mth.clamp(Float.isFinite(width) && width > 0.1F ? width : 0.6F, 0.35F, 6.0F);
        height = Mth.clamp(Float.isFinite(height) && height > 0.1F ? height : 1.8F, 0.45F, 8.0F);
        eyeHeight = Mth.clamp(Float.isFinite(eyeHeight) && eyeHeight > 0.1F ? eyeHeight : height * 0.85F, 0.30F, 7.2F);
    }

    private static float finiteNonNeg(float v, float max) {
        return Float.isFinite(v) && v > 0F ? Math.min(max, v) : 0F;
    }

    public MorphStatsSnapshot withNativeInfected(boolean infected) {
        if (nativeInfected == infected) return this;
        return new MorphStatsSnapshot(maxHealth, attackDamage, armor, armorToughness,
                movementSpeed, knockbackResistance, flyingSpeed, width, height, eyeHeight,
                infected, fullCapture);
    }

    public boolean isEmpty() {
        return maxHealth <= 0F && attackDamage <= 0F && !nativeInfected && !fullCapture
                && Math.abs(width - 0.6F) < 1e-3F && Math.abs(height - 1.8F) < 1e-3F;
    }

    public static void encode(FriendlyByteBuf buf, MorphStatsSnapshot s) {
        if (s == null || s.isEmpty()) {
            buf.writeBoolean(false);
            return;
        }
        buf.writeBoolean(true);
        buf.writeFloat(s.maxHealth);
        buf.writeFloat(s.attackDamage);
        buf.writeFloat(s.armor);
        buf.writeFloat(s.armorToughness);
        buf.writeFloat(s.movementSpeed);
        buf.writeFloat(s.knockbackResistance);
        buf.writeFloat(s.flyingSpeed);
        buf.writeFloat(s.width);
        buf.writeFloat(s.height);
        buf.writeFloat(s.eyeHeight);
        buf.writeBoolean(s.nativeInfected);
        buf.writeBoolean(s.fullCapture);
    }

    public static MorphStatsSnapshot decode(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) {
            return EMPTY;
        }
        return new MorphStatsSnapshot(
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readBoolean());
    }

    public MorphStatsSnapshot asFullCapture() {
        if (isEmpty() || fullCapture) return this;
        float boost = 1.0F / 0.70F;
        return new MorphStatsSnapshot(
                Math.round(maxHealth * boost * 100.0F) / 100.0F,
                attackDamage * boost,
                armor * boost,
                armorToughness * boost,
                movementSpeed,
                knockbackResistance,
                flyingSpeed,
                width,
                height,
                eyeHeight,
                nativeInfected,
                true);
    }

    public static MorphStatsSnapshot capture(Mob mob, boolean fullCapture) {
        if (mob == null) return EMPTY;
        float hp = safeAttr(mob, Attributes.MAX_HEALTH, 20F);
        float atk = safeAttr(mob, Attributes.ATTACK_DAMAGE, 2F);
        float arm = safeAttr(mob, Attributes.ARMOR, 0F);
        float tough = safeAttr(mob, Attributes.ARMOR_TOUGHNESS, 0F);
        float spd = safeAttr(mob, Attributes.MOVEMENT_SPEED, 0.25F);
        float kb = safeAttr(mob, Attributes.KNOCKBACK_RESISTANCE, 0F);
        float fly = MorphBodyManager.isFlyingMorph(mob) ? safeAttr(mob, Attributes.FLYING_SPEED, 0F) : 0F;
        boolean infected = NativeInfection.active(mob)
                || mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost
                || com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(mob);
        return new MorphStatsSnapshot(
                hp, atk, arm, tough, spd, kb, fly,
                mob.getBbWidth(), mob.getBbHeight(), mob.getEyeHeight(),
                infected, true);
    }

    private static float safeAttr(Mob mob, Holder<Attribute> attr, float fallback) {
        var inst = mob.getAttribute(attr);
        if (inst == null) return fallback;
        double val = inst.getValue();
        return Double.isFinite(val) ? (float) Math.max(0.0D, val) : fallback;
    }
}
