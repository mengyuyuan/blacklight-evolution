package com.codex.blacklight.animation;

import com.codex.blacklight.combat.MotionResources;
import com.codex.blacklight.combat.LocalWeaponMotion;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** All animation data is resolved from Blacklight resources; external mod namespaces are never followed. */
public final class MotionLibrary {
    private record Definition(MatrixMotionClip clip, float transition, float nominalSpeed) {}
    private static final Map<String, Optional<Definition>> CLIPS = new ConcurrentHashMap<>();
    private MotionLibrary() {}

    public static String resolve(PlayerAction action) {
        return switch (action) {
            case IDLE, CLAW_IDLE -> "basic_idle";
            case CLAW_WALK -> "basic_walk";
            case CLAW_SPRINT -> "basic_sprint";
            case CHARGED_JUMP -> "basic_jump_charge";
            case JUMP_RISE -> "basic_jump_rise";
            case JUMP_FALL -> "basic_fall";
            case WALL_RUN -> "basic_wall_run_up";
            case WALL_CLIMB -> "basic_wall_climb_up";
            case WALL_CLING -> "basic_wall_cling";
            case WALL_LEAP -> "basic_wall_leap";
            case WALL_MANTLE -> "basic_wall_mantle";
            case WALL_VAULT -> "basic_wall_vault";
            case WALL_TOP -> "basic_wall_top";
            case PARKOUR_SMALL -> "basic_parkour_small";
            case GLIDE -> "basic_glide_forward";
            case CLAW_AUTO_1 -> "legacy_claw_auto1";
            case CLAW_AUTO_2 -> "legacy_claw_auto2";
            case CLAW_AUTO_3 -> "legacy_claw_auto3";
            case CLAW_GROUNDSPIKE -> "legacy_claw_groundspike";
            case CLAW_SPRINT_ATTACK -> "legacy_claw_sprint_attack";
            case CLAW_DASHING_SLICE -> "legacy_claw_dashing_slice";
            case CONSUME -> "consume_claws_actor";
            case CONSUME_NORMAL -> "consume_normal_actor";
            case CONSUME_HAMMER -> "consume_hammer_actor";
            case CONSUME_BLADE -> "consume_blade_actor";
            case CONSUME_WHIP -> "consume_whip_actor";
            case CONSUME_MUSCLE -> "consume_muscle_actor";
            case CONSUME_LARGE -> "consume_large_actor";
            case CONSUME_LARGE_CLAWS -> "consume_large_claws_actor";
            case CONSUME_LARGE_HAMMER -> "consume_large_hammer_actor";
            case CONSUME_LARGE_MUSCLE -> "consume_large_muscle_actor";
            case CONSUME_LARGE_WHIP -> "consume_large_whip_actor";
            case AIR_DASH -> "basic_air_dash";
            case AIR_DASH_BRAKE -> "basic_air_dash_brake";
            case LAND_MOVING -> "basic_land_moving";
            case LAND_LIGHT -> "basic_land_light";
            case LAND_HEAVY -> "basic_land_heavy";
            case LAND_DEVASTATING -> "basic_land_devastating";
            case TACTICAL_HOP -> "basic_dodge_roll";
            case GRAB_THROW -> com.codex.blacklight.combat.GrabThrowMotion.RELEASE_KEY;
            default -> action.name().toLowerCase(java.util.Locale.ROOT);
        };
    }
    public static String canonical(String id) {
        if (id == null) throw new IllegalArgumentException("Missing motion key");
        if (id.equals("groundspike") || id.equals("ground_spike")) return "legacy_claw_groundspike";
        if (id.equals("charged_jump")) return "basic_jump_charge";
        // Called by every pose and weapon pass. Keep the ASCII resource key
        // contract without creating a Pattern and a Matcher at each sample.
        if (!validKey(id)) throw new IllegalArgumentException("Invalid Blacklight motion key: " + id);
        return id;
    }
    private static boolean validKey(String id) {
        if (id.isEmpty() || id.length()>80) return false;
        for (int i=0;i<id.length();i++) {
            char c=id.charAt(i);
            if (c!='_' && !(c>='a' && c<='z') && !(c>='0' && c<='9')) return false;
        }
        return true;
    }
    public static Optional<MatrixMotionClip> find(String id) { return definition(id).map(Definition::clip); }
    public static MatrixMotionClip clip(String id) { return find(id).orElseThrow(() -> new IllegalStateException("Missing Blacklight motion: " + id)); }
    public static float duration(String id) { return clip(id).duration(); }
    public static float transition(String id) { return definition(id).orElseThrow().transition(); }
    /** Blocks per game tick at the source clip's authored forward/tangent stride. */
    public static float nominalSpeed(String id) { return definition(id).orElseThrow().nominalSpeed(); }
    public static BlacklightPose pose(String id, float seconds, boolean loop) {
        if (id.equals("hammer_quake_charge") || id.equals("hammer_quake") || id.equals("hammer_quake_charged")) {
            boolean charge=id.equals("hammer_quake_charge");
            float frame=hammerSourceFrame(seconds,charge);
            var rig=BlacklightSkeleton.get();
            var source=clip("hammer_ground_stroke");
            var stroke=rig.localPose(source,frame/30F,false);
            if(id.equals("hammer_quake") && seconds>=.10F && seconds<.10F+1F/30) {
                var windup=rig.localPose(source,3F/30,false);
                return BlacklightPose.interpolatePose(windup,stroke,(seconds-.10F)*30);
            }
            if(!charge && seconds>3.10F) {
                var idle=rig.localPose(clip("basic_idle_hammer"),seconds-3.10F,true);
                return BlacklightPose.interpolatePose(stroke,idle,net.minecraft.util.Mth.clamp((seconds-3.10F)/.20F,0,1));
            }
            return stroke;
        }
        var body=BlacklightSkeleton.get().localPose(clip(id),seconds,loop);
        // The player already follows the server's ballistic path. Keep the
        // same calibrated hand/edge in both the sweep and the rendered pose.
        if(id.equals("blade_dive") || id.equals("blade_dive_charge") || id.equals("hammer_drop"))
            PlungeSupport.align(body,id,seconds);
        return id.startsWith("spines_")?ScapulaCycle.pose(id,seconds,body):body;
    }
    static float hammerReleaseSeconds(float seconds) {
        return hammerSourceFrame(seconds,false)/30F;
    }
    // P1 drop_swing FIG runs one P3D clip at different speeds for windup, hold,
    // release and transition_to_idle. The independent ground-hit clock is in game seconds.
    private static float hammerSourceFrame(float seconds,boolean charge) {
        if(seconds<.10F)return Math.max(0,seconds)*30;
        if(charge)return 3+7*Math.min(1,(seconds-.10F)/(2F/3));
        if(seconds<.60F)return 10+(seconds-.10F)*90;
        if(seconds<43F/30)return 55+(seconds-.60F)*(41F/(25F/30));
        if(seconds<2.10F)return 96+(seconds-43F/30)*36;
        return 120+50*Math.min(1,(seconds-2.10F)/(35F/30));
    }
    public static boolean looping(String id) {
        String key = canonical(id);
        return key.startsWith("basic_idle") || key.equals("basic_walk") || key.equals("basic_run")
                || key.startsWith("basic_sprint") && !key.endsWith("brake")
                || key.equals("basic_fall") || key.startsWith("basic_wall_run")
                || key.startsWith("basic_wall_climb") || key.equals("basic_wall_cling")
                || key.startsWith("basic_glide") || key.endsWith("grab_hold") || key.equals("grab_blade_hold");
    }
    private static Optional<Definition> definition(String id) { String source=LandingMotionPolicy.ROLL.equals(id)?"basic_dodge_roll":canonical(id);
        return CLIPS.computeIfAbsent(ScapulaCycle.sourceKey(source), MotionLibrary::read); }
    private static final java.util.Set<String> WARMED = ConcurrentHashMap.newKeySet();
    private static final java.util.concurrent.ExecutorService WARMER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        var thread = new Thread(r, "blacklight-motion-warm"); thread.setDaemon(true); thread.setPriority(Thread.MIN_PRIORITY); return thread;
    });
    /**
     * Consume clips are 100-400 KB of compact JSON; parsing one on first use stalled the
     * frame that confirmed the consume by 100-200 ms. Parse the form's scene clips in the
     * background as soon as the form is worn. CLIPS.computeIfAbsent makes a caller that
     * arrives mid-parse wait for that single result instead of parsing it twice.
     */
    public static void warmConsume(com.codex.blacklight.power.PowerForm form) {
        if (form == null || !WARMED.add(form.name())) return;
        var ids = new java.util.LinkedHashSet<String>();
        for (int variant : com.codex.blacklight.combat.ConsumeVariant.variants(form))
            for (boolean large : new boolean[]{false, true}) {
                String key = com.codex.blacklight.combat.ConsumeSequence.clipKey(form, large, variant);
                ids.add("consume_" + key + "_actor"); ids.add("consume_" + key + "_victim");
            }
        for (String id : new String[]{"consume_capture_actor", "consume_capture_victim", "consume_hold_actor", "consume_hold_victim", "consume_leg_slam_actor", "consume_leg_slam_victim"}) ids.add(id);
        for (String id : ids) WARMER.execute(() -> { try { com.codex.blacklight.combat.LocalVisualMotion.find(id); } catch (RuntimeException ignored) { } try { definition(id); } catch (RuntimeException ignored) { } });
    }
    private static Optional<Definition> read(String id) {
        Optional<JsonObject> data = id.startsWith("legacy_")
                ?resource("/assets/blacklight/native_animations/biped/combat/"+id.substring(7)+".json")
                :LocalWeaponMotion.loadedProfile(id).or(() -> MotionResources.read(id+".json",8*1024*1024));
        if (data.isEmpty()&&!id.startsWith("legacy_")) data = resource("/assets/blacklight/authored_motions/" + id + ".json");
        if (data.isEmpty()) data = resource("/assets/blacklight/native_animations/biped/combat/" + id + ".json");
        if (data.isEmpty()) data = resource("/assets/blacklight/native_animations/biped/action/" + id + ".json");
        return data.map(json -> {
            float transition = json.has("blacklight") ? json.getAsJsonObject("blacklight").get("transitionSeconds").getAsFloat() : .06F;
            var matrix = json.has("format") && "ATTRIBUTES".equalsIgnoreCase(json.get("format").getAsString()) ? attributes(json) : json;
            var clip=MatrixMotionClip.parse(matrix);
            if(id.startsWith("basic_"))clip=clip.stabilizeLegPoles(BlacklightSkeleton.get());
            float nominal=0;
            if(clip.joints().contains("Coord")&&clip.duration()>0) {
                var start=clip.sample("Coord",0,false).getTranslation(new Vector3f());
                var finish=clip.sample("Coord",clip.duration(),false).getTranslation(new Vector3f());
                nominal=start.distance(finish)*.9375F/(clip.duration()*20);
            }
            return new Definition(clip,transition,nominal);
        });
    }
    private static Optional<JsonObject> resource(String path) {
        try (var input = MotionLibrary.class.getResourceAsStream(path)) {
            if (input == null) return Optional.empty();
            return Optional.of(JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (java.io.IOException e) { throw new IllegalStateException("Cannot read " + path, e); }
    }
    private static JsonObject attributes(JsonObject source) {
        var result = source.deepCopy(); result.addProperty("format", "MATRIX");
        var skeleton = BlacklightSkeleton.get();
        for (var item : result.getAsJsonArray("animation")) {
            var track = item.getAsJsonObject(); String name = track.get("name").getAsString();
            var frames = new JsonArray();
            for (var frame : track.getAsJsonArray("transform")) {
                var value = frame.getAsJsonObject(); var loc = value.getAsJsonArray("loc");
                var rot = value.getAsJsonArray("rot"); var sca = value.getAsJsonArray("sca");
                var delta = new Matrix4f().translationRotateScale(
                        new Vector3f(loc.get(0).getAsFloat(), loc.get(1).getAsFloat(), loc.get(2).getAsFloat()),
                        new Quaternionf(rot.get(1).getAsFloat(), rot.get(2).getAsFloat(), rot.get(3).getAsFloat(), rot.get(0).getAsFloat()).normalize(),
                        new Vector3f(sca.get(0).getAsFloat(), sca.get(1).getAsFloat(), sca.get(2).getAsFloat()));
                var bone = skeleton.searchJointByName(name);
                var matrix = bone == null ? delta : bone.getLocalTransform().mul(delta);
                if (name.equals("Root")) matrix = new Matrix4f().rotateX((float)Math.PI / 2).mul(matrix);
                var values = new JsonArray();
                for (float number : matrix.transpose().get(new float[16])) values.add(number);
                frames.add(values);
            }
            track.add("transform", frames);
        }
        return result;
    }
    /** Validate required independent runtime assets at setup rather than silently substituting missing actions. */
    public static void requireInstalled() {
        long start = System.nanoTime();
        // Do this before WeaponMove initializes. Its enum constructors require a fully parsed
        // timing definition and previously serialized every compressed profile on the setup thread.
        var preload=profileIndex();
        loadParallel(preload, LocalWeaponMotion::find);
        if(!preload.isEmpty())com.codex.blacklight.BlacklightNeoMod.LOGGER.info(
                "Prepared {} indexed weapon profiles in {} ms",preload.size(),(System.nanoTime()-start)/1_000_000L);
        var required = new LinkedHashSet<String>();
        for(String hand:new String[]{"one","two"})for(String phase:new String[]{"pickup","hold","charge","release"})required.add("block_throw_"+hand+"_"+phase);
        required.add(com.codex.blacklight.combat.GrabThrowMotion.CHARGE_KEY);
        required.add(com.codex.blacklight.combat.GrabThrowMotion.RELEASE_KEY);
        boolean extension = skillExtensionInstalled();
        for (var action : PlayerAction.values()) required.add(resolve(action));
        for(var form:new com.codex.blacklight.power.PowerForm[]{com.codex.blacklight.power.PowerForm.NONE,com.codex.blacklight.power.PowerForm.CLAWS,com.codex.blacklight.power.PowerForm.WHIPFIST})
            for(int variant:com.codex.blacklight.combat.ConsumeVariant.variants(form)) {
                String key=com.codex.blacklight.combat.ConsumeSequence.key(form,variant);
                required.add("consume_"+key+"_actor");required.add("consume_"+key+"_victim");
                if(com.codex.blacklight.combat.ConsumeReceiverScene.profile(form,false,variant)==null)
                    throw new IllegalStateException("Missing consume scene events: "+key);
            }
        required.add("consume_leg_slam_actor");required.add("consume_leg_slam_victim");
        for(String key:new String[]{"carry_sprint","carry_air","air_throw"})for(String role:new String[]{"actor","victim"})required.add("consume_"+key+"_"+role);
        for(boolean two:new boolean[]{false,true}){
            required.add(com.codex.blacklight.combat.BlockThrowMotion.key(two,"slam"));
        }
        var moves = com.codex.blacklight.combat.WeaponMove.values();
        long indexed = System.nanoTime();
        for (var move : moves) {
            if (!extension && skillMotion(move.id)) continue;
            required.add(move.id);
            LocalWeaponMotion.find(move.id)
                    .flatMap(LocalWeaponMotion.Definition::charge)
                    .ifPresent(charge -> required.add(charge.animation()));
        }
        for (String key : new String[]{"utility_armor_transform", "utility_armor_idle", "utility_shield_deploy", "utility_shield_hit", "basic_wall_top", "basic_parkour_small", "basic_idle_tendril"}) required.add(key);
        if (extension) for (String key : new String[]{"dev_critical_pain_aim_up","dev_critical_pain_aim_down","dev_air_critical_pain_aim_up","dev_air_critical_pain_aim_down"}) required.add(key);
        else com.codex.blacklight.BlacklightNeoMod.LOGGER.info("Base motion profile installed; formal Devastators and Bulletdive require the complete skill extension");
        loadParallel(required, MotionLibrary::clip);
        com.codex.blacklight.combat.AerialCarryMotion.releaseTick();
        for (boolean two : new boolean[]{false, true}) com.codex.blacklight.combat.BlockSlamMotion.releaseTick(two);
        com.codex.blacklight.BlacklightNeoMod.LOGGER.info(
                "Validated {} required motions (profiles and scene events {} ms, poses and release timings {} ms)",
                required.size(), (indexed - start) / 1_000_000L, (System.nanoTime() - indexed) / 1_000_000L);
    }

    /** Only read immutable motion data here. All tasks finish before setup returns,
     * including on failure. Keep a serial path for small dedicated servers. */
    private static Set<String> profileIndex() {
        // A developer-selected directory continues to completely replace the bundled profile.
        if(System.getProperty(LocalWeaponMotion.DIRECTORY_PROPERTY)!=null)return Set.of();
        try(var in=MotionLibrary.class.getResourceAsStream("/blacklight/weapon-profiles-v1.txt")){
            if(in==null)return Set.of();
            var ids=new LinkedHashSet<String>();
            try(var lines=new java.io.BufferedReader(new java.io.InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8))){
                for(String id;(id=lines.readLine())!=null;){
                    if(!validKey(id) || ids.size()>=1024)return Set.of();
                    ids.add(id);
                }
            }
            return ids;
        } catch(java.io.IOException ex){
            return Set.of();
        }
    }

    private static void loadParallel(Set<String> keys,java.util.function.Consumer<String> workItem) {
        if(keys.isEmpty())return;
        int workers = Math.min(3, Runtime.getRuntime().availableProcessors() / 2);
        if (workers < 2) {
            keys.forEach(workItem);
            return;
        }
        BlacklightSkeleton.get();
        var pool = Executors.newFixedThreadPool(workers, work -> {
            var thread = new Thread(work, "blacklight-motion-setup");
            thread.setDaemon(true);
            return thread;
        });
        try {
            var jobs = keys.stream().map(key -> CompletableFuture.runAsync(() -> workItem.accept(key), pool))
                    .toArray(CompletableFuture<?>[]::new);
            CompletableFuture.allOf(jobs).join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof RuntimeException cause) throw cause;
            if (failure.getCause() instanceof Error cause) throw cause;
            throw failure;
        } finally {
            pool.shutdown();
        }
    }
    private static boolean skillMotion(String id) { return id.startsWith("dev_") || id.equals("bulletdive_drop"); }
    /** Absence is a supported baseline; a partially supplied extension is an installation error. */
    public static boolean skillExtensionInstalled() {
        String[] keys={"dev_groundspike","dev_air_groundspike","dev_tendril","dev_air_tendril","dev_critical_pain","dev_air_critical_pain","bulletdive_drop"};
        boolean any=false;
        for (String key:keys) any |= find(key).isPresent();
        if (!any) return false;
        for (String key:keys) { clip(key); clip(key+"_charge"); }
        return true;
    }
}
