package com.codex.blacklight.city;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import com.codex.blacklight.military.MilitaryRank;

/** Campaign personnel stay on the rolls when not embodied. Transfers and casualties use the same balance. */
final class TheaterArmy {
    enum Grade {
        SECTION(MilitaryRank.SERGEANT), PLATOON(MilitaryRank.LIEUTENANT), COMPANY(MilitaryRank.CAPTAIN),
        BATTALION(MilitaryRank.MAJOR), BRIGADE(MilitaryRank.COLONEL), DIVISION(MilitaryRank.GENERAL), CORPS(MilitaryRank.GENERAL);
        final MilitaryRank rank;
        Grade(MilitaryRank rank){this.rank=rank;}
        int capacity(){return 8<<(ordinal()*2);}
        int group(int leaf){return this==CORPS?0:leaf>>(2*ordinal());}
        boolean covers(int first,int second){return first>=0&&second>=0&&!(this==DIVISION&&(first>=10240||second>=10240))&&group(first)==group(second);}
        String key(boolean watch){return "war.blacklight."+(watch?"watch_":"army_")+name().toLowerCase(Locale.ROOT);}
    }
    enum Policy { AUTO, HOLD, RELIEF, CLEAR }
    record Instruction(UUID author,int leaf,Grade grade,Policy policy,long expires) {}
    static final int LEAVES=4096,CAPACITY=32768;
    static final int WATCH_STRENGTH=2*Grade.DIVISION.capacity(),REGULAR_STRENGTH=102400; // historical .19–.23 ground roster
    private static final int CORPS_BATTALIONS=CAPACITY/Grade.BATTALION.capacity();
    static final class Front {
        final int leaf;
        int[] reinforcements;
        int pressure, readiness;
        final CorpsStores arms=new CorpsStores();
        int needs;
        UUID vehicle,fleet;
        CorpsStores.Asset gun;
        CompoundTag parked;
        boolean released;
        int serial=-1,worksPlan,wardPlan;
        UUID engineer;
        long nextWork;
        int built,workState,fortBuilt;
        String strategy="DEFEND_BASE",supplyState="HEALTHY";
        long observed=Long.MIN_VALUE, nextMuster,nextVehicle;
        Front(int leaf){this(leaf,CORPS_BATTALIONS);}
        Front(int leaf,int pools){this.leaf=leaf;reinforcements=new int[pools];}
        void ensurePools(int size){if(reinforcements.length<size)reinforcements=Arrays.copyOf(reinforcements,size);}
        int committed(){return Arrays.stream(reinforcements).sum();}
    }
    final UUID id;
    int[] reserve;
    final Map<UUID,Front> fronts=new LinkedHashMap<>();
    final Map<Integer,UUID> officers=new HashMap<>(); // Grade/group identifies one appointment, even across posts.
    final Map<Integer,Integer> seats=new HashMap<>();
    final Map<Integer,UUID> former=new HashMap<>();
    final Map<Integer,UUID> localOffices=new HashMap<>();
    final Map<Integer,Long> announced=new HashMap<>();
    final Map<UUID,Integer> field=new HashMap<>();
    final java.util.Set<Long> works=new LinkedHashSet<>();
    final Map<Integer,Instruction> orders=new HashMap<>();
    final OfficerCareerLedger career=new OfficerCareerLedger();
    int fallen, seated;
    final int establishment;
    int escalationTier;
    int reinforcedTotal;
    final CorpsStores depot;
    int[] packages;
    int[] escalatedPoolCaps=new int[0];
    final BitSet destroyedVehicles=new BitSet();
    TheaterArmy(int size){this(UUID.randomUUID(),size);}
    final FutianForce.Layout layout;
    TheaterArmy(boolean watch){this(watch?FutianForce.WATCH.total:FutianForce.TOTAL);}
    boolean reference(){return layout!=null;}
    int poolCapacity(int b){
        if(!reference())return Grade.BATTALION.capacity();
        if(b>=0&&b<layout.pools)return layout.size(3,b);
        int extra=b-layout.pools;
        if(extra>=0&&extra<escalatedPoolCaps.length)return escalatedPoolCaps[extra];
        return Grade.BATTALION.capacity();
    }
    int nodeOf(Grade g,int leaf){
        if(!reference())return g==Grade.CORPS?0:leaf>>(2*g.ordinal());
        int b=leaf/64;
        if(b<layout.pools)return layout.node(g.ordinal(),leaf);
        int extra=b-layout.pools;
        return switch(g){
            case CORPS -> 0;
            case DIVISION -> (layout.hasDivision()?1:0)+extra/16;
            case BRIGADE -> layout.groupCount()+extra/4;
            default -> leaf>>(2*g.ordinal());
        };
    }
    boolean covers(Grade g,int a,int b){
        if(!reference())return g.covers(a,b);
        int maxLeaves=postingLeaves();
        if(a<0||b<0||a>=maxLeaves||b>=maxLeaves)return false;
        if(g==Grade.CORPS)return true;
        int pa=a/64,pb=b/64;
        if(pa<layout.pools&&pb<layout.pools)return layout.covers(g.ordinal(),a,b);
        if(pa<layout.pools||pb<layout.pools)return false;
        return nodeOf(g,a)==nodeOf(g,b);
    }
    int size(Grade g,int leaf){
        if(g==Grade.CORPS)return totalAuthorized();
        if(!reference())return g.capacity();
        int b=leaf/64;
        if(b<0||b>=packages.length)return 0;
        if(b<layout.pools)return layout.size(g.ordinal(),layout.node(g.ordinal(),leaf));
        int extra=b-layout.pools;
        if(g==Grade.DIVISION){
            int start=layout.pools+(extra/16)*16;
            int end=Math.min(packages.length,start+16);
            int sum=0;for(int p=start;p<end;p++)sum+=poolCapacity(p);return sum;
        }
        if(g==Grade.BRIGADE){
            int start=layout.pools+(extra/4)*4;
            int end=Math.min(packages.length,start+4);
            int sum=0;for(int p=start;p<end;p++)sum+=poolCapacity(p);return sum;
        }
        int strength=poolCapacity(b);
        int slots=1<<(2*g.ordinal());
        int firstLeaf=(leaf>>(2*g.ordinal()))<<(2*g.ordinal());
        int start=firstLeaf%64;
        return (start+slots)*strength/64-start*strength/64;
    }
    int appointment(int leaf,Grade grade){return reference()?grade.ordinal()*16384+nodeOf(grade,leaf):office(leaf,grade);}
    private TheaterArmy(UUID id,int size){
        layout=FutianForce.layout(size);if(size!=CAPACITY&&size!=49152&&size!=WATCH_STRENGTH&&size!=REGULAR_STRENGTH&&layout==null)throw new IllegalArgumentException("Invalid theater establishment");
        this.id=id;establishment=size;
        int activePools=reference()?layout.pools:size/Grade.BATTALION.capacity();
        reserve=new int[Math.max(CORPS_BATTALIONS,activePools)]; // Preserve the 64-pool layout of existing theaters.
        for(int b=0;b<activePools;b++)reserve[b]=reference()?layout.size(3,b):Grade.BATTALION.capacity();depot=CorpsStores.issue(size,activePools);
        packages=java.util.stream.IntStream.range(0,activePools).toArray();
    }
    int ready(){return Arrays.stream(reserve).sum();}
    int committed(){return fronts.values().stream().mapToInt(Front::committed).sum();}
    int living(){return ready()+committed()+seated;}
    int totalAuthorized(){return establishment+reinforcedTotal;}
    /** Open real addressable battalion pools (512 troops/pool with organic equipment kits) for escalated theater reinforcements. */
    int applyEscalation(int newTier,int addedTroops){
        int clampedTier=Math.clamp(newTier,0,3);
        if(addedTroops<=0)return 0;
        if(reference()){
            int remaining=addedTroops;
            if(escalatedPoolCaps.length>0){
                int tailIdx=escalatedPoolCaps.length-1;
                int tailPool=layout.pools+tailIdx;
                int room=Math.max(0,Grade.BATTALION.capacity()-escalatedPoolCaps[tailIdx]);
                int fill=Math.min(remaining,room);
                if(fill>0){
                    escalatedPoolCaps[tailIdx]+=fill;
                    reserve[tailPool]+=fill;
                    remaining-=fill;
                }
            }
            while(remaining>0){
                int chunk=Math.min(Grade.BATTALION.capacity(),remaining);
                int newPool=packages.length;
                packages=Arrays.copyOf(packages,newPool+1);
                packages[newPool]=newPool;
                escalatedPoolCaps=Arrays.copyOf(escalatedPoolCaps,escalatedPoolCaps.length+1);
                escalatedPoolCaps[escalatedPoolCaps.length-1]=chunk;
                if(newPool>=reserve.length){
                    int newLen=newPool+1;
                    reserve=Arrays.copyOf(reserve,newLen);
                    for(var f:fronts.values())f.ensurePools(newLen);
                }
                reserve[newPool]=chunk;
                CorpsStores.issuePool(depot,newPool);
                remaining-=chunk;
            }
        }else{
            int activePools=Math.max(1,packages.length);
            int baseShare=addedTroops/activePools;
            int remainder=addedTroops%activePools;
            for(int i=0;i<activePools;i++){
                reserve[i]+=baseShare+(i<remainder?1:0);
            }
        }
        escalationTier=Math.max(escalationTier,clampedTier);
        reinforcedTotal+=addedTroops;
        // Replenish matching depot small-arms ammo proportional to arriving reinforcements (64-bit safe).
        long nextRounds=(long)depot.rounds[CorpsStores.Asset.RIFLE.ordinal()]+(long)addedTroops*CorpsStores.Asset.RIFLE.load();
        depot.rounds[CorpsStores.Asset.RIFLE.ordinal()]=(int)Math.min(Integer.MAX_VALUE/2,nextRounds);
        return addedTroops;
    }
    /** The corps billet is the highest appointment in this independent service branch. */
    UUID supremeCommander(){return officers.get(appointment(0,Grade.CORPS));}
    static int office(int leaf,Grade grade){int group=grade.group(leaf);return group<LEAVES?grade.ordinal()*LEAVES+group:-(1+group+grade.ordinal()*16384);}
    int postingLeaves(){return reference()?packages.length*64:establishment==REGULAR_STRENGTH?establishment/8:Math.min(LEAVES,establishment/8);}
    Front register(UUID post){
        return register(post,Math.floorMod(post.hashCode(),postingLeaves()));
    }
    Front register(UUID post,net.minecraft.core.BlockPos at){
        // Interleave street coordinates: the four children of a parent cover a contiguous square.
        int x=Math.floorDiv(at.getX(),32),z=Math.floorDiv(at.getZ(),32),key=0;
        for(int bit=0;bit<6;bit++)key|=((x>>bit)&1)<<(2*bit)|((z>>bit)&1)<<(2*bit+1);
        if(establishment==REGULAR_STRENGTH||reference()){int district=Math.floorDiv(at.getX(),256)+7*Math.floorDiv(at.getZ(),256);key=Math.floorMod(district,packages.length)*64+(key&63);}return register(post,key);
    }
    Front registerLeaf(UUID post,int leaf){
        return register(post,leaf);
    }
    private Front register(UUID post,int leaf){
        var f=fronts.get(post);if(f!=null)return f;
        int leaves=postingLeaves();leaf=Math.floorMod(leaf,leaves);
        var taken=new BitSet(leaves);fronts.values().forEach(p->taken.set(p.leaf));
        if(taken.cardinality()==leaves)throw new IllegalStateException("No free theater sector");
        while(taken.get(leaf))leaf=(leaf+1)%leaves;
        f=new Front(leaf,reserve.length);fronts.put(post,f);return f;
    }
    int mobilize(Front f,Grade grade,int desired){
        int limit=size(grade,f.leaf);
        int need=Math.max(0,Math.min(desired,limit)-f.committed()),sent=0;
        int home=f.leaf/64,range=grade==Grade.CORPS&&establishment==REGULAR_STRENGTH?establishment/512:Math.clamp(grade.capacity()/512,1,establishment/512),base=home/range*range;
        range=Math.min(range,establishment/512-base);
        int attached=grade==Grade.CORPS&&establishment==49152?reserve.length-CORPS_BATTALIONS:0;
        if(reference()){
            if(!covers(grade,f.leaf,f.leaf))return 0;
            if(grade==Grade.CORPS){
                base=0;range=packages.length;
            }else if(home<layout.pools){
                int group=layout.group(home);
                base=grade==Grade.DIVISION?0:grade==Grade.BRIGADE?layout.first(group):home;
                range=grade==Grade.DIVISION?layout.first(FutianForce.MARINES):grade==Grade.BRIGADE?layout.count(group):1;
            }else{
                int extra=home-layout.pools;
                if(grade==Grade.DIVISION){base=layout.pools+(extra/16)*16;range=Math.min(16,packages.length-base);}
                else if(grade==Grade.BRIGADE){base=layout.pools+(extra/4)*4;range=Math.min(4,packages.length-base);}
                else{base=home;range=1;}
            }
        }
        for(int i=0;i<range+attached&&need>0;i++){
            int b=i<range?base+(home-base+i)%range:CORPS_BATTALIONS+i-range;
            int n=Math.min(need,reserve[b]);reserve[b]-=n;f.reinforcements[b]+=n;need-=n;sent+=n;
        }
        if(sent>0)CorpsStores.allocate(depot,f,packages,false,this::poolCapacity);
        return sent;
    }
    void standDown(Front f){
        for(int i=0;i<reserve.length;i++){reserve[i]+=f.reinforcements[i];f.reinforcements[i]=0;}
        f.readiness=0;f.pressure=0;
        depot.recover(f.arms);
    }
    void rotateHome(Front f,int keep){
        int excess=Math.max(0,f.committed()-keep);if(excess==0)return;
        for(int i=0;i<reserve.length&&excess>0;i++){int b=(CORPS_BATTALIONS+i)%reserve.length;
            int n=Math.min(excess,f.reinforcements[b]);f.reinforcements[b]-=n;reserve[b]+=n;excess-=n;}
        CorpsStores.allocate(depot,f,packages,true,this::poolCapacity);
        for(var k:CorpsStores.Asset.values()){
            int i=k.ordinal();
            int ammo=Math.max(0,f.arms.rounds[i]-(k==CorpsStores.Asset.RIFLE?keep:f.arms.hulls[i])*k.load());
            f.arms.rounds[i]-=ammo;depot.rounds[i]+=ammo;
        }
        for(var k:CorpsStores.Extra.values()){
            int i=k.ordinal(),extra=Math.max(0,f.arms.extras[i]-f.arms.hulls[k.asset.ordinal()]*k.load);
            f.arms.extras[i]-=extra;depot.extras[i]+=extra;
        }
    }
    int casualty(Front f,int count){
        int lost=0;
        for(int i=0;i<reserve.length&&lost<count;i++){
            int n=Math.min(count-lost,f.reinforcements[i]);f.reinforcements[i]-=n;lost+=n;
        }
        fallen+=lost;return lost;
    }
    boolean appoint(int leaf,Grade grade,UUID person){
        int key=appointment(leaf,grade),b=leaf/64;
        if(officers.containsKey(key)||reserve[b]<1||officers.containsValue(person))return false;
        officers.put(key,person);seats.put(key,leaf);reserve[b]--;seated++;return true;
    }
    void lostOfficer(UUID person){
        for(var it=officers.entrySet().iterator();it.hasNext();){var e=it.next();if(e.getValue().equals(person)){
            former.put(e.getKey(),person);it.remove();seated--;fallen++;return;}}
        if(field.remove(person)!=null){seated--;fallen++;}
    }
    boolean embody(Front f,UUID id){
        if(field.containsKey(id))return false;
        for(int i=0;i<reserve.length;i++)if(f.reinforcements[i]>0){f.reinforcements[i]--;field.put(id,i);seated++;return true;}
        return false;
    }
    void order(Instruction order){
        int key=appointment(order.leaf,order.grade);
        if(order.policy==Policy.AUTO)orders.remove(key);else orders.put(key,order);
    }
    Policy policy(Front f,long now){
        for(var grade:Grade.values()){
            if(!covers(grade,f.leaf,f.leaf))continue;var o=orders.get(appointment(f.leaf,grade));if(o!=null&&now<o.expires)return o.policy;
        }
        return Policy.AUTO;
    }
    Grade allocation(Front f,long now){
        Grade top=Grade.SECTION;
        for(var grade:Grade.values()){
            if(!covers(grade,f.leaf,f.leaf))continue;
            boolean first=fronts.values().stream().noneMatch(other->other!=f&&covers(grade,f.leaf,other.leaf)
                    &&other.observed>=now-200 && (other.needs>f.needs||other.needs==f.needs&&other.leaf<f.leaf));
            if(!first)break;
            top=grade;
        }
        return top;
    }
    CompoundTag save(){
        var t=new CompoundTag();t.putUUID("id",id);t.putInt("establishment",establishment);
        if(escalationTier>0)t.putInt("escalationTier",escalationTier);
        if(reinforcedTotal>0)t.putInt("reinforcedTotal",reinforcedTotal);
        if(escalatedPoolCaps.length>0)t.putIntArray("escalatedPools",escalatedPoolCaps);
        t.putIntArray("reserve",reserve);t.putInt("fallen",fallen);
        t.putIntArray("packages",packages);t.putLongArray("lostHulls",destroyedVehicles.toLongArray());
        t.put("depot",depot.save());
        t.putLongArray("works",works.stream().mapToLong(Long::longValue).toArray());
        var fs=new ListTag();fronts.forEach((post,f)->{var r=new CompoundTag();r.putUUID("post",post);r.putInt("leaf",f.leaf);
            r.putIntArray("men",f.reinforcements);r.putInt("barriers",f.readiness);r.putInt("pressure",f.pressure);r.putLong("seen",f.observed);
            r.put("arms",f.arms.save());r.putInt("needs",f.needs);
            r.putInt("serial",f.serial);r.putInt("worksPlan",f.worksPlan);r.putLong("nextWork",f.nextWork);
            r.putInt("built",f.built);
            r.putInt("fortBuilt",f.fortBuilt);
            r.putInt("wardPlan",f.wardPlan);
            if(!"DEFEND_BASE".equals(f.strategy))r.putString("strategy",f.strategy);
            if(!"HEALTHY".equals(f.supplyState))r.putString("supplyState",f.supplyState);
            if(f.engineer!=null)r.putUUID("engineer",f.engineer);
            if(f.vehicle!=null){r.putUUID("vehicle",f.vehicle);r.putUUID("fleet",f.fleet);r.putString("gun",f.gun.name());}
            if(f.parked!=null)r.put("parked",f.parked.copy());r.putBoolean("released",f.released);
            r.putLong("next",f.nextMuster);fs.add(r);});t.put("fronts",fs);
        var os=new CompoundTag();officers.forEach((k,v)->os.putUUID(k.toString(),v));t.put("officers",os);
        var homes=new CompoundTag();seats.forEach((k,v)->homes.putInt(k.toString(),v));t.put("seats",homes);
        var history=new CompoundTag();former.forEach((k,v)->history.putUUID(k.toString(),v));t.put("former",history);
        var locals=new CompoundTag();localOffices.forEach((k,v)->locals.putUUID(k.toString(),v));t.put("locals",locals);
        var times=new CompoundTag();announced.forEach((k,v)->times.putLong(k.toString(),v));t.put("announced",times);
        var live=new CompoundTag();field.forEach((k,v)->live.putInt(k.toString(),v));t.put("field",live);
        var list=new ListTag();for(var o:orders.values()){var r=new CompoundTag();r.putUUID("by",o.author);r.putInt("leaf",o.leaf);
            r.putString("grade",o.grade.name());r.putString("policy",o.policy.name());r.putLong("until",o.expires);list.add(r);}t.put("orders",list);
        if(career.officerCount()>0)t.put("careerLedger",career.save());
        return t;
    }
    static TheaterArmy load(CompoundTag t){
        var army=new TheaterArmy(t.getUUID("id"),t.contains("establishment")?t.getInt("establishment"):CAPACITY);
        if(army.reference()&&t.contains("escalatedPools")){
            int[] esc=t.getIntArray("escalatedPools");
            for(int cap:esc)if(cap<0||cap>Grade.BATTALION.capacity())throw new IllegalArgumentException("Invalid escalated pool");
            int totalPools=army.layout.pools+esc.length;
            army.escalatedPoolCaps=esc.clone();
            army.packages=java.util.stream.IntStream.range(0,totalPools).toArray();
            army.reserve=new int[Math.max(CORPS_BATTALIONS,totalPools)];
        }
        int[] pools=t.getIntArray("reserve");
        if(pools.length!=army.reserve.length)throw new IllegalArgumentException("Invalid theater reserve");
        army.escalationTier=Math.clamp(t.getInt("escalationTier"),0,3);
        army.reinforcedTotal=Math.max(0,t.getInt("reinforcedTotal"));
        System.arraycopy(pools,0,army.reserve,0,pools.length);army.fallen=t.getInt("fallen");
        if(t.contains("depot"))army.depot.read(t.getCompound("depot"));
        for(long pos:t.getLongArray("works"))army.works.add(pos);
        for(var value:t.getList("fronts",Tag.TAG_COMPOUND)){var r=(CompoundTag)value;var f=new Front(r.getInt("leaf"),pools.length);
            int[] men=r.getIntArray("men");if(f.leaf<0||f.leaf>=army.postingLeaves()||men.length!=pools.length)throw new IllegalArgumentException("Invalid theater assignment");
            System.arraycopy(men,0,f.reinforcements,0,men.length);f.readiness=r.getInt("barriers");f.pressure=r.getInt("pressure");
            if(r.contains("arms"))f.arms.read(r.getCompound("arms"));f.needs=r.getInt("needs");
            if(r.contains("serial"))f.serial=r.getInt("serial");
            f.worksPlan=r.getInt("worksPlan");f.nextWork=r.getLong("nextWork");if(r.hasUUID("engineer"))f.engineer=r.getUUID("engineer");
            f.built=r.getInt("built");
            f.fortBuilt=r.getInt("fortBuilt");
            f.wardPlan=Math.clamp(r.getInt("wardPlan"),0,2);
            if(r.contains("strategy"))f.strategy=TheaterStrategyPlanner.normalizePriority(r.getString("strategy"));
            if(r.contains("supplyState"))f.supplyState=TheaterStrategyPlanner.normalizeSupply(r.getString("supplyState"));
            if(r.hasUUID("vehicle")&&r.hasUUID("fleet")){f.vehicle=r.getUUID("vehicle");f.fleet=r.getUUID("fleet");f.gun=CorpsStores.Asset.valueOf(r.getString("gun"));}
            if(r.contains("parked",Tag.TAG_COMPOUND))f.parked=r.getCompound("parked").copy();f.released=r.getBoolean("released");
            f.observed=r.getLong("seen");f.nextMuster=r.getLong("next");army.fronts.put(r.getUUID("post"),f);}
        var os=t.getCompound("officers");for(var key:os.getAllKeys())if(os.hasUUID(key))army.officers.put(Integer.parseInt(key),os.getUUID(key));
        var homes=t.getCompound("seats");for(var k:homes.getAllKeys())army.seats.put(Integer.parseInt(k),homes.getInt(k));
        var history=t.getCompound("former");for(var k:history.getAllKeys())if(history.hasUUID(k))army.former.put(Integer.parseInt(k),history.getUUID(k));
        var locals=t.getCompound("locals");for(var k:locals.getAllKeys())if(locals.hasUUID(k))army.localOffices.put(Integer.parseInt(k),locals.getUUID(k));
        var times=t.getCompound("announced");for(var k:times.getAllKeys())army.announced.put(Integer.parseInt(k),times.getLong(k));
        var live=t.getCompound("field");for(var key:live.getAllKeys())army.field.put(UUID.fromString(key),live.getInt(key));
        army.seated=army.officers.size()+army.field.size();
        if(t.contains("packages")){
            int[] p=t.getIntArray("packages");if(p.length!=army.packages.length||Arrays.stream(p).anyMatch(i->i<0||i>=p.length)||Arrays.stream(p).distinct().count()!=p.length)throw new IllegalArgumentException("Invalid equipment assignments");
            System.arraycopy(p,0,army.packages,0,p.length);army.destroyedVehicles.or(BitSet.valueOf(t.getLongArray("lostHulls")));
        }else{
            // Old stock has counts but no serials. Label only vehicles actually held in that save.
            var available=CorpsStores.issue(army.establishment);
            for(var f:army.fronts.values())if(f.vehicle!=null)f.serial=available.drawSerial(f.gun,f.leaf/64);
            for(var f:army.fronts.values())labelOld(available,f.arms,f.leaf/64);
            labelOld(available,army.depot,0);
        }
        for(var value:t.getList("orders",Tag.TAG_COMPOUND)){var r=(CompoundTag)value;army.order(new Instruction(r.getUUID("by"),r.getInt("leaf"),
                Grade.valueOf(r.getString("grade")),Policy.valueOf(r.getString("policy")),r.getLong("until")));}
        if(t.contains("careerLedger",Tag.TAG_COMPOUND))army.career.load(t.getCompound("careerLedger"));
        if(army.living()+army.fallen!=army.totalAuthorized())throw new IllegalArgumentException("Unbalanced theater personnel");
        if(army.reference()&&!t.contains("escalatedPools")&&army.reinforcedTotal>0){
            army.migrateLegacyReinforcements();
        }
        return army;
    }
    /** Migrate legacy 6829da30 escalated saves (reinforcedTotal > 0 without escalatedPools) into real addressable pools & organic kits. */
    private void migrateLegacyReinforcements(){
        int basePools=layout.pools;
        int full=reinforcedTotal/Grade.BATTALION.capacity();
        int rem=reinforcedTotal%Grade.BATTALION.capacity();
        int extraCount=full+(rem>0?1:0);
        if(extraCount<=0)return;
        int[] caps=new int[extraCount];
        Arrays.fill(caps,0,full,Grade.BATTALION.capacity());
        if(rem>0)caps[full]=rem;
        int totalPools=basePools+extraCount;
        int newLen=Math.max(reserve.length,totalPools);
        escalatedPoolCaps=caps;
        int[] nextPackages=new int[totalPools];
        System.arraycopy(packages,0,nextPackages,0,basePools);
        for(int p=basePools;p<totalPools;p++)nextPackages[p]=p;
        packages=nextPackages;
        reserve=Arrays.copyOf(reserve,newLen);
        for(var f:fronts.values())f.ensurePools(newLen);
        int dst=basePools;
        int[] dstUsed=new int[totalPools];
        int perBase=reinforcedTotal/basePools,remBase=reinforcedTotal%basePools;
        // Pass 1: extract the per-pool legacy reinforcement shares added to base reserves back into their escalated battalions.
        for(int b=0;b<basePools&&dst<totalPools;b++){
            int share=Math.min(reserve[b],perBase+(b<remBase?1:0));
            while(share>0&&dst<totalPools){
                int room=Math.max(0,poolCapacity(dst)-dstUsed[dst]);
                if(room==0){dst++;continue;}
                int move=Math.min(share,room);
                reserve[b]-=move;
                reserve[dst]+=move;
                dstUsed[dst]+=move;
                share-=move;
                if(dstUsed[dst]>=poolCapacity(dst))dst++;
            }
        }
        // Pass 2: if any base pool still exceeds its organic capacity (e.g. post-escalation mobilization), rebalance excess reserve/front men into escalated pools.
        for(int b=0;b<basePools&&dst<totalPools;b++){
            int liveInB=reserve[b];
            for(var f:fronts.values())liveInB+=f.reinforcements[b];
            for(int pool:field.values())if(pool==b)liveInB++;
            for(int leaf:seats.values())if(leaf/64==b)liveInB++;
            int excess=Math.max(0,liveInB-layout.size(3,b));
            while(excess>0&&reserve[b]>0&&dst<totalPools){
                int room=Math.max(0,poolCapacity(dst)-dstUsed[dst]);
                if(room==0){dst++;continue;}
                int move=Math.min(Math.min(excess,reserve[b]),room);
                reserve[b]-=move;
                reserve[dst]+=move;
                dstUsed[dst]+=move;
                excess-=move;
                if(dstUsed[dst]>=poolCapacity(dst))dst++;
            }
            for(var f:fronts.values()){
                while(excess>0&&f.reinforcements[b]>0&&dst<totalPools){
                    int room=Math.max(0,poolCapacity(dst)-dstUsed[dst]);
                    if(room==0){dst++;continue;}
                    int move=Math.min(Math.min(excess,f.reinforcements[b]),room);
                    f.reinforcements[b]-=move;
                    f.reinforcements[dst]+=move;
                    dstUsed[dst]+=move;
                    excess-=move;
                    if(dstUsed[dst]>=poolCapacity(dst))dst++;
                }
            }
        }
        for(int p=basePools;p<totalPools;p++){
            CorpsStores.issuePool(depot,p);
        }
        if(living()+fallen!=totalAuthorized())throw new IllegalArgumentException("Unbalanced migrated theater personnel");
    }
    private static void labelOld(CorpsStores available,CorpsStores store,int pack){
        store.serials.clear();
        for(var k:CorpsStores.Asset.values())for(int i=0;i<store.hulls[k.ordinal()];i++){
            int id=available.drawSerial(k,pack);if(id<0)throw new IllegalArgumentException("Unbalanced legacy fleet");store.serials.set(id);}
    }
    boolean idleKit(int b){
        if(reserve[b]<poolCapacity(b))return false;
        if(field.containsValue(b)||fronts.values().stream().anyMatch(f->f.reinforcements[b]>0))return false;
        int pack=packages[b];
        for(int j=0;j<com.codex.blacklight.network.FormationBook.Kit.ofPackage(pack).slots.size();j++)
            if(!depot.serials.get(pack*8+j))return false;
        return true;
    }
}
