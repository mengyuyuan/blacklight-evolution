package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.client.PresentationSettings;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.DustParticleOptions;
import org.joml.Vector3f;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Local ground reactions. The caller budgets vehicles once per client tick. */
final class VehicleSurfaceEffects {
    private static final DustParticleOptions STONE=new DustParticleOptions(new Vector3f(.58f,.59f,.60f),.78f);
    private static final DustParticleOptions LOAM=new DustParticleOptions(new Vector3f(.66f,.49f,.32f),1.06f);
    private static final DustParticleOptions SAND=new DustParticleOptions(new Vector3f(.91f,.79f,.55f),1.14f);
    private static final DustParticleOptions SNOW=new DustParticleOptions(new Vector3f(.89f,.95f,1f),1.03f);
    private VehicleSurfaceEffects(){}
    private record Surface(BlockState block,double y,boolean water){
        DustParticleOptions powder(){
            if(block.is(BlockTags.SNOW))return SNOW;
            if(block.is(BlockTags.SAND))return SAND;
            return block.is(BlockTags.DIRT)||block.getSoundType()==SoundType.GRASS?LOAM:STONE;
        }
        boolean soft(){
            if(water)return true;
            var type=block.getSoundType();
            return block.is(BlockTags.DIRT)||block.is(BlockTags.SAND)||block.is(BlockTags.SNOW)
                    ||type==SoundType.GRASS||type==SoundType.GRAVEL||type==SoundType.SAND;
        }
    }
    private static Surface surface(ClientLevel level,Vec3 at,int depth){
        var pos=new BlockPos.MutableBlockPos();
        int from=Mth.floor(at.y+.21);
        pos.set(Mth.floor(at.x),from,Mth.floor(at.z));
        if(!level.hasChunkAt(pos))return null;
        for(int y=from;y>=from-depth;y--){
            pos.setY(y);
            var block=level.getBlockState(pos);
            if(block.isAir())continue;
            var shape=block.getCollisionShape(level,pos);
            if(shape.isEmpty()){
                var fluid=block.getFluidState();
                if(fluid.is(FluidTags.WATER))return new Surface(block,y+fluid.getHeight(level,pos),true);
                continue;
            }
            double top=y+shape.max(Direction.Axis.Y);
            if(top<=at.y+.23)return new Surface(block,top,false);
            return null;
        }
        return null;
    }

    static boolean tyres(ClientLevel level,MilitaryVehicle v,int age,float yaw){
        if(!VehicleRoad.recent(v))return false;
        double brake=VehicleDrivingAnimation.braking(v);
        double drop=VehicleDrivingAnimation.consumeDropBurst(v);
        VehicleLoadAudio.ground(level,v,brake,drop);
        boolean impact=drop>.34;
        boolean skidding=brake>.29;
        double max=v.definition().maxSpeed();
        boolean sound=impact&&!v.isSilent(), emitted=false;
        for(int i=0;i<2;i++){
            double speed=VehicleDrivingAnimation.sideSpeed(v,i==1);
            double intensity=Math.min(1,Math.abs(speed)/Math.max(.05,max));
            if(!impact&&!skidding&&(intensity<.135||(intensity<.52&&((age+i)&1)!=0)))continue;
            boolean front=skidding?speed>=0:speed<0;
            var p=VehicleRoad.footprint(v,i==1,front);
            if(p==null)continue;
            var hit=surface(level,p,2);
            if(hit==null||p.y-hit.y>.42)continue;
            boolean soft=hit.soft();
            if(!soft&&!impact&&!skidding&&(age+2*i)%4!=0)continue;
            double y=hit.y+.042;
            double force=.035+.085*intensity+.095*brake+.14*drop;
            // The slipping tyre carries debris forwards under a locked brake.
            double z=Math.copySign(force,speed)*(skidding?1:-1);
            var kick=new Vec3((i==0?-1:1)*(.027+.072*drop+.031*brake),0,z).yRot(yaw);
            int count=impact?4:skidding?2:1;
            for(int n=0;n<count;n++){
                double up=.033+.045*intensity+.064*drop+.025*n;
                if(hit.water)level.addParticle(ParticleTypes.SPLASH,p.x,y,p.z,kick.x,up,kick.z);
                else level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK,hit.block),
                        p.x,y,p.z,kick.x,up,kick.z);
            }
            if(!hit.water&&(soft||skidding||impact)&&(impact||((age+i)&1)==0))
                level.addParticle(hit.powder(),p.x,y+.04,p.z,kick.x,.034+drop*.038,kick.z);
            if(skidding&&!soft&&!hit.water&&brake>.55&&((age+i)&1)==0)
                level.addParticle(ParticleTypes.SMOKE,p.x,y,p.z,kick.x*.29,.016,kick.z*.29);
            if(sound&&!hit.water){
                level.playLocalSound(v.getX(),y,v.getZ(),hit.block.getSoundType().getFallSound(),
                        SoundSource.HOSTILE,(float)(.13+.24*drop)*PresentationSettings.audio(),
                        "truck".equals(v.chassisId())?.81f:.64f,false);
                sound=false;
            }
            emitted=true;
        }
        return emitted;
    }

    /** Sample two opposite points of a moving rotor wash, never scan an
     * entire disc. The wake decays with height and the square of rotor RPM. */
    static boolean downwash(ClientLevel level,BlackwatchHelicopter craft){
        double rpm=craft.rotor();
        if(rpm<.46||craft.health()<=0)return false;
        int age=craft.tickCount+craft.getId();
        double azimuth=age*2.39996323;
        double radius=1.85+1.72*rpm+.54*Math.cos(age*1.47);
        double dx=Math.cos(azimuth),dz=Math.sin(azimuth);
        for(int s=-1;s<=1;s+=2){
            var p=craft.position().add(dx*s*radius,.14,dz*s*radius);
            var hit=surface(level,p,6);
            if(hit==null)continue;
            double pressure=wash(rpm,p.y-hit.y);
            if(pressure<.105)continue;
            boolean loose=hit.soft();
            if(!loose&&((age+(s>0?1:0))&1)==0)continue;
            double y=hit.y+.045;
            double outward=pressure*(loose?.22:.145);
            double vx=(dx-.18*dz)*s*outward,vz=(dz+.18*dx)*s*outward;
            net.minecraft.core.particles.ParticleOptions spray=hit.water?ParticleTypes.SPLASH:hit.powder();
            level.addParticle(spray,p.x,y,p.z,vx,.016+.028*pressure,vz);
            if(!hit.water&&pressure>.65&&s==1&&((age&3)==1))
                level.addParticle(ParticleTypes.CLOUD,p.x,y,p.z,vx*.48,.003,vz*.48);
            if(loose&&pressure>.4&&!hit.water)
                level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK,hit.block),p.x,y,p.z,
                        vx*.7,.043+pressure*.024,vz*.7);
        }
        return true;
    }

    static double wash(double rpm,double height){
        double r=Mth.clamp(rpm,0,1);
        return r*r*Mth.clamp(1-height/5.8,0,1);
    }
}
