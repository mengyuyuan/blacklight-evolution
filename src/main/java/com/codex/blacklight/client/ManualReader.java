package com.codex.blacklight.client;

import com.codex.blacklight.network.ManualPagesPayload;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class ManualReader {
    private static final Pattern ITEM = Pattern.compile("\\{([a-z0-9_.-]+:[a-z0-9_./-]+)\\}");
    private ManualReader() {}

    public static void open(ManualPagesPayload snapshot) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var pages = new ArrayList<Component>();
        MutableComponent index = null;
        boolean zh = mc.getLanguageManager().getSelected().equals("zh_cn");
        if (snapshot.handbook()) {
            String locale = zh ? "zh_cn" : "en_us";
            var path = new ResourceLocation("blacklight", "field_manual/" + locale + ".json");
            try (var reader = mc.getResourceManager().openAsReader(path)) {
                index = Component.empty()
                        .append(Component.translatable("item.blacklight.survival_manual").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD))
                        .append(Component.literal("\n\n"));
                pages.add(index);
                int chapter = 1;
                for (var node : JsonParser.parseReader(reader).getAsJsonArray()) {
                    var section = node.getAsJsonObject();
                    var click = new ClickEvent(ClickEvent.Action.CHANGE_PAGE, Integer.toString(pages.size() + 1));
                    index.append(Component.literal((chapter++) + ". " + section.get("title").getAsString() + "\n")
                            .withStyle(s -> s.withColor(ChatFormatting.BLACK).withBold(false).withUnderlined(true).withClickEvent(click)));
                    for (var page : section.getAsJsonArray("pages")) {
                        var pair = page.getAsJsonArray();
                        String body = ITEM.matcher(pair.get(1).getAsString()).replaceAll(m -> {
                            var id = ResourceLocation.tryParse(m.group(1));
                            return java.util.regex.Matcher.quoteReplacement(id == null ? m.group(1) : BuiltInRegistries.ITEM.get(id).getDescription().getString());
                        });
                        append(pages, pair.get(0).getAsString(), body);
                    }
                }
            } catch (IOException error) {
                com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("Cannot read survival manual", error);
            }
        }
        int notesPage = pages.size() + 1;
        if (index != null) {
            var notesClick = new ClickEvent(ClickEvent.Action.CHANGE_PAGE, Integer.toString(notesPage));
            index.append(Component.literal("\n" + (zh ? "▶ 查看本存档行动记录" : "▶ Field Notes & Leads"))
                    .withStyle(s -> s.withColor(ChatFormatting.DARK_RED).withBold(true).withUnderlined(true).withClickEvent(notesClick)));
        }
        var notesBody = new StringBuilder();
        for (String encoded : snapshot.lines()) {
            var message = Component.Serializer.fromJson(encoded);
            if (message != null) {
                if (notesBody.length() > 0) notesBody.append("\n\n");
                notesBody.append(message.getString());
            }
        }
        append(pages, Component.translatable("book.blacklight.notes").getString(), notesBody.toString());
        mc.setScreen(new BookViewScreen(new BookViewScreen.BookAccess() {
            public int getPageCount() { return pages.size(); }
            public FormattedText getPageRaw(int indexIdx) { return pages.get(indexIdx); }
        }));
    }

    private static void append(List<Component> pages, String heading, String body) {
        var font = Minecraft.getInstance().font;
        int maxLines = Math.max(2, 117 / font.lineHeight - 1);
        var entries = new ArrayList<Component>();
        if (heading != null && !heading.isBlank()) {
            Style headingStyle = Style.EMPTY.withColor(ChatFormatting.DARK_RED).withBold(true);
            for (var line : font.getSplitter().splitLines(Component.literal(heading), 112, headingStyle)) {
                entries.add(Component.literal(line.getString()).withStyle(headingStyle));
            }
            entries.add(Component.literal(""));
        }
        for (String rawPara : body.split("\n", -1)) {
            if (rawPara.isEmpty()) {
                entries.add(Component.literal(""));
                continue;
            }
            String trimmed = rawPara.trim();
            Style paraStyle;
            if (trimmed.startsWith("⚠")) {
                paraStyle = Style.EMPTY.withColor(ChatFormatting.DARK_RED).withBold(true);
            } else if (trimmed.startsWith("https://")) {
                paraStyle = Style.EMPTY.withColor(ChatFormatting.BLUE).withUnderlined(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, trimmed));
            } else {
                paraStyle = Style.EMPTY;
            }
            for (var wrapped : font.getSplitter().splitLines(Component.literal(rawPara), 112, paraStyle)) {
                entries.add(Component.literal(wrapped.getString()).withStyle(paraStyle));
            }
        }
        for (int i = 0; i < entries.size(); i += maxLines) {
            var page = Component.empty();
            int end = Math.min(i + maxLines, entries.size());
            for (int j = i; j < end; j++) {
                if (j > i) page.append(Component.literal("\n"));
                page.append(entries.get(j));
            }
            pages.add(page);
        }
    }
}
