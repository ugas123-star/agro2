package com.ben.agrifinder.net;
import com.ben.agrifinder.AgriFinderMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.*;
import net.minecraftforge.network.simple.SimpleChannel;
import java.lang.reflect.Constructor;
import java.util.function.BiConsumer;
public final class Network {
 private static final String V="1"; private static int id; public static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(new ResourceLocation(AgriFinderMod.MODID,"main"),()->V,V::equals,V::equals);
 private Network(){}
 public static void register(){
  server(NearbyRequest.class,ServerHandlers::nearby); server(SourcesRequest.class,ServerHandlers::sources); server(TreasuresRequest.class,ServerHandlers::treasures); server(TeleportNearby.class,ServerHandlers::teleportNearby); server(TeleportBiome.class,ServerHandlers::teleportBiome); server(TeleportStructure.class,ServerHandlers::teleportStructure); server(TeleportSource.class,ServerHandlers::teleportSource); server(CancelSearch.class,ServerHandlers::cancel);
  client(NearbyResult.class,"onNearby"); client(SourcesResult.class,"onSources"); client(TreasuresResult.class,"onTreasures"); client(Status.class,"onStatus"); client(TeleportResult.class,"onTeleportResult"); client(Message.class,"onMessage");
 }
 private static <T extends TagPacket> T make(Class<T> c,CompoundTag n){try{return c.getConstructor(CompoundTag.class).newInstance(n);}catch(Exception e){throw new IllegalStateException(e);}}
 private static <T extends TagPacket> void server(Class<T> c,BiConsumer<T,NetworkEvent.Context> h){CHANNEL.messageBuilder(c,id++,NetworkDirection.PLAY_TO_SERVER).encoder((p,b)->b.writeNbt(p.tag)).decoder(b->make(c,b.readNbt())).consumerMainThread((p,ctx)->{try{h.accept(p,ctx.get());}catch(Throwable ignored){}}).add();}
 private static <T extends TagPacket> void client(Class<T> c,String method){CHANNEL.messageBuilder(c,id++,NetworkDirection.PLAY_TO_CLIENT).encoder((p,b)->b.writeNbt(p.tag)).decoder(b->make(c,b.readNbt())).consumerMainThread((p,ctx)->{try{Class<?> h=Class.forName("com.ben.agrifinder.client.ClientHandlers"); h.getMethod(method,CompoundTag.class).invoke(null,p.tag);}catch(Throwable ignored){}}).add();}
 public static void sendToServer(Object packet){CHANNEL.sendToServer(packet);} public static void send(ServerPlayer player,TagPacket packet){CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);}
}
