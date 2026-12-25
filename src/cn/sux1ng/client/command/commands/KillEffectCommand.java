package cn.sux1ng.client.command.commands;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.command.Command;
import cn.sux1ng.client.mod.mods.render.KillEffectMod;
import cn.sux1ng.client.mod.mods.render.SlashEffectMod;
import cn.sux1ng.client.ui.ClientLanguage;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;

/** Chat shortcut `.killeffect [finisher|victory|eclipse|slash]` / `.ke [...]` for instant kill &amp; Champions victory previews. */
public class KillEffectCommand extends Command {
    public KillEffectCommand() {
        super(new String[]{"killeffect", "ke"});
    }

    @Override
    public void run(String[] args) {
        if (MeowClient.modManager == null) return;
        String arg = args.length > 0 ? args[0].toLowerCase(java.util.Locale.ROOT) : "";
        if ("slash".equals(arg)) {
            SlashEffectMod slash = MeowClient.modManager.getByClass(SlashEffectMod.class);
            if (slash == null) return;
            if (!slash.isEnable()) slash.setEnable(true);
            slash.triggerPreview();
            print("\u00a7d[MeowClient] \u00a7f" + ClientLanguage.module(slash) + " \u00a77" + slash.style.getValue());
            return;
        }
        KillEffectMod mod = MeowClient.modManager.getByClass(KillEffectMod.class);
        if (mod == null) return;
        if (!mod.isEnable()) mod.setEnable(true);

        if ("victory".equals(arg) || "2023".equals(arg) || "2021".equals(arg)) {
            if ("2021".equals(arg)) mod.victoryMode.setValue("Champions2021");
            else if ("2023".equals(arg)) mod.victoryMode.setValue("Champions2023");
            mod.triggerPreviewVictory();
            print("\u00a7d[MeowClient] \u00a7f" + ClientLanguage.module(mod) + " \u00a77" + mod.getVictoryLabel());
            return;
        }
        if ("eclipse".equals(arg) || "giant".equals(arg)) {
            mod.victoryMode.setValue("Champions2021");
            mod.triggerPreviewEclipse();
            print("\u00a7d[MeowClient] \u00a7f" + ClientLanguage.module(mod) + " \u00a77" + mod.getVictoryLabel());
            return;
        }

        boolean finisher = "finisher".equals(arg) || "ace".equals(arg) || "f".equals(arg);
        String styleCandidate = finisher ? (args.length > 1 ? args[1] : "") : arg;
        if (!styleCandidate.isEmpty()) {
            for (String s : mod.style.getModes()) {
                if (s.equalsIgnoreCase(styleCandidate)) {
                    mod.style.setValue(s);
                    break;
                }
            }
        }
        if (finisher) {
            mod.triggerPreviewFinisher();
        } else {
            mod.triggerPreviewKill();
        }
        print("\u00a7d[MeowClient] \u00a7f" + ClientLanguage.module(mod) + " \u00a77"
                + (finisher ? (mod.style.getValue() + " Finisher") : (mod.style.getValue() + " #" + mod.getBannerStreak())));
    }

    private static void print(String msg) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.ingameGUI != null && mc.ingameGUI.getChatGUI() != null) {
            mc.ingameGUI.getChatGUI().printChatMessage(new ChatComponentText(msg));
        }
    }
}
