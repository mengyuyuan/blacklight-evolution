package com.codex.blacklight.client.model;

import com.codex.blacklight.client.vehicle.VehicleBreakup;
import com.codex.blacklight.client.vehicle.VehicleBreakup.Piece;
import com.codex.blacklight.client.vehicle.VehicleWreckPhysics;
import com.codex.blacklight.military.vehicle.VehicleDestruction.Chassis;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The same set of interpolated components drives the mesh, hot spots, sound and debris. */
public final class VehicleWreck {
    public record Component(Piece id, ModelPart mesh, VehicleWreckPhysics body) {}
    private final VehicleBreakup breakup;
    private final VehicleWreckPhysics hull;
    private final List<Component> components;
    private int age;

    public VehicleWreck(VehicleBreakup breakup,Vec3 origin,float yaw,float turret,float pitch,float rotor){
        this(breakup,origin,yaw,turret,pitch,rotor,null);
    }
    public VehicleWreck(VehicleBreakup breakup,Vec3 origin,float yaw,float turret,float pitch,float rotor,
                        VehicleWreckRig.Cache cache){
        this.breakup=breakup;
        var assemblies=cache==null?new VehicleWreckRig(breakup,turret,pitch,rotor).assemblies()
                :cache.get(breakup,turret,pitch,rotor);
        var orientation=new Quaternionf().rotationY((float)Math.toRadians(yaw)).rotateZ((float)breakup.tilt());
        var bodies=new ArrayList<Component>();
        var random=new Random(breakup.hit().variation()*3709L);
        for(var assembly:assemblies){
            var launch=breakup.launch(assembly.id(),assembly.shape().center);
            if(assembly.id()!=Piece.HULL&&!launch.pinned()){
                // Small per-wreck differences without changing the struck side, blade tangent or sequence.
                launch=new VehicleBreakup.Launch(launch.tick(),launch.speed().scale(.944+.112*random.nextDouble()),
                        launch.spin().scale(.9+.2*random.nextDouble()),launch.material(),launch.hinge());
            }
            var body=new VehicleWreckPhysics(assembly.shape(),launch,origin,orientation);
            bodies.add(new Component(assembly.id(),assembly.mesh(),body));
        }
        if(bodies.get(0).id()!=Piece.HULL)throw new IllegalStateException("missing supporting chassis");
        components=List.copyOf(bodies);
        hull=components.get(0).body();
    }
    public VehicleBreakup breakup(){return breakup;}
    public VehicleWreckPhysics hull(){return hull;}
    public List<Component> components(){return components;}
    public int age(){return age;}
    public VehicleWreckPhysics.Strike advance(VehicleWreckPhysics.Terrain terrain,boolean wet){
        age++;
        if(breakup.type()==Chassis.TANK&&age==breakup.burst())
            hull.kick(new Vec3(-breakup.side()*.071,-.105,.022),new Vec3(.01,0,.038*breakup.side()));
        VehicleWreckPhysics.Strike loudest=null;
        for(var c:components){
            var impact=c.body.tick(terrain,hull,age,wet);
            if(impact!=null&&(loudest==null||impact.speed()>loudest.speed()))loudest=impact;
        }
        return loudest;
    }
}
