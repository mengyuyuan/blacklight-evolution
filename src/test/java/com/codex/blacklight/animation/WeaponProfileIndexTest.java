package com.codex.blacklight.animation;

import com.codex.blacklight.combat.WeaponMove;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WeaponProfileIndexTest {
    @Test void generatedIdsMatchTheCurrentMovesInOrder() throws Exception {
        try(var stream=getClass().getResourceAsStream("/blacklight/weapon-profiles-v1.txt")) {
            assertNotNull(stream);
            var actual=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).lines().toList();
            assertEquals(Arrays.stream(WeaponMove.values()).map(m->m.id).distinct().toList(),actual);
        }
    }
}
