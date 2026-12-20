package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.BioBombBeat;
import com.codex.blacklight.power.HellerWeaponRules;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** A transient visual link. The server has already accepted the implant. */
public final class BioBombContact {
    private BioBombContact() {}
    record Reach(LivingEntity target, Vec3 point, double age, float weight, float yaw, float pitch,
                 boolean left, boolean paired) {}

    // Match the receiver model, including the interpolation correction during a turn or throw.
    static Vec3 hostCenter(LivingEntity target, float partial) {
        return hostCenter(target.getPosition(partial),
                com.codex.blacklight.client.ClientCarryPlacement.consumeOffset(target,partial), target.getBbHeight());
    }

    static Vec3 hostCenter(Vec3 feet, Vec3 correction, float height) {
        return feet.add(correction).add(0,height*.57,0);
    }

    static boolean usesLeft(PowerForm form, long packed) {
        // GrabHoldPose owns the right arm for both ground and aerial carries.
        // Keep the same hand through early release until the reach finishes.
        return form==PowerForm.BLADE || HellerWeaponRules.bioBombFromGrip(packed);
    }

    static float extend(double age) {
        return (float)(BioBombBeat.smooth(age/3.4)*(1-BioBombBeat.smooth((age-6)/6)));
    }

    static Reach read(Player player, float partial) {
        long key=ModAttachments.peekData(player,ModAttachments.BIO_BOMB_CONTACT,0L);
        if(key==0 || !player.isAlive() || player.isSpectator() || player.isSleeping())return null;
        int ticks=(int)(player.level().getGameTime()-(key>>>32));
        if (ticks<0 || ticks>=12) return null;
        if (!(player.level().getEntity((int)key) instanceof LivingEntity target)
                || target.isInvisible() || !target.isAlive() || target.distanceToSqr(player)>20) return null;
        long packed=ModAttachments.peekData(target,ModAttachments.BIO_BOMB_HOST,0L);
        if(HellerWeaponRules.bioBombHostStage(packed)!=HellerWeaponRules.BIO_BOMB_STAGE_ARMED
                || HellerWeaponRules.bioBombHostFuse(packed)==HellerWeaponRules.BIO_BOMB_FUSE_TICKS) return null;
        PowerForm form=ModAttachments.getData(player,ModAttachments.PLAYER_STATE).getActivePower();
        double age=ticks+(double)partial;
        float weight=extend(age);
        float yaw=form==PowerForm.CLAWS?.28F:form==PowerForm.BLADE?.12F:.19F;
        Vec3 point=hostCenter(target,partial);
        Vec3 relative=point.subtract(player.getPosition(partial));
        float pitch=(float)Math.atan2(relative.y-player.getBbHeight()*.79,Math.max(.6,relative.horizontalDistance()));
        boolean paired=HellerWeaponRules.bioBombHostFuse(packed)==HellerWeaponRules.BIO_BOMB_HELD_MAX_TICKS;
        return new Reach(target,point,age,weight,yaw,pitch,usesLeft(form,packed),paired);
    }

    public static boolean occupies(Player player,net.minecraft.world.entity.HumanoidArm arm) {
        var contact=read(player,0);
        return contact!=null && contact.left==(arm==net.minecraft.world.entity.HumanoidArm.LEFT);
    }

    private record Palm(int host, long tick, Vec3 point) {}
    private static final java.util.Map<Player,Palm> PALMS = new java.util.WeakHashMap<>();

    public static void fit(LivingEntity actor, com.codex.blacklight.animation.BlacklightSkeleton rig,
                           com.codex.blacklight.animation.BlacklightPose pose,float partial) {
        if (!(actor instanceof Player player)) return;
        Reach reach=read(player,partial);
        if (reach==null || reach.weight<=0) return;
        String side=reach.left?"L":"R";
        var joint=rig.searchJointByName("Hand_"+side);
        var tool=rig.searchJointByName("Tool_"+side);
        if (joint==null || tool==null) return;
        var local=new org.joml.Vector3f(0,.275F,0);
        var pivot=new org.joml.Matrix4f(tool.getLocalTransform()).invert().transformPosition(local);
        var start=rig.getBoundTransformFor(pose,tool).transformPosition(new org.joml.Vector3f(pivot));
        var base=player.getPosition(partial);
        var forward=Vec3.directionFromRotation(0,com.codex.blacklight.client.animation.BlacklightRenderPose.facing(actor,partial));
        var left=new Vec3(forward.z,0,-forward.x);
        var target=reach.point.subtract(base);
        var desired=new org.joml.Vector3f((float)(-target.dot(left)/.9375),(float)(target.y/.9375),(float)(-target.dot(forward)/.9375));
        float swivel=reach.yaw*reach.weight*(reach.left?-1:1);
        if(!reach.paired){
            pose.orElseEmpty("Chest").rotation().rotateY(swivel*.7F).rotateX(-.10F*reach.weight);
            pose.orElseEmpty("Head").rotation().rotateY(-swivel*.54F);
        }
        com.codex.blacklight.client.animation.BlacklightBoneIk.reachTwoBone(rig,pose,side,start.lerp(desired,reach.weight),pivot);
        var at=rig.getBoundTransformFor(pose,tool).transformPosition(new org.joml.Vector3f(pivot));
        Vec3 point=base.add(left.scale(-at.x*.9375)).add(0,at.y*.9375,0).add(forward.scale(-at.z*.9375));
        PALMS.put(player,new Palm(reach.target.getId(),player.level().getGameTime(),point));
    }

    static void draw(BioBombSkin skin,Player p,Reach r,float partial,Vec3 camera,Vec3 palm) {
        Vec3 end=r.point;
        Vec3 shoulder=p.getPosition(partial).add(0,p.getBbHeight()*.78,0);
        Vec3 aim=end.subtract(shoulder).normalize();
        Vec3 side=new Vec3(-aim.z,0,aim.x).normalize().scale(r.left?-1:1);
        var mc=Minecraft.getInstance();
        var sample=PALMS.get(p);
        if (sample!=null && sample.host==r.target.getId() && sample.tick==p.level().getGameTime()) palm=sample.point;
        if(p==mc.player && mc.options.getCameraType().isFirstPerson() && mc.getCameraEntity()==p){
            palm=camera.add(p.getViewVector(partial).scale(.41)).add(side.scale(.24)).add(0,-.19,0);
        } else if (palm==null || palm.distanceToSqr(shoulder)>2.25) {
            palm=shoulder.add(side.scale(.29)).add(aim.scale(.57*r.weight)).add(0,-.47*(1-r.weight),0);
        }
        Vec3 source=palm.subtract(camera).subtract(aim.scale(.085));
        Vec3 last=source.lerp(end.subtract(camera),r.weight);
        double spread=1-r.weight;
        double w=.067*r.weight;
        if(source.distanceToSqr(last)<.005 || w<.005)return;
        for(int i=-1;i<2;i++){
            Vec3 bend=source.lerp(last,.55).add(side.scale(i*(.112+spread*.14))).add(0,.06-i*i*.15,0);
            skin.barb(source,bend,last,w*(i==0?1.5:.68),i*2+r.age*.22,.46+r.weight*.34);
        }
    }
}
