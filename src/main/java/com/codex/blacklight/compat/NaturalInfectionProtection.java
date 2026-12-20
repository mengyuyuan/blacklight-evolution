package com.codex.blacklight.compat;
import java.util.UUID;
import com.mojang.authlib.GameProfile;
import com.codex.blacklight.config.InfectionEcologyConfig;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.util.FakePlayerFactory;

/** Optional public OPAC permission boundary. No foreign capability or claim data is modified. */
public final class NaturalInfectionProtection {
    private static final GameProfile ACTOR=new GameProfile(UUID.nameUUIDFromBytes("blacklight:natural_growth".getBytes(java.nio.charset.StandardCharsets.UTF_8)),"[Blacklight]");
    private record Access(OpacClaimAccess check, Throwable failure){}
    private static final Access ACCESS=resolve();
    private static boolean reported;
    private NaturalInfectionProtection(){}
    private static Access resolve(){
        try{
            var api=Class.forName("xaero.pac.common.server.api.OpenPACServerAPI");
            return new Access(OpacClaimAccess.resolve(api,MinecraftServer.class,Entity.class,ResourceLocation.class),null);
        }catch(ClassNotFoundException absent){
            var mods=net.minecraftforge.fml.ModList.get();
            return mods!=null && mods.isLoaded("openpartiesandclaims") ? new Access(null,absent) : null;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError incompatible){return new Access(null,incompatible);}
    }
    /** Only the claim-config API was misidentified by older builds. */
    public static boolean checkLegacySeed(){
        return ACCESS!=null && ACCESS.check()!=null && ACCESS.check().usesClaimConfig
                && InfectionEcologyConfig.value(InfectionEcologyConfig.PROTECT_CLAIMS);
    }
    public static boolean allowed(ServerLevel level,BlockPos pos){
        if(!InfectionEcologyConfig.value(InfectionEcologyConfig.PROTECT_CLAIMS)||ACCESS==null)return true;
        try{
            if(ACCESS.failure()!=null)throw new IllegalStateException("Unsupported OPAC public protection API",ACCESS.failure());
            return ACCESS.check().allowed(level.getServer(),level.dimension().location(),pos.getX()>>4,pos.getZ()>>4,
                    ACTOR.getId(),()->FakePlayerFactory.get(level,ACTOR));
        }catch(ReflectiveOperationException|RuntimeException|LinkageError failure){
            if(!reported){
                reported=true;
                com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("OPAC permission check failed. Blocking unverified natural infection and spawns. Check OPAC compatibility.",failure);
            }
            return false;
        }
    }
}
