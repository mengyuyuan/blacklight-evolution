package com.codex.blacklight.combat;

import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.network.PhysicalFeedbackPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.Vec3;
import net.minecraft.sounds.*;
import com.codex.blacklight.forge.PacketDistributor;

public final class WeaponImpact {
    private WeaponImpact() {}
    public static boolean finisher(WeaponMove m) {
        return m.uncharged()==WeaponMove.CLAW_AUTO3||m==WeaponMove.BLADE_COMBO_D
                ||m.uncharged()==WeaponMove.HAMMER_COMBO_D||m==WeaponMove.MUSCLE_COMBO_C
                ||m==WeaponMove.AIR_AUTO4||m==WeaponMove.TENDRIL_CROSS_TEAR
                ||m==WeaponMove.TENDRIL_BLACK_HOLE||m==WeaponMove.TENDRIL_AIR_WEB
                ||m.id.endsWith("_charged")||m.quake();
    }
    /** Weight for heavy contacts that do not run through a weapon session: landings, pounces,
     * devastators, groundspikes and thrown bodies. Call after the knockback is set so the hold
     * keeps the launch. Feedback goes to the attacker once per action ({@code first}). */
    public static void contact(ServerPlayer p,LivingEntity v,ImpactTier tier,boolean first,PhysicalFeedbackPayload.Effect effect){
        contact(p,v,tier,first,effect,PowerForm.NONE);
    }
    public static void contact(ServerPlayer p,LivingEntity v,ImpactTier tier,boolean first,PhysicalFeedbackPayload.Effect effect,PowerForm soundForm){
        contact(p,v,tier,first,effect,soundForm,null,null);
    }

    static void contact(ServerPlayer p,LivingEntity v,ImpactTier tier,boolean first,PhysicalFeedbackPayload.Effect effect,WeaponMove action,Vec3 origin){
        PowerForm soundForm=p==null?PowerForm.NONE:com.codex.blacklight.registry.ModWeaponSounds.forMove(p,action);
        contact(p,v,tier,first,effect,soundForm,action,origin);
    }

    private static void contact(ServerPlayer p,LivingEntity v,ImpactTier tier,boolean first,PhysicalFeedbackPayload.Effect effect,PowerForm soundForm,WeaponMove action,Vec3 origin){
        if (v.level().isClientSide || !ModAttachments.available(v)) return;
        var report = p == null ? WeaponCutContact.Report.NONE : WeaponCutContact.impact(p, v, HitStop.launchVelocity(v));
        if(!GroundSpikePin.held(v)&&tier.atLeast(ImpactTier.HEAVY)){
            var state=ModAttachments.peekData(v, ModAttachments.HIT_REACTION, HitReaction.EMPTY);
            if(!v.isAlive()||state.weight(v.level().getGameTime(),0)>0)
                RagdollImpact.send(v,ImpactProfile.FALL,Math.max(18,state.duration()),false,HitStop.launchVelocity(v),
                        report);
        }
        if(v.isAlive()&&!GroundSpikePin.held(v))HitStop.victim(v,tier.hitstop);
        float pitch=switch(tier){case LIGHT->1.1F;case MEDIUM->1F;case HEAVY->.965F;case FINISHER->.915F;};
        var at = report.contacts().isEmpty() ? v.getBoundingBox().getCenter() : report.contacts().get(0).point();
        contactSound(p,v,at,soundForm==null?PowerForm.NONE:soundForm,
                tier.atLeast(ImpactTier.HEAVY),first,.84F,pitch,tier,false);
        if (action!=null && p!=null && AnimatedHurtBody.of(v)==null) {
            if (action.id.startsWith("dev_") || action==WeaponMove.BULLETDIVE_DROP)
                CombatImpactEffects.devastator(p,v,action,origin);
            else CombatImpactEffects.target(p,v,action,report,false);
        } else if(p!=null&&AnimatedHurtBody.of(v)==null)PlayerHitEffects.emit(p,v,
                tier.atLeast(ImpactTier.HEAVY)?com.codex.blacklight.infection.InfectedAttackStyle.CRUSH:com.codex.blacklight.infection.InfectedAttackStyle.TEAR,
                .5F*tier.effectScale,report);
        if(first&&p!=null&&effect!=null)PacketDistributor.sendToPlayer(p,new PhysicalFeedbackPayload(effect,tier.feedback));
    }
    /** Resolve the struck material once and soften multi-target cleave echoes. */
    private static void contactSound(ServerPlayer owner,LivingEntity victim,Vec3 at,PowerForm form,
                                     boolean heavy,boolean first,float gain,float pitch,
                                     ImpactTier tier,boolean chargedCrush) {
        var material=PlayerHitEffects.hardContactSound(victim,at);
        if(material!=null) {
            if(owner!=null)ContactAudio.shell(owner,form,at,material,heavy,first?gain:gain*.27F,pitch);
            else victim.level().playSound(null,at.x,at.y,at.z,material,SoundSource.PLAYERS,first?.72F:.30F,pitch);
        } else if(owner!=null) {
            if(first) {
                com.codex.blacklight.registry.ModWeaponSounds.play(owner,form,heavy?"heavy":"hit",at,gain,pitch);
            } else {
                com.codex.blacklight.registry.ModWeaponSounds.play(owner,form,"hit",at,gain*.23F,pitch*1.035F);
            }
        }
        // Those two banks already include the contact edge, load and recoil of the fist.
        // An additional crush here masked their different attacks on a fully charged hit.
        if(material==null && first && owner!=null && form!=PowerForm.HAMMERFISTS && form!=PowerForm.MUSCLE_MASS
                && (tier==ImpactTier.FINISHER || chargedCrush)) {
            String layer=switch(form){
                case BLADE -> "consume.slash";
                case CLAWS,WHIPFIST,TENDRILS -> "consume.tear";
                default -> "consume.crush";
            };
            com.codex.blacklight.registry.ModWeaponSounds.spatial(owner,layer,at,.23F,.985F);
        }
    }
    public static void apply(ServerPlayer p,LivingEntity v,WeaponMove move,Vec3 direction,boolean first){apply(p,v,move,direction,first,0F);}
    public static void apply(ServerPlayer p,LivingEntity v,WeaponMove move,Vec3 direction,boolean first,float charge) {
        apply(p,v,move,direction,first,charge,WeaponCutContact.Report.NONE);
    }
    public static void apply(ServerPlayer p,LivingEntity v,WeaponMove move,Vec3 direction,boolean first,float charge,WeaponCutContact.Report cut) {
        apply(p,v,move,direction,first,charge,cut,false);
    }
    static void apply(ServerPlayer p,LivingEntity v,WeaponMove move,Vec3 direction,boolean first,float charge,WeaponCutContact.Report cut,boolean fullyCharged) {
        apply(p,v,move,direction,first,charge,cut,fullyCharged,1);
    }
    static void apply(ServerPlayer p,LivingEntity v,WeaponMove move,Vec3 direction,boolean first,float charge,WeaponCutContact.Report cut,boolean fullyCharged,int beat) {
        // A confirmed ordinary hit still has impact feedback when no sharp face touched.
        // Keep that fallback separate from the report allowed to authorize dismemberment.
        var impact=cut;
        if(impact.contacts().isEmpty()){
            boolean aimed=move.form==PowerForm.HAMMERFISTS && !move.quake() || move.form==PowerForm.MUSCLE_MASS;
            impact=aimed?WeaponCutContact.aimedBlunt(p,v,direction):WeaponCutContact.impact(p,v,direction);
        }
        var profile=ImpactProfile.of(move);var tier=ImpactTier.of(move);
        boolean slam=profile.kind()==HitReaction.SLAM||move.quake();
        boolean heavy=profile.kind()!=HitReaction.STAGGER;
        double resistance=com.codex.blacklight.util.MathCompat.clamp(1-v.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE),0,1);
        double volume=v.getBbWidth()*v.getBbWidth()*v.getBbHeight();
        double mass=com.codex.blacklight.util.MathCompat.clamp(.8/Math.max(.6,volume),.08,1);
        // Large, resistant creatures flinch but are not tossed like a chicken.
        boolean canFall=profile.knockdown()&&resistance>.05&&volume<4;
        if(!canFall&&profile.knockdown())profile=new ImpactProfile(HitReaction.HEAVY,ImpactProfile.BODY,12,profile.push(),0,false);
        // Hunter flinches are bounded by ImpactControl's cooldown. Blocking the
        // entire committed attack here bypassed both light flinches and heavy control.
        boolean protectedAttack=v instanceof com.codex.blacklight.entity.BlacklightHive||v.isAlive()&&v instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&host.giantBoss();
        boolean controlled=false;
        float travelYaw=v instanceof ServerPlayer?PlayerContact.travelYaw(direction.x,direction.z,p.getYRot()):p.getYRot();
        if(!protectedAttack&&ImpactControl.begin(v,profile,travelYaw)){controlled=true;
            double force=profile.push()*(volume<4?tier.force:1)*mass*resistance;
            // Tier lift pops ordinary bodies; massive ones stay grounded under the same hit.
            double lift=profile.lift()<0?profile.lift():profile.lift()+(volume<4?tier.lift:0);
            double vertical=lift==0?Math.max(0,Math.min(v.getDeltaMovement().y,.12)):lift*mass*resistance;
            Vec3 inherited=v.isDeadOrDying()?HitStop.launchVelocity(v):Vec3.ZERO;
            v.setDeltaMovement(new Vec3(direction.x*force,vertical,direction.z*force).add(inherited));
            if(vertical>0)v.setOnGround(false);
            if(v instanceof ServerPlayer player)PlayerContact.launched(player);
            v.hurtMarked=true;
            if(v instanceof Mob mob){mob.getNavigation().stop();mob.setXxa(0);mob.setZza(0);}
            // Every struck victim reacts; only attacker sound/camera is limited to the first.
            if(v.isAlive())HitStop.victim(v,tier.hitstop);
        }
        HeavyBlow.apply(p,v,move,tier,charge,direction,controlled,first);
        boolean waist=WeaponCutContact.waistFinisher(move,v) && !impact.contacts().isEmpty();
        if(waist)cut=WeaponCutContact.waistSection(v,impact,direction);
        WeaponDismemberment.weapon(v,cut);
        boolean sharp=move.form==PowerForm.BLADE||move.form==PowerForm.CLAWS||move.form==PowerForm.TENDRILS
                ||move.form==PowerForm.WHIPFIST&&WeaponCutContact.contactKind(move)!=WeaponCutContact.Kind.BLUNT;
        if(sharp&&v.isDeadOrDying()&&!v.isRemoved()&&ModAttachments.available(v)&&RagdollImpact.supportedBody(v)){
            // Capture connected skin once, including blade-back contacts before an edge crosses it.
            // This adapter flag does not sever anything; only confirmed planes may do that.
            com.codex.blacklight.registry.ModAttachments.setData(v,ModAttachments.DISMEMBER,com.codex.blacklight.registry.ModAttachments.getData(v, ModAttachments.DISMEMBER)|WeaponDismemberment.MESH_CUT);
        }
        if(controlled||!v.isAlive()||!impact.contacts().isEmpty()){
            // Light cuts retain directional flinch; heavy cuts and lethal hits take over the body.
            int physicalTicks=!v.isAlive()?60:canFall?profile.stun():8;
            var launch=HitStop.launchVelocity(v);
            var style=v.isDeadOrDying() && RagdollImpact.supportedBody(v) && !CombatTargeting.anchoredBody(v)
                    ?FatalWeaponImpact.forStrike(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower(),move):null;
            if(style==FatalWeaponImpact.MUSCLE && fullyCharged && PlayerHitEffects.fleshBody(v)
                    && !impact.contacts().isEmpty() && !PlayerHitEffects.metalAt(v,impact.contacts().get(0).point()))
                style=FatalWeaponImpact.MUSCLE_BURST;
            if(style==FatalWeaponImpact.HAMMER_BREAK && move==WeaponMove.HAMMER_DROP && PlayerHitEffects.fleshBody(v)
                    && volume<=4 && !impact.contacts().isEmpty() && !PlayerHitEffects.metalAt(v,impact.contacts().get(0).point()))
                style=FatalWeaponImpact.HAMMER_PULP;
            if(style==FatalWeaponImpact.HAMMER_BREAK && (HammerQuakeContact.owns(move)||move.hammerComboSlam()))
                style=impact.contacts().stream().anyMatch(hit->hit.edge().equals("hammer-floor-press"))
                        ?FatalWeaponImpact.HAMMER_PRESS:FatalWeaponImpact.HAMMER;
            if(style!=null){
                var travel=style==FatalWeaponImpact.WHIP && !impact.contacts().isEmpty()?impact.direction():direction;
                launch=style.launch(launch,travel,mass*resistance*tier.force,profile.motion()==ImpactProfile.UP,profile.lift()<0||style==FatalWeaponImpact.HAMMER_PRESS||style==FatalWeaponImpact.HAMMER_PULP);
            }
            int motion=style==null?profile.motion():style.motion;
            if(v.isAlive() && controlled && canFall && move.form==PowerForm.HAMMERFISTS && !move.quake())
                motion=ImpactProfile.HAMMER_BUCKLE;
            RagdollImpact.send(v,motion,physicalTicks,sharp,waist?launch.scale(.48):launch,waist?cut:impact,tier.hitstop);
        }
        boolean blade=move.form==PowerForm.BLADE;
        if(AnimatedHurtBody.of(v)==null)CombatImpactEffects.target(p,v,move,impact,fullyCharged);
        var soundPoint = impact.contacts().isEmpty() ? v.getBoundingBox().getCenter() : impact.contacts().get(0).point();
        if (v instanceof AnimatedHurtBody animated && animated.animatedHurtBody()) soundPoint = animated.incomingPoint();
        var activeForm = com.codex.blacklight.registry.ModWeaponSounds.equipped(p);
        var form = com.codex.blacklight.registry.ModWeaponSounds.forMove(activeForm, move);
        boolean chargedCrush = fullyCharged && (form == PowerForm.MUSCLE_MASS || form == PowerForm.HAMMERFISTS);
        boolean solidHit = !move.lightLash() && (tier.atLeast(ImpactTier.HEAVY) || heavy || slam || chargedCrush);
        float pitch = switch (tier) { case LIGHT -> 1.055F; case MEDIUM -> 1F; case HEAVY -> .975F; case FINISHER -> .935F; };
        if (chargedCrush) pitch = Math.min(pitch, .92F);
        float energy=1;
        if(!impact.contacts().isEmpty()){
            var primary=impact.contacts().get(0);
            energy=ContactResponse.bodyGain(primary.travel(),primary.normal(),charge);
        }
        if (first && move==WeaponMove.AIR_AUTO4 && PlayerHitEffects.hardContactSound(v,soundPoint)==null)
            com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"move.air_slam",soundPoint,.93F*energy,pitch);
        else contactSound(p,v,soundPoint,form,solidHit,first,(solidHit?.88F:.74F)*energy,pitch,tier,chargedCrush);
        if(first && (move==WeaponMove.AIR_KICK || move==WeaponMove.CLAW_POUNCE || move.divingStrike() || move.uncharged()==WeaponMove.WHIP_AIR || move==WeaponMove.TENDRIL_AIR_WEB)
                && PlayerHitEffects.hardContactSound(v,soundPoint)==null){
            var cue=switch(form){
                case BLADE -> com.codex.blacklight.infection.InfectedSoundCue.PIERCE;
                case CLAWS,WHIPFIST,TENDRILS -> com.codex.blacklight.infection.InfectedSoundCue.TEAR;
                default -> com.codex.blacklight.infection.InfectedSoundCue.CRUSH;
            };
            com.codex.blacklight.registry.ModInfectedSounds.play(v,cue,soundPoint);
        }
        if(first && !move.groundSpike()){
            var cue=feedbackPayload(activeForm,move,tier,slam,fullyCharged);
            var payload=new PhysicalFeedbackPayload(cue.effect(),CombatCadence.strength(form,cue.intensity(),beat));
            PacketDistributor.sendToPlayer(p,payload);
        }
    }

    static PhysicalFeedbackPayload feedbackPayload(PowerForm activeForm,WeaponMove move,ImpactTier tier,boolean slam,boolean fullyCharged){
        var base=move.uncharged();
        if(base==WeaponMove.MUSCLE_UPPERCUT||base==WeaponMove.COMBO_FLOAT)
            return new PhysicalFeedbackPayload(PhysicalFeedbackPayload.Effect.UPPERCUT_LAUNCH,Math.max(tier.feedback,1.12F));
        if(move.form==PowerForm.BLADE){
            var effect=BladeEffects.heavy(move)?PhysicalFeedbackPayload.Effect.BLADE_HEAVY
                    :move==WeaponMove.BLADE_RETURN||move==WeaponMove.BLADE_COMBO_C2?PhysicalFeedbackPayload.Effect.BLADE_RETURN
                    :PhysicalFeedbackPayload.Effect.BLADE_CUT;
            if(tier.atLeast(ImpactTier.HEAVY)&&effect!=PhysicalFeedbackPayload.Effect.BLADE_HEAVY)
                effect=PhysicalFeedbackPayload.Effect.BLADE_HEAVY;
            float strength=Math.max(tier.feedback,BladeEffects.heavy(move)?1.05F:.5F)+(fullyCharged?.18F:0F);
            return new PhysicalFeedbackPayload(effect,strength);
        }
        if(move.form==PowerForm.HAMMERFISTS||slam||move.quake()||move==WeaponMove.AIR_AUTO4){
            boolean groundSlam=slam||move.quake()||move==WeaponMove.HAMMER_DROP||move==WeaponMove.HAMMER_RAM
                    ||move==WeaponMove.AIR_AUTO4||move==WeaponMove.COMBO_AXE||move==WeaponMove.COMBO_AXE_HANDLE;
            var effect=groundSlam?PhysicalFeedbackPayload.Effect.HAMMER_SLAM:PhysicalFeedbackPayload.Effect.HAMMER_IMPACT;
            float strength=tier.feedback+(fullyCharged?.22F:0F)+(base==WeaponMove.HAMMER_HOOK||base==WeaponMove.HAMMER_COMBO_D?.08F:0F);
            return new PhysicalFeedbackPayload(effect,strength);
        }
        if(move.form==PowerForm.WHIPFIST){
            var effect=base==WeaponMove.WHIP_RETURN?PhysicalFeedbackPayload.Effect.WHIP_RETURN_SNAP:PhysicalFeedbackPayload.Effect.WHIP_SNAP;
            return new PhysicalFeedbackPayload(effect,tier.feedback+(fullyCharged?.15F:0F));
        }
        if(move.form==PowerForm.TENDRILS){
            var effect=base==WeaponMove.TENDRIL_SLASH_2?PhysicalFeedbackPayload.Effect.WHIP_RETURN_SNAP
                    :base==WeaponMove.TENDRIL_SLASH_1?PhysicalFeedbackPayload.Effect.WHIP_SNAP
                    :PhysicalFeedbackPayload.Effect.CLAW_HEAVY;
            return new PhysicalFeedbackPayload(effect,tier.feedback+(fullyCharged?.18F:0F));
        }
        if(move.form==PowerForm.CLAWS){
            var effect=base==WeaponMove.CLAW_AUTO2?PhysicalFeedbackPayload.Effect.CLAW_RETURN
                    :tier.atLeast(ImpactTier.HEAVY)||move==WeaponMove.CLAW_POUNCE?PhysicalFeedbackPayload.Effect.CLAW_HEAVY
                    :PhysicalFeedbackPayload.Effect.CLAW_HIT;
            return new PhysicalFeedbackPayload(effect,tier.feedback+(fullyCharged?.15F:0F));
        }
        if(base==WeaponMove.COMBO_BACKHAND||base==WeaponMove.COMBO_SPIN_LEFT)
            return new PhysicalFeedbackPayload(PhysicalFeedbackPayload.Effect.CLAW_RETURN,tier.feedback);
        var effect=activeForm==PowerForm.CLAWS&&tier.atLeast(ImpactTier.HEAVY)?PhysicalFeedbackPayload.Effect.CLAW_HEAVY
                :PhysicalFeedbackPayload.Effect.MUSCLE_IMPACT;
        return new PhysicalFeedbackPayload(effect,tier.feedback+(fullyCharged?.18F:0F));
    }
}
