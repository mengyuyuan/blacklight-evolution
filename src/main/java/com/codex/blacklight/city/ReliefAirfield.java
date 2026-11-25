package com.codex.blacklight.city;

import com.codex.blacklight.military.aircraft.WingAircraft;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/** A commissioned shore station can offer one physical unassigned stand. */
public final class ReliefAirfield {
    private ReliefAirfield(){}
    static boolean marked(ServerLevel level,BlockPos p){
        return level.isPositionEntityTicking(p)&&level.getBlockState(p).is(Blocks.LODESTONE)
            &&level.getBlockState(p.below()).is(Blocks.GREEN_CONCRETE)&&level.getBlockState(p.east()).is(Blocks.BARREL);
    }
    static boolean register(ServerLevel l,MilitaryCampaignData d,CommandAccess.Office office,BlockPos at){
        if(office==null||!marked(l,at))return false;
        var posts=d.lines.stream().flatMap(c->c.posts.stream()).toList();
        if(posts.stream().anyMatch(p->p.aircraft.values().stream().anyMatch(pad->pad.distSqr(at)<24*24)
                ||at.equals(p.reliefPad)||p.extraReliefPads.contains(at)))return false;
        var post=posts.stream().filter(p->office.commands(p)&&"air".equals(p.service)&&p.company.commissioned
            &&p.retreat==0&&!d.occupied(p.box)&&p.box.distSqr(at)<112*112
            &&(p.reliefPad==null&&p.reliefPlane==null||p.extraReliefPads.size()<3))
            .min(Comparator.comparingDouble(p->p.box.distSqr(at))).orElse(null);
        if(post==null)return false;
        if(post.reliefPad==null){post.reliefPad=at.immutable();}
        else if(post.reliefPlane==null&&!post.extraReliefPads.contains(at)&&post.extraReliefPads.size()<3){post.extraReliefPads.add(at.immutable());}
        else if(post.extraReliefPads.size()<3){post.extraReliefPads.add(at.immutable());}
        else return false;
        d.setDirty();return true;
    }
    public static BlockPos reserve(ServerLevel l,WingAircraft craft){
        var data=MilitaryCampaignData.get(l);var posts=data.lines.stream().flatMap(c->c.posts.stream()).toList();
        var home=posts.stream().filter(p->p.aircraft.containsKey(craft.getUUID())).findFirst().orElse(null);
        if(home==null||!craft.belongs(home.watch))return null;
        var post=posts.stream().filter(p->p.watch==home.watch&&"air".equals(p.service)&&p.company.commissioned
            &&p.reliefPad!=null&&p.reliefPad.closerToCenterThan(craft.position(),768)&&p.retreat==0&&!data.occupied(p.box)
            &&(p.reliefPlane==null||p.reliefPlane.equals(craft.getUUID()))&&padAvailable(l,craft,p.reliefPad))
            .min(Comparator.comparingDouble(p->p.reliefPad.distToCenterSqr(craft.position()))).orElse(null);
        if(post!=null){post.reliefPlane=craft.getUUID();data.setDirty();return post.reliefPad;}
        for(var p:posts){
            if(p.watch!=home.watch||!"air".equals(p.service)||!p.company.commissioned||p.retreat!=0||data.occupied(p.box))continue;
            for(var pad:p.extraReliefPads){
                UUID holder=p.extraReliefPlanes.get(pad);
                if(pad.closerToCenterThan(craft.position(),768)&&(holder==null||holder.equals(craft.getUUID()))&&padAvailable(l,craft,pad)){
                    p.extraReliefPlanes.put(pad,craft.getUUID());data.setDirty();return pad;
                }
            }
        }
        return null;
    }
    private static boolean padAvailable(ServerLevel l,WingAircraft craft,BlockPos pad){
        return marked(l,pad)
            &&l.noCollision(craft,craft.getBoundingBox().move(pad.above().getBottomCenter().subtract(craft.position())))
            &&l.getEntitiesOfClass(WingAircraft.class,new net.minecraft.world.phys.AABB(pad.above()).inflate(4),v->v!=craft&&v.isAlive()).isEmpty();
    }
    public static void release(ServerLevel l,UUID id){
        var data=MilitaryCampaignData.get(l);
        for(var line:data.lines)for(var p:line.posts){
            if(id.equals(p.reliefPlane)){p.reliefPlane=null;data.setDirty();}
            if(p.extraReliefPlanes.values().removeIf(id::equals))data.setDirty();
        }
    }
    public static boolean accepts(ServerLevel l,BlockPos pad,UUID plane){
        var d=MilitaryCampaignData.get(l);
        if(!marked(l,pad)||d.occupied(pad))return false;
        return d.lines.stream().flatMap(c->c.posts.stream()).anyMatch(p->p.retreat==0&&!d.occupied(p.box)
                &&(pad.equals(p.reliefPad)&&plane.equals(p.reliefPlane)||plane.equals(p.extraReliefPlanes.get(pad))));
    }
}
