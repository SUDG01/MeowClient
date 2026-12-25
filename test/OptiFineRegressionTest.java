import net.minecraft.client.gui.GuiVideoSettings;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.src.Config;
import net.minecraft.util.MathHelper;
import net.optifine.DynamicLights;
import net.optifine.gui.GuiAnimationSettingsOF;
import net.optifine.gui.GuiDetailSettingsOF;
import net.optifine.gui.GuiOtherSettingsOF;
import net.optifine.gui.GuiPerformanceSettingsOF;
import net.optifine.gui.GuiQualitySettingsOF;
import net.optifine.shaders.Shaders;
import net.optifine.shaders.gui.GuiShaders;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Properties;

/**
 * Headless regression suite verifying pure-Vulkan OptiFine 1.8.9 HD U M5 integration:
 *  - Vulkan pipeline safety invariants (no OpenGL shaders, no FastRender/VboRegion/MultiTexture interference)
 *  - Exact 28-byte DefaultVertexFormats.BLOCK binary layout for VkChunkArena MDI
 *  - FastMath accuracy, DynamicLights item emission, 32-chunk range & optionsof.txt persistence/clamping
 *  - All OptiFine Video Settings submenus + Vulkan GuiShaders notice screen
 *  - Bundled zh_CN.lang / en_US.lang OptiFine localization resources
 */
public class OptiFineRegressionTest {

    public static void main(String[] args) throws Exception {
        Bootstrap.register();

        // 1. Version & Vulkan safety locks
        check(Config.getVersion() != null && Config.getVersion().contains("OptiFine"),
                "Config.getVersion() exposes OptiFine version: " + Config.getVersion());
        check(!Config.isShaders(), "Config.isShaders() is locked false on pure Vulkan");
        check(!Config.isFastRender(), "Config.isFastRender() is locked false on pure Vulkan");
        check(!Config.isRenderRegions(), "Config.isRenderRegions() is locked false on pure Vulkan");
        check(!Config.isAntialiasing() && !Config.isAntialiasingConfigured() && Config.getAntialiasingLevel() == 0,
                "Config MSAA antialiasing is locked off on pure Vulkan");
        check(!Config.isMultiTexture(), "Config.isMultiTexture() is locked false so VkChunkArena stays single-atlas");
        check(OpenGlHelper.useVbo(), "OpenGlHelper.useVbo() stays true for VkChunkArena MDI");
        check(!OpenGlHelper.isFramebufferEnabled(), "OpenGlHelper.isFramebufferEnabled() stays false for native Vulkan scene targets");

        // 2. Shaders entry points are safe no-ops
        Shaders.startup(null);
        Shaders.setShaderPack("SEUS-Renewed.zip");
        Shaders.loadShaderPack();
        Shaders.init();
        check(!Shaders.shaderPackLoaded, "Shaders.shaderPackLoaded stays false after load attempts");

        // 3. DefaultVertexFormats.BLOCK binary layout integrity (28 bytes for VkChunkArena)
        DefaultVertexFormats.updateVertexFormats();
        check(DefaultVertexFormats.BLOCK.getNextOffset() == 28,
                "DefaultVertexFormats.BLOCK stride == 28 bytes (got " + DefaultVertexFormats.BLOCK.getNextOffset() + ")");

        // 4. OptiFine FastMath toggle accuracy
        MathHelper.fastMath = false;
        float maxSinErr = 0f;
        float maxCosErr = 0f;
        for (int i = 0; i <= 360; i++) {
            float rad = (float) (i * Math.PI / 180.0);
            float stdSin = MathHelper.sin(rad);
            float stdCos = MathHelper.cos(rad);
            MathHelper.fastMath = true;
            float fastSin = MathHelper.sin(rad);
            float fastCos = MathHelper.cos(rad);
            MathHelper.fastMath = false;
            maxSinErr = Math.max(maxSinErr, Math.abs(stdSin - fastSin));
            maxCosErr = Math.max(maxCosErr, Math.abs(stdCos - fastCos));
        }
        check(maxSinErr < 0.002f && maxCosErr < 0.002f,
                "MathHelper.fastMath sin/cos max error < 0.002 (sin=" + maxSinErr + ", cos=" + maxCosErr + ")");

        // 5. GameSettings OptiFine options, 32-64 chunk range, optionsof.txt persistence & Vulkan clamp
        File tempDir = Files.createTempDirectory("meow-optifine-test").toFile();
        try {
            File ofFile = new File(tempDir, "optionsof.txt");
            Files.write(ofFile.toPath(), (
                    "ofDynamicLights:2\n" +
                    "ofConnectedTextures:2\n" +
                    "ofCustomSky:true\n" +
                    "ofCustomItems:true\n" +
                    "ofCustomColors:true\n" +
                    "ofCustomEntityModels:true\n" +
                    "ofEmissiveTextures:true\n" +
                    "ofAfLevel:16\n" +
                    "ofFastMath:true\n" +
                    "ofFastRender:true\n" +
                    "ofRenderRegions:true\n" +
                    "ofAaLevel:8\n"
            ).getBytes(StandardCharsets.UTF_8));

            GameSettings gs = new GameSettings(null, tempDir);
            Config.initGameSettings(gs);
            check(GameSettings.Options.RENDER_DISTANCE.getValueMax() >= 32.0F,
                    "RENDER_DISTANCE slider allows >=32 chunks on 64-bit JVM (max=" + GameSettings.Options.RENDER_DISTANCE.getValueMax() + ")");

            check(gs.ofDynamicLights == 2 && Config.isDynamicLights() && !Config.isDynamicLightsFast() && Config.isDynamicHandLight(),
                    "ofDynamicLights=2 (Fancy) loaded & Config.isDynamicLights() + isDynamicHandLight() active");
            check(gs.ofConnectedTextures == 2 && Config.isConnectedTextures() && Config.isConnectedTexturesFancy(),
                    "ofConnectedTextures loaded & fancy CTM active");
            check(gs.ofCustomSky && Config.isCustomSky(), "CustomSky loaded & active");
            check(gs.ofCustomItems && Config.isCustomItems(), "CustomItems (CIT) loaded & active");
            check(gs.ofCustomColors && Config.isCustomColors(), "CustomColors loaded & active");
            check(gs.ofCustomEntityModels && Config.isCustomEntityModels(), "CustomEntityModels (CEM) loaded & active");
            check(gs.ofEmissiveTextures && Config.isEmissiveTextures(), "EmissiveTextures loaded & active");
            check(gs.ofAfLevel == 16 && Config.getAnisotropicFilterLevel() == 16 && Config.isAnisotropicFiltering(),
                    "Anisotropic Filtering 16x loaded (multiTexture still false)");
            check(!Config.isMultiTexture(), "Config.isMultiTexture() stays false even at 16x AF");
            check(gs.ofFastMath && MathHelper.fastMath, "ofFastMath syncs MathHelper.fastMath");
            check(!gs.ofFastRender && !gs.ofRenderRegions && gs.ofAaLevel == 0 && gs.useVbo,
                    "Unsafe GL options (FastRender/RenderRegions/MSAA) clamped off & useVbo forced true");
            // Verify UI button clicks cannot disable VBO or enable unsafe GL options
            gs.setOptionValue(GameSettings.Options.USE_VBO, 1);
            gs.setOptionValue(GameSettings.Options.FAST_RENDER, 1);
            gs.setOptionValue(GameSettings.Options.RENDER_REGIONS, 1);
            gs.setOptionFloatValue(GameSettings.Options.AA_LEVEL, 8.0F);
            check(!gs.ofFastRender && !gs.ofRenderRegions && gs.ofAaLevel == 0 && gs.useVbo,
                    "GUI clicks keep FastRender/RenderRegions/MSAA locked off and VBO locked on");
            check(!gs.enableVsync, "enableVsync defaults to false for uncapped Vulkan FPS");

            // Reset FastMath for subsequent tests
            MathHelper.fastMath = false;

            // 6. All OptiFine Video Settings submenus + Vulkan GuiShaders instantiate cleanly
            check(new GuiVideoSettings(null, gs) != null, "GuiVideoSettings instantiates");
            check(new GuiDetailSettingsOF(null, gs) != null, "GuiDetailSettingsOF instantiates");
            check(new GuiQualitySettingsOF(null, gs) != null, "GuiQualitySettingsOF instantiates");
            check(new GuiPerformanceSettingsOF(null, gs) != null, "GuiPerformanceSettingsOF instantiates");
            check(new GuiAnimationSettingsOF(null, gs) != null, "GuiAnimationSettingsOF instantiates");
            check(new GuiOtherSettingsOF(null, gs) != null, "GuiOtherSettingsOF instantiates");
            check(new GuiShaders(null, gs) != null, "Pure-Vulkan GuiShaders notice instantiates");
        } finally {
            deleteQuietly(tempDir);
        }

        // 7. DynamicLights item light emission values
        check(DynamicLights.getLightLevel(new ItemStack(Blocks.torch)) == 14,
                "DynamicLights torch light == 14");
        check(DynamicLights.getLightLevel(new ItemStack(Blocks.glowstone)) == 15,
                "DynamicLights glowstone light == 15");
        check(DynamicLights.getLightLevel(new ItemStack(Items.lava_bucket)) == 15,
                "DynamicLights lava bucket light == 15");
        check(DynamicLights.getLightLevel(new ItemStack(Blocks.stone)) == 0,
                "DynamicLights stone light == 0");

        // 8. Bundled OptiFine localization assets (en_US + zh_CN)
        verifyLangAsset("/assets/minecraft/optifine/lang/en_US.lang", "en_US");
        verifyLangAsset("/assets/minecraft/optifine/lang/zh_CN.lang", "zh_CN");

        System.out.println("OptiFineRegressionTest PASSED (Core 1.8.9 HD U M5 + Vulkan safety + 16x AF + DynamicLights + UI + zh_CN)");
    }

    private static void verifyLangAsset(String resourcePath, String label) throws Exception {
        InputStream in = OptiFineRegressionTest.class.getResourceAsStream(resourcePath);
        check(in != null, "OptiFine lang resource present: " + label);
        Properties props = new Properties();
        try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            props.load(reader);
        }
        check(props.size() >= 150, label + " has >= 150 keys (found " + props.size() + ")");
        check(props.containsKey("of.options.DYNAMIC_LIGHTS")
                        && props.containsKey("of.options.CONNECTED_TEXTURES")
                        && props.containsKey("of.options.CUSTOM_SKY")
                        && props.containsKey("of.options.AF_LEVEL"),
                label + " contains core OptiFine option translations");
    }

    private static void check(boolean cond, String message) {
        if (!cond) {
            throw new AssertionError("FAIL: " + message);
        }
        System.out.println("PASS " + message);
    }

    private static void deleteQuietly(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File c : children) deleteQuietly(c);
        }
        file.delete();
    }
}
