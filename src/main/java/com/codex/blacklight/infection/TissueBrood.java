package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.registry.ModEntities;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.GameRules;
import static com.codex.blacklight.infection.TissueCore.*;
import static com.codex.blacklight.infection.TissueSpecialized.*;

/** One costly generation only. Never instantiate a foreign boss, copy another mod's NBT or issue a kill. */
final class TissueBrood {
    private TissueBrood(){}
    private static final String CHILD="BlacklightBudFrom";
    private static final Map<ServerLevel,Long> WINDOW=new WeakHashMap<>();
    static void tick(Mob m,ServerLevel world,CompoundTag data,boolean quiet){
        if(!quiet||TissueEcology.owned(m)||m.isLeashed()||m.isVehicle()||m.isInvulnerable()||m.getPersistentData().hasUUID(CHILD)||!TissueNicheSystem.enabled()
                ||world.getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL||!world.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                ||!has(m,BROOD_POUCH)&&!has(m,BUDDING_DISC))return;
        long t=world.getGameTime();
        if(t<data.getLong("NextBrood"))return;
        data.putLong("NextBrood",t+100);
        var local=new java.util.ArrayList<BlacklightInfectedHost>(16);
        world.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(BlacklightInfectedHost.class),
                m.getBoundingBox().inflate(12),Entity::isAlive,local,16);
        if(has(m,BROOD_POUCH))for(var young:local){
            if(young==m||TissueEcology.owned(young)||TissueCompetition.controls(young)||young.isLeashed()||young.isInvulnerable()||young.hasMultipartBody()||young.devourerIdentity()||young.isEvolved()||young.tissueAge()>=TissueGrowth.MATURITY_TICKS
                    ||young.distanceToSqr(m)>25||!m.hasLineOfSight(young)||young.tissueNutrition()>=40)continue;
            if(!pay(m,data,BROOD_POUCH,4,100))break;
            young.feedApexSpore(3);
            young.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE,80,0));
            break;
        }
        if(local.size()>=6||data.getInt("Buds")>=2||t<data.getLong(BUDDING_DISC.id)
                ||t<WINDOW.getOrDefault(world,Long.MIN_VALUE)||!has(m,BUDDING_DISC)
                ||TissueSubject.of(m).age()<TissueGrowth.ANCIENT_TICKS||m.getHealth()<m.getMaxHealth()*.85F
                ||!m.onGround()&&!m.isInWater())return;
        if((m instanceof BlacklightInfectedHost h?h.tissueNutrition():NativeTissue.nutrition(m))<48)return;
        // Small dependent forms keep the local crowd and collision budget bounded.
        Mob source=m.isInWater()?EntityType.COD.create(world):EntityType.SILVERFISH.create(world);
        var young=ModEntities.INFECTED_HOST.get().create(world);
        if(source==null||young==null)return;
        young.inherit(source,false);
        for(int i=0;i<4;i++){
            double angle=i*Math.PI*.5+m.getYRot()*Math.PI/180;
            double dist=m.getBbWidth()*.5+1;
            young.moveTo(m.getX()+Math.cos(angle)*dist,m.getY(),m.getZ()+Math.sin(angle)*dist,0,0);
            var pos=young.blockPosition();
            if(!world.hasChunkAt(pos)||!world.getWorldBorder().isWithinBounds(pos)||!world.noCollision(young)
                    ||(m.isInWater()?!world.getFluidState(pos).is(net.minecraft.tags.FluidTags.WATER):
                        !world.getBlockState(pos.below()).isCollisionShapeFullBlock(world,pos.below())))continue;
            if(!TissueActions.spend(m,48))return;
            young.getPersistentData().putUUID(CHILD,m.getUUID());
            if(!world.addFreshEntity(young)){
                if(m instanceof BlacklightInfectedHost h)h.feedApexSpore(48);else NativeTissue.feed(m,48);
                return;
            }
            WINDOW.put(world,t+200);
            data.putLong(BUDDING_DISC.id,t+24000);data.putInt("Buds",data.getInt("Buds")+1);
            flash(m,BUDDING_DISC);return;
        }
    }
}
