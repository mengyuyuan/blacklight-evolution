package com.codex.blacklight.compat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OpacClaimAccessTest {
    static final UUID NATURAL = new UUID(11, 90);
    static final class Server {
        final Guard guard = new Guard();
        final Claims claims = new Claims();
        final DirectGuard direct = new DirectGuard();
    }
    static final class Entity {}
    static final class Dimension {}
    static final class Claim {}
    record Config(boolean allow) {}
    static final class Claims {
        final Claim parcel = new Claim();
        public Claim get(Dimension dimension, int x, int z) {
            return dimension != null && x == -3 && z == 4 ? parcel : null;
        }
    }
    static final class Guard {
        Config wilderness = new Config(true);
        public Config getClaimConfig(Claim claim) {
            return claim == null ? wilderness : new Config(false);
        }
        public boolean hasChunkAccess(Config config, UUID actor) {
            return NATURAL.equals(actor) && config.allow();
        }
    }
    record PublicApi(Server server) {
        public static PublicApi get(Server server) { return new PublicApi(server); }
        public Guard getChunkProtection() { return server.guard; }
        public Claims getServerClaimsManager() { return server.claims; }
    }
    static final class DirectGuard {
        public boolean hasChunkAccess(Entity actor, Dimension dim, int x, int z) {
            return actor != null && dim != null && x == 3 && z == -9;
        }
    }
    record DirectApi(Server server) {
        public static DirectApi get(Server server) { return new DirectApi(server); }
        public DirectGuard getChunkProtection() { return server.direct; }
    }

    @Test void wildernessUsesOpacsOwnRulesAndTheNonPlayerId() throws Exception {
        var opac = OpacClaimAccess.resolve(PublicApi.class, Server.class, Entity.class, Dimension.class);
        var server = new Server();
        var dim = new Dimension();
        assertTrue(opac.usesClaimConfig);
        assertTrue(opac.allowed(server, dim, -2, 4, NATURAL, () -> fail("unexpected fake player")));
        assertFalse(opac.allowed(server, dim, -3, 4, NATURAL, null));
        assertFalse(opac.allowed(server, dim, -2, 4, new UUID(6, 7), null));
        server.guard.wilderness = new Config(false);
        assertFalse(opac.allowed(server, dim, -2, 4, NATURAL, null));
        server.guard.wilderness = null;
        assertThrows(NullPointerException.class, () -> opac.allowed(server, dim, -2, 4, NATURAL, null));
    }

    @Test void retainsDirectApiAndRejectsUnknownImplementations() throws Exception {
        var opac = OpacClaimAccess.resolve(DirectApi.class, Server.class, Entity.class, Dimension.class);
        assertFalse(opac.usesClaimConfig);
        assertTrue(opac.allowed(new Server(), new Dimension(), 3, -9, NATURAL, Entity::new));
        assertFalse(opac.allowed(new Server(), new Dimension(), 3, 9, NATURAL, Entity::new));
        assertThrows(NoSuchMethodException.class,
                () -> OpacClaimAccess.resolve(Claims.class, Server.class, Entity.class, Dimension.class));
    }
}
