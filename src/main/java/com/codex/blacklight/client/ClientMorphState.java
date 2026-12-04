package com.codex.blacklight.client;

import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.network.MorphPayloads;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/** Client-side live symbiont body tracking and skill cooldown mirror. Reset via ClientSessionCleanup. */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ClientMorphState {
    private static final Map<UUID, Integer> PLAYER_TO_BODY = new ConcurrentHashMap<>();
    private static final Map<Integer, Long> SKILL_COOLDOWNS = new ConcurrentHashMap<>();

    static {
        MorphBodyManager.registerClientChecks(ClientMorphState::isAnyTrackedBody, ClientMorphState::isLocalPlayersBody);
    }

    private ClientMorphState() {}

    public static void clearClientState() {
        PLAYER_TO_BODY.clear();
        SKILL_COOLDOWNS.clear();
    }

    public static void acceptBodySync(MorphPayloads.MorphBodySyncPayload payload) {
        if (payload.bodyEntityId() < 0) {
            PLAYER_TO_BODY.remove(payload.playerId());
        } else {
            PLAYER_TO_BODY.put(payload.playerId(), payload.bodyEntityId());
        }
    }

    public static void acceptCooldownSync(MorphPayloads.MorphCooldownSyncPayload payload) {
        SKILL_COOLDOWNS.put(payload.slotIndex(), payload.readyAtTick());
    }

    public static void clearLocalCooldowns() {
        SKILL_COOLDOWNS.clear();
    }

    public static long cooldownRemainingTicks(int slotIndex, long gameTime) {
        long until = SKILL_COOLDOWNS.getOrDefault(slotIndex, 0L);
        return Math.max(0L, until - gameTime);
    }

    public static Mob bodyEntity(Player player) {
        if (player == null || player.level() == null) return null;
        Integer entityId = PLAYER_TO_BODY.get(player.getUUID());
        if (entityId == null || entityId < 0) return null;
        Entity e = player.level().getEntity(entityId);
        return e instanceof Mob m && m.isAlive() && !m.isRemoved() ? m : null;
    }

    public static boolean isLocalPlayersBody(Entity entity) {
        if (entity == null) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        Integer id = PLAYER_TO_BODY.get(mc.player.getUUID());
        if (id != null && id == entity.getId()) return true;
        return entity.getPersistentData().getBoolean("BlacklightMorphBody")
                && entity.getPersistentData().hasUUID("BlacklightMorphOwner")
                && mc.player.getUUID().equals(entity.getPersistentData().getUUID("BlacklightMorphOwner"));
    }

    public static boolean isAnyTrackedBody(Entity entity) {
        if (entity == null) return false;
        if (entity.getPersistentData().getBoolean("BlacklightMorphBody")
                || entity.getPersistentData().getBoolean("BlacklightMorphAimTarget")) {
            return true;
        }
        return PLAYER_TO_BODY.containsValue(entity.getId());
    }

    public static boolean shouldHideInFirstPerson(Entity entity) {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null
                && mc.options.getCameraType().isFirstPerson()
                && !ShaderPackCompat.shadowPass()
                && isLocalPlayersBody(entity);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) return;
        Mob body = bodyEntity(player);
        if (body == null) return;
        body.setPos(player.getX(), player.getY(), player.getZ());
        body.xo = player.xo;
        body.yo = player.yo;
        body.zo = player.zo;
        body.setDeltaMovement(player.getDeltaMovement());
        body.setOnGround(player.onGround());
        body.setYRot(player.getYRot());
        body.yRotO = player.yRotO;
        body.setXRot(player.getXRot());
        body.xRotO = player.xRotO;
        body.yBodyRot = player.yBodyRot;
        body.yBodyRotO = player.yBodyRotO;
        body.yHeadRot = player.yHeadRot;
        body.yHeadRotO = player.yHeadRotO;
        body.setPose(player.getPose());
        body.setShiftKeyDown(player.isShiftKeyDown());
        body.setSprinting(player.isSprinting());
        body.setSwimming(player.isSwimming());
        body.noPhysics = true;
        float horizSpeed = (float) Math.min(1.0D, player.getDeltaMovement().horizontalDistance() * 4.0D);
        if (!player.onGround()) horizSpeed *= 0.35F;
        body.walkAnimation.update(horizSpeed, 0.5F);
    }
}
