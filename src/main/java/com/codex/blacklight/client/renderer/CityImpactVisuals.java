package com.codex.blacklight.client.renderer;

import com.codex.blacklight.city.CityBlocks;
import com.codex.blacklight.client.DistrictZoneHud;
import com.codex.blacklight.client.PresentationSettings;
import com.codex.blacklight.client.ShaderPackCompat;
import com.codex.blacklight.movement.LandingImpact;
import com.codex.blacklight.movement.WallPoseState;
import com.codex.blacklight.movement.WallTraversal;
import com.codex.blacklight.network.CombatImpactPayload;
import com.codex.blacklight.network.LandingVisualPayload;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.ArrayDeque;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import static com.codex.blacklight.city.DistrictResponse.*;

/** Client-only: a contact can disturb a surface or vehicle without changing the world. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class CityImpactVisuals {
    enum Material { WATER, GLASS, EARTH, HARD, OTHER }
    record Surface(Vec3 at,Direction face,BlockPos pos,BlockState state,Material material,int light) {}
    record Wave(Vec3 at,double born,double radius) {}
    record Dust(Vec3 at,double born,long seed,int color,int light,float size) {}
    record Paper(Vec3 at,Vec3 drift,double born,long seed,int light) {}
    private static final ArrayDeque<Wave> WAVES=new ArrayDeque<>();
    private static final ArrayDeque<Paper> PAPER=new ArrayDeque<>();
    private static final ArrayDeque<Dust> DUST=new ArrayDeque<>();
    private static final ArrayDeque<CitySurfaceMarks.Mark> MARKS=new ArrayDeque<>();
    private static final ArrayDeque<CitySurfaceMarks.Mark> GROWTH=new ArrayDeque<>();
    private static ClientLevel world;
    private static long tick=Long.MIN_VALUE;
    private static int probes,chips,lastStage;
    private CityImpactVisuals(){}

    public static void clearClientState(){
        WAVES.clear();PAPER.clear();DUST.clear();MARKS.clear();GROWTH.clear();
        world=null;tick=Long.MIN_VALUE;lastStage=0;
    }

    private static boolean ready(Minecraft mc){
        if(mc.level!=world || (world!=null && world.getGameTime()<tick))clearClientState();
        if(mc.level==null || mc.player==null || PresentationSettings.effects()<=0){
            if(world!=null)clearClientState();
            return false;
        }
        world=mc.level;
        if(world.getGameTime()!=tick){
            tick=world.getGameTime();
            probes=0;chips=0;
        }
        return true;
    }

    /** True suppresses the dry fracture pass when the contact actually hit water. */
    public static boolean accept(CombatImpactPayload p,double started){
        if(!p.ground() || p.slash() || !Double.isFinite(started) || !Float.isFinite(p.radius()) || p.radius()<=0)return false;
        var mc=Minecraft.getInstance();
        if(!ready(mc) || !Double.isFinite(p.x()+p.y()+p.z()) || mc.player.distanceToSqr(p.x(),p.y(),p.z())>40*40)return false;
        Vec3 at=new Vec3(p.x(),p.y(),p.z());
        Surface s=trace(at.add(0,.65,0),at.add(0,-1.15,0));
        if(s==null || s.face!=Direction.UP)return false;
        boolean heavy=p.radius()>=1.7 || p.dx()>=.25;
        impact(s,started,heavy,p.radius(),s.pos.asLong()^tick);
        return s.material==Material.WATER;
    }

    public static void landing(LandingVisualPayload payload){
        var mc=Minecraft.getInstance();
        if(!ready(mc) || payload.strength()==LandingImpact.Strength.NONE || !Float.isFinite(payload.radius()))return;
        var block=payload.surfacePos();
        var source=world.getEntity(payload.entityId());
        boolean same=source!=null && source.getBlockX()==block.getX() && source.getBlockZ()==block.getZ();
        Vec3 at=new Vec3(same?source.getX():block.getX()+.5,block.getY()+1,same?source.getZ():block.getZ()+.5);
        if(mc.player.distanceToSqr(at)>40*40)return;
        Surface s=trace(at.add(0,.99,0),at.add(0,-.72,0));
        if(s!=null && s.face==Direction.UP)
            impact(s,tick,payload.strength()!=LandingImpact.Strength.LIGHT,payload.radius(),payload.seed());
    }

    private static void impact(Surface s,double started,boolean heavy,double radius,long seed){
        if(started<tick-24 || started>tick+3)return;
        for(var w:WAVES)if(Math.abs(w.born-started)<2 && s.at.distanceToSqr(w.at)<1.5)return;
        if(heavy){
            if(WAVES.size()>=10)WAVES.removeFirst();
            double range=Math.min(12,4.4+radius*1.7);
            WAVES.add(new Wave(s.at,started,range));
            if(s.material!=Material.WATER && Minecraft.getInstance().player.distanceToSqr(s.at)<26*26){
                Vec3 center=s.at.add(0,1.18,0);
                int glass=0,rays=4+(int)(8*PresentationSettings.effects());
                for(int i=0;i<rays && glass<4 && probes<28;i++){
                    double angle=(i+variation(seed))*Math.PI*2/rays;
                    double r=Math.min(range,6.5);
                    Surface window=trace(center,center.add(Math.cos(angle)*r,0,Math.sin(angle)*r));
                    if(window==null || window.material!=Material.GLASS || window.face.getStepY()!=0)continue;
                    double arrival=started+window.at.distanceTo(center)/1.6;
                    if(mark(window,arrival,seed+i))glass++;
                }
            }
        }
        mark(s,started,seed);
        scatter(s,seed,heavy?7:3);
        if(s.material==Material.EARTH || s.material==Material.HARD)dust(s,seed,heavy?1.05F:.6F);
    }

    private static boolean mark(Surface s,double born,long seed){
        for(var m:MARKS)if(m.surface().pos().equals(s.pos) && born-m.born()<12)return false;
        var m=CitySurfaceMarks.create(s,born,seed,0);
        if(m==null)return false;
        if(MARKS.size()>=36)MARKS.removeFirst();
        MARKS.add(m);return true;
    }

    private static Surface trace(Vec3 from,Vec3 to){
        if(++probes>36 || !world.hasChunkAt(BlockPos.containing(from)) || !world.hasChunkAt(BlockPos.containing(to)))return null;
        var hit=world.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,Minecraft.getInstance().player));
        if(hit.getType()!=HitResult.Type.BLOCK || hit.isInside())return null;
        var pos=hit.getBlockPos();
        BlockState state=world.getBlockState(pos);
        Material material;
        SoundType sound=state.getSoundType();
        if(state.getFluidState().is(FluidTags.WATER))material=Material.WATER;
        else if(!state.getFluidState().isEmpty())return null;
        else if(sound==SoundType.GLASS && !state.is(BlockTags.ICE))material=Material.GLASS;
        else if(state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || sound==SoundType.GRAVEL
                || sound==SoundType.GRASS || sound==SoundType.MUD)material=Material.EARTH;
        else if(sound==SoundType.STONE || sound==SoundType.METAL || sound==SoundType.DEEPSLATE)material=Material.HARD;
        else material=Material.OTHER;
        var face=hit.getDirection();
        Vec3 point=hit.getLocation().add(Vec3.atLowerCornerOf(face.getNormal()).scale(.008));
        return new Surface(point,face,pos,state,material,LevelRenderer.getLightColor(world,pos.relative(face)));
    }

    private static void dust(Surface s,long seed,float size){
        if(DUST.size()>=9 || variation(seed+31)>PresentationSettings.effects())return;
        int color=s.state.getMapColor(world,s.pos).col;
        DUST.add(new Dust(s.at,tick,seed,color==0?0x837870:color,s.light,size));
    }

    private static void scatter(Surface s,long seed,int count){
        var type=s.material==Material.WATER?ParticleTypes.SPLASH:new BlockParticleOption(ParticleTypes.BLOCK,s.state);
        Vec3 n=Vec3.atLowerCornerOf(s.face.getNormal());
        float scale=PresentationSettings.effects();
        for(int i=0;i<count && chips<16;i++){
            if(variation(seed+i*11+2)>scale)continue;
            double a=variation(seed+i*11+3)*2*Math.PI,speed=.03+variation(seed+i*11+4)*.11;
            world.addParticle(type,s.at.x+n.x*.045,s.at.y+n.y*.05,s.at.z+n.z*.045,
                    n.x*.12+speed*Math.cos(a),.04+speed*1.4,n.z*.12+speed*Math.sin(a));
            chips++;
        }
    }

    /** Applied inside the renderer's model transform, never to entity coordinates or the cabin view. */
    static void rock(PoseStack stack,Vec3 at,float yaw,float partial){
        if(WAVES.isEmpty() || world==null || world!=Minecraft.getInstance().level)return;
        double pitch=0,roll=0,now=(double)world.getGameTime()+partial,angle=Math.toRadians(yaw);
        for(var w:WAVES){
            double kick=com.codex.blacklight.city.DistrictResponse.rock(now-w.born,w.at.distanceTo(at),w.radius);
            if(kick==0)continue;
            Vec3 d=at.subtract(w.at).normalize();
            pitch+=kick*(d.x*Math.sin(angle)+d.z*Math.cos(angle));
            roll+=kick*(d.x*Math.cos(angle)-d.z*Math.sin(angle));
        }
        float scale=PresentationSettings.effects();
        if(pitch!=0)stack.mulPose(Axis.XP.rotationDegrees((float)Math.max(-2,Math.min(2,pitch))*scale));
        if(roll!=0)stack.mulPose(Axis.ZP.rotationDegrees((float)Math.max(-2,Math.min(2,roll))*scale));
    }

    @SubscribeEvent public static void update(ClientTickEvent event){
        if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();
        if(!ready(mc) || mc.isPaused())return;
        WAVES.removeIf(w->tick-w.born>26);
        PAPER.removeIf(p->tick-p.born>=27);
        DUST.removeIf(d->tick-d.born>=20);
        MARKS.removeIf(m->expired(m));
        grow(mc.player);
        run(mc.player);
        for(Player player:world.players()){
            if(probes>=32 || chips>=16)break;
            if(player!=mc.player && player.distanceToSqr(mc.player)<24*24)run(player);
        }
    }

    private static boolean expired(CitySurfaceMarks.Mark m){
        var s=m.surface();
        return tick-m.born()>=m.life() || !world.hasChunkAt(s.pos) || world.getBlockState(s.pos)!=s.state;
    }

    private static void run(Player player){
        if(!player.isAlive() || player.isInvisible() || player.isSpectator() || player.isPassenger())return;
        int stride=player==Minecraft.getInstance().player?3:5;
        double drop=player.yo-player.getY();
        boolean plunge=drop>.44 && drop<6;
        if(!plunge && Math.floorMod(tick+player.getId(),stride)!=0)return;
        var state=ModAttachments.peekData(player,ModAttachments.PLAYER_STATE,null);
        if(state==null || !state.isInfected() || !state.isPrototypeMode())return;
        Vec3 pos=player.position(),velocity=pos.subtract(player.xo,player.yo,player.zo);
        if(velocity.lengthSqr()>36)return;
        long seed=tick*101+player.getId();
        // Surface running bypasses the server's dry landing payload.
        if(plunge && (player.isInWater() || player.onGround() || world.getFluidState(player.blockPosition()).is(FluidTags.WATER))){
            var hit=trace(pos.add(0,drop+.16,0),pos.add(0,-.31,0));
            if(hit!=null && hit.face==Direction.UP && hit.material==Material.WATER){
                mark(hit,tick,seed);scatter(hit,seed,7);return;
            }
        }
        var wall=WallPoseState.get(player);
        if(wall!=null && !wall.retiring() && wall.mode()==WallTraversal.Mode.RUN && velocity.lengthSqr()>.024){
            Vec3 feet=pos.add(0,.34,0);
            var side=trace(feet,feet.add(-wall.normalX()*1.05,0,-wall.normalZ()*1.05));
            if(side!=null && side.face.getStepY()==0)scatter(side,seed,3);
            return;
        }
        if(!player.isSprinting() || (!player.onGround() && !player.isInWater()) || velocity.horizontalDistanceSqr()<.29)return;
        Vec3 tail=new Vec3(velocity.x,0,velocity.z).normalize().scale(-.27);
        Vec3 foot=pos.add(tail);
        var s=trace(foot.add(0,.53,0),foot.add(0,-.53,0));
        if(s==null || s.face!=Direction.UP)return;
        scatter(s,seed,2);
        if(s.material==Material.WATER){mark(s,tick,seed);return;}
        if(s.material!=Material.HARD && s.material!=Material.EARTH)return;
        dust(s,seed,s.material==Material.HARD?.46F:.64F);
        if(s.material==Material.HARD && PAPER.size()<8 && variation(seed+12)<.29*PresentationSettings.effects()){
            double side=variation(seed+13)>.5?1:-1;
            Vec3 drift=new Vec3(tail.x-tail.z*side,0,tail.z+tail.x*side).scale(.19);
            PAPER.add(new Paper(s.at,drift,tick,seed,s.light));
        }
    }

    private static void grow(Player player){
        int stage=DistrictZoneHud.localStage();
        GROWTH.removeIf(m->expired(m) || player.distanceToSqr(m.surface().at)>24*24);
        if(stage<lastStage){
            for(int i=GROWTH.size();i>0;i--){
                var patch=GROWTH.removeFirst();
                if(patch.stage()>stage){
                    if(MARKS.size()>=36)MARKS.removeFirst();
                    MARKS.add(patch.retiring(tick));
                }else GROWTH.addLast(patch);
            }
        }
        lastStage=stage;
        if(stage<=0 || tick%6!=0)return;
        int cap=(int)Math.ceil((4+stage*4)*PresentationSettings.effects());
        if(GROWTH.size()<cap){
            double a=tick/6*2.3999632297,r=3+variation(tick)*11;
            Vec3 at=player.position().add(Math.cos(a)*r,0,Math.sin(a)*r);
            Vec3 column=new Vec3(Math.floor(at.x)+.5,at.y,Math.floor(at.z)+.5);
            var s=trace(column.add(0,2.6,0),column.add(0,-2.8,0));
            if(s!=null && s.face==Direction.UP && (s.material==Material.HARD || s.material==Material.EARTH
                    || s.state.getBlock() instanceof com.codex.blacklight.world.TissueSourceBlock
                    || s.state.is(CityBlocks.VEIN.get()) || s.state.is(CityBlocks.FIBER.get()))
                    && s.state.isFaceSturdy(world,s.pos,Direction.UP) && world.isEmptyBlock(s.pos.above())
                    && GROWTH.stream().noneMatch(m->m.surface().pos.equals(s.pos))){
                var patch=CitySurfaceMarks.create(s,tick,s.pos.asLong(),stage);
                if(patch!=null)GROWTH.add(patch);
            }
        }
        if(stage>=3 && !GROWTH.isEmpty() && variation(tick+27)<PresentationSettings.effects()){
            int n=(int)(variation(tick+73)*GROWTH.size());
            for(var m:GROWTH)if(n--==0){
                Vec3 at=m.surface().at;
                world.addParticle(ParticleTypes.CRIMSON_SPORE,at.x,at.y+.16,at.z,0,.008,0);
                break;
            }
        }
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=ShaderPackCompat.effectStage() || world==null || world!=Minecraft.getInstance().level
                || (PAPER.isEmpty() && DUST.isEmpty() && MARKS.isEmpty() && GROWTH.isEmpty())
                || ShaderPackCompat.shadowPass() || VisionPowerRenderer.drawingSilhouettes())return;
        double now=(double)world.getGameTime()+event.getPartialTick();
        var camera=event.getCamera().getPosition();
        var buffers=ShaderPackCompat.buffers();
        var type=ImpactSprayMaterial.type();
        var out=buffers.getBuffer(type);
        var pose=event.getPoseStack();
        float scale=PresentationSettings.effects();
        var frustum=event.getFrustum();
        for(var m:MARKS)if(frustum.isVisible(m.bounds()))CitySurfaceMarks.draw(pose,out,camera,m,now,scale);
        for(var m:GROWTH)if(frustum.isVisible(m.bounds()))CitySurfaceMarks.draw(pose,out,camera,m,now,scale);
        for(var p:PAPER)CitySurfaceMarks.paper(pose,out,camera,p,now,scale);
        try(var spray=ShaderQuads.beginSpray(out)){
            for(var d:DUST)if(d.at.distanceToSqr(camera)<24*24)
                ImpactSpray.groundDust(pose,out,Vec3.ZERO,d.at.subtract(camera),now-d.born,d.color,d.size,d.seed,d.light);
        }
        buffers.endBatch(type);
    }
}
