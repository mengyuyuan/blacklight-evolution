package com.codex.blacklight.client.model;

import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/**
 * Sculpted edges of the block armour, in the existing skeleton's joint space.
 * Positions in the pattern are thousandths of a block. The limb joints point
 * down and face +Z, opposite to the head and torso. Mirror a single cut per pair.
 */
final class Carapace {
    static final int SEAM=0xff14171b, BONE=0xff96a2ae;
    private static final int TAR=0xff191c21, ONYX=0xff353b42, PLATE=0xff515961,
            RIDGE=0xff6b7884, STEEL=0xff87959f, DARK=0xff282e35;
    record Face(Vector3f[] points,Vector3f normal,int color,int[] shades,boolean fine,boolean shoulder,int side) {}

    // Short inhalation and longer release. Offset each player so several
    // nearby armoured bodies do not lift their shoulders at the same instant.
    static float breath(long tick,float partial,int entityId){
        float t=(Math.floorMod(tick+entityId*17L,56)+partial)/56F;
        float s=t<.375F?t/.375F:(1-t)/.625F;
        s=Math.max(0,Math.min(1,s));
        return s*s*(3-2*s);
    }

    // The underlying volumes still own UVs, growth tracks and body coverage.
    static void shape(String name,Vector3f[] points){
        for(var p:points){
            if(name.equals("Head core")){
                // The jaw retains the same width as the crown.
                p.x*=1.045F;
                p.z*=1.018F;
            }else if(name.startsWith("Upper face plane")||name.startsWith("Lower face lamella")){
                // Keep the old growth anchors behind the uninterrupted facial shell.
                p.z+=.032F;
            }else if(name.equals("Crown central plate")){
                p.x*=1.4F;
                p.z*=1.07F;
            }else if(name.startsWith("Pectoral upper mass")){
                if(p.y<.27F){p.x*=.87F;p.y-=.015F;}
                if(Math.abs(p.x)>.20F)p.z+=.018F;
            }else if(name.startsWith("Back shoulder plate")){
                if(p.y<.25F)p.x*=.76F;
            }else if(name.startsWith("Deltoid upper shell")){
                int side=name.endsWith("right")?1:-1;
                if(p.x*side>0){p.x+=side*.037F;p.y-=.032F;}
            }else if(name.startsWith("Shin long keel")||name.startsWith("Calf carapace")){
                if(p.y>.15F)p.x*=.84F;
            }else if(name.startsWith("Foot shell")){
                // Do not leave a coplanar sole on top of the leg core.
                if(p.y>.32F)p.y+=.005F;
                if(p.z>0){p.z+=.027F;p.x*=.93F;}
            }
        }
    }

    private final List<Face> faces=new ArrayList<>();
    private int side;
    private boolean fine,shoulder,limb;
    private static final Vector3f FRONT=new Vector3f(0,0,-1),BACK=new Vector3f(0,0,1);
    private Vector3f v(int x,int y,int z){return new Vector3f(side*x*.001F,y*.001F,z*.001F);}
    private Vector3f outer(){return new Vector3f(side,0,0);}

    static Face[] bake(String joint){
        var mesh=new Carapace();
        mesh.limb=joint.endsWith("_R")||joint.endsWith("_L");
        for(int s:new int[]{1,-1}){
            mesh.side=s;
            mesh.fine=false;
            mesh.shoulder=false;
            switch(joint){
                case "Head" -> mesh.skull();
                case "Chest" -> mesh.mantle();
                case "Torso" -> mesh.waist();
                default -> {
                    if(joint.endsWith(s==1?"_R":"_L")){
                        if(joint.startsWith("Arm_"))mesh.shoulder();
                        if(joint.startsWith("Hand_"))mesh.gauntlet();
                        if(joint.startsWith("Thigh_"))mesh.thigh();
                        if(joint.startsWith("Leg_"))mesh.shin();
                    }
                }
            }
        }
        return mesh.faces.toArray(Face[]::new);
    }

    private void face(Vector3f direction,int color,Vector3f a,Vector3f b,Vector3f c,Vector3f d){
        Vector3f normal=new Vector3f(c).sub(a).cross(new Vector3f(d).sub(b)).normalize();
        if(!normal.isFinite())throw new IllegalArgumentException("Degenerate armour facet");
        Vector3f[] points;
        if(normal.dot(direction)<0){
            normal.negate();
            points=new Vector3f[]{a,d,c,b};
        }else points=new Vector3f[]{a,b,c,d};
        // Bake a softer dark root and a pale, worn edge. Both sides use
        // absolute offsets so mirroring the joint does not flip the shading.
        var shades=new int[4];
        for(int i=0;i<4;i++){
            var p=points[i];
            float ridge=limb?Math.abs(p.z)*2.3F+Math.abs(p.x)*.54F:p.y*1.18F+Math.abs(p.z)*.71F;
            float shade=.74F+.54F*Math.max(0,Math.min(1,ridge));
            int red=Math.round((color>>16&255)*shade);
            int green=Math.round((color>>8&255)*shade);
            int blue=Math.round((color&255)*shade);
            shades[i]=0xff000000|(red<<16)|(green<<8)|blue;
        }
        faces.add(new Face(points,normal,color,shades,fine,shoulder,side));
    }
    /** A sloping block face with four cut edges. The skirt embeds into the underlying shell. */
    private void plate(Vector3f direction,int color,int depth,Vector3f a,Vector3f b,Vector3f c,Vector3f d){
        var center=new Vector3f(a).add(b).add(c).add(d).mul(.25F);
        var corners=new Vector3f[]{a,b,c,d};
        var top=new Vector3f[4];
        for(int i=0;i<4;i++){
            top[i]=new Vector3f(corners[i]).lerp(center,.18F);
            corners[i]=new Vector3f(corners[i]).fma(-depth*.001F,direction);
        }
        face(direction,color,top[0],top[1],top[2],top[3]);
        // Close the underside. The forearm blades overhang the hand on a bent elbow.
        face(new Vector3f(direction).negate(),DARK,corners[0],corners[1],corners[2],corners[3]);
        for(int i=0;i<4;i++){
            int j=(i+1)&3;
            var outward=new Vector3f(corners[i]).add(corners[j]).mul(.5F)
                    .fma(depth*.001F,direction).sub(center).normalize();
            int bevel=switch(i){case 0->color==ONYX?RIDGE:STEEL;case 1->PLATE;case 2->TAR;default->DARK;};
            face(outward,bevel,corners[i],corners[j],top[j],top[i]);
        }
    }

    /** Closed block-tapered spine. The rear section stays parallel to the
     * root so the joint can rotate without opening up a seam at the tip. */
    private void spur(int x,int y,int z,int w,int h,int tx,int ty,int tz,int tw,int th,int color){
        var a=v(x-w,y-h,z);var b=v(x+w,y-h,z);var c=v(x+w,y+h,z);var d=v(x-w,y+h,z);
        var e=v(tx-tw,ty-th,tz);var f=v(tx+tw,ty-th,tz);var g=v(tx+tw,ty+th,tz);var k=v(tx-tw,ty+th,tz);
        boolean front=tz<z;
        face(front?BACK:FRONT,DARK,a,b,c,d);
        face(front?FRONT:BACK,color,e,f,g,k);
        face(new Vector3f(0,-1,0),front?RIDGE:color,a,b,f,e);
        face(new Vector3f(0,1,0),front?DARK:ONYX,d,c,g,k);
        face(outer(),color,b,c,g,f);
        face(new Vector3f(-side,0,0),PLATE,a,d,k,e);
    }

    private void skull(){
        // The front has no openings. Long planes meet along the centre from
        // crown to jaw, and stay joined as each half closes from the sides.
        var top=v(0,520,-322);var chin=v(0,17,-347);
        var ridge=v(69,519,-306);var keel=v(24,19,-322);
        var temple=v(198,516,-272);var jaw=v(191,22,-277);
        var edge=v(238,511,-248);var corner=v(236,23,-248);
        face(FRONT,RIDGE,top,ridge,keel,chin);
        face(FRONT,ONYX,ridge,temple,jaw,keel);
        face(FRONT,PLATE,temple,edge,corner,jaw);
        face(new Vector3f(0,1,0),STEEL,top,ridge,v(69,532,-218),v(0,533,-233));
        face(new Vector3f(0,1,0),RIDGE,ridge,edge,v(238,532,-220),v(69,532,-218));
        face(new Vector3f(0,-1,0),TAR,chin,keel,v(17,26,-191),v(0,26,-191));
        face(new Vector3f(0,-1,0),DARK,keel,corner,v(236,26,-191),v(17,26,-191));
        plate(new Vector3f(0,1,0),RIDGE,46,v(0,533,229),v(237,531,225),v(238,532,-220),v(0,533,-233));
        plate(outer(),PLATE,66,v(251,505,-250),v(247,508,235),v(249,218,239),v(251,75,-247));
        plate(BACK,PLATE,46,v(10,507,260),v(239,507,246),v(223,72,246),v(13,38,262));
        plate(outer(),ONYX,50,v(252,244,-248),v(247,156,244),v(246,27,217),v(252,25,-229));
        // Short mandibles grow from the outside of the lower jaw. The centre
        // stays solid and the silhouette keeps the corners of the block head.
        plate(FRONT,PLATE,71,v(162,193,-286),v(243,223,-261),v(235,20,-291),v(126,-7,-334));
        face(BACK,SEAM,v(0,493,264),v(25,475,262),v(17,82,264),v(0,51,266));
        fine=true;
        face(FRONT,STEEL,v(0,517,-324),v(12,517,-322),v(4,246,-338),v(0,207,-340));
        face(FRONT,RIDGE,v(170,180,-294),v(190,177,-287),v(169,40,-318),v(149,8,-332));
        face(FRONT,PLATE,v(85,514,-306),v(132,519,-301),v(56,70,-323),v(43,26,-325));
        face(outer(),RIDGE,v(255,372,-224),v(254,490,165),v(253,440,203),v(254,350,-157));
        face(outer(),DARK,v(256,302,-229),v(253,383,133),v(253,357,80),v(254,258,-210));
        face(outer(),RIDGE,v(254,194,-226),v(253,218,82),v(252,172,47),v(255,96,-216));
        face(BACK,RIDGE,v(9,460,265),v(40,501,259),v(21,146,265),v(9,111,267));
    }

    private void mantle(){
        // Layered breastbone, with the seam narrowing toward the waist.
        plate(FRONT,PLATE,72,v(3,365,-232),v(301,429,-191),v(278,262,-235),v(32,158,-253));
        plate(FRONT,ONYX,53,v(31,207,-244),v(269,293,-225),v(208,147,-204),v(11,78,-207));
        plate(FRONT,RIDGE,62,v(0,396,-275),v(93,356,-246),v(36,184,-252),v(0,103,-294));
        plate(BACK,PLATE,73,v(22,409,213),v(294,429,181),v(227,218,217),v(28,110,232));
        plate(BACK,ONYX,60,v(25,236,221),v(215,278,216),v(147,79,188),v(37,19,193));
        // Stagger the roots on the shoulder blades so the neck stays low
        // between the two sides of a raised, segmented mantle.
        spur(87,378,132,91,98,71,568,347,32,21,PLATE);
        spur(159,334,163,104,72,206,495,374,33,14,ONYX);
        spur(37,336,186,41,54,26,455,377,20,11,RIDGE);
        face(BACK,SEAM,v(0,445,206),v(48,415,220),v(31,49,207),v(0,-4,187));
        fine=true;
        face(FRONT,BONE,v(27,280,-260),v(119,336,-234),v(104,312,-238),v(18,245,-262));
        face(FRONT,SEAM,v(96,321,-239),v(228,338,-218),v(167,318,-230),v(92,310,-240));
        face(FRONT,STEEL,v(42,359,-239),v(264,410,-204),v(219,372,-216),v(80,337,-242));
        face(FRONT,RIDGE,v(40,201,-255),v(239,278,-240),v(207,247,-241),v(32,182,-254));
        face(FRONT,RIDGE,v(71,163,-244),v(224,222,-223),v(181,184,-229),v(51,130,-241));
        for(int i=0;i<3;i++){
            int y=416-i*123;
            face(BACK,i==0?BONE:RIDGE,v(32,y-109,231),v(227-i*35,y-20,207),v(189-i*35,y-66,214),v(35,y-132,231));
            plate(BACK,i==0?STEEL:RIDGE,49,v(0,y+17,259),v(61,y+41,242),v(32,y-61,241),v(0,y-94,265));
        }
    }

    private void waist(){
        plate(FRONT,ONYX,45,v(94,162,-137),v(236,192,-107),v(255,62,-102),v(135,-54,-141));
        face(FRONT,SEAM,v(88,189,-156),v(141,279,-147),v(141,226,-150),v(77,143,-161));
        for(int i=0;i<3;i++){
            int y=344-i*88, width=151-i*13;
            plate(FRONT,i==1?ONYX:PLATE,52,v(6,y-17,-183),v(width,y+12,-162),
                    v(width-18,y-45,-155),v(1,y-112,-189));
            face(FRONT,i==0?STEEL:RIDGE,v(12,y-45,-189),v(width-7,y+4,-169),
                    v(width-19,y-22,-171),v(18,y-79,-193));
            plate(BACK,RIDGE,46,v(0,y,193),v(54,y+27,184),v(25,y-51,174),v(0,y-85,204));
        }
        fine=true;
        face(outer(),SEAM,v(172,131,-61),v(167,220,90),v(174,287,83),v(174,230,-71));
        face(BACK,SEAM,v(53,298,163),v(103,367,143),v(72,172,156),v(30,66,172));
    }
    private void shoulder(){
        shoulder=true;
        // The overhanging shoulder remains above the weapon socket on a morphed arm.
        plate(BACK,PLATE,76,v(-145,-182,152),v(152,-179,143),v(188,-28,128),v(-29,91,169));
        plate(outer(),PLATE,86,v(181,-143,153),v(163,-228,-157),v(207,-77,-159),v(152,106,76));
        plate(new Vector3f(0,-1,0),RIDGE,80,v(-156,-210,92),v(88,-203,147),v(177,-243,-186),v(-61,-213,-136));
        plate(FRONT,ONYX,68,v(-137,-180,-148),v(140,-201,-144),v(172,-47,-157),v(-48,114,-143));
        // Split the heavy shoulder into three staggered, rearward-facing scutes.
        spur(2,-149,116,119,57,52,-325,-313,27,18,PLATE);
        spur(102,-91,132,73,93,222,-295,-334,22,12,ONYX);
        spur(121,1,84,60,72,251,-146,-238,17,14,PLATE);
        face(outer(),SEAM,v(183,-68,96),v(186,-150,-99),v(193,-114,-112),v(183,-37,84));
        fine=true;
        face(BACK,STEEL,v(-62,-158,162),v(127,-149,149),v(114,-135,153),v(-33,-122,164));
        face(BACK,SEAM,v(7,43,164),v(151,-29,144),v(90,24,151),v(21,62,162));
        shoulder=false;
        plate(outer(),ONYX,58,v(105,42,116),v(139,61,-125),v(97,216,-66),v(74,239,70));
    }
    private void gauntlet(){
        plate(BACK,PLATE,73,v(-134,-13,146),v(93,-48,179),v(62,188,172),v(-45,279,152));
        plate(outer(),RIDGE,69,v(136,-72,89),v(211,-173,-128),v(139,147,-89),v(71,275,32));
        spur(89,144,83,57,83,192,-60,-196,26,12,ONYX);
        face(BACK,SEAM,v(-78,23,167),v(56,1,181),v(31,83,183),v(-43,207,175));
        face(BACK,BONE,v(6,22,183),v(40,8,186),v(15,64,185),v(-32,135,181));
        fine=true;
        face(outer(),STEEL,v(147,-79,75),v(211,-163,-125),v(169,-20,-92),v(124,111,35));
        plate(BACK,ONYX,48,v(-118,280,161),v(45,251,180),v(62,366,163),v(-86,401,163));
        // Three blocky claws curl past the knuckles. Morphing into a weapon
        // removes this entire hand joint and its claws before the weapon fills it.
        for(int i=0;i<3;i++){
            int x=-135+i*67, tip=i==1?523:491;
            plate(BACK,i==1?RIDGE:PLATE,83,v(x,337,178),v(x+62,333,169),v(x+57,441,146),v(x+6,453,159));
            spur(x+31,411,142,28,48,x+34,tip,-53,11,13,i==1?BONE:STEEL);
        }
    }
    private void thigh(){
        plate(outer(),PLATE,55,v(151,31,109),v(129,-38,-113),v(155,128,-128),v(106,279,79));
        fine=true;
        face(BACK,SEAM,v(-83,76,175),v(67,109,177),v(73,126,173),v(-34,104,176));
        face(outer(),RIDGE,v(159,52,88),v(147,13,-91),v(147,50,-63),v(152,111,71));
    }
    private void shin(){
        plate(BACK,PLATE,86,v(-114,-88,184),v(118,-123,185),v(81,6,179),v(-9,88,200));
        plate(BACK,RIDGE,75,v(-80,47,173),v(76,7,182),v(26,215,168),v(-15,289,159));
        plate(outer(),ONYX,49,v(125,-55,112),v(137,4,-165),v(112,175,-98),v(83,246,49));
        // Short load-bearing toes clear the sole, even with the ankle flexed.
        for(int i=-1;i<=1;i++){
            int x=i*62-5;
            spur(x,316,119,30,34,x+i*12,349,i==0?252:228,16,10,i==0?STEEL:RIDGE);
        }
        face(BACK,SEAM,v(-81,-53,190),v(92,-89,190),v(59,-53,191),v(-12,-31,199));
        fine=true;
        face(BACK,STEEL,v(-42,100,173),v(-18,99,178),v(-9,227,168),v(-19,241,165));
        face(BACK,PLATE,v(-78,302,197),v(64,299,196),v(92,344,196),v(-97,344,197));
    }
}
