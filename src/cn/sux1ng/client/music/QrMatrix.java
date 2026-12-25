package cn.sux1ng.client.music;

import java.nio.charset.StandardCharsets;

/**
 * Pure-Java ISO/IEC 18004 QR Code encoder (Byte mode, Error Correction Level M, Versions 1..6).
 * Generates a scannable module grid for NetEase Cloud Music login URLs (up to 106 UTF-8 bytes)
 * with zero external dependencies.
 */
public final class QrMatrix {
    // Version 1..6 total codewords and EC Level M parameters (single-block or 2-block RS)
    // Capacity in byte mode (ECC-M): V1=14, V2=26, V3=42, V4=62, V5=84, V6=106
    private static final int[] BYTE_CAP_M = {0, 14, 26, 42, 62, 84, 106};
    private static final int[] TOTAL_CODEWORDS = {0, 26, 44, 70, 100, 134, 172};
    private static final int[] EC_CODEWORDS_PER_BLOCK = {0, 10, 16, 26, 18, 24, 16};
    private static final int[] NUM_BLOCKS_M = {0, 1, 1, 1, 2, 2, 4};
    private static final int[][] ALIGN_POS = {
            {}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34}
    };

    private static final int[] GF_EXP = new int[512];
    private static final int[] GF_LOG = new int[256];

    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            GF_EXP[i] = x;
            GF_LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) x ^= 0x11D;
        }
        for (int i = 255; i < 512; i++) {
            GF_EXP[i] = GF_EXP[i - 255];
        }
    }

    public final int size;
    public final boolean[][] modules;

    private QrMatrix(int size, boolean[][] modules) {
        this.size = size;
        this.modules = modules;
    }

    public boolean get(int x, int y) {
        return x >= 0 && y >= 0 && x < size && y < size && modules[y][x];
    }

    /** Encodes a UTF-8 string (up to 106 bytes) into a scannable ECC-M QR matrix. */
    public static QrMatrix encode(String text) {
        if (text == null) text = "";
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int ver = -1;
        for (int v = 1; v <= 6; v++) {
            if (data.length <= BYTE_CAP_M[v]) {
                ver = v;
                break;
            }
        }
        if (ver < 0) {
            throw new IllegalArgumentException("QR payload too long for V1..V6 ECC-M: " + data.length + " bytes");
        }

        int totalCw = TOTAL_CODEWORDS[ver];
        int blocks = NUM_BLOCKS_M[ver];
        int ecPerBlock = EC_CODEWORDS_PER_BLOCK[ver];
        int dataCwTotal = totalCw - blocks * ecPerBlock;

        // 1. Build bit buffer: Mode=0100 (Byte), CharCount (8 bits for V1..V9), Data, Terminator, Pad
        BitBuf bits = new BitBuf();
        bits.append(0x4, 4);
        bits.append(data.length, 8);
        for (byte b : data) {
            bits.append(b & 0xFF, 8);
        }
        int capacityBits = dataCwTotal * 8;
        bits.append(0, Math.min(4, capacityBits - bits.length));
        while ((bits.length & 7) != 0) {
            bits.append(0, 1);
        }
        int padIdx = 0;
        while (bits.length < capacityBits) {
            bits.append((padIdx++ & 1) == 0 ? 0xEC : 0x11, 8);
        }
        byte[] dataCw = bits.toByteArray();

        // 2. Split into RS blocks, compute EC codewords, and interleave
        int shortBlockLen = dataCwTotal / blocks;
        int longBlockCount = dataCwTotal % blocks;
        int shortBlockCount = blocks - longBlockCount;

        byte[][] dataBlocks = new byte[blocks][];
        byte[][] ecBlocks = new byte[blocks][];
        int[] rsPoly = rsGeneratorPoly(ecPerBlock);
        int offset = 0;
        for (int b = 0; b < blocks; b++) {
            int len = shortBlockLen + (b < shortBlockCount ? 0 : 1);
            byte[] block = new byte[len];
            System.arraycopy(dataCw, offset, block, 0, len);
            offset += len;
            dataBlocks[b] = block;
            ecBlocks[b] = rsComputeRemainder(block, rsPoly);
        }

        byte[] interleaved = new byte[totalCw];
        int out = 0;
        int maxDataLen = shortBlockLen + (longBlockCount > 0 ? 1 : 0);
        for (int i = 0; i < maxDataLen; i++) {
            for (int b = 0; b < blocks; b++) {
                if (i < dataBlocks[b].length) interleaved[out++] = dataBlocks[b][i];
            }
        }
        for (int i = 0; i < ecPerBlock; i++) {
            for (int b = 0; b < blocks; b++) {
                interleaved[out++] = ecBlocks[b][i];
            }
        }

        // 3. Place function patterns and data bits on grid
        int sz = ver * 4 + 17;
        boolean[][] isFunc = new boolean[sz][sz];
        boolean[][] base = new boolean[sz][sz];
        drawFunctionPatterns(ver, sz, base, isFunc);
        placeDataBits(sz, base, isFunc, interleaved);

        // 4. Pick lowest-penalty mask (0..7)
        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        boolean[][] bestGrid = null;
        for (int mask = 0; mask < 8; mask++) {
            boolean[][] cand = cloneGrid(base);
            applyMask(sz, cand, isFunc, mask);
            drawFormatBits(sz, cand, 0 /* ECC-M = 00 */, mask);
            int pen = penaltyScore(sz, cand);
            if (pen < bestPenalty) {
                bestPenalty = pen;
                bestMask = mask;
                bestGrid = cand;
            }
        }
        if (bestGrid == null) {
            bestGrid = cloneGrid(base);
            drawFormatBits(sz, bestGrid, 0, bestMask);
        }
        return new QrMatrix(sz, bestGrid);
    }

    private static void drawFunctionPatterns(int ver, int sz, boolean[][] m, boolean[][] f) {
        // Timing patterns
        for (int i = 0; i < sz; i++) {
            setFunc(m, f, 6, i, (i & 1) == 0);
            setFunc(m, f, i, 6, (i & 1) == 0);
        }
        // 3 Finder patterns + separators
        drawFinder(m, f, sz, 3, 3);
        drawFinder(m, f, sz, sz - 4, 3);
        drawFinder(m, f, sz, 3, sz - 4);
        // Alignment patterns (V2..V6)
        int[] ap = ALIGN_POS[ver];
        for (int i = 0; i < ap.length; i++) {
            for (int j = 0; j < ap.length; j++) {
                if ((i == 0 && j == 0) || (i == 0 && j == ap.length - 1) || (i == ap.length - 1 && j == 0)) {
                    continue;
                }
                drawAlignment(m, f, ap[i], ap[j]);
            }
        }
        // Reserve format info strips + dark module
        drawFormatBits(sz, m, 0, 0);
        for (int i = 0; i <= 5; i++) { f[8][i] = true; f[i][8] = true; }
        f[8][7] = true; f[8][8] = true; f[7][8] = true;
        for (int i = 0; i < 8; i++) f[8][sz - 1 - i] = true;
        for (int i = 0; i < 7; i++) f[sz - 1 - i][8] = true;
        setFunc(m, f, 8, sz - 8, true);
    }

    private static void drawFinder(boolean[][] m, boolean[][] f, int sz, int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx, y = cy + dy;
                if (x < 0 || y < 0 || x >= sz || y >= sz) continue;
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFunc(m, f, x, y, dist != 2 && dist != 4);
            }
        }
    }

    private static void drawAlignment(boolean[][] m, boolean[][] f, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFunc(m, f, cx + dx, cy + dy, dist != 1);
            }
        }
    }

    private static void setFunc(boolean[][] m, boolean[][] f, int x, int y, boolean dark) {
        m[y][x] = dark;
        f[y][x] = true;
    }

    private static void placeDataBits(int sz, boolean[][] m, boolean[][] f, byte[] codewords) {
        int bitIdx = 0;
        int totalBits = codewords.length * 8;
        for (int right = sz - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < sz; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = (((right + 1) & 2) == 0);
                    int y = upward ? (sz - 1 - vert) : vert;
                    if (!f[y][x]) {
                        boolean dark = false;
                        if (bitIdx < totalBits) {
                            dark = (((codewords[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) != 0);
                            bitIdx++;
                        }
                        m[y][x] = dark;
                    }
                }
            }
        }
    }

    private static void applyMask(int sz, boolean[][] m, boolean[][] f, int mask) {
        for (int y = 0; y < sz; y++) {
            for (int x = 0; x < sz; x++) {
                if (f[y][x]) continue;
                boolean invert;
                switch (mask) {
                    case 0: invert = ((x + y) % 2 == 0); break;
                    case 1: invert = (y % 2 == 0); break;
                    case 2: invert = (x % 3 == 0); break;
                    case 3: invert = ((x + y) % 3 == 0); break;
                    case 4: invert = ((x / 3 + y / 2) % 2 == 0); break;
                    case 5: invert = ((x * y) % 2 + (x * y) % 3 == 0); break;
                    case 6: invert = ((((x * y) % 2 + (x * y) % 3) % 2) == 0); break;
                    case 7: invert = ((((x + y) % 2 + (x * y) % 3) % 2) == 0); break;
                    default: invert = false; break;
                }
                if (invert) m[y][x] = !m[y][x];
            }
        }
    }

    private static void drawFormatBits(int sz, boolean[][] m, int eccFormatBits, int mask) {
        // ECC-M format indicator = 00 (0), ECC-L = 01 (1), ECC-H = 10 (2), ECC-Q = 11 (3)
        int data = (eccFormatBits << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ (((rem >>> 9) & 1) * 0x537);
        }
        int bits = ((data << 10) | rem) ^ 0x5412;

        // First copy (top-left)
        for (int i = 0; i <= 5; i++) m[8][i] = bit(bits, i);
        m[8][7] = bit(bits, 6);
        m[8][8] = bit(bits, 7);
        m[7][8] = bit(bits, 8);
        for (int i = 9; i < 15; i++) m[14 - i][8] = bit(bits, i);

        // Second copy (bottom-left & top-right)
        for (int i = 0; i < 8; i++) m[sz - 1 - i][8] = bit(bits, i);
        for (int i = 8; i < 15; i++) m[8][sz - 15 + i] = bit(bits, i);
        m[sz - 8][8] = true;
    }

    private static boolean bit(int val, int idx) {
        return ((val >>> idx) & 1) != 0;
    }

    private static int penaltyScore(int sz, boolean[][] m) {
        int pen = 0;
        // Rule 1: adjacent runs >= 5
        for (int y = 0; y < sz; y++) {
            int run = 1;
            for (int x = 1; x < sz; x++) {
                if (m[y][x] == m[y][x - 1]) {
                    run++;
                    if (run == 5) pen += 3;
                    else if (run > 5) pen += 1;
                } else run = 1;
            }
        }
        for (int x = 0; x < sz; x++) {
            int run = 1;
            for (int y = 1; y < sz; y++) {
                if (m[y][x] == m[y - 1][x]) {
                    run++;
                    if (run == 5) pen += 3;
                    else if (run > 5) pen += 1;
                } else run = 1;
            }
        }
        // Rule 2: 2x2 blocks
        for (int y = 0; y < sz - 1; y++) {
            for (int x = 0; x < sz - 1; x++) {
                boolean c = m[y][x];
                if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) pen += 3;
            }
        }
        // Rule 4: dark ratio balance
        int dark = 0;
        for (int y = 0; y < sz; y++) for (int x = 0; x < sz; x++) if (m[y][x]) dark++;
        int total = sz * sz;
        int k = Math.abs(dark * 20 - total * 10) / total;
        pen += k * 10;
        return pen;
    }

    private static int[] rsGeneratorPoly(int degree) {
        int[] poly = new int[]{1};
        for (int i = 0; i < degree; i++) {
            int[] next = new int[poly.length + 1];
            int factor = GF_EXP[i];
            for (int j = 0; j < poly.length; j++) {
                next[j] ^= poly[j];
                next[j + 1] ^= gfMul(poly[j], factor);
            }
            poly = next;
        }
        return poly;
    }

    private static byte[] rsComputeRemainder(byte[] data, int[] gen) {
        int ecLen = gen.length - 1;
        int[] rem = new int[ecLen];
        for (byte b : data) {
            int factor = (b & 0xFF) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ecLen - 1);
            rem[ecLen - 1] = 0;
            if (factor != 0) {
                for (int i = 0; i < ecLen; i++) {
                    rem[i] ^= gfMul(gen[i + 1], factor);
                }
            }
        }
        byte[] out = new byte[ecLen];
        for (int i = 0; i < ecLen; i++) out[i] = (byte) rem[i];
        return out;
    }

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) return 0;
        return GF_EXP[GF_LOG[a] + GF_LOG[b]];
    }

    private static boolean[][] cloneGrid(boolean[][] src) {
        boolean[][] dst = new boolean[src.length][];
        for (int i = 0; i < src.length; i++) dst[i] = src[i].clone();
        return dst;
    }

    private static final class BitBuf {
        private byte[] buf = new byte[256];
        int length;

        void append(int value, int bitCount) {
            for (int i = bitCount - 1; i >= 0; i--) {
                int byteIdx = length >>> 3;
                if (byteIdx >= buf.length) {
                    byte[] grown = new byte[buf.length * 2];
                    System.arraycopy(buf, 0, grown, 0, buf.length);
                    buf = grown;
                }
                if (((value >>> i) & 1) != 0) {
                    buf[byteIdx] |= (byte) (1 << (7 - (length & 7)));
                }
                length++;
            }
        }

        byte[] toByteArray() {
            int bytes = (length + 7) >>> 3;
            byte[] out = new byte[bytes];
            System.arraycopy(buf, 0, out, 0, bytes);
            return out;
        }
    }
}
