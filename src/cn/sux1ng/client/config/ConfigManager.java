package cn.sux1ng.client.config;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.config.configs.ClientConfig;
import cn.sux1ng.client.config.configs.ModConfig;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Coordinates client settings, active module settings, and named Config Profiles
 * stored under {@code MeowClient/config/profiles/<name>.json}.
 */
public class ConfigManager {
    public static final String DEFAULT_PROFILE = "Default";

    private final ClientConfig clientConfig = new ClientConfig();
    private final ModConfig modConfig = new ModConfig();
    private final List<Config> configs = new ArrayList<Config>() {
        {
            add(clientConfig);
            add(modConfig);
        }
    };
    private String activeProfile = DEFAULT_PROFILE;

    public void load() {
        cn.sux1ng.client.mod.mods.draw.NotificationsMod.setSuppressSounds(true);
        try {
            for (Config config : configs) {
                config.load();
            }
        } finally {
            cn.sux1ng.client.mod.mods.draw.NotificationsMod.setSuppressSounds(false);
        }
    }

    public void save() {
        for (Config config : configs) {
            config.save();
        }
    }

    public void saveClientSettings() {
        clientConfig.save();
    }

    public void activatePendingModules() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null && mc.theWorld != null) {
            cn.sux1ng.client.mod.mods.draw.NotificationsMod.setSuppressSounds(true);
            try {
                modConfig.activatePendingModules();
            } finally {
                cn.sux1ng.client.mod.mods.draw.NotificationsMod.setSuppressSounds(false);
            }
        }
    }

    public String getActiveProfile() {
        return activeProfile == null || activeProfile.isEmpty() ? DEFAULT_PROFILE : activeProfile;
    }

    public void setActiveProfileName(String name) {
        String clean = sanitizeProfileName(name);
        this.activeProfile = clean.isEmpty() ? DEFAULT_PROFILE : clean;
    }

    public Path profilesDir() {
        return modConfig.getPath().getParent().resolve("profiles");
    }

    private boolean isLiveProfilesDir(Path dir) {
        if (dir == null) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.mcDataDir == null) return false;
        return dir.equals(profilesDir());
    }

    public static String sanitizeProfileName(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder();
        String trimmed = raw.trim();
        for (int i = 0; i < trimmed.length() && sb.length() < 28; i++) {
            char c = trimmed.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == ' ') {
                sb.append(c);
            }
        }
        String clean = sb.toString().trim();
        if (clean.equals(".") || clean.equals("..")) return "";
        return clean;
    }

    public List<String> listProfiles() {
        return listProfilesIn(profilesDir());
    }

    public List<String> listProfilesIn(Path dir) {
        List<String> custom = new ArrayList<>();
        if (dir != null && Files.isDirectory(dir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.json")) {
                for (Path p : stream) {
                    String fn = p.getFileName().toString();
                    String base = fn.substring(0, fn.length() - 5);
                    if (!base.isEmpty() && !DEFAULT_PROFILE.equalsIgnoreCase(base)) {
                        custom.add(base);
                    }
                }
            } catch (IOException ignored) {
            }
        }
        Collections.sort(custom, String.CASE_INSENSITIVE_ORDER);
        List<String> out = new ArrayList<>(custom.size() + 1);
        out.add(DEFAULT_PROFILE);
        out.addAll(custom);
        return out;
    }

    public boolean saveProfile(String rawName) {
        return saveProfileIn(profilesDir(), rawName, MeowClient.modManager == null ? Collections.emptyList() : MeowClient.modManager.getMods());
    }

    public boolean saveProfileIn(Path dir, String rawName, List<? extends Mod> modules) {
        String name = sanitizeProfileName(rawName);
        if (name.isEmpty()) return false;
        try {
            if (DEFAULT_PROFILE.equalsIgnoreCase(name)) {
                activeProfile = DEFAULT_PROFILE;
                if (isLiveProfilesDir(dir)) {
                    modConfig.save();
                    clientConfig.save();
                } else {
                    modConfig.saveTo(dir.resolve(DEFAULT_PROFILE + ".json"), modules);
                }
                return true;
            }
            Files.createDirectories(dir);
            modConfig.saveTo(dir.resolve(name + ".json"), modules);
            activeProfile = name;
            if (isLiveProfilesDir(dir)) {
                modConfig.save();
                clientConfig.save();
            }
            return true;
        } catch (IOException | RuntimeException failure) {
            System.err.println("Profile save failed (" + name + "): " + failure.getMessage());
            return false;
        }
    }

    public boolean loadProfile(String rawName) {
        return loadProfileIn(profilesDir(), rawName, MeowClient.modManager == null ? Collections.emptyList() : MeowClient.modManager.getMods());
    }

    public boolean loadProfileIn(Path dir, String rawName, List<? extends Mod> modules) {
        String name = sanitizeProfileName(rawName);
        if (name.isEmpty()) return false;
        boolean live = isLiveProfilesDir(dir);
        Path target = DEFAULT_PROFILE.equalsIgnoreCase(name)
                ? (live ? modConfig.getPath() : dir.resolve(DEFAULT_PROFILE + ".json"))
                : dir.resolve(name + ".json");
        if (!Files.exists(target)) return false;
        try {
            modConfig.loadFrom(target, modules);
            activatePendingModules();
            activeProfile = DEFAULT_PROFILE.equalsIgnoreCase(name) ? DEFAULT_PROFILE : name;
            if (live) {
                modConfig.save();
                clientConfig.save();
            }
            return true;
        } catch (IOException | RuntimeException failure) {
            System.err.println("Profile load failed (" + name + "): " + failure.getMessage());
            return false;
        }
    }

    public boolean deleteProfile(String rawName) {
        return deleteProfileIn(profilesDir(), rawName);
    }

    public boolean deleteProfileIn(Path dir, String rawName) {
        String name = sanitizeProfileName(rawName);
        if (name.isEmpty() || DEFAULT_PROFILE.equalsIgnoreCase(name)) return false;
        Path target = dir.resolve(name + ".json");
        try {
            boolean removed = Files.deleteIfExists(target);
            if (removed && name.equalsIgnoreCase(activeProfile)) {
                activeProfile = DEFAULT_PROFILE;
                if (isLiveProfilesDir(dir)) {
                    clientConfig.save();
                }
            }
            return removed;
        } catch (IOException failure) {
            System.err.println("Profile delete failed (" + name + "): " + failure.getMessage());
            return false;
        }
    }

    /** Resets all module values, keybinds, and enabled flags back to fresh client defaults. */
    public void resetModulesToDefaults() {
        if (MeowClient.modManager == null) return;
        ModManager fresh = new ModManager();
        fresh.load();
        com.google.gson.JsonObject defaults = modConfig.serializeModules(fresh.getMods());
        for (Mod mod : MeowClient.modManager.getMods()) {
            if (mod.isEnable()) {
                try {
                    mod.setEnable(false);
                } catch (RuntimeException ignored) {
                }
            }
        }
        modConfig.restoreSettings(defaults, MeowClient.modManager.getMods());
        activatePendingModules();
        activeProfile = DEFAULT_PROFILE;
        save();
    }
}
