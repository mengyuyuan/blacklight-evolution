package com.codex.blacklight.infection;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.codex.blacklight.infection.NativeInfectedProfile.*;

class InfectionBranchTest {
    @Test void compactSpeciesOnly(){
        for(String id:new String[]{"iron_golem","snow_golem","warden","wither","ender_dragon"})
            assertTrue(InfectionBranch.supported("minecraft:"+id));
        for(String id:new String[]{"fixture:warden","minecraft:pig","minecraft:wither_skeleton","minecraft:guardian"})
            assertFalse(InfectionBranch.supported(id));
    }
    @Test void oldRangedRecordsUseSnowballs(){
        for(String old:new String[]{"","ranged","ARROW","BOW"})assertEquals(SNOW,saved("minecraft:snow_golem",old));
        assertEquals(BOW,saved("minecraft:skeleton","ranged"));
        assertEquals(BOW,saved("fixture:other","ranged"));
    }
    @Test void ordinaryIronAndLegacyTiersKeepMelee(){
        for(int i:new int[]{-1,0})assertEquals(MELEE,MELEE.forBranch("minecraft:iron_golem",i));
        assertEquals(IRON_RUSH,MELEE.forBranch("minecraft:iron_golem",1));
        assertEquals(IRON_SLAM,MELEE.forBranch("minecraft:iron_golem",2));
        for(var profile:new NativeInfectedProfile[]{SONIC,DRAGON,WITHER,SNOW}){
            assertEquals(profile.cooldown,profile.recovery(-1));
            assertTrue(profile.recovery(1)<profile.recovery(0)&&profile.recovery(0)<profile.recovery(2));
        }
    }
    @Test void animatedReleaseMatchesServerClock(){
        for(var m:new NativeInfectedProfile[]{IRON_RUSH,IRON_SLAM,SONIC,DRAGON,WITHER,SNOW}){
            assertEquals(0,InfectionBranch.loading(-1,m.contact));
            assertTrue(InfectionBranch.loading(m.contact-2,m.contact)>.85F);
            assertEquals(0,InfectionBranch.strike(m.contact-4,m.contact,m.duration));
            assertEquals(1,InfectionBranch.strike(m.contact,m.contact,m.duration));
            assertEquals(0,InfectionBranch.strike(m.duration,m.contact,m.duration));
        }
    }
    @Test void modelsStayFiniteAndHaveDistinctSilhouettes(){
        for(String name:new String[]{"iron_golem","warden","wither","ender_dragon"}){
            var distinct=new java.util.HashSet<Integer>();
            for(int k=0;k<3;k++)for(int frame=0;frame<16;frame++){
                int[] count={0,1};
                TissueStride.Cell cell=(x,y,z,w,h,d,p,q,r,rgb)->{
                    assertTrue(Float.isFinite(x+y+z+w+h+d+p+q+r)&&w>0&&h>0&&d>0);
                    count[0]++;count[1]=31*count[1]+Float.floatToIntBits(x+y*.91F+z+w*.31F+h+d);
                };
                String id="minecraft:"+name;
                float time=frame*6.2F,phase=frame*.53F,pace=(frame%3)*.5F,hit=frame%2,load=frame/3%2;
                if(name.equals("iron_golem")||name.equals("warden"))
                    GroundMutation.draw(cell,id,k,time,phase,pace,hit,load,.61F,-.22F,false);
                else SkyMutation.draw(cell,id,k,time,phase,pace,hit,load,.61F,-.22F,frame%3!=0);
                assertTrue(count[0]>65&&count[0]<=420);
                if(frame==0)distinct.add(count[1]);
            }
            assertEquals(3,distinct.size());
        }
    }
}
