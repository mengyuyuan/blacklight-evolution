package com.codex.blacklight.combat;

import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.animation.NativeRootMotion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.combat.WeaponMove.*;
import static org.junit.jupiter.api.Assertions.*;

class HammerStrokeTest {
    private static Vec3 at(WeaponMove move,int tick) {
        return HammerStroke.tip(move,NativeRootMotion.weaponClock(tick,0,MotionLibrary.transition(move.id)));
    }
    private static int firstCrossing(WeaponMove move,double y) {
        for(int tick=move.start;tick<=move.end;tick++) {
            var a=at(move,tick-1);var b=at(move,tick);
            if(HammerStroke.descending(a,b)&&a.y>y&&b.y<=y+.012)return tick;
        }
        return -1;
    }
    @Test void fourTracksHaveThreeFallingStrokesAndOneRisingStroke() {
        for(var move:WeaponMove.values())if(HullImpact.brace(move)) {
            int expected=switch(move.uncharged()){
                case HAMMER_JAB -> 9;
                case HAMMER_COMBO_C -> -1;
                default -> 18;
            };
            assertEquals(expected,firstCrossing(move,0),move.id);
            assertEquals(HammerStroke.left(move),move.uncharged()==HAMMER_HOOK||move.uncharged()==HAMMER_COMBO_D);
        }
        assertTrue(at(HAMMER_JAB,8).y>1);
        assertTrue(at(HAMMER_JAB_CHARGED,9).z<at(HAMMER_JAB,9).z-.25);
        assertTrue(firstCrossing(HAMMER_JAB,-.55)>firstCrossing(HAMMER_JAB,0));
    }

    @Test void lowPointTracksTheScaledMeshAndPlantedHipsStayStill() {
        var rig=BlacklightSkeleton.get();
        for(var move:WeaponMove.values())if(HullImpact.brace(move)) {
            for(int tick=move.start-1;tick<=move.end+3;tick++){
                float seconds=NativeRootMotion.weaponClock(tick,0,MotionLibrary.transition(move.id));
                var pose=MotionLibrary.pose(move.id,seconds,false);
                var right=WeaponAttackScales.sample(move.id,seconds,false);
                var left=WeaponAttackScales.sample(move.id,seconds,true);
                var old=pose.copy();
                for(boolean l:new boolean[]{false,true}){
                    var scale=l?left:right;
                    var tip=HammerGroundPose.tip(pose,scale,l);
                    double low=HammerGroundPose.fist(pose,scale,l).stream().mapToDouble(v->v.y).min().orElseThrow();
                    assertEquals(low,tip.y,1e-5);
                }
                HammerGroundPose.stabilize(pose,right,left,.012F,.012F,.58F);
                for(var bone:new BlacklightSkeleton.Bone[]{rig.rootJoint,rig.legR,rig.legL})
                    assertTrue(rig.getBoundTransformFor(old,bone).equals(rig.getBoundTransformFor(pose,bone),.0001F));
                for(boolean l:new boolean[]{false,true}) {
                    var arm=l?"Arm_L":"Arm_R";
                    assertTrue(old.orElseEmpty(arm).translation().distance(pose.orElseEmpty(arm).translation())<.08,move.id);
                    assertTrue(HammerGroundPose.minimum(pose,l,l?left:right)>=.011,move.id);
                }
            }
        }
    }

    @Test void separateSupportHeightsAndAlternatingScalesDoNotLeakAcrossFrames() {
        var move=HAMMER_JAB_CHARGED;
        var seconds=NativeRootMotion.weaponClock(10,0,MotionLibrary.transition(move.id));
        var source=MotionLibrary.pose(move.id,seconds,false);
        var r=WeaponAttackScales.sample(move.id,seconds,false);
        var l=WeaponAttackScales.sample(move.id,seconds,true);
        var raw=HammerGroundPose.tip(source,r,false);
        var first=source.copy();
        HammerGroundPose.stabilize(first,r,l,.43F,Float.NEGATIVE_INFINITY,.58F);
        assertTrue(HammerGroundPose.minimum(first,false,r)>=.429F);
        var before=first.orElseEmpty("Arm_R").toMatrix();
        for(float level:new float[]{.51F,-.32F,.012F}) {
            var other=source.copy();
            var plain=WeaponAttackScales.Shape.IDENTITY;
            HammerGroundPose.stabilize(other,plain,l,-.32F,level,.58F);
            assertTrue(HammerGroundPose.minimum(other,false,plain)>=-.321F);
            assertTrue(HammerGroundPose.minimum(other,true,l)>=level-.001F);
        }
        var again=source.copy();
        HammerGroundPose.stabilize(again,r,l,.43F,Float.NEGATIVE_INFINITY,.58F);
        assertTrue(before.equals(again.orElseEmpty("Arm_R").toMatrix(),.00001F));
        assertEquals(raw,HammerGroundPose.tip(source,r,false));
        var overAir=source.copy();
        HammerGroundPose.stabilize(overAir,r,l,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,.58F);
        assertEquals(raw,HammerGroundPose.tip(overAir,r,false));
    }

    @Test void onlyRealTopFacesCatchTheFist() {
        var p=BlockPos.ZERO;
        var v=Vec3.ZERO;
        assertTrue(HammerStroke.top(new BlockHitResult(v,Direction.UP,p,false)));
        assertFalse(HammerStroke.top(new BlockHitResult(v,Direction.UP,p,true)));
        assertFalse(HammerStroke.top(BlockHitResult.miss(v,Direction.UP,p)));
        assertFalse(HammerStroke.top(new BlockHitResult(v,Direction.WEST,p,false)));
        assertFalse(HammerStroke.descending(v,v.add(0,.01,0)));
        assertTrue(HammerStroke.descending(v,v.add(0,-.01,0)));
        var low=new Vec3(0,-.25,-2);
        var feet=new Vec3(30,66,-4);
        assertEquals(0,HammerStroke.world(low,feet,0,1).distanceTo(feet.add(0,-.25,2)),.001);
        assertEquals(0,HammerStroke.world(low,feet,90,2).distanceTo(feet.add(-4,-.5,0)),.001);
    }
}
