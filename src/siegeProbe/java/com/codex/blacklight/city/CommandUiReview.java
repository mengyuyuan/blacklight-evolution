package com.codex.blacklight.city;

import com.codex.blacklight.client.CommandMenuScreen;
import com.codex.blacklight.client.screen.UpgradeScreen;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/** Game-view UI walk-through at windowed and native fullscreen sizes. */
final class CommandUiReview {
    private static int phase,frames;
    private static final List<String> sizes=new ArrayList<>();
    private static volatile boolean pinned,draftReady,compositionRead;
    private static final java.util.UUID target=java.util.UUID.randomUUID();
    private static int checks;

    static void verifyDesktop(Minecraft mc){
        String expected=System.getProperty("blacklight.reviewDesktop");
        if(expected==null)return;
        var user=com.sun.jna.NativeLibrary.getInstance("user32");
        long hwnd=org.lwjgl.glfw.GLFWNativeWin32.glfwGetWin32Window(mc.getWindow().getWindow());
        int tid=user.getFunction("GetWindowThreadProcessId").invokeInt(new Object[]{new com.sun.jna.Pointer(hwnd),null});
        var desk=user.getFunction("GetThreadDesktop").invokePointer(new Object[]{tid});
        var name=new com.sun.jna.Memory(512);var needed=new com.sun.jna.Memory(4);
        if(user.getFunction("GetUserObjectInformationW").invokeInt(new Object[]{desk,2,name,512,needed})==0
                ||!expected.equals(name.getWideString(0)))throw new AssertionError("Minecraft window is not on the requested desktop");
        sizes.add("isolatedWindowDesktop="+expected);
    }
    static boolean tick(Minecraft mc,Path directory)throws Exception{
        if(++frames>2400)throw new AssertionError("command UI phase="+phase+" screen="+mc.screen+" dim="+mc.player.level().dimension());
        if(mc.player==null||mc.getSingleplayerServer()==null)return false;
        var w=mc.getWindow();
        if(phase==0){
            verifyDesktop(mc);
            mc.getSoundManager().updateSourceVolume(net.minecraft.sounds.SoundSource.MASTER,0.0F);
            mc.options.pauseOnLostFocus=false;
            if(w.isFullscreen())w.toggleFullScreen();
            GLFW.glfwSetWindowSize(w.getWindow(),1280,720);
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
            mc.setScreen(new UpgradeScreen());
            phase=1;return false;
        }
        if(phase==1&&mc.screen instanceof UpgradeScreen&&frames>20){
            screenshot(mc,directory,"upgrade-entry");
            click(mc,mc.screen,Component.translatable("desk.blacklight.command_menu"));
            phase=2;return false;
        }
        if(phase==2&&mc.screen instanceof CommandMenuScreen&&frames%20==0){
            if(w.getWidth()!=1280||w.getHeight()!=720)return false;
            sizes.add("window="+w.getWidth()+"x"+w.getHeight()+" gui="+w.getGuiScaledWidth()+"x"+w.getGuiScaledHeight());
            screenshot(mc,directory,"launcher-window-1280");
            roundTrip(mc);
            GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),960,540);
            mc.options.guiScale().set(2);mc.resizeDisplay();
            phase=3;return false;
        }
        if(phase==3&&mc.screen instanceof CommandMenuScreen&&frames%20==0){
            if(w.getWidth()!=960||w.getHeight()!=540)return false;
            sizes.add("window="+mc.getWindow().getWidth()+"x"+mc.getWindow().getHeight()+" gui="+mc.getWindow().getGuiScaledWidth()+"x"+mc.getWindow().getGuiScaledHeight());
            screenshot(mc,directory,"launcher-window-960");
            roundTrip(mc);
            if(w.findBestMonitor()==null)throw new AssertionError("native monitor unavailable");
            w.setPreferredFullscreenVideoMode(java.util.Optional.of(w.findBestMonitor().getCurrentMode()));
            mc.getWindow().toggleFullScreen();mc.resizeDisplay();phase=4;return false;
        }
        if(phase==4&&mc.screen instanceof CommandMenuScreen&&frames%20==0){
            if(!w.isFullscreen()||GLFW.glfwGetWindowMonitor(w.getWindow())==0)return false;
            sizes.add("fullscreen="+mc.getWindow().getWidth()+"x"+mc.getWindow().getHeight()+" gui="+mc.getWindow().getGuiScaledWidth()+"x"+mc.getWindow().getGuiScaledHeight());
            screenshot(mc,directory,"launcher-fullscreen");
            click(mc,mc.screen,Component.translatable("desk.blacklight.crisis_launch"));
            phase=5;return false;
        }
        if(phase==5&&frames%20==0&&mc.screen!=null&&mc.screen.getClass().getSimpleName().equals("CrisisLaunchScreen")){
            screenshot(mc,directory,"crisis-stage-board");
            click(mc,mc.screen,Component.translatable("crisisui.blacklight.stage",6,Component.translatable("crisis.blacklight.outbreak")));
            phase=6;return false;
        }
        if(phase==6&&frames%20==0&&mc.screen!=null&&mc.screen.getClass().getSimpleName().equals("CrisisLaunchScreen")){
            screenshot(mc,directory,"crisis-outbreak-selected");
            click(mc,mc.screen,Component.translatable("crisisui.blacklight.sandbox_start"));
            phase=7;return false;
        }
        if(phase==7&&frames%20==0&&mc.screen==null&&mc.player.level().dimension()==CrisisDistrict.SANDBOX){
            screenshot(mc,directory,"crisis-sandbox-live");
            w.toggleFullScreen();phase=8;return false;
        }
        if(phase==8&&frames%20==0&&!w.isFullscreen()&&GLFW.glfwGetWindowMonitor(w.getWindow())==0&&mc.screen==null){
            if(w.getWidth()!=960||w.getHeight()!=540)return false;
            mc.setScreen(new UpgradeScreen());click(mc,mc.screen,Component.translatable("desk.blacklight.command_menu"));
            phase=9;return false;
        }
        if(phase==9&&frames%20==0&&mc.screen instanceof CommandMenuScreen){
            screenshot(mc,directory,"window-restored-launcher");
            click(mc,mc.screen,Component.translatable("desk.blacklight.crisis_launch"));
            var key=new ScreenEvent.KeyPressed.Pre(mc.screen,GLFW.GLFW_KEY_END,0,0);
            NeoForge.EVENT_BUS.post(key);
            if(!key.isCanceled()||mc.screen!=null)throw new AssertionError("return-to-body key did not close nested screen");
            sizes.add("restored="+w.getWidth()+"x"+w.getHeight()+" nestedEndToBody=true");
            mc.setScreen(new UpgradeScreen());click(mc,mc.screen,Component.translatable("desk.blacklight.command_menu"));
            click(mc,mc.screen,Component.translatable("desk.blacklight.crisis_launch"));
            click(mc,mc.screen,Component.translatable("crisisui.blacklight.story"));
            phase=10;return false;
        }
        if(phase==10&&mc.screen==null&&mc.player.level().dimension()==CrisisDistrict.SANDBOX){
            KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_RIGHT_BRACKET));
            phase=11;return false;
        }
        if(phase==11&&frames%20==0&&mc.screen!=null&&mc.screen.getClass().getSimpleName().equals("FieldDeskScreen")){
            var field=mc.screen.getClass().getDeclaredField("panel");field.setAccessible(true);var panel=field.get(mc.screen);
            var stateField=panel.getClass().getDeclaredField("state");stateField.setAccessible(true);
            var state=(com.codex.blacklight.network.SwarmCampaignStatePayload)stateField.get(panel);
            if(state==null||!state.city().theater().atlas().futian())return false;
            screenshot(mc,directory,"sandbox-atlas");sizes.add("resumeSandbox=true map="+state.city().chapter().step());
            if(!mc.screen.keyPressed(GLFW.GLFW_KEY_P,0,0))throw new AssertionError("atlas did not handle pin");
            phase=12;return false;
        }
        if(phase==12&&frames%10==0){
            var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
            if(!pinned){server.execute(()->{var p=server.getPlayerList().getPlayer(id);pinned=p.getPersistentData().getCompound(SandboxWatch.TAG).contains("at");});return false;}
            mc.screen.onClose();mc.player.connection.sendCommand("blacklightcity crisis watch locate");phase=13;return false;
        }
        if(phase==13&&mc.screen!=null&&mc.screen.getClass().getSimpleName().equals("FieldDeskScreen")&&frames%10==0){
            if(field(mc.screen,"initialLocation")==null)return false;
            screenshot(mc,directory,"pinned-street-located");sizes.add("mapP=true serverLocate="+field(mc.screen,"initialLocation"));
            mc.screen.onClose();var id=mc.player.getUUID();var server=mc.getSingleplayerServer();
            server.execute(()->{var p=server.getPlayerList().getPlayer(id);var l=p.serverLevel();var d=MilitaryCampaignData.get(l);
                // Isolated interface fixture: pre-existing paid ranks and a known remote post. This
                // checks the shipped screen/command path, not how survival unlocks the reserve.
                var post=new DistrictCampaign.Post(target,p.blockPosition().east(640),false);post.guards.add(java.util.UUID.randomUUID());d.crisisPosts.put(target,post);d.survey.noteSite(id,target);
                var s=p.getData(com.codex.blacklight.registry.ModAttachments.PLAYER_STATE);s.infect();s.setPrototypeMode(true);p.setData(com.codex.blacklight.registry.ModAttachments.PLAYER_STATE,s);p.syncData(com.codex.blacklight.registry.ModAttachments.PLAYER_STATE);
                p.setData(com.codex.blacklight.registry.ModAttachments.EVOLUTION_MILESTONES,new com.codex.blacklight.state.EvolutionMilestones(com.codex.blacklight.state.EvolutionMilestones.INFINITE));p.syncData(com.codex.blacklight.registry.ModAttachments.EVOLUTION_MILESTONES);
                var a=new StrategicHorde();a.ready=512;a.brood.born(512);d.hordes.put(id,a);d.setDirty();draftReady=true;});phase=14;return false;
        }
        if(phase==14&&draftReady&&mc.screen==null){KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_SEMICOLON));phase=15;return false;}
        if(phase==15&&mc.screen!=null&&mc.screen.getClass().getSimpleName().equals("MindCommandScreen")){
            var b=(Button)field(mc.screen,"horde");if(!b.active||!b.visible)return false;click(mc,mc.screen,b.getMessage());phase=16;return false;
        }
        if(phase==16&&mc.screen instanceof com.codex.blacklight.client.SwarmCommandScreen&&frames%4==0){
            var panel=field(mc.screen,"reservePanel");var map=field(panel,"cityMap");var m=(com.codex.blacklight.network.CityFrontView.Marker)field(map,"selected");
            if(m==null)return false;
            if(!target.equals(m.id())){mc.screen.keyPressed(GLFW.GLFW_KEY_RIGHT,0,0);return false;}
            var b=(Button)((java.util.Map<?,?>)field(panel,"controls")).get("muster_custom");
            if(!b.active||!b.visible)return false;click(mc,mc.screen,b.getMessage());phase=17;return false;
        }
        if(phase==17&&mc.screen instanceof com.codex.blacklight.client.MusterScreen muster){
            var sliders=muster.children().stream().filter(com.codex.blacklight.client.MusterScreen.TroopSlider.class::isInstance)
                    .map(com.codex.blacklight.client.MusterScreen.TroopSlider.class::cast).toList();
            if(sliders.size()!=10)throw new AssertionError("rank sliders="+sliders.size());
            for(int i:new int[]{0,1,6,7}){
                var s=sliders.get(i);
                muster.setFocused(s);
                s.keyPressed(GLFW.GLFW_KEY_HOME,0,0);
                int steps=i==0?7:1;
                for(int k=0;k<steps;k++)s.keyPressed(GLFW.GLFW_KEY_RIGHT,0,GLFW.GLFW_MOD_CONTROL);
            }
            phase=18;return false;
        }
        if(phase==18&&frames%8==0){screenshot(mc,directory,"muster-original-mix");click(mc,mc.screen,Component.translatable("desk.blacklight.draft_send"));phase=19;return false;}
        if(phase==19&&frames%4==0){
            var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
            if(!compositionRead){if(++checks>60)throw new AssertionError("sent draft not observed on server");
                server.execute(()->{var p=server.getPlayerList().getPlayer(id);var a=MilitaryCampaignData.get(p.serverLevel()).hordes.get(id);var wing=a.ordered(target);
                    compositionRead=wing!=null&&a.ready==502&&wing.marching==10&&wing.brood.march[0]==1&&wing.brood.march[5]==1&&wing.brood.march[6]==1&&java.util.Arrays.stream(wing.brood.march).sum()==3;});return false;}
            sizes.add("mouseMuster=7 common + 1 stalker + 1 arbiter + 1 reclaimer; original reserve=512 remaining=502; target="+target);
            Files.write(directory.resolve("ui-review.txt"),sizes);
            Files.writeString(directory.resolve("siege-pass.txt"),"Three display sizes, sandbox entry, window restoration, End, pinned street and exact mouse-edited muster verified on server.");
            return true;
        }
        return false;
    }
    private static Object field(Object obj,String name)throws Exception{var f=obj.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(obj);}
    private static void roundTrip(Minecraft mc){
        var parent=mc.screen;
        click(mc,parent,Component.translatable("desk.blacklight.crisis_launch"));
        if(mc.screen==parent)throw new AssertionError("crisis click missed");
        click(mc,mc.screen,Component.translatable("crisisui.blacklight.back"));
        if(mc.screen!=parent)throw new AssertionError("back click missed");
    }
    private static void click(Minecraft mc,Screen screen,Component message){
        var button=screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.getMessage().getString().equals(message.getString())).findFirst()
                .orElseThrow(()->new AssertionError("missing UI control "+message.getString()+" in "+screen.getTitle().getString()));
        if(!button.visible||!button.active)throw new AssertionError("inactive UI control "+message.getString());
        screen.mouseClicked(button.getX()+Math.max(2,button.getWidth()/2),button.getY()+Math.max(2,button.getHeight()/2),0);
    }
    private static void screenshot(Minecraft mc,Path directory,String name)throws Exception{
        try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(directory.resolve(name+".png"));}
    }
}
