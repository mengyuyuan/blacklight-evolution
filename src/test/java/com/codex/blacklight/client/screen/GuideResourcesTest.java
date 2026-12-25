package com.codex.blacklight.client.screen;

import com.codex.blacklight.power.PowerForm;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GuideResourcesTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/blacklight");

    private static JsonObject data(String filename) throws Exception {
        return JsonParser.parseString(Files.readString(ASSETS.resolve(filename + ".json"))).getAsJsonObject();
    }

    @Test void recordedStepsHaveRealBindingsAndTranslations() throws Exception {
        var catalog = data("tutorials/lessons");
        var lessons = catalog.getAsJsonObject("lessons");
        var manifest = data("tutorials/manifest");
        assertEquals(manifest.keySet(), lessons.keySet());
        var hashes = new HashSet<String>();
        var keys = new HashSet<String>();
        var languages = List.of(data("lang/zh_cn"), data("lang/en_us"));
        for (var item : catalog.getAsJsonArray("keys")) {
            var key = item.getAsJsonArray();
            var name = key.get(0).getAsString();
            assertTrue(keys.add(name), name);
            if (!key.get(2).getAsString().isEmpty()) assertTrue(lessons.has(key.get(2).getAsString()), name);
            for (var lang : languages) {
                if (name.startsWith("key.blacklight.")) assertTrue(lang.has(name), name);
                assertTrue(lang.has("guide.blacklight.use." + name.substring(4)), name);
                assertTrue(lang.has("guide.blacklight.group." + key.get(1).getAsString()), name);
            }
        }
        for (var name : List.of("status", "upgrades", "prototype_mode", "cycle_form", "toggle_claws", "target_lock",
                "target_info", "dodge", "grab", "disguise", "context_action", "species_ability", "gaze",
                "apex_domain", "defense", "senses", "firearm_reload", "vehicle_next_ammo", "vehicle_next_seat"))
            assertTrue(keys.contains("key.blacklight." + name), name);
        keys.addAll(List.of("fixed.tab", "morph.slot1"));
        for (var entry : lessons.entrySet()) {
            String id = entry.getKey();
            var spec = entry.getValue().getAsJsonObject();
            var meta = manifest.getAsJsonObject(id);
            assertEquals(id + ".gif", meta.get("file").getAsString());
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(Files.readAllBytes(ASSETS.resolve("tutorials/" + id + ".gif"))));
            assertEquals(meta.get("sha256").getAsString(), hash, id);
            assertTrue(hashes.add(hash), "Repeated clip " + id);
            var form = PowerForm.valueOf(spec.get("form").getAsString());
            for (var lang : languages) {
                assertTrue(lang.has("guide.blacklight.lesson." + id), id);
                assertTrue(lang.has("guide.blacklight.tip." + id), id);
                assertTrue(lang.has("guide.blacklight.group." + spec.get("group").getAsString()), id);
                if (form != PowerForm.NONE) assertTrue(lang.has("upgrade.blacklight." + form.id()), id);
            }
            int last = -1;
            for (var element : spec.getAsJsonArray("cues")) {
                var cue = element.getAsJsonArray();
                int time = cue.get(0).getAsInt();
                if (last == -1) assertEquals(0, time, id);
                assertTrue(time > last && time < meta.get("duration_ms").getAsInt(), id);
                last = time;
                for (var lang : languages) assertTrue(lang.has("guide.blacklight.cue." + cue.get(1).getAsString()), id);
                for (int i = 2; i < cue.size(); i++) assertTrue(keys.contains(cue.get(i).getAsString()), id);
            }
            assertTrue(last > 0, id);
        }
        assertEquals("tendrils", SkillTutorial.forSkill("tendrils").family());
        assertEquals("bio_bomb", SkillTutorial.forSkill("bio_bomb").family());
        assertEquals("parry", SkillTutorial.forSkill("heller_shield_parry").family());
        assertEquals("shield_borer", SkillTutorial.forSkill("shield_borer").family());
    }

    @Test void grabHintsDescribeTheBoundActionsInBothLanguages() throws Exception {
        for (var lang : List.of(data("lang/zh_cn"), data("lang/en_us"))) {
            var carry = lang.get("hud.blacklight.grab_carry_controls").getAsString()
                    .formatted("GrabKey", "AttackKey", "UseKey");
            assertTrue(carry.contains("AttackKey") && carry.contains("UseKey") && carry.contains("GrabKey"));
            var armed = lang.get("hud.blacklight.bio_bomb_armed_hint").getAsString()
                    .formatted("GrabKey", "AttackKey");
            assertTrue(armed.contains("AttackKey") && armed.contains("GrabKey"));
            var sneak = lang.get("hud.blacklight.bio_bomb_stealth_hint").getAsString()
                    .formatted("DisguiseKey", "SneakKey");
            assertTrue(sneak.contains("SneakKey") && sneak.contains("DisguiseKey"));
        }
    }

    @Test void everyChapterOpensItsLessonsBookEntriesAndRecipes() throws Exception {
        var catalog = data("tutorials/lessons");
        var all = catalog.getAsJsonObject("lessons").keySet();
        var keyTokens = Pattern.compile("\\{(key\\.[a-z0-9_.]+)}");
        var names = new HashSet<String>();
        for (var binding : catalog.getAsJsonArray("keys")) names.add(binding.getAsJsonArray().get(0).getAsString());
        var directory = Path.of("src/main/resources/data/blacklight/recipes");
        Set<String> available = new HashSet<>();
        try (var files = Files.list(directory)) {
            files.filter(f -> f.toString().endsWith(".json"))
                    .filter(f -> GuideResourcesTest.class.getResource("/data/blacklight/recipes/" + f.getFileName()) != null)
                    .forEach(f -> available.add(f.getFileName().toString()));
        }
        for (var locale : List.of("zh_cn", "en_us")) {
            var seen = new HashSet<String>();
            var recipes = new HashSet<String>();
            var book = ASSETS.resolve("patchouli_books/survival_manual/" + locale + "/entries");
            for (var id : all) {
                var entry = catalog.getAsJsonObject("lessons").getAsJsonObject(id).get("book").getAsString();
                assertTrue(Files.isRegularFile(book.resolve(entry + ".json")), id);
            }
            var root = JsonParser.parseString(Files.readString(ASSETS.resolve("field_manual/" + locale + ".json"))).getAsJsonArray();
            for (var chapter : root) {
                var section = chapter.getAsJsonObject();
                int pages = section.getAsJsonArray("pages").size();
                assertEquals(pages, section.getAsJsonArray("links").size());
                assertEquals(pages, section.getAsJsonArray("recipes").size());
                for (var row : section.getAsJsonArray("links")) {
                    var links = row.getAsJsonArray();
                    var entry = book.resolve(links.get(0).getAsString() + ".json");
                    assertTrue(Files.isRegularFile(entry), entry.toString());
                    for (int i = 1; i < links.size(); i++) seen.add(links.get(i).getAsString());
                }
                for (var list : section.getAsJsonArray("recipes"))
                    for (var recipe : list.getAsJsonArray()) recipes.add(recipe.getAsString() + ".json");
                var matcher = keyTokens.matcher(section.toString());
                while (matcher.find()) assertTrue(names.contains(matcher.group(1)), matcher.group(1));
            }
            assertEquals(all, seen, locale);
            assertEquals(available, recipes, locale);
            try (var entries = Files.list(book)) {
                for (var file : entries.toList()) {
                    var pages = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("pages");
                    for (var page : pages) {
                        var obj = page.getAsJsonObject();
                        if (!obj.has("images")) continue;
                        for (var image : obj.getAsJsonArray("images")) {
                            var path = image.getAsString();
                            if (path.startsWith("blacklight:")) assertTrue(Files.isRegularFile(ASSETS.resolve(path.substring(11))), path);
                        }
                    }
                }
            }
        }
    }
}
