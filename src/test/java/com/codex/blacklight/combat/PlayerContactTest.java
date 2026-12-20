package com.codex.blacklight.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerContactTest {
    @Test void directionUsesTheIncomingHorizontalVector(){
        assertEquals(0F,PlayerContact.travelYaw(0,2,64),.001F);
        assertEquals(90F,PlayerContact.travelYaw(-2,0,64),.001F);
        assertEquals(-90F,PlayerContact.travelYaw(2,0,64),.001F);
        assertEquals(180F,Math.abs(PlayerContact.travelYaw(0,-2,64)),.001F);
        assertEquals(64F,PlayerContact.travelYaw(0,0,64));
        assertEquals(64F,PlayerContact.travelYaw(Double.NaN,0,64));
    }
    @Test void scaleIsBoundedForLargeAndSmallHealthPools(){
        assertFalse(PlayerContact.heavy(2,4));assertTrue(PlayerContact.heavy(4,20));
        assertFalse(PlayerContact.heavy(4,10000));assertTrue(PlayerContact.heavy(8,10000));
    }
    @Test void changingContactDoesNotExtendPoiseOrRepublishLateImpacts(){
        var launch=new HitReaction(60,12,HitReaction.LAUNCH,0,ImpactProfile.UP);
        var wall=PlayerContact.secondary(launch,64,true,90);
        var floor=PlayerContact.secondary(wall,68,false,90);
        assertEquals(90,wall.yaw());assertTrue(PlayerContact.wall(wall));
        assertTrue(PlayerContact.landing(floor));assertFalse(PlayerContact.visualOnly(floor));
        assertEquals(72,wall.started()+wall.duration());assertEquals(72,floor.started()+floor.duration());
        assertSame(floor,PlayerContact.secondary(floor,71,true,0));
        assertSame(floor,PlayerContact.secondary(floor,80,true,0));
        for(int i=68;i<100;i++)assertEquals(PlayerPoise.duration(60,12,i,0,false),
                PlayerPoise.duration(floor.started(),floor.duration(),i,0,false));
    }
}
