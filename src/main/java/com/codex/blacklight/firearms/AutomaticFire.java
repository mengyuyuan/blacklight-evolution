package com.codex.blacklight.firearms;

import com.codex.blacklight.combat.CombatTargeting;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

/** Only a previous accepted bullet from this player and gun may yield to the next legal round.
 * Vanilla still decides armor, shields, protection events, and every hit on a player or multipart boss.
 */
public final class AutomaticFire {
    private AutomaticFire(){}
    private record Contact(UUID shooter, String weapon, long tick, WeakReference<DamageSource> source){}
    private static final Map<Mob,Contact> RECENT=new WeakHashMap<>();

    public static boolean hit(Entity surface,DamageSource source,WeaponDefinition gun,float damage){
        if(!(source.getEntity() instanceof ServerPlayer shooter)||!(surface instanceof Mob target)
                ||target.level()!=shooter.level()||gun.kind()!=WeaponDefinition.Kind.BULLET
                ||CombatTargeting.multipart(target)||target instanceof com.codex.blacklight.entity.EncounterMob
                ||target instanceof net.minecraft.world.entity.boss.wither.WitherBoss)
            return surface.hurt(source,damage);
        long tick=shooter.level().getGameTime();
        var prior=RECENT.get(target);
        int timer=target.invulnerableTime;
        boolean burst=timer>10&&timer<=20&&prior!=null&&prior.shooter().equals(shooter.getUUID())
                &&prior.weapon().equals(gun.id())&&tick-prior.tick()>=gun.cooldownTicks()&&tick-prior.tick()<10
                &&target.getLastDamageSource()!=null&&target.getLastDamageSource()==prior.source().get();
        if(burst)target.invulnerableTime=0;
        boolean accepted=false;
        try{
            accepted=surface.hurt(source,damage);
            if(accepted&&target.isAlive()&&target.getLastDamageSource()==source)
                RECENT.put(target,new Contact(shooter.getUUID(),gun.id(),tick,new WeakReference<>(source)));
            return accepted;
        }finally{
            if(burst&&!accepted&&target.invulnerableTime==0)target.invulnerableTime=timer;
        }
    }
}
