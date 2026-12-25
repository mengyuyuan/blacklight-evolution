package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.ContactEffectsQueue;
import com.codex.blacklight.network.ContactEffectsPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import java.util.*;
import com.codex.blacklight.client.renderer.ContactMix.Priority;
import com.codex.blacklight.client.ShaderPackCompat;

/** Releases all visual/audio layers together when the displayed world reaches the contact tick. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class ContactEffectsPresentation {
    private static final ContactEffectsQueue<ContactEffectsPayload> QUEUE=new ContactEffectsQueue<>();
    private static ClientLevel world;
    private static final ContactMix MIX = new ContactMix();
    public record Receipt(long serial,long tick,double shown,int kind,int surfaceCount,int soundCount){}
    private static final ArrayDeque<Receipt> RECEIPTS=new ArrayDeque<>();
    private ContactEffectsPresentation(){}
    public static List<Receipt> receipts(){return List.copyOf(RECEIPTS);}
    public static void accept(ContactEffectsPayload packet){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null)return;world(mc.level);
        var p=packet.flash();if(mc.player.position().distanceToSqr(p.x(),p.y(),p.z())>96*96)return;
        QUEUE.add(mc.level.getGameTime(),packet.tick(),packet.serial(),packet);
    }
    private static void world(ClientLevel next){if(next!=world){world=next;MIX.clear();QUEUE.clear();RECEIPTS.clear();ContactTerrainDebris.clear();}}
    @SubscribeEvent public static void unload(net.neoforged.neoforge.event.level.LevelEvent.Unload e){if(e.getLevel()==world)world(null);}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void beforeEffects(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES || ShaderPackCompat.shadowPass() || QUEUE.size()==0)return;
        var mc=Minecraft.getInstance();world(mc.level);if(world==null||mc.player==null)return;
        double time=ContactEffectsQueue.renderTime(world.getGameTime(),e.getPartialTick().getGameTimeDeltaPartialTick(false));
        QUEUE.drain(time,p->FlyerContactPresentation.ready(p,time,e.getPartialTick().getGameTimeDeltaPartialTick(false))&&StalkerContactPresentation.ready(p,time,e.getPartialTick().getGameTimeDeltaPartialTick(false))&&BruteContactPresentation.ready(p,time,e.getPartialTick().getGameTimeDeltaPartialTick(false)),p->show(p,time));
    }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post e){
        ContactTerrainDebris.tick();
    }
    @SubscribeEvent public static void debris(RenderLevelStageEvent e){
        if(e.getStage()!=ShaderPackCompat.effectStage() || ShaderPackCompat.shadowPass())return;
        var mc=Minecraft.getInstance();if(mc.level==null)return;
        ContactTerrainDebris.render(e.getPoseStack(),e.getCamera().getPosition(),ContactEffectsQueue.renderTime(mc.level.getGameTime(),e.getPartialTick().getGameTimeDeltaPartialTick(false)));
    }
    private static int quality(Minecraft mc) {
        return switch (mc.options.particles().get()) {
            case MINIMAL -> 0;
            case DECREASED -> 1;
            default -> 2;
        };
    }

    private static void show(ContactEffectsPayload p, double time) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null || mc.player == null) return;
        while (RECEIPTS.size() >= 128) RECEIPTS.removeFirst();
        RECEIPTS.addLast(new Receipt(p.serial(), p.tick(), time, p.kind(), p.terrain().size(), p.sounds().size()));

        MIX.begin(level.getGameTime());
        var hit = p.flash();
        double distance = mc.player.distanceToSqr(hit.x(), hit.y(), hit.z());
        if (p.tissue()!=null) distance=com.codex.blacklight.client.SceneDetail.contactDistance(p.tissue().victim(),distance);
        boolean accent = p.heavy() || p.kind() == ContactEffectsPayload.GUARD
                || p.kind() == ContactEffectsPayload.BOSS_WEAK || p.kind() == ContactEffectsPayload.BOSS_BREAK;
        var priority = distance > 18*18 ? Priority.DISTANT : accent ? Priority.ACCENT : Priority.NEAR;
        int quality = quality(mc);
        if (p.kind() == ContactEffectsPayload.GROUND) {
            if (distance < 64*64 && MIX.wave(hit.x(), hit.y(), hit.z(), priority)) {
                CombatImpactRenderer.acceptAt(hit, time);
                ground(level, p, time, distance, quality, priority);
            }
        } else if (p.kind() == ContactEffectsPayload.GUARD) {
            CombatImpactRenderer.acceptAt(hit, time);
        }
        // Keep every victim and its own pose. Only shed redundant environmental layers.
        if (p.tissue() != null) InfectedImpactVisuals.acceptAt(p.tissue(), time);

        if (distance < 36*36 && p.kind() >= ContactEffectsPayload.BOSS_ARMOR
                && p.kind() <= ContactEffectsPayload.BOSS_BREAK) {
            boolean armor = p.kind() == ContactEffectsPayload.BOSS_ARMOR;
            boolean broken = p.kind() == ContactEffectsPayload.BOSS_BREAK;
            var state = armor ? net.minecraft.world.level.block.Blocks.DEEPSLATE.defaultBlockState()
                    : net.minecraft.world.level.block.Blocks.NETHER_WART_BLOCK.defaultBlockState();
            int requested = broken ? 22 : p.kind() == ContactEffectsPayload.BOSS_WEAK ? 10 : 3;
            if (quality == 1 || distance > 18*18) requested = (requested + 1) / 2;
            if (quality == 0) requested = Math.min(2, requested);
            int pieces = MIX.take(requested, quality, priority);
            double speed = broken ? .42 : armor ? .14 : .22;
            var particle = new BlockParticleOption(ParticleTypes.BLOCK, state);
            for (int i = 0; i < pieces; i++)
                level.addParticle(particle, hit.x(), hit.y(), hit.z(), (level.random.nextDouble()-.5)*speed,
                        .035+level.random.nextDouble()*speed, (level.random.nextDouble()-.5)*speed);
            if (armor && MIX.take(1, quality, priority) > 0)
                level.addParticle(ParticleTypes.CRIT, hit.x(), hit.y(), hit.z(), 0, .08, 0);
        }
        if (p.kind() == ContactEffectsPayload.OBSTACLE) {
            int stride = ContactMix.stride(distance, quality);
            if (stride > 0) for (var s : p.terrain()) {
                int count = MIX.take(14 / stride, quality, priority);
                if (count == 0) break;
                var particle = new BlockParticleOption(ParticleTypes.BLOCK, Block.stateById(s.state()));
                double vx = Math.cos(s.angle()) * .2, vz = Math.sin(s.angle()) * .2;
                for (int i = 0; i < count; i++)
                    level.addParticle(particle, s.x(), s.y(), s.z(), vx+(level.random.nextDouble()-.5)*.08,
                            (level.random.nextDouble()-.3)*.18, vz+(level.random.nextDouble()-.5)*.08);
            }
        }
        for (var sound : p.sounds()) {
            if (sound.volume() <= 0) continue;
            var event = BuiltInRegistries.SOUND_EVENT.get(sound.id());
            if (event == null) continue;
            float gain = MIX.gain(sound.id(), hit.x(), hit.y(), hit.z(), priority);
            if (gain > 0) level.playLocalSound(hit.x(), hit.y(), hit.z(), event, SoundSource.HOSTILE,
                    sound.volume() * gain, sound.pitch(), false);
        }
    }

    private static void ground(ClientLevel level, ContactEffectsPayload p, double time, double distance,
                               int quality, Priority priority) {
        int step = ContactMix.stride(distance, quality);
        if (step == 0) return;
        for (var s : p.terrain()) {
            if (s.index() % step != 0) continue;
            int dust = s.index() % (4 * step) == 0 ? quality : 0;
            int count = MIX.take(1 + dust, quality, priority);
            if (count == 0) break;
            var state = Block.stateById(s.state());
            double dx = Math.cos(s.angle()), dz = Math.sin(s.angle()), speed = .12 + s.ring()*.055;
            level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, state), s.x(), s.y()+.05, s.z(),
                    dx*speed, .18+s.ring()*.05, dz*speed);
            for (int i = 1; i < count; i++)
                level.addParticle(com.codex.blacklight.registry.ModParticles.CONTACT_DUST.get(),
                        s.x(), s.y()+.08, s.z(), dx*.035, .025, dz*.035);
            if (s.ring() == 1 && s.index() % ((p.heavy() ? 2 : 4) * step) == 0
                    && MIX.fragment(quality, priority)) {
                // Vary launch height and size without consuming world RNG or changing the sampled material.
                double variation = .76 + .24 * Math.sin(s.index() * 12.82 + p.serial() * .37);
                float size = (float)((p.heavy() ? .44 : .27) * variation);
                ContactTerrainDebris.spawn(state, new Vec3(s.x(), s.y()+size*.6+.05, s.z()),
                        new Vec3(dx*.15, (p.heavy() ? .36 : .25) * (.70+.3*variation), dz*.15),
                        size, p.heavy() ? 16 : 12, time);
            }
        }
    }
}
