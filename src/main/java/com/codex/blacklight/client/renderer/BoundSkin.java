package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.renderer.AdaptiveRagdoll.Vertex;
import java.util.ArrayList;
import java.util.Map;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** One render's original, ordered material layers. The wound walls from earlier
 * strikes stay in the ordinary vertex list so another strike can cut them too.
 * No live capture storage is handed to physics workers. */
final class BoundSkin {
    private record Layer(VertexPage page,RenderType type){}
    private final ArrayList<Layer> layers=new ArrayList<>(4);
    private final Map<Object,Object> aliases;
    private final Object whole;
    private final Matrix4f inverse;
    private final Matrix3f toLocal;
    private final Vec3 origin;
    private final Vector3f point=new Vector3f(),normal=new Vector3f();
    private int remaining;

    BoundSkin(Map<Object,Object> aliases,Object whole,Matrix4f inverse,Matrix3f toLocal,Vec3 origin){
        this.aliases=aliases;
        this.whole=whole;
        this.inverse=inverse;
        this.toLocal=toLocal;
        this.origin=origin;
    }

    int size(){return remaining;}

    boolean add(VertexPage page,RenderType type,boolean bones){
        if(!page.prepareLive(inverse,origin,bones,point))return false;
        layers.add(new Layer(page,type));
        remaining+=page.size();
        return true;
    }

    private Object owner(Object key){
        Object bound=aliases.getOrDefault(key,key);
        return bound==null?whole:bound;
    }

    void select(Object key,Vec3 at,double reach,ArrayList<Vertex> near){
        for(var layer:layers){
            var page=layer.page;
            page.beginSelection();
            for(int i=0;i<page.size();i+=4){
                if(page.removed(i) || owner(page.owner(i))!=key || !(page.faceDistance(i,at)<reach))continue;
                page.select(i);
                for(int j=i;j<i+4;j++)
                    near.add(page.project(layer.type,j,owner(page.owner(j)),inverse,toLocal,origin,point));
            }
        }
    }

    void commit(){
        remaining=0;
        for(var layer:layers){
            layer.page.commit();
            remaining+=layer.page.remaining();
        }
    }

    void draw(MultiBufferSource output,Matrix4f entry,Matrix3f normals){
        for(var layer:layers)layer.page.drawLive(layer.type,output,entry,toLocal,normals,origin,point,normal);
    }
}
