package com.codex.blacklight.client.renderer;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.power.HellerWeaponRules.*;
import static org.junit.jupiter.api.Assertions.*;

class BioBombContactTest {
    @Test void carriedTargetLeavesGripArmAloneIncludingEarlyRelease() {
        long held=packBioBombHost(100,BIO_BOMB_HELD_MAX_TICKS,BIO_BOMB_STAGE_ARMED);
        long dropped=packBioBombHost(104,BIO_BOMB_STEALTH_FUSE_TICKS,BIO_BOMB_STAGE_ARMED,100);
        long sameTick=packBioBombHost(104,BIO_BOMB_STEALTH_FUSE_TICKS,BIO_BOMB_STAGE_ARMED,104);
        long stealth=packBioBombHost(104,BIO_BOMB_STEALTH_FUSE_TICKS,BIO_BOMB_STAGE_ARMED);
        assertEquals(bioBombImplantedAt(stealth),bioBombImplantedAt(sameTick));
        assertEquals(bioBombHostStart(stealth),bioBombHostStart(sameTick));
        for (var form:PowerForm.values()) {
            assertTrue(BioBombContact.usesLeft(form,held));
            assertTrue(BioBombContact.usesLeft(form,dropped));
            assertTrue(BioBombContact.usesLeft(form,sameTick));
            assertEquals(form==PowerForm.BLADE,BioBombContact.usesLeft(form,stealth));
        }
    }

    @Test void chestFollowsTheSameOffsetAsTheRenderedHostAtAllHeights() {
        Vec3 pos=new Vec3(60,102,15);
        for (var correction:new Vec3[]{Vec3.ZERO,new Vec3(-.63,.11,.41),new Vec3(.22,-.3,-.84)})
            for(float height:new float[]{.4F,1.95F,3.1F}) {
                Vec3 center=BioBombContact.hostCenter(pos,correction,height);
                assertEquals(0,center.subtract(pos.add(correction)).distanceTo(new Vec3(0,height*.57,0)),1e-10);
            }
    }
}
