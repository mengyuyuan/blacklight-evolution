package com.codex.blacklight.city;

import java.util.*;
import net.minecraft.core.BlockPos;

/** Multi-source road distance starts only at connected city-edge streets. No chunk tickets. */
public final class ReliefRoads {
    public static final int W=FutianMap.WIDTH/4,H=FutianMap.DEPTH/4;
    private static final byte[] bakedRoads=loadRawRoads();
    private static final int[] parent=build();
    static byte[] rawRoads(){return bakedRoads;}
    static boolean connectedRoad(int idx){return idx>=0&&idx<parent.length&&parent[idx]>=0;}
    /** Snaps any inside-Futian coordinate to its nearest connected ReliefRoads street tile (Y=65). */
    static BlockPos nearestRoadPos(BlockPos near){
        if(near==null)return null;
        int idx=nearest(near);
        if(idx<0)return near;
        return new BlockPos((idx%W)*4+2,65,(idx/W)*4+2);
    }
    private static byte[] loadRawRoads(){
        try(var in=ReliefRoads.class.getResourceAsStream("/data/blacklight/city/relief_roads.bin")){
            if(in==null)throw new IllegalStateException("Missing Futian road map");
            byte[] roads=in.readAllBytes();
            if(roads.length!=W*H)throw new IllegalStateException("Futian road dimensions");
            return roads;
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
    static net.minecraft.core.Direction.Axis roadAxis(BlockPos pos){
        int idx=nearest(pos);
        if(idx<0||bakedRoads==null)return net.minecraft.core.Direction.Axis.Z;
        int rx=idx%W,rz=idx/W,spanX=0,spanZ=0;
        for(int d=-3;d<=3;d++){
            if(d==0)continue;
            if(rx+d>=0&&rx+d<W&&bakedRoads[rz*W+(rx+d)]!=0)spanX++;
            if(rz+d>=0&&rz+d<H&&bakedRoads[(rz+d)*W+rx]!=0)spanZ++;
        }
        return spanX>spanZ?net.minecraft.core.Direction.Axis.X:net.minecraft.core.Direction.Axis.Z;
    }
    static BlockPos nextStep(BlockPos from,BlockPos to,int lookaheadBlocks){
        if(from==null||to==null)return null;
        if(from.getY()<58||from.getY()>76||to.getY()<58||to.getY()>76)return null;
        if(from.distSqr(to)<36*36)return null;
        if(!FutianMap.inside(from.getX(),from.getZ())||!FutianMap.inside(to.getX(),to.getZ()))return null;
        var path=between(from,to);
        if(path.size()<=1)return null;
        int targetSteps=Math.max(1,lookaheadBlocks/4);
        int idx=Math.min(path.size()-1,targetSteps);
        BlockPos raw=path.get(idx);
        BlockPos step=new BlockPos(raw.getX(),from.getY(),raw.getZ());
        if(step.distSqr(to)>=from.distSqr(to)||step.distSqr(from)<6*6)return null;
        return step;
    }
    private static final class ServiceAreas {
        // Gameplay service hubs. Assign streets by reachable road distance, with stable ties.
        static final int[][] HUBS={{670,820},{1024,860},{303,149},{447,239},{256,858},{1280,960}};
        static final byte[] BY_ROAD=buildAreas();
        static byte[] buildAreas(){
            var areas=new byte[W*H];var queue=new ArrayDeque<Integer>();
            for(int i=0;i<HUBS.length;i++){
                int k=nearest(new BlockPos(HUBS[i][0],64,HUBS[i][1]));
                if(k>=0&&areas[k]==0){areas[k]=(byte)(i+1);queue.addLast(k);}
            }
            while(!queue.isEmpty()){
                int k=queue.removeFirst();
                for(int n:new int[]{k-1,k+1,k-W,k+W})if(n>=0&&n<areas.length&&Math.abs(n%W-k%W)<=1&&parent[n]>=0&&areas[n]==0){
                    areas[n]=areas[k];queue.addLast(n);
                }
            }
            return areas;
        }
    }
    static int community(BlockPos p){
        int road=nearest(p);
        return road<0?0:ServiceAreas.BY_ROAD[road];
    }
    private static int[] build(){
        var tree=new int[W*H];Arrays.fill(tree,-1);
        byte[] roads=bakedRoads;
        var queue=new ArrayDeque<Integer>();
        for(int i=0;i<roads.length;i++)if(roads[i]!=0&&(i%W==0||i%W==W-1||i/W==0||i/W==H-1)){tree[i]=i;queue.add(i);}
        while(!queue.isEmpty()){
            int p=queue.remove();for(int n:new int[]{p-1,p+1,p-W,p+W})if(n>=0&&n<tree.length&&Math.abs(n%W-p%W)<=1&&roads[n]!=0&&tree[n]<0){tree[n]=p;queue.add(n);}
        }
        return tree;
    }
    private static int nearest(BlockPos post){
        // A body occupying an edge street can stand just outside the baked rectangle.
        if(post.getX()< -96||post.getZ()< -96||post.getX()>FutianMap.WIDTH+96||post.getZ()>FutianMap.DEPTH+96)return -1;
        int end=-1,best=96*96;
        for(int z=Math.max(0,post.getZ()/4-24);z<=Math.min(H-1,post.getZ()/4+24);z++)for(int x=Math.max(0,post.getX()/4-24);x<=Math.min(W-1,post.getX()/4+24);x++){
            int dx=x*4+2-post.getX(),dz=z*4+2-post.getZ(),cost=dx*dx+dz*dz;
            if(cost<best&&parent[z*W+x]>=0){best=cost;end=z*W+x;}
        }
        return end;
    }
    static BlockPos tile(int i){return new BlockPos(i%W*4+2,64,i/W*4+2);}
    static BlockPos boarding(long cell){var center=new BlockPos(net.minecraft.world.level.ChunkPos.getX(cell)*256+128,64,net.minecraft.world.level.ChunkPos.getZ(cell)*256+128);int i=nearest(center);if(i<0)return null;var gate=tile(i);return DistrictTerritory.cell(gate)==cell?gate:null;}
    static List<BlockPos> between(BlockPos from,BlockPos to){
        return between(from,to,null);
    }
    static List<BlockPos> between(BlockPos from,BlockPos to,java.util.function.IntPredicate allowed){
        int start=nearest(from),end=nearest(to);if(start<0||end<0)return List.of();
        var prev=new int[parent.length];Arrays.fill(prev,-1);var queue=new ArrayDeque<Integer>();prev[start]=start;queue.add(start);
        while(!queue.isEmpty()&&prev[end]<0){int p=queue.removeFirst();for(int n:new int[]{p-1,p+1,p-W,p+W}){
            if(n<0||n>=parent.length||Math.abs(p%W-n%W)>1||parent[n]<0||prev[n]>=0||allowed!=null&&!allowed.test(n))continue;
            prev[n]=p;queue.addLast(n);
        }}if(prev[end]<0)return List.of();var path=new ArrayList<BlockPos>();
        for(int i=end;;i=prev[i]){path.add(tile(i));if(i==start)break;}Collections.reverse(path);return List.copyOf(path);
    }
    /** Danger-weighted Dijkstra pathing along connected Futian roads so logistics convoys reroute around ambush zones. */
    public static List<BlockPos> weightedBetween(BlockPos from,BlockPos to,java.util.function.IntUnaryOperator extraCost){
        if(from==null||to==null)return List.of();
        int start=nearest(from),end=nearest(to);if(start<0||end<0)return List.of();
        if(start==end)return List.of(tile(start));
        int nTiles=parent.length;
        int[] dist=new int[nTiles];int[] prev=new int[nTiles];
        Arrays.fill(dist,Integer.MAX_VALUE);Arrays.fill(prev,-1);
        dist[start]=0;prev[start]=start;
        PriorityQueue<long[]> pq=new PriorityQueue<>(Comparator.comparingLong(a->a[0]));
        pq.add(new long[]{0L,start});
        int expanded=0;
        while(!pq.isEmpty()&&expanded<120000){
            long[] cur=pq.poll();int u=(int)cur[1];int d=(int)cur[0];
            if(d>dist[u])continue;
            expanded++;
            if(u==end)break;
            int ux=u%W;
            for(int dir=0;dir<4;dir++){
                int v=dir==0?u-1:dir==1?u+1:dir==2?u-W:u+W;
                if(v<0||v>=nTiles||Math.abs(ux-v%W)>1||parent[v]<0)continue;
                int extra=extraCost!=null?Math.max(0,Math.min(4096,extraCost.applyAsInt(v))):0;
                int step=1+extra;
                int nd=d>Integer.MAX_VALUE-step?Integer.MAX_VALUE:d+step;
                if(nd<dist[v]){dist[v]=nd;prev[v]=u;pq.add(new long[]{nd,v});}
            }
        }
        if(prev[end]<0)return between(from,to);
        var path=new ArrayList<BlockPos>();
        for(int i=end;;i=prev[i]){path.add(tile(i));if(i==start)break;}
        Collections.reverse(path);return List.copyOf(path);
    }
    static List<BlockPos> bypass(BlockPos from,BlockPos to,BlockPos blocked,MilitaryCampaignData d){int tile=(blocked.getZ()/4)*W+blocked.getX()/4;
        return between(from,to,i->i!=tile&&!d.occupied(tile(i)));}
    static List<BlockPos> to(BlockPos post){
        if(!FutianMap.inside(post.getX(),post.getZ()))return List.of();
        int end=nearest(post);if(end<0)return List.of();var path=new ArrayList<BlockPos>();
        for(int i=end;;i=parent[i]){path.add(new BlockPos(i%W*4+2,64,i/W*4+2));if(parent[i]==i)break;}
        Collections.reverse(path);return List.copyOf(path);
    }
}
