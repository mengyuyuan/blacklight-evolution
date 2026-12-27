package com.codex.blacklight.combat;

import com.codex.blacklight.animation.NativePlayerActionBackend;
import com.codex.blacklight.animation.PlayerActions;
import com.codex.blacklight.movement.MovementState;
import com.codex.blacklight.network.WeaponAnimationPayload;
import com.codex.blacklight.power.CombatSkill;
import com.codex.blacklight.power.CriticalMassSystem;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;
import com.codex.blacklight.forge.PacketDistributor;

/** Source clips plus authoritative, bounded Minecraft contacts. No client may
 * select a damage target, grant critical charge or invent a landing packet. */
@EventBusSubscriber(modid="blacklight")
public final class DevastatorSystem {
    public static final int CHARGE=0, RELEASE=1, FLIGHT=2, LAND=3, RECOVERY=4;
    private record TargetPlan(LivingEntity target,double contact,Vec3 groundAnchor) { }
    private record Held(WeaponButtons buttons,int tick) { }
    private static final Map<ServerPlayer,Held> INPUT=new WeakHashMap<>();
    private static final Map<ServerPlayer,Session> ACTIVE=new WeakHashMap<>();
    public record HitContext(String lane,int sourceTrack,double scheduled,float damage) { }
    private static final ThreadLocal<HitContext> HIT_CONTEXT=new ThreadLocal<>();
    /** Synchronous observation of an actual hurt callback, never a client request. */
    public static HitContext hitContext(){return HIT_CONTEXT.get();}
    private static final class Session {
        final WeaponMove move;final PowerForm form;final long id;final int created;
        final WeaponMove.Input input;final LocalWeaponMotion.Definition definition;
        DevastatorTiming timing;int phase=CHARGE,phaseTick,hits;long released=-1;
        boolean requestedRelease,spent,landed,feedback,bodyRecovered,targetsSelected;float yaw;double highest,peakDown,landingFallSpeed;
        TargetSelection painFocus;
        Entity deck;
        double previousFlightY=Double.NaN;
        int unconfirmedGround;
        Vec3 origin,direction;Entity target;final Set<UUID> struck=new HashSet<>();
        final Map<Integer,Set<UUID>> directStruck=new HashMap<>();
        final BossHitWindow bossHits = new BossHitWindow();
        final List<TargetPlan> targets=new ArrayList<>();
        Session(ServerPlayer p,WeaponMove move,WeaponMove.Input input){
            this.move=move;this.input=input;form=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getActivePower();
            id=p.level().getGameTime();created=phaseTick=p.tickCount;
            definition=LocalWeaponMotion.find(move.id).orElseThrow();timing=DevastatorTiming.of(move);
            yaw=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.MOVEMENT_STATE).cameraYaw(p.getYRot());
            direction=Vec3.directionFromRotation(p.getXRot(),yaw).normalize();
            origin=p.position();highest=p.getY();
            target=move==WeaponMove.BULLETDIVE_DROP?CombatTargeting.diveTarget(p):CombatTargeting.lockedEntity(p);
        }
    }
    public record Snapshot(String move,int phase,boolean spent,int hits,boolean landed,long session,long released,double age,double fallHeight,double peakDown) { }
    private DevastatorSystem() { }
    public static int kind(WeaponMove move){return move.id.contains("groundspike")?0:move.id.contains("tendril")?1:move.id.contains("critical_pain")?2:3;}
    public static boolean busy(ServerPlayer p){var s=ACTIVE.get(p);return s!=null&&!s.bodyRecovered;}
    public static boolean active(ServerPlayer p){return ACTIVE.containsKey(p);}
    public static int sessionAge(ServerPlayer p){var s=ACTIVE.get(p);return s==null?-1:p.tickCount-s.created;}
    /** A late absolute flight packet must not undo a real landing. This ends
     * with source body recovery; observer-only tails own no physical position. */
    public static boolean controlsLandingPosition(ServerPlayer p){
        var s=ACTIVE.get(p);return s!=null&&s.landed&&!s.bodyRecovered&&p.isAlive()&&s.phase==LAND;
    }
    public static Snapshot snapshot(ServerPlayer p){var s=ACTIVE.get(p);return s==null?null:new Snapshot(s.move.id,s.phase,s.spent,s.hits,s.landed,s.id,s.released,s.released<0?0:(p.level().getGameTime()-s.released)/20D,Math.max(0,s.highest-(s.landed?s.origin.y:p.getY())),s.peakDown);}
    public static CombatSkill skill(WeaponMove.Input input){return switch(input){case GROUND_POUND->CombatSkill.GROUNDSPIKE_GRAVEYARD;case CLAP->CombatSkill.TENDRIL_BARRAGE;case PAIN->CombatSkill.CRITICAL_PAIN;default->null;};}
    public static WeaponMove move(WeaponMove.Input input,boolean air){return switch(input){
        case GROUND_POUND->air?WeaponMove.DEV_AIR_GROUNDSPIKE:WeaponMove.DEV_GROUNDSPIKE;
        case CLAP->air?WeaponMove.DEV_AIR_TENDRIL:WeaponMove.DEV_TENDRIL;
        case PAIN->air?WeaponMove.DEV_AIR_CRITICAL_PAIN:WeaponMove.DEV_CRITICAL_PAIN;
        default->null;
    };}
    private static boolean eligible(ServerPlayer p){
        var state=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.PLAYER_STATE);var movement=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.MOVEMENT_STATE);
        return !com.codex.blacklight.power.ParasiteSystem.suppressed(p)&&!com.codex.blacklight.city.HydraTransport.active(p)&&p.isAlive()&&!p.isSpectator()&&!p.isPassenger()&&!p.isFallFlying()&&!p.isInWater()&&!p.isInLava()
                &&state.isInfected()&&state.isPrototypeMode()&&!com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.CONSUMING)
                &&!movement.wallTraversal().attached()&&movement.chargeTicks()==0
                &&WeaponMove.controls(state.getActivePower(),p.getMainHandItem().isEmpty()&&p.getOffhandItem().isEmpty());
    }
    /** True claims only a formal skill or its existing session; ordinary chords
     * retain their old behavior when the upgrade/resource gate is not satisfied. */
    public static boolean acceptInput(ServerPlayer p,boolean attack,boolean special,boolean action,boolean jump){
        if(com.codex.blacklight.city.HydraTransport.active(p)){cancel(p);return false;}
        var keys=new WeaponButtons(attack,special,action,jump);var prior=INPUT.put(p,new Held(keys,p.tickCount));
        var before=prior==null?new WeaponButtons(false,false,false,false):prior.buttons();
        var running=ACTIVE.get(p);
        if(running!=null&&running.bodyRecovered&&keys.pressedSince(before)){cancel(p);running=null;INPUT.put(p,new Held(keys,p.tickCount));}
        if(running!=null){if(!eligible(p)){cancel(p);return true;}
            if(running.phase==CHARGE&&!keys.held(running.input))running.requestedRelease=true;
            return true;
        }
        if(!eligible(p)||!keys.pressedSince(before)||!WeaponCombatSystem.canSkillInterrupt(p))return false;
        var state=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.PLAYER_STATE);var movement=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.MOVEMENT_STATE);
        boolean glide=com.codex.blacklight.movement.GlideWindow.active(com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.GLIDE_UNTIL), p.level().getGameTime());
        boolean flying=p.getAbilities().flying||com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.WING_FLIGHT).flying();
        if(special&&!attack&&!action&&!p.onGround()&&before.special()!=special)
            com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Air special routing for {}: glide={}, flying={}, mode={}, glideUntil={}, now={}, bulletUnlocked={}, power={}, jumpHeld={}, chargeGesture={}, airTicks={}, vy={}, wall={}",
                    p.getGameProfile().getName(),glide,flying,movement.mode(),com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.GLIDE_UNTIL),p.level().getGameTime(),
                    state.hasCombatSkill(CombatSkill.BULLETDIVE_DROP),state.getActivePower(),movement.jumpHeld(),
                movement.jumpInput().chargeGesture(),movement.jumpInput().offGroundTicks(),p.getDeltaMovement().y,p.horizontalCollision);
        WeaponMove move=null;WeaponMove.Input input=keys.intent();
        if(keys.startsBulletdive(before,p.onGround(),glide,flying)&&state.hasCombatSkill(CombatSkill.BULLETDIVE_DROP)){
            move=WeaponMove.BULLETDIVE_DROP;input=WeaponMove.Input.SPECIAL;
        }else if(input!=null&&input.chord()&&(action||state.getActivePower()!=PowerForm.BACKSPINES)
                &&state.hasCombatSkill(skill(input))&&CriticalMassSystem.ready(p)){
            // With quills equipped, attack + use belongs to the shoulder combo.
            move=move(input,!p.onGround());
        }
        if(move==null||LocalWeaponMotion.find(move.id).isEmpty()||LocalWeaponMotion.find(move.id).orElseThrow().charge().isEmpty())return false;
        WeaponCombatSystem.cancel(p);
        // cancel does not retain uncommitted ordinary input or traversal leases.
        INPUT.put(p,new Held(keys,p.tickCount));
        var s=new Session(p,move,input);ACTIVE.put(p,s);
        com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Devastator begin {} session={} actor={} y={} onGround={}",
                move.id,s.id,p.getGameProfile().getName(),p.getY(),p.onGround());
        movement.cancelCharge();movement.consumeDashRequest();movement.clearSprintDrive();
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.GLIDE_UNTIL,-1L);
        com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"skill.charge",p.position(),.80F,1F);
        play(p,s,true,0,-1);publish(p,s);return true;
    }
    private static void play(ServerPlayer p,Session s,boolean charging,float offset,float heldPose){
        long clock=p.level().getGameTime()-(charging?0:Math.round(offset*20));
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,new WeaponVisual(s.move.ordinal(),clock,s.yaw,charging,offset,s.target==null?-1:s.target.getId(),heldPose));
        PlayerActions.get().playWeapon(p,s.move,charging,offset);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p,new WeaponAnimationPayload(p.getId(),s.move.ordinal(),charging,offset));
    }
    private static void publish(ServerPlayer p,Session s){
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.DEVASTATOR_VISUAL,new DevastatorVisual(kind(s.move),s.id,s.released,s.phase,s.target==null?-1:s.target.getId(),
                s.origin.x,s.origin.y,s.origin.z,(float)s.direction.x,(float)s.direction.y,(float)s.direction.z,s.timing.radius(),s.timing.effectStart(),s.timing.effectEnd(),
                Math.max(0,s.highest-(s.landed?s.origin.y:p.getY())),s.peakDown,
                s.targets.stream().map(plan->new DevastatorVisual.Contact(plan.target().getId(),(float)plan.contact(),plan.groundAnchor())).toList(),
                s.move==WeaponMove.BULLETDIVE_DROP&&!s.landed&&s.target!=null?s.target.position():null));
    }
    @SubscribeEvent public static void tick(PlayerTickEvent event){
        if (!com.codex.blacklight.registry.ModAttachments.available(event.player)) { if (event.player instanceof net.minecraft.server.level.ServerPlayer removed) cancel(removed); return; }
        if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        if(!(event.player instanceof ServerPlayer p))return;var s=ACTIVE.get(p);if(s==null)return;
        // A fall can legitimately take arbitrarily long. Source landing is
        // SupportingSurface-driven; only leaving the world cancels a void dive.
        if(!eligible(p)||com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getActivePower()!=s.form
                ||p.getY()<p.level().getMinBuildHeight()-64){cancel(p);return;}
        if(!s.bodyRecovered)p.fallDistance=0;
        s.highest=Math.max(s.highest,p.getY());
        // Never keep steering after a release or swap. A retained identity behind
        // cover is not a live guidance point, even during charge and takeoff.
        boolean diveChanged=false;
        if(s.move==WeaponMove.BULLETDIVE_DROP&&!s.landed){
            Entity current=CombatTargeting.diveTarget(p);
            diveChanged=s.target!=current;
            s.target=current;
            if(diveChanged&&s.phase!=FLIGHT)publish(p,s);
        }
        if(s.phase==CHARGE){
            var input=INPUT.get(p);if(input==null||p.tickCount-input.tick()>25){cancel(p);return;}
            if(s.move!=WeaponMove.BULLETDIVE_DROP&&!CriticalMassSystem.ready(p)){cancel(p);return;}
            var charge=s.definition.charge().orElseThrow();int age=p.tickCount-s.phaseTick;
            var velocity=p.getDeltaMovement();p.setDeltaMovement(velocity.x*.25,p.onGround()?velocity.y:Math.max(-.02,velocity.y*.2),velocity.z*.25);p.hurtMarked=true;
            int minimum=charge.minimumTicks()+(int)Math.ceil(s.definition.transitionSeconds()*20-.00001);
            int full=minimum+charge.holdTicks();
            if(s.requestedRelease&&age<full&&s.move!=WeaponMove.BULLETDIVE_DROP){
                var ordinary=s.input;cancel(p);WeaponCombatSystem.request(p,ordinary);return;
            }
            if(age>=minimum&&(s.move==WeaponMove.BULLETDIVE_DROP?s.requestedRelease||age>=full:age>=full)){
                s.phase=RELEASE;s.phaseTick=p.tickCount;s.released=p.level().getGameTime();s.origin=p.position();
                com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Devastator release {} session={} chargeTicks={} released={}",
                        s.move.id,s.id,age,s.released);
                if(kind(s.move)==2)aim(p,s);
                else if(s.move!=WeaponMove.BULLETDIVE_DROP && s.move!=WeaponMove.DEV_AIR_GROUNDSPIKE) {
                    String cue=kind(s.move)==0?"groundspike":"tendril";
                    com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"skill."+cue,s.origin,1F,1F);
                }
                play(p,s,false,charge.releaseTime(),-1);publish(p,s);
            }
            return;
        }
        boolean landing=s.move==WeaponMove.BULLETDIVE_DROP||s.move==WeaponMove.DEV_AIR_GROUNDSPIKE;
        if(landing&&!s.landed){
            var l=s.definition.landing().orElseThrow(()->new IllegalStateException("Missing source landing "+s.move.id));
            if(s.phase==RELEASE){
                // Play the source release/air antic before committing the fall.
                double preparation=s.move==WeaponMove.BULLETDIVE_DROP?1D/6:1D;
                if((p.level().getGameTime()-s.released)/20D<preparation){
                    p.setDeltaMovement(0,p.onGround()?0:-.015,0);p.hurtMarked=true;return;
                }
                s.phase=FLIGHT;s.phaseTick=p.tickCount;
                if (s.move==WeaponMove.BULLETDIVE_DROP)
                    com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"move.dive_start",p.position(),.71F,1F);
                com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Devastator flight {} session={} y={} released={} flightTick={}",
                        s.move.id,s.id,p.getY(),s.released,p.level().getGameTime());
                float offset=s.definition.charge().orElseThrow().releaseTime()+(float)((p.level().getGameTime()-s.released)/20D);
                play(p,s,false,offset,l.holdTime());publish(p,s);
            }
            boolean terrainFloor=p.onGround()&&com.codex.blacklight.movement.TerrainTraversal.supportBelow(p,.05);
            Entity platform=!terrainFloor&&DiveSupport.probe(p.onGround(),s.previousFlightY,p.getY())
                    ?DiveSupport.platform(p):null;
            s.previousFlightY=p.getY();
            if(terrainFloor||platform!=null){
                // An airborne graveyard needs soil. A solid entity can stop the
                // player, but cannot anchor spikes or spend critical mass.
                if(platform!=null&&s.move!=WeaponMove.BULLETDIVE_DROP){cancel(p);return;}
                s.landed=true;s.phase=LAND;s.phaseTick=p.tickCount;s.released=p.level().getGameTime();s.origin=p.position();
                com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Devastator land {} session={} y={} onGround={} fallHeight={} peakDown={}",
                        s.move.id,s.id,p.getY(),p.onGround(),Math.max(0,s.highest-s.origin.y),s.peakDown);
                if(s.move!=WeaponMove.BULLETDIVE_DROP)
                    com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"skill.groundspike",s.origin,1F,.98F);
                if(platform!=null){
                    if(!landOnPlatform(p,s,platform))return;
                }else if(s.move==WeaponMove.BULLETDIVE_DROP){
                    double fall=Math.max(0,s.highest-s.origin.y);
                    // Sample the real footing before the crater can replace it. Never replay
                    // the generic forward fist contact when the landing clip advances.
                    s.feedback=true;
                    TerrainImpactEffects.dive(p,s.origin,fall);
                    var terrain=BulletdiveTerrain.begin(p,s.id,s.origin,fall);
                    com.codex.blacklight.forge.PacketDistributor.sendToPlayersTrackingEntityAndSelf(p,
                            com.codex.blacklight.network.CombatImpactPayload.dive(s.origin.x,s.origin.y,s.origin.z,terrain.radius(),fall));
                    s.timing=new DevastatorTiming(s.timing.effectStart(),s.timing.effectEnd(),s.timing.damageStart(),s.timing.damageEnd(),
                            s.timing.targetStart(),s.timing.targetStop(),Math.max(6F,(float)terrain.radius()+2F),s.timing.damage(),s.timing.targets());
                }
                float begin=s.timing.effectStart();s.timing=new DevastatorTiming(0,s.timing.effectEnd()-begin,
                        Math.max(0,s.timing.damageStart()-begin),Math.max(.1F,s.timing.damageEnd()-begin),
                        Math.max(0,s.timing.targetStart()-begin),Math.max(0,s.timing.targetStop()-begin),s.timing.radius(),s.timing.damage(),s.timing.targets());
                play(p,s,false,l.impactTime(),-1);publish(p,s);
            }else{
                // A stale ground bit cannot create a blast. Allow a few
                // packets for position reconciliation, then free the actor.
                // True airborne travel has no timeout, even above world height.
                s.unconfirmedGround=p.onGround()?s.unconfirmedGround+1:0;
                if(s.unconfirmedGround>=5){cancel(p);return;}
                int falling=p.tickCount-s.phaseTick;
                double down=s.move==WeaponMove.BULLETDIVE_DROP?BulletdivePhysics.downSpeed(falling):Math.min(5.0,.45+falling*.22);
                s.peakDown=Math.max(s.peakDown,down);
                Vec3 horizontal=Vec3.ZERO;
                if(s.move==WeaponMove.BULLETDIVE_DROP){
                    var movement=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.MOVEMENT_STATE);var input=movement.wallInput();
                    if(s.target!=null)horizontal=BulletdiveSteering.guided(p.position(),s.target.position(),
                            s.target.position().subtract(s.target.xo,s.target.yo,s.target.zo),falling,movement.cameraYaw(p.getYRot()),input.forward(),input.sideways());
                    else horizontal=BulletdiveSteering.horizontal(p.position(),p.getDeltaMovement(),movement.cameraYaw(p.getYRot()),
                            input.forward(),input.sideways(),null);
                }
                p.setDeltaMovement(horizontal.x,-down,horizontal.z);p.hurtMarked=true;
                if(diveChanged||p.tickCount%2==0)publish(p,s);
                return;
            }
        }
        if(s.landed&&!s.bodyRecovered)commitLandingPosition(p,s);
        if(!s.bodyRecovered&&s.move.aerial()&&!landing&&!p.onGround()){
            p.setDeltaMovement(0,-.015,0);p.hurtMarked=true;
        }else if(!s.bodyRecovered&&p.onGround()){var v=p.getDeltaMovement();p.setDeltaMovement(0,v.y,0);}
        double age=(p.level().getGameTime()-s.released)/20D;
        boolean pain=kind(s.move)==2;
        if(pain&&!s.bodyRecovered&&age<=s.timing.damageEnd())aim(p,s);
        if(!s.spent&&s.move!=WeaponMove.BULLETDIVE_DROP&&age>=DevastatorCollision.spendAt(s.move,s.timing)){
            // Critical Pain needs a primary contact. Resolve the actual lock at commit,
            // before touching either resource, then keep that actor and body region.
            if(pain&&!preparePain(p,s)){
                var held=INPUT.get(p);
                cancel(p);
                if(held!=null)INPUT.put(p,held); // holding the chord must not start a second cast
                p.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.blacklight.pain_no_lock"),true);
                return;
            }
            if(!eligible(p)||ACTIVE.get(p)!=s||!CriticalMassSystem.spend(p)||!eligible(p)||ACTIVE.get(p)!=s){cancel(p);return;}
            s.spent=true;
            if(pain){
                com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"skill.pain",s.origin,1F,1F);
                publish(p,s);
            }
        }
        if(!s.targetsSelected&&(s.spent||s.move==WeaponMove.BULLETDIVE_DROP&&s.landed)){
            selectTargets(p,s);s.targetsSelected=true;publish(p,s);
        }
        if(!s.feedback&&(!pain||s.spent)&&age>=s.timing.effectStart()){
            s.feedback=true;CombatImpactEffects.ground(p,s.move,s.direction);
        }
        if(s.move==WeaponMove.BULLETDIVE_DROP||s.spent){
            if(age>=s.timing.damageStart()&&age<=s.timing.damageEnd()){strike(p,s,age);if(ACTIVE.get(p)!=s)return;}
            directStrike(p,s,age);if(ACTIVE.get(p)!=s)return;
        }
        float releaseOffset=s.definition.charge().orElseThrow().releaseTime();
        double clip=(p.level().getGameTime()-s.released)/20D+(s.landed?s.definition.landing().orElseThrow().impactTime():releaseOffset);
        // On a moving deck the source floor recovery would pin the actor in
        // world space. Release early, especially if the craft drops away.
        boolean deckRecovered=s.deck!=null&&p.tickCount-s.phaseTick>=(p.onGround()?7:3);
        if(!s.bodyRecovered&&(deckRecovered||clip>=s.definition.durationTicks()/20D)){
            // Finished source body recovery releases movement immediately;
            // tissue and scene-distortion fade keep only their observer snapshot.
            s.bodyRecovered=true;s.phase=RECOVERY;
            if(com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.WEAPON_VISUAL).move()==s.move.ordinal()){
                com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,WeaponVisual.EMPTY);NativePlayerActionBackend.clear(p);
            }
            publish(p,s);
        }
        if(s.deck!=null&&s.bodyRecovered&&age>=s.timing.damageEnd()){cancel(p);return;}
        if(age>=DevastatorEffectTimeline.visibleEnd(kind(s.move),s.timing.effectStart(),s.timing.effectEnd())
                &&clip>=s.definition.durationTicks()/20D){cancel(p);}
    }
    private static boolean preparePain(ServerPlayer p,Session s){
        if(s.painFocus==null||s.target==null||s.target.level()!=p.level())return false;
        if(s.target instanceof LivingEntity living){
            if(!ExplicitTarget.exposed(living))return false;
            selectTargets(p,s);
            if(s.targets.isEmpty())return false;
        }else if(!ExplicitTarget.mechanical(s.target))return false;
        s.targetsSelected=true;
        return true;
    }

    private static void aim(ServerPlayer p,Session s){
        var prior=s.target;
        if(!s.spent){
            var focus=CombatTargeting.lockedSelection(p);
            s.painFocus=focus!=null&&focus.visibleWithinRange(p,s.timing.radius())?focus:null;
            s.target=s.painFocus==null?null:s.painFocus.target();
        }else if(s.painFocus==null||!s.painFocus.visibleWithinRange(p,s.timing.radius()))return;
        Vec3 ray=s.painFocus!=null?s.painFocus.point(p)
                .subtract(p.getEyePosition()).normalize():Vec3.directionFromRotation(p.getXRot(),com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.MOVEMENT_STATE).cameraYaw(p.getYRot()));
        if(prior==s.target&&ray.distanceToSqr(s.direction)<.000001&&p.tickCount%10!=0)return;
        s.direction=ray;s.yaw=(float)Math.toDegrees(Math.atan2(-ray.x,ray.z));
        var v=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.WEAPON_VISUAL);
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,new WeaponVisual(v.move(),v.started(),s.yaw,v.charging(),v.clipOffset(),s.target==null?-1:s.target.getId(),v.travelPose(),v.attackPose()));
        publish(p,s);
    }
    /** Resolve the supporting chassis before any moving target can leave the
     * wave. A lock alone never grants damage. A rejected hit still ends the
     * falling pose and cannot retry via the radial lane. */
    private static boolean landOnPlatform(ServerPlayer p,Session s,Entity floor){
        s.feedback=true;
        s.deck=floor;
        p.setDeltaMovement(Vec3.ZERO);
        p.hurtMarked=true;
        double fall=Math.max(0,s.highest-s.origin.y);
        Vec3 point=DiveSupport.contact(p,floor);
        float damage=BulletdivePhysics.impactDamage(s.timing.damage(),fall);
        boolean hit=point!=null&&HullImpact.BLAST.strike(p,floor,damage,point,ExplicitTarget.hullBoxes(floor),
                1,true,()->ACTIVE.get(p)==s,new Vec3(0,-Math.max(1,s.peakDown),0),true);
        com.codex.blacklight.BlacklightNeoMod.LOGGER.debug(
                "Dive support session={} hull={} id={} accepted={} fall={} damage={} point={}",
                s.id,floor.getType().getDescriptionId(),floor.getId(),hit,fall,hit?damage:0,point);
        if(ACTIVE.get(p)!=s)return false;
        if(!hit){cancel(p);return false;}
        s.struck.add(floor.getUUID());
        s.hits++;
        TerrainImpactEffects.diveFeedback(p,point,fall);
        return true;
    }
    private static void commitLandingPosition(ServerPlayer p,Session s){
        boolean support=s.deck!=null?p.onGround():com.codex.blacklight.movement.TerrainTraversal.supportBelow(p,.01);
        s.landingFallSpeed=support?.08:(s.landingFallSpeed+.08)*.98;
        // The server now owns the recovery collision result. If the crater
        // removes support, keep real downward gravity instead of hovering at
        // the old impact point. No source Coord Y is added to the actor.
        p.setDeltaMovement(Vec3.ZERO);
        if(!DiveSupport.onHub(p,s.deck))
            p.move(net.minecraft.world.entity.MoverType.SELF,new Vec3(0,-s.landingFallSpeed,0));
        // move() already computed actual entity collision. A terrain-only
        // query here would immediately clear ground on a perfectly solid roof.
        if(s.deck==null)p.setOnGround(com.codex.blacklight.movement.TerrainTraversal.supportBelow(p,.01));
        p.connection.resetPosition();
        if(p.serverLevel().players().contains(p))p.serverLevel().getChunkSource().move(p);
        var action=com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.PLAYER_ACTION);
        PacketDistributor.sendToPlayer(p,new com.codex.blacklight.network.NativeRootMotionPayload(
                p.level().getGameTime(),action.revision(),p.getX(),p.getY(),p.getZ()));
    }
    private static void strike(ServerPlayer p,Session s,double age){
        int kind=kind(s.move);double radius=s.timing.radius();
        var origin=kind==2?p.getEyePosition():s.origin;
        // A focused beam cannot transfer its primary damage to a different hull.
        List<Entity> ordered;
        if(kind==2)ordered=s.target!=null&&ExplicitTarget.mechanical(s.target)?List.of(s.target):List.of();
        else{
            ordered=new ArrayList<>(ExplicitTarget.hullsIn(p,new net.minecraft.world.phys.AABB(origin,origin).inflate(radius)));
            ordered.sort(Comparator.comparingInt(hull->hull==s.target?0:1));
        }
        for(var vehicle:ordered){
            if(ACTIVE.get(p)!=s)return;
            if(s.struck.contains(vehicle.getUUID())
                    ||s.struck.size()>=s.timing.targets()||!ExplicitTarget.selectable(p,vehicle))continue;
            var point=kind==2&&vehicle==s.target?ExplicitTarget.point(p,vehicle):
                    ExplicitTarget.hullPoint(origin,vehicle);
            if(kind==0&&!graveContactSupported(p,point))continue;
            double distance=point.distanceTo(kind==2?p.getEyePosition():s.origin);if(distance>radius)continue;
            if(!CombatTargeting.clearRay(p,p.getEyePosition(),point))continue;
            if(kind==2){var delta=point.subtract(p.getEyePosition());double along=delta.dot(s.direction);
                if(along<0||delta.subtract(s.direction.scale(along)).length()>1.25)continue;}
            double contact=kind==2?s.timing.targetStart():s.timing.contactAt(distance);
            if(age<contact||age>Math.min(s.timing.damageEnd(),contact+DevastatorCollision.targetDuration(s.move)))continue;
            float damage=s.timing.damage();if(kind==3)damage=BulletdivePhysics.impactDamage(damage,s.highest-s.origin.y);
            if(hurtHull(p,s,vehicle,damage,point)){
                s.struck.add(vehicle.getUUID());s.hits++;
                if(s.hits==1)SkillImpact.firstWave(p,kind,point,false);
            }
        }
        for(var plan:s.targets){
            if(ACTIVE.get(p)!=s)return;
            var target=plan.target();
            if(s.struck.size()>=s.timing.targets())break;
            if(s.struck.contains(target.getUUID())||!ExplicitTarget.exposed(target)||!CombatTargeting.damageable(p,target)||!CombatTargeting.visibleWithinRange(p,target,radius))continue;
            double contact=plan.contact();
            if(kind==0&&!GroundSpikePin.touches(target,plan.groundAnchor()))continue;
            if(age<contact||age>Math.min(s.timing.damageEnd(),contact+DevastatorCollision.targetDuration(s.move)))continue;
            var body = AnimatedHurtBody.of(target);
            var skin = body == null ? null : targetSurface(p, s, body, kind, radius);
            if (body != null && skin == null) continue;
            var point = skin != null ? skin.point() : kind==2 ? (CombatTargeting.multipart(target)
                    ? CombatTargeting.closestPoint(p.getEyePosition(),target) : target.getBoundingBox().getCenter())
                    : CombatTargeting.positionNear(s.origin,target);
            double distance=point.distanceTo(kind==2?p.getEyePosition():s.origin);
            if(distance>radius)continue;
            if(kind==2){var delta=point.subtract(p.getEyePosition());double along=delta.dot(s.direction);
                if(along<0||delta.subtract(s.direction.scale(along)).length()>Math.max(1.25,target.getBbWidth()*.65))continue;
                // Source target-control duration bounds this MC travel driver.
                // Adapt acceleration for distant targets so the declared reach
                // remains usable within the finite source effect lease.
            }
            float damage=s.timing.damage();
            if(kind==3)damage=BulletdivePhysics.impactDamage(damage,s.highest-s.origin.y);
            if (BossSkillDamage.applies(target) && !s.bossHits.claim(target.getUUID())) continue;
            if(hurt(p,target,damage,s.move==WeaponMove.BULLETDIVE_DROP,skin,new HitContext("target_control",0,contact,damage))){
                if(ACTIVE.get(p)!=s)return;
                s.struck.add(target.getUUID());s.hits++;
                if(s.hits==1)SkillImpact.firstWave(p,kind,point,PlayerHitEffects.fleshBody(target));
                // A damage listener can replace the victim before hurt() returns.
                if(!ModAttachments.available(target))continue;
                if(kind==0){
                    int ticks=(int)Math.ceil((s.timing.effectEnd()-.2-age)*20);
                    if(!GroundSpikePin.catchMob(target,plan.groundAnchor(),ticks,s.yaw,p,s.id,s.origin,1F))
                        ImpactControl.begin(target,new ImpactProfile(HitReaction.HEAVY,ImpactProfile.UP,12,0,0,false),s.yaw);
                    if(s.hits==1)GroundSpikePin.watchLanding(target);
                    WeaponImpact.contact(p,target,ImpactTier.FINISHER,s.hits==1,null,s.move,s.origin);
                    continue;
                }
                var outward=point.subtract(s.origin).multiply(1,0,1);
                if(outward.lengthSqr()<.0001)outward=s.direction;else outward=outward.normalize();
                ImpactControl.begin(target,new ImpactProfile(HitReaction.HEAVY,ImpactProfile.FALL,40,.6,.15,true),s.yaw);
                if(!NativeBossBodyControl.ownsPose(target)
                        &&!(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&host.giantBoss())
                        &&!ConsumeSystem.grappleProtected(target)){
                    double resistance=target.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE);
                    target.setDeltaMovement(outward.scale(.6*(1-resistance)).add(0,.15*(1-resistance),0));target.hurtMarked=true;
                }
                WeaponImpact.contact(p,target,ImpactTier.FINISHER,false,null,s.move,kind==2?p.getEyePosition():s.origin);
            }
        }
    }
    private static void selectTargets(ServerPlayer p,Session s){
        int kind=kind(s.move);double radius=s.timing.radius();
        var candidates=kind==2?(s.target instanceof LivingEntity living?new ArrayList<>(List.of(living)):new ArrayList<LivingEntity>()):
                CombatTargeting.candidates(p,p.getBoundingBox().inflate(radius),t->ExplicitTarget.exposed(t)&&CombatTargeting.damageable(p,t));
        candidates.sort(CombatTargeting.contactPriority(p));
        for(var target:candidates){
            if(s.targets.size()>=s.timing.targets())break;
            if(!CombatTargeting.damageable(p,target)||!CombatTargeting.visibleWithinRange(p,target,radius))continue;
            var body=AnimatedHurtBody.of(target);
            var skin=body==null ? null : targetSurface(p,s,body,kind,radius);
            if(body!=null && skin==null)continue;
            var point=skin!=null ? skin.point() : kind==2 ? (CombatTargeting.multipart(target)
                    ? CombatTargeting.closestPoint(p.getEyePosition(),target) : target.getBoundingBox().getCenter())
                    : CombatTargeting.positionNear(s.origin,target);
            double distance=point.distanceTo(kind==2?p.getEyePosition():s.origin);if(distance>radius)continue;
            if(kind==2&&!CombatTargeting.clearRay(p,p.getEyePosition(),point))continue;
            Vec3 anchor=kind==0?GroundSpikePin.groundAt(p,point):null;
            if(kind==0&&anchor==null)continue;
            double contact=kind==2?Math.max(s.timing.targetStart(),s.timing.effectStart()+
                    Math.min(distance/(30*DevastatorTiming.SOURCE_WORLD_SCALE),DevastatorCollision.targetDuration(s.move))):s.timing.contactAt(distance);
            s.targets.add(new TargetPlan(target,contact,anchor));
        }
    }
    private static boolean graveContactSupported(ServerPlayer p,Vec3 point){
        return GroundSpikePin.groundAt(p,point)!=null;
    }
    private static boolean hurtHull(ServerPlayer p,Session s,Entity hull,float damage,Vec3 point){
        if(kind(s.move)==0)return HullImpact.SPIKE.spike(p,hull,damage,point,ExplicitTarget.hullBoxes(hull),
                1,s.hits==0,()->ACTIVE.get(p)==s,true);
        return HullImpact.BLAST.strike(p, hull, damage, point, ExplicitTarget.hullBoxes(hull),
                1, s.hits == 0, () -> ACTIVE.get(p) == s);
    }
    private static HydraHurtContact.Contact targetSurface(ServerPlayer player, Session session,
                                                          AnimatedHurtBody body, int kind, double radius) {
        Vec3 eye = player.getEyePosition();
        if (kind == 2) {
            return DevastatorCollision.skinContact(body, eye, eye.add(session.direction.scale(radius)), 1.25,
                    point -> CombatTargeting.clearRay(player, eye, point));
        }
        return DevastatorCollision.skinContact(body, session.origin, session.origin, radius,
                point -> CombatTargeting.clearRay(player, eye, point) && (kind != 0 || graveContactSupported(player, point)));
    }

    private static boolean hurt(ServerPlayer p,LivingEntity target,float damage,boolean bulletdive,HydraHurtContact.Contact skin,HitContext context){
        var prior=HIT_CONTEXT.get();HIT_CONTEXT.set(context);
        try {
            if (bulletdive) {
                var source = BossSkillDamage.applies(target) ? p.damageSources().playerAttack(p) : BulletdiveDamage.source(p);
                return skin == null ? GuardContact.direct(target,source,damage) == GuardContact.BODY : ((AnimatedHurtBody)target).hurtAt(source, damage, skin);
            }
            return DevastatorDamage.hurt(p, target, damage, skin);
        }
        finally{if(prior==null)HIT_CONTEXT.remove();else HIT_CONTEXT.set(prior);}
    }
    // Do not spend the boss's one contact on the weak leading edge. An
    // unplanned bystander or a missed, expired plan can still take a real hit.
    private static boolean primaryPending(Session s, LivingEntity target, double age) {
        for (var plan : s.targets) {
            if (plan.target() == target) {
                return age <= Math.min(s.timing.damageEnd(), plan.contact() + DevastatorCollision.targetDuration(s.move));
            }
        }
        return false;
    }
    private static void directStrike(ServerPlayer p,Session s,double age){
        double active=age-DevastatorCollision.activeStart(s.move,s.timing);
        for(var track:DevastatorCollision.tracks(s.move)){
            if(active+1e-6<track.begin()||active>track.end()+1e-6)continue;
            double scale=DevastatorTiming.SOURCE_WORLD_SCALE,radius=track.radius()*scale;
            var forward=Vec3.directionFromRotation(0,s.yaw);
            var center=p.position().add(0,track.offsetY()*scale,0).add(forward.scale(track.forwardOffset()*scale));
            // Motion_Root uses the source actor frame; MC's flat player uses
            // its torso anchor for the same pitched capsule. This root bridge
            // is explicit adaptation, not a recovered native joint callback.
            if(track.extendingCapsule())center=p.position().add(0,p.getBbHeight()*.58,0);
            final var capsuleOrigin=center;
            var end=track.extendingCapsule()?center.add(s.direction.scale((active-track.begin())*track.travelVelocity())):center;
            var struck=s.directStruck.computeIfAbsent(track.sourceTrack(),ignored->new HashSet<>());
            var volume=new net.minecraft.world.phys.AABB(center,end).inflate(radius);
            var candidates=CombatTargeting.candidates(p,volume,t->ExplicitTarget.exposed(t)&&CombatTargeting.damageable(p,t));
            for(var hull:ExplicitTarget.hullsIn(p,volume)){
                if(ACTIVE.get(p)!=s)return;
                if(struck.size()>=64||struck.contains(hull.getUUID()))continue;
                for(var box:ExplicitTarget.hullBoxes(hull)){
                    var hit=ProjectileSphereContact.sweep(center,end,radius,box);
                    if(hit==null||!CombatTargeting.clearRay(p,p.getEyePosition(),hit.point()))continue;
                    var horizontal=hit.point().subtract(center).multiply(1,0,1);
                    if(track.arc()>0&&track.arc()<360&&horizontal.lengthSqr()>1e-6&&horizontal.normalize().dot(forward)<Math.cos(Math.toRadians(track.arc()/2)))continue;
                    if(hurtHull(p,s,hull,DevastatorDamage.secondary(track.damage()),hit.point())){
                        struck.add(hull.getUUID());s.hits++;
                        if(s.hits==1)SkillImpact.firstWave(p,kind(s.move),hit.point(),false);
                    }
                    break;
                }
            }
            candidates.sort(CombatTargeting.contactPriority(p));
            for(var target:candidates){
                if(ACTIVE.get(p)!=s)return;
                if(struck.size()>=64)break;
                if (struck.contains(target.getUUID())
                        || !CombatTargeting.visibleWithinRange(p,target,radius+center.distanceTo(end)+Math.abs(track.offsetY())*scale)) continue;
                var body = AnimatedHurtBody.of(target);
                HydraHurtContact.Contact skin = null;
                if (body != null) {
                    skin = DevastatorCollision.skinContact(body, center, end, radius, point ->
                            withinArc(point, capsuleOrigin, forward, track.arc()) && CombatTargeting.clearRay(p, p.getEyePosition(), point));
                    if (skin == null) continue;
                } else {
                    double contactDistance=track.extendingCapsule()?CombatTargeting.hitboxes(target).stream()
                            .mapToDouble(box->DevastatorCollision.capsuleDistanceSquared(capsuleOrigin,end,box)).min().orElse(Double.POSITIVE_INFINITY)
                            :CombatTargeting.distanceSquared(center,target);
                    if (contactDistance > radius*radius || !withinArc(CombatTargeting.closestPoint(center,target),center,forward,track.arc())) continue;
                }
                if (BossSkillDamage.applies(target)
                        && (primaryPending(s, target, age) || !s.bossHits.claim(target.getUUID()))) continue;
                float damage=DevastatorDamage.secondary(track.damage());
                if(hurt(p,target,damage,s.move==WeaponMove.BULLETDIVE_DROP,skin,new HitContext("direct_"+track.sourceTrack(),track.sourceTrack(),
                        DevastatorCollision.activeStart(s.move,s.timing)+track.begin(),damage))){
                    if(ACTIVE.get(p)!=s)return;
                    struck.add(target.getUUID());s.hits++;
                    if(s.hits==1)SkillImpact.firstWave(p,kind(s.move),target.getBoundingBox().getCenter(),PlayerHitEffects.fleshBody(target));

                    if(ModAttachments.available(target))CombatImpactEffects.devastator(p,target,s.move,capsuleOrigin);
                }
            }
        }
    }
    private static boolean withinArc(Vec3 point, Vec3 center, Vec3 forward, double arc) {
        var delta = point.subtract(center).multiply(1, 0, 1);
        return arc <= 0 || arc >= 360 || delta.lengthSqr() <= .000001
                || delta.normalize().dot(forward) >= Math.cos(Math.toRadians(arc / 2));
    }
    public static void cancel(ServerPlayer p){
        INPUT.remove(p);var s=ACTIVE.remove(p);if(s==null)return;
        if(kind(s.move)==0)GroundSpikePin.releaseSession(p,s.id);
        if(!ModAttachments.available(p))return;
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.DEVASTATOR_VISUAL,DevastatorVisual.EMPTY);
        if(com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.WEAPON_VISUAL).move()==s.move.ordinal()){
            com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,WeaponVisual.EMPTY);
            NativePlayerActionBackend.clear(p);
        }
        if(!s.bodyRecovered)p.fallDistance=0;
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST) public static void death(LivingDeathEvent e){if(!e.isCanceled()&&e.getEntity() instanceof ServerPlayer p)cancel(p);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){if(e.getEntity() instanceof ServerPlayer p)cancel(p);}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e){if(e.getEntity() instanceof ServerPlayer p)cancel(p);}
    @SubscribeEvent public static void serverStopping(net.minecraftforge.event.server.ServerStoppingEvent e){
        for(var p:java.util.List.copyOf(ACTIVE.keySet()))cancel(p);
        INPUT.clear();ACTIVE.clear();
    }
}
