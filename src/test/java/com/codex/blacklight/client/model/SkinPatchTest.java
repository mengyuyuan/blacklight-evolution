package com.codex.blacklight.client.model;

import com.codex.blacklight.client.model.BlacklightPlayerModel.BakedVertex;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SkinPatchTest {
    private static BakedVertex v(float u, float nx, float w, float foot) {
        return new BakedVertex(3,4,5,nx,0,1,u,.75F,1,2,w,7,8,foot);
    }

    @Test void preservesSeamsWeightsAndFootOverrides() {
        var data = new SkinPatch(List.of(v(.25F,1,0,0),v(.5F,0,0,0),v(.5F,0,.5F,0),v(.5F,0,.5F,.9F)));
        assertEquals(3,data.positions.length);
        assertEquals(4,data.normals.length);
        assertEquals(data.corners[0],data.corners[4]);
        assertNotEquals(data.corners[1],data.corners[5]);
        assertNotEquals(data.corners[2],data.corners[6]);
        assertNotEquals(data.corners[4],data.corners[8]);
        assertNotEquals(data.corners[8],data.corners[12]);
    }

    @Test void aStackOfPixelsKeepsAllCornersButTransformsJustTwoEdgesPerRow() {
        var grid = new java.util.ArrayList<BakedVertex>();
        for (int row=0; row<12; row++) for (int i=0; i<4; i++) {
            int y = row+(i<2?1:0);
            grid.add(new BakedVertex(i==0||i==3?0:1,y,1,0,0,1,i/4F,y/12F,1,1,0,0,0,0));
        }
        var patch = new SkinPatch(grid);
        assertEquals(26,patch.positions.length);
        assertEquals(1,patch.normals.length);
        for(int i=0; i<grid.size(); i++) {
            var v=grid.get(i);
            int at=i*4;
            var p=patch.positions[patch.corners[at]/3];
            assertEquals(v.px,p.px);
            assertEquals(v.py,p.py);
            assertEquals(v.u,Float.intBitsToFloat(patch.corners[at+2]));
            assertEquals(v.v,Float.intBitsToFloat(patch.corners[at+3]));
        }
    }
    @Test void jacketDirectionsShareAcrossPanelsButRespectBlendsAndFeet() {
        var first=new SkinPatch(List.of(v(0,1,0,0),v(.5F,0,0,0),v(.9F,0,0,0),v(1,1,0,0)));
        var second=new SkinPatch(List.of(v(.5F,1,0,0),v(.5F,0,.5F,0),v(.5F,0,0,.9F),v(.8F,1,0,0)));
        var shared=SkinPatch.shareDirections(List.of(first,second));
        assertEquals(4,shared.length);
        assertEquals(first.normalSlots[0],second.normalSlots[0]);
        assertNotEquals(first.normalSlots[1],second.normalSlots[1]);
        assertNotEquals(first.normalSlots[1],second.normalSlots[2]);
        assertNotSame(first.xyz,second.xyz);
        assertNotSame(first.corners,second.corners);
    }

}
