package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.client.vehicle.VehicleBreakup.Launch;
import com.codex.blacklight.client.vehicle.VehicleBreakup.Material;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/** Local rigid-body simulation. Collision impulses change visual components only.
 * Positions stay in doubles even near the world border. Angular velocity is in world axes. */
public final class VehicleWreckPhysics {
    @FunctionalInterface public interface Terrain {
        /** Block-local boxes, empty for air or unavailable data. */
        List<AABB> at(int x,int y,int z);
    }
    public record Strike(Vec3 at,double speed,Vec3 normal,Material material) {}
    private static final Vec3 UP=new Vec3(0,1,0);
    private static final double SLOP=.0007;
    private final VehicleWreckShape shape;
    private final Launch launch;
    private final Matrix3f basis=new Matrix3f();
    private final Quaternionf rotation=new Quaternionf(),previousRotation=new Quaternionf();
    private final Contact contact=new Contact();
    private Vec3 at,previous,speed=Vec3.ZERO,spin=Vec3.ZERO;
    private int quiet,down;
    private boolean free,grounded;
    private Vec3 support;
    private Strike strike;
    private int sinceSound=6;

    public VehicleWreckPhysics(VehicleWreckShape shape,Launch launch,Vec3 origin,Quaternionf initial){
        this.shape=shape;
        this.launch=launch;
        rotation.set(initial).normalize();
        basis.set(rotation);
        previousRotation.set(rotation);
        previous=at=origin.add(rotate(shape.center));
        if(launch.tick()==0)release(Vec3.ZERO,Vec3.ZERO,1);
    }

    public Launch launch(){return launch;}
    public VehicleWreckShape shape(){return shape;}
    public boolean free(){return free;}
    public boolean sleeping(){return quiet>=7;}
    public Vec3 position(){return at;}
    public Vec3 velocity(){return speed;}
    public Vec3 spin(){return spin;}
    public Vec3 point(Vec3 pivot){return at.add(rotate(pivot.subtract(shape.center)));}
    public Vec3 position(float alpha){return previous.lerp(at,alpha);}
    /** Radius measured from every posed mesh corner around its own mass centre.
     * Covers the entire part through rotation, including detached rotors and barrels. */
    public AABB renderBounds(float alpha){
        var center=position(alpha);
        return new AABB(center,center).inflate(shape.radius+.125);
    }
    public Quaternionf orientation(float alpha){return new Quaternionf(previousRotation).slerp(rotation,alpha);}
    /** Fade only the local component obscuring the eye or its view of
     * the dismounted player. Never change the trajectory for a camera. */
    public float visibility(Vec3 eye,Vec3 focus,float alpha){
        double reach=shape.radius+1.25;
        if(eye!=focus)reach+=eye.distanceTo(focus);
        double x=eye.x-(previous.x+alpha*(at.x-previous.x));
        double y=eye.y-(previous.y+alpha*(at.y-previous.y));
        double z=eye.z-(previous.z+alpha*(at.z-previous.z));
        if(x*x+y*y+z*z>=reach*reach)return 1;
        var inverse=orientation(alpha).conjugate();
        var a=rotated(inverse,new Vec3(x,y,z));
        var b=focus==eye?a:rotated(inverse,focus.subtract(position(alpha)));
        double t=Math.min(1,Math.max(0,(shape.clearance(a,b,.68)-.14)/.54));
        return (float)(t*t*(3-2*t));
    }
    public Vec3 point(Vec3 pivot,float alpha){
        return position(alpha).add(rotated(orientation(alpha),pivot.subtract(shape.center)));
    }
    public static Vec3 rotated(Quaternionf q,Vec3 v){
        var dst=q.transform(new Vector3f((float)v.x,(float)v.y,(float)v.z));
        return new Vec3(dst.x,dst.y,dst.z);
    }
    private Vec3 rotate(Vec3 v){return rotated(rotation,v);}
    private void release(Vec3 carry,Vec3 omega,double intensity){
        free=true;
        speed=rotate(launch.speed()).scale(intensity).add(carry);
        spin=rotate(launch.spin()).scale(intensity).add(omega);
    }
    public void kick(Vec3 delta,Vec3 turn) {
        speed=speed.add(rotate(delta));
        spin=spin.add(rotate(turn));
        quiet=0;
    }

    private void follow(VehicleWreckPhysics hull,int tick){
        rotation.set(hull.rotation);
        var hinge=launch.hinge();
        Vec3 anchor=shape.center;
        if(hinge!=null){
            int end=launch.pinned()?hinge.lead():launch.tick();
            double u=Math.max(0,Math.min(1,(tick-end+hinge.lead())/(double)hinge.lead()));
            double f=u*u*(3-2*u);
            if(launch.pinned())f+=Math.sin(Math.max(0,tick-end)*.7)*.135*Math.exp(-Math.max(0,tick-end)*.21);
            var r=hinge.angle().scale(f);
            rotation.rotateZYX((float)r.z,(float)r.y,(float)r.x);
            anchor=hinge.pin();
        }
        at=hull.point(anchor).add(rotate(shape.center.subtract(anchor)));
        if(tick>=launch.tick()){
            var lever=at.subtract(hull.at);
            var carry=hull.speed.add(hull.spin.cross(lever));
            // Launch vectors are authored in chassis axes, not those of an already swung door.
            speed=carry.add(hull.rotate(launch.speed()));
            spin=hull.spin.add(hull.rotate(launch.spin()));
            free=true;
        }
    }

    /** One step per world tick. Return the strongest new contact, at most once per four ticks. */
    public Strike tick(Terrain terrain,VehicleWreckPhysics hull,int tick,boolean wet){
        previous=at;
        previousRotation.set(rotation);
        strike=null;
        sinceSound++;
        if(!free){
            follow(hull,tick);
            return null;
        }
        if(sleeping()){
            if(tick%6!=0 || support!=null&&supported(terrain,support))return null;
            quiet=0;
        }
        grounded=false;
        double tipSpeed=speed.length()+spin.length()*shape.radius;
        int steps=(int)Math.max(tipSpeed<.31?4:2,Math.min(12,Math.ceil(tipSpeed/.135)));
        double dt=1.0/steps;
        for(int i=0;i<steps;i++){
            speed=speed.add(0,-(wet?.024:.048)*dt,0);
            if(speed.y< -1.36)speed=new Vec3(speed.x,-1.36,speed.z);
            at=at.add(speed.scale(dt));
            // Pre-multiply the rotation: the contact solver reports world-space torques.
            if(spin.lengthSqr()>1e-11)rotation.integrate((float)dt,(float)spin.x,(float)spin.y,(float)spin.z).normalize();
            basis.set(rotation);
            down=lowestPoint();
            for(int pass=0;pass<3;pass++){
                if(!contacts(terrain))break;
                solve();
            }
        }
        double brake=grounded?launch.material().rolling:1;
        speed=speed.scale(wet?.79:.993);
        spin=spin.scale((wet?.78:.990)*brake);
        if(grounded){
            double slide=launch.material()==Material.RUBBER?.986:brake;
            speed=speed.multiply(slide,.91,slide);
        }
        if(grounded && speed.lengthSqr()<.0025 && spin.lengthSqr()*Math.min(6,shape.radius*shape.radius)<.011){
            // Damp alternating edge contacts after a sustained low-energy landing.
            // Keep rolling tyres mobile until their centre has slowed as well.
            quiet++;
            if(quiet>=3){
                double brakeAtRest=launch.material()==Material.RUBBER?.85:.62;
                spin=spin.scale(brakeAtRest);
                speed=speed.scale(brakeAtRest);
            }
            if(quiet>=7){speed=Vec3.ZERO;spin=Vec3.ZERO;}
        }else quiet=0;
        if(strike!=null)sinceSound=0;
        return strike;
    }

    private static boolean supported(Terrain terrain,Vec3 p){
        int x=(int)Math.floor(p.x),y=(int)Math.floor(p.y-.035),z=(int)Math.floor(p.z);
        for(var box:terrain.at(x,y,z))if(box.contains(p.x-x,p.y-y-.035,p.z-z))return true;
        return false;
    }

    private static final class Contact {
        double x,y,z,depth;
        int nx,ny,nz;
        void candidate(double x,double y,double z,double depth,int nx,int ny,int nz){
            if(depth<=this.depth)return;
            this.x=x;this.y=y;this.z=z;this.depth=depth;
            this.nx=nx;this.ny=ny;this.nz=nz;
        }
    }

    private int lowestPoint(){
        float x=basis.m01(),y=basis.m11(),z=basis.m21();
        float best=Float.MAX_VALUE;
        int low=0;
        float[] v=shape.vertices;
        for(int i=0;i<v.length;i+=3){
            float dy=x*v[i]+y*v[i+1]+z*v[i+2];
            if(dy<best){best=dy;low=i;}
        }
        return low;
    }

    private static boolean inside(Terrain terrain,int x,int y,int z,double u,double v,double w){
        for(var box:terrain.at(x,y,z))if(box.contains(u,v,w))return true;
        return false;
    }

    private boolean contacts(Terrain terrain){
        contact.depth=0;
        double[] samples=shape.samples;
        for(int i=-3;i<samples.length;i+=3){
            double a=i<0?shape.vertices[down]:samples[i];
            double b=i<0?shape.vertices[down+1]:samples[i+1];
            double c=i<0?shape.vertices[down+2]:samples[i+2];
            double rx=basis.m00()*a+basis.m10()*b+basis.m20()*c;
            double ry=basis.m01()*a+basis.m11()*b+basis.m21()*c;
            double rz=basis.m02()*a+basis.m12()*b+basis.m22()*c;
            double x=at.x+rx,y=at.y+ry,z=at.z+rz;
            int ix=(int)Math.floor(x),iy=(int)Math.floor(y),iz=(int)Math.floor(z);
            for(AABB box:terrain.at(ix,iy,iz)){
                double u=x-ix,v=y-iy,w=z-iz;
                if(u<box.minX||u>box.maxX||v<box.minY||v>box.maxY||w<box.minZ||w>box.maxZ)continue;
                // Never push through a seam between solid neighbours. Rotation can
                // leave a second corner embedded even after the first contact was solved.
                double d=Double.MAX_VALUE;
                int nx=0,ny=0,nz=0;
                if(box.maxY<1||!inside(terrain,ix,iy+1,iz,u,0,w)){d=box.maxY-v;ny=1;}
                if(v-box.minY<d&&(box.minY>0||!inside(terrain,ix,iy-1,iz,u,.999999,w))){d=v-box.minY;ny=-1;}
                if(u-box.minX<d&&(box.minX>0||!inside(terrain,ix-1,iy,iz,.999999,v,w))){d=u-box.minX;nx=-1;ny=0;}
                if(box.maxX-u<d&&(box.maxX<1||!inside(terrain,ix+1,iy,iz,0,v,w))){d=box.maxX-u;nx=1;ny=0;}
                if(w-box.minZ<d&&(box.minZ>0||!inside(terrain,ix,iy,iz-1,u,v,.999999))){d=w-box.minZ;nz=-1;ny=nx=0;}
                if(box.maxZ-w<d&&(box.maxZ<1||!inside(terrain,ix,iy,iz+1,u,v,0))){d=box.maxZ-w;nz=1;ny=nx=0;}
                if(d!=Double.MAX_VALUE)contact.candidate(rx,ry,rz,d,nx,ny,nz);
                else contact.candidate(rx,ry,rz,box.maxY-v,0,1,0);
            }
        }
        return contact.depth>0;
    }

    /** Inverse inertia rotates with the object. Mass cancels against immovable terrain. */
    private Vec3 turn(Vec3 torque){
        var i=shape.inverseInertia;
        double x=(basis.m00()*torque.x+basis.m01()*torque.y+basis.m02()*torque.z)*i.x;
        double y=(basis.m10()*torque.x+basis.m11()*torque.y+basis.m12()*torque.z)*i.y;
        double z=(basis.m20()*torque.x+basis.m21()*torque.y+basis.m22()*torque.z)*i.z;
        return new Vec3(basis.m00()*x+basis.m10()*y+basis.m20()*z,
                basis.m01()*x+basis.m11()*y+basis.m21()*z,
                basis.m02()*x+basis.m12()*y+basis.m22()*z);
    }
    private double impulse(Vec3 lever,Vec3 axis,double correction,double limit){
        var r=lever.cross(axis);
        var torque=turn(r);
        double j=Math.min(limit,correction/(1+torque.dot(r)));
        speed=speed.add(axis.scale(j));
        spin=spin.add(torque.scale(j));
        return j;
    }

    private void solve(){
        var n=contact.ny==1?UP:new Vec3(contact.nx,contact.ny,contact.nz);
        Vec3 lever=new Vec3(contact.x,contact.y,contact.z);
        at=at.add(n.scale(contact.depth+SLOP));
        if(n==UP){
            grounded=true;
            support=at.add(lever);
        }
        double closing=-speed.add(spin.cross(lever)).dot(n);
        if(closing<=0)return;
        var material=launch.material();
        double normal=impulse(lever,n,closing*(closing>.091?1+material.bounce:1),Double.MAX_VALUE);
        var sliding=speed.add(spin.cross(lever));
        var tangent=sliding.subtract(n.scale(sliding.dot(n)));
        double length=tangent.length();
        if(length>.0001)impulse(lever,tangent.scale(-1/length),length,normal*material.grip);
        if(sinceSound>=4&&closing>.128&&(strike==null||closing>strike.speed))
            strike=new Strike(at.add(lever),closing,n,material);
    }
}
