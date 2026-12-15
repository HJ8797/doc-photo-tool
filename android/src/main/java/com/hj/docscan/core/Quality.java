package com.hj.docscan.core;

/** 画质评估：SSIM（8x8 窗口平均）与 PSNR，用于"保质缩小"的硬约束。 */
public final class Quality {
    private Quality() {}

    private static final double C1 = 6.5025;    // (0.01*255)^2
    private static final double C2 = 58.5225;   // (0.03*255)^2

    /** 结构相似度，要求两图同尺寸；差异过大时返回 0。 */
    public static double ssim(Img a, Img b) {
        if (a.w != b.w || a.h != b.h || a.w < 2 || a.h < 2) return 0;
        int w = a.w, h = a.h;
        int[] ga = a.gray8(), gb = b.gray8();
        double total = 0;
        int windows = 0;
        for (int by = 0; by < h; by += 8) {
            for (int bx = 0; bx < w; bx += 8) {
                int bh = Math.min(8, h - by), bw2 = Math.min(8, w - bx);
                int n = bh * bw2;
                double ma = 0, mb = 0;
                for (int y = 0; y < bh; y++) {
                    int base = (by + y) * w + bx;
                    for (int x = 0; x < bw2; x++) { ma += ga[base + x]; mb += gb[base + x]; }
                }
                ma /= n; mb /= n;
                double va = 0, vb = 0, cov = 0;
                for (int y = 0; y < bh; y++) {
                    int base = (by + y) * w + bx;
                    for (int x = 0; x < bw2; x++) {
                        double da = ga[base + x] - ma, db = gb[base + x] - mb;
                        va += da * da; vb += db * db; cov += da * db;
                    }
                }
                va /= n; vb /= n; cov /= n;
                total += ((2 * ma * mb + C1) * (2 * cov + C2))
                        / ((ma * ma + mb * mb + C1) * (va + vb + C2));
                windows++;
            }
        }
        return windows == 0 ? 1.0 : total / windows;
    }

    /** 峰值信噪比（dB），RGB 三通道 MSE。 */
    public static double psnr(Img a, Img b) {
        if (a.w != b.w || a.h != b.h) return 0;
        long se = 0;
        long n = (long) a.w * a.h * 3;
        for (int i = 0; i < a.px.length; i++) {
            int x = a.px[i], y = b.px[i];
            long dr = Img.red(x) - Img.red(y);
            long dg = Img.green(x) - Img.green(y);
            long db = Img.blue(x) - Img.blue(y);
            se += dr * dr + dg * dg + db * db;
        }
        double mse = se / (double) n;
        return mse <= 0 ? 99.0 : 10.0 * Math.log10(255.0 * 255.0 / mse);
    }
}
