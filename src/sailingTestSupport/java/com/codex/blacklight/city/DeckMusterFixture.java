package com.codex.blacklight.city;
import com.codex.blacklight.entity.MilitarySoldier;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
/** World fixture only. Give the actual mechanic a service posting, not a second body or repair system. */
public final class DeckMusterFixture {
    public static UUID harbor(ServerLevel l){
        WingStation.commission(l,true);var line=MilitaryCampaignData.get(l).lineAt(HarborLayout.post(true).north(4));
        return line==null?null:line.posts.getFirst().id;
    }
    public static void register(ServerLevel l,UUID post,UUID plane,BlockPos pad){DistrictOperations.post(MilitaryCampaignData.get(l),post).aircraft.put(plane,pad);}
    public static void post(ServerLevel l,BlockPos at,UUID id,MilitarySoldier tech){var d=MilitaryCampaignData.get(l);var c=new DistrictCampaign(at,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at);var p=new DistrictCampaign.Post(id,at,false);p.service="navy";p.company.assign(tech.getUUID(),ServiceCompany.Duty.LINE);c.posts.add(p);d.lines.add(c);d.setDirty();}
}
