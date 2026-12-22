package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleSuspension;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;

/**
 * A wheel rolls onto the edge of a slab before its centre crosses the edge.
 * Read actual collision boxes, including partial blocks. The cache contains
 * numbers/shapes only, never the level or its vehicle. Shadow passes reuse
 * the two tick samples and never tick a spring or request a chunk.
 */
public final class VehicleRoad {
    private static final Map<MilitaryVehicle,VehicleRoad> ROADS=new WeakHashMap<>();
    private final VehicleSuspension suspension;
    private double[] previous, current, oldRoad, road;
    private int tick=Integer.MIN_VALUE, lastRead=Integer.MIN_VALUE;
    private double x, y, z;
    private float yaw;
    private final BlockPos.MutableBlockPos cursor=new BlockPos.MutableBlockPos();
    // The longest chassis spans less than 12 columns along either world axis.
    private final Column[] columns=new Column[256];

    private VehicleRoad(VehicleSuspension.Layout layout){
        suspension=new VehicleSuspension(layout);
        current=new double[layout.size()*2];
        previous=current.clone();
        road=new double[layout.beltSamples()*2];
        oldRoad=road.clone();
    }

    public static VehicleSuspension sample(MilitaryVehicle v, VehicleSuspension.Layout layout,
                                           float partial,double renderY){
        VehicleRoad road=ROADS.get(v);
        if(road==null||road.suspension.layout()!=layout){
            road=new VehicleRoad(layout);
            ROADS.put(v,road);
        }
        if(road.tick!=v.tickCount)road.read(v);
        road.suspension.fit(road.previous,road.current,partial,renderY,road.oldRoad,road.road);
        return road.suspension;
    }

    /** Camera setup precedes entity rendering. Use this frame's support
     * plane for the cabin too. A later render at the same time is idempotent. */
    static VehicleDrivingAnimation.FramePose forRider(MilitaryVehicle v,float partial){
        var road=ROADS.get(v);
        if(road==null||v.distanceToSqr(net.minecraft.client.Minecraft.getInstance()
                .gameRenderer.getMainCamera().getPosition())>64*64)return VehicleDrivingAnimation.current(v);
        var pos=v.getPosition(partial);
        var contact=sample(v,road.suspension.layout(),partial,pos.y);
        return VehicleDrivingAnimation.update(v,pos,Mth.rotLerp(partial,v.yRotO,v.getYRot()),partial,0,0,contact);
    }

    static boolean recent(MilitaryVehicle v){
        var r=ROADS.get(v);
        return r!=null&&Math.abs(v.tickCount-r.tick)<=2;
    }

    /** Use the actual leading/trailing axle, even during a pivot turn. */
    static net.minecraft.world.phys.Vec3 footprint(MilitaryVehicle v,boolean right,boolean front){
        var r=ROADS.get(v);
        if(r==null||Math.abs(v.tickCount-r.tick)>2)return null;
        var l=r.suspension.layout();
        int index=l.tracks()==front?l.size()-1:0;
        double x=(right?1:-1)*l.halfTrack(),z=l.station(index);
        double y=r.current[index+(right?l.size():0)];
        return new net.minecraft.world.phys.Vec3(x,0,z).yRot((float)Math.toRadians(r.yaw)).add(r.x,y,r.z);
    }

    private void read(MilitaryVehicle v){
        int now=v.tickCount;
        boolean discontinuity=now-tick!=1||Math.abs(v.getY()-y)>1.51
                ||v.distanceToSqr(x,y,z)>6.25||Math.abs(Mth.wrapDegrees(v.getYRot()-yaw))>28;
        tick=now;
        if(!discontinuity&&v.getX()==x&&v.getY()==y&&v.getZ()==z&&v.getYRot()==yaw&&now-lastRead<6){
            System.arraycopy(current,0,previous,0,current.length);
            System.arraycopy(road,0,oldRoad,0,road.length);
            return;
        }
        double[] swap=previous; previous=current; current=swap;
        swap=oldRoad;oldRoad=road;road=swap;
        x=v.getX();y=v.getY();z=v.getZ();yaw=v.getYRot();lastRead=now;
        var layout=suspension.layout();
        double a=Math.toRadians(yaw),c=Math.cos(a),s=Math.sin(a);
        for(int side=0;side<2;side++){
            double dx=(side==0?-1:1)*layout.halfTrack();
            int size=layout.tracks()?layout.beltSamples():layout.size();
            for(int i=0;i<size;i++){
                double dz=layout.tracks()?layout.beltZ(i):layout.station(i);
                double h=height(v.level(),x+dx*c+dz*s,z+dz*c-dx*s,c,s,layout.tracks());
                if(!Double.isFinite(h))h=y;
                if(layout.tracks()){
                    road[side*size+i]=h;
                    if((i&3)==0)current[side*layout.size()+(i>>2)]=h;
                }else current[side*size+i]=h;
            }
        }
        if(discontinuity){
            System.arraycopy(current,0,previous,0,current.length);
            System.arraycopy(road,0,oldRoad,0,road.length);
        }
    }

    private static final class Column {
        int read;
        double top;
        int base;
        List<AABB> local;
    }
    private Column column(Level level,int bx,int bz){
        int slot=((bx&15)<<4)|(bz&15);
        var col=columns[slot];
        if(col==null)columns[slot]=col=new Column();
        else if(col.read==tick)return col;
        col.read=tick;
        col.top=Double.NEGATIVE_INFINITY;
        col.local=null;
        int limit=Mth.floor(y+.08);
        cursor.set(bx,limit,bz);
        if(!level.hasChunkAt(cursor))return col;
        for(int by=limit;by>=limit-3;by--){
            cursor.setY(by);
            var block=level.getBlockState(cursor);
            if(block.isAir())continue;
            var shape=block.getCollisionShape(level,cursor);
            if(shape.isEmpty())continue;
            if(shape==Shapes.block()){
                if(by+1<=y+.08)col.top=by+1;
            }else{
                col.base=by;
                col.local=shape.toAabbs();
            }
            break;
        }
        return col;
    }

    private double height(Level level,double px,double pz,double c,double s,boolean track){
        int bx=Mth.floor(px),bz=Mth.floor(pz);
        double best=Double.NEGATIVE_INFINITY;
        for(int i=bx-1;i<=bx+1;i++)for(int j=bz-1;j<=bz+1;j++){
            double dx=Math.max(i-px,Math.min(0,i+1-px));
            double dz=Math.max(j-pz,Math.min(0,j+1-pz));
            double fall=edgeDrop(dx,dz,c,s,track);
            if(fall>1.75)continue;
            var col=column(level,i,j);
            if(col.local==null){
                best=Math.max(best,col.top-fall);
            }else for(var box:col.local){
                double h=col.base+box.maxY;
                if(h<=best||h>y+.08)continue;
                double u=Math.max(i+box.minX-px,Math.min(0,i+box.maxX-px));
                double v=Math.max(j+box.minZ-pz,Math.min(0,j+box.maxZ-pz));
                best=Math.max(best,h-edgeDrop(u,v,c,s,track));
            }
        }
        return best<y-1.55?Double.NaN:best;
    }

    /** Rounded contact envelope with a narrow shoulder. The quartic tail
     * keeps a full-block step continuous even when taller than the tyre. */
    static double edgeDrop(double dx,double dz,double c,double s,boolean track){
        double along=dx*s+dz*c;
        double side=dx*c-dz*s;
        double q=along*along*(track?.84:.79)+side*side*(track?3.35:5.2);
        return q*(1+1.65*q);
    }
}
