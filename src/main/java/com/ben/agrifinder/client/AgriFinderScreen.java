package com.ben.agrifinder.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AgriFinder device screen: a fresh, original soft-green / cream handheld UI.
 * Three columns (selection | tab content | details &amp; sources), bottom tabs
 * (Nearby / Catalog / Treasures / Item Search), centered at roughly 60% x 78%
 * of the screen so the world stays visible around it. The window stays open
 * across teleports; a searching overlay covers the center column meanwhile.
 */
public class AgriFinderScreen extends Screen {

    // Palette: gentle agriculture tones.
    private static final int SHELL = 0xFF7FAE5A;
    private static final int SHELL_DARK = 0xFF5B8440;
    private static final int SHELL_LIGHT = 0xFF9CC47C;
    private static final int CREAM = 0xFFFFF6E0;
    private static final int PANEL = 0xFFFFFBEC;
    private static final int PANEL_ALT = 0xFFF7EFD8;
    private static final int BROWN = 0xFFC8A165;
    private static final int BROWN_DARK = 0xFF8A6D3B;
    private static final int TEXT = 0xFF33301F;
    private static final int MUTED = 0xFF7A6A4F;
    private static final int BTN_BG = 0xFFDCECC8;
    private static final int BTN_PRIMARY = 0xFF5B9A3C;
    private static final int BTN_ON = 0xFFFFD966;
    private static final int SELECTED_BG = 0xFFE3F0D2;
    private static final int PINNED_BG = 0xFFFFF0B3;
    private static final int FOUND_BG = 0xFFCDEBC0;
    private static final int NOTFOUND_BG = 0xFFFFE9A8;

    private static final String[] TABS = {"nearby", "catalog", "treasures", "items"};
    private static final String[] TAB_LABELS = {"Nearby", "Catalog", "Treasures", "Item Search"};
    private static final String[] TREASURE_CATS = {"All", "Structures", "Treasure", "Archaeology", "Special"};
    private static final String[] SEASON_FILTERS = {"Any", "Spring", "Summer", "Fall", "Winter", "Now"};
    private static final int[] RANGES = {0, 64, 128, 256, 700};

    // Layout (recomputed every frame, reused by input handlers).
    private int devX, devY, devW, devH;
    private int leftX, leftW, centerX, centerW, rightX, rightW;
    private int contentY, contentBottom;
    private int searchBoxX, searchBoxY, searchBoxW;
    private boolean searchBoxVisible = false;

    private String tab = "nearby";
    private String treasureCat = "All";
    private String treasureMod = "All";
    private String catalogSearch = "";
    private String itemSearch = "";
    private EditBox searchBox;

    // Selection
    private String selId = "";
    private String selName = "";
    private String selCategory = "";
    private String selMod = "";
    private String selKind = ""; // plant | item | treasure | nearby
    private ItemStack selIcon = new ItemStack(Items.OAK_SAPLING);
    private Rarity selRarity = Rarity.COMMON;
    private String sourcesRequestedFor = "";

    // Scrolling
    private int scrollNearby, scrollCatalog, scrollTreasures, scrollItems, scrollRight;
    private int rightContentH = 0;
    private String dragScrollId = null;
    private int dragOffsetY = 0;
    private final Map<String, ScrollArea> scrollAreas = new HashMap<>();

    private record ScrollArea(int x, int y, int w, int h, int contentH) {
        int maxScroll() { return Math.max(0, contentH - h); }
    }

    private static final class Btn {
        final int x, y, w, h;
        final String label;
        final Runnable action;
        final boolean enabled;
        final int bg, fg;
        Btn(int x, int y, int w, int h, String label, Runnable action,
            boolean enabled, int bg, int fg) {
            this.x = x; this.y = y; this.w = w; this.h = h; this.label = label;
            this.action = action; this.enabled = enabled; this.bg = bg; this.fg = fg;
        }
        boolean hit(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private record RowHit(int x, int y, int w, int h, Runnable action) {
        boolean hit(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<Btn> buttons = new ArrayList<>();
    private final List<RowHit> rows = new ArrayList<>();

    private int ticks = 0;
    private String lastMessageSeen = "";
    private long messageSeenAt = 0L;
    private boolean treasuresRequested = false;

    // Filter caches (avoid re-filtering thousands of items every frame).
    private String catalogCacheKey = null;
    private List<CatalogBuilder.CatalogEntry> catalogCache = List.of();
    private String itemCacheKey = null;
    private List<CatalogBuilder.ItemEntry> itemCache = List.of();

    public AgriFinderScreen() {
        super(Component.literal("AgriFinder"));
    }

    @Override
    protected void init() {
        ClientPrefs.load();
        tab = isValidTab(ClientPrefs.tab) ? ClientPrefs.tab : "nearby";
        searchBox = new EditBox(this.font, 0, 0, 120, 18, Component.literal("Search"));
        searchBox.setMaxLength(64);
        searchBox.setBordered(true);
        searchBox.setTextColor(0xFFFFFFFF);
        searchBox.setHint(Component.literal("Search..."));
        searchBox.setResponder(value -> {
            if ("catalog".equals(tab)) {
                catalogSearch = value;
                scrollCatalog = 0;
            } else if ("items".equals(tab)) {
                itemSearch = value;
                scrollItems = 0;
            }
        });
        ClientNet.requestNearby(ClientPrefs.range);
        if ("treasures".equals(tab)) requestTreasuresOnce();
    }

    /** Called when the device is used again while already open. */
    public void refresh() {
        ClientNet.requestNearby(ClientPrefs.range);
        if ("treasures".equals(tab)) {
            treasuresRequested = false;
            requestTreasuresOnce();
        }
    }

    public void focusTarget(String id) {
        CatalogBuilder.CatalogEntry plant = CatalogBuilder.findCatalog(id);
        if (plant != null) {
            setTab("catalog");
            selectCatalog(plant);
            return;
        }
        CatalogBuilder.ItemEntry item = CatalogBuilder.findItem(id);
        if (item != null) {
            setTab("items");
            selectItem(item);
            return;
        }
        // Unknown id: still show it and ask the server for sources.
        selId = id;
        selName = CatalogBuilder.nameForId(id);
        selCategory = "";
        selMod = modOf(id);
        selKind = "item";
        selIcon = CatalogBuilder.iconForId(id);
        selRarity = selIcon.getRarity();
        requestSources(id, "item");
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        ticks++;
        if (searchBox != null) searchBox.tick();
        // Auto-refresh nearby every 3 seconds while that tab is open.
        if ("nearby".equals(tab) && !ClientState.searching && ticks % 60 == 0) {
            ClientNet.requestNearby(ClientPrefs.range);
        }
        // Safety: never trap the player in the overlay forever.
        if (ClientState.searching && ClientState.searchElapsedSeconds() > 180.0) {
            ClientState.endSearch();
            ClientState.message = "Search timed out. You can try again.";
            ClientState.messageColor = 0xFFAA55;
        }
    }

    // ------------------------------------------------------------ selection

    private void selectCatalog(CatalogBuilder.CatalogEntry e) {
        selId = e.id();
        selName = e.name();
        selCategory = e.category();
        selMod = e.mod();
        selKind = "plant";
        selIcon = e.icon();
        selRarity = e.rarity();
        scrollRight = 0;
        requestSources(e.id(), "plant");
    }

    private void selectItem(CatalogBuilder.ItemEntry e) {
        selId = e.id();
        selName = e.name();
        selCategory = "Item";
        selMod = e.mod();
        selKind = "item";
        selIcon = e.icon();
        selRarity = e.rarity();
        scrollRight = 0;
        requestSources(e.id(), "item");
    }

    private void selectNearby(ClientState.NearbyEntry e) {
        CatalogBuilder.CatalogEntry plant = CatalogBuilder.findCatalog(e.id());
        if (plant != null) {
            selectCatalog(plant);
            return;
        }
        selId = e.id();
        selName = CatalogBuilder.nameForId(e.id());
        selCategory = "Nearby";
        selMod = modOf(e.id());
        selKind = "plant";
        selIcon = CatalogBuilder.iconForId(e.id());
        selRarity = selIcon.getRarity();
        scrollRight = 0;
        requestSources(e.id(), "plant");
    }

    private void selectTreasure(ClientState.TreasureEntry e) {
        selId = e.id();
        selName = e.name() == null || e.name().isEmpty()
                ? CatalogBuilder.prettify(pathOf(e.id())) : e.name();
        selCategory = e.category() == null ? "" : e.category();
        selMod = e.mod() == null || e.mod().isEmpty() ? modOf(e.id()) : e.mod();
        selKind = "treasure";
        selIcon = CatalogBuilder.iconForId(
                e.iconItem() == null || e.iconItem().isEmpty() ? "minecraft:chest" : e.iconItem());
        selRarity = selIcon.getRarity();
        scrollRight = 0;
    }

    private void requestSources(String id, String kind) {
        sourcesRequestedFor = id;
        ClientNet.requestSources(id, kind);
    }

    private void requestTreasuresOnce() {
        if (treasuresRequested) return;
        treasuresRequested = true;
        ClientNet.requestTreasures();
    }

    private void setTab(String newTab) {
        if (!isValidTab(newTab)) return;
        tab = newTab;
        ClientPrefs.tab = newTab;
        ClientPrefs.save();
        if (searchBox != null) {
            searchBox.setFocused(false);
            if ("catalog".equals(tab)) searchBox.setValue(catalogSearch);
            else if ("items".equals(tab)) searchBox.setValue(itemSearch);
        }
        if ("nearby".equals(tab)) ClientNet.requestNearby(ClientPrefs.range);
        if ("treasures".equals(tab)) requestTreasuresOnce();
    }

    private static boolean isValidTab(String t) {
        for (String v : TABS) if (v.equals(t)) return true;
        return false;
    }

    // -------------------------------------------------------------- layout

    private void computeLayout() {
        devW = Math.min(this.width - 16, Math.max(480, (int) (this.width * 0.60)));
        devH = Math.min(this.height - 16, Math.max(320, (int) (this.height * 0.78)));
        devW = Math.max(280, devW);
        devH = Math.max(220, devH);
        devX = (this.width - devW) / 2;
        devY = (this.height - devH) / 2;

        int innerX = devX + 8;
        int innerW = devW - 16;
        leftW = clamp((int) (devW * 0.22), 104, 172);
        rightW = clamp((int) (devW * 0.28), 148, 236);
        if (leftW + rightW + 180 > innerW) { // very narrow: shrink side columns
            leftW = Math.max(88, innerW / 5);
            rightW = Math.max(118, innerW / 4);
        }
        centerW = innerW - leftW - rightW - 12;
        leftX = innerX;
        centerX = leftX + leftW + 6;
        rightX = centerX + centerW + 6;
    }

    private int bannerHeight() {
        int h = 0;
        if (!ClientState.banner.isEmpty()) h += 22;
        if (messageVisible()) h += 16;
        return h;
    }

    private boolean messageVisible() {
        if (ClientState.message.isEmpty()) return false;
        if (!ClientState.message.equals(lastMessageSeen)) {
            lastMessageSeen = ClientState.message;
            messageSeenAt = System.currentTimeMillis();
        }
        return System.currentTimeMillis() - messageSeenAt < 7000L;
    }

    // -------------------------------------------------------------- render

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        buttons.clear();
        rows.clear();
        scrollAreas.clear();
        searchBoxVisible = false;
        computeLayout();

        // Dim the world lightly; it stays visible around the device.
        g.fill(0, 0, this.width, this.height, 0x55000000);

        // Shell + cream inset.
        panel(g, devX, devY, devW, devH, SHELL, SHELL_DARK);
        panel(g, devX + 4, devY + 4, devW - 8, devH - 8, CREAM, SHELL_DARK);

        renderHeader(g, mouseX, mouseY);

        int headerH = 30;
        int bannerH = bannerHeight();
        contentY = devY + headerH + bannerH + 4;
        int tabsH = 32;
        contentBottom = devY + devH - tabsH - 6;
        if (bannerH > 0) renderBanner(g, devY + headerH + 2);

        renderLeftPanel(g, mouseX, mouseY);
        renderCenter(g, mouseX, mouseY);
        renderRightPanel(g, mouseX, mouseY);
        renderTabs(g, mouseX, mouseY);

        if (ClientState.searching) renderSearchingOverlay(g);

        // Buttons on top of everything they belong to; center controls stay
        // hidden under the searching overlay.
        for (Btn b : buttons) {
            if (ClientState.searching && !"Cancel".equals(b.label)
                    && b.x >= centerX && b.x < centerX + centerW
                    && b.y >= contentY && b.y < contentBottom) {
                continue;
            }
            drawButton(g, b, mouseX, mouseY);
        }

        if (searchBoxVisible && !ClientState.searching && searchBox != null) {
            searchBox.setX(searchBoxX);
            searchBox.setY(searchBoxY);
            searchBox.setWidth(searchBoxW);
            searchBox.render(g, mouseX, mouseY, partialTick);
        }
    }

    private void renderHeader(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(devX + 4, devY + 4, devX + devW - 4, devY + 30, SHELL);
        g.renderItem(new ItemStack(Items.OAK_SAPLING), devX + 12, devY + 9);
        g.drawString(this.font, Component.literal("AgriFinder").withStyle(s -> s.withBold(true)),
                devX + 34, devY + 9, 0xFFFFFFFF, true);
        String sub = switch (tab) {
            case "catalog" -> "Plant catalog";
            case "treasures" -> "Treasures & structures";
            case "items" -> "Item search";
            default -> "Plants near you";
        };
        g.drawString(this.font, sub, devX + 34, devY + 19, 0xFFEAF5DC, false);
        addButton(devX + devW - 30, devY + 8, 18, 18, "X", this::onClose, true, SHELL_DARK, 0xFFFFFFFF);
    }

    private void renderBanner(GuiGraphics g, int y) {
        int x = devX + 8;
        int w = devW - 16;
        if (!ClientState.banner.isEmpty()) {
            int bg = ClientState.bannerFound ? FOUND_BG : NOTFOUND_BG;
            panel(g, x, y, w, 20, bg, ClientState.bannerFound ? BTN_PRIMARY : BROWN);
            int textW = w - 16;
            if (ClientState.bannerCanRetry && !ClientState.searching) {
                int bw = 118;
                addButton(x + w - bw - 4, y + 2, bw, 16, "Search another area",
                        ClientNet::searchAnotherArea, true, BTN_PRIMARY, 0xFFFFFFFF);
                textW = w - bw - 20;
            }
            String label = (ClientState.bannerFound ? "Found: " : "Not here yet: ") + ClientState.banner;
            g.drawString(this.font, trim(label, textW), x + 8, y + 6, TEXT, false);
            y += 22;
        }
        if (messageVisible()) {
            g.drawString(this.font, trim(ClientState.message, w - 16), x + 8, y + 3,
                    0xFF000000 | ClientState.messageColor, false);
        }
    }

    // ---------------------------------------------------------- left panel

    private void renderLeftPanel(GuiGraphics g, int mouseX, int mouseY) {
        int y = contentY;
        int h = contentBottom - contentY;
        panel(g, leftX, y, leftW, h, PANEL, BROWN);

        int buttonsH = selId.isEmpty() ? 0 : 50;
        int textBottom = y + h - buttonsH - 6;
        g.enableScissor(leftX + 1, y + 1, leftX + leftW - 1, Math.max(y + 2, textBottom));

        // Large icon.
        int iconSize = 56;
        int iconX = leftX + (leftW - iconSize) / 2;
        panel(g, iconX - 4, y + 8, iconSize + 8, iconSize + 8, PANEL_ALT, BROWN);
        g.pose().pushPose();
        g.pose().translate(iconX, y + 12, 0);
        float scale = iconSize / 16.0F;
        g.pose().scale(scale, scale, 1.0F);
        g.renderItem(selIcon, 0, 0);
        g.pose().popPose();

        int cy = y + 8 + iconSize + 14;
        if (selId.isEmpty()) {
            cy += drawWrapped(g, "Select a plant, treasure or item to see details here.",
                    leftX + 8, cy, leftW - 16, MUTED, 4);
        } else {
            int nameColor = 0xFF000000 | CatalogBuilder.rarityColor(selRarity);
            cy += drawWrapped(g, selName, leftX + 8, cy, leftW - 16, nameColor, 3) + 2;
            // Category + mod tags, wrapping.
            int tx = leftX + 8;
            if (!selCategory.isEmpty()) {
                tx = drawTagFlow(g, selCategory, tx, cy, leftX + 8, leftX + leftW - 8,
                        0xFFDCECC8, TEXT);
                cy = lastTagY + 14;
            }
            if (!selMod.isEmpty()) {
                g.drawString(this.font, trim("Mod: " + CatalogBuilder.prettify(selMod), leftW - 16),
                        leftX + 8, cy, MUTED, false);
                cy += 12;
            }
            // Season + nature tags.
            List<String[]> tags = new ArrayList<>(); // [label, bgHex]
            for (String season : displaySeasons()) {
                tags.add(new String[]{season, String.valueOf(seasonColor(season))});
            }
            if (displaySeasons().isEmpty() && ("plant".equals(selKind))) {
                tags.add(new String[]{"All year", String.valueOf(0xFFB8B2A0)});
            }
            if (isWild()) tags.add(new String[]{"Wild", String.valueOf(0xFF7FB069)});
            if (isSeasonal()) tags.add(new String[]{"Seasonal", String.valueOf(0xFFF2A65A)});
            if (isUnique()) tags.add(new String[]{"Unique", String.valueOf(0xFFB388EB)});
            if (ClientPrefs.isFavorite(selId)) tags.add(new String[]{"Favorite", String.valueOf(0xFFFFD966)});

            tx = leftX + 8;
            int ty = cy;
            for (String[] t : tags) {
                int bg = Integer.parseInt(t[1]);
                int tw = this.font.width(t[0]) + 10;
                if (tx + tw > leftX + leftW - 8 && tx > leftX + 8) {
                    tx = leftX + 8;
                    ty += 15;
                }
                drawTag(g, t[0], tx, ty, bg, 0xFF2E2A1A);
                tx += tw + 4;
            }
            cy = ty + (tags.isEmpty() ? 0 : 18);

            // Context line: nearby distance / treasure distance.
            String context = contextLine();
            if (!context.isEmpty()) {
                cy += drawWrapped(g, context, leftX + 8, cy, leftW - 16, MUTED, 3);
            }
        }
        g.disableScissor();

        if (!selId.isEmpty()) {
            int bw = leftW - 16;
            int by = y + h - 48;
            String mainLabel = switch (selKind) {
                case "treasure" -> "Teleport";
                case "plant" -> isWild() ? "Teleport to biome" : "Teleport";
                default -> "";
            };
            if (!mainLabel.isEmpty()) {
                addButton(leftX + 8, by, bw, 20, mainLabel, this::mainTeleport,
                        !ClientState.searching, BTN_PRIMARY, 0xFFFFFFFF);
            }
            boolean fav = ClientPrefs.isFavorite(selId);
            addButton(leftX + 8, by + 24, bw, 20, fav ? "Favorited" : "+ Favorite",
                    () -> ClientPrefs.toggleFavorite(selId), true,
                    fav ? BTN_ON : BTN_BG, TEXT);
        }
    }

    private int lastTagY = 0;

    private int drawTagFlow(GuiGraphics g, String label, int x, int y,
                            int rowStartX, int rowEndX, int bg, int fg) {
        int tw = this.font.width(label) + 10;
        if (x + tw > rowEndX && x > rowStartX) {
            x = rowStartX;
            y += 15;
        }
        drawTag(g, label, x, y, bg, fg);
        lastTagY = y;
        return x + tw + 4;
    }

    private void mainTeleport() {
        if (selId.isEmpty() || ClientState.searching) return;
        int attempt = ++ClientState.teleportAttempt;
        switch (selKind) {
            case "treasure" -> ClientNet.teleportStructure(selId, false, attempt);
            case "plant" -> {
                // If it's currently nearby, a short hop is best; otherwise biome search.
                boolean nearby = ClientState.nearby.stream().anyMatch(e -> e.id().equals(selId));
                if (nearby && "nearby".equals(tab)) ClientNet.teleportNearby(selId);
                else ClientNet.teleportBiome(selId, false, attempt);
            }
            default -> { /* items teleport via their source rows */ }
        }
    }

    private List<String> displaySeasons() {
        if (sourcesMatchSelection() && ClientState.sourcesLoaded) {
            return ClientState.sourcesSeasons;
        }
        CatalogBuilder.CatalogEntry e = CatalogBuilder.findCatalog(selId);
        if (e != null) return new ArrayList<>(e.seasons());
        return List.of();
    }

    private boolean sourcesMatchSelection() {
        return !selId.isEmpty() && selId.equals(ClientState.sourcesTargetId);
    }

    private boolean isWild() {
        if (sourcesMatchSelection() && ClientState.sourcesLoaded) {
            return ClientState.sourcesGrowsWild;
        }
        CatalogBuilder.CatalogEntry e = CatalogBuilder.findCatalog(selId);
        return e != null && e.growsWild();
    }

    private boolean isSeasonal() {
        List<String> s = displaySeasons();
        return !s.isEmpty() && s.size() < 4;
    }

    private boolean isUnique() {
        if (!sourcesMatchSelection() || !ClientState.sourcesLoaded) return false;
        String note = ClientState.sourcesNote == null ? "" : ClientState.sourcesNote.toLowerCase(Locale.ROOT);
        return note.contains("unique")
                || (ClientState.sourcesGrowsWild && ClientState.sourcesBiomes.size() == 1);
    }

    private String contextLine() {
        for (ClientState.NearbyEntry e : ClientState.nearby) {
            if (e.id().equals(selId)) {
                return e.count() + " nearby, closest " + formatDist(e.dist())
                        + " at " + e.x() + ", " + e.y() + ", " + e.z();
            }
        }
        for (ClientState.TreasureEntry e : ClientState.treasures) {
            if (e.id().equals(selId)) {
                String dir = e.dir() == null || e.dir().isEmpty() ? "" : " " + e.dir();
                return formatDist(e.dist()) + dir;
            }
        }
        return "";
    }

    // --------------------------------------------------------------- center

    private void renderCenter(GuiGraphics g, int mouseX, int mouseY) {
        int y = contentY;
        int h = contentBottom - contentY;
        panel(g, centerX, y, centerW, h, PANEL, BROWN);
        switch (tab) {
            case "catalog" -> renderCatalog(g, mouseX, mouseY);
            case "treasures" -> renderTreasures(g, mouseX, mouseY);
            case "items" -> renderItems(g, mouseX, mouseY);
            default -> renderNearby(g, mouseX, mouseY);
        }
    }

    private void renderNearby(GuiGraphics g, int mouseX, int mouseY) {
        int x = centerX + 6;
        int w = centerW - 12;
        int y = contentY + 6;

        addButton(x, y, 58, 18, "Refresh",
                () -> ClientNet.requestNearby(ClientPrefs.range), true, BTN_BG, TEXT);
        String rangeLabel = "Range: " + (ClientPrefs.range == 0 ? "Auto" : ClientPrefs.range);
        addButton(x + 62, y, 82, 18, rangeLabel, this::cycleRange, true, BTN_BG, TEXT);
        String eff = ClientState.nearbyRange > 0
                ? "Scanning " + ClientState.nearbyRange + "m"
                : "Scanning...";
        g.drawString(this.font, trim(eff, Math.max(0, w - 150)), x + 150, y + 5, MUTED, false);
        y += 24;

        List<ClientState.NearbyEntry> entries = new ArrayList<>(ClientState.nearby);
        entries.sort(Comparator
                .comparing((ClientState.NearbyEntry e) -> !e.id().equals(ClientState.pinnedTargetId))
                .thenComparingDouble(ClientState.NearbyEntry::dist));

        int listY = y;
        int listH = Math.max(0, contentBottom - 6 - listY);
        int rowH = 26;
        int contentH = entries.size() * rowH;
        scrollNearby = clampScroll(scrollNearby, contentH, listH);
        scrollAreas.put("nearby", new ScrollArea(centerX, listY, centerW, listH, contentH));

        if (entries.isEmpty()) {
            drawWrapped(g, ClientState.nearbyUpdatedAt == 0
                            ? "Scanning the area around you..."
                            : "No catalogued plants found in range. Try a larger range, or use the Catalog tab to teleport to a biome where your plant grows.",
                    x, listY + 4, w, MUTED, 5);
            return;
        }

        g.enableScissor(centerX + 1, listY, centerX + centerW - 1, listY + listH);
        int first = Math.max(0, scrollNearby / rowH);
        int last = Math.min(entries.size() - 1, (scrollNearby + listH) / rowH + 1);
        for (int i = first; i <= last; i++) {
            ClientState.NearbyEntry e = entries.get(i);
            int ry = listY + i * rowH - scrollNearby;
            boolean pinned = e.id().equals(ClientState.pinnedTargetId);
            boolean selected = e.id().equals(selId);
            int bg = pinned ? PINNED_BG : selected ? SELECTED_BG : (i % 2 == 0 ? PANEL : PANEL_ALT);
            g.fill(x, ry, x + w - 8, ry + rowH - 2, bg);
            if (selected || pinned) {
                border(g, x, ry, w - 8, rowH - 2, pinned ? 0xFFD9A400 : BTN_PRIMARY);
            }
            ItemStack icon = CatalogBuilder.iconForId(e.id());
            g.renderItem(icon, x + 4, ry + 4);
            String name = CatalogBuilder.nameForId(e.id());
            int nameColor = 0xFF000000 | CatalogBuilder.rarityColor(icon.getRarity());
            String meta = "x" + e.count() + "  " + formatDist(e.dist());
            int metaW = this.font.width(meta);
            int btnW = 58;
            g.drawString(this.font, trim((pinned ? "* " : "") + name, w - 8 - 26 - metaW - btnW - 8),
                    x + 24, ry + 8, nameColor, false);
            g.drawString(this.font, meta, x + w - 8 - btnW - metaW - 4, ry + 8, MUTED, false);
            int bx = x + w - 8 - btnW;
            addButton(bx, ry + 3, btnW, 18, "Teleport",
                    () -> { selectNearby(e); ClientNet.teleportNearby(e.id()); },
                    !ClientState.searching, BTN_PRIMARY, 0xFFFFFFFF);
            rows.add(new RowHit(x, ry, w - 8 - btnW, rowH - 2, () -> selectNearby(e)));
        }
        g.disableScissor();
        drawScrollbar(g, "nearby", centerX + centerW - 8, listY, listH, contentH, scrollNearby);
    }

    private void cycleRange() {
        int idx = 0;
        for (int i = 0; i < RANGES.length; i++) if (RANGES[i] == ClientPrefs.range) idx = i;
        ClientPrefs.range = RANGES[(idx + 1) % RANGES.length];
        ClientPrefs.save();
        ClientNet.requestNearby(ClientPrefs.range);
    }

    private void renderCatalog(GuiGraphics g, int mouseX, int mouseY) {
        int x = centerX + 6;
        int w = centerW - 12;
        int y = contentY + 6;

        // Category chips (wrap to as many rows as needed); on narrow devices
        // a single cycle button keeps room for the list itself.
        List<String> cats = new ArrayList<>();
        cats.add("All");
        cats.addAll(CatalogBuilder.CATEGORIES);
        if (centerW < 250) {
            addButton(x, y, w, 18, "Category: " + ClientPrefs.category, () -> {
                int idx = Math.max(0, cats.indexOf(ClientPrefs.category));
                ClientPrefs.category = cats.get((idx + 1) % cats.size());
                ClientPrefs.save();
                scrollCatalog = 0;
            }, true, BTN_ON, TEXT);
            y += 22;
        } else {
        int cx = x;
        for (String cat : cats) {
            int cw = this.font.width(cat) + 14;
            if (cx + cw > x + w && cx > x) {
                cx = x;
                y += 20;
            }
            boolean active = cat.equals(ClientPrefs.category);
            addButton(cx, y, cw, 17, cat, () -> {
                ClientPrefs.category = cat;
                ClientPrefs.save();
                scrollCatalog = 0;
            }, true, active ? BTN_ON : BTN_BG, TEXT);
            cx += cw + 4;
        }
        y += 22;
        }

        // Search box.
        searchBoxVisible = true;
        searchBoxX = x;
        searchBoxY = y;
        searchBoxW = w;
        y += 22;

        // Filter row 1: mod + season cycles.
        int half = (w - 4) / 2;
        addButton(x, y, half, 18, "Mod: " + CatalogBuilder.prettify(ClientPrefs.modFilter),
                this::cycleCatalogMod, true, BTN_BG, TEXT);
        addButton(x + half + 4, y, w - half - 4, 18, "Season: " + ClientPrefs.season,
                this::cycleSeason, true, seasonFilterColor(ClientPrefs.season), TEXT);
        y += 22;
        // Filter row 2: wild / favorites toggles + count.
        addButton(x, y, 76, 18, "Wild only", () -> {
            ClientPrefs.wildOnly = !ClientPrefs.wildOnly;
            ClientPrefs.save();
            scrollCatalog = 0;
        }, true, ClientPrefs.wildOnly ? 0xFF7FB069 : BTN_BG, TEXT);
        addButton(x + 80, y, 84, 18, "Favorites", () -> {
            ClientPrefs.favoritesOnly = !ClientPrefs.favoritesOnly;
            ClientPrefs.save();
            scrollCatalog = 0;
        }, true, ClientPrefs.favoritesOnly ? BTN_ON : BTN_BG, TEXT);

        List<CatalogBuilder.CatalogEntry> filtered = filteredCatalog();
        String count = filtered.size() + " plants";
        g.drawString(this.font, count, x + w - this.font.width(count), y + 5, MUTED, false);
        y += 24;

        int listY = y;
        int listH = Math.max(0, contentBottom - 6 - listY);
        int cols = centerW >= 240 ? 2 : 1;
        int cellW = (w - 8 - (cols - 1) * 4) / cols;
        int rowH = 32;
        int rowCount = (filtered.size() + cols - 1) / cols;
        int contentH = rowCount * rowH;
        scrollCatalog = clampScroll(scrollCatalog, contentH, listH);
        scrollAreas.put("catalog", new ScrollArea(centerX, listY, centerW, listH, contentH));

        if (filtered.isEmpty()) {
            drawWrapped(g, "No plants match these filters. Try clearing the search or choosing another category, mod or season.",
                    x, listY + 4, w, MUTED, 4);
            return;
        }

        g.enableScissor(centerX + 1, listY, centerX + centerW - 1, listY + listH);
        int firstRow = Math.max(0, scrollCatalog / rowH);
        int lastRow = Math.min(rowCount - 1, (scrollCatalog + listH) / rowH + 1);
        for (int r = firstRow; r <= lastRow; r++) {
            for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                if (i >= filtered.size()) break;
                CatalogBuilder.CatalogEntry e = filtered.get(i);
                int rx = x + c * (cellW + 4);
                int ry = listY + r * rowH - scrollCatalog;
                boolean selected = e.id().equals(selId);
                g.fill(rx, ry, rx + cellW, ry + rowH - 3,
                        selected ? SELECTED_BG : (r % 2 == 0 ? PANEL : PANEL_ALT));
                if (selected) border(g, rx, ry, cellW, rowH - 3, BTN_PRIMARY);
                g.renderItem(e.icon(), rx + 4, ry + 6);
                int nameColor = 0xFF000000 | CatalogBuilder.rarityColor(e.rarity());
                String name = (ClientPrefs.isFavorite(e.id()) ? "* " : "") + e.name();
                g.drawString(this.font, trim(name, cellW - 26), rx + 24, ry + 4, nameColor, false);
                g.drawString(this.font, trim(e.category() + " - " + CatalogBuilder.prettify(e.mod()),
                        cellW - 26), rx + 24, ry + 15, MUTED, false);
                rows.add(new RowHit(rx, ry, cellW, rowH - 3, () -> selectCatalog(e)));
            }
        }
        g.disableScissor();
        drawScrollbar(g, "catalog", centerX + centerW - 8, listY, listH, contentH, scrollCatalog);
    }

    private List<CatalogBuilder.CatalogEntry> filteredCatalog() {
        String key = ClientPrefs.category + "|" + ClientPrefs.modFilter + "|" + ClientPrefs.season
                + "|" + ClientPrefs.wildOnly + "|" + ClientPrefs.favoritesOnly
                + "|" + catalogSearch.toLowerCase(Locale.ROOT)
                + "|" + ClientPrefs.favorites.size();
        if (key.equals(catalogCacheKey)) return catalogCache;
        String q = catalogSearch.trim().toLowerCase(Locale.ROOT);
        String nowSeason = currentSeasonGuess();
        List<CatalogBuilder.CatalogEntry> out = new ArrayList<>();
        for (CatalogBuilder.CatalogEntry e : CatalogBuilder.catalog()) {
            if (!"All".equals(ClientPrefs.category) && !e.category().equals(ClientPrefs.category)) continue;
            if (!"All".equals(ClientPrefs.modFilter) && !e.mod().equals(ClientPrefs.modFilter)) continue;
            if (ClientPrefs.wildOnly && !e.growsWild()) continue;
            if (ClientPrefs.favoritesOnly && !ClientPrefs.isFavorite(e.id())) continue;
            if (!seasonMatches(e, nowSeason)) continue;
            if (!q.isEmpty() && !e.name().toLowerCase(Locale.ROOT).contains(q)
                    && !e.id().toLowerCase(Locale.ROOT).contains(q)) continue;
            out.add(e);
        }
        catalogCacheKey = key;
        catalogCache = out;
        return out;
    }

    private boolean seasonMatches(CatalogBuilder.CatalogEntry e, String nowSeason) {
        String filter = ClientPrefs.season;
        if (filter == null || "Any".equals(filter)) return true;
        String wanted = "Now".equals(filter) ? nowSeason : filter;
        if (wanted == null) return true;
        // Empty season set = all year, which matches every season filter.
        return e.seasons().isEmpty() || e.seasons().contains(wanted);
    }

    /**
     * Approximate current season without a hard dependency on a seasons mod:
     * an 8-day season cycle from world time (Serene Seasons' default length).
     * The server remains authoritative in SourcesResult.
     */
    private String currentSeasonGuess() {
        if (this.minecraft == null || this.minecraft.level == null) return null;
        long day = this.minecraft.level.getDayTime() / 24000L;
        int idx = (int) ((day / 8L) % 4L);
        return CatalogBuilder.SEASONS.get(idx);
    }

    private void cycleCatalogMod() {
        List<String> mods = new ArrayList<>();
        mods.add("All");
        mods.addAll(CatalogBuilder.catalogMods());
        int idx = Math.max(0, mods.indexOf(ClientPrefs.modFilter));
        ClientPrefs.modFilter = mods.get((idx + 1) % mods.size());
        ClientPrefs.save();
        scrollCatalog = 0;
    }

    private void cycleSeason() {
        int idx = 0;
        for (int i = 0; i < SEASON_FILTERS.length; i++) {
            if (SEASON_FILTERS[i].equals(ClientPrefs.season)) idx = i;
        }
        ClientPrefs.season = SEASON_FILTERS[(idx + 1) % SEASON_FILTERS.length];
        ClientPrefs.save();
        scrollCatalog = 0;
    }

    private void renderTreasures(GuiGraphics g, int mouseX, int mouseY) {
        int x = centerX + 6;
        int w = centerW - 12;
        int y = contentY + 6;

        int cx = x;
        for (String cat : TREASURE_CATS) {
            int cw = this.font.width(cat) + 14;
            if (cx + cw > x + w && cx > x) {
                cx = x;
                y += 20;
            }
            boolean active = cat.equals(treasureCat);
            addButton(cx, y, cw, 17, cat, () -> {
                treasureCat = cat;
                scrollTreasures = 0;
            }, true, active ? BTN_ON : BTN_BG, TEXT);
            cx += cw + 4;
        }
        y += 22;

        int half = (w - 4) / 2;
        addButton(x, y, half, 18, "Mod: " + CatalogBuilder.prettify(treasureMod),
                this::cycleTreasureMod, true, BTN_BG, TEXT);
        addButton(x + half + 4, y, w - half - 4, 18, "Refresh", () -> {
            treasuresRequested = false;
            requestTreasuresOnce();
        }, true, BTN_BG, TEXT);
        y += 24;

        List<ClientState.TreasureEntry> filtered = new ArrayList<>();
        for (ClientState.TreasureEntry e : ClientState.treasures) {
            if (!"All".equals(treasureCat)
                    && (e.category() == null || !e.category().equalsIgnoreCase(treasureCat))) continue;
            if (!"All".equals(treasureMod)
                    && (e.mod() == null || !e.mod().equals(treasureMod))) continue;
            filtered.add(e);
        }
        filtered.sort(Comparator.comparingDouble(
                e -> e.dist() < 0 ? Double.MAX_VALUE : e.dist()));

        int noteH = 26;
        int listY = y;
        int listH = Math.max(0, contentBottom - 6 - noteH - listY);
        int rowH = 34;
        int contentH = filtered.size() * rowH;
        scrollTreasures = clampScroll(scrollTreasures, contentH, listH);
        scrollAreas.put("treasures", new ScrollArea(centerX, listY, centerW, listH, contentH));

        if (filtered.isEmpty()) {
            drawWrapped(g, ClientState.treasuresUpdatedAt == 0
                            ? "Looking for structures and treasure nearby..."
                            : "Nothing in this category nearby. Try another category or mod, or move and refresh.",
                    x, listY + 4, w, MUTED, 4);
        } else {
            g.enableScissor(centerX + 1, listY, centerX + centerW - 1, listY + listH);
            int first = Math.max(0, scrollTreasures / rowH);
            int last = Math.min(filtered.size() - 1, (scrollTreasures + listH) / rowH + 1);
            for (int i = first; i <= last; i++) {
                ClientState.TreasureEntry e = filtered.get(i);
                int ry = listY + i * rowH - scrollTreasures;
                boolean selected = e.id().equals(selId);
                g.fill(x, ry, x + w - 8, ry + rowH - 3,
                        selected ? SELECTED_BG : (i % 2 == 0 ? PANEL : PANEL_ALT));
                if (selected) border(g, x, ry, w - 8, rowH - 3, BTN_PRIMARY);
                ItemStack icon = CatalogBuilder.iconForId(
                        e.iconItem() == null || e.iconItem().isEmpty() ? "minecraft:chest" : e.iconItem());
                g.renderItem(icon, x + 4, ry + 7);
                String name = e.name() == null || e.name().isEmpty()
                        ? CatalogBuilder.prettify(pathOf(e.id())) : e.name();
                int btnW = 58;
                int nameColor = 0xFF000000 | CatalogBuilder.rarityColor(icon.getRarity());
                g.drawString(this.font, trim(name, w - 8 - 26 - btnW - 6), x + 24, ry + 4, nameColor, false);
                String sub = trim((e.category() == null ? "" : e.category())
                        + (e.mod() == null || e.mod().isEmpty() ? "" : " - " + CatalogBuilder.prettify(e.mod()))
                        + "  " + formatDist(e.dist())
                        + (e.dir() == null || e.dir().isEmpty() ? "" : " " + e.dir()),
                        w - 8 - 26 - btnW - 6);
                g.drawString(this.font, sub, x + 24, ry + 16, MUTED, false);
                addButton(x + w - 8 - btnW, ry + 6, btnW, 18, "Teleport",
                        () -> {
                            selectTreasure(e);
                            ClientNet.teleportStructure(e.id(), false, ++ClientState.teleportAttempt);
                        },
                        !ClientState.searching, BTN_PRIMARY, 0xFFFFFFFF);
                rows.add(new RowHit(x, ry, w - 8 - btnW, rowH - 3, () -> selectTreasure(e)));
            }
            g.disableScissor();
            drawScrollbar(g, "treasures", centerX + centerW - 8, listY, listH, contentH, scrollTreasures);
        }

        drawWrapped(g, "Note: unopened chest contents are unknown until the chest is opened.",
                x, contentBottom - 6 - noteH + 4, w, MUTED, 2);
    }

    private void cycleTreasureMod() {
        List<String> mods = new ArrayList<>();
        mods.add("All");
        for (ClientState.TreasureEntry e : ClientState.treasures) {
            if (e.mod() != null && !e.mod().isEmpty() && !mods.contains(e.mod())) mods.add(e.mod());
        }
        mods.sort(String.CASE_INSENSITIVE_ORDER);
        if (!mods.get(0).equals("All")) {
            mods.remove("All");
            mods.add(0, "All");
        }
        int idx = Math.max(0, mods.indexOf(treasureMod));
        treasureMod = mods.get((idx + 1) % mods.size());
        scrollTreasures = 0;
    }

    private void renderItems(GuiGraphics g, int mouseX, int mouseY) {
        int x = centerX + 6;
        int w = centerW - 12;
        int y = contentY + 6;

        searchBoxVisible = true;
        searchBoxX = x;
        searchBoxY = y;
        searchBoxW = w;
        y += 24;

        List<CatalogBuilder.ItemEntry> filtered = filteredItems();
        String count = itemSearch.isBlank()
                ? filtered.size() + " items - type to search (try \"gold ingot\")"
                : filtered.size() + " matching items";
        g.drawString(this.font, trim(count, w), x, y, MUTED, false);
        y += 14;

        int listY = y;
        int listH = Math.max(0, contentBottom - 6 - listY);
        int cols = centerW >= 240 ? 2 : 1;
        int cellW = (w - 8 - (cols - 1) * 4) / cols;
        int rowH = 32;
        int rowCount = (filtered.size() + cols - 1) / cols;
        int contentH = rowCount * rowH;
        scrollItems = clampScroll(scrollItems, contentH, listH);
        scrollAreas.put("items", new ScrollArea(centerX, listY, centerW, listH, contentH));

        if (filtered.isEmpty()) {
            drawWrapped(g, "No items match \"" + itemSearch + "\".", x, listY + 4, w, MUTED, 3);
            return;
        }

        // Only visible rows are rendered, however large the item registry is.
        g.enableScissor(centerX + 1, listY, centerX + centerW - 1, listY + listH);
        int firstRow = Math.max(0, scrollItems / rowH);
        int lastRow = Math.min(rowCount - 1, (scrollItems + listH) / rowH + 1);
        for (int r = firstRow; r <= lastRow; r++) {
            for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                if (i >= filtered.size()) break;
                CatalogBuilder.ItemEntry e = filtered.get(i);
                int rx = x + c * (cellW + 4);
                int ry = listY + r * rowH - scrollItems;
                boolean selected = e.id().equals(selId);
                g.fill(rx, ry, rx + cellW, ry + rowH - 3,
                        selected ? SELECTED_BG : (r % 2 == 0 ? PANEL : PANEL_ALT));
                if (selected) border(g, rx, ry, cellW, rowH - 3, BTN_PRIMARY);
                g.renderItem(e.icon(), rx + 4, ry + 6);
                int nameColor = 0xFF000000 | CatalogBuilder.rarityColor(e.rarity());
                g.drawString(this.font, trim(e.name(), cellW - 26), rx + 24, ry + 4, nameColor, false);
                g.drawString(this.font, trim(CatalogBuilder.prettify(e.mod()), cellW - 26),
                        rx + 24, ry + 15, MUTED, false);
                rows.add(new RowHit(rx, ry, cellW, rowH - 3, () -> selectItem(e)));
            }
        }
        g.disableScissor();
        drawScrollbar(g, "items", centerX + centerW - 8, listY, listH, contentH, scrollItems);
    }

    private List<CatalogBuilder.ItemEntry> filteredItems() {
        String q = itemSearch.trim().toLowerCase(Locale.ROOT);
        if (q.equals(itemCacheKey)) return itemCache;
        List<CatalogBuilder.ItemEntry> out = new ArrayList<>();
        for (CatalogBuilder.ItemEntry e : CatalogBuilder.items()) {
            if (q.isEmpty() || e.name().toLowerCase(Locale.ROOT).contains(q)
                    || e.id().toLowerCase(Locale.ROOT).contains(q.replace(' ', '_'))) {
                out.add(e);
            }
        }
        itemCacheKey = q;
        itemCache = out;
        return out;
    }

    // ---------------------------------------------------------- right panel

    private void renderRightPanel(GuiGraphics g, int mouseX, int mouseY) {
        int y = contentY;
        int h = contentBottom - contentY;
        panel(g, rightX, y, rightW, h, PANEL, BROWN);
        int x = rightX + 8;
        int w = rightW - 16;
        int cy = y + 6;
        g.drawString(this.font, Component.literal("Details & Sources").withStyle(s -> s.withBold(true)),
                x, cy, BROWN_DARK, false);
        cy += 14;

        if (selId.isEmpty()) {
            drawWrapped(g, "Pick something on the left or in the middle and its biomes, seasons and sources will appear here.",
                    x, cy, w, MUTED, 6);
            return;
        }

        // Fixed main action above the scroll area.
        if ("treasure".equals(selKind)) {
            addButton(x, cy, w, 20, "Teleport", () ->
                    ClientNet.teleportStructure(selId, false, ++ClientState.teleportAttempt),
                    !ClientState.searching, BTN_PRIMARY, 0xFFFFFFFF);
            cy += 24;
        } else if (sourcesMatchSelection() && ClientState.sourcesLoaded
                && ClientState.sourcesGrowsWild) {
            addButton(x, cy, w, 20, "Teleport to biome", () ->
                    ClientNet.teleportBiome(selId, false, ++ClientState.teleportAttempt),
                    !ClientState.searching, BTN_PRIMARY, 0xFFFFFFFF);
            cy += 24;
        }

        int viewY = cy;
        int viewH = contentBottom - 6 - viewY;
        scrollRight = clampScroll(scrollRight, rightContentH, viewH);
        scrollAreas.put("right", new ScrollArea(rightX, viewY, rightW, viewH, rightContentH));

        g.enableScissor(rightX + 1, viewY, rightX + rightW - 1, viewY + viewH);
        int sy = viewY - scrollRight;
        int startY = sy;

        if ("treasure".equals(selKind)) {
            sy += drawWrapped(g, selName, x, sy, w, TEXT, 3) + 2;
            if (!selCategory.isEmpty()) {
                sy += drawWrapped(g, "Category: " + selCategory, x, sy, w, MUTED, 2);
            }
            String ctx = contextLine();
            if (!ctx.isEmpty()) sy += drawWrapped(g, "Distance: " + ctx, x, sy, w, MUTED, 2);
            sy += 4;
            sy += drawWrapped(g, "Teleport takes you near this location. "
                            + "Unopened chest contents are unknown until opened.",
                    x, sy, w, MUTED, 5);
        } else if (!sourcesMatchSelection() || !ClientState.sourcesLoaded) {
            String dots = ".".repeat(1 + (int) ((System.currentTimeMillis() / 400) % 3));
            sy += drawWrapped(g, selId.equals(sourcesRequestedFor)
                            ? "Looking up where " + selName + " can be found" + dots
                            : "Select " + selName + " to look up its sources.",
                    x, sy, w, MUTED, 4);
        } else {
            sy = renderSources(g, x, sy, w, viewY, viewY + viewH);
        }

        rightContentH = sy - startY;
        g.disableScissor();
        drawScrollbar(g, "right", rightX + rightW - 8, viewY, viewH, rightContentH, scrollRight);
    }

    /** Renders biomes/seasons/note/source rows; returns the new y cursor. */
    private int renderSources(GuiGraphics g, int x, int sy, int w, int viewTop, int viewBottom) {
        if (ClientState.sourcesGrowsWild) {
            sy += drawWrapped(g, "Grows wild in:", x, sy, w, TEXT, 1);
            if (ClientState.sourcesBiomes.isEmpty()) {
                sy += drawWrapped(g, "  (biomes unknown)", x, sy, w, MUTED, 1);
            } else {
                for (String biome : ClientState.sourcesBiomes) {
                    sy += drawWrapped(g, "  - " + CatalogBuilder.prettify(pathOf(biome)),
                            x, sy, w, 0xFF3E6B2F, 2);
                }
            }
            sy += 2;
        } else if ("plant".equals(selKind)) {
            sy += drawWrapped(g, "Does not grow wild - see sources below.", x, sy, w, MUTED, 2);
            sy += 2;
        }

        if (!ClientState.sourcesSeasons.isEmpty()) {
            int tx = x;
            int ty = sy;
            for (String season : ClientState.sourcesSeasons) {
                int tw = this.font.width(season) + 10;
                if (tx + tw > x + w && tx > x) {
                    tx = x;
                    ty += 15;
                }
                if (ty + 13 >= viewTop && ty <= viewBottom) {
                    drawTag(g, season, tx, ty, seasonColor(season), 0xFF2E2A1A);
                }
                tx += tw + 4;
            }
            sy = ty + 18;
        }

        if (ClientState.sourcesNote != null && !ClientState.sourcesNote.isEmpty()) {
            sy += drawWrapped(g, ClientState.sourcesNote, x, sy, w, MUTED, 6) + 4;
        }

        if (ClientState.sources.isEmpty()) {
            if (!ClientState.sourcesGrowsWild) {
                sy += drawWrapped(g, "No known sources yet for " + selName + ".", x, sy, w, MUTED, 3);
            }
            return sy;
        }

        sy += drawWrapped(g, "Sources:", x, sy, w, TEXT, 1) + 2;
        for (ClientState.SourceEntry s : ClientState.sources) {
            int labelLines = Math.min(2, Math.max(1,
                    this.font.split(Component.literal(s.label() == null ? "" : s.label()), w - 18).size()));
            int detailLines = (s.detail() == null || s.detail().isEmpty()) ? 0
                    : Math.min(2, this.font.split(Component.literal(s.detail()), w - 12).size());
            int rowH = 16 + labelLines * 10 + detailLines * 10 + 22;
            if (sy + rowH >= viewTop && sy <= viewBottom) {
                panel(g, x, sy, w - 8, rowH - 4, PANEL_ALT, BROWN);
                String kind = s.kind() == null || s.kind().isEmpty() ? "source" : s.kind();
                int tagW = drawTag(g, CatalogBuilder.prettify(kind), x + 5, sy + 4,
                        sourceKindColor(kind), 0xFFFFFFFF);
                String chance = formatChance(s.chance());
                int chanceColor = 0xFF000000 | chanceColor(s.chance());
                g.drawString(this.font, chance, x + w - 8 - this.font.width(chance) - 5,
                        sy + 6, chanceColor, false);
                int ly = sy + 20;
                ly += drawWrapped(g, s.label() == null ? "" : s.label(),
                        x + 5, ly, w - 18, TEXT, 2);
                if (detailLines > 0) {
                    ly += drawWrapped(g, s.detail(), x + 5, ly, w - 18, MUTED, 2);
                }
                addButton(x + 5, sy + rowH - 24, 72, 17, "Teleport", () ->
                        ClientNet.teleportSource(s.kind(), s.refId(), selId, false,
                                ++ClientState.teleportAttempt),
                        !ClientState.searching, BTN_PRIMARY, 0xFFFFFFFF);
                if (tagW > w) { /* very long kind names simply overflow the tag */ }
            }
            sy += rowH;
        }
        return sy;
    }

    // ----------------------------------------------------------------- tabs

    private void renderTabs(GuiGraphics g, int mouseX, int mouseY) {
        int y = devY + devH - 30;
        int x = devX + 8;
        int totalW = devW - 16;
        int tabW = (totalW - (TABS.length - 1) * 4) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            boolean active = TABS[i].equals(tab);
            int tx = x + i * (tabW + 4);
            final int idx = i;
            addButton(tx, y, tabW, 22, TAB_LABELS[i], () -> setTab(TABS[idx]),
                    true, active ? SHELL_DARK : SHELL_LIGHT, active ? 0xFFFFFFFF : TEXT);
        }
    }

    // ------------------------------------------------------ searching overlay

    private void renderSearchingOverlay(GuiGraphics g) {
        int x = centerX;
        int y = contentY;
        int w = centerW;
        int h = contentBottom - contentY;
        g.fill(x, y, x + w, y + h, 0xB32E3B22);

        int cx = x + w / 2;
        int cy = y + h / 2 - 34;
        // Animated spinner: eight dots chasing around a circle.
        long now = System.currentTimeMillis();
        for (int i = 0; i < 8; i++) {
            double angle = (now / 140.0 + i) * (Math.PI / 4.0);
            int dx = cx + (int) Math.round(Math.cos(angle) * 15) - 2;
            int dy = cy + (int) Math.round(Math.sin(angle) * 15) - 2;
            int size = 3 + (i % 3);
            int alpha = 120 + i * 16;
            g.fill(dx, dy, dx + size, dy + size, (alpha << 24) | 0xDFF2C8);
        }

        String stage = ClientState.searchStage.isEmpty() ? "Searching..." : ClientState.searchStage;
        int ty = cy + 30;
        for (FormattedCharSequence line : this.font.split(Component.literal(stage), w - 32)) {
            int lw = this.font.width(line);
            g.drawString(this.font, line, cx - lw / 2, ty, 0xFFFFFFFF, true);
            ty += 11;
        }
        String elapsed = String.format(Locale.ROOT, "%.1fs", ClientState.searchElapsedSeconds());
        g.drawCenteredString(this.font, elapsed, cx, ty + 2, 0xFFEAF5DC);
        addButton(cx - 42, ty + 18, 84, 20, "Cancel", ClientNet::cancelSearch,
                true, 0xFFB5533C, 0xFFFFFFFF);
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        if (ClientState.searching) {
            // Only Cancel (and the header X) respond during a search.
            for (int i = buttons.size() - 1; i >= 0; i--) {
                Btn b = buttons.get(i);
                if (b.enabled && b.hit(mouseX, mouseY)
                        && ("Cancel".equals(b.label) || "X".equals(b.label))) {
                    b.action.run();
                    return true;
                }
            }
            return true;
        }

        // Scrollbar drag start?
        for (Map.Entry<String, ScrollArea> en : scrollAreas.entrySet()) {
            ScrollArea a = en.getValue();
            int trackX = a.x() + a.w() - 8;
            if (mouseX >= trackX && mouseX < trackX + 7
                    && mouseY >= a.y() && mouseY < a.y() + a.h()
                    && a.maxScroll() > 0) {
                dragScrollId = en.getKey();
                int thumbH = thumbHeight(a);
                int thumbY = a.y() + (int) ((a.h() - thumbH)
                        * (getScroll(dragScrollId) / (double) a.maxScroll()));
                dragOffsetY = (mouseY >= thumbY && mouseY < thumbY + thumbH)
                        ? (int) mouseY - thumbY : thumbH / 2;
                dragScrollbarTo(mouseY);
                return true;
            }
        }

        // Search box focus.
        if (searchBoxVisible && searchBox != null) {
            boolean inBox = mouseX >= searchBoxX && mouseX < searchBoxX + searchBoxW
                    && mouseY >= searchBoxY && mouseY < searchBoxY + 18;
            searchBox.setFocused(inBox);
            if (inBox) {
                searchBox.mouseClicked(mouseX, mouseY, button);
                return true;
            }
        }

        for (int i = buttons.size() - 1; i >= 0; i--) {
            Btn b = buttons.get(i);
            if (b.enabled && b.hit(mouseX, mouseY)) {
                b.action.run();
                return true;
            }
        }
        for (int i = rows.size() - 1; i >= 0; i--) {
            RowHit r = rows.get(i);
            if (r.hit(mouseX, mouseY)) {
                r.action().run();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button,
                                double dragX, double dragY) {
        if (dragScrollId != null && button == 0) {
            dragScrollbarTo(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && dragScrollId != null) {
            dragScrollId = null;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void dragScrollbarTo(double mouseY) {
        ScrollArea a = scrollAreas.get(dragScrollId);
        if (a == null || a.maxScroll() <= 0) return;
        int thumbH = thumbHeight(a);
        double travel = Math.max(1, a.h() - thumbH);
        double frac = (mouseY - dragOffsetY - a.y()) / travel;
        frac = Math.max(0.0, Math.min(1.0, frac));
        setScroll(dragScrollId, (int) Math.round(frac * a.maxScroll()));
    }

    private int thumbHeight(ScrollArea a) {
        if (a.contentH() <= 0) return a.h();
        return Math.max(16, (int) ((long) a.h() * a.h() / a.contentH()));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int amount = (int) Math.round(delta * 28);
        if (mouseX >= rightX && mouseX < rightX + rightW
                && mouseY >= contentY && mouseY < contentBottom) {
            scrollRight = clampScroll(scrollRight - amount, rightContentH,
                    contentBottom - contentY);
            return true;
        }
        if (mouseX >= centerX && mouseX < centerX + centerW
                && mouseY >= contentY && mouseY < contentBottom) {
            String id = switch (tab) {
                case "catalog" -> "catalog";
                case "treasures" -> "treasures";
                case "items" -> "items";
                default -> "nearby";
            };
            ScrollArea a = scrollAreas.get(id);
            int max = a == null ? Integer.MAX_VALUE : a.maxScroll();
            setScroll(id, Math.max(0, Math.min(max, getScroll(id) - amount)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    private int getScroll(String id) {
        return switch (id) {
            case "catalog" -> scrollCatalog;
            case "treasures" -> scrollTreasures;
            case "items" -> scrollItems;
            case "right" -> scrollRight;
            default -> scrollNearby;
        };
    }

    private void setScroll(String id, int value) {
        switch (id) {
            case "catalog" -> scrollCatalog = value;
            case "treasures" -> scrollTreasures = value;
            case "items" -> scrollItems = value;
            case "right" -> scrollRight = value;
            default -> scrollNearby = value;
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ClientState.searching) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) onClose();
            return true;
        }
        boolean typing = searchBoxVisible && searchBox != null && searchBox.isFocused();
        if (typing) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                searchBox.setFocused(false);
                return true;
            }
            // While typing, G (and everything else) goes to the search box.
            return searchBox.keyPressed(keyCode, scanCode, modifiers);
        }
        if (Keybinds.OPEN.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_SLASH && searchBoxVisible && searchBox != null) {
            searchBox.setFocused(true);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (searchBoxVisible && searchBox != null && searchBox.isFocused()) {
            return searchBox.charTyped(codePoint, modifiers);
        }
        return super.charTyped(codePoint, modifiers);
    }

    // -------------------------------------------------------------- drawing

    private void addButton(int x, int y, int w, int h, String label, Runnable action,
                           boolean enabled, int bg, int fg) {
        if (w <= 0 || h <= 0) return;
        buttons.add(new Btn(x, y, w, h, label, action, enabled, bg, fg));
    }

    private void drawButton(GuiGraphics g, Btn b, int mouseX, int mouseY) {
        int bg = b.enabled ? b.bg : 0xFFB8B2A0;
        if (b.enabled && b.hit(mouseX, mouseY)) bg = lighten(bg, 18);
        panel(g, b.x, b.y, b.w, b.h, bg, BROWN_DARK);
        String label = trim(b.label, b.w - 6);
        int tw = this.font.width(label);
        g.drawString(this.font, label, b.x + (b.w - tw) / 2,
                b.y + (b.h - 8) / 2, b.enabled ? b.fg : 0xFF6B6552, false);
    }

    private void panel(GuiGraphics g, int x, int y, int w, int h, int bg, int borderColor) {
        g.fill(x, y, x + w, y + h, bg);
        border(g, x, y, w, h, borderColor);
    }

    private void border(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    /** @return width of the drawn tag. */
    private int drawTag(GuiGraphics g, String label, int x, int y, int bg, int fg) {
        int w = this.font.width(label) + 10;
        panel(g, x, y, w, 13, bg, BROWN_DARK);
        g.drawString(this.font, label, x + 5, y + 3, fg, false);
        return w;
    }

    private void drawScrollbar(GuiGraphics g, String id, int x, int y, int h,
                               int contentH, int scroll) {
        if (contentH <= h || h <= 0) return;
        g.fill(x, y, x + 5, y + h, 0xFFE4D9BC);
        ScrollArea a = new ScrollArea(x - 1, y, 7, h, contentH);
        int thumbH = thumbHeight(a);
        int max = contentH - h;
        int thumbY = y + (int) ((h - thumbH) * (scroll / (double) Math.max(1, max)));
        g.fill(x, thumbY, x + 5, thumbY + thumbH, SHELL);
        border(g, x, thumbY, 5, thumbH, SHELL_DARK);
    }

    /** Draws wrapped text; returns pixels consumed. */
    private int drawWrapped(GuiGraphics g, String text, int x, int y, int w,
                            int color, int maxLines) {
        if (text == null || text.isEmpty() || w <= 8) return 0;
        List<FormattedCharSequence> lines =
                this.font.split(Component.literal(text), w);
        int n = Math.min(lines.size(), maxLines);
        for (int i = 0; i < n; i++) {
            g.drawString(this.font, lines.get(i), x, y + i * 10, color, false);
        }
        return n * 10;
    }

    private String trim(String text, int maxWidth) {
        if (text == null) return "";
        if (maxWidth <= 4) return "";
        if (this.font.width(text) <= maxWidth) return text;
        return this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - 6)) + "..";
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static int clampScroll(int scroll, int contentH, int viewH) {
        return clamp(scroll, 0, Math.max(0, contentH - Math.max(0, viewH)));
    }

    private static int lighten(int argb, int amount) {
        int a = argb & 0xFF000000;
        int r = Math.min(255, ((argb >> 16) & 0xFF) + amount);
        int gg = Math.min(255, ((argb >> 8) & 0xFF) + amount);
        int b = Math.min(255, (argb & 0xFF) + amount);
        return a | (r << 16) | (gg << 8) | b;
    }

    // --------------------------------------------------------------- colors

    static int seasonColor(String season) {
        if (season == null) return 0xFFB8B2A0;
        return switch (season.toLowerCase(Locale.ROOT)) {
            case "spring" -> 0xFFB7E4A8;   // light green
            case "summer" -> 0xFFFFE066;   // yellow
            case "fall", "autumn" -> 0xFFF2A65A; // orange
            case "winter" -> 0xFFA8E6E6;   // aqua
            default -> 0xFFB8B2A0;
        };
    }

    private int seasonFilterColor(String filter) {
        if (filter == null || "Any".equals(filter) || "Now".equals(filter)) return BTN_BG;
        return seasonColor(filter);
    }

    static int sourceKindColor(String kind) {
        if (kind == null) return 0xFF8A6D3B;
        String k = kind.toLowerCase(Locale.ROOT);
        if (k.contains("chest") || k.contains("loot") || k.contains("treasure")) return 0xFFD9A400;
        if (k.contains("mob") || k.contains("entity") || k.contains("drop")) return 0xFFC0392B;
        if (k.contains("villager") || k.contains("trade")) return 0xFF4E9A51;
        if (k.contains("fish")) return 0xFF3E7CB1;
        if (k.contains("archaeolog") || k.contains("brush") || k.contains("suspicious")) return 0xFF8A5A33;
        if (k.contains("nearby")) return 0xFF2AA8A0;
        if (k.contains("block") || k.contains("mine") || k.contains("harvest")
                || k.contains("plant") || k.contains("wild") || k.contains("biome")) return 0xFF5B9A3C;
        if (k.contains("structure")) return 0xFF7D5BA6;
        return 0xFF8A6D3B;
    }

    /** Chance may arrive as a fraction (0..1) or a percent (0..100). */
    static double chancePercent(double chance) {
        if (chance <= 0) return 0;
        return chance <= 1.0 ? chance * 100.0 : chance;
    }

    static int chanceColor(double chance) {
        double pct = chancePercent(chance);
        if (pct <= 0) return 0x9A937F;
        if (pct >= 30) return 0x2E9E3F;
        if (pct >= 10) return 0xC7A400;
        if (pct >= 3) return 0xE07B24;
        return 0x9B59D0;
    }

    static String formatChance(double chance) {
        double pct = chancePercent(chance);
        if (pct <= 0) return "-";
        if (pct >= 10) return Math.round(pct) + "%";
        return String.format(Locale.ROOT, "%.1f%%", pct);
    }

    static String formatDist(double dist) {
        if (dist < 0) return "?m";
        return Math.round(dist) + "m";
    }

    private static String modOf(String id) {
        if (id == null) return "";
        int i = id.indexOf(':');
        return i > 0 ? id.substring(0, i) : "";
    }

    private static String pathOf(String id) {
        if (id == null) return "";
        int i = id.indexOf(':');
        return i >= 0 ? id.substring(i + 1) : id;
    }
}
