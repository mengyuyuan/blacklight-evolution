package com.codex.blacklight.city;

import java.util.Arrays;

/** Fictional forces allocated to this campaign, not U.S. authorized strengths. Leaves are addresses, not people. */
public final class FutianForce {
    public static final Layout LAND=new Layout(true,new int[][]{
            {770,740,690,520,430,610,240}, {810,760,710,495,405,570,250}, {760,710,630,490,410,550,250},
            {480,630,520}, // division headquarters and supporting units, not a fourth brigade
            {760,790,730,160} // three Marine battalions and a regimental headquarters
    });
    public static final Layout WATCH=new Layout(false,new int[][]{{420,380,450,310},{385,345,260},{210,165},{125}});
    public static final int SUPPORT=3,MARINES=4;
    public static final int POOLS=LAND.pools,TOTAL=LAND.total;
    private FutianForce(){}
    public static Layout layout(int size){return size==TOTAL?LAND:size==WATCH.total?WATCH:null;}
    public static final class Layout {
    private final int[][] rows;public final int pools,total;private final boolean division;
    private Layout(boolean division,int[][] rows){this.division=division;this.rows=rows;pools=Arrays.stream(rows).mapToInt(a->a.length).sum();total=Arrays.stream(rows).flatMapToInt(Arrays::stream).sum();}
    public int first(int group){int n=0;for(int i=0;i<group;i++)n+=rows[i].length;return n;}
    public int count(int group){return rows[group].length;}
    public int groupCount(){return rows.length;}
    public boolean hasDivision(){return division;}
    public int group(int pool){for(int i=0;i<rows.length;i++){if(pool<rows[i].length)return i;pool-=rows[i].length;}throw new IndexOutOfBoundsException();}
    public int node(int grade,int leaf){return switch(grade){case 6,5->0;case 4->group(leaf/64);default->leaf>>(2*grade);};}
    public int firstLeaf(int grade,int index){return switch(grade){case 6,5->0;case 4->first(index)*64;default->index<<(2*grade);};}
    public boolean covers(int grade,int a,int b){return grade==6||grade==5?grade==6||division&&group(a/64)!=MARINES&&group(b/64)!=MARINES:node(grade,a)==node(grade,b);}
    public int size(int grade,int index){if(grade==6)return total;if(grade==5)return division?total-size(4,MARINES):0;if(grade==4)return Arrays.stream(rows[index]).sum();
        int leaf=firstLeaf(grade,index),pool=leaf/64,g=group(pool),strength=rows[g][pool-first(g)];
        // The tactical address slots partition the roll without silently dropping HQ/support personnel.
        int slots=1<<(2*grade),start=leaf%64;return (start+slots)*strength/64-start*strength/64;}
    }
}
