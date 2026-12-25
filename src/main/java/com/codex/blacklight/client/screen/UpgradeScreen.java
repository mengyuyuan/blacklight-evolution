package com.codex.blacklight.client.screen;

import com.codex.blacklight.client.SkillArt;

import com.codex.blacklight.client.MenuSkin;
import com.codex.blacklight.client.MenuMotion;
import com.codex.blacklight.client.PresentationSettings;

import com.codex.blacklight.client.SkillBindings;
import com.codex.blacklight.client.BlacklightUi;
import java.util.EnumSet;
import com.codex.blacklight.network.*;
import com.codex.blacklight.power.*;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.state.BlacklightState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;
import com.codex.blacklight.forge.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayList;
import java.util.List;

/** Category / skill / demonstration. Selecting and learning are separate actions. */
public final class UpgradeScreen extends Screen {
    private static final int BG=0xFF101114, PANEL=0xFF1A1C20, RED=0xFFE94B42, TEXT=0xFFE9E5DF, DIM=0xFFABA9A7;
    private static final int TOP=48,ROW=31;
    private enum Category { BASIC, MOVEMENT, FORMS, COMBAT, UTILITY, BIOLOGY, ORGANS, EVOLUTION, ATTRIBUTES, SETTINGS;
        Component label(){return Component.translatable("screen.blacklight.section."+name().toLowerCase(java.util.Locale.ROOT));}}
    private record Entry(String id,int cost,String required,boolean free) {}
    private static final List<PowerForm> WEAPONS = List.of(PowerForm.CLAWS, PowerForm.HAMMERFISTS,
            PowerForm.BLADE, PowerForm.WHIPFIST, PowerForm.MUSCLE_MASS, PowerForm.BACKSPINES, PowerForm.TENDRILS);
    private record Row(Entry entry, PowerForm group) {
        boolean header() { return group != null; }
    }
    private final EnumSet<PowerForm> expandedWeapons = EnumSet.noneOf(PowerForm.class);
    private final java.util.EnumMap<PowerForm,Integer> weaponCounts = new java.util.EnumMap<>(PowerForm.class);
    private final List<Row> rows = new ArrayList<>();
    private boolean headerSelected;
    private Category category=Category.BASIC;
    private final List<Entry> entries=new ArrayList<>();
    private final java.util.Map<String,List<String>> tiers=new java.util.HashMap<>();
    private String selected="mode";
    private int rail,listX,listWidth,detailX,detailWidth,bottom,listScroll,detailScroll,detailHeight;
    private Button purchase;
    private final LessonPlayer demo = new LessonPlayer();
    private LessonCatalog guide;
    private int videoTop = Integer.MIN_VALUE;

    private final MenuMotion navMotion = new MenuMotion();
    private final MenuMotion detailMotion = new MenuMotion();
    private Entry requested;
    private long requestedRank, requestedTime;
    private String confirmed;

    private int tabStep() {
        return Math.max(12, Math.min(27, (height - TOP - 5) / Category.values().length));
    }

    private long progressOf(Entry entry) {
        var evolution = EvolutionAttribute.byId(entry.id);
        if (evolution != null) return evolutionRank(evolution);
        var organ = com.codex.blacklight.infection.TissueCore.byId(entry.id);
        if (organ != null) return research().rank(organ);
        if (entry.id.equals(RicochetRules.ID)) return ProjectileDefenseSystem.level(minecraft.player);
        return owns(entry) ? 1 : 0;
    }

    private void requestUpgrade(Entry entry, String wireId) {
        requested = entry;
        requestedRank = progressOf(entry);
        requestedTime = System.nanoTime();
        PacketDistributor.sendToServer(new UpgradePurchasePayload(wireId));
    }

    // Only a synchronized change in the purchased skill can trigger the gold feedback.
    private void updateSelection() {
        boolean learned = false;
        if (requested != null) {
            if (minecraft.player == null || !requested.id.equals(selected)
                    || System.nanoTime() - requestedTime > 5_000_000_000L) requested = null;
            else if (progressOf(requested) > requestedRank) {
                learned = true;
                requested = null;
            }
        }
        if (category != Category.ATTRIBUTES) advanceTiers();
        navMotion.frame(category);
        detailMotion.frame(selected);
        if (learned) {
            confirmed = selected;
            detailMotion.acknowledge();
        }
        if (!selected.equals(confirmed) || detailMotion.flash() == 0) confirmed = null;
    }

    private static String navigationArt(Category category) {
        return switch (category) {
            case BASIC -> "mode";
            case MOVEMENT -> "sprint_1";
            case FORMS -> "blade";
            case COMBAT -> "groundspike_graveyard";
            case UTILITY -> "shield";
            case BIOLOGY -> "vitality";
            case ORGANS -> "organ_jaw";
            case EVOLUTION -> "infinite_quill_swarm";
            case ATTRIBUTES -> "infinite_strength";
            case SETTINGS -> "outbreak_tuning";
        };
    }

    private void drawNavigation(GuiGraphics g, int mx, int my) {
        int step = tabStep(), y = TOP;
        int marker = TOP + Math.round(navMotion.track(category.ordinal()) * step);
        int size = Math.min(20, step - 1);
        for (var c : Category.values()) {
            boolean active = c == category;
            boolean hover = mx >= 4 && mx < rail && my >= y && my < y + step;
            if (active || hover) {
                MenuSkin.plate(g,4,y,rail-7,step-1,active?MenuSkin.SELECTED:MenuSkin.INACTIVE);
                if (active) MenuSkin.glint(g,5,y+step-2,rail-9,navMotion,MenuSkin.SCARLET);
            }
            int mid = y + (step-1)/2;
            SkillArt.draw(g, navigationArt(c), 16-size/2, mid-size/2, size, active||hover);
            String caption=c.label().getString();
            if (font.width(caption)>rail-34) caption=caption.replace(" / ","/");
            MenuSkin.label(g,font,caption,27,mid-4,rail-31,
                    active?TEXT:hover?BlacklightUi.GOLD:DIM);
            y += step;
        }
        g.fill(3,marker,5,marker+step-1,MenuSkin.SCARLET);
        g.fill(5,marker+step/2-2,7,marker+step/2+1,0xFFFFBD96);
    }

    private void drawHeading(GuiGraphics g) {
        String balanceText = Component.translatable("screen.blacklight.ep_balance",balance()).getString();
        int epWidth = font.width(balanceText) + 32;
        boolean inline = font.width(title) + epWidth + 230 <= width;
        BlacklightUi.title(g,font,Component.literal(BlacklightUi.fit(font,title.getString(),width-222)),10,14);
        if (!inline) {
            balanceText = Component.translatable("screen.blacklight.state_cost", balance()).getString();
            epWidth = Math.min(listWidth, font.width(balanceText)+32);
        }
        int x = inline ? width - 184 - epWidth : listX;
        int y = inline ? 8 : height - 25;
        MenuSkin.plate(g,x,y,epWidth,20,MenuSkin.GOLD);
        MenuSkin.icon(g,14,x+4,y+2,16,true);
        MenuSkin.label(g,font,balanceText,x+23,y+6,epWidth-26,BlacklightUi.GOLD);
        if (confirmed != null) {
            int c = MenuSkin.tint(MenuSkin.AMBER,detailMotion.flash());
            MenuSkin.corners(g,x,y,x+epWidth,y+20,c);
        }
        MenuSkin.glint(g,0,35,width,navMotion,0xFFFFB28C);
    }

    private String demoFamily() {
        if (selected.isEmpty() || category == Category.SETTINGS || category == Category.ATTRIBUTES
                || category == Category.ORGANS || category == Category.EVOLUTION) return "";
        return SkillTutorial.forSkill(selected).family();
    }

    public UpgradeScreen(){super(Component.translatable("screen.blacklight.upgrades"));}
    @Override protected void init(){
        rail=com.codex.blacklight.util.MathCompat.clamp(width/6,72,116);listX=rail+7;
        listWidth=com.codex.blacklight.util.MathCompat.clamp((width-rail)/3,85,170);detailX=listX+listWidth+10;
        detailWidth=width-detailX-12;bottom=height-31;
        clearWidgets();
        guide = new LessonCatalog();
        addRenderableWidget(new TutorialButton(width-176,8,58,20,Component.translatable("guide.blacklight.open"),
                b -> minecraft.setScreen(FieldManualScreen.training(this, demoFamily()))));
        addRenderableWidget(new TutorialButton(width-114,8,78,20,Component.translatable("tutorial.blacklight.configure"),b->minecraft.setScreen(new KeyBindsScreen(this,minecraft.options))));
        addRenderableWidget(new TutorialButton(width-31,8,22,20,Component.literal("×"),b->onClose()));
        purchase=addRenderableWidget(new TutorialButton(detailX,height-25,Math.max(60,detailWidth),20,Component.empty(),b->activate()));
        rebuild();
        if (!demoFamily().isEmpty()) demo.select(demoFamily());
    }
    private void rebuild(){
        requested=null;
        confirmed=null;
        entries.clear();
        switch(category){
            case BASIC -> {for(String id:List.of("mode","grab","target_lock","disguise","biomass"))entries.add(new Entry(id,0,null,true));}
            case MOVEMENT -> {for(var u:MovementUpgrade.values())entries.add(new Entry(u.id(),u.epCost(),u.prerequisiteId(),false));}
            case FORMS -> {
                for (var form : WEAPONS) {
                    entries.add(new Entry(form.id(), form.epCost(), null, form == PowerForm.CLAWS));
                    if (form == PowerForm.CLAWS) {
                        entries.add(new Entry("groundspike", 0, null, true));
                        for (var upgrade : ClawUpgrade.values())
                            entries.add(new Entry(upgrade.id(), upgrade.epCost(), null, false));
                    }
                    for (var skill : CombatSkill.values())
                        if (skill.powerRequires() == form) entries.add(combatEntry(skill));
                }
            }
            case COMBAT -> {
                for (var skill : CombatSkill.values())
                    if (skill.powerRequires() == null && !skill.adaptivePassive()) entries.add(combatEntry(skill));
            }
            case UTILITY -> {
                if(state()!=null && state().hasUnlocked(PowerForm.GAZE_VACUOLE))
                    entries.add(new Entry(PowerForm.GAZE_VACUOLE.id(),0,null,true));
                entries.add(new Entry(RicochetRules.ID,0,null,false));for(var u:List.of(PowerForm.SHIELD,PowerForm.ARMOR,PowerForm.THERMAL_VISION,PowerForm.INFECTED_VISION,PowerForm.BIOMASS,PowerForm.SOVEREIGN_WINGS))entries.add(new Entry(u.id(),u.epCost(),null,false));for(var u:CombatSkill.values())if(u.shieldBorer()||u==CombatSkill.HELLER_SHIELD_PARRY)entries.add(new Entry(u.id(),u.epCost(),u.requires()==null?PowerForm.SHIELD.id():u.requires().id(),false));}
            case BIOLOGY -> {for(var u:CombatSkill.values())if(u.adaptivePassive())entries.add(new Entry(u.id(),u.epCost(),u.requires()==null?null:u.requires().id(),false));for(var u:GrowthUpgrade.values())entries.add(new Entry(u.id,u.cost,u.requires()==null?null:u.requires().id,false));}
            case ORGANS -> {for(var core:com.codex.blacklight.infection.TissueCore.values())if(core.legacy())entries.add(new Entry(core.id,0,null,false));}
            case EVOLUTION -> {for(var a:EvolutionAttribute.values())entries.add(new Entry(a.id,0,null,false));}
            case SETTINGS -> {for(String id:List.of("outbreak_tuning","sky_effects","bulletdive_blocks","shield_borer_blocks","prototype_item_pickup","prototype_block_pickup","infection_zones","health_hud","wing_speed","wing_appearance","outfit","cinematic_combat","cinematic_strength","camera_preset","camera_shake","camera_fov","camera_execution","camera_depth","motion_blur","extra_effects","dynamic_audio"))entries.add(new Entry(id,0,null,true));}
            default -> {}
        }
        tierEntries.clear();for(var e:entries)tierEntries.put(e.id,e);
        if(category!=Category.SETTINGS&&category!=Category.EVOLUTION&&category!=Category.ORGANS&&!entries.isEmpty())collapseTiers();else tiers.clear();
        rebuildRows();
        if (entries.stream().noneMatch(e -> e.id.equals(selected))) {
            headerSelected = category == Category.FORMS;
            select(entries.isEmpty() ? "" : entries.get(0).id);
        }
        listScroll=com.codex.blacklight.util.MathCompat.clamp(listScroll,0,maxListScroll());purchase.visible=category!=Category.ATTRIBUTES;refreshButton();
    }
    private static Entry combatEntry(CombatSkill skill) {
        String required = skill.requires() != null ? skill.requires().id()
                : skill.movementRequires() != null ? skill.movementRequires().id()
                : skill.powerRequires() != null ? skill.powerRequires().id() : null;
        return new Entry(skill.id(), skill.epCost(), required, false);
    }
    private void rebuildRows() {
        rows.clear();
        weaponCounts.clear();
        PowerForm group = null;
        for (var entry : entries) {
            if (category == Category.FORMS) {
                PowerForm form = PowerForm.byId(entry.id);
                if (WEAPONS.contains(form)) {
                    group = form;
                    rows.add(new Row(entry, group));
                }
                weaponCounts.merge(group,1,Integer::sum);
                if (!expandedWeapons.contains(group)) continue;
            }
            rows.add(new Row(entry, null));
        }
    }
    private void toggleWeapon(PowerForm form) {
        if (!expandedWeapons.remove(form)) expandedWeapons.add(form);
        headerSelected = true;
        select(form.id());
        rebuildRows();
        listScroll = Math.min(listScroll, maxListScroll());
    }
    private void selectRow(Row row) {
        headerSelected = row.header();
        select(row.entry.id);
    }
    /** Tiers 1/2/3 of one ability share a row; the row always offers the next tier still to learn. */
    private void collapseTiers(){
        tiers.clear();
        var byId=new java.util.LinkedHashMap<String,Entry>();for(var e:entries)byId.put(e.id,e);
        var chains=new java.util.LinkedHashMap<String,List<Entry>>();
        for(var e:entries){
            var root=e;int guard=0;
            while(root.required!=null&&byId.containsKey(root.required)&&tierBase(root.id).equals(tierBase(root.required))&&guard++<16)root=byId.get(root.required);
            chains.computeIfAbsent(root.id,k->new ArrayList<>()).add(e);
        }
        entries.clear();
        for(var chain:chains.values()){
            var ids=chain.stream().map(Entry::id).toList();
            if(ids.size()>1)for(String id:ids)tiers.put(id,ids);
            entries.add(currentTier(chain.get(0)));
        }
        if(tiers.containsKey(selected))selected=currentTier(entries.stream().filter(e->tiers.get(e.id)==tiers.get(selected)).findFirst().orElse(entries.get(0))).id;
    }
    static String tierBase(String id){return id.replaceAll("_(\\d+|i{1,3}|iv|plus)$","");}
    private Entry currentTier(Entry any){
        var ids=tiers.get(any.id);if(ids==null)return any;
        for(String id:ids){var e=tierEntry(id);if(e!=null&&!owns(e))return e;}
        var last=tierEntry(ids.get(ids.size()-1));return last==null?any:last;
    }
    private final java.util.Map<String,Entry> tierEntries=new java.util.HashMap<>();
    private Entry tierEntry(String id){return tierEntries.get(id);}
    /** After a purchase syncs, move the row (and the selection) on to the next tier. */
    private void advanceTiers(){
        boolean changed = false;
        for(int i=0;i<entries.size();i++){
            var e=entries.get(i);if(!tiers.containsKey(e.id))continue;
            var next=currentTier(e);
            if(next!=e){changed=true;entries.set(i,next);if(selected.equals(e.id))selected=next.id;}
        }
        if (changed) rebuildRows();
    }
    private Component tierLabel(Entry e){
        var ids=tiers.get(e.id);if(ids==null)return label(e.id);
        int learned=0;for(String id:ids){var t=tierEntry(id);if(t!=null&&owns(t))learned++;}
        return Component.empty().append(label(e.id)).append(Component.literal(" ["+learned+"/"+ids.size()+"]"));
    }
    private void select(String id){
        selected=id;detailScroll=0;videoTop=Integer.MIN_VALUE;
        if (!demoFamily().isEmpty()) demo.select(demoFamily()); else demo.close();
    }
    private Entry entry(){return entries.stream().filter(e->e.id.equals(selected)).findFirst().orElse(null);}
    private Component label(String id){return Component.translatable((category==Category.SETTINGS?"setting.blacklight.":"upgrade.blacklight.")+id);}
    private static BlacklightState state(){var p=Minecraft.getInstance().player;return p==null?null:com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);}
    private com.codex.blacklight.state.OrganResearch research(){return minecraft.player==null?com.codex.blacklight.state.OrganResearch.EMPTY:com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.ORGAN_RESEARCH);}
    private boolean owns(Entry e){if(EvolutionAttribute.byId(e.id)!=null)return false;var core=com.codex.blacklight.infection.TissueCore.byId(e.id);return core!=null?research().rank(core)>=3:e.free||owned(state(),e.id);}
    private boolean prerequisite(Entry e){
        if(EvolutionAttribute.byId(e.id)!=null)return minecraft.player!=null&&EvolutionProgression.infiniteUnlocked(minecraft.player);
        var skill=CombatSkill.byId(e.id);if(skill!=null&&skill.adaptivePassive()&&(minecraft.player==null||!EvolutionProgression.canLearn(minecraft.player,skill)))return false;
        var core=com.codex.blacklight.infection.TissueCore.byId(e.id);if(core!=null)return research().canBuy(core);
        return e.id.equals(RicochetRules.ID)?minecraft.player!=null&&ProjectileDefenseSystem.unlocked(minecraft.player):e.required==null||owned(state(),e.required);
    }
    private int cost(Entry e){var a=EvolutionAttribute.byId(e.id);if(a!=null)return PlayerEvolutionConfig.COST.get();var core=com.codex.blacklight.infection.TissueCore.byId(e.id);if(core!=null)return com.codex.blacklight.infection.TissueCore.cost(research().rank(core)+1);return e.id.equals(RicochetRules.ID)&&minecraft.player!=null?RicochetRules.cost(ProjectileDefenseSystem.level(minecraft.player)):e.cost;}
    private long evolutionRank(EvolutionAttribute a){return minecraft.player==null?0:InfiniteEvolutionSystem.rank(minecraft.player,a);}
    private int balance(){var s=state();return s==null?0:s.getEvolutionPoints();}
    private void activate(){
        var e=entry();if(e==null||minecraft.player==null)return;
        if(category==Category.SETTINGS){
            if(e.id.equals("wing_appearance")){
                PacketDistributor.sendToServer(new SkillSettingsPayload(SkillSettingsPayload.Setting.PRECISION_WINGS,!settingEnabled(e.id)));return;
            }
            if(e.id.equals("outfit")){minecraft.setScreen(new JacketScreen(this));return;}
            if(e.id.equals("outbreak_tuning")){minecraft.setScreen(new PresentationSettingsScreen(this,PresentationSettingsScreen.Mode.OUTBREAK_TUNING));return;}
            if(e.id.equals("sky_effects")){var option=com.codex.blacklight.config.PassiveHudConfig.SKY_EFFECTS;option.set(!option.get());com.codex.blacklight.config.PassiveHudConfig.SPEC.save();refreshButton();return;}
            if(e.id.equals("health_hud")||e.id.equals("wing_speed")){minecraft.setScreen(new PresentationSettingsScreen(this,e.id.equals("health_hud")));return;}
            if(PresentationSettings.cycleCamera(e.id)){refreshButton();return;}
            if(PresentationSettings.local(e.id)){PresentationSettings.cycle(e.id);refreshButton();return;}
            if(e.id.equals("cinematic_combat")){var option=com.codex.blacklight.config.PassiveHudConfig.CINEMATIC_COMBAT;option.set(!option.get());com.codex.blacklight.config.PassiveHudConfig.SPEC.save();refreshButton();return;}
            if(e.id.equals("cinematic_strength")){com.codex.blacklight.config.PassiveHudConfig.cycleCinematicStrength();refreshButton();return;}
            if(e.id.equals("infection_zones")){var option=com.codex.blacklight.config.PassiveHudConfig.SHOW_ZONE;option.set(!option.get());com.codex.blacklight.config.PassiveHudConfig.SPEC.save();refreshButton();return;}
            var setting=switch(e.id){
                case "shield_borer_blocks" -> SkillSettingsPayload.Setting.SHIELD_BORER_BLOCKS;
                case "prototype_item_pickup" -> SkillSettingsPayload.Setting.PROTOTYPE_ITEM_PICKUP;
                case "prototype_block_pickup" -> SkillSettingsPayload.Setting.PROTOTYPE_BLOCK_PICKUP;
                default -> SkillSettingsPayload.Setting.BULLETDIVE_BLOCKS;
            };
            PacketDistributor.sendToServer(new SkillSettingsPayload(setting,!settingEnabled(e.id)));return;
        }
        if(category==Category.EVOLUTION&&EvolutionAttribute.byId(e.id)!=null&&(hasShiftDown()||hasControlDown())){
            if(prerequisite(e)&&balance()>=cost(e))requestUpgrade(e,e.id+(hasControlDown()?"*max":"*10"));return;
        }
        if(!owns(e)&&prerequisite(e)&&balance()>=cost(e))requestUpgrade(e,e.id);
    }
    private boolean settingEnabled(String id){
        if(id.equals("outfit"))return com.codex.blacklight.client.tuning.MercerAppearance.choice()!=0;
        if(id.equals("camera_preset"))return PresentationSettings.preset().intensity>0;
        if(id.equals("camera_execution"))return com.codex.blacklight.config.PassiveHudConfig.CAMERA_EXECUTION.get();
        if(id.equals("camera_depth"))return com.codex.blacklight.config.PassiveHudConfig.CAMERA_DEPTH.get();
        if(PresentationSettings.local(id))return PresentationSettings.percent(id)>0;
        if(id.equals("wing_appearance"))return minecraft.player!=null&&com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.SKILL_SETTINGS).precisionWings();
        if(id.equals("outbreak_tuning")||id.equals("health_hud")||id.equals("wing_speed"))return true;
        if(id.equals("sky_effects"))return com.codex.blacklight.config.PassiveHudConfig.SKY_EFFECTS.get();
        if(id.equals("infection_zones"))return com.codex.blacklight.config.PassiveHudConfig.SHOW_ZONE.get();
        if(id.equals("cinematic_combat"))return com.codex.blacklight.config.PassiveHudConfig.CINEMATIC_COMBAT.get();
        if(id.equals("cinematic_strength"))return true;
        if(minecraft.player==null)return false;
        var settings=com.codex.blacklight.registry.ModAttachments.getData(minecraft.player,ModAttachments.SKILL_SETTINGS);
        return switch(id){
            case "shield_borer_blocks" -> settings.shieldBorerBlockBreaking();
            case "prototype_item_pickup" -> settings.prototypeItemPickup();
            case "prototype_block_pickup" -> settings.prototypeBlockPickup();
            default -> settings.bulletdiveBlockBreaking();
        };
    }
    private void refreshButton(){
        var e=entry();if(e==null)return;
        if(EvolutionAttribute.byId(e.id)!=null&&!prerequisite(e)){
            purchase.active=false;purchase.setMessage(Component.translatable("screen.blacklight.evolution_locked"));return;
        }
        var skill=CombatSkill.byId(e.id);
        if(skill!=null&&skill.adaptivePassive()&&owns(e)&&minecraft.player!=null&&!EvolutionProgression.mayActivate(minecraft.player,skill)){
            purchase.active=false;purchase.setMessage(Component.translatable("screen.blacklight.passive_suspended"));return;
        }
        var core=com.codex.blacklight.infection.TissueCore.byId(e.id);
        if(core!=null){
            var progress=research();purchase.active=minecraft.player!=null&&progress.canBuy(core)&&balance()>=cost(e);
            purchase.setMessage(Component.translatable(progress.rank(core)>=3?"screen.blacklight.organ_max":!progress.canBuy(core)?"screen.blacklight.organ_need_specimen":"screen.blacklight.state_cost",progress.canBuy(core)?cost(e):progress.rank(core)+1));return;
        }
        if(category==Category.SETTINGS){
            boolean on=settingEnabled(e.id);
            if(e.id.equals("camera_preset")){purchase.setMessage(PresentationSettings.presetLabel());purchase.active=true;return;}
            if(e.id.equals("outfit")){purchase.setMessage(com.codex.blacklight.client.tuning.MercerAppearance.label());purchase.active=minecraft.player!=null;return;}
            if(e.id.equals("wing_appearance")){
                purchase.setMessage(Component.translatable(on?"setting.blacklight.wing_appearance.precision":"setting.blacklight.wing_appearance.classic"));purchase.active=minecraft.player!=null;return;
            }
            if(PresentationSettings.local(e.id)){
                purchase.setMessage(Component.translatable("setting.blacklight.cinematic_strength.value",PresentationSettings.percent(e.id)));
                purchase.active=true;
                return;
            }
            if(e.id.equals("cinematic_strength")){
                purchase.setMessage(Component.translatable("setting.blacklight.cinematic_strength.value",Math.round(com.codex.blacklight.config.PassiveHudConfig.CINEMATIC_STRENGTH.get()*100)));purchase.active=true;return;
            }
            purchase.setMessage(Component.translatable(e.id.equals("outbreak_tuning")||e.id.equals("health_hud")||e.id.equals("wing_speed")?"screen.blacklight.configure_setting":on?"screen.blacklight.setting_on":"screen.blacklight.setting_off"));purchase.active=minecraft.player!=null;return;
        }
        purchase.active=minecraft.player!=null&&!owns(e)&&prerequisite(e)&&balance()>=cost(e);
        purchase.setMessage(Component.translatable(owns(e)?"screen.blacklight.state_owned":!prerequisite(e)?"screen.blacklight.requires_short":"screen.blacklight.state_cost",cost(e)));
    }
    @Override public void renderBackground(GuiGraphics g){}
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        updateSelection();
        String hoverLabel = null;
        BlacklightUi.backdrop(g,width,height);
        g.fillGradient(0,38,rail,height,0xFF1B171F,0xFF111116);
        g.fill(rail,38,rail+1,height,0xFF39303A);
        videoTop = Integer.MIN_VALUE;
        drawHeading(g);
        drawNavigation(g,mx,my);
        if(category==Category.ATTRIBUTES)renderAttributes(g);
        else {
            g.enableScissor(listX,TOP,listX+listWidth,bottom);int y=TOP-listScroll;
            for (var row : rows) {
                if (y>=bottom) break;
                if (y+ROW<=TOP) {y+=ROW;continue;}
                var e = row.entry;
                boolean chosen = e.id.equals(selected) && (category != Category.FORMS || row.header() == headerSelected);
                boolean hover = mx >= listX && mx < listX+listWidth && my >= Math.max(TOP,y) && my < Math.min(bottom,y+ROW-2);
                int left = listX + (category == Category.FORMS && !row.header() ? 8 : 0);
                int rowWidth = listX+listWidth-left;
                MenuSkin.plate(g,left,y,rowWidth,ROW-2,chosen ? MenuSkin.SELECTED : MenuSkin.INACTIVE);
                if (hover && !chosen) g.fill(left,y,left+rowWidth,y+ROW-2,0x267D5D6B);
                if (chosen) {
                    g.fill(left,y,left+2,y+ROW-2,BlacklightUi.RED);
                    int span = Math.round((rowWidth-2)*detailMotion.focus());
                    g.fill(left+2,y,left+2+span,y+1,0xFF95545C);
                    MenuSkin.glint(g,left+2,y,rowWidth-2,detailMotion,0xFFFFB496);
                    if (confirmed != null) {
                        float flash = detailMotion.flash();
                        int fill = Math.round((rowWidth-2)*detailMotion.focus());
                        g.fill(left+2,y+1,left+2+fill,y+ROW-3,MenuSkin.tint(MenuSkin.AMBER,.22F*flash));
                        MenuSkin.corners(g,left,y,left+rowWidth,y+ROW-2,MenuSkin.tint(MenuSkin.AMBER,flash));
                    }
                }
                if (row.header()) {
                    BlacklightUi.emblem(g,row.group,left+3,y+2,25);
                    if (hover && font.width(label(e.id)) > listWidth-44) hoverLabel=label(e.id).getString();
                    g.drawString(font,BlacklightUi.fit(font,label(e.id).getString(),listWidth-44),left+30,y+5,TEXT,false);
                    var count=Component.translatable("screen.blacklight.weapon_entries",weaponCounts.get(row.group));
                    g.drawString(font,BlacklightUi.fit(font,count.getString(),listWidth-44),left+30,y+17,BlacklightUi.MUTED,false);
                    int x = listX + listWidth - 12, mid = y + 14;
                    g.fill(x-2,mid,x+5,mid+1,BlacklightUi.RED);
                    if (!expandedWeapons.contains(row.group)) g.fill(x+1,mid-3,x+2,mid+4,BlacklightUi.RED);
                    y += ROW;
                    continue;
                }
                var name = category == Category.FORMS && WEAPONS.contains(PowerForm.byId(e.id))
                        ? Component.translatable("screen.blacklight.weapon_ability") : tierLabel(e);
                boolean setting = category == Category.SETTINGS;
                boolean known = !setting && owns(e);
                boolean locked = !setting && !known && !prerequisite(e);
                boolean poor = !setting && !known && !locked && balance() < cost(e);
                // The skill illustration survives changes in cost, rank, prerequisite and GUI scale.
                int base = rowWidth >= 110 ? 24 : rowWidth >= 90 ? 22 : 20;
                int size = base + (chosen ? Math.round(2 * detailMotion.focus()) : 0);
                int indent = base + 8;
                int iconX = left + 4 + (base - size) / 2;
                int iconY = y + (ROW - 2 - size) / 2;
                SkillArt.draw(g, e.id, iconX, iconY, size, chosen || hover || !locked);
                if (known || locked || poor) {
                    int mark = known ? MenuSkin.KNOWN : locked ? MenuSkin.LOCK : 14;
                    SkillArt.badge(g, mark, left + indent - 10, y + ROW - 12);
            }
                if (hover && font.width(name) * .8F > rowWidth-indent-5) hoverLabel=name.getString();
                MenuSkin.label(g,font,name.getString(),left+indent,y+5,rowWidth-indent-5,locked?0xFFBBB4B7:TEXT);
                var organ=com.codex.blacklight.infection.TissueCore.byId(e.id);
                var evolution=EvolutionAttribute.byId(e.id);
                var status=category==Category.SETTINGS&&PresentationSettings.local(e.id)?Component.literal(PresentationSettings.percent(e.id)+"%"):
                        category==Category.SETTINGS&&e.id.equals("outbreak_tuning")?com.codex.blacklight.client.ClientOutbreakTuning.summaryText():
                        category==Category.SETTINGS&&e.id.equals("camera_preset")?PresentationSettings.presetLabel():
                        category==Category.SETTINGS&&e.id.equals("outfit")?com.codex.blacklight.client.tuning.MercerAppearance.label():
                        category==Category.SETTINGS&&e.id.equals("wing_appearance")?Component.translatable(settingEnabled(e.id)?"setting.blacklight.wing_appearance.row_precision":"setting.blacklight.wing_appearance.row_classic"):
                        evolution!=null?Component.translatable("screen.blacklight.infinite_rank",evolutionRank(evolution)):organ!=null?Component.translatable("screen.blacklight.organ_row",research().rank(organ),research().sample(organ)):
                        Component.translatable(category==Category.SETTINGS?(settingEnabled(e.id)?"screen.blacklight.setting_on":"screen.blacklight.setting_off"):known?"tutorial.blacklight.learned":locked?"tutorial.blacklight.locked":"tutorial.blacklight.available");
                if (poor && organ==null && evolution==null)
                    status=Component.translatable("screen.blacklight.state_cost",cost(e));
                MenuSkin.label(g,font,status.getString(),left+indent,y+17,rowWidth-indent-5,
                        poor?MenuSkin.SCARLET:known?0xFFB7D6C5:locked?DIM:BlacklightUi.GOLD);
                y+=ROW;
            }
            g.disableScissor();bar(g,listX+listWidth-2,TOP,bottom,listScroll,rows.size()*ROW);
            renderDetail(g,mx,my);refreshButton();
        }
        super.render(g,mx,my,partial);
        if (hoverLabel != null)
            g.renderTooltip(font, font.split(Component.literal(hoverLabel), Math.min(210,width-38)), mx, my);
        if (purchase.visible && confirmed != null) {
            MenuSkin.corners(g,detailX-1,height-26,detailX+purchase.getWidth()+1,height-4,
                    MenuSkin.tint(MenuSkin.AMBER,detailMotion.flash()));
        }
    }
    private void renderDetail(GuiGraphics g,int mx,int my){
        var e=entry();if(e==null)return;
        BlacklightUi.panel(g,detailX-6,TOP-4,width-7,bottom);
        MenuSkin.ribbon(g,detailX-5,TOP-3,detailWidth+8,21,.6F);
        MenuSkin.glint(g,detailX-5,TOP-4,detailWidth+8,detailMotion,MenuSkin.AMBER);
        g.enableScissor(detailX,TOP,width-10,bottom);
        int titleY = TOP-detailScroll;
        SkillArt.draw(g, e.id, detailX, titleY, 18, true);
        var titleLines = font.split(tierLabel(e), Math.max(45, detailWidth-28));
        int y = titleY + (titleLines.size() == 1 ? 4 : 0);
        for (var line : titleLines) {
            g.drawString(font, line, detailX+22, y, TEXT, false);
            y+=11;
        }
        y = Math.max(titleY+22, y+5);
        if(category==Category.EVOLUTION&&minecraft.player!=null){
            if(EvolutionProgression.infiniteUnlocked(minecraft.player)){y=paragraph(g,Component.translatable("screen.blacklight.evolution_unlocked"),y,0xFFB1BEAE)+8;y=paragraph(g,Component.translatable("screen.blacklight.evolution_bulk"),y,0xFFE6C68A)+8;}
            else{
                var missing=EvolutionProgression.missing(minecraft.player);int total=BaseEvolutionCatalog.REQUIREMENTS.size();
                y=paragraph(g,Component.translatable("screen.blacklight.evolution_curriculum",total-missing.size(),total),y,RED)+5;
                y=paragraph(g,Component.translatable("screen.blacklight.evolution_curriculum_desc"),y,DIM)+6;
                for(var requirement:missing.stream().limit(10).toList())y=paragraph(g,Component.translatable("screen.blacklight.evolution_missing",Component.translatable("upgrade.blacklight."+requirement.id())),y,TEXT)+2;
                if(missing.size()>10)y=paragraph(g,Component.translatable("screen.blacklight.evolution_more",missing.size()-10),y,DIM)+4;
                y+=8;
            }
        }
        var passive=CombatSkill.byId(e.id);
        if(passive!=null&&passive.adaptivePassive()&&minecraft.player!=null){
            if(EvolutionProgression.canLearn(minecraft.player,passive))y=paragraph(g,Component.translatable("screen.blacklight.passive_qualified"),y,0xFFB1BEAE)+8;
            else{
                int required=EvolutionProgression.required(passive);
                y=paragraph(g,Component.translatable("screen.blacklight.passive_requirement",required),y,RED)+5;
                for(var a:EvolutionProgression.CORE_ATTRIBUTES)y=paragraph(g,Component.translatable("screen.blacklight.passive_rank",Component.translatable("upgrade.blacklight."+a.id),InfiniteEvolutionSystem.rank(minecraft.player,a),required),y,DIM)+2;
                y+=8;
            }
        }
        if(category!=Category.SETTINGS&&category!=Category.ORGANS&&category!=Category.EVOLUTION&&!e.id.equals(RicochetRules.ID)){
            var tutorial=SkillTutorial.forSkill(e.id);int previewHeight=previewHeight();
            g.fill(detailX,y,detailX+detailWidth,y+previewHeight,0xFF121318);
            videoTop = y;
            if (!demo.draw(g, detailX + (detailWidth-previewHeight*16/9)/2, y, previewHeight*16/9, previewHeight))
                g.drawCenteredString(font,Component.translatable(demo.failed()?"tutorial.blacklight.preview_missing":"tutorial.blacklight.loading"),detailX+detailWidth/2,y+previewHeight/2,DIM);
            if (demo.duration() > 0) {
                int progress=MenuMotion.notches(demo.position(),demo.duration(),detailWidth);
                g.fill(detailX,y+previewHeight-2,detailX+detailWidth,y+previewHeight,0xAA0E0F14);
                g.fill(detailX,y+previewHeight-2,detailX+progress,y+previewHeight,MenuSkin.SCARLET);
            }
            MenuSkin.corners(g,detailX,y,detailX+detailWidth,y+previewHeight,0xFFA46D6E);
            y += previewHeight;
            var lesson = guide.lessons.get(tutorial.family());
            if (lesson != null) {
                g.fill(detailX,y,detailX+detailWidth,y+15,0xFF40272D);
                String cue = lesson.current(demo.position()).line();
                g.drawCenteredString(font,BlacklightUi.fit(font,cue,detailWidth-6),detailX+detailWidth/2,y+3,BlacklightUi.GOLD);
                y += 15;
            }
            y=paragraph(g,Component.translatable(demo.paused()?"tutorial.blacklight.paused":"guide.blacklight.expand"),y+4,DIM)+8;
            y=paragraph(g,Component.translatable("tutorial.blacklight.controls"),y,RED)+4;
            y=paragraph(g,tutorial.controls(),y,TEXT)+6;y=paragraph(g,tutorial.steps(),y,DIM)+10;
            for(var key:tutorial.keyLabels())y=paragraph(g,key,y,0xFFD6C5AE)+3;y+=5;
        }
        y=paragraph(g,Component.translatable("tutorial.blacklight.effect"),y,RED)+4;
        y=paragraph(g,Component.translatable((category==Category.SETTINGS?"setting.blacklight.":"upgrade.blacklight.")+e.id+".desc"),y,DIM)+8;
        var evolution=EvolutionAttribute.byId(e.id);
        if(evolution!=null){
            long rank=evolutionRank(evolution);
            y=paragraph(g,Component.translatable("screen.blacklight.infinite_stats",rank,rank==Long.MAX_VALUE?rank:rank+1,cost(e)),y,TEXT)+8;
            y=paragraph(g,Component.translatable("screen.blacklight.infinite_effect",
                    Component.translatable("upgrade.blacklight."+e.id+".value",evolution.displayEffect(rank)),
                    Component.translatable("upgrade.blacklight."+e.id+".value",evolution.displayEffect(rank==Long.MAX_VALUE?rank:rank+1))),y,TEXT)+8;
        }
        var core=com.codex.blacklight.infection.TissueCore.byId(e.id);
        if(core!=null){
            var progress=research();y=paragraph(g,Component.translatable("screen.blacklight.organ_progress",progress.sample(core),progress.rank(core),cost(e)),y,TEXT)+8;
            y=paragraph(g,Component.translatable("screen.blacklight.organ_acquire"),y,DIM)+8;
        }
        if(e.id.equals(RicochetRules.ID)&&minecraft.player!=null){
            long level=ProjectileDefenseSystem.level(minecraft.player);
            y=paragraph(g,Component.translatable("screen.blacklight.ricochet_stats",level,
                    String.format(java.util.Locale.ROOT,"%.1f",RicochetRules.capacity(level,true)),
                    String.format(java.util.Locale.ROOT,"%.1f",RicochetRules.capacity(level,false)),
                    String.format(java.util.Locale.ROOT,"%.2f",RicochetRules.multiplier(level)),cost(e)),y,TEXT)+8;
        }
        if(e.required!=null)y=paragraph(g,Component.translatable("screen.blacklight.state_requires",Component.translatable("upgrade.blacklight."+e.required)),y,0xFFD6A089)+8;
        detailHeight=y-(TOP-detailScroll);g.disableScissor();detailScroll=com.codex.blacklight.util.MathCompat.clamp(detailScroll,0,maxDetailScroll());bar(g,width-10,TOP,bottom,detailScroll,detailHeight);
    }
    private int previewHeight(){return Math.min(detailWidth*9/16,Math.max(48,Math.min(120,(bottom-TOP)*46/100)));}
    private int paragraph(GuiGraphics g,Component text,int y,int color){
        for(var line:font.split(text,Math.max(50,detailWidth-6))){g.drawString(font,line,detailX,y,color,false);y+=11;}return y;
    }
    private void renderAttributes(GuiGraphics g){
        g.enableScissor(listX,TOP,width-12,bottom);int y=TOP-listScroll;
        int w=width-listX-14, labelWidth=Math.max(66,w*42/100), index=0;
        for(var a:PlayerAttributesView.entries()){
            var labels=font.split(a.label(),labelWidth-12);
            var values=font.split(a.value(),w-labelWidth-14);
            int rowHeight=10+11*Math.max(labels.size(),values.size());
            g.fill(listX,y,listX+w,y+rowHeight-1,index++%2==0?0xFF292930:0xFF202127);
            g.fill(listX+labelWidth-6,y+3,listX+labelWidth-5,y+rowHeight-4,0xFF70474F);
            if(index==1)MenuSkin.glint(g,listX,y,w,navMotion,MenuSkin.SCARLET);
            int lineY=y+5;
            for(var line:labels){g.drawString(font,line,listX+7,lineY,DIM,false);lineY+=11;}
            lineY=y+5;
            for(var line:values){g.drawString(font,line,listX+labelWidth,lineY,TEXT,false);lineY+=11;}
            y+=rowHeight;
        }
        detailHeight=y-(TOP-listScroll);g.disableScissor();bar(g,width-12,TOP,bottom,listScroll,detailHeight);
    }
    private void bar(GuiGraphics g,int x,int top,int end,int offset,int total){
        int view=end-top;if(view<=0||total<=view)return;int size=Math.max(12,view*view/total),y=top+(view-size)*offset/Math.max(1,total-view);
        g.fill(x,top,x+2,end,0xFF303034);g.fill(x,y,x+2,y+size,RED);
    }
    private int maxListScroll(){return Math.max(0,(category==Category.ATTRIBUTES?detailHeight:rows.size()*ROW)-(bottom-TOP));}
    private int maxDetailScroll(){return Math.max(0,detailHeight-(bottom-TOP));}
    @Override public boolean mouseClicked(double x,double y,int button){
        var binding=SkillBindings.find("key.blacklight.upgrades");
        if(binding!=null&&SkillBindings.mouse(binding,button)){onClose();return true;}
        if(button==0){
            int step=tabStep();
            if(x>=4&&x<rail&&y>=TOP&&y<TOP+step*Category.values().length){category=Category.values()[(int)(y-TOP)/step];listScroll=detailScroll=0;rebuild();return true;}
            if(x>=listX&&x<listX+listWidth&&y>=TOP&&y<bottom){int index=((int)y-TOP+listScroll)/ROW;if(index<rows.size()){var row=rows.get(index);if(row.header())toggleWeapon(row.group);else selectRow(row);return true;}}
            if(category!=Category.ATTRIBUTES&&category!=Category.SETTINGS&&category!=Category.ORGANS&&category!=Category.EVOLUTION&&x>=detailX&&x<detailX+detailWidth&&y>=TOP&&y<bottom){
                if(videoTop != Integer.MIN_VALUE && y >= videoTop && y < videoTop+previewHeight()+15) {demo.toggle();return true;}
                if(videoTop != Integer.MIN_VALUE && y >= videoTop+previewHeight()+15 && y < videoTop+previewHeight()+34) {
                    minecraft.setScreen(FieldManualScreen.training(this,demoFamily()));return true;
                }
            }
        }
        return super.mouseClicked(x,y,button);
    }
    @Override public boolean mouseScrolled(double x,double y,double vertical){
        if(y<TOP||y>bottom)return false;
        if(x>=detailX&&category!=Category.ATTRIBUTES)detailScroll=com.codex.blacklight.util.MathCompat.clamp(detailScroll-(int)(vertical*26),0,maxDetailScroll());
        else if(x>=listX)listScroll=com.codex.blacklight.util.MathCompat.clamp(listScroll-(int)(vertical*26),0,maxListScroll());else return false;return true;
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(SkillBindings.matches("key.blacklight.upgrades",key,scan)){onClose();return true;}
        if(key==GLFW.GLFW_KEY_PAGE_DOWN||key==GLFW.GLFW_KEY_PAGE_UP){detailScroll=com.codex.blacklight.util.MathCompat.clamp(detailScroll+(key==GLFW.GLFW_KEY_PAGE_DOWN?1:-1)*(bottom-TOP-15),0,maxDetailScroll());return true;}
        int index = -1;
        for (int i=0; i<rows.size(); i++) {
            var row=rows.get(i);
            if (row.entry.id.equals(selected) && (category!=Category.FORMS || row.header()==headerSelected)) { index=i; break; }
        }
        if (index>=0 && (key==GLFW.GLFW_KEY_DOWN || key==GLFW.GLFW_KEY_UP)) {
            int next = Math.max(0,Math.min(rows.size()-1,index+(key==GLFW.GLFW_KEY_DOWN?1:-1)));
            selectRow(rows.get(next));
            listScroll = Math.max(0,Math.min(listScroll,next*ROW));
            listScroll = Math.max(listScroll,(next+1)*ROW-(bottom-TOP));
            return true;
        }
        if (index>=0 && rows.get(index).header() && (key==GLFW.GLFW_KEY_LEFT || key==GLFW.GLFW_KEY_RIGHT
                || ((key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_SPACE) && getFocused()==null))) {
            var form=rows.get(index).group;
            if (key==GLFW.GLFW_KEY_LEFT && !expandedWeapons.contains(form)
                    || key==GLFW.GLFW_KEY_RIGHT && expandedWeapons.contains(form)) return true;
            toggleWeapon(form);
            return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    @Override public void removed(){demo.close();}
    @Override public boolean isPauseScreen(){return false;}
    private static boolean owned(BlacklightState state,String id){
        if(state==null)return false;
        var c=CombatSkill.byId(id);if(c!=null)return state.hasCombatSkill(c);
        var g=GrowthUpgrade.byId(id);if(g!=null){var p=Minecraft.getInstance().player;return p!=null&&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.GROWTH).owns(g);}
        var f=PowerForm.byId(id);if(f!=PowerForm.NONE)return state.hasUnlocked(f);
        var claw=ClawUpgrade.byId(id);if(claw!=null)return state.hasClawUpgrade(claw);
        var movement=MovementUpgrade.byId(id);return movement!=null&&state.hasMovementUpgrade(movement);
    }
}
