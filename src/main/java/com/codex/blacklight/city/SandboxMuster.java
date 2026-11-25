package com.codex.blacklight.city;

import java.util.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.*;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** A picked draft is validated against a single reserve before sending any body. */
final class SandboxMuster {
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=Commands.literal("muster");var target=Commands.argument("post",UuidArgument.uuid());
        var order=List.of("common","stalker","spitter","spine","brute","lurker","arbiter","reclaimer","relay","seer");
        ArgumentBuilder<CommandSourceStack,?> tail=null;
        for(int i=order.size()-1;i>=0;i--){
            int upto=i+1;
            var arg=Commands.argument(order.get(i),IntegerArgumentType.integer(0,StrategicHorde.CAPACITY));
            if(tail!=null)arg.then(tail);
            if(upto==7||upto==order.size())arg.executes(c->{
                var p=c.getSource().getPlayerOrException();int[] n=new int[order.size()];
                for(int k=0;k<upto;k++)n[k]=IntegerArgumentType.getInteger(c,order.get(k));
                int sent=send(p,UuidArgument.getUuid(c,"post"),n);p.displayClientMessage(Component.translatable("street.blacklight.draft",sent),true);return sent;});
            tail=arg;
        }
        root.then(Commands.literal("escort").then(Commands.argument("post",UuidArgument.uuid()).then(Commands.argument("member",UuidArgument.uuid()).executes(c->{
            var p=c.getSource().getPlayerOrException();if(!SwarmHostReserve.unlocked(p))return 0;var h=MilitaryCampaignData.get(p.serverLevel()).hordes.get(p.getUUID());
            return h==null?0:SiegeBattle.embark(p,h.ordered(UuidArgument.getUuid(c,"post")),UuidArgument.getUuid(c,"member"));}))));
        return root.then(target.then(tail));
    }
    static int send(ServerPlayer p,UUID id,int[] n){
        var l=p.serverLevel();if(!SwarmHostReserve.unlocked(p)||!SwarmCampaignSystem.battleEnabled(l)||(n.length!=7&&n.length!=1+HordeBrood.COUNT))return 0;
        var d=MilitaryCampaignData.get(l);var post=DistrictOperations.post(d,id);var army=d.hordes.get(p.getUUID());
        if(army==null||post==null||!DistrictOperations.knowsPost(p,d,post)||d.occupied(post.box)||post.retreat>0||post.living(post.guards)==0||StrategicHordeSystem.committed(d,id))return 0;
        army.collect();int[] kinds=new int[HordeBrood.COUNT];System.arraycopy(n,1,kinds,0,n.length-1);int total=Arrays.stream(n).sum();
        if(total<=0||total>army.ready||n[0]>army.ready-Arrays.stream(army.brood.ready).sum())return 0;
        for(int i=0;i<HordeBrood.COUNT;i++)if(kinds[i]>army.brood.ready[i])return 0;
        var wing=army.send(id,total,Math.clamp((int)Math.sqrt(p.distanceToSqr(post.box.getCenter())),200,1200));
        if(wing==null)return 0;if(!army.selectComposition(wing,kinds,n[0]))throw new IllegalStateException("validated muster changed");
        wing.departure=p.blockPosition();wing.orderedAt=post.box;d.setDirty();return total;
    }
}
