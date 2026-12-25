package cn.sux1ng.client.ui.notification;

import cn.sux1ng.client.mod.mods.draw.LogoMod;
import cn.sux1ng.client.mod.mods.draw.NotificationsMod;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.vulkan.VkUiRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

import java.util.concurrent.CopyOnWriteArrayList;

public class NotificationManager {
    private static final CopyOnWriteArrayList<Notification> notifications = new CopyOnWriteArrayList<>();

    public static void show(String title, String description, NotificationType type) {
        show(title, description, type, true);
    }

    public static void show(String title, String description, NotificationType type, boolean mirrorToIsland) {
        if (mirrorToIsland) {
            // Mirror module state alerts to the Dynamic Island capsule regardless of toast visibility.
            LogoMod.notifyIsland(title, description, type != NotificationType.ERROR);
        }
        if (!NotificationsMod.isShowingNotifications()) {
            return;
        }
        long duration = 2000 + (description == null ? 0 : description.length() * 20L);
        notifications.add(new Notification(title, description, type, duration));
        while (notifications.size() > 5) notifications.remove(0);
    }

    public static void clear() {
        notifications.clear();
    }

    public static int activeCount() {
        return notifications.size();
    }

    public static void render() {
        if (!NotificationsMod.isShowingNotifications() || notifications.isEmpty()) return;
        if (UiContext.defaultBackend() == null) VkUiRenderer.installDefault();
        try (UiContext.Scope frame = UiContext.begin(VkUiRenderer.currentViewport())) {
            ScaledResolution sr = new ScaledResolution(Minecraft.getMinecraft());
            float bottomY = sr.getScaledHeight() - 42f;
            for (Notification notification : notifications) {
                notification.render(bottomY);
                if (notification.shouldDelete()) {
                    notifications.remove(notification);
                }
                bottomY -= (notification.cardHeight() + 6f);
            }
        }
    }
}
