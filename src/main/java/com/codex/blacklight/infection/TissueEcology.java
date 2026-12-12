package com.codex.blacklight.infection;

import com.codex.blacklight.combat.ConsumeSystem;
import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.HiveTendril;
import com.codex.blacklight.power.BiomassSystem;
import com.codex.blacklight.registry.ModAttachments;
import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import static com.codex.blacklight.infection.TissuePack.Role;

/** Server-only decisions for free, mature ground hosts. No entity or world is
 * retained by a plan. Native mobs retain their own AI, movement and targets. */
public final class TissueEcology {
    private TissueEcology(){}
    private static final Map<BlacklightInfectedHost,Mind> MINDS=new WeakHashMap<>();
    private static final class Mind {
        Role role=Role.IDLE;
        BlockPos home;
        long homeUntil,started,until;
        int id=-1,mate=-1;
        UUID uuid;
        WeakReference<Path> route;
        boolean matches(Entity target){return target!=null&&target.getId()==id&&target.getUUID().equals(uuid);}
        void set(Role next,Mob target,long now){
            if(next!=role||!matches(target))started=now;
            role=next;until=now+80;
            id=target==null?-1:target.getId();uuid=target==null?null:target.getUUID();
        }
        boolean ownsRoute(BlacklightInfectedHost host){
            return route!=null&&host.getNavigation().getPath()!=null&&route.get()==host.getNavigation().getPath();
        }
        void cancelRoute(BlacklightInfectedHost host){
            if(ownsRoute(host))host.getNavigation().stop();
            route=null;
        }
    }
    static boolean owned(Mob mob){
        return mob instanceof OwnableEntity pet&&pet.getOwnerUUID()!=null
                ||mob instanceof TamableAnimal tame&&tame.isTame()
                ||mob instanceof AbstractHorse horse&&horse.isTamed()
                ||mob instanceof BlacklightInfectedHost h&&h.hostData().getBoolean("Tamed")
                ||mob.isLeashed()||mob.isVehicle()||mob.isPassenger()
                ||MorphBodyManager.isAnyMorphProxy(mob)||MorphBodyManager.ownerOf(mob)!=null;
    }
    private static boolean claimed(Mob mob){
        return TissueCompetition.controls(mob)||BiomassSystem.claimant(mob)!=null
                ||ConsumeSystem.grappleProtected(mob)||TissueGrapples.owner(mob)!=null
                ||ModAttachments.peekData(mob,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY).active();
    }
    static boolean canCompete(Mob hunter,Mob prey){
        return !owned(hunter)&&!owned(prey)&&!hunter.isAlliedTo(prey)&&!prey.isAlliedTo(hunter);
    }
    static boolean manages(BlacklightInfectedHost h){
        return h.tissueAge()>=TissueGrowth.MATURITY_TICKS&&!h.hasMultipartBody()&&"ground".equals(h.family())
                &&!h.isEvolved()&&!h.isMetamorphosing()&&!h.devourerIdentity()&&!DevourerFeedingSystem.isDevourer(h)
                &&!h.isBaby()&&!h.level().isClientSide&&TissueNicheSystem.enabled();
    }
    private static boolean protectedPrey(Mob mob){
        return owned(mob)||claimed(mob)||mob.getPersistentData().getBoolean("BlacklightNaturalInfectionProtected")
                ||mob.hasCustomName()&&InfectionEcologyConfig.value(InfectionEcologyConfig.PROTECT_NAMED)
                ||mob instanceof AbstractVillager&&!mob.getTags().contains("BlacklightCityPopulation")
                        &&InfectionEcologyConfig.value(InfectionEcologyConfig.PROTECT_TRADERS);
    }
    /** Called by the ordinary target selector too. Player intent and retaliation
     * keep priority over a flank. This method never sets a target or runs a scan. */
    public static boolean permits(BlacklightInfectedHost host,LivingEntity candidate){
        if(!(candidate instanceof Mob mob)||!manages(host))return true;
        // Natural-infection exclusions constrain new pack hunts, not ordinary
        // hostile AI. A villager can still be a combat target before boarding.
        if(host.isAlliedTo(mob)||mob.isAlliedTo(host)||owned(mob))return false;
        if(claimed(mob)&&TissueGrapples.owner(mob)!=host&&!TissueCompetition.controls(host))return false;
        if(host.getLastHurtByMob()==candidate||host.getTarget()==candidate)return true;
        var mind=MINDS.get(host);
        if(mind==null||host.level().getGameTime()>=mind.until)return true;
        if(mind.role==Role.FLANK)return false;
        return !(mind.role==Role.HUNT||mind.role==Role.DUEL)||host.getTarget()==null||mind.matches(candidate);
    }
    static boolean movingWithPack(BlacklightInfectedHost h){
        if(h.isNoAi()||h.getDeltaMovement().horizontalDistanceSqr()<.001)return false;
        var m=MINDS.get(h);
        return m!=null&&(m.role==Role.RALLY||m.role==Role.FLANK)&&h.level().getGameTime()<m.until
                &&m.ownsRoute(h)&&!h.getNavigation().isDone()&&h.level().getEntity(m.mate) instanceof BlacklightInfectedHost ally
                &&ally.isAlive()&&ally.speciesId().equals(h.speciesId())&&h.distanceToSqr(ally)<=256&&h.hasLineOfSight(ally);
    }
    /** A same-species duel can create a real weakened target, never a free
     * kill. The existing contact/capture pipeline still owns the last bite. */
    static float restrain(BlacklightInfectedHost a,BlacklightInfectedHost b,float amount){
        if(!manages(a)||!manages(b)||!a.speciesId().equals(b.speciesId())||owned(a))return amount;
        if(owned(b)||a.isAlliedTo(b)||b.isAlliedTo(a)||claimed(b)
                ||a.getTarget()!=b||!TissueCompetition.contender(a,b))return 0;
        if(dueling(a,b)||dueling(b,a))
            return TissuePack.restrained(amount,b.getHealth(),b.getMaxHealth(),TissueCompetitionConfig.weakenedFraction());
        return amount;
    }
    private static boolean dueling(BlacklightInfectedHost h,BlacklightInfectedHost other){
        var m=MINDS.get(h);
        return m!=null&&m.role==Role.DUEL&&m.matches(other);
    }
    /** Minimal diagnostics for real AI tests and server-side observers. */
    public static String behavior(BlacklightInfectedHost h){
        if(h.level().isClientSide)return Role.IDLE.name();
        var m=MINDS.get(h);
        return m==null||h.level().getGameTime()>=m.until?Role.IDLE.name():m.role.name();
    }
    static void forget(Entity entity){if(entity instanceof BlacklightInfectedHost h)MINDS.remove(h);}
    static void unload(ServerLevel level){MINDS.keySet().removeIf(h->h.level()==level);}
    static void reset(){MINDS.clear();}

    private static boolean free(BlacklightInfectedHost h){
        return !h.isInWater()&&!h.isInLava()&&!h.isOnFire()&&h.hurtTime==0&&!h.isColossusStaggered()
                &&h.nativeAction().isEmpty()&&h.organActionCore()==null&&h.tissueStrikeElapsed(0)<0
                &&!h.vascular().active()&&!h.vascular().seeking()&&!owned(h)&&TissueCompetition.free(h);
    }
    private static boolean huntable(BlacklightInfectedHost h,Mob prey){
        return !(prey instanceof HiveTendril)&&!prey.isBaby()&&!prey.isInvulnerable()&&!prey.isSpectator()
                &&!prey.isMultipartEntity()&&!protectedPrey(prey)&&!prey.isAlliedTo(h)
                &&NativeInfectionCombat.validTarget(h,prey)&&h.isWithinRestriction(prey.blockPosition());
    }
    private static boolean neighbor(BlacklightInfectedHost h,BlacklightInfectedHost other){
        return manages(other)&&!other.isNoAi()&&!owned(other)&&!claimed(other)
                &&!other.isInvulnerable()&&other!=h;
    }
    private static boolean home(ServerLevel level,BlockPos pos){
        return pos!=null&&InfectionEcology.rooted(level,pos);
    }
    private static void settle(BlacklightInfectedHost h,Mind m,ServerLevel level,long now){
        if(m.home!=null&&(now>=m.homeUntil||!home(level,m.home)||m.home.distSqr(h.blockPosition())>256))m.home=null;
        if(h.onGround()&&home(level,h.blockPosition())){
            if(m.home==null)m.home=h.blockPosition().immutable();
            m.homeUntil=now+600;
        }
    }
    private static boolean near(Mind m,Mob prey){return m.home!=null&&m.home.distSqr(prey.blockPosition())<=64;}
    private static boolean resident(BlacklightInfectedHost h,ServerLevel level,long now){
        var m=MINDS.get(h);
        return h.onGround()&&home(level,h.blockPosition())
                ||m!=null&&now<m.homeUntil&&near(m,h)&&home(level,m.home);
    }
    private static boolean route(BlacklightInfectedHost h,Mind m,Vec3 destination,double speed){
        var nav=h.getNavigation();
        var pos=BlockPos.containing(destination);
        if(!h.onGround()||!nav.isDone()||h.getTarget()!=null||!h.isWithinRestriction(pos)
                ||h.blockPosition().distSqr(pos)>144||!h.level().hasChunkAt(pos))return false;
        var path=nav.createPath(pos,0);
        if(path==null||!path.canReach()||path.getNodeCount()>18||path.isDone()
                ||!nav.isDone()||h.getTarget()!=null||!nav.moveTo(path,speed))return false;
        m.route=new WeakReference<>(nav.getPath());
        return true;
    }
    private static Vec3 toward(Mob from,Mob to){
        return to.position().subtract(from.position()).multiply(1,0,1).normalize();
    }
    private static void assign(BlacklightInfectedHost h,Mind m,Mob prey,Role role,long now){
        if(h.getTarget()!=null)return;
        m.cancelRoute(h);
        m.set(role,prey,now);
        h.setTarget(prey);
        if(h.getTarget()!=prey)m.set(Role.IDLE,null,now);
    }
    static void tick(BlacklightInfectedHost h){
        if(!(h.level() instanceof ServerLevel level))return;
        var m=MINDS.get(h);
        long now=level.getGameTime();
        var current=h.getTarget();
        if(current!=null){
            // Never clear a replacement target chosen by a player, a retaliatory
            // goal, another mod or the source mob. Only our own orders can lapse.
            if(m==null)return;
            m.cancelRoute(h);
            if(!(current instanceof Mob prey)||!m.matches(prey)||(m.role!=Role.HUNT&&m.role!=Role.DUEL)){
                m.set(Role.IDLE,null,now);return;
            }
            if(!prey.isAlive()||prey.isRemoved()||prey.level()!=level||owned(h)||protectedPrey(prey)&&TissueGrapples.owner(prey)!=h
                    ||h.isAlliedTo(prey)||prey.isAlliedTo(h)||h.distanceToSqr(prey)>Math.pow(TissueCompetitionConfig.RADIUS.get()*1.5,2)
                    ||(m.role==Role.DUEL?!TissueCompetition.contender(h,prey):BlacklightInfectionSystem.isInfected(prey))){
                if(h.getTarget()==prey)h.setTarget(null);
                m.set(Role.IDLE,null,now);
            }else m.until=now+80;
            return;
        }
        if(!free(h)){
            if(m!=null){m.cancelRoute(h);m.set(Role.IDLE,null,now);}
            return;
        }
        if(m!=null&&m.role==Role.FLANK){
            if(level.getEntity(m.id) instanceof Mob prey&&m.matches(prey)&&huntable(h,prey)
                    &&h.distanceToSqr(prey)<=Math.pow(TissueCompetitionConfig.RADIUS.get(),2)&&h.hasLineOfSight(prey)){
                if(m.ownsRoute(h)&&!h.getNavigation().isDone()&&now-m.started<18&&h.distanceToSqr(prey)>12)return;
                if(h.getNavigation().isDone()||m.ownsRoute(h))assign(h,m,prey,Role.HUNT,now);
            }
            if(m.role==Role.FLANK){m.cancelRoute(h);m.set(Role.IDLE,null,now);}
            return;
        }
        boolean walking=!h.getNavigation().isDone();
        if(!h.onGround()||walking&&(!TissueCompetitionConfig.ENABLED.get()
                ||h.tissueAge()<TissueGrowth.ANCIENT_TICKS||m!=null&&m.ownsRoute(h)))return;
        var nearby=TissueCompetition.survey(h);
        if(nearby==null)return;
        // A wander path can remain pending when two mature bodies pin each other.
        // Keep the existing search limit and never redirect it toward distant prey.
        if(walking){
            nearby.removeIf(prey->!crowded(h,prey));
            if(nearby.isEmpty())return;
        }
        if(m==null){m=new Mind();MINDS.put(h,m);}
        settle(h,m,level,now);
        decide(h,m,nearby,level,now);
    }

    private static boolean crowded(BlacklightInfectedHost h,Mob prey){
        return prey instanceof BlacklightInfectedHost other&&h.speciesId().equals(other.speciesId())
                &&h.distanceToSqr(other)<=9&&neighbor(h,other);
    }

    private static void decide(BlacklightInfectedHost h,Mind m,List<Mob> nearby,ServerLevel level,long now){
        boolean hungry=h.tissueNutrition()<=2&&h.digestion().queued()==0;
        boolean ancient=TissueCompetitionConfig.ENABLED.get()&&h.tissueInheritance().readyToHunt(h.tissueAge());
        var pack=new ArrayList<BlacklightInfectedHost>();
        BlacklightInfectedHost leader=null,guard=null,intruder=null;
        Mob best=null,rival=null;
        Role rivalry=Role.IDLE;
        double top=Double.NEGATIVE_INFINITY;
        // One local query. Never recruit a neighbor by changing its goal,
        // target, equipment, team, ownership, or navigation.
        for(var mob:nearby)if(mob instanceof BlacklightInfectedHost other&&neighbor(h,other)&&h.hasLineOfSight(other)){
            boolean same=h.speciesId().equals(other.speciesId());
            if(same){
                pack.add(other);
                if(other.getUUID().compareTo(h.getUUID())<0&&(leader==null||other.getUUID().compareTo(leader.getUUID())<0))leader=other;
            }else if(!h.isAlliedTo(other)&&!other.isAlliedTo(h)){
                boolean holds=resident(other,level,now);
                if(guard==null&&!near(m,h)&&holds&&h.distanceToSqr(other)<=49)guard=other;
                if(intruder==null&&near(m,other)&&!holds)intruder=other;
            }
        }
        for(var mob:nearby){
            if(mob instanceof BlacklightInfectedHost||BlacklightInfectionSystem.isInfected(mob)){
                if(!ancient||rival!=null||mob.getTarget()!=null&&mob.getTarget()!=h
                        ||!TissueCompetition.eligibleRival(h,mob)||!h.hasLineOfSight(mob))continue;
                boolean same=mob instanceof BlacklightInfectedHost other&&h.speciesId().equals(other.speciesId());
                long challenge=m.role==Role.CHALLENGE&&m.matches(mob)&&now<m.until?now-m.started:0;
                // Close quarters become contested space only after a sustained warning.
                var action=TissuePack.rivalry(same,hungry,crowded(h,mob)||near(m,mob)&&mob==intruder,
                        TissueInheritance.weakened(mob.getHealth(),mob.getMaxHealth()),
                        TissueCompetition.dominates(h,mob),challenge);
                if(action!=Role.IDLE){rival=mob;rivalry=action;}
                continue;
            }
            if(!huntable(h,mob)||!h.hasLineOfSight(mob))continue;
            int hunters=0;
            for(var mate:pack){
                var other=MINDS.get(mate);
                if(mate.getTarget()==mob||other!=null&&other.role==Role.FLANK&&other.matches(mob)&&now<other.until)hunters++;
            }
            double score=TissuePack.hunt(h.distanceTo(mob),mob.getHealth()/mob.getMaxHealth(),hunters,hungry,near(m,mob));
            if(score>top){top=score;best=mob;}
        }
        if(best!=null){
            for(var mate:pack)if(mate.getTarget()==best&&h.distanceToSqr(best)>25){
                var direction=toward(h,best);
                int side=mate.getUUID().compareTo(h.getUUID())<0?1:-1;
                var flank=best.position().subtract(direction.scale(2)).add(-direction.z*side*2.5,0,direction.x*side*2.5);
                if(route(h,m,flank,1.14)){
                    m.set(Role.FLANK,best,now);m.mate=mate.getId();
                    return;
                }
                break;
            }
            assign(h,m,best,Role.HUNT,now);
            return;
        }
        if(guard!=null){
            m.set(Role.RETREAT,guard,now);
            route(h,m,h.position().add(toward(guard,h).scale(4)),1.08);
        }else if(rival!=null){
            if(rivalry==Role.DUEL)assign(h,m,rival,Role.DUEL,now);
            else{
                m.set(Role.CHALLENGE,rival,now);
                h.getLookControl().setLookAt(rival,30,30);
                if(h.distanceToSqr(rival)>16)route(h,m,rival.position().subtract(toward(h,rival).scale(3)),.92);
            }
        }else if(intruder!=null){
            m.set(Role.GUARD,intruder,now);
            h.getLookControl().setLookAt(intruder,30,30);
            if(h.distanceToSqr(intruder)>9)route(h,m,intruder.position().subtract(toward(h,intruder).scale(2)),1.03);
        }else if(m.home!=null&&m.home.distSqr(h.blockPosition())>16){
            m.set(Role.RETURN,null,now);
            route(h,m,Vec3.atBottomCenterOf(m.home),.89);
        }else if(leader!=null&&h.distanceToSqr(leader)>25){
            m.set(Role.RALLY,leader,now);m.mate=leader.getId();
            route(h,m,leader.position().subtract(toward(h,leader).scale(2.5)),.94);
        }else m.set(Role.IDLE,null,now);
    }
}
