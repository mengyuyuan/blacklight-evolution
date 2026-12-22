package com.codex.blacklight.client.renderer;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Local axes of the parked six-wheel tender: nose left, operator facing the near flank. Dimensions are blocks. */
final class PumpTruckModel {
    static final int PAINT=0, STEEL=1, RUBBER=2, GLASS=3, TANK=4, STRIPE=5, GRILLE=6, LIVERY=7,
            WHITE=8, RED=9, AMBER=10, HOSE=11, DIAL=12, PLATE=13, SCRAPE=14, RIM=15;
    record Face(Vec3 a, Vec3 b, Vec3 c, Vec3 d, Vec3 n, int material) {}
    static final class Mesh {
        final List<Face> faces=new ArrayList<>();
        void face(int material, Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
            faces.add(new Face(a,b,c,d,b.subtract(a).cross(c.subtract(a)).normalize(),material));
        }
        void box(int material,double x,double y,double z,double X,double Y,double Z) {
            Vec3 a=v(x,y,z), b=v(X,y,z), c=v(X,Y,z), d=v(x,Y,z);
            Vec3 e=v(x,y,Z), f=v(X,y,Z), g=v(X,Y,Z), h=v(x,Y,Z);
            face(material,b,a,d,c);face(material,e,f,g,h);
            face(material,a,e,h,d);face(material,f,b,c,g);
            face(material,d,h,g,c);face(material,a,b,f,e);
        }
        void pipe(int material,Vec3 start,Vec3 end,double radius,int sides) {
            var axis=end.subtract(start).normalize();
            var u=axis.cross(Math.abs(axis.y)>.91?new Vec3(1,0,0):new Vec3(0,1,0)).normalize().scale(radius);
            var w=axis.cross(u);
            Vec3 old=u;
            for(int i=1;i<=sides;i++){
                double angle=Math.PI*2*i/sides;
                var next=u.scale(Math.cos(angle)).add(w.scale(Math.sin(angle)));
                face(material,start.add(old),start.add(next),end.add(next),end.add(old));
                face(material,end,end.add(old),end.add(next),end.add(next));
                face(material,start,start.add(next),start.add(old),start.add(old));
                old=next;
            }
        }
        void rail(int material,double x,double y,double z,double X,double Y,double Z,double r) {
            pipe(material,v(x,y,z),v(X,Y,Z),r,8);
        }
    }
    static Vec3 v(double x,double y,double z){ return new Vec3(x,y,z); }
    static final Mesh WHEELS=new Mesh(), BODY=new Mesh(), MIRROR=new Mesh(), SCAR=new Mesh(), NEEDLE=new Mesh(), HANDLE=new Mesh();
    static final Mesh[] LINE=new Mesh[24];
    static final Vec3 PIVOT=v(-1,.65,-1.47);
    static final Vec3 MIRROR_PIVOT=v(-5.40,1.97,-.46);

    static final Mesh BEACON=new Mesh(), CRANK=new Mesh(), ROD=new Mesh(), RAM=new Mesh();
    static final double PIN_RADIUS=.106, ROD_LENGTH=.264, FLYWHEEL_X=.546, SHAFT_Y=1.94;
    static final double NEAR_BANK=-.886, FAR_BANK=-1.842;
    static final double[] BANKS={NEAR_BANK,FAR_BANK};
    static final double[] LIGHTS={-2.009,-.943};

    static void machinery() {
        // Staggered twin high pressure stages and exposed crank ears. Shafts
        // and rams are instanced with rigid transforms by PumpTruckRenderer.
        for(double z:BANKS){
            BODY.box(PAINT,-.243,1.728,z-.199,1.21,1.819,z+.199);
            BODY.box(STEEL,FLYWHEEL_X-.06,1.802,z-.072,FLYWHEEL_X+.06,SHAFT_Y,z+.072);
            BODY.pipe(STEEL,v(FLYWHEEL_X,SHAFT_Y,z-.115),v(FLYWHEEL_X,SHAFT_Y,z+.106),.059,8);
            BODY.pipe(PAINT,v(-.221,SHAFT_Y,z),v(.184,SHAFT_Y,z),.154,10);
            BODY.pipe(STEEL,v(.168,SHAFT_Y,z),v(.23,SHAFT_Y,z),.125,10);
            BODY.box(STRIPE,-.194,1.77,z-.176,.082,1.868,z+.176);
            BODY.rail(STEEL,-.123,1.963,z,-.123,2.241,z,.064);
            BODY.rail(HOSE,-.123,2.241,z,-.923,2.241,z,.068);
            BODY.rail(STEEL,-.923,2.241,z,-.923,1.998,z,.082);
            BODY.rail(AMBER,-.623,2.241,z,-.492,2.241,z,.08);
        }
        BODY.rail(STEEL,.546,1.94,FAR_BANK+.108,.546,1.94,NEAR_BANK-.109,.079);
        // The rod axis points from the eccentric toward the slider (-X).
        CRANK.pipe(RUBBER,v(0,0,-.094),v(0,0,-.038),.175,12);
        CRANK.pipe(RIM,v(0,0,-.039),v(0,0,-.024),.154,12);
        CRANK.pipe(AMBER,v(PIN_RADIUS,0,-.035),v(PIN_RADIUS,0,.061),.039,8);
        CRANK.pipe(STEEL,v(0,0,-.042),v(0,0,-.008),.047,8);
        ROD.box(STEEL,-ROD_LENGTH,-.024,-.022,0,.024,.022);
        for(double x:new double[]{-ROD_LENGTH,0})
            ROD.pipe(PAINT,v(x,0,-.026),v(x,0,.026),.048,8);
        RAM.pipe(STEEL,v(-.227,0,0),v(0,0,0),.049,8);
        RAM.pipe(AMBER,v(-.077,0,0),v(-.042,0,0),.061,8);

        // The beacon hood turns with the reflector. Only its lens is luminous.
        BEACON.box(AMBER,-.096,.007,-.072,.096,.121,.068);
        BEACON.box(WHITE,-.06,.032,.06,.06,.104,.083);
        BEACON.box(PAINT,-.093,.016,-.084,.093,.128,-.039);
        for(double z:LIGHTS){
            BODY.pipe(STEEL,v(-4.42,2.38,z),v(-4.42,2.443,z),.163,10);
            BODY.pipe(PAINT,v(-4.42,2.56,z),v(-4.42,2.604,z),.137,10);
            BODY.rail(STEEL,-4.42,2.415,z,-4.42,2.58,z,.036);
        }
        // Front towing shackles, radiator, upper visor, separated cab steps.
        BODY.box(PAINT,-6.108,2.218,-2.474,-5.793,2.341,-.439);
        for(int j=0;j<6;j++) {
            double z=-2.032+j*.212;
            BODY.box(STEEL,-6.252,1.091,z,-6.19,1.453,z+.043);
        }
        for(double z:new double[]{-2.314,-1.497,-.569})
            BODY.rail(PAINT,-6.159,1.553,z,-5.792,2.279,z,.047);
        for(int s:new int[]{-1,1}){
            double z=s>0?-.45:-2.452;
            BODY.box(STEEL,-5.733,1.071,z-.051,-4.068,1.137,z+.051);
            BODY.box(PAINT,-5.671,2.169,z-.068,-4.052,2.245,z+.068);
            BODY.box(GRILLE,-4.539,.849,z-.125,-3.934,.934,z+.125);
            BODY.box(STEEL,-6.508,.484,z-.087,-6.278,.719,z+.087);
            BODY.box(AMBER,-6.253,1.079,z-.042,-6.122,1.181,z+.042);
            BODY.box(PAINT,-3.737,1.047,z-.105,-2.528,1.269,z+.105);
            BODY.box(RED,1.326,1.024,z-.105,1.439,1.205,z+.105);
            BODY.rail(STEEL,-3.663,1.858,z,-.41,1.858,z,.043);
            for(double x:new double[]{-3.639,-2.009,-.444})
                BODY.rail(PAINT,x,1.051,z,x,1.886,z,.053);
            BODY.box(STRIPE,-1.759,1.102,z-.086,-.692,1.254,z+.086);
            BODY.box(STEEL,.949,1.435,z-.075,1.167,1.969,z+.075);
            BODY.rail(PAINT,1.069,1.465,z,1.069,1.07,z,.071);
        }
        BODY.box(GRILLE,-3.782,1.122,-2.391,-3.51,2.435,-.54);
        BODY.box(PAINT,-3.863,2.383,-2.426,-3.462,2.514,-.49);
        BODY.rail(RUBBER,-3.82,2.563,-2.195,-3.734,2.692,-2.193,.113);
        BODY.box(TANK,.864,1.533,-1.214,1.149,1.94,-.658);
    }

    // The field station plays its paired piston stroke on tick 4 of a
    // 47-tick cycle. One full turn between sounds keeps long runs in sync.
    static double phase(double age) { return ((age-4)%47)*Math.PI*2/47; }
    static double rodAngle(double angle) {
        return Math.asin(PIN_RADIUS*Math.sin(angle)/ROD_LENGTH);
    }
    static double sliderX(double angle) {
        return FLYWHEEL_X+PIN_RADIUS*Math.cos(angle)-ROD_LENGTH*Math.cos(rodAngle(angle));
    }

    static {
        truck();
        machinery();
        NEEDLE.box(RED,-.014,-.018,-.013,.014,.136,.013);
        HANDLE.rail(STEEL,0,0,0,0,.22,.026,.023);
        HANDLE.rail(AMBER,-.08,.22,.026,.08,.22,.026,.035);
        for(int i=0;i<LINE.length;i++) {
            LINE[i]=hoseSegment(i/(double)LINE.length,(i+1.0)/LINE.length);
        }
    }

    private static void truck() {
        WHEELS.box(STEEL,-6.00,.39,-1.86,1.22,.69,-1.09);
        for(double x:new double[]{-5.08,-1.76,.18}) {
            WHEELS.rail(STEEL,x,.55,-2.48,x,.55,-.48,.14);
            for(int side:new int[]{-1,1}) {
                double z=side>0?-.51:-2.40;
                WHEELS.pipe(RUBBER,v(x,.535,z-.18),v(x,.535,z+.18),.52,16);
                double lip=z+side*.183;
                WHEELS.pipe(RIM,v(x,.535,lip),v(x,.535,lip+side*.022),.32,12);
                WHEELS.pipe(PAINT,v(x,.535,lip+side*.022),v(x,.535,lip+side*.044),.19,12);
                for(int i=0;i<6;i++) {
                    double a=i*Math.PI/3, xx=x+.23*Math.cos(a), yy=.535+.23*Math.sin(a);
                    WHEELS.pipe(STEEL,v(xx,yy,lip+side*.023),v(xx,yy,lip+side*.038),.027,6);
                }
            }
        }
        // Spring-mounted chassis, recessed footplates and a split armored windscreen.
        BODY.box(PAINT,-6.23,.81,-2.46,1.42,1.04,-.42);
        BODY.box(STEEL,-6.42,.54,-2.62,-6.19,.83,-.24);
        BODY.box(STRIPE,.99,.65,-2.55,1.45,.95,-.33);
        BODY.box(PAINT,-6.18,1.02,-2.44,-3.85,1.64,-.47);
        BODY.box(PAINT,-5.758,1.62,-2.42,-3.89,2.29,-.49);
        for(double z:new double[]{-2.35,-1.41}) {
            var bottom=v(-6.14,1.55,z);var upper=v(-5.78,2.26,z);
            BODY.face(GLASS,bottom,bottom.add(0,0,.81),upper.add(0,0,.81),upper);
        }
        BODY.box(PAINT,-5.92,2.26,-2.5,-3.8,2.39,-.40);
        BODY.box(GRILLE,-6.205,1.06,-2.04,-6.185,1.47,-.90);
        for(double z:new double[]{-2.37,-.83}) {
            BODY.box(WHITE,-6.215,1.16,z,-6.19,1.37,z+.33);
            BODY.box(AMBER,-6.219,1.08,z,-6.189,1.135,z+.33);
        }
        for(int s:new int[]{-1,1}) {
            double side=s>0?-.475:-2.438;
            BODY.box(GLASS,-5.52,1.70,side-.016,-4.18,2.18,side+.016);
            BODY.box(PAINT,-4.64,1.67,side-.03,-4.58,2.25,side+.03);
            BODY.box(LIVERY,-5.33,1.13,side-.027,-4.13,1.58,side+.028);
            BODY.box(STEEL,-4.14,1.60,side-.042,-3.97,1.65,side+.042);
            BODY.box(GRILLE,-4.62,.66,side-.12,-3.82,.78,side+.12);
            BODY.box(PAINT,-5.73,.97,side-.16,-4.43,1.08,side+.16);
            BODY.box(PAINT,-2.37,.98,side-.18,.79,1.10,side+.18);
        }
        // Two pressure vessels, each with dome collars, saddles, banding and a bolted inspection cap.
        for(double z:new double[]{-1.94,-1.0}) {
            BODY.pipe(TANK,v(-3.72,1.59,z),v(-.30,1.59,z),.49,16);
            for(double x:new double[]{-3.76,-.33})
                BODY.pipe(STEEL,v(x,1.59,z),v(x+.07,1.59,z),.46,16);
            for(double x:new double[]{-3.37,-1.96,-.68}) {
                BODY.pipe(PAINT,v(x,1.59,z),v(x+.078,1.59,z),.509,16);
                BODY.box(STEEL,x-.05,1.01,z-.38,x+.16,1.27,z+.38);
            }
            BODY.pipe(PAINT,v(-2.56,2.05,z),v(-2.56,2.14,z),.22,12);
            BODY.pipe(AMBER,v(-2.56,2.14,z),v(-2.56,2.165,z),.13,12);
        }
        BODY.box(PLATE,-3.09,1.395,-.526,-2.10,1.761,-.455);
        BODY.rail(STEEL,-3.71,2.10,-2.28,-.39,2.10,-2.28,.039);
        // Rear pump manifold, shutoff handwheel, ribbed hose reel, stabilizer jacks.
        BODY.box(GRILLE,-.18,1.02,-2.29,1.24,1.79,-1.24);
        BODY.rail(STEEL,.09,1.63,-1.17,1.19,1.63,-1.17,.10);
        BODY.pipe(RUBBER,v(.12,1.35,-.87),v(.79,1.35,-.87),.32,14);
        for(double x:new double[]{.08,.80}) BODY.pipe(AMBER,v(x,1.35,-.87),v(x+.04,1.35,-.87),.37,14);
        for(double x=.2;x<.78;x+=.09) BODY.pipe(HOSE,v(x,1.35,-.87),v(x+.035,1.35,-.87),.328,14);
        for(double z:new double[]{-2.55,-.28}) {
            WHEELS.rail(STEEL,.90,.64,-1.46,.90,.54,z,.076);
            WHEELS.rail(STEEL,.90,.54,z,.90,.09,z,.068);
            WHEELS.box(PAINT,.68,0,z-.18,1.12,.09,z+.18);
        }
        BODY.rail(STEEL,-3.84,.79,-2.20,-3.84,2.47,-2.20,.088);
        BODY.rail(PAINT,-3.84,2.47,-2.20,-3.74,2.60,-2.20,.084);
        MIRROR.rail(STEEL,-5.40,1.97,-.46,-5.52,2.11,-.16,.031);
        MIRROR.box(PAINT,-5.63,1.89,-.16,-5.54,2.14,.02);
        MIRROR.box(GLASS,-5.54,1.91,-.15,-5.52,2.12,.01);
        SCAR.box(SCRAPE,-5.88,1.09,-.445,-5.42,1.46,-.427);
    }

    static Vec3 linePoint(double t) {
        double z=-.57-11.26*t;
        double x=1.03+Math.sin(t*9)*.64-t*.92;
        double y=.095+Math.max(0,1-12*t)*.97;
        return v(x,y,z);
    }
    private static Mesh hoseSegment(double a,double b) {
        var mesh=new Mesh();
        mesh.pipe(HOSE,linePoint(a),linePoint(b),.099,8);
        if(Math.round(a*LINE.length)%5==0)
            mesh.pipe(STEEL,linePoint(a),linePoint(a+(b-a)*.16),.114,8);
        return mesh;
    }
    private PumpTruckModel() {}
}
