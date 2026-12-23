package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.HeavyConsumeMove;
import com.codex.blacklight.combat.InjuryRules;
import com.codex.blacklight.combat.HunterConsume;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import static com.codex.blacklight.client.renderer.HeavyContact.unit;
import static com.codex.blacklight.client.renderer.HeavyPressure.ease;

/**
 * One evaluation of a paired grapple at an absolute scene time. The pose
 * supplies the joints, the accepted surface samples supply the loads. Skin
 * remains connected on a blunt hit. A rip propagates from a pinned triangle.
 */
final class HeavySeparation {
    final HeavyContact trace;
    final HeavyConsumeMove move;
    final float tick, span;
    final boolean broad;
    final Vector3f normal = new Vector3f(), pin = new Vector3f();
    final Vector3f left, right;
    private final Vector3f origin, up, forward, across, sink;
    private final Vector3f torso = new Vector3f();
    private final Vector3f glide = new Vector3f();
    private final Vector3f hinge = new Vector3f();
    private final Vector3f active = new Vector3f();
    private final Vector3f scratch = new Vector3f();
    private final HeavyPressure[] loads = new HeavyPressure[2];
    private final Piece[] parts = {new Piece(),new Piece()};
    private float size, reach, attached, bend, cue;
    float age, open;
    private boolean torn;
    private int rightPart = 1;

    private static final class Piece {
        final Vector3f lower = new Vector3f(Float.POSITIVE_INFINITY);
        final Vector3f upper = new Vector3f(Float.NEGATIVE_INFINITY);
        final Vector3f massCenter = new Vector3f(), push = new Vector3f(), grip = new Vector3f();
        final Vector3f tension = new Vector3f(), axis = new Vector3f();
        final Quaternionf turn = new Quaternionf();
        float inertia, flow, support, lag;
        int points;
    }

    HeavySeparation(HeavyContact trace, HeavyConsumeMove move, float tick, float yaw, float span,
                    Vector3f side, Vector3f up, Vector3f along, Vector3f ground, Vector3f left,
                    Vector3f right, Vector3f sink, boolean broad) {
        this.trace = trace;
        this.move = move;
        this.tick = tick;
        this.span = Math.max(.5F,span);
        this.broad = broad;
        this.up = up;
        this.origin = ground;
        this.left = left;
        this.right = right;
        this.sink = sink;
        float c = (float)Math.cos(Math.toRadians(yaw)), s = (float)Math.sin(Math.toRadians(yaw));
        across = new Vector3f(side).mul(c).fma(s,along).normalize();
        forward = new Vector3f(along).mul(c).fma(-s,side).normalize();
    }

    static boolean tears(HeavyConsumeMove action) {
        return switch (action) {
            case ORIGINAL, RAKE, LASH, BIND, FLURRY -> true;
            case CRUSH, KNEE, PRESS, VAULT -> false;
        };
    }

    static boolean floorImpact(HeavyConsumeMove action, int ordinal) {
        return ordinal == 1 && switch (action) {
            case CRUSH, PRESS, VAULT -> true;
            case ORIGINAL, RAKE, LASH, BIND, FLURRY, KNEE -> false;
        };
    }

    private float compliance = 1F;
    private float traction = 1F;

    HeavySeparation injury(int state) {
        // Do not advance a strike or detach before the second confirmed hand contact.
        if (InjuryRules.open(state)) {
            compliance = (state & InjuryRules.FRACTURE) != 0 ? 1.35F : 1.18F;
            traction = (state & InjuryRules.STRAIN) != 0 ? 1.42F : 1.10F;
        }
        return this;
    }

    private float delay() {
        return switch (move) {
            case ORIGINAL -> .12F;
            case RAKE -> .38F;
            case LASH -> 1.05F;
            case BIND -> 1.9F;
            case FLURRY -> 2.35F;
            default -> 0;
        } / compliance;
    }

    boolean detached() {
        var hit = trace.hit(1);
        return tears(move) && hit != null && tick > hit.time + delay();
    }

    boolean split() { return torn; }
    float flow(int d) { return parts[d].flow; }
    Quaternionf spin(int d) { return parts[d].turn; }
    int count() { return torn ? 2 : 1; }
    int handPart(boolean rightHand) { return !torn ? 0 : rightHand ? rightPart : 1-rightPart; }

    private void axis(HeavyContact.Strike hit) {
        // Pass the actual swipe through the grip and into the core. Pulling
        // attacks separate along the line of tension between the hands.
        var radial = unit(new Vector3f(torso).sub(pin),forward);
        var sweep = hit.tangent;
        Vector3f dir;
        switch (move) {
            case ORIGINAL, RAKE -> {
                var cut = new Vector3f(radial).cross(sweep);
                if (cut.lengthSquared() < .065F) cut.set(hit.inward).cross(sweep);
                dir = unit(cut,across);
                if (dir.dot(across) < 0) dir.negate();
                // A claw hooks the near surface before it opens the rib cage.
                // The hand must not lever off a long diagonal corner of the back.
                float slice = move == HeavyConsumeMove.RAKE ? .72F : broad ? .68F : .41F;
                dir.fma(-slice * dir.dot(up),up).fma(move == HeavyConsumeMove.RAKE ? .52F : .26F,across);
                glide.set(sweep);
            }
            case LASH -> {
                dir = unit(new Vector3f(hit.hand).sub(pin),new Vector3f(forward).negate());
                dir.fma(.43F,across).fma(.16F,up);
                glide.set(dir);
            }
            default -> {
                dir = new Vector3f(across).mul(move == HeavyConsumeMove.BIND ? 1 : .74F);
                var arms = unit(trace.spanAtStrike,across);
                if (arms.dot(across)<0) arms.negate();
                dir.fma(.38F,arms);
                if (move == HeavyConsumeMove.FLURRY) dir.fma(.42F,forward).fma(.23F,sweep);
                glide.set(sweep);
            }
        }
        // Avoid a cap slicing only the tip of a nose or a distant hand.
        // Rotate towards the torso, never translate the cut away from the hit.
        float distance = pin.distance(torso);
        normal.set(unit(dir,across));
        float cosine = normal.dot(radial);
        float allowed = Math.min(.88F, size*.24F/Math.max(.02F,distance));
        if (Math.abs(cosine) > allowed) {
            var lateral = new Vector3f(normal).fma(-cosine,radial);
            if (lateral.lengthSquared()<.0001F) lateral.set(HeavyContact.perpendicular(radial));
            normal.set(lateral.normalize((float)Math.sqrt(1-allowed*allowed)))
                    .fma(Math.copySign(allowed,cosine),radial).normalize();
        }
        if (move == HeavyConsumeMove.RAKE) {
            float tilt = normal.dot(up);
            var level = new Vector3f(normal).fma(-tilt,up);
            normal.set(unit(level,across)).fma(Math.max(-.31F,Math.min(.31F,tilt)),up).normalize();
        }
        glide.fma(-normal.dot(glide),normal);
        glide.set(unit(glide,HeavyContact.perpendicular(normal)));
    }

    boolean struck(int region) {
        var hit = trace.hit(1);
        return hit != null && hit.region == region;
    }

    void prepare(Vector3f center) {
        torso.set(center);
        size = Math.max(.72F, Math.min(1.36F, span / 2.8F));
        reach = Math.min(3.85F, Math.max(1.3F, span * .94F));
        var first = trace.hit(0);
        var second = trace.hit(1);
        var contact = second == null ? first : second;
        pin.set(contact == null ? center : contact.point);
        normal.set(across);
        if (first != null) loads[0] = new HeavyPressure(move, first, false,tick,span,up,forward,across,origin);
        if (second != null) loads[1] = new HeavyPressure(move,second,true,tick,span,up,forward,across,origin);
        cue = move.separationTick();
        float secondTime = second == null ? 30 : second.time;
        age = tick - secondTime - delay();
        torn = detached();
        open = torn ? ease(0,move == HeavyConsumeMove.ORIGINAL ? 2.55F : 4.1F,age) : 0;
        if (torn) axis(second);
        chooseGrip(contact);
        float held = second == null ? 0 : ease(0,2.4F,tick-secondTime) * (1-ease(38,46,tick));
        // A thrown back, compressed, or levered spine remains one surface.
        bend = switch (move) {
            case CRUSH -> .31F;
            case KNEE -> -.24F;
            case VAULT -> .27F;
            case PRESS -> .22F;
            default -> 0;
        } * held * compliance;
        hinge.set(forward);
        if (move == HeavyConsumeMove.PRESS) hinge.set(across).mul(-1);
        if (move == HeavyConsumeMove.VAULT) hinge.set(forward).mul(-1).fma(.40F,across);
        attached = contact == null ? 0 : ease(0,2.4F,tick-contact.time)
                * (1-ease(38,46,tick)) * (second == null ? .45F*(1-ease(18,26,tick)) : 1);
    }

    private void chooseGrip(HeavyContact.Strike contact) {
        switch (move) {
            case LASH, ORIGINAL -> active.set(right);
            case BIND, FLURRY, CRUSH, KNEE -> active.set(left).lerp(right,.5F);
            default -> active.set(contact != null && contact.right ? right : left);
        }
        for (var p : parts) p.grip.set(active);
        if (!torn) return;
        if (move == HeavyConsumeMove.BIND || move == HeavyConsumeMove.FLURRY || move == HeavyConsumeMove.RAKE) {
            boolean positive = trace.spanAtStrike.dot(normal) >= 0;
            rightPart = positive ? 1 : 0;
            parts[rightPart].grip.set(right);
            parts[1-rightPart].grip.set(left);
        } else {
            parts[0].grip.set(left).lerp(right,.27F);
        }
    }
    void weigh(Vector3f p, int d) {
        if (!p.isFinite()) return;
        var piece = parts[d];
        piece.lower.min(p);
        piece.upper.max(p);
        piece.points++;
    }

    void release() {
        if (torn && (parts[0].points < 3 || parts[1].points < 3)) {
            // A grazing plane can put all valid faces on the positive
            // side. Reunite both envelopes before using index zero alone.
            parts[0].lower.min(parts[1].lower);
            parts[0].upper.max(parts[1].upper);
            parts[0].points += parts[1].points;
            parts[0].grip.set(active);
            torn = false;
            open = 0;
        }
        for (int d = 0; d < count(); d++) {
            var part = parts[d];
            if (part.points == 0) {
                part.lower.set(torso);
                part.upper.set(torso);
            }
            part.massCenter.set(part.lower).lerp(part.upper,.5F);
            // Keep the axis in stance space. A wrist can swing past the
            // player during recovery, but the trailing mass still goes inward.
            part.axis.set(unit(new Vector3f(sink).sub(part.massCenter),forward));
            float diameter = part.lower.distance(part.upper);
            part.inertia = Math.max(.28F, diameter * diameter / 12);
        }
        // The held piece, the line on screen and the leading pull must
        // all use one assignment even when the actor crosses both wrists.
        if (torn && (move == HeavyConsumeMove.LASH || move == HeavyConsumeMove.ORIGINAL)) {
            rightPart = trace.hit(1).hand.dot(normal) < pin.dot(normal) ? 0 : 1;
            parts[rightPart].grip.set(right);
            parts[1-rightPart].grip.set(left).lerp(right,.27F);
        }
        int leading = torn ? handPart(trace.hit(1).right) : 0;
        for (int d = 0; d < count(); d++) {
            var p = parts[d];
            // Draw before the elbow closes, with a later, heavier tail.
            float delay = torn && d != leading ? 1.80F : 0;
            float start = Math.min(37.55F, cue - (torn ? 1.48F : .56F)) + delay;
            if (move == HeavyConsumeMove.CRUSH) start = 36.15F;
            float finish = HunterConsume.COMPLETE_TICKS - (delay > 0 ? .10F : torn ? 1.05F : .34F);
            p.lag = Math.min(.29F,.13F+.083F*(float)Math.sqrt(p.inertia));
            p.flow = Math.max(0,Math.min(1,(tick-start)/(finish-start)));
            if (!torn) continue;
            // Approximate inertia about the centre of each released envelope.
            // A narrow torn flap yields faster than the supported torso.
            float sign = d == 0 ? -1 : 1;
            float inertia = (float)Math.sqrt(p.inertia);
            float other = (float)Math.sqrt(parts[1-d].inertia);
            float response = Math.max(.70F, Math.min(1.34F,2*other/(inertia+other)));
            float strength = trace.hit(1).force;
            float arc = Math.max(0, Math.min(1,age / 6.2F));
            float kick = switch (move) {
                case ORIGINAL -> .30F;
                case LASH -> .25F;
                case RAKE -> .285F;
                case BIND -> .42F;
                case FLURRY -> .38F;
                default -> 0;
            };
            float slip = move == HeavyConsumeMove.ORIGINAL ? .29F : move == HeavyConsumeMove.RAKE ? .13F : .115F;
            p.push.set(normal).mul(sign * kick * compliance).fma(sign * slip,glide);
            var grip = new Vector3f(p.grip).sub(pin);
            if (grip.lengthSquared()>1) grip.normalize();
            float pull = move == HeavyConsumeMove.LASH ? (d == leading ? .58F : .05F)
                    : move == HeavyConsumeMove.ORIGINAL ? .045F : move == HeavyConsumeMove.RAKE ? .34F : .24F;
            p.push.fma(pull * traction,grip).mul(response * strength * size);
            // A damped lateral release and a short ballistic arc. Support is
            // solved separately against all the vertices of this particular side.
            p.push.fma(.12F*response - .39F*arc*arc,up);
            var lever = new Vector3f(pin).sub(p.massCenter);
            var torque = lever.cross(p.push);
            float turn = Math.min(.38F, torque.length()*.24F/p.inertia);
            if (turn > 1e-4F) p.turn.rotationAxis(turn*open,torque.normalize());
            p.turn.rotateAxis(sign*.105F*open*response,glide);
            // Solve the residual error at the gripping triangle *after*
            // rotation. A direct claw carries the contact high with the arm.
            // Long flexible casts can remain taut at a much greater distance.
            float stiffness = switch (move) {
                case RAKE -> .94F;
                case BIND -> .60F;
                case LASH -> d == leading ? .37F : 0;
                case FLURRY -> .41F;
                default -> 0;
            };
            float constraint = stiffness * ease(0,2.8F,age) * (1-ease(39.7F,43.4F,tick));
            if (constraint > 0) {
                deform(pin,d,supported);
                var error = p.tension.set(p.grip).sub(supported);
                float limit = move == HeavyConsumeMove.RAKE ? .88F : .62F;
                if (error.lengthSquared()>limit*limit) error.normalize(limit);
                error.mul(constraint);
                // Crossing hands should not invert the exposed surface.
                float room = sign*(supported.dot(normal)-pin.dot(normal));
                float close = sign*error.dot(normal);
                float margin = .14F*open;
                if (room > margin && room+close < margin) error.fma(sign*(margin-room-close),normal);
            }
        }
    }

    /** The tear front travels along the stroke. Points beyond the front
     * stay coincident, including the cap and its attached fibres. */
    private float propagation(Vector3f p) {
        if (age >= 6.5F) return 1;
        float x = p.x-pin.x, y = p.y-pin.y, z = p.z-pin.z;
        float d = (float)Math.sqrt(x*x+y*y+z*z);
        float sweep = x*glide.x+y*glide.y+z*glide.z;
        float lag = Math.min(3.7F,Math.max(0,(d - .48F*sweep) / reach
                * (move==HeavyConsumeMove.ORIGINAL ? 2.6F : 4.05F)));
        return ease(0,move == HeavyConsumeMove.ORIGINAL ? 1.8F : 2.75F,age-lag);
    }

    private void deform(Vector3f p, int d, Vector3f out) {
        out.set(p);
        for (HeavyPressure field : loads) if (field != null) field.apply(p,out);
        float height = p.dot(up) - origin.dot(up);
        float brace = ease(.025F,.64F,height);
        if (bend != 0) {
            float leverage = Math.min(1.2F,Math.max(.05F,height/Math.max(.62F,torso.dot(up)-origin.dot(up))));
            float travel = bend * brace * leverage * size;
            out.fma(travel * (move == HeavyConsumeMove.KNEE ? -1 : 1),hinge);
            float drop = move == HeavyConsumeMove.CRUSH ? .91F : move == HeavyConsumeMove.KNEE ? .62F : .65F;
            out.fma(-travel * drop,up);
        }
        if (attached > 0) {
            // The gripped area leads the loose mass. Clamp the stretch of a
            // long lash instead of dragging the whole victim up to a flying fist.
            float r2 = p.distanceSquared(pin)/(reach*reach*.51F);
            if (r2 < 1) {
                var handle = torn ? parts[d].grip : active;
                float dx = handle.x-pin.x, dy = handle.y-pin.y, dz = handle.z-pin.z;
                float limit = move==HeavyConsumeMove.LASH ? .38F : move==HeavyConsumeMove.CRUSH ? .12F : .25F;
                float strain = limit * traction * brace * attached * (torn ? propagation(p) : 1) * (1-r2)*(1-r2)
                        / Math.max(.66F,(float)Math.sqrt(dx*dx+dy*dy+dz*dz));
                out.add(dx*strain,dy*strain,dz*strain);
            }
        }
        if (torn) {
            var piece = parts[d];
            float front = propagation(p);
            scratch.set(out).sub(piece.massCenter).rotate(piece.turn).add(piece.massCenter);
            out.lerp(scratch,front).fma(open*front,piece.push);
            float falloff = Math.max(0,1-p.distanceSquared(pin)/(reach*reach));
            out.fma(front*brace*(.37F+.63F*falloff*falloff),piece.tension);
        }
    }

    private final Vector3f supported = new Vector3f();

    void support(Vector3f p, int part) {
        if (!torn) return;
        deform(p,part,supported);
        var piece = parts[part];
        float base = Math.min(origin.dot(up),p.dot(up));
        piece.support = Math.max(piece.support,base-supported.dot(up));
    }

    Vector3f position(Vector3f source, int d, Vector3f output) {
        var p = parts[d];
        if (p.flow >= 1) return output.set(sink);
        // Callers may use the same scratch vector for input and output.
        if (source == output) source = supported.set(source);
        deform(source,d,output);
        if (torn && p.support > 0) output.fma(p.support * propagation(source),up);
        float height = output.dot(up)-origin.dot(up);
        float floor = Math.min(0,source.dot(up)-origin.dot(up));
        if (height < floor) output.fma(floor-height,up);
        if (p.flow <= 0) return output;
        // Follow a curved grip-to-chest path. First fold the loaded patch,
        // then the torso and finally the planted extremities. A bounded lag
        // prevents long legs from becoming stretched triangles at the end.
        float distance = Math.min(1,source.distance(pin)/reach);
        float delay = p.lag * distance;
        float phase = (p.flow-delay)/(1-delay);
        if (phase <= 0) return output;
        float pull = ease(0,1,phase);
        float shrink = ease(.12F,1,phase);
        float finish = move == HeavyConsumeMove.RAKE ? ease(.20F,.89F,phase) : ease(.34F,1,phase);
        // A head or long limb should not survive as a miniature rigid model
        // next to the chest. The neck of the stream travels outwards from
        // the grip. Compress across the draw axis before shortening along it.
        float neck = .94F*ease(.30F,.76F,phase);
        if (neck > 0) {
            float extent = (output.x-p.massCenter.x)*p.axis.x + (output.y-p.massCenter.y)*p.axis.y
                    + (output.z-p.massCenter.z)*p.axis.z;
            float tail = extent / (1+.16F*Math.abs(extent)/size);
            output.lerp(p.massCenter,neck).fma(neck*tail,p.axis);
        }
        // Carry the volume along the curve before compressing it. Distant
        // points retain their inertia instead of scaling about a moving hand.
        float arc = pull*(1-pull);
        output.mul(1-shrink).fma(shrink-pull,p.massCenter);
        output.fma(pull*(1-finish),p.grip).fma(pull*finish,sink);
        output.fma((.47F+.36F*distance)*arc*size,up);
        output.fma((d==0?-1:1)*arc*.31F,across);
        height = output.dot(up)-origin.dot(up);
        if (height < floor && sink.dot(up) >= origin.dot(up)) output.fma(floor-height,up);
        return output;
    }
}
