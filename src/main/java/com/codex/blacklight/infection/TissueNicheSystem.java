package com.codex.blacklight.infection;

import com.codex.blacklight.config.GameplayBalanceConfig;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;

/** The server observes a single living host. No searches for other mobs, no chunk tickets,
 * no time inferred from the world clock and no exposure credit for command fast-forwarding. */
public final class TissueNicheSystem {
    private TissueNicheSystem(){}
    public static boolean enabled(){return GameplayBalanceConfig.value(GameplayBalanceConfig.ECOLOGICAL_ORGANS);}
    public static void food(CompoundTag data,TissueDigestion.Kind kind){
        if(!enabled())return;
        if(kind==TissueDigestion.Kind.MEAT)TissueNiche.record(data,TissueNiche.Path.HUNT,20);
        else TissueNiche.record(data,TissueNiche.Path.FORAGE,20);
    }
    public static TissueNiche.Result sample(Mob mob,ServerLevel level,CompoundTag data,
                                            TissueDevelopment.Step step,TissueCore primary,boolean hurt){
        var genes=step.inheritance();
        if(primary==null||level.isClientSide||!mob.isAlive()||mob.isRemoved()||!enabled()
                ||mob.isPassenger()||mob instanceof OwnableEntity owned&&owned.getOwnerUUID()!=null
                ||mob instanceof BlacklightInfectedHost h&&(h.isEvolved()||h.isMetamorphosing()||h.hasMultipartBody()
                ||h.devourerIdentity()||DevourerFeedingSystem.isDevourer(h))
                ||GameplayBalanceConfig.value(GameplayBalanceConfig.INTEGRATION_SPEED)<=0)
            return new TissueNiche.Result(genes,step.nutrition(),0,null);

        var target=mob.getTarget();
        if(target!=null&&target.isAlive()&&target.level()==level&&!mob.isNoAi()
                &&mob.distanceToSqr(target)<=32*32
                &&(mob.getDeltaMovement().horizontalDistanceSqr()>.001||!mob.getNavigation().isDone()))
            TissueNiche.record(data,TissueNiche.Path.HUNT,4);
        if(hurt)TissueNiche.record(data,TissueNiche.Path.GUARD,20);
        if(mob.isInWater())TissueNiche.record(data,TissueNiche.Path.WATER,2);
        // A real approach with a visible pack mate is also colony evidence.
        // The observer itself never initiates scans, pathfinding or simulated encounters.
        if(mob.onGround()&&(InfectionEcology.rooted(level,mob.blockPosition())
                ||mob instanceof BlacklightInfectedHost member&&TissueEcology.movingWithPack(member)))
            TissueNiche.record(data,TissueNiche.Path.COLONY,2);

        var result=TissueNiche.develop(data,genes,primary,TissueOrgans.seed(mob.getUUID()),step.age(),
                step.nutrition(),"ground".equals(TissueActions.family(mob)));
        if(result.bud()!=null){
            double r=Math.min(1.25,mob.getBbWidth()*.3);
            level.sendParticles(ParticleTypes.CRIMSON_SPORE,mob.getX(),mob.getY()+mob.getBbHeight()*.62,
                    mob.getZ(),14,r,r*.65,r,.018);
            level.playSound(null,mob.blockPosition(),SoundEvents.SCULK_CATALYST_BLOOM,
                    SoundSource.HOSTILE,.48F,1.05F);
        }
        return result;
    }
}
