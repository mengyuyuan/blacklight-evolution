package com.codex.blacklight.client.screen;

import com.codex.blacklight.client.SkillArt;

import com.codex.blacklight.client.MenuSkin;
import com.codex.blacklight.client.MenuMotion;

import com.codex.blacklight.client.BlacklightUi;
import com.codex.blacklight.client.ManualReader;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.codex.blacklight.client.BlacklightUi.*;
import static com.codex.blacklight.client.screen.LessonCatalog.tr;

/** The item and skill screen share one reference. It works with only vanilla client classes. */
public final class FieldManualScreen extends Screen {
    private enum Tab { MANUAL, LESSONS, KEYS, NOTES }
    private record Row(String id, String group, String title, String text, List<String> links,
                       String entry, String binding, LessonCatalog.Lesson lesson) {}
    private record Place(Tab tab, String id, String query, int list, int text) {}
    private record Target(int x, int y, int w, int h, Runnable click) {
        boolean inside(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private final Screen parent;
    private final List<String> notes;
    private final LessonPlayer player = new LessonPlayer();
    private final List<Target> targets = new ArrayList<>();
    private final List<TutorialButton> tabs = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private final List<Integer> positions = new ArrayList<>();
    private LessonCatalog catalog;
    private List<ManualReader.Page> articles;
    private final java.util.Map<String,List<ManualRecipe>> recipes = new java.util.HashMap<>();
    private EditBox search;
    private TutorialButton menu, extras;
    private final MenuMotion sections = new MenuMotion();
    private final MenuMotion pages = new MenuMotion();
    private final MenuMotion cueMotion = new MenuMotion();
    private Tab tab;
    private String id, query = "";
    private int cursor, rail, top, line, listTop, listOffset, listMax, textOffset, textMax;
    private int scrubX, scrubY, scrubW;
    private int mouseX, mouseY;
    private boolean compact, drawer, dragging, hasExtras;
    private Place previous;
    private String tooltip;
    private StationDiagram stationDiagram;

    public static FieldManualScreen handbook(List<String> notes, boolean journal) {
        return new FieldManualScreen(null, notes, journal ? Tab.NOTES : Tab.MANUAL, "");
    }

    static FieldManualScreen training(Screen parent, String family) {
        return new FieldManualScreen(parent, null, family.isEmpty() ? Tab.MANUAL : Tab.LESSONS, family);
    }

    private FieldManualScreen(Screen parent, List<String> notes, Tab tab, String id) {
        super(Component.translatable("item.blacklight.survival_manual"));
        this.parent = parent;
        this.notes = notes;
        this.tab = tab;
        this.id = id;
    }

    private TutorialButton button(int x, int y, int w, int h, String name, Runnable action) {
        return addRenderableWidget(new TutorialButton(x, y, w, h, Component.literal(name), b -> action.run()));
    }

    @Override protected void init() {
        catalog = new LessonCatalog();
        articles = ManualReader.pages();
        recipes.clear();
        for (int i = 0; i < articles.size(); i++) {
            var cards = new ArrayList<ManualRecipe>();
            for (String key : articles.get(i).recipes()) {
                try {
                    var recipe = ManualRecipe.read(minecraft, key);
                    if (recipe != null) cards.add(recipe);
                } catch (RuntimeException ex) {
                    com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("Could not preview recipe {}", key, ex);
                }
            }
            if (!cards.isEmpty()) recipes.put(Integer.toString(i + 1), List.copyOf(cards));
        }
        hasExtras = PatchouliGuide.available();
        boolean small = width < 490 || height < 254;
        compact = width < 545 || height < 255;
        rail = Math.min(202, Math.max(small ? 106 : 133, width / 4));
        top = small ? 30 : 42;
        line = small ? 16 : 20;
        listTop = top + (small ? 22 : 26);
        tabs.clear();
        int x = small ? 5 : 12;
        int y = small ? 5 : 9;
        int size = small ? 18 : 20;
        int count = notes == null ? 3 : 4;
        int utilities = 29 + (hasExtras ? (small ? 49 : 68) : 0) + (small ? 40 : 61);
        int tabWidth = Math.min(75, (width - x - utilities - 7) / count);
        for (Tab section : Tab.values()) {
            if (section == Tab.NOTES && notes == null) continue;
            String name = tr("tab." + section.name().toLowerCase(Locale.ROOT));
            tabs.add(button(x, y, tabWidth - 2, size, name, () -> switchTo(section, "")));
            x += tabWidth;
        }
        button(width - 25, y, 20, size, "×", this::onClose);
        int right = width - 29;
        if (hasExtras) {
            int w = small ? 46 : 65;
            extras = button(right - w, y, w, size, tr("extra"), this::patchouli);
            right -= w + 3;
        }
        int w = small ? 37 : 58;
        button(right - w, y, w, size, tr("remap"),
                () -> minecraft.setScreen(new KeyBindsScreen(this, minecraft.options)));
        menu = button(6, top, 47, 16, tr("browse"), () -> {
            drawer = !drawer;
            layout();
            if (drawer) setFocused(search);
        });
        search = addRenderableWidget(new EditBox(font, 9, top + 1, rail - 17, small ? 16 : 18, Component.literal(tr("find"))));
        search.setMaxLength(60);
        search.setHint(Component.literal(tr("find")));
        search.setValue(query);
        search.setResponder(s -> {
            query = s;
            listOffset = textOffset = 0;
            filter("");
        });
        layout();
        filter(id);
    }

    private boolean folded() { return compact && tab == Tab.LESSONS; }
    private boolean showList() { return !folded() || drawer; }
    private void layout() {
        menu.visible = folded() && !drawer;
        search.visible = showList();
        if (!search.visible) search.setFocused(false);
        for (int i = 0; i < tabs.size(); i++) tabs.get(i).active = i != tab.ordinal();
        if (extras != null) extras.active = hasExtras;
    }

    private void patchouli() {
        String entry = rows.isEmpty() ? "" : rows.get(cursor).entry;
        if (!PatchouliGuide.show(entry)) {
            hasExtras = false;
            extras.active = false;
            if (minecraft.player != null)
                minecraft.player.displayClientMessage(Component.literal(tr("extra_missing")), false);
        }
    }

    private void switchTo(Tab to, String preferred) {
        if (to != Tab.LESSONS || preferred.isEmpty()) previous = null;
        tab = to;
        drawer = dragging = false;
        listOffset = textOffset = 0;
        search.setFocused(false);
        query = "";
        search.setValue("");
        layout();
        filter(preferred);
    }

    private void watch(String lesson) {
        previous = new Place(tab, id, query, listOffset, textOffset);
        switchTo(Tab.LESSONS, lesson);
    }

    private void back() {
        var p = previous;
        previous = null;
        switchTo(p.tab, p.id);
        search.setValue(p.query);
        filter(p.id);
        textOffset = p.text;
        listOffset = Math.min(listMax, p.list);
    }

    private void filter(String preferred) {
        String needle = query.strip().toLowerCase(Locale.ROOT);
        rows.clear();
        positions.clear();
        switch (tab) {
            case MANUAL -> {
                int index = 0;
                for (var page : articles)
                    add(new Row(Integer.toString(++index), page.group(), page.title(), page.text(),
                            page.lessons(), page.entry(), "", null), needle);
            }
            case NOTES -> {
                int i = 0;
                for (String note : notes) {
                    String text = note.replace("\n", " ").strip();
                    add(new Row(Integer.toString(++i), tr("journal"), i + "   " + text, note, List.of(), "notebook", "", null), needle);
                }
                if (notes.isEmpty()) add(new Row("empty", tr("journal"), tr("no_notes"), tr("start_notes"),
                        List.of("mode"), "notebook", "", null), needle);
            }
            case KEYS -> {
                for (var key : catalog.bindings)
                    add(new Row(key.name(), tr("group." + key.group()), key.label(), key.advice(),
                            key.lesson().isEmpty() ? List.of() : List.of(key.lesson()), "controls", key.key(), null), needle);
            }
            case LESSONS -> {
                for (var lesson : catalog.lessons.values())
                    add(new Row(lesson.id(), tr("group." + lesson.group()), lesson.title(), lesson.advice(),
                            List.of(), lesson.book(), "", lesson), needle);
            }
        }
        int height = 0, selected = 0;
        String group = "";
        for (int i = 0; i < rows.size(); i++) {
            var r = rows.get(i);
            if (!r.group.equals(group)) height += line;
            group = r.group;
            positions.add(height);
            height += line;
            if (r.id.equals(preferred)) selected = i;
        }
        listMax = Math.max(0, height - (this.height - listTop - 6));
        if (rows.isEmpty()) {
            id = "";
            cursor = listOffset = 0;
            player.close();
        } else select(selected);
    }

    private static boolean matchesKey(String key, String needle) {
        if (LessonCatalog.binding(key).equalsIgnoreCase(needle)) return true;
        if (!key.startsWith("key.")) return false;
        var mapping = com.codex.blacklight.client.SkillBindings.find(key);
        return mapping != null && !mapping.isUnbound()
                && mapping.getKey().getName().equals("key.keyboard." + needle);
    }

    private void add(Row row, String needle) {
        // "G" should find the current G binding, not every key.blacklight.* identifier.
        if ((tab == Tab.KEYS || tab == Tab.LESSONS) && needle.length() == 1
                && needle.charAt(0) < 128 && Character.isLetterOrDigit(needle.charAt(0))) {
            if (tab == Tab.KEYS ? !matchesKey(row.id, needle) : row.lesson.cues().stream()
                    .flatMap(cue -> cue.keys().stream()).noneMatch(name -> matchesKey(name, needle))) return;
        } else if (!needle.isBlank()) {
            StringBuilder values = new StringBuilder(row.group).append(' ').append(row.title).append(' ')
                    .append(row.id).append(' ').append(row.text).append(' ').append(row.binding);
            if (tab == Tab.MANUAL) for (var recipe : recipes.getOrDefault(row.id, List.of())) values.append(' ').append(recipe.name());
            if (row.lesson != null) for (var cue : row.lesson.cues()) {
                values.append(' ').append(cue.line());
                for (String name : cue.keys()) values.append(' ').append(Component.translatable(name).getString());
            }
            if (!values.toString().toLowerCase(Locale.ROOT).contains(needle)) return;
        }
        rows.add(row);
    }

    private void select(int index) {
        if (rows.isEmpty()) return;
        cursor = Math.floorMod(index, rows.size());
        var row = rows.get(cursor);
        if (!id.equals(row.id)) textOffset = 0;
        id = row.id;
        if (row.lesson != null) player.select(id);
        else player.close();
        int y = positions.get(cursor);
        int view = height - listTop - 6;
        listOffset = bound(listOffset, Math.max(0, y + line - view), Math.min(y, listMax));
        if (cursor == 0) listOffset = 0;
    }

    private static int bound(int n, int lo, int hi) { return Math.max(lo, Math.min(n, hi)); }

    @Override public void tick() {
        if (minecraft.level == null || minecraft.player == null) minecraft.setScreen(null);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) {}

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        mouseX = mx;
        mouseY = my;
        tooltip = null;
        targets.clear();
        scrubW = 0;
        sections.frame(tab);
        pages.frame(rows.isEmpty() ? null : rows.get(cursor).id);
        backdrop(g, width, height);
        if (top < 37) g.fill(0, top - 4, width, height, INK);
        g.fill(5, top - 4, width - 5, top - 3, LINE);
        var tabButton = tabs.get(tab.ordinal());
        int tabX = Math.round(sections.track(tabButton.getX()));
        g.fill(tabX, top - 5, tabX + tabButton.getWidth(), top - 3, RED);
        MenuSkin.glint(g,tabX,top-5,tabButton.getWidth(),sections,MenuSkin.AMBER);
        int x = folded() ? 6 : rail + 7;
        if (!rows.isEmpty()) {
            var row = rows.get(cursor);
            if (row.lesson != null) drawLesson(g, row, x);
            else drawArticle(g, row, x);
        } else g.drawCenteredString(font, tr("empty"), x + (width - x) / 2, height / 2, MUTED);
        if (showList()) {
            if (folded()) {
                g.fill(0, top - 2, width, height, 0xB5090B0F);
                tooltip = null;
                targets.clear();
                scrubW = 0;
            }
            drawList(g);
        }
        super.render(g, mx, my, partial);
        if (tooltip != null && !tooltip.isEmpty())
            g.renderTooltip(font, font.split(Component.literal(tooltip), Math.max(100, Math.min(235, width - 44))), mx, my);
    }

    private void drawList(GuiGraphics g) {
        g.fill(4, top - 2, rail, height - 4, 0xFF181A20);
        g.fill(rail, top - 2, rail + 1, height - 4, LINE);
        g.enableScissor(5, listTop, rail, height - 5);
        String group = "";
        for (int i = 0; i < rows.size(); i++) {
            int y = listTop + positions.get(i) - listOffset;
            var row = rows.get(i);
            if (!row.group.equals(group)) {
                group = row.group;
                if (y >= listTop) {
                    MenuSkin.ribbon(g,6,y-line,rail-10,line-1,.57F);
                    MenuSkin.icon(g,tab==Tab.LESSONS?28:10,8,y-line+(line-13)/2,13,true);
                    MenuSkin.label(g,font,group,24,y-line+(line-9)/2,rail-31,GOLD);
                    if (over(5, Math.max(listTop, y - line), rail - 9, Math.min(y - listTop, line)) && font.width(group) > rail - 31) tooltip = group;
                }
            }
            if (y < listTop - line) continue;
            if (y > height - 5) break;
            boolean hover = mouseY >= listTop && over(5, y, rail - 9, line);
            if (hover || i == cursor) {
                MenuSkin.plate(g,6,y,rail-10,line-1,i==cursor?MenuSkin.SELECTED:MenuSkin.INACTIVE);
                if(i==cursor)MenuSkin.glint(g,6,y,rail-10,pages,MenuSkin.SCARLET);
                if (i == cursor) g.fill(6, y, 8, y + line - 1, RED);
            }
            int left = 12;
            String action = row.lesson != null ? row.lesson.id()
                    : tab == Tab.KEYS && !row.links.isEmpty() ? row.links.get(0) : "";
            if (!action.isEmpty()) {
                int icon = Math.min(18, line - 2);
                SkillArt.draw(g, action, left - 2, y + (line-icon)/2, icon, i == cursor || hover);
                left += icon + 1;
            }
            int max = rail - left - 8;
            if (hover && font.width(row.title) > max) tooltip = row.title;
            g.drawString(font, fit(font, row.title, max), left, y + (line - 9) / 2, i == cursor ? TEXT : 0xFFD1CDCA, false);
        }
        g.disableScissor();
        scrollbar(g, rail - 3, listTop, height - 6, listOffset, listMax);
    }
    private void drawArticle(GuiGraphics g, Row row, int x) {
        int right = width - 7;
        int pad = width < 440 ? 6 : 12;
        int body = x + pad;
        int w = right - pad - body;
        int bottom = height - 29;
        BlacklightUi.panel(g, x, top, right, bottom);
        MenuSkin.ribbon(g,x+1,top+1,right-x-2,26,.7F);
        MenuSkin.glint(g,x,top,right-x,pages,MenuSkin.SCARLET);
        int y = top + 7 - textOffset;
        g.enableScissor(x, top + 1, right, bottom - 1);
        if (!row.binding.isEmpty()) {
            y = lines(g, row.binding, body, y, w, GOLD, 13) + 4;
        }
        y = lines(g, row.title, body, y, w, TEXT, 13) + 3;
        g.fill(body, y, right - pad, y + 1, LINE);
        g.fill(body, y, body + Math.min(Math.round(48*pages.focus()), w), y + 1, RED);
        y += 8;
        int column = 0;
        int cols = w >= 270 && row.links.size() >= 2 ? 2 : 1;
        int linkWidth = (w - 4 * (cols - 1)) / cols;
        for (String lesson : row.links) {
            var link = catalog.lessons.get(lesson);
            if (link == null) continue;
            int h = line;
            if (y + h >= top && y < bottom)
                action(g, body + column * (linkWidth + 4), y, linkWidth, h - 2, tr("watch") + "   " + link.title(),
                        () -> watch(lesson), true, top + 1, bottom - 1);
            if (++column == cols) { y += h; column = 0; }
        }
        if (column != 0) y += line;
        if (!row.links.isEmpty()) y += 4;
        for (String paragraph : row.text.split("\n", -1)) {
            if (paragraph.isEmpty()) { y += 4; continue; }
            if (paragraph.startsWith("https://")) {
                for (var split : font.split(Component.literal(paragraph), w)) {
                    if (y + 11 >= top && y < bottom) {
                        var t = new Target(body, Math.max(top + 1, y - 1), w, Math.max(0, Math.min(y + 11, bottom - 1) - Math.max(top + 1, y - 1)),
                                () -> handleComponentClicked(ManualReader.linkStyle(paragraph)));
                        targets.add(t);
                        g.drawString(font, split, body, y, t.inside(mouseX, mouseY) ? TEXT : 0xFF95C8E9, false);
                    }
                    y += 12;
                }
            } else {
                boolean label = paragraph.startsWith("# ");
                y = lines(g, label ? paragraph.substring(2) : paragraph, body, y, w,
                        label ? GOLD : paragraph.startsWith("⚠") ? RED : 0xFFDAD7D2, 13);
            }
            y += 4;
        }
        if (tab == Tab.MANUAL && row.entry.equals("terrain_inhibitor")
                && articles.get(Integer.parseInt(row.id) - 1).recipes().contains("inhibitor_tank")) {
            if (stationDiagram == null) stationDiagram = new StationDiagram();
            if (y + 17 >= top && y < bottom)
                action(g, body, y, Math.min(w, 145), 17, Component.translatable("ward.blacklight.rotate").getString(),
                        stationDiagram::rotate, true, top + 1, bottom - 1);
            y += 21;
            int diagramHeight = stationDiagram.height(w);
            if (y + diagramHeight >= top && y < bottom) {
                var tip = stationDiagram.draw(g, body, y, w, mouseX, mouseY);
                if (tip != null && mouseY >= top && mouseY < bottom) tooltip = tip;
            }
            y += diagramHeight;
        }
        var cards = tab == Tab.MANUAL ? recipes.getOrDefault(row.id, List.of()) : List.<ManualRecipe>of();
        if (!cards.isEmpty()) {
            y += 5;
            y = lines(g, tr("recipes"), body, y, w, GOLD, 13) + 3;
            int count = Math.min(cards.size(), Math.min(3, Math.max(1, w / 141)));
            int cardWidth = (w - (count - 1) * 5) / count;
            for (int i = 0; i < cards.size(); i++) {
                int rx = body + i % count * (cardWidth + 5);
                int ry = y + i / count * ManualRecipe.HEIGHT;
                if (ry + ManualRecipe.HEIGHT >= top && ry < bottom) {
                    var tip = cards.get(i).draw(g, rx, ry, cardWidth, mouseX, mouseY);
                    if (tip != null && mouseY >= top && mouseY < bottom) tooltip = tip;
                }
            }
            y += (cards.size() + count - 1) / count * ManualRecipe.HEIGHT;
        }
        if (tab == Tab.MANUAL && row.id.equals("1") && notes == null)
            y = lines(g, tr("journal_hint"), body, y + 6, w, GOLD, 12);
        g.disableScissor();
        textMax = Math.max(0, y + textOffset - bottom + 9);
        textOffset = Math.min(textMax, textOffset);
        scrollbar(g, right - 3, top + 1, bottom - 1, textOffset, textMax);
        action(g, x, height - 25, 28, 19, "<", () -> select(cursor - 1), false);
        action(g, right - 28, height - 25, 28, 19, ">", () -> select(cursor + 1), false);
        g.drawCenteredString(font, (cursor + 1) + "  /  " + rows.size(), (x + right) / 2, height - 19, MUTED);
        int center=(x+right)/2;
        g.fill(center-28,height-8,center+28,height-7,LINE);
        int offset=Math.round(pages.track(rows.size()<=1?0:50F*cursor/(rows.size()-1)));
        g.fill(center-28+offset,height-8,center-22+offset,height-7,RED);
    }

    private void drawLesson(GuiGraphics g, Row row, int x) {
        var lesson = row.lesson;
        boolean small = height < 250;
        int right = width - 6;
        int start = x + (folded() ? 51 : 0);
        if (previous != null) {
            action(g, start, top, 21, 16, "<", this::back, false);
            start += 24;
        }
        String title = fit(font, row.title, right - start - 48);
        if (!title.equals(row.title) && over(start, top, right - start - 48, 16)) tooltip = row.title;
        g.drawString(font, title, start + 2, top + 4, TEXT, false);
        action(g, right - 44, top, 20, 16, "<", () -> select(cursor - 1), false);
        action(g, right - 21, top, 20, 16, ">", () -> select(cursor + 1), false);

        int y = top + 20;
        int space = right - x;
        int side = bound(space / 3, 111, 235);
        int available = space - side - 6;
        int controls = small ? 40 : 53;
        int videoHeight = Math.max(39, Math.min(height - y - controls - 6, available * 9 / 16));
        int videoWidth = Math.min(available, videoHeight * 16 / 9);
        if (!small) videoWidth = Math.max(videoWidth, Math.min(available, 206));
        int frameWidth = videoHeight * 16 / 9;
        int panelX = x + videoWidth + 6;
        g.fill(x, y, x + videoWidth, y + videoHeight, 0xFF0F1117);
        if (!player.draw(g, x + (videoWidth - frameWidth) / 2, y, frameWidth, videoHeight)) {
            String msg = Component.translatable(player.failed() ? "tutorial.blacklight.preview_missing" : "tutorial.blacklight.loading").getString();
            g.drawCenteredString(font, fit(font, msg, videoWidth - 6), x + videoWidth / 2, y + videoHeight / 2 - 4, MUTED);
        }
        targets.add(new Target(x, y, videoWidth, videoHeight, player::toggle));
        int active = lesson.index(player.position());
        cueMotion.frame(lesson.cues().get(active));
        MenuSkin.corners(g,x,y,x+videoWidth,y+videoHeight,player.paused()?MenuSkin.AMBER:0xFFB87575);
        MenuSkin.glint(g,x,y,videoWidth,pages,MenuSkin.SCARLET);
        if (player.paused()) {
            g.fill(x+4,y+4,x+20,y+20,0xDA14141B);
            MenuSkin.icon(g,29,x+4,y+4,16,true);
        }
        int duration = Math.max(1, player.duration());
        int pos = player.position();
        scrubY = y + videoHeight;
        scrubX = x;
        scrubW = videoWidth;
        int bar = scrubY + 3;
        g.fill(x, bar, x + videoWidth, bar + 3, LINE);
        int playhead = x + (int) ((long) Math.min(pos, duration) * (videoWidth - 1) / duration);
        g.fill(x, bar, playhead, bar + 3, RED);
        for (var cue : lesson.cues()) {
            int tick = x + (int) ((long) cue.at() * (videoWidth - 1) / duration);
            if (tick < x + videoWidth) g.fill(tick, bar - 1, tick + 1, bar + 4, GOLD);
        }
        g.fill(playhead, bar - 2, playhead + 2, bar + 5, TEXT);
        int sy = scrubY + 9;
        int h = small ? 14 : 18;
        var cue = lesson.cues().get(active);
        String cueText = cue.line();
        MenuSkin.plate(g,x,sy,videoWidth,h,MenuSkin.RUBY);
        MenuSkin.glint(g,x,sy,videoWidth,cueMotion,MenuSkin.AMBER);
        g.fill(x, sy, x + 2, sy + h, RED);
        if (font.width(cueText) > videoWidth - 8 && !cue.keys().isEmpty()) cueText = cue.chord();
        g.drawCenteredString(font, fit(font, cueText, videoWidth - 7), x + videoWidth / 2, sy + (h - 9) / 2, GOLD);
        if (over(x, sy, videoWidth, h) && font.width(cue.line()) > videoWidth - 8) tooltip = cue.line();
        sy += h + 2;
        int speed = small ? 35 : 43;
        int replay = small ? 35 : 53;
        action(g, x, sy, videoWidth - speed - replay - 4, h, tr(player.paused() ? "play" : "pause"), player::toggle, false);
        action(g, x + videoWidth - speed - replay - 2, sy, replay, h, tr("again"), () -> { player.seek(0); if (player.paused()) player.toggle(); }, false);
        action(g, x + videoWidth - speed, sy, speed, h, switch (player.speed()) {
            case 2 -> "0.5×"; case 4 -> "0.25×"; default -> "1×";
        }, player::slow, false);
        int below = sy + h + 5;
        if (below + 12 < height)
            g.drawString(font, fit(font, tr("scrub"), videoWidth), x + 1, below, MUTED, false);
        if (below + 40 < height && query.isBlank()) {
            var related = articles.stream().filter(a -> a.lessons().contains(row.id) && a.lessons().size() > 1)
                    .findFirst().orElse(null);
            if (related != null) {
                int n = 0, slotWidth = (videoWidth - 4) / 2;
                for (String other : related.lessons()) {
                    if (other.equals(row.id) || !catalog.lessons.containsKey(other)) continue;
                    if (n == 2) break;
                    var lessonId = other;
                    action(g, x + n++ * (slotWidth + 4), below + 15, slotWidth, 18,
                            "→  " + catalog.lessons.get(other).title(), () -> goTo(lessonId), false);
                }
            }
        }
        drawCues(g, lesson, active, panelX, y, right);
    }

    private void goTo(String lesson) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).id.equals(lesson)) { select(i); return; }
        }
    }

    private void drawCues(GuiGraphics g, LessonCatalog.Lesson lesson, int active, int left, int y, int right) {
        int bottom = height - 5;
        BlacklightUi.panel(g, left, y, right, bottom);
        int x = left + 6, w = right - x - 7;
        g.enableScissor(left, y + 1, right, bottom);
        int py = y + 6 - textOffset;
        String progress = (active + 1) + " / " + lesson.cues().size();
        if (w >= 104) {
            SkillArt.draw(g, lesson.id(), x - 1, py - 3, 15, true);
            String caption = lesson.form() == PowerForm.NONE ? tr("steps")
                    : Component.translatable("upgrade.blacklight."+lesson.form().id()).getString();
            g.drawString(font, fit(font, caption, w - font.width(progress) - 23), x + 17, py, GOLD, false);
        } else g.drawString(font, fit(font, tr("steps"), w - font.width(progress) - 6), x, py, GOLD, false);
        g.drawString(font, progress, right - 7 - font.width(progress), py, MUTED, false);
        py += 15;
        for (int i = 0; i < lesson.cues().size(); i++) {
            var cue = lesson.cues().get(i);
            int n = cue.at();
            String stamp = (n / 1000) + "." + (n / 100 % 10) + (n % 100 == 0 ? "" : "5");
            boolean chosen = i == active;
            String chord = cue.chord();
            int labelW = Math.max(12, w - 10 - font.width(stamp));
            List<FormattedCharSequence> cap = font.split(Component.literal(cue.label()), labelW);
            List<FormattedCharSequence> keys = chord.isEmpty() ? List.of() : font.split(Component.literal(chord), w - 9);
            int h = (cap.size() + keys.size()) * 11 + 5;
            int y1 = Math.max(y + 1, py), y2 = Math.min(py + h, bottom);
            if (y2 > y1) {
                var hit = new Target(x - 1, y1, w + 1, y2 - y1, () -> player.seek(cue.at()));
                targets.add(hit);
                MenuSkin.plate(g,x-1,py,w+1,h-1,chosen?MenuSkin.SELECTED:MenuSkin.INACTIVE);
                if(hit.inside(mouseX,mouseY))g.fill(x-1,py,x+w,py+h-1,0x245D5261);
                if(chosen) {
                    MenuSkin.glint(g,x-1,py,w+1,cueMotion,MenuSkin.AMBER);
                    int reach=Math.round((w-1)*cueMotion.focus());
                    g.fill(x,py+h-2,x+reach,py+h-1,0xFFA35F56);
                }
                if (chosen) g.fill(x - 1, py, x + 1, py + h - 1, RED);
                g.drawString(font, stamp, x + w - font.width(stamp) - 3, py + 3, MUTED, false);
                int lineY = py + 3;
                for (var part : cap) { g.drawString(font, part, x + 4, lineY, chosen ? TEXT : MUTED, false); lineY += 11; }
                for (var part : keys) { g.drawString(font, part, x + 4, lineY, chosen ? GOLD : TEXT, false); lineY += 11; }
            }
            py += h + 1;
        }
        g.fill(x, py + 2, right - 7, py + 3, LINE);
        py = lines(g, lesson.advice(), x, py + 9, w, 0xFFD8D6D1, 12);
        g.disableScissor();
        textMax = Math.max(0, py + textOffset + 6 - bottom);
        textOffset = Math.min(textOffset, textMax);
        scrollbar(g, right - 3, y + 1, bottom, textOffset, textMax);
    }
    private int lines(GuiGraphics g, String text, int x, int y, int w, int color, int step) {
        for (var part : font.split(Component.literal(text), w)) {
            if (y > 0 && y < height) g.drawString(font, part, x, y, color, false);
            y += step;
        }
        return y;
    }

    private void scrollbar(GuiGraphics g, int x, int y, int bottom, int offset, int max) {
        if (max <= 0) return;
        int h = bottom - y, bar = Math.max(8, h * h / (h + max));
        int start = y + (h - bar) * offset / max;
        g.fill(x, y, x + 2, bottom, 0xFF33323A);
        g.fill(x, start, x + 2, start + bar, 0xFFBA7770);
    }

    private void action(GuiGraphics g, int x, int y, int w, int h, String name, Runnable run, boolean accent) {
        action(g, x, y, w, h, name, run, accent, 0, height);
    }

    private void action(GuiGraphics g, int x, int y, int w, int h, String name, Runnable run, boolean accent, int start, int end) {
        int sy = Math.max(start, y);
        var t = new Target(x, sy, w, Math.min(y + h, end) - sy, run);
        targets.add(t);
        boolean hover = t.inside(mouseX, mouseY);
        MenuSkin.plate(g,x,y,w,h,hover?MenuSkin.SELECTED:accent?MenuSkin.RUBY:MenuSkin.INACTIVE);
        g.fill(x,y,x+w,y+1,hover?RED:LINE);
        if(hover)MenuSkin.corners(g,x,y,x+w,y+h,0xFFCD827B);
        if (accent) g.fill(x, y, x + 2, y + h, RED);
        String label = fit(font, name, w - 6);
        if (hover && !label.equals(name)) tooltip = name;
        g.drawCenteredString(font, label, x + w / 2, y + (h - 9) / 2, accent ? GOLD : TEXT);
    }

    private boolean over(int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    private void seek(double x) {
        double fraction = Math.max(0, Math.min(1, (x - scrubX) / Math.max(1, scrubW - 1)));
        player.seek((int) (fraction * player.duration()));
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && y >= top - 2 && showList() && x < rail && y >= listTop && y < height - 5) {
            setFocused(null);
            int py = (int) y - listTop + listOffset;
            for (int i = 0; i < positions.size(); i++) {
                if (py >= positions.get(i) && py < positions.get(i) + line) {
                    select(i);
                    drawer = false;
                    layout();
                    break;
                }
            }
            return true;
        }
        if (drawer && x >= rail && y >= top - 2) {
            drawer = false;
            layout();
            return true;
        }
        if (button == 0 && !drawer) {
            if (scrubW > 0 && x >= scrubX && x < scrubX + scrubW && y >= scrubY && y < scrubY + 9) {
                setFocused(null);
                dragging = true;
                seek(x);
                return true;
            }
            for (var t : targets) if (t.inside(x, y)) {
                setFocused(null);
                t.click.run();
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (dragging && button == 0) { seek(x); return true; }
        return super.mouseDragged(x, y, button, dx, dy);
    }
    @Override public boolean mouseReleased(double x, double y, int button) {
        if (dragging) { dragging = false; return true; }
        return super.mouseReleased(x, y, button);
    }
    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        int delta = (int) Math.round(vertical * line * 2);
        if (showList() && (drawer || x < rail)) listOffset = bound(listOffset - delta, 0, listMax);
        else textOffset = bound(textOffset - delta, 0, textMax);
        return true;
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        if (search.isFocused()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                setFocused(null);
                drawer = false;
                layout();
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (key == GLFW.GLFW_KEY_F && hasControlDown()) {
            drawer = folded();
            layout();
            setFocused(search);
            return true;
        }
        if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
            select(cursor + (key == GLFW.GLFW_KEY_UP ? -1 : 1));
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN) {
            textOffset = bound(textOffset + (key == GLFW.GLFW_KEY_PAGE_UP ? -1 : 1) * Math.max(32, height - 95), 0, textMax);
            return true;
        }
        if (tab == Tab.LESSONS && !rows.isEmpty()) {
            if (key == GLFW.GLFW_KEY_SPACE) { player.toggle(); return true; }
            if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
                var lesson = rows.get(cursor).lesson;
                int step = lesson.index(player.position()) + (key == GLFW.GLFW_KEY_LEFT ? -1 : 1);
                player.seek(lesson.cues().get(Math.floorMod(step, lesson.cues().size())).at());
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public void removed() { player.close(); }
    @Override public void onClose() {
        if (drawer) { drawer = false; layout(); }
        else if (previous != null) back();
        else minecraft.setScreen(parent);
    }
}
