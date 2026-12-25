package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.BioBombBeat;
import com.codex.blacklight.entity.BioBombAnchor;
import com.codex.blacklight.entity.TendrilWebEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.combat.BioBombBeat.smooth;

/** Joint view of the simulation's moving bindings and its fixed ground and wall anchors. */
final class BioBombWeb {
    private BioBombWeb() {}
    private static final Vec3 Y = new Vec3(0,1,0), X = new Vec3(1,0,0);
    private static final class Material {
        static final RenderType SKIN=RenderType.entityCutoutNoCull(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("blacklight","textures/entity/sinew_field.png"));
    }
    static RenderType type() { return Material.SKIN; }
    private static final WeakHashMap<TendrilWebEntity, Links> POSES = new WeakHashMap<>();
    private static final ArrayList<Echo> ECHOES = new ArrayList<>();
    private record Echo(WeakReference<Level> level, Vec3 center, long at, int seed, int light) {}

    static final class Links {
        String frame;
        List<Vec3> offsets = List.of();
        long start = Long.MIN_VALUE;
        int[] ids = new int[0];
        int squeeze = -1;
        boolean scheduled;
        long releaseSample = Long.MIN_VALUE;
        final BioBombWallMesh walls = new BioBombWallMesh();

        void read(String encoded, List<Vec3> points) {
            frame=encoded;
            offsets=points;
            ids=new int[0];
            start=Long.MIN_VALUE;
            squeeze=-1;
            int pin=encoded.indexOf(";~");
            if(pin>=0) {
                int end=encoded.indexOf(';',pin+2);
                if(end>pin+2)try {squeeze=Integer.parseInt(encoded,pin+2,end,10);}
                catch(NumberFormatException ignored) { /* optional marker */ }
            }
            int marker=encoded.lastIndexOf(";@");
            if(marker<0) return;
            String[] values=encoded.substring(marker+2).split(":");
            try {
                long birth=Long.parseLong(values[0]);
                int[] next=new int[Math.min(18,Math.min(points.size(),values.length-1))];
                for(int i=0;i<next.length;i++) next[i]=Integer.parseInt(values[i+1]);
                ids=next;
                start=birth;
            } catch (NumberFormatException ignored) {
                // Older or incomplete snapshots still contain usable positions.
            }
        }

        double age(long now,int local,int life,float partial) {
            long sync=now-start;
            return (start!=Long.MIN_VALUE && sync>=0 && sync<=life+BioBombAnchor.RESIDUE_TICKS+4 ? sync : local)+partial;
        }
    }

    static void render(TendrilWebEntity web, float partial, PoseStack stack, MultiBufferSource buffers,
                       int light, Vec3 camera) {
        Links links=POSES.computeIfAbsent(web,key->new Links());
        String encoded=web.strandFrame();
        if(!encoded.equals(links.frame)) links.read(encoded,web.strandOffsets());
        int life=web.maxLife();
        long now=web.level().getGameTime();
        double age=links.age(now,web.tickCount,life,partial);
        Vec3 center=web.getPosition(partial);
        int seed=web.getId();
        double distance=center.distanceTo(camera);
        boolean close=distance<25;
        boolean bomb=web.bioBombMode();
        int tier=web.webTier();
        double speed=bomb?1:TendrilKnot.speed(tier);
        if(!bomb && age>=life-3 && age<=life && links.releaseSample!=now) {
            links.releaseSample=now;
            TendrilKnot.remember(web,center,now-(long)age+life,light);
        }
        if(bomb && !links.scheduled && age>=life-5 && age<=life && !web.wallResidue()) {
            if(ECHOES.size()>=24) ECHOES.remove(0);
            ECHOES.add(new Echo(new WeakReference<>(web.level()), center, now-(long)age+life, seed, light));
            links.scheduled=true;
        }
        Vec3 hub=bomb?Y.scale(BioBombBeat.lift(age,life)):Vec3.ZERO;
        double snap=BioBombBeat.recoil(age,life);
        double tension=bomb?BioBombBeat.pressure(age,life):TendrilKnot.pressure(age,life);
        double pinch=bomb ? BioBombBeat.squeeze(age,links.squeeze) : 0;
        double flash=BioBombBeat.flash(age);
        Vec3 shift=center.subtract(camera);
        stack.translate(shift.x,shift.y,shift.z);
        BioBombSkin mesh=new BioBombSkin(stack,buffers.getBuffer(type()),light).viewedFrom(camera.subtract(center));
        int moving=links.offsets.size()-web.surfaceAnchors().size();
        links.walls.render(mesh,web,center,hub,age,seed,close);
        if(web.wallResidue()) return;
        for(int i=0;i<moving;i++) {
            boolean bound=i<links.ids.length;
            int id=bound ? links.ids[i] : i-links.ids.length;
            if(!bound && !close && (id&1)==1) continue;
            Vec3 dest=links.offsets.get(i);
            if(bound) {
                var mob=web.level().getEntity(id);
                if(mob==null || !mob.isAlive() || mob.isInvisible()) continue;
                double height=mob.getBbHeight()*(mob instanceof LivingEntity?.55:.5);
                Vec3 live=mob.getPosition(partial).add(0,height,0).subtract(center);
                if(live.lengthSqr() <= (web.webRadius()+2)*(web.webRadius()+2)) dest=live;
            }
            int style=id+seed*7;
            double reach=BioBombBeat.launch(age*speed,style);
            if(!bound) reach*=1-smooth((age-life+10+(id&3)*1.35)/10);
            Vec3 end=hub.lerp(dest,reach);
            double length=end.distanceTo(hub);
            if(length<.16) continue;
            double thick=(bound?.122:.081+.029*(id%4)) * (.64+.36*smooth(length/2.2));
            if(!bound) thick*=1-.65*smooth((age-17-(id%4)*3)/18);
            double load=.26+tension*.38+flash*.58+.43*pinch;
            if(bound) thick*=1+.24*pinch;
            cable(mesh,hub,end,style,age,thick*(bomb?1:TendrilKnot.scale(tier)),load,close,bound);
        }
        if(!bomb) {
            TendrilKnot.draw(mesh,web,age,close,seed);
            return;
        }
        knot(mesh,hub,age,tension,snap,flash,seed,close,pinch);
        if(age<10) burst(mesh,hub,age,seed,close);
    }

    static Vec3[] curve(Vec3 from,Vec3 end,int id,double age,int steps,boolean live) {
        Vec3 delta=end.subtract(from);
        double len=delta.length();
        Vec3 dir=delta.normalize();
        Vec3 side=dir.cross(Math.abs(dir.y)>.92?X:Y).normalize();
        double phase=id*2.399963;
        double whip=(1-smooth((age-4)/11))*.76+.11;
        double arc=(live?.14+.12*Math.cos(phase):.25+.16*Math.cos(phase*2))*Math.min(len,6.2);
        double amplitude=Math.min(len*.13, .80);
        Vec3[] p=new Vec3[steps+1];
        for(int j=0;j<=steps;j++){
            double t=(double)j/steps, envelope=Math.sin(Math.PI*t);
            double ripple=phase+age*.49-7.2*t;
            double x=envelope*amplitude*(.75*Math.cos(phase)+whip*Math.sin(ripple));
            double y=envelope*(arc*(.66+.34*whip) + amplitude*whip*.64*Math.cos(ripple*1.23));
            p[j]=from.lerp(end,t).add(side.scale(x)).add(0,y,0);
        }
        p[0]=from;
        p[steps]=end;
        return p;
    }

    private static void cable(BioBombSkin mesh, Vec3 hub,Vec3 end,int id,double age,double width,
                              double heat,boolean close,boolean live) {
        double length=end.distanceTo(hub);
        int steps=close? (length>4?14:9):6;
        Vec3[] p=curve(hub,end,id,age,steps,live);
        double phase=id*2.399963+age*.095;
        double wave=age<6?age/6:1-((age-6+(id&3)*.7)%11)/11;
        mesh.muscle(p,width,width*(live?.31:.20),phase,heat,wave,close);
        if(!close || length<.55)return;
        Vec3 dir=end.subtract(hub).normalize();
        Vec3 axis=dir.cross(Math.abs(dir.y)>.92?X:Y).normalize(),up=axis.cross(dir);
        if(live || (id&1)==0) {
            Vec3[] fiber=new Vec3[p.length];
            for (int j=0;j<=steps;j++){
                double t=(double)j/steps, a=phase*1.21+t*9.8;
                double r=width*Math.sin(t*Math.PI)*(1.35+1.16*Math.sin(t*7+phase))*(1-t*.51);
                fiber[j]=p[j].add(axis.scale(Math.sin(a)*r)).add(up.scale(Math.cos(a)*r));
            }
            mesh.muscle(fiber,width*.29,.002,-phase,heat+.21,wave,false);
        }
        if(length>1.9) {
            int j=steps*2/3;
            Vec3 barb=axis.scale(Math.cos(phase)*.33).add(up.scale(.32+Math.sin(phase)*.38));
            mesh.barb(p[j-1],p[j].add(barb.scale(.59)),p[j+1].add(barb),width*.74,phase+.72,heat);
            Vec3 tip=end.subtract(p[steps-1]).normalize();
            mesh.barb(end.subtract(tip.scale(.34)),end.subtract(tip.scale(.19)).add(0,.09,0),
                    end.add(tip.scale(.04)),width*.82,phase,heat+.29);
        }
    }

    private static void knot(BioBombSkin mesh,Vec3 hub,double age,double tension,double snap,
                             double flash,int seed,boolean close,double pinch) {
        double scale=(.65+.12*Math.sin(age*.58)+.24*tension+.19*flash)*(1-.39*snap)*(1-.26*pinch);
        double heat=.36+.41*tension+.55*flash+.60*snap+.36*pinch;
        mesh.node(hub,scale*.63,scale*.79,age*.8,heat);
        int count=close?13:7;
        for(int i=0;i<count;i++){
            double angle=i*2.399963+seed;
            double wobble=.42*Math.sin(age*.19+i);
            double a=angle+wobble;
            Vec3 d=new Vec3(Math.cos(a),0,Math.sin(a));
            Vec3 side=d.cross(Y);
            Vec3 root=hub.add(d.scale(scale*.28)).add(0,-scale*.68,0);
            Vec3 ridge=hub.add(d.scale(scale*(.83+(i%3)*.13))).add(0,scale*.24,0);
            double open=(.23+.84*flash+.41*tension)*(1-snap);
            Vec3 point=hub.add(d.scale(scale*(.41+open))).add(side.scale(.28))
                    .add(0,scale*(1+.6*(i%4)+wobble),0);
            Vec3[] arc={root,root.lerp(ridge,.47).add(side.scale(.13)),ridge,
                    ridge.lerp(point,.32).add(side.scale(.16)),ridge.lerp(point,.72),point};
            mesh.muscle(arc,scale*(.28+(i%3)*.065),.002,angle,heat,1-(age%9)/9,close);
            if(close && (i&1)==0)mesh.node(ridge,scale*.15,scale*.21,a,heat);
        }
    }

    private static void burst(BioBombSkin mesh,Vec3 hub,double age,int seed,boolean close) {
        double f=smooth(age/4)*(1-smooth((age-4)/6));
        double hot=BioBombBeat.flash(age);
        for(int i=0;i<(close?24:12);i++){
            double angle=i*2.399963+seed;
            Vec3 d=new Vec3(Math.sin(angle), .12+.34*(i%5), Math.cos(angle)).normalize();
            double extent=(1.6+.61*(i%6))*f;
            Vec3 tip=hub.add(d.scale(extent));
            Vec3 root=hub.lerp(tip,.1+.41*smooth(age/8));
            Vec3 bend=hub.lerp(tip,.65).add(0,.62*f,0);
            mesh.barb(root,bend,tip,(.08+.052*(i%3))*f,angle,.42+hot);
            if(close && f>.10) mesh.node(tip,.037*f,.09*f,age,hot);
        }
    }

    static boolean pending(Level level, double now) {
        ECHOES.removeIf(e->e.level.get()!=level || now-e.at>10 || now-e.at< -7);
        return !ECHOES.isEmpty();
    }

    static void echoes(PoseStack stack, MultiBufferSource buffers, Vec3 camera,double now) {
        for(Echo e:ECHOES) {
            double age=now-e.at;
            if(age<0 || age>=10 || camera.distanceToSqr(e.center)>48*48)continue;
            Vec3 center=e.center.subtract(camera);
            double t=age/10, fade=1-smooth(t);
            BioBombSkin mesh=new BioBombSkin(stack,buffers.getBuffer(type()),e.light);
            mesh.node(center,.52*fade,.77*fade,age,1-t);
            for(int i=0;i<27;i++){
                double a=i*2.399963+e.seed;
                Vec3 v=new Vec3(Math.sin(a),.19+.12*(i%5),Math.cos(a)).scale(.36+.075*(i%6));
                Vec3 tip=center.add(v.scale(1+age*.87)).add(0,-.028*age*age,0);
                Vec3 root=tip.subtract(v.scale(2.8*fade));
                mesh.barb(root,root.lerp(tip,.59).add(0,.13*fade,0),tip,.12*fade,a,fade);
            }
        }
    }
}
