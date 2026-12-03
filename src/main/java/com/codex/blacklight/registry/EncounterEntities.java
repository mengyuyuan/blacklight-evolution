package com.codex.blacklight.registry;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.world.GreeneHost;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.*;
import java.util.*;

/** Separate registration keeps existing entity/save IDs unchanged. */
public final class EncounterEntities {
    private static final DeferredRegister<EntityType<?>> ENTITIES=DeferredRegister.create(Registries.ENTITY_TYPE,"blacklight");
    private static final DeferredRegister<Item> ITEMS=DeferredRegister.create(Registries.ITEM,"blacklight");
    private static final DeferredRegister<CreativeModeTab> TABS=DeferredRegister.create(Registries.CREATIVE_MODE_TAB,"blacklight");
    public static final Map<EncounterKind,DeferredHolder<EntityType<?>,EntityType<EncounterMob>>> CREATURES=new EnumMap<>(EncounterKind.class);
    public static final List<DeferredHolder<Item,Item>> EGGS=new ArrayList<>();
    static {for(var kind:EncounterKind.values()){
        if(kind==EncounterKind.BRAWLER)continue; // Legacy ID below resolves to the original hunter.
        var type=ENTITIES.register(kind.id,()->EntityType.Builder.<EncounterMob>of((t,l)->new EncounterMob(t,l,kind),MobCategory.MONSTER).sized(kind.width,kind.height).clientTrackingRange(16).updateInterval(1).build(kind.id));
        CREATURES.put(kind,type);
        var egg=ITEMS.register(kind.id+"_spawn_egg",()->kind.enabled()?new net.neoforged.neoforge.common.DeferredSpawnEggItem(type,0xFFFFFF,0xFFFFFF,new Item.Properties()):new Item(new Item.Properties()));
        if(kind.enabled())EGGS.add(egg);
    }}
    /** Keep saved entities, spawners and command IDs readable; the instance uses the canonical type. */
    public static final DeferredHolder<EntityType<?>,EntityType<BlacklightHunter>> LEGACY_BRAWLER=ENTITIES.register("brawler",()->EntityType.Builder.<BlacklightHunter>of((t,l)->new BlacklightHunter(ModEntities.BLACKLIGHT_HUNTER.get(),l),MobCategory.MONSTER).sized(1.05F,2.35F).clientTrackingRange(10).updateInterval(1).build("brawler"));
    // Use the legacy type here so the spawn-egg lookup for blacklight_hunter retains its original egg.
    public static final DeferredHolder<Item,Item> LEGACY_BRAWLER_EGG=legacyEgg("brawler",LEGACY_BRAWLER,0x381e22,0x9c7161);
    public static final DeferredHolder<EntityType<?>,EntityType<MilitaryUav>> UAV=ENTITIES.register("recon_uav",()->EntityType.Builder.<MilitaryUav>of(MilitaryUav::new,MobCategory.MONSTER).sized(1.95F,1.76F).clientTrackingRange(14).updateInterval(1).build("recon_uav"));
    public static final DeferredHolder<EntityType<?>,EntityType<MilitaryAttackUav>> STRIKE_UAV=ENTITIES.register("strike_uav",()->EntityType.Builder.<MilitaryAttackUav>of((t,l)->new MilitaryAttackUav(t,l,MilitaryAttackUav.Mode.STRIKE_UCAV),MobCategory.MONSTER).sized(2.6F,1.15F).clientTrackingRange(16).updateInterval(1).build("strike_uav"));
    public static final DeferredHolder<EntityType<?>,EntityType<MilitaryAttackUav>> LOITER_UAV=ENTITIES.register("loiter_uav",()->EntityType.Builder.<MilitaryAttackUav>of((t,l)->new MilitaryAttackUav(t,l,MilitaryAttackUav.Mode.LOITER_MUNITION),MobCategory.MONSTER).sized(1.45F,0.75F).clientTrackingRange(16).updateInterval(1).build("loiter_uav"));
    public static final DeferredHolder<EntityType<?>,EntityType<EncounterProjectile>> PROJECTILE=ENTITIES.register("encounter_projectile",()->EntityType.Builder.<EncounterProjectile>of(EncounterProjectile::new,MobCategory.MISC).sized(.3F,.3F).clientTrackingRange(12).updateInterval(1).build("encounter_projectile"));
    public static final DeferredHolder<EntityType<?>,EntityType<GreeneSpider>> GREENE_SPIDER = ENTITIES.register("greene_spider",
            () -> EntityType.Builder.<GreeneSpider>of(GreeneSpider::new, MobCategory.MISC)
                    .sized(1.0F, 2.0F).clientTrackingRange(16).build("greene_spider"));
    public static final DeferredHolder<EntityType<?>,EntityType<GreeneGoddess>> GREENE_GODDESS = ENTITIES.register("greene_goddess",
            () -> EntityType.Builder.<GreeneGoddess>of(GreeneGoddess::new, MobCategory.MISC)
                    .sized(0.5F, 1.0F).clientTrackingRange(16).build("greene_goddess"));
    public static final DeferredHolder<EntityType<?>,EntityType<GreeneHost>> GREENE_HOST=ENTITIES.register("greene_host",()->EntityType.Builder.<GreeneHost>of(GreeneHost::new,MobCategory.CREATURE).sized(.6F,1.82F).clientTrackingRange(14).build("greene_host"));
    public static final DeferredHolder<EntityType<?>,EntityType<GreeneProjectile>> GREENE_PROJECTILE=ENTITIES.register("greene_projectile",()->EntityType.Builder.<GreeneProjectile>of(GreeneProjectile::new,MobCategory.MISC).sized(.3F,.3F).clientTrackingRange(12).updateInterval(1).build("greene_projectile"));
    public static final DeferredHolder<EntityType<?>,EntityType<com.codex.blacklight.combat.PlayerGazeField>> PLAYER_GAZE_FIELD=ENTITIES.register("player_gaze_field",()->EntityType.Builder.<com.codex.blacklight.combat.PlayerGazeField>of(com.codex.blacklight.combat.PlayerGazeField::new,MobCategory.MISC).sized(.3F,.3F).clientTrackingRange(12).updateInterval(1).noSave().noSummon().build("player_gaze_field"));
    public static final DeferredHolder<EntityType<?>,EntityType<GoddessCommandProjectile>> GODDESS_COMMAND_PROJECTILE=ENTITIES.register("goddess_command_projectile",()->EntityType.Builder.<GoddessCommandProjectile>of(GoddessCommandProjectile::new,MobCategory.MISC).sized(1.0F,1.0F).clientTrackingRange(12).updateInterval(1).build("goddess_command_projectile"));
    public static final DeferredHolder<EntityType<?>,EntityType<GreeneSegmentCorpse>> GREENE_SEGMENT_CORPSE=ENTITIES.register("greene_segment_corpse",()->EntityType.Builder.<GreeneSegmentCorpse>of(GreeneSegmentCorpse::new,MobCategory.MISC).sized(.1F,.1F).clientTrackingRange(16).updateInterval(1).build("greene_segment_corpse"));
    public static final DeferredHolder<Item,Item> UAV_EGG=ITEMS.register("recon_uav_spawn_egg",()->new net.neoforged.neoforge.common.DeferredSpawnEggItem(UAV,0xFFFFFF,0xFFFFFF,new Item.Properties()));
    public static final DeferredHolder<Item,Item> STRIKE_UAV_EGG=ITEMS.register("strike_uav_spawn_egg",()->new net.neoforged.neoforge.common.DeferredSpawnEggItem(STRIKE_UAV,0x495b5c,0xe5a43b,new Item.Properties()));
    public static final DeferredHolder<Item,Item> LOITER_UAV_EGG=ITEMS.register("loiter_uav_spawn_egg",()->new net.neoforged.neoforge.common.DeferredSpawnEggItem(LOITER_UAV,0x21282d,0xd6322c,new Item.Properties()));
    public static final DeferredHolder<Item,Item> COMMON_EGG=legacyEgg("common_infected",ModEntities.COMMON_INFECTED,0xFFFFFF,0xFFFFFF);
    public static final DeferredHolder<Item,Item> HOST_EGG=legacyEgg("infected_host",ModEntities.INFECTED_HOST,0xFFFFFF,0xFFFFFF);
    public static final DeferredHolder<Item,Item> STALKER_EGG=legacyEgg("blacklight_stalker",ModEntities.BLACKLIGHT_STALKER,0xFFFFFF,0xFFFFFF);
    static {
        legacyEgg("spine_beast", ModEntities.SPINE_BEAST, 0x34232c, 0xddb298);
        legacyEgg("reclaimer", ModEntities.RECLAIMER, 0x483031, 0xad554b);
        legacyEgg("lurker", ModEntities.LURKER, 0x293035, 0x8a6163);
        legacyEgg("relay_host", ModEntities.RELAY_HOST, 0x31242d, 0xd4484b);
        legacyEgg("choir_arbiter",ModEntities.CHOIR_ARBITER,0x463339,0xdacaab);
        legacyEgg("trail_seer",ModEntities.TRAIL_SEER,0x33484a,0x90c7b9);
        legacyEgg("city_resident",ModEntities.CITY_RESIDENT,0x537e81,0xedcfaa);
    }
    public static final DeferredHolder<Item,Item> SPITTER_EGG=legacyEgg("blacklight_spitter",ModEntities.BLACKLIGHT_SPITTER,0xFFFFFF,0xFFFFFF);
    public static final DeferredHolder<Item,Item> BRUTE_EGG=legacyEgg("blacklight_brute",ModEntities.BLACKLIGHT_BRUTE,0xFFFFFF,0xFFFFFF);
    public static final DeferredHolder<Item,Item> HIVE_EGG=legacyEgg("blacklight_hive",ModEntities.BLACKLIGHT_HIVE,0xFFFFFF,0xFFFFFF);
    public static final DeferredHolder<Item,Item> GREENE_SPIDER_EGG=ITEMS.register("greene_spider_spawn_egg",()->new com.codex.blacklight.item.GreenePhaseSpawnEggItem(false,0xFFFFFF,0xFFFFFF,new Item.Properties()));
    public static final DeferredHolder<Item,Item> GREENE_GODDESS_EGG=ITEMS.register("greene_goddess_spawn_egg",()->new com.codex.blacklight.item.GreenePhaseSpawnEggItem(true,0xFFFFFF,0xFFFFFF,new Item.Properties()));
    private static DeferredHolder<Item,Item> legacyEgg(String id,java.util.function.Supplier<? extends EntityType<? extends Mob>> type,int shell,int spots){
        return ITEMS.register(id+"_spawn_egg",()->new net.neoforged.neoforge.common.DeferredSpawnEggItem(type,shell,spots,new Item.Properties()));
    }
    /** Enumerate after registration so old, new and future Blacklight spawn eggs share one tab. */
    public static List<Item> allSpawnEggs(){
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.stream()
            .filter(item->item instanceof SpawnEggItem&&net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("blacklight"))
            .filter(item->item!=LEGACY_BRAWLER_EGG.get())
            .sorted(Comparator.comparing(item->net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).getPath())).toList();
    }
    private static final DeferredHolder<CreativeModeTab,CreativeModeTab> TAB=TABS.register("encounters",()->CreativeModeTab.builder().title(net.minecraft.network.chat.Component.translatable("itemGroup.blacklight.encounters")).icon(()->new ItemStack(EGGS.get(0).get())).displayItems((p,o)->allSpawnEggs().forEach(o::accept)).build());
    public static void register(IEventBus bus){ENTITIES.register(bus);ITEMS.register(bus);TABS.register(bus);bus.addListener((net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent event)->{
        CREATURES.forEach((kind,type)->event.put(type.get(),EncounterMob.attributes(kind).build()));event.put(UAV.get(),MilitaryUav.attributes().build());
        event.put(STRIKE_UAV.get(),MilitaryAttackUav.attributes(MilitaryAttackUav.Mode.STRIKE_UCAV).build());
        event.put(LOITER_UAV.get(),MilitaryAttackUav.attributes(MilitaryAttackUav.Mode.LOITER_MUNITION).build());
        event.put(GREENE_HOST.get(),Mob.createMobAttributes().build());
        event.put(LEGACY_BRAWLER.get(),BlacklightHunter.attributes().build());
    });bus.addListener((net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event)->event.enqueueWork(()->{
        var dispense=com.codex.blacklight.item.GreenePhaseSpawnEggItem.dispenseBehavior();
        net.minecraft.world.level.block.DispenserBlock.registerBehavior(GREENE_SPIDER_EGG.get(),dispense);
        net.minecraft.world.level.block.DispenserBlock.registerBehavior(GREENE_GODDESS_EGG.get(),dispense);
    }));}
    private EncounterEntities(){}
}
