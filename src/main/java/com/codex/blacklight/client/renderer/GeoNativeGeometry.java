package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.*;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Mob;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.*;
import software.bernie.geckolib.util.RenderUtils;
import java.util.*;

/** A read-only anatomy view of real baked Geo cubes. Source bones and animation
 * remain in GeckoLib. Capture uses the actual posed joint, not a cached world box. */
public final class GeoNativeGeometry extends HierarchicalModel<Mob> implements NativeGeometryMetadata {
    private final ModelPart root;
    private final Map<GeoBone,ModelPart> parts=new IdentityHashMap<>();
    // Flat surfaces are useful for attachment, never for volume, collision
    // or the backfilled donor model. Keep them out of the solid cube list.
    record Membrane(float x,float y,float z,float w,float h,float d){}
    private final Map<ModelPart,Membrane> membranes=new IdentityHashMap<>();
    Membrane membrane(ModelPart part){return membranes.get(part);}
    private int cubeCount;
    public GeoNativeGeometry(BakedGeoModel source){
        var children=new LinkedHashMap<String,ModelPart>();
        for(var bone:source.topLevelBones())children.put(bone.getName(),build(bone,0));
        root=new ModelPart(List.of(),children);
    }
    private ModelPart build(GeoBone bone,int depth){
        if(depth>128)return new ModelPart(List.of(),Map.of());
        var cubes=new ArrayList<ModelPart.Cube>();
        Membrane plane=null;
        float largest=0;
        for(var cube:bone.getCubes()){
            var rawSize=cube.size();
            if(rawSize==null||!Double.isFinite(rawSize.x+rawSize.y+rawSize.z))continue;
            boolean thin=rawSize.x<.5||rawSize.y<.5||rawSize.z<.5;
            if(thin){
                var name=bone.getName().toLowerCase(Locale.ROOT);
                if(!(name.contains("wing")||name.contains("fin")||name.contains("tail")||name.contains("flipper")||name.contains("elytra")))continue;
                if((rawSize.x>=.5?1:0)+(rawSize.y>=.5?1:0)+(rawSize.z>=.5?1:0)<2)continue;
            }
            var pose=new PoseStack();RenderUtils.translateToPivotPoint(pose,cube);RenderUtils.rotateMatrixAroundCube(pose,cube);RenderUtils.translateAwayFromPivotPoint(pose,cube);
            float x=Float.POSITIVE_INFINITY,y=x,z=x,X=-x,Y=-x,Z=-x;
            for(var quad:cube.quads())if(quad!=null)for(var vertex:quad.vertices()){
                var point=pose.last().pose().transformPosition(new Vector3f(vertex.position()));
                float a=point.x*16-bone.getPivotX(),b=bone.getPivotY()-point.y*16,c=point.z*16-bone.getPivotZ();
                if(!Float.isFinite(a)||!Float.isFinite(b)||!Float.isFinite(c))continue;
                x=Math.min(x,a);y=Math.min(y,b);z=Math.min(z,c);X=Math.max(X,a);Y=Math.max(Y,b);Z=Math.max(Z,c);
            }
            if(!Float.isFinite(x+y+z+X+Y+Z))continue;
            if(thin){
                float w=X-x,h=Y-y,d=Z-z;
                float area=Math.max(w*h,Math.max(h*d,w*d));
                if(area>largest){
                    plane=new Membrane((x+X)*.5F,(y+Y)*.5F,(z+Z)*.5F,w,h,d);
                    largest=area;
                }
                continue;
            }
            if(X-x<.01F||Y-y<.01F||Z-z<.01F)continue;
            cubes.add(new ModelPart.Cube(0,0,x,y,z,X-x,Y-y,Z-z,0,0,0,false,64,64,EnumSet.allOf(Direction.class)));cubeCount++;
        }
        var children=new LinkedHashMap<String,ModelPart>();
        for(var child:bone.getChildBones())children.put(child.getName(),build(child,depth+1));
        var part=new ModelPart(cubes,children);var parent=bone.getParent();var initial=bone.getInitialSnapshot();
        float px=parent==null?0:parent.getPivotX(),py=parent==null?0:parent.getPivotY(),pz=parent==null?0:parent.getPivotZ();
        float ox=initial==null?0:initial.getOffsetX(),oy=initial==null?0:initial.getOffsetY(),oz=initial==null?0:initial.getOffsetZ();
        var rest=PartPose.offsetAndRotation(bone.getPivotX()-px-ox,-(bone.getPivotY()-py+oy),bone.getPivotZ()-pz+oz,
                initial==null?0:-initial.getRotX(),initial==null?0:initial.getRotY(),initial==null?0:-initial.getRotZ());
        part.setInitialPose(rest);part.loadPose(rest);
        if(initial!=null){part.xScale=initial.getScaleX();part.yScale=initial.getScaleY();part.zScale=initial.getScaleZ();}
        if(plane!=null&&cubes.isEmpty())membranes.put(part,plane);
        parts.put(bone,part);return part;
    }
    public int cubeCount(){return cubeCount;}
    public int jointCount(){return parts.size();}
    public ModelPart joint(GeoBone bone){return parts.get(bone);}
    public boolean capture(GeoBone bone,PoseStack stack,int light,int overlay){
        var part=parts.get(bone);if(part==null||bone.isHidden())return false;
        AdaptiveRagdoll.attachmentAlias(part,bone);
        stack.pushPose();
        try{
            // Gecko's layer callback follows translateAwayFromPivotPoint. Rebase to
            // the real joint and normalize its upward Y axis to ModelPart coordinates.
            RenderUtils.translateToPivotPoint(stack,bone);stack.scale(1,-1,1);
            InfectedMorphology.capture(part,stack.last(),light,overlay,0xffffffff);
        }finally{stack.popPose();}
        return true;
    }
    @Override public ModelPart root(){return root;}
    @Override public void setupAnim(Mob entity,float limb,float speed,float age,float yaw,float pitch){}
}
