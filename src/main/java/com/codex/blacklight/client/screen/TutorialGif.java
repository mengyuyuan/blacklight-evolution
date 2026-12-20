package com.codex.blacklight.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import com.codex.blacklight.util.TutorialFrames;
import java.util.concurrent.CompletableFuture;

/** Only the selected clip is decoded. One GPU texture, released when leaving the page. */
final class TutorialGif implements AutoCloseable {
    private static final java.util.concurrent.Executor DECODER=java.util.concurrent.Executors.newSingleThreadExecutor(task->{
        var thread=new Thread(task,"blacklight-tutorial-decoder");thread.setDaemon(true);return thread;
    });
    private CompletableFuture<TutorialFrames> loading;
    private java.util.concurrent.atomic.AtomicBoolean cancelled;
    private TutorialFrames frames;
    private DynamicTexture texture;
    private ResourceLocation textureId;
    private String selected="";
    private int last=-1;
    int duration() { return frames == null ? 0 : frames.duration(); }
    boolean failed;
    void select(String family) {
        if(selected.equals(family))return;
        close(); selected=family;failed=false;
        var manager=Minecraft.getInstance().getResourceManager();
        var original = ResourceLocation.fromNamespaceAndPath("blacklight", "tutorials/" + family + ".gif");
        var compact = ResourceLocation.fromNamespaceAndPath("blacklight", "tutorials/" + family + ".blt");
        var cancellation = new java.util.concurrent.atomic.AtomicBoolean();
        cancelled = cancellation;
        loading = CompletableFuture.supplyAsync(() -> {
            // A player-provided GIF still overrides the bundled clip.
            try {
                var external = manager.getResource(original);
                try (var stream = external.isPresent() ? external.get().open() : manager.open(compact)) {
                    byte[] bytes = stream.readNBytes(TutorialFrames.MAX_BYTES + 1);
                    if (bytes.length > TutorialFrames.MAX_BYTES) throw new java.io.IOException("Tutorial too large");
                    return external.isPresent() ? decode(bytes, cancellation::get)
                            : TutorialFrames.unpack(bytes, cancellation::get);
                }
            } catch (java.util.concurrent.CancellationException closed) {
                return null;
            } catch (java.io.IOException | RuntimeException error) {
                com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("Failed to read tutorial {}", family, error);
                return null;
            }
        }, DECODER);
    }

    static TutorialFrames decode(byte[] bytes, java.util.function.BooleanSupplier cancelled) throws java.io.IOException {
        return TutorialFrames.gif(bytes, cancelled);
    }

    boolean render(GuiGraphics g,int x,int y,int w,int h,long elapsedMillis) {
        if(frames==null&&loading!=null&&loading.isDone()){
            try{frames=loading.join();}catch(Throwable e){frames=null;}
            loading=null;failed=frames==null;
            if(frames!=null){texture=new DynamicTexture(frames.width(),frames.height(),true);textureId=Minecraft.getInstance().getTextureManager().register("blacklight_tutorial",texture);}
        }
        if(frames==null)return false;
        int time=(int)(elapsedMillis%frames.duration()),index=0;
        while(index<frames.ends().length-1&&time>=frames.ends()[index])index++;
        if(index!=last){
            int[] pixels=frames.pixels().get(index);NativeImage target=texture.getPixels();
            for(int py=0;py<frames.height();py++)for(int px=0;px<frames.width();px++){
                int c=pixels[py*frames.width()+px];target.setPixelRGBA(px,py,(c&0xFF00FF00)|((c>>16)&255)|((c&255)<<16));
            }
            texture.upload();last=index;
        }
        g.blit(textureId,x,y,0,0,w,h,w,h);return true;
    }
    @Override public void close(){
        if(cancelled!=null)cancelled.set(true);cancelled=null;
        if(loading!=null)loading.cancel(false);loading=null;frames=null;last=-1;
        if(textureId!=null)Minecraft.getInstance().getTextureManager().release(textureId);
        texture=null;textureId=null;selected="";
    }
}
