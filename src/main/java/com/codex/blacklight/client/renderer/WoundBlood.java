package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ShaderPackCompat;
import net.minecraftforge.event.TickEvent.ClientTickEvent;

import com.codex.blacklight.client.animation.VictimModelRoot;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.network.RagdollImpactPayload;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.*;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.*;

/** Blood originates at confirmed wounds, follows the animated/physical part, and collides with blocks.
 * Spray variation is cosmetic. It never chooses cuts, damages entities, or changes world blocks. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class WoundBlood {
    private static final int MAX_EMITTERS=96,MAX_DROPS=768,MAX_SPLATS=256,MAX_SPLATS_PER_TICK=6;
    private static final Deque<Emitter> EMITTERS=new ArrayDeque<>();
    private static final Deque<Drop> DROPS=new ArrayDeque<>();
    private static final Deque<Splat> SPLATS=new ArrayDeque<>();
    private static final BlockPos.MutableBlockPos SCRATCH_POS=new BlockPos.MutableBlockPos();
    private static final Map<LivingEntity,Map<Integer,Frame>> FRAMES=new WeakHashMap<>();
    private static final Map<LivingEntity,Integer> SEVERED=new WeakHashMap<>();
    private record ConsumeMark(long started,int tick) {}
    private static final Map<LivingEntity,ConsumeMark> CONSUME_HITS=new WeakHashMap<>();
    private static final class PressureMark {int sequence,beat;boolean burst;GoddessBubbleRenderer.Shell shell;}
    private static final Map<com.codex.blacklight.entity.EncounterMob,PressureMark> PRESSURE=new WeakHashMap<>();
    private static ClientLevel scene;
    public record Anchor(Vec3 point,Vec3 direction,Vec3 velocity) {}
    private WoundBlood() {}
    static Vec3 rotate(Vec3 point,Quaternionf rotation){
        var p=rotation.transform(new Vector3f((float)point.x,(float)point.y,(float)point.z));return new Vec3(p.x,p.y,p.z);
    }
    private static void reset(){
        var level=Minecraft.getInstance().level;
        if(scene!=level){scene=level;PRESSURE.clear();dropTick=Long.MIN_VALUE;contactDrops=0;splatTick=Long.MIN_VALUE;splatsThisTick=0;EMITTERS.clear();DROPS.clear();SPLATS.clear();FRAMES.clear();SEVERED.clear();CONSUME_HITS.clear();}
    }
    public static void clearClientState(){
        scene=null;PRESSURE.clear();dropTick=Long.MIN_VALUE;contactDrops=0;splatTick=Long.MIN_VALUE;splatsThisTick=0;
        EMITTERS.clear();DROPS.clear();SPLATS.clear();FRAMES.clear();SEVERED.clear();CONSUME_HITS.clear();
    }
    private static long dropTick = Long.MIN_VALUE, splatTick = Long.MIN_VALUE;
    private static int contactDrops, splatsThisTick;

    static void contact(com.codex.blacklight.network.InfectedImpactPayload hit, Vec3 point, Vec3 direction, LivingEntity victim) {
        reset();
        var player = Minecraft.getInstance().player;
        if (scene == null || player == null || victim.isInvisible()) return;
        double d2=com.codex.blacklight.client.SceneDetail.contactDistance(victim.getId(),player.position().distanceToSqr(point));
        if (d2>40*40) return;
        long tick = scene.getGameTime();
        if (dropTick != tick) { dropTick = tick; contactDrops = 0; }
        var flight = BloodFlight.of(hit.strike(), com.codex.blacklight.infection.InfectedAttackStyle.resolve(hit.style()));
        int pressure=InfectedImpactVisuals.pressure();
        int budget=pressure>=70 ? 12 : pressure>=40 ? 20 : pressure>=20 ? 32 : 48;
        float detail=com.codex.blacklight.client.SceneDetail.spray(pressure,d2,
                hit.charged(),com.codex.blacklight.client.PresentationSettings.effects());
        if(!hit.charged())detail*=BattleFrames.secondary(d2);
        int count=Math.min(budget-contactDrops,Math.round((flight.drops*hit.size()+(hit.charged()?2:0))*detail));
        if (count <= 0) return;
        contactDrops += count;
        Vec3 axis = direction.lengthSqr() > 1e-8 ? direction.normalize() : new Vec3(0,1,0);
        Vec3 across = axis.cross(Math.abs(axis.y) < .9 ? new Vec3(0,1,0) : new Vec3(1,0,0)).normalize();
        Vec3 up = across.cross(axis);
        var drift = victim.getDeltaMovement();
        Vec3 inherited = drift.lengthSqr() > 1 ? drift.normalize().scale(.18) : drift.scale(.18);
        var random = net.minecraft.util.RandomSource.create(hit.seed());
        double force = .73 + hit.size() * .46 + (hit.charged() ? .16 : 0);
        for (int i=0;i<count;i++) {
            var velocity = flight.velocity(axis,across,up,inherited,force,random);
            float radius = (.021F + random.nextFloat() * .026F) * (.70F + .48F * hit.size());
            if (DROPS.size() >= MAX_DROPS) DROPS.pollFirst();
            DROPS.add(new Drop(point.add(axis.scale(.012)),velocity,radius,112+random.nextInt(75)));
        }
    }

    private static boolean available(LivingEntity entity){
        var consume=ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
        return com.codex.blacklight.combat.PlayerHitEffects.fleshBody(entity)&&entity.level()==scene&&!entity.isInvisible()&&(!consume.active()||consume.stage()==ConsumeVisual.FLIGHT);
    }
    public static void accept(LivingEntity entity,RagdollImpactPayload hit){
        reset();if(scene==null||!available(entity))return;
        for(var wound:hit.wounds()) {
            var world=entity.position().add(wound.point().yRot((float)Math.toRadians(180-entity.yBodyRot)));
            if(com.codex.blacklight.combat.PlayerHitEffects.metalAt(entity,world)) continue;
            add(entity,wound.region(),wound.point(),wound.direction(),wound.strength(),
                (hit.severMask()&wound.region())!=0?20:hit.sharp()?10:6,false);
        }
        // Generic contact bits identify wounds, not proven amputation. The mesh solver
        // emits stump blood only after its finite cutting surface actually separates skin.
        if(AdaptiveRagdoll.supports(entity))return;
        int newSevers=hit.severMask()&~SEVERED.getOrDefault(entity,0);
        if(newSevers!=0){
            SEVERED.put(entity,hit.severMask());
            for(int bit=1;bit<=16;bit<<=1)if((newSevers&bit)!=0){
                Vec3 joint=joint(entity,bit);Vec3 outward=joint.subtract(new Vec3(0,entity instanceof Pig?.65:.95,0)).normalize();
                if(outward.lengthSqr()<.5)outward=new Vec3(0,1,0);
                add(entity,32,joint,outward,.85F,22,true);
                add(entity,bit,joint,outward.scale(-1),.65F,18,true);
            }
            if((newSevers&32)!=0)for(var plane:hit.planes())add(entity,32,plane.point(),plane.normal(),.8F,22,true);
        }
    }
    /** The brief outward spray shares the charge centre and momentum of the rupturing rig. */
    static void quillBurst(LivingEntity host,Vec3 mark,Vec3 inside,double kick) {
        reset();
        if(scene==null || !available(host))return;
        long tick=scene.getGameTime();
        if(dropTick!=tick){dropTick=tick;contactDrops=0;}
        int count=Math.min(13,48-contactDrops);
        var random=net.minecraft.util.RandomSource.create(host.getId()*71L+tick);
        for(int i=0;i<count;i++){
            double y=1-2*(i+.5)/count;
            double angle=i*2.399963+host.getId(),r=Math.sqrt(1-y*y);
            var normal=new Vec3(Math.cos(angle)*r,y,Math.sin(angle)*r);
            var start=inside.lerp(mark,.45).add(normal.scale(host.getBbWidth()*.22));
            var velocity=normal.scale(kick*(.36+.40*random.nextDouble())).add(0,.10,0);
            if(DROPS.size()>=MAX_DROPS)DROPS.pollFirst();
            DROPS.add(new Drop(start,velocity,.025F+.031F*random.nextFloat(),120+random.nextInt(66)));
        }
        contactDrops+=count;
    }
    static void hookTear(LivingEntity entity,Vec3 point,Vec3 tangent){
        reset();
        if(scene==null || !available(entity) || com.codex.blacklight.combat.PlayerHitEffects.metalAt(entity,point))return;
        var sound=com.codex.blacklight.registry.ModInfectedSounds.event(com.codex.blacklight.infection.InfectedSoundCue.TEAR);
        scene.playLocalSound(point.x,point.y,point.z,sound,net.minecraft.sounds.SoundSource.NEUTRAL,.68F,1.15F,false);
        var mist=new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.43F,.015F,.028F),.57F);
        for(int i=0;i<6;i++){
            var v=tangent.scale(.04+i*.012).add((scene.random.nextDouble()-.5)*.07,
                    (scene.random.nextDouble()-.5)*.07,(scene.random.nextDouble()-.5)*.07);
            scene.addParticle(mist,point.x+v.x,point.y+v.y,point.z+v.z,v.x,v.y,v.z);
        }
    }
    static void meshCut(LivingEntity entity,int region,Vec3 point,Vec3 normal){
        reset();if(scene==null||!available(entity))return;
        add(entity,region,point.add(normal.scale(.015)),normal,.8F,22,true);
        add(entity,region,point.add(normal.scale(-.015)),normal.scale(-1),.8F,22,true);
    }
    static void meshSection(LivingEntity entity,int region,String key){
        reset();if(scene==null||entity.level()!=scene||entity.isInvisible()||!com.codex.blacklight.combat.PlayerHitEffects.fleshBody(entity))return;
        for(int side:new int[]{-1,1}){
            if(EMITTERS.size()>=MAX_EMITTERS)EMITTERS.pollFirst();
            var emitter=new Emitter(entity,region,Vec3.ZERO,Vec3.ZERO,.8F,22,true,scene.getGameTime());
            emitter.sectionKey=key;emitter.sectionSide=side;EMITTERS.add(emitter);
        }
    }
    private static void add(LivingEntity e,int region,Vec3 point,Vec3 direction,float strength,int lifetime,boolean stump){
        if(EMITTERS.size()>=MAX_EMITTERS)EMITTERS.pollFirst();
        EMITTERS.add(new Emitter(e,region,point,direction,strength,lifetime,stump,scene.getGameTime()));
        FRAMES.computeIfAbsent(e,k->new HashMap<>());
    }
    private static Vec3 joint(LivingEntity e,int bit){
        if(e instanceof Pig)return switch(bit){
            case 1->new Vec3(0,.751,-.375);case 2->new Vec3(.1875,.376,-.3125);case 4->new Vec3(-.1875,.376,-.3125);
            case 8->new Vec3(.1875,.376,.4375);default->new Vec3(-.1875,.376,.4375);};
        return switch(bit){case 1->new Vec3(0,1.501,0);case 2->new Vec3(.3125,1.376,0);case 4->new Vec3(-.3125,1.376,0);
            case 8->new Vec3(.125,.751,0);default->new Vec3(-.125,.751,0);};
    }
    private record Frame(Vec3 pivot,Vec3 bindPivot,Quaternionf rotation,Quaternionf inverseBind,long tick){
        Anchor sample(Vec3 point,Vec3 direction,Vec3 velocity){
            Vec3 local=rotate(new Vec3(-point.x,1.501-point.y,point.z).subtract(bindPivot),inverseBind);
            Vec3 normal=rotate(new Vec3(-direction.x,-direction.y,direction.z),inverseBind);
            return new Anchor(pivot.add(rotate(local,rotation)),rotate(normal,rotation),velocity);
        }
    }
    /** After animation/physical posing and before shared model visibility is changed. */
    static void capturePose(EntityModel<?> model,LivingEntity e,float partial){
        var frames=FRAMES.get(e);if(frames==null)return;
        if(model instanceof HumanoidModel<?> h){
            bind(frames,e,32,h.body,partial);bind(frames,e,1,h.head,partial);bind(frames,e,2,h.rightArm,partial);
            bind(frames,e,4,h.leftArm,partial);bind(frames,e,8,h.rightLeg,partial);bind(frames,e,16,h.leftLeg,partial);
        }else if(model instanceof PigModel<?> &&model instanceof VictimModelRoot root){
            var r=root.blacklight$victimRoot();String[] names={"body","head","right_front_leg","left_front_leg","right_hind_leg","left_hind_leg"};int[] bits={32,1,2,4,8,16};
            for(int i=0;i<bits.length;i++)bind(frames,e,bits[i],r.getChild(names[i]),partial);
        }
    }
    private static void bind(Map<Integer,Frame> frames,LivingEntity e,int region,ModelPart part,float partial){
        var initial=part.getInitialPose();
        var frame=com.codex.blacklight.client.animation.RagdollDrive.frame(e,partial);
        Vec3 pivot=com.codex.blacklight.client.animation.RagdollDrive.transform(frame,new Vec3(-part.x/16,1.501-part.y/16,part.z/16));
        frames.put(region,new Frame(pivot,new Vec3(initial.x/16,initial.y/16,initial.z/16),
                frame.getUnnormalizedRotation(new Quaternionf()).normalize().rotateZ((float)Math.PI).rotateZYX(part.zRot,part.yRot,part.xRot),
                new Quaternionf().rotationZYX(initial.zRot,initial.yRot,initial.xRot).conjugate(),e.level().getGameTime()));
    }
    private static List<Anchor> anchors(Emitter emitter){
        var e=emitter.entity;
        if(emitter.sectionKey!=null)return AdaptiveRagdoll.sectionAnchors(e,emitter.region,emitter.sectionKey,emitter.sectionSide);
        if(emitter.consumeStarted!=Long.MIN_VALUE){
            Vec3 point=emitter.fromMesh?AdaptiveRagdoll.consumeWound(e,1):null;
            if(point==null)point=com.codex.blacklight.client.animation.RagdollDrive.contact(e,emitter.region,1);
            return List.of(new Anchor(point,emitter.direction,e.getDeltaMovement()));
        }
        var adaptive=AdaptiveRagdoll.woundAnchors(e,emitter.point,emitter.direction);if(!adaptive.isEmpty())return adaptive;
        var pig=PigRagdoll.woundAnchors(e,emitter.region,emitter.point,emitter.direction);if(!pig.isEmpty())return pig;
        var detached=DismemberVisuals.woundAnchor(e,emitter.region,emitter.point,emitter.direction);if(detached!=null)return List.of(detached);
        var frames=FRAMES.get(e);var frame=frames==null?null:frames.get(emitter.region);
        if(frame!=null&&scene.getGameTime()-frame.tick<=2)return List.of(frame.sample(emitter.point,emitter.direction,e.getDeltaMovement()));
        if(e.isRemoved())return List.of();
        float angle=(float)Math.toRadians(180-e.yBodyRot);
        return List.of(new Anchor(e.position().add(emitter.point.yRot(angle)),emitter.direction.yRot(angle),e.getDeltaMovement()));
    }
    private static final class Emitter {
        final LivingEntity entity;final int region,lifetime;final Vec3 point,direction;final float strength;final boolean stump;final long started;
        boolean fromMesh;
        boolean emitted;long consumeStarted=Long.MIN_VALUE;String sectionKey;int sectionSide;
        Emitter(LivingEntity entity,int region,Vec3 point,Vec3 direction,float strength,int lifetime,boolean stump,long started){
            this.entity=entity;this.region=region;this.point=point;this.direction=direction;this.strength=strength;this.lifetime=lifetime;this.stump=stump;this.started=started;
        }
        void tick(){
            int age=(int)(scene.getGameTime()-started);if(emitted&&age>5&&(age&1)!=0)return;
            float decay=1-age/(float)lifetime;
            // The very short blunt wound already has a weapon-shaped contact spray.
            // Only a few secondary drops need to survive long enough to hit terrain.
            int initialDrops=stump?5:lifetime<=6?2:8;
            int count=emitted?(stump?2:1):initialDrops;
            for(var anchor:anchors(this)){
                var random=scene.random;Vec3 normal=anchor.direction.normalize();
                Vec3 tangent=normal.cross(Math.abs(normal.y)<.85?new Vec3(0,1,0):new Vec3(1,0,0)).normalize(),up=normal.cross(tangent);
                for(int i=0;i<count;i++){
                    double side=random.nextGaussian()*(emitted?.12:.3),vertical=random.nextGaussian()*.18;
                    Vec3 direction=normal.add(tangent.scale(side)).add(up.scale(vertical)).normalize();
                    double speed=(.12+random.nextDouble()*.26)*strength*(.25+.75*decay);
                    if(stump)speed*=.7+.3*Math.sin(age*1.4);
                    Vec3 velocity=direction.scale(speed).add(anchor.velocity.scale(.3)).add(0,.025*decay,0);
                    if(velocity.lengthSqr()>1)velocity=velocity.normalize();
                    if(DROPS.size()>=MAX_DROPS)DROPS.pollFirst();
                    DROPS.add(new Drop(anchor.point.add(direction.scale(.012)),velocity,(float)(.009+random.nextDouble()*.019)*Math.min(1.4F,strength),random.nextInt(55)+125));
                }
            }
            emitted=true;
        }
    }
    /** The synchronized receiver phase authorizes the effect; the rendered body owns its position. */
    static void blunt(LivingEntity e,Vec3 impact,Vec3 outward){
        reset();
        if(scene==null||e.level()!=scene||e.isInvisible())return;
        for(int i=0;i<7;i++){
            var random=scene.random;
            Vec3 velocity=outward.add(random.nextGaussian()*.25,random.nextDouble()*.25,random.nextGaussian()*.25)
                    .normalize().scale(.10+random.nextDouble()*.15);
            if(DROPS.size()>=MAX_DROPS)DROPS.pollFirst();
            DROPS.add(new Drop(impact,velocity,.018F,125+random.nextInt(50)));
        }
    }
    static void rupture(LivingEntity e,int region,Vec3 impact,Vec3 direction,boolean crush){
        reset();if(scene==null || e.level()!=scene || e.isInvisible())return;
        var visual=ModAttachments.peekData(e,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
        int count=crush?5:2;
        for(int i=0;i<count;i++){
            double angle=i*2.39996+e.getId();
            Vec3 jet=crush?new Vec3(Math.cos(angle),.25+i*.10,Math.sin(angle)).normalize():i==0?direction:direction.scale(-1);
            if(EMITTERS.size()>=MAX_EMITTERS)EMITTERS.pollFirst();
            var emitter=new Emitter(e,region,Vec3.ZERO,jet,crush?1.25F:1.65F,crush?6:15,true,scene.getGameTime());
            emitter.consumeStarted=visual.started();emitter.fromMesh=true;EMITTERS.add(emitter);
        }
        var dust=new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.43F,.025F,.054F),.85F);
        for(int i=0;i<(crush?18:9);i++){
            var random=scene.random;Vec3 spray=new Vec3(random.nextGaussian(),.22+random.nextDouble()*.6,random.nextGaussian()).normalize();
            if(!crush)spray=spray.scale(.45).add(direction).normalize();
            Vec3 pos=impact.add(spray.scale(random.nextDouble()*.22));
            scene.addParticle(dust,pos.x,pos.y,pos.z,spray.x*.09,spray.y*.10,spray.z*.09);
        }
    }
    private static void consumeHits(){
        var bosses=com.codex.blacklight.client.ClientEntityTracker.encounterMobs(scene);
        var activeConsumes=com.codex.blacklight.client.ClientCarryPlacement.activeConsumes();
        if(bosses.isEmpty()&&activeConsumes.isEmpty()){CONSUME_HITS.clear();return;}
        var active=Collections.newSetFromMap(new IdentityHashMap<LivingEntity,Boolean>());
        var player=Minecraft.getInstance().player;if(player==null)return;
        for(var boss:bosses)if(boss.greeneOutbreak())compression(boss);
        for(var e:activeConsumes){
            if(!com.codex.blacklight.combat.PlayerHitEffects.fleshBody(e)||e.isInvisible()||e.distanceToSqr(player)>64*64)continue;
            var visual=ModAttachments.peekData(e,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
            if(!visual.consuming()||com.codex.blacklight.combat.ConsumeSequence.mountedStage(visual.stage()))continue;
            active.add(e);int elapsed=(int)(scene.getGameTime()-visual.started());
            var old=CONSUME_HITS.put(e,new ConsumeMark(visual.started(),elapsed));
            int previous=old!=null&&old.started==visual.started()?old.tick:elapsed-1;
            var phase=ConsumeFracture.phase(e,1);
            // Sharp absorption emits from confirmed mesh caps. An event alone
            // must not create an unrelated body-center spray when the blade misses.
            if(AdaptiveRagdoll.active(e) && (phase.style()==ConsumeFracture.Style.SEVER || ConsumeTrauma.applies(phase.form(),visual.variant())))continue;
            var profile=com.codex.blacklight.combat.ConsumeReceiverScene.profile(phase.form(),false,visual.variant());
            int fallback=Math.round(visual.duration()*com.codex.blacklight.combat.ConsumeSequence.contact(phase.form(),false))-1;
            boolean impact=false;
            for(int t=Math.max(previous+1,elapsed-4);t<=elapsed;t++)if(profile!=null?profile.impactAt(t):t==fallback){impact=true;break;}
            if(!impact)continue;
            int region=switch(phase.style()){case HEAD_CRUSH,HEAD_IMPACT->1;case RIP->2;default->32;};
            Vec3 point=com.codex.blacklight.client.animation.RagdollDrive.contact(e,region,1);
            var owner=scene.getEntity(visual.consumerId());
            Vec3 direction=owner==null?new Vec3(0,1,0):point.subtract(owner.position().add(0,owner.getBbHeight()*.6,0)).add(0,.2,0).normalize();
            if(direction.lengthSqr()<.5)direction=new Vec3(0,1,0);
            if(EMITTERS.size()>=MAX_EMITTERS)EMITTERS.pollFirst();
            int duration=switch(phase.style()) {
                case ARM_RIP,RIP,SEVER -> 16;
                case HEAD_CRUSH,CRUSH -> 10;
                default -> 7;
            };
            float force=switch(phase.style()) {
                case HEAD_CRUSH,CRUSH -> 1.38F;
                case ARM_RIP,RIP -> 1.15F;
                case COIL,CHEST_ABSORB -> .58F;
                default -> .92F;
            };
            if (phase.style()==ConsumeFracture.Style.CHEST_ABSORB && owner!=null)
                direction=owner.getBoundingBox().getCenter().subtract(point).normalize();
            var emitter=new Emitter(e,region,Vec3.ZERO,direction,force,duration,
                    phase.style()!=ConsumeFracture.Style.CHEST_ABSORB,scene.getGameTime());
            emitter.consumeStarted=visual.started();EMITTERS.add(emitter);
        }
        CONSUME_HITS.keySet().removeIf(e->!active.contains(e));
    }
    private static boolean available(Emitter emitter){
        if(emitter.sectionKey!=null)return emitter.entity.level()==scene&&!emitter.entity.isInvisible();
        if(emitter.consumeStarted==Long.MIN_VALUE)return available(emitter.entity);
        var e=emitter.entity;var visual=ModAttachments.peekData(e,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
        return e.level()==scene&&!e.isInvisible()&&!e.isRemoved()&&visual.consuming()&&visual.started()==emitter.consumeStarted;
    }
    /** Both near players and observers use the server's cast and damage receipt. No health is changed here. */
    private static void compression(com.codex.blacklight.entity.EncounterMob boss){
        var attack=boss.goddess.attacks;
        if(!boss.goddess.active() || attack.move()!=com.codex.blacklight.combat.GoddessAttacks.Move.VACUOLE || !attack.caught()){
            PRESSURE.remove(boss);return;
        }
        var uuid=attack.victim();
        var target=uuid==null?null:scene.getPlayerByUUID(uuid);
        if(target==null || target.isInvisible() || Minecraft.getInstance().player.distanceToSqr(target)>64*64)return;
        int age=(int)attack.age(0);
        if(age<39||age>=62)return;
        var mark=PRESSURE.computeIfAbsent(boss,b->new PressureMark());
        if(mark.sequence!=attack.sequence()){mark.sequence=attack.sequence();mark.beat=0;mark.burst=false;}
        mark.shell=GoddessBubbleRenderer.shape(boss,0);
        int beat=age<42?0:age<46?1:age<49?2:3;
        boolean burst=attack.bled() && !mark.burst;
        if(!burst && (beat<=mark.beat || age>=52))return;
        mark.beat=beat;mark.burst|=burst;
        var pose=com.codex.blacklight.client.animation.GoddessPressurePose.sample(attack,0);
        var chest=com.codex.blacklight.client.animation.GoddessPressurePose.contact(target,pose,"Chest",attack.captureYaw(),0);
        var left=com.codex.blacklight.client.animation.GoddessPressurePose.contact(target,pose,"Arm_L",attack.captureYaw(),0);
        var right=com.codex.blacklight.client.animation.GoddessPressurePose.contact(target,pose,"Arm_R",attack.captureYaw(),0);
        var lateral=right.subtract(left).normalize();
        var front=lateral.cross(new Vec3(0,1,0)).normalize().scale(-1);
        var random=net.minecraft.util.RandomSource.create(boss.getId()*37L+mark.sequence*73L+beat);
        int count=burst?22:3;
        for(int i=0;i<count;i++){
            boolean shoulder=(i&1)==0;
            var normal=(shoulder?lateral.scale(-1):lateral).add(front.scale(.45+random.nextDouble()*.6)).normalize();
            var point=(shoulder?left:chest.add(lateral.scale(.17))).add(normal.scale(.08)).add(0,random.nextDouble()*.13-.065,0);
            var speed=burst?.24+.21*random.nextDouble():.032+.047*random.nextDouble();
            var velocity=normal.scale(speed).add((random.nextDouble()-.5)*speed*.85,
                    burst?(random.nextDouble()-.18)*.32:-.008,(random.nextDouble()-.5)*speed*.85);
            var drop=new Drop(point,velocity,(burst?.030F:.023F)+.023F*random.nextFloat(),127+random.nextInt(69));
            drop.pressure=boss;drop.cast=mark.sequence;
            if(DROPS.size()>=MAX_DROPS)DROPS.pollFirst();
            DROPS.add(drop);
        }
    }
    private static final class Drop {
        com.codex.blacklight.entity.EncounterMob pressure;
        int cast;boolean sliding;
        Vec3 pos,old,velocity;final float radius;final int red;int age;
        Drop(Vec3 point,Vec3 velocity,float radius,int red){pos=old=point;this.velocity=velocity;this.radius=radius;this.red=red;}
        boolean tick(){
            old=pos;age++;
            SCRATCH_POS.set(net.minecraft.util.Mth.floor(pos.x),net.minecraft.util.Mth.floor(pos.y),net.minecraft.util.Mth.floor(pos.z));
            if(age>32||!scene.hasChunkAt(SCRATCH_POS))return false;
            boolean water=!scene.getFluidState(SCRATCH_POS).isEmpty();
            velocity=velocity.scale(water?.65:.97).add(0,water?-.004:-.033,0);
            if(pressure!=null){
                var mark=PRESSURE.get(pressure);
                if(mark==null||mark.sequence!=cast||mark.shell.rupture()>.4F||pressure.isRemoved()){
                    pressure=null;sliding=false;
                }else{
                    var next=pos.add(velocity);
                    var skin=mark.shell.inside(next);
                    if(next.distanceToSqr(skin)>.000005 || sliding){
                        // Stay on the inner film, slip down tangentially, fall free when the film tears.
                        var radial=skin.subtract(mark.shell.center()).normalize();
                        var tangent=new Vec3(0,-.051,0).add(radial.scale(.051*radial.y));
                        Vec3 trial=skin.add(tangent);
                        if(sliding)trial=trial.add(radial.scale(.075));
                        var to=mark.shell.inside(trial);
                        velocity=to.subtract(pos);sliding=true;
                    }
                }
            }
            var hit=scene.clip(new ClipContext(pos,pos.add(velocity),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,(net.minecraft.world.entity.Entity)null));
            if(hit.getType()==HitResult.Type.BLOCK){
                if(!water&&velocity.lengthSqr()>.0003)splat(hit,radius*(2.8F+(float)Math.min(2,velocity.length()*5)),red,velocity);
                return false;
            }
            pos=pos.add(velocity);return !water||age<12;
        }
        void render(VertexConsumer out,PoseStack stack,Vec3 camera,float partial){
            Vec3 point=old.lerp(pos,partial),normal=camera.subtract(point).normalize();
            Vec3 axis=velocity.lengthSqr()>.0001?velocity.normalize():new Vec3(0,1,0);
            Vec3 across=axis.cross(normal).normalize().scale(radius);if(across.lengthSqr()<1e-8)return;
            Vec3 along=axis.scale(net.minecraft.util.Mth.clamp(velocity.length()*.42,radius,radius*7));
            Vec3 front=point.add(along).subtract(camera),back=point.subtract(along).subtract(camera);
            int light=LevelRenderer.getLightColor(scene,SCRATCH_POS.set(net.minecraft.util.Mth.floor(point.x),net.minecraft.util.Mth.floor(point.y),net.minecraft.util.Mth.floor(point.z)));int alpha=(int)(230*Math.min(1,(32-age)/7F));
            // A pointed trailing end and rounded leading edge keep close droplets
            // readable against the sky even when their velocity is nearly horizontal.
            var shoulder=point.subtract(camera).add(along.scale(.42));
            var left=shoulder.subtract(across);var right=shoulder.add(across);
            vertex(out,stack,back,normal,red,alpha/2,light);vertex(out,stack,left,normal,red,alpha,light);
            vertex(out,stack,right,normal,red,alpha,light);vertex(out,stack,back,normal,red,alpha/2,light);
            vertex(out,stack,left,normal,red,alpha,light);vertex(out,stack,front.subtract(across.scale(.42)),normal,red,alpha,light);
            vertex(out,stack,front.add(across.scale(.42)),normal,red,alpha,light);vertex(out,stack,right,normal,red,alpha,light);
        }
    }
    private record Splat(Vec3 center,Vec3 normal,List<Vec3> rim,BlockPos block,net.minecraft.world.level.block.state.BlockState state,int red,int light,long started) {}
    private static void splat(BlockHitResult hit,float radius,int red,Vec3 velocity){
        long gameTick=scene.getGameTime();
        if(splatTick!=gameTick){splatTick=gameTick;splatsThisTick=0;}
        var camera=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if(splatsThisTick>=Math.round(MAX_SPLATS_PER_TICK*BattleFrames.secondary(camera.distanceToSqr(hit.getLocation()))))return;
        splatsThisTick++;
        Vec3 normal=Vec3.atLowerCornerOf(hit.getDirection().getNormal()),center=hit.getLocation().add(normal.scale(.0025));
        Vec3 x=normal.cross(Math.abs(normal.y)<.85?new Vec3(0,1,0):new Vec3(1,0,0)).normalize(),y=normal.cross(x);
        Vec3 stretch=BloodFlight.surfaceStretch(velocity,normal);
        var rim=new ArrayList<Vec3>();double phase=scene.random.nextDouble()*Math.PI*2;
        for(int i=0;i<8;i++){
            double angle=phase+i*Math.PI/4,length=radius*(.55+scene.random.nextDouble()*.45);
            Vec3 radial=x.scale(Math.cos(angle)).add(y.scale(Math.sin(angle)));
            Vec3 offset=radial.add(stretch.scale(Math.max(0,radial.dot(stretch.normalize())))).scale(length);
            // Validate each edge against this exact collision face; splashes cannot hang across a stair/ledge.
            for(int shrink=0;shrink<5;shrink++){
                Vec3 point=center.add(offset);var support=scene.clip(new ClipContext(point.add(normal.scale(.035)),point.subtract(normal.scale(.07)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,(net.minecraft.world.entity.Entity)null));
                if(support.getType()==HitResult.Type.BLOCK&&support.getBlockPos().equals(hit.getBlockPos())&&support.getDirection()==hit.getDirection())break;
                offset=shrink==4?Vec3.ZERO:offset.scale(.45);
            }
            rim.add(offset);
        }
        if(SPLATS.size()>=MAX_SPLATS)SPLATS.pollFirst();
        int light=LevelRenderer.getLightColor(scene,SCRATCH_POS.set(net.minecraft.util.Mth.floor(center.x),net.minecraft.util.Mth.floor(center.y),net.minecraft.util.Mth.floor(center.z)));
        SPLATS.add(new Splat(center,normal,List.copyOf(rim),hit.getBlockPos(),scene.getBlockState(hit.getBlockPos()),red,light,gameTick));
    }
    private static void vertex(VertexConsumer out,PoseStack stack,Vec3 point,Vec3 normal,int red,int alpha,int light){
        int argb=(net.minecraft.util.Mth.clamp(alpha,0,255)<<24)|(red<<16)|0x0910;
        ConsumedMobVisuals.vertex(stack,out,light,point,normal,argb,.5F,.5F);
    }
    @SubscribeEvent public static void tick(ClientTickEvent event){if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        reset();var mc=Minecraft.getInstance();if(scene==null||mc.isPaused())return;long now=scene.getGameTime();
        consumeHits();
        EMITTERS.removeIf(e->!available(e)||now-e.started>=e.lifetime||mc.player==null||mc.player.distanceToSqr(e.entity)>64*64);
        for(var e:EMITTERS)e.tick();
        DROPS.removeIf(d->!d.tick()||mc.player==null||mc.player.position().distanceToSqr(d.pos)>64*64);
        SPLATS.removeIf(s->now-s.started>160||scene.getBlockState(s.block)!=s.state||mc.player==null||mc.player.position().distanceToSqr(s.center)>64*64);
        if (FRAMES.isEmpty()) return;
        if (EMITTERS.isEmpty()) { FRAMES.clear(); return; }
        var tracked=Collections.newSetFromMap(new IdentityHashMap<LivingEntity,Boolean>());for(var e:EMITTERS)tracked.add(e.entity);
        FRAMES.keySet().removeIf(e->!tracked.contains(e));
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(!ShaderPackCompat.entityEffectPass(event)||scene==null||scene!=Minecraft.getInstance().level||(DROPS.isEmpty()&&SPLATS.isEmpty()))return;
        var buffers=ShaderPackCompat.buffers();
        var type=RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);
        var out=buffers.getBuffer(type);
        var camera=event.getCamera().getPosition();var stack=event.getPoseStack();float partial=event.getPartialTick();
        try(var batch=ShaderQuads.beginModel(out)) {
            for(var d:DROPS)d.render(out,stack,camera,partial);
            for(var s:SPLATS){
                float age=(scene.getGameTime()-s.started)+partial;float fade=Math.min(1,(160-age)/35F),growth=.65F+.35F*Math.min(1,age/4);
                int light=s.light;
                double x=s.center.x-camera.x, y=s.center.y-camera.y, z=s.center.z-camera.z;
                int red=(int)(s.red*(1-Math.min(.45,age/220)));int alpha=(int)(210*fade);
                boolean far=x*x+y*y+z*z>18*18;
                boolean simple=far && BattleFrames.busy();
                int step=far && (simple || BattleFrames.pressure()>0) ? 2 : 1;
                if (batch!=null) {
                    int color=(net.minecraft.util.Mth.clamp(alpha,0,255)<<24)|(red<<16)|0x0910;
                    batch.imprint(stack.last(),x,y,z,s.normal,s.rim,growth,color,light,simple,step);
                    continue;
                }
                Vec3 center=new Vec3(x,y,z);
                if(simple){
                    // Four opposite, collision-tested points preserve the stretch and face.
                    for(int i=0;i<8;i+=2)vertex(out,stack,center.add(s.rim.get(i).scale(growth)),s.normal,red,alpha,light);
                    continue;
                }
                // C-A-B and C-B-D share a diagonal. The quad index order draws both original
                // fan triangles without repeating their center or emitting degenerate triangles.
                for(int i=0;i<s.rim.size();i+=2*step){
                    vertex(out,stack,center,s.normal,red,alpha,light);
                    for(int edge=0;edge<3;edge++){
                        Vec3 radial=s.rim.get((i+edge*step)%s.rim.size());
                        vertex(out,stack,center.add(radial.scale(growth)),s.normal,red,alpha,light);
                    }
                }
            }
        } finally {
            buffers.endBatch(type);
        }
    }
}
