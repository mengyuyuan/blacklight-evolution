package com.codex.blacklight.client;

import com.codex.blacklight.infection.TissueCore;
import com.codex.blacklight.power.*;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkillArtworkTest {
    private static int require(String id) {
        int slot = SkillArtIndex.slot(id);
        assertTrue(slot >= 0 && slot < SkillArtIndex.COUNT, id);
        return slot;
    }

    @Test void everyUpgradeHasAnExplicitIllustration() {
        for (var entry : PowerForm.values()) require(entry.id());
        for (var entry : MovementUpgrade.values()) require(entry.id());
        for (var entry : CombatSkill.values()) require(entry.id());
        for (var entry : ClawUpgrade.values()) require(entry.id());
        for (var entry : GrowthUpgrade.values()) require(entry.id);
        for (var entry : EvolutionAttribute.values()) require(entry.id);
        for (var entry : TissueCore.values()) if (entry.legacy()) require(entry.id);
        for (var id : "mode grab target_lock disguise biomass groundspike kinetic_reflection".split(" ")) require(id);
        assertEquals(-1, SkillArtIndex.slot("mod:unregistered"));
        assertEquals(-1, SkillArtIndex.slot(null));
    }

    @Test void powersUseDistinctSculpturesEvenWhenLocked() {
        Set<Integer> ids = new HashSet<>();
        for (boolean utility : new boolean[] {true,false}) {
            for (int i=0;i<PowerWheel.size(utility);i++) {
                String id=PowerWheel.form(utility,i).id();
                int slot=require(id);
                assertTrue(slot<SkillArtIndex.MODEL_COUNT,id);
                assertTrue(ids.add(slot),id);
            }
        }
        assertNotEquals(require("none"),require("muscle_mass"));
        assertNotEquals(require("muscle_mass"),require("hammerfists"));
        assertNotEquals(require("thermal_vision"),require("infected_vision"));
    }

    @Test void movementRanksUseTheSamePoseAcrossTheManualAndUpgradePage() {
        var ids = new HashSet<Integer>();
        for (var move : MovementUpgrade.values()) ids.add(require(move.id()));
        assertEquals(6,ids.size());
        assertTrue(ids.stream().allMatch(i -> i<SkillArtIndex.MODEL_COUNT));
        assertEquals(require("jump_3"),require("jump"));
        assertEquals(require("sprint_2"),require("sprint"));
        assertEquals(require("wall_2"),require("wall"));
        assertEquals(require("glide_2"),require("glide"));
        assertEquals(require("air_dash_plus"),require("dash"));
        assertEquals(require("wing_speed_3"),require("wing_speed"));
    }

    @Test void everyManualActionHasArtwork() throws Exception {
        try (var source=getClass().getResourceAsStream("/assets/blacklight/tutorials/lessons.json")) {
            assertNotNull(source);
            var lessons=JsonParser.parseReader(new InputStreamReader(source, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("lessons");
            assertFalse(lessons.keySet().isEmpty());
            for (var id : lessons.keySet()) require(id);
        }
    }

    @Test void morphRolesAndSettingsNeverFallThroughToBlankTiles() {
        for (var id : ("codex kind_boss kind_goal kind_animation kind_melee kind_ranged species "
                +"health_hud outfit sky_effects outbreak_tuning camera_shake dynamic_audio extra_effects "
                +"preset:spider_leg_spikes preset:witch_potion preset:heavy_strike organ:venom_gland "
                +"organ:echolocation organ:hydraulic_extensor organ:blastema_niche").split(" ")) require(id);
        assertNotEquals(require("organ:quill_field"),require("backspines"));
        assertNotEquals(require("preset:horse_kick"),require("preset:horse_charge"));
    }

    @Test void utilityPageSlotsStayInWheelOrder() {
        var expected = new String[] {"shield", "armor", "thermal_vision", "infected_vision",
                "sovereign_wings", "gaze_vacuole"};
        assertEquals(expected.length,PowerWheel.size(true));
        for(int i=0;i<expected.length;i++) {
            assertEquals(expected[i],PowerWheel.form(true,i).id());
            assertTrue(require(expected[i]) < SkillArtIndex.MODEL_COUNT);
        }
    }

    @Test void bothSheetsHaveUniqueVisibleTilesAndTransparentGutters() throws Exception {
        int n=SkillArtIndex.MODEL_COUNT;
        verifySheet("power_models",SkillArtIndex.MODEL_CELL,SkillArtIndex.MODEL_COLUMNS,n);
        verifySheet("skill_art",SkillArtIndex.CELL,SkillArtIndex.COLUMNS,SkillArtIndex.COUNT-n);
        assertEquals(SkillArtIndex.COUNT-n,SkillArtIndex.ROWS*SkillArtIndex.COLUMNS);
    }

    private void verifySheet(String file, int cell, int columns, int count) throws Exception {
        try (var stream=getClass().getResourceAsStream("/assets/blacklight/textures/gui/"+file+".png")) {
            assertNotNull(stream,file);
            var image=ImageIO.read(stream);
            assertEquals(columns*cell,image.getWidth());
            assertEquals(count*cell/columns,image.getHeight());
            var seen=new HashSet<Integer>();
            for (int n=0;n<count;n++) {
                int[] rgba=image.getRGB(n%columns*cell,n/columns*cell,cell,cell,null,0,cell);
                int visible=0;
                String key=file+" "+n;
                for (int i=0;i<rgba.length;i++) {
                    if ((rgba[i]>>>24)==0) continue;
                    visible++;
                    // The GUI owns every tint. No baked highlights, RGB decorations or fuzzy alpha.
                    assertEquals(0xFFFFFFFF,rgba[i],key);
                    assertTrue(i%cell>=2 && i%cell<cell-2 && i/cell>=2 && i/cell<cell-2,key);
                }
                assertTrue(visible>cell*cell/14 && visible<cell*cell*9/10,key);
                assertTrue(seen.add(Arrays.hashCode(rgba)),key);
            }
        }
    }
}
