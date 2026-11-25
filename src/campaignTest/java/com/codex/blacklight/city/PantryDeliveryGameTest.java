package com.codex.blacklight.city;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class PantryDeliveryGameTest {
    @GameTest(template="blackwatch_arena",batch="civil_delivery26")
    public static void arrivedCargoFeedsDistrictAfterCampReservations(GameTestHelper h){
        var data=new MilitaryCampaignData();var at=new BlockPos(16,64,16);long cell=DistrictTerritory.cell(at);
        data.households.start(10000000);data.households.advance(0);data.households.advance(9600);
        var p=new DistrictCampaign.Post(UUID.randomUUID(),at,false);p.campBeds.put(UUID.randomUUID(),false);
        p.guards.add(UUID.randomUUID());p.stock=DistrictCampaign.LOAD+1;
        var route=new DistrictCampaign(at.east(256),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at);
        route.posts.add(p);route.civilianSupply=true;
        h.assertTrue(route.dispatchChoice(data)==p&&route.demand(data,p)>=3,"district shortage schedules food even with a stocked guard post");
        var bin=new SimpleContainer(new ItemStack(Items.BREAD,p.stock+3));
        int before=data.households.nextMealShortfall(cell,Integer.MAX_VALUE);
        DistrictOperations.shareDelivery(data,p,bin,3);
        h.assertTrue(DistrictOperations.stock(bin)==DistrictCampaign.LOAD+1,"guard and promised arrival meal untouched");
        var reloaded=new CityHouseholds();reloaded.load(data.households.save());
        h.assertTrue(reloaded.nextMealShortfall(cell,Integer.MAX_VALUE)==before-3,"same three meals after reload");
        DistrictOperations.shareDelivery(data,p,bin,3);
        h.assertTrue(data.households.nextMealShortfall(cell,Integer.MAX_VALUE)==before-3,"empty surplus cannot be counted twice");
        long source=DistrictTerritory.cell(route.depot);
        int homes=data.households.counts(source)[0];data.households.provision(source,homes*2+520);
        int cargo=data.households.loadSurplus(source,512);
        var inbound=new CityHouseholds();inbound.load(data.households.save());
        h.assertTrue(cargo==512&&inbound.exportable(source,512)==8&&inbound.nextMealShortfall(cell,Integer.MAX_VALUE)==before-3,"cargo not present in either pantry during transit");
        int left=cargo;
        while(left>0){int n=Math.min(left,64);int put=DistrictOperations.transfer(bin,n,true);h.assertTrue(put>0,"receiver has room after household share");
            DistrictOperations.shareDelivery(data,p,bin,put);left-=put;}
        h.assertTrue(data.households.nextMealShortfall(cell,Integer.MAX_VALUE)==before-515&&data.households.exportable(source,512)==8,"512 delivered once; two donor meals protected");
        h.succeed();
    }
}
