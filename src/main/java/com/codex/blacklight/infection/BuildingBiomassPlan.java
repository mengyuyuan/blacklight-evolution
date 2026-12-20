package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.BuildingBiomassField.*;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;

/** Only paths and real support coordinates are saved. Cell and mesh caches have fixed budgets. */
public final class BuildingBiomassPlan {
    public static final int CELL_LIMIT = 32768;
    public static final int MAX_STEMS = 16;
    private static final int[] FACADE_DX = {0, -1, 1, -2, 2};
    private static final int[] STREET_DYS = {0, -1, -2, 1, -3, 2, -4, 3, -5, -6, 4};
    private static final int[] NEIGHBOUR_LATERAL_MULTS = {0, 4, -4, 8, -8, 12, -12};
    private static final int[] NEIGHBOUR_DYS = {0, -2, 2, -4, 4, -6, 6};
    private static final double[] BUTTRESS_FRACS = {.44, .62, .78, .34};
    public final List<Stem> stems;
    public final List<BlockPos> supports;
    private List<Cell> cells;
    public BuildingBiomassPlan(List<Stem> stems,List<BlockPos> supports) {
        if(stems.isEmpty()||stems.size()>MAX_STEMS||stems.size()!=supports.size())throw new IllegalArgumentException("Invalid biomass path count");
        this.stems=List.copyOf(stems);this.supports=List.copyOf(supports);
    }
    public List<Cell> cells() { if(cells==null)cells=BuildingBiomassField.cells(stems,CELL_LIMIT);return cells; }
    private static boolean support(ServerLevel l,BlockPos p,Direction face) {
        if(!l.hasChunkAt(p)||l.isOutsideBuildHeight(p))return false;
        var state=l.getBlockState(p);
        return !state.hasBlockEntity()&&state.getFluidState().isEmpty()&&state.isFaceSturdy(l,p,face)&&!TerrainWards.protects(l,p);
    }
    private static boolean hasFacadeRow(ServerLevel l,BlockPos origin,Direction normal,Direction side,int y,int inward) {
        int bx=origin.getX()-normal.getStepX()*(1+inward),by=origin.getY()+y,bz=origin.getZ()-normal.getStepZ()*(1+inward);
        var p=new BlockPos.MutableBlockPos();
        for(int dx:FACADE_DX) {
            p.set(bx+side.getStepX()*dx,by,bz+side.getStepZ()*dx);
            if(support(l,p,normal))return true;
        }
        return false;
    }
    private static int depthAt(int[] inwardAt,int y) {
        if(y<=0)return 0;
        return y<inwardAt.length?inwardAt[y]:inwardAt[inwardAt.length-1];
    }
    private static BlockPos anchor(ServerLevel l,BlockPos origin,Direction normal,Direction side,int width,int height,int depth) {
        var p=new BlockPos.MutableBlockPos();
        for(int di=0;di<5;di++) {
            int d=switch(di){case 0->depth;case 1->Math.max(0,depth-1);case 2->depth+1;case 3->depth+2;default->Math.max(0,depth-2);};
            int bx=origin.getX()-normal.getStepX()*(1+d)+side.getStepX()*width;
            int bz=origin.getZ()-normal.getStepZ()*(1+d)+side.getStepZ()*width;
            for(int down=0;down<7;down++){
                int by=origin.getY()+Math.max(2,height-down);
                for(int dx:FACADE_DX) {
                    p.set(bx+side.getStepX()*dx,by,bz+side.getStepZ()*dx);
                    if(support(l,p,normal))return p.immutable();
                }
            }
        }
        return null;
    }
    private static BlockPos streetFoundation(ServerLevel l,BlockPos origin,Direction normal,Direction side,int minDist,int maxDist,int sign,long seed,int idx) {
        int startLat=(int)(TissueGrowth.sample(seed,190+idx)*4);
        var cand=new BlockPos.MutableBlockPos();
        var above=new BlockPos.MutableBlockPos();
        for(int dist=minDist;dist<=maxDist;dist+=2) {
            for(int latStep=0;latStep<=12;latStep+=3) {
                int lateral=sign*(startLat+4+latStep);
                int bx=origin.getX()+normal.getStepX()*dist+side.getStepX()*lateral;
                int bz=origin.getZ()+normal.getStepZ()*dist+side.getStepZ()*lateral;
                for(int dy:STREET_DYS) {
                    cand.set(bx,origin.getY()+dy,bz);
                    above.set(bx,origin.getY()+dy+1,bz);
                    if(support(l,cand,Direction.UP)&&!l.getBlockState(above).isFaceSturdy(l,above,Direction.UP)) {
                        return cand.immutable();
                    }
                }
            }
        }
        return null;
    }
    private static BlockPos neighbourAnchor(ServerLevel l,BlockPos origin,Direction normal,Direction side,int minH,int maxH,long seed,int keyOffset) {
        // Search already-loaded facades across a street at mid and upper skyscraper elevations.
        int lo=Math.max(6,minH),hi=Math.max(lo,maxH);
        int height=lo+(int)((hi-lo)*TissueGrowth.sample(seed,140+keyOffset));
        int hand=TissueGrowth.sample(seed,141+keyOffset)<.5?-1:1;
        int maxDist=Math.min(44,Math.max(10,BuildingInfectionConfig.value(BuildingInfectionConfig.RADIUS)-4));
        var opp=normal.getOpposite();
        var p=new BlockPos.MutableBlockPos();
        var adj=new BlockPos.MutableBlockPos();
        for(int distance=8;distance<=maxDist;distance++)
            for(int mult:NEIGHBOUR_LATERAL_MULTS){
                int lateral=hand*mult;
                int bx=origin.getX()+normal.getStepX()*distance+side.getStepX()*lateral;
                int bz=origin.getZ()+normal.getStepZ()*distance+side.getStepZ()*lateral;
                for(int dy:NEIGHBOUR_DYS) {
                    int by=origin.getY()+Math.max(4,height+dy);
                    p.set(bx,by,bz);
                    if(!support(l,p,opp))continue;
                    adj.set(bx,by+1,bz);
                    if(!support(l,adj,opp))continue;
                    adj.set(bx,by-1,bz);
                    if(support(l,adj,opp))return p.immutable();
                }
            }
        return null;
    }
    public static BuildingBiomassPlan find(ServerLevel l,BlockPos origin,Direction normal) {
        return find(l, origin, normal, origin.asLong() ^ l.getSeed());
    }
    /** Build a site plan from its deterministic seed and the actual supporting terrain. */
    public static BuildingBiomassPlan find(ServerLevel l,BlockPos origin,Direction normal,long seed) {
        if(!support(l,origin.relative(normal.getOpposite()),normal))return null;
        Direction side=normal.getClockWise();
        int maxHeight=Math.min(252,Math.max(16,BuildingInfectionConfig.value(BuildingInfectionConfig.HEIGHT)-3));
        int[] inwardAt=new int[maxHeight+4];
        List<int[]> setbacks=new ArrayList<>();
        int inward=0,top=0,missStreak=0;
        for(int y=3;y<=maxHeight;y++) {
            inwardAt[y]=inward;
            if(hasFacadeRow(l,origin,normal,side,y,inward)) {
                top=y;missStreak=0;
            } else {
                missStreak++;
                if(missStreak>=3) {
                    boolean foundStep=false;
                    for(int nextIn=inward+1;nextIn<=Math.min(10,inward+6);nextIn++) {
                        if(hasFacadeRow(l,origin,normal,side,y,nextIn)) {
                            inward=nextIn;
                            inwardAt[y]=inward;
                            setbacks.add(new int[]{y,inward});
                            top=y;
                            missStreak=0;
                            foundStep=true;
                            break;
                        }
                    }
                    if(!foundStep&&missStreak>12)break;
                }
            }
        }
        if(top<8)return null;
        var n=new Point(normal.getStepX(),0,normal.getStepZ());var s=new Point(side.getStepX(),0,side.getStepZ());
        var root=new Point(.5,-.35,.5).add(n.mul(.75));
        var stems=new ArrayList<Stem>();var supports=new ArrayList<BlockPos>();
        int anatomy=(int)(TissueGrowth.sample(seed,21)*4);
        int count=top<16?1:anatomy==0?1:anatomy==3?3:2;
        int handed=TissueGrowth.sample(seed,22)<.5?-1:1;
        int primary=-1;
        for(int index=0;index<count;index++) {
            int key=40+index*13;
            int sign=count==1?handed:index==0?-1:index==1?1:handed;
            int width=count==1?handed*(2+(int)(TissueGrowth.sample(seed,key)*4))
                    :index==2?0:sign*(4+(int)(TissueGrowth.sample(seed,key)*4));
            int reach=Math.max(8,(int)(top*(.80+.18*TissueGrowth.sample(seed,key+1))));
            var end=anchor(l,origin,normal,side,width,reach,depthAt(inwardAt,reach));
            if(end==null&&reach>14)end=anchor(l,origin,normal,side,0,reach,depthAt(inwardAt,reach));
            if(end==null)continue;
            var tip=new Point(end.getX()-origin.getX()+.5,end.getY()-origin.getY()+.5,end.getZ()-origin.getZ()+.5).add(n.mul(.8));
            double bow=2.6+Math.min(120,top)*.055+TissueGrowth.sample(seed,key+2)*2.5;
            double waist=(anatomy==2?.68:.43)+TissueGrowth.sample(seed,key+3)*.17;
            var p1=root.add(s.mul(sign*(1.3+TissueGrowth.sample(seed,key+4)*1.7))).add(n.mul(bow*.48)).add(new Point(0,reach*.17,0));
            var p2=root.add(s.mul(width*waist+handed*TissueGrowth.sample(seed,key+5))).add(n.mul(bow)).add(new Point(0,reach*(.40+.14*TissueGrowth.sample(seed,key+6)),0));
            var p3=tip.add(n.mul(bow*.48)).add(s.mul(-sign*(.6+TissueGrowth.sample(seed,key+7)*1.6))).add(new Point(0,-reach*.19,0));
            var trunkPts=new ArrayList<Point>();
            trunkPts.add(root);trunkPts.add(p1);
            if(setbacks.isEmpty()) {
                trunkPts.add(p2);
            } else {
                for(int[] sb:setbacks) {
                    if(sb[0]<reach-4&&trunkPts.size()<14) {
                        trunkPts.add(new Point(.5+(width*waist+sign)*.35,sb[0],.5).add(n.mul(-sb[1]+1.35)));
                    }
                }
                trunkPts.add(p2);
            }
            trunkPts.add(p3);trunkPts.add(tip);
            double radius=Math.min(4.2,Math.clamp(1.6+top*.025,1.7,3.8)*(.85+.30*TissueGrowth.sample(seed,key+8))*(count==1?1.15:1));
            int parent=stems.size();
            if(primary<0)primary=parent;
            stems.add(new Stem(trunkPts,radius,radius*(.48+.18*TissueGrowth.sample(seed,key+9)),700+index*330,8200+(int)(TissueGrowth.sample(seed,key+10)*1600),-1));
            supports.add(end.immutable());
            int midH=Math.max(5,(int)(top*(.36+.25*TissueGrowth.sample(seed,key+12))));
            var branchEnd=anchor(l,origin,normal,side,width+sign*(3+(int)(TissueGrowth.sample(seed,key+11)*4)),midH,depthAt(inwardAt,midH));
            if(branchEnd!=null&&stems.size()<MAX_STEMS-6) {
                var btip=new Point(branchEnd.getX()-origin.getX()+.5,branchEnd.getY()-origin.getY()+.5,branchEnd.getZ()-origin.getZ()+.5).add(n.mul(.6));
                stems.add(new Stem(List.of(p2,p2.lerp(btip,.5).add(n.mul(1.3)),btip),radius*.45,.55,5400+index*450,4800,parent));
                supports.add(branchEnd.immutable());
            }
        }
        if(stems.isEmpty())return null;

        // Late-game Skyscraper-Supporting Mega-Buttresses: heavy arched structural columns rising from the street to brace upper walls.
        int apexStage=com.codex.blacklight.apex.ApexWorldData.get(l).stage();
        if(top>=20&&BuildingInfectionConfig.value(BuildingInfectionConfig.MEGA_BUTTRESS)) {
            int buttressGoal=(apexStage>=3||top>=48)?4:(apexStage>=1||top>=28)?2:0;
            int baseDelay=apexStage>=3?1800:5000;
            for(int bIdx=0;bIdx<buttressGoal&&stems.size()<MAX_STEMS;bIdx++) {
                int bSign=(bIdx&1)==0?-1:1;
                var groundBase=streetFoundation(l,origin,normal,side,9,22,bSign,seed,bIdx);
                if(groundBase==null)continue;
                int braceY=Math.clamp((int)(top*BUTTRESS_FRACS[bIdx]),10,Math.max(10,top-2));
                var wallBrace=anchor(l,origin,normal,side,bSign*(2+bIdx),braceY,depthAt(inwardAt,braceY));
                if(wallBrace==null)wallBrace=anchor(l,origin,normal,side,0,braceY,depthAt(inwardAt,braceY));
                if(wallBrace==null)continue;
                var bPt=new Point(groundBase.getX()-origin.getX()+.5,groundBase.getY()-origin.getY()+.35,groundBase.getZ()-origin.getZ()+.5);
                var wPt=new Point(wallBrace.getX()-origin.getX()+.5,wallBrace.getY()-origin.getY()+.5,wallBrace.getZ()-origin.getZ()+.5).add(n.mul(.75));
                var rootFlare=bPt.lerp(wPt,.12).add(new Point(0,2.2,0));
                var midArch=bPt.lerp(wPt,.52).add(n.mul(2.4)).add(new Point(0,-Math.min(3.0,top*.03),0));
                var shoulder=bPt.lerp(wPt,.85).add(n.mul(.85));
                double bRadius=Math.min(4.8,2.9+Math.min(120,top)*.015+TissueGrowth.sample(seed,200+bIdx)*.55);
                stems.add(new Stem(List.of(bPt,rootFlare,midArch,shoulder,wPt),bRadius,bRadius*.58,
                        baseDelay+bIdx*750,7400+bIdx*450,-1));
                supports.add(groundBase.immutable());
            }
        }

        // Mid-tier & High-altitude inter-building flesh arches bridging across streets.
        var midNeighbour=neighbourAnchor(l,origin,normal,side,Math.max(6,(int)(top*.36)),Math.min(70,top),seed,0);
        if(midNeighbour!=null&&stems.size()<MAX_STEMS) {
            var from=stems.get(primary).points().get(Math.min(2,stems.get(primary).points().size()-1));
            var to=new Point(midNeighbour.getX()-origin.getX()+.5,midNeighbour.getY()-origin.getY()+.5,midNeighbour.getZ()-origin.getZ()+.5).add(n.mul(-.6));
            double span=to.sub(from).length(),sag=Math.min(5,span*.16);
            var ap1=from.lerp(to,.33).add(new Point(0,-sag,0));
            var ap2=from.lerp(to,.69).add(new Point(0,-sag*.85,0));
            double archRadius=1.85+TissueGrowth.sample(seed,142)*.75;
            stems.add(new Stem(List.of(from,ap1,ap2,to),archRadius,archRadius*.80,5200,5600,primary));
            supports.add(midNeighbour.immutable());
        }
        if(top>=48&&stems.size()<MAX_STEMS) {
            var highNeighbour=neighbourAnchor(l,origin,normal,side,Math.max(46,(int)(top*.62)),Math.min(148,top-2),seed,10);
            if(highNeighbour!=null) {
                var primPts=stems.get(primary).points();
                var from=primPts.get(Math.max(1,primPts.size()-2));
                var to=new Point(highNeighbour.getX()-origin.getX()+.5,highNeighbour.getY()-origin.getY()+.5,highNeighbour.getZ()-origin.getZ()+.5).add(n.mul(-.7));
                double span=to.sub(from).length(),lift=Math.min(4.5,span*.14);
                var hp1=from.lerp(to,.32).add(new Point(0,lift,0));
                var hp2=from.lerp(to,.68).add(new Point(0,lift*.9,0));
                double highR=2.45+TissueGrowth.sample(seed,160)*.95;
                stems.add(new Stem(List.of(from,hp1,hp2,to),highR,highR*.85,6400,6200,primary));
                supports.add(highNeighbour.immutable());
            }
        }

        // Roof crown claw gripping over the skyscraper parapet.
        if(top>=24&&stems.size()<MAX_STEMS) {
            int roofDepth=depthAt(inwardAt,top);
            var roofRim=origin.relative(normal.getOpposite(),2+roofDepth).above(top);
            if(support(l,roofRim,Direction.UP)) {
                var primPts=stems.get(primary).points();
                var from=primPts.get(Math.max(1,primPts.size()-2));
                var to=new Point(roofRim.getX()-origin.getX()+.5,roofRim.getY()-origin.getY()+1.1,roofRim.getZ()-origin.getZ()+.5);
                var over=from.lerp(to,.5).add(n.mul(1.8)).add(new Point(0,2.5,0));
                stems.add(new Stem(List.of(from,over,to),2.05,1.1,4600,5200,primary));
                supports.add(roofRim.immutable());
            }
        }

        // Ground root tendrils beside facade.
        for(int index=0;index<2&&stems.size()<MAX_STEMS;index++) {
            int sign=index==0?-1:1;
            var foot=origin.relative(side,sign*(4+(int)(TissueGrowth.sample(seed,100+index)*4)))
                    .relative(normal,4+(int)(TissueGrowth.sample(seed,110+index)*4)).below();
            if(!support(l,foot,Direction.UP))continue;
            var tip=new Point(foot.getX()-origin.getX()+.5,foot.getY()-origin.getY()+1.1,foot.getZ()-origin.getZ()+.5);
            stems.add(new Stem(List.of(root,root.lerp(tip,.5).add(new Point(0,.7,0)),tip),1.45,.65,200,5400,primary));supports.add(foot.immutable());
        }

        while(!stems.isEmpty()) {
            var plan=new BuildingBiomassPlan(stems,supports);
            try { plan.cells(); return plan; }
            catch(IllegalArgumentException tooLarge) {
                if(stems.size()<=1)return null;
                int drop=stems.size()-1;
                stems.remove(drop);
                supports.remove(drop);
            }
        }
        return null;
    }
    public int disabled(ServerLevel l,int previous) {
        int disabled=previous;
        for(int i=0;i<stems.size();i++) {
            var p=supports.get(i);
            if(l.hasChunkAt(p)) {
                var s=l.getBlockState(p);
                if(s.isAir()||!s.getFluidState().isEmpty()||s.getCollisionShape(l,p).isEmpty())disabled|=1<<i;
            }
            int parent=stems.get(i).parent();if(parent>=0&&(disabled&(1<<parent))!=0)disabled|=1<<i;
        }
        return disabled;
    }
    public CompoundTag save() {
        var tag=new CompoundTag();var list=new ListTag();
        for(int i=0;i<stems.size();i++) {
            var stem=stems.get(i);var n=new CompoundTag();var points=new ListTag();
            for(var point:stem.points()) {var p=new CompoundTag();p.putDouble("x",point.x());p.putDouble("y",point.y());p.putDouble("z",point.z());points.add(p);}
            n.put("points",points);n.putDouble("radius",stem.radius());n.putDouble("tip",stem.tip());n.putInt("delay",stem.delay());n.putInt("duration",stem.duration());n.putInt("parent",stem.parent());n.putLong("support",supports.get(i).asLong());list.add(n);
        }
        tag.put("stems",list);return tag;
    }
    public static BuildingBiomassPlan load(CompoundTag tag) {
        var list=tag.getList("stems",Tag.TAG_COMPOUND);if(list.isEmpty()||list.size()>MAX_STEMS)return null;
        var stems=new ArrayList<Stem>();var supports=new ArrayList<BlockPos>();
        for(int i=0;i<list.size();i++) {
            var n=list.getCompound(i);var source=n.getList("points",Tag.TAG_COMPOUND);if(source.size()<2||source.size()>24)return null;
            var points=new ArrayList<Point>();
            for(int k=0;k<source.size();k++) {var p=source.getCompound(k);double x=p.getDouble("x"),y=p.getDouble("y"),z=p.getDouble("z");if(!Double.isFinite(x+y+z)||Math.max(Math.max(Math.abs(x),Math.abs(z)),Math.abs(y))>300)return null;points.add(new Point(x,y,z));}
            double radius=n.getDouble("radius"),tip=n.getDouble("tip");int parent=n.getInt("parent"),duration=n.getInt("duration"),delay=n.getInt("delay");
            if(!Double.isFinite(radius+tip)||radius<=0||radius>6.5||tip<=0||tip>6.5||parent>=i||parent< -1||duration<1||duration>36000||delay<0||delay>36000)return null;
            stems.add(new Stem(points,radius,tip,delay,duration,parent));supports.add(BlockPos.of(n.getLong("support")));
        }
        var plan=new BuildingBiomassPlan(stems,supports);
        try { plan.cells(); return plan; }
        catch (IllegalArgumentException oversized) { return null; }
    }
}
