package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.PresentationSettings;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import static com.codex.blacklight.client.camera.CosmicOpeningTimeline.*;
import static com.codex.blacklight.client.renderer.OrbitBatch.ink;
import static java.lang.Math.*;

/** Skippable introduction. Drawn after world post-processing, including when a shader pack is active. */
public final class CosmicOpeningRenderer {
    private static final float[][] STARS = stars();

    private CosmicOpeningRenderer() {}

    public static void render(GuiGraphics gui, int fbWidth, int fbHeight, int guiW, int guiH, Frame frame) {
        if (frame.stage() == Stage.WORLD_DESCENT && frame.cloudWipeAlpha() < .002) return;

        gui.flush();
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sorting = RenderSystem.getVertexSorting();
        var stack = RenderSystem.getModelViewStack();
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean write = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int depthFunction = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        var shader = RenderSystem.getShader();
        int texture = RenderSystem.getShaderTexture(0);
        stack.pushMatrix();
        try {
            stack.identity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            RenderSystem.setShaderColor(1,1,1,1);
            float aspect = max(.25F, fbWidth / (float)max(1,fbHeight));
            OrbitBatch out = new OrbitBatch(frame,aspect);
            boolean details = PresentationSettings.effects() >= .45F;
            if (frame.stage() != Stage.WORLD_DESCENT) {
                RenderSystem.depthMask(true);
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
                starfield(out,frame,details);
                out.perspective();
                planets(out,frame,details);
            }
            if (frame.cloudWipeAlpha() > .001) {
                out.screen();
                // The same bank continues moving through the space/world cut, even in a cave.
                double u = min(1,max(0,(frame.ticks()-193)/29));
                double h = max(1.42,out.aspect*.67)*(1+.50*u);
                out.rect(.06*h, (.25-u*.65)*h,h*2,h,.0006F,.7506F,.4988F,.2488F,
                        ink(0xe2eeff,frame.cloudWipeAlpha()));
                out.finish();
            }
        } finally {
            if (frame.stage() != Stage.WORLD_DESCENT) {
                RenderSystem.depthMask(true);
                RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            }
            stack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            if (shader != null) RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0,texture);
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthFunc(depthFunction);
            RenderSystem.depthMask(write);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
        }
    }

    private static float[][] stars() {
        float[][] stars = new float[840][4];
        Random random = new Random(1118);
        for (float[] s : stars) {
            s[0] = random.nextFloat()*2-1;
            s[1] = random.nextFloat()*2-1;
            s[2] = random.nextFloat();
            s[3] = random.nextFloat();
        }
        return stars;
    }

    private static void starfield(OrbitBatch out, Frame f, boolean details) {
        out.screen();
        double drift = f.timeSec()*.008;
        out.rect(-drift,0,out.aspect+.24,1.01,.001F,.501F,.998F,.248F,0xffffffff);
        int n = details ? STARS.length : 312;
        for (int i=0; i<n; i++) {
            float[] s=STARS[i];
            double x = (out.aspect+.14)*s[0] - drift*(1+s[2]) + .035*f.stage().ordinal();
            double y = s[1] + s[2]*drift*.23;
            double r = .00075+.0013*s[2];
            double a = .22+.50*s[3]+.12*sin(i+f.timeSec()*(.95+s[3]));
            int color = s[2] > .67 ? 0xffe3b5 : 0xcce4ff;
            out.stamp(x,y,r,r,27,ink(color,a));
            if (i%23==0) out.stamp(x,y,r*14,r*14,28,ink(color,a));
        }
        if (f.stage()==Stage.SOLAR_OVERVIEW) {
            double seek=smoothstep(0,16,f.ticks());
            double x=-min(out.aspect*.74,1.17)+seek*.16,y=.50-seek*.06;
            double pulse = sin(PI*smoothstep(2,21,f.ticks()));
            out.stamp(x,y,.15,.15,26,ink(0xff3d21,.54*pulse));
            out.stamp(x,y,.19,.044,28,ink(0xff9051,pulse));
            out.stamp(x,y,.038,.038,28,ink(0xffeee0,pulse));
        }
        out.finish();
    }

    private static void planets(OrbitBatch out, Frame f, boolean details) {
        boolean wide = f.stage()==Stage.SOLAR_OVERVIEW;
        boolean sun = wide || f.stage()==Stage.SUN_WRAP;
        boolean moon = f.stage()==Stage.MOON_WRAP;
        OrbitalBody body = sun ? new OrbitalBody(f,SUN_CENTER,SUN_HALF,sunRotation(f.ticks()),0)
                : moon ? new OrbitalBody(f,MOON_CENTER,MOON_HALF,(f.ticks()-100)*.0027,.018)
                : new OrbitalBody(f,EARTH_CENTER,EARTH_HALF,f.earthRotY(),EARTH_TILT_RAD);

        out.surface();
        double glow = sun ? 1-.63*f.sunEclipse() : moon ? .77-.45*f.moonEclipse() : .87;
        int hue = sun ? 0xff7424 : moon ? 0x729bff : 0x1975d2;
        double size = body.half*4.7;
        out.sprite(body.center,size,size,26,ink(hue,.74*glow));
        body.limb(out,hue,.83*glow);
        out.finish();

        out.solid();
        if (sun) body.sun(out,f,details);
        else body.satellite(out,moon);
        if (wide) overview(out,f);
        if (sun && !wide && f.meteorVisible()) meteor(out,f,details);
        out.finish();

        out.surface();
        if (sun) {
            prominence(out,body,f,0,details);
            prominence(out,body,f,1,details);
            if (details && !wide) prominence(out,body,f,2,true);
            if (!wide && f.meteorVisible()) tails(out,f,details);
        }
        if (!wide) {
            if (!moon && !sun) body.clouds(out,f,details);
            if (f.sunImpactWave() > .001 || !sun) {
                body.occlusion(out,f,details);
                OrbitalVeins.emit(out,body,f,details);
            }
            if (sun && f.sunImpactFlash() > 0) {
                Vec3 impact=body.pos(METEOR_IMPACT_LOCAL.scale(1.08/SUN_HALF));
                double r=body.half*(.76-.36*f.sunImpactWave());
                out.sprite(impact,r,r,26,ink(0xffcc4f,f.sunImpactFlash()*1.62));
                out.sprite(impact,r*.58,r*.58,28,ink(0xffffe3,f.sunImpactFlash()*1.9));
                out.sprite(impact,r*1.08,r*.05,26,ink(0xfff7af,f.sunImpactFlash()));
            }
        }
        out.finish();
    }

    private static void overview(OrbitBatch out, Frame f) {
        orbit(out,Vec3.ZERO,78,0,.075,ink(0x91c0fa,.46*f.orbitGuideAlpha()));
        for (CompanionPlanet p : COMPANION_PLANETS) {
            orbit(out,new Vec3(0,p.center().y,0),p.orbitRadius(),0,.068,ink(0x8db9f0,.36*f.orbitGuideAlpha()));
            OrbitalBody world=new OrbitalBody(f,p.center(),p.halfSize(),.26,-.17);
            int col = 0xff000000 | (int)(p.r()*255)<<16 | (int)(p.g()*255)<<8 | (int)(p.b()*255);
            world.rock(out,col,27);
            if (p.hasRing()) {
                for (int i=0;i<5;i++) orbit(out,p.center(),p.halfSize()*(1.7+i*.17),-.27,.31,
                        ink(0xffda93,i==3 ? .24 : .79));
            }
        }
        new OrbitalBody(f,EARTH_CENTER,EARTH_HALF,.03,EARTH_TILT_RAD).satellite(out,false);
        new OrbitalBody(f,MOON_CENTER,MOON_HALF,0,0).rock(out,0xffdceaff,27);
    }

    private static void orbit(OrbitBatch out, Vec3 center, double r, double tilt, double width, int col) {
        Vec3 prev = null;
        for (int i=0; i<=128; i++) {
            double angle = i*PI/64;
            Vec3 next = center.add(r*cos(angle),r*cos(angle)*tilt,r*sin(angle));
            if (prev!=null) out.line(prev,next,width,col);
            prev=next;
        }
    }

    private static void meteor(OrbitBatch out, Frame f, boolean details) {
        double r=radius(f);
        if (r<.005) return;
        double theta=f.timeSec()*1.46;
        OrbitalBody stone = new OrbitalBody(f,f.meteorPos(),r,theta,-theta*.29);
        stone.rock(out,0xffffffff,29);
        int count=details?8:4;
        for (int i=0;i<count;i++) {
            double a=i*2.397;
            Vec3 p=stone.pos(sin(a)*.85,cos(a)*.89,.88*sin(i*7.8));
            new OrbitalBody(f,p,r*(.32+.139*cos(i)),theta+a,.15*i).rock(out,i%3==0 ? 0xffd33828 : 0xff2a1721,27);
        }
    }

    private static double radius(Frame f) {
        return (1.50+.67*f.meteorCoalesce()) * (1-smoothstep(46,50,f.ticks()));
    }

    private static void tails(OrbitBatch out, Frame f, boolean details) {
        double radius = radius(f);
        if (radius < .005) return;
        double age = f.timeSec();
        for (int j=0; j<(details?11:5); j++) {
            Vec3 prev = null, side = null;
            for (int i=0; i<=26; i++) {
                double t=i/26.0, u=f.meteorProgress()-t*(.64+.13*cos(1.7*j));
                Vec3 p = meteorPosition((float)max(0,u),sunRotation(f.ticks()));
                if (u<0) p=p.add(u*45,-u*32,-u*14);
                double a=j*2.394;
                double w=radius*(.7+3*t);
                p=p.add(0,w*(sin(a)+.19*sin(t*11-3*age+j)),w*(cos(a)+.22*cos(t*9-5*age+j)));
                Vec3 edge=out.up.scale((.064+.088*(j%3))*radius*(1-t));
                if (prev!=null) {
                    int col = j%3==0 ? 0x9d1c1d : 0x100715;
                    out.strip(prev,p,side,edge,ink(col,1-t*.94),ink(col,.96-t*.94));
                }
                prev=p;
                side=edge;
            }
        }
        out.sprite(f.meteorPos(),radius*2.9,radius*2.9,26,0x76eb2221);
    }

    // Two fixed footpoints, an outward arch and a gently displaced bundle of returning filaments.
    private static void prominence(OrbitBatch out, OrbitalBody body, Frame f, int arc, boolean details) {
        int strands=details?7:3;
        for (int j=0; j<strands; j++) {
            Vec3 last=null;
            for (int i=0; i<=30; i++) {
                double t=i/30.0, k=j/(double)(strands-1), h=sin(PI*t);
                double rise = (.255+.134*k+.029*cos(3.1*f.timeSec()+4*t+k*2+arc))*pow(h,.73);
                double bow = .08*sin(PI*2*t)*h+.021*h*sin(16*t+j+f.timeSec()*2);
                Vec3 p = switch(arc) {
                    case 0 -> body.pos(-.81+.64*t+bow,1+rise,-.65+.17*t+.15*h*k);
                    case 1 -> body.pos(1+rise*.93,.56-.65*t-bow,-.66+.24*t+.12*h*k);
                    default -> body.pos(-1-rise*.77,-.29-.52*t+bow,.86+.15*h*k);
                };
                if (last!=null) {
                    double light = 1-.79*f.sunEclipse();
                    if (j==1 || j==strands-2) out.line(last,p,body.half*.034,ink(0xff5918,.13*light));
                    out.line(last,p,body.half*(.0029+.0017*(j%2)),ink(j%3==0 ? 0xffdf83 : 0xff863a,light*.86));
                }
                last=p;
            }
        }
    }
}
