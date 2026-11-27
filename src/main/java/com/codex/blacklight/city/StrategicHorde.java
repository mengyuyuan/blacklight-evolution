package com.codex.blacklight.city;

import com.codex.blacklight.infection.ColonySupply;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

/** One owner's dimension-local army. Only units handed to the physical world get identities. */
final class StrategicHorde {
    static final int CAPACITY = 1_000_000;
    static final int FRONTAGE = 1_000;
    static final int VANGUARD = 1_000;
    static final int BATCH = 8;
    int ready, marching, wounded, travel, contact;
    int lastRetreat = -1, lastBattleLoss, contactLoss;
    long losses;
    BlockPos hatch, rally, departure;
    int travelAtDeparture;
    int keep;
    boolean stationed;
    boolean siegeCommitted;
    UUID operation;
    long lastStep = Long.MIN_VALUE;
    StrategicHordeSystem.FieldOrder activeFieldOrder;
    boolean pendingFieldReturns;
    final Set<UUID> field = new LinkedHashSet<>();
    final HordeBrood brood=new HordeBrood();
    UUID captain,previous;
    UUID sortieId;
    boolean wild;
    com.codex.blacklight.network.WingRoll returningRoll;
    final java.util.Map<UUID,UUID> squads=new java.util.LinkedHashMap<>();
    BlockPos orderedAt;
    String mandate="march";
    int missionLoss;
    final int[] missionFallen=new int[HordeBrood.COUNT];
    final List<com.codex.blacklight.network.WingRoll> archive=new ArrayList<>();
    void elect(){
        if(captain!=null&&(brood.field.containsKey(captain)||brood.coordinated()))return;
        if(captain!=null){previous=captain;captain=null;}
        if(operation!=null)captain=brood.field.entrySet().stream().filter(e->e.getValue()==HordeBrood.Kind.ARBITER)
                .map(java.util.Map.Entry::getKey).findFirst().orElseGet(()->brood.coordinated()?UUID.randomUUID():null);
    }
    private void relieve(UUID id){if(id.equals(captain)){previous=captain;captain=null;elect();}}
    com.codex.blacklight.network.WingRoll roll(boolean cut,boolean ended){
        var kinds=java.util.Arrays.stream(HordeBrood.Kind.values()).map(k->brood.march[k.ordinal()]+(int)brood.field.values().stream().filter(v->v==k).count()).toList();
        return new com.codex.blacklight.network.WingRoll(sortieId==null?operation:sortieId,orderedAt,captain,previous,stationed?"guard":mandate,cut,ended,marching+field.size(),missionLoss,kinds,java.util.Arrays.stream(missionFallen).boxed().toList());
    }
    void remember(com.codex.blacklight.network.WingRoll roll){
        archive.removeIf(r->r.assignment().equals(roll.assignment()));if(archive.size()>=4)archive.removeFirst();archive.add(roll);
    }
    /** Archive the completed siege report and clear contact/mission loss counters before chaining or rerouting. */
    void settleBattleForNextOrder(){
        if(operation!=null){
            remember(roll(captain==null&&previous!=null,true));
        }
        activeFieldOrder=null;
        pendingFieldReturns=!field.isEmpty();
        sortieId=UUID.randomUUID();
        contact=0;
        contactLoss=0;
        missionLoss=0;
        java.util.Arrays.fill(missionFallen,0);
        siegeCommitted=false;
    }
    /**
     * Consolidate doctrine split: leave garrisonAmount stationed at the captured post and march ALL remaining
     * force (both abstract marching ranks and live surplus field entities) directly onto nextOp as a child detachment
     * without dumping surplus back into reserve.
     * Falls back to returning excess to reserve only when nextOp is absent, surplus < 16, or all MAX_FRONTS are full.
     */
    StrategicHorde splitConsolidateAdvance(StrategicHorde wing,UUID nextOp,BlockPos from,BlockPos to,int garrisonAmount,int travelTicks){
        int total=wing.marching+wing.field.size();
        int garrison=Math.clamp(garrisonAmount,1,Math.max(1,total));
        int keepField=Math.min(wing.field.size(),garrison);
        int keepMarching=Math.max(0,garrison-keepField);
        int surplusField=Math.max(0,wing.field.size()-keepField);
        int surplusMarching=Math.max(0,wing.marching-keepMarching);
        int surplusTotal=surplusField+surplusMarching;
        StrategicHorde advance=null;
        if(nextOp!=null&&surplusTotal>=16&&detachments.size()<MAX_FRONTS-1&&ordered(nextOp)==null){
            var child=new StrategicHorde();
            child.operation=nextOp;
            child.sortieId=UUID.randomUUID();
            child.mandate="consolidate";
            child.departure=from;
            child.orderedAt=to;
            child.travel=Math.clamp(travelTicks,0,1200);
            child.travelAtDeparture=child.travel;
            child.contact=child.contactLoss=0;
            child.missionLoss=0;
            java.util.Arrays.fill(child.missionFallen,0);
            if(surplusMarching>0){
                HordeBrood.move(wing.brood.march,child.brood.march,wing.marching,surplusMarching);
                wing.marching-=surplusMarching;
                child.marching=surplusMarching;
            }
            if(surplusField>0){
                var moved=new ArrayList<UUID>(surplusField);
                int idx=0;
                for(var id:wing.field){
                    if(idx++>=keepField)moved.add(id);
                }
                for(var id:moved){
                    wing.field.remove(id);
                    wing.squads.remove(id);
                    var kind=wing.brood.field.remove(id);
                    child.field.add(id);
                    if(kind!=null)child.brood.field.put(id,kind);
                    if(id.equals(wing.captain)){
                        wing.captain=null;
                    }
                }
                child.pendingFieldReturns=!child.field.isEmpty();
            }
            child.elect();
            wing.elect();
            detachments.add(child);
            advance=child;
        }
        wing.keepAtPost(garrison);
        return advance;
    }
    final java.util.Map<UUID,CompoundTag> elites=new java.util.LinkedHashMap<>();
    BlockPos eliteHome;
    static final int MAX_FRONTS=4;
    final List<StrategicHorde> detachments=new ArrayList<>();

    int living() { return ready + marching + wounded + field.size() + detachments.stream().mapToInt(StrategicHorde::living).sum(); }
    List<StrategicHorde> wings(){var result=new ArrayList<StrategicHorde>(1+detachments.size());result.add(this);result.addAll(detachments);return result;}
    StrategicHorde ordered(UUID target){return target==null?null:wings().stream().filter(h->target.equals(h.operation)).findFirst().orElse(null);}
    StrategicHorde holding(UUID id){return field.contains(id)?this:detachments.stream().filter(h->h.field.contains(id)).findFirst().orElse(null);}
    StrategicHorde send(UUID target,int limit,int ticks){
        collect();
        if(ready<=0||limit<=0||ordered(target)!=null)return null;
        if(operation==null && field.isEmpty()&&elites.isEmpty())return dispatch(target,limit,ticks)>0?this:null;
        if(detachments.size()>=MAX_FRONTS-1)return null;
         var child=new StrategicHorde();child.ready=Math.min(ready,limit);
        HordeBrood.move(brood.ready,child.brood.ready,ready,child.ready);
        int sent=child.dispatch(target,limit,ticks);if(sent==0)return null;
        ready-=sent;detachments.add(child);return child;
    }
    /** Children own deployed ranks, never a second production pool. Wounded/returned ranks settle once. */
    void collect(){
        finishReturn();
        for(var it=detachments.iterator();it.hasNext();){var d=it.next();
            d.finishReturn();
            HordeBrood.move(d.brood.ready,brood.ready,d.ready,d.ready);
            HordeBrood.move(d.brood.hurt,brood.hurt,d.wounded,d.wounded);
            ready+=d.ready;wounded+=d.wounded;d.ready=d.wounded=0;
            losses=Math.min(Long.MAX_VALUE-d.losses,losses)+d.losses;d.losses=0;
            if(d.lastRetreat>=0){lastRetreat=d.lastRetreat;lastBattleLoss=d.lastBattleLoss;d.lastRetreat=-1;}
            if(d.operation==null&&d.field.isEmpty()&&d.elites.isEmpty()){
                for(int i=0;i<HordeBrood.COUNT;i++)brood.lost[i]=Math.clamp((long)brood.lost[i]+d.brood.lost[i],0,Integer.MAX_VALUE);
                d.archive.forEach(this::remember);it.remove();
            }
        }
    }

    /** Injured returnees have first claim on nutrients. Every new birth pays the full brood cost. */
    int provision(ColonySupply stock, int broodCost) {
        if (broodCost < 1) return 0;
        int healingCost = Math.max(1, (broodCost + 1) / 2);
        int healed = Math.min(wounded, stock.reserve() / healingCost);
        if (healed > 0 && stock.pay(healed * healingCost)) {
            HordeBrood.move(brood.hurt,brood.ready,wounded,healed);
            wounded -= healed;
            ready += healed;
        }
        int born = Math.min(CAPACITY - living(), stock.reserve() / broodCost);
        if (born > 0 && stock.pay(born * broodCost)){brood.born(born);ready+=born;}
        return healed + born;
    }

    int dispatch(UUID target, int limit, int ticks) {
        if (target == null || operation != null || ready == 0) return 0;
        marching = Math.min(ready, limit);
        if (marching <= 0) return 0;
        HordeBrood.move(brood.ready,brood.march,ready,marching);
        ready -= marching;
        operation = target;
        sortieId=UUID.randomUUID();
        previous=captain=null;mandate="march";orderedAt=null;missionLoss=0;java.util.Arrays.fill(missionFallen,0);elect();
        travel = Math.clamp(ticks, 0, 1200);
        travelAtDeparture = travel;
        contact = contactLoss = 0;
        return marching;
    }

    void withdraw() {
        if(operation!=null){returningRoll=roll(captain==null&&previous!=null,true);finishReturn();}
        pendingFieldReturns = !field.isEmpty();
        activeFieldOrder = null;
        HordeBrood.move(brood.march,brood.ready,marching,marching);
        ready += marching;
        marching = travel = contact = 0;
        operation = null;
        keep=0;stationed=false;siegeCommitted=false;
        rally = departure = null;
        travelAtDeparture = 0;
    }
    private void finishReturn(){
        if(returningRoll!=null&&field.isEmpty()&&elites.isEmpty()){remember(returningRoll);returningRoll=null;}
    }
    void assignField(UUID id,UUID leader){if(leader==null)squads.remove(id);else squads.put(id,leader);}
    /** Replace the default proportional split before a new wing starts travelling. Accepts legacy 6-kind or full 9-kind arrays. */
    boolean selectComposition(StrategicHorde wing,int[] types,int common){
        if(wing==null||wing.operation==null||wing.field.size()!=0||(types.length!=6&&types.length!=HordeBrood.COUNT)||common<0)return false;
        int[] full=new int[HordeBrood.COUNT];System.arraycopy(types,0,full,0,types.length);
        long n=common;int specialists=0;
        for(int i=0;i<HordeBrood.COUNT;i++){if(full[i]<0||full[i]>brood.ready[i]+wing.brood.march[i])return false;n+=full[i];specialists+=brood.ready[i]+wing.brood.march[i];}
        if(n!=wing.marching||common>ready+wing.marching-specialists)return false;
        for(int i=0;i<HordeBrood.COUNT;i++){brood.ready[i]+=wing.brood.march[i]-full[i];wing.brood.march[i]=full[i];}
        wing.captain=wing.previous=null;wing.elect();return true;
    }

    boolean deploy(UUID id) {
        return deploy(id,brood.next(marching));
    }
    boolean deploy(UUID id,HordeBrood.Kind kind) {
        if(kind!=null&&brood.march[kind.ordinal()]<=0)return false;
        if (operation == null || marching <= 0 || field.size() >= FRONTAGE || !field.add(id)) return false;
        brood.deployed(id,kind);
        marching--;
        return true;
    }

    void cancelDeployment(UUID id) {
        if (field.remove(id)) {
            squads.remove(id);
            brood.returned(id,operation==null?brood.ready:brood.march);
            if (operation == null) ready++; else marching++;
        }
    }

    boolean returnField(UUID id, boolean injured) {
        if (!field.remove(id)) return false;
        squads.remove(id);
        brood.returned(id,injured?brood.hurt:brood.ready);
        relieve(id);
        if (injured) wounded++; else ready++;
        return true;
    }

    boolean loseField(UUID id) {
        if (!field.remove(id)) return false;
        squads.remove(id);
        var kind=brood.field.get(id);
        brood.returned(id,null);
        if(kind!=null)brood.lost[kind.ordinal()]++;
        if(kind!=null)missionFallen[kind.ordinal()]++;
        missionLoss++;relieve(id);
        if(returningRoll!=null){var r=returningRoll;var kinds=new ArrayList<>(r.types());var fallen=new ArrayList<>(r.fallen());
            if(kind!=null){int i=kind.ordinal();kinds.set(i,kinds.get(i)-1);fallen.set(i,fallen.get(i)+1);}
            returningRoll=new com.codex.blacklight.network.WingRoll(r.assignment(),r.goal(),id.equals(r.captain())?null:r.captain(),id.equals(r.captain())?id:r.previous(),r.order(),r.cut(),true,r.ranks()-1,r.lost()+1,kinds,fallen);}
        recordLoss(1);
        return true;
    }

    /** A contact pulse represents the soldiers listed in this operation firing on the approaching ranks. */
    boolean skirmish(int soldiers) {
        int killed = Math.min(marching, exposed(Math.ceilDiv(soldiers,4)));
        loseMarching(killed);
        contactLoss += killed;
        contact += 20+Math.min(4,brood.assault()/64);
        boolean repelled = contact >= 200 && marching >= soldiers;
        if (repelled || marching == 0) {
            lastRetreat = repelled ? soldiers : 0;
            lastBattleLoss = contactLoss;
        }
        return repelled;
    }

    private void recordLoss(int count) { losses = Math.min(Long.MAX_VALUE - count, losses) + count; }
    int exposed(int fire){return fire-Math.min(fire/2,brood.suppression()/32+(brood.coordinated()?1:0));}
    int held(){return stationed?Math.min(keep,marching+field.size()):0;}
    void loseMarching(int n){
        int lost=Math.clamp(n,0,marching);int[] before=brood.march.clone();
        HordeBrood.move(brood.march,null,marching,lost);
        for(int i=0;i<before.length;i++){int nLost=before[i]-brood.march[i];brood.lost[i]=Math.clamp((long)brood.lost[i]+nLost,0,Integer.MAX_VALUE);missionFallen[i]+=nLost;}
        marching-=lost;missionLoss+=lost;elect();recordLoss(lost);
    }
    void keepAtPost(int amount){
        keep=amount;stationed=true;
        int excess=Math.max(0,marching-Math.max(0,amount-field.size()));
        HordeBrood.move(brood.march,brood.ready,marching,excess);
        ready+=excess;marching-=excess;travel=0;pendingFieldReturns=field.size()>amount;
        elect();
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("ready", ready);
        tag.putInt("marching", marching);
        tag.putInt("wounded", wounded);
        tag.putLong("losses", losses);
        tag.putInt("travel", travel);
        tag.putInt("contact", contact);
        tag.putInt("contactLoss", contactLoss);
        tag.putInt("lastRetreat", lastRetreat);
        tag.putInt("lastBattleLoss", lastBattleLoss);
        tag.putLong("lastStep", lastStep);
        if (hatch != null) tag.putLong("hatch", hatch.asLong());
        if (rally != null) tag.putLong("rally", rally.asLong());
        if (departure != null) { tag.putLong("departure",departure.asLong()); tag.putInt("travelAtDeparture",travelAtDeparture); }
        if (operation != null) tag.putUUID("operation", operation);
        if(keep>0){tag.putInt("keep",keep);tag.putBoolean("stationed",stationed);}
        if(siegeCommitted)tag.putBoolean("siege",true);
        var live = new ListTag();
        for (var id : field) live.add(NbtUtils.createUUID(id));
        tag.put("field", live);
        brood.save(tag);
        if(wild)tag.putBoolean("wild",true);
        if(sortieId!=null)tag.putUUID("sortieId",sortieId);if(returningRoll!=null)tag.put("returningRoll",returningRoll.save());
        if(!squads.isEmpty()){var s=new CompoundTag();squads.forEach((k,v)->s.putUUID(k.toString(),v));tag.put("squads",s);}
        if(operation!=null){if(captain!=null)tag.putUUID("captain",captain);if(previous!=null)tag.putUUID("prior",previous);
            if(orderedAt!=null)tag.putLong("goal",orderedAt.asLong());tag.putString("mandate",mandate);tag.putInt("missionLoss",missionLoss);tag.putIntArray("missionFallen",missionFallen);}
        else if(!"march".equals(mandate)){tag.putString("mandate",mandate);}
        if(!archive.isEmpty()){var log=new ListTag();archive.forEach(r->log.add(r.save()));tag.put("history",log);}
        if(!elites.isEmpty()){var list=new ListTag();elites.values().forEach(v->list.add(v.copy()));tag.put("elites",list);tag.putLong("eliteHome",eliteHome.asLong());}
        if(!detachments.isEmpty()){var list=new ListTag();for(var wing:detachments)list.add(wing.save());tag.put("detachments",list);}
        return tag;
    }

    static StrategicHorde load(CompoundTag tag) {
        var h=loadWing(tag);
        var seen=new java.util.HashSet<>(h.field);
        for(var r:tag.getList("detachments",Tag.TAG_COMPOUND)){
            if(h.detachments.size()>=MAX_FRONTS-1)throw new IllegalArgumentException("Too many strategic fronts");
            var wing=loadWing((CompoundTag)r);
            if(h.ordered(wing.operation)!=null||wing.field.stream().anyMatch(id->!seen.add(id))||wing.living()>CAPACITY-h.living())
                throw new IllegalArgumentException("Overlapping or oversubscribed strategic army");
            h.detachments.add(wing);
        }
        h.collect();return h;
    }
    private static StrategicHorde loadWing(CompoundTag tag) {
        var h = new StrategicHorde();
        for(var v:tag.getList("elites",Tag.TAG_COMPOUND)){var e=(CompoundTag)v;if(h.elites.size()<3&&e.hasUUID("UUID"))h.elites.put(e.getUUID("UUID"),e.copy());}
        if(!h.elites.isEmpty())h.eliteHome=BlockPos.of(tag.getLong("eliteHome"));
        for (var value : tag.getList("field", Tag.TAG_INT_ARRAY)) {
            if (h.field.size() == FRONTAGE) break;
            if (((IntArrayTag)value).size() == 4) h.field.add(NbtUtils.loadUUID(value));
        }
        h.ready = Math.clamp(tag.getInt("ready"), 0, CAPACITY - h.living());
        h.marching = Math.clamp(tag.getInt("marching"), 0, CAPACITY - h.living());
        h.wounded = Math.clamp(tag.getInt("wounded"), 0, CAPACITY - h.living());
        h.brood.load(tag,h);
        h.wild=tag.getBoolean("wild");
        if(tag.hasUUID("sortieId"))h.sortieId=tag.getUUID("sortieId");if(tag.contains("returningRoll"))h.returningRoll=com.codex.blacklight.network.WingRoll.load(tag.getCompound("returningRoll"));
        var sq=tag.getCompound("squads");for(var id:h.field)if(sq.hasUUID(id.toString()))h.squads.put(id,sq.getUUID(id.toString()));
        for(var row:tag.getList("history",Tag.TAG_COMPOUND))h.remember(com.codex.blacklight.network.WingRoll.load((CompoundTag)row));
        h.losses = Math.max(0L, tag.getLong("losses"));
        h.pendingFieldReturns = !h.field.isEmpty();
        if (tag.contains("lastRetreat", Tag.TAG_INT)) h.lastRetreat = Math.clamp(tag.getInt("lastRetreat"), -1, CampaignFormation.CAPACITY);
        h.lastBattleLoss = Math.clamp(tag.getInt("lastBattleLoss"), 0, CAPACITY);
        h.contactLoss = Math.clamp(tag.getInt("contactLoss"), 0, CAPACITY);
        if (tag.contains("hatch", Tag.TAG_LONG)) h.hatch = BlockPos.of(tag.getLong("hatch"));
        if (tag.contains("lastStep", Tag.TAG_LONG)) h.lastStep = tag.getLong("lastStep");
        if (tag.hasUUID("operation")) {
            h.operation = tag.getUUID("operation");
            h.captain=tag.hasUUID("captain")?tag.getUUID("captain"):null;h.previous=tag.hasUUID("prior")?tag.getUUID("prior"):null;
            h.orderedAt=tag.contains("goal")?BlockPos.of(tag.getLong("goal")):null;
            if(tag.contains("mandate"))h.mandate=tag.getString("mandate");h.missionLoss=tag.getInt("missionLoss");
            int[] fallen=tag.getIntArray("missionFallen");System.arraycopy(fallen,0,h.missionFallen,0,Math.min(fallen.length,HordeBrood.COUNT));h.elect();
            h.keep=Math.clamp(tag.getInt("keep"),0,CAPACITY);h.stationed=h.keep>0&&tag.getBoolean("stationed");
            h.siegeCommitted=tag.getBoolean("siege");
            if (tag.contains("rally", Tag.TAG_LONG)) h.rally = BlockPos.of(tag.getLong("rally"));
            h.travel = Math.clamp(tag.getInt("travel"), 0, 1200);
            if(tag.contains("departure",Tag.TAG_LONG)) {
                h.departure=BlockPos.of(tag.getLong("departure"));
                h.travelAtDeparture=Math.clamp(tag.getInt("travelAtDeparture"),h.travel,1200);
            }
            h.contact = Math.max(0,tag.getInt("contact"));
        } else {
            h.withdraw();
            if(tag.contains("mandate"))h.mandate=tag.getString("mandate");
        }
        return h;
    }
}
