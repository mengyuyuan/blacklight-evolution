package com.codex.blacklight.firearms;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Vector3f;

/** Actual PlayerModel FK, including the standard/slim shoulder joint height. */
public final class FirearmHandTransforms {
    private FirearmHandTransforms(){}
    public static void feedback(PoseStack pose,FirearmViewState.Frame frame,boolean left){
        feedback(pose,frame,left,WeaponCatalog.RIFLE);
    }
    public static void feedback(PoseStack pose,FirearmViewState.Frame frame,boolean left,WeaponDefinition gun){
        int sign=left?-1:1;
        // The same transform drives barrel and wrists. Compact automatic weapons recover on-axis,
        // heavier launchers drive the shoulder back before the muzzle lifts.
        float travel=switch(gun.kind()){
            case BULLET -> gun==WeaponCatalog.CARBINE?.58F:gun==WeaponCatalog.MACHINE_GUN?.89F:.76F;
            case GRENADE -> .93F;
            case THERMOBARIC -> 1.28F;
            case INFECTION -> .71F;
            default -> 1.11F;
        };
        float recoil=frame.recoil()*travel;
        pose.translate(0,-frame.reload()*.085+recoil*.011,recoil*.086);
        pose.mulPose(Axis.XP.rotationDegrees(recoil*(gun==WeaponCatalog.MACHINE_GUN?2.8F:3.9F)+frame.reload()*10));
        pose.mulPose(Axis.ZP.rotationDegrees(sign*(frame.reload()*-13+recoil*.67F)));
    }
    public static Vector3f wrist(ModelPart arm,boolean left,boolean slim){
        var bind=new PoseStack();arm.translateAndRotate(bind);
        return bind.last().pose().transformPosition(new Vector3f((left?1:-1)*(slim?.5F:1F)/16,10/16F,0));
    }
    public static void apply(PoseStack pose,FirearmHandPose.Hand hand,ModelPart arm,boolean slim){
        pose.translate(hand.x(),hand.y(),hand.z());pose.mulPose(Axis.ZP.rotation((float)hand.roll()));
        pose.mulPose(Axis.YP.rotation((float)hand.yaw()));pose.mulPose(Axis.XP.rotation((float)hand.pitch()));
        var wrist=wrist(arm,hand.left(),slim);pose.translate(-wrist.x,-wrist.y,-wrist.z);
    }
}
