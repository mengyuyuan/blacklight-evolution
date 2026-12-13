package com.codex.blacklight.infection;

/**
 * A gene's grade is independent of host age and of the player's research rank.
 * Ordinals are stored on disk. Append grades only, never reorder them.
 */
public enum OrganQuality {
    DAMAGED("残缺",1500,.6),
    COMMON("普通",5500,1),
    FINE("优良",2000,1.3),
    EXCELLENT("卓越",700,1.7),
    PERFECT("完美",250,2.2),
    ANCIENT("远古",45,3.5),
    MUTATED("异常突变",5,5);

    private final String label;
    private final int weight;
    private final double base;
    OrganQuality(String label,int weight,double base){
        this.label=label;
        this.weight=weight;
        this.base=base;
    }
    private static final OrganQuality[] ALL=values();
    private record Settings(double[] limits,double[] multipliers){}
    private static volatile Settings settings=build(null,null);

    public String label(){return label;}
    public double multiplier(){return settings.multipliers[ordinal()];}
    public static OrganQuality fromIndex(int index){
        return index>=0&&index<ALL.length?ALL[index]:COMMON;
    }
    public static OrganQuality best(OrganQuality a,OrganQuality b){
        return a.ordinal()>=b.ordinal()?a:b;
    }
    /** Publish both tables as one immutable snapshot, without loading any game classes. */
    public static void configure(double[] chances,double[] multipliers){
        settings=build(chances,multipliers);
    }
    private static Settings build(double[] chances,double[] multipliers){
        double[] limits=new double[ALL.length];
        double[] factors=new double[ALL.length];
        boolean valid=chances!=null&&chances.length==ALL.length;
        double sum=0;
        for(int i=0;i<ALL.length;i++){
            if(valid){
                double n=chances[i];
                valid=Double.isFinite(n)&&n>=0;
                sum+=n;
            }
            double factor=multipliers!=null&&multipliers.length==ALL.length?multipliers[i]:ALL[i].base;
            factors[i]=Double.isFinite(factor)&&factor>0?factor:ALL[i].base;
        }
        valid=valid&&Double.isFinite(sum)&&sum>0;
        double cumulative=0;
        for(int i=0;i<ALL.length;i++){
            cumulative+=valid?chances[i]:ALL[i].weight;
            limits[i]=cumulative/(valid?sum:10000D);
        }
        return new Settings(limits,factors);
    }
    static OrganQuality select(double fraction){
        if(!Double.isFinite(fraction)||fraction<0||fraction>=1)return COMMON;
        double[] limits=settings.limits;
        for(int i=0;i<limits.length;i++)if(fraction<limits[i])return ALL[i];
        return COMMON;
    }
    /** Stable registry keys keep the seed mapping independent of enum additions. */
    public static OrganQuality forSeed(long seed,TissueCore core){
        if(core==null)return COMMON;
        long sample=TissueGrowth.mix(seed^0x8c2f36a50b934d47L^0x9e3779b97f4a7c15L*core.key().hashCode());
        return select((sample>>>11)*0x1.0p-53);
    }
    /** Multiply only expressed power. Inventory and future transfers remain unscaled. */
    double apply(double integrated){
        if(!Double.isFinite(integrated)||integrated<=0)return 0;
        double value=integrated/100D*multiplier();
        return Double.isFinite(value)?value:Double.MAX_VALUE;
    }
}
