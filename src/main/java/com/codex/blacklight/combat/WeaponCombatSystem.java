package com.codex.blacklight.combat;

import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.animation.PlayerAction;
import com.codex.blacklight.animation.PlayerActions;
import com.codex.blacklight.network.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.*;
import net.minecraft.sounds.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import com.codex.blacklight.forge.PacketDistributor;
import java.util.*;

/** Separate weapon actions; server owns each contact and never trusts a client target. */
public final class WeaponCombatSystem {
    private static final int COMBO_GRACE_TICKS=10;
    private record Chain(int expiresAt,WeaponMove move,com.codex.blacklight.power.PowerForm form,LivingEntity target,int beat,long confirmedAt){
        boolean open(int now){return expiresAt-now>0;}
    }
    private static final Map<ServerPlayer,Session> ACTIVE=new HashMap<>();
    private static final Map<ServerPlayer,Chain> CHAINS=new WeakHashMap<>();
    private record Buttons(WeaponButtons keys,int updated){boolean held(WeaponMove.Input input){return keys.held(input);}}
    private static final Map<ServerPlayer,Buttons> BUTTONS=new WeakHashMap<>();
    private static final Map<ServerPlayer,AirComboControl.Series> AIR_HITS=new WeakHashMap<>();
    private record LastContact(UUID owner,long time){}
    private static final Map<LivingEntity,LastContact> LAST_CONTACT=new WeakHashMap<>();
    private static long nextCutStroke;
    private record PendingCut(LivingEntity victim,boolean lethal,Vec3 previousPosition,int expires,Set<String> edges,Map<String,WeaponCutContact.Contact> blades){}
    private static final class Session {
        final UUID attackId=UUID.randomUUID();
        double clawSlideSpeed;
        double entrySlideSpeed;
        float heldCharge;
        boolean sprintBlade;
        long cutStroke=++nextCutStroke;
        int cutWindow=-1;
        final WeaponMove move;int started;final int created;float yaw,previousYaw;Vec3 direction;float clipOffset;double pursuitTravel;
        final com.codex.blacklight.power.PowerForm form;
        final Map<UUID,Integer> closeSweepHits=new HashMap<>();
        final Map<UUID,PendingCut> pendingCuts=new LinkedHashMap<>();
        boolean webOnHull, hammerOnPlate;
        final Set<UUID> attemptedHulls = new HashSet<>();
        final BossHitWindow bossHits = new BossHitWindow();
        final Set<UUID> hit=new HashSet<>();int hitstop,hitstopHeld;long hitstopStarted;
        int brakeAt,carry;
        boolean airborneBrake, gathering, diveStarted, plateHit;
        int inputAge(ServerPlayer p) {return CombatCadence.inputAge(p.tickCount-started,brakeAt,carry);}
        int soundedStroke=-1;
        boolean feedbackSent;
        final StrokeSound surfaceSound=new StrokeSound();
        boolean charging,released,queuedHeld,tookOff,lifted,impactEffect,groundEffect,locked;
        WeaponMove.Input input,queued,early;boolean earlyHeld,fullyCharged;int landed=-1,contact=-1,flight=-1,travelStarted,travelBudget,stuckTicks;boolean pounceCommitted,traveling;float chargePower;double travelSpeed;Vec3 lastTargetPosition;
        Vec3 hammerFloor;
        Vec3 targetStep=Vec3.ZERO;
        int jumpAt=-1,evadeAt=-1,beat;
        long confirmedAt;
        boolean evadeAir,confirmed,airLink,crossedTarget;
        Vec3 queuedFrom;
        float evadeYaw, assistYaw, assistPitch;
        Vec3 previousFeet;LivingEntity target,queuedTarget;Entity mechanicalTarget;final Map<UUID,List<AABB>> previousTargets=new HashMap<>();
        double peakY;
        boolean fullChargeSignaled;
        Entity focus(){return mechanicalTarget!=null?mechanicalTarget:target;}
        int targetId(){Entity focus=focus();return focus==null?-1:focus.getId();}
        Vec3 aimPoint(ServerPlayer player){
            if (locked && AirDescent.owns(move) && mechanicalTarget instanceof com.codex.blacklight.entity.MilitaryVehicle v) {
                Vec3 roof=AirDescent.roofAim(player.position(),v.position().add(0,v.definition().height(),0));
                if(roof!=null && com.codex.blacklight.military.vehicle.VehicleDamageBridge.loaded(player.serverLevel(),player.getEyePosition(),roof)
                        && CombatTargeting.clearRay(player,player.getEyePosition(),roof)) return roof;
            }
            return mechanicalTarget!=null?ExplicitTarget.point(player,mechanicalTarget):CombatTargeting.aimPoint(player,player.position(),target);
        }
        int mobilityStarted=-1;boolean mobilityFinished;Vec3 releaseDirection;double ballisticY;
        final Set<net.minecraft.core.BlockPos> terrainContacts=new HashSet<>();
        Session(ServerPlayer p,WeaponMove m,float offset,float heading){move=m;clipOffset=offset;started=p.tickCount-Math.round(offset*20);created=p.tickCount;form=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower();yaw=heading;previousYaw=yaw;direction=Vec3.directionFromRotation(0,yaw);previousFeet=p.position();peakY=p.getY();}
    }
    private static float diveHeightScale(ServerPlayer p,Session s){
        return (float)com.codex.blacklight.util.MathCompat.clamp(1D+Math.max(0D,(s.peakY-p.getY())-2.5D)/14D,1D,1.85D);
    }
    private WeaponCombatSystem(){}
    public static boolean groundSpikeGrace(ServerPlayer p){
        var s=ACTIVE.get(p);if(s==null||!s.move.groundSpike()||s.charging||s.traveling)return false;
        int age=p.tickCount-s.started;return age>=0&&age<s.move.start&&p.tickCount-s.created<=s.move.start+2;
    }
    static UUID currentAttackId(ServerPlayer player) {
        var session=ACTIVE.get(player);
        return session!=null ? session.attackId : ModAttachments.getData(player,ModAttachments.CLAW_COMBAT).attackId();
    }
    public static boolean busy(ServerPlayer p){return ACTIVE.containsKey(p)||DevastatorSystem.busy(p)||BackspineCombat.busy(p);}
    public static boolean active(ServerPlayer p){return ACTIVE.containsKey(p);}
    /** Ticks since the current session was created, or -1 without one. */
    public static int sessionAge(ServerPlayer p){var s=ACTIVE.get(p);return s==null?-1:p.tickCount-s.created;}
    private static boolean canExit(Session s){
        return s!=null && !s.charging && !s.traveling && s.move.supportsEvadeRecovery()
                && (s.move!=WeaponMove.CLAW_POUNCE || s.pounceCommitted)
                && (!CombatMotion.freeFlight(s.move) || s.focus()!=null || s.mobilityFinished);
    }
    /** Readiness and buffering are separate. No motion input can truncate contact or freeze. */
    public static boolean cancelableRecovery(ServerPlayer p){
        var s=ACTIVE.get(p);
        if(!canExit(s)||s.hitstop>0)return false;
        int t=s.inputAge(p);
        return t>=s.move.evadeRecoveryTick()&&!finishingDashStep(s,t);
    }
    public static void queueEvade(ServerPlayer p,boolean air,float yaw){
        var s=ACTIVE.get(p);
        if(!canExit(s)||!Float.isFinite(yaw)||!canRequest(p))return;
        // Air specials still require a deliberate press after travel and rake have finished.
        if(s.move.aerial()&&!s.move.airCombo())return;
        int t=s.inputAge(p);
        if(!CombatCadence.canBuffer(t,s.move.evadeRecoveryTick(),CombatCadence.EVADE_BUFFER))return;
        s.evadeAt=t;s.evadeAir=air;s.evadeYaw=yaw;
    }
    private static void queueJump(ServerPlayer p,Session s){
        int t=s.inputAge(p);
        if(canExit(s)&&CombatCadence.canBuffer(t,s.move.evadeRecoveryTick(),CombatCadence.jumpBuffer(s.move,s.queued!=null))){
            s.jumpAt=t;s.evadeAt=-1;
        }
    }
    /** A form swap cancels only a weapon-owned action, never a grab or devastator. */
    public static boolean canSwitchForm(ServerPlayer p){
        return !DevastatorSystem.busy(p) && (ACTIVE.containsKey(p)
                || ModAttachments.getData(p,ModAttachments.CLAW_COMBAT).action()==ClawCombatState.Action.IDLE);
    }
    /** Remove old contacts/charge/queued combo; airborne combo budget intentionally survives. */
    public static void prepareFormSwitch(ServerPlayer p){
        cancel(p);BUTTONS.remove(p);
    }
    public static boolean canSkillInterrupt(ServerPlayer p){if(BackspineCombat.busy(p))return false;var s=ACTIVE.get(p);return s==null||s.hit.isEmpty()&&(s.charging||p.tickCount-s.created<=2);}
    /** Physical traversal input remains available even while EF suppresses Input.jumping. */
    public static void movementInput(ServerPlayer p,boolean jumpPressed){
        var s=ACTIVE.get(p);
        if(s==null||!jumpPressed||s.move.landingAttack())return;
        queueJump(p,s);
        if(s.charging&&p.onGround())jumpOut(p,s);
    }
    private static void jumpOut(ServerPlayer p,Session s){
        var queued=s.queued;var keys=BUTTONS.get(p);
        boolean held=queued!=null&&s.queuedHeld&&keys!=null&&keys.held(queued);
        cancel(p);p.setOnGround(false);p.setDeltaMovement(s.direction.scale(.22).add(0,.75,0));p.hurtMarked=true;
        if(queued!=null)beginInput(p,WeaponMove.choose(s.form,queued,true,false,false),queued,held);
    }
    static boolean canRequest(ServerPlayer p){return canRequest(p,false);}
        static boolean canRequest(ServerPlayer p,boolean allowJumpCharge){
        if(com.codex.blacklight.disguise.DisguiseSystem.active(p)||com.codex.blacklight.power.BiomassSystem.active(p)||com.codex.blacklight.city.HydraTransport.active(p))return false;
        if(DevastatorSystem.busy(p))return false;
        var state=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);var movement=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE);
        return p.isAlive()&&!p.isSpectator()&&!p.isPassenger()&&state.isInfected()&&state.isPrototypeMode()&&WeaponMove.controls(state.getActivePower(),p.getMainHandItem().isEmpty()&&p.getOffhandItem().isEmpty())&&!com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING)&&!movement.wallTraversal().attached()&&(allowJumpCharge||movement.chargeTicks()==0);

    }
    /** A hit/terrain callback may kill, transform, travel or replace the actor's
     * action synchronously. An old stack frame never owns the replacement. */
    private static boolean currentSession(ServerPlayer p,Session s){
        if(ACTIVE.get(p)!=s)return false;
        if(canRequest(p)&&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower()==s.form)return true;
        cancel(p);return false;
    }
    public static void request(ServerPlayer p,boolean special){
        request(p,special?WeaponMove.Input.SPECIAL:WeaponMove.Input.ATTACK);
    }
    public static void requestSpecial(ServerPlayer p){request(p,WeaponMove.Input.SPECIAL);}
    /** Context press cannot replace an in-flight attack, charge, grab or movement action. */
    public static void requestStomp(ServerPlayer p){
        if(!canRequest(p)||busy(p)||!p.onGround()||p.isInWaterOrBubble()
                ||BlockThrowSystem.held(p)!=null||LocalWeaponMotion.find(WeaponMove.GROUND_STOMP.id).isEmpty()
                ||com.codex.blacklight.registry.ModAttachments.getData(p,ModAttachments.CLAW_COMBAT).action()!=ClawCombatState.Action.IDLE)return;
        start(p,WeaponMove.GROUND_STOMP,false,WeaponMove.Input.SPECIAL,0);
    }
    public static void acceptInput(ServerPlayer p,boolean attack,boolean special){
        acceptInput(p,attack,special,false,false);
    }
    public static void acceptInput(ServerPlayer p,boolean attack,boolean special,boolean action,boolean jump){
        if(com.codex.blacklight.disguise.DisguiseSystem.active(p)||com.codex.blacklight.power.BiomassSystem.active(p)||com.codex.blacklight.city.HydraTransport.active(p))return;
        if(DevastatorSystem.acceptInput(p,attack,special,action,jump))return;
        if(!action&&BackspineCombat.input(p,attack,special))return;
        var empty=new WeaponButtons(false,false,false,false);
        var old=BUTTONS.getOrDefault(p,new Buttons(empty,p.tickCount));
        var keys=new WeaponButtons(attack,special,action,jump);
        BUTTONS.put(p,new Buttons(keys,p.tickCount));
        if(!canRequest(p)){if(ACTIVE.containsKey(p)&&ACTIVE.get(p).charging)cancel(p);return;}
        var active=ACTIVE.get(p);
        if(active!=null&&jump&&!old.keys.jump()&&!active.move.landingAttack())queueJump(p,active);
        var intent=keys.intent();
        // A chord entered during startup replaces that uncommitted press exactly once.
        if(intent!=null&&intent.chord()&&intent!=old.keys.intent()&&active!=null
                &&!active.input.chord()&&(active.charging||p.tickCount-active.created<=2)
                &&active.hit.isEmpty()){
            cancel(p);requestInternal(p,intent,true);return;
        }
        if(active!=null&&active.charging&&!keys.held(active.input))active.released=true;
        if(intent!=null&&keys.pressedSince(old.keys)&&!(old.keys.intent()!=null&&old.keys.intent().chord()))requestInternal(p,intent,true);
    }
    public static void cancelHeldInput(ServerPlayer p){
        BackspineCombat.cancel(p);
        DevastatorSystem.cancel(p);
        BUTTONS.remove(p);
        var active=ACTIVE.get(p);
        if(active==null)return;
        active.queued=active.early=null;active.queuedTarget=null;
        active.evadeAt=active.jumpAt=-1;
        if(active.charging)cancel(p);
    }
    public static void request(ServerPlayer p,WeaponMove.Input input){requestInternal(p,input,false);}
    private static void requestInternal(ServerPlayer p,WeaponMove.Input input,boolean held){
        if(!canRequest(p))return;
        var state=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        var active=ACTIVE.get(p);
        if(active!=null){
            var followUp=active.move.followUp(input,state.getActivePower(),!p.onGround(),p.isSprinting());
            if(followUp!=null&&(!active.charging||active.released))active.evadeAt=-1;
            if((!active.charging||active.released)&&followUp!=null&&active.inputAge(p)>=active.move.comboBufferTick()){
                active.early=null;active.queued=input;active.queuedHeld=held;
                queueTarget(p,active,followUp);
            }else if(followUp!=null&&(!active.charging||active.released)){
                // A press during startup is remembered, not dropped; it queues once the buffer opens.
                active.early=input;active.earlyHeld=held;
            }
            return;
        }
        if(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CLAW_COMBAT).action()!=ClawCombatState.Action.IDLE)return;
        var last=CHAINS.get(p);
        WeaponMove move=null;
        if(last!=null&&last.form==state.getActivePower()&&last.open(p.tickCount))
            move=last.move.followUp(input,state.getActivePower(),!p.onGround(),p.isSprinting());
        if(move==null)move=WeaponMove.choose(state.getActivePower(),input,!p.onGround(),p.isSprinting(),false);
        beginInput(p,move,input,held);
    }
    private static void beginInput(ServerPlayer p,WeaponMove move,WeaponMove.Input input,boolean held){
        if(move==null)return;
        if(!move.accepts(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower()))return;
        if(move.airCombo()){
            var budget=AirComboControl.Series.start(AIR_HITS.get(p),p.tickCount,
                    com.codex.blacklight.movement.WingFlightSystem.flying(p),move==WeaponMove.AIR_AUTO1,!ACTIVE.containsKey(p));
            if(budget==null)return;
            AIR_HITS.put(p,budget);
        }
        boolean charge=held&&LocalWeaponMotion.find(move.id).flatMap(LocalWeaponMotion.Definition::charge).isPresent();
        float offset=!charge&&move.divingStrike()?LocalWeaponMotion.find(move.id).flatMap(LocalWeaponMotion.Definition::charge)
                .map(LocalWeaponMotion.Charge::releaseTime).orElse(0F):0F;
        start(p,move,charge,input,offset);
        var buttons=BUTTONS.get(p);
        if(charge&&(buttons==null||!buttons.held(input)))ACTIVE.get(p).released=true;
    }
    private static void start(ServerPlayer p,WeaponMove move,boolean charging,WeaponMove.Input input,float clipOffset){
        var selected=CombatTargeting.lockedEntity(p);
        boolean hull=ExplicitTarget.mechanical(selected);
        var mechanical=hull&&ExplicitTarget.visibleWithinRange(p,selected,lockedRange(p,move))?selected:null;
        var target=hull?null:acquireTarget(p,move);
        float requested=requestedYaw(p,move), heading=requested;
        boolean crossed = selected == null && passedQueuedTarget(p, ACTIVE.get(p), move, target);
        if(mechanical!=null){
            var delta=ExplicitTarget.point(p,mechanical).subtract(p.position());heading=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
        }
        if(target!=null) {
            var delta=CombatTargeting.aimPoint(p,p.position(),target).subtract(p.position());
            if(delta.horizontalDistanceSqr()>.001){
                float desired=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
                heading=selected==target||crossed?desired:ReticleAssist.correction(requested,desired);
            }
        }
        double clawSlideSpeed=0;
        if (charging && move==WeaponMove.CLAW_SPRINT && p.onGround()) {
            var movement=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE);
            var forward=Vec3.directionFromRotation(0,heading);
            double entry=Math.max(p.getDeltaMovement().dot(forward),movement.sprintDrive(p.tickCount).dot(forward));
            // P1 GroundSlide maximum 20 source units/s, using the existing .87 retarget scale.
            clawSlideSpeed=Math.min(.87,Math.max(0,entry));
        }
        double entrySlide=0;
        if(p.onGround()&&(LocalWeaponMotion.find(move.id).isPresent()||WeaponMotionProfile.forMove(move)!=null)){
            if(!charging&&clipOffset==0F&&!move.quake()&&!move.rush()&&move.form!=PowerForm.WHIPFIST){
                var forward=Vec3.directionFromRotation(0,heading);
                double entry=p.getDeltaMovement().dot(forward);
                if(entry>.08)entrySlide=Math.min(.38,entry*.52);
            }
            // An attack begins from its own step curve, without inherited sprint inertia.
            p.setDeltaMovement(0,p.getDeltaMovement().y,0);p.xxa=0;p.zza=0;p.hurtMarked=true;
        }
        Session s=new Session(p,move,clipOffset,heading);s.charging=charging;s.input=input;s.releaseDirection=CombatMotion.flightDirection(s.yaw,p.getXRot());
        var previous=ACTIVE.put(p,s);var chain=CHAINS.remove(p);
        if(previous!=null&&previous.form==s.form&&(previous.confirmed||previous.charging)){
            s.beat=previous.beat;s.confirmedAt=previous.confirmedAt;
        }else if(chain!=null&&chain.form==s.form&&chain.open(p.tickCount)){
            s.beat=chain.beat;s.confirmedAt=chain.confirmedAt;
        }
        com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).cancelLandingRecovery();
        if(CombatMotion.stationaryWhip(move)&&!p.onGround()){p.setDeltaMovement(Vec3.ZERO);p.hurtMarked=true;}
        s.clawSlideSpeed=clawSlideSpeed;
        s.entrySlideSpeed=entrySlide;
        s.sprintBlade=move==WeaponMove.BLADE_RUSH && p.isSprinting();
        s.target=target;s.mechanicalTarget=mechanical;
        s.locked=selected!=null;
        s.crossedTarget=crossed;
        s.airLink=!s.locked && target!=null && move.airCombo() && previous!=null
                && previous.move.nextAttack()==move && previous.target==target && previous.hit.contains(target.getUUID());
        s.assistYaw=requested;s.assistPitch=p.getXRot();
        rememberTargets(p,s);
        s.lastTargetPosition=target==null?null:target.position();
        s.traveling=s.locked&&CombatMotion.canApproach(move)&&!charging&&s.focus()!=null&&travelDistance(p,s.focus())>Math.max(AttackReach.reach(p,move)+1.65,CombatMotion.standOff(move)+1.1);
        if(s.traveling && AirDescent.owns(move) && (p.onGround() || AirDescent.inReach(s.aimPoint(p).subtract(p.position()))))
            s.traveling=false;
        if(s.traveling && move.aerial())
            com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"move.air_chase",p.getEyePosition(),.51F,1F);
        if(move.airCombo() && com.codex.blacklight.movement.WingFlightSystem.flying(p)){
            // Absorb old boost momentum before the first predicted travel tick.
            p.setDeltaMovement(AirComboControl.limit(p.getDeltaMovement(),.21));
            p.hurtMarked=true;
        }
        s.travelStarted=p.tickCount;s.travelBudget=CombatMotion.travelBudget(s.focus()==null?0:travelDistance(p,s.focus()),CombatMotion.speed(move,0));
        com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CLAW_COMBAT).begin(ClawCombatState.Action.TRANSFORM);
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,new WeaponVisual(move.ordinal(),p.level().getGameTime()-Math.round(clipOffset*20),s.yaw,charging,clipOffset,s.targetId(),s.traveling?CombatMotion.travelPose(move):-1));
        PlayerActions.get().playWeapon(p,move,charging,clipOffset);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p,new WeaponAnimationPayload(p.getId(),move.ordinal(),charging,clipOffset));
    }
    private static boolean directionalInput(ServerPlayer p,WeaponMove move){
        return CombatMotion.usesDirectionalInput(move)&&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).wallInput().moving();
    }
    private static double travelDistance(ServerPlayer player,Entity focus){
        if(!(focus instanceof LivingEntity target))return Math.sqrt(ExplicitTarget.distanceSquared(player,focus));
        return CombatTargeting.multipart(target)?Math.sqrt(CombatTargeting.distanceSquared(player.getEyePosition(),target)):player.distanceTo(target);
    }
    private static float requestedYaw(ServerPlayer p,WeaponMove move){
        var input=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).wallInput();
        return directionalInput(p,move)?CombatPursuit.inputYaw(com.codex.blacklight.movement.TraversalSteering.cameraYaw(p),input.forward(),input.sideways()):com.codex.blacklight.movement.TraversalSteering.cameraYaw(p);
    }
    private static boolean contactFlight(WeaponMove move) {
        return move == WeaponMove.CLAW_POUNCE || move.divingStrike();
    }
    private static double localRange(ServerPlayer p,WeaponMove move){
        double reach = AttackReach.reach(p,move) + 1.65;
        // A short, deliberately aimed launch needs room to close the gap.
        // Only a manual lock permits long-distance approach.
        return contactFlight(move) ? Math.max(reach, 12) : reach;
    }
    private static void queueTarget(ServerPlayer p, Session s, WeaponMove next) {
        s.queuedTarget = null;
        s.queuedFrom = p.position();
        s.queuedTarget = acquireTarget(p,next);
    }
    /** Only the next buffered strike may turn after the actor crossed its victim.
     * A rear spawn, a retreating target or new steering input cannot trigger it. */
    private static boolean passedQueuedTarget(ServerPlayer p, Session s, WeaponMove move, LivingEntity target) {
        if (s == null || target == null || s.queuedFrom == null || s.queuedTarget != target || s.locked
                || s.move.aerial() || move.aerial() || s.charging || !CombatTargeting.inReach(p,target,2.6)
                || ReticleAssist.revised(s.assistYaw,s.assistPitch,requestedYaw(p,move),p.getXRot())) return false;
        var forward = Vec3.directionFromRotation(0,s.assistYaw);
        return target.position().subtract(s.queuedFrom).dot(forward) > .1
                && target.position().subtract(p.position()).dot(forward) < -.1;
    }
    /** Locking a vehicle does not turn an ordinary strike into a cross-map pursuit.
     * Use the same reach when an attack starts and while it tracks a moving target. */
    private static double lockedRange(ServerPlayer p,WeaponMove move){
        if(CombatMotion.canApproach(move)||move.straightWhip())return CombatTargeting.viewRange(p);
        if(move==WeaponMove.MUSCLE_RUSH||move==WeaponMove.BLADE_RUSH){
            double advance=move==WeaponMove.MUSCLE_RUSH?12*.87:(p.isSprinting()?17.5:10)*.87;
            return AttackReach.reach(p,move)+advance;
        }
        return localRange(p,move);
    }
    private static LivingEntity acquireTarget(ServerPlayer p,WeaponMove move){
        var selection=CombatTargeting.lockedSelection(p);
        if(selection!=null){
            if(!(selection.target() instanceof LivingEntity locked))return null;
            return selection.visibleWithinRange(p,lockedRange(p,move))?locked:null;
        }
        double range=localRange(p,move);
        var active=ACTIVE.get(p);
        if(active!=null&&active.charging&&active.locked)return null;
        if(active!=null && !active.locked && move.airCombo() && active.move.nextAttack()==move
                && active.target!=null && active.hit.contains(active.target.getUUID())
                && keepsAirLink(p,active) && CombatTargeting.selectable(p,active.target)
                && CombatTargeting.visibleWithinRange(p,active.target,range))
            return active.target;
        var prior=active==null?null:active.charging?active.target:active.queuedTarget;
        var sight=ReticleAssist.melee(p,requestedYaw(p,move),range);
        var choice=sight.first(p,prior==null?-1:prior.getId(),v->CombatTargeting.selectable(p,v));
        if ((choice == null || !choice.match().direct()) && passedQueuedTarget(p,active,move,prior)
                && CombatTargeting.selectable(p,prior) && CombatTargeting.visibleWithinRange(p,prior,range))
            return prior;
        if (choice != null && contactFlight(move) && !choice.match().direct()
                && choice.match().depth() > AttackReach.reach(p,move) + 1.65) return null;
        // A lost buffered target does not authorize a soft snap to a different body.
        return choice==null||prior!=null&&choice.target()!=prior&&!choice.match().direct()?null:choice.target();
    }
    /** Both logical sides arrest the whip strike before travel applies gravity.
     * No persistent noGravity flag can leak into the next action/life. */
    @SubscribeEvent public static void beforeTravel(PlayerTickEvent event){
        if (!com.codex.blacklight.registry.ModAttachments.available(event.player)) { if (event.player instanceof net.minecraft.server.level.ServerPlayer removed) { cancel(removed); BUTTONS.remove(removed); AIR_HITS.remove(removed); } return; }
        if(event.phase != net.minecraftforge.event.TickEvent.Phase.START)return;
        holdWhip(event.player);
    }
    @SubscribeEvent public static void afterTravel(PlayerTickEvent event){
        if (!com.codex.blacklight.registry.ModAttachments.available(event.player)) { if (event.player instanceof net.minecraft.server.level.ServerPlayer removed) { cancel(removed); BUTTONS.remove(removed); AIR_HITS.remove(removed); } return; }
        if(event.phase != net.minecraftforge.event.TickEvent.Phase.END)return;
        holdWhip(event.player);
    }
    private static void holdWhip(Player player){
        // Removal can invalidate capabilities during Player.tick before END fires.
        if(!ModAttachments.available(player))return;
        var visual=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL);var move=visual.spec();
        if(!CombatMotion.stationaryWhip(move)||player.onGround()||!player.isAlive()
                ||player.isSpectator()||player.isPassenger()||player.getAbilities().flying
                ||player.isInWater()||player.isInLava()||player.isFallFlying())return;
        var state=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
        if(!state.isInfected()||!state.isPrototypeMode()||state.getActivePower()!=move.form)return;
        long elapsed=player.level().getGameTime()-visual.started();
        // Bounded MC adaptation: anticipation/charge/strike suspend; recovery falls.
        if(elapsed<0||elapsed>=(visual.charging()?60:move.end))return;
        player.setDeltaMovement(Vec3.ZERO);player.resetFallDistance();
    }
    @SubscribeEvent public static void tick(PlayerTickEvent event){
        if (!com.codex.blacklight.registry.ModAttachments.available(event.player)) { if (event.player instanceof net.minecraft.server.level.ServerPlayer removed) { cancel(removed); BUTTONS.remove(removed); AIR_HITS.remove(removed); } return; }
        if(event.phase != net.minecraftforge.event.TickEvent.Phase.END)return;
        if(!(event.player instanceof ServerPlayer p))return;
        if(com.codex.blacklight.disguise.DisguiseSystem.active(p)||com.codex.blacklight.city.HydraTransport.active(p)){cancel(p);cancelHeldInput(p);return;}
        BackspineCombat.tick(p);
        if(p.onGround())AIR_HITS.remove(p);
        var s=ACTIVE.get(p);
        if(s==null){
            var last=CHAINS.get(p);
            if(last!=null&&(!last.open(p.tickCount)||!p.isAlive()))clearCombo(p);
            return;
        }
        var state=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        if(!p.isAlive()||p.isSpectator()||!state.isPrototypeMode()||state.getActivePower()!=s.form||com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING)
                ||!WeaponMove.controls(s.form,p.getMainHandItem().isEmpty()&&p.getOffhandItem().isEmpty())){cancel(p);return;}
        if(CombatMotion.stationaryWhip(s.move)&&(p.isInWater()||p.isInLava()||p.isPassenger()||p.getAbilities().flying)){cancel(p);return;}
        if(s.hitstop>0&&tickHitstop(p,s))return;
        int t=p.tickCount-s.started;
        if(s.landed<0)s.peakY=Math.max(s.peakY,p.getY());
        // A lost assist should leave a swing in progress. Only a committed approach
        // needs to halt translation when the lock is cleared or the actor teleports.
        if(s.focus()!=null && ((s.locked && CombatTargeting.lockedEntity(p)!=s.focus())
                || s.target!=null && s.lastTargetPosition!=null
                        && s.target.position().distanceToSqr(s.lastTargetPosition)>64)){
            clearFocus(p,s);
        }
        if(s.target!=null){
            s.targetStep=s.lastTargetPosition==null?Vec3.ZERO:s.target.position().subtract(s.lastTargetPosition);
            s.lastTargetPosition=s.target.position();
        }
        if(s.traveling){
            tickTravel(p,s);
            if(ACTIVE.get(p)!=s)return;
            if(s.traveling || !AirDescent.owns(s.move)){
                s.previousFeet=p.position();s.previousYaw=s.yaw;rememberTargets(p,s);
                return;
            }
            t=p.tickCount-s.started;
        }
        steerPreparation(p,s,t);
        pursue(p,s,t);
        if(!s.charging&&s.entrySlideSpeed>.005){
            if(p.onGround()&&t>=0&&t<Math.min(s.move.start,4)){
                com.codex.blacklight.animation.NativeRootMotion.groundAdvance(p,s.direction,s.entrySlideSpeed,s.target);
                s.entrySlideSpeed*=.56;
            }else s.entrySlideSpeed=0;
        }
        if(s.move.airCombo() && !p.onGround()){
            tickAirCombo(p,s,t);
        }else if(s.move.aerial()&&!CombatMotion.stationaryWhip(s.move)&&s.move!=WeaponMove.CLAW_POUNCE
                &&!p.onGround()&&!s.move.landingAttack()&&t<s.move.end
                &&(s.charging||airTargetAvailable(p,s))
                &&!(CombatMotion.freeFlight(s.move)&&s.focus()==null&&!s.charging)){
            var v=p.getDeltaMovement();
            if(airTargetAvailable(p,s)&&!s.charging&&t<s.move.end&&s.hit.isEmpty()){
                var delta=s.aimPoint(p).subtract(p.position());double length=delta.horizontalDistance();
                double speed=Math.min(CombatMotion.speed(s.move,s.chargePower),Math.max(0,length-1.1)*.35);var horizontal=length>.001?delta.multiply(1,0,1).scale(speed/length):Vec3.ZERO;
                p.setDeltaMovement(horizontal.x,com.codex.blacklight.util.MathCompat.clamp(delta.y*.35,-.95,.7),horizontal.z);
            }else p.setDeltaMovement(v.x*.85,Math.max(v.y,-.04),v.z*.85);
            p.hurtMarked=true;
        }
        if(s.move.hammerComboSlam()){
            var visual=ModAttachments.getData(p,ModAttachments.WEAPON_VISUAL);
            com.codex.blacklight.animation.NativeRootMotion.hammerComboStep(p,visual,s.yaw);
        }
        if(s.charging){
            if (!p.onGround()) s.clawSlideSpeed=0;
            if (s.clawSlideSpeed>0) {
                com.codex.blacklight.animation.NativeRootMotion.groundAdvance(p,s.direction,s.clawSlideSpeed,s.target);
                s.clawSlideSpeed=Math.max(0,s.clawSlideSpeed-60*.87/400);
            }
            if(s.move.aerial()&&!s.move.landingAttack()&&p.onGround()){cancel(p);return;}
            if(AirDescent.owns(s.move)) {
                if (p.isInWater() || p.isInLava() || p.isPassenger()){cancel(p);return;}
                if (!p.onGround() && !s.released) {
                    Vec3 windup=AirDescent.gather(p.getDeltaMovement(),s.ballisticY,!s.gathering);
                    s.gathering=true;
                    s.ballisticY=windup.y;
                    p.setDeltaMovement(windup);
                    p.fallDistance=0;
                    p.hurtMarked=true;
                }
            } else if(s.move.aerial()&&s.move!=WeaponMove.AIR_AUTO4&&!CombatMotion.stationaryWhip(s.move)&&!p.onGround()){
                var velocity=p.getDeltaMovement();
                double cap=CombatMotion.brakeHorizontal(s.move);
                var horizontal=velocity.multiply(1,0,1).scale(.5);
                if(horizontal.length()>cap)horizontal=horizontal.normalize().scale(cap);
                double gravity=CombatMotion.brakeGravity(s.move,velocity.y>0);
                p.setDeltaMovement(horizontal.x,Math.max(velocity.y-gravity,-.02),horizontal.z);p.fallDistance=0;p.hurtMarked=true;
            }
            var buttons=BUTTONS.get(p);
            if(buttons==null||p.tickCount-buttons.updated()>25){cancel(p);return;}
            var definition=LocalWeaponMotion.find(s.move.id).orElseThrow();
            var charge=definition.charge().orElseThrow();
            int minimum=charge.minimumTicks()+(int)Math.ceil(definition.transitionSeconds()*20-.00001);
            boolean full=t>=minimum+charge.holdTicks();
            if(full&&!s.fullChargeSignaled){
                s.fullChargeSignaled=true;
                com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"skill.charge",p.getEyePosition(),.72F,1.05F);
                p.serverLevel().sendParticles(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.82F,.08F,.12F),1.1F),
                        p.getX(),p.getEyeY()-.35,p.getZ(),10,.35,.25,.35,.04);
                PacketDistributor.sendToPlayer(p,new PhysicalFeedbackPayload(PhysicalFeedbackPayload.Effect.CHARGE_SURGE,.82F));
            }
            boolean commitDive=s.gathering && s.target!=null && !s.released && !p.onGround()
                    && AirDescent.lastDiveWindow(s.move,s.aimPoint(p).subtract(p.position()),s.ballisticY);
            if(commitDive || AirDescent.release(s.move,s.released,p.onGround(),full,t,minimum)){
                var move=s.move;
                float releaseTime=charge.releaseTime();
                if(full&&charge.chargedMove().isPresent()){
                    String id=charge.chargedMove().orElseThrow();
                    move=Arrays.stream(WeaponMove.values()).filter(candidate->candidate.id.equals(id)).findFirst()
                            .orElseThrow(()->new IllegalStateException("Unknown charged move: "+id));
                }
                if(full&&p.onGround()&&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).wallInput().forward()<0&&hasLaunchTarget(p)){
                    var launcher=chargedLauncher(s.move);
                    if(launcher!=null){move=launcher;releaseTime=0;}
                }
                start(p,move,false,s.input,releaseTime);
                var released=ACTIVE.get(p);released.fullyCharged=full;released.peakY=Math.max(released.peakY,s.peakY);released.queued=s.queued;released.queuedHeld=s.queuedHeld;released.queuedTarget=s.queuedTarget;released.queuedFrom=s.queuedFrom;released.early=s.early;released.earlyHeld=s.earlyHeld;
                // Some source moves strengthen the same release clip instead of
                // selecting a second animation. Preserve their actual held charge.
                float heldFraction=(float)com.codex.blacklight.util.MathCompat.clamp((t-minimum)/(double)charge.holdTicks(),0,1);
                if(move==WeaponMove.AIR_KICK||move==WeaponMove.AIR_PAIN||move==WeaponMove.CLAW_POUNCE||move==WeaponMove.BLADE_DIVE||move==WeaponMove.HAMMER_DROP||move==WeaponMove.HAMMER_RAM||move==WeaponMove.BLADE_RUSH)
                    released.chargePower=heldFraction;
                released.heldCharge=heldFraction;
                released.sprintBlade=s.sprintBlade && move==WeaponMove.BLADE_RUSH;
                if (AirDescent.owns(move)) {
                    released.previousFeet=s.previousFeet;
                    released.previousYaw=s.previousYaw;
                    released.ballisticY=Math.min(0,s.ballisticY);
                    // Drive on this input tick, including the last sweep of a short jump.
                    if (released.traveling) tickTravel(p,released);
                    if (ACTIVE.get(p)==released && !released.traveling) tickCommitted(p,released,p.tickCount-released.started);
                }
            } else if (AirDescent.owns(s.move)) {
                s.previousFeet=p.position();
                s.previousYaw=s.yaw;
            }
            return;
        }
        tickCommitted(p,s,t);
    }
    private static void tickCommitted(ServerPlayer p,Session s,int t){
        if(CombatMotion.freeFlight(s.move)&&s.focus()==null&&!s.mobilityFinished&&t>=s.move.start){
            tickFreeFlight(p,s);return;
        }
        if(s.move==WeaponMove.BLADE_RUSH){
            var definition=LocalWeaponMotion.find(s.move.id).orElseThrow();
            double release=definition.charge().orElseThrow().releaseTime();
            double from=com.codex.blacklight.animation.NativeRootMotion.weaponClock(t-1,s.clipOffset,definition.transitionSeconds())-release;
            double to=com.codex.blacklight.animation.NativeRootMotion.weaponClock(t,s.clipOffset,definition.transitionSeconds())-release;
            double advance=s.sprintBlade?CombatMotion.sprintBladeStep(s.chargePower,from,to):CombatMotion.bladeRushStep(s.chargePower,from,to);
            com.codex.blacklight.animation.NativeRootMotion.bladeRush(p,s.direction,advance,s.target);
        }
        if(s.move==WeaponMove.CLAW_POUNCE){
            tickPounce(p,s,t);t=p.tickCount-s.started;
        }
        if(s.move.landingAttack()){
            var landing=LocalWeaponMotion.find(s.move.id).flatMap(LocalWeaponMotion.Definition::landing);
            float impact=landing.map(LocalWeaponMotion.Landing::impactTime).orElse(s.move.start/20f);
            int descent=LocalWeaponMotion.find(s.move.id).flatMap(LocalWeaponMotion.Definition::charge).map(c->Math.round(c.releaseTime()*20)+2).orElse(4);
            // The P1 finisher lifts the legs and pelvis while Motion_Root stays level.
            // On a floor, play that short hop once. Over a ledge, wait for actual landing.
            boolean posedHop=s.move.hammerComboSlam();
            boolean plunge=AirDescent.owns(s.move);
            if(plunge)descent=0;
            if(posedHop)descent=(int)Math.ceil(impact*20);
            if(s.landed<0){
                if(p.isInWater()||p.isInLava()||t>160){cancel(p);return;}
                p.fallDistance=0;
                boolean freeToss=s.move==WeaponMove.HAMMER_RAM&&s.focus()==null;
                if(freeToss&&!s.tookOff){
                    s.tookOff=true;s.mobilityStarted=p.tickCount;
                    var launch=CombatMotion.tossVelocity(s.chargePower,s.direction);s.ballisticY=launch.y;s.travelSpeed=launch.horizontalDistance();
                    p.setOnGround(false);p.setDeltaMovement(launch);p.hurtMarked=true;
                    s.previousFeet=p.position();return;
                }
                if(freeToss&&!p.onGround()){
                    strike(p,s,s.move.start);
                    if(!currentSession(p,s))return;
                    s.ballisticY-=CombatMotion.tossGravity();
                    if(p.horizontalCollision)s.travelSpeed=0;
                    p.setDeltaMovement(s.direction.scale(s.travelSpeed).add(0,s.ballisticY,0));p.hurtMarked=true;
                    s.previousFeet=p.position();return;
                }
                if(!freeToss&&s.move==WeaponMove.HAMMER_RAM&&!s.tookOff){
                    s.tookOff=true;p.setOnGround(false);p.setDeltaMovement(s.direction.scale(.65).add(0,.7,0));p.hurtMarked=true;
                }
                if(!posedHop&&t<descent&&!p.onGround()&&airTargetAvailable(p,s)){
                    var delta=s.aimPoint(p).subtract(p.position()).multiply(1,0,1);double distance=delta.length();
                    var horizontal=distance>.001?delta.scale(Math.min(.8,distance*.3)/distance):Vec3.ZERO;
                    // Native blade/hammer anticipation is longer than a five-block fall.
                    // Keep approaching in the air until the authored downward strike starts.
                    p.setDeltaMovement(horizontal.x,Math.max(p.getDeltaMovement().y,-.06),horizontal.z);p.hurtMarked=true;
                }
                // Check the path actually travelled since the last tick, including the last step onto a floor.
                if(plunge && p.getY()<s.previousFeet.y){
                    strike(p,s,s.move.start);
                    if(!currentSession(p,s) || s.hitstop>0)return;
                }
                if(plunge && !p.onGround()){
                    if(!s.diveStarted){
                        s.diveStarted=true;
                        com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"impact.descent",p.getEyePosition(),.65F,
                                s.move==WeaponMove.BLADE_DIVE?1.13F:.95F);
                    }
                    Vec3 target=s.hit.isEmpty()&&airTargetAvailable(p,s)?s.aimPoint(p).subtract(p.position()):null;
                    var drive=AirDescent.drive(s.move,s.direction,p.getXRot(),p.getDeltaMovement(),target,
                            s.ballisticY,p.getY()-safeFeet(p,s).y,s.travelSpeed,s.heldCharge,p.horizontalCollision);
                    s.ballisticY=drive.y;
                    s.travelSpeed=drive.horizontalDistance();
                    p.setDeltaMovement(drive);
                    p.hurtMarked=true;
                }else if(!posedHop&&t>=descent&&!p.onGround()){
                    double down=Math.min(1.6,.35+(t-descent)*CombatMotion.gravity(s.move));var horizontal=Vec3.ZERO;
                    if(airTargetAvailable(p,s)){
                        var delta=s.aimPoint(p).subtract(p.position());double distance=delta.horizontalDistance();
                        // Travel toward the selected landing point before committing to the
                        // steep dive, while gravity still brings an escaping pursuit down.
                        double speed=Math.min(CombatMotion.speed(s.move,s.chargePower),distance*.32);horizontal=distance>.001?delta.multiply(1,0,1).scale(speed/distance):Vec3.ZERO;
                        if(distance>1.25&&delta.y < -1.2)down=Math.min(down,Math.max(.12,(-delta.y)/Math.max(2,distance/.85+1)));
                    }
                    p.setDeltaMovement(horizontal.x,-down,horizontal.z);p.hurtMarked=true;
                }
                if(t>=descent&&p.onGround()){
                    if(plunge) {
                        com.codex.blacklight.BlacklightNeoMod.LOGGER.debug(
                                "Air contact move={} flight={} drop={} finalSpeed={} targets={}",
                                s.move.id,p.tickCount-s.created,s.peakY-p.getY(),-s.ballisticY,s.hit.size());
                    }
                    s.landed=p.tickCount;s.clipOffset=impact;s.started=p.tickCount-Math.round(impact*20);
                    if (plunge) {
                        s.soundedStroke=0;
                        if(!s.groundEffect)s.groundEffect=CombatImpactEffects.ground(p,s.move,s.direction,diveHeightScale(p,s));
                        if (!currentSession(p,s))return;
                    }
                    p.setDeltaMovement(0,plunge?AirDescent.settle(s.ballisticY):0,0);p.hurtMarked=true;
                    com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,new WeaponVisual(s.move.ordinal(),p.level().getGameTime()-Math.round(impact*20),s.yaw,false,impact,s.targetId()));
                    PlayerActions.get().playWeapon(p,s.move,false,impact);
                    PacketDistributor.sendToPlayersTrackingEntityAndSelf(p,new WeaponAnimationPayload(p.getId(),s.move.ordinal(),false,impact));
                }else{
                    s.previousFeet=p.position();s.previousYaw=s.yaw;
                    return;
                }
            }
            t=p.tickCount-s.started;
        }
        boolean physicalQuake=HammerQuakeContact.owns(s.move);
        if(s.move.hammerComboSlam()){
            if(!s.groundEffect&&s.landed>=0&&t>=s.move.start&&t<s.move.end){
                var definition=LocalWeaponMotion.find(s.move.id).orElseThrow();
                float seconds=com.codex.blacklight.animation.NativeRootMotion.weaponClock(t,s.clipOffset,definition.transitionSeconds());
                var ground=HammerQuakeContact.comboLanding(p,s.move,seconds,s.yaw);
                if(ground!=null){
                    s.hammerFloor=ground.getLocation();
                    s.groundEffect=CombatImpactEffects.ground(p,s.move,ground,diveHeightScale(p,s));
                }
            }
        }else if(!physicalQuake && !HullImpact.brace(s.move) && !s.groundEffect && s.move.groundImpactTick()>=0 && t>=s.move.groundImpactTick()){
            s.groundEffect=CombatImpactEffects.ground(p,s.move,s.direction,diveHeightScale(p,s));
        }
        com.codex.blacklight.animation.NativeRootMotion.weapon(p, s.move, t, s.clipOffset, s.yaw, s.heldCharge);
        if(physicalQuake&&!s.groundEffect&&t<s.move.end){
            var ground=HammerQuakeContact.sweep(p,s.move,t,s.clipOffset,safeFeet(p,s),s.previousYaw,s.yaw);
            if(ground!=null){
                s.hammerFloor=ground.getLocation();
                s.groundEffect=true;
                CombatImpactEffects.ground(p,s.move,ground,diveHeightScale(p,s));
                strike(p,s,t);
                com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Hammer ground contact move={} tick={} block={} surface={}",s.move.id,t,ground.getBlockPos(),ground.getLocation());
            }
        }
        if(s.move!=WeaponMove.BLADE_RUSH&&LocalWeaponMotion.find(s.move.id).isEmpty()&&WeaponMotionProfile.forMove(s.move)==null&&t>=s.move.start&&t<s.move.end&&(s.move.rush()||s.move.frenzy()))p.move(MoverType.SELF,s.direction.scale(s.move.rush()?.22:.07));
        if(!physicalQuake){
            int stroke=CombatImpactEffects.audibleStroke(s.move,t);
            if(stroke>s.soundedStroke){
                s.soundedStroke=stroke;
                CombatImpactEffects.swing(p,s.move,s.direction);
            }
        }
        int contact=physicalQuake?-1:s.move.contactIndex(t);
        if(contact>=0){
            if(s.contact!=contact){
                s.contact=contact;
                if(!AirDescent.owns(s.move)){s.hit.clear();s.attemptedHulls.clear();s.bossHits.nextSwing();}
                // Later authored swings can cut a receiver killed by the preceding
                // swing. Dead receivers no longer appear among damage candidates.
                // Give the new swing its own finite ribbon; never connect two arcs
                // through the inactive interval or repeat an old wound's history.
                s.pendingCuts.entrySet().removeIf(e->!e.getValue().lethal());
                s.impactEffect=false;
            }
            int cutWindow=s.move.cutIndex(t);
            if(s.cutWindow!=cutWindow){
                s.cutWindow=cutWindow;s.cutStroke=++nextCutStroke;
                for(var pending:s.pendingCuts.values()){pending.edges().clear();pending.blades().clear();}
            }
            if(s.move.groundSpike()){
                if(s.hit.isEmpty()){ClawCombatSystem.eruptGroundSpike(p,s.heldCharge);s.hit.add(p.getUUID());}
            }else {
                strike(p,s,t);
                if(currentSession(p,s)&&!s.impactEffect&&(s.move==WeaponMove.TENDRIL_BLACK_HOLE||s.move==WeaponMove.TENDRIL_AIR_WEB)&&t>=s.move.end-1){
                    s.impactEffect=true;
                    var eye=p.getEyePosition();var look=ReticleAssist.look(p);
                    var rayEnd=eye.add(look.scale(s.move.reach));
                    var blockHit=p.level().clip(new net.minecraft.world.level.ClipContext(eye,rayEnd,net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,p));
                    var center=blockHit.getType()==HitResult.Type.BLOCK?webImpact(blockHit,eye):eye.add(look.scale(Math.min(5.0,s.move.reach*.72)));
                    com.codex.blacklight.entity.TendrilWebEntity.createBlackHoleAt(p.serverLevel(),p,center);
                    if(blockHit.getType()==HitResult.Type.BLOCK){
                        ContactAudio.terrain(p,s.form,blockHit,look,1,.9,1,false);
                    }
                }
            }
        }else {
            // A visible sharp edge may reach a narrow receiver between authored
            // wrist-volume windows as well as on exit. Require actual mesh contact
            // in these gaps; the shared damage ledger still accepts that victim once.
            boolean sharpForm=s.move.form==com.codex.blacklight.power.PowerForm.CLAWS||s.move.form==com.codex.blacklight.power.PowerForm.BLADE||s.move.form==com.codex.blacklight.power.PowerForm.WHIPFIST;
            if(sharpForm&&!s.move.groundSpike()&&!s.move.quake()&&t>=s.move.start&&t<Math.min(s.move.duration,s.move.end+3))strike(p,s,t,true);
            else if(!s.pendingCuts.isEmpty()){
                var local=LocalWeaponMotion.find(s.move.id);double transition=local.map(LocalWeaponMotion.Definition::transitionSeconds).orElse(.05F);
                double correction=s.clipOffset-Math.round(s.clipOffset*20)/20.0;
                double from=Math.max(s.clipOffset,(t-1)/20.0-transition+correction),to=Math.max(s.clipOffset,t/20.0-transition+correction);
                var whip=local.flatMap(LocalWeaponMotion.Definition::whipCurve).orElse(null);
                var cutting=WeaponCutContact.sweep(p,s.move,from,to,safeFeet(p,s),s.previousYaw,s.yaw,whip);
                finishPendingCuts(p,s,cutting,whip==null?AttackReach.reach(p,s.move)+1:30*AttackReach.scale(p));
            }
        }
        if(!currentSession(p,s))return;
        // Resolve the receiver first. The last falling interval can end at the
        // exclusive end of the damage window, particularly on the fourth punch.
        if (HullImpact.brace(s.move) && !s.hammerOnPlate && !s.groundEffect
                && s.hit.isEmpty() && !s.surfaceSound.wall() && t>=s.move.start && t<=s.move.end) {
            var floor=HammerStroke.contact(p,s.move,t,s.clipOffset,safeFeet(p,s),s.previousYaw,s.yaw);
            if(floor!=null)s.groundEffect=CombatImpactEffects.ground(p,s.move,floor,diveHeightScale(p,s));
        }
        s.previousFeet=p.position();s.previousYaw=s.yaw;rememberTargets(p,s);
        // Let the contact frame and its hold finish before handing off the actor.
        if(s.hitstop>0)return;
        // The sweep and root used clip time. All hand-offs use the original input timeline.
        t=s.inputAge(p);
        if(s.carry>0&&t<=s.brakeAt)return;
        if(s.early!=null&&s.queued==null&&t>=s.move.comboBufferTick()){
            var followUp=s.move.followUp(s.early,s.form,!p.onGround(),p.isSprinting());
            if(followUp!=null){s.queued=s.early;s.queuedHeld=s.earlyHeld;queueTarget(p,s,followUp);}
            s.early=null;
        }
        boolean recovery=cancelableRecovery(p);
        if(recovery&&CombatCadence.ready(t,s.evadeAt,s.move.evadeRecoveryTick(),CombatCadence.EVADE_BUFFER)){
            s.evadeAt=-1;
            if(com.codex.blacklight.movement.PrototypeMovementSystem.recoverEvade(p,s.evadeAir,s.evadeYaw))return;
        }
        if(recovery&&p.onGround()&&CombatCadence.ready(t,s.jumpAt,s.move.evadeRecoveryTick(),CombatCadence.jumpBuffer(s.move,s.queued!=null))){
            jumpOut(p,s);return;
        }
        // Promote buffered combos before passive movement can end the session.
        var travelInput=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).wallInput();
        if(s.landed>=0 && AirDescent.owns(s.move) && t>=s.move.end+3 && s.queued==null && s.early==null) {
            boolean lostSupport=!p.onGround() && p.getDeltaMovement().y<-.25;
            boolean step=s.plateHit && p.onGround() && t>=AirDescent.followThrough(s.move)
                    && (travelInput.forward()!=0 || travelInput.sideways()!=0);
            if(lostSupport || step){finishMove(p,s,t,finishTick(p,s));return;}
        }
        if(recovery&&s.queued==null&&s.early==null&&(!s.move.aerial()||s.move.airCombo())
                &&(travelInput.forward()!=0||travelInput.sideways()!=0)){
            if(s.move.airCombo() && s.move.nextAttack()!=null){
                if(t<linkTick(p,s))return;
                finishMove(p,s,t,finishTick(p,s));return;
            }
            if(s.move.aerial()||!s.move.basicCombo()){cancel(p);return;}
            // Walking releases the animation, not the link. Keep the input buffer
            // until a fresh press on the next tick cannot skip the link gate.
            if((s.move.nextAttack()!=null||s.move.nextSpecial()!=null)&&t+1<linkTick(p,s))return;
            finishMove(p,s,t,finishTick(p,s));return;
        }
        if(s.queued!=null&&t>=linkTick(p,s)&&canRequest(p)){
            // Replace the session directly and blend from the current follow-through pose.
            // No idle animation or empty visual packet may interrupt this transition.
            var next=s.move.followUp(s.queued,s.form,!p.onGround(),p.isSprinting());
            var queued=s.queued;s.queued=null;var keys=BUTTONS.get(p);
            if(next!=null)beginInput(p,next,queued,s.queuedHeld&&keys!=null&&keys.held(queued));
        }else{
            int end=finishTick(p,s);
            if(t>=end)finishMove(p,s,t,end);
        }
    }
    private static int linkTick(ServerPlayer p,Session s){
        if(s.landed>=0 && s.plateHit && p.onGround() && AirDescent.owns(s.move))
            return AirDescent.followThrough(s.move);
        return com.codex.blacklight.power.PlayerInheritance.response(p,s.move.end,Math.max(s.move.end,s.move.comboLinkTick()));
    }
    private static int finishTick(ServerPlayer p,Session s){
        return s.move.basicCombo()&&!s.move.aerial()
                ?com.codex.blacklight.power.PlayerInheritance.response(p,s.move.end+2,s.move.duration):s.move.duration;
    }
    private static void finishMove(ServerPlayer p,Session s,int age,int end){
        if(s.move.basicCombo()){
            // Age uses the hitstop-adjusted action clock. Count grace from the
            // same natural finish even if movement reclaimed the player early.
            int expiresAt=p.tickCount+Math.max(0,end-age)+COMBO_GRACE_TICKS;
            CHAINS.put(p,new Chain(expiresAt,s.move,s.form,s.target,s.confirmed?s.beat:0,s.confirmedAt));
        }
        finish(p);
    }
    private static boolean finishingDashStep(Session s,int tick){
        if(!s.sprintBlade && s.move!=WeaponMove.MUSCLE_RUSH)return false;
        var definition=LocalWeaponMotion.find(s.move.id).orElseThrow();
        float release=definition.charge().orElseThrow().releaseTime();
        float time=com.codex.blacklight.animation.NativeRootMotion.weaponClock(tick,s.clipOffset,definition.transitionSeconds())-release;
        return time < (s.sprintBlade ? 29F/30 : CombatMotion.GroundStep.MUSCLE_RUSH.end);
    }
    private static void rememberTargets(ServerPlayer p,Session s){
        s.previousTargets.clear();
        for(var v:CombatTargeting.candidates(p,p.getBoundingBox().inflate(AttackReach.reach(p,s.move)+3),v->v!=p))
            if(v!=p)s.previousTargets.put(v.getUUID(),CombatTargeting.hitboxes(v));
    }
    private static boolean preparing(Session s,int tick){
        if(s.charging)return true;
        var local=LocalWeaponMotion.find(s.move.id);
        double release=local.flatMap(LocalWeaponMotion.Definition::charge).map(c->(double)c.releaseTime())
                .orElse(s.move.start/20.0);
        double transition=local.map(d->(double)d.transitionSeconds()).orElse(0D);
        return tick/20.0<release+transition-.0001;
    }
    /** Actor side of hitstop: the clip holds its contact frame, root motion and contact clocks stop. */
    private static volatile boolean actorHitstop=true;
    /** Tick-exact GameTests that predate hitstop disable the actor freeze; hitstop has its own test. */
    public static boolean actorHitstop(boolean enabled){boolean old=actorHitstop;actorHitstop=enabled;return old;}
    private static void plantFeet(ServerPlayer p,boolean held){
        var v=p.getDeltaMovement();
        p.setDeltaMovement(0,p.onGround()?v.y:0,0);
        if(held)p.fallDistance=0;
        p.hurtMarked=true;
    }
    private static void beginHitstop(ServerPlayer p,Session s,int budget,boolean pvp){
        if((AirDescent.owns(s.move) && (s.landed<0 || !p.onGround())) || (s.move==WeaponMove.AIR_AUTO4 && !p.onGround()))return;
        if(!actorHitstop||budget<=0||s.hitstop>0||s.traveling||s.charging||s.mobilityStarted>=0)return;
        var old=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WEAPON_VISUAL);if(old.spec()!=s.move||old.attackPose()>=0)return;
        var sample=com.codex.blacklight.animation.WeaponMotionClock.sample(old,p.level().getGameTime());if(sample==null)return;
        int ticks=CombatCadence.brake(s.move,budget,s.fullyCharged,pvp);
        s.brakeAt=p.tickCount-s.started;
        s.carry=budget-ticks;
        if(ticks==0)return;
        // A hull can dip under the player or move away during the pose
        // catch. Do not send a zero-motion packet into that fall.
        s.airborneBrake=AirDescent.owns(s.move) || s.move==WeaponMove.AIR_AUTO4 || !pvp&&!p.onGround();
        s.hitstop=ticks;s.hitstopHeld=0;s.hitstopStarted=old.started();
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,new WeaponVisual(old.move(),old.started(),old.yaw(),false,old.clipOffset(),old.targetId(),old.travelPose(),sample.seconds()));
        if(!s.airborneBrake)plantFeet(p,false);
    }
    private static boolean tickHitstop(ServerPlayer p,Session s){
        s.hitstop--;s.hitstopHeld++;s.started++;
        if(!s.airborneBrake)plantFeet(p,true);
        if(s.hitstop>0)return true;
        var old=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WEAPON_VISUAL);
        if(old.spec()==s.move){
            com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,new WeaponVisual(old.move(),s.hitstopStarted+s.hitstopHeld,old.yaw(),false,old.clipOffset(),old.targetId(),old.travelPose(),-1));
        }
        s.previousFeet=p.position();
        return true;
    }
    private static void syncHeading(ServerPlayer p,Session s,float yaw){
        s.yaw=yaw;s.direction=Vec3.directionFromRotation(0,yaw);p.yBodyRot=yaw;
        var old=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WEAPON_VISUAL);
        if(Math.abs(net.minecraft.util.Mth.degreesDifference(old.yaw(),yaw))<1.5F&&old.targetId()==s.targetId())return;
        com.codex.blacklight.registry.ModAttachments.setData(p, ModAttachments.WEAPON_VISUAL,new WeaponVisual(old.move(),old.started(),yaw,old.charging(),old.clipOffset(),
                s.targetId(),old.travelPose(),old.attackPose()));
    }
    private static void clearFocus(ServerPlayer p,Session s){
        s.mechanicalTarget=null;s.target=null;s.targetStep=Vec3.ZERO;s.lastTargetPosition=null;
        syncHeading(p,s,s.yaw);
    }
    private static boolean keepsAirLink(ServerPlayer p,Session s){
        if(s.target==null || s.target.isRemoved() || !s.target.isAlive() || CombatTargeting.multipart(s.target)
                || Math.abs(p.getXRot()-s.assistPitch)>20)return false;
        float yaw=requestedYaw(p,s.move);
        return Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw-s.assistYaw))<15
                && AirComboControl.linked(s.target.position().subtract(p.position()),Vec3.directionFromRotation(0,yaw));
    }
    private static void steerPreparation(ServerPlayer p,Session s,int tick){
        // pursue() immediately below the caller resolves hull visibility and turns once.
        if(s.mechanicalTarget!=null)return;
        if(s.move.airCombo() && s.target!=null && !s.locked
                && (s.airLink || s.hit.contains(s.target.getUUID())) && keepsAirLink(p,s))return;
        boolean preparing=preparing(s,tick);
        float requested=requestedYaw(p,s.move);
        if(!s.locked && (preparing || s.move.aerial())){
            // Only rescan after new steering input, never every tick of a held key.
            boolean revised=ReticleAssist.revised(s.assistYaw,s.assistPitch,requested,p.getXRot());
            if (!revised && (s.crossedTarget || !s.charging && contactFlight(s.move))) return;
            if (revised) s.crossedTarget = false;
            if(revised && preparing && !s.move.aerial() && CombatTargeting.lockedEntity(p)==null){
                s.assistYaw=requested;s.assistPitch=p.getXRot();
                var target=acquireTarget(p,s.move);
                if(target!=s.target){
                    s.target=target;s.targetStep=Vec3.ZERO;s.lastTargetPosition=target==null?null:target.position();
                    syncHeading(p,s,s.yaw);
                }
            }else if(s.target!=null && ReticleAssist.melee(p,requested,localRange(p,s.move)).match(s.target,true)==null){
                clearFocus(p,s);
            }
        }
        if(s.move.aerial()||!preparing||!CombatMotion.usesDirectionalInput(s.move))return;
        if(s.target==null){
            float next=CombatPursuit.turnToward(s.yaw,requestedYaw(p,s.move),(float)CombatMotion.turn(s.move,true));
            if(Math.abs(net.minecraft.util.Mth.wrapDegrees(next-s.yaw))>.01)syncHeading(p,s,next);
        }
    }
    private static void tickAirCombo(ServerPlayer p,Session s,int tick){
        // pursue() already validated sight and facing. Apply one bounded velocity, never
        // a direct move followed by a second lunge during the same server tick.
        boolean flight=com.codex.blacklight.movement.WingFlightSystem.flying(p);
        boolean tracking=s.focus()!=null && tick<s.move.end && s.hit.isEmpty() && !s.confirmed;
        Vec3 next;
        // A buffered follow-up can track the vertical displacement of this exact
        // contact during recovery. Horizontal pursuit ends on the first impact.
        boolean lift=!tracking && s.target!=null && s.move.nextAttack()!=null
                && (s.queued==WeaponMove.Input.ATTACK || s.early==WeaponMove.Input.ATTACK)
                && s.hit.contains(s.target.getUUID()) && keepsAirLink(p,s) && airTargetAvailable(p,s);
        if(tracking||lift){
            if(!flight && s.move==WeaponMove.AIR_AUTO4 && s.pursuitTravel>=AirComboControl.MAX_STEP)return;
            Vec3 delta=s.aimPoint(p).subtract(p.position());
            if(lift)delta=new Vec3(0,delta.y,0);
            // A selected vehicle mount or a multipart organ is a point on its skin.
            if(s.mechanicalTarget!=null || s.target!=null&&CombatTargeting.multipart(s.target))
                delta=delta.add(0,-p.getBbHeight()*.54,0);
            next=AirComboControl.advance(delta,s.direction,s.pursuitTravel,
                    CombatMotion.speed(s.move,s.chargePower),s.move.start-tick);
            if (!flight && s.mechanicalTarget!=null && delta.horizontalDistanceSqr()<=3.3*3.3)
                next=AirComboControl.plateStep(next,s.move.start-tick,s.move==WeaponMove.AIR_AUTO4,
                        s.charging,AirComboControl.MAX_STEP-s.pursuitTravel);
            s.pursuitTravel+=next.length();
            if(lift && !(s.target instanceof Player)){
                var coast=AirComboControl.coast(p.getDeltaMovement(),s.target.position().subtract(p.position()),false);
                next=new Vec3(coast.x,next.y,coast.z);
            }
        }else{
            boolean rebound=!flight && s.plateHit && s.move.nextAttack()!=null;
            if(!flight && (!s.confirmed || tick>s.move.end+(rebound?4:2)))return;
            if(!flight && s.move==WeaponMove.AIR_AUTO4){
                // One downward follow-through, then vanilla gravity. Never re-apply a hover brake.
                if (!s.diveStarted) {
                    s.diveStarted=true;
                    Vec3 v=p.getDeltaMovement();
                    p.setDeltaMovement(v.x*.72,Math.min(v.y,-.29),v.z*.72);
                    p.hurtMarked=true;
                }
                return;
            }
            if(flight && s.focus()==null)return; // The shared wing brake owns an empty swing.
            if(s.confirmed && s.focus()!=null && !(s.focus() instanceof Player))
                next=AirComboControl.coast(p.getDeltaMovement(),s.focus().position().subtract(p.position()),s.move==WeaponMove.AIR_AUTO4);
            else next=AirComboControl.release(p.getDeltaMovement(),flight,s.move==WeaponMove.AIR_AUTO4);
            if(rebound)next=AirComboControl.afterPlate(next);
        }
        p.setDeltaMovement(next);
        if(flight)p.resetFallDistance();
        p.hurtMarked=true;
    }
    private static void pursue(ServerPlayer p,Session s,int tick){
        if(s.focus()==null||tick>=s.move.end&&!s.move.landingAttack())return;
        if(!airTargetAvailable(p,s)){
            clearFocus(p,s);
            return;
        }
        boolean windup=preparing(s,tick);
        if(!windup&&!s.move.aerial()){
            var local=LocalWeaponMotion.find(s.move.id);
            double release=local.flatMap(LocalWeaponMotion.Definition::charge).map(c->(double)c.releaseTime()).orElse(0D);
            double transition=local.map(d->(double)d.transitionSeconds()).orElse(0D);
            if(!CombatMotion.releaseCanTurn(s.move,tick/20.0-release-transition))return;
        }
        boolean whip=s.move.form==com.codex.blacklight.power.PowerForm.WHIPFIST;
        if(!windup&&!s.move.landingAttack()&&(s.move.arc>=180||!s.hit.isEmpty()))return;
        var aim=s.mechanicalTarget!=null?ExplicitTarget.point(p,s.mechanicalTarget):CombatTargeting.multipart(s.target)?CombatTargeting.aimPoint(p,p.getBoundingBox().getCenter(),s.target):s.target.getBoundingBox().getCenter();
        var delta=aim.subtract(p.getBoundingBox().getCenter());
        double distance=delta.horizontalDistance();if(distance<.25)return;
        // Ordinary ground auto-assist cannot reverse a committed attack when
        // its victim escapes behind. Explicit locks and aerial pursuit keep steering.
        if(!s.locked&&!s.move.aerial()&&delta.multiply(1,0,1).dot(s.direction)<0){
            s.target=null;syncHeading(p,s,s.yaw);return;
        }
        float desired=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
        boolean aerialPursuit=s.locked&&s.move.aerial()||s.move==WeaponMove.CLAW_POUNCE;
        if(windup&&!s.charging&&!s.move.aerial()&&!s.move.rush()&&!s.move.quake()&&!whip
                &&s.target!=null&&!(s.target instanceof Player)&&!CombatTargeting.multipart(s.target)
                &&s.hit.isEmpty()&&delta.dot(s.direction)>0)
            desired+=CombatCadence.closeLead(delta,s.targetStep,s.move.start-tick);
        if(!s.locked&&!s.crossedTarget)desired=ReticleAssist.correction(windup?requestedYaw(p,s.move):s.assistYaw,desired);
        float next=CombatPursuit.turnToward(s.yaw,desired,(float)CombatMotion.turn(s.move,windup));
        if(Math.abs(next-s.yaw)>.01){
            syncHeading(p,s,next);
        }
        if(s.move.airCombo()||s.charging||whip||s.move.landingAttack()||aerialPursuit||s.move.quake()||s.move.rush()||s.pursuitTravel>=1.65||delta.multiply(1,0,1).normalize().dot(s.direction)<.8)return;
        double standOff=Math.max(.9,AttackReach.reach(p,s.move)*.62);
        var bounds=s.move.contactBounds(Math.max(tick,s.move.start));
        if(bounds!=null)standOff=com.codex.blacklight.util.MathCompat.clamp(bounds.maxForward()*.72,.9,standOff);
        double step=Math.min(Math.min(windup?.24:.14,Math.max(0,distance-standOff)),1.65-s.pursuitTravel);
        double dy=s.move.aerial()&&!p.onGround()?com.codex.blacklight.util.MathCompat.clamp(delta.y*.15,-.12,.12):0;
        if (step == 0 && dy == 0) return;
        var before=p.position();
        boolean grounded = p.onGround() && dy == 0;
        p.move(MoverType.SELF,s.direction.scale(step).add(0,dy,0));
        // Horizontal pursuit can clear onGround before a buffered combo chooses
        // its route. Restore it only over actual support, never beyond a ledge.
        if (grounded && !p.onGround() && p.level().getBlockCollisions(p,
                p.getBoundingBox().move(0, -.01, 0)).iterator().hasNext()) p.setOnGround(true);
        s.pursuitTravel+=p.position().subtract(before).length();if(!p.position().equals(before))p.hurtMarked=true;
    }
    private static WeaponMove chargedLauncher(WeaponMove move){
        return switch(move.uncharged()){
            case MUSCLE_CROSS,MUSCLE_COMBO_C,MUSCLE_SUPERMAN,COMBO_AXE_HANDLE,COMBO_BACKHAND,COMBO_MACH -> WeaponMove.MUSCLE_UPPERCUT;
            case COMBO_KICK1,COMBO_KICK2,COMBO_KNEE,COMBO_SPIN,COMBO_AXE,COMBO_SPIN_LEFT -> WeaponMove.COMBO_FLOAT;
            default -> null;
        };
    }
    private static boolean hasLaunchTarget(ServerPlayer p){
        var lock=CombatTargeting.lockedSelection(p);
        if(lock!=null)return lock.target() instanceof LivingEntity && lock.visibleWithinRange(p,3);
        var sight=ReticleAssist.melee(p,com.codex.blacklight.movement.TraversalSteering.cameraYaw(p),3);
        return sight.first(p,-1,v->CombatTargeting.selectable(p,v))!=null;
    }
    public static Vec3 strikeDirection(WeaponMove move,float yaw,double tick){
        double progress=move.contactProgress(tick);
        double sweep=move.form==com.codex.blacklight.power.PowerForm.WHIPFIST?(progress-.5)*move.arc:0;
        if(move.frenzy())sweep=(progress-.5)*move.arc*(((int)(tick-move.start)/10)%2==0?1:-1);
        return Vec3.directionFromRotation(0,(float)(yaw+sweep));
    }
    private static void strike(ServerPlayer p,Session s,int tick){
        strike(p,s,tick,false);
    }
    private static void strike(ServerPlayer p,Session s,int tick,boolean preciseOnly){
        boolean diving=AirDescent.owns(s.move) && s.landed<0;
        if(!preciseOnly)s.surfaceSound.begin(s.move.cutIndex(tick));
        if(!preciseOnly && !diving && !HullImpact.brace(s.move))CombatEnvironmentEffects.contact(p,s.move,tick,s.yaw,s.clipOffset,s.terrainContacts,s.surfaceSound);
        if(!currentSession(p,s))return;
        boolean bodyFlight=diving || s.mobilityStarted>=0&&!p.onGround()&&(CombatMotion.freeFlight(s.move)||s.move==WeaponMove.HAMMER_RAM);
        // Movement packets can briefly clear onGround after the finisher's fist hits a block.
        boolean groundContact=s.move.hammerComboSlam()?s.groundEffect:p.onGround();
        if(s.move.quake()&&!groundContact&&!bodyFlight)return;
        var direction=strikeDirection(s.move,s.yaw,tick);
        double arc=s.move.frenzy()?s.move.arc/2+18:s.move.form==com.codex.blacklight.power.PowerForm.WHIPFIST?s.move.arc/Math.max(1,s.move.end-s.move.start-1)+18:s.move.arc;
        var local=LocalWeaponMotion.find(s.move.id);
        WhipCurve whip=local.flatMap(LocalWeaponMotion.Definition::whipCurve).orElse(null);
        double transition=local.map(LocalWeaponMotion.Definition::transitionSeconds).orElse(.05f);
        double seekCorrection=s.clipOffset-Math.round(s.clipOffset*20)/20.0;
        double fromTime=Math.max(s.clipOffset,(tick-1)/20.0-transition+seekCorrection),toTime=Math.max(s.clipOffset,tick/20.0-transition+seekCorrection);
        var bounds=s.move.quake()?null:AttackReach.bounds(p,s.move,tick);
        double moveReach=AttackReach.reach(p,s.move);
        double reach=bounds==null?moveReach:Math.max(moveReach,Math.max(Math.abs(bounds.minForward()),Math.abs(bounds.maxForward()))+Math.max(Math.abs(bounds.minRight()),Math.abs(bounds.maxRight())));
        var previousFeet=safeFeet(p,s);
        var search=whip==null?p.getBoundingBox().minmax(p.getBoundingBox().move(previousFeet.subtract(p.position()))).inflate(reach+1.5,3,reach+1.5)
                :WhipCurveContact.sweptBounds(whip,fromTime,toTime,previousFeet,p.position(),s.yaw,p)
                        .minmax(WhipCurveContact.sweptBounds(whip,fromTime,toTime,previousFeet,p.position(),s.previousYaw,p)).inflate(1.5);
        var cutting=WeaponCutContact.sweep(p,s.move,fromTime,toTime,previousFeet,s.previousYaw,s.yaw,whip);
        var candidates=diving&&s.move==WeaponMove.AIR_GROUND_POUND?List.<LivingEntity>of():CombatTargeting.candidates(p,cutting.bounds(search),v->ExplicitTarget.exposed(v)&&CombatTargeting.damageable(p,v));
        // Multipart pick entities all resolve to one damage receiver per weapon window.
        var hullSearch=cutting.bounds(search);
        float meleePitch=0;
        if(bounds!=null&&!bodyFlight&&s.mechanicalTarget!=null){
            meleePitch=WhipCurveContact.aimPitch(p);
            if(meleePitch!=0)hullSearch=hullSearch.inflate(0,moveReach,0);
        }
        for(var spear:p.level().getEntitiesOfClass(com.codex.blacklight.entity.EvolvedQuill.class,
                hullSearch.inflate(2.3),com.codex.blacklight.entity.EvolvedQuill::lodgedSpear)){
            var shaft=spear.shaft();
            Vec3 contact=cutting.hullContact(p,List.of(shaft),whip==null?0:whip.collisionRadius());
            if(contact==null && !preciseOnly && bounds!=null && !cutting.sharp()
                    && meleeContact(p,s,shaft.bounds,shaft.bounds,bounds))contact=shaft.nearest(p.getEyePosition());
            if(contact!=null && CombatTargeting.clearRay(p,p.getEyePosition(),contact))
                spear.hurt(p.damageSources().playerAttack(p),s.move.damageFor(s.form));
        }
        for(Entity hull:ExplicitTarget.hullsIn(p,hullSearch)){
            if(!currentSession(p,s))return;
            if(s.hit.contains(hull.getUUID())||s.attemptedHulls.contains(hull.getUUID())||s.hit.size()>=(s.move.quake()?48:8))continue;
            var skin=ExplicitTarget.hullBoxes(hull);
            Vec3 point=cutting.hullContact(p,skin,whip==null?0:whip.collisionRadius());
            if(point==null && diving && p.onGround() && !preciseOnly &&
                    (hull instanceof com.codex.blacklight.entity.MilitaryVehicle || hull instanceof com.codex.blacklight.entity.BlackwatchHelicopter)){
                Vec3 support=HullImpact.footing(skin,p.position(),p.getBbWidth()*.5);
                if(support!=null && CombatTargeting.clearRay(p,p.getEyePosition(),support))point=support;
            }
            if(point==null&&!preciseOnly&&whip==null){
                if(bounds!=null||bodyFlight){
                    for(int sample=0;sample<=10&&point==null;sample++){
                        float t=sample/10F;
                        var feet=previousFeet.lerp(p.position(),t);
                        var forward=Vec3.directionFromRotation(0,net.minecraft.util.Mth.rotLerp(t,s.previousYaw,s.yaw));
                        var right=new Vec3(-forward.z,0,forward.x);
                        var up=new Vec3(0,1,0);
                        var origin=feet;
                        if(meleePitch!=0){
                            double radians=Math.toRadians(meleePitch);
                            up=forward.scale(Math.sin(radians)).add(0,Math.cos(radians),0);
                            forward=forward.scale(Math.cos(radians)).add(0,-Math.sin(radians),0);
                            double shoulder=WhipCurveContact.shoulder(p);
                            origin=feet.add(0,shoulder,0).subtract(up.scale(shoulder));
                        }
                        var center=bodyFlight?feet.add(0,p.getBbHeight()/2,0):origin
                                .add(right.scale((bounds.minRight()+bounds.maxRight())/2))
                                .add(up.scale((bounds.minUp()+bounds.maxUp())/2))
                                .add(forward.scale((bounds.minForward()+bounds.maxForward())/2));
                        var half=bodyFlight?new Vec3(p.getBbWidth()/2,p.getBbHeight()/2,p.getBbWidth()/2):
                                new Vec3((bounds.maxRight()-bounds.minRight())/2,(bounds.maxUp()-bounds.minUp())/2+.15,
                                        (bounds.maxForward()-bounds.minForward())/2);
                        var strike=HydraContact.oriented(center,half,right,up,forward);
                        for(var box:skin)if(box.touches(strike)){
                            var contact=box.contact(strike);
                            if(CombatTargeting.clearRay(p,p.getEyePosition(),contact)){point=contact;break;}
                        }
                    }
                }else{
                    var nearest=ExplicitTarget.point(p,hull);
                    if(p.getEyePosition().distanceTo(nearest)<=moveReach&&CombatTargeting.clearRay(p,p.getEyePosition(),nearest))point=nearest;
                }
            }
            if(point==null||point.distanceToSqr(p.getEyePosition())>Math.pow(whip==null?moveReach+1:30*AttackReach.scale(p),2)
                    ||!com.codex.blacklight.military.vehicle.VehicleDamageBridge.loaded(p.serverLevel(),p.getEyePosition(),point))continue;
            hitHull(p, s, hull, skin, point, cutting.plateTravel(point));
            if(!currentSession(p,s))return;
        }
        if (!preciseOnly && !diving && !s.hammerOnPlate && HullImpact.brace(s.move)) {
            CombatEnvironmentEffects.contact(p,s.move,tick,s.yaw,s.clipOffset,s.terrainContacts,s.surfaceSound);
            if (!currentSession(p,s)) return;
        }
        if (!s.pendingCuts.isEmpty()) {
            // The authored hit can arrive before a visible edge. Continue its precise contact
            // in this active interval, including a receiver killed by this same accepted hit.
            finishPendingCuts(p, s, cutting, whip == null ? moveReach + 1.0 : 30.0 * AttackReach.scale(p));
        }
        if (!candidates.isEmpty()) {
            candidates.sort(Comparator.comparingInt((LivingEntity v)->v==s.target?0:1).thenComparingDouble(v->CombatTargeting.distanceSquared(p.getEyePosition(),v)));
        for(var v:candidates){
            if(!currentSession(p,s))return;
            if(s.hit.size()>=(s.move.quake()?48:8)&&!s.hit.contains(v.getUUID()))continue;
            int pulse=s.move.sweeperPulse(tick);
            boolean close=pulse>=0&&CombatTargeting.inReach(p,v,1.8)&&CombatTargeting.visible(p,v);
            if(close?s.closeSweepHits.getOrDefault(v.getUUID(),-1)==pulse:s.hit.contains(v.getUUID()))continue;
            // Previous-tick sweeps never authorize a hit after the actor has escaped
            // the victim's actual current reach (teleports, dash or stale movement).
            double contactReach=whip==null?moveReach+1.0:30.0*AttackReach.scale(p);
            if(v instanceof com.codex.blacklight.entity.EncounterMob spider && spider.spider.live()){
                // A retained mouth lock must not discard real weapon contact with a nearer leg.
                if(CombatTargeting.distanceSquared(p.getEyePosition(),v)>contactReach*contactReach)continue;
            }else if(!CombatTargeting.inReach(p,v,contactReach))continue;
            var body=AnimatedHurtBody.of(v);
            boolean meshStrike=cutting.sharp() && !bodyFlight && (body!=null || RagdollImpact.supportedBody(v)&&!CombatTargeting.multipart(v)
                    &&(s.move.form==PowerForm.CLAWS || s.move.form==PowerForm.BLADE));
            boolean lightLash=whip!=null && s.move.lightLash() && body==null && !CombatTargeting.multipart(v);
            boolean missedVolume=body==null&&!lightLash&&!meshStrike&&!preciseOnly&&!close
                    && !contact(p,s,v,bounds,whip,fromTime,toTime,bodyFlight,moveReach,direction,arc);
            // During a dive the blade can reach the locked body before the player's capsule.
            if(missedVolume && !(diving && s.move==WeaponMove.BLADE_DIVE && v==s.target && CombatTargeting.visible(p,v)))continue;
            var boxes=CombatTargeting.hitboxes(v);
            if(boxes.isEmpty())continue;
            Vec3 oldVictim=v.position().add(previousBox(s,v,boxes,0).getCenter().subtract(boxes.get(0).getCenter()));
            var cut=cutting.trace(p,v,oldVictim);
            if(missedVolume && cut.contacts().isEmpty())continue;
            if(lightLash && (cut.contacts().isEmpty() || s.move==WeaponMove.WHIP_LASH)){
                var cable=cutting.lashStroke(p,v,oldVictim,whip.collisionRadius());
                if(!cable.contacts().isEmpty())cut=cable;
            }
            if(lightLash&&cut.contacts().isEmpty())continue;
            cut=cut.stroke(s.cutStroke);
            if(preciseOnly&&cut.contacts().isEmpty())continue;
            var impact=cut;
            if(!bodyFlight&&cutting.sharp()&&(s.move.form==PowerForm.CLAWS||s.move.form==PowerForm.BLADE)
                    &&(body!=null||RagdollImpact.supportedBody(v)&&!CombatTargeting.multipart(v))&&cut.contacts().isEmpty()){
                // The authored wrist/reach volume finds candidates. Applying damage
                // there can launch a corpse before the visible weapon reaches it.
                // A real blade-back contact still gives ordinary hit feedback.
                impact=cutting.bluntContact(p,v,oldVictim).stroke(s.cutStroke);
                if(impact.contacts().isEmpty()){
                    // The flat raking mesh can pass over a low body approached from above.
                    // Only the selected body within the extended claw's physical reach can take this contact.
                    if(preciseOnly || s.move!=WeaponMove.CLAW_POUNCE || !s.pounceCommitted || v!=s.target
                            || body!=null || CombatTargeting.multipart(v) || !pounceContact(p,s,v))continue;
                    impact=WeaponCutContact.impact(p,v,v.getBoundingBox().getCenter().subtract(p.getEyePosition()));
                }
            }
            HydraHurtContact.Contact hydraHit=null;
            if(body!=null){
                hydraHit=HydraHurtContact.weapon(body,p,impact,cutting.sharp(),bounds,previousFeet,s.previousYaw,s.yaw,bodyFlight,moveReach,direction,arc);
                if(hydraHit==null && !preciseOnly && whip!=null && !bodyFlight)
                    hydraHit=cutting.lashContact(p,body,whip.collisionRadius());
                if(hydraHit==null)continue;
                hydraHit=hydraHit.withStrike(FleshStrike.of(s.form,s.move),s.fullyCharged);
            }
            boolean bossRules = BossSkillDamage.applies(v);
            if (bossRules && !s.bossHits.claim(v.getUUID(), close ? pulse : -1)) continue;
            int resistance=v.invulnerableTime;
            var last=LAST_CONTACT.get(v);
            boolean ownPrevious=!bossRules&&last!=null&&last.owner.equals(p.getUUID())&&p.level().getGameTime()-last.time<=10;
            if(ownPrevious)v.invulnerableTime=0;
            float healthBefore=v.getHealth();
            float contactDamage=com.codex.blacklight.power.CombatScale.weaponContact(v,s.move.contactDamage(p,s.form,s.heldCharge));
            var source=p.damageSources().playerAttack(p);
            GuardContact result;
            if (v instanceof AnimatedHurtBody hydra && hydra.animatedHurtBody())
                result=GuardContact.resolve(hydra.hurtAt(source,contactDamage,hydraHit),null);
            else if (v instanceof com.codex.blacklight.entity.EncounterMob encounter)
                result=GuardContact.resolve(encounter.hurtWeapon(source,contactDamage,cut,
                        box->!cutting.sharp()&&bounds!=null&&meleeContact(p,s,box,box,bounds)),null);
            else result=GuardContact.weapon(v,source,contactDamage);
            boolean accepted=result==GuardContact.BODY;
            com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Weapon contact move={} victim={} id={} accepted={} health={} -> {} cuts={} meshContacts={} preciseTail={}",s.move.id,v.getType().getDescriptionId(),v.getId(),accepted,healthBefore,v.getHealth(),cut.contacts().size(),impact.contacts().size(),preciseOnly);
            if(accepted && hydraHit!=null && v instanceof com.codex.blacklight.entity.EncounterMob boss
                    && boss.goddess.active() && s.move.aerialHeavy())boss.goddess.aerialImpact(hydraHit);
            // Restore only the timer we temporarily cleared, never overwrite a
            // newer protection installed by another damage callback.
            if(!accepted&&ownPrevious&&v.invulnerableTime==0)v.invulnerableTime=resistance;
            if(!currentSession(p,s))return;
            // A completely absorbed contact is still a contact. Do not re-charge the same
            // shield for every frame of the sweep, or fall back to a ranged tendril cast.
            if(result==GuardContact.SHIELD) {
                blockedContact(p,s);
                s.hit.add(v.getUUID());
                if(close)s.closeSweepHits.put(v.getUUID(),pulse);
                if(s.move.form==com.codex.blacklight.power.PowerForm.TENDRILS)s.impactEffect=true;
                continue;
            }
            if(accepted){
                LAST_CONTACT.put(v,new LastContact(p.getUUID(),p.level().getGameTime()));
                // Cosmetic only: damage is already resolved. Never widen attack reach or turn a
                // pounce, a fist or an unrelated digit into a cutting edge.
                if(s.move.form==PowerForm.CLAWS && cut.contacts().isEmpty() && v.isDeadOrDying()
                        && s.move!=WeaponMove.CLAW_POUNCE && cutting.sharp()){
                    var edge=cutting.pressedClaw(p,v,oldVictim,impact);
                    if(edge.severMask()!=0){
                        cut=edge.stroke(s.cutStroke);
                        impact=cut;
                        com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Claw bevel contact move={} id={} edges={}",s.move.id,v.getId(),edge.contacts().size());
                    }
                }
                s.hit.add(v.getUUID());if(close)s.closeSweepHits.put(v.getUUID(),pulse);
                if(cutting.sharp()&&cutting.kind()!=WeaponCutContact.Kind.BLUNT && !WeaponCutContact.waistFinisher(s.move,v)){
                    var edges=new HashSet<String>();for(var c:cut.contacts())edges.add(c.region()+":"+c.edge());
                    var blades=new LinkedHashMap<String,WeaponCutContact.Contact>();
                    for(var c:cut.contacts())if(!c.path().isEmpty())blades.putIfAbsent(c.edge(),c);
                    s.pendingCuts.put(v.getUUID(),new PendingCut(v,v.isDeadOrDying(),v.position(),Math.min(s.move.duration,s.move.end+3),edges,blades));
                }else s.pendingCuts.remove(v.getUUID());
                boolean resistsControl=v instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&host.evolvedControlProtected();
                if(!resistsControl&&!CombatTargeting.anchoredBody(v)&&(s.move==WeaponMove.COMBO_FLOAT||s.move==WeaponMove.MUSCLE_UPPERCUT)){
                    v.setDeltaMovement(0,.8,0);v.hurtMarked=true;
                    if(!s.lifted){s.lifted=true;p.setOnGround(false);p.setDeltaMovement(s.direction.scale(.12).add(0,.72,0));p.hurtMarked=true;}
                }else if(!resistsControl&&!CombatTargeting.anchoredBody(v)&&(s.move.quake()||s.move.airCombo())){v.setDeltaMovement(v.getDeltaMovement().add(0,s.move==WeaponMove.AIR_AUTO4?-.6:.3,0));v.hurtMarked=true;}
                var push=s.move.quake()?v.position().subtract(p.position()).multiply(1,0,1).normalize():s.direction;
                // The final downward sweep can hit just before the ground flag arrives.
                // Require the struck body's actual supporting surface, and consume it once.
                if(s.move==WeaponMove.HAMMER_DROP && !s.groundEffect
                        && (s.landed>=0 || Math.abs(p.getY()-v.getY())<=.16)){
                    var foot=v.position();
                    var floor=p.level().clip(new net.minecraft.world.level.ClipContext(foot.add(0,.16,0),foot.add(0,-.26,0),
                            net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,p));
                    if((s.landed>=0 || Math.abs(p.getY()-floor.getLocation().y)<=.08)
                            && CombatImpactEffects.ground(p,s.move,floor,diveHeightScale(p,s))){
                        s.groundEffect=true;
                        s.hammerFloor=floor.getLocation();
                    }
                }
                if(s.hammerFloor!=null && impact.contacts().isEmpty())
                    impact=WeaponCutContact.hammerPress(v,s.hammerFloor,AttackReach.scale(p));
                boolean first=confirmContact(p,s);
                BattleWounds.contact(v, s.move, impact, healthBefore, s.fullyCharged);
            WeaponImpact.apply(p,v,s.move,push,first,s.heldCharge,impact,s.fullyCharged,s.beat);
                if(!currentSession(p,s))return;
                if(first)beginHitstop(p,s,CombatCadence.actorHold(s.move.form,ImpactTier.of(s.move),s.beat,
                        s.fullyCharged,v.isDeadOrDying(),v instanceof Player),v instanceof Player);
                if(s.move.form==com.codex.blacklight.power.PowerForm.HAMMERFISTS&&!s.move.quake()&&!s.impactEffect){
                    s.impactEffect=true;hammerSplash(p,s,v);
                }
                if(s.form==com.codex.blacklight.power.PowerForm.TENDRILS){
                    v.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN,
                            com.codex.blacklight.power.HellerWeaponRules.TENDRIL_SNAG_SLOW_TICKS,1,false,true));
                    boolean crossTear=s.move==WeaponMove.TENDRIL_CROSS_TEAR;
                    if(!resistsControl&&!CombatTargeting.anchoredBody(v)){
                        var yank=p.getEyePosition().subtract(v.position().add(0,v.getBbHeight()*.5,0));
                        if(yank.lengthSqr()>1.2){v.setDeltaMovement(v.getDeltaMovement().scale(.6).add(yank.normalize().scale(crossTear?.34:.24)));v.hurtMarked=true;}
                    }
                    var vc=v.position().add(0,v.getBbHeight()*.5,0);
                    p.serverLevel().sendParticles(ParticleTypes.CRIMSON_SPORE,vc.x,vc.y,vc.z,crossTear?18:10,.3,.3,.3,.05);
                    if(!s.impactEffect){
                        if(s.move==WeaponMove.TENDRIL_BLACK_HOLE||s.move==WeaponMove.TENDRIL_AIR_WEB||s.fullyCharged){
                            s.impactEffect=true;
                            com.codex.blacklight.entity.TendrilWebEntity.createBlackHole(p.serverLevel(),p,v);
                        } else if(crossTear){
                            s.impactEffect=true;
                            com.codex.blacklight.entity.TendrilWebEntity.createCrossTear(p.serverLevel(),p,v);
                        } else if(s.move==WeaponMove.TENDRIL_SLASH_1||s.move==WeaponMove.TENDRIL_SLASH_2){
                            s.impactEffect=true;
                            com.codex.blacklight.entity.TendrilWebEntity.createSnare(p.serverLevel(),p,v);
                        }
                    }
                }
            }
        }
        }
        if (!preciseOnly && !s.impactEffect
                && (s.move == WeaponMove.TENDRIL_BLACK_HOLE || s.move == WeaponMove.TENDRIL_AIR_WEB)
                && tick >= s.move.start + 1 && s.hit.isEmpty()) {
            launchRangedBlackHole(p, s);
        }
        if(!preciseOnly&&currentSession(p,s)&&!diving){
            boolean other=!s.hit.isEmpty()||s.hammerOnPlate||s.groundEffect
                    ||s.move==WeaponMove.TENDRIL_BLACK_HOLE||s.move==WeaponMove.TENDRIL_AIR_WEB;
            s.surfaceSound.resolve(p,s.move,s.form,tick,s.yaw,p.position().subtract(previousFeet),cutting,other,s.heldCharge);
        }
    }

    /** A target, hull and floor can all resolve for the same committed stroke. */
    static void feedback(ServerPlayer player, WeaponMove move, PhysicalFeedbackPayload payload) {
        var session=ACTIVE.get(player);
        if (session!=null && session.move==move) {
            if (session.feedbackSent) return;
            session.feedbackSent=true;
        }
        if (move==WeaponMove.TENDRIL_BLACK_HOLE || move==WeaponMove.TENDRIL_AIR_WEB || move==WeaponMove.TENDRIL_CROSS_TEAR)
            payload=new PhysicalFeedbackPayload(payload.effect(),Math.min(.28F,payload.intensity()));
        PacketDistributor.sendToPlayer(player,payload);
    }

    static boolean audibleFloor(ServerPlayer player,WeaponMove move){
        if(!HullImpact.brace(move))return true;
        var session=ACTIVE.get(player);
        if(session==null||session.move!=move)return true;
        return session.hit.isEmpty()&&!session.hammerOnPlate&&!session.surfaceSound.wall();
    }

    private static boolean confirmContact(ServerPlayer p, Session s) {
        if (s.confirmed) return false;
        long now = p.level().getGameTime();
        s.beat = CombatCadence.nextBeat(s.beat, now - s.confirmedAt);
        s.confirmedAt = now;
        s.confirmed = true;
        return true;
    }

    private static void hitHull(ServerPlayer p, Session s, Entity hull, List<HydraContact.Box> skin, Vec3 point, Vec3 travel) {
        if (!s.attemptedHulls.add(hull.getUUID())) return;
        boolean web = s.move == WeaponMove.TENDRIL_BLACK_HOLE || s.move == WeaponMove.TENDRIL_AIR_WEB;
        if (web) s.impactEffect = true;
        float damage = s.move.contactDamage(p, s.form, s.heldCharge);
        // Resolve force from the actual drop. Damage and the charge threshold stay unchanged.
        float load=s.heldCharge;
        if (AirDescent.owns(s.move)) {
            double down=Math.max(-s.ballisticY,safeFeet(p,s).y-p.getY());
            load=Math.max(load,(float)Math.min(1,Math.max(0,down*.47)));
            if(s.landed<0 && down>.1)travel=p.position().subtract(safeFeet(p,s));
        } else if (s.move==WeaponMove.AIR_AUTO4) load=Math.max(load,.79F);
        var tool=HullImpact.forMove(s.form,s.move);
        boolean finisher=s.move==WeaponMove.AIR_AUTO4 || s.move==WeaponMove.AIR_GROUND_POUND;
        if (!tool.strike(p, hull, damage, point, skin, load, !s.confirmed,
                () -> currentSession(p, s), travel,finisher) || !currentSession(p, s)) return;
        s.plateHit=true;
        s.hit.add(hull.getUUID());
        if (HullImpact.brace(s.move)) s.hammerOnPlate = true;
        if (confirmContact(p, s)) {
            var tier = ImpactTier.of(s.move);
            var cue = WeaponImpact.feedbackPayload(s.form, s.move, tier, s.move.quake(), s.fullyCharged);
            if (cue != null) feedback(p,s.move,cue);
            beginHitstop(p, s, HullImpact.hold(s.form, tier, s.beat, s.fullyCharged), false);
        }
        if (s.form == PowerForm.TENDRILS && (web || s.fullyCharged) && !s.webOnHull) {
            s.impactEffect = s.webOnHull = true;
            com.codex.blacklight.entity.TendrilWebEntity.createBlackHoleAt(p.serverLevel(), p, point);
        }
    }

    // Stay on the visible side of the hit face, also when casting directly into a nearby wall.
    private static Vec3 webImpact(net.minecraft.world.phys.BlockHitResult hit, Vec3 eye) {
        Vec3 towardEye=eye.subtract(hit.getLocation());
        return hit.getLocation().add(towardEye.normalize().scale(Math.min(.82,towardEye.length())));
    }

    private static void blockedContact(ServerPlayer p,Session s) {
        // A real guard spends shield points. It catches the striking hand, but grants
        // no flesh hit, combo beat, damage, new freeze or extra shield charge.
        if (s.feedbackSent) return;
        var cue=WeaponImpact.feedbackPayload(s.form,s.move,ImpactTier.of(s.move),s.move.quake(),s.fullyCharged);
        if(cue!=null)feedback(p,s.move,new PhysicalFeedbackPayload(cue.effect(),.41F));
    }

    private static void launchRangedBlackHole(ServerPlayer p, Session s) {
        Vec3 eye = p.getEyePosition();
        Vec3 look = ReticleAssist.look(p);
        double range = com.codex.blacklight.power.HellerWeaponRules.BLACK_HOLE_CAST_RANGE;
        var lock=CombatTargeting.lockedSelection(p);
        if(lock!=null && lock.visibleWithinRange(p,range)){
            var aimed=lock.point(p).subtract(eye).normalize();
            if(aimed.dot(look)>.82)look=aimed;
        }
        var clip = p.level().clip(new net.minecraft.world.level.ClipContext(eye, eye.add(look.scale(range)),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, p));
        Vec3 blockEnd = clip.getLocation();
        double maxDist = eye.distanceTo(blockEnd);

        // An actual ray/skin intersection wins over the nearby flanks of a crowd.
        // A retained lock behind cover disables magnetic pickup for this cast.
        var ray=new ReticleAssist.Ray(eye,look,maxDist,
                lock!=null||s.locked?ReticleAssist.Profile.DIRECT:ReticleAssist.Profile.RANGED);
        var picked=ray.first(p,-1,v->CombatTargeting.selectable(p,v));
        LivingEntity best=picked==null?null:picked.target();
        double bestDist=picked!=null&&picked.match().direct()?picked.match().depth():Double.MAX_VALUE;

        Entity plate = null;
        Vec3 contact = null;
        List<HydraContact.Box> chosen = List.of();
        for (var hull : ExplicitTarget.hullsIn(p, new AABB(eye, blockEnd).inflate(.1))) {
            var skin = ExplicitTarget.hullBoxes(hull);
            for (var box : skin) {
                var hit = box.clip(eye, blockEnd).orElse(null);
                if (hit == null) continue;
                double distance = eye.distanceTo(hit);
                if (distance < bestDist && distance < maxDist - 1e-5) {
                    plate = hull; contact = hit; chosen = skin; bestDist = distance;
                }
            }
        }
        if (plate != null) {
            hitHull(p, s, plate, chosen, contact, Vec3.ZERO);
            return;
        }

        s.impactEffect = true;
        if (best != null && best.isAlive()) {
            float dmg = com.codex.blacklight.power.CombatScale.weaponContact(best, s.move.contactDamage(p, s.form, s.heldCharge));
            if (BossSkillDamage.applies(best) && !s.bossHits.claim(best.getUUID())) return;
            var landed=GuardContact.weapon(best,p.damageSources().playerAttack(p),dmg);
            if(!currentSession(p,s))return;
            if(landed==GuardContact.SHIELD){blockedContact(p,s);return;}
            if (landed==GuardContact.BODY) {
                s.hit.add(best.getUUID());
                WeaponImpact.apply(p, best, s.move, look, confirmContact(p,s), s.heldCharge, WeaponCutContact.Report.NONE, s.fullyCharged,s.beat);
            }
            com.codex.blacklight.entity.TendrilWebEntity.createBlackHole(p.serverLevel(), p, best);
        } else {
            Vec3 impactPos = clip.getType()==HitResult.Type.BLOCK ? webImpact(clip,eye) : eye.add(look.scale(Math.min(8.5,range)));
            if (clip.getType()==HitResult.Type.BLOCK)ContactAudio.terrain(p,s.form,clip,look,1,.9,1,false);
            com.codex.blacklight.entity.TendrilWebEntity.createBlackHoleAt(p.serverLevel(), p, impactPos);
        }

    }
    /** Refine one accepted hit without repeating server damage, launch, hitstop, sound or rewards. */
    private static void finishPendingCuts(ServerPlayer p,Session s,WeaponCutContact.Sweep cutting,double reach){
        if(!cutting.sharp()||s.pendingCuts.isEmpty())return;
        var pending=s.pendingCuts.entrySet().iterator();
        while(pending.hasNext()){
            var entry=pending.next();var contact=entry.getValue();var victim=contact.victim();
            if(p.tickCount-s.started>=contact.expires()||victim.isRemoved()||victim.level()!=p.level()||victim.isInvisible()
                    ||contact.lethal()!=victim.isDeadOrDying()||!RagdollImpact.supportedBody(victim)
                    ||ConsumeSystem.grappleProtected(victim)||com.codex.blacklight.registry.ModAttachments.getData(victim, ModAttachments.CONSUME_VISUAL).active()){
                pending.remove();continue;
            }
            var previous=contact.previousPosition();
            entry.setValue(new PendingCut(victim,contact.lethal(),victim.position(),contact.expires(),contact.edges(),contact.blades()));
            // Do not sweep through a teleport, or cut a corpse killed later by somebody else.
            if(previous.distanceToSqr(victim.position())>64||!CombatTargeting.inReach(p,victim,reach))continue;
            var traced=cutting.trace(p,victim,previous).stroke(s.cutStroke);
            var fresh=traced.contacts().stream().filter(c->contact.edges().add(c.region()+":"+c.edge())).toList();
            var newBlades=new HashSet<String>();
            for(var c:traced.contacts())if(contact.blades().putIfAbsent(c.edge(),c)==null)newBlades.add(c.edge());
            if(contact.lethal())for(var blade:contact.blades().entrySet()){
                if(newBlades.contains(blade.getKey()))continue;
                var old=blade.getValue();var path=new ArrayList<>(old.path());
                // One ribbon must stay on one monotonic clock: a repeated receiver frame
                // (stalled world clock, or a second sweep inside the same game tick) would
                // otherwise append an older sample and the payload rejects the whole plane.
                for(var span:cutting.path(blade.getKey(),victim,previous)){
                    if(!path.isEmpty()&&(path.get(path.size()-1).near(span)||span.time()<path.get(path.size()-1).time()))continue;
                    path.add(span);
                }
                while(path.size()>RagdollImpactPayload.MAX_BLADE_SPANS)for(int i=path.size()-2;i>0;i-=2)path.remove(i);
                blade.setValue(old.path(s.cutStroke,path));
            }
            var cut=new WeaponCutContact.Report(cutting.kind(),contact.lethal()?List.copyOf(contact.blades().values()):fresh);
            if(cut.contacts().isEmpty())continue;
            WeaponDismemberment.weapon(victim,cut);
            RagdollImpact.refine(victim,ImpactProfile.of(s.move).motion(),contact.lethal()?60:8,cut,new WeaponCutContact.Report(traced.kind(),fresh));
            com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Weapon edge follow-through move={} victim={} id={} lethal={} cuts={}",s.move.id,victim.getType().getDescriptionId(),victim.getId(),contact.lethal(),cut.contacts().size());
        }
    }
    private static boolean airTargetAvailable(ServerPlayer p,Session s){
        if(s.focus()==null)return false;
        if(s.locked){
            var lock=CombatTargeting.lockedSelection(p);
            return lock!=null && lock.target()==s.focus() && lock.visibleWithinRange(p,lockedRange(p,s.move));
        }
        return CombatTargeting.selectable(p,s.target)
                && CombatTargeting.visibleWithinRange(p,s.target,localRange(p,s.move));
    }
    /** A missed attack still travels. Its finite propulsion clock is independent
     * of enemy acquisition and holds the actual striking pose, not anticipation. */
    private static void tickFreeFlight(ServerPlayer p,Session s){
        if(s.mobilityStarted<0){
            s.mobilityStarted=p.tickCount;s.contact=0;
            var old=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WEAPON_VISUAL);
            float pose=(s.move.start+Math.min(2,s.move.end-s.move.start-1))/20F;
            com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,new WeaponVisual(old.move(),old.started(),s.yaw,false,old.clipOffset(),-1,-1,pose));
            if(s.soundedStroke<0){
                s.soundedStroke=0;
                CombatImpactEffects.swing(p,s.move,s.direction);
            }
        }
        // Check the segment actually traversed, even on the final or wall tick.
        strike(p,s,s.move.start+Math.min(2,s.move.end-s.move.start-1));
        if(!currentSession(p,s))return;
        boolean stop=p.tickCount-s.mobilityStarted>=CombatMotion.flightTicks(s.move,s.chargePower)
                ||p.onGround()||p.horizontalCollision||p.verticalCollision||p.isInWater()||p.isInLava()||!s.hit.isEmpty();
        if(stop){
            s.mobilityFinished=true;s.clipOffset=s.move.end/20F;s.started=p.tickCount-s.move.end;
            var velocity=p.getDeltaMovement();
            double factor=s.hit.isEmpty()?.65:s.move==WeaponMove.AIR_PAIN?-.22:.15;
            p.setDeltaMovement(velocity.x*factor,Math.min(velocity.y,.1),velocity.z*factor);p.hurtMarked=true;
            com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,new WeaponVisual(s.move.ordinal(),p.level().getGameTime()-s.move.end,s.yaw,false,s.clipOffset,-1));
            PlayerActions.get().playWeapon(p,s.move,false,s.clipOffset);
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(p,new WeaponAnimationPayload(p.getId(),s.move.ordinal(),false,s.clipOffset));
        }else{
            p.setDeltaMovement(s.releaseDirection.scale(CombatMotion.speed(s.move,s.chargePower)));p.fallDistance=0;p.hurtMarked=true;
        }
        s.previousFeet=p.position();s.previousYaw=s.yaw;rememberTargets(p,s);
    }
    /** Travel owns time until arrival. Damage/FX clocks stay stopped, while the
     * same selected entity supplies a fresh destination each server tick. */
    private static void tickTravel(ServerPlayer p,Session s){
        if(!airTargetAvailable(p,s)||p.tickCount-s.travelStarted>s.travelBudget||p.isInWater()||p.isInLava()){
            p.setDeltaMovement(0,Math.min(0,p.getDeltaMovement().y),0);p.hurtMarked=true;cancel(p);return;
        }
        boolean pounce=s.move==WeaponMove.CLAW_POUNCE;
        boolean plunge=AirDescent.owns(s.move);
        var delta=pounce?pounceDelta(p,s):s.aimPoint(p).subtract(p.position());
        boolean airborne=s.move.aerial();
        double height=plunge?Math.min(1.45,delta.horizontalDistance()*.21):s.move.landingAttack()?2.2:0;
        double standOff=CombatMotion.standOff(s.move);
        float desired=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
        s.yaw=CombatPursuit.turn(s.yaw,s.yaw,desired,(float)Math.max(CombatMotion.turn(s.move,true),12),180);
        s.direction=Vec3.directionFromRotation(0,s.yaw);
        // The action owns the body. Steering the pursuit must not overwrite the player's view.
        p.yBodyRot=s.yaw;
        boolean arrived=plunge?(p.onGround()||AirDescent.inReach(delta)||p.horizontalCollision&&s.stuckTicks>=1):pounce?delta.lengthSqr()<=3.2*3.2:delta.horizontalDistance()<=standOff+.3&&(!airborne||Math.abs(delta.y+height)<.75);
        if(arrived){
            s.traveling=false;
            if(plunge){
                s.clipOffset=AirDescent.approach(s.clipOffset,(p.tickCount-s.started)/20F,CombatMotion.travelPose(s.move));
            }else{
                s.clipOffset=pounce?.4F:LocalWeaponMotion.find(s.move.id).flatMap(LocalWeaponMotion.Definition::charge)
                        .map(LocalWeaponMotion.Charge::releaseTime).orElse(0F);
                s.previousFeet=p.position();s.previousYaw=s.yaw;
                p.setDeltaMovement(0,0,0);p.hurtMarked=true;
            }
            s.started=p.tickCount-Math.round(s.clipOffset*20);
            com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,new WeaponVisual(s.move.ordinal(),p.level().getGameTime()-Math.round(s.clipOffset*20),s.yaw,false,s.clipOffset,s.targetId()));
            PlayerActions.get().playWeapon(p,s.move,false,s.clipOffset);
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(p,new WeaponAnimationPayload(p.getId(),s.move.ordinal(),false,s.clipOffset));return;
        }
        if(p.horizontalCollision||p.tickCount-s.travelStarted>4&&p.position().distanceToSqr(s.previousFeet)<.0001)s.stuckTicks++;else s.stuckTicks=0;
        if(s.stuckTicks>=10){p.setDeltaMovement(Vec3.ZERO);p.hurtMarked=true;cancel(p);return;}
        s.travelSpeed=Math.min(CombatMotion.speed(s.move,s.chargePower),s.travelSpeed+CombatMotion.acceleration(s.move));
        var horizontal=CombatMotion.chase(delta,standOff,s.travelSpeed);
        if(horizontal.lengthSqr()>.001&&horizontal.normalize().dot(s.direction)<.8)horizontal=horizontal.scale(.25);
        double dy=airborne?com.codex.blacklight.util.MathCompat.clamp((delta.y+height)*.4,-s.travelSpeed,s.travelSpeed):p.getDeltaMovement().y;
        if(plunge && s.locked && s.mechanicalTarget instanceof com.codex.blacklight.entity.MilitaryVehicle v
                && p.getY()>=v.getY()+v.definition().height())dy=AirDescent.roofStep(delta,s.travelSpeed);
        else if(plunge && delta.y<-.35)dy=Math.min(0,dy);
        if(!airborne&&delta.y>1.2){cancel(p);return;}
        Vec3 approach=new Vec3(horizontal.x,dy,horizontal.z);
        p.setDeltaMovement(airborne?AirComboControl.limit(approach,s.travelSpeed):approach);
        p.fallDistance=0;p.hurtMarked=true;
        var old=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WEAPON_VISUAL);
        if(Math.abs(old.yaw()-s.yaw)>.2){
            com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,new WeaponVisual(old.move(),old.started(),s.yaw,false,old.clipOffset(),old.targetId(),old.travelPose()));
        }
    }
    private static Vec3 pounceDelta(ServerPlayer p,Session s){
        var shoulder=p.position().add(0,p.getBbHeight()*.62,0);
        var point=s.target!=null && !CombatTargeting.multipart(s.target)?s.target.getBoundingBox().getCenter():s.aimPoint(p);
        return point.subtract(shoulder);
    }
    private static void tickPounce(ServerPlayer p,Session s,int tick){
        if(s.pounceCommitted){
            var v=p.getDeltaMovement();
            p.setDeltaMovement(v.x*.55,Math.max(v.y,-.12),v.z*.55);p.hurtMarked=true;return;
        }
        if(s.flight<0)s.flight=p.tickCount;
        int elapsed=p.tickCount-s.flight;
        boolean available=airTargetAvailable(p,s);
        var delta=available?pounceDelta(p,s):s.direction.scale(3);
        double distance=delta.horizontalDistance();
        boolean reached=available && delta.lengthSqr()<=1.48*1.48;
        // The flight budget is set from the initial 3D distance. Contact still requires local reach.
        int budget=available?s.travelBudget:18;
        // The travel pose lasts until physical contact range, a wall, or the
        // bounded flight budget. A failed pursuit still rakes empty air.
        if(tick>=9&&(reached||elapsed>=budget||p.horizontalCollision||p.onGround())){
            s.pounceCommitted=true;s.clipOffset=.5F;s.started=p.tickCount-10;
            p.setDeltaMovement(0,0,0);p.hurtMarked=true;
            com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,new WeaponVisual(s.move.ordinal(),p.level().getGameTime()-10,s.yaw,false,.5F,s.targetId()));
            PlayerActions.get().playWeapon(p,s.move,false,.5F);
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(p,new WeaponAnimationPayload(p.getId(),s.move.ordinal(),false,.5F));return;
        }
        if(tick>=9)s.started=p.tickCount-9;
        double speed=available?Math.min(1.15+.25*s.chargePower,Math.max(0,distance-.9)*.48):.8+.2*s.chargePower;
        var horizontal=distance>.001?delta.multiply(1,0,1).scale(speed/distance):Vec3.ZERO;
        p.setDeltaMovement(horizontal.x,available?com.codex.blacklight.util.MathCompat.clamp(delta.y*.4,-.85,.75):-.045,horizontal.z);
        p.fallDistance=0;p.hurtMarked=true;
    }
    /** Hammer contact disperses a nearby crowd; the main victim is never damaged twice. */
    private static void hammerSplash(ServerPlayer p,Session s,LivingEntity primary){
        if(!currentSession(p,s))return;
        var center=CombatTargeting.aimPoint(p,p.getEyePosition(),primary);double radius=(s.move==s.move.uncharged()?1.65:2.2)*AttackReach.scale(p);
        var search=CombatTargeting.multipart(primary)?new AABB(center,center).inflate(radius,1.5,radius):primary.getBoundingBox().inflate(radius,1,radius);
        var splashOrigin=CombatTargeting.multipart(primary)?center:primary.getBoundingBox().getCenter();
        for(var v:CombatTargeting.candidates(p,search,target->ExplicitTarget.exposed(target)&&CombatTargeting.damageable(p,target))){
            if(!currentSession(p,s))return;
            if(v==primary||!CombatTargeting.damageable(p,v)||s.hit.contains(v.getUUID()))continue;
            var delta=CombatTargeting.closestPoint(center,v).subtract(center);
            if(delta.horizontalDistance()>radius||Math.abs(delta.y)>1.5)continue;
            if(CombatTargeting.hitboxes(v).stream().noneMatch(box->box.intersects(search)&&CombatTargeting.visible(p,splashOrigin,box)))continue;
            if (BossSkillDamage.applies(v) && !s.bossHits.claim(v.getUUID())) continue;
            boolean accepted=com.codex.blacklight.compat.ParasiteSupremacy.hurt(v,p.damageSources().playerAttack(p),com.codex.blacklight.power.CombatScale.weaponContact(v,s.move.contactDamage(p,s.form,s.heldCharge)*.65F));
            if(!currentSession(p,s))return;
            if(accepted){
                s.hit.add(v.getUUID());LAST_CONTACT.put(v,new LastContact(p.getUUID(),p.level().getGameTime()));
                WeaponImpact.apply(p,v,s.move,delta.multiply(1,0,1).normalize(),false);
            }
        }
    }
    private static Vec3 safeFeet(ServerPlayer p,Session s){
        return s.previousFeet.distanceToSqr(p.position())<=64?s.previousFeet:p.position();
    }
    private static AABB previousBox(Session s,LivingEntity target,List<AABB> current,int index){
        var box=current.get(index);var previous=s.previousTargets.get(target.getUUID());
        if(previous==null||previous.size()!=current.size())return box;
        var old=previous.get(index);
        // Entity teleports and sudden giant-body turns do not sweep damage
        // through an entire old-to-new limb corridor.
        return old.getCenter().distanceToSqr(box.getCenter())<=64?old:box;
    }
    private static boolean pounceContact(ServerPlayer p,Session s,LivingEntity victim){
        var shoulder=p.position().add(0,p.getBbHeight()*.62,0);
        var surface=CombatTargeting.closestPoint(shoulder,victim);
        var delta=surface.subtract(shoulder);
        double reach=1.42*AttackReach.scale(p);
        if(delta.lengthSqr()>reach*reach || delta.multiply(1,0,1).dot(s.direction)<-.12)return false;
        return CombatTargeting.clearRay(p,shoulder,surface);
    }
    private static boolean contact(ServerPlayer p,Session s,LivingEntity target,LocalWeaponMotion.ContactBounds bounds,
            WhipCurve whip,double fromTime,double toTime,boolean bodyFlight,double reach,Vec3 direction,double arc){
        var current=CombatTargeting.hitboxes(target);var previousFeet=safeFeet(p,s);var origin=p.getEyePosition();
        double maxReach=whip==null?reach+1:30*AttackReach.scale(p);
        for(int part=0;part<current.size();part++){
            var box=current.get(part);
            if(CombatTargeting.distanceSquared(origin,box)>maxReach*maxReach)continue;
            if(bodyFlight){
                boolean descending=s.move.divingStrike();
                double halfHeight=p.getBbHeight()*.5;
                var expanded=descending?box.inflate(p.getBbWidth()*.5,halfHeight,p.getBbWidth()*.5):box.inflate(.45,.25,.45);
                // Sweep relative to the receiver so lateral motion during one descent tick is included.
                var boxMotion=box.getCenter().subtract(previousBox(s,target,current,part).getCenter());
                var from=previousFeet.add(0,halfHeight,0).add(boxMotion);
                var to=p.position().add(0,halfHeight,0);
                if(!descending)to=to.add(s.direction);
                if(!expanded.contains(from)&&!expanded.contains(to)&&expanded.clip(from,to).isEmpty())continue;
            }else if(whip!=null){
                if(!WhipCurveContact.hits(whip,fromTime,toTime,previousFeet,p.position(),s.previousYaw,s.yaw,
                        previousBox(s,target,current,part),box,p.level(),p))continue;
            }else if(bounds!=null){
                if(!meleeContact(p,s,previousBox(s,target,current,part),box,bounds))continue;
            }else{
                var attackOrigin=p.position().add(0,p.getBbHeight()*.5,0);
                var delta=(CombatTargeting.multipart(target)?CombatTargeting.closestPoint(attackOrigin,box):box.getCenter()).subtract(attackOrigin);
                double horizontal=delta.horizontalDistance();
                double halfWidth=CombatTargeting.multipart(target)?0:target.getBbWidth()*.5;
                if(horizontal>reach+halfWidth||Math.abs(delta.y)>2)continue;
                double margin=Math.asin(Math.min(1,halfWidth/Math.max(.1,horizontal)));
                double dot=horizontal<.05?1:direction.dot(delta.multiply(1,0,1).scale(1/horizontal));
                if(arc<360&&dot<Math.cos(Math.toRadians(arc*.5)+margin))continue;
            }
            if(whip!=null||CombatTargeting.visible(p,origin,box))return true;
        }
        return false;
    }
    private static boolean meleeContact(ServerPlayer p,Session s,AABB previous,AABB current,LocalWeaponMotion.ContactBounds bounds){
        for(int i=0;i<=10;i++){
            double alpha=i/10.0;var box=CombatPursuit.interpolate(previous,current,alpha);
            var feet=safeFeet(p,s).lerp(p.position(),alpha);
            float yaw=s.previousYaw+net.minecraft.util.Mth.wrapDegrees(s.yaw-s.previousYaw)*(float)alpha;
            var forward=Vec3.directionFromRotation(0,yaw);var right=new Vec3(-forward.z,0,forward.x);
            var center=box.getCenter().subtract(feet);
            double hx=box.getXsize()*.5,hy=box.getYsize()*.5+.15,hz=box.getZsize()*.5;
            if(bounds.intersects(center.dot(right),center.y,center.dot(forward),Math.abs(right.x)*hx+Math.abs(right.z)*hz,hy,
                    Math.abs(forward.x)*hx+Math.abs(forward.z)*hz))return true;
        }
        return false;
    }
    public static void clearCombo(ServerPlayer p){CHAINS.remove(p);}
    public static void cancel(ServerPlayer p){
        BackspineCombat.cancel(p);
        DevastatorSystem.cancel(p);
        clearCombo(p);
        finish(p);
    }
    private static void finish(ServerPlayer p){
        var old=ACTIVE.remove(p);if(old==null || !ModAttachments.available(p))return;
        com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CLAW_COMBAT).reset();com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL,WeaponVisual.EMPTY);
        PlayerActions.get().resume(p);
        PlayerActions.get().play(p, !p.onGround()&&!p.isInWater()&&!p.isInLava()
                ? (p.getDeltaMovement().y>.035 ? PlayerAction.JUMP_RISE : PlayerAction.JUMP_FALL)
                : PlayerAction.IDLE, .08F);
    }
    @SubscribeEvent public static void leave(net.minecraftforge.event.entity.EntityLeaveLevelEvent e){
        if(e.getLevel().isClientSide())return;
        if(e.getEntity() instanceof ServerPlayer p)CHAINS.remove(p);
        else CHAINS.values().removeIf(c->c.target==e.getEntity());
    }
    @SubscribeEvent public static void unload(net.minecraftforge.event.level.LevelEvent.Unload e){
        if(!(e.getLevel() instanceof net.minecraft.server.level.ServerLevel level))return;
        CHAINS.entrySet().removeIf(entry->entry.getKey().level()==level||entry.getValue().target!=null&&entry.getValue().target.level()==level);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){if(e.getEntity() instanceof ServerPlayer p){cancel(p);CHAINS.remove(p);BUTTONS.remove(p);AIR_HITS.remove(p);}}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e){if(e.getEntity() instanceof ServerPlayer p){cancel(p);BUTTONS.remove(p);AIR_HITS.remove(p);}}
    @SubscribeEvent public static void stop(net.minecraftforge.event.server.ServerStoppingEvent e){for(var p:List.copyOf(ACTIVE.keySet()))cancel(p);CHAINS.clear();BUTTONS.clear();AIR_HITS.clear();}
}
