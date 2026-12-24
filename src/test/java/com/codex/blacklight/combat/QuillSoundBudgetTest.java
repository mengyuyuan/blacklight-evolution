package com.codex.blacklight.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class QuillSoundBudgetTest {
    @Test void aVolleyGetsOneForegroundAndOneSpatialAccentOnEachBeat() {
        var voices=new QuillSoundBudget();
        for(String cue:new String[]{"quill_extract","quill_return","quill_merge"}){
            assertTrue(voices.allow(cue,26,false));
            assertTrue(voices.allow(cue,26,true));
            for(int i=0;i<48;i++)assertFalse(voices.allow(cue,26,i%2==0));
            assertFalse(voices.allow(cue,28,true));
            assertTrue(voices.allow(cue,29,true));
            assertFalse(voices.allow(cue,30,false));
            assertTrue(voices.allow(cue,31,false));
        }
    }
    @Test void timeRewindAndIndependentOwnersCannotMuteOneAnother(){
        var one=new QuillSoundBudget();
        assertTrue(one.allow("quill_merge",120,true));
        assertTrue(new QuillSoundBudget().allow("quill_merge",120,true));
        assertTrue(one.allow("quill_merge",0,true));
        assertFalse(one.allow("quill_merge",1,true));
        for(int i=0;i<5;i++)assertTrue(one.allow("finish_bare",0,true));
    }
}
