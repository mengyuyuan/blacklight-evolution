package com.codex.blacklight.client.renderer;

import static com.codex.blacklight.power.HellerWeaponRules.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class BioBombReactionTest {
    @Test void inactiveAndExpiredLeaveModelsUntouched() {
        long host=packBioBombHost(200,35,BIO_BOMB_STAGE_ARMED);
        assertSame(BioBombReaction.REST,BioBombReaction.sample(0,200,0,1));
        assertSame(BioBombReaction.REST,BioBombReaction.sample(host,199,.9F,1));
        assertSame(BioBombReaction.REST,BioBombReaction.sample(host,235,0,1));
        assertSame(BioBombReaction.REST,BioBombReaction.sample(host,220,0,0));
    }

    @Test void heldRestraintAndFractionalTicks() {
        long host=packBioBombHost(100,70,BIO_BOMB_STAGE_ARMED);
        var full=BioBombReaction.sample(host,102,.75F,1);
        var held=BioBombReaction.sample(host,102,.75F,.35F);
        assertTrue(full.chest()>0 && full.lift()>0);
        assertEquals(full.chest()*.35F,held.chest(),1e-6F);
        assertNotEquals(full.chest(),BioBombReaction.sample(host,102,0,1).chest());
    }

    @Test void convulsionContractsThenOpensAtAnyFuse() {
        long host=packBioBombHost(10,10,BIO_BOMB_STAGE_CONVULSE);
        var fold=BioBombReaction.sample(host,12,0,1);
        var arch=BioBombReaction.sample(host,19,.3F,1);
        assertTrue(fold.chest()>0 && fold.head()>0);
        assertTrue(arch.chest()<0 && arch.head()<0 && arch.spread()>fold.spread());
        assertEquals(fold,BioBombReaction.sample(packBioBombHost(10,20,BIO_BOMB_STAGE_CONVULSE),14,0,1));
    }
}
