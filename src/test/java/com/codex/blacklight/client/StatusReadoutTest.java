package com.codex.blacklight.client;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StatusReadoutTest {
    @Test void noCapOrDenominatorAndNoPrecisionLossForOrdinaryBalances() {
        assertEquals("0", StatusReadout.amount(BigInteger.ZERO));
        assertEquals("1,001", StatusReadout.amount(BigInteger.valueOf(1001)));
        assertEquals("2,147,483,648", StatusReadout.amount(BigInteger.ONE.shiftLeft(31)));
        assertEquals("999,999,999,999,999,999", StatusReadout.amount(BigInteger.TEN.pow(18).subtract(BigInteger.ONE)));
        assertEquals("1.00000e+50", StatusReadout.amount(BigInteger.TEN.pow(50)));
        assertEquals("1.23456e+22", StatusReadout.amount(new BigInteger("12345678901234567890123")));
    }
    @Test void vitalLabelsDoNotShowFalseDeathOrAnUnspendableCharge() {
        assertEquals("0", StatusReadout.vital(0));
        assertEquals("<0.01", StatusReadout.vital(.00002F));
        assertEquals("350.25", StatusReadout.vital(350.25F));
        assertEquals("0.99", StatusReadout.charges(.9999F));
        assertEquals("2.35", StatusReadout.charges(2.35F));
        assertEquals("2.34", StatusReadout.charges(Math.nextDown(2.35F)));
        assertEquals("3.99", StatusReadout.charges(Math.nextDown(4F)));
        assertEquals("1.5", StatusReadout.charges(1.5F));
        assertEquals("4", StatusReadout.charges(4));
    }
    @Test void countdownUsesServerTicksAndNeverEndsEarly() {
        assertEquals(12, StatusReadout.cooldown(342, 102));
        assertEquals(2, StatusReadout.cooldown(342, 321));
        assertEquals(1, StatusReadout.cooldown(342, 341));
        assertEquals(0, StatusReadout.cooldown(342, 342));
        assertEquals(0, StatusReadout.cooldown(342, 343));
        assertEquals("V", StatusReadout.stage(5));
    }
    @Test void portraitAndAllFourChargesFitOnCompactDisplays() {
        int footprint = HealthHudLayout.footprint(StatusReadout.meterWidth());
        assertTrue(footprint + 2 * StatusReadout.INSET <= StatusReadout.WIDTH);
        for (int w : new int[]{240, 320, 427, 480, 960})
            for (int h : new int[]{140, 180, 240, 270, 540}) {
                float s = StatusReadout.scale(w, h);
                assertTrue(s > 0 && s <= 1);
                assertTrue(s * StatusReadout.WIDTH + 11 <= w);
                assertTrue(s * StatusReadout.HEIGHT + 11 <= h);
            }
    }
}
