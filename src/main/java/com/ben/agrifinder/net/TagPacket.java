package com.ben.agrifinder.net;
import net.minecraft.nbt.CompoundTag;
public abstract class TagPacket { public final CompoundTag tag; protected TagPacket(CompoundTag t){tag=t==null?new CompoundTag():t.copy();} }
