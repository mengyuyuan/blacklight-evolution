package com.codex.blacklight.client.renderer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.Vec3;

/** Resolves the positional sound once, keeping the stock event ID, volume, and subtitles. */
public final class ConsumeFoleyPlayback extends SimpleSoundInstance {
    private final ResourceLocation bank;

    private ConsumeFoleyPlayback(SoundEvent event,ResourceLocation bank,Vec3 at,float volume,float pitch){
        super(event,SoundSource.PLAYERS,volume,pitch,SoundInstance.createUnseededRandom(),at.x,at.y,at.z);
        this.bank=bank;
    }

    public static void play(ClientLevel level,SoundEvent event,Vec3 at,Vec3 contact,float volume,float pitch){
        ResourceLocation id=event.getLocation();
        ResourceLocation bank=id;
        if(id.getPath().equals("consume.body_land")){
            String material=surface(level,contact);
            if(!material.isEmpty())bank=ResourceLocation.fromNamespaceAndPath(id.getNamespace(),"consume.body_land_"+material);
        }
        Minecraft.getInstance().getSoundManager().play(new ConsumeFoleyPlayback(event,bank,at,volume,pitch));
    }

    private static String surface(ClientLevel level,Vec3 contact){
        var block=level.getBlockState(BlockPos.containing(contact.x,contact.y-.025,contact.z));
        var type=block.getSoundType();
        if(type==SoundType.METAL||type==SoundType.ANVIL||type==SoundType.CHAIN||type==SoundType.COPPER
                ||type==SoundType.NETHERITE_BLOCK||type==SoundType.LANTERN)return "metal";
        if(block.is(BlockTags.PLANKS)||block.is(BlockTags.LOGS)||type==SoundType.WOOD||type==SoundType.BAMBOO_WOOD
                ||type==SoundType.NETHER_WOOD||type==SoundType.CHERRY_WOOD||type==SoundType.SCAFFOLDING)return "wood";
        if(block.is(BlockTags.DIRT)||type==SoundType.GRASS||type==SoundType.GRAVEL||type==SoundType.SAND
                ||type==SoundType.SNOW||type==SoundType.WOOL||type==SoundType.MUD||type==SoundType.MOSS)return "soil";
        if(type==SoundType.STONE||type==SoundType.DEEPSLATE||type==SoundType.DEEPSLATE_BRICKS
                ||type==SoundType.DEEPSLATE_TILES||type==SoundType.TUFF||type==SoundType.BASALT
                ||type==SoundType.NETHER_BRICKS||type==SoundType.CALCITE)return "stone";
        return "";
    }

    @Override public WeighedSoundEvents resolve(SoundManager manager){
        // One roll per audible contact. The event mixin rotates plain takes and
        // leaves custom weights, streams and aliases entirely to the resource pack.
        if(!bank.equals(getLocation())){
            var event=manager.getSoundEvent(getLocation());
            var material=manager.getSoundEvent(bank);
            if(event!=null && material!=null && material.getWeight()>0){
                sound=material.getSound(random);
                return event;
            }
        }
        return super.resolve(manager);
    }
}
