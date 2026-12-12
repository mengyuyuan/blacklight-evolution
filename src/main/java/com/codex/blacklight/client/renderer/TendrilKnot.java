package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.BioBombAnchor;
import com.codex.blacklight.entity.TendrilWebEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.combat.BioBombBeat.smooth;

/** The living hub follows the struck body. Fixed tethers remain in world space. */
final class TendrilKnot {
    private TendrilKnot() {}
    private static final ArrayList<Release> ENDS=new ArrayList<>();
    private record Release(WeakReference<Level> world, int id, long at, Vec3 center, int tier,
                           int light, List<BioBombAnchor> walls) {}

    static double scale(int tier) {
        return switch(tier) { case 0->.56; case 1->.76; default->1; };
    }

    static double speed(int tier) {
        return switch(tier) { case 0->1.74; case 1->1.32; default->1; };
    }

    static double pressure(double age,int life) {
        return smooth((age-.5)/3)*(1-.59*smooth((age-4)/5))+.59*smooth((age-life*.60)/(life*.32));
    }

    static Vec3[] coil(double phase,int hand,double width,double height,double grip,int steps) {
        Vec3[] p=new Vec3[steps+1];
        for (int j=0;j<=steps;j++) {
            double t=grip*j/steps;
            double angle=phase+hand*t*(4.66+.83*Math.sin(phase))+.17*Math.sin(phase+t*9);
            double r=width*(.23+.84*Math.sin(t*2.89))*(1+.09*Math.cos(t*9+phase));
            p[j]=new Vec3(Math.cos(angle)*r,height*(t*1.69-.61)+.09*Math.sin(angle*2),Math.sin(angle)*r);
        }
        return p;
    }

    static void draw(BioBombSkin skin,TendrilWebEntity web,double age,boolean close,int seed) {
        int tier=web.webTier(),life=web.maxLife();
        double lock=pressure(age,life);
        double coil=smooth(age*speed(tier)/5);
        double snap=smooth((age-life+4)/4);
        double s=scale(tier)*(.7+.3*coil)*(1-.22*snap);
        double heat=.23+.56*lock+.34*snap;
        double phase=seed*2.39996+age*(.092+.035*tier);
        skin.node(Vec3.ZERO,s*.32,s*.41,phase,heat);
        if (coil<.01) return;
        int bands=close?3+tier:2;
        for(int i=0;i<bands;i++) {
            int hand=(i&1)==0?1:-1;
            double a=2.39996*i+phase*hand;
            Vec3[] p=coil(a,hand,s*(1.13-.35*lock),s*(1.1+.15*(i%3)),coil,close?13:7);
            skin.muscle(p,s*(.126+.029*Math.cos(a)),.002,a,heat,1-((age+i)%8)/8,close);
            if (close && i<3) {
                Vec3[] fine=new Vec3[8];
                for(int j=0;j<8;j++){
                    double t=j/7.0, hang=Math.sin(t*Math.PI);
                    fine[j]=p[3+j].lerp(p[3].lerp(p[10],t),.64*hang)
                            .add(0,-s*.27*hang*(1-lock),0);
                }
                skin.muscle(fine,.041*s,.012*s,a*.7,heat,.52,false);
            }
            if (close && (i&1)==0) {
                Vec3 base=p[7], ridge=p[9].scale(1.29);
                Vec3 point=ridge.add(p[10].subtract(p[8]).scale(.65)).add(0,s*.21,0);
                skin.barb(base,ridge,point,.086*s,a,heat);
            }
        }
    }

    // Keep only the final visible attachment points. No gameplay entity survives settlement.
    static void remember(TendrilWebEntity web,Vec3 center,long at,int light) {
        var walls=web.surfaceAnchors().stream().filter(BioBombAnchor::wall).toList();
        ENDS.removeIf(e->e.world.get()!=web.level() || e.id==web.getId());
        if (walls.isEmpty()) return;
        if (ENDS.size()>=16) ENDS.remove(0);
        ENDS.add(new Release(new WeakReference<>(web.level()),web.getId(),at,center,web.webTier(),light,walls));
    }

    static boolean pending(Level level,double now) {
        ENDS.removeIf(e->e.world.get()!=level || now-e.at>duration(e.tier) || now-e.at< -5);
        return !ENDS.isEmpty();
    }

    static int duration(int tier) { return 6+4*tier; }

    static void finish(PoseStack stack, MultiBufferSource buffers,Vec3 camera,double now) {
        for (var e:ENDS) {
            double age=now-e.at;
            Level level=e.world.get();
            if (level==null || age<0 || age>=duration(e.tier) || e.center.distanceToSqr(camera)>48*48) continue;
            var skin=new BioBombSkin(stack,buffers.getBuffer(BioBombWeb.type()),e.light);
            for (var a:e.walls) {
                var b=a.block();
                if (!level.isLoaded(b) || level.getBlockState(b).getCollisionShape(level,b).isEmpty()) continue;
                double t=smooth((age+(a.id()&3)*.2)/duration(e.tier));
                Vec3 tip=a.point().subtract(camera),n=a.normal();
                Vec3 start=e.center.subtract(camera).lerp(tip,t).add(0,-.71*Math.sin(t*Math.PI),0);
                Vec3[] strand=BioBombWallMesh.strand(start,tip,n,a.id()*2.39996,age+15,t,8);
                double width=scale(e.tier)*.107*(1-t);
                skin.muscle(strand,width*(1-.86*t),width*.67,age*.24,.42*(1-t),t,false);
                if (t>.02) {
                    Vec3 free=start.add(n.scale(.25*(1-t)));
                    skin.barb(strand[1],free,free.add(0,-.55*Math.sin(t*Math.PI),0),width*.85,age,.38);
                }
                skin.node(tip.add(n.scale(width*.23)),width*.89,width*.82,age,.31);
            }
        }
    }
}
