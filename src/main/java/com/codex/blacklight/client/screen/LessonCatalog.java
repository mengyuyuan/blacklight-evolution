package com.codex.blacklight.client.screen;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.client.SkillBindings;
import com.codex.blacklight.power.PowerForm;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Timings describe the recording. Playback has no link to the input or packet handlers. */
final class LessonCatalog {
    record Cue(int at, String action, List<String> keys) {
        String label() { return tr("cue." + action); }
        String chord() { return keys.stream().map(LessonCatalog::binding).collect(Collectors.joining(" + ")); }
        String line() { return keys.isEmpty() ? label() : label() + "   " + chord(); }
    }
    record Lesson(String id, String group, String book, PowerForm form, List<Cue> cues) {
        String title() { return tr("lesson." + id); }
        String advice() { return tr("tip." + id); }
        int index(int now) {
            int index = 0;
            while (index + 1 < cues.size() && now >= cues.get(index + 1).at()) index++;
            return index;
        }
        Cue current(int now) { return cues.get(index(now)); }
    }
    record Binding(String name, String group, String lesson) {
        String label() { return Component.translatable(name).getString(); }
        String key() { return binding(name); }
        String advice() { return tr("use." + name.substring("key.".length())); }
    }

    final Map<String, Lesson> lessons;
    final List<Binding> bindings;

    static String tr(String key) { return Component.translatable("guide.blacklight." + key).getString(); }
    static String binding(String key) {
        if (key.equals("morph.slot1")) {
            var mc = Minecraft.getInstance();
            if (mc.player != null) {
                var identity = com.codex.blacklight.registry.ModAttachments.getData(mc.player,com.codex.blacklight.registry.ModAttachments.DISGUISE_IDENTITY);
                if (!"minecraft:ravager".equals(identity.type())) return tr("slot");
                var skills = identity.profile().skills();
                if (!skills.isEmpty()) {
                    int code = skills.get(0).boundKeyCode();
                    return code == 0 ? Component.translatable("tutorial.blacklight.unbound").getString()
                            : com.codex.blacklight.client.MorphKeyRouter.keyLabel(code);
                }
            }
            return tr("slot");
        }
        return key.equals("fixed.tab") ? Component.translatable("key.keyboard.tab").getString()
                : SkillBindings.label(key).getString();
    }

    LessonCatalog() {
        var all = new LinkedHashMap<String, Lesson>();
        var keys = new ArrayList<Binding>();
        var resource = new ResourceLocation("blacklight", "tutorials/lessons.json");
        try (var reader = Minecraft.getInstance().getResourceManager().openAsReader(resource)) {
            var root = JsonParser.parseReader(reader).getAsJsonObject();
            for (var entry : root.getAsJsonObject("lessons").entrySet()) {
                try {
                    String id = entry.getKey();
                    if (!id.matches("[a-z0-9_]+")) continue;
                    var data = entry.getValue().getAsJsonObject();
                    var cues = new ArrayList<Cue>();
                    for (var item : data.getAsJsonArray("cues")) {
                        var parts = item.getAsJsonArray();
                        int at = parts.get(0).getAsInt();
                        if (cues.isEmpty() ? at != 0 : at <= cues.get(cues.size() - 1).at())
                            throw new IllegalArgumentException("Out of order cue");
                        var chord = new ArrayList<String>();
                        for (int i = 2; i < parts.size(); i++) chord.add(parts.get(i).getAsString());
                        cues.add(new Cue(at, parts.get(1).getAsString(), List.copyOf(chord)));
                    }
                    if (!cues.isEmpty()) all.put(id, new Lesson(id, data.get("group").getAsString(),
                            data.has("book") ? data.get("book").getAsString() : "drills",
                            PowerForm.valueOf(data.get("form").getAsString()), List.copyOf(cues)));
                } catch (RuntimeException error) {
                    BlacklightNeoMod.LOGGER.warn("Skipping invalid lesson {}", entry.getKey(), error);
                }
            }
            for (var item : root.getAsJsonArray("keys")) {
                var row = item.getAsJsonArray();
                keys.add(new Binding(row.get(0).getAsString(), row.get(1).getAsString(), row.get(2).getAsString()));
            }
        } catch (Exception error) {
            BlacklightNeoMod.LOGGER.warn("Could not read Blacklight lesson index", error);
        }
        lessons = Collections.unmodifiableMap(all);
        bindings = List.copyOf(keys);
    }
}
