package com.codex.blacklight.client.renderer;

import net.minecraft.client.model.*;
import net.minecraft.client.model.geom.ModelPart;
import com.codex.blacklight.mixin.client.AgeableModelAccessor;
import com.codex.blacklight.mixin.client.ModelPartChildrenAccessor;
import java.util.*;

/** Semantic parts survive posing: never infer an arm from a world-space cut plane. */
public final class ConsumeAnatomy {
    public static final int BODY=0,HEAD=1,RIGHT_ARM=2,LEFT_ARM=3,RIGHT_LEG=4,LEFT_LEG=5,TAIL=6,COUNT=7;
    private static final java.util.regex.Pattern CAMEL_PATTERN = java.util.regex.Pattern.compile("([a-z])([A-Z])");
    private static final java.util.regex.Pattern ALPHA_NUM_PATTERN = java.util.regex.Pattern.compile("([a-zA-Z])([0-9])");
    private static final java.util.regex.Pattern NUM_ALPHA_PATTERN = java.util.regex.Pattern.compile("([0-9])([a-zA-Z])");
    private static final java.util.regex.Pattern SPLIT_PATTERN = java.util.regex.Pattern.compile("[^a-z0-9]+");
    private static final Set<String> ARM_TOKENS = Set.of("bicep","claw","pincer","paw","foreleg","flipper","fl","fr");
    private static final Set<String> LEG_TOKENS = Set.of("femur","calf","hindleg","bl","br","rl","rr");
    private static final Set<String> BODY_TOKENS = Set.of("body","thorax","abdomen","waist","trunk");
    private static final java.util.concurrent.ConcurrentHashMap<String, Integer> NAME_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<EntityModel<?>, Map<ModelPart, Integer>> MODEL_CACHE = new WeakHashMap<>();
    private ConsumeAnatomy(){}
    public interface Consumer {
        void anatomy(int part);
        void anatomy(float[] weights);
        void anatomy(ModelPart part);
    }
    public static int named(String name,int fallback){
        Integer cached=NAME_CACHE.get(name);
        if(cached==null){
            cached=classifyName(name);
            if(NAME_CACHE.size()<4096)NAME_CACHE.putIfAbsent(name,cached);
        }
        return cached>=0?cached:fallback;
    }
    private static int classifyName(String name){
        String n=name.toLowerCase(Locale.ROOT);
        String norm=NUM_ALPHA_PATTERN.matcher(ALPHA_NUM_PATTERN.matcher(CAMEL_PATTERN.matcher(name).replaceAll("$1_$2")).replaceAll("$1_$2")).replaceAll("$1_$2")
                .toLowerCase(Locale.ROOT);
        Set<String> w=new HashSet<>(Arrays.asList(SPLIT_PATTERN.split(norm)));
        boolean left=n.contains("left")||n.endsWith("_l")||w.contains("l")||w.contains("fl")||w.contains("bl")||w.contains("rl");
        boolean right=n.contains("right")||n.endsWith("_r")||w.contains("r")||w.contains("fr")||w.contains("br")||w.contains("rr");
        if(n.contains("head")||n.contains("jaw")||n.equals("hat")||n.contains("nose")||n.contains("ear")||w.contains("skull")||w.contains("cranium"))return HEAD;
        if(n.contains("tail")||w.contains("caudal"))return TAIL;
        if(n.equals("arms"))return RIGHT_ARM; // Villager's folded arms are one connected model part.
        if(n.contains("arm")||n.contains("hand")||n.contains("elbow")||n.contains("shoulder")||n.contains("wing")
                ||!Collections.disjoint(w,ARM_TOKENS)
                ||(n.contains("front")&&n.contains("leg")))return left?LEFT_ARM:right?RIGHT_ARM:-1;
        if(n.contains("leg")||n.contains("thigh")||n.contains("shin")||n.contains("knee")||n.contains("foot")||n.contains("ankle")
                ||!Collections.disjoint(w,LEG_TOKENS))return left?LEFT_LEG:right?RIGHT_LEG:-1;
        if(n.equals("body")||n.contains("torso")||n.contains("chest")||n.contains("spine")||n.contains("pelvis")||n.equals("hips")
                ||!Collections.disjoint(w,BODY_TOKENS))return BODY;
        return -1;
    }
    public static Map<ModelPart,Integer> model(EntityModel<?> model){
        synchronized(MODEL_CACHE){
            var cached=MODEL_CACHE.get(model);
            if(cached!=null)return cached;
        }
        Map<ModelPart,Integer> parts=new IdentityHashMap<>();
        if(model instanceof HumanoidModel<?> h){
            tree(parts,h.body,BODY);tree(parts,h.head,HEAD);tree(parts,h.hat,HEAD);
            tree(parts,h.rightArm,RIGHT_ARM);tree(parts,h.leftArm,LEFT_ARM);tree(parts,h.rightLeg,RIGHT_LEG);tree(parts,h.leftLeg,LEFT_LEG);
        }else if(com.codex.blacklight.client.animation.ReceiverModelPose.root(model)!=null)
            tree(parts,com.codex.blacklight.client.animation.ReceiverModelPose.root(model),BODY);
        else if(model instanceof AgeableModelAccessor a){
            for(var head:a.blacklight$heads())tree(parts,head,HEAD);
            int[] ids={BODY,RIGHT_LEG,LEFT_LEG,RIGHT_ARM,LEFT_ARM,TAIL};int i=0;
            for(var body:a.blacklight$body())tree(parts,body,ids[Math.min(i++,ids.length-1)]);
        }
        Map<ModelPart,Integer> frozen=Collections.unmodifiableMap(parts);
        synchronized(MODEL_CACHE){MODEL_CACHE.put(model,frozen);}
        return frozen;
    }
    private static void tree(Map<ModelPart,Integer> out,ModelPart p,int id){
        out.put(p,id);
        ((ModelPartChildrenAccessor)(Object)p).blacklight$children().forEach((name,child)->tree(out,child,named(name,id)));
    }
}
