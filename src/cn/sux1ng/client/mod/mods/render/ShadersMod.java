package cn.sux1ng.client.mod.mods.render;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.render.vulkan.VkShaderPackManager;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.NumberValue;

/**
 * Quick ClickGUI bridge to MeowClient's pure-Vulkan Atmospheric PBR Shader & ShaderPack engine
 * (also configurable in full from Video Settings -> Shaders).
 */
public final class ShadersMod extends Mod {
    public final ModeValue preset = new ModeValue("Preset", "BSL",
            new String[]{"BSL", "Complementary", "MistyCinema", "SoftPastel"});
    public final BooleanValue realShadows = new BooleanValue("RealShadows", true);
    public final BooleanValue entityShadows = new BooleanValue("EntityShadows", true);
    public final BooleanValue ssao = new BooleanValue("SSAO", true);
    public final BooleanValue pbrDetail = new BooleanValue("PbrDetail", true);
    public final BooleanValue dynamicLights = new BooleanValue("DynamicLights", true);
    public final BooleanValue waterReflect = new BooleanValue("WaterReflect", true);
    public final BooleanValue rainReflections = new BooleanValue("RainReflections", true);
    public final BooleanValue volumetricMist = new BooleanValue("VolumetricMist", true);
    public final BooleanValue wavingFoliage = new BooleanValue("WavingFoliage", true);
    public final NumberValue bloomScale = new NumberValue("BloomStrength", 1.0, 0.0, 2.0, 0.1);

    private String lastPreset = "";

    public ShadersMod() {
        super("Shaders", Category.RENDER);
        addValues(preset, realShadows, entityShadows, ssao, pbrDetail, dynamicLights, waterReflect, rainReflections, volumetricMist, wavingFoliage, bloomScale);
    }

    @Override
    public void enable() {
        syncToManager(true);
    }

    @Override
    public void disable() {
        VkShaderPackManager mgr = VkShaderPackManager.get();
        if (mgr.getActivePack().kind == VkShaderPackManager.PackKind.BUILTIN) {
            mgr.selectPack(VkShaderPackManager.PACK_OFF, true);
        }
    }

    @Override
    public void update() {
        syncToManager(false);
    }

    private void syncToManager(boolean forcePreset) {
        VkShaderPackManager mgr = VkShaderPackManager.get();
        mgr.realShadowsEnabled = realShadows.getValue();
        mgr.entityShadowsEnabled = entityShadows.getValue();
        mgr.ssaoEnabled = ssao.getValue();
        mgr.pbrDetailEnabled = pbrDetail.getValue();
        mgr.dynamicLightsEnabled = dynamicLights.getValue();
        mgr.waterReflectionsEnabled = waterReflect.getValue();
        mgr.rainReflectionsEnabled = rainReflections.getValue();
        mgr.volumetricMistEnabled = volumetricMist.getValue();
        mgr.wavingFoliageEnabled = wavingFoliage.getValue();
        mgr.bloomScale = bloomScale.getValue().floatValue();

        String p = preset.getValue();
        if (forcePreset || !p.equals(lastPreset)) {
            lastPreset = p;
            String packId;
            if ("Complementary".equals(p)) packId = VkShaderPackManager.PACK_COMPLEMENTARY;
            else if ("MistyCinema".equals(p)) packId = VkShaderPackManager.PACK_MISTY;
            else if ("SoftPastel".equals(p)) packId = VkShaderPackManager.PACK_PASTEL;
            else packId = VkShaderPackManager.PACK_BSL;
            mgr.selectPack(packId, true);
        }
    }
}
