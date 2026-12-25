package com.codex.blacklight.world;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.BitSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Forge's legacy level-wide list stays readable and immutable. New rolls dirty at most
 * one 8 KiB region (256 by 256 chunks), independently of the construction journal. */
final class LairRolls {
    private final Long2ObjectOpenHashMap<Region> regions=new Long2ObjectOpenHashMap<>();
    private long[] original=new long[0];
    private LongOpenHashSet legacy=new LongOpenHashSet();

    void readLegacy(CompoundTag tag){
        original=tag.getLongArray("Rolled");
        legacy=new LongOpenHashSet(original);
    }

    void keepLegacy(CompoundTag tag){
        if(original.length!=0)tag.putLongArray("Rolled",original);
    }

    boolean seen(ServerLevel level,long chunk){
        return legacy.contains(chunk) || region(level,chunk).has(chunk);
    }

    boolean mark(ServerLevel level,long chunk){
        return !legacy.contains(chunk) && region(level,chunk).mark(chunk);
    }

    static long regionKey(long chunk){
        int x=(int)chunk>>8,z=(int)(chunk>>>32)>>8;
        return (x&0xffffffffL) | ((long)z<<32);
    }

    private Region region(ServerLevel level,long chunk){
        long key=regionKey(chunk);
        var data=regions.get(key);
        if(data==null){
            var id="blacklight_lair_rolls_"+(int)key+"_"+(int)(key>>>32);
            data=level.getDataStorage().computeIfAbsent(Region::load,Region::new,id);
            regions.put(key,data);
        }
        return data;
    }

    static final class Region extends SavedData {
        private BitSet bits=new BitSet();
        private static int bit(long chunk){return ((int)chunk&255)|((int)(chunk>>>24)&0xff00);}
        boolean has(long chunk){return bits.get(bit(chunk));}
        boolean mark(long chunk){
            int index=bit(chunk);
            if(bits.get(index))return false;
            bits.set(index);
            setDirty();
            return true;
        }
        static Region load(CompoundTag tag){
            Region region=new Region();
            region.bits=BitSet.valueOf(tag.getLongArray("Bits"));
            return region;
        }
        @Override public CompoundTag save(CompoundTag tag){
            tag.putLongArray("Bits",bits.toLongArray());
            return tag;
        }
    }
}
