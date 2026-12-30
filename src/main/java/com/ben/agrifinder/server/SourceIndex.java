package com.ben.agrifinder.server;

import com.ben.agrifinder.AgriFinderMod;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Best-effort loot-table index. Datapack loading is authoritative: an unreadable resource
 * is skipped and must never make AgriFinder fail the reload. Some mods (notably KubeJS)
 * expose generated Resource implementations whose backing bytes may be unavailable.
 */
@Mod.EventBusSubscriber(modid = AgriFinderMod.MODID)
public final class SourceIndex {
    public record LootSource(String kind, String label, String refId, double chance, String detail) {}

    private record Index(Map<String, List<LootSource>> byItem, Map<String, Set<String>> byTable) {}

    private static volatile Map<String, List<LootSource>> byItem = Map.of();
    private static volatile Map<String, Set<String>> byTable = Map.of();
    private static volatile long generation;

    private SourceIndex() {}

    @SubscribeEvent
    public static void onReload(AddReloadListenerEvent event) {
        event.addListener(new SimplePreparableReloadListener<Index>() {
            @Override
            protected Index prepare(ResourceManager manager, ProfilerFiller profiler) {
                // Build an isolated snapshot. Any unexpected failure returns an empty snapshot;
                // no exception from this optional index should abort Minecraft's datapack reload.
                try {
                    return buildIndex(manager);
                } catch (RuntimeException | LinkageError ignored) {
                    return new Index(byItem, byTable);
                }
            }

            @Override
            protected void apply(Index index, ResourceManager manager, ProfilerFiller profiler) {
                if (index == null) return;
                byItem = index.byItem();
                byTable = index.byTable();
                generation++;
            }
        });
    }

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        // Normally the reload listener has already built the index. This fallback is also
        // isolated: a failed best-effort index must not interfere with server startup.
        try {
            Index index = buildIndex(event.getServer().getResourceManager());
            byItem = index.byItem();
            byTable = index.byTable();
            generation++;
        } catch (RuntimeException | LinkageError ignored) {
            // Preserve the currently published snapshot.
        }
    }

    private static Index buildIndex(ResourceManager manager) {
        Map<String, List<LootSource>> itemMap = new HashMap<>();
        Map<String, Set<String>> tableItems = new HashMap<>();

        try {
            manager.listResources("loot_tables", file -> file.getPath().endsWith(".json"))
                .forEach((file, resource) -> {
                    // One hostile/broken datapack resource must not prevent indexing others.
                    try {
                        if (shouldSkipResource(resource)) return;
                        String path = file.getPath();
                        String prefix = "loot_tables/";
                        if (!path.startsWith(prefix) || !path.endsWith(".json")) return;
                        String relative = path.substring(prefix.length(), path.length() - 5);
                        String tableId = new ResourceLocation(file.getNamespace(), relative).toString();
                        Set<String> items = readItems(resource);
                        if (items == null) return; // unreadable/generated resource: skip it
                        tableItems.put(tableId, items);
                    } catch (RuntimeException | LinkageError ignored) {
                        // Parsing, resource metadata, and mod-provided Resource failures are optional.
                    }
                });
        } catch (RuntimeException | LinkageError ignored) {
            // If listing itself is broken, publish only the safe fallback trade hints below.
        }

        for (Map.Entry<String, Set<String>> entry : tableItems.entrySet()) {
            String table = entry.getKey();
            String kind = classify(table);
            if (kind == null) continue;
            String label = label(table, kind);
            for (String item : entry.getValue()) {
                itemMap.computeIfAbsent(item, ignored -> new ArrayList<>()).add(
                    new LootSource(kind, label, table, estimateChance(table),
                        "Datapack loot table; estimated presence chance, not exact roll probability."));
            }
        }

        // Minimal placeholder hints retained from the previous checkpoint.
        addTrade(itemMap, "minecraft:emerald", "Villager trades", "minecraft:farmer",
            "Vanilla farmer trades; offer/level dependent.");
        addTrade(itemMap, "minecraft:emerald", "Villager trades", "minecraft:librarian",
            "Vanilla librarian trades; offer/level dependent.");

        Map<String, List<LootSource>> frozenItems = new HashMap<>();
        itemMap.forEach((id, sources) -> {
            sources.sort(Comparator.comparing(LootSource::kind).thenComparing(LootSource::label));
            frozenItems.put(id, List.copyOf(sources));
        });
        Map<String, Set<String>> frozenTables = new HashMap<>();
        tableItems.forEach((id, items) -> frozenTables.put(id, Set.copyOf(items)));
        return new Index(Map.copyOf(frozenItems), Map.copyOf(frozenTables));
    }

    private static boolean shouldSkipResource(Resource resource) {
        if (resource == null) return true;
        // KubeJS/other mods may provide generated resources backed by transient data.
        // Class-name detection is only a conservative fast path; unreadable resources are
        // independently caught in readItems().
        String className = resource.getClass().getName().toLowerCase(Locale.ROOT);
        return className.contains("kubejs") || className.contains("generateddata")
            || className.contains("generated_data");
    }

    /** Returns null for an unreadable resource, or a set (possibly empty) for valid JSON. */
    private static Set<String> readItems(Resource resource) {
        try (InputStream input = resource.open()) {
            if (input == null) return null;
            String json = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) return null;
            Set<String> items = new HashSet<>();
            walkLoot(parsed, items);
            return items;
        } catch (RuntimeException | java.io.IOException | LinkageError ignored) {
            // Includes the KubeJS GeneratedData null-buffer NPE seen in the supplied log.
            return null;
        }
    }

    private static void addTrade(Map<String, List<LootSource>> map, String item, String label,
                                 String ref, String detail) {
        map.computeIfAbsent(item, ignored -> new ArrayList<>())
            .add(new LootSource("villager", label, ref, 0.0, detail));
    }

    private static void walkLoot(JsonElement element, Set<String> output) {
        if (element == null || element.isJsonNull()) return;
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) walkLoot(child, output);
            return;
        }
        if (!element.isJsonObject()) return;
        JsonObject object = element.getAsJsonObject();
        if (object.has("name") && object.get("name").isJsonPrimitive()) {
            try {
                String name = object.get("name").getAsString();
                if (name.contains(":")) output.add(name);
            } catch (RuntimeException ignored) {
                // Ignore malformed item entries in otherwise parseable JSON.
            }
        }
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            JsonElement value = entry.getValue();
            if (value.isJsonObject() || value.isJsonArray()) walkLoot(value, output);
        }
    }

    private static String classify(String id) {
        String path = id.toLowerCase(Locale.ROOT);
        if (path.contains("gameplay/fishing") || path.contains("fishing/")) return "fishing";
        if (path.contains("archaeology") || path.contains("suspicious")) return "archaeology";
        if (path.contains("entities/") || path.contains("entity/")) return "mob";
        if (path.contains("chests/") || path.contains("chest/")) return "chest";
        return null;
    }

    private static String label(String id, String kind) {
        String value = id.replace("minecraft:chests/", "").replace("minecraft:entities/", "")
            .replace("minecraft:gameplay/", "").replace("minecraft:fishing/", "").replace('_', ' ');
        return switch (kind) {
            case "chest" -> "Chest: " + title(value);
            case "mob" -> "Mob drop: " + title(value);
            case "fishing" -> "Fishing: " + title(value);
            case "archaeology" -> "Archaeology: " + title(value);
            default -> title(value);
        };
    }

    private static String title(String value) {
        String[] words = value.split("[ /]");
        StringBuilder result = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) continue;
            if (result.length() > 0) result.append(' ');
            result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return result.toString();
    }

    private static double estimateChance(String table) {
        if (table.contains("entities/")) return .25;
        if (table.contains("fishing")) return .1;
        if (table.contains("chests/")) return .15;
        if (table.contains("archaeology")) return .1;
        return 0;
    }

    public static List<LootSource> sources(String itemId) { return byItem.getOrDefault(itemId, List.of()); }
    public static Set<String> itemsForTable(String table) { return byTable.getOrDefault(table, Set.of()); }
    public static long generation() { return generation; }
    public static boolean hasLootTable(String table) { return byTable.containsKey(table); }
    public static boolean targetInLootTable(String table, String item) { return byTable.getOrDefault(table, Set.of()).contains(item); }

    public static String mobEntityFromTable(String table) {
        int index = table.indexOf("entities/");
        return index >= 0 ? table.substring(index + 9) : table;
    }

    public static boolean isLikelyPlant(String id) {
        String value = id.toLowerCase(Locale.ROOT);
        return value.contains("carrot") || value.contains("potato") || value.contains("wheat")
            || value.contains("crop") || value.contains("seed") || value.contains("berry")
            || value.contains("flower") || value.contains("mushroom") || value.contains("sapling")
            || value.contains("fruit") || value.contains("leaves") || value.contains("plant");
    }
}
