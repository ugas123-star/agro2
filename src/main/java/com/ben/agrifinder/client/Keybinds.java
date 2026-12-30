package com.ben.agrifinder.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * Rebindable "Open AgriFinder" key, default G. Pressing it with no screen open
 * opens the device; pressing it while the device is open closes it (handled in
 * {@link AgriFinderScreen#keyPressed} so typing in search is respected).
 */
public final class Keybinds {

    public static final KeyMapping OPEN = new KeyMapping(
            "key.agrifinder.open",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G,
            "key.categories.agrifinder");

    private Keybinds() {}

    @Mod.EventBusSubscriber(modid = "agrifinder", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModBus {
        private ModBus() {}

        @SubscribeEvent
        public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
            event.register(OPEN);
        }
    }

    @Mod.EventBusSubscriber(modid = "agrifinder", bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class ForgeBus {
        private ForgeBus() {}

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;
            while (OPEN.consumeClick()) {
                if (mc.screen == null) {
                    ClientHooks.openScreen();
                }
                // If our screen is open, keyPressed handles closing (search-aware).
            }
        }
    }
}
