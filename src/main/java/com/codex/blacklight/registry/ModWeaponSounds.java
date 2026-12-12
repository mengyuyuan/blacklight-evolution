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
        for(String form:List.of("none","claws","blade","hammerfists","whipfist","muscle_mass"))
            registerWeaponCues(form,List.of("swing","hit","heavy","ground","morph"));
        registerWeaponCues("backspines",List.of("draw","swing","hit","heavy","ground","morph"));
    }
    private static void registerWeaponCues(String form,List<String> cues){
        for(String cue:cues){
            String id="weapon."+form+"."+cue;
            EVENTS.put(id,SOUNDS.register(id,()->SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",id))));
        }
    }
    static {
        for (String group : List.of("consume","skill")) {
            var cues = group.equals("consume")
                    ? List.of("grip","pierce","cleave","tear","dent","crush","slash","absorb","finish")
                    : List.of("charge","groundspike","tendril","pain","dive");
            for (String cue : cues) {
                String id=group+"."+cue;
                EVENTS.put(id,SOUNDS.register(id,()->SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",id))));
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
        for(String form:List.of("armor","shield"))
            for(String cue:List.of("deploy","retract","hit","heavy","deflect","break")){
                if(form.equals("armor")&&cue.equals("break"))continue;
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
        float volume=contact?.32F+force*.35F:.65F;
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
        if(form==PowerForm.TENDRILS){
            var tendril=EVENTS.get("skill.tendril");
            if(tendril!=null){
                float tendrilPitch=switch(cue){
                    case "swing" -> 1.24F;
                    case "hit" -> 1.02F;
                    case "heavy" -> 0.78F;
                    default -> 1.10F;
                };
                float tendrilGain=cue.equals("swing")?volume*0.72F:cue.equals("hit")?volume*0.85F:volume;
                player.level().playSound(null,at.x,at.y,at.z,tendril.get(),SoundSource.PLAYERS,
                        Math.min(1F,tendrilGain),tendrilPitch*(.97F+player.getRandom().nextFloat()*.06F));
            }
            if(cue.equals("hit")||cue.equals("heavy")){
                var tear=EVENTS.get("consume.tear");
                if(tear!=null)player.level().playSound(null,at.x,at.y,at.z,tear.get(),SoundSource.PLAYERS,
                        Math.min(1F,volume*0.52F),0.96F*(.97F+player.getRandom().nextFloat()*.06F));
            }
            form=PowerForm.WHIPFIST;
        }
        var sound=EVENTS.get("weapon."+form.id()+"."+cue);
        if(sound==null)sound=EVENTS.get("weapon.none."+cue);
        if(sound==null)return;
        if(!cue.equals("morph"))volume=Math.min(1F,volume*1.21F);
        player.level().playSound(null,at.x,at.y,at.z,sound.get(),SoundSource.PLAYERS,volume,pitch*(.97F+player.getRandom().nextFloat()*.06F));
    }
}
