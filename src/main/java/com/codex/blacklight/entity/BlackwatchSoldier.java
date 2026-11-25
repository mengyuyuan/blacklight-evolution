package com.codex.blacklight.entity;

import com.codex.blacklight.military.MilitaryFaction;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/** Original registry identities and home NBT remain loadable on the shared military behavior. */
public final class BlackwatchSoldier extends MilitarySoldier {
    private static final net.minecraft.network.syncher.EntityDataAccessor<Byte> ISSUE=net.minecraft.network.syncher.SynchedEntityData.defineId(BlackwatchSoldier.class,net.minecraft.network.syncher.EntityDataSerializers.BYTE);
    @Override protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder b){super.defineSynchedData(b);b.define(ISSUE,(byte)0);}
    /** Unassigned new bodies use a stable UUID bit; old saves and collected looks keep the classic issue. */
    public int uniform(){int value=entityData.get(ISSUE);return value==0?1+(getUUID().hashCode()&1):value;}
    @Override public void addAdditionalSaveData(net.minecraft.nbt.CompoundTag n){super.addAdditionalSaveData(n);n.putByte("WatchUniform",(byte)uniform());}
    @Override public void readAdditionalSaveData(net.minecraft.nbt.CompoundTag n){super.readAdditionalSaveData(n);entityData.set(ISSUE,(byte)(n.getByte("WatchUniform")==2?2:1));}
    public BlackwatchSoldier(EntityType<? extends BlackwatchSoldier> type,Level level){super(type,level);}
    public BlackwatchSoldier(EntityType<? extends BlackwatchSoldier> type,Level level,com.codex.blacklight.military.MilitaryRole role){super(type,level,role);}
    @Override public MilitaryFaction faction(){return MilitaryFaction.BLACKWATCH;}
}
