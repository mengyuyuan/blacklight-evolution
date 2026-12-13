package com.codex.blacklight.infection;

import com.codex.blacklight.combat.ConsumeControl;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import static com.codex.blacklight.infection.TissueCore.*;

/** Sensory evidence is local to a real target or a pack's existing survey.
 * No extra entity searches, permanent marks, target writes or native path changes. */
public final class TissueSensory {
    private TissueSensory(){}
    private static final Map<Mob,State> STATES=new WeakHashMap<>();
    private static final class State {
        long next,wing,tail,pad,balance,focus,expires;
        UUID observed;
        Vec3 scent;
        TissueCore sense;
    }
    public static void clear(Mob m){if(m!=null&&!m.level().isClientSide)STATES.remove(m);}
    private static boolean free(Mob m){
        if(m.isNoAi()||m.hurtTime>0||m.isInLava()||m.isRemoved()||m.level().getDifficulty()==Difficulty.PEACEFUL
                ||!TissueActions.eligible(m)||TissueEcology.owned(m)||TissueCompetition.controls(m)
                ||ConsumeControl.ownsMotion(m)||!TissueCompetition.free(m)||TissueActions.core(m)!=null)return false;
        if(m instanceof BlacklightInfectedHost h)return h.tissueAge()>=TissueGrowth.MATURITY_TICKS
                &&!h.isEvolved()&&!h.isMetamorphosing()&&!h.isColossusStaggered()&&!h.giantBoss()
                &&!h.devourerIdentity()&&!DevourerFeedingSystem.isDevourer(h)
                &&!h.vascular().active()&&!h.vascular().seeking()&&h.nativeAction().isEmpty()&&h.tissueStrikeElapsed(0)<0;
        return NativeInfection.age(m)>=TissueGrowth.MATURITY_TICKS&&!NativeTissueVascular.active(m);
    }
    private static boolean has(Mob m,TissueCore core){return TissueActions.power(m,core)>0;}
    private static boolean pulse(Mob m,TissueCore core){
        if(!TissueActions.spend(m,1))return false;
        TissueSpecialized.flash(m,core);return true;
    }
    private static boolean wetLine(Mob m,LivingEntity v){
        if(!m.isInWater()||!v.isInWater())return false;
        var a=m.getBoundingBox().getCenter();var b=v.getBoundingBox().getCenter();
        int n=Math.max(1,(int)Math.ceil(a.distanceTo(b)*2));
        if(n>24)return false;
        for(int i=0;i<=n;i++){
            var point=a.lerp(b,i/(double)n);var p=BlockPos.containing(point);var level=m.level();
            if(!level.hasChunkAt(p))return false;
            var fluid=level.getFluidState(p);
            if(!fluid.is(FluidTags.WATER)||point.y-p.getY()>fluid.getHeight(level,p))return false;
        }
        return true;
    }
    static boolean visuallyOpen(Mob m,LivingEntity v){
        return !TissueSecretion.screened(m,v)&&(!(v instanceof Mob mob)||!TissueSpecialized.concealed(mob));
    }
    static boolean relevant(TissueCore c){
        return c==PATAGIAL_WING||c==CAUDAL_PROPULSOR||c==SETAL_PAD||c==VESTIBULAR_ORGAN
                ||c==COMPOUND_EYE||c==INFRARED_PIT||c==ECHOLOCATION||c==OLFACTORY_TURBINATE
                ||c==ELECTRORECEPTOR||c==LATERAL_LINE;
    }
    private static boolean equipped(Mob m){
        var body=TissueSubject.of(m);if(body==null)return false;
        if(relevant(body.core()))return true;
        for(var core:body.inheritance().organs().keySet())if(relevant(core))return true;
        return false;
    }
    static double wingLoad(double width,double height){
        if(!(width>0)||!(height>0)||!Double.isFinite(width)||!Double.isFinite(height))return 0;
        return Math.min(1,1.5/Math.max(1,width*height));
    }
    static int focusDuration(TissueCore core){return core==ECHOLOCATION?44:28;}
    /** Caller has already checked a clear physical line. Sound and water
     * signals ignore optical camouflage, never walls or a break in the water. */
    static TissueCore sense(Mob m,LivingEntity prey,boolean visible){
        double d=m.distanceToSqr(prey);
        if(d>196||!TissueActions.eligible(m)||!equipped(m))return null;
        var s=STATES.get(m);long now=m.level().getGameTime();
        if(s!=null&&now<s.focus&&!prey.getUUID().equals(s.observed))return null;
        if((s==null||now>=s.focus)&&(m instanceof BlacklightInfectedHost h?h.tissueNutrition():NativeTissue.nutrition(m))<=0)return null;
        boolean moving=prey.getDeltaMovement().lengthSqr()>.0025;
        if(d<=100&&m.isInWater()&&prey.isInWater()){
            if(moving&&has(m,LATERAL_LINE)&&wetLine(m,prey))return LATERAL_LINE;
            if(d<=36&&has(m,ELECTRORECEPTOR)&&wetLine(m,prey))return ELECTRORECEPTOR;
        }
        if(visible){
            if(moving&&has(m,COMPOUND_EYE))return COMPOUND_EYE;
            if(d<=100&&has(m,INFRARED_PIT)&&(prey.isOnFire()||!prey.isInWater()&&
                    (prey instanceof Animal||prey instanceof AbstractVillager||prey instanceof Player)
                    &&m.level().getMaxLocalRawBrightness(prey.blockPosition())<10))return INFRARED_PIT;
        }
        if(d<=100&&!m.isInWater()&&!prey.isInWater()&&has(m,ECHOLOCATION))return ECHOLOCATION;
        if(d<=64&&moving&&!m.isInWaterOrRain()&&!prey.isInWaterOrRain()&&has(m,OLFACTORY_TURBINATE))return OLFACTORY_TURBINATE;
        return null;
    }
    /** Returns false if a hidden prey could not actually be sensed at contact. */
    static boolean focus(Mob m,LivingEntity prey,TissueCore core){
        long now=m.level().getGameTime();var s=STATES.computeIfAbsent(m,x->new State());
        if(now<s.focus)return core==s.sense&&prey.getUUID().equals(s.observed);
        if(!pulse(m,core))return false;
        s.observed=prey.getUUID();s.sense=core;s.focus=now+focusDuration(core);
        if(core==ECHOLOCATION&&m.level() instanceof ServerLevel level){
            level.playSound(null,m.blockPosition(),SoundEvents.BAT_AMBIENT,SoundSource.HOSTILE,.42F,1.6F);
            level.sendParticles(ParticleTypes.END_ROD,m.getX(),m.getEyeY(),m.getZ(),4,.15,.1,.15,.025);
        }
        return true;
    }
    private static void track(Mob m,LivingEntity v,State s,long now){
        if(!NativeInfectionCombat.validTarget(m,v)||v.isInvulnerable()||v.isSpectator()
                ||v instanceof Mob other&&(TissueEcology.owned(other)||TissueCompetition.controls(other))
                ||m.distanceToSqr(v)>196||!m.hasLineOfSight(v))return;
        var organ=sense(m,v,visuallyOpen(m,v));
        if(organ==null||!focus(m,v,organ))return;
        // A moving, actually observed body leaves a fading position, never
        // a tracking link to its future coordinates through a wall.
        if(organ==OLFACTORY_TURBINATE){
            s.scent=v.position();s.expires=now+70;
        }
        var aim=v.getBoundingBox().getCenter().subtract(m.getBoundingBox().getCenter());
        if(organ==COMPOUND_EYE||organ==LATERAL_LINE)aim=aim.add(v.getDeltaMovement().scale(2));
        if(m instanceof BlacklightInfectedHost){
            var point=m.getBoundingBox().getCenter().add(aim);
            m.getLookControl().setLookAt(point.x,point.y,point.z,38,25);
        }
        // Existing pursuit only. Preserve foreign controllers, stationary
        // actions, strafing and knockback; never issue a Brain/navigation order.
        var velocity=m.getDeltaMovement();
        if(aim.lengthSqr()>4&&velocity.lengthSqr()>.003&&velocity.lengthSqr()<.16
                &&velocity.normalize().dot(aim.normalize())>.65){
            var drive=aim.normalize().scale(organ==LATERAL_LINE?.038:.022);
            if(!m.isInWater()&&!"air".equals(TissueActions.family(m)))drive=drive.multiply(1,0,1);
            m.setDeltaMovement(velocity.add(drive));
        }
    }
    static Vec3 trail(BlacklightInfectedHost h,long now){
        var s=STATES.get(h);
        if(s==null||s.scent==null)return null;
        if(now>=s.expires||h.isInWaterOrRain()||!has(h,OLFACTORY_TURBINATE)){s.scent=null;return null;}
        var p=s.scent;s.scent=null;
        return h.distanceToSqr(p)>2.25&&h.distanceToSqr(p)<=100?p:null;
    }
    private static void move(Mob m,State s,long now,LivingEntity target){
        var velocity=m.getDeltaMovement();
        if(m.isInWater()){
            if(now>=s.tail&&velocity.lengthSqr()>.0025&&velocity.lengthSqr()<.16
                    &&has(m,CAUDAL_PROPULSOR)&&pulse(m,CAUDAL_PROPULSOR)){
                s.tail=now+16;
                m.setDeltaMovement(velocity.add(velocity.normalize().scale(.085)));
            }
        }else if(!m.onGround()&&velocity.y<-.21&&has(m,PATAGIAL_WING)){
            if(now>=s.wing){
                if(!pulse(m,PATAGIAL_WING))return;
                s.wing=now+20;
            }
            double lift=wingLoad(m.getBbWidth(),m.getBbHeight());
            var forward=velocity.multiply(1,0,1).normalize();
            if(velocity.horizontalDistanceSqr()>.15)forward=Vec3.ZERO;
            m.setDeltaMovement(velocity.add(forward.scale(.045*lift)).add(0,Math.min(.42,-velocity.y*.62)*lift,0));
            m.fallDistance*=1-.27F*(float)lift;
        }else if(m.horizontalCollision&&target!=null&&target.getY()>m.getY()+.5&&now>=s.pad
                &&has(m,SETAL_PAD)&&hasWall(m)&&pulse(m,SETAL_PAD)){
            s.pad=now+12;
            m.setDeltaMovement(velocity.x,Math.max(.31,velocity.y),velocity.z);
        }
        if(now>=s.balance&&target!=null&&velocity.horizontalDistanceSqr()>.005
                &&velocity.horizontalDistanceSqr()<.25&&has(m,VESTIBULAR_ORGAN)){
            float course=(float)(Mth.atan2(-velocity.x,velocity.z)*Mth.RAD_TO_DEG);
            if(Math.abs(Mth.wrapDegrees(course-m.yBodyRot))>32&&pulse(m,VESTIBULAR_ORGAN)){
                s.balance=now+16;
                m.yBodyRot=Mth.approachDegrees(m.yBodyRot,course,26);
                m.setYRot(Mth.approachDegrees(m.getYRot(),course,14));
            }
        }
    }
    private static boolean hasWall(Mob m){
        var box=m.getBoundingBox().deflate(0,.04,0).inflate(.065,0,.065);
        return m.level().hasChunksAt(BlockPos.containing(box.minX,box.minY,box.minZ),
                BlockPos.containing(box.maxX,box.maxY,box.maxZ))
                &&m.level().getBlockCollisions(m,box).iterator().hasNext();
    }
    public static void tick(Mob m){
        if(m==null||!(m.level() instanceof ServerLevel level))return;
        var s=STATES.computeIfAbsent(m,x->new State());long now=level.getGameTime();
        if(now<s.next)return;
        s.next=now+4;
        if(!equipped(m)||!free(m))return;
        LivingEntity target=m.getTarget();
        if(target==null&&!(m instanceof BlacklightInfectedHost))target=NativeInfectionCombat.target(m);
        if(target!=null&&(!target.isAlive()||target.level()!=level||target.isRemoved()))target=null;
        move(m,s,now,target);
        if(target!=null)track(m,target,s,now);
    }
}
