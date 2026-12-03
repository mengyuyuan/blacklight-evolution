package com.codex.blacklight.registry;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.entity.BlacklightVirusVialEntity;
import com.codex.blacklight.entity.GroundSpikeEntity;
import com.codex.blacklight.entity.HiveVariant;
import com.codex.blacklight.entity.SpineBeast;
import com.codex.blacklight.entity.Reclaimer;
import com.codex.blacklight.entity.Lurker;
import com.codex.blacklight.entity.RelayHost;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModEntities {
    private static final DeferredRegister<EntityType<?>> ENTITIES =
             DeferredRegister.create(Registries.ENTITY_TYPE, BlacklightNeoMod.MOD_ID);

    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.military.aircraft.WingAircraft>> STRIKE_PLANE=wing("strike_plane",false),PATROL_FIGHTER=wing("patrol_fighter",true);
    private static DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.military.aircraft.WingAircraft>> wing(String key,boolean fighter){return ENTITIES.register(key,()->EntityType.Builder.<com.codex.blacklight.military.aircraft.WingAircraft>of((t,l)->new com.codex.blacklight.military.aircraft.WingAircraft(t,l,fighter),MobCategory.MISC).sized(3.6f,1.6f).clientTrackingRange(12).updateInterval(2).build(key));}

    public static final DeferredHolder<EntityType<?>, EntityType<SpineBeast>> SPINE_BEAST = variant("spine_beast", SpineBeast::new, 1.15F, 1.5F);
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.city.CityResident>> CITY_RESIDENT =
            ENTITIES.register("city_resident",()->EntityType.Builder.of(com.codex.blacklight.city.CityResident::new,MobCategory.CREATURE)
                    .sized(.6F,1.8F).clientTrackingRange(8).build("city_resident"));
    public static final DeferredHolder<EntityType<?>, EntityType<Reclaimer>> RECLAIMER = variant("reclaimer", Reclaimer::new, 1.3F, 1.85F);
    public static final DeferredHolder<EntityType<?>, EntityType<Lurker>> LURKER = variant("lurker", Lurker::new, 1.25F, .65F);
    public static final DeferredHolder<EntityType<?>, EntityType<RelayHost>> RELAY_HOST = variant("relay_host", RelayHost::new, 1.05F, 2.25F);
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.ChoirMind>> CHOIR_ARBITER =
            variant("choir_arbiter",(t,l)->new com.codex.blacklight.entity.ChoirMind(t,l,true),1.25F,2.35F);
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.ChoirMind>> TRAIL_SEER =
            variant("trail_seer",(t,l)->new com.codex.blacklight.entity.ChoirMind(t,l,false),1.05F,1.15F);
    public static final DeferredHolder<EntityType<?>, EntityType<net.minecraft.world.entity.projectile.Arrow>> SPINE_QUILL =
            ENTITIES.register("spine_quill", () -> EntityType.Builder.<net.minecraft.world.entity.projectile.Arrow>of(
                    net.minecraft.world.entity.projectile.Arrow::new, MobCategory.MISC).sized(.3F, .3F)
                    .clientTrackingRange(8).updateInterval(1).build("spine_quill"));

    private static <T extends HiveVariant> DeferredHolder<EntityType<?>, EntityType<T>> variant(
            String id, EntityType.EntityFactory<T> factory, float width, float height) {
        return ENTITIES.register(id, () -> EntityType.Builder.of(factory, MobCategory.MONSTER)
                .sized(width, height).clientTrackingRange(10).updateInterval(2).build(id));
    }

    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.BlacklightInfectedHost>> INFECTED_HOST =
            ENTITIES.register("infected_host", () -> EntityType.Builder
                    .<com.codex.blacklight.entity.BlacklightInfectedHost>of(com.codex.blacklight.entity.BlacklightInfectedHost::new, MobCategory.MONSTER)
                    .sized(.9F, 1.2F).clientTrackingRange(16).updateInterval(2).build("infected_host"));

    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.BlacklightCommonInfected>> COMMON_INFECTED =
            ENTITIES.register("common_infected", () -> EntityType.Builder
                    .<com.codex.blacklight.entity.BlacklightCommonInfected>of(com.codex.blacklight.entity.BlacklightCommonInfected::new,MobCategory.MONSTER)
                    .sized(.6F,1.95F).clientTrackingRange(10).updateInterval(2).build("common_infected"));

    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.GreeneTendrilPod>> GREENE_TENDRIL_POD =
            ENTITIES.register("greene_tendril_pod",()->EntityType.Builder.<com.codex.blacklight.entity.GreeneTendrilPod>of(
                    com.codex.blacklight.entity.GreeneTendrilPod::new,MobCategory.MISC).sized(1.20F,.94F).clientTrackingRange(8).updateInterval(2).build("greene_tendril_pod"));
    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.GoddessEmplacement>> GREENE_SPINE_CANNON =
            ENTITIES.register("greene_spine_cannon",()->EntityType.Builder.<com.codex.blacklight.entity.GoddessEmplacement>of(
                    com.codex.blacklight.entity.GoddessEmplacement::new,MobCategory.MISC).sized(.86F,.80F).clientTrackingRange(8).updateInterval(2).build("greene_spine_cannon"));
    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.GoddessEmplacement>> GREENE_GROUND_WRIST =
            ENTITIES.register("greene_ground_wrist",()->EntityType.Builder.<com.codex.blacklight.entity.GoddessEmplacement>of(
                    com.codex.blacklight.entity.GoddessEmplacement::new,MobCategory.MISC).sized(.78F,.76F).clientTrackingRange(8).updateInterval(2).build("greene_ground_wrist"));

    public static final DeferredHolder<EntityType<?>, EntityType<GroundSpikeEntity>> GROUND_SPIKE =
            ENTITIES.register("ground_spike", () -> EntityType.Builder
                    .<GroundSpikeEntity>of(GroundSpikeEntity::new, MobCategory.MISC)
                    .sized(3.6F, 5.4F)
                    .clientTrackingRange(8)
                    .updateInterval(1)
                    .noSave()
                    .noSummon()
                    .build("ground_spike"));

    public static final DeferredHolder<EntityType<?>, EntityType<BlacklightVirusVialEntity>> BLACKLIGHT_VIRUS_VIAL =
            ENTITIES.register("blacklight_virus_vial", () -> EntityType.Builder
                    .<BlacklightVirusVialEntity>of(BlacklightVirusVialEntity::new, MobCategory.MISC)
                    .sized(0.28F, 0.42F)
                    .clientTrackingRange(8)
                    .updateInterval(10)
                    .build("blacklight_virus_vial"));

    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.BlacklightHunter>> BLACKLIGHT_HUNTER =
            ENTITIES.register("blacklight_hunter", () -> EntityType.Builder
                    .<com.codex.blacklight.entity.BlacklightHunter>of(com.codex.blacklight.entity.BlacklightHunter::new, MobCategory.MONSTER)
                    .sized(1.05F, 2.35F).clientTrackingRange(10).updateInterval(1).build("blacklight_hunter"));

    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlacklightMutant>> BLACKLIGHT_STALKER=mutant("blacklight_stalker",com.codex.blacklight.entity.BlacklightMutant.Kind.STALKER,.9F,1.1F);
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlacklightMutant>> BLACKLIGHT_SPITTER=mutant("blacklight_spitter",com.codex.blacklight.entity.BlacklightMutant.Kind.SPITTER,.8F,2.0F);
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlacklightMutant>> BLACKLIGHT_BRUTE=mutant("blacklight_brute",com.codex.blacklight.entity.BlacklightMutant.Kind.BRUTE,1.3F,2.5F);
    private static DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlacklightMutant>> mutant(String id,com.codex.blacklight.entity.BlacklightMutant.Kind kind,float width,float height){
        return ENTITIES.register(id,()->EntityType.Builder.<com.codex.blacklight.entity.BlacklightMutant>of((type,level)->new com.codex.blacklight.entity.BlacklightMutant(type,level,kind),MobCategory.MONSTER).sized(width,height).clientTrackingRange(10).updateInterval(kind!=com.codex.blacklight.entity.BlacklightMutant.Kind.SPITTER?1:2).build(id));
    }
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlacklightHive>> BLACKLIGHT_HIVE=ENTITIES.register("blacklight_hive",()->EntityType.Builder.<com.codex.blacklight.entity.BlacklightHive>of(com.codex.blacklight.entity.BlacklightHive::new,MobCategory.MONSTER).sized(4,3.5F).clientTrackingRange(12).build("blacklight_hive"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlacklightSpit>> BLACKLIGHT_SPIT=ENTITIES.register("blacklight_spit",()->EntityType.Builder.<com.codex.blacklight.entity.BlacklightSpit>of(com.codex.blacklight.entity.BlacklightSpit::new,MobCategory.MISC).sized(.25F,.25F).clientTrackingRange(8).updateInterval(1).build("blacklight_spit"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.EvolvedQuill>> EVOLVED_QUILL=ENTITIES.register("evolved_quill",()->EntityType.Builder.<com.codex.blacklight.entity.EvolvedQuill>of(com.codex.blacklight.entity.EvolvedQuill::new,MobCategory.MISC).sized(.18F,.18F).clientTrackingRange(10).updateInterval(1).build("evolved_quill"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.InfectedTumor>> INFECTED_TUMOR=ENTITIES.register("infected_tumor",()->EntityType.Builder.<com.codex.blacklight.entity.InfectedTumor>of(com.codex.blacklight.entity.InfectedTumor::new,MobCategory.MISC).sized(.65F,.65F).clientTrackingRange(12).updateInterval(1).noSave().noSummon().build("infected_tumor"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.HiveTendril>> HIVE_TENDRIL=ENTITIES.register("hive_tendril",()->EntityType.Builder.<com.codex.blacklight.entity.HiveTendril>of(com.codex.blacklight.entity.HiveTendril::new,MobCategory.MISC).sized(.8F,.8F).clientTrackingRange(12).updateInterval(1).noSave().noSummon().build("hive_tendril"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.ThrownBlock>> THROWN_BLOCK=ENTITIES.register("thrown_block",()->EntityType.Builder.<com.codex.blacklight.entity.ThrownBlock>of(com.codex.blacklight.entity.ThrownBlock::new,MobCategory.MISC).sized(.9F,.9F).clientTrackingRange(10).updateInterval(1).build("thrown_block"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlackwatchSoldier>> BLACKWATCH_SOLDIER=ENTITIES.register("blackwatch_soldier",()->EntityType.Builder.<com.codex.blacklight.entity.BlackwatchSoldier>of(com.codex.blacklight.entity.BlackwatchSoldier::new,MobCategory.MONSTER).sized(.6F,1.95F).clientTrackingRange(10).updateInterval(2).build("blackwatch_soldier"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlackwatchSoldier>> BLACKWATCH_HEAVY=ENTITIES.register("blackwatch_heavy",()->EntityType.Builder.<com.codex.blacklight.entity.BlackwatchSoldier>of(com.codex.blacklight.entity.BlackwatchSoldier::new,MobCategory.MONSTER).sized(.6F,1.95F).clientTrackingRange(10).updateInterval(2).build("blackwatch_heavy"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.RegularSoldier>> MILITARY_SOLDIER=ENTITIES.register("military_soldier",()->EntityType.Builder.<com.codex.blacklight.entity.RegularSoldier>of(com.codex.blacklight.entity.RegularSoldier::new,MobCategory.MONSTER).sized(.6F,1.95F).clientTrackingRange(10).updateInterval(2).build("military_soldier"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.RegularSoldier>> MILITARY_HEAVY=ENTITIES.register("military_heavy",()->EntityType.Builder.<com.codex.blacklight.entity.RegularSoldier>of(com.codex.blacklight.entity.RegularSoldier::new,MobCategory.MONSTER).sized(.6F,1.95F).clientTrackingRange(10).updateInterval(2).build("military_heavy"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BiomassHusk>> BIOMASS_HUSK=ENTITIES.register("biomass_husk",()->EntityType.Builder.<com.codex.blacklight.entity.BiomassHusk>of(com.codex.blacklight.entity.BiomassHusk::new,MobCategory.MISC).sized(.6F,1.8F).clientTrackingRange(10).updateInterval(2).build("biomass_husk"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BackspineQuill>> BACKSPINE_QUILL=ENTITIES.register("backspine_quill",()->EntityType.Builder.<com.codex.blacklight.entity.BackspineQuill>of(com.codex.blacklight.entity.BackspineQuill::new,MobCategory.MISC).sized(.25F,.25F).clientTrackingRange(12).updateInterval(1).build("backspine_quill"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.QuillOrgan>> QUILL_ORGAN=ENTITIES.register("quill_organ",()->EntityType.Builder.<com.codex.blacklight.entity.QuillOrgan>of(com.codex.blacklight.entity.QuillOrgan::new,MobCategory.MISC).sized(.25F,.25F).clientTrackingRange(12).updateInterval(1).build("quill_organ"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.firearms.OrdnanceProjectile>> MILITARY_ORDNANCE=ENTITIES.register("military_ordnance",()->EntityType.Builder.<com.codex.blacklight.firearms.OrdnanceProjectile>of(com.codex.blacklight.firearms.OrdnanceProjectile::new,MobCategory.MISC).sized(.25F,.25F).clientTrackingRange(12).updateInterval(1).build("military_ordnance"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.firearms.VehicleOrdnanceProjectile>> VEHICLE_ORDNANCE=ENTITIES.register("vehicle_ordnance",()->EntityType.Builder.<com.codex.blacklight.firearms.VehicleOrdnanceProjectile>of(com.codex.blacklight.firearms.VehicleOrdnanceProjectile::new,MobCategory.MISC).sized(.25F,.25F).clientTrackingRange(12).updateInterval(1).build("vehicle_ordnance"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.firearms.HellfireBlastEntity>> HELLFIRE_BLAST=ENTITIES.register("hellfire_blast",()->EntityType.Builder.<com.codex.blacklight.firearms.HellfireBlastEntity>of(com.codex.blacklight.firearms.HellfireBlastEntity::new,MobCategory.MISC).sized(.1F,.1F).clientTrackingRange(1).updateInterval(20).build("hellfire_blast"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.RegularSoldier>> MILITARY_TEAM_LEADER=ENTITIES.register("military_team_leader",()->EntityType.Builder.<com.codex.blacklight.entity.RegularSoldier>of((type,level)->new com.codex.blacklight.entity.RegularSoldier(type,level,com.codex.blacklight.military.MilitaryRole.TEAM_LEADER),MobCategory.MONSTER).sized(.6F,1.95F).clientTrackingRange(10).updateInterval(2).build("military_team_leader"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.RegularSoldier>> MILITARY_OFFICER=ENTITIES.register("military_officer",()->EntityType.Builder.<com.codex.blacklight.entity.RegularSoldier>of((type,level)->new com.codex.blacklight.entity.RegularSoldier(type,level,com.codex.blacklight.military.MilitaryRole.OFFICER),MobCategory.MONSTER).sized(.6F,1.95F).clientTrackingRange(10).updateInterval(2).build("military_officer"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.RegularSoldier>> MILITARY_COMMANDER=ENTITIES.register("military_commander",()->EntityType.Builder.<com.codex.blacklight.entity.RegularSoldier>of((type,level)->new com.codex.blacklight.entity.RegularSoldier(type,level,com.codex.blacklight.military.MilitaryRole.COMMANDER),MobCategory.MONSTER).sized(.6F,1.95F).clientTrackingRange(10).updateInterval(2).build("military_commander"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlackwatchSoldier>> BLACKWATCH_TEAM_LEADER=ENTITIES.register("blackwatch_team_leader",()->EntityType.Builder.<com.codex.blacklight.entity.BlackwatchSoldier>of((type,level)->new com.codex.blacklight.entity.BlackwatchSoldier(type,level,com.codex.blacklight.military.MilitaryRole.TEAM_LEADER),MobCategory.MONSTER).sized(.6F,1.95F).clientTrackingRange(10).updateInterval(2).build("blackwatch_team_leader"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlackwatchSoldier>> BLACKWATCH_OFFICER=ENTITIES.register("blackwatch_officer",()->EntityType.Builder.<com.codex.blacklight.entity.BlackwatchSoldier>of((type,level)->new com.codex.blacklight.entity.BlackwatchSoldier(type,level,com.codex.blacklight.military.MilitaryRole.OFFICER),MobCategory.MONSTER).sized(.6F,1.95F).clientTrackingRange(10).updateInterval(2).build("blackwatch_officer"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlackwatchSoldier>> BLACKWATCH_COMMANDER=ENTITIES.register("blackwatch_commander",()->EntityType.Builder.<com.codex.blacklight.entity.BlackwatchSoldier>of((type,level)->new com.codex.blacklight.entity.BlackwatchSoldier(type,level,com.codex.blacklight.military.MilitaryRole.COMMANDER),MobCategory.MONSTER).sized(.6F,1.95F).clientTrackingRange(10).updateInterval(2).build("blackwatch_commander"));
    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.MilitaryVehicle>> MILITARY_TRUCK = vehicle("military_truck", "truck", com.codex.blacklight.military.MilitaryFaction.MILITARY, 2.489F, 3.556F);
    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.MilitaryVehicle>> MILITARY_APC = vehicle("military_apc", "apc", com.codex.blacklight.military.MilitaryFaction.MILITARY, 3.33F, 3.61F);
    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.MilitaryVehicle>> MILITARY_TANK = vehicle("military_tank", "tank", com.codex.blacklight.military.MilitaryFaction.MILITARY, 3.66F, 2.37F);
    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.MilitaryVehicle>> BLACKWATCH_TRUCK = vehicle("blackwatch_truck", "truck", com.codex.blacklight.military.MilitaryFaction.BLACKWATCH, 2.489F, 3.556F);
    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.MilitaryVehicle>> BLACKWATCH_APC = vehicle("blackwatch_apc", "apc", com.codex.blacklight.military.MilitaryFaction.BLACKWATCH, 3.33F, 3.61F);
    public static final DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.MilitaryVehicle>> BLACKWATCH_TANK = vehicle("blackwatch_tank", "tank", com.codex.blacklight.military.MilitaryFaction.BLACKWATCH, 3.66F, 2.37F);
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.MilitaryVehicle>> MILITARY_AA=special("military_air_defence",false,true),
            WATCH_AA=special("blackwatch_air_defence",true,true),MILITARY_SPG=special("military_howitzer",false,false),WATCH_SPG=special("blackwatch_howitzer",true,false);
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.MilitaryVehicle>> MILITARY_FIELD_GUN=special("military_field_gun",false,false),WATCH_FIELD_GUN=special("blackwatch_field_gun",true,false),MILITARY_FLAK=special("military_flak_post",false,true),WATCH_FLAK=special("blackwatch_flak_post",true,true);
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.MilitaryVehicle>> MILITARY_HUMVEE=humvee("military_humvee",false),WATCH_HUMVEE=humvee("blackwatch_humvee",true);
    private static DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.MilitaryVehicle>> humvee(String id,boolean watch){
        return ENTITIES.register(id,()->EntityType.Builder.<com.codex.blacklight.entity.MilitaryVehicle>of((t,l)->
                new com.codex.blacklight.entity.MilitaryVehicle(t,l,"apc",watch?com.codex.blacklight.military.MilitaryFaction.BLACKWATCH:
                        com.codex.blacklight.military.MilitaryFaction.MILITARY,com.codex.blacklight.military.vehicle.FieldEquipment.RECON_HUMVEE),MobCategory.MISC)
                .sized(2.4F,2.35F).clientTrackingRange(16).updateInterval(1).build(id));
    }
    private static DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.MilitaryVehicle>> special(String id,boolean watch,boolean air){
        return ENTITIES.register(id,()->EntityType.Builder.<com.codex.blacklight.entity.MilitaryVehicle>of((t,l)->
                new com.codex.blacklight.entity.MilitaryVehicle(t,l,air?"apc":"tank",watch?com.codex.blacklight.military.MilitaryFaction.BLACKWATCH:
                        com.codex.blacklight.military.MilitaryFaction.MILITARY,air?com.codex.blacklight.military.vehicle.FieldEquipment.AIR_DEFENCE:
                        com.codex.blacklight.military.vehicle.FieldEquipment.HOWITZER),MobCategory.MISC)
                .sized(air?3.3F:4F,air?3.3F:3.4F).clientTrackingRange(16).updateInterval(1).build(id));
    }
    private static DeferredHolder<EntityType<?>, EntityType<com.codex.blacklight.entity.MilitaryVehicle>> vehicle(String id, String chassis, com.codex.blacklight.military.MilitaryFaction faction, float width, float height) {
        return ENTITIES.register(id, () -> EntityType.Builder.<com.codex.blacklight.entity.MilitaryVehicle>of((type, level) -> new com.codex.blacklight.entity.MilitaryVehicle(type, level, chassis, faction), MobCategory.MISC)
                .sized(width, height).clientTrackingRange(16).updateInterval(1).build(id));
    }

    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlackwatchHelicopter>> BLACKWATCH_HELICOPTER=ENTITIES.register("blackwatch_helicopter",()->EntityType.Builder.<com.codex.blacklight.entity.BlackwatchHelicopter>of(com.codex.blacklight.entity.BlackwatchHelicopter::new,MobCategory.MISC).sized(3.3F,3.75F).clientTrackingRange(16).updateInterval(1).build("blackwatch_helicopter"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.CivilianVehicle>> CIVILIAN_VEHICLE=ENTITIES.register("civilian_vehicle",()->EntityType.Builder.<com.codex.blacklight.entity.CivilianVehicle>of(com.codex.blacklight.entity.CivilianVehicle::new,MobCategory.MISC).sized(2.25F,1.95F).clientTrackingRange(14).updateInterval(1).build("civilian_vehicle"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.NavalSupplyBarge>> NAVAL_SUPPLY_BARGE=ENTITIES.register("naval_supply_barge",()->EntityType.Builder.<com.codex.blacklight.entity.NavalSupplyBarge>of(com.codex.blacklight.entity.NavalSupplyBarge::new,MobCategory.MISC).sized(5.2F,2.25F).clientTrackingRange(20).updateInterval(1).build("naval_supply_barge"));

    private ModEntities() {
    }

    /** First authored boss; 1.6x the hunter rig. */
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlacklightSupremeHunter>> SUPREME_HUNTER=ENTITIES.register("supreme_hunter",()->EntityType.Builder.<com.codex.blacklight.entity.BlacklightSupremeHunter>of(com.codex.blacklight.entity.BlacklightSupremeHunter::new,MobCategory.MONSTER).sized(2.3F,5.1F).fireImmune().clientTrackingRange(16).updateInterval(1).build("supreme_hunter"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.SupremeHunterDebris>> SUPREME_HUNTER_DEBRIS=ENTITIES.register("supreme_hunter_debris",()->EntityType.Builder.<com.codex.blacklight.entity.SupremeHunterDebris>of(com.codex.blacklight.entity.SupremeHunterDebris::new,MobCategory.MISC).sized(.9F,.9F).clientTrackingRange(10).updateInterval(1).build("supreme_hunter_debris"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.HydraDebris>> HYDRA_DEBRIS=ENTITIES.register("hydra_debris",()->EntityType.Builder.<com.codex.blacklight.entity.HydraDebris>of(com.codex.blacklight.entity.HydraDebris::new,MobCategory.MISC).sized(.9F,.9F).clientTrackingRange(10).updateInterval(1).build("hydra_debris"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.entity.BlacklightHydra>> BLACKLIGHT_HYDRA=ENTITIES.register("blacklight_hydra",()->EntityType.Builder.<com.codex.blacklight.entity.BlacklightHydra>of(com.codex.blacklight.entity.BlacklightHydra::new,MobCategory.MONSTER).sized(2.4F,5.0F).clientTrackingRange(12).updateInterval(1).build("blacklight_hydra"));

    public static void register(IEventBus bus) {
        ENTITIES.register(bus);
        bus.addListener((net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent e)->e.put(BLACKLIGHT_HYDRA.get(),com.codex.blacklight.entity.BlacklightHydra.attributes().build()));
        bus.addListener((net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent e)->e.put(BIOMASS_HUSK.get(),com.codex.blacklight.entity.BiomassHusk.attributes().build()));
        bus.addListener((net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent event)->{
            event.put(STRIKE_PLANE.get(),com.codex.blacklight.military.aircraft.WingAircraft.attributes().build());event.put(PATROL_FIGHTER.get(),com.codex.blacklight.military.aircraft.WingAircraft.attributes().build());
            event.put(BLACKWATCH_SOLDIER.get(),com.codex.blacklight.entity.BlackwatchSoldier.attributes(false).build());
            event.put(BLACKWATCH_HEAVY.get(),com.codex.blacklight.entity.BlackwatchSoldier.attributes(true).build());
            event.put(MILITARY_SOLDIER.get(),com.codex.blacklight.entity.MilitarySoldier.attributes(com.codex.blacklight.military.MilitaryFaction.MILITARY,false).build());
            event.put(MILITARY_HEAVY.get(),com.codex.blacklight.entity.MilitarySoldier.attributes(com.codex.blacklight.military.MilitaryFaction.MILITARY,true).build());
            event.put(MILITARY_TEAM_LEADER.get(),com.codex.blacklight.entity.MilitarySoldier.attributes(com.codex.blacklight.military.MilitaryFaction.MILITARY,false).build());
            event.put(MILITARY_OFFICER.get(),com.codex.blacklight.entity.MilitarySoldier.attributes(com.codex.blacklight.military.MilitaryFaction.MILITARY,false).build());
            event.put(MILITARY_COMMANDER.get(),com.codex.blacklight.entity.MilitarySoldier.attributes(com.codex.blacklight.military.MilitaryFaction.MILITARY,false).build());
            event.put(BLACKWATCH_TEAM_LEADER.get(),com.codex.blacklight.entity.MilitarySoldier.attributes(com.codex.blacklight.military.MilitaryFaction.BLACKWATCH,false).build());
            event.put(BLACKWATCH_OFFICER.get(),com.codex.blacklight.entity.MilitarySoldier.attributes(com.codex.blacklight.military.MilitaryFaction.BLACKWATCH,false).build());
            event.put(BLACKWATCH_COMMANDER.get(),com.codex.blacklight.entity.MilitarySoldier.attributes(com.codex.blacklight.military.MilitaryFaction.BLACKWATCH,false).build());
            event.put(HIVE_TENDRIL.get(),com.codex.blacklight.entity.HiveTendril.attributes().build());
            event.put(INFECTED_HOST.get(),com.codex.blacklight.entity.BlacklightInfectedHost.attributes().build());
            event.put(GREENE_TENDRIL_POD.get(),net.minecraft.world.entity.Mob.createMobAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH,2).build());
            event.put(GREENE_SPINE_CANNON.get(),net.minecraft.world.entity.Mob.createMobAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH,2).build());
            event.put(GREENE_GROUND_WRIST.get(),net.minecraft.world.entity.Mob.createMobAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH,2).build());
            event.put(COMMON_INFECTED.get(),com.codex.blacklight.entity.BlacklightCommonInfected.attributes().build());
            event.put(SPINE_BEAST.get(), HiveVariant.attributes(34, .26, 6).build());
            event.put(RECLAIMER.get(), HiveVariant.attributes(50, .24, 5).build());
            event.put(LURKER.get(), HiveVariant.attributes(23, .33, 6).build());
            event.put(RELAY_HOST.get(), HiveVariant.attributes(56, .22, 5).build());
            event.put(CHOIR_ARBITER.get(),HiveVariant.attributes(68,.24,5).build());
            event.put(CITY_RESIDENT.get(),com.codex.blacklight.city.CityResident.attributes().build());
            event.put(TRAIL_SEER.get(),HiveVariant.attributes(36,.30,4).build());
            event.put(BLACKLIGHT_STALKER.get(),com.codex.blacklight.entity.BlacklightMutant.attributes(com.codex.blacklight.entity.BlacklightMutant.Kind.STALKER).build());
            event.put(BLACKLIGHT_SPITTER.get(),com.codex.blacklight.entity.BlacklightMutant.attributes(com.codex.blacklight.entity.BlacklightMutant.Kind.SPITTER).build());
            event.put(BLACKLIGHT_BRUTE.get(),com.codex.blacklight.entity.BlacklightMutant.attributes(com.codex.blacklight.entity.BlacklightMutant.Kind.BRUTE).build());
            event.put(BLACKLIGHT_HIVE.get(),com.codex.blacklight.entity.BlacklightHive.attributes().build());
        });
        bus.addListener((net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent event) ->
                {event.put(BLACKLIGHT_HUNTER.get(), com.codex.blacklight.entity.BlacklightHunter.attributes().build());
                event.put(SUPREME_HUNTER.get(),com.codex.blacklight.entity.BlacklightSupremeHunter.attributes().build());});
    }
}
