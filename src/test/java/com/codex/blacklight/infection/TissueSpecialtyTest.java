package com.codex.blacklight.infection;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.codex.blacklight.infection.TissueCore.*;

class TissueSpecialtyTest {
    @Test void everyCatalogEntryCanBeBornAndInheritedWithoutRerollingEarlierIds(){
        var donors=EnumSet.noneOf(TissueCore.class);
        for(long seed=0;seed<40000;seed++){
            donors.add(forNewHost(seed,1,false));
            donors.add(forNewHost(seed,2,false));
            donors.add(forNewHost(seed,0,true));
        }
        assertEquals(EnumSet.allOf(TissueCore.class),donors);
        assertEquals(72,donors.size());assertEquals(34,NACRE.ordinal());
        for(var c:donors){
            assertEquals(c,byId(c.key()));assertEquals(c,byId(c.id));
            if(!c.specialized())continue;
            var g=TissueInheritance.EMPTY.inherit(new UUID(125,c.ordinal()),TissueInheritance.EMPTY,0,180000,
                    1,180000,TissueInheritance.Rules.DEFAULT,1,MUSCLE,c);
            assertTrue(g.specialized());assertFalse(g.organ(c).mature());
            var ready=g.digest(3600,true,0,180000,TissueInheritance.Rules.DEFAULT,MUSCLE);
            var after=TissueInheritanceCodec.read(TissueInheritanceCodec.write(ready));
            assertEquals(1,after.meals());assertTrue(after.specialized());assertTrue(after.organ(c).mature());
            assertEquals(1,after.organs().size());assertTrue(after.strength(c,MUSCLE,180000)>0);
        }
    }
    @Test void matureRosterAndSimultaneousSystemsRoundTrip(){
        var organs=new EnumMap<TissueCore,TissueInheritance.Organ>(TissueCore.class);
        for(var c:values())organs.put(c,new TissueInheritance.Organ(90,0,0,0,0,c.ordinal()));
        var g=new TissueInheritance(organs,3,250,false,null,2,3);
        var restored=TissueInheritanceCodec.read(TissueInheritanceCodec.write(g));
        assertEquals(organs,restored.organs());assertEquals(3,restored.meals());assertEquals(3,restored.acquiredOrgans());
        var roster=TissueOrganLayout.presentation(restored.organs().keySet(),ELECTRORECEPTOR);
        assertTrue(roster.contains(ELECTRORECEPTOR));assertEquals(4,roster.stream().filter(TissueCore::specialized).count());
        assertNull(TissueSpecialty.primary("minecraft:warden"));assertNull(TissueSpecialty.primary("example:chicken"));
        assertNull(byId("other:venom_gland"));
    }
    @Test void noPrematureOrDuplicateExpression(){
        var s=new TissueAdaptationState(1,TissueAdaptationState.Trait.NONE,TissueAdaptationState.Habitat.NONE,false,false,20,"",2);
        assertEquals(0,TissueSpecialty.expression("minecraft:wolf",s,TENDON,true,83));
        assertTrue(TissueSpecialty.expression("minecraft:wolf",s,TENDON,true,84)>0);
        assertEquals(0,TissueSpecialty.expression("minecraft:wolf",s,TENDON,false,84));
        assertEquals(0,TissueSpecialty.expression("example:wolf",s,TENDON,true,84));
    }
}
