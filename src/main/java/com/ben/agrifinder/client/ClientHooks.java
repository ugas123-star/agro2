package com.ben.agrifinder.client;

import net.minecraft.client.Minecraft;

/**
 * Entry points other code (item use, keybind, server "open" packet) can call
 * without knowing about the screen class.
 */
public final class ClientHooks {

    private ClientHooks() {}

    /** Opens the AgriFinder screen, or refreshes it if already open. */
    public static void openScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        ClientPrefs.load();
        if (mc.screen instanceof AgriFinderScreen screen) {
            screen.refresh();
        } else {
            mc.setScreen(new AgriFinderScreen());
        }
    }

    /** Opens the screen with a specific target selected (catalog/item id). */
    public static void focusTarget(String id) {
        if (id == null || id.isEmpty()) {
            openScreen();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        ClientPrefs.load();
        if (mc.screen instanceof AgriFinderScreen screen) {
            screen.focusTarget(id);
        } else {
            AgriFinderScreen screen = new AgriFinderScreen();
            mc.setScreen(screen);
            screen.focusTarget(id);
        }
    }
}
