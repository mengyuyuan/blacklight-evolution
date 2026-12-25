package com.codex.blacklight.combat;

import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.power.PowerForm;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlungeSupportTest {
    @Test void bladeEdgeReachesTheContactPlaneAndTheHipsStayOverIt(){
        float impact=LocalWeaponMotion.find("blade_dive").orElseThrow().landing().orElseThrow().impactTime();
        var rig=BlacklightSkeleton.get();
        for(float t:new float[]{impact,impact+.05F,impact+.15F}){
            var pose=MotionLibrary.pose("blade_dive",t,false);
            var joints=rig.getPoseMatrices(pose);
            var scale=WeaponAttackScales.sample("blade_dive",t,false);
            float low=Float.POSITIVE_INFINITY;
            for(var face:WeaponCutContact.geometry(PowerForm.BLADE)){
                var transform=joints[rig.searchJointByName(face.bone()).getId()];
                for(var p:List.of(face.a(),face.b(),face.c())){
                    var q=WeaponCutContact.surface(p,PowerForm.BLADE,face.bone(),scale);
                    var world=transform.transformPosition(new Vector3f((float)q.x,(float)q.y,(float)q.z));
                    low=Math.min(low,world.y);
                }
            }
            assertTrue(low>=-.11F && low<=.04F,"edge "+low);
            float hip=joints[rig.rootJoint().getId()].m31();
            assertTrue(hip>.18F && hip<.47F);
        }
        for(String k:List.of("blade_dive_charge","blade_dive")){
            var pose=MotionLibrary.pose(k,.66F,false);
            float hip=rig.getBoundTransformFor(pose,rig.rootJoint()).m31();
            assertTrue(hip>.64F && hip<.95F);
        }
    }

    @Test void hammerLoadsTheKnuckleWithoutBuryingTheTorso(){
        var rig=BlacklightSkeleton.get();
        float t=LocalWeaponMotion.find("hammer_drop").orElseThrow().landing().orElseThrow().impactTime();
        for(float dt:new float[]{0,.05F,.10F,.20F,.55F}){
            var p=MotionLibrary.pose("hammer_drop",t+dt,false);
            float min=HammerGroundPose.minimum(p,false,WeaponAttackScales.sample("hammer_drop",t+dt,false));
            assertTrue(min>-.125F && min<.06F,"hammer "+min);
            assertTrue(rig.getBoundTransformFor(p,rig.head).m31()>.24F);
        }
        for(float recovery:new float[]{3.1F,3.2F,3.45F,3.6F,3.73F}){
            var p=MotionLibrary.pose("hammer_drop",recovery,false);
            assertTrue(rig.getBoundTransformFor(p,rig.head).isFinite());
            assertTrue(rig.getBoundTransformFor(p,rig.rootJoint()).m31()<.81F);
        }
    }

    @Test void supportDoesNotBridgeAnEmptyGapOrAPlateBesideTheFoot(){
        var plate=ExternalHull.axisBox(new AABB(-.8,0,-2,.8,4.05,2));
        var panels=List.of(plate);
        var on=HullImpact.footing(panels,new Vec3(.21,4.0625,.07),.30);
        assertNotNull(on);
        assertEquals(4.05,on.y,.0001);
        assertNull(HullImpact.footing(panels,new Vec3(.21,4.19,.07),.30));
        assertNull(HullImpact.footing(panels,new Vec3(1.18,4.1,.07),.30));
        assertNull(HullImpact.footing(panels,new Vec3(0,2,0),.30));
        assertNull(HullImpact.footing(panels,new Vec3(0,-.01,0),.30));
    }

    @Test void recoveryLeavesEveryTrailingCutAndHasTimeForARecoil(){
        for(var move:List.of(WeaponMove.BLADE_DIVE,WeaponMove.HAMMER_DROP,WeaponMove.AIR_GROUND_POUND)){
            int link=AirDescent.followThrough(move);
            assertTrue(link>=move.end+4 && link<move.duration);
            assertTrue(link-move.start<=14);
        }
    }
}
