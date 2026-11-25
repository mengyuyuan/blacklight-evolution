package com.codex.blacklight.client.model;

import com.codex.blacklight.entity.HiveVariant;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.util.Mth;

public final class HiveVariantModel<T extends HiveVariant> extends HierarchicalModel<T> {
    public enum Shape { SPINE, RECLAIMER, LURKER, RELAY, ARBITER, SEER }
    private enum Surface {
        HIDE(0, 0), PLATE(0, 42), MUSCLE(68, 72), BONE(0, 91), CHEST(68, 40);
        final int u, v;
        Surface(int u, int v) { this.u = u; this.v = v; }
    }

    private final Shape shape;
    private final ModelPart root, trunk, head;
    private final ModelPart[] legs = new ModelPart[4];

    public HiveVariantModel(Shape shape) {
        this.shape = shape;
        root = sculpt(shape).bakeRoot();
        trunk = root.getChild("trunk");
        head = trunk.getChild("head");
        for (int i = 0; i < legs.length; i++) legs[i] = trunk.getChild("leg" + i);
    }

    private static PartDefinition part(PartDefinition parent, String name, float x, float y, float z,
                                       float w, float h, float d, Surface material, PartPose pose) {
        return parent.addOrReplaceChild(name, CubeListBuilder.create().texOffs(material.u, material.v)
                .addBox(x, y, z, w, h, d), pose);
    }

    private static LayerDefinition sculpt(Shape shape) {
        var mesh = new MeshDefinition();
        boolean low = shape == Shape.LURKER || shape==Shape.SEER, upright = shape == Shape.RELAY || shape==Shape.ARBITER, carrier = shape == Shape.RECLAIMER;
        float w = low ? 13 : upright ? 9 : 12;
        float h = low ? 4 : upright ? 15 : carrier ? 12 : 10;
        float d = low ? 16 : upright ? 6 : 13;
        float floor = low ? 3 : upright ? 15 : carrier ? 12 : 9;
        var trunk = part(mesh.getRoot(), "trunk", -w/2, -h, -d/2, w, h, d, Surface.HIDE, PartPose.offset(0, 24-floor, 0));
        var head = part(trunk, "head", -3, -4, -6, 6, 5, 7, Surface.PLATE,
                PartPose.offset(carrier ? -2 : 0, upright ? -h-1 : -h/2, -d/2));
        part(head, "jaw", -2.6F, .7F, -5.8F, 5.2F, 2, 4, Surface.MUSCLE, PartPose.ZERO);
        for (int side : new int[]{-1,1}) {
            part(head, "fang" + side, -.6F, 0, -1, 1.2F, 3, 1.5F, Surface.BONE, PartPose.offset(side*2.2F, 0, -4.5F));
        }
        for (int i = 0; i < 4; i++) {
            int side = i % 2 == 0 ? -1 : 1;
            boolean front = i < 2;
            float length = upright && front ? 15 : floor + (front && carrier ? 5 : 1);
            float thickness = shape == Shape.SPINE && i == 0 ? 6 : low ? 2 : 3.5F;
            float shoulder = upright && front ? -h + 2 : front && carrier ? -5 : -1;
            var upper = part(trunk, "leg" + i, -thickness/2, 0, -thickness/2, thickness, length*.55F, thickness,
                    Surface.PLATE, PartPose.offsetAndRotation(side*(w/2-.5F), shoulder, front ? -d/3 : d/3,
                            front ? -.18F : .26F, 0, low ? -side*1.03F : -side*.15F));
            var lower = part(upper, "shin", -thickness*.35F, 0, -thickness*.36F, thickness*.74F, length*.52F,
                    thickness*.75F, Surface.MUSCLE, PartPose.offsetAndRotation(0, length*.50F, 0, front ? .30F : -.46F, 0, 0));
            part(lower, "claw", -thickness*.35F, -.5F, -3, thickness*.7F, 1.6F, 4, Surface.BONE,
                    PartPose.offset(0, length*.49F, 0));
        }
        switch (shape) {
            case ARBITER -> {
                for(int side:new int[]{-1,1}){
                    var fan=part(trunk,"crown"+side,-1.5F,-8,-2,3,9,4,Surface.BONE,
                            PartPose.offsetAndRotation(side*5,-h+1,2,.14F,0,side*.38F));
                    for(int i=0;i<3;i++)part(fan,"blade"+i,-1,-7-i,0,2,8+i,2,Surface.CHEST,
                            PartPose.offsetAndRotation(side*i*1.7F,-4,i*1.8F,.22F*i,0,side*.23F*i));
                }
                part(trunk,"sternum",-2,-5,-2,4,11,3,Surface.CHEST,PartPose.offset(0,-9,-3));
            }
            case SEER -> {
                for(int side:new int[]{-1,1}){
                    var antenna=part(head,"sensor"+side,-.8F,-9,-.8F,1.6F,10,1.6F,Surface.BONE,
                            PartPose.offsetAndRotation(side*2,-2,-2,-.55F,0,side*.4F));
                    part(antenna,"bud",-1.5F,-11,-1.5F,3,3,3,Surface.CHEST,PartPose.ZERO);
                }
                part(trunk,"keel",-2,-3,-5,4,3,12,Surface.PLATE,PartPose.offset(0,-h,0));
            }
            case SPINE -> {
                for (int i = 0; i < 3; i++) {
                    var spine = part(trunk, "spine" + i, -1.7F, -7+i*.5F, -1.5F, 3.4F, 8-i*.5F, 3,
                            Surface.PLATE, PartPose.offsetAndRotation(0, -h, 4-i*4, -.85F, 0, 0));
                    part(spine, "tip", -.8F, -11+i*.5F, -.8F, 1.6F, 5, 1.6F, Surface.BONE, PartPose.ZERO);
                }
            }
            case RECLAIMER -> {
                part(trunk, "mantle", -2, -5, -4, 8, 7, 10, Surface.PLATE, PartPose.offset(2, -h+1, 0));
                for (int s : new int[]{-1,1}) {
                    var arm = part(trunk, "sling" + s, -1.4F, 0, -1.5F, 2.8F, 11, 3, Surface.MUSCLE,
                            PartPose.offsetAndRotation(s*6, -6, 4, -.42F, 0, -s*.2F));
                    part(arm, "palm", -2.5F, 0, -5, 5, 2.2F, 7, Surface.BONE, PartPose.offset(0, 10, 0));
                }
            }
            case LURKER -> {
                for (int i=0; i<3; i++) part(trunk,"scute"+i,-6+i,-1.5F,-2,12-i*2,2,5,Surface.PLATE,
                        PartPose.offsetAndRotation(0,-h+.3F,-4+i*4,-.18F,0,0));
                part(trunk,"tail",-1.3F,-1,-1,2.6F,2,8,Surface.BONE,PartPose.offset(0,-1,d/2));
            }
            case RELAY -> {
                part(trunk, "heart", -3, -4, -2, 6, 8, 3, Surface.CHEST, PartPose.offset(0, -10, -3));
                for (int s : new int[]{-1,1}) {
                    var ribs = trunk.addOrReplaceChild("ribs"+s, CubeListBuilder.create(), PartPose.offset(s*4.3F, -13, -1.5F));
                    for (int i=0; i<4; i++)
                        part(ribs,"rib"+i,s<0?0:-4,0,-3.2F,4,1.3F,4,Surface.BONE,
                                PartPose.offsetAndRotation(0,i*2,0,0,0,-s*.18F));
                }
            }
        }
        return LayerDefinition.create(mesh,128,128);
    }

    @Override public ModelPart root() { return root; }

    @Override public void setupAnim(T entity, float swing, float amount, float age, float yaw, float pitch) {
        root.getAllParts().forEach(ModelPart::resetPose);
        int action = entity.action();
        float phase = Mth.clamp(entity.actionAge(age - entity.tickCount) / 4F,0,1);
        float breathe = Mth.sin(age*.12F);
        head.yRot = Mth.clamp(yaw*.012F,-.55F,.55F);
        head.xRot = Mth.clamp(pitch*.012F,-.45F,.45F);
        trunk.y += breathe*.15F;
        for (int i=0; i<4; i++) legs[i].xRot += Mth.cos(swing*.67F+(i==0||i==3?0:Mth.PI))*amount*.75F;
        switch(shape) {
            case ARBITER -> {
                float spread=action==1?.3F*phase:action==2?-.22F:0;
                for(int side:new int[]{-1,1})trunk.getChild("crown"+side).zRot+=side*(spread+breathe*.05F);
            }
            case SEER -> {
                for(int side:new int[]{-1,1})head.getChild("sensor"+side).yRot=side*(.25F+breathe*.16F+(action==1?.35F:0));
                if(action==2)trunk.y+=1.5F;
            }
            case SPINE -> {
                for(int i=0;i<3;i++) {
                    float raised = action>i+1 && action<4 ? 1 : action==i+1 ? phase : 0;
                    trunk.getChild("spine"+i).xRot += raised*1.24F;
                }
                if(action!=0) {
                    legs[0].xRot -= .34F;
                    trunk.zRot = -.13F;
                    trunk.xRot = action==4 ? -.27F*(1-phase) : .13F;
                }
            }
            case RECLAIMER -> {
                if(action==2) trunk.yRot = Mth.PI;
                float lift = switch(action) {case 1 -> phase; case 2 -> 1; case 3 -> 1-phase; default -> 0;};
                for(int s : new int[]{-1,1}) {
                    var arm=trunk.getChild("sling"+s);
                    arm.xRot -= lift*.85F;
                    arm.zRot += s*lift*.27F;
                }
                if(action==1||action==3) trunk.y += Mth.sin(phase*Mth.PI)*2;
            }
            case LURKER -> {
                // Roll about the centre of the flat body while leaving its collision feet at the same height.
                if (action==2||action==3||action==5) {
                    float roll=action==5?(1-phase):1;
                    trunk.zRot=roll*Mth.PI;
                    trunk.y-=4*roll;
                }
                if(action==1) trunk.xRot=-.85F;
                if(action==3) { legs[0].zRot+=.8F*phase; legs[1].zRot-=.8F*phase; }
                if(action==4) {trunk.xRot=-.24F; legs[2].xRot+=1.1F; legs[3].xRot+=1.1F;}
            }
            case RELAY -> {
                float open = switch(action) {case 1 -> phase*.55F; case 2 -> .7F+.2F*breathe; case 3 -> (1-phase)*.6F; default -> .05F;};
                for(int s:new int[]{-1,1}) trunk.getChild("ribs"+s).yRot=s*open*1.45F;
                head.xRot -= open*.36F;
            }
        }
    }
}
