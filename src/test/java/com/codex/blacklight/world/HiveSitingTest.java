package com.codex.blacklight.world;

import com.codex.blacklight.infection.OutbreakConfig;
import com.electronwill.nightconfig.core.CommentedConfig;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HiveSitingTest {
    @Test void oldWorldKeepsUndergroundTuningAndGetsSurfaceControls() {
        var settings = CommentedConfig.inMemory();
        settings.set("lairSpacing", 416);
        settings.set("lairMaxChance", .012D);
        OutbreakConfig.SPEC.correct(settings);
        assertEquals(416, (int) settings.get("lairSpacing"));
        assertEquals(.012D, (double) settings.get("lairMaxChance"));
        assertEquals(.005D, (double) settings.get("surfaceHiveChance"));
        assertEquals(128, (int) settings.get("surfaceHiveMinDistance"));
        assertEquals(1D, (double) settings.get("colossalHiveChance"));
        settings.set("surfaceHiveChance", 0D);
        settings.set("surfaceHiveMinDistance", 0);
        settings.set("colossalHiveChance", .35D);
        OutbreakConfig.SPEC.correct(settings);
        assertEquals(0D, (double) settings.get("surfaceHiveChance"));
        assertEquals(0, (int) settings.get("surfaceHiveMinDistance"));
        assertEquals(.35D, (double) settings.get("colossalHiveChance"));
    }

    @Test void defaultsAlsoWorkBeforeServerConfigLoads() {
        assertEquals(.005D, OutbreakConfig.surfaceHiveChance());
        assertEquals(128, OutbreakConfig.surfaceHiveMinDistance());
        assertEquals(1D, OutbreakConfig.colossalHiveChance());
    }

    @Test void zeroStopsBothRollsAndOneKeepsAllWhenUnrestricted() {
        for (int x=-64; x<=64; x++) {
            assertEquals(-1, HiveSiting.surface(45,x,-x,0,128));
            assertFalse(HiveSiting.colossal(45,x,-x,0));
            assertTrue(HiveSiting.colossal(45,x,-x,1));
            int point = HiveSiting.surface(45,x,-x,1,0);
            assertTrue(point >= 0 && point <= 255);
        }
    }

    @Test void higherChanceRetainsAllLowerChanceSitesAtTheSameSpacing() {
        int low=0, high=0, distinct=0;
        for(int cx=-128;cx<128;cx++)for(int cz=-128;cz<128;cz++){
            int a=HiveSiting.surface(100,cx,cz,.003,96);
            int b=HiveSiting.surface(100,cx,cz,.016,96);
            if(a>=0){ low++; assertEquals(a,b); }
            if(b>=0) high++;
            if(b!=HiveSiting.surface(101,cx,cz,.016,96)) distinct++;
            if(HiveSiting.colossal(101,cx,cz,.24)) assertTrue(HiveSiting.colossal(101,cx,cz,.51));
        }
        assertTrue(low>0 && high>low && distinct>100);
    }

    @Test void spacingUsesActualCentresAcrossChunkBoundariesAndNegativeCoordinates() {
        record Site(int x,int z){}
        for (int distance : new int[]{15,16,17,33,128,257,1024}) {
            var sites = new ArrayList<Site>();
            for (int x=-42;x<=42;x++) for (int z=-42;z<=42;z++) {
                int local=HiveSiting.surface(-78123,x,z,.18,distance);
                if(local<0)continue;
                var at=new Site(x*16+(local&15),z*16+(local>>4));
                for(var previous:sites){
                    int dx=at.x-previous.x,dz=at.z-previous.z;
                    assertTrue(dx*dx+dz*dz>=distance*distance);
                }
                sites.add(at);
            }
            if(distance<=128)assertTrue(sites.size()>10);
        }
    }

    @Test void defaultsThinAnOverworldSampleBeforeTerrainChecks() {
        int kept=0, candidates=0, giant=0;
        for(int x=-512;x<512;x++) for(int z=-512;z<512;z++) {
            if(HiveSiting.surface(4781,x,z,.005,0)>=0)candidates++;
            if(HiveSiting.surface(4781,x,z,.005,128)>=0)kept++;
            if(HiveSiting.colossal(4781,x,z,.25))giant++;
        }
        assertTrue(candidates>4800 && candidates<5700);
        assertTrue(kept>2900 && kept<3800);
        assertTrue(giant>258000 && giant<266000);
    }
}
