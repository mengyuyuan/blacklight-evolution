package com.codex.blacklight.client.animation;

import com.codex.blacklight.network.RagdollImpactPayload;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RagdollReleaseTest {
    static RagdollImpactPayload hit(boolean refinement,boolean fatal,long at){
        return new RagdollImpactPayload(1,1,60,6,false,refinement,0,0,.25,0,List.of(),List.of(),List.of(),at,fatal);
    }
    @Test void deathNeverReplaysAStaleFreezeAndRefinementCannotRestartIt(){
        assertEquals(102,RagdollDrive.freezeUntil(100,106,hit(false,true,100)));
        assertEquals(110,RagdollDrive.freezeUntil(110,112,hit(false,true,100)));
        assertEquals(112,RagdollDrive.freezeUntil(110,0,hit(false,true,119)));
        assertEquals(102,RagdollDrive.freezeUntil(101,102,hit(true,true,101)));
        assertEquals(106,RagdollDrive.freezeUntil(104,105,hit(false,false,100)));
    }
}
