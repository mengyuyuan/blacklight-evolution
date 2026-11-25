package com.codex.blacklight.city;

import java.nio.file.*;
import java.util.*;
import com.codex.blacklight.registry.*;
import com.codex.blacklight.disguise.*;
import com.codex.blacklight.network.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;

/** Short dedicated UI walk-throughs on real commissioned stations. All data still comes from normal packets. */
final class ServiceReview {
    static final String kind=System.getProperty("blacklight.serviceReview","");static final boolean watch=kind.equals("watch"),naval=kind.equals("navy");
    static int stage,ticks;static volatile boolean ready;static volatile UUID post;static BlockPos at;
    static Object get(Object o,String name)throws Exception{var field=o.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(o);}
    static void shot(Minecraft mc,Path out,String name)throws Exception{try(var im=Screenshot.takeScreenshot(mc.getMainRenderTarget())){im.writeToFile(out.resolve(name+".png"));}}
    static void click(Minecraft mc,Object panel,String key)throws Exception{var b=(Button)((Map<?,?>)get(panel,"controls")).get(key);mc.screen.mouseClicked(b.getX()+3,b.getY()+3,0);}
    static boolean tick(Minecraft mc,Path out)throws Exception{if(++ticks>1300)throw new AssertionError(kind+" review "+stage+" "+mc.screen);var s=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(stage==0){at=watch?new BlockPos(1136,64,816):HarborLayout.post(naval);s.execute(()->{var l=s.getLevel(CityTravel.CITY);l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,s);if(naval){for(int x=530>>4;x<=549>>4;x++)for(int z=(HarborLayout.NORTH+105)>>4;z<=(HarborLayout.NORTH+260)>>4;z++)l.setChunkForced(x,z,true);}var p=s.getPlayerList().getPlayer(id);p.setGameMode(GameType.CREATIVE);p.teleportTo(l,at.getX()+.5,at.getY()+5,at.getZ()+6.5,180,8);p.getAbilities().flying=true;p.onUpdateAbilities();});stage++;return false;}
        if(stage==1){if(ticks%6!=0)return false;if(!ready){s.execute(()->{if(ready)return;var p=s.getPlayerList().getPlayer(id);var l=s.getLevel(CityTravel.CITY);if(p.level()!=l||!l.isPositionEntityTicking(at)||!watch&&(!l.isPositionEntityTicking(HarborLayout.pad(naval,0))||!l.isPositionEntityTicking(HarborLayout.pad(naval,1))||naval&&!l.isPositionEntityTicking(WingStation.ESCORT)))return;
            var d=MilitaryCampaignData.get(l);DistrictCampaign.Post station;if(watch){var c=new DistrictCampaign(at.east(5),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at);station=new DistrictCampaign.Post(UUID.randomUUID(),at,true);c.posts.add(station);d.lines.add(c);l.setBlockAndUpdate(at,Blocks.BARREL.defaultBlockState());}else{WingStation.commission(l,naval);if(naval)WingStation.commission(l,true);var line=d.lineAt(at.north(4));if(line==null||naval&&!line.posts.getFirst().escortRegistered)return;station=line.posts.getFirst();}
             if(naval){
                 for(var spot:BlockPos.betweenClosed(533,68,HarborLayout.NORTH+165,541,68,HarborLayout.NORTH+172))l.removeBlock(spot,false);
                 var survey=HarborCondition.get(l);for(int strip=0;strip<16;strip++)survey.observe(l,1,strip);
             }
             var a=d.theaters.computeIfAbsent(watch,TheaterArmy::new);var front=a.register(station.id,at);var officer=(watch?ModEntities.BLACKWATCH_COMMANDER:ModEntities.MILITARY_COMMANDER).get().create(l);officer.setPos(at.north(2).getBottomCenter());officer.setPersistenceRequired();l.addFreshEntity(officer);TheaterCommand.post(officer,a,front,TheaterArmy.Grade.CORPS);station.guards.add(officer.getUUID());var st=p.getData(ModAttachments.PLAYER_STATE);st.infect();st.setPrototypeMode(true);p.setData(ModAttachments.PLAYER_STATE,st);p.syncData(ModAttachments.PLAYER_STATE);DisguiseSystem.captured(p,DisguiseIdentity.capture(officer));p.teleportTo(l,at.getX()+.5,at.getY()+64,at.getZ()+8.5,180,0);DisguiseSystem.request(p);post=station.id;ready=true;});return false;}
            if(!com.codex.blacklight.city.CommandAccess.wearingOfficer(mc.player))return false;KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_LEFT_BRACKET));stage++;return false;}
        if(stage==2&&mc.screen==null&&ticks%40==0&&CommandAccess.wearingOfficer(mc.player))KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_LEFT_BRACKET));
        if(mc.screen==null||!mc.screen.getClass().getSimpleName().equals("FieldDeskScreen")||ticks%12!=0)return false;var panel=get(mc.screen,"panel");var board=((CityFrontView)get(get(panel,"cityMap"),"board")).theater();if(board.station(post)==null)return false;
        if(stage==2){if(watch||kind.equals("marines")){var tree=get(panel,"formation");var chart=(TheaterView.Post)get(tree,"post");if(chart==null||watch!=chart.watch())return false;shot(mc,out,watch?"blackwatch-command":"land-command");var hit=((List<?>)get(tree,"hits")).get(watch?1:2);mc.screen.mouseClicked((int)get(hit,"x")+3,(int)get(hit,"y")+3,0);}else click(mc,panel,"wings");stage++;return false;}
        if(watch){if((int)get(get(panel,"formation"),"level")!=4)return false;shot(mc,out,"blackwatch-group");}
        else if(kind.equals("marines")){if((int)get(get(panel,"formation"),"level")!=4)return false;shot(mc,out,"marine-regiment");}
        else{var j=get(panel,"joint");if(!post.equals(get(j,"station"))){click(mc,panel,"city_next");return false;}if(board.station(post).billets().size()!=3)return false;
            if(stage==3){shot(mc,out,kind+"-service");var hit=((List<?>)get(j,"hits")).get(naval?1:0);mc.screen.mouseClicked((int)get(hit,"x")+3,(int)get(hit,"y")+3,0);stage++;return false;}
            if(naval&&(int)get(j,"hull")!=2||!naval&&get(j,"plane")==null)throw new AssertionError("selection did not follow silhouette");
            if(stage==4)shot(mc,out,naval?"escort-crew":"air-flight");
            if(naval&&stage==4){GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),960,720);mc.options.guiScale().set(3);mc.resizeDisplay();stage++;return false;}
            if(naval&&stage==5){if(!(boolean)get(mc.screen,"cleared")||((List<?>)get(j,"hits")).isEmpty())return false;
                if(ticks%36!=0)return false;shot(mc,out,"escort-compact");
                for(int k=0;k<6;k++)mc.screen.mouseScrolled((int)get(panel,"left")+42,(int)get(panel,"top")+89,0,-1);
                stage++;return false;}
            if(naval&&stage==6){shot(mc,out,"escort-compact-roll");}}
        Files.writeString(out.resolve("siege-pass.txt"),"PASS "+kind+" original station="+post);return true;}
}
