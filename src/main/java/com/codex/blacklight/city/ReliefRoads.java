package com.codex.blacklight.city;

import java.util.*;
import net.minecraft.core.BlockPos;

/** Multi-source road distance starts only at connected city-edge streets. No chunk tickets. */
final class ReliefRoads {
    private static final int W=FutianMap.WIDTH/4,H=FutianMap.DEPTH/4;
    private static final int[] parent=build();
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
        try(var in=ReliefRoads.class.getResourceAsStream("/data/blacklight/city/relief_roads.bin")){
            byte[] roads=in.readAllBytes();if(roads.length!=tree.length)throw new IllegalStateException("Futian road dimensions");
            var queue=new ArrayDeque<Integer>();
            for(int i=0;i<roads.length;i++)if(roads[i]!=0&&(i%W==0||i%W==W-1||i/W==0||i/W==H-1)){tree[i]=i;queue.add(i);}
            while(!queue.isEmpty()){
                int p=queue.remove();for(int n:new int[]{p-1,p+1,p-W,p+W})if(n>=0&&n<tree.length&&Math.abs(n%W-p%W)<=1&&roads[n]!=0&&tree[n]<0){tree[n]=p;queue.add(n);}
            }
        }catch(java.io.IOException e){throw new IllegalStateException(e);}return tree;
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
    static List<BlockPos> bypass(BlockPos from,BlockPos to,BlockPos blocked,MilitaryCampaignData d){int tile=(blocked.getZ()/4)*W+blocked.getX()/4;
        return between(from,to,i->i!=tile&&!d.occupied(tile(i)));}
    static List<BlockPos> to(BlockPos post){
        if(!FutianMap.inside(post.getX(),post.getZ()))return List.of();
        int end=nearest(post);if(end<0)return List.of();var path=new ArrayList<BlockPos>();
        for(int i=end;;i=parent[i]){path.add(new BlockPos(i%W*4+2,64,i/W*4+2));if(parent[i]==i)break;}
        Collections.reverse(path);return List.copyOf(path);
    }
}
