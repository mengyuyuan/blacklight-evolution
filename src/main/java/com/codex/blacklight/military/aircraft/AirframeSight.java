package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Combat locks use a small, fixed set of real points on the authored rigid skin.
 * No moving gun, swinging door, missile or rotor can pull the camera off the cabin.
 * Projectile sweeps, hit location, physical reach and boarding still use the full mesh.
 */
public final class AirframeSight {
    private AirframeSight() {}

    // Each seed is snapped to a solid panel once when the model is loaded.
    // Order matters: frame the cabin, then a visible portion of the belly/roof,
    // nose, pylons or tail. Test the far extremities last, even at steep angles.
    private static final List<Vec3> LOCAL = HelicopterSkinContact.lockSites(List.of(
            new Vec3(0,1.62,.25), new Vec3(0,.60,.25), new Vec3(0,3.05,.25),
            new Vec3(0,1.68,3.78), new Vec3(0,2.26,-2.77),
            new Vec3(-1.45,1.64,.85), new Vec3(1.45,1.64,.85),
            new Vec3(-2.88,1.40,1.34), new Vec3(2.88,1.40,1.34),
            new Vec3(0,2.78,-5.80), new Vec3(0,3.95,-5.80),
            new Vec3(-.75,3.55,-.62), new Vec3(.75,3.55,-.62),
            new Vec3(0,.94,3.32), new Vec3(0,2.57,2.95), new Vec3(0,.67,-2.32)));

    /** Resolve the bundled rigid panels and their local aim points exactly once. */
    public static void prepare() {
        if (LOCAL.isEmpty()) throw new IllegalStateException("Missing helicopter sight points");
    }

    // Cache only geometry. A changed wall or a second viewer always gets a fresh ray.
    // Values must not retain the weak key, its passengers or the level.
    private record Frame(Vec3 pos,float yaw,float bank,float heave,float nose,List<Vec3> sites) {}
    private static final WeakHashMap<BlackwatchHelicopter,Frame> FRAMES = new WeakHashMap<>();
    public static List<Vec3> sites(BlackwatchHelicopter craft) {
        Vec3 pos=craft.position();
        float yaw=craft.getYRot(),bank=craft.bank(),heave=craft.mechanics().heave(1),nose=craft.mechanics().nose(1);
        Frame frame;
        synchronized(FRAMES){frame=FRAMES.get(craft);}
        if(frame!=null && frame.pos.equals(pos) && frame.yaw==yaw && frame.bank==bank
                && frame.heave==heave && frame.nose==nose)return frame.sites;
        var points=posed(pos,yaw,bank,heave,nose);
        synchronized(FRAMES){FRAMES.put(craft,new Frame(pos,yaw,bank,heave,nose,points));}
        return points;
    }

    static List<Vec3> posed(Vec3 pos,float yaw,float bank,float heave,float nose) {
        var root=new Matrix4f().rotateY((float)Math.toRadians(yaw)).rotateZ((float)Math.toRadians(bank))
                .translate(0,heave,0).rotateX(nose);
        var result=new ArrayList<Vec3>(LOCAL.size());
        var tmp=new Vector3f();
        for(var p:LOCAL){
            root.transformPosition(tmp.set((float)p.x,(float)p.y,(float)p.z));
            result.add(pos.add(tmp.x,tmp.y,tmp.z));
        }
        return List.copyOf(result);
    }

    public static boolean inRange(Vec3 eye,BlackwatchHelicopter craft,double range) {
        if(!Double.isFinite(range)||range<0)return false;
        double limit=range*range+1e-6;
        for(var site:sites(craft))if(eye.distanceToSqr(site)<=limit)return true;
        return false;
    }

    public static Vec3 visible(Player player,BlackwatchHelicopter craft,double range) {
        Vec3 eye=player.getEyePosition();
        return firstVisible(sites(craft),eye,range,point->CombatTargeting.clearRay(player,eye,point));
    }

    public static Vec3 firstVisible(List<Vec3> points,Vec3 eye,double range,Predicate<Vec3> clear) {
        if(!Double.isFinite(range)||range<0)return null;
        double limit=range*range+1e-6;
        for(var site:points)if(eye.distanceToSqr(site)<=limit&&clear.test(site))return site;
        return null;
    }
}
