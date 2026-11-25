package qa.civic;
import java.nio.file.*;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class Observer {
    @SubscribeEvent public static void tick(ClientTickEvent.Post e)throws Exception{var mc=Minecraft.getInstance();var phase=System.getProperty("duo.phase");if(phase==null)return;var path=Path.of(System.getProperty("duo.output"));if(Files.exists(path.resolve(phase+".complete"))||Files.exists(path.resolve("FAILED"))){mc.stop();return;}
        if(mc.screen instanceof AccessibilityOnboardingScreen){mc.screen.onClose();return;}if(mc.level==null||mc.player==null||mc.player.tickCount%5!=0||mc.getSingleplayerServer()!=null||!Files.exists(path.resolve("person.txt")))return;
        var name=mc.getUser().getName();boolean camp=name.equals("Observer");var seen=path.resolve(phase+"-"+name+"-seen.txt");if(Files.exists(seen))return;var raw=Files.readString(path.resolve("person.txt")).trim();if(raw.length()!=36)return;var id=UUID.fromString(raw);
        for(var m:mc.level.entitiesForRendering())if(m.getUUID().equals(id)&&(camp?m.getX()>328:m.getX()<238)){
            var delta=m.getBoundingBox().getCenter().subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance())));
            try(var im=Screenshot.takeScreenshot(mc.getMainRenderTarget())){im.writeToFile(path.resolve(phase+"-"+name+".png"));}Files.writeString(seen,"network=true id="+id+" at="+m.blockPosition());break;}}
}
