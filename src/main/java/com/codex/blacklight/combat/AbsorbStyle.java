package com.codex.blacklight.combat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;

import java.util.WeakHashMap;

/** Server-owned preference for ordinary unarmed absorption. New players and older saves
 * keep the original full-speed paired clips and mobile return. */
public enum AbsorbStyle {
    MIXED("混合"), CLASSIC("经典"), DYNAMIC("动态");
    private final String label;
    AbsorbStyle(String label){this.label=label;}
    public String label(){return label;}
    private static final String KEY="BlacklightAbsorbStyle";
    private static final WeakHashMap<ServerPlayer,Rotation> ROTATIONS=new WeakHashMap<>();
    public static AbsorbStyle read(ServerPlayer player){
        String value=player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getString(KEY);
        return "mixed".equals(value)?MIXED:"dynamic".equals(value)?DYNAMIC:CLASSIC;
    }
    public void select(ServerPlayer player){
        var data=player.getPersistentData();
        var tag=data.getCompound(Player.PERSISTED_NBT_TAG);
        if(this==CLASSIC)tag.remove(KEY);else tag.putString(KEY,name().toLowerCase(java.util.Locale.ROOT));
        data.put(Player.PERSISTED_NBT_TAG,tag);
        ROTATIONS.remove(player);
    }
    static final int FITTED=-1;
    static int pick(ServerPlayer p,boolean clear){
        var style=read(p);
        // The old chest pull works for non-humanoids, low ceilings and water.
        if(!clear)return style==CLASSIC?ConsumeVariant.DEFAULT:FITTED;
        return ROTATIONS.computeIfAbsent(p,ignored->new Rotation()).choose(style,p.getRandom());
    }

    /** Use each of the four complete paired clips once before any repeats. */
    static final class Rotation {
        private static final int[] MOVES={ConsumeVariant.DEFAULT,ConsumeVariant.HEAD_STOMP,
                ConsumeVariant.BEATDOWN,ConsumeVariant.KNEE_HEAD};
        private int remaining,previous=-1,step;
        int choose(AbsorbStyle style,RandomSource rng){
            if(style==DYNAMIC)return FITTED;
            if(style==MIXED && step++%3==0)return FITTED;
            if(remaining==0)remaining=15;
            int allowed=previous<0?remaining:remaining&~(1<<previous);
            int skip=rng.nextInt(Integer.bitCount(allowed));
            while(skip-->0)allowed&=allowed-1;
            previous=Integer.numberOfTrailingZeros(allowed);
            remaining&=~(1<<previous);
            return MOVES[previous];
        }
    }
}
