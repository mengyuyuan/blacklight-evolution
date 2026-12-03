package com.codex.blacklight.client;

import com.codex.blacklight.mixin.client.PrototypeCameraAccess;
import com.codex.blacklight.network.SwarmCommandPayload;
import com.codex.blacklight.network.SwarmStatePayload;
import com.codex.blacklight.network.SwarmCampaignStatePayload;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ClientSwarmCommands {
    static final KeyMapping COMMAND_WHEEL = binding("command_wheel", GLFW.GLFW_KEY_GRAVE_ACCENT);
    static final KeyMapping PANEL = binding("swarm_command", GLFW.GLFW_KEY_SEMICOLON);
    static final KeyMapping RECALL = binding("swarm_recall", GLFW.GLFW_KEY_APOSTROPHE);
    static final KeyMapping FOCUS = binding("swarm_focus", GLFW.GLFW_KEY_COMMA);
    static final KeyMapping ARMY=binding("army_desk",GLFW.GLFW_KEY_LEFT_BRACKET);
    static final KeyMapping ATLAS=binding("city_atlas",GLFW.GLFW_KEY_RIGHT_BRACKET);
    static final KeyMapping RETURN_TO_BODY=binding("command_return",GLFW.GLFW_KEY_END);
    static final KeyMapping NEXT_SQUAD=binding("swarm_next",GLFW.GLFW_KEY_BACKSLASH);
    static final KeyMapping MILITARY_RTS=binding("military_rts",GLFW.GLFW_KEY_O);
    static final KeyMapping FLYER_PROJECTION=binding("flyer_projection",GLFW.GLFW_KEY_I);
    static final KeyMapping DRONE_POD=binding("drone_pod",GLFW.GLFW_KEY_K);
    static final KeyMapping BESTIARY=binding("field_bestiary",GLFW.GLFW_KEY_PERIOD);
    static int group = 1;
    private static Object lastLevel;
    private static int requestedFocus=-1, markedTarget=-1, markUntil;
    private static List<Integer> responders=List.of();
    private static boolean chooseSquad;
    private static SwarmStatePayload lastState;
    private static int wheelHoldTicks;
    private static boolean wheelWasDown, wheelOpened;
    private static final int WHEEL_HOLD_THRESHOLD = 7;

    private ClientSwarmCommands() {}
    public static void sandbox(com.codex.blacklight.network.SandboxBoard b){
        var mc=Minecraft.getInstance();
        if(b.state().equals("stage")&&mc.screen instanceof CrisisLaunchScreen s)s.current(b.stage(),b.at());
        if(b.state().equals("locate")&&canCommand(mc))mc.setScreen(new FieldDeskScreen(cityDesk(mc),null,b.at(),null));
    }

    private static KeyMapping binding(String name, int key) {
        return new KeyMapping("key.blacklight." + name, InputConstants.Type.KEYSYM, key, "key.categories.blacklight");
    }

    @SubscribeEvent public static void register(RegisterKeyMappingsEvent event) {
        event.register(COMMAND_WHEEL);
        event.register(PANEL);
        event.register(RECALL);
        event.register(FOCUS);
        event.register(ARMY);event.register(ATLAS);
        event.register(RETURN_TO_BODY);
        event.register(NEXT_SQUAD);
        event.register(MILITARY_RTS);
        event.register(FLYER_PROJECTION);
        event.register(DRONE_POD);
        event.register(BESTIARY);
    }

    @SubscribeEvent public static void returnToBody(ScreenEvent.KeyPressed.Pre event){
        if(!RETURN_TO_BODY.matches(event.getKeyCode(),event.getScanCode()))return;
        var screen=event.getScreen();
        if(screen instanceof CommandBoardScreen||screen instanceof MindCommandScreen||screen instanceof MusterScreen
                ||screen instanceof FieldDeskScreen||screen instanceof SwarmCommandScreen||screen instanceof SwarmWheelScreen
                ||screen instanceof MilitaryRtsScreen||screen instanceof FieldBestiaryScreen){
            event.setCanceled(true);
            TacticalCameraController.exitToFirstPerson();
            Minecraft.getInstance().setScreen(null);
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (lastLevel != mc.level) {
            group = 1;chooseSquad=false;
            requestedFocus=markedTarget=-1;responders=List.of();
            lastState=null;
            wheelHoldTicks=0;wheelWasDown=false;wheelOpened=false;
            lastLevel = mc.level;
        }
        if (!TacticalCameraController.ownsLiveInput()) {
            handleCommandWheelKey(mc);
            while (PANEL.consumeClick()) {
                if (mc.screen == null && canCommand(mc)) mc.setScreen(new MindCommandScreen(null));
            }
            while(ARMY.consumeClick())if(mc.screen==null&&canCommand(mc)){
                if(com.codex.blacklight.city.CommandAccess.wearingOfficer(mc.player))mc.setScreen(new FieldDeskScreen(SwarmReservePanel.Desk.ARMY,null,null,null));
                else mc.player.displayClientMessage(CommandDesk.txt("officer_required"),true);
            }
            while(ATLAS.consumeClick())if(mc.screen==null&&canCommand(mc)){
                if(net.minecraft.client.gui.screens.Screen.hasShiftDown())mc.player.connection.sendCommand("blacklightcity crisis watch locate");
                else mc.setScreen(new FieldDeskScreen(cityDesk(mc),null,null,null));}
            while(NEXT_SQUAD.consumeClick())if(mc.screen==null&&canCommand(mc)){
                chooseSquad=true;
                SwarmCommandPayload.send("status",group,-1,null,List.of());
            }
            while (RECALL.consumeClick()) {
                if (mc.screen == null && canCommand(mc)) {
                    requestedFocus=markedTarget=-1;responders=List.of();
                    SwarmCommandPayload.send("follow", group, -1, null, List.of());
                }
            }
            while (FOCUS.consumeClick()) if (mc.screen == null && canCommand(mc)) {
                var locked = ClientTargetLock.target();
                var camera=mc.gameRenderer.getMainCamera();
                int target = locked != null ? locked.getId() : aim(mc,camera.getPosition(),Vec3.directionFromRotation(camera.getXRot(),camera.getYRot()),64).entity();
                requestedFocus=target;markedTarget=-1;responders=List.of();markUntil=mc.player.tickCount+40;
                SwarmCommandPayload.send("focus", group, target, null, List.of());
            }
        } else {
            wheelWasDown = false;
            wheelHoldTicks = 0;
            wheelOpened = false;
            while (COMMAND_WHEEL.consumeClick()) {}
            while (PANEL.consumeClick()) {}
            while (ARMY.consumeClick()) {}
            while (ATLAS.consumeClick()) {}
            while (NEXT_SQUAD.consumeClick()) {}
            while (RECALL.consumeClick()) {}
            while (FOCUS.consumeClick()) {}
        }
        while (MILITARY_RTS.consumeClick()) {
            if (mc.screen == null && canCommand(mc)) TacticalCameraController.enterMilitaryRts();
        }
        while (FLYER_PROJECTION.consumeClick()) {
            if (mc.screen == null && canCommand(mc)) TacticalCameraController.requestFlyerProjection();
        }
        while (DRONE_POD.consumeClick()) {
            if (mc.screen == null && canCommand(mc)) {
                if (TacticalCameraController.mode() == TacticalCameraController.Mode.DIRECTOR_DRONE) {
                    // Inside Director Drone, Shift is vertical descend; let G/Esc handle mode switch cleanly
                    if (!net.minecraft.client.gui.screens.Screen.hasShiftDown()) {
                        TacticalCameraController.requestMilitaryDronePod();
                    }
                } else if (net.minecraft.client.gui.screens.Screen.hasShiftDown()) {
                    if (!mc.player.isPassenger()) {
                        TacticalCameraController.enterDirectorDrone();
                    }
                } else {
                    TacticalCameraController.requestMilitaryDronePod();
                }
            }
        }
        while (RETURN_TO_BODY.consumeClick()) {
            if (TacticalCameraController.active()) TacticalCameraController.exitToFirstPerson();
        }
        while (BESTIARY.consumeClick()) {
            if (mc.screen == null && mc.level != null && mc.player != null) {
                if (TacticalCameraController.active()) TacticalCameraController.exitToFirstPerson();
                mc.setScreen(new FieldBestiaryScreen());
            }
        }
    }

    private static void handleCommandWheelKey(Minecraft mc) {
        boolean down = COMMAND_WHEEL.isDown();
        boolean clicked = false;
        while (COMMAND_WHEEL.consumeClick()) clicked = true;
        if (mc.screen != null) {
            if (!down) { wheelWasDown = false; wheelHoldTicks = 0; wheelOpened = false; }
            return;
        }
        if (down && canCommand(mc)) {
            if (!wheelWasDown) {
                wheelWasDown = true;
                wheelHoldTicks = 0;
                wheelOpened = false;
            }
            wheelHoldTicks++;
            if (!wheelOpened && wheelHoldTicks >= WHEEL_HOLD_THRESHOLD) {
                wheelOpened = true;
                boolean officer = com.codex.blacklight.city.CommandAccess.wearingOfficer(mc.player);
                boolean swarmActive = lastState != null && lastState.active();
                var camera = mc.gameRenderer.getMainCamera();
                var captured = aim(mc, camera.getPosition(), Vec3.directionFromRotation(camera.getXRot(), camera.getYRot()), 64);
                SwarmCommandPayload.send("status", group, -1, null, List.of());
                mc.setScreen(new SwarmWheelScreen(COMMAND_WHEEL, captured, officer, officer && !swarmActive));
            }
        } else if (wheelWasDown || clicked) {
            boolean tap = (!wheelWasDown && clicked) || (!wheelOpened && wheelHoldTicks > 0 && wheelHoldTicks < WHEEL_HOLD_THRESHOLD);
            wheelWasDown = false;
            wheelHoldTicks = 0;
            wheelOpened = false;
            if (tap && canCommand(mc)) {
                var camera = mc.gameRenderer.getMainCamera();
                var captured = aim(mc, camera.getPosition(), Vec3.directionFromRotation(camera.getXRot(), camera.getYRot()), 64);
                dispatchSmartPing(mc, captured, net.minecraft.client.gui.screens.Screen.hasShiftDown());
            }
        }
    }

    static void dispatchSmartPing(Minecraft mc, Aim captured, boolean shifted) {
        if (mc.player == null) return;
        boolean officer = com.codex.blacklight.city.CommandAccess.wearingOfficer(mc.player);
        boolean swarmActive = lastState != null && lastState.active();
        if (shifted) {
            if (officer && !swarmActive) {
                var pos = captured.ground() != null ? captured.ground() : mc.player.blockPosition();
                SwarmCommandPayload.send("officer_mark", group, captured.entity(), pos, List.of());
            } else {
                requestedFocus = markedTarget = -1;
                responders = List.of();
                SwarmCommandPayload.send("follow", group, -1, null, List.of());
            }
            return;
        }
        var locked = ClientTargetLock.target();
        int entityId = locked != null ? locked.getId() : captured.entity();
        boolean livingTarget = entityId >= 0 && mc.level.getEntity(entityId) instanceof LivingEntity;
        if (officer && !swarmActive) {
            var pos = captured.ground() != null ? captured.ground() : mc.player.blockPosition();
            SwarmCommandPayload.send("officer_mark", group, livingTarget ? entityId : -1, pos, List.of());
            return;
        }
        if (livingTarget) {
            requestedFocus = entityId;
            markedTarget = -1;
            responders = List.of();
            markUntil = mc.player.tickCount + 40;
            SwarmCommandPayload.send("focus", group, entityId, null, List.of());
        } else if (captured.ground() != null) {
            requestedFocus = markedTarget = -1;
            responders = List.of();
            SwarmCommandPayload.send("attack_move", group, -1, captured.ground(), List.of());
        } else {
            SwarmCommandPayload.send("follow", group, -1, null, List.of());
        }
    }

    static void requestNextSquad() {
        chooseSquad = true;
        SwarmCommandPayload.send("status", group, -1, null, List.of());
    }

    static SwarmReservePanel.Desk cityDesk(Minecraft mc){
        return com.codex.blacklight.city.CommandAccess.wearingOfficer(mc.player)?SwarmReservePanel.Desk.MILITARY_CITY:SwarmReservePanel.Desk.CITY;
    }
    static boolean canCommand(Minecraft mc) {
        return mc.level != null && mc.player != null && mc.getConnection() != null
                && mc.player.isAlive() && !mc.player.isPassenger() && mc.getCameraEntity() == mc.player;
    }

    public static void accept(SwarmStatePayload payload) {
        lastState = payload;
        if(chooseSquad){
            chooseSquad=false;
            var player=Minecraft.getInstance().player;
            if(player!=null&&payload.active()&&Minecraft.getInstance().screen==null){
                int[] counts=new int[4];
                for(var member:payload.members())if(member.group()>=1&&member.group()<=4)counts[member.group()-1]++;
                for(int i=1;i<=4;i++){
                    int next=(group-1+i)%4;
                    if(counts[next]>0){group=next+1;break;}
                }
                requestedFocus=markedTarget=-1;responders=List.of();
                player.displayClientMessage(CommandDesk.txt("field_squad",group,counts[group-1]),true);
            }
        }
        if(requestedFocus>=0){
            var player=Minecraft.getInstance().player;
            if(player!=null&&player.tickCount<markUntil){
                responders=payload.members().stream().filter(m->m.group()==group&&m.targetId()==requestedFocus&&"attack".equals(m.order())).map(SwarmStatePayload.Member::entityId).toList();
                if(!responders.isEmpty())markedTarget=requestedFocus;
            }
            requestedFocus=-1;
        }
        if (payload.active() && payload.tier() == 0) group = 1;
        if (Minecraft.getInstance().screen instanceof SwarmCommandScreen screen) screen.update(payload);
        if(Minecraft.getInstance().screen instanceof MindCommandScreen network)network.update(payload);
    }

    static List<Integer> responders(int tick){return tick<markUntil?responders:List.of();}
    static int markedTarget(){return markedTarget;}
    static SwarmStatePayload lastState(){return lastState;}

    public static void acceptReserve(SwarmCampaignStatePayload payload) {
        if (Minecraft.getInstance().screen instanceof SwarmCommandScreen screen) screen.updateReserve(payload);
        if(Minecraft.getInstance().screen instanceof FieldDeskScreen desk)desk.update(payload);
    }
    public static void acceptBook(com.codex.blacklight.network.FormationBook book){
        if(Minecraft.getInstance().screen instanceof FieldDeskScreen desk)desk.updateBook(book);
    }
    public static void acceptMind(com.codex.blacklight.network.MindWeb web){
        if(Minecraft.getInstance().screen instanceof MindCommandScreen screen)screen.update(web);
    }

    record Aim(int entity, BlockPos ground) {
        Component label(Minecraft mc) {
            var target = mc.level == null ? null : mc.level.getEntity(entity);
            if (target != null) return target.getDisplayName();
            if (ground != null) return Component.literal(ground.toShortString());
            return Component.translatable("screen.blacklight.swarm.no_target");
        }
    }

    static Aim bodyAim(Minecraft mc) {
        if (mc.hitResult instanceof EntityHitResult hit) return new Aim(hit.getEntity().getId(), null);
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            return new Aim(-1, hit.getBlockPos().relative(hit.getDirection()));
        }
        return aim(mc, mc.player.getEyePosition(), mc.player.getLookAngle(), 48);
    }

    static final int LAYER_ALL = 0, LAYER_STREET = 1, LAYER_ROOF = 2;
    static final int STREET_MAX_Y = 74;

    static boolean isPickableTarget(net.minecraft.world.entity.Entity entity) {
        if (entity == null || !entity.isAlive() || entity.isRemoved() || !entity.isPickable() || entity.isSpectator()) {
            return false;
        }
        if (entity instanceof LivingEntity) return true;
        if (entity instanceof com.codex.blacklight.entity.MilitaryVehicle mv) return mv.health() > 0;
        if (entity instanceof com.codex.blacklight.entity.BlackwatchHelicopter heli) return heli.health() > 0;
        if (entity instanceof com.codex.blacklight.entity.CivilianVehicle cv) return !cv.isWrecked();
        return false;
    }

    private static Aim aimForHit(EntityHitResult hit) {
        var e = hit.getEntity();
        // Always supply blockPosition ground fallback for non-LivingEntity vehicles so ground orders & Drone Pod strikes never drop!
        return new Aim(e.getId(), e instanceof LivingEntity ? null : e.blockPosition());
    }

    static Aim aimLayer(Minecraft mc, Vec3 from, Vec3 direction, double range, int layer) {
        if (layer == LAYER_ALL) return aim(mc, from, direction, range);
        var end = from.add(direction.scale(range));
        if (layer == LAYER_STREET) {
            var cursor = from;
            for (int hop = 0; hop < 8; hop++) {
                if (cursor.distanceToSqr(from) >= range * range) break;
                var block = mc.level.clip(new ClipContext(cursor, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
                var to = block.getLocation();
                var hit = ProjectileUtil.getEntityHitResult(mc.player, cursor, to, new AABB(cursor, to).inflate(1),
                        entity -> isPickableTarget(entity) && entity.getY() <= STREET_MAX_Y + 1.5,
                        cursor.distanceToSqr(to));
                if (hit != null) return aimForHit(hit);
                if (block.getType() != HitResult.Type.BLOCK) break;
                var surface = block.getBlockPos().relative(block.getDirection());
                if (surface.getY() <= STREET_MAX_Y) return new Aim(-1, surface);
                cursor = to.add(direction.scale(0.65));
            }
            return aim(mc, from, direction, range);
        }
        var block = mc.level.clip(new ClipContext(from, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        var to = block.getLocation();
        var hit = ProjectileUtil.getEntityHitResult(mc.player, from, to, new AABB(from, to).inflate(1),
                entity -> isPickableTarget(entity) && entity.getY() >= STREET_MAX_Y + 0.5,
                from.distanceToSqr(to));
        if (hit != null) return aimForHit(hit);
        if (block.getType() == HitResult.Type.BLOCK) {
            var surface = block.getBlockPos().relative(block.getDirection());
            if (surface.getY() >= STREET_MAX_Y + 1) return new Aim(-1, surface);
        }
        return aim(mc, from, direction, range);
    }

    static Aim aim(Minecraft mc, Vec3 from, Vec3 direction, double range) {
        var end = from.add(direction.scale(range));
        var block = mc.level.clip(new ClipContext(from, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        var to = block.getLocation();
        var hit = ProjectileUtil.getEntityHitResult(mc.player, from, to, new AABB(from, to).inflate(1),
                ClientSwarmCommands::isPickableTarget,
                from.distanceToSqr(to));
        if (hit != null) return aimForHit(hit);
        return new Aim(-1, block.getType() == HitResult.Type.BLOCK ? block.getBlockPos().relative(block.getDirection()) : null);
    }

    public static boolean tactical() {
        var mc = Minecraft.getInstance();
        return mc.screen instanceof SwarmCommandScreen screen && screen.tactical() && canCommand(mc);
    }

    public static void placeCamera(Camera camera, float partial) {
        var mc = Minecraft.getInstance();
        var screen = (SwarmCommandScreen) mc.screen;
        float yaw = screen.orbitYaw(mc.player.getViewYRot(partial), partial);
        float pitch = screen.pitch(partial);
        var pivot = mc.player.getPosition(partial).add(0, mc.player.getEyeHeight(), 0).add(screen.pan(partial));
        TacticalCameraController.placeSwarmCamera(camera, pivot, yaw, pitch, screen.distance());
    }

    @SubscribeEvent public static void capture(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            var screen = Minecraft.getInstance().screen;
            if (screen instanceof SwarmCommandScreen swarm && swarm.tactical()) {
                swarm.capture(event);
            } else if (screen instanceof MilitaryRtsScreen mil) {
                mil.capture(event);
            }
        }
    }

    @SubscribeEvent public static void hand(RenderHandEvent event) {
        if (tactical()) event.setCanceled(true);
    }

    @SubscribeEvent public static void fieldHud(RenderGuiLayerEvent.Pre event) {
        var mc = Minecraft.getInstance();
        boolean reserve = mc.screen instanceof SwarmCommandScreen swarm && swarm.reserveOpen();
        boolean desk = mc.screen instanceof FieldDeskScreen;
        if (!tactical() && !reserve && !desk) return;
        var layer = event.getName();
        if (layer.equals(VanillaGuiLayers.CROSSHAIR) || layer.equals(VanillaGuiLayers.HOTBAR)
                || layer.equals(VanillaGuiLayers.EXPERIENCE_BAR) || layer.equals(VanillaGuiLayers.EXPERIENCE_LEVEL)
                || layer.equals(VanillaGuiLayers.SELECTED_ITEM_NAME) || layer.equals(VanillaGuiLayers.EFFECTS)
                || layer.equals(VanillaGuiLayers.PLAYER_HEALTH) || layer.equals(VanillaGuiLayers.FOOD_LEVEL)
                || layer.equals(VanillaGuiLayers.ARMOR_LEVEL) || layer.equals(VanillaGuiLayers.OVERLAY_MESSAGE)
                || layer.equals(VanillaGuiLayers.CHAT)) {
            event.setCanceled(true);
        }
    }
}
