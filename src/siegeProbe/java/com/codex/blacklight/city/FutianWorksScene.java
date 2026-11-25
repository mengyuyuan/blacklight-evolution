package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.military.MilitaryLoadoutProfile;
import com.codex.blacklight.registry.ModEntities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.glfw.GLFW;

/** Photograph the two construction orders on existing city pavement. Only fixtures and the barrel are issued. */
final class FutianWorksScene {
    static final boolean ENABLED=Boolean.getBoolean("blacklight.worksProbe");
    private static DistrictCampaign.Post post;
    private static TheaterArmy.Front front;
    private static UUID engineer;
    private static BlacklightCommonInfected contact;
    private static volatile int completed;
    private static volatile boolean firstPhoto;
    private static int ticks,frames,matchingFrames;

    private static boolean clearAt(ServerLevel level,BlockPos pos){
        return level.isPositionEntityTicking(pos)&&level.isEmptyBlock(pos)&&level.isEmptyBlock(pos.above())
                &&level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP);
    }
    static void start(ServerLevel level,ServerPlayer viewer,BlockPos crossroads){
        BlockPos bin=null;
        for(BlockPos at:BlockPos.spiralAround(crossroads,9,Direction.EAST,Direction.SOUTH)){
            if(!clearAt(level,at)||!clearAt(level,at.south(6))||!clearAt(level,at.south(19)))continue;
            boolean usable=true;
            for(int slot=0;slot<8;slot++)if(!clearAt(level,DistrictEngineers.site(at,slot))||!clearAt(level,DistrictEngineers.site(at,slot).south()))usable=false;
            if(usable){bin=at.immutable();break;}
        }
        if(bin==null)throw new IllegalStateException("No usable existing street at "+crossroads);
        var data=MilitaryCampaignData.get(level);
        var route=new DistrictCampaign(bin.west(18),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),bin.west(18));
        route.headquarters=route.civilianSupply=true;
        post=new DistrictCampaign.Post(UUID.randomUUID(),bin,false);route.posts.add(post);data.lines.add(route);
        level.setBlockAndUpdate(bin,Blocks.BARREL.defaultBlockState());
        var store=DistrictOperations.box(level,bin);
        store.setItem(0,new ItemStack(Items.BREAD,24));store.setItem(1,new ItemStack(Items.COBBLESTONE_WALL,8));
        front=data.theaters.computeIfAbsent(false,TheaterArmy::new).register(post.id,bin);
        for(int i=0;i<4;i++){
            var soldier=(i==0?ModEntities.MILITARY_OFFICER:ModEntities.MILITARY_SOLDIER).get().create(level);
            soldier.setPos(bin.offset(i-2,0,6).getBottomCenter());
            soldier.initializeLoadout(MilitaryLoadoutProfile.forDuty(MilitaryLoadoutProfile.Duty.RIFLE),"works-street");
            soldier.setAutomaticUnitJoin(false);soldier.setPersistenceRequired();level.addFreshEntity(soldier);post.guards.add(soldier.getUUID());
        }
        viewer.getAbilities().flying=true;viewer.onUpdateAbilities();
        viewer.teleportTo(level,bin.getX()+7.5,bin.getY()+3,bin.getZ()+5.5,144,22);
        level.setDayTime(2000);
    }
    static void server(ServerLevel level){
        if(++ticks>2400)throw new IllegalStateException("Street construction stalled at "+front.built+", state="+front.workState+", engineer="+front.engineer);
        completed=front.built;
        if(completed==2&&!firstPhoto)engineer=front.engineer;
        if(firstPhoto&&contact==null){
            contact=ModEntities.COMMON_INFECTED.get().create(level);contact.setNoAi(true);contact.setNoGravity(true);
            contact.setPos(post.box.south(19).getBottomCenter());contact.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);contact.setHealth(1000);
            level.addFreshEntity(contact);
        }
        if(completed==8&&(engineer==null||!engineer.equals(front.engineer)||!DistrictOperations.box(level,post.box).getItem(1).isEmpty()))
            throw new IllegalStateException("Original engineer or eight-block receipt missing");
    }
    static boolean client(Minecraft client,Path directory)throws Exception{
        if(++frames==1){
            GLFW.glfwSetWindowSize(client.getWindow().getWindow(),1280,720);
            client.options.hideGui=true;
        }
        if(frames<8||completed!=2&&!firstPhoto||firstPhoto&&completed!=8)return false;
        int onScreen=0;
        for(int slot=0;slot<8;slot++)if(client.level.getBlockState(DistrictEngineers.site(post.box,slot)).is(Blocks.COBBLESTONE_WALL))onScreen++;
        if(onScreen!=completed){matchingFrames=0;return false;}
        if(++matchingFrames<15)return false;
        matchingFrames=0;
        String name=firstPhoto?"urgent-eight":"prepared-two";
        try(var image=Screenshot.takeScreenshot(client.getMainRenderTarget())){image.writeToFile(directory.resolve(name+".png"));}
        if(!firstPhoto){firstPhoto=true;return false;}
        Files.writeString(directory.resolve("works-result.txt"),"Futian pavement "+post.box+"; engineer="+engineer+"; first=2 final=8; barrel walls left=0; contact="+contact.getUUID());
        Files.writeString(directory.resolve("works-pass.txt"),"PASS");
        return true;
    }
}
