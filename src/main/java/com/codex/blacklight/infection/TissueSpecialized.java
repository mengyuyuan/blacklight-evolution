package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import static com.codex.blacklight.infection.TissueCore.*;

/** Local resources belong to the actual living owner. Never clone them into prey, a disguise or a child. */
public final class TissueSpecialized {
    private TissueSpecialized(){}
    static final String KEY="BlacklightSpecialization";
    private static CompoundTag peek(Mob m){return m.getPersistentData().getCompound(KEY);}
    private static CompoundTag state(Mob m){
        var data=m.getPersistentData();
        if(!data.contains(KEY,10))data.put(KEY,new CompoundTag());
        return data.getCompound(KEY);
    }
    private static long now(Mob m){return m.level().getGameTime();}
    static boolean has(Mob m,TissueCore c){return TissueActions.power(m,c)>0;}
    private static boolean allowed(Mob m){
        if(m==null||m.level().isClientSide||!m.isAlive()||m.isRemoved()||m.isPassenger()||m.isNoAi()
                ||m instanceof OwnableEntity pet&&pet.getOwnerUUID()!=null||!TissueActions.eligible(m))return false;
        if(m instanceof BlacklightInfectedHost h)return h.tissueAge()>=TissueGrowth.MATURITY_TICKS
                &&!h.isEvolved()&&!h.isMetamorphosing()&&!h.giantBoss()&&!DevourerFeedingSystem.isDevourer(h);
        return NativeInfection.age(m)>=TissueGrowth.MATURITY_TICKS;
    }
    public static void clear(Mob m){
        if(m.level().isClientSide)return;
        m.getPersistentData().remove(KEY);
        TissueSecretion.clear(m);
        TissueSensory.clear(m);
    }
    private static CompoundTag visual(Mob m){
        return m instanceof BlacklightInfectedHost h?h.organPulse():NativeTissue.snapshot(m).getCompound("Pulse");
    }
    public static int pulseLeft(Mob m){
        if(!ModAttachments.available(m))return 0;
        var v=visual(m);
        long age=now(m)-v.getLong("At");
        return v.isEmpty()||age<0||age>=20?0:20-(int)age;
    }
    public static TissueCore pulse(Mob m){return pulseLeft(m)>0?TissueCore.byId(visual(m).getString("Key")):null;}
    public static void flash(Mob m,TissueCore c){
        if(c==null||m.level().isClientSide||!ModAttachments.available(m))return;
        if(pulseLeft(m)>15)return;
        var tag=new CompoundTag();tag.putLong("At",now(m));tag.putString("Key",c.key());
        if(m instanceof BlacklightInfectedHost h)h.organPulse(tag);
        else if(NativeInfection.active(m)){
            var next=NativeTissue.snapshot(m).copy();next.put("Pulse",tag);
            ModAttachments.setData(m,ModAttachments.NATIVE_TISSUE,next);
        }
    }
    static boolean pay(Mob m,CompoundTag data,TissueCore c,int amount,int rest){
        if(!has(m,c)||data.getLong(c.id)>now(m)||!TissueActions.spend(m,amount))return false;
        data.putLong(c.id,now(m)+rest);flash(m,c);return true;
    }
    public static boolean concealed(Mob m){
        return m!=null&&!m.level().isClientSide&&m.getTarget()==null&&m.getDeltaMovement().horizontalDistanceSqr()<.001
                &&m.hurtTime==0&&!m.isOnFire()&&peek(m).getLong("Conceal")>now(m);
    }
    public static boolean curled(Mob m){
        return !m.level().isClientSide&&m.getPersistentData().contains(KEY,10)&&peek(m).getLong("Curl")>now(m);
    }
    /** Read only. Wear and counterattacks are committed after real health loss in injured(). */
    public static float incoming(Mob m,DamageSource source,float amount){
        if(!m.getPersistentData().contains(KEY,10)||!allowed(m)||source.is(DamageTypeTags.BYPASSES_ARMOR)
                ||source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)||!(source.getEntity() instanceof LivingEntity foe))return amount;
        var data=peek(m);
        if(curled(m)&&has(m,ROLLING_SHIELD))return amount*.56F;
        if(data.getLong("Film")>now(m)&&has(m,MUCUS_SHEATH)&&source.getDirectEntity()==foe)return amount*.75F;
        if(data.getLong("Learned")>now(m)&&foe.getUUID().equals(data.hasUUID("Threat")?data.getUUID("Threat"):null)
                &&has(m,THYMIC_ORGAN))return amount*.85F;
        return amount;
    }
    private static boolean reactive(Mob m,LivingEntity attacker){
        return attacker!=m&&attacker.isAlive()&&!m.isAlliedTo(attacker)&&m.level()==attacker.level()
                &&!(attacker instanceof Player p&&(p.isCreative()||p.isSpectator()))
                &&!TissueCompetition.controls(m)&&!TissueCompetition.controls(attacker);
    }
    public static void injured(Mob m,DamageSource source,float loss){
        if(!(loss>0)||!allowed(m))return;
        var subject=TissueSubject.of(m);
        if(!special(subject))return;
        var data=state(m);long t=now(m);
        data.remove("Conceal");data.remove("ShedWork");data.putLong("Hurt",t);
        int trauma=Math.min(12,1+(int)(loss*10/Math.max(1,m.getMaxHealth())));
        data.putInt("Wound",Math.min(16,data.getInt("Wound")+trauma));
        if(source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)||!(source.getEntity() instanceof LivingEntity foe)||!reactive(m,foe))return;
        if(subject.power(THYMIC_ORGAN)>0){
            if(!data.hasUUID("Threat")||!foe.getUUID().equals(data.getUUID("Threat"))||data.getLong("Trace")<=t){
                data.putUUID("Threat",foe.getUUID());data.putInt("Seen",0);data.remove("Learned");
            }
            data.putLong("Trace",t+320);
            int seen=Math.min(3,data.getInt("Seen")+1);data.putInt("Seen",seen);
            if(seen>=3&&pay(m,data,THYMIC_ORGAN,2,300))data.putLong("Learned",t+160);
        }
        if(m.getHealth()<m.getMaxHealth()*.45F&&data.getInt("Lost")==0&&pay(m,data,AUTOTOMY_RING,6,400)){
            data.putInt("Lost",6);TissueGrapples.releaseTarget(m);TissueGrapples.release(m);
            var away=m.position().subtract(foe.position()).multiply(1,0,1).normalize();
            m.push(away.x*.55,.13,away.z*.55);m.hurtMarked=true;
            m.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,40,0));
        }else if(TissueActions.core(m)==null&&!TissueActions.legacyStrike(m)&&
                (!(m instanceof BlacklightInfectedHost h)||h.nativeAction().isEmpty())&&pay(m,data,ROLLING_SHIELD,3,140)){
            data.putLong("Curl",t+34);m.getNavigation().stop();
        }
        if(source.getDirectEntity()!=foe||!m.getBoundingBox().inflate(1.65).intersects(foe.getBoundingBox()))return;
        if(data.getLong("Film")>t&&has(m,MUCUS_SHEATH)){
            data.remove("Film");
            foe.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,34,0),m);
        }
        // Surface spines cover the back and flanks. Thorns damage cannot trigger another contact response.
        Vec3 to=foe.position().subtract(m.position()).multiply(1,0,1).normalize();
        if(m.getLookAngle().dot(to)<.28&&!"thorns".equals(source.getMsgId())&&pay(m,data,QUILL_FIELD,1,32))
            foe.hurt(m.damageSources().thorns(m),Math.min(4,1+loss*.24F));
    }
    private static boolean special(TissueSubject s){
        if(s==null)return false;
        var c=s.core();return c!=null&&c.specialized()||s.inheritance().specialized();
    }
    public static void tick(Mob m){
        if(!allowed(m)||TissueCompetition.controls(m)||com.codex.blacklight.combat.ImpactControl.stunned(m)
                ||ModAttachments.peekData(m,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY).active())return;
        if(curled(m)){
            m.getNavigation().stop();m.setXxa(0);m.setZza(0);
            m.setDeltaMovement(m.getDeltaMovement().multiply(.15,1,.15));return;
        }
        if(!special(TissueSubject.of(m)))return;
        TissueSensory.tick(m);
        TissueSecretion.tick(m);
        if((m.tickCount+m.getId())%20!=0||!(m.level() instanceof ServerLevel world))return;
        var d=state(m);long t=now(m);
        boolean quiet=m.getTarget()==null&&m.hurtTime==0&&TissueActions.core(m)==null&&t-d.getLong("Hurt")>=60;
        boolean wet=m.isInWaterOrRain();
        if(quiet&&m.getDeltaMovement().horizontalDistanceSqr()<.001&&!m.isOnFire()&&pay(m,d,CHROMATOPHORE,1,100))
            d.putLong("Conceal",t+100);
        if(wet&&d.getLong("Film")<=t&&pay(m,d,MUCUS_SHEATH,2,60))d.putLong("Film",t+200);
        if(m.getTicksFrozen()>0&&pay(m,d,COUNTERCURRENT_RETE,1,40))m.setTicksFrozen(Math.max(0,m.getTicksFrozen()-54));
        if(!quiet&&m.getTarget()!=null&&m.getHealth()<m.getMaxHealth()*.6F&&pay(m,d,ADRENAL_COMPLEX,3,300)){
            m.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,65,1));
            m.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST,45,0));
            d.putLong("Exert",t+65);
        }
        if(d.contains("Exert")&&d.getLong("Exert")<=t){
            if(t-d.getLong("Exert")<30)m.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,40,0));
            d.remove("Exert");
        }
        metabolism(m,d,wet,quiet);
        repair(m,d,quiet);
        TissueBrood.tick(m,world,d,quiet);
    }
    private static void metabolism(Mob m,CompoundTag d,boolean wet,boolean quiet){
        if(m.hasEffect(MobEffects.POISON)&&pay(m,d,HEPATIC_LOBE,2,120))m.removeEffect(MobEffects.POISON);
        if(m.hasEffect(MobEffects.HUNGER)&&pay(m,d,LYMPH_NODE_CHAIN,1,100))m.removeEffect(MobEffects.HUNGER);
        // An organ with extra work to do also produces waste. Fresh water recovers hydration.
        boolean sea=m.isInWater()&&m.level().getBiome(m.blockPosition()).is(net.minecraft.tags.BiomeTags.IS_OCEAN);
        int salt=Math.min(20,Math.max(0,d.getInt("Salt")+(sea?1:wet?-4:-1)));
        if(salt>=4&&pay(m,d,SALT_GLAND,1,80))salt=Math.max(0,salt-8);
        d.putInt("Salt",salt);
        int waste=Math.min(24,Math.max(0,d.getInt("Waste")+(quiet?-1:1)+(salt>=8?1:0)));
        if(waste>=4&&wet&&pay(m,d,NEPHRIC_FILTER,1,60))waste=Math.max(0,waste-8);
        if(waste>=4&&!wet&&pay(m,d,MALPIGHIAN_TUBULE,1,80))waste=Math.max(0,waste-6);
        d.putInt("Waste",waste);
        if(waste>=16&&m.getTarget()!=null){
            m.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,23,0));
            d.putInt("Waste",waste-8);
        }
    }
    private static void repair(Mob m,CompoundTag d,boolean quiet){
        int wound=d.getInt("Wound");
        if(wound>0&&pay(m,d,HEMATOPOIETIC_MARROW,1,60)){
            d.putInt("Wound",Math.max(0,wound-2));
            d.putInt("Blood",Math.min(6,d.getInt("Blood")+2));
        }
        if(!quiet)return;
        if(d.getInt("Lost")>0&&pay(m,d,AUTOTOMY_RING,1,60))d.putInt("Lost",d.getInt("Lost")-1);
        if(wound>0&&has(m,ECDYSIAL_COMPLEX)){
            int n=d.getInt("ShedWork")+1;
            if(n>=5&&pay(m,d,ECDYSIAL_COMPLEX,5,200)){
                d.remove("Wound");d.remove("ShedWork");
                d.putLong("Film",now(m)+100);
                m.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,60,0));
                if(m instanceof BlacklightInfectedHost h){h.defense().molt();h.publishDefense();}
                else NativeTissueDefense.molt(m);
            }else d.putInt("ShedWork",Math.min(n,5));
        }
        int blood=d.getInt("Blood");
        if(m.getHealth()<m.getMaxHealth()&&pay(m,d,BLASTEMA_NICHE,blood>0?1:2,60)){
            m.heal(Math.min(4,m.getMaxHealth()*.04F)/com.codex.blacklight.power.CombatScale.units(m));
            if(blood>0)d.putInt("Blood",blood-1);
            if(d.getInt("Lost")>0)d.putInt("Lost",d.getInt("Lost")-1);
        }
    }
}
