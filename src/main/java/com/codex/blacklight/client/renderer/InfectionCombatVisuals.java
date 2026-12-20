package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.infection.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import java.util.*;

/** Clocked local geometry; has no damage or world mutation. Limits are per visible actor. */
public final class InfectionCombatVisuals {
    private static final class EvolutionTracker {
        int lastTier=-1;
        long lastOrgans=-1;
        double burstUntil=-1;
        int lastParticleTick=Integer.MIN_VALUE;
    }
    private static final Map<BlacklightInfectedHost,EvolutionTracker> TRACKERS=new WeakHashMap<>();
    private static final Map<net.minecraft.world.entity.Mob,EvolutionTracker> NATIVE_TRACKERS=new WeakHashMap<>();
    private InfectionCombatVisuals(){}
    public static void clearClientState(){TRACKERS.clear();NATIVE_TRACKERS.clear();}
    public static void nativeMob(net.minecraft.world.entity.Mob mob,float partial,PoseStack pose,MultiBufferSource buffers,int light){
        if(mob==null||mob.isInvisible()||!mob.isAlive()||EvolvedDonorCapture.capturing())return;
        long age=NativeInfection.age(mob);
        var genes=NativeTissue.inheritance(mob);
        var organ=TissueActions.core(mob);
        float organAge=organ!=null?TissueActions.elapsed(mob,partial):-1F;
        renderEvolutionAndOrganFx(mob,NATIVE_TRACKERS.computeIfAbsent(mob,k->new EvolutionTracker()),
                age,genes,organ,organAge,partial,pose,buffers,true);
    }
    public static void host(BlacklightInfectedHost host,float partial,PoseStack pose,MultiBufferSource buffers,int light){
        if(host.isInvisible()||host.isMetamorphosing())return;
        boolean allowAmbient=!host.isEvolved()&&!host.hasMultipartBody();
        var organ=host.organActionCore();
        float organAge=organ!=null?host.organActionElapsed(partial):-1F;
        renderEvolutionAndOrganFx(host,TRACKERS.computeIfAbsent(host,k->new EvolutionTracker()),
                host.tissueAge(),host.tissueInheritance(),organ,organAge,partial,pose,buffers,allowAmbient);
        String action=host.nativeAction();float age=host.nativeActionElapsed(partial);
        if(!action.isEmpty()){
            var kind=host.nativeCombat().profile();
            double height=host.bossProfile()==null?host.getBbHeight()*.7:host.bossProfile().visualHeight()*host.bodyScale()*.77;
            var origin=new Vec3(0,height,0);var target=host.level().getEntity(host.nativeActionTarget());
            float load=EvolvedForm.smooth(age/kind.contact)*(1-EvolvedForm.smooth((age-kind.contact)/8));
            var out=buffers.getBuffer(RenderType.entityTranslucentEmissive(ConsumedMobVisuals.WHITE));
            ring(pose,out,origin,new Vec3(0,1,0),Math.max(.16,host.getBbWidth()*.22)*(.5+load),.012,((int)(load*200)<<24)|0xad2534,24);
            if(target!=null&&(kind==NativeInfectedProfile.SONIC||kind==NativeInfectedProfile.GUARDIAN)){
                var end=target.getPosition(partial).add(0,target.getBbHeight()*.5,0).subtract(host.getPosition(partial));var delta=end.subtract(origin);
                if(age<kind.contact&&kind==NativeInfectedProfile.GUARDIAN){ConsumedMobVisuals.tube(pose,out,LightTexture.FULL_BRIGHT,origin,end,.012+.025*load,0x804fbead);}
                else if(age>=kind.contact&&age<kind.contact+8){
                    float t=(age-kind.contact)/8;int alpha=(int)((1-t)*210);int rgb=kind==NativeInfectedProfile.SONIC?0xb7dfde:0xbf3448;
                    ConsumedMobVisuals.tube(pose,out,LightTexture.FULL_BRIGHT,origin,end,.03*(1-t),(alpha<<24)|rgb);
                    for(int i=0;i<5;i++){double at=com.codex.blacklight.forge.WingMath.clamp(t*1.3-i*.11,0,1);ring(pose,out,origin.lerp(end,at),delta.normalize(),.25+at*.65,.02,(alpha<<24)|rgb,16);}
                }
            }
        }
        if(!host.isEvolved())return;
        var move=EvolvedSpecialMove.resolve(host.evolvedAction());if(move==null)return;age=host.evolvedActionElapsed(partial);
        var out=buffers.getBuffer(RenderType.entityTranslucentEmissive(ConsumedMobVisuals.WHITE));
        if(move==EvolvedSpecialMove.SLAM&&age>=move.contact&&age<move.contact+13){
            float t=(age-move.contact)/13;int a=(int)((1-t)*190);
            for(int i=0;i<2;i++)ring(pose,out,new Vec3(0,.07+i*.035,0),new Vec3(0,1,0),.25+Math.min(1,t*1.7)*4.5-i*.13,.025,(a<<24)|(i==0?0xd0b9a4:0x8e283b),40);
        }
        if(move==EvolvedSpecialMove.BASH&&age<move.contact+6){
            double yaw=Math.toRadians(host.yBodyRot);var f=new Vec3(-Math.sin(yaw),0,Math.cos(yaw));
            float load=EvolvedForm.smooth(age/move.contact)*(1-EvolvedForm.smooth((age-move.contact)/6));
            ring(pose,out,new Vec3(f.x*.8,host.getBbHeight()*.6,f.z*.8),f,.45+load*.4,.025,((int)(load*165)<<24)|0xc1c4b5,20);
        }
        if(move==EvolvedSpecialMove.VOLLEY&&age<move.retract){
            float pulse=(float)(.55+.4*Math.sin(age*.5));ring(pose,out,new Vec3(0,host.getBbHeight()*.88,0),new Vec3(0,1,0),.25,.014,((int)(pulse*150)<<24)|0xb03e4b,16);
        }
    }
    private static void renderEvolutionAndOrganFx(net.minecraft.world.entity.Mob actor,EvolutionTracker tracker,
            long tissueAge,TissueInheritance genes,TissueCore organ,float oAge,float partial,PoseStack pose,MultiBufferSource buffers,boolean allowAmbient){
        var mc=net.minecraft.client.Minecraft.getInstance();if(mc.player==null||mc.player.distanceToSqr(actor)>96*96)return;
        double now=actor.level().getGameTime()+partial;
        int tier=genes.qualified()?3:tissueAge>=TissueGrowth.ANCIENT_TICKS?2:tissueAge>=TissueGrowth.MATURITY_TICKS?1:0;
        long organs=genes.acquiredOrgans();
        if(tracker.lastTier<0){
            tracker.lastTier=tier;tracker.lastOrgans=organs;
        }else if(tier>tracker.lastTier||organs>tracker.lastOrgans){
            tracker.lastTier=Math.max(tracker.lastTier,tier);
            tracker.lastOrgans=Math.max(tracker.lastOrgans,organs);
            tracker.burstUntil=now+22;
            if(mc.level!=null&&!mc.isPaused()&&actor.isAlive()){
                var rng=actor.getRandom();
                double w=Math.min(4.5,Math.max(.35,actor.getBbWidth()*.55)),h=Math.min(5.5,Math.max(.6,actor.getBbHeight()*.55));
                for(int i=0;i<16;i++){
                    var dust=i%3==0?new DustParticleOptions(new Vector3f(.12F,.06F,.10F),1.35F):new DustParticleOptions(new Vector3f(.92F,.10F,.18F),1.25F);
                    mc.level.addParticle(dust,actor.getX()+(rng.nextDouble()-.5)*w*1.6,actor.getY()+rng.nextDouble()*h*1.6,actor.getZ()+(rng.nextDouble()-.5)*w*1.6,
                            (rng.nextDouble()-.5)*.22,.08+rng.nextDouble()*.16,(rng.nextDouble()-.5)*.22);
                }
                if(mc.player.distanceToSqr(actor)<=32*32)
                    mc.level.playLocalSound(actor.getX(),actor.getY(),actor.getZ(),SoundEvents.SCULK_CATALYST_BLOOM,SoundSource.HOSTILE,.55F,.72F,false);
            }
        }
        if(now<tracker.burstUntil&&!EvolvedDonorCapture.capturing()){
            float progress=(float)com.codex.blacklight.forge.WingMath.clamp(1-(tracker.burstUntil-now)/22,0,1);
            int burstAlpha=Math.min(220,Math.round((1-progress)*215));
            if(burstAlpha>=10){
                var out=buffers.getBuffer(RenderType.entityTranslucentEmissive(ConsumedMobVisuals.WHITE));
                double r=Math.min(6.5,.4+progress*Math.max(1.4,actor.getBbWidth()*1.4));
                ring(pose,out,new Vec3(0,actor.getBbHeight()*(.18+.65*progress),0),new Vec3(0,1,0),r,.026,(burstAlpha<<24)|0xe82436,24);
                ring(pose,out,new Vec3(0,actor.getBbHeight()*.12,0),new Vec3(0,1,0),r*.82,.018,(burstAlpha<<24)|0x540e1a,24);
            }
        }
        if(allowAmbient&&!EvolvedDonorCapture.capturing()&&actor.isAlive()&&mc.player.distanceToSqr(actor)<=48*48){
            if(tier==3){
                float beat=TissueShading.heartbeat(now,(actor.getUUID().getLeastSignificantBits()&1023)/1023F);
                int sigilAlpha=Math.min(185,Math.round(70+105*beat));
                var sigilOut=buffers.getBuffer(RenderType.entityTranslucentEmissive(ConsumedMobVisuals.WHITE));
                double r=Math.min(5.5,Math.max(.45,actor.getBbWidth()*.72)+.06*beat);
                ring(pose,sigilOut,new Vec3(0,.05,0),new Vec3(0,1,0),r,.018,(sigilAlpha<<24)|0xdc2234,24);
            }
            if(mc.level!=null&&!mc.isPaused()&&actor.tickCount!=tracker.lastParticleTick){
                tracker.lastParticleTick=actor.tickCount;
                int period=tier==3?6:(tier==2||organs>=2)?9:tier==1?16:0;
                if(period>0&&Math.floorMod(actor.tickCount+actor.getId(),period)==0){
                    var rng=actor.getRandom();
                    double w=Math.min(5.0,actor.getBbWidth()),h=Math.min(6.5,actor.getBbHeight());
                    DustParticleOptions dust=tier==3?new DustParticleOptions(new Vector3f(.95F,.12F,.18F),1.05F)
                            :tier==2||organs>=2?(rng.nextInt(3)==0?new DustParticleOptions(new Vector3f(.10F,.06F,.09F),1.05F):new DustParticleOptions(new Vector3f(.78F,.08F,.14F),.95F))
                            :new DustParticleOptions(new Vector3f(.58F,.07F,.12F),.80F);
                    mc.level.addParticle(dust,actor.getX()+(rng.nextDouble()-.5)*w*.9,
                            actor.getY()+(.25+.65*rng.nextDouble())*h,
                            actor.getZ()+(rng.nextDouble()-.5)*w*.9,0,.025,0);
                }
            }
        }
        if(organ!=null&&!EvolvedDonorCapture.capturing()){
            var cycle=TissueOrganCycle.cycle(organ);
            var out=buffers.getBuffer(RenderType.entityTranslucentEmissive(ConsumedMobVisuals.WHITE));
            if(oAge>=0&&oAge<cycle.contact()){
                float charge=(float)com.codex.blacklight.forge.WingMath.clamp(oAge/Math.max(1,cycle.contact()),0,1);
                int a=Math.min(200,Math.round(55+135*charge));
                double r=Math.min(5.5,Math.max(.35,actor.getBbWidth()*.95))*(1.35-.65*charge);
                ring(pose,out,new Vec3(0,actor.getBbHeight()*.55,0),new Vec3(0,1,0),r,.016,(a<<24)|0xe62436,24);
            }else if(oAge>=cycle.contact()&&oAge<cycle.contact()+9){
                float t=(oAge-cycle.contact())/9F;int a=Math.min(220,Math.round((1-t)*210));
                if(a>=10){
                    double r=Math.min(6.5,Math.max(.4,actor.getBbWidth()*.6)+t*Math.max(1.2,actor.getBbWidth()*1.1));
                    ring(pose,out,new Vec3(0,.12,0),new Vec3(0,1,0),r,.022,(a<<24)|0xdc2838,24);
                    ring(pose,out,new Vec3(0,.07,0),new Vec3(0,1,0),r*.78,.016,(a<<24)|0x420c18,24);
                }
            }
        }
    }
    static void ring(PoseStack pose,VertexConsumer out,Vec3 centre,Vec3 normal,double radius,double width,int color,int segments){
        var n=normal.lengthSqr()<.01?new Vec3(0,1,0):normal.normalize();var u=n.cross(new Vec3(0,1,0));if(u.lengthSqr()<.01)u=new Vec3(1,0,0);u=u.normalize();var v=n.cross(u);
        // The shape stays circular. Keep the complete sweep and charge timing,
        // with fewer subdivisions only on distant sub-pixel filaments.
        if(segments>=24&&width>0&&width<=.03&&BattleFrames.groupView()
                &&CrowdDetail.distant(out,pose.last().pose())){
            float depth=-pose.last().pose().m32();
            float pixels=com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix().m11()
                    *net.minecraft.client.Minecraft.getInstance().getWindow().getHeight()/(2F*depth);
            if(width*pixels<.75&&radius*pixels<24)segments=16;
        }
        Vec3 before=centre.add(u.scale(radius));
        try(var page=ShaderQuads.begin(out)){
            for(int i=1;i<=segments;i++){
                double a=i*Math.PI*2/segments;
                var next=centre.add(u.scale(Math.cos(a)*radius)).add(v.scale(Math.sin(a)*radius));
                ConsumedMobVisuals.tube(pose,out,LightTexture.FULL_BRIGHT,before,next,width,color);
                before=next;
            }
        }
    }
    static void flesh(PoseStack pose,VertexConsumer out,int light,Vec3 center,double radius,float pulse){
        // Broad contiguous lobes, rather than a spray of detached little cubes.
        box(pose,out,light,center,radius*1.45*pulse,radius*1.4/pulse,radius*1.45,0xff542432);
        box(pose,out,light,center.add(radius*.32,radius*.28,-radius*.12),radius*1.25,radius*.95,radius*1.2,0xff772c3a);
        box(pose,out,light,center.add(-radius*.35,-radius*.25,radius*.08),radius*1.1,radius*.9,radius*1.25,0xff30232b);
    }
    private static final int[][] F={{0,3,2,1},{4,5,6,7},{0,4,7,3},{1,2,6,5},{3,7,6,2},{0,1,5,4}};
    static void box(PoseStack pose,VertexConsumer out,int light,Vec3 p,double x,double y,double z,int rgb){
        var c=new Vec3[]{p.add(-x/2,-y/2,-z/2),p.add(x/2,-y/2,-z/2),p.add(x/2,y/2,-z/2),p.add(-x/2,y/2,-z/2),p.add(-x/2,-y/2,z/2),p.add(x/2,-y/2,z/2),p.add(x/2,y/2,z/2),p.add(-x/2,y/2,z/2)};
        for(int face=0;face<6;face++){var ids=F[face];var n=c[ids[1]].subtract(c[ids[0]]).cross(c[ids[2]].subtract(c[ids[0]])).normalize();float shade=face==4?1:face==5?.6F:.8F;int color=(rgb&0xff000000)|((int)(((rgb>>16)&255)*shade)<<16)|((int)(((rgb>>8)&255)*shade)<<8)|(int)((rgb&255)*shade);
            for(int id:ids){var point=c[id];out.vertex(pose.last().pose(),(float)point.x,(float)point.y,(float)point.z).color(color).uv(.5F,.5F).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.last().normal(),(float)n.x,(float)n.y,(float)n.z).endVertex();}
        }
    }
}
