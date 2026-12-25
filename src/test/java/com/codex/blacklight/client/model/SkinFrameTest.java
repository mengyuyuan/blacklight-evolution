package com.codex.blacklight.client.model;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkinFrameTest {
    @Test void neverReusesAnotherPoseEvenIfTheAnimationMutatesInPlace(){
        SkinFrame cache=new SkinFrame();
        Matrix4f[] joints={new Matrix4f(),new Matrix4f().translate(2,3,4)};
        long a=cache.begin(1,11,.25f,joints,true);
        assertNotEquals(0,a);
        assertEquals(a,cache.begin(1,11,.25f,joints,true));
        joints[1].translate(.0001f,0,0);
        long b=cache.begin(1,11,.25f,joints,true);
        assertNotEquals(a,b);
        long c=cache.begin(1,11,0,joints,true);
        assertNotEquals(b,c);
        long d=cache.begin(1,12,0,joints,true);
        assertNotEquals(c,d);
        long e=cache.begin(2,12,0,joints,true);
        assertNotEquals(d,e);
        assertEquals(0,cache.begin(2,12,0,joints,false));
        assertNotEquals(e,cache.begin(2,12,0,joints,true));
    }
    @Test void shadowUsesOnlyWeightedJointsWhileMainViewRetainsAttachments(){
        var frame=new SkinFrame();
        var pose=new Matrix4f[80];
        var bind=new Matrix4f[80];
        var skin=new Matrix4f[80];
        var normals=new org.joml.Matrix3f[80];
        for(int i=0;i<80;i++){
            pose[i]=new Matrix4f().translation(1,i,2).rotateY(i*.271F);
            bind[i]=new Matrix4f().scale(.6F,1.1F,-1.2F);
            skin[i]=new Matrix4f();
            normals[i]=new org.joml.Matrix3f();
            if(i%4==0)assertTrue(frame.include(i));
        }
        assertFalse(frame.include(68));
        frame.prepare(pose,bind,skin,normals,true);
        for(int i=0;i<80;i++){
            var combined=new Matrix4f(pose[i]).mul(bind[i]);
            assertEquals(i%4==0?combined:new Matrix4f(),skin[i]);
            var expected=i%4==0?new org.joml.Matrix3f(combined).invert().transpose():new org.joml.Matrix3f();
            assertEquals(expected,normals[i]);
        }
        assertTrue(frame.include(79));
        SkinFrame.prepareJoint(79,pose,bind,skin,normals);
        assertEquals(new Matrix4f(pose[79]).mul(bind[79]),skin[79]);
        frame.prepare(pose,bind,skin,normals,false);
        for(int i=0;i<80;i++)assertEquals(new Matrix4f(pose[i]).mul(bind[i]),skin[i]);
    }
}
