package com.hj.docscan.core;

import java.io.ByteArrayOutputStream;

/**
 * 纯 Java Baseline JPEG 编码器，显式 4:4:4（三个分量各 1x1 采样，不做色度抽样）。
 *
 * <p>Android 平台 {@code Bitmap.compress(JPEG, q)} 走 libjpeg 默认 4:2:0 色度抽样，
 * 彩色文字、红章、批注边缘会被抹成糊边且无法配置。本编码器自行完成
 * RGB→YCbCr、8x8 FDCT、量化、Zigzag、标准 Huffman 编码，写入标准 JFIF/APP0、
 * DQT(2 张表)、SOF0(3 分量 0x11)、DHT(4 张表)、SOS 段，任何 JPEG 解码器均可读取。
 *
 * <p>不依赖 Android 与第三方库，桌面 JVM 可直接用 ImageIO 校验。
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
        final int[] code = new int[256];
        final int[] len = new int[256];

        Huff(int[] bits, int[] vals) {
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

    /** 编码为 JPEG 字节流。quality 1..100，越大越好；始终 4:4:4。 */
    public static byte[] encode(Img im, int quality) {
        int q = Math.max(1, Math.min(100, quality));
        int scale = q < 50 ? 5000 / q : 200 - 2 * q;
        int[] ql = new int[64], qc = new int[64];
        for (int z = 0; z < 64; z++) {
            ql[z] = clampQ((QLUM_BASE[ZIGZAG[z]] * scale + 50) / 100);
            qc[z] = clampQ((QCHR_BASE[ZIGZAG[z]] * scale + 50) / 100);
        }

        ByteArrayOutputStream os = new ByteArrayOutputStream(Math.max(4096, im.w * im.h / 4));
        marker(os, 0xFFD8);                                  // SOI
        writeApp0(os);
        writeDqt(os, 0, ql);
        writeDqt(os, 1, qc);
        writeSof0(os, im.h, im.w);
        writeDht(os, 0x00, DC_LUM_BITS, DC_VALUES);
        writeDht(os, 0x10, AC_LUM_BITS, AC_LUM_VALUES);
        writeDht(os, 0x01, DC_CHR_BITS, DC_VALUES);
        writeDht(os, 0x11, AC_CHR_BITS, AC_CHR_VALUES);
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
                    int[] qt = comp == 0 ? ql : qc;
                    for (int z = 0; z < 64; z++) qcoef[z] = (int) Math.round(coef[ZIGZAG[z]] / qt[z]);
                    boolean lum = comp == 0;
                    encodeBlock(bits, qcoef, comp, prevDc,
                            lum ? HUFF_DC_LUM : HUFF_DC_CHR,
                            lum ? HUFF_AC_LUM : HUFF_AC_CHR);
                }
            }
        }
        bits.flush();
        marker(os, 0xFFD9);                                  // EOI
        return os.toByteArray();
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

    private static void encodeBlock(BitWriter w, int[] q, int comp, int[] prevDc, Huff dc, Huff ac) {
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

    private static void emit(BitWriter w, Huff h, int symbol) {
        w.write(h.code[symbol & 255], h.len[symbol & 255]);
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

    private static void writeSof0(ByteArrayOutputStream os, int height, int width) {
        marker(os, 0xFFC0);
        segLen(os, 17);
        os.write(8);                                     // precision
        os.write((height >> 8) & 255); os.write(height & 255);
        os.write((width >> 8) & 255); os.write(width & 255);
        os.write(3);                                     // 3 components
        os.write(1); os.write(0x11); os.write(0);        // Y: 1x1, quant 0
        os.write(2); os.write(0x11); os.write(1);        // Cb: 1x1, quant 1
        os.write(3); os.write(0x11); os.write(1);        // Cr: 1x1, quant 1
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
