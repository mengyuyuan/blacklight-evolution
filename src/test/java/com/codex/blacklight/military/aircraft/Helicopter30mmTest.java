package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.firearms.*;
import com.codex.blacklight.military.vehicle.*;
import com.codex.blacklight.network.GunplayFeedbackPayload;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Helicopter30mmTest {
    @Test void nativeCannonProfileDoesNotOverwriteTankCoaxOrExistingWireIds(){
        var gun=VehicleWeaponDefinition.require("helicopter_30mm");
        assertEquals(15,GunplayEffects.weapon(gun.weapon()));
        assertEquals(12,GunplayEffects.weapon(VehicleWeaponDefinition.require("coaxial_machine_gun").weapon()));
        assertEquals(13,GunplayEffects.weapon(VehicleWeaponDefinition.require("helicopter_hellfire").weapon()));
        assertEquals(14,GunplayEffects.weapon(VehicleWeaponDefinition.require("helicopter_70mm").weapon()));
        assertEquals(4,gun.weapon().cooldownTicks());assertEquals(30,gun.weapon().damage());assertEquals(256,gun.weapon().range());
        assertEquals(VehicleWeaponDefinition.DamageClass.AUTOCANNON,gun.damageClass());
        assertTrue(GunplayEffects.bullet(15)&&GunplayEffects.cannon(15));
        assertEquals("autocannon",VehicleSounds.shotCue(15));
        assertEquals(9,VehicleWeaponDefinition.require("coaxial_machine_gun").weapon().damage());
    }
    @Test void longTracerReachesBothEndpointsAndNearbyBystanders(){
        Vec3 from=Vec3.ZERO,to=new Vec3(0,0,256),observer=new Vec3(0,0,260);
        assertTrue(HelicopterCannonTrace.visibleFrom(observer,from,to,112));
        assertTrue(HelicopterCannonTrace.visibleFrom(new Vec3(18,0,128),from,to,112));
        assertFalse(HelicopterCannonTrace.visibleFrom(new Vec3(50,0,128),from,to,112));
        assertFalse(HelicopterCannonTrace.visibleFrom(new Vec3(200,0,256),from,to,112));
        double arrival=HelicopterCannonTrace.travel(15,256);
        assertEquals(256D/70,arrival,1e-8);
        assertEquals(256,HelicopterCannonTrace.head(15,arrival,256),1e-8);
        assertTrue(HelicopterCannonTrace.tail(15,arrival,256)<256);
        assertEquals(256,HelicopterCannonTrace.tail(15,arrival+1,256));
        assertTrue(new GunplayFeedbackPayload(1,15,0,2,0,0,0,0,0,256,0,0,-1,1,1).valid());
        assertFalse(new GunplayFeedbackPayload(1,16,0,2,0,0,0,0,0,256,0,0,-1,1,1).valid());
    }
    @Test void longerPhysicalRangeDoesNotEraseTheDistinctNativeAiEnvelopes(){
        assertTrue(HelicopterGunEnvelope.permits(HelicopterGunEnvelope.Profile.STRAFE_151,Vec3.ZERO,new Vec3(0,-10,90),0,0,false));
        assertFalse(HelicopterGunEnvelope.permits(HelicopterGunEnvelope.Profile.ORDINARY_127,Vec3.ZERO,new Vec3(0,-10,90),0,0,false));
        assertFalse(HelicopterGunEnvelope.permits(HelicopterGunEnvelope.Profile.STRAFE_151,Vec3.ZERO,new Vec3(0,-10,110),0,0,false));
    }
}
