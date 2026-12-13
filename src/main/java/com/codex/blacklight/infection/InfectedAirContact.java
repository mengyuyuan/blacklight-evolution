package com.codex.blacklight.infection;

import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.vehicle.VehicleDamageBridge;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A living crew member can stand in for the aircraft during mob target selection. */
public final class InfectedAirContact {
    private InfectedAirContact() {}

    public static BlackwatchHelicopter aircraft(Entity target) {
        if (target instanceof BlackwatchHelicopter craft) return craft;
        return target != null && target.getRootVehicle() instanceof BlackwatchHelicopter craft ? craft : null;
    }

    private static boolean proxy(Entity actor) {
        return MorphBodyManager.isAnyMorphProxy(actor) || MorphBodyManager.ownerOf(actor) != null;
    }

    /** Consume even a rejected airframe contact so it cannot fall through to passenger damage. */
    public static boolean intercepts(Mob actor, Entity target) {
        return actor != null && aircraft(target) != null && !proxy(actor);
    }

    public static boolean hostile(Mob actor, BlackwatchHelicopter craft) {
        if (actor == null || craft == null || craft.phase() == BlackwatchHelicopter.Phase.CRASH
                || craft.pilot().owned() || actor.getRootVehicle() == craft || actor.isAlliedTo(craft)
                || proxy(actor) || !BlacklightInfectionSystem.isInfected(actor)
                || !VehicleDamageBridge.aircraftPermitted(actor, craft)) return false;
        var operator = craft.combat().operator();
        return operator != null && operator.getVehicle() == craft && operator.level() == craft.level()
                && operator.faction() == MilitaryFaction.BLACKWATCH && !proxy(operator)
                && !operator.isAlliedTo(actor);
    }

    /** Called only for confirmed contacts. Recheck crew changes while a projectile was in flight. */
    public static boolean hit(Mob actor, Entity target, DamageSource source, float amount, Vec3 contact) {
        var craft = aircraft(target);
        if (!hostile(actor, craft) || source == null || source.getEntity() != actor
                || !Float.isFinite(amount) || amount <= 0 || contact == null || !Double.isFinite(contact.lengthSqr())) return false;
        var direct = source.getDirectEntity();
        var from = direct == null || direct == actor ? actor.getEyePosition() : direct.position();
        if (actor.level().clip(new ClipContext(from, contact, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, actor))
                .getType() != HitResult.Type.MISS) return false;
        return craft.hurtAt(source, amount, contact);
    }
}
