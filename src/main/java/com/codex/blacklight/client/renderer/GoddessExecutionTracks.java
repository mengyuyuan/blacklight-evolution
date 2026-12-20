package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.GoddessActor;
import com.codex.blacklight.combat.GoddessEncounter;
import com.codex.blacklight.combat.GoddessExecutionCurve;
import com.codex.blacklight.combat.GoddessRig;
import com.codex.blacklight.entity.EncounterMob;
import com.mojang.blaze3d.vertex.PoseStack;
import java.io.*;
import com.codex.blacklight.util.PackedGeometry;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Glove wraps and tearing fibres sampled from the paired Blender shot. */
public final class GoddessExecutionTracks {
    private static final int FRAMES=170, STRANDS=40;
    // Blender sorts the five pathways on the right sleeve after the left sleeve.
    private static final int FIRST_RIGHT_SLEEVE=35;
    private static final int[] lengths=new int[STRANDS], colors=new int[STRANDS];
    private static final int[][] active=new int[3][FRAMES*STRANDS];
    private static final short[][] coordinates=new short[3][];
    private static final net.minecraft.resources.ResourceLocation TISSUE=
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("blacklight","textures/block/tissue_fiber.png");
    private static final int stride;
    static {
        var file=GoddessExecutionTracks.class.getResourceAsStream("/assets/blacklight/models/greene_execution_strands.bin.gz");
        try {
            var in = java.nio.ByteBuffer.wrap(PackedGeometry.read(file));
            if(in.getInt()!=0x47584632 || in.getInt()!=FRAMES || in.getInt()!=STRANDS || in.getInt()!=3)
                throw new IOException("Invalid execution strand track");
            int width=0;
            for(int i=0;i<STRANDS;i++){lengths[i]=Short.toUnsignedInt(in.getShort());colors[i]=in.getInt();width+=lengths[i]*4;}
            if ((long) width * FRAMES * 3 * Short.BYTES != in.remaining())
                throw new IOException("Incorrect execution strand length");
            stride=width;
            var samples = in.asShortBuffer();
            for(int stage=0;stage<3;stage++){
                var xyz=coordinates[stage]=new short[width*FRAMES];
                samples.get(xyz);
                for(int frame=0;frame<FRAMES;frame++){
                    int pos=frame*width;
                    for(int lane=0;lane<STRANDS;lane++){
                        for(int j=0;j<lengths[lane];j++,pos+=4){
                            active[stage][frame*STRANDS+lane]|=Short.toUnsignedInt(xyz[pos+3]);
                        }
                    }
                }
            }
        }catch(IOException | java.nio.BufferUnderflowException e){throw new ExceptionInInitializerError(e);}
    }
    private static float frame(EncounterMob boss,float partial,int stage){
        return Math.min(FRAMES-1,Math.max(0,GoddessExecutionCurve.executionDelta(stage,boss.goddess.age(partial))));
    }
    private static int boostCrimson(int argb,float heat){
        if(heat<=0.01F)return argb;
        int a=argb & 0xff000000;
        int r=(argb>>16)&255, g=(argb>>8)&255, b=argb&255;
        float mix=Math.min(1F,heat);
        int nr=Math.min(255,(int)(r+(245-r)*mix));
        int ng=Math.min(255,(int)(g+(54-g)*mix));
        int nb=Math.min(255,(int)(b+(68-b)*mix));
        return a | (nr<<16) | (ng<<8) | nb;
    }
    static void draw(EncounterMob boss,float partial,PoseStack stack,MultiBufferSource buffers,int light){
        if(boss.goddess.action()!=GoddessEncounter.Action.EXTRACTING)return;
        int stage=Integer.bitCount(boss.goddess.poseMask()&3);
        float age=boss.goddess.age(partial);
        float f=frame(boss,partial,stage);int a=(int)f,b=Math.min(FRAMES-1,a+1);
        int p=a*stride,q=b*stride;float t=f-a;
        var gloveLocal=new Vec3(GoddessActor.gloveLocal(boss,partial));
        var wristLocal=GoddessActor.localPoint(boss,2,partial);
        var chestLocal=GoddessActor.localPoint(boss,1,partial);
        var gloveDelta=gloveLocal.subtract(chestLocal);
        var xyz=coordinates[stage];
        float power=GoddessExecutionCurve.stagePower(stage);
        float strain=GoddessExecutionCurve.strain(stage,age);
        float tug=GoddessExecutionCurve.tugPulse(stage,age);
        float tear=GoddessExecutionCurve.tearImpulse(stage,age);
        float sev=GoddessExecutionCurve.severanceImpulse(stage,age);
        float gulp=GoddessExecutionCurve.gulpWave(stage,age);
        // Preserve the fine red grain of the existing tissue texture in cave lighting.
        int fibreLight=(light & 0xffff0000) | Math.max(light & 0xffff, 176);
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(TISSUE));
        for(int i=0;i<STRANDS;i++){
            int count=lengths[i];
            if((active[stage][a*STRANDS+i]|active[stage][b*STRANDS+i])>4){
                Vec3[] points=new Vec3[count];double[] widths=new double[count];
                boolean sleeve=i>=FIRST_RIGHT_SLEEVE;
                double denom=Math.max(1,count-1);
                for(int j=0;j<count;j++){
                    int m=p+j*4,n=q+j*4;
                    double u=j/denom;
                    points[j]=new Vec3((xyz[m]+t*(xyz[n]-xyz[m]))/512.,(xyz[m+1]+t*(xyz[n+1]-xyz[m+1]))/512.,
                            (xyz[m+2]+t*(xyz[n+2]-xyz[m+2]))/512.);
                    int wa=Short.toUnsignedInt(xyz[m+3]),wb=Short.toUnsignedInt(xyz[n+3]);
                    double baseWidth=(wa+t*(wb-wa))/16384.;
                    if(sleeve){
                        double palmWeight=Math.max(0,1-u/.56);
                        points[j]=points[j].add(gloveDelta.scale(palmWeight*palmWeight*(3-2*palmWeight)));
                        double wave=0.5+0.5*Math.sin(u*10.0-age*0.85);
                        widths[j]=baseWidth*(1.0+(0.25+0.55*gulp)*wave*power);
                    }else{
                        if(strain>0.02F || tug>0.02F){
                            double amp=(0.024*strain+0.026*tug)*power*Math.sin(Math.PI*u);
                            double phase=age*2.9+i*1.37+u*5.2;
                            points[j]=points[j].add(amp*Math.sin(phase),amp*0.75*Math.cos(phase*1.3),amp*Math.sin(phase*0.85+1.1));
                        }
                        widths[j]=baseWidth*(1.0+0.24*strain+0.28*tug+0.18*tear);
                    }
                }
                int tintColor=sleeve
                        ? boostCrimson(colors[i],(0.32F*gulp+0.25F*sev)*power)
                        : boostCrimson(colors[i],(0.22F*strain+0.42F*tug+0.58F*tear+0.72F*sev)*power);
                ConsumeTendrilSegmentMesh.draw(stack,out,fibreLight,points,widths,new Vec3(0,1,0),tintColor,false);
            }
            p+=count*4;q+=count*4;
        }
        int joint=stage==0?7:stage==1?21:0;
        var offset=stage==2?new Vector3f(-.14974F,1.05882F,-.93772F):new Vector3f();
        var ruptureLocal=new Vec3(GoddessRig.pose(boss,partial)[joint].transformPosition(offset));
        float burst=Math.max(tear*0.78F,sev);
        if(burst>0.06F){
            float expansion=Math.min(1F,1F-sev*0.75F+tear*0.2F);
            GoddessFlare.petals(stack,buffers,ruptureLocal,gloveLocal,
                    expansion,(0.55F+0.55F*burst)*power,Math.min(1F,burst*1.1F),stage==2?12:9);
        }
        float flowFrame=80F+f;
        int flowStart=GoddessRig.flowStart(stage),flowEnd=GoddessRig.flowEnd(stage);
        if(flowFrame>flowStart && flowFrame<flowEnd){
            float progress=(flowFrame-flowStart)/Math.max(1F,flowEnd-flowStart);
            float intakeAlpha=Math.min(1F,(0.40F+0.68F*gulp)*power*(1F-progress*0.28F));
            GoddessFlare.petals(stack,buffers,gloveLocal,wristLocal,
                    progress,(0.36F+0.32F*gulp)*power,intakeAlpha,stage==2?9:7);
        }
    }
    private GoddessExecutionTracks(){}
}
