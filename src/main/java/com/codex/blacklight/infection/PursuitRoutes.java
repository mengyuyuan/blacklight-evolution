package com.codex.blacklight.infection;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.*;

import java.util.*;

/** Share only the flat, ordinary WALKABLE suffix of a successful pursuit.
 * Each navigator still owns a fresh Path, cursor, speed, attack goal and stuck checks. */
final class PursuitRoutes extends FlatGroundPathFinder {
    private record Key(EntityType<?> type,int width,int height,int quarry,BlockPos end,int accuracy){}
    private record Trail(long tick,List<BlockPos> points){}
    private static final Map<Level,Map<Key,Trail>> WORLDS=new WeakHashMap<>();
    private final WalkNodeEvaluator walk;
    private final PursuitNavigation owner;
    PursuitRoutes(PursuitNavigation owner,WalkNodeEvaluator evaluator,int limit){
        super(evaluator,limit);
        this.owner=owner;walk=evaluator;
    }
    @Override protected Path search(PathNavigationRegion region,Mob actor,Set<BlockPos> targets,float range,int accuracy,float effort){
        var target=actor.getTarget();
        if(!owner.chasing||target==null||!target.onGround()||targets.size()!=1||!actor.onGround()
                ||actor.getBbWidth()>=1||actor.getBbHeight()>2||actor.horizontalCollision||owner.isStuck()
                ||actor.isPassenger()||actor.isInWaterOrBubble()||actor.isInLava()||actor.distanceToSqr(target)<=36
                ||actor.getPathfindingMalus(PathType.WALKABLE)!=0||actor.level().isClientSide)
            return super.search(region,actor,targets,range,accuracy,effort);
        var end=targets.iterator().next();
        if(!end.equals(target.blockPosition())||end.getY()!=actor.getBlockY())
            return super.search(region,actor,targets,range,accuracy,effort);
        var key=new Key(actor.getType(),Float.floatToIntBits(actor.getBbWidth()),Float.floatToIntBits(actor.getBbHeight()),
                target.getId(),end.immutable(),accuracy);
        var routes=WORLDS.computeIfAbsent(actor.level(),k->new LinkedHashMap<>());
        long now=actor.level().getGameTime();
        var trail=routes.get(key);
        if(trail!=null&&fresh(now-trail.tick)){
            var pts=trail.points;
            int start=pts.indexOf(actor.blockPosition());
            if(start>=0&&pts.size()-start>=5&&pts.size()-start<=range){
                walk.prepare(region,actor);
                try{
                    var first=walk.getStart();
                    if(first!=null&&first.asBlockPos().equals(pts.get(start))
                            &&clear(region,actor,pts,start))return copy(pts,start,end);
                }finally{walk.done();}
            }
        }
        Path planned=super.search(region,actor,targets,range,accuracy,effort);
        if(planned!=null&&planned.canReach()&&planned.getNodeCount()>=5&&planned.getNodeCount()<=40){
            var points=new ArrayList<BlockPos>(planned.getNodeCount());
            for(int i=0;i<planned.getNodeCount();i++){
                Node node=planned.getNode(i);
                if(node.type!=PathType.WALKABLE||node.costMalus!=0||node.y!=end.getY())return planned;
                points.add(node.asBlockPos());
            }
            if(routes.size()>=128)routes.remove(routes.keySet().iterator().next());
            routes.put(key,new Trail(now,List.copyOf(points)));
        }
        return planned;
    }
    static boolean fresh(long age){return age>=0&&age<=6;}
    private boolean clear(PathNavigationRegion region,Mob mob,List<BlockPos> points,int start){
        var last=points.get(start);
        var context=new PathfindingContext(region,mob);
        for(int i=start;i<points.size();i++){
            var next=points.get(i);
            int x=next.getX(),y=next.getY(),z=next.getZ();
            if(!safe(context,mob,next))return false;
            if(x!=last.getX()&&z!=last.getZ()&&(!safe(context,mob,new BlockPos(x,y,last.getZ()))
                    ||!safe(context,mob,new BlockPos(last.getX(),y,z))))return false;
            last=next;
        }
        return true;
    }
    private boolean safe(PathfindingContext context,Mob mob,BlockPos p){
        var region=context.level();
        return mob.level().hasChunkAt(p)&&mob.level().getWorldBorder().isWithinBounds(p)
                &&mob.isWithinRestriction(p)&&region.getBlockState(p).isAir()&&region.getBlockState(p.above()).isAir()
                &&region.getBlockState(p.below()).isCollisionShapeFullBlock(region,p.below())
                &&walk.getPathTypeOfMob(context,p.getX(),p.getY(),p.getZ(),mob)==PathType.WALKABLE;
    }
    static Path copy(List<BlockPos> pts,int from,BlockPos end){
        var nodes=new ArrayList<Node>(pts.size()-from);
        for(int i=from;i<pts.size();i++){
            var pos=pts.get(i);
            var node=new Node(pos.getX(),pos.getY(),pos.getZ());
            node.type=PathType.WALKABLE;
            nodes.add(node);
        }
        return new Path(nodes,end.immutable(),true);
    }
}
