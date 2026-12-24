package com.hj.docscan.core;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * 纯 Java JPEG 编码器（不依赖 Android 与第三方库，桌面 JVM 可直接校验）。
 *
 * <p>v2 优化编码（默认）：4:2:0 色度抽样 + 动态最优 Huffman 表（optimize），
 * 标准 Baseline JFIF，任何 JPEG 解码器均可读取。相比 v1 的 4:4:4 固定表，
 * 在文档文字锐度几乎不变的前提下显著减小文件体积。
 *
 * <p>保留 {@code encode444} 供对照/高保真场景使用（显式 4:4:4 固定标准表）。
 */
public final class JpegEncoder {
    private JpegEncoder() {}

    /** Zigzag 顺序对应的自然索引 row*8+col。 */
    private static final int[] ZIGZAG = {
            0, 1, 8, 16, 9, 2, 3, 10,
            17, 24, 32, 25, 18, 11, 4, 5,
            12, 19, 26, 33, 40, 48, 41, 34,
            27, 20, 13, 6, 7, 14, 21, 28,
            35, 42, 49, 56, 57, 50, 43, 36,
            29, 22, 15, 23, 30, 37, 44, 51,
            58, 59, 52, 45, 38, 31, 39, 46,
            53, 60, 61, 54, 47, 55, 62, 63
    };

    /** 标准亮度量化表（自然顺序）。 */
    private static final int[] QLUM_BASE = {
            16, 11, 10, 16, 24, 40, 51, 61,
            12, 12, 14, 19, 26, 58, 60, 55,
            14, 13, 16, 24, 40, 57, 69, 56,
            14, 17, 22, 29, 51, 87, 80, 62,
            18, 22, 37, 56, 68, 109, 103, 77,
            24, 35, 55, 64, 81, 104, 113, 92,
            49, 64, 78, 87, 103, 121, 120, 101,
            72, 92, 95, 98, 112, 100, 103, 99
    };

    /** 标准色度量化表（自然顺序）。 */
    private static final int[] QCHR_BASE = {
            17, 18, 24, 47, 99, 99, 99, 99,
            18, 21, 26, 66, 99, 99, 99, 99,
            24, 26, 56, 99, 99, 99, 99, 99,
            47, 66, 99, 99, 99, 99, 99, 99,
            99, 99, 99, 99, 99, 99, 99, 99,
            99, 99, 99, 99, 99, 99, 99, 99,
            99, 99, 99, 99, 99, 99, 99, 99,
            99, 99, 99, 99, 99, 99, 99, 99
    };

    private static final int[] DC_LUM_BITS = {0, 1, 5, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0};
    private static final int[] DC_CHR_BITS = {0, 3, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0};
    private static final int[] AC_LUM_BITS = {0, 2, 1, 3, 3, 2, 4, 3, 5, 5, 4, 4, 0, 0, 1, 0x7d};
    private static final int[] AC_CHR_BITS = {0, 2, 1, 2, 4, 4, 3, 4, 7, 5, 4, 4, 0, 1, 2, 0x77};

    private static final int[] DC_VALUES = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11};

    private static final int[] AC_LUM_VALUES = {
            0x01, 0x02, 0x03, 0x00, 0x04, 0x11, 0x05, 0x12,
            0x21, 0x31, 0x41, 0x06, 0x13, 0x51, 0x61, 0x07,
            0x22, 0x71, 0x14, 0x32, 0x81, 0x91, 0xa1, 0x08,
            0x23, 0x42, 0xb1, 0xc1, 0x15, 0x52, 0xd1, 0xf0,
            0x24, 0x33, 0x62, 0x72, 0x82, 0x09, 0x0a, 0x16,
            0x17, 0x18, 0x19, 0x1a, 0x25, 0x26, 0x27, 0x28,
            0x29, 0x2a, 0x34, 0x35, 0x36, 0x37, 0x38, 0x39,
            0x3a, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48, 0x49,
            0x4a, 0x53, 0x54, 0x55, 0x56, 0x57, 0x58, 0x59,
            0x5a, 0x63, 0x64, 0x65, 0x66, 0x67, 0x68, 0x69,
            0x6a, 0x73, 0x74, 0x75, 0x76, 0x77, 0x78, 0x79,
            0x7a, 0x83, 0x84, 0x85, 0x86, 0x87, 0x88, 0x89,
            0x8a, 0x92, 0x93, 0x94, 0x95, 0x96, 0x97, 0x98,
            0x99, 0x9a, 0xa2, 0xa3, 0xa4, 0xa5, 0xa6, 0xa7,
            0xa8, 0xa9, 0xaa, 0xb2, 0xb3, 0xb4, 0xb5, 0xb6,
            0xb7, 0xb8, 0xb9, 0xba, 0xc2, 0xc3, 0xc4, 0xc5,
            0xc6, 0xc7, 0xc8, 0xc9, 0xca, 0xd2, 0xd3, 0xd4,
            0xd5, 0xd6, 0xd7, 0xd8, 0xd9, 0xda, 0xe1, 0xe2,
            0xe3, 0xe4, 0xe5, 0xe6, 0xe7, 0xe8, 0xe9, 0xea,
            0xf1, 0xf2, 0xf3, 0xf4, 0xf5, 0xf6, 0xf7, 0xf8,
            0xf9, 0xfa
    };

    private static final int[] AC_CHR_VALUES = {
            0x00, 0x01, 0x02, 0x03, 0x11, 0x04, 0x05, 0x21,
            0x31, 0x06, 0x12, 0x41, 0x51, 0x07, 0x61, 0x71,
            0x13, 0x22, 0x32, 0x81, 0x08, 0x14, 0x42, 0x91,
            0xa1, 0xb1, 0xc1, 0x09, 0x23, 0x33, 0x52, 0xf0,
            0x15, 0x62, 0x72, 0xd1, 0x0a, 0x16, 0x24, 0x34,
            0xe1, 0x25, 0xf1, 0x17, 0x18, 0x19, 0x1a, 0x26,
            0x27, 0x28, 0x29, 0x2a, 0x35, 0x36, 0x37, 0x38,
            0x39, 0x3a, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48,
            0x49, 0x4a, 0x53, 0x54, 0x55, 0x56, 0x57, 0x58,
            0x59, 0x5a, 0x63, 0x64, 0x65, 0x66, 0x67, 0x68,
            0x69, 0x6a, 0x73, 0x74, 0x75, 0x76, 0x77, 0x78,
            0x79, 0x7a, 0x82, 0x83, 0x84, 0x85, 0x86, 0x87,
            0x88, 0x89, 0x8a, 0x92, 0x93, 0x94, 0x95, 0x96,
            0x97, 0x98, 0x99, 0x9a, 0xa2, 0xa3, 0xa4, 0xa5,
            0xa6, 0xa7, 0xa8, 0xa9, 0xaa, 0xb2, 0xb3, 0xb4,
            0xb5, 0xb6, 0xb7, 0xb8, 0xb9, 0xba, 0xc2, 0xc3,
            0xc4, 0xc5, 0xc6, 0xc7, 0xc8, 0xc9, 0xca, 0xd2,
            0xd3, 0xd4, 0xd5, 0xd6, 0xd7, 0xd8, 0xd9, 0xda,
            0xe2, 0xe3, 0xe4, 0xe5, 0xe6, 0xe7, 0xe8, 0xe9,
            0xea, 0xf2, 0xf3, 0xf4, 0xf5, 0xf6, 0xf7, 0xf8,
            0xf9, 0xfa
    };

    private static final Huff HUFF_DC_LUM = new Huff(DC_LUM_BITS, DC_VALUES);
    private static final Huff HUFF_DC_CHR = new Huff(DC_CHR_BITS, DC_VALUES);
    private static final Huff HUFF_AC_LUM = new Huff(AC_LUM_BITS, AC_LUM_VALUES);
    private static final Huff HUFF_AC_CHR = new Huff(AC_CHR_BITS, AC_CHR_VALUES);

    /** 1D DCT 基：C(u)*cos((2x+1)uπ/16)，C(0)=1/√2。 */
    private static final double[][] COS = new double[8][8];
    static {
        for (int u = 0; u < 8; u++) {
            double c = u == 0 ? 1.0 / Math.sqrt(2.0) : 1.0;
            for (int x = 0; x < 8; x++) COS[u][x] = c * Math.cos((2 * x + 1) * u * Math.PI / 16.0);
        }
    }

    private static final class Huff {
        final int[] bits = new int[16];
        final int[] vals;
        final int[] code = new int[256];
        final int[] len = new int[256];

        Huff(int[] bits, int[] vals) {
            System.arraycopy(bits, 0, this.bits, 0, 16);
            this.vals = Arrays.copyOf(vals, vals.length);
            int c = 0, k = 0;
            for (int l = 1; l <= 16; l++) {
                for (int i = 0; i < bits[l - 1]; i++) {
                    int v = vals[k++] & 255;
                    code[v] = c;
                    len[v] = l;
                    c++;
                }
                c <<= 1;
            }
        }
    }

    private static final class BitWriter {
        final ByteArrayOutputStream out;
        int buf = 0, n = 0;

        BitWriter(ByteArrayOutputStream out) { this.out = out; }

        void write(int value, int length) {
            for (int i = length - 1; i >= 0; i--) put((value >> i) & 1);
        }

        private void put(int b) {
            buf = (buf << 1) | b;
            n++;
            if (n == 8) {
                int v = buf & 255;
                out.write(v);
                if (v == 0xFF) out.write(0);   // 字节填充
                buf = 0;
                n = 0;
            }
        }

        void flush() { while (n > 0) put(0); }
    }

    /** 编码为 JPEG 字节流（默认 4:2:0 + 动态 Huffman 优化编码）。quality 1..100。 */
    public static byte[] encode(Img im, int quality) {
        return encode(im, quality, true);
    }

    /** subsampling420=true：4:2:0 + 优化 Huffman；false：旧 4:4:4 固定标准表。 */
    public static byte[] encode(Img im, int quality, boolean subsampling420) {
        return encode(im, quality, subsampling420, subsampling420);
    }

    /** optimize 仅对 4:2:0 生效：true 用动态 Huffman 表，false 用固定标准表。 */
    public static byte[] encode(Img im, int quality, boolean subsampling420, boolean optimize) {
        return subsampling420 ? encode420(im, quality, optimize) : encode444(im, quality);
    }

    /** 旧版 4:4:4 Baseline 编码（保留作画质对照）。 */
    public static byte[] encode444(Img im, int quality) {
        int[][] qt = quantTables(quality);
        int[] ql = qt[0], qc = qt[1];

        ByteArrayOutputStream os = new ByteArrayOutputStream(Math.max(4096, im.w * im.h / 4));
        marker(os, 0xFFD8);
        writeApp0(os);
        writeDqt(os, 0, ql);
        writeDqt(os, 1, qc);
        writeSof0(os, im.h, im.w, false);
        writeDht(os, 0x00, HUFF_DC_LUM.bits, HUFF_DC_LUM.vals);
        writeDht(os, 0x10, HUFF_AC_LUM.bits, HUFF_AC_LUM.vals);
        writeDht(os, 0x01, HUFF_DC_CHR.bits, HUFF_DC_CHR.vals);
        writeDht(os, 0x11, HUFF_AC_CHR.bits, HUFF_AC_CHR.vals);
        writeSos(os);

        BitWriter bits = new BitWriter(os);
        double[] block = new double[192], coef = new double[64], tmp = new double[64];
        int[] qcoef = new int[64];
        int[] prevDc = {0, 0, 0};
        int w = im.w, h = im.h;
        int blocksX = (w + 7) / 8, blocksY = (h + 7) / 8;

        for (int by = 0; by < blocksY; by++) {
            for (int bx = 0; bx < blocksX; bx++) {
                int x0 = bx * 8, y0 = by * 8;
                fillBlocks(im, x0, y0, block);
                for (int comp = 0; comp < 3; comp++) {
                    fdct(block, comp, coef, tmp);
                    int[] q = comp == 0 ? ql : qc;
                    for (int z = 0; z < 64; z++) qcoef[z] = (int) Math.round(coef[ZIGZAG[z]] / q[z]);
                    emitBlock(bits, qcoef, comp, prevDc,
                            comp == 0 ? HUFF_DC_LUM : HUFF_DC_CHR,
                            comp == 0 ? HUFF_AC_LUM : HUFF_AC_CHR);
                }
            }
        }
        bits.flush();
        marker(os, 0xFFD9);
        return os.toByteArray();
    }

    /**
     * 4:2:0 + 动态 Huffman（optimize）编码：
     * 第一遍计算所有 MCU 的量化系数并统计 4 张 Huffman 表的符号频数，
     * 据频数生成长度 ≤16 的最优码表，第二遍输出熵编码流。
     */
    private static byte[] encode420(Img im, int quality, boolean optimize) {
        int[][] qt = quantTables(quality);
        int[] ql = qt[0], qc = qt[1];
        int w = im.w, h = im.h;
        int cw = (w + 1) >> 1, ch = (h + 1) >> 1;
        int mcusX = (w + 15) >> 4, mcusY = (h + 15) >> 4;
        int chromaX = (cw + 7) >> 3, chromaY = (ch + 7) >> 3;
        int mcuCount = mcusX * mcusY;
        int[] coeffs = new int[mcuCount * 6 * 64];   // 每 MCU：4×Y + Cb + Cr

        double[] block = new double[64], coef = new double[64], tmp = new double[64];
        int[] qcoef = new int[64];
        int[] prevDc = {0, 0, 0};
        int[] fDcL = new int[256], fAcL = new int[256], fDcC = new int[256], fAcC = new int[256];

        int pos = 0;
        for (int my = 0; my < mcusY; my++) {
            for (int mx = 0; mx < mcusX; mx++) {
                int x0 = mx << 4, y0 = my << 4;
                for (int by = 0; by < 2; by++) {
                    for (int bx = 0; bx < 2; bx++) {
                        fillLuma(im, x0 + (bx << 3), y0 + (by << 3), block);
                        fdct(block, 0, coef, tmp);
                        for (int z = 0; z < 64; z++) qcoef[z] = (int) Math.round(coef[ZIGZAG[z]] / ql[z]);
                        System.arraycopy(qcoef, 0, coeffs, pos, 64);
                        collectBlock(qcoef, 0, prevDc, fDcL, fAcL);
                        pos += 64;
                    }
                }
                int cx = Math.min(mx, chromaX - 1), cy = Math.min(my, chromaY - 1);
                for (int comp = 1; comp < 3; comp++) {
                    fillChroma(im, cx << 3, cy << 3, comp, block);
                    fdct(block, 0, coef, tmp);
                    for (int z = 0; z < 64; z++) qcoef[z] = (int) Math.round(coef[ZIGZAG[z]] / qc[z]);
                    System.arraycopy(qcoef, 0, coeffs, pos, 64);
                    collectBlock(qcoef, comp, prevDc, fDcC, fAcC);
                    pos += 64;
                }
            }
        }

        Huff dcL = optimize ? buildOptimalHuff(fDcL) : null;
        Huff acL = optimize ? buildOptimalHuff(fAcL) : null;
        Huff dcC = optimize ? buildOptimalHuff(fDcC) : null;
        Huff acC = optimize ? buildOptimalHuff(fAcC) : null;
        if (dcL == null || acL == null || dcC == null || acC == null) {
            dcL = HUFF_DC_LUM; acL = HUFF_AC_LUM; dcC = HUFF_DC_CHR; acC = HUFF_AC_CHR;
        }

        ByteArrayOutputStream os = new ByteArrayOutputStream(Math.max(4096, w * h / 5));
        marker(os, 0xFFD8);
        writeApp0(os);
        writeDqt(os, 0, ql);
        writeDqt(os, 1, qc);
        writeSof0(os, h, w, true);
        writeDht(os, 0x00, dcL.bits, dcL.vals);
        writeDht(os, 0x10, acL.bits, acL.vals);
        writeDht(os, 0x01, dcC.bits, dcC.vals);
        writeDht(os, 0x11, acC.bits, acC.vals);
        writeSos(os);

        BitWriter bits = new BitWriter(os);
        prevDc[0] = prevDc[1] = prevDc[2] = 0;
        for (int i = 0; i < mcuCount; i++) {
            int base = i * 6 * 64;
            for (int b = 0; b < 6; b++) {
                System.arraycopy(coeffs, base + b * 64, qcoef, 0, 64);
                int comp = b < 4 ? 0 : b - 3;   // 0..3 -> Y(0), 4 -> Cb(1), 5 -> Cr(2)
                emitBlock(bits, qcoef, comp, prevDc,
                        comp == 0 ? dcL : dcC,
                        comp == 0 ? acL : acC);
            }
        }
        bits.flush();
        marker(os, 0xFFD9);
        return os.toByteArray();
    }

    private static int[][] quantTables(int quality) {
        int q = Math.max(1, Math.min(100, quality));
        int scale = q < 50 ? 5000 / q : 200 - 2 * q;
        int[] ql = new int[64], qc = new int[64];
        for (int z = 0; z < 64; z++) {
            ql[z] = clampQ((QLUM_BASE[ZIGZAG[z]] * scale + 50) / 100);
            qc[z] = clampQ((QCHR_BASE[ZIGZAG[z]] * scale + 50) / 100);
        }
        return new int[][]{ql, qc};
    }

    /** 取 8x8 亮度块（level-shifted）到 block[0..63]。 */
    private static void fillLuma(Img im, int x0, int y0, double[] block) {
        int w = im.w, h = im.h;
        for (int dy = 0; dy < 8; dy++) {
            int yy = Math.min(y0 + dy, h - 1);
            int row = yy * w;
            for (int dx = 0; dx < 8; dx++) {
                int c = im.px[row + Math.min(x0 + dx, w - 1)];
                block[dy * 8 + dx] = 0.299 * Img.red(c) + 0.587 * Img.green(c)
                        + 0.114 * Img.blue(c) - 128.0;
            }
        }
    }

    /** 取 8x8 色度块（2x2 平均下采样，不 level-shift）到 block[0..63]。 */
    private static void fillChroma(Img im, int cx0, int cy0, int comp, double[] block) {
        int w = im.w, h = im.h, cw = (w + 1) >> 1, ch = (h + 1) >> 1;
        for (int dy = 0; dy < 8; dy++) {
            int cy = Math.min(cy0 + dy, ch - 1);
            for (int dx = 0; dx < 8; dx++) {
                int cx = Math.min(cx0 + dx, cw - 1);
                double sum = 0;
                for (int oy = 0; oy < 2; oy++) {
                    int yy = Math.min((cy << 1) + oy, h - 1);
                    int row = yy * w;
                    for (int ox = 0; ox < 2; ox++) {
                        int c = im.px[row + Math.min((cx << 1) + ox, w - 1)];
                        int r = Img.red(c), g = Img.green(c), b = Img.blue(c);
                        sum += comp == 1 ? (-0.168736 * r - 0.331264 * g + 0.5 * b)
                                : (0.5 * r - 0.418688 * g - 0.081312 * b);
                    }
                }
                block[dy * 8 + dx] = sum * 0.25;
            }
        }
    }

    /** 取 8x8 块，三个分量的 level-shifted 值连续放在 block[0..191]（分量*64）。 */
    private static void fillBlocks(Img im, int x0, int y0, double[] block) {
        int w = im.w, h = im.h;
        for (int dy = 0; dy < 8; dy++) {
            int yy = Math.min(y0 + dy, h - 1);
            int row = yy * w;
            for (int dx = 0; dx < 8; dx++) {
                int c = im.px[row + Math.min(x0 + dx, w - 1)];
                double r = Img.red(c), g = Img.green(c), b = Img.blue(c);
                int p = dy * 8 + dx;
                block[p] = 0.299 * r + 0.587 * g + 0.114 * b - 128.0;                    // Y
                block[64 + p] = -0.168736 * r - 0.331264 * g + 0.5 * b;                    // Cb
                block[128 + p] = 0.5 * r - 0.418688 * g - 0.081312 * b;                    // Cr
            }
        }
    }

    /** 分离式 8x8 FDCT，结果写 coef[0..63]（自然顺序 row*8+col）。 */
    private static void fdct(double[] in, int comp, double[] coef, double[] tmp) {
        int off = comp * 64;
        for (int v = 0; v < 8; v++) {
            for (int x = 0; x < 8; x++) {
                double s = 0;
                for (int y = 0; y < 8; y++) s += in[off + y * 8 + x] * COS[v][y];
                tmp[v * 8 + x] = s;
            }
        }
        for (int u = 0; u < 8; u++) {
            for (int v = 0; v < 8; v++) {
                double s = 0;
                for (int x = 0; x < 8; x++) s += tmp[v * 8 + x] * COS[u][x];
                coef[v * 8 + u] = s * 0.25;
            }
        }
    }

    /** 统计一个块的 DC/AC 符号频数（与 emitBlock 完全同序）。 */
    private static void collectBlock(int[] q, int comp, int[] prevDc, int[] fDc, int[] fAc) {
        int diff = q[0] - prevDc[comp];
        prevDc[comp] = q[0];
        int cat = bitLength(Math.abs(diff));
        fDc[cat]++;
        int run = 0;
        for (int z = 1; z < 64; z++) {
            int c = q[z];
            if (c == 0) { run++; continue; }
            while (run > 15) { fAc[0xF0]++; run -= 16; }
            int n = bitLength(Math.abs(c));
            fAc[(run << 4) | n]++;
            run = 0;
        }
        if (run > 0) fAc[0x00]++;
    }

    private static void emitBlock(BitWriter w, int[] q, int comp, int[] prevDc, Huff dc, Huff ac) {
        int diff = q[0] - prevDc[comp];
        prevDc[comp] = q[0];
        int cat = bitLength(Math.abs(diff));
        emit(w, dc, cat);
        if (cat > 0) w.write(diff < 0 ? diff + (1 << cat) - 1 : diff, cat);

        int run = 0;
        for (int z = 1; z < 64; z++) {
            int c = q[z];
            if (c == 0) { run++; continue; }
            while (run > 15) { emit(w, ac, 0xF0); run -= 16; }
            int n = bitLength(Math.abs(c));
            emit(w, ac, (run << 4) | n);
            w.write(c < 0 ? c + (1 << n) - 1 : c, n);
            run = 0;
        }
        if (run > 0) emit(w, ac, 0x00);     // EOB
    }

    /**
     * 由频数构造长度受限（≤16 bit）的最优 Huffman 表（标准合并树）。
     * 满树会产生 JPEG 保留的全 1 码字（0xFFFF），此时把最低频的非 16 位符号
     * 码长 +1，使 Kraft < 1，保证标准解码器接受。
     */
    private static Huff buildOptimalHuff(int[] freq) {
        int n = 0;
        for (int i = 0; i < 256; i++) if (freq[i] > 0) n++;
        int[] bits = new int[16];
        int[] vals = new int[Math.max(1, n)];
        if (n == 0) { bits[0] = 1; vals[0] = 0; return new Huff(bits, vals); }
        if (n == 1) {
            for (int i = 0; i < 256; i++) if (freq[i] > 0) vals[0] = i;
            bits[0] = 1;
            return new Huff(bits, vals);
        }
        int[] sym = new int[n];
        long[] fr = new long[n];
        int k = 0;
        for (int i = 0; i < 256; i++) {
            if (freq[i] > 0) { sym[k] = i; fr[k] = freq[i]; k++; }
        }
        int[] len = huffmanLengths(fr);
        for (int guard = 0; guard < 24; guard++) {
            int maxLen = 0;
            for (int l : len) if (l > maxLen) maxLen = l;
            if (maxLen <= 16) break;
            long minOver = Long.MAX_VALUE;
            for (int i = 0; i < n; i++) if (len[i] > 16 && fr[i] < minOver) minOver = fr[i];
            for (int i = 0; i < n; i++) if (len[i] > 16) fr[i] = minOver + 1;
            len = huffmanLengths(fr);
        }
        int kraft = 0, pick = -1;
        for (int i = 0; i < n; i++) {
            if (len[i] > 16) return null;
            kraft += 1 << (16 - len[i]);
            if (len[i] < 16 && (pick < 0 || fr[i] < fr[pick])) pick = i;
        }
        if (kraft >= 65536 && pick >= 0) {
            len[pick]++;   // 牺牲一个最低频符号 1 位，留出码空间避免全 1 码
            kraft -= 1 << (16 - len[pick]);
        }
        if (kraft > 65536) return null;
        final int[] lens = len;
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> {
            if (lens[a] != lens[b]) return Integer.compare(lens[a], lens[b]);
            return Integer.compare(sym[a], sym[b]);
        });
        int idx = 0;
        for (int l = 1; l <= 16; l++) {
            for (int j = 0; j < n; j++) {
                if (len[order[j]] == l) { vals[idx++] = sym[order[j]]; bits[l - 1]++; }
            }
        }
        return new Huff(bits, Arrays.copyOf(vals, idx));
    }

    /** 标准 Huffman 合并树，返回 n 个符号的最优码长。 */
    private static int[] huffmanLengths(long[] fr) {
        int n = fr.length;
        long[] nodeFreq = new long[2 * n - 1];
        int[] left = new int[2 * n - 1], right = new int[2 * n - 1];
        boolean[] used = new boolean[2 * n - 1];
        for (int i = 0; i < n; i++) nodeFreq[i] = Math.max(1L, fr[i]);
        int next = n;
        while (next < 2 * n - 1) {
            int a = -1, b = -1;
            for (int i = 0; i < next; i++) {
                if (used[i]) continue;
                if (a < 0 || nodeFreq[i] < nodeFreq[a]) { b = a; a = i; }
                else if (b < 0 || nodeFreq[i] < nodeFreq[b]) b = i;
            }
            used[a] = true; used[b] = true;
            nodeFreq[next] = nodeFreq[a] + nodeFreq[b];
            left[next] = a; right[next] = b;
            next++;
        }
        int[] len = new int[n];
        int[] stack = new int[2 * n];
        int[] depth = new int[2 * n];
        int sp = 0;
        stack[sp] = 2 * n - 2; depth[sp++] = 0;
        while (sp > 0) {
            sp--;
            int node = stack[sp], d = depth[sp];
            if (node < n) len[node] = Math.max(1, d);
            else {
                stack[sp] = left[node];  depth[sp++] = d + 1;
                stack[sp] = right[node]; depth[sp++] = d + 1;
            }
        }
        return len;
    }

    private static void emit(BitWriter w, Huff h, int symbol) {
        int s = symbol & 255;
        if (h.len[s] == 0) throw new IllegalStateException("Missing Huffman symbol " + s);
        w.write(h.code[s], h.len[s]);
    }

    private static int bitLength(int v) {
        int n = 0;
        while (v > 0) { n++; v >>= 1; }
        return n;
    }

    private static int clampQ(int v) { return v < 1 ? 1 : (v > 255 ? 255 : v); }

    private static void marker(ByteArrayOutputStream os, int m) {
        os.write((m >> 8) & 255);
        os.write(m & 255);
    }

    private static void segLen(ByteArrayOutputStream os, int len) {
        os.write((len >> 8) & 255);
        os.write(len & 255);
    }

    private static void writeApp0(ByteArrayOutputStream os) {
        marker(os, 0xFFE0);
        segLen(os, 16);
        byte[] j = {'J', 'F', 'I', 'F', 0};
        os.write(j, 0, j.length);
        os.write(1); os.write(1);      // version 1.01
        os.write(0);                    // units: none
        os.write(0); os.write(1); os.write(0); os.write(1);   // X/Y density 1
        os.write(0); os.write(0);      // no thumbnail
    }

    private static void writeDqt(ByteArrayOutputStream os, int id, int[] q) {
        marker(os, 0xFFDB);
        segLen(os, 67);
        os.write(id);
        for (int z = 0; z < 64; z++) os.write(q[z]);
    }

    private static void writeSof0(ByteArrayOutputStream os, int height, int width, boolean sub420) {
        marker(os, 0xFFC0);
        segLen(os, 17);
        os.write(8);                                     // precision
        os.write((height >> 8) & 255); os.write(height & 255);
        os.write((width >> 8) & 255); os.write(width & 255);
        os.write(3);                                     // 3 components
        os.write(1); os.write(sub420 ? 0x22 : 0x11); os.write(0);   // Y
        os.write(2); os.write(0x11); os.write(1);                   // Cb
        os.write(3); os.write(0x11); os.write(1);                   // Cr
    }

    private static void writeDht(ByteArrayOutputStream os, int id, int[] bits, int[] vals) {
        marker(os, 0xFFC4);
        segLen(os, 2 + 1 + 16 + vals.length);
        os.write(id);
        for (int b : bits) os.write(b);
        for (int v : vals) os.write(v);
    }

    private static void writeSos(ByteArrayOutputStream os) {
        marker(os, 0xFFDA);
        segLen(os, 12);
        os.write(3);
        os.write(1); os.write(0x00);      // Y: DC0/AC0
        os.write(2); os.write(0x11);      // Cb: DC1/AC1
        os.write(3); os.write(0x11);      // Cr: DC1/AC1
        os.write(0); os.write(63); os.write(0);   // Ss, Se, Ah/Al
    }
}
