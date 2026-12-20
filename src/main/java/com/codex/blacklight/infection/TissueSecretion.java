package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.registry.ModAttachments;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import static com.codex.blacklight.infection.TissueCore.*;

/** Server-only secretions. Stock is paid for once. A link, aim, alarm or
 * visual obstruction is transient and cannot be restored from foreign NBT. */
public final class TissueSecretion {
    private TissueSecretion(){}
    private static final String STOCK="BlacklightFilament";
    private static final Map<Mob,State> STATES=new WeakHashMap<>();
    private static final class State {
        long tick=Long.MIN_VALUE,charge,acid,venom,signal,ink,silk,spinner,jet,reactor;
        long until,fireAt,screenEnd;
        int victim=-1,aimId=-1;
        UUID victimUuid,aimUuid;
        Vec3 anchor,aim,cloud;
        BlockPos block;
        Direction face;
        boolean adhesive;
    }
    public static void clear(Mob m){
        if(m!=null&&!m.level().isClientSide){
            STATES.remove(m);
            m.getPersistentData().remove(STOCK);
        }
    }
    /** Prevent a second organ from starting during a paid pressurisation
     * or a release frame. Never prolong the lock across an interruption. */
    public static boolean venting(Mob m){
        if(m==null||m.level().isClientSide||STATES.isEmpty())return false;
        var s=STATES.get(m);
        if(s==null)return false;
        long now=m.level().getGameTime();
        return s.fireAt>0&&(s.aim!=null&&now<=s.fireAt||now==s.fireAt);
    }
    private static boolean bodyBusy(Mob m){
        return TissueActions.core(m)!=null||TissueActions.legacyStrike(m)
                ||m instanceof BlacklightInfectedHost h&&(!h.nativeAction().isEmpty()||h.vascular().active())
                ||!(m instanceof BlacklightInfectedHost)&&NativeTissueVascular.active(m);
    }
    public static int filament(Mob m){return Math.max(0,Math.min(6,m.getPersistentData().getInt(STOCK)));}
    public static boolean tethered(Mob m,LivingEntity victim){
        if(m==null||victim==null||m.level().isClientSide)return false;
        State s=STATES.get(m);
        return s!=null&&s.anchor!=null&&s.until>m.level().getGameTime()&&victim.getUUID().equals(s.victimUuid);
    }
    /** Called only by vision-based acquisition. Hearing, memory and damage
     * responses do not use this test. A screen stays at its release position. */
    public static boolean screened(LivingEntity observer,LivingEntity target){
        if(!(target instanceof Mob host)||observer==null||observer.level()!=target.level()
                ||host.level().isClientSide||STATES.isEmpty()||observer==target)return false;
        State s=STATES.get(host);
        if(s==null||s.cloud==null||host.level().getGameTime()>=s.screenEnd)return false;
        var eye=observer.getEyePosition();
        var delta=host.getEyePosition().subtract(eye);
        if(delta.lengthSqr()<.25)return false;
        double t=Math.max(0,Math.min(1,s.cloud.subtract(eye).dot(delta)/delta.lengthSqr()));
        return eye.add(delta.scale(t)).distanceToSqr(s.cloud)<1.55*1.55;
    }
    private static boolean able(Mob m){
        if(m.isNoAi()||m.isPassenger()||m.isVehicle()||!m.isAlive()||m.isRemoved()
                ||m.level().getDifficulty()==Difficulty.PEACEFUL||!TissueActions.eligible(m)
                ||TissueEcology.owned(m)||TissueCompetition.controls(m)
                ||com.codex.blacklight.combat.ImpactControl.stunned(m)
                ||ModAttachments.peekData(m,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY).active())return false;
        return m instanceof BlacklightInfectedHost host?!host.isEvolved()&&!host.giantBoss()&&host.tissueAge()>=TissueGrowth.MATURITY_TICKS
                :NativeInfection.age(m)>=TissueGrowth.MATURITY_TICKS;
    }
    private static boolean valid(Mob m,LivingEntity victim){
        return victim!=null&&victim.isAlive()&&!victim.isRemoved()&&victim.level()==m.level()
                &&!victim.isInvulnerable()&&!victim.isSpectator()&&!TissueCompetition.controls(victim)
                &&!InfectedAirContact.intercepts(m,victim)&&NativeInfectionCombat.validTarget(m,victim);
    }
    private static void trace(ServerLevel w,ParticleOptions type,Vec3 a,Vec3 b,int dots){
        for(int i=1;i<=dots;i++){
            Vec3 p=a.lerp(b,i/(double)dots);
            w.sendParticles(type,p.x,p.y,p.z,1,.025,.025,.025,0);
        }
    }
    private static boolean loaded(ServerLevel w,Vec3 a,Vec3 b){
        int x0=((int)Math.floor(Math.min(a.x,b.x)))>>4,x1=((int)Math.floor(Math.max(a.x,b.x)))>>4;
        int z0=((int)Math.floor(Math.min(a.z,b.z)))>>4,z1=((int)Math.floor(Math.max(a.z,b.z)))>>4;
        if(x1-x0>2||z1-z0>2)return false;
        for(int x=x0;x<=x1;x++)for(int z=z0;z<=z1;z++)if(!w.hasChunk(x,z))return false;
        return true;
    }
    private static BlockHitResult clip(Mob m,Vec3 a,Vec3 b){
        return m.level().clip(new ClipContext(a,b,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,m));
    }
    /** Test the actual first body before any effect. An ally or a closed
     * door may intercept a shot but can never receive its payload. */
    private static Vec3 intercept(ServerLevel w,Mob m,LivingEntity v,Vec3 end){
        Vec3 a=m.getEyePosition();
        if(!loaded(w,a,end))return null;
        var hit=clip(m,a,end);
        Vec3 b=hit.getType()==HitResult.Type.MISS?end:hit.getLocation();
        var box=v.getBoundingBox();
        Vec3 contact=box.contains(a)?a:box.clip(a,b).orElse(null);
        if(contact==null)return null;
        var volume=new AABB(a,contact).inflate(.04);
        for(var other:w.getEntitiesOfClass(LivingEntity.class,volume,
                e->e!=m&&e!=v&&e.isAlive()&&!e.isSpectator()&&e.isPickable())){
            var bounds=other.getBoundingBox();
            if(bounds.contains(a)||bounds.clip(a,contact).isPresent())return null;
        }
        return contact;
    }
    private static boolean conducting(ServerLevel w,Vec3 a,Vec3 b){
        int steps=Math.max(2,(int)Math.ceil(a.distanceTo(b)*3));
        for(int i=0;i<=steps;i++){
            Vec3 p=a.lerp(b,i/(double)steps);
            BlockPos cell=BlockPos.containing(p);
            var fluid=w.getFluidState(cell);
            if(!fluid.is(FluidTags.WATER)||p.y-cell.getY()>fluid.getHeight(w,cell))return false;
        }
        return true;
    }
    private static boolean electricReach(ServerLevel w,Vec3 origin,Vec3 target,double range){
        return range<=2.4||range<=6&&conducting(w,origin,target);
    }
    /** Probe only. No stock is spent, clocks advanced or targets assigned here.
     * Neither discharge nor reactor vent can hit a mechanical hull. */
    public static boolean canEngageAir(Mob m,LivingEntity victim){
        if(m==null||victim==null||!(m.level() instanceof ServerLevel w)
                ||m.distanceToSqr(victim)>100||InfectedAirContact.aircraft(victim)!=null)return false;
        Vec3 origin=m.getEyePosition(),target=victim.getBoundingBox().getCenter();
        double range=origin.distanceTo(target);
        if(!(range>=.01&&range<=6)||!able(m)||!valid(m,victim)||!TissueSensory.visuallyOpen(m,victim))return false;
        var s=STATES.get(m);
        boolean paid=s!=null&&s.aim!=null&&!s.adhesive&&w.getGameTime()<=s.fireAt
                &&s.aimId==victim.getId()&&victim.getUUID().equals(s.aimUuid);
        if(!paid&&(m instanceof BlacklightInfectedHost h?h.tissueNutrition():NativeTissue.nutrition(m))<4)return false;
        if(!paid&&(s!=null&&s.aim!=null||bodyBusy(m)))return false;
        long now=w.getGameTime();
        boolean reactor=paid||(s==null||now>=s.reactor)&&TissueActions.power(m,BIPARTITE_REACTOR)>0;
        if(!reactor&&(s!=null&&now<s.charge||TissueActions.power(m,ELECTRIC_ORGAN)<=0))return false;
        return intercept(w,m,victim,target)!=null&&(reactor||electricReach(w,origin,target,range));
    }
    private static void sever(State s){
        s.anchor=null;s.victim=-1;s.victimUuid=null;s.block=null;s.face=null;
    }
    private static void filamentTick(Mob m,ServerLevel w,State s,long now){
        if(!(w.getEntity(s.victim) instanceof LivingEntity v)||!v.getUUID().equals(s.victimUuid)
                ||!valid(m,v)||m.distanceToSqr(v)>144||!w.hasChunkAt(s.block)){sever(s);return;}
        Vec3 a=v.getBoundingBox().getCenter();
        if(a.distanceToSqr(s.anchor)>25||!loaded(w,a,s.anchor)){sever(s);return;}
        // Cross the sampled plane slightly. Removing a support or putting
        // another collision face between prey and root severs it immediately.
        var hit=clip(m,a,s.anchor.add(Vec3.atLowerCornerOf(s.face.getNormal()).scale(-.05)));
        if(hit.getType()!=HitResult.Type.BLOCK||!hit.getBlockPos().equals(s.block)
                ||hit.getDirection()!=s.face||hit.getLocation().distanceToSqr(s.anchor)>.04){sever(s);return;}
        if(now>=s.until){
            m.getPersistentData().putInt(STOCK,Math.min(6,filament(m)+1));
            sever(s);return;
        }
        var dir=s.anchor.subtract(a);
        var pull=dir.normalize().scale(Math.min(.14,Math.max(0,dir.length()-.60)*.08));
        v.setDeltaMovement(v.getDeltaMovement().multiply(.50,.85,.50).add(pull));v.hurtMarked=true;
        if((now&3)==0)trace(w,ParticleTypes.END_ROD,s.anchor,a,5);
    }
    private static boolean castFilament(Mob m,ServerLevel w,State s,LivingEntity v,Vec3 center,long now){
        var down=center.add(0,-(Math.min(3,v.getBbHeight()*.5)+1.35),0);
        if(!loaded(w,center,down))return false;
        var root=clip(m,center,down);
        if(root.getType()!=HitResult.Type.BLOCK||root.getDirection()!=Direction.UP)return false;
        s.anchor=root.getLocation();s.block=root.getBlockPos().immutable();s.face=root.getDirection();
        s.victim=v.getId();s.victimUuid=v.getUUID();s.until=now+38;s.spinner=now+72;s.fireAt=now;TissueSpecialized.flash(m,SPINNERET);
        m.getPersistentData().putInt(STOCK,filament(m)-2);
        trace(w,ParticleTypes.END_ROD,m.getEyePosition(),center,7);
        filamentTick(m,w,s,now);
        return true;
    }
    private static void vent(Mob m,ServerLevel w,State s,long now){
        if(now<s.fireAt){
            if((now&1)==0)trace(w,s.adhesive?ParticleTypes.ITEM_SLIME:ParticleTypes.SMOKE,
                    m.getEyePosition(),m.getEyePosition().add(s.aim.scale(.32)),1);
            return;
        }
        var dir=s.aim;
        s.aim=null;
        TissueSpecialized.flash(m,s.adhesive?ADHESIVE_PAPILLA:BIPARTITE_REACTOR);
        if(!(w.getEntity(s.aimId) instanceof LivingEntity v)||!v.getUUID().equals(s.aimUuid)||!valid(m,v)
                ||!TissueSensory.visuallyOpen(m,v)||m.distanceToSqr(v)>100)return;
        Vec3 start=m.getEyePosition();
        if(s.adhesive){
            // Two offset jets converge across the saved aim. A moving prey can dodge both.
            float twist=(float)Math.sin(now*.43)*.045F;
            for(int sign=-1;sign<=1;sign+=2){
                Vec3 end=start.add(dir.yRot(twist*sign).scale(7));
                Vec3 at=intercept(w,m,v,end);
                if(at==null)continue;
                trace(w,ParticleTypes.ITEM_SLIME,start,at,8);
                v.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,36,2),m);
                return;
            }
        }else{
            var at=intercept(w,m,v,start.add(dir.scale(6)));
            if(at==null)return;
            trace(w,ParticleTypes.FLAME,start,at,9);
            v.hurt(TissueAttackSource.mobAttack(m),3.5F);
        }
    }
    private static void alarm(Mob m,ServerLevel w,LivingEntity prey){
        int count=0;
        String type=m instanceof BlacklightInfectedHost h?h.speciesId():null;
        var listeners=new java.util.ArrayList<Mob>(12);
        w.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(Mob.class),m.getBoundingBox().inflate(9),
                e->e!=m&&e.getType()==m.getType()&&e.getTarget()==null,listeners,12);
        for(var other:listeners){
            if(other.getTarget()!=null||other.distanceToSqr(m)>81||other.distanceToSqr(prey)>144
                    ||type!=null&&(!(other instanceof BlacklightInfectedHost h)||!type.equals(h.speciesId()))
                    ||!able(other)||!valid(other,prey)||bodyBusy(other)||!other.hasLineOfSight(m))continue;
            if(!(other instanceof BlacklightInfectedHost)&&(!other.getNavigation().isDone()
                    ||other.goalSelector.getAvailableGoals().stream().anyMatch(g->g.isRunning()
                        &&g.getPriority()<=1&&!g.getGoal().getFlags().isEmpty())))continue;
            // Hearing is independent of ink. Look towards a local source,
            // acquiring only a visible prey through the mob's own target API.
            other.getLookControl().setLookAt(m,28,24);
            if(TissueSensory.visuallyOpen(other,prey)&&other.hasLineOfSight(prey))other.setTarget(prey);
            if(++count==3)break;
        }
        w.sendParticles(ParticleTypes.CRIMSON_SPORE,m.getX(),m.getEyeY(),m.getZ(),8,.36,.21,.36,.02);
    }
    public static void contact(Mob m,LivingEntity victim,TissueCore core){
        if(m==null||core==null||!(m.level() instanceof ServerLevel w)||!able(m)||!valid(m,victim))return;
        var real=m.getBoundingBox().inflate(1.65,.85,1.65).intersects(victim.getBoundingBox());
        if(!real||!m.hasLineOfSight(victim))return;
        var s=STATES.computeIfAbsent(m,k->new State());
        long now=w.getGameTime();
        boolean puncture=switch(core){
            case JAW,CHELA,BLADE,HORN,PHARYNX,CNIDOCYTE,EXTRAORAL->true;
            default->false;
        };
        if(puncture&&now>=s.venom&&TissueActions.power(m,VENOM_GLAND)>0
                &&victim.canBeAffected(new MobEffectInstance(MobEffects.POISON,65,0))&&TissueActions.spend(m,2)){
            s.venom=now+95;TissueSpecialized.flash(m,VENOM_GLAND);
            victim.addEffect(new MobEffectInstance(MobEffects.POISON,65,0),m);
        }
        if(now>=s.acid&&TissueActions.power(m,CORROSIVE_GLAND)>0&&TissueActions.spend(m,3)){
            s.acid=now+110;TissueSpecialized.flash(m,CORROSIVE_GLAND);
            // Reversible exposure only. Never remove blocks or damage equipment.
            victim.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,65,0),m);
            w.sendParticles(ParticleTypes.ITEM_SLIME,victim.getX(),victim.getEyeY(),victim.getZ(),6,.21,.16,.21,.02);
        }
        if(now>=s.signal&&TissueActions.power(m,ALARM_GLAND)>0&&TissueActions.spend(m,1)){
            s.signal=now+130;TissueSpecialized.flash(m,ALARM_GLAND);alarm(m,w,victim);
        }
    }
    public static void tick(Mob m){
        if(m==null||!(m.level() instanceof ServerLevel w))return;
        var s=STATES.get(m);
        long now=w.getGameTime();
        boolean sample=(m.tickCount+m.getId())%5==0;
        if(s!=null&&s.tick==now)return;
        if(!sample&&(s==null||s.aim==null&&s.anchor==null))return;
        if(!able(m)){
            if(s!=null){s.aim=null;sever(s);}
            return;
        }
        if(s==null){
            if(!sample||m.getTarget()==null&&TissueActions.power(m,SILK_GLAND)<=0&&TissueActions.power(m,INK_SAC)<=0)return;
            s=new State();STATES.put(m,s);
        }
        s.tick=now;
        if(s.anchor!=null)filamentTick(m,w,s,now);
        if(s.aim!=null){
            if(now>s.fireAt||bodyBusy(m)){s.aim=null;return;}
            vent(m,w,s,now);return;
        }
        if(!sample)return;
        if(now>=s.silk&&filament(m)<=4&&TissueActions.power(m,SILK_GLAND)>0&&TissueActions.spend(m,2)){
            s.silk=now+100;TissueSpecialized.flash(m,SILK_GLAND);
            m.getPersistentData().putInt(STOCK,filament(m)+2);
        }
        if(m.hurtTime>0&&now>=s.ink&&TissueActions.power(m,INK_SAC)>0&&TissueActions.spend(m,3)){
            s.ink=now+150;TissueSpecialized.flash(m,INK_SAC);s.cloud=m.getEyePosition();s.screenEnd=now+44;
        }
        if(s.cloud!=null&&now<s.screenEnd)
            w.sendParticles(ParticleTypes.SQUID_INK,s.cloud.x,s.cloud.y,s.cloud.z,12,.66,.48,.66,.04);
        var victim=NativeInfectionCombat.target(m);
        if(victim==null||m.distanceToSqr(victim)>100||bodyBusy(m)||!valid(m,victim)||!TissueSensory.visuallyOpen(m,victim))return;
        // Fast negative path. No terrain or entity query until an organ is ready.
        boolean electricity=now>=s.charge&&TissueActions.power(m,ELECTRIC_ORGAN)>0;
        boolean silk=now>=s.spinner&&s.anchor==null&&filament(m)>=2&&TissueActions.power(m,SPINNERET)>0;
        boolean adhesive=now>=s.jet&&TissueActions.power(m,ADHESIVE_PAPILLA)>0;
        boolean reactor=now>=s.reactor&&TissueActions.power(m,BIPARTITE_REACTOR)>0;
        if(!electricity&&!silk&&!adhesive&&!reactor)return;
        Vec3 target=victim.getBoundingBox().getCenter(),origin=m.getEyePosition();
        double range=origin.distanceTo(target);
        if(range>7||range<.01)return;
        Vec3 contact=intercept(w,m,victim,target);
        if(contact==null)return;
        if(silk&&castFilament(m,w,s,victim,target,now))return;
        if(electricity&&electricReach(w,origin,target,range)&&TissueActions.spend(m,4)){
            s.charge=now+96;s.fireAt=now;TissueSpecialized.flash(m,ELECTRIC_ORGAN);
            trace(w,ParticleTypes.ELECTRIC_SPARK,origin,contact,8);
            victim.hurt(TissueAttackSource.mobAttack(m),3F);
            return;
        }
        if((adhesive||reactor&&range<=6)&&TissueActions.spend(m,adhesive?2:4)){
            s.aim=target.subtract(origin).normalize();s.aimId=victim.getId();s.aimUuid=victim.getUUID();
            s.adhesive=adhesive;s.fireAt=now+(adhesive?5:10);
            if(adhesive)s.jet=now+90;else s.reactor=now+125;
        }
    }
}
