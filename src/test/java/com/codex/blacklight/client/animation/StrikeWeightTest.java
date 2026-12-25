package com.codex.blacklight.client.animation;

import com.codex.blacklight.client.SceneDetail;
import com.codex.blacklight.combat.FleshStrike;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StrikeWeightTest {
    @Test void lowHammerBucklesTheCloserLegBeforeTorsoSettles() {
        var high=FleshRecoil.contact(FleshStrike.HAMMER,0,1,.8F,.2F,1,.93F,false,0,null,0,.68F);
        var low=FleshRecoil.contact(FleshStrike.HAMMER,0,1,.8F,.2F,1,.93F,false,0,null,0,.12F);
        var first=FleshRecoil.sampleAt(low,.5F);
        assertTrue(first.leg()>.7F);
        assertEquals(0,FleshRecoil.sampleAt(high,.5F).leg());
        assertTrue(first.dip()<FleshRecoil.sampleAt(low,2.45F).dip());
        assertTrue(FleshRecoil.sampleAt(high,2.45F).dip()<FleshRecoil.sampleAt(low,2.45F).dip());
    }
    @Test void uppercutStartsWithChestAndLiftsAfterContact() {
        var upper=FleshRecoil.contact(FleshStrike.MUSCLE,0,0,1,0,.3F,.97F,false,0,null,.96F,.60F);
        var jab=FleshRecoil.contact(FleshStrike.MUSCLE,0,0,1,0,.3F,.97F,false,0,null,0,.60F);
        var first=FleshRecoil.sampleAt(upper,.54F);
        assertTrue(Math.abs(first.pitch())>Math.abs(first.head()));
        assertTrue(first.dip()>FleshRecoil.sampleAt(upper,2F).dip());
        assertTrue(FleshRecoil.sampleAt(upper,2F).dip()<FleshRecoil.sampleAt(jab,2F).dip());
        assertNull(FleshRecoil.sampleAt(upper,12));
    }
    @Test void distanceChangesSecondariesOnly() {
        assertEquals(1F,SceneDetail.spray(1,16*16,false,1));
        assertEquals(.5F,SceneDetail.spray(1,17*17,false,1));
        assertEquals(.5F,SceneDetail.spray(1,40*40,false,1));
        assertEquals(.1F,SceneDetail.spray(1,41*41,false,1));
        assertEquals(0,SceneDetail.spray(1,41*41,true,0));
    }
}
