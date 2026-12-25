package com.codex.blacklight.combat;

/** Server and renderer share one clock. All inputs are in simulation ticks.
 * Values adapt the wind-up, rupture and recovery beats to the mod's existing 56-tick web. */
public final class BioBombBeat {
    private BioBombBeat() {}

    public static double smooth(double t) {
        double u = Math.max(0, Math.min(1, t));
        return u * u * (3 - 2 * u);
    }

    public static double launch(double age, int id) {
        double t = (age - (id & 3) * .38) / (3.15 + .65 * ((id >>> 2) & 3));
        double u = 1 - Math.max(0, Math.min(1, t));
        return 1 - u * u;
    }

    public static double pull(double age) {
        return smooth((age - 4) / 4) * (1 + .18 * smooth((age - 8) / 4) * (1 - smooth((age - 12) / 6)));
    }

    public static double lift(double age, int life) {
        return smooth((age - 4) / 9) * (1 - smooth((age - life + 10) / 10))
                * (.57 + .22 * Math.sin((age - 10) * .31));
    }

    public static double recoil(double age, int life) {
        return smooth((age - life + 8) / 8);
    }

    public static double pressure(double age, int life) {
        return .56 * smooth((age - 6) / 7) * (1 - smooth((age - 14) / 10))
                + smooth((age - life + 17) / 12);
    }

    /** A confirmed squeeze travels with a regular web snapshot. Late viewers never replay it. */
    public static double squeeze(double age, int at) {
        if (at < 0 || !Double.isFinite(age)) return 0;
        double t=age-at;
        return t<=0 || t>=7 ? 0 : smooth(t/2.0)*(1-smooth((t-2)/5));
    }

    public static double flash(double age) {
        return age < 0 ? 0 : 1 - smooth(age / 6);
    }
}
