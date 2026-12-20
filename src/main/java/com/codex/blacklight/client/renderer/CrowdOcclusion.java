package com.codex.blacklight.client.renderer;

import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A candidate wall is only a hint. Prove full coverage again with the current camera,
 * swept entity bounds and live blocks on every frame that would hide an actor. */
final class CrowdOcclusion {
    private static final class Support {
        static final boolean OFF=Boolean.getBoolean("blacklight.disableCrowdOcclusion")
                ||net.minecraftforge.fml.ModList.get().isLoaded("entityculling");
    }
    private static final WeakHashMap<LivingEntity,Hint> HINTS=new WeakHashMap<>();
    private static final class Hint {long retry;Wall wall;}
    private static int budget;
    private CrowdOcclusion(){}
    static void clear(){HINTS.clear();}
    static void frame(){budget=8;}
    record Wall(boolean xAxis,int block){
        boolean covers(Vec3 camera,AABB bounds,Level level,BlockPos.MutableBlockPos pos){
            double eye=xAxis?camera.x:camera.z,side=xAxis?camera.z:camera.x;
            double lo=(xAxis?bounds.minX:bounds.minZ)-eye,hi=(xAxis?bounds.maxX:bounds.maxZ)-eye;
            double depth=block+.5-eye;
            if(!between(depth,lo,hi))return false;
            double a=depth/lo,b=depth/hi;
            int minX=low(side,xAxis?bounds.minZ:bounds.minX,a,b),maxX=high(side,xAxis?bounds.maxZ:bounds.maxX,a,b);
            int minY=low(camera.y,bounds.minY,a,b),maxY=high(camera.y,bounds.maxY,a,b);
            if((maxX-minX+1)*(maxY-minY+1)>64)return false;
            for(int u=minX;u<=maxX;u++)for(int y=minY;y<=maxY;y++){
                pos.set(xAxis?block:u,y,xAxis?u:block);
                if(!opaque(level,pos))return false;
            }
            return true;
        }
    }
    static boolean between(double d,double lo,double hi){
        return d>1&&d<lo||d< -1&&d>hi;
    }
    static int low(double origin,double edge,double a,double b){
        return (int)Math.floor(origin+Math.min((edge-origin)*a,(edge-origin)*b)-.01);
    }
    static int high(double origin,double edge,double a,double b){
        return (int)Math.floor(origin+Math.max((edge-origin)*a,(edge-origin)*b)+.01);
    }
    private static boolean opaque(Level level,BlockPos pos){
        if(!level.hasChunkAt(pos))return false;
        var state=level.getBlockState(pos);
        return state.getRenderShape()==RenderShape.MODEL&&!state.hasBlockEntity()
                &&state.canOcclude()&&state.isSolidRender(level,pos);
    }
    static boolean hidden(LivingEntity actor,double x,double y,double z,double padding){
        if(!BattleFrames.inWorld()||Support.OFF||actor.noCulling||actor.isInvisible()||actor.isPassenger()
                ||actor.isVehicle()||actor.hasCustomName()||(actor instanceof net.minecraft.world.entity.Mob mob&&mob.isLeashed())||actor.deathTime>0||actor.hurtTime>0
                ||actor.distanceToSqr(x,y,z)<14*14||actor.isOnFire())return false;
        var mc=Minecraft.getInstance();
        if(actor.level()!=mc.level||actor==mc.crosshairPickEntity||mc.shouldEntityAppearGlowing(actor)
                ||mc.player==null||mc.player.isSpectator()||AdaptiveRagdoll.active(actor))return false;
        var hint=HINTS.computeIfAbsent(actor,k->new Hint());
        long now=actor.level().getGameTime();
        if(hint.wall==null&&(budget<=0||now<hint.retry&&hint.retry-now<=10))return false;
        var camera=new Vec3(x,y,z);
        var bounds=actor.getBoundingBox().expandTowards(actor.xOld-actor.getX(),actor.yOld-actor.getY(),actor.zOld-actor.getZ()).inflate(padding);
        var pos=new BlockPos.MutableBlockPos();
        if(hint.wall!=null){
            if(hint.wall.covers(camera,bounds,actor.level(),pos))return true;
            hint.wall=null;
        }
        if(budget<=0)return false;
        budget--;hint.retry=now+8;
        var delta=bounds.getCenter().subtract(camera);
        boolean axis=Math.abs(delta.x)>Math.abs(delta.z);
        double len=axis?delta.x:delta.z,eye=axis?x:z;
        for(int n=2;n<Math.min(48,Math.abs(len)-padding);n++){
            int value=(int)Math.floor(eye+Math.copySign(n,len));
            double t=(value+.5-eye)/len;
            pos.set(x+delta.x*t,y+delta.y*t,z+delta.z*t);
            if(opaque(actor.level(),pos)){
                var wall=new Wall(axis,value);
                if(wall.covers(camera,bounds,actor.level(),pos)){hint.wall=wall;return true;}
            }
        }
        return false;
    }
}
