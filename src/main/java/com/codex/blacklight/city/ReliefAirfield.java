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
        if(posts.stream().anyMatch(p->p.aircraft.values().stream().anyMatch(pad->pad.distSqr(at)<24*24)||at.equals(p.reliefPad)))return false;
        var post=posts.stream().filter(p->office.commands(p)&&"air".equals(p.service)&&p.company.commissioned&&p.reliefPlane==null
            &&p.retreat==0&&!d.occupied(p.box)&&p.box.distSqr(at)<112*112).min(Comparator.comparingDouble(p->p.box.distSqr(at))).orElse(null);
        if(post==null)return false;post.reliefPad=at.immutable();d.setDirty();return true;
    }
    public static BlockPos reserve(ServerLevel l,WingAircraft craft){
        var data=MilitaryCampaignData.get(l);var posts=data.lines.stream().flatMap(c->c.posts.stream()).toList();
        var home=posts.stream().filter(p->p.aircraft.containsKey(craft.getUUID())).findFirst().orElse(null);
        if(home==null||!craft.belongs(home.watch))return null;
        var post=posts.stream().filter(p->p.watch==home.watch&&"air".equals(p.service)&&p.company.commissioned
            &&p.reliefPad!=null&&p.reliefPad.closerToCenterThan(craft.position(),768)&&p.retreat==0&&!data.occupied(p.box)
            &&(p.reliefPlane==null||p.reliefPlane.equals(craft.getUUID()))&&marked(l,p.reliefPad)
            &&l.noCollision(craft,craft.getBoundingBox().move(p.reliefPad.above().getBottomCenter().subtract(craft.position())))
            &&l.getEntitiesOfClass(WingAircraft.class,new net.minecraft.world.phys.AABB(p.reliefPad.above()).inflate(4),v->v!=craft&&v.isAlive()).isEmpty())
            .min(Comparator.comparingDouble(p->p.reliefPad.distToCenterSqr(craft.position()))).orElse(null);
        if(post==null)return null;post.reliefPlane=craft.getUUID();data.setDirty();return post.reliefPad;
    }
    public static void release(ServerLevel l,UUID id){
        var data=MilitaryCampaignData.get(l);
        for(var line:data.lines)for(var p:line.posts)if(id.equals(p.reliefPlane)){p.reliefPlane=null;data.setDirty();}
    }
    public static boolean accepts(ServerLevel l,BlockPos pad,UUID plane){
        var d=MilitaryCampaignData.get(l);
        if(!marked(l,pad)||d.occupied(pad))return false;
        return d.lines.stream().flatMap(c->c.posts.stream()).anyMatch(p->pad.equals(p.reliefPad)&&plane.equals(p.reliefPlane)&&p.retreat==0&&!d.occupied(p.box));
    }
}
