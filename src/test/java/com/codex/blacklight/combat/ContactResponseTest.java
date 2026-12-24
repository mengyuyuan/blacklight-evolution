package com.codex.blacklight.combat;

import com.codex.blacklight.firearms.WeaponDefinition;
import com.codex.blacklight.power.PowerForm;
import com.google.gson.JsonParser;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import static com.codex.blacklight.combat.ContactResponse.*;
import static org.junit.jupiter.api.Assertions.*;

class ContactResponseTest {
    static final Vec3 NORMAL=new Vec3(0,0,-1), IN=new Vec3(0,0,1), SIDE=new Vec3(1,0,.15);
    private static Response blow(String tool,Surface type,Vec3 travel) {
        return block(tool,type,travel,NORMAL,1,1,1,false);
    }
    @Test void distinctRegisteredContactsAcrossAllStrikers() throws Exception{
        var registry=ContactResponseTest.class.getResourceAsStream("/assets/blacklight/sounds.json");
        assertNotNull(registry);
        try(var stream=new InputStreamReader(registry, StandardCharsets.UTF_8)){
            var manifest=JsonParser.parseReader(stream).getAsJsonObject();
            var keys=new java.util.HashSet<String>();
            for(var tool:Set.of("none","blade","claws","hammerfists","whipfist","muscle_mass","tendrils","backspines","round")){
                for(var surface:Surface.values()){
                    if(surface==Surface.CUSTOM||surface==Surface.FLESH&&!tool.equals("round"))continue;
                    var front=blow(tool,surface,IN);
                    assertTrue(keys.add(front.key()));
                    assertEquals("weapon."+tool+"."+surface.key,front.key());
                    assertEquals(3,manifest.getAsJsonObject(front.key()).getAsJsonArray("sounds").size());
                    var side=blow(tool,surface,SIDE);
                    assertTrue(manifest.has(side.key()),side.key());
                    assertTrue(side.gain()<front.gain());
                    assertEquals(surface.canSkid(),side.key().contains("scrape_"));
                }
            }
            assertEquals(64,keys.size());
        }
    }
    @Test void contextualHitEventsAndForeignFallback(){
        assertEquals(Surface.STONE,material("block.deepslate.hit"));
        assertEquals(Surface.WOOD,material("block.cherry_wood.hit"));
        assertEquals(Surface.EARTH,material("block.sand.hit"));
        assertEquals(Surface.GLASS,material("block.glass.hit"));
        assertEquals(Surface.METAL,material("block.copper.hit"));
        assertEquals(Surface.SOFT,material("block.wool.hit"));
        assertEquals("",blow("blade",material("mod.rock.break"),IN).key());
        assertEquals(Surface.CUSTOM,material("block.wood.break"));
    }
    @Test void pitchAndLoudnessFollowMassAndIncidence(){
        var knife=blow("blade",Surface.STONE,IN);
        var hammer=blow("hammerfists",Surface.STONE,IN);
        assertTrue(hammer.gain()>knife.gain());assertTrue(hammer.pitch()<knife.pitch());
        assertTrue(blow("blade",Surface.STONE,IN.scale(.25)).gain()<knife.gain());
        assertTrue(blow("blade",Surface.SOFT,IN).gain()<knife.gain());
        assertTrue(block("blade",Surface.STONE,IN,NORMAL,2,1,1,false).gain()>knife.gain());
        assertEquals("weapon.edge.scrape_stone",blow("blade",Surface.STONE,SIDE).key());
        assertEquals("weapon.blunt.scrape_stone",blow("hammerfists",Surface.STONE,SIDE).key());
        assertNotEquals(knife.key(),block("blade",Surface.STONE,IN,NORMAL,1,1,1,true).key());
        assertEquals("weapon.hammerfists.wood",block("hammerfists",Surface.WOOD,IN,NORMAL,1,1,1,true).key());
        assertTrue(bodyGain(IN,NORMAL,0)>bodyGain(SIDE,NORMAL,0));
        assertTrue(bodyGain(IN,NORMAL,1)>bodyGain(IN,NORMAL,0));
    }
    @Test void noContactForMissWithdrawalOrNonFiniteMotion(){
        assertNull(blow("claws",Surface.WOOD,Vec3.ZERO));
        assertNull(blow("blade",Surface.STONE,IN.scale(-1)));
        assertNull(blow("whipfist",Surface.METAL,new Vec3(Double.NaN,0,1)));
        assertNull(block("round",Surface.WOOD,IN,NORMAL,1,0,1,false));
        assertNull(block("blade",Surface.STONE,IN,Vec3.ZERO,1,1,1,false));
        assertTrue(blow("hammerfists",Surface.METAL,IN.scale(200)).gain()<=1.18f);
    }
    @Test void reuseOneContactForEveryWindowAndYieldToReceiver(){
        var tick=new StrokeSound();
        tick.begin(0);
        assertTrue(tick.open());
        assertFalse(tick.claim(4,true,false));
        tick.begin(0);
        assertFalse(tick.open());
        assertFalse(tick.claim(5,true,true));
        assertFalse(tick.claim(6,false,false));
        tick.begin(1);
        assertTrue(tick.claim(9,false,false));
        assertFalse(tick.claim(9,false,false));
        tick.begin(2);
        assertFalse(tick.claim(14,true,false));
        assertTrue(tick.claim(15,true,false));
        assertFalse(tick.claim(16,false,false));
        tick.begin(-1);assertFalse(tick.open());
    }
    @Test void boundsMotionAccountsForFootTranslationAndVerticalSwing(){
        var prev=new LocalWeaponMotion.ContactBounds(0,.8,.5,1,1.8,1);
        var next=new LocalWeaponMotion.ContactBounds(0,.2,.7,1,1.2,1.5);
        var travel=StrokeSound.boundsTravel(prev,next,0,new Vec3(.1,.2,.3));
        assertEquals(.1,travel.x,1.e-5);assertEquals(-.4,travel.y,1.e-5);assertEquals(.8,travel.z,1.e-5);
    }
    @Test void aiBurstGroupsByPositionAndReleasesAtNextTick(){
        var budget=new ContactAudio.Burst();
        assertTrue(budget.allow(0,0));assertFalse(budget.allow(0,0));
        for(int i=1;i<32;i++)assertTrue(budget.allow(0,i));
        assertFalse(budget.allow(0,33));
        assertTrue(budget.allow(1,0));assertTrue(budget.allow(1,33));
    }
    @Test void dedicatedPlateSamplesKeepTheirRingAndCustomBlocksKeepTheirTuning(){
        assertEquals(1.04,materialRate(Surface.METAL,1.5),1.e-6);
        assertEquals(1,materialRate(Surface.GLASS,1),1.e-6);
        assertEquals(.96,materialRate(Surface.SOFT,.1),1.e-6);
        assertEquals(1.3,materialRate(Surface.CUSTOM,1.3),1.e-6);
    }
    @Test void groundDecalCannotRetriggerTheGenericStoneLayer(){
        var mark=com.codex.blacklight.network.CombatImpactPayload.weaponDecal(1,2,3,2.4F);
        assertTrue(mark.ground());assertFalse(mark.slash());assertFalse(mark.movementImpulse());
        assertTrue(new com.codex.blacklight.network.CombatImpactPayload(1,2,3,2.4F,true).movementImpulse());
        var dive=com.codex.blacklight.network.CombatImpactPayload.dive(1,2,3,31,420);
        assertTrue(dive.movementImpulse());assertTrue(dive.radius()>12);
    }
    @Test void strongerRoundsAndSharedMovesPreserveIdentity(){
        WeaponDefinition light=new WeaponDefinition("test","test",4,2,6,5,32,WeaponDefinition.Kind.BULLET,0);
        WeaponDefinition heavy=new WeaponDefinition("test","test",4,2,6,21,32,WeaponDefinition.Kind.BULLET,0);
        assertTrue(ContactAudio.power(heavy)>ContactAudio.power(light));
        assertEquals("none",tool(WeaponMove.soundForm(PowerForm.BLADE,WeaponMove.AIR_KICK)));
        assertEquals("blade",tool(WeaponMove.soundForm(PowerForm.BLADE,WeaponMove.BLADE_DIVE)));
    }
}
