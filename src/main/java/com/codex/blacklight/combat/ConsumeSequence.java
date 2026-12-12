package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.phys.Vec3;

/** Shared phase clock for both participants. Geometry adapts source scenes to Minecraft bodies. */
public final class ConsumeSequence {
    private ConsumeSequence() {}
    public static String key(PowerForm form) {
        return switch(form) {
            case CLAWS -> "claws"; case BLADE -> "blade"; case HAMMERFISTS -> "hammer";
            case WHIPFIST -> "whip"; case MUSCLE_MASS -> "muscle"; default -> "normal";
        };
    }
    public static int duration(PowerForm form,boolean large) {
        return duration(form,large,ConsumeVariant.DEFAULT);
    }
    public static int duration(PowerForm form,boolean large,int variant) {
        int animation=LocalVisualMotion.find("consume_"+clipKey(form,large,variant)+"_actor")
                .map(LocalVisualMotion.Definition::durationTicks).orElse(large?100:ConsumeVisual.legacyDuration(form));
        var scene=ConsumeReceiverScene.profile(form,large,variant);
        return scene==null?animation:Math.max(animation,(int)Math.ceil((scene.finishSeconds()+.10F)*20));
    }
    /** Minecraft choreography: finish the return flow before the actor's recovery tail.
     * This is not a recovered Prototype completion event. */
    public static float completion(PowerForm form,boolean large) {
        return completion(form,large,ConsumeVariant.DEFAULT);
    }
    public static float completion(PowerForm form,boolean large,int variant) {
        var scene=ConsumeReceiverScene.profile(form,large,variant);
        if(scene!=null)return scene.finishSeconds()*20/duration(form,large,variant);
        return Math.max(.88F,contact(form,large)+.12F);
    }
    /** Finish the visible return on the server settlement clock. The actor's
     * motion clock has a transition and can still trail it on the removal tick. */
    public static float mountedReturnStart(int duration,int completionTick){
        return completionTick-2F-Math.max(3F,duration*.125F);
    }
    public static int returnSoundTick(PowerForm form,int variant,int stage,int duration,int completionTick){
        if(stage==ConsumeVisual.HUNTER_CONSUME)return Math.round(20*HunterConsume.EFFECT_REVERSE_SECONDS);
        if(stage==ConsumeVisual.MOUNT_CONSUME)return (int)Math.ceil(mountedReturnStart(duration,completionTick));
        var scene=ConsumeReceiverScene.profile(form,false,variant);
        if(scene!=null)return ConsumeGiverEffect.tick(ConsumeReceiverScene.flowStartSeconds(form,variant,scene));
        float start=completion(form,false)-.125F;
        for(int tick=0;tick<completionTick;tick++){
            if(motionProgress(form,tick/(float)duration,duration,false,variant)>=start)return tick;
        }
        return completionTick;
    }
    public static float mountedReturn(float elapsedTicks,int duration,int completionTick){
        float window=Math.max(3F,duration*.125F);
        float t=net.minecraft.util.Mth.clamp((elapsedTicks-mountedReturnStart(duration,completionTick))/window,0,1);
        return t*t*(3-2*t);
    }
    public static int completionTick(PowerForm form,boolean large) {
        return completionTick(form,large,ConsumeVariant.DEFAULT);
    }
    public static int completionTick(PowerForm form,boolean large,int variant) {
        var scene=ConsumeReceiverScene.profile(form,large,variant);
        if(scene!=null){
            // The client interpolates the preceding server tick. Retain a human
            // receiver for the tick in which its last return pose is rendered.
            int finish=(int)Math.ceil(scene.finishSeconds()*20-.0001F);
            return Math.min(duration(form,large,variant)-1,large?finish:finish+1);
        }
        return Math.min(duration(form,large,variant)-1,(int)Math.ceil(duration(form,large,variant)*completion(form,large,variant)));
    }
    public static boolean paired(PowerForm form,boolean large) {
        return paired(form,large,ConsumeVariant.DEFAULT);
    }
    public static boolean paired(PowerForm form,boolean large,int variant) {
        String prefix="consume_"+clipKey(form,large,variant);
        return LocalVisualMotion.find(prefix+"_actor").isPresent()&&LocalVisualMotion.find(prefix+"_victim").isPresent();
    }
    public static String clipKey(PowerForm form,boolean large) {
        if(!large)return key(form);
        return switch(form){case HAMMERFISTS->"large_hammer";case MUSCLE_MASS->"large_muscle";case WHIPFIST->"large_whip";case CLAWS->"large_claws";case BLADE->"blade";default->"large";};
    }
    public static String key(PowerForm form,int variant) {
        int selected=ConsumeVariant.normalize(form,variant);
        if(form==PowerForm.NONE)return switch(selected){
            case ConsumeVariant.HEAD_STOMP -> "normal_head_stomp";
            case ConsumeVariant.BEATDOWN -> "normal_beatdown";
            case ConsumeVariant.KNEE_HEAD -> "normal_knee_head";
            case ConsumeVariant.STEALTH_NECK -> "stealth_neck";
            case ConsumeVariant.STEALTH_BEARHUG -> "stealth_bearhug";
            case ConsumeVariant.STEALTH_NELSON -> "stealth_nelson";
            case ConsumeVariant.STEALTH_GUILLOTINE -> "stealth_guillotine";
            case ConsumeVariant.STEALTH_JUGULAR -> "stealth_jugular";
            default -> "normal";
        };
        if(ConsumeVariant.normalize(form,variant)==ConsumeVariant.CLASSIC)
            return switch(form){
                case CLAWS -> "claws_head";
                case WHIPFIST -> "whip_lash";
                case HAMMERFISTS -> "hammer_smush";
                case MUSCLE_MASS -> "muscle_heart";
                default -> key(form);
            };
        return key(form);
    }
    public static String clipKey(PowerForm form,boolean large,int variant){return large?clipKey(form,true):key(form,variant);}
    public static float contact(PowerForm form,boolean large){return large?switch(form){case HAMMERFISTS->.42F;case WHIPFIST->.36F;case NONE->.38F;default->strike(form);}:strike(form);}
    public static float[] mountedBeatFractions(PowerForm form){
        float main=contact(form,true);
        float open=Math.max(.14F,main*.56F);
        float climax=Math.min(.80F,Math.max(main+.24F,.72F));
        return new float[]{open,main,climax};
    }
    public static int mountedBeatTick(PowerForm form,int duration,int beat){
        int dur=Math.max(20,duration);
        float target=mountedBeatFractions(form)[net.minecraft.util.Mth.clamp(beat,0,2)];
        int best=2;float bestDiff=Float.MAX_VALUE;
        for(int tick=2;tick<dur-1;tick++){
            float diff=Math.abs(motionProgress(form,tick/(float)dur,dur,true)-target);
            if(diff<bestDiff){bestDiff=diff;best=tick;}
        }
        return best;
    }
    public static float mountedImpactPulse(PowerForm form,float t){
        float[] beats=mountedBeatFractions(form);
        float[] weights={.58F,1.00F,1.28F};
        float sum=0F;
        for(int i=0;i<beats.length;i++){
            float dt=t-beats[i];
            float wave=dt<0?(float)Math.exp(-Math.pow(dt*12.0,2))*.40F:(float)(Math.exp(-dt*9.5)*Math.cos(dt*23.0));
            sum+=wave*weights[i];
        }
        return net.minecraft.util.Mth.clamp(sum,-1.15F,1.45F);
    }
    public static float mountedShockEnvelope(PowerForm form,float t){
        float[] beats=mountedBeatFractions(form);
        float[] weights={.55F,.95F,1.30F};
        float shock=0F;
        for(int i=0;i<beats.length;i++){
            float dt=t-beats[i];
            if(dt>=0)shock=Math.max(shock,weights[i]*(float)Math.exp(-dt*5.2));
        }
        return shock;
    }
    /** Receiver release markers are Minecraft adaptation cues, not recovered original event metadata. */
    public static float release(PowerForm form){return switch(form){case HAMMERFISTS->.32F;case WHIPFIST->.20F;case BLADE->.47F;case MUSCLE_MASS->.49F;case CLAWS->.48F;default->.43F;};}
    public static boolean large(LivingEntity target) {
        if(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host && host.isEvolved() && host.getHealth()<=host.getMaxHealth()*.35F && !host.giantBoss())return false;
        // Evolved retain a human receiver rig even after inherited growth makes
        // their collider taller than the generic large-creature threshold.
        if(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&host.isEvolved())return false;
        return target instanceof com.codex.blacklight.entity.BlacklightHunter || target instanceof EnderDragon || target instanceof WitherBoss || target.getBbHeight()>=2.35F
                || target.getBbWidth()*target.getBbWidth()*target.getBbHeight()>=3.2F;
    }
    public static boolean boss(LivingEntity target) {
        return target instanceof com.codex.blacklight.entity.EncounterMob encounter && encounter.kind().boss || target instanceof EnderDragon||target instanceof WitherBoss||target instanceof com.codex.blacklight.entity.BlacklightSupremeHunter
                ||target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&(host.giantBoss()||host.encounterBoss());
    }
    public static boolean humanoid(LivingEntity target) {
        if(target instanceof net.minecraft.world.entity.player.Player) return true;
        if(target instanceof com.codex.blacklight.world.GreeneHost) return true;
        if(target instanceof com.codex.blacklight.entity.MilitarySoldier||target instanceof com.codex.blacklight.entity.BlacklightCommonInfected)return true;
        if(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host)return host.humanoid();
        return target instanceof net.minecraft.world.entity.monster.Zombie
                ||target instanceof net.minecraft.world.entity.monster.AbstractSkeleton
                ||target instanceof net.minecraft.world.entity.monster.AbstractIllager
                ||target instanceof net.minecraft.world.entity.monster.piglin.AbstractPiglin
                ||target instanceof net.minecraft.world.entity.npc.AbstractVillager;
    }
    public static float receiverScale(LivingEntity target){
        if(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&host.isEvolved())
            return 1.12F*host.tissueBodyScale();
        return target.isBaby()?.5F:1F;
    }
    public static boolean quadruped(LivingEntity target){
        if(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host)return host.quadruped();
        return target instanceof net.minecraft.world.entity.animal.Pig||target instanceof net.minecraft.world.entity.animal.Cow
                ||target instanceof net.minecraft.world.entity.animal.Sheep||target instanceof net.minecraft.world.entity.animal.PolarBear
                ||target instanceof net.minecraft.world.entity.animal.Panda||target instanceof net.minecraft.world.entity.animal.goat.Goat
                ||target instanceof net.minecraft.world.entity.animal.horse.AbstractHorse
                ||target instanceof net.minecraft.world.entity.animal.Wolf||target instanceof net.minecraft.world.entity.animal.Cat
                ||target instanceof net.minecraft.world.entity.animal.Ocelot||target instanceof net.minecraft.world.entity.animal.Fox
                ||target instanceof net.minecraft.world.entity.animal.Rabbit||target instanceof net.minecraft.world.entity.animal.Turtle
                ||target instanceof net.minecraft.world.entity.monster.hoglin.Hoglin||target instanceof net.minecraft.world.entity.monster.Zoglin;
    }
    public static boolean nativeReceiver(LivingEntity target){return humanoid(target)||quadruped(target)||target instanceof net.minecraft.world.entity.monster.Creeper||(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&host.creeper());}
    public static double hydraContactHeight(float bbHeight) {
        return Math.min(2.2D, bbHeight * 0.25D);
    }

    public static double hydraMountRadius(float bbWidth) {
        return Math.min(1.6D, bbWidth * 0.35D) + 0.35D;
    }

    public static Vec3 contact(LivingEntity target) {
        if(target instanceof EnderDragon dragon)return dragon.head.getBoundingBox().getCenter();
        if(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&host.hasMultipartBody())
            for(var part:host.getParts())if(part.active()&&part.partName().equals("head"))return part.getBoundingBox().getCenter();
        if(target instanceof com.codex.blacklight.entity.BlacklightHydra)
            return target.position().add(0, hydraContactHeight(target.getBbHeight()), 0);
        return target.position().add(0,target.getBbHeight()*.72,0);
    }
    /** Brute's back socket and its paired actor must share the captured body heading. */
    public static boolean bruteMount(LivingEntity target){
        return target instanceof com.codex.blacklight.entity.BlacklightMutant mutant
                &&mutant.kind()==com.codex.blacklight.entity.BlacklightMutant.Kind.BRUTE;
    }
    public static void mountFacing(LivingEntity target,float yaw){
        target.setYRot(yaw);target.yRotO=yaw;
        target.setYHeadRot(yaw);target.yHeadRotO=yaw;target.yBodyRot=yaw;target.yBodyRotO=yaw;
    }
    public static Vec3 mount(LivingEntity target) {
        Vec3 forward=Vec3.directionFromRotation(0,target.getYRot());
        if(target instanceof EnderDragon dragon)return dragon.head.position().subtract(forward.scale(.85)).add(0,.3,0);
        if(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&host.hasMultipartBody())
            for(var part:host.getParts())if(part.active()&&part.partName().equals("head"))
                return part.position().subtract(forward.scale(part.getBbWidth()*.5+.35)).add(0,Math.max(.3,part.getBbHeight()*.7),0);
        if(target instanceof com.codex.blacklight.entity.BlacklightHydra)
            return target.position().subtract(forward.scale(hydraMountRadius(target.getBbWidth()))).add(0, hydraContactHeight(target.getBbHeight()), 0);
        return target.position().subtract(forward.scale(target.getBbWidth()*.5+.32))
                .add(0,Math.max(.25,target.getBbHeight()-1.65),0);
    }
    public static boolean mountedStage(int stage) {
        return stage==ConsumeVisual.MOUNT||stage==ConsumeVisual.MOUNT_HOLD||stage==ConsumeVisual.MOUNT_CONSUME||stage==ConsumeVisual.HUNTER_CONSUME;
    }
    public static float strike(PowerForm form) {
        return switch(form) {case HAMMERFISTS->.78F;case BLADE->.43F;case WHIPFIST->.80F;case MUSCLE_MASS->.42F;default->.35F;};
    }
    /** Both participants and the contact solver pause together for two ticks at impact. */
    public static float motionProgress(PowerForm form,float t,int duration,boolean large) {
        return motionProgress(form,t,duration,large,ConsumeVariant.DEFAULT);
    }
    public static float motionProgress(PowerForm form,float t,int duration,boolean large,int variant) {
        // Source event profiles run in seconds. Extending an effect tail must not
        // stretch the paired skeleton clips or replay their final motion.
        if(ConsumeReceiverScene.profile(form,large,variant)!=null)
            return com.codex.blacklight.forge.WingMath.clamp(t*duration/(20*ConsumeReceiverScene.clipSeconds(form,variant)),0,1);
        float strike=contact(form,large),half=1F/Math.max(20,duration),a=strike-half,b=strike+half;
        return t<a?t*strike/a:t<=b?strike:strike+(t-b)*(1-strike)/(1-b);
    }
    /** spawnGib inherits one posed body, rather than a live receiver skeleton. */
    public static float splitSeconds(PowerForm form,boolean large){
        return splitSeconds(form,large,ConsumeVariant.DEFAULT);
    }
    public static float splitSeconds(PowerForm form,boolean large,int variant){
        if(large)return Float.NaN;
        var scene=ConsumeReceiverScene.profile(form,false,variant);
        if(scene!=null&&(scene.style().equals("SEVER")||scene.style().equals("ARM_RIP")))return scene.deformSeconds();
        return form==PowerForm.BLADE?.833333F:Float.NaN;
    }
    public static float receiverProgress(PowerForm form,float progress,boolean large){
        return receiverProgress(form,progress,large,ConsumeVariant.DEFAULT);
    }
    public static float receiverProgress(PowerForm form,float progress,boolean large,int variant){
        float cut=splitSeconds(form,large,variant);
        return Float.isFinite(cut)?Math.min(progress,cut/ConsumeReceiverScene.clipSeconds(form,variant)):progress;
    }
}
