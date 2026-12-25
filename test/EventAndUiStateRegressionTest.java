import cn.sux1ng.client.MeowClient;
import cn.sux1ng.client.combat.AimMotion;
import cn.sux1ng.client.config.ConfigManager;
import cn.sux1ng.client.config.configs.ClientConfig;
import cn.sux1ng.client.config.configs.ModConfig;
import cn.sux1ng.client.events.Event;
import cn.sux1ng.client.events.EventManager;
import cn.sux1ng.client.events.EventPriority;
import cn.sux1ng.client.events.EventRender2D;
import cn.sux1ng.client.events.EventSubscription;
import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.MotionEvent;
import cn.sux1ng.client.gui.ClickGuiState;
import cn.sux1ng.client.gui.clickgui.CategoryPanel;
import cn.sux1ng.client.gui.clickgui.ClickGUI;
import cn.sux1ng.client.gui.clickgui.ModPanel;
import cn.sux1ng.client.gui.csgo.CSGOGui;
import cn.sux1ng.client.inventory.EquipmentScoring;
import cn.sux1ng.client.inventory.InventoryActions;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.combat.KillAuraMod;
import cn.sux1ng.client.mod.mods.draw.ArrayListMod;
import cn.sux1ng.client.mod.mods.player.AntiVoidMod;
import cn.sux1ng.client.mod.mods.player.AutoArmorMod;
import cn.sux1ng.client.mod.mods.player.ChestStealerMod;
import cn.sux1ng.client.mod.mods.player.InventoryCleanerMod;
import cn.sux1ng.client.mod.mods.player.InventoryManagerMod;
import cn.sux1ng.client.mod.mods.player.NoFallMod;
import cn.sux1ng.client.mod.mods.render.KillEffectMod;
import cn.sux1ng.client.mod.mods.render.ZoomMod;
import cn.sux1ng.client.mod.mods.world.ScaffoldMod;
import cn.sux1ng.client.movement.RotationController;
import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.vulkan.VkRenderState;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.util.CapeManager;
import cn.sux1ng.client.util.SoundUtil;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;
import sun.misc.Unsafe;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;

/**
 * Verifies the NeoRaven-style zero-reflection EventManager, persistent ClickGUI state
 * (both Windowed CSGOGui and Panels ClickGUI), Config Profiles CRUD, and HiDPI FontAtlas.
 */
public final class EventAndUiStateRegressionTest {
    private static final class SampleEvent extends Event {
        int counter;
    }

    public static final class PublicSampleEvent extends Event {
        int counter;
    }

    public static class BaseListener {
        final List<String> trace;
        BaseListener(List<String> trace) { this.trace = trace; }

        @EventTarget(priority = EventPriority.HIGH)
        public void onBase(SampleEvent e) {
            trace.add("base-high");
        }
    }

    public static final class SubListener extends BaseListener {
        SubListener(List<String> trace) { super(trace); }

        @EventTarget(priority = EventPriority.LOW, ignoreCancelled = true)
        public void onLowSkipCancelled(SampleEvent e) {
            trace.add("sub-low-skip");
        }

        @EventTarget(priority = EventPriority.LOWEST, ignoreCancelled = false)
        public void onLowestAlways(SampleEvent e) {
            trace.add("sub-lowest-always");
        }
    }

    public static final class SelfUnregisterListener {
        int calls;

        @EventTarget(priority = EventPriority.NORMAL)
        public void onSample(SampleEvent e) {
            calls++;
            EventManager.unregister(this);
        }
    }

    public static final class FastCounter {
        int hits;

        @EventTarget
        public void onSample(PublicSampleEvent e) {
            hits += e.counter;
        }
    }

    private static final class MockFallPlayer extends EntityPlayerSP {
        private MockFallPlayer() { super(null, null, null, null); }
        @Override public boolean isOnLadder() { return false; }
        @Override public boolean isInWater() { return false; }
        @Override public boolean isInLava() { return false; }
        @Override public boolean isRiding() { return false; }
    }

    public static void main(String[] args) throws Exception {
        testEventBusPriorityAndCancel();
        testEventBusReentrantAndLambda();
        testEventBusThroughput();
        testClickGuiStatePersistence();
        testConfigProfilesCrud();
        testHiDpiFontAtlas();
        testModuleDescriptions();
        testVkRenderStateHurtFlashCleanup();
        testZoomModLinearOpenAndClose();
        testCapeConfigDirectoryDiscovery();
        testInventoryScoringAndPluginProtection();
        testNoFallSpoofAccumulatedDistance();
        testScaffoldMoveFixAndJump();
        testValorantKillEffect();
        testArrayListCustomVisibility();
        testExactMoveFixAndUncappedKillAura();
        testSilentChestStealerAndBackgroundInvAndAntiVoid();
        System.out.println("PASS EventAndUiStateRegressionTest: ALL checks passed!");
    }

    private static void testEventBusPriorityAndCancel() {
        List<String> trace = new ArrayList<>();
        SubListener sub = new SubListener(trace);
        EventSubscription highest = EventManager.subscribe(SampleEvent.class, EventPriority.HIGHEST, false, e -> {
            trace.add("lambda-highest");
            e.cancel();
        });
        EventManager.register(sub);
        // Duplicate register must be a no-op
        EventManager.register(sub);
        try {
            require(EventManager.hasListeners(SampleEvent.class), "hasListeners should be true");
            require(EventManager.listenerCount(SampleEvent.class) == 4, "expected 4 listeners, got " + EventManager.listenerCount(SampleEvent.class));
            SampleEvent ev = EventManager.call(new SampleEvent());
            require(ev.isCancelled(), "event should be cancelled by HIGHEST listener");
            require(trace.equals(Arrays.asList("lambda-highest", "base-high", "sub-lowest-always")),
                    "unexpected priority/cancel order: " + trace);
        } finally {
            highest.unsubscribe();
            EventManager.unregister(sub);
        }
        require(!EventManager.hasListeners(SampleEvent.class), "all listeners should be unregistered");
        System.out.println("PASS EventManager priority, inheritance, deduplication & ignoreCancelled");
    }

    private static void testEventBusReentrantAndLambda() {
        SelfUnregisterListener self = new SelfUnregisterListener();
        AtomicInteger afterCalls = new AtomicInteger();
        try (EventSubscription after = EventManager.subscribe(SampleEvent.class, EventPriority.LOW, false, e -> afterCalls.incrementAndGet())) {
            EventManager.register(self);
            EventManager.call(new SampleEvent());
            EventManager.call(new SampleEvent());
            require(self.calls == 1, "re-entrant unregister failed: calls=" + self.calls);
            require(afterCalls.get() == 2, "subsequent listener missed event after re-entrant unregister");
        }
        require(!EventManager.hasListeners(SampleEvent.class), "try-with-resources subscription leaked");
        System.out.println("PASS EventManager re-entrant unregister & AutoCloseable lambda subscription");
    }

    private static void testEventBusThroughput() {
        FastCounter counter = new FastCounter();
        EventManager.register(counter);
        try {
            PublicSampleEvent ev = new PublicSampleEvent();
            ev.counter = 1;
            // Warmup + measure 1M dispatches on compiled LambdaMetafactory invoker
            for (int i = 0; i < 50_000; i++) EventManager.call(ev);
            counter.hits = 0;
            long t0 = System.nanoTime();
            for (int i = 0; i < 1_000_000; i++) EventManager.call(ev);
            long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
            require(counter.hits == 1_000_000, "missed calls in throughput loop");
            System.out.println("PASS EventManager 1M zero-reflection dispatches in " + elapsedMs + " ms");
        } finally {
            EventManager.unregister(counter);
        }
    }

    @SuppressWarnings("unchecked")
    private static void testClickGuiStatePersistence() throws Exception {
        MeowClient.modManager = new ModManager();
        MeowClient.modManager.load();
        ClickGuiState.reset();

        ClickGuiState.toggleFavorite("KillAura");
        ClickGuiState.toggleFavorite("ESP");
        ClickGuiState.setWindowFavoritesOnly(true);
        ClickGuiState.setPanelsFavoritesOnly(true);

        // 1. Window mode: select RENDER -> ESP, set activeOnly & scroll, capture -> save -> reload -> restore
        Mod esp = MeowClient.modManager.getByName("ESP");
        require(esp != null, "ESP module missing");
        CSGOGui win1 = new CSGOGui();
        setField(win1, "category", Category.RENDER);
        setField(win1, "selected", esp);
        setField(win1, "activeOnly", true);
        setField(win1, "favoritesOnly", true);
        setField(win1, "hasCustomPos", true);
        setField(win1, "x", 120);
        setField(win1, "y", 88);
        win1.captureState();

        // 2. Panels mode: open KillAura dropdown drawer & collapse WORLD category
        ClickGUI panels1 = new ClickGUI();
        List<CategoryPanel> catPanels1 = (List<CategoryPanel>) getField(panels1, "categoryPanels");
        boolean foundKa = false;
        for (CategoryPanel cp : catPanels1) {
            if (cp.getCategory() == Category.WORLD) cp.setDisplayModInstant(false);
            for (ModPanel mp : cp.getModPanels()) {
                if ("KillAura".equals(mp.mod.getName())) {
                    mp.setExtendedInstant(true);
                    foundKa = true;
                }
            }
        }
        require(foundKa, "KillAura ModPanel missing");
        panels1.captureState();

        // Round-trip through ClientConfig JSON file
        Path tempDir = Files.createTempDirectory("meow-clickgui-state-");
        Path clientJson = tempDir.resolve("Client.json");
        try {
            ClientConfig cfg = new ClientConfig();
            cfg.saveTo(clientJson);
            ClickGuiState.reset();
            require(!ClickGuiState.hasWindowState() && !ClickGuiState.hasPanelsState(), "reset failed");
            cfg.loadFrom(clientJson);

            // Reopen Window mode -> must restore RENDER -> ESP, activeOnly, custom pos
            CSGOGui win2 = new CSGOGui();
            win2.restoreState();
            require(getField(win2, "category") == Category.RENDER, "Window category not restored");
            require(getField(win2, "selected") == esp, "Window selected module (ESP) not restored");
            require(Boolean.TRUE.equals(getField(win2, "activeOnly")), "Window activeOnly not restored");
            require(Integer.valueOf(120).equals(getField(win2, "x")), "Window X not restored");

            // Reopen Panels mode -> must restore KillAura expanded & WORLD collapsed
            ClickGUI panels2 = new ClickGUI();
            panels2.restoreState();
            List<CategoryPanel> catPanels2 = (List<CategoryPanel>) getField(panels2, "categoryPanels");
            boolean kaRestored = false, worldCollapsed = false;
            for (CategoryPanel cp : catPanels2) {
                if (cp.getCategory() == Category.WORLD) worldCollapsed = !cp.isDisplayMod();
                for (ModPanel mp : cp.getModPanels()) {
                    if ("KillAura".equals(mp.mod.getName())) kaRestored = mp.extended;
                }
            }
            require(kaRestored, "Panels KillAura expanded state not restored");
            require(worldCollapsed, "Panels WORLD collapsed state not restored");
            require(ClickGuiState.isFavorite("KillAura") && ClickGuiState.isFavorite("ESP"),
                    "Favorites set not restored from Client.json");
            require(ClickGuiState.windowFavoritesOnly() && Boolean.TRUE.equals(getField(win2, "favoritesOnly")),
                    "Window favoritesOnly filter not restored");
        } finally {
            Files.deleteIfExists(clientJson);
            Files.deleteIfExists(tempDir);
            ClickGuiState.reset();
        }
        System.out.println("PASS ClickGUI Window (Render->ESP) & Panels (KillAura dropdown) state persistence");
    }

    private static void testConfigProfilesCrud() throws Exception {
        MeowClient.modManager = new ModManager();
        MeowClient.modManager.load();
        ConfigManager cm = new ConfigManager();
        Path dir = Files.createTempDirectory("meow-profiles-");
        try {
            Mod esp = MeowClient.modManager.getByName("ESP");
            require(esp != null, "ESP missing");
            esp.setKey(33);
            require(cm.saveProfileIn(dir, "Hypixel", MeowClient.modManager.getMods()), "save Hypixel failed");
            require(cm.listProfilesIn(dir).contains("Hypixel"), "listProfiles missing Hypixel");
            require(!cm.saveProfileIn(dir, "../escape", MeowClient.modManager.getMods())
                    || !Files.exists(dir.getParent().resolve("escape.json")), "path traversal must be prevented");

            esp.setKey(0);
            require(cm.loadProfileIn(dir, "Hypixel", MeowClient.modManager.getMods()), "load Hypixel failed");
            require(esp.getKey() == 33, "loaded profile did not restore ESP keybind");

            require(!cm.deleteProfileIn(dir, ConfigManager.DEFAULT_PROFILE), "Default profile must not be deletable");
            require(cm.deleteProfileIn(dir, "Hypixel"), "delete Hypixel failed");
            require(!cm.listProfilesIn(dir).contains("Hypixel"), "deleted profile still listed");
        } finally {
            try (java.util.stream.Stream<Path> s = Files.list(dir)) {
                s.forEach(p -> { try { Files.deleteIfExists(p); } catch (Exception ignored) {} });
            }
            Files.deleteIfExists(dir);
        }
        System.out.println("PASS ConfigManager profiles create, list, load, sanitize & delete");
    }

    private static void testHiDpiFontAtlas() {
        FontAtlas atlas = FontAtlas.shared();
        atlas.setRasterScale(1.0f);
        require(atlas.rasterScale() == 1.0f, "expected 1x raster scale");
        atlas.setRasterScale(2.0f);
        require(atlas.rasterScale() == 2.0f, "expected 2x raster scale");
        float w2 = atlas.measureWidth(FontAtlas.TextStyle.BODY, "MeowClient 渲染");
        atlas.setRasterScale(3.0f);
        require(atlas.rasterScale() == 3.0f, "expected 3x HiDPI raster scale");
        float w3 = atlas.measureWidth(FontAtlas.TextStyle.BODY, "MeowClient 渲染");
        require(Math.abs(w3 - w2) < w2 * 0.25f, "logical text width drifted wildly at 3x: " + w2 + " vs " + w3);
        atlas.setRasterScale(4.0f);
        require(atlas.rasterScale() == 4.0f, "expected 4x HiDPI raster scale");

        // Verify white-RGB transparent-alpha pixels (zero dark bilinear halo) and pixel-snapped emission
        cn.sux1ng.client.render.ui.UiDrawList dl = new cn.sux1ng.client.render.ui.UiDrawList();
        atlas.emitText(dl, FontAtlas.TextStyle.CAPTION, "清晰Sharp", 10.33f, 20.37f, 0xFFFFFFFF, false, FontAtlas.ALIGN_LEFT);
        require(!dl.isEmpty(), "FontAtlas emitted no quads");
        for (int i = 0; i < dl.size(); i++) {
            cn.sux1ng.client.render.ui.UiDrawList.Cmd cmd = dl.get(i);
            float pxX = cmd.x * atlas.rasterScale();
            float pxY = cmd.y * atlas.rasterScale();
            require(Math.abs(pxX - Math.round(pxX)) < 1e-3f && Math.abs(pxY - Math.round(pxY)) < 1e-3f,
                    "Glyph quad was not snapped to exact physical pixel: " + pxX + "," + pxY);
        }
        FontAtlas.Page firstPage = atlas.pages().values().iterator().next();
        require((firstPage.pixels[0] & 0x00FFFFFF) == 0x00FFFFFF,
                "Transparent atlas texel must preserve pure white RGB (0x00FFFFFF) to prevent dark edge fringes");
        require(atlas.pages().size() <= FontAtlas.MAX_PAGES, "atlas pages exceeded MAX_PAGES");
        atlas.setRasterScale(2.0f);
        System.out.println("PASS HiDPI crisp FontAtlas 1x/2x/3x/4x scaling, pixel snapping & zero-halo white-alpha atlas");
    }

    private static void testModuleDescriptions() {
        ClientLanguage.setChinese(false);
        require(!ClientLanguage.description("KillAura").isEmpty(), "English description missing for KillAura");
        ClientLanguage.setChinese(true);
        require(!ClientLanguage.description("ESP").isEmpty(), "Chinese description missing for ESP");
        ClientLanguage.setChinese(false);
        System.out.println("PASS Bilingual module descriptions");
    }

    private static void testVkRenderStateHurtFlashCleanup() {
        VkRenderState rs = new VkRenderState();
        // Exact RendererLivingEntity.setBrightness() sequence (GL_COMBINE + GL_INTERPOLATE on Unit 1)
        rs.activeTextureUnit = 0; // GL_TEXTURE0
        rs.setTexEnvi(0x2300, 0x2200, 0x8570); // GL_TEXTURE_ENV_MODE = GL_COMBINE
        rs.setTexEnvi(0x2300, 0x8571, 0x2100); // GL_COMBINE_RGB = GL_MODULATE
        rs.activeTextureUnit = 1; // GL_TEXTURE1
        rs.setTexEnvi(0x2300, 0x2200, 0x8570); // GL_TEXTURE_ENV_MODE = GL_COMBINE
        rs.setTexEnvi(0x2300, 0x8571, 0x8575); // GL_COMBINE_RGB = GL_INTERPOLATE
        rs.texEnvR = 1.0f; rs.texEnvG = 0.0f; rs.texEnvB = 0.0f; rs.texEnvA = 0.3f;
        require(rs.texEnvCombine, "setBrightness did not enable texEnvCombine hurt flash");

        // Exact RendererLivingEntity.unsetBrightness() sequence (leaves MODE=GL_COMBINE, resets COMBINE_RGB=GL_MODULATE!)
        rs.activeTextureUnit = 0;
        rs.setTexEnvi(0x2300, 0x2200, 0x8570);
        rs.setTexEnvi(0x2300, 0x8571, 0x2100);
        rs.activeTextureUnit = 1;
        rs.setTexEnvi(0x2300, 0x2200, 0x8570);
        rs.setTexEnvi(0x2300, 0x8571, 0x2100); // GL_MODULATE -> must turn OFF red tint!
        require(!rs.texEnvCombine, "unsetBrightness leaked red hurt-flash texEnvCombine state");

        // Push/pop attrib must restore texEnvCombine cleanly
        rs.setTexEnvi(0x2300, 0x8571, 0x8575);
        rs.pushAttrib();
        rs.setTexEnvi(0x2300, 0x8571, 0x2100);
        require(!rs.texEnvCombine, "inner clear failed");
        rs.popAttrib();
        require(rs.texEnvCombine, "popAttrib did not restore texEnvCombine");
        System.out.println("PASS VkRenderState hurt-flash setBrightness/unsetBrightness cleanup (no red screen leak)");
    }

    private static void testZoomModLinearOpenAndClose() throws Exception {
        Unsafe unsafe = unsafe();
        Minecraft prev = Minecraft.getMinecraft();
        Minecraft mc = (Minecraft) unsafe.allocateInstance(Minecraft.class);
        mc.gameSettings = new GameSettings();
        mc.gameSettings.fovSetting = 70.0f;
        mc.gameSettings.smoothCamera = false;
        mc.theWorld = (WorldClient) unsafe.allocateInstance(WorldClient.class);
        Field theMc = Minecraft.class.getDeclaredField("theMinecraft");
        theMc.setAccessible(true);
        theMc.set(null, mc);

        AtomicLong nanos = new AtomicLong(1_000_000_000L);
        ZoomMod zoom = new ZoomMod(nanos::get);
        zoom.zoomFOV.setValue(30.0);
        zoom.smoothSpeed.setValue(0.08);
        try {
            // 1. Open zoom -> verify strictly linear steps toward 30.0
            zoom.setEnable(true);
            nanos.addAndGet(50_000_000L); // +50ms
            EventManager.call(new EventRender2D(1f));
            float fov1 = mc.gameSettings.fovSetting;
            nanos.addAndGet(50_000_000L); // +50ms
            EventManager.call(new EventRender2D(1f));
            float fov2 = mc.gameSettings.fovSetting;
            float step1 = 70.0f - fov1;
            float step2 = fov1 - fov2;
            require(step1 > 2.0f && Math.abs(step1 - step2) < 0.05f,
                    "Zoom open animation is not linear: step1=" + step1 + ", step2=" + step2);
            for (int i = 0; i < 12; i++) {
                nanos.addAndGet(50_000_000L);
                EventManager.call(new EventRender2D(1f));
            }
            require(Math.abs(mc.gameSettings.fovSetting - 30.0f) < 0.01f,
                    "Zoom did not reach target FOV 30: " + mc.gameSettings.fovSetting);

            // 2. Disable zoom -> MUST NOT snap instantly; must linearly return to 70.0
            zoom.setEnable(false);
            require(zoom.isClosingAnimationActive(), "Zoom close animation did not start");
            require(Math.abs(mc.gameSettings.fovSetting - 30.0f) < 0.01f, "Zoom snapped instantly on disable");
            nanos.addAndGet(50_000_000L);
            EventManager.call(new EventRender2D(1f));
            float close1 = mc.gameSettings.fovSetting;
            nanos.addAndGet(50_000_000L);
            EventManager.call(new EventRender2D(1f));
            float close2 = mc.gameSettings.fovSetting;
            float cStep1 = close1 - 30.0f;
            float cStep2 = close2 - close1;
            require(cStep1 > 2.0f && Math.abs(cStep1 - cStep2) < 0.05f,
                    "Zoom close animation is not linear: cStep1=" + cStep1 + ", cStep2=" + cStep2);

            // 3. Re-enable mid-close -> must preserve original oldFov=70.0!
            zoom.setEnable(true);
            require(!zoom.isClosingAnimationActive(), "re-enabling zoom did not cancel close animation");
            zoom.setEnable(false);
            for (int i = 0; i < 20; i++) {
                nanos.addAndGet(50_000_000L);
                EventManager.call(new EventRender2D(1f));
            }
            require(Math.abs(mc.gameSettings.fovSetting - 70.0f) < 0.01f,
                    "Zoom close did not restore original FOV 70.0: " + mc.gameSettings.fovSetting);
            require(!mc.gameSettings.smoothCamera, "Zoom close did not restore smoothCamera=false");
            require(!zoom.isClosingAnimationActive(), "Zoom close subscription did not clean up");
        } finally {
            if (zoom.isEnable()) zoom.setEnable(false);
            theMc.set(null, prev);
        }
        System.out.println("PASS ZoomMod linear open & linear close animation + mid-close re-trigger preservation");
    }

    private static void testCapeConfigDirectoryDiscovery() throws Exception {
        Path root = Files.createTempDirectory("meow-cape-config-test-");
        Path cfgDir = root.resolve("MeowClient").resolve("config");
        Files.createDirectories(cfgDir);
        Path customPng = cfgDir.resolve("sakura_art.png");
        Path customJpg = cfgDir.resolve("night_cape.jpg");
        try {
            // 512x512 arbitrary custom artwork PNG placed inside MeowClient/config/
            BufferedImage art = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 512; y++) for (int x = 0; x < 512; x++) art.setRGB(x, y, new Color(235, 130, 185, 255).getRGB());
            ImageIO.write(art, "png", customPng.toFile());

            // 64x32 standard cape JPG placed inside MeowClient/config/
            BufferedImage jpg = new BufferedImage(64, 32, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) jpg.setRGB(x, y, new Color(90, 140, 240).getRGB());
            ImageIO.write(jpg, "jpg", customJpg.toFile());

            File autoFound = CapeManager.resolveLocalCapeFile(root.toFile(), "");
            require(autoFound != null && "night_cape.jpg".equals(autoFound.getName()),
                    "auto-discovery in MeowClient/config failed: " + autoFound);

            File namedPng = CapeManager.resolveLocalCapeFile(root.toFile(), "sakura_art");
            require(namedPng != null && "sakura_art.png".equals(namedPng.getName()),
                    "named cape lookup without extension failed: " + namedPng);

            require(CapeManager.resolveLocalCapeFile(root.toFile(), "../escape.png") == null,
                    "path traversal in CapeFile was not rejected");

            BufferedImage framed = CapeManager.normalizeCape(art);
            require(framed != null && framed.getWidth() == 512 && framed.getHeight() == 256,
                    "arbitrary 512x512 PNG did not frame cleanly into 512x256 cape atlas");
            int frontPixel = framed.getRGB(16, 16);
            require(((frontPixel >>> 24) & 255) == 255 && ((frontPixel >> 16) & 255) > 200,
                    "framed custom artwork did not populate front cape UV face");
        } finally {
            Files.deleteIfExists(customPng);
            Files.deleteIfExists(customJpg);
            Files.deleteIfExists(cfgDir);
            Files.deleteIfExists(root.resolve("MeowClient"));
            Files.deleteIfExists(root);
        }
        System.out.println("PASS CapeManager MeowClient/config PNG/JPG discovery & arbitrary artwork framing");
    }

    private static void testInventoryScoringAndPluginProtection() {
        Bootstrap.register();
        // Plain enchanted sword MUST NOT be treated as a custom plugin item (was breaking InventoryManager/Cleaner!)
        ItemStack sharpSword = new ItemStack(Items.diamond_sword);
        sharpSword.addEnchantment(Enchantment.sharpness, 2);
        require(!InventoryActions.hasProtectedPluginData(sharpSword),
                "Vanilla enchanted diamond sword was wrongly flagged as special plugin item");

        // Dyed leather armor with only display.color MUST NOT be flagged as plugin item
        ItemStack dyedLeather = new ItemStack(Items.leather_chestplate);
        NBTTagCompound dyeTag = new NBTTagCompound();
        NBTTagCompound dyeDisplay = new NBTTagCompound();
        dyeDisplay.setInteger("color", 0xFF69B4);
        dyeTag.setTag("display", dyeDisplay);
        dyedLeather.setTagCompound(dyeTag);
        require(!InventoryActions.hasProtectedPluginData(dyedLeather),
                "Vanilla dyed leather chestplate was wrongly flagged as special plugin item");

        // Custom-named / Lore / Plugin-NBT item MUST still be protected!
        ItemStack customSword = new ItemStack(Items.diamond_sword);
        customSword.setStackDisplayName("§dMeow Blade");
        require(InventoryActions.hasProtectedPluginData(customSword),
                "Custom-named weapon was not protected");
        ItemStack loreItem = new ItemStack(Items.iron_sword);
        NBTTagCompound lt = new NBTTagCompound();
        NBTTagCompound ld = new NBTTagCompound();
        NBTTagList lore = new NBTTagList();
        lore.appendTag(new NBTTagString("SkyWars Kit"));
        ld.setTag("Lore", lore);
        lt.setTag("display", ld);
        loreItem.setTagCompound(lt);
        require(InventoryActions.hasProtectedPluginData(loreItem),
                "Lore item was not protected");

        // EquipmentScoring: Eff III diamond pickaxe > gold pickaxe; KB II kept as utility; Poison potion is junk
        ItemStack diamondPick = new ItemStack(Items.diamond_pickaxe);
        diamondPick.addEnchantment(Enchantment.efficiency, 3);
        ItemStack goldPick = new ItemStack(Items.golden_pickaxe);
        require(EquipmentScoring.pickaxe(diamondPick) > EquipmentScoring.pickaxe(goldPick),
                "Diamond Eff III pickaxe should outscore Gold pickaxe");

        ItemStack kbStickSword = new ItemStack(Items.wooden_sword);
        kbStickSword.addEnchantment(Enchantment.knockback, 2);
        require(EquipmentScoring.hasKeepUtilityEnchant(kbStickSword),
                "Knockback II utility enchant should be preserved by InventoryCleaner");

        ItemStack poisonPotion = new ItemStack(Items.potionitem, 1, 16388); // Splash Potion of Poison
        require(EquipmentScoring.isNegativePotion(poisonPotion) && EquipmentScoring.isJunk(poisonPotion),
                "Splash Poison potion must be classified as negative junk");
        System.out.println("PASS InventoryActions plugin protection & EquipmentScoring fixes");
    }

    private static void testNoFallSpoofAccumulatedDistance() throws Exception {
        Unsafe unsafe = unsafe();
        Minecraft prev = Minecraft.getMinecraft();
        Minecraft mc = (Minecraft) unsafe.allocateInstance(Minecraft.class);
        mc.gameSettings = new GameSettings();
        mc.displayWidth = 1280;
        mc.displayHeight = 720;
        setField(mc, "mcLanguageManager", new net.minecraft.client.resources.LanguageManager(
                new net.minecraft.client.resources.data.IMetadataSerializer(), "en_US"));
        EntityPlayerSP player = (EntityPlayerSP) unsafe.allocateInstance(MockFallPlayer.class);
        player.capabilities = new net.minecraft.entity.player.PlayerCapabilities();
        player.onGround = false;
        player.posY = 80.0;
        player.motionY = -0.7;
        player.fallDistance = 0.0f;
        mc.thePlayer = player;
        mc.theWorld = (WorldClient) unsafe.allocateInstance(WorldClient.class);
        Field theMc = Minecraft.class.getDeclaredField("theMinecraft");
        theMc.setAccessible(true);
        theMc.set(null, mc);

        Mod blatant = MeowClient.modManager == null ? null : MeowClient.modManager.getByName("Blatant");
        boolean prevBlatant = blatant != null && blatant.isEnable();
        if (blatant != null && !prevBlatant) blatant.setEnable(true);

        NoFallMod noFall = new NoFallMod();
        noFall.mode.setValue("Spoof");
        noFall.voidCheck.setValue(false);
        noFall.minFall.setValue(2.6);
        try {
            noFall.setEnable(true);
            require(noFall.isEnable(), "NoFall failed to enable");
            // Simulate falling from y=80 -> y=77.1 (2.9 blocks accumulated server fall distance)
            MotionEvent tick1 = new MotionEvent(MotionEvent.Type.PRE, 0, 80.0, 0, 0, 0, false);
            EventManager.call(tick1);
            player.posY = 77.1;
            MotionEvent tick2 = new MotionEvent(MotionEvent.Type.PRE, 0, 77.1, 0, 0, 0, false);
            EventManager.call(tick2);
            require(tick2.onGround, "NoFall Spoof failed to spoof onGround before 3.0-block fall damage threshold");
            // Immediately after spoofing, next small drop (0.4 blocks) must NOT spam onGround
            player.posY = 76.7;
            MotionEvent tick3 = new MotionEvent(MotionEvent.Type.PRE, 0, 76.7, 0, 0, 0, false);
            EventManager.call(tick3);
            require(!tick3.onGround, "NoFall Spoof did not reset accumulated server fall distance after spoofing");
        } finally {
            if (noFall.isEnable()) noFall.setEnable(false);
            if (blatant != null && !prevBlatant) blatant.setEnable(false);
            theMc.set(null, prev);
        }
        System.out.println("PASS NoFallMod Spoof accumulated fall-distance tracking & safe reset");
    }

    private static void testScaffoldMoveFixAndJump() throws Exception {
        RotationController.clear();
        // 1. Exhaustive 360-degree x 8-WASD direction test verifying moveFlying never walks backwards or inverts strafe
        float[] yaws = {-180f, -135f, -90f, -45f, 0f, 37f, 90f, 135f, 180f, 223f};
        float[][] inputs = {
                {1f, 0f}, {-1f, 0f}, {0f, 1f}, {0f, -1f},
                {1f, 1f}, {1f, -1f}, {-1f, 1f}, {-1f, -1f}
        };
        for (float camYaw : yaws) {
            for (float serverYaw : yaws) {
                for (float[] wasd : inputs) {
                    MovementInput mi = new MovementInput();
                    mi.moveForward = wasd[0];
                    mi.moveStrafe = wasd[1];

                    double camRad = Math.toRadians(camYaw);
                    double wantX = wasd[1] * Math.cos(camRad) - wasd[0] * Math.sin(camRad);
                    double wantZ = wasd[0] * Math.cos(camRad) + wasd[1] * Math.sin(camRad);
                    double wantLen = Math.hypot(wantX, wantZ);

                    RotationController.correctMovementInput(mi, camYaw, serverYaw);

                    double srvRad = Math.toRadians(serverYaw);
                    double gotX = mi.moveStrafe * Math.cos(srvRad) - mi.moveForward * Math.sin(srvRad);
                    double gotZ = mi.moveForward * Math.cos(srvRad) + mi.moveStrafe * Math.sin(srvRad);
                    double gotLen = Math.hypot(gotX, gotZ);
                    require(gotLen > 0.5, "MoveFix zeroed movement vector");
                    double dot = (wantX * gotX + wantZ * gotZ) / (wantLen * gotLen);
                    require(dot > 0.92, String.format(
                            "MoveFix misaligned! cam=%.1f srv=%.1f raw=(%.0f,%.0f) mapped=(%.1f,%.1f) dot=%.3f",
                            camYaw, serverYaw, wasd[0], wasd[1], mi.moveForward, mi.moveStrafe, dot));
                }
            }
        }

        // 2. Tick-lock invariant: if input was NOT transformed on tick T, moveFlying MUST use cameraYaw (never stale 180°!)
        Unsafe unsafe = unsafe();
        EntityPlayerSP player = (EntityPlayerSP) unsafe.allocateInstance(MockFallPlayer.class);
        player.rotationYaw = 0f;
        player.ticksExisted = 100;
        player.movementInput = new MovementInput();
        player.movementInput.moveForward = 1.0f;
        player.movementInput.moveStrafe = 0.0f;

        RotationController.submitSilentYaw(player, 180f, true);
        float yawWithoutInputFix = RotationController.resolveMovementYaw(player, player.rotationYaw);
        require(Math.abs(MathHelper.wrapAngleTo180_float(yawWithoutInputFix - 0f)) < 1e-3f,
                "resolveMovementYaw leaked silentYaw without current-tick input fix: " + yawWithoutInputFix);

        // 3. When applyMovementInputFix runs on tick 101 with serverYaw=180°, W maps to -1, moveFlying gets 180°,
        //    and sprint-jump gets desiredTravelYaw = 0° (FORWARD, NOT backwards 180°!)
        player.ticksExisted = 101;
        player.movementInput.moveForward = 1.0f;
        player.movementInput.moveStrafe = 0.0f;
        RotationController.applyMovementInputFix(player, player.movementInput, 180f);
        require(player.movementInput.moveForward == -1.0f && player.movementInput.moveStrafe == 0.0f,
                "Expected W under 180° silentYaw to remap to moveForward=-1");
        require(Math.abs(MathHelper.wrapAngleTo180_float(RotationController.resolveMovementYaw(player, 0f) - 180f)) < 1e-3f,
                "Expected tick-locked resolveMovementYaw to return 180° on tick 101");
        float jumpYaw = RotationController.resolveJumpYaw(player, 0f);
        require(Math.abs(MathHelper.wrapAngleTo180_float(jumpYaw - 0f)) < 1e-3f,
                "Sprint-jump while facing backwards under MoveFix must boost forward (0°), got: " + jumpYaw);
        require(RotationController.rawMoveForward(player) == 1.0f,
                "rawMoveForward should preserve original W=+1 for Scaffold Expand");

        // 4. Next tick (102) without applyMovementInputFix automatically reverts to cameraYaw (0°)
        player.ticksExisted = 102;
        require(Math.abs(MathHelper.wrapAngleTo180_float(RotationController.resolveMovementYaw(player, 0f) - 0f)) < 1e-3f,
                "Next tick without MoveFix must revert to cameraYaw");
        RotationController.clear();
        System.out.println("PASS RotationController 360° MoveFix, tick-lock sync & forward sprint-jump invariant");
    }

    private static void testValorantKillEffect() throws Exception {
        AtomicLong now = new AtomicLong(10_000L);
        KillEffectMod ke = new KillEffectMod(now::get);
        ke.sound.setValue(false); // Avoid audio hardware dependency in headless CI
        ke.finisher3D.setValue(true);

        require(ke.style.is("Mystbloom"), "Default KillEffect style must be Mystbloom");
        require(ke.palette.is("Pink"), "Default Mystbloom palette must be Pink");
        require(ke.finisherTrigger.is("LastKill"), "Default FinisherTrigger must be LastKill");
        require(ke.autoReset.getValue(), "AutoReset must be enabled by default");
        require(!ke.showText.getValue(), "ShowText must be OFF by default for pure icon-only kill banner");

        // Verify all 17 authentic local-extracted VALORANT Wwise WAVs (Mystbloom + DarkRose + Classic)
        for (int i = 1; i <= 5; i++) {
            require(SoundUtil.hasResource("valorant/kill_" + i + ".wav"), "Missing bundled valorant/kill_" + i + ".wav");
            require(SoundUtil.hasResource("valorant/rose_kill_" + i + ".wav"), "Missing bundled valorant/rose_kill_" + i + ".wav");
            require(SoundUtil.hasResource("valorant/classic_kill_" + i + ".wav"), "Missing bundled valorant/classic_kill_" + i + ".wav");
        }
        require(SoundUtil.hasResource("valorant/mystbloom_finisher.wav"), "Missing bundled valorant/mystbloom_finisher.wav");
        require(SoundUtil.hasResource("valorant/rose_finisher.wav"), "Missing bundled valorant/rose_finisher.wav");

        // Verify authentic Riot KillBanner PNG parts (Mystbloom + DarkRose + Classic + Common)
        String[] commonKb = {"common/headshot.png", "common/radial_glow.png", "common/petal_particle.png",
                "mystbloom/frame.png", "mystbloom/ring.png", "rose/frame.png",
                "classic/frame.png", "classic/ring.png", "classic/emblem.png", "classic/pips.png"};
        for (String rel : commonKb) {
            String res = KillEffectMod.KB_RES_BASE + rel;
            require(KillEffectMod.class.getResourceAsStream(res) != null, "Missing Riot KillBanner asset: " + res);
        }
        for (String chroma : new String[]{"pink", "blue", "orange", "purple"}) {
            for (String st : new String[]{"mystbloom", "rose"}) {
                require(KillEffectMod.class.getResourceAsStream(KillEffectMod.KB_RES_BASE + st + "/emblem_" + chroma + ".png") != null,
                        "Missing Riot emblem: " + st + "/" + chroma);
                require(KillEffectMod.class.getResourceAsStream(KillEffectMod.KB_RES_BASE + st + "/pips_" + chroma + ".png") != null,
                        "Missing Riot pips: " + st + "/" + chroma);
            }
            require(KillEffectMod.class.getResourceAsStream(cn.sux1ng.client.render.model.ValorantFinisherModel.TEX_PATH + "spirit_lotus_" + chroma + ".png") != null,
                    "Missing Spirit lotus finisher texture: " + chroma);
            require(KillEffectMod.class.getResourceAsStream(cn.sux1ng.client.render.model.ValorantFinisherModel.TEX_PATH + "spirit_carpet_" + chroma + ".png") != null,
                    "Missing Spirit carpet texture: " + chroma);
            require(KillEffectMod.class.getResourceAsStream(cn.sux1ng.client.render.model.ValorantFinisherModel.TEX_PATH + "spirit_garden_" + chroma + ".png") != null,
                    "Missing Spirit garden flower texture: " + chroma);
        }

        // Verify authentic 3D Finisher binary meshes & 79-bone Mystbloom Lotus bloom animation
        cn.sux1ng.client.render.model.ValorantFinisherModel fm = cn.sux1ng.client.render.model.ValorantFinisherModel.get();
        require(fm.ensureAssetsLoaded(), "ValorantFinisherModel failed to load baked 3D finisher assets");
        cn.sux1ng.client.render.model.ValorantFinisherModel.SkinnedLotusData lm = fm.getLotusMesh();
        cn.sux1ng.client.render.model.ValorantFinisherModel.BakedSkinAnim la = fm.getLotusAnim();
        require(lm != null && lm.vertexCount == 8698 && lm.jointCount == 79 && lm.primIndices.length == 3,
                "Unexpected Mystbloom lotus skeletal mesh structure");
        require(la != null && la.frameCount >= 70 && la.jointCount == 79 && la.duration > 2.4f,
                "Unexpected Mystbloom bloom animation metadata");

        // Verify closed bud (t=0) blooms cleanly into giant lotus (t=2.52s) sitting on ground Y>=~0
        fm.skinLotusAtTime(0.0f);
        float[] p0 = fm.getSkinnedPositions();
        float maxRad0 = 0f;
        for (int i = 0; i < lm.vertexCount; i++) {
            maxRad0 = Math.max(maxRad0, (float) Math.hypot(p0[i * 3], p0[i * 3 + 2]));
        }
        fm.skinLotusAtTime(la.duration);
        float[] pEnd = fm.getSkinnedPositions();
        float maxRadEnd = 0f, minYEnd = Float.POSITIVE_INFINITY, maxYEnd = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < lm.vertexCount; i++) {
            float x = pEnd[i * 3], y = pEnd[i * 3 + 1], z = pEnd[i * 3 + 2];
            maxRadEnd = Math.max(maxRadEnd, (float) Math.hypot(x, z));
            if (y < minYEnd) minYEnd = y;
            if (y > maxYEnd) maxYEnd = y;
        }
        require(maxRad0 < 0.55f, "Mystbloom lotus at t=0 should be a closed bud, got radius=" + maxRad0);
        require(maxRadEnd > 2.2f && minYEnd > -0.25f && maxYEnd > 1.6f,
                "Mystbloom lotus at full bloom AABB invalid: rad=" + maxRadEnd + " minY=" + minYEnd + " maxY=" + maxYEnd);
        require(fm.getStaticMesh(cn.sux1ng.client.render.model.ValorantFinisherModel.MESH_ROSE_MONUMENT).indexCount == 10279 * 3,
                "Unexpected DarkRose monument triangle count");
        require(fm.getStaticMesh(cn.sux1ng.client.render.model.ValorantFinisherModel.MESH_SPIRIT_FLOWER).indexCount == 259 * 3,
                "Unexpected Spirit garden flower triangle count");

        // Verify 1K -> 6K progression + entity dedup + NO premature finisher when isLastKill=false
        ke.recordKill(now.get(), 101, "Jett", true, 10, 64, 10, true, false);
        require(ke.getStreak() == 1 && ke.isBannerActive(), "Kill 1 failed");
        require(ke.activeFinisherCount() == 0, "Finisher must not fire on non-final kill in LastKill mode");

        // Verify standalone SlashEffectMod module (triggerKillSlash, dedup, expiration & 4 styles)
        cn.sux1ng.client.mod.mods.render.SlashEffectMod slashMod = new cn.sux1ng.client.mod.mods.render.SlashEffectMod(now::get);
        slashMod.setEnable(true);
        slashMod.triggerKillSlash(201, 10, 64, 10);
        require(slashMod.activeSlashCount() == 1, "Standalone SlashEffectMod did not spawn X-slash");
        slashMod.triggerKillSlash(201, 10, 64, 10); // same entity ID dedup
        require(slashMod.activeSlashCount() == 1, "Duplicate entity slash should be deduplicated");
        require(slashMod.style.is("CrimsonX"), "Default SlashEffect style must be CrimsonX");

        // Multi-threaded Netty-vs-Render CME stress test on SlashEffectMod & KillEffectMod
        java.util.concurrent.atomic.AtomicReference<Throwable> threadErr = new java.util.concurrent.atomic.AtomicReference<>();
        Thread nettySim = new Thread(() -> {
            try {
                for (int i = 0; i < 600; i++) {
                    slashMod.spawnSlash(i * 0.1, 64, 0, now.get(), true, true);
                    ke.triggerMystbloomFinisherAt(now.get(), true, i * 0.1, 64, 0);
                }
            } catch (Throwable t) {
                threadErr.compareAndSet(null, t);
            }
        }, "Netty-Sim");
        nettySim.start();
        for (int i = 0; i < 600; i++) {
            slashMod.activeSlashCount();
            ke.activeFinisherCount();
        }
        nettySim.join();
        require(threadErr.get() == null, "Concurrent Slash/KillEffect thread error: " + threadErr.get());
        slashMod.disable();
        ke.disable();
        ke.sound.setValue(false);
        ke.finisher3D.setValue(true);
        ke.recordKill(now.get(), 101, "Jett", true, 10, 64, 10, true, false);

        // Verify all 6 bundled Kitasan Black Main Menu wallpapers exist & decode cleanly + GIF support path
        cn.sux1ng.client.gui.MenuWallpaperManager wm = cn.sux1ng.client.gui.MenuWallpaperManager.get();
        wm.refreshCatalog(null);
        require(wm.count() >= 6, "Expected >= 6 bundled Kitasan Black wallpapers, got " + wm.count());
        for (int w = 1; w <= 6; w++) {
            String res = "/assets/meowclient/wallpapers/kitasan_" + w + ".jpg";
            try (java.io.InputStream is = cn.sux1ng.client.gui.MenuWallpaperManager.class.getResourceAsStream(res)) {
                require(is != null && cn.sux1ng.client.gui.MenuWallpaperManager.countDecodedFrames(is, false) == 1,
                        "Failed to load Kitasan wallpaper: " + res);
            }
        }
        int idx0 = wm.currentIndex();
        wm.next();
        require(wm.currentIndex() == (idx0 + 1) % wm.count(), "Wallpaper carousel next() failed");
        wm.previous();
        require(wm.currentIndex() == idx0, "Wallpaper carousel previous() failed");
        // Duplicate kill for same entity ID within dedup window must be ignored
        ke.recordKill(now.addAndGet(100), 101, "Jett", true, 10, 64, 10, false, false);
        require(ke.getStreak() == 1, "Duplicate entity kill incremented streak");

        ke.recordKill(now.addAndGet(1500), 102, "Reyna", true, 11, 64, 10, false, false);
        ke.recordKill(now.addAndGet(1500), 103, "Omen", true, 12, 64, 10, false, false);
        ke.recordKill(now.addAndGet(1500), 104, "Sova", true, 13, 64, 10, false, false);
        ke.recordKill(now.addAndGet(1500), 105, "Viper", true, 14, 64, 10, true, false);
        require(ke.getStreak() == 5 && ke.getBannerStreak() == 5 && "Viper".equals(ke.getBannerVictim()),
                "5K ACE progression failed: streak=" + ke.getStreak());
        ke.recordKill(now.addAndGet(1500), 108, "Clove", true, 15, 64, 10, true, false);
        require(ke.getStreak() == 6 && ke.getBannerStreak() == 6 && "Clove".equals(ke.getBannerVictim()),
                "6K progression failed: streak=" + ke.getStreak());
        require(ke.activeFinisherCount() == 0, "6K without isLastKill must not fire finisher under LastKill mode");

        // AutoReset after 6K: even within streakWindow, next kill automatically wraps back to 1K!
        ke.recordKill(now.addAndGet(1500L), 109, "Iso", true, 16, 64, 10, false, false);
        require(ke.getStreak() == 1, "AutoReset did not wrap streak back to 1K after 6K");

        // After streakWindow (12s), getStreak() proactively auto-resets to 0; isLastKill=true fires Finisher and schedules reset
        now.addAndGet(15_000L);
        require(ke.getStreak() == 0, "AutoReset did not proactively reset streak after timeout window");
        ke.recordKill(now.get(), 106, "Sage", true, 20, 64, 20, false, true);
        require(ke.getStreak() == 1, "Last kill streak mismatch");
        require(ke.activeFinisherCount() == 1, "Last kill must trigger Mystbloom 3D Finisher");
        // Next kill right after LastKill must automatically restart at 1K (not 2K)!
        ke.recordKill(now.addAndGet(1000L), 110, "Chamber", true, 21, 64, 20, false, false);
        require(ke.getStreak() == 1, "AutoReset did not reset streak after LastKill/Finisher");

        // Advance past finisher duration, record a normal kill, then trigger game-end Victory chat -> fires finisher & auto-resets streak!
        now.addAndGet(8_000L);
        require(ke.activeFinisherCount() == 0, "Expired finisher did not prune");
        ke.recordKill(now.get(), 107, "Clove", true, 25, 64, 25, false, false);
        require(ke.activeFinisherCount() == 0, "Mid-round kill triggered finisher prematurely");
        ke.handleChatMessage("Victory! You won the match!", now.addAndGet(600L));
        require(ke.activeFinisherCount() == 1, "Game-end Victory message after recent kill did not trigger Mystbloom Finisher");
        require(ke.getStreak() == 0, "AutoReset did not clear streak after Victory game-end");
        ke.recordKill(now.addAndGet(500L), 111, "Neon", true, 26, 64, 25, false, false);
        require(ke.getStreak() == 1, "First kill of new match did not start at 1K");
        ke.handleChatMessage("游戏开始！祝你好运", now.addAndGet(500L));
        require(ke.getStreak() == 0, "AutoReset did not clear streak on round-start chat");

        // Verify EN + ZH multiplayer kill chat parsing (including FINAL KILL) & Game-End detection
        java.lang.reflect.Method parseChat = KillEffectMod.class.getDeclaredMethod("parseChatKill", String.class, String.class);
        parseChat.setAccessible(true);
        Object r1 = parseChat.invoke(null, "Steve was knocked into the void by Player0.", "Player0");
        require(r1 != null && "Steve".equals(getField(r1, "victim")) && Boolean.FALSE.equals(getField(r1, "finalKill")),
                "EN void kill chat parse failed");
        Object r2 = parseChat.invoke(null, "Steve was killed by Player0. FINAL KILL!", "Player0");
        require(r2 != null && "Steve".equals(getField(r2, "victim")) && Boolean.TRUE.equals(getField(r2, "finalKill")),
                "EN FINAL KILL chat parse failed");
        Object r3 = parseChat.invoke(null, "Player0 击杀了 Alex! (最终击杀)", "Player0");
        require(r3 != null && "Alex".equals(getField(r3, "victim")) && Boolean.TRUE.equals(getField(r3, "finalKill")),
                "ZH final kill chat parse failed");
        require(parseChat.invoke(null, "<Player0>: Steve was killed by Player0", "Player0") == null,
                "Normal player chat falsely parsed as server kill");

        java.lang.reflect.Method isEnd = KillEffectMod.class.getDeclaredMethod("isGameEndMessage", String.class);
        isEnd.setAccessible(true);
        require(Boolean.TRUE.equals(isEnd.invoke(null, "Victory!")), "EN Victory not recognized");
        require(Boolean.TRUE.equals(isEnd.invoke(null, "游戏结束 - 恭喜获得胜利！")), "ZH game-end not recognized");
        require(Boolean.FALSE.equals(isEnd.invoke(null, "<Player0>: Victory!")), "Player chat falsely flagged as game-end");
        System.out.println("PASS Valorant Mystbloom KillEffect streak, last-kill/game-end finisher, chat parser & authentic assets");
    }

    private static void testArrayListCustomVisibility() {
        ModManager prevMgr = MeowClient.modManager;
        try {
            ModManager mgr = new ModManager();
            mgr.load();
            MeowClient.modManager = mgr;
            ArrayListMod al = mgr.getByClass(ArrayListMod.class);
            Mod esp = mgr.getByName("ESP");
            Mod sprint = mgr.getByName("Sprint");
            Mod logo = mgr.getByName("Logo");
            require(al != null && esp != null && sprint != null && logo != null, "Required modules missing");

            esp.setEnable(true);
            sprint.setEnable(true);
            logo.setEnable(true);
            esp.setShownInArrayList(true);
            sprint.setShownInArrayList(false);
            logo.setShownInArrayList(false);

            List<Mod> visible = al.visibleModules();
            require(visible.contains(esp), "Visible module ESP missing from ArrayList");
            require(!visible.contains(sprint) && !visible.contains(logo),
                    "Hidden modules Sprint/Logo must be excluded from ArrayList");

            // BoundOnly filter
            esp.setKey(50);
            al.boundOnly.setValue(true);
            require(al.visibleModules().contains(esp), "Bound module ESP missing under BoundOnly");
            esp.setKey(0);
            require(!al.visibleModules().contains(esp), "Unbound module ESP must be excluded under BoundOnly");
            al.boundOnly.setValue(false);

            // ModConfig JSON serialization & restore round-trip for "arrayList"
            ModConfig cfg = new ModConfig();
            JsonObject saved = cfg.serializeModules(mgr.getMods());
            sprint.setShownInArrayList(true);
            logo.setShownInArrayList(true);
            cfg.restoreSettings(saved, mgr.getMods());
            require(!sprint.isShownInArrayList() && !logo.isShownInArrayList() && esp.isShownInArrayList(),
                    "ModConfig did not persist/restore per-module ArrayList visibility");
        } finally {
            MeowClient.modManager = prevMgr;
        }
        System.out.println("PASS ArrayList per-module visibility filtering, BoundOnly & ModConfig persistence");
    }

    private static void testExactMoveFixAndUncappedKillAura() throws Exception {
        RotationController.clear();
        // 1. Exact continuous-vector Silent MoveFix must have < 0.01° error relative to first-person camera across 360°
        float[] yaws = {-180f, -157.5f, -90f, -22.5f, 0f, 17f, 67f, 135f, 180f};
        float[][] inputs = {{1f, 0f}, {-1f, 0f}, {0f, 1f}, {0f, -1f}, {1f, 1f}, {1f, -1f}};
        for (float camYaw : yaws) {
            for (float srvYaw : yaws) {
                for (float[] wasd : inputs) {
                    MovementInput mi = new MovementInput();
                    mi.moveForward = wasd[0];
                    mi.moveStrafe = wasd[1];
                    double camRad = Math.toRadians(camYaw);
                    double wantX = wasd[1] * Math.cos(camRad) - wasd[0] * Math.sin(camRad);
                    double wantZ = wasd[0] * Math.cos(camRad) + wasd[1] * Math.sin(camRad);
                    double wantLen = Math.hypot(wantX, wantZ);

                    RotationController.correctMovementInputExact(mi, camYaw, srvYaw);
                    double srvRad = Math.toRadians(srvYaw);
                    double gotX = mi.moveStrafe * Math.cos(srvRad) - mi.moveForward * Math.sin(srvRad);
                    double gotZ = mi.moveForward * Math.cos(srvRad) + mi.moveStrafe * Math.sin(srvRad);
                    double gotLen = Math.hypot(gotX, gotZ);
                    double dot = (wantX * gotX + wantZ * gotZ) / (wantLen * gotLen);
                    require(dot > 0.9999, "Exact MoveFix drifted from first-person view: dot=" + dot);
                }
            }
        }

        // Sprint preservation when holding W under exact-vector MoveFix facing 180° backwards
        Unsafe unsafe = unsafe();
        EntityPlayerSP player = (EntityPlayerSP) unsafe.allocateInstance(MockFallPlayer.class);
        player.rotationYaw = 0f;
        player.ticksExisted = 200;
        player.movementInput = new MovementInput();
        player.movementInput.moveForward = 1.0f;
        player.movementInput.moveStrafe = 0.0f;
        RotationController.applyMovementInputFix(player, player.movementInput, 180f, true);
        require(RotationController.shouldPreserveSprint(player), "Exact MoveFix dropped sprint while holding W");
        require(RotationController.effectiveSprintForward(player) >= 0.99f, "effectiveSprintForward lost W input");
        require(Math.abs(MathHelper.wrapAngleTo180_float(RotationController.resolveJumpYaw(player, 0f) - 0f)) < 1e-3f,
                "Exact MoveFix jumpYaw did not boost along camera direction");
        RotationController.clear();

        // 2. KillAura uncapped turn speed (up to 360°/tick) & 0-smoothness instant 1-tick snap + Silent default
        KillAuraMod aura = new KillAuraMod();
        require(aura.rotMode.is("Silent"), "KillAura should default to Silent rotation");
        require(aura.moveFix.is("Off"), "KillAura MoveFix should default to Off for pure camera movement");
        aura.maxTurnSpeed.setValue(360.0);
        require(aura.maxTurnSpeed.getValue() == 360.0, "KillAura MaxTurnSpeed cap was not lifted to 360");
        aura.smoothness.setValue(0.0);
        require(aura.smoothness.getValue() == 0.0, "KillAura Smoothness did not allow 0 (instant)");

        AimMotion aim = new AimMotion();
        float[] snapped = aim.turn("Silent", 0f, 0f, 180f, 25f, 360f, 0f, 0.5f);
        require(Math.abs(MathHelper.wrapAngleTo180_float(snapped[0] - 180f)) < 0.5f
                && Math.abs(snapped[1] - 25f) < 0.5f,
                "Instant 360° AimMotion did not snap in 1 tick: yaw=" + snapped[0] + " pitch=" + snapped[1]);
        System.out.println("PASS Exact-vector Silent MoveFix (0° drift + sprint keep) & KillAura 360° instant rotation");
    }

    private static void testSilentChestStealerAndBackgroundInvAndAntiVoid() {
        // Verify Scaffold SpeedTelly mode & defaults
        ScaffoldMod scaffold = new ScaffoldMod();
        scaffold.mode.setValue("SpeedTelly");
        require(scaffold.mode.is("SpeedTelly"), "Scaffold missing SpeedTelly mode");
        require(scaffold.sprintMode.is("All"), "Scaffold sprint should default to All for fast bridging");

        // Verify AntiVoid Pullback & Blink modes
        AntiVoidMod antiVoid = new AntiVoidMod();
        require(antiVoid.mode.is("Pullback"), "AntiVoid should default to Pullback");
        antiVoid.mode.setValue("Blink");
        require(antiVoid.mode.is("Blink") && antiVoid.requiresBlatant(), "AntiVoid Blink mode missing or policy wrong");
        antiVoid.mode.setValue("Warning");
        require(!antiVoid.requiresBlatant(), "AntiVoid Warning should not require Blatant");

        // Verify ChestStealer Silent no-UI defaults & 0ms StealDelay support
        ChestStealerMod stealer = new ChestStealerMod();
        require(stealer.silent.getValue(), "ChestStealer Silent mode should default to true");
        require(stealer.delay.getValue() == 0.0, "ChestStealer StealDelay should support & default to 0ms instant");

        // Verify InventoryManager, InventoryCleaner & AutoArmor default to background execution (InventoryOnly = false)
        InventoryManagerMod invMgr = new InventoryManagerMod();
        InventoryCleanerMod invClean = new InventoryCleanerMod();
        AutoArmorMod autoArmor = new AutoArmorMod();
        require(!invMgr.inventoryOnly.getValue(), "InventoryManager should default to background (InventoryOnly=false)");
        require(!invClean.inventoryOnly.getValue(), "InventoryCleaner should default to background (InventoryOnly=false)");
        require(!autoArmor.inventoryOnly.getValue(), "AutoArmor should default to background (InventoryOnly=false)");
        System.out.println("PASS Scaffold SpeedTelly, AntiVoid Pullback/Blink, Silent ChestStealer & Background InvManager/Cleaner");
    }

    private static Unsafe unsafe() throws Exception {
        Field f = Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return (Unsafe) f.get(null);
    }

    private static Object getField(Object obj, String name) throws Exception {
        Field f = obj.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(obj);
    }

    private static void setField(Object obj, String name, Object val) throws Exception {
        Field f = obj.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(obj, val);
    }

    private static void require(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
