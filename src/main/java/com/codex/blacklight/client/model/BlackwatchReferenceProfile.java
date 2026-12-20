package com.codex.blacklight.client.model;

import com.google.gson.*;
import com.codex.blacklight.client.model.BlackwatchRigPose.Vec;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Loads the production export, not a documentation copy or a silently invented fallback. */
public final class BlackwatchReferenceProfile {
    public static final String SOURCE_SHA="4d1b2213f160aa7a5ece31131c77102d654474277b46a6f93c8624cba71b4696";
    private final JsonObject root;
    private final Map<String,JsonObject> bones;
    private record Animation(double length,boolean looping,Map<String,Map<String,Track>> bones){}
    private final Map<String,Animation> animations;
    private BlackwatchReferenceProfile(){
        try(var input=BlackwatchReferenceProfile.class.getResourceAsStream("/assets/blacklight/military/reference-rig.json")){
            if(input==null)throw new IllegalStateException("Missing production Blackwatch reference rig");
            root=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject();
            if(root.get("schema").getAsInt()!=1||!SOURCE_SHA.equals(root.get("source_sha256").getAsString()))throw new IllegalStateException("Unreviewed Blackwatch reference rig revision");
            var map=new LinkedHashMap<String,JsonObject>();for(var value:root.getAsJsonArray("bones")){var b=value.getAsJsonObject();map.put(b.get("name").getAsString(),b);}bones=Collections.unmodifiableMap(map);
            var compiled=new HashMap<String,Animation>();
            for(var animation:root.getAsJsonObject("animations").entrySet()){
                var a=animation.getValue().getAsJsonObject();var boneMap=new HashMap<String,Map<String,Track>>();
                double length=a.get("length").getAsDouble();
                boolean looping="loop".equals(a.get("loop").getAsString());
                boolean repeat=looping&&length>0&&!animation.getKey().startsWith("shoot_");
                for(var bone:a.getAsJsonObject("bones").entrySet()){
                    var channels=new HashMap<String,Track>();
                    for(var channel:bone.getValue().getAsJsonObject().entrySet()){
                        var keys=channel.getValue().getAsJsonArray();var times=new double[keys.size()];var values=new Vec[keys.size()];
                        for(int i=0;i<keys.size();i++){var k=keys.get(i).getAsJsonObject();times[i]=k.get("time").getAsDouble();var v=vector(k.getAsJsonArray("value"));values[i]=new Vec(v[0],v[1],v[2]);}
                        channels.put(channel.getKey(),new Track(times,values,length,repeat));
                    }boneMap.put(bone.getKey(),Collections.unmodifiableMap(channels));
                }compiled.put(animation.getKey(),new Animation(length,looping,Collections.unmodifiableMap(boneMap)));
            }animations=Collections.unmodifiableMap(compiled);
        }catch(IOException failure){throw new IllegalStateException("Cannot load Blackwatch reference profile",failure);}
    }
    private static final class Holder {static final BlackwatchReferenceProfile VALUE=new BlackwatchReferenceProfile();}
    public static BlackwatchReferenceProfile load(){return Holder.VALUE;}
    public double[] vector(String key){return vector(root.getAsJsonObject("native").getAsJsonArray(key));}
    public double number(String key){return root.getAsJsonObject("native").get(key).getAsDouble();}
    public double duration(String animation){var value=animations.get(animation);return value==null?0:value.length;}
    public double[] firstPersonGrip(String weapon,boolean support){
        for(var entry:root.getAsJsonArray("firstperson_models")){
            var model=entry.getAsJsonObject();if(model.get("weapon").getAsString().equals(weapon))return vector(model.getAsJsonArray(support?"support_grip":"main_grip"));
        }throw new IllegalArgumentException("Unknown production firearm grip: "+weapon);
    }
    public double[] boneRotation(String name){return vector(bones.get(name).getAsJsonArray("rotation"));}
    public int[] armUv(boolean left,boolean lower){var values=root.getAsJsonObject("native").getAsJsonObject("arm_uv").getAsJsonArray((left?"left":"right")+(lower?"_lower":"_upper"));return new int[]{values.get(0).getAsInt(),values.get(1).getAsInt()};}
    public record WeaponPart(String name,float[] box,int u,int v){}
    /** Eight independent light meshes, with materials sampled from the authorised source. */
    public Map<String,List<WeaponPart>> weapons(){
        var result=new LinkedHashMap<String,List<WeaponPart>>();
        for(var weapon:root.getAsJsonObject("weapons").entrySet()){
            var parts=new ArrayList<WeaponPart>();
            for(var element:weapon.getValue().getAsJsonArray()){
                var p=element.getAsJsonObject();var box=new float[6];for(int i=0;i<6;i++)box[i]=p.getAsJsonArray("box").get(i).getAsFloat();
                var uv=p.getAsJsonArray("uv");parts.add(new WeaponPart(p.get("name").getAsString(),box,uv.get(0).getAsInt(),uv.get(1).getAsInt()));
            }result.put(weapon.getKey(),List.copyOf(parts));
        }return Collections.unmodifiableMap(result);
    }
    private static double[] vector(JsonArray value){return new double[]{value.get(0).getAsDouble(),value.get(1).getAsDouble(),value.get(2).getAsDouble()};}
    /** A fixed joint channel can be bound once and sampled without creating arrays. */
    static final class Track {
        private static final Vec ZERO=new Vec(0,0,0);
        private final double[] times;
        private final Vec[] keys;
        private final double length;
        private final boolean loop;

        private static final Track EMPTY=new Track(new double[0],new Vec[0],0,false);
        private Track(double[] times,Vec[] keys,double length,boolean loop){
            this.times=times;this.keys=keys;this.length=length;this.loop=loop;
        }
        Vec at(double seconds){
            if(keys.length==0)return ZERO;
            double t=Double.isFinite(seconds)?Math.max(0,seconds):0;
            t=loop?t%length:Math.min(t,length);
            if(t<=times[0])return keys[0];
            int at=Arrays.binarySearch(times,t);
            if(at>=0)return keys[at];
            int next=-at-1;
            if(next>=times.length)return keys[keys.length-1];
            double start=times[next-1],end=times[next],alpha=end>start?(t-start)/(end-start):1;
            var a=keys[next-1];var b=keys[next];
            return new Vec(a.x()+(b.x()-a.x())*alpha,a.y()+(b.y()-a.y())*alpha,a.z()+(b.z()-a.z())*alpha);
        }
    }
    Track bind(String animation,String bone,String channel){
        var a=animations.get(animation);
        var b=a==null?null:a.bones.get(bone);
        return b==null?Track.EMPTY:b.getOrDefault(channel,Track.EMPTY);
    }
    public double[] sample(String animation,String bone,String channel,double seconds){
        var v=bind(animation,bone,channel).at(seconds);
        return new double[]{v.x(),v.y(),v.z()};
    }
}
