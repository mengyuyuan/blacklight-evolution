package com.codex.blacklight.registry;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.item.BlacklightSampleItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.RegistryObject;

import net.minecraftforge.registries.DeferredRegister;

public final class ModItems {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(net.minecraftforge.registries.ForgeRegistries.ITEMS, BlacklightNeoMod.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, BlacklightNeoMod.MOD_ID);

    public static final RegistryObject<com.codex.blacklight.item.SurvivalManualItem> SURVIVAL_MANUAL = ITEMS.register("survival_manual",
            () -> new com.codex.blacklight.item.SurvivalManualItem(new Item.Properties().stacksTo(1)));
    public static final RegistryObject<com.codex.blacklight.item.EncounterDossierItem> CONVOY_MANIFEST = ITEMS.register("convoy_manifest",
            () -> new com.codex.blacklight.item.EncounterDossierItem(new Item.Properties().stacksTo(1), "lost_convoy"));
    public static final RegistryObject<com.codex.blacklight.item.EncounterDossierItem> MOTHER_INTEL = ITEMS.register("mother_intel",
            () -> new com.codex.blacklight.item.EncounterDossierItem(new Item.Properties().stacksTo(1), "mother_plaza"));
    public static final RegistryObject<com.codex.blacklight.item.SymbioteCharm> TEMPLE_BUD = ITEMS.register("temple_bud",
            () -> new com.codex.blacklight.item.SymbioteCharm(net.minecraft.world.entity.EquipmentSlot.HEAD));
    public static final RegistryObject<com.codex.blacklight.item.SymbioteCharm> PULSE_HEART = ITEMS.register("pulse_heart",
            () -> new com.codex.blacklight.item.SymbioteCharm(net.minecraft.world.entity.EquipmentSlot.CHEST));
    public static final RegistryObject<com.codex.blacklight.item.SymbioteCharm> SINEW_KNOT = ITEMS.register("sinew_knot",
            () -> new com.codex.blacklight.item.SymbioteCharm(net.minecraft.world.entity.EquipmentSlot.LEGS));
    public static final RegistryObject<com.codex.blacklight.item.SymbioteCharm> SPORE_ANKLET = ITEMS.register("spore_anklet",
            () -> new com.codex.blacklight.item.SymbioteCharm(net.minecraft.world.entity.EquipmentSlot.FEET));
    public static final RegistryObject<Item> WITHER_CORE = ITEMS.register("wither_core",
            () -> new Item(new Item.Properties().rarity(Rarity.EPIC)));
    public static final RegistryObject<Item> EVOLVED_GANGLION = ITEMS.register("evolved_ganglion",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE)));
    public static final RegistryObject<Item> CONTAINMENT_DECODER = ITEMS.register("containment_decoder",
            () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));
    public static final RegistryObject<Item> HEAVY_ARMOR_CORE = ITEMS.register("heavy_armor_core",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE)));
    public static final RegistryObject<Item> BLOODTOX_STARTER = ITEMS.register("bloodtox_starter",
            () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));
    public static final RegistryObject<Item> MOTHER_CORE = ITEMS.register("mother_core",
            () -> new com.codex.blacklight.item.GreeneTissueItem(new Item.Properties().rarity(Rarity.RARE)));
    public static final RegistryObject<Item> GREENE_TISSUE = ITEMS.register("greene_tissue",
            () -> new com.codex.blacklight.item.GreeneTissueItem(new Item.Properties().rarity(Rarity.RARE)));
    public static final RegistryObject<com.codex.blacklight.item.EncounterDossierItem> STATION_RECORD = ITEMS.register("station_record",
            () -> new com.codex.blacklight.item.EncounterDossierItem(new Item.Properties().stacksTo(1), "on_research_station_maps"));
    public static final RegistryObject<Item> BLOODTOX_COMMAND_KEY = ITEMS.register("bloodtox_command_key",
            () -> new Item(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.RARE)));

    public static final RegistryObject<BlacklightSampleItem> BLACKLIGHT_SAMPLE = ITEMS.register("blacklight_sample", () -> new BlacklightSampleItem(new Item.Properties().stacksTo(4).rarity(Rarity.EPIC).fireResistant()));
    public static final RegistryObject<com.codex.blacklight.item.ApexGeneSampleItem> APEX_GENE_SAMPLE = ITEMS.register("apex_gene_sample", () -> new com.codex.blacklight.item.ApexGeneSampleItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()));

    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> HUNTER_SPAWN_EGG = ITEMS.register("blacklight_hunter_spawn_egg", () -> new net.minecraftforge.common.ForgeSpawnEggItem(
                    ModEntities.BLACKLIGHT_HUNTER, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> SUPREME_HUNTER_SPAWN_EGG = ITEMS.register("supreme_hunter_spawn_egg", () -> new net.minecraftforge.common.ForgeSpawnEggItem(
                    ModEntities.SUPREME_HUNTER, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final RegistryObject<com.codex.blacklight.item.HiveTissueItem> LIVING_HIVE_TISSUE=ITEMS.register("living_hive_tissue",()->new com.codex.blacklight.item.HiveTissueItem(new Item.Properties().stacksTo(16).rarity(Rarity.RARE)));
    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> HYDRA_SPAWN_EGG=ITEMS.register("blacklight_hydra_spawn_egg",()->new net.minecraftforge.common.ForgeSpawnEggItem(ModEntities.BLACKLIGHT_HYDRA,0xFFFFFF,0xFFFFFF,new Item.Properties()));
    public static final RegistryObject<BlockItem> TISSUE_ATTACHMENT=ITEMS.register("tissue_attachment",()->new BlockItem(ModBlocks.TISSUE_ATTACHMENT.get(),new Item.Properties()));
    public static final RegistryObject<BlockItem> TERRAIN_INHIBITOR = ITEMS.register("terrain_inhibitor",
            () -> new BlockItem(ModBlocks.TERRAIN_INHIBITOR.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> INHIBITOR_TANK = ITEMS.register("inhibitor_tank",
            () -> new BlockItem(ModBlocks.INHIBITOR_TANK.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> INHIBITOR_CONDUIT = ITEMS.register("inhibitor_conduit",
            () -> new BlockItem(ModBlocks.INHIBITOR_CONDUIT.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> BUILDING_CORE=ITEMS.register("building_infection_core",()->new BlockItem(ModBlocks.BUILDING_CORE.get(),new Item.Properties()));
    public static final RegistryObject<BlockItem> HIVE_FLESH = ITEMS.register("hive_flesh", () -> new BlockItem(ModBlocks.HIVE_FLESH.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> HIVE_CARAPACE = ITEMS.register("hive_carapace", () -> new BlockItem(ModBlocks.HIVE_CARAPACE.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> HIVE_SAC = ITEMS.register("hive_sac", () -> new BlockItem(ModBlocks.HIVE_SAC.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> INFECTED_SOIL = ITEMS.register("infected_soil", () -> new BlockItem(ModBlocks.INFECTED_SOIL.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> INFECTED_STONE = ITEMS.register("infected_stone", () -> new BlockItem(ModBlocks.INFECTED_STONE.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> TISSUE_FIBER = ITEMS.register("tissue_fiber", () -> new BlockItem(ModBlocks.TISSUE_FIBER.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> HIVE_VEIN = ITEMS.register("hive_vein", () -> new BlockItem(ModBlocks.HIVE_VEIN.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> HIVE_MEMBRANE = ITEMS.register("hive_membrane", () -> new BlockItem(ModBlocks.HIVE_MEMBRANE.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> HIVE_BONE = ITEMS.register("hive_bone", () -> new BlockItem(ModBlocks.HIVE_BONE.get(), new Item.Properties()));
    public static final RegistryObject<BlockItem> WEAVE_CORE = ITEMS.register("weave_core",()->new BlockItem(ModBlocks.WEAVE_CORE.get(),new Item.Properties()));
    public static final RegistryObject<BlockItem> WEAVE_ANCHOR = ITEMS.register("weave_anchor",()->new BlockItem(ModBlocks.WEAVE_ANCHOR.get(),new Item.Properties()));
    public static final RegistryObject<BlockItem> WEAVE_CHANNEL = ITEMS.register("weave_channel",()->new BlockItem(ModBlocks.WEAVE_CHANNEL.get(),new Item.Properties()));
    public static final RegistryObject<BlockItem> WEAVE_BED = ITEMS.register("weave_bed",()->new BlockItem(ModBlocks.WEAVE_BED.get(),new Item.Properties()));
    public static final RegistryObject<BlockItem> NUTRIENT_NODE = ITEMS.register("nutrient_node", () -> new BlockItem(ModBlocks.NUTRIENT_NODE.get(), new Item.Properties()));

    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> BLACKWATCH_SOLDIER_SPAWN_EGG=registerItem("blackwatch_soldier_spawn_egg",p->new net.minecraftforge.common.ForgeSpawnEggItem(ModEntities.BLACKWATCH_SOLDIER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> BLACKWATCH_HEAVY_SPAWN_EGG=registerItem("blackwatch_heavy_spawn_egg",p->new net.minecraftforge.common.ForgeSpawnEggItem(ModEntities.BLACKWATCH_HEAVY,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final RegistryObject<Item> MILITARY_CIRCUIT=registerItem("military_circuit",Item::new,new Item.Properties());
    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> MILITARY_SOLDIER_SPAWN_EGG=registerItem("military_soldier_spawn_egg",p->new net.minecraftforge.common.ForgeSpawnEggItem(ModEntities.MILITARY_SOLDIER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> MILITARY_HEAVY_SPAWN_EGG=registerItem("military_heavy_spawn_egg",p->new net.minecraftforge.common.ForgeSpawnEggItem(ModEntities.MILITARY_HEAVY,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final RegistryObject<com.codex.blacklight.item.FieldScannerItem> FIELD_SCANNER=registerItem("field_scanner",com.codex.blacklight.item.FieldScannerItem::new,new Item.Properties().stacksTo(1));

    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> MILITARY_TEAM_LEADER_SPAWN_EGG=registerItem("military_team_leader_spawn_egg",p->new net.minecraftforge.common.ForgeSpawnEggItem(ModEntities.MILITARY_TEAM_LEADER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> MILITARY_OFFICER_SPAWN_EGG=registerItem("military_officer_spawn_egg",p->new net.minecraftforge.common.ForgeSpawnEggItem(ModEntities.MILITARY_OFFICER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> MILITARY_COMMANDER_SPAWN_EGG=registerItem("military_commander_spawn_egg",p->new net.minecraftforge.common.ForgeSpawnEggItem(ModEntities.MILITARY_COMMANDER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> BLACKWATCH_TEAM_LEADER_SPAWN_EGG=registerItem("blackwatch_team_leader_spawn_egg",p->new net.minecraftforge.common.ForgeSpawnEggItem(ModEntities.BLACKWATCH_TEAM_LEADER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> BLACKWATCH_OFFICER_SPAWN_EGG=registerItem("blackwatch_officer_spawn_egg",p->new net.minecraftforge.common.ForgeSpawnEggItem(ModEntities.BLACKWATCH_OFFICER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());
    public static final RegistryObject<net.minecraftforge.common.ForgeSpawnEggItem> BLACKWATCH_COMMANDER_SPAWN_EGG=registerItem("blackwatch_commander_spawn_egg",p->new net.minecraftforge.common.ForgeSpawnEggItem(ModEntities.BLACKWATCH_COMMANDER,0xFFFFFF,0xFFFFFF,p),new Item.Properties());

    public static final RegistryObject<com.codex.blacklight.item.ParasiteSyringeItem> SUPREME_PARASITE_SYRINGE = ITEMS.register("supreme_parasite_syringe",()->new com.codex.blacklight.item.ParasiteSyringeItem(new Item.Properties().stacksTo(4).rarity(Rarity.EPIC)));
    // Legacy registry IDs remain loadable; new crafting and creative access live in the independent mod.
    public static final RegistryObject<com.codex.blacklight.item.PassiveSerumItem> ADAPTATION_SERUM = ITEMS.register("adaptation_serum", () -> new com.codex.blacklight.item.PassiveSerumItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE), 1));
    public static final RegistryObject<com.codex.blacklight.item.PassiveSerumItem> TISSUE_REGENERATION_SERUM = ITEMS.register("tissue_regeneration_serum", () -> new com.codex.blacklight.item.PassiveSerumItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE), 2));

    public static final RegistryObject<CreativeModeTab> TAB = TABS.register(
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
        bus.addListener((net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent event) -> event.enqueueWork(() ->
                net.minecraft.world.level.block.DispenserBlock.registerBehavior(BLACKLIGHT_SAMPLE.get(),
                        new net.minecraft.core.dispenser.AbstractProjectileDispenseBehavior() {
                            @Override protected net.minecraft.world.entity.projectile.Projectile getProjectile(
                                    net.minecraft.world.level.Level level,net.minecraft.core.Position position,net.minecraft.world.item.ItemStack stack) {
                                var vial=new com.codex.blacklight.entity.BlacklightVirusVialEntity(level,position.x(),position.y(),position.z());
                                vial.setItem(stack);
                                return vial;
                            }
                        })));
    }
    private static <T extends Item> RegistryObject<T> registerItem(String id,java.util.function.Function<Item.Properties,T> factory,Item.Properties properties){
        return ITEMS.register(id,()->factory.apply(properties));
    }
}
