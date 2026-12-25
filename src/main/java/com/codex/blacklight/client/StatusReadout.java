package com.codex.blacklight.client;

import java.math.BigInteger;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Presentation values only. Never round a spendable charge up to the next release. */
final class StatusReadout {
    static final int WIDTH = 344, HEIGHT = 208, INSET = 15;
    private static final String[] STAGES = {"0", "I", "II", "III", "IV", "V"};

    private StatusReadout() {}

    static float scale(int width, int height) {
        return Math.min(1F, Math.min(Math.max(1, width - 12) / (float)WIDTH,
                Math.max(1, height - 12) / (float)HEIGHT));
    }

    static int meterWidth() {
        return (WIDTH - 2 * INSET + HealthHudLayout.RAIL_X + HealthHudLayout.END_PAD) / 2;
    }

    static String stage(int value) {
        return STAGES[Math.max(0, Math.min(STAGES.length - 1, value))];
    }

    static String amount(BigInteger value) {
        if (value.bitLength() <= 59) return grouped(value);
        String digits = value.toString();
        if (digits.length() <= 18) return grouped(value);
        return digits.charAt(0) + "." + digits.substring(1, 6) + "e+" + (digits.length() - 1);
    }

    static String grouped(Number value) {
        return new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(value);
    }

    static String vital(float value) {
        if (!Float.isFinite(value) || value <= 0) return "0";
        if (value < .01F) return "<0.01";
        return new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(value);
    }

    static String charges(float reserve) {
        if (!Float.isFinite(reserve) || reserve <= 0) return "0";
        if (reserve < .01F) return "<0.01";
        // Truncate the displayed decimal, not the binary expansion of (for example) 2.35F.
        return new java.math.BigDecimal(Float.toString(reserve)).setScale(2, java.math.RoundingMode.DOWN)
                .stripTrailingZeros().toPlainString();
    }

    static long cooldown(long until, long tick) {
        return until <= tick ? 0 : 1 + (until - tick - 1) / 20;
    }
}
