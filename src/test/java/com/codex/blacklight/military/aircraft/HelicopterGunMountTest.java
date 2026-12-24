package com.codex.blacklight.military.aircraft;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static com.codex.blacklight.military.aircraft.HelicopterArmament.*;
import static org.junit.jupiter.api.Assertions.*;

class HelicopterGunMountTest {
    private static final Frame LEVEL = new Frame(Vec3.ZERO,0,0,0,0);

    @Test void rearCameraDoesNotFlipOrFireThroughCabin() {
        var gun = new Aim(0,0);
        for(float yaw : new float[]{95,130,169,179.95F,-179.95F,-151,-94}) {
            var target = direction(yaw,0).scale(50);
            for(int step=0;step<10;step++) {
                Aim next = traverse(gun,LEVEL.bearing(target),true);
                assertTrue(inside(next));
                assertTrue(Math.abs(next.yaw()-gun.yaw())<=16.001);
                assertEquals(Sight.BLOCKED,LEVEL.sight(next,target));
                gun = next;
            }
            if(Math.abs(yaw)>179)assertEquals(0,gun.yaw(),.06);
        }
        assertEquals(Sight.BLOCKED,LEVEL.sight(gun,direction(0,-40).scale(20)));
        assertEquals(Sight.BLOCKED,LEVEL.sight(new Aim(179,0),direction(179,0).scale(20)));
        assertEquals(Sight.BLOCKED,LEVEL.sight(gun,new Vec3(Double.NaN,0,0)));
        assertEquals(Sight.BLOCKED,LEVEL.sight(gun,new Vec3(0,0,.5)));
    }

    @Test void traverseBackToFrontWithholdsShotUntilAlignedAndStillHitsDirectlyBelow() {
        var gun = new Aim(-TRAVERSE,0);
        Vec3 target = direction(47.4F,6.45F).scale(60);
        assertEquals(Sight.SLEWING,LEVEL.sight(gun,target));
        for(int tick=0;tick<10;tick++)gun=traverse(gun,LEVEL.bearing(target),true);
        assertEquals(Sight.READY,LEVEL.sight(gun,target));
        Vec3 below = new Vec3(0,-12,0).subtract(GUN);
        for(int tick=0;tick<10;tick++)gun=traverse(gun,LEVEL.bearing(below),true);
        assertEquals(0,gun.yaw(),1e-4);
        assertTrue(gun.pitch()>90 && gun.pitch()<=DEPRESS);
        assertEquals(Sight.READY,LEVEL.sight(gun,below));
        assertEquals(1,below.normalize().dot(LEVEL.barrel(gun)),1e-8);
        for(int tick=0;tick<55;tick++)gun=traverse(gun,new Aim(85,87),false);
        assertEquals(new Aim(55,65),gun,"AI engagement stops stay independent of the pilot");
    }

    @Test void realBoreTracksBankPitchTravelAndSuspensionInBodyOrder() {
        for(float heading : new float[]{-178,-45,0,113})for(float bank : new float[]{-14,10})
            for(float pitch : new float[]{RAISE,40,90,104,DEPRESS})for(float yaw : new float[]{-TRAVERSE,0,TRAVERSE}) {
                var frame=new Frame(new Vec3(-28400,256,43500),heading,bank,.053F,-.072F);
                var gun=new Aim(yaw,pitch);
                var m=new Matrix4f().rotateY(rad(heading)).rotateZ(rad(bank)).translate(0,frame.heave(),0)
                        .rotateX(frame.nose()).translate((float)GUN.x,(float)GUN.y,(float)GUN.z)
                        .rotateY(rad(yaw)).rotateX(rad(pitch));
                var tip=m.transformPosition(new Vector3f(0,0,(float)BARREL_LENGTH));
                Vec3 rendered=frame.origin().add(tip.x,tip.y,tip.z);
                Vec3 actual=frame.point(GUN).add(frame.barrel(gun).scale(BARREL_LENGTH));
                assertTrue(rendered.distanceTo(actual)<5e-6);
                var delta=frame.barrel(gun).scale(50);
                var solved=manualGoal(frame.bearing(delta));
                assertEquals(1,frame.barrel(solved).dot(delta.normalize()),1e-8);
                assertEquals(Sight.READY,frame.sight(solved,delta));
            }
    }
    private static float rad(float degrees){return (float)Math.toRadians(degrees);}

    /** Bounding cylinder covers every drum spin and the full recoil stroke. */
    private record Sleeve(double near,double far,double radius) {
        AABB sweptBox(Vec3 axis){
            double x=radius*Math.sqrt(Math.max(0,1-axis.x*axis.x));
            double y=radius*Math.sqrt(Math.max(0,1-axis.y*axis.y));
            double z=radius*Math.sqrt(Math.max(0,1-axis.z*axis.z));
            return new AABB(GUN.add(axis.scale(near)),GUN.add(axis.scale(far))).inflate(x,y,z);
        }
    }
    @Test void actualAuthoredDrumClearsCradleSearchlightAndCabinAcrossStops() throws Exception {
        var recoil=new HelicopterMotion();
        recoil.cannonShot();
        List<Sleeve> drum=new ArrayList<>();
        List<AABB> fixed=new ArrayList<>();
        var names=List.of("chin_gun_mount","chin_turret_base","nose_lower","nose_tip","searchlight_body","searchlight_lens","belly","front_gear_strut");
        try(var in=getClass().getResourceAsStream("/assets/blacklight/military/helicopter-model.json")) {
            assertNotNull(in);
            var doc=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            var pivot=doc.getAsJsonObject("bones").getAsJsonArray("gun");
            assertEquals(GUN,new Vec3(pivot.get(0).getAsDouble(),pivot.get(1).getAsDouble(),pivot.get(2).getAsDouble()));
            for(var raw:doc.getAsJsonArray("parts")){
                var p=raw.getAsJsonObject();
                var name=p.get("name").getAsString();
                var b=p.getAsJsonArray("box");
                double x=b.get(0).getAsDouble()/16,y=b.get(1).getAsDouble()/16,z=b.get(2).getAsDouble()/16;
                double X=x+b.get(3).getAsDouble()/16,Y=y+b.get(4).getAsDouble()/16,Z=z+b.get(5).getAsDouble()/16;
                if(names.contains(name)){
                    assertEquals("body",p.get("parent").getAsString());
                    assertFalse(p.has("rotation"));
                    fixed.add(new AABB(x,y,z,X,Y,Z).inflate(.002));
                }
                if(name.startsWith("gun_barrel_")||name.equals("gun_band")||name.equals("gun_flange")||name.equals("gun_forward_collar")){
                    assertEquals("gun",p.get("parent").getAsString());
                    if(name.startsWith("gun_barrel_"))assertEquals(BARREL_LENGTH,Z,1e-6);
                    double radius=Math.hypot(Math.max(Math.abs(x),Math.abs(X)),Math.max(Math.abs(y),Math.abs(Y)));
                    drum.add(new Sleeve(z-recoil.recoil()/16,Z,radius));
                }
            }
        }
        assertEquals(names.size(),fixed.size());
        assertEquals(9,drum.size());
        for(float yaw=-TRAVERSE;yaw<=TRAVERSE;yaw++)for(float pitch=RAISE;pitch<=DEPRESS;pitch++){
            var axis=direction(yaw,pitch);
            for(var tube:drum){
                var swept=tube.sweptBox(axis);
                for(var part:fixed)if(swept.intersects(part))fail("Gun intersects fixed hull at "+yaw+", "+pitch+" near "+part);
            }
        }
    }
}
