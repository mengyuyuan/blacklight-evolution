package com.codex.blacklight.city;

import com.codex.blacklight.network.TheaterSkylinePayload;
import com.codex.blacklight.network.TheaterSkylinePayload.Hotspot;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Low-frequency (every 40 ticks / 2s) read-only theater summary broadcaster
 * powering Living City Massing lights, Tier 3 skyline battle FX, and crisis atmosphere.
 */
@EventBusSubscriber(modid = "blacklight")
public final class TheaterSkylineSync {
    private TheaterSkylineSync() {}

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player instanceof net.neoforged.neoforge.common.util.FakePlayer) return;
        if ((player.tickCount + player.getId()) % 40 != 0 || !player.isAlive()) return;
        ServerLevel level = player.serverLevel();
        if (!MilitaryCampaignSystem.supported(level) && !CityTravel.isCity(level.dimension())
                && !CrisisDistrict.lab(level.dimension())) return;
        PacketDistributor.sendToPlayer(player, buildSnapshot(level));
    }

    public static TheaterSkylinePayload buildSnapshot(ServerLevel level) {
        var data = MilitaryCampaignData.get(level);
        int[] states = new int[12];
        var hotspots = new ArrayList<Hotspot>();

        int crisisStage = 0;
        if (CrisisDistrict.lab(level.dimension())) {
            for (var ward : CrisisDistrict.get(level).allWards()) {
                crisisStage = Math.max(crisisStage, ward.stage + 1);
            }
        }
        var outbreak = com.codex.blacklight.infection.OutbreakData.get(level.getServer());
        if (outbreak.active()) {
            long ageMinutes = outbreak.elapsed(level.getServer().overworld().getGameTime()) / 1200L;
            crisisStage = Math.max(crisisStage, Math.clamp(1 + (int) (ageMinutes / 10L), 1, 5));
        }

        // Evaluate 12 Futian districts from live territories, posts, and active operations.
        int fallenDistricts = 0;
        for (var territory : data.territories.values()) {
            if (territory.anchor == null) continue;
            var d = FutianDistricts.at(territory.anchor.getX(), territory.anchor.getZ());
            int idx = d == null ? -1 : d.id() - 1;
            if (territory.occupied) {
                if (idx >= 0 && idx < states.length) {
                    states[idx] = TheaterSkylinePayload.DISTRICT_RED;
                }
                if (hotspots.size() < TheaterSkylinePayload.MAX_HOTSPOTS) {
                    hotspots.add(new Hotspot(territory.anchor.getX(), Math.max(76, territory.anchor.getY() + 18),
                            territory.anchor.getZ(), TheaterSkylinePayload.HOTSPOT_RED_SPORE, 90, 0, 0));
                }
            }
        }

        BlockPos navalOrigin = HarborLayout.post(true);
        for (var post : data.posts().toList()) {
            var d = FutianDistricts.at(post.box.getX(), post.box.getZ());
            int idx = d == null ? -1 : d.id() - 1;
            var army = data.theaters.get(post.watch);
            var front = army == null ? null : army.fronts.get(post.id);
            boolean strained = front != null && (front.pressure > 0 || !"HEALTHY".equals(front.supplyState));
            boolean underAttack = StrategicHordeSystem.committed(data, post.id) || post.retreat > 0 || strained;
            if (underAttack) {
                if (idx >= 0 && idx < states.length && states[idx] < TheaterSkylinePayload.DISTRICT_CONTESTED) {
                    states[idx] = TheaterSkylinePayload.DISTRICT_CONTESTED;
                }
                if (hotspots.size() < TheaterSkylinePayload.MAX_HOTSPOTS) {
                    hotspots.add(new Hotspot(post.box.getX(), Math.max(78, post.box.getY() + 16), post.box.getZ(),
                            TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE, 85, navalOrigin.getX(), navalOrigin.getZ()));
                }
                if (hotspots.size() < TheaterSkylinePayload.MAX_HOTSPOTS && CitySystem.futian(level)) {
                    hotspots.add(new Hotspot(post.box.getX(), Math.max(82, post.box.getY() + 20), post.box.getZ(),
                            TheaterSkylinePayload.HOTSPOT_ARTILLERY, 80, navalOrigin.getX(), navalOrigin.getZ()));
                }
            } else if (idx >= 0 && idx < states.length && states[idx] == TheaterSkylinePayload.DISTRICT_GREEN
                    && post.stock == 0 && post.waiting > 0) {
                states[idx] = TheaterSkylinePayload.DISTRICT_YELLOW;
            }
        }

        // Active marching strategic horde wings trigger contested smoke + heli patrol hotspots.
        for (var army : data.hordes.values()) {
            for (var wing : army.wings()) {
                if (wing.operation == null || (wing.marching <= 0 && wing.field.isEmpty())) continue;
                var dest = StrategicHordeSystem.destination(data, wing);
                if (dest == null) continue;
                var d = FutianDistricts.at(dest.getX(), dest.getZ());
                int idx = d == null ? -1 : d.id() - 1;
                if (idx >= 0 && idx < states.length && states[idx] < TheaterSkylinePayload.DISTRICT_CONTESTED) {
                    states[idx] = TheaterSkylinePayload.DISTRICT_CONTESTED;
                }
                int intensity = Math.clamp(40 + (int) Math.min(60, Math.log10(Math.max(10, wing.marching + wing.field.size())) * 12), 40, 100);
                if (hotspots.size() < TheaterSkylinePayload.MAX_HOTSPOTS) {
                    hotspots.add(new Hotspot(dest.getX(), Math.max(84, dest.getY() + 18), dest.getZ(),
                            TheaterSkylinePayload.HOTSPOT_HELI_PATROL, intensity, navalOrigin.getX(), navalOrigin.getZ()));
                }
            }
        }

        // Infrastructure power blackout check on Futian crisis sandbox / city
        if (CitySystem.futian(level)) {
            for (int s : states) if (s >= TheaterSkylinePayload.DISTRICT_RED) fallenDistricts++;
            if (fallenDistricts >= 3) crisisStage = Math.max(crisisStage, 3);
            if (fallenDistricts >= 6) crisisStage = Math.max(crisisStage, 4);
            if (fallenDistricts >= 9) crisisStage = Math.max(crisisStage, 5);
            // Blackout adjacent districts when crisis >= 4 and severe stress hits civic/utilities
            if (crisisStage >= 4) {
                for (int i = 0; i < 10; i++) {
                    if (states[i] == TheaterSkylinePayload.DISTRICT_YELLOW) {
                        states[i] = TheaterSkylinePayload.DISTRICT_BLACKOUT;
                    }
                }
            }
        }

        return new TheaterSkylinePayload(level.dimension().location(), crisisStage, states, hotspots);
    }
}
