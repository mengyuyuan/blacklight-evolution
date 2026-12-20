package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.mojang.blaze3d.vertex.*;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.*;

/** Local additions to an already posed host. A cell is about one model pixel.
 * Shape and placement follow the existing cube, including a rotated torso.
 * This pass never cancels the native renderer or touches a shared model. */
final class ParasiticFrame {
    private static final int HIDE=0x271f2d, PLATE=0x3d3544, EDGE=0x58495a, VEIN=0x8e1d30, CUT=0x591a26;
    private static final int[][] FACES={{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3},{0,2,3,1},{4,5,7,6}};
    private static final int[] NX={-1,1,0,0,0,0},NY={0,0,-1,1,0,0},NZ={0,0,0,0,-1,1};
    private final VertexConsumer out;
    private final PoseStack.Pose pose;
    private final int alpha,light,overlay,side;
    private final float growth,cx,cy,cz,unit,w,h,l;
    private final boolean pitched,distant;
    private final org.joml.Vector3f normal=new org.joml.Vector3f(),point=new org.joml.Vector3f();
    private ParasiticFrame(VertexConsumer out,PoseStack.Pose pose,ModelPart.Cube cube,
                            boolean pitched,int side,float growth,int color,int light,int overlay){
        this.out=out;this.pose=pose;this.pitched=pitched;this.side=side;this.growth=growth;
        distant=(color>>>24)==255&&CrowdDetail.distant(out,pose.pose());
        this.alpha=color&0xff000000;this.light=light;this.overlay=overlay;
        cx=(cube.maxX+cube.minX)*.5F;cy=(cube.maxY+cube.minY)*.5F;cz=(cube.maxZ+cube.minZ)*.5F;
        float bw=cube.maxX-cube.minX,bh=cube.maxY-cube.minY,bd=cube.maxZ-cube.minZ;
        unit=bw<=8?Math.max(.6F,Math.min(1,bw*.25F)):Math.min(1.75F,Math.max(.375F,Math.round(Math.min(bw,Math.max(bh,bd))*.4F)*.25F));
        w=bw*.5F/unit;h=(pitched?bd:bh)*.5F/unit;l=(pitched?bh:bd)*.5F/unit;
    }
    static void render(BlacklightInfectedHost host,float partial,ModelPart part,ModelPart.Cube cube,
                       PoseStack.Pose pose,MultiBufferSource buffers,int light,int overlay,int color,float aggregate){
        if(cube==null||host.isBaby()||host.hasMultipartBody()||host.isEvolved()||host.isInvisible())return;
        float g=TissueAnatomy.smooth((host.tissueAge()-TissueGrowth.MATURITY_TICKS)/12000F);
        if(g<=.02F||cube.maxX-cube.minX<2||cube.maxY-cube.minY<2||cube.maxZ-cube.minZ<2)return;
        int side=TissueOrganLayout.bladeSide(host.tissueSeed());
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE));
        try(var binding=AdaptiveRagdoll.attachment(part)){
            if(out instanceof ConsumeAnatomy.Consumer a)a.anatomy(part);
            var blocks=new ParasiticFrame(out,pose,cube,Math.abs(Math.sin(part.getInitialPose().xRot))>.65,
                    side,g,color,light,overlay);
            blocks.shoulder(host,partial,aggregate);
        }
    }
    private static float pair(BlacklightInfectedHost h,float p,TissueCore a,TissueCore b){
        return Math.max(h.organExpression(a,p),h.organExpression(b,p));
    }
    private void shoulder(BlacklightInfectedHost host,float p,float aggregate){
        boolean upright=host.humanoid()||h>l*1.28F;
        float colony=pair(host,p,TissueCore.VASCULAR,TissueCore.HEART);
        float armor=pair(host,p,TissueCore.OSTEODERM,TissueCore.NACRE);
        float fins=pair(host,p,TissueCore.GILL_LAMELLA,TissueCore.GILL_RAKER);
        float hunt=pair(host,p,TissueCore.TENDON,TissueCore.TONGUE);
        float rear=upright?-l*.83F:l*.21F;
        float level=h*(upright?.81F:1.06F);
        float ax=w*.78F;
        float bulk=Math.min(1,aggregate);
        if(colony<=.05F){
            block(ax,level-.85F,rear,3.5F+bulk,2.5F,4,HIDE);
            block(ax+.5F,level+.12F,rear,2.5F,1.37F,3,PLATE);
            if(bulk>.05F||armor>.05F){
                float scale=Math.max(bulk,armor);
                block(-ax,level-.65F,rear,3.5F,2+2*scale,4,HIDE);
                block(-ax,level+.62F*scale,rear,2.75F,scale,2.5F,EDGE);
            }
        }
        // Split the load along the scapula and send a narrow pulse down
        // the exposed seam. Both edges seat inside the host's own rib cage.
        if(colony>.05F){
            float drive=(float)Math.sin((host.tickCount+p)*.16F)*.5F+.5F;
            int seam=drive>.74F?0xba303b:drive>.31F?0x8f1d31:0x701a2b;
            if(upright){
                // Two offset vertical edges along the back of one shoulder.
                float bx=w*.66F, bz=-l*(.86F+.30F*colony);
                block(bx,h*.32F,bz,w*.81F,h*1.16F,l*.85F*colony,HIDE);
                block(bx+.19F*w,h*.53F,bz-.27F*l*colony,w*.44F,h*.92F,l*.54F*colony,PLATE);
                block(bx-.15F*w,h*.19F,bz-.31F*l*colony,w*.22F,h*.88F,l*.33F*colony,EDGE);
                block(bx+.04F*w,h*.49F,bz-.41F*l*colony,w*.09F,h*.68F,l*.23F*colony,seam);
                block(bx-.06F*w,h*.08F,bz-.41F*l*colony,w*.12F,h*.29F,l*.23F*colony,VEIN);
            }else{
                // Broad at the root, narrow at the top. The diagonal break
                // runs from the spine to the outer flank, never above it.
                float sx=w*(.77F+.26F*colony);
                float sy=h*(.66F+.15F*colony);
                block(.78F*w,sy,l*.16F,w*.89F,.86F*h,l*1.16F,HIDE);
                block(.69F*w,sy+.27F*h,.25F*l,.49F*w,.57F*h,.76F*l,PLATE);
                block(.65F*w,sy+.47F*h,.36F*l,.32F*w,.28F*h,.41F*l,EDGE);
                block(sx,sy+.12F*h,.43F*l,.42F*w,.71F*h,.41F*l,PLATE);
                block(sx,sy-.15F*h,-.13F*l,.49F*w,.92F*h,.48F*l,PLATE);
                block(sx+.075F*w,sy-.24F*h,.16F*l,.32F*w,1.14F*h,.18F*l,CUT);
                block(sx+.204F*w,sy-.10F*h,.165F*l,.12F*w,.74F*h,.087F*l,seam);
                block(sx+.224F*w,sy-.57F*h,.28F*l,.10F*w,.28F*h,.31F*l,VEIN);
                block(sx+.16F*w,sy-.82F*h,.39F*l,.17F*w,.44F*h,.09F*l,CUT);
                block(sx+.04F*w,sy-.76F*h,.49F*l,.31F*w,.86F*h,.19F*l,HIDE);
            }
        }else if(hunt>.05F||fins>.05F){
            float length=Math.max(hunt,fins);
            for(int i=0;i<3;i++){
                float z=rear-(1.25F+1.45F*i)*length;
                float y=level+(.75F+.75F*i)*length;
                block(ax+.5F,y,z,2*length,1.65F*length,2.25F*length,i==1?EDGE:PLATE);
                if(fins>.1F)block(ax+.48F,y-.85F,z-.25F,1.6F*fins,.65F*fins,2.6F*fins,CUT);
            }
        }
        // Staggered points along the flank. The individual cells never bend.
        float drop=Math.min(4,h*.76F);
        if(!upright){
            if(hunt>.05F)pursuit(host,p,hunt);
            if(armor>.05F)carapace(armor);
            if(host.quadruped()&&!"minecraft:chicken".equals(host.speciesId()))collar(armor,hunt,colony);
            if(colony>.05F)return;
            block(w*1.06F,level-1.7F,rear,1.5F,3.5F,2,HIDE);
            block(w*1.13F,level-2.5F,rear-1.25F,1.25F,1.5F,2.5F,VEIN);
            block(w*1.18F,level-drop,rear-2.5F,1,drop,1.5F,HIDE);
        }
    }
    /** Per-entity and per-pass. No shared ModelPart, animation key or cube
     * is overwritten, including when two stages of a species are visible. */
    static final class Skeleton {
        private final Map<ModelPart,Integer> roles=new java.util.IdentityHashMap<>();
        private final ModelPart.Cube[] cubes=new ModelPart.Cube[6];
        private final TissueForm form;
        private final int dominant;
        private float depth,thick;
        private boolean longBody,winged,upright;
        private float attack,featherAge;
        private Skeleton(BlacklightInfectedHost host,float partial){
            form=TissueForm.of(host.tissueAge(),
                    pair(host,partial,TissueCore.TENDON,TissueCore.TONGUE),
                    pair(host,partial,TissueCore.OSTEODERM,TissueCore.NACRE),
                    pair(host,partial,TissueCore.VASCULAR,TissueCore.HEART),
                    pair(host,partial,TissueCore.GILL_LAMELLA,TissueCore.GILL_RAKER),
                    pair(host,partial,TissueCore.GIZZARD,TissueCore.FERMENT));
            dominant=TissueOrganLayout.bladeSide(host.tissueSeed());
        }
        private static final java.util.Set<String> UPRIGHT_HOSTS=java.util.Set.of(
                "minecraft:husk","minecraft:zombie","minecraft:skeleton","minecraft:wither_skeleton");
        private static final String[] JOINTS={"body","head","right_front_leg","left_front_leg","right_hind_leg","left_hind_leg"};
        static Skeleton fit(BlacklightInfectedHost h,net.minecraft.client.model.EntityModel<?> model,net.minecraft.world.entity.LivingEntity proxy,float partial){
            if(h.isBaby()||h.isEvolved()||h.isMetamorphosing()
                    ||h.hasMultipartBody()||h.devourerIdentity()||h.isInvisible())return null;
            boolean quadruped=model instanceof net.minecraft.client.model.QuadrupedModel<?>;
            boolean upright=model instanceof net.minecraft.client.model.HumanoidModel<?>;
            boolean bird=model instanceof net.minecraft.client.model.ChickenModel<?>;
            if(!quadruped&&!upright&&!bird)return null;
            if(h.tissueAge()<=TissueGrowth.MATURITY_TICKS&&!bird)return null;
            if(bird&&!"minecraft:chicken".equals(h.speciesId()))return null;
            if(proxy instanceof net.minecraft.world.entity.Saddleable saddle&&saddle.isSaddled())return null;
            if(h.speciesId().equals("minecraft:mooshroom")||h.speciesId().equals("minecraft:sheep"))return null;
            if(upright){
                if(!UPRIGHT_HOSTS.contains(h.speciesId()))return null;
                for(var slot:net.minecraft.world.entity.EquipmentSlot.values())
                    if(!proxy.getItemBySlot(slot).isEmpty()||!h.getItemBySlot(slot).isEmpty())return null;
            }
            var skeleton=new Skeleton(h,partial);
            var root=com.codex.blacklight.client.animation.ReceiverModelPose.root(model);
            Map<String,ModelPart> parts;
            if(model instanceof net.minecraft.client.model.HumanoidModel<?> human){
                parts=Map.of("body",human.body,"head",human.head,"right_arm",human.rightArm,"left_arm",human.leftArm,
                        "right_leg",human.rightLeg,"left_leg",human.leftLeg);
                skeleton.roles.put(human.hat,1);
            }else{
                if(root==null)return null;
                parts=((com.codex.blacklight.mixin.client.ModelPartChildrenAccessor)(Object)root).blacklight$children();
                if(bird)for(String name:new String[]{"beak","red_thing"}){
                    var extra=parts.get(name);if(extra!=null)skeleton.roles.put(extra,1);
                }
            }
            skeleton.featherAge=TissueGrowth.progress(h.tissueAge());
            skeleton.attack=(float)Math.sin(Math.PI*h.getAttackAnim(partial));
            skeleton.winged=bird;skeleton.upright=upright;
            for(int role=0;role<6;role++){
                String name=quadruped?JOINTS[role]:switch(role){
                    case 2->bird?"right_wing":"right_arm";case 3->bird?"left_wing":"left_arm";
                    case 4->"right_leg";case 5->"left_leg";default->JOINTS[role];
                };
                ModelPart part=parts.get(name);if(part==null)return null;
                float largest=0;
                for(var c:((com.codex.blacklight.mixin.client.ModelPartChildrenAccessor)(Object)part).blacklight$cubes()){
                    float volume=(c.maxX-c.minX)*(c.maxY-c.minY)*(c.maxZ-c.minZ);
                    if(volume>largest){largest=volume;skeleton.cubes[role]=c;}
                }
                if(largest<=0||skeleton.roles.put(part,role)!=null)return null;
                if(role==0){
                    var c=skeleton.cubes[0];
                    boolean rotated=Math.abs(Math.sin(part.getInitialPose().xRot))>.65;
                    skeleton.depth=rotated?c.maxY-c.minY:c.maxZ-c.minZ;
                    skeleton.thick=rotated?c.maxZ-c.minZ:c.maxY-c.minY;
                    if(skeleton.depth<2||skeleton.thick<2)return null;
                }
            }
            skeleton.longBody=quadruped;
            if(!h.speciesId().startsWith("minecraft:")){
                // Extra child geometry or additional joints indicate a foreign rig.
                // Preserve its renderer and let surface growth do the work.
                if(!quadruped||parts.size()!=6)return null;
                for(var part:parts.values())
                    if(!((com.codex.blacklight.mixin.client.ModelPartChildrenAccessor)(Object)part).blacklight$children().isEmpty())return null;
            }
            return skeleton;
        }

        boolean birdLeg(ModelPart part){
            return winged&&roles.getOrDefault(part,-1)>=4;
        }
        PoseStack.Pose pose(ModelPart part,PoseStack.Pose original){
            var role=roles.get(part);if(role==null)return original;
            if(form.early()<=0)return original;
            var c=cubes[role];
            float x=(c.minX+c.maxX)/32F,y=(c.minY+c.maxY)/32F,z=(c.minZ+c.maxZ)/32F;
            float sx=1,sy=1,sz=1,dy=0,dz=0,dx=0,pitch=0,roll=0;
            // Keep the native animation. Apply proportions in joint space
            // after the wing flap, stride or strike, never in world space.
            float stage=.5F*(form.early()+form.late());
            int limbSign=(role&1)==0?-1:1;
            boolean main=limbSign==dominant;
            boolean rollZ=true;
            if(winged){
                if(role==0){
                    sx=1+.10F*stage+.22F*form.armor();sy=1+.31F*stage+.18F*form.hunt();sz=1-.13F*stage+.17F*form.gut();
                    pitch=-.24F*stage+.35F*form.hunt();dy=-.85F*stage;
                }else if(role==1){
                    dz=-1.85F*stage;dy=-.75F*stage+1.4F*form.hunt();
                    pitch=.18F*stage;sz=1+.16F*form.hunt();
                }else if(role<4){
                    x=0;y=0;z=0;
                    sx=1+.42F*stage;sy=1+(main?.78F:.37F)*stage;sz=1+.25F*stage;
                    roll=-limbSign*((main?1.15F:.76F)*stage+.19F*form.water());
                    dz=.66F*stage;dy=-.26F*stage;pitch=.43F*stage;
                }else{
                    y=c.maxY/16F;
                    sy=1+.17F*stage;sx=1+.10F*stage;
                    dx=limbSign*.42F*stage;
                }
            }else if(upright){
                if(role==0){
                    y=c.maxY/16F;
                    sx=1+.15F*stage+.25F*form.armor();sz=1+.33F*stage+.26F*form.gut();
                    pitch=.26F*stage+.11F*form.hunt();roll=dominant*.067F*stage;
                }else if(role==1){
                    y=0;z=0;dx=dominant*.60F*stage;dy=1.52F*stage;dz=-3.2F*stage-1.1F*form.hunt();
                    pitch=.13F*stage;
                }else if(role<4){
                    x=0;y=0;z=0;
                    sx=sz=1+(main?.40F:.12F)*stage+.18F*form.armor();
                    sy=1+(main?.61F:.06F)*stage+.12F*form.hunt();
                    pitch=(main?.92F:.27F)*stage*(1-attack*.83F);
                    roll=-limbSign*(main?.22F:.17F)*stage;
                    dx=limbSign*.98F*stage+dominant*.55F*stage;
                    dz=-2.68F*stage;dy=(main?.15F:1.11F)*stage;
                }else{
                    y=c.maxY/16F;dx=limbSign*1.17F*stage;
                    dz=(main?-1.62F:1.62F)*stage;
                    pitch=(main?-.14F:.14F)*stage;
                    sx=1+.23F*stage;sz=1+.14F*stage;
                }
            }else if(role==0){
                rollZ=Math.abs(Math.sin(part.getInitialPose().xRot))<=.65;
                boolean rotated=Math.abs(Math.sin(part.getInitialPose().xRot))>.65;
                sx=form.width();sy=rotated?form.length():form.height();sz=rotated?form.height():form.length();
                pitch=form.pitch();dy=form.lift()*thick;
                dx=dominant*.068F*form.colony()*(c.maxX-c.minX);
                roll=dominant*form.colony()*.09F;
            }else if(role==1){
                dy=form.headDrop()*thick;dz=-form.headReach()*depth;pitch=.055F*form.early()+form.hunt()*.19F+.15F*form.gut();
                sx=1+.17F*form.armor()-.09F*form.hunt();sy=1-.1F*form.hunt();
                sz=1+.22F*form.hunt()+.10F*form.water();
            }else{
                // Axial changes pivot around the sole, keeping the stance planted.
                int sign=role%2==0?-1:1;
                boolean fore=role<4,heavy=sign==dominant;
                y=c.maxY/16F;
                float len=c.maxY-c.minY;
                sy=fore?form.foreLength():form.hindLength();
                sx=1+form.early()*.06F+(fore&&heavy?.30F:.12F)*form.early()+.27F*form.armor()-.15F*form.hunt();
                sz=1+.15F*form.early()+.23F*form.armor();
                dx=sign*len*(.055F*form.early()+.045F*form.armor()+(heavy?.075F*form.colony():0));
                dz=depth*(fore?-1:1)*(.025F*form.early()+.12F*form.hunt()+.064F*form.water());
                pitch=(fore?-.065F:.068F)*form.early()+(fore?-.055F:.11F)*form.hunt();
            }
            var offset=new org.joml.Quaternionf().rotationZYX(part.zRot,part.yRot,part.xRot).conjugate()
                    .transform(new org.joml.Vector3f(dx,dy,dz).mul(1/16F));
            var copy=new PoseStack();copy.last().pose().set(original.pose());copy.last().normal().set(original.normal());
            copy.translate(x+offset.x,y+offset.y,z+offset.z);
            if(pitch!=0)copy.mulPose(com.mojang.math.Axis.XP.rotation(pitch));
            if(roll!=0)copy.mulPose((rollZ?com.mojang.math.Axis.ZP:com.mojang.math.Axis.YP).rotation(roll));
            copy.scale(sx,sy,sz);copy.translate(-x,-y,-z);
            return copy.last();
        }
        void add(ModelPart part,PoseStack.Pose pose,MultiBufferSource buffers,int light,int overlay,int color){
            var role=roles.get(part);if(role==null||role==0)return;
            boolean birdLeg=birdLeg(part);
            if(!birdLeg&&form.early()<.06F)return;
            if(!longBody&&!birdLeg&&(role==1||role>=4))return;
            if(upright&&(role==2?-1:1)!=dominant)return;
            int sign=role==1?dominant:role%2==0?-1:1;
            var out=buffers.getBuffer(RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE));
            try(var owner=AdaptiveRagdoll.attachment(part)){
                if(out instanceof ConsumeAnatomy.Consumer c)c.anatomy(part);
                var shape=new ParasiticFrame(out,pose,cubes[role],false,sign,birdLeg?1:form.early(),color,light,overlay);
                shape.extremity=true;
                if(birdLeg){
                    TissueAvianFoot.emit(featherAge,(form.early()+form.late())*.5F,shape::avianCell);
                }else if(role==1){
                    if(longBody)shape.muzzle(form);
                }else if(winged)shape.pinions(sign==dominant,form);
                else if(upright)shape.grasp();
                else shape.limb(role<4,sign==dominant,form.hunt(),form.armor(),form.colony(),form.water(),form.gut());
            }
        }
    }
    private void avianCell(float x,float y,float z,float dx,float dy,float dz,int tint){
        block(x*w,y*h,z*l,dx*w,dy*h,dz*l,tint);
    }
    private boolean extremity;
    private void muzzle(TissueForm form){
        float jaw=1+.30F*form.hunt()+.22F*form.gut();
        // Side plates latch under the original square muzzle. Leave the eyes
        // and central nose clear and keep the native horn sockets visible.
        block(w*.94F,-h*.44F,l*.45F,2.25F,2.25F,l*1.22F,PLATE);
        block(w*.9F,-h*.66F,l+.60F,1.75F,1.4F,2.75F*jaw,CUT);
        block(w*.9F,-h*.51F,l+1.7F*jaw,1.5F,1.75F,1.55F,0xa18b70);
        block(w*.90F,-h*.51F+1.25F,l+1.9F*jaw,1.03F,1.05F,1.00F,0xe2c49a);
        block(-w*.80F,-h*.62F,l+.05F,1.65F,1.4F,2.25F,HIDE);
        block(-w*.80F,-h*.62F,l+1.02F,1.35F,1.35F,1.2F,0xa18b70);
    }

    private void pinions(boolean large,TissueForm form){
        // Each flight feather is a separate, offset rectangular blade.
        float length=large?1.4F:1.0F;
        for(int i=0;i<3;i++){
            float reach=h*(.66F+.18F*i)*length;
            float q=l*(.60F-.61F*i);
            block(.2F,-h-.19F*reach,q,w*1.9F,reach*1.51F,l*.64F,i==1?CUT:HIDE);
            block(.2F,-h-.90F*reach,q-.05F,w*1.48F,reach*.43F,l*.45F,i==1?VEIN:EDGE);
        }
        if(form.colony()>.1F&&large){
            block(w,-.47F*h,.04F,w*1.5F,.88F*h,l*1.48F,0x7e2036);
            block(1.36F*w,-.55F*h,.04F,w,.32F*h,l*1.17F,0xc44d42);
        }
    }
    private void grasp(){
        float r=Math.min(w,l);
        block(w*.87F,-.32F*h,0,r*1.07F,h*.98F,1.95F*l,PLATE);
        block(w*1.28F,-.41F*h,.33F*l,r*.42F,h*.70F,.65F*l,CUT);
        block(w*1.29F,-.34F*h,.32F*l,r*.45F,h*.44F,.32F*l,VEIN);
        block(.08F,-.94F*h,0,w*2.44F,.56F*h,l*2.11F,HIDE);
        for(int i=-1;i<=1;i++){
            float n=r*(i==0?1.47F:1.18F);
            block(.77F*w*i,-h-.61F*n,.54F*l,.60F*w,n*1.05F,l*.74F,PLATE);
            block(.77F*w*i,-h-1.12F*n,.63F*l,.5F*w,n*.35F,l*.58F,0xb9917a);
        }
    }

    // Seven cells make a shingled fetlock and a low split hoof. The final
    // pair belongs to the most visible adaptation on this side of the body.
    private void limb(boolean fore,boolean heavy,float hunt,float armor,float colony,float water,float gut) {
        float r=Math.min(Math.min(w,l),h*.53F);
        if(r<=0F)return;
        float chase=hunt*(fore?(heavy?1F:.77F):.16F);
        float bulk=.44F*armor+.16F*gut;
        float foot=-h;
        int horn=armor>.55F?0xd0aa7c:0xb79377;

        // Leave the inner face, rear calf and upper skin visible. The
        // outer scale locks into the stock leg and overlaps the foot plate.
        block(w-.13F*r,foot+1.27F*r,.16F*l,
                (.56F+bulk)*r,(1.33F+.26F*armor)*r,1.24F*l,PLATE);
        block(w-.04F*r,foot+1.01F*r,l-.35F*r,
                (.44F+.22F*armor)*r,1.04F*r,.93F*r,heavy?CUT:HIDE);
        block(.055F*w,foot+.471F*r,l-.105F*r,
                (1.57F+.17F*armor)*w,(.73F+.14F*gut)*r,.84F*r,HIDE);

        // Two broad halves only. The keratin tips step down as the front
        // hoof extends, with a short, recessed cleft between the halves.
        for(int i=-1;i<=1;i+=2) {
            float x=w*(.05F+i*.374F);
            float lead=i>0?1F:.84F;
            float reach=r*((fore?.485F:.347F)+lead*chase*.96F+.16F*water);
            float tip=r*((fore?.24F:.165F)+chase*.345F*lead);
            block(x,foot+.356F*r,l+(reach-.08F*r)*.5F,
                    (.65F+.065F*water)*w,.45F*r,reach+.08F*r,i>0?PLATE:EDGE);
            block(x+i*.029F*w,foot+.171F*r,l+reach+(tip-.102F*r)*.5F,
                    (.47F+.08F*water)*w,.306F*r,tip+.102F*r,fore?horn:0x857062);
        }

        if(heavy&&colony>.04F) {
            // Vertical split in the shin, flush with the parent leg.
            float seam=colony*r;
            block(w-.01F*r,.22F*h,-.19F*l,.52F*seam,1.19F*h,.68F*l,HIDE);
            block(w+.20F*seam,.26F*h,-.16F*l,.17F*seam,.80F*h,.18F*l,VEIN);
        } else if(armor>.04F) {
            float plate=armor*r;
            block(w+.20F*plate,.20F*h,-.09F*l,
                    1.04F*plate,1.25F*plate,1.59F*plate,PLATE);
            block(w+.35F*plate,.20F*h+.46F*plate,-.09F*l-.15F*plate,
                    1.17F*plate,.43F*plate,1.34F*plate,EDGE);
        } else if(hunt>.04F) {
            // A backwards heel spur balances the long forward hunting cleft.
            float spur=hunt*r;
            block(.56F*w,.20F*h,-l-.12F*spur,
                    .70F*spur,1.17F*spur,.61F*spur,CUT);
            block(.56F*w,.20F*h+.25F*spur,-l-.53F*spur,
                    .48F*spur,.41F*spur,.55F*spur,fore?EDGE:horn);
        } else if(water>.04F) {
            // A web under the split hoof and a trailing heel paddle.
            block(.05F*w,foot+.28F*r,l+.26F*r,
                    .45F*w,.16F*r*water,.83F*r,CUT);
            block(.12F*w,foot+.57F*r,-l-.16F*r*water,
                    1.24F*w,.29F*r*water,.74F*r*water,EDGE);
        } else if(gut>.04F) {
            float pad=gut*r;
            block(.06F*w,foot+.37F*r,-l-.08F*pad,
                    1.48F*w,.62F*pad,.57F*pad,HIDE);
            block(w+.20F*pad,foot+.51F*r,-l+.18F*pad,
                    .66F*pad,.42F*pad,.97F*pad,0x885240);
        }
    }

    // The second forelimb unfolds in two strokes. The elbow remains buried
    // in the shoulder until the outer chain is thick enough to carry the wrist.
    private void pursuit(BlacklightInfectedHost host,float p,float hunt){
        float adult=TissueAnatomy.smooth((host.tissueAge()-24000)/12000F);
        float reach=(.27F+.73F*adult)*hunt;
        float beat=.042F*(float)Math.cos((host.tickCount+p)*.115F);
        float attack=Math.max((float)Math.sin(Math.PI*host.getAttackAnim(p)),TissueOrgans.extension(host.tissueStrikeElapsed(p)));
        float ax=w*.92F,ay=.64F*h,az=l*.47F;
        float ex=ax+w*.95F*reach,ey=ay-(.51F+beat)*h*reach,ez=az-(.78F-.24F*attack)*l*reach;
        float bx=ex-w*.23F*reach,by=ey-(.81F-.41F*attack)*h*reach,bz=ez+(1.30F+.28F*attack)*l*reach;
        float r=Math.max(1.65F,Math.min(w*.61F,h*.64F))*hunt;
        block(ax,ay,az,1.56F*r,1.34F*r,1.62F*r,PLATE);
        // A stepped upper arm turns outwards, showing the flexor in the gap
        // between the two overhanging scales.
        for(int i=0;i<3;i++){
            float t=(i+.5F)/3;
            float x=ax+(ex-ax)*t,y=ay+(ey-ay)*t,z=az+(ez-az)*t;
            block(x,y,z,r+(ex-ax)/3,.87F*r+(ay-ey)/3,.54F*r+(az-ez)/3,i==1?0x432134:HIDE);
            block(x+r*.54F,y+r*.09F,z,.48F*r,.63F*r,.46F*r+(az-ez)/3,i==1?0x91263a:EDGE);
        }
        block(ex,ey,ez,r*1.22F,r*1.24F,r*1.38F,0x852638);
        block(ex+r*.49F,ey,ez,r*.48F,r*1.03F,r,PLATE);
        block(ex+r*.36F,ey+r*.08F,ez-.76F*r,r*.67F,r*.71F,.74F*r,0x8f6b60);
        // Lift the wrist before the hooked tips fold down across the palm.
        for(int i=0;i<4;i++){
            float t=(i+.5F)/4;
            float x=ex+(bx-ex)*t,y=ey+(by-ey)*Math.min(1,t*1.67F),z=ez+(bz-ez)*t;
            float radius=r*(1.03F-.11F*i);
            block(x,y,z,radius,radius+(ey-by)*.34F,(bz-ez)/4+.23F*r,i==1?PLATE:HIDE);
            block(x+radius*.44F,y-.27F*radius,z,radius*.24F,.31F*r,(bz-ez)/4+.10F*r,i==2?0xc44039:0x7c2031);
        }
        block(bx,by,bz,r*1.18F,1.11F*r,r,0x492839);
        for(int i=-1;i<=1;i+=2){
            float len=r*(i==1?1.11F:.63F);
            float x=bx+i*r*.42F;
            block(x,by-.07F*r,bz+len*.58F,.54F*r,.75F*r,len*1.40F,i==1?EDGE:PLATE);
            block(x,by-.52F*r,bz+len*1.16F,.49F*r,.85F*r,len*.56F,0x87594d);
            block(x,by-.97F*r,bz+len*1.04F,.40F*r,.63F*r,len*.45F,0xceab86);
            block(x,by-1.23F*r,bz+len*.86F,.30F*r,.36F*r,len*.44F,0xebca9d);
        }
    }

    private void collar(float armor,float hunt,float colony){
        float y=h*(.06F-.33F*armor-.23F*colony+.22F*hunt);
        float span=w*(.98F+.36F*armor);
        block(0,y,1.03F*l,span,h*1.16F,l*.72F,HIDE);
        block(0,y+.12F*h,1.14F*l,span*1.04F,h*.83F,l*.38F,0x5a2333);
        for(int side=-1;side<=1;side+=2){
            block(side*.51F*span,y+.08F*h,1.05F*l,.21F*span,.95F*h,.29F*l,PLATE);
            block(side*.52F*span,y+.17F*h,1.20F*l,.17F*span,.63F*h,.15F*l,EDGE);
        }
    }
    private void carapace(float armor){
        for(int i=0;i<3;i++){
            float z=l*(.52F-i*.46F),y=h*(1.16F-i*.12F);
            float width=w*(1.03F-i*.106F),size=armor*h*(.99F-.16F*i);
            block(w*.19F,y,z,2*width,size,l*.61F,PLATE);
            block(w*.25F,y+size*.47F,z-l*.05F,1.72F*width,size*.25F,l*.46F,i==0?0x756070:EDGE);
            block(w*1.23F-width*i*.08F,y-size*.47F,z,width*.55F,size*1.19F,l*.53F,HIDE);
            block(w*1.24F-width*i*.08F,y+size*.10F,z,width*.51F,size*.23F,l*.46F,0x815544);
            float edge=w*1.48F-width*i*.08F;
            block(edge,y-size*.33F,z,width*.27F,size*.84F,l*.39F,PLATE);
            block(edge+width*.10F,y-size*.32F,z,width*.11F,size*.42F,l*.17F,0x9e2a39);
            block(w*.77F,y+size*.61F,z,width*.55F,size*.32F,l*.30F,PLATE);
            block(w*.75F,y+size*.80F,z-l*.04F,width*.36F,size*.15F,l*.23F,0x977464);
        }
    }

    private void block(float x,float y,float z,float dx,float dy,float dz,int tint){
        if(dx<=0||dy<=0||dz<=0)return;
        float base=extremity?0:w*.76F;
        x=side*(base+(x-base)*growth);
        float origin=extremity?0:h*.59F;
        y=origin+(y-origin)*growth;
        z*=growth;
        float u=unit*growth/32F;
        float X=(cx+x*unit)/16F,Y=(cy-(pitched?z:y)*unit)/16F,Z=(cz+(pitched?y:-z)*unit)/16F;
        float rx=dx*u,ry=(pitched?dz:dy)*u,rz=(pitched?dy:dz)*u;
        int rgba=alpha|tint;
        if(distant){
            float red=(rgba>>>16&255)/255F,green=(rgba>>>8&255)/255F,blue=(rgba&255)/255F;
            for(int f=0;f<6;f++){
                pose.normal().transform(NX[f],NY[f],NZ[f],normal);
                for(int v:FACES[f]){
                    pose.pose().transformPosition(X+((v&1)!=0?rx:-rx),Y+((v&2)!=0?ry:-ry),Z+((v&4)!=0?rz:-rz),point);
                    if(v==FACES[f][0]&&CrowdDetail.backFacing(normal.x,normal.y,normal.z,point.x,point.y,point.z))break;
                    out.vertex(point.x,point.y,point.z,red,green,blue,1F,.5F,.5F,overlay,light,normal.x,normal.y,normal.z);
                }
            }
            return;
        }
        for(int f=0;f<6;f++)for(int v:FACES[f]){
            float vx=X+((v&1)!=0?rx:-rx),vy=Y+((v&2)!=0?ry:-ry),vz=Z+((v&4)!=0?rz:-rz);
            out.vertex(pose.pose(),vx,vy,vz).color(rgba).uv(.5F,.5F).overlayCoords(overlay).uv2(light).normal(pose.normal(),NX[f],NY[f],NZ[f]).endVertex();
        }
    }
}
