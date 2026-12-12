package com.codex.blacklight.infection;

import java.util.*;

/** Bind-space classification shared by all model adapters. No registry IDs.
 * Parents precede children. Coordinates are pixels, Y down, -Z forward. */
public final class TissueTopology {
    private TissueTopology(){}
    public enum Mode { UPRIGHT, QUADRUPED, MANY_LEGGED, WINGED, SWIMMER, MANTLE, SEGMENTED, LIMBLESS, ELASTIC, SHELLED, ORBITAL, PRESERVE }
    public enum Role { TRUNK, HEAD, ARM, LEG, WING, FIN, TAIL, TENTACLE, SEGMENT, SKIP }
    public record Node(String name,int parent,float x,float y,float z,float w,float h,float d){
        float volume(){return w*h*d;}
        float width(){return Math.max(w,Math.max(h,d));}
        boolean solid(){return volume()>.01F;}
        boolean valid(int index){
            return parent>=-1&&parent<index&&Float.isFinite(x+y+z+w+h+d)&&Math.abs(x)+Math.abs(y)+Math.abs(z)<8192
                    &&Math.min(w,Math.min(h,d))>=0&&width()<1024&&name!=null&&name.length()<=512;
        }
    }
    public record Joint(int index,Role role,int side,int order){}
    public record Plan(Mode mode,List<Joint> joints,int legs,int wings,int fins,int segments){
        public boolean active(){return mode!=Mode.PRESERVE;}
        public String label(){return mode+" joints="+joints.size()+" legs="+legs+" wings="+wings+" fins="+fins+" sections="+segments;}
    }
    private static final Plan SAFE=new Plan(Mode.PRESERVE,List.of(),0,0,0,0);
    private static String normalize(String input){
        return input.replaceAll("([a-z])([A-Z])","$1_$2").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+","_");
    }
    private static boolean has(String s,String... tokens){
        for(String token:tokens)if(s.contains(token))return true;
        return false;
    }
    private static boolean decoration(String n){
        return has(n,"baby","armor","armour","saddle","reins","strap","carpet","item","held","socket","wear","overlay","layer","clothing",
                "hat","helmet","sleeve","pants","wool","collar","rider","glow","pupil","eyelid","eyebrow","lash","eyeball","nostril",
                "bangs","eyepatch","hair","finger","tooth","teeth","muzzle","toes","hoof","nail","tongue","quiver","rope","shadow","chain","buckle","hook","mantlecloth")
                ||n.endsWith("eye")||(n.equals("ear")||n.endsWith("_ear"))||n.equals("ears")||n.endsWith("_tip")||n.equals("arms");
    }
    private static Role identify(String n){
        if(decoration(n)||n.equals("head_parts")||n.equals("head_pivot"))return Role.SKIP;
        if(has(n,"tentacle","tendril","whisker","feeler"))return Role.TENTACLE;
        if(has(n,"wing","elytra","patagium"))return Role.WING;
        if(has(n,"tail","caudal","fluke"))return Role.TAIL;
        if(has(n,"flipper","flap","paddle")||n.matches(".*(^|_)fin(s|[0-9]*|_.*)")||n.endsWith("fin"))return Role.FIN;
        if(has(n,"leg","haunch","thigh","femur","shin","calf","tarsus","hindfoot","forefoot","paw"))return Role.LEG;
        if(has(n,"arm","shoulder","claw","pincer","forelimb","bicep"))return Role.ARM;
        if(has(n,"head","skull","cranium","cephalon"))return Role.HEAD;
        if(has(n,"segment","section")||n.matches("(body|part|spine|ring)_?[0-9]+"))return Role.SEGMENT;
        if(has(n,"body","torso","thorax","pelvis","trunk","chest","abdomen","belly","ribcage","shell","hips","carapace","mantle","core","upper_back"))return Role.TRUNK;
        return Role.SKIP;
    }
    private static int sign(Node n,String name){
        if(name.contains("left")||name.endsWith("_l")||name.startsWith("l_"))return 1;
        if(name.contains("right")||name.endsWith("_r")||name.startsWith("r_"))return -1;
        return n.x()>.18F?1:n.x()<-.18F?-1:0;
    }
    private static boolean mirror(Node p,Node q,float span){
        float eps=Math.max(.22F,span*.13F);
        return p.x()*q.x()<0&&Math.abs(p.x()+q.x())<eps&&Math.abs(p.y()-q.y())<eps
                &&Math.abs(p.z()-q.z())<eps&&Math.abs(p.h()-q.h())<eps&&Math.abs(p.d()-q.d())<eps&&Math.abs(p.w()-q.w())<eps;
    }
    private static boolean free(Node node,List<Node> nodes,Role[] roles){
        for(int parent=node.parent();parent>=0;parent=nodes.get(parent).parent())
            if(roles[parent]!=Role.SKIP&&roles[parent]!=Role.TRUNK)return false;
        return true;
    }
    // Some rigs call the weight-bearing front legs "arms". Require both
    // sides, separate shoulder/hip planes and compatible sole heights.
    private static boolean frontSupports(List<Node> nodes,Role[] roles,String[] names,Node core){
        int arms=0,legs=0;
        float frontFloor=0,hindFloor=0,frontZ=0,hindZ=0;
        for(int i=0;i<nodes.size();i++){
            if(roles[i]!=Role.ARM&&roles[i]!=Role.LEG)continue;
            var n=nodes.get(i);
            if(!n.solid())return false;
            int side=sign(n,names[i]);
            int mask=side<0?1:side>0?2:0;
            float floor=n.y()+n.h()*.5F;
            if(roles[i]==Role.ARM){
                arms|=mask;frontFloor+=floor;frontZ+=n.z();
            }else{
                legs|=mask;hindFloor+=floor;hindZ+=n.z();
            }
        }
        return arms==3&&legs==3&&core.d()>=core.h()*.72F
                &&(hindZ-frontZ)*.5F>=Math.max(1F,.32F*core.d())
                &&Math.abs(frontFloor-hindFloor)*.5F<=Math.max(.65F,core.h()*.31F)
                &&Math.min(frontFloor,hindFloor)*.5F>=core.y()+.22F*core.h();
    }
    public static Plan analyze(List<Node> nodes,String family){
        if(nodes==null||nodes.isEmpty()||nodes.size()>384)return SAFE;
        boolean water="water".equals(family),air="air".equals(family);
        int count=nodes.size(),body=-1,head=-1;
        String[] names=new String[count];
        Role[] roles=new Role[count];boolean[] ignore=new boolean[count];
        float best=-1,headVolume=0;
        for(int i=0;i<count;i++){
            Node n=nodes.get(i);if(n==null||!n.valid(i))return SAFE;
            String name=names[i]=normalize(n.name());
            int parent=n.parent();
            ignore[i]=decoration(name)||(parent>=0&&ignore[parent]);
            Role r=roles[i]=identify(name);
            if(ignore[i]){roles[i]=Role.SKIP;continue;}
            if(parent>=0&&r==Role.SKIP&&!nodes.get(parent).solid()&&roles[parent]!=Role.SKIP)r=roles[i]=roles[parent];
            if(r==Role.HEAD&&n.volume()>headVolume){head=i;headVolume=n.volume();}
            if(!n.solid()||r!=Role.TRUNK&&r!=Role.SKIP&&r!=Role.SEGMENT)continue;
            float score=n.volume()*(r==Role.TRUNK?7:r==Role.SEGMENT?2:1)/(1+Math.abs(n.x())/n.width());
            if(score>best){best=score;body=i;}
        }
        int lid=-1,base=-1,rods=0,spikes=0,slabs=0,plates=0,cube=-1;
        boolean face=false;
        for(int i=0;i<count;i++){
            String name=names[i];
            if(name.endsWith("_eye")&&nodes.get(i).solid())face=true;
            if(ignore[i]||!nodes.get(i).solid())continue;
            if(name.equals("lid"))lid=i;
            if(name.equals("base"))base=i;
            if(name.matches("rod_?[0-9]+"))rods++;
            if(name.matches("spike_?[0-9]+"))spikes++;
            if(name.matches("cube_?[0-9]+"))slabs++;
            if(name.matches("part_?[0-9]+"))plates++;
            if(name.equals("cube")||name.equals("inside_cube"))cube=i;
            if(name.equals("mouth"))face=true;
        }
        boolean orbital=head>=0&&(rods>=3||plates>=6&&body>=0&&roles[body]==Role.SEGMENT);
        boolean elastic=cube>=0&&(face||slabs>=4);
        boolean shield=lid>=0&&base>=0&&head>=0;
        boolean deep=head>=0&&spikes>=6;
        if(orbital||deep||body<0&&head>=0&&water){
            body=head;head=-1;
            for(int i=0;i<count;i++){
                if(orbital&&names[i].matches("(rod|part)_?[0-9]+"))roles[i]=Role.SEGMENT;
                if(deep&&names[i].matches("spike_?[0-9]+"))roles[i]=Role.FIN;
            }
        }else if(shield)body=lid;
        else if(elastic){
            body=cube;
            if(slabs>0)for(int i=0;i<count;i++)if(names[i].matches("cube_?[0-9]+"))roles[i]=Role.SEGMENT;
        }
        if(body<0||nodes.get(body).volume()<.5F)return SAFE;
        Node core=nodes.get(body);float span=core.width();
        boolean namedBody=roles[body]==Role.TRUNK;
        int sections=0;
        for(int i=0;i<count;i++)if(roles[i]==Role.SEGMENT&&nodes.get(i).solid())sections++;
        // Recover paired appendages on unnamed/obfuscated rigs only when their
        // positions and dimensions agree. Hidden overlays never count as legs.
        for(int i=0;i<count;i++){
            Node p=nodes.get(i);
            if(i==body||ignore[i]||roles[i]!=Role.SKIP||p.width()<span*.23F)continue;
            if(!free(p,nodes,roles))continue;
            for(int j=i+1;j<count;j++){
                Node q=nodes.get(j);
                if(!free(q,nodes,roles))continue;
                if(j==body||ignore[j]||roles[j]!=Role.SKIP||!mirror(p,q,span))continue;
                Role inferred=Role.SKIP;
                if(air&&p.w()>p.h()*1.6F&&p.w()>.42F*span)inferred=Role.WING;
                else if(water&&p.w()>p.h()*1.45F)inferred=Role.FIN;
                else if(p.h()>Math.max(p.d(),p.w())*1.20F&&p.y()>core.y()+.2F*core.h())inferred=Role.LEG;
                else if(p.h()>p.w()*1.45F&&Math.abs(p.x())>=core.w()*.43F)inferred=Role.ARM;
                if(inferred!=Role.SKIP){roles[i]=roles[j]=inferred;break;}
            }
        }
        // A limb may have many phalanges. Only the highest actual link drives
        // extension. Subsequent links keep their own animation and parent space.
        int legs=0,wings=0,fins=0,arms=0,tentacles=0,tails=0;
        int sideMask=0,wingMask=0;
        for(int i=0;i<count;i++){
            Node n=nodes.get(i);
            if(i==body||ignore[i])continue;
            Role r=roles[i];
            if(r==Role.SKIP)continue;
            if(n.width()<=.05F||r==Role.HEAD&&i!=head||r==Role.TRUNK){roles[i]=Role.SKIP;continue;}
            int parent=n.parent();
            while(parent>=0&&parent!=body){
                if(roles[parent]==r&&r!=Role.SEGMENT&&nodes.get(parent).width()>.05F){roles[i]=Role.SKIP;break;}
                parent=nodes.get(parent).parent();
            }
            if(roles[i]==Role.SKIP)continue;
            int side=sign(n,names[i]);int mask=side<0?1:side>0?2:0;
            switch(r){
                case LEG -> {legs++;sideMask|=mask;}
                case WING -> {wings++;wingMask|=mask;}
                case FIN -> fins++;
                case TENTACLE -> tentacles++;
                case ARM -> arms++;
                case TAIL -> tails++;
                default -> {}
            }
        }
        if(legs==2&&arms==2&&wings==0&&sideMask==3&&frontSupports(nodes,roles,names,core)){
            for(int i=0;i<count;i++)if(roles[i]==Role.ARM)roles[i]=Role.LEG;
            legs=4;arms=0;
        }
        Mode mode;
        if(elastic)mode=Mode.ELASTIC;
        else if(shield)mode=Mode.SHELLED;
        else if(orbital)mode=Mode.ORBITAL;
        else if(deep)mode=Mode.SWIMMER;
        else if(tentacles>=4&&legs<4)mode=Mode.MANTLE;
        else if(wings>=2&&wingMask==3)mode=Mode.WINGED;
        else if(sections>=3&&legs<2)mode=Mode.SEGMENTED;
        else if(legs>=6&&sideMask==3)mode=Mode.MANY_LEGGED;
        else if((water&&legs<4&&(fins>0||tails>0||namedBody))||fins>=2&&legs==0)mode=Mode.SWIMMER;
        else if(legs>=4&&sideMask==3)mode=Mode.QUADRUPED;
        else if(legs==2&&sideMask==3&&(head>=0||arms>0||namedBody))mode=Mode.UPRIGHT;
        else if(air&&legs==0&&namedBody&&arms+tails+tentacles>0)mode=Mode.WINGED;
        else if(legs==0&&namedBody&&(head>=0||tails>0||sections>=2||tentacles>0))mode=Mode.LIMBLESS;
        else return SAFE;
        if(legs>24||wings>12||tentacles>32||fins>18||arms>14)return SAFE;
        List<Joint> chosen=new ArrayList<>();
        chosen.add(new Joint(body,Role.TRUNK,0,0));
        int[] order=new int[Role.values().length];
        for(int i=0;i<count;i++){
            if(i==body||roles[i]==Role.SKIP||ignore[i])continue;
            if(chosen.size()>=40)return SAFE;
            Role role=roles[i];int idx=order[role.ordinal()]++;
            chosen.add(new Joint(i,role,sign(nodes.get(i),names[i]),idx));
        }
        return new Plan(mode,List.copyOf(chosen),legs,wings,fins,sections);
    }
}
