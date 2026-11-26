package com.codex.blacklight.city;

import com.codex.blacklight.disguise.DisguiseIdentity;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** A collected appearance, a current disguise and an actual posting are separate facts. */
public final class CommandAccess {
    private CommandAccess(){}
    public static boolean wearingOfficer(Player player){
        if(player==null||!DisguiseSystem.active(player)||player.isSpectator()||DisguiseSystem.morphing(player)
                ||player.getData(ModAttachments.PLAYER_STATE).getAlert()!=0)return false;
        var identity=player.getData(ModAttachments.DISGUISE_IDENTITY);
        return postedOfficer(identity)&&player.getData(ModAttachments.DISGUISE_LIBRARY).identities().contains(identity);
    }
    private static boolean postedOfficer(DisguiseIdentity identity){
        var role=identity.appearance().getString("MilitaryRole");
        var posting=identity.appearance().getCompound("Posting");
        return (role.equals("officer")||role.equals("commander")||role.equals("team_leader"))&&posting.hasUUID("army")
                &&posting.contains("grade",3)&&posting.contains("leaf",3);
    }
    public static String lockReason(Player player){
        if(player!=null){if(player.getData(ModAttachments.PLAYER_STATE).getAlert()!=0)return "office_exposed";
            if(player.getData(ModAttachments.DISGUISE_LIBRARY).identities().stream().anyMatch(CommandAccess::postedOfficer))return "office_change";}
        return "office_collect";
    }
    record Office(TheaterArmy army,TheaterArmy.Grade grade,int leaf,boolean watch){
        boolean commands(DistrictCampaign.Post post){
            var front=army.fronts.get(post.id);
            return watch==post.watch&&front!=null&&army.covers(grade,leaf,front.leaf);
        }
        boolean sector(MilitaryCampaignData data,BlockPos point){
            return grade==TheaterArmy.Grade.CORPS||data.posts()
                    .anyMatch(post->commands(post)&&DistrictTerritory.cell(post.box)==DistrictTerritory.cell(point));
        }
        boolean receives(MilitaryCampaignData data,com.codex.blacklight.network.CityFrontView.Report report){
            return report.side()==(watch?2:1)&&(sector(data,report.from())||sector(data,report.to()));
        }
    }
    static Office fromPosting(MilitaryCampaignData data,net.minecraft.nbt.CompoundTag tag,boolean watch){
        if(data==null||tag==null||!tag.hasUUID("army")||!tag.contains("grade",3)||!tag.contains("leaf",3))return null;
        var army=data.theaters.get(watch);
        int grade=tag.getInt("grade"),leaf=tag.getInt("leaf");
        if(army==null||!army.id.equals(tag.getUUID("army"))||grade<0
                ||grade>=TheaterArmy.Grade.values().length||leaf<0||leaf>=army.postingLeaves())return null;
        var appointment=new Office(army,TheaterArmy.Grade.values()[grade],leaf,watch);
        return data.posts().anyMatch(appointment::commands)?appointment:null;
    }
    static Office fromIdentity(MilitaryCampaignData data,DisguiseIdentity identity){
        if(!postedOfficer(identity))return null;
        boolean watch=identity.family().equals(MilitaryFaction.BLACKWATCH.id());
        if(!watch&&!identity.family().equals(MilitaryFaction.MILITARY.id()))return null;
        return fromPosting(data,identity.appearance().getCompound("Posting"),watch);
    }
    static Office current(ServerPlayer player){
        if(!wearingOfficer(player)||!DisguiseSystem.acceptedIdentity(player)||!commandEnabled(player.serverLevel()))return null;
        var identity=player.getData(ModAttachments.DISGUISE_IDENTITY);
        var office=fromIdentity(MilitaryCampaignData.get(player.serverLevel()),identity);if(office==null)return null;
        var a=office.army;int k=a.appointment(office.leaf,office.grade);var former=a.former.get(k);
        var holder=identity.appearance().getCompound("Posting");var incumbent=office.grade.ordinal()<2?a.localOffices.get(k):a.officers.get(k);
        if(holder.hasUUID("holder")){
            var claimed=holder.getUUID("holder");
            if(incumbent!=null&&!incumbent.equals(claimed)&&!(claimed.equals(former)&&player.level().getGameTime()-a.announced.getOrDefault(k,0L)<200))return null;
            if(incumbent==null&&former!=null&&!former.equals(claimed))return null;
        }else if(former!=null&&incumbent!=null)return null; // Unknown legacy identity cannot override a documented replacement.
        return office;
    }
    static boolean commandEnabled(net.minecraft.server.level.ServerLevel level){
        return MilitaryCampaignSystem.enabled(level)||CrisisDistrict.lab(level.dimension())&&MilitaryCampaignConfig.ENABLED.get();
    }
    public static boolean remember(ServerPlayer player,DisguiseIdentity identity){
        if(!postedOfficer(identity)||!commandEnabled(player.serverLevel()))return false;
        var data=MilitaryCampaignData.get(player.serverLevel());var office=fromIdentity(data,identity);
        if(office==null)return false;
        data.survey.remember(player.getUUID(),office,data);data.setDirty();
        briefCapturedMemory(player,data,office);
        return true;
    }

    private static void briefCapturedMemory(ServerPlayer player,MilitaryCampaignData data,Office office){
        int posts=0,contested=0,lowFood=0;
        for(var post:data.posts().toList()){
            if(!office.commands(post))continue;
            posts++;
            var front=office.army.fronts.get(post.id);
            if(data.occupied(post.box)||post.retreat>0||(front!=null&&front.pressure>0))contested++;
            if(post.need()>0||post.stock<=4)lowFood++;
        }
        var rank=net.minecraft.network.chat.Component.translatable(office.grade().key(office.watch()));
        player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "street.blacklight.memory_briefing",rank,posts,contested,lowFood));
        BlockPos contact=null;
        for(var report:data.reports.reversed()){
            if(office.receives(data,report)){contact=report.to();break;}
        }
        if(contact==null&&CrisisDistrict.lab(player.level().dimension())){
            var ward=CrisisDistrict.get(player.serverLevel()).known(player.blockPosition());
            if(ward!=null)contact=ward.lastContact;
        }
        if(contact!=null){
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "street.blacklight.memory_contact",contact.toShortString(),
                    net.minecraft.network.chat.Component.keybind("key.blacklight.army_desk")));
        }
    }
}
