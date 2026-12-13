package com.codex.blacklight.infection;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class TissueEcotypeTest {
    @Test void allSourceSpeciesHaveMovementAndHuntParameters(){
        String[] species="""
            allay armadillo axolotl bat bee blaze bogged breeze
            camel cat cave_spider chicken cod cow creeper dolphin
            donkey drowned elder_guardian ender_dragon enderman endermite evoker fox
            frog ghast giant glow_squid goat guardian hoglin horse
            husk illusioner iron_golem llama magma_cube mooshroom mule ocelot
            panda parrot phantom pig piglin piglin_brute pillager polar_bear
            pufferfish rabbit ravager salmon sheep shulker silverfish skeleton
            skeleton_horse slime sniffer snow_golem spider squid stray strider
            tadpole trader_llama tropical_fish turtle vex villager vindicator wandering_trader
            warden witch wither wither_skeleton wolf zoglin zombie zombie_horse
            zombie_villager zombified_piglin
            """.trim().split("\\s+");
        assertEquals(82,java.util.Set.of(species).size());
        for(String name:species){
            var profile=TissueEcotype.of("minecraft:"+name);
            assertNotEquals(TissueEcotype.FALLBACK,profile,name);
            assertTrue(profile.regroup>3&&profile.regroup<12&&profile.lateral>0&&profile.pace>0,name);
            assertEquals(Double.NEGATIVE_INFINITY,TissuePack.hunt(1,.1,3,true,true)
                    +profile.preference(3,.1,true,2,true),name);
        }
        assertEquals(TissueEcotype.FALLBACK,TissueEcotype.of("foreign:warden"));
        assertEquals(TissueEcotype.FALLBACK,TissueEcotype.of(null));
    }
    @Test void positioningAndScoringDependOnSpecies(){
        assertTrue(TissueEcotype.SHOAL.regroup<TissueEcotype.DIVER.regroup);
        assertTrue(TissueEcotype.DIVER.vertical<0&&TissueEcotype.SWOOP.vertical>0);
        assertTrue(TissueEcotype.RUNNER.lateral>TissueEcotype.AMBUSH.lateral);
        assertTrue(TissueEcotype.HERD.preference(1,1,false,1,false)>TissueEcotype.STALKER.preference(1,1,false,1,false));
        assertTrue(TissueEcotype.STALKER.preference(0,.1,false,1,false)>TissueEcotype.HERD.preference(0,.1,false,1,false));
    }
    @Test void nativeSizedBossesHaveDifferentPriorities(){
        var golem=TissueEcotype.of("minecraft:iron_golem");var warden=TissueEcotype.of("minecraft:warden");
        var wither=TissueEcotype.of("minecraft:wither");var dragon=TissueEcotype.of("minecraft:ender_dragon");
        assertTrue(golem.preference(0,1,true,1,false)>golem.preference(0,1,false,1,false));
        assertTrue(warden.preference(0,1,false,1,true)>warden.preference(0,1,false,1,false));
        assertTrue(wither.preference(0,.1,false,1,false)>wither.preference(0,1,false,1,false));
        assertTrue(dragon.preference(0,1,false,2,false)>dragon.preference(0,1,false,.5,false));
    }
}
