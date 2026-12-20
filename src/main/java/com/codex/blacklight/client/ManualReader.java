package com.codex.blacklight.client;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.client.screen.FieldManualScreen;
import com.codex.blacklight.network.ManualPagesPayload;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Local reference pages and server notes have separate lifetimes. Never reuse notes across worlds. */
public final class ManualReader {
    private static final Pattern TOKEN = Pattern.compile("\\{([a-z0-9_.-]+:[a-z0-9_./-]+|key\\.[a-z0-9_.]+)\\}");
    private ManualReader() {}

    public record Page(String group, String title, String text, String entry, List<String> lessons, List<String> recipes) {}

    public static void open(ManualPagesPayload snapshot) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var notes = new ArrayList<String>();
        for (String encoded : snapshot.lines()) {
            try {
                var message = Component.Serializer.fromJson(encoded, mc.level.registryAccess());
                if (message != null) notes.add(message.getString());
            } catch (RuntimeException malformed) {
                BlacklightNeoMod.LOGGER.warn("Could not read a Blacklight field note", malformed);
            }
        }
        mc.setScreen(FieldManualScreen.handbook(List.copyOf(notes), !snapshot.handbook()));
    }

    public static List<Page> pages() {
        var mc = Minecraft.getInstance();
        String locale = mc.getLanguageManager().getSelected().equals("zh_cn") ? "zh_cn" : "en_us";
        var list = new ArrayList<Page>();
        var path = ResourceLocation.fromNamespaceAndPath("blacklight", "field_manual/" + locale + ".json");
        try (var reader = mc.getResourceManager().openAsReader(path)) {
            int index = 0;
            for (var chapter : JsonParser.parseReader(reader).getAsJsonArray()) {
                var section = chapter.getAsJsonObject();
                String group = (++index) + "   " + section.get("title").getAsString();
                var links = section.getAsJsonArray("links");
                var recipes = section.getAsJsonArray("recipes");
                int number = 0;
                for (var element : section.getAsJsonArray("pages")) {
                    var page = element.getAsJsonArray();
                    var demos = new ArrayList<String>();
                    String entry = "";
                    if (links != null && number < links.size()) {
                        var row = links.get(number).getAsJsonArray();
                        if (row.size() > 0) entry = row.get(0).getAsString();
                        for (int i = 1; i < row.size(); i++) demos.add(row.get(i).getAsString());
                    }
                    var ids = new ArrayList<String>();
                    if (recipes != null && number < recipes.size()) {
                        for (var recipe : recipes.get(number).getAsJsonArray()) ids.add(recipe.getAsString());
                    }
                    list.add(new Page(group, page.get(0).getAsString(), replace(page.get(1).getAsString()),
                            entry, List.copyOf(demos), List.copyOf(ids)));
                    number++;
                }
            }
        } catch (Exception error) {
            BlacklightNeoMod.LOGGER.warn("Cannot read survival manual", error);
        }
        return List.copyOf(list);
    }

    private static String replace(String text) {
        return TOKEN.matcher(text).replaceAll(match -> {
            String token = match.group(1);
            if (token.startsWith("key.")) return Matcher.quoteReplacement("[" + SkillBindings.label(token).getString() + "]");
            var id = ResourceLocation.tryParse(token);
            return Matcher.quoteReplacement(id != null && BuiltInRegistries.ITEM.containsKey(id)
                    ? BuiltInRegistries.ITEM.get(id).getDescription().getString() : token);
        });
    }

    /** Links use the normal confirmation dialog, even when a resource pack replaces the text. */
    public static net.minecraft.network.chat.Style linkStyle(String url) {
        return net.minecraft.network.chat.Style.EMPTY.withBold(false).withUnderlined(true)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.OPEN_URL, url));
    }
}
