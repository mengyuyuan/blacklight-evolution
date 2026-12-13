package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.Map;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import static com.codex.blacklight.infection.TissueAdaptationState.*;

/** One observation for one real loaded second. No simulated time, off-screen
 * reputation, chunk tickets or neighbour searches. The wire carries only the decision. */
public final class TissueRemodeling {
    private TissueRemodeling(){}
    private static final Habitat[] ENV=Habitat.values();
    public static final int SETTLE=45,GUARD_HITS=4;
    public static final String MEMORY="RemodelMemory";
    private record Cache(CompoundTag key,TissueAdaptationState value){}
    private static final Map<Mob,Cache> NATIVE=java.util.Collections.synchronizedMap(new WeakHashMap<>());
    public static void forget(Mob mob){NATIVE.remove(mob);}
    public static TissueAdaptationState state(Mob mob){
        if(mob instanceof BlacklightInfectedHost h)return h.adaptation();
        var input=mob.level().isClientSide?NativeTissue.snapshot(mob):mob.getPersistentData().getCompound(NativeInfection.DATA);
        var cached=NATIVE.get(mob);
        if(cached!=null&&cached.key()==input.get(KEY))return cached.value();
        var state=TissueAdaptationState.read(input,BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString(),mob.getUUID());
        NATIVE.put(mob,new Cache(input.contains(KEY,10)?input.getCompound(KEY):null,state));
        return state;
    }
    private static boolean allowed(Mob mob){
        if(!TissueNicheSystem.enabled()||mob.isPassenger()||mob.isRemoved()||!mob.isAlive()
                ||mob instanceof OwnableEntity owned&&owned.getOwnerUUID()!=null)return false;
        if(mob instanceof BlacklightInfectedHost h)
            return !h.isEvolved()&&!h.isMetamorphosing()&&!h.devourerIdentity()
                    &&!h.giantBoss()&&!DevourerFeedingSystem.isDevourer(h);
        return NativeTissueVitals.eligible(mob);
    }
    public static boolean projectile(Mob mob,DamageSource source){
        return source!=null&&(source.getDirectEntity() instanceof Projectile||source.is(DamageTypeTags.IS_PROJECTILE))
                &&source.getEntity()!=mob&&!(source.getEntity() instanceof LivingEntity l&&mob.isAlliedTo(l))
                &&!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
    }
    public static void receipt(Mob mob,DamageSource source,CompoundTag memory){
        if(mob.level().isClientSide||!projectile(mob,source)||!allowed(mob))return;
        shot(memory,mob.level().getGameTime());
    }
    public static void nativeReceipt(Mob mob,DamageSource source){
        if(!projectile(mob,source)||!allowed(mob))return;
        var data=mob.getPersistentData().getCompound(NativeInfection.DATA);
        var memory=data.getCompound(MEMORY);
        shot(memory,mob.level().getGameTime());data.put(MEMORY,memory);
    }
    public static void shot(CompoundTag memory,long now){
        long last=memory.getLong("LastHit");
        if(memory.contains("LastHit",99)&&now>=last&&now-last<12)return;
        memory.putInt("Shots",Math.min(GUARD_HITS,Math.max(0,memory.getInt("Shots"))+1));
        memory.putLong("LastHit",now);memory.putInt("Quiet",0);
    }
    static Habitat environment(Mob mob,ServerLevel level){
        if(level.dimension()==Level.NETHER)return Habitat.NETHER;
        if(mob.isInWater())return Habitat.WATER;
        var pos=mob.blockPosition();
        if(pos.getY()<level.getSeaLevel()-4&&level.getBrightness(LightLayer.SKY,pos)<3&&!level.canSeeSky(pos))return Habitat.CAVE;
        if(level.getBiome(pos).value().getBaseTemperature()<=.15F||mob.isInPowderSnow
                ||level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.POWDER_SNOW))return Habitat.FROST;
        return Habitat.NONE;
    }
    static Habitat sample(CompoundTag data,Habitat here,Habitat last){
        Habitat next=last;
        for(Habitat h:ENV){
            if(h==Habitat.NONE)continue;
            int past=Math.min(SETTLE,Math.max(0,data.getInt(h.name())));
            if(h==here){
                int n=Math.min(SETTLE,past+1);data.putInt(h.name(),n);
                if(n==SETTLE)next=h;
            }else if(past>1)data.putInt(h.name(),past-1);
            else if(past!=0)data.remove(h.name());
        }
        int hits=data.getInt("Shots");
        if(hits>0&&hits<GUARD_HITS){
            int quiet=data.getInt("Quiet")+1;
            if(quiet>=60){data.putInt("Shots",hits-1);quiet=0;}
            data.putInt("Quiet",quiet);
        }
        return next;
    }
    /** A committed branch only changes on new evidence; rapidly crossing a biome
     * boundary and reloading a saved world never reroll the same animal. */
    public static TissueAdaptationState learn(TissueAdaptationState previous,CompoundTag memory,
            TissueInheritance genes,String id,UUID uuid,long age,long now,Habitat seen,boolean busy){
        var habitat=sample(memory,seen,previous.habitat());
        int stage=stage(age);
        boolean ready=stage>0&&!busy&&previous.progress(now,0)>=1;
        if(!ready)return previous;
        boolean guard=previous.armored()||memory.getInt("Shots")>=GUARD_HITS;
        boolean elite=previous.elite()||stage==3&&rare(uuid);
        boolean newDiet=genes.meals()>memory.getLong("Meals")&&!TissueDevelopment.integrating(genes);
        if(!newDiet&&previous.stage()>=stage&&guard==previous.armored()&&habitat==previous.habitat()&&previous.elite()==elite)return previous;
        Trait trait=previous.trait();String donor=previous.donor();
        if(newDiet){
            memory.putLong("Meals",genes.meals());
            var diet=TissueAdaptationState.diet(genes.sources(),trait);
            if(diet.trait()!=Trait.NONE){trait=diet.trait();donor=diet.donor();}
        }
        if(previous.stage()==stage&&trait==previous.trait()&&guard==previous.armored()&&habitat==previous.habitat()
                &&elite==previous.elite()&&donor.equals(previous.donor()))return previous;
        int branch=direction(TissueVariation.select(id,uuid),trait,habitat,guard);
        return new TissueAdaptationState(branch,trait,habitat,guard,elite,now,donor,stage);
    }
    public static void rememberPrey(BlacklightInfectedHost h,CompoundTag memory,Mob prey){
        if(!allowed(h)||!h.hasMultipartBody()||h.level().isClientSide||prey.isAlive()||prey.getKillCredit()!=h)return;
        String id=BuiltInRegistries.ENTITY_TYPE.getKey(prey.getType()).toString();
        if(id.length()<=256)memory.putString("LastPrey",id);
    }
    public static TissueAdaptationState observe(Mob mob,ServerLevel level,CompoundTag memory,
            TissueInheritance genes,long age,TissueAdaptationState old){
        if(!allowed(mob)||com.codex.blacklight.config.GameplayBalanceConfig.value(
                com.codex.blacklight.config.GameplayBalanceConfig.INTEGRATION_SPEED)<=0)return old;
        String species=mob instanceof BlacklightInfectedHost h?h.speciesId():BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        boolean busy=TissueCompetition.controls(mob)||TissueActions.core(mob)!=null||
                mob instanceof BlacklightInfectedHost h&&(!h.nativeAction().isEmpty()||h.tissueStrikeElapsed(0)>=0);
        var here=environment(mob,level);
        // Carry fractional observation credit only in the current habitat.
        if(here!=Habitat.NONE){
            String key="Evidence"+here.name();
            double credit=memory.getDouble(key)+EvolutionLedger.stats(mob).traits().adaptationBonus();
            if(credit>=1)memory.putInt(here.name(),(int)Math.min(SETTLE,memory.getInt(here.name())+Math.floor(credit)));
            if(credit>0)memory.putDouble(key,credit-Math.floor(credit));
        }
        var out=learn(old,memory,genes,species,mob.getUUID(),age,level.getGameTime(),here,busy);
        if(mob instanceof BlacklightInfectedHost h&&h.hasMultipartBody()&&!busy&&out.active()
                &&old.progress(level.getGameTime(),0)>=1&&memory.contains("LastPrey",8)){
            String prey=memory.getString("LastPrey");memory.remove("LastPrey");
            if(!prey.isBlank()&&prey.length()<=256&&!prey.equals(out.donor())){
                var trait=classify(prey,new TissueInheritance.BodySource(1,0,0,1));
                int branch=direction(TissueVariation.select(species,h.getUUID()),trait,out.habitat(),out.armored());
                out=new TissueAdaptationState(branch,trait,out.habitat(),out.armored(),out.elite(),level.getGameTime(),prey,out.stage());
            }
        }
        if(out!=old){
            double size=Math.min(1.1,mob.getBbWidth()*.36);
            level.sendParticles(ParticleTypes.CRIMSON_SPORE,mob.getX(),mob.getY()+mob.getBbHeight()*.6,
                    mob.getZ(),out.elite()?18:8,size,size*.8,size,.014);
            level.playSound(null,mob.blockPosition(),SoundEvents.SCULK_CATALYST_BLOOM,
                    SoundSource.HOSTILE,out.elite()?.78F:.46F,out.elite()?.59F:.78F);
        }
        return out;
    }
    public static void nativeStep(Mob mob,ServerLevel level,CompoundTag data,TissueInheritance genes,long age){
        var memory=data.getCompound(MEMORY);
        var old=state(mob);
        var next=observe(mob,level,memory,genes,age,old);
        if(!memory.isEmpty())data.put(MEMORY,memory);
        if(next!=old)data.put(KEY,next.write());
    }
    /** Execute secondary traits only after a confirmed organ contact on the server. */
    public static void onContact(Mob mob,LivingEntity target,TissueCore core){
        if(!(mob.level() instanceof ServerLevel level)||!target.isAlive()||mob.isAlliedTo(target)||!allowed(mob))return;
        var s=state(mob);
        if(!s.active()||s.progress(level.getGameTime(),0)<1)return;
        if(s.habitat()==Habitat.FROST&&target.canFreeze()){
            target.setTicksFrozen(Math.min(target.getTicksRequiredToFreeze()+10,target.getTicksFrozen()+65));
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,36,0),mob);
            level.sendParticles(ParticleTypes.SNOWFLAKE,target.getX(),target.getY()+.6,target.getZ(),8,.3,.3,.3,.04);
        }
        if(s.habitat()==Habitat.NETHER&&!target.fireImmune()&&!target.isInWater())target.setRemainingFireTicks(Math.max(target.getRemainingFireTicks(),55));
        if(s.trait()==Trait.VENOM&&core==TissueCore.CNIDOCYTE)target.addEffect(new MobEffectInstance(MobEffects.POISON,46,0),mob);
        // Elite siphon: re-seal tissue only while a real, paid claw or blade connects.
        if(!s.elite()||core!=TissueCore.CHELA&&core!=TissueCore.BLADE||mob.getHealth()>=mob.getMaxHealth())return;
        var timer=mob.getPersistentData();
        long now=level.getGameTime(),last=timer.getLong("BlacklightLastSiphon");
        if(timer.contains("BlacklightLastSiphon",99)&&now>=last&&now-last<140)return;
        if(!TissueActions.spend(mob,2))return;
        timer.putLong("BlacklightLastSiphon",now);
        mob.heal(Math.min(6F,mob.getMaxHealth()*.055F));
        target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,50,0),mob);
        var from=target.getBoundingBox().getCenter();var to=mob.getBoundingBox().getCenter();
        for(int i=0;i<8;i++){
            var point=from.lerp(to,i/7.0);
            level.sendParticles(ParticleTypes.CRIMSON_SPORE,point.x,point.y,point.z,2,.06,.06,.06,.01);
        }
    }
}
