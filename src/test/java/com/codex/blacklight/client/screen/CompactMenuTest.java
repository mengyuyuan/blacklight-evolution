package com.codex.blacklight.client.screen;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CompactMenuTest {
    @Test void compactCardsUseBothRowsWithoutSacrificingTheirLabels() {
        for (int w : new int[]{320,360,375,416,420,480,854}) {
            int cols=DisguiseLibraryScreen.gridColumnsForWidth(w);
            int rows=DisguiseLibraryScreen.gridRowsForHeight(240);
            assertEquals(2,rows);
            assertEquals(w>=416?4:3,cols);
            int cardWidth=(w-32-8*(cols-1))/cols;
            assertTrue(cardWidth>=90);
            int x=16+(cols-1)*(cardWidth+8)+1;
            assertEquals(cols*2-1,DisguiseLibraryScreen.cardIndexAt(x,130,16,52,
                    cardWidth,69,8,cols,0,cols*rows,12));
            assertEquals(-1,DisguiseLibraryScreen.cardIndexAt(x,123,16,52,
                    cardWidth,69,8,cols,0,cols*rows,12));
        }
    }

    @Test void noDefaultBlurAfterPaintingCustomPanels() {
        String[] screens={"UpgradeScreen","FieldManualScreen","PowerWheelScreen","MorphWheelScreen",
                "OpeningChoiceScreen","DisguiseLibraryScreen","PresentationSettingsScreen","JacketScreen"};
        for (String name:screens) {
            assertDoesNotThrow(() -> {
                var type=Class.forName("com.codex.blacklight.client.screen."+name,false,getClass().getClassLoader());
                assertTrue(java.util.Arrays.stream(type.getDeclaredMethods()).anyMatch(m->m.getName().equals("renderBackground")),name);
            });
        }
    }
}
