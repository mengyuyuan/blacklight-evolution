package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.firearms.FirearmControls;
import com.codex.blacklight.military.aircraft.HelicopterArmament;
import com.codex.blacklight.military.vehicle.VehicleWeaponDefinition;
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
    private static UUID cabinHint;
    static int lift(boolean pilot,boolean up,boolean down){
        if(!pilot||up==down)return 0;
        return up?VehicleControlAuthority.ASCEND:VehicleControlAuthority.DESCEND;
    }
    private static Component cabinKeys(Minecraft mc,int slot){
        var exit=FirearmControls.RELOAD;
        if(exit.isUnbound())return Component.translatable("hud.blacklight.air_unbound",mc.options.keyShift.getTranslatedKeyMessage());
        if(slot!=0)return Component.translatable("hud.blacklight.air_exit",exit.getTranslatedKeyMessage());
        return Component.translatable("hud.blacklight.air_lift",mc.options.keyJump.getTranslatedKeyMessage(),
                mc.options.keyShift.getTranslatedKeyMessage(),exit.getTranslatedKeyMessage());
    }
    private static int lastButtons;
    private static final Edges edges=new Edges();

    /** A click shorter than the 10 Hz heartbeat belongs to the seat that received it. */
    static final class Edges {
        private UUID owner;
        private int pressed;
        void tap(UUID token,boolean primary,boolean secondary){
            if(token==null||!token.equals(owner))pressed=0;
            owner=token;
            if(token==null)return;
            if(primary)pressed|=VehicleControlAuthority.PRIMARY_FIRE;
            if(secondary)pressed|=VehicleControlAuthority.SECONDARY_FIRE;
        }
        int take(UUID token){
            int clicks=token!=null&&token.equals(owner)?pressed:0;
            pressed=0;owner=null;
            return clicks;
        }
    }
    public static void tap(UUID token,boolean primary,boolean secondary){edges.tap(token,primary,secondary);}
    public static void dropTriggers(){edges.take(null);switchWeapon=false;}
    private record Sight(UUID craft,int tick,Vec3 point,HelicopterArmament.Sight state) {}
    private static Sight sight;
    public static void requestWeaponSwitch(){switchWeapon=true;}
    public static void clear(){cabinHint=null;sight=null;vehicle=null;lease=null;player=null;sequence=0;lastButtons=0;dropTriggers();}
    public static void update(BlackwatchHelicopter craft){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.screen!=null)return;
        // Vanilla displays the generic sneak-to-dismount hint on mount. Replace it once, including troop seats.
        if(!craft.getUUID().equals(cabinHint)&&craft.pilot().slot(mc.player.getUUID())>=0){
            cabinHint=craft.getUUID();
            mc.gui.setOverlayMessage(cabinKeys(mc,craft.pilot().slot(mc.player.getUUID())),false);
        }
        UUID token=craft.pilot().lease(mc.player.getUUID());if(token==null){dropTriggers();sight=null;return;}
        if(!token.equals(lease)||!craft.getUUID().equals(vehicle)||!mc.player.getUUID().equals(player)){lease=token;vehicle=craft.getUUID();player=mc.player.getUUID();sequence=0;}
        int taps=edges.take(token);
        int slot=craft.pilot().slot(player);boolean driver=slot==0,gunner=slot==1||driver&&craft.pilot().occupant(1)==null;
        // Toggle crouch is an on-foot preference. Descent always follows the held binding.
        boolean descending=driver&&!FirearmControls.RELOAD.isUnbound()&&(mc.options.toggleCrouch().get()
                ?com.codex.blacklight.client.SkillBindings.down(mc.options.keyShift):mc.options.keyShift.isDown());
        int actions=(gunner?taps:0)
                |(gunner&&com.codex.blacklight.client.VehicleControls.primaryDown()?VehicleControlAuthority.PRIMARY_FIRE:0)
                |(gunner&&com.codex.blacklight.client.VehicleControls.secondaryDown()?VehicleControlAuthority.SECONDARY_FIRE:0)
                |(gunner&&switchWeapon?VehicleControlAuthority.NEXT_AMMUNITION:0)
                |lift(driver,mc.options.keyJump.isDown(),descending);
        // The first packet and both trigger edges bypass the steady-state heartbeat.
        if(sequence!=0&&actions==lastButtons&&!switchWeapon&&(mc.player.tickCount&1)!=0)return;
        lastButtons=actions;
        var camera=mc.gameRenderer.getMainCamera();var look=camera.getLookVector();Vec3 from=camera.getPosition();
        double reach=com.codex.blacklight.military.aircraft.HelicopterCombat.weaponRange()+from.distanceTo(craft.position())+4;
        Vec3 to=from.add(look.x()*reach,look.y()*reach,look.z()*reach);
        var wall=mc.level.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));if(wall.getType()!=HitResult.Type.MISS)to=wall.getLocation();
        var hit=net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(mc.player,from,to,new AABB(from,to).inflate(1),e->e.getRootVehicle()!=craft&&e!=craft&&e.isPickable()&&!e.isSpectator(),from.distanceToSqr(to));
        if(hit!=null)to=hit.getLocation();
        var target=com.codex.blacklight.client.ClientTargetLock.entityTarget();
        var selection=target==null?null:com.codex.blacklight.client.ClientTargetLock.selection(target);
        var aim=com.codex.blacklight.military.aircraft.HelicopterManualAim.resolve(mc.player,craft,selection,to,com.codex.blacklight.client.ClientTargetLock.range());
        sight=gunner&&craft.rotor()>=.9F?sampleSight(mc,craft,aim.point()):null;
        // Free-aim packets carry bearing only. Never turn a point inside the
        // barrel into a distant shot beyond it. The server checks its own stops.
        if(gunner&&craft.weaponPoint(HelicopterArmament.GUN).distanceToSqr(aim.point())
                <=HelicopterArmament.BARREL_LENGTH*HelicopterArmament.BARREL_LENGTH)
            actions&=~VehicleControlAuthority.PRIMARY_FIRE;
        PacketDistributor.sendToServer(new HelicopterControlPayload(vehicle,lease,sequence++,driver?(mc.options.keyUp.isDown()?1:0)-(mc.options.keyDown.isDown()?1:0):0,
                driver?(mc.options.keyLeft.isDown()?1:0)-(mc.options.keyRight.isDown()?1:0):0,Mth.wrapDegrees(aim.yaw()),Mth.clamp(aim.pitch(),-90,90),actions));
        switchWeapon=false;
    }
    /** Reuse the chosen target and replicated bore. No per-frame world scans. */
    private static Sight sampleSight(Minecraft mc,BlackwatchHelicopter craft,Vec3 target){
        var frame=craft.gunFrame();
        var joint=craft.gunJoint();
        var pivot=frame.point(HelicopterArmament.GUN);
        var delta=target.subtract(pivot);
        var state=frame.sight(joint,delta);
        double range=VehicleWeaponDefinition.require("helicopter_30mm").weapon().range();
        double depth=Math.max(HelicopterArmament.BARREL_LENGTH,Math.min(range,delta.length()));
        Vec3 marker=pivot.add(frame.barrel(joint).scale(depth));
        var wall=mc.level.clip(new ClipContext(pivot,marker,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,craft));
        if(wall.getType()!=HitResult.Type.MISS){
            marker=wall.getLocation();
            if(pivot.distanceTo(marker)<=HelicopterArmament.BARREL_LENGTH)state=HelicopterArmament.Sight.BLOCKED;
        }
        return new Sight(craft.getUUID(),mc.player.tickCount,marker,state);
    }
    private static void drawSight(net.minecraft.client.gui.GuiGraphics g,Minecraft mc,BlackwatchHelicopter craft){
        if(sight==null||!craft.getUUID().equals(sight.craft())||mc.screen!=null
                ||mc.player.tickCount<sight.tick()||mc.player.tickCount-sight.tick()>3)return;
        int w=g.guiWidth(),h=g.guiHeight();
        boolean blocked=sight.state()==HelicopterArmament.Sight.BLOCKED;
        boolean moving=sight.state()==HelicopterArmament.Sight.SLEWING;
        int color=blocked?0xffff7451:moving?0xffffbc59:0xff99f3d9;
        if(blocked)g.drawCenteredString(mc.font,Component.translatable("hud.blacklight.sight.blocked"),w/2,h/2+19,color);
        var clip=com.codex.blacklight.client.TargetLockHud.handTarget(sight.point());
        if(clip==null||!clip.isFinite()||clip.w<=.00001F)return;
        var pt=com.codex.blacklight.client.WorldHudProjection.waypointBearing(clip);
        int x=Mth.clamp(Math.round((1+pt.x)*w*.5F),7,w-7);
        int y=Mth.clamp(Math.round((1-pt.y)*h*.5F),7,h-7);
        if(Math.abs(x-w/2)+Math.abs(y-h/2)<5)return;
        // Two small brackets mark the physical bore without covering the target.
        for(int sign=-1;sign<=1;sign+=2){
            int edge=x+4*sign;
            g.fill(edge-1,y-3,edge+2,y+4,0xb00b1014);
            g.fill(edge,y-2,edge+1,y+3,color);
        }
    }
    private static final com.codex.blacklight.client.VehicleHudPanels.Readout AIR=
            new com.codex.blacklight.client.VehicleHudPanels.Readout();
    public static void hud(net.minecraft.client.gui.GuiGraphics graphics,BlackwatchHelicopter craft){
        var mc=Minecraft.getInstance();if(mc.options.hideGui||mc.player==null)return;
        drawSight(graphics,mc,craft);
        AIR.begin(mc.font,graphics.guiWidth());int slot=craft.pilot().slot(mc.player.getUUID());
        AIR.add(Component.translatable("hud.blacklight.air_status",Math.round(craft.health()),360,Component.translatable("seat.blacklight."+(slot==0?"pilot":slot==1?"copilot":"passenger"))),0xFFE8EDD9);
        AIR.add(Component.translatable("hud.blacklight.air_ammo",craft.controlData().getInt("Rounds"),craft.controlData().getInt("Rockets")),0xFFE8EDD9);
        AIR.add(Component.translatable("hud.blacklight.air_rapid",craft.controlData().getInt("RapidLeft"),craft.controlData().getInt("RapidRight")),0xFFE8EDD9);
        Component weapon=Component.translatable(craft.controlData().getBoolean("RapidSelected")?"hud.blacklight.air_70mm":"hud.blacklight.air_hellfire");
        AIR.add(Component.translatable("hud.blacklight.air_weapon_observer",weapon),0xFFE8EDD9);
        if(slot==0 && craft.rotor()<.99F)AIR.add(Component.translatable("hud.blacklight.air_starting",Math.round(craft.rotor()*100)),0xFFE8EDD9);
        if(slot>=0)AIR.add(cabinKeys(mc,slot),0xFFF7D699);
        AIR.draw(graphics);
    }
    private HelicopterControls(){}
}
