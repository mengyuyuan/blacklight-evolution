package com.codex.blacklight.city;

import com.codex.blacklight.city.DistrictResponse.Stimulus;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.DevastatorVisual;
import com.codex.blacklight.combat.WeaponVisual;
import com.codex.blacklight.disguise.DisguiseMorph;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.power.PowerMorph;
import com.codex.blacklight.registry.ModAttachments;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent.LevelTickEvent;

/** Brief, local district responses. No hostility, alert level or faction state is written here. */
@EventBusSubscriber(modid="blacklight")
public final class DistrictReactions {
    private static final class Observer {
        int form=-1;
        long lastMorph=-1,lastAttack=-1,lastImpact=-1,lastGrab=-1,nextSprint;
    }
    private record Reaction(UUID id,Vec3 source,long born,boolean civilian,boolean investigate) {}
    private static final class Crowd {
        final Map<Integer,Reaction> reactions=new HashMap<>();
        final Map<ServerPlayer,Observer> actors=new WeakHashMap<>();
    }
    private static final Map<ServerLevel,Crowd> CROWDS=new WeakHashMap<>();
    private DistrictReactions() {}

    @SubscribeEvent public static void tick(LevelTickEvent event) {
        if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        if(!(event.level instanceof ServerLevel level))return;
        if(level.players().isEmpty()){CROWDS.remove(level);return;}
        var crowd=CROWDS.computeIfAbsent(level,l->new Crowd());
        long now=level.getGameTime();
        int scans=0;
        for(var player:level.players()){
            if(!player.isAlive() || player.isSpectator() || player.isInvisible()){
                crowd.actors.remove(player);
                continue;
            }
            if(((now+player.getId())&3)!=0 || scans>=3)continue;
            var state=ModAttachments.peekData(player,ModAttachments.PLAYER_STATE,null);
            if(state==null || !state.isInfected() || !state.isPrototypeMode()){
                crowd.actors.remove(player);
                continue;
            }
            var observer=crowd.actors.computeIfAbsent(player,p->new Observer());
            Stimulus cue=signal(player,observer,now,state.getActivePower().ordinal());
            if(cue==null)continue;
            scans++;
            alert(level,player,cue,now,crowd);
        }
        react(level,now,crowd);
    }

    private static Stimulus signal(ServerPlayer player,Observer o,long now,int form){
        var disguise=ModAttachments.peekData(player,ModAttachments.DISGUISE_MORPH,DisguiseMorph.EMPTY);
        var morph=ModAttachments.peekData(player,ModAttachments.POWER_MORPH,PowerMorph.NONE);
        long changed=Math.max(disguise.active(now)?disguise.started():-1,morph.formId()>=0?morph.started():-1);
        if(now-changed>12)changed=-1;
        boolean transformation=(changed>=0 && changed!=o.lastMorph) || (o.form>=0 && o.form!=form);
        o.form=form;o.lastMorph=changed;
        var impact=ModAttachments.peekData(player,ModAttachments.DEVASTATOR_VISUAL,DevastatorVisual.EMPTY);
        if(impact.kind()>=0 && impact.released()>=0 && now-impact.released()<=12 && impact.released()!=o.lastImpact){
            o.lastImpact=impact.released();
            return Stimulus.IMPACT;
        }
        var attack=ModAttachments.peekData(player,ModAttachments.WEAPON_VISUAL,WeaponVisual.EMPTY);
        if(attack.move()>=0 && !attack.charging() && now-attack.started()<=12 && attack.started()!=o.lastAttack){
            o.lastAttack=attack.started();
            return Stimulus.COMBAT;
        }
        int grab=ModAttachments.peekData(player,ModAttachments.GRAB_STAGE,ConsumeVisual.NONE);
        boolean consuming=ConsumeVisual.consumeStage(grab);
        boolean started=consuming && o.lastGrab!=grab;
        o.lastGrab=grab;
        if(started)return Stimulus.COMBAT;
        if(transformation)return Stimulus.MORPH;
        if(now>=o.nextSprint && player.isSprinting() && player.onGround()
                && player.getDeltaMovement().horizontalDistanceSqr()>.45){
            o.nextSprint=now+24;
            return Stimulus.SPRINT;
        }
        return null;
    }

    private static boolean eligible(Mob mob){
        if(!(mob instanceof Villager || mob instanceof BlacklightCommonInfected || mob instanceof BlacklightHunter
                || mob instanceof MilitarySoldier || mob instanceof BlacklightInfectedHost))return false;
        if(!mob.isAlive() || mob.isRemoved() || mob.isNoAi() || mob.isPassenger() || mob.isSleeping()
                || mob.isLeashed() || mob.getTarget()!=null || mob.hurtTime>0
                || ModAttachments.peekData(mob,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY).active())return false;
        if(mob instanceof Villager resident)return !resident.isTrading() && !resident.hasCustomName()
                && !com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(resident);
        if(mob instanceof BlacklightCommonInfected common)return common.combatAvailable() && common.attackStarted()<0;
        return true;
    }

    private static void alert(ServerLevel level,ServerPlayer actor,Stimulus kind,long now,Crowd crowd){
        if(crowd.reactions.size()>=40)return;
        double range=DistrictResponse.reactionRange(kind);
        var bounds=actor.getBoundingBox().inflate(range);
        int checks=0,accepted=0;
        for(var mob:level.getEntitiesOfClass(Mob.class,bounds,DistrictReactions::eligible)){
            if(checks>=16 || accepted>=8 || crowd.reactions.size()>=40)break;
            if(crowd.reactions.containsKey(mob.getId()) || !level.isPositionEntityTicking(mob.blockPosition()))continue;
            boolean civilian=mob instanceof Villager;
            if(civilian && kind==Stimulus.SPRINT)continue;
            double distance=mob.distanceToSqr(actor);
            if(distance>range*range)continue;
            checks++;
            if(!civilian && (mob.isAlliedTo(actor)||DisguiseSystem.fooled(mob,actor)))continue;
            Vec3 toward=actor.getEyePosition().subtract(mob.getEyePosition()).normalize();
            double facing=mob.getViewVector(1).dot(toward);
            if(!DistrictResponse.perceives(kind,civilian,distance,facing,mob.hasLineOfSight(actor)))continue;
            boolean inspect=mob instanceof BlacklightCommonInfected && distance>=16 && mob.getNavigation().isDone();
            crowd.reactions.put(mob.getId(),new Reaction(mob.getUUID(),actor.position(),now,civilian,inspect));
            accepted++;
        }
    }

    private static void react(ServerLevel level,long now,Crowd crowd){
        int routes=0;
        for(var it=crowd.reactions.entrySet().iterator();it.hasNext();){
            var entry=it.next();
            Reaction r=entry.getValue();
            long age=now-r.born;
            if(age<0 || age>=(r.civilian?54:26) || !(level.getEntity(entry.getKey()) instanceof Mob mob)
                    || !r.id.equals(mob.getUUID()) || !eligible(mob) || !level.isPositionEntityTicking(mob.blockPosition())){
                it.remove();continue;
            }
            if(r.civilian?DistrictResponse.looksBack(age):age<14)
                mob.getLookControl().setLookAt(r.source.x,r.source.y+1.3,r.source.z,28,22);
            // Stagger path requests. Standard AI always takes priority over investigation.
            if(routes>=3 || !mob.onGround() || age%20!=5+Math.floorMod(mob.getId(),6))continue;
            if(!neighborhoodReady(level,mob.blockPosition()))continue;
            if(mob instanceof Villager resident){
                routes++;
                Vec3 away=DefaultRandomPos.getPosAway(resident,8,2,r.source);
                if(away==null || !safe(level,away) || away.distanceToSqr(r.source)<=resident.distanceToSqr(r.source))continue;
                resident.getBrain().setMemoryWithExpiry(MemoryModuleType.WALK_TARGET,new WalkTarget(away,1.12F,1),22);
            }else if(r.investigate && age<14 && mob.getNavigation().isDone()){
                Vec3 toward=r.source.subtract(mob.position());
                Vec3 spot=mob.position().add(toward.scale(Math.min(.74,7/Math.max(1,toward.length()))));
                if(safe(level,spot)){
                    routes++;
                    mob.getNavigation().moveTo(spot.x,spot.y,spot.z,.8);
                }
            }
        }
    }

    private static boolean neighborhoodReady(ServerLevel level,BlockPos p){
        for(int cx=(p.getX()-10)>>4;cx<=(p.getX()+10)>>4;cx++)
            for(int cz=(p.getZ()-10)>>4;cz<=(p.getZ()+10)>>4;cz++)
                if(level.getChunkSource().getChunkNow(cx,cz)==null)return false;
        return true;
    }

    private static boolean safe(ServerLevel level,Vec3 point){
        BlockPos p=BlockPos.containing(point);
        return level.getWorldBorder().isWithinBounds(p) && level.isPositionEntityTicking(p)
                && level.getFluidState(p).isEmpty() && level.getBlockState(p).getCollisionShape(level,p).isEmpty()
                && level.getBlockState(p.below()).isFaceSturdy(level,p.below(),net.minecraft.core.Direction.UP);
    }
}
