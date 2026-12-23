package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContactPhysicsTest {
    @Test void deflectionRespectsNormalAndCapsEnergy() {
        var wall = new Vec3(-1,0,0);
        var incoming = new Vec3(1.8,.1,.6);
        for (var surface : CollisionResponse.values()) {
            var out = surface.rebound(incoming,wall);
            assertTrue(out.x < 0 && out.z > 0 && out.z < incoming.z);
            assertTrue(out.lengthSqr() < incoming.lengthSqr());
            assertTrue(surface.damage(99) <= .90F);
        }
        assertTrue(CollisionResponse.PADDED.damage(1) < CollisionResponse.SOLID.damage(1));
        assertTrue(CollisionResponse.SPRING.rebound(incoming,wall).x < -1);
        assertEquals(0, CollisionResponse.SPRING.debris(3));
        assertTrue(CollisionResponse.BRITTLE.debris(2) > CollisionResponse.PADDED.debris(2));
    }

    @Test void movingAttackContributesButCannotLaunchAtArbitrarySpeed() {
        var impulse = CollisionResponse.launch(new Vec3(0,0,1), 1, .35, new Vec3(-90,9,70),.5,true,false);
        assertTrue(impulse.x < 0 && impulse.x > -.1);
        assertTrue(impulse.z > 1 && impulse.z < 1.30);
        assertEquals(.5,impulse.y,.001);
    }

    @Test void injuryRequiresCrossingAndCannotRemoveBothSupports() {
        assertEquals(0,InjuryRules.cut(0,8,true,.80F,true));
        assertEquals(0,InjuryRules.cut(0,0,true,.22F,true));
        int leg = InjuryRules.cut(0,8,true,.48F,false);
        assertEquals(8,leg);
        assertEquals(8,InjuryRules.cut(leg,16,true,.42F,true));
        assertEquals(-.46,InjuryRules.movement(leg | InjuryRules.STRAIN),.001);
        assertEquals(InjuryRules.EXPOSED, InjuryRules.cut(0,2,false,.18F,true));
        assertEquals(0, InjuryRules.cut(0,1,true,.97F,false));
        assertEquals(-.55,InjuryRules.armor(InjuryRules.FRACTURE),.001);
        assertEquals(-.38,InjuryRules.attack(4),.001);
    }

    @Test void pairedReceiverAndAttackerUseTheSameFinish() {
        assertEquals(HeavyConsumeMove.PRESS, HeavyConsumeMove.finish(PowerForm.NONE,false,ConsumeGrip.REAR,8,.35F));
        assertEquals(HeavyConsumeMove.VAULT, HeavyConsumeMove.finish(PowerForm.NONE,false,ConsumeGrip.REAR,0,.35F));
        assertEquals(HeavyConsumeMove.BIND, HeavyConsumeMove.finish(PowerForm.TENDRILS,true,ConsumeGrip.REAR,InjuryRules.STRAIN,.35F));
        assertEquals(HeavyConsumeMove.KNEE, HeavyConsumeMove.finish(PowerForm.NONE,false,ConsumeGrip.FRONT,0,.08F));
        assertEquals(HeavyConsumeMove.PRESS, HeavyConsumeMove.finish(PowerForm.NONE,true,ConsumeGrip.FRONT,0,.08F));
    }
}
