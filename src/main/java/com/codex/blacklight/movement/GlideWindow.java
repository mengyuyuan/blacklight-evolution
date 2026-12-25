package com.codex.blacklight.movement;

/** Shared exclusive deadline for a server-confirmed glide. 0 and -1 explicitly clear it. */
public final class GlideWindow {
    private GlideWindow() {}

    public static boolean active(long until, long gameTime) {
        return until > 0 && gameTime < until;
    }
}
