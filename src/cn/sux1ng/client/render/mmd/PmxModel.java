package cn.sux1ng.client.render.mmd;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java binary parser for MikuMikuDance PMX {@code 2.0} and {@code 2.1} skeletal mesh models.
 * Supports full vertex positions, normals, UVs, {@code BDEF1}/{@code BDEF2}/{@code BDEF4}/{@code SDEF}
 * bone skinning weights, triangle indices, textures, materials, full bone trees, and PMX Append-Parent
 * ({@code 付与親}) inheritance flags.
 */
public final class PmxModel {
    public static final class Material {
        public final String nameJp;
        public final String nameEn;
        public final float diffuseR, diffuseG, diffuseB, diffuseA;
        public final float ambientR, ambientG, ambientB;
        public final boolean doubleSided;
        public final int textureIndex;
        public final int indexOffset;
        public final int indexCount;
        public final boolean hideByDefault;

        Material(String nameJp, String nameEn,
                 float dr, float dg, float db, float da,
                 float ar, float ag, float ab,
                 boolean doubleSided, int textureIndex, int indexOffset, int indexCount, boolean hideByDefault) {
            this.nameJp = nameJp;
            this.nameEn = nameEn;
            this.diffuseR = dr;
            this.diffuseG = dg;
            this.diffuseB = db;
            this.diffuseA = da;
            this.ambientR = ar;
            this.ambientG = ag;
            this.ambientB = ab;
            this.doubleSided = doubleSided;
            this.textureIndex = textureIndex;
            this.indexOffset = indexOffset;
            this.indexCount = indexCount;
            this.hideByDefault = hideByDefault;
        }
    }

    public static final class Bone {
        public final int index;
        public final String nameJp;
        public final String nameEn;
        public final float x, y, z;
        public final int parentIndex;
        public final int flags;
        public final int appendParent;
        public final float appendRatio;
        public final boolean inheritRot;
        public final boolean inheritMove;

        Bone(int index, String nameJp, String nameEn, float x, float y, float z,
             int parentIndex, int flags, int appendParent, float appendRatio,
             boolean inheritRot, boolean inheritMove) {
            this.index = index;
            this.nameJp = nameJp;
            this.nameEn = nameEn;
            this.x = x;
            this.y = y;
            this.z = z;
            this.parentIndex = parentIndex;
            this.flags = flags;
            this.appendParent = appendParent;
            this.appendRatio = appendRatio;
            this.inheritRot = inheritRot;
            this.inheritMove = inheritMove;
        }
    }

    public final String nameJp;
    public final String nameEn;
    public final int vertexCount;
    public final float[] restPos;     // 3 * vertexCount (MMD space)
    public final float[] restNorm;    // 3 * vertexCount
    public final float[] uv;          // 2 * vertexCount
    public final int[] boneIdx;       // 4 * vertexCount
    public final float[] boneWt;      // 4 * vertexCount
    public final int[] indices;
    public final List<String> texturePaths;
    public final List<Material> materials;
    public final List<Bone> bones;
    public final Map<String, Integer> boneByName;
    public final float minY, maxY;
    public final float autoScale;     // Scales model cleanly to ~1.84 MC blocks tall
    public final boolean[] rightArmVertMask;
    public final int rightArmAnchorBone;

    private PmxModel(String nameJp, String nameEn, int vertexCount,
                     float[] restPos, float[] restNorm, float[] uv,
                     int[] boneIdx, float[] boneWt, int[] indices,
                     List<String> texturePaths, List<Material> materials, List<Bone> bones,
                     float minY, float maxY) {
        this.nameJp = nameJp;
        this.nameEn = nameEn;
        this.vertexCount = vertexCount;
        this.restPos = restPos;
        this.restNorm = restNorm;
        this.uv = uv;
        this.boneIdx = boneIdx;
        this.boneWt = boneWt;
        this.indices = indices;
        this.texturePaths = Collections.unmodifiableList(texturePaths);
        this.materials = Collections.unmodifiableList(materials);
        this.bones = Collections.unmodifiableList(bones);

        Map<String, Integer> bmap = new HashMap<>(bones.size() * 2);
        for (Bone b : bones) {
            if (b.nameJp != null && !b.nameJp.isEmpty()) bmap.putIfAbsent(b.nameJp, b.index);
            if (b.nameEn != null && !b.nameEn.isEmpty()) {
                bmap.putIfAbsent(b.nameEn, b.index);
                bmap.putIfAbsent(b.nameEn.toLowerCase(Locale.ROOT), b.index);
            }
        }
        this.boneByName = Collections.unmodifiableMap(bmap);
        this.minY = minY;
        this.maxY = maxY;
        float h = Math.max(0.5f, maxY - minY);
        this.autoScale = 1.84f / h;

        int armRoot = findBoneIndex("右腕", "upperArm_R", "right arm", "右ひじ", "lowerArm_R");
        this.rightArmAnchorBone = armRoot;
        this.rightArmVertMask = buildRightArmMask(armRoot, bones, vertexCount, boneIdx, boneWt);
    }

    public int findBoneIndex(String... names) {
        if (names == null) return -1;
        for (String n : names) {
            if (n == null) continue;
            Integer idx = boneByName.get(n);
            if (idx != null) return idx;
            idx = boneByName.get(n.toLowerCase(Locale.ROOT));
            if (idx != null) return idx;
        }
        return -1;
    }

    public String displayName(String fallback) {
        if (nameEn != null && !nameEn.trim().isEmpty()) return nameEn.trim();
        if (nameJp != null && !nameJp.trim().isEmpty()) return nameJp.trim();
        return fallback;
    }

    private static boolean[] buildRightArmMask(int armRoot, List<Bone> bones, int vCount, int[] bIdx, float[] bWt) {
        boolean[] mask = new boolean[vCount];
        if (armRoot < 0 || armRoot >= bones.size()) return mask;
        boolean[] isArmBone = new boolean[bones.size()];
        isArmBone[armRoot] = true;
        // Propagate down bone hierarchy (also capture append-parent followers of arm bones)
        boolean changed = true;
        int guard = 0;
        while (changed && guard++ < 16) {
            changed = false;
            for (Bone b : bones) {
                if (isArmBone[b.index]) continue;
                if ((b.parentIndex >= 0 && b.parentIndex < bones.size() && isArmBone[b.parentIndex])
                        || (b.appendParent >= 0 && b.appendParent < bones.size() && isArmBone[b.appendParent])) {
                    isArmBone[b.index] = true;
                    changed = true;
                }
            }
        }
        for (int v = 0; v < vCount; v++) {
            float armWeight = 0f;
            int base = v * 4;
            for (int k = 0; k < 4; k++) {
                int bi = bIdx[base + k];
                if (bi >= 0 && bi < isArmBone.length && isArmBone[bi]) {
                    armWeight += bWt[base + k];
                }
            }
            if (armWeight >= 0.45f) {
                mask[v] = true;
            }
        }
        return mask;
    }

    public static PmxModel parse(byte[] data) {
        if (data == null || data.length < 24) return null;
        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (buf.get() != 'P' || buf.get() != 'M' || buf.get() != 'X' || buf.get() != ' ') {
            return null;
        }
        float version = buf.getFloat();
        if (version < 1.99f || version > 2.2f) return null;

        int gCount = buf.get() & 0xFF;
        if (gCount < 8 || buf.remaining() < gCount) return null;
        byte[] g = new byte[gCount];
        buf.get(g);
        boolean utf8 = (g[0] != 0);
        int addVec4 = g[1] & 0xFF;
        int vIdxSz = g[2] & 0xFF;
        int tIdxSz = g[3] & 0xFF;
        int mIdxSz = g[4] & 0xFF;
        int bIdxSz = g[5] & 0xFF;

        String nameJp = readText(buf, utf8);
        String nameEn = readText(buf, utf8);
        readText(buf, utf8); // comment JP
        readText(buf, utf8); // comment EN

        int vCount = buf.getInt();
        if (vCount <= 0 || vCount > 500_000) return null;

        float[] pos = new float[vCount * 3];
        float[] norm = new float[vCount * 3];
        float[] uv = new float[vCount * 2];
        int[] boneIdx = new int[vCount * 4];
        float[] boneWt = new float[vCount * 4];
        float minY = Float.POSITIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;

        for (int i = 0; i < vCount; i++) {
            float x = buf.getFloat();
            float y = buf.getFloat();
            float z = buf.getFloat();
            pos[i * 3] = x;
            pos[i * 3 + 1] = y;
            pos[i * 3 + 2] = z;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;

            norm[i * 3] = buf.getFloat();
            norm[i * 3 + 1] = buf.getFloat();
            norm[i * 3 + 2] = buf.getFloat();

            uv[i * 2] = buf.getFloat();
            uv[i * 2 + 1] = buf.getFloat();

            if (addVec4 > 0) {
                buf.position(buf.position() + addVec4 * 16);
            }

            int wt = buf.get() & 0xFF;
            int b = i * 4;
            boneIdx[b] = boneIdx[b + 1] = boneIdx[b + 2] = boneIdx[b + 3] = -1;
            if (wt == 0) { // BDEF1
                boneIdx[b] = readSignedIdx(buf, bIdxSz);
                boneWt[b] = 1.0f;
            } else if (wt == 1) { // BDEF2
                boneIdx[b] = readSignedIdx(buf, bIdxSz);
                boneIdx[b + 1] = readSignedIdx(buf, bIdxSz);
                float w0 = buf.getFloat();
                boneWt[b] = w0;
                boneWt[b + 1] = 1.0f - w0;
            } else if (wt == 2 || wt == 4) { // BDEF4 / QDEF
                boneIdx[b] = readSignedIdx(buf, bIdxSz);
                boneIdx[b + 1] = readSignedIdx(buf, bIdxSz);
                boneIdx[b + 2] = readSignedIdx(buf, bIdxSz);
                boneIdx[b + 3] = readSignedIdx(buf, bIdxSz);
                float w0 = buf.getFloat();
                float w1 = buf.getFloat();
                float w2 = buf.getFloat();
                float w3 = buf.getFloat();
                float sum = w0 + w1 + w2 + w3;
                if (sum > 1e-5f) {
                    float inv = 1.0f / sum;
                    w0 *= inv; w1 *= inv; w2 *= inv; w3 *= inv;
                } else {
                    w0 = 1.0f; w1 = w2 = w3 = 0f;
                }
                boneWt[b] = w0; boneWt[b + 1] = w1; boneWt[b + 2] = w2; boneWt[b + 3] = w3;
            } else if (wt == 3) { // SDEF (evaluate cleanly as BDEF2 LBS)
                boneIdx[b] = readSignedIdx(buf, bIdxSz);
                boneIdx[b + 1] = readSignedIdx(buf, bIdxSz);
                float w0 = buf.getFloat();
                boneWt[b] = w0;
                boneWt[b + 1] = 1.0f - w0;
                buf.position(buf.position() + 36); // C, R0, R1 vec3s
            } else {
                return null;
            }
            buf.getFloat(); // edge scale
        }

        int idxCount = buf.getInt();
        if (idxCount <= 0 || idxCount > 3_000_000) return null;
        int[] indices = new int[idxCount];
        for (int i = 0; i < idxCount; i++) {
            indices[i] = readUnsignedIdx(buf, vIdxSz);
        }

        int texCount = buf.getInt();
        List<String> texPaths = new ArrayList<>(Math.max(0, texCount));
        for (int i = 0; i < texCount; i++) {
            texPaths.add(readText(buf, utf8).replace('\\', '/'));
        }

        int matCount = buf.getInt();
        List<Material> materials = new ArrayList<>(Math.max(0, matCount));
        int cursor = 0;
        for (int i = 0; i < matCount; i++) {
            String mn = readText(buf, utf8);
            String mne = readText(buf, utf8);
            float dr = buf.getFloat(), dg = buf.getFloat(), db = buf.getFloat(), da = buf.getFloat();
            buf.position(buf.position() + 16); // specular rgb + power
            float ar = buf.getFloat(), ag = buf.getFloat(), ab = buf.getFloat();
            int flags = buf.get() & 0xFF;
            buf.position(buf.position() + 20); // edge rgba + size
            int ti = readSignedIdx(buf, tIdxSz);
            readSignedIdx(buf, tIdxSz); // sphere tex index
            buf.get(); // sphere mode
            int toonFlag = buf.get() & 0xFF;
            if (toonFlag == 0) readSignedIdx(buf, tIdxSz);
            else buf.get();
            readText(buf, utf8); // memo
            int faceIndices = buf.getInt();
            boolean hide = shouldHideOverlayMaterial(mn, mne, da);
            materials.add(new Material(mn, mne, dr, dg, db, da, ar, ag, ab,
                    (flags & 0x01) != 0, ti, cursor, faceIndices, hide));
            cursor += faceIndices;
        }

        int boneCount = buf.getInt();
        List<Bone> bones = new ArrayList<>(Math.max(0, boneCount));
        for (int i = 0; i < boneCount; i++) {
            String bn = readText(buf, utf8);
            String bne = readText(buf, utf8);
            float bx = buf.getFloat(), by = buf.getFloat(), bz = buf.getFloat();
            int parent = readSignedIdx(buf, bIdxSz);
            buf.getInt(); // deform layer
            int bf = buf.getShort() & 0xFFFF;
            if ((bf & 0x0001) != 0) readSignedIdx(buf, bIdxSz);
            else buf.position(buf.position() + 12);

            int appendParent = -1;
            float appendRatio = 0f;
            boolean inheritRot = (bf & 0x0100) != 0;
            boolean inheritMove = (bf & 0x0200) != 0;
            if (inheritRot || inheritMove) {
                appendParent = readSignedIdx(buf, bIdxSz);
                appendRatio = buf.getFloat();
            }
            if ((bf & 0x0400) != 0) buf.position(buf.position() + 12); // fixed axis
            if ((bf & 0x0800) != 0) buf.position(buf.position() + 24); // local axes
            if ((bf & 0x2000) != 0) buf.getInt(); // external parent key
            if ((bf & 0x0020) != 0) { // IK block
                readSignedIdx(buf, bIdxSz);
                buf.getInt();
                buf.getFloat();
                int linkCount = buf.getInt();
                for (int l = 0; l < linkCount; l++) {
                    readSignedIdx(buf, bIdxSz);
                    if (buf.get() != 0) buf.position(buf.position() + 24);
                }
            }
            bones.add(new Bone(i, bn, bne, bx, by, bz, parent, bf, appendParent, appendRatio, inheritRot, inheritMove));
        }

        if (!Float.isFinite(minY)) minY = 0f;
        if (!Float.isFinite(maxY)) maxY = 20f;
        return new PmxModel(nameJp, nameEn, vCount, pos, norm, uv, boneIdx, boneWt, indices,
                texPaths, materials, bones, minY, maxY);
    }

    private static boolean shouldHideOverlayMaterial(String jp, String en, float alpha) {
        if (alpha <= 0.01f) return true;
        String s = ((jp == null ? "" : jp) + " " + (en == null ? "" : en)).toLowerCase(Locale.ROOT);
        // Common MMD facial effect / morph-only overlay layers (blush, pale/shock, sweat, shadow plane)
        return s.contains("青ざめ") || s.contains("照れ") || s.contains("涙") || s.contains("汗")
                || s.contains("blush") || s.contains("pale") || s.contains("shock") || s.contains("tears")
                || s.contains("フェイシャル") || s.contains("shadowplane");
    }

    private static String readText(ByteBuffer buf, boolean utf8) {
        int len = buf.getInt();
        if (len <= 0 || len > buf.remaining()) return "";
        byte[] bytes = new byte[len];
        buf.get(bytes);
        return new String(bytes, utf8 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16LE);
    }

    private static int readSignedIdx(ByteBuffer buf, int sz) {
        if (sz == 1) return buf.get();
        if (sz == 2) return buf.getShort();
        return buf.getInt();
    }

    private static int readUnsignedIdx(ByteBuffer buf, int sz) {
        if (sz == 1) return buf.get() & 0xFF;
        if (sz == 2) return buf.getShort() & 0xFFFF;
        return buf.getInt();
    }
}
