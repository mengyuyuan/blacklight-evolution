package com.codex.blacklight.combat;

/**
 * Deterministic non-linear timing curve and kinetic impulse envelopes for Greene's 3-stage
 * extraction-absorption sequence. Preserves exact boundary continuity (delta(0)=0, delta(139)=166.8)
 * while driving anticipation strain, rupture snap, micro-hitstop freeze, and peristaltic gulp surges.
 */
public final class GoddessExecutionCurve {
    public static final int TUG_COUNT = 2;
    public static final int GULP_COUNT = 3;
    public static final float TOTAL_DELTA = GoddessEncounter.EXTRACTION_TICKS * 1.2F;
    private static final int STAGES = 3;
    private static final int TICKS = GoddessEncounter.EXTRACTION_TICKS;
    private static final float[][] DELTA = new float[STAGES][TICKS + 1];

    static {
        for (int stage = 0; stage < STAGES; stage++) {
            float[] raw = new float[TICKS + 1];
            for (int i = 0; i < TICKS; i++) {
                float speed = sampleSpeed(stage, i + 0.5F);
                raw[i + 1] = raw[i] + speed;
            }
            float norm = TOTAL_DELTA / raw[TICKS];
            DELTA[stage][0] = 0F;
            for (int i = 1; i < TICKS; i++) {
                DELTA[stage][i] = raw[i] * norm;
            }
            DELTA[stage][TICKS] = TOTAL_DELTA;
        }
    }

    private GoddessExecutionCurve() {}

    public static int clampStage(int stage) {
        return Math.max(0, Math.min(STAGES - 1, stage));
    }

    public static float stagePower(int stage) {
        return switch (clampStage(stage)) {
            case 0 -> 1.00F;
            case 1 -> 1.12F;
            default -> 1.28F;
        };
    }

    public static int braceTick(int stage) {
        return clampStage(stage) == 0 ? 34 : 35;
    }

    public static int tugTick(int stage, int index) {
        int s = clampStage(stage);
        int idx = Math.max(0, Math.min(TUG_COUNT - 1, index));
        if (s == 0) {
            return idx == 0 ? 44 : 54;
        }
        return idx == 0 ? 40 : 45;
    }

    public static int tearTick(int stage) {
        return clampStage(stage) == 0 ? 62 : 49;
    }

    public static int separationTick(int stage) {
        return clampStage(stage) == 0 ? 78 : 55;
    }

    public static int gulpTick(int stage, int index) {
        int s = clampStage(stage);
        int clampedIndex = Math.max(0, Math.min(GULP_COUNT - 1, index));
        if (s == 0) {
            return switch (clampedIndex) {
                case 0 -> 93;
                case 1 -> 108;
                default -> 121;
            };
        }
        return switch (clampedIndex) {
            case 0 -> 80;
            case 1 -> 96;
            default -> 111;
        };
    }

    public static float executionDelta(int stage, float age) {
        if (!Float.isFinite(age) || age <= 0F) return 0F;
        if (age >= TICKS) return TOTAL_DELTA;
        int s = clampStage(stage);
        int index = (int) age;
        float frac = age - index;
        float a = DELTA[s][index];
        float b = DELTA[s][Math.min(TICKS, index + 1)];
        return a + (b - a) * frac;
    }

    public static float entryFade(float age) {
        return smoothstep(age / 5F);
    }

    public static float exitFade(float age) {
        return 1F - smoothstep((age - 128F) / 6F);
    }

    public static float strain(int stage, float age) {
        if (!Float.isFinite(age) || age <= 0F || age >= TICKS) return 0F;
        int s = clampStage(stage);
        float brace = braceTick(s);
        float tear = tearTick(s);
        float sep = separationTick(s);
        float rise = smoothstep((age - (brace - 4F)) / 12F);
        float peakDrive = 0.72F * rise + 0.28F * smoothstep((age - brace) / Math.max(4F, tear - brace));
        float drop = 1F - smoothstep((age - (sep - 1F)) / 5F);
        return clamp01(peakDrive * drop) * exitFade(age);
    }

    public static float tugPulse(int stage, float age) {
        if (!Float.isFinite(age) || age <= 0F || age >= TICKS) return 0F;
        int s = clampStage(stage);
        float sum = 0F;
        float[] weights = {0.82F, 1.08F};
        for (int i = 0; i < TUG_COUNT; i++) {
            float dt = age - tugTick(s, i);
            if (dt < -1.1F) continue;
            float attack = smoothstep((dt + 1.1F) / 1.1F);
            float decay = dt >= 0F ? (float) Math.exp(-dt * 0.42F) : 1F;
            sum += weights[i] * attack * decay;
        }
        return Math.min(1.15F, sum) * exitFade(age);
    }

    public static float tearImpulse(int stage, float age) {
        if (!Float.isFinite(age) || age >= TICKS) return 0F;
        float tear = tearTick(clampStage(stage));
        float dt = age - tear;
        float attack = smoothstep((dt + 1.5F) / 1.5F);
        float decay = dt >= 0F ? (float) Math.exp(-dt * 0.34F) : 1F;
        return dt < -1.5F ? 0F : attack * decay * exitFade(age);
    }

    public static float severanceImpulse(int stage, float age) {
        if (!Float.isFinite(age) || age >= TICKS) return 0F;
        float sep = separationTick(clampStage(stage));
        float dt = age - sep;
        float attack = smoothstep((dt + 1.0F) / 1.0F);
        float decay = dt >= 0F ? (float) Math.exp(-dt * 0.19F) : 1F;
        return dt < -1.0F ? 0F : attack * decay * exitFade(age);
    }

    public static float gulpWave(int stage, float age) {
        if (!Float.isFinite(age) || age <= 0F || age >= TICKS) return 0F;
        int s = clampStage(stage);
        float sum = 0F;
        float[] weights = {0.78F, 0.94F, 1.18F};
        for (int i = 0; i < GULP_COUNT; i++) {
            float dt = age - gulpTick(s, i);
            if (dt < -1.2F) continue;
            float attack = smoothstep((dt + 1.2F) / 1.2F);
            float decay = dt >= 0F ? (float) Math.exp(-dt * 0.27F) : 1F;
            sum += weights[i] * attack * decay;
        }
        return Math.min(1.2F, sum) * exitFade(age);
    }

    public static float followThrough(int stage, float age) {
        if (!Float.isFinite(age) || age >= TICKS) return 0F;
        int s = clampStage(stage);
        float dt = age - separationTick(s);
        float rebound = dt > 0F
                ? (float) (Math.sin(dt * 0.62F) * Math.exp(-dt * 0.14F)) * smoothstep(dt / 2.5F)
                : 0F;
        float finalDt = age - gulpTick(s, GULP_COUNT - 1);
        float lateSettle = finalDt > 0F
                ? 0.45F * (float) (Math.sin(finalDt * 0.72F) * Math.exp(-finalDt * 0.20F)) * smoothstep(finalDt / 2.0F)
                : 0F;
        return (rebound + lateSettle) * exitFade(age);
    }

    public static float tremor(int stage, float age, float seed) {
        if (!Float.isFinite(age) || age <= 0F || age >= TICKS) return 0F;
        int s = clampStage(stage);
        float amp = clamp01(strain(s, age) + 0.65F * severanceImpulse(s, age));
        float wave = 0.55F * (float) Math.sin(age * 2.75F + seed)
                + 0.45F * (float) Math.cos(age * 4.45F - seed * 1.7F);
        return amp * wave * exitFade(age);
    }

    private static float sampleSpeed(int stage, float t) {
        float brace = braceTick(stage);
        float tear = tearTick(stage);
        float sep = separationTick(stage);

        float v = 1.0F;
        v += 0.08F * (1F - smoothstep((t - 8F) / 14F));
        v -= 0.22F * gaussian(t, brace, 4.2F);

        float strainPlateau = smoothstep((t - (brace + 2.0F)) / 5.0F)
                * (1F - smoothstep((t - (tear - 3.5F)) / 4.5F));
        v -= 0.36F * strainPlateau;

        for (int i = 0; i < TUG_COUNT; i++) {
            v += 0.22F * gaussian(t, tugTick(stage, i), 1.4F);
        }

        float snapMid = (tear + sep) * 0.5F - (stage == 0 ? 0.5F : 0F);
        float snapSigma = stage == 0 ? 4.5F : 2.3F;
        float snapBoost = stage == 0 ? 1.25F : 1.38F;
        v += snapBoost * gaussian(t, snapMid, snapSigma);
        v += 0.32F * gaussian(t, tear + 0.8F, 2.0F);

        float hitStop = 1F - 0.86F * gaussian(t, sep + 1.25F, 1.25F);
        v *= hitStop;

        for (int i = 0; i < GULP_COUNT; i++) {
            float g = gulpTick(stage, i);
            v += 0.42F * gaussian(t, g, 2.8F);
            v -= 0.16F * gaussian(t, g - 5.0F, 2.2F);
        }

        v -= 0.38F * smoothstep((t - 125F) / 14F);
        return Math.max(0.12F, v);
    }

    private static float gaussian(float x, float center, float sigma) {
        float d = (x - center) / sigma;
        return (float) Math.exp(-(d * d));
    }

    private static float smoothstep(float x) {
        float c = clamp01(x);
        return c * c * (3F - 2F * c);
    }

    private static float clamp01(float x) {
        if (!Float.isFinite(x)) return 0F;
        return Math.max(0F, Math.min(1F, x));
    }
}
