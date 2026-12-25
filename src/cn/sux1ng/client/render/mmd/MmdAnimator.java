package cn.sux1ng.client.render.mmd;

import cn.sux1ng.client.render.ysm.BedrockAnimSet;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

import java.nio.ByteOrder;
import java.util.List;

/**
 * Allocation-free MikuMikuDance Forward Kinematics + Append-Parent ({@code 付与親}) + Linear Blend
 * Skinning engine and pure-Vulkan {@link Tessellator} renderer.
 *
 * <p>Evaluates bone FK natively in MMD's left-handed coordinate space so every {@link VmdMotion}
 * quaternion and translation matches MMD 1:1, then mirrors X on emitted vertices/normals (and flips
 * triangle winding) to enter Java/OpenGL right-handed space cleanly.
 */
public final class MmdAnimator {
    private static final float LIGHT_X = 0.28f;
    private static final float LIGHT_Y = 0.78f;
    private static final float LIGHT_Z = -0.56f;
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

    public interface TextureBinder {
        boolean bindTexture(int textureIndex);
    }

    private final PmxModel model;
    private final int boneCount;

    // Local per-bone animation pose in MMD space
    private final float[] locTx, locTy, locTz;
    private final float[] locQx, locQy, locQz, locQw;
    // After Append-Parent pass
    private final float[] effTx, effTy, effTz;
    private final float[] effQx, effQy, effQz, effQw;
    // Global world bone transform in MMD space (rot quat + world pos)
    private final float[] globQx, globQy, globQz, globQw;
    private final float[] globPx, globPy, globPz;
    // Skinning matrix per bone (row-major 3x4: m00..m03, m10..m13, m20..m23)
    private final float[] skinMat;
    // Skinned output vertex buffers (already X-mirrored into Java/OpenGL space)
    private final float[] outPos;
    private final float[] outNorm;
    private final float[] outShade;
    private final int[][] bodyDrawIndices;
    private final int[][] armDrawIndices;
    private final int[][] bodyDrawData;
    private final int[][] armDrawData;

    // Resolved standard MMD bone indices for procedural Minecraft player animation
    private final int bCenter, bWaist, bUpper, bUpper2, bNeck, bHead;
    private final int bArmL, bElbowL, bHandL;
    private final int bArmR, bElbowR, bHandR;
    private final int bLegL, bKneeL, bAnkleL;
    private final int bLegR, bKneeR, bAnkleR;
    private final int[] bEars;
    private final int[] bTail;
    private final float[] scratch7 = new float[7];
    private final float[] scratch4 = new float[4];

    public MmdAnimator(PmxModel model) {
        this.model = model;
        this.boneCount = model.bones.size();
        this.locTx = new float[boneCount];
        this.locTy = new float[boneCount];
        this.locTz = new float[boneCount];
        this.locQx = new float[boneCount];
        this.locQy = new float[boneCount];
        this.locQz = new float[boneCount];
        this.locQw = new float[boneCount];
        this.effTx = new float[boneCount];
        this.effTy = new float[boneCount];
        this.effTz = new float[boneCount];
        this.effQx = new float[boneCount];
        this.effQy = new float[boneCount];
        this.effQz = new float[boneCount];
        this.effQw = new float[boneCount];
        this.globQx = new float[boneCount];
        this.globQy = new float[boneCount];
        this.globQz = new float[boneCount];
        this.globQw = new float[boneCount];
        this.globPx = new float[boneCount];
        this.globPy = new float[boneCount];
        this.globPz = new float[boneCount];
        this.skinMat = new float[boneCount * 12];
        this.outPos = new float[model.vertexCount * 3];
        this.outNorm = new float[model.vertexCount * 3];
        this.outShade = new float[model.vertexCount];
        this.bodyDrawIndices = new int[model.materials.size()][];
        this.armDrawIndices = new int[model.materials.size()][];
        this.bodyDrawData = new int[model.materials.size()][];
        this.armDrawData = new int[model.materials.size()][];
        for (int i = 0; i < model.materials.size(); i++) {
            PmxModel.Material mat = model.materials.get(i);
            bodyDrawIndices[i] = collectDrawIndices(mat, false);
            armDrawIndices[i] = collectDrawIndices(mat, true);
            bodyDrawData[i] = new int[bodyDrawIndices[i].length * 7];
            armDrawData[i] = new int[armDrawIndices[i].length * 7];
        }

        this.bCenter = model.findBoneIndex("センター", "center", "グルーブ", "groove");
        this.bWaist = model.findBoneIndex("腰", "waist");
        this.bUpper = model.findBoneIndex("上半身", "spine", "upper body");
        this.bUpper2 = model.findBoneIndex("上半身2", "chest", "upper body2");
        this.bNeck = model.findBoneIndex("首", "neck");
        this.bHead = model.findBoneIndex("頭", "head");
        this.bArmL = model.findBoneIndex("左腕", "upperArm_L", "left arm");
        this.bElbowL = model.findBoneIndex("左ひじ", "lowerArm_L", "left elbow");
        this.bHandL = model.findBoneIndex("左手首", "hand_L", "left wrist");
        this.bArmR = model.findBoneIndex("右腕", "upperArm_R", "right arm");
        this.bElbowR = model.findBoneIndex("右ひじ", "lowerArm_R", "right elbow");
        this.bHandR = model.findBoneIndex("右手首", "hand_R", "right wrist");
        this.bLegL = model.findBoneIndex("左足", "upperLeg_L", "left leg");
        this.bKneeL = model.findBoneIndex("左ひざ", "lowerLeg_L", "left knee");
        this.bAnkleL = model.findBoneIndex("左足首", "foot_L", "left ankle");
        this.bLegR = model.findBoneIndex("右足", "upperLeg_R", "right leg");
        this.bKneeR = model.findBoneIndex("右ひざ", "lowerLeg_R", "right knee");
        this.bAnkleR = model.findBoneIndex("右足首", "foot_R", "right ankle");

        int[] earList = new int[4];
        int ec = 0;
        for (PmxModel.Bone b : model.bones) {
            if (ec >= 4) break;
            if ((b.nameJp.contains("耳物理000") || b.nameJp.equals("左耳親") || b.nameJp.equals("右耳親")
                    || b.nameEn.equalsIgnoreCase("Ear000_L") || b.nameEn.equalsIgnoreCase("Ear000_R"))
                    && !b.inheritRot) {
                earList[ec++] = b.index;
            }
        }
        this.bEars = new int[ec];
        System.arraycopy(earList, 0, this.bEars, 0, ec);

        int[] tailList = new int[8];
        int tc = 0;
        for (PmxModel.Bone b : model.bones) {
            if (tc >= 8) break;
            if ((b.nameJp.startsWith("尻尾_00") || b.nameEn.startsWith("Tail.00")) && !b.nameJp.contains("錘")) {
                tailList[tc++] = b.index;
            }
        }
        this.bTail = new int[tc];
        System.arraycopy(tailList, 0, this.bTail, 0, tc);
    }

    public PmxModel getModel() {
        return model;
    }

    /** Evaluates either a {@link VmdMotion} or procedural Minecraft locomotion and updates skinned vertices. */
    public void updatePose(BedrockAnimSet.MolangContext ctx, VmdMotion activeVmd, float vmdTimeSec) {
        // 1. Reset local bone poses to identity
        for (int i = 0; i < boneCount; i++) {
            locTx[i] = locTy[i] = locTz[i] = 0f;
            locQx[i] = locQy[i] = locQz[i] = 0f;
            locQw[i] = 1f;
        }

        if (activeVmd != null) {
            for (int i = 0; i < boneCount; i++) {
                PmxModel.Bone b = model.bones.get(i);
                if (activeVmd.sampleBone(b.nameJp, vmdTimeSec, scratch7)) {
                    locTx[i] = scratch7[0];
                    locTy[i] = scratch7[1];
                    locTz[i] = scratch7[2];
                    locQx[i] = scratch7[3];
                    locQy[i] = scratch7[4];
                    locQz[i] = scratch7[5];
                    locQw[i] = scratch7[6];
                }
            }
        } else {
            applyProceduralMinecraftPose(ctx);
        }

        // 2. Append-Parent (付与親) inheritance pass (drives 左足D / 右足D / 左耳D / 肩C etc.)
        for (int i = 0; i < boneCount; i++) {
            effTx[i] = locTx[i];
            effTy[i] = locTy[i];
            effTz[i] = locTz[i];
            effQx[i] = locQx[i];
            effQy[i] = locQy[i];
            effQz[i] = locQz[i];
            effQw[i] = locQw[i];
        }
        for (int i = 0; i < boneCount; i++) {
            PmxModel.Bone b = model.bones.get(i);
            int ap = b.appendParent;
            if (ap < 0 || ap >= boneCount || ap == i) continue;
            float ratio = b.appendRatio;
            if (b.inheritMove && Math.abs(ratio) > 1e-4f) {
                effTx[i] += effTx[ap] * ratio;
                effTy[i] += effTy[ap] * ratio;
                effTz[i] += effTz[ap] * ratio;
            }
            if (b.inheritRot && Math.abs(ratio) > 1e-4f) {
                float px = effQx[ap], py = effQy[ap], pz = effQz[ap], pw = effQw[ap];
                if (ratio < 0f) {
                    px = -px; py = -py; pz = -pz;
                    ratio = -ratio;
                }
                VmdMotion.slerp(0f, 0f, 0f, 1f, px, py, pz, pw, Math.min(1f, ratio), scratch4, 0);
                // eff = eff * scaledAppend
                mulQuat(effQx[i], effQy[i], effQz[i], effQw[i],
                        scratch4[0], scratch4[1], scratch4[2], scratch4[3], scratch4, 0);
                effQx[i] = scratch4[0];
                effQy[i] = scratch4[1];
                effQz[i] = scratch4[2];
                effQw[i] = scratch4[3];
            }
        }

        // 3. Forward Kinematics (bones are ordered parents-before-children in PMX, with safe fallback)
        List<PmxModel.Bone> bones = model.bones;
        for (int i = 0; i < boneCount; i++) {
            PmxModel.Bone b = bones.get(i);
            int p = b.parentIndex;
            if (p >= 0 && p < i) {
                float ox = (b.x - bones.get(p).x) + effTx[i];
                float oy = (b.y - bones.get(p).y) + effTy[i];
                float oz = (b.z - bones.get(p).z) + effTz[i];
                rotVecByQuat(globQx[p], globQy[p], globQz[p], globQw[p], ox, oy, oz, scratch4);
                globPx[i] = globPx[p] + scratch4[0];
                globPy[i] = globPy[p] + scratch4[1];
                globPz[i] = globPz[p] + scratch4[2];
                mulQuat(globQx[p], globQy[p], globQz[p], globQw[p],
                        effQx[i], effQy[i], effQz[i], effQw[i], scratch4, 0);
                globQx[i] = scratch4[0];
                globQy[i] = scratch4[1];
                globQz[i] = scratch4[2];
                globQw[i] = scratch4[3];
            } else {
                globPx[i] = b.x + effTx[i];
                globPy[i] = b.y + effTy[i];
                globPz[i] = b.z + effTz[i];
                globQx[i] = effQx[i];
                globQy[i] = effQy[i];
                globQz[i] = effQz[i];
                globQw[i] = effQw[i];
            }

            // Build 3x4 skinning matrix: M(v) = R_glob * (v - restPos) + globP
            float qx = globQx[i], qy = globQy[i], qz = globQz[i], qw = globQw[i];
            float xx = qx * qx, yy = qy * qy, zz = qz * qz;
            float xy = qx * qy, xz = qx * qz, yz = qy * qz;
            float wx = qw * qx, wy = qw * qy, wz = qw * qz;
            float m00 = 1f - 2f * (yy + zz), m01 = 2f * (xy - wz),     m02 = 2f * (xz + wy);
            float m10 = 2f * (xy + wz),     m11 = 1f - 2f * (xx + zz), m12 = 2f * (yz - wx);
            float m20 = 2f * (xz - wy),     m21 = 2f * (yz + wx),     m22 = 1f - 2f * (xx + yy);
            int off = i * 12;
            skinMat[off]      = m00; skinMat[off + 1]  = m01; skinMat[off + 2]  = m02;
            skinMat[off + 3]  = globPx[i] - (m00 * b.x + m01 * b.y + m02 * b.z);
            skinMat[off + 4]  = m10; skinMat[off + 5]  = m11; skinMat[off + 6]  = m12;
            skinMat[off + 7]  = globPy[i] - (m10 * b.x + m11 * b.y + m12 * b.z);
            skinMat[off + 8]  = m20; skinMat[off + 9]  = m21; skinMat[off + 10] = m22;
            skinMat[off + 11] = globPz[i] - (m20 * b.x + m21 * b.y + m22 * b.z);
        }

        // 4. Fast Linear Blend Skinning (with X-mirror into Java/OpenGL right-handed space!)
        float[] rp = model.restPos;
        float[] rn = model.restNorm;
        int[] bi = model.boneIdx;
        float[] bw = model.boneWt;
        int vc = model.vertexCount;
        for (int v = 0; v < vc; v++) {
            float vx = rp[v * 3], vy = rp[v * 3 + 1], vz = rp[v * 3 + 2];
            float nx = rn[v * 3], ny = rn[v * 3 + 1], nz = rn[v * 3 + 2];
            int bbase = v * 4;
            float ox = 0f, oy = 0f, oz = 0f;
            float onx = 0f, ony = 0f, onz = 0f;
            float wSum = 0f;
            for (int k = 0; k < 4; k++) {
                float w = bw[bbase + k];
                if (w <= 1e-5f) continue;
                int idx = bi[bbase + k];
                if (idx < 0 || idx >= boneCount) continue;
                int mo = idx * 12;
                ox += w * (skinMat[mo] * vx + skinMat[mo + 1] * vy + skinMat[mo + 2] * vz + skinMat[mo + 3]);
                oy += w * (skinMat[mo + 4] * vx + skinMat[mo + 5] * vy + skinMat[mo + 6] * vz + skinMat[mo + 7]);
                oz += w * (skinMat[mo + 8] * vx + skinMat[mo + 9] * vy + skinMat[mo + 10] * vz + skinMat[mo + 11]);
                onx += w * (skinMat[mo] * nx + skinMat[mo + 1] * ny + skinMat[mo + 2] * nz);
                ony += w * (skinMat[mo + 4] * nx + skinMat[mo + 5] * ny + skinMat[mo + 6] * nz);
                onz += w * (skinMat[mo + 8] * nx + skinMat[mo + 9] * ny + skinMat[mo + 10] * nz);
                wSum += w;
            }
            if (wSum < 1e-4f) {
                ox = vx; oy = vy; oz = vz;
                onx = nx; ony = ny; onz = nz;
            }
            float nlen = (float) Math.sqrt(onx * onx + ony * ony + onz * onz);
            if (nlen > 1e-5f) {
                float inv = 1f / nlen;
                onx *= inv; ony *= inv; onz *= inv;
            }
            // Mirror X to convert MMD left-handed (+X = char Left) -> Java right-handed (+X = char Right)
            outPos[v * 3] = -ox;
            outPos[v * 3 + 1] = oy;
            outPos[v * 3 + 2] = oz;
            outNorm[v * 3] = -onx;
            outNorm[v * 3 + 1] = ony;
            outNorm[v * 3 + 2] = onz;
            float ndl = outNorm[v * 3] * LIGHT_X + outNorm[v * 3 + 1] * LIGHT_Y
                    + outNorm[v * 3 + 2] * LIGHT_Z;
            outShade[v] = 0.80f + 0.20f * Math.max(0f, ndl * 0.5f + 0.5f);
        }
    }

    /** Renders the already-skinned MMD mesh grouped by material texture via pure Vulkan Tessellator. */
    public void drawSkinnedMesh(TextureBinder binder, float r, float g, float b, float a, boolean rightArmOnly) {
        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        for (int mi = 0; mi < model.materials.size(); mi++) {
            PmxModel.Material mat = model.materials.get(mi);
            if (mat.hideByDefault || mat.indexCount < 3) continue;
            if (binder != null && !binder.bindTexture(mat.textureIndex)) {
                GlStateManager.disableTexture2D();
            } else {
                GlStateManager.enableTexture2D();
            }

            float mr = Math.min(1f, r * (0.72f + 0.28f * mat.diffuseR));
            float mg = Math.min(1f, g * (0.72f + 0.28f * mat.diffuseG));
            float mb = Math.min(1f, b * (0.72f + 0.28f * mat.diffuseB));
            int ai = Math.max(0, Math.min(255, Math.round(a * mat.diffuseA * 255f)));
            if (ai <= 2) continue;

            int[] drawIndices = rightArmOnly ? armDrawIndices[mi] : bodyDrawIndices[mi];
            if (drawIndices.length == 0) continue;
            wr.begin(GL11.GL_TRIANGLES, DefaultVertexFormats.POSITION_TEX_COLOR_NORMAL);
            int[] drawData = rightArmOnly ? armDrawData[mi] : bodyDrawData[mi];
            int write = 0;
            double xOffset = wr.getXOffset();
            double yOffset = wr.getYOffset();
            double zOffset = wr.getZOffset();
            for (int vi : drawIndices) {
                int p = vi * 3;
                int t = vi * 2;
                float shade = outShade[vi];
                int red = Math.min(255, Math.round(mr * shade * 255f));
                int green = Math.min(255, Math.round(mg * shade * 255f));
                int blue = Math.min(255, Math.round(mb * shade * 255f));
                drawData[write++] = Float.floatToRawIntBits((float) (outPos[p] + xOffset));
                drawData[write++] = Float.floatToRawIntBits((float) (outPos[p + 1] + yOffset));
                drawData[write++] = Float.floatToRawIntBits((float) (outPos[p + 2] + zOffset));
                drawData[write++] = Float.floatToRawIntBits(model.uv[t]);
                drawData[write++] = Float.floatToRawIntBits(model.uv[t + 1]);
                drawData[write++] = packColor(red, green, blue, ai);
                drawData[write++] = packNormal(outNorm[p], outNorm[p + 1], outNorm[p + 2]);
            }
            wr.addVertexData(drawData);
            tess.draw();
        }
        GlStateManager.enableTexture2D();
    }

    private int[] collectDrawIndices(PmxModel.Material mat, boolean rightArmOnly) {
        int[] all = model.indices;
        int end = Math.min(all.length, mat.indexOffset + mat.indexCount);
        int count = 0;
        for (int i = mat.indexOffset; i + 2 < end; i += 3) {
            int a = all[i], b = all[i + 1], c = all[i + 2];
            if (a >= model.vertexCount || b >= model.vertexCount || c >= model.vertexCount) continue;
            if (rightArmOnly && !(model.rightArmVertMask[a] && model.rightArmVertMask[b]
                    && model.rightArmVertMask[c])) continue;
            count += 3;
        }
        int[] selected = new int[count];
        int write = 0;
        for (int i = mat.indexOffset; i + 2 < end; i += 3) {
            int a = all[i], b = all[i + 1], c = all[i + 2];
            if (a >= model.vertexCount || b >= model.vertexCount || c >= model.vertexCount) continue;
            if (rightArmOnly && !(model.rightArmVertMask[a] && model.rightArmVertMask[b]
                    && model.rightArmVertMask[c])) continue;
            // Mirror-X reverses the mesh winding, so emit each triangle in reversed order.
            selected[write++] = a;
            selected[write++] = c;
            selected[write++] = b;
        }
        return selected;
    }

    private static int packColor(int red, int green, int blue, int alpha) {
        if (LITTLE_ENDIAN) {
            return alpha << 24 | blue << 16 | green << 8 | red;
        }
        return red << 24 | green << 16 | blue << 8 | alpha;
    }

    private static int packNormal(float x, float y, float z) {
        int nx = (byte) ((int) (x * 127f)) & 255;
        int ny = (byte) ((int) (y * 127f)) & 255;
        int nz = (byte) ((int) (z * 127f)) & 255;
        if (LITTLE_ENDIAN) {
            return nx | ny << 8 | nz << 16;
        }
        return nx << 24 | ny << 16 | nz << 8;
    }

    /** Returns the world-space position (already X-mirrored to Java space) of the right hand/wrist for item attachment. */
    public boolean getRightHandWorldPos(float[] out3) {
        int idx = bHandR >= 0 ? bHandR : bElbowR;
        if (idx < 0 || idx >= boneCount) return false;
        out3[0] = -globPx[idx];
        out3[1] = globPy[idx];
        out3[2] = globPz[idx];
        return true;
    }

    /** Computes right-arm rest anchor (Java space) for 1st-person MMD arm framing. */
    public boolean getRightArmAnchor(float[] out3) {
        int idx = bArmR >= 0 ? bArmR : model.rightArmAnchorBone;
        if (idx < 0 || idx >= boneCount) return false;
        PmxModel.Bone b = model.bones.get(idx);
        out3[0] = -b.x;
        out3[1] = b.y;
        out3[2] = b.z;
        return true;
    }

    private void applyProceduralMinecraftPose(BedrockAnimSet.MolangContext ctx) {
        float t = ctx != null ? ctx.animTime : 0f;
        float limb = ctx != null ? ctx.limbSwing : 0f;
        float amt = ctx != null ? ctx.limbSwingAmount : 0f;
        float headYaw = ctx != null ? ctx.headYaw : 0f;
        float headPitch = ctx != null ? ctx.headPitch : 0f;
        float swing = ctx != null ? ctx.swingProgress : 0f;
        boolean sneak = ctx != null && ctx.sneaking;
        boolean sprint = ctx != null && ctx.sprinting;
        boolean air = ctx != null && !ctx.onGround;

        float breath = (float) Math.sin(t * 2.2f);
        float stride = (float) Math.cos(limb * 0.6662f);
        float strideSin = (float) Math.sin(limb * 0.6662f);

        // Relax MMD's 40-deg A-pose arms naturally down toward the torso
        float armDownDeg = 28.0f;
        float armSwing = stride * 46.0f * amt * (sprint ? 1.25f : 1.0f);
        float swingArc = swing > 0.001f ? (float) Math.sin(swing * Math.PI) : 0f;

        // Center bounce / sneak drop
        if (bCenter >= 0) {
            float bounce = Math.abs(strideSin) * 0.45f * amt * (sprint ? 1.35f : 1.0f);
            locTy[bCenter] = bounce - (sneak ? 1.9f : 0f);
        }

        // Upper body breathing + sprint/sneak lean (in rotVecByQuat: -X pitches upward spine forward toward -Z)
        float torsoPitch = -(sneak ? 18.0f : (sprint && amt > 0.2f ? 10.0f : 0f)) - breath * 1.1f;
        setEulerDeg(bUpper, torsoPitch, -swingArc * 12.0f, 0f);
        setEulerDeg(bUpper2, -breath * 1.4f, 0f, 0f);

        // Head look (split smoothly across neck & head; -X nods nose down, +Y turns toward character Right -X)
        setEulerDeg(bNeck, -headPitch * 0.35f, headYaw * 0.35f, 0f);
        setEulerDeg(bHead, -headPitch * 0.65f, headYaw * 0.65f, breath * 1.2f);

        // Arms (hanging down (0,-L,0): +X swings arm forward toward -Z; -Z lowers LeftArm, +Z lowers RightArm)
        setEulerDeg(bArmL, -armSwing - breath * 1.5f + (air ? 18f : 0f), 0f, -armDownDeg + (air ? 12f : 0f));
        setEulerDeg(bElbowL, 8f + Math.max(0f, -stride) * 28f * amt, 0f, 0f);

        setEulerDeg(bArmR, armSwing - breath * 1.5f + swingArc * 78f + (air ? 18f : 0f),
                swingArc * 18f, armDownDeg - (air ? 12f : 0f));
        setEulerDeg(bElbowR, 8f + Math.max(0f, stride) * 28f * amt + swingArc * 26f, 0f, 0f);

        // Legs (hanging down (0,-L,0): +X swings thigh forward toward -Z, -X bends knee backward toward +Z)
        if (air) {
            setEulerDeg(bLegL, 24f, 0f, 0f);
            setEulerDeg(bKneeL, -38f, 0f, 0f);
            setEulerDeg(bLegR, -14f, 0f, 0f);
            setEulerDeg(bKneeR, -20f, 0f, 0f);
        } else {
            float legGain = sprint ? 56f : 44f;
            float lThigh = stride * legGain * amt + (sneak ? 22f : 0f);
            float rThigh = -stride * legGain * amt + (sneak ? 22f : 0f);
            float lKnee = -Math.max(0f, strideSin * 44f * amt) - (sneak ? 34f : 0f);
            float rKnee = -Math.max(0f, -strideSin * 44f * amt) - (sneak ? 34f : 0f);
            setEulerDeg(bLegL, lThigh, 0f, 0f);
            setEulerDeg(bKneeL, lKnee, 0f, 0f);
            setEulerDeg(bAnkleL, -lKnee * 0.35f, 0f, 0f);
            setEulerDeg(bLegR, rThigh, 0f, 0f);
            setEulerDeg(bKneeR, rKnee, 0f, 0f);
            setEulerDeg(bAnkleR, -rKnee * 0.35f, 0f, 0f);
        }

        // Lively horse/cat ear twitch & gentle flowing tail sway (Umamusume Kitasan Black signature!)
        for (int i = 0; i < bEars.length; i++) {
            float twitch = (float) Math.pow(Math.max(0.0, Math.sin(t * 1.45f + i * 1.7f)), 14.0) * 14.0f;
            float sign = (i % 2 == 0) ? 1f : -1f;
            setEulerDeg(bEars[i], breath * 2.5f - twitch * 0.5f, 0f, sign * (2f + twitch));
        }
        for (int i = 0; i < bTail.length; i++) {
            float phase = t * (3.0f + amt * 4.5f) - i * 0.55f;
            float swayY = (float) Math.sin(phase) * (5.0f + amt * 8.0f);
            float liftX = (air ? -12f : -amt * 7f) + (float) Math.cos(phase * 0.8f) * 3.0f;
            setEulerDeg(bTail[i], liftX * (i == 0 ? 1.0f : 0.4f), swayY * (i == 0 ? 1.0f : 0.65f), 0f);
        }
    }

    private void setEulerDeg(int boneIdx, float degX, float degY, float degZ) {
        if (boneIdx < 0 || boneIdx >= boneCount) return;
        float hx = (float) Math.toRadians(degX) * 0.5f;
        float hy = (float) Math.toRadians(degY) * 0.5f;
        float hz = (float) Math.toRadians(degZ) * 0.5f;
        float cx = (float) Math.cos(hx), sx = (float) Math.sin(hx);
        float cy = (float) Math.cos(hy), sy = (float) Math.sin(hy);
        float cz = (float) Math.cos(hz), sz = (float) Math.sin(hz);
        // Intrinsic Z-X-Y (standard MMD Euler order)
        locQx[boneIdx] = sx * cy * cz + cx * sy * sz;
        locQy[boneIdx] = cx * sy * cz - sx * cy * sz;
        locQz[boneIdx] = cx * cy * sz - sx * sy * cz;
        locQw[boneIdx] = cx * cy * cz + sx * sy * sz;
    }

    private static void mulQuat(float ax, float ay, float az, float aw,
                                float bx, float by, float bz, float bw,
                                float[] out, int off) {
        out[off]     = aw * bx + ax * bw + ay * bz - az * by;
        out[off + 1] = aw * by - ax * bz + ay * bw + az * bx;
        out[off + 2] = aw * bz + ax * by - ay * bx + az * bw;
        out[off + 3] = aw * bw - ax * bx - ay * by - az * bz;
    }

    private static void rotVecByQuat(float qx, float qy, float qz, float qw,
                                     float vx, float vy, float vz, float[] out3) {
        float tx = 2f * (qy * vz - qz * vy);
        float ty = 2f * (qz * vx - qx * vz);
        float tz = 2f * (qx * vy - qy * vx);
        out3[0] = vx + qw * tx + (qy * tz - qz * ty);
        out3[1] = vy + qw * ty + (qz * tx - qx * tz);
        out3[2] = vz + qw * tz + (qx * ty - qy * tx);
    }
}
