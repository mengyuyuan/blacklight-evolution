package com.codex.blacklight.mixin;

import com.codex.blacklight.integration.lithium.LithiumVehicleCollision;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

import java.lang.reflect.Field;

/** Read the actual context captured by Lithium/Radium's lazy collision iterable without brittle synthetic @Shadow names. */
@Pseudo
@Mixin(targets="me.jellysquid.mods.lithium.common.entity.LithiumEntityCollisions$1",remap=false)
public abstract class OptionalLithiumCollisionContextMixin implements LithiumVehicleCollision.Query {
    @Unique private static volatile Field blacklight$moverField;
    @Unique private static volatile Field blacklight$queryField;
    @Unique private static volatile boolean blacklight$resolved;

    @Unique
    private void blacklight$resolveFields() {
        if (blacklight$resolved) return;
        Field mover = null, query = null;
        for (Field f : getClass().getDeclaredFields()) {
            Class<?> t = f.getType();
            if (Entity.class.isAssignableFrom(t) && mover == null) { f.setAccessible(true); mover = f; }
            else if (AABB.class.isAssignableFrom(t) && query == null) { f.setAccessible(true); query = f; }
        }
        blacklight$moverField = mover;
        blacklight$queryField = query;
        blacklight$resolved = true;
    }

    @Override public Entity blacklight$collisionMover() {
        blacklight$resolveFields();
        Field f = blacklight$moverField;
        if (f == null) return null;
        try { return (Entity) f.get(this); } catch (IllegalAccessException | ClassCastException e) { return null; }
    }

    @Override public AABB blacklight$collisionQuery() {
        blacklight$resolveFields();
        Field f = blacklight$queryField;
        if (f == null) return null;
        try { return (AABB) f.get(this); } catch (IllegalAccessException | ClassCastException e) { return null; }
    }
}
