package com.codex.blacklight.client;

import com.codex.blacklight.military.vehicle.VehicleBoarding;
import java.util.UUID;
import net.minecraft.util.Mth;

/** Button edges belong to one attachment. An attack from outside cannot confirm a takeover. */
final class BoardingInput {
    record Sample(boolean takeover,boolean leap,boolean faceControls,int pullId) {}

    private UUID host,tapHost;
    private long began,tapBegan,tapAt;
    private float yaw,pitch;
    private int queued,pullId;
    private boolean useDown,jumpDown,canFace;

    void reset(){host=tapHost=null;queued=pullId=0;}

    /** Outside, ordinary use is reserved for riding and cargo. Hostile crew leave use to combat. */
    static boolean ordinaryUse(boolean prototype,boolean hostileCrew,boolean inspectingCargo){
        return !prototype||!hostileCrew||inspectingCargo;
    }

    /** Capture press and release between two client ticks. Only a press made on a stable
     * grip may be queued. In particular, vanilla's repeated item-use callbacks are not edges. */
    void useEdge(VehicleBoarding b,UUID vehicle,long now,boolean down){
        if(vehicle.equals(host)&&began==b.began()){
            if(useDown==down)return;
            useDown=down;
        }
        if(down&&b.gripReady(now)){
            // Multiple clicks may land in one slow render frame. Carry each
            // press across the next few ticks, never the held key itself.
            boolean same=vehicle.equals(tapHost)&&tapBegan==b.began()&&now>=tapAt&&now-tapAt<=6;
            queued=b.tank()&&same?Math.min(6,queued+1):1;
            tapHost=vehicle;tapBegan=b.began();tapAt=now;
        }
    }

    Sample sample(VehicleBoarding b,UUID vehicle,long now,boolean menu,boolean use,boolean jump,
                  float viewYaw,float viewPitch,boolean firstPerson) {
        if(!vehicle.equals(host)||began!=b.began()){
            host=vehicle;began=b.began();useDown=use;jumpDown=jump;
            pullId=b.pulls();
            yaw=viewYaw;pitch=viewPitch;canFace=firstPerson;
        }
        int tick=b.tick(now);
        boolean leap=!menu&&jump&&!jumpDown&&(b.awaitingTakeover()||b.canLeap(tick));
        boolean active=!menu&&!leap&&b.gripReady(now);
        if(!active||!vehicle.equals(tapHost)||began!=tapBegan||now<tapAt||now-tapAt>(b.tank()?6:3))queued=0;
        boolean takeover=active&&(queued>0||use&&!useDown);
        if(queued>0)queued--;
        if(queued==0)tapHost=null;
        int id=takeover&&b.tank()?++pullId:0;
        useDown=use;jumpDown=jump;

        // Establish one new neutral at entry only if the user has left the view alone.
        // From then on, every mouse delta goes to the actual seat camera, even during the blend.
        if(menu||!firstPerson||b.departing()||Math.abs(Mth.wrapDegrees(viewYaw-yaw))>.3f
                ||Math.abs(viewPitch-pitch)>.3f)canFace=false;
        boolean face=canFace&&tick>=b.entryStart();
        if(face)canFace=false;
        return new Sample(takeover,leap,face,id);
    }
}
