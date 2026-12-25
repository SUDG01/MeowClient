package cn.sux1ng.client.command.commands;

import cn.sux1ng.client.command.Command;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.util.FakePlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;

import java.util.Locale;

/**
 * Chat command {@code .fakeplayer} / {@code .fp} for spawning a client-side practice target
 * to test 1.7 HitColor, KillEffect, VictoryEffect, combos, and knockback safely.
 */
public final class FakePlayerCommand extends Command {
    public FakePlayerCommand() {
        super(new String[]{"fakeplayer", "fp"});
    }

    @Override
    public void run(String[] args) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return;

        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "spawn";
        if ("clear".equals(sub) || "remove".equals(sub) || "off".equals(sub)) {
            boolean removed = FakePlayer.clear(mc);
            print(removed
                    ? "\u00a7d[MeowClient] \u00a7f" + ClientLanguage.ui("FakePlayer removed")
                    : "\u00a7d[MeowClient] \u00a77" + ClientLanguage.ui("No active FakePlayer"));
            return;
        }
        if ("invuln".equals(sub) || "god".equals(sub)) {
            if (FakePlayer.get() == null) {
                FakePlayer.spawn(mc, true);
                print("\u00a7d[MeowClient] \u00a7f" + ClientLanguage.ui("FakePlayer spawned (Invulnerable)"));
            } else {
                boolean next = !FakePlayer.isInvulnerableMode();
                FakePlayer.setInvulnerableMode(next);
                print("\u00a7d[MeowClient] \u00a7f" + ClientLanguage.ui(
                        next ? "FakePlayer invulnerability: ON" : "FakePlayer invulnerability: OFF"));
            }
            return;
        }
        // Default: spawn / respawn damageable FakePlayer
        FakePlayer.spawn(mc, false);
        print("\u00a7d[MeowClient] \u00a7f" + ClientLanguage.ui("FakePlayer spawned")
                + " \u00a77(.fp invuln | .fp clear)");
    }

    private static void print(String msg) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.ingameGUI != null && mc.ingameGUI.getChatGUI() != null) {
            mc.ingameGUI.getChatGUI().printChatMessage(new ChatComponentText(msg));
        }
    }
}
