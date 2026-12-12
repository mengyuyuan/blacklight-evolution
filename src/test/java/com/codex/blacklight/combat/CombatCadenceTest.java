package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CombatCadenceTest {
    @Test void anticipationIsBoundedAndNeverSpendsAnActiveFrame() {
        int end=12;
        for (int lead : new int[]{CombatCadence.EVADE_BUFFER, CombatCadence.JUMP_BUFFER}) {
            assertFalse(CombatCadence.canBuffer(end-lead-1,end,lead));
            assertTrue(CombatCadence.canBuffer(end-lead,end,lead));
            assertFalse(CombatCadence.ready(end-1,end-lead,end,lead));
            assertTrue(CombatCadence.ready(end,end-lead,end,lead));
            assertFalse(CombatCadence.ready(end+1,end-lead,end,lead));
            assertFalse(CombatCadence.ready(end,-1,end,lead));
            assertFalse(CombatCadence.ready(end,end+1,end,lead));
            assertTrue(CombatCadence.ready(end+2,end+1,end,lead));
        }
    }

    @Test void jumpAfterAnExplicitLinkConvertsTheQueuedComboToAnAirOpener() {
        var move=WeaponMove.CLAW_AUTO1;
        int start=move.comboBufferTick(), end=move.evadeRecoveryTick();
        int lead=CombatCadence.jumpBuffer(move,true);
        assertTrue(CombatCadence.canBuffer(start,end,lead));
        assertTrue(CombatCadence.ready(end,start,end,lead));
        assertFalse(CombatCadence.ready(end-1,start,end,lead));
        assertEquals(CombatCadence.JUMP_BUFFER,CombatCadence.jumpBuffer(move,false));
    }

    @Test void leadIsLateralBoundedAndEndsAtContact() {
        Vec3 front=new Vec3(0,0,1.5),left=new Vec3(.4,0,0);
        assertEquals(-9F,CombatCadence.closeLead(front,left,3),.001);
        assertEquals(9F,CombatCadence.closeLead(front,left.scale(-1),3),.001);
        assertEquals(0,CombatCadence.closeLead(front,left,0));
        assertEquals(0,CombatCadence.closeLead(front,front.scale(.2),2));
        assertEquals(0,CombatCadence.closeLead(front,left.scale(5),2));
        assertEquals(0,CombatCadence.closeLead(front.scale(3),left,2));
        assertEquals(0,CombatCadence.closeLead(Vec3.ZERO,left,2));
    }

    @Test void beatsExpireAndDoNotMultiplyPerContact() {
        assertEquals(1,CombatCadence.nextBeat(0,5));
        assertEquals(1,CombatCadence.nextBeat(3,29));
        assertEquals(1,CombatCadence.nextBeat(3,0));
        assertEquals(3,CombatCadence.nextBeat(2,12));
        assertEquals(4,CombatCadence.nextBeat(4,12));
        float a=CombatCadence.strength(PowerForm.CLAWS,.66F,1);
        float b=CombatCadence.strength(PowerForm.CLAWS,.66F,3);
        assertTrue(b>a);
        assertTrue(CombatCadence.strength(PowerForm.HAMMERFISTS,.66F,1)>a);
        assertEquals(1.75F,CombatCadence.strength(PowerForm.HAMMERFISTS,1.7F,4));
    }

    @Test void fastAndHeavyFormsKeepExistingPlayerExchangeTiming() {
        for (PowerForm form:PowerForm.values()) for (ImpactTier tier:ImpactTier.values()) {
            assertEquals(tier.hitstop,CombatCadence.actorHold(form,tier,3,false,false,true));
            int hold=CombatCadence.actorHold(form,tier,4,true,true,false);
            assertTrue(hold>=1&&hold<=7);
        }
        assertTrue(CombatCadence.actorHold(PowerForm.HAMMERFISTS,ImpactTier.MEDIUM,1,false,false,false)
                > CombatCadence.actorHold(PowerForm.CLAWS,ImpactTier.MEDIUM,1,false,false,false));
    }

    @Test void theFloorAndWallChooseDifferentOutcomesWithoutAddingSpeed() {
        assertEquals(ImpactProfile.DOWN,GroundReaction.landing(.12,1,false));
        assertEquals(GroundReaction.SLIDE,GroundReaction.landing(.4,.1,false));
        assertEquals(GroundReaction.SLIDE,GroundReaction.landing(.6,.5,true));
        assertEquals(GroundReaction.ROLL,GroundReaction.landing(.6,.5,false));
        for(int motion:new int[]{ImpactProfile.DOWN,GroundReaction.SLIDE,GroundReaction.ROLL}){
            Vec3 incoming=new Vec3(.0,.13,-1.7);
            Vec3 result=GroundReaction.settle(incoming,motion);
            assertEquals(0,result.x);
            assertEquals(incoming.y,result.y);
            assertTrue(result.z<0&&result.horizontalDistance()<=.560001);
            double previous=1;
            for(int t=0;t<8;t++){
                double retain=GroundReaction.horizontalRetention(motion,t);
                assertTrue(retain<=previous&&retain>=.45);
                previous=retain;
            }
            assertEquals(.45,previous,.001);
        }
    }

    @Test void rollFollowsTravelAndReturnsToTheProneOrientation() {
        Vec3 roll=GroundReaction.angularVelocity(GroundReaction.ROLL,new Vec3(0,.1,.8));
        assertTrue(roll.x>0&&roll.x<.65);
        assertEquals(0,roll.y,.00001);assertEquals(0,roll.z,.00001);
        assertEquals(Vec3.ZERO,GroundReaction.angularVelocity(GroundReaction.SLIDE,new Vec3(0,.1,.8)));
        assertEquals(0,GroundReaction.fallbackAngle(GroundReaction.ROLL,0));
        assertEquals(2*Math.PI,GroundReaction.fallbackAngle(GroundReaction.ROLL,20),.00001);
        assertEquals(0,GroundReaction.fallbackAngle(ImpactProfile.DOWN,4));
    }
}
