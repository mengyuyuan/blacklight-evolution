package com.codex.blacklight.registry;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.*;
import java.util.function.Supplier;

/** Authored mono cues, broadcast once from the server at the actual contact. */
public final class ModWeaponSounds {
    private static final DeferredRegister<SoundEvent> SOUNDS=DeferredRegister.create(Registries.SOUND_EVENT,"blacklight");
    private static final Map<String,Supplier<SoundEvent>> EVENTS=new HashMap<>();
    static {
        for(String form:List.of("none","claws","blade","hammerfists","whipfist","muscle_mass","tendrils"))
            registerWeaponCues(form,List.of("swing","hit","heavy","ground","morph"));
        registerWeaponCues("backspines",List.of("draw","swing","hit","heavy","ground","morph"));
        for(String tool:List.of("none","claws","blade","hammerfists","whipfist","muscle_mass","tendrils","backspines","round"))
            registerWeaponCues(tool,com.codex.blacklight.combat.ContactResponse.SOLIDS);
        registerWeaponCues("round",List.of("flesh"));
        for(String profile:List.of("edge","blunt"))
            registerWeaponCues(profile,com.codex.blacklight.combat.ContactResponse.GLANCING);
    }
    private static void registerWeaponCues(String form,List<String> cues){
        for(String cue:cues){
            String id="weapon."+form+"."+cue;
            EVENTS.put(id,SOUNDS.register(id,()->SoundEvent.createFixedRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",id),ImpactSoundRange.weapon(form,cue))));
        }
    }
    static {
        for (String cue:List.of("ram","shear","gouge","stone","body","descent","touchdown","knuckle")){
            String id="impact."+cue;
            float range=switch(cue) {
                case "ram", "touchdown" -> 50F;
                case "stone" -> 48F;
                case "shear" -> 43F;
                case "gouge" -> 39F;
                case "body" -> 41F;
                case "descent" -> 22F;
                default -> 38F;
            };
            EVENTS.put(id,SOUNDS.register(id,()->SoundEvent.createFixedRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",id),range)));
        }
        for (String group : List.of("consume","skill")) {
            var cues = group.equals("consume")
                    ? List.of("grip","pierce","cleave","tear","dent","crush","slash","absorb","finish")
                    : List.of("charge","groundspike","tendril","pain","dive");
            for (String cue : cues) {
                String id=group+"."+cue;
                EVENTS.put(id,SOUNDS.register(id,()->SoundEvent.createFixedRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",id),ImpactSoundRange.action(group))));
            }
        }
        for(String cue:List.of("body_land","body_land_stone","body_land_wood","body_land_soil","body_land_metal")){
            String id="consume."+cue;
            EVENTS.put(id,SOUNDS.register(id,()->SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",id))));
        }
        for(String cue:com.codex.blacklight.combat.ConsumeImpactKind.registeredCues()) {
            String id="consume."+cue;
            EVENTS.put(id,SOUNDS.register(id,()->SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",id))));
        }
        for(String id : List.of(
                "move.jump_ready", "move.jump", "move.dash", "move.wall_start",
                "move.wall_step", "move.vault", "move.glide", "move.sprint",
                "move.stride", "move.water", "move.brake", "move.collision",
                "move.land", "move.land_heavy", "move.land_crater", "move.wing_open",
                "move.wing_fold", "move.wing_flap", "move.wing_launch", "move.wing_boost",
                "move.wing_brake", "move.wing_sonic", "move.dive_start", "defense.shield.rebuild",
                "sense.open", "sense.close", "focus.lock", "focus.switch",
                "vehicle.boarding_grab", "vehicle.boarding_kick", "vehicle.boarding_ready",
                "move.air_pass", "move.air_slam", "move.air_chase")){
            EVENTS.put(id,SOUNDS.register(id,()->SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",id))));
        }
        for(String form:List.of("armor","shield"))
            for(String cue:List.of("deploy","retract","hit","heavy","deflect","break","parry")){
                if(form.equals("armor")&&(cue.equals("break")||cue.equals("parry")))continue;
                String id="defense."+form+"."+cue;
                EVENTS.put(id,SOUNDS.register(id,()->SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",id))));
            }
    }
    private static final Map<ServerPlayer,Long> DEFENSE_CONTACTS=new WeakHashMap<>();
    /** Shared gate prevents the projectile feedback and damage hooks sounding twice. */
    public static void defense(ServerPlayer player,PowerForm form,String cue,Vec3 at,float strength){
        if(form!=PowerForm.ARMOR&&form!=PowerForm.SHIELD)return;
        var sound=EVENTS.get("defense."+form.id()+"."+cue);if(sound==null)return;
        boolean contact=cue.equals("hit")||cue.equals("heavy")||cue.equals("deflect");
        if(contact){
            long now=player.level().getGameTime();Long previous=DEFENSE_CONTACTS.get(player);
            if(previous!=null&&now>=previous&&now-previous<3)return;
            DEFENSE_CONTACTS.put(player,now);
        }
        float force=Float.isFinite(strength)?Math.max(0,Math.min(1,strength)):0;
        // A confirmed parry must still be audible immediately after an ordinary block.
        float volume=cue.equals("parry") ? .70F+force*.13F : contact?.32F+force*.35F:.65F;
        player.level().playSound(null,at.x,at.y,at.z,sound.get(),SoundSource.PLAYERS,volume,
                (contact?1.12F-force*.22F:1F)*(.97F+player.getRandom().nextFloat()*.06F));
    }
    private ModWeaponSounds(){}
    public static void register(IEventBus bus){SOUNDS.register(bus);}
    /** Active equipped power form (for UI/haptics, not shared-move audio routing). */
    public static PowerForm equipped(ServerPlayer player){return player.getData(ModAttachments.PLAYER_STATE).getActivePower();}
    /** Resolve sound bank from the actual move so shared unarmed/kick/devastator actions never play Blade sounds. */
    public static PowerForm forMove(PowerForm equipped, com.codex.blacklight.combat.WeaponMove move) {
        return com.codex.blacklight.combat.WeaponMove.soundForm(equipped, move);
    }
    public static PowerForm forMove(ServerPlayer player, com.codex.blacklight.combat.WeaponMove move) {
        return forMove(equipped(player), move);
    }
    public static SoundEvent event(String id){
        var entry=EVENTS.get(id);return entry==null?null:entry.get();
    }
    public static void spatial(ServerPlayer player,String id,Vec3 at,float volume,float pitch){
        var sound=event(id);if(sound==null)return;
        player.level().playSound(null,at.x,at.y,at.z,sound,SoundSource.PLAYERS,volume,pitch);
    }
    public static void play(ServerPlayer player,PowerForm form,String cue,Vec3 at,float volume,float pitch){
        // Tendrils have dedicated contact cues. Avoid simultaneous lash, tear and special casts.
        var sound=EVENTS.get("weapon."+form.id()+"."+cue);
        if(sound==null)sound=EVENTS.get("weapon.none."+cue);
        if(sound==null)return;
        if(!cue.equals("morph"))volume=Math.min(1F,volume*1.21F);
        player.level().playSound(null,at.x,at.y,at.z,sound.get(),SoundSource.PLAYERS,volume,pitch*(.97F+player.getRandom().nextFloat()*.06F));
    }
}
