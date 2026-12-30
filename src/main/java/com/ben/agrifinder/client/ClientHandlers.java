package com.ben.agrifinder.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;

/**
 * S2C entry points. Worker A's packet handlers must call these static methods
 * (on the client main thread, e.g. via {@code ctx.enqueueWork}) with the
 * decoded {@link CompoundTag} payload:
 *
 * <ul>
 *   <li>{@link #onNearby(CompoundTag)}        -- NearbyResult</li>
 *   <li>{@link #onSources(CompoundTag)}       -- SourcesResult</li>
 *   <li>{@link #onTreasures(CompoundTag)}     -- TreasuresResult</li>
 *   <li>{@link #onStatus(CompoundTag)}        -- StatusUpdate</li>
 *   <li>{@link #onTeleportResult(CompoundTag)}-- TeleportResult</li>
 *   <li>{@link #onMessage(CompoundTag)}       -- Message</li>
 * </ul>
 */
public final class ClientHandlers {

    private ClientHandlers() {}

    public static void onNearby(CompoundTag tag) {
        if (tag == null) return;
        ClientState.nearbyRange = tag.getInt("range");
        List<ClientState.NearbyEntry> out = new ArrayList<>();
        ListTag entries = tag.getList("entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag e = entries.getCompound(i);
            String id = e.getString("id");
            if (id.isEmpty()) continue;
            out.add(new ClientState.NearbyEntry(
                    id,
                    e.getInt("count"),
                    number(e, "dist"),
                    e.getInt("x"), e.getInt("y"), e.getInt("z")));
        }
        ClientState.nearby = out;
        ClientState.nearbyUpdatedAt = System.currentTimeMillis();
    }

    public static void onSources(CompoundTag tag) {
        if (tag == null) return;
        String targetId = tag.getString("targetId");
        // Ignore stale replies for a target the player has already moved away from,
        // unless we have nothing selected yet.
        if (!targetId.isEmpty() && !ClientState.sourcesTargetId.isEmpty()
                && !targetId.equals(ClientState.sourcesTargetId)) {
            return;
        }
        ClientState.sourcesTargetId = targetId;
        ClientState.sourcesGrowsWild = tag.getBoolean("growsWild");
        ClientState.sourcesBiomes = stringList(tag, "biomes");
        ClientState.sourcesSeasons = stringList(tag, "seasons");
        ClientState.sourcesNote = tag.getString("note");
        List<ClientState.SourceEntry> out = new ArrayList<>();
        ListTag sources = tag.getList("sources", Tag.TAG_COMPOUND);
        for (int i = 0; i < sources.size(); i++) {
            CompoundTag s = sources.getCompound(i);
            out.add(new ClientState.SourceEntry(
                    s.getString("kind"),
                    s.getString("label"),
                    s.getString("refId"),
                    number(s, "chance"),
                    s.getString("detail")));
        }
        ClientState.sources = out;
        ClientState.sourcesLoaded = true;
    }

    public static void onTreasures(CompoundTag tag) {
        if (tag == null) return;
        List<ClientState.TreasureEntry> out = new ArrayList<>();
        ListTag entries = tag.getList("entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag e = entries.getCompound(i);
            String id = e.getString("id");
            if (id.isEmpty()) continue;
            out.add(new ClientState.TreasureEntry(
                    id,
                    e.getString("name"),
                    e.getString("category"),
                    e.getString("mod"),
                    e.getString("iconItem"),
                    number(e, "dist"),
                    e.getString("dir")));
        }
        ClientState.treasures = out;
        ClientState.treasuresUpdatedAt = System.currentTimeMillis();
    }

    public static void onStatus(CompoundTag tag) {
        if (tag == null) return;
        String stage = tag.getString("stage");
        if (!ClientState.searching) {
            ClientState.beginSearch(stage);
        } else if (!stage.isEmpty()) {
            ClientState.searchStage = stage;
        }
    }

    public static void onTeleportResult(CompoundTag tag) {
        if (tag == null) return;
        boolean found = tag.getBoolean("found");
        int count = tag.getInt("count");
        String targetId = tag.getString("targetId");
        String banner = tag.getString("banner");

        ClientState.endSearch();
        ClientState.bannerFound = found;
        ClientState.bannerCanRetry = tag.getBoolean("canRetry");
        ClientState.retryKind = tag.getString("retryKind");
        ClientState.retryRef = tag.getString("retryRef");
        if (!targetId.isEmpty()) ClientState.pinnedTargetId = targetId;

        if (banner.isEmpty()) {
            banner = found
                    ? (count > 0 ? "Target found nearby (" + count + ")" : "Target found")
                    : "Target not here yet";
        }
        ClientState.banner = banner;

        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            // Arrival whoosh either way; pleasant chime only when found.
            player.playSound(SoundEvents.ENDERMAN_TELEPORT, 0.35F, 1.1F);
            if (found) {
                player.playSound(SoundEvents.NOTE_BLOCK_CHIME.value(), 0.6F, 1.4F);
            }
        }

        // Refresh the nearby list so the pinned target row reflects the new area.
        ClientNet.requestNearby(ClientPrefs.range);
    }

    public static void onMessage(CompoundTag tag) {
        if (tag == null) return;
        String text = tag.getString("text");
        if (text.isEmpty()) return;
        int color = 0xFFFFFF;
        Tag colorTag = tag.get("color");
        if (colorTag instanceof StringTag) {
            color = parseColor(colorTag.getAsString(), color);
        } else if (colorTag != null) {
            // Numeric tag (int/long/etc.): getInt coerces.
            color = tag.getInt("color");
            if ((color & 0xFF000000) == 0 && color > 0xFFFFFF) color &= 0xFFFFFF;
        }
        ClientState.message = text;
        ClientState.messageColor = color & 0xFFFFFF;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && Minecraft.getInstance().screen == null) {
            int rgb = ClientState.messageColor;
            player.displayClientMessage(
                    Component.literal(text).withStyle(s -> s.withColor(rgb)), false);
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Reads a numeric field whether the server sent int, long, float or double. */
    private static double number(CompoundTag tag, String key) {
        Tag t = tag.get(key);
        if (t == null) return 0.0;
        return switch (t.getId()) {
            case Tag.TAG_DOUBLE -> tag.getDouble(key);
            case Tag.TAG_FLOAT -> tag.getFloat(key);
            case Tag.TAG_LONG -> tag.getLong(key);
            default -> tag.getInt(key);
        };
    }

    private static List<String> stringList(CompoundTag tag, String key) {
        List<String> out = new ArrayList<>();
        ListTag list = tag.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            String s = list.getString(i);
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private static int parseColor(String s, int fallback) {
        if (s == null || s.isBlank()) return fallback;
        String v = s.trim();
        try {
            if (v.startsWith("#")) return Integer.parseInt(v.substring(1), 16) & 0xFFFFFF;
            if (v.startsWith("0x") || v.startsWith("0X")) return Integer.parseInt(v.substring(2), 16) & 0xFFFFFF;
            return switch (v.toLowerCase()) {
                case "red" -> 0xFF5555;
                case "green" -> 0x55FF55;
                case "yellow" -> 0xFFFF55;
                case "gold", "orange" -> 0xFFAA00;
                case "aqua", "cyan" -> 0x55FFFF;
                case "blue" -> 0x5555FF;
                case "purple", "light_purple" -> 0xFF55FF;
                case "gray", "grey" -> 0xAAAAAA;
                case "white" -> 0xFFFFFF;
                default -> Integer.parseInt(v) & 0xFFFFFF;
            };
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
