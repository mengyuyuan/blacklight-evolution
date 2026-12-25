package com.codex.blacklight.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.PlayerModelPart;

/** One continuous rail. The portrait and the red/blue seam never move as the reserve changes. */
final class NativeHealthHud {
    private NativeHealthHud() {}

    static void render(GuiGraphics g, LocalPlayer player, int x, int y, int width,
                       HealthHudMotion.Frame f, float absorption) {
        float effects=Mth.clamp(PresentationSettings.effects(),0,1);
        int color=player!=null&&player.hasEffect(MobEffects.POISON)?0xFF82AF42
                :player!=null&&player.hasEffect(MobEffects.WITHER)?0xFF937895
                :f.health()>0&&f.health()<.25F?0xFFEC4739:0xFFBE303A;
        g.drawManaged(() -> {
            rail(g,x+HealthHudLayout.RAIL_X,y+9,width,f,color,absorption,effects);
            bezel(g,x,y,f,effects);
        });
        if(player==null) return;
        // Vanilla samples the live skin, including the optional second layer. No model
        // render, thumbnail cache, synchronous skin request or private render target.
        boolean blend=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
        try {
            PlayerFaceRenderer.draw(g,player.getSkinTextureLocation(),x+4,y+4,24,
                    player.isModelPartShown(PlayerModelPart.HAT),false);
        } finally {
            if(blend)RenderSystem.enableBlend();
            else RenderSystem.disableBlend();
        }
    }

    private static int tint(int a,int b,float t) {
        int u=Math.round(255*Mth.clamp(t,0,1)), v=255-u;
        return 0xFF000000 | (((a>>16&255)*v+(b>>16&255)*u)/255)<<16
                | (((a>>8&255)*v+(b>>8&255)*u)/255)<<8 | ((a&255)*v+(b&255)*u)/255;
    }

    // Straight pixel edges keep an 8x8 face sharp at any integral GUI scale.
    private static void bezel(GuiGraphics g,int x,int y,HealthHudMotion.Frame f,float effects) {
        int carbon=0xF9111018;
        int trim=tint(0xFF9E9591,0xFFFFD0AD,effects*f.hit());
        int lip=tint(0xFFAA303B,0xFFFFDEAF,effects*f.hit());
        lip=tint(lip,0xFFFFB7A3,effects*f.heal());
        lip=tint(lip,0xFFFF8957,effects*f.beat());
        g.fill(x+4,y,x+28,y+33,carbon);
        g.fill(x+2,y+2,x+30,y+31,carbon);
        g.fill(x,y+4,x+32,y+29,carbon);
        g.fill(x+4,y+1,x+22,y+2,trim);
        g.fill(x+2,y+3,x+4,y+4,trim);
        g.fill(x+1,y+4,x+2,y+15,trim);
        g.fill(x+1,y+15,x+2,y+27,lip);
        g.fill(x+2,y+27,x+4,y+29,lip);
        g.fill(x+4,y+30,x+17,y+31,lip);
        g.fill(x+4,y+29,x+28,y+30,0xFF55303A);
        g.fill(x+22,y+30,x+28,y+31,0xFF6B6063);
        g.fill(x+28,y+27,x+30,y+29,0xFF6B6063);
        g.fill(x+30,y+5,x+31,y+27,0xFF6B6063);
        g.fill(x+24,y+1,x+28,y+2,lip);
        g.fill(x+28,y+2,x+30,y+4,lip);
        g.fill(x+30,y+5,x+32,y+7,lip);
        // Short stepped coupling between the portrait and the live rail.
        g.fill(x+30,y+8,x+33,y+17,carbon);
        g.fill(x+30,y+9,x+33,y+16,lip);
        g.fill(x+30,y+9,x+33,y+10,trim);
        g.fill(x+31,y+17,x+33,y+19,carbon);
        g.fill(x+30,y+19,x+32,y+20,lip);
        g.fill(x+29,y+20,x+31,y+22,lip);
    }

    private static void rail(GuiGraphics g,int x,int y,int width,HealthHudMotion.Frame f,
                             int color,float absorption,float effects) {
        int length=HealthHudLayout.railWidth(width),seam=x+length;
        int end=seam+HealthHudLayout.extension(width,f.reserve());
        int hp=x+pixels(length,f.health()), lag=effects>0?x+pixels(length,f.trail()):hp;
        int fadeEnd=end+Math.round(Math.max(0,HealthHudLayout.extension(width,f.spentFrom())-(end-seam))
                *f.spend()*effects);
        // Very short, desaturated recoil beyond the live cap. Never count it as spendable blue.
        if(fadeEnd>end+2) {
            g.fill(end+1,y+2,fadeEnd,y+5,0xAC101722);
            g.fill(end+2,y+3,fadeEnd,y+4,0xCB9CC0D2);
        }
        g.fill(x-2,y-2,end+1,y+9,0xEA0C0A12);
        g.fill(end+1,y-1,end+2,y+8,0xF315131A);
        g.fill(end+2,y+1,end+3,y+6,0xD1101117);
        g.fill(x,y-1,seam,y+8,0xFF60454A);
        g.fill(x,y,seam,y+7,0xFF2A161F);
        g.fill(x,y+1,seam,y+5,0xFF1C131A);
        if(lag>hp)g.fill(hp,y,lag,y+7,tint(0xFF99504B,0xFFFFD1A3,f.hit()*effects));
        if(hp>x) {
            int body=tint(color,0xFFFF8870,.48F*effects*f.hit());
            g.fill(x,y,hp,y+7,body);
            g.fill(x,y,hp,y+1,tint(body,0xFFFFE2BD,.64F));
            g.fill(x,y+1,hp,y+2,tint(body,0xFFFFC3AA,.20F));
            g.fill(x,y+4,hp,y+6,tint(body,0xFF421020,.26F));
            g.fill(x,y+6,hp,y+7,tint(body,0xFF260E1B,.48F));
            for(int i=1;i<4;i++){
                int at=x+length*i/4;
                if(at<hp)g.fill(at,y+5,at+1,y+7,0x9C170D14);
            }
            g.fill(hp-1,y,hp,y+7,tint(body,0xFFFFD9B5,.45F+.45F*f.heal()*effects));
            glint(g,x,hp,y,f.heal(),effects,0x00FFE0B1);
        }
        // One charge always represents one quarter of the primary track.
        if(end>seam) {
            g.fill(seam,y-1,end,y+8,0xFF284F63);
            g.fill(seam,y,end,y+7,0xFF238EBF);
            g.fill(seam,y,end,y+1,0xFF9CEFFC);
            g.fill(seam,y+1,end,y+2,0xFF54CCE2);
            g.fill(seam,y+4,end,y+6,0xFF1976A7);
            g.fill(seam,y+6,end,y+7,0xFF12517F);
            glint(g,seam,end,y,f.charge(),effects,0x00BAFAFF);
            for(int i=0;i<4;i++) {
                int at=seam+HealthHudLayout.extension(width,i);
                if(at>=end-1)break;
                g.fill(at,y,at+1,y+7,0xE0152636);
                if(at+1<end-1)g.fill(at+1,y+1,at+2,y+4,0x907AF4FF);
            }
            g.fill(end-1,y,end,y+7,tint(0xFF61DBF4,0xFFE0FFFF,f.charge()*effects));
        }
        // Keep the vanilla absorption buffer separate from critical mass.
        g.fill(x,y+9,seam,y+10,0xD1281620);
        if(hp>x)g.fill(x,y+9,hp,y+10,tint(0xFF963E45,0xFFFFBE85,f.beat()*effects));
        if(lag>hp && effects>0) {
            // A retreating light on the old health edge follows the delayed damage.
            g.fill(lag-1,y,lag,y+7,tint(0xFF99504B,0xFFFFDDAF,effects*(.55F+.45F*f.hit())));
        }
        if(absorption>0){
            g.fill(x,y+10,seam,y+13,0xDC1B222B);
            g.fill(x,y+10,x+pixels(length,absorption),y+12,0xFF5DDFD9);
        }
    }

    private static int pixels(int width,float amount){
        return amount>0?Math.max(1,Math.round(width*Math.min(1,amount))):0;
    }

    /** A short advancing reflection, clipped to actual fill, never a second vital value. */
    private static void glint(GuiGraphics g,int from,int end,int y,float fade,float effects,int rgb){
        if(fade<=0 || effects<=0 || end<=from)return;
        int cx=from+Math.round((end-from)*(1-fade));
        int a=Math.round(130*effects*Math.min(1,fade*4));
        for(int j=0;j<3;j++){
            int u=cx-j;
            int left=Math.max(from,u-2),right=Math.min(end,u+2);
            if(right>left)g.fill(left,y+j*2,right,y+j*2+2,(a<<24)|rgb);
        }
    }
}
