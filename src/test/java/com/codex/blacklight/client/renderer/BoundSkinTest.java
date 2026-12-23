package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.renderer.AdaptiveRagdoll.Vertex;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BoundSkinTest {
    private final Object whole=new Object(), joint=new Object(), alias=new Object();
    private final Vec3 origin=new Vec3(23000000,31,-5100000);

    private BoundSkin skin(){
        var aliases=new IdentityHashMap<Object,Object>();
        aliases.put(alias,joint);
        return new BoundSkin(aliases,whole,new Matrix4f(),new Matrix3f(),origin);
    }

    private static void face(VertexPage page,Object key,float x,int light){
        for(int j=0;j<4;j++)page.add(key,x,j&1,j>>1,1,0,0,0,1,-1,0,light);
    }

    @Test void failedCutsKeepFacesAndRepeatedCutsOnlyRetireEachOriginalOnce(){
        var first=VertexPage.acquire();
        var second=VertexPage.acquire();
        try{
            face(first,alias,0,5);
            face(first,whole,0,6);
            face(first,joint,6,7);
            face(second,joint,0,8);
            var skin=skin();
            assertTrue(skin.add(first,null,true));
            assertTrue(skin.add(second,null,true));
            var hits=new ArrayList<Vertex>();
            skin.select(joint,origin,.01,hits);
            assertEquals(8,hits.size());
            assertSame(joint,hits.get(0).key);
            assertEquals(5,hits.get(0).light);
            assertEquals(8,hits.get(4).light);
            assertEquals(16,skin.size());
            hits.clear();
            skin.select(joint,origin.add(6,0,0),.01,hits);
            skin.commit();
            assertEquals(4,hits.size());
            assertEquals(7,hits.get(0).light);
            assertEquals(12,skin.size());
            hits.clear();
            skin.select(joint,origin,100,hits);
            skin.commit();
            assertEquals(8,hits.size());
            assertEquals(4,skin.size());
            assertFalse(first.removed(4));
            assertTrue(second.removed(0));
            assertEquals(0,first.faceDistance(4,origin.add(0,.2,.9)));
        }finally{second.release();first.release();}
    }

    @Test void incompleteUnboundOrInvalidCoordinatesUseTheOriginalCapture(){
        var page=VertexPage.acquire();
        try{
            face(page,null,0,6);
            assertFalse(skin().add(page,null,true));
            assertTrue(skin().add(page,null,false));
            page.add(joint,0,0,0,0,0,0,1,1,-1,0,9);
            assertFalse(skin().add(page,null,false));
            for(float x:new float[]{Float.NaN,Float.POSITIVE_INFINITY,257}){
                page.clear();
                face(page,joint,x,5);
                assertFalse(skin().add(page,null,true));
            }
        }finally{page.release();}
    }

    @Test void transformedDistanceMatchesTheFullSkinAtWorldBoundaries(){
        var page=VertexPage.acquire();
        try{
            var inverse=new Matrix4f().rotateXYZ(.16F,-.24F,.5F).translate(6,1,-17);
            var normals=new Matrix3f(inverse);
            var tmp=new Vector3f();
            var skin=new ArrayList<Vertex>();
            for(int i=0;i<128;i++)face(page,joint,.04F*i,7);
            assertTrue(page.prepareLive(inverse,origin,true,tmp));
            for(int i=0;i<page.size();i++)skin.add(page.project(null,i,joint,inverse,normals,origin,tmp));
            for(int i=0;i<page.size();i+=4){
                var point=origin.add(11,.2*i,-10);
                assertEquals(CombatSurfaceWounds.faceDistance(skin,i,point),page.faceDistance(i,point));
            }
        }finally{page.release();}
    }
}
