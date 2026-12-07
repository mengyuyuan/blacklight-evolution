package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.client.ShaderPackCompat;
import com.codex.blacklight.combat.GreeneBattleCycle;
import com.codex.blacklight.combat.GreeneHydraVents;
import net.minecraft.world.phys.Vec3;
import com.codex.blacklight.combat.GreeneForm;
import com.codex.blacklight.combat.GreeneMolt;
import com.codex.blacklight.combat.GreeneMoltSurge;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.codex.blacklight.util.MoltAnimationData;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import static org.lwjgl.opengl.GL32C.*;

/** Instanced, world-space brood and shroud. All passes depth-test against the actual level. */
public final class GreeneMoltRenderer implements AutoCloseable {
    private static GreeneMoltRenderer scene;
    private record SceneData(ByteBuffer animation,ByteBuffer climb){}
    private static java.util.concurrent.CompletableFuture<SceneData> loading;
    private static boolean failed;
    private final int clamberTexture;
    private final float[] climbPose=new float[202*10*12];
    private final float[] climbFrames;
    private static ByteBuffer inflate(String name)throws IOException{
        return ByteBuffer.wrap(MoltAnimationData.read(open(name))).order(ByteOrder.LITTLE_ENDIAN);
    }
    private static void beginLoad(){
        if(loading!=null||failed)return;
        var textureManager=Minecraft.getInstance().getTextureManager();
        var executor=net.minecraft.Util.backgroundExecutor();
        textureManager.preload(id("textures/entity/greene_goddess_tissue.png"),executor);
        textureManager.preload(ConsumeTendrilSegmentMesh.TEXTURE,executor);
        textureManager.preload(id("textures/entity/consume_charcoal_skin.png"),executor);
        for(int i=0;i<4;i++)textureManager.preload(CommonInfectedRenderer.skin(i),executor);
        loading=java.util.concurrent.CompletableFuture.supplyAsync(()->{
            try{return new SceneData(inflate("scene.bin.gz"),inflate("clamber.bin.gz"));}
            catch(IOException ex){throw new java.io.UncheckedIOException(ex);}
        },net.minecraft.Util.backgroundExecutor());
    }
    public static void warm(){
        if(scene!=null||failed)return;beginLoad();
        if(loading!=null&&loading.isDone())try(var saved=new State()){
            scene=new GreeneMoltRenderer(loading.join());
        }catch(IOException|RuntimeException ex){
            failed=true;
            com.codex.blacklight.BlacklightNeoMod.LOGGER.error("Greene molt renderer unavailable; reload resources to retry",ex);
        }finally{loading=null;}
    }
    private static final String DIR="greene/molt/";
    private static final int JOINTS=791, BONES=JOINTS*16, SAMPLE_RATE=10;
    private static final String[] ATTR={"pos","normal","ink","uv","joint"};
    private final List<Integer> textures=new ArrayList<>(),vaos=new ArrayList<>(),buffers=new ArrayList<>(),programs=new ArrayList<>();
    private final Map<Integer,Map<String,Integer>> uniforms=new HashMap<>();
    private final int[] gridIndex=new int[6];
    private final int[] models=new int[5],counts=new int[5],grids=new int[6],gridCounts=new int[6];
    private final GreeneBroodVisuals brood=new GreeneBroodVisuals();
    private final int[] preyVao=new int[4],preyVbo=new int[4],preyCounts=new int[4],preySkins=new int[4];
    private FloatBuffer staging=org.lwjgl.BufferUtils.createFloatBuffer(65536);
    private final int[] dynamic=new int[3];
    private final int combatTiming;
    private final int surge,surgeTerrain;
    private final Map<EncounterMob,MoltSurgeFloor> surgeFloors=new WeakHashMap<>();
    private final float[] combatPaths=new float[3*16*3],combatProfiles=new float[3*4];
    private final int fissures,fissureCount;
    private final int model,strand,shell,wrap,mist,people,lines,frames,schedule,actorSize,pathSize,frameSize;
    private final float[] pivots=new float[36],hydra=new float[9],hunter=new float[9],matrix=new float[16];
    private final float[] timeline,bones=new float[BONES],boneUpload=new float[GreeneColonies.ROWS*64],actors,paths;
    private final float[] animalMatrices=new float[68];

    private static ResourceLocation id(String path){return ResourceLocation.fromNamespaceAndPath("blacklight",path);}
    private static InputStream open(String path)throws IOException{return Minecraft.getInstance().getResourceManager().open(id(DIR+path));}
    private static String source(String path)throws IOException{
        try(var f=open(path)){return new String(f.readAllBytes(),StandardCharsets.UTF_8);}
    }
    private static float[] values(ByteBuffer b,int n){
        float[] v=new float[n];b.asFloatBuffer().get(v);b.position(b.position()+n*4);return v;
    }
    private int link(String name,String vs,String fs,String... attributes)throws IOException{
        int p=glCreateProgram();programs.add(p);
        for(int k=0;k<2;k++){
            int s=glCreateShader(k==0?GL_VERTEX_SHADER:GL_FRAGMENT_SHADER);
            try{
                glShaderSource(s,source(k==0?vs:fs));glCompileShader(s);
                if(glGetShaderi(s,GL_COMPILE_STATUS)==GL_FALSE)throw new IOException(name+" "+glGetShaderInfoLog(s));
                glAttachShader(p,s);
            }finally{glDeleteShader(s);}
        }
        for(int i=0;i<attributes.length;i++)glBindAttribLocation(p,i,attributes[i]);
        glLinkProgram(p);if(glGetProgrami(p,GL_LINK_STATUS)==GL_FALSE)throw new IOException(name+" "+glGetProgramInfoLog(p));
        uniforms.put(p,new HashMap<>());return p;
    }
    private int mesh(float[] vertices,int...sizes){
        int vao=glGenVertexArrays(),buffer=glGenBuffers();vaos.add(vao);buffers.add(buffer);
        glBindVertexArray(vao);glBindBuffer(GL_ARRAY_BUFFER,buffer);glBufferData(GL_ARRAY_BUFFER,vertices,GL_STATIC_DRAW);
        int stride=Arrays.stream(sizes).sum()*4,offset=0;
        for(int i=0;i<sizes.length;i++){glEnableVertexAttribArray(i);glVertexAttribPointer(i,sizes[i],GL_FLOAT,false,stride,offset);offset+=4*sizes[i];}
        return vao;
    }
    private void grid(int slot,int nx,int ny){
        float[] uv=new float[(nx+1)*(ny+1)*2];int k=0;
        for(int y=0;y<=ny;y++)for(int x=0;x<=nx;x++){uv[k++]=x/(float)nx;uv[k++]=y/(float)ny;}
        int[] idx=new int[nx*ny*6];k=0;
        for(int y=0;y<ny;y++)for(int x=0;x<nx;x++){
            int a=y*(nx+1)+x,b=a+1,c=a+nx+2,d=a+nx+1;
            idx[k++]=a;idx[k++]=b;idx[k++]=c;idx[k++]=a;idx[k++]=c;idx[k++]=d;
        }
        grids[slot]=mesh(uv,2);gridCounts[slot]=idx.length;
        gridIndex[slot]=glGenBuffers();buffers.add(gridIndex[slot]);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,gridIndex[slot]);glBufferData(GL_ELEMENT_ARRAY_BUFFER,idx,GL_STATIC_DRAW);
    }
    // NativeImage can leave an atlas stride and subregion active. Our CPU float arrays
    // start at pixel zero and contain tightly packed rows, including one-row timing data.
    private static void tightPixels(){
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
        glPixelStorei(GL_UNPACK_ALIGNMENT,4);
        glPixelStorei(GL_UNPACK_ROW_LENGTH,0);
        glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
        glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);
    }
    private int dataTexture(int width,int rows,int channels,float[] data){
        if(data!=null && data.length<(long)width*rows*channels)throw new IllegalArgumentException("Short Greene texture");
        tightPixels();
        int id=glGenTextures();textures.add(id);glBindTexture(GL_TEXTURE_2D,id);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        int format=channels==4?GL_RGBA:GL_RGB,internal=channels==4?GL_RGBA32F:GL_RGB32F;
        if(data==null)glTexImage2D(GL_TEXTURE_2D,0,internal,width,rows,0,format,GL_FLOAT,(ByteBuffer)null);
        else glTexImage2D(GL_TEXTURE_2D,0,internal,width,rows,0,format,GL_FLOAT,data);
        return id;
    }
    private GreeneMoltRenderer(SceneData dataSet)throws IOException{
        try{
            model=link("model","model.vsh","model.fsh",ATTR);strand=link("strand","strand.vsh","strand.fsh","param");
            shell=link("shroud","shell.vsh","shell.fsh","param");wrap=link("wrap","wrap.vsh","strand.fsh","param");
            mist=link("dust","mist.vsh","mist.fsh","corner");
            surge=link("birth surge","surge.vsh","surge.fsh","param");
            ByteBuffer b=dataSet.animation();
            var gait=dataSet.climb();if(gait.getInt()!=0x434c4d31||gait.getInt()!=145||gait.getInt()!=202||gait.getInt()!=10||gait.remaining()!=145*climbPose.length*4)throw new IOException("Invalid Greene climbing rig");
            climbFrames=values(gait,145*climbPose.length);glActiveTexture(GL_TEXTURE0);
            clamberTexture=dataTexture(30,202,4,null);
            if(b.getInt()!=0x474d4c32)throw new IOException("Invalid Greene scene");
            people=b.getInt();lines=b.getInt();frames=b.getInt();
            if(people!=202||lines!=214||frames!=231)throw new IOException("Invalid Greene timeline");
            for(int i=0;i<pivots.length;i++)pivots[i]=b.getFloat();
            glActiveTexture(GL_TEXTURE0);schedule=dataTexture(1,lines,4,values(b,lines*4));
            for(var contact:List.of(hydra,hunter))for(int i=0;i<9;i++)contact[i]=b.getFloat();
            int spiderVertices=b.getInt();
            b.position(Math.addExact(b.position(),Math.multiplyExact(spiderVertices,12*Float.BYTES)));
            var colonyVertices=GreeneColonies.mesh(values(b,b.getInt()*12));
            counts[1]=colonyVertices.length/12;
            models[1]=mesh(colonyVertices,3,3,3,2,1);
            var peopleMesh=brood.civilian();models[2]=mesh(peopleMesh,3,3,3,2,1);counts[2]=peopleMesh.length/12;
            for(int i=0;i<4;i++){
                preyVao[i]=mesh(new float[12],3,3,3,2,1);preyVbo[i]=buffers.get(buffers.size()-1);
            }
            actorSize=people*12;pathSize=lines*16*3;frameSize=BONES+actorSize+pathSize+68;
            if(b.remaining()!=4L*frames*frameSize)throw new IOException("Truncated Greene timeline");
            timeline=values(b,frames*frameSize);actors=new float[actorSize];paths=new float[pathSize];
            dynamic[0]=dataTexture(16,GreeneColonies.ROWS,4,null);dynamic[1]=dataTexture(3,people,4,null);dynamic[2]=dataTexture(16,lines,3,null);
            try(var in=open("fissures.bin")){
                var data=ByteBuffer.wrap(in.readAllBytes()).order(ByteOrder.LITTLE_ENDIAN);
                if(data.remaining()%48!=0)throw new IOException("Invalid Greene fissure mesh");
                fissureCount=data.remaining()/48;fissures=mesh(values(data,fissureCount*12),3,3,3,2,1);
            }
            combatTiming=dataTexture(1,3,4,null);
            surgeTerrain=dataTexture(MoltSurgeFloor.SIDE,MoltSurgeFloor.SIDE,3,null);
            boolean gles=String.valueOf(glGetString(GL_VERSION)).contains("OpenGL ES");
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,gles?GL_NEAREST:GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,gles?GL_NEAREST:GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            grid(4,144,12);grid(5,14,8);
            grid(0,40,4);grid(1,170,80);grid(2,57,6);
            grids[3]=mesh(new float[]{-1,-1,1,-1,1,1,-1,-1,1,1,-1,1},2);gridCounts[3]=6;
        }catch(IOException|RuntimeException ex){close();throw ex;}
    }
    private int u(int p,String name){return uniforms.get(p).computeIfAbsent(name,n->glGetUniformLocation(p,n));}
    private void integer(int p,String name,int value){glUniform1i(u(p,name),value);}
    private void scalar(int p,String name,float value){glUniform1f(u(p,name),value);}
    private void mat(int p,String n,Matrix4f m){glUniformMatrix4fv(u(p,n),false,m.get(matrix));}
    private void interpolate(float[] dst,int a,int b,int off,float mix){
        for(int i=0;i<dst.length;i++){float x=timeline[a+off+i];dst[i]=x+(timeline[b+off+i]-x)*mix;}
    }
    private static void bind(int unit,int texture){glActiveTexture(GL_TEXTURE0+unit);glBindTexture(GL_TEXTURE_2D,texture);}
    private static void upload(int unit,int texture,int w,int h,int format,float[] data){
        if(data.length<(long)w*h*(format==GL_RGBA?4:3))throw new IllegalArgumentException("Short Greene texture upload");
        tightPixels();
        bind(unit,texture);glTexSubImage2D(GL_TEXTURE_2D,0,0,0,w,h,format,GL_FLOAT,data);
    }
    private final float[] ventFloor=new float[4];
    private boolean plantHydra(EncounterMob boss,int slot,float t,float partial){
        int captive=12+slot;
        var foot=GreeneHydraVents.read(boss.greeneBattleData(),captive);
        if(foot==null)return false;
        float rotation=(float)Math.toRadians(180-boss.greeneBattle().collapseYaw());
        var at=foot.subtract(boss.getPosition(partial)).yRot(-rotation).scale(1/GreeneForm.OUTBREAK_SCALE);
        ventFloor[slot]=(float)at.y;
        float rise=GreeneHydraVents.emergence(captive,t*20);
        float y=(float)at.y-(.20F+GreeneHydraVents.BURIAL_DEPTH*(1-rise))/GreeneForm.OUTBREAK_SCALE;
        // The captured native rig is already maximum size in blocks. Cancel the cinematic scene scale.
        new Matrix4f().translation((float)at.x,y,(float)at.z)
                .rotateY((float)Math.atan2(-at.x,-at.z)).scale(1/GreeneForm.OUTBREAK_SCALE).get(animalMatrices,slot*17);
        return true;
    }
    private void posePrey(EncounterMob boss,float t,float partial,int light){
        for(int i=0;i<4;i++){
            preyCounts[i]=0;int k=i*17;
            if(animalMatrices[k+16]>=1 || (boss.greeneBattle().missingMoltActors()&(1<<(12+i)))!=0)continue;
            if(GreeneHydraVents.isHydra(boss.greeneBattleData(),12+i) && !plantHydra(boss,i,t,partial))continue;
            brood.pose(boss,i,t,partial,light);int count=brood.vertexCount();if(count==0)continue;
            if(staging.capacity()<count*12)staging=org.lwjgl.BufferUtils.createFloatBuffer(count*12);
            brood.upload(staging);glBindBuffer(GL_ARRAY_BUFFER,preyVbo[i]);glBufferData(GL_ARRAY_BUFFER,staging,GL_STREAM_DRAW);
            preyCounts[i]=count;preySkins[i]=Minecraft.getInstance().getTextureManager().getTexture(brood.skin(i)).getId();
            var hit=brood.hitPoints[i];
            for(int j=0;j<3;j++){
                int p=(people+i*3+j)*48;float x=hit[j*3],y=hit[j*3+1],z=hit[j*3+2];
                for(int axis=0;axis<3;axis++){
                    float tip=animalMatrices[k+axis]*x+animalMatrices[k+4+axis]*y+animalMatrices[k+8+axis]*z+animalMatrices[k+12+axis];
                    float gap=tip-paths[p+45+axis];
                    for(int point=1;point<16;point++){float u=point/15f;paths[p+point*3+axis]+=gap*u*u;}
                }
            }
        }
    }
    private static int skin(String path){return Minecraft.getInstance().getTextureManager().getTexture(id(path)).getId();}
    private void drawModel(int i,int instances){glBindVertexArray(models[i]);glDrawArraysInstanced(GL_TRIANGLES,0,counts[i],instances);}
    private void gridPass(int effect,int slot,int instances,Matrix4f camera,float[] eye,float t,float light){
        glUseProgram(effect);integer(effect,"fiberMap",12);integer(effect,"skinMap",13);mat(effect,"vp",camera);glUniform3fv(u(effect,"eye"),eye);
        scalar(effect,"time",t);scalar(effect,"sceneLight",light);
        glBindVertexArray(grids[slot]);if(slot<3)glDrawElementsInstanced(GL_TRIANGLES,gridCounts[slot],GL_UNSIGNED_INT,0L,instances);else glDrawArraysInstanced(GL_TRIANGLES,0,gridCounts[slot],instances);
    }
    private final SpiderMoltPose spiderMoltPose = new SpiderMoltPose();
    private final GoddessMoltSurgePose surgePose = new GoddessMoltSurgePose();
    private final float[] combatIdle = new float[BONES];
    private GreeneGoddessRenderer combatModel;
    private UUID anchorOwner;
    private float anchorTime;
    private final float[] legBends=new float[16];

    private void sampleBody(EncounterMob boss,float t,float partial){
        float frame=t*SAMPLE_RATE;
        int ai=(int)frame,a=ai*frameSize,b=Math.min(frames-1,ai+1)*frameSize;
        // Hard rig handoff inside the sealed volume; never interpolate bones of different models.
        interpolate(bones,a,b,0,ai==131?0:frame-ai);
        if(t<SpiderMoltPose.END){
            spiderMoltPose.sample(t,boss.spider.brokenMask(),boss.spiderData().getIntArray("LastPose"),bones);
            anchorOwner=boss.getUUID();anchorTime=t;
        }
        System.arraycopy(bones,0,boneUpload,0,BONES);
        if(t>=13.2F){
            float tick=t*20F, weight=GoddessMoltSurgePose.settle(tick);
            if(weight>0){
                float clock=boss.tickCount+partial;
                combatModel.writeJointMatrices(clock,combatIdle);
                surgePose.settle(weight,com.codex.blacklight.combat.GoddessRig.hover(clock),boneUpload,combatIdle);
            }
            GreeneColonies.pose(boneUpload);
            surgePose.release(tick,boneUpload);
        }
    }

    private void sampleBends(EncounterMob boss,float t,float partial){
        for(int i=0;i<8;i++){
            String suffix=(i<4?"L":"R")+(i%4+1);
            float ease=boss.spiderData().contains("LastPose")?SpiderMoltPose.settle(t,13+2*i):1;
            legBends[2*i]=ease*boss.spider.fold("coxa_"+suffix,partial);
            legBends[2*i+1]=ease*boss.spider.fold("tibia_"+suffix,partial);
        }
    }

    private void render(EncounterMob boss,float partial,Matrix4f camera,int packedLight,int[] skins,int lightmap){
        float age=Math.min(GreeneMolt.DURATION,boss.greeneBattle().age(partial));
        float t=age/20F,frame=t*SAMPLE_RATE;
        int ai=(int)frame,bi=Math.min(frames-1,ai+1),a=ai*frameSize,b=bi*frameSize;
        interpolate(actors,a,b,BONES,frame-ai);
        interpolate(paths,a,b,BONES+actorSize,frame-ai);interpolate(animalMatrices,a,b,BONES+actorSize+pathSize,frame-ai);
        if(t<14.5F){
            int lo=Math.min(144,ai)*climbPose.length,hi=Math.min(144,bi)*climbPose.length;float mix=frame-ai;
            for(int i=0;i<climbPose.length;i++){float v=climbFrames[lo+i];climbPose[i]=v+(climbFrames[hi+i]-v)*mix;}
        }
        posePrey(boss,t,partial,packedLight);
        if(t<SpiderMoltPose.END){
            if(!boss.getUUID().equals(anchorOwner) || anchorTime!=t)sampleBody(boss,t,partial);
            spiderMoltPose.alignTendrils(paths);
        }
        upload(1,dynamic[1],3,people,GL_RGBA,actors);upload(4,dynamic[2],16,lines,GL_RGB,paths);
        bind(2,skins[0]);bind(5,schedule);for(int i=0;i<4;i++)bind(7+i,skins[i+1]);
        if(t<14.5F)upload(11,clamberTexture,30,people,GL_RGBA,climbPose);
        bind(12,skins[5]);bind(13,skins[6]);
        float rotation=(float)Math.toRadians(180-boss.greeneBattle().collapseYaw());
        // The finale is anchored to the terrain in world blocks; the authored clip uses a scaled local rig.
        Matrix4f surgeView=age>=GreeneMoltSurge.GATHER?new Matrix4f(camera):null;
        camera.rotateY(rotation).scale(GreeneForm.OUTBREAK_SCALE);
        var e=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().subtract(boss.getPosition(partial)).yRot(-rotation).scale(1/GreeneForm.OUTBREAK_SCALE);
        float[] eye={(float)e.x,(float)e.y,(float)e.z};
        float light=.38F+.62F*Math.min(1,Math.max((packedLight>>20)&15,(packedLight>>4)&15)/15F);
        int absent=boss.greeneBattle().missingMoltActors();
        glDisable(GL_CULL_FACE);glEnable(GL_DEPTH_TEST);glDepthMask(true);glDisable(GL_BLEND);glUseProgram(model);
        integer(model,"liveForm",0);integer(model,"clamber",11);integer(model,"bones",0);integer(model,"actors",1);integer(model,"atlas",2);for(int i=0;i<4;i++)integer(model,"civilian"+i,7+i);
        integer(model,"paths",4);integer(model,"animal",6);integer(model,"absent",absent);
        glUniform3fv(u(model,"pivots"),pivots);glUniform3fv(u(model,"eye"),eye);scalar(model,"time",t);scalar(model,"sceneLight",light);
        mat(model,"camera",camera);mat(model,"root",new Matrix4f());boolean second=t>=13.2F;
        integer(model,"kind",3);glBindVertexArray(fissures);glDrawArrays(GL_TRIANGLES,0,fissureCount);
        float radiance=moltRadiance(age);
        boolean emissionOnly=ShaderPackCompat.active();
        if(second && (!emissionOnly || radiance>0)){
            sampleBody(boss,t,partial);
            upload(0,dynamic[0],16,GreeneColonies.ROWS,GL_RGBA,boneUpload);
            setLiveMaterial(model,packedLight,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,lightmap);
            scalar(model,"radiance",radiance);
            if(emissionOnly)beginRadiancePass(model);
            integer(model,"kind",1);
            drawModel(1,1);
            if(emissionOnly){glDisable(GL_BLEND);glDepthMask(true);}
            integer(model,"liveForm",0);
        }
        if(t<14.5F){integer(model,"kind",2);drawModel(2,people);}
        integer(model,"kind",6);
        for(int i=0;i<4;i++){
            int k=i*17;float drain=animalMatrices[k+16];if(drain>=1 || (absent&(1<<(12+i)))!=0)continue;
            boolean h=GreeneHydraVents.isHydra(boss.greeneBattleData(),12+i);if(preyCounts[i]==0)continue;
            integer(model,"kind",h?9:6);
            scalar(model,"ventFloor",ventFloor[i]);scalar(model,"hydraHeight",brood.height[i]);bind(6,preySkins[i]);glUniform3fv(u(model,"hit"),brood.hitPoints[i]);
            scalar(model,"drain",drain);scalar(model,"radius",h?2.6F:1.8F);integer(model,"row0",people+i*3);
            System.arraycopy(animalMatrices,k,matrix,0,16);glUniformMatrix4fv(u(model,"root"),false,matrix);
            glBindVertexArray(preyVao[i]);glDrawArrays(GL_TRIANGLES,0,preyCounts[i]);
        }
        if(t<14.3F){glUseProgram(strand);integer(strand,"combat",0);integer(strand,"absent",absent);integer(strand,"paths",4);integer(strand,"timing",5);
            gridPass(strand,0,lines*3,camera,eye,t,light);}
        if(t>7.9F&&t<19.5F){gridPass(shell,1,1,camera,eye,t,light);gridPass(wrap,2,94,camera,eye,t,light);}
        if(t>2.35F&&t<20.5F){
            glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
            gridPass(mist,3,580,camera,eye,t,light);
        }
        if(age>=GreeneMoltSurge.GATHER-40){
            var floor=surgeFloors.computeIfAbsent(boss,k->new MoltSurgeFloor());
            floor.update(boss);
            if(surgeView!=null){
                floor.light=light;
                floor.origin=boss.getPosition(partial);
                floor.age=age;
                floor.lastFrame=boss.level().getGameTime()+(double)partial;
                var eyeLocal=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().subtract(floor.origin);
                drawSurge(eyeLocal,age,surgeView,floor);
            }
        }
    }
    private void drawSurge(Vec3 eye,float age,Matrix4f camera,MoltSurgeFloor floor){
        glEnable(GL_DEPTH_TEST);glDepthMask(false);glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        upload(6,surgeTerrain,MoltSurgeFloor.SIDE,MoltSurgeFloor.SIDE,GL_RGB,floor.samples);
        glUseProgram(surge);
        integer(surge,"terrain",6);
        scalar(surge,"terrainSpan",MoltSurgeFloor.STEP*MoltSurgeFloor.SIDE);
        scalar(surge,"front",GreeneMoltSurge.frontRadius(age));
        scalar(surge,"charge",net.minecraft.util.Mth.clamp((age-GreeneMoltSurge.GATHER)/
                (GreeneMoltSurge.RELEASE-GreeneMoltSurge.GATHER),0,1));
        scalar(surge,"released",Math.max(0,age-GreeneMoltSurge.RELEASE)/20F);
        scalar(surge,"fade",net.minecraft.util.Mth.clamp((MoltSurgeFloor.CLEAR_AGE-age)/(MoltSurgeFloor.CLEAR_AGE-GreeneMoltSurge.ARRIVAL),0,1));
        scalar(surge,"crestFade",net.minecraft.util.Mth.clamp((GreeneMolt.DURATION+3-age)/9F,0,1));
        scalar(surge,"sceneLight",floor.light);
        glUniform3f(u(surge,"eye"),(float)eye.x,(float)eye.y,(float)eye.z);
        mat(surge,"vp",camera);
        // Broken side plumes behind the advancing fold, then the continuous low pressure front.
        integer(surge,"plumes",1);
        glBindVertexArray(grids[5]);glDrawElementsInstanced(GL_TRIANGLES,gridCounts[5],GL_UNSIGNED_INT,0L,64);
        integer(surge,"plumes",0);
        glBindVertexArray(grids[4]);glDrawElementsInstanced(GL_TRIANGLES,gridCounts[4],GL_UNSIGNED_INT,0L,3);
    }
    private static int levelLightmap(){
        // turnOnLightLayer binds a texture through Minecraft's state cache. Run it before our raw GL bindings.
        Minecraft.getInstance().gameRenderer.lightTexture().turnOnLightLayer();
        return RenderSystem.getShaderTexture(2);
    }
    private void setLiveMaterial(int shader,int light,int overlay,int lightmap){
        bind(14,lightmap);
        integer(shader,"liveForm",1);
        integer(shader,"levelLight",14);
        scalar(shader,"damage",(overlay>>16)==3?1F:0F);
        scalar(shader,"coreFlash",(overlay&15)/15F);
        glUniform2i(u(shader,"lightUV"),(light>>4)&15,(light>>20)&15);
    }
    private static float smooth(float a,float b,float v){
        float t=net.minecraft.util.Mth.clamp((v-a)/(b-a),0,1);
        return t*t*(3-2*t);
    }
    static float moltRadiance(float age){
        if(age<=GreeneMoltSurge.RELEASE)
            return .79F*smooth(GreeneMoltSurge.GATHER,GreeneMoltSurge.RELEASE,age);
        return .79F-.39F*smooth(GreeneMoltSurge.RELEASE,436,age)+.49F*smooth(436,GreeneMolt.DURATION,age);
    }
    static float combatRadiance(EncounterMob boss,float partial){
        var data=boss.goddessData();
        // An old completed transformation starts at the steady intensity, including after a world reload.
        if(!data.contains("FormedAt"))return .42F;
        float elapsed=Math.max(0,boss.level().getGameTime()-data.getLong("FormedAt")+partial);
        return .89F+.11F*smooth(0,12,elapsed)-.58F*smooth(30,70,elapsed);
    }
    private void beginRadiancePass(int shader){
        integer(shader,"liveForm",2);
        glEnable(GL_BLEND);glBlendFunc(GL_ONE,GL_ONE);
        glDepthMask(false);
    }
    private record LitColony(GreeneGoddessRenderer colony,float ticks,int light,int overlay,Matrix4f[] offsets,float radiance){}
    private static final Map<EncounterMob,LitColony> litColonies=new LinkedHashMap<>();
    static void queueRadiance(EncounterMob boss,GreeneGoddessRenderer colony,float ticks,int light,int overlay,Matrix4f[] offsets,float radiance){
        litColonies.put(boss,new LitColony(colony,ticks,light,overlay,offsets,radiance));
    }
    static boolean drawColony(GreeneGoddessRenderer colony,float ticks,PoseStack stack,int light,int overlay,Matrix4f[] offsets,float radiance){
        var view=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(stack.last().pose());
        return drawColony(colony,ticks,view,RenderSystem.getProjectionMatrix(),light,overlay,offsets,radiance,false);
    }
    private static boolean drawColony(GreeneGoddessRenderer colony,float ticks,Matrix4f view,Matrix4f projection,int light,int overlay,
                                      Matrix4f[] offsets,float radiance,boolean emissionOnly){
        if(failed)return false;
        var renderer=scene;
        if(renderer==null)return false;
        // The mesh is already resident after the transformation. Only joint poses change each frame.
        var mc=Minecraft.getInstance();
        int body=skin("textures/entity/greene_goddess_tissue.png");
        int[] civilians=new int[4];
        for(int i=0;i<civilians.length;i++)civilians[i]=mc.getTextureManager().getTexture(CommonInfectedRenderer.skin(i)).getId();
        int lightmap=emissionOnly?0:levelLightmap();
        try(var state=new State()){
            colony.writeJointMatrices(ticks,renderer.boneUpload);
            GreeneColonies.pose(renderer.boneUpload);
            if(offsets!=null){
                var scratch=new org.joml.Matrix4f();
                for(int group=0;group<GreeneColonies.JOINTS;group++){
                    int carrier=group<GreeneColonies.NATIVE?com.codex.blacklight.combat.GoddessRig.carrier(group)
                            :GreeneColonies.GROUPS.get((group-GreeneColonies.NATIVE)/12).owner();
                    var offset=offsets[com.codex.blacklight.combat.GoddessCrownColonies.offsetIndex(offsets,group,carrier)];
                    if(offset.m33()==0)scratch.identity().scale(0).get(renderer.boneUpload,group*16);
                    else scratch.set(renderer.boneUpload,group*16).mulLocal(offset).get(renderer.boneUpload,group*16);
                }
            }
            upload(0,renderer.dynamic[0],16,GreeneColonies.ROWS,GL_RGBA,renderer.boneUpload);
            bind(2,body);
            int shader=renderer.model;
            glUseProgram(shader);glDisable(GL_CULL_FACE);glDisable(GL_BLEND);glEnable(GL_DEPTH_TEST);glDepthMask(true);
            renderer.setLiveMaterial(shader,light,overlay,lightmap);
            renderer.scalar(shader,"radiance",radiance);
            if(emissionOnly)renderer.beginRadiancePass(shader);
            renderer.integer(shader,"kind",1);renderer.integer(shader,"bones",0);
            renderer.integer(shader,"atlas",2);
            for(int i=0;i<4;i++){bind(7+i,civilians[i]);renderer.integer(shader,"civilian"+i,7+i);}
            var eye=view.invert(new Matrix4f()).transformPosition(new org.joml.Vector3f());
            glUniform3f(renderer.u(shader,"eye"),eye.x,eye.y,eye.z);
            renderer.mat(shader,"camera",new Matrix4f(projection).mul(view));
            renderer.mat(shader,"root",new Matrix4f());
            renderer.drawModel(1,1);
        }
        return true;
    }
    static void drawCombatTendrils(EncounterMob boss,float partial,PoseStack stack,
                                  net.minecraft.client.renderer.MultiBufferSource buffers,int light){
        if(ShaderPackCompat.shadowPass())return;
        var spider=boss.spider;
        var move=spider.actions.move();
        boolean lash=move==com.codex.blacklight.combat.SpiderActions.Move.ORAL_SCISSORS;
        boolean needle=move==com.codex.blacklight.combat.SpiderActions.Move.CATALYZE;
        if(!spider.feeding() && !lash && !needle)return;
        var origin=boss.getPosition(partial);
        int rows=0;
        for(int slot=needle?-1:0;slot<=(needle?-1:2);slot++){
            var path=spider.rootPath(slot,partial);
            if(path.size()<2 || path.get(0).distanceToSqr(path.get(path.size()-1))<.0004)continue;
            float width=needle?.24F:lash?.43F:slot==0?.40F:.31F;
            if(scene==null||ShaderPackCompat.active()){
                var points=new net.minecraft.world.phys.Vec3[path.size()];
                var widths=new double[path.size()];
                for(int i=0;i<points.length;i++){
                    points[i]=path.get(i).subtract(origin);
                    widths[i]=width*(1-.91*i/(points.length-1.));
                }
                var out=buffers.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(ConsumeTendrilSegmentMesh.TEXTURE));
                ConsumeTendrilSegmentMesh.draw(stack,out,light,points,widths,new net.minecraft.world.phys.Vec3(1,0,0),0xffffffff);
                continue;
            }
            for(int i=0;i<16;i++){
                double t=i*(path.size()-1)/15.;
                int j=(int)t;
                var point=path.get(j).lerp(path.get(Math.min(j+1,path.size()-1)),t-j).subtract(origin);
                int at=(16*rows+i)*3;
                scene.combatPaths[at]=(float)point.x;
                scene.combatPaths[at+1]=(float)point.y;
                scene.combatPaths[at+2]=(float)point.z;
            }
            int at=rows++*4;
            scene.combatProfiles[at]=width;
            float contactAge=needle?spider.actions.age(partial)-23:lash?spider.actions.age(partial)-12:
                    boss.level().getGameTime()-boss.spiderData().getLong("DragAt")+partial;
            scene.combatProfiles[at+1]=net.minecraft.util.Mth.clamp((contactAge+3)/6,0,1);
            scene.combatProfiles[at+2]=.28F+.19F*(slot+1);
            scene.combatProfiles[at+3]=needle?-1F:1F;
        }
        if(failed||rows==0||scene==null)return;
        var renderer=scene;
        var view=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(stack.last().pose());
        var eye=view.invert(new Matrix4f()).transformPosition(new org.joml.Vector3f());
        var camera=new Matrix4f(RenderSystem.getProjectionMatrix()).mul(view);
        int atlas=Minecraft.getInstance().getTextureManager().getTexture(ConsumeTendrilSegmentMesh.TEXTURE).getId();
        try(var state=new State()){
            upload(4,renderer.dynamic[2],16,rows,GL_RGB,renderer.combatPaths);
            upload(5,renderer.combatTiming,1,rows,GL_RGBA,renderer.combatProfiles);
            bind(12,atlas);
            glDisable(GL_CULL_FACE);glEnable(GL_DEPTH_TEST);glDepthMask(true);glDisable(GL_BLEND);
            int shader=renderer.strand;
            glUseProgram(shader);renderer.integer(shader,"absent",0);renderer.integer(shader,"combat",1);
            renderer.integer(shader,"paths",4);renderer.integer(shader,"timing",5);
            float brightness=.38F+.62F*Math.max((light>>20)&15,(light>>4)&15)/15F;
            float seconds=(boss.tickCount+partial)/20F;
            renderer.gridPass(shader,0,rows*3,camera,new float[]{eye.x,eye.y,eye.z},seconds,brightness);
        }catch(RuntimeException ex){
            failed=true;
            com.codex.blacklight.BlacklightNeoMod.LOGGER.error("Greene combat tendrils disabled after GL error",ex);
        }
    }
    // The entity pass may run more than once for a shader pack (including its shadow map).
    // Only draw the raw GLSL scene into the final world colour target, with its terrain depth.
    private static final Map<EncounterMob,Integer> packedScenes=new LinkedHashMap<>();

    static void draw(EncounterMob boss,float partial,PoseStack stack,
                     net.minecraft.client.renderer.MultiBufferSource buffers,int light,
                     GreeneSpiderRenderer spider,GreeneGoddessRenderer goddess){
        if(failed)return;
        if(scene==null){
            beginLoad();
            if(loading==null)return;
            try(var saved=new State()){
                scene=new GreeneMoltRenderer(loading.join());
            }catch(IOException|RuntimeException ex){
                failed=true;
                com.codex.blacklight.BlacklightNeoMod.LOGGER.error("Greene molt renderer unavailable; reload resources to retry",ex);
                return;
            }finally{loading=null;}
        }
        if(scene==null)return;
        float t=Math.min(23,boss.greeneBattle().age(partial)/20F);
        scene.combatModel=goddess;
        if(t<13.2F || ShaderPackCompat.active()){
            scene.sampleBody(boss,t,partial);
            stack.pushPose();
            try{
                stack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180-boss.greeneBattle().collapseYaw()));
                stack.scale(GreeneForm.OUTBREAK_SCALE,GreeneForm.OUTBREAK_SCALE,GreeneForm.OUTBREAK_SCALE);
                if(t<13.2F){
                    scene.sampleBends(boss,t,partial);
                    spider.drawMolt(boss,partial,stack,buffers,light,scene.boneUpload,t,scene.legBends);
                }else{
                    goddess.drawMolt(scene.boneUpload,stack,buffers,light);
                }
            }finally{stack.popPose();}
        }
        if(ShaderPackCompat.active()){
            if(!ShaderPackCompat.shadowPass())packedScenes.put(boss,light);
            return;
        }
        var camera=new Matrix4f(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix()).mul(stack.last().pose());
        drawScene(boss,partial,camera,light);
    }

    public static boolean hasPendingWork(){
        return (scene!=null && !scene.surgeFloors.isEmpty()) || !packedScenes.isEmpty() || !litColonies.isEmpty();
    }
    public static void finishFrame(Matrix4f view,Matrix4f projection,Vec3 eye,float partial){
        boolean hasSurges=scene!=null && !scene.surgeFloors.isEmpty();
        if(!hasSurges && packedScenes.isEmpty() && litColonies.isEmpty())return;
        var mc=Minecraft.getInstance();
        var main=mc.getMainRenderTarget();
        if(main==null||org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING)!=main.frameBufferId){
            packedScenes.clear();litColonies.clear();return;
        }
        if(hasSurges)scene.drawLingeringSurges(view,projection,eye,partial);
        if(packedScenes.isEmpty() && litColonies.isEmpty())return;
        try{
            if(!ShaderPackCompat.active())return;
            main.bindWrite(true);
            for(var entry:litColonies.entrySet()){
                var boss=entry.getKey();
                if(boss.isRemoved() || boss.level()!=mc.level || !boss.goddess.active())continue;
                var offset=boss.getPosition(partial).subtract(eye);
                var modelView=new Matrix4f(view).translate((float)offset.x,(float)offset.y,(float)offset.z)
                        .mul(com.codex.blacklight.combat.GoddessRig.root(boss,partial));
                var lit=entry.getValue();
                drawColony(lit.colony,lit.ticks,modelView,projection,lit.light,lit.overlay,lit.offsets,lit.radiance,true);
            }
            for(var entry:packedScenes.entrySet()){
                var boss=entry.getKey();
                if(boss.isRemoved() || boss.level()!=mc.level || boss.greeneStage()!=GreeneBattleCycle.MOLTING)continue;
                var offset=boss.getPosition(partial).subtract(eye);
                var camera=new Matrix4f(projection).mul(view).translate((float)offset.x,(float)offset.y,(float)offset.z);
                drawScene(boss,partial,camera,entry.getValue());
            }
        }finally{
            packedScenes.clear();litColonies.clear();
        }
    }

    private void drawLingeringSurges(Matrix4f view,Matrix4f projection,Vec3 eye,float partial){
        var mc=Minecraft.getInstance();
        var main=mc.getMainRenderTarget();
        if(main==null||org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING)!=main.frameBufferId)return;
        for(var it=surgeFloors.entrySet().iterator();it.hasNext();){
            var entry=it.next();
            var boss=entry.getKey();
            if(boss.isRemoved() || boss.level()!=mc.level){it.remove();continue;}
            if(boss.greeneStage()==GreeneBattleCycle.MOLTING)continue;
            var floor=entry.getValue();
            float age=(float)(floor.age+(boss.level().getGameTime()-floor.lastFrame)+partial);
            if(floor.age<GreeneMoltSurge.ARRIVAL-3 || age>=MoltSurgeFloor.CLEAR_AGE){it.remove();continue;}
            var offset=floor.origin.subtract(eye);
            var camera=new Matrix4f(projection).mul(view).translate((float)offset.x,(float)offset.y,(float)offset.z);
            main.bindWrite(true);
            try(var saved=new State()){drawSurge(eye.subtract(floor.origin),age,camera,floor);}
            catch(RuntimeException ex){failed=true;com.codex.blacklight.BlacklightNeoMod.LOGGER.error("Greene surge disabled after GL error",ex);return;}
        }
    }

    private static void drawScene(EncounterMob boss,float partial,Matrix4f camera,int light){
        if(failed||scene==null)return;
        int[] skins=new int[7];skins[0]=skin("textures/entity/greene_goddess_tissue.png");
        for(int i=0;i<4;i++)skins[i+1]=Minecraft.getInstance().getTextureManager().getTexture(CommonInfectedRenderer.skin(i)).getId();
        skins[5]=Minecraft.getInstance().getTextureManager().getTexture(ConsumeTendrilSegmentMesh.TEXTURE).getId();
        skins[6]=skin("textures/entity/consume_charcoal_skin.png");
        int lightmap=ShaderPackCompat.active()?0:levelLightmap();
        try(var state=new State()){
            scene.render(boss,partial,camera,light,skins,lightmap);
        }catch(RuntimeException ex){
            failed=true;
            com.codex.blacklight.BlacklightNeoMod.LOGGER.error("Greene molt draw disabled after GL error",ex);
        }
    }
    public static void clearClientState(){packedScenes.clear();litColonies.clear();if(scene!=null)scene.surgeFloors.clear();}
    public static void invalidate(){packedScenes.clear();litColonies.clear();loading=null;failed=false;if(scene!=null){scene.close();scene=null;}}
    @Override public void close(){
        for(int v:vaos)glDeleteVertexArrays(v);for(int v:buffers)glDeleteBuffers(v);
        for(int v:textures)glDeleteTextures(v);for(int v:programs)glDeleteProgram(v);
    }
    private static final class State implements AutoCloseable {
        final int program=glGetInteger(GL_CURRENT_PROGRAM),vao=glGetInteger(GL_VERTEX_ARRAY_BINDING),buffer=glGetInteger(GL_ARRAY_BUFFER_BINDING);
        final int active=glGetInteger(GL_ACTIVE_TEXTURE),src=glGetInteger(GL_BLEND_SRC_RGB),dst=glGetInteger(GL_BLEND_DST_RGB),srcA=glGetInteger(GL_BLEND_SRC_ALPHA),dstA=glGetInteger(GL_BLEND_DST_ALPHA);
        final boolean blend=glIsEnabled(GL_BLEND),cull=glIsEnabled(GL_CULL_FACE),depth=glIsEnabled(GL_DEPTH_TEST),write=glGetBoolean(GL_DEPTH_WRITEMASK);
        final int unpackBuffer=glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING),alignment=glGetInteger(GL_UNPACK_ALIGNMENT);
        final int rowLength=glGetInteger(GL_UNPACK_ROW_LENGTH),skipRows=glGetInteger(GL_UNPACK_SKIP_ROWS);
        final int skipPixels=glGetInteger(GL_UNPACK_SKIP_PIXELS);
        final int[] texture=new int[15];
        State(){for(int i=0;i<texture.length;i++){glActiveTexture(GL_TEXTURE0+i);texture[i]=glGetInteger(GL_TEXTURE_BINDING_2D);}}
        private void toggle(int f,boolean on){if(on)glEnable(f);else glDisable(f);}
        public void close(){
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER,unpackBuffer);
            glPixelStorei(GL_UNPACK_ALIGNMENT,alignment);glPixelStorei(GL_UNPACK_ROW_LENGTH,rowLength);
            glPixelStorei(GL_UNPACK_SKIP_ROWS,skipRows);glPixelStorei(GL_UNPACK_SKIP_PIXELS,skipPixels);
            for(int i=0;i<texture.length;i++)bind(i,texture[i]);glActiveTexture(active);
            glUseProgram(program);glBindVertexArray(vao);glBindBuffer(GL_ARRAY_BUFFER,buffer);
            toggle(GL_BLEND,blend);toggle(GL_CULL_FACE,cull);toggle(GL_DEPTH_TEST,depth);
            glBlendFuncSeparate(src,dst,srcA,dstA);glDepthMask(write);
        }
    }
}
