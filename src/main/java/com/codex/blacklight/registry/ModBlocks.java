package com.codex.blacklight.registry;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.bus.api.IEventBus;

/** Physical infection terrain and Hive tissue; nutrient nodes can be severed by mining. */
public final class ModBlocks {
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks("blacklight");
    public static final DeferredBlock<Block> BUILDING_BIOMASS=BLOCKS.register("building_biomass",()->new com.codex.blacklight.world.BuildingBiomassBlock(BlockBehaviour.Properties.of().strength(3F,6F).sound(SoundType.SLIME_BLOCK).noOcclusion().noLootTable()));
    public static final DeferredBlock<Block> BUILDING_CORE=BLOCKS.register("building_infection_core",()->new com.codex.blacklight.world.BuildingInfectionCoreBlock(BlockBehaviour.Properties.of().strength(5,8).sound(SoundType.SLIME_BLOCK).noOcclusion()));
    public static final DeferredBlock<Block> CONVOY_RAIL = BLOCKS.register("convoy_rail", () ->
            new com.codex.blacklight.world.ConvoyRail(BlockBehaviour.Properties.of().strength(-1F,3600000F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK).noOcclusion().sound(SoundType.METAL).noLootTable()));
    public static final DeferredBlock<Block> TERRAIN_INHIBITOR = BLOCKS.register("terrain_inhibitor", () ->
            new com.codex.blacklight.world.TerrainInhibitorBlock(BlockBehaviour.Properties.of().strength(4F, 12F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)
                    .sound(SoundType.METAL).requiresCorrectToolForDrops().noOcclusion()
                    .lightLevel(s -> s.getValue(com.codex.blacklight.world.TerrainInhibitorBlock.ACTIVE) ? 12 : 7)));
    public static final DeferredBlock<Block> INHIBITOR_TANK = BLOCKS.register("inhibitor_tank", () ->
            new com.codex.blacklight.world.InhibitorTankBlock(BlockBehaviour.Properties.of().strength(3F, 8F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)
                    .sound(SoundType.METAL).requiresCorrectToolForDrops().noOcclusion()
                    .lightLevel(com.codex.blacklight.world.InhibitorTankBlock::light)));
    public static final DeferredBlock<Block> INHIBITOR_CONDUIT = BLOCKS.register("inhibitor_conduit", () ->
            new com.codex.blacklight.world.InhibitorConduitBlock(BlockBehaviour.Properties.of().strength(2F, 6F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)
                    .sound(SoundType.METAL).requiresCorrectToolForDrops().noOcclusion()));
    public static final DeferredBlock<Block> FIELD_POST = BLOCKS.register("field_post", () ->
            new com.codex.blacklight.world.FieldPostBlock(BlockBehaviour.Properties.of().strength(4F, 8F).sound(SoundType.METAL)));
    public static final DeferredBlock<Block> ENCOUNTER_CONSOLE = BLOCKS.register("encounter_console", () ->
            new com.codex.blacklight.world.BossSiteBlock(BlockBehaviour.Properties.of().strength(-1F, 3600000F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK).sound(SoundType.METAL).noLootTable()));
    public static final DeferredBlock<Block> HIVE_FLESH=BLOCKS.register("hive_flesh",()->new com.codex.blacklight.world.TissueSourceBlock(BlockBehaviour.Properties.of().strength(3,6).sound(SoundType.SLIME_BLOCK)));
    public static final DeferredBlock<Block> HIVE_CARAPACE=BLOCKS.registerSimpleBlock("hive_carapace",BlockBehaviour.Properties.of().strength(5,12).sound(SoundType.NETHER_WOOD));
    public static final DeferredBlock<Block> HIVE_SAC=BLOCKS.registerSimpleBlock("hive_sac",BlockBehaviour.Properties.of().strength(2,4).sound(SoundType.SLIME_BLOCK).lightLevel(s->5));
    public static final DeferredBlock<Block> INFECTED_SOIL=BLOCKS.register("infected_soil",()->new com.codex.blacklight.world.TissueSourceBlock(BlockBehaviour.Properties.of().strength(.8F,1).sound(SoundType.ROOTED_DIRT)));
    public static final DeferredBlock<Block> INFECTED_STONE=BLOCKS.register("infected_stone",()->new com.codex.blacklight.world.TissueSourceBlock(BlockBehaviour.Properties.of().strength(2,6).sound(SoundType.DEEPSLATE).requiresCorrectToolForDrops()));
    public static final DeferredBlock<Block> TISSUE_FIBER=BLOCKS.register("tissue_fiber",()->new com.codex.blacklight.world.TissueSourceBlock(BlockBehaviour.Properties.of().strength(1.5F,3).sound(SoundType.NETHER_WART)));
    public static final DeferredBlock<Block> HIVE_VEIN=BLOCKS.register("hive_vein",()->new com.codex.blacklight.world.TissueSourceBlock(BlockBehaviour.Properties.of().strength(1.8F,3).sound(SoundType.SLIME_BLOCK)));
    public static final DeferredBlock<Block> HIVE_MEMBRANE=BLOCKS.registerSimpleBlock("hive_membrane",BlockBehaviour.Properties.of().strength(.7F,1.5F).sound(SoundType.SLIME_BLOCK));
    public static final DeferredBlock<Block> HIVE_BONE=BLOCKS.registerSimpleBlock("hive_bone",BlockBehaviour.Properties.of().strength(3.5F,8).sound(SoundType.BONE_BLOCK).requiresCorrectToolForDrops());
    // Breaking/removing this block immediately interrupts the structure's physical feed line.
    public static final DeferredBlock<Block> NUTRIENT_NODE=BLOCKS.registerSimpleBlock("nutrient_node",BlockBehaviour.Properties.of().strength(2.5F,5).sound(SoundType.SCULK).lightLevel(s->4));
    public static final DeferredBlock<Block> TISSUE_ATTACHMENT=BLOCKS.register("tissue_attachment",()->new com.codex.blacklight.world.TissueAttachmentBlock(BlockBehaviour.Properties.of().strength(.6F).sound(SoundType.SLIME_BLOCK).noCollission().noOcclusion().randomTicks()));
    public static final DeferredBlock<Block> WEAVE_CORE = weave("weave_core",7);
    public static final DeferredBlock<Block> WEAVE_ANCHOR = weave("weave_anchor",1);
    public static final DeferredBlock<Block> WEAVE_CHANNEL = weave("weave_channel",3);
    public static final DeferredBlock<Block> WEAVE_BED = weave("weave_bed",2);
    private static DeferredBlock<Block> weave(String name,int glow){
        return BLOCKS.register(name,()->new com.codex.blacklight.world.WeaveBlock(BlockBehaviour.Properties.of().strength(3.5F,7F)
                .sound(SoundType.NETHER_WOOD).dynamicShape().noOcclusion().lightLevel(s->glow).pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    }
    public static void register(IEventBus bus){BLOCKS.register(bus);}
}
