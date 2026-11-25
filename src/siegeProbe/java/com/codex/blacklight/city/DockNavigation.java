package com.codex.blacklight.city;

import com.codex.blacklight.client.CommandMenuScreen;
import com.codex.blacklight.client.MindCommandScreen;
import com.codex.blacklight.client.screen.UpgradeScreen;
import com.codex.blacklight.mode.PrototypeModeSystem;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/** Click real menu widgets and preserve the originating inventory, pause menu and upgrade page. */
final class DockNavigation {
    private static int step,delay;
    private static final int[] actors=new int[4];
    private static volatile boolean flightDeck;
    static String state(Minecraft mc){return "dockStep="+step+" commissioned="+flightDeck+" pos="+mc.player.position()+" render="+mc.options.getEffectiveRenderDistance()+" "+mc.levelRenderer.getSectionStatistics();}

    static boolean tick(Minecraft mc,Path directory)throws Exception{
        if(delay-->0)return false;
        var screen=mc.screen;
        switch(step){
            case 0->mc.setScreen(new UpgradeScreen());
            case 1->{check(screen instanceof UpgradeScreen,"upgrade page");shot(mc,directory,"abilities-entry");click(screen,"command_menu");}
            case 2->{check(screen instanceof CommandMenuScreen,"launcher from abilities");shot(mc,directory,"launcher");click(screen,"army_room");}
            case 3->{check(screen.getTitle().equals(text("army_room")),"army tile");click(screen,Component.translatable("screen.blacklight.swarm.reserve.back"));}
            case 4->{check(screen instanceof CommandMenuScreen,"returned to launcher");click(screen,"city_room");}
            case 5->{check(screen.getTitle().equals(text("military_city")),"officer city tile");click(screen,Component.translatable("screen.blacklight.swarm.reserve.back"));}
            case 6->click(screen,"mind_room");
            case 7->{check(screen instanceof MindCommandScreen,"hive tile");click(screen,"close_desk");}
            case 8->click(screen,"close_desk");
            case 9->{check(screen instanceof UpgradeScreen,"returned to abilities");screen.onClose();mc.pauseGame(false);}
            case 10->{check(screen instanceof PauseScreen,"pause menu");shot(mc,directory,"pause-entry");click(screen,"command_menu");}
            case 11->{check(screen instanceof CommandMenuScreen,"pause launcher");click(screen,"army_room");step=30;delay=10;return false;}
            case 30->{
                check(screen.getTitle().equals(text("army_room")),"server-authorized desk before exposure");
                var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
                server.execute(()->{
                    var player=server.getPlayerList().getPlayer(id);player.setGameMode(GameType.SURVIVAL);
                    player.getAbilities().invulnerable=true;player.onUpdateAbilities();
                    com.codex.blacklight.disguise.DisguiseSystem.detectedByScanner(player);
                });
            }
            case 31->{if(!(screen instanceof CommandMenuScreen))return false;
                var army=find(screen,text("army_room"));check(!army.active,"exposure locked the military tile");click(screen,army);
                check(mc.screen==screen,"locked tile consumes no navigation");shot(mc,directory,"exposure-lock");click(screen,"city_room");}
            case 32->{check(screen.getTitle().equals(text("city_room")),"revoked officer receives personal city view");shot(mc,directory,"prototype-city");click(screen,Component.translatable("screen.blacklight.swarm.reserve.civil_intel"));step=34;delay=10;return false;}
            case 34->{var trace=find(screen,Component.translatable("screen.blacklight.swarm.reserve.next_trace"));check(trace.active,"copied memory survives scanner");click(screen,trace);}
            case 35->{shot(mc,directory,"private-trail");screen.onClose();step=33;delay=8;return false;}
            case 33->{click(screen,"close_desk");step=12;delay=8;return false;}
            case 12->{check(screen instanceof PauseScreen,"returned to pause");screen.onClose();
                mc.setScreen(new InventoryScreen(mc.player));check(mc.screen==null,"prototype inventory restriction still effective");
                var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
                server.execute(()->{
                    var p=server.getPlayerList().getPlayer(id);PrototypeModeSystem.handle(p,false);
                    p.setGameMode(GameType.SURVIVAL);p.getAbilities().invulnerable=true;p.onUpdateAbilities();
                });
            }
            case 13->{if(PrototypeModeSystem.isActive(mc.player)||mc.gameMode.hasInfiniteItems())return false;mc.setScreen(new InventoryScreen(mc.player));}
            case 14->{
                check(screen instanceof InventoryScreen,"survival inventory");var inv=(InventoryScreen)screen;
                var button=find(screen,text("command_menu"));check(button.getY()+button.getHeight()<inv.getGuiTop(),"entry is outside all slots");
                shot(mc,directory,"inventory-entry");
                var carried=new ItemStack(Items.BREAD,3);inv.getMenu().setCarried(carried);
                click(screen,button);check(mc.screen==inv&&inv.getMenu().getCarried()==carried&&carried.getCount()==3,"cursor stack preserved");
                inv.getMenu().setCarried(ItemStack.EMPTY);
                if(!inv.getRecipeBookComponent().isVisible()){
                    var toggle=screen.children().stream().filter(ImageButton.class::isInstance).map(ImageButton.class::cast).findFirst().orElseThrow();
                    toggle.onPress();
                }
            }
            case 15->{
                var inv=(InventoryScreen)screen;check(inv.getRecipeBookComponent().isVisible(),"recipe book open");click(screen,"command_menu");
            }
            case 16->{check(screen instanceof CommandMenuScreen,"recipe-book inventory entry");GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),1280,720);}
            case 17->{check(!find(screen,text("army_room")).active,"ordinary inventory launcher has locked military tile");shot(mc,directory,"launcher-locked");click(screen,"close_desk");}
            case 18->{check(screen instanceof InventoryScreen,"returned to survival inventory");screen.onClose();
                var server=mc.getSingleplayerServer();var id=mc.player.getUUID();server.execute(()->server.getPlayerList().getPlayer(id).setGameMode(GameType.CREATIVE));}
            case 19->{if(!mc.gameMode.hasInfiniteItems())return false;mc.setScreen(new InventoryScreen(mc.player));}
            case 20->{check(screen instanceof CreativeModeInventoryScreen,"creative inventory");click(screen,"command_menu");}
            case 21->{check(screen instanceof CommandMenuScreen,"creative launcher");click(screen,"close_desk");}
            case 22->{check(screen instanceof CreativeModeInventoryScreen inv&&mc.player.containerMenu==inv.getMenu(),"creative slot container restored");
                screen.onClose();net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_LEFT_BRACKET));}
            case 23->{check(mc.screen==null,"creative world binding respects identity lock");
                var server=mc.getSingleplayerServer();var player=mc.player.getUUID();server.execute(()->{
                    var p=server.getPlayerList().getPlayer(player);var l=p.serverLevel();
                    for(int i=0;i<4;i++){var type=i<2?com.codex.blacklight.registry.ModEntities.BLACKWATCH_SOLDIER.get():com.codex.blacklight.registry.ModEntities.BLACKWATCH_HEAVY.get();
                        var body=type.create(l);var n=body.saveWithoutId(new net.minecraft.nbt.CompoundTag());
                        if(i%2==0)n.remove("WatchUniform");else n.putByte("WatchUniform",(byte)2);body.load(n);
                        var copy=type.create(l);copy.load(com.codex.blacklight.disguise.DisguiseIdentity.capture(body).appearance());
                        check(copy.uniform()==1+i%2&&body.uniform()==copy.uniform(),"legacy and consumed appearance");
                        body.setNoAi(true);body.setPos(p.position().add(i-2,0,4));body.initializeWeapon();l.addFreshEntity(body);actors[i]=body.getId();}
                });}
            case 24->{for(int i=0;i<4;i++)if(!(mc.level.getEntity(actors[i]) instanceof com.codex.blacklight.entity.BlackwatchSoldier bw)||bw.uniform()!=1+i%2)return false;
                mc.setScreen(new Screen(Component.literal("Blackwatch")){
                    @Override public void render(GuiGraphics g,int mx,int my,float dt){g.fill(0,0,width,height,0xff182322);
                        for(int i=0;i<4;i++){var body=(com.codex.blacklight.entity.BlackwatchSoldier)mc.level.getEntity(actors[i]);int w=width/4,x=w*i;
                            g.fill(x+2,20,x+w-2,height-28,0xff394843);
                            InventoryScreen.renderEntityInInventoryFollowsMouse(g,x+4,24,x+w-4,height-32,Math.min(w/2,(height-62)/2),0,x+w*.65F,height*.43F,body);
                            g.drawCenteredString(font,Component.translatable("file.blacklight.watch_uniform"+body.uniform()),x+w/2,height-23,0xffefdaba);
                            g.drawCenteredString(font,body.getType().getDescription(),x+w/2,height-12,0xffc7d4d0);}}
                });}
            case 25->{shot(mc,directory,"watch-uniforms");screen.onClose();
                mc.options.renderDistance().set(20);mc.options.simulationDistance().set(8);mc.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);mc.options.broadcastOptions();
                var server=mc.getSingleplayerServer();var id=mc.player.getUUID();server.execute(()->{
                    var p=server.getPlayerList().getPlayer(id);var l=p.serverLevel();var site=HarborLayout.post(true);
                    p.teleportTo(l,site.getX()-4.5,site.getY()+3,site.getZ()+.5,0,0);p.getAbilities().flying=true;p.onUpdateAbilities();
                });}
            case 26->{var server=mc.getSingleplayerServer();var id=mc.player.getUUID();server.execute(()->{
                var p=server.getPlayerList().getPlayer(id);var l=p.serverLevel();if(flightDeck)return;
                WingStation.commission(l,true);if(MilitaryCampaignData.get(l).lineAt(HarborLayout.post(true).north(4))!=null){flightDeck=true;var s=HarborLayout.FORD;server.getPlayerList().setViewDistance(20);p.teleportTo(l,s.getX()-112,s.getY()+130,s.getZ()+155,-86,38);p.getAbilities().flying=true;p.onUpdateAbilities();l.setDayTime(6000);}
            });if(!flightDeck){delay=12;return false;}delay=80;step++;return false;}
            case 27->{if(!mc.levelRenderer.isSectionCompiled(HarborLayout.pad(true,0))||!mc.levelRenderer.isSectionCompiled(HarborLayout.FORD.offset(45,0,329))){delay=4;return false;}
                shot(mc,directory,"anchored-carrier");var server=mc.getSingleplayerServer();var id=mc.player.getUUID();server.execute(()->{var p=server.getPlayerList().getPlayer(id);var s=HarborLayout.pad(true,0);p.teleportTo(p.serverLevel(),s.getX()-18,s.getY()+13,s.getZ()-19,-38,21);});delay=25;step++;return false;}
            case 28->{if(mc.level.getEntitiesOfClass(com.codex.blacklight.military.aircraft.WingAircraft.class,mc.player.getBoundingBox().inflate(50)).isEmpty())return false;shot(mc,directory,"aircraft-on-deck");return true;}
        }
        step++;delay=8;return false;
    }
    private static Component text(String key){return Component.translatable("desk.blacklight."+key);}
    private static void click(Screen screen,String key){click(screen,text(key));}
    private static void click(Screen screen,Component label){click(screen,find(screen,label));}
    private static Button find(Screen screen,Component label){
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.visible&&b.getMessage().getString().equals(label.getString())).findFirst().orElseThrow();
    }
    private static void click(Screen screen,Button b){
        double x=b.getX()+4,y=b.getY()+4;
        if(!NeoForge.EVENT_BUS.post(new ScreenEvent.MouseButtonPressed.Pre(screen,x,y,0)).isCanceled())screen.mouseClicked(x,y,0);
    }
    private static void shot(Minecraft mc,Path dir,String title)throws Exception{
        try(var im=Screenshot.takeScreenshot(mc.getMainRenderTarget())){im.writeToFile(dir.resolve(title+"-"+im.getWidth()+"x"+im.getHeight()+".png"));}
    }
    private static void check(boolean ok,String what){if(!ok)throw new IllegalStateException("Command launcher: "+what);}
}
