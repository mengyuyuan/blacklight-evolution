package com.codex.blacklight.sailing;

import com.codex.blacklight.city.NavalAuthority;
import com.codex.blacklight.military.aircraft.WingAircraft;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@Mod("blacklight_sailing")
public final class Sailing {
    public Sailing(){WingAircraft.installDecks(SeaGroup::locate);NeoForge.EVENT_BUS.addListener(Sailing::commands);NeoForge.EVENT_BUS.addListener(Sailing::tick);}
    static void tick(LevelTickEvent.Post e){if(e.getLevel() instanceof net.minecraft.server.level.ServerLevel l)SeaGroup.get(l).step(l);}
    static void commands(RegisterCommandsEvent e){var root=Commands.literal("blacklightfleet");
        for(boolean carrier:new boolean[]{true,false}){var at=Commands.argument("marker",BlockPosArgument.blockPos());
            com.mojang.brigadier.Command<net.minecraft.commands.CommandSourceStack> make=c->{var p=c.getSource().getPlayerOrException();var l=p.serverLevel();var mark=BlockPosArgument.getLoadedBlockPos(c,"marker");var id=NavalAuthority.nearby(l,mark,carrier);
                if(id==null||!mark.closerToCenterThan(p.position(),16)||!NavalAuthority.controls(p,id))return 0;
                var craft=carrier&&EntityArgument.getEntity(c,"plane") instanceof WingAircraft a?a:null;
                if(carrier&&(craft==null||!NavalAuthority.assigned(l,id,craft.getUUID())))return 0;
                boolean ok=SeaGroup.get(l).assemble(l,id,mark,craft,carrier);c.getSource().sendSuccess(()->Component.translatable(ok?"fleet.blacklight.commissioned":"fleet.blacklight.unsuitable"),false);return ok?1:0;};
            if(carrier)at.then(Commands.argument("plane",EntityArgument.entity()).executes(make));else at.executes(make);
            root.then(Commands.literal(carrier?"carrier":"escort").then(at));}
        root.then(Commands.literal("course").then(Commands.argument("x",IntegerArgumentType.integer(-30000000,30000000)).then(Commands.argument("z",IntegerArgumentType.integer(-30000000,30000000)).executes(c->{var p=c.getSource().getPlayerOrException();var l=p.serverLevel();var g=SeaGroup.get(l);
            if(g.carrier==null||g.escort==null||!g.hasAuthority(p)||!NavalAuthority.controls(p,g.carrier.station())||!NavalAuthority.controls(p,g.escort.station()))return 0;
            boolean ok=g.course(l,new BlockPos(IntegerArgumentType.getInteger(c,"x"),p.getBlockY(),IntegerArgumentType.getInteger(c,"z")));c.getSource().sendSuccess(()->Component.translatable(ok?"fleet.blacklight.underway":"fleet.blacklight.unavailable"),false);return ok?1:0;}))));
        var muster=Commands.literal("muster");for(boolean carrier:new boolean[]{true,false})muster.then(Commands.literal(carrier?"carrier":"escort").then(Commands.argument("crew",EntityArgument.entity()).executes(c->{var p=c.getSource().getPlayerOrException();var l=p.serverLevel();var g=SeaGroup.get(l);var ship=carrier?g.carrier:g.escort;return ship!=null&&NavalAuthority.controls(p,ship.station())&&EntityArgument.getEntity(c,"crew") instanceof com.codex.blacklight.entity.MilitarySoldier member&&member.distanceToSqr(p)<24*24&&g.muster(l,ship,member)?1:0;})));root.then(muster);
        root.then(Commands.literal("embark").then(Commands.argument("plane",EntityArgument.entity()).executes(c->{
            var p=c.getSource().getPlayerOrException();var group=SeaGroup.get(p.serverLevel());
            return group.carrier!=null&&NavalAuthority.controls(p,group.carrier.station())
                &&EntityArgument.getEntity(c,"plane") instanceof WingAircraft plane&&plane.distanceToSqr(p)<128*128&&group.embark(p.serverLevel(),plane)?1:0;
        })));
        var status=Commands.literal("status");
        root.then(Commands.literal("launchford").then(Commands.argument("plane",EntityArgument.entity()).executes(c->{
            var p=c.getSource().getPlayerOrException();var l=p.serverLevel();var pad=com.codex.blacklight.city.FordDeparture.primary();var station=NavalAuthority.nearby(l,pad,true);
            if(station==null||!pad.closerToCenterThan(p.position(),24)||!NavalAuthority.controls(p,station)||!(EntityArgument.getEntity(c,"plane") instanceof WingAircraft craft)||!NavalAuthority.assigned(l,station,craft.getUUID()))return 0;
            boolean ok=SeaGroup.get(l).launchFord(l,station,craft);p.displayClientMessage(Component.translatable(ok?"fleet.blacklight.commissioned":"fleet.blacklight.unsuitable"),true);return ok?1:0;
        })));
        root.then(Commands.literal("replace").then(Commands.argument("plane",EntityArgument.entity()).executes(c->{
            var p=c.getSource().getPlayerOrException();var l=p.serverLevel();var group=SeaGroup.get(l);
            if(group.carrier==null||!(EntityArgument.getEntity(c,"plane") instanceof WingAircraft plane)||plane.distanceToSqr(p)>=128*128)return 0;
            return NavalAuthority.transferFrame(p,group.carrier.station(),plane,()->group.book(l,plane))?1:0;
        })));
        for(boolean carrier:new boolean[]{true,false})status.then(Commands.literal(carrier?"carrier":"escort").executes(c->{
            var p=c.getSource().getPlayerOrException();var g=SeaGroup.get(p.serverLevel());var ship=carrier?g.carrier:g.escort;
            if(ship==null||!NavalAuthority.controls(p,ship.station()))return 0;
            var survey=g.surveys.get(ship.id());
            c.getSource().sendSuccess(()->Component.translatable(survey==null?"fleet.blacklight.no_report":"fleet.blacklight.condition"+survey.state()),false);
            var rooms=g.rooms.get(ship.id());if(rooms!=null)c.getSource().sendSuccess(()->Component.translatable("fleet.blacklight.rooms",rooms.wet(),rooms.burning()),false);
            if(ship==g.escort)c.getSource().sendSuccess(()->Component.translatable("fleet.blacklight.rescued",g.survivors()),false);
            return 1;
        }));root.then(status);e.getDispatcher().register(root);}
}
