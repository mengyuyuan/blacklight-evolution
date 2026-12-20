package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.*;
import com.codex.blacklight.combat.CombatMotion;
import com.codex.blacklight.movement.*;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import java.util.Map;
import java.util.WeakHashMap;

/** Full body playback. Animation never moves the camera or entity position. */
public final class SovereignFlightPose {
    private static final class State {
        final SovereignFlightMotion.Transition transition=new SovereignFlightMotion.Transition();
        int phase;
        boolean braking;
    }
    private static final Map<Player,State> STATES=new WeakHashMap<>();
    public static BlacklightPose apply(LivingEntity entity,BlacklightPose original,float partial) {
        if(!(entity instanceof Player p))return original;
        var flight=ModAttachments.getData(p,ModAttachments.WING_FLIGHT);
        if(!WingFlightSystem.equipped(p)||(!flight.flying()&&flight.phase()!=WingFlightState.LAND)){
            STATES.remove(p);
            return original;
        }
        var move=ModAttachments.getData(p,ModAttachments.WEAPON_VISUAL).spec();
        // Full-body grabs, dives and finishers retain all of their authored joints.
        // Keep flight state for the handoff instead of restarting from the generic falling pose.
        if(ModAttachments.getData(p,ModAttachments.CONSUMING)
                ||move!=null&&(!flight.flying()||!move.airCombo()&&!CombatMotion.stationaryWhip(move)))return original;
        var s=STATES.computeIfAbsent(p,k->new State());
        double now=(p.tickCount+partial)/20.0;
        float age=(float)Math.max(0,(p.level().getGameTime()-flight.started()+partial)/20.0);
        var motion=WingFlightVisuals.maneuver(p,partial);
        if(s.phase!=flight.phase()){
            s.braking=flight.phase()==WingFlightState.HOVER&&
                    (s.phase==WingFlightState.CRUISE||s.phase==WingFlightState.BOOST)&&motion.speed()>.12;
            s.phase=flight.phase();
        }
        BlacklightPose target;
        float blend=.26F;
        if(s.phase==WingFlightState.LAND){
            target=WingLandingMotion.sample(p,flight.started(),age,original);
            blend=.1F;
        }else{
            target=motion.body(now,s.phase==WingFlightState.BOOST);
            float response=1;
            if(s.phase==WingFlightState.TAKEOFF){
                target=BlacklightPose.interpolatePose(FlightAnimationClips.sample("takeoff",age),target,
                        SovereignFlightMotion.smooth((age-.65F)/.25F));
                blend=.1F;
                response=SovereignFlightMotion.smooth((age-.35F)/.4F);
            }else if(s.braking&&age<.8F){
                target=BlacklightPose.interpolatePose(FlightAnimationClips.sample("brake",age),target,
                        SovereignFlightMotion.smooth((age-.4F)/.35F));
                blend=.16F;
            }
            SovereignFlightMotion.followWingbeat(target,WingAnimationSnapshot.sample(p,partial),response);
            SovereignFlightMotion.followMomentum(target,WingFlightVisuals.sample(p,partial),motion.forward(),response);
        }
        var pose=s.transition.apply(Integer.toString(s.phase),now,blend,target,original);
        // PlayerMotionController blends entry and exit using the attack's own clock.
        return move==null?pose:WingManeuver.attack(pose,original);
    }
    private SovereignFlightPose(){}
}
