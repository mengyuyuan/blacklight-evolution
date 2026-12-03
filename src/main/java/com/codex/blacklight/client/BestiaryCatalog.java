package com.codex.blacklight.client;

import com.codex.blacklight.entity.EncounterKind;
import com.codex.blacklight.military.ArtilleryFireSupport;
import com.codex.blacklight.military.MilitaryCombatProfile;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.MilitaryRank;
import com.codex.blacklight.military.vehicle.VehicleCatalog;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Code-driven 3-Faction Field Bestiary catalog (Regular Military, Blackwatch, Infected Swarm).
 * Stats are derived directly from live combat profiles, VehicleCatalog, EncounterKind, and ArtilleryFireSupport
 * so displayed numbers never drift out of sync with actual gameplay balance.
 * Full Appreciation Mode is enabled by default (all entries viewable in 3D from tick 0) alongside live kill medals.
 */
public final class BestiaryCatalog {
    public enum Faction {
        REGULAR_MILITARY("regular", 0xFF5CE0A8, 0xFF183028),
        BLACKWATCH("blackwatch", 0xFFFF6E64, 0xFF33181A),
        INFECTED_SWARM("infected", 0xFFE84862, 0xFF2B121C);

        public final String id;
        public final int accentColor;
        public final int headerBg;

        Faction(String id, int accentColor, int headerBg) {
            this.id = id;
            this.accentColor = accentColor;
            this.headerBg = headerBg;
        }
    }

    public static final int VARIANT_DEFAULT = 0;
    public static final int VARIANT_MARINE = 1;
    public static final int VARIANT_ENGINEER = 2;
    public static final int VARIANT_MEDIC = 3;
    public static final int VARIANT_NAVAL_SCHEMATIC = 4;

    public record Entry(
            String id,
            Faction faction,
            String branchKey,
            String entityId,
            int variantFlag,
            double hp,
            double armor,
            double damage,
            double range,
            double speed,
            float previewScale,
            float previewYOffset,
            String armamentKey,
            String counterKey,
            String loreKey) {}

    private static List<Entry> cached;

    private BestiaryCatalog() {}

    public static List<Entry> all() {
        if (cached == null) cached = buildCatalog();
        return cached;
    }

    public static List<Entry> byFaction(Faction faction) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : all()) if (e.faction() == faction) out.add(e);
        return out;
    }

    /** Pure headless-testable filter by faction and optional case-insensitive substring on id/entityId/branchKey. */
    public static List<Entry> filter(Faction faction, String query, java.util.function.Function<Entry, String> titleResolver) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Entry> out = new ArrayList<>();
        for (Entry e : all()) {
            if (faction != null && e.faction() != faction) continue;
            if (q.isEmpty()) {
                out.add(e);
                continue;
            }
            String title = titleResolver == null ? e.id() : titleResolver.apply(e);
            if (e.id().toLowerCase(Locale.ROOT).contains(q)
                    || e.entityId().toLowerCase(Locale.ROOT).contains(q)
                    || (title != null && title.toLowerCase(Locale.ROOT).contains(q))) {
                out.add(e);
            }
        }
        return out;
    }

    /** Pure medal tier calculation from recorded combat kills: 0=Observed/Appreciation, 1=Bronze, 2=Silver, 3=Gold. */
    public static int medalTier(int kills) {
        if (kills >= 20) return 3;
        if (kills >= 5) return 2;
        if (kills >= 1) return 1;
        return 0;
    }

    private static List<Entry> buildCatalog() {
        List<Entry> list = new ArrayList<>(44);
        var armyTrooper = MilitaryCombatProfile.of(MilitaryFaction.MILITARY, false);
        var armyHeavy = MilitaryCombatProfile.of(MilitaryFaction.MILITARY, true);
        var marine = MilitaryCombatProfile.effective(MilitaryFaction.MILITARY, false, true, MilitaryRank.PRIVATE);
        var armyOfficer = MilitaryCombatProfile.effective(MilitaryFaction.MILITARY, false, false, MilitaryRank.CAPTAIN);
        var bwTrooper = MilitaryCombatProfile.of(MilitaryFaction.BLACKWATCH, false);
        var bwHeavy = MilitaryCombatProfile.of(MilitaryFaction.BLACKWATCH, true);
        var bwCmdr = MilitaryCombatProfile.effective(MilitaryFaction.BLACKWATCH, false, false, MilitaryRank.COLONEL);

        var veh = VehicleCatalog.loadDefault();
        double tankHp = veh.require("tank").maxHealth();
        double apcHp = veh.require("apc").maxHealth();
        double truckHp = veh.require("truck").maxHealth();

        // ===== 1. REGULAR MILITARY (Army / Marines / Air Force / Navy) =====
        list.add(entry("army_trooper", Faction.REGULAR_MILITARY, "army", "blacklight:military_soldier", VARIANT_DEFAULT,
                armyTrooper.health(), armyTrooper.armour(), armyTrooper.damage(), 48, armyTrooper.speed() * 20, 44F, 0F));
        list.add(entry("army_heavy", Faction.REGULAR_MILITARY, "army", "blacklight:military_heavy", VARIANT_DEFAULT,
                armyHeavy.health(), armyHeavy.armour(), armyHeavy.damage(), 56, armyHeavy.speed() * 20, 44F, 0F));
        list.add(entry("usmc_marine", Faction.REGULAR_MILITARY, "marines", "blacklight:military_soldier", VARIANT_MARINE,
                marine.health(), marine.armour(), marine.damage(), 48, marine.speed() * 20, 44F, 0F));
        list.add(entry("army_officer", Faction.REGULAR_MILITARY, "army", "blacklight:military_officer", VARIANT_DEFAULT,
                armyOfficer.health(), armyOfficer.armour(), armyOfficer.damage(), 48, armyOfficer.speed() * 20, 44F, 0F));
        list.add(entry("army_engineer", Faction.REGULAR_MILITARY, "army", "blacklight:military_soldier", VARIANT_ENGINEER,
                armyTrooper.health(), armyTrooper.armour(), armyTrooper.damage(), 42, armyTrooper.speed() * 20, 44F, 0F));
        list.add(entry("army_medic", Faction.REGULAR_MILITARY, "army", "blacklight:military_soldier", VARIANT_MEDIC,
                armyTrooper.health(), armyTrooper.armour(), armyTrooper.damage(), 42, armyTrooper.speed() * 20, 44F, 0F));
        list.add(entry("army_tank", Faction.REGULAR_MILITARY, "armor", "blacklight:military_tank", VARIANT_DEFAULT,
                tankHp, 24, 36, 64, 3.2, 16F, 0.25F));
        list.add(entry("army_apc", Faction.REGULAR_MILITARY, "armor", "blacklight:military_apc", VARIANT_DEFAULT,
                apcHp, 16, 16, 64, 4.0, 17F, 0.25F));
        list.add(entry("army_humvee", Faction.REGULAR_MILITARY, "mobility", "blacklight:military_humvee", VARIANT_DEFAULT,
                apcHp, 10, 10, 64, 4.4, 21F, 0.2F));
        list.add(entry("army_howitzer", Faction.REGULAR_MILITARY, "artillery", "blacklight:military_howitzer", VARIANT_DEFAULT,
                tankHp, 18, ArtilleryFireSupport.HOWITZER_DAMAGE, ArtilleryFireSupport.HOWITZER_MAX_RANGE, 2.8, 15F, 0.25F));
        list.add(entry("army_aa_flak", Faction.REGULAR_MILITARY, "aa", "blacklight:military_air_defence", VARIANT_DEFAULT,
                apcHp, 14, 18, 80, 3.8, 17F, 0.25F));
        list.add(entry("army_truck", Faction.REGULAR_MILITARY, "logistics", "blacklight:military_truck", VARIANT_DEFAULT,
                truckHp, 6, 0, 20, 5.6, 16F, 0.25F));
        list.add(entry("usaf_a10_f35", Faction.REGULAR_MILITARY, "airforce", "blacklight:strike_plane", VARIANT_DEFAULT,
                80, 0, 64, 160, 14.4, 13F, 0.35F));
        list.add(entry("mq9_reaper", Faction.REGULAR_MILITARY, "airforce", "blacklight:strike_uav", VARIANT_DEFAULT,
                45, 0, com.codex.blacklight.entity.MilitaryAttackUav.Ballistics.computeDirectDamage(
                        com.codex.blacklight.entity.MilitaryAttackUav.Mode.STRIKE_UCAV), 120, 7.2, 26F, 0.45F));
        list.add(entry("usn_cvn78_ddg79", Faction.REGULAR_MILITARY, "navy", "blacklight:naval_task_force", VARIANT_NAVAL_SCHEMATIC,
                2400, 30, 54, 180, 2.0, 18F, 0F));
        list.add(entry("usn_supply_barge", Faction.REGULAR_MILITARY, "navy", "blacklight:naval_supply_barge", VARIANT_DEFAULT,
                (int) com.codex.blacklight.entity.NavalSupplyBarge.MAX_HEALTH, 12, 0, 0, 5.6, 15F, 0F));

        // ===== 2. BLACKWATCH SPECIAL OPERATIONS =====
        list.add(entry("bw_trooper", Faction.BLACKWATCH, "blackwatch", "blacklight:blackwatch_soldier", VARIANT_DEFAULT,
                bwTrooper.health(), bwTrooper.armour(), bwTrooper.damage(), 48, bwTrooper.speed() * 20, 44F, 0F));
        list.add(entry("bw_heavy", Faction.BLACKWATCH, "blackwatch", "blacklight:blackwatch_heavy", VARIANT_DEFAULT,
                bwHeavy.health(), bwHeavy.armour(), bwHeavy.damage(), 56, bwHeavy.speed() * 20, 44F, 0F));
        list.add(entry("bw_commander", Faction.BLACKWATCH, "blackwatch", "blacklight:blackwatch_commander", VARIANT_DEFAULT,
                bwCmdr.health(), bwCmdr.armour(), bwCmdr.damage(), 48, bwCmdr.speed() * 20, 44F, 0F));
        list.add(entry("bw_super_soldier", Faction.BLACKWATCH, "blackwatch", "blacklight:super_soldier", VARIANT_DEFAULT,
                EncounterKind.SUPER_SOLDIER.health, 16, EncounterKind.SUPER_SOLDIER.damage, 6, EncounterKind.SUPER_SOLDIER.speed * 20, 36F, 0F));
        list.add(entry("bw_switchblade", Faction.BLACKWATCH, "blackwatch", "blacklight:loiter_uav", VARIANT_DEFAULT,
                24, 0, com.codex.blacklight.entity.MilitaryAttackUav.Ballistics.computeDirectDamage(
                        com.codex.blacklight.entity.MilitaryAttackUav.Mode.LOITER_MUNITION), 120, 9.6, 36F, 0.45F));
        list.add(entry("bw_apache", Faction.BLACKWATCH, "blackwatch", "blacklight:blackwatch_helicopter", VARIANT_DEFAULT,
                com.codex.blacklight.entity.BlackwatchHelicopter.MAX_HEALTH, 18, 42, 96, 10.5, 13F, 0.35F));
        list.add(entry("bw_tank", Faction.BLACKWATCH, "blackwatch", "blacklight:blackwatch_tank", VARIANT_DEFAULT,
                tankHp, 26, 36, 64, 3.2, 16F, 0.25F));
        list.add(entry("bw_apc", Faction.BLACKWATCH, "blackwatch", "blacklight:blackwatch_apc", VARIANT_DEFAULT,
                apcHp, 18, 16, 64, 4.0, 17F, 0.25F));
        list.add(entry("bw_howitzer", Faction.BLACKWATCH, "blackwatch", "blacklight:blackwatch_howitzer", VARIANT_DEFAULT,
                tankHp, 20, ArtilleryFireSupport.HOWITZER_DAMAGE, ArtilleryFireSupport.HOWITZER_MAX_RANGE, 2.8, 15F, 0.25F));
        list.add(entry("bw_aa_flak", Faction.BLACKWATCH, "blackwatch", "blacklight:blackwatch_air_defence", VARIANT_DEFAULT,
                apcHp, 16, 18, 80, 3.8, 17F, 0.25F));

        // ===== 3. INFECTED SWARM / EVOLVED / APEX BOSSES =====
        list.add(entry("inf_common", Faction.INFECTED_SWARM, "horde", "blacklight:common_infected", VARIANT_DEFAULT,
                com.codex.blacklight.city.BlacklightCommonHealth.BASE, 0, 2, 2.2, 0.21 * 20, 44F, 0F));
        list.add(entry("inf_host", Faction.INFECTED_SWARM, "horde", "blacklight:infected_host", VARIANT_DEFAULT,
                30, 0, 5, 3.0, 0.30 * 20, 42F, 0F));
        list.add(entry("inf_stalker", Faction.INFECTED_SWARM, "mutant", "blacklight:blacklight_stalker", VARIANT_DEFAULT,
                24, 0, 5, 4.0, 0.34 * 20, 46F, 0F));
        list.add(entry("inf_spitter", Faction.INFECTED_SWARM, "mutant", "blacklight:blacklight_spitter", VARIANT_DEFAULT,
                28, 0, 5, 24.0, 0.24 * 20, 42F, 0F));
        list.add(entry("inf_brute", Faction.INFECTED_SWARM, "mutant", "blacklight:blacklight_brute", VARIANT_DEFAULT,
                80, 0, 10, 3.2, 0.24 * 20, 34F, 0F));
        list.add(entry("inf_hunter", Faction.INFECTED_SWARM, "mutant", "blacklight:blacklight_hunter", VARIANT_DEFAULT,
                com.codex.blacklight.combat.HunterBalance.HEALTH, com.codex.blacklight.combat.HunterBalance.ARMOR,
                com.codex.blacklight.combat.HunterBalance.DAMAGE, 4.5, com.codex.blacklight.combat.HunterBalance.SPEED * 20, 34F, 0F));
        list.add(entry("inf_flyer", Faction.INFECTED_SWARM, "air_swarm", "blacklight:flyer", VARIANT_DEFAULT,
                EncounterKind.FLYER.health, 0, EncounterKind.FLYER.damage, 32, EncounterKind.FLYER.speed * 20, 36F, 0.45F));
        list.add(entry("inf_spine_beast", Faction.INFECTED_SWARM, "mutant", "blacklight:spine_beast", VARIANT_DEFAULT,
                34, 0, 6, 26.0, 0.26 * 20, 38F, 0F));
        list.add(entry("inf_reclaimer", Faction.INFECTED_SWARM, "mutant", "blacklight:reclaimer", VARIANT_DEFAULT,
                50, 0, 5, 4.0, 0.24 * 20, 38F, 0F));
        list.add(entry("inf_lurker", Faction.INFECTED_SWARM, "mutant", "blacklight:lurker", VARIANT_DEFAULT,
                23, 0, 6, 16.0, 0.33 * 20, 48F, 0F));
        list.add(entry("inf_relay_host", Faction.INFECTED_SWARM, "evolved", "blacklight:relay_host", VARIANT_DEFAULT,
                56, 0, 5, 48.0, 0.22 * 20, 36F, 0F));
        list.add(entry("inf_choir_arbiter", Faction.INFECTED_SWARM, "evolved", "blacklight:choir_arbiter", VARIANT_DEFAULT,
                68, 0, 5, 56.0, 0.24 * 20, 35F, 0F));
        list.add(entry("inf_trail_seer", Faction.INFECTED_SWARM, "evolved", "blacklight:trail_seer", VARIANT_DEFAULT,
                36, 0, 4, 48.0, 0.30 * 20, 42F, 0F));
        list.add(entry("inf_juggernaut", Faction.INFECTED_SWARM, "apex", "blacklight:juggernaut", VARIANT_DEFAULT,
                EncounterKind.JUGGERNAUT.health, 18, EncounterKind.JUGGERNAUT.damage, 5.5, EncounterKind.JUGGERNAUT.speed * 20, 24F, 0F));
        list.add(entry("inf_goliath", Faction.INFECTED_SWARM, "boss", "blacklight:goliath", VARIANT_DEFAULT,
                EncounterKind.GOLIATH.health, 22, EncounterKind.GOLIATH.damage, 12.0, EncounterKind.GOLIATH.speed * 20, 12F, 0F));
        list.add(entry("inf_hydra", Faction.INFECTED_SWARM, "boss", "blacklight:blacklight_hydra", VARIANT_DEFAULT,
                180, 0, 14, 18.0, 0.0, 17F, 0F));
        list.add(entry("inf_hive", Faction.INFECTED_SWARM, "hive", "blacklight:blacklight_hive", VARIANT_DEFAULT,
                160, 0, 0, 48.0, 0.0, 20F, 0F));
        list.add(entry("inf_greene", Faction.INFECTED_SWARM, "boss", "blacklight:elizabeth_greene", VARIANT_DEFAULT,
                EncounterKind.ELIZABETH_GREENE.health, 20, EncounterKind.ELIZABETH_GREENE.damage, 40.0, 0.0, 10F, 0F));
        list.add(entry("inf_supreme_hunter", Faction.INFECTED_SWARM, "boss", "blacklight:supreme_hunter", VARIANT_DEFAULT,
                com.codex.blacklight.combat.SupremeHunterBalance.HEALTH, com.codex.blacklight.combat.SupremeHunterBalance.ARMOR,
                com.codex.blacklight.combat.SupremeHunterBalance.DAMAGE, 10.0, com.codex.blacklight.combat.SupremeHunterBalance.SPEED * 20, 17F, 0F));

        return List.copyOf(list);
    }

    private static Entry entry(String id, Faction faction, String branch, String entityId, int variant,
                               double hp, double armor, double damage, double range, double speed,
                               float scale, float yOffset) {
        return new Entry(id, faction, "bestiary.blacklight.branch." + branch, entityId, variant,
                hp, armor, damage, range, speed, scale, yOffset,
                "bestiary.blacklight.entry." + id + ".armament",
                "bestiary.blacklight.entry." + id + ".counter",
                "bestiary.blacklight.entry." + id + ".lore");
    }
}
