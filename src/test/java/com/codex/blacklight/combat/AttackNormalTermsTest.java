package com.codex.blacklight.combat;

import java.util.Random;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AttackNormalTermsTest {
    @Test void independentlyShadedCornersMatchNonuniformArmDeformation() {
        var shape=new WeaponAttackScales.Shape(1.81F, .92F, .15F, .63F, 1.02F, 1.28F);
        var random=new Random(61305);
        float[] scratch=new float[15];
        for (int i=0; i<2000; ++i) {
            float x=random.nextFloat()-.5F, y=random.nextFloat()-.24F, z=random.nextFloat()-.5F;
            int start=5*(i%3);
            shape.normalTerms(x,y,z,scratch,start);
            for(int corner=0;corner<4;corner++) {
                var n=new Vector3f(random.nextFloat()-.5F,random.nextFloat()-.5F,random.nextFloat()-.5F);
                assertEquals(shape.normal(x,y,z,new Vector3f(n)),WeaponAttackScales.Shape.normal(scratch,start,n));
            }
        }
    }
}
