package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.WingFlightPresentation;
import com.codex.blacklight.animation.WingManeuver;
import com.codex.blacklight.movement.WingFlightSystem;
import com.codex.blacklight.movement.WingFlightState;
import com.codex.blacklight.movement.WingFlightTuning;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import java.util.Map;
import java.util.WeakHashMap;

/** One observer-local tick snapshot shared by body, wings, wake and camera. */
public final class WingFlightVisuals {
    private static final class State {
        final WingFlightPresentation.Controller controller=new WingFlightPresentation.Controller();
        int tick=Integer.MIN_VALUE;
        float heading;
        WingFlightPresentation.Frame previous=WingFlightPresentation.Frame.STILL,current=previous;
        WingManeuver from=WingManeuver.STILL,to=from;
    }
    private static final Map<Player,State> STATES=new WeakHashMap<>();
    private static State state(Player player){
        var s=STATES.computeIfAbsent(player,p->new State());
        if(s.tick!=player.tickCount){
            var v=player.isControlledByLocalInstance()?player.getDeltaMovement():player.position().subtract(player.xo,player.yo,player.zo);
            float speed=(float)v.length();
            boolean valid=Float.isFinite(speed)&&speed<=WingFlightTuning.tier(WingFlightSystem.tier(player)).boostSpeed()*1.5+1;
            boolean flying=WingFlightSystem.flying(player);
            boolean reset=!valid||player.tickCount<s.tick||(long)player.tickCount-s.tick>10;
            s.previous=reset?WingFlightPresentation.Frame.STILL:s.current;
            s.current=s.controller.update(player.tickCount/20.,valid?speed:0,flying&&valid,
                    ModAttachments.getData(player,ModAttachments.WING_FLIGHT).phase()==WingFlightState.BOOST);
            double yaw=Math.toRadians(player.yBodyRot),sin=Math.sin(yaw),cos=Math.cos(yaw);
            // yRotO can already equal the updated look when prediction commits. Measure once per tick.
            float heading=player.getYRot();
            float turn=reset?0:Mth.wrapDegrees(heading-s.heading)/Math.max(1,player.tickCount-s.tick);
            s.heading=heading;
            var next=flying&&valid?WingManeuver.measure(-sin*v.x+cos*v.z,-cos*v.x-sin*v.z,v.y,turn):WingManeuver.STILL;
            s.from=reset?next:s.to;
            // Tick ownership prevents extra render passes from damping turns a second time.
            float amount=1-(float)Math.exp(-.50*Math.max(1,(long)player.tickCount-s.tick));
            s.to=s.from.mix(next,amount);
            s.tick=player.tickCount;
        }
        return s;
    }
    public static WingFlightPresentation.Frame sample(Player player,float partial){
        var s=state(player);
        return WingFlightPresentation.Frame.mix(s.previous,s.current,partial);
    }
    public static WingManeuver maneuver(Player player,float partial){
        var s=state(player);
        return s.from.mix(s.to,partial);
    }
    private WingFlightVisuals(){}
}
