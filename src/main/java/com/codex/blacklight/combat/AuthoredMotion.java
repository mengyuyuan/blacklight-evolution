package com.codex.blacklight.combat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/** Project-authored clips shipped independently of optional private motion imports. */
final class AuthoredMotion {
    private static final java.util.Set<String> IDS = java.util.Set.of(
            "claw_pounce", "claw_pounce_charge",
            "tendril_slash_1", "tendril_slash_2", "tendril_cross_tear",
            "tendril_black_hole", "tendril_air_web", "basic_idle_tendril");
    private AuthoredMotion() {}
    static boolean contains(String id) { return IDS.contains(id); }
    static Optional<JsonObject> find(String id) {
        if (!IDS.contains(id)) return Optional.empty();
        String path="/assets/blacklight/authored_motions/"+id+".json";
        try (var stream=AuthoredMotion.class.getResourceAsStream(path)) {
            if(stream==null)throw new IllegalStateException("Missing authored motion: "+path);
            return Optional.of(JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (java.io.IOException e) { throw new IllegalStateException("Cannot load authored motion: "+path,e); }
    }
}
