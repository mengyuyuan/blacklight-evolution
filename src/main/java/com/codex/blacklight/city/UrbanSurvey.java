package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.network.CensusAtlas;
import com.codex.blacklight.network.CensusAtlas.Cell;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;

/** Each report belongs to its witnesses. Civic records and reconnaissance have independent clocks. */
public final class UrbanSurvey {
    private static final int CAP=256;
    private enum Feed { PERSONAL, CIVIL, SCOUT, MEMORY, LEGACY }
    private record Book(Feed feed,UUID owner,boolean watch){}
    private record Filed(Cell cell,BlockPos origin){}
    private final Map<Book,LinkedHashMap<Long,Filed>> books=new LinkedHashMap<>();
    public static final long OFFICER_INTEL_TICKS = 2400L; // 120 seconds
    // Permanent player-discovered posts/operations.
    private final Map<UUID,LinkedHashSet<UUID>> knownSites=new HashMap<>();
    // Temporary officer-interrogation / consume intel (site UUID -> expiresAt gameTime), strictly separate from knownSites.
    private final Map<UUID,LinkedHashMap<UUID,Long>> tempSites=new HashMap<>();
    private long last=Long.MIN_VALUE;
    private static final class Sample{
        final BitSet chunks=new BitSet(256);
        final Set<UUID> counted=new HashSet<>();
        final int[] activities=new int[CityResident.Activity.values().length];
        BlockPos point;
        int residents,infected,soldiers,posts,hives,shelters,guards,sources,wards,hungry,displaced,rations;
    }
    void observe(ServerLevel level,MilitaryCampaignData data){
        long now=level.getGameTime();
        pruneTemp(now);
        if(level.players().isEmpty()||now>=last&&last!=Long.MIN_VALUE&&now-last<100)return;
        last=now;
        for(var player:level.players())if(player.isAlive()&&!player.isSpectator()){
            var personal=new HashMap<Long,Sample>();
            scan(level,personal,player.blockPosition(),player,3,1,false);
            landmarks(data,player.getUUID(),player);
            if(SwarmController.active(player)){
                int used=0;
                for(UUID id:SwarmRoster.get(level).members(player.getUUID())){
                    if(!(level.getEntity(id) instanceof Mob scout)||!scout.isAlive()||!SwarmController.bound(scout)
                            ||!player.getUUID().equals(SwarmController.order(scout).getUUID("Owner"))
                            ||!(scout instanceof com.codex.blacklight.entity.ChoirMind||scout instanceof com.codex.blacklight.entity.RelayHost
                            ||scout instanceof com.codex.blacklight.entity.Lurker))continue;
                    if(scout.isNoAi()||scout instanceof com.codex.blacklight.entity.RelayHost relay&&!relay.signal.atPost())continue;
                    scan(level,personal,scout.blockPosition(),scout,1,8,false);
                    landmarks(data,player.getUUID(),scout);
                    if(++used==8)break;
                }
            }
            for(var line:data.lines)for(var p:line.posts)if(sees(player,p.box)){
                var sample=personal.get(DistrictTerritory.cell(p.box));
                if(sample!=null){sample.posts++;sample.wards|=DistrictCommand.ward(p,now);}
            }
            publish(level,data,new Book(Feed.PERSONAL,player.getUUID(),false),personal,player.blockPosition());
        }
        for(boolean watch:new boolean[]{false,true}){
            var civic=new HashMap<Long,Sample>();
            for(var line:data.lines)for(var post:line.posts){
                if(post.watch!=watch||data.occupied(post.box)||!level.isPositionEntityTicking(post.box))continue;
                var guard=post.guards.stream().filter(id->!post.lost.contains(id)).map(level::getEntity)
                        .filter(MilitarySoldier.class::isInstance).map(MilitarySoldier.class::cast)
                        .filter(s->s.tacticsAvailable()&&s.distanceToSqr(post.box.getCenter())<=48*48).findFirst().orElse(null);
                if(guard==null)continue;
                scan(level,civic,post.box,guard,2,2,true);
                for(var r:level.getEntitiesOfClass(CityResident.class,new AABB(post.box).inflate(32),r->r.isAlive()&&guard.hasLineOfSight(r)))data.trails.field(level,data,post,r);
                var sample=civic.get(DistrictTerritory.cell(post.box));
                if(sample!=null){sample.posts++;sample.wards|=DistrictCommand.ward(post,now);
                    sample.rations+=Math.max(0,DistrictOperations.stock(DistrictOperations.box(level,post.box)));}
            }
            publish(level,data,new Book(Feed.CIVIL,null,watch),civic,null);
        }
    }
    public static boolean reportedHot(ServerLevel level,BlockPos at,boolean watch){
        var filed=MilitaryCampaignData.get(level).survey.file(new Book(Feed.SCOUT,null,watch),at);
        if(filed==null)return false;
        var c=filed.cell;
        return level.getGameTime()-c.contact().time()<=1200&&(c.zone()==2||c.hives()>0||c.infected()>=4);
    }
    public static void reportRecon(ServerLevel level,BlockPos departure,BlockPos arrival,int vehicles,boolean watch){
        var data=MilitaryCampaignData.get(level);
        var samples=new HashMap<Long,Sample>();
        scan(level,samples,arrival,null,2,4,false);
        data.survey.publish(level,data,new Book(Feed.SCOUT,null,watch),samples,departure);
        data.report(com.codex.blacklight.network.CityFrontView.Event.RECON_REPORT,departure,arrival,vehicles,level.getGameTime(),watch?2:1);
        MilitaryCampaignSystem.investigate(level,arrival,watch);
    }
    public static void depart(ServerLevel level,BlockPos from,BlockPos to,int vehicles,boolean sweep,boolean watch){
        MilitaryCampaignData.get(level).report(sweep?com.codex.blacklight.network.CityFrontView.Event.SWEEP_SENT:
                com.codex.blacklight.network.CityFrontView.Event.RECON_SENT,from,to,vehicles,level.getGameTime(),watch?2:1);
    }
    private static void scan(ServerLevel level,Map<Long,Sample> samples,BlockPos at,LivingEntity observer,int radius,int source,boolean civic){
        cover(level,samples,at,radius,source,CitySystem.futian(level));
        Vec3 eye=observer==null?at.getBottomCenter().add(0,1.5,0):observer.getEyePosition();
        for(var mob:level.getEntitiesOfClass(Mob.class,new AABB(at).inflate(radius*16),Mob::isAlive)){
            var pos=mob.blockPosition();var sample=samples.get(DistrictTerritory.cell(pos));
            if(sample==null||!sample.chunks.get(index(pos.getX()>>4,pos.getZ()>>4))||sample.counted.contains(mob.getUUID()))continue;
            if(!civic&&!unobstructed(level,eye,mob.getBoundingBox().getCenter(),pos))continue;
            sample.counted.add(mob.getUUID());
            if(BlacklightInfectionSystem.isInfected(mob)){if(!civic){sample.infected++;if(mob instanceof BlacklightHive)sample.hives++;}}
            else if(mob instanceof CityResident r){if(r.isTrafficCrew())continue;sample.residents++;sample.activities[r.activity().ordinal()]++;if(r.sheltering())sample.shelters++;if(r.hungry())sample.hungry++;
                if(r.activity()==CityResident.Activity.DISPLACED)sample.displaced++;}
            else if(mob instanceof Villager)sample.residents++;
            else if(mob instanceof MilitarySoldier s){if(s.isTrafficCrew())continue;sample.soldiers++;if(s.tacticsAvailable())sample.guards++;}
        }
    }
    static boolean sees(LivingEntity witness,BlockPos point){
        return witness.level() instanceof ServerLevel level&&point.closerToCenterThan(witness.position(),48)&&level.isPositionEntityTicking(point)
                &&unobstructed(level,witness.getEyePosition(),point.getCenter(),point);
    }
    private static boolean unobstructed(ServerLevel l,Vec3 eye,Vec3 to,BlockPos target){
        var hit=l.clip(new ClipContext(eye,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,net.minecraft.world.phys.shapes.CollisionContext.empty()));
        return hit.getType()==HitResult.Type.MISS||target.equals(hit.getBlockPos());
    }
    private void publish(ServerLevel level,MilitaryCampaignData data,Book book,Map<Long,Sample> samples,BlockPos origin){
        if(samples.isEmpty())return;
        long now=level.getGameTime();boolean futian=CitySystem.futian(level);
        boolean civic=book.feed==Feed.CIVIL;
        for(var sample:samples.values()){
            var p=sample.point;int x=Math.floorDiv(p.getX(),256),z=Math.floorDiv(p.getZ(),256);
            int total=futian&&FutianMap.inside(p.getX(),p.getZ())?Math.min(16,Math.ceilDiv(FutianMap.WIDTH,16)-16*x)
                    *Math.min(16,Math.ceilDiv(FutianMap.DEPTH,16)-16*z):256;
            long id=DistrictTerritory.cell(p);
            var daily=new CensusAtlas.Daily(Math.floorMod(level.getDayTime(),24000),Arrays.stream(sample.activities).boxed().toList());
            int covered=sample.chunks.cardinality();
            var cell=new Cell(x,z,now,covered,total,sample.residents,civic?-1:sample.infected,sample.soldiers,
                    sample.posts,civic?-1:sample.hives,sample.shelters,sample.guards,civic?-1:CityEcology.zone(level,p).ordinal(),sample.sources,
                    !civic&&data.occupied(p),sample.wards,book.feed==Feed.SCOUT?now:-1,sample.hungry,sample.displaced,civic?sample.rations:-1,daily,
                    civic?CensusAtlas.Contact.UNKNOWN:new CensusAtlas.Contact(now,covered));
            put(book,id,new Filed(cell,origin==null?p:origin));
        }
        data.setDirty();
    }
    private void put(Book book,long sector,Filed report){
        var pages=books.computeIfAbsent(book,k->new LinkedHashMap<>());
        pages.remove(sector);
        if(pages.size()>=CAP)pages.remove(pages.keySet().iterator().next());
        pages.put(sector,report);
    }
    private Filed file(Book book,BlockPos at){
        var pages=books.get(book);return pages==null?null:pages.get(DistrictTerritory.cell(at));
    }
    void noteSite(UUID player,UUID site){
        var sites=knownSites.computeIfAbsent(player,id->new LinkedHashSet<>());
        if(sites.add(site)&&sites.size()>CAP)sites.remove(sites.getFirst());
    }
    /** Record timed officer-derived intelligence without polluting permanent discoveries. */
    boolean noteTempSite(UUID player,UUID site,long expiresAt){
        if(player==null||site==null||knowsPermanent(player,site))return false;
        var map=tempSites.computeIfAbsent(player,id->new LinkedHashMap<>());
        Long prev=map.get(site);
        if(prev!=null&&prev>=expiresAt)return false;
        map.put(site,expiresAt);
        while(map.size()>CAP){
            var it=map.entrySet().iterator();
            if(it.hasNext()){it.next();it.remove();} else break;
        }
        return true;
    }
    void pruneTemp(long now){
        var outer=tempSites.entrySet().iterator();
        while(outer.hasNext()){
            var map=outer.next().getValue();
            map.entrySet().removeIf(e->e.getValue()<=now);
            if(map.isEmpty())outer.remove();
        }
    }
    private void landmarks(MilitaryCampaignData data,UUID owner,LivingEntity witness){
        if(witness.level() instanceof ServerLevel l&&l.getPlayerByUUID(owner) instanceof ServerPlayer p&&SwarmController.active(p)){
            int radius=witness instanceof Mob?16:48;
            for(var s:l.getEntitiesOfClass(MilitarySoldier.class,witness.getBoundingBox().inflate(radius),s->s.isAlive()&&s.getPersistentData().getBoolean("OutsideCarrier")&&s.distanceToSqr(witness)<=radius*radius&&witness.hasLineOfSight(s)))data.trails.sightCarrier(owner,s,witness instanceof com.codex.blacklight.entity.RelayHost);
            for(var r:l.getEntitiesOfClass(CityResident.class,witness.getBoundingBox().inflate(radius),r->r.isAlive()&&r.distanceToSqr(witness)<=radius*radius&&witness.hasLineOfSight(r)))
                data.trails.personal(l,owner,witness instanceof Mob m?m:null,r);
        }
        data.posts().filter(post->sees(witness,post.box)).forEach(post->noteSite(owner,post.id));
        for(var op:data.operations.values())if(witnessed(witness,op))noteSite(owner,op.id);
    }
    static boolean witnessed(LivingEntity witness,MilitaryCampaignData.Operation op){
        return sees(witness,op.target)&&op.members.stream().map(id->((ServerLevel)witness.level()).getEntity(id))
                .anyMatch(e->e instanceof MilitarySoldier s&&s.isAlive()&&s.distanceToSqr(witness)<=48*48&&witness.hasLineOfSight(s));
    }
    boolean knowsPermanent(UUID viewer,UUID site){var known=knownSites.get(viewer);return known!=null&&known.contains(site);}
    boolean knowsTemp(UUID viewer,UUID site,long now){
        var map=tempSites.get(viewer);
        if(map==null)return false;
        Long expiresAt=map.get(site);
        if(expiresAt==null)return false;
        if(expiresAt<=now){map.remove(site);if(map.isEmpty())tempSites.remove(viewer);return false;}
        return true;
    }
    boolean knows(UUID viewer,UUID site){return knowsPermanent(viewer,site);}
    boolean knows(UUID viewer,UUID site,long now){return knowsPermanent(viewer,site)||knowsTemp(viewer,site,now);}
    boolean knownPost(ServerPlayer p,DistrictCampaign.Post station){return sees(p,station.box)||knows(p.getUUID(),station.id,p.serverLevel().getGameTime());}
    boolean reconAt(MilitaryCampaignData data,CommandAccess.Office office,BlockPos point){
        var report=file(new Book(Feed.SCOUT,null,office.watch()),point);
        return report!=null&&(office.sector(data,point)||office.sector(data,report.origin));
    }
    private static int index(int x,int z){return (x&15)+(z&15)*16;}
    private static void cover(ServerLevel level,Map<Long,Sample> samples,BlockPos from,int radius,int source,boolean futian){
        boolean inside=futian&&FutianMap.inside(from.getX(),from.getZ());
        for(int x=(from.getX()>>4)-radius;x<=(from.getX()>>4)+radius;x++)for(int z=(from.getZ()>>4)-radius;z<=(from.getZ()>>4)+radius;z++){
            var pos=new BlockPos(x*16+8,from.getY(),z*16+8);
            if(source==4&&DistrictTerritory.cell(pos)!=DistrictTerritory.cell(from))continue;
            boolean authored=inside||futian&&FutianMap.inside(Math.floorDiv(pos.getX(),256)*256,Math.floorDiv(pos.getZ(),256)*256);
            if(authored&&!FutianMap.inside(pos.getX(),pos.getZ())||level.getChunkSource().getChunkNow(x,z)==null||
                    !level.isPositionEntityTicking(pos)||!level.areEntitiesLoaded(ChunkPos.asLong(x,z)))continue;
            var s=samples.computeIfAbsent(DistrictTerritory.cell(pos),k->new Sample());
            if(s.point==null||pos.distSqr(from)<s.point.distSqr(from))s.point=pos;
            s.sources|=source;s.chunks.set(index(x,z));
        }
    }
    private static Cell merge(Cell city,Cell intel,int source){
        return new Cell(city.x(),city.z(),city.time(),city.covered(),city.total(),city.residents(),intel.infected(),city.soldiers(),city.posts(),
                intel.hives(),city.shelters(),city.guards(),intel.zone(),source,intel.occupied(),city.wards(),intel.reconAt(),city.hungry(),
                city.displaced(),city.rations(),city.daily(),intel.contact());
    }
    private Map<Long,Cell> archive(MilitaryCampaignData data,CommandAccess.Office office){
        var result=new LinkedHashMap<Long,Cell>();
        for(var feed:List.of(Feed.CIVIL,Feed.SCOUT)){
            var book=books.get(new Book(feed,null,office.watch()));if(book==null)continue;
            book.forEach((id,r)->{
                var c=r.cell;var point=new BlockPos(c.x()*256,0,c.z()*256);
                if(!office.sector(data,point)&&!(feed==Feed.SCOUT&&office.sector(data,r.origin)))return;
                var civil=result.get(id);
                result.put(id,civil!=null&&feed==Feed.SCOUT?merge(civil,c,civil.sources()|c.sources()):c);
            });
        }
        return result;
    }
    void remember(UUID owner,CommandAccess.Office office,MilitaryCampaignData data){
        data.trails.copy(owner,data,office);
        var book=new Book(Feed.MEMORY,owner,office.watch());
        archive(data,office).forEach((id,c)->put(book,id,new Filed(merge(c,c,16),new BlockPos(c.x()*256,0,c.z()*256))));
        for(var route:data.lines)for(var p:route.posts)if(office.commands(p))noteSite(owner,p.id);
        for(var op:data.operations.values())if(op.side==(office.watch()?2:1)&&office.sector(data,op.origin)&&reconAt(data,office,op.target))noteSite(owner,op.id);
        for(var r:data.reports)if(office.receives(data,r))data.recordReader(r,owner);
    }
    private Map<Long,Cell> notebook(UUID owner){
        var result=new LinkedHashMap<Long,Cell>();
        for(var key:List.of(new Book(Feed.MEMORY,owner,false),new Book(Feed.MEMORY,owner,true),new Book(Feed.PERSONAL,owner,false))){
            var pages=books.get(key);if(pages==null)continue;
            pages.forEach((id,r)->result.merge(id,r.cell,(a,b)->{
                Cell city=a.time()>b.time()?a:b,enemy=a.contact().time()>b.contact().time()?a:b;
                return merge(city,enemy,city.sources()|enemy.sources());
            }));
        }return result;
    }
    CensusAtlas view(ServerLevel l,ServerPlayer viewer,CommandAccess.Office office){
        var player=viewer.blockPosition();
        boolean city=CitySystem.futian(l)&&FutianDistricts.at(player.getX(),player.getZ())!=null;
        int x=Math.floorDiv(player.getX(),256),z=Math.floorDiv(player.getZ(),256);
        boolean legacy=CityTravel.isCity(l.dimension())&&!CitySystem.futian(l)&&CityLayout.inside(player.getX(),player.getZ());
        var data=MilitaryCampaignData.get(l);
        var entries=office==null?notebook(viewer.getUUID()):archive(data,office);
        var cells=entries.values().stream().filter(c->city?FutianDistricts.at(c.x()*256+128,c.z()*256+128)!=null:
                legacy?CityLayout.inside(c.x()*256,c.z()*256):Math.abs(c.x()-x)<=3&&Math.abs(c.z()-z)<=3).limit(64).toList();
        var squads=new ArrayList<CensusAtlas.Squad>();
        for(var op:data.operations.values())if(op.kind!=MilitaryCampaignData.Kind.PATROL&&cells.stream().anyMatch(c->c.x()==Math.floorDiv(op.target.getX(),256)
                &&c.z()==Math.floorDiv(op.target.getZ(),256)&&l.getGameTime()-c.time()<=200)){
            var base=CityMilitaryData.get(l).bases.get(op.base);
            boolean watch=base==null?op.side==2:base.site.blackwatch();
            var station=data.lines.stream().flatMap(line->line.posts.stream()).filter(p->p.watch==watch&&p.box.distSqr(op.origin)<=128*128)
                    .min(Comparator.comparingDouble(p->p.box.distSqr(op.origin))).orElse(null);
            boolean authorized=office!=null&&watch==office.watch()&&station!=null&&office.commands(station)&&reconAt(data,office,op.target);
            int seen=(int)op.members.stream().filter(id->l.getEntity(id) instanceof MilitarySoldier s&&s.isAlive()&&s.distanceToSqr(viewer)<=48*48&&viewer.hasLineOfSight(s)).count();
            if(!authorized&&(office!=null||seen==0||!sees(viewer,op.target)))continue;
            squads.add(new CensusAtlas.Squad(op.target,authorized?op.origin:op.target,authorized?op.formation.soldiers(op):seen,authorized?op.formation.reserves.size():-1,authorized?op.lost.size():-1,op.kind.name(),
                    op.phase==MilitaryCampaignData.Phase.ADVANCE?"ADVANCE":!authorized||op.result.isEmpty()?"RETURN":op.result,watch));
            if(squads.size()==8)break;
        }
        var lens=office==null?(SwarmController.active(viewer)?CensusAtlas.Lens.PROTOTYPE:CensusAtlas.Lens.PERSONAL):
                office.watch()?CensusAtlas.Lens.WATCH:CensusAtlas.Lens.ARMY;
        return new CensusAtlas(l.getGameTime(),city,legacy,cells,squads,lens);
    }
    ListTag save(){
        var out=new ListTag();books.forEach((book,pages)->{for(var filed:pages.values()){
            var c=filed.cell;
            var r=new CompoundTag();r.putLong("time",c.time());r.putLong("recon",c.reconAt());r.putInt("wards",c.wards());r.putIntArray("v",new int[]{c.x(),c.z(),c.covered(),c.total(),c.residents(),
                     c.infected(),c.soldiers(),c.posts(),c.hives(),c.shelters(),c.guards(),c.zone(),c.sources(),c.occupied()?1:0});
            r.putInt("hungry",c.hungry());r.putInt("displaced",c.displaced());r.putInt("rations",c.rations());
            if(c.daily().dayTick()>=0){r.putInt("dayTick",c.daily().dayTick());r.putIntArray("activities",c.daily().activities());}
            r.putString("feed",book.feed.name());if(book.owner!=null)r.putUUID("viewer",book.owner);r.putBoolean("watch",book.watch);
            r.putLong("origin",filed.origin.asLong());r.putLong("contactAt",c.contact().time());r.putInt("contactChunks",c.contact().covered());out.add(r);}});
        return out;
    }
    void load(ListTag rows){
        for(var entry:rows){var r=(CompoundTag)entry;int[] v=r.getIntArray("v");if(v.length!=14||v[2]<=0||v[2]>v[3]||v[3]>256)continue;
            int[] activities=r.getIntArray("activities");
            var daily=activities.length==CityResident.Activity.values().length&&r.contains("dayTick")?
                    new CensusAtlas.Daily(r.getInt("dayTick"),Arrays.stream(activities).boxed().toList()):CensusAtlas.Daily.UNKNOWN;
            var feed=r.contains("feed")?Feed.valueOf(r.getString("feed")):Feed.LEGACY;
            UUID owner=r.hasUUID("viewer")?r.getUUID("viewer"):null;
            var c=new Cell(v[0],v[1],r.getLong("time"),v[2],v[3],v[4],v[5],v[6],v[7],v[8],v[9],v[10],v[11],v[12],v[13]!=0,r.getInt("wards"),
                    r.contains("recon")?r.getLong("recon"):-1,r.getInt("hungry"),r.getInt("displaced"),r.getInt("rations"),daily,
                    r.contains("contactAt")?new CensusAtlas.Contact(r.getLong("contactAt"),r.getInt("contactChunks")):CensusAtlas.Contact.UNKNOWN);
            put(new Book(feed,owner,r.getBoolean("watch")),ChunkPos.asLong(v[0],v[1]),new Filed(c,BlockPos.of(r.getLong("origin"))));}
    }
    CompoundTag saveSites(){var out=new CompoundTag();knownSites.forEach((id,sites)->{
        var values=new ListTag();sites.forEach(site->values.add(NbtUtils.createUUID(site)));out.put(id.toString(),values);});return out;}
    void loadSites(CompoundTag tag){for(String key:tag.getAllKeys())for(var row:tag.getList(key,Tag.TAG_INT_ARRAY))noteSite(UUID.fromString(key),NbtUtils.loadUUID(row));}
    CompoundTag saveTempSites(){
        var out=new CompoundTag();
        tempSites.forEach((viewer,entries)->{
            if(entries.isEmpty())return;
            var list=new ListTag();
            entries.forEach((site,expires)->{
                var row=new CompoundTag();
                row.putUUID("site",site);
                row.putLong("expires",expires);
                list.add(row);
            });
            out.put(viewer.toString(),list);
        });
        return out;
    }
    void loadTempSites(CompoundTag tag){
        tempSites.clear();
        for(String key:tag.getAllKeys()){
            UUID viewer;
            try{viewer=UUID.fromString(key);}catch(IllegalArgumentException ex){continue;}
            for(var entry:tag.getList(key,Tag.TAG_COMPOUND)){
                var row=(CompoundTag)entry;
                if(row.hasUUID("site")&&row.contains("expires",Tag.TAG_LONG)){
                    noteTempSite(viewer,row.getUUID("site"),row.getLong("expires"));
                }
            }
        }
    }
}
