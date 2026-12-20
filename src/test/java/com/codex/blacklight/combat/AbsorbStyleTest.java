package com.codex.blacklight.combat;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AbsorbStyleTest {
    @Test void classicUsesEveryFullClipAndNeverRepeatsAcrossBags(){
        for(var style:new AbsorbStyle[]{AbsorbStyle.CLASSIC,AbsorbStyle.MIXED}){
            var choices=new AbsorbStyle.Rotation();
            var rng=RandomSource.create(322L);
            var seen=new HashSet<Integer>();
            int previous=-1;
            for(int i=0;i<240;i++){
                int clip=choices.choose(style,rng);
                if(style==AbsorbStyle.MIXED&&i%3==0){assertEquals(AbsorbStyle.FITTED,clip);continue;}
                assertNotEquals(previous,clip);previous=clip;
                assertTrue(seen.add(clip));
                if(seen.size()==4){
                    assertEquals(Set.of(ConsumeVariant.DEFAULT,ConsumeVariant.HEAD_STOMP,ConsumeVariant.BEATDOWN,ConsumeVariant.KNEE_HEAD),seen);
                    seen.clear();
                }
            }
            assertTrue(seen.isEmpty());
        }
    }
    @Test void dynamicIsExplicitAndNeverUsesTheClassicRotation(){
        var rng=RandomSource.create(322L);
        var rotation=new AbsorbStyle.Rotation();
        for(int i=0;i<10;i++)assertEquals(AbsorbStyle.FITTED,rotation.choose(AbsorbStyle.DYNAMIC,rng));
    }
    @Test void neitherLowHealthNorSmallSizeCanSpeedUpTheMobileReturn(){
        for(int g:new int[]{0,ConsumeGrip.animal(1,true,false,true,false),ConsumeGrip.upright(2,true,false),
                ConsumeGrip.animal(1,false,true,true,false),ConsumeGrip.animal(1,true,false,false,false)}){
            int end=ConsumeGrip.finishTicks(g,63);
            assertTrue(ConsumeGrip.clock(g,end-1)<63);
            assertTrue(ConsumeGrip.clock(g,end)>=63);
            for(int i=1;i<=26;i++)assertEquals(i,ConsumeGrip.clock(g,end)-ConsumeGrip.clock(g,end-i),.0001F);
        }
    }
}
