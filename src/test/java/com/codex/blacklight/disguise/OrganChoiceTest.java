package com.codex.blacklight.disguise;

import com.codex.blacklight.infection.TissueCore;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueCore.*;
import static org.junit.jupiter.api.Assertions.*;

class OrganChoiceTest {
    @Test void emptyIdentityHasNoButton() {
        assertEquals(-1,MorphLoadout.cycleSlot(DisguiseIdentity.EMPTY));
        assertEquals("",MorphLoadout.nextName(DisguiseIdentity.EMPTY));
        assertSame(DisguiseIdentity.EMPTY,MorphLoadout.cycle(DisguiseIdentity.EMPTY));
    }

    @Test void buttonDescribesTheNextActualSkillIncludingRestoringTheOriginal() {
        var id=MorphGraftsTest.form(false,HORN,MorphGraftsTest.genes(65,TissueCore.values()));
        for(int i=0;i<22;i++) {
            int slot=MorphLoadout.cycleSlot(id);
            var next=MorphLoadout.cycle(id);
            assertTrue(slot>=0);
            assertEquals(MorphLoadout.nextName(id),next.activeSkills().get(slot).displayName());
            id=next;
        }
    }
}
