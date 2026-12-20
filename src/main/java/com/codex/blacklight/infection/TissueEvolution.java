package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueMorphogenesis.*;

/** Unending, saved-age-driven development of a fixed-budget organ vocabulary.
 * Two adjacent generations are sampled in constant time; no history or meshes
 * accumulate. Genotype and age are server data, never render-frame randomness. */
public final class TissueEvolution {
    public static final long GENERATION_TICKS=24000;
    public record State(long generation,float muscle,float carapace,float jaw,float grasp,float crest,TissueAggregate.Form aggregate) {
        public State(long generation,float muscle,float carapace,float jaw,float grasp,float crest){this(generation,muscle,carapace,jaw,grasp,crest,TissueAggregate.Form.NONE);}
        public boolean active(){return muscle+carapace+jaw+grasp+crest>0||aggregate.active();}
    }
    private static final State BASE=new State(0,0,0,0,0,0);
    private static final float[][] FUNCTIONAL_SUPPORT={
            {.90F,.35F,.10F,.48F,.12F},{.72F,.78F,.08F,.70F,.18F},{.65F,.28F,.10F,1.05F,.12F},
            {.75F,.68F,.12F,.90F,.42F},{.85F,.92F,.10F,.85F,.28F},{.90F,.95F,.30F,.15F,.90F},{.65F,.40F,1.10F,.20F,.20F},
            {1.15F,.50F,.10F,.45F,.20F},{1.20F,.65F,.10F,.55F,.18F},{.65F,.30F,.95F,.65F,.20F},{.65F,.45F,.20F,.85F,.35F},
            {.58F,.32F,.18F,.08F,.12F},{.62F,.28F,.18F,.08F,.12F},{.58F,.25F,.15F,.08F,.15F},
            {.56F,.25F,.18F,.08F,.18F},{.56F,.28F,.42F,.08F,.12F},{.68F,.32F,.12F,.08F,.12F},
            {.65F,.32F,.65F,.15F,.20F},{.58F,.28F,.55F,.08F,.20F},
            {.58F,.22F,.38F,.08F,.20F},{.68F,.28F,.15F,.08F,.18F},{.66F,.20F,.12F,.12F,.22F},{.58F,.36F,.12F,.08F,.16F},
            {.62F,.28F,.10F,.12F,.24F},{.74F,.34F,.12F,.10F,.20F},{.66F,.24F,.22F,.08F,.20F},{.64F,.30F,.14F,.08F,.18F},{.62F,.30F,.12F,.20F,.24F},{.62F,1.15F,.10F,.12F,.18F},{.62F,1.12F,.10F,.12F,.20F},
            {0.92F,0.47F,0.12F,0.53F,0.14F}, // patagial_wing
            {0.92F,0.35F,0.12F,0.53F,0.14F}, // caudal_propulsor
            {0.92F,0.35F,0.12F,0.55F,0.14F}, // setal_pad
            {0.69F,0.95F,0.11F,0.12F,0.26F}, // mucus_sheath
            {0.69F,0.95F,0.11F,0.12F,0.28F}, // rolling_shield
            {0.73F,0.95F,0.11F,0.12F,0.26F}, // autotomy_ring
            {0.69F,1.01F,0.11F,0.12F,0.26F}, // chromatophore
            {0.69F,0.95F,0.19F,0.12F,0.26F}, // quill_field
            {0.62F,0.30F,0.26F,0.18F,0.82F}, // compound_eye
            {0.62F,0.30F,0.26F,0.08F,0.94F}, // infrared_pit
            {0.62F,0.30F,0.26F,0.08F,0.82F}, // echolocation
            {0.62F,0.32F,0.26F,0.08F,0.82F}, // olfactory_turbinate
            {0.62F,0.30F,0.30F,0.08F,0.82F}, // electroreceptor
            {0.62F,0.30F,0.26F,0.14F,0.82F}, // lateral_line
            {0.62F,0.30F,0.26F,0.08F,0.90F}, // vestibular_organ
            {0.70F,0.29F,0.13F,0.09F,0.19F}, // hepatic_lobe
            {0.72F,0.29F,0.13F,0.09F,0.19F}, // nephric_filter
            {0.70F,0.33F,0.13F,0.09F,0.19F}, // salt_gland
            {0.70F,0.29F,0.19F,0.09F,0.19F}, // malpighian_tubule
            {0.70F,0.29F,0.13F,0.09F,0.29F}, // electric_organ
            {0.82F,0.29F,0.13F,0.09F,0.19F}, // countercurrent_rete
            {0.70F,0.29F,0.13F,0.09F,0.19F}, // adrenal_complex
            {0.72F,0.36F,0.83F,0.36F,0.19F}, // venom_gland
            {0.72F,0.36F,0.81F,0.40F,0.19F}, // corrosive_gland
            {0.72F,0.36F,0.81F,0.36F,0.25F}, // bipartite_reactor
            {0.80F,0.36F,0.81F,0.36F,0.19F}, // silk_gland
            {0.72F,0.46F,0.81F,0.36F,0.19F}, // spinneret
            {0.72F,0.36F,0.93F,0.36F,0.19F}, // adhesive_papilla
            {0.66F,0.48F,0.12F,0.13F,0.37F}, // alarm_gland
            {0.66F,0.48F,0.12F,0.13F,0.39F}, // ink_sac
            {0.70F,0.48F,0.12F,0.13F,0.37F}, // blastema_niche
            {0.66F,0.54F,0.12F,0.13F,0.37F}, // hematopoietic_marrow
            {0.66F,0.48F,0.20F,0.13F,0.37F}, // thymic_organ
            {0.66F,0.48F,0.12F,0.23F,0.37F}, // lymph_node_chain
            {0.66F,0.48F,0.12F,0.13F,0.49F}, // ecdysial_complex
            {0.66F,0.48F,0.12F,0.13F,0.37F}, // brood_pouch
            {0.66F,0.50F,0.12F,0.13F,0.37F} // budding_disc
    };
    public record Combat(double health,double damage,double armor,double knockback) { }
    private TissueEvolution() {}

    public static State sample(long seed,long age) {
        return sample(seed,age,TissueCore.forSeed(seed));
    }
    private static State sample(long seed,long age,TissueCore primary) {
        long elapsed=Math.max(0,TissueGrowth.clamp(age)-TissueGrowth.ANCIENT_TICKS);
        if(elapsed==0)return BASE;
        long generation=elapsed/GENERATION_TICKS;
        float t=elapsed%GENERATION_TICKS/(float)GENERATION_TICKS;
        t=t*t*(3-2*t);
        State a=generation==0?BASE:genotype(seed,generation,primary),b=genotype(seed,generation+1,primary);
        return new State(generation,lerp(a.muscle,b.muscle,t),lerp(a.carapace,b.carapace,t),
                lerp(a.jaw,b.jaw,t),lerp(a.grasp,b.grasp,t),lerp(a.crest,b.crest,t));
    }
    private static State genotype(long seed,long generation) {
        return genotype(seed,generation,TissueCore.forSeed(seed));
    }
    private static State genotype(long seed,long generation,TissueCore primary) {
        long key=TissueGrowth.mix(seed^TissueGrowth.mix(generation));
        int focus=primary.structuralBias().ordinal();
        float[] traits=new float[5];
        for(int i=0;i<traits.length;i++)traits[i]=i==focus?.8F+.2F*TissueGrowth.sample(key,810+i)
                :.12F+.33F*TissueGrowth.sample(key,810+i);
        // Long grasping/biting organs always retain supporting muscle and armour.
        traits[0]=Math.max(traits[0],Math.max(traits[2],traits[3])*.55F);
        traits[1]=Math.max(traits[1],traits[4]*.5F);
        return new State(generation,traits[0],traits[1],traits[2],traits[3],traits[4]);
    }
    /** Every functional organ develops its supporting body, not only its weapon.
     * Profiles share the skin/socket deformation field without granting unrelated attacks. */
    public static State nativeState(TissueCore core,long seed,long age,boolean authored){
        if(core.legacy())return authored?authoredState(seed,age,core):sample(seed,age,core);
        float[] profile=FUNCTIONAL_SUPPORT[core.ordinal()-5];
        float g=attachmentGrowth(age)*(.9F+.2F*TissueGrowth.sample(seed,978+core.ordinal()));
        return new State(Math.max(0,(age-TissueGrowth.ANCIENT_TICKS)/GENERATION_TICKS),g*profile[0],g*profile[1],g*profile[2],g*profile[3],g*profile[4]);
    }
    public static boolean supportingMesh(TissueCore core,String mesh){
        if(mesh.startsWith("scapular_plate")||mesh.startsWith("costal_arch"))return core==TissueCore.HYDRAULIC||core==TissueCore.CHELA||core==TissueCore.BLADE||core==TissueCore.HORN;
        if(mesh.startsWith("shoulder_crest"))return core==TissueCore.HORN||core==TissueCore.BLADE;
        return core==TissueCore.PHARYNX&&TissueGraftLayout.owns(TissueCore.JAW,mesh);
    }
    /** Additional remodeling of an already developed donor. Never duplicate its
     * captured initial bulk or shrink a stronger inherited phenotype. */
    public static State additionalDevelopment(State captured,State current){
        return new State(current.generation(),extra(captured.muscle,current.muscle,.38F),
                extra(captured.carapace,current.carapace,.22F),extra(captured.jaw,current.jaw,.48F),
                extra(captured.grasp,current.grasp,.22F),extra(captured.crest,current.crest,.10F));
    }
    private static float extra(float before,float after,float response){return Math.max(0,after-before)/(1+response*before);}
    public static State retainStronger(State a,State b){return new State(Math.max(a.generation,b.generation),
            Math.max(a.muscle,b.muscle),Math.max(a.carapace,b.carapace),Math.max(a.jaw,b.jaw),Math.max(a.grasp,b.grasp),Math.max(a.crest,b.crest));}
    /** Dedicated host anatomy persists; later organs bud on that same body. */
    public static float attachmentGrowth(long age){return TissueAnatomy.smooth((TissueGrowth.clamp(age)-12000)/36000F);}
    public static State authoredState(long seed,long age){
        return authoredState(seed,age,TissueCore.forSeed(seed));
    }
    private static State authoredState(long seed,long age,TissueCore primary){
        float growth=attachmentGrowth(age);if(growth<=0)return BASE;
        var first=genotype(seed,1,primary);var current=sample(seed,age,primary);
        return new State(current.generation,.65F*growth*first.muscle+.35F*current.muscle,
                .65F*growth*first.carapace+.35F*current.carapace,.65F*growth*first.jaw+.35F*current.jaw,
                .65F*growth*first.grasp+.35F*current.grasp,.65F*growth*first.crest+.35F*current.crest);
    }
    /** Continuous, diminishing whole-skeleton development complements local
     * organ differentiation. There is no final biological stage or linear runaway. */
    public static float desiredScale(long age) {
        double elapsed=Math.max(0,TissueGrowth.clamp(age)-TissueGrowth.ANCIENT_TICKS);
        if(elapsed<=0)return 1F;
        double g=elapsed/GENERATION_TICKS;
        return (float)(1+.30*Math.log1p(g)+.80*(Math.pow(1+g,.52)-1));
    }
    public static float applyScaleMultiplier(float rawScale,double multiplier){
        if(!Float.isFinite(rawScale)||rawScale<=1F)return 1F;
        double m=Double.isFinite(multiplier)?Math.max(0.1D,Math.min(10.0D,multiplier)):1.0D;
        return (float)(1.0D+(rawScale-1.0D)*m);
    }
    /** Sublinear, age-derived combat growth. Stable IDs replace modifiers, so
     * neither saves nor repeated updates compound the previous generation. */
    public static Combat combat(long seed,long age) {
        return combat(seed,age,TissueCore.forSeed(seed));
    }
    public static Combat combat(long seed,long age,TissueCore primary) {
        double elapsed=Math.max(0,TissueGrowth.clamp(age)-TissueGrowth.ANCIENT_TICKS);
        double growth=Math.log1p(elapsed/GENERATION_TICKS);
        // Inherited allocation is fixed. Remodeling noise must not make an
        // older generation weaker than yesterday's differently shaped organs.
        State state=genotype(seed,1,primary);
        double maturity=TissueGrowth.progress(age);
        return new Combat(1.8*maturity+.90*growth*(1+.35*state.muscle+.30*state.carapace),
                .075*growth*(1+.8*state.muscle+.65*state.jaw),
                maturity*(1.5+6.5*state.carapace)+2*growth*state.carapace,.6*-Math.expm1(-.12*growth*state.crest));
    }
    public static float tendrilLength(State s){return 1+.30F*s.grasp+.10F*s.muscle;}
    public static float tendrilGirth(State s){return 1+.24F*s.muscle+.14F*s.grasp;}
    public static float tentacles(State s){float t=com.codex.blacklight.forge.WingMath.clamp((s.grasp-.5F)/.3F,0,1);return t*t*(3-2*t);}
    public static int tentacleCount(long seed){return TissueGrowth.sample(seed,845)<.5F?4:6;}

    /** One bone-local field for the skin, embedded organs, pivots and gland.
     * Native joint rotation and inter-part spacing remain owned by the skeleton;
     * global growth scales that skeleton and its collider together. */
    public static V develop(Bone b,V p,State s) {
        return develop(b,p,s,b.role()==4||b.role()==5||TissueMorphogenesis.legBone(b.path()));
    }
    private static float softCap(float v){return v<=1F?v:1F+.28F*(float)Math.log1p(v-1F);}
    public static V develop(Bone b,V p,State s,boolean groundSupport) {
        return s.active()?new GrowthField(b,s,groundSupport).point(p):p;
    }

    /**
     * One local deformation for the vertices of a single bone. All axes, hinge
     * planes and growth coefficients are constant during this draw. Keep each
     * multiply and add in model order so seams shared with the organs still meet.
     */
    public static final class GrowthField {
        private final Bone bone;
        private final boolean support;
        private final TissueAggregate.Form aggregate;
        private final V centre;
        private V dorsal,hinge,along,across,thickness;
        private float sideGain,backGain,crestGain,frontGain,heightGain;
        private float length,sign,width,depth,reach,floor;
        private boolean planted,fit;
        private final int role;

        public GrowthField(Bone bone,State state,boolean groundSupport) {
            this.bone=bone;
            this.support=groundSupport;
            this.role=state.active()?bone.role():-1;
            var form=state.aggregate;
            if(form.active()&&(role==0||role==1)&&state.muscle+state.carapace>.9F){
                form=new TissueAggregate.Form(form.amount()*.34F,form.radial(),form.quadruped(),form.upright(),form.handedness());
            }
            aggregate=form;
            Box box=bone.box();
            centre=box.centre();
            V up=bone.up(),forward=bone.forward(),right=bone.right();
            float m=softCap(state.muscle),carapace=softCap(state.carapace),grasp=softCap(state.grasp);
            if(role==0){
                dorsal=Math.abs(axis(box).dot(up))>.65F?forward.mul(-1):up;
                sideGain=.26F*m+.10F*carapace;
                backGain=.18F*m+.15F*carapace;
                crestGain=.20F*softCap(state.crest);
            }else if(role==1){
                float jaw=softCap(state.jaw);
                hinge=centre.sub(forward.mul(span(box,forward)*.4F));
                frontGain=.48F*jaw+.04F*grasp;
                sideGain=.16F*jaw+.09F*carapace;
                heightGain=.08F*jaw+.08F*carapace;
                floor=centre.dot(up)-span(box,up)*.5F;
            }else if(role>=2&&role<=5){
                fit=bone.clearances()!=null&&!bone.clearances().isEmpty();
                along=axis(box);
                length=span(box,along);
                sign=Math.abs(box.low().dot(along))>Math.abs(box.high().dot(along))?-1:1;
                width=1+.26F*m+.06F*grasp;
                depth=1+.26F*m+.05F*carapace;
                V cross=right.sub(along.mul(right.dot(along)));
                if(cross.length()<.1F)cross=forward.sub(along.mul(forward.dot(along)));
                across=cross.unit();
                thickness=along.cross(across).unit();
                planted=support&&along.mul(sign).dot(up)<-.65F;
                floor=centre.dot(up)-span(box,up)*.5F;
                reach=sign*length*.22F*grasp;
            }
        }

        private static float dot(float x,float y,float z,V axis){
            return x*axis.x()+y*axis.y()+z*axis.z();
        }

        public V point(V p){return map(p.x(),p.y(),p.z(),null,0);}

        public void apply(float[] positions,int length){
            for(int i=0;i<length;i+=3)map(positions[i],positions[i+1],positions[i+2],positions,i);
        }

        private V map(float x,float y,float z,float[] dest,int offset) {
            float dx=x-centre.x(),dy=y-centre.y(),dz=z-centre.z();
            if(role==0){
                // Separable trunk growth keeps native cuboids rectangular.
                V right=bone.right();
                float side=dot(dx,dy,dz,right)*sideGain;
                float back=dot(dx,dy,dz,dorsal);
                float lift=back*(backGain+(back>0?crestGain:0));
                x=x+right.x()*side+dorsal.x()*lift;
                y=y+right.y()*side+dorsal.y()*lift;
                z=z+right.z()*side+dorsal.z()*lift;
            }else if(role==1){
                V forward=bone.forward(),right=bone.right(),up=bone.up();
                float front=Math.max(0,dot(x-hinge.x(),y-hinge.y(),z-hinge.z(),forward))*frontGain;
                float side=dot(dx,dy,dz,right)*sideGain;
                float lift=Math.max(0,dot(x,y,z,up)-floor)*heightGain;
                x=x+forward.x()*front+right.x()*side+up.x()*lift;
                y=y+forward.y()*front+right.y()*side+up.y()*lift;
                z=z+forward.z()*front+right.z()*side+up.z()*lift;
            }else if(role>=2&&role<=5){
                float axial=dot(dx,dy,dz,along);
                float sx=centre.x()+along.x()*axial;
                float sy=centre.y()+along.y()*axial;
                float sz=centre.z()+along.z()*axial;
                float w=dot(x-sx,y-sy,z-sz,across)*width;
                float d=dot(x-sx,y-sy,z-sz,thickness)*depth;
                x=sx+across.x()*w+thickness.x()*d;
                y=sy+across.y()*w+thickness.y()*d;
                z=sz+across.z()*w+thickness.z()*d;
                V extension=planted?bone.up():along;
                float delta;
                if(planted)delta=Math.max(0,floor-dot(x,y,z,extension));
                else{
                    float raw=axial/length+.5F;
                    delta=reach*Math.max(0,sign>0?raw-1:-raw);
                }
                x+=extension.x()*delta;
                y+=extension.y()*delta;
                z+=extension.z()*delta;
            }
            if(aggregate.active()){
                V p=fit?TissueSilhouette.fit(bone,centre,x,y,z,null,0):new V(x,y,z);
                V result=TissueAggregate.develop(bone,p,aggregate,support);
                if(dest==null)return result;
                x=result.x();y=result.y();z=result.z();
            }else if(fit)return TissueSilhouette.fit(bone,centre,x,y,z,dest,offset);
            else if(dest==null)return new V(x,y,z);
            dest[offset]=x;dest[offset+1]=y;dest[offset+2]=z;
            return null;
        }
    }
    /** Hard organs grow from the same developed attachment. Length never outruns its cross-section. */
    public static void organ(float[] vertices,Bone bone,String name,State s) {
        organ(vertices,bone,name,s,bone.role()==4||bone.role()==5||TissueMorphogenesis.legBone(bone.path()));
    }
    public static void organ(float[] vertices,Bone bone,String name,State s,boolean groundSupport) {
        if(!s.active())return;
        boolean follows=name.startsWith("tissue_")||name.equals("tendril_gland")||name.startsWith("scapular_plate")
                ||name.startsWith("costal_arch")||bone.role()==1;
        GrowthField field=new GrowthField(bone,s,groundSupport);
        boolean gland=name.equals("tendril_gland");
        int rings=vertices.length/24;
        if(follows&&!gland){
            field.apply(vertices,rings*24);
            return;
        }
        V root=centre(vertices,0),socket=field.point(root);
        float body=follows?0:.18F*s.muscle+.12F*s.carapace;
        float reach=1+Math.min(body*.9F,.18F*s.grasp+.14F*s.crest);
        for(int ring=0;ring<rings;ring++) {
            V section=centre(vertices,ring);
            V mapped=follows?field.point(section):socket.add(section.sub(root).mul(reach));
            for(int i=ring*24;i<ring*24+24;i+=3) {
                if(follows){
                    field.map(vertices[i],vertices[i+1],vertices[i+2],vertices,i);
                    continue;
                }
                float x=mapped.x()+(vertices[i]-section.x())*(1+body);
                float y=mapped.y()+(vertices[i+1]-section.y())*(1+body);
                float z=mapped.z()+(vertices[i+2]-section.z())*(1+body);
                if(field.planted){
                    V up=bone.up();
                    float shift=Math.max(0,field.floor-GrowthField.dot(x,y,z,up));
                    x+=up.x()*shift;
                    y+=up.y()*shift;
                    z+=up.z()*shift;
                }
                vertices[i]=x;vertices[i+1]=y;vertices[i+2]=z;
            }
            if(gland) {
                V correction=mapped.sub(centre(vertices,ring));
                for(int i=ring*24;i<ring*24+24;i+=3){vertices[i]+=correction.x();vertices[i+1]+=correction.y();vertices[i+2]+=correction.z();}
            }
        }
    }
    private static V centre(float[] vertices,int ring) {
        float x=0,y=0,z=0;
        for(int i=ring*24;i<ring*24+24;i+=3){
            x+=vertices[i];y+=vertices[i+1];z+=vertices[i+2];
        }
        return new V(x*.125F,y*.125F,z*.125F);
    }
    private static V axis(Box b){return b.span(0)>b.span(1)&&b.span(0)>b.span(2)?new V(1,0,0):b.span(1)>b.span(2)?new V(0,1,0):new V(0,0,1);}
    // Native ears/fins may be planes. A zero-depth head frame must not turn
    // 0/0 into NaN and discard its growing skin/organ geometry.
    private static float span(Box b,V direction){return Math.max(.001F,Math.abs(direction.x())*b.span(0)+Math.abs(direction.y())*b.span(1)+Math.abs(direction.z())*b.span(2));}
    private static float lerp(float a,float b,float t){return a+(b-a)*t;}
}
