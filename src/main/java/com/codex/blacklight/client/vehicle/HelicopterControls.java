package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.military.vehicle.VehicleControlAuthority;
import com.codex.blacklight.network.HelicopterControlPayload;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** Reuses vanilla movement mappings and the existing server-owned vehicle input path. */
public final class HelicopterControls {
    private static UUID vehicle,lease,player;private static long sequence;
    private static boolean switchWeapon;
    public static void requestWeaponSwitch(){switchWeapon=true;}
    public static void clear(){vehicle=null;lease=null;player=null;sequence=0;switchWeapon=false;}
    public static void update(BlackwatchHelicopter craft){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.screen!=null)return;
        UUID token=craft.pilot().lease(mc.player.getUUID());if(token==null)return;
        if(!token.equals(lease)||!craft.getUUID().equals(vehicle)||!mc.player.getUUID().equals(player)){lease=token;vehicle=craft.getUUID();player=mc.player.getUUID();sequence=0;}
        if((mc.player.tickCount&1)!=0)return;
        int slot=craft.pilot().slot(player);boolean driver=slot==0,gunner=slot==1||driver&&craft.pilot().occupant(1)==null;
        int actions=(gunner&&mc.options.keyAttack.isDown()?1:0)|(gunner&&mc.options.keyUse.isDown()?2:0)
                |(gunner&&switchWeapon?VehicleControlAuthority.NEXT_AMMUNITION:0)
                |(driver&&mc.options.keyJump.isDown()?VehicleControlAuthority.ASCEND:0)|(driver&&mc.options.keySprint.isDown()?VehicleControlAuthority.DESCEND:0);
        var camera=mc.gameRenderer.getMainCamera();var look=camera.getLookVector();Vec3 from=camera.getPosition(),to=from.add(look.x()*120,look.y()*120,look.z()*120);
        var wall=mc.level.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));if(wall.getType()!=HitResult.Type.MISS)to=wall.getLocation();
        var hit=net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(mc.player,from,to,new AABB(from,to).inflate(1),e->e.getRootVehicle()!=craft&&e!=craft&&e.isPickable()&&!e.isSpectator(),from.distanceToSqr(to));
        if(hit!=null)to=hit.getLocation();
        var target=com.codex.blacklight.client.ClientTargetLock.entityTarget();
        var selection=target==null?null:com.codex.blacklight.client.ClientTargetLock.selection(target);
        var aim=com.codex.blacklight.military.aircraft.HelicopterManualAim.resolve(mc.player,craft,selection,to,com.codex.blacklight.client.ClientTargetLock.range());
        PacketDistributor.sendToServer(new HelicopterControlPayload(vehicle,lease,sequence++,driver?(mc.options.keyUp.isDown()?1:0)-(mc.options.keyDown.isDown()?1:0):0,
                driver?(mc.options.keyLeft.isDown()?1:0)-(mc.options.keyRight.isDown()?1:0):0,Mth.wrapDegrees(aim.yaw()),Mth.clamp(aim.pitch(),-90,90),actions));
        switchWeapon=false;
    }
    public static void hud(net.minecraft.client.gui.GuiGraphics graphics,BlackwatchHelicopter craft){
        var mc=Minecraft.getInstance();if(mc.options.hideGui||mc.screen!=null||mc.player==null||com.codex.blacklight.client.TacticalCameraController.active())return;
        var lines=new java.util.ArrayList<Component>();
        var colors=new java.util.ArrayList<Integer>();
        int slot=craft.pilot().slot(mc.player.getUUID());
        int rounds=craft.controlData().getInt("Rounds"),rockets=craft.controlData().getInt("Rockets");
        int rl=craft.controlData().getInt("RapidLeft"),rr=craft.controlData().getInt("RapidRight");
        lines.add(Component.translatable("hud.blacklight.air_status",Math.round(craft.health()),360,Component.translatable("seat.blacklight."+(slot==0?"pilot":slot==1?"copilot":"passenger"))));
        colors.add(0xFFEBF2E4);
        lines.add(Component.translatable("hud.blacklight.air_ammo",rounds,rockets));
        colors.add((rounds<=0||rockets<=0)?0xFFFFB84D:0xFFEBF2E4);
        lines.add(Component.translatable("hud.blacklight.air_rapid",rl,rr));
        colors.add((rl+rr<=0)?0xFFFFB84D:0xFFEBF2E4);
        Component weapon=Component.translatable(craft.controlData().getBoolean("RapidSelected")?"hud.blacklight.air_70mm":"hud.blacklight.air_hellfire");
        boolean weaponOp=slot==1||(slot==0&&craft.pilot().occupant(1)==null);
        if(weaponOp){
            Component switchKey=Component.translatable("tutorial.blacklight.unbound");
            for(var km:mc.options.keyMappings){
                if("key.blacklight.vehicle_next_ammo".equals(km.getName())&&!km.isUnbound()){
                    switchKey=km.getTranslatedKeyMessage();
                    break;
                }
            }
            lines.add(Component.translatable("hud.blacklight.air_weapon",weapon,switchKey));
        }else{
            lines.add(Component.translatable("hud.blacklight.air_weapon_observer",weapon));
        }
        colors.add(0xFFEBF2E4);
        if(craft.phase()==BlackwatchHelicopter.Phase.REARM){
            lines.add(Component.translatable("hud.blacklight.air_rearming"));
            colors.add(0xFF7BE88C);
        }else if(craft.phase()==BlackwatchHelicopter.Phase.EMERGENCY_LAND||craft.phase()==BlackwatchHelicopter.Phase.EXFIL){
            lines.add(Component.translatable("hud.blacklight.air_divert_emergency"));
            colors.add(0xFFFFB84D);
        }else if(rounds<=0&&rockets<=0&&rl+rr<=0){
            lines.add(Component.translatable("hud.blacklight.air_winchester"));
            colors.add(0xFFFF5E57);
        }
        if(craft.pilot().hijack().active()){lines.add(Component.translatable("hud.blacklight.air_hijack",Math.min(100,craft.pilot().hijack().ticks()*100/76)));colors.add(0xFFFFB84D);}
        else if(slot==0 && craft.rotor()<.99F){lines.add(Component.translatable("hud.blacklight.air_starting",Math.round(craft.rotor()*100)));colors.add(0xFF9AD8FF);}
        int maxW=Math.min(256,graphics.guiWidth()<420?graphics.guiWidth()/2-12:graphics.guiWidth()-20),y=Math.max(28,com.codex.blacklight.client.UtilityPowerControls.hudBottom()+6);
        var rows=new java.util.ArrayList<net.minecraft.util.FormattedCharSequence>();
        var rowColors=new java.util.ArrayList<Integer>();
        int contentW=120;
        for(int li=0;li<lines.size();li++){
            int col=colors.get(li);
            for(var r:mc.font.split(lines.get(li),maxW-12)){rows.add(r);rowColors.add(col);contentW=Math.max(contentW,mc.font.width(r));}
        }
        int boxW=Math.min(maxW,contentW+16),boxH=rows.size()*10+10;
        int bx=6,by=y-5;
        int availH=graphics.guiHeight()-46-by;
        if(availH<12)return;
        float scale=(boxH>availH)?(availH/(float)Math.max(1,boxH)):1.0F;
        int scaledH=Math.min(availH,(int)Math.ceil(boxH*scale));
        com.codex.blacklight.client.PrototypeHealthHud.reserve(bx,by,bx+(int)Math.ceil(boxW*scale),by+scaledH);
        graphics.pose().pushPose();
        try {
            if(scale<1.0F){graphics.pose().translate(bx,by,0);graphics.pose().scale(scale,scale,1F);graphics.pose().translate(-bx,-by,0);}
            graphics.fill(bx,by,bx+boxW,by+boxH,0xCC0D141A);
            graphics.fill(bx,by,bx+2,by+boxH,(rounds<=0&&rockets<=0&&rl+rr<=0)?0xFFFF5E57:0xFFF0C46C);
            graphics.renderOutline(bx,by,boxW,boxH,0x883A4E58);
            for(int ri=0;ri<rows.size();ri++){graphics.drawString(mc.font,rows.get(ri),bx+7,y,rowColors.get(ri),false);y+=10;}
        } finally {
            graphics.pose().popPose();
        }
    }
    private HelicopterControls(){}
}
