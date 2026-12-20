package com.codex.blacklight.infection;

import java.util.ArrayList;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.*;

/** Only short, unobstructed corridors on ordinary ground can bypass the A* queue.
 * Called inside vanilla navigation, after the soldier's work budget and region checks. */
public class FlatGroundPathFinder extends PathFinder {
    private final int limit;

    public FlatGroundPathFinder(WalkNodeEvaluator evaluator,int limit){
        super(evaluator,limit);
        this.limit=limit;
    }

    @Override public final Path findPath(PathNavigationRegion region,Mob actor,Set<BlockPos> targets,
                                         float range,int accuracy,float effort){
        if(targets.size()==1&&effort>=1&&actor.onGround()&&!actor.horizontalCollision
                &&actor.getBbWidth()<1F&&actor.getBbHeight()<2F&&!actor.isPassenger()
                &&actor.getY()==actor.getBlockY()
                &&!actor.isInWaterOrBubble()&&!actor.isInLava()&&!actor.level().isClientSide
                &&!actor.getNavigation().isStuck()&&actor.getPathfindingMalus(PathType.WALKABLE)==0){
            var start=actor.blockPosition();
            var end=targets.iterator().next();
            if(eligible(start,end,range,accuracy,limit)&&actor.level().hasChunkAt(end)){
                var cursor=new BlockPos.MutableBlockPos();
                var context=new PathfindingContext(region,actor);
                Path path=trace(start,end,accuracy,p->{
                    if(!actor.isWithinRestriction(p)||!actor.level().getWorldBorder().isWithinBounds(p)
                            ||!region.getBlockState(p).isAir()||!region.getBlockState(cursor.set(p).move(0,1,0)).isAir())
                        return false;
                    cursor.set(p).move(0,-1,0);
                    var floor=region.getBlockState(cursor);
                    return floor.isCollisionShapeFullBlock(region,cursor)&&floor.getFluidState().isEmpty()
                            &&WalkNodeEvaluator.getPathTypeStatic(context,cursor.set(p))==PathType.WALKABLE;
                });
                if(path!=null)return path;
            }
        }
        return search(region,actor,targets,range,accuracy,effort);
    }

    protected Path search(PathNavigationRegion region,Mob actor,Set<BlockPos> targets,
                          float range,int accuracy,float effort){
        return super.findPath(region,actor,targets,range,accuracy,effort);
    }

    static boolean eligible(BlockPos start,BlockPos end,float range,int accuracy,int limit){
        if(accuracy<0||accuracy>1||start.getY()!=end.getY())return false;
        int x=Math.abs(end.getX()-start.getX()),z=Math.abs(end.getZ()-start.getZ());
        int steps=Math.max(x,z);
        return steps>=2&&steps<=20&&steps+1<limit&&steps+.415F*Math.min(x,z)<range;
    }

    // The diagonal shoulders must both be safe. Reject the whole shortcut on the
    // first bad step: never give a blocked partial path priority over normal search.
    static Path trace(BlockPos start,BlockPos end,int accuracy,Predicate<BlockPos> safe){
        int x=start.getX(),z=start.getZ(),y=start.getY();
        int dx=end.getX()-x,dz=end.getZ()-z;
        int count=Math.max(Math.abs(dx),Math.abs(dz));
        if(count<2||count>20||y!=end.getY())return null;
        var nodes=new ArrayList<Node>(count+1);
        var p=new BlockPos.MutableBlockPos();
        for(int i=0;i<=count;i++){
            int nx=start.getX()+Math.round((float)(i*dx)/count);
            int nz=start.getZ()+Math.round((float)(i*dz)/count);
            if(!safe.test(p.set(nx,y,nz)))return null;
            if(x!=nx&&z!=nz&&(!safe.test(p.set(nx,y,z))||!safe.test(p.set(x,y,nz))))return null;
            Node node=new Node(nx,y,nz);
            node.type=PathType.WALKABLE;
            nodes.add(node);
            x=nx;z=nz;
            if(Math.abs(x-end.getX())+Math.abs(z-end.getZ())<=accuracy)break;
        }
        return new Path(nodes,end.immutable(),true);
    }
}
