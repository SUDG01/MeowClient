param(
    [string]$ScratchDir = "C:\Users\SUX1NG\.gemini\antigravity\brain\9ab3e2b1-aafa-46f3-acd3-b2f904360b7c\scratch",
    [string]$WorkspaceDir = "f:\MeowClient\MeowClient-Reborn"
)

$ErrorActionPreference = "Stop"

$csharp = @'
using System;
using System.Collections;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Web.Script.Serialization;

public static class KarambitBaker
{
    private static Dictionary<string, object> LoadJson(string path)
    {
        var ser = new JavaScriptSerializer();
        ser.MaxJsonLength = int.MaxValue;
        return ser.Deserialize<Dictionary<string, object>>(File.ReadAllText(path));
    }

    private static int AsInt(object o) { return Convert.ToInt32(o); }
    private static float AsFloat(object o) { return Convert.ToSingle(o); }

    private static IList AsList(object o) { return (IList)o; }

    private static float[] ReadAccessorFloats(Dictionary<string, object> gltf, byte[] bin, int accIdx, out int count, out int comps)
    {
        var accs = AsList(gltf["accessors"]);
        var bvs = AsList(gltf["bufferViews"]);
        var acc = (Dictionary<string, object>)accs[accIdx];
        var bv = (Dictionary<string, object>)bvs[AsInt(acc["bufferView"])];
        count = AsInt(acc["count"]);
        string t = (string)acc["type"];
        comps = (t == "SCALAR") ? 1 : (t == "VEC2" ? 2 : (t == "VEC3" ? 3 : (t == "VEC4" ? 4 : 16)));
        int offset = (bv.ContainsKey("byteOffset") ? AsInt(bv["byteOffset"]) : 0)
                   + (acc.ContainsKey("byteOffset") ? AsInt(acc["byteOffset"]) : 0);
        int stride = bv.ContainsKey("byteStride") ? AsInt(bv["byteStride"]) : comps * 4;
        float[] res = new float[count * comps];
        for (int i = 0; i < count; i++)
        {
            int row = offset + i * stride;
            for (int c = 0; c < comps; c++)
                res[i * comps + c] = BitConverter.ToSingle(bin, row + c * 4);
        }
        return res;
    }

    private static ushort[] ReadAccessorUShorts(Dictionary<string, object> gltf, byte[] bin, int accIdx)
    {
        var accs = AsList(gltf["accessors"]);
        var bvs = AsList(gltf["bufferViews"]);
        var acc = (Dictionary<string, object>)accs[accIdx];
        var bv = (Dictionary<string, object>)bvs[AsInt(acc["bufferView"])];
        int count = AsInt(acc["count"]);
        int compType = AsInt(acc["componentType"]);
        int offset = (bv.ContainsKey("byteOffset") ? AsInt(bv["byteOffset"]) : 0)
                   + (acc.ContainsKey("byteOffset") ? AsInt(acc["byteOffset"]) : 0);
        ushort[] res = new ushort[count];
        for (int i = 0; i < count; i++)
        {
            if (compType == 5123) // UNSIGNED_SHORT
                res[i] = BitConverter.ToUInt16(bin, offset + i * 2);
            else if (compType == 5125) // UNSIGNED_INT
                res[i] = (ushort)BitConverter.ToUInt32(bin, offset + i * 4);
            else
                res[i] = bin[offset + i];
        }
        return res;
    }

    private static void QuatRotate(float qx, float qy, float qz, float qw, float vx, float vy, float vz,
                                   out float ox, out float oy, out float oz)
    {
        float tx = 2f * (qy * vz - qz * vy);
        float ty = 2f * (qz * vx - qx * vz);
        float tz = 2f * (qx * vy - qy * vx);
        ox = vx + qw * tx + (qy * tz - qz * ty);
        oy = vy + qw * ty + (qz * tx - qx * tz);
        oz = vz + qw * tz + (qx * ty - qy * tx);
    }

    private struct TRS
    {
        public float tx, ty, tz, qx, qy, qz, qw;
    }

    private static TRS MulTRS(TRS a, TRS b)
    {
        float qx = a.qw * b.qx + a.qx * b.qw + a.qy * b.qz - a.qz * b.qy;
        float qy = a.qw * b.qy - a.qx * b.qz + a.qy * b.qw + a.qz * b.qx;
        float qz = a.qw * b.qz + a.qx * b.qy - a.qy * b.qx + a.qz * b.qw;
        float qw = a.qw * b.qw - a.qx * b.qx - a.qy * b.qy - a.qz * b.qz;
        float ql = (float)Math.Sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        if (ql > 1e-6f) { qx /= ql; qy /= ql; qz /= ql; qw /= ql; }
        float ox, oy, oz;
        QuatRotate(a.qx, a.qy, a.qz, a.qw, b.tx, b.ty, b.tz, out ox, out oy, out oz);
        return new TRS { tx = ox + a.tx, ty = oy + a.ty, tz = oz + a.tz, qx = qx, qy = qy, qz = qz, qw = qw };
    }

    private static void SampleTrackAt(float[] times, float[] vals, int comps, float t, float[] dst)
    {
        int n = times.Length;
        if (n == 0) { for (int c = 0; c < comps; c++) dst[c] = (comps == 4 && c == 3) ? 1f : 0f; return; }
        if (n == 1 || t <= times[0]) { for (int c = 0; c < comps; c++) dst[c] = vals[c]; return; }
        if (t >= times[n - 1]) { int b = (n - 1) * comps; for (int c = 0; c < comps; c++) dst[c] = vals[b + c]; return; }
        int i = 0;
        while (i < n - 2 && t > times[i + 1]) i++;
        float dt = times[i + 1] - times[i];
        float f = dt > 1e-6f ? (t - times[i]) / dt : 0f;
        if (comps == 3)
        {
            int a = i * 3, b = (i + 1) * 3;
            dst[0] = vals[a] + (vals[b] - vals[a]) * f;
            dst[1] = vals[a + 1] + (vals[b + 1] - vals[a + 1]) * f;
            dst[2] = vals[a + 2] + (vals[b + 2] - vals[a + 2]) * f;
        }
        else
        {
            int a = i * 4, b = (i + 1) * 4;
            float ax = vals[a], ay = vals[a + 1], az = vals[a + 2], aw = vals[a + 3];
            float bx = vals[b], by = vals[b + 1], bz = vals[b + 2], bw = vals[b + 3];
            float dot = ax * bx + ay * by + az * bz + aw * bw;
            if (dot < 0f) { bx = -bx; by = -by; bz = -bz; bw = -bw; dot = -dot; }
            float s0, s1;
            if (dot > 0.9995f) { s0 = 1f - f; s1 = f; }
            else
            {
                double om = Math.Acos(Math.Min(1.0, dot));
                double so = Math.Sin(om);
                s0 = (float)(Math.Sin((1.0 - f) * om) / so);
                s1 = (float)(Math.Sin(f * om) / so);
            }
            dst[0] = s0 * ax + s1 * bx; dst[1] = s0 * ay + s1 * by;
            dst[2] = s0 * az + s1 * bz; dst[3] = s0 * aw + s1 * bw;
            float ql = (float)Math.Sqrt(dst[0]*dst[0] + dst[1]*dst[1] + dst[2]*dst[2] + dst[3]*dst[3]);
            if (ql > 1e-6f) { dst[0] /= ql; dst[1] /= ql; dst[2] /= ql; dst[3] /= ql; }
        }
    }

    // Builds a right-handed unit quaternion from 3 orthonormal column vectors (c0, c1, c2)
    private static void BasisToQuat(
        float m00, float m10, float m20,
        float m01, float m11, float m21,
        float m02, float m12, float m22,
        out float qx, out float qy, out float qz, out float qw)
    {
        float tr = m00 + m11 + m22;
        if (tr > 0f)
        {
            float s = (float)Math.Sqrt(tr + 1.0f) * 2f;
            qw = 0.25f * s;
            qx = (m21 - m12) / s;
            qy = (m02 - m20) / s;
            qz = (m10 - m01) / s;
        }
        else if (m00 > m11 && m00 > m22)
        {
            float s = (float)Math.Sqrt(1.0f + m00 - m11 - m22) * 2f;
            qw = (m21 - m12) / s;
            qx = 0.25f * s;
            qy = (m01 + m10) / s;
            qz = (m02 + m20) / s;
        }
        else if (m11 > m22)
        {
            float s = (float)Math.Sqrt(1.0f + m11 - m00 - m22) * 2f;
            qw = (m02 - m20) / s;
            qx = (m01 + m10) / s;
            qy = 0.25f * s;
            qz = (m12 + m21) / s;
        }
        else
        {
            float s = (float)Math.Sqrt(1.0f + m22 - m00 - m11) * 2f;
            qw = (m10 - m01) / s;
            qx = (m02 + m20) / s;
            qy = (m12 + m21) / s;
            qz = 0.25f * s;
        }
        float ql = (float)Math.Sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        if (ql > 1e-6f) { qx /= ql; qy /= ql; qz /= ql; qw /= ql; }
    }

    private static void BuildArmFrameS2(TRS elbow, TRS wrist, TRS palm, float upSignY,
                                        out float px, out float py, out float pz,
                                        out float qx, out float qy, out float qz, out float qw)
    {
        // Anchor fist cleanly between wrist and palm so blocky MC fist grips Karambit handle naturally
        px = wrist.tx + (palm.tx - wrist.tx) * 0.72f;
        py = wrist.ty + (palm.ty - wrist.ty) * 0.72f;
        pz = wrist.tz + (palm.tz - wrist.tz) * 0.72f;

        // Col1 (Y_arm): distal direction from elbow -> fist
        float yx = px - elbow.tx, yy = py - elbow.ty, yz = pz - elbow.tz;
        float yl = (float)Math.Sqrt(yx * yx + yy * yy + yz * yz);
        if (yl < 1e-5f) { yx = 1f; yy = 0f; yz = 0f; } else { yx /= yl; yy /= yl; yz /= yl; }

        // Up/back-of-hand hint from CS2 hand bone local Y axis (positive for right hand, negative for left hand)
        float hx, hy, hz;
        QuatRotate(wrist.qx, wrist.qy, wrist.qz, wrist.qw, 0f, upSignY, 0f, out hx, out hy, out hz);
        // Gram-Schmidt orthogonalize Z_arm against Y_arm
        float dot = hx * yx + hy * yy + hz * yz;
        float zx = hx - dot * yx, zy = hy - dot * yy, zz = hz - dot * yz;
        float zl = (float)Math.Sqrt(zx * zx + zy * zy + zz * zz);
        if (zl < 1e-5f) { zx = 0f; zy = 0f; zz = 1f; } else { zx /= zl; zy /= zl; zz /= zl; }

        // Col0 (X_arm) = Y_arm x Z_arm (right-handed: X x Y = Z, det = +1)
        float xx = yy * zz - yz * zy;
        float xy = yz * zx - yx * zz;
        float xz = yx * zy - yy * zx;
        BasisToQuat(xx, xy, xz, yx, yy, yz, zx, zy, zz, out qx, out qy, out qz, out qw);
    }

    private static void EnforceHemisphere(float[] quats, int count)
    {
        for (int k = 1; k < count; k++)
        {
            int a = (k - 1) * 4, b = k * 4;
            float dot = quats[a]*quats[b] + quats[a+1]*quats[b+1] + quats[a+2]*quats[b+2] + quats[a+3]*quats[b+3];
            if (dot < 0f) { quats[b]=-quats[b]; quats[b+1]=-quats[b+1]; quats[b+2]=-quats[b+2]; quats[b+3]=-quats[b+3]; }
        }
    }

    private static Bitmap ResizeTo(Bitmap src, int size)
    {
        if (src.Width == size && src.Height == size && src.PixelFormat == PixelFormat.Format32bppArgb)
            return (Bitmap)src.Clone();
        var dst = new Bitmap(size, size, PixelFormat.Format32bppArgb);
        using (var g = Graphics.FromImage(dst))
        {
            g.InterpolationMode = InterpolationMode.HighQualityBicubic;
            g.PixelOffsetMode = PixelOffsetMode.HighQuality;
            g.CompositingMode = CompositingMode.SourceCopy;
            g.DrawImage(src, 0, 0, size, size);
        }
        return dst;
    }

    private static byte[] ExtractPixels(Bitmap bmp)
    {
        int w = bmp.Width, h = bmp.Height;
        var data = bmp.LockBits(new Rectangle(0, 0, w, h), ImageLockMode.ReadOnly, PixelFormat.Format32bppArgb);
        byte[] buf = new byte[w * h * 4];
        Marshal.Copy(data.Scan0, buf, 0, buf.Length);
        bmp.UnlockBits(data);
        return buf;
    }

    private static void SavePixels(string outPath, byte[] bgra, int size)
    {
        using (var bmp = new Bitmap(size, size, PixelFormat.Format32bppArgb))
        {
            var data = bmp.LockBits(new Rectangle(0, 0, size, size), ImageLockMode.WriteOnly, PixelFormat.Format32bppArgb);
            Marshal.Copy(bgra, 0, data.Scan0, bgra.Length);
            bmp.UnlockBits(data);
            bmp.Save(outPath, ImageFormat.Png);
        }
    }

    private static float Clamp01(float x) { return x < 0f ? 0f : (x > 1f ? 1f : x); }
    private static byte ToByte(float x) { int v = (int)Math.Round(Clamp01(x) * 255f); return (byte)(v < 0 ? 0 : (v > 255 ? 255 : v)); }

    private static void Lerp3(float t, float r0, float g0, float b0, float r1, float g1, float b1, out float r, out float g, out float b)
    {
        t = Clamp01(t);
        r = r0 + (r1 - r0) * t;
        g = g0 + (g1 - g0) * t;
        b = b0 + (b1 - b0) * t;
    }

    public static void BakeAll(string scratchDir, string workspaceDir)
    {
        string meshDir = Path.Combine(scratchDir, @"karambit_test\weapons\models\knife\knife_karambit");
        string animDir = Path.Combine(scratchDir, @"karambit_anims\animation\anims\viewmodel\knife\knife_karambit");
        string extraDir = Path.Combine(scratchDir, "karambit_extra");
        string outAssetDir = Path.Combine(workspaceDir, @"resources\assets\meowclient\karambit");
        string outSkinDir = Path.Combine(outAssetDir, "skins");
        string outSoundDir = Path.Combine(workspaceDir, @"resources\assets\meowclient\sounds\karambit");

        Directory.CreateDirectory(outAssetDir);
        Directory.CreateDirectory(outSkinDir);
        Directory.CreateDirectory(outSoundDir);

        // 1) Load rough/metal map for both per-vertex metalness & skin compositing
        const int TEX_SIZE = 1024;
        byte[] roughPx, baseColorPx, lorePx, futurePx, blackLamPx, smoke2Px, fadePx, tigerPx;
        using (var b = new Bitmap(Path.Combine(meshDir, "karam_rough_psd_b223c31d.png")))
        using (var r = ResizeTo(b, TEX_SIZE)) roughPx = ExtractPixels(r);
        using (var b = new Bitmap(Path.Combine(meshDir, "karam_color_psd_fd5024ca.png")))
        using (var r = ResizeTo(b, TEX_SIZE)) baseColorPx = ExtractPixels(r);
        using (var b = new Bitmap(Path.Combine(extraDir, @"materials\models\weapons\customization\paints\custom\karam_lore_psd_1f0bc8a6.png")))
        using (var r = ResizeTo(b, TEX_SIZE)) lorePx = ExtractPixels(r);
        using (var b = new Bitmap(Path.Combine(extraDir, @"materials\models\weapons\customization\paints\gunsmith\karam_future_psd_425c99f3.png")))
        using (var r = ResizeTo(b, TEX_SIZE)) futurePx = ExtractPixels(r);
        using (var b = new Bitmap(Path.Combine(extraDir, @"materials\models\weapons\customization\paints\gunsmith\karambit_black_laminate_psd_c1f53dcb.png")))
        using (var r = ResizeTo(b, TEX_SIZE)) blackLamPx = ExtractPixels(r);
        using (var b = new Bitmap(Path.Combine(extraDir, @"materials\models\weapons\customization\paints\anodized_multi\smoke2_psd_ae14981.png")))
        using (var r = ResizeTo(b, TEX_SIZE)) smoke2Px = ExtractPixels(r);
        using (var b = new Bitmap(Path.Combine(extraDir, @"materials\models\weapons\customization\paints\anodized_air\fade_psd_24407e73.png")))
        using (var r = ResizeTo(b, TEX_SIZE)) fadePx = ExtractPixels(r);
        using (var b = new Bitmap(Path.Combine(extraDir, @"materials\models\weapons\customization\paints\anodized_multi\tiger_psd_7dbb6a26.png")))
        using (var r = ResizeTo(b, TEX_SIZE)) tigerPx = ExtractPixels(r);

        // Print channel stats of karam_color & karam_future to confirm opaque RGB ranges
        double avgR = 0, avgG = 0, avgB = 0, avgA = 0, bladeR = 0, handleR = 0;
        int bladeN = 0, handleN = 0;
        for (int i = 0; i < TEX_SIZE * TEX_SIZE; i++)
        {
            int o = i * 4;
            float m = roughPx[o + 1] / 255f; // G channel = metalness!
            avgB += baseColorPx[o]; avgG += baseColorPx[o + 1]; avgR += baseColorPx[o + 2]; avgA += baseColorPx[o + 3];
            if (m > 0.5f) { bladeR += baseColorPx[o + 2]; bladeN++; }
            else { handleR += baseColorPx[o + 2]; handleN++; }
        }
        int totalPx = TEX_SIZE * TEX_SIZE;
        Console.WriteLine(string.Format("karam_color stats: avgRGB=({0:F1},{1:F1},{2:F1}) avgA={3:F1} bladeAvgR={4:F1} handleAvgR={5:F1}",
            avgR / totalPx, avgG / totalPx, avgB / totalPx, avgA / totalPx, bladeR / Math.Max(1, bladeN), handleR / Math.Max(1, handleN)));

        // 2) Bake Karambit 3D mesh -> karambit.mkm
        var meshGltf = LoadJson(Path.Combine(meshDir, "weapon_knife_karambit.gltf"));
        byte[] meshBin = File.ReadAllBytes(Path.Combine(meshDir, "weapon_knife_karambit.bin"));
        var prim = (Dictionary<string, object>)AsList(((Dictionary<string, object>)AsList(meshGltf["meshes"])[0])["primitives"])[0];
        var attrs = (Dictionary<string, object>)prim["attributes"];
        int vCount, cPos, cNorm, cUv;
        float[] posArr = ReadAccessorFloats(meshGltf, meshBin, AsInt(attrs["POSITION"]), out vCount, out cPos);
        float[] normArr = ReadAccessorFloats(meshGltf, meshBin, AsInt(attrs["NORMAL"]), out vCount, out cNorm);
        float[] uvArr = ReadAccessorFloats(meshGltf, meshBin, AsInt(attrs["TEXCOORD_0"]), out vCount, out cUv);
        ushort[] idxArr = ReadAccessorUShorts(meshGltf, meshBin, AsInt(prim["indices"]));

        // Transform mesh vertices into weapon_offset local bone space via IBM[1]:
        // bx = zm, by = xm, bz = ym - 0.0127
        float[] bPos = new float[vCount * 3];
        float[] bNorm = new float[vCount * 3];
        float[] bMetal = new float[vCount];
        int metalVerts = 0;
        float bMinX = 999, bMaxX = -999, bMinY = 999, bMaxY = -999, bMinZ = 999, bMaxZ = -999;

        for (int i = 0; i < vCount; i++)
        {
            float xm = posArr[i * 3], ym = posArr[i * 3 + 1], zm = posArr[i * 3 + 2];
            float bx = zm, by = xm, bz = ym - 0.0127f;
            bPos[i * 3] = bx; bPos[i * 3 + 1] = by; bPos[i * 3 + 2] = bz;
            if (bx < bMinX) bMinX = bx; if (bx > bMaxX) bMaxX = bx;
            if (by < bMinY) bMinY = by; if (by > bMaxY) bMaxY = by;
            if (bz < bMinZ) bMinZ = bz; if (bz > bMaxZ) bMaxZ = bz;

            float nx = normArr[i * 3 + 2], ny = normArr[i * 3], nz = normArr[i * 3 + 1];
            float nl = (float)Math.Sqrt(nx * nx + ny * ny + nz * nz);
            if (nl > 1e-6f) { nx /= nl; ny /= nl; nz /= nl; }
            bNorm[i * 3] = nx; bNorm[i * 3 + 1] = ny; bNorm[i * 3 + 2] = nz;

            float u = uvArr[i * 2], v = uvArr[i * 2 + 1];
            int px = Math.Max(0, Math.Min(TEX_SIZE - 1, (int)(Clamp01(u) * (TEX_SIZE - 1))));
            int py = Math.Max(0, Math.Min(TEX_SIZE - 1, (int)(Clamp01(v) * (TEX_SIZE - 1))));
            float metal = roughPx[(py * TEX_SIZE + px) * 4 + 1] / 255f; // G channel = metalness
            bMetal[i] = metal;
            if (metal > 0.5f) metalVerts++;
        }

        // Check triangle winding vs vertex normals (CCW = positive dot, CW = negative dot)
        int ccwCount = 0, cwCount = 0;
        for (int t = 0; t < idxArr.Length; t += 3)
        {
            int i0 = idxArr[t], i1 = idxArr[t + 1], i2 = idxArr[t + 2];
            float e1x = bPos[i1*3] - bPos[i0*3], e1y = bPos[i1*3+1] - bPos[i0*3+1], e1z = bPos[i1*3+2] - bPos[i0*3+2];
            float e2x = bPos[i2*3] - bPos[i0*3], e2y = bPos[i2*3+1] - bPos[i0*3+1], e2z = bPos[i2*3+2] - bPos[i0*3+2];
            float cx = e1y * e2z - e1z * e2y;
            float cy = e1z * e2x - e1x * e2z;
            float cz = e1x * e2y - e1y * e2x;
            float dot = cx * bNorm[i0*3] + cy * bNorm[i0*3+1] + cz * bNorm[i0*3+2];
            if (dot >= 0f) ccwCount++; else cwCount++;
        }
        Console.WriteLine(string.Format("Mesh winding check: CCW={0}, CW={1} (ratio CCW={2:F1}%)",
            ccwCount, cwCount, 100.0 * ccwCount / Math.Max(1, ccwCount + cwCount)));

        string mkmPath = Path.Combine(outAssetDir, "karambit.mkm");
        using (var bw = new BinaryWriter(File.Create(mkmPath)))
        {
            bw.Write(Encoding.ASCII.GetBytes("MKM1"));
            bw.Write(vCount);
            bw.Write(idxArr.Length);
            for (int i = 0; i < vCount; i++)
            {
                bw.Write(bPos[i * 3]); bw.Write(bPos[i * 3 + 1]); bw.Write(bPos[i * 3 + 2]);
                bw.Write(bNorm[i * 3]); bw.Write(bNorm[i * 3 + 1]); bw.Write(bNorm[i * 3 + 2]);
                bw.Write(uvArr[i * 2]); bw.Write(uvArr[i * 2 + 1]);
                bw.Write(bMetal[i]);
            }
            for (int i = 0; i < idxArr.Length; i++) bw.Write(idxArr[i]);
        }
        Console.WriteLine(string.Format("Wrote karambit.mkm: {0} verts ({1} metallic, {2:F1}%), {3} indices ({4} tris), {5} bytes",
            vCount, metalVerts, 100.0 * metalVerts / vCount, idxArr.Length, idxArr.Length / 3, new FileInfo(mkmPath).Length));
        Console.WriteLine(string.Format("Bone-space AABB: X=[{0:F4},{1:F4}] Y=[{2:F4},{3:F4}] Z=[{4:F4},{5:F4}]",
            bMinX, bMaxX, bMinY, bMaxY, bMinZ, bMaxZ));

        // 3) Bake all 9 authentic CS2 AnimGraph2 animation clips -> karambit_anims.mka
        string[,] clipList = new string[,] {
            { "draw",        "draw_karambit" },
            { "idle1",       "idle1_karambit" },
            { "idle2",       "idle2_karambit" },
            { "inspect",     "lookat01_karambit" },
            { "light_miss1", "light_miss1_karambit" },
            { "light_miss2", "light_miss2_karambit" },
            { "light_hit1",  "light_hit1_karambit" },
            { "light_hit2",  "light_hit2_karambit" },
            { "heavy_hit1",  "heavy_hit1_karambit" }
        };

        string mkaPath = Path.Combine(outAssetDir, "karambit_anims.mka");
        using (var bw = new BinaryWriter(File.Create(mkaPath)))
        {
            bw.Write(Encoding.ASCII.GetBytes("MKA2"));
            bw.Write(clipList.GetLength(0));

            for (int ci = 0; ci < clipList.GetLength(0); ci++)
            {
                string clipName = clipList[ci, 0];
                string fileBase = clipList[ci, 1];
                var ag = LoadJson(Path.Combine(animDir, fileBase + ".gltf"));
                byte[] ab = File.ReadAllBytes(Path.Combine(animDir, fileBase + ".bin"));
                var nodes = AsList(ag["nodes"]);
                int N = nodes.Count;
                int[] parent = new int[N];
                for (int i = 0; i < N; i++) parent[i] = -1;
                TRS[] rest = new TRS[N];
                int wpnIdx = -1, offIdx = -1;
                int elbowR = -1, wristR = -1, palmR = -1;
                int elbowL = -1, wristL = -1, palmL = -1;

                for (int ni = 0; ni < N; ni++)
                {
                    var nd = (Dictionary<string, object>)nodes[ni];
                    rest[ni] = new TRS { qw = 1f };
                    if (nd.ContainsKey("translation")) { var a = AsList(nd["translation"]); rest[ni].tx = AsFloat(a[0]); rest[ni].ty = AsFloat(a[1]); rest[ni].tz = AsFloat(a[2]); }
                    if (nd.ContainsKey("rotation")) { var a = AsList(nd["rotation"]); rest[ni].qx = AsFloat(a[0]); rest[ni].qy = AsFloat(a[1]); rest[ni].qz = AsFloat(a[2]); rest[ni].qw = AsFloat(a[3]); }
                    if (nd.ContainsKey("children")) foreach (var c in AsList(nd["children"])) parent[AsInt(c)] = ni;
                    string nm = nd.ContainsKey("name") ? (string)nd["name"] : "";
                    if (nm == "wpn") wpnIdx = ni;
                    else if (nm == "weapon_offset") offIdx = ni;
                    else if (nm == "arm_lower_R") elbowR = ni;
                    else if (nm == "hand_R") wristR = ni;
                    else if (nm == "attachHand_R") palmR = ni;
                    else if (nm == "arm_lower_L") elbowL = ni;
                    else if (nm == "hand_L") wristL = ni;
                    else if (nm == "attachHand_L") palmL = ni;
                }
                if (wpnIdx < 0 || offIdx < 0 || elbowR < 0 || wristR < 0 || palmR < 0 || elbowL < 0 || wristL < 0 || palmL < 0)
                    throw new Exception("Missing required arm/weapon bone in " + fileBase);

                var anim0 = (Dictionary<string, object>)AsList(ag["animations"])[0];
                var samplers = AsList(anim0["samplers"]);
                var channels = AsList(anim0["channels"]);

                float[] wpnPt = new float[] { 0f }, wpnPv = new float[] { 0.4889f, -0.1059f, -0.124f };
                float[] wpnRt = new float[] { 0f }, wpnRv = new float[] { 0f, 0f, 0f, 1f };
                float[] offPt = new float[] { 0f }, offPv = new float[] { 0f, 0f, 0f };
                float[] offRt = new float[] { 0f }, offRv = new float[] { 0f, 0f, 0f, 1f };

                // Cache all channels for full FK arm-chain evaluation
                var posChTimes = new Dictionary<int, float[]>();
                var posChVals = new Dictionary<int, float[]>();
                var rotChTimes = new Dictionary<int, float[]>();
                var rotChVals = new Dictionary<int, float[]>();

                float duration = 0f;
                foreach (Dictionary<string, object> ch in channels)
                {
                    var tgt = (Dictionary<string, object>)ch["target"];
                    int tn = AsInt(tgt["node"]);
                    string path = (string)tgt["path"];
                    var smp = (Dictionary<string, object>)samplers[AsInt(ch["sampler"])];
                    int cntIn, cIn, cntOut, cOut;
                    float[] times = ReadAccessorFloats(ag, ab, AsInt(smp["input"]), out cntIn, out cIn);
                    float[] vals = ReadAccessorFloats(ag, ab, AsInt(smp["output"]), out cntOut, out cOut);
                    if (times.Length > 0 && times[times.Length - 1] > duration) duration = times[times.Length - 1];
                    if (path == "translation") { posChTimes[tn] = times; posChVals[tn] = vals; }
                    else if (path == "rotation") { rotChTimes[tn] = times; rotChVals[tn] = vals; }
                    if (tn == wpnIdx && path == "translation") { wpnPt = times; wpnPv = vals; }
                    else if (tn == wpnIdx && path == "rotation") { wpnRt = times; wpnRv = vals; }
                    else if (tn == offIdx && path == "translation") { offPt = times; offPv = vals; }
                    else if (tn == offIdx && path == "rotation") { offRt = times; offRv = vals; }
                }

                EnforceHemisphere(wpnRv, wpnRt.Length);
                EnforceHemisphere(offRv, offRt.Length);

                // Sample full CS2 FK arm chains (armUpperShoulder -> arm_lower -> hand -> attachHand) at 30 fps
                int armSamples = Math.Max(2, (int)Math.Ceiling(duration * 30.0f) + 1);
                float[] armTimes = new float[armSamples];
                float[] armRPos = new float[armSamples * 3];
                float[] armRRot = new float[armSamples * 4];
                float[] armLPos = new float[armSamples * 3];
                float[] armLRot = new float[armSamples * 4];
                float[] tmp3 = new float[3], tmp4 = new float[4];

                for (int si = 0; si < armSamples; si++)
                {
                    float t = (armSamples == 1) ? 0f : (duration * si / (float)(armSamples - 1));
                    armTimes[si] = t;
                    TRS[] loc = (TRS[])rest.Clone();
                    foreach (var kv in posChTimes)
                    {
                        SampleTrackAt(kv.Value, posChVals[kv.Key], 3, t, tmp3);
                        loc[kv.Key].tx = tmp3[0]; loc[kv.Key].ty = tmp3[1]; loc[kv.Key].tz = tmp3[2];
                    }
                    foreach (var kv in rotChTimes)
                    {
                        SampleTrackAt(kv.Value, rotChVals[kv.Key], 4, t, tmp4);
                        loc[kv.Key].qx = tmp4[0]; loc[kv.Key].qy = tmp4[1]; loc[kv.Key].qz = tmp4[2]; loc[kv.Key].qw = tmp4[3];
                    }
                    Func<int, TRS> evalWorld = null;
                    evalWorld = (idx) => idx <= 1 ? new TRS { qw = 1f } : MulTRS(evalWorld(parent[idx]), loc[idx]);

                    float px, py, pz, qx, qy, qz, qw;
                    BuildArmFrameS2(evalWorld(elbowR), evalWorld(wristR), evalWorld(palmR), +1f,
                        out px, out py, out pz, out qx, out qy, out qz, out qw);
                    armRPos[si * 3] = px; armRPos[si * 3 + 1] = py; armRPos[si * 3 + 2] = pz;
                    armRRot[si * 4] = qx; armRRot[si * 4 + 1] = qy; armRRot[si * 4 + 2] = qz; armRRot[si * 4 + 3] = qw;

                    BuildArmFrameS2(evalWorld(elbowL), evalWorld(wristL), evalWorld(palmL), -1f,
                        out px, out py, out pz, out qx, out qy, out qz, out qw);
                    armLPos[si * 3] = px; armLPos[si * 3 + 1] = py; armLPos[si * 3 + 2] = pz;
                    armLRot[si * 4] = qx; armLRot[si * 4 + 1] = qy; armLRot[si * 4 + 2] = qz; armLRot[si * 4 + 3] = qw;
                }
                EnforceHemisphere(armRRot, armSamples);
                EnforceHemisphere(armLRot, armSamples);

                byte[] nameBytes = Encoding.UTF8.GetBytes(clipName);
                bw.Write((ushort)nameBytes.Length);
                bw.Write(nameBytes);
                bw.Write(duration);
                WriteTrack(bw, wpnPt, wpnPv, 3);
                WriteTrack(bw, wpnRt, wpnRv, 4);
                WriteTrack(bw, offPt, offPv, 3);
                WriteTrack(bw, offRt, offRv, 4);
                WriteTrack(bw, armTimes, armRPos, 3);
                WriteTrack(bw, armTimes, armRRot, 4);
                WriteTrack(bw, armTimes, armLPos, 3);
                WriteTrack(bw, armTimes, armLRot, 4);

                Console.WriteLine(string.Format("  clip '{0}': dur={1:F3}s wpn(P={2},R={3}) off(P={4},R={5}) arms={6}f",
                    clipName, duration, wpnPt.Length, wpnRt.Length, offPt.Length, offRt.Length, armSamples));

                // Verify idle1 frame 0 Minecraft view-space AABB!
                if (clipName == "idle1")
                {
                    float minX = 999, maxX = -999, minY = 999, maxY = -999, minZ = 999, maxZ = -999;
                    for (int i = 0; i < vCount; i++)
                    {
                        float ox, oy, oz;
                        QuatRotate(offRv[0], offRv[1], offRv[2], offRv[3], bPos[i*3], bPos[i*3+1], bPos[i*3+2], out ox, out oy, out oz);
                        ox += offPv[0]; oy += offPv[1]; oz += offPv[2];
                        float sx, sy, sz;
                        QuatRotate(wpnRv[0], wpnRv[1], wpnRv[2], wpnRv[3], ox, oy, oz, out sx, out sy, out sz);
                        sx += wpnPv[0]; sy += wpnPv[1]; sz += wpnPv[2];
                        // S2 -> MC view space: X_mc = -Y_s2, Y_mc = +Z_s2, Z_mc = -X_s2
                        float mx = -sy, my = sz, mz = -sx;
                        if (mx < minX) minX = mx; if (mx > maxX) maxX = mx;
                        if (my < minY) minY = my; if (my > maxY) maxY = my;
                        if (mz < minZ) minZ = mz; if (mz > maxZ) maxZ = mz;
                    }
                    Console.WriteLine(string.Format("  [VERIFY idle1 MC view-space AABB]: X=[{0:F3},{1:F3}] (+Right) Y=[{2:F3},{3:F3}] (+Up) Z=[{4:F3},{5:F3}] (-Fwd)",
                        minX, maxX, minY, maxY, minZ, maxZ));
                    // Compute 70 deg vertical FOV (16:9) screen NDC projection
                    float tanHalf = (float)Math.Tan(35.0 * Math.PI / 180.0);
                    float aspect = 16f / 9f;
                    float midZ = -(minZ + maxZ) * 0.5f;
                    float ndcX0 = minX / (midZ * tanHalf * aspect);
                    float ndcX1 = maxX / (midZ * tanHalf * aspect);
                    float ndcY0 = minY / (midZ * tanHalf);
                    float ndcY1 = maxY / (midZ * tanHalf);
                    Console.WriteLine(string.Format("  [VERIFY idle1 70deg-FOV NDC]: X=[{0:F2},{1:F2}] Y=[{2:F2},{3:F2}] (screen is [-1,+1])",
                        ndcX0, ndcX1, ndcY0, ndcY1));
                }
            }
        }
        Console.WriteLine("Wrote karambit_anims.mka: " + new FileInfo(mkaPath).Length + " bytes");

        // 4) Bake 9 crisp 1024x1024 opaque CS2 Karambit skins!
        // Helper: realistic dark gunmetal/matte tactical grip derived from karam_color + karam_rough
        byte[] vanillaOut = new byte[totalPx * 4];
        byte[] loreOut = new byte[totalPx * 4];
        byte[] autoOut = new byte[totalPx * 4];
        byte[] blackLamOut = new byte[totalPx * 4];
        byte[] rubyOut = new byte[totalPx * 4];
        byte[] sapphOut = new byte[totalPx * 4];
        byte[] emeraldOut = new byte[totalPx * 4];
        byte[] fadeOut = new byte[totalPx * 4];
        byte[] tigerOut = new byte[totalPx * 4];

        // Compute blade bounding box in UV space for clean Fade / Tiger Tooth directionality
        // Notice in the karambit UV layout:
        //   - Top-left blade (side A): u in [0.01..0.64], v in [0.05..0.35], base near u=0.05, tip near u=0.63
        //   - Bottom-right blade (side B): u in [0.74..0.98], v in [0.39..0.99], base near v=0.98, tip near v=0.39
        //   - Finger ring & spine: top-right u in [0.55..0.90], v in [0.02..0.41]
        for (int y = 0; y < TEX_SIZE; y++)
        {
            float v = y / (float)(TEX_SIZE - 1);
            for (int x = 0; x < TEX_SIZE; x++)
            {
                float u = x / (float)(TEX_SIZE - 1);
                int o = (y * TEX_SIZE + x) * 4;

                float rough = roughPx[o + 2] / 255f;   // R channel (clean knurled grip & blade bevel!)
                float metal = roughPx[o + 1] / 255f;   // G channel (1.0 on blade & ring, 0.0 on handle!)
                float bB = baseColorPx[o] / 255f;
                float bG = baseColorPx[o + 1] / 255f;
                float bR = baseColorPx[o + 2] / 255f;

                // Use karam_lore's crisp zero-noise handle detail (desaturated to sleek tactical obsidian-charcoal!)
                float loreR = lorePx[o + 2] / 255f;
                float loreG = lorePx[o + 1] / 255f;
                float loreB = lorePx[o] / 255f;
                float loreLum = 0.299f * loreR + 0.587f * loreG + 0.114f * loreB;
                float handleBase = Clamp01(0.065f + 0.62f * loreLum * (0.78f + 0.35f * (1f - rough)));
                float gripR = handleBase * 0.96f;
                float gripG = handleBase * 0.98f;
                float gripB = handleBase * 1.03f;

                // Clean brushed-steel detail from karam_color on blade (where alpha/RGB is valid) + karam_rough bevel
                float baseLum = 0.299f * bR + 0.587f * bG + 0.114f * bB;
                float cleanBladeLum = Clamp01(0.48f + 0.38f * baseLum - 0.10f * rough);

                // (A) VANILLA: authentic CS2 dark brushed gunmetal steel blade + crisp matte tactical grip
                {
                    // Suppress BC7 low-alpha black speckles on spine by clamping steel floor using karam_future smoothness
                    float fLum = (futurePx[o + 2] * 0.3f + futurePx[o + 1] * 0.59f + futurePx[o] * 0.11f) / 255f;
                    float steel = Clamp01(Math.Max(baseLum * 1.15f, fLum * 0.52f) + 0.14f - 0.08f * rough);
                    float sr = Clamp01(steel * 0.94f);
                    float sg = Clamp01(steel * 0.98f);
                    float sb = Clamp01(steel * 1.04f);
                    float r = gripR + (sr - gripR) * metal;
                    float g = gripG + (sg - gripG) * metal;
                    float b = gripB + (sb - gripB) * metal;
                    WriteBgra(vanillaOut, o, r, g, b);
                }

                // (B) LORE: official karam_lore (already opaque full-detail gold knotwork + olive-dark grip!)
                {
                    WriteBgra(loreOut, o, Clamp01(loreR * 1.05f), Clamp01(loreG * 1.04f), Clamp01(loreB * 1.02f));
                }

                // (C) AUTOTRONIC: official karam_future crimson blade + titanium mesh cutouts + crisp dark carbon grip
                {
                    float fR = futurePx[o + 2] / 255f;
                    float fG = futurePx[o + 1] / 255f;
                    float fB = futurePx[o] / 255f;
                    float autoBladeR = Clamp01(fR * 1.08f);
                    float autoBladeG = Clamp01(fG * 1.00f);
                    float autoBladeB = Clamp01(fB * 1.00f);
                    float r = gripR + (autoBladeR - gripR) * metal;
                    float g = gripG + (autoBladeG - gripG) * metal;
                    float b = gripB + (autoBladeB - gripB) * metal;
                    WriteBgra(autoOut, o, r, g, b);
                }

                // (D) BLACK LAMINATE: official karambit_black_laminate matte obsidian blade + layered dark wood handle
                {
                    float lR = blackLamPx[o + 2] / 255f;
                    float lG = blackLamPx[o + 1] / 255f;
                    float lB = blackLamPx[o] / 255f;
                    float lamBladeR = Clamp01(lR * 0.62f + 0.04f);
                    float lamBladeG = Clamp01(lG * 0.62f + 0.04f);
                    float lamBladeB = Clamp01(lB * 0.66f + 0.045f);
                    float grain = 0.72f + 0.28f * (float)Math.Sin((u * 30.0 + v * 6.0) * Math.PI);
                    float hR = Clamp01((handleBase * 1.35f + 0.045f) * grain);
                    float hG = Clamp01((handleBase * 1.18f + 0.035f) * grain);
                    float hB = Clamp01((handleBase * 1.08f + 0.030f) * grain);
                    float r = hR + (lamBladeR - hR) * metal;
                    float g = hG + (lamBladeG - hG) * metal;
                    float b = hB + (lamBladeB - hB) * metal;
                    WriteBgra(blackLamOut, o, r, g, b);
                }

                // Sample Valve's real smoke2 Doppler pattern (tiled cleanly for rich gemstone nebula swirl!)
                int sx = (x * 2) % TEX_SIZE, sy = (y * 2) % TEX_SIZE;
                int so = (sy * TEX_SIZE + sx) * 4;
                float swR = smoke2Px[so + 2] / 255f;
                float swG = smoke2Px[so + 1] / 255f;
                float swB = smoke2Px[so] / 255f;
                float swirl = Clamp01(0.45f * swR + 0.35f * swG + 0.20f * swB);
                float swirlContrast = Clamp01((swirl - 0.12f) * 1.55f);
                float detail = Clamp01(0.84f + 0.26f * cleanBladeLum);

                // (E) DOPPLER RUBY (rich glowing CS2 Ruby crimson-cherry gemstone!)
                {
                    float cr, cg, cb;
                    if (swirlContrast < 0.45f)
                        Lerp3(swirlContrast / 0.45f, 0.38f, 0.02f, 0.06f, 0.88f, 0.06f, 0.16f, out cr, out cg, out cb);
                    else
                        Lerp3((swirlContrast - 0.45f) / 0.55f, 0.88f, 0.06f, 0.16f, 1.00f, 0.30f, 0.42f, out cr, out cg, out cb);
                    cr = Clamp01(cr * detail); cg = Clamp01(cg * detail); cb = Clamp01(cb * detail);
                    WriteBgra(rubyOut, o, gripR + (cr - gripR) * metal, gripG + (cg - gripG) * metal, gripB + (cb - gripB) * metal);
                }

                // (F) DOPPLER SAPPHIRE (vivid CS2 Sapphire cobalt-royal gemstone!)
                {
                    float cr, cg, cb;
                    if (swirlContrast < 0.45f)
                        Lerp3(swirlContrast / 0.45f, 0.04f, 0.08f, 0.42f, 0.10f, 0.32f, 0.95f, out cr, out cg, out cb);
                    else
                        Lerp3((swirlContrast - 0.45f) / 0.55f, 0.10f, 0.32f, 0.95f, 0.36f, 0.72f, 1.00f, out cr, out cg, out cb);
                    cr = Clamp01(cr * detail); cg = Clamp01(cg * detail); cb = Clamp01(cb * detail);
                    WriteBgra(sapphOut, o, gripR + (cr - gripR) * metal, gripG + (cg - gripG) * metal, gripB + (cb - gripB) * metal);
                }

                // (G) GAMMA DOPPLER EMERALD (luminous CS2 Gamma Emerald jade-neon gemstone!)
                {
                    float cr, cg, cb;
                    if (swirlContrast < 0.45f)
                        Lerp3(swirlContrast / 0.45f, 0.02f, 0.32f, 0.14f, 0.08f, 0.88f, 0.42f, out cr, out cg, out cb);
                    else
                        Lerp3((swirlContrast - 0.45f) / 0.55f, 0.08f, 0.88f, 0.42f, 0.48f, 1.00f, 0.74f, out cr, out cg, out cb);
                    cr = Clamp01(cr * detail); cg = Clamp01(cg * detail); cb = Clamp01(cb * detail);
                    WriteBgra(emeraldOut, o, gripR + (cr - gripR) * metal, gripG + (cg - gripG) * metal, gripB + (cb - gripB) * metal);
                }

                // (H) FADE (seamless 100% 90/10 CS2 Karambit Fade: Royal Violet -> Magenta -> Rose -> Golden-Yellow!)
                {
                    float t;
                    if (u > 0.72f && v > 0.36f)
                        t = Clamp01((0.97f - v) / 0.59f);                        // Side B blade: bottom base -> top tip
                    else if (u > 0.65f && v >= 0.30f)
                        t = Clamp01(0.95f - (v - 0.30f) * 0.75f);                // Vertical spine tail: smooth gold -> rose
                    else
                        t = Clamp01((u - 0.03f) / 0.62f);                        // Side A blade + top spine + ring: 100% continuous purple->pink->gold!
                    int fx = Math.Max(0, Math.Min(TEX_SIZE - 1, (int)(t * (TEX_SIZE - 1))));
                    int fy = Math.Max(0, Math.Min(TEX_SIZE - 1, (int)(t * (TEX_SIZE - 1))));
                    int fo = (fy * TEX_SIZE + fx) * 4;
                    float vr = fadePx[fo + 2] / 255f, vg = fadePx[fo + 1] / 255f, vb = fadePx[fo] / 255f;
                    float cr, cg, cb;
                    if (t < 0.34f)
                        Lerp3(t / 0.34f, 0.38f, 0.16f, 0.84f, 0.92f, 0.22f, 0.66f, out cr, out cg, out cb);
                    else if (t < 0.70f)
                        Lerp3((t - 0.34f) / 0.36f, 0.92f, 0.22f, 0.66f, 1.00f, 0.50f, 0.36f, out cr, out cg, out cb);
                    else
                        Lerp3((t - 0.70f) / 0.30f, 1.00f, 0.50f, 0.36f, 1.00f, 0.88f, 0.30f, out cr, out cg, out cb);
                    cr = Clamp01((cr * 0.86f + vr * 0.14f) * detail);
                    cg = Clamp01((cg * 0.86f + vg * 0.14f) * detail);
                    cb = Clamp01((cb * 0.86f + vb * 0.14f) * detail);
                    WriteBgra(fadeOut, o, gripR + (cr - gripR) * metal, gripG + (cg - gripG) * metal, gripB + (cb - gripB) * metal);
                }

                // (I) TIGER TOOTH: vibrant 24K anodized gold blade with official CS2 tiger stripes!
                {
                    int tx = (x * 2) % TEX_SIZE, ty = (y * 2) % TEX_SIZE;
                    int to = (ty * TEX_SIZE + tx) * 4;
                    float tg = (tigerPx[to + 2] * 0.4f + tigerPx[to + 1] * 0.4f + tigerPx[to] * 0.2f) / 255f;
                    // Invert/boost so blade is mostly gleaming 24K gold with bold dark bronze-amber tiger stripes
                    float stripe = Clamp01(1.0f - (tg - 0.15f) * 1.45f);
                    float cr, cg, cb;
                    Lerp3(stripe, 0.38f, 0.20f, 0.04f, 1.00f, 0.80f, 0.22f, out cr, out cg, out cb);
                    cr = Clamp01(cr * detail); cg = Clamp01(cg * detail); cb = Clamp01(cb * detail);
                    WriteBgra(tigerOut, o, gripR + (cr - gripR) * metal, gripG + (cg - gripG) * metal, gripB + (cb - gripB) * metal);
                }
            }
        }

        SavePixels(Path.Combine(outSkinDir, "vanilla.png"), vanillaOut, TEX_SIZE);
        SavePixels(Path.Combine(outSkinDir, "lore.png"), loreOut, TEX_SIZE);
        SavePixels(Path.Combine(outSkinDir, "autotronic.png"), autoOut, TEX_SIZE);
        SavePixels(Path.Combine(outSkinDir, "black_laminate.png"), blackLamOut, TEX_SIZE);
        SavePixels(Path.Combine(outSkinDir, "doppler_ruby.png"), rubyOut, TEX_SIZE);
        SavePixels(Path.Combine(outSkinDir, "doppler_sapphire.png"), sapphOut, TEX_SIZE);
        SavePixels(Path.Combine(outSkinDir, "emerald.png"), emeraldOut, TEX_SIZE);
        SavePixels(Path.Combine(outSkinDir, "fade.png"), fadeOut, TEX_SIZE);
        SavePixels(Path.Combine(outSkinDir, "tiger_tooth.png"), tigerOut, TEX_SIZE);
        Console.WriteLine("Baked 9 1024x1024 CS2 Karambit skin PNGs into " + outSkinDir);

        // 5) Copy official CS2 knife WAV audio clips
        string[,] wavs = new string[,] {
            { "knife_deploy1.wav", "deploy.wav" },
            { "knife_slash1.wav",  "slash1.wav" },
            { "knife_slash2.wav",  "slash2.wav" },
            { "knife_hit1.wav",    "hit1.wav" },
            { "knife_hit2.wav",    "hit2.wav" },
            { "knife_stab.wav",    "stab.wav" }
        };
        string srcSoundDir = Path.Combine(extraDir, @"sounds\weapons\knife");
        for (int i = 0; i < wavs.GetLength(0); i++)
        {
            string s = Path.Combine(srcSoundDir, wavs[i, 0]);
            string d = Path.Combine(outSoundDir, wavs[i, 1]);
            File.Copy(s, d, true);
        }
        Console.WriteLine("Copied 6 official CS2 knife WAV clips into " + outSoundDir);
    }

    private static void WriteTrack(BinaryWriter bw, float[] times, float[] vals, int comps)
    {
        bw.Write(times.Length);
        for (int i = 0; i < times.Length; i++) bw.Write(times[i]);
        for (int i = 0; i < times.Length * comps; i++) bw.Write(vals[i]);
    }

    private static void WriteBgra(byte[] dst, int o, float r, float g, float b)
    {
        dst[o] = ToByte(b);
        dst[o + 1] = ToByte(g);
        dst[o + 2] = ToByte(r);
        dst[o + 3] = 255;
    }
}
'@

Add-Type -TypeDefinition $csharp -ReferencedAssemblies System.Drawing, System.Web.Extensions
[KarambitBaker]::BakeAll($ScratchDir, $WorkspaceDir)
