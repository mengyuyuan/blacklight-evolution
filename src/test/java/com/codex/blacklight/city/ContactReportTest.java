package com.codex.blacklight.city;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContactReportTest {
    @Test void oneBurstDoesNotCallAnArmy() {
        var r = new ContactReport();
        for(int i=0;i<128;i++) r.observe(0,true,false);
        assertEquals(22,r.remaining(0));
        assertFalse(r.ready(0));
        assertFalse(r.observe(7,true,true));
        assertTrue(r.observe(8,false,false));
        assertEquals(1,r.tier(8));
        assertTrue(r.ready(8));
        assertEquals(0,r.tier(900));
    }
    @Test void threatAndCooldownArePerPlayer() {
        var a = new ContactReport();
        var b = new ContactReport();
        for(int i=0;i<5;i++) a.observe(i*20,true,false);
        b.observe(80,true,true);
        assertEquals(3,a.tier(100));
        assertEquals(1,b.tier(100));
        a.answered(100);
        assertFalse(a.ready(100));
        assertTrue(b.ready(100));
        a.observe(1290,true,true);
        assertFalse(a.ready(1299));
        assertTrue(a.ready(1300));
        assertEquals(0,a.remaining(60));
    }
    @Test void heavySoldiersReplaceTroopersWithinTheExistingBudget() {
        assertTrue(ContactReport.heavy(0,0,4));
        assertFalse(ContactReport.heavy(1,1,4));
        assertTrue(ContactReport.heavy(2,1,4));
        assertFalse(ContactReport.heavy(3,1,2));
        assertFalse(ContactReport.heavy(3,2,4));
    }
}
