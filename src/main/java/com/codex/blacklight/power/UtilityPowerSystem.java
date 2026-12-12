package com.codex.blacklight.power;

import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModWeaponSounds;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.sounds.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;

/** One defence and one sense coexist with the selected offensive power. */
public final class UtilityPowerSystem {
    public static final int DEFENSE = PowerForm.SHIELD.bit() | PowerForm.ARMOR.bit();
    public static boolean supported(PowerForm f) { return f == PowerForm.GAZE_VACUOLE || f == PowerForm.SOVEREIGN_WINGS || f == PowerForm.SHIELD || f == PowerForm.ARMOR || f == PowerForm.THERMAL_VISION || f == PowerForm.INFECTED_VISION; }
    public static boolean active(Player p, PowerForm form) {
        if(!p.isAlive()||!ModAttachments.available(p))return false;
        var state = ModAttachments.peekData(p, ModAttachments.PLAYER_STATE);
        return state.isInfected() && state.isPrototypeMode() && (ModAttachments.peekData(p, ModAttachments.UTILITY_POWERS) & form.bit()) != 0;
    }
    public static boolean shieldReady(Player p) { return active(p, PowerForm.SHIELD) && !com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.UTILITY_STATE).broken(); }
    public static boolean perfectParryActive(Player p) {
        return shieldReady(p)
                && ModAttachments.getData(p, ModAttachments.PLAYER_STATE).hasCombatSkill(CombatSkill.HELLER_SHIELD_PARRY)
                && HellerWeaponRules.isPerfectParryWindow(p.level().getGameTime(), ModAttachments.getData(p, ModAttachments.UTILITY_STATE).changedAt());
    }
    public static void refundShield(ServerPlayer p, float amount) {
        var s = ModAttachments.getData(p, ModAttachments.UTILITY_STATE);
        long now = p.level().getGameTime();
        float hp = Math.min(UtilityState.SHIELD_CAPACITY, Math.max(0F, s.shield() + amount));
        publish(p, new UtilityState(hp, 0, s.changedAt(), s.previousDefense(), now));
    }
    public static float visualWeight(Player p, PowerForm form, float partial) {
        if (!p.isAlive() || !com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).isInfected() || !com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).isPrototypeMode()) return 0;
        var s = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.UTILITY_STATE);
        float age = p.level().getGameTime() - s.changedAt() + partial;
        // Native shield scale speed is 7/s deploying and 3/s retracting.
        // Armor body-pose fade is independent from the 121-frame native plate timeline.
        float duration = form == PowerForm.ARMOR ? (active(p, form) ? 2F : 9F) : 20F / (active(p, form) ? 7F : 3F);
        float blend = com.codex.blacklight.util.MathCompat.clamp(age / duration, 0, 1);
        float weight = active(p, form) ? blend : (s.previousDefense() & form.bit()) != 0 ? 1 - blend : 0;
        if (form == PowerForm.SHIELD && s.broken()) weight *= 1 - com.codex.blacklight.util.MathCompat.clamp((p.level().getGameTime() - s.hitAt() + partial) / 5F, 0, 1);
        return weight;
    }
    public static Vec3 shieldForward(Player p){
        Vec3 velocity=p.getDeltaMovement().multiply(1,0,1);
        var weapon=ModAttachments.getData(p,ModAttachments.WEAPON_VISUAL);
        float facing=weapon.spec()!=null?weapon.yaw():p.onGround()&&velocity.lengthSqr()>.0064
                ?(float)Math.toDegrees(Math.atan2(-velocity.x,velocity.z)):p.yBodyRot;
        return Vec3.directionFromRotation(0,facing);
    }
    public static boolean shieldFaces(Player p,Vec3 toward){
        Vec3 flat=toward.multiply(1,0,1);return flat.lengthSqr()>1e-6&&shieldForward(p).dot(flat.normalize())>=.35;
    }
    public static void spendShield(ServerPlayer p,float amount){
        var s=ModAttachments.getData(p,ModAttachments.UTILITY_STATE);long now=p.level().getGameTime();float hp=Math.max(0,s.shield()-amount);
        publish(p,new UtilityState(hp,hp<=0?now+UtilityState.REBUILD_TICKS:0,s.changedAt(),s.previousDefense(),now));
        if(hp<=0)ModWeaponSounds.defense(p,PowerForm.SHIELD,"break",p.position(),1);
    }
    public static boolean parkourAllowed(Player p) { return !active(p, PowerForm.ARMOR); }
    public static void toggle(ServerPlayer p, PowerForm form) {
        if (!supported(form)) return;
        int old = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.UTILITY_POWERS);
        if ((old & form.bit()) == 0 && ParasiteSystem.blocked(p, form)) return;
        int group = form==PowerForm.SOVEREIGN_WINGS || form==PowerForm.GAZE_VACUOLE ? form.bit() : (form.bit() & DEFENSE) != 0 ? DEFENSE : PowerForm.THERMAL_VISION.bit() | PowerForm.INFECTED_VISION.bit();
        int mask = (old & form.bit()) != 0 ? old & ~form.bit() : (old & ~group) | form.bit();
        if (group == DEFENSE) {
            var s = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.UTILITY_STATE);
            publish(p, new UtilityState(s.shield(), s.recoverAt(), p.level().getGameTime(), old & DEFENSE, s.hitAt()));
        }
        com.codex.blacklight.registry.ModAttachments.setData(p, ModAttachments.UTILITY_POWERS, mask); attributes(p);
        if(form==PowerForm.SOVEREIGN_WINGS)com.codex.blacklight.movement.WingFlightSystem.transform(p,(mask&form.bit())!=0);
        if(group==DEFENSE)ModWeaponSounds.defense(p,form,(mask & form.bit()) != 0 ? "deploy" : "retract",p.position(),1);
        else p.level().playSound(null, p.blockPosition(), SoundEvents.SCULK_CATALYST_BLOOM, SoundSource.PLAYERS, .5F, (mask & form.bit()) != 0 ? .8F : 1.3F);
    }
    private static final java.util.UUID ARMOR_PLATE_ID = CombatScale.modifierId(new ResourceLocation("blacklight", "armor_plate"));
    private static final java.util.UUID ARMOR_TOUGHNESS_ID = CombatScale.modifierId(new ResourceLocation("blacklight", "armor_toughness"));
    private static final java.util.UUID ARMOR_WEIGHT_ID = CombatScale.modifierId(new ResourceLocation("blacklight", "armor_weight"));
    private static final java.util.UUID ARMOR_STABILITY_ID = CombatScale.modifierId(new ResourceLocation("blacklight", "armor_stability"));
    private static void publish(ServerPlayer p, UtilityState s) { com.codex.blacklight.registry.ModAttachments.setData(p, ModAttachments.UTILITY_STATE, s); }
    private static void modifier(ServerPlayer p, Attribute type, java.util.UUID id, String debugName, double value, AttributeModifier.Operation operation, boolean enabled) {
        var attribute = p.getAttribute(type); if (attribute == null) return;
        if (enabled && attribute.getModifier(id)==null) attribute.addTransientModifier(new AttributeModifier(id, debugName, value, operation));
        else if (!enabled) attribute.removeModifier(id);
    }
    private static void attributes(ServerPlayer p) {
        boolean armor = active(p, PowerForm.ARMOR);
        // Remove RC28 plate bonuses: the new explicit resistance must not stack with them.
        modifier(p, Attributes.ARMOR, ARMOR_PLATE_ID, "blacklight:armor_plate", 0, AttributeModifier.Operation.ADDITION, false);
        modifier(p, Attributes.ARMOR_TOUGHNESS, ARMOR_TOUGHNESS_ID, "blacklight:armor_toughness", 0, AttributeModifier.Operation.ADDITION, false);
        modifier(p, Attributes.MOVEMENT_SPEED, ARMOR_WEIGHT_ID, "blacklight:armor_weight", -.25, AttributeModifier.Operation.MULTIPLY_TOTAL, armor);
        modifier(p, Attributes.KNOCKBACK_RESISTANCE, ARMOR_STABILITY_ID, "blacklight:armor_stability", .6, AttributeModifier.Operation.ADDITION, armor);
    }
    @SubscribeEvent public static void tick(PlayerTickEvent e) {
        if (!com.codex.blacklight.registry.ModAttachments.available(e.player)) { return; }
        if(e.phase != net.minecraftforge.event.TickEvent.Phase.END)return;
        if (!(e.player instanceof ServerPlayer p)) return;
        var state = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        if (!p.isAlive() || !state.isInfected() || !state.isPrototypeMode()) {
            boolean dirty = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.UTILITY_POWERS) != 0;
            if (dirty) com.codex.blacklight.registry.ModAttachments.setData(p, ModAttachments.UTILITY_POWERS, 0);
            if (dirty || p.tickCount % 20 == 0) attributes(p);
            return;
        }
        var s = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.UTILITY_STATE);
        if (s.broken() && p.level().getGameTime() >= s.recoverAt()) {
            publish(p, new UtilityState(UtilityState.SHIELD_CAPACITY, 0, active(p, PowerForm.SHIELD) ? p.level().getGameTime() : s.changedAt(), active(p, PowerForm.SHIELD) ? 0 : s.previousDefense(), s.hitAt()));
            if (active(p, PowerForm.SHIELD)) ModWeaponSounds.defense(p,PowerForm.SHIELD,"deploy",p.position(),1);
        }
        // Native states 0/1 heal only while retracting/retracted. Deployed state 3 does not.
        else if (!s.broken() && !active(p, PowerForm.SHIELD) && s.shield() < UtilityState.SHIELD_CAPACITY
                && p.level().getGameTime() - s.hitAt() >= UtilityState.HEAL_DELAY_TICKS) {
            if (p.tickCount % 5 == 0 || s.shield() + UtilityState.HEAL_PER_TICK * 5 >= UtilityState.SHIELD_CAPACITY) {
                float nextShield = Math.min(UtilityState.SHIELD_CAPACITY, s.shield() + UtilityState.HEAL_PER_TICK * 5);
                publish(p, new UtilityState(nextShield, 0, s.changedAt(), s.previousDefense(), s.hitAt()));
            }
        }
        if (p.tickCount % 5 == 0) attributes(p);
    }
    private static void meleeContact(ServerPlayer p,net.minecraft.world.damagesource.DamageSource source,float force,boolean shield) {
        if (!(source.getDirectEntity() instanceof net.minecraft.world.entity.LivingEntity attacker)
                || source.is(DamageTypeTags.IS_PROJECTILE) || attacker!=source.getEntity()) return;
        var from=attacker.getEyePosition();
        var center=p.getBoundingBox().getCenter();
        var incoming=center.subtract(from).normalize();
        if (incoming.lengthSqr()<.5) return;
        var point=p.getBoundingBox().clip(from,center).orElse(center);
        ProjectileDefenseSystem.recordContact(p,point,incoming,Math.min(1.25F,force),shield,force>=.65F);
    }
    @SubscribeEvent public static void damage(LivingHurtEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !Float.isFinite(e.getAmount()) || e.getAmount() <= 0 || e.isCanceled()) return;
        var source = e.getSource();
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) || source.is(DamageTypeTags.BYPASSES_ARMOR)) return;
        if (active(p, PowerForm.ARMOR)) {
            if(source.getDirectEntity()!=null){
                float force=Math.min(1,e.getAmount()*CombatScale.units(p)/20F);
                meleeContact(p,source,force,false);
                ModWeaponSounds.defense(p,PowerForm.ARMOR,force>=.5F?"heavy":"hit",p.position(),force);
                com.codex.blacklight.forge.PacketDistributor.sendToPlayer(p,new com.codex.blacklight.network.PhysicalFeedbackPayload(
                        com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.SHIELD_BRACE,Math.max(.45F,force)));
            }
            e.setAmount(e.getAmount() * .525F); return;
        }
        if (!shieldReady(p) || com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING)) return;
        Vec3 pos = source.getSourcePosition(); if (pos == null) return;
        Vec3 toward = pos.subtract(p.position()).multiply(1, 0, 1);
        if (toward.lengthSqr() < 1.0e-6) return;
        if (!shieldFaces(p,toward)) return;
        var s = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.UTILITY_STATE);
        long now = p.level().getGameTime();
        if (perfectParryActive(p) && !source.is(DamageTypeTags.IS_PROJECTILE)) {
            e.setCanceled(true);
            refundShield(p, HellerWeaponRules.PARRY_SHIELD_REFUND);
            meleeContact(p, source, 1.25F, true);
            if (source.getEntity() instanceof net.minecraft.world.entity.LivingEntity attacker && attacker != p
                    && (!(attacker instanceof Player other) || p.canHarmPlayer(other))) {
                Vec3 pushDir = attacker.position().subtract(p.position()).multiply(1, 0, 1);
                Vec3 dir = pushDir.lengthSqr() > 1.0E-5 ? pushDir.normalize() : toward.normalize().scale(-1);
                float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
                com.codex.blacklight.combat.ImpactControl.begin(attacker,
                        new com.codex.blacklight.combat.ImpactProfile(com.codex.blacklight.combat.HitReaction.HEAVY,
                                com.codex.blacklight.combat.ImpactProfile.BACKHAND, HellerWeaponRules.PARRY_STUN_TICKS,
                                HellerWeaponRules.PARRY_KNOCKBACK, 0.32, true),
                        yaw);
                attacker.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.WEAKNESS, 80, 1, false, true));
                attacker.setDeltaMovement(dir.scale(HellerWeaponRules.PARRY_KNOCKBACK).add(0.0, 0.32, 0.0));
                attacker.hurtMarked = true;
                float counter = CombatScale.weaponContact(attacker,
                        com.codex.blacklight.item.SymbioteCharm.attackBase(p, HellerWeaponRules.PARRY_COUNTER_DAMAGE));
                attacker.hurt(p.damageSources().playerAttack(p), counter);
            }
            var sparkAt = p.getEyePosition().add(toward.normalize().scale(0.85)).subtract(0.0, 0.30, 0.0);
            p.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT, sparkAt.x, sparkAt.y, sparkAt.z, 18, 0.25, 0.25, 0.25, 0.32);
            p.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.CRIMSON_SPORE, sparkAt.x, sparkAt.y, sparkAt.z, 14, 0.28, 0.28, 0.28, 0.08);
            ModWeaponSounds.defense(p, PowerForm.SHIELD, "deflect", p.position(), 1.0F);
            p.level().playSound(null, sparkAt.x, sparkAt.y, sparkAt.z, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.45F, 1.45F);
            com.codex.blacklight.forge.PacketDistributor.sendToPlayer(p, new com.codex.blacklight.network.PhysicalFeedbackPayload(
                    com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.SHIELD_PARRY, 1.25F));
            com.codex.blacklight.world.FieldNotes.record(p, net.minecraft.network.chat.Component.translatable("message.blacklight.shield_perfect_parry"));
            return;
        }
        float units=Math.max(1.0e-4F,CombatScale.units(p));
        double incoming=(double)e.getAmount()*units;
        float hp = (float)Math.max(0.0, s.shield() - incoming);
        // Native ShieldPower subtracts absorbed health from the incoming amount; overflow passes through.
        publish(p, new UtilityState(hp, hp <= 0 ? now + UtilityState.REBUILD_TICKS : 0, s.changedAt(), s.previousDefense(), now));
        // Shield durability is in displayed health points. Return overflow to the
        // armor pipeline's original units; CombatScale converts once after armor.
        double remaining = Math.max(0.0, incoming - s.shield())/units;
        if (remaining <= 0.0) e.setCanceled(true); else e.setAmount((float)Math.min(Float.MAX_VALUE, remaining));
        meleeContact(p,source,(float)Math.min(1.25,incoming/20.0),true);
        ModWeaponSounds.defense(p,PowerForm.SHIELD,hp<=0?"break":incoming>=10?"heavy":"hit",p.position(),(float)Math.min(1.0,incoming/20.0));
        var sparkAt=p.getEyePosition().add(toward.normalize().scale(.75)).subtract(0,.35,0);
        p.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT,sparkAt.x,sparkAt.y,sparkAt.z,hp<=0?10:6,.18,.18,.18,.2);
        com.codex.blacklight.forge.PacketDistributor.sendToPlayer(p,new com.codex.blacklight.network.PhysicalFeedbackPayload(
                hp<=0?com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.SHIELD_BRACE:com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.SHIELD_PARRY,
                hp<=0?1.15F:(float)net.minecraft.util.Mth.clamp(incoming/18.0,.55,1.0)));
        // Surface debris is emitted once by each client from the posed shield,
        // instead of spawning unrelated critical-hit particles inside the torso.
    }
}
