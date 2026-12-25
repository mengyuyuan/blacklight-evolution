package com.codex.blacklight.combat;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.military.aircraft.AirframeSight;
import com.codex.blacklight.military.aircraft.HelicopterSkinContact;
import java.util.ArrayList;
import java.util.Comparator;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Explicit lock acquisition from the rendered camera. This has no authority
 * over attacks and does not run on mouse movement, game ticks or render passes. */
public final class ReticleLock {
    private ReticleLock() {}
    private record Panel(Vec3 site, Vec3 point, ReticleOrder.Rank rank) {}
    private static final Comparator<Panel> PANEL_ORDER = Comparator.comparingDouble(p -> p.rank.cost());
    /** Mutable output belongs to one press on the client thread. No world references escape it. */
    public static final class Press {
        public Vec3 aircraftFocus;
        public long candidatesNs, geometryNs, validationNs;
        public int candidates, rays;
    }
    private record Pick(TargetSelection selection, ReticleOrder.Rank rank, Vec3 point) {}
    private static final Comparator<Pick> INITIAL_ORDER =
            Comparator.comparing(Pick::rank, ReticleOrder.order(null, false));

    /** Initialize immutable ranking and aircraft geometry off the input path.
     * No candidate lookup, player state or world rays are cached. */
    public static void prepare() {
        AirframeSight.prepare();
        for(var type:new Class<?>[]{ReticleLock.class,PressSight.class,ReticleOrder.class,ExplicitTarget.class,
                ExternalHull.class,CombatTargeting.class,TargetSelection.class,AnimatedHurtBody.class})
            type.getNestMembers();
    }

    public static TargetSelection acquire(Player player, Vec3 from, Vec3 forward, Vec3 up,
                                          double halfHeight, double aspect, float partial, double range,
                                          TargetSelection current, boolean manualLook) {
        return acquire(player,from,forward,up,halfHeight,aspect,partial,range,current,manualLook,new Press());
    }

    public static TargetSelection acquire(Player player, Vec3 from, Vec3 forward, Vec3 up,
                                          double halfHeight, double aspect, float partial, double range,
                                          TargetSelection current, boolean manualLook, Press press) {
        long begin = System.nanoTime();
        press.aircraftFocus = null;
        var dir = forward.normalize();
        var right = dir.cross(up).normalize();
        if (!(dir.lengthSqr()>.9 && right.lengthSqr()>.9 && range>0 && halfHeight>0 && aspect>0)) return null;
        var view = new ReticleOrder.View(from,dir,right,right.cross(dir),halfHeight,aspect);
        Vec3 eye = player.getEyePosition(partial);
        Vec3 to = from.add(dir.scale(range+eye.distanceTo(from)+1));
        boolean switching = current != null;
        var entities = ExplicitTarget.candidates(player,range,mob->{
            if(mob.isPassenger()||CombatTargeting.multipart(mob)||AnimatedHurtBody.of(mob)!=null)return true;
            var box=mob.getBoundingBox();
            double size=.5*(box.getXsize()+box.getYsize()+box.getZsize());
            return view.nearCone(box.getCenter(),size+mob.getPosition(partial).distanceTo(mob.position()),switching);
        });
        long gathered=System.nanoTime();
        press.candidatesNs=gathered-begin;
        press.candidates=entities.size();
        var liveEye = player.getEyePosition();
        PressSight sight=null;
        var aimedPart = TargetSelection.aimedBoss(player,entities,from,to,partial,range);
        var picks = new ArrayList<Pick>();
        ReticleOrder.Rank pivot = null;
        if (switching) {
            var old = current.target();
            var oldCenter = old.getBoundingBox().getCenter().add(old.getPosition(partial).subtract(old.position()));
            pivot=view.project(oldCenter,-1,true,false,old.getId(),current.region());
        }
        for (var entity : entities) {
            if (switching && entity==current.target()) continue;
            var whole = new TargetSelection(entity,-1);
            if (whole.regional()) {
                if (aimedPart!=null && aimedPart.target()==entity && (!switching || manualLook)) {
                    // aimedBoss has already compared the first visible skin and
                    // tested nearer obstructions, including other actors.
                    press.geometryNs=System.nanoTime()-gathered;
                    return aimedPart;
                }
                for (var part : TargetSelection.choices(player,entity)) {
                    Vec3 point = part.point(player,partial);
                    var rank = view.project(point,-1,switching,false,entity.getId(),part.region());
                    if (rank!=null) picks.add(new Pick(part,rank,point));
                }
                continue;
            }
            Vec3 shift = entity.getPosition(partial).subtract(entity.position());
            Vec3 center = entity.getBoundingBox().getCenter().add(shift);
            Vec3 contact = null;
            if(entity instanceof BlackwatchHelicopter craft){
                if(center.subtract(eye).dot(dir)<-craft.getBbWidth()*.5)continue;
                if(!view.nearCone(center,10,switching))continue;
                if(sight==null)sight=new PressSight(from,liveEye,(a,b)->CombatTargeting.clearRay(player,a,b));
                // The player sees the interpolated pose. Rebase the ray instead of
                // moving hundreds of plates, and never score a rotor gap as a hit.
                var localFrom=from.subtract(shift);
                var localTo=to.subtract(shift);
                var broad=entity.getBoundingBox().inflate(2);
                if(broad.contains(localFrom)||broad.clip(localFrom,localTo).isPresent()){
                    var hit=HelicopterSkinContact.raycast(craft,localFrom,localTo);
                    if(hit.isPresent()){
                        var point=hit.get().add(shift);
                        var rank=view.hull(point,point.distanceTo(from),switching,entity.getId());
                        if(rank!=null&&sight.camera(point)&&sight.eye(hit.get())){
                            picks.add(new Pick(whole,rank,point));
                            continue;
                        }
                    }
                }
                // One entry per airframe so cycling still walks distinct entities.
                // Check exposure from both viewpoints on the SAME structural panel.
                var panels=new ArrayList<Panel>(16);
                for(var site:AirframeSight.sites(craft)){
                    if(liveEye.distanceToSqr(site)>range*range+1e-6)continue;
                    Vec3 point=site.add(shift);
                    var rank=view.hull(point,-1,switching,entity.getId());
                    if(rank!=null)panels.add(new Panel(site,point,rank));
                }
                // Stable cost order preserves the original tie break, even behind partial cover.
                panels.sort(PANEL_ORDER);
                for(var panel:panels)if(sight.camera(panel.point)&&sight.eye(panel.site)){
                    picks.add(new Pick(whole,panel.rank,panel.point));
                    break;
                }
                continue;
            }
            var animated = AnimatedHurtBody.of(entity);
            if (animated != null) {
                var hit = HydraHurtContact.ray(animated.hurtRegions(partial),from,to,
                        com.codex.blacklight.infection.InfectedAttackStyle.PIERCE);
                if (hit!=null) contact=hit.point();
                else center=whole.point(player,partial);
            } else if (entity instanceof LivingEntity living) {
                if (CombatTargeting.multipart(living)) {
                    for (var box : CombatTargeting.hitboxes(living)) {
                        var hit = box.move(shift).clip(from,to).orElse(null);
                        if (nearer(from,hit,contact)) contact=hit;
                    }
                    if (contact==null) center=whole.point(player,partial).add(shift);
                } else {
                    contact=entity.getBoundingBox().move(shift).clip(from,to).orElse(null);
                }
            } else {
                var localFrom=from.subtract(shift);
                var localTo=to.subtract(shift);
                for (var box : ExplicitTarget.hullBoxes(entity)) {
                    var hit=box.clip(localFrom,localTo).orElse(null);
                    if (nearer(localFrom,hit,contact)) contact=hit;
                }
                if(contact!=null)contact=contact.add(shift);
            }
            Vec3 point = contact!=null ? contact : center;
            // The free third-person camera can sit several blocks behind the
            // player. Do not prefer somebody standing in that blind strip.
            if (center.subtract(eye).dot(dir)<-Math.max(.20,entity.getBbWidth()*.5)) continue;
            boolean passive = entity instanceof Mob mob && !(entity instanceof Enemy) && mob.getTarget()!=player;
            double depth=contact==null?-1:contact.distanceTo(from);
            var rank=entity instanceof LivingEntity
                    ?view.project(point,depth,switching,passive,entity.getId(),-1)
                    :view.hull(point,depth,switching,entity.getId());
            if (rank!=null) picks.add(new Pick(whole,rank,point));
        }
        picks.sort(pivot == null ? INITIAL_ORDER
                : Comparator.comparing(Pick::rank, ReticleOrder.order(pivot, manualLook)));
        // Only the best geometrical candidates need world-ray checks. Require
        // both camera and player sight so a shoulder view cannot peek through cover.
        long ranked=System.nanoTime();
        press.geometryNs=ranked-gathered;
        try {
            for (var pick : picks) {
                if(pick.selection.target() instanceof BlackwatchHelicopter craft) {
                    // Both rays to the winning panel already passed above. Preserve the cabin-first
                    // eye anchor used by lockVisible, including the range and selectability checks.
                    if(sight==null || !pick.selection.selectable(player))continue;
                    var focus=AirframeSight.firstVisible(AirframeSight.sites(craft),liveEye,range,sight::eye);
                    if(focus!=null) {
                        press.aircraftFocus=focus;
                        return pick.selection;
                    }
                } else if (CombatTargeting.clearRay(player,from,pick.point())
                        && CombatTargeting.lockVisible(player,pick.selection(),range)) return pick.selection();
            }
            return null;
        } finally {
            press.rays=sight==null?0:sight.rays();
            press.validationNs=System.nanoTime()-ranked;
        }
    }

    private static boolean nearer(Vec3 from, Vec3 candidate, Vec3 previous) {
        return candidate!=null && (previous==null || from.distanceToSqr(candidate)<from.distanceToSqr(previous));
    }
}
