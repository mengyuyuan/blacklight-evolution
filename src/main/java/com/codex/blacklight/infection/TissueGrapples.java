package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.combat.ConsumeSystem;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import java.lang.ref.WeakReference;
import java.util.*;

/** Short server-authoritative tethers. No riding, teleport, saved NoAI or target modifications. */
@EventBusSubscriber(modid="blacklight")
public final class TissueGrapples {
    private record Hold(WeakReference<Mob> owner,long until){}
    private static final Map<LivingEntity,Hold> HOLDS=new WeakHashMap<>();
    private TissueGrapples(){}
    public static boolean grab(Mob host,LivingEntity target,int duration) {
        if(!TissueActions.eligible(host)||!ModAttachments.available(target)||host.level().isClientSide||host==target||!host.isAlive()||!target.isAlive()
                ||Math.max(TissueActions.power(host,TissueCore.EXTRAORAL),Math.max(TissueActions.power(host,TissueCore.TONGUE),Math.max(TissueActions.power(host,TissueCore.GRASP),Math.max(TissueActions.power(host,TissueCore.CHELA),TissueActions.power(host,TissueCore.HYDROSTAT)))))<=0
                ||TissueCompetition.controls(target)||TissueCompetition.controls(host)||ConsumeSystem.grappleProtected(target)||target.isPassenger()||target.isVehicle()
                ||ModAttachments.peekData(target,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY).active()
                ||com.codex.blacklight.power.BiomassSystem.claimant(target)!=null
                ||target instanceof Player p&&(p.isCreative()||p.isSpectator())
                ||target.getBbWidth()>host.getBbWidth()*2||target.getBbHeight()>host.getBbHeight()*2
                ||!host.hasLineOfSight(target))return false;
        var claimant=owner(target);if(claimant!=null&&claimant!=host)return false;
        HOLDS.put(target,new Hold(new WeakReference<>(host),host.level().getGameTime()+com.codex.blacklight.forge.WingMath.clamp(duration,1,20)));
        return true;
    }
    public static Mob owner(LivingEntity target) {
        if(HOLDS.isEmpty()||target.level().isClientSide||!ModAttachments.available(target))return null;
        var hold=HOLDS.get(target);if(hold==null)return null;
        var host=hold.owner.get();
        if(!TissueActions.eligible(host)||target.isRemoved()||!target.isAlive()
                ||host.level()!=target.level()||host.level().getGameTime()>=hold.until
                ||!TissueActions.gripActive(host)&&!TissueActions.legacyGrip(host)
                ||host.isNoAi()||ModAttachments.peekData(host,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY).active()
                ||ModAttachments.peekData(target,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY).active()
                ||com.codex.blacklight.power.BiomassSystem.claimant(target)!=null
                ||target instanceof Player player&&(player.isCreative()||player.isSpectator())
                ||target.isPassenger()||target.isVehicle()
                ||target.distanceTo(host)>host.getBbWidth()+TissueActions.gripReach(host)+2||!host.hasLineOfSight(target)) {
            HOLDS.remove(target);return null;
        }
        return host;
    }
    public static void releaseTarget(LivingEntity target){if(!target.level().isClientSide)HOLDS.remove(target);}
    public static void release(Mob host){HOLDS.entrySet().removeIf(e->e.getValue().owner.get()==host);}
    @SubscribeEvent public static void tick(com.codex.blacklight.combat.ForgeEntityTickEvent.Pre event) {
        if(HOLDS.isEmpty()||!(event.getEntity() instanceof LivingEntity target)||target.level().isClientSide)return;
        var host=owner(target);if(host==null)return;
        Vec3 delta=target.position().subtract(host.position()),horizontal=new Vec3(delta.x,0,delta.z).normalize();
        double gap=(host.getBbWidth()+target.getBbWidth())*.5+.35;
        Vec3 anchor=host.position().add(horizontal.scale(gap)).add(0,Math.min(.8,host.getBbHeight()*.18),0);
        Vec3 pull=anchor.subtract(target.position()).scale(.28);
        if(pull.lengthSqr()>.24*.24)pull=pull.normalize().scale(.24);
        target.setDeltaMovement(target.getDeltaMovement().scale(.35).add(pull));target.hurtMarked=true;
    }
    @SubscribeEvent public static void leave(net.minecraftforge.event.entity.EntityLeaveLevelEvent event) {
        if(event.getEntity().level().isClientSide)return;
        if(event.getEntity() instanceof LivingEntity entity)HOLDS.remove(entity);
        if(event.getEntity() instanceof Mob host)release(host);
    }
    @SubscribeEvent public static void stop(net.minecraftforge.event.server.ServerStoppingEvent event){HOLDS.clear();}
}
