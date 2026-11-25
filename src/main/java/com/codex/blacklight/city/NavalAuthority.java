package com.codex.blacklight.city;

import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public final class NavalAuthority {
    private NavalAuthority(){}
    public static UUID nearby(ServerLevel l,net.minecraft.core.BlockPos at,boolean carrier){return MilitaryCampaignData.get(l).lines.stream().flatMap(c->c.posts.stream()).filter(p->p.service.equals(carrier?"navy":"escort")&&p.box.distSqr(at)<=160*160).min(java.util.Comparator.comparingDouble(p->p.box.distSqr(at))).map(p->p.id).orElse(null);}
    public static boolean assigned(ServerLevel l,UUID post,UUID plane){var p=DistrictOperations.post(MilitaryCampaignData.get(l),post);return p!=null&&p.aircraft.containsKey(plane);}
    public static boolean lost(ServerLevel l,UUID post,UUID plane){var p=DistrictOperations.post(MilitaryCampaignData.get(l),post);return p!=null&&p.lost.contains(plane);}
    public static boolean transferFrame(ServerPlayer officer,UUID station,com.codex.blacklight.military.aircraft.WingAircraft craft,java.util.function.BooleanSupplier book){
        var l=officer.serverLevel();var data=MilitaryCampaignData.get(l);var target=DistrictOperations.post(data,station);
        if(target==null||!controls(officer,station)||!craft.belongs(false)||!craft.fleet()||craft.hull()!=null||craft.berth()==null||craft.crewId()==null)return false;
        var previous=data.lines.stream().flatMap(c->c.posts.stream()).filter(p->p.aircraft.containsKey(craft.getUUID())).findFirst().orElse(null);
        var office=CommandAccess.current(officer);
        if(previous!=null&&(!office.commands(previous)||previous.lost.contains(craft.getUUID())||data.occupied(previous.box)||previous.retreat>0))return false;
        if(previous==null&&craft.berth().distSqr(target.box)>112*112)return false;
        if(!book.getAsBoolean())return false;
        if(previous!=null&&previous!=target){previous.aircraft.remove(craft.getUUID());previous.pilots.remove(craft.getUUID());}
        target.aircraft.put(craft.getUUID(),craft.berth());ServiceCompany.pilot(data,target,craft.getUUID(),craft.crewId());data.setDirty();return true;
    }
    public static boolean station(ServerLevel level,UUID post){var p=DistrictOperations.post(MilitaryCampaignData.get(level),post);return p!=null&&!p.watch&&(p.service.equals("navy")||p.service.equals("escort"));}
    public static boolean controls(ServerPlayer player,UUID post){var d=MilitaryCampaignData.get(player.serverLevel());var p=DistrictOperations.post(d,post);var office=CommandAccess.current(player);
        return p!=null&&office!=null&&office.commands(p)&&!d.occupied(p.box)&&p.retreat==0&&station(player.serverLevel(),post);}
    public static String duty(ServerLevel l,UUID post,UUID person){var d=MilitaryCampaignData.get(l);var p=DistrictOperations.post(d,post);if(p==null||p.retreat>0||d.occupied(p.box)||p.company.lost.contains(person))return "";var duty=p.company.names.get(person);return duty==null?"":duty.name();}
}
