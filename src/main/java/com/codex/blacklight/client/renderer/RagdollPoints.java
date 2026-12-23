package com.codex.blacklight.client.renderer;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** World-space quads belonging to one connected piece during a single support
 * solve. Store the coordinates and the extrema once. Testing a translation
 * does not shift the source coordinates or allocate a second mesh. */
final class RagdollPoints implements AutoCloseable {
    private static final ThreadLocal<ArrayDeque<RagdollPoints>> AVAILABLE =
            ThreadLocal.withInitial(ArrayDeque::new);
    private final Vector3f temp = new Vector3f();
    // A large connected skin used to grow from 256 points to 16k or more
    // every tick. Reserve once from the exact component sizes, with a shared
    // retention budget (1.5 MiB of doubles per thread, regardless of rig count).
    static final int RETAINED_POINTS=65536;
    double[] xyz;
    private RagdollPoints(int capacity) { xyz=new double[3*capacity]; }
    int end;
    double minX, minY, minZ, maxX, maxY, maxZ;

    static RagdollPoints acquire() {
        return acquire(0);
    }

    static RagdollPoints acquire(int expected) {
        int capacity=256;
        while(capacity<expected && capacity<32768)capacity*=2;
        var pool=AVAILABLE.get();
        RagdollPoints points=null;
        for(var cached:pool){
            if(cached.xyz.length<3*capacity || points!=null && cached.xyz.length>=points.xyz.length)continue;
            points=cached;
            if(points.xyz.length==3*capacity)break;
        }
        if(points!=null)pool.remove(points);
        else points=new RagdollPoints(capacity);
        points.minX = points.minY = points.minZ = Double.POSITIVE_INFINITY;
        points.maxX = points.maxY = points.maxZ = Double.NEGATIVE_INFINITY;
        points.end = 0;
        return points;
    }

    static RagdollPoints of(List<Vec3> source) {
        var result = acquire(source.size());
        for (var p : source) result.add(p.x, p.y, p.z);
        return result;
    }

    void append(Vec3 p, Vec3 center, float scale, Quaternionf rotation, Vec3 position) {
        temp.set((float)((p.x - center.x) * scale), (float)((p.y - center.y) * scale),
                (float)((p.z - center.z) * scale));
        rotation.transform(temp);
        add(position.x + temp.x, position.y + temp.y, position.z + temp.z);
    }

    private void add(double x, double y, double z) {
        if (end == xyz.length) xyz = Arrays.copyOf(xyz, xyz.length * 2);
        xyz[end++] = x;
        xyz[end++] = y;
        xyz[end++] = z;
        minX = Math.min(x, minX);
        minY = Math.min(y, minY);
        minZ = Math.min(z, minZ);
        maxX = Math.max(x, maxX);
        maxY = Math.max(y, maxY);
        maxZ = Math.max(z, maxZ);
    }

    AABB bounds() {
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    @Override public void close() {
        if(xyz.length>3*32768)return;
        var pool=AVAILABLE.get();
        int used=xyz.length;
        for(var cached:pool)used+=cached.xyz.length;
        while(used>3*RETAINED_POINTS || pool.size()>=20){
            // Keep capacity for the recurring large pieces without retaining an
            // unbounded set of arrays for small transient fragments.
            RagdollPoints smallest=null;
            for(var cached:pool)if(smallest==null||cached.xyz.length<smallest.xyz.length)smallest=cached;
            if(smallest==null || smallest.xyz.length>=xyz.length)return;
            used-=smallest.xyz.length;
            pool.remove(smallest);
        }
        pool.addFirst(this);
    }
}
