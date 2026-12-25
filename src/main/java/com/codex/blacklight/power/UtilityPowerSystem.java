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
        return ShieldGuard.window(p);
    }
    static void completeParry(ServerPlayer p, float amount,Vec3 toward,boolean heavy,boolean ranged) {
        var s = ModAttachments.getData(p, ModAttachments.UTILITY_STATE);
        long now = p.level().getGameTime();
        float hp = Math.min(UtilityState.SHIELD_CAPACITY, Math.max(0F, s.shield() + amount));
        var pulse=ParryPulse.Contact.from(now,toward,p.getYRot(),heavy,ranged);
        publish(p,s.health(hp,0,now).withGuard(s.guard().consume(pulse)));
    }
    public static float visualWeight(Player p, PowerForm form, float partial) {
        if (!p.isAlive() || !com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).isInfected() || !com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).isPrototypeMode()) return 0;
        var s = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.UTILITY_STATE);
        float age = p.level().getGameTime() - s.changedAt() + partial;
        // The single shield grows at 7/s and retracts at 3/s.
        // Armor body-pose fade is independent from the 121-frame native plate timeline.
        float duration = form == PowerForm.ARMOR ? (active(p, form) ? 2F : 9F) : 20F / (active(p, form) ? 7F : 3F);
        // Keep hands and upper body visible through the paired shell's 0.4 s retraction.
        if (form == PowerForm.SHIELD && !active(p, form) && ShieldGuard.dual(p)) duration = 8F;
        float blend = com.codex.blacklight.util.MathCompat.clamp(age / duration, 0, 1);
        float weight = active(p, form) ? blend : (s.previousDefense() & form.bit()) != 0 ? 1 - blend : 0;
        if (form == PowerForm.SHIELD && s.broken()) weight *= 1 - com.codex.blacklight.util.MathCompat.clamp((p.level().getGameTime() - s.hitAt() + partial) / 5F, 0, 1);
        return weight;
    }
    public static Vec3 shieldForward(Player p){
        if(ShieldGuard.dual(p))return Vec3.directionFromRotation(0,p.getYRot());
        Vec3 velocity=p.getDeltaMovement().multiply(1,0,1);
        var weapon=ModAttachments.getData(p,ModAttachments.WEAPON_VISUAL);
        float facing=weapon.spec()!=null?weapon.yaw():p.onGround()&&velocity.lengthSqr()>.0064
                ?(float)Math.toDegrees(Math.atan2(-velocity.x,velocity.z)):p.getYRot();
        return Vec3.directionFromRotation(0,facing);
    }
    public static boolean shieldFaces(Player p,Vec3 toward){
        return (ShieldGuard.dual(p) && Double.isFinite(toward.lengthSqr()) && toward.lengthSqr()>1e-6)
                || shieldFront(p,toward);
    }
    /** Timed counters and the single shield both use the original facing arc. */
    public static boolean shieldFront(Player p,Vec3 toward){
        Vec3 flat=toward.multiply(1,0,1);return flat.lengthSqr()>1e-6&&shieldForward(p).dot(flat.normalize())>=.35;
    }
    public static void spendShield(ServerPlayer p,float amount){
        var s=ModAttachments.getData(p,ModAttachments.UTILITY_STATE);long now=p.level().getGameTime();float hp=Math.max(0,s.shield()-amount);
        publish(p,s.health(hp,hp<=0?now+UtilityState.REBUILD_TICKS:0,now));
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
            long now=p.level().getGameTime();
            boolean raise=form==PowerForm.SHIELD && (mask & form.bit())!=0 && !s.broken() && ShieldGuard.dual(p);
            publish(p,new UtilityState(s.shield(),s.recoverAt(),now,old & DEFENSE,s.hitAt(),s.guard().raise(now,raise)));
        }
        com.codex.blacklight.registry.ModAttachments.setData(p, ModAttachments.UTILITY_POWERS, mask); attributes(p);
        if(form==PowerForm.SOVEREIGN_WINGS)com.codex.blacklight.movement.WingFlightSystem.transform(p,(mask&form.bit())!=0);
        if(group==DEFENSE)ModWeaponSounds.defense(p,form,(mask & form.bit()) != 0 ? "deploy" : "retract",p.position(),1);
        else {
            boolean opening=(mask & form.bit())!=0;
            boolean wings=form==PowerForm.SOVEREIGN_WINGS;
            String cue=wings ? (opening?"move.wing_open":"move.wing_fold") : (opening?"sense.open":"sense.close");
            ModWeaponSounds.spatial(p,cue,p.getEyePosition(),wings?.60F:.37F,1F);
        }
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
            publish(p, new UtilityState(UtilityState.SHIELD_CAPACITY, 0, active(p, PowerForm.SHIELD) ? p.level().getGameTime() : s.changedAt(), active(p, PowerForm.SHIELD) ? 0 : s.previousDefense(), s.hitAt(),s.guard().lower()));
            ModWeaponSounds.spatial(p,"defense.shield.rebuild",p.position(),active(p, PowerForm.SHIELD)?.62F:.32F,1F);
        }
        // Native states 0/1 heal only while retracting/retracted. Deployed state 3 does not.
        else if (!s.broken() && !active(p, PowerForm.SHIELD) && s.shield() < UtilityState.SHIELD_CAPACITY
                && p.level().getGameTime() - s.hitAt() >= UtilityState.HEAL_DELAY_TICKS) {
            if (p.tickCount % 5 == 0 || s.shield() + UtilityState.HEAL_PER_TICK * 5 >= UtilityState.SHIELD_CAPACITY) {
                float nextShield = Math.min(UtilityState.SHIELD_CAPACITY, s.shield() + UtilityState.HEAL_PER_TICK * 5);
                publish(p, s.health(nextShield,0,s.hitAt()));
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
        ProjectileDefenseSystem.recordContact(p,point,incoming,Math.min(1.25F,force),shield,force>=.65F || (shield && ShieldGuard.dual(p) && !shieldFront(p,incoming.scale(-1))));
    }
    @SubscribeEvent public static void damage(LivingHurtEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !Float.isFinite(e.getAmount()) || e.getAmount() <= 0 || e.isCanceled()) return;
        var source = e.getSource();
        if (source.getEntity() instanceof Player opponent && opponent!=p && shieldReady(p)
                && (com.codex.blacklight.combat.MultiplayerRules.areAllies(opponent,p)
                || !opponent.canHarmPlayer(p) || !p.serverLevel().getServer().isPvpAllowed())) {
            e.setCanceled(true);
            com.codex.blacklight.combat.GuardContact.intercepted(p,source,false);
            return;
        }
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
        if (ShieldGuard.counter(source) || !shieldReady(p) || com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING)) return;
        Vec3 pos = source.getSourcePosition(); if (pos == null) return;
        Vec3 toward = pos.subtract(p.position()).multiply(1, 0, 1);
        if (toward.lengthSqr() < 1.0e-6) {
            if (!ShieldGuard.dual(p) || !(source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.Projectile shot)) return;
            toward=shot.getDeltaMovement().scale(-1);
        }
        if (!shieldFaces(p,toward)) return;
        var s = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.UTILITY_STATE);
        long now = p.level().getGameTime();
        if (ShieldGuard.accepts(p,shieldFront(p,toward)) && !source.is(DamageTypeTags.IS_PROJECTILE)
                && !source.is(DamageTypeTags.IS_EXPLOSION) && source.getDirectEntity()==source.getEntity()
                && source.getEntity() instanceof net.minecraft.world.entity.LivingEntity striker
                && ShieldGuard.allowReturn(p,striker)) {
            e.setCanceled(true);
            com.codex.blacklight.combat.GuardContact.intercepted(p,source,true);
            boolean heavy=e.getAmount()*CombatScale.units(p)>=10F;
            completeParry(p, HellerWeaponRules.PARRY_SHIELD_REFUND,toward,heavy,false);
            meleeContact(p, source, heavy?1.25F:.76F, true);
            boolean duel=striker instanceof Player;
            Vec3 dir=toward.normalize();
            float yaw=(float)Math.toDegrees(Math.atan2(-dir.x,dir.z));
            if (striker instanceof ServerPlayer other && com.codex.blacklight.combat.WeaponCombatSystem.active(other))
                com.codex.blacklight.combat.WeaponCombatSystem.cancel(other);
            // A player never takes a larger launch or a longer stagger for a heavy swing.
            double push=duel?(heavy?.48:.38):HellerWeaponRules.PARRY_KNOCKBACK*(heavy?1:.78);
            double lift=duel?.12:heavy?.32:.22;
            // PlayerPoise supplies the shorter flinch and its existing recovery immunity.
            com.codex.blacklight.combat.ImpactControl.begin(striker,
                    new com.codex.blacklight.combat.ImpactProfile(com.codex.blacklight.combat.HitReaction.HEAVY,
                            com.codex.blacklight.combat.ImpactProfile.BACKHAND, heavy?HellerWeaponRules.PARRY_STUN_TICKS:24,
                            push,lift,true),yaw);
            if(!duel)striker.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.WEAKNESS,80,1,false,true));
            float counter=CombatScale.weaponContact(striker,com.codex.blacklight.item.SymbioteCharm.attackBase(p,
                    duel?HellerWeaponRules.PARRY_COUNTER_DAMAGE*.5F:HellerWeaponRules.PARRY_COUNTER_DAMAGE));
            ShieldGuard.respond(p,striker,DuelGuard.counter(striker,counter));
            striker.setDeltaMovement(dir.scale(push).add(0,lift,0));
            striker.hurtMarked=true;
            var sparkAt = p.getEyePosition().add(toward.normalize().scale(.88)).subtract(0,.55,0);
            // The client draws the parry at the moving plates. Keep the world contact small.
            p.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.CRIMSON_SPORE, sparkAt.x, sparkAt.y, sparkAt.z, 5, .16, .09, .06, .035);
            ModWeaponSounds.defense(p, PowerForm.SHIELD, "parry", sparkAt, heavy?1F:.74F);
            com.codex.blacklight.forge.PacketDistributor.sendToPlayer(p, new com.codex.blacklight.network.PhysicalFeedbackPayload(
                    com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.SHIELD_PARRY, heavy?1.25F:.84F));
            com.codex.blacklight.world.FieldNotes.record(p, net.minecraft.network.chat.Component.translatable("message.blacklight.shield_perfect_parry"));
            return;
        }
        float units=Math.max(1.0e-4F,CombatScale.units(p));
        double incoming=(double)e.getAmount()*units;
        double pressure = 1;
        if (source.getEntity() instanceof ServerPlayer rival && rival != p && source.getDirectEntity() == rival
                && !source.is(DamageTypeTags.IS_PROJECTILE) && !source.is(DamageTypeTags.IS_EXPLOSION)) {
            var move = ModAttachments.peekData(rival, ModAttachments.WEAPON_VISUAL, com.codex.blacklight.combat.WeaponVisual.EMPTY).spec();
            boolean hammer = move != null && move.form == PowerForm.HAMMERFISTS;
            pressure = DuelGuard.pressure(hammer, rival.getMainHandItem().getItem() instanceof net.minecraft.world.item.AxeItem,
                    incoming, com.codex.blacklight.config.MultiplayerConfig.heavyShieldCost());
        }
        float hp = DuelGuard.shieldLeft(incoming, s.shield(), pressure);
        // Native ShieldPower subtracts absorbed health from the incoming amount; overflow passes through.
        publish(p, s.health(hp,hp<=0?now+UtilityState.REBUILD_TICKS:0,now));
        // Shield durability is in displayed health points. Return overflow to the
        // armor pipeline's original units; CombatScale converts once after armor.
        double remaining = DuelGuard.overflow(incoming, s.shield(), pressure)/units;
        if (remaining <= 0.0) {
            e.setCanceled(true);
            com.codex.blacklight.combat.GuardContact.intercepted(p,source,true);
        } else e.setAmount((float)Math.min(Float.MAX_VALUE, remaining));
        meleeContact(p,source,hp<=0?1.25F:(float)Math.min(1.25,incoming*pressure/20.0),true);
        if (hp <= 0 && pressure > 1) {
            p.knockback(.34, toward.x, toward.z);
            p.hurtMarked = true;
        }
        var sparkAt=p.getEyePosition().add(toward.normalize().scale(.75)).subtract(0,.35,0);
        ModWeaponSounds.defense(p,PowerForm.SHIELD,hp<=0?"break":incoming>=10?"heavy":"hit",sparkAt,(float)Math.min(1.0,incoming/20.0));
        p.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT,sparkAt.x,sparkAt.y,sparkAt.z,hp<=0?5:2,.11,.13,.11,.09);
        com.codex.blacklight.forge.PacketDistributor.sendToPlayer(p,new com.codex.blacklight.network.PhysicalFeedbackPayload(
                com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.SHIELD_BRACE,
                hp<=0?1.15F:(float)net.minecraft.util.Mth.clamp(incoming/18.0,.55,1.0)));
        // Surface debris is emitted once by each client from the posed shield,
        // instead of spawning unrelated critical-hit particles inside the torso.
    }
}
