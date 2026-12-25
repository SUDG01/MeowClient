package cn.sux1ng.client.mod.mods.draw;

import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;
import org.lwjgl.input.Keyboard;

public class ClickGUIMod extends Mod {

    // Keep historical config keys while displaying localized layout names.
    public static ModeValue style = new ModeValue("Style", "CSGO", new String[]{"Dropdown", "CSGO"});
    public static ModeValue theme = new ModeValue("Theme", "MeowClient", new String[]{"MeowClient", "Skeet", "Light"});
    public static BooleanValue frosted = new BooleanValue("Frosted", true);
    public static NumberValue glassOpacity = new NumberValue("GlassOpacity", 0.56, 0.30, 0.88, 0.02);

    public ClickGUIMod() {
        super("ClickGUI", Category.DRAW);
        setKey(Keyboard.KEY_RSHIFT);
        glassOpacity.setVisibility(() -> frosted.getValue());
        addValues(style, theme, frosted, glassOpacity);
    }

    @Override
    public void enable() {
        // 根据当前的 style 决定打开哪个 GUI（复用实例以保留上次浏览/展开状态）
        if (style.is("Dropdown")) {
            if (MeowClient.clickGUI == null) {
                MeowClient.clickGUI = new cn.sux1ng.client.gui.clickgui.ClickGUI();
            }
            mc.displayGuiScreen(MeowClient.clickGUI);
        } else if (style.is("CSGO")) {
            if (MeowClient.csgoGui == null) {
                MeowClient.csgoGui = new cn.sux1ng.client.gui.csgo.CSGOGui();
            }
            mc.displayGuiScreen(MeowClient.csgoGui);
        }

        // 打开 GUI 后立刻把自己关掉，防止无限循环
        this.setEnable(false);
    }
}
