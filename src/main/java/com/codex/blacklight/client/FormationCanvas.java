package com.codex.blacklight.client;

import com.codex.blacklight.city.FutianForce;
import com.codex.blacklight.network.FormationBook;
import com.codex.blacklight.network.FormationTree;
import com.codex.blacklight.network.TheaterView;
import java.util.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import static com.codex.blacklight.client.CommandDesk.*;

/**
 * Interactive collapsible military Order-of-Battle (OOB) hierarchy tree.
 * Displays vertical indented echelons (Corps -> Division -> Brigade -> Battalion -> Company -> Platoon -> Section)
 * with expand/collapse carets, connector lines, and an inline crisp blueprint vehicle manifest for focused battalions.
 */
public final class FormationCanvas {
    public enum EquipmentGroup {
        ARMOR("oob_grp_armor", 0xff62d49a),
        MOBILITY("oob_grp_mobility", 0xff7ec4e6),
        FIRE_AA("oob_grp_fire_aa", 0xfff0b254),
        AIR_RECON("oob_grp_air_recon", 0xffc698f0);
        public final String langKey;
        public final int accent;
        EquipmentGroup(String langKey, int accent) { this.langKey = langKey; this.accent = accent; }
    }

    /** Classify every vehicle/aircraft/UAV hull into its dedicated tactical equipment branch. */
    public static EquipmentGroup equipmentGroupOf(FormationBook.Type type) {
        if (type == null) return EquipmentGroup.ARMOR;
        return switch (type) {
            case TANK, APC -> EquipmentGroup.ARMOR;
            case HUMVEE, TRUCK -> EquipmentGroup.MOBILITY;
            case SPG, GUN, AA -> EquipmentGroup.FIRE_AA;
            case HELI, AIR, RECON_UAV, STRIKE_UAV -> EquipmentGroup.AIR_RECON;
        };
    }

    /** Pure headless-testable equipment grouping preserving original hull indices inside each branch. */
    public static Map<EquipmentGroup, List<Integer>> groupHullIndices(List<FormationBook.Hull> hulls) {
        var map = new EnumMap<EquipmentGroup, List<Integer>>(EquipmentGroup.class);
        for (var g : EquipmentGroup.values()) map.put(g, new ArrayList<>());
        if (hulls != null) {
            for (int i = 0; i < hulls.size(); i++) {
                var h = hulls.get(i);
                if (h != null) map.get(equipmentGroupOf(h.kind())).add(i);
            }
        }
        return map;
    }

    /** Crisp NATO/echelon rank code accompanying every row's dedicated pixel echelon emblem. */
    public static String echelonCode(int grade) {
        return switch (Math.clamp(grade, 0, 6)) {
            case 6 -> "XXX";
            case 5 -> "XX";
            case 4 -> "X";
            case 3 -> "II";
            case 2 -> "I";
            case 1 -> "•••";
            default -> "•";
        };
    }

    /** Distinct per-echelon emblem accent so Corps/Div/Bde/Bn/Co/Plt/Sec read apart in 0.1s. */
    public static int echelonColor(int grade, ServiceStyle style, boolean selected) {
        if (selected) return style.accent;
        return switch (Math.clamp(grade, 0, 6)) {
            case 6 -> 0xffb87818; // Corps gold
            case 5 -> 0xff9e6622; // Division bronze-gold
            case 4 -> style == ServiceStyle.MARINES ? 0xffb84c2e : 0xff3b6e8c; // Brigade / Marines
            case 3 -> 0xff2d6b56; // Battalion emerald
            case 2 -> 0xff466358; // Company sage
            default -> 0xff5a6e68; // Platoon/Section slate
        };
    }

    public record BranchEntry(int grade, int id, int size) {}
    public record TreeRow(int grade, int id, int size, int depth, boolean expandable, boolean expanded, boolean lastChild, int parentMask) {}
    public record StatusBadge(String langKey, int bgColor, int textColor) {}
    public record InfantryBreakdown(int total, int active, int rifle, int carbine, int heavy, int grenadier, int atRto,
                                    int activeDots, int reserveDots, int totalDots) {}
    private record Hit(int x, int y, int w, int h, Runnable select) {}

    /** Pure battalion infantry 5-specialty breakdown conserving exact authorized personnel totals and readiness dot counts. */
    public static InfantryBreakdown computeInfantryBreakdown(int authorized, int ready, int deployed, boolean watch) {
        int total = Math.max(0, authorized);
        int rdy = Math.max(0, ready);
        int dep = Math.max(0, deployed);
        int base = total > 0 ? total : Math.max(rdy, dep);
        int active = (ready >= 0 && deployed >= 0) ? Math.min(base, rdy + dep)
                : ready >= 0 ? Math.min(base, rdy)
                : deployed >= 0 ? Math.min(base, dep)
                : base;
        int carbine = base * (watch ? 18 : 15) / 100;
        int heavy = base * (watch ? 12 : 10) / 100;
        int grenadier = base * 6 / 100;
        int atRto = base * 4 / 100;
        int rifle = Math.max(0, base - carbine - heavy - grenadier - atRto);
        int totalDots = 24;
        int activeDots = base <= 0 ? 0 : Math.clamp(Math.round((float) Math.min(base, dep) * totalDots / base), 0, totalDots);
        int readyDots = base <= 0 ? 0 : Math.clamp(Math.round((float) Math.min(base, rdy) * totalDots / base), 0, totalDots - activeDots);
        if (ready < 0 && deployed < 0 && base > 0) {
            readyDots = totalDots;
        }
        return new InfantryBreakdown(base, active, rifle, carbine, heavy, grenadier, atRto, activeDots, readyDots, totalDots);
    }

    private static final String[] GRADES = {"section", "platoon", "company", "battalion", "brigade", "division", "corps"};
    private static final int LINE = 0xff839485, DARK = 0xff263e35;

    private final List<Hit> hits = new ArrayList<>();
    private final Set<Long> expandedNodes = new HashSet<>();
    private TheaterView.Post post;
    private FormationBook book;
    private int level = 6, index, battalion, vehicle, scroll, scrollMax;
    private int mouseX, mouseY;
    private boolean peoplePage;
    private UUID selectedPerson;
    private TheaterView.Person dossier;
    private UUID listedPost;
    private int listedGrade = -1, listedLeaf = -1;
    private Component directUnits;

    boolean peoplePage() { return peoplePage; }
    UUID inspectedOfficer() { return peoplePage && dossier != null && dossier.grade() >= 0 ? dossier.id() : null; }
    void togglePeople() { peoplePage = !peoplePage; scroll = 0; selectedPerson = null; dossier = null; }

    public static long nodeKey(int grade, int id) {
        return ((long) grade << 32) | (id & 0xFFFFFFFFL);
    }

    /** Pure 5-tier military damage-state badge (无损 / 轻损 / 中损 / 重损 / 击毁 + 待命), shared across Army & Air/Navy cards. */
    public static StatusBadge damageStatusBadge(int hp, int max, boolean lost) {
        if (lost) {
            return new StatusBadge("hull_tag_lost", 0xff5a1f20, 0xfff0c0bc);
        }
        if (hp < 0 || max <= 0) {
            return new StatusBadge("hull_tag_standby", 0xff354b49, 0xffddebe6);
        }
        if (hp >= max) {
            return new StatusBadge("hull_tag_live", 0xff226942, 0xffeefcf3);
        }
        float ratio = Math.clamp((float) hp / max, 0.0F, 1.0F);
        if (ratio >= 0.65F) {
            return new StatusBadge("hull_tag_dmg_light", 0xff748518, 0xfffffbe6);
        }
        if (ratio >= 0.30F) {
            return new StatusBadge("hull_tag_dmg_medium", 0xffb35b18, 0xfffff6e5);
        }
        return new StatusBadge("hull_tag_dmg_heavy", 0xffb5231e, 0xffffece8);
    }

    /** Crisp status badge for vehicle manifest cards — synced with continuous RTS damage severity, never shows '?'. */
    public static StatusBadge vehicleStatusBadge(FormationBook.Hull hull) {
        if (hull == null) {
            return new StatusBadge("hull_tag_standby", 0xff354b49, 0xffddebe6);
        }
        return damageStatusBadge(hull.hp(), hull.max(), hull.state() == FormationBook.Station.LOST);
    }

    /**
     * Classic RTS wireframe health ramp (StarCraft II / Warcraft III / Company of Heroes):
     * 100% emerald green -> 75% yellow-green -> 50% vivid yellow -> 25% warning orange -> 1% critical red.
     */
    public static int rtsHealthColor(float ratio) {
        float t = Math.clamp(ratio, 0.0F, 1.0F);
        if (t >= 0.75F) {
            return lerpRgb(0xff9ee042, 0xff42d96b, (t - 0.75F) / 0.25F);
        }
        if (t >= 0.50F) {
            return lerpRgb(0xfff2d238, 0xff9ee042, (t - 0.50F) / 0.25F);
        }
        if (t >= 0.25F) {
            return lerpRgb(0xfff07824, 0xfff2d238, (t - 0.25F) / 0.25F);
        }
        return lerpRgb(0xffe62e28, 0xfff07824, t / 0.25F);
    }

    private static int lerpRgb(int a, int b, float t) {
        float k = Math.clamp(t, 0.0F, 1.0F);
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * k);
        int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * k);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * k);
        return 0xff000000 | (r << 16) | (g << 8) | bl;
    }

    /** Compute immediate child echelons for any OOB node across both reference Futian forces and generic/joint forces. */
    public static List<BranchEntry> childrenOf(TheaterView.Post post, int grade, int id) {
        if (post == null || grade <= 0) return List.of();
        if (FormationTree.reference(post) && grade >= 4) {
            return FormationTree.visibleBranches(post, grade, id).stream()
                    .map(e -> new BranchEntry(e.grade(), e.id(), e.size())).toList();
        }
        var out = new ArrayList<BranchEntry>();
        boolean jointRoot = FormationTree.joint(post) && grade == 6;
        int count = grade == 6 ? (jointRoot ? 20 : Math.max(1, post.establishment() / FormationTree.size(5))) : 4;
        var layout = FormationTree.layout(post);
        for (int offset = 0; offset < count; offset++) {
            boolean marine = jointRoot && offset >= 10;
            int childGrade = marine ? 4 : grade - 1;
            int childId;
            if (marine) {
                childId = 40 + offset - 10;
            } else if (layout != null && grade == 5 && id >= (layout.hasDivision() ? 1 : 0)) {
                childId = layout.groupCount() + (id - (layout.hasDivision() ? 1 : 0)) * 4 + offset;
            } else if (layout != null && grade == 4 && id >= layout.groupCount()) {
                childId = layout.pools + (id - layout.groupCount()) * 4 + offset;
            } else {
                childId = id * 4 + offset;
            }
            out.add(new BranchEntry(childGrade, childId, FormationTree.unitSize(post, childGrade, childId)));
        }
        return List.copyOf(out);
    }

    /** Build flattened visible vertical OOB tree rows respecting expand/collapse state. */
    public static List<TreeRow> buildTreeRows(TheaterView.Post post, Set<Long> expanded) {
        if (post == null || post.grade() < 0) return List.of();
        var rows = new ArrayList<TreeRow>();
        int rootGrade = post.grade();
        int rootId = FormationTree.node(post, rootGrade, post.leaf());
        appendTreeNode(post, expanded, rootGrade, rootId, FormationTree.unitSize(post, rootGrade, rootId), 0, true, 0, rows);
        return List.copyOf(rows);
    }

    private static void appendTreeNode(TheaterView.Post post, Set<Long> expanded,
                                       int grade, int id, int size, int depth, boolean lastChild, int parentMask,
                                       List<TreeRow> out) {
        var kids = grade > 0 ? childrenOf(post, grade, id) : List.<BranchEntry>of();
        boolean expandable = !kids.isEmpty();
        boolean isOpen = expandable && expanded.contains(nodeKey(grade, id));
        out.add(new TreeRow(grade, id, size, depth, expandable, isOpen, lastChild, parentMask));
        if (!isOpen) return;
        int nextMask = depth > 0 && !lastChild ? (parentMask | (1 << (depth - 1))) : parentMask;
        for (int i = 0; i < kids.size(); i++) {
            var k = kids.get(i);
            appendTreeNode(post, expanded, k.grade(), k.id(), k.size(), depth + 1, i == kids.size() - 1, nextMask, out);
        }
    }

    public void bind(TheaterView.Post p) {
        boolean changed = !Objects.equals(p == null ? null : p.id(), post == null ? null : post.id());
        if (changed || p != null && post.grade() != p.grade()) {
            level = p == null ? 6 : p.grade();
            index = p == null ? 0 : node(p, level, p.leaf());
            battalion = p == null ? 0 : p.leaf() / 64;
            vehicle = scroll = 0;
            book = null;
            peoplePage = false;
            selectedPerson = null;
            dossier = null;
            expandedNodes.clear();
            post = p;
            if (post != null && post.grade() >= 0) {
                expandPathTo(Math.min(3, post.grade()), post.leaf() >> (2 * Math.min(3, post.grade())));
                expandedNodes.add(nodeKey(post.grade(), node(post, post.grade(), post.leaf())));
            }
        } else {
            post = p;
        }
        if (changed && post != null) query(-1);
    }

    void accept(FormationBook incoming) {
        if (post != null && incoming.post().equals(post.id()) && incoming.battalion() == battalion) book = incoming;
    }

    void query(int kit) {
        if (post == null) return;
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc != null && mc.getConnection() != null) {
            PacketDistributor.sendToServer(new FormationBook.Query(post.id(), battalion, kit));
        }
    }

    public int focusedLevel() { return level; }
    public int focusedIndex() { return index; }
    public int focusedBattalion() { return battalion; }
    public int currentEstablishment() { return establishment(); }
    public void drillInto(int g, int i) { focus(g, i); }
    void refreshBook() { if (level == 3) query(-1); }

    public void toggleExpand(int grade, int id) {
        long key = nodeKey(grade, id);
        if (!expandedNodes.remove(key)) expandedNodes.add(key);
    }

    public boolean isExpanded(int grade, int id) {
        return expandedNodes.contains(nodeKey(grade, id));
    }

    public void collapseAll() {
        expandedNodes.clear();
        if (post != null && post.grade() >= 0) {
            int rootId = node(post, post.grade(), post.leaf());
            expandedNodes.add(nodeKey(post.grade(), rootId));
            focus(post.grade(), rootId);
        }
    }

    private void expandPathTo(int targetGrade, int targetId) {
        if (post == null || post.grade() < 0) return;
        int prevLevel = level, prevIndex = index;
        level = targetGrade;
        index = targetId;
        for (int g = post.grade(); g > targetGrade; g--) {
            if (g == 5 && skipsDivision()) continue;
            expandedNodes.add(nodeKey(g, ancestor(g)));
        }
        level = prevLevel;
        index = prevIndex;
    }

    void home() {
        if (post != null && post.grade() >= 0) {
            int grade = Math.min(3, post.grade());
            int id = post.leaf() >> (2 * grade);
            expandPathTo(grade, id);
            expandedNodes.add(nodeKey(grade, id));
            focus(grade, id);
        }
    }

    boolean click(double x, double y) {
        for (var box : hits) {
            if (x >= box.x && x < box.x + box.w && y >= box.y && y < box.y + box.h) {
                box.select.run();
                return true;
            }
        }
        return false;
    }

    void wheel(double delta) { scroll = Math.clamp(scroll - (int) Math.round(delta * 22), 0, scrollMax); }

    private void focus(int g, int i) {
        level = g;
        index = i;
        vehicle = 0;
        if (skipsDivision() && post != null && !post.watch()) {
            // Keep Marines OOB view cleanly focused on Marines brigade instead of leaving unrelated Army division tree open
            expandedNodes.clear();
        }
        expandPathTo(g, i);
        if (g >= 3) expandedNodes.add(nodeKey(g, i));
        if (g <= 3) {
            int b = i >> (2 * (3 - g));
            if (b != battalion) book = null;
            battalion = b;
            query(-1);
        }
    }

    private Component name(int g, int i) {
        if (reference() && g == 5 && i >= baseDivisions()) return txt("reserve_div", i - baseDivisions() + 1);
        if (reference() && post.watch()) {
            if (g == 6) return txt("bw_command");
            if (g == 4 && i < layout().groupCount()) return txt("bw_group_" + i);
            if (g == 3 && i < layout().pools) return txt(i == layout().pools - 1 ? "bw_hq_detail" : "bw_detail", i + 1);
        } else if (reference()) {
            if (g == 6) return txt("field_command");
            if (g == 5 && i == 0) return txt("field_division");
            if (g == 4 && i == FutianForce.MARINES) return txt("field_regiment");
            if (g == 4 && i == FutianForce.SUPPORT) return txt("field_support");
            if (g == 3 && i == FutianForce.POOLS - 1) return txt("field_reg_hq");
            if (g == 3 && i < layout().pools && layout().group(i) == FutianForce.SUPPORT)
                return txt("field_detail", i - layout().first(FutianForce.SUPPORT) + 1);
        }
        var n = txt("unit_" + GRADES[g]);
        if (joint() && g == 4 && i >= 40) return txt("marine_bde", i - 39);
        if (g == 5 && i >= 4 && !joint()) return txt("reserve_div", i - 3);
        return Component.literal(String.format(Locale.ROOT, "%02d ", i + 1)).append(n);
    }

    private boolean joint() { return FormationTree.joint(post); }
    private FutianForce.Layout layout() { return FormationTree.layout(post); }
    private boolean reference() { return FormationTree.reference(post); }
    private int totalPools() { return FormationTree.totalPools(post); }
    private int baseDivisions() { return FormationTree.baseDivisions(post); }
    private int unitSize(int g, int i) { return FormationTree.unitSize(post, g, i); }

    /** Ordered clickable child echelons for reference-mode CORPS/DIVISION/BRIGADE drill-down (including escalated reinforcement pools). */
    public List<BranchEntry> visibleBranches() {
        return FormationTree.visibleBranches(post, level, index).stream()
                .map(e -> new BranchEntry(e.grade(), e.id(), e.size())).toList();
    }

    private static int node(TheaterView.Post p, int grade, int leaf) { return FormationTree.node(p, grade, leaf); }
    private int ancestor(int grade) { return FormationTree.ancestor(post, level, index, grade); }
    private boolean skipsDivision() { return FormationTree.skipsDivision(post, level, index); }
    public boolean skipsDivisionInBreadcrumbs() { return skipsDivision(); }
    ServiceStyle style() { if (post == null) return ServiceStyle.ARMY; if (post.watch()) return ServiceStyle.WATCH; return skipsDivision() ? ServiceStyle.MARINES : ServiceStyle.ARMY; }
    static String key(Enum<?> e) { return e.name().toLowerCase(Locale.ROOT); }
    static String shortModel(FormationBook.Type type, boolean watch) {
        return switch (type) {
            case TANK -> "M1A2";
            case APC -> "M2A3";
            case AA -> "M-SHORAD";
            case SPG -> "M109A7";
            case AIR -> txt("hull_air").getString();
            case TRUCK -> "FMTV";
            case HUMVEE -> "M1151";
            case GUN -> "M777";
            case HELI -> "AH-64";
            case RECON_UAV -> "RQ-7";
            case STRIKE_UAV -> watch ? "Switchblade" : "MQ-9";
        };
    }

    static String model(FormationBook.Type type, boolean watch) {
        return switch (type) {
            case TANK -> "M1A2 Abrams";
            case APC -> "M2A3 Bradley";
            case AA -> "M-SHORAD " + txt("hull_aa").getString();
            case SPG -> "M109A7 " + txt("hull_spg").getString();
            case AIR -> txt("hull_air").getString();
            case TRUCK -> "FMTV 6x6 " + txt("hull_truck").getString();
            case HUMVEE -> "M1151 HMMWV";
            case GUN -> "M777 " + txt("hull_gun").getString();
            case HELI -> "AH-64 " + txt("hull_heli").getString();
            case RECON_UAV -> "RQ-7 " + txt("hull_recon_uav").getString();
            case STRIKE_UAV -> watch ? ("Switchblade " + txt("hull_loiter_uav").getString())
                    : ("MQ-9 " + txt("hull_strike_uav").getString());
        };
    }

    private int establishment() { return unitSize(level, index); }
    Component commandScope() { return name(post.grade(), node(post, post.grade(), post.leaf())); }
    private boolean over(int x, int y, int w, int h) { return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h; }

    void draw(GuiGraphics g, Font f, int x, int y, int w, int h, int mx, int my, TheaterView theater, java.util.function.Consumer<UUID> openAir) {
        mouseX = mx;
        mouseY = my;
        var style = style();
        hits.clear();
        g.fill(x, y, x + w, y + h, style.paper);
        g.enableScissor(x, y, x + w, y + h);
        try {
            if (post == null || post.grade() < 0) {
                clipped(g, f, txt("find_post").getString(), x + 7, y + 8, w - 14, DARK);
                return;
            }
            if (peoplePage) {
                var station = theater.station(post.id());
                if (station == null) {
                    dossier = null;
                    scrollMax = 0;
                    scroll = 0;
                    clipped(g, f, txt("wing_unknown").getString(), x + 7, y + 8, w - 14, DARK);
                    return;
                }
                var people = station.people();
                dossier = people.stream().filter(p -> p.id().equals(selectedPerson)).findFirst().orElse(people.isEmpty() ? null : people.getFirst());
                int yy = y + 4 - scroll;
                style.heading(g, f, x + 4, yy, w - 8, txt("org_" + style.key).getString(), txt("muster_roll", people.size()).getString());
                yy += 38;
                for (var p : people) {
                    boolean on = p == dossier;
                    int rowBg = on ? DARK : over(x + 4, yy, w - 8, 19) ? 0xfff5edcb : 0xffd5d8c6;
                    g.fill(x + 4, yy, x + w - 4, yy + 19, rowBg);
                    int stripe = p.grade() >= 0 ? echelonColor(p.grade(), style, on) : style.accent;
                    g.fill(x + 4, yy, x + 7, yy + 19, stripe);
                    int tx = x + 10;
                    if (p.grade() >= 0 && p.grade() < GRADES.length) {
                        CommandArt.echelon(g, p.grade(), tx, yy + 3, 12, stripe);
                        tx += 15;
                        String code = echelonCode(p.grade());
                        int cw = Math.max(14, f.width(code) + 4);
                        g.fill(tx, yy + 4, tx + cw, yy + 15, on ? 0xff2c3f38 : 0xff22312c);
                        g.drawString(f, code, tx + (cw - f.width(code)) / 2, yy + 6, stripe, false);
                        tx += cw + 4;
                    } else {
                        CommandArt.infantryRole(g, 0, tx, yy + 3, 12, on ? JADE : DARK);
                        tx += 15;
                    }
                    String leftLabel = duty(p).getString();
                    if (!p.rank().isEmpty()) {
                        leftLabel = leftLabel + " · " + Component.translatable("rank.blacklight." + p.rank()).getString();
                    }
                    int rightW = Math.min(110, Math.max(64, w / 3));
                    int leftMax = Math.max(24, (x + w - 8 - rightW) - tx);
                    clipped(g, f, leftLabel, tx, yy + 5, leftMax, on ? INK : DARK);
                    String rightTag = "#" + p.id().toString().substring(0, 8) + (p.present() ? "" : " · " + txt("hull_tag_standby").getString());
                    clipped(g, f, rightTag, x + w - 6 - rightW, yy + 5, rightW - 2, on ? JADE : DARK);
                    hits.add(new Hit(x + 4, yy, w - 8, 19, () -> selectedPerson = p.id()));
                    yy += 21;
                }
                scrollMax = Math.max(0, yy + scroll - y - h);
                scroll = Math.min(scroll, scrollMax);
                if (scrollMax > 0) {
                    int thumb = Math.max(8, h * h / (h + scrollMax));
                    int sy = y + (h - thumb) * scroll / scrollMax;
                    g.fill(x + w - 2, sy, x + w, sy + thumb, LINE);
                }
                return;
            }

            int yy = y + 4 - scroll;
            // 1) Compact Military Unit Header
            style.heading(g, f, x + 4, yy, w - 8, name(level, index).getString(),
                    txt("org_" + style.key).getString() + "   /   " + txt("authorized_size", String.format(Locale.ROOT, "%,d", establishment())).getString());
            yy += 37;

            // 2) Compact Tree Control Strip (Fold All / My Unit + Joint Air & Navy Quick Tabs)
            int btnX = x + 4;
            int foldW = Math.min(62, Math.max(44, f.width(txt("tree_collapse_all")) + 10));
            int homeW = Math.min(66, Math.max(44, f.width(txt("tree_expand_home")) + 10));
            boolean overFold = over(btnX, yy, foldW, 15);
            g.fill(btnX, yy, btnX + foldW, yy + 15, overFold ? 0xfff5edcb : style.panel);
            g.renderOutline(btnX, yy, foldW, 15, LINE);
            clipped(g, f, txt("tree_collapse_all").getString(), btnX + 4, yy + 3, foldW - 8, DARK);
            hits.add(new Hit(btnX, yy, foldW, 15, this::collapseAll));
            btnX += foldW + 3;

            boolean overHome = over(btnX, yy, homeW, 15);
            g.fill(btnX, yy, btnX + homeW, yy + 15, overHome ? 0xfff5edcb : style.panel);
            g.renderOutline(btnX, yy, homeW, 15, LINE);
            clipped(g, f, txt("tree_expand_home").getString(), btnX + 4, yy + 3, homeW - 8, DARK);
            hits.add(new Hit(btnX, yy, homeW, 15, this::home));
            btnX += homeW + 4;

            if (!post.watch() && w - (btnX - x) >= 88) {
                int rem = x + w - 4 - btnX;
                int svcW = (rem - 3) / 2;
                for (int i = 0; i < 2; i++) {
                    String service = i == 0 ? "air" : "navy";
                    ServiceStyle svcStyle = i == 0 ? ServiceStyle.AIR : ServiceStyle.NAVY;
                    int sx = btnX + i * (svcW + 3);
                    var unit = theater.stations().stream().filter(s -> service.equals(s.service())).findFirst().orElse(null);
                    boolean overSvc = unit != null && over(sx, yy, svcW, 15);
                    g.fill(sx, yy, sx + svcW, yy + 15, unit == null ? 0xffd7d9cc : overSvc ? 0xfffff4cf : 0xffbdd0cd);
                    g.fill(sx, yy, sx + 2, yy + 15, i == 0 ? 0xff5a85a8 : 0xff2b5973);
                    svcStyle.badge(g, sx + 4, yy + 2, 11);
                    clipped(g, f, txt("org_" + service).getString(), sx + 17, yy + 3, Math.max(8, svcW - 19), unit == null ? 0xff6d7772 : DARK);
                    if (unit != null) hits.add(new Hit(sx, yy, svcW, 15, () -> openAir.accept(unit.post())));
                }
            }
            yy += 19;

            // 3) Collapsible Vertical Hierarchical OOB Tree with Dedicated 7-Tier Echelon & Branch Insignia
            var rows = buildTreeRows(post, expandedNodes);
            int rootTotal = Math.max(1, FormationTree.totalAuthorized(post));
            boolean homeSkipsDiv = FormationTree.skipsDivision(post, 0, post.leaf());
            int rowH = 19;
            for (var row : rows) {
                boolean selected = row.grade() == level && row.id() == index;
                boolean isHome = !(row.grade() == 5 && homeSkipsDiv) && row.id() == node(post, row.grade(), post.leaf());
                boolean isMarineRow = !post.watch() && FormationTree.skipsDivision(post, row.grade(), row.id());
                ServiceStyle rowStyle = post.watch() ? ServiceStyle.WATCH : isMarineRow ? ServiceStyle.MARINES : ServiceStyle.ARMY;
                boolean hovered = over(x + 4, yy, w - 8, rowH - 1);
                int rowBg = selected ? rowStyle.ink
                        : hovered ? 0xfff5edcb
                        : isMarineRow ? 0xffe4d3bc
                        : isHome ? 0xffc6d4c4 : (row.depth() % 2 == 0 ? rowStyle.panel : 0xffd1d8c6);
                g.fill(x + 4, yy, x + w - 4, yy + rowH - 1, rowBg);
                int leftEdgeCol = selected ? rowStyle.accent : echelonColor(row.grade(), rowStyle, false);
                g.fill(x + 4, yy, x + 6, yy + rowH - 1, leftEdgeCol);

                // Indentation connector tree guide lines (│, ├, └)
                int indentStep = Math.min(12, Math.max(8, w / 36));
                int baseX = x + 8;
                int guideCol = selected ? 0xff709184 : LINE;
                for (int d = 0; d < row.depth(); d++) {
                    int gx = baseX + d * indentStep + 4;
                    if (d < row.depth() - 1) {
                        if (((row.parentMask() >>> d) & 1) != 0) {
                            g.vLine(gx, yy, yy + rowH - 1, guideCol);
                        }
                    } else {
                        g.vLine(gx, yy, row.lastChild() ? yy + rowH / 2 : yy + rowH - 1, guideCol);
                        g.hLine(gx, gx + indentStep - 5, yy + rowH / 2, guideCol);
                    }
                }

                int caretX = baseX + row.depth() * indentStep;
                int textColor = selected ? INK : DARK;
                if (row.expandable()) {
                    String caret = row.expanded() ? "▾" : "▸";
                    g.drawString(f, caret, caretX, yy + 5, selected ? rowStyle.accent : DARK, false);
                    final int rg = row.grade(), ri = row.id();
                    hits.add(new Hit(caretX - 2, yy, 11, rowH - 1, () -> toggleExpand(rg, ri)));
                } else {
                    g.fill(caretX + 2, yy + 8, caretX + 5, yy + 11, selected ? rowStyle.accent : LINE);
                }

                // High-contrast 12x12 military echelon emblem BEFORE text + branch emblem for Marines/Blackwatch!
                int iconX = caretX + 9;
                int emblemCol = echelonColor(row.grade(), rowStyle, selected);
                g.fill(iconX - 1, yy + 2, iconX + 13, yy + 16, selected ? 0x66000000 : 0x26182622);
                CommandArt.echelon(g, row.grade(), iconX, yy + 3, 12, emblemCol);
                int labelX = iconX + 15;
                if ((isMarineRow && row.grade() == 4) || (post.watch() && row.grade() == 6)) {
                    rowStyle.badge(g, labelX, yy + 3, 12);
                    labelX += 14;
                }

                String sizeStr = String.format(Locale.ROOT, "%,d", row.size());
                int sizeW = f.width(sizeStr);
                String eCode = echelonCode(row.grade());
                int codeW = f.width(eCode) + 6;
                int codeX = x + w - 10 - sizeW - codeW - 4;
                boolean showCode = codeX > labelX + 36;
                int labelMaxW = Math.max(20, (showCode ? codeX - 4 : (x + w - 10 - sizeW - 4)) - labelX);
                String labelStr = name(row.grade(), row.id()).getString();
                if (isHome && !selected) labelStr = "★ " + labelStr;
                clipped(g, f, labelStr, labelX, yy + 5, labelMaxW, textColor);
                if (showCode) {
                    g.fill(codeX, yy + 3, codeX + codeW, yy + 14, selected ? 0x55000000 : 0x281e2c28);
                    g.drawString(f, eCode, codeX + 3, yy + 5, selected ? rowStyle.accent : emblemCol, false);
                }
                g.drawString(f, sizeStr, x + w - 8 - sizeW, yy + 5, selected ? rowStyle.accent : 0xff3b5249, false);

                // Subtle relative strength bar along bottom of row for upper echelons
                if (row.grade() >= 3) {
                    int barW = Math.max(2, (int) ((long) (w - 8) * Math.min(row.size(), rootTotal) / rootTotal));
                    g.fill(x + 4, yy + rowH - 2, x + 4 + barW, yy + rowH - 1, selected ? rowStyle.accent : leftEdgeCol);
                }

                final int rg = row.grade(), ri = row.id();
                hits.add(new Hit(iconX, yy, Math.max(12, x + w - 4 - iconX), rowH - 1, () -> focus(rg, ri)));
                yy += rowH;

                // 4) Inline Categorized Equipment Manifest + Tactical Infantry Cards right under selected Battalion!
                if (selected && row.grade() == 3 && book != null && !book.hulls().isEmpty()) {
                    yy = drawVehicleDrawer(g, f, rowStyle, x, yy, w, h);
                }
            }

            scrollMax = Math.max(0, yy + scroll + 4 - (y + h));
            scroll = Math.min(scroll, scrollMax);
            if (scrollMax > 0) {
                g.fill(x + w - 4, y + 2, x + w - 1, y + h - 2, 0x44000000);
                int thumb = Math.max(12, h * h / (h + scrollMax));
                int sy = y + (h - thumb) * scroll / scrollMax;
                g.fill(x + w - 4, sy, x + w - 1, sy + thumb, style.accent);
            }
        } finally {
            g.disableScissor();
        }
    }

    private int drawVehicleDrawer(GuiGraphics g, Font f, ServiceStyle style, int x, int yy, int w, int viewportH) {
        int padX = x + 12;
        int innerW = Math.max(80, w - 18);
        var grouped = groupHullIndices(book.hulls());
        int armorN = grouped.get(EquipmentGroup.ARMOR).size();
        int mobN = grouped.get(EquipmentGroup.MOBILITY).size();
        int fireN = grouped.get(EquipmentGroup.FIRE_AA).size();
        int airN = grouped.get(EquipmentGroup.AIR_RECON).size();

        // Top Battalion Equipment Summary Strip with per-branch counts
        g.fill(padX - 2, yy, padX + innerW + 2, yy + 14, 0xff1c2f2a);
        String topSummary = txt("manifest", txt("kit_" + key(book.kit())), book.hulls().size()).getString()
                + "  ·  " + txt("oob_cat_summary", armorN, mobN, fireN, airN).getString();
        clipped(g, f, topSummary, padX + 4, yy + 3, innerW - 8, style.accent);
        yy += 16;

        int cols = Math.max(2, Math.min(4, innerW / 92));
        int cellGap = 3;
        int cellW = Math.min(innerW, Math.max(54, (innerW - cellGap * (cols - 1)) / cols));
        int cellH = Math.clamp(cellW * 54 / 100, 42, 54);

        for (var grp : EquipmentGroup.values()) {
            var indices = grouped.get(grp);
            if (indices == null || indices.isEmpty()) continue;
            int liveCnt = 0, lostCnt = 0, standbyCnt = 0;
            for (int hi : indices) {
                var h = book.hulls().get(hi);
                if (h.state() == FormationBook.Station.LOST) lostCnt++;
                else if (h.hp() >= 0 && h.max() > 0) liveCnt++;
                else standbyCnt++;
            }
            // Crisp category sub-header bar with live counts
            g.fill(padX - 2, yy, padX + innerW + 2, yy + 12, 0xff162623);
            g.fill(padX - 2, yy, padX + 1, yy + 12, grp.accent);
            String grpHeader = txt(grp.langKey).getString() + " · " + txt("oob_grp_count", indices.size(), liveCnt).getString()
                    + (lostCnt > 0 ? " · " + txt("oob_grp_lost", lostCnt).getString() : "")
                    + (standbyCnt > 0 ? " · " + txt("oob_grp_standby", standbyCnt).getString() : "");
            clipped(g, f, grpHeader, padX + 5, yy + 2, innerW - 8, grp.accent);
            yy += 13;

            int grpRows = Math.ceilDiv(indices.size(), cols);
            for (int k = 0; k < indices.size(); k++) {
                int hi = indices.get(k);
                var hull = book.hulls().get(hi);
                int r = k / cols, c = k % cols;
                int sx = padX + c * (cellW + cellGap);
                int sy = yy + r * (cellH + 2);
                int cell = c == cols - 1 ? Math.max(cellW, padX + innerW - sx) : cellW;
                int ch = cellH;
                boolean sel = vehicle == hi;
                boolean hover = over(sx, sy, cell, ch);
                boolean lost = hull.state() == FormationBook.Station.LOST;

                int plateBg = lost ? (sel ? 0xff2b1114 : 0xff220f12)
                        : sel ? 0xff0f2420 : hover ? 0xff223d37 : 0xff192f2b;
                int gridLine = lost ? 0xff34161a : sel ? 0xff19352f : 0xff203b35;
                g.fill(sx, sy, sx + cell, sy + ch, plateBg);
                for (int gx = sx + 8; gx < sx + cell - 2; gx += 14) g.vLine(gx, sy + 2, sy + ch - 13, gridLine);
                for (int gy = sy + 8; gy < sy + ch - 13; gy += 10) g.hLine(sx + 2, sx + cell - 2, gy, gridLine);
                g.fill(sx, sy + ch - 13, sx + cell, sy + ch, lost ? 0xff1b0b0d : sel ? 0xff152e29 : 0xff12221f);
                g.hLine(sx + 1, sx + cell - 1, sy + ch - 13, sel ? style.accent : lost ? 0xffa82b2b : 0xff36564e);
                g.renderOutline(sx, sy, cell, ch, sel ? style.accent : lost ? 0xffb82c2c : hover ? 0xff6b8f84 : 0xff2f4a43);

                int color = hull.hp() >= 0 || lost
                        ? hullColor(hull) : (sel ? 0xffe4f0eb : 0xffc2d2cc);
                int sw = Math.min(cell - 8, (ch - 15) * 2);
                int sh = Math.max(1, sw / 2);
                CommandArt.vehicle(g, hull.kind(), sx + (cell - sw) / 2, sy + Math.max(3, (ch - 13 - sh) / 2), sw, color);
                if (lost) {
                    // Full-card bold "Signal Lost / 掉线红" diagonal crimson X across the entire wrecked CAD plate!
                    CommandArt.drawLostCross(g, sx, sy, cell, ch - 13);
                }

                // Crisp status badge in top-left corner (clamped strictly inside card width)
                var badge = vehicleStatusBadge(hull);
                String badgeTxt = txt(badge.langKey()).getString();
                int bw = Math.min(Math.max(8, cell - 4), f.width(badgeTxt) + 5);
                g.fill(sx + 2, sy + 2, sx + 2 + bw, sy + 11, badge.bgColor());
                clipped(g, f, badgeTxt, sx + 4, sy + 3, Math.max(4, bw - 3), badge.textColor());

                String serial = String.format(Locale.ROOT, "#%02d", hull.serial() + 1);
                String fullTag = serial + " " + model(hull.kind(), post != null && post.watch());
                String plateTag = f.width(fullTag) <= cell - 8
                        ? fullTag
                        : serial + " " + shortModel(hull.kind(), post != null && post.watch());
                clipped(g, f, plateTag, sx + 4, sy + ch - 11, cell - 8,
                        sel ? style.accent : lost ? 0xffe69c98 : 0xffe9efe8);
                if (!lost && hull.max() > 0 && hull.hp() > 0) {
                    g.fill(sx + 1, sy + ch - 2, sx + cell - 1, sy + ch - 1, 0xff0d1715);
                    int barFill = Math.min(cell - 2, Math.max(1, (int) ((long) (cell - 2) * hull.hp() / hull.max())));
                    g.fill(sx + 1, sy + ch - 2, sx + 1 + barFill, sy + ch - 1, color);
                }
                final int pick = hi;
                hits.add(new Hit(sx, sy, cell, ch, () -> vehicle = pick));
            }
            yy += grpRows * (cellH + 2) + 2;
        }
        int afterVehicles = yy + 2;
        afterVehicles = drawInfantryMatrix(g, f, style, padX, afterVehicles, innerW);
        return drawAirspaceReconStrip(g, f, style, padX, afterVehicles, innerW);
    }

    /** Zone B: 5 Pentagon Tactical Infantry Role Cards with pixel weapon silhouettes, share %, readiness bars & fireteam pips. */
    private int drawInfantryMatrix(GuiGraphics g, Font f, ServiceStyle style, int x, int yy, int w) {
        var b = computeInfantryBreakdown(establishment(), book.ready(), book.deployed(), post != null && post.watch());
        boolean wrap = w < 190;
        int cellGap = 2;
        int subH = 42;
        int cardH = wrap ? (16 + subH * 2 + cellGap) : 58;
        g.fill(x - 2, yy, x + w + 2, yy + cardH, 0xff162925);
        g.renderOutline(x - 2, yy, w + 4, cardH, 0xff2f4a43);
        g.fill(x - 2, yy, x + w + 2, yy + 12, 0xff1e3530);
        int activePct = b.total() <= 0 ? 100 : Math.clamp(Math.round(b.active() * 100.0F / b.total()), 0, 100);
        String header = txt("oob_infantry_zone", b.total()).getString() + "  ·  " + txt("oob_infantry_ready", b.active(), activePct).getString();
        clipped(g, f, header, x + 2, yy + 2, w - 4, style.accent);

        String[] labels = {
                txt("oob_role_rifle").getString(),
                txt("oob_role_carbine").getString(),
                txt("oob_role_heavy").getString(),
                txt("oob_role_grenadier").getString(),
                txt("oob_role_at_rto").getString()
        };
        int[] counts = {b.rifle(), b.carbine(), b.heavy(), b.grenadier(), b.atRto()};
        int[] colors = {0xff6be09a, 0xff7ec8eb, 0xfff0b254, 0xffd698e0, 0xffeb7a6c};
        float readyFrac = b.total() <= 0 ? 1.0F : Math.clamp((float) b.active() / b.total(), 0.0F, 1.0F);
        int readyBarCol = rtsHealthColor(readyFrac);
        for (int i = 0; i < 5; i++) {
            int cx, rowY, cw;
            if (!wrap) {
                int cellW = (w - cellGap * 4) / 5;
                cx = x + i * (cellW + cellGap);
                cw = i == 4 ? Math.max(16, x + w - cx) : cellW;
                rowY = yy + 14;
            } else if (i < 3) {
                int cellW = (w - cellGap * 2) / 3;
                cx = x + i * (cellW + cellGap);
                cw = i == 2 ? Math.max(16, x + w - cx) : cellW;
                rowY = yy + 14;
            } else {
                int j = i - 3;
                int cellW = (w - cellGap) / 2;
                cx = x + j * (cellW + cellGap);
                cw = j == 1 ? Math.max(16, x + w - cx) : cellW;
                rowY = yy + 14 + subH + cellGap;
            }
            g.fill(cx, rowY, cx + cw, rowY + subH, 0xff10201d);
            g.renderOutline(cx, rowY, cw, subH, 0xff26413b);
            g.fill(cx, rowY, cx + cw, rowY + 2, colors[i]);

            // Custom 16x16 pixel weapon/role silhouette on the left + count & % on the right!
            int iconSz = cw >= 62 ? 16 : 12;
            CommandArt.infantryRole(g, i, cx + 3, rowY + 5, iconSz, colors[i]);
            int tx = cx + 5 + iconSz;
            int sharePct = (b.total() <= 0 || counts[i] <= 0) ? 0 : Math.max(1, Math.round(counts[i] * 100.0F / b.total()));
            clipped(g, f, labels[i], tx, rowY + 4, Math.max(10, cw - (tx - cx) - 2), 0xffe2ede8);
            clipped(g, f, counts[i] + " (" + sharePct + "%)", tx, rowY + 14, Math.max(10, cw - (tx - cx) - 2), colors[i]);

            // 4-pip fireteam readiness blocks
            int pipY = rowY + 27;
            int litPips = Math.round(readyFrac * 4.0F);
            int pipW = Math.max(4, (cw - 14) / 4);
            for (int p = 0; p < 4; p++) {
                int px = cx + 4 + p * (pipW + 2);
                g.fill(px, pipY, px + pipW, pipY + 4, p < litPips ? colors[i] : 0xff243733);
            }
            // Bottom readiness HP strip
            g.fill(cx + 3, rowY + subH - 5, cx + cw - 3, rowY + subH - 3, 0xff0b1412);
            int fillW = Math.max(1, Math.round((cw - 6) * readyFrac));
            g.fill(cx + 3, rowY + subH - 5, cx + 3 + fillW, rowY + subH - 3, readyBarCol);
        }
        return yy + cardH + 3;
    }

    /** Zone C: Live Airspace, Support & Recon-Fire Network telemetry bar. */
    private int drawAirspaceReconStrip(GuiGraphics g, Font f, ServiceStyle style, int x, int yy, int w) {
        int reconUavs = 0, strikeUavs = 0, gunships = 0, humvees = 0;
        for (var h : book.hulls()) {
            if (h.state() == FormationBook.Station.LOST) continue;
            if (h.kind() == FormationBook.Type.RECON_UAV) reconUavs++;
            else if (h.kind() == FormationBook.Type.STRIKE_UAV) strikeUavs++;
            else if (h.kind() == FormationBook.Type.HELI || h.kind() == FormationBook.Type.AIR) gunships++;
            else if (h.kind() == FormationBook.Type.HUMVEE) humvees++;
        }
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc != null && mc.level != null && mc.player != null) {
            var box = mc.player.getBoundingBox().inflate(160.0);
            reconUavs = Math.max(reconUavs, mc.level.getEntitiesOfClass(com.codex.blacklight.entity.MilitaryUav.class, box, e -> e.isAlive()).size());
            strikeUavs = Math.max(strikeUavs, mc.level.getEntitiesOfClass(com.codex.blacklight.entity.MilitaryAttackUav.class, box, e -> e.isAlive()).size());
            gunships = Math.max(gunships, mc.level.getEntitiesOfClass(com.codex.blacklight.entity.BlackwatchHelicopter.class, box, e -> e.isAlive()).size());
            humvees = Math.max(humvees, mc.level.getEntitiesOfClass(com.codex.blacklight.entity.MilitaryVehicle.class, box,
                    v -> v.isAlive() && v.fieldEquipment() == com.codex.blacklight.military.vehicle.FieldEquipment.RECON_HUMVEE).size());
        }
        boolean netOnline = reconUavs + strikeUavs + humvees > 0;
        int stripH = 14;
        g.fill(x - 2, yy, x + w + 2, yy + stripH, 0xff142522);
        g.renderOutline(x - 2, yy, w + 4, stripH, netOnline ? 0xff469476 : 0xff2f4a43);
        g.fill(x, yy + 4, x + 5, yy + 9, netOnline ? 0xff42d96b : 0xff6e7f7a);
        String line = txt("oob_air_recon_strip", humvees, reconUavs, strikeUavs, gunships,
                txt(netOnline ? "oob_recon_online" : "oob_recon_standby").getString()).getString();
        clipped(g, f, line, x + 8, yy + 3, w - 10, netOnline ? 0xffd7f5e5 : 0xff9eb2ab);
        return yy + stripH + 4;
    }

    static int hullColor(FormationBook.Hull h) {
        if (h == null) return 0xffc2d2cc;
        if (h.state() == FormationBook.Station.LOST) return 0xff783430; // Charred dark rust-crimson wreck (distinct from critical live red)
        if (h.max() <= 0 || h.hp() < 0) return 0xffc2d2cc;
        return rtsHealthColor((float) h.hp() / h.max());
    }

    int insignia(GuiGraphics g, Font font, int x, int y, int width) {
        if (post == null) return y;
        if (peoplePage) {
            if (dossier == null) return y;
            var style = style();
            int ec = dossier.grade() >= 0 ? echelonColor(dossier.grade(), style, true) : style.accent;
            g.fill(x, y, x + width, y + 36, style.ink);
            g.fill(x, y, x + 3, y + 36, ec);
            if (dossier.grade() >= 0 && dossier.grade() < GRADES.length) {
                CommandArt.echelon(g, dossier.grade(), x + 7, y + 6, 24, ec);
            } else {
                style.badge(g, x + 7, y + 5, 26);
            }
            String title = duty(dossier).getString();
            String sub = !dossier.rank().isEmpty()
                    ? Component.translatable("rank.blacklight." + dossier.rank()).getString()
                    : txt("org_" + style.key).getString();
            if (dossier.grade() >= 0) sub = "[" + echelonCode(dossier.grade()) + "] " + sub;
            clipped(g, font, title, x + 36, y + 6, width - 40, INK);
            clipped(g, font, sub, x + 36, y + 20, width - 40, ec);
            return y + 41;
        }
        if (level == 3 && book != null && !book.hulls().isEmpty()) {
            var h = book.hulls().get(Math.min(vehicle, book.hulls().size() - 1));
            int color = h.hp() >= 0 || h.state() == FormationBook.Station.LOST ? hullColor(h) : 0xffd5decb;
            g.fill(x, y, x + width, y + 46, 0xff182c28);
            for (int px = x + 5; px < x + width - 4; px += 10) g.vLine(px, y + 35, y + 37, 0xff456052);
            int sw = Math.min(84, width / 2);
            CommandArt.vehicle(g, h.kind(), x + 2, y + 2, sw, color);
            if (h.state() == FormationBook.Station.LOST) {
                CommandArt.drawLostCross(g, x + 2, y + 2, sw, Math.max(24, sw / 2));
            }
            int xx = x + sw + 5;
            clipped(g, font, "#" + String.format(Locale.ROOT, "%03d", h.serial() + 1), xx, y + 4, width - sw - 8, INK);
            clipped(g, font, model(h.kind(), post != null && post.watch()), xx, y + 15, width - sw - 8, color);
            String dmgKey = h.state() == FormationBook.Station.LOST ? "hull_status_lost"
                    : h.hp() < 0 || h.max() <= 0 ? "hull_status_unknown"
                    : h.hp() * 4 <= h.max() ? "hull_status_crit"
                    : h.hp() < h.max() ? "hull_status_dmg" : "hull_status_ready";
            clipped(g, font, txt(dmgKey).getString(), xx, y + 26, width - sw - 8, color);
            if (h.max() > 0 && h.hp() >= 0) meter(g, x + 3, y + 40, width - 6, h.hp(), h.max(), color);
            return y + 51;
        }
        var style = style();
        g.fill(x, y, x + width, y + 31, style.ink);
        style.badge(g, x + 3, y + 2, 26);
        clipped(g, font, txt("org_" + style.key).getString(), x + 34, y + 4, width - 37, INK);
        clipped(g, font, txt(post.grade() >= 0 ? "authorized" : "observed").getString(), x + 34, y + 18, width - 37, MUTED);
        return y + 36;
    }

    private static String localizeCareerEntry(String entry, boolean watch) {
        if (entry == null || entry.isBlank()) return "";
        String[] prefixes = {"APPOINTED", "PROMOTED", "TRANSFERRED", "BATTLE", "KIA", "REPLACED"};
        String[] keys = {"career_appointed", "career_promoted", "career_transferred", "career_battle", "career_kia", "career_replaced"};
        for (int i = 0; i < prefixes.length; i++) {
            if (entry.startsWith(prefixes[i])) {
                String label = txt(keys[i]).getString();
                String tail = entry.substring(prefixes[i].length()).trim();
                if (tail.startsWith("G")) {
                    int sp = tail.indexOf(' ');
                    String num = sp > 1 ? tail.substring(1, sp) : tail.substring(1);
                    String rest = sp > 0 ? tail.substring(sp) : "";
                    try {
                        int g = Integer.parseInt(num);
                        if (g >= 0 && g < GRADES.length) {
                            return label + " · "
                                    + Component.translatable("war.blacklight." + (watch ? "watch_" : "army_") + GRADES[g]).getString()
                                    + rest;
                        }
                    } catch (NumberFormatException ignored) {}
                }
                return tail.isEmpty() ? label : label + " · " + tail;
            }
        }
        return entry;
    }

    void details(java.util.function.BiConsumer<Component, Integer> row) {
        if (post == null) return;
        if (peoplePage && dossier != null && dossier.grade() >= 0 && dossier.grade() < GRADES.length) {
            if (dossier.base() != null) row.accept(txt("officer_base", dossier.base().getX(), dossier.base().getZ()), JADE);
            if (dossier.leaf() >= 0) row.accept(txt("scope", name(dossier.grade(), node(post, dossier.grade(), dossier.leaf()))), INK);
            if (dossier.leaf() >= 0 && dossier.grade() > 0) {
                if (!post.id().equals(listedPost) || listedGrade != dossier.grade() || listedLeaf != dossier.leaf()) {
                    listedPost = post.id();
                    listedGrade = dossier.grade();
                    listedLeaf = dossier.leaf();
                    var units = new java.util.LinkedHashSet<String>();
                    int child = listedGrade - 1;
                    int maxLeaves = reference() ? totalPools() * 64 : post.establishment() / 8;
                    for (int leaf = 0; leaf < maxLeaves;) {
                        int b = leaf / 64, lb = listedLeaf / 64;
                        boolean inBase = reference() && b < layout().pools;
                        int sub = child == 5 && (reference() ? (inBase && !layout().covers(5, leaf, leaf)) : joint() && leaf >= 10240) ? 4 : child;
                        boolean covers;
                        if (!reference()) covers = node(post, listedGrade, listedLeaf) == node(post, listedGrade, leaf);
                        else if (listedGrade == 6) covers = true;
                        else if (inBase && lb < layout().pools) covers = layout().covers(listedGrade, listedLeaf, leaf);
                        else if (!inBase && lb >= layout().pools) covers = node(post, listedGrade, listedLeaf) == node(post, listedGrade, leaf);
                        else covers = false;
                        if (covers) units.add(name(sub, node(post, sub, leaf)).getString());
                        leaf += 1 << (2 * Math.min(sub, 3));
                    }
                    directUnits = txt("direct_units", String.join(" · ", units));
                }
                row.accept(directUnits, MUTED);
            }
            if (dossier.previous() != null) row.accept(txt("former_chief", dossier.previous().toString().substring(0, 8)), AMBER);
            if (!dossier.career().isEmpty()) {
                row.accept(txt("career_history"), JADE);
                for (String entry : dossier.career()) row.accept(Component.literal("· " + localizeCareerEntry(entry, post.watch())), MUTED);
            }
        }
        if (peoplePage) {
            if (dossier == null) { row.accept(txt("wing_unknown"), MUTED); return; }
            var p = dossier;
            row.accept(Component.literal("#" + p.id().toString().substring(0, 8)), JADE);
            if (p.present()) {
                row.accept(txt("vital", p.health(), p.max()), INK);
                if (p.rounds() >= 0) {
                    row.accept(txt("roll_rounds", p.rounds(), p.reserve()), AMBER);
                    row.accept(Component.translatable("file.blacklight." + p.decision()), MUTED);
                }
            } else row.accept(txt("wing_unknown"), MUTED);
            return;
        }
        if (level == 3 && book != null && !book.hulls().isEmpty()) {
            var type = book.hulls().get(Math.min(vehicle, book.hulls().size() - 1)).kind();
            if (type == FormationBook.Type.TANK || type == FormationBook.Type.APC)
                row.accept(txt(type == FormationBook.Type.TANK ? "m1_size" : "m2_size"), INK);
        }
        row.accept(name(level, index), JADE);
        row.accept(txt("authorized_size", String.format(Locale.ROOT, "%,d", establishment())), INK);
        if (level == 3 && book != null) {
            if (book.ready() >= 0) {
                int cap = establishment();
                int shownReady = cap > 0 ? Math.min(cap, book.ready()) : book.ready();
                row.accept(txt("men", shownReady, book.deployed()), MUTED);
            }
            if (!book.hulls().isEmpty()) {
                var h = book.hulls().get(Math.min(vehicle, book.hulls().size() - 1));
                row.accept(txt("state_" + key(h.state())), AMBER);
                if (h.hp() >= 0) row.accept(txt("condition", h.hp(), h.max(), h.rounds(), h.crew()), INK);
            }
            if (book.exchanged() >= 0) row.accept(txt(post.watch() ? "swapped_watch" : "swapped", book.exchanged() + 1), JADE);
        } else if (level > 0) row.accept(txt("tree_help"), MUTED);
        if (index == node(post, level, post.leaf()) && post.staffed().contains(level)) row.accept(txt("staffed"), JADE);
        if (post.grade() >= 0) row.accept(txt("posting", Component.translatable("war.blacklight." + (post.watch() ? "watch_" : "army_") + GRADES[post.grade()])), AMBER);
    }

    private Component duty(TheaterView.Person p) {
        if (p.grade() >= 0 && p.grade() < GRADES.length)
            return Component.translatable("war.blacklight." + (post.watch() ? "watch_" : "army_") + GRADES[p.grade()]);
        return personRole(p);
    }

    static Component personRole(TheaterView.Person p) {
        return p.role().equals("specialist") ? Component.translatable("entity.blacklight.super_soldier")
                : p.role().equals("unknown") ? txt("role_unknown")
                : Component.translatable("role.blacklight." + p.role());
    }

    boolean editable() { return !peoplePage && level == 3 && book != null && book.nextKit() >= 0; }
    void nextKit() { if (editable()) query(book.nextKit()); }
}
