package com.codex.blacklight.client.model;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WingQuadIndexTest {
    @Test void preserveFaceOrderAndBothUvChannels(){
        var vertices=new float[40];
        for(int i=0;i<vertices.length;i++)vertices[i]=(i-9)/37f;
        int[] faces={2,0,3,1,0,2};
        for(int channel:new int[]{6,8}){
            var baked=PrecisionWingModel.quadCorners(vertices,faces,channel);
            assertEquals(32,baked.length);
            int at=0;
            for(int i:new int[]{2,0,3,3,1,0,2,2}){
                assertEquals(i*6,baked[at++]);
                assertEquals(i,baked[at++]);
                assertEquals(vertices[10*i+channel],Float.intBitsToFloat(baked[at++]));
                assertEquals(vertices[10*i+channel+1],Float.intBitsToFloat(baked[at++]));
            }
        }
        assertThrows(IllegalArgumentException.class,()->PrecisionWingModel.quadCorners(vertices,new int[]{0,1},6));
    }
}
