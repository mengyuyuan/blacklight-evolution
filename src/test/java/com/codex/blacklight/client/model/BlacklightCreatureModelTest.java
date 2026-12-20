package com.codex.blacklight.client.model;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BlacklightCreatureModelTest {
    @Test void bundledAnimationsContainOnlyFixedKeyframes() throws Exception {
        var root=Path.of("src/main/resources/assets/blacklight/animations");
        for(String kind:new String[]{"brute","spitter","stalker"}){
            var path=root.resolve("blacklight_"+kind+".animation.json");
            var clips=JsonParser.parseString(Files.readString(path)).getAsJsonObject().get("animations");
            assertTrue(BlacklightCreatureModel.numericAnimations(clips,0),kind);
        }
    }

    @Test void anyExpressionOrMalformedTrackRetainsMolangQueries(){
        var clip=JsonParser.parseString("""
                {"idle":{"loop":true,"bones":{"arm":{"rotation":[0,1,2]}}}}
                """).getAsJsonObject();
        var arm=clip.getAsJsonObject("idle").getAsJsonObject("bones").getAsJsonObject("arm");
        assertTrue(BlacklightCreatureModel.numericAnimations(clip,0));
        arm.getAsJsonArray("rotation").add("query.ground_speed * 3");
        assertFalse(BlacklightCreatureModel.numericAnimations(clip,0));
        arm.add("rotation",JsonParser.parseString("[0,0,1e9999]"));
        assertFalse(BlacklightCreatureModel.numericAnimations(clip,0));
        arm.add("rotation",JsonParser.parseString("[false,null]"));
        assertFalse(BlacklightCreatureModel.numericAnimations(clip,0));
        assertFalse(BlacklightCreatureModel.numericAnimations(null,0));
        assertFalse(BlacklightCreatureModel.numericAnimations(JsonParser.parseString("{}"),0));
        assertFalse(BlacklightCreatureModel.numericAnimations(JsonParser.parseString("[]"),0));
    }
}
