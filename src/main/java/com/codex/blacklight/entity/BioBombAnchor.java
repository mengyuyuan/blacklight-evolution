package com.codex.blacklight.entity;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A contact on the first solid face reached from the hub. IDs survive removal of neighbouring anchors. */
public record BioBombAnchor(int id, BlockPos block, Direction face, Vec3 point) {
    public static final int LIMIT = 18;
    public static final int ID_COUNT = 72;
    public static final int RESIDUE_TICKS = 32;
    public boolean wall() {
        return face.getAxis() != Direction.Axis.Y;
    }

    public Vec3 normal() {
        return Vec3.atLowerCornerOf(face.getNormal());
    }

    private static BlockHitResult trace(ServerLevel level, TendrilWebEntity web, Vec3 to) {
        Vec3 start = web.position();
        BlockPos lo = BlockPos.containing(Math.min(start.x,to.x), Math.min(start.y,to.y), Math.min(start.z,to.z));
        BlockPos hi = BlockPos.containing(Math.max(start.x,to.x), Math.max(start.y,to.y), Math.max(start.z,to.z));
        if (!level.hasChunksAt(lo,hi)) return null;
        return level.clip(new ClipContext(start, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, web));
    }

    static boolean clear(ServerLevel level, TendrilWebEntity web, Vec3 target) {
        BlockHitResult hit = trace(level,web,target);
        return hit != null && hit.getType() == HitResult.Type.MISS;
    }

    boolean intact(ServerLevel level, TendrilWebEntity web) {
        if (!level.isLoaded(block)) return false;
        Vec3 inward = point.subtract(web.position()).normalize();
        BlockHitResult hit = trace(level,web,point.add(inward.scale(.045)));
        return hit != null && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(block)
                && hit.getDirection() == face && hit.getLocation().distanceToSqr(point) < 1.e-6;
    }

    private static void probe(List<BioBombAnchor> candidates, ServerLevel level, TendrilWebEntity web,
                              int id, double angle, double rise) {
        Vec3 dir = new Vec3(Math.cos(angle),rise,Math.sin(angle)).normalize();
        BlockHitResult hit = trace(level,web,web.position().add(dir.scale(web.webRadius())));
        if (hit == null || hit.getType() != HitResult.Type.BLOCK || hit.isInside()) return;
        Vec3 p = hit.getLocation();
        double d = web.position().distanceToSqr(p);
        if (d < .36 || d > web.webRadius()*web.webRadius()+1.e-6) return;
        var contact = new BioBombAnchor(id,hit.getBlockPos().immutable(),hit.getDirection(),p);
        if (contact.normal().dot(dir) < -.08) candidates.add(contact);
    }

    static List<BioBombAnchor> find(ServerLevel level,TendrilWebEntity web) {
        List<BioBombAnchor> candidates = new ArrayList<>();
        double phase = (web.getUUID().getLeastSignificantBits() & 255) * Math.PI / 128;
        // Alternate slopes around a full turn. A nearby wall should win over a floor behind it.
        for (int i=0; i<24; i++) {
            double bearing = phase + Math.PI*i/12;
            probe(candidates,level,web,i,bearing,.10+.15*Math.sin(i*1.7));
            probe(candidates,level,web,24+i,bearing+.11,.48+.42*((i*7)%5)/4.0);
        }
        for (int i=0;i<12;i++) {
            double bearing=phase+Math.PI*i/6;
            probe(candidates,level,web,48+i,bearing,-.14-.11*(i%3));
            if ((i&1)==0) probe(candidates,level,web,60+i,bearing+.25,1.62);
        }
        List<BioBombAnchor> selected = new ArrayList<>(LIMIT);
        int tier=web.webTier();
        choose(candidates,selected,switch(tier){ case 0->3; case 1->5; case 2->9; default->10; },0);
        choose(candidates,selected,tier<2?1:2,1);
        choose(candidates,selected,switch(tier){ case 0->2; case 1->3; case 2->5; default->6; },2);
        return List.copyOf(selected);
    }

    // Farthest-point sampling distributes contacts across walls instead of filling the first corner.
    static void choose(List<BioBombAnchor> pool, List<BioBombAnchor> chosen, int count, int kind) {
        for (int i=0;i<count;i++) {
            double best=.52;
            BioBombAnchor candidate=null;
            for (var c:pool) {
                if ((c.wall()?0:c.face==Direction.DOWN?1:2)!=kind) continue;
                double score=1024;
                for (var old:chosen) {
                    double separation = old.point.distanceToSqr(c.point);
                    if (old.block.equals(c.block)) separation=0;
                    score=Math.min(score,separation);
                }
                if (score>best) { candidate=c; best=score; }
            }
            if (candidate==null) return;
            chosen.add(candidate);
        }
    }

    // Append homogeneous metadata without commas so readers that only know x,y,z skip it.
    // Face and block position are explicit even when the hit is exactly on an edge.
    void describe(StringBuilder out,BlockPos origin) {
        out.append(':').append(id).append('/').append(face.get3DDataValue())
                .append('/').append(block.getX()-origin.getX()).append('/').append(block.getY()-origin.getY())
                .append('/').append(block.getZ()-origin.getZ());
    }

    static List<BioBombAnchor> decode(String frame,Vec3 origin,List<Vec3> offsets) {
        int first=frame.lastIndexOf(";!");
        int last=frame.lastIndexOf(";@");
        if (first<0 || last<first+4 || !(frame.startsWith(";!A:",first)
                || frame.startsWith(";!R:",first))) return List.of();
        String[] entries=frame.substring(first+4,last).split(":",-1);
        int n=entries.length;
        if (n>LIMIT || n>offsets.size()) return List.of();
        // Weapon hubs follow moving targets. The position packet can arrive a tick apart
        // from the metadata packet, so use the snapshot origin for the fixed wall contacts.
        int ref=frame.lastIndexOf(";#",first);
        if (ref>=0) {
            String[] part=frame.substring(ref+2,first).split("/",-1);
            if (part.length!=3) return List.of();
            try {
                origin=new Vec3(Double.parseDouble(part[0]),Double.parseDouble(part[1]),Double.parseDouble(part[2]));
            } catch (NumberFormatException invalid) {return List.of();}
            if (!Double.isFinite(origin.lengthSqr()) || origin.distanceToSqr(Vec3.ZERO)>2.e15) return List.of();
        }
        var base=BlockPos.containing(origin);
        boolean[] seen = new boolean[ID_COUNT];
        var result=new ArrayList<BioBombAnchor>(n);
        try {
            for (int i=0;i<n;i++) {
                String[] bits=entries[i].split("/",-1);
                if (bits.length!=5) return List.of();
                int id=Integer.parseInt(bits[0]), f=Integer.parseInt(bits[1]);
                if (id<0 || id>=ID_COUNT || seen[id] || f<0 || f>=6) return List.of();
                seen[id]=true;
                var block=base.offset(Integer.parseInt(bits[2]),Integer.parseInt(bits[3]),Integer.parseInt(bits[4]));
                var point=origin.add(offsets.get(offsets.size()-n+i));
                if (!(point.distanceToSqr(Vec3.atCenterOf(block))<3)) return List.of();
                result.add(new BioBombAnchor(id,block,Direction.from3DDataValue(f),point));
            }
        } catch (NumberFormatException malformed) { return List.of(); }
        return List.copyOf(result);
    }
}
