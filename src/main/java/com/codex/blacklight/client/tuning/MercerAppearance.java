package com.codex.blacklight.client.tuning;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;
import java.nio.file.Files;
import java.util.Properties;

/** The fitting room is render-only. It never changes the saved or advertised choice. */
public final class MercerAppearance {
    private static JacketPreference saved;
    private static int preview=-1, previewPose=-1;
    private static float previewTime;
    private static AbstractClientPlayer announced;
    private static int lastSent, retry;
    private static Boolean hasFabric,hasDragon;
    private MercerAppearance(){}
    private static java.nio.file.Path file(){return FMLPaths.CONFIGDIR.get().resolve("blacklight-appearance.properties");}
    private static Properties properties() throws java.io.IOException {
        var props=new Properties();
        if(Files.isRegularFile(file()))try(var input=Files.newInputStream(file())){props.load(input);}
        return props;
    }
    public static JacketPreference preference(){
        if(saved==null){
            try{saved=JacketPreference.read(properties());}
            catch(java.io.IOException|IllegalArgumentException e){
                BlacklightNeoMod.LOGGER.warn("Cannot load character appearance",e);
                saved=JacketPreference.DEFAULT;
            }
        }
        return saved;
    }
    public static boolean save(JacketPreference next){
        try{
            var values=properties();
            next.write(values);
            Files.createDirectories(file().getParent());
            var temp=Files.createTempFile(file().getParent(),"blacklight-appearance-",".tmp");
            try{
                try(var out=Files.newOutputStream(temp)){values.store(out,"Blacklight character appearance");}
                try{Files.move(temp,file(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);}
                catch(java.nio.file.AtomicMoveNotSupportedException e){Files.move(temp,file(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
            }finally{Files.deleteIfExists(temp);}
            saved=next;
            return true;
        }catch(java.io.IOException|IllegalArgumentException e){
            BlacklightNeoMod.LOGGER.warn("Cannot save character appearance",e);
            return false;
        }
    }
    public static void save(int value){
        if(value>=0 && value<=5)save(new JacketPreference(value,preference().share(),preference().showOthers()));
    }
    public static void toggle(){save(choice()==3?0:3);}
    public static int choice(){return preview>=0?preview:preference().outfit();}
    public static Component option(int value){return Component.translatable("setting.blacklight.outfit."+value);}
    public static Component label(){return option(choice());}
    public static void preview(int value){preview(value,-1,0);}
    public static void preview(int value,int motion,float time){
        preview=value>=0&&value<=5?value:-1;
        previewPose=preview<0?-1:motion;
        previewTime=time;
    }
    public static boolean fitting(AbstractClientPlayer player){
        return previewPose>=0&&player==Minecraft.getInstance().player;
    }
    public static com.codex.blacklight.animation.BlacklightPose samplePreview(){
        return com.codex.blacklight.animation.MotionLibrary.pose(switch(previewPose){
            case 1->"basic_sprint";case 2->"grab_hold";default->"basic_idle";
        },previewTime,true);
    }
    public static float previewFlare(){return previewPose==1?.84F:previewPose==2?.16F:0;}
    public static void sync(Minecraft mc){
        var player=mc.player;
        if(player==null || mc.getConnection()==null){announced=null;lastSent=0;retry=0;return;}
        int offered=preference().publicChoice();
        int known=ModAttachments.peekData(player,ModAttachments.PUBLIC_JACKET,0);
        boolean fresh=player!=announced;
        if(fresh){announced=player;lastSent=0;retry=0;}
        if(offered==lastSent && (offered==known || retry-->0))return;
        com.codex.blacklight.forge.PacketDistributor.sendToServer(new com.codex.blacklight.network.JacketPayload(offered));
        lastSent=offered;retry=40;
    }
    public static boolean active(AbstractClientPlayer player){
        if(player==null || player!=Minecraft.getInstance().player || choice()!=3)return false;
        var state=ModAttachments.peekData(player,ModAttachments.PLAYER_STATE,null);
        return state!=null && state.isPrototypeMode();
    }
    public static void invalidate(){hasFabric=null;hasDragon=null;}
    public static boolean dragonAvailable(){
        if(hasDragon==null)hasDragon=Minecraft.getInstance().getResourceManager().getResource(
                com.codex.blacklight.client.renderer.layer.JacketLayer.DRAGON).isPresent();
        return hasDragon;
    }
    public static boolean fabricAvailable(){
        if(hasFabric==null)hasFabric=Minecraft.getInstance().getResourceManager().getResource(
                com.codex.blacklight.client.renderer.layer.JacketLayer.FABRIC).isPresent();
        return hasFabric;
    }
    public static boolean external(AbstractClientPlayer player){
        return com.codex.blacklight.client.compat.YsmAppearanceBridge.active(player)
                || com.codex.blacklight.client.compat.YsmAppearanceBridge.selected(player);
    }
    public static int jacketChoice(AbstractClientPlayer player){
        if(player==null||player.isSpectator()||player.isInvisible()||!player.isAlive())return 0;
        int value=player==Minecraft.getInstance().player?choice():
                preference().remoteChoice(ModAttachments.peekData(player,ModAttachments.PUBLIC_JACKET,0));
        if(JacketPreference.jacketCut(value)==0)return 0;
        var state=ModAttachments.peekData(player,ModAttachments.PLAYER_STATE,null);
        if(state==null||!state.isPrototypeMode()||state.isDisguised()
                ||com.codex.blacklight.disguise.DisguiseSystem.morphing(player)
                ||com.codex.blacklight.power.BiomassSystem.active(player)
                ||external(player)||!fabricAvailable())return 0;
        return value;
    }
    public static boolean sleeves(AbstractClientPlayer player){
        if(jacketChoice(player)==0)return false;
        var chest=player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
        return chest.isEmpty() || chest.is(net.minecraft.world.item.Items.ELYTRA);
    }
}
