package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.MilitaryVehicleModel;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Native authored ModelParts with the same positive-Y coordinate system as server mounts. */
public final class MilitaryVehicleRenderer extends EntityRenderer<MilitaryVehicle> {
    private final MilitaryVehicleModel model;
    private final com.codex.blacklight.client.vehicle.VehicleViewRendering interior;
    public MilitaryVehicleRenderer(EntityRendererProvider.Context context,String chassis) {
        super(context);model=new MilitaryVehicleModel(chassis);interior=new com.codex.blacklight.client.vehicle.VehicleViewRendering(model,chassis);shadowRadius=1.5F;
    }
    @Override public ResourceLocation getTextureLocation(MilitaryVehicle entity) {
        return ResourceLocation.fromNamespaceAndPath("blacklight","textures/entity/military_vehicles_"+entity.faction().id()+".png");
    }
    @Override public void render(MilitaryVehicle entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light) {
        Vec3 at=entity.getPosition(partial);
        var mc=net.minecraft.client.Minecraft.getInstance();
        double distance=at.distanceToSqr(mc.gameRenderer.getMainCamera().getPosition());
        var contact=distance<=64*64?com.codex.blacklight.client.vehicle.VehicleRoad.sample(entity,model.runningGear(),partial,at.y):null;
        double[] slope=contact==null?sampleTerrainSlope(entity,at,yaw):null;
        var drive=VehicleDrivingAnimation.update(entity,at,yaw,partial,slope==null?0:slope[0],slope==null?0:slope[1],contact);
        if("truck".equals(entity.chassisId())){
            var roof=BlockPos.containing(at.x,at.y+entity.getBbHeight(),at.z);
            light=VehicleExteriorLight.combine(light,net.minecraft.client.renderer.LevelRenderer.getLightColor(entity.level(),roof));
        }
        model.pose(drive.turretYawDeg(),drive.gunPitchDeg(),drive.leftTravel(),drive.rightTravel(),drive.steerRad(),drive.roadJitterPhase(),drive.roadJitterAmp(),contact);
        var body=VehicleDrivingAnimation.combine(entity.feedback(partial),drive);
        model.feedback(body);
        model.deformation(entity.dents());
        Vec3 renderAt=at.add(0,drive.visualYOffset(),0);
        for(String id:entity.definition().weapons().keySet()){
            var weapon=com.codex.blacklight.military.vehicle.VehicleWeaponDefinition.require(id);
            GunplayVisuals.vehicleMuzzle(entity,weapon.weapon(),model.anchorWorld(weapon.muzzle(),renderAt,yaw,drive.terrainPitchDeg(),drive.terrainRollDeg()));
        }
        stack.pushPose();
        try {
            stack.translate(0,drive.visualYOffset(),0);
            stack.mulPose(Axis.YP.rotationDegrees(yaw));
            stack.mulPose(Axis.XP.rotationDegrees((float)drive.terrainPitchDeg()));
            stack.mulPose(Axis.ZP.rotationDegrees((float)drive.terrainRollDeg()));
            boolean local=mc.player!=null&&mc.player.getVehicle()==entity&&!entity.onGrip(mc.player.getUUID())&&mc.getCameraEntity()==mc.player&&mc.options.getCameraType().isFirstPerson();
            if(!local){
                CityImpactVisuals.rock(stack,at,yaw,partial);
                var boarding=entity.boarding();
                if(boarding!=null){
                    float t=boarding.time(entity.level().getGameTime(),partial);
                    model.boarding(boarding,t);
                    if(distance<32*32)HatchSparks.render(stack,buffers,light,body,boarding,t);
                }
                else model.access(entity.accessMotion(),entity.tickCount,partial);
            }
            model.distanceDetail(distance);
            String seat=local?entity.seatOf(mc.player.getUUID()):null;
            var view=seat==null?null:com.codex.blacklight.client.vehicle.VehicleCamera.view(entity.definition(),seat,Vec3.ZERO,0,(float)drive.turretYawDeg(),(float)drive.gunPitchDeg(),
                    mc.player.getViewYRot(partial)+yaw,mc.player.getViewXRot(partial),true,false);
            if(view!=null&&com.codex.blacklight.client.vehicle.VehicleCamera.armed(entity,mc.player))
                view=com.codex.blacklight.client.vehicle.VehicleCamera.sight(entity.definition(),seat,Vec3.ZERO,0,(float)drive.turretYawDeg(),(float)drive.gunPitchDeg(),
                        mc.player.getViewYRot(partial)+yaw,mc.player.getViewXRot(partial),true);
            interior.render(stack,local?buffers.getBuffer(RenderType.entityCutout(getTextureLocation(entity))):BattleFrames.solid(buffers,RenderType.entityCutout(getTextureLocation(entity))),light,OverlayTexture.NO_OVERLAY,local,view);
        } finally {stack.popPose();}
        super.render(entity,yaw,partial,stack,buffers,light);
    }
    private static double[] sampleTerrainSlope(MilitaryVehicle entity,Vec3 at,float yawDeg){
        var level=entity.level();
        if(level==null)return new double[]{0,0};
        double halfL=Math.max(1.0,entity.definition().length()*.38),halfW=Math.max(.8,entity.definition().width()*.42);
        double rad=Math.toRadians(yawDeg),c=Math.cos(rad),s=Math.sin(rad);
        double fY=surfaceHeight(level,at.x+halfL*s,at.y,at.z+halfL*c);
        double rY=surfaceHeight(level,at.x-halfL*s,at.y,at.z-halfL*c);
        double lY=surfaceHeight(level,at.x-halfW*c,at.y,at.z+halfW*s);
        double rrY=surfaceHeight(level,at.x+halfW*c,at.y,at.z-halfW*s);
        double slopePitch=Double.isFinite(fY)&&Double.isFinite(rY)&&Math.abs(fY-rY)<=1.2
                ?Mth.clamp(-Math.toDegrees(Math.atan2(fY-rY,2*halfL)),-14,14):0;
        double slopeRoll=Double.isFinite(lY)&&Double.isFinite(rrY)&&Math.abs(rrY-lY)<=1.0
                ?Mth.clamp(Math.toDegrees(Math.atan2(rrY-lY,2*halfW)),-7,7):0;
        return new double[]{slopePitch,slopeRoll};
    }
    private static double surfaceHeight(Level level,double x,double refY,double z){
        int bx=Mth.floor(x),bz=Mth.floor(z),baseY=Mth.floor(refY);
        var pos=new BlockPos.MutableBlockPos(bx,baseY,bz);
        if(!level.hasChunkAt(pos))return Double.NaN;
        for(int y=baseY+1;y>=baseY-2;y--){
            pos.setY(y);
            var shape=level.getBlockState(pos).getCollisionShape(level,pos);
            if(!shape.isEmpty())return y+shape.max(Direction.Axis.Y);
        }
        return Double.NaN;
    }
}
