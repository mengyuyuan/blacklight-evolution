package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.BioBombBeat;
import com.codex.blacklight.entity.BioBombAnchor;
import com.codex.blacklight.entity.TendrilWebEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.combat.BioBombBeat.smooth;

/** Branches rooted on the first collision face. All drawing is relative to the web's origin. */
final class BioBombWallMesh {
    private static final Vec3 Y = new Vec3(0,1,0), X = new Vec3(1,0,0);
    private static final double TURN = 2.399963229728653;
    private final Footprint[] roots = new Footprint[BioBombAnchor.ID_COUNT];
    /** A runner records its path in the contact plane. Branches share a node with the parent.
     * Growth reveals a prefix of the path so a turn cannot slide across a crack during recoil. */
    record Runner(Vec3[] path, double at, double step, double girth) {
        double arrival(int index) { return at+step*index; }

        Vec3[] reveal(double front,Vec3 point,Vec3 normal,double lift) {
            double progress=Math.min(path.length-1,(front-at)/step);
            if (progress<.035) return null;
            int last=(int)Math.ceil(progress);
            Vec3[] line=new Vec3[last+1];
            for (int i=0;i<last;i++) {
                double height=lift*girth*.28*Math.pow(1-i/progress,.8);
                line[i]=point.add(path[i]).add(normal.scale(height));
            }
            line[last]=point.add(path[last-1].lerp(path[last],progress-last+1));
            return line;
        }
    }

    private static Runner trace(java.util.List<Runner> result,Vec3 normal,Vec3 start,Vec3 heading,
                                int count,double length,double phase,double at,double end,double girth,
                                java.util.function.Predicate<Vec3> supported) {
        Vec3[] points=new Vec3[count+1];
        points[0]=start;
        Vec3 side=normal.cross(heading);
        int used=0;
        for (int i=1;i<=count;i++) {
            double turn=.48*Math.sin(phase+i*.92)+.28*Math.cos(.61*phase+i*.73);
            double stride=length/count*(.94+.11*Math.sin(i*2.19+phase));
            Vec3 p=points[i-1].add(heading.scale(stride*Math.cos(turn))).add(side.scale(stride*Math.sin(turn)));
            if (!supported.test(p)) break;
            points[i]=p;
            used=i;
        }
        if (used==0) return null;
        Runner r=new Runner(used==count?points:java.util.Arrays.copyOf(points,used+1),
                at,(end-at)/count,girth);
        result.add(r);
        return r;
    }

    private static Runner split(java.util.List<Runner> result,Runner stem,int joint,Vec3 n,
                                double angle,int steps,double length,double phase,double girth,
                                java.util.function.Predicate<Vec3> supported) {
        if (stem==null || joint>=stem.path.length) return null;
        Vec3 p=stem.path[joint], dir=p.subtract(stem.path[joint-1]).normalize();
        Vec3 branch=dir.scale(Math.cos(angle)).add(n.cross(dir).scale(Math.sin(angle)));
        double at=stem.arrival(joint)+.065;
        return trace(result,n,p,branch,steps,length,phase,at,Math.min(1,at+.12+.054*steps),girth,supported);
    }

    static Runner[] plan(Vec3 n,int style,double power,java.util.function.Predicate<Vec3> supported) {
        boolean wall=n.y==0;
        double phase=style*TURN;
        Vec3 down=wall?new Vec3(0,-1,0):X;
        double tilt=wall ? 1.46*Math.sin(phase)+((style&3)==0?Math.PI:0) : phase;
        Vec3 axis=down.scale(Math.cos(tilt)).add(n.cross(down).scale(Math.sin(tilt)));
        double hand=(style&1)==0?1:-1;
        double s=Math.sqrt(power)*(wall?1:.69);
        var result=new java.util.ArrayList<Runner>(7);
        Runner stem=trace(result,n,Vec3.ZERO,axis,wall?9:6,(1.34+.18*Math.cos(phase))*s,
                phase,0,.65,.84,supported);
        // A short, crooked heel opposes the long runner. The rest split downstream.
        double heel=hand*(2.41+.46*Math.cos(phase*1.31));
        Vec3 back=axis.scale(Math.cos(heel)).add(n.cross(axis).scale(Math.sin(heel)));
        Runner spur=trace(result,n,Vec3.ZERO,back,wall?5:4,(.68+.13*Math.sin(phase))*s,
                phase+4,.09,.57,.57,supported);
        Runner branch=split(result,stem,2,n,hand*1.09,wall?5:3,.69*s,phase+2,.41,supported);
        split(result,stem,wall?5:4,n,-hand*.98,wall?4:3,.47*s,phase-3,.24,supported);
        if (wall) {
            split(result,branch,3,n,-hand*1.12,3,.29*s,phase+9,.12,supported);
            split(result,stem,7,n,hand*.86,3,.36*s,phase+6,.13,supported);
            if ((style&2)==0) split(result,spur,3,n,-hand*.84,3,.31*s,phase-2,.17,supported);
        }
        return result.toArray(Runner[]::new);
    }

    private static final class Footprint {
        final BioBombAnchor contact;
        final java.util.Map<net.minecraft.core.BlockPos,net.minecraft.world.level.block.state.BlockState> blocks
                =new java.util.HashMap<>();
        final Runner[] runners;
        final int refresh;
        int checked;

        Footprint(TendrilWebEntity web,BioBombAnchor a,int style,double power) {
            contact=a;
            checked=web.tickCount;
            refresh=checked+16+(a.id()%9);
            Vec3 n=a.normal(), bias=n.scale(.055);
            runners=plan(n,style,power,offset->{
                Vec3 p=a.point().add(offset), outside=p.add(bias), inside=p.subtract(bias);
                var level=web.level();
                var front=net.minecraft.core.BlockPos.containing(outside);
                var back=net.minecraft.core.BlockPos.containing(inside);
                if (!level.isLoaded(front) || !level.isLoaded(back)) return false;
                blocks.computeIfAbsent(front,level::getBlockState);
                blocks.computeIfAbsent(back,level::getBlockState);
                var hit=level.clip(new ClipContext(outside,inside,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,web));
                return hit.getType()==HitResult.Type.BLOCK && !hit.isInside() && hit.getDirection()==a.face()
                        && hit.getLocation().distanceToSqr(p)<1.e-6;
            });
        }

        boolean valid(TendrilWebEntity web,BioBombAnchor next) {
            if (next.face()!=contact.face() || !next.block().equals(contact.block())
                    || next.point().distanceToSqr(contact.point())>1.e-10 || web.tickCount>=refresh) return false;
            if (checked==web.tickCount) return true;
            checked=web.tickCount;
            for (var entry:blocks.entrySet())
                if (!web.level().isLoaded(entry.getKey())
                        || web.level().getBlockState(entry.getKey())!=entry.getValue()) return false;
            return true;
        }
    }

    private Footprint footprint(TendrilWebEntity web,BioBombAnchor a,int style,double power) {
        Footprint old=roots[a.id()];
        if (old!=null && old.valid(web,a)) return old;
        return roots[a.id()]=new Footprint(web,a,style,power);
    }

    // A smaller bundle peels away, thickens in the middle and rejoins the cable at both ends.
    static Vec3[] spindle(Vec3[] line,int base,Vec3 normal,double phase,double amplitude) {
        Vec3 axis=line[base+6].subtract(line[base]).normalize();
        Vec3 side=axis.cross(Math.abs(axis.y)>.93?X:Y).normalize();
        Vec3 cross=axis.cross(side);
        Vec3[] p=new Vec3[7];
        p[0]=line[base]; p[6]=line[base+6];
        for (int i=1;i<6;i++) {
            double turn=phase+i*.22;
            double r=amplitude*Math.sin(i*Math.PI/6);
            Vec3 v=line[base+i].add(side.scale(r*Math.cos(turn))).add(cross.scale(r*Math.sin(turn)));
            double depth=v.subtract(line[line.length-1]).dot(normal);
            p[i]=depth<0?v.subtract(normal.scale(depth)):v;
        }
        return p;
    }

    private static void fibre(BioBombSkin mesh,Vec3[] line,Vec3 normal,int style,
                              double phase,double radius,double heat,double age) {
        Vec3[] p=spindle(line,2+(style&3),normal,phase+age*.093,radius*(1.88+.67*Math.sin(phase+age*.19)));
        double girth=radius*(.29+.069*Math.cos(phase+age*.62));
        mesh.muscle(new Vec3[]{p[3],p[2],p[1],p[0]},girth,.005,phase,heat*.74,.37,false);
        mesh.muscle(new Vec3[]{p[3],p[4],p[5],p[6]},girth,.004,phase,heat*.74,.37,false);
    }

    // Keep the open arc on the near side of the face, including on ceilings and low slabs.
    static Vec3[] strand(Vec3 from, Vec3 end, Vec3 normal, double phase, double age,
                         double slack, int steps) {
        Vec3 delta=end.subtract(from);
        double size=Math.min(5.6,delta.length());
        Vec3 dir=delta.normalize(), side=dir.cross(Math.abs(dir.y)>.93?X:Y).normalize();
        double lash=1-smooth((age-3)/9);
        double bend=.044+.045*Math.sin(phase)+.16*lash;
        Vec3[] line=new Vec3[steps+1];
        line[0]=from;
        line[steps]=end;
        for (int j=1;j<steps;j++) {
            double t=(double)j/steps, k=size*Math.sin(Math.PI*t);
            double wave=phase+age*.53-t*7;
            double arc=bend+.034*Math.cos(phase+t*5+age*.22)+.061*lash*Math.sin(wave)
                    -slack*(.13+.047*Math.cos(phase));
            double drift=.062*Math.sin(phase+t*4)+(.014+.12*lash)*Math.cos(wave);
            Vec3 p=from.lerp(end,t).add(side.scale(k*drift)).add(0,k*arc,0);
            double clip=p.subtract(end).dot(normal);
            line[j]=clip<0?p.subtract(normal.scale(clip)):p;
        }
        return line;
    }

    static double release(double after, int id) {
        return smooth((after-10-(id%6)*2)/10);
    }

    // Free ends recoil into a hook, leaving a finer fibre to trail behind the main cord.
    private static void fray(BioBombSkin mesh, Vec3[] line, double part, double phase,
                             double width, double heat, double age) {
        double curl=smooth(part*9)*(1-part);
        double length=curl*(.87+.24*Math.cos(phase));
        if (length<.015) return;
        Vec3 root=line[0], axis=root.subtract(line[1]).normalize();
        Vec3 across=axis.cross(Math.abs(axis.y)>.93?X:Y).normalize();
        double spin=Math.cos(phase+age*.54);
        Vec3 bend=root.add(axis.scale(length*.46)).add(across.scale(.19*length*spin));
        Vec3 hang=bend.add(0,-length*.37,0).add(axis.scale(length*.17));
        Vec3 tip=hang.add(0,-length*.36,0).subtract(axis.scale(.22*length)).add(across.scale(.25*length*spin));
        mesh.muscle(new Vec3[]{line[1].lerp(root,.9),root,bend,hang,tip},width,.001,phase,heat,.18,false);
        mesh.barb(root,bend.subtract(across.scale(.12*length)),hang.add(axis.scale(.17*length))
                .subtract(across.scale(.16*length)),width*.47,-phase,heat+.18);
    }

    void render(BioBombSkin mesh, TendrilWebEntity web, Vec3 center, Vec3 hub, double age, int seed, boolean close) {
        int life=web.maxLife();
        boolean weapon=!web.bioBombMode();
        double extension=weapon?age*TendrilKnot.speed(web.webTier()):age;
        double power=weapon?TendrilKnot.scale(web.webTier()):1;
        double after=age-life;
        boolean broken=web.wallResidue();
        double slack=broken?smooth(after/9):0;
        if (broken) {
            // The knot snaps up, then sags as strands part at the hub and curl back to the wall.
            hub=Y.scale(1.12*smooth(after/5)-.62*smooth((after-5)/15));
            double core=.24*(1-smooth((after-7)/11));
            mesh.node(hub,core,core*1.37,age*.23,.78-.72*slack);
        }
        for (var a:web.surfaceAnchors()) {
            int style=a.id()+seed*7;
            double phase=style*TURN;
            Vec3 n=a.normal(), point=a.point().subtract(center);
            double reach=BioBombBeat.launch(extension,style);
            double part=broken ? (a.wall()?release(after,a.id()):smooth(after/5)) : 0;
            double fade=broken ? (a.wall()?1-smooth((after-20-(a.id()%4))/9):1-part) : 1;
            if (fade<.012 || reach<.01) continue;
            double hit=(style&3)*.38+3.15+.65*((style>>>2)&3);
            double grip=smooth((extension-hit+.1)/2.7)*fade;
            double pulse=1-smooth(Math.abs(extension-hit-1.2)/4);
            double tension=weapon?TendrilKnot.pressure(age,life):BioBombBeat.pressure(age,life);
            double heat=broken?.08+.91*(1-slack):.22+.64*pulse+.54*tension;
            double wave=broken?after/6:extension<hit?reach:1-((extension-hit)%14)/14;
            double width=power*(a.wall()?.156:.097)*(.93+.17*Math.cos(phase))*(1-.52*slack)*fade;
            Vec3 end=reach==1?point:hub.lerp(point,reach);
            Vec3 insertion=point;
            if (part<.995 && end.distanceToSqr(hub)>.025) {
                Vec3 start=hub.lerp(end,part).add(0,-.57*Math.sin(part*Math.PI),0);
                double depth=start.subtract(end).dot(n);
                if (depth<0) start=start.subtract(n.scale(depth));
                int steps=close?12:6;
                Vec3[] line=strand(start,end,n,phase,age,slack,steps);
                insertion=line[steps-1];
                double cut=width*(1-.93*part);
                mesh.muscle(line,cut,width*(.07+.47*grip),phase+age*.062,heat,wave,close);
                if (close && a.wall() && (style&1)==0 && grip>.14 && part<.66) {
                    // A thinner tendon fans from the shaft into its supporting lobe.
                    int fork=steps-4;
                    Vec3 rim=line[fork+2];
                    Vec3 across=n.cross(line[fork].subtract(point)).normalize();
                    Vec3 out=across.scale(width*(1.27+.61*Math.cos(phase+age*.37))*grip);
                    Vec3 join=point.add(n.scale(width*.28));
                    mesh.muscle(new Vec3[]{line[fork],line[fork+1].add(out.scale(.6)),rim.add(out),
                            line[fork+3].add(out.scale(.81)),join},cut*.31,cut*.13,-phase,heat*.78,wave,false);
                }
                if (a.wall() && part>0) fray(mesh,line,part,phase,cut,heat,age);
                if (close && a.wall() && (style&3)!=0 && part<.82 && reach>.6 && cut>.018)
                    fibre(mesh,line,n,style,phase,cut*smooth((reach-.6)/.4),heat,age);
            }
            if (grip<.02) continue;
            double breath=.05*Math.sin(phase+age*.61)+.026*Math.sin(phase*.7+age*.91);
            double size=power*(a.wall()?.154:.097)*grip*(1+.23*pulse+breath);
            if (!close) {
                mesh.node(point.add(n.scale(size*.21)),size*.79,size,phase,heat*.57);
                continue;
            }
            Runner[] runners=footprint(web,a,style,power).runners;
            if (runners.length==0) {
                mesh.node(point,size*.61,size*.76,phase,heat*.51);
                continue;
            }
            // Recession follows exactly the same supported route, capillaries disappearing first.
            double spread=smooth((extension-hit)/8.6);
            if (broken) spread*=a.wall()?1-smooth((after-12-(style&3))/15):fade;
            else if (weapon) spread*=1-smooth((age-life+3.5)/4.4);
            Vec3 first=runners[0].path[1];
            Vec3 bulb=point.add(n.scale(size*.53));
            Vec3 lip=point.add(first.scale(Math.min(.82,size*.64/first.length()))).add(n.scale(size*.26));
            // The lobe thickens against the wall and disappears into the last segment of the shaft.
            Vec3 neck=point.lerp(insertion,Math.min(.92,size*1.82/Math.max(.01,point.distanceTo(insertion))));
            mesh.muscle(new Vec3[]{lip,bulb,bulb.lerp(neck,.42).add(n.scale(size*.18)),neck},
                    size*.91,size*.18,phase,heat*.54,.31+breath,false);
            mesh.node(lip,size*.35,size*.39,phase,heat*.59);
            for (int j=0;j<runners.length;j++) {
                Runner r=runners[j];
                double widthAtBase=size*r.girth;
                if (widthAtBase<.004) continue;
                Vec3[] line=r.reveal(spread,point,n,size);
                if (line==null) continue;
                double grow=smooth((spread-r.at)/(.9*r.step));
                double waveOut=(age*.086+style*.293+j*.21);
                waveOut-=Math.floor(waveOut);
                double localHeat=heat*(j<2?.67:.91)*(.92+.08*Math.sin(age*.53+j));
                mesh.muscle(line,widthAtBase*grow,.001,phase+j*1.73+breath,
                        localHeat,waveOut,j<2 && a.wall() && line.length>=5);
            }
        }
    }
}
