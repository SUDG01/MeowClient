package cn.sux1ng.client.render.vulkan;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.monster.EntityBlaze;
import net.minecraft.entity.monster.EntityMagmaCube;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pure-Vulkan Shader Pack manager supporting:
 * <ul>
 *   <li>4 built-in atmospheric PBR presets (BSL Atmosphere, Complementary Crisp, Misty Cinema, Soft Pastel)</li>
 *   <li>External native MeowVulkan packs in {@code shaderpacks/} ({@code meow_shader.json} + optional GLSL 450 {@code shaders/composite.frag} compiled live via Shaderc)</li>
 *   <li>Automatic profile & option adaptation for standard OptiFine {@code .zip} / folder shaderpacks in {@code shaderpacks/}</li>
 * </ul>
 */
public final class VkShaderPackManager {
    public static final String PACK_OFF = "OFF";
    public static final String PACK_BSL = "[Vulkan] Meow BSL Atmosphere";
    public static final String PACK_COMPLEMENTARY = "[Vulkan] Meow Complementary Crisp";
    public static final String PACK_MISTY = "[Vulkan] Meow Misty Cinema";
    public static final String PACK_PASTEL = "[Vulkan] Meow Soft Pastel";

    public enum PackKind {
        OFF,
        BUILTIN,
        MEOW_VULKAN_EXTERNAL,
        OPTIFINE_ADAPTED
    }

    public static final class PackEntry {
        public final String id;
        public final String displayName;
        public final PackKind kind;
        public final File sourceFile;
        public final String summary;
        public final ShaderProfile profile;
        public final String customCompositeGlsl;

        public PackEntry(String id, String displayName, PackKind kind, File sourceFile,
                         String summary, ShaderProfile profile, String customCompositeGlsl) {
            this.id = id;
            this.displayName = displayName;
            this.kind = kind;
            this.sourceFile = sourceFile;
            this.summary = summary;
            this.profile = profile;
            this.customCompositeGlsl = customCompositeGlsl;
        }
    }

    public static final class ShaderProfile {
        public float sunIntensity = 1.0f;
        public float shadowContrast = 0.58f;
        public float ambientWarmth = 0.16f;
        public float skyBounce = 0.42f;
        public float emissiveGlow = 0.85f;
        public float waterReflect = 0.82f;
        public float rainWetness = 0.85f;
        public float wavingFoliage = 0.70f;
        public float bloomStrength = 0.36f;
        public float bloomThreshold = 0.74f;
        public float fogDensity = 0.48f;
        public float godRayStrength = 0.35f;
        public float exposure = 1.06f;
        public float vibrance = 1.16f;
        public float contrast = 1.05f;
        public float warmth = 0.05f;
        public float vignette = 0.16f;
        public float mistR = 0.76f, mistG = 0.84f, mistB = 0.94f;
        public boolean acesFilmic = true;

        public ShaderProfile copy() {
            ShaderProfile p = new ShaderProfile();
            p.sunIntensity = sunIntensity;
            p.shadowContrast = shadowContrast;
            p.ambientWarmth = ambientWarmth;
            p.skyBounce = skyBounce;
            p.emissiveGlow = emissiveGlow;
            p.waterReflect = waterReflect;
            p.rainWetness = rainWetness;
            p.wavingFoliage = wavingFoliage;
            p.bloomStrength = bloomStrength;
            p.bloomThreshold = bloomThreshold;
            p.fogDensity = fogDensity;
            p.godRayStrength = godRayStrength;
            p.exposure = exposure;
            p.vibrance = vibrance;
            p.contrast = contrast;
            p.warmth = warmth;
            p.vignette = vignette;
            p.mistR = mistR;
            p.mistG = mistG;
            p.mistB = mistB;
            p.acesFilmic = acesFilmic;
            return p;
        }
    }

    /** Per-frame uniform snapshot consumed by VkEngine terrain shader and VkUiRenderer composite pass. */
    public static final class FrameUniforms {
        public boolean active;
        public float timeSec;
        public float sunDirX = 0.42f, sunDirY = 0.78f, sunDirZ = 0.46f;
        public float sunElevation = 0.78f;
        public float rainStrength;
        public float underwater;
        public float nearPlane = 0.05f;
        public float farPlane = 192.0f;
        public float sunScreenX = 0.5f, sunScreenY = 0.25f, sunFacing = 0.0f;
        public float skyR = 0.55f, skyG = 0.74f, skyB = 0.98f;
        public final ShaderProfile profile = new ShaderProfile();
    }

    /** Per-frame real-time sun shadow matrix, camera-inverse transform, and up to 4 dynamic point lights uploaded to Vulkan ShadowLightUBO. */
    public static final class ShadowLightSnapshot {
        public final float[] shadowVP = new float[16];
        public final float[] cameraInv = new float[16];
        public boolean shadowsActive;
        public boolean entityShadowsActive;
        public boolean shaderActive;
        public boolean pbrDetailActive = true;
        public float shadowStrength = 0.78f;
        public float shadowRadius = 35.0f;
        public float sunDirX = 0.42f, sunDirY = 0.78f, sunDirZ = 0.46f;
        public float sunElevation = 0.78f;
        public float sunIntensity = 1.15f;
        public float shadowContrast = 0.62f;
        public float skyR = 0.55f, skyG = 0.74f, skyB = 0.98f;
        public float rainStrength = 0f;
        public int dynLightCount;
        public final float[] dynLightPos = new float[16]; // 4 x (relX, relY, relZ, radius)
        public final float[] dynLightCol = new float[16]; // 4 x (r, g, b, intensity)

        public ShadowLightSnapshot() {
            shadowVP[0] = shadowVP[5] = shadowVP[10] = shadowVP[15] = 1.0f;
            cameraInv[0] = cameraInv[5] = cameraInv[10] = cameraInv[15] = 1.0f;
        }

        public void setCameraInv(float[] inv16) {
            if (inv16 != null && inv16.length >= 16) {
                System.arraycopy(inv16, 0, cameraInv, 0, 16);
            }
        }

        public void clearLights() {
            dynLightCount = 0;
            for (int i = 0; i < 16; i++) {
                dynLightPos[i] = 0f;
                dynLightCol[i] = 0f;
            }
        }

        public void addLight(float rx, float ry, float rz, float radius, float r, float g, float b, float intensity) {
            if (dynLightCount >= 4 || radius <= 0.1f || intensity <= 0.01f) return;
            int o = dynLightCount * 4;
            dynLightPos[o] = rx;
            dynLightPos[o + 1] = ry;
            dynLightPos[o + 2] = rz;
            dynLightPos[o + 3] = radius;
            dynLightCol[o] = r;
            dynLightCol[o + 1] = g;
            dynLightCol[o + 2] = b;
            dynLightCol[o + 3] = intensity;
            dynLightCount++;
        }
    }

    private static final VkShaderPackManager INSTANCE = new VkShaderPackManager();
    private static final long START_NANOS = System.nanoTime();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static VkShaderPackManager get() {
        return INSTANCE;
    }

    private final List<PackEntry> packs = new ArrayList<>();
    private final FrameUniforms frameUniforms = new FrameUniforms();
    private final ShadowLightSnapshot shadowLightSnapshot = new ShadowLightSnapshot();
    private PackEntry activePack;
    private boolean initialized;

    // User global overrides editable in GuiShaders and ShadersMod
    public boolean realShadowsEnabled = true;
    public boolean entityShadowsEnabled = true;
    public boolean ssaoEnabled = true;
    public boolean pbrDetailEnabled = true;
    public boolean dynamicLightsEnabled = true;
    public boolean waterReflectionsEnabled = true;
    public boolean wavingFoliageEnabled = true;
    public boolean volumetricMistEnabled = true;
    public boolean rainReflectionsEnabled = true;
    public float bloomScale = 1.0f;

    private volatile String lastCustomCompileError = "";
    private volatile long customShaderVersion = 0L;
    private File testShaderDirOverride;

    private VkShaderPackManager() {
        activePack = createOffEntry();
    }

    public synchronized void setShaderPacksDirOverrideForTest(File dir) {
        this.testShaderDirOverride = dir;
        this.initialized = false;
    }

    public synchronized void ensureLoaded() {
        if (!initialized) {
            initialized = true;
            reloadPacks();
            if (testShaderDirOverride == null) {
                loadSavedSelection();
            }
        }
    }

    public synchronized File getShaderPacksDir() {
        if (testShaderDirOverride != null) {
            if (!testShaderDirOverride.exists()) testShaderDirOverride.mkdirs();
            return testShaderDirOverride;
        }
        Minecraft mc = Minecraft.getMinecraft();
        File base = (mc != null && mc.mcDataDir != null) ? mc.mcDataDir : new File(".");
        File dir = new File(base, "shaderpacks");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public synchronized void reloadPacks() {
        String prevId = activePack != null ? activePack.id : PACK_OFF;
        packs.clear();
        packs.add(createOffEntry());
        packs.add(createBslEntry());
        packs.add(createComplementaryEntry());
        packs.add(createMistyEntry());
        packs.add(createPastelEntry());

        File dir = getShaderPacksDir();
        if (dir.isDirectory()) {
            File[] files = dir.listFiles();
            if (files != null) {
                List<File> sorted = new ArrayList<>();
                Collections.addAll(sorted, files);
                sorted.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
                for (File f : sorted) {
                    PackEntry parsed = inspectExternalPack(f);
                    if (parsed != null) {
                        packs.add(parsed);
                    }
                }
            }
        }
        selectPack(prevId, false);
    }

    public synchronized List<PackEntry> listPacks() {
        ensureLoaded();
        return new ArrayList<>(packs);
    }

    public synchronized PackEntry getActivePack() {
        ensureLoaded();
        return activePack;
    }

    public boolean isShaderActive() {
        PackEntry p = activePack;
        return p != null && p.kind != PackKind.OFF;
    }

    public String getLastCustomCompileError() {
        return lastCustomCompileError;
    }

    public void setLastCustomCompileError(String err) {
        this.lastCustomCompileError = err == null ? "" : err;
    }

    public long getCustomShaderVersion() {
        return customShaderVersion;
    }

    public synchronized boolean selectPack(String packId) {
        return selectPack(packId, true);
    }

    public synchronized boolean selectPack(String packId, boolean save) {
        ensureLoaded();
        PackEntry target = packs.get(0); // OFF
        if (packId != null) {
            for (PackEntry e : packs) {
                if (e.id.equalsIgnoreCase(packId) || e.displayName.equalsIgnoreCase(packId)) {
                    target = e;
                    break;
                }
            }
        }
        boolean changed = (activePack != target);
        activePack = target;
        lastCustomCompileError = "";
        if (changed) {
            customShaderVersion++;
        }
        if (save) {
            saveSelection();
        }
        return target.kind != PackKind.OFF;
    }

    public FrameUniforms getFrameUniforms() {
        return frameUniforms;
    }

    public ShadowLightSnapshot getShadowLightSnapshot() {
        return shadowLightSnapshot;
    }

    public boolean isRealShadowsActive() {
        return isShaderActive() && realShadowsEnabled;
    }

    /**
     * Computes a texel-snapped column-major orthographic sun view-projection matrix in camera-relative space.
     * Points closer to the sun along {@code +sunDir} map to smaller NDC z so they cast shadows onto surfaces behind them.
     */
    public static void computeShadowVP(float sunX, float sunY, float sunZ,
                                       double camX, double camY, double camZ,
                                       float halfExtent, float depthRange, float[] out16) {
        // Clamp minimum sun elevation so grazing horizon angles remain crisp without stretching shadows to infinity
        float sy = Math.max(0.18f, sunY);
        float len = (float) Math.sqrt(sunX * sunX + sy * sy + sunZ * sunZ);
        if (len < 1e-4f) {
            sunX = 0.42f; sy = 0.78f; sunZ = 0.46f;
            len = (float) Math.sqrt(sunX * sunX + sy * sy + sunZ * sunZ);
        }
        float lx = sunX / len, ly = sy / len, lz = sunZ / len;

        // Orthonormal basis: right = normalize(cross(worldUp, sunDir)), up = cross(sunDir, right)
        float upRefX = 0f, upRefY = 1f, upRefZ = 0f;
        if (Math.abs(ly) > 0.96f) {
            upRefY = 0f; upRefZ = 1f;
        }
        float rx = upRefY * lz - upRefZ * ly;
        float ry = upRefZ * lx - upRefX * lz;
        float rz = upRefX * ly - upRefY * lx;
        float rLen = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
        rx /= rLen; ry /= rLen; rz /= rLen;

        float ux = ly * rz - lz * ry;
        float uy = lz * rx - lx * rz;
        float uz = lx * ry - ly * rx;

        // Snap camera light-space XY origin to exact shadow-map texel grid to prevent shadow swimming
        double step = (2.0 * halfExtent) / (double) VkEngine.SHADOW_MAP_SIZE;
        double camLightX = rx * camX + ry * camY + rz * camZ;
        double camLightY = ux * camX + uy * camY + uz * camZ;
        float remX = (float) (camLightX - Math.floor(camLightX / step) * step);
        float remY = (float) (camLightY - Math.floor(camLightY / step) * step);

        float invE = 1.0f / Math.max(1.0f, halfExtent);
        float invD = -1.0f / Math.max(10.0f, depthRange); // +sunDir -> smaller NDC z (closer to sun)

        // Column-major 4x4: P * V_snapped
        out16[0] = rx * invE;  out16[1] = ux * invE;  out16[2] = lx * invD;  out16[3] = 0f;
        out16[4] = ry * invE;  out16[5] = uy * invE;  out16[6] = ly * invD;  out16[7] = 0f;
        out16[8] = rz * invE;  out16[9] = uz * invE;  out16[10] = lz * invD; out16[11] = 0f;
        out16[12] = remX * invE;
        out16[13] = remY * invE;
        out16[14] = 0f;
        out16[15] = 1f;
    }

    /**
     * Populates {@link #shadowLightSnapshot} with the current sun ortho matrix and up to 4 real-time dynamic point lights
     * (player held light-emitting items, burning entities, nearby glowing dropped items).
     */
    public ShadowLightSnapshot updateShadowAndDynamicLights(Minecraft mc, float partialTicks,
                                                            double camX, double camY, double camZ) {
        ShadowLightSnapshot snap = shadowLightSnapshot;
        snap.clearLights();
        boolean shOn = isShaderActive();
        boolean shActive = isRealShadowsActive();
        snap.shaderActive = shOn;
        snap.shadowsActive = shActive;
        snap.entityShadowsActive = shActive && entityShadowsEnabled;
        snap.pbrDetailActive = shOn && pbrDetailEnabled;
        snap.sunDirX = frameUniforms.sunDirX;
        snap.sunDirY = frameUniforms.sunDirY;
        snap.sunDirZ = frameUniforms.sunDirZ;
        snap.sunElevation = frameUniforms.sunElevation;
        snap.sunIntensity = frameUniforms.profile.sunIntensity;
        snap.shadowContrast = frameUniforms.profile.shadowContrast;
        snap.skyR = frameUniforms.skyR;
        snap.skyG = frameUniforms.skyG;
        snap.skyB = frameUniforms.skyB;
        snap.rainStrength = frameUniforms.rainStrength;
        if (shActive) {
            // 36-block half-extent on 2048x2048 = 28.4 texels/block -> sharp character & foliage shadows.
            snap.shadowRadius = 35.0f;
            snap.shadowStrength = Math.max(0.55f, Math.min(0.98f, frameUniforms.profile.shadowContrast * 1.38f));
            computeShadowVP(frameUniforms.sunDirX, frameUniforms.sunDirY, frameUniforms.sunDirZ,
                    camX, camY, camZ, 36.0f, 128.0f, snap.shadowVP);
        }

        if (dynamicLightsEnabled && mc != null && mc.theWorld != null && mc.thePlayer != null) {
            double px = mc.thePlayer.lastTickPosX + (mc.thePlayer.posX - mc.thePlayer.lastTickPosX) * partialTicks;
            double py = mc.thePlayer.lastTickPosY + (mc.thePlayer.posY - mc.thePlayer.lastTickPosY) * partialTicks
                    + mc.thePlayer.getEyeHeight() * 0.72;
            double pz = mc.thePlayer.lastTickPosZ + (mc.thePlayer.posZ - mc.thePlayer.lastTickPosZ) * partialTicks;

            float[] held = classifyItemLight(mc.thePlayer.getHeldItem());
            if (held != null) {
                snap.addLight((float) (px - camX), (float) (py - camY), (float) (pz - camZ),
                        held[0], held[1], held[2], held[3], held[4]);
            } else if (mc.thePlayer.isBurning()) {
                snap.addLight((float) (px - camX), (float) (py - camY), (float) (pz - camZ),
                        13.5f, 1.0f, 0.56f, 0.22f, 0.95f);
            }

            List<Entity> entities = mc.theWorld.loadedEntityList;
            if (entities != null) {
                for (int i = 0; i < entities.size() && snap.dynLightCount < 4; i++) {
                    Entity e = entities.get(i);
                    if (e == null || e == mc.thePlayer || e.isDead) continue;
                    double ex = e.lastTickPosX + (e.posX - e.lastTickPosX) * partialTicks;
                    double ey = e.lastTickPosY + (e.posY - e.lastTickPosY) * partialTicks + e.height * 0.55;
                    double ez = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * partialTicks;
                    double d2 = (ex - camX) * (ex - camX) + (ey - camY) * (ey - camY) + (ez - camZ) * (ez - camZ);
                    if (d2 > 28.0 * 28.0) continue;

                    if (e.isBurning() || e instanceof EntityBlaze || e instanceof EntityFireball) {
                        snap.addLight((float) (ex - camX), (float) (ey - camY), (float) (ez - camZ),
                                13.0f, 1.0f, 0.58f, 0.24f, 0.92f);
                    } else if (e instanceof EntityMagmaCube) {
                        snap.addLight((float) (ex - camX), (float) (ey - camY), (float) (ez - camZ),
                                10.0f, 1.0f, 0.42f, 0.14f, 0.78f);
                    } else if (e instanceof EntityItem) {
                        float[] itemLight = classifyItemLight(((EntityItem) e).getEntityItem());
                        if (itemLight != null) {
                            snap.addLight((float) (ex - camX), (float) (ey - camY), (float) (ez - camZ),
                                    itemLight[0] * 0.85f, itemLight[1], itemLight[2], itemLight[3], itemLight[4] * 0.88f);
                        }
                    }
                }
            }
        }
        return snap;
    }

    /** Returns {radius, r, g, b, intensity} for light-emitting items, or null if non-emissive. */
    public static float[] classifyItemLight(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return null;
        Item item = stack.getItem();
        if (item == Items.lava_bucket) return new float[]{15.5f, 1.0f, 0.48f, 0.16f, 1.05f};
        if (item == Items.blaze_rod || item == Items.blaze_powder || item == Items.fire_charge) {
            return new float[]{11.5f, 1.0f, 0.68f, 0.24f, 0.85f};
        }
        if (item == Items.glowstone_dust || item == Items.magma_cream) {
            return new float[]{9.5f, 1.0f, 0.82f, 0.45f, 0.72f};
        }
        if (item == Items.nether_star) {
            return new float[]{14.0f, 0.88f, 0.94f, 1.0f, 0.95f};
        }
        if (item instanceof ItemBlock) {
            Block b = ((ItemBlock) item).getBlock();
            if (b == Blocks.torch) return new float[]{14.0f, 1.0f, 0.76f, 0.36f, 0.95f};
            if (b == Blocks.glowstone || b == Blocks.lit_pumpkin || b == Blocks.beacon) {
                return new float[]{16.0f, 1.0f, 0.84f, 0.46f, 1.05f};
            }
            if (b == Blocks.sea_lantern) return new float[]{15.5f, 0.66f, 0.95f, 1.0f, 0.98f};
            if (b == Blocks.redstone_torch || b == Blocks.redstone_lamp || b == Blocks.lit_redstone_lamp) {
                return new float[]{9.5f, 1.0f, 0.34f, 0.26f, 0.78f};
            }
        }
        if (stack.isItemEnchanted()) {
            return new float[]{7.0f, 0.76f, 0.56f, 1.0f, 0.42f};
        }
        return null;
    }

    /** Captures live world sun angle, rain strength, sky color, and active shader profile once per frame. */
    public FrameUniforms updateFrame(Minecraft mc, float partialTicks) {
        ensureLoaded();
        PackEntry pack = activePack;
        if (pack == null || pack.kind == PackKind.OFF) {
            frameUniforms.active = false;
            return frameUniforms;
        }
        frameUniforms.active = true;
        frameUniforms.timeSec = (float) (((System.nanoTime() - START_NANOS) % 600_000_000_000L) * 1e-9);

        ShaderProfile dst = frameUniforms.profile;
        ShaderProfile src = pack.profile;
        dst.sunIntensity = src.sunIntensity;
        dst.shadowContrast = src.shadowContrast;
        dst.ambientWarmth = src.ambientWarmth;
        dst.skyBounce = src.skyBounce;
        dst.emissiveGlow = src.emissiveGlow;
        dst.waterReflect = waterReflectionsEnabled ? src.waterReflect : 0.0f;
        dst.rainWetness = rainReflectionsEnabled ? src.rainWetness : 0.0f;
        dst.wavingFoliage = wavingFoliageEnabled ? src.wavingFoliage : 0.0f;
        dst.bloomStrength = src.bloomStrength * bloomScale;
        dst.bloomThreshold = src.bloomThreshold;
        dst.fogDensity = volumetricMistEnabled ? src.fogDensity : 0.0f;
        dst.godRayStrength = volumetricMistEnabled ? src.godRayStrength : 0.0f;
        dst.exposure = src.exposure;
        dst.vibrance = src.vibrance;
        dst.contrast = src.contrast;
        dst.warmth = src.warmth;
        dst.vignette = src.vignette;
        dst.mistR = src.mistR;
        dst.mistG = src.mistG;
        dst.mistB = src.mistB;
        dst.acesFilmic = src.acesFilmic;

        if (mc != null && mc.theWorld != null && mc.thePlayer != null) {
            float celestial = mc.theWorld.getCelestialAngle(partialTicks);
            double sunAngleRad = celestial * Math.PI * 2.0;
            // MC sun orbits in X-Y plane with slight Z tilt for richer block-side shadows
            float sx = (float) -Math.sin(sunAngleRad);
            float sy = (float) Math.cos(sunAngleRad);
            float sz = 0.28f;
            float invLen = 1.0f / Math.max(1e-4f, (float) Math.sqrt(sx * sx + sy * sy + sz * sz));
            sx *= invLen;
            sy *= invLen;
            sz *= invLen;
            // At night switch directional key light smoothly to moon vector
            if (sy < -0.05f) {
                sx = -sx;
                sy = -sy;
                sz = -sz;
                frameUniforms.sunElevation = Math.max(0.08f, sy * 0.42f);
            } else {
                frameUniforms.sunElevation = Math.max(0.10f, sy);
            }
            frameUniforms.sunDirX = sx;
            frameUniforms.sunDirY = sy;
            frameUniforms.sunDirZ = sz;
            frameUniforms.rainStrength = Math.max(0f, Math.min(1f, mc.theWorld.getRainStrength(partialTicks)));
            frameUniforms.underwater = mc.thePlayer.isInsideOfMaterial(Material.water) ? 1.0f : 0.0f;
            frameUniforms.farPlane = Math.max(64.0f, mc.gameSettings.renderDistanceChunks * 16.0f);

            try {
                Vec3 sky = mc.theWorld.getSkyColor(mc.getRenderViewEntity() != null ? mc.getRenderViewEntity() : mc.thePlayer, partialTicks);
                frameUniforms.skyR = (float) Math.max(0.04, Math.min(1.0, sky.xCoord));
                frameUniforms.skyG = (float) Math.max(0.05, Math.min(1.0, sky.yCoord));
                frameUniforms.skyB = (float) Math.max(0.08, Math.min(1.0, sky.zCoord));
            } catch (Throwable ignored) {
            }

            // Compute camera alignment with sun for smooth crepuscular god-ray glow
            float yawRad = (float) Math.toRadians(mc.thePlayer.rotationYaw);
            float pitchRad = (float) Math.toRadians(mc.thePlayer.rotationPitch);
            float lookX = -MathHelper.sin(yawRad) * MathHelper.cos(pitchRad);
            float lookY = -MathHelper.sin(pitchRad);
            float lookZ = MathHelper.cos(yawRad) * MathHelper.cos(pitchRad);
            float dot = lookX * sx + lookY * sy + lookZ * sz;
            frameUniforms.sunFacing = Math.max(0f, dot);
            float rightX = MathHelper.cos(yawRad);
            float rightZ = MathHelper.sin(yawRad);
            float upX = -MathHelper.sin(yawRad) * MathHelper.sin(pitchRad);
            float upY = MathHelper.cos(pitchRad);
            float upZ = MathHelper.cos(yawRad) * MathHelper.sin(pitchRad);
            frameUniforms.sunScreenX = Math.max(0f, Math.min(1f, 0.5f + (sx * rightX + sz * rightZ) * 0.55f));
            frameUniforms.sunScreenY = Math.max(0f, Math.min(1f, 0.5f - (sx * upX + sy * upY + sz * upZ) * 0.55f));
        }
        return frameUniforms;
    }

    /** Inspects an external folder or .zip inside {@code shaderpacks/} and builds a PackEntry. */
    public static PackEntry inspectExternalPack(File file) {
        if (file == null || !file.exists()) return null;
        String name = file.getName();
        boolean isZip = file.isFile() && name.toLowerCase(Locale.ROOT).endsWith(".zip");
        boolean isDir = file.isDirectory();
        if (!isZip && !isDir) return null;

        try {
            if (isDir) {
                File meowJson = new File(file, "meow_shader.json");
                if (meowJson.isFile()) {
                    ShaderProfile profile = parseMeowShaderJson(new String(Files.readAllBytes(meowJson.toPath()), StandardCharsets.UTF_8));
                    File comp = new File(file, "shaders/composite.frag");
                    String customGlsl = comp.isFile()
                            ? new String(Files.readAllBytes(comp.toPath()), StandardCharsets.UTF_8)
                            : null;
                    return new PackEntry(name, name, PackKind.MEOW_VULKAN_EXTERNAL, file,
                            "Native MeowVulkan Shader Pack" + (customGlsl != null ? " (Custom GLSL 450)" : ""),
                            profile, customGlsl);
                }
                File shadersSub = new File(file, "shaders");
                if (shadersSub.isDirectory()) {
                    ShaderProfile adapted = adaptOptiFineFolder(name, shadersSub);
                    return new PackEntry(name, name + " [Vulkan]", PackKind.OPTIFINE_ADAPTED, file,
                            "OptiFine Pack -> Vulkan PBR Profile", adapted, null);
                }
                return null;
            }

            try (ZipFile zip = new ZipFile(file)) {
                ZipEntry meowEntry = findEntryIgnoreCase(zip, "meow_shader.json");
                if (meowEntry != null) {
                    ShaderProfile profile = parseMeowShaderJson(readZipEntryText(zip, meowEntry));
                    ZipEntry comp = findEntryIgnoreCase(zip, "shaders/composite.frag");
                    String customGlsl = comp != null ? readZipEntryText(zip, comp) : null;
                    return new PackEntry(name, name, PackKind.MEOW_VULKAN_EXTERNAL, file,
                            "Native MeowVulkan Zip Pack" + (customGlsl != null ? " (Custom GLSL 450)" : ""),
                            profile, customGlsl);
                }
                if (hasShadersDirectory(zip)) {
                    ShaderProfile adapted = adaptOptiFineZip(name, zip);
                    return new PackEntry(name, name + " [Vulkan]", PackKind.OPTIFINE_ADAPTED, file,
                            "OptiFine Zip -> Vulkan PBR Profile", adapted, null);
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static ShaderProfile parseMeowShaderJson(String text) {
        ShaderProfile p = createBslProfile();
        try {
            JsonElement el = new JsonParser().parse(text);
            if (!el.isJsonObject()) return p;
            JsonObject o = el.getAsJsonObject();
            p.sunIntensity = getFloat(o, "sunIntensity", p.sunIntensity);
            p.shadowContrast = getFloat(o, "shadowContrast", p.shadowContrast);
            p.ambientWarmth = getFloat(o, "ambientWarmth", p.ambientWarmth);
            p.skyBounce = getFloat(o, "skyBounce", p.skyBounce);
            p.emissiveGlow = getFloat(o, "emissiveGlow", p.emissiveGlow);
            p.waterReflect = getFloat(o, "waterReflect", p.waterReflect);
            p.rainWetness = getFloat(o, "rainWetness", p.rainWetness);
            p.wavingFoliage = getFloat(o, "wavingFoliage", p.wavingFoliage);
            p.bloomStrength = getFloat(o, "bloomStrength", p.bloomStrength);
            p.bloomThreshold = getFloat(o, "bloomThreshold", p.bloomThreshold);
            p.fogDensity = getFloat(o, "fogDensity", p.fogDensity);
            p.godRayStrength = getFloat(o, "godRayStrength", p.godRayStrength);
            p.exposure = getFloat(o, "exposure", p.exposure);
            p.vibrance = getFloat(o, "vibrance", p.vibrance);
            p.contrast = getFloat(o, "contrast", p.contrast);
            p.warmth = getFloat(o, "warmth", p.warmth);
            p.vignette = getFloat(o, "vignette", p.vignette);
            p.mistR = getFloat(o, "mistR", p.mistR);
            p.mistG = getFloat(o, "mistG", p.mistG);
            p.mistB = getFloat(o, "mistB", p.mistB);
            if (o.has("acesFilmic")) p.acesFilmic = o.get("acesFilmic").getAsBoolean();
        } catch (Throwable ignored) {
        }
        return p;
    }

    private static ShaderProfile adaptOptiFineFolder(String name, File shadersDir) {
        StringBuilder hints = new StringBuilder(name.toLowerCase(Locale.ROOT)).append('\n');
        File props = new File(shadersDir, "shaders.properties");
        if (props.isFile()) {
            try {
                hints.append(new String(Files.readAllBytes(props.toPath()), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT));
            } catch (Throwable ignored) {
            }
        }
        return buildAdaptedProfile(hints.toString());
    }

    private static ShaderProfile adaptOptiFineZip(String name, ZipFile zip) {
        StringBuilder hints = new StringBuilder(name.toLowerCase(Locale.ROOT)).append('\n');
        ZipEntry props = findEntryIgnoreCase(zip, "shaders/shaders.properties");
        if (props != null) {
            hints.append(readZipEntryText(zip, props).toLowerCase(Locale.ROOT));
        }
        return buildAdaptedProfile(hints.toString());
    }

    private static ShaderProfile buildAdaptedProfile(String hints) {
        if (hints.contains("complementary") || hints.contains("reimagined") || hints.contains("unbound")) {
            return createComplementaryProfile();
        }
        if (hints.contains("kappa") || hints.contains("nostalgia") || hints.contains("photon")
                || hints.contains("bliss") || hints.contains("mist") || hints.contains("fog")) {
            return createMistyProfile();
        }
        if (hints.contains("pastel") || hints.contains("makeup") || hints.contains("sildur") || hints.contains("sakura")) {
            return createPastelProfile();
        }
        if (hints.contains("seus") || hints.contains("ptgi")) {
            ShaderProfile p = createBslProfile();
            p.shadowContrast = 0.68f;
            p.warmth = 0.08f;
            p.bloomStrength = 0.42f;
            p.waterReflect = 0.90f;
            return p;
        }
        return createBslProfile();
    }

    private static boolean hasShadersDirectory(ZipFile zip) {
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            String n = en.nextElement().getName().toLowerCase(Locale.ROOT);
            if (n.contains("shaders/") && (n.endsWith(".fsh") || n.endsWith(".vsh") || n.endsWith(".properties"))) {
                return true;
            }
        }
        return false;
    }

    private static ZipEntry findEntryIgnoreCase(ZipFile zip, String suffix) {
        String low = suffix.toLowerCase(Locale.ROOT);
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry ze = en.nextElement();
            if (!ze.isDirectory()) {
                String n = ze.getName().replace('\\', '/').toLowerCase(Locale.ROOT);
                if (n.equals(low) || n.endsWith("/" + low)) {
                    return ze;
                }
            }
        }
        return null;
    }

    private static String readZipEntryText(ZipFile zip, ZipEntry entry) {
        try (InputStream is = zip.getInputStream(entry);
             InputStreamReader r = new InputStreamReader(is, StandardCharsets.UTF_8)) {
            StringBuilder sb = new StringBuilder(2048);
            char[] buf = new char[2048];
            int n;
            while ((n = r.read(buf)) != -1 && sb.length() < 131072) {
                sb.append(buf, 0, n);
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static float getFloat(JsonObject o, String key, float def) {
        if (!o.has(key)) return def;
        try {
            return o.get(key).getAsFloat();
        } catch (Throwable ignored) {
            return def;
        }
    }

    private File configFile() {
        Minecraft mc = Minecraft.getMinecraft();
        File base = (mc != null && mc.mcDataDir != null) ? mc.mcDataDir : new File(".");
        File dir = new File(base, "MeowClient/config");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, "shaders.json");
    }

    private void loadSavedSelection() {
        File cfg = configFile();
        if (!cfg.isFile()) return;
        try {
            JsonElement el = new JsonParser().parse(new String(Files.readAllBytes(cfg.toPath()), StandardCharsets.UTF_8));
            if (!el.isJsonObject()) return;
            JsonObject o = el.getAsJsonObject();
            if (o.has("realShadows")) realShadowsEnabled = o.get("realShadows").getAsBoolean();
            if (o.has("entityShadows")) entityShadowsEnabled = o.get("entityShadows").getAsBoolean();
            if (o.has("ssao")) ssaoEnabled = o.get("ssao").getAsBoolean();
            if (o.has("pbrDetail")) pbrDetailEnabled = o.get("pbrDetail").getAsBoolean();
            if (o.has("dynamicLights")) dynamicLightsEnabled = o.get("dynamicLights").getAsBoolean();
            if (o.has("waterReflections")) waterReflectionsEnabled = o.get("waterReflections").getAsBoolean();
            if (o.has("wavingFoliage")) wavingFoliageEnabled = o.get("wavingFoliage").getAsBoolean();
            if (o.has("volumetricMist")) volumetricMistEnabled = o.get("volumetricMist").getAsBoolean();
            if (o.has("rainReflections")) rainReflectionsEnabled = o.get("rainReflections").getAsBoolean();
            if (o.has("bloomScale")) bloomScale = Math.max(0f, Math.min(2f, o.get("bloomScale").getAsFloat()));
            if (o.has("activePack")) selectPack(o.get("activePack").getAsString(), false);
        } catch (Throwable ignored) {
        }
    }

    public synchronized void saveSelection() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("activePack", activePack == null ? PACK_OFF : activePack.id);
            o.addProperty("realShadows", realShadowsEnabled);
            o.addProperty("entityShadows", entityShadowsEnabled);
            o.addProperty("ssao", ssaoEnabled);
            o.addProperty("pbrDetail", pbrDetailEnabled);
            o.addProperty("dynamicLights", dynamicLightsEnabled);
            o.addProperty("waterReflections", waterReflectionsEnabled);
            o.addProperty("wavingFoliage", wavingFoliageEnabled);
            o.addProperty("volumetricMist", volumetricMistEnabled);
            o.addProperty("rainReflections", rainReflectionsEnabled);
            o.addProperty("bloomScale", bloomScale);
            Files.write(configFile().toPath(), GSON.toJson(o).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }
    }

    private static PackEntry createOffEntry() {
        return new PackEntry(PACK_OFF, PACK_OFF, PackKind.OFF, null, "Vanilla Pure Vulkan", new ShaderProfile(), null);
    }

    private static ShaderProfile createBslProfile() {
        ShaderProfile p = new ShaderProfile();
        p.sunIntensity = 1.22f;
        p.shadowContrast = 0.66f;
        p.ambientWarmth = 0.24f;
        p.skyBounce = 0.52f;
        p.emissiveGlow = 1.02f;
        p.waterReflect = 0.90f;
        p.rainWetness = 0.90f;
        p.wavingFoliage = 0.72f;
        p.bloomStrength = 0.42f;
        p.bloomThreshold = 0.70f;
        p.fogDensity = 0.42f;
        p.godRayStrength = 0.48f;
        p.exposure = 1.08f;
        p.vibrance = 1.20f;
        p.contrast = 1.07f;
        p.warmth = 0.07f;
        p.vignette = 0.13f;
        p.mistR = 0.84f; p.mistG = 0.88f; p.mistB = 0.96f;
        return p;
    }

    private static ShaderProfile createComplementaryProfile() {
        ShaderProfile p = new ShaderProfile();
        p.sunIntensity = 1.28f;
        p.shadowContrast = 0.70f;
        p.ambientWarmth = 0.15f;
        p.skyBounce = 0.58f;
        p.emissiveGlow = 1.15f;
        p.waterReflect = 0.95f;
        p.rainWetness = 0.85f;
        p.wavingFoliage = 0.68f;
        p.bloomStrength = 0.36f;
        p.bloomThreshold = 0.74f;
        p.fogDensity = 0.28f;
        p.godRayStrength = 0.42f;
        p.exposure = 1.10f;
        p.vibrance = 1.26f;
        p.contrast = 1.10f;
        p.warmth = 0.04f;
        p.vignette = 0.11f;
        p.mistR = 0.72f; p.mistG = 0.86f; p.mistB = 0.99f;
        return p;
    }

    private static ShaderProfile createMistyProfile() {
        ShaderProfile p = new ShaderProfile();
        p.sunIntensity = 0.96f;
        p.shadowContrast = 0.66f;
        p.ambientWarmth = 0.08f;
        p.skyBounce = 0.48f;
        p.emissiveGlow = 1.12f;
        p.waterReflect = 0.94f;
        p.rainWetness = 1.00f;
        p.wavingFoliage = 0.82f;
        p.bloomStrength = 0.46f;
        p.bloomThreshold = 0.66f;
        p.fogDensity = 0.74f;
        p.godRayStrength = 0.48f;
        p.exposure = 1.03f;
        p.vibrance = 1.08f;
        p.contrast = 1.08f;
        p.warmth = -0.04f;
        p.vignette = 0.22f;
        p.mistR = 0.72f; p.mistG = 0.77f; p.mistB = 0.84f;
        return p;
    }

    private static ShaderProfile createPastelProfile() {
        ShaderProfile p = new ShaderProfile();
        p.sunIntensity = 1.08f;
        p.shadowContrast = 0.48f;
        p.ambientWarmth = 0.24f;
        p.skyBounce = 0.50f;
        p.emissiveGlow = 0.95f;
        p.waterReflect = 0.84f;
        p.rainWetness = 0.75f;
        p.wavingFoliage = 0.78f;
        p.bloomStrength = 0.44f;
        p.bloomThreshold = 0.68f;
        p.fogDensity = 0.50f;
        p.godRayStrength = 0.44f;
        p.exposure = 1.08f;
        p.vibrance = 1.22f;
        p.contrast = 1.03f;
        p.warmth = 0.09f;
        p.vignette = 0.14f;
        p.mistR = 0.94f; p.mistG = 0.84f; p.mistB = 0.92f;
        return p;
    }

    private static PackEntry createBslEntry() {
        return new PackEntry(PACK_BSL, PACK_BSL, PackKind.BUILTIN, null,
                "Warm sunlit PBR, rippling Fresnel water, soft mist & ACES bloom", createBslProfile(), null);
    }

    private static PackEntry createComplementaryEntry() {
        return new PackEntry(PACK_COMPLEMENTARY, PACK_COMPLEMENTARY, PackKind.BUILTIN, null,
                "Vibrant crisp daylight, crystal blue water & vivid emissive torches", createComplementaryProfile(), null);
    }

    private static PackEntry createMistyEntry() {
        return new PackEntry(PACK_MISTY, PACK_MISTY, PackKind.BUILTIN, null,
                "Atmospheric misty horizon, glossy rain reflections & dramatic bloom", createMistyProfile(), null);
    }

    private static PackEntry createPastelEntry() {
        return new PackEntry(PACK_PASTEL, PACK_PASTEL, PackKind.BUILTIN, null,
                "Dreamy Sakura rose-gold sunlight, silky bloom & soft pastel mist", createPastelProfile(), null);
    }
}
