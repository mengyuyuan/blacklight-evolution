package com.codex.blacklight.disguise;

import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryUav;
import com.codex.blacklight.firearms.FirearmsCombat;
import com.codex.blacklight.firearms.FirearmAim;
import com.codex.blacklight.firearms.WeaponCatalog;
import com.codex.blacklight.military.UavRecon;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** Player-directed abilities for forms whose normal AI needs squad state or an autonomous patrol. */
public final class MorphIntrinsicSkills {
    private static final String TROOPER = "preset:trooper_strike";
    private static final String HEAVY = "preset:heavy_strike";
    private static final String SCAN = "preset:recon_mark";

    private MorphIntrinsicSkills() {}

    public static boolean handles(String skillId) {
        return TROOPER.equals(skillId) || HEAVY.equals(skillId) || SCAN.equals(skillId);
    }

    private static String skillIdFor(String typeId) {
        return switch (typeId) {
            case "blacklight:blackwatch_soldier", "blacklight:blackwatch_team_leader",
                    "blacklight:blackwatch_officer", "blacklight:blackwatch_commander",
                    "blacklight:military_soldier", "blacklight:military_team_leader",
                    "blacklight:military_officer", "blacklight:military_commander" -> TROOPER;
            case "blacklight:blackwatch_heavy", "blacklight:military_heavy" -> HEAVY;
            case "blacklight:recon_uav" -> SCAN;
            default -> "";
        };
    }

    static CapturedSkill skillFor(String typeId) {
        String id = skillIdFor(typeId);
        String label = switch (id) {
            case TROOPER -> "士兵射击";
            case HEAVY -> "重装射击";
            case SCAN -> "侦察标记";
            default -> null;
        };
        if (label == null) return null;
        return new CapturedSkill(id, label, CapturedSkill.SkillKind.PRESET_BOSS,
                SCAN.equals(id) ? UavRecon.REPORT_TICKS : 20, 0, id.substring("preset:".length()));
    }

    public static boolean execute(ServerPlayer player, Mob body, CapturedSkill skill, float charge) {
        if (player == null || body == null || skill == null || !player.isAlive() || player.isSpectator()
                || !body.isAlive() || body.level() != player.level() || MorphBodyManager.activeBody(player) != body
                || !player.getUUID().equals(MorphBodyManager.ownerOf(body))) return false;
        String id = skill.skillId();
        String typeId = BuiltInRegistries.ENTITY_TYPE.getKey(body.getType()).toString();
        if (!handles(id) || !id.equals(skillIdFor(typeId))) return false;

        if (body instanceof MilitaryUav && SCAN.equals(id)) {
            Contact contact = aimedContact(player, player.getEyePosition(), 22, null);
            if (contact == null) return false;
            LivingEntity target = contact.target();
            var mark = new MobEffectInstance(MobEffects.GLOWING, UavRecon.REPORT_TICKS, 0, false, false, true);
            return target.addEffect(mark, player) && target.hasEffect(MobEffects.GLOWING);
        }
        if (!(body instanceof MilitarySoldier soldier) || !soldier.equipped()
                || soldier.heavy() != HEAVY.equals(id)) return false;

        // Use the same sight, muzzle and damage as the issued player gun. No autonomous goal,
        // synthetic aim anchor, inventory transfer or secondary splash effect.
        var profile = soldier.heavy() ? WeaponCatalog.MACHINE_GUN : WeaponCatalog.RIFLE;
        Vec3 origin = player.getEyePosition().add(0, -.18, 0);
        Contact contact = aimedContact(player, origin, profile.range(), FirearmAim.direction(player, profile));
        if (contact == null) return false;
        LivingEntity target = contact.target();
        float health = target.getHealth(), absorption = target.getAbsorptionAmount();
        FirearmsCombat.fire(player, profile, contact.direction(), 1F);
        return confirmedHit(health, absorption, target.getHealth(), target.getAbsorptionAmount());
    }

    private record Contact(LivingEntity target, Vec3 direction) {}

    /** A scan starts at the eye. A soldier supplies its actual muzzle direction. */
    private static Contact aimedContact(ServerPlayer player, Vec3 from, double range, Vec3 shot) {
        var selection = CombatTargeting.lockedSelection(player);
        Vec3 view = FirearmAim.view(player);
        Vec3 direction = shot == null ? view : shot;
        LivingEntity selected = null;
        if (selection != null) {
            Vec3 point = selection.point(player);
            if (FirearmAim.insideLockCone(view, point.subtract(player.getEyePosition()))) {
                if (!(selection.target() instanceof LivingEntity living)
                        || !selection.visibleWithinRange(player, range)) return null;
                selected = living;
                if (shot == null) direction = point.subtract(from).normalize();
            }
        }
        if (direction.lengthSqr() < .99) return null;
        Vec3 end = com.codex.blacklight.military.aircraft.HelicopterShotPath.loadedEnd(player.serverLevel(), from, from.add(direction.scale(range)));
        var hit = FirearmsCombat.firstBulletBody(player.serverLevel(), player, from, end);
        if (hit == null) return null;
        LivingEntity target = CombatTargeting.resolveTarget(hit.getEntity());
        // An intervening friendly blocks the skill. Never search through it for another candidate.
        if (target == null || (selected != null && selected != target) || !CombatTargeting.selectable(player, target)
                || !MorphSkillExecutor.isValidSkillTarget(player, target) || FirearmsCombat.protectedTarget(player, target)
                || !CombatTargeting.clearRay(player, from, hit.getLocation()) || !CombatTargeting.visible(player, target)) {
            return null;
        }
        return new Contact(target, direction);
    }

    static boolean confirmedHit(float before, float shield, float after, float remainingShield) {
        return after < before || remainingShield < shield;
    }
}
