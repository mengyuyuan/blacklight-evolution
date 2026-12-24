package com.codex.blacklight.firearms;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProjectileIndexTest {
    @Test void serializedOrdinalsKeepTheFirstMatchingWeaponAndLegacyFallback(){
        for(var kind:WeaponDefinition.Kind.values()){
            var expected=WeaponCatalog.ALL.stream().filter(w->w.kind()==kind).findFirst().orElse(WeaponCatalog.GRENADE);
            assertSame(expected,WeaponCatalog.projectileByIndex(kind.ordinal()));
            assertSame(expected,WeaponCatalog.projectile(kind));
        }
        assertSame(WeaponCatalog.GRENADE,WeaponCatalog.projectileByIndex(-1));
        assertSame(WeaponCatalog.GRENADE,WeaponCatalog.projectileByIndex(Integer.MAX_VALUE));
        assertSame(WeaponCatalog.GRENADE,WeaponCatalog.projectile(null));
    }
}
