package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.network.FriendlyByteBuf;
import com.codex.blacklight.forge.codec.ByteBufCodecs;
import com.codex.blacklight.forge.codec.StreamCodec;

/** Transient phase snapshot; capture/holding never advance the dissolve clock. */
public record ConsumeVisual(int consumerId, long started, int duration, int form, int stage,float facing,net.minecraft.world.phys.Vec3 origin,int variant,int landingDelay,int grip) {
    public ConsumeVisual(int owner,long start,int duration,int form,int stage,float facing,net.minecraft.world.phys.Vec3 origin,int packedVariant,int landingDelay){
        this(owner,start,duration,form,stage,facing,origin,packedVariant&255,landingDelay,packedVariant>>>8);
    }
    public ConsumeVisual(int consumerId,long started,int duration,int form,int stage,float facing,net.minecraft.world.phys.Vec3 origin,int variant){
        this(consumerId,started,duration,form,stage,facing,origin,variant,0);
    }
    public float elapsed(long now,float partial){
        float age=now-started+partial;
        return landingDelay<0?Math.min(age,groundGate(form,variant)):ConsumeGrip.clock(grip,age-landingDelay);
    }
    public static int groundGate(int form,int variant){
        if(form!=PowerForm.NONE.ordinal())return -1;
        // Last frame before the first ground strike. Stay here until support is confirmed.
        return switch(variant){case ConsumeVariant.BEATDOWN -> 20; case ConsumeVariant.HEAD_STOMP -> 17; default -> -1;};
    }
    public ConsumeVisual landed(int delay){
        return new ConsumeVisual(consumerId,started,duration,form,stage,facing,origin,variant,delay,grip);
    }
    public ConsumeVisual {
        form=com.codex.blacklight.forge.WingMath.clamp(form,0,PowerForm.values().length-1);
        variant=stage == HUNTER_CONSUME ? HeavyConsumeMove.byId(variant).id()
                : ConsumeVariant.normalize(PowerForm.values()[form],variant);
        grip=ConsumeGrip.validated(grip);
    }
    public ConsumeVisual(int consumerId,long started,int duration,int form,int stage,float facing,net.minecraft.world.phys.Vec3 origin){this(consumerId,started,duration,form,stage,facing,origin,ConsumeVariant.DEFAULT);}
    public ConsumeVisual(int consumerId,long started,int duration,int form,int stage,float facing){this(consumerId,started,duration,form,stage,facing,net.minecraft.world.phys.Vec3.ZERO);}
    public ConsumeVisual(int consumerId,long started,int duration,int form,int stage){this(consumerId,started,duration,form,stage,0);}
    public static final int NONE=0, CAPTURE=1, HOLD=2, CONSUME=3, THROW=4, FLIGHT=5, WHIP_PULL=6,
            MOUNT=7,MOUNT_HOLD=8,MOUNT_CONSUME=9,HUNTER_CONSUME=10,GRAB_ATTACK=11,AIR_THROW=12,AIR_HOLD=13,MOBILE_CONSUME=14;
    public static boolean acquiring(int stage){return stage==CAPTURE||stage==WHIP_PULL||stage==MOUNT;}
    public static boolean carrying(int stage){return stage==HOLD||stage==AIR_HOLD;}
    public static boolean holding(int stage){return carrying(stage)||stage==MOUNT_HOLD;}
    public static boolean blocksTravel(int stage){return stage==CAPTURE||stage==CONSUME||stage==GRAB_ATTACK||ConsumeSequence.mountedStage(stage);}
    public static boolean blocksInput(int stage){return blocksTravel(stage)||stage==WHIP_PULL||stage==AIR_THROW;}
    public static final ConsumeVisual EMPTY = new ConsumeVisual(-1,0,46,0,NONE);
    public ConsumeVisual(int owner,long start,int duration,int form) { this(owner,start,duration,form,CONSUME); }
    public static final StreamCodec<FriendlyByteBuf, ConsumeVisual> CODEC = new StreamCodec<>() {
        public ConsumeVisual decode(FriendlyByteBuf b){return new ConsumeVisual(b.readVarInt(),b.readVarLong(),b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readFloat(),new net.minecraft.world.phys.Vec3(b.readDouble(),b.readDouble(),b.readDouble()),b.readVarInt(),b.readVarInt());}
        public void encode(FriendlyByteBuf b,ConsumeVisual v){b.writeVarInt(v.consumerId);b.writeVarLong(v.started);b.writeVarInt(v.duration);b.writeVarInt(v.form);b.writeVarInt(v.stage);b.writeFloat(v.facing);b.writeDouble(v.origin.x);b.writeDouble(v.origin.y);b.writeDouble(v.origin.z);b.writeVarInt(v.variant | v.grip<<8);b.writeVarInt(v.landingDelay);}
    };
    public boolean active() { return consumerId >= 0; }
    public static boolean consumeStage(int stage){return stage==CONSUME||stage==MOBILE_CONSUME||stage==MOUNT_CONSUME||stage==HUNTER_CONSUME;}
    public HeavyConsumeMove heavyMove() {
        return stage == HUNTER_CONSUME ? HeavyConsumeMove.byId(variant) : HeavyConsumeMove.ORIGINAL;
    }
    public PowerForm contactForm() {
        return stage == HUNTER_CONSUME ? heavyMove().weapon() : PowerForm.values()[form];
    }
    public boolean drivesActor(int actorId){return consumerId==actorId && stage!=MOBILE_CONSUME && stage!=FLIGHT;}
    public ConsumeVisual mobileTail(){return new ConsumeVisual(consumerId,started,duration,form,MOBILE_CONSUME,facing,origin,variant,landingDelay,grip);}
    public boolean consuming() { return active() && consumeStage(stage); }
    public float phaseProgress(long now,float partial) { return com.codex.blacklight.util.MathCompat.clamp(elapsed(now,partial)/Math.max(1,duration),0,1); }
    public float progress(long now,float partial) { return consuming()?phaseProgress(now,partial):0; }
    public float motionProgress(long now,float partial) {
        if(stage==HUNTER_CONSUME)return HunterConsume.actorProgress(HunterConsume.seconds(this,now,partial));
        return ConsumeSequence.motionProgress(PowerForm.values()[com.codex.blacklight.forge.WingMath.clamp(form,0,PowerForm.values().length-1)],progress(now,partial),duration,stage==MOUNT_CONSUME,variant);
    }
    public static int captureDuration(PowerForm form) { return form==PowerForm.WHIPFIST?36:26; }
    /** Contact frames authored in tools/author_weight_r12.py, at 20 server ticks per second. */
    public static int impactTick(PowerForm form) {
        if(ConsumeSequence.paired(form,false))return Math.round(duration(form)*ConsumeSequence.strike(form));
        return switch(form) { case HAMMERFISTS->18; case BLADE->12; case WHIPFIST->9; case CLAWS->11; default->10; };
    }
    public static int duration(PowerForm form) {
        return ConsumeSequence.duration(form,false);
    }
    public static int legacyDuration(PowerForm form) {
        return switch(form) { case HAMMERFISTS->56; case BLADE->48; case WHIPFIST->38; default->46; };
    }
}
