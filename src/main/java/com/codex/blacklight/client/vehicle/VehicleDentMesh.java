package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.military.vehicle.PlateImpact.Field;
import com.codex.blacklight.military.vehicle.VehicleDeformation.Dent;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Displaces the actual receiving skin, preserving the original render type,
 * vertex colours, UVs, overlay and per-corner light. Undamaged faces pass through. */
public final class VehicleDentMesh extends com.codex.blacklight.forge.ForgeVertexConsumer {
    private final VertexConsumer out;
    private final com.codex.blacklight.client.renderer.ShaderQuads page;
    private final Matrix4f inverse, pose;
    private final Field[] fields, touching;
    private final HullKinetics.Frame frame;
    private final Grid grid;
    private final boolean triangles;
    private final Vertex[] quad = {new Vertex(),new Vertex(),new Vertex(),new Vertex()};
    private int index, count;

    /** Two scanlines of samples are reused across a draw. At most MAX_SIDE
     * samples per axis, even on giant third party aircraft and ship meshes. */
    static final class Grid {
        static final int MAX_SIDE = 80;
        final Vertex[] top = new Vertex[MAX_SIDE + 1], bottom = new Vertex[MAX_SIDE + 1];
        final float[] u = new float[MAX_SIDE + 1], v = new float[MAX_SIDE + 1];
        final Vector3f normal = new Vector3f(), edge = new Vector3f();
        final double lod;
        int remaining;
        Grid(double distanceSquared) {
            lod = distanceSquared > 28*28 ? 4 : distanceSquared > 15*15 ? 2.3 : 1;
            remaining = (int)(12288 / (lod*lod));
        }

        static int knots(float[] axis, double length, double min, double max, double stride) {
            axis[0] = 0;
            int count = 0;
            if (length > stride && min < max) {
                int steps = Math.min(MAX_SIDE - 2, (int)Math.ceil((max - min)*length/stride));
                if (min > 0) axis[++count] = (float)min;
                for (int i = 1; i < steps; i++) axis[++count] = (float)(min + (max - min)*i/steps);
                if (max < 1) axis[++count] = (float)max;
            }
            axis[++count] = 1;
            return count;
        }
    }

    static final class Vertex {
        final Vector3f pos = new Vector3f(), local = new Vector3f();
        float u, v, nx, ny, nz;
        int color, overlay, light;
        boolean moved;
    }

    public VehicleDentMesh(VertexConsumer out, PoseStack stack, List<Dent> dents) {
        this(out, stack.last().pose(), dents, false, HullKinetics.frame());
    }

    VehicleDentMesh(VertexConsumer out, Matrix4f base, List<Dent> dents, boolean triangles, HullKinetics.Frame frame) {
        this(out, base, dents, triangles, frame, null);
    }

    public VehicleDentMesh(VertexConsumer out, PoseStack stack, List<Dent> dents,
                           com.codex.blacklight.client.renderer.ShaderQuads page) {
        this(out, stack.last().pose(), dents, false, HullKinetics.frame(), page);
    }

    private VehicleDentMesh(VertexConsumer out, Matrix4f base, List<Dent> dents, boolean triangles,
                            HullKinetics.Frame frame, com.codex.blacklight.client.renderer.ShaderQuads page) {
        this.out = out;
        this.page = page;
        this.pose = new Matrix4f(base);
        this.inverse = new Matrix4f(base).invert();
        this.triangles = triangles;
        this.frame = frame;
        grid = frame == null ? new Grid(base.m30()*base.m30()+base.m31()*base.m31()+base.m32()*base.m32()) : frame.grid;
        fields = new Field[dents.size()];
        touching = new Field[fields.length];
        for (int i = 0; i < fields.length; i++) {
            var d = dents.get(i);
            fields[i] = new Field(d, frame == null ? Double.POSITIVE_INFINITY : frame.age(d));
            if (frame != null) frame.attach(fields[i], pose);
        }
    }

    @Override public void addVertex(float x, float y, float z, int color, float u, float v,
                                     int overlay, int light, float nx, float ny, float nz) {
        Vertex p = quad[index];
        p.pos.set(x, y, z);
        p.color = color;
        p.u = u;
        p.v = v;
        p.overlay = overlay;
        p.light = light;
        p.nx = nx;
        p.ny = ny;
        p.nz = nz;
        commit();
    }

    private void commit() {
        var p = quad[index];
        inverse.transformPosition(p.pos, p.local);
        if (++index == (triangles ? 3 : 4)) {
            if (triangles) quad[3] = quad[2];
            face();
            index = 0;
        }
    }

    /**
     * A frame may need every face to find a new contact. Otherwise, test a
     * closed box once in exactly the same local space as face(). When all
     * dents miss its bounds, the six quads would just be copied unchanged.
     */
    public com.codex.blacklight.client.renderer.ShaderQuads undamagedBox(Vector3f[] points) {
        if (page==null || index!=0 || triangles || points.length!=8 || frame!=null && frame.searching()) return null;
        var q=quad[0].local;
        inverse.transformPosition(points[0],q);
        float x0=q.x, x1=q.x, y0=q.y, y1=q.y, z0=q.z, z1=q.z;
        for (int i=1;i<8;i++) {
            inverse.transformPosition(points[i],q);
            x0=Math.min(x0,q.x); x1=Math.max(x1,q.x);
            y0=Math.min(y0,q.y); y1=Math.max(y1,q.y);
            z0=Math.min(z0,q.z); z1=Math.max(z1,q.z);
        }
        for (var field : fields) {
            var p=field.dent.point();
            double r=field.reach;
            if (!(p.x+r<x0 || p.x-r>x1 || p.y+r<y0 || p.y-r>y1 || p.z+r<z0 || p.z-r>z1)) return null;
        }
        return page;
    }

    private void raw() {
        for (int i = 0; i < (triangles ? 3 : 4); i++) {
            Vertex v = quad[i];
            emit(v, v.nx, v.ny, v.nz);
        }
    }

    private void face() {
        var a = quad[0].local;
        var b = quad[1].local;
        var c = quad[2].local;
        var d = quad[3].local;
        if (frame != null && frame.searching()) frame.consider(a, b, c, d);
        float minX = Math.min(Math.min(a.x,b.x), Math.min(c.x,d.x));
        float minY = Math.min(Math.min(a.y,b.y), Math.min(c.y,d.y));
        float minZ = Math.min(Math.min(a.z,b.z), Math.min(c.z,d.z));
        float maxX = Math.max(Math.max(a.x,b.x), Math.max(c.x,d.x));
        float maxY = Math.max(Math.max(a.y,b.y), Math.max(c.y,d.y));
        float maxZ = Math.max(Math.max(a.z,b.z), Math.max(c.z,d.z));
        count = 0;
        double stride = .16;
        for (var f : fields) {
            var p = f.dent.point();
            double r = f.reach;
            if (p.x + r < minX || p.x - r > maxX || p.y + r < minY || p.y - r > maxY
                    || p.z + r < minZ || p.z - r > maxZ) continue;
            if (outside(f, f.dent.inward(), f.thickness) || outside(f, f.side, f.dent.radius())
                    || outside(f, f.up, f.dent.radius())) continue;
            touching[count++] = f;
            stride = Math.min(stride, f.step);
        }
        if (count == 0) { raw(); return; }

        // Keep the original rim of large planar faces, using finer knots only
        // in the projection of the impact. Curved/skewed faces use the full UV domain.
        double lu = a.distance(b), lv = a.distance(d);
        double loU = 0, hiU = 1, loV = 0, hiV = 1;
        var u = grid.edge.set(b).sub(a);
        var v = grid.normal.set(d).sub(a);
        if (!triangles && lu > .01 && lv > .01 && Math.abs(u.dot(v)) < .002*lu*lv
                && Math.abs(a.x+c.x-b.x-d.x)+Math.abs(a.y+c.y-b.y-d.y)+Math.abs(a.z+c.z-b.z-d.z) < .001) {
            loU = loV = 1;
            hiU = hiV = 0;
            for (int i = 0; i < count; i++) {
                var f = touching[i];
                var p = f.dent.point();
                double x = p.x-a.x, y = p.y-a.y, z = p.z-a.z;
                double du = (x*u.x+y*u.y+z*u.z)/(lu*lu), dv = (x*v.x+y*v.y+z*v.z)/(lv*lv);
                double ru = f.reach/lu, rv = f.reach/lv;
                loU = Math.min(loU, Math.max(0, du-ru));
                hiU = Math.max(hiU, Math.min(1, du+ru));
                loV = Math.min(loV, Math.max(0, dv-rv));
                hiV = Math.max(hiV, Math.min(1, dv+rv));
            }
            if (loU >= hiU || loV >= hiV) { raw(); return; }
        }
        stride *= grid.lod;
        int cols, rows;
        do {
            cols = Grid.knots(grid.u, lu, loU, hiU, stride);
            rows = Grid.knots(grid.v, lv, loV, hiV, stride);
            stride *= 2;
        } while (cols*rows-1 > grid.remaining && stride < 256);
        grid.remaining = Math.max(0, grid.remaining - cols*rows + 1);
        var prev = grid.top;
        var next = grid.bottom;
        row(prev, cols, 0);
        for (int y = 1; y <= rows; y++) {
            row(next, cols, grid.v[y]);
            for (int x = 0; x < cols; x++) cell(prev[x], prev[x+1], next[x+1], next[x]);
            var swap = prev;
            prev = next;
            next = swap;
        }
    }

    private boolean outside(Field f, Vec3 axis, double extent) {
        var p = f.dent.point();
        double center = p.dot(axis);
        boolean low = true, high = true;
        for (var v : quad) {
            var q = v.local;
            double dist = q.x*axis.x + q.y*axis.y + q.z*axis.z - center;
            if (dist < extent) high = false;
            if (dist > -extent) low = false;
            if (!low && !high) return false;
        }
        return low || high;
    }

    private static float mix(float a, float b, float c, float d, float x, float y) {
        float top = a + (b-a)*x;
        return top + (d + (c-d)*x - top)*y;
    }

    private static int packed(int a, int b, int c, int d, float x, float y, int bits) {
        if (a == b && a == c && a == d) return a;
        int mask = (1 << bits) - 1, result = 0;
        for (int i = 0; i < 32; i += bits) {
            result |= Math.round(mix((a >>> i)&mask, (b >>> i)&mask, (c >>> i)&mask, (d >>> i)&mask, x, y)) << i;
        }
        return result;
    }

    private void row(Vertex[] row, int cols, float y) {
        Vertex a = quad[0], b = quad[1], c = quad[2], d = quad[3];
        for (int j = 0; j <= cols; j++) {
            var v = row[j];
            if (v == null) v = row[j] = new Vertex();
            float x = grid.u[j];
            var q = v.local;
            q.set(mix(a.local.x,b.local.x,c.local.x,d.local.x,x,y),
                    mix(a.local.y,b.local.y,c.local.y,d.local.y,x,y),
                    mix(a.local.z,b.local.z,c.local.z,d.local.z,x,y));
            double dx = 0, dy = 0, dz = 0, crease = 0, lip = 0;
            for (int i = 0; i < count; i++) {
                var field = touching[i];
                double w = field.displacement(q.x,q.y,q.z);
                var n = field.dent.inward();
                dx += w*n.x;
                dy += w*n.y;
                dz += w*n.z;
                double strain = w / Math.max(.12,field.dent.depth());
                crease = Math.max(crease, strain);
                lip = Math.max(lip,-strain);
            }
            double length2 = dx*dx+dy*dy+dz*dz;
            double scale = length2 > .36 ? .6/Math.sqrt(length2) : 1;
            v.moved = length2 > 1e-12;
            // Interpolate the untouched view-space coordinates directly. This
            // keeps shared edges bit-identical, even at high world coordinates.
            v.pos.set(mix(a.pos.x,b.pos.x,c.pos.x,d.pos.x,x,y),
                    mix(a.pos.y,b.pos.y,c.pos.y,d.pos.y,x,y),
                    mix(a.pos.z,b.pos.z,c.pos.z,d.pos.z,x,y));
            if (v.moved) {
                pose.transformDirection((float)(dx*scale),(float)(dy*scale),(float)(dz*scale),q);
                v.pos.add(q);
            }
            v.color = packed(a.color,b.color,c.color,d.color,x,y,8);
            if (v.moved) v.color = tint(v.color, crease, lip);
            v.u = mix(a.u,b.u,c.u,d.u,x,y);
            v.v = mix(a.v,b.v,c.v,d.v,x,y);
            v.overlay = packed(a.overlay,b.overlay,c.overlay,d.overlay,x,y,16);
            v.light = packed(a.light,b.light,c.light,d.light,x,y,16);
            v.nx = mix(a.nx,b.nx,c.nx,d.nx,x,y);
            v.ny = mix(a.ny,b.ny,c.ny,d.ny,x,y);
            v.nz = mix(a.nz,b.nz,c.nz,d.nz,x,y);
        }
    }

    private static int tint(int color, double crease, double lip) {
        double k = 1 - Math.min(.64, .55*crease) + Math.min(.32, lip*.91);
        int r = Math.min(255, (int)(((color >>> 16)&255)*k));
        int g = Math.min(255, (int)(((color >>> 8)&255)*k));
        int b = Math.min(255, (int)((color&255)*k));
        return (color & 0xff000000) | (r << 16) | (g << 8) | b;
    }

    private void cell(Vertex a, Vertex b, Vertex c, Vertex d) {
        var n = grid.normal;
        boolean recalc = a.moved || b.moved || c.moved || d.moved;
        if (recalc) {
            // Crossing diagonals averages both triangle normals of a warped cell.
            n.set(c.pos).sub(a.pos).cross(grid.edge.set(d.pos).sub(b.pos));
            recalc = n.lengthSquared() > 1e-15F;
            if (recalc) {
                n.normalize();
                if (n.x*a.nx + n.y*a.ny + n.z*a.nz < 0) n.negate();
            }
        }
        if (recalc) {
            emit(a,n.x,n.y,n.z);
            emit(b,n.x,n.y,n.z);
            emit(c,n.x,n.y,n.z);
            if (triangles) { emit(a,n.x,n.y,n.z); emit(c,n.x,n.y,n.z); }
            emit(d,n.x,n.y,n.z);
        } else {
            emit(a,a.nx,a.ny,a.nz);
            emit(b,b.nx,b.ny,b.nz);
            emit(c,c.nx,c.ny,c.nz);
            if (triangles) { emit(a,a.nx,a.ny,a.nz); emit(c,c.nx,c.ny,c.nz); }
            emit(d,d.nx,d.ny,d.nz);
        }
    }

    private void emit(Vertex v, float nx, float ny, float nz) {
        // Submit only complete, tessellated vehicle quads. Foreign triangle
        // meshes and cockpit clippers continue through their own consumers.
        if (page != null) {
            page.vertex(v.pos.x,v.pos.y,v.pos.z,v.color,v.u,v.v,v.overlay,v.light,nx,ny,nz);
            return;
        }
        out.vertex(v.pos.x,v.pos.y,v.pos.z).color(v.color).uv(v.u,v.v).overlayCoords(v.overlay)
                .uv2(v.light).normal(nx,ny,nz).endVertex();
    }

    // The two game versions accept both packed and chained entity vertices.
    @Override public VertexConsumer addVertex(float x,float y,float z) {
        quad[index].pos.set(x,y,z);
        return this;
    }
    @Override public VertexConsumer setColor(int r,int g,int b,int a) {
        quad[index].color = a<<24 | r<<16 | g<<8 | b;
        return this;
    }
    @Override public VertexConsumer setUv(float u,float v) {
        quad[index].u = u;
        quad[index].v = v;
        return this;
    }
    @Override public VertexConsumer setUv1(int u,int v) {
        quad[index].overlay = u | (v << 16);
        return this;
    }
    @Override public VertexConsumer setUv2(int u,int v) {
        quad[index].light = u | (v << 16);
        return this;
    }
    @Override public VertexConsumer setNormal(float x,float y,float z) {
        Vertex p = quad[index];
        p.nx = x;
        p.ny = y;
        p.nz = z;
        return this;
    }
    @Override public void endVertex() { commit(); }
}
