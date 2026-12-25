package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.combat.ExternalHull;
import com.codex.blacklight.combat.HullImpact;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.PlateImpact;
import com.codex.blacklight.military.vehicle.VehicleDeformation;
import com.codex.blacklight.military.vehicle.VehicleDeformation.Dent;
import com.codex.blacklight.military.vehicle.VehicleFeedbackMotion;
import com.codex.blacklight.network.GunplayFeedbackPayload;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/** Client-side response of an accepted strike. Native armour owns its
 * persistent rest shape. Foreign renderers keep ownership of all gameplay,
 * health, movement, seats and NBT. Only their live render stream is deformed. */
public final class HullKinetics {
    private HullKinetics() {}
    private static final Int2ObjectLinkedOpenHashMap<State> TRACKED = new Int2ObjectLinkedOpenHashMap<>();
    private static final ThreadLocal<Frame> CURRENT = new ThreadLocal<>();
    private static final int MAX_ENTITIES = 96, MAX_EXTERNAL = 8;

    private static final class State {
        final WeakReference<Entity> identity;
        final ArrayDeque<Hit> hits = new ArrayDeque<>();
        final boolean external;
        List<Dent> dents = List.of();
        State(Entity entity, boolean external) {
            identity = new WeakReference<>(entity);
            this.external = external;
        }
    }

    private static final class Hit {
        final long received;
        final Dent dent;
        boolean pending;
        Surface surface, release;
        Hit(long time, Dent d, boolean external) {
            received = time;
            dent = d;
            pending = external;
        }
    }

    private static Quaternionf orientation(Entity entity, float yaw, float pitch) {
        if (entity instanceof BlackwatchHelicopter heli) {
            return new Quaternionf().rotateY(yaw * Mth.DEG_TO_RAD).rotateZ(heli.bank() * Mth.DEG_TO_RAD);
        }
        return new Quaternionf().rotateY(-yaw * Mth.DEG_TO_RAD).rotateX(pitch * Mth.DEG_TO_RAD);
    }

    private static Vec3 rotate(Quaternionf q, Vec3 v) {
        var p = q.transform(v.toVector3f());
        return new Vec3(p.x,p.y,p.z);
    }

    public static void receive(Entity hull, GunplayFeedbackPayload p, long now) {
        if (hull == null || hull.isRemoved() || p.event() != GunplayFeedbackPayload.HULL_STRIKE) return;
        boolean external = !(hull instanceof MilitaryVehicle || hull instanceof BlackwatchHelicopter);
        if (external && !ExternalHull.matches(hull)) return;
        Vec3 point = new Vec3(p.x()-p.endX(),p.y()-p.endY(),p.z()-p.endZ());
        if (point.lengthSqr() > 31*31 || hull.position().distanceToSqr(p.endX(),p.endY(),p.endZ()) > 24*24) return;
        var inverse = orientation(hull, hull.getYRot(), hull.getXRot()).conjugate();
        var inward = rotate(inverse,new Vec3(-p.nx(),-p.ny(),-p.nz())).normalize();
        var impact = new PlateImpact(HullImpact.byId(p.weapon()), p.seed(), p.size());
        var dent = impact.press(new Dent("body",rotate(inverse,point),inward,.55,.08));
        double limit = external ? ExternalHull.skinDepth(hull) : .6;
        if (limit < .6) dent = new Dent(dent.bone(),dent.point(),dent.inward(),dent.radius()*.89,
                dent.depth()*(limit/.6),impact);
        var state = TRACKED.get(hull.getId());
        if (state == null || state.identity.get() != hull) {
            state = new State(hull,external);
            TRACKED.put(hull.getId(),state);
        }
        TRACKED.getAndMoveToLast(hull.getId());
        while (TRACKED.size() > MAX_ENTITIES) TRACKED.removeFirst();
        for (var h : state.hits) if (h.dent.imprint().token() == p.seed()) return;
        while (state.hits.size() >= MAX_EXTERNAL) state.hits.removeFirst();
        state.hits.addLast(new Hit(now,dent,external));
        if (external) {
            var all = VehicleDeformation.add(state.dents,dent);
            if (limit < .6) {
                var bounded = new ArrayList<>(all);
                for (int i=0; i<bounded.size(); i++) {
                    var d=bounded.get(i);
                    if (d.depth()>limit) bounded.set(i,new Dent(d.bone(),d.point(),d.inward(),d.radius(),limit,d.imprint()));
                }
                all = List.copyOf(bounded);
            }
            if (all.size() > MAX_EXTERNAL) all = List.copyOf(all.subList(all.size()-MAX_EXTERNAL,all.size()));
            state.dents = all;
        }
    }

    private static State lookup(Entity entity) {
        if (entity == null || TRACKED.isEmpty()) return null;
        var state = TRACKED.get(entity.getId());
        if (state != null && state.identity.get() != entity) {
            TRACKED.remove(entity.getId());
            return null;
        }
        return state;
    }

    public static Surface surface(Entity entity, long token) {
        var state = lookup(entity);
        if (state != null) for (var h : state.hits) if (h.dent.imprint().token() == token) return h.surface;
        return null;
    }

    public static Surface release(Entity entity, long token) {
        var state = lookup(entity);
        if (state != null) for (var h : state.hits) if (h.dent.imprint().token() == token) return h.release;
        return null;
    }

    /** The effects pass samples the same dent in the actual animated bone
     * frame, including suspension, steering, pitch, bank and the local kick. */
    public record Surface(Vec3 center, Vec3 normal, Vec3 side, Vec3 up, PlateImpact.Field field) {
        public Vec3 point(double x, double y, double outward) {
            double inward = Math.max(-.6,Math.min(.6,field.surface(x,y)));
            return center.add(side.scale(x)).add(up.scale(y)).add(normal.scale(outward-inward));
        }
    }

    static Frame frame() { return CURRENT.get(); }

    public static Frame begin(Entity entity, float partial, PoseStack stack, MultiBufferSource buffers) {
        var state = lookup(entity);
        if (state == null) return null;
        double now = entity.level().getGameTime()+partial;
        while (!state.hits.isEmpty() && (now-state.hits.peekFirst().received >= 18 || now < state.hits.peekFirst().received)) {
            state.hits.removeFirst();
        }
        if (!state.external && state.hits.isEmpty()) {
            TRACKED.remove(entity.getId());
            return null;
        }
        var position = entity.getPosition(partial);
        double distance2 = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(position);
        if (distance2 > 56*56 || Math.abs(stack.last().pose().determinant()) < 1e-7F) return null;
        return new Frame(state,entity,position,partial,now,stack,buffers,distance2);
    }

    /** Mass-scaled damped impulse. Translational and angular components use
     * the same force. The lever arm is measured from the chassis centre. */
    static Vec3 torque(Vec3 lever, Vec3 force, double halfWidth, double halfHeight) {
        double radialInertia = halfWidth*halfWidth + halfHeight*halfHeight;
        var moment = lever.cross(force);
        return new Vec3(moment.x/Math.max(.5,radialInertia),moment.y/Math.max(1,2*halfWidth*halfWidth),
                moment.z/Math.max(.5,radialInertia));
    }

    private static void kick(Entity hull, State state, Quaternionf orientation, double now, PoseStack stack) {
        // The native ground renderer already runs its suspension on this receipt.
        if (state.hits.isEmpty()) return;
        boolean ground=hull instanceof MilitaryVehicle;
        boolean tracked=hull instanceof MilitaryVehicle vehicle && "tank".equals(vehicle.chassisId());
        boolean aircraft=hull instanceof BlackwatchHelicopter;
        var mc=Minecraft.getInstance();
        // Don't move the player's cockpit away from the sight or the camera.
        if ((ground||aircraft) && mc.player!=null && mc.player.getVehicle()==hull
                && mc.getCameraEntity()==mc.player && mc.options.getCameraType().isFirstPerson())return;
        double height = Math.max(.4, hull.getBbHeight()*.5), width = Math.max(.65, hull.getBbWidth()*.5);
        double mass = Math.min(1.6,Math.max(.62,Math.sqrt(width*height)*.69));
        Vec3 push = Vec3.ZERO, angular = Vec3.ZERO;
        for (Hit h : state.hits) {
            double age=now-h.received;
            double stroke=ground||aircraft
                    ? VehicleFeedbackMotion.armorStroke(age,aircraft,tracked)*h.dent.imprint().force()
                    : VehicleFeedbackMotion.spring(age)*h.dent.imprint().force()/mass;
            if (stroke == 0) continue;
            var force = rotate(orientation, h.dent.inward()).scale(stroke);
            var lever = rotate(orientation,h.dent.point()).add(0,-height,0);
            push = push.add(force);
            angular = angular.add(torque(lever,force,width,height));
        }
        if (push.lengthSqr()+angular.lengthSqr() < 1e-10) return;
        if (ground) {
            // The suspension model already handles pitch and roll. Add only
            // the short travel in the impact direction and twist around the axle.
            double amount=(tracked?.145:.226)/Math.max(1.32,push.length());
            push=new Vec3(push.x*amount,push.y*amount*.35,push.z*amount);
            angular=new Vec3(0,Mth.clamp(angular.y*(tracked?.072:.106),-.052,.052),0);
        } else if (aircraft) {
            push=push.scale(.398/Math.max(1.48,push.length()));
            angular=angular.scale(.163/Math.max(1.13,angular.length()));
        } else {
            push=push.scale(.194/Math.max(1,push.length()));
            angular=angular.scale(.115/Math.max(1,angular.length()));
        }
        stack.translate(push.x, push.y+height, push.z);
        stack.mulPose(new Quaternionf().rotateXYZ((float)angular.x,(float)angular.y,(float)angular.z));
        stack.translate(0,-height,0);
    }

    public static final class Frame implements AutoCloseable, MultiBufferSource {
        private final State state;
        private final PoseStack stack;
        private final MultiBufferSource target;
        private final Vec3 position;
        private final Matrix4f inverse, body;
        private final double now;
        private final Frame previous;
        private final IdentityHashMap<VertexConsumer,VehicleDentMesh> quads = new IdentityHashMap<>();
        private final IdentityHashMap<VertexConsumer,VehicleDentMesh> triangles = new IdentityHashMap<>();
        private final ArrayList<Snap> snaps = new ArrayList<>();
        final VehicleDentMesh.Grid grid;

        private Frame(State state, Entity entity, Vec3 position, float partial, double now,
                      PoseStack stack, MultiBufferSource target, double distance2) {
            this.state = state;
            this.stack = stack;
            this.target = target;
            this.position = position;
            this.now = now;
            grid = new VehicleDentMesh.Grid(distance2);
            previous = CURRENT.get();
            inverse = new Matrix4f(stack.last().pose()).invert();
            var q = orientation(entity,Mth.rotLerp(partial,entity.yRotO,entity.getYRot()),
                    Mth.lerp(partial,entity.xRotO,entity.getXRot()));
            stack.pushPose();
            kick(entity,state,q,now,stack);
            body = new Matrix4f(stack.last().pose()).rotate(q);
            if (state.external) for (var hit : state.hits) if (hit.pending) snaps.add(new Snap(hit));
            CURRENT.set(this);
        }

        public MultiBufferSource buffers() { return state.external ? this : target; }

        @Override public VertexConsumer getBuffer(RenderType type) {
            var out = target.getBuffer(type);
            if (type.format() != DefaultVertexFormat.NEW_ENTITY) return out;
            boolean triangle = type.mode() == VertexFormat.Mode.TRIANGLES;
            if (!triangle && type.mode() != VertexFormat.Mode.QUADS) return out;
            return (triangle ? triangles : quads).computeIfAbsent(out,
                    v -> new VehicleDentMesh(v, body, state.dents, triangle, this));
        }

        private Hit find(Dent d) {
            if (d.imprint() != null) for (Hit h : state.hits)
                if (h.dent.imprint().token() == d.imprint().token()) return h;
            return null;
        }

        double age(Dent d) {
            var h = find(d);
            return h == null ? Double.POSITIVE_INFINITY : now - h.received;
        }

        private static Vec3 direction(Matrix4f m, Vec3 axis) {
            var p = m.transformDirection(axis.toVector3f());
            return new Vec3(p.x,p.y,p.z).normalize();
        }

        void attach(PlateImpact.Field f, Matrix4f pose) {
            var h = find(f.dent);
            if (h == null) return;
            var relative = new Matrix4f(inverse).mul(pose);
            var center = relative.transformPosition(f.dent.point().toVector3f());
            h.surface = new Surface(position.add(center.x,center.y,center.z),
                    direction(relative,f.dent.inward()).scale(-1),direction(relative,f.side),
                    direction(relative,f.up),f);
            if (h.release == null) h.release = h.surface;
        }

        boolean searching() { return !snaps.isEmpty(); }
        void consider(Vector3f a,Vector3f b,Vector3f c,Vector3f d) {
            for (int i=0; i<snaps.size(); i++) {
                var snap = snaps.get(i);
                snap.triangle(a,b,c);
                if (d != c) snap.triangle(a,c,d);
            }
        }

        @Override public void close() {
            try {
                if (state.external && (!quads.isEmpty() || !triangles.isEmpty())) {
                    for (var snap : snaps) snap.finish(this);
                }
            } finally {
                if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
                stack.popPose();
            }
        }
    }

    /** Foreign hit boxes often enclose air. Find the closest matching panel
     * along the accepted normal on its first draw, then freeze that contact in
     * body space. This never extends reach or requests another damage event. */
    private static final class Snap {
        final Hit hit;
        final Vector3f point, normal, u = new Vector3f(), v = new Vector3f(), n = new Vector3f();
        final Vector3f delta = new Vector3f(), result = new Vector3f(), resultNormal = new Vector3f();
        final Vector3f edge = new Vector3f(), candidate = new Vector3f();
        float best = 1.46F;
        boolean found;

        Snap(Hit hit) {
            this.hit = hit;
            point = hit.dent.point().toVector3f();
            normal = hit.dent.inward().toVector3f();
        }

        void triangle(Vector3f a,Vector3f b,Vector3f c) {
            u.set(b).sub(a);
            v.set(c).sub(a);
            n.set(u).cross(v);
            float len = n.lengthSquared();
            if (len < 1e-12F) return;
            n.mul(1F/(float)Math.sqrt(len));
            float dot = n.dot(normal);
            if (Math.abs(dot) < .28F) return;
            float distance = -delta.set(point).sub(a).dot(n)/dot;
            float score = Math.abs(distance)+.14F*(1-Math.abs(dot));
            if (!(score < best)) return;
            delta.fma(distance,normal);
            float uu=u.dot(u), vv=v.dot(v), uv=u.dot(v), du=delta.dot(u), dv=delta.dot(v);
            float s=(du*vv-dv*uv)/len, t=(dv*uu-du*uv)/len;
            if (s < -.001F || t < -.001F || s+t > 1.001F) {
                // A swipe may hit the mechanical box just below a skirt or
                // between two grilles. Prefer an actual exposed edge over air.
                if (best > .16F) {
                    edge(a,b,dot);
                    edge(b,c,dot);
                    edge(c,a,dot);
                }
                return;
            }
            best=score;
            result.set(a).add(delta);
            resultNormal.set(n);
            if (dot < 0) resultNormal.negate();
            found=true;
        }

        private void edge(Vector3f a,Vector3f b,float dot) {
            edge.set(b).sub(a);
            float t=delta.set(point).sub(a).dot(edge)/edge.lengthSquared();
            candidate.set(a).fma(Math.min(1,Math.max(0,t)),edge);
            float error = candidate.distanceSquared(point);
            if (!(error<.85F*.85F)) return;
            float score=.16F+(float)Math.sqrt(error)+.24F*(1-Math.abs(dot));
            if (score>=best) return;
            best=score;
            result.set(candidate);
            resultNormal.set(n);
            if (dot < 0) resultNormal.negate();
            found=true;
        }

        void finish(Frame frame) {
            State state = frame.state;
            hit.pending = false;
            if (!found || !result.isFinite() || !resultNormal.isFinite() || result.lengthSquared() > 1024) return;
            var list = new ArrayList<>(state.dents);
            for (int i=0; i<list.size(); i++) {
                var d = list.get(i);
                if (d.imprint().token() != hit.dent.imprint().token()) continue;
                list.set(i,new Dent(d.bone(),new Vec3(result.x,result.y,result.z),
                        new Vec3(resultNormal.x,resultNormal.y,resultNormal.z),d.radius(),d.depth(),d.imprint()));
                state.dents = List.copyOf(list);
                frame.attach(new PlateImpact.Field(list.get(i),frame.age(d)),frame.body);
                hit.release = hit.surface;
                break;
            }
        }
    }
}
