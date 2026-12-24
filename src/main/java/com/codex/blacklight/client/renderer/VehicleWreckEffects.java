package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.VehicleWreck;
import com.codex.blacklight.client.vehicle.VehicleBreakup;
import com.codex.blacklight.client.vehicle.VehicleWreckPhysics;
import com.codex.blacklight.military.vehicle.VehicleDestruction;
import com.codex.blacklight.military.vehicle.VehicleDestruction.Chassis;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Vents remain attached to the moving chassis. Sparks and impact audio are emitted
 * at the actual collision point, independent of the render frame rate. */
final class VehicleWreckEffects {
    private record Vent(Vec3 center,float size,int start) {}
    private record Spark(Vec3 start,Vec3 motion,int tick,int life) {
        Vec3 at(double u){return start.add(motion.scale(u)).add(0,-.021*u*u,0);}
    }
    private final VehicleWreck wreck;
    private final Chassis type;
    private final Random random;
    private final List<Spark> sparks=new ArrayList<>(36);
    private final List<Vent> vents;
    private final int s,burst;
    private int contactSound=-5;
    private final long signature;
    private Vec3 ignition,plume,foot,rearPort,rearJet;
    // Follow the last rendered hull, including a third-person camera inside
    // the wreck. Free sparks, detached smoke and spatial audio keep running.
    private boolean ventsVisible=true;
    private boolean sounded;

    private void cue(ClientLevel level,Vec3 at,boolean water){
        if(sounded)return;
        sounded=true;
        float mix=com.codex.blacklight.client.PresentationSettings.audio();
        float gain=switch(type){
            case TANK,HELICOPTER -> 2.16f;
            case APC -> 1.84f;
            case TRUCK -> 1.64f;
            case UAV -> 1.19f;
        };
        if(mix>0)level.playLocalSound(at.x,at.y,at.z,
                com.codex.blacklight.military.vehicle.VehicleSounds.event(water?"wreck_water":"wreck_"+type.id),
                SoundSource.HOSTILE,mix*gain,water?.82f:.95f+.01f*(signature&7),false);
    }
    private static final Vec3 UP=new Vec3(0,1,0);

    VehicleWreckEffects(VehicleWreck wreck,long seed){
        this.wreck=wreck;
        this.type=wreck.breakup().type();
        this.random=new Random(seed);
        signature=seed;
        s=wreck.breakup().side();
        burst=wreck.breakup().burst();
        vents=switch(type){
            case TANK -> List.of(new Vent(new Vec3(0,1.87,0),1.28f,burst+2),
                    new Vent(new Vec3(-.51*s,1.85,-2.65),.65f,0));
            case APC -> List.of(new Vent(new Vec3(1.57*s,1.53,-1.61),.68f,4),
                    new Vent(new Vec3(-.07,1.37,-3.31),1.08f,7),new Vent(new Vec3(1.22*s,1.98,.81),.34f,1));
            case TRUCK -> List.of(new Vent(new Vec3(.28*s,1.83,3.22),1.07f,2),
                    new Vent(new Vec3(1.19*s,1.13,.45),.77f,6));
            case HELICOPTER -> List.of(new Vent(new Vec3(.59*s,3.08,.32),1.12f,0),
                    new Vent(new Vec3(-.52*s,2.08,-2.56),.9f,2));
            case UAV -> List.of(new Vent(new Vec3(.53*s,.396,-.56),.245f,4));
        };
    }

    private void spray(Vec3 from,Vec3 axis,int tick,int count,double power){
        for(int i=0;i<count&&sparks.size()<36;i++){
            var dir=new Vec3(random.nextDouble()-.5,random.nextDouble()-.36,random.nextDouble()-.5)
                    .scale(1.27).add(axis.scale(.43+random.nextDouble()*.58)).normalize();
            var velocity=dir.scale(power*(.42+.58*random.nextDouble())).add(0,.075,0);
            sparks.add(new Spark(from,velocity,tick,4+random.nextInt(9)));
        }
    }
    void tick(ClientLevel level,int age,boolean wet,VehicleWreckPhysics.Strike strike){
        if(wet)sparks.clear();
        else sparks.removeIf(spark->age-spark.tick>=spark.life||spark.at(age-spark.tick).y<spark.start.y-2.1);
        var hull=wreck.hull();
        if(age==0){
            if(wet)cue(level,hull.position(),true);
            var hit=type==Chassis.UAV?new Vec3(0,.89,0):
                    new Vec3(s*(type==Chassis.TRUCK?1.13:type==Chassis.HELICOPTER?1.4:1.65),1.34,
                            2.56*wreck.breakup().hit().lengthHit());
            var at=hull.point(hit);
            if(!wet)spray(at,hull.point(hit.add(s,.46,0)).subtract(at),age,10,.48);
            for(int i=0;i<7;i++)level.addParticle(wet?ParticleTypes.BUBBLE:ParticleTypes.LARGE_SMOKE,
                    at.x,at.y,at.z,(random.nextDouble()-.5)*.37,.05+random.nextDouble()*.2,(random.nextDouble()-.5)*.37);
        }
        if(age==burst&&!wet){
            var epicenter=hull.point(vents.get(0).center);
            var direction=type==Chassis.APC?new Vec3(s,.36,-.32):
                    type==Chassis.TRUCK?new Vec3(.2*s,.72,.86):UP;
            var axis=VehicleWreckPhysics.rotated(hull.orientation(1),direction);
            spray(epicenter,axis,age,type==Chassis.UAV?7:22,type==Chassis.TANK?.68:.455);
            // The pressure wave leaves the hull at separation; later chassis
            // translation and rotation must not drag the cloud with it.
            ignition=epicenter;
            plume=axis.normalize();
            foot=hull.point(new Vec3(0,.09,0));
            cue(level,epicenter,false);
        }
        if(!wet&&type==Chassis.APC&&age==11){
            rearPort=hull.point(vents.get(1).center);
            rearJet=VehicleWreckPhysics.rotated(hull.orientation(1),new Vec3(-s*.12,.21,-1)).normalize();
        }
        if(!wet&&age>0&&age<=12)for(var component:wreck.components()){
            var part=component.body();
            if(part.launch().tick()!=age||component.id()==VehicleBreakup.Piece.TURRET)continue;
            var p=part.position();
            spray(p,part.velocity().normalize(),age,4,.34);
            if(component.id()==VehicleBreakup.Piece.RAMP||component.id()==VehicleBreakup.Piece.DOOR||
                    component.id()==VehicleBreakup.Piece.SKIRT||component.id()==VehicleBreakup.Piece.TAIL)
                level.playLocalSound(p.x,p.y,p.z,SoundEvents.CHAIN_BREAK,SoundSource.HOSTILE,.72f,.76f,false);
        }
        if(strike!=null&&!wet&&age-contactSound>=3)impact(level,strike,age);
        if(type==Chassis.UAV&&!wet&&age<23&&age%3==0){
            var p=hull.point(vents.get(0).center);
            for(int i=0;i<3;i++)level.addParticle(ParticleTypes.ELECTRIC_SPARK,p.x,p.y,p.z,
                    (random.nextDouble()-.5)*.31,random.nextDouble()*.25,(random.nextDouble()-.5)*.31);
        }
        if(age>=VehicleDestruction.smokeTicks(type))return;
        float fire=VehicleDestruction.flame(type,age);
        for(int i=0;i<vents.size();i++){
            var vent=vents.get(i);
            if(age<vent.start||(age-vent.start)%(type==Chassis.UAV&&age>=534?10:age<52?2:4)!=0)continue;
            var p=hull.point(vent.center);
            double x=p.x+(random.nextDouble()-.5)*vent.size*.62,z=p.z+(random.nextDouble()-.5)*vent.size*.62;
            if(wet||ventsVisible)level.addParticle(wet?ParticleTypes.BUBBLE:ParticleTypes.LARGE_SMOKE,x,p.y+.26,z,
                    hull.velocity().x*.12,.079+random.nextDouble()*.075,hull.velocity().z*.12);
            if(!wet&&fire>0){
                if(ventsVisible)level.addParticle(ParticleTypes.FLAME,x,p.y+.19,z,(random.nextDouble()-.5)*.04,.086*fire,(random.nextDouble()-.5)*.04);
                if(i==0&&(age-vent.start)%24==0)level.playLocalSound(p.x,p.y,p.z,SoundEvents.FIRE_AMBIENT,
                        SoundSource.HOSTILE,.61f*fire,.76f+random.nextFloat()*.25f,false);
            }
        }
    }
    private void impact(ClientLevel world,VehicleWreckPhysics.Strike hit,int tick){
        var p=hit.at();
        var block=BlockPos.containing(p);
        if(!world.hasChunkAt(block)||!world.getFluidState(block).isEmpty())return;
        contactSound=tick;
        float energy=(float)Math.min(1,hit.speed()*1.52);
        var sound=switch(hit.material()){
            case CAST,CHASSIS -> SoundEvents.ANVIL_LAND;
            case RUBBER -> SoundEvents.WOOD_FALL;
            case SHOE -> SoundEvents.CHAIN_HIT;
            default -> SoundEvents.METAL_FALL;
        };
        float pitch=switch(hit.material()){
            case CAST,CHASSIS -> .59f;
            case RUBBER -> .68f;
            case LIGHT -> 1.42f;
            default -> .88f;
        };
        world.playLocalSound(p.x,p.y,p.z,sound,SoundSource.HOSTILE,.2f+.71f*energy,pitch+random.nextFloat()*.15f,false);
        if(hit.material()!=VehicleBreakup.Material.RUBBER)spray(p,hit.normal(),tick,2+(int)(7*energy),.12+.235*energy);
        if(energy>.45)for(int i=0;i<(int)(energy*8);i++)
            world.addParticle(ParticleTypes.SMOKE,p.x,p.y+.06,p.z,(random.nextDouble()-.5)*.29,.04,(random.nextDouble()-.5)*.29);
    }

    void render(Minecraft mc,PoseStack stack,MultiBufferSource.BufferSource buffers,Vec3 eye,float alpha,
                float age,float fade,int light,boolean wet,boolean near,float hullVisibility){
        ventsVisible=hullVisibility>=.25f;
        float flame=wet?0:VehicleDestruction.flame(type,age);
        var hull=wreck.hull();
        if(near&&hullVisibility>.05f){
            fade*=hullVisibility;
            var glow=RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);
            var out=buffers.getBuffer(glow);
            try(var page=ShaderQuads.beginModel(out)){
                stack.pushPose();
                try{
                    var p=hull.position(alpha).subtract(eye);
                    stack.translate(p.x,p.y,p.z);
                    stack.mulPose(hull.orientation(alpha));
                    var center=hull.shape().center;
                    stack.translate(-center.x,-center.y,-center.z);
                    if(type==Chassis.TANK&&age>=burst)ring(stack,out,fade,light,flame);
                    VehicleWreckDamage.draw(stack,out,type,s,age,fade,light,flame);
                    if(!wet){
                        float u=(age-burst)/7;
                        if(u>=0&&u<1)jet(stack,out,u);
                        if(type==Chassis.UAV&&age<22)arc(stack,out,age);
                        if(type==Chassis.APC&&flame>0)rupture(stack,out,flame,age);
                    }
                }finally{stack.popPose();}
                if(!wet&&ignition!=null){
                    ArmorBlast.wreck(stack,out,ignition.subtract(eye),plume,foot.subtract(eye),
                            type,signature,age-burst,true,light);
                    if(rearPort!=null)ArmorBlast.plume(stack,out,rearPort.subtract(eye),rearJet,
                            age-11,.83,1.27,signature+18,false,light,19);
                }
                if(!wet)for(var spark:sparks){
                    double t=Math.max(0,wreck.age()+alpha-1-spark.tick);
                    double radius=.021*(1-t/spark.life);
                    if(radius<=.001||t<=.01)continue;
                    var from=spark.at(Math.max(0,t-.58)).subtract(eye);
                    var to=spark.at(t).subtract(eye);
                    GunplayGeometry.rod(stack,out,from,to,radius*.22,radius,t<spark.life*.36?0xffffef9b:0xffff8c26,LightTexture.FULL_BRIGHT);
                }
            }
            buffers.endBatch(glow);
        }
        boolean gasAllowed=!wet&&com.codex.blacklight.client.PresentationSettings.effects()>0;
        boolean fireColumn=gasAllowed&&ventsVisible&&near&&type!=Chassis.UAV&&age<VehicleDestruction.BURN_TICKS+20;
        boolean hot=gasAllowed&&ignition!=null&&age-burst<(near?38:26);
        if(hot||fireColumn){
            if(hot&&!near){
                var pass=RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);
                var out=buffers.getBuffer(pass);
                try(var page=ShaderQuads.beginModel(out)){
                    ArmorBlast.wreck(stack,out,ignition.subtract(eye),plume,
                            foot.subtract(eye),type,signature,age-burst,false,light);
                }
                buffers.endBatch(pass);
            }
            var gas=new ArmorCloud(stack,buffers,.12f+.88f*hullVisibility);
            if(hot){
                gas.wreck(ignition.subtract(eye),plume,foot.subtract(eye),type,signature,age-burst,near);
                if(near&&rearPort!=null)gas.rear(rearPort.subtract(eye),rearJet,signature+18,age-11);
            }
            if(fireColumn)for(int i=0;i<vents.size();i++){
                var vent=vents.get(i);
                if(age>=vent.start)gas.vent(hull.point(vent.center,alpha).subtract(eye),vent.size,
                        signature+37*i,age-vent.start,flame,i==0);
            }
            buffers.endBatch(ArmorCloud.pass());
        }
        if(fireColumn||!ventsVisible)return;
        if(flame<=0)return;
        for(int i=0;i<vents.size();i++){
            var vent=vents.get(i);
            if(age<vent.start||!near&&i!=0)continue;
            var position=hull.point(vent.center,alpha).subtract(eye);
            float initial=Math.max(0,1-(age-vent.start)/17);
            float height=flame*vent.size*(.94f+initial*.66f+.141f*(float)Math.sin(.73*age+1.2*i));
            float width=vent.size*(.68f+.39f*flame);
            stack.pushPose();
            try{
                stack.translate(position.x,position.y,position.z);
                stack.scale(width,height,width);
                stack.translate(-.5,0,-.5);
                mc.getBlockRenderer().renderSingleBlock(Blocks.FIRE.defaultBlockState(),stack,buffers,
                        LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY);
            }finally{stack.popPose();}
        }
    }

    private void ring(PoseStack stack,VertexConsumer out,float fade,int light,float flame){
        var center=new Vec3(0,1.871,0);
        // Exposed turret race, inner bore and hot breech. Geometry is on the deck, below the casting.
        int metal=GunplayGeometry.alpha(0x3f4141,fade);
        int core=GunplayGeometry.alpha(0x191519,fade);
        for(int i=0;i<16;i++){
            double a=i*Math.PI/8,b=(i+1)*Math.PI/8;
            Vec3 r=new Vec3(Math.cos(a),0,Math.sin(a)),next=new Vec3(Math.cos(b),0,Math.sin(b));
            GunplayGeometry.rod(stack,out,center.add(r.scale(1.1)),center.add(next.scale(1.1)),.145,.145,metal,light);
            GunplayGeometry.rod(stack,out,center.add(r.scale(.025)),center.add(r.scale(.99)),.022,.36,core,light);
            if((i&1)==0)GunplayGeometry.box(stack,out,center.add(r.scale(1.16)).add(0,.085,0),.124,.164,.124,
                    GunplayGeometry.alpha(0x686360,fade),light);
            if(flame>0)GunplayGeometry.rod(stack,out,center.add(r.scale(.85)).add(0,.196,0),
                    center.add(next.scale(.85)).add(0,.196,0),.042,.026,GunplayGeometry.alpha(0xf17226,flame),LightTexture.FULL_BRIGHT);
        }
    }
    private void rupture(PoseStack stack,VertexConsumer out,float flame,float age){
        for(int i=0;i<3;i++){
            if(age<4+i*2)continue;
            double z=.30-1.26*i;
            Vec3 at=new Vec3(s*1.616,1.59,z);
            GunplayGeometry.rod(stack,out,at.add(0,-.08,.32),at.add(0,.04,-.33),.057,.029,
                    GunplayGeometry.alpha(0xff8739,flame),LightTexture.FULL_BRIGHT);
        }
    }
    /** A compact pressure vent and incandescent core, leaving the breaking silhouette readable. */
    private void jet(PoseStack stack,VertexConsumer out,float u){
        var base=vents.get(0).center;
        double size=vents.get(0).size*(1-u);
        Vec3 direction=switch(type){
            case APC -> new Vec3(s*1.85,.61,-.66);
            case TRUCK -> new Vec3(.14*s,1.42,1.15);
            case TANK -> new Vec3(0,2.2*Math.min(1,u*1.8),0);
            case HELICOPTER -> new Vec3(.62*s,1.88,-.2);
            case UAV -> new Vec3(.12,.63,.1);
        };
        double length=.26+Math.sin(u*Math.PI)*.74;
        for(int j=0;j<5;j++){
            double a=j*2*Math.PI/5;
            var drift=new Vec3(Math.sin(a)*size,.24*Math.cos(a*2),Math.cos(a)*size);
            var to=base.add(direction.scale(length)).add(drift.scale(.67));
            var middle=base.lerp(to,.64);
            GunplayGeometry.rod(stack,out,base,middle,.28*size,.159*size,GunplayGeometry.alpha(0xffdb76,1-u),LightTexture.FULL_BRIGHT);
            GunplayGeometry.rod(stack,out,middle,to,.159*size,.018*size,GunplayGeometry.alpha(0xff7130,(1-u)*.86),LightTexture.FULL_BRIGHT);
        }
    }
    private static void arc(PoseStack stack,VertexConsumer out,float age){
        if((int)age%5>2)return;
        var from=new Vec3(-.44,1.01,.19);
        for(int j=1;j<=6;j++){
            var to=new Vec3(-.44+.15*j,1.01+.25*Math.sin(j*.52)+.064*Math.cos((int)age+j*4),.19-.075*j);
            GunplayGeometry.rod(stack,out,from,to,.016,.022,0xff99eafe,LightTexture.FULL_BRIGHT);
            from=to;
        }
    }
}
