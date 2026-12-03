package com.codex.blacklight.compat;

import com.codex.blacklight.city.HydraTransport;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Reflection-only boundary for optional Epic Fight hooks.
 *
 * No Epic Fight classes are linked into Blacklight's runtime class path. The
 * optional Mixin passes its event hook here and the original event is always
 * dispatched before Blacklight applies its Prototype-mode cancellation rule.
 */
public final class EpicFightBlacklightBridge {
    private EpicFightBlacklightBridge() {}

    public static Object postEpicFightModeEvent(Object hook, Object event, Object listener) {
        final Object posted;
        try {
            Method dispatch = findCompatibleMethod(hook == null ? null : hook.getClass(),
                    "postWithListener", event, listener);
            if (dispatch == null) throw new NoSuchMethodException("postWithListener(2 args)");
            dispatch.setAccessible(true);
            posted = dispatch.invoke(hook, event, listener);
        } catch (Throwable error) {
            throw new IllegalStateException("Blacklight/Epic Fight event dispatch failed", unwrap(error));
        }

        // The event hook must still notify Epic Fight listeners. Only cancel the
        // mode event afterwards, and only for Blacklight's active Prototype form.
        return gatePostedModeEvent(event, posted);
    }

    public static Object gatePostedModeEvent(Object event, Object posted) {
        try {
            Object patch = invokeNoArgs(event, "getPlayerPatch");
            Object original = originalEntity(patch);
            if (original instanceof Player player
                    && isPrototypeMode(player)
                    && !HydraTransport.active(player)) {
                invokeNoArgs(event, "cancel");
            }
        } catch (Throwable ignored) {
            // A changed optional API must never break the ordinary event dispatch.
        }
        return posted;
    }

    private static volatile Method movementEventEntityMethod;
    private static volatile Field bodyYawOldField;
    private static final class ClientAlignCache {
        private static final Method MC_GET_INSTANCE;
        private static final Field MC_PLAYER;
        private static final Method CHASE_OWNS_VIEW;
        private static final Method CHASE_CONTROL_YAW;
        private static final Method COMPAT_EXTERNAL_OWNS;
        static {
            Method mcInstance = null, ownsView = null, controlYaw = null, externalOwns = null;
            Field mcPlayer = null;
            try {
                Class<?> mc = Class.forName("net.minecraft.client.Minecraft");
                mcInstance = findMethod(mc, "getInstance", 0);
                if (mcInstance != null) mcInstance.setAccessible(true);
                mcPlayer = findField(mc, "player");
                if (mcPlayer != null) mcPlayer.setAccessible(true);
                Class<?> chase = Class.forName("com.codex.blacklight.client.camera.PrototypeChaseCamera");
                ownsView = findMethod(chase, "ownsView", 0);
                if (ownsView != null) ownsView.setAccessible(true);
                controlYaw = findMethod(chase, "controlYaw", 0);
                if (controlYaw != null) controlYaw.setAccessible(true);
                Class<?> compat = Class.forName("com.codex.blacklight.client.camera.CameraCompatibility");
                externalOwns = findMethod(compat, "externalOwnsView", 0);
                if (externalOwns != null) externalOwns.setAccessible(true);
            } catch (Throwable ignored) { }
            MC_GET_INSTANCE = mcInstance;
            MC_PLAYER = mcPlayer;
            CHASE_OWNS_VIEW = ownsView;
            CHASE_CONTROL_YAW = controlYaw;
            COMPAT_EXTERNAL_OWNS = externalOwns;
        }
    }

    /**
     * Re-align the local Prototype body's yaw after Blacklight has applied its
     * movement/action ownership rules. Hydra transport retains its own yaw.
     */
    public static void alignPrototypeBodyYaw(Object movementEvent) {
        try {
            if (movementEvent == null) return;
            Method getEntity = movementEventEntityMethod;
            if (getEntity == null) {
                getEntity = findMethod(movementEvent.getClass(), "getEntity", 0);
                if (getEntity == null) return;
                getEntity.setAccessible(true);
                movementEventEntityMethod = getEntity;
            }
            Object entity = getEntity.invoke(movementEvent);
            if (!(entity instanceof Player player)
                    || !isPrototypeMode(player)
                    || HydraTransport.active(player)) {
                return;
            }

            if (ClientAlignCache.MC_GET_INSTANCE == null || ClientAlignCache.MC_PLAYER == null) return;
            Object minecraft = ClientAlignCache.MC_GET_INSTANCE.invoke(null);
            if (ClientAlignCache.MC_PLAYER.get(minecraft) != player) return;

            float yaw = currentViewYaw(player);
            if (!Float.isFinite(yaw)) return;
            player.setYBodyRot(yaw);
            Field oldYaw = bodyYawOldField;
            if (oldYaw == null) {
                oldYaw = findField(player.getClass(), "yBodyRotO");
                if (oldYaw != null && oldYaw.getType() == float.class) {
                    oldYaw.setAccessible(true);
                    bodyYawOldField = oldYaw;
                }
            }
            if (oldYaw != null) oldYaw.setFloat(player, yaw);
        } catch (Throwable ignored) {
            // This is a visual compatibility adjustment; never interrupt input.
        }
    }

    /**
     * EntityPatch also declares client-only signatures such as
     * isOutlineVisible(LocalPlayer). A dedicated server cannot list those
     * methods, so resolve only the erased getOriginal() accessor.
     */
    static Object originalEntity(Object patch) throws Throwable {
        if (patch == null) throw new NullPointerException("getOriginal target");
        return MethodHandles.publicLookup()
                .findVirtual(patch.getClass(), "getOriginal", MethodType.methodType(Entity.class))
                .invoke(patch);
    }

    private static boolean isPrototypeMode(Object original) {
        if (!(original instanceof Player player)) return false;
        var state = player.getData(ModAttachments.PLAYER_STATE);
        return state.isInfected() && state.isPrototypeMode();
    }

    private static float currentViewYaw(Player player) throws Exception {
        boolean ownsBlacklightView = ClientAlignCache.CHASE_OWNS_VIEW != null
                && Boolean.TRUE.equals(ClientAlignCache.CHASE_OWNS_VIEW.invoke(null));
        boolean ownsExternalView = ClientAlignCache.COMPAT_EXTERNAL_OWNS != null
                && Boolean.TRUE.equals(ClientAlignCache.COMPAT_EXTERNAL_OWNS.invoke(null));

        if ((ownsBlacklightView || ownsExternalView) && ClientAlignCache.CHASE_CONTROL_YAW != null) {
            Object value = ClientAlignCache.CHASE_CONTROL_YAW.invoke(null);
            if (value instanceof Number number && Float.isFinite(number.floatValue())) {
                return number.floatValue();
            }
        }
        return player.getYRot();
    }

    private static Object invokeNoArgs(Object target, String name) throws Exception {
        if (target == null) throw new NullPointerException(name + " target");
        Method method = findMethod(target.getClass(), name, 0);
        if (method == null) throw new NoSuchMethodException(name);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static Object invokeStaticNoArgs(Class<?> owner, String name) throws Exception {
        Method method = findMethod(owner, name, 0);
        if (method == null || !Modifier.isStatic(method.getModifiers())) {
            throw new NoSuchMethodException(name);
        }
        method.setAccessible(true);
        return method.invoke(null);
    }

    private static Method findCompatibleMethod(Class<?> owner, String name,
                                                Object first, Object second) {
        if (owner == null) return null;
        for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (!method.getName().equals(name) || method.getParameterCount() != 2) continue;
                Class<?>[] parameters = method.getParameterTypes();
                if (compatible(parameters[0], first) && compatible(parameters[1], second)) {
                    return method;
                }
            }
        }
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == 2) {
                Class<?>[] parameters = method.getParameterTypes();
                if (compatible(parameters[0], first) && compatible(parameters[1], second)) {
                    return method;
                }
            }
        }
        return null;
    }

    private static boolean compatible(Class<?> parameter, Object value) {
        if (value == null) return !parameter.isPrimitive();
        if (parameter.isInstance(value)) return true;
        return parameter.isPrimitive()
                && ((parameter == boolean.class && value instanceof Boolean)
                || (parameter == byte.class && value instanceof Byte)
                || (parameter == short.class && value instanceof Short)
                || (parameter == int.class && value instanceof Integer)
                || (parameter == long.class && value instanceof Long)
                || (parameter == float.class && value instanceof Float)
                || (parameter == double.class && value instanceof Double)
                || (parameter == char.class && value instanceof Character));
    }

    private static Method findMethod(Class<?> owner, String name, int parameterCount) {
        for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.getName().equals(name)
                        && method.getParameterCount() == parameterCount) return method;
            }
        }
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name)
                    && method.getParameterCount() == parameterCount) return method;
        }
        return null;
    }

    private static Object readField(Object target, String name) throws Exception {
        if (target == null) throw new NullPointerException(name + " owner");
        Field field = findField(target.getClass(), name);
        if (field == null) throw new NoSuchFieldException(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static boolean writeFloatField(Object target, String name, float value) {
        try {
            Field field = findField(target.getClass(), name);
            if (field == null || field.getType() != float.class) return false;
            field.setAccessible(true);
            field.setFloat(target, value);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Field findField(Class<?> owner, String name) {
        for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
            try {
                return type.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // Continue through the mapped Minecraft inheritance hierarchy.
            }
        }
        return null;
    }

    private static Throwable unwrap(Throwable error) {
        if (error instanceof java.lang.reflect.InvocationTargetException invocation
                && invocation.getCause() != null) return invocation.getCause();
        return error;
    }
}
