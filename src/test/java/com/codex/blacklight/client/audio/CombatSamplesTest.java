package com.codex.blacklight.client.audio;

import java.util.List;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.Weighted;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CombatSamplesTest {
    private Sound file(String suffix,int weight) {
        return new Sound(ResourceLocation.fromNamespaceAndPath("blacklight",suffix), rng->1F,rng->1F,weight,Sound.Type.FILE,false,false,16);
    }
    @Test void alternatingEvenWhenRandomKeepsDrawingTheSameRecording() {
        var bank=new CombatSamples();
        var rng=RandomSource.create(55);
        var a=file("same",8);
        var b=file("other",1);
        List<Weighted<Sound>> pair=List.of(a,file("same",2),b);
        for(int i=0;i<128;i++){
            assertSame(a,bank.choose(a,pair,rng));
            assertSame(b,bank.choose(a,pair,rng));
        }
        assertSame(b,bank.choose(b,List.of(b),rng));
        assertSame(b,bank.choose(b,List.of(b,b),rng));
    }
    @Test void threeRecordingSetsKeepWeightsAndNeverRepeat() {
        var bank=new CombatSamples();
        var rng=RandomSource.create(2027);
        var a=file("a",1);
        var b=file("b",1);
        var c=file("c",4);
        List<Weighted<Sound>> choices=List.of(a,b,c);
        int high=0;
        for(int i=0;i<1000;i++){
            assertSame(a,bank.choose(a,choices,rng));
            var clip=bank.choose(a,choices,rng);
            assertNotSame(a,clip);
            if(clip==c)high++;
        }
        assertTrue(high>720&&high<880);
    }
    @Test void onlyLocalCombatEvents() {
        assertTrue(CombatSamples.handles(ResourceLocation.fromNamespaceAndPath("blacklight","weapon.claws.hit")));
        assertTrue(CombatSamples.handles(ResourceLocation.fromNamespaceAndPath("blacklight","skill.tendril")));
        assertFalse(CombatSamples.handles(ResourceLocation.fromNamespaceAndPath("other","weapon.claws.hit")));
        assertFalse(CombatSamples.handles(ResourceLocation.fromNamespaceAndPath("blacklight","ambient.forest")));
    }
}
