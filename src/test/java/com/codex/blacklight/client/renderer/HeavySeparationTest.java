package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.HeavyConsumeMove;
import com.codex.blacklight.combat.HunterConsume;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static com.codex.blacklight.combat.HeavyConsumeMove.*;
import static org.junit.jupiter.api.Assertions.*;

class HeavySeparationTest {
    private static final Vector3f CENTER = new Vector3f(0,1.15F,0);
    private static final Vector3f CHEST = new Vector3f(0,1.28F,-2.1F);

    private static Vector3f point(float x,float y,float z,float yaw) {
        return new Vector3f(x,y,z).rotateY((float)Math.toRadians(-yaw));
    }

    private HeavySeparation at(HeavyConsumeMove move, float tick, float yaw, boolean broad,
                               boolean contact, boolean swap) {
        var left = point(.48F,1.42F,-1.14F,yaw);
        var right = point(-.26F,1.24F,-1.15F,yaw);
        var trace = new HeavyContact();
        var wound = point(-.15F,1.26F,-.66F,yaw);
        var forward = point(0,0,1,yaw);
        var slide = point(1,-.66F,0,yaw);
        if (contact && tick >= 13.4F)
            trace.attach(move,0,13.4F,wound,forward,slide,left,right,0);
        if (contact && tick >= 30)
            trace.attach(move,1,30,wound,forward,slide,left,right,0);
        var shell = new HeavySeparation(trace,move,tick,yaw,2.85F,
                new Vector3f(1,0,0),new Vector3f(0,1,0),new Vector3f(0,0,1),new Vector3f(),
                swap?right:left,swap?left:right,point(0,1.28F,-2.1F,yaw),broad);
        shell.prepare(CENTER);
        for (int pass=0; pass<2; pass++) {
            for(int i=0; i<8; i++) {
                var corner=point((i&1)==0?-.85F:.85F,(i&2)==0?0:2.48F,(i&4)==0?-.68F:.68F,yaw);
                int side = shell.split() && new Vector3f(corner).sub(shell.pin).dot(shell.normal)>=0 ? 1 : 0;
                if (pass==0) shell.weigh(corner,side); else shell.support(corner,side);
            }
            if(pass==0) shell.release();
        }
        return shell;
    }

    private HeavySeparation at(HeavyConsumeMove m,float t) {
        return at(m,t,0,true,true,false);
    }

    @Test void liftingOrSlicingCannotRaiseTheFloor() {
        for(var m:values()) {
            assertFalse(HeavySeparation.floorImpact(m,0));
            assertEquals(m==CRUSH||m==PRESS||m==VAULT,HeavySeparation.floorImpact(m,1));
            assertFalse(HeavySeparation.floorImpact(m,2));
        }
    }

    @Test void theReturnCarriesVolumeAndLeavesALaggingEnd() {
        for (var m:values()) {
            var f=at(m,44);
            for(int d=0;d<f.count();d++){
                var pin=f.position(f.pin,d,new Vector3f());
                var far=f.position(new Vector3f(.45F,2.6F,1.38F),d,new Vector3f());
                assertTrue(far.distance(pin)>.38F,m.name());
                assertTrue(far.distance(CHEST)>pin.distance(CHEST),m.name());
            }
        }
    }

    @Test void sourceCuesStillReserveTimeForTheDraw() {
        assertEquals(35F,CRUSH.separationTick(),.001F);
        assertEquals(40F,LASH.separationTick(),.001F);
        assertEquals(88F,PRESS.frame(PRESS.separationTick()),.001F);
        for (var move : values()) {
            assertTrue(move.separationTick()>30 && move.separationTick()<=HunterConsume.COMPLETE_TICKS-10);
        }
    }

    @Test void cutRequiresASecondContactAndStartsAtTheActualBarycentricSite() {
        for (var move : values()) {
            assertFalse(at(move,30).split());
            assertFalse(at(move,39,0,false,false,false).split());
            var late=at(move,36);
            boolean bladesOrPulls=move==ORIGINAL||move==RAKE||move==LASH||move==BIND||move==FLURRY;
            assertEquals(bladesOrPulls,late.split(),move.name());
            assertEquals(new Vector3f(-.15F,1.26F,-.66F),late.pin);
            if (bladesOrPulls) {
                assertEquals(1,late.normal.length(),.0001);
                assertTrue(late.position(late.pin,0,new Vector3f()).distance(
                        late.position(late.pin,1,new Vector3f()))>.24,move.name());
                assertNotEquals(at(move,42).flow(0),at(move,42).flow(1));
            }
        }
    }

    @Test void oppositeEndRemainsAttachedWhileTheTearStartsAtTheWeapon() {
        var shell = at(ORIGINAL,31.2F);
        var a=new Vector3f();
        var b=new Vector3f();
        assertTrue(shell.position(shell.pin,0,a).distance(shell.position(shell.pin,1,b))>.025);
        var back = new Vector3f(-1.2F,1,2.2F);
        assertEquals(0,shell.position(back,0,a).distance(shell.position(back,1,b)),1e-5);
    }

    @Test void plantedFootStaysPutDuringTheBluntBlowAndTorsoResponds() {
        for (var move : new HeavyConsumeMove[]{KNEE,CRUSH,VAULT,PRESS}) {
            var impact=at(move,31.15F);
            var moving=impact.position(impact.pin,0,new Vector3f());
            if(move==CRUSH)assertTrue(moving.y<impact.pin.y-.20F);
            if(move==KNEE)assertTrue(moving.y>impact.pin.y+.10F);
            assertTrue(moving.distance(impact.pin)>.09F);
            assertFalse(impact.split());
            var foot=new Vector3f(.25F,0,.4F);
            assertEquals(foot,impact.position(foot,0,new Vector3f()));
        }
    }

    @Test void rotatingTheAttackRotatesThePlaneAndCrossingArmsDoesNotFlipIt() {
        for(var move:values()){
            var a=at(move,37,0,true,true,false);
            var b=at(move,37,90,true,true,false);
            var c=at(move,37,0,true,true,true);
            assertEquals(-a.normal.z,b.normal.x,.0005);
            assertEquals(a.normal.x,b.normal.z,.0005);
            assertEquals(a.normal,c.normal);
        }
    }

    @Test void lastDrawNarrowsAcrossTheBodyBeforeTheTailLeaves() {
        for (var move:values()) {
            var f=at(move,48);
            for (int d=0;d<f.count();d++) {
                var center = new Vector3f(f.pin);
                var a=f.position(new Vector3f(center).add(-.4F,0,0),d,new Vector3f());
                var b=f.position(new Vector3f(center).add(.4F,0,0),d,new Vector3f());
                assertTrue(a.distance(b)<.095F,move.name());
            }
        }
    }

    @Test void grazingPlaneKeepsTheSurvivingEnvelopeFiniteOnEitherSide() {
        for(int side=0;side<2;side++){
            var trace = new HeavyContact();
            trace.attach(RAKE,1,30,CENTER,new Vector3f(0,0,1),new Vector3f(1,0,0),CENTER,CHEST,0);
            var f = new HeavySeparation(trace,RAKE,45,0,2.9F,new Vector3f(1,0,0),
                    new Vector3f(0,1,0),new Vector3f(0,0,1),new Vector3f(),CENTER,CHEST,CHEST,false);
            f.prepare(CENTER);
            for (int i=0;i<4;i++) f.weigh(new Vector3f(.3F,1,(float)i*.3F),side);
            f.release();
            assertEquals(1,f.count());
            assertTrue(f.position(CENTER,0,new Vector3f()).isFinite());
        }
    }

    @Test void loadedClawFollowsTheAssignedHandWithoutChangingTheSurfaceNormal() {
        var a=at(RAKE,37);
        var crossed=at(RAKE,37,0,true,true,true);
        assertTrue(a.split());
        assertEquals(a.handPart(true),crossed.handPart(true));
        assertNotEquals(a.handPart(true),a.handPart(false));
        assertEquals(a.normal,crossed.normal);
        assertTrue(Math.abs(a.normal.y)<.32F);
        var p=a.position(a.pin,a.handPart(true),new Vector3f());
        var q=crossed.position(crossed.pin,crossed.handPart(true),new Vector3f());
        assertTrue(p.distance(q)>.05F);
    }

    @Test void allPathsAreFiniteAndReturnExactlyToTheChestEvenOnAMissedSample() {
        for (var move:values()) for (boolean contact:new boolean[]{true,false})
            for (float t = 9; t<=50; t+=.5F) {
                var f=at(move,t,0,false,contact,false);
                for(int d=0;d<f.count();d++) {
                    var p=new Vector3f(.6F,0,1.2F);
                    var a=f.position(p,d,new Vector3f());
                    assertTrue(a.isFinite()&&a.y>=-.0001F);
                    assertEquals(a,f.position(p,d,p));
                    assertTrue(f.spin(d).isFinite());
                    assertEquals(1,f.spin(d).lengthSquared(),.0001);
                    if(t==50)assertEquals(CHEST,a);
                }
            }
    }
}
