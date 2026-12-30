package com.ben.agrifinder.client;

import com.ben.agrifinder.net.CancelSearch;
import com.ben.agrifinder.net.NearbyRequest;
import com.ben.agrifinder.net.Network;
import com.ben.agrifinder.net.SourcesRequest;
import com.ben.agrifinder.net.TeleportBiome;
import com.ben.agrifinder.net.TeleportNearby;
import com.ben.agrifinder.net.TeleportSource;
import com.ben.agrifinder.net.TeleportStructure;
import com.ben.agrifinder.net.TreasuresRequest;
import net.minecraft.nbt.CompoundTag;

/**
 * The ONLY place client code constructs network packets. If worker A's packet
 * API differs from the agreed contract, fixes are localized to this file.
 *
 * Contract: {@code Network.sendToServer(Object)} and packet classes in
 * {@code com.ben.agrifinder.net} each with a public constructor taking a
 * {@link CompoundTag} payload.
 */
public final class ClientNet {

    private ClientNet() {}

    private static void send(Object packet) {
        try {
            Network.sendToServer(packet);
        } catch (Throwable t) {
            ClientState.endSearch();
            ClientState.message = "Not connected to a world with AgriFinder.";
            ClientState.messageColor = 0xFFAA55;
        }
    }

    public static void requestNearby(int range) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("range", range);
        send(new NearbyRequest(tag));
    }

    /** kind is "plant" or "item". */
    public static void requestSources(String targetId, String kind) {
        if (targetId == null || targetId.isEmpty()) return;
        ClientState.clearSources(targetId);
        CompoundTag tag = new CompoundTag();
        tag.putString("targetId", targetId);
        tag.putString("kind", kind == null ? "item" : kind);
        send(new SourcesRequest(tag));
    }

    public static void requestTreasures() {
        send(new TreasuresRequest(new CompoundTag()));
    }

    public static void teleportNearby(String blockId) {
        if (blockId == null || blockId.isEmpty()) return;
        remember("nearby", blockId, blockId, "");
        ClientState.pinnedTargetId = blockId;
        ClientState.beginSearch("Teleporting nearby...");
        CompoundTag tag = new CompoundTag();
        tag.putString("blockId", blockId);
        send(new TeleportNearby(tag));
    }

    public static void teleportBiome(String targetId, boolean farJump, int attempt) {
        if (targetId == null || targetId.isEmpty()) return;
        remember("biome", targetId, targetId, "");
        ClientState.pinnedTargetId = targetId;
        ClientState.beginSearch(farJump ? "Searching another area..." : "Searching for a suitable biome...");
        CompoundTag tag = new CompoundTag();
        tag.putString("targetId", targetId);
        tag.putBoolean("farJump", farJump);
        tag.putInt("attempt", attempt);
        send(new TeleportBiome(tag));
    }

    public static void teleportStructure(String structureId, boolean farJump, int attempt) {
        if (structureId == null || structureId.isEmpty()) return;
        remember("structure", structureId, structureId, "");
        ClientState.pinnedTargetId = structureId;
        ClientState.beginSearch(farJump ? "Searching another area..." : "Locating structure...");
        CompoundTag tag = new CompoundTag();
        tag.putString("structureId", structureId);
        tag.putBoolean("farJump", farJump);
        tag.putInt("attempt", attempt);
        send(new TeleportStructure(tag));
    }

    public static void teleportSource(String sourceKind, String refId, String targetId,
                                      boolean farJump, int attempt) {
        if (refId == null || refId.isEmpty()) return;
        remember("source", targetId, refId, sourceKind);
        if (targetId != null && !targetId.isEmpty()) ClientState.pinnedTargetId = targetId;
        ClientState.beginSearch(farJump ? "Searching another area..." : "Searching for source...");
        CompoundTag tag = new CompoundTag();
        tag.putString("sourceKind", sourceKind == null ? "" : sourceKind);
        tag.putString("refId", refId);
        tag.putString("targetId", targetId == null ? "" : targetId);
        tag.putBoolean("farJump", farJump);
        tag.putInt("attempt", attempt);
        send(new TeleportSource(tag));
    }

    /**
     * "Search another area": replay the last teleport with farJump=true and a
     * bumped attempt counter. Falls back to the server-provided retry hint.
     */
    public static void searchAnotherArea() {
        int attempt = ++ClientState.teleportAttempt;
        String kind = ClientState.lastTeleportKind;
        if (kind == null || kind.isEmpty()) kind = ClientState.retryKind;
        String target = ClientState.lastTeleportTargetId;
        String ref = ClientState.lastTeleportRefId;
        if ((ref == null || ref.isEmpty()) && ClientState.retryRef != null) ref = ClientState.retryRef;
        if ((target == null || target.isEmpty())) target = ref;

        switch (kind == null ? "" : kind) {
            case "structure" -> teleportStructure(ref, true, attempt);
            case "source" -> teleportSource(ClientState.lastTeleportSourceKind, ref, target, true, attempt);
            case "nearby" -> teleportNearby(ref);
            default -> teleportBiome(target, true, attempt);
        }
    }

    public static void cancelSearch() {
        ClientState.endSearch();
        send(new CancelSearch(new CompoundTag()));
    }

    private static void remember(String kind, String targetId, String refId, String sourceKind) {
        ClientState.lastTeleportKind = kind;
        ClientState.lastTeleportTargetId = targetId == null ? "" : targetId;
        ClientState.lastTeleportRefId = refId == null ? "" : refId;
        ClientState.lastTeleportSourceKind = sourceKind == null ? "" : sourceKind;
    }
}
