package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.util.RenderUtils;

/** A spider cube is rigid within its animated bone. Bake its pivot and rotation only once. */
public final class SpiderBoneMesh {
    // A face contains a normal, the flat-cube normal correction, then four XYZ/UV vertices.
    private static final int FACE=24;
    private static final int SHADOW_GRID=4;
    private static final float SHADER_LOD_CELL=0.085F;
    private final float[] faces;
    private final float[] shaderFaces;
    private final float[] shadowFaces;

    SpiderBoneMesh(GeoBone bone){
        int count=0;
        for(var cube:bone.getCubes())for(var quad:cube.quads())if(quad!=null)count++;
        float[] tmp=new float[count*FACE];
        var stack=new PoseStack();
        var point=new Vector3f();
        int i=0;
        for(var cube:bone.getCubes()){
            boolean thinPlate=isThinPlate(cube.size());
            float maxAreaSq=0F;
            if(thinPlate){
                for(var quad:cube.quads()){
                    if(quad==null)continue;
                    float a=quadAreaSq(quad);
                    if(a>maxAreaSq)maxAreaSq=a;
                }
            }
            stack.pushPose();
            RenderUtils.translateToPivotPoint(stack,cube);
            RenderUtils.rotateMatrixAroundCube(stack,cube);
            RenderUtils.translateAwayFromPivotPoint(stack,cube);
            var pose=stack.last();
            var size=cube.size();
            int flat=(size.y==0||size.z==0?1:0)|(size.x==0||size.z==0?2:0)|(size.x==0||size.y==0?4:0);
            for(var quad:cube.quads()){
                if(quad==null)continue;
                if(thinPlate&&!keepThinPlateQuad(quadAreaSq(quad),maxAreaSq))continue;
                pose.normal().transform(quad.normal(),point);
                tmp[i++]=point.x;tmp[i++]=point.y;tmp[i++]=point.z;tmp[i++]=flat;
                for(var vertex:quad.vertices()){
                    pose.pose().transformPosition(vertex.position(),point);
                    tmp[i++]=point.x;tmp[i++]=point.y;tmp[i++]=point.z;
                    tmp[i++]=vertex.texU();tmp[i++]=vertex.texV();
                }
            }
            stack.popPose();
        }
        faces=i==tmp.length?tmp:java.util.Arrays.copyOf(tmp,i);
        shaderFaces = bone.getCubes().size() > 48 ? buildShaderLod(faces) : null;
        shadowFaces = bone.getCubes().size() > 24 ? buildShadowHull(faces) : null;
    }

    public static float[] buildShaderLod(float[] faces) {
        int faceCount = faces.length / FACE;
        if (faceCount <= 48) return null;
        final float inv = 1F / SHADER_LOD_CELL;
        var map = new java.util.HashMap<Long, Integer>(faceCount);
        float[] bestArea = new float[faceCount];
        int[] kept = new int[faceCount];
        int keptCount = 0;
        for (int f = 0; f < faceCount; f++) {
            int i = f * FACE;
            float ax = faces[i + 4], ay = faces[i + 5], az = faces[i + 6];
            float bx = faces[i + 9], by = faces[i + 10], bz = faces[i + 11];
            float cx = faces[i + 14], cy = faces[i + 15], cz = faces[i + 16];
            float dx = faces[i + 19], dy = faces[i + 20], dz = faces[i + 21];
            float mx = (ax + bx + cx + dx) * 0.25F;
            float my = (ay + by + cy + dy) * 0.25F;
            float mz = (az + bz + cz + dz) * 0.25F;
            float e1x = cx - ax, e1y = cy - ay, e1z = cz - az;
            float e2x = dx - bx, e2y = dy - by, e2z = dz - bz;
            float px = e1y * e2z - e1z * e2y;
            float py = e1z * e2x - e1x * e2z;
            float pz = e1x * e2y - e1y * e2x;
            float areaSq = px * px + py * py + pz * pz;
            float anx = Math.abs(faces[i]), any = Math.abs(faces[i + 1]), anz = Math.abs(faces[i + 2]);
            int dir = anx >= any && anx >= anz ? (faces[i] >= 0 ? 0 : 1)
                    : (any >= anz ? (faces[i + 1] >= 0 ? 2 : 3) : (faces[i + 2] >= 0 ? 4 : 5));
            long gx = Math.max(0L, Math.min(1023L, (long) Math.floor(mx * inv) + 512L));
            long gy = Math.max(0L, Math.min(1023L, (long) Math.floor(my * inv) + 512L));
            long gz = Math.max(0L, Math.min(1023L, (long) Math.floor(mz * inv) + 512L));
            long key = (((((gx << 10) | gy) << 10) | gz) << 3) | dir;
            Integer slotObj = map.get(key);
            if (slotObj == null) {
                int slot = keptCount++;
                map.put(key, slot);
                kept[slot] = i;
                bestArea[slot] = areaSq;
            } else {
                int slot = slotObj;
                if (areaSq > bestArea[slot]) {
                    kept[slot] = i;
                    bestArea[slot] = areaSq;
                }
            }
        }
        if (keptCount >= faceCount * 0.90F) return null;
        float[] out = new float[keptCount * FACE];
        for (int s = 0; s < keptCount; s++) {
            System.arraycopy(faces, kept[s], out, s * FACE, FACE);
        }
        return out;
    }

    public static boolean isThinPlate(double sx, double sy, double sz) {
        double a = Math.abs(sx), b = Math.abs(sy), c = Math.abs(sz);
        if (a > b) { double t = a; a = b; b = t; }
        if (b > c) { double t = b; b = c; c = t; }
        if (a > b) { double t = a; a = b; b = t; }
        return a <= 0.05 && b > 0.05;
    }

    public static boolean keepThinPlateQuad(float areaSq, float maxAreaSq) {
        return areaSq >= maxAreaSq * 0.0225F;
    }

    private static boolean isThinPlate(net.minecraft.world.phys.Vec3 size) {
        return isThinPlate(size.x, size.y, size.z);
    }

    private static float quadAreaSq(software.bernie.geckolib.cache.object.GeoQuad quad) {
        var verts = quad.vertices();
        if (verts.length < 3) return 0F;
        var p0 = verts[0].position();
        var p1 = verts[1].position();
        var p2 = verts[2].position();
        float e1x = p1.x() - p0.x(), e1y = p1.y() - p0.y(), e1z = p1.z() - p0.z();
        float e2x = p2.x() - p0.x(), e2y = p2.y() - p0.y(), e2z = p2.z() - p0.z();
        float cx = e1y * e2z - e1z * e2y;
        float cy = e1z * e2x - e1x * e2z;
        float cz = e1x * e2y - e1y * e2x;
        return cx * cx + cy * cy + cz * cz;
    }

    private static float[] buildShadowHull(float[] faces) {
        if (faces.length == 0) return null;
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < faces.length; i += FACE) {
            for (int j = i + 4; j < i + FACE; j += 5) {
                float x = faces[j], y = faces[j + 1], z = faces[j + 2];
                if (x < minX) minX = x; if (x > maxX) maxX = x;
                if (y < minY) minY = y; if (y > maxY) maxY = y;
                if (z < minZ) minZ = z; if (z > maxZ) maxZ = z;
            }
        }
        final int G = SHADOW_GRID;
        final int cells = G * G * G;
        boolean[] occ = new boolean[cells];
        float[] cMinX = new float[cells], cMinY = new float[cells], cMinZ = new float[cells];
        float[] cMaxX = new float[cells], cMaxY = new float[cells], cMaxZ = new float[cells];
        java.util.Arrays.fill(cMinX, Float.POSITIVE_INFINITY);
        java.util.Arrays.fill(cMinY, Float.POSITIVE_INFINITY);
        java.util.Arrays.fill(cMinZ, Float.POSITIVE_INFINITY);
        java.util.Arrays.fill(cMaxX, Float.NEGATIVE_INFINITY);
        java.util.Arrays.fill(cMaxY, Float.NEGATIVE_INFINITY);
        java.util.Arrays.fill(cMaxZ, Float.NEGATIVE_INFINITY);
        float invX = G / Math.max(1e-4F, maxX - minX);
        float invY = G / Math.max(1e-4F, maxY - minY);
        float invZ = G / Math.max(1e-4F, maxZ - minZ);
        for (int i = 0; i < faces.length; i += FACE) {
            float sx = 0, sy = 0, sz = 0;
            for (int j = i + 4; j < i + FACE; j += 5) {
                sx += faces[j]; sy += faces[j + 1]; sz += faces[j + 2];
            }
            int cx = net.minecraft.util.Mth.clamp((int)((sx * 0.25F - minX) * invX), 0, G - 1);
            int cy = net.minecraft.util.Mth.clamp((int)((sy * 0.25F - minY) * invY), 0, G - 1);
            int cz = net.minecraft.util.Mth.clamp((int)((sz * 0.25F - minZ) * invZ), 0, G - 1);
            int idx = (cx * G + cy) * G + cz;
            occ[idx] = true;
            for (int j = i + 4; j < i + FACE; j += 5) {
                float x = faces[j], y = faces[j + 1], z = faces[j + 2];
                if (x < cMinX[idx]) cMinX[idx] = x; if (x > cMaxX[idx]) cMaxX[idx] = x;
                if (y < cMinY[idx]) cMinY[idx] = y; if (y > cMaxY[idx]) cMaxY[idx] = y;
                if (z < cMinZ[idx]) cMinZ[idx] = z; if (z > cMaxZ[idx]) cMaxZ[idx] = z;
            }
        }
        int exposed = 0;
        for (int cx = 0; cx < G; cx++) for (int cy = 0; cy < G; cy++) for (int cz = 0; cz < G; cz++) {
            int idx = (cx * G + cy) * G + cz;
            if (!occ[idx]) continue;
            if (cx == 0 || !occ[((cx - 1) * G + cy) * G + cz]) exposed++;
            if (cx == G - 1 || !occ[((cx + 1) * G + cy) * G + cz]) exposed++;
            if (cy == 0 || !occ[(cx * G + cy - 1) * G + cz]) exposed++;
            if (cy == G - 1 || !occ[(cx * G + cy + 1) * G + cz]) exposed++;
            if (cz == 0 || !occ[(cx * G + cy) * G + cz - 1]) exposed++;
            if (cz == G - 1 || !occ[(cx * G + cy) * G + cz + 1]) exposed++;
        }
        if (exposed == 0) return null;
        float[] out = new float[exposed * FACE];
        int w = 0;
        for (int cx = 0; cx < G; cx++) for (int cy = 0; cy < G; cy++) for (int cz = 0; cz < G; cz++) {
            int idx = (cx * G + cy) * G + cz;
            if (!occ[idx]) continue;
            float x0 = cMinX[idx], y0 = cMinY[idx], z0 = cMinZ[idx];
            float x1 = cMaxX[idx], y1 = cMaxY[idx], z1 = cMaxZ[idx];
            if (cx == 0 || !occ[((cx - 1) * G + cy) * G + cz]) w = emitShadowQuad(out, w, -1, 0, 0, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
            if (cx == G - 1 || !occ[((cx + 1) * G + cy) * G + cz]) w = emitShadowQuad(out, w, 1, 0, 0, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1);
            if (cy == 0 || !occ[(cx * G + cy - 1) * G + cz]) w = emitShadowQuad(out, w, 0, -1, 0, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
            if (cy == G - 1 || !occ[(cx * G + cy + 1) * G + cz]) w = emitShadowQuad(out, w, 0, 1, 0, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0);
            if (cz == 0 || !occ[(cx * G + cy) * G + cz - 1]) w = emitShadowQuad(out, w, 0, 0, -1, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0);
            if (cz == G - 1 || !occ[(cx * G + cy) * G + cz + 1]) w = emitShadowQuad(out, w, 0, 0, 1, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
        }
        return out;
    }

    private static int emitShadowQuad(float[] dst, int w, float nx, float ny, float nz,
                                      float x0, float y0, float z0, float x1, float y1, float z1,
                                      float x2, float y2, float z2, float x3, float y3, float z3) {
        dst[w++] = nx; dst[w++] = ny; dst[w++] = nz; dst[w++] = 0F;
        dst[w++] = x0; dst[w++] = y0; dst[w++] = z0; dst[w++] = 0.5F; dst[w++] = 0.5F;
        dst[w++] = x1; dst[w++] = y1; dst[w++] = z1; dst[w++] = 0.5F; dst[w++] = 0.5F;
        dst[w++] = x2; dst[w++] = y2; dst[w++] = z2; dst[w++] = 0.5F; dst[w++] = 0.5F;
        dst[w++] = x3; dst[w++] = y3; dst[w++] = z3; dst[w++] = 0.5F; dst[w++] = 0.5F;
        return w;
    }

    void draw(PoseStack.Pose pose,VertexConsumer out,int light,int overlay,float red,float green,float blue,float alpha){
        float[] src = shadowFaces != null && com.codex.blacklight.client.ShaderPackCompat.shadowPass() ? shadowFaces
                : (shaderFaces != null && com.codex.blacklight.client.ShaderPackCompat.active() ? shaderFaces : faces);
        var pm = pose.pose();
        var nm = pose.normal();
        float m00 = pm.m00(), m10 = pm.m10(), m20 = pm.m20(), m30 = pm.m30();
        float m01 = pm.m01(), m11 = pm.m11(), m21 = pm.m21(), m31 = pm.m31();
        float m02 = pm.m02(), m12 = pm.m12(), m22 = pm.m22(), m32 = pm.m32();
        float n00 = nm.m00(), n10 = nm.m10(), n20 = nm.m20();
        float n01 = nm.m01(), n11 = nm.m11(), n21 = nm.m21();
        float n02 = nm.m02(), n12 = nm.m12(), n22 = nm.m22();
        for(int i=0;i<src.length;i+=FACE){
            float fnx = src[i], fny = src[i+1], fnz = src[i+2];
            float nx = Math.fma(n00, fnx, Math.fma(n10, fny, n20 * fnz));
            float ny = Math.fma(n01, fnx, Math.fma(n11, fny, n21 * fnz));
            float nz = Math.fma(n02, fnx, Math.fma(n12, fny, n22 * fnz));
            int flat=(int)src[i+3];
            if(flat!=0){
                if((flat&1)!=0)nx=Math.abs(nx);
                if((flat&2)!=0)ny=Math.abs(ny);
                if((flat&4)!=0)nz=Math.abs(nz);
            }
            for(int j=i+4;j<i+FACE;j+=5){
                float vx = src[j], vy = src[j+1], vz = src[j+2];
                float px = Math.fma(m00, vx, Math.fma(m10, vy, Math.fma(m20, vz, m30)));
                float py = Math.fma(m01, vx, Math.fma(m11, vy, Math.fma(m21, vz, m31)));
                float pz = Math.fma(m02, vx, Math.fma(m12, vy, Math.fma(m22, vz, m32)));
                out.vertex(px,py,pz,red,green,blue,alpha,src[j+3],src[j+4],overlay,light,nx,ny,nz);
            }
        }
    }
}
