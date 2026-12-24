package com.codex.blacklight.firearms;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.*;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.network.VehicleBoardingPayload;
import java.util.UUID;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.*;
import com.codex.blacklight.forge.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class FirearmControls {
    public static final KeyMapping RELOAD=new KeyMapping("key.blacklight.firearm_reload",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_R,"key.categories.blacklight");
    @EventBusSubscriber(modid="blacklight",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event){event.register(RELOAD);}
    }
    // The vanilla sneak flag is also the dismount flag. Keep it local to flight while seated.
    // Unbinding the shared action deliberately restores vanilla sneak-to-exit as a way out.
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void cabinInput(net.minecraftforge.client.event.MovementInputUpdateEvent event){
        var mc=Minecraft.getInstance();
        if(mc.player==null||event.getEntity()!=mc.player
                ||!(mc.player.getVehicle() instanceof BlackwatchHelicopter craft)
                ||craft.pilot().hijack().actor(mc.player.getUUID())||RELOAD.isUnbound())return;
        event.getInput().shiftKeyDown=false;
    }
    private record Press(UUID player,UUID seat) {}
    private static Press pending;
    private static boolean held;
    private static Press current(Minecraft mc){
        if(mc.player==null||mc.level==null||mc.screen!=null||mc.isPaused()||
                !mc.player.isAlive()||mc.player.isSpectator())return null;
        var vehicle=mc.player.getVehicle();
        return new Press(mc.player.getUUID(),vehicle==null?null:vehicle.getUUID());
    }
    // A very quick press or a shared binding can be gone by the next input update.
    // Remember its original seat and drain the mapped click together, never twice.
    @SubscribeEvent public static void key(InputEvent.Key event){
        if(event.getAction()==GLFW.GLFW_PRESS&&!RELOAD.isUnbound()
                &&RELOAD.matches(event.getKey(),event.getScanCode())
                &&RELOAD.getKeyModifier().isActive(RELOAD.getKeyConflictContext()))
            pending=current(Minecraft.getInstance());
    }
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ClientTickEvent event){if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();
        var press=pending;pending=null;
        boolean down=RELOAD.isDown(),click=false;
        while(RELOAD.consumeClick())click=true;
        boolean fresh=press!=null||!held&&(click||down);
        held=down;
        if(!fresh||RELOAD.isUnbound())return;
        var now=current(mc);
        if(now==null||press!=null&&!press.equals(now))return;
        if(mc.player.getVehicle() instanceof BlackwatchHelicopter craft){
            if(!craft.pilot().hijack().actor(now.player())&&craft.pilot().slot(now.player())>=0)
                PacketDistributor.sendToServer(VehicleBoardingPayload.leaveCabin(craft.getUUID()));
            return;
        }
        if(com.codex.blacklight.client.MorphKeyRouter.shouldSuppressMapping(RELOAD))return;
        InteractionHand hand=mc.player.getMainHandItem().getItem() instanceof FirearmItem?InteractionHand.MAIN_HAND:InteractionHand.OFF_HAND;
        if(mc.player.getItemInHand(hand).getItem() instanceof FirearmItem)
            PacketDistributor.sendToServer(new com.codex.blacklight.network.FirearmReloadPayload(hand.ordinal()));
    }
    private FirearmControls(){}
}
