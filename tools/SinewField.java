import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import static java.lang.Math.*;

/** Offline surface field for long organic meshes. No input art. */
public class SinewField {
    static double rnd(int x,int y) {
        int z=(x*1274126177+y*1597334677)^0x21513507;
        z=(z^(z>>>16))*0x7feb352d;
        z=(z^(z>>>15))*0x846ca68b;
        return ((z^(z>>>16))&0xffffff)/8388608.-1;
    }
    static double curve(double t){return t*t*(3-2*t);}
    static double mix(double a,double b,double w){return a+(b-a)*w;}
    static double n(double u,double v,int cycle,int rows){
        double x=u*cycle,y=v*rows;
        int i=(int)floor(x),j=(int)floor(y);
        double t=curve(x-i),s=curve(y-j);
        int a=floorMod(i,cycle),b=(a+1)%cycle;
        return mix(mix(rnd(a,j),rnd(b,j),t),mix(rnd(a,j+1),rnd(b,j+1),t),s);
    }
    static double clamp(double a){return max(0,min(1,a));}
    static int rgb(double a){return (int)(255*clamp(a/255));}
    record Sample(double height,double split,double wet,double meat) {}
    static Sample field(double u,double v) {
        double fib=n(u,v,105,78)+.67*n(u,v,210,162);
        double tissue=n(u,v,15,19)+.52*n(u,v,38,43)+fib*.14;
        double d=u+.069*n(u,v,5,6)+.013*n(u,v,17,14)+.0045*n(u,v,32,34)+.0015*fib;
        double f=2*PI*d;
        double band=sin(f*5+.85*sin(f*3+v*11)+1.17*n(d,v,8,5));
        double spine=sqrt(abs(band));
        double cords=pow(abs(cos(f*14+v*4+1.3*n(d,v,12,12))),.54);
        double micro=n(d,v,51,19)+.56*n(d,v,97,44);
        double split=pow(clamp(1-abs(band)*2.85),1.3)*clamp(.53+1.17*n(d+.37,v,10,10)+.22*tissue);
        double tear=pow(clamp(1-abs(cos(f*8+4*n(d,v,5,6)-v*18))*5),1.7);
        split=max(split,tear*clamp(n(u,v+.7,8,9)+.12));
        double film=clamp(.47+.48*tissue+.21*n(d,v,4,6));
        double h=spine+.24*cords+.091*micro+.123*tissue-.32*split+.049*fib;
        return new Sample(h,split,film,clamp(.2+.59*n(d+.23,v,11,7)-.27*tissue));
    }
    public static void main(String[] args)throws Exception {
        int w=256,h=768;
        BufferedImage img=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        Sample[][] samples=new Sample[h][w];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)samples[y][x]=field(x/(double)w,y/(double)h);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            Sample m=samples[y][x];
            double dx=samples[y][(x+1)%w].height-samples[y][(x+w-1)%w].height;
            double dy=samples[min(h-1,y+1)][x].height-samples[max(y-1,0)][x].height;
            double shine=exp(-28*(pow(dx-.19,2)+pow(dy+.057,2)));
            double broad=clamp((m.height-.23)*.83);
            double glint=(.13+.87*m.wet)*pow(shine,3.8)*broad;
            double base=16+66*broad*broad+glint*132+13*dx+.055*rnd(x,y)*100;
            double warm=m.split*(132+96*m.wet);
            int r=rgb(base*.93+warm+m.meat*61);
            int g=rgb(base*.86+warm*.105+m.meat*5);
            int b=rgb(base*.84+warm*.072+m.meat*6+glint*21);
            img.setRGB(x,y,y>=761 ? 0xff913d : y>=750 ? 0xf9f2ea : r<<16|g<<8|b);
        }
        ImageIO.write(img,"png",new File(args[0]));
    }
}
