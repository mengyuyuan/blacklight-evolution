package com.codex.blacklight.city;

import com.codex.blacklight.infection.*;
import com.codex.blacklight.power.*;
import com.codex.blacklight.registry.ModAttachments;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Observes the integrated server after each tick. Never grants progression or runs an order. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class SurvivalLedger {
    static final boolean REOPEN=Boolean.getBoolean("blacklight.survivalReopen");
    private record Destination(UUID player,Path dir){}
    private static volatile Destination destination;
    static void observe(UUID player,Path dir){destination=new Destination(player,dir);}
    static volatile boolean purchased,paid,deployed,reopened,reopenLogged;
    static volatile String failure;
    private static int ep=-1,living,stock;
    private static BlockPos lastCore;
    private static List<BaseEvolutionCatalog.Requirement> missing;
    private static final Set<UUID> seen=new HashSet<>();
    static int price(BaseEvolutionCatalog.Requirement r){return switch(r.kind()){
        case FORM->PowerForm.byId(r.id()).epCost();
        case MOVEMENT->MovementUpgrade.byId(r.id()).epCost();
        case CLAW->ClawUpgrade.byId(r.id()).epCost();
        case COMBAT->CombatSkill.byId(r.id()).epCost();
        case GROWTH->GrowthUpgrade.byId(r.id()).cost;
    };}
    private static void row(ServerPlayer p,String type,String fields)throws IOException{
        var file=(type.equals("reopened")||type.equals("reopen-snapshot"))?"survival-reopened.tsv":"survival-ledger.tsv";
        Files.writeString(destination.dir.resolve(file),p.serverLevel().getGameTime()+"\t"+type+"\t"+p.getUUID()+"\t"+p.level().dimension().location()+"\t"+fields+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        var dest=destination;if(dest==null||failure!=null||reopened)return;
        var p=event.getServer().getPlayerList().getPlayer(dest.player);if(p==null)return;
        try{sample(p);}catch(Exception e){failure=e.toString();}
    }
    private static void sample(ServerPlayer p)throws IOException{
        var l=p.serverLevel();
        if(p.gameMode.getGameModeForPlayer()!=GameType.SURVIVAL||p.server.getWorldData().isAllowCommands()
                ||l.getDifficulty()!=net.minecraft.world.Difficulty.NORMAL)throw new IllegalStateException("ordinary survival settings changed");
        var state=p.getData(ModAttachments.PLAYER_STATE);
        int now=state.getEvolutionPoints();
        if(REOPEN&&!reopenLogged){
            reopenLogged=true;
            var growth=p.getData(ModAttachments.GROWTH);
            var miss=EvolutionProgression.missing(p);
            int owned=BaseEvolutionCatalog.REQUIREMENTS.size()-miss.size();
            var items=new StringBuilder();
            for(int i=0;i<p.getInventory().getContainerSize();i++){
                var st=p.getInventory().getItem(i);
                if(!st.isEmpty()){
                    if(!items.isEmpty())items.append(',');
                    items.append(BuiltInRegistries.ITEM.getKey(st.getItem())).append('x').append(st.getCount());
                }
            }
            row(p,"reopen-snapshot","pos="+p.blockPosition().toShortString()+"\tep="+now+"\tabsorbed="+growth.absorbed()
                    +"\townedUpgrades="+owned+"\tmissingUpgrades="+miss.size()
                    +"\tprotoMode="+state.isPrototypeMode()+"\tseed="+p.server.overworld().getSeed()
                    +"\tinventory="+items);
        }
        if(!REOPEN&&ep>=0&&now>ep)row(p,"ep-gain","before="+ep+"\tafter="+now+"\tabsorbed="+p.getData(ModAttachments.GROWTH).absorbed());
        if(state.isInfected()){
            var next=EvolutionProgression.missing(p);
            if(!REOPEN&&missing!=null&&next.size()<missing.size()){
                for(var r:missing)if(!next.contains(r)){
                    int cost=price(r);boolean bought=cost>0&&ep-now==cost;
                    row(p,bought?"purchase":"unlock","id="+r.id()+"\tbefore="+ep+"\tafter="+now+"\tcost="+cost);
                    if(bought)purchased=true;
                }
            }
            missing=next;
        }
        ep=now;
        if(l.dimension()!=CrisisDistrict.SANDBOX||missing==null||!missing.isEmpty()){lastCore=null;return;}
        var data=MilitaryCampaignData.get(l);var h=data.hordes.get(p.getUUID());
        if(data.strategicScenarioUsed)throw new IllegalStateException("creative scenario reserve in survival save");
        var core=h!=null&&h.hatch!=null?h.hatch:SurvivalJourney.naturalCore();
        if(core==null||!l.hasChunkAt(core)||!l.isPositionEntityTicking(core)){lastCore=null;return;}
        var colony=BuildingInfectionData.get(l).colonies.stream().filter(c->!c.dead&&c.autonomous&&core.equals(c.origin)).findFirst().orElse(null);
        var mouth=colony==null?null:ColonyNutrients.resolve(l,core);
        if(mouth==null){lastCore=null;return;}
        int reserve=mouth.stock().reserve(),total=h==null?0:h.living();
        if(!REOPEN&&h!=null&&core.equals(h.hatch)&&core.equals(lastCore)&&total>living){
            int born=total-living,price=ColonySupply.broodCost(OutbreakRules.Tier.FRESH);
            if(stock-reserve==born*price){
                row(p,"brood-payment","core="+core.toShortString()+"\tbefore="+stock+"\tafter="+reserve+"\tborn="+born+"\tprice="+price+"\tarmyBefore="+living+"\tarmyAfter="+total);
                paid=true;
            }
        }
        lastCore=core;stock=reserve;living=total;
        if(h==null||!core.equals(h.hatch)||(!REOPEN&&!paid))return;
        boolean found=false;
        for(var wing:h.wings())for(var id:wing.field){
            if(!(l.getEntity(id) instanceof Mob unit)||!unit.isAlive()||!StrategicHordeSystem.belongsTo(unit,p.getUUID())
                    ||!StrategicHordeSystem.onMission(unit,wing)||!seen.add(id))continue;
            row(p,REOPEN?"reopened":"field","core="+core.toShortString()+"\tunit="+id+"\tspecies="+BuiltInRegistries.ENTITY_TYPE.getKey(unit.getType())+"\tmission="+wing.operation+"\tep="+ep+"\tseed="+p.server.overworld().getSeed());
            found=true;
        }
        if(found){if(REOPEN)reopened=true;else deployed=true;}
    }
}
