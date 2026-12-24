package com.codex.blacklight.client.renderer;

import com.codex.blacklight.animation.WeaponMotionClock;
import com.codex.blacklight.combat.WeaponAttackScales;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.player.AbstractClientPlayer;
import java.util.*;

/** Same clock for body, weapon mesh, glow and trail; transitions use world time, never frame count. */
public final class WeaponScaleRenderer {
    private record Action(int move,long started,String clip){}
    private static final class State {
        PowerForm form;java.lang.ref.WeakReference<Object> level;Action action;double changed,lastTime;
        com.codex.blacklight.combat.WeaponVisual lastVisual;
        WeaponAttackScales.Shape[] from=identity(),last=identity();
    }
    private static final Map<AbstractClientPlayer,State> STATES=new WeakHashMap<>();
    private static final WeaponAttackScales.Shape[] REST=identity();
    private WeaponScaleRenderer(){}
    private static WeaponAttackScales.Shape[] identity(){return new WeaponAttackScales.Shape[]{WeaponAttackScales.Shape.IDENTITY,WeaponAttackScales.Shape.IDENTITY};}
    public static WeaponAttackScales.Shape[] sample(AbstractClientPlayer p,float partial){
        return pair(p,partial).clone();
    }
    static WeaponAttackScales.Shape hand(AbstractClientPlayer p,float partial,boolean left){
        return pair(p,partial)[left?1:0];
    }
    private static WeaponAttackScales.Shape[] pair(AbstractClientPlayer p,float partial){
        var player=ModAttachments.getData(p, ModAttachments.PLAYER_STATE);var form=player.getActivePower();
        if(!p.isAlive()||p.isRemoved()||!player.isPrototypeMode()||form==PowerForm.NONE){STATES.remove(p);return REST;}
        double now=p.level().getGameTime()+(double)partial;
        var s=STATES.get(p);
        if(s==null||s.form!=form||s.level.get()!=p.level()){s=new State();s.form=form;s.level=new java.lang.ref.WeakReference<>(p.level());STATES.put(p,s);}
        var visual=ModAttachments.getData(p, ModAttachments.WEAPON_VISUAL);
        // Shadow, body, arm and trail draws often sample the same instant.
        // The immutable attachment changes for a mid-tick input or server correction.
        if(s.lastVisual==visual && now==s.lastTime)return s.last;
        var move=visual.spec();
        var sample=move!=null&&move.form==form?WeaponMotionClock.sample(visual,now):null;
        Action action=sample==null?null:new Action(visual.move(),visual.started(),sample.key());
        if(!Objects.equals(s.action,action)){s.from=s.last;s.action=action;s.changed=now;s.lastTime=now;}
        float blend=(float)Math.max(0,Math.min(1,(now-s.changed)/2));blend=blend*blend*(3-2*blend);
        var result=identity();
        for(int i=0;i<2;i++){
            var target=sample==null?WeaponAttackScales.Shape.IDENTITY:WeaponAttackScales.sample(sample.key(),sample.seconds(),i==1);
            result[i]=s.from[i].blend(target,blend);
        }
        // Trail and model passes can request an earlier fraction of the same tick.
        // Sampling it must not reset growth or replace the latest transition endpoint.
        if(now>=s.lastTime){
            s.last=result;
            s.lastTime=now;
            s.lastVisual=visual;
        }
        return result;
    }
}
