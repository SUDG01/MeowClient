package cn.sux1ng.client.command.commands;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.command.Command;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.ui.ClientLanguage;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;

/** Chat shortcut `.hide <module|reset|list>` to toggle a module's visibility in ArrayList. */
public class HideCommand extends Command {
    public HideCommand() {
        super(new String[]{"hide", "al", "arraylist"});
    }

    @Override
    public void run(String[] args) {
        if (MeowClient.modManager == null) return;
        if (args.length == 0) {
            say("\u00a7e" + ClientLanguage.ui("Usage") + ": .hide <module | list | reset>");
            return;
        }
        if ("reset".equalsIgnoreCase(args[0])) {
            for (Mod m : MeowClient.modManager.getMods()) m.setShownInArrayList(true);
            if (MeowClient.configManager != null) MeowClient.configManager.save();
            say("\u00a7a[ArrayList] " + ClientLanguage.ui("Reset all"));
            return;
        }
        if ("list".equalsIgnoreCase(args[0])) {
            StringBuilder hidden = new StringBuilder();
            for (Mod m : MeowClient.modManager.getMods()) {
                if (!m.isShownInArrayList()) {
                    if (hidden.length() > 0) hidden.append(", ");
                    hidden.append(ClientLanguage.module(m));
                }
            }
            say("\u00a7b[ArrayList] " + ClientLanguage.ui("Hidden") + ": "
                    + (hidden.length() == 0 ? ClientLanguage.ui("None") : hidden.toString()));
            return;
        }
        Mod mod = MeowClient.modManager.getByName(args[0]);
        if (mod == null) {
            say("\u00a7c" + ClientLanguage.ui("Module not found") + ": " + args[0]);
            return;
        }
        boolean next = !mod.isShownInArrayList();
        mod.setShownInArrayList(next);
        if (MeowClient.configManager != null) MeowClient.configManager.save();
        say("\u00a7d[ArrayList] \u00a7f" + ClientLanguage.module(mod) + " \u00a77-> "
                + (next ? "\u00a7a" + ClientLanguage.ui("Shown") : "\u00a7c" + ClientLanguage.ui("Hidden")));
    }

    private static void say(String msg) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.ingameGUI != null && mc.ingameGUI.getChatGUI() != null) {
            mc.ingameGUI.getChatGUI().printChatMessage(new ChatComponentText(msg));
        }
    }
}
