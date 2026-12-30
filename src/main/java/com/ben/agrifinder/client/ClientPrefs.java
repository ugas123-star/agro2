package com.ben.agrifinder.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Fail-safe JSON persistence for client preferences in the config directory:
 * {@code config/agrifinder-client.json}. Any IO/parse problem falls back to
 * defaults and never crashes the client.
 */
public final class ClientPrefs {

    public static final Set<String> favorites = new LinkedHashSet<>();
    public static String tab = "nearby";          // nearby | catalog | treasures | items
    public static String category = "All";
    public static String modFilter = "All";
    public static String season = "Any";          // Any | Spring | Summer | Fall | Winter | Now
    public static boolean wildOnly = false;
    public static boolean favoritesOnly = false;
    public static int range = 0;                  // 0 = Auto

    private static boolean loaded = false;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private ClientPrefs() {}

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("agrifinder-client.json");
    }

    public static synchronized void load() {
        if (loaded) return;
        loaded = true;
        try {
            Path p = file();
            if (!Files.exists(p)) return;
            String text = Files.readString(p, StandardCharsets.UTF_8);
            JsonElement el = JsonParser.parseString(text);
            if (el == null || !el.isJsonObject()) return;
            JsonObject o = el.getAsJsonObject();
            favorites.clear();
            if (o.has("favorites") && o.get("favorites").isJsonArray()) {
                JsonArray arr = o.getAsJsonArray("favorites");
                for (JsonElement e : arr) {
                    if (e.isJsonPrimitive()) favorites.add(e.getAsString());
                }
            }
            tab = str(o, "tab", tab);
            category = str(o, "category", category);
            modFilter = str(o, "modFilter", modFilter);
            season = str(o, "season", season);
            wildOnly = bool(o, "wildOnly", wildOnly);
            favoritesOnly = bool(o, "favoritesOnly", favoritesOnly);
            if (o.has("range") && o.get("range").isJsonPrimitive()) {
                range = o.get("range").getAsInt();
            }
        } catch (Throwable ignored) {
            // Corrupt prefs must never break the client; defaults stay.
        }
    }

    public static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            JsonArray arr = new JsonArray();
            for (String f : favorites) arr.add(f);
            o.add("favorites", arr);
            o.addProperty("tab", tab);
            o.addProperty("category", category);
            o.addProperty("modFilter", modFilter);
            o.addProperty("season", season);
            o.addProperty("wildOnly", wildOnly);
            o.addProperty("favoritesOnly", favoritesOnly);
            o.addProperty("range", range);
            Path p = file();
            if (p.getParent() != null) Files.createDirectories(p.getParent());
            Files.writeString(p, GSON.toJson(o), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            // Non-fatal.
        }
    }

    public static boolean isFavorite(String id) {
        load();
        return id != null && favorites.contains(id);
    }

    /** @return true if now favorited. */
    public static boolean toggleFavorite(String id) {
        load();
        if (id == null || id.isEmpty()) return false;
        boolean now;
        if (favorites.contains(id)) {
            favorites.remove(id);
            now = false;
        } else {
            favorites.add(id);
            now = true;
        }
        save();
        return now;
    }

    private static String str(JsonObject o, String key, String fallback) {
        try {
            if (o.has(key) && o.get(key).isJsonPrimitive()) return o.get(key).getAsString();
        } catch (Throwable ignored) {}
        return fallback;
    }

    private static boolean bool(JsonObject o, String key, boolean fallback) {
        try {
            if (o.has(key) && o.get(key).isJsonPrimitive()) return o.get(key).getAsBoolean();
        } catch (Throwable ignored) {}
        return fallback;
    }
}
