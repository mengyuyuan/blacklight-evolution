package com.codex.blacklight.military.vehicle;

import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BoardingReachTest {
    private static final Vec3 LOOK=new Vec3(0,0,1);

    @Test void coverTankCornersSidesAndRearWithoutCentreGate() {
        for(double side:new double[]{-1,1}){
            for(Vec3 eye:new Vec3[]{new Vec3(side*5.8,1.6,3.2),new Vec3(0,1.7,side*7.9),
                    new Vec3(4.2,1.3,side*6.8),new Vec3(.2,5.6,side*3.9)}){
                Vec3 delta=BoardingReach.chassis(eye,4,2.4,8).subtract(eye);
                assertTrue(BoardingReach.within(delta));
                assertTrue(Double.isFinite(BoardingReach.score(delta.normalize(),delta,eye.scale(-1))));
            }
        }
        Vec3 far=new Vec3(0,1.5,9);
        assertFalse(BoardingReach.within(BoardingReach.chassis(far,4,2.4,8).subtract(far)));
    }
    @Test void graceNarrowsWithDistanceAndRejectsTargetsBehind() {
        Vec3 side=new Vec3(.8,0,.25),rear=new Vec3(0,0,-1);
        assertTrue(Double.isFinite(BoardingReach.score(LOOK,side,side.scale(3))));
        assertFalse(Double.isFinite(BoardingReach.score(LOOK,side.scale(4),side.scale(6))));
        assertFalse(Double.isFinite(BoardingReach.score(LOOK,rear,rear.scale(2))));
        assertFalse(Double.isFinite(BoardingReach.score(LOOK,LOOK.scale(4.26),LOOK.scale(6))));
    }

    @Test void catchesStayWithinServerPassageSteps() {
        var actor=UUID.randomUUID();var driver=UUID.randomUUID();
        for(String kind:new String[]{"tank","apc","truck","air"}){
            Vec3[] starts=kind.equals("air")
                    ?new Vec3[]{new Vec3(-.1,-4.8,0),new Vec3(1,-3,1.8),new Vec3(-4.8,.4,-2),new Vec3(1,-1,-6)}
                    :new Vec3[]{new Vec3(0,0,-7.25),new Vec3(5.2,0,-2.6),new Vec3(-4.5,0,4.7),new Vec3(0,4,1)};
            for(Vec3 start:starts){
                var b=(kind.equals("air")?VehicleBoarding.air(actor,driver,start,1)
                        :VehicleBoarding.ground(actor,driver,kind,start,Vec3.ZERO,0,1)).awaitTakeover();
                Vec3 prev=start;
                for(int t=0;t<=b.catchAt();t++){
                    var at=BoardingPath.actor(b,t);
                    assertTrue(at.distanceTo(prev)<=3.5,kind+" "+start+" t="+t+" delta="+at.distanceTo(prev));
                    prev=at;
                }
            }
        }
    }
}
