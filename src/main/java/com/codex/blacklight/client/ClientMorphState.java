package com.codex.blacklight.client;

import com.codex.blacklight.disguise.CapturedSkill;
import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.network.MorphPayloads;
import java.util.List;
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
    private static com.codex.blacklight.disguise.DisguiseLibrary pendingRepair;
    private static long retryNs;

    public static void acceptLibraryEdit(MorphPayloads.LibraryEdit edit) {
        var p=Minecraft.getInstance().player;
        if(p==null || !p.getUUID().equals(edit.owner()))return;
        var current=com.codex.blacklight.registry.ModAttachments.getData(p,com.codex.blacklight.registry.ModAttachments.DISGUISE_LIBRARY);
        var next=edit.apply(current);
        if(next==null){
            if(pendingRepair!=current)requestRepair(current);
            return;
        }
        pendingRepair=null;
        com.codex.blacklight.registry.ModAttachments.setData(p,com.codex.blacklight.registry.ModAttachments.DISGUISE_LIBRARY,next);
    }

    private static void requestRepair(com.codex.blacklight.disguise.DisguiseLibrary current){
        pendingRepair=current;
        retryNs=System.nanoTime()+2_000_000_000L;
        com.codex.blacklight.forge.PacketDistributor.sendToServer(new MorphPayloads.LibraryRefresh(current.revision()));
    }

    private static void checkRepair(Minecraft mc) {
        if(pendingRepair==null)return;
        var p=mc.player;
        if(p==null || mc.level==null || com.codex.blacklight.registry.ModAttachments.getData(p,com.codex.blacklight.registry.ModAttachments.DISGUISE_LIBRARY)!=pendingRepair){
            pendingRepair=null;
            return;
        }
        if(System.nanoTime()-retryNs>=0)requestRepair(pendingRepair);
    }

    private record CooldownEntry(long readyAtTick, int durationTicks) {}

    private static final Map<UUID, Integer> PLAYER_TO_BODY = new ConcurrentHashMap<>();
    private static final it.unimi.dsi.fastutil.ints.Int2ObjectMap<UUID> BODY_TO_PLAYER =
            it.unimi.dsi.fastutil.ints.Int2ObjectMaps.synchronize(new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>());
    private static final Map<Integer, CooldownEntry> SKILL_COOLDOWNS = new ConcurrentHashMap<>();
    private static final Map<Player, String> DIMENSION_KEYS = new java.util.WeakHashMap<>();
    private static java.lang.ref.WeakReference<Player> lastLocalPlayer = new java.lang.ref.WeakReference<>(null);
    private static String lastLocalDisguiseKey = "";
    private static List<CapturedSkill> lastLocalSkills = List.of();
    private static int lastCapsBodyId = Integer.MIN_VALUE;
    private static com.codex.blacklight.disguise.DisguiseIdentity lastCapsIdentity = com.codex.blacklight.disguise.DisguiseIdentity.EMPTY;
    private static com.codex.blacklight.disguise.MorphMovementProfile.Capabilities lastCaps =
            com.codex.blacklight.disguise.MorphMovementProfile.Capabilities.NONE;

    static {
        MorphBodyManager.registerClientChecks(ClientMorphState::isAnyTrackedBody, ClientMorphState::isLocalPlayersBody);
        MorphBodyManager.registerClientBodyLookup(ClientMorphState::bodyEntity);
    }

    private ClientMorphState() {}

    public static void clearClientState() {
        PLAYER_TO_BODY.clear();
        BODY_TO_PLAYER.clear();
        SKILL_COOLDOWNS.clear();
        DIMENSION_KEYS.clear();
        lastLocalPlayer = new java.lang.ref.WeakReference<>(null);
        lastLocalDisguiseKey = "";
        lastLocalSkills = List.of();
        lastCapsBodyId = Integer.MIN_VALUE;
        lastCapsIdentity = com.codex.blacklight.disguise.DisguiseIdentity.EMPTY;
        lastCaps = com.codex.blacklight.disguise.MorphMovementProfile.Capabilities.NONE;
    }

    public static void acceptBodySync(MorphPayloads.MorphBodySyncPayload payload) {
        Integer prev = PLAYER_TO_BODY.remove(payload.playerId());
        if (prev != null) {
            int prevId = prev;
            if (payload.playerId().equals(BODY_TO_PLAYER.get(prevId))) {
                BODY_TO_PLAYER.remove(prevId);
            }
        }
        if (payload.bodyEntityId() >= 0) {
            PLAYER_TO_BODY.put(payload.playerId(), payload.bodyEntityId());
            BODY_TO_PLAYER.put(payload.bodyEntityId(), payload.playerId());
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.player != null && payload.playerId().equals(mc.player.getUUID())
                && (prev != null || payload.bodyEntityId() >= 0)) {
            mc.player.refreshDimensions();
        }
    }

    /** Returns liquid biomass coat {coverage, reshape} when this live morph body belongs to a currently morphing owner. */
    public static float[] morphCoatParams(Entity entity, float partial) {
        if (BODY_TO_PLAYER.isEmpty() || !(entity instanceof Mob) || entity.level() == null) return null;
        UUID ownerId = BODY_TO_PLAYER.get(entity.getId());
        if (ownerId == null) return null;
        Player owner = entity.level().getPlayerByUUID(ownerId);
        if (owner == null || !com.codex.blacklight.disguise.DisguiseSystem.morphing(owner)) return null;
        var morph = com.codex.blacklight.registry.ModAttachments.getData(owner, com.codex.blacklight.registry.ModAttachments.DISGUISE_MORPH);
        float progress = morph.progress(owner.level().getGameTime(), partial);
        boolean incoming = com.codex.blacklight.disguise.DisguiseSystem.active(owner) == morph.entering();
        return com.codex.blacklight.client.renderer.MorphTendrilVfx.bodyCoatParams(progress, incoming);
    }

    public static void acceptCooldownSync(MorphPayloads.MorphCooldownSyncPayload payload) {
        if (payload.slotIndex() < 0) {
            clearLocalCooldowns();
            return;
        }
        // A fresh body can announce its old deadlines before the next client tick.
        var mc=Minecraft.getInstance();
        if(mc!=null && mc.player!=null)alignSlots(mc.player);
        SKILL_COOLDOWNS.put(payload.slotIndex(), new CooldownEntry(payload.readyAtTick(), payload.durationTicks()));
    }

    private static String dimensionKey(com.codex.blacklight.disguise.DisguiseIdentity id){
        return id.valid()?id.type() + ":" + id.profile().stats().width() + ":" + id.profile().stats().height()
                + ":" + id.profile().stats().eyeHeight():"";
    }
    private static void alignSlots(Player local){
        boolean localActive = com.codex.blacklight.disguise.DisguiseSystem.active(local);
        com.codex.blacklight.disguise.DisguiseIdentity localId = localActive
                ? com.codex.blacklight.registry.ModAttachments.getData(local, com.codex.blacklight.registry.ModAttachments.DISGUISE_IDENTITY)
                : com.codex.blacklight.disguise.DisguiseIdentity.EMPTY;
        String localKey = dimensionKey(localId);
        var skills = localId.profile().skills();
        if (lastLocalPlayer.get() != local || !local.isAlive() || !localKey.equals(lastLocalDisguiseKey)
                || !MorphSkillInput.sameCooldownSlots(lastLocalSkills, skills)) {
            lastLocalPlayer = new java.lang.ref.WeakReference<>(local);
            lastLocalDisguiseKey = localKey;
            if (!SKILL_COOLDOWNS.isEmpty() || MorphKeyRouter.chargingSlot() >= 0) {
                clearLocalCooldowns();
            }
        }
        lastLocalSkills = skills;
    }
    public static void clearLocalCooldowns() {
        SKILL_COOLDOWNS.clear();
        MorphKeyRouter.clearClientState();
    }

    public static long cooldownRemainingTicks(int slotIndex, long gameTime) {
        CooldownEntry entry = SKILL_COOLDOWNS.get(slotIndex);
        return entry == null ? 0L : Math.max(0L, entry.readyAtTick() - gameTime);
    }

    public static int cooldownDurationTicks(int slotIndex) {
        CooldownEntry entry = SKILL_COOLDOWNS.get(slotIndex);
        return entry == null ? 0 : entry.durationTicks();
    }

    public static float cooldownProgress(int slotIndex, long gameTime, int fallbackDurationTicks) {
        CooldownEntry entry = SKILL_COOLDOWNS.get(slotIndex);
        if (entry == null) return 0.0F;
        long rem = Math.max(0L, entry.readyAtTick() - gameTime);
        if (rem <= 0L) return 0.0F;
        int dur = entry.durationTicks() > 0 ? entry.durationTicks() : Math.max(1, fallbackDurationTicks);
        return net.minecraft.util.Mth.clamp((float) rem / Math.max(1, dur), 0.0F, 1.0F);
    }

    public static com.codex.blacklight.disguise.MorphMovementProfile.Capabilities activeCapabilities(Player player) {
        if (player == null || !com.codex.blacklight.disguise.DisguiseSystem.active(player)) {
            return com.codex.blacklight.disguise.MorphMovementProfile.Capabilities.NONE;
        }
        Mob body = bodyEntity(player);
        int bodyId = body != null ? body.getId() : -1;
        com.codex.blacklight.disguise.DisguiseIdentity id =
                com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.DISGUISE_IDENTITY);
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && player != mc.player) {
            return com.codex.blacklight.disguise.MorphMovementProfile.resolve(body, id);
        }
        if (bodyId != lastCapsBodyId || !java.util.Objects.equals(id, lastCapsIdentity)) {
            lastCapsBodyId = bodyId;
            lastCapsIdentity = id;
            lastCaps = com.codex.blacklight.disguise.MorphMovementProfile.resolve(body, id);
        }
        return lastCaps;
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
        return entity != null && BODY_TO_PLAYER.containsKey(entity.getId());
    }

    @SubscribeEvent
    public static void onEntityLeave(net.minecraftforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel() == null || !event.getLevel().isClientSide()) return;
        int entityId = event.getEntity().getId();
        UUID owner = BODY_TO_PLAYER.remove(entityId);
        if (owner != null) {
            PLAYER_TO_BODY.remove(owner, entityId);
        }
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
        checkRepair(mc);
        if (mc.level == null) {
            DIMENSION_KEYS.clear();
            return;
        }
        for (Player p : mc.level.players()) {
            boolean active = com.codex.blacklight.disguise.DisguiseSystem.active(p);
            com.codex.blacklight.disguise.DisguiseIdentity id = active
                    ? com.codex.blacklight.registry.ModAttachments.getData(p, com.codex.blacklight.registry.ModAttachments.DISGUISE_IDENTITY)
                    : com.codex.blacklight.disguise.DisguiseIdentity.EMPTY;
            String key = dimensionKey(id);
            if (!key.equals(DIMENSION_KEYS.get(p))) {
                DIMENSION_KEYS.put(p, key);
                p.refreshDimensions();
            }
            Mob body = bodyEntity(p);
            if (body != null) {
                syncBodyOnClient(p, body);
            }
        }
        Player local = mc.player;
        if (local != null) {
            alignSlots(local);
            if (com.codex.blacklight.disguise.DisguiseSystem.active(local)) {
                tickSpeciesLocomotion(mc, local);
            }
        }
    }

    private static void syncBodyOnClient(Player player, Mob body) {
        body.noPhysics = true;
        body.setNoGravity(true);
        body.setPos(player.getX(), player.getY(), player.getZ());
        body.xo = player.xo;
        body.yo = player.yo;
        body.zo = player.zo;
        body.xOld = player.xOld;
        body.yOld = player.yOld;
        body.zOld = player.zOld;
        net.minecraft.world.phys.Vec3 vel = player.getDeltaMovement();
        if (player != Minecraft.getInstance().player && vel.horizontalDistanceSqr() < 1.0E-6D) {
            vel = new net.minecraft.world.phys.Vec3(player.getX() - player.xo, player.getY() - player.yo, player.getZ() - player.zo);
        }
        body.setDeltaMovement(vel);
        body.setOnGround(player.onGround());
        body.setYRot(com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(body, player.getYRot()));
        body.yRotO = com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(body, player.yRotO);
        if (body instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon) {
            body.setXRot(0.0F);
            body.xRotO = 0.0F;
        } else {
            body.setXRot(player.getXRot());
            body.xRotO = player.xRotO;
        }
        body.yBodyRot = com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(body, player.yBodyRot);
        body.yBodyRotO = com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(body, player.yBodyRotO);
        body.yHeadRot = com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(body, player.yHeadRot);
        body.yHeadRotO = com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(body, player.yHeadRotO);
        body.setPose(player.getPose());
        body.setShiftKeyDown(player.isShiftKeyDown());
        body.setSprinting(player.isSprinting());
        body.setSwimming(player.isSwimming());
        if (body instanceof net.minecraft.world.entity.monster.Spider spider) {
            spider.setClimbing(player.horizontalCollision);
        }
        if (body instanceof net.minecraft.world.entity.ambient.Bat bat && bat.isResting()) {
            bat.setResting(false);
        }
        body.attackAnim = player.attackAnim;
        body.oAttackAnim = player.oAttackAnim;
        body.swinging = player.swinging;
        body.swingTime = player.swingTime;
        body.hurtTime = player.hurtTime;
        body.hurtDuration = player.hurtDuration;
        double dx = player.getX() - player.xo;
        double dz = player.getZ() - player.zo;
        float dispSpeed = (float) Math.min(1.0D, Math.hypot(dx, dz) * 4.0D);
        float horizSpeed = Math.max(dispSpeed, player.walkAnimation.speed());
        if (!player.onGround() && !player.isInWater()) horizSpeed *= 0.35F;
        body.walkAnimation.update(horizSpeed, 0.5F);
        if (body instanceof com.codex.blacklight.entity.BlacklightInfectedHost host) {
            host.syncMorphFootfall(player);
        }
    }

    private static void tickSpeciesLocomotion(Minecraft mc, Player player) {
        if (player.getAbilities().flying || player.isSpectator() || player.isPassenger()) return;
        com.codex.blacklight.disguise.MorphMovementProfile.Capabilities caps = activeCapabilities(player);
        com.codex.blacklight.disguise.DisguiseIdentity id =
                com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.DISGUISE_IDENTITY);

        if (com.codex.blacklight.disguise.MorphOrgans.gliding(bodyEntity(player),player)) {
            var v=player.getDeltaMovement();
            double limit=com.codex.blacklight.disguise.MorphOrgans.DESCENT;
            if(v.y < -limit)player.setDeltaMovement(v.x,-limit,v.z);
            player.resetFallDistance();
            return;
        }

        if (caps.wallClimber()
                && player.horizontalCollision && !player.isInWater() && !player.isInLava()) {
            net.minecraft.world.phys.Vec3 v = player.getDeltaMovement();
            if (player.isShiftKeyDown()) {
                player.setDeltaMovement(v.x, 0.0D, v.z);
                player.resetFallDistance();
            } else if (player.zza > 0.05F || Math.hypot(player.getX() - player.xo, player.getZ() - player.zo) > 0.01D) {
                player.setDeltaMovement(v.x, 0.24D, v.z);
                player.resetFallDistance();
            }
        }

        if (caps.fullFlier()
                && !player.isInWater() && !player.isInLava()) {
            boolean jumpDown = mc.screen == null && (mc.options.keyJump.isDown()
                    || (player instanceof net.minecraft.client.player.LocalPlayer lp && lp.input.jumping)
                    || SkillBindings.down(mc.options.keyJump));
            boolean sneakDown = mc.screen == null && (mc.options.keyShift.isDown()
                    || (player instanceof net.minecraft.client.player.LocalPlayer lp && lp.input.shiftKeyDown)
                    || SkillBindings.down(mc.options.keyShift));
            boolean isDragon = caps.dragon();
            if (player.onGround()) {
                if (jumpDown) {
                    net.minecraft.world.phys.Vec3 v = player.getDeltaMovement();
                    player.setDeltaMovement(v.x, Math.max(v.y, isDragon ? 0.56D : 0.44D), v.z);
                    player.setOnGround(false);
                    player.resetFallDistance();
                }
            } else {
                net.minecraft.world.phys.Vec3 v = player.getDeltaMovement();
                double vx = v.x;
                double vy = v.y;
                double vz = v.z;
                double flySpeed = isDragon
                        ? (player.isSprinting() ? 0.95D : 0.64D)
                        : (player.isSprinting() ? 0.62D : 0.42D);
                double maxRise = isDragon ? 0.60D : 0.44D;
                double maxDive = isDragon ? -0.60D : -0.44D;
                net.minecraft.world.phys.Vec3 look = player.getLookAngle();
                double inputF = player.zza;
                double inputS = player.xxa;
                double inputLen = Math.hypot(inputF, inputS);
                if (inputLen > 0.05D) {
                    double nf = inputF / inputLen;
                    double ns = inputS / inputLen;
                    float flyYaw = com.codex.blacklight.client.camera.PrototypeChaseCamera.ownsView()
                            ? com.codex.blacklight.client.camera.PrototypeChaseCamera.controlYaw()
                            : player.getYRot();
                    float rad = flyYaw * net.minecraft.util.Mth.DEG_TO_RAD;
                    double sin = net.minecraft.util.Mth.sin(rad);
                    double cos = net.minecraft.util.Mth.cos(rad);
                    double targetX = (ns * cos - nf * sin) * flySpeed;
                    double targetZ = (nf * cos + ns * sin) * flySpeed;
                    vx = net.minecraft.util.Mth.lerp(0.45D, vx, targetX);
                    vz = net.minecraft.util.Mth.lerp(0.45D, vz, targetZ);
                } else {
                    vx *= 0.78D;
                    vz *= 0.78D;
                }
                if (jumpDown) {
                    vy = Math.min(maxRise, Math.max(0.22D, vy + 0.14D));
                } else if (sneakDown) {
                    vy = Math.max(maxDive, vy - 0.14D);
                } else if (inputF > 0.05F && Math.abs(look.y) > 0.14D) {
                    double pitchVy = look.y * flySpeed * 0.85D;
                    vy = net.minecraft.util.Mth.lerp(0.35D, vy, pitchVy);
                } else {
                    vy *= 0.65D;
                }
                player.setDeltaMovement(vx, vy, vz);
                player.resetFallDistance();
                if (!player.isSilent() && player.tickCount % 16 == 0) {
                    if (isDragon) {
                        player.level().playLocalSound(player.getX(), player.getY(), player.getZ(),
                                net.minecraft.sounds.SoundEvents.ENDER_DRAGON_FLAP,
                                net.minecraft.sounds.SoundSource.PLAYERS, 0.32F, 0.95F, false);
                    } else if (player.getBbWidth() >= 1.2F
                            || (id != null && "minecraft:phantom".equals(com.codex.blacklight.disguise.MorphMovementProfile.normalizeTypeId(id.type())))) {
                        player.level().playLocalSound(player.getX(), player.getY(), player.getZ(),
                                net.minecraft.sounds.SoundEvents.PHANTOM_FLAP,
                                net.minecraft.sounds.SoundSource.PLAYERS, 0.28F, 1.0F, false);
                    }
                }
            }
        } else if (caps.glider()
                && !player.onGround() && !player.isInWater() && !player.isInLava()
                && player.getDeltaMovement().y < -0.10D) {
            net.minecraft.world.phys.Vec3 v = player.getDeltaMovement();
            player.setDeltaMovement(v.x, -0.10D, v.z);
            player.resetFallDistance();
        }

        if (caps.breatheUnderwater()
                && (player.isUnderWater() || player.isInWater())) {
            player.setAirSupply(player.getMaxAirSupply());
        }
        if (caps.aquatic()
                && player.isInWater()) {
            boolean jumpDown = mc.screen == null && (mc.options.keyJump.isDown()
                    || (player instanceof net.minecraft.client.player.LocalPlayer lp && lp.input.jumping)
                    || SkillBindings.down(mc.options.keyJump));
            boolean sneakDown = mc.screen == null && (mc.options.keyShift.isDown()
                    || (player instanceof net.minecraft.client.player.LocalPlayer lp && lp.input.shiftKeyDown)
                    || SkillBindings.down(mc.options.keyShift));
            double inputF = player.zza;
            double inputS = player.xxa;
            double inputLen = Math.hypot(inputF, inputS);
            if (inputLen > 0.05D || jumpDown || sneakDown || player.isSwimming()) {
                net.minecraft.world.phys.Vec3 look = player.getLookAngle().normalize();
                double targetSpeed = player.isSprinting() ? 0.42D : 0.28D;
                float swimYaw = com.codex.blacklight.client.camera.PrototypeChaseCamera.ownsView()
                        ? com.codex.blacklight.client.camera.PrototypeChaseCamera.controlYaw()
                        : player.getYRot();
                float rad = swimYaw * net.minecraft.util.Mth.DEG_TO_RAD;
                double sin = net.minecraft.util.Mth.sin(rad);
                double cos = net.minecraft.util.Mth.cos(rad);
                double vx = 0.0D;
                double vy = 0.0D;
                double vz = 0.0D;
                if (inputLen > 0.05D) {
                    double nf = inputF / inputLen;
                    double ns = inputS / inputLen;
                    vx = (ns * cos - nf * sin) * targetSpeed;
                    vz = (nf * cos + ns * sin) * targetSpeed;
                    if (inputF > 0.05F) {
                        vy = look.y * targetSpeed;
                    }
                }
                if (jumpDown) vy = Math.max(vy, targetSpeed * 0.85D);
                else if (sneakDown) vy = Math.min(vy, -targetSpeed * 0.85D);
                net.minecraft.world.phys.Vec3 cur = player.getDeltaMovement();
                player.setDeltaMovement(
                        net.minecraft.util.Mth.lerp(0.28D, cur.x, vx),
                        net.minecraft.util.Mth.lerp(0.28D, cur.y, vy),
                        net.minecraft.util.Mth.lerp(0.28D, cur.z, vz));
            }
        }
    }
}
