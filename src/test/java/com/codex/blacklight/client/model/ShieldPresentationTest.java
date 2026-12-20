package com.codex.blacklight.client.model;

import com.codex.blacklight.power.*;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShieldPresentationTest {
    @Test void returningToHiddenViewSamplesCurrentTimeWithoutReplayingRetraction(){
        long now=1L<<32;
        var up=new UtilityState(200,0,now-15,0,-1);
        var down=new UtilityState(200,0,now,PowerForm.SHIELD.bit(),-1);
        for(boolean right:new boolean[]{true,false}){
            assertEquals(1F,BlockShieldModel.shellStrength(up,true,true,right,now-1));
            assertEquals(0F,BlockShieldModel.shellStrength(down,false,true,right,now+30));
            assertEquals(0F,BlockShieldModel.shellStrength(down,false,true,right,now+8));
            assertEquals(.375F,BlockShieldModel.shellStrength(down,false,true,right,now+5));
            assertEquals(0F,BlockShieldModel.shellStrength(down,false,false,right,now+5));
            assertEquals(0F,BlockShieldModel.shellStrength(UtilityState.EMPTY,false,true,right,now));
        }
    }

    @Test void staggerContactAndRebuildUseTheirOriginalClocks(){
        var up=new UtilityState(200,0,100,0,56);
        assertEquals(.19F,BlockShieldModel.shellStrength(up,true,true,false,101));
        assertEquals(0F,BlockShieldModel.shellStrength(up,true,true,true,101));
        assertEquals(.273F,BlockShieldModel.shellStrength(up,true,false,false,101));
        assertEquals(1F,BlockShieldModel.shellStrength(up,true,true,true,107));
        assertEquals(1F,BlockShieldModel.shellStrength(up.health(180,0,101),true,true,true,101));
        assertEquals(0F,BlockShieldModel.shellStrength(up.health(0,310,105),true,true,true,110));
        var rebuilt=new UtilityState(250,0,310,0,105);
        assertEquals(0F,BlockShieldModel.shellStrength(rebuilt,true,true,false,310));
        assertEquals(1F,BlockShieldModel.shellStrength(rebuilt,true,true,false,317));
    }

    @Test void softDamageDoesNotCutTheSpinesShortButNewBraceWinsImmediately(){
        var contact=ParryPulse.Contact.from(103,new Vec3(0,0,-1),0,true,false);
        var timing=ShieldGuard.EMPTY.raise(100,true).consume(contact);
        var parried=new UtilityState(250,0,100,0,103,timing);
        var damaged=parried.health(247,0,105);
        assertFalse(ParryPulse.owns(damaged.guard().success(),damaged.hitAt()));
        var retained=new DefenseImpact(103,1,0,0,1,true,0,0,0,true);
        var light=new DefenseImpact(105,.2F,0,0,-1,true,0,0,0,false);
        var brace=new DefenseImpact(105,.8F,0,0,-1,true,0,0,0,true);
        for(float trailing:new float[]{0,.5F,1}){
            var expected=BlockShieldModel.wristPulse(parried,contact.sample(6,0),trailing,0);
            assertTrue(expected.active()&&expected.extension()>0);
            for(var impact:new DefenseImpact[]{retained,light}){
                var body=contact.sample(6,0,impact);
                assertEquals(expected,BlockShieldModel.wristPulse(damaged,body,trailing,0));
            }
            assertFalse(BlockShieldModel.wristPulse(damaged,contact.sample(6,0,brace),trailing,0).active());
            assertFalse(BlockShieldModel.wristPulse(damaged,contact.sample(12,0,light),trailing,0).active());
        }
    }
}
