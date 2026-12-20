package com.codex.blacklight.movement;

import com.codex.blacklight.animation.LandingMotionPolicy;
import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.animation.PlayerAction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class TraversalChainTest {
    private static final WallTraversal.Input RUN=new WallTraversal.Input(1,0,true,false,false);
    private static final WallTraversal.Surface OPEN=new WallTraversal.Surface(false,false,false,0,0,0);
    private static final WallTraversal.Surface RAIL=new WallTraversal.Surface(true,true,false,0,-1,-1,true,true,1.5,0,true);
    private static double vault(WallTraversal wall,double speed){
        double y=0,peak=0;
        for(int i=0;i<12;i++){
            var frame=wall.tick(RUN,i==0?RAIL:OPEN,y,speed,.36,1);
            if(!frame.handled())break;
            y+=frame.y();peak=Math.max(peak,frame.z());
        }
        assertFalse(wall.attached());return peak;
    }
    @Test void landingUsesTheLastTwoRealStepsInsteadOfPostCollisionFriction(){
        var s=new MovementState();
        var start=new net.minecraft.world.phys.Vec3(0,102,0);
        var slowed=new net.minecraft.world.phys.Vec3(.12,0,0);
        s.approach(1,start,false);
        s.approach(2,start.add(.6,-.55,.2),false);
        s.approach(3,start.add(1.1,-1,.4),true);
        assertEquals(.55,s.landingTravel(slowed).x,.001);
        assertEquals(.2,s.landingTravel(slowed).z,.001);
        s.approach(4,start,true);
        assertEquals(slowed,s.landingTravel(slowed));
    }
    @Test void teleportTickGapAndResetAllDiscardLandingSamples(){
        var start=new net.minecraft.world.phys.Vec3(0,102,0);
        for(int reason=0;reason<3;reason++){
            var s=new MovementState();
            s.approach(1,start,false);s.approach(2,start.add(.8,0,0),false);
            if(reason==0)s.reset();
            s.approach(reason==1?6:3,start.add(reason==2?16:1.5,-1,0),true);
            assertEquals(start,s.landingTravel(start));
        }
    }
    @Test void consecutiveRailsKeepExitVelocityButDoNotAccelerate(){
        var wall=new WallTraversal();
        assertEquals(.79,vault(wall,.79),.001);
        for(int n=0;n<5;n++)wall.tick(RUN,OPEN,0,.25,.36,1);
        assertEquals(.79,vault(wall,.25),.001);
    }
    @Test void canceledOrExpiredRouteCannotStoreMomentum(){
        for(int pause:new int[]{0,14}){
            var wall=new WallTraversal();vault(wall,.8);
            for(int n=0;n<4+pause;n++)wall.tick(n==0&&pause==0?new WallTraversal.Input(0,0,false,false,false):RUN,OPEN,0,.2,.36,1);
            assertEquals(.62,vault(wall,.2),.001);
        }
    }
    @Test void landingRequiresSpeedSupportAndIntent(){
        for(var strength:LandingImpact.Strength.values()){
            assertEquals(strength==LandingImpact.Strength.LIGHT||strength==LandingImpact.Strength.HEAVY,
                    LandingMotionPolicy.movingRoll(strength,.51,true,true));
            assertFalse(LandingMotionPolicy.movingRoll(strength,.44,true,true));
            assertFalse(LandingMotionPolicy.movingRoll(strength,1,false,true));
            assertFalse(LandingMotionPolicy.movingRoll(strength,1,true,false));
        }
        assertFalse(LandingMotionPolicy.movingRoll(LandingImpact.profile(36,.08).strength(),1,true,true));
    }
    @Test void landingAndDodgeShareOnlyTheMotion(){
        String id=LandingMotionPolicy.ROLL;
        assertNotEquals(MotionLibrary.resolve(PlayerAction.TACTICAL_HOP),id);
        assertSame(MotionLibrary.clip("basic_dodge_roll"),MotionLibrary.clip(id));
        assertFalse(LandingMotionPolicy.shouldRelease(id,.31F,true,true));
        assertTrue(LandingMotionPolicy.shouldRelease(id,.12F,false,true));
        assertTrue(LandingMotionPolicy.shouldRelease(id,.66F,true,false));
        assertEquals(0,LandingMotionPolicy.rollBlend(0));
        assertEquals(1,LandingMotionPolicy.rollBlend(.35F));
        assertEquals(0,LandingMotionPolicy.rollBlend(.65F));
    }
}
