package com.codex.blacklight.military.vehicle;

import static com.codex.blacklight.military.vehicle.BoardingFrames.*;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/**
 * A short-lived, server-selected paired action. All positions are vehicle local
 * (+Z front, +Y up). Only the start and accepted input changes need synchronizing.
 * This is not a seat, a control token, or a persistent vehicle property.
 */
public record VehicleBoarding(UUID actor, UUID driver, Route route, Kind kind, int side, Vec3 start,
                              Vec3 port, Vec3 seat, long began, int early, int late, int paused, int leapAt) {
    public enum Route { CAB, FLANK, BOW, STERN, UNDER_GUN, TOP, COCKPIT, NOSE, WING, ROOF, TAIL }
    public enum Kind { TRUCK, APC, TANK, AIR }
    public enum Stage { CATCH, CROSS, BREAK, WRENCH, THROW, ENTER, HANG, LEAP, PRY, SEIZE, ABSORB }
    public enum Stroke { NONE, BREAK, PULL }

    public VehicleBoarding {
        if (actor == null || driver == null || actor.equals(driver) || Math.abs(side) != 1
                || (kind == Kind.AIR) != (route.ordinal() >= Route.COCKPIT.ordinal()))
            throw new IllegalArgumentException("invalid boarding");
    }
    public boolean air() { return kind == Kind.AIR; }
    public boolean tank() { return kind == Kind.TANK; }
    public boolean absorbs() { return tank() || air(); }
    public boolean cab() { return kind == Kind.TRUCK; }
    public boolean roof() { return !air() && !cab(); }
    public boolean fast() { return cab() && route == Route.CAB || kind == Kind.APC && route == Route.FLANK; }
    public boolean actor(UUID id) { return actor.equals(id); }
    public boolean driver(UUID id) { return driver.equals(id); }

    /** Choose the surface approached, not whichever way the player's camera is looking. */
    public static VehicleBoarding ground(UUID actor,UUID driver,String chassis,Vec3 start,Vec3 seat,float turret,long now) {
        Kind kind = switch (chassis) {
            case "tank" -> Kind.TANK;
            case "apc" -> Kind.APC;
            case "truck" -> Kind.TRUCK;
            default -> throw new IllegalArgumentException(chassis);
        };
        int side = start.x <= 0 ? -1 : 1;
        boolean tank = kind == Kind.TANK, truck = kind == Kind.TRUCK;
        double half = tank ? 4 : truck ? 3.75 : 3.5;
        double width = tank ? 2 : truck ? 1.45 : 1.65;
        boolean top = start.y >= 1.78 && Math.abs(start.x) < width + .25 && Math.abs(start.z) < half + .25;
        boolean end = Math.abs(start.z) / half > Math.abs(start.x) / width;
        var gun = start.yRot((float)Math.toRadians(-turret));
        Route route;
        if (top) route = Route.TOP;
        else if (tank && gun.z > 1.7 && Math.abs(gun.x) < 1.02) route = Route.UNDER_GUN;
        else if (end) route = start.z > 0 ? Route.BOW : Route.STERN;
        else if (truck) route = start.z < -1.1 ? Route.STERN : Route.CAB;
        else route = Route.FLANK;
        // Centre of the usable opening, measured from this mod's animated hatch hinge.
        Vec3 port = truck ? new Vec3(side * 1.24,1.08,2.07)
                : rotate(tank ? new Vec3(.594,3.11,-.437) : new Vec3(-.16,2.82,-.187),
                         tank ? Vec3.ZERO : new Vec3(0,0,.12069),turret);
        return new VehicleBoarding(actor,driver,route,kind,side,start,port,seat,now,-1,-1,0,-1);
    }
    private static final Vec3 PILOT=new Vec3(-.65,.65,2.1);
    private static final Vec3 COPILOT=new Vec3(.65,.65,2.1);

    /** Seat is the selected operator's actual origin. The takeover always ends at the controls. */
    public Vec3 controlSeat() { return air()?PILOT:seat; }
    public static VehicleBoarding air(UUID actor,UUID driver,Vec3 start,long now) {
        return air(actor,driver,start,now,false);
    }
    public static VehicleBoarding air(UUID actor,UUID driver,Vec3 start,long now,boolean copilot) {
        int side = start.x <= 0 ? -1 : 1;
        Route route = start.z < -3.0 ? Route.TAIL :
                start.y > 2.39 && Math.abs(start.x) < 2.12 && start.z < 3.05 ? Route.ROOF :
                start.z > 3.48 && Math.abs(start.x) < 1.85 ? Route.NOSE :
                start.z < 1.05 ? Route.WING : Route.COCKPIT;
        return new VehicleBoarding(actor,driver,route,Kind.AIR,side,start,
                new Vec3(side*1.42,1.20,2.04),copilot?COPILOT:PILOT,now,-1,-1,0,-1);
    }
    private static Vec3 rotate(Vec3 v, Vec3 pivot,float deg) {
        return v.subtract(pivot).yRot((float)Math.toRadians(deg)).add(pivot);
    }
    public Vec3 grip() {
        double x = kind == Kind.TANK ? 1.98 : cab() ? 1.4 : 1.61;
        double z = kind == Kind.TANK ? 3.94 : cab() ? 3.65 : 3.4;
        return switch (route) {
            case CAB -> new Vec3(side*x,1.76,1.98);
            case TOP -> new Vec3(clamp(start.x,-x,x),cab()?3.21:2.5,clamp(start.z,-z,z));
            case FLANK -> new Vec3(side*x,1.58,clamp(start.z,-z+.4,z-.4));
            case BOW -> new Vec3(clamp(start.x,-x+.12,x-.12),1.5,z);
            case STERN -> new Vec3(clamp(start.x,-x+.12,x-.12),1.58,-z);
            case UNDER_GUN -> new Vec3(clamp(start.x,-x,x),1.47,clamp(start.z,-z,z));
            case TAIL -> start.z < -4.92
                    ? new Vec3(side*1.39,2.12,clamp(start.z,-5.64,-5.18))
                    : new Vec3(side*.47,2.28,clamp(start.z,-4.53,-3.38));
            case ROOF -> new Vec3(side*1.32,2.9,clamp(start.z,-1.7,1.61));
            case NOSE -> new Vec3(side*.81,1.68,3.8);
            case WING -> new Vec3(side*2.84,1.79,.82);
            case COCKPIT -> port.add(side*.03,.81,.52);
        };
    }

    /**
     * Durations are authoritative game ticks. Long traversals keep their own time.
     * Compress the paired action at the latch and during entry, without shortening
     * the independent hang timeout, jump arc or the driver's time on the seat.
     */
    public int approach() {
        return switch (route) {
            case CAB -> 8;
            case TOP -> tank()?8:cab()?19:12;
            case FLANK -> tank()?tempo(2*(side<0?TANK_FLANK_L:TANK_FLANK_R),9):9;
            case UNDER_GUN -> tempo(TANK_UNDER,5);
            case BOW -> cab()?18:tank()?tempo(side<0?TANK_BOW_L:TANK_BOW_R,5):tempo(APC_BOW,3);
            case STERN -> cab()?25:tank()?tempo(TANK_STERN,5):tempo(APC_STERN,3);
            case COCKPIT -> tempo(2*CABIN,5);
            case NOSE -> tempo(OVER_NOSE,4);
            case WING -> tempo(SPAR+OVER_WING,6);
            case ROOF -> tempo(ROOF_GRIP+OVER_ROOF,6);
            case TAIL -> tempo(BOOM+OVER_ROOF+TO_CABIN,6);
        };
    }
    private static int tempo(int frames,int divisor) { return (frames+divisor/2)/divisor; }
    /** Time from the converted approach to the hull hand-off. For tanks the last
     * part is inside the vehicle. A driver is never lifted to the hatch. */
    private int tankDuration() { return tempo(TANK_STRUGGLE,14)+tempo(2*TANK_ENTER,15); }
    public int impact() { return tank()?entryStart()-4:approach()+(air()?5:fast()?4:10); }
    public int stop() { return impact()+(tank()?2:air()||fast()?3:6); }
    public int wrench() { return impact()+(tank()?4:air()||fast()?5:10); }
    /** Removing the driver is an authoritative event distinct from entering. */
    public int extract() {
        if(tank())return complete()-3;
        int struggle=air()?tempo(side<0?PILOT_PAIR_L:PILOT_PAIR_R,18)+12:fast()?16:32;
        return approach()+struggle;
    }
    public int complete() {
        if(tank())return approach()+tankDuration();
        return extract()+(air()?tempo(side<0?PILOT_ENTER_L:PILOT_ENTER_R,13):fast()?7:15);
    }
    /** On a tank release is the hatch closing behind the actor. */
    public int release() { return tank()?complete()-5:extract()-(air()?6:fast()?4:8); }
    public int entryStart() { return tank()?release()-tempo(2*TANK_ENTER,15):extract(); }
    public int entryEnd() { return tank()?release():complete()-1; }
    public int firstPull() { return impact()-10; }
    public int secondPull() { return impact()-5; }

    // The torso starts to load before the hands break the latch. The short,
    // asymmetric return is shared by roots, shoulders and camera on both sides.
    public float strain(float t) { return peak(t,impact()-(tank()?3.16f:4.7f),impact()-.32f,impact()+1.35f); }
    public float heave(float t) { return peak(t,impact()-.23f,stop()+.31f,wrench()-.64f); }
    public float reach(float t) { return peak(t,stop()+.24f,wrench()+.15f,release()-.37f); }
    public float tug(float t) { return peak(t,release()-1.85f,release()+1.32f,extract()-.38f); }
    public float draw(float t) {
        if(!air()||departing())return 0;
        // Lock the shoulders for a beat, pull the bulk through, leave a short tail.
        return .13f*ease(t,release()-.82f,release()+1.43f)
                +.87f*ease(t,release()+.75f,extract()-.6f);
    }
    public float tissue(float t) {
        return air()&&!departing()?ease(t,wrench()-1.5f,wrench()+1.37f)*(1-ease(t,extract()-.65f,extract()+2.2f)):0;
    }
    public Stage stage(float t) {
        if (departing()&&t>=leapAt) return Stage.LEAP;
        if (hanging(t)) return Stage.HANG;
        if (t < approach()*.38f) return Stage.CATCH;
        if (t < approach()) return Stage.CROSS;
        if (tank()) {
            if(t<impact())return Stage.PRY;
            if(t<entryStart())return Stage.BREAK;
            return t<release()?Stage.ENTER:Stage.ABSORB;
        }
        if (t < impact()+1) return Stage.BREAK;
        if (air() && t < extract()) return t < release() ? Stage.SEIZE : Stage.ABSORB;
        if (t < release()) return Stage.WRENCH;
        if (t < extract()) return Stage.THROW;
        return Stage.ENTER;
    }
    /** The last part of the grab, before climbing around to the canopy. */
    public int holdAt() {
        return Math.round(approach() * (route==Route.COCKPIT?.46f:route==Route.TAIL?.24f:.38f));
    }
    public float handPlant(float t) {
        if(!air())return 0;
        int at=holdAt();
        return ease(t,at-3.5f,at)*(1-ease(t,at+1,at+4.5f));
    }
    public int holdLimit() {
        int frames = switch(route) {
            case TAIL -> IDLE_BOOM;
            case WING -> IDLE_SPAR;
            case ROOF -> IDLE_ROOF;
            default -> IDLE_CABIN;
        };
        return tempo(frames*2,3);
    }
    public int leapLength() {
        int frames = switch(route) {
            case TAIL -> LEAP_BOOM;
            case WING -> LEAP_SPAR;
            case NOSE -> LEAP_NOSE;
            case ROOF -> LEAP_ROOF;
            default -> LEAP_CABIN;
        };
        return tempo(frames*2,3);
    }
    public boolean departing(){return leapAt>=0;}
    public float leapPhase(float t){return (float)clamp((t-leapAt)/leapLength(),0,1);}
    public boolean hanging(float t){return paused==-1 && t>=holdAt() && t<holdAt()+1;}
    // Jumping remains possible after the initial grip. The hold binding does not.
    public boolean holdAvailable(long now) {
        if(!air() || departing() || now<began) return false;
        long age=now-began;
        return paused==0 ? age<=holdAt() : paused==-1 && age<holdAt()+holdLimit();
    }
    public boolean canLeap(float t){return air()&&!departing()&&t<approach()&&early<0;}
    // 0 fresh, -1 armed, -2 released before contact, positive = actual held ticks.
    // The hold has a hard server expiry even if a release packet is lost.
    private int pausedTicks(long now) {
        return paused==-1?(int)clamp(now-began-holdAt(),0,holdLimit()):Math.max(0,paused);
    }
    private VehicleBoarding withGrip(int pause,int leap) {
        return new VehicleBoarding(actor,driver,route,kind,side,start,port,seat,began,early,late,pause,leap);
    }
    public VehicleBoarding hold(long now,boolean down) {
        if(!air()||departing()||now<began)return this;
        if(down)return paused==0&&now-began<=holdAt()?withGrip(-1,-1):this;
        if(paused!=-1)return this;
        int ticks=pausedTicks(now);
        return withGrip(ticks==0?-2:ticks,-1);
    }
    public VehicleBoarding leap(long now) {
        int t=tick(now);
        return now>=began&&canLeap(t)?withGrip(pausedTicks(now),Math.max(t,holdAt())):this;
    }
    public float time(long now,float partial) {
        float raw = (now-began)+partial;
        if(paused==-1) {
            float hanging=raw-holdAt();
            if(hanging>=0&&hanging<holdLimit()){
                // Small cyclic changes in reach, while the server stays on the same grip tick.
                return holdAt()+.21f*(1-(float)Math.cos(hanging*4*Math.PI/holdLimit()));
            }
            if(hanging>=holdLimit())raw-=holdLimit();
        }else raw-=Math.max(0,paused);
        return (float)clamp(raw+bonus(early,raw)+bonus(late,raw),0,departing()?leapAt+leapLength():complete());
    }
    public int tick(long now) { return (int)time(now,0); }
    public int strokeGain() { return fast()?2:absorbs()?3:5; }
    private float bonus(int at,float raw) {
        return at < 0 ? 0 : (float)clamp(raw-at,0,strokeGain());
    }
    public Stroke window(float t) {
        if(departing()||hanging(t))return Stroke.NONE;
        if(tank()){
            if(early<0 && t>=approach()-4 && t<firstPull()+1)return Stroke.BREAK;
            if(late<0 && t>=secondPull()-3 && t<impact()-1)return Stroke.PULL;
            return Stroke.NONE;
        }
        if (early < 0 && t >= approach()-(fast()?3:4) && t < impact()-1) return Stroke.BREAK;
        if (late < 0 && t >= impact()+1 && t < wrench()+(absorbs()?2:-1)) return Stroke.PULL;
        return Stroke.NONE;
    }
    public VehicleBoarding press(long now) {
        int raw=(int)(now-began)-pausedTicks(now);
        var stroke=window(tick(now));
        if (stroke==Stroke.NONE || early>=0 && raw-early<4) return this;
        return new VehicleBoarding(actor,driver,route,kind,side,start,port,seat,began,
                stroke==Stroke.BREAK?raw:early,stroke==Stroke.PULL?raw:late,paused,leapAt);
    }
    public float open(float t) {
        if(departing())return 0;
        if(tank())return TankHatch.open(this,t);
        if(air()) {
            float swing=ease(t,impact()-.10f,stop()+.22f);
            float ring=.049f*pulse(t,stop()+.24f,1.04f)-.032f*pulse(t,stop()+1.62f,1.36f);
            float shut=1-ease(t,complete()-3.83f,complete()-.99f);
            return (swing+ring)*shut+.036f*pulse(t,complete()-.55f,.49f);
        }
        float lift = ease(t,impact()-1,impact()+(fast()?3:6));
        float bounce = pulse(t,impact()+5,3)*.065f;
        return (lift + bounce)*(1-ease(t,complete()-(fast()?4:8),complete()));
    }
    public float pull(float t) { return ease(t,wrench()-2,release()); }
    public float enter(float t) { return ease(t,entryStart(),entryEnd()); }
    public static float ease(float t,float a,float b) {
        float u=(float)clamp((t-a)/(b-a),0,1);
        return u*u*(3-2*u);
    }
    public static float peak(float t,float start,float top,float end) {
        return t<top?ease(t,start,top):1-ease(t,top,end);
    }
    public static float pulse(float t,float peak,float width) { return 1-ease(Math.abs(t-peak),0,width); }
    static double clamp(double v,double lo,double hi) { return Math.max(lo,Math.min(v,hi)); }

    public CompoundTag write() {
        var tag=new CompoundTag();
        tag.putUUID("Actor",actor);tag.putUUID("Driver",driver);
        tag.putString("Via",route.name());tag.putString("Kind",kind.name());tag.putInt("Side",side);
        tag.putLong("Start",began);tag.putInt("Early",early);tag.putInt("Late",late);
        tag.putInt("Pause",paused);tag.putInt("Leap",leapAt+1);
        put(tag,"P",start);put(tag,"H",port);put(tag,"S",seat);
        return tag;
    }
    public static VehicleBoarding read(CompoundTag tag) {
        if (!tag.hasUUID("Actor") || !tag.hasUUID("Driver")) return null;
        try {
            return new VehicleBoarding(tag.getUUID("Actor"),tag.getUUID("Driver"),Route.valueOf(tag.getString("Via")),
                    Kind.valueOf(tag.getString("Kind")),tag.getInt("Side"),get(tag,"P"),get(tag,"H"),get(tag,"S"),
                    tag.getLong("Start"),tag.getInt("Early"),tag.getInt("Late"),tag.getInt("Pause"),tag.getInt("Leap")-1);
        } catch (IllegalArgumentException ignored) { return null; }
    }
    private static void put(CompoundTag tag,String key,Vec3 pos) {
        tag.putDouble(key+"X",pos.x);tag.putDouble(key+"Y",pos.y);tag.putDouble(key+"Z",pos.z);
    }
    private static Vec3 get(CompoundTag tag,String key) {
        return new Vec3(tag.getDouble(key+"X"),tag.getDouble(key+"Y"),tag.getDouble(key+"Z"));
    }
}
