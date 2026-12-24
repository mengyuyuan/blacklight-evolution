package com.codex.blacklight.client.renderer;

import com.codex.blacklight.firearms.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.phys.Vec3;

/** Projectile silhouette and fins follow actual motion; rockets and cannon shells are distinct. */
public final class OrdnanceRenderer<T extends ThrowableItemProjectile> extends EntityRenderer<T> {
    public OrdnanceRenderer(EntityRendererProvider.Context context){super(context);shadowRadius=.08F;}
    @Override public ResourceLocation getTextureLocation(T entity){return ConsumedMobVisuals.WHITE;}
    @Override public void render(T entity,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light){
        boolean hellfire=entity instanceof VehicleOrdnanceProjectile p&&p.hellfire();
        boolean rapid=entity instanceof VehicleOrdnanceProjectile p&&p.rapidRocket();
        var velocity=hellfire||rapid?((VehicleOrdnanceProjectile)entity).flightHeading():entity.getDeltaMovement();if(velocity.lengthSqr()<1e-8)velocity=new Vec3(0,0,1);
        boolean vehicle=entity instanceof VehicleOrdnanceProjectile;
        String id=vehicle?((VehicleOrdnanceProjectile)entity).weaponId():"";
        boolean rocket=vehicle?hellfire||rapid||id.equals("vehicle_rocket"):entity instanceof OrdnanceProjectile p&&(p.definition().kind()==WeaponDefinition.Kind.ROCKET||p.definition().kind()==WeaponDefinition.Kind.MISSILE);
        boolean infection=entity instanceof OrdnanceProjectile p&&p.definition().kind()==WeaponDefinition.Kind.INFECTION;
        boolean thermal=entity instanceof OrdnanceProjectile p&&p.definition().kind()==WeaponDefinition.Kind.THERMOBARIC;
        boolean guided=entity instanceof OrdnanceProjectile p&&p.definition().kind()==WeaponDefinition.Kind.MISSILE;
        boolean penetrator=id.equals("tank_ap");
        boolean tracer=penetrator||id.equals("tank_he")||id.equals("autocannon");
        int jacket=thermal?0xff53413a:infection?0xff482334:penetrator?0xff45494a:guided?0xff7c8883:0xff626e54;
        int band=thermal?0xffff8328:guided?0xffcddbea:infection?0xffc22c46:penetrator?0xffe7edf3:0xffd4aa5a;
        double length=thermal?.95:guided?1.12:penetrator?.8:hellfire?com.codex.blacklight.military.aircraft.HelicopterHellfireRack.MISSILE_LENGTH:rapid?com.codex.blacklight.military.aircraft.HelicopterRapidFlight.LENGTH:rocket?.75:vehicle?.48:.28,radius=thermal?.141:penetrator?.044:hellfire?.055:rapid?.034602:rocket?.095:vehicle?.055:.095;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotation((float)Math.atan2(velocity.x,velocity.z)));
        pose.mulPose(Axis.XP.rotation((float)-Math.atan2(velocity.y,velocity.horizontalDistance())));
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(getTextureLocation(entity)));
        GunplayGeometry.rod(pose,out,new Vec3(0,0,-length*.5),new Vec3(0,0,length*.25),radius,radius,jacket,light);
        GunplayGeometry.rod(pose,out,new Vec3(0,0,length*.25),new Vec3(0,0,length*.5),radius,0,vehicle?0xffc6aa69:0xff333840,light);
        GunplayGeometry.rod(pose,out,new Vec3(0,0,-length*.4),new Vec3(0,0,-length*.3),radius*1.08,radius*1.08,band,thermal||infection?LightTexture.FULL_BRIGHT:light);
        if(thermal||infection||guided)GunplayGeometry.rod(pose,out,new Vec3(0,0,length*.09),new Vec3(0,0,length*.17),
                radius*1.04,radius*1.04,band,LightTexture.FULL_BRIGHT);
        GunplayGeometry.box(pose,out,new Vec3(0,0,-length*.5),radius*1.4,radius*1.4,.03,0xff303239,light);
        if(tracer&&!entity.isInWater()&&com.codex.blacklight.config.GunplayClientConfig.TRACERS.get()){
            double z=-length*.51;
            double span=AutomaticTracer.shellSpan(id,velocity.length(),entity.tickCount-1+partial,-z);
            if(span>.04){
                double distance=net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera()
                        .getPosition().distanceTo(entity.position());
                double r=(id.equals("autocannon")?.052:.084)+Math.min(.29,distance*.0019);
                int flare=penetrator?0xff9ddbff:id.equals("tank_he")?0xffff721c:0xffffa42b;
                GunplayGeometry.rod(pose,out,new Vec3(0,0,z-span),new Vec3(0,0,z-span*.21),
                        r*.06,r*.76,flare,LightTexture.FULL_BRIGHT);
                GunplayGeometry.rod(pose,out,new Vec3(0,0,z-span*.21),new Vec3(0,0,z),
                        r*.76,r,penetrator?0xffe6f9ff:0xffffd073,LightTexture.FULL_BRIGHT);
                GunplayGeometry.rod(pose,out,new Vec3(0,0,z-span*.39),new Vec3(0,0,z+.01),
                        r*.10,r*1.05,0xfffff7db,LightTexture.FULL_BRIGHT);
            }
        }
        if(rocket||thermal){
            GunplayGeometry.box(pose,out,new Vec3(0,0,-length*.35),hellfire?.2177034:rapid?.069204:.32,.025,.20,0xff3d4246,light);
            GunplayGeometry.box(pose,out,new Vec3(0,0,-length*.35),.025,hellfire?.282635:rapid?.069204:.32,.20,0xff3d4246,light);
            if(!entity.isInWater()&&(!hellfire||((VehicleOrdnanceProjectile)entity).flightAge()>=10)){
                double z=-length*.52;
                double jet=(thermal?1.16:guided?.94:.75)*(.9+.13*Math.sin((partial+entity.tickCount)*5.2));
                GunplayGeometry.rod(pose,out,new Vec3(0,0,z-jet),new Vec3(0,0,z),
                        0,radius*(thermal?1.23:.99),guided?0xffa8c8f4:thermal?0xffff6922:0xffffb748,LightTexture.FULL_BRIGHT);
                GunplayGeometry.rod(pose,out,new Vec3(0,0,z-jet*.61),new Vec3(0,0,z),
                        .014,radius*1.26,0xffffebac,LightTexture.FULL_BRIGHT);
            }
        }
        pose.popPose();super.render(entity,yaw,partial,pose,buffers,light);
    }
}
