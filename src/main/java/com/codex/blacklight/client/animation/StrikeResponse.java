package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import com.codex.blacklight.combat.*;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.network.GunplayFeedbackPayload;
import com.codex.blacklight.network.InfectedImpactPayload;
import com.codex.blacklight.network.PhysicalFeedbackPayload;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.WeakHashMap;

/** A single load/release over the authored stroke. Event handlers own time. Rendering is read-only. */
public final class StrikeResponse {
    private static final Map<Player, Contact> CONTACTS = new WeakHashMap<>();
    private record Support(WeaponMove move, int hull, long token, double time) {}
    private static final Map<Player, Support> SUPPORTS = new WeakHashMap<>();
    record Contact(WeaponMove move, long started, double at, float force, float lift, boolean plate) {
        boolean matches(WeaponVisual v) {
            // Server resumes by advancing started by the actual hold, at most seven ticks.
            return !v.charging() && v.spec() == move && v.started() >= started && v.started() - started <= 7;
        }
    }
    private StrikeResponse() {}

    public static void body(ClientLevel level, InfectedImpactPayload p, double at) {
        if (p.strike() == FleshStrike.GENERIC || p.strike() == FleshStrike.QUILL) return;
        if (level.getEntity(p.attacker()) instanceof Player player) {
            var visual = visual(player);
            if (matches(visual.spec(), p.strike()))
                record(player, visual, at, p.size() + (p.charged() ? .38F : 0F), (float)(p.y() - player.getY()), false);
        }
    }
    public static void plate(ClientLevel level, GunplayFeedbackPayload p) {
        if (!HullImpact.validId(p.weapon())) return;
        var tool = HullImpact.byId(p.weapon());
        if (tool.thrown() || tool == HullImpact.BLAST || tool == HullImpact.SPIKE) return;
        if (level.getEntity((int)(p.seed() >>> 32)) instanceof Player player) {
            var visual = visual(player);
            if (tool.matches(visual.spec())) {
                double at=now(player);
                record(player, visual, at, p.size(), (float)(p.y() - player.getY()), true);
                if (AirDescent.owns(visual.spec()) && p.ny()>.62F && !visual.charging()
                        && level.getEntity(p.actor()) instanceof com.codex.blacklight.entity.MilitaryVehicle) {
                    var last=SUPPORTS.get(player);
                    if(last==null || last.move!=visual.spec() || at<last.time || at-last.time>2)
                        SUPPORTS.put(player,new Support(visual.spec(),p.actor(),p.seed(),at));
                }
            }
        }
    }
    static boolean matches(WeaponMove move, FleshStrike strike) {
        if (move == null || strike == FleshStrike.GENERIC || strike == FleshStrike.QUILL) return false;
        var expected = FleshStrike.of(move.form, move);
        if (strike == expected) return true;
        // A blunt face on the blade / claw has a fist receipt. Shared clips use equipped power.
        return strike == FleshStrike.FIST && (expected == FleshStrike.MUSCLE || expected == FleshStrike.EDGE
                || move.form == PowerForm.CLAWS)
                || move.shared() && expected == FleshStrike.FIST && strike == FleshStrike.MUSCLE;
    }

    /** Hard targets don't always have tissue or vehicle geometry. */
    public static void local(PhysicalFeedbackPayload p) {
        var player = Minecraft.getInstance().player;
        if (player == null || !p.combatImpact() || p.intensity() <= 0) return;
        var visual = visual(player);
        if (matches(visual.spec(), p.effect()))
            record(player, visual, now(player), p.intensity(), Float.NaN, false);
    }
    static boolean matches(WeaponMove move, PhysicalFeedbackPayload.Effect effect) {
        if (move == null || effect.pattern() != effect) return false;
        var form = move.form;
        return switch (effect) {
            case CLAW_HIT, CLAW_RETURN, CLAW_HEAVY -> move.shared() || form == PowerForm.CLAWS || form == PowerForm.TENDRILS;
            case WHIP_SNAP, WHIP_RETURN_SNAP -> form == PowerForm.WHIPFIST || form == PowerForm.TENDRILS;
            case HAMMER_IMPACT, HAMMER_SLAM -> form == PowerForm.HAMMERFISTS || move.quake() || move.shared() || move == WeaponMove.BULLETDIVE_DROP;
            case MUSCLE_IMPACT, UPPERCUT_LAUNCH -> move.shared() || form == PowerForm.MUSCLE_MASS;
            case BLADE_CUT, BLADE_RETURN, BLADE_HEAVY -> form == PowerForm.BLADE;
            default -> false;
        };
    }
    private static WeaponVisual visual(Player player) { return player.getData(ModAttachments.WEAPON_VISUAL); }
    private static double now(Player p) {
        return (double)p.level().getGameTime() + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
    }
    private static void record(Player player, WeaponVisual v, double at, float force, float height, boolean plate) {
        WeaponMove move = v.spec();
        if (move == null || v.charging() || v.traveling() || !Float.isFinite(force)) return;
        // Cross-packet delivery and several edges can describe the same contact.
        // Use the first onset and let the real point refine a provisional receipt only once.
        Contact old = CONTACTS.get(player);
        float lift = Float.isFinite(height) ? clamp(height / Math.max(.2F, player.getBbHeight()) * 2F - 1.1F) : Float.NaN;
        if (old != null && old.matches(v) && at >= old.at - 1) {
            if (!Float.isFinite(lift) || Float.isFinite(old.lift) || at - old.at > 2) return;
            at = old.at;
        }
        CONTACTS.put(player, new Contact(move, v.started(), at, Math.max(.45F, Math.min(1.7F, force)), lift, plate));
    }

    /** Called before ground/whip constraints in world space and directly on the viewmodel before projection. */
    public static void apply(LivingEntity entity, WeaponVisual v, BlacklightPose pose, float partial, boolean view) {
        if (!(entity instanceof Player player) || v.spec()==null || v.charging()) return;
        if (com.codex.blacklight.combat.AirDescent.owns(v.spec()) && !v.traveling()
                && !player.onGround() && v.attackPose()<0) {
            double flight=player.level().getGameTime()+partial-v.started()-Math.round(v.clipOffset()*20);
            if (flight>0 && v.clipOffset()<com.codex.blacklight.combat.CombatMotion.travelPose(v.spec()))
                descend(pose,v.spec(),(float)flight,view);
        }
        if (!view && AirDescent.owns(v.spec()) && !v.traveling() && !SUPPORTS.isEmpty()) {
            var support=SUPPORTS.get(player);
            if(support!=null && support.move==v.spec()){
                float age=(float)(player.level().getGameTime()-support.time+partial);
                if(age< -1 || age>=16)SUPPORTS.remove(player);
                else if(age>=0){
                    var hull=player.level().getEntity(support.hull);
                    var plate=hull==null?null:com.codex.blacklight.client.vehicle.HullKinetics.surface(hull,support.token);
                    if(plate!=null && plate.normal().y>.56){
                        var delta=plate.center().subtract(player.getPosition(partial));
                        float lower=supportGap(age,(float)-delta.y,(float)delta.horizontalDistanceSqr());
                        if(lower>0)pose.orElseEmpty("Root").translation().y-=lower/Math.max(.2F,.9375F*player.getScale());
                    }
                }
            }
        }
        if (CONTACTS.isEmpty()) return;
        var c = CONTACTS.get(player);
        if (c == null || !c.matches(v)) return;
        if (!view && c.plate && HullImpact.brace(c.move)) return; // HammerPlatePose owns this hand.
        float age = (float)(player.level().getGameTime() - c.at + partial);
        layer(pose, c, age, view);
    }

    // Follow the visible armor, including suspension, only while the
    // player is pressing on this particular plate. The collision box stays put.
    static float supportGap(float age,float gap,float distance2){
        if(!(age>=0 && age<16 && gap>0 && gap<1.18F && distance2>=0 && distance2<2.25F))return 0;
        return Math.min(.74F,gap)*smooth(age/1.45F)*(1-smooth((age-8)/8))
                *(1-smooth((distance2-.81F)/1.44F))*(1-smooth((gap-.93F)/.25F));
    }

    private static void descend(BlacklightPose pose, WeaponMove move, float ticks, boolean view) {
        boolean blade=move==WeaponMove.BLADE_DIVE;
        float load=smooth(ticks/5F), follow=smooth((ticks-2)/8F);
        float wind=load*(float)Math.sin(.43*ticks);
        // The forearm follows the shoulder. The lag peaks before the final extension.
        float drive=.113F*load-.059F*follow+.013F*wind;
        float strength=view?.53F:1F;
        rotate(pose,"Shoulder_R",drive*strength,0,blade?-.033F*load:0);
        if (!blade)rotate(pose,"Shoulder_L",drive*strength,0,0);
        if (view)return;
        rotate(pose,"Torso",-.127F*load-.041F*follow,blade?.065F*load:0,blade?-.044F*load:0);
        rotate(pose,"Chest",-.058F*load+.014F*wind,0,0);
        rotate(pose,"Head",.119F*load,0,0);
        rotate(pose,"Thigh_L",-.102F*follow+.028F*wind,0,.045F*load);
        rotate(pose,"Thigh_R",.154F*load+.023F*wind,0,-.05F*load);
    }

    static float length(WeaponMove move) {
        if (move.airCombo()) return move == WeaponMove.AIR_AUTO4 ? 2.1F : 1.35F;
        return switch (move.form) {
            case CLAWS -> move.uncharged() == WeaponMove.CLAW_AUTO3 ? 1.95F : 1.4F;
            case HAMMERFISTS -> 3.2F;
            case BLADE -> 2F;
            case TENDRILS, WHIPFIST -> 1.8F;
            default -> 2.2F;
        };
    }
    static boolean left(WeaponMove base) {
        return switch (base) {
            case CLAW_AUTO2, CLAW_SPRINT, MUSCLE_CROSS, MUSCLE_RUSH, MUSCLE_UPPERCUT,
                 HAMMER_HOOK, HAMMER_COMBO_D, TENDRIL_SLASH_1, AIR_AUTO2, AIR_LAUNCH_FOLLOW,
                 COMBO_SPIN_LEFT -> true;
            default -> false;
        };
    }
    private static float clamp(float v) {return Math.max(-1F, Math.min(1F,v));}
    private static float smooth(float x) {return x <= 0 ? 0 : x >= 1 ? 1 : x*x*(3-2*x);}
    static float pulse(float phase, float peak) {
        return phase < peak ? smooth(phase / peak) : smooth((1 - phase) / (1 - peak));
    }
    private static void rotate(BlacklightPose pose, String bone, float x, float y, float z) {
        pose.orElseEmpty(bone).rotation().rotateXYZ(x, y, z);
    }
    static void layer(BlacklightPose pose, Contact c, float age, boolean view) {
        float length = length(c.move);
        if (age <= 0 || age >= length) return;
        float t = age / length;
        WeaponMove base = c.move.uncharged();
        boolean left = left(base);
        float s = left ? -1F : 1F;
        float bend = Float.isFinite(c.lift) ? c.lift : 0;
        float weight = .60F + .4F * (c.force - .45F) / 1.25F;
        float pop = pulse(t, .21F), follow = pulse(t, .46F), release = pulse((t-.43F)/.57F,.40F);
        // The wrist yields first. The centre of mass keeps moving; the pull-out crosses neutral.
        if(c.plate)weight*=1.26F;
        float pressure = (pop-.22F*release) * weight;
        float drive = (follow-.12F*release) * weight;
        float scale = (float)(Math.PI/180) * (view ? .76F : 1F);
        float arm, wrist, shoulder, yaw, pitch, lean;
        switch (c.move.form) {
            case HAMMERFISTS -> {
                arm = -(8F+6F*(weight-.6F)/.4F)*(pulse(t,.30F)-.23F*release);
                shoulder = 5.8F*drive;
                wrist = 3.6F*pressure;
                yaw = -s*3.6F*drive;
                pitch = (3.4F-2.8F*bend)*drive;
                lean = s*1.8F*drive;
            }
            case CLAWS -> {
                boolean rake = base==WeaponMove.CLAW_AUTO3;
                arm = -3.4F*pressure;
                wrist = -s*(2F+2F*(weight-.6F)/.4F)*(pop-.29F*release);
                shoulder = (rake ? 5.2F : 2.7F)*drive;
                yaw = s*(rake ? 5.6F : 2.6F)*drive;
                pitch = (rake ? 2.8F : 1.25F)*drive;
                lean = s*1.8F*pressure;
            }
            case BLADE -> {
                float sweep = base==WeaponMove.BLADE_RETURN || base==WeaponMove.BLADE_COMBO_C2 ? -1F : 1F;
                arm = -3.8F*pressure;
                wrist = -sweep*4F*pressure;
                shoulder = 3.2F*drive;
                yaw = sweep*4.2F*drive;
                pitch = 1.9F*drive;
                lean = sweep*2.1F*pressure;
            }
            case WHIPFIST, TENDRILS -> {
                arm = -4.1F*pressure;
                wrist = -s*(4.9F*pop-3.3F*release)*weight;
                shoulder = 4.2F*(pop-.82F*release)*weight;
                yaw = s*3.6F*(follow-.88F*release)*weight;
                pitch = (2F-2F*bend)*pressure;
                lean = -s*1.5F*drive;
            }
            default -> {
                boolean upper = base == WeaponMove.MUSCLE_UPPERCUT || base == WeaponMove.COMBO_FLOAT;
                arm = (5F+4F*(weight-.6F)/.4F)*(follow-.22F*release);
                shoulder = 4.7F*drive;
                wrist = -s*1.9F*pressure;
                yaw = -s*4.7F*drive;
                pitch = (upper ? -5.4F : 2.6F-2F*bend)*drive;
                lean = s*1.6F*pressure;
            }
        }
        boolean down=com.codex.blacklight.combat.AirDescent.owns(c.move) || c.move==WeaponMove.AIR_AUTO4;
        if(down){
            pitch+=6.5F*drive;
            arm-=2.8F*pressure;
        }
        float torso = scale * (c.move.aerial() && !down ? .62F : 1F);
        rotate(pose, "Torso", torso*pitch*.32F, torso*yaw*.39F, 0);
        rotate(pose, "Chest", torso*pitch*.68F, torso*yaw*.61F, torso*lean);
        if (!view) rotate(pose, "Head", -torso*pitch*.47F, -torso*yaw*.55F, -torso*lean*.55F);
        switch (base) {
            case AIR_KICK, COMBO_KICK1, COMBO_KICK2, COMBO_KNEE, COMBO_SPIN, COMBO_SPIN_LEFT, COMBO_AXE,
                 GROUND_STOMP -> {
                if (!view) rotate(pose, base==WeaponMove.COMBO_KICK2 || base==WeaponMove.COMBO_SPIN_LEFT ?
                    "Thigh_L" : "Thigh_R", -4.5F*pressure*scale, 0, lean*scale);
                return;
            }
            default -> {}
        }
        arm(pose, left, scale, shoulder, arm, wrist, bend, c.move.form==com.codex.blacklight.power.PowerForm.HAMMERFISTS);
        if (base==WeaponMove.HAMMER_DROP || base==WeaponMove.AIR_GROUND_POUND)
            arm(pose,!left,scale,shoulder,arm,-wrist,bend,base==WeaponMove.HAMMER_DROP);
        if (base == WeaponMove.TENDRIL_CROSS_TEAR || base == WeaponMove.TENDRIL_BLACK_HOLE
                || base==WeaponMove.TENDRIL_AIR_WEB || base==WeaponMove.CLAW_POUNCE
                || base==WeaponMove.COMBO_CLAP || base==WeaponMove.AIR_CLAP)
            arm(pose, !left, scale, shoulder, arm, -wrist, bend, false);
    }
    private static void arm(BlacklightPose pose, boolean left, float scale, float shoulder,
                            float elbow, float wrist, float bend, boolean hammer) {
        float side = left ? -1 : 1;
        rotate(pose, left ? "Shoulder_L" : "Shoulder_R", shoulder*scale, -side*shoulder*.42F*scale, 0);
        if (hammer) {
            flex(pose,left,-elbow*scale);
            rotate(pose, left ? "Tool_L" : "Tool_R", 0, wrist*.4F*scale, wrist*.46F*scale);
            return;
        }
        rotate(pose, left ? "Arm_L" : "Arm_R", elbow*scale, wrist*.39F*scale, bend*side*elbow*.21F*scale);
        rotate(pose, left ? "Hand_L" : "Hand_R", -elbow*.22F*scale, wrist*.5F*scale, wrist*.85F*scale);
    }
    private static final class Bind {
        static final Quaternionf LEFT = rotation(true), RIGHT = rotation(false);
        private static Quaternionf rotation(boolean left) {
            var skeleton = BlacklightSkeleton.get();
            return (left ? skeleton.handL : skeleton.handR).getLocalTransform()
                    .getUnnormalizedRotation(new Quaternionf()).normalize();
        }
    }

    /** Arm -> Hand -> Tool is the shoulder/elbow/wrist chain. Fold around the authored
     * elbow plane and compensate at the shoulder in proportion to the two bind lengths.
     * Elbow_L/R is a separate mesh helper, rotating it alone cannot compress the fist. */
    static void flex(BlacklightPose pose, boolean left, float angle) {
        var lower = pose.orElseEmpty(left ? "Hand_L" : "Hand_R").rotation();
        var upper = pose.orElseEmpty(left ? "Arm_L" : "Arm_R").rotation();
        var basis = new Quaternionf(left ? Bind.LEFT : Bind.RIGHT).mul(lower).normalize();
        var line = basis.transform(new Vector3f(0,1,0));
        float span = (float)Math.sqrt(line.x*line.x+line.z*line.z);
        float folded = (float)Math.atan2(span,line.y);
        // Unload to a straight arm at most, and never tighten a fully folded elbow.
        angle=Math.max(-folded, Math.min(angle, Math.max(0, 2.65F-folded)));
        if (angle==0) return;
        Vector3f axis=span<.0001F ? new Vector3f(-1,0,0) : new Vector3f(line.z/span,0,-line.x/span);
        upper.rotateAxis(-angle*(.27F/.57F),axis);
        basis.conjugate().transform(axis);
        lower.rotateAxis(angle,axis);
    }
}
