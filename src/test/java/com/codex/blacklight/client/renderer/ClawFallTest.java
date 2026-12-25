package com.codex.blacklight.client.renderer;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClawFallTest {
    static final Vec3 SWEEP=new Vec3(1,.4,0);
    static final Vec3 PUSH=new Vec3(0,.2,1);
    static final Vec3 UP=new Vec3(0,1,0);

    @Test void lowAndHighRakesTipOppositeWaysButRetainForwardImpulse(){
        var chest=ClawFall.from(SWEEP,PUSH,.23,.6,1.95).axis().cross(UP);
        var legs=ClawFall.from(SWEEP,PUSH,-.27,.6,1.95).axis().cross(UP);
        assertTrue(chest.x>.5 && legs.x<-.5);
        assertTrue(chest.z>0 && legs.z>0);
        assertEquals(0,legs.y,1e-9);
    }
    @Test void aFallenTorsoIsNeverDrivenIntoASecondTurn(){
        var reaction=ClawFall.from(SWEEP,PUSH,0,.6,1.95);
        assertTrue(reaction.speed(0,1)>reaction.speed(8,1));
        assertEquals(0,reaction.speed(0,.38));
        assertEquals(0,reaction.speed(2,-1));
        assertEquals(0,reaction.speed(9,1));
    }
    @Test void largeOrWideBodiesResistToppling(){
        var human=ClawFall.from(SWEEP,PUSH,0,.6,1.95);
        assertTrue(ClawFall.from(SWEEP,PUSH,0,1.9,1.95).rate()<human.rate());
        assertTrue(ClawFall.from(SWEEP,PUSH,0,2.1,6.7).rate()<human.rate());
        assertTrue(ClawFall.from(SWEEP.scale(150),PUSH,0,.2,.1).rate()<.4);
    }
    @Test void verticalSweepUsesRealLaunchAndNeverInventsSidewaysMotion(){
        assertNull(ClawFall.from(UP,Vec3.ZERO,.2,.6,1.95));
        assertTrue(ClawFall.from(UP,PUSH,.2,.6,1.95).axis().cross(UP).z>.99);
    }
}
