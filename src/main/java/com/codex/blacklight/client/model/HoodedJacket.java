package com.codex.blacklight.client.model;

import com.codex.blacklight.client.renderer.ConsumeAnatomy;
import com.codex.blacklight.combat.ConsumeGrip;
import java.util.ArrayList;
import java.util.List;

/** Local coordinates in skin pixels. Each block inherits the same anatomical weights as the skin below. */
public final class HoodedJacket {
    public static final int BOTH=0, UP=1, DOWN=2;
    public record Panel(int anatomy,int hood,int rgb,float x,float y,float z,float w,float h,float d){}
    /** Torso and sleeves share the chest slot. A raised hood can stay over a chestplate. */
    public enum Fit {
        NONE(false,false,false), HOOD_ONLY(false,true,false),
        RAISED(true,true,false), LOWERED(true,false,false), RAISED_CLEAR(true,true,true), LOWERED_CLEAR(true,false,true);
        public final boolean body,up,clearBack;
        Fit(boolean body,boolean up,boolean clearBack){this.body=body;this.up=up;this.clearBack=clearBack;}
        public static Fit of(int choice,boolean helmet,boolean chest,boolean back){
            if(choice!=UP && choice!=DOWN)return NONE;
            boolean raised=choice==UP && !helmet;
            if(chest)return raised?HOOD_ONLY:NONE;
            if(back)return raised?RAISED_CLEAR:LOWERED_CLEAR;
            return raised?RAISED:LOWERED;
        }
        public boolean showBackPrint(boolean far){return body && !clearBack && !far;}
        public boolean accepts(Panel p,boolean far){
            if(this==NONE || p.hood()!=BOTH && p.hood()!=(up?UP:DOWN))return false;
            if(p.anatomy()==ConsumeAnatomy.LEFT_LEG || p.anatomy()==ConsumeAnatomy.RIGHT_LEG)return false;
            if(!body && p.anatomy()!=ConsumeAnatomy.HEAD)return false;
            if(clearBack && p.anatomy()==ConsumeAnatomy.BODY && p.z()>=1.5F)return false;
            // Keep the two sleeve bands readable when suppressing the finer stitching.
            return !far || p.rgb()==BAND || Math.max(p.w(),Math.max(p.h(),p.d()))>=3.8F
                    && (p.h()>=1.2F || p.w()>7);
        }
    }
    public static boolean coversForearm(float growth){return growth<.36F;}
    public static boolean showCuff(float growth,boolean guard){return !guard && growth<.12F;}
    private static boolean showSleeve(float y,float growth,boolean guard){
        if(y>=9)return showCuff(growth,guard);
        return y>=5?coversForearm(growth):growth<.67F;
    }
    static float flare(double speed,double lift,double turn,boolean carrying){
        return ConsumeGrip.ease((float)(Math.max(0,speed-.045)*2.6+Math.abs(lift)*.85
                +Math.min(.38,Math.abs(turn)*.012)+(carrying?.17:0)));
    }
    static float hem(float pixelY){return ConsumeGrip.ease((pixelY-6.6F)/5.6F);}
    static boolean show(Panel p,float sleeve,boolean shield,boolean wings){
        if(p.anatomy()==ConsumeAnatomy.LEFT_ARM||p.anatomy()==ConsumeAnatomy.RIGHT_ARM){
            // Fold the cuff first. The same boundaries reconstruct shoulder, elbow, then wrist.
            return showSleeve(p.y(),sleeve,shield);
        }
        // Leave the base garment in place. Only the raised seams under the wing roots retract.
        return !wings || p.anatomy()!=ConsumeAnatomy.BODY || p.z()<2.3F || p.y()<2 || p.y()>6;
    }
    static int weave(Panel p,float progress,int lead){
        if(progress<=0 || progress>=1)return p.rgb();
        int region=p.anatomy();
        float center=p.y()+p.h()*.5F;
        float path;
        if(region==ConsumeAnatomy.RIGHT_ARM||region==ConsumeAnatomy.LEFT_ARM){
            int side=region==ConsumeAnatomy.LEFT_ARM?1:-1;
            path=.08F+.49F*(1-Math.min(1,center/10F))+(lead==side?0:.085F);
        }else if(region==ConsumeAnatomy.BODY&&p.h()<4&&p.hood()==BOTH){
            path=.64F+.18F*Math.min(1,center/10F);
        }else return p.rgb();
        float amount=ConsumeGrip.ease(1-Math.abs(path-progress)/.18F);
        if(amount<=0)return p.rgb();
        int rgb=p.rgb();
        int r=(rgb>>16)&255,g=(rgb>>8)&255,b=rgb&255;
        int red=p.h()<1.5F?192:86;
        return 0xff000000|((int)(r+(red-r)*amount)<<16)|((int)(g+(18-g)*amount)<<8)|(int)(b+(33-b)*amount);
    }
    /** Matching trousers and boots are local wardrobe parts, each yielding to its own armor slot. */
    public enum Legwear {
        NONE(false,false), DENIM(true,false), BOOTS(false,true), BOTH(true,true);
        public final boolean denim,boots;
        Legwear(boolean denim,boolean boots){this.denim=denim;this.boots=boots;}
        public static Legwear of(int choice,boolean leggings,boolean footwear){
            if(choice!=4 && choice!=5)return NONE;
            return leggings?(footwear?NONE:BOOTS):(footwear?DENIM:BOTH);
        }
        public boolean accepts(Panel p,boolean far){
            if(p.anatomy()!=ConsumeAnatomy.LEFT_LEG && p.anatomy()!=ConsumeAnatomy.RIGHT_LEG)return false;
            return (p.y()>=20.25F?boots:denim) && (!far || p.w()>4 && p.d()>4);
        }
    }
    private final List<Panel> panels=new ArrayList<>();
    private static final int BODY=ConsumeAnatomy.BODY,HEAD=ConsumeAnatomy.HEAD;
    private static final int INK=0x18181e,COAL=0x25262c,LEATHER=0x33343b,GRAIN=0x44444b,
            WELT=0x635d58,STEEL=0xc8bba5,LINING=0x54545b,FOLD=0x74747a,
            FLEECE=0x99999c,LIP=0xbdbcb6,WINE=0x711b24,BRICK=0xbf302d;
    static final int BAND=0xffe5e1d5,SHIRT=0xfff4f0e8;
    /** Same strips in the articulated body and the first-person hand model. Both
     * bands stay in the rigid part of the upper arm, between shoulder and elbow. */
    public record Sleeve(float y,float height,float thickness,int color){
        // First-person cuffs consume ARGB directly. Match the opaque third-person panels
        // even for the dark fabric swatches authored as six-digit RGB.
        public Sleeve { color |= 0xff000000; }
        public boolean visible(float growth,boolean guard){return showSleeve(y,growth,guard);}
    }
    public static final List<Sleeve> SLEEVES=List.of(
            new Sleeve(-.38F,6.52F,.42F,LEATHER),
            new Sleeve(3.05F,.59F,.475F,BAND),
            new Sleeve(4.08F,.59F,.475F,BAND),
            new Sleeve(5.73F,3.97F,.38F,COAL),
            new Sleeve(9.06F,1.37F,.46F,INK),
            new Sleeve(9.32F,.23F,.48F,WELT),
            new Sleeve(10.28F,.62F,.31F,SHIRT));
    static final Panel SHELL=new Panel(BODY,BOTH,0xff000000|COAL,-4.32F,-.28F,-2.36F,8.64F,12.22F,4.72F);
    private void box(int part,int hood,int color,float x,float y,float z,float w,float h,float d){
        panels.add(new Panel(part,hood,0xff000000|color,x,y,z,w,h,d));
    }
    private void pair(int part,int hood,int color,float x,float y,float z,float w,float h,float d){
        box(part,hood,color,x,y,z,w,h,d);
        box(part,hood,color,-x-w,y,z,w,h,d);
    }
    public static List<Panel> panels(boolean slim){return List.copyOf(new HoodedJacket(slim).panels);}
    private HoodedJacket(boolean slim){
        shell();
        hood();
        for(int side:new int[]{-1,1}){
            sleeve(side,slim?3:4);
            leg(side);
        }
    }
    private void shell(){
        // Waist-length hide over a zipped sweatshirt. Keep the inner placket still as the hem opens.
        panels.add(SHELL);
        box(BODY,BOTH,LEATHER,-4.45F,-.39F,-2.47F,8.90F,2.57F,4.94F);
        box(BODY,BOTH,INK,-4.34F,10.86F,-2.49F,8.68F,1.57F,4.98F);
        box(BODY,BOTH,FOLD,-1.42F,.02F,-2.54F,2.84F,11.82F,.36F);
        box(BODY,BOTH,LINING,-.25F,3.09F,-2.59F,.50F,8.83F,.19F);
        box(BODY,BOTH,LIP,-.09F,3.13F,-2.635F,.18F,8.37F,.16F);
        box(BODY,BOTH,STEEL,-.24F,3.66F,-2.80F,.48F,.72F,.27F);
        // Shirt points sit inside the red facing. Keep the central opening dark.
        box(BODY,BOTH,WINE,-1.88F,-.27F,-2.65F,3.76F,3.45F,.33F);
        box(BODY,BOTH,BRICK,-1.64F,-.12F,-2.70F,3.28F,3.51F,.21F);
        box(BODY,BOTH,INK,-.88F,-.18F,-2.74F,1.76F,1.85F,.18F);
        pair(BODY,BOTH,SHIRT,.72F,-.20F,-2.84F,.65F,1.15F,.19F);
        pair(BODY,BOTH,SHIRT,.40F,.87F,-2.86F,.60F,.68F,.22F);
        pair(BODY,BOTH,0xd3cec3,.14F,1.48F,-2.83F,.51F,.57F,.19F);
        box(BODY,BOTH,0xc8c6c1,-.27F,1.96F,-2.76F,.54F,.92F,.19F);
        pair(BODY,BOTH,0xe4483c,1.36F,.02F,-2.75F,.39F,1.80F,.19F);
        pair(BODY,BOTH,LEATHER,1.05F,2.07F,-2.71F,3.29F,8.93F,.49F);
        pair(BODY,BOTH,INK,1.03F,4.02F,-2.77F,.43F,7.37F,.25F);
        pair(BODY,BOTH,WELT,1.13F,4.19F,-2.80F,.15F,7.12F,.14F);
        pair(BODY,BOTH,INK,1.01F,10.86F,-2.81F,3.42F,1.62F,.46F);
        pair(BODY,BOTH,GRAIN,1.13F,11.81F,-2.85F,3.17F,.21F,.23F);
        // Separate shirttails clear the denim.
        box(BODY,BOTH,0xe2ded4,-4.16F,12.20F,-2.64F,8.32F,1.03F,.64F);
        box(BODY,BOTH,SHIRT,-3.05F,12.39F,-2.70F,2.94F,1.01F,.29F);
        box(BODY,BOTH,0xeeeae2,.11F,12.39F,-2.70F,2.94F,.85F,.29F);
        pair(BODY,BOTH,0xd1ccc1,3.86F,12.13F,-2.44F,.48F,.93F,4.68F);
        for(int i=0;i<4;i++){
            float x=2.16F-.48F*i,y=-.21F+1.13F*i;
            pair(BODY,BOTH,i==0?FLEECE:FOLD,x-.34F,y,-2.87F-.02F*i,.95F,1.19F,.54F);
            pair(BODY,BOTH,i<2?LIP:FLEECE,x-.34F,y+.04F,-2.98F-.02F*i,.26F,1.10F,.23F);
            pair(BODY,BOTH,i==1?GRAIN:COAL,x+.53F,y-.04F,-3.08F-.02F*i,1.16F,1.17F,.68F);
            pair(BODY,BOTH,WELT,x+.52F,y+.01F,-3.14F-.02F*i,.19F,1.09F,.29F);
        }
        pair(BODY,BOTH,STEEL,2.85F,1.17F,-3.25F,.34F,.34F,.18F);
        pair(BODY,BOTH,INK,1.94F,5.08F,-2.85F,2.18F,.48F,.23F);
        pair(BODY,BOTH,WELT,1.94F,5.02F,-2.88F,2.18F,.18F,.21F);
        box(BODY,BOTH,STEEL,-2.39F,5.11F,-2.96F,.34F,.52F,.24F);
        for(int i=0;i<3;i++){
            pair(BODY,BOTH,INK,3.37F-i*.47F,7.41F+i*.59F,-2.84F-.01F*i,.72F,.66F,.26F);
        }
        // Keep the embroidered field between the side seams clear.
        pair(BODY,BOTH,GRAIN,.24F,2.01F,2.32F,3.97F,.47F,.23F);
        pair(BODY,BOTH,INK,3.47F,2.49F,2.26F,.66F,8.29F,.24F);
        pair(BODY,BOTH,GRAIN,3.39F,2.62F,2.31F,.19F,7.94F,.25F);
        box(BODY,BOTH,GRAIN,-4.19F,11.13F,2.43F,8.38F,.28F,.14F);
        // The back flap yields to a cape or elytra and stays below the wing roots.
        box(BODY,BOTH,0xe3dfd7,-4.14F,12.06F,2.04F,8.28F,1.09F,.43F);
        box(BODY,BOTH,0xefede7,-3.12F,12.63F,2.20F,6.24F,.83F,.32F);
    }
    private void sleeve(int side,float width){
        int arm=side<0?ConsumeAnatomy.RIGHT_ARM:ConsumeAnatomy.LEFT_ARM;
        float x=side<0?-4-width:4;
        for(var layer:SLEEVES){
            float a=layer.thickness();
            box(arm,BOTH,layer.color(),x-a,layer.y(),-2-a,width+2*a,layer.height(),4+2*a);
        }
        box(arm,BOTH,GRAIN,x-.46F,-.44F,-2.46F,width+.92F,1.31F,4.92F);
        box(arm,BOTH,WELT,x-.47F,.72F,-2.47F,width+.94F,.22F,4.94F);
        box(arm,BOTH,STEEL,x+width*.5F-.28F,9.72F,-2.53F,.49F,.39F,.25F);
        box(arm,BOTH,INK,x+.16F,5.22F,2.29F,width-.32F,2.22F,.27F);
        box(arm,BOTH,GRAIN,x+width*.28F,6.55F,-2.46F,width*.65F,.38F,.27F);
        box(arm,BOTH,LEATHER,x+width*.12F,7.18F,-2.45F,width*.49F,.28F,.22F);
        box(arm,BOTH,GRAIN,x+width*.08F,2.25F,-2.465F,width*.84F,.22F,.18F);
    }
    /** Shape the cloth once, in model space. The ridge extends ahead of the forehead and
     * the lower folds flare out to overlap the collar without pulling the player's head. */
    static void drape(float[] vertex){
        float x=vertex[0]*16,y=vertex[1]*16,z=vertex[2]*16;
        float crown=Math.min(1,Math.max(0,-y/8.6F));
        float ridge=1-Math.abs(x)/4.85F;
        float front=.5F-z*.10F;
        vertex[0]=x*(1+.071F*(1-crown)-.036F*crown)/16;
        vertex[1]=(y+crown*(.34F-1.21F*ridge+.29F*front)
                +(1-crown)*(.63F-.92F*front))/16;
        vertex[2]=(z+(.62F-.81F*front)*(1-crown)+crown*(.13F-front*(1.28F+ridge*.65F)))/16;
    }
    private void hood(){
        // Ribbed brim and a recessed charcoal lining. The face opening follows the player's gaze.
        box(HEAD,UP,FOLD,-4.74F,-8.66F,-4.57F,9.48F,.91F,9.21F);
        box(HEAD,UP,FLEECE,-4.22F,-9.01F,-4.81F,8.44F,.58F,9.23F);
        box(HEAD,UP,LINING,-4.56F,-8.36F,-5.09F,9.12F,.83F,.64F);
        box(HEAD,UP,LIP,-3.89F,-8.92F,-5.23F,7.78F,.75F,.97F);
        box(HEAD,UP,FOLD,-4.66F,-8.34F,4.05F,9.32F,8.47F,.94F);
        box(HEAD,UP,FLEECE,-3.87F,-8.53F,4.63F,7.74F,6.44F,.56F);
        box(HEAD,UP,FOLD,-.18F,-8.29F,5.11F,.36F,6.42F,.19F);
        pair(HEAD,UP,FLEECE,4.09F,-8.39F,-4.59F,.85F,8.49F,9.13F);
        pair(HEAD,UP,LINING,3.96F,-7.88F,-4.97F,1.02F,8.04F,.52F);
        pair(HEAD,UP,FLEECE,4.42F,-7.88F,-5.04F,.69F,6.87F,.79F);
        pair(HEAD,UP,LIP,4.45F,-7.74F,-5.12F,.26F,6.02F,.19F);
        pair(HEAD,UP,FLEECE,3.77F,-8.61F,-5.15F,.96F,.94F,.91F);
        pair(HEAD,UP,FOLD,4.11F,-1.16F,-4.62F,.97F,1.52F,9.41F);
        pair(HEAD,UP,LINING,4.17F,-.34F,-4.76F,.99F,.81F,9.44F);
        for(int i=0;i<4;i++){
            float z=2.51F-i*1.56F,y=-4.93F+i*.86F;
            pair(HEAD,UP,FOLD,4.80F,y,z,.21F+i*.017F,-y-.76F,2.12F);
            pair(HEAD,UP,0xaeaeb0,4.86F,y-.29F,z-.02F,.19F,.29F,1.54F);
            pair(HEAD,UP,i==0?FLEECE:FOLD,.51F+i*.97F,-1.92F-.62F*i,4.93F,1.01F,1.82F,.32F+i*.01F);
        }
        box(BODY,UP,LINING,-3.92F,-.69F,2.21F,7.84F,1.86F,1.39F);
        box(BODY,UP,FOLD,-3.27F,-.65F,3.32F,6.54F,1.48F,.78F);
        pair(BODY,BOTH,LINING,3.14F,-.83F,-1.88F,1.26F,.97F,4.52F);
        // Dropped hood nests just below the neck, leaving the back detail exposed.
        box(BODY,DOWN,LINING,-3.89F,-.47F,1.72F,7.78F,1.85F,2.07F);
        box(BODY,DOWN,FOLD,-3.54F,.83F,2.47F,7.08F,1.72F,1.47F);
        box(BODY,DOWN,FLEECE,-2.74F,2.16F,2.51F,5.48F,.95F,1.28F);
        box(BODY,DOWN,FOLD,-1.73F,2.91F,2.55F,3.46F,.61F,.97F);
        pair(BODY,DOWN,FLEECE,2.43F,-.52F,2.17F,1.62F,1.65F,1.78F);
        pair(BODY,DOWN,LIP,1.43F,.49F,3.72F,1.87F,.68F,.39F);
        box(BODY,DOWN,FLEECE,-1.48F,1.02F,3.86F,2.96F,.54F,.27F);
    }
    private void leg(int side){
        int leg=side<0?ConsumeAnatomy.RIGHT_LEG:ConsumeAnatomy.LEFT_LEG;
        float x=side*1.9F;
        // Split at the knee, matching the base skin's bend. Bind the sole to the foot as it lifts.
        box(leg,BOTH,0x374251,x-2.31F,11.98F,-2.31F,4.62F,5.76F,4.62F);
        box(leg,BOTH,0x303946,x-2.29F,17.49F,-2.29F,4.58F,3.07F,4.58F);
        box(leg,BOTH,0x444e5c,x-1.07F+.42F*side,13.88F,-2.34F,2.14F,.39F,.10F);
        box(leg,BOTH,0x3e4959,x-.88F+.04F*side,14.41F,-2.35F,1.76F,.31F,.10F);
        box(leg,BOTH,0x404a58,x-.91F-.59F*side,16.21F,-2.33F,1.82F,.48F,.10F);
        box(leg,BOTH,0x2b3546,x+side*2.28F-.08F,12.33F,-1.47F,.16F,7.11F,.25F);
        box(leg,BOTH,0x28303c,x-1.44F,17.22F,-2.42F,2.88F,.38F,.27F);
        box(leg,BOTH,0x394453,x-.97F,18.56F,-2.35F,2.38F,.43F,.21F);
        box(leg,BOTH,0x26303e,x-1.48F,12.76F,2.21F,2.96F,2.18F,.24F);
        box(leg,BOTH,0x4b5461,x-1.51F,12.78F,2.36F,3.02F,.28F,.15F);
        box(leg,BOTH,0x212630,x-2.37F,19.71F,-2.37F,4.74F,.86F,4.74F);
        box(leg,BOTH,0x302b2a,x-2.33F,20.25F,-2.33F,4.66F,3.54F,4.66F);
        box(leg,BOTH,0x443b36,x-2.35F,22.01F,-2.88F,4.70F,1.56F,3.14F);
        box(leg,BOTH,0x171619,x-2.39F,23.41F,-2.93F,4.78F,.66F,5.31F);
        box(leg,BOTH,0x64574c,x-.96F,21.08F,-2.43F,1.92F,.24F,.28F);
        box(leg,BOTH,0x65594f,x-.89F,21.62F,-2.45F,1.78F,.23F,.24F);
    }
}
