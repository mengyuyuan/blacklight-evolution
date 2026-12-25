package com.codex.blacklight.combat;

import org.junit.jupiter.api.Test;

import static com.codex.blacklight.combat.GuardContact.*;
import static org.junit.jupiter.api.Assertions.*;

class GuardContactTest {
    @Test void aCompleteInterceptionWinsOverEitherLoaderReturn() {
        for (boolean nativeReturn : new boolean[] { false, true }) {
            assertSame(SHIELD, resolve(nativeReturn, SHIELD));
            assertSame(REJECTED, resolve(nativeReturn, REJECTED));
        }
    }

    @Test void aPartialBreakDoesNotInventAHitWhenAnotherHandlerDeclines() {
        assertSame(BODY, resolve(true, null));
        assertSame(REJECTED, resolve(false, null));
    }
}
