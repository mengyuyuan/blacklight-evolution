package com.codex.blacklight.client.screen;

import net.minecraft.client.gui.GuiGraphics;

/** A page owns one decoder. Start at the first visible frame, even on slow resource packs. */
final class LessonPlayer implements AutoCloseable {
    private final TutorialGif image = new TutorialGif();
    private String selected = "";
    private long time, last, remainder;
    private boolean paused;
    private int divisor = 1;

    void select(String id) {
        if (id.equals(selected)) return;
        close();
        selected = id;
        image.select(id);
    }

    boolean draw(GuiGraphics g, int x, int y, int width, int height) {
        long now = System.nanoTime();
        if (last != 0 && !paused) {
            long scale = 1_000_000L * divisor;
            long elapsed = Math.max(0, now - last) + remainder;
            time += elapsed / scale;
            remainder = elapsed % scale;
        }
        boolean ready = image.render(g, x, y, width, height, time);
        last = ready ? now : 0;
        if (ready) time %= duration();
        return ready;
    }

    boolean failed() { return image.failed; }
    boolean paused() { return paused; }
    int duration() { return image.duration(); }
    int position() { return (int) time; }
    int speed() { return divisor; }
    void toggle() { paused = !paused; last = 0; }
    void slow() { divisor = divisor == 4 ? 1 : divisor * 2; last = remainder = 0; }
    void seek(int millis) {
        time = Math.max(0, duration() == 0 ? millis : Math.min(millis, duration() - 1));
        last = remainder = 0;
    }

    @Override public void close() {
        image.close();
        selected = "";
        last = time = remainder = 0;
        paused = false;
    }
}
