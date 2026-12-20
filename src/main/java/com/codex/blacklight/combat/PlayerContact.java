package com.codex.blacklight.combat;

import com.codex.blacklight.power.UtilityPowerSystem;
import com.codex.blacklight.registry.ModAttachments;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/** Observe confirmed health loss. This track never drives velocity, invulnerability or damage.
 * Defer the fallback to the player tick so the attack can publish its own reaction first. */
@EventBusSubscriber(modid="blacklight")
public final class PlayerContact {
    private PlayerContact(){}
    private static final int BODY=22,WALL=23,LAND=24,AUTHORED_WALL=25,AUTHORED_LAND=26;
    private record Candidate(long at,float yaw,boolean heavy){}
    private static final Map<ServerPlayer,Candidate> PENDING=new WeakHashMap<>();
    private static final Map<ServerPlayer,Flight> FLIGHTS=new WeakHashMap<>();

    public static boolean visualOnly(HitReaction hit){return hit.motion()>=BODY&&hit.motion()<=LAND;}
    public static boolean wall(HitReaction hit){return hit.motion()==WALL||hit.motion()==AUTHORED_WALL;}
    public static boolean landing(HitReaction hit){return hit.motion()==LAND||hit.motion()==AUTHORED_LAND;}
    static float travelYaw(double dx,double dz,float fallback){
        return !Double.isFinite(dx+dz)||dx*dx+dz*dz<1e-7?fallback:(float)Math.toDegrees(Math.atan2(-dx,dz));
    }
    static boolean heavy(float damage,float maxHealth){
        return damage>=Math.max(3F,Math.min(8F,maxHealth*.18F));
    }
    static boolean protectedPose(ServerPlayer p){
        return !p.isAlive()||p.isRemoved()||p.isSpectator()||p.isPassenger()||p.isFallFlying()
                ||UtilityPowerSystem.shieldReady(p)||ConsumeSystem.active(p)||WeaponCombatSystem.busy(p)
                ||ModAttachments.peekData(p,ModAttachments.GRAB_STAGE,0)!=0
                ||ModAttachments.peekData(p,ModAttachments.CONSUME_RECOVERY,ConsumeVisual.EMPTY).active()
                ||com.codex.blacklight.power.BiomassSystem.active(p)
                ||ModAttachments.getData(p,ModAttachments.CLAW_COMBAT).action()!=ClawCombatState.Action.IDLE;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void accepted(ForgeDamageEvent.Post e){
        if(!(e.getEntity() instanceof ServerPlayer p)||!(e.getNewDamage()>0)||e.getSource().getEntity()==null
                ||e.getSource().getEntity()==p||!enabled(p)||protectedPose(p))return;
        var at=e.getSource().getSourcePosition();
        if(at==null)at=e.getSource().getEntity().position();
        float yaw=travelYaw(p.getX()-at.x,p.getZ()-at.z,e.getSource().getEntity().getYRot());
        var next=new Candidate(p.level().getGameTime(),yaw,heavy(e.getNewDamage(),p.getMaxHealth()));
        PENDING.merge(p,next,(a,b)->a.heavy()&&!b.heavy()?a:b);
    }

    private static boolean enabled(ServerPlayer p){
        var state=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
        return state.isInfected()&&state.isPrototypeMode()&&!state.isDisguised();
    }
    private static void publish(ServerPlayer p,HitReaction hit){
        ModAttachments.setData(p,ModAttachments.HIT_REACTION,hit);
    }
    static void watch(ServerPlayer p,HitReaction hit){
        PENDING.remove(p);
        FLIGHTS.remove(p);
        if(hit.kind()!=HitReaction.STAGGER&&enabled(p))FLIGHTS.put(p,new Flight(p,hit));
    }
    // The attack computes its launch after ImpactControl accepts the reaction.
    // Keep that velocity even when the very first move collides and is clipped to zero.
    static void launched(ServerPlayer player){
        Flight flight=FLIGHTS.get(player);
        if(flight==null)return;
        flight.incoming=player.getDeltaMovement();
        flight.airborne|=!player.onGround();
    }
    static HitReaction secondary(HitReaction first,long now,boolean wall,float yaw){
        // Changing the mechanical deadline would also change the next PvP poise window.
        long remaining=first.started()+first.duration()-now;
        if(remaining<2||remaining>first.duration())return first;
        int motion=visualOnly(first)?(wall?WALL:LAND):(wall?AUTHORED_WALL:AUTHORED_LAND);
        return new HitReaction(now,(int)remaining,first.kind(),yaw,motion);
    }
    private static final class Flight {
        HitReaction hit;
        Vec3 previous,incoming;
        boolean touched,airborne;
        Flight(ServerPlayer p,HitReaction hit){
            this.hit=hit;previous=p.position();incoming=p.getDeltaMovement();airborne=!p.onGround();
        }
        boolean update(ServerPlayer p,HitReaction current,long now){
            if(!current.equals(hit)||current.weight(now,0)<=0||p.isInWater()||p.isInLava())return false;
            var delta=p.position().subtract(previous);
            if(delta.lengthSqr()>16)return false;
            if(HitStop.held(p)){previous=p.position();return true;}
            if(!p.onGround())airborne=true;
            if(!touched&&p.horizontalCollision&&incoming.horizontalDistanceSqr()>.35*.35){
                var surface=ThrownBodyWall.find(p.serverLevel(),p,incoming);
                if(surface!=null){
                    touched=true;
                    var normal=surface.normal();
                    hit=secondary(hit,now,true,travelYaw(-normal.x,-normal.z,hit.yaw()));
                    if(!current.equals(hit))publish(p,hit);
                }
            }
            if(airborne&&p.onGround()){
                if(!wall(hit)||now-hit.started()>=2){
                    var settle=secondary(hit,now,false,hit.yaw());
                    if(!settle.equals(hit))publish(p,settle);
                    return false;
                }
            }
            previous=p.position();
            var velocity=p.getDeltaMovement();
            incoming=velocity.horizontalDistanceSqr()>delta.horizontalDistanceSqr()?velocity:delta;
            return true;
        }
    }
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.PlayerTickEvent e){
        if(e.phase!=net.minecraftforge.event.TickEvent.Phase.END||!(e.player instanceof ServerPlayer p))return;
        if(PENDING.isEmpty()&&FLIGHTS.isEmpty())return;
        var pending=PENDING.remove(p);
        var flight=FLIGHTS.get(p);
        if(pending==null&&flight==null)return;
        if(!enabled(p)||protectedPose(p)){FLIGHTS.remove(p);return;}
        long now=p.level().getGameTime();
        var hit=ModAttachments.peekData(p,ModAttachments.HIT_REACTION,HitReaction.EMPTY);
        if(flight!=null&&!flight.update(p,hit,now))FLIGHTS.remove(p);
        if(pending==null||now<pending.at()||now-pending.at()>2||hit.duration()>0
                &&now<hit.started()+hit.duration()+(visualOnly(hit)?0:PlayerPoise.IMMUNE_TICKS))return;
        var next=new HitReaction(now,pending.heavy()?12:6,pending.heavy()?HitReaction.HEAVY:HitReaction.STAGGER,pending.yaw(),BODY);
        publish(p,next);
        watch(p,next);
    }
    @SubscribeEvent public static void leave(net.minecraftforge.event.entity.EntityLeaveLevelEvent e){
        if(e.getEntity() instanceof ServerPlayer p){PENDING.remove(p);FLIGHTS.remove(p);}
    }
}
