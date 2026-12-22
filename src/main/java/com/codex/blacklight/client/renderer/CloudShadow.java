package com.codex.blacklight.client.renderer;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** One short shadow crossing. Read only loaded, exposed, solid tops; never edit or load terrain. */
final class CloudShadow {
    private static final int SIZE=29;
    private static final int[] TOPS=new int[SIZE*SIZE];
    private static int x0,z0;
    private static double cx,cz;
    private static boolean ready;

    private CloudShadow() {}

    static void clear() { ready=false; }

    static void update(ClientLevel level, Vec3 eye, boolean visible) {
        if (!visible) {
            clear();
            return;
        }
        if (ready) return;
        cx=eye.x;
        cz=eye.z;
        x0=(int)Math.floor(cx)-SIZE/2;
        z0=(int)Math.floor(cz)-SIZE/2;
        BlockPos.MutableBlockPos block=new BlockPos.MutableBlockPos();
        for(int z=0;z<SIZE;z++) for(int x=0;x<SIZE;x++) {
            int wx=x+x0, wz=z+z0;
            TOPS[z*SIZE+x]=Integer.MIN_VALUE;
            if (!level.hasChunkAt(block.set(wx,0,wz))) continue;
            int top=level.getHeight(Heightmap.Types.MOTION_BLOCKING,wx,wz);
            if (Math.abs(top-eye.y)>10) continue;
            block.set(wx,top-1,wz);
            if (level.getBlockState(block).isCollisionShapeFullBlock(level,block))
                TOPS[z*SIZE+x]=top;
        }
        ready=true;
    }

    static void render(SkyMesh mesh, Vec3 eye, float phase) {
        if (!ready || phase<=.05F || phase>=.96F) return;
        mesh.start(SkyMesh.UMBRA);
        for(int z=0;z<SIZE;z++) for(int x=0;x<SIZE;x++) {
            int top=TOPS[z*SIZE+x];
            if (top==Integer.MIN_VALUE) continue;
            int wx=x+x0,wz=z+z0;
            double dx=wx-cx,dz=wz-cz;
            double p=ApexSkyMotion.shadow(dx+.5,dz+.5,phase);
            if (p<.01) continue;
            float a=(float)(wx-eye.x),b=(float)(top+.012-eye.y),c=(float)(wz-eye.z);
            mesh.vertex(a,b,c,.1F,.1F,color(dx,dz,phase));
            mesh.vertex(a,b,c+1,.1F,.3F,color(dx,dz+1,phase));
            mesh.vertex(a+1,b,c+1,.3F,.3F,color(dx+1,dz+1,phase));
            mesh.vertex(a+1,b,c,.3F,.1F,color(dx+1,dz,phase));
        }
    }

    private static int color(double x,double z,float phase) {
        return OrbitBatch.ink(0x180e29,ApexSkyMotion.shadow(x,z,phase)*.39);
    }
}
