package com.codex.blacklight.world;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StarterManualTest {
    @Test void firstJoinIsIndependentOfWorldChoice() {
        var data = new CompoundTag();
        assertTrue(SurvivalGuide.manualDue(data));
        data.putBoolean("csg:receivedInventory", true);
        assertTrue(SurvivalGuide.manualDue(data));
    }

    @Test void respectOldReceiptsWhenNoKitWipedTheInventory() {
        var data = new CompoundTag();
        data.putBoolean("BlacklightManualIssued", true);
        assertFalse(SurvivalGuide.manualDue(data));
    }

    @Test void recheckTheOldKitConflictOnce() {
        var data = new CompoundTag();
        data.putBoolean("BlacklightManualIssued", true);
        data.putBoolean("csg:receivedInventory", true);
        assertTrue(SurvivalGuide.manualDue(data));
        data.putBoolean("BlacklightManualConfirmed", true);
        assertFalse(SurvivalGuide.manualDue(data.copy()));
    }
}
