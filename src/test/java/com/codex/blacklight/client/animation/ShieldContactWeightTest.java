package com.codex.blacklight.client.animation;

import com.codex.blacklight.power.ParryPulse;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShieldContactWeightTest {
    @Test void catchBeforeReleaseAndNoRestingKick() {
        for(float start:new float[]{-12,0,6,18,100}){
            assertEquals(0F,DualShieldPose.catchWeight(start));
            assertEquals(0F,DualShieldPose.releaseWeight(start));
        }
        assertEquals(1F,DualShieldPose.catchWeight(1F));
        assertEquals(0F,DualShieldPose.releaseWeight(1F));
        assertEquals(1F,DualShieldPose.releaseWeight(2.32F),1e-5F);
    }
    @Test void heavyRearCounterIsLoadedByTheSecondTickAndUsesTheOriginalStrikePeak() {
        var c=ParryPulse.Contact.from(1,new Vec3(0,0,-1),0,true,false);
        var push=c.sample(6,0);
        assertEquals(1,c.sample(2,0).compression(),1e-5);
        assertEquals(0,c.sample(2,0).thrust(),1e-5);
        assertEquals(1,push.thrust(),1e-5);
        assertEquals(Math.PI,Math.abs(push.turn()),1e-5);
        assertFalse(c.sample(12,0).active());
    }
}
