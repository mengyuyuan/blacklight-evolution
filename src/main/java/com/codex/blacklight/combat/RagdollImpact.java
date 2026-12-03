package com.codex.blacklight.combat;

import com.codex.blacklight.network.RagdollImpactPayload;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import com.codex.blacklight.forge.PacketDistributor;

/** Only call after accepted damage, accepted control, or an actual throw release. */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid="blacklight")
public final class RagdollImpact {
    public static final net.minecraft.tags.TagKey<net.minecraft.world.entity.EntityType<?>> DISABLED=
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ENTITY_TYPE,
                    new net.minecraft.resources.ResourceLocation("blacklight","ragdoll_disabled"));
    private RagdollImpact() {}
    public static boolean supportedBody(LivingEntity v){
        return !(v instanceof Player) && !v.getType().is(DISABLED) && Float.isFinite(v.getBbWidth()+v.getBbHeight())
                && v.getBbWidth()>0 && v.getBbHeight()>0 && v.getBbWidth()<=64 && v.getBbHeight()<=64;
    }
    /** Dedicated rigs have fixed adult anatomy; every other model uses its rendered skeleton. */
    public static boolean legacyBody(LivingEntity v){
        return !v.isBaby()&&!v.isPassenger()&&!v.isSleeping()&&Math.abs(v.getScale()-1)<.01
                &&v.getBbWidth()<=1.2F&&v.getBbHeight()<=2.8F && (v instanceof net.minecraft.world.entity.monster.Zombie
                ||v instanceof net.minecraft.world.entity.monster.AbstractSkeleton
                ||v instanceof net.minecraft.world.entity.monster.piglin.AbstractPiglin
                ||v instanceof com.codex.blacklight.entity.MilitarySoldier
                ||v instanceof com.codex.blacklight.entity.BlacklightCommonInfected
                ||v instanceof net.minecraft.world.entity.animal.Pig);
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void edgedDamage(com.codex.blacklight.combat.ForgeDamageEvent.Post event){
        if(event.getNewDamage()<=0 || !(event.getSource().getDirectEntity() instanceof net.minecraft.server.level.ServerPlayer player)
                || com.codex.blacklight.mode.PrototypeModeSystem.isActive(player))return;
        var item=player.getMainHandItem();
        var victim=event.getEntity();
        if(!supportedBody(victim))return;
        if(item.isEmpty()&&event.getSource().is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK)){
            var direction=player.getLookAngle();
            var contact=WeaponCutContact.impact(player,victim,direction);
            if(AnimatedHurtBody.of(victim)==null)
                PlayerHitEffects.emit(player,victim,com.codex.blacklight.infection.InfectedAttackStyle.CRUSH,.48F,contact,FleshStrike.FIST,false);
            if(victim.isDeadOrDying()&&!CombatTargeting.anchoredBody(victim))
                send(victim,FatalWeaponImpact.FIST.motion,60,false,FatalWeaponImpact.FIST.launch(victim.getDeltaMovement(),direction,1,false,false),contact);
            return;
        }
        if(!item.is(net.minecraft.tags.ItemTags.SWORDS)&&!item.is(net.minecraft.tags.ItemTags.AXES))return;
        var cut=WeaponCutContact.ordinary(player,victim);
        if(cut.contacts().isEmpty())cut=WeaponCutContact.impact(player,victim,player.getLookAngle());
        WeaponDismemberment.weapon(victim,cut);
        var profile=new ImpactProfile(HitReaction.STAGGER,ImpactProfile.RIGHT,8,.1,0,false);
        ImpactControl.begin(victim,profile,player.getYRot());
        send(victim,ImpactProfile.RIGHT,victim.isDeadOrDying()?60:8,true,
                victim.getDeltaMovement().add(player.getLookAngle().scale(.18)),cut);
    }
    public static void send(LivingEntity victim, int motion, int ticks, boolean sharp, Vec3 velocity) {
        send(victim,motion,ticks,sharp,velocity,WeaponCutContact.Report.NONE);
    }
    public static void send(LivingEntity victim, int motion, int ticks, boolean sharp, Vec3 velocity,WeaponCutContact.Report cut) {
        send(victim,motion,ticks,sharp,velocity,cut,false,cut);
    }
    /** Dead entities leave the server movement hold; their captured body still shares the contact pause. */
    public static void send(LivingEntity victim,int motion,int ticks,boolean sharp,Vec3 velocity,WeaponCutContact.Report cut,int corpseFreeze){
        send(victim,motion,ticks,sharp,velocity,cut,false,cut,corpseFreeze);
    }
    /** A later edge of the same accepted strike adds a wound/cut, not another launch. */
    public static void refine(LivingEntity victim,int motion,int ticks,WeaponCutContact.Report cut,WeaponCutContact.Report wounds){
        send(victim,motion,ticks,true,Vec3.ZERO,cut,true,wounds);
    }
    private static void send(LivingEntity victim,int motion,int ticks,boolean sharp,Vec3 velocity,WeaponCutContact.Report cut,boolean refinement,WeaponCutContact.Report woundContacts){
        send(victim,motion,ticks,sharp,velocity,cut,refinement,woundContacts,0);
    }

    private static void send(LivingEntity victim,int motion,int ticks,boolean sharp,Vec3 velocity,WeaponCutContact.Report cut,boolean refinement,WeaponCutContact.Report woundContacts,int corpseFreeze){
        if(victim.level().isClientSide || victim.isRemoved() || !ModAttachments.available(victim) || !supportedBody(victim) || victim instanceof Player
                || victim.isInvisible())return;
        var capture=com.codex.blacklight.registry.ModAttachments.getData(victim, ModAttachments.CONSUME_VISUAL);
        if(capture.active() && capture.stage()!=ConsumeVisual.FLIGHT)return;
        boolean nativePose=NativeBossBodyControl.ownsPose(victim);
        if(nativePose){ticks=Math.min(ticks,8);velocity=Vec3.ZERO;}
        if(!Double.isFinite(velocity.lengthSqr()))return;
        if(velocity.lengthSqr()>9)velocity=velocity.normalize().scale(3);
        if(!refinement&&FlyerPhysics.ownsLive(victim)){
            var flyer=(com.codex.blacklight.entity.EncounterMob)victim;
            if(ticks>=12||flyer.flyerPhysics().active())flyer.flyerPhysics().impact(velocity,
                    cut.contacts().isEmpty()?flyer.incomingPoint():cut.contacts().get(0).point(),ticks,
                    HitStop.ragdollFreezeTicks(false,false,HitStop.remainingTicks(victim),0));
        }
        var impulses=new java.util.ArrayList<RagdollImpactPayload.CutImpulse>();
        int mask=nativePose?0:(com.codex.blacklight.registry.ModAttachments.getData(victim, ModAttachments.DISMEMBER)&WeaponDismemberment.ALL);
        for(int bit=1;bit<=32;bit<<=1){
            // Every confirmed contact drives its struck joint, including non-lethal hits.
            // Separation remains governed independently by the server's dismember mask.
            Vec3 travel=Vec3.ZERO;
            int samples=0;
            for(var contact:cut.contacts()) if(contact.region()==bit) {
                travel=travel.add(contact.travel());
                samples++;
            }
            if(travel.lengthSqr()<1e-8)continue;
            double volume=victim.getBbWidth()*victim.getBbWidth()*victim.getBbHeight();
            var impulse=JointImpact.impulse(velocity,travel,samples,volume,sharp,QuillImpact.isQuill(motion));
            if(!Double.isFinite(impulse.lengthSqr()))continue;
            if(impulse.lengthSqr()>15.99)impulse=impulse.normalize().scale(3.99);
            impulses.add(new RagdollImpactPayload.CutImpulse(bit,(float)impulse.x,(float)impulse.y,(float)impulse.z));
        }
        var planes=new java.util.ArrayList<RagdollImpactPayload.CutPlane>();
        if(sharp&&mask!=0&&victim.isDeadOrDying()&&cut.kind()==WeaponCutContact.Kind.SLICE){
            // One plane per intersecting claw/edge, in the receiver's unrotated body coordinates.
            var edges=new java.util.HashSet<String>();
            float angle=(float)Math.toRadians(victim.yBodyRot-180);
            for(var contact:cut.contacts()){
                if(!edges.add(contact.edge()+(contact.path().isEmpty()?":"+contact.region():"")))continue;
                var point=contact.point().subtract(victim.position()).yRot(angle);
                if(!Double.isFinite(point.lengthSqr()))continue;
                if(point.lengthSqr()>16384)point=point.normalize().scale(127.5);
                var normal=contact.normal().yRot(angle).normalize();
                if(!Double.isFinite(normal.lengthSqr())||normal.lengthSqr()<.9||normal.lengthSqr()>1.1)continue;
                int planeRegion=contact.path().isEmpty()&&legacyBody(victim)&&contact.region()>=1&&contact.region()<=32&&Integer.bitCount(contact.region())==1?contact.region():0;
                String edge=contact.edge().length()<=120?contact.edge():contact.edge().substring(0,120);
                var path=contact.path().size()<=RagdollImpactPayload.MAX_BLADE_SPANS?contact.path():contact.path().subList(0,RagdollImpactPayload.MAX_BLADE_SPANS);
                // Distinct blades remain distinct even when their planes are close or nearly parallel.
                // The mesh clipper alone rejects a grazing/degenerate split; no three-blade truncation.
                planes.add(new RagdollImpactPayload.CutPlane(planeRegion,point,normal,contact.stroke(),edge,path));
                if(planes.size()==RagdollImpactPayload.MAX_CUT_PLANES)break;
            }
        }
        var wounds=new java.util.ArrayList<RagdollImpactPayload.Wound>();
        var woundedEdges=new java.util.HashSet<String>();float localYaw=(float)Math.toRadians(victim.yBodyRot-180);
        for(var contact:woundContacts.contacts()){
            if(contact.region()<1||contact.region()>32||Integer.bitCount(contact.region())!=1)continue;
            if(!woundedEdges.add(contact.edge()))continue;
            boolean quill=QuillImpact.isQuill(motion);
            Vec3 point=quill?contact.point().subtract(victim.position()).yRot(localYaw):WeaponCutContact.woundPoint(victim,contact);
            if(!Double.isFinite(point.lengthSqr()))continue;
            if(point.lengthSqr()>16384)point=point.normalize().scale(127.5);
            Vec3 travel=contact.travel().yRot(localYaw).normalize();
            if(!Double.isFinite(travel.lengthSqr())||travel.lengthSqr()<.5)continue;
            // The entry wound faces outward; the blade's travel carries the spray sideways.
            Vec3 out=point.subtract(new Vec3(0,victim.getBbHeight()*.5,0)).normalize();
            Vec3 direction=quill?travel:out.scale(.65).add(travel.scale(.8)).add(0,.12,0).normalize();
            if(!Double.isFinite(direction.lengthSqr())||direction.lengthSqr()<.9||direction.lengthSqr()>1.1)continue;
            double travelLen=Double.isFinite(contact.travel().length())?contact.travel().length():0;
            float strength=(float)net.minecraft.util.Mth.clamp((sharp?.65:.4)+travelLen*.3+(victim.isDeadOrDying()?.35:0),.35,1.8);
            wounds.add(new RagdollImpactPayload.Wound(contact.region(),point,direction,strength));
            if(wounds.size()==RagdollImpactPayload.MAX_CUT_PLANES)break;
        }
        long gameTime=Math.max(0L,victim.level().getGameTime());
        PacketDistributor.sendToPlayersTrackingEntity(victim,new RagdollImpactPayload(victim.getId(),motion,
                net.minecraft.util.Mth.clamp(ticks,4,80),HitStop.ragdollFreezeTicks(refinement,victim.isDeadOrDying(),HitStop.remainingTicks(victim),corpseFreeze),sharp,refinement,mask,velocity.x,velocity.y,velocity.z,impulses,planes,wounds,gameTime,victim.isDeadOrDying()));
    }
}
