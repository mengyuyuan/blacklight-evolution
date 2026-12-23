package com.codex.blacklight.city;

import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.MilitaryRole;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;

/** Reuses the disguise system's witness check and the existing expedition budget. */
public final class BlackwatchResponse {
    private static final Map<ServerPlayer, Signal> REPORTS = new WeakHashMap<>();
    private BlackwatchResponse() {}

    static final class Signal {
        final ResourceKey<Level> world;
        final ContactReport report = new ContactReport();
        BlockPos at;
        Signal(ServerLevel level) { world = level.dimension(); }
    }

    private static boolean witness(Mob mob, ServerPlayer player) {
        return mob instanceof MilitarySoldier soldier && soldier.isAlive() && !soldier.isNoAi()
                && !soldier.isAlliedTo(player) && !BlacklightInfectionSystem.isInfected(soldier);
    }

    public static void observe(ServerPlayer p, LivingEntity victim, boolean victimKnows,
                               List<? extends Mob> observers, boolean taken) {
        if (!(victim instanceof MilitarySoldier soldier) || p.isCreative() || p.isSpectator()
                || soldier.isAlliedTo(p) || BlacklightInfectionSystem.isInfected(soldier)
                || !MilitaryCampaignSystem.enabled(p.serverLevel()) || !MilitaryCampaignConfig.REINFORCEMENTS.get()
                || !MilitaryCampaignConfig.THREAT_RESPONSE.get()) return;
        if (!(victimKnows && witness(soldier,p)) && observers.stream().noneMatch(m -> witness(m,p))) return;
        var level = p.serverLevel();
        var signal = REPORTS.get(p);
        if (signal == null || signal.world != level.dimension()) {
            signal = new Signal(level);
            REPORTS.put(p,signal);
        }
        if (signal.report.observe(level.getGameTime(), taken || !victim.isAlive(),
                soldier.commandRole() != MilitaryRole.TROOPER)) signal.at = p.blockPosition().immutable();
    }

    static Signal dispatch(ServerLevel level) {
        if (REPORTS.isEmpty() || !MilitaryCampaignConfig.THREAT_RESPONSE.get()) return null;
        Signal selected = null;
        long now = level.getGameTime();
        for (var p : level.players()) {
            var s = REPORTS.get(p);
            if (s == null) continue;
            if (s.world != level.dimension() || !p.isAlive() || s.report.remaining(now) == 0) {
                REPORTS.remove(p);
                continue;
            }
            if (!s.report.ready(now) || p.isSpectator() || p.isCreative()
                    || DisguiseSystem.active(p) && !DisguiseSystem.exposedIdentity(p)
                    || p.blockPosition().distSqr(s.at)>96*96 || !MilitaryCampaignSystem.loaded(level,s.at)
                    || CityEcology.zone(level,s.at) != DistrictThreat.Zone.RED) continue;
            if (selected == null || s.report.remaining(now)>selected.report.remaining(now)) selected = s;
        }
        return selected;
    }
}
