package com.codex.blacklight.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server-authored impact location. A purely visual decal, never terrain damage. */
public record CombatImpactPayload(double x,double y,double z,float radius,boolean ground,boolean slash,float dx,float dy,float dz) implements CustomPacketPayload {
    // Only a server-authored, directed ground pulse can use the wider visual range.
    // This bound never feeds back into the terrain or combat calculation.
    public static final float MAX_DIVE_WAVE=64;
    // A directionless floor decal has no extra movement impulse. Its owner
    // already resolves the weapon sound at the actual surface on the server.
    // This uses the existing vector and leaves dive waves and the wire format alone.
    public static CombatImpactPayload weaponDecal(double x,double y,double z,float radius) {
        return new CombatImpactPayload(x,y,z,radius,true,false,0,0,0);
    }
    public boolean movementImpulse(){return ground && !slash && (dx!=0 || dy!=0 || dz!=0);}
    public boolean diveWave(){return ground && !slash && dx>0 && dy==1 && dz==0;}
    public static CombatImpactPayload dive(double x,double y,double z,int radius,double fall) {
        float intensity=com.codex.blacklight.combat.BulletdivePhysics.touchdown(fall);
        return new CombatImpactPayload(x,y,z,Math.max(4.5F,1.12F*radius+1),true,false,intensity,1,0);
    }
    public CombatImpactPayload(double x,double y,double z,float radius,boolean ground){this(x,y,z,radius,ground,false,0,1,0);}
    public static final Type<CombatImpactPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight","combat_impact"));
    public static final StreamCodec<RegistryFriendlyByteBuf,CombatImpactPayload> STREAM_CODEC=StreamCodec.of(
        (b,p)->{b.writeDouble(p.x);b.writeDouble(p.y);b.writeDouble(p.z);b.writeFloat(p.radius);b.writeBoolean(p.ground);b.writeBoolean(p.slash);b.writeFloat(p.dx);b.writeFloat(p.dy);b.writeFloat(p.dz);},
        b->new CombatImpactPayload(b.readDouble(),b.readDouble(),b.readDouble(),b.readFloat(),b.readBoolean(),b.readBoolean(),b.readFloat(),b.readFloat(),b.readFloat()));
    public CombatImpactPayload {
        if(!Float.isFinite(dx)||!Float.isFinite(dy)||!Float.isFinite(dz)){dx=0;dy=1;dz=0;}
        float bound=ground&&!slash&&dx>0&&dy==1&&dz==0?MAX_DIVE_WAVE:12F;
        radius=Float.isFinite(radius)?Math.clamp(radius,.1F,bound):.1F;
    }
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
