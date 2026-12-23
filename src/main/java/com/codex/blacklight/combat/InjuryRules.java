package com.codex.blacklight.combat;

/** Upper bits never enter the death mesh mask. A swing can detach only the
 * first limb crossed, and a survivor always retains one arm and one leg. */
public final class InjuryRules {
    public static final int ARMS = 2 | 4, LEGS = 8 | 16, FRACTURE = 64, STRAIN = 128, EXPOSED = 256;
    private InjuryRules() {}

    public static int cut(int state, int region, boolean humanoid, float health, boolean committed) {
        if (!Float.isFinite(health) || health <= 0 || region == 0) return state;
        if (!humanoid || (region & (ARMS | LEGS)) == 0)
            return committed || health <= .45F ? state | EXPOSED : state;
        if (!committed && health > .50F || health > .78F) return state;
        int limb = Integer.lowestOneBit(region & (ARMS | LEGS));
        int pair = (limb & ARMS) != 0 ? ARMS : LEGS;
        return (state & pair) == 0 ? state | limb : state;
    }

    public static double movement(int state) {
        return (state & LEGS) != 0 ? -.46 : (state & STRAIN) != 0 ? -.28 : 0;
    }
    public static double attack(int state) {
        return (state & ARMS) != 0 ? -.38 : (state & EXPOSED) != 0 ? -.16 : 0;
    }
    public static double armor(int state) {
        return (state & FRACTURE) == 0 ? 0 : -.55;
    }

    public static boolean open(int state) { return (state & (FRACTURE | STRAIN | EXPOSED | LEGS)) != 0; }

    public static double impactFactor(float width, float height, double closingSpeed) {
        if (!Float.isFinite(width) || !Float.isFinite(height) || !Double.isFinite(closingSpeed)) return 1;
        double mass = Math.max(.35, Math.min(12, width * width * height));
        return Math.max(.78, Math.min(1.5, .70 + .17 * Math.sqrt(mass) + .22 * Math.min(1, Math.abs(closingSpeed))));
    }
}
