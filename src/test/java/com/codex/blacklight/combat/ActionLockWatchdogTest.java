package com.codex.blacklight.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActionLockWatchdogTest {
    @Test void millionBlockFlightDoesNotSpendTheGroundedTimeout(){
        int age=0;
        for(int t=0;t<542;t++)age=ActionLockWatchdog.groundedAge(age,t,false);
        assertEquals(0,age);
        assertEquals(1,ActionLockWatchdog.groundedAge(age,542,true));
        assertEquals(0,ActionLockWatchdog.groundedAge(12,554,false));
    }
    @Test void aRealGroundLockStillExpiresAndNewSessionsStartFresh(){
        int age=0;
        for(int t=1;t<=ActionLockWatchdog.DEVASTATOR_GROUND_LIMIT+1;t++)
            age=ActionLockWatchdog.groundedAge(age,t,true);
        assertTrue(age>ActionLockWatchdog.DEVASTATOR_GROUND_LIMIT);
        assertEquals(0,ActionLockWatchdog.groundedAge(age,0,true));
        assertEquals(0,ActionLockWatchdog.groundedAge(age,-1,false));
    }
}
