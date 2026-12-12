package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.animation.*;
import com.codex.blacklight.infection.TissueTopology;
import com.codex.blacklight.mixin.client.*;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.*;
import java.lang.Math;
import java.util.*;

/** Read-only bind geometry. A model's children are indexed once and never
 * retained by species ID: resource reloads may replace its complete rig. */
final class TissueRigLayout {
    private static final Map<EntityModel<?>,Map<String,TissueRigLayout>> CACHE=new WeakHashMap<>();
    static final class Socket {
        final ModelPart part;
        final TissueTopology.Node node;
        final Vector3f center;
        final Quaternionf inverse;
        final float w,h,d;
        boolean parentOfFoot;
        Socket(ModelPart part,TissueTopology.Node node,Vector3f center,Quaternionf inverse,float w,float h,float d){
            this.part=part;this.node=node;this.center=center;this.inverse=inverse;this.w=w;this.h=h;this.d=d;
        }
    }
    final List<Socket> sockets;
    final TissueTopology.Plan plan;
    final Map<ModelPart,TissueTopology.Joint> binding=new IdentityHashMap<>();
    final Set<ModelPart> displacedFace=Collections.newSetFromMap(new IdentityHashMap<>());
    final boolean metadata;
    private TissueRigLayout(List<Socket> parts,String family,boolean metadata){
        this.metadata=metadata;sockets=List.copyOf(parts);
        var nodes=parts.stream().map(s->s.node).toList();
        plan=TissueTopology.analyze(nodes,family);
        var support=com.codex.blacklight.infection.TissueSecondaryMotion.supports(nodes,plan);
        for(int i=0;i<support.length;i++)parts.get(i).parentOfFoot=support[i];
        for(var link:parts){
            String name=link.node.name().toLowerCase(Locale.ROOT);
            if(name.equals("nose")||name.equals("eye")||name.equals("beak"))displacedFace.add(link.part);
        }
        for(var j:plan.joints())binding.put(parts.get(j.index()).part,j);
    }
    static void clear(){CACHE.clear();}
    static TissueRigLayout fit(EntityModel<?> model,String family){
        String medium="air".equals(family)?"air":"water".equals(family)?"water":"ground";
        return CACHE.computeIfAbsent(model,k->new HashMap<>()).computeIfAbsent(medium,k->read(model,k));
    }
    private static TissueRigLayout read(EntityModel<?> model,String family){
        List<Socket> parts=new ArrayList<>();
        boolean metadata=model instanceof NativeGeometryMetadata;
        try{
            Map<String,ModelPart> roots=new LinkedHashMap<>();
            if(model instanceof HumanoidModel<?> h){
                roots.put("body",h.body);roots.put("head",h.head);
                roots.put("right_arm",h.rightArm);roots.put("left_arm",h.leftArm);
                roots.put("right_leg",h.rightLeg);roots.put("left_leg",h.leftLeg);
            }else{
                var root=ReceiverModelPose.root(model);
                if(root!=null)roots.put("root",root);
                else {
                    roots.putAll(ReflectedBoneRoots.find(model,ModelPart.class,p->access(p).blacklight$children().values()));
                    if(roots.isEmpty()&&model instanceof AgeableModelAccessor a){
                        int n=0;
                        for(var p:a.blacklight$heads())roots.put("head"+n++,p);
                        for(var p:a.blacklight$body())roots.put("node"+n++,p);
                    }
                }
            }
            var visited=Collections.newSetFromMap(new IdentityHashMap<ModelPart,Boolean>());
            for(var e:roots.entrySet())append(parts,visited,e.getValue(),e.getKey(),-1,new Matrix4f(),0,model instanceof GeoNativeGeometry geo?geo:null);
        }catch(RuntimeException|LinkageError invalid){parts.clear();}
        var layout=new TissueRigLayout(parts,family,metadata);
        // Vanilla builds the parrot's crest and beak from separate children.
        // Only hide those children when the entire head is being replaced.
        if(model instanceof net.minecraft.client.model.ParrotModel)
            for(var part:parts)switch(part.node.name()){
                case "head2","feather","beak1","beak2" -> layout.displacedFace.add(part.part);
                default -> {}
            }
        return layout;
    }
    private static ModelPartChildrenAccessor access(ModelPart part){return (ModelPartChildrenAccessor)(Object)part;}
    private static void append(List<Socket> parts,Set<ModelPart> visited,ModelPart part,String name,int parent,Matrix4f parentMatrix,int depth,GeoNativeGeometry geo){
        if(depth>64||parts.size()>=384||!visited.add(part))throw new IllegalArgumentException("Unsafe part hierarchy");
        var pose=part.getInitialPose();
        var matrix=new Matrix4f(parentMatrix).translate(pose.x,pose.y,pose.z).rotateZYX(pose.zRot,pose.yRot,pose.xRot);
        var rotation=matrix.getNormalizedRotation(new Quaternionf());
        var cubes=access(part).blacklight$cubes();
        if(cubes.size()>512)throw new IllegalArgumentException("Too many cubes");
        float w=0,h=0,d=0,max=-1;
        Vector3f center=new Vector3f();
        for(var cube:cubes){
            float dx=cube.maxX-cube.minX,dy=cube.maxY-cube.minY,dz=cube.maxZ-cube.minZ;
            float score=Math.max(dx,.08F)*Math.max(dy,.08F)*Math.max(dz,.08F);
            if(!Float.isFinite(score))throw new IllegalArgumentException("Invalid cube");
            if(score<=max)continue;
            max=score;w=dx;h=dy;d=dz;
            center.set((cube.minX+cube.maxX)*.5F,(cube.minY+cube.maxY)*.5F,(cube.minZ+cube.maxZ)*.5F);
        }
        if(max<0&&geo!=null){
            var plane=geo.membrane(part);
            if(plane!=null){
                center.set(plane.x(),plane.y(),plane.z());
                w=plane.w();h=plane.h();d=plane.d();
            }
        }
        var pos=matrix.transformPosition(new Vector3f(center));
        var box=new TissueTopology.Node(name,parent,pos.x,pos.y,pos.z,
                Math.abs(matrix.m00())*w+Math.abs(matrix.m10())*h+Math.abs(matrix.m20())*d,
                Math.abs(matrix.m01())*w+Math.abs(matrix.m11())*h+Math.abs(matrix.m21())*d,
                Math.abs(matrix.m02())*w+Math.abs(matrix.m12())*h+Math.abs(matrix.m22())*d);
        int index=parts.size();
        parts.add(new Socket(part,box,center,rotation.conjugate(),w,h,d));
        for(var e:new TreeMap<>(access(part).blacklight$children()).entrySet())
            append(parts,visited,e.getValue(),e.getKey(),index,matrix,depth+1,geo);
    }
    String describe(){
        StringBuilder b=new StringBuilder(plan.label());
        for(var socket:sockets){
            var n=socket.node;if(n.w()+n.h()+n.d()<.01F)continue;
            var role=binding.get(socket.part);
            b.append(" ").append(n.name()).append("=").append(role==null?"-":role.role());
            if(b.length()>1200)break;
        }
        return b.toString();
    }
}
