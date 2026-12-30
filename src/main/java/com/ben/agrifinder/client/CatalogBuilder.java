package com.ben.agrifinder.client;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.block.ChorusPlantBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.FungusBlock;
import net.minecraft.world.level.block.KelpBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.WaterlilyBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.RootsBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TallFlowerBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Client-side auto-discovery of plants from the block registry using class,
 * tag and name heuristics, so plants from any installed farming/nature mod
 * show up without hard-coded lists. Also builds the searchable item list.
 *
 * Categories: Crops / Fruit Trees / Trees / Flowers &amp; Herbs / Mushrooms /
 * Berries / Other.
 */
public final class CatalogBuilder {

    public static final String CAT_CROPS = "Crops";
    public static final String CAT_FRUIT_TREES = "Fruit Trees";
    public static final String CAT_TREES = "Trees";
    public static final String CAT_FLOWERS = "Flowers & Herbs";
    public static final String CAT_MUSHROOMS = "Mushrooms";
    public static final String CAT_BERRIES = "Berries";
    public static final String CAT_OTHER = "Other";

    public static final List<String> CATEGORIES = List.of(
            CAT_CROPS, CAT_FRUIT_TREES, CAT_TREES, CAT_FLOWERS,
            CAT_MUSHROOMS, CAT_BERRIES, CAT_OTHER);

    public static final List<String> SEASONS = List.of("Spring", "Summer", "Fall", "Winter");

    public record CatalogEntry(String id, String name, String category, String mod,
                               ItemStack icon, Rarity rarity, boolean growsWild,
                               Set<String> seasons) {}

    public record ItemEntry(String id, String name, String mod, ItemStack icon, Rarity rarity) {}

    private static List<CatalogEntry> catalogCache = null;
    private static List<ItemEntry> itemCache = null;

    private CatalogBuilder() {}

    // ------------------------------------------------------------- catalog

    public static synchronized List<CatalogEntry> catalog() {
        if (catalogCache != null) return catalogCache;
        List<CatalogEntry> out = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
            if (id == null) continue;
            String path = id.getPath();
            if (isExcluded(path)) continue;
            String category = categorize(block, path);
            if (category == null) continue;
            ItemStack icon = iconFor(block, id);
            out.add(new CatalogEntry(
                    id.toString(),
                    displayName(block.getName().getString(), path),
                    category,
                    id.getNamespace(),
                    icon,
                    icon.getRarity(),
                    growsWildHeuristic(path),
                    seasonsHeuristic(path)));
        }
        out.sort(Comparator.comparing(CatalogEntry::name, String.CASE_INSENSITIVE_ORDER));
        catalogCache = out;
        return out;
    }

    public static synchronized List<ItemEntry> items() {
        if (itemCache != null) return itemCache;
        List<ItemEntry> out = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (id == null) continue;
            ItemStack stack = new ItemStack(item);
            out.add(new ItemEntry(
                    id.toString(),
                    displayName(stack.getHoverName().getString(), id.getPath()),
                    id.getNamespace(),
                    stack,
                    stack.getRarity()));
        }
        out.sort(Comparator.comparing(ItemEntry::name, String.CASE_INSENSITIVE_ORDER));
        itemCache = out;
        return out;
    }

    /** Distinct source mods present in the catalog, sorted, without "All". */
    public static List<String> catalogMods() {
        Set<String> mods = new TreeSet<>();
        for (CatalogEntry e : catalog()) mods.add(e.mod());
        return new ArrayList<>(mods);
    }

    public static CatalogEntry findCatalog(String id) {
        if (id == null) return null;
        for (CatalogEntry e : catalog()) if (e.id().equals(id)) return e;
        return null;
    }

    public static ItemEntry findItem(String id) {
        if (id == null) return null;
        for (ItemEntry e : items()) if (e.id().equals(id)) return e;
        return null;
    }

    /** Icon stack for any block/item id; falls back to a sapling. */
    public static ItemStack iconForId(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id == null ? "" : id);
        if (rl != null) {
            Item item = BuiltInRegistries.ITEM.get(rl);
            if (item != null && item != Items.AIR) return new ItemStack(item);
            Block block = BuiltInRegistries.BLOCK.get(rl);
            if (block != null) return iconFor(block, rl);
        }
        return new ItemStack(Items.OAK_SAPLING);
    }

    public static String nameForId(String id) {
        CatalogEntry c = findCatalog(id);
        if (c != null) return c.name();
        ItemEntry i = findItem(id);
        if (i != null) return i.name();
        ResourceLocation rl = ResourceLocation.tryParse(id == null ? "" : id);
        return rl == null ? String.valueOf(id) : prettify(rl.getPath());
    }

    public static int rarityColor(Rarity rarity) {
        if (rarity == null) return 0xFFFFFF;
        return switch (rarity) {
            case UNCOMMON -> 0xFFFF55;
            case RARE -> 0x55FFFF;
            case EPIC -> 0xFF55FF;
            default -> 0xFFFFFF;
        };
    }

    public static String prettify(String path) {
        if (path == null || path.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String part : path.split("_")) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) sb.append(part.substring(1));
        }
        return sb.toString();
    }

    // ----------------------------------------------------------- heuristics

    private static final String[] EXCLUDED = {
            "potted_", "farmland", "hay_block", "dried_kelp", "carved_pumpkin",
            "jack_o_lantern", "melon_stem", "pumpkin_stem", "attached_melon",
            "attached_pumpkin", "stripped_", "_planks", "_slab", "_stairs",
            "_fence", "_door", "_trapdoor", "_button", "_pressure_plate",
            "_sign", "_boat", "_bed", "flower_pot", "composter", "beehive",
            "bee_nest", "mushroom_stem", "mushroom_block", "_wood", "hyphae",
            "grass_block", "mycelium", "podzol", "dirt", "moss_block",
            "moss_carpet", "azalea_leaves", "flowering_azalea_leaves"
    };

    private static boolean isExcluded(String path) {
        if (path.equals("air") || path.equals("cave_air") || path.equals("void_air")) return true;
        for (String bad : EXCLUDED) if (path.contains(bad)) return true;
        return false;
    }

    private static final String[] FRUITS = {
            "apple", "cherry", "peach", "pear", "plum", "orange", "lemon", "lime",
            "mango", "banana", "avocado", "olive", "fig", "pomegranate", "apricot",
            "grapefruit", "coconut", "papaya", "kiwi", "persimmon", "quince",
            "almond", "walnut", "hazelnut", "pecan", "chestnut", "date_palm",
            "dragonfruit", "passionfruit", "starfruit", "breadfruit", "durian",
            "rambutan", "lychee", "guava", "tamarind", "mulberry", "elderberry"
    };

    private static final String[] BERRIES = {
            "berry", "berries", "strawberry", "raspberry", "blueberry",
            "blackberry", "cranberry", "gooseberry", "currant", "huckleberry",
            "boysenberry", "cloudberry", "snowberry", "glow_berry", "sweet_berry"
    };

    private static final String[] CROPS = {
            "wheat", "carrot", "potato", "beetroot", "melon", "pumpkin", "corn",
            "tomato", "onion", "garlic", "pepper", "cabbage", "lettuce", "rice",
            "soybean", "soy", "coffee", "tea", "cotton", "flax", "hemp", "oat",
            "barley", "rye", "squash", "cucumber", "eggplant", "aubergine",
            "zucchini", "bean", "pea", "peanut", "sunflower", "canola", "mustard",
            "ginger", "turmeric", "vanilla", "cocoa", "sugarcane", "sugar_cane",
            "bamboo", "cactus", "kelp", "seagrass", "seaweed", "algae", "nether_wart",
            "wart", "chorus", "amaranth", "quinoa", "millet", "sorghum", "cassava",
            "yam", "taro", "leek", "celery", "radish", "turnip", "parsnip",
            "artichoke", "asparagus", "broccoli", "cauliflower", "spinach", "kale",
            "pineapple", "grape", "hop", "tobacco", "saffron", "crop", "_crop"
    };

    private static final String[] FLOWERS_HERBS = {
            "flower", "tulip", "daisy", "rose", "orchid", "poppy", "dandelion",
            "sunflower", "lilac", "peony", "lavender", "herb", "mint", "basil",
            "rosemary", "thyme", "sage", "parsley", "cilantro", "dill", "fennel",
            "chamomile", "marigold", "violet", "iris", "lily", "lotus", "azalea",
            "fern", "grass", "clover", "nettle", "sagebrush", "allium", "cornflower",
            "bluet", "oxeye", "wither_rose", "torchflower", "pitcher", "spore_blossom",
            "glow_lichen", "lichen", "moss", "vine", "ivy", "kelp", "seagrass",
            "dead_bush", "bush", "shrub", "sprout", "root", "hanging_roots"
    };

    private static final String[] MUSHROOMS = {
            "mushroom", "fungus", "fungi", "toadstool", "morel", "chanterelle",
            "shiitake", "portobello", "truffle", "mycelium", "bracket"
    };

    private static final String[] TREE_WORDS = {
            "oak", "birch", "spruce", "jungle", "acacia", "dark_oak", "mangrove",
            "cherry", "pale_oak", "crimson", "warped", "pine", "fir", "cedar",
            "redwood", "willow", "maple", "mahogany", "teak", "eucalyptus",
            "baobab", "palm", "sequoia", "aspen", "poplar", "elm", "ash_tree",
            "beech", "hickory", "juniper", "cypress", "sycamore", "bamboo"
    };

    /** @return category, or null if this block is not a plant we catalog. */
    private static String categorize(Block block, String path) {
        if (path.contains("propagule")) return CAT_TREES;
        BlockState state = block.defaultBlockState();
        boolean fruit = containsAny(path, FRUITS);
        boolean berry = containsAny(path, BERRIES);
        boolean treePart = path.endsWith("_log") || path.endsWith("_stem")
                || path.endsWith("_leaves") || path.endsWith("_sapling")
                || path.contains("propagule");

        // Class-based detection first: most reliable across mods.
        if (block instanceof SweetBerryBushBlock) return CAT_BERRIES;
        if (block instanceof MushroomBlock || block instanceof FungusBlock) return CAT_MUSHROOMS;
        if (block instanceof CropBlock || block instanceof StemBlock
                || block instanceof CocoaBlock || block instanceof NetherWartBlock
                || block instanceof SugarCaneBlock || block instanceof CactusBlock
                || block instanceof KelpBlock || block instanceof ChorusPlantBlock
                || block instanceof ChorusFlowerBlock) {
            if (berry) return CAT_BERRIES;
            if (fruit && treePart) return CAT_FRUIT_TREES;
            return CAT_CROPS;
        }
        if (block instanceof SaplingBlock || block instanceof LeavesBlock) {
            return fruit ? CAT_FRUIT_TREES : CAT_TREES;
        }
        if (block instanceof FlowerBlock || block instanceof TallFlowerBlock
                || block instanceof WaterlilyBlock || block instanceof SeaPickleBlock
                || block instanceof RootsBlock) {
            return CAT_FLOWERS;
        }
        if (block instanceof VineBlock) return berry ? CAT_BERRIES : CAT_FLOWERS;
        if (block instanceof BushBlock) {
            if (berry) return CAT_BERRIES;
            if (containsAny(path, CROPS)) return CAT_CROPS;
            return CAT_FLOWERS;
        }

        // Tag-based detection.
        try {
            if (state.is(BlockTags.CROPS)) return berry ? CAT_BERRIES : CAT_CROPS;
            if (state.is(BlockTags.SAPLINGS) || state.is(BlockTags.LEAVES)
                    || state.is(BlockTags.LOGS)) {
                return fruit ? CAT_FRUIT_TREES : CAT_TREES;
            }
            if (state.is(BlockTags.FLOWERS) || state.is(BlockTags.SMALL_FLOWERS)
                    || state.is(BlockTags.TALL_FLOWERS)) {
                return CAT_FLOWERS;
            }
        } catch (Throwable ignored) {
            // Tag lookup can fail very early; name heuristics below still apply.
        }

        // Name-based detection for modded blocks with custom classes.
        if (berry && (path.contains("bush") || path.contains("vine")
                || path.contains("plant") || path.contains("crop"))) return CAT_BERRIES;
        if (containsAny(path, MUSHROOMS)) return CAT_MUSHROOMS;
        if (treePart) return fruit ? CAT_FRUIT_TREES : CAT_TREES;
        if (fruit && (path.contains("tree") || path.contains("leaves")
                || path.contains("sapling"))) return CAT_FRUIT_TREES;
        if (containsAny(path, CROPS) && looksLikePlant(path)) return CAT_CROPS;
        if (containsAny(path, FLOWERS_HERBS) && looksLikePlant(path)) return CAT_FLOWERS;
        if (containsAny(path, TREE_WORDS) && treePart) return CAT_TREES;
        if (path.endsWith("_plant") || path.endsWith("_crop")
                || path.endsWith("_bush") || path.endsWith("_vine")) {
            return berry ? CAT_BERRIES : CAT_OTHER;
        }
        return null;
    }

    private static boolean looksLikePlant(String path) {
        // Avoid cataloguing foods/products that merely share a crop name.
        String[] products = {"_block", "_ingot", "_nugget", "_dust", "_powder",
                "_oil", "_juice", "_pie", "_cake", "_soup", "_stew", "_bread",
                "_seeds", "_seed", "baked_", "cooked_", "dried_", "_bale"};
        for (String p : products) if (path.contains(p)) return false;
        return true;
    }

    private static boolean growsWildHeuristic(String path) {
        // Cultivated-only markers; everything else is assumed to occur naturally.
        // The server's SourcesResult.growsWild is authoritative once loaded.
        return !(path.contains("potted") || path.contains("cultivated")
                || path.contains("greenhouse") || path.contains("hybrid"));
    }

    /**
     * Best-effort season guess from the name only. Empty set = all year.
     * The server's SourcesResult.seasons is authoritative once loaded.
     */
    private static Set<String> seasonsHeuristic(String path) {
        Set<String> out = new LinkedHashSet<>();
        String p = path.toLowerCase(Locale.ROOT);
        if (p.contains("spring")) out.add("Spring");
        if (p.contains("summer")) out.add("Summer");
        if (p.contains("autumn") || p.contains("fall_") || p.endsWith("_fall")) out.add("Fall");
        if (p.contains("winter") || p.contains("snow") || p.contains("frost")
                || p.contains("ice_")) out.add("Winter");
        return out;
    }

    private static boolean containsAny(String path, String[] words) {
        for (String w : words) if (path.contains(w)) return true;
        return false;
    }

    private static ItemStack iconFor(Block block, ResourceLocation id) {
        Item asItem = block.asItem();
        if (asItem != null && asItem != Items.AIR) return new ItemStack(asItem);
        // Related item: same id, or stripped suffixes (e.g. wheat -> wheat item,
        // tomato_crop -> tomato).
        String[] candidates = {
                id.getPath(),
                stripSuffix(id.getPath(), "_crop"),
                stripSuffix(id.getPath(), "_plant"),
                stripSuffix(id.getPath(), "_bush"),
                stripSuffix(id.getPath(), "_block"),
                id.getPath() + "_seeds",
                id.getPath() + "_seed"
        };
        for (String c : candidates) {
            if (c == null || c.isEmpty()) continue;
            Item item = BuiltInRegistries.ITEM.get(
                    ResourceLocation.tryParse(id.getNamespace() + ":" + c));
            if (item != null && item != Items.AIR) return new ItemStack(item);
        }
        return new ItemStack(Items.OAK_SAPLING);
    }

    private static String stripSuffix(String s, String suffix) {
        return s.endsWith(suffix) ? s.substring(0, s.length() - suffix.length()) : s;
    }

    private static String displayName(String translated, String path) {
        if (translated == null || translated.isBlank()
                || translated.contains(".") && !translated.contains(" ")) {
            return prettify(path);
        }
        return translated;
    }
}
