package com.codex.blacklight.combat;

import com.codex.blacklight.firearms.WeaponDefinition;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModWeaponSounds;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import java.util.WeakHashMap;
import static com.codex.blacklight.combat.ContactResponse.*;

/** Spatial one-shots from confirmed server contacts. Never perform a new attack, load a chunk
 * or modify a velocity to recover a sound. Each clip already contains tool and surface. */
public final class ContactAudio {
    private ContactAudio() {}

    private static void play(Entity actor,Vec3 point,Response response,SoundEvent fallback) {
        if(response==null||response.gain()<=.001F||!(actor.level() instanceof ServerLevel level))return;
        var sound=response.key().isEmpty()?fallback:ModWeaponSounds.event(response.key());
        if(sound==null)sound=fallback;
        if(sound==null)return;
        level.playSound(null,point.x,point.y,point.z,sound,
                actor instanceof ServerPlayer?SoundSource.PLAYERS:SoundSource.HOSTILE,
                response.gain(),response.pitch());
    }
    public static void terrain(Entity actor,PowerForm form,BlockHitResult hit,Vec3 velocity,
                                double effort,double gain,double pitch,boolean slam){
        surface(actor,tool(form),hit,velocity,effort,gain,pitch,slam);
    }
    private static void surface(Entity actor,String tool,BlockHitResult hit,Vec3 velocity,
                                double effort,double gain,double pitch,boolean slam) {
        if(!(actor.level() instanceof ServerLevel level)||hit.getType()!=HitResult.Type.BLOCK)return;
        var pos=hit.getBlockPos();
        if(!level.hasChunkAt(pos))return;
        var state=level.getBlockState(pos);
        if(state.isAir())return;
        var sound=state.getSoundType(level,pos,actor);
        var id=BuiltInRegistries.SOUND_EVENT.getKey(sound.getHitSound());
        Surface type=id==null||!"minecraft".equals(id.getNamespace())?Surface.CUSTOM:material(id.getPath());
        // Leaves and turf share the grass hit event. Respect the actual leaf tag.
        if(type==Surface.EARTH&&state.is(net.minecraft.tags.BlockTags.LEAVES))type=Surface.SOFT;
        var n=Vec3.atLowerCornerOf(hit.getDirection().getNormal());
        var response=block(tool,type,velocity,n,effort,gain*sound.getVolume(),pitch*materialRate(type,sound.getPitch()),slam);
        play(actor,hit.getLocation().add(n.scale(.036)),response,sound.getHitSound());
    }
    static void landing(ServerPlayer owner,PowerForm form,BlockHitResult hit,float gain,float pitch) {
        // At touchdown the physics engine may already have zeroed vertical motion.
        // The move's height-scaled gain and pitch still carry its incoming energy.
        terrain(owner,form,hit,new Vec3(0,-1.22,0),1.42,gain,pitch,true);
    }
    // Native armor resonates independently of the weapon, payload and break material.
    static String plateCue(HullImpact impact) {
        return switch (impact) {
            case HAMMER,BLAST -> "impact.ram";
            case CLAWS,SPIKE -> "impact.gouge";
            case BLADE,WHIP -> "impact.shear";
            case THROWN_BLOCK -> "impact.stone";
            case THROWN_BODY -> "impact.body";
            case FIST,MUSCLE,TENDRILS -> "impact.knuckle";
        };
    }

    private static void armor(ServerPlayer p,HullImpact tool,Vec3 at,float force,boolean first,boolean aircraft,boolean finisher) {
        float energy=Math.min(1.7F,Math.max(.42F,force));
        float rate=switch(tool) {
            case HAMMER,THROWN_BLOCK -> .95F;
            case MUSCLE -> .81F;
            case TENDRILS,THROWN_BODY -> .92F;
            case CLAWS,WHIP -> 1.12F;
            case SPIKE,BLAST -> .84F;
            default -> 1.03F;
        };
        rate+=(aircraft?.075F:0F)+.054F*(1-energy)+(p.getRandom().nextFloat()-.5F)*.094F;
        float gain=first?Math.min(1.14F,.75F+energy*.24F):.44F;
        ModWeaponSounds.spatial(p,finisher?"impact.ram":plateCue(tool),at,gain,finisher?.91F*rate:rate);
        if(tool==HullImpact.THROWN_BODY)
            ModWeaponSounds.spatial(p,"consume.body_land_metal",at,.55F*gain,.97F);
        // A thrown block already emits its actual material's break sound at this contact.
    }

    static void hull(ServerPlayer player,Entity hull,HullImpact impact,Vec3 at,Vec3 normal,Vec3 travel,
                     float force,boolean first,float pitch,boolean timber,boolean finisher){
        boolean aircraft=hull instanceof com.codex.blacklight.entity.BlackwatchHelicopter;
        boolean nativeArmor=aircraft||hull instanceof com.codex.blacklight.entity.MilitaryVehicle;
        if(nativeArmor){
            armor(player,impact,at,force,first,aircraft,finisher);
            if(impact.thrown())return;
        }
        String tool=switch(impact){
            case CLAWS,SPIKE -> "claws";
            case WHIP -> "whipfist";
            case HAMMER,BLAST,THROWN_BLOCK -> "hammerfists";
            case BLADE -> "blade";
            case TENDRILS -> "tendrils";
            case MUSCLE,THROWN_BODY -> "muscle_mass";
            case FIST -> "none";
        };
        // A cut may reach the back face of a plate. Keep slide speed, orient the
        // surface toward the incoming edge, and use the same force as the dent.
        Vec3 direction=travel.lengthSqr()>1.e-6?travel.normalize():normal.scale(-1);
        if(direction.dot(normal)>0)normal=normal.scale(-1);
        var response=block(tool,timber?Surface.WOOD:Surface.METAL,direction,normal,force,
                Math.min(1.32,force)*(first?1.12:.35)*(nativeArmor?.47:1),.83+.17*pitch,false);
        play(player,at,response,timber?SoundEvents.WOOD_HIT:SoundEvents.METAL_HIT);
    }

    static Surface bodySurface(SoundEvent hard) {
        if(hard==null)return Surface.FLESH;
        if(hard==SoundEvents.BONE_BLOCK_HIT)return Surface.BONE;
        if(hard==SoundEvents.SNOW_HIT)return Surface.SOFT;
        return Surface.METAL;
    }
    static boolean shell(ServerPlayer owner,PowerForm form,Vec3 point,SoundEvent hard,boolean heavy,float gain,float pitch) {
        if(hard==null)return false;
        var type=bodySurface(hard);
        // A plate, bare bone or packed snow must not also trigger a wet hit.
        play(owner,point,new Response("weapon."+tool(form)+"."+type.key,
                (float)bound(gain*(heavy?1.12:1)*type.transmission,0,1.05),
                (float)bound(pitch*(heavy?.946:1.012),.74,1.31)),hard);
        return true;
    }

    // These dash actions have a forward reach but no sampled weapon mesh. Test the
    // short forward segment only on the attack beat, never the floor while standing.
    static void bareClaws(ServerPlayer player,Vec3 forward,double range) {
        Vec3 flat=forward.multiply(1,0,1).normalize();
        if(flat.lengthSqr()<.5)return;
        var start=player.position().add(0,Math.min(1.02,player.getBbHeight()*.6),0);
        var end=start.add(flat.scale(range));
        if(!player.level().hasChunkAt(net.minecraft.core.BlockPos.containing(end)))return;
        var wall=player.level().clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        if(wall.getType()==HitResult.Type.BLOCK)terrain(player,PowerForm.CLAWS,wall,flat,1,.91,1,false);
    }

    // AI bullets share a local budget. Keep an isolated shooter's own shot audible,
    // avoid broadcasting hundreds of far-away impacts into a large battle.
    private static final WeakHashMap<ServerLevel,Burst> BURSTS=new WeakHashMap<>();
    static final class Burst {
        private final long[] cells=new long[32];
        private long tick=Long.MIN_VALUE;
        private int count;
        boolean allow(long now,long cell) {
            if(now!=tick){count=0;tick=now;}
            if(count>=cells.length)return false;
            for(int i=0;i<count;i++)if(cells[i]==cell)return false;
            cells[count++]=cell;
            return true;
        }
    }
    private static boolean audible(LivingEntity owner,Vec3 point,boolean local) {
        if(!(owner.level() instanceof ServerLevel level)||!Double.isFinite(point.lengthSqr()))return false;
        if(local||owner instanceof ServerPlayer)return true;
        if(level.getNearestPlayer(point.x,point.y,point.z,25,false)==null)return false;
        long cell=net.minecraft.core.BlockPos.asLong((int)Math.floor(point.x/4),(int)Math.floor(point.y/4),(int)Math.floor(point.z/4));
        return BURSTS.computeIfAbsent(level,k->new Burst()).allow(level.getGameTime(),cell);
    }
    static double power(WeaponDefinition gun){return bound(.59+gun.damage()*.032,.68,1.9);}
    public static void bulletBlock(LivingEntity owner,WeaponDefinition gun,BlockHitResult hit,Vec3 direction) {
        if(gun.kind()!=WeaponDefinition.Kind.BULLET||hit.getType()!=HitResult.Type.BLOCK||!audible(owner,hit.getLocation(),false))return;
        double energy=power(gun);
        surface(owner,"round",hit,direction.normalize().scale(1.56),energy,
                (owner instanceof ServerPlayer?.96:.73)*Math.sqrt(energy),1.11-.09*energy,false);
    }
    public static void bulletBody(LivingEntity owner,WeaponDefinition gun,LivingEntity target,Vec3 at) {
        if(gun.kind()!=WeaponDefinition.Kind.BULLET||!audible(owner,at,target instanceof ServerPlayer))return;
        var hard=PlayerHitEffects.hardContactSound(target,at);
        var type=bodySurface(hard);
        double energy=power(gun);
        float gain=(float)bound((owner instanceof ServerPlayer?.81:.62)*Math.sqrt(energy)*type.transmission,.14,1.06);
        play(owner,at,new Response("weapon.round."+type.key,gain,(float)(1.13-.105*energy)),hard);
    }
}
