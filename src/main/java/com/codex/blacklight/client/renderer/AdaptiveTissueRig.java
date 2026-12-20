package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.*;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;

/** A render scope for a single actor. Each visible socket follows the final
 * animated joint. Adapters with metadata-only bones never re-emit source cubes. */
public final class AdaptiveTissueRig {
    private record Sample(org.joml.Matrix4f pose,org.joml.Matrix3f normal,int light,int overlay,int alpha){}
    private record Frame(TissueTopology.Plan plan,int captured,int cells,boolean replaced){}
    private static final Map<Entity,Frame> LAST=new WeakHashMap<>();
    private static final Map<Entity,String> REBUILT=new WeakHashMap<>();
    static void complete(Entity actor,TissueTopology.Mode mode,TissueRebody.Pattern pattern,int cells){
        REBUILT.put(actor,mode+" rebuilt="+pattern+" cells="+cells);
    }
    private final TissueRigLayout layout;
    private final TissueAdaptation growth;
    private final TissueMolt molt;
    private final boolean external;
    private final TissueSecondaryMotion motion;
    private final MorphPosture.Motion movement;
    private final LivingEntity proxy;
    private final BlacklightInfectedHost host;
    private final Map<ModelPart,TissueTopology.Joint> layers=new IdentityHashMap<>();
    private final Map<ModelPart,TissueRigLayout.Socket> coats=new IdentityHashMap<>();
    private final Sample[] samples;
    private final boolean preserveShape;
    private boolean emitted,replacing;
    boolean rebuildPart(ModelPart part,PoseStack.Pose pose,int light,int overlay,int color){
        if(!replacing||emitted||growth==null||color>>>24==0)return false;
        var joint=layout.binding.get(part);
        if(joint==null){
            // A separate nose or pupil is part of the replaced face.
            return layout.displacedFace.contains(part);
        }
        if(joint.role()!=TissueTopology.Role.TRUNK&&joint.role()!=TissueTopology.Role.HEAD)return false;
        var node=layout.sockets.get(joint.index()).node;
        if(Math.min(node.w(),Math.min(node.h(),node.d()))<=.01F||node.w()+node.h()+node.d()<.075F)return false;
        capture(part,pose,light,overlay,color);
        return samples[joint.index()]!=null;
    }

    public static String inspect(EntityModel<?> model,String medium){
        return TissueRigLayout.fit(CitadelNativeGeometry.adapt(model),medium).describe();
    }
    public static String lastFrame(Entity actor){
        var adult=REBUILT.get(actor);if(adult!=null)return adult;
        var value=LAST.get(actor);
        return value==null?null:value.plan().label()+" captured="+value.captured()+" cells="+value.cells()+(value.replaced()?" rebuilt="+value.plan().mode():"");
    }
    static void clear(){REBUILT.clear();LAST.clear();TissueRigLayout.clear();}
    static AdaptiveTissueRig bind(BlacklightInfectedHost host,LivingEntity proxy,EntityModel<?> model,float partial){
        if(host.hasMultipartBody()||host.isEvolved()||host.devourerIdentity()||host.giantBoss()||host.tissueAge()<TissueGrowth.MATURITY_TICKS)return null;
        boolean nativeMob=host.hostData().getBoolean("NativeVisual");
        if(!nativeMob&&TissueLineage.family(host.speciesId())>=0&&"ground".equals(host.family())&&!host.adaptation().active())return null;
        return new AdaptiveTissueRig(host,proxy,model,partial);
    }
    private AdaptiveTissueRig(BlacklightInfectedHost h,LivingEntity mob,EntityModel<?> model,float partial){
        host=h;proxy=mob;external=!h.speciesId().startsWith("minecraft:");
        layout=TissueRigLayout.fit(model,h.family());
        samples=new Sample[layout.sockets.size()];
        var mode=layout.plan.mode();
        boolean wearing=false;
        for(var slot:net.minecraft.world.entity.EquipmentSlot.values()){
            if(!mob.getItemBySlot(slot).isEmpty()){wearing=true;break;}
        }
        preserveShape=wearing||!mob.isAlive()||mob.isSleeping()||mob.isPassenger()||mob.isVehicle()||mob instanceof net.minecraft.world.entity.Saddleable saddle&&saddle.isSaddled();
        movement=preserveShape || h.morphPosture()==null ? null : h.morphPosture().motion(partial);
        if(!layout.plan.active()||mob.isBaby()||h.isBaby()||h.isInvisible()||mob.isInvisible()){
            growth=null;motion=null;molt=null;return;
        }
        int kind=switch(mode){
            case UPRIGHT -> TissueCranium.HUMAN;
            case WINGED -> TissueCranium.BIRD;
            case QUADRUPED -> TissueCranium.BULL;
            default -> TissueCranium.HUNTER;
        };
        var f=TissueLineage.expression(kind,h.speciesId(),h.tissueSeed(),h.tissueAge(),h.nativeTissueCore(),h.tissueInheritance());
        float elapsed=h.tissueStrikeElapsed(partial);
        float hit=Math.max(Mth.sin(Mth.PI*h.getAttackAnim(partial)),elapsed<0?0:Math.max(0,1-Math.abs(elapsed-TissueOrgans.HIT)/9F));
        if(h.organActionCore()!=null)hit=Math.max(hit,TissueOrganCycle.cycle(h.organActionCore()).effort(h.organActionElapsed(partial)));
        float water=Math.max(h.organExpression(TissueCore.GILL_LAMELLA,partial),h.organExpression(TissueCore.GILL_RAKER,partial));
        LivingEntity actor=h.hostData().getBoolean("NativeVisual")?mob:h;
        float pace=actor.walkAnimation.speed(partial)*2;
        float walk=actor.walkAnimation.position(partial)*.6662F;
        float action=h.getAttackAnim(partial);
        if(h.organActionCore()!=null){
            var cycle=TissueOrganCycle.cycle(h.organActionCore());
            action=TissueSecondaryMotion.phase(h.organActionElapsed(partial),cycle.windup(),cycle.contact(),cycle.retract(),cycle.end());
        }else if(elapsed>=0){
            action=TissueSecondaryMotion.phase(elapsed,TissueOrgans.WINDUP,TissueOrgans.HIT,TissueOrgans.GRAB_RELEASE,TissueOrgans.DURATION);
        }
        boolean head=layout.plan.joints().stream().anyMatch(j->j.role()==TissueTopology.Role.HEAD);
        boolean fluid=mode==TissueTopology.Mode.WINGED||mode==TissueTopology.Mode.MANTLE||mode==TissueTopology.Mode.SWIMMER;
        replacing=fluid&&!external&&!layout.metadata&&!preserveShape&&h.tissueAge()>=TissueGrowth.ANCIENT_TICKS;
        var state=h.adaptation();
        int variant=state.active()?state.branch():(replacing||external?h.foundingBranch():0);
        growth=new TissueAdaptation(mode,f,h.tissueAge(),water,h.tickCount+partial,hit,pace,head,replacing,variant,h.speciesId());
        growth.structure(layout.plan,layout.metadata);
        float progress=state.progress(h.level().getGameTime(),partial);
        if(external&&state.active()&&!preserveShape)growth.externalMolt(state,progress);
        TissueMorphProfile form=!preserveShape&&state.active()
                ?LineageRenderer.profile(h,actor instanceof net.minecraft.world.entity.Mob mobActor?mobActor:h,state):null;
        molt=!preserveShape&&state.active()?new TissueMolt(state,f.side(),progress,actor.tickCount+partial,walk,pace,hit,form):null;
        if(molt!=null)molt.headSocket(head);
        motion=new TissueSecondaryMotion(mode,f,growth.stage(),h.tickCount+partial,walk,pace,action,water);
    }
    void coat(EntityModel<?> model){
        if(growth==null||layout.metadata)return;
        var coat=TissueRigLayout.fit(model,host.family());
        if(coat.plan.mode()==layout.plan.mode()){
            layers.putAll(coat.binding);
            coat.binding.forEach((part,joint)->coats.put(part,coat.sockets.get(joint.index())));
        }
    }
    void transform(ModelPart part,PoseStack stack){
        if(growth==null||layout.metadata||(growth.stage()<=.001F&&molt==null))return;
        var joint=layout.binding.get(part);
        if(joint==null)joint=layers.get(part);
        if(joint==null)return;
        var link=coats.get(part);
        if(link==null)link=layout.sockets.get(joint.index());
        var raw=growth.pose(joint,link.w,link.h,link.d,preserveShape);
        var shift=motion.apply(joint,raw,preserveShape,link.parentOfFoot);
        if(molt!=null&&!external)shift=molt.pose(joint,shift,link.parentOfFoot);
        if(movement!=null)shift=movement.bend(layout.plan.mode(),joint,shift,link.parentOfFoot);
        if(shift.pitch()!=0||shift.yaw()!=0||shift.roll()!=0)
            stack.mulPose(new Quaternionf().rotationYXZ(shift.yaw(),shift.pitch(),shift.roll()));
        if(shift.sx()!=1||shift.sy()!=1||shift.sz()!=1)stack.scale(shift.sx(),shift.sy(),shift.sz());
    }
    void capture(ModelPart part,PoseStack.Pose pose,int light,int overlay,int color){
        if(growth==null||emitted||!pose.pose().isFinite()||!pose.normal().isFinite())return;
        var joint=layout.binding.get(part);
        if(joint==null||samples[joint.index()]!=null||color>>>24==0)return;
        // A copy is necessary. By flush time the original pose stack has unwound.
        samples[joint.index()]=new Sample(new org.joml.Matrix4f(pose.pose()),new org.joml.Matrix3f(pose.normal()),light,overlay,color>>>24);
    }
    void flush(MultiBufferSource buffers){
        if(emitted)return;
        emitted=true;
        int count=0,boxes=0;
        if(growth!=null&&(growth.stage()>.008F||molt!=null)&&!layout.plan.joints().isEmpty()
                &&samples[layout.plan.joints().get(0).index()]!=null){
            var stack=new PoseStack();
            var sink=new Bounded();
            var surface=LineageRenderer.surface(stack);
            sink.target=surface;
            for(var joint:layout.plan.joints()){
                Sample sample=samples[joint.index()];
                if(sample==null)continue;
                count++;
                var s=layout.sockets.get(joint.index());
                stack.last().pose().set(sample.pose);stack.last().normal().set(sample.normal);
                stack.translate(s.center.x/16F,s.center.y/16F,s.center.z/16F);
                boolean rest=switch(joint.role()){
                    case TRUNK,HEAD,SEGMENT -> true;
                    default -> false;
                };
                if(rest)stack.mulPose(s.inverse);
                stack.scale(1/16F,-1/16F,-1/16F);
                try(var slot=AdaptiveRagdoll.attachment(s.part);
                    var page=surface.bindSurface(buffers,sample.overlay,sample.light,sample.alpha)){
                    int trunk=layout.plan.joints().get(0).index();
                    if(external)growth.anchor(s.node,layout.sockets.get(trunk).node);
                    growth.draw(sink,joint,rest?s.node.w():s.w,rest?s.node.h():s.h,rest?s.node.d():s.d);
                    if(molt!=null&&molt.specialized()&&(joint.role()==TissueTopology.Role.HEAD||
                            joint.role()==TissueTopology.Role.LEG&&joint.order()<4)){
                        var local=new Bounded();
                        local.target=sink.target;
                        if(joint.role()==TissueTopology.Role.HEAD)molt.facial(local,s.node.w(),s.node.h(),s.node.d());
                        else molt.sole(local,s.w,s.h,s.d);
                        boxes+=local.cells;
                    }
                    if(molt!=null&&joint.index()==trunk&&joint.role()==TissueTopology.Role.TRUNK){
                        // Do not spend the host's face and foot budget on the dorsal arms.
                        var limbs=new Bounded();
                        limbs.target=sink.target;
                        molt.mount(limbs,0,0,0,s.node.w(),s.node.h(),s.node.d(),external);
                        boxes+=limbs.cells;
                    }
                }
            }
            boxes+=sink.cells;
        }
        var result=new Frame(layout.plan,count,boxes,replacing&&count>0);
        REBUILT.remove(proxy);REBUILT.remove(host);
        LAST.put(proxy,result);LAST.put(host,result);
    }
    private static final class Bounded implements TissueStride.Cell{
        TissueStride.Cell target;
        int cells;
        @Override public void box(float x,float y,float z,float w,float h,float d,float p,float q,float r,int color){
            if(cells>=128||!(Math.min(w,Math.min(h,d))>.005F)||!Float.isFinite(x+y+z+w+h+d+p+q+r))return;
            target.box(x,y,z,w,h,d,p,q,r,color);cells++;
        }
    }
}
