package com.codex.blacklight.client;

import com.codex.blacklight.client.TargetLockRequestState.Feedback;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TargetLockIntentTest {
    @Test void manualLookSurvivesLatencyAndOnlyFreshIntentMayReframe(){
        var state=new TargetLockRequestState();
        int first=state.request(10);
        assertFalse(state.followCamera());
        state.manualLook();
        assertTrue(state.acknowledge(first,10));
        assertFalse(state.followCamera());
        assertEquals(Feedback.LOCK,state.feedback());
        int next=state.request(11);
        assertFalse(state.followCamera());
        assertTrue(state.acknowledge(next,11));
        assertTrue(state.followCamera());
        assertEquals(Feedback.SWITCH,state.feedback());
        state.manualLook();
        assertFalse(state.followCamera());
        assertTrue(state.retainSight(false,false,800));
        assertTrue(state.retainSight(true,false,801));
        assertFalse(state.followCamera());
        assertEquals(11,state.desiredId());
    }

    @Test void noFeedbackForCleanupRejectionOrDuplicateIdentity(){
        var state=new TargetLockRequestState();
        int cleanup=state.request(-1);
        assertTrue(state.acknowledge(cleanup,-1));
        assertEquals(Feedback.NONE,state.feedback());
        int first=state.request(2,1);
        assertTrue(state.acknowledge(first,2,1));
        assertEquals(Feedback.LOCK,state.feedback());
        assertFalse(state.acknowledge(first,2,1));
        int same=state.request(2,1);
        assertTrue(state.acknowledge(same,2,1));
        assertEquals(Feedback.NONE,state.feedback());
        int part=state.request(2,2);
        assertTrue(state.acknowledge(part,2,2));
        assertEquals(Feedback.SWITCH,state.feedback());
        int rejected=state.request(3);
        assertTrue(state.acknowledge(rejected,-1));
        assertEquals(Feedback.NONE,state.feedback());
        state.resetOwner();
        assertFalse(state.followCamera());
    }

    @Test void ordinaryCoverSuspendsTrackingImmediatelyAndExpiresByGameTime(){
        var state=new TargetLockRequestState();
        int request=state.request(30);
        assertTrue(state.acknowledge(request,30));
        for(long tick=700;tick<708;tick++)for(int frame=0;frame<60;frame++){
            assertTrue(state.retainSight(false,false,tick));
            assertTrue(state.obscured());
            assertFalse(state.followCamera());
            assertEquals(30,state.desiredId());
        }
        assertFalse(state.retainSight(false,false,708));
        assertTrue(state.retainSight(true,false,709));
        assertTrue(state.followCamera());
        state.retainSight(false,false,710);
        state.request(31);
        assertFalse(state.obscured());
    }

    @Test void staleAcknowledgementsNeverMakeTheCameraFollowAnOldTarget(){
        var state=new TargetLockRequestState();
        int first=state.request(5),other=state.request(7),release=state.request(-1);
        assertFalse(state.acknowledge(other,7));
        assertFalse(state.acknowledge(first,5));
        assertTrue(state.acknowledge(release,-1));
        assertFalse(state.followCamera());
        assertEquals(Feedback.NONE,state.feedback());
        assertEquals(-1,state.desiredId());
    }
}
