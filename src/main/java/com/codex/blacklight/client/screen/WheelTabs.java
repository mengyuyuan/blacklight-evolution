package com.codex.blacklight.client.screen;

/** Flank the wheel above its midline. Drawing and input use the exact same bounds. */
record WheelTabs(int left, int right, int y, int width, float radius) {
    static WheelTabs layout(int width, int height) {
        float radius = Math.min(125, Math.min(width * .34F, height * .32F));
        int cx = width / 2;
        int inset = Math.max(6, cx - Math.round(radius * 1.15F) - 10);
        int w = Math.max(1, Math.min(104, inset - 6));
        int y = Math.max(44, height / 2 - Math.round(radius * .82F) - 10);
        return new WheelTabs(inset - w, width - inset, y, w, radius);
    }

    boolean contains(double x, double mouseY) {
        return mouseY >= y && mouseY < y + 20
                && ((x >= left && x < left + width) || (x >= right && x < right + width));
    }
}
