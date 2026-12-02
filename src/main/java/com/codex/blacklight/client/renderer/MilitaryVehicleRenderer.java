package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.MilitaryVehicleModel;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Native authored ModelParts with the same positive-Y coordinate system as server mounts. */
public final class MilitaryVehicleRenderer extends EntityRenderer<MilitaryVehicle> {
    private final MilitaryVehicleModel base;
    private final java.util.Map<String,MilitaryVehicleModel> exteriors=new java.util.HashMap<>();
    private final com.codex.blacklight.client.vehicle.VehicleViewRendering interior;
    private final WeakHashMap<MilitaryVehicle,Travel> movement=new WeakHashMap<>();
    private record Travel(Vec3 position,double distance){}
    public MilitaryVehicleRenderer(EntityRendererProvider.Context context,String chassis) {
        super(context);base=new MilitaryVehicleModel(chassis);interior=new com.codex.blacklight.client.vehicle.VehicleViewRendering(base,chassis);shadowRadius=1.5F;
    }
    @Override public ResourceLocation getTextureLocation(MilitaryVehicle entity) {
        return ResourceLocation.fromNamespaceAndPath("blacklight","textures/entity/military_vehicles_"+entity.faction().id()+".png");
    }
    @Override public void render(MilitaryVehicle entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light) {
        Vec3 at=entity.getPosition(partial);var previous=movement.get(entity);double distance=previous==null?0:previous.distance;
        if(previous!=null) {
            double delta=at.subtract(previous.position).horizontalDistance();
            if(delta<2)distance+=delta;
        }
        distance%=Math.PI*100;movement.put(entity,new Travel(at,distance));
        var mc=net.minecraft.client.Minecraft.getInstance();
        boolean local=mc.player!=null&&mc.player.getVehicle()==entity&&mc.getCameraEntity()==mc.player&&mc.options.getCameraType().isFirstPerson();
        var model=base;
        if(!local&&entity.fieldEquipment().armed()){
            var equip=entity.fieldEquipment();
            if(equip==com.codex.blacklight.military.vehicle.FieldEquipment.RECON_HUMVEE&&entity.chassisId().equals("apc")){
                model=exteriors.computeIfAbsent("humvee",MilitaryVehicleModel::new);
            }else{
                boolean radar=equip==com.codex.blacklight.military.vehicle.FieldEquipment.AIR_DEFENCE;
                if(entity.chassisId().equals(radar?"apc":"tank")){
                    String shell=radar?(entity.emplacement()?"flak_post":"air_defence"):(entity.emplacement()?"field_gun":"howitzer");
                    model=exteriors.computeIfAbsent(shell,MilitaryVehicleModel::new);
                }
            }
        }
        if("truck".equals(entity.chassisId())){
            var roof=net.minecraft.core.BlockPos.containing(at.x,at.y+entity.getBbHeight(),at.z);
            light=VehicleExteriorLight.combine(light,net.minecraft.client.renderer.LevelRenderer.getLightColor(entity.level(),roof));
        }
        model.pose(entity.turretYaw(),entity.gunPitch(),distance);
        model.scan((entity.tickCount+partial)*2);
        model.feedback(entity.feedback(partial));
        model.deformation(entity.dents());
        float displayScale = com.codex.blacklight.military.vehicle.VehicleDisplayScale.militaryChassis(entity.chassisId());
        shadowRadius = 1.5F * displayScale;
        for(String id:entity.definition().weapons().keySet()){
            var weapon=com.codex.blacklight.military.vehicle.VehicleWeaponDefinition.require(id);
            Vec3 localMuzzle=model.anchorWorld(weapon.muzzle(),Vec3.ZERO,yaw).scale(displayScale);
            GunplayVisuals.vehicleMuzzle(entity,weapon.weapon(),at.add(localMuzzle));
        }
        stack.pushPose();
        try {
            stack.mulPose(Axis.YP.rotationDegrees(yaw));
            stack.scale(displayScale,displayScale,displayScale);
            String seat=local?entity.seatOf(mc.player.getUUID()):null;
            // VehicleOpticClipper inverts stack.last().pose() (which includes displayScale) back into unscaled model space,
            // so interior.render MUST receive unscaled VehicleCamera.view coordinates!
            var view=seat==null?null:com.codex.blacklight.client.vehicle.VehicleCamera.view(entity.definition(),seat,Vec3.ZERO,0,entity.turretYaw(),entity.gunPitch(),
                    mc.player.getViewYRot(partial)+yaw,mc.player.getViewXRot(partial),true,false);
            var buffer=buffers.getBuffer(RenderType.entityCutout(getTextureLocation(entity)));
            if(model==base)interior.render(stack,buffer,light,OverlayTexture.NO_OVERLAY,local,view);
            else model.render(stack,buffer,light,OverlayTexture.NO_OVERLAY);
            if(!local && !entity.fieldEquipment().armed()&&entity.fieldEquipment()!=com.codex.blacklight.military.vehicle.FieldEquipment.NONE){
                var shell=switch(entity.fieldEquipment()){
                    case KITCHEN->net.minecraft.world.level.block.Blocks.SMOKER;
                    case MEDICAL->net.minecraft.world.level.block.Blocks.WHITE_CONCRETE;
                    default->net.minecraft.world.level.block.Blocks.SMITHING_TABLE;
                };
                stack.pushPose();
                stack.translate(-.8,entity.definition().height()-.14,-1.65); stack.scale(1.6F,.8F,1.3F);
                mc.getBlockRenderer().renderSingleBlock(shell.defaultBlockState(),stack,buffers,light,OverlayTexture.NO_OVERLAY);
                if(entity.fieldEquipment()==com.codex.blacklight.military.vehicle.FieldEquipment.MEDICAL){
                    stack.translate(-.015,.4,.36);stack.scale(1.03F,.23F,.3F);
                    mc.getBlockRenderer().renderSingleBlock(net.minecraft.world.level.block.Blocks.CYAN_CONCRETE.defaultBlockState(),stack,buffers,light,OverlayTexture.NO_OVERLAY);
                }
                stack.popPose();
            }
        } finally {stack.popPose();}
        super.render(entity,yaw,partial,stack,buffers,light);
    }
}
