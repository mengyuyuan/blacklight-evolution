package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid="blacklight")
public final class ConvoySurvey {
    private static final String PENDING="BlacklightSupplySurvey";
    private ConvoySurvey(){}
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void use(PlayerInteractEvent.RightClickBlock e){
        if(e.getHand()==InteractionHand.MAIN_HAND&&e.getEntity() instanceof ServerPlayer officer&&officer.isShiftKeyDown()
                &&(e.getItemStack().isEmpty()||e.getItemStack().is(Items.COMPASS))&&officer.mayBuild()&&officer.serverLevel().mayInteract(officer,e.getPos())){
            var l=officer.serverLevel();var at=e.getPos();var block=l.getBlockState(at);
            var job=block.is(net.minecraft.world.level.block.Blocks.SMITHING_TABLE)?ServiceCompany.Duty.LINE:
                    block.is(net.minecraft.world.level.block.Blocks.CARTOGRAPHY_TABLE)?ServiceCompany.Duty.STATION:null;
            var office=job==null?null:CommandAccess.current(officer);
            if(office!=null){
                var data=MilitaryCampaignData.get(l);boolean releasing=e.getItemStack().isEmpty();
                boolean done=data.lines.stream().flatMap(r->r.posts.stream()).sorted(Comparator.comparingDouble(s->s.box.distSqr(at)))
                        .anyMatch(post->releasing?ServiceCompany.release(l,data,office,post,at):ServiceCompany.expand(l,data,office,post,at,job));
                officer.displayClientMessage(Component.translatable(releasing?(done?"desk.blacklight.duty_ended":"desk.blacklight.no_bench"):(done?"fleet.blacklight.staffed":"fleet.blacklight.no_crew")),true);
                e.setCanceled(true);e.setCancellationResult(InteractionResult.SUCCESS);return;
            }
        }
        if(e.getHand()==InteractionHand.MAIN_HAND&&e.getEntity() instanceof ServerPlayer officer&&officer.isShiftKeyDown()
                &&e.getItemStack().is(Items.OAK_FENCE)&&officer.mayBuild()&&officer.serverLevel().mayInteract(officer,e.getPos())){
            var office=CommandAccess.current(officer);
            if(office!=null&&stakeDefenseLine(officer,office,e.getPos().above())){
                e.setCanceled(true);e.setCancellationResult(InteractionResult.SUCCESS);return;
            }
        }
        if(e.getHand()==InteractionHand.MAIN_HAND&&e.getEntity() instanceof ServerPlayer player&&player.isShiftKeyDown()
                &&player.mayBuild()&&player.serverLevel().mayInteract(player,e.getPos()) && ConvoyChapter.donate(player,e.getPos())){
            e.setCanceled(true);e.setCancellationResult(InteractionResult.SUCCESS);return;
        }
        if(e.getHand()!=InteractionHand.MAIN_HAND || !e.getItemStack().is(Items.COMPASS) || !e.getEntity().isShiftKeyDown()
                || !(e.getEntity() instanceof ServerPlayer p) || !p.mayBuild() || !p.serverLevel().mayInteract(p,e.getPos())
                || !MilitaryCampaignSystem.enabled(p.serverLevel()) || DistrictOperations.box(p.serverLevel(),e.getPos())==null)return;
        if(mark(p,e.getPos())){e.setCanceled(true);e.setCancellationResult(InteractionResult.SUCCESS);}
    }
    static boolean mark(ServerPlayer p,BlockPos pos){
        if(ConvoyManagement.finishSurvey(p,pos))return true;
        var level=p.serverLevel();var data=MilitaryCampaignData.get(level);var tag=p.getPersistentData();
        var sel=tag.getCompound(PENDING);var dim=level.dimension().location().toString();
        boolean selected=sel.contains("depot")&&dim.equals(sel.getString("dim"));
        var depot=selected?BlockPos.of(sel.getLong("depot")):null;
        if(pos.equals(depot)){tag.remove(PENDING);say(p,"survey_cancel");return true;}
        if(data.lineAt(pos)!=null||!selected){
            if(data.lineAt(pos)==null && (DistrictScenarios.taken(data,pos)||truck(level,pos)==null)){say(p,"survey_no_truck");return true;}
            var next=new CompoundTag();next.putString("dim",dim);next.putLong("depot",pos.asLong());tag.put(PENDING,next);say(p,"survey_selected");return true;
        }
        var stop=DistrictScenarios.localPost(level,pos);var line=data.lineAt(depot);
        boolean ok=stop!=null && (line==null?DistrictScenarios.bind(level,depot,List.of(stop),truck(level,depot)):
                ConvoyManagement.manager(p,line)&&(!(line.natural||line.headquarters)||line.posts.stream().anyMatch(s->s.watch==stop.watch()&&TheaterCommand.controls(p,s)))
                        &&DistrictScenarios.extend(level,line,stop));
        if(ok){if(line==null){var made=data.lineAt(depot);made.civilianSupply=true;made.manager=p.getUUID();data.setDirty();}tag.remove(PENDING);}say(p,ok?"survey_done":"survey_failed");return true;
    }
    private static MilitaryVehicle truck(net.minecraft.server.level.ServerLevel l,BlockPos pos){
        if(!l.hasChunkAt(pos))return null;
        return l.getEntitiesOfClass(MilitaryVehicle.class,new AABB(pos).inflate(8),v->v.chassisId().equals("truck") && v.health()>0
                && v.playerOwner()==null&&!v.controlLocked()&&v.occupant(VehicleDefinition.Job.DRIVER) instanceof MilitarySoldier s
                && s.commandRole().defaultRank().ordinal()>=com.codex.blacklight.military.MilitaryRank.LIEUTENANT.ordinal())
                .stream().min(Comparator.comparingDouble(v->v.distanceToSqr(pos.getCenter()))).orElse(null);
    }
    private static boolean stakeDefenseLine(ServerPlayer officer,CommandAccess.Office office,BlockPos point){
        var level=officer.serverLevel();var data=MilitaryCampaignData.get(level);
        var post=data.posts().filter(p->office.commands(p)&&!data.occupied(p.box)&&p.box.distSqr(point)<=32*32)
                .min(Comparator.comparingDouble(p->p.box.distSqr(point))).orElse(null);
        if(post==null)return false;
        var tag=officer.getPersistentData();
        String key="BlacklightStakeStart",dimKey="BlacklightStakeDim";
        String dim=level.dimension().location().toString();
        if(!tag.contains(key,4)||!dim.equals(tag.getString(dimKey))){
            tag.putLong(key,point.asLong());
            tag.putString(dimKey,dim);
            officer.displayClientMessage(Component.translatable("desk.blacklight.stake_first",point.getX(),point.getZ()),true);
            return true;
        }
        BlockPos start=BlockPos.of(tag.getLong(key));
        tag.remove(key);
        tag.remove(dimKey);
        if(start.equals(point)||start.distSqr(point)>16*16){
            post.defenseStakeStart=null;post.defenseStakeEnd=null;data.setDirty();
            officer.displayClientMessage(Component.translatable("desk.blacklight.stake_cleared"),true);
            return true;
        }
        post.defenseStakeStart=start.immutable();post.defenseStakeEnd=point.immutable();
        var army=data.theaters.get(post.watch);
        if(army!=null&&army.fronts.containsKey(post.id)){army.fronts.get(post.id).nextWork=0;}
        data.setDirty();
        int slots=DynamicBarricadePlanner.planStakeLine(start,point).size();
        officer.displayClientMessage(Component.translatable("desk.blacklight.stake_set",slots),true);
        return true;
    }
    private static void say(ServerPlayer p,String key){p.displayClientMessage(Component.translatable("screen.blacklight.swarm.reserve."+key),false);}
}
