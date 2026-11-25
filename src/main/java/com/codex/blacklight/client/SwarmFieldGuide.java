package com.codex.blacklight.client;

import com.codex.blacklight.infection.EvolvedArchetype;
import com.codex.blacklight.network.MindWeb;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Guide entries describe the mod. Counts and selectable individuals come from the current observation. */
enum SwarmFieldGuide {
    HOSTS("hosts","common_infected","infected_host"),
    MOBILE("mobile","blacklight_hunter","blacklight_stalker","blacklight_spitter","spine_beast","lurker","flyer"),
    HEAVY("heavy","blacklight_brute","juggernaut","goliath","supreme_hunter"),
    SUPPORT("support","reclaimer"),
    MINDS("minds","relay_host","choir_arbiter","trail_seer"),
    COLONY("colony","blacklight_hive","blacklight_hydra","elizabeth_greene");

    final String key;
    private final List<String> names;
    SwarmFieldGuide(String key,String...ids){
        this.key=key;
        names=java.util.Arrays.stream(ids).map(id->"entity.blacklight."+id).toList();
    }
    static Map<SwarmFieldGuide,Map<String,List<MindWeb.Node>>> entries(MindWeb web) {
        var sections=new LinkedHashMap<SwarmFieldGuide,Map<String,List<MindWeb.Node>>>();
        for(var family:values()){
            var entries=new LinkedHashMap<String,List<MindWeb.Node>>();
            family.names.forEach(name->entries.put(name,new ArrayList<>()));
            sections.put(family,entries);
        }
        for(var form:EvolvedArchetype.values())sections.get(MINDS).put(form.translation(),new ArrayList<>());
        for(String host:List.of("iron_golem","warden","wither","ender_dragon"))
            sections.get(HOSTS).put("entity.minecraft."+host,new ArrayList<>());
        for(var node:web.nodes()){
            if(node.claim().equals("self"))continue;
            String entry=node.mind()==MindWeb.Mind.EVOLVED?node.name():node.species();
            var section=sections.values().stream().filter(map->map.containsKey(entry)).findFirst().orElse(sections.get(HOSTS));
            section.computeIfAbsent(entry,k->new ArrayList<>()).add(node);
        }
        return sections;
    }
}
