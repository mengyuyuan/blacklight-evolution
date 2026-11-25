package com.codex.blacklight.city;

import java.util.UUID;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

final class SandboxWatch {
    static final String TAG="CivicWatch";
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=Commands.literal("watch");
        root.then(Commands.literal("off").executes(c->{c.getSource().getPlayerOrException().getPersistentData().remove(TAG);return 1;}));
        root.then(Commands.literal("locate").executes(c->{var p=c.getSource().getPlayerOrException();var t=p.getPersistentData().getCompound(TAG);
            if(t.isEmpty()||p.level().dimension()!=CrisisDistrict.SANDBOX)return 0;
            CrisisDistrict.sendBoard(p,-1,BlockPos.of(t.getLong("at")),"locate");return 1;}));
        root.then(Commands.literal("street").then(Commands.argument("pos",BlockPosArgument.blockPos()).executes(c->{
            var p=c.getSource().getPlayerOrException();var at=BlockPosArgument.getBlockPos(c,"pos");
             if(p.level().dimension()!=CrisisDistrict.SANDBOX)return 0;var ward=CrisisDistrict.get(p.serverLevel()).known(at);
             return ward==null?0:pin(p,"street",ward.center,null);})));
        for(var kind:new String[]{"truck","officer","wing"})root.then(Commands.literal(kind).then(Commands.argument("id",UuidArgument.uuid()).executes(c->{
            var p=c.getSource().getPlayerOrException();var id=UuidArgument.getUuid(c,"id");var at=target(p,kind,id);
            return at==null?0:pin(p,kind,at,id);})));
        return root;
    }
    private static BlockPos target(ServerPlayer p,String kind,UUID id){
        var l=p.serverLevel();if(l.dimension()!=CrisisDistrict.SANDBOX)return null;var d=MilitaryCampaignData.get(l);
        if(kind.equals("wing")){var a=d.hordes.get(p.getUUID());if(a!=null)for(var w:a.wings())if(id.equals(w.sortieId)||id.equals(w.operation))return StrategicHordeSystem.destination(d,w);return null;}
        if(kind.equals("truck"))return CrisisDistrict.get(l).freight.truckAt(p,id);
        var office=CommandAccess.current(p);if(office==null)return null;
        var s=l.getEntity(id);if(s instanceof com.codex.blacklight.entity.MilitarySoldier soldier){
            var post=soldier.getPersistentData().getCompound(TheaterCommand.POSTING);
            if(post.hasUUID("army")&&office.army().id.equals(post.getUUID("army"))&&office.sector(d,s.blockPosition()))return s.blockPosition();
        }return null;
    }
    private static int pin(ServerPlayer p,String kind,BlockPos at,UUID id){
        var t=new CompoundTag();t.putString("kind",kind);if(id!=null)t.putUUID("id",id);t.putLong("at",at.asLong());
        p.getPersistentData().put(TAG,t);p.displayClientMessage(Component.translatable("street.blacklight.pinned",at.toShortString()),true);return 1;
    }
    static void tick(ServerPlayer p,CrisisDistrict city){
        var t=p.getPersistentData().getCompound(TAG);if(t.isEmpty())return;String kind=t.getString("kind");var at=BlockPos.of(t.getLong("at"));
        UUID id=t.hasUUID("id")?t.getUUID("id"):null;var d=MilitaryCampaignData.get(p.serverLevel());String status;
        if(id!=null){var pos=target(p,kind,id);if(pos!=null){at=pos;t.putLong("at",at.asLong());}
            status=pos==null?"signal":kind.equals("truck")?city.freight.truckState(id):"active";
            if(kind.equals("wing")){var a=d.hordes.get(p.getUUID());if(a!=null)for(var w:a.wings())if(id.equals(w.sortieId)||id.equals(w.operation)){
                if(w.previous!=null&&w.captain==null||w.captain!=null&&!w.field.isEmpty()&&!w.field.contains(w.captain))status="signal";}}
        }else{var w=city.known(at);if(w==null)return;status=d.occupied(at)?"occupied":p.level().getGameTime()-w.assessedAt>1200?"stale":w.stage>=3?"alarm":"active";}
        if(!status.equals(t.getString("state"))){if(t.contains("state"))p.displayClientMessage(Component.translatable("street.blacklight.watch",at.toShortString(),Component.translatable("street.blacklight.bill_"+status)),true);t.putString("state",status);t.putLong("report",p.level().getGameTime());}
    }
}
