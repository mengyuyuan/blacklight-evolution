package com.codex.blacklight.disguise;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Turtle;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.animal.axolotl.Axolotl;
import net.minecraft.world.entity.animal.camel.Camel;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.sniffer.Sniffer;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.monster.Strider;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.warden.Warden;

/**
 * Shared locomotion & physics profile for morphed players across species archetypes
 * (equines, wall climbers, fliers, gliders, aquatics, colossi, and fireproof forms).
 */
public final class MorphMovementProfile {
    private MorphMovementProfile() {}

    public static double targetStepHeight(Mob body, MorphStatsSnapshot stats) {
        double step = body != null ? Math.max(0.6D, body.maxUpStep()) : 0.6D;
        if (body instanceof Camel) {
            step = Math.max(step, 1.5D);
        } else if (body instanceof AbstractHorse
                || body instanceof Ravager
                || body instanceof IronGolem
                || body instanceof Warden
                || body instanceof Sniffer
                || body instanceof Strider
                || body instanceof Hoglin
                || body instanceof Zoglin) {
            step = Math.max(step, 1.0D);
        }
        if (stats != null && !stats.isEmpty()) {
            if (stats.height() >= 2.2F) {
                step = Math.max(step, 1.5D);
            } else if (stats.width() >= 0.85F || stats.height() >= 1.35F) {
                step = Math.max(step, 1.0D);
            }
        }
        return Mth.clamp(step, 0.6D, 2.5D);
    }

    /** Pure data overload used by unit tests cleanly without requiring a spawned entity. */
    public static double targetStepHeight(String typeId, float nativeStep, float width, float height) {
        double step = Math.max(0.6D, nativeStep);
        String id = normalizeTypeId(typeId);
        if ("minecraft:camel".equals(id)) {
            step = Math.max(step, 1.5D);
        } else if (isEquineType(id) || "minecraft:ravager".equals(id) || "minecraft:iron_golem".equals(id)
                || "minecraft:warden".equals(id) || "minecraft:sniffer".equals(id)
                || "minecraft:strider".equals(id) || "minecraft:hoglin".equals(id) || "minecraft:zoglin".equals(id)) {
            step = Math.max(step, 1.0D);
        }
        if (height >= 2.2F) {
            step = Math.max(step, 1.5D);
        } else if (width >= 0.85F || height >= 1.35F) {
            step = Math.max(step, 1.0D);
        }
        return Mth.clamp(step, 0.6D, 2.5D);
    }

    public static double speedModifier(Mob body, MorphStatsSnapshot stats) {
        if (body instanceof AbstractHorse) {
            double raw = body.getAttribute(Attributes.MOVEMENT_SPEED) != null
                    ? body.getAttributeValue(Attributes.MOVEMENT_SPEED)
                    : 0.225D;
            return Mth.clamp(0.35D + (raw - 0.15D) * 2.5D, 0.30D, 0.85D);
        }
        float snapSpeed = stats != null ? stats.movementSpeed() : 0.0F;
        if (body != null && body.getAttribute(Attributes.MOVEMENT_SPEED) != null) {
            snapSpeed = Math.max(snapSpeed, (float) body.getAttributeValue(Attributes.MOVEMENT_SPEED));
        }
        return snapSpeed > 0.05F ? Mth.clamp((snapSpeed - 0.23D) * 1.40D, -0.15D, 0.70D) : 0.0D;
    }

    /** Pure data overload for speed modifier verification. */
    public static double speedModifier(String typeId, float rawSpeed) {
        String id = normalizeTypeId(typeId);
        if (isEquineType(id)) {
            double raw = rawSpeed > 0.05F ? rawSpeed : 0.225D;
            return Mth.clamp(0.35D + (raw - 0.15D) * 2.5D, 0.30D, 0.85D);
        }
        return rawSpeed > 0.05F ? Mth.clamp((rawSpeed - 0.23D) * 1.40D, -0.15D, 0.70D) : 0.0D;
    }

    public static double jumpStrength(Mob body, MorphStatsSnapshot stats, String typeId) {
        if (body instanceof AbstractHorse horse) {
            double rawJump = horse.getAttribute(Attributes.JUMP_STRENGTH) != null
                    ? horse.getAttributeValue(Attributes.JUMP_STRENGTH)
                    : 0.70D;
            return Mth.clamp(0.50D + rawJump * 0.28D, 0.62D, 0.78D);
        }
        String id = normalizeTypeId(typeId);
        if (isEquineType(id)) {
            return 0.68D;
        }
        switch (id) {
            case "minecraft:rabbit", "minecraft:frog", "minecraft:goat",
                 "minecraft:slime", "minecraft:magma_cube", "minecraft:breeze":
                return 0.62D;
            case "minecraft:cat", "minecraft:ocelot", "minecraft:fox",
                 "minecraft:wolf", "minecraft:spider", "minecraft:cave_spider":
                return 0.54D;
            case "minecraft:iron_golem", "minecraft:ravager", "minecraft:warden":
                return 0.52D;
            default:
                break;
        }
        if (stats != null && !stats.isEmpty() && stats.height() >= 2.2F) {
            return 0.52D;
        }
        return 0.42D;
    }

    // The server may have sent a captured identity before its surrogate enters tracking range.
    // Only an infected host carries a nested locomotion family.
    private static boolean family(Mob body, DisguiseIdentity identity, String family) {
        if (body instanceof com.codex.blacklight.entity.BlacklightInfectedHost host && family.equals(host.family())) return true;
        return identity != null && "blacklight:infected_host".equals(identity.type())
                && family.equals(identity.appearance().getCompound("BlacklightHost").getString("Family"));
    }

    public static boolean isWallClimber(Mob body, DisguiseIdentity identity) {
        if (body instanceof Spider
                || (body != null && body.getNavigation() instanceof net.minecraft.world.entity.ai.navigation.WallClimberNavigation)) {
            return true;
        }
        if (body instanceof com.codex.blacklight.entity.EncounterMob em
                && em.kind() == com.codex.blacklight.entity.EncounterKind.ELIZABETH_GREENE
                && em.greeneMorphForm() == 1) {
            return true;
        }
        if (identity == null || identity.type() == null || identity.type().isBlank()) return false;
        if (identity.greeneForm() == 1) return true;
        if (SpeciesTrait.of(MorphBodyManager.resolvedSpeciesType(identity)) == SpeciesTrait.CLIMB) return true;
        return identity.appearance().contains("BlacklightHost", 10)
                && identity.appearance().getCompound("BlacklightHost").getBoolean("NativeClimbs");
    }

    public static boolean isGlider(Mob body, DisguiseIdentity identity) {
        return body instanceof Chicken || (identity != null && ("minecraft:chicken".equals(identity.type())
                || "minecraft:chicken".equals(identity.appearance().getCompound("BlacklightHost").getString("Type"))));
    }

    public static boolean isDragonType(String typeId) {
        return "minecraft:ender_dragon".equals(normalizeTypeId(typeId));
    }

    public static boolean isFullFlier(String typeId) {
        if (typeId == null || typeId.isBlank()) return false;
        return switch (normalizeTypeId(typeId)) {
            case "minecraft:bat", "minecraft:bee", "minecraft:parrot", "minecraft:phantom",
                 "minecraft:blaze", "minecraft:ghast", "minecraft:wither", "minecraft:ender_dragon",
                 "minecraft:vex", "minecraft:allay", "minecraft:breeze", "blacklight:military_uav" -> true;
            default -> false;
        };
    }

    public static boolean isFullFlier(Mob body, DisguiseIdentity identity) {
        if (isGlider(body, identity)) return false;
        if (MorphBodyManager.isFlyingMorph(body) || family(body,identity,"air")) return true;
        if (identity == null || identity.type() == null || identity.type().isBlank()) return false;
        if (identity.greeneForm() == 2) return true;
        return isFullFlier(MorphBodyManager.resolvedSpeciesType(identity));
    }

    public static boolean isAquatic(Mob body, DisguiseIdentity identity) {
        if (body instanceof WaterAnimal || body instanceof Guardian || body instanceof Axolotl
                || body instanceof Turtle || body instanceof Drowned
                || (body != null && (body.getNavigation() instanceof net.minecraft.world.entity.ai.navigation.WaterBoundPathNavigation
                        || body.getNavigation() instanceof net.minecraft.world.entity.ai.navigation.AmphibiousPathNavigation
                        || (!body.getType().is(net.minecraft.tags.EntityTypeTags.UNDEAD)
                                && body.getType().is(net.minecraft.tags.EntityTypeTags.CAN_BREATHE_UNDER_WATER))))) {
            return true;
        }
        return family(body,identity,"water") || isAquaticType(MorphBodyManager.resolvedSpeciesType(identity));
    }

    public static boolean isAquaticType(String typeId) {
        String id = normalizeTypeId(typeId);
        if (id.isEmpty()) return false;
        if (SpeciesTrait.of(id) == SpeciesTrait.SWIM) return true;
        return switch (id) {
            case "minecraft:elder_guardian", "minecraft:drowned", "minecraft:tadpole", "minecraft:frog" -> true;
            default -> false;
        };
    }

    public static boolean canBreatheUnderwater(Mob body, DisguiseIdentity identity) {
        return isAquatic(body, identity) || MorphGrafts.has(identity,com.codex.blacklight.infection.TissueCore.GILL_LAMELLA)
                || (body != null && body.getType().is(net.minecraft.tags.EntityTypeTags.CAN_BREATHE_UNDER_WATER));
    }

    public static boolean isFireproof(Mob body, DisguiseIdentity identity) {
        return (body != null && body.fireImmune())
                || (identity != null && SpeciesTrait.fireproof(MorphBodyManager.resolvedSpeciesType(identity)));
    }

    private static boolean isEquineType(String id) {
        return "minecraft:horse".equals(id)
                || "minecraft:donkey".equals(id)
                || "minecraft:mule".equals(id)
                || "minecraft:skeleton_horse".equals(id)
                || "minecraft:zombie_horse".equals(id)
                || "minecraft:camel".equals(id);
    }

    public record Capabilities(boolean fullFlier, boolean glider, boolean wallClimber,
                               boolean aquatic, boolean breatheUnderwater, boolean fireproof, boolean dragon) {
        public static final Capabilities NONE = new Capabilities(false, false, false, false, false, false, false);
    }

    public static Capabilities resolve(Mob body, DisguiseIdentity identity) {
        boolean dragon = body instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon
                || (identity != null && isDragonType(identity.type()));
        boolean glider = isGlider(body, identity);
        boolean flier = !glider && isFullFlier(body, identity);
        boolean climb = isWallClimber(body, identity)
                || MorphGrafts.has(identity,com.codex.blacklight.infection.TissueCore.SETAL_PAD);
        boolean aquatic = isAquatic(body, identity);
        boolean breathe = aquatic || MorphGrafts.has(identity,com.codex.blacklight.infection.TissueCore.GILL_LAMELLA)
                || (body != null && body.getType().is(net.minecraft.tags.EntityTypeTags.CAN_BREATHE_UNDER_WATER));
        boolean fireproof = isFireproof(body, identity);
        return new Capabilities(flier, glider, climb, aquatic, breathe, fireproof, dragon);
    }

    public static String normalizeTypeId(String raw) {
        if (raw == null || raw.isBlank()) return "";
        return raw.contains(":") ? raw : "minecraft:" + raw;
    }
}
