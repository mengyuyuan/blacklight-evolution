package com.codex.blacklight.combat;

import com.codex.blacklight.network.*;
import com.codex.blacklight.registry.ModParticles;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.core.particles.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import com.codex.blacklight.forge.PacketDistributor;

/** Different cues for a swing, a solid ground contact, and a successful body hit. */
public final class CombatImpactEffects {
    private CombatImpactEffects(){}
    // The arm accelerates before the hit check. Use the individual stroke id:
    // a combo can have several swings while sharing one damage ledger.
    static int audibleStroke(WeaponMove move, int tick) {
        int lead = move.form == PowerForm.BLADE ? 2 : 1;
        for (int i=0; i<=lead; i++) {
            int stroke=move.cutIndex(tick+i);
            if (stroke>=0) return stroke;
        }
        return -1;
    }

    public static void swing(ServerPlayer p,WeaponMove move,Vec3 forward){
        var form = com.codex.blacklight.registry.ModWeaponSounds.forMove(p,move);
        // The pass belongs at the weapon, not underneath the listener's feet.
        var origin=p.getEyePosition().add(0,-.27,0).add(forward.normalize().scale(.56));
        float pitch=WeaponImpact.finisher(move) ? (form==PowerForm.BLADE?.97F:.92F) : 1F;
        if (move.airCombo()) {
            float speed = switch(move) {
                case AIR_AUTO1 -> 1.12F;
                case AIR_AUTO2 -> 1.04F;
                case AIR_AUTO3 -> .97F;
                default -> .85F;
            };
            com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"move.air_pass",origin,.72F,speed);
        } else com.codex.blacklight.registry.ModWeaponSounds.play(p,form,"swing",origin,.75F,pitch);
    }
    static void touchdown(ServerPlayer p,WeaponMove move,Vec3 at,float scale) {
        if(!AirDescent.owns(move))return;
        float power=net.minecraft.util.Mth.clamp(scale,1F,1.85F);
        com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"impact.touchdown",at,
                .75F+.30F*(power-1F),(move==WeaponMove.BLADE_DIVE?1.105F:.98F)-.125F*(power-1F));
    }

    public static boolean ground(ServerPlayer p,WeaponMove move,Vec3 forward){return ground(p,move,forward,1F);}
    public static boolean ground(ServerPlayer p,WeaponMove move,Vec3 forward,float heightScale){
        if(!p.onGround())return false;
        if(move==WeaponMove.BLADE_DIVE)return BladeEffects.ground(p,heightScale);
        var level=p.serverLevel();var center=p.position().add(forward.scale(move.quake()?0:1.05));
        var hit=level.clip(new ClipContext(center.add(0,.9,0),center.add(0,-1.2,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p));
        return ground(p,move,hit,heightScale);
    }
    /** The physical fist sweep supplies its actual block surface, including slabs and slopes. */
    public static boolean ground(ServerPlayer p,WeaponMove move,BlockHitResult hit){return ground(p,move,hit,1F);}
    public static boolean ground(ServerPlayer p,WeaponMove move,BlockHitResult hit,float heightScale){
        if(hit.getType()!=HitResult.Type.BLOCK||hit.getDirection()!=net.minecraft.core.Direction.UP)return false;
        float scale=net.minecraft.util.Mth.clamp(heightScale,1F,1.85F);
        var level=p.serverLevel();var center=hit.getLocation();float radius=(float)((move.quake()?AttackReach.reach(p,move):(move==move.uncharged()?1.65:2.2)*AttackReach.scale(p))*(1F+(scale-1F)*.3F));
        if(!TerrainImpactEffects.emitWeapon(p,hit,radius,move))return false;
        hammerEmitters(p,move,center,radius,scale);
        var form = com.codex.blacklight.registry.ModWeaponSounds.forMove(p,move);
        boolean hammer = form == PowerForm.HAMMERFISTS;
        float pitch = Math.max(.70F,(hammer?.92F:1F)-(scale-1F)*.16F);
        float volume = Math.min(1.25F,(move.quake()?.90F:1F)*Math.max(1F,scale*.85F));
        boolean audible=WeaponCombatSystem.audibleFloor(p,move);
        if(audible) {
            TerrainImpactEffects.weaponGroundSound(p,form,hit,AirDescent.owns(move)?volume*.69F:volume,pitch);
            touchdown(p,move,center,scale);
        }
        var feedback=move.quake()?PhysicalFeedbackPayload.Effect.GROUND_SPIKE
                :hammer?PhysicalFeedbackPayload.Effect.HAMMER_SLAM:PhysicalFeedbackPayload.Effect.CLAW_HEAVY;
        float intensity=Math.min(1.65F,(move.quake()?1F:hammer?.52F:.42F)*scale);
        // Devastator contact feedback is sent once by the first confirmed target, not the cast.
        if(audible&&!move.id.startsWith("dev_"))WeaponCombatSystem.feedback(p,move,new PhysicalFeedbackPayload(feedback,intensity));
        return true;
    }
    private static void hammerEmitters(ServerPlayer p,WeaponMove move,Vec3 center,float radius,float heightScale) {
        if (!HammerQuakeContact.owns(move) && move!=WeaponMove.HAMMER_DROP && move!=WeaponMove.AIR_GROUND_POUND && !move.hammerComboSlam()) return;
        var level=p.serverLevel();
        double y=center.y+.12;
        // shockWave001 combines distortion and dust. The existing terrain ripple
        // supplies the distortion at this same contact; sample its dust around it.
        int ring=heightScale>=1.2F?12:8;
        for (int i=0;i<ring;i++) {
            double angle=i*(Math.PI*2/ring), dx=Math.cos(angle), dz=Math.sin(angle);
            double distance=Math.min(radius*.22,.8)*Math.max(1F,heightScale*.85F);
            level.sendParticles(ModParticles.HAMMER_WAVE_DUST.get(),center.x+dx*distance,y,center.z+dz*distance,
                    0,dx*.14*heightScale,0,dz*.14*heightScale,1);
        }
        boolean drop=move==WeaponMove.HAMMER_DROP || move==WeaponMove.AIR_GROUND_POUND || move.hammerComboSlam();
        if (move==WeaponMove.HAMMER_QUAKE) return;
        int delay=drop && move==move.uncharged()?0:1;
        level.sendParticles(ModParticles.HAMMER_FIRE.get(),center.x,y+.1,center.z,0,delay,0,0,1);
        level.sendParticles(ModParticles.HAMMER_BURST_DUST.get(),center.x,y,center.z,heightScale>=1.2F?8:4,.35*heightScale,.05,.35*heightScale,.07*heightScale);
        level.sendParticles(ModParticles.HAMMER_DIRT.get(),center.x,y,center.z,5,.35,.09,.35,.09);
        if (move==WeaponMove.HAMMER_COMBO_SPECIAL_CHARGED || heightScale>=1.2F)
            level.sendParticles(ModParticles.HAMMER_DEBRIS.get(),center.x,y,center.z,4,.3,.1,.3,.14);
    }

    private static void groundSpike(ServerPlayer player, LivingEntity victim, boolean graveyard) {
        var box=victim.getBoundingBox();
        var radial=ImpactTransfer.flat(victim.position().subtract(player.position()),player.getLookAngle());
        // The exit of the shaft is visible above the body. A spray at the buried
        // root was hidden by both the ground and the victim, particularly on kills.
        var exit=box.getCenter().add(0,box.getYsize()*.47,0);
        var axis=radial.scale(.27).add(0,1,0);
        PlayerHitEffects.surface(player,victim,com.codex.blacklight.infection.InfectedAttackStyle.PIERCE,
                graveyard ? 1.46F : 1.21F,FleshStrike.CLAW,false,exit,axis,0);
    }

    public static void devastator(ServerPlayer p,LivingEntity victim,WeaponMove move,Vec3 origin) {
        if (AnimatedHurtBody.of(victim)!=null) return;
        var box=victim.getBoundingBox();
        var center=box.getCenter();
        int kind=DevastatorSystem.kind(move);
        if(kind==0){groundSpike(p,victim,true);return;}
        Vec3 from=origin;
        Vec3 axis=center.subtract(from).normalize();
        var entry=box.clip(from,center).orElse(CombatTargeting.closestPoint(from,victim));
        var style=switch(kind) {
            case 1 -> com.codex.blacklight.infection.InfectedAttackStyle.WHIP;
            case 2 -> com.codex.blacklight.infection.InfectedAttackStyle.BURST;
            default -> com.codex.blacklight.infection.InfectedAttackStyle.CRUSH;
        };
        PlayerHitEffects.surface(p,victim,style,1.42F,FleshStrike.GENERIC,false,entry,axis.scale(-1),0);
    }
    public static void target(ServerPlayer p,LivingEntity v,WeaponMove move){
        target(p,v,move,WeaponCutContact.Report.NONE,false);
    }
    public static void target(ServerPlayer p,LivingEntity v,WeaponMove move,WeaponCutContact.Report contact){
        target(p,v,move,contact,false);
    }
    public static void target(ServerPlayer p,LivingEntity v,WeaponMove move,WeaponCutContact.Report contact,boolean fullyCharged){
        if(move.groundSpike()){groundSpike(p,v,false);return;}
        var strike=FleshStrike.of(ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower(),move);
        if ((move.form==PowerForm.CLAWS || move.form==PowerForm.BLADE)
                && !contact.contacts().isEmpty() && !StrikeAudio.cutting(contact)) strike=FleshStrike.FIST;
        float size=switch(strike){
            case FIST -> .66F;
            case LASH -> .6F;
            case HAMMER -> .8F;
            case MUSCLE -> .7F;
            case EDGE -> .76F;
            case CLAW -> .62F;
            default -> .5F;
        };
        var kind=contact.kind();
        if((contact.contacts().isEmpty() || kind==WeaponCutContact.Kind.NONE && (move.aerial() || move.form==PowerForm.TENDRILS))&&(strike==FleshStrike.EDGE||strike==FleshStrike.CLAW||strike==FleshStrike.LASH))
            kind=move==WeaponMove.BLADE_DIVE?WeaponCutContact.Kind.PUNCTURE:WeaponCutContact.contactKind(move);
        PlayerHitEffects.emit(p,v,strike.style(kind),size*ImpactTier.of(move).effectScale,contact,strike,fullyCharged,move);
    }
}
