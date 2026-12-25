package com.codex.blacklight.world;

import java.util.HashSet;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LairRollsTest {
    private static long key(int x,int z){return (x&0xffffffffL)|((long)z<<32);}
    @Test void negativeRegionsRemainDistinctAndRoundTrip(){
        var regions=new HashSet<Long>();
        for(int x:new int[]{-257,-1,0,256})for(int z:new int[]{-257,-1,0,256})
            assertTrue(regions.add(LairRolls.regionKey(key(x,z))));
        var data=new LairRolls.Region();
        for(int x=-256;x<0;x++)for(int z=-256;z<0;z++)assertTrue(data.mark(key(x,z)));
        var tag=data.save(new CompoundTag());
        assertEquals(1024,tag.getLongArray("Bits").length);
        var restored=LairRolls.Region.load(tag);
        assertFalse(restored.mark(key(-1,-1)));
        assertFalse(restored.mark(key(-256,-256)));
        assertFalse(restored.isDirty());
    }
    @Test void legacyRollsAreNeverRerolledOrRemoved(){
        var original=new long[]{key(0,0),key(-1,300),key(-257,-260)};
        var tag=new CompoundTag();
        tag.putLongArray("Rolled",original);
        var index=new LairRolls();
        index.readLegacy(tag);
        for(long chunk:original){
            assertTrue(index.seen(null,chunk));
            assertFalse(index.mark(null,chunk));
        }
        var saved=new CompoundTag();
        index.keepLegacy(saved);
        assertArrayEquals(original,saved.getLongArray("Rolled"));
    }
}
