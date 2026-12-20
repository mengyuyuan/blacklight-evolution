package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.ConsumeVisual;

import com.codex.blacklight.client.ClientCarryPlacement;

import com.codex.blacklight.client.animation.BiomassSurface;
import com.codex.blacklight.client.animation.WeaponMorphTimeline;
import com.codex.blacklight.client.animation.WeaponMorphTiming;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import java.util.*;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent;

/** One game-time material clock for both native hands and the world renderer. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class WeaponMorphTracker {
    public record Part(PowerForm form,BiomassSurface.Frame surface,int arms) {
        public Part(PowerForm form,BiomassSurface.Frame surface){
            this(form,surface,WeaponMorphTiming.arm(form,true)?3:1);
        }
        public boolean uses(boolean left){return (arms & (left?2:1))!=0;}
    }
    public record Sample(PowerForm from,PowerForm target,float phase,float flow,boolean transitioning,
                         boolean longTransform,List<Part> parts,float shoulder,double materialTime,
                         WeaponMorphTimeline.Limb rightArm,WeaponMorphTimeline.Limb leftArm) {
        public Sample(PowerForm from,PowerForm target,float phase,float flow,boolean transitioning,
                      boolean longTransform,List<Part> parts,float shoulder,double materialTime) {
            this(from,target,phase,flow,transitioning,longTransform,parts,shoulder,materialTime,
                    single(parts,false),single(parts,true));
        }
        private static WeaponMorphTimeline.Limb single(List<Part> parts,boolean left){
            for(var part:parts)if(part.uses(left)&&WeaponMorphTiming.arm(part.form(),left)){
                float growth=part.surface().growth();
                return new WeaponMorphTimeline.Limb(part.form(),growth,growth);
            }
            return new WeaponMorphTimeline.Limb(PowerForm.NONE,0,0);
        }
        public BiomassSurface.Frame frame(PowerForm form) {
            for(var part:parts)if(part.form()==form)return part.surface();
            return BiomassSurface.Frame.stable(0);
        }
        public WeaponMorphTimeline.Limb arm(boolean left){return left?leftArm:rightArm;}
        public float coverage(boolean left){return arm(left).coverage();}
        public boolean visible(boolean left){return coverage(left)>.001F;}
        public boolean coversGrip(boolean left, boolean usingThisHand) {
            return !usingThisHand && coverage(left) >= .32F;
        }
        public PowerForm projectionForm(boolean left) {
            var limb=arm(left);
            if(limb.growth()>.001F)return limb.form();
            return WeaponMorphTiming.arm(target,left)?target:PowerForm.NONE;
        }
    }
    static Sample snapshot(WeaponMorphTimeline timeline,double now){
        float phase=timeline.phase(now),flow=timeline.flow(now);
        var right=timeline.arm(false,now);var left=timeline.arm(true,now);
        var parts=new ArrayList<Part>(2);
        boolean pair=right.equals(left);
        if(right.growth()>.001F)parts.add(part(right,timeline.target(),phase,flow,pair?3:1));
        if(!pair&&left.growth()>.001F)parts.add(part(left,timeline.target(),phase,flow,2));
        return new Sample(timeline.from(),timeline.target(),phase,flow,timeline.transitioning(now),timeline.longTransform(),
                List.copyOf(parts),timeline.shoulder(now),now,right,left);
    }
    private static Part part(WeaponMorphTimeline.Limb limb,PowerForm target,float phase,float flow,int arms){
        return new Part(limb.form(),new BiomassSurface.Frame(limb.growth(),phase,flow,limb.form()!=target),arms);
    }
    private static final Map<AbstractClientPlayer,Observed> STATES=new WeakHashMap<>();
    private static final class Observed {
        Sample lastSample;
        WeaponMorphTimeline timeline;long lastLong=Long.MIN_VALUE;boolean longVisible,combatVisible;double lastTime;
        Observed(PowerForm form,double now){timeline=new WeaponMorphTimeline(form,now);lastTime=now;}
    }
    private WeaponMorphTracker() { }
    public static Sample sample(AbstractClientPlayer player,float partial) {
        double now=(double)player.level().getGameTime()+partial;
        if (!player.isAlive() || !ModAttachments.available(player)) {
            STATES.remove(player);
            return new Sample(PowerForm.NONE, PowerForm.NONE, 1, 0, false, false, List.of(), 0, now);
        }
        var state=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
        boolean enabled=state.isInfected()&&state.isPrototypeMode()&&player.isAlive()&&!player.isSpectator();
        // The bare pairs retract the weapon. A paired weapon strike retains
        // its current limb without changing the player's gameplay power.
        boolean gripping = ModAttachments.peekData(player, ModAttachments.GRAB_STAGE, 0)
                == com.codex.blacklight.combat.ConsumeVisual.HUNTER_CONSUME;
        if (gripping && enabled) {
            for (var victim : ClientCarryPlacement.activeConsumes()) {
                var scene = ModAttachments.peekData(victim, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
                if (scene.stage() == ConsumeVisual.HUNTER_CONSUME && scene.drivesActor(player.getId())) {
                    gripping = scene.heavyMove().weapon() != state.getActivePower();
                    break;
                }
            }
        }
        var form=enabled&&!gripping&&WeaponMorphTiming.hasMorph(state.getActivePower())?state.getActivePower():PowerForm.NONE;
        var observed=STATES.get(player);
        if(observed==null){observed=new Observed(form,now);STATES.put(player,observed);}
        if(!enabled) {
            observed=new Observed(PowerForm.NONE,now);STATES.put(player,observed);
        }
        // Server time synchronization can move a client's world time backwards.
        // Keep this player's cosmetic clock monotonic; wait for raw game time to
        // catch up instead of reversing growth or restarting visible material.
        now=Math.max(now,observed.lastTime);
        observed.lastTime=now;
        var morph=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.POWER_MORPH);
        boolean longVisible=enabled&&WeaponMorphTiming.weapon(form)&&morph.formId()==form.ordinal()&&morph.visible(player,partial);
        var action=ModAttachments.getData(player,ModAttachments.PLAYER_ACTION);
        boolean combatVisible=ModAttachments.getData(player,ModAttachments.WEAPON_VISUAL).spec()!=null||
                form==PowerForm.BACKSPINES&&action.active(now)&&action.clipId().startsWith("spines_")&&!action.clipId().startsWith("spines_scapula");
        boolean changed=observed.timeline.target()!=form;
        boolean newLong=longVisible&&observed.lastLong!=morph.started();
        // Hands, attachments and item layers often request the same immutable frame.
        // Do not reuse it across a same-tick retarget or an interrupting action.
        if (!changed && !newLong && observed.longVisible == longVisible && observed.combatVisible == combatVisible
                && observed.lastSample != null && observed.lastSample.materialTime() == now) return observed.lastSample;
        if(changed||newLong) {
            float ticks=longVisible?WeaponMorphTiming.SWITCH_TICKS:form==PowerForm.NONE?WeaponMorphTiming.RETRACT_TICKS
                    :observed.timeline.target()==PowerForm.NONE?WeaponMorphTiming.QUICK_TICKS:WeaponMorphTiming.SWITCH_TICKS;
            if(!longVisible&&(gripping||combatVisible))ticks=Math.min(ticks,5F);
            double onset=longVisible?(double)morph.started()+WeaponMorphTiming.onset(form):now;
            observed.timeline.retarget(form,now,onset,ticks,longVisible);
            if(longVisible)observed.lastLong=morph.started();
        }else if(observed.longVisible&&!longVisible&&observed.timeline.transitioning(now)) {
            observed.timeline.retarget(form,now,now,WeaponMorphTiming.QUICK_TICKS,false);
        }
        // A state-sync packet may precede the action packet by one frame. Accelerate
        // the existing material blend once when combat takes over, without restarting it.
        if(!longVisible&&combatVisible&&!observed.combatVisible&&!changed&&observed.timeline.transitioning(now))
            observed.timeline.retarget(form,now,now,5F,false);
        observed.combatVisible=combatVisible;
        observed.longVisible=longVisible;
        return observed.lastSample=snapshot(observed.timeline,now);
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var mc=net.minecraft.client.Minecraft.getInstance();
        STATES.keySet().removeIf(p -> p.level()!=mc.level || !p.isAlive() || !ModAttachments.available(p));
        if(mc.player!=null && mc.level!=null)sample(mc.player,0);
    }
}
