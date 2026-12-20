package com.codex.blacklight.combat;

import org.junit.jupiter.api.Test;
import static com.codex.blacklight.power.HellerWeaponRules.*;
import static org.junit.jupiter.api.Assertions.*;

class BioBombInteractionTest {
    @Test void expiryIsInclusiveAndTheUiAndServerUseTheSameGameClock() {
        long now=5_000_000_000L;
        for (int duration:new int[]{30, BIO_BOMB_COOLDOWN_TICKS}) {
            long ready=now+duration;
            assertEquals(duration,BioBombSystem.remainingTicks(now,ready));
            assertEquals(1,BioBombSystem.remainingTicks(ready-1,ready));
            assertEquals(0,BioBombSystem.remainingTicks(ready,ready));
            assertEquals(0,BioBombSystem.remainingTicks(ready+1,ready));
        }
    }

    @Test void releaseRestartsOnlyTheStageTimerEvenWhenObservedLate() {
        long born=5_000_000_000L;
        for (int held:new int[]{0,3,11,15,129,140}) {
            for (int fuse:new int[]{BIO_BOMB_FUSE_TICKS,BIO_BOMB_STEALTH_FUSE_TICKS}) {
                long packed=packBioBombHost(born+held,fuse,BIO_BOMB_STAGE_ARMED,born);
                assertEquals(born,bioBombImplantedAt(packed));
                assertEquals(born+held,bioBombHostStart(packed));
                assertEquals(fuse,bioBombHostFuse(packed));
                assertEquals(BIO_BOMB_STAGE_ARMED,bioBombHostStage(packed));
                assertEquals(born+held+fuse,bioBombHostStart(packed)+bioBombHostFuse(packed));
            }
        }
    }
}
