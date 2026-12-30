package com.ben.agrifinder.client;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side cache of the most recent server results plus transient UI state
 * (banner, searching overlay, pinned target). Written by {@link ClientHandlers},
 * read every frame by the screen, so no refresh plumbing is needed.
 */
public final class ClientState {

    public record NearbyEntry(String id, int count, double dist, int x, int y, int z) {}

    public record SourceEntry(String kind, String label, String refId, double chance, String detail) {}

    public record TreasureEntry(String id, String name, String category, String mod,
                                String iconItem, double dist, String dir) {}

    // --- Nearby ---
    public static int nearbyRange = 0;                 // effective range reported by server
    public static List<NearbyEntry> nearby = new ArrayList<>();
    public static long nearbyUpdatedAt = 0L;

    // --- Sources (for one target at a time) ---
    public static String sourcesTargetId = "";
    public static boolean sourcesGrowsWild = false;
    public static List<String> sourcesBiomes = new ArrayList<>();
    public static List<String> sourcesSeasons = new ArrayList<>();
    public static String sourcesNote = "";
    public static List<SourceEntry> sources = new ArrayList<>();
    public static boolean sourcesLoaded = false;

    // --- Treasures ---
    public static List<TreasureEntry> treasures = new ArrayList<>();
    public static long treasuresUpdatedAt = 0L;

    // --- Banner / message ---
    public static String banner = "";
    public static boolean bannerFound = false;
    public static boolean bannerCanRetry = false;
    public static String retryKind = "";
    public static String retryRef = "";
    public static String message = "";
    public static int messageColor = 0xFFFFFF;

    // --- Searching overlay ---
    public static boolean searching = false;
    public static long searchStartedAt = 0L;
    public static String searchStage = "";

    // --- Selection / pinning ---
    public static String pinnedTargetId = "";
    public static int teleportAttempt = 0;

    /** Last teleport request, so "Search another area" can replay it with farJump. */
    public static String lastTeleportKind = "";   // biome | structure | source | nearby
    public static String lastTeleportTargetId = "";
    public static String lastTeleportRefId = "";
    public static String lastTeleportSourceKind = "";

    private ClientState() {}

    public static void beginSearch(String stage) {
        searching = true;
        searchStartedAt = System.currentTimeMillis();
        searchStage = stage == null ? "" : stage;
    }

    public static void endSearch() {
        searching = false;
        searchStage = "";
    }

    public static double searchElapsedSeconds() {
        if (!searching) return 0.0;
        return Math.max(0.0, (System.currentTimeMillis() - searchStartedAt) / 1000.0);
    }

    public static void clearSources(String targetId) {
        sourcesTargetId = targetId == null ? "" : targetId;
        sourcesGrowsWild = false;
        sourcesBiomes = new ArrayList<>();
        sourcesSeasons = new ArrayList<>();
        sourcesNote = "";
        sources = new ArrayList<>();
        sourcesLoaded = false;
    }
}
