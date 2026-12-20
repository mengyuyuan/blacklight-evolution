package com.codex.blacklight.client.model;

import java.util.Arrays;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CarapaceTest {
    private static final List<String> JOINTS=List.of("Head","Chest","Torso","Arm_R","Arm_L","Hand_R","Hand_L",
            "Thigh_R","Thigh_L","Leg_R","Leg_L");

    @Test void helmetKeepsAFlatTopAndFullWidthJaw(){
        var corners=new Vector3f[8];
        for(int i=0;i<8;i++){
            corners[i]=new Vector3f((i&1)==0?-.225F:.225F,(i&2)==0?.014F:.514F,(i&4)==0?-.225F:.225F);
        }
        Carapace.shape("Head core",corners);
        for(int i=0;i<8;i++){
            var p=corners[i];
            assertEquals(.225F*1.045F,Math.abs(p.x),1E-6F);
            assertEquals((i&2)==0?.014F:.514F,p.y,1E-6F);
            assertEquals(.225F*1.018F,Math.abs(p.z),1E-6F);
            assertEquals(p.x,corners[i^2].x);
            assertEquals(p.z,corners[i^2].z);
        }
    }

    @Test void everyPlateHasTwoValidTrianglesAndAnOutwardNormal(){
        for(String joint:JOINTS){
            var faces=Carapace.bake(joint);
            assertTrue(faces.length>0,joint);
            for(int i=0;i<faces.length;i++){
                var face=faces[i];
                var p=face.points();
                assertEquals(4,p.length);
                assertEquals(1,face.normal().length(),.0001);
                for(var v:p)assertTrue(v.isFinite()&&v.length()<.75F);
                for(int j=1;j<=2;j++){
                    var normal=new Vector3f(p[j]).sub(p[0]).cross(new Vector3f(p[j+1]).sub(p[0]));
                    assertTrue(normal.dot(face.normal())>1E-8F,joint+" face "+i+" triangle "+j+" "+Arrays.toString(p));
                }
            }
        }
    }

    @Test void eachLimbIsMirroredAndWeaponArmsKeepOnlyTheirShoulders(){
        for(String name:List.of("Arm","Hand","Thigh","Leg")){
            var r=Carapace.bake(name+"_R");
            var l=Carapace.bake(name+"_L");
            assertEquals(r.length,l.length);
            assertTrue(Arrays.stream(r).anyMatch(face->!face.fine()));
            assertEquals(name.equals("Arm"),Arrays.stream(r).anyMatch(Carapace.Face::shoulder));
            for(int i=0;i<r.length;i++){
                var a=r[i];var b=l[i];
                assertEquals(a.shoulder(),b.shoulder());
                assertEquals(a.color(),b.color());
                assertEquals(-a.normal().x,b.normal().x,1E-5F);
                assertEquals(a.normal().y,b.normal().y,1E-5F);
                for(var point:a.points())assertTrue(Arrays.stream(b.points())
                        .anyMatch(p->p.distanceSquared(-point.x,point.y,point.z)<1E-10F));
            }
        }
    }
    @Test void armourIsGraphiteAndTheMaskHasNoEyeSlots(){
        for(String joint:JOINTS)for(var panel:Carapace.bake(joint)){
            for(int c:panel.shades()){
                int r=(c>>>16)&255,g=(c>>>8)&255,b=c&255;
                assertTrue((c>>>24)==255&&r<=g&&g<=b&&b-r<32,joint+" has a coloured accent");
            }
        }
        var head=Carapace.bake("Head");
        // Across the entire upper and middle face there are three continuous
        // planes per side. Each reaches the top and bottom of the helmet.
        for(int side:new int[]{-1,1}){
            var panels=Arrays.stream(head).filter(f->f.side()==side&&!f.fine()&&f.normal().z<-.5F)
                    .filter(f->Arrays.stream(f.points()).anyMatch(p->p.y>.50F)&&
                             Arrays.stream(f.points()).anyMatch(p->p.y<.03F)).toList();
            assertEquals(3,panels.size());
            for(int i=0;i<panels.size()-1;i++){
                var next=panels.get(i+1);
                long shared=Arrays.stream(panels.get(i).points()).filter(p->
                        Arrays.stream(next.points()).anyMatch(p::equals)).count();
                assertEquals(2,shared);
            }
        }
    }

    @Test void shellBreathingHasAContinuousLoopAndIndependentTiming(){
        float last=0;
        for(int i=0;i<=224;i++){
            float now=Carapace.breath(i/4,i%4*.25F,0);
            assertTrue(now>=0 && now<=1);
            assertTrue(Math.abs(now-last)<.019F);
            assertEquals(now,Carapace.breath(56+i/4,i%4*.25F,0),.00001F);
            last=now;
        }
        assertEquals(1F,Carapace.breath(21,0,0));
        assertEquals(0F,Carapace.breath(56,0,0));
        assertNotEquals(Carapace.breath(0,0,0),Carapace.breath(0,0,1));
    }

    @Test void outerArmourStillReadsAtDistance(){
        for(String name:List.of("Head","Chest","Torso","Arm_R","Hand_R","Leg_R")){
            var panels=Carapace.bake(name);
            assertTrue(Arrays.stream(panels).anyMatch(Carapace.Face::fine));
            assertTrue(Arrays.stream(panels).anyMatch(f->!f.fine()&&
                    (f.color()==Carapace.BONE||f.color()==Carapace.SEAM)));
        }
    }
}
