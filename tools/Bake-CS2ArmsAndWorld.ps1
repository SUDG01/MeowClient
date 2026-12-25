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

public static class ArmsAndWorldBaker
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
        var acc = (Dictionary<string, object>)AsList(gltf["accessors"])[accIdx];
        var bv = (Dictionary<string, object>)AsList(gltf["bufferViews"])[AsInt(acc["bufferView"])];
        count = AsInt(acc["count"]);
        string t = (string)acc["type"];
        comps = (t == "SCALAR") ? 1 : (t == "VEC2" ? 2 : (t == "VEC3" ? 3 : (t == "VEC4" ? 4 : 16)));
        int compType = AsInt(acc["componentType"]);
        bool norm = acc.ContainsKey("normalized") && Convert.ToBoolean(acc["normalized"]);
        int elemBytes = (compType == 5126 || compType == 5125) ? 4 : (compType == 5123 || compType == 5122 ? 2 : 1);
        int offset = (bv.ContainsKey("byteOffset") ? AsInt(bv["byteOffset"]) : 0)
                   + (acc.ContainsKey("byteOffset") ? AsInt(acc["byteOffset"]) : 0);
        int stride = bv.ContainsKey("byteStride") ? AsInt(bv["byteStride"]) : comps * elemBytes;
        float[] res = new float[count * comps];
        for (int i = 0; i < count; i++)
        {
            int row = offset + i * stride;
            for (int c = 0; c < comps; c++)
            {
                int pos = row + c * elemBytes;
                if (compType == 5126) res[i * comps + c] = BitConverter.ToSingle(bin, pos);
                else if (compType == 5121) res[i * comps + c] = norm ? (bin[pos] / 255f) : (float)bin[pos];
                else if (compType == 5123) { ushort v = BitConverter.ToUInt16(bin, pos); res[i * comps + c] = norm ? (v / 65535f) : (float)v; }
                else res[i * comps + c] = 0f;
            }
        }
        return res;
    }

    private static byte[] ReadAccessorUBytes4(Dictionary<string, object> gltf, byte[] bin, int accIdx, out int count)
    {
        var acc = (Dictionary<string, object>)AsList(gltf["accessors"])[accIdx];
        var bv = (Dictionary<string, object>)AsList(gltf["bufferViews"])[AsInt(acc["bufferView"])];
        count = AsInt(acc["count"]);
        int compType = AsInt(acc["componentType"]);
        int elemBytes = (compType == 5121) ? 1 : (compType == 5123 ? 2 : 4);
        int offset = (bv.ContainsKey("byteOffset") ? AsInt(bv["byteOffset"]) : 0)
                   + (acc.ContainsKey("byteOffset") ? AsInt(acc["byteOffset"]) : 0);
        int stride = bv.ContainsKey("byteStride") ? AsInt(bv["byteStride"]) : 4 * elemBytes;
        byte[] res = new byte[count * 4];
        for (int i = 0; i < count; i++)
        {
            int row = offset + i * stride;
            for (int c = 0; c < 4; c++)
            {
                if (compType == 5121) res[i * 4 + c] = bin[row + c];
                else if (compType == 5123) res[i * 4 + c] = (byte)Math.Min(255, (int)BitConverter.ToUInt16(bin, row + c * 2));
                else res[i * 4 + c] = (byte)Math.Min(255, (int)Math.Round(BitConverter.ToSingle(bin, row + c * 4) * 255f));
            }
        }
        return res;
    }

    private static ushort[] ReadAccessorUShorts(Dictionary<string, object> gltf, byte[] bin, int accIdx)
    {
        var acc = (Dictionary<string, object>)AsList(gltf["accessors"])[accIdx];
        var bv = (Dictionary<string, object>)AsList(gltf["bufferViews"])[AsInt(acc["bufferView"])];
        int count = AsInt(acc["count"]);
        int compType = AsInt(acc["componentType"]);
        int offset = (bv.ContainsKey("byteOffset") ? AsInt(bv["byteOffset"]) : 0)
                   + (acc.ContainsKey("byteOffset") ? AsInt(acc["byteOffset"]) : 0);
        ushort[] res = new ushort[count];
        for (int i = 0; i < count; i++)
        {
            if (compType == 5123) res[i] = BitConverter.ToUInt16(bin, offset + i * 2);
            else if (compType == 5125) res[i] = (ushort)BitConverter.ToUInt32(bin, offset + i * 4);
            else res[i] = bin[offset + i];
        }
        return res;
    }

    private struct TRS { public float tx, ty, tz, qx, qy, qz, qw; }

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

    private static void QuatSlerp(float ax, float ay, float az, float aw,
                                  float bx, float by, float bz, float bw, float f,
                                  out float ox, out float oy, out float oz, out float ow)
    {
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
        ox = s0 * ax + s1 * bx; oy = s0 * ay + s1 * by; oz = s0 * az + s1 * bz; ow = s0 * aw + s1 * bw;
        float ql = (float)Math.Sqrt(ox * ox + oy * oy + oz * oz + ow * ow);
        if (ql > 1e-6f) { ox /= ql; oy /= ql; oz /= ql; ow /= ql; }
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
            QuatSlerp(vals[a], vals[a + 1], vals[a + 2], vals[a + 3],
                      vals[b], vals[b + 1], vals[b + 2], vals[b + 3], f,
                      out dst[0], out dst[1], out dst[2], out dst[3]);
        }
    }

    private static float[] TrsToMat(TRS a)
    {
        float xx = a.qx * a.qx, yy = a.qy * a.qy, zz = a.qz * a.qz;
        float xy = a.qx * a.qy, xz = a.qx * a.qz, yz = a.qy * a.qz;
        float wx = a.qw * a.qx, wy = a.qw * a.qy, wz = a.qw * a.qz;
        return new float[] {
            1-2*(yy+zz), 2*(xy+wz), 2*(xz-wy), 0,
            2*(xy-wz), 1-2*(xx+zz), 2*(yz+wx), 0,
            2*(xz+wy), 2*(yz-wx), 1-2*(xx+yy), 0,
            a.tx, a.ty, a.tz, 1
        };
    }

    private static float[] MatMul(float[] a, float[] b)
    {
        float[] r = new float[16];
        for (int col = 0; col < 4; col++)
            for (int row = 0; row < 4; row++)
                r[col * 4 + row] = a[0 * 4 + row] * b[col * 4 + 0]
                                 + a[1 * 4 + row] * b[col * 4 + 1]
                                 + a[2 * 4 + row] * b[col * 4 + 2]
                                 + a[3 * 4 + row] * b[col * 4 + 3];
        return r;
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

    public static void BakeAll(string scratchDir, string workspaceDir)
    {
        string armsSrcDir = Path.Combine(scratchDir, @"cs2_arms\agents\models\shared\arms\glove_sporty");
        string matSrcDir = Path.Combine(scratchDir, @"cs2_arms\characters\models\shared\arms\glove_sporty\materials");
        string animDir = Path.Combine(scratchDir, @"karambit_anims\animation\anims\viewmodel\knife\knife_karambit");
        string worldAnimDir = Path.Combine(scratchDir, @"cs2_world_anims\animation\anims\world\knife");
        string outAssetDir = Path.Combine(workspaceDir, @"resources\assets\meowclient\karambit");
        string outGloveDir = Path.Combine(outAssetDir, "gloves");
        Directory.CreateDirectory(outAssetDir);
        Directory.CreateDirectory(outGloveDir);

        // =========================================================================
        // 1) Bake CS2 Sport Gloves + Forearms Skinned Mesh -> karambit_arms.mkm
        // =========================================================================
        var gg = LoadJson(Path.Combine(armsSrcDir, "glove_sporty.gltf"));
        byte[] gbin = File.ReadAllBytes(Path.Combine(armsSrcDir, "glove_sporty.bin"));
        var gnodes = AsList(gg["nodes"]);
        int[] gParent = new int[gnodes.Count];
        for (int i = 0; i < gParent.Length; i++) gParent[i] = -1;
        for (int i = 0; i < gnodes.Count; i++)
        {
            var nd = (Dictionary<string, object>)gnodes[i];
            if (nd.ContainsKey("children")) foreach (var c in AsList(nd["children"])) gParent[AsInt(c)] = i;
        }
        var skin = (Dictionary<string, object>)AsList(gg["skins"])[0];
        var joints = AsList(skin["joints"]);
        int jointCount = joints.Count;
        int ibmCnt, ibmComps;
        float[] ibms = ReadAccessorFloats(gg, gbin, AsInt(skin["inverseBindMatrices"]), out ibmCnt, out ibmComps);

        string[] jointNames = new string[jointCount];
        string[] jointParentNames = new string[jointCount];
        TRS[] jointRestLocal = new TRS[jointCount];
        for (int j = 0; j < jointCount; j++)
        {
            int ni = AsInt(joints[j]);
            var nd = (Dictionary<string, object>)gnodes[ni];
            jointNames[j] = (string)nd["name"];
            jointParentNames[j] = gParent[ni] >= 0 ? (string)((Dictionary<string, object>)gnodes[gParent[ni]])["name"] : "";
            jointRestLocal[j] = new TRS { qw = 1f };
            if (nd.ContainsKey("translation")) { var a = AsList(nd["translation"]); jointRestLocal[j].tx = AsFloat(a[0]); jointRestLocal[j].ty = AsFloat(a[1]); jointRestLocal[j].tz = AsFloat(a[2]); }
            if (nd.ContainsKey("rotation")) { var a = AsList(nd["rotation"]); jointRestLocal[j].qx = AsFloat(a[0]); jointRestLocal[j].qy = AsFloat(a[1]); jointRestLocal[j].qz = AsFloat(a[2]); jointRestLocal[j].qw = AsFloat(a[3]); }
        }

        // mesh[1] is glove_sporty.viewmodel (3 prims: left glove, right glove, bare forearms)
        var vmMesh = (Dictionary<string, object>)AsList(gg["meshes"])[1];
        var prims = AsList(vmMesh["primitives"]);
        var prim0Attrs = (Dictionary<string, object>)((Dictionary<string, object>)prims[0])["attributes"];
        int vCount, cPos, cNorm, cUv, cJ, cW;
        float[] pos = ReadAccessorFloats(gg, gbin, AsInt(prim0Attrs["POSITION"]), out vCount, out cPos);
        float[] norm = ReadAccessorFloats(gg, gbin, AsInt(prim0Attrs["NORMAL"]), out vCount, out cNorm);
        float[] uv = ReadAccessorFloats(gg, gbin, AsInt(prim0Attrs["TEXCOORD_0"]), out vCount, out cUv);
        byte[] jBytes = ReadAccessorUBytes4(gg, gbin, AsInt(prim0Attrs["JOINTS_0"]), out cJ);
        byte[] wBytes = ReadAccessorUBytes4(gg, gbin, AsInt(prim0Attrs["WEIGHTS_0"]), out cW);

        ushort[][] primIndices = new ushort[prims.Count][];
        int totalTris = 0;
        for (int pi = 0; pi < prims.Count; pi++)
        {
            var pr = (Dictionary<string, object>)prims[pi];
            primIndices[pi] = ReadAccessorUShorts(gg, gbin, AsInt(pr["indices"]));
            totalTris += primIndices[pi].Length / 3;
        }

        // Verify triangle winding of glove_sporty.viewmodel in bind pose
        int ccw = 0, cw = 0;
        for (int pi = 0; pi < primIndices.Length; pi++)
        {
            ushort[] idx = primIndices[pi];
            for (int t = 0; t < idx.Length; t += 3)
            {
                int i0 = idx[t], i1 = idx[t + 1], i2 = idx[t + 2];
                float e1x = pos[i1*3]-pos[i0*3], e1y = pos[i1*3+1]-pos[i0*3+1], e1z = pos[i1*3+2]-pos[i0*3+2];
                float e2x = pos[i2*3]-pos[i0*3], e2y = pos[i2*3+1]-pos[i0*3+1], e2z = pos[i2*3+2]-pos[i0*3+2];
                float cx = e1y*e2z - e1z*e2y, cy = e1z*e2x - e1x*e2z, cz = e1x*e2y - e1y*e2x;
                if (cx*norm[i0*3] + cy*norm[i0*3+1] + cz*norm[i0*3+2] >= 0f) ccw++; else cw++;
            }
        }
        Console.WriteLine(string.Format("Arms mesh winding: CCW={0}, CW={1} ({2:F1}% CCW)", ccw, cw, 100.0 * ccw / Math.Max(1, ccw + cw)));

        string armsMkmPath = Path.Combine(outAssetDir, "karambit_arms.mkm");
        using (var bw = new BinaryWriter(File.Create(armsMkmPath)))
        {
            bw.Write(Encoding.ASCII.GetBytes("MKAM"));
            bw.Write(vCount);
            bw.Write(jointCount);
            bw.Write(prims.Count);
            for (int i = 0; i < jointCount * 16; i++) bw.Write(ibms[i]);
            for (int i = 0; i < vCount; i++)
            {
                bw.Write(pos[i * 3]); bw.Write(pos[i * 3 + 1]); bw.Write(pos[i * 3 + 2]);
                bw.Write(norm[i * 3]); bw.Write(norm[i * 3 + 1]); bw.Write(norm[i * 3 + 2]);
                bw.Write(uv[i * 2]); bw.Write(uv[i * 2 + 1]);
                bw.Write(jBytes[i * 4]); bw.Write(jBytes[i * 4 + 1]); bw.Write(jBytes[i * 4 + 2]); bw.Write(jBytes[i * 4 + 3]);
                bw.Write(wBytes[i * 4]); bw.Write(wBytes[i * 4 + 1]); bw.Write(wBytes[i * 4 + 2]); bw.Write(wBytes[i * 4 + 3]);
            }
            for (int pi = 0; pi < prims.Count; pi++)
            {
                bw.Write(primIndices[pi].Length);
                for (int k = 0; k < primIndices[pi].Length; k++) bw.Write(primIndices[pi][k]);
            }
        }
        Console.WriteLine(string.Format("Wrote karambit_arms.mkm: {0} verts, {1} joints, {2} tris ({3} bytes)",
            vCount, jointCount, totalTris, new FileInfo(armsMkmPath).Length));

        // =========================================================================
        // 2) Bake 52-Joint Full Finger & Arm Animations -> karambit_arms_anims.mka
        // =========================================================================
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

        string armsMkaPath = Path.Combine(outAssetDir, "karambit_arms_anims.mka");
        using (var bw = new BinaryWriter(File.Create(armsMkaPath)))
        {
            bw.Write(Encoding.ASCII.GetBytes("MKAA"));
            bw.Write(jointCount);
            bw.Write(clipList.GetLength(0));

            for (int ci = 0; ci < clipList.GetLength(0); ci++)
            {
                string clipName = clipList[ci, 0];
                string fileBase = clipList[ci, 1];
                var ag = LoadJson(Path.Combine(animDir, fileBase + ".gltf"));
                byte[] ab = File.ReadAllBytes(Path.Combine(animDir, fileBase + ".bin"));
                var anodes = AsList(ag["nodes"]);
                int AN = anodes.Count;
                int[] ap = new int[AN]; for (int i = 0; i < AN; i++) ap[i] = -1;
                TRS[] arest = new TRS[AN];
                var aname2idx = new Dictionary<string, int>();
                for (int i = 0; i < AN; i++)
                {
                    var nd = (Dictionary<string, object>)anodes[i];
                    arest[i] = new TRS { qw = 1f };
                    aname2idx[(string)nd["name"]] = i;
                    if (nd.ContainsKey("translation")) { var a = AsList(nd["translation"]); arest[i].tx = AsFloat(a[0]); arest[i].ty = AsFloat(a[1]); arest[i].tz = AsFloat(a[2]); }
                    if (nd.ContainsKey("rotation")) { var a = AsList(nd["rotation"]); arest[i].qx = AsFloat(a[0]); arest[i].qy = AsFloat(a[1]); arest[i].qz = AsFloat(a[2]); arest[i].qw = AsFloat(a[3]); }
                    if (nd.ContainsKey("children")) foreach (var c in AsList(nd["children"])) ap[AsInt(c)] = i;
                }

                var anim0 = (Dictionary<string, object>)AsList(ag["animations"])[0];
                var samplers = AsList(anim0["samplers"]);
                var channels = AsList(anim0["channels"]);
                var posChT = new Dictionary<int, float[]>(); var posChV = new Dictionary<int, float[]>();
                var rotChT = new Dictionary<int, float[]>(); var rotChV = new Dictionary<int, float[]>();
                float duration = 0f;
                foreach (Dictionary<string, object> ch in channels)
                {
                    var tgt = (Dictionary<string, object>)ch["target"];
                    int tn = AsInt(tgt["node"]); string path = (string)tgt["path"];
                    var smp = (Dictionary<string, object>)samplers[AsInt(ch["sampler"])];
                    int c1, m1, c2, m2;
                    float[] ts = ReadAccessorFloats(ag, ab, AsInt(smp["input"]), out c1, out m1);
                    float[] vs = ReadAccessorFloats(ag, ab, AsInt(smp["output"]), out c2, out m2);
                    if (ts.Length > 0 && ts[ts.Length - 1] > duration) duration = ts[ts.Length - 1];
                    if (path == "translation") { posChT[tn] = ts; posChV[tn] = vs; }
                    else if (path == "rotation") { rotChT[tn] = ts; rotChV[tn] = vs; }
                }

                int frameCount = Math.Max(2, (int)Math.Ceiling(duration * 30.0f) + 1);
                TRS[,] baked = new TRS[frameCount, jointCount];
                float[] tmp3 = new float[3], tmp4 = new float[4];

                for (int fi = 0; fi < frameCount; fi++)
                {
                    float t = (frameCount == 1) ? 0f : (duration * fi / (float)(frameCount - 1));
                    TRS[] loc = (TRS[])arest.Clone();
                    foreach (var kv in posChT) { SampleTrackAt(kv.Value, posChV[kv.Key], 3, t, tmp3); loc[kv.Key].tx = tmp3[0]; loc[kv.Key].ty = tmp3[1]; loc[kv.Key].tz = tmp3[2]; }
                    foreach (var kv in rotChT) { SampleTrackAt(kv.Value, rotChV[kv.Key], 4, t, tmp4); loc[kv.Key].qx = tmp4[0]; loc[kv.Key].qy = tmp4[1]; loc[kv.Key].qz = tmp4[2]; loc[kv.Key].qw = tmp4[3]; }
                    Func<int, TRS> getW = null;
                    getW = (idx) => idx <= 1 ? new TRS { qw = 1f } : MulTRS(getW(ap[idx]), loc[idx]);

                    for (int j = 0; j < jointCount; j++)
                    {
                        string nm = jointNames[j];
                        TRS w;
                        if (aname2idx.ContainsKey(nm))
                        {
                            w = getW(aname2idx[nm]);
                        }
                        else
                        {
                            // Smooth forearm/upper-arm twist helper bones!
                            string pnm = jointParentNames[j];
                            TRS pw = getW(aname2idx[pnm]);
                            w = MulTRS(pw, jointRestLocal[j]);
                            // For arm_lower_*_TWIST / TWIST1, blend subtle wrist roll from hand_L/R
                            if (nm.StartsWith("arm_lower_L_TWIST") && aname2idx.ContainsKey("hand_L"))
                            {
                                TRS hw = getW(aname2idx["hand_L"]);
                                float tf = nm.EndsWith("1") ? 0.55f : 0.28f;
                                QuatSlerp(w.qx, w.qy, w.qz, w.qw, hw.qx, hw.qy, hw.qz, hw.qw, tf, out w.qx, out w.qy, out w.qz, out w.qw);
                            }
                            else if (nm.StartsWith("arm_lower_R_TWIST") && aname2idx.ContainsKey("hand_R"))
                            {
                                TRS hw = getW(aname2idx["hand_R"]);
                                float tf = nm.EndsWith("1") ? 0.55f : 0.28f;
                                QuatSlerp(w.qx, w.qy, w.qz, w.qw, hw.qx, hw.qy, hw.qz, hw.qw, tf, out w.qx, out w.qy, out w.qz, out w.qw);
                            }
                        }
                        // Hemisphere continuity per joint across frames
                        if (fi > 0)
                        {
                            TRS prev = baked[fi - 1, j];
                            float dot = prev.qx * w.qx + prev.qy * w.qy + prev.qz * w.qz + prev.qw * w.qw;
                            if (dot < 0f) { w.qx = -w.qx; w.qy = -w.qy; w.qz = -w.qz; w.qw = -w.qw; }
                        }
                        baked[fi, j] = w;
                    }
                }

                // Verify right glove skinned AABB at idle1 f0!
                if (clipName == "idle1")
                {
                    float[][] sm = new float[jointCount][];
                    for (int j = 0; j < jointCount; j++)
                    {
                        float[] ibm = new float[16]; Array.Copy(ibms, j * 16, ibm, 0, 16);
                        sm[j] = MatMul(TrsToMat(baked[0, j]), ibm);
                    }
                    float minX = 999, maxX = -999, minY = 999, maxY = -999, minZ = 999, maxZ = -999;
                    ushort[] ridx = primIndices[1];
                    for (int k = 0; k < ridx.Length; k++)
                    {
                        int vi = ridx[k];
                        float vx = pos[vi * 3], vy = pos[vi * 3 + 1], vz = pos[vi * 3 + 2];
                        float sx = 0, sy = 0, sz = 0;
                        for (int b = 0; b < 4; b++)
                        {
                            float wt = wBytes[vi * 4 + b] / 255f; if (wt <= 1e-4f) continue;
                            float[] m = sm[jBytes[vi * 4 + b]];
                            sx += wt * (m[0] * vx + m[4] * vy + m[8] * vz + m[12]);
                            sy += wt * (m[1] * vx + m[5] * vy + m[9] * vz + m[13]);
                            sz += wt * (m[2] * vx + m[6] * vy + m[10] * vz + m[14]);
                        }
                        float mx = -sy, my = sz, mz = -sx;
                        if (mx < minX) minX = mx; if (mx > maxX) maxX = mx;
                        if (my < minY) minY = my; if (my > maxY) maxY = my;
                        if (mz < minZ) minZ = mz; if (mz > maxZ) maxZ = mz;
                    }
                    Console.WriteLine(string.Format("  [VERIFY CS2 RIGHT GLOVE idle1 MC AABB]: X=[{0:F3},{1:F3}] Y=[{2:F3},{3:F3}] Z=[{4:F3},{5:F3}]",
                        minX, maxX, minY, maxY, minZ, maxZ));
                    Console.WriteLine("  [COMPARE KARAMBIT idle1 MC AABB]:       X=[-0.010,0.283] Y=[-0.134,-0.070] Z=[-0.555,-0.461]");
                }

                byte[] nb = Encoding.UTF8.GetBytes(clipName);
                bw.Write((ushort)nb.Length);
                bw.Write(nb);
                bw.Write(duration);
                bw.Write(frameCount);
                for (int fi = 0; fi < frameCount; fi++)
                {
                    for (int j = 0; j < jointCount; j++)
                    {
                        TRS w = baked[fi, j];
                        bw.Write(w.tx); bw.Write(w.ty); bw.Write(w.tz);
                        bw.Write(w.qx); bw.Write(w.qy); bw.Write(w.qz); bw.Write(w.qw);
                    }
                }
            }
        }
        Console.WriteLine("Wrote karambit_arms_anims.mka: " + new FileInfo(armsMkaPath).Length + " bytes");

        // =========================================================================
        // 3) Bake 6 Authentic CS2 Sport Glove Skins + Bare Forearm Skin (1024x1024)
        // =========================================================================
        const int TEX = 1024;
        byte[] aoPx, maskPx, normPx, armPx;
        using (var b = new Bitmap(Path.Combine(matSrcDir, "sporty_glove_ao_psd_6284735a.png")))
        using (var r = ResizeTo(b, TEX)) aoPx = ExtractPixels(r);
        using (var b = new Bitmap(Path.Combine(matSrcDir, "sporty_glove_mask_psd_953141db.png")))
        using (var r = ResizeTo(b, TEX)) maskPx = ExtractPixels(r);
        using (var b = new Bitmap(Path.Combine(armsSrcDir, "sporty_glove_normal_tga_f0c4a4c0.png")))
        using (var r = ResizeTo(b, TEX)) normPx = ExtractPixels(r);
        using (var b = new Bitmap(Path.Combine(armsSrcDir, "bare_arm_133_color_psd_5b76e0cf.png")))
        using (var r = ResizeTo(b, TEX)) armPx = ExtractPixels(r);

        // Save opaque bare forearm texture
        for (int i = 0; i < TEX * TEX; i++) armPx[i * 4 + 3] = 255;
        SavePixels(Path.Combine(outGloveDir, "bare_arm.png"), armPx, TEX);

        // Sport Glove palettes: [base(dark webbing), R(knuckle main), G(stripes/wrist/tips), B(palm leather), A(palm pads/cuff)]
        // Tuned directly from Valve's sporty_*.vmat g_vColorTint values so they pop vividly in MC!
        var gloveDefs = new Dictionary<string, float[][]> {
            // Vice (迈阿密风云): dark charcoal webbing, neon hot pink main, turquoise cyan stripes/cuff, deep grey palm, light cyan-white pad
            { "vice", new float[][] {
                new float[]{0.14f, 0.14f, 0.16f}, // base/dark
                new float[]{0.96f, 0.24f, 0.62f}, // R: Hot Miami Pink
                new float[]{0.16f, 0.84f, 0.92f}, // G: Electric Turquoise Cyan
                new float[]{0.20f, 0.22f, 0.25f}, // B: Tactical Dark Charcoal Palm
                new float[]{0.76f, 0.88f, 0.92f}  // A: Crisp Pale Cyan-Grey Pad
            }},
            // Pandora's Box (潘多拉之盒): obsidian base, rich royal purple main, neon lavender-cyan stripes, dark violet-grey palm, deep lilac pad
            { "pandora", new float[][] {
                new float[]{0.11f, 0.10f, 0.15f},
                new float[]{0.52f, 0.22f, 0.82f}, // R: Royal Pandora Purple
                new float[]{0.22f, 0.78f, 0.96f}, // G: Pandora Cyan-Blue accents
                new float[]{0.18f, 0.16f, 0.24f}, // B: Dark Slate Palm
                new float[]{0.56f, 0.44f, 0.78f}  // A: Lavender Palm Pad
            }},
            // Hedge Maze (树篱迷宫): dark forest base, vivid emerald green main, neon lime stripes, crisp white palm, silver-white pad
            { "hedge_maze", new float[][] {
                new float[]{0.14f, 0.20f, 0.14f},
                new float[]{0.16f, 0.68f, 0.22f}, // R: Emerald Green
                new float[]{0.58f, 0.92f, 0.28f}, // G: Bright Lime Accent
                new float[]{0.86f, 0.86f, 0.84f}, // B: Crisp White Palm
                new float[]{0.78f, 0.82f, 0.76f}  // A: Off-White Grip Pad
            }},
            // Slingshot (弹弓): matte dark base, crimson red main, warm cream-tan stripes, rich dark crimson palm, soft tan-cream pad
            { "slingshot", new float[][] {
                new float[]{0.14f, 0.11f, 0.11f},
                new float[]{0.82f, 0.14f, 0.15f}, // R: Fiery Slingshot Red
                new float[]{0.88f, 0.78f, 0.68f}, // G: Cream-Tan Accent
                new float[]{0.52f, 0.42f, 0.36f}, // B: Warm Suede Tan Palm
                new float[]{0.78f, 0.68f, 0.60f}  // A: Light Tan Pad
            }},
            // Superconductor (超导体): dark cool grey base, cool metallic grey main, electric sky blue stripes, ice-blue palm, bright silver pad
            { "superconductor", new float[][] {
                new float[]{0.18f, 0.20f, 0.23f},
                new float[]{0.44f, 0.48f, 0.54f}, // R: Cool Gunmetal Silver
                new float[]{0.26f, 0.72f, 0.96f}, // G: Electric Sky Blue
                new float[]{0.24f, 0.36f, 0.46f}, // B: Steel Blue Palm
                new float[]{0.74f, 0.80f, 0.86f}  // A: Bright Silver Pad
            }},
            // Nocts (夜行衣): sleek all-black tactical stealth carbon & subtle graphite seams!
            { "nocts", new float[][] {
                new float[]{0.07f, 0.07f, 0.08f},
                new float[]{0.15f, 0.15f, 0.17f}, // R: Matte Stealth Black
                new float[]{0.26f, 0.27f, 0.30f}, // G: Subtle Gunmetal Trim
                new float[]{0.11f, 0.11f, 0.12f}, // B: Deep Black Palm
                new float[]{0.20f, 0.21f, 0.23f}  // A: Charcoal Grip Pad
            }}
        };

        foreach (var kv in gloveDefs)
        {
            float[][] pal = kv.Value;
            byte[] outPx = new byte[TEX * TEX * 4];
            for (int i = 0; i < TEX * TEX; i++)
            {
                int o = i * 4;
                // Mask channels (BGRA byte order): B=o, G=o+1, R=o+2, A=o+3
                float mB = maskPx[o] / 255f;
                float mG = maskPx[o + 1] / 255f;
                float mR = maskPx[o + 2] / 255f;
                float mA = maskPx[o + 3] / 255f;

                // Blend zones cleanly from base -> palm(B) -> pad(A) -> main(R) -> stripes/logo(G)
                float r = pal[0][0], g = pal[0][1], b = pal[0][2];
                // Palm (blue channel high, red/green low)
                float palmW = Clamp01(mB * (1f - mR * 0.8f) * (1f - mG * 0.8f));
                r += (pal[3][0] - r) * palmW; g += (pal[3][1] - g) * palmW; b += (pal[3][2] - b) * palmW;
                // Secondary palm pad / light cuff (low alpha in mask = bright grey/lavender regions in preview!)
                float padW = Clamp01((1f - mA) * 0.85f * (1f - mR * 0.5f));
                r += (pal[4][0] - r) * padW; g += (pal[4][1] - g) * padW; b += (pal[4][2] - b) * padW;
                // Main knuckle/backhand color (red channel high)
                float mainW = Clamp01((mR - mB * 0.5f) * 1.25f);
                r += (pal[1][0] - r) * mainW; g += (pal[1][1] - g) * mainW; b += (pal[1][2] - b) * mainW;
                // Vibrant accent stripes, fingertips & ICARUS logo (green channel high)
                float accW = Clamp01((mG - mR * 0.55f) * 1.45f);
                r += (pal[2][0] - r) * accW; g += (pal[2][1] - g) * accW; b += (pal[2][2] - b) * accW;

                // Apply Valve's REAL AO (R) + Curvature/stitch cavity (G) + tangent normal micro-relief!
                float ao = 0.66f + 0.48f * (aoPx[o + 2] / 255f);
                float curv = 0.88f + 0.26f * (aoPx[o + 1] / 255f);
                float nx = (normPx[o + 2] / 255f) * 2f - 1f;
                float ny = (normPx[o + 1] / 255f) * 2f - 1f;
                float micro = 0.92f + 0.16f * (nx * 0.35f + ny * 0.65f);
                float shade = Clamp01(ao * curv * micro);

                outPx[o] = ToByte(b * shade);
                outPx[o + 1] = ToByte(g * shade);
                outPx[o + 2] = ToByte(r * shade);
                outPx[o + 3] = 255;
            }
            SavePixels(Path.Combine(outGloveDir, kv.Key + ".png"), outPx, TEX);
        }
        Console.WriteLine("Baked 6 official CS2 Sport Glove skins + bare_arm.png into " + outGloveDir);

        // =========================================================================
        // 4) Bake Real CS2 3rd-Person Worldmodel Knife Animations -> karambit_world_anims.mka
        // =========================================================================
        // Note: idle_karambit.vnmclip_c is an additive layer; frontswing_knife f0 / draw_karambit end holds the full standing combat stance!
        string[,] worldClips = new string[,] {
            { "w_draw",     @"knife_karambit\draw_karambit" },
            { "w_swing1",   @"_default_knife\frontswing_knife" },
            { "w_swing2",   @"_default_knife\frontswing_b_knife" },
            { "w_stab",     @"_default_knife\frontstab_knife" },
            { "w_overhead", @"_default_knife\backstab_overhead_knife" }
        };

        string worldMkaPath = Path.Combine(outAssetDir, "karambit_world_anims.mka");
        using (var bw = new BinaryWriter(File.Create(worldMkaPath)))
        {
            bw.Write(Encoding.ASCII.GetBytes("MKAW"));
            bw.Write(worldClips.GetLength(0) + 2); // + w_idle + w_crouch derived from non-additive combat stance!
            float[] idlePose8 = null;

            for (int ci = 0; ci < worldClips.GetLength(0); ci++)
            {
                string clipName = worldClips[ci, 0];
                string rel = worldClips[ci, 1];
                var wg = LoadJson(Path.Combine(worldAnimDir, rel + ".gltf"));
                byte[] wb = File.ReadAllBytes(Path.Combine(worldAnimDir, rel + ".bin"));
                var wnodes = AsList(wg["nodes"]);
                int WN = wnodes.Count;
                int[] wp = new int[WN]; for (int i = 0; i < WN; i++) wp[i] = -1;
                TRS[] wrest = new TRS[WN];
                var wname = new Dictionary<string, int>();
                for (int i = 0; i < WN; i++)
                {
                    var nd = (Dictionary<string, object>)wnodes[i];
                    wrest[i] = new TRS { qw = 1f };
                    wname[(string)nd["name"]] = i;
                    if (nd.ContainsKey("translation")) { var a = AsList(nd["translation"]); wrest[i].tx = AsFloat(a[0]); wrest[i].ty = AsFloat(a[1]); wrest[i].tz = AsFloat(a[2]); }
                    if (nd.ContainsKey("rotation")) { var a = AsList(nd["rotation"]); wrest[i].qx = AsFloat(a[0]); wrest[i].qy = AsFloat(a[1]); wrest[i].qz = AsFloat(a[2]); wrest[i].qw = AsFloat(a[3]); }
                    if (nd.ContainsKey("children")) foreach (var c in AsList(nd["children"])) wp[AsInt(c)] = i;
                }
                var wa0 = (Dictionary<string, object>)AsList(wg["animations"])[0];
                var wsmps = AsList(wa0["samplers"]);
                var posT = new Dictionary<int, float[]>(); var posV = new Dictionary<int, float[]>();
                var rotT = new Dictionary<int, float[]>(); var rotV = new Dictionary<int, float[]>();
                float dur = 0f;
                foreach (Dictionary<string, object> ch in AsList(wa0["channels"]))
                {
                    var tgt = (Dictionary<string, object>)ch["target"];
                    int tn = AsInt(tgt["node"]); string path = (string)tgt["path"];
                    var smp = (Dictionary<string, object>)wsmps[AsInt(ch["sampler"])];
                    int c1, m1, c2, m2;
                    float[] ts = ReadAccessorFloats(wg, wb, AsInt(smp["input"]), out c1, out m1);
                    float[] vs = ReadAccessorFloats(wg, wb, AsInt(smp["output"]), out c2, out m2);
                    if (ts.Length > 0 && ts[ts.Length - 1] > dur) dur = ts[ts.Length - 1];
                    if (path == "translation") { posT[tn] = ts; posV[tn] = vs; }
                    else if (path == "rotation") { rotT[tn] = ts; rotV[tn] = vs; }
                }

                int fCnt = Math.Max(2, (int)Math.Ceiling(Math.Max(0.05f, dur) * 30.0f) + 1);
                byte[] nb = Encoding.UTF8.GetBytes(clipName);
                bw.Write((ushort)nb.Length);
                bw.Write(nb);
                bw.Write(Math.Max(0.05f, dur));
                bw.Write(fCnt);

                float[] tmp3 = new float[3], tmp4 = new float[4];
                int iSpine = wname["spine_3"];
                int iArmUR = wname["arm_upper_R"], iHandR = wname["hand_R"];
                int iArmUL = wname["arm_upper_L"], iHandL = wname["hand_L"];

                for (int fi = 0; fi < fCnt; fi++)
                {
                    float t = (fCnt == 1) ? 0f : (dur * fi / (float)(fCnt - 1));
                    TRS[] loc = (TRS[])wrest.Clone();
                    foreach (var kv in posT) { SampleTrackAt(kv.Value, posV[kv.Key], 3, t, tmp3); loc[kv.Key].tx = tmp3[0]; loc[kv.Key].ty = tmp3[1]; loc[kv.Key].tz = tmp3[2]; }
                    foreach (var kv in rotT) { SampleTrackAt(kv.Value, rotV[kv.Key], 4, t, tmp4); loc[kv.Key].qx = tmp4[0]; loc[kv.Key].qy = tmp4[1]; loc[kv.Key].qz = tmp4[2]; loc[kv.Key].qw = tmp4[3]; }
                    Func<int, TRS> getW = null;
                    getW = (idx) => idx <= 1 ? new TRS { qw = 1f } : MulTRS(getW(wp[idx]), loc[idx]);

                    TRS sp = getW(iSpine);
                    TRS shR = getW(iArmUR), hdR = getW(iHandR);
                    TRS shL = getW(iArmUL), hdL = getW(iHandL);

                    // Compute torso yaw/pitch from spine_3 orientation relative to S2 forward (+X) / up (+Z)
                    // Notice in S2 character space: +X=Fwd, +Y=Left, +Z=Up
                    // Vector from right shoulder -> left shoulder gives torso yaw!
                    float sdx = shL.tx - shR.tx, sdy = shL.ty - shR.ty;
                    // At neutral facing +X, shL - shR points along +Y (0, +1). Yaw = atan2(sdx, sdy)
                    float torsoYaw = (float)Math.Atan2(sdx, Math.Max(0.01f, sdy));
                    torsoYaw = Math.Max(-0.75f, Math.Min(0.75f, torsoYaw));
                    float torsoPitch = (sp.tx > 0.01f) ? Math.Min(0.45f, sp.tx * 0.9f) : Math.Max(-0.20f, sp.tx * 0.6f);

                    // Compute Minecraft ModelBiped arm angles (in character space where MC arm rests along -Y = S2 -Z):
                    // In MC ModelBiped (rotateZ * rotateY * rotateX applied to (0, -1, 0)):
                    //   Forward is -Z_mc (+X_s2), Down is -Y_mc (-Z_s2), Right is -X_mc (-Y_s2).
                    //   Wait: in ModelBiped, negative rotateAngleX swings the arm FORWARD (-Z_mc)!
                    //   Positive rotateAngleZ raises right arm OUTWARD (Wait: rightArm is at X=-5, rotateZ > 0 swings outward right!)
                    float rAx, rAy, rAz, lAx, lAy, lAz;
                    ArmVectorToBipedAngles(hdR.tx - shR.tx, hdR.ty - shR.ty, hdR.tz - shR.tz, true, out rAx, out rAy, out rAz);
                    ArmVectorToBipedAngles(hdL.tx - shL.tx, hdL.ty - shL.ty, hdL.tz - shL.tz, false, out lAx, out lAy, out lAz);

                    bw.Write(torsoYaw);
                    bw.Write(torsoPitch);
                    bw.Write(rAx); bw.Write(rAy); bw.Write(rAz);
                    bw.Write(lAx); bw.Write(lAy); bw.Write(lAz);
                    if (clipName == "w_draw" && fi == fCnt - 1)
                    {
                        idlePose8 = new float[] { torsoYaw, torsoPitch, rAx, rAy, rAz, lAx, lAy, lAz };
                    }

                    if (fi == 0 || fi == fCnt / 2)
                    {
                        Console.WriteLine(string.Format("  {0,-10} f{1,2}: torsoY={2,5:F2} R=({3,5:F2},{4,5:F2},{5,5:F2}) L=({6,5:F2},{7,5:F2},{8,5:F2})",
                            clipName, fi, torsoYaw, rAx, rAy, rAz, lAx, lAy, lAz));
                    }
                }
            }

            // Emit w_idle (exact end-of-draw Karambit combat stance + subtle organic breathing loop!)
            if (idlePose8 == null) idlePose8 = new float[] { 0.42f, 0.06f, -0.52f, -0.82f, 0.36f, -1.08f, -0.04f, 0.04f };
            // Tone down extreme yaw slightly for crisp Minecraft biped stance
            float[] standIdle = new float[] {
                idlePose8[0] * 0.65f, idlePose8[1],
                idlePose8[2], idlePose8[3] * 0.80f, idlePose8[4] * 0.85f,
                idlePose8[5] * 0.85f, idlePose8[6], idlePose8[7]
            };
            WriteWorldBreathClip(bw, "w_idle", standIdle, 0f);
            float[] crouchIdle = new float[] {
                standIdle[0] * 0.90f, standIdle[1] + 0.34f,
                standIdle[2] - 0.16f, standIdle[3] * 0.85f, standIdle[4],
                standIdle[5] - 0.14f, standIdle[6] + 0.18f, standIdle[7] - 0.10f
            };
            WriteWorldBreathClip(bw, "w_crouch", crouchIdle, 0.04f);
            Console.WriteLine(string.Format("  w_idle (from draw end): torsoY={0:F2} R=({1:F2},{2:F2},{3:F2}) L=({4:F2},{5:F2},{6:F2})",
                standIdle[0], standIdle[2], standIdle[3], standIdle[4], standIdle[5], standIdle[6], standIdle[7]));
        }
        Console.WriteLine("Wrote karambit_world_anims.mka: " + new FileInfo(worldMkaPath).Length + " bytes");
    }

    private static void WriteWorldBreathClip(BinaryWriter bw, string name, float[] basePose, float extraBreath)
    {
        byte[] nb = Encoding.UTF8.GetBytes(name);
        bw.Write((ushort)nb.Length);
        bw.Write(nb);
        bw.Write(2.0f);
        int frames = 31;
        bw.Write(frames);
        for (int i = 0; i < frames; i++)
        {
            float ph = (float)(Math.Sin(2.0 * Math.PI * i / (frames - 1)));
            float b = (0.04f + extraBreath) * ph;
            bw.Write(basePose[0]);
            bw.Write(basePose[1] + b * 0.4f);
            bw.Write(basePose[2] + b);
            bw.Write(basePose[3] + b * 0.3f);
            bw.Write(basePose[4]);
            bw.Write(basePose[5] - b * 0.8f);
            bw.Write(basePose[6]);
            bw.Write(basePose[7]);
        }
    }

    // Converts a Source 2 shoulder->hand vector (+X=Fwd, +Y=Left, +Z=Up) into MC ModelBiped (rotateAngleX, Y, Z)
    // In MC ModelBiped: rest arm points DOWN (-Y_mc = -Z_s2).
    //   rotateAngleX < 0 lifts arm FORWARD (+X_s2).
    //   rotateAngleY > 0 turns right arm INWARD (toward +Y_s2 / left); < 0 turns outward.
    //   rotateAngleZ > 0 lifts right arm OUTWARD right (-Y_s2); < 0 lifts left arm OUTWARD left (+Y_s2).
    private static void ArmVectorToBipedAngles(float fwd, float left, float up, bool isRight,
                                               out float ax, out float ay, out float az)
    {
        float len = (float)Math.Sqrt(fwd * fwd + left * left + up * up);
        if (len < 1e-4f) { ax = -0.6f; ay = 0f; az = 0f; return; }
        fwd /= len; left /= len; up /= len;
        float down = -up; // +1 when hanging straight down

        // Pitch forward/up: 0 = hanging straight down, -PI/2 = horizontal forward, -PI = straight up
        float horiz = (float)Math.Sqrt(fwd * fwd + left * left);
        float pitchForward = -(float)Math.Atan2(fwd, down);
        // If arm reaches behind or way up, clamp smoothly to natural MC range [-2.65 .. +0.75]
        ax = Math.Max(-2.65f, Math.Min(0.75f, pitchForward));

        // Horizontal sweep across body (left/right):
        // When arm is lifted forward, rotateAngleY swings it left (+left -> +Y) / right (-left -> -Y)!
        float yawHoriz = (float)Math.Atan2(left, Math.Max(0.18f, fwd));
        ay = Math.Max(-1.25f, Math.Min(1.25f, yawHoriz * Math.Min(1f, horiz * 1.2f)));

        // Outward roll flare (abduction): right arm outward is -left (+Z in ModelBiped), left arm outward is +left (-Z)
        float flare = isRight ? Math.Max(-0.45f, Math.Min(0.85f, -left * 0.75f))
                              : Math.Max(-0.85f, Math.Min(0.45f, -left * 0.75f));
        az = flare;
    }
}
'@

Add-Type -TypeDefinition $csharp -ReferencedAssemblies System.Drawing, System.Web.Extensions
[ArmsAndWorldBaker]::BakeAll($ScratchDir, $WorkspaceDir)
