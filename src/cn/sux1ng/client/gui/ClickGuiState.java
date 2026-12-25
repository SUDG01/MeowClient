package cn.sux1ng.client.gui;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Shared persistent session & config state for both ClickGUI layouts (Windowed {@code CSGOGui}
 * and Dropdown {@code ClickGUI}), so reopening ClickGUI resumes the exact category, selected
 * module, scroll position, expanded module drawers, and filter state.
 */
public final class ClickGuiState {
    public static final class PanelLayout {
        public float x;
        public float y;
        public boolean hasPosition;
        public boolean expanded = true;

        public PanelLayout() {}

        public PanelLayout(float x, float y, boolean hasPosition, boolean expanded) {
            this.x = x;
            this.y = y;
            this.hasPosition = hasPosition;
            this.expanded = expanded;
        }
    }

    // Shared favorites
    private static final Set<String> favorites = new LinkedHashSet<>();

    // Windowed (CSGOGui) state
    private static boolean hasWindowState;
    private static Category windowCategory = Category.COMBAT;
    private static String windowSelectedMod;
    private static boolean windowActiveOnly;
    private static boolean windowFavoritesOnly;
    private static float windowListScroll;
    private static float windowSettingsScroll;
    private static String windowExpandedColor;
    private static boolean hasWindowPos;
    private static int windowX;
    private static int windowY;

    // Panels (Dropdown ClickGUI) state
    private static boolean hasPanelsState;
    private static boolean panelsFavoritesOnly;
    private static final Map<String, PanelLayout> panelLayouts = new LinkedHashMap<>();
    private static final Set<String> extendedModules = new LinkedHashSet<>();
    private static final Map<String, String> panelExpandedColors = new LinkedHashMap<>();
    private static float panelsScrollX;
    private static float panelsScrollY;

    private ClickGuiState() {}

    public static synchronized void reset() {
        favorites.clear();

        hasWindowState = false;
        windowCategory = Category.COMBAT;
        windowSelectedMod = null;
        windowActiveOnly = false;
        windowFavoritesOnly = false;
        windowListScroll = 0f;
        windowSettingsScroll = 0f;
        windowExpandedColor = null;
        hasWindowPos = false;
        windowX = 0;
        windowY = 0;

        hasPanelsState = false;
        panelsFavoritesOnly = false;
        panelLayouts.clear();
        extendedModules.clear();
        panelExpandedColors.clear();
        panelsScrollX = 0f;
        panelsScrollY = 0f;
    }

    // ==================== Favorites ====================

    public static synchronized boolean isFavorite(Mod mod) {
        return mod != null && isFavorite(mod.getName());
    }

    public static synchronized boolean isFavorite(String modName) {
        return modName != null && favorites.contains(modName);
    }

    public static synchronized boolean toggleFavorite(Mod mod) {
        return mod != null && toggleFavorite(mod.getName());
    }

    public static synchronized boolean toggleFavorite(String modName) {
        if (modName == null || modName.isEmpty()) return false;
        if (favorites.contains(modName)) {
            favorites.remove(modName);
            return false;
        }
        favorites.add(modName);
        return true;
    }

    public static synchronized void setFavorite(String modName, boolean fav) {
        if (modName == null || modName.isEmpty()) return;
        if (fav) favorites.add(modName);
        else favorites.remove(modName);
    }

    public static synchronized Set<String> favoritesSnapshot() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(favorites));
    }

    public static synchronized boolean windowFavoritesOnly() { return windowFavoritesOnly; }
    public static synchronized void setWindowFavoritesOnly(boolean value) { windowFavoritesOnly = value; }
    public static synchronized boolean panelsFavoritesOnly() { return panelsFavoritesOnly; }
    public static synchronized void setPanelsFavoritesOnly(boolean value) { panelsFavoritesOnly = value; }

    // ==================== Windowed State ====================

    public static synchronized void captureWindow(
            Category category, Mod selected, boolean activeOnly,
            float listScroll, float settingsScroll, String expandedColor,
            boolean customPos, int wx, int wy) {
        hasWindowState = true;
        windowCategory = category != null ? category : Category.COMBAT;
        windowSelectedMod = selected != null ? selected.getName() : null;
        windowActiveOnly = activeOnly;
        windowListScroll = Math.max(0f, listScroll);
        windowSettingsScroll = Math.max(0f, settingsScroll);
        windowExpandedColor = expandedColor;
        hasWindowPos = customPos;
        windowX = wx;
        windowY = wy;
    }

    public static synchronized boolean hasWindowState() { return hasWindowState; }
    public static synchronized Category windowCategory() { return windowCategory; }
    public static synchronized String windowSelectedMod() { return windowSelectedMod; }
    public static synchronized boolean windowActiveOnly() { return windowActiveOnly; }
    public static synchronized float windowListScroll() { return windowListScroll; }
    public static synchronized float windowSettingsScroll() { return windowSettingsScroll; }
    public static synchronized String windowExpandedColor() { return windowExpandedColor; }
    public static synchronized boolean hasWindowPos() { return hasWindowPos; }
    public static synchronized int windowX() { return windowX; }
    public static synchronized int windowY() { return windowY; }

    // ==================== Panels State ====================

    public static synchronized void capturePanels(
            Map<String, PanelLayout> layouts,
            Set<String> expandedMods,
            Map<String, String> expandedColors,
            float scrollX, float scrollY) {
        hasPanelsState = true;
        panelLayouts.clear();
        if (layouts != null) panelLayouts.putAll(layouts);
        extendedModules.clear();
        if (expandedMods != null) extendedModules.addAll(expandedMods);
        panelExpandedColors.clear();
        if (expandedColors != null) panelExpandedColors.putAll(expandedColors);
        panelsScrollX = Math.max(0f, scrollX);
        panelsScrollY = Math.max(0f, scrollY);
    }

    public static synchronized boolean hasPanelsState() { return hasPanelsState; }
    public static synchronized PanelLayout panelLayout(Category category) {
        return category == null ? null : panelLayouts.get(category.name());
    }
    public static synchronized boolean isModuleExtended(String modName) {
        return modName != null && extendedModules.contains(modName);
    }
    public static synchronized String panelExpandedColor(String modName) {
        return modName == null ? null : panelExpandedColors.get(modName);
    }
    public static synchronized Set<String> extendedModulesSnapshot() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(extendedModules));
    }
    public static synchronized float panelsScrollX() { return panelsScrollX; }
    public static synchronized float panelsScrollY() { return panelsScrollY; }

    // ==================== JSON Serialization ====================

    public static synchronized JsonObject serialize() {
        JsonObject root = new JsonObject();

        JsonArray favArr = new JsonArray();
        for (String name : favorites) favArr.add(new com.google.gson.JsonPrimitive(name));
        root.add("favorites", favArr);

        JsonObject win = new JsonObject();
        win.addProperty("hasState", hasWindowState);
        win.addProperty("category", windowCategory.name());
        if (windowSelectedMod != null) win.addProperty("selected", windowSelectedMod);
        win.addProperty("activeOnly", windowActiveOnly);
        win.addProperty("favoritesOnly", windowFavoritesOnly);
        win.addProperty("listScroll", windowListScroll);
        win.addProperty("settingsScroll", windowSettingsScroll);
        if (windowExpandedColor != null) win.addProperty("expandedColor", windowExpandedColor);
        if (hasWindowPos) {
            win.addProperty("x", windowX);
            win.addProperty("y", windowY);
        }
        root.add("window", win);

        JsonObject panels = new JsonObject();
        panels.addProperty("hasState", hasPanelsState);
        panels.addProperty("favoritesOnly", panelsFavoritesOnly);
        panels.addProperty("scrollX", panelsScrollX);
        panels.addProperty("scrollY", panelsScrollY);
        JsonObject cats = new JsonObject();
        for (Map.Entry<String, PanelLayout> entry : panelLayouts.entrySet()) {
            PanelLayout pl = entry.getValue();
            JsonObject co = new JsonObject();
            co.addProperty("expanded", pl.expanded);
            if (pl.hasPosition) {
                co.addProperty("x", pl.x);
                co.addProperty("y", pl.y);
            }
            cats.add(entry.getKey(), co);
        }
        panels.add("categories", cats);

        JsonArray extArr = new JsonArray();
        for (String name : extendedModules) extArr.add(new com.google.gson.JsonPrimitive(name));
        panels.add("extendedModules", extArr);

        if (!panelExpandedColors.isEmpty()) {
            JsonObject colObj = new JsonObject();
            for (Map.Entry<String, String> entry : panelExpandedColors.entrySet()) {
                colObj.addProperty(entry.getKey(), entry.getValue());
            }
            panels.add("expandedColors", colObj);
        }
        root.add("panels", panels);
        return root;
    }

    public static synchronized void restore(JsonObject root) {
        reset();
        if (root == null) return;

        if (root.has("favorites") && root.get("favorites").isJsonArray()) {
            for (JsonElement el : root.getAsJsonArray("favorites")) {
                if (el != null && el.isJsonPrimitive()) {
                    String favName = el.getAsString();
                    if (favName != null && !favName.isEmpty()) favorites.add(favName);
                }
            }
        }

        if (root.has("window") && root.get("window").isJsonObject()) {
            JsonObject win = root.getAsJsonObject("window");
            hasWindowState = win.has("hasState") && win.get("hasState").getAsBoolean();
            if (win.has("category")) {
                try {
                    windowCategory = Category.valueOf(win.get("category").getAsString());
                } catch (IllegalArgumentException ignored) {
                    windowCategory = Category.COMBAT;
                }
            }
            if (win.has("selected") && !win.get("selected").isJsonNull()) {
                windowSelectedMod = win.get("selected").getAsString();
            }
            if (win.has("activeOnly")) windowActiveOnly = win.get("activeOnly").getAsBoolean();
            if (win.has("favoritesOnly")) windowFavoritesOnly = win.get("favoritesOnly").getAsBoolean();
            if (win.has("listScroll")) windowListScroll = Math.max(0f, win.get("listScroll").getAsFloat());
            if (win.has("settingsScroll")) windowSettingsScroll = Math.max(0f, win.get("settingsScroll").getAsFloat());
            if (win.has("expandedColor") && !win.get("expandedColor").isJsonNull()) {
                windowExpandedColor = win.get("expandedColor").getAsString();
            }
            if (win.has("x") && win.has("y")) {
                hasWindowPos = true;
                windowX = win.get("x").getAsInt();
                windowY = win.get("y").getAsInt();
            }
        }

        if (root.has("panels") && root.get("panels").isJsonObject()) {
            JsonObject panels = root.getAsJsonObject("panels");
            hasPanelsState = panels.has("hasState") && panels.get("hasState").getAsBoolean();
            if (panels.has("favoritesOnly")) panelsFavoritesOnly = panels.get("favoritesOnly").getAsBoolean();
            if (panels.has("scrollX")) panelsScrollX = Math.max(0f, panels.get("scrollX").getAsFloat());
            if (panels.has("scrollY")) panelsScrollY = Math.max(0f, panels.get("scrollY").getAsFloat());
            if (panels.has("categories") && panels.get("categories").isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : panels.getAsJsonObject("categories").entrySet()) {
                    if (!entry.getValue().isJsonObject()) continue;
                    JsonObject co = entry.getValue().getAsJsonObject();
                    PanelLayout pl = new PanelLayout();
                    if (co.has("expanded")) pl.expanded = co.get("expanded").getAsBoolean();
                    if (co.has("x") && co.has("y")) {
                        pl.x = co.get("x").getAsFloat();
                        pl.y = co.get("y").getAsFloat();
                        pl.hasPosition = true;
                    }
                    panelLayouts.put(entry.getKey(), pl);
                }
            }
            if (panels.has("extendedModules") && panels.get("extendedModules").isJsonArray()) {
                for (JsonElement el : panels.getAsJsonArray("extendedModules")) {
                    if (el != null && el.isJsonPrimitive()) extendedModules.add(el.getAsString());
                }
            }
            if (panels.has("expandedColors") && panels.get("expandedColors").isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : panels.getAsJsonObject("expandedColors").entrySet()) {
                    if (entry.getValue() != null && entry.getValue().isJsonPrimitive()) {
                        panelExpandedColors.put(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            }
        }
    }
}
