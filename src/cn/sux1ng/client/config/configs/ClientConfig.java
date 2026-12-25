package cn.sux1ng.client.config.configs;

import cn.sux1ng.client.config.Config;
import cn.sux1ng.client.gui.ClickGuiState;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.ui.HudLayout;
import cn.sux1ng.client.input.HighPollingInput;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Client-wide display settings, kept separate from module configuration. */
public class ClientConfig extends Config {
    public ClientConfig() { super("Client"); }

    @Override
    public void load() {
        try {
            loadFrom(getPath());
        } catch (IOException | RuntimeException failure) {
            ClientLanguage.setChinese(false);
            HudLayout.resetAll();
            ClickGuiState.reset();
            HighPollingInput.setEnabled(true);
            System.err.println("Client settings load failed: " + failure.getMessage());
        }
    }

    public void loadFrom(Path path) throws IOException {
        ClientLanguage.setChinese(false);
        HudLayout.resetAll();
        ClickGuiState.reset();
        HighPollingInput.setEnabled(true);
        if (!Files.exists(path)) return;
        JsonElement parsed = new JsonParser().parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
        if (parsed == null || !parsed.isJsonObject()) return;
        JsonObject object = parsed.getAsJsonObject();
        if (object.has("Chinese")) ClientLanguage.setChinese(object.get("Chinese").getAsBoolean());
        if (object.has("RawInput")) HighPollingInput.setEnabled(object.get("RawInput").getAsBoolean());
        if (object.has("HUD") && object.get("HUD").isJsonObject()) HudLayout.restore(object.getAsJsonObject("HUD"));
        if (object.has("ClickGUI") && object.get("ClickGUI").isJsonObject()) ClickGuiState.restore(object.getAsJsonObject("ClickGUI"));
        if (object.has("ActiveProfile") && cn.sux1ng.client.MeowClient.configManager != null) {
            cn.sux1ng.client.MeowClient.configManager.setActiveProfileName(object.get("ActiveProfile").getAsString());
        }
    }

    @Override
    public void save() {
        try {
            saveTo(getPath());
        } catch (IOException failure) {
            throw new RuntimeException("Could not save client settings", failure);
        }
    }

    public void saveTo(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        JsonObject object = new JsonObject();
        object.addProperty("Chinese", ClientLanguage.isChinese());
        object.addProperty("RawInput", HighPollingInput.isEnabled());
        object.add("HUD", HudLayout.serialize());
        object.add("ClickGUI", ClickGuiState.serialize());
        if (cn.sux1ng.client.MeowClient.configManager != null) {
            object.addProperty("ActiveProfile", cn.sux1ng.client.MeowClient.configManager.getActiveProfile());
        }
        Path temporary = Files.createTempFile(path.getParent(), "Client-", ".tmp");
        try {
            Files.write(temporary, new GsonBuilder().setPrettyPrinting().create()
                    .toJson(object).getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
