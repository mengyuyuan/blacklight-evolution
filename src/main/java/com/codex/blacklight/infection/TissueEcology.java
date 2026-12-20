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
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import static com.codex.blacklight.infection.TissuePack.Role;

/** Server-only decisions for free converted hosts. No entity or world is
 * retained by a plan. Native mobs retain their own AI, movement and targets. */
public final class TissueEcology {
    private TissueEcology(){}
    private static final Map<BlacklightInfectedHost,Mind> MINDS=new WeakHashMap<>();
    private static final class Mind {
        Role role=Role.IDLE;
        BlockPos home;
        long homeUntil,started,until,arriveBy,observeUntil;
        int id=-1,mate=-1;
        UUID uuid;
        WeakReference<Path> route;
        Vec3 waypoint;
        double pace;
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
            route=null;waypoint=null;
        }
        boolean travelling(BlacklightInfectedHost host,long now){
            return waypoint!=null&&now<arriveBy||ownsRoute(host)&&!host.getNavigation().isDone();
        }
    }
    /** Vanilla considers every camel rideable. Distinguish wild camels from
     * pets and equipped or actively handled animals when recording ownership. */
    public static boolean domesticated(AbstractHorse horse){
        if(!(horse instanceof net.minecraft.world.entity.animal.camel.Camel))return horse.isTamed();
        return horse.getOwnerUUID()!=null||horse.isSaddled()||horse.isLeashed()||horse.isVehicle()||horse.hasCustomName();
    }
    static boolean owned(Mob mob){
        return mob.isPassenger()||otherwiseProtected(mob);
    }
    private static boolean otherwiseProtected(Mob mob){
        return mob instanceof OwnableEntity pet&&pet.getOwnerUUID()!=null
                ||mob instanceof TamableAnimal tame&&tame.isTame()
                ||mob instanceof AbstractHorse horse&&domesticated(horse)
                ||mob instanceof BlacklightInfectedHost h&&h.hostData().getBoolean("Tamed")
                ||mob.isLeashed()||mob.isVehicle()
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
        // Compact bosses guard a native-sized range from birth. Never migrate
        // boss breeding, an End fight proxy, or a colossal encounter to pack AI.
        return (h.hasMultipartBody()?h.dragonFightId()==null&&InfectionBranch.index(h)>=0
                :h.tissueAge()>=TissueGrowth.MATURITY_TICKS)
                &&!h.isEvolved()&&!h.isMetamorphosing()&&!h.devourerIdentity()&&!DevourerFeedingSystem.isDevourer(h)
                &&!h.isBaby()&&!h.level().isClientSide&&TissueNicheSystem.enabled();
    }
    public static String profile(BlacklightInfectedHost h){return TissueEcotype.of(h.speciesId()).name();}
    /** Structural eligibility. Momentary combat, NoAI and terrain are separate. */
    public static boolean enabled(BlacklightInfectedHost h){return manages(h)&&!owned(h);}
    public static boolean steering(BlacklightInfectedHost h){
        if(h.level().isClientSide||h.getTarget()!=null||h.isNoAi())return false;
        var m=MINDS.get(h);long now=h.level().getGameTime();
        return m!=null&&now<m.until&&m.travelling(h,now);
    }
    static boolean protectedPrey(Mob mob){
        return owned(mob)||claimed(mob)||mob.getPersistentData().getBoolean("BlacklightNaturalInfectionProtected")
                ||mob.hasCustomName()&&InfectionEcologyConfig.value(InfectionEcologyConfig.PROTECT_NAMED)
                ||mob instanceof AbstractVillager&&!mob.getTags().contains("BlacklightCityPopulation")
                        &&InfectionEcologyConfig.value(InfectionEcologyConfig.PROTECT_TRADERS);
    }
    /** Called by the ordinary target selector too. Player intent and retaliation
     * keep priority over a flank. This method never sets a target or runs a scan. */
    public static boolean permits(BlacklightInfectedHost host,LivingEntity candidate){
        if(!(candidate instanceof Mob mob)||!manages(host))return true;
        // Pack hunts and feeding still exclude every passenger via owned().
        // Only the ordinary selector can hand off a pursuit to a valid hull.
        if(host.isAlliedTo(mob)||mob.isAlliedTo(host)||otherwiseProtected(mob))return false;
        if(mob.isPassenger()&&!com.codex.blacklight.military.vehicle.VehicleHullAttackGoal.canPursuePassenger(host,mob)
                &&(InfectedAirContact.aircraft(mob)==null||!InfectedAirTargets.permits(host,mob)))return false;
        if(claimed(mob)&&TissueGrapples.owner(mob)!=host&&!TissueCompetition.controls(host))return false;
        if(host.getLastHurtByMob()==candidate||host.getTarget()==candidate)return true;
        if(!TissueSensory.visuallyOpen(host,mob))return false;
        var mind=MINDS.get(host);
        // One bounded first observation before the generic nearest-mob goal
        // breaks formation. Never delay an assigned target, player or revenge.
        if(mind!=null&&host.getTarget()==null&&host.level().getGameTime()<mind.observeUntil
                &&host.distanceToSqr(mob)<=Math.pow(TissueCompetitionConfig.RADIUS.get(),2)
                &&!protectedPrey(mob))return false;
        if(mind==null||host.level().getGameTime()>=mind.until)return true;
        if(mind.role==Role.FLANK)return false;
        return !(mind.role==Role.HUNT||mind.role==Role.DUEL)||host.getTarget()==null||mind.matches(candidate);
    }
    static boolean movingWithPack(BlacklightInfectedHost h){
        if(h.getDeltaMovement().lengthSqr()<.001||!steering(h))return false;
        var m=MINDS.get(h);
        return (m.role==Role.RALLY||m.role==Role.FLANK)&&h.level().getEntity(m.mate) instanceof BlacklightInfectedHost ally
                &&ally.isAlive()&&neighbor(h,ally)&&ally.speciesId().equals(h.speciesId())
                &&h.distanceToSqr(ally)<=256&&visible(h,ally);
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
        return "water".equals(h.family())==h.isInWater()&&!h.isInLava()&&!h.isOnFire()&&h.hurtTime==0&&!h.isColossusStaggered()
                &&h.nativeAction().isEmpty()&&h.organActionCore()==null&&h.tissueStrikeElapsed(0)<0
                &&!h.vascular().active()&&!h.vascular().seeking()&&!owned(h)&&TissueCompetition.free(h);
    }
    private static boolean huntable(BlacklightInfectedHost h,Mob prey){
        return !(prey instanceof HiveTendril)&&!prey.isBaby()&&!prey.isInvulnerable()&&!prey.isSpectator()
                &&(!"water".equals(h.family())||prey.isInWater())
                &&!prey.isMultipartEntity()&&!protectedPrey(prey)&&!prey.isAlliedTo(h)
                &&NativeInfectionCombat.validTarget(h,prey)&&InfectedAirTargets.permits(h,prey)&&h.isWithinRestriction(prey.blockPosition());
    }
    static boolean visible(Mob observer,Mob target){
        return observer.hasLineOfSight(target)&&TissueSensory.visuallyOpen(observer,target);
    }
    private static boolean neighbor(BlacklightInfectedHost h,BlacklightInfectedHost other){
        return manages(other)&&!other.isNoAi()&&!owned(other)&&!claimed(other)
                &&!other.isInvulnerable()&&other!=h;
    }
    private static boolean home(BlacklightInfectedHost h,ServerLevel level,BlockPos pos){
        if(pos==null||!level.hasChunkAt(pos))return false;
        if(h.hasMultipartBody())return true;
        // A shoal defends the reef beneath it, a flock the canopy. Check a
        // single loaded column only. A demolished nest forfeits the claim.
        int depth=switch(h.family()){case "air" -> 8;case "water" -> 5;default -> 1;};
        for(int d=0;d<depth;d+=2)if(InfectionEcology.rooted(level,pos.below(d)))return true;
        return false;
    }
    private static void settle(BlacklightInfectedHost h,Mind m,ServerLevel level,long now){
        if(m.home!=null&&(now>=m.homeUntil||!home(h,level,m.home)||m.home.distSqr(h.blockPosition())>256))m.home=null;
        if(home(h,level,h.blockPosition())){
            if(m.home==null)m.home=h.blockPosition().immutable();
            m.homeUntil=now+600;
        }
    }
    private static boolean near(Mind m,Mob prey){return m.home!=null&&m.home.distSqr(prey.blockPosition())<=64;}
    private static boolean resident(BlacklightInfectedHost h,ServerLevel level,long now){
        var m=MINDS.get(h);
        return m!=null&&now<m.homeUntil&&near(m,h)&&home(h,level,m.home)
                ||("ground".equals(h.family())?h.onGround():h.isInWater()=="water".equals(h.family()))
                &&home(h,level,h.blockPosition());
    }
    private static boolean route(BlacklightInfectedHost h,Mind m,Vec3 destination,double speed){
        var nav=h.getNavigation();
        speed*=TissueEcotype.of(h.speciesId()).pace;
        if(!"ground".equals(h.family())){
            var delta=destination.subtract(h.position());
            if(!nav.isDone()||h.getTarget()!=null||delta.lengthSqr()<.25)return false;
            // Limit a leg, never a teleport. In a shallow pool or under a low
            // ceiling retry on the current plane rather than beaching the host.
            if(delta.lengthSqr()>144)delta=delta.normalize().scale(12);
            if(!clear(h,delta)){
                delta=delta.multiply(1,0,1);
                if(delta.lengthSqr()<.25||!clear(h,delta))return false;
            }
            m.waypoint=h.position().add(delta);m.arriveBy=h.level().getGameTime()+38;
            m.pace=speed;
            return true;
        }
        var pos=BlockPos.containing(destination);
        if(!h.onGround()||!nav.isDone()||h.getTarget()!=null||!h.isWithinRestriction(pos)
                ||h.blockPosition().distSqr(pos)>144||!h.level().hasChunkAt(pos))return false;
        var path=nav.createPath(pos,0);
        if(path==null||!path.canReach()||path.getNodeCount()>18||path.isDone()
                ||!nav.isDone()||h.getTarget()!=null||!nav.moveTo(path,speed))return false;
        m.route=new WeakReference<>(nav.getPath());
        return true;
    }
    private static boolean clear(BlacklightInfectedHost h,Vec3 delta){
        var level=h.level();var box=h.getBoundingBox().move(delta);
        var pos=BlockPos.containing(h.position().add(delta));
        if(!h.isWithinRestriction(pos)||!level.isInWorldBounds(pos)||!level.getWorldBorder().isWithinBounds(box)
                ||!level.hasChunksAt(BlockPos.containing(box.minX,box.minY,box.minZ),
                        BlockPos.containing(box.maxX,box.maxY,box.maxZ))
                ||level.getBlockCollisions(h,box).iterator().hasNext())return false;
        return "water".equals(h.family())
                ?level.getFluidState(BlockPos.containing(box.getCenter())).is(FluidTags.WATER)
                :!level.containsAnyLiquid(box);
    }
    /** Run after native attacks and before idle flight/swimming. Only steer
     * our own idle waypoints. Vanilla travel resolves collisions and drag. */
    public static boolean move(BlacklightInfectedHost h){
        if(h.level().isClientSide||"ground".equals(h.family())||h.getTarget()!=null)return false;
        var m=MINDS.get(h);
        if(m==null||m.waypoint==null)return false;
        long now=h.level().getGameTime();
        if(now>=m.arriveBy||now>=m.until||!h.getNavigation().isDone()||!manages(h)||!free(h)
                ||h.level().getDifficulty()==Difficulty.PEACEFUL||TissueCompetition.controls(h)
                ||m.id!=-1&&(!(h.level().getEntity(m.id) instanceof Mob other)||!m.matches(other)
                    ||!other.isAlive()||owned(other)||claimed(other))){
            m.waypoint=null;return false;
        }
        var delta=m.waypoint.subtract(h.position());
        if(delta.lengthSqr()<.36){
            h.setDeltaMovement(h.getDeltaMovement().scale(.45));
            m.waypoint=null;return true;
        }
        double speed=Math.min("water".equals(h.family())?.32:.39,.26*m.pace);
        var velocity=h.getDeltaMovement().scale(.72).add(delta.normalize().scale(speed*.36));
        if(velocity.lengthSqr()>speed*speed)velocity=velocity.normalize().scale(speed);
        if(!clear(h,velocity.scale(1.6))){m.waypoint=null;return false;}
        h.setDeltaMovement(velocity);
        if(delta.horizontalDistanceSqr()>.01){
            h.setYRot(Mth.rotLerp(.18F,h.getYRot(),(float)(Mth.atan2(-delta.x,delta.z)*Mth.RAD_TO_DEG)));
            h.yBodyRot=h.getYRot();
        }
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
            m.observeUntil=0;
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
                    &&h.distanceToSqr(prey)<=Math.pow(TissueCompetitionConfig.RADIUS.get(),2)&&visible(h,prey)){
                if(m.travelling(h,now)&&now-m.started<18&&h.distanceToSqr(prey)>12)return;
                if(h.getNavigation().isDone()||m.ownsRoute(h))assign(h,m,prey,Role.HUNT,now);
            }
            if(m.role==Role.FLANK){m.cancelRoute(h);m.set(Role.IDLE,null,now);}
            return;
        }
        boolean walking=!h.getNavigation().isDone();
        if(!h.onGround()&&"ground".equals(h.family())||walking&&(!TissueCompetitionConfig.ENABLED.get()
                ||h.tissueAge()<TissueGrowth.ANCIENT_TICKS||m!=null&&m.ownsRoute(h)))return;
        if(m==null){
            m=new Mind();MINDS.put(h,m);
            if(!walking)m.observeUntil=now+30;
        }
        var nearby=TissueCompetition.survey(h);
        if(nearby==null)return;
        m.observeUntil=0;
        // A wander path can remain pending when two mature bodies pin each other.
        // Keep the existing search limit and never redirect it toward distant prey.
        if(walking){
            nearby.removeIf(prey->!crowded(h,prey));
            if(nearby.isEmpty())return;
        }
        m.waypoint=null;
        settle(h,m,level,now);
        decide(h,m,nearby,level,now);
    }

    private static boolean crowded(BlacklightInfectedHost h,Mob prey){
        return prey instanceof BlacklightInfectedHost other&&h.speciesId().equals(other.speciesId())
                &&h.distanceToSqr(other)<=9&&neighbor(h,other);
    }

    private static void decide(BlacklightInfectedHost h,Mind m,List<Mob> nearby,ServerLevel level,long now){
        boolean hungry=h.tissueNutrition()<=2&&h.digestion().queued()==0;
        boolean ancient=!h.hasMultipartBody()&&TissueCompetitionConfig.ENABLED.get()&&h.tissueInheritance().readyToHunt(h.tissueAge());
        var style=TissueEcotype.of(h.speciesId());
        var pack=new ArrayList<BlacklightInfectedHost>();
        BlacklightInfectedHost leader=null,guard=null,intruder=null;
        Mob best=null,rival=null;
        boolean localThreat=false;
        TissueCore signal=null;
        Role rivalry=Role.IDLE;
        double top=Double.NEGATIVE_INFINITY;
        // One local query. Never recruit a neighbor by changing its goal,
        // target, equipment, team, ownership, or navigation.
        for(var mob:nearby)if(mob instanceof BlacklightInfectedHost other&&neighbor(h,other)&&visible(h,other)){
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
                        ||"water".equals(h.family())&&!mob.isInWater()
                        ||!TissueCompetition.eligibleRival(h,mob)||!visible(h,mob))continue;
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
            boolean seen=TissueSensory.visuallyOpen(h,mob);
            var detected=TissueSensory.sense(h,mob,seen);
            if(!seen&&detected==null)continue;
            int hunters=0;
            for(var mate:pack){
                var other=MINDS.get(mate);
                if(mate.getTarget()==mob||other!=null&&other.role==Role.FLANK&&other.matches(mob)&&now<other.until)hunters++;
            }
            double hp=mob.getHealth()/mob.getMaxHealth();
            boolean local=near(m,mob);
            double score=TissuePack.hunt(h.distanceTo(mob),hp,hunters,hungry,local)
                    +style.preference(hunters,hp,local,mob.getBbWidth(),mob.getDeltaMovement().lengthSqr()>.01)
                    +(detected==null?0:5);
            if(!Double.isFinite(score))continue;
            boolean threatensHome=local&&(mob.getTarget()==h||mob.getTarget() instanceof BlacklightInfectedHost
                    ||mob.getTarget() instanceof com.codex.blacklight.entity.BlacklightHive);
            if(threatensHome&&!localThreat||threatensHome==localThreat&&score>top){
                top=score;best=mob;signal=detected;localThreat=threatensHome;
            }
        }
        // Do not abandon a rooted nest for unrelated distant prey.
        if(intruder!=null&&!localThreat&&best!=null&&!near(m,best))best=null;
        if(best!=null){
            boolean seen=TissueSensory.visuallyOpen(h,best);
            if(signal!=null&&!TissueSensory.focus(h,best,signal)&&!seen)return;
            for(var mate:pack)if(seen&&mate.getTarget()==best&&h.distanceToSqr(best)>25){
                var direction=toward(h,best);
                int side=mate.getUUID().compareTo(h.getUUID())<0?1:-1;
                var flank=best.position().subtract(direction.scale(2)).add(-direction.z*side*style.lateral,
                        style.vertical,direction.x*side*style.lateral);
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
        }else if(leader!=null&&h.distanceToSqr(leader)>style.regroup*style.regroup){
            m.set(Role.RALLY,leader,now);m.mate=leader.getId();
            route(h,m,leader.position().subtract(toward(h,leader).scale(style.regroup*.45)),.94);
        }else{
            var scent=TissueSensory.trail(h,now);
            if(scent!=null&&route(h,m,scent,.98))m.set(Role.TRACK,null,now);
            else m.set(Role.IDLE,null,now);
        }
    }
}
