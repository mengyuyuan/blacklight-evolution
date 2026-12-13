package com.codex.blacklight.client;

/** Logical GUI coordinates, independent of the active window and the language. */
record ThreatPanelLayout(int left, int top, int width, int height, float scale, boolean dense, boolean split) {
    static final int HEADER = 43;
    static final int ROW = 11;
    static final int STATS = 6 * ROW + 6;

    static ThreatPanelLayout place(int screenWidth, int screenHeight, boolean expanded, int notes, int utilityTop) {
        int room = Math.max(1, screenWidth / 2 - 21);
        int bottom = Math.max(1, screenHeight - 62);
        int available = Math.max(1, bottom - Math.max(8, utilityTop + 4));
        int width = expanded && room >= 155 ? 214 : 192;
        int height = HEADER + (expanded ? STATS + Math.max(0, notes) * ROW : 13);
        // Keep all twelve attributes on the left. Move the secondary readout
        // across the reticle before a long list can shrink the text to half size.
        boolean split = expanded && notes > 0 && available < height * .80F;
        if (split) height = HEADER + STATS;
        boolean dense = expanded && available < height * .72F;
        if (dense) height = 104;
        float scale = Math.min(1, Math.min(room / (float) width, available / (float) height));
        return new ThreatPanelLayout(4, bottom - (int)Math.ceil(height * scale), width, height, scale, dense, split);
    }

    ThreatPanelLayout notesCard(int screenWidth, int notes) {
        if (!split) return null;
        int h = 8 + notes * ROW;
        return new ThreatPanelLayout(screenWidth - right(), bottom() - (int)Math.ceil(h * scale),
                width, h, scale, false, false);
    }

    int traitTop(int index) {
        return dense ? 44 + index / 2 * 10 : 46 + index / 2 * ROW;
    }

    static String value(double value) {
        if (!Double.isFinite(value)) return "—";
        // Keep tenths and hundredths visible, without rounding a small bonus to a whole point.
        if (Math.abs(value) >= 1_000_000 || (value != 0 && Math.abs(value) < .01))
            return String.format(java.util.Locale.ROOT, "%.1e", value);
        long hundredths = Math.round(Math.abs(value) * 100);
        String whole = (value < 0 ? "-" : "") + (hundredths / 100);
        long fraction = hundredths % 100;
        if (fraction == 0) return whole;
        if (fraction % 10 == 0) return whole + "." + fraction / 10;
        return whole + (fraction < 10 ? ".0" : ".") + fraction;
    }

    static String score(double value) {
        if (!Double.isFinite(value)) return "—";
        // The integer display must not round up before a rank boundary.
        return value >= 1_000_000_000d ? value(value) : Long.toString((long) Math.max(0, value));
    }

    int right() { return left + (int)Math.ceil(width * scale); }
    int bottom() { return top + (int)Math.ceil(height * scale); }
}
