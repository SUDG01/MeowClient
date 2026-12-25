package cn.sux1ng.client.command.commands;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.command.Command;
import cn.sux1ng.client.mod.mods.render.KillEffectMod;
import cn.sux1ng.client.mod.mods.render.WarpTransitionMod;
import cn.sux1ng.client.ui.ClientLanguage;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;

import java.util.Locale;

/** Chat command {@code .victory [2023|2021|eclipse|stop]} / {@code .ve} and {@code .warp} preview shortcut. */
public final class VictoryCommand extends Command {
    public VictoryCommand() {
        super(new String[]{"victory", "ve", "warp"});
    }

    @Override
    public void run(String[] args) {
        if (MeowClient.modManager == null) return;
        String arg = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if ("warp".equals(arg)) {
            WarpTransitionMod warp = MeowClient.modManager.getByClass(WarpTransitionMod.class);
            if (warp != null) {
                if (!warp.isEnable()) warp.setEnable(true);
                warp.triggerPreview();
                print("\u00a7d[MeowClient] \u00a7f" + ClientLanguage.module(warp) + " \u00a77Preview");
            }
            return;
        }
        KillEffectMod mod = MeowClient.modManager.getByClass(KillEffectMod.class);
        if (mod == null) return;
        if ("stop".equals(arg) || "clear".equals(arg)) {
            mod.stopVictory();
            print("\u00a7d[MeowClient] \u00a77" + ClientLanguage.ui("VictoryEffect stopped"));
            return;
        }
        if (!mod.isEnable()) mod.setEnable(true);
        if ("2021".equals(arg) || "orb".equals(arg)) {
            mod.victoryMode.setValue("Champions2021");
            mod.triggerPreviewVictory();
        } else if ("eclipse".equals(arg) || "giant".equals(arg)) {
            mod.victoryMode.setValue("Champions2021");
            mod.triggerPreviewEclipse();
        } else if ("2023".equals(arg) || "trophy".equals(arg)) {
            mod.victoryMode.setValue("Champions2023");
            mod.triggerPreviewVictory();
        } else {
            mod.triggerPreviewVictory();
        }
        print("\u00a7d[MeowClient] \u00a7f" + ClientLanguage.module(mod) + " \u00a77" + mod.getVictoryLabel());
    }

    private static void print(String msg) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.ingameGUI != null && mc.ingameGUI.getChatGUI() != null) {
            mc.ingameGUI.getChatGUI().printChatMessage(new ChatComponentText(msg));
        }
    }
}
