package com.codex.blacklight.infection;

/** One organism's structural budget. The same plan drives fitted body axes,
 * health density and secondary sockets; it never adds whole donor bodies. */
public final class TissueBodyPlan {
    public record Frame(float width,float height,float depth,float density,int accessorySockets){
        public double vitality(float actualWidth,float actualHeight,float actualDepth){
            return Math.sqrt(Math.max(1,actualWidth*actualHeight*actualDepth))*(1+density);
        }
    }
    private TissueBodyPlan(){}
    // Only paid, integrated tissue can change the physical frame. Paired organs share
    // a support envelope, so stacking a full inventory cannot multiply the skeleton.
    private static float support(TissueInheritance genes,TissueCore a,TissueCore b){
        return Math.max(investment(genes.organ(a)),investment(genes.organ(b)));
    }
    private static float investment(TissueInheritance.Organ organ){
        if(organ==null)return 0;
        return (float)-Math.expm1(-organ.integrated()/52D);
    }
    public static Frame resolve(int nativePlan,TissueCore nativeCore,long seed,long age,TissueInheritance genes){
        var shape=genes.appearance(TissueEvolution.nativeState(nativeCore,seed,age,false),nativeCore);
        double load=0;for(var organ:genes.organs().values())load+=Math.log1p(organ.integrated()/100);
        float maturity=TissueEvolution.attachmentGrowth(age),radial=0;
        for(var source:genes.sources().values())if(source.plan()==2)radial=Math.max(radial,TissueChimera.growth(source,0));
        float width=1+Math.min(.26F,.045F*shape.muscle()+.035F*shape.carapace()+(float)(.018*Math.log1p(load)));
        float height=1+Math.min(.28F,.048F*shape.muscle()+.036F*shape.carapace()+(float)(.018*Math.log1p(load)));
        float depth=1+Math.min(.24F,.042F*shape.muscle()+.032F*shape.carapace()+(float)(.016*Math.log1p(load)));
        if(nativePlan==2){width+=.03F*maturity;depth+=.03F*maturity;height+=.04F*maturity;}
        if(nativePlan==1){width+=.04F*radial;depth+=.03F*radial;}
        float armor=support(genes,TissueCore.OSTEODERM,TissueCore.NACRE);
        float sprint=support(genes,TissueCore.TENDON,TissueCore.TONGUE);
        float gut=support(genes,TissueCore.GIZZARD,TissueCore.FERMENT);
        float water=support(genes,TissueCore.GILL_LAMELLA,TissueCore.GILL_RAKER);
        float colony=support(genes,TissueCore.VASCULAR,TissueCore.HEART);
        width+=Math.min(.18F,.134F*armor+.074F*gut+.04F*colony);
        height+=Math.min(.14F,.10F*sprint+.052F*armor+.063F*colony);
        depth+=Math.min(.19F,.126F*water+.11F*gut+.047F*sprint+.046F*colony);
        float density=Math.min(.75F,.08F*shape.muscle()+.12F*shape.carapace()+(float)(.04*Math.log1p(load)));
        var hydrostat=genes.organ(TissueCore.HYDROSTAT);double acquired=hydrostat==null?0:hydrostat.integrated();
        int sockets=Math.min(6,2+(int)Math.floor(Math.log1p(acquired/200)));
        return new Frame(width,height,depth,density,sockets);
    }
}
