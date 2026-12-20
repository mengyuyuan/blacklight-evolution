package com.codex.blacklight.client.renderer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ReturnPulseTest {
    @Test void travelsFromVictimTowardArm(){
        double previous=1;
        for(int i=1;i<=8;i++){
            double at=0,best=0;
            for(int j=0;j<=100;j++){
                double s=j*.01,v=ConsumePresentation.bolus(s,i*.1);
                if(v>best){best=v;at=s;}
            }
            assertTrue(at<previous && best>.5);
            previous=at;
        }
        assertEquals(0,ConsumePresentation.bolus(.45,0));
        assertEquals(0,ConsumePresentation.bolus(.45,1));
    }
}
