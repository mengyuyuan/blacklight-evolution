package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.military.vehicle.VehicleDestruction.Chassis;
import com.codex.blacklight.military.vehicle.VehicleWreckImpulse;
import net.minecraft.world.phys.Vec3;

/** Velocities are in chassis axes, blocks/tick and radians/tick. The renderer
 * uses these impulses once, then integrates terrain responses for each piece. */
public final class VehicleBreakup {
    public enum Piece {
        HULL, TURRET, SKIRT, SKIRT_FRONT, SKIRT_REAR, TRACK_FRONT, TRACK_BACK, TRACK_MIDDLE, WHEEL,
        ARMOUR_FRONT, ARMOUR_MIDDLE, ARMOUR_REAR, RAMP, DOOR, BONNET, TARP,
        TAIL, HUB, BLADE_0, BLADE_1, BLADE_2, BLADE_3, POD, ROTOR, SENSOR
    }
    public enum Material {
        CHASSIS(.055,.78,.78), CAST(.13,.53,.83), SHOE(.18,.51,.87), PLATE(.26,.43,.90),
        RUBBER(.42,.72,.974), FABRIC(.04,.85,.68), LIGHT(.33,.37,.92);
        public final double bounce,grip,rolling;
        Material(double bounce,double grip,double rolling){this.bounce=bounce;this.grip=grip;this.rolling=rolling;}
    }
    /** A hinge follows the vehicle before the final rivets let go. */
    public record Hinge(Vec3 pin,Vec3 angle,int lead) {}
    public record Launch(int tick,Vec3 speed,Vec3 spin,Material material,Hinge hinge) {
        Launch hinge(Vec3 pin,double x,double y,double z,int frames){
            return new Launch(tick,speed,spin,material,new Hinge(pin,new Vec3(x,y,z),frames));
        }
        public boolean pinned(){return tick==Integer.MAX_VALUE;}
    }
    private final VehicleWreckImpulse hit;
    private final Chassis type;
    private final int s;
    private final double strength,bias;

    public VehicleBreakup(Chassis chassis,VehicleWreckImpulse hit){
        this.hit=hit;type=chassis;s=hit.side();
        strength=.83+.28*hit.severity();
        bias=hit.lengthHit();
    }
    public Chassis type(){return type;}
    public VehicleWreckImpulse hit(){return hit;}
    public int side(){return s;}
    public int burst(){return switch(type){case TANK -> 7;case APC -> 4;case TRUCK -> 2;default -> 0;};}
    public double tilt(){return Math.toRadians(hit.bank());}
    private Launch fling(int tick,Material kind,double vx,double vy,double vz,double ax,double ay,double az){
        return new Launch(tick,new Vec3(vx,vy,vz).scale(strength),new Vec3(ax,ay,az).scale(strength),kind,null);
    }

    public Launch launch(Piece id,Vec3 center){
        return switch(id){
            case HULL -> hull();
            // Abandon the turret ring on a delayed internal blast. A heavy, low restitution casting.
            case TURRET -> fling(burst(),Material.CAST,s*.298,.545,-.113+bias*.061,.045,.082*s,-.09*s);
            case SKIRT,SKIRT_REAR,SKIRT_FRONT -> {
                int row=id==Piece.SKIRT?0:id==Piece.SKIRT_FRONT?1:-1;
                int first=bias>.38?1:bias<-.38?-1:0;
                yield fling(2+2*Math.abs(row-first),Material.PLATE,s*(.236+.066*Math.abs(row)),.18-.05*row,
                        row*.132,.084*row,.077*s*row,.212*s)
                        .hinge(new Vec3(s*1.86,1.64,center.z),0,0,s*.78,2);
            }
            case TRACK_FRONT -> fling(4,Material.SHOE,s*.206,.201,.155,-.135,.054*s,-.083*s);
            case TRACK_MIDDLE -> fling(5,Material.SHOE,s*.26,.30,.043+.11*bias,.11,-.127*s,-.096*s);
            case TRACK_BACK -> fling(7,Material.SHOE,s*.185,.16,-.182,.091,.15*s,.12*s);
            case WHEEL -> type==Chassis.TRUCK?
                    fling(2,Material.RUBBER,s*.174,.207,.343,.46,-s*.046,.069*s):
                    fling(6,Material.CAST,s*.245,.213,-.16+.16*bias,-.178,s*.069,-.12*s);
            // Pressure travels along the passenger compartment. Retain the small turret.
            case ARMOUR_FRONT,ARMOUR_MIDDLE,ARMOUR_REAR -> {
                int n=id.ordinal()-Piece.ARMOUR_FRONT.ordinal();
                int order=bias<-.27?2-n:n;
                double z=.19-.165*n;
                yield fling(4+order*2,Material.PLATE,s*(.29+.056*order),.197+.084*n,z,
                        .12*n-.105,s*(.1-.084*n),-.25*s)
                        .hinge(new Vec3(s*1.48,1.05,center.z),0,0,-s*.82,4);
            }
            case RAMP -> fling(11,Material.CAST,-.152,.126,-.317,.115,-.125,.052*s)
                    .hinge(new Vec3(.6813,1.037,-3.488),0,-1.07,0,6);
            case DOOR -> type==Chassis.HELICOPTER?
                    fling(2,Material.PLATE,s*.297,.19,-.246,.109,s*.18,.16*s):
                    fling(5,Material.PLATE,s*.313,.21,-.142,-.09,-s*.231,.122*s)
                            .hinge(new Vec3(s*1.33,1.54,2.59),0,-s*.99,0,5);
            case BONNET -> fling(2,Material.PLATE,.101*s,.294,.265,.246,.061*s,-s*.223);
            case TARP -> new Launch(Integer.MAX_VALUE,Vec3.ZERO,Vec3.ZERO,Material.FABRIC,
                    new Hinge(new Vec3(-s*1.19,3.32,-1.3),new Vec3(-.09,.015,-s*.48),12));
            case TAIL -> fling(2,Material.CAST,-s*.226,.146,-.28,.108,-s*.136,.131*s);
            case HUB -> fling(1,Material.CAST,-s*.15,.284,.12,.107,.305,-s*.114);
            case BLADE_0,BLADE_1,BLADE_2,BLADE_3 -> {
                // v = omega x r. Preserve the tangential direction of each blade.
                var radial=center.multiply(1,0,1).normalize();
                double speed=.24+.218*hit.strength();
                var v=new Vec3(radial.z,0,-radial.x).scale(speed).add(radial.scale(.129));
                int i=id.ordinal()-Piece.BLADE_0.ordinal();
                yield fling(1,Material.LIGHT,v.x,.074+i*.048,v.z,radial.z*.146,.149,-radial.x*.146);
            }
            case POD -> fling(3,Material.CAST,s*.225,.186,.212,.261,-s*.136,-s*.152);
            case ROTOR -> fling(1,Material.LIGHT,s*.208,.236,-.166,.148,.446,.19*s);
            case SENSOR -> fling(1,Material.LIGHT,-s*.167,.294,.131,-.3,.242,-.233*s);
        };
    }
    private Launch hull(){
        Vec3 retained=hit.travel().multiply(.87,1,.87);
        // Incoming velocity is in yaw space. Counter-rotate the bank here so
        // the body tilt cannot turn vertical velocity into sideways thrust.
        if(hit.bank()!=0){
            double c=Math.cos(tilt()),sine=Math.sin(tilt());
            retained=new Vec3(retained.x*c+retained.y*sine,retained.y*c-retained.x*sine,retained.z);
        }
        var root=switch(type){
            case TANK -> fling(0,Material.CHASSIS,-s*.035,.026,-bias*.042,.009,-s*.013,.034*s);
            case APC -> fling(0,Material.CHASSIS,-s*.059,.086,-bias*.047,.023,.021*s,-s*.064);
            case TRUCK -> fling(0,Material.CHASSIS,-s*.027,.043,-.083,.064,.02*s,-s*.046);
            case HELICOPTER -> fling(0,Material.CHASSIS,0,.019,0,.091,-s*.037,-.088*s);
            case UAV -> fling(0,Material.LIGHT,-s*.092,.031,.062,.157,.195,-s*.175);
        };
        return new Launch(0,retained.add(root.speed),root.spin,root.material,null);
    }
}
