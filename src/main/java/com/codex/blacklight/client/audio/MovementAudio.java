package com.codex.blacklight.client.audio;

import com.codex.blacklight.client.PresentationSettings;
import com.codex.blacklight.network.PhysicalFeedbackPayload;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ClipContext;
import com.codex.blacklight.combat.ContactResponse;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Local mix. The authoritative impact payload remains the only source of combat timing. */
public final class MovementAudio {
    private static Wind wind;
    private static ClientLevel scene;
    private static PowerForm form;
    private static float speed;
    private static long nextGround,nextHit,nextLoop,nextReflection;
    private static Echo echo;
    private record Echo(Vec3 at,long tick,float gain,float pitch){}
    private MovementAudio(){}

    private static SoundEvent voice(String id){
        return SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight","feel."+id));
    }

    private static final class Wind extends AbstractTickableSoundInstance {
        Wind(){
            super(voice("wind"),SoundSource.PLAYERS,SoundInstance.createUnseededRandom());
            relative=true;looping=true;attenuation=SoundInstance.Attenuation.NONE;
            tick();
        }
        @Override public void tick(){
            if(scene==null||speed<.012F||PresentationSettings.audio()==0){stop();return;}
            volume=.34F*speed*PresentationSettings.audio();
            pitch=.76F+.46F*speed;
        }
        void release(){stop();Minecraft.getInstance().getSoundManager().stop(this);}
    }
    public static void clear(){
        if(wind!=null)wind.release();
        wind=null;scene=null;form=null;speed=0;echo=null;
        nextGround=nextHit=nextLoop=nextReflection=0;
    }

    private static boolean ready(Minecraft mc){
        if(scene!=mc.level){clear();scene=mc.level;}
        return scene!=null&&mc.player!=null&&mc.player.isAlive()&&!mc.isPaused()&&PresentationSettings.audio()>0;
    }

    public static void tick(Minecraft mc,boolean active,PowerForm current){
        if(!ready(mc)){
            if(!mc.isPaused())clear();
            return;
        }
        var player=mc.player;
        long now=scene.getGameTime();
        if(echo!=null&&now>=echo.tick){
            if(now-echo.tick<=2)play(echo.at,"return",echo.gain,echo.pitch);
            echo=null;
        }
        boolean enabled=active&&!player.isSilent()&&!player.isPassenger();
        if(enabled&&form!=null&&form!=current){
            float pitch=AudioDynamics.pitch(current);
            if(pitch>0)play(player.position(),"sinew",.34F,pitch);
        }
        form=enabled?current:null;
        var v=player.getDeltaMovement();
        float goal=enabled&&!player.isInWaterOrBubble()?AudioDynamics.wind(v.horizontalDistance(),-v.y):0;
        speed=AudioDynamics.follow(speed,goal);
        var manager=mc.getSoundManager();
        if(speed<.012F){
            if(wind!=null)wind.release();
            wind=null;nextLoop=0;
        }else if(now>=nextLoop&&(wind==null||wind.isStopped()||!manager.isActive(wind))){
            if(wind!=null)wind.release();
            wind=new Wind();
            manager.play(wind);
            nextLoop=now+20;
        }
    }

    public static void contact(PhysicalFeedbackPayload hit){
        var mc=Minecraft.getInstance();
        if(!ready(mc)||mc.player.isSilent()||scene.getGameTime()<nextHit||hit.intensity()<=0)return;
        float pitch=switch(hit.effect()){
            case HAMMER_SLAM, GROUND_SPIKE, DEVASTATING_LANDING -> .73F;
            case HAMMER_IMPACT, MUSCLE_IMPACT, UPPERCUT_LAUNCH -> .91F;
            // Blade and claw contacts already carry their own body layer. The
            // same camera cues are also used for casts with no struck target.
            case BOSS_BREAK, SHIELD_PARRY -> 1.16F;
            default -> 0;
        };
        if(pitch<=0)return;
        // The camera feedback also accompanies a downpunch that stopped against
        // a wall or a receiver. Its decal isn't a second collision at the feet.
        if(hit.effect()==PhysicalFeedbackPayload.Effect.HAMMER_SLAM ||
                hit.effect()==PhysicalFeedbackPayload.Effect.GROUND_SPIKE ||
                hit.effect()==PhysicalFeedbackPayload.Effect.DEVASTATING_LANDING) {
            var move=mc.player.getData(ModAttachments.WEAPON_VISUAL).spec();
            if(move!=null&&(move==com.codex.blacklight.combat.WeaponMove.BULLETDIVE_DROP||move.form==PowerForm.HAMMERFISTS||move.quake()))return;
        }
        thump(mc.player.position(),Math.min(.39F,.32F*hit.intensity()),pitch);
    }

    public static void ground(double x,double y,double z,float radius){
        var mc=Minecraft.getInstance();
        if(!ready(mc)||!Double.isFinite(x+y+z+radius)||radius<1.1||mc.player.distanceToSqr(x,y,z)>18*18)return;
        long now=scene.getGameTime();
        if(now<nextGround)return;
        nextGround=now+3;
        Vec3 at=new Vec3(x,y,z);
        var ray=scene.clip(new ClipContext(at.add(0,.99,0),at.add(0,-1.2,0),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,mc.player));
        if(ray.getType()!=HitResult.Type.BLOCK)return;
        BlockPos pos=ray.getBlockPos();
        var block=scene.getBlockState(pos);
        var type=block.getSoundType(scene,pos,mc.player);
        boolean water=block.getFluidState().is(FluidTags.WATER);
        var id=BuiltInRegistries.SOUND_EVENT.getKey(type.getHitSound());
        var surface=id!=null&&"minecraft".equals(id.getNamespace())
                ?ContactResponse.material(id.getPath()):ContactResponse.Surface.CUSTOM;
        String grain=AudioDynamics.groundVoice(water,block.is(BlockTags.DIRT),surface);
        float gain=Math.min(.69F,.26F+.082F*radius);
        float rate=1.02F+scene.random.nextFloat()*.09F-.058F*Math.min(5,radius);
        var sound=grain.isEmpty()?type.getHitSound():SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",grain));
        scene.playLocalSound(x,y,z,sound,SoundSource.PLAYERS,gain*PresentationSettings.audio(),
                grain.isEmpty()?rate*type.getPitch():rate,false);
        if(now>=nextHit)thump(at,gain*(water?.38F:.82F),1.10F-.062F*Math.min(6,radius));
    }

    private static void thump(Vec3 at,float gain,float pitch){
        long now=scene.getGameTime();
        nextHit=now+3;
        play(at,"weight",gain,pitch);
        if(now<nextReflection||gain<.24F)return;
        nextReflection=now+6;
        // Probe at most four directions every six ticks. One delayed return per contact cluster.
        Vec3 from=at.add(0,1.05,0),nearest=null;
        int walls=0;
        double distance=14;
        for(int i=0;i<4;i++){
            Vec3 to=from.add(i==0?12:i==1?-12:0,0,i==2?12:i==3?-12:0);
            var hit=scene.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,Minecraft.getInstance().player));
            if(hit.getType()!=HitResult.Type.BLOCK)continue;
            walls++;
            double d=from.distanceTo(hit.getLocation());
            if(d<distance){distance=d;nearest=hit.getLocation();}
        }
        if(nearest!=null)echo=new Echo(nearest,now+1+Math.round(distance*.18),gain*AudioDynamics.reflected(walls,distance),pitch);
    }

    private static void play(Vec3 at,String id,float gain,float pitch){
        scene.playLocalSound(at.x,at.y,at.z,voice(id),SoundSource.PLAYERS,gain*PresentationSettings.audio(),pitch,false);
    }
}
