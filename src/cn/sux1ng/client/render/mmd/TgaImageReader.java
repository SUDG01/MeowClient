package cn.sux1ng.client.render.mmd;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * Pure-Java decoder for Truevision TGA ({@code .tga}) textures used by MikuMikuDance ({@code .pmx}) models,
 * plus unified fallback to {@link ImageIO} for PNG/JPG/BMP.
 * Supports uncompressed (type 2, 3) and RLE-compressed (type 10, 11) 8/16/24/32-bit TGA images
 * with automatic bottom-left / top-left origin orientation handling.
 */
public final class TgaImageReader {
    private static final int MAX_DIM = 2048;

    private TgaImageReader() {
    }

    public static BufferedImage read(String nameHint, byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 18) return null;
        boolean isTga = nameHint != null && nameHint.toLowerCase(java.util.Locale.ROOT).endsWith(".tga");
        BufferedImage img;
        if (isTga) {
            img = decodeTga(bytes);
        } else {
            img = ImageIO.read(new ByteArrayInputStream(bytes));
            if (img == null) {
                img = decodeTga(bytes);
            }
        }
        if (img == null) return null;
        return clampMaxSize(img);
    }

    public static BufferedImage decodeTga(byte[] data) {
        if (data == null || data.length < 18) return null;
        int idLen = data[0] & 0xFF;
        int colorMapType = data[1] & 0xFF;
        int imageType = data[2] & 0xFF;
        int colorMapLen = (data[5] & 0xFF) | ((data[6] & 0xFF) << 8);
        int colorMapEntryBits = data[7] & 0xFF;
        int width = (data[12] & 0xFF) | ((data[13] & 0xFF) << 8);
        int height = (data[14] & 0xFF) | ((data[15] & 0xFF) << 8);
        int bpp = data[16] & 0xFF;
        int descriptor = data[17] & 0xFF;

        if (width <= 0 || height <= 0 || width > 8192 || height > 8192) return null;
        int bytesPerPixel = bpp / 8;
        if (bytesPerPixel < 1 || bytesPerPixel > 4) return null;

        int offset = 18 + idLen;
        if (colorMapType != 0) {
            offset += colorMapLen * ((colorMapEntryBits + 7) / 8);
        }
        if (offset >= data.length) return null;

        int totalPixels = width * height;
        int[] argb = new int[totalPixels];
        boolean topOrigin = (descriptor & 0x20) != 0;
        boolean rightOrigin = (descriptor & 0x10) != 0;

        if (imageType == 2 || imageType == 3) {
            int p = offset;
            for (int i = 0; i < totalPixels && p + bytesPerPixel <= data.length; i++) {
                int color = readPixel(data, p, bytesPerPixel, imageType == 3);
                p += bytesPerPixel;
                writePixel(argb, i, width, height, topOrigin, rightOrigin, color);
            }
        } else if (imageType == 10 || imageType == 11) {
            int p = offset;
            int outIdx = 0;
            boolean gray = (imageType == 11);
            while (outIdx < totalPixels && p < data.length) {
                int header = data[p++] & 0xFF;
                int count = (header & 0x7F) + 1;
                if ((header & 0x80) != 0) {
                    if (p + bytesPerPixel > data.length) break;
                    int color = readPixel(data, p, bytesPerPixel, gray);
                    p += bytesPerPixel;
                    for (int k = 0; k < count && outIdx < totalPixels; k++) {
                        writePixel(argb, outIdx++, width, height, topOrigin, rightOrigin, color);
                    }
                } else {
                    for (int k = 0; k < count && outIdx < totalPixels && p + bytesPerPixel <= data.length; k++) {
                        int color = readPixel(data, p, bytesPerPixel, gray);
                        p += bytesPerPixel;
                        writePixel(argb, outIdx++, width, height, topOrigin, rightOrigin, color);
                    }
                }
            }
        } else {
            return null;
        }

        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, width, height, argb, 0, width);
        return img;
    }

    private static int readPixel(byte[] data, int p, int bpp, boolean gray) {
        if (gray) {
            int g = data[p] & 0xFF;
            int a = bpp >= 2 ? (data[p + 1] & 0xFF) : 255;
            return (a << 24) | (g << 16) | (g << 8) | g;
        }
        if (bpp == 4) {
            int b = data[p] & 0xFF;
            int g = data[p + 1] & 0xFF;
            int r = data[p + 2] & 0xFF;
            int a = data[p + 3] & 0xFF;
            return (a << 24) | (r << 16) | (g << 8) | b;
        }
        if (bpp == 3) {
            int b = data[p] & 0xFF;
            int g = data[p + 1] & 0xFF;
            int r = data[p + 2] & 0xFF;
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        if (bpp == 2) {
            int v = (data[p] & 0xFF) | ((data[p + 1] & 0xFF) << 8);
            int r = ((v >> 10) & 0x1F) * 255 / 31;
            int g = ((v >> 5) & 0x1F) * 255 / 31;
            int b = (v & 0x1F) * 255 / 31;
            int a = (v & 0x8000) != 0 ? 255 : 255;
            return (a << 24) | (r << 16) | (g << 8) | b;
        }
        int g = data[p] & 0xFF;
        return 0xFF000000 | (g << 16) | (g << 8) | g;
    }

    private static void writePixel(int[] out, int seqIdx, int w, int h, boolean topOrigin, boolean rightOrigin, int argb) {
        int sx = seqIdx % w;
        int sy = seqIdx / w;
        int dx = rightOrigin ? (w - 1 - sx) : sx;
        int dy = topOrigin ? sy : (h - 1 - sy);
        out[dy * w + dx] = argb;
    }

    private static BufferedImage clampMaxSize(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= MAX_DIM && h <= MAX_DIM && src.getType() == BufferedImage.TYPE_INT_ARGB) {
            return src;
        }
        int nw = w;
        int nh = h;
        if (nw > MAX_DIM || nh > MAX_DIM) {
            float s = Math.min(MAX_DIM / (float) nw, MAX_DIM / (float) nh);
            nw = Math.max(1, Math.round(nw * s));
            nh = Math.max(1, Math.round(nh * s));
        }
        BufferedImage dst = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = dst.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, nw, nh, null);
        g.dispose();
        return dst;
    }
}
