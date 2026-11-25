package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/** Functional multi-deck warship compartments and moored damage-control / crew-evacuation loop for CVN-78 & DDG-79. */
public final class ShipDamageControl {
    public enum Compartment {
        MAGAZINE(0, "magazine"),
        MEDICAL(1, "medical"),
        HANGAR_CIC(2, "hangar_cic"),
        ENGINEERING(3, "engineering");

        public final int section;
        public final String key;
        Compartment(int section, String key) { this.section = section; this.key = key; }
        public static Compartment forSection(int section) {
            return values()[Math.clamp(section, 0, values().length - 1)];
        }
    }

    private ShipDamageControl() {}

    /** Resolve the DC repair center for a given ship (0=CVN-78, 1=DDG-79) and longitudinal section [0..3]. */
    public static BlockPos sectionCenter(int ship, int section) {
        int s = Math.clamp(section, 0, 3);
        if (ship == 0) {
            int z = HarborLayout.NORTH + (s * 2 + 1) * HarborLayout.LENGTH / 8;
            return new BlockPos(HarborLayout.WEST + 43, HarborLayout.DECK - 6, z);
        }
        int z = HarborLayout.NORTH + 105 + (s * 2 + 1) * 155 / 8;
        return new BlockPos(540, 64, z);
    }

    /**
     * Executed by STATION crew aboard moored CVN-78 ("navy") or DDG-79 ("escort"):
     * 1) Extinguishes fire or pumps flooding inside nearby ship compartments;
     * 2) Patches damaged hull sections (state==2 -> 1) using real OAK_PLANKS from post barrel to reopen flight ops;
     * 3) Evacuates surviving CVN-78 crew toward DDG-79 when CVN-78 becomes a wreck while DDG-79 stays operational.
     */
    static boolean attendMooredShip(ServerLevel level, DistrictCampaign.Post post, MilitarySoldier crew) {
        if (!("navy".equals(post.service) || "escort".equals(post.service))) return false;
        int ship = "escort".equals(post.service) ? 1 : 0;
        var cond = HarborCondition.get(level);
        if (ship == 0 && HarborCondition.unavailable(level, false)) {
            if (!HarborCondition.unavailable(level, true) && level.isPositionEntityTicking(WingStation.ESCORT)) {
                crew.marchForDistrict(WingStation.ESCORT.south(), 2);
                return true;
            }
            return false;
        }
        // Scan a compact 5x3x5 bubble around crew for live fire or interior flooding above waterline.
        BlockPos origin = crew.blockPosition();
        for (var at : BlockPos.betweenClosed(origin.offset(-4, -1, -4), origin.offset(4, 2, 4))) {
            if (!level.isPositionEntityTicking(at)) continue;
            var st = level.getBlockState(at);
            if (st.is(Blocks.FIRE)) {
                level.removeBlock(at, false);
                return true;
            }
            if (st.is(Blocks.WATER) && at.getY() > HarborLayout.SEA + 1 && HarborLayout.bounds(at.getX(), at.getZ())) {
                level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
                return true;
            }
        }
        // Repair missing structural blocks in damaged or closed-deck (state>=2) hull sections using real OAK_PLANKS from post barrel.
        for (int sec = 0; sec < 4; sec++) {
            if (cond.sectionState(ship, sec) < 2) continue;
            var bin = DistrictOperations.box(level, post.box);
            if (bin == null) return false;
            int plankSlot = findItem(bin, Items.OAK_PLANKS);
            if (plankSlot < 0) return false;
            if (!post.box.closerToCenterThan(crew.position(), 12)) {
                crew.marchForDistrict(post.box.south(), 2);
                return true;
            }
            if (!cond.repairSection(level, ship, sec)) continue;
            bin.removeItem(plankSlot, 1);
            bin.setChanged();
            return true;
        }
        return false;
    }

    private static int findItem(Container bin, net.minecraft.world.item.Item item) {
        for (int i = 0; i < bin.getContainerSize(); i++) if (bin.getItem(i).is(item)) return i;
        return -1;
    }
}
