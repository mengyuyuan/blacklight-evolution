package com.codex.blacklight.compat;

import java.lang.reflect.Method;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Adapts public OPAC APIs without linking them on servers that do not install OPAC. */
final class OpacClaimAccess {
    @FunctionalInterface
    private interface Check {
        boolean allowed(Object api, Object protection, Object dimension, int x, int z,
                        UUID id, Supplier<?> actor) throws ReflectiveOperationException;
    }

    private final Method api, protection;
    private final Check check;
    final boolean usesClaimConfig;

    private OpacClaimAccess(Method api, Method protection, Check check, boolean usesClaimConfig) {
        this.api = api;
        this.protection = protection;
        this.check = check;
        this.usesClaimConfig = usesClaimConfig;
    }

    static OpacClaimAccess resolve(Class<?> apiType, Class<?> serverType, Class<?> entityType,
                                   Class<?> dimensionType) throws ReflectiveOperationException {
        var api = apiType.getMethod("get", serverType);
        var protection = apiType.getMethod("getChunkProtection");
        var type = protection.getReturnType();
        try {
            var direct = type.getMethod("hasChunkAccess", entityType, dimensionType, int.class, int.class);
            return new OpacClaimAccess(api, protection, (service, guard, dim, x, z, id, actor) ->
                    Boolean.TRUE.equals(direct.invoke(guard, actor.get(), dim, x, z)), false);
        } catch (NoSuchMethodException useClaimConfiguration) {
            // In 0.25.x an unclaimed chunk has a null claim but a *real* wilderness config.
            var claims = apiType.getMethod("getServerClaimsManager");
            var get = claims.getReturnType().getMethod("get", dimensionType, int.class, int.class);
            var config = type.getMethod("getClaimConfig", get.getReturnType());
            var allows = type.getMethod("hasChunkAccess", config.getReturnType(), UUID.class);
            return new OpacClaimAccess(api, protection, (service, guard, dim, x, z, id, actor) -> {
                var claim = get.invoke(claims.invoke(service), dim, x, z);
                var rules = Objects.requireNonNull(config.invoke(guard, claim), "Missing OPAC claim config");
                // Natural growth has no logged-in player. Use its stable, non-operator identity.
                return Boolean.TRUE.equals(allows.invoke(guard, rules, id));
            }, true);
        }
    }

    boolean allowed(Object server, Object dimension, int x, int z, UUID id, Supplier<?> actor)
            throws ReflectiveOperationException {
        var service = api.invoke(null, server);
        return check.allowed(service, protection.invoke(service), dimension, x, z, id, actor);
    }
}
