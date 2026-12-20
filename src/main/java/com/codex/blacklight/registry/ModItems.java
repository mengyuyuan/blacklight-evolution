package com.codex.blacklight.registry;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.item.BlacklightSampleItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(BlacklightNeoMod.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, BlacklightNeoMod.MOD_ID);

    public static final DeferredItem<com.codex.blacklight.item.SurvivalManualItem> SURVIVAL_MANUAL = ITEMS.register("survival_manual",
            () -> new com.codex.blacklight.item.SurvivalManualItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<com.codex.blacklight.item.EncounterDossierItem> CONVOY_MANIFEST = ITEMS.register("convoy_manifest",
            () -> new com.codex.blacklight.item.EncounterDossierItem(new Item.Properties().stacksTo(1), "lost_convoy"));
    public static final DeferredItem<com.codex.blacklight.item.EncounterDossierItem> MOTHER_INTEL = ITEMS.register("mother_intel",
            () -> new com.codex.blacklight.item.EncounterDossierItem(new Item.Properties().stacksTo(1), "mother_plaza"));
    public static final DeferredItem<com.codex.blacklight.item.SymbioteCharm> TEMPLE_BUD = ITEMS.register("temple_bud",
            () -> new com.codex.blacklight.item.SymbioteCharm(net.minecraft.world.entity.EquipmentSlot.HEAD));
    public static final DeferredItem<com.codex.blacklight.item.SymbioteCharm> PULSE_HEART = ITEMS.register("pulse_heart",
            () -> new com.codex.blacklight.item.SymbioteCharm(net.minecraft.world.entity.EquipmentSlot.CHEST));
    public static final DeferredItem<com.codex.blacklight.item.SymbioteCharm> SINEW_KNOT = ITEMS.register("sinew_knot",
            () -> new com.codex.blacklight.item.SymbioteCharm(net.minecraft.world.entity.EquipmentSlot.LEGS));
    public static final DeferredItem<com.codex.blacklight.item.SymbioteCharm> SPORE_ANKLET = ITEMS.register("spore_anklet",
            () -> new com.codex.blacklight.item.SymbioteCharm(net.minecraft.world.entity.EquipmentSlot.FEET));
    public static final DeferredItem<Item> WITHER_CORE = ITEMS.register("wither_core",
            () -> new Item(new Item.Properties().rarity(Rarity.EPIC)));
    public static final DeferredItem<Item> EVOLVED_GANGLION = ITEMS.register("evolved_ganglion",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE)));
    public static final DeferredItem<Item> CONTAINMENT_DECODER = ITEMS.register("containment_decoder",
            () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));
    public static final DeferredItem<Item> HEAVY_ARMOR_CORE = ITEMS.register("heavy_armor_core",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE)));
    public static final DeferredItem<Item> BLOODTOX_STARTER = ITEMS.register("bloodtox_starter",
            () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));
    public static final DeferredItem<Item> MOTHER_CORE = ITEMS.register("mother_core",
            () -> new com.codex.blacklight.item.GreeneTissueItem(new Item.Properties().rarity(Rarity.RARE)));
    public static final DeferredItem<Item> GREENE_TISSUE = ITEMS.register("greene_tissue",
            () -> new com.codex.blacklight.item.GreeneTissueItem(new Item.Properties().rarity(Rarity.RARE)));
    public static final DeferredItem<com.codex.blacklight.item.EncounterDossierItem> STATION_RECORD = ITEMS.register("station_record",
            () -> new com.codex.blacklight.item.EncounterDossierItem(new Item.Properties().stacksTo(1), "on_research_station_maps"));
    public static final DeferredItem<Item> BLOODTOX_COMMAND_KEY = ITEMS.register("bloodtox_command_key",
            () -> new Item(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.RARE)));

    public static final DeferredItem<BlacklightSampleItem> BLACKLIGHT_SAMPLE = ITEMS.registerItem(
            "blacklight_sample", BlacklightSampleItem::new,
            new Item.Properties().stacksTo(4).rarity(Rarity.EPIC).fireResistant());
    public static final DeferredItem<com.codex.blacklight.item.ApexGeneSampleItem> APEX_GENE_SAMPLE = ITEMS.registerItem(
            "apex_gene_sample", com.codex.blacklight.item.ApexGeneSampleItem::new,
            new Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant());

    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> HUNTER_SPAWN_EGG = ITEMS.registerItem(
            "blacklight_hunter_spawn_egg", props -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(
                    ModEntities.BLACKLIGHT_HUNTER, 0xFFFFFF, 0xFFFFFF, props), new Item.Properties());

    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> SUPREME_HUNTER_SPAWN_EGG = ITEMS.registerItem(
            "supreme_hunter_spawn_egg", props -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(
                    ModEntities.SUPREME_HUNTER, 0xFFFFFF, 0xFFFFFF, props), new Item.Properties());

    public static final DeferredItem<com.codex.blacklight.item.HiveTissueItem> LIVING_HIVE_TISSUE = ITEMS.registerItem("living_hive_tissue",com.codex.blacklight.item.HiveTissueItem::new,new Item.Properties().stacksTo(16).rarity(Rarity.RARE));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> HYDRA_SPAWN_EGG = ITEMS.registerItem("blacklight_hydra_spawn_egg",p->new net.neoforged.neoforge.common.DeferredSpawnEggItem(ModEntities.BLACKLIGHT_HYDRA,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final DeferredItem<BlockItem> TISSUE_ATTACHMENT = ITEMS.registerSimpleBlockItem(ModBlocks.TISSUE_ATTACHMENT);
    public static final DeferredItem<BlockItem> TERRAIN_INHIBITOR = ITEMS.registerSimpleBlockItem(ModBlocks.TERRAIN_INHIBITOR);
    public static final DeferredItem<BlockItem> INHIBITOR_TANK = ITEMS.registerSimpleBlockItem(ModBlocks.INHIBITOR_TANK);
    public static final DeferredItem<BlockItem> INHIBITOR_CONDUIT = ITEMS.registerSimpleBlockItem(ModBlocks.INHIBITOR_CONDUIT);
    public static final DeferredItem<BlockItem> BUILDING_CORE = ITEMS.registerSimpleBlockItem(ModBlocks.BUILDING_CORE);
    public static final DeferredItem<BlockItem> HIVE_FLESH = ITEMS.registerSimpleBlockItem(ModBlocks.HIVE_FLESH);
    public static final DeferredItem<BlockItem> HIVE_CARAPACE = ITEMS.registerSimpleBlockItem(ModBlocks.HIVE_CARAPACE);
    public static final DeferredItem<BlockItem> HIVE_SAC = ITEMS.registerSimpleBlockItem(ModBlocks.HIVE_SAC);
    public static final DeferredItem<BlockItem> INFECTED_SOIL = ITEMS.registerSimpleBlockItem(ModBlocks.INFECTED_SOIL);
    public static final DeferredItem<BlockItem> INFECTED_STONE = ITEMS.registerSimpleBlockItem(ModBlocks.INFECTED_STONE);
    public static final DeferredItem<BlockItem> TISSUE_FIBER = ITEMS.registerSimpleBlockItem(ModBlocks.TISSUE_FIBER);
    public static final DeferredItem<BlockItem> HIVE_VEIN = ITEMS.registerSimpleBlockItem(ModBlocks.HIVE_VEIN);
    public static final DeferredItem<BlockItem> HIVE_MEMBRANE = ITEMS.registerSimpleBlockItem(ModBlocks.HIVE_MEMBRANE);
    public static final DeferredItem<BlockItem> HIVE_BONE = ITEMS.registerSimpleBlockItem(ModBlocks.HIVE_BONE);
    public static final DeferredItem<BlockItem> WEAVE_CORE = ITEMS.registerSimpleBlockItem(ModBlocks.WEAVE_CORE);
    public static final DeferredItem<BlockItem> WEAVE_ANCHOR = ITEMS.registerSimpleBlockItem(ModBlocks.WEAVE_ANCHOR);
    public static final DeferredItem<BlockItem> WEAVE_CHANNEL = ITEMS.registerSimpleBlockItem(ModBlocks.WEAVE_CHANNEL);
    public static final DeferredItem<BlockItem> WEAVE_BED = ITEMS.registerSimpleBlockItem(ModBlocks.WEAVE_BED);
    public static final DeferredItem<BlockItem> NUTRIENT_NODE = ITEMS.registerSimpleBlockItem(ModBlocks.NUTRIENT_NODE);

    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> BLACKWATCH_SOLDIER_SPAWN_EGG=ITEMS.registerItem("blackwatch_soldier_spawn_egg",p->new net.neoforged.neoforge.common.DeferredSpawnEggItem(ModEntities.BLACKWATCH_SOLDIER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> BLACKWATCH_HEAVY_SPAWN_EGG=ITEMS.registerItem("blackwatch_heavy_spawn_egg",p->new net.neoforged.neoforge.common.DeferredSpawnEggItem(ModEntities.BLACKWATCH_HEAVY,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final DeferredItem<Item> MILITARY_CIRCUIT=ITEMS.registerItem("military_circuit",Item::new,new Item.Properties());
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> MILITARY_SOLDIER_SPAWN_EGG=ITEMS.registerItem("military_soldier_spawn_egg",p->new net.neoforged.neoforge.common.DeferredSpawnEggItem(ModEntities.MILITARY_SOLDIER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> MILITARY_HEAVY_SPAWN_EGG=ITEMS.registerItem("military_heavy_spawn_egg",p->new net.neoforged.neoforge.common.DeferredSpawnEggItem(ModEntities.MILITARY_HEAVY,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final DeferredItem<com.codex.blacklight.item.FieldScannerItem> FIELD_SCANNER=ITEMS.registerItem("field_scanner",com.codex.blacklight.item.FieldScannerItem::new,new Item.Properties().stacksTo(1));

    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> MILITARY_TEAM_LEADER_SPAWN_EGG=ITEMS.registerItem("military_team_leader_spawn_egg",p->new net.neoforged.neoforge.common.DeferredSpawnEggItem(ModEntities.MILITARY_TEAM_LEADER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> MILITARY_OFFICER_SPAWN_EGG=ITEMS.registerItem("military_officer_spawn_egg",p->new net.neoforged.neoforge.common.DeferredSpawnEggItem(ModEntities.MILITARY_OFFICER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> MILITARY_COMMANDER_SPAWN_EGG=ITEMS.registerItem("military_commander_spawn_egg",p->new net.neoforged.neoforge.common.DeferredSpawnEggItem(ModEntities.MILITARY_COMMANDER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> BLACKWATCH_TEAM_LEADER_SPAWN_EGG=ITEMS.registerItem("blackwatch_team_leader_spawn_egg",p->new net.neoforged.neoforge.common.DeferredSpawnEggItem(ModEntities.BLACKWATCH_TEAM_LEADER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> BLACKWATCH_OFFICER_SPAWN_EGG=ITEMS.registerItem("blackwatch_officer_spawn_egg",p->new net.neoforged.neoforge.common.DeferredSpawnEggItem(ModEntities.BLACKWATCH_OFFICER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> BLACKWATCH_COMMANDER_SPAWN_EGG=ITEMS.registerItem("blackwatch_commander_spawn_egg",p->new net.neoforged.neoforge.common.DeferredSpawnEggItem(ModEntities.BLACKWATCH_COMMANDER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());

    public static final DeferredItem<com.codex.blacklight.item.ParasiteSyringeItem> SUPREME_PARASITE_SYRINGE = ITEMS.registerItem("supreme_parasite_syringe",com.codex.blacklight.item.ParasiteSyringeItem::new,new Item.Properties().stacksTo(4).rarity(Rarity.EPIC));
    // Legacy registry IDs remain loadable; new crafting and creative access live in the independent mod.
    public static final DeferredItem<com.codex.blacklight.item.PassiveSerumItem> ADAPTATION_SERUM = ITEMS.registerItem("adaptation_serum", props -> new com.codex.blacklight.item.PassiveSerumItem(props, 1), new Item.Properties().stacksTo(1).rarity(Rarity.RARE));
    public static final DeferredItem<com.codex.blacklight.item.PassiveSerumItem> TISSUE_REGENERATION_SERUM = ITEMS.registerItem("tissue_regeneration_serum", props -> new com.codex.blacklight.item.PassiveSerumItem(props, 2), new Item.Properties().stacksTo(1).rarity(Rarity.RARE));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register(
            "blacklight", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.blacklight"))
                    .icon(() -> BLACKLIGHT_SAMPLE.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        // Spawn eggs have a single home in EncounterEntities' creatures and bosses tab.
                        output.accept(BLACKLIGHT_SAMPLE.get()); output.accept(APEX_GENE_SAMPLE.get()); output.accept(SUPREME_PARASITE_SYRINGE.get());
                        output.accept(MILITARY_CIRCUIT.get()); output.accept(FIELD_SCANNER.get());
                        output.accept(TERRAIN_INHIBITOR.get());
                        output.accept(INHIBITOR_TANK.get());
                        output.accept(INHIBITOR_CONDUIT.get());
                        output.accept(LIVING_HIVE_TISSUE.get());
                        output.accept(TEMPLE_BUD.get());
                        output.accept(PULSE_HEART.get());
                        output.accept(SINEW_KNOT.get());
                        output.accept(SPORE_ANKLET.get());
                        output.accept(STATION_RECORD.get());
                        output.accept(EVOLVED_GANGLION.get());
                        output.accept(WITHER_CORE.get());
                        output.accept(CONTAINMENT_DECODER.get());
                        output.accept(HEAVY_ARMOR_CORE.get());
                        output.accept(BLOODTOX_STARTER.get());
                        output.accept(GREENE_TISSUE.get());
                        output.accept(SURVIVAL_MANUAL.get()); output.accept(CONVOY_MANIFEST.get()); output.accept(MOTHER_INTEL.get());
                        output.accept(INFECTED_SOIL.get()); output.accept(INFECTED_STONE.get());
                        output.accept(TISSUE_ATTACHMENT.get()); output.accept(TISSUE_FIBER.get()); output.accept(HIVE_FLESH.get());
                        output.accept(BUILDING_CORE.get());
                        output.accept(WEAVE_CORE.get()); output.accept(WEAVE_ANCHOR.get()); output.accept(WEAVE_CHANNEL.get()); output.accept(WEAVE_BED.get());
                        output.accept(HIVE_CARAPACE.get()); output.accept(HIVE_VEIN.get());
                        output.accept(HIVE_MEMBRANE.get()); output.accept(HIVE_BONE.get());
                        output.accept(HIVE_SAC.get()); output.accept(NUTRIENT_NODE.get());
                    })
                    .build());



    private ModItems() {
    }

    public static void register(IEventBus bus) {
        com.codex.blacklight.firearms.FirearmsRegistry.register(bus);
        ITEMS.register(bus);
        TABS.register(bus);
    }
}
