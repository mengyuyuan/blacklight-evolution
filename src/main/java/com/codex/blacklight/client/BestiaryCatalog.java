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
        INFECTED_SWARM("infected", 0xFFE84862, 0xFF2B121C),
        CIVILIAN_AND_WORKS("civilian", 0xFF6CC8F2, 0xFF162A36);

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
    public static final int VARIANT_POLICE = 5;
    public static final int VARIANT_CONSTABULARY = 6;
    public static final int VARIANT_MILITIA = 7;
    public static final int VARIANT_CIV_SEDAN = 10;
    public static final int VARIANT_CIV_TAXI = 11;
    public static final int VARIANT_CIV_POLICE = 12;
    public static final int VARIANT_CIV_AMBULANCE = 13;
    public static final int VARIANT_CIV_FIRE_TRUCK = 14;
    public static final int VARIANT_CIV_EVAC_BUS = 15;
    public static final int VARIANT_BLDG_CHECKPOINT = 20;
    public static final int VARIANT_BLDG_HOSPITAL = 21;
    public static final int VARIANT_BLDG_CAMP = 22;
    public static final int VARIANT_BLDG_BUNKER = 23;
    public static final int VARIANT_BLDG_BW_OUTPOST = 24;
    public static final int VARIANT_BLDG_BARRACKS = 25;
    public static final int VARIANT_BLDG_HELIPAD = 26;

    public record TemperRange(int minTrain, int maxTrain, int minComp, int maxComp, int minShake, int maxShake) {}

    /** Returns live SoldierTemper individual roll range for infantry entries backed by MilitarySoldier, else null. */
    public static TemperRange temperRangeFor(Entry e) {
        if (e == null) return null;
        String eid = e.entityId();
        boolean watchSoldier = eid.equals("blacklight:blackwatch_soldier")
                || eid.equals("blacklight:blackwatch_heavy")
                || eid.equals("blacklight:blackwatch_commander");
        boolean regularSoldier = eid.equals("blacklight:military_soldier")
                || eid.equals("blacklight:military_heavy")
                || eid.equals("blacklight:military_officer");
        if (!watchSoldier && !regularSoldier) return null;
        int tMin = watchSoldier ? com.codex.blacklight.military.SoldierTemper.WATCH_TRAIN_MIN : com.codex.blacklight.military.SoldierTemper.REGULAR_TRAIN_MIN;
        int tMax = tMin + (watchSoldier ? com.codex.blacklight.military.SoldierTemper.WATCH_TRAIN_SPAN : com.codex.blacklight.military.SoldierTemper.REGULAR_TRAIN_SPAN) - 1;
        int cMin = watchSoldier ? com.codex.blacklight.military.SoldierTemper.WATCH_COMP_MIN : com.codex.blacklight.military.SoldierTemper.REGULAR_COMP_MIN;
        int cMax = cMin + (watchSoldier ? com.codex.blacklight.military.SoldierTemper.WATCH_COMP_SPAN : com.codex.blacklight.military.SoldierTemper.REGULAR_COMP_SPAN) - 1;
        return new TemperRange(tMin, tMax, cMin, cMax,
                com.codex.blacklight.military.SoldierTemper.shakeThreshold(cMin),
                com.codex.blacklight.military.SoldierTemper.shakeThreshold(cMax));
    }

    public static com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind blueprintKindFor(int variantFlag) {
        return switch (variantFlag) {
            case VARIANT_BLDG_CHECKPOINT -> com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind.CHECKPOINT_LINE;
            case VARIANT_BLDG_HOSPITAL -> com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind.FIELD_HOSPITAL;
            case VARIANT_BLDG_CAMP -> com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind.EVAC_TENT_CAMP;
            case VARIANT_BLDG_BUNKER -> com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind.MG_BUNKER_TOWER;
            case VARIANT_BLDG_BW_OUTPOST -> com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind.BLACKWATCH_OUTPOST;
            case VARIANT_BLDG_BARRACKS -> com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind.MILITARY_BARRACKS;
            case VARIANT_BLDG_HELIPAD -> com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind.HELIPAD;
            default -> null;
        };
    }

    public static com.codex.blacklight.entity.CivilianVehicle.Variant civilianVehicleVariantFor(int variantFlag) {
        return switch (variantFlag) {
            case VARIANT_CIV_SEDAN -> com.codex.blacklight.entity.CivilianVehicle.Variant.SEDAN;
            case VARIANT_CIV_TAXI -> com.codex.blacklight.entity.CivilianVehicle.Variant.TAXI;
            case VARIANT_CIV_POLICE -> com.codex.blacklight.entity.CivilianVehicle.Variant.POLICE;
            case VARIANT_CIV_AMBULANCE -> com.codex.blacklight.entity.CivilianVehicle.Variant.AMBULANCE;
            case VARIANT_CIV_FIRE_TRUCK -> com.codex.blacklight.entity.CivilianVehicle.Variant.FIRE_TRUCK;
            case VARIANT_CIV_EVAC_BUS -> com.codex.blacklight.entity.CivilianVehicle.Variant.EVAC_BUS;
            default -> null;
        };
    }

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

    public enum SubFilter {
        ALL("all"),
        INFANTRY("infantry"),
        VEHICLES("vehicles"),
        AIR("air"),
        NAVY("navy"),
        HORDE("horde"),
        EVOLVED("evolved"),
        BOSS("boss"),
        CIVIC_FORCES("civic_forces"),
        CIVIC_VEHICLES("civic_vehicles"),
        FORTIFICATIONS("fortifications");

        public final String id;

        SubFilter(String id) { this.id = id; }

        public String langKey() { return "bestiary.blacklight.subfilter." + id; }
    }

    public static List<SubFilter> subFiltersFor(Faction faction) {
        if (faction == null) return List.of(SubFilter.ALL);
        return switch (faction) {
            case REGULAR_MILITARY -> List.of(SubFilter.ALL, SubFilter.INFANTRY, SubFilter.VEHICLES, SubFilter.AIR, SubFilter.NAVY);
            case BLACKWATCH -> List.of(SubFilter.ALL, SubFilter.INFANTRY, SubFilter.AIR, SubFilter.VEHICLES);
            case INFECTED_SWARM -> List.of(SubFilter.ALL, SubFilter.HORDE, SubFilter.EVOLVED, SubFilter.BOSS);
            case CIVILIAN_AND_WORKS -> List.of(SubFilter.ALL, SubFilter.CIVIC_FORCES, SubFilter.CIVIC_VEHICLES, SubFilter.FORTIFICATIONS);
        };
    }

    public static boolean matchesSubFilter(Entry e, SubFilter sub) {
        if (e == null || sub == null || sub == SubFilter.ALL) return true;
        String b = e.branchKey();
        return switch (e.faction()) {
            case REGULAR_MILITARY -> switch (sub) {
                case INFANTRY -> b.endsWith(".army") || b.endsWith(".marines");
                case VEHICLES -> b.endsWith(".armor") || b.endsWith(".mobility") || b.endsWith(".artillery")
                        || b.endsWith(".aa") || b.endsWith(".logistics");
                case AIR -> b.endsWith(".airforce");
                case NAVY -> b.endsWith(".navy");
                default -> true;
            };
            case BLACKWATCH -> switch (sub) {
                case INFANTRY -> e.id().equals("bw_trooper") || e.id().equals("bw_heavy")
                        || e.id().equals("bw_commander") || e.id().equals("bw_super_soldier");
                case AIR -> e.id().equals("bw_apache") || e.id().equals("bw_switchblade");
                case VEHICLES -> e.id().equals("bw_tank") || e.id().equals("bw_apc")
                        || e.id().equals("bw_howitzer") || e.id().equals("bw_aa_flak");
                default -> true;
            };
            case INFECTED_SWARM -> switch (sub) {
                case HORDE -> b.endsWith(".horde") || b.endsWith(".mutant") || b.endsWith(".air_swarm");
                case EVOLVED -> b.endsWith(".evolved") || b.endsWith(".hive");
                case BOSS -> b.endsWith(".apex") || b.endsWith(".boss");
                default -> true;
            };
            case CIVILIAN_AND_WORKS -> switch (sub) {
                case CIVIC_FORCES -> b.endsWith(".civilian") || b.endsWith(".municipal");
                case CIVIC_VEHICLES -> b.endsWith(".civic_vehicle");
                case FORTIFICATIONS -> b.endsWith(".fortification");
                default -> true;
            };
        };
    }

    /** Pure headless-testable filter by faction, sub-filter, and optional case-insensitive substring. */
    public static List<Entry> filter(Faction faction, String query, java.util.function.Function<Entry, String> titleResolver) {
        return filter(faction, SubFilter.ALL, query, titleResolver);
    }

    public static List<Entry> filter(Faction faction, SubFilter subFilter, String query,
                                     java.util.function.Function<Entry, String> titleResolver) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Entry> out = new ArrayList<>();
        for (Entry e : all()) {
            if (faction != null && e.faction() != faction) continue;
            if (!matchesSubFilter(e, subFilter)) continue;
            if (q.isEmpty()) {
                out.add(e);
                continue;
            }
            String title = titleResolver == null ? e.id() : titleResolver.apply(e);
            if (e.id().toLowerCase(Locale.ROOT).contains(q)
                    || e.entityId().toLowerCase(Locale.ROOT).contains(q)
                    || e.branchKey().toLowerCase(Locale.ROOT).contains(q)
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
        list.add(entry("rq7_recon_uav", Faction.REGULAR_MILITARY, "airforce", "blacklight:recon_uav", VARIANT_DEFAULT,
                28, 0, 0, 140, 8.4, 28F, 0.45F));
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
                        com.codex.blacklight.entity.MilitaryAttackUav.Mode.LOITER_MUNITION), 120, 9.6, 27F, 0.45F));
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
                com.codex.blacklight.combat.SupremeHunterBalance.DAMAGE, 10.0, com.codex.blacklight.combat.SupremeHunterBalance.SPEED * 20, 16.5F, 0.22F));

        // ===== 4. CIVILIAN FORCES, MUNICIPAL VEHICLES & PRESET ENGINEER FORTIFICATIONS =====
        list.add(entry("civ_resident", Faction.CIVILIAN_AND_WORKS, "civilian", "blacklight:city_resident", VARIANT_DEFAULT,
                20, 0, 0, 16, 5.8, 44F, 0F));
        list.add(entry("civ_police", Faction.CIVILIAN_AND_WORKS, "municipal", "blacklight:military_soldier", VARIANT_POLICE,
                armyTrooper.health(), 2, armyTrooper.damage() * 0.85, 36, armyTrooper.speed() * 20, 44F, 0F));
        list.add(entry("civ_constabulary", Faction.CIVILIAN_AND_WORKS, "municipal", "blacklight:military_soldier", VARIANT_CONSTABULARY,
                armyTrooper.health(), 3, armyTrooper.damage() * 0.90, 40, armyTrooper.speed() * 20, 44F, 0F));
        list.add(entry("civ_militia", Faction.CIVILIAN_AND_WORKS, "municipal", "blacklight:military_soldier", VARIANT_MILITIA,
                armyTrooper.health(), 2, armyTrooper.damage() * 0.85, 38, armyTrooper.speed() * 20, 44F, 0F));

        var sedan = com.codex.blacklight.entity.CivilianVehicle.Variant.SEDAN;
        var taxi = com.codex.blacklight.entity.CivilianVehicle.Variant.TAXI;
        var policeCar = com.codex.blacklight.entity.CivilianVehicle.Variant.POLICE;
        var ambulance = com.codex.blacklight.entity.CivilianVehicle.Variant.AMBULANCE;
        var fireTruck = com.codex.blacklight.entity.CivilianVehicle.Variant.FIRE_TRUCK;
        var evacBus = com.codex.blacklight.entity.CivilianVehicle.Variant.EVAC_BUS;
        list.add(entry("civ_sedan", Faction.CIVILIAN_AND_WORKS, "civic_vehicle", "blacklight:civilian_vehicle", VARIANT_CIV_SEDAN,
                sedan.maxHealth, 4, 0, 0, sedan.maxSpeed * 20, 22F, 0.15F));
        list.add(entry("civ_taxi", Faction.CIVILIAN_AND_WORKS, "civic_vehicle", "blacklight:civilian_vehicle", VARIANT_CIV_TAXI,
                taxi.maxHealth, 4, 0, 0, taxi.maxSpeed * 20, 22F, 0.15F));
        list.add(entry("civ_police_car", Faction.CIVILIAN_AND_WORKS, "civic_vehicle", "blacklight:civilian_vehicle", VARIANT_CIV_POLICE,
                policeCar.maxHealth, 8, 0, 0, policeCar.maxSpeed * 20, 21F, 0.15F));
        list.add(entry("civ_ambulance", Faction.CIVILIAN_AND_WORKS, "civic_vehicle", "blacklight:civilian_vehicle", VARIANT_CIV_AMBULANCE,
                ambulance.maxHealth, 8, 0, 0, ambulance.maxSpeed * 20, 19F, 0.15F));
        list.add(entry("civ_fire_truck", Faction.CIVILIAN_AND_WORKS, "civic_vehicle", "blacklight:civilian_vehicle", VARIANT_CIV_FIRE_TRUCK,
                fireTruck.maxHealth, 14, 0, 0, fireTruck.maxSpeed * 20, 13.5F, 0.30F));
        list.add(entry("civ_evac_bus", Faction.CIVILIAN_AND_WORKS, "civic_vehicle", "blacklight:civilian_vehicle", VARIANT_CIV_EVAC_BUS,
                evacBus.maxHealth, 10, 0, 0, evacBus.maxSpeed * 20, 13.0F, 0.30F));

        // All 7 Hand-Crafted Preset Military Engineer Architectural Blueprints (360° 3D Voxel Preview!)
        list.add(entry("bldg_checkpoint", Faction.CIVILIAN_AND_WORKS, "fortification", "blacklight:blueprint_checkpoint", VARIANT_BLDG_CHECKPOINT,
                420, 18, 12, 48, 0, 18F, 0F));
        list.add(entry("bldg_hospital", Faction.CIVILIAN_AND_WORKS, "fortification", "blacklight:blueprint_hospital", VARIANT_BLDG_HOSPITAL,
                560, 14, 0, 44, 0, 18F, 0F));
        list.add(entry("bldg_camp", Faction.CIVILIAN_AND_WORKS, "fortification", "blacklight:blueprint_camp", VARIANT_BLDG_CAMP,
                380, 8, 0, 32, 0, 18F, 0F));
        list.add(entry("bldg_bunker", Faction.CIVILIAN_AND_WORKS, "fortification", "blacklight:blueprint_bunker", VARIANT_BLDG_BUNKER,
                920, 28, 22, 64, 0, 18F, 0F));
        list.add(entry("bldg_bw_outpost", Faction.CIVILIAN_AND_WORKS, "fortification", "blacklight:blueprint_blackwatch", VARIANT_BLDG_BW_OUTPOST,
                1100, 30, 26, 72, 0, 18F, 0F));
        list.add(entry("bldg_barracks", Faction.CIVILIAN_AND_WORKS, "fortification", "blacklight:blueprint_barracks", VARIANT_BLDG_BARRACKS,
                760, 20, 0, 44, 0, 18F, 0F));
        list.add(entry("bldg_helipad", Faction.CIVILIAN_AND_WORKS, "fortification", "blacklight:blueprint_helipad", VARIANT_BLDG_HELIPAD,
                480, 16, 0, 96, 0, 18F, 0F));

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
