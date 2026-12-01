package com.codex.blacklight.military;

/** Faction/role/branch tuning; preserves MilitaryFireControl aimTicks/cycleTicks cadence invariants. */
public record MilitaryCombatProfile(double health, double armour, float damage, double speed,
                                    double knockbackResistance, int aimTicks, int cycleTicks) {
    public static MilitaryCombatProfile of(MilitaryFaction faction, boolean heavy) {
        if (faction == MilitaryFaction.MILITARY)
            return new MilitaryCombatProfile(heavy ? 56 : 24, heavy ? 8 : 4, heavy ? 4.2F : 3.5F,
                    heavy ? .25 : .29, heavy ? .45 : .15, 16, heavy ? 84 : 72);
        return new MilitaryCombatProfile(heavy ? 76 : 34, heavy ? 14 : 8, heavy ? 6.0F : 5.2F,
                heavy ? .26 : .30, heavy ? .55 : .25, 12, heavy ? 76 : 64);
    }

    /** Branch & officer-rank effective combat stats (Army / Marines / Blackwatch + officer scaling). */
    public static MilitaryCombatProfile effective(MilitaryFaction faction, boolean heavy, boolean marine, MilitaryRank rank) {
        MilitaryCombatProfile base = of(faction, heavy);
        double hp = base.health();
        double armor = base.armour();
        float dmg = base.damage();
        double spd = base.speed();
        double kb = base.knockbackResistance();
        int aim = base.aimTicks();
        int cycle = base.cycleTicks();
        if (faction == MilitaryFaction.MILITARY && marine) {
            hp += heavy ? 8.0 : 4.0;
            armor += 2.0;
            dmg += heavy ? 0.6F : 0.7F;
            spd += 0.01;
            kb = Math.min(0.65, kb + 0.08);
            aim = Math.max(12, aim - 3);
            cycle = Math.max(60, cycle - 8);
        }
        if (rank != null && rank.ordinal() >= MilitaryRank.SERGEANT.ordinal()) {
            int tier = rank.ordinal() - MilitaryRank.SERGEANT.ordinal() + 1; // 1..6
            hp += Math.min(20.0, tier * 3.5);
            armor += Math.min(6.0, tier * 1.0);
            dmg += Math.min(1.4F, tier * 0.25F);
            kb = Math.min(0.70, kb + tier * 0.04);
        }
        return new MilitaryCombatProfile(hp, armor, dmg, spd, kb, aim, cycle);
    }
}
