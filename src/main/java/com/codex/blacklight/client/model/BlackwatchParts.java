package com.codex.blacklight.client.model;

import com.codex.blacklight.mixin.client.ModelPartChildrenAccessor;
import com.codex.blacklight.client.renderer.CrowdDetail;
import com.codex.blacklight.client.renderer.ShaderQuads;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import net.minecraft.client.model.geom.ModelPart;

/** A walk of the original model in vanilla render order. Only the hierarchy is
 * cached. Visibility, scale, pose and tint are read again for each actor. */
final class BlackwatchParts {
    private final ModelPart part;
    // Only animated parts need their own transform. Borrow it during recursion,
    // returning it after all children and never retaining the caller's stack.
    private PoseStack reusable;
    private final ModelPart.Cube[] cubes;
    private final BlackwatchParts[] children;

    private final boolean fineTrim,smallTrim,shadowTrim,weaponFitting;
    private final BlackwatchParts[] distantChildren,shadowChildren,massedChildren;
    private final CrowdDetail.Box[] closedBoxes;

    private BlackwatchParts(ModelPart part){this(part,false,false);}
    private BlackwatchParts(ModelPart part,boolean equipment,boolean weapon) {
        this.part=part;
        var access=(ModelPartChildrenAccessor)(Object)part;
        cubes=access.blacklight$cubes().toArray(ModelPart.Cube[]::new);
        children=access.blacklight$children().entrySet().stream()
                .map(e->new BlackwatchParts(e.getValue(),equipment||e.getKey().equals("equipment"),weapon||e.getKey().equals("weapon_mount")))
                .toArray(BlackwatchParts[]::new);
        // Only small fittings on the uniform. Never drop joints, rank, hands or carried items.
        float area=equipment&&children.length==0&&cubes.length==1?area(cubes[0]):Float.MAX_VALUE;
        fineTrim=area<5F;
        smallTrim=area<15F;
        shadowTrim=area<36F;
        weaponFitting=weapon&&children.length==0&&cubes.length==1&&fitting(cubes[0]);
        shadowChildren=java.util.Arrays.stream(children).filter(c->!c.shadowTrim).toArray(BlackwatchParts[]::new);
        massedChildren=weapon&&java.util.Arrays.stream(shadowChildren).anyMatch(c->c.weaponFitting)
                ?java.util.Arrays.stream(shadowChildren).filter(c->!c.weaponFitting).toArray(BlackwatchParts[]::new)
                :shadowChildren;
        distantChildren=java.util.Arrays.stream(children).filter(c->!c.smallTrim).toArray(BlackwatchParts[]::new);
        closedBoxes=new CrowdDetail.Box[cubes.length];
        for(int i=0;i<cubes.length;i++)closedBoxes[i]=CrowdDetail.Box.bake(cubes[i]);
    }

    static BlackwatchParts[] collect(Iterable<ModelPart> head,Iterable<ModelPart> body) {
        var parts=new ArrayList<BlackwatchParts>();
        for(var part:head)parts.add(new BlackwatchParts(part));
        for(var part:body)parts.add(new BlackwatchParts(part));
        return parts.toArray(BlackwatchParts[]::new);
    }

    int checkCoverage(com.mojang.blaze3d.platform.NativeImage texture){
        int covered=0;
        for(var box:closedBoxes)if(box!=null&&box.checkCoverage(texture))covered++;
        for(var node:children)covered+=node.checkCoverage(texture);
        return covered;
    }

    private static float area(ModelPart.Cube c){
        float w=c.maxX-c.minX,h=c.maxY-c.minY,d=c.maxZ-c.minZ;
        return Math.max(w*h,Math.max(h*d,w*d));
    }

    static boolean fitting(ModelPart.Cube c){
        // Skip screws and sights only. Protect narrow barrels and magazines.
        return area(c)<4F&&Math.max(c.maxX-c.minX,Math.max(c.maxY-c.minY,c.maxZ-c.minZ))<3F;
    }

    // 1.21 stores a normalisation flag alongside the matrices. A fresh stack
    // is safe for rigid transforms only. Scaled parents need a full pose copy.
    static boolean reusablePose(PoseStack stack,ModelPart part){
        return stack.getClass()==PoseStack.class&&part.xScale==1&&part.yScale==1&&part.zScale==1
                &&(stack.last().pose().properties()&org.joml.Matrix4fc.PROPERTY_ORTHONORMAL)!=0;
    }
    static boolean identity(ModelPart part) {
        return part.x==0&&part.y==0&&part.z==0&&part.xRot==0&&part.yRot==0&&part.zRot==0
                &&part.xScale==1&&part.yScale==1&&part.zScale==1;
    }

    void draw(PoseStack stack,VertexConsumer out,int light,int overlay,int color,boolean distant,boolean trimShadow) {
        draw(stack,out,light,overlay,color,distant,trimShadow,false);
    }
    void draw(PoseStack stack,VertexConsumer out,int light,int overlay,int color,boolean distant,boolean trimShadow,boolean sun) {
        if(!part.visible||trimShadow&&shadowTrim||distant&&fineTrim||(cubes.length==0&&children.length==0))return;
        // Most fabric and armour panels inherit the parent's transform verbatim.
        boolean moved=!identity(part);
        boolean borrow=moved&&reusablePose(stack,part);
        if(borrow){
            var local=reusable==null?new PoseStack():reusable;
            reusable=null;
            local.last().pose().set(stack.last().pose());
            local.last().normal().set(stack.last().normal());
            stack=local;
        }else if(moved)stack.pushPose();
        try{
            if(moved)part.translateAndRotate(stack);
            if(!part.skipDraw){
                var pose=stack.last();
                boolean cached=distant||ShaderQuads.writing(out);
                for(int i=0;i<cubes.length;i++){
                    if(cached&&closedBoxes[i]!=null){
                        closedBoxes[i].draw(pose,out,light,overlay,(color>>>16&255)/255F,(color>>>8&255)/255F,(color&255)/255F,(color>>>24)/255F,distant,sun);
                    }else{
                        ShaderQuads.beforeVanilla(out);
                        cubes[i].compile(pose,out,light,overlay,color);
                    }
                }
            }
            var visible=trimShadow?(com.codex.blacklight.client.renderer.BattleFrames.massed()?massedChildren:shadowChildren)
                    :distant&&com.codex.blacklight.client.renderer.BattleFrames.dense()?distantChildren:children;
            for(var child:visible)child.draw(stack,out,light,overlay,color,distant,trimShadow,sun);
        }finally{
            if(borrow){
                if(stack.clear())reusable=stack;
            }else if(moved)stack.popPose();
        }
    }
}
