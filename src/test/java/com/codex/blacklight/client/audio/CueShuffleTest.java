package com.codex.blacklight.client.audio;

import java.util.*;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.Weighted;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CueShuffleTest {
    private static ResourceLocation event(String path) {
        return ResourceLocation.fromNamespaceAndPath("blacklight",path);
    }

    private static Sound file(String path, int weight, boolean stream) {
        return new Sound(event(path), rng -> 1f, rng -> 1f, weight, Sound.Type.FILE, stream, false, 24);
    }

    @Test void cyclesEveryTakeEvenOnLoopBoundariesAndAfterAddingFiles() {
        var bag = new CueShuffle();
        var rng = RandomSource.create(2818);
        var takes = new ArrayList<Weighted<Sound>>();
        takes.add(file("take0",1,false));
        assertEquals(0, bag.select(takes,0,rng));
        for (int count=2; count<=16; count++) {
            takes.add(file("take" + count,1,false));
            int last=-1;
            for (int cycle=0; cycle<250; cycle++) {
                var seen = new BitSet();
                for (int n=0; n<count; n++) {
                    int picked=bag.select(takes,rng.nextInt(count),rng);
                    assertTrue(picked>=0 && picked<count);
                    assertNotEquals(last,picked);
                    assertFalse(seen.get(picked));
                    seen.set(picked);
                    last=picked;
                }
                assertEquals(count, seen.cardinality());
            }
        }
    }

    @Test void customWeightsStreamsAndNonCombatEventsAreUntouched() {
        var rng = RandomSource.create(277);
        var first = file("a",1,false);
        assertFalse(CueShuffle.plain(List.of(first,first)));
        assertFalse(CueShuffle.plain(List.of(first,file("b",1,true))));
        List<Weighted<Sound>> weighted = List.of(first,file("b",4,false));
        var bag = new CueShuffle();
        for (int i = 0; i<45; i++) assertEquals(i%5,bag.select(weighted,i%5,rng));
        assertTrue(CueShuffle.supports(event("defense.shield.parry")));
        assertFalse(CueShuffle.supports(event("sky.umbra")));
        assertFalse(CueShuffle.supports(event("vehicle.helicopter_rotor")));
        assertFalse(CueShuffle.supports(event("feel.wind")));
        assertFalse(CueShuffle.supports(null));
    }
}
