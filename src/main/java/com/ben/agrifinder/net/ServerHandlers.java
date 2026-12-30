package com.ben.agrifinder.net;

import com.ben.agrifinder.AgriConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.tags.BlockTags;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.biome.Biome;
import com.ben.agrifinder.server.SourceIndex;
import net.minecraftforge.network.NetworkEvent;
import java.util.*;

final class ServerHandlers {
 private ServerHandlers(){}
 private static void message(ServerPlayer p,String s,int color){CompoundTag n=new CompoundTag();n.putString("text",s);n.putInt("color",color);Network.send(p,new Message(n));}
 private static boolean validId(String s){try{return s!=null&&s.length()<=256&&ResourceLocation.tryParse(s)!=null;}catch(Exception e){return false;}}
 static void nearby(NearbyRequest p,NetworkEvent.Context c){ServerPlayer player=c.getSender();if(player==null)return;int requested=p.tag.getInt("range");int range=requested<=0?64:Math.min(Math.max(16,requested),AgriConfig.MAX_SCAN_RANGE.get()); scan(player,range,null);}
 private static List<Map.Entry<String,Found>> scanFound(ServerPlayer p,int range,String wanted){
  ServerLevel level=p.serverLevel();
  BlockPos center=p.blockPosition();
  int playerCx=center.getX()>>4, playerCz=center.getZ()>>4;
  int chunkRadius=(range>>4)+1;
  Map<String,Found> found=new HashMap<>();
  int budget=1_000_000;
  // Vertical window around the player instead of world bottom → reduces wasted budget
  int minY=Math.max(level.getMinBuildHeight(), center.getY()-range-16);
  int maxY=Math.min(level.getMaxBuildHeight(), center.getY()+range+32);
  // Visit chunks in Chebyshev rings so nearer columns are examined first
  outer:
  for(int ring=0;ring<=chunkRadius;ring++){
    for(int dcx=-ring;dcx<=ring;dcx++){
      for(int dcz=-ring;dcz<=ring;dcz++){
        if(ring>0 && Math.max(Math.abs(dcx),Math.abs(dcz))!=ring)continue; // only the ring perimeter
        int cx=playerCx+dcx, cz=playerCz+dcz;
        net.minecraft.world.level.chunk.LevelChunk chunk=level.getChunkSource().getChunkNow(cx,cz);
        if(chunk==null)continue;
        int x0=cx<<4, z0=cz<<4;
        for(int x=x0;x<x0+16;x++){
          for(int z=z0;z<z0+16;z++){
            for(int y=minY;y<maxY;y++){
              if(--budget<0)break outer;
              BlockPos pos=new BlockPos(x,y,z);
              double dist=Math.sqrt(pos.distToCenterSqr(p.position()));
              if(dist>range)continue;
              BlockState st=chunk.getBlockState(pos);
              ResourceLocation key=BuiltInRegistries.BLOCK.getKey(st.getBlock());
              if(key==null)continue;
              String id=key.toString();
              if(wanted!=null&&!wanted.equals(id))continue;
              if(!isNature(st))continue;
              Found f=found.computeIfAbsent(id,k->new Found(pos,dist));
              f.count++;
              if(dist<f.distance){f.pos=pos;f.distance=dist;}
            }
          }
        }
      }
    }
  }
  List<Map.Entry<String,Found>> out=new ArrayList<>(found.entrySet());
  out.sort(Comparator.comparingDouble(e->e.getValue().distance));
  return out;
 }
 private static boolean isNature(BlockState s){
  String id=BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString().toLowerCase(Locale.ROOT);
  if(s.is(BlockTags.CROPS)||s.is(BlockTags.FLOWERS)||s.is(BlockTags.SAPLINGS)||s.is(BlockTags.LEAVES)||s.is(BlockTags.SMALL_FLOWERS)||s.is(BlockTags.TALL_FLOWERS))return true;
  if(s.is(Blocks.WHEAT)||s.is(Blocks.CARROTS)||s.is(Blocks.POTATOES)||s.is(Blocks.BEETROOTS)||s.is(Blocks.MELON)||s.is(Blocks.PUMPKIN)||s.is(Blocks.SUGAR_CANE)||s.is(Blocks.CACTUS)||s.is(Blocks.SWEET_BERRY_BUSH)||s.is(Blocks.CAVE_VINES)||s.is(Blocks.CAVE_VINES_PLANT)||s.is(Blocks.COCOA)||s.is(Blocks.BAMBOO)||s.is(Blocks.MOSS_BLOCK)||s.is(Blocks.FERN)||s.is(Blocks.LARGE_FERN)||s.is(Blocks.DEAD_BUSH)||s.is(Blocks.BROWN_MUSHROOM)||s.is(Blocks.RED_MUSHROOM)||s.is(Blocks.DANDELION)||s.is(Blocks.POPPY)||s.is(Blocks.AZURE_BLUET)||s.is(Blocks.OAK_SAPLING)||s.is(Blocks.OAK_LEAVES))return true;
  return id.matches(".*(crop|plant|flower|berry|mushroom|sapling|leaves|fruit|seedling|herb|vegetable|tree).* ".trim());
 }
 private static void scan(ServerPlayer p,int range,String wanted){List<Map.Entry<String,Found>> rows=scanFound(p,range,wanted);CompoundTag out=new CompoundTag();out.putInt("range",range);ListTag arr=new ListTag();int cap=AgriConfig.RESULT_CAP.get();for(int i=0;i<Math.min(cap,rows.size());i++){var e=rows.get(i);CompoundTag n=new CompoundTag();n.putString("id",e.getKey());n.putInt("count",e.getValue().count);n.putDouble("dist",e.getValue().distance);n.putInt("x",e.getValue().pos.getX());n.putInt("y",e.getValue().pos.getY());n.putInt("z",e.getValue().pos.getZ());arr.add(n);}out.put("entries",arr);Network.send(p,new NearbyResult(out));}
 private static final class Found{BlockPos pos;double distance;int count;Found(BlockPos p,double d){pos=p;distance=d;count=0;}}
 static void sources(SourcesRequest p,NetworkEvent.Context c){
  ServerPlayer pl=c.getSender();if(pl==null)return;String id=p.tag.getString("targetId");String kind=p.tag.getString("kind");
  ResourceLocation rid=ResourceLocation.tryParse(id);if(rid==null||id.length()>256||!(kind.equals("plant")||kind.equals("item"))){message(pl,"Invalid source request.",0xFF5555);return;}
  boolean item=BuiltInRegistries.ITEM.containsKey(rid);boolean block=BuiltInRegistries.BLOCK.containsKey(rid);if(!item&&!block){message(pl,"Unknown item or block id.",0xFF5555);return;}
  String itemId=item?id:BuiltInRegistries.ITEM.getKey(BuiltInRegistries.BLOCK.get(rid).asItem()).toString();
  CompoundTag n=new CompoundTag();n.putString("targetId",id);ListTag biomes=new ListTag(),seasons=new ListTag(),sources=new ListTag();boolean plant=kind.equals("plant")||SourceIndex.isLikelyPlant(id);boolean growsWild=false;
  String note=plant?"Wild growth is inferred from registry IDs and observed loaded blocks; biome/season metadata is incomplete. Vanilla carrots and wheat are primarily farm crops, not general wild vegetation.":"Sources are inferred from datapack loot tables. Chance values are rough table-presence estimates, not exact probability of obtaining the item.";
  if(plant){for(ResourceLocation b:pl.serverLevel().registryAccess().registryOrThrow(Registries.BIOME).keySet()){String bs=b.toString().toLowerCase(Locale.ROOT);if((id.contains("berry")&&(bs.contains("taiga")||bs.contains("grove")))||(id.contains("cactus")&&bs.contains("desert"))||(id.contains("mushroom")&&bs.contains("mushroom"))||(id.contains("sugar_cane")&&(bs.contains("river")||bs.contains("swamp")))){biomes.add(net.minecraft.nbt.StringTag.valueOf(bs));growsWild=true;}}}
  for(SourceIndex.LootSource src:SourceIndex.sources(itemId)){CompoundTag e=new CompoundTag();e.putString("kind",src.kind());e.putString("label",src.label());e.putString("refId",src.refId());e.putDouble("chance",src.chance());e.putString("detail",src.detail());sources.add(e);}
  // Explicit common vanilla gold-ingot sources are retained even if a datapack omits or rewrites the vanilla loot table.
  if(itemId.equals("minecraft:gold_ingot")){addSource(sources,"chest","Ruined portal chest","minecraft:chests/ruined_portal",0.25,"Vanilla loot-table family; estimated presence chance.");addSource(sources,"chest","Bastion treasure chest","minecraft:chests/bastion_treasure",0.3,"Bastion loot; exact rolls vary.");addSource(sources,"chest","Mineshaft chest minecart","minecraft:chests/abandoned_mineshaft",0.1,"Vanilla loot-table family; estimated presence chance.");addSource(sources,"chest","Buried treasure","minecraft:chests/buried_treasure",0.2,"Vanilla loot-table family; estimated presence chance.");addSource(sources,"chest","Shipwreck chest","minecraft:chests/shipwreck_treasure",0.2,"Vanilla loot-table family; estimated presence chance.");addSource(sources,"mob","Zombified piglin","minecraft:entities/zombified_piglin",0.25,"May drop gold nuggets; gold ingot is not a guaranteed drop.");addSource(sources,"mob","Drowned","minecraft:entities/drowned",0.05,"Not a standard direct gold-ingot drop; table availability depends on datapacks.");}
  List<Map.Entry<String,Found>> near=scanFound(pl,Math.min(AgriConfig.MAX_SCAN_RANGE.get(),128),block?id:null);if(!near.isEmpty()){Found f=near.get(0).getValue();addSource(sources,"nearby","Nearby loaded chunks",id,0,"Found matching block near you at "+f.pos.getX()+", "+f.pos.getY()+", "+f.pos.getZ()+".");}
  n.putBoolean("growsWild",growsWild);n.putString("note",note);n.put("biomes",biomes);n.put("seasons",seasons);n.put("sources",sources);Network.send(pl,new SourcesResult(n));
 }
 private static void addSource(ListTag arr,String kind,String label,String ref,double chance,String detail){CompoundTag e=new CompoundTag();e.putString("kind",kind);e.putString("label",label);e.putString("refId",ref);e.putDouble("chance",chance);e.putString("detail",detail);arr.add(e);}
 static void treasures(TreasuresRequest p,NetworkEvent.Context c){
  ServerPlayer pl=c.getSender();if(pl==null)return;CompoundTag n=new CompoundTag();ListTag arr=new ListTag();int limit=0;
  try{for(ResourceLocation id:pl.serverLevel().registryAccess().registryOrThrow(Registries.STRUCTURE).keySet()){if(limit++>=500)break;String path=id.getPath().toLowerCase(Locale.ROOT);String category=(path.contains("buried_treasure")||path.contains("shipwreck")||path.contains("ruined_portal")||path.contains("bastion"))?"Treasure":(path.contains("trail_ruins")||path.contains("archaeology"))?"Archaeology":(path.contains("monument")||path.contains("stronghold")||path.contains("ancient_city")||path.contains("end_city"))?"Special":"Structures";String icon=path.contains("village")?"minecraft:bell":path.contains("buried_treasure")?"minecraft:heart_of_the_sea":path.contains("mineshaft")?"minecraft:rail":path.contains("desert_pyramid")?"minecraft:chiseled_sandstone":"minecraft:compass";CompoundTag e=new CompoundTag();e.putString("id",id.toString());e.putString("name",pretty(path));e.putString("category",category);e.putString("mod",id.getNamespace());e.putString("iconItem",icon);e.putInt("dist",-1);e.putString("dir","Unknown");arr.add(e);}}catch(Throwable ignored){}
  n.put("entries",arr);Network.send(pl,new TreasuresResult(n));
 }
 private static String pretty(String s){String[] a=s.replace('_',' ').split(" ");StringBuilder b=new StringBuilder();for(String x:a){if(b.length()>0)b.append(' ');if(!x.isEmpty())b.append(Character.toUpperCase(x.charAt(0))).append(x.substring(1));}return b.toString();}
 private static boolean allowed(ServerPlayer p){return switch(AgriConfig.TELEPORT_MODE.get()){case DISABLED->false;case ALL_MODES->true;case CREATIVE_OR_OP->p.isCreative()||p.hasPermissions(2);};}
 static void teleportNearby(TeleportNearby p,NetworkEvent.Context c){ServerPlayer pl=c.getSender();if(pl==null)return;if(!allowed(pl)){result(pl,false,0,"","Teleporting is disabled by server config.",false,"","");return;}String id=p.tag.getString("blockId");ResourceLocation rid=ResourceLocation.tryParse(id);if(rid==null||!BuiltInRegistries.BLOCK.containsKey(rid)){message(pl,"Unknown block id.",0xFF5555);return;}status(pl,"Scanning surroundings...");List<Map.Entry<String,Found>> rows=scanFound(pl,Math.min(AgriConfig.MAX_SCAN_RANGE.get(),128),id);if(rows.isEmpty()){result(pl,false,0,id,"Not found in currently loaded chunks.",true,"nearby",id);return;}Found f=rows.get(0).getValue();BlockPos safe=safeLanding(pl.serverLevel(),f.pos);if(safe==null){result(pl,false,0,id,"Target found, but no safe landing nearby.",true,"nearby",id);return;}pl.teleportTo(safe.getX()+0.5,safe.getY(),safe.getZ()+0.5);scan(pl,64,id);result(pl,true,f.count,id,"Found: "+pretty(rid.getPath())+" nearby",false,"","");}
 static void teleportBiome(TeleportBiome p,NetworkEvent.Context c){ServerPlayer pl=c.getSender();if(pl==null)return;if(!allowed(pl)){result(pl,false,0,"","Teleporting is disabled by server config.",false,"","");return;}String target=p.tag.getString("targetId");int attempt=Math.max(0,Math.min(20,p.tag.getInt("attempt")));boolean far=p.tag.getBoolean("farJump");status(pl,"Searching biome...");String path=target.toLowerCase(Locale.ROOT);String[] keys=path.contains("carrot")||path.contains("wheat")?new String[]{"plains","village"}:path.contains("cactus")?new String[]{"desert","badlands"}:path.contains("berry")?new String[]{"taiga","grove"}:path.contains("mushroom")?new String[]{"mushroom_fields"}:new String[]{"forest","plains","meadow"};ServerLevel level=pl.serverLevel();BlockPos origin=pl.blockPosition();Random random=new Random(pl.getUUID().getLeastSignificantBits()+attempt*92821L);int base=far?Math.max(1500,AgriConfig.MAX_SCAN_RANGE.get()+500):1000;boolean done=false;for(String key:keys){for(int i=0;i<8;i++){int radius=base+(i*250);double angle=(attempt*2.399963229728653)+(i*1.618)+random.nextDouble()*.4;BlockPos probe=origin.offset((int)(Math.cos(angle)*radius),0,(int)(Math.sin(angle)*radius));try{BlockPos found=probe; if(!level.registryAccess().registryOrThrow(Registries.BIOME).getKey(level.getBiome(found).value()).getPath().contains(key))continue; BlockPos surface=level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,found);if(!level.registryAccess().registryOrThrow(Registries.BIOME).getKey(level.getBiome(surface).value()).getPath().contains(key))continue;BlockPos safe=safeLanding(level,surface);if(safe==null)continue;status(pl,"Teleporting...");pl.teleportTo(safe.getX()+.5,safe.getY(),safe.getZ()+.5);status(pl,"Scanning surroundings...");scan(pl,64,null);result(pl,false,0,target,"Not here yet — target may grow in this biome",true,"biome",target);done=true;break;}catch(Throwable ignored){}}if(done)break;}if(!done)result(pl,false,0,target,"No verified safe landing found in a suitable biome. Try another attempt.",true,"biome",target);}
 static void teleportStructure(TeleportStructure p,NetworkEvent.Context c){ServerPlayer pl=c.getSender();if(pl==null)return;if(!allowed(pl)){result(pl,false,0,"","Teleporting is disabled by server config.",false,"","");return;}String id=p.tag.getString("structureId");ResourceLocation rid=ResourceLocation.tryParse(id);if(rid==null){message(pl,"Invalid structure id.",0xFF5555);return;}status(pl,"Searching structure...");int attempt=Math.max(0,Math.min(20,p.tag.getInt("attempt")));boolean far=p.tag.getBoolean("farJump");ServerLevel level=pl.serverLevel();BlockPos origin=pl.blockPosition();try{Structure structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(rid);if(structure==null){result(pl,false,0,id,"Unknown structure id.",false,"","");return;}BlockPos probe=origin.offset((far?1800:0)+(attempt*1100+1200),0,(attempt%2==0?1:-1)*(far?1800:700));var found=level.getChunkSource().getGenerator().findNearestMapStructure(level,net.minecraft.core.HolderSet.direct(level.registryAccess().registryOrThrow(Registries.STRUCTURE).getHolderOrThrow(net.minecraft.resources.ResourceKey.create(Registries.STRUCTURE,rid))),probe,100, false);if(found==null){result(pl,false,0,id,"No matching structure located nearby; try another attempt.",true,"structure",id);return;}BlockPos safe=safeLanding(level,found.getFirst());if(safe==null){result(pl,false,0,id,"Structure found but no safe landing nearby.",true,"structure",id);return;}status(pl,"Loading area...");pl.teleportTo(safe.getX()+.5,safe.getY(),safe.getZ()+.5);status(pl,"Scanning surroundings...");scan(pl,64,null);result(pl,false,0,id,"Arrived near "+pretty(rid.getPath())+"; inspect the area for the target.",true,"structure",id);}catch(Throwable ex){result(pl,false,0,id,"Could not locate this structure safely.",true,"structure",id);}}
 static void teleportSource(TeleportSource p,NetworkEvent.Context c){
  ServerPlayer pl=c.getSender();if(pl==null)return;
  if(!allowed(pl)){result(pl,false,0,"","Teleporting is disabled by server config.",false,"","");return;}
  String kind=p.tag.getString("sourceKind"),ref=p.tag.getString("refId"),target=p.tag.getString("targetId");
  if(kind.length()>40||ref.length()>256||target.length()>256){
    result(pl,false,0,target,"Invalid source request.",false,"","");
    return;
  }
  // Chest / archaeology sources are loot-table ids, NOT structure registry ids.
  // Map well-known vanilla tables to the structure that actually generates them;
  // refuse anything we cannot map instead of feeding a loot-table id into findNearestMapStructure.
  if(kind.equals("chest")||kind.equals("archaeology")){
    String structureId=lootTableToStructure(ref);
    if(structureId==null){
      result(pl,false,0,target.isEmpty()?ref:target,
        "This loot source cannot be located as a structure (loot-table id is not a structure id). Open the Treasures tab and search the matching structure instead.",
        true,"structure",ref);
      return;
    }
    CompoundTag fake=new CompoundTag();
    fake.putString("structureId",structureId);
    fake.putBoolean("farJump",p.tag.getBoolean("farJump"));
    fake.putInt("attempt",p.tag.getInt("attempt"));
    teleportStructure(new TeleportStructure(fake),c);
    return;
  }
  if(kind.equals("block")||kind.equals("plant")){
    CompoundTag fake=new CompoundTag();
    fake.putString("targetId",target);
    fake.putBoolean("farJump",p.tag.getBoolean("farJump"));
    fake.putInt("attempt",p.tag.getInt("attempt"));
    teleportBiome(new TeleportBiome(fake),c);
    return;
  }
  if(kind.equals("nearby")){
    CompoundTag fake=new CompoundTag();
    fake.putString("blockId",target.isEmpty()?ref:target);
    teleportNearby(new TeleportNearby(fake),c);
    return;
  }
  result(pl,false,0,target,"This source type cannot be verified safely from current world data; try a biome or structure search.",true,kind,ref);
}
 private static String lootTableToStructure(String ref){
  if(ref==null||ref.isEmpty())return null;
  String id=ref.toLowerCase(Locale.ROOT);
  // Strip optional minecraft: and normalize common chest/archaeology table paths
  if(id.startsWith("minecraft:"))id=id.substring("minecraft:".length());
  // Direct structure-shaped ids that some indexes already emit
  if(id.equals("buried_treasure")||id.equals("shipwreck")||id.equals("ruined_portal")
     ||id.equals("mineshaft")||id.equals("desert_pyramid")||id.equals("jungle_pyramid")
     ||id.equals("igloo")||id.equals("swamp_hut")||id.equals("pillager_outpost")
     ||id.equals("mansion")||id.equals("monument")||id.equals("fortress")
     ||id.equals("bastion_remnant")||id.equals("ancient_city")||id.equals("trail_ruins")
     ||id.equals("stronghold")||id.equals("end_city")||id.equals("village")){
    return "minecraft:"+id;
  }
  // Loot-table family → structure
  if(id.contains("buried_treasure"))return "minecraft:buried_treasure";
  if(id.contains("shipwreck"))return "minecraft:shipwreck";
  if(id.contains("ruined_portal"))return "minecraft:ruined_portal";
  if(id.contains("abandoned_mineshaft")||id.contains("mineshaft"))return "minecraft:mineshaft";
  if(id.contains("desert_pyramid"))return "minecraft:desert_pyramid";
  if(id.contains("jungle_temple")||id.contains("jungle_pyramid"))return "minecraft:jungle_pyramid";
  if(id.contains("igloo"))return "minecraft:igloo";
  if(id.contains("woodland_mansion")||id.equals("chests/woodland_mansion"))return "minecraft:mansion";
  if(id.contains("pillager_outpost"))return "minecraft:pillager_outpost";
  if(id.contains("bastion"))return "minecraft:bastion_remnant";
  if(id.contains("ancient_city"))return "minecraft:ancient_city";
  if(id.contains("stronghold"))return "minecraft:stronghold";
  if(id.contains("end_city")||id.contains("endcity"))return "minecraft:end_city";
  if(id.contains("monument")||id.contains("underwater_ruin"))return "minecraft:monument";
  if(id.contains("trail_ruins")||id.contains("archaeology/trail_ruins"))return "minecraft:trail_ruins";
  if(id.contains("village"))return "minecraft:village";
  if(id.contains("nether_bridge")||id.contains("fortress"))return "minecraft:fortress";
  if(id.contains("swamp_hut")||id.contains("witch"))return "minecraft:swamp_hut";
  // Unknown loot table — do not pretend it is a structure
  return null;
}
 static void cancel(CancelSearch p,NetworkEvent.Context c){ServerPlayer pl=c.getSender();if(pl!=null)message(pl,"Cancellation noted. Server searches run to completion on the game thread and cannot be interrupted mid-step; the client overlay has been cleared.",0xFFFF55);}
 private static void status(ServerPlayer p,String stage){CompoundTag n=new CompoundTag();n.putString("stage",stage);Network.send(p,new Status(n));}
 private static void result(ServerPlayer p,boolean found,int count,String id,String banner,boolean retry,String kind,String ref){CompoundTag n=new CompoundTag();n.putBoolean("found",found);n.putInt("count",count);n.putString("targetId",id==null?"":id);n.putString("banner",banner);n.putBoolean("canRetry",retry);n.putString("retryKind",kind);n.putString("retryRef",ref);Network.send(p,new TeleportResult(n));}
 private static BlockPos safeLanding(ServerLevel level,BlockPos around){
  // Anchor to a sensible surface first so we are not limited to ±3 around an underground
  // structure origin or a floating vegetation block.
  BlockPos surface=level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,around);
  BlockPos[] anchors=new BlockPos[]{surface, around};
  for(BlockPos anchor:anchors){
    // r=0 first (exact column), then spiral out to radius 12
    for(int r=0;r<=12;r++){
      for(int dx=-r;dx<=r;dx++){
        for(int dz=-r;dz<=r;dz++){
          if(r>0 && Math.max(Math.abs(dx),Math.abs(dz))!=r)continue;
          // Prefer surface-relative Y; allow a small vertical search if the column is awkward
          for(int dy=-2;dy<=4;dy++){
            BlockPos feet=anchor.offset(dx,dy,dz);
            if(!level.hasChunkAt(feet))continue;
            BlockState ground=level.getBlockState(feet.below());
            BlockState atFeet=level.getBlockState(feet);
            BlockState atHead=level.getBlockState(feet.above());
            // Must stand on something solid / full-ish; feet and head must be clear of collision
            if(!ground.isSolid() && ground.getCollisionShape(level,feet.below()).isEmpty())continue;
            if(!atFeet.getCollisionShape(level,feet).isEmpty())continue;
            if(!atHead.getCollisionShape(level,feet.above()).isEmpty())continue;
            // Fluids and known hazards (same list as before — do not weaken)
            if(!level.getFluidState(feet).isEmpty())continue;
            if(!level.getFluidState(feet.above()).isEmpty())continue;
            if(atFeet.is(Blocks.MAGMA_BLOCK)||atFeet.is(Blocks.CACTUS)||atFeet.is(Blocks.FIRE)||atFeet.is(Blocks.SOUL_FIRE)||atFeet.is(Blocks.POWDER_SNOW))continue;
            if(ground.is(Blocks.MAGMA_BLOCK)||ground.is(Blocks.CACTUS))continue;
            return feet;
          }
        }
      }
    }
  }
  return null;
}
}
