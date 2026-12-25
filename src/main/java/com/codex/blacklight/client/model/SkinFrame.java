package com.codex.blacklight.client.model;

import org.joml.Matrix4f;
import org.joml.Matrix3f;

/** One model, one actor and one render frame. Never assumes a shadow camera has the main view matrix. */
final class SkinFrame {
    private long frame, generation;
    private int actor;
    private float foot;
    private Matrix4f[] snapshot;
    private boolean valid;
    private final java.util.BitSet weighted=new java.util.BitSet();

    boolean include(int joint){
        if(weighted.get(joint))return false;
        weighted.set(joint);
        return true;
    }

    /** Skin normals are only consumed by weighted vertices. Unweighted positions are needed
     * for main-view effects, including those following a third-person shadow pass. */
    void prepare(Matrix4f[] pose,Matrix4f[] bind,Matrix4f[] skin,Matrix3f[] normals,boolean shadowOnly){
        for(int i=0;i<pose.length;i++){
            if(weighted.get(i))prepareJoint(i,pose,bind,skin,normals);
            else if(!shadowOnly)skin[i].set(pose[i]).mul(bind[i]);
        }
    }

    static void prepareJoint(int i,Matrix4f[] pose,Matrix4f[] bind,Matrix4f[] skin,Matrix3f[] normals){
        skin[i].set(pose[i]).mul(bind[i]);
        normals[i].set(skin[i]).invert().transpose();
    }

    long begin(long stamp,int actorId,float footWeight,Matrix4f[] joints,boolean enabled) {
        if (!enabled) { valid=false; return 0; }
        if (valid && stamp==frame && actorId==actor && footWeight==foot && same(joints)) return generation;
        frame=stamp;
        actor=actorId;
        foot=footWeight;
        if (snapshot==null || snapshot.length!=joints.length) {
            snapshot=new Matrix4f[joints.length];
            for(int i=0;i<snapshot.length;i++) snapshot[i]=new Matrix4f();
        }
        for(int i=0;i<snapshot.length;i++) snapshot[i].set(joints[i]);
        valid=true;
        return ++generation;
    }
    private boolean same(Matrix4f[] joints) {
        if (joints.length!=snapshot.length) return false;
        for (int i=0;i<joints.length;i++) if (!snapshot[i].equals(joints[i])) return false;
        return true;
    }
}
