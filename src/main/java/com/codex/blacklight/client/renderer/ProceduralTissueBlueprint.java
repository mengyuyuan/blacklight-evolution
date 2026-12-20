package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.animation.ReceiverModelPose;
import com.codex.blacklight.infection.TissueMorphogenesis;
import com.codex.blacklight.infection.TissueChimera;
import com.codex.blacklight.mixin.client.AgeableModelAccessor;
import com.codex.blacklight.mixin.client.ModelPartChildrenAccessor;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.*;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.*;
import java.util.*;

/** Reads real bind geometry. Registry/species names never select organ geometry. */
final class ProceduralTissueBlueprint {
    record RegionSpec(TissueMorphogenesis.Region data,int cubeSlot,Map<TissueMorphogenesis.Mesh,float[][]> parents) {
        RegionSpec(TissueMorphogenesis.Region data,int cubeSlot){this(data,cubeSlot,Map.of());}
    }
    record Definition(List<RegionSpec> regions,Map<String,ModelPart> parts) {}
    record Snapshot(TissueChimera.Body body,ModelPart anchor,Matrix4f bind,TissueMorphogenesis.Box anchorBox,Map<ModelPart,Matrix4f> transforms,Map<String,ModelPart> paths) {}
    private static final Map<EntityModel<?>,Snapshot> NATIVE=new WeakHashMap<>();
    // A species has many organ layouts but only one rest skeleton per model and layer.
    private record Skeleton(Map<String,ModelPart> parts,TissueMorphogenesis.PreparedRig rig,List<Secondary> secondary) {}
    private static final Map<EntityModel<?>,Skeleton> SKINS=new WeakHashMap<>(),COATS=new WeakHashMap<>();
    static void reloadNative(){NATIVE.clear();SKINS.clear();COATS.clear();}
    /** Read immutable native bind geometry, including muzzle, horns and limb proportions. */
    static Snapshot snapshot(EntityModel<?> model){return NATIVE.computeIfAbsent(model,ProceduralTissueBlueprint::snapshotNative);}
    private static Snapshot snapshotNative(EntityModel<?> model){
        Map<String,ModelPart> parts=new TreeMap<>();Map<ModelPart,Matrix4f> bind=new IdentityHashMap<>();
        var root=ReceiverModelPose.root(model);
        if(root!=null)collect(root,"root",new Matrix4f(),parts,bind);
        else if(model instanceof HumanoidModel<?> h){
            collect(h.body,"body",new Matrix4f(),parts,bind);collect(h.head,"head",new Matrix4f(),parts,bind);
            collect(h.rightArm,"right_arm",new Matrix4f(),parts,bind);collect(h.leftArm,"left_arm",new Matrix4f(),parts,bind);
            collect(h.rightLeg,"right_leg",new Matrix4f(),parts,bind);collect(h.leftLeg,"left_leg",new Matrix4f(),parts,bind);
        }else if(model instanceof AgeableModelAccessor a){int i=0;for(var p:a.blacklight$heads())collect(p,"head_"+i++,new Matrix4f(),parts,bind);i=0;for(var p:a.blacklight$body())collect(p,"body_"+i++,new Matrix4f(),parts,bind);}
        var anatomy=ConsumeAnatomy.model(model);var result=new ArrayList<TissueChimera.Part>();ModelPart anchor=null,fallbackAnchor=null;TissueMorphogenesis.Box anchorBox=null,fallbackBox=null;float best=-1,fallbackBest=-1;
        for(var entry:parts.entrySet()){
            String path=entry.getKey(),rawLeaf=path.substring(path.lastIndexOf('/')+1);
            if(rawLeaf.matches("(?i).*_r\\d+$")||rawLeaf.matches("(?i)^cube_?\\d*$"))continue;
            String normalizedLeaf=rawLeaf.replaceAll("([a-z])([A-Z])","$1_$2")
                    .replaceAll("([a-zA-Z])([0-9])","$1_$2")
                    .replaceAll("([0-9])([a-zA-Z])","$1_$2")
                    .toLowerCase(Locale.ROOT);
            Set<String> words=new HashSet<>(Arrays.asList(normalizedLeaf.split("[^a-z0-9]+")));
            if(!Collections.disjoint(words,Set.of("saddle","saddleback","saddlefront","noseband","rein","reins","stirrup","stirrups","bridle",
                    "microphone","leash","collar","bell","bag","pack","flag","banner","quiver","cloak","cape","robe","skirt","cloth",
                    "hat","jacket","sleeve","sleeves","pants","armor","armour","overlay"))
                    ||(words.contains("chest")&&!Collections.disjoint(words,Set.of("l","r","left","right"))))continue;
            ModelPart part=entry.getValue();Matrix4f matrix=bind.get(part);int role=TissueChimera.appendageRole(path,anatomy.getOrDefault(part,TissueMorphogenesis.semanticRole(rawLeaf)));
            int index=0;for(var cube:((ModelPartChildrenAccessor)(Object)part).blacklight$cubes()){
                if(index>=24||result.size()>=192)break;
                if(cube.maxX-cube.minX<.02F||cube.maxY-cube.minY<.02F||cube.maxZ-cube.minZ<.02F)continue;
                var points=new ArrayList<TissueMorphogenesis.V>();var faces=new ArrayList<int[]>();var uv=new ArrayList<float[]>();
                cube.compile(new PoseStack().last(),new com.codex.blacklight.forge.ForgeVertexConsumer(){
                    final float[] current=new float[8];int count;
                    @Override public void addVertex(float x,float y,float z,int color,float u,float v,int overlay,int light,float nx,float ny,float nz){
                        points.add(value(matrix.transformPosition(new Vector3f(x*16,y*16,z*16))));current[count*2]=u;current[count*2+1]=v;
                        if(++count==4){int start=points.size()-4;faces.add(new int[]{start,start+1,start+2,start+3});uv.add(current.clone());count=0;}
                    }
                    @Override public VertexConsumer addVertex(float x,float y,float z){throw new UnsupportedOperationException("Native cube must supply full vertices");}
                    @Override public VertexConsumer setColor(int a,int b,int c,int d){return this;}
                    @Override public VertexConsumer setUv(float u,float v){return this;}
                    @Override public VertexConsumer setUv1(int u,int v){return this;}
                    @Override public VertexConsumer setUv2(int u,int v){return this;}
                    @Override public VertexConsumer setNormal(float x,float y,float z){return this;}
                },0,0,1,1,1,1);
                var box=TissueChimera.bounds(points);
                // Muzzle, horns and child meshes rotate with their actual head/shoulder joint.
                final int semantic=role;var joint=role>0&&role<=5?parts.entrySet().stream()
                        .filter(e->(path.equals(e.getKey())||path.startsWith(e.getKey()+"/"))&&anatomy.getOrDefault(e.getValue(),-1)==semantic)
                        .min(Comparator.comparingInt(e->e.getKey().length())).map(Map.Entry::getValue).orElse(part):part;
                var pivot=value(bind.get(joint).transformPosition(new Vector3f()));
                result.add(new TissueChimera.Part(path+"#"+index++,role,pivot,List.copyOf(points),List.copyOf(faces),List.copyOf(uv)));
                float volume=(cube.maxX-cube.minX)*(cube.maxY-cube.minY)*(cube.maxZ-cube.minZ);
                if(role==0&&volume>best){best=volume;anchor=part;anchorBox=box;}
                if(volume>fallbackBest){fallbackBest=volume;fallbackAnchor=part;fallbackBox=box;}
            }
        }
        if(anchor==null){anchor=fallbackAnchor;anchorBox=fallbackBox;}
        if(result.isEmpty()||anchor==null)return null;
        return new Snapshot(new TissueChimera.Body(List.copyOf(result),TissueChimera.bounds(result.stream().flatMap(p->p.vertices().stream()).toList()),anchorBox),anchor,new Matrix4f(bind.get(anchor)),anchorBox,Map.copyOf(bind),Map.copyOf(parts));
    }
    private record Secondary(TissueMorphogenesis.Bone bone,ModelPart part,int cubeSlot) {}
    private ProceduralTissueBlueprint(){}
    static Definition generate(EntityModel<?> model,int variant,boolean coat) {
        return generate(model,variant,coat,-1);
    }
    private static Skeleton skeleton(EntityModel<?> model,boolean coat) {
        Map<String,ModelPart> parts=new TreeMap<>();Map<ModelPart,Matrix4f> bind=new IdentityHashMap<>();
        var root=ReceiverModelPose.root(model);
        if(root!=null)collect(root,"root",new Matrix4f(),parts,bind);
        else if(model instanceof HumanoidModel<?> h) {
            collect(h.body,"body",new Matrix4f(),parts,bind);collect(h.head,"head",new Matrix4f(),parts,bind);
            collect(h.rightArm,"right_arm",new Matrix4f(),parts,bind);collect(h.leftArm,"left_arm",new Matrix4f(),parts,bind);
            collect(h.rightLeg,"right_leg",new Matrix4f(),parts,bind);collect(h.leftLeg,"left_leg",new Matrix4f(),parts,bind);
        } else if(model instanceof AgeableModelAccessor ageable) {
            int i=0;for(var p:ageable.blacklight$heads())collect(p,"head_"+i++,new Matrix4f(),parts,bind);
            i=0;for(var p:ageable.blacklight$body())collect(p,"body_"+i++,new Matrix4f(),parts,bind);
        }
        var anatomy=ConsumeAnatomy.model(model);var bones=new ArrayList<TissueMorphogenesis.Bone>();var secondary=new ArrayList<Secondary>();
        for(var entry:parts.entrySet()) {
            String path=entry.getKey(),rawLeaf=path.substring(path.lastIndexOf('/')+1);
            if(rawLeaf.matches("(?i).*_r\\d+$")||rawLeaf.matches("(?i)^cube_?\\d*$"))continue;
            String name=rawLeaf
                    .replaceAll("([a-z])([A-Z])","$1_$2")
                    .replaceAll("([a-zA-Z])([0-9])","$1_$2")
                    .replaceAll("([0-9])([a-zA-Z])","$1_$2")
                    .toLowerCase(Locale.ROOT);
            Set<String> words=new HashSet<>(Arrays.asList(name.split("[^a-z0-9]+")));
            if(!Collections.disjoint(words,Set.of("eye","eyes","ear","ears","horn","horns","saddle","saddleback","saddlefront","noseband",
                    "rein","reins","stirrup","stirrups","bridle","microphone","leash","collar","bell","bag","pack","flag","banner","quiver",
                    "tumor","tumors","tendril","tendrils","cloak","cape","robe","skirt","cloth","whisker","whiskers"))
                    ||(words.contains("chest")&&!Collections.disjoint(words,Set.of("l","r","left","right")))
                    ||!coat&&!Collections.disjoint(words,Set.of("hat","jacket","sleeve","pants","armor","armour","overlay")))continue;
            ModelPart part=entry.getValue();var cube=((ModelPartChildrenAccessor)(Object)part).blacklight$cubes().stream()
                    .max(Comparator.comparingDouble(c->(c.maxX-c.minX)*(c.maxY-c.minY)*(c.maxZ-c.minZ))).orElse(null);
            if(cube==null)continue;
            var box=new TissueMorphogenesis.Box(new TissueMorphogenesis.V(cube.minX,cube.minY,cube.minZ),new TissueMorphogenesis.V(cube.maxX,cube.maxY,cube.maxZ));
            if(java.lang.Math.min(box.span(0),java.lang.Math.min(box.span(1),box.span(2)))<.5F)continue;
            var inverse=new Matrix4f(bind.get(part)).invert();
            int role=TissueChimera.appendageRole(path,TissueMorphogenesis.semanticRole(name));
            if(root==null&&model instanceof AgeableModelAccessor&&!(model instanceof HumanoidModel<?>))role=anatomy.getOrDefault(part,role);
            // A neck and a muzzle follow the head, but are not additional heads.
            if(name.contains("neck")||name.equals("head_parts"))role=0;
            if(name.contains("mouth")||name.contains("muzzle")||name.contains("nose")||name.contains("jaw")||name.contains("mane")
                    ||name.contains("snout")||name.contains("beak")||name.contains("belly"))role=6;
            Vector3f centre=bind.get(part).transformPosition(new Vector3f((cube.minX+cube.maxX)*.5F,(cube.minY+cube.maxY)*.5F,(cube.minZ+cube.maxZ)*.5F));
            var bone=new TissueMorphogenesis.Bone(path,role,box,direction(inverse,0,-1,0),direction(inverse,0,0,-1),direction(inverse,1,0,0),value(centre));
            bones.add(bone);
            if(role==1&&!(model instanceof NativeGeometryMetadata)) {
                var cubes=((ModelPartChildrenAccessor)(Object)part).blacklight$cubes();
                for(int i=0;i<cubes.size();i++) {
                    var extra=cubes.get(i);if(extra==cube)continue;
                    var bounds=new TissueMorphogenesis.Box(new TissueMorphogenesis.V(extra.minX,extra.minY,extra.minZ),new TissueMorphogenesis.V(extra.maxX,extra.maxY,extra.maxZ));
                    // A wolf muzzle can share its skull bone. Keep tiny native
                    // ears/horns, but cover substantial secondary head volumes
                    // without creating another mouth or another attacking organ.
                    if(!bounds.usable()||bounds.volume()<box.volume()*.12F)continue;
                    String alias=path+"#surface_"+i;
                    Vector3f extraCentre=bind.get(part).transformPosition(new Vector3f((extra.minX+extra.maxX)*.5F,(extra.minY+extra.maxY)*.5F,(extra.minZ+extra.maxZ)*.5F));
                    secondary.add(new Secondary(new TissueMorphogenesis.Bone(alias,6,bounds,bone.up(),bone.forward(),bone.right(),value(extraCentre)),part,i));
                }
            }
        }
        return new Skeleton(Map.copyOf(parts),TissueMorphogenesis.prepareRig(bones),List.copyOf(secondary));
    }
    static Definition generate(EntityModel<?> model,int variant,boolean coat,int donorPlan) {
        var rest=(coat?COATS:SKINS).computeIfAbsent(model,m->skeleton(m,coat));
        var secondary=rest.secondary();
        // Additional surfaces depend on the remaining face budget for this variant.
        Map<String,ModelPart> parts=secondary.isEmpty()?rest.parts():new HashMap<>(rest.parts());
        var plan=TissueMorphogenesis.generatePrepared(variant,rest.rig(),!coat,donorPlan);
        // Keep the generator's typed stages, faces and bone frames all the way to binding.
        var regions=new ArrayList<RegionSpec>(plan.regions().size()+secondary.size());
        for(var region:plan.regions())regions.add(new RegionSpec(region,-1));
        int faces=plan.faces();
        for(var extra:secondary) {
            var addition=TissueMorphogenesis.generate(variant,List.of(extra.bone),false);
            if(regions.size()+addition.regions().size()>TissueMorphogenesis.MAX_BONES||faces+addition.faces()>TissueMorphogenesis.MAX_FACES)continue;
            for(var region:addition.regions()) {
                regions.add(new RegionSpec(region,extra.cubeSlot));
                parts.put(extra.bone.path(),extra.part);
            }
            faces+=addition.faces();
        }
        return new Definition(List.copyOf(regions),Map.copyOf(parts));
    }
    private static TissueMorphogenesis.V value(Vector3f v){return new TissueMorphogenesis.V(v.x,v.y,v.z);}
    private static TissueMorphogenesis.V direction(Matrix4f inverse,float x,float y,float z){return value(inverse.transformDirection(new Vector3f(x,y,z)).normalize());}
    private static void collect(ModelPart part,String path,Matrix4f parent,Map<String,ModelPart> parts,Map<ModelPart,Matrix4f> bind) {
        if(bind.containsKey(part)||parts.size()>=192)return;
        var rest=part.getInitialPose();var world=new Matrix4f(parent).translate(rest.x,rest.y,rest.z).rotateZYX(rest.zRot,rest.yRot,rest.xRot);
        parts.put(path,part);bind.put(part,world);
        new TreeMap<>(((ModelPartChildrenAccessor)(Object)part).blacklight$children()).forEach((name,child)->collect(child,path+"/"+name,world,parts,bind));
    }
}
