package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Client-only shockwave: surface blocks pop up in a ring that travels out from the impact.
 * Copies are drawn over the real terrain; the world itself is never edited. */
public final class TerrainRipple {
    private record Cell(BlockPos pos,BlockState state,double distance,float jitter,float yaw){}
    private record Wave(ClientLevel level,Vec3 centre,double radius,float height,double speed,double started,List<Cell> cells,boolean exposed){}
    private static final List<Wave> WAVES=new ArrayList<>();
    private static final int MAX_CELLS=220,MAX_WAVES=6;
    private static final double LIFT_TICKS=5;
    private static final net.minecraft.util.RandomSource RANDOM=net.minecraft.util.RandomSource.create();
    private TerrainRipple(){}
    public static void clearClientState(){WAVES.clear();}

    /** strength 0..1: 0.15 light ground hit, ~0.4 heavy slam, 1 bulletdive. */
    public static void accept(double x,double y,double z,double radius,float strength){
        var level=Minecraft.getInstance().level;if(level!=null)acceptAt(x,y,z,radius,strength,level.getGameTime());
    }
    public static void acceptAt(double x,double y,double z,double radius,float strength,double started){
        var mc=Minecraft.getInstance();var level=mc.level;if(level==null||mc.player==null||!Double.isFinite(x+y+z+radius)||radius<=.5)return;
        radius=Math.min(radius,com.codex.blacklight.network.CombatImpactPayload.MAX_DIVE_WAVE);
        strength=Math.max(0,Math.min(1,strength));
        var centre=new Vec3(x,y,z);
        double range=mc.gameRenderer.getMainCamera().getPosition().distanceTo(centre)-radius;
        if(range>48)return;
        int budget=switch(mc.options.particles().get()){
            case MINIMAL -> 40;
            case DECREASED -> 100;
            default -> MAX_CELLS;
        };
        if(range>24)budget=Math.min(budget,40);
        else if(range>14)budget=Math.min(budget,100);
        var cells=new ArrayList<Cell>();int r=(int)Math.ceil(radius);
        // For wide dives, pick a fixed number of columns on an equal-area
        // spiral instead of scanning the entire square. Limit total ray length.
        boolean wide=radius>12;
        if(wide)budget=Math.min(budget,(int)(16*MAX_CELLS/radius));
        int diameter=2*r+1,probes=wide?budget:diameter*diameter;
        double fx=x-Math.floor(x),fz=z-Math.floor(z);
        double rotation=(Double.hashCode(x)^Double.hashCode(z))*.137;
        var rng=new Random(Double.doubleToLongBits(x)*31+Double.doubleToLongBits(z));
        BlockPos.MutableBlockPos at=new BlockPos.MutableBlockPos();
        for(int i=0;i<probes;i++){
            int dx,dz;
            if(wide){
                double angle=rotation+2.399963229728653*i;
                double dist=(radius-.5)*Math.sqrt(i/(double)(probes-1));
                dx=(int)Math.floor(fx+dist*Math.cos(angle));
                dz=(int)Math.floor(fz+dist*Math.sin(angle));
            }else{
                dx=i/diameter-r;
                dz=i%diameter-r;
            }
            double distance=Math.sqrt((dx+.5-fx)*(dx+.5-fx)+(dz+.5-fz)*(dz+.5-fz));
            if(distance>radius||!wide&&!GroundPulse.sample(dx,dz,distance,radius,budget))continue;
            int bx=(int)Math.floor(x)+dx,bz=(int)Math.floor(z)+dz;
            if(!level.hasChunkAt(BlockPos.containing(bx,y,bz)))continue;
            for(int dy=2;dy>=-4;dy--){
                at.set(bx,(int)Math.floor(y-.01)+dy,bz);var state=level.getBlockState(at);
                if(state.isAir()||state.getRenderShape()!=RenderShape.MODEL||!state.getFluidState().isEmpty())continue;
                var above=at.above();
                if(!level.getBlockState(above).getCollisionShape(level,above).isEmpty())break;
                var shape=state.getCollisionShape(level,at);if(shape.isEmpty())continue;
                double topY=at.getY()+shape.max(net.minecraft.core.Direction.Axis.Y);
                if(Math.abs(topY-y)>1.25)break;
                var path=level.clip(new net.minecraft.world.level.ClipContext(centre.add(0,.12,0),new Vec3(bx+.5,topY+.12,bz+.5),net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,net.minecraft.world.phys.shapes.CollisionContext.empty()));
                if(path.getType()!=net.minecraft.world.phys.HitResult.Type.MISS)break;
                cells.add(new Cell(at.immutable(),state,distance,.75F+.5F*rng.nextFloat(),(rng.nextFloat()-.5F)*.35F));break;
            }
        }
        if(cells.isEmpty())return;
        if(cells.size()>budget){
            // Keep the contact patch and a representative sample out to the rim.
            Collections.shuffle(cells,rng);
            cells.sort(Comparator.comparingInt(c->c.distance<=1.5?0:1));
            cells.subList(budget,cells.size()).clear();
        }
        if(WAVES.size()>=MAX_WAVES)WAVES.remove(0);
        float height=.18F+.72F*strength;double speed=GroundPulse.speed(strength,radius);
        WAVES.add(new Wave(level,centre,radius,height,speed,started,List.copyOf(cells),false));
    }

    static void consume(ClientLevel level,com.codex.blacklight.combat.ConsumeGroundSurface.Surface surface,
                        com.codex.blacklight.combat.ConsumeGroundSurface.Load load,long seed,double started,Vec3 support){
        var cells=new ArrayList<Cell>(surface.tiles().size());
        var rng=new Random(seed);
        for (var tile : surface.tiles()) {
            float relief = 1;
            if (support != null) {
                // The planted actor loads the tiles under its feet. Leave
                // the outside ring free to lift without burying the wrists.
                double x = Math.max(0,Math.abs(tile.pos().getX()+.5-support.x)-.50);
                double z = Math.max(0,Math.abs(tile.pos().getZ()+.5-support.z)-.50);
                relief = .12F+.88F*HeavyPressure.ease(.42F,1.54F,(float)Math.sqrt(x*x+z*z));
            }
            cells.add(new Cell(tile.pos(),tile.state(),tile.distance(),
                    relief*(.88F+.22F*rng.nextFloat()),(rng.nextFloat()-.5F)*.24F));
        }
        if(WAVES.size()>=MAX_WAVES)WAVES.remove(0);
        WAVES.add(new Wave(level,surface.contact(),load.radius,load.height,load.speed,started,List.copyOf(cells),true));
    }

    public static void render(PoseStack stack,Vec3 camera,double time){
        var mc=Minecraft.getInstance();var level=mc.level;if(level==null){WAVES.clear();return;}
        WAVES.removeIf(w->w.level!=level||time-w.started>w.radius/w.speed+LIFT_TICKS+2);
        if(WAVES.isEmpty())return;
        var dispatcher=mc.getBlockRenderer();var buffers=com.codex.blacklight.client.ShaderPackCompat.buffers();
        var usedTypes=new HashSet<net.minecraft.client.renderer.RenderType>();
        stack.pushPose();
        try{
            stack.translate(-camera.x,-camera.y,-camera.z);
            for(var w:WAVES){
                double range=48+w.radius;
                if(camera.distanceToSqr(w.centre)>range*range)continue;
                double age=time-w.started;
                for(var c:w.cells){
                    double local=age-c.distance/w.speed;if(local<=0||local>=LIFT_TICKS)continue;
                    if(level.getBlockState(c.pos)!=c.state)continue;
                    double phase=local/LIFT_TICKS;
                    double lift=Math.sin(Math.PI*Math.pow(phase,.6))*(1-.25*phase);
                    double falloff=Math.pow(Math.max(0,1-c.distance/w.radius),.55);
                    if(!w.exposed)lift*=GroundPulse.liftScale(c.distance,w.radius);
                    float h=(float)(w.height*falloff*c.jitter*lift);if(h<.015F)continue;
                    var out=new Vec3(c.pos.getX()+.5-w.centre.x,0,c.pos.getZ()+.5-w.centre.z);
                    double len=out.length();if(len>1e-4)out=out.scale(1/len);
                    float tilt=(float)(h*.55*Math.min(1,len));
                    stack.pushPose();
                    try{
                        stack.translate(c.pos.getX()+.5,c.pos.getY()+h,c.pos.getZ()+.5);
                        if(len>1e-4)stack.mulPose(com.mojang.math.Axis.of(new org.joml.Vector3f((float)out.z,0,(float)-out.x)).rotation(-tilt));
                        stack.mulPose(com.mojang.math.Axis.YP.rotation(c.yaw*h));
                        stack.scale(1.002F,1.002F,1.002F);
                        stack.translate(-.5,0,-.5);
                        // The sides are visible above grade. Sampling inside the solid floor makes them black.
                        var lightingPos=c.pos.above();
                        var chunkType=net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(c.state);
                        usedTypes.add(chunkType);
                        dispatcher.renderBatched(c.state,lightingPos,level,stack,buffers.getBuffer(chunkType),false,RANDOM);
                    }finally{stack.popPose();}
                }
            }
        }finally{for(var rt:usedTypes)buffers.endBatch(rt);stack.popPose();}
    }
}
