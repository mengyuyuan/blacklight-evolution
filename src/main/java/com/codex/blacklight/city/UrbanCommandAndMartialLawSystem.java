package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.city.WardSimRules.CivicOrderState;
import com.codex.blacklight.city.WardSimRules.EscalationTier;
import com.codex.blacklight.city.WardSimRules.TheaterDirective;
import com.codex.blacklight.city.WardSimRules.WardState;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.military.MilitaryRole;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import com.codex.blacklight.military.vehicle.VehicleSounds;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Unified Military Escalation & Morale (R13-D), Martial Law Pedestrian Screening & Civic Order (R13-E),
 * and AI Theater Commander / Officer Command Chain (R13-F) director.
 * Strictly reads/updates WardSimLedger and existing TheaterArmy / MilitaryConstructionSystem APIs
 * without violating TheaterArmy or CityHouseholds conservation invariants.
 */
@EventBusSubscriber(modid = "blacklight")
public final class UrbanCommandAndMartialLawSystem {
    private static final Map<ServerLevel, Map<Long, Long>> COMMAND_DISRUPTED_UNTIL = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<Long, EscalationTier>> LAST_ESCALATION = new WeakHashMap<>();
    private static final Map<ServerLevel, Long> LAST_CURFEW_PA_DAY = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<Long, TheaterDirective>> ACTIVE_DIRECTIVES = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<UUID, Long>> SCAN_COOLDOWN = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<Long, Long>> PURGE_PA_COOLDOWN = new WeakHashMap<>();

    private UrbanCommandAndMartialLawSystem() {}

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        COMMAND_DISRUPTED_UNTIL.clear();
        LAST_ESCALATION.clear();
        LAST_CURFEW_PA_DAY.clear();
        ACTIVE_DIRECTIVES.clear();
        SCAN_COOLDOWN.clear();
        PURGE_PA_COOLDOWN.clear();
    }

    /** True if the sector's officer command chain is currently disrupted following an officer KIA. */
    public static boolean isCommandDisrupted(ServerLevel level, BlockPos pos) {
        var map = COMMAND_DISRUPTED_UNTIL.get(level);
        if (map == null) return false;
        long until = map.getOrDefault(CrisisDistrict.sector(pos), 0L);
        return level.getGameTime() < until;
    }

    public static TheaterDirective activeDirective(ServerLevel level, BlockPos pos) {
        var map = ACTIVE_DIRECTIVES.get(level);
        if (map == null) return TheaterDirective.STABLE;
        return map.getOrDefault(CrisisDistrict.sector(pos), TheaterDirective.STABLE);
    }

    /** Officer KIA command-chain disruption (60s cohesion dip until deputy assumes command). */
    @SubscribeEvent
    public static void onOfficerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof MilitarySoldier soldier) || soldier.isTrafficCrew()) return;
        if (!(soldier.level() instanceof ServerLevel level) || !UrbanTrafficDisasterSystem.supportsTraffic(level)) return;
        if (!FutianMap.inside(soldier.getBlockX(), soldier.getBlockZ())) return;
        var posting = soldier.getPersistentData().getCompound(TheaterCommand.POSTING);
        boolean isOfficer = soldier.commandRole() == MilitaryRole.OFFICER
                || soldier.commandRole() == MilitaryRole.COMMANDER
                || posting.getInt("grade") >= 1;
        if (!isOfficer) return;

        long now = level.getGameTime();
        long key = CrisisDistrict.sector(soldier.blockPosition());
        COMMAND_DISRUPTED_UNTIL.computeIfAbsent(level, k -> new HashMap<>()).put(key, now + 1200L);
        var ledger = WardSimLedger.get(level);
        WardState cur = ledger.stateOf(soldier.blockPosition(), now);
        ledger.updateSector(key, new WardState(
                cur.infection(), cur.hiveLevel(), cur.biomass(), cur.civilians(), cur.sheltered(),
                cur.garrison(), cur.ammo(), cur.food(), Math.max(0, cur.morale() - 14),
                cur.order(), Math.min(100, cur.heat() + 15), cur.power(), cur.lastSimTick()));
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(soldier) <= 96.0 * 96.0) {
                sp.displayClientMessage(Component.translatable("message.blacklight.command.officer_down"), true);
            }
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!UrbanTrafficDisasterSystem.supportsTraffic(level) || level.players().isEmpty()) return;
        long now = level.getGameTime();

        // 1. Pedestrian Viral Checkpoint Screening & Civic Order Unrest (every 40 ticks)
        if (now % 40L == 27L) {
            tickPedestrianCheckpointScreening(level, now);
            tickCivicOrderAndLogistics(level, now);
        }

        // 2. Military Escalation PA Alerts & Morale Withdrawal (every 120 ticks)
        if (now % 120L == 47L) {
            tickMilitaryEscalationAndMorale(level, now);
        }

        // 3. AI Theater Commander Strategic Assessment (every 600 ticks = 30s)
        if (now % 600L == 97L) {
            tickAiTheaterCommander(level, now);
        }
    }

    /** R13-E: Scans walking citizens and players passing through manned Military / Blackwatch checkpoints. */
    private static void tickPedestrianCheckpointScreening(ServerLevel level, long now) {
        var mcs = MilitaryConstructionSystem.getIfPresent(level);
        if (mcs == null) return;
        var ledger = WardSimLedger.get(level);

        for (var site : mcs.allSites()) {
            if ((site.kind != BlueprintKind.CHECKPOINT_LINE && site.kind != BlueprintKind.BLACKWATCH_OUTPOST)
                    || site.percentComplete() < 65) {
                continue;
            }
            BlockPos c = site.center();
            if (!FutianMap.inside(c.getX(), c.getZ()) || !level.isPositionEntityTicking(c)) continue;
            AABB guardBox = new AABB(c).inflate(14.0, 5.0, 14.0);
            var guards = level.getEntitiesOfClass(MilitarySoldier.class, guardBox,
                    s -> s.isAlive() && s.tacticsAvailable() && !BlacklightInfectionSystem.isInfected(s)
                            && !UrbanTrafficDisasterSystem.isTrafficSoldier(s));
            if (guards.isEmpty()) continue;

            AABB scanZone = new AABB(c).inflate(6.0, 3.0, 6.0);
            var scanCd = SCAN_COOLDOWN.computeIfAbsent(level, k -> new HashMap<>());
            if (scanCd.size() > 256) {
                scanCd.entrySet().removeIf(e -> now >= e.getValue());
            }
            // Screen walking civilians (with 200-tick per-entity cooldown to avoid alarm/heat spam)
            for (CityResident ped : level.getEntitiesOfClass(CityResident.class, scanZone,
                    r -> r.isAlive() && !r.isPassenger())) {
                if (BlacklightInfectionSystem.isInfected(ped)) {
                    if (now < scanCd.getOrDefault(ped.getUUID(), 0L)) continue;
                    scanCd.put(ped.getUUID(), now + 200L);
                    level.playSound(null, c, VehicleSounds.event("checkpoint_alarm"), SoundSource.HOSTILE, 0.95F, 1.05F);
                    level.sendParticles(ParticleTypes.CRIT, ped.getX(), ped.getY() + 1.5, ped.getZ(), 8, 0.3, 0.3, 0.3, 0.08);
                    ledger.addHeat(c, 12, now);
                    UrbanTrafficDisasterSystem.reportCivicIncident(level, ped.blockPosition());
                    for (MilitarySoldier g : guards) {
                        if (g.getTarget() == null) g.setTarget(ped);
                    }
                } else if (now % 120L == 27L) {
                    level.sendParticles(ParticleTypes.HAPPY_VILLAGER, ped.getX(), ped.getY() + 2.0, ped.getZ(),
                            1, 0.15, 0.1, 0.15, 0.01);
                }
            }
            // Screen walking Survival/Adventure players passing directly through the scanner gate (Creative bypass!)
            for (ServerPlayer sp : level.getEntitiesOfClass(ServerPlayer.class, scanZone,
                    p -> p.isAlive() && !p.isPassenger() && !p.isSpectator() && !p.isCreative())) {
                if (!BlacklightInfectionSystem.isInfected(sp)) continue;
                boolean humanAccepted = com.codex.blacklight.disguise.DisguiseSystem.acceptedIdentity(sp);
                if (humanAccepted) {
                    String fam = sp.getData(com.codex.blacklight.registry.ModAttachments.DISGUISE_IDENTITY).family();
                    humanAccepted = fam.equals("blackwatch") || fam.equals("military") || fam.equals("civilian");
                }
                if (!humanAccepted) {
                    if (now < scanCd.getOrDefault(sp.getUUID(), 0L)) continue;
                    scanCd.put(sp.getUUID(), now + 200L);
                    com.codex.blacklight.disguise.DisguiseSystem.detectedByScanner(sp);
                    level.playSound(null, c, VehicleSounds.event("checkpoint_alarm"), SoundSource.HOSTILE, 1.0F, 1.1F);
                    ledger.addHeat(c, 16, now);
                    sp.displayClientMessage(Component.translatable("message.blacklight.checkpoint.bio_detected"), true);
                    UrbanTrafficDisasterSystem.reportCivicIncident(level, sp.blockPosition());
                    int alerted = 0;
                    for (MilitarySoldier g : guards) {
                        if (g.getTarget() == null) {
                            g.setTarget(sp);
                            if (++alerted >= 3) break;
                        }
                    }
                }
            }
        }
    }

    /** R13-D/E: Supply trucks & Barracks honestly consume finite service stock to replenish sector ammo/food. */
    private static void tickCivicOrderAndLogistics(ServerLevel level, long now) {
        var ledger = WardSimLedger.get(level);
        var servicedTrucks = new java.util.HashSet<UUID>();
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            BlockPos pPos = player.blockPosition();
            if (!FutianMap.inside(pPos.getX(), pPos.getZ())) continue;

            AABB box = new AABB(pPos).inflate(56.0, 24.0, 56.0);
            for (MilitaryVehicle mv : level.getEntitiesOfClass(MilitaryVehicle.class, box,
                    v -> v.isAlive() && v.health() > 0 && v.serviceStock() > 0)) {
                if (!servicedTrucks.add(mv.getUUID())) continue;
                WardState cur = ledger.stateOf(mv.blockPosition(), now);
                if (mv.fieldEquipment() == FieldEquipment.WORKSHOP && cur.ammo() < 960 && mv.consumeServiceStock(1)) {
                    ledger.addAmmo(mv.blockPosition(), 35, now);
                } else if (mv.fieldEquipment() == FieldEquipment.KITCHEN && cur.food() < 960 && mv.consumeServiceStock(1)) {
                    ledger.addFood(mv.blockPosition(), 35, now);
                }
            }

            WardState st = ledger.stateOf(pPos, now);
            CivicOrderState orderState = WardSimRules.civicOrderState(st.order(), st.food());
            if (orderState == CivicOrderState.HOARDING_PROTEST || orderState == CivicOrderState.RIOT_LOCKDOWN) {
                int agitated = 0;
                for (CityResident r : level.getEntitiesOfClass(CityResident.class, box,
                        c -> c.isAlive() && !c.isPassenger() && !BlacklightInfectionSystem.isInfected(c))) {
                    level.sendParticles(ParticleTypes.ANGRY_VILLAGER, r.getX(), r.getY() + 2.05, r.getZ(),
                            1, 0.15, 0.1, 0.15, 0.0);
                    if (++agitated >= 5) break;
                }
            }
        }

        // PA Curfew Announcement at dusk (dayTime 12500..12700) in Stage 2+ zones inside Futian
        long dayNum = Math.floorDiv(level.getDayTime(), 24000L);
        long hour = Math.floorMod(level.getDayTime(), 24000L);
        if (hour >= 12500L && hour < 12700L && LAST_CURFEW_PA_DAY.getOrDefault(level, -1L) != dayNum) {
            boolean anyAlert = false;
            for (ServerPlayer sp : level.players()) {
                if (!FutianMap.inside(sp.getBlockX(), sp.getBlockZ())) continue;
                WardState st = ledger.stateOf(sp.blockPosition(), now);
                if (st.infection() >= 150 || st.heat() >= 25) {
                    sp.displayClientMessage(Component.translatable("message.blacklight.pa.curfew"), false);
                    anyAlert = true;
                }
            }
            if (anyAlert) {
                LAST_CURFEW_PA_DAY.put(level, dayNum);
            }
        }
    }

    /** R13-D: Sector heat escalation broadcasts, real QRF rally dispatches & morale withdrawal. */
    private static void tickMilitaryEscalationAndMorale(ServerLevel level, long now) {
        var ledger = WardSimLedger.get(level);
        var lastEsc = LAST_ESCALATION.computeIfAbsent(level, k -> new HashMap<>());
        var handledSectors = new java.util.HashSet<Long>();

        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            BlockPos pPos = player.blockPosition();
            if (!FutianMap.inside(pPos.getX(), pPos.getZ())) continue;

            long key = CrisisDistrict.sector(pPos);
            if (!handledSectors.add(key)) continue;

            WardState st = ledger.stateOf(pPos, now);
            EscalationTier tier = WardSimRules.escalationForHeat(st.heat());
            EscalationTier prev = lastEsc.put(key, tier);
            if (prev != null && tier.ordinal() > prev.ordinal() && tier.ordinal() >= EscalationTier.ARMORED_QRF.ordinal()) {
                Component alert = Component.translatable(
                        "message.blacklight.pa.escalation." + tier.name().toLowerCase(java.util.Locale.ROOT));
                for (ServerPlayer listener : level.players()) {
                    if (listener.isAlive() && CrisisDistrict.sector(listener.blockPosition()) == key) {
                        listener.displayClientMessage(alert, false);
                    }
                }
                // Rally existing idle regional infantry/armor toward the escalated hot sector (conservation-safe!)
                AABB qrfBox = new AABB(pPos).inflate(96.0, 28.0, 96.0);
                int ralliedInf = 0;
                for (MilitarySoldier qrf : level.getEntitiesOfClass(MilitarySoldier.class, qrfBox,
                        s -> s.isAlive() && s.tacticsAvailable() && !s.isPassenger() && s.getTarget() == null
                                && !s.hasActiveRtsOrder()
                                && !s.getPersistentData().hasUUID(MilitaryConstructionSystem.ENGINEER_TAG)
                                && s.getPersistentData().getLong(com.codex.blacklight.military.FieldMedicalEvacSystem.TAG_AWAITING_CASEVAC_SINCE) <= 0L
                                && !UrbanTrafficDisasterSystem.isTrafficSoldier(s)
                                && !MilitaryHomeSystem.ordered(s)
                                && !BlacklightInfectionSystem.isInfected(s))) {
                    if (qrf.blockPosition().distSqr(pPos) > 18 * 18) {
                        qrf.marchForDistrict(pPos, 6, 360);
                        if (++ralliedInf >= (tier == EscalationTier.HEAVY_ASSAULT ? 8 : 5)) break;
                    }
                }
            }

            // Optional Blackwatch Stage-5 Extreme Purge protocol (opt-in via blackwatchPurgeEnabled config, default false, NO nukes):
            // Rallies nearby Blackwatch squads on aggressive sweep, spikes sector heat to 100 & suppresses civic order.
            AABB area = new AABB(pPos).inflate(48.0, 20.0, 48.0);
            if (tier == EscalationTier.HEAVY_ASSAULT && st.infection() >= 850 && CityConfig.blackwatchPurgeEnabled()) {
                var purgeCd = PURGE_PA_COOLDOWN.computeIfAbsent(level, k -> new HashMap<>());
                if (now >= purgeCd.getOrDefault(key, 0L)) {
                    purgeCd.put(key, now + 2400L);
                    for (ServerPlayer listener : level.players()) {
                        if (listener.isAlive() && CrisisDistrict.sector(listener.blockPosition()) == key) {
                            listener.displayClientMessage(Component.translatable("message.blacklight.pa.escalation.heavy_assault"), false);
                        }
                    }
                    ledger.updateSector(key, new WardState(
                            st.infection(), st.hiveLevel(), st.biomass(), st.civilians(), st.sheltered(),
                            st.garrison(), st.ammo(), st.food(), st.morale(),
                            Math.max(0, st.order() - 10), 100, st.power(), st.lastSimTick()));
                    int rallied = 0;
                    for (MilitarySoldier bw : level.getEntitiesOfClass(MilitarySoldier.class, area,
                            s -> s.isAlive() && s.tacticsAvailable() && !s.isPassenger() && !BlacklightInfectionSystem.isInfected(s)
                                    && !s.hasActiveRtsOrder()
                                    && !s.getPersistentData().hasUUID(MilitaryConstructionSystem.ENGINEER_TAG)
                                    && s.getPersistentData().getLong(com.codex.blacklight.military.FieldMedicalEvacSystem.TAG_AWAITING_CASEVAC_SINCE) <= 0L
                                    && !UrbanTrafficDisasterSystem.isTrafficSoldier(s)
                                    && !MilitaryHomeSystem.ordered(s)
                                    && s.faction() == com.codex.blacklight.military.MilitaryFaction.BLACKWATCH)) {
                        bw.marchForDistrict(pPos, 6, 360);
                        if (++rallied >= 6) break;
                    }
                }
            }

            // Active officer-down command disruption imposes real combat hesitation & cohesion drop on nearby troopers
            if (isCommandDisrupted(level, pPos)) {
                int disrupted = 0;
                for (MilitarySoldier soldier : level.getEntitiesOfClass(MilitarySoldier.class, area,
                        s -> s.isAlive() && s.tacticsAvailable() && !s.isPassenger() && !BlacklightInfectionSystem.isInfected(s)
                                && !UrbanTrafficDisasterSystem.isTrafficSoldier(s)
                                && s.commandRole() == MilitaryRole.TROOPER)) {
                    soldier.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                            net.minecraft.world.effect.MobEffects.WEAKNESS, 130, 0, true, false));
                    if (soldier.getTarget() == null && !MilitaryHomeSystem.ordered(soldier)
                            && !soldier.getPersistentData().hasUUID(MilitaryConstructionSystem.ENGINEER_TAG)) {
                        soldier.clearRtsOrder();
                        soldier.holdDistrictSlot(soldier.blockPosition(), false);
                        soldier.getNavigation().stop();
                    }
                    level.sendParticles(ParticleTypes.SMOKE, soldier.getX(), soldier.getY() + 2.1, soldier.getZ(),
                            1, 0.1, 0.05, 0.1, 0.01);
                    if (++disrupted >= 6) break;
                }
            }

            // Morale withdrawal: shattered/low-morale soldiers near overwhelming infected pull back to barracks/checkpoint
            int nearbyInfected = level.getEntitiesOfClass(Mob.class, area,
                    m -> m.isAlive() && (m instanceof BlacklightCommonInfected || m instanceof BlacklightHunter
                            || BlacklightInfectionSystem.isInfected(m))).size();
            if (WardSimRules.shouldGarrisonWithdraw(st.morale(), st.ammo(), nearbyInfected)) {
                BlockPos fallback = findFallbackBase(level, pPos);
                if (fallback != null) {
                    int retreating = 0;
                    for (MilitarySoldier soldier : level.getEntitiesOfClass(MilitarySoldier.class, area,
                            s -> s.isAlive() && s.tacticsAvailable() && !s.isPassenger() && !BlacklightInfectionSystem.isInfected(s)
                                    && !s.hasActiveRtsOrder()
                                    && !s.getPersistentData().hasUUID(MilitaryConstructionSystem.ENGINEER_TAG)
                                    && s.getPersistentData().getLong(com.codex.blacklight.military.FieldMedicalEvacSystem.TAG_AWAITING_CASEVAC_SINCE) <= 0L
                                    && !UrbanTrafficDisasterSystem.isTrafficSoldier(s)
                                    && !MilitaryHomeSystem.ordered(s))) {
                        if (soldier.getHealth() < soldier.getMaxHealth() * 0.65F) {
                            soldier.withdrawForDistrict(fallback, 140);
                            if (++retreating >= 6) break;
                        }
                    }
                }
            }
        }
    }

    /** R13-F: AI Theater Commander periodically evaluates sectors and dispatches idle squads per active TheaterDirective. */
    private static void tickAiTheaterCommander(ServerLevel level, long now) {
        var ledger = WardSimLedger.getIfPresent(level);
        if (ledger == null) return;
        var campaign = MilitaryCampaignData.get(level);
        int totalReserve = 0;
        for (var army : campaign.theaters.values()) {
            for (int r : army.reserve) totalReserve += Math.max(0, r);
        }
        var dirMap = ACTIVE_DIRECTIVES.computeIfAbsent(level, k -> new HashMap<>());
        for (var entry : ledger.allSectors().entrySet()) {
            TheaterDirective directive = WardSimRules.evaluateTheaterDirective(entry.getValue(), totalReserve);
            dirMap.put(entry.getKey(), directive);
        }
        // Feed active directives into idle loaded soldiers around players
        var bData = BuildingInfectionData.get(level);
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            BlockPos pPos = player.blockPosition();
            if (!FutianMap.inside(pPos.getX(), pPos.getZ())) continue;
            TheaterDirective dir = activeDirective(level, pPos);
            if (dir == TheaterDirective.STABLE || isCommandDisrupted(level, pPos)) continue;
            BlockPos objective = null;
            if (dir == TheaterDirective.COUNTERATTACK_CLEAR) {
                double bestSq = 128.0 * 128.0;
                for (var col : bData.colonies) {
                    if (col.dead) continue;
                    double d2 = col.origin.distSqr(pPos);
                    if (d2 < bestSq) { bestSq = d2; objective = col.origin; }
                }
            } else if (dir == TheaterDirective.REINFORCE_HOLD || dir == TheaterDirective.TACTICAL_WITHDRAW) {
                objective = findFallbackBase(level, pPos);
            } else if (dir == TheaterDirective.RELIEF_EVACUATE) {
                objective = MilitaryConstructionSystem.isFutianTheater(level)
                        ? UrbanTrafficDisasterSystem.STADIUM_DROPOFF
                        : findFallbackBase(level, pPos);
            }
            if (objective == null) continue;
            AABB area = new AABB(pPos).inflate(48.0, 20.0, 48.0);
            int tasked = 0;
            for (MilitarySoldier soldier : level.getEntitiesOfClass(MilitarySoldier.class, area,
                    s -> s.isAlive() && s.tacticsAvailable() && !s.isPassenger() && s.getTarget() == null
                            && !s.hasActiveRtsOrder()
                            && !s.getPersistentData().hasUUID(MilitaryConstructionSystem.ENGINEER_TAG)
                            && s.getPersistentData().getLong(com.codex.blacklight.military.FieldMedicalEvacSystem.TAG_AWAITING_CASEVAC_SINCE) <= 0L
                            && !UrbanTrafficDisasterSystem.isTrafficSoldier(s)
                            && !MilitaryHomeSystem.ordered(s)
                            && !BlacklightInfectionSystem.isInfected(s))) {
                if (soldier.blockPosition().distSqr(objective) > 12 * 12) {
                    if (dir == TheaterDirective.TACTICAL_WITHDRAW) {
                        soldier.withdrawForDistrict(objective, 300);
                    } else {
                        soldier.marchForDistrict(objective, 6, 300);
                    }
                    if (++tasked >= 4) break;
                }
            }
        }
    }

    private static BlockPos findFallbackBase(ServerLevel level, BlockPos from) {
        var mcs = MilitaryConstructionSystem.getIfPresent(level);
        if (mcs != null) {
            BlockPos best = null;
            double bestSq = 128.0 * 128.0;
            for (var site : mcs.allSites()) {
                if ((site.kind == BlueprintKind.MILITARY_BARRACKS
                        || site.kind == BlueprintKind.FIELD_HOSPITAL
                        || site.kind == BlueprintKind.CHECKPOINT_LINE)
                        && site.percentComplete() >= 65) {
                    double d2 = site.center().distSqr(from);
                    if (d2 < bestSq && d2 > 14.0 * 14.0) {
                        bestSq = d2;
                        best = site.center();
                    }
                }
            }
            if (best != null) return best;
        }
        return MilitaryConstructionSystem.isFutianTheater(level) ? CivicStadiumLayout.HUB_CENTER : null;
    }

    /** Formats a live diagnostic readout for `/blacklightcity crisis sim`. */
    public static int reportSimulationStatus(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (!UrbanTrafficDisasterSystem.supportsTraffic(level)
                || !FutianMap.inside(player.getBlockX(), player.getBlockZ())) {
            return 0;
        }
        var ledger = WardSimLedger.get(level);
        long now = level.getGameTime();
        BlockPos pos = player.blockPosition();
        WardState st = ledger.stateOf(pos, now);
        EscalationTier esc = WardSimRules.escalationForHeat(st.heat());
        CivicOrderState ord = WardSimRules.civicOrderState(st.order(), st.food());
        TheaterDirective dir = activeDirective(level, pos);
        player.sendSystemMessage(Component.translatable(
                "message.blacklight.sim.status",
                ledger.outbreakDay(level),
                st.infection(),
                st.hiveLevel(),
                st.biomass(),
                st.morale(),
                st.order(),
                st.heat(),
                st.ammo(),
                st.food(),
                st.power(),
                Component.translatable("sim.blacklight.esc." + esc.name().toLowerCase(java.util.Locale.ROOT)),
                Component.translatable("sim.blacklight.ord." + ord.name().toLowerCase(java.util.Locale.ROOT)),
                Component.translatable("sim.blacklight.dir." + dir.name().toLowerCase(java.util.Locale.ROOT))));
        return 1;
    }
}
