package com.codex.blacklight.infection;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class TissueSensoryTest {
    @Test void sensoryAndLocomotorOrgansKeepTheirCatalogIds(){
        var actual=Arrays.stream(TissueCore.values()).filter(TissueSensory::relevant)
                .map(core->core.id).collect(Collectors.toSet());
        assertEquals(Set.of("patagial_wing","caudal_propulsor","setal_pad","compound_eye","infrared_pit",
                "echolocation","olfactory_turbinate","electroreceptor","lateral_line","vestibular_organ"),actual);
        assertFalse(TissueSensory.relevant(null));
    }
    @Test void liftFallsWithLoadAndCannotReverseADive(){
        assertEquals(1,TissueSensory.wingLoad(.6,.8));
        assertEquals(.25,TissueSensory.wingLoad(2,3),1e-6);
        for(double d:new double[]{Double.NaN,Double.NEGATIVE_INFINITY,Double.POSITIVE_INFINITY,-1,0}){
            assertEquals(0,TissueSensory.wingLoad(1,d));assertEquals(0,TissueSensory.wingLoad(d,1));
        }
    }
    @Test void audiblePulsesRecoverMoreSlowlyThanVision(){
        assertTrue(TissueSensory.focusDuration(TissueCore.ECHOLOCATION)>TissueSensory.focusDuration(TissueCore.COMPOUND_EYE));
        assertTrue(TissueSensory.focusDuration(TissueCore.LATERAL_LINE)>20);
    }
}
