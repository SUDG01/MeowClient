using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Imaging;
using System.Globalization;
using System.IO;
using System.Runtime.InteropServices;

/// <summary>
/// Native Windows Media Foundation (built-in Windows 10/11, zero external tools) video frame scanner
/// and RGBA sprite-sheet extractor supporting:
///   - Dark-screen matting (VALORANT kill banners on dark charcoal/black backgrounds, preserving opaque inner medallions)
///   - Green-screen chroma keying with green-spill suppression and premultiplied-alpha area downsampling (FPS hand overlays)
/// </summary>
public static class MfVideoExtract
{
    private const uint MF_VERSION = 0x00020070;
    private const uint MF_SOURCE_READER_ALL_STREAMS = 0xFFFFFFFE;
    private const uint MF_SOURCE_READER_FIRST_VIDEO_STREAM = 0xFFFFFFFC;

    private static readonly Guid MF_SOURCE_READER_ENABLE_VIDEO_PROCESSING = new Guid("fb394f3d-ccf1-42ee-bbb3-f9b845d5681d");
    private static readonly Guid MF_MT_MAJOR_TYPE = new Guid("48eba18e-f8c9-4687-bf11-0a74c9f96a8f");
    private static readonly Guid MF_MT_SUBTYPE = new Guid("f7e34c9a-42e8-4714-b74b-cb29d72c35e5");
    private static readonly Guid MF_MT_FRAME_SIZE = new Guid("1652c33d-d6b2-4012-b834-72030849a37d");
    private static readonly Guid MF_MT_FRAME_RATE = new Guid("c459a2e8-3d2c-4e44-b132-fee5156c7bb0");
    private static readonly Guid MF_MT_DEFAULT_STRIDE = new Guid("644b4e48-1e02-4516-b0eb-c01ca9d49ac6");
    private static readonly Guid MFMediaType_Video = new Guid("73646976-0000-0010-8000-00aa00389b71");
    private static readonly Guid MFVideoFormat_RGB32 = new Guid("00000016-0000-0010-8000-00aa00389b71");

    [DllImport("mfplat.dll", ExactSpelling = true)]
    private static extern int MFStartup(uint version, uint flags);

    [DllImport("mfplat.dll", ExactSpelling = true)]
    private static extern int MFShutdown();

    [DllImport("mfplat.dll", ExactSpelling = true)]
    private static extern int MFCreateAttributes(out IMFAttributes ppMFAttributes, uint cInitialSize);

    [DllImport("mfplat.dll", ExactSpelling = true)]
    private static extern int MFCreateMediaType(out IMFMediaType ppMFType);

    [DllImport("mfreadwrite.dll", ExactSpelling = true)]
    private static extern int MFCreateSourceReaderFromURL(
        [MarshalAs(UnmanagedType.LPWStr)] string pwszURL,
        IMFAttributes pAttributes,
        out IMFSourceReader ppSourceReader);

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("2cd2d921-c447-44a7-a13c-4adabfc247e3")]
    private interface IMFAttributes
    {
        void GetItem(); void GetItemType(); void CompareItem(); void Compare();
        int GetUINT32([In] ref Guid guidKey, out uint punValue);
        int GetUINT64([In] ref Guid guidKey, out ulong punValue);
        void GetDouble(); void GetGUID(); void GetStringLength(); void GetString();
        void GetAllocatedString(); void GetBlobSize(); void GetBlob(); void GetAllocatedBlob(); void GetUnknown();
        void SetItem(); void DeleteItem(); void DeleteAllItems();
        int SetUINT32([In] ref Guid guidKey, uint unValue);
        void SetUINT64(); void SetDouble();
        int SetGUID([In] ref Guid guidKey, [In] ref Guid guidValue);
        void SetString(); void SetBlob(); void SetUnknown();
        void LockStore(); void UnlockStore(); void GetCount(); void GetItemByIndex(); void CopyAllItems();
    }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("44ae0fa8-ea31-4109-8d2e-4cae4997c555")]
    private interface IMFMediaType : IMFAttributes
    {
        new void GetItem(); new void GetItemType(); new void CompareItem(); new void Compare();
        new int GetUINT32([In] ref Guid guidKey, out uint punValue);
        new int GetUINT64([In] ref Guid guidKey, out ulong punValue);
        new void GetDouble(); new void GetGUID(); new void GetStringLength(); new void GetString();
        new void GetAllocatedString(); new void GetBlobSize(); new void GetBlob(); new void GetAllocatedBlob(); new void GetUnknown();
        new void SetItem(); new void DeleteItem(); new void DeleteAllItems();
        new int SetUINT32([In] ref Guid guidKey, uint unValue);
        new void SetUINT64(); new void SetDouble();
        new int SetGUID([In] ref Guid guidKey, [In] ref Guid guidValue);
        new void SetString(); new void SetBlob(); new void SetUnknown();
        new void LockStore(); new void UnlockStore(); new void GetCount(); new void GetItemByIndex(); new void CopyAllItems();
    }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("045FA593-8799-42b8-BC8D-8968C6453507")]
    private interface IMFMediaBuffer
    {
        int Lock(out IntPtr ppbBuffer, out uint pcbMaxLength, out uint pcbCurrentLength);
        int Unlock();
        int GetCurrentLength(out uint pcbCurrentLength);
    }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("c40a00f2-b93a-4d80-ae8c-5a1c634f58e4")]
    private interface IMFSample : IMFAttributes
    {
        new void GetItem(); new void GetItemType(); new void CompareItem(); new void Compare();
        new int GetUINT32([In] ref Guid guidKey, out uint punValue);
        new int GetUINT64([In] ref Guid guidKey, out ulong punValue);
        new void GetDouble(); new void GetGUID(); new void GetStringLength(); new void GetString();
        new void GetAllocatedString(); new void GetBlobSize(); new void GetBlob(); new void GetAllocatedBlob(); new void GetUnknown();
        new void SetItem(); new void DeleteItem(); new void DeleteAllItems();
        new int SetUINT32([In] ref Guid guidKey, uint unValue);
        new void SetUINT64(); new void SetDouble();
        new int SetGUID([In] ref Guid guidKey, [In] ref Guid guidValue);
        new void SetString(); new void SetBlob(); new void SetUnknown();
        new void LockStore(); new void UnlockStore(); new void GetCount(); new void GetItemByIndex(); new void CopyAllItems();
        void GetSampleFlags(); void SetSampleFlags(); void GetSampleTime(); void SetSampleTime();
        void GetSampleDuration(); void SetSampleDuration(); void GetBufferCount(); void GetBufferByIndex();
        int ConvertToContiguousBuffer(out IMFMediaBuffer ppBuffer);
    }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("70ae66f2-c809-4e4f-8915-bdcb406b7993")]
    private interface IMFSourceReader
    {
        void GetStreamSelection();
        int SetStreamSelection(uint dwStreamIndex, [MarshalAs(UnmanagedType.Bool)] bool fSelected);
        void GetNativeMediaType();
        int GetCurrentMediaType(uint dwStreamIndex, out IMFMediaType ppMediaType);
        int SetCurrentMediaType(uint dwStreamIndex, IntPtr pdwReserved, IMFMediaType pMediaType);
        void SetCurrentPosition();
        int ReadSample(uint dwStreamIndex, uint dwControlFlags, out uint pdwActualStreamIndex,
            out uint pdwStreamFlags, out long pllTimestamp, out IMFSample ppSample);
    }

    private sealed class VideoInfo
    {
        public int Width, Height, Stride;
        public double Fps;
    }

    private static void Check(int hr, string where)
    {
        if (hr < 0) throw new COMException(where + " failed: 0x" + hr.ToString("X8"), hr);
    }

    private static IMFSourceReader OpenVideoReader(string path, out VideoInfo info)
    {
        IMFAttributes attrs;
        Check(MFCreateAttributes(out attrs, 1), "MFCreateAttributes");
        Guid vp = MF_SOURCE_READER_ENABLE_VIDEO_PROCESSING;
        Check(attrs.SetUINT32(ref vp, 1), "EnableVideoProcessing");

        IMFSourceReader reader;
        Check(MFCreateSourceReaderFromURL(path, attrs, out reader), "MFCreateSourceReaderFromURL");
        Check(reader.SetStreamSelection(MF_SOURCE_READER_ALL_STREAMS, false), "DeselectAll");
        Check(reader.SetStreamSelection(MF_SOURCE_READER_FIRST_VIDEO_STREAM, true), "SelectVideo");

        IMFMediaType rgbType;
        Check(MFCreateMediaType(out rgbType), "MFCreateMediaType");
        Guid maj = MF_MT_MAJOR_TYPE, sub = MF_MT_SUBTYPE, vid = MFMediaType_Video, rgb32 = MFVideoFormat_RGB32;
        Check(rgbType.SetGUID(ref maj, ref vid), "SetMajorVideo");
        Check(rgbType.SetGUID(ref sub, ref rgb32), "SetSubRGB32");
        Check(reader.SetCurrentMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM, IntPtr.Zero, rgbType), "SetCurrentMediaType");

        IMFMediaType actual;
        Check(reader.GetCurrentMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM, out actual), "GetCurrentMediaType");
        Guid fsG = MF_MT_FRAME_SIZE, frG = MF_MT_FRAME_RATE, stG = MF_MT_DEFAULT_STRIDE;
        ulong fsVal, frVal;
        Check(actual.GetUINT64(ref fsG, out fsVal), "GetFrameSize");
        int w = (int)(fsVal >> 32);
        int h = (int)(fsVal & 0xFFFFFFFF);
        double fps = 30.0;
        if (actual.GetUINT64(ref frG, out frVal) >= 0)
        {
            uint num = (uint)(frVal >> 32), den = (uint)(frVal & 0xFFFFFFFF);
            if (den > 0) fps = num / (double)den;
        }
        uint stVal;
        int stride = w * 4;
        if (actual.GetUINT32(ref stG, out stVal) >= 0)
        {
            stride = unchecked((int)stVal);
        }
        info = new VideoInfo { Width = w, Height = h, Stride = stride, Fps = fps };
        return reader;
    }

    private static byte[] ExtractFrameBGRA(IMFSample sample, VideoInfo info)
    {
        IMFMediaBuffer buf;
        Check(sample.ConvertToContiguousBuffer(out buf), "ConvertToContiguousBuffer");
        IntPtr ptr;
        uint maxLen, curLen;
        Check(buf.Lock(out ptr, out maxLen, out curLen), "Lock");
        try
        {
            int rowBytes = info.Width * 4;
            byte[] outPixels = new byte[info.Height * rowBytes];
            int absStride = Math.Abs(info.Stride);
            // Media Foundation H.264/RGB32 decoders often pad buffer rows to 16-pixel macroblock alignment
            // (e.g. width=1266 -> curLen/height=5120 instead of 5064). Detect actual row pitch from curLen.
            if (info.Height > 0 && curLen > (uint)(info.Height * absStride) && (curLen % (uint)info.Height) == 0)
            {
                absStride = (int)(curLen / (uint)info.Height);
            }
            bool bottomUp = info.Stride < 0;
            for (int y = 0; y < info.Height; y++)
            {
                int srcRow = bottomUp ? (info.Height - 1 - y) : y;
                long srcOff = (long)srcRow * absStride;
                if (srcOff + rowBytes <= curLen)
                {
                    Marshal.Copy(new IntPtr(ptr.ToInt64() + srcOff), outPixels, y * rowBytes, rowBytes);
                }
            }
            return outPixels;
        }
        finally
        {
            buf.Unlock();
            Marshal.ReleaseComObject(buf);
        }
    }

    public static int Main(string[] args)
    {
        if (args.Length < 2)
        {
            Console.Error.WriteLine("Usage:");
            Console.Error.WriteLine("  MfVideoExtract scan-dark <in.mp4>");
            Console.Error.WriteLine("  MfVideoExtract scan-green <in.mp4>");
            Console.Error.WriteLine("  MfVideoExtract sheet-dark <in.mp4> <out.png> <startSec> <endSec> <cols> <rows> <cellSize> [cropSize]");
            Console.Error.WriteLine("  MfVideoExtract sheet-green <in.mp4> <out.png> <startSec> <endSec> <cols> <rows> <cellW> <cellH> [cropX cropY cropW cropH] [wmRight wmTop]");
            Console.Error.WriteLine("  MfVideoExtract dump-dark <in.mp4> <outDir> <t1,t2,...> [cropSize]");
            Console.Error.WriteLine("  MfVideoExtract dump-green <in.mp4> <outDir> <t1,t2,...>");
            return 1;
        }
        string cmd = args[0].ToLowerInvariant();
        string inPath = Path.GetFullPath(args[1]);
        Check(MFStartup(MF_VERSION, 0), "MFStartup");
        try
        {
            if (cmd == "scan-dark") return ScanDark(inPath);
            if (cmd == "scan-green") return ScanGreen(inPath);
            if (cmd == "cuts-dark") return CutsDark(inPath);
            if (cmd == "contact") return ContactSheet(inPath, args);
            if (cmd == "sheet-dark") return SheetDark(inPath, args);
            if (cmd == "sheet-dark-split") return SheetDarkSplit(inPath, args);
            if (cmd == "batch-dark") return BatchDark(inPath, args[2]);
            if (cmd == "batch-green") return BatchGreen(inPath, args[2]);
            if (cmd == "sheet-green") return SheetGreen(inPath, args);
            if (cmd == "dump-dark") return DumpFrames(inPath, args, false);
            if (cmd == "dump-green") return DumpFrames(inPath, args, true);
            Console.Error.WriteLine("Unknown command: " + cmd);
            return 1;
        }
        finally
        {
            MFShutdown();
        }
    }

    private static int ScanDark(string inPath)
    {
        VideoInfo info;
        IMFSourceReader reader = OpenVideoReader(inPath, out info);
        Console.WriteLine("VIDEO " + info.Width + "x" + info.Height + " @" + info.Fps.ToString("F2", CultureInfo.InvariantCulture) + "fps stride=" + info.Stride);

        int cx = info.Width / 2, cy = info.Height / 2;
        int roiR = Math.Min(info.Width, info.Height) / 3;
        int minX = info.Width, minY = info.Height, maxX = 0, maxY = 0;

        bool inBurst = false;
        double burstStart = 0, peakSec = 0;
        int peakCount = 0;
        double peakR = 0, peakG = 0, peakB = 0;
        int burstIdx = 0;
        double lastSec = 0;

        while (true)
        {
            uint si, flags;
            long ts;
            IMFSample sample;
            Check(reader.ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, out si, out flags, out ts, out sample), "ReadSample");
            if ((flags & 2) != 0) break;
            if (sample == null) continue;
            double sec = ts / 10000000.0;
            lastSec = sec;
            byte[] bgra = ExtractFrameBGRA(sample, info);
            Marshal.ReleaseComObject(sample);

            // Sample background from center-top safe spot away from top-left watermark
            int bgIdx = ((info.Height / 6) * info.Width + (info.Width * 5 / 6)) * 4;
            int bgB = bgra[bgIdx], bgG = bgra[bgIdx + 1], bgR = bgra[bgIdx + 2];

            int active = 0;
            long sumR = 0, sumG = 0, sumB = 0;
            int colorActive = 0;
            for (int y = cy - roiR; y < cy + roiR; y += 2)
            {
                if (y < 0 || y >= info.Height) continue;
                int row = y * info.Width;
                for (int x = cx - roiR; x < cx + roiR; x += 2)
                {
                    if (x < 0 || x >= info.Width) continue;
                    int idx = (row + x) * 4;
                    int db = Math.Abs(bgra[idx] - bgB);
                    int dg = Math.Abs(bgra[idx + 1] - bgG);
                    int dr = Math.Abs(bgra[idx + 2] - bgR);
                    int dist = Math.Max(dr, Math.Max(dg, db));
                    if (dist > 28)
                    {
                        active++;
                        if (x < minX) minX = x; if (x > maxX) maxX = x;
                        if (y < minY) minY = y; if (y > maxY) maxY = y;
                        int sat = Math.Max(bgra[idx + 2], Math.Max(bgra[idx + 1], bgra[idx]))
                                - Math.Min(bgra[idx + 2], Math.Min(bgra[idx + 1], bgra[idx]));
                        if (sat > 25)
                        {
                            sumR += bgra[idx + 2]; sumG += bgra[idx + 1]; sumB += bgra[idx];
                            colorActive++;
                        }
                    }
                }
            }

            if (active >= 40)
            {
                if (!inBurst)
                {
                    inBurst = true;
                    burstStart = sec;
                    peakCount = 0;
                    peakR = peakG = peakB = 0;
                }
                if (active > peakCount)
                {
                    peakCount = active;
                    peakSec = sec;
                    if (colorActive > 0)
                    {
                        peakR = sumR / (double)colorActive;
                        peakG = sumG / (double)colorActive;
                        peakB = sumB / (double)colorActive;
                    }
                }
            }
            else if (inBurst)
            {
                burstIdx++;
                Console.WriteLine(string.Format(CultureInfo.InvariantCulture,
                    "BURST #{0:D2}: {1:F3}s -> {2:F3}s (dur={3:F3}s, peak@{4:F3}s px={5}, satRGB=({6:F0},{7:F0},{8:F0}))",
                    burstIdx, burstStart, sec, sec - burstStart, peakSec, peakCount, peakR, peakG, peakB));
                inBurst = false;
            }
        }
        if (inBurst)
        {
            burstIdx++;
            Console.WriteLine(string.Format(CultureInfo.InvariantCulture,
                "BURST #{0:D2}: {1:F3}s -> {2:F3}s (dur={3:F3}s, peak@{4:F3}s px={5}, satRGB=({6:F0},{7:F0},{8:F0}))",
                burstIdx, burstStart, lastSec, lastSec - burstStart, peakSec, peakCount, peakR, peakG, peakB));
        }
        Console.WriteLine("GLOBAL_BBOX x=[" + minX + "," + maxX + "] y=[" + minY + "," + maxY + "] w=" + (maxX - minX) + " h=" + (maxY - minY)
            + " center=(" + ((minX + maxX) / 2) + "," + ((minY + maxY) / 2) + ")");
        return 0;
    }

    private static int CutsDark(string inPath)
    {
        VideoInfo info;
        IMFSourceReader reader = OpenVideoReader(inPath, out info);
        int cx = info.Width / 2, cy = info.Height / 2;
        int roi = 220;
        byte[] prev = null;
        double prevSec = -1;
        while (true)
        {
            uint si, flags; long ts; IMFSample sample;
            Check(reader.ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, out si, out flags, out ts, out sample), "ReadSample");
            if ((flags & 2) != 0) break;
            if (sample == null) continue;
            double sec = ts / 10000000.0;
            byte[] bgra = ExtractFrameBGRA(sample, info);
            Marshal.ReleaseComObject(sample);

            int bgIdx = ((info.Height / 6) * info.Width + (info.Width * 5 / 6)) * 4;
            int bgB = bgra[bgIdx], bgG = bgra[bgIdx + 1], bgR = bgra[bgIdx + 2];

            // Compact 110x110 luma+diff probe
            byte[] cur = new byte[110 * 110];
            int active = 0, diffSum = 0;
            long sumR = 0, sumG = 0, sumB = 0; int satPx = 0;
            int k = 0;
            for (int y = cy - roi; y < cy + roi; y += 4)
            {
                int row = y * info.Width;
                for (int x = cx - roi; x < cx + roi; x += 4)
                {
                    int idx = (row + x) * 4;
                    int b = bgra[idx], g = bgra[idx + 1], r = bgra[idx + 2];
                    int d = Math.Max(Math.Abs(r - bgR), Math.Max(Math.Abs(g - bgG), Math.Abs(b - bgB)));
                    byte v = (byte)Math.Min(255, d);
                    cur[k] = v;
                    if (v > 24) active++;
                    int sat = Math.Max(r, Math.Max(g, b)) - Math.Min(r, Math.Min(g, b));
                    if (sat > 30) { sumR += r; sumG += g; sumB += b; satPx++; }
                    if (prev != null) diffSum += Math.Abs(v - prev[k]);
                    k++;
                }
            }
            if (prev != null && (diffSum > 45000 || active < 400))
            {
                string rgb = satPx > 0 ? string.Format(CultureInfo.InvariantCulture, "({0:F0},{1:F0},{2:F0})", sumR / (double)satPx, sumG / (double)satPx, sumB / (double)satPx) : "(0,0,0)";
                Console.WriteLine(string.Format(CultureInfo.InvariantCulture, "T={0:F3}s active={1,5} diff={2,7} satRGB={3}", sec, active, diffSum, rgb));
            }
            prev = cur;
            prevSec = sec;
        }
        return 0;
    }

    private static int ContactSheet(string inPath, string[] args)
    {
        // contact <in.mp4> <out.png> <cols> <rows> <cellW> <cellH> <stepSec> [centerCropSize]
        string outPath = Path.GetFullPath(args[2]);
        int cols = int.Parse(args[3]);
        int rows = int.Parse(args[4]);
        int cellW = int.Parse(args[5]);
        int cellH = int.Parse(args[6]);
        double stepSec = double.Parse(args[7], CultureInfo.InvariantCulture);
        int centerCrop = args.Length > 8 ? int.Parse(args[8]) : 0;

        VideoInfo info;
        IMFSourceReader reader = OpenVideoReader(inPath, out info);
        int total = cols * rows;
        int sheetW = cols * cellW, sheetH = rows * cellH;
        using (Bitmap sheet = new Bitmap(sheetW, sheetH, PixelFormat.Format32bppArgb))
        using (Graphics g = Graphics.FromImage(sheet))
        using (Font f = new Font("Consolas", Math.Max(9f, cellH * 0.11f), FontStyle.Bold))
        using (SolidBrush bgBrush = new SolidBrush(Color.FromArgb(180, 0, 0, 0)))
        using (SolidBrush fgBrush = new SolidBrush(Color.Yellow))
        {
            g.Clear(Color.Black);
            int idx = 0;
            while (idx < total)
            {
                uint si, flags; long ts; IMFSample sample;
                Check(reader.ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, out si, out flags, out ts, out sample), "ReadSample");
                if ((flags & 2) != 0) break;
                if (sample == null) continue;
                double sec = ts / 10000000.0;
                double target = idx * stepSec;
                if (sec + 0.015 < target) { Marshal.ReleaseComObject(sample); continue; }
                byte[] bgra = ExtractFrameBGRA(sample, info);
                Marshal.ReleaseComObject(sample);

                int sx = 0, sy = 0, sw = info.Width, sh = info.Height;
                if (centerCrop > 0)
                {
                    sw = sh = Math.Min(centerCrop, Math.Min(info.Width, info.Height));
                    sx = (info.Width - sw) / 2;
                    sy = (info.Height - sh) / 2;
                }
                using (Bitmap frameBmp = new Bitmap(sw, sh, PixelFormat.Format32bppArgb))
                {
                    BitmapData bd = frameBmp.LockBits(new Rectangle(0, 0, sw, sh), ImageLockMode.WriteOnly, PixelFormat.Format32bppArgb);
                    for (int y = 0; y < sh; y++)
                    {
                        int srcOff = ((sy + y) * info.Width + sx) * 4;
                        // Ensure alpha = 255 for contact sheet preview
                        for (int x = 0; x < sw; x++) bgra[srcOff + x * 4 + 3] = 255;
                        Marshal.Copy(bgra, srcOff, new IntPtr(bd.Scan0.ToInt64() + (long)y * bd.Stride), sw * 4);
                    }
                    frameBmp.UnlockBits(bd);
                    int gx = (idx % cols) * cellW, gy = (idx / cols) * cellH;
                    g.DrawImage(frameBmp, gx, gy, cellW, cellH);
                    string lbl = sec.ToString("F1", CultureInfo.InvariantCulture) + "s";
                    g.FillRectangle(bgBrush, gx + 1, gy + 1, cellW * 0.44f, f.Height + 2);
                    g.DrawString(lbl, f, fgBrush, gx + 2, gy + 1);
                }
                idx++;
            }
            Directory.CreateDirectory(Path.GetDirectoryName(outPath));
            sheet.Save(outPath, ImageFormat.Png);
            Console.WriteLine("CONTACT " + outPath + " (" + idx + " frames)");
        }
        return 0;
    }

    private static int ScanGreen(string inPath)
    {
        VideoInfo info;
        IMFSourceReader reader = OpenVideoReader(inPath, out info);
        Console.WriteLine("VIDEO " + info.Width + "x" + info.Height + " @" + info.Fps.ToString("F2", CultureInfo.InvariantCulture) + "fps");

        double nextPrint = 0.0;
        while (true)
        {
            uint si, flags;
            long ts;
            IMFSample sample;
            Check(reader.ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, out si, out flags, out ts, out sample), "ReadSample");
            if ((flags & 2) != 0) break;
            if (sample == null) continue;
            double sec = ts / 10000000.0;
            if (sec < nextPrint) { Marshal.ReleaseComObject(sample); continue; }
            nextPrint = sec + 0.5;
            byte[] bgra = ExtractFrameBGRA(sample, info);
            Marshal.ReleaseComObject(sample);

            int minX = info.Width, minY = info.Height, maxX = 0, maxY = 0, count = 0;
            int wmX = (int)(info.Width * 0.72), wmY = (int)(info.Height * 0.14);
            for (int y = 0; y < info.Height; y += 2)
            {
                int row = y * info.Width;
                for (int x = 0; x < info.Width; x += 2)
                {
                    if (x >= wmX && y <= wmY) continue; // Ignore top-right watermark
                    int idx = (row + x) * 4;
                    int b = bgra[idx], g = bgra[idx + 1], r = bgra[idx + 2];
                    int gExcess = g - Math.Max(r, b);
                    if (!(g > 150 && gExcess > 48))
                    {
                        count++;
                        if (x < minX) minX = x; if (x > maxX) maxX = x;
                        if (y < minY) minY = y; if (y > maxY) maxY = y;
                    }
                }
            }
            Console.WriteLine(string.Format(CultureInfo.InvariantCulture,
                "T={0:F2}s fg={1,6} bbox=({2},{3})-({4},{5})", sec, count, minX, minY, maxX, maxY));
        }
        return 0;
    }

    private static List<byte[]> SampleFramesInWindow(string inPath, double startSec, double endSec, int count, out VideoInfo info)
    {
        IMFSourceReader reader = OpenVideoReader(inPath, out info);
        double[] targets = new double[count];
        for (int i = 0; i < count; i++)
        {
            targets[i] = count == 1 ? startSec : startSec + (endSec - startSec) * (i / (double)(count - 1));
        }
        List<byte[]> result = new List<byte[]>(count);
        for (int i = 0; i < count; i++) result.Add(null);

        double[] bestErr = new double[count];
        for (int i = 0; i < count; i++) bestErr[i] = double.MaxValue;

        while (true)
        {
            uint si, flags;
            long ts;
            IMFSample sample;
            Check(reader.ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, out si, out flags, out ts, out sample), "ReadSample");
            if ((flags & 2) != 0) break;
            if (sample == null) continue;
            double sec = ts / 10000000.0;
            if (sec > endSec + 0.12)
            {
                Marshal.ReleaseComObject(sample);
                break;
            }
            bool needed = false;
            for (int i = 0; i < count; i++)
            {
                if (Math.Abs(sec - targets[i]) < bestErr[i]) { needed = true; break; }
            }
            if (needed)
            {
                byte[] bgra = ExtractFrameBGRA(sample, info);
                for (int i = 0; i < count; i++)
                {
                    double err = Math.Abs(sec - targets[i]);
                    if (err < bestErr[i])
                    {
                        bestErr[i] = err;
                        result[i] = bgra;
                    }
                }
            }
            Marshal.ReleaseComObject(sample);
        }
        return result;
    }

    private static int SheetDark(string inPath, string[] args)
    {
        // sheet-dark <in.mp4> <out.png> <startSec> <endSec> <cols> <rows> <cellSize> [cropSize] [cropCX] [cropCY]
        string outPath = Path.GetFullPath(args[2]);
        double startSec = double.Parse(args[3], CultureInfo.InvariantCulture);
        double endSec = double.Parse(args[4], CultureInfo.InvariantCulture);
        int cols = int.Parse(args[5]);
        int rows = int.Parse(args[6]);
        int cellSize = int.Parse(args[7]);
        int cropSize = args.Length > 8 ? int.Parse(args[8]) : 496;

        VideoInfo info;
        List<byte[]> frames = SampleFramesInWindow(inPath, startSec, endSec, cols * rows, out info);
        int cx = args.Length > 9 ? int.Parse(args[9]) : info.Width / 2;
        int cy = args.Length > 10 ? int.Parse(args[10]) : info.Height / 2;
        return BuildDarkSheet(frames, info, outPath, cols, rows, cellSize, cropSize, cx, cy);
    }

    private static int SheetDarkSplit(string inPath, string[] args)
    {
        // sheet-dark-split <in.mp4> <out.png> <inStart> <inEnd> <inCount> <outStart> <outEnd> <outCount> <cols> <rows> <cellSize> [cropSize] [cropCX] [cropCY]
        string outPath = Path.GetFullPath(args[2]);
        double inStart = double.Parse(args[3], CultureInfo.InvariantCulture);
        double inEnd = double.Parse(args[4], CultureInfo.InvariantCulture);
        int inCount = int.Parse(args[5]);
        double outStart = double.Parse(args[6], CultureInfo.InvariantCulture);
        double outEnd = double.Parse(args[7], CultureInfo.InvariantCulture);
        int outCount = int.Parse(args[8]);
        int cols = int.Parse(args[9]);
        int rows = int.Parse(args[10]);
        int cellSize = int.Parse(args[11]);
        int cropSize = args.Length > 12 ? int.Parse(args[12]) : 496;

        double[] targets = new double[inCount + outCount];
        for (int i = 0; i < inCount; i++)
            targets[i] = inCount == 1 ? inStart : inStart + (inEnd - inStart) * (i / (double)(inCount - 1));
        for (int i = 0; i < outCount; i++)
            targets[inCount + i] = outCount == 1 ? outStart : outStart + (outEnd - outStart) * (i / (double)(outCount - 1));

        VideoInfo info;
        List<byte[]> frames = SampleFramesAtTargets(inPath, targets, out info);
        int cx = args.Length > 13 ? int.Parse(args[13]) : info.Width / 2;
        int cy = args.Length > 14 ? int.Parse(args[14]) : info.Height / 2;
        return BuildDarkSheet(frames, info, outPath, cols, rows, cellSize, cropSize, cx, cy);
    }

    private static List<byte[]> SampleFramesAtTargets(string inPath, double[] targets, out VideoInfo info)
    {
        IMFSourceReader reader = OpenVideoReader(inPath, out info);
        int count = targets.Length;
        double maxT = 0;
        for (int i = 0; i < count; i++) if (targets[i] > maxT) maxT = targets[i];

        List<byte[]> result = new List<byte[]>(count);
        double[] bestErr = new double[count];
        for (int i = 0; i < count; i++) { result.Add(null); bestErr[i] = double.MaxValue; }

        while (true)
        {
            uint si, flags; long ts; IMFSample sample;
            Check(reader.ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, out si, out flags, out ts, out sample), "ReadSample");
            if ((flags & 2) != 0) break;
            if (sample == null) continue;
            double sec = ts / 10000000.0;
            if (sec > maxT + 0.12) { Marshal.ReleaseComObject(sample); break; }
            bool needed = false;
            for (int i = 0; i < count; i++) if (Math.Abs(sec - targets[i]) < bestErr[i]) { needed = true; break; }
            if (needed)
            {
                byte[] bgra = ExtractFrameBGRA(sample, info);
                for (int i = 0; i < count; i++)
                {
                    double err = Math.Abs(sec - targets[i]);
                    if (err < bestErr[i]) { bestErr[i] = err; result[i] = bgra; }
                }
            }
            Marshal.ReleaseComObject(sample);
        }
        return result;
    }

    private sealed class BatchJob
    {
        public string OutPath;
        public int Cols, Rows, CellW, CellH;
        public int CropX, CropY, CropW, CropH;
        public int WmRight, WmTop;
        public double[] Targets;
        public double[] BestErr;
        public byte[][] Cells;
    }

    private static int BatchDark(string inPath, string specPath)
    {
        VideoInfo info;
        IMFSourceReader reader = OpenVideoReader(inPath, out info);
        List<BatchJob> jobs = new List<BatchJob>();
        foreach (string rawLine in File.ReadAllLines(specPath))
        {
            string line = rawLine.Trim();
            if (line.Length == 0 || line.StartsWith("#")) continue;
            string[] p = line.Split('|');
            // Format: outPath|cols|rows|cellSize|cropSize|cropCX|cropCY|inStart|inEnd|inCount[|outStart|outEnd|outCount]
            BatchJob j = new BatchJob();
            j.OutPath = Path.GetFullPath(p[0].Trim());
            j.Cols = int.Parse(p[1]); j.Rows = int.Parse(p[2]);
            j.CellW = j.CellH = int.Parse(p[3]);
            int cropSize = int.Parse(p[4]);
            int cx = int.Parse(p[5]), cy = int.Parse(p[6]);
            j.CropX = Math.Max(0, Math.Min(info.Width - cropSize, cx - cropSize / 2));
            j.CropY = Math.Max(0, Math.Min(info.Height - cropSize, cy - cropSize / 2));
            j.CropW = j.CropH = Math.Min(cropSize, Math.Min(info.Width - j.CropX, info.Height - j.CropY));
            double inS = double.Parse(p[7], CultureInfo.InvariantCulture);
            double inE = double.Parse(p[8], CultureInfo.InvariantCulture);
            int inN = int.Parse(p[9]);
            int outN = p.Length >= 13 ? int.Parse(p[12]) : 0;
            j.Targets = new double[inN + outN];
            for (int i = 0; i < inN; i++) j.Targets[i] = inN == 1 ? inS : inS + (inE - inS) * (i / (double)(inN - 1));
            if (outN > 0)
            {
                double outS = double.Parse(p[10], CultureInfo.InvariantCulture);
                double outE = double.Parse(p[11], CultureInfo.InvariantCulture);
                for (int i = 0; i < outN; i++) j.Targets[inN + i] = outN == 1 ? outS : outS + (outE - outS) * (i / (double)(outN - 1));
            }
            j.BestErr = new double[j.Targets.Length];
            j.Cells = new byte[j.Targets.Length][];
            for (int i = 0; i < j.BestErr.Length; i++) j.BestErr[i] = double.MaxValue;
            jobs.Add(j);
        }

        while (true)
        {
            uint si, flags; long ts; IMFSample sample;
            Check(reader.ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, out si, out flags, out ts, out sample), "ReadSample");
            if ((flags & 2) != 0) break;
            if (sample == null) continue;
            double sec = ts / 10000000.0;
            byte[] bgra = null;
            foreach (BatchJob j in jobs)
            {
                for (int i = 0; i < j.Targets.Length; i++)
                {
                    double err = Math.Abs(sec - j.Targets[i]);
                    if (err < j.BestErr[i] && err < 0.08)
                    {
                        if (bgra == null) bgra = ExtractFrameBGRA(sample, info);
                        j.BestErr[i] = err;
                        byte[] keyed = KeyDarkEmblem(bgra, info.Width, info.Height, j.CropX, j.CropY, j.CropW, j.CropH);
                        j.Cells[i] = DownsamplePremul(keyed, j.CropW, j.CropH, j.CellW, j.CellH);
                    }
                }
            }
            Marshal.ReleaseComObject(sample);
        }

        foreach (BatchJob j in jobs)
        {
            int sw = j.Cols * j.CellW, sh = j.Rows * j.CellH;
            byte[] sheet = new byte[sw * sh * 4];
            for (int f = 0; f < j.Cells.Length && f < j.Cols * j.Rows; f++)
            {
                if (j.Cells[f] == null) continue;
                Blit(j.Cells[f], j.CellW, j.CellH, sheet, sw, (f % j.Cols) * j.CellW, (f / j.Cols) * j.CellH);
            }
            SavePng(sheet, sw, sh, j.OutPath);
            Console.WriteLine("WROTE " + Path.GetFileName(j.OutPath) + " (" + sw + "x" + sh + ", " + (new FileInfo(j.OutPath).Length / 1024) + " KB)");
        }
        return 0;
    }

    private static int BatchGreen(string inPath, string specPath)
    {
        VideoInfo info;
        IMFSourceReader reader = OpenVideoReader(inPath, out info);
        List<BatchJob> jobs = new List<BatchJob>();
        foreach (string rawLine in File.ReadAllLines(specPath))
        {
            string line = rawLine.Trim();
            if (line.Length == 0 || line.StartsWith("#")) continue;
            string[] p = line.Split('|');
            // Format: outPath|cols|rows|cellW|cellH|cropX|cropY|cropW|cropH|startSec|endSec
            BatchJob j = new BatchJob();
            j.OutPath = Path.GetFullPath(p[0].Trim());
            j.Cols = int.Parse(p[1]); j.Rows = int.Parse(p[2]);
            j.CellW = int.Parse(p[3]); j.CellH = int.Parse(p[4]);
            j.CropX = int.Parse(p[5]); j.CropY = int.Parse(p[6]);
            j.CropW = int.Parse(p[7]); j.CropH = int.Parse(p[8]);
            j.WmRight = (int)(info.Width * 0.28);
            j.WmTop = (int)(info.Height * 0.14);
            double s = double.Parse(p[9], CultureInfo.InvariantCulture);
            double e = double.Parse(p[10], CultureInfo.InvariantCulture);
            int n = j.Cols * j.Rows;
            j.Targets = new double[n];
            j.BestErr = new double[n];
            j.Cells = new byte[n][];
            for (int i = 0; i < n; i++)
            {
                j.Targets[i] = n == 1 ? s : s + (e - s) * (i / (double)(n - 1));
                j.BestErr[i] = double.MaxValue;
            }
            jobs.Add(j);
        }

        while (true)
        {
            uint si, flags; long ts; IMFSample sample;
            Check(reader.ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, out si, out flags, out ts, out sample), "ReadSample");
            if ((flags & 2) != 0) break;
            if (sample == null) continue;
            double sec = ts / 10000000.0;
            byte[] bgra = null;
            foreach (BatchJob j in jobs)
            {
                for (int i = 0; i < j.Targets.Length; i++)
                {
                    double err = Math.Abs(sec - j.Targets[i]);
                    if (err < j.BestErr[i] && err < 0.08)
                    {
                        if (bgra == null) bgra = ExtractFrameBGRA(sample, info);
                        j.BestErr[i] = err;
                        byte[] keyed = KeyGreenScreen(bgra, info.Width, info.Height, j.CropX, j.CropY, j.CropW, j.CropH, j.WmRight, j.WmTop);
                        j.Cells[i] = DownsamplePremul(keyed, j.CropW, j.CropH, j.CellW, j.CellH);
                    }
                }
            }
            Marshal.ReleaseComObject(sample);
        }

        foreach (BatchJob j in jobs)
        {
            int sw = j.Cols * j.CellW, sh = j.Rows * j.CellH;
            byte[] sheet = new byte[sw * sh * 4];
            for (int f = 0; f < j.Cells.Length; f++)
            {
                if (j.Cells[f] == null) continue;
                Blit(j.Cells[f], j.CellW, j.CellH, sheet, sw, (f % j.Cols) * j.CellW, (f / j.Cols) * j.CellH);
            }
            SavePng(sheet, sw, sh, j.OutPath);
            Console.WriteLine("WROTE " + Path.GetFileName(j.OutPath) + " (" + sw + "x" + sh + ", " + (new FileInfo(j.OutPath).Length / 1024) + " KB)");
        }
        return 0;
    }

    private static int BuildDarkSheet(List<byte[]> frames, VideoInfo info, string outPath, int cols, int rows, int cellSize, int cropSize, int cx, int cy)
    {
        int sheetW = cols * cellSize, sheetH = rows * cellSize;
        byte[] sheet = new byte[sheetW * sheetH * 4];
        int cropX = Math.Max(0, Math.Min(info.Width - cropSize, cx - cropSize / 2));
        int cropY = Math.Max(0, Math.Min(info.Height - cropSize, cy - cropSize / 2));
        cropSize = Math.Min(cropSize, Math.Min(info.Width - cropX, info.Height - cropY));

        for (int f = 0; f < frames.Count && f < cols * rows; f++)
        {
            if (frames[f] == null) continue;
            byte[] keyed = KeyDarkEmblem(frames[f], info.Width, info.Height, cropX, cropY, cropSize, cropSize);
            byte[] cell = DownsamplePremul(keyed, cropSize, cropSize, cellSize, cellSize);
            int gx = (f % cols) * cellSize;
            int gy = (f / cols) * cellSize;
            Blit(cell, cellSize, cellSize, sheet, sheetW, gx, gy);
        }

        SavePng(sheet, sheetW, sheetH, outPath);
        Console.WriteLine("WROTE " + Path.GetFileName(outPath) + " (" + sheetW + "x" + sheetH + ", " + frames.Count + " frames, " + (new FileInfo(outPath).Length / 1024) + " KB)");
        return 0;
    }

    private static int SheetGreen(string inPath, string[] args)
    {
        string outPath = Path.GetFullPath(args[2]);
        double startSec = double.Parse(args[3], CultureInfo.InvariantCulture);
        double endSec = double.Parse(args[4], CultureInfo.InvariantCulture);
        int cols = int.Parse(args[5]);
        int rows = int.Parse(args[6]);
        int cellW = int.Parse(args[7]);
        int cellH = int.Parse(args[8]);

        VideoInfo info;
        List<byte[]> frames = SampleFramesInWindow(inPath, startSec, endSec, cols * rows, out info);
        int cropX = args.Length > 9 ? int.Parse(args[9]) : 0;
        int cropY = args.Length > 10 ? int.Parse(args[10]) : 0;
        int cropW = args.Length > 11 ? int.Parse(args[11]) : info.Width;
        int cropH = args.Length > 12 ? int.Parse(args[12]) : info.Height;
        int wmRight = args.Length > 13 ? int.Parse(args[13]) : (int)(info.Width * 0.28);
        int wmTop = args.Length > 14 ? int.Parse(args[14]) : (int)(info.Height * 0.14);

        int sheetW = cols * cellW, sheetH = rows * cellH;
        byte[] sheet = new byte[sheetW * sheetH * 4];

        for (int f = 0; f < frames.Count; f++)
        {
            if (frames[f] == null) continue;
            byte[] keyed = KeyGreenScreen(frames[f], info.Width, info.Height, cropX, cropY, cropW, cropH, wmRight, wmTop);
            byte[] cell = DownsamplePremul(keyed, cropW, cropH, cellW, cellH);
            int gx = (f % cols) * cellW;
            int gy = (f / cols) * cellH;
            Blit(cell, cellW, cellH, sheet, sheetW, gx, gy);
        }

        SavePng(sheet, sheetW, sheetH, outPath);
        Console.WriteLine("WROTE " + outPath + " (" + sheetW + "x" + sheetH + ", " + (cols * rows) + " frames)");
        return 0;
    }

    private static int DumpFrames(string inPath, string[] args, bool green)
    {
        string outDir = Path.GetFullPath(args[2]);
        Directory.CreateDirectory(outDir);
        string[] parts = args[3].Split(',');
        int cropSize = (!green && args.Length > 4) ? int.Parse(args[4]) : 360;
        VideoInfo info;
        for (int i = 0; i < parts.Length; i++)
        {
            double t = double.Parse(parts[i].Trim(), CultureInfo.InvariantCulture);
            List<byte[]> f = SampleFramesInWindow(inPath, t, t, 1, out info);
            if (f[0] == null) continue;
            string outFile = Path.Combine(outDir, "frame_" + i + "_" + t.ToString("F2", CultureInfo.InvariantCulture) + "s.png");
            if (!green)
            {
                int cx = info.Width / 2, cy = info.Height / 2;
                int cropX = Math.Max(0, cx - cropSize / 2), cropY = Math.Max(0, cy - cropSize / 2);
                byte[] keyed = KeyDarkEmblem(f[0], info.Width, info.Height, cropX, cropY, cropSize, cropSize);
                SavePng(keyed, cropSize, cropSize, outFile);
            }
            else
            {
                byte[] keyed = KeyGreenScreen(f[0], info.Width, info.Height, 0, 0, info.Width, info.Height,
                    (int)(info.Width * 0.28), (int)(info.Height * 0.14));
                SavePng(keyed, info.Width, info.Height, outFile);
            }
            Console.WriteLine("DUMPED " + outFile);
        }
        return 0;
    }

    /// <summary>
    /// Hybrid dark-background alpha matting for VALORANT kill emblems:
    ///   1. Flood-fills exterior dark charcoal pixels from crop border so the dark medallion INSIDE
    ///      the silver filigree ring stays solidly opaque!
    ///   2. Computes smooth unpremultiplied alpha on exterior glow halos & ornaments so there is
    ///      ZERO dark square box and silky translucent glow over any bright or dark Minecraft scene.
    /// </summary>
    private static byte[] KeyDarkEmblem(byte[] bgra, int vw, int vh, int cropX, int cropY, int w, int h)
    {
        // Sample exact dark charcoal background from crop corners
        int bgR = 0, bgG = 0, bgB = 0;
        int[,] corners = { { 4, 4 }, { w - 5, 4 }, { 4, h - 5 }, { w - 5, h - 5 } };
        for (int c = 0; c < 4; c++)
        {
            int idx = ((cropY + corners[c, 1]) * vw + (cropX + corners[c, 0])) * 4;
            bgB += bgra[idx]; bgG += bgra[idx + 1]; bgR += bgra[idx + 2];
        }
        bgR /= 4; bgG /= 4; bgB /= 4;

        byte[] distMap = new byte[w * h];
        byte[] srcR = new byte[w * h];
        byte[] srcG = new byte[w * h];
        byte[] srcB = new byte[w * h];
        for (int y = 0; y < h; y++)
        {
            int sRow = (cropY + y) * vw + cropX;
            int dRow = y * w;
            for (int x = 0; x < w; x++)
            {
                int sIdx = (sRow + x) * 4;
                int b = bgra[sIdx], g = bgra[sIdx + 1], r = bgra[sIdx + 2];
                int p = dRow + x;
                srcR[p] = (byte)r; srcG[p] = (byte)g; srcB[p] = (byte)b;
                int dr = r - bgR, dg = g - bgG, db = b - bgB;
                int d = (int)Math.Sqrt(dr * dr + dg * dg + db * db);
                distMap[p] = (byte)Math.Min(255, d);
            }
        }

        // Flood-fill exterior dark background from border (barrier = silver/lit emblem ring with dist >= 22)
        bool[] exterior = new bool[w * h];
        int[] queue = new int[w * h];
        int qHead = 0, qTail = 0;
        Action<int, int> tryPush = (px, py) =>
        {
            int p = py * w + px;
            if (!exterior[p] && distMap[p] < 24)
            {
                exterior[p] = true;
                queue[qTail++] = p;
            }
        };
        for (int x = 0; x < w; x++) { tryPush(x, 0); tryPush(x, h - 1); }
        for (int y = 0; y < h; y++) { tryPush(0, y); tryPush(w - 1, y); }
        while (qHead < qTail)
        {
            int p = queue[qHead++];
            int px = p % w, py = p / w;
            if (px > 0) tryPush(px - 1, py);
            if (px + 1 < w) tryPush(px + 1, py);
            if (py > 0) tryPush(px, py - 1);
            if (py + 1 < h) tryPush(px, py + 1);
        }

        // Check whether the center lotus is still present (vs hollow exit ring after lotus fades)
        int centerBright = 0;
        int cRad = Math.Max(8, w / 12);
        int icx = w / 2, icy = h / 2;
        for (int y = icy - cRad; y <= icy + cRad; y++)
            for (int x = icx - cRad; x <= icx + cRad; x++)
                if (x >= 0 && x < w && y >= 0 && y < h && distMap[y * w + x] > 42) centerBright++;
        bool centerHasLotus = centerBright >= 18;

        // Compute clean RGBA output:
        // - Exterior dark pixels -> transparent (or soft unpremultiplied glow if slightly above bg noise)
        // - Enclosed interior pixels (inside the filigree circle) -> crisp opaque obsidian medallion while lotus is active, hollow when fading out!
        // - Bright ring/lotus/glow pixels -> high alpha + smooth unpremultiplied outer halo
        byte[] rgba = new byte[w * h * 4];
        double cx = w * 0.5, cy = h * 0.5;
        double maxR = Math.Min(w, h) * 0.49;
        for (int y = 0; y < h; y++)
        {
            for (int x = 0; x < w; x++)
            {
                int p = y * w + x;
                int r = srcR[p], g = srcG[p], b = srcB[p];
                int d = distMap[p];
                double rad = Math.Sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy));
                double edgeFade = rad > maxR * 0.90 ? Math.Max(0.0, 1.0 - (rad - maxR * 0.90) / (maxR * 0.10)) : 1.0;

                double a;
                int outR = r, outG = g, outB = b;
                if (!exterior[p] && centerHasLotus)
                {
                    // Inside the filigree medallion or on the emblem body itself:
                    // Check if near an exterior pixel (for smooth outer-glow edge feathering)
                    int extNeighbors = 0;
                    if (x > 0 && exterior[p - 1]) extNeighbors++;
                    if (x + 1 < w && exterior[p + 1]) extNeighbors++;
                    if (y > 0 && exterior[p - w]) extNeighbors++;
                    if (y + 1 < h && exterior[p + w]) extNeighbors++;

                    if (d < 55 && extNeighbors > 0)
                    {
                        // Outer soft glow pixel bordering background -> smooth unpremultiplied blend
                        a = Math.Max(0.0, Math.Min(1.0, (d - 8.0) / 52.0));
                        if (a > 0.02)
                        {
                            outR = ClampByte((r - bgR * (1.0 - a)) / a);
                            outG = ClampByte((g - bgG * (1.0 - a)) / a);
                            outB = ClampByte((b - bgB * (1.0 - a)) / a);
                        }
                    }
                    else if (d < 18)
                    {
                        // Solid dark obsidian backing strictly enclosed inside the silver ring!
                        a = 0.88;
                        outR = Math.Max(10, r - 6);
                        outG = Math.Max(10, g - 6);
                        outB = Math.Max(12, b - 4);
                    }
                    else
                    {
                        a = Math.Min(1.0, 0.72 + (d - 18.0) / 48.0);
                        if (a < 0.99 && d < 64)
                        {
                            outR = ClampByte((r - bgR * (1.0 - a)) / a);
                            outG = ClampByte((g - bgG * (1.0 - a)) / a);
                            outB = ClampByte((b - bgB * (1.0 - a)) / a);
                        }
                    }
                }
                else
                {
                    // Exterior background region: smooth subtle outer radiance above noise floor (d=7)
                    a = d <= 7 ? 0.0 : Math.Min(1.0, (d - 7.0) / 42.0);
                    if (a > 0.02)
                    {
                        outR = ClampByte((r - bgR * (1.0 - a)) / a);
                        outG = ClampByte((g - bgG * (1.0 - a)) / a);
                        outB = ClampByte((b - bgB * (1.0 - a)) / a);
                    }
                    else
                    {
                        outR = outG = outB = 0;
                    }
                }

                a *= edgeFade;
                int o = p * 4;
                rgba[o] = (byte)outR;
                rgba[o + 1] = (byte)outG;
                rgba[o + 2] = (byte)outB;
                rgba[o + 3] = ClampByte(a * 255.0);
            }
        }
        return rgba;
    }

    /// <summary>
    /// Cinema-grade Green-Screen Chroma Key + Green Spill Suppression (for VALORANT Clove hands & FPS overlays).
    /// Masks out optional top-right video watermark corner cleanly.
    /// </summary>
    private static byte[] KeyGreenScreen(byte[] bgra, int vw, int vh, int cropX, int cropY, int w, int h, int wmRight, int wmTop)
    {
        // Sample exact green-screen color from clean top-left pixel
        int s0 = (8 * vw + 8) * 4;
        double keyB = bgra[s0], keyG = bgra[s0 + 1], keyR = bgra[s0 + 2];

        byte[] rgba = new byte[w * h * 4];
        for (int y = 0; y < h; y++)
        {
            int sy = cropY + y;
            int sRow = sy * vw;
            int dRow = y * w;
            for (int x = 0; x < w; x++)
            {
                int sx = cropX + x;
                int o = (dRow + x) * 4;
                if (sx < 0 || sx >= vw || sy < 0 || sy >= vh) continue;
                // Mask out top-right Bilibili watermark corner cleanly
                if (wmRight > 0 && sx >= vw - wmRight && sy <= wmTop) continue;

                int sIdx = (sRow + sx) * 4;
                double b = bgra[sIdx], g = bgra[sIdx + 1], r = bgra[sIdx + 2];
                double maxRB = Math.Max(r, b);
                double gExcess = g - maxRB;

                // Distance in chroma space to key green
                double dr = r - keyR, dg = g - keyG, db = b - keyB;
                double keyDist = Math.Sqrt(dr * dr + dg * dg + db * db);

                // Smooth alpha ramp: pure green (gExcess > 65 & g > 130) -> 0; non-green (gExcess < 16) -> 1
                double alpha;
                if (gExcess <= 12.0 && keyDist > 85.0)
                {
                    alpha = 1.0;
                }
                else if (gExcess >= 62.0 && g > 125.0)
                {
                    alpha = 0.0;
                }
                else
                {
                    double aExcess = 1.0 - Math.Max(0.0, Math.Min(1.0, (gExcess - 12.0) / 50.0));
                    double aDist = Math.Max(0.0, Math.Min(1.0, (keyDist - 60.0) / 85.0));
                    alpha = Math.Max(aExcess, aDist * 0.85);
                    if (gExcess > 38.0 && g > 130.0) alpha = Math.Min(alpha, aExcess);
                }

                if (alpha <= 0.015)
                {
                    rgba[o] = rgba[o + 1] = rgba[o + 2] = rgba[o + 3] = 0;
                    continue;
                }

                // Aggressive green-spill suppression (eliminates bright green rim halos on white sleeves & glowing purple smoke!)
                double outR = r, outG = g, outB = b;
                if (outG > maxRB)
                {
                    double spill = outG - maxRB;
                    double keep = alpha > 0.85 ? 0.15 : 0.0;
                    outG = maxRB + spill * keep;
                    // Subtle luminance recovery in purple/white highlights
                    double lift = spill * 0.12 * alpha;
                    outR = Math.Min(255.0, outR + lift);
                    outB = Math.Min(255.0, outB + lift);
                }

                rgba[o] = ClampByte(outR);
                rgba[o + 1] = ClampByte(outG);
                rgba[o + 2] = ClampByte(outB);
                rgba[o + 3] = ClampByte(alpha * 255.0);
            }
        }
        return rgba;
    }

    /// <summary>Premultiplied-alpha area averaging downsampler — ZERO dark or green edge halo!</summary>
    private static byte[] DownsamplePremul(byte[] src, int sw, int sh, int dw, int dh)
    {
        byte[] dst = new byte[dw * dh * 4];
        double scaleX = sw / (double)dw;
        double scaleY = sh / (double)dh;
        for (int dy = 0; dy < dh; dy++)
        {
            double sy0 = dy * scaleY, sy1 = (dy + 1) * scaleY;
            int iy0 = Math.Max(0, (int)Math.Floor(sy0));
            int iy1 = Math.Min(sh, (int)Math.Ceiling(sy1));
            for (int dx = 0; dx < dw; dx++)
            {
                double sx0 = dx * scaleX, sx1 = (dx + 1) * scaleX;
                int ix0 = Math.Max(0, (int)Math.Floor(sx0));
                int ix1 = Math.Min(sw, (int)Math.Ceiling(sx1));
                double sumR = 0, sumG = 0, sumB = 0, sumA = 0, sumW = 0;
                for (int sy = iy0; sy < iy1; sy++)
                {
                    double wy = Math.Min(sy + 1.0, sy1) - Math.Max((double)sy, sy0);
                    if (wy <= 0) continue;
                    int sRow = sy * sw;
                    for (int sx = ix0; sx < ix1; sx++)
                    {
                        double wx = Math.Min(sx + 1.0, sx1) - Math.Max((double)sx, sx0);
                        if (wx <= 0) continue;
                        double w = wx * wy;
                        int i = (sRow + sx) * 4;
                        double a = src[i + 3] / 255.0;
                        sumR += src[i] * a * w;
                        sumG += src[i + 1] * a * w;
                        sumB += src[i + 2] * a * w;
                        sumA += a * w;
                        sumW += w;
                    }
                }
                int o = (dy * dw + dx) * 4;
                if (sumW > 0 && sumA > 1e-5)
                {
                    double avgA = sumA / sumW;
                    dst[o] = ClampByte(sumR / sumA);
                    dst[o + 1] = ClampByte(sumG / sumA);
                    dst[o + 2] = ClampByte(sumB / sumA);
                    dst[o + 3] = ClampByte(avgA * 255.0);
                }
            }
        }
        return dst;
    }

    private static void Blit(byte[] cell, int cw, int ch, byte[] sheet, int sheetW, int gx, int gy)
    {
        for (int y = 0; y < ch; y++)
        {
            Buffer.BlockCopy(cell, y * cw * 4, sheet, ((gy + y) * sheetW + gx) * 4, cw * 4);
        }
    }

    private static void SavePng(byte[] rgba, int w, int h, string outPath)
    {
        string dir = Path.GetDirectoryName(outPath);
        if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
        using (Bitmap bmp = new Bitmap(w, h, PixelFormat.Format32bppArgb))
        {
            BitmapData data = bmp.LockBits(new Rectangle(0, 0, w, h), ImageLockMode.WriteOnly, PixelFormat.Format32bppArgb);
            try
            {
                byte[] bgra = new byte[w * h * 4];
                for (int i = 0; i < rgba.Length; i += 4)
                {
                    bgra[i] = rgba[i + 2];     // B
                    bgra[i + 1] = rgba[i + 1]; // G
                    bgra[i + 2] = rgba[i];     // R
                    bgra[i + 3] = rgba[i + 3]; // A
                }
                for (int y = 0; y < h; y++)
                {
                    Marshal.Copy(bgra, y * w * 4, new IntPtr(data.Scan0.ToInt64() + (long)y * data.Stride), w * 4);
                }
            }
            finally
            {
                bmp.UnlockBits(data);
            }
            bmp.Save(outPath, ImageFormat.Png);
        }
    }

    private static byte ClampByte(double v)
    {
        if (v <= 0) return 0;
        if (v >= 255) return 255;
        return (byte)Math.Round(v);
    }
}
