package com.codex.blacklight.client.model;

import com.codex.blacklight.client.renderer.ConsumeAnatomy;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JacketMotionTest {
    @Test void armorClearanceRespectsTheWorkingArmAndWingRoots(){
        var panels=HoodedJacket.panels(true);
        var cuff=panels.stream().filter(p->p.anatomy()==ConsumeAnatomy.LEFT_ARM&&p.y()>9).findFirst().orElseThrow();
        var upper=panels.stream().filter(p->p.anatomy()==ConsumeAnatomy.LEFT_ARM&&p.y()<1).findFirst().orElseThrow();
        assertFalse(HoodedJacket.show(cuff,0,true,false));
        assertTrue(HoodedJacket.show(upper,0,true,false));
        assertFalse(HoodedJacket.show(cuff,.2F,false,false));
        assertTrue(HoodedJacket.show(upper,.5F,false,false));
        assertFalse(HoodedJacket.show(upper,.71F,false,false));
        var seam=panels.stream().filter(p->p.anatomy()==ConsumeAnatomy.BODY&&p.z()>=2.3F&&p.y()>2).findFirst().orElseThrow();
        assertFalse(HoodedJacket.show(seam,0,false,true));
        assertTrue(HoodedJacket.show(seam,0,false,false));
    }
    @Test void leavesShouldersFixedAndRaisesHemOnTravel(){
        assertEquals(0,HoodedJacket.flare(0,0,0,false));
        assertEquals(0,HoodedJacket.hem(6));
        assertTrue(HoodedJacket.hem(11)>.8F);
        assertTrue(HoodedJacket.flare(0,0,14,true)>0);
        assertEquals(1,HoodedJacket.flare(4,.2,10,false));
    }
    @Test void weaveMovesFromCuffToYokeThenDisappears(){
        for(boolean slim:new boolean[]{true,false}){
            var panels=HoodedJacket.panels(slim);
            var cuff=panels.stream().filter(p->p.anatomy()==ConsumeAnatomy.RIGHT_ARM&&p.y()>9).findFirst().orElseThrow();
            var yoke=panels.stream().filter(p->p.anatomy()==ConsumeAnatomy.BODY&&p.y()<0&&p.h()<4).findFirst().orElseThrow();
            assertNotEquals(cuff.rgb(),HoodedJacket.weave(cuff,.12F,-1));
            assertEquals(yoke.rgb(),HoodedJacket.weave(yoke,.12F,-1));
            assertNotEquals(yoke.rgb(),HoodedJacket.weave(yoke,.68F,-1));
            assertEquals(cuff.rgb(),HoodedJacket.weave(cuff,.68F,-1));
            for(var p:panels)assertEquals(p.rgb(),HoodedJacket.weave(p,1,-1));
        }
    }
}
