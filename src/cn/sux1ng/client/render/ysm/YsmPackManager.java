package cn.sux1ng.client.render.ysm;

import cn.sux1ng.client.render.mmd.MmdAnimator;
import cn.sux1ng.client.render.mmd.PmxModel;
import cn.sux1ng.client.render.mmd.TgaImageReader;
import cn.sux1ng.client.render.mmd.VmdMotion;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Discovers and loads both Open Yes Steve Model (YSM Spec 1 &amp; Spec 2 / Bedrock 1.12.0) packs
 * AND MikuMikuDance ({@code .pmx} + {@code .tga}/{@code .png} + {@code .vmd}) model packs from:
 * <ul>
 *   <li>Bundled built-in demo pack {@code MeowNeko} ({@code /assets/meowclient/ysm/meow_neko/})</li>
 *   <li>Open directories and {@code .zip} archives in {@code MeowClient/ysm/} and {@code MeowClient/mmd/}</li>
 * </ul>
 * Gracefully detects and skips closed-source encrypted {@code .ysm} DRM archives without crashing.
 */
public final class YsmPackManager {
    public static final String BUILTIN_ID = "MeowNeko";

    public enum PackKind {
        YSM_BEDROCK,
        MMD_PMX
    }

    public static final class TextureSlot {
        public final String name;
        public final byte[] imageBytes;

        TextureSlot(String name, byte[] imageBytes) {
            this.name = name;
            this.imageBytes = imageBytes;
        }
    }

    public static final class YsmPack {
        public final String id;
        public final String displayName;
        public final PackKind kind;
        // YSM Bedrock fields
        public final BedrockGeoModel mainModel;
        public final BedrockGeoModel armModel;
        public final BedrockAnimSet animations;      // main.animation.json (locomotion + pre_parallel/parallel)
        public final BedrockAnimSet extraAnimations; // extra.animation.json (emotes)
        public final BedrockAnimSet armAnimations;   // fp_arm / arm animations
        public final Map<String, Float> defaultVars;
        public final Map<String, String> emoteLabelsZh;
        public final Map<String, String> emoteLabelsEn;
        // MMD PMX fields
        public final PmxModel pmxModel;
        public final MmdAnimator mmdAnimator;
        public final Map<String, VmdMotion> vmdMotions;
        // Common
        public final List<TextureSlot> textures;
        public final float heightScale;

        YsmPack(String id, String displayName, BedrockGeoModel mainModel, BedrockGeoModel armModel,
                BedrockAnimSet animations, BedrockAnimSet extraAnimations, BedrockAnimSet armAnimations,
                Map<String, Float> defaultVars, Map<String, String> emoteLabelsZh, Map<String, String> emoteLabelsEn,
                List<TextureSlot> textures, float heightScale) {
            this.id = id;
            this.displayName = displayName;
            this.kind = PackKind.YSM_BEDROCK;
            this.mainModel = mainModel;
            this.armModel = armModel != null ? armModel : mainModel;
            this.animations = animations != null ? animations : BedrockAnimSet.empty();
            this.extraAnimations = extraAnimations != null ? extraAnimations : BedrockAnimSet.empty();
            this.armAnimations = armAnimations != null ? armAnimations : BedrockAnimSet.empty();
            this.defaultVars = Collections.unmodifiableMap(defaultVars != null ? defaultVars : Collections.<String, Float>emptyMap());
            this.emoteLabelsZh = Collections.unmodifiableMap(emoteLabelsZh != null ? emoteLabelsZh : Collections.<String, String>emptyMap());
            this.emoteLabelsEn = Collections.unmodifiableMap(emoteLabelsEn != null ? emoteLabelsEn : Collections.<String, String>emptyMap());
            this.pmxModel = null;
            this.mmdAnimator = null;
            this.vmdMotions = Collections.emptyMap();
            this.textures = Collections.unmodifiableList(textures);
            this.heightScale = heightScale > 0.1f ? heightScale : 1.0f;
        }

        YsmPack(String id, String displayName, PmxModel pmxModel, Map<String, VmdMotion> vmdMotions,
                List<TextureSlot> textures) {
            this.id = id;
            this.displayName = displayName;
            this.kind = PackKind.MMD_PMX;
            this.mainModel = null;
            this.armModel = null;
            this.animations = BedrockAnimSet.empty();
            this.extraAnimations = BedrockAnimSet.empty();
            this.armAnimations = BedrockAnimSet.empty();
            this.defaultVars = Collections.emptyMap();
            this.emoteLabelsZh = Collections.emptyMap();
            this.emoteLabelsEn = Collections.emptyMap();
            this.pmxModel = pmxModel;
            this.mmdAnimator = new MmdAnimator(pmxModel);
            this.vmdMotions = Collections.unmodifiableMap(vmdMotions != null ? vmdMotions : Collections.<String, VmdMotion>emptyMap());
            this.textures = Collections.unmodifiableList(textures);
            this.heightScale = 1.0f;
        }

        public boolean isMmd() {
            return kind == PackKind.MMD_PMX && pmxModel != null;
        }

        public int boneCount() {
            if (isMmd()) return pmxModel.bones.size();
            return mainModel != null ? mainModel.allBones.size() : 0;
        }

        public List<String> listEmoteNames() {
            if (isMmd()) {
                List<String> out = new ArrayList<>(vmdMotions.keySet());
                Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
                return out;
            }
            List<String> extra = extraAnimations.listEmoteNames();
            if (!extra.isEmpty()) return extra;
            return animations.listEmoteNames();
        }

        public BedrockAnimSet.Clip findEmoteClip(String name) {
            if (name == null || name.isEmpty() || isMmd()) return null;
            BedrockAnimSet.Clip c = extraAnimations.findClip(name);
            if (c != null) return c;
            return animations.findClip(name);
        }

        public VmdMotion findVmdMotion(String name) {
            if (name == null || name.isEmpty() || !isMmd()) return null;
            VmdMotion exact = vmdMotions.get(name);
            if (exact != null) return exact;
            for (Map.Entry<String, VmdMotion> e : vmdMotions.entrySet()) {
                if (e.getKey().equalsIgnoreCase(name)) return e.getValue();
            }
            return null;
        }

        public String emoteLabel(String clipName, boolean zh) {
            if (clipName == null) return "";
            String k = clipName.toLowerCase(Locale.ROOT);
            if (zh && emoteLabelsZh.containsKey(k)) return emoteLabelsZh.get(k);
            if (emoteLabelsEn.containsKey(k)) return emoteLabelsEn.get(k);
            if (emoteLabelsZh.containsKey(k)) return emoteLabelsZh.get(k);
            return null;
        }
    }

    private static final YsmPackManager INSTANCE = new YsmPackManager();

    public static YsmPackManager get() {
        return INSTANCE;
    }

    private final List<YsmPack> packs = new ArrayList<>();
    private final Map<String, ResourceLocation> uploadedTextures = new HashMap<>();
    private final Map<String, Integer> standaloneTextures = new HashMap<>();
    private TextureManager boundTextureManager;
    private File testDirOverride;
    private boolean scanned;
    private int encryptedYsmCount;

    private YsmPackManager() {
    }

    public synchronized void setDirectoryOverrideForTest(File dir) {
        this.testDirOverride = dir;
        this.scanned = false;
    }

    public synchronized File getYsmDir() {
        if (testDirOverride != null) {
            if (!testDirOverride.exists()) testDirOverride.mkdirs();
            return testDirOverride;
        }
        Minecraft mc = Minecraft.getMinecraft();
        File base = (mc != null && mc.mcDataDir != null) ? mc.mcDataDir : new File(".");
        File dir = new File(base, "MeowClient/ysm");
        if (!dir.exists()) {
            dir.mkdirs();
            writeYsmReadme(dir);
        }
        return dir;
    }

    public synchronized File getMmdDir() {
        if (testDirOverride != null) {
            return testDirOverride;
        }
        Minecraft mc = Minecraft.getMinecraft();
        File base = (mc != null && mc.mcDataDir != null) ? mc.mcDataDir : new File(".");
        File dir = new File(base, "MeowClient/mmd");
        if (!dir.exists()) {
            dir.mkdirs();
            writeMmdReadme(dir);
        }
        return dir;
    }

    private static void writeYsmReadme(File dir) {
        try {
            File readme = new File(dir, "README.txt");
            if (!readme.exists()) {
                String msg = "MeowClient YSM & MMD Model Folder\n"
                        + "==================================\n"
                        + "Drop open YSM model folders / .zip packs (Spec 1 or Spec 2) OR MMD (.pmx) folders here:\n"
                        + "  - YSM: ysm.json + models/main.json + animations/main.animation.json + textures/*.png\n"
                        + "  - MMD: *.pmx + Textures/*.tga/*.png + optional Pose/*.vmd (also scanned in MeowClient/mmd/)\n\n"
                        + "Note: Encrypted proprietary .ysm DRM archives cannot be decrypted;\n"
                        + "use open folders, .zip packs, Blockbench Bedrock exports, or MMD .pmx folders.\n";
                Files.write(readme.toPath(), msg.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }

    private static void writeMmdReadme(File dir) {
        try {
            File readme = new File(dir, "README.txt");
            if (!readme.exists()) {
                String msg = "MeowClient MMD (.pmx / .vmd) Model Folder\n"
                        + "=========================================\n"
                        + "Drop unpacked MikuMikuDance model folders (or .zip archives) here containing:\n"
                        + "  - *.pmx (PMX 2.0 / 2.1 skeletal mesh)\n"
                        + "  - Textures (*.tga, *.png, *.jpg)\n"
                        + "  - Optional *.vmd poses / dance motions (e.g. Pose/*.vmd)\n";
                Files.write(readme.toPath(), msg.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }

    public synchronized void ensureLoaded() {
        if (!scanned) {
            reload();
        }
    }

    public synchronized void reload() {
        scanned = true;
        packs.clear();
        encryptedYsmCount = 0;

        YsmPack builtin = loadBuiltinMeowNeko();
        if (builtin != null) {
            packs.add(builtin);
        }

        scanDirectory(getYsmDir());
        File mmdDir = getMmdDir();
        if (mmdDir != null && !mmdDir.equals(getYsmDir())) {
            scanDirectory(mmdDir);
        }
    }

    private void scanDirectory(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        List<File> sorted = new ArrayList<>();
        Collections.addAll(sorted, files);
        sorted.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : sorted) {
            String low = f.getName().toLowerCase(Locale.ROOT);
            if (f.isFile() && low.endsWith(".ysm")) {
                encryptedYsmCount++;
                continue;
            }
            YsmPack loaded = f.isDirectory() ? loadFolderPack(f) : (low.endsWith(".zip") ? loadZipPack(f) : null);
            if (loaded != null && !containsPackId(loaded.id)) {
                packs.add(loaded);
            }
        }
    }

    private boolean containsPackId(String id) {
        for (YsmPack p : packs) {
            if (p.id.equalsIgnoreCase(id)) return true;
        }
        return false;
    }

    public synchronized List<YsmPack> listPacks() {
        ensureLoaded();
        return new ArrayList<>(packs);
    }

    public synchronized String[] packNames() {
        ensureLoaded();
        if (packs.isEmpty()) return new String[]{BUILTIN_ID};
        String[] arr = new String[packs.size()];
        for (int i = 0; i < packs.size(); i++) arr[i] = packs.get(i).id;
        return arr;
    }

    public synchronized YsmPack getPack(String id) {
        ensureLoaded();
        if (packs.isEmpty()) return null;
        if (id != null) {
            for (YsmPack p : packs) {
                if (p.id.equalsIgnoreCase(id) || p.displayName.equalsIgnoreCase(id)) return p;
            }
        }
        return packs.get(0);
    }

    public int getEncryptedYsmCount() {
        ensureLoaded();
        return encryptedYsmCount;
    }

    /** Uploads (and caches) a pack's PNG or TGA texture into Minecraft's TextureManager -> VkTextureManager. */
    public synchronized ResourceLocation bindTexture(YsmPack pack, int textureIndex) {
        if (pack == null || pack.textures.isEmpty()) return null;
        if (textureIndex < 0) return null;
        int idx = pack.isMmd() ? textureIndex : (textureIndex % pack.textures.size());
        if (idx < 0 || idx >= pack.textures.size()) return null;
        TextureSlot slot = pack.textures.get(idx);
        if (slot == null || slot.imageBytes == null || slot.imageBytes.length == 0) return null;
        String key = pack.id + "::" + idx + "::" + slot.name;

        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) {
            Integer glId = standaloneTextures.get(key);
            if (glId != null && glId > 0) {
                GlStateManager.bindTexture(glId);
                return new ResourceLocation("meowclient", "ysm_standalone_" + idx);
            }
            try {
                BufferedImage img = TgaImageReader.read(slot.name, slot.imageBytes);
                if (img == null) return null;
                int w = img.getWidth();
                int h = img.getHeight();
                int[] argb = new int[w * h];
                img.getRGB(0, 0, w, h, argb, 0, w);
                ByteBuffer rgba = ByteBuffer.allocateDirect(w * h * 4);
                for (int px : argb) {
                    rgba.put((byte) ((px >>> 16) & 255));
                    rgba.put((byte) ((px >>> 8) & 255));
                    rgba.put((byte) (px & 255));
                    rgba.put((byte) ((px >>> 24) & 255));
                }
                rgba.flip();
                int id = GL11.glGenTextures();
                GlStateManager.bindTexture(id);
                int filter = pack.isMmd() ? GL11.GL_LINEAR : GL11.GL_NEAREST;
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, w, h, 0,
                        GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, rgba);
                standaloneTextures.put(key, id);
                return new ResourceLocation("meowclient", "ysm_standalone_" + idx);
            } catch (Throwable t) {
                t.printStackTrace();
                return null;
            }
        }

        TextureManager tm = mc.getTextureManager();
        if (tm != boundTextureManager) {
            uploadedTextures.clear();
            boundTextureManager = tm;
        }
        ResourceLocation cached = uploadedTextures.get(key);
        if (cached != null) {
            tm.bindTexture(cached);
            return cached;
        }
        try {
            BufferedImage img = TgaImageReader.read(slot.name, slot.imageBytes);
            if (img == null) return null;
            DynamicTexture dyn = new DynamicTexture(img);
            ResourceLocation loc = tm.getDynamicTextureLocation("meow_ysm_" + sanitize(pack.id) + "_" + idx, dyn);
            uploadedTextures.put(key, loc);
            tm.bindTexture(loc);
            return loc;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static YsmPack loadBuiltinMeowNeko() {
        try {
            String base = "/assets/meowclient/ysm/meow_neko/";
            String geoJson = readResourceText(base + "main.geo.json");
            String animJson = readResourceText(base + "main.animation.json");
            byte[] texBytes = readResourceBytes(base + "texture.png");
            if (geoJson == null || texBytes == null) return null;
            BedrockGeoModel geo = BedrockGeoModel.parse(geoJson);
            if (geo == null) return null;
            BedrockAnimSet anim = BedrockAnimSet.parse(animJson);
            List<TextureSlot> tex = Collections.singletonList(new TextureSlot("texture.png", texBytes));
            return new YsmPack(BUILTIN_ID, BUILTIN_ID, geo, geo, anim, BedrockAnimSet.empty(),
                    BedrockAnimSet.empty(), Collections.<String, Float>emptyMap(),
                    Collections.<String, String>emptyMap(), Collections.<String, String>emptyMap(),
                    tex, 1.0f);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static YsmPack loadFolderPack(File folder) {
        if (folder == null || !folder.isDirectory()) return null;
        try {
            Map<String, byte[]> files = new HashMap<>();
            collectFolderFiles(folder, "", files);
            return assemblePack(folder.getName(), files);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static YsmPack loadZipPack(File zipFile) {
        if (zipFile == null || !zipFile.isFile()) return null;
        try (ZipFile zf = new ZipFile(zipFile)) {
            Map<String, byte[]> files = new HashMap<>();
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (ze.isDirectory() || ze.getSize() > 32L * 1024L * 1024L) continue;
                String rel = ze.getName().replace('\\', '/');
                if (rel.startsWith("/")) rel = rel.substring(1);
                try (InputStream is = zf.getInputStream(ze)) {
                    files.put(rel, readStreamBytes(is));
                }
            }
            String baseName = zipFile.getName();
            if (baseName.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                baseName = baseName.substring(0, baseName.length() - 4);
            }
            return assemblePack(baseName, files);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static YsmPack assemblePack(String fallbackName, Map<String, byte[]> files) {
        if (files.isEmpty()) return null;

        // Check for MMD (.pmx) model pack first if no ysm.json exists
        boolean hasYsmManifest = false;
        String pmxKey = null;
        for (String k : files.keySet()) {
            String low = k.toLowerCase(Locale.ROOT);
            if (low.equals("ysm.json") || low.endsWith("/ysm.json")) hasYsmManifest = true;
            if (low.endsWith(".pmx") && (pmxKey == null || k.length() < pmxKey.length())) {
                pmxKey = k;
            }
        }
        if (!hasYsmManifest && pmxKey != null) {
            YsmPack mmd = assembleMmdPack(fallbackName, pmxKey, files);
            if (mmd != null) return mmd;
        }

        // YSM Spec 1 / Spec 2 / Blockbench Bedrock pack
        String rootPrefix = findManifestPrefix(files);
        String displayName = fallbackName;
        String mainGeoPath = null;
        String armGeoPath = null;
        String mainAnimPath = null;
        String extraAnimPath = null;
        String fpArmAnimPath = null;
        String armAnimPath = null;
        float heightScale = 1.0f;
        List<String> manifestTextures = new ArrayList<>();
        Map<String, Float> defaultVars = new HashMap<>();

        byte[] manifestBytes = lookupRelative(files, rootPrefix, "ysm.json");
        if (manifestBytes != null) {
            try {
                JsonObject m = new JsonParser().parse(new String(manifestBytes, StandardCharsets.UTF_8)).getAsJsonObject();
                if (m.has("metadata") && m.get("metadata").isJsonObject()) {
                    JsonObject md = m.getAsJsonObject("metadata");
                    if (md.has("name")) displayName = stripFormatting(md.get("name").getAsString());
                }
                if (m.has("properties") && m.get("properties").isJsonObject()) {
                    JsonObject props = m.getAsJsonObject("properties");
                    if (props.has("height_scale")) heightScale = props.get("height_scale").getAsFloat();
                    if (props.has("extra_animation_buttons") && props.get("extra_animation_buttons").isJsonArray()) {
                        parseDefaultButtonVars(props.getAsJsonArray("extra_animation_buttons"), defaultVars);
                    }
                }
                if (m.has("files") && m.get("files").isJsonObject()) {
                    JsonObject fObj = m.getAsJsonObject("files");
                    if (fObj.has("player") && fObj.get("player").isJsonObject()) {
                        JsonObject pl = fObj.getAsJsonObject("player");
                        if (pl.has("model") && pl.get("model").isJsonObject()) {
                            JsonObject mod = pl.getAsJsonObject("model");
                            if (mod.has("main")) mainGeoPath = mod.get("main").getAsString();
                            if (mod.has("arm")) armGeoPath = mod.get("arm").getAsString();
                        }
                        if (pl.has("animation") && pl.get("animation").isJsonObject()) {
                            JsonObject an = pl.getAsJsonObject("animation");
                            if (an.has("main")) mainAnimPath = an.get("main").getAsString();
                            if (an.has("extra")) extraAnimPath = an.get("extra").getAsString();
                            if (an.has("fp_arm")) fpArmAnimPath = an.get("fp_arm").getAsString();
                            if (an.has("arm")) armAnimPath = an.get("arm").getAsString();
                        }
                        if (pl.has("texture") && pl.get("texture").isJsonArray()) {
                            JsonArray ta = pl.getAsJsonArray("texture");
                            for (int i = 0; i < ta.size(); i++) {
                                JsonElement te = ta.get(i);
                                if (te.isJsonPrimitive()) manifestTextures.add(te.getAsString());
                                else if (te.isJsonObject() && te.getAsJsonObject().has("uv")) {
                                    manifestTextures.add(te.getAsJsonObject().get("uv").getAsString());
                                }
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        byte[] mainGeoBytes = mainGeoPath != null ? lookupRelative(files, rootPrefix, mainGeoPath) : null;
        if (mainGeoBytes == null) mainGeoBytes = lookupBySuffix(files, "main.geo.json");
        if (mainGeoBytes == null) mainGeoBytes = lookupBySuffix(files, "models/main.json");
        if (mainGeoBytes == null) mainGeoBytes = lookupBySuffix(files, ".geo.json");
        if (mainGeoBytes == null) return null;

        BedrockGeoModel mainGeo = BedrockGeoModel.parse(new String(mainGeoBytes, StandardCharsets.UTF_8));
        if (mainGeo == null) return null;

        BedrockGeoModel armGeo = mainGeo;
        byte[] armBytes = armGeoPath != null ? lookupRelative(files, rootPrefix, armGeoPath) : null;
        if (armBytes == null) armBytes = lookupBySuffix(files, "arm.geo.json");
        if (armBytes == null) armBytes = lookupBySuffix(files, "models/arm.json");
        if (armBytes != null && armBytes != mainGeoBytes) {
            BedrockGeoModel parsedArm = BedrockGeoModel.parse(new String(armBytes, StandardCharsets.UTF_8));
            if (parsedArm != null) armGeo = parsedArm;
        }

        // Load main, extra, and arm animations cleanly in SEPARATE slots (never merge slashblade/tac/boat!)
        byte[] mainAnimBytes = mainAnimPath != null ? lookupRelative(files, rootPrefix, mainAnimPath) : null;
        if (mainAnimBytes == null) mainAnimBytes = lookupBySuffix(files, "main.animation.json");
        if (mainAnimBytes == null) mainAnimBytes = lookupBySuffix(files, ".animation.json");
        BedrockAnimSet mainAnim = mainAnimBytes != null
                ? BedrockAnimSet.parse(new String(mainAnimBytes, StandardCharsets.UTF_8))
                : BedrockAnimSet.empty();

        byte[] extraAnimBytes = extraAnimPath != null ? lookupRelative(files, rootPrefix, extraAnimPath) : null;
        if (extraAnimBytes == null) extraAnimBytes = lookupBySuffix(files, "extra.animation.json");
        BedrockAnimSet extraAnim = (extraAnimBytes != null && extraAnimBytes != mainAnimBytes)
                ? BedrockAnimSet.parse(new String(extraAnimBytes, StandardCharsets.UTF_8))
                : BedrockAnimSet.empty();

        byte[] armAnimBytes = fpArmAnimPath != null ? lookupRelative(files, rootPrefix, fpArmAnimPath) : null;
        if (armAnimBytes == null && armAnimPath != null) armAnimBytes = lookupRelative(files, rootPrefix, armAnimPath);
        BedrockAnimSet armAnim = armAnimBytes != null
                ? BedrockAnimSet.parse(new String(armAnimBytes, StandardCharsets.UTF_8))
                : BedrockAnimSet.empty();

        // Read YSM Spec 2 language files for localized emote labels
        Map<String, String> labelsZh = parseEmoteLang(lookupRelative(files, rootPrefix, "lang/zh_cn.json"));
        Map<String, String> labelsEn = parseEmoteLang(lookupRelative(files, rootPrefix, "lang/en_us.json"));

        List<TextureSlot> texList = new ArrayList<>();
        for (String tp : manifestTextures) {
            byte[] tb = lookupRelative(files, rootPrefix, tp);
            if (tb != null) texList.add(new TextureSlot(tp, tb));
        }
        if (texList.isEmpty()) {
            List<String> keys = new ArrayList<>(files.keySet());
            Collections.sort(keys, String.CASE_INSENSITIVE_ORDER);
            for (String k : keys) {
                String low = k.toLowerCase(Locale.ROOT);
                if (low.endsWith(".png")
                        && !low.contains("preview") && !low.contains("icon")
                        && !low.contains("avatar/") && !low.contains("gui/")
                        && !low.endsWith("arrow.png") && !low.endsWith("boat.png")
                        && !low.endsWith("minecart.png") && !low.endsWith("fishing_bobber.png")) {
                    texList.add(new TextureSlot(k, files.get(k)));
                }
            }
        }
        if (texList.isEmpty()) return null;

        return new YsmPack(fallbackName, displayName, mainGeo, armGeo, mainAnim, extraAnim, armAnim,
                defaultVars, labelsZh, labelsEn, texList, heightScale);
    }

    private static YsmPack assembleMmdPack(String fallbackName, String pmxKey, Map<String, byte[]> files) {
        byte[] pmxBytes = files.get(pmxKey);
        PmxModel pmx = PmxModel.parse(pmxBytes);
        if (pmx == null) return null;

        int slash = pmxKey.lastIndexOf('/');
        String pmxPrefix = slash >= 0 ? pmxKey.substring(0, slash + 1) : "";

        // Resolve all PMX material textures in exact index order (supports .tga & .png!)
        List<TextureSlot> texSlots = new ArrayList<>(pmx.texturePaths.size());
        for (String tp : pmx.texturePaths) {
            byte[] tb = lookupRelative(files, pmxPrefix, tp);
            if (tb == null) {
                // Fallback: look up by filename anywhere in pack (handles Japanese path casing / folder differences)
                String clean = tp.replace('\\', '/');
                int s = clean.lastIndexOf('/');
                String fileName = s >= 0 ? clean.substring(s + 1) : clean;
                tb = lookupBySuffix(files, fileName);
            }
            texSlots.add(new TextureSlot(tp, tb));
        }

        // Discover any .vmd pose / dance motion files in the pack
        Map<String, VmdMotion> vmds = new LinkedHashMap<>();
        List<String> keys = new ArrayList<>(files.keySet());
        Collections.sort(keys, String.CASE_INSENSITIVE_ORDER);
        for (String k : keys) {
            if (!k.toLowerCase(Locale.ROOT).endsWith(".vmd")) continue;
            String leaf = k;
            int s = leaf.lastIndexOf('/');
            if (s >= 0) leaf = leaf.substring(s + 1);
            if (leaf.toLowerCase(Locale.ROOT).endsWith(".vmd")) {
                leaf = leaf.substring(0, leaf.length() - 4);
            }
            VmdMotion mot = VmdMotion.parse(leaf, files.get(k));
            if (mot != null && !mot.boneTracks.isEmpty()) {
                vmds.put(leaf, mot);
            }
        }

        String displayName = pmx.displayName(fallbackName);
        return new YsmPack(fallbackName, displayName, pmx, vmds, texSlots);
    }

    private static void parseDefaultButtonVars(JsonArray buttons, Map<String, Float> out) {
        for (int i = 0; i < buttons.size(); i++) {
            if (!buttons.get(i).isJsonObject()) continue;
            JsonObject btn = buttons.get(i).getAsJsonObject();
            if (!btn.has("config_forms") || !btn.get("config_forms").isJsonArray()) continue;
            JsonArray forms = btn.getAsJsonArray("config_forms");
            for (int f = 0; f < forms.size(); f++) {
                if (!forms.get(f).isJsonObject()) continue;
                JsonObject form = forms.get(f).getAsJsonObject();
                if (!form.has("value") || !form.get("value").isJsonPrimitive()) continue;
                String vname = form.get("value").getAsString().trim();
                if (vname.startsWith("v.")) vname = vname.substring(2);
                else if (vname.startsWith("variable.")) vname = vname.substring(9);
                float def = form.has("min") && form.get("min").isJsonPrimitive() ? form.get("min").getAsFloat() : 0f;
                out.put(vname.toLowerCase(Locale.ROOT), def);
            }
        }
    }

    private static Map<String, String> parseEmoteLang(byte[] bytes) {
        if (bytes == null) return Collections.emptyMap();
        Map<String, String> out = new HashMap<>();
        try {
            JsonObject obj = new JsonParser().parse(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                String k = e.getKey();
                if (!e.getValue().isJsonPrimitive()) continue;
                if (k.startsWith("properties.extra_animation.") && !k.endsWith(".desc")) {
                    String clip = k.substring("properties.extra_animation.".length()).toLowerCase(Locale.ROOT);
                    String label = stripFormatting(e.getValue().getAsString()).trim();
                    if (!label.isEmpty()) {
                        out.put(clip, label);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String stripFormatting(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\u00a7' && i + 1 < s.length()) {
                i++;
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String findManifestPrefix(Map<String, byte[]> files) {
        for (String k : files.keySet()) {
            String low = k.toLowerCase(Locale.ROOT);
            if (low.equals("ysm.json")) return "";
            if (low.endsWith("/ysm.json")) return k.substring(0, k.length() - "ysm.json".length());
        }
        return "";
    }

    private static byte[] lookupRelative(Map<String, byte[]> files, String prefix, String path) {
        if (path == null) return null;
        String clean = path.replace('\\', '/');
        while (clean.startsWith("./")) clean = clean.substring(2);
        while (clean.startsWith("/")) clean = clean.substring(1);
        String target = (prefix + clean).toLowerCase(Locale.ROOT);
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            if (e.getKey().toLowerCase(Locale.ROOT).equals(target)) return e.getValue();
        }
        String lowClean = clean.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            String k = e.getKey().toLowerCase(Locale.ROOT);
            if (k.equals(lowClean) || k.endsWith("/" + lowClean)) return e.getValue();
        }
        return null;
    }

    private static byte[] lookupBySuffix(Map<String, byte[]> files, String suffix) {
        String low = suffix.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            if (e.getKey().toLowerCase(Locale.ROOT).endsWith(low)) return e.getValue();
        }
        return null;
    }

    private static void collectFolderFiles(File dir, String prefix, Map<String, byte[]> out) {
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            String rel = prefix.isEmpty() ? f.getName() : (prefix + "/" + f.getName());
            if (f.isDirectory()) {
                collectFolderFiles(f, rel, out);
            } else if (f.isFile() && f.length() > 0 && f.length() <= 32L * 1024L * 1024L) {
                String low = f.getName().toLowerCase(Locale.ROOT);
                // Only load model/animation/texture/lang/manifest files (skip unused giant shader/video/fx files)
                if (low.endsWith(".json") || low.endsWith(".pmx") || low.endsWith(".vmd")
                        || low.endsWith(".png") || low.endsWith(".tga") || low.endsWith(".jpg") || low.endsWith(".jpeg")) {
                    try {
                        out.put(rel, Files.readAllBytes(f.toPath()));
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    private static String readResourceText(String path) throws Exception {
        byte[] b = readResourceBytes(path);
        return b == null ? null : new String(b, StandardCharsets.UTF_8);
    }

    private static byte[] readResourceBytes(String path) throws Exception {
        try (InputStream is = YsmPackManager.class.getResourceAsStream(path)) {
            if (is == null) return null;
            return readStreamBytes(is);
        }
    }

    private static byte[] readStreamBytes(InputStream is) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static String sanitize(String s) {
        return s == null ? "pack" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
    }
}
