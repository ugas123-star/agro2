package com.ben.agrifinder;

import com.ben.agrifinder.net.Network;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

@Mod(AgriFinderMod.MODID)
public final class AgriFinderMod {
 public static final String MODID="agrifinder";
 public static final DeferredRegister<Item> ITEMS=DeferredRegister.create(ForgeRegistries.ITEMS,MODID);
 public static final RegistryObject<Item> DEVICE=ITEMS.register("agrifinder",()->new Item(new Item.Properties().stacksTo(1)) {
  @Override public net.minecraft.world.InteractionResultHolder<ItemStack> use(net.minecraft.world.level.Level level, net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand) {
   ItemStack stack=player.getItemInHand(hand);
   if(level.isClientSide) try { Class<?> c=Class.forName("com.ben.agrifinder.client.ClientHooks"); c.getMethod("openScreen").invoke(null); } catch(Throwable ignored) { }
   return net.minecraft.world.InteractionResultHolder.sidedSuccess(stack,level.isClientSide);
  }
 });
 public static final DeferredRegister<CreativeModeTab> TABS=DeferredRegister.create(Registries.CREATIVE_MODE_TAB,MODID);
 public static final RegistryObject<CreativeModeTab> TAB=TABS.register("main",()->CreativeModeTab.builder()
  .title(Component.translatable("itemGroup.agrifinder"))
  .icon(()->new ItemStack(DEVICE.get()))
  .displayItems((params,output)->output.accept(DEVICE.get()))
  .build());
 public AgriFinderMod(){ IEventBus bus=FMLJavaModLoadingContext.get().getModEventBus(); ITEMS.register(bus); TABS.register(bus); ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON,AgriConfig.SPEC); Network.register(); }
}
