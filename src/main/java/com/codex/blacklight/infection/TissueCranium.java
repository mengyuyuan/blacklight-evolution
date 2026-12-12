package com.codex.blacklight.infection;

import com.codex.blacklight.infection.TissueStride.Cell;

/** Late growths, in head-local voxel units. +Y is up, +Z points out of the mouth. */
public final class TissueCranium {
    public static final int BIRD=0, BULL=1, HOG=2, HUMAN=3, HUNTER=4;
    private static final int EYE=0xff3528;
    private static final int SOCKET=0x130f19;
    private TissueCranium(){}

    public static void draw(Cell out,int kind,int side,float stage,float open,
                            int dark,int hide,int plate,int red,int horn){
        float s=side<0?-1F:1F;
        float t=unit(stage),gape=unit(open);
        float w=kind==BIRD?1.92F:kind==BULL?2.27F:2.14F;
        float a=gape*(kind==HUMAN?.57F:kind==HOG?.32F:kind==BULL?.29F:.41F);

        block(out,hide,0,-.04F,-.21F,2*w,3.78F,4.19F);
        out.box(.09F*s,1.66F,-.32F,2*w+.12F,1.07F,3.83F,.075F,0,.036F*s,plate);
        block(out,dark,0,-1.38F,.16F,2*w-.34F,1.22F,3.46F);
        block(out,SOCKET,0,.31F,1.94F,2*w-.08F,2.20F,.59F);

        // Corner windows keep both the frontal and profile slit clear of the muzzle.
        for(int i=-1;i<=1;i+=2){
            float x=i*s;
            boolean bone=kind==HUMAN&&i>0;
            float tilt=(kind==BIRD?.225F:kind==BULL?.09F:.155F)*x;
            out.box(x*(w-.04F),.51F,1.21F,.55F,1.12F,2.10F,.06F,0,0,SOCKET);
            out.box(x*(w+.239F),.58F,1.43F,.13F,.33F+.05F*t,1.44F,.11F,0,0,EYE);
            out.box(x*(w-.82F),.54F,2.25F,1.31F,.36F+.05F*t,.20F,0,0,tilt,EYE);
            out.box(x*(w-.76F),1.19F,1.84F,1.98F,.68F,1.46F,.04F,0,tilt,bone?horn:plate);
            out.box(x*(w-.025F),-.61F,.93F,.65F,1.11F,2.41F,-.20F,-x*.09F,x*.05F,bone?horn:plate);
        }
        switch(kind){
            case BIRD -> bird(out,s,t,a,dark,hide,plate,red,horn);
            case BULL -> bull(out,s,t,a,dark,hide,plate,red,horn);
            case HOG -> hog(out,s,t,a,dark,hide,plate,red,horn);
            case HUMAN -> human(out,s,t,a,dark,hide,plate,red,horn);
            default -> hunter(out,s,t,a,dark,hide,plate,red,horn);
        }
    }

    private static float unit(float value){
        return Float.isFinite(value)?Math.max(0F,Math.min(1F,value)):0F;
    }
    private static void block(Cell out,int rgb,float x,float y,float z,float dx,float dy,float dz){
        out.box(x,y,z,dx,dy,dz,0,0,0,rgb);
    }
    // A single hinge behind the cheeks carries the rami, teeth and lining.
    private static void jaw(Cell out,float a,int rgb,float x,float y,float z,
                            float dx,float dy,float dz,float pitch,float roll){
        float c=(float)Math.cos(a),s=(float)Math.sin(a);
        y+=1.04F;
        z-=.73F;
        out.box(x,c*y-s*z-1.04F,s*y+c*z+.73F,dx,dy,dz,pitch+a,0,roll,rgb);
    }

    private static void bird(Cell o,float s,float t,float a,int dark,int hide,int plate,int red,int horn){
        // Back-swept, staggered crest above a deep, squared-off hooked bill.
        o.box(-s*.32F,2.12F,-.62F,1.49F,.82F,3.78F,.24F,0,-.09F*s,dark);
        o.box(s*.44F,2.49F+t*.29F,-.85F,1.16F,1.17F,3.48F+t*.75F,.36F+t*.13F,-.12F*s,.09F*s,red);
        o.box(s*.49F,2.84F+t*.43F,-1.60F,.82F,.66F,2.38F+.64F*t,.36F+t*.13F,-.12F*s,0,plate);
        o.box(0,.57F,2.41F,.92F,1.44F,1.61F,.39F,0,0,plate);
        o.box(0,-.29F,3.06F,2.54F,1.14F,2.31F,.053F,0,0,horn);
        o.box(0,-.48F,4.42F,1.71F,1.10F,1.41F,.32F,0,0,horn);
        o.box(0,-1.08F,4.99F,1.09F,1.32F+.22F*t,.83F,.21F,0,0,dark);
        for(int i=-1;i<=1;i+=2){
            float x=s*i;
            o.box(1.265F*x,-.255F,3.28F,.14F,.32F,.68F,.12F,0,0,dark);
            o.box(1.73F*x,-.88F,-.45F,.91F,1.12F,2.86F,-.37F,-.14F*x,0,hide);
        }
        block(o,SOCKET,0,-1.08F,2.88F,2.12F,.57F,2.47F);
        jaw(o,a,red,0,-1.31F,2.74F,1.91F,.31F,2.68F,-.04F,0);
        jaw(o,a,plate,0,-1.64F,2.52F,2.17F,.64F,3.02F,-.08F,0);
        jaw(o,a,horn,0,-1.50F,4.10F,1.45F,.57F,.78F,-.18F,0);
        jaw(o,a,red,.25F*s,-2.08F,1.47F,.89F,1.37F+.44F*t,.88F,-.17F,s*.19F);
    }

    private static void bull(Cell o,float s,float t,float a,int dark,int hide,int plate,int red,int horn){
        // Broad yoke opening into elevated, ivory terminal segments.
        for(int i=-1;i<=1;i+=2){
            float x=i*s;
            float rise=i>0?t*.55F:0F;
            float reach=4.49F+.56F*t;
            o.box(2.25F*x,1.35F,-.57F,1.52F,1.49F,1.91F,0,0,.10F*x,dark);
            o.box((3.37F+.21F*t)*x,1.40F,-.80F,2.85F+.70F*t,1.04F,1.20F,0,.15F*x,.055F*x,horn);
            o.box(reach*x,1.49F,-.94F,.47F,1.13F,1.25F,0,.15F*x,.11F*x,plate);
            o.box((reach+.80F)*x,1.96F+.18F*rise,-.88F,2.16F,.85F,.91F,0,-.14F*x,(.53F+.13F*rise)*x,horn);
            o.box((reach+1.61F)*x,2.83F+rise*.52F,-.56F,.57F,1.62F+rise,.61F,.30F,0,-.30F*x,horn);
            o.box(2.42F*x,.02F,-.86F,1.51F,.65F,1.45F,0,-.18F*x,-.33F*x,hide);
        }
        o.box(0,.15F,2.31F,1.05F,2.51F,1.51F,.44F,0,0,hide);
        block(o,hide,0,-.62F,3.05F,3.74F,1.35F,2.23F);
        block(o,plate,0,-.63F,4.03F,3.44F,.99F,.81F);
        for(int i=-1;i<=1;i+=2)
            o.box(i*s*.921F,-.55F,4.44F,.66F,.41F,.15F,0,0,-i*s*.23F,SOCKET);
        block(o,SOCKET,0,-1.42F,2.93F,3.39F,.55F,2.29F);
        jaw(o,a,red,0,-1.55F,3.25F,3.31F,.31F,1.98F,0,0);
        jaw(o,a,dark,0,-1.87F,2.77F,3.53F,.65F,2.87F,0,0);
        jaw(o,a,plate,0,-2.14F,1.41F,2.33F,.92F,1.61F,-.28F,0);
        jaw(o,a,red,.20F*s,-2.63F,1.14F,1.08F,1.53F+.30F*t,1.08F,-.21F,.11F*s);
        o.box(s*.17F,1.92F,1.21F,1.10F,1.09F,2.07F,.50F,0,-.15F*s,plate);
    }

    private static void hog(Cell o,float s,float t,float a,int dark,int hide,int plate,int red,int horn){
        o.box(0,.09F,2.42F,1.19F,1.28F,1.71F,.43F,0,0,hide);
        block(o,hide,0,-.57F,3.02F,3.47F,1.33F,2.49F);
        o.box(-.11F*s,-.49F,4.32F,2.97F,1.41F,.93F,0,0,-.07F*s,red);
        for(int i=-1;i<=1;i+=2){
            float x=i*s;
            float tusk=i>0?.55F+.57F*t:0F;
            o.box(.72F*x-.11F*s,-.47F-.05F*i,4.79F,.49F,.67F,.17F,0,0,-.15F*x,SOCKET);
            o.box(1.87F*x,1.88F,-.70F,1.31F,1.81F,.82F,-.27F,.24F*x,-.60F*x,hide);
            o.box(2.17F*x,2.19F,-.33F,.88F,1.21F,.31F,-.29F,.24F*x,-.60F*x,i>0?dark:red);
            o.box(1.73F*x,-.79F,2.77F,.73F,.96F,1.38F,.18F,-.08F*x,0,plate);
            o.box(1.95F*x,-1.21F,2.89F,.41F,.87F,.53F,.22F,0,.29F*x,horn);
            jaw(o,a,horn,1.81F*x,-1.50F,3.57F,1.10F,.65F,.85F,-.23F,.39F*x);
            jaw(o,a,horn,2.25F*x,-.74F+tusk*.21F,3.81F,.67F,1.68F+tusk*.53F,.70F,.20F,-.16F*x);
            jaw(o,a,horn,2.17F*x,.16F+tusk*.59F,3.86F,.43F,.85F+tusk*.44F,.51F,-.24F,.41F*x);
        }
        block(o,SOCKET,0,-1.34F,2.85F,3.17F,.45F,2.53F);
        jaw(o,a,red,0,-1.43F,3.33F,3.12F,.38F,1.70F,0,0);
        jaw(o,a,dark,0,-1.79F,2.81F,3.41F,.76F,2.91F,-.05F,0);
        o.box(.26F*s,2.05F,-.23F,1.01F,.83F,2.53F,.24F,0,.09F*s,plate);
    }

    private static void human(Cell o,float s,float t,float a,int dark,int hide,int plate,int red,int horn){
        // One continuous brow-to-cheek mask. The exposed half carries a gaping tear.
        o.box(1.04F*s,1.67F,.65F,2.22F,1.23F,3.17F,.08F,0,.11F*s,horn);
        o.box(2.10F*s,1.03F,-.42F,.65F,1.98F,1.30F,-.14F,0,.09F*s,horn);
        o.box(1.47F*s,-.20F,2.20F,1.52F,.74F,.78F,-.11F,0,.21F*s,horn);
        o.box(.18F*s,.28F,2.34F,.69F,1.74F,.89F,.34F,0,-.09F*s,horn);
        block(o,dark,.04F*s,-.20F,2.85F,.54F,.42F,.21F);
        o.box(-1.67F*s,1.86F,.48F,1.14F,1.41F+.37F*t,1.82F,.23F,0,.31F*s,plate);
        o.box(-.86F*s,1.52F,1.68F,.39F,2.05F,1.09F,.24F,0,-.59F*s,red);
        block(o,SOCKET,0,-1.12F,1.98F,3.66F,1.73F,1.60F);
        o.box(-1.38F*s,-.59F,2.42F,1.41F,.49F,.91F,0,0,-.34F*s,red);
        o.box(.65F*s,-.59F,2.52F,1.91F,.45F,.94F,0,0,.10F*s,horn);
        for(int i=-2;i<=2;i++){
            float x=s*i;
            float z=2.98F-i*i*.053F;
            block(o,horn,x*.612F,-.84F,z,.44F,i==-1?.89F:.61F,.45F);
            jaw(o,a,i<0?plate:horn,x*.59F,-1.53F,z-.04F,.43F,i==2?.92F:.58F,.47F,-.09F,0);
        }
        jaw(o,a,red,0,-1.70F,2.26F,3.42F,.42F,1.55F,0,0);
        jaw(o,a,dark,0,-2.02F,1.94F,3.51F,.67F,2.27F,0,0);
        jaw(o,a,horn,.94F*s,-1.96F,2.36F,1.75F,.62F,1.61F,0,-.06F*s);
        jaw(o,a,red,-1.78F*s,-1.38F,1.59F,.59F,1.36F,1.23F,-.33F,.13F*s);
        o.box(-2.03F*s,1.60F,-.98F,.91F,1.31F+t*.58F,1.17F,-.20F,0,.49F*s,dark);
    }

    private static void hunter(Cell o,float s,float t,float a,int dark,int hide,int plate,int red,int horn){
        o.box(0,.26F,2.52F,1.24F,1.65F,2.23F,.43F,0,0,plate);
        o.box(0,-.35F,3.00F,3.12F,1.04F,2.40F,.13F,0,0,hide);
        o.box(0,-.46F,4.29F,1.97F,.92F,1.30F,.24F,0,0,dark);
        block(o,SOCKET,0,-1.01F,2.85F,2.88F,.90F,2.65F);
        jaw(o,a,red,0,-1.50F,2.81F,2.64F,.39F,2.79F,.07F,0);
        jaw(o,a,dark,0,-1.87F,2.52F,2.86F,.71F,3.03F,.07F,0);
        for(int i=-1;i<=1;i+=2){
            float x=s*i;
            o.box(x*1.81F,1.59F,-.53F,1.21F,1.41F,2.11F,.28F,-.23F*x,-.21F*x,plate);
            o.box(x*2.19F,2.14F,-1.57F,.91F,1.28F+.41F*t,1.32F,.45F,-.28F*x,-.26F*x,dark);
            o.box(x*2.39F,.11F,-.69F,.94F,1.26F,2.25F,.40F,-.27F*x,-.23F*x,plate);
            o.box(x*1.64F,-.57F,2.49F,.68F,.96F,1.82F,.26F,-.22F*x,0,plate);
            o.box(x*1.38F,-.89F,3.39F,.61F,.58F,1.50F,.06F,-.17F*x,0,red);
            o.box(x*1.34F,-1.28F,3.71F,.46F,1.21F+.28F*t,.49F,-.19F,0,.085F*x,horn);
            block(o,horn,x*.64F,-1.04F,4.21F,.48F,.79F,.53F);
            jaw(o,a,plate,x*.71F,-1.85F,3.89F,1.03F,.74F,1.41F,-.18F,0);
            jaw(o,a,horn,x*1.39F,-1.39F,2.99F,.39F,.88F,.44F,.23F,.09F*x);
        }
        o.box(s*.22F,1.96F,.05F,1.31F,1.05F,3.28F,.31F,0,.14F*s,plate);
    }
}
