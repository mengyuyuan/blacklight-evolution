package com.codex.blacklight.city;

import com.codex.blacklight.military.aircraft.WingAircraft;
import java.nio.file.*;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.*;

/** Look at the generated port and airfield in a fresh city using an ordinary creative player. */
final class HarborGallery {
    private static int scene,ticks,ready;
    private static final String[] NAMES={"port-and-escort","carrier-flight-deck","military-airfield","airfield-patrol","carrier-bow","carrier-island","cockpit-f35c","ground-motorpool","carrier-broadside","abrams-plates","bradley-upper","mtvr-body","escort-bridge"};
    private static final int[][] EYES={{-117,154,162},{-13,7,16},{-82,107,93},{-13,7,16},{-32,30,-85},{22,12,252},{-5,5,9},{45,8,142},{-126,42,72},{32,5,110},{32,5,122},{33,5,132},{171,14,146}};
    private static volatile boolean parked;
    static boolean tick(Minecraft mc,Path dir)throws Exception{
        boolean fleet=scene<2||scene>=4&&scene<=6||scene==8||scene==12;var site=fleet?HarborLayout.FORD:HarborLayout.AIRPORT;boolean wide=scene==0||scene==2||scene==4||scene==5||scene>=7;
        var anchor=wide?site:HarborLayout.pad(fleet,0);var eye=anchor.offset(EYES[scene][0],EYES[scene][1],EYES[scene][2]).getCenter();
        var look=scene==12?site.offset(155,-7,177).getCenter():scene>=9?site.offset(26,2,117+(scene-9)*10).getCenter():scene==8?site.offset(40,-4,145).getCenter():scene==7?site.offset(26,2,127).getCenter():scene==5?site.offset(65,12,211).getCenter():scene==4?site.offset(43,-4,75).getCenter():scene==6?anchor.offset(0,4,4).getCenter():wide?site.offset(scene==0?55:24,0,scene==0?163:94).getCenter():anchor.above(2).getCenter();
        if(++ticks==1){mc.options.renderDistance().set(20);mc.options.broadcastOptions();mc.options.cloudStatus().set(CloudStatus.OFF);mc.options.hideGui=true;
            if(scene==0)org.lwjgl.glfw.GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),1280,720);
            var id=mc.player.getUUID();var server=mc.getSingleplayerServer();server.execute(()->{var p=server.getPlayerList().getPlayer(id);var l=server.getLevel(CityTravel.CITY);var d=look.subtract(eye);
                p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);server.getPlayerList().setViewDistance(20);p.teleportTo(l,eye.x,eye.y,eye.z,(float)Math.toDegrees(Math.atan2(-d.x,d.z)),(float)-Math.toDegrees(Math.atan2(d.y,d.horizontalDistance())));p.getAbilities().flying=true;p.onUpdateAbilities();l.setDayTime(6000);});return false;}
        if(ticks>1400)throw new IllegalStateException("gallery "+NAMES[scene]+" eye="+mc.player.position()+" camera="+mc.gameRenderer.getMainCamera().getPosition()+" block="+mc.level.getBlockState(anchor)+" render="+mc.options.getEffectiveRenderDistance()+" "+mc.levelRenderer.getSectionStatistics());
        var surface=scene==4?site.offset(42,0,24):scene==8?site.offset(17,0,155):wide?BlockPos.containing(look):anchor;
        if(!mc.level.dimension().equals(CityTravel.CITY)||mc.player.distanceToSqr(eye)>4||!mc.levelRenderer.isSectionCompiled(surface))return false;
        if(scene==7&&!parked){var server=mc.getSingleplayerServer();server.execute(()->{if(parked)return;var l=server.getLevel(CityTravel.CITY);if(!l.isPositionEntityTicking(site.offset(26,1,127)))return;int i=0;for(var name:java.util.List.of("tank","apc","truck")){var v=com.codex.blacklight.military.vehicle.VehicleRegistry.type(com.codex.blacklight.military.MilitaryFaction.MILITARY,name).create(l);v.moveTo(site.offset(26,1,117+i++*10).getBottomCenter());v.setYRot(90);l.addFreshEntity(v);}parked=true;});return false;}
        if(!wide){var craft=mc.level.getEntitiesOfClass(WingAircraft.class,new AABB(anchor).inflate(16)).stream().filter(v->v.fleet()==fleet&&v.crewId()!=null).findFirst().orElse(null);if(craft==null)return false;var head=craft.getFirstPassenger();if(head.getY()+head.getBbHeight()>craft.getY()+craft.airframe().height*.78)throw new AssertionError("pilot exceeds canopy envelope");}
        if(scene==0&&!mc.levelRenderer.isSectionCompiled(site.offset(43,0,38))||scene==2&&!mc.levelRenderer.isSectionCompiled(site.offset(15,0,167)))return false;
        if(++ready<(wide?70:30))return false;
        try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(dir.resolve(NAMES[scene]+"-"+image.getWidth()+"x"+image.getHeight()+".png"));}
        ticks=ready=0;if(++scene<NAMES.length)return false;Files.writeString(dir.resolve("desk-pass.txt"),"PASS: original port and field, occupied cockpit inside canopy, motorpool");return true;
    }
}
