package com.codex.blacklight.military;

import com.codex.blacklight.entity.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Interruptible radio calls and suppression, layered over finite ammunition and safe fire control. */
public final class MilitaryTactics {
    public static final int RADIO_TICKS=77;
    public static final String BARRICADE_HOLD_UNTIL="BarricadeHoldUntil";
    public static void hurt(MilitarySoldier soldier){hurt(soldier, 4.0F);}
    public static void hurt(MilitarySoldier soldier, float amount){
        if(soldier.level().isClientSide)return;
        soldier.temper().hurt();
        soldier.cancelRadio();
        boolean heavyHit = amount >= 4.0F || soldier.getHealth() < soldier.getMaxHealth() * 0.65F;
        if(!heavyHit)return;
        int dur = soldier.hasOfficerAura() ? 12 : 22;
        var tag=soldier.getPersistentData();
        long until = soldier.level().getGameTime() + dur;
        tag.putLong("SuppressedUntil", Math.max(tag.getLong("SuppressedUntil"), until));
    }
    public static boolean tick(MilitarySoldier soldier,LivingEntity target){
        if(CasualtyRescueSystem.isDowned(soldier)){soldier.cancelRadio();BlackwatchSquadSystem.release(soldier);return true;}
        long now=soldier.level().getGameTime();var tag=soldier.getPersistentData();
        if(soldier.retreatingForDistrict()){
            soldier.cancelRadio();BlackwatchSquadSystem.release(soldier);soldier.setTarget(null);
            return true;
        }
        if(MilitaryFieldCommand.withdraw(soldier,target))return true;
        boolean suppressed=tag.getLong("SuppressedUntil")>now;
        boolean lowHp=soldier.getHealth()<soldier.getMaxHealth()*0.55F;
        boolean barricadeHold=tag.getLong(BARRICADE_HOLD_UNTIL)>now&&soldier.distanceToSqr(target)>=36.0;
        if((suppressed||lowHp)&&soldier.distanceToSqr(target)>16){
            soldier.cancelRadio();BlackwatchSquadSystem.release(soldier);
            if(soldier.cover().move(target)){
                // Defilade peek-and-shoot: once settled in chest/corner cover and no longer actively suppressed, allow firing from cover!
                if(!suppressed && soldier.cover().arrived()
                        && (soldier.cover().coverType()==MilitaryCover.CoverType.CHEST_DEFILADE
                            || soldier.cover().coverType()==MilitaryCover.CoverType.CORNER_PEEK)){
                    return false;
                }
                return true;
            }
            if(suppressed){BlackwatchSquadSystem.reposition(soldier,target);return true;}
        }
        if(soldier.radioStarted()>=0){
            if(!soldier.hasLineOfSight(target)||soldier.distanceToSqr(target)<25){soldier.cancelRadio();tag.putLong("RadioReady",now+120);return false;}
            soldier.getNavigation().stop();BlackwatchSquadSystem.release(soldier);
            if(soldier.level() instanceof ServerLevel sl){
                long elapsed=now-soldier.radioStarted();
                if(elapsed%6==0){
                    // Rising tactical smoke/flare cue so <56m players clearly spot an RTO calling in air or recon support.
                    sl.sendParticles(ParticleTypes.FLAME,soldier.getX(),soldier.getY()+2.15,soldier.getZ(),2,0.08,0.18,0.08,0.02);
                    sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,soldier.getX(),soldier.getY()+2.35,soldier.getZ(),2,0.12,0.22,0.12,0.03);
                }
            }
            int requiredTicks=RADIO_TICKS;
            if(soldier.level() instanceof ServerLevel sl&&ReconFireNet.isMarked(sl,target.getUUID(),soldier.faction()==MilitaryFaction.BLACKWATCH)){
                requiredTicks=(RADIO_TICKS*3)/5; // 40% faster call-in on ReconFireNet-marked targets
            }
            if(now-soldier.radioStarted()>=requiredTicks){
                if(soldier.level() instanceof ServerLevel sl){
                    ReconFireNet.publish(sl,target,soldier.faction()==MilitaryFaction.BLACKWATCH,soldier.getUUID(),85);
                }
                deploy(soldier);soldier.cancelRadio();tag.putLong("RadioReady",now+1200);
            }
            return true;
        }
        if(barricadeHold&&!suppressed&&!lowHp){
            // Officer-directed barricade hold: occupy waist-high defilade/corner cover and shoot over it; drop hold on FULL_WALL to prevent rescan churn!
            if(soldier.cover().move(target)){
                if(soldier.cover().coverType()==MilitaryCover.CoverType.FULL_WALL){
                    tag.remove(BARRICADE_HOLD_UNTIL);
                    soldier.cover().clear();
                    return false;
                }
                if(soldier.cover().arrived()
                        && (soldier.cover().coverType()==MilitaryCover.CoverType.CHEST_DEFILADE
                            || soldier.cover().coverType()==MilitaryCover.CoverType.CORNER_PEEK)){
                    return false;
                }
                return true;
            }
        }
        if(!suppressed&&!lowHp&&!barricadeHold)soldier.cover().clear();
        boolean blackwatch=soldier.faction()==MilitaryFaction.BLACKWATCH;
        boolean airReady=blackwatch && tag.getLong("AirSupportReady")<=now;
        if(tag.getLong("RadioReady")>now || (!airReady && tag.getLong("UavLeaseUntil")>now)
                || soldier.distanceToSqr(target)<=64 || !soldier.hasLineOfSight(target))return false;
        boolean leader=soldier.commandRole()!=MilitaryRole.TROOPER;
        // An isolated patrol can report a sighting even when its officer is absent.
        if(!leader && (!blackwatch || soldier.tickCount%20!=0 || !patrolCaller(soldier,target)))return false;
        soldier.beginRadio();BlackwatchSquadSystem.release(soldier);
        if(soldier.level() instanceof ServerLevel sl){
            sl.playSound(null,soldier.blockPosition(),SoundEvents.NOTE_BLOCK_BIT.value(),SoundSource.NEUTRAL,0.45F,1.65F);
        }
        return true;
    }
    private static boolean patrolCaller(MilitarySoldier soldier,LivingEntity target){
        return soldier.level().getEntitiesOfClass(MilitarySoldier.class,soldier.getBoundingBox().inflate(28),
                ally->ally!=soldier && ally.faction()==MilitaryFaction.BLACKWATCH && ally.tacticsAvailable()
                        && ally.getTarget()==target && ally.hasLineOfSight(target) && ally.distanceToSqr(target)>64
                        && (ally.radioStarted()>=0 || ally.getPersistentData().getLong("RadioReady")<=ally.level().getGameTime()
                            && (ally.commandRole()!=MilitaryRole.TROOPER || ally.getId()<soldier.getId()))).isEmpty();
    }
    private static void deploy(MilitarySoldier soldier){
        if(soldier.faction()==MilitaryFaction.BLACKWATCH&&com.codex.blacklight.military.aircraft.HelicopterSupport.request(soldier))return;
        if(!(soldier.level() instanceof ServerLevel level)||soldier.getPersistentData().getLong("UavLeaseUntil")>level.getGameTime()
                ||level.getEntitiesOfClass(MilitaryUav.class,soldier.getBoundingBox().inflate(40)).size()>=2)return;
        var uav=com.codex.blacklight.registry.EncounterEntities.UAV.get().create(level);if(uav==null)return;
        Vec3 pos=soldier.position().add(0,3,0);uav.setPos(pos);
        if(!level.hasChunkAt(uav.blockPosition())||!level.noCollision(uav)||!level.getWorldBorder().isWithinBounds(uav.blockPosition()))return;
        uav.assign(soldier);if(level.addFreshEntity(uav))soldier.getPersistentData().putLong("UavLeaseUntil",level.getGameTime()+6000);
    }
    private MilitaryTactics(){}
}
