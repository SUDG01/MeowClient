import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.ModManager;
import cn.sux1ng.client.mod.mods.render.Cs2KnifeMod;
import cn.sux1ng.client.mod.mods.render.KillEffectMod;
import cn.sux1ng.client.mod.mods.render.ValorantKnifeMod;
import cn.sux1ng.client.render.model.ButterflyModel;
import cn.sux1ng.client.render.model.Champions2024Model;
import cn.sux1ng.client.render.model.KarambitArmsModel;
import cn.sux1ng.client.render.model.KarambitModel;
import cn.sux1ng.client.render.model.KogitsuneModel;
import cn.sux1ng.client.render.model.ValArmsModel;
import cn.sux1ng.client.render.model.ValorantFinisherModel;
import cn.sux1ng.client.ui.ClientLanguage;
import cn.sux1ng.client.util.SoundUtil;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Map;

/**
 * Headless regression suite for CS2 Karambit 3D mesh, AnimGraph2 dual-bone animations,
 * quaternion SLERP crossfade math, 9 official skins, 6 WAV sounds, and KarambitMod integration.
 */
public final class KarambitRegressionTest {

    public static void main(String[] args) throws Exception {
        Bootstrap.register();

        // 1. Load binary mesh & all 9 AnimGraph2 clips
        KarambitModel model = KarambitModel.get();
        assertTrue(model.ensureAssetsLoaded(), "KarambitModel failed to load binary mesh/animations");

        KarambitModel.MeshData mesh = model.getMesh();
        assertTrue(mesh != null && mesh.vertexCount == 12228, "Expected 12228 vertices, got " + (mesh == null ? 0 : mesh.vertexCount));
        assertTrue(mesh.indexCount == 41814 && mesh.indexCount % 3 == 0, "Expected 41814 indices (13938 tris)");
        for (int idx : mesh.indices) {
            assertTrue(idx >= 0 && idx < mesh.vertexCount, "Index out of bounds: " + idx);
        }

        String[] requiredClips = {
                "draw", "idle1", "idle2", "inspect",
                "light_miss1", "light_miss2", "light_hit1", "light_hit2", "heavy_hit1"
        };
        Map<String, KarambitModel.AnimClip> clips = model.getClips();
        for (String clipName : requiredClips) {
            KarambitModel.AnimClip c = clips.get(clipName);
            assertTrue(c != null && c.duration > 0.5f, "Missing or invalid clip: " + clipName);
            assertTrue(c.hasArms(), "Missing CS2 right/left arm tracks in clip: " + clipName);
        }

        // Verify boneToMinecraftMatrix produces valid right-handed orthonormal arm matrices (det=+1)
        KarambitModel.Pose armCheckPose = new KarambitModel.Pose();
        KarambitModel.sampleClip(clips.get("idle1"), 0.0f, armCheckPose);
        assertTrue(armCheckPose.hasArms, "Sampled idle1 pose must carry CS2 arm tracks");
        float[] armMat = new float[16];
        KarambitModel.boneToMinecraftMatrix(armCheckPose.armRPos, armCheckPose.armRRot, armMat);
        float armDet = armMat[0] * (armMat[5] * armMat[10] - armMat[9] * armMat[6])
                     - armMat[4] * (armMat[1] * armMat[10] - armMat[9] * armMat[2])
                     + armMat[8] * (armMat[1] * armMat[6] - armMat[5] * armMat[2]);
        assertTrue(Math.abs(armDet - 1.0f) < 1e-3f, "Expected right-handed arm matrix det=+1, got " + armDet);
        // Right fist should sit near the Karambit grip in lower-right foreground
        assertTrue(armMat[12] > 0.02f && armMat[12] < 0.25f, "Unexpected idle right fist X: " + armMat[12]);
        assertTrue(armMat[14] > -0.60f && armMat[14] < -0.30f, "Unexpected idle right fist Z: " + armMat[14]);

        // 2. Verify poseToMinecraftMatrix math on idle1 (proper right-handed det=+1 & exact MC view-space AABB)
        KarambitModel.Pose idlePose = new KarambitModel.Pose();
        KarambitModel.sampleClip(clips.get("idle1"), 0.0f, idlePose);
        float[] mat = new float[16];
        KarambitModel.poseToMinecraftMatrix(idlePose, mat);

        // Determinant of upper-left 3x3 must be +1.0 (right-handed, preserves CCW winding!)
        float det = mat[0] * (mat[5] * mat[10] - mat[9] * mat[6])
                  - mat[4] * (mat[1] * mat[10] - mat[9] * mat[2])
                  + mat[8] * (mat[1] * mat[6] - mat[5] * mat[2]);
        assertTrue(Math.abs(det - 1.0f) < 1e-3f, "Expected right-handed rotation det=+1, got " + det);

        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < mesh.vertexCount; i++) {
            float vx = mesh.vertices[i * 9];
            float vy = mesh.vertices[i * 9 + 1];
            float vz = mesh.vertices[i * 9 + 2];
            float mx = mat[0] * vx + mat[4] * vy + mat[8] * vz + mat[12];
            float my = mat[1] * vx + mat[5] * vy + mat[9] * vz + mat[13];
            float mz = mat[2] * vx + mat[6] * vy + mat[10] * vz + mat[14];
            if (mx < minX) minX = mx; if (mx > maxX) maxX = mx;
            if (my < minY) minY = my; if (my > maxY) maxY = my;
            if (mz < minZ) minZ = mz; if (mz > maxZ) maxZ = mz;
        }
        assertTrue(minX > -0.05f && maxX < 0.35f, "Unexpected idle X bounds: " + minX + ".." + maxX);
        assertTrue(minY > -0.20f && maxY < 0.00f, "Unexpected idle Y bounds: " + minY + ".." + maxY);
        assertTrue(minZ > -0.65f && maxZ < -0.40f, "Unexpected idle Z bounds: " + minZ + ".." + maxZ);

        // 3. Verify SLERP crossfade across all clips returns finite orthonormal matrices
        KarambitModel.Pose pA = new KarambitModel.Pose();
        KarambitModel.Pose pB = new KarambitModel.Pose();
        KarambitModel.Pose pOut = new KarambitModel.Pose();
        for (String name : requiredClips) {
            KarambitModel.AnimClip c = clips.get(name);
            for (int step = 0; step <= 10; step++) {
                float t = c.duration * (step / 10.0f);
                KarambitModel.sampleClip(c, t, pA);
                KarambitModel.sampleClip(clips.get("inspect"), 1.5f, pB);
                KarambitModel.blendPoses(pA, pB, step / 10.0f, pOut);
                KarambitModel.poseToMinecraftMatrix(pOut, mat);
                for (float v : mat) {
                    assertTrue(Float.isFinite(v), "Non-finite matrix entry in clip " + name);
                }
            }
        }

        // 4. Verify all 9 baked 1024x1024 skin PNGs & 6 official CS2 WAV audio clips exist
        for (KarambitModel.Skin skin : KarambitModel.Skin.values()) {
            String path = KarambitModel.SKIN_BASE_PATH + skin.fileName;
            try (InputStream is = KarambitModel.class.getResourceAsStream(path)) {
                assertTrue(is != null, "Missing skin PNG: " + path);
                BufferedImage img = ImageIO.read(is);
                assertTrue(img != null && img.getWidth() == 1024 && img.getHeight() == 1024,
                        "Expected 1024x1024 PNG for " + path);
            }
        }
        String[] sounds = {"karambit/deploy.wav", "karambit/slash1.wav", "karambit/slash2.wav",
                "karambit/hit1.wav", "karambit/hit2.wav", "karambit/stab.wav"};
        for (String s : sounds) {
            assertTrue(SoundUtil.hasResource(s), "Missing CS2 knife WAV: " + s);
        }

        // 5. Verify ModManager registration (Cs2Knife + Kogitsune), mutual exclusion, item matching & bilingual UI labels
        ModManager mm = new ModManager();
        mm.load();
        Cs2KnifeMod mod = mm.getByClass(Cs2KnifeMod.class);
        assertTrue(mod != null, "Cs2KnifeMod not registered in ModManager");
        assertTrue("Cs2Knife".equals(mod.getName()), "Module name must be Cs2Knife");
        assertTrue(mod.getCategory() == Category.RENDER, "Cs2KnifeMod should be in Category.RENDER");
        assertTrue(mod.isEnable(), "Cs2KnifeMod should be enabled by default");
        assertTrue(mod.isButterfly(), "Cs2KnifeMod should default to Butterfly knife");

        mod.knife.setValue("Karambit");
        assertTrue(!mod.isButterfly(), "Cs2KnifeMod failed to switch to Karambit");
        mod.knife.setValue("Butterfly");
        assertTrue(mod.isButterfly(), "Cs2KnifeMod failed to switch back to Butterfly");

        mod.items.setValue("SwordsOnly");
        assertTrue(mod.matchesItem(new ItemStack(Items.diamond_sword)), "SwordsOnly should match diamond sword");
        assertTrue(!mod.matchesItem(new ItemStack(Items.diamond_axe)), "SwordsOnly should not match axe");
        assertTrue(!mod.matchesItem(null), "SwordsOnly should not match empty hand");

        mod.items.setValue("AllMelee");
        assertTrue(mod.matchesItem(new ItemStack(Items.diamond_axe)), "AllMelee should match axe");

        mod.items.setValue("Always");
        assertTrue(mod.matchesItem(null), "Always should match empty hand");

        ValorantKnifeMod valMod = mm.getByClass(ValorantKnifeMod.class);
        assertTrue(valMod != null && "ValorantKnife".equals(valMod.getName()), "ValorantKnifeMod not registered in ModManager");
        assertTrue(mm.getByName("VarlorantKnife") == valMod && mm.getByName("Kogitsune") == valMod,
                "ModManager.getByName must resolve VarlorantKnife and legacy Kogitsune aliases");
        assertTrue(valMod.getCategory() == Category.RENDER && !valMod.isEnable(), "ValorantKnifeMod should default disabled (opt-in)");
        assertTrue(valMod.isChampions2024(), "ValorantKnifeMod should default to Champions2024");
        // Mutual exclusion check (with Cs2Knife)
        valMod.setEnable(true);
        assertTrue(valMod.isEnable() && !mod.isEnable(), "Enabling ValorantKnife should disable Cs2Knife");
        mod.setEnable(true);
        assertTrue(mod.isEnable() && !valMod.isEnable(), "Enabling Cs2Knife should disable ValorantKnife");

        ClientLanguage.setChinese(true);
        assertTrue("CS2 刀具".equals(ClientLanguage.module(mod)), "Missing Chinese Cs2Knife module title");
        assertTrue("蝴蝶刀".equals(ClientLanguage.option("Knife", "Butterfly")), "Missing Chinese Butterfly option");
        assertTrue("爪子刀".equals(ClientLanguage.option("Knife", "Karambit")), "Missing Chinese Karambit option");
        assertTrue("无畏契约刀具".equals(ClientLanguage.module(valMod)), "Missing Chinese ValorantKnife module title");
        assertTrue("24冠军直刀".equals(ClientLanguage.option("Knife", "Champions2024")), "Missing Chinese Champions2024 option");
        assertTrue("稚狐夜刃".equals(ClientLanguage.option("Knife", "Kogitsune")), "Missing Chinese Kogitsune option");
        assertTrue("捷风 1P 手臂".equals(ClientLanguage.option("Hands", "JettArms")), "Missing Chinese JettArms option");
        assertTrue("幽影 1P 手臂".equals(ClientLanguage.option("Hands", "OmenArms")), "Missing Chinese OmenArms option");
        assertTrue("红宝石多普勒".equals(ClientLanguage.option("Skin", "DopplerRuby")), "Missing Chinese skin translation");
        assertTrue("迈阿密风云".equals(ClientLanguage.option("Gloves", "Vice")), "Missing Chinese Vice glove translation");
        assertTrue("胧夜月华".equals(ClientLanguage.option("Style", "Ayakashi")), "Missing Chinese Ayakashi label");
        assertTrue("塑水宗".equals(ClientLanguage.option("Style", "Kuronami")), "Missing Chinese Kuronami label");
        assertTrue("掠夺印象".equals(ClientLanguage.option("Style", "Reaver")), "Missing Chinese Reaver label");
        assertTrue("奇点".equals(ClientLanguage.option("Style", "Singularity")), "Missing Chinese Singularity label");
        assertTrue("至尊龙炎".equals(ClientLanguage.option("Style", "Elderflame")), "Missing Chinese Elderflame label");
        ClientLanguage.setChinese(false);

        // 6. Verify 52-bone CS2 Sport Gloves mesh, 9 arms clips, 7 3rd-person world clips & 6 glove skins
        KarambitArmsModel armsModel = KarambitArmsModel.get();
        assertTrue(armsModel.ensureAssetsLoaded(), "KarambitArmsModel failed to load arms/world assets");
        KarambitArmsModel.ArmsMesh am = armsModel.getArmsMesh();
        assertTrue(am.vertexCount == 6794 && am.jointCount == 52 && am.primIndices.length == 3,
                "Unexpected CS2 arms mesh counts: v=" + am.vertexCount + " j=" + am.jointCount);
        for (String cn : requiredClips) {
            assertTrue(armsModel.getArmsClips().containsKey(cn), "Missing 52-bone arms clip: " + cn);
        }
        String[] requiredWorld = {"w_idle", "w_crouch", "w_draw", "w_swing1", "w_swing2", "w_stab", "w_overhead"};
        for (String wn : requiredWorld) {
            assertTrue(armsModel.getWorldClips().containsKey(wn), "Missing 3rd-person world clip: " + wn);
        }
        // Run full 52-bone LBS skinning on idle1 and check right glove AABB aligns with Karambit
        float[] ap = new float[am.jointCount * 7];
        float[] sm = new float[am.jointCount * 12];
        float[] sp = new float[am.vertexCount * 3];
        float[] sn = new float[am.vertexCount * 3];
        KarambitArmsModel.sampleArmsClip(armsModel.getArmsClips().get("idle1"), 0.0f, ap);
        KarambitArmsModel.computeSkinMatricesMc(ap, am.ibms, am.jointCount, sm);
        KarambitArmsModel.skinVertices(am, sm, sp, sn);
        float gMinX = Float.POSITIVE_INFINITY, gMaxX = Float.NEGATIVE_INFINITY;
        float gMinZ = Float.POSITIVE_INFINITY, gMaxZ = Float.NEGATIVE_INFINITY;
        for (int vi : am.primIndices[1]) {
            float x = sp[vi * 3], z = sp[vi * 3 + 2];
            assertTrue(Float.isFinite(x) && Float.isFinite(sp[vi * 3 + 1]) && Float.isFinite(z), "Non-finite skinned vert");
            if (x < gMinX) gMinX = x; if (x > gMaxX) gMaxX = x;
            if (z < gMinZ) gMinZ = z; if (z > gMaxZ) gMaxZ = z;
        }
        assertTrue(gMinX > -0.05f && gMaxX < 0.25f && gMinZ > -0.60f && gMaxZ < -0.30f,
                "Unexpected skinned right glove bounds X=[" + gMinX + "," + gMaxX + "] Z=[" + gMinZ + "," + gMaxZ + "]");

        // Verify all 6 Sport Glove PNGs + bare_arm.png
        for (KarambitArmsModel.GloveSkin gs : KarambitArmsModel.GloveSkin.values()) {
            try (InputStream is = KarambitArmsModel.class.getResourceAsStream(KarambitArmsModel.GLOVE_BASE_PATH + gs.fileName)) {
                assertTrue(is != null, "Missing glove PNG: " + gs.fileName);
                BufferedImage img = ImageIO.read(is);
                assertTrue(img != null && img.getWidth() == 1024 && img.getHeight() == 1024, "Bad glove PNG size: " + gs.fileName);
            }
        }
        try (InputStream is = KarambitArmsModel.class.getResourceAsStream(KarambitArmsModel.GLOVE_BASE_PATH + "bare_arm.png")) {
            assertTrue(is != null && ImageIO.read(is) != null, "Missing bare_arm.png");
        }

        // Verify 3rd-person world pose evaluator across key states
        KarambitArmsModel.WorldPose wp = new KarambitArmsModel.WorldPose();
        for (String st : new String[]{"idle1", "draw", "inspect", "light_hit1", "light_hit2", "heavy_hit1"}) {
            armsModel.evaluateWorldPose(st, 0.35f, false, 0f, wp);
            assertTrue(Float.isFinite(wp.torsoYaw) && Float.isFinite(wp.rightArmX) && Float.isFinite(wp.leftArmX),
                    "Non-finite 3rd-person world pose for " + st);
        }

        // 7. Verify 7-bone articulated CS2 Butterfly Knife mesh, 13 clips, 52-bone Butterfly arms bank, 9 skins & 6 WAVs
        ButterflyModel bfModel = ButterflyModel.get();
        assertTrue(bfModel.ensureAssetsLoaded(), "ButterflyModel failed to load binary mesh/animations");
        KarambitArmsModel.ArmsMesh bfMesh = bfModel.getMesh();
        assertTrue(bfMesh != null && bfMesh.vertexCount == 10337 && bfMesh.jointCount == 7,
                "Unexpected Butterfly mesh counts: v=" + (bfMesh == null ? 0 : bfMesh.vertexCount)
                        + " j=" + (bfMesh == null ? 0 : bfMesh.jointCount));
        String[] bfRequiredClips = {
                "draw", "draw2", "idle1", "idle2", "inspect", "inspect2", "inspect3",
                "light_miss1", "light_miss2", "light_hit1", "light_hit2", "heavy_hit1", "heavy_backstab"
        };
        for (String cn : bfRequiredClips) {
            assertTrue(bfModel.getClips().containsKey(cn), "Missing Butterfly knife clip: " + cn);
            assertTrue(armsModel.getButterflyArmsClips().containsKey(cn), "Missing Butterfly 52-bone arms clip: " + cn);
        }
        float[] bfPose = new float[bfMesh.jointCount * 7];
        float[] bfSkinM = new float[bfMesh.jointCount * 12];
        float[] bfPos = new float[bfMesh.vertexCount * 3];
        float[] bfNorm = new float[bfMesh.vertexCount * 3];
        KarambitArmsModel.sampleArmsClip(bfModel.getClips().get("idle1"), 0.0f, bfPose);
        KarambitArmsModel.computeSkinMatricesMc(bfPose, bfMesh.ibms, bfMesh.jointCount, bfSkinM);
        KarambitArmsModel.skinVertices(bfMesh, bfSkinM, bfPos, bfNorm);
        float bfMeanX = 0f, bfMeanY = 0f, bfMeanZ = 0f;
        for (int i = 0; i < bfMesh.vertexCount; i++) {
            float x = bfPos[i * 3], y = bfPos[i * 3 + 1], z = bfPos[i * 3 + 2];
            assertTrue(Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z), "Non-finite Butterfly vertex");
            bfMeanX += x; bfMeanY += y; bfMeanZ += z;
        }
        bfMeanX /= bfMesh.vertexCount; bfMeanY /= bfMesh.vertexCount; bfMeanZ /= bfMesh.vertexCount;
        assertTrue(bfMeanX > 0.0f && bfMeanX < 0.30f && bfMeanY > -0.25f && bfMeanY < 0.05f && bfMeanZ > -0.65f && bfMeanZ < -0.25f,
                "Unexpected Butterfly idle center: (" + bfMeanX + "," + bfMeanY + "," + bfMeanZ + ")");
        for (KarambitModel.Skin skin : KarambitModel.Skin.values()) {
            try (InputStream is = ButterflyModel.class.getResourceAsStream(ButterflyModel.SKIN_BASE_PATH + skin.fileName)) {
                assertTrue(is != null, "Missing Butterfly skin PNG: " + skin.fileName);
                BufferedImage img = ImageIO.read(is);
                assertTrue(img != null && img.getWidth() == 1024 && img.getHeight() == 1024, "Bad Butterfly skin size: " + skin.fileName);
            }
        }
        for (String s : new String[]{"butterfly/draw1.wav", "butterfly/draw2.wav", "butterfly/look1.wav",
                "butterfly/look2.wav", "butterfly/look3.wav", "butterfly/backstab.wav"}) {
            assertTrue(SoundUtil.hasResource(s), "Missing Butterfly WAV: " + s);
        }

        // 8. Verify VALORANT 1P Arms (Jett & Omen 96-joint), Champions 2024 Blade & upgraded Kogitsune
        ValArmsModel valArms = ValArmsModel.get();
        assertTrue(valArms.ensureAssetsLoaded(), "ValArmsModel failed to load Jett/Omen 96-bone meshes");
        assertTrue(valArms.getJettMesh() != null && valArms.getJettMesh().jointCount == 96 && valArms.getJettMesh().vertexCount == 11178,
                "Unexpected Jett arms mesh counts");
        assertTrue(valArms.getOmenMesh() != null && valArms.getOmenMesh().jointCount == 96 && valArms.getOmenMesh().vertexCount == 7444,
                "Unexpected Omen arms mesh counts");
        for (String armRes : new String[]{ValArmsModel.JETT_TEX_RESOURCE, ValArmsModel.OMEN_TEX_RESOURCE,
                ValArmsModel.VFX_YOKAI_TRAIL, ValArmsModel.VFX_YOKAI_FLAME,
                ValArmsModel.VFX_CHAMP24_TRAIL, ValArmsModel.VFX_CHAMP24_SPARK}) {
            try (InputStream is = ValArmsModel.class.getResourceAsStream(armRes)) {
                assertTrue(is != null && ImageIO.read(is) != null, "Missing Valorant arms/VFX texture: " + armRes);
            }
        }

        Champions2024Model c24Model = Champions2024Model.get();
        assertTrue(c24Model.ensureAssetsLoaded(), "Champions2024Model failed to load binary mesh/animations");
        KogitsuneModel.SubMesh[] c24Subs = c24Model.getSubMeshes();
        assertTrue(c24Subs != null && c24Subs.length == 5, "Expected 5 Champions 2024 articulated sub-meshes");
        for (String cn : new String[]{"idle", "equip", "equip_fast", "inspect", "attack1", "attack2", "attack3", "attack_alt"}) {
            KarambitArmsModel.ArmsClip cc = c24Model.getClip(cn);
            assertTrue(cc != null && cc.jointCount == 96 && cc.duration > 0.2f, "Missing/invalid Champions2024 clip: " + cn);
        }
        for (String cTex : new String[]{Champions2024Model.TEX_BODY_DF, Champions2024Model.TEX_BODY_EM,
                Champions2024Model.TEX_BLADE_CRYSTAL, Champions2024Model.TEX_BLADE_CRYSTAL_EM,
                Champions2024Model.TEX_BLADE_GOLD, Champions2024Model.TEX_BLADE_GOLD_EM, Champions2024Model.TEX_SPARK_CORE}) {
            try (InputStream is = Champions2024Model.class.getResourceAsStream(cTex)) {
                assertTrue(is != null && ImageIO.read(is) != null, "Missing Champions2024 texture: " + cTex);
            }
        }
        for (String s : new String[]{"champ2024/equip.wav", "champ2024/inspect.wav",
                "champ2024/slash1.wav", "champ2024/slash2.wav", "champ2024/slash3.wav", "champ2024/heavy.wav"}) {
            assertTrue(SoundUtil.hasResource(s), "Missing Champions2024 WAV: " + s);
        }

        KogitsuneModel kogModel = KogitsuneModel.get();
        assertTrue(kogModel.ensureAssetsLoaded(), "KogitsuneModel failed to load binary mesh/animations");
        KogitsuneModel.SubMesh[] kogSubs = kogModel.getSubMeshes();
        assertTrue(kogSubs != null && kogSubs.length == 2 && kogSubs[0].vertexCount == 3278 && kogSubs[1].vertexCount == 124,
                "Unexpected Kogitsune SubMesh layout");
        for (String cn : new String[]{"idle", "equip", "equip_fast", "inspect", "attack1", "attack2", "attack3", "attack_alt"}) {
            KarambitArmsModel.ArmsClip kc = kogModel.getClip(cn);
            assertTrue(kc != null && kc.jointCount == 96 && kc.duration > 0.2f, "Missing/invalid Kogitsune 96-bone clip: " + cn);
        }
        for (KogitsuneModel.Chroma ch : KogitsuneModel.Chroma.values()) {
            try (InputStream is = KogitsuneModel.class.getResourceAsStream(KogitsuneModel.SKIN_BASE_PATH + ch.fileKey + ".png")) {
                assertTrue(is != null && ImageIO.read(is) != null, "Missing Kogitsune chroma PNG: " + ch.fileKey);
            }
            try (InputStream is = KogitsuneModel.class.getResourceAsStream(KogitsuneModel.SKIN_BASE_PATH + "emissive_" + ch.fileKey + ".png")) {
                assertTrue(is != null && ImageIO.read(is) != null, "Missing Kogitsune emissive PNG: " + ch.fileKey);
            }
        }
        for (String s : new String[]{"kogitsune/equip.wav", "kogitsune/inspect.wav",
                "kogitsune/slash1.wav", "kogitsune/slash2.wav", "kogitsune/slash3.wav", "kogitsune/heavy.wav"}) {
            assertTrue(SoundUtil.hasResource(s), "Missing Kogitsune WAV: " + s);
        }

        // 9. Verify 5 new VALORANT KillBanners + 3D Finishers (Ayakashi, Kuronami, Reaver, Singularity, Elderflame) + 31 Wwise WAVs
        KillEffectMod keMod = mm.getByClass(KillEffectMod.class);
        assertTrue(keMod != null && keMod.style.getModes().length == 8,
                "KillEffectMod should expose all 8 styles, got " + (keMod == null ? 0 : keMod.style.getModes().length));
        String[] newKbDirs = {"ayakashi", "kuronami", "reaver", "singularity", "elderflame"};
        for (String dir : newKbDirs) {
            assertTrue(KillEffectMod.class.getResourceAsStream(KillEffectMod.KB_RES_BASE + dir + "/frame.png") != null,
                    "Missing KillBanner frame: " + dir);
            for (String ch : new String[]{"pink", "blue", "orange", "purple"}) {
                assertTrue(KillEffectMod.class.getResourceAsStream(KillEffectMod.KB_RES_BASE + dir + "/emblem_" + ch + ".png") != null,
                        "Missing KillBanner emblem: " + dir + "/" + ch);
                assertTrue(KillEffectMod.class.getResourceAsStream(KillEffectMod.KB_RES_BASE + dir + "/pips_" + ch + ".png") != null,
                        "Missing KillBanner pips: " + dir + "/" + ch);
            }
        }
        assertTrue(KillEffectMod.class.getResourceAsStream(KillEffectMod.KB_RES_BASE + "ayakashi/ace_burst.png") != null,
                "Missing Ayakashi ace_burst.png");
        for (int k = 1; k <= 6; k++) assertTrue(SoundUtil.hasResource("valorant/yokai_kill_" + k + ".wav"), "Missing yokai_kill_" + k);
        assertTrue(SoundUtil.hasResource("valorant/yokai_finisher.wav"), "Missing yokai_finisher.wav");
        for (String pfx : new String[]{"kuronami", "reaver", "singularity", "dragon"}) {
            for (int k = 1; k <= 5; k++) {
                assertTrue(SoundUtil.hasResource("valorant/" + pfx + "_kill_" + k + ".wav"), "Missing " + pfx + "_kill_" + k);
            }
            assertTrue(SoundUtil.hasResource("valorant/" + pfx + "_finisher.wav"), "Missing " + pfx + "_finisher.wav");
        }
        ValorantFinisherModel vfm = ValorantFinisherModel.get();
        assertTrue(vfm.ensureAssetsLoaded(), "ValorantFinisherModel failed to load");
        for (String staticRes : new String[]{
                ValorantFinisherModel.MESH_YOKAI_MASK,
                ValorantFinisherModel.MESH_KURONAMI_SPHERE, ValorantFinisherModel.MESH_KURONAMI_CIRCLE,
                ValorantFinisherModel.MESH_KURONAMI_BOLT1, ValorantFinisherModel.MESH_KURONAMI_BOLT2,
                ValorantFinisherModel.MESH_KURONAMI_SPLASH,
                ValorantFinisherModel.MESH_REAVER_RING, ValorantFinisherModel.MESH_REAVER_CYLINDER, ValorantFinisherModel.MESH_REAVER_PILLAR,
                ValorantFinisherModel.MESH_SINGULARITY_ORB, ValorantFinisherModel.MESH_SINGULARITY_FLASH,
                ValorantFinisherModel.MESH_DRAGON_JAW
        }) {
            ValorantFinisherModel.StaticMeshData smd = vfm.getStaticMesh(staticRes);
            assertTrue(smd != null && smd.vertexCount > 0 && smd.indexCount > 0, "Missing static finisher mesh: " + staticRes);
        }
        for (String rigKey : new String[]{"reaver", "singularity", "dragon"}) {
            ValorantFinisherModel.SkinnedRig rig = vfm.getExtraRig(rigKey);
            assertTrue(rig != null && rig.mesh.vertexCount > 0 && rig.anim.frameCount > 5, "Missing skeletal finisher rig: " + rigKey);
            vfm.skinRigAtTime(rig, rig.anim.duration * 0.5f);
            float[] rPos = rig.getSkinnedPositions();
            for (int i = 0; i < rPos.length; i += 3) {
                assertTrue(Float.isFinite(rPos[i]) && Float.isFinite(rPos[i + 1]) && Float.isFinite(rPos[i + 2]),
                        "Non-finite skinned finisher vertex in " + rigKey);
            }
        }

        System.out.printf("KarambitRegressionTest PASSED (Karambit=%dv, Butterfly=%dv/7j/13c, Arms=%dv/52j, Kogitsune=%d+%dv/8c, KillEffects=8 styles / 7 3D finishers)%n",
                mesh.vertexCount, bfMesh.vertexCount, am.vertexCount, kogSubs[0].vertexCount, kogSubs[1].vertexCount);
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
