package com.codex.blacklight.combat;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.phys.Vec3;

/** The server snapshots direction before carry rotates the receiver. All peers sample one clip clock. */
public final class ConsumeGrip {
    private ConsumeGrip(){}
    public static final int NONE=0, FRONT=1, LEFT=2, RIGHT=3, REAR=4, SMALL=5;
    private static final int SHORT=8, HEAVY=16, UPRIGHT=32, CLOSE=64, MIRROR=128;
    public static int direction(double facing,double side){
        if(facing>.62)return FRONT;
        if(facing<-.62)return REAR;
        return side>=0?LEFT:RIGHT;
    }
    static int approach(LivingEntity actor,LivingEntity target){
        var forward=Vec3.directionFromRotation(0,target.yBodyRot);
        var toward=actor.position().subtract(target.position()).multiply(1,0,1).normalize();
        return direction(toward.dot(forward),toward.dot(new Vec3(forward.z,0,-forward.x)));
    }
    static boolean cramped(LivingEntity actor){
        var space=actor.getBoundingBox().deflate(.04).inflate(.22,0,.22).expandTowards(0,.52,0);
        return actor.level().getBlockCollisions(actor,space).iterator().hasNext();
    }
    static boolean inContact(LivingEntity actor,LivingEntity target,int grip,float facing,float progress){
        Vec3 want=anchor(actor.position(),facing,target.getBbWidth(),target.getBbHeight(),grip,progress);
        Vec3 delta=target.position().subtract(want);
        // Accept one stair of height difference, but never settle across a wall or a ledge.
        return Math.abs(delta.y)<=.68 && delta.horizontalDistanceSqr()<=.55*.55;
    }
    static int select(LivingEntity target,int approach,boolean confined){
        if(ConsumeSequence.boss(target) || target instanceof net.minecraft.world.entity.player.Player)return NONE;
        boolean hurt=target.getHealth()<=target.getMaxHealth()*.15F;
        if(ConsumeSequence.humanoid(target)){
            if(target.isBaby())return NONE;
            return upright(approach,hurt,confined);
        }
        String species=target instanceof BlacklightInfectedHost host?host.speciesId():"";
        boolean tiny=target.isBaby() || target instanceof net.minecraft.world.entity.animal.Chicken
                || species.equals("minecraft:chicken") || target.getBbHeight()<.78F && target.getBbWidth()<.58F;
        boolean low=target instanceof BlacklightInfectedHost host?host.hostData().getBoolean("Quadruped")
                :target instanceof Animal && target.getBbHeight()<=1.7F;
        if(!tiny&&!low)return NONE;
        boolean heavy=!tiny && !species.equals("minecraft:wolf") && (target.getBbHeight()>=1.24F
                || target.getBbWidth()>=1.05F || species.equals("minecraft:cow") || species.equals("minecraft:mooshroom"));
        return animal(approach,tiny,heavy,hurt,confined);
    }
    static int animal(int approach,boolean tiny,boolean heavy,boolean hurt,boolean confined){
        return encode(tiny?SMALL:approach,confined||hurt)|(heavy&&!tiny?HEAVY:0)|(confined?CLOSE:0)
                |(tiny&&approach==RIGHT?MIRROR:0);
    }
    static int upright(int approach,boolean hurt,boolean confined){
        return encode(approach,hurt||confined)|UPRIGHT|(confined?CLOSE:0);
    }
    static int validated(int grip){
        if(grip<0||grip>255||kind(grip)<FRONT||kind(grip)>SMALL)return NONE;
        if((heavy(grip)&&upright(grip)) || (kind(grip)==SMALL&&(heavy(grip)||upright(grip))))return NONE;
        if(close(grip)&&!quick(grip))return NONE;
        return grip;
    }
    public static boolean close(int grip){return (grip&CLOSE)!=0;}
    public static boolean heavy(int grip){return (grip&HEAVY)!=0;}
    public static boolean upright(int grip){return (grip&UPRIGHT)!=0;}
    public static int lead(int grip){return side(grip)!=0?side(grip):(grip&MIRROR)!=0?1:-1;}
    static int vary(int grip,int last){
        if(grip==NONE||side(grip)!=0||grip!=last)return grip;
        return grip^MIRROR;
    }
    // The first normal impact is at 0.666667 seconds. Only speed up the approach.
    private static final float CONTACT_TICK=13F;
    private static float approachSpeed(int grip){
        if(grip==NONE)return 1F;
        return kind(grip)==SMALL?(quick(grip)?2.125F:1.75F):
                heavy(grip)?(quick(grip)?1.25F:1F):quick(grip)?1.5F:1F;
    }
    // All positions, audio cues, impacts, recovery and the one server settlement use clip ticks.
    public static float clock(int grip,float ticks){
        float speed=approachSpeed(grip);
        if(speed==1F)return ticks;
        return ticks+Math.min(ticks*(speed-1F),CONTACT_TICK-CONTACT_TICK/speed);
    }
    /** Convert clip ticks back to real ticks for carry interpolation. */
    static int finishTicks(int grip,int end){
        float approach=Math.min(end,CONTACT_TICK);
        return (int)Math.ceil(end-approach+approach/approachSpeed(grip));
    }
    public static int encode(int approach,boolean quick){
        return approach<FRONT||approach>SMALL?NONE:approach|(quick?SHORT:0);
    }
    public static int kind(int grip){return grip&7;}
    public static boolean quick(int grip){return (grip&SHORT)!=0;}
    public static int side(int grip){return kind(grip)==LEFT?-1:kind(grip)==RIGHT?1:0;}
    public static Vec3 anchor(Vec3 feet,float yaw,float width,float height,int grip,float progress){
        var forward=Vec3.directionFromRotation(0,yaw);
        var lateral=new Vec3(forward.z,0,-forward.x);
        boolean tiny=kind(grip)==SMALL;
        float pull=ease((progress-(heavy(grip)?.45F:.34F))/.26F);
        float turn=ease(progress/.22F);
        double reach=tiny?.61:upright(grip)?.70:Math.min(1.14,.42+.48*width);
        if(heavy(grip))reach+=.10*(1-turn);
        if(close(grip))reach=Math.min(reach,Math.max(.49,.23+.48*width));
        double lift=tiny?1.08-.34*height:heavy(grip)||upright(grip)?.005:.035+Math.max(0,.78-height)*.28;
        double offset=tiny?.27*lead(grip):side(grip)*.14;
        if(heavy(grip)||upright(grip))offset+=lead(grip)*.095*turn;
        return feet.add(forward.scale(reach-(close(grip)?.06:.17)*pull))
                .add(lateral.scale(close(grip)?offset*.32:offset))
                .add(0,lift+(heavy(grip)?.045:tiny?.29:.17)*pull,0);
    }
    public static float turn(int grip,float progress){
        float wind=heavy(grip)?-27*ease(progress/.26F):upright(grip)?19*ease((progress-.06F)/.32F):0;
        return turn(grip)+lead(grip)*wind*(close(grip)?.24F:1F);
    }
    public static float turn(int grip){
        return switch(kind(grip)){case REAR->0;case LEFT->90;case RIGHT->-90;default->180;};
    }
    public static float ease(float t){
        t=Math.max(0,Math.min(1,t));return t*t*(3-2*t);
    }
    public static float fold(int grip,float progress,boolean fore){
        if(grip==NONE)return 0;
        float start=heavy(grip)?.14F:quick(grip)?.035F:.085F;
        if(!fore)start+=kind(grip)==REAR?.065F:.155F;
        return ease((progress-start)/(heavy(grip)?.27F:quick(grip)?.145F:.225F))*(1-ease((progress-.82F)/.18F));
    }
    public static float brace(int grip,float progress){
        return ease(progress/.095F)*(1-ease((progress-.16F)/.19F))*(kind(grip)==REAR?.23F:1F);
    }
    public static float wing(float progress){
        return ease(progress/.09F)*(1-ease((progress-.15F)/.28F));
    }
}
