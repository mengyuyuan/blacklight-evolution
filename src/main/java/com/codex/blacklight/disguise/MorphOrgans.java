package com.codex.blacklight.disguise;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/** A captured organ is selected by server-owned tissue, never by a client-supplied skill id. */
public final class MorphOrgans {
    private MorphOrgans() {}
    enum Ability {
        LEAP(TissueCore.TENDON, "筋腱", "筋腱蓄跃", 52,3, "后肢蓄力，扑向前方，接触时扑咬，撞墙停下"),
        SCENT(TissueCore.OLFACTORY_TURBINATE, "嗅觉", "循迹嗅探", 80,2, "追踪24格内最近的可见生物，提示方位与距离"),
        RAM(TissueCore.HORN, "冲角", "低肩冲撞", 64,5, "地面蓄力后冲撞，可小幅转向，撞墙或命中即停"),
        GLIDE(TissueCore.PATAGIAL_WING, "翼膜", "翼膜缓降", 70,2, "空中展开翼膜，大幅减缓下降，落地收拢"),
        SWIM(TissueCore.CAUDAL_PROPULSOR, "尾鳍", "摆尾突进", 36,2, "仅在水中，沿视线方向快速游进"),
        SPRING(TissueCore.HYDRAULIC, "液压", "液压弹跳", 46,3, "从地面蹬起，保留原有水平动量");
        final TissueCore core;
        final String label, name, description;
        final int cooldown,cost;
        Ability(TissueCore core,String label,String name,int cooldown,int cost,String description){
            this.core=core;this.label=label;this.name=name;this.cooldown=cooldown;this.cost=cost;
            this.description=description;
        }
        String id(){return "organ:"+core.id;}
        CapturedSkill skill(int key){
            return new CapturedSkill(id(),name,CapturedSkill.SkillKind.PRESET_BOSS,cooldown,key,
                    description+" · "+cost+" 生物质");
        }
    }

    private static final Ability[] ACTIONS=Ability.values();
    private static Ability ability(TissueCore core){
        for(var action:ACTIONS)if(action.core==core)return action;
        return null;
    }
    static Ability resolve(CompoundTag appearance) {
        if(!MorphGrafts.eligible(appearance))return null;
        return ability(MorphGrafts.nativeCore(appearance));
    }
    private static String trait(TissueCore core){
        if(core==TissueCore.GILL_LAMELLA)return "鳃片";
        if(core==TissueCore.SETAL_PAD)return "刚毛垫";
        var active=ability(core);
        return active==null?"":active.label;
    }
    static String label(CompoundTag appearance) {
        if(!MorphGrafts.eligible(appearance))return "";
        String result=trait(MorphGrafts.nativeCore(appearance));
        if(!appearance.contains(MorphGrafts.KEY,7))return result;
        for(var core:MorphGrafts.grafts(appearance)){
            String name=trait(core);
            if(!name.isEmpty())result+=result.isEmpty()?name:"+"+name;
        }
        return result;
    }
    public static List<String> details(DisguiseIdentity id) {
        if(!id.profile().stats().nativeInfected() || !MorphGrafts.eligible(id.appearance()))return List.of();
        var app=id.appearance();
        var cores=MorphGrafts.grafts(app);
        TissueCore nativeCore=MorphGrafts.nativeCore(app);
        if(nativeCore==null && cores.isEmpty())return List.of();
        var lines=new ArrayList<String>();
        long age=app.getLong(app.contains("BlacklightHost",10)?"BlacklightTissueAge":"BlacklightNativeAge");
        String phase=age<TissueGrowth.MATURITY_TICKS?"幼生":age<TissueGrowth.HYPERTROPHY_TICKS?"成熟":
                age<TissueGrowth.ANCIENT_TICKS?"增生":"远古";
        int n=cores.size();
        if(nativeCore!=null)cores.add(nativeCore);
        int visual=0,overflow=0;
        for(var c:cores){
            if(c==TissueCore.GILL_LAMELLA)lines.add("[被动] 鳃片 · 水下呼吸");
            else if(c==TissueCore.SETAL_PAD)lines.add("[被动] 刚毛垫 · 贴墙爬行");
            else if(ability(c)==null)visual++;
            else if(id.profile().skills().stream().noneMatch(s->s.skillId().equals(ability(c).id())))overflow++;
        }
        lines.add(0,phase+" · 后天器官 "+n+(visual>0?" · 无独立技能 "+visual:"")+(overflow>0?" · 未入槽 "+overflow:""));
        return lines;
    }
    static MorphProfile restore(MorphProfile profile, CompoundTag appearance) {
        // Old saves may retain a binding after a graft was removed or did not fit the saved appearance.
        // Keep custom bindings on supported skills and never advertise an unusable organ slot.
        var original=profile.skills();
        ArrayList<CapturedSkill> filtered=null;
        java.util.EnumSet<TissueCore> known=null;
        for(int i=0;i<original.size();i++){
            var sk=original.get(i);
            if(!sk.skillId().startsWith("organ:"))continue;
            if(known==null){
                known=MorphGrafts.grafts(appearance);
                var core=MorphGrafts.nativeCore(appearance);
                if(core!=null)known.add(core);
                if(!MorphGrafts.eligible(appearance))known.clear();
            }
            var a=action(sk.skillId());
            if(a==null || !known.remove(a.core)){
                if(filtered==null)filtered=new ArrayList<>(original);
                filtered.set(i,null);
            }
        }
        if(filtered!=null)filtered.removeIf(java.util.Objects::isNull);
        var skills=withAbilities(filtered==null?original:List.copyOf(filtered),appearance);
        // Refresh existing R32.0/R32.1 descriptions without moving a custom binding.
        for(int i=0;i<skills.size();i++){
            var sk=skills.get(i);
            if(!sk.skillId().startsWith("organ:"))continue;
            for(var a:ACTIONS)if(a.id().equals(sk.skillId()) && !sk.meta().endsWith(" · "+a.cost+" 生物质")){
                var refreshed=new ArrayList<>(skills);
                refreshed.set(i,a.skill(sk.boundKeyCode()));
                skills=List.copyOf(refreshed);
                break;
            }
        }
        return skills==profile.skills()?profile:new MorphProfile(profile.stats(),skills,profile.favorite());
    }
    // Only a newly extracted species binding may move. Existing profiles keep their user keys.
    static List<CapturedSkill> fresh(List<CapturedSkill> skills,CompoundTag tag){
        if(!MorphGrafts.eligible(tag))return skills;
        if(resolve(tag)==null && MorphGrafts.grafts(tag).stream().noneMatch(c->ability(c)!=null))return skills;
        for(int i=0;i<skills.size();i++){
            var sk=skills.get(i);
            if(sk.kind()!=CapturedSkill.SkillKind.SPECIES_TRAIT || sk.boundKeyCode()!=MorphKeyPool.MOUSE_RIGHT)continue;
            var used=new HashSet<Integer>();
            for(var entry:skills)used.add(entry.boundKeyCode());
            var updated=new ArrayList<>(skills);
            updated.set(i,sk.withKey(MorphKeyPool.allocateFreeKey(used)));
            skills=List.copyOf(updated);
            break;
        }
        return withAbilities(skills,tag);
    }

    static List<CapturedSkill> withAbilities(List<CapturedSkill> existing,CompoundTag tag) {
        if(existing.isEmpty() || !MorphGrafts.eligible(tag))return existing;
        var next=existing;
        var primary=resolve(tag);
        if(primary!=null)next=withAbility(next,primary);
        if(!tag.contains(MorphGrafts.KEY,7))return next;
        var grafts=MorphGrafts.grafts(tag);
        for(var a:ACTIONS){
            if(!grafts.contains(a.core))continue;
            if(primary==null){
                primary=a;
                next=withAbility(next,a);
                continue;
            }
            if(next.size()>=MorphProfile.MAX_SKILLS || next.stream().anyMatch(s->s.skillId().equals(a.id())))continue;
            var used=new HashSet<Integer>();
            for(var skill:next)used.add(skill.boundKeyCode());
            int key=used.size()==1 && used.contains(0)?0:MorphKeyPool.allocateFreeKey(used);
            var expanded=new ArrayList<>(next);
            expanded.add(a.skill(key));
            next=List.copyOf(expanded);
        }
        return next;
    }

    static List<CapturedSkill> withAbility(List<CapturedSkill> existing, Ability a){
        if(a==null || existing.isEmpty() || existing.stream().anyMatch(s->s.skillId().equals(a.id())))return existing;
        var next=new ArrayList<>(existing);
        var used=new HashSet<Integer>();
        for(var s:existing)used.add(s.boundKeyCode());
        // Retain the original species action. Only its default right-click moves to a free slot.
        int key=MorphKeyPool.MOUSE_RIGHT;
        if(used.size()==1 && used.contains(0))key=0;
        else if(used.contains(key)){
            for(int i=0;i<next.size();i++){
                var old=next.get(i);
                if(old.boundKeyCode()!=key)continue;
                int free=MorphKeyPool.allocateFreeKey(used);
                if(old.skillId().startsWith("preset:") && old.kind()==CapturedSkill.SkillKind.PRESET_BOSS)
                    next.set(i,old.withKey(free));
                else key=free;
                break;
            }
        }
        if(next.size()>=MorphProfile.MAX_SKILLS)next.remove(next.size()-1);
        next.add(1,a.skill(key));
        return List.copyOf(next);
    }

    private static Ability action(String id){
        for(var a:ACTIONS)if(a.id().equals(id))return a;
        return null;
    }
    /** Cycle only abilities actually listed for this form. This never starts a server cast. */
    public static TissueCore preview(MorphProfile profile,int cycle){
        int size=0;
        var skills=profile.skills();
        for(var skill:skills)if(skill.skillId().startsWith("organ:") && action(skill.skillId())!=null)size++;
        if(size==0)return null;
        int index=Math.floorMod(cycle,size);
        for(var skill:skills){
            if(!skill.skillId().startsWith("organ:"))continue;
            var a=action(skill.skillId());
            if(a!=null && index--==0)return a.core;
        }
        return null;
    }
    static int cost(CapturedSkill skill){
        for(var a:ACTIONS)if(a.id().equals(skill.skillId()))return a.cost;
        return 0;
    }

    static String bearing(float yaw, Vec3 delta){
        double angle=Math.atan2(-delta.x,delta.z)-Math.toRadians(yaw);
        return new String[]{"正前","右前","右侧","右后","身后","左后","左侧","左前"}[Math.floorMod((int)Math.round(angle*4/Math.PI),8)];
    }

    static LivingEntity scent(ServerPlayer player){
        return player.serverLevel().getEntitiesOfClass(LivingEntity.class,player.getBoundingBox().inflate(24),
                t->MorphSkillExecutor.isValidSkillTarget(player,t) && player.distanceToSqr(t)<=576
                        && !t.isInvisibleTo(player) && player.hasLineOfSight(t))
                .stream().min(Comparator.comparingDouble(t->player.distanceToSqr(t))).orElse(null);
    }

    public static final double DESCENT=.052;
    static boolean canGlide(net.minecraft.world.entity.player.Player p){
        return !p.onGround() && !p.isInWater() && !p.isInLava() && !p.isFallFlying()
                && !p.isPassenger() && !p.getAbilities().flying;
    }
    /** Confirmed body action only. An equipped membrane alone never changes velocity. */
    public static boolean gliding(Mob body,net.minecraft.world.entity.player.Player player){
        if(body==null || !canGlide(player))return false;
        if(body instanceof BlacklightInfectedHost h){
            float t=h.organActionElapsed(0);
            return h.organActionCore()==TissueCore.PATAGIAL_WING && t>=0 && t<40;
        }
        var tag=NativeTissue.snapshot(body).getCompound("OrganAction");
        long t=body.level().getGameTime()-tag.getLong("Started");
        return TissueCore.byId(tag.getString("Core"))==TissueCore.PATAGIAL_WING && t>=0 && t<40;
    }
    static Vec3 steer(Vec3 current,float yaw,double degrees){
        float from=(float)Math.toDegrees(Math.atan2(-current.x,current.z));
        float next=net.minecraft.util.Mth.approachDegrees(from,yaw,(float)degrees);
        return Vec3.directionFromRotation(0,next);
    }
    static boolean swept(net.minecraft.world.phys.AABB target,Vec3 start,Vec3 end,double radius,double height){
        var bounds=new net.minecraft.world.phys.AABB(target.minX-radius,target.minY-height,target.minZ-radius,
                target.maxX+radius,target.maxY+.08,target.maxZ+radius);
        return bounds.contains(start) || bounds.contains(end) || bounds.clip(start,end).isPresent();
    }

    static final class Cast {
        private Ability action;
        private Vec3 direction,previous;
        private long started,last;
        private float charge;
        private LivingEntity tracked;
        boolean active(){return action!=null;}
        boolean committed(){return action==Ability.LEAP || action==Ability.RAM;}

        boolean gliding(){return action==Ability.GLIDE;}

        boolean begin(ServerPlayer player,Mob body,DisguiseIdentity identity,CapturedSkill skill,float charge){
            if(active() || !player.isAlive() || player.isPassenger() || !body.isAlive())return false;
            Ability a=null;
            for(var item:ACTIONS)if(item.id().equals(skill.skillId())){a=item;break;}
            if(a==null || !MorphGrafts.has(identity,a.core))return false;
            var actual=body instanceof BlacklightInfectedHost h?h.knownNativeTissueCore()
                    :TissueCore.byId(NativeTissue.snapshot(body).getString("Core"));
            if(actual!=a.core){
                var genes=body instanceof BlacklightInfectedHost h?h.tissueInheritance():NativeTissue.inheritance(body);
                if(!MorphGrafts.usable(genes.organ(a.core)))return false;
            }
            if(a==Ability.GLIDE && !canGlide(player))return false;
            if((a==Ability.RAM || a==Ability.SPRING) && (!player.onGround() || player.isInWater() || player.isInLava()))return false;
            if(a==Ability.SWIM && !player.isInWater())return false;
            long now=player.level().getGameTime();
            String key="BlacklightOrganReady_"+a.core.id;
            long remaining=player.getPersistentData().getLong(key)-now;
            if(remaining>0 && remaining<=a.cooldown)return false;
            LivingEntity prey=a==Ability.SCENT?scent(player):null;
            if(a==Ability.SCENT && prey==null)return false;
            var state=ModAttachments.getData(player,ModAttachments.PLAYER_STATE);
            if(!state.spendBiomass(a.cost))return false;
            if(player.connection!=null && !(player instanceof net.minecraftforge.common.util.FakePlayer)){
                ModAttachments.syncData(player,ModAttachments.PLAYER_STATE);
            }
            tracked=prey;
            action=a;this.charge=charge;last=started=now;previous=player.position();
            direction=Vec3.directionFromRotation(0,player.getYRot());
            player.getPersistentData().putLong(key,now+a.cooldown);
            present(body,a.core,direction);
            if(a==Ability.SCENT){
                report(player);player.playSound(SoundEvents.WOLF_PANT,.55F,.88F);
            }else if(a==Ability.SWIM){
                var push=player.getLookAngle().normalize().scale(1.02+.3*charge);
                player.setDeltaMovement(player.getDeltaMovement().scale(.32).add(push));player.hurtMarked=true;
                player.serverLevel().sendParticles(ParticleTypes.BUBBLE,player.getX(),player.getY()+.2,player.getZ(),9,.2,.2,.2,.06);
            }else if(a==Ability.SPRING){
                var v=player.getDeltaMovement();
                player.setDeltaMovement(v.x,.64+.18*charge,v.z);player.hurtMarked=true;
            }
            return true;
        }
        private static void present(Mob body,TissueCore core,Vec3 facing){
            if(body instanceof BlacklightInfectedHost h){h.setOrganAction(core,-1,facing);return;}
            var tag=new CompoundTag();
            if(core!=null){
                tag.putString("Core",core.key());tag.putInt("Target",-1);
                tag.putLong("Started",body.level().getGameTime());
                tag.putDouble("X",facing.x);tag.putDouble("Z",facing.z);
            }
            NativeTissue.action(body,tag);
            ModAttachments.syncData(body,ModAttachments.NATIVE_TISSUE);
        }
        private void report(ServerPlayer p){
            Vec3 relative=tracked.position().subtract(p.position());
            String elevation=relative.y>3?" · 上方":relative.y< -3?" · 下方":"";
            p.displayClientMessage(Component.literal("循迹  "+bearing(p.getYRot(),relative)+elevation+"  "
                    +Math.round(relative.length())+" 格  ").append(tracked.getName()),true);
        }
        private void stop(Mob body){
            if(!(body instanceof BlacklightInfectedHost h) || h.organActionCore()==action.core)present(body,null,Vec3.ZERO);
            action=null;tracked=null;
        }
        void tick(ServerPlayer p,Mob body,boolean valid){
            if(!active())return;
            long now=p.level().getGameTime();
            if(!valid || !p.isAlive() || p.isPassenger() || previous.distanceToSqr(p.position())>36 || now<last || now>last+1){
                stop(body);return;
            }
            if(last==now)return;
            last=now;
            int t=(int)(now-started);
            if(action==Ability.SCENT){
                if(t>=28 || !MorphSkillExecutor.isValidSkillTarget(p,tracked) || tracked.level()!=p.level()
                        || p.distanceToSqr(tracked)>576 || tracked.isInvisibleTo(p) || !p.hasLineOfSight(tracked))stop(body);
                else if(t%5==0)report(p);
            }else if(action==Ability.GLIDE){
                if(t>=40 || !canGlide(p)){stop(body);return;}
                var v=p.getDeltaMovement();
                double dy=p.getY()-previous.y;
                if(v.y< -DESCENT || dy< -.14){
                    // The local controller retains steering. Only correct the first drop or a missed packet.
                    if(v.y<0 || dy< -.14)p.setDeltaMovement(v.x,-DESCENT,v.z);
                    if(t==1 || dy< -.20)p.hurtMarked=true;
                }
                p.fallDistance=0;
            }else if(action==Ability.SWIM || action==Ability.SPRING){
                if(t>=10 || (action==Ability.SWIM?!p.isInWater():t>=3 && p.onGround()))stop(body);
            }else{
                boolean ram=action==Ability.RAM;
                int release=ram?6:4;
                if(ram){
                    if(p.isInWater() || p.isInLava() || (t<=release && !p.onGround())){stop(body);return;}
                    direction=steer(direction,p.getYRot(),t<=release?8:4);
                }
                if(t==release){
                    if(ram && wallAhead(p)){brake(p,body);return;}
                    double speed=(ram?1.28:1.15)+.34*charge;
                    p.setDeltaMovement(direction.x*speed,ram?Math.max(0,p.getDeltaMovement().y):.37,direction.z*speed);
                    p.hurtMarked=true;
                    p.serverLevel().playSound(null,p.blockPosition(),ram?SoundEvents.GOAT_RAM_IMPACT:SoundEvents.WOLF_GROWL,SoundSource.PLAYERS,.72F,1.16F);
                }else if(t>release){
                    boolean wall=p.horizontalCollision || ram && wallAhead(p);
                    boolean landed=!ram && t>release+2 && p.onGround();
                    if(wall || strike(p,ram) || landed || t>=release+(ram?8:12)){
                        brake(p,body);
                    }else if(ram && p.onGround()){
                        double speed=(1.28+.34*charge)*(1-.0625*(t-release));
                        p.setDeltaMovement(direction.x*speed,Math.min(0,p.getDeltaMovement().y),direction.z*speed);
                        p.hurtMarked=true;
                    }
                }
            }
            previous=p.position();
        }
        private boolean wallAhead(ServerPlayer p){
            var box=p.getBoundingBox().deflate(.025).expandTowards(direction.scale(.21));
            return p.level().getBlockCollisions(p,box).iterator().hasNext();
        }
        private void brake(ServerPlayer p,Mob body){
            Vec3 v=p.getDeltaMovement();
            p.setDeltaMovement(v.x*.14,v.y,v.z*.14);p.hurtMarked=true;
            p.serverLevel().sendParticles(ParticleTypes.POOF,p.getX(),p.getY()+.1,p.getZ(),6,.24,.055,.24,.035);
            stop(body);
        }
        private boolean strike(ServerPlayer p,boolean ram){
            var area=p.getBoundingBox().expandTowards(previous.subtract(p.position())).expandTowards(direction.scale(.55)).inflate(.12);
            var hit=p.serverLevel().getEntitiesOfClass(LivingEntity.class,area,
                    e->MorphSkillExecutor.isValidSkillTarget(p,e) && e.position().subtract(previous).dot(direction)>=-.15
                            && swept(e.getBoundingBox(),previous,p.position().add(direction.scale(.55)),p.getBbWidth()*.5+.11,p.getBbHeight())
                            && MorphContact.clear(p.serverLevel(),p,p.getEyePosition(),MorphContact.closest(e.getBoundingBox(),p.getEyePosition())))
                    .stream().min(Comparator.comparingDouble(e->e.distanceToSqr(previous))).orElse(null);
            if(hit==null)return false;
            float damage=(float)Math.max(6,p.getAttributeValue(Attributes.ATTACK_DAMAGE))*(1.15F+.55F*charge);
            if(hit.hurt(p.damageSources().playerAttack(p),damage)){
                double push=ram?1.55:.48;
                hit.push(direction.x*push,ram?.35:.18,direction.z*push);
                hit.hurtMarked=true;
            }
            return true;
        }
    }
}
