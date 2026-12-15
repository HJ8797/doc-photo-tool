package com.hj.docscan.core;

/** 曝光、白平衡、CLAHE、锐化、颜色模式。 */
public final class Enhance {
    private Enhance() {}

    private static final double[] SRGB_LIN = new double[256];
    static {
        for (int v = 0; v < 256; v++) {
            double s = v / 255.0;
            SRGB_LIN[v] = s > 0.04045 ? Math.pow((s + 0.055) / 1.055, 2.4) : s / 12.92;
        }
    }

    private static double linearToSrgb(double l) {
        if (l <= 0) return 0;
        if (l >= 1) return 255;
        double v = l <= 0.0031308 ? 12.92 * l : 1.055 * Math.pow(l, 1 / 2.4) - 0.055;
        return v * 255;
    }

    private static double labL(int c) {
        double y = 0.2126 * SRGB_LIN[Img.red(c)] + 0.7152 * SRGB_LIN[Img.green(c)]
                + 0.0722 * SRGB_LIN[Img.blue(c)];
        double f = y > 0.008856 ? Math.cbrt(y) : 7.787 * y + 16.0 / 116.0;
        return 116 * f - 16;   // 0..100
    }

    private static int labL8(int c) { return Img.clamp((int) Math.round(labL(c) * 255 / 100)); }

    /** 高光百分位纸面白平衡：最亮 10% 拉向目标白，抵消偏黄/偏蓝。 */
    public static Img whiteBalance(Img s) { return whiteBalance(s, 235); }

    public static Img whiteBalance(Img s, double target) {
        int[] hist = new int[256];
        int[] lum = new int[s.px.length];
        for (int i = 0; i < s.px.length; i++) {
            int v = Img.lum(s.px[i]);
            lum[i] = v;
            hist[v]++;
        }
        int need = (int) (s.px.length * 0.10), acc = 0, p90 = 255;
        for (int v = 0; v < 256; v++) { acc += hist[v]; if (acc >= need) { p90 = v; break; } }
        long sb = 0, sg = 0, sr = 0;
        int n = 0;
        for (int i = 0; i < s.px.length; i++) {
            if (lum[i] >= p90) {
                int c = s.px[i];
                sb += Img.blue(c); sg += Img.green(c); sr += Img.red(c);
                n++;
            }
        }
        Img d = s.copy();
        if (n <= 100) return d;
        double[] gains = {
                gain(target / (sb / (double) n)),
                gain(target / (sg / (double) n)),
                gain(target / (sr / (double) n))
        };
        for (int i = 0; i < d.px.length; i++) {
            int c = d.px[i];
            d.px[i] = Img.rgb(
                    (int) (Img.red(c) * gains[2]),
                    (int) (Img.green(c) * gains[1]),
                    (int) (Img.blue(c) * gains[0]));
        }
        return d;
    }

    private static double gain(double g) { return Math.max(0.7, Math.min(2.5, g)); }

    /** LAB 的 L 通道做轻度 CLAHE（16x16 tiles）。 */
    public static Img claheL(Img s) { return claheL(s, 1.0); }

    public static Img claheL(Img s, double clip) {
        int w = s.w, h = s.h, n = w * h;
        int[] l8 = new int[n];
        for (int i = 0; i < n; i++) l8[i] = labL8(s.px[i]);

        final int gw = 16, gh = 16;
        int[][] maps = new int[gw * gh][256];
        for (int ty = 0; ty < gh; ty++) {
            int y0 = (int) ((long) ty * h / gh), y1 = (int) ((long) (ty + 1) * h / gh);
            for (int tx = 0; tx < gw; tx++) {
                int x0 = (int) ((long) tx * w / gw), x1 = (int) ((long) (tx + 1) * w / gw);
                int area = Math.max(1, (x1 - x0) * (y1 - y0));
                long[] hist = new long[256];
                for (int y = y0; y < y1; y++)
                    for (int x = x0; x < x1; x++) hist[l8[y * w + x]]++;
                long limit = (long) (clip * area / 256);
                if (limit < 1) limit = 1;
                long excess = 0;
                for (int v = 0; v < 256; v++) {
                    if (hist[v] > limit) { excess += hist[v] - limit; hist[v] = limit; }
                }
                long add = excess / 256;
                long cdf = 0;
                int[] map = maps[ty * gw + tx];
                for (int v = 0; v < 256; v++) {
                    cdf += hist[v] + add;
                    map[v] = Img.clamp((int) (cdf * 255 / area));
                }
            }
        }
        int[] lnew = new int[n];
        for (int y = 0; y < h; y++) {
            double gy = (y + 0.5) * gh / h - 0.5;
            if (gy < 0) gy = 0; else if (gy > gh - 1) gy = gh - 1;
            int ty0 = (int) gy, ty1 = Math.min(ty0 + 1, gh - 1);
            double fy = gy - ty0;
            for (int x = 0; x < w; x++) {
                double gx = (x + 0.5) * gw / w - 0.5;
                if (gx < 0) gx = 0; else if (gx > gw - 1) gx = gw - 1;
                int tx0 = (int) gx, tx1 = Math.min(tx0 + 1, gw - 1);
                double fx = gx - tx0;
                int v = l8[y * w + x];
                double a = maps[ty0 * gw + tx0][v] * (1 - fx) + maps[ty0 * gw + tx1][v] * fx;
                double b = maps[ty1 * gw + tx0][v] * (1 - fx) + maps[ty1 * gw + tx1][v] * fx;
                int v2 = Img.clamp((int) Math.round(a * (1 - fy) + b * fy));
                // 纸面高光区不做局部拉伸，避免低对比噪点被放大成网格状块效应
                if (v > 215) v2 = (int) Math.round(v * 0.6 + v2 * 0.4);
                lnew[y * w + x] = v2;
            }
        }

        Img d = s.copy();
        for (int i = 0; i < n; i++) {
            int c = s.px[i];
            double y = 0.2126 * SRGB_LIN[Img.red(c)] + 0.7152 * SRGB_LIN[Img.green(c)]
                    + 0.0722 * SRGB_LIN[Img.blue(c)];
            double ll = lnew[i] * 100.0 / 255.0;
            double f = (ll + 16) / 116.0;
            double y2 = f > 0.206893 ? f * f * f : (f - 16.0 / 116.0) / 7.787;
            double k = y > 1e-6 ? Math.max(0.2, Math.min(5.0, y2 / y)) : 1.0;
            d.px[i] = Img.rgb(
                    (int) Math.round(linearToSrgb(SRGB_LIN[Img.red(c)] * k)),
                    (int) Math.round(linearToSrgb(SRGB_LIN[Img.green(c)] * k)),
                    (int) Math.round(linearToSrgb(SRGB_LIN[Img.blue(c)] * k)));
        }
        return d;
    }

    /** 与桌面版 enhance_exposure 顺序一致：白平衡+CLAHE → 对比度 → 亮度。 */
    public static Img exposure(Img s, boolean auto, int brightness, int contrast) {
        return exposure(s, auto, brightness, contrast, true);
    }

    /** gentle=true 时用更保守的白平衡目标与 CLAHE 限幅，避免噪点被放大。 */
    public static Img exposure(Img s, boolean auto, int brightness, int contrast, boolean gentle) {
        Img d = auto ? claheL(whiteBalance(s, gentle ? 242 : 235), gentle ? 0.7 : 1.0) : s;
        if (contrast != 0) {
            double f = (259.0 * (contrast + 255.0)) / (255.0 * (259.0 - contrast));
            for (int i = 0; i < d.px.length; i++) {
                int c = d.px[i];
                d.px[i] = Img.rgb(
                        (int) Math.round((Img.red(c) - 128) * f + 128),
                        (int) Math.round((Img.green(c) - 128) * f + 128),
                        (int) Math.round((Img.blue(c) - 128) * f + 128));
            }
        }
        if (brightness != 0) {
            for (int i = 0; i < d.px.length; i++) {
                int c = d.px[i];
                d.px[i] = Img.rgb(Img.red(c) + brightness,
                        Img.green(c) + brightness, Img.blue(c) + brightness);
            }
        }
        return d;
    }

    /** USM 锐化：out = (1+a)*img - a*Gaussian(img, sigma=1.2)。 */
    public static Img sharpen(Img s, double amount) {
        if (amount <= 0) return s;
        Img blur = Filters.gaussianImg(s, 3, 1.2);
        Img d = s.copy();
        for (int i = 0; i < d.px.length; i++) {
            int c = s.px[i], b = blur.px[i];
            d.px[i] = Img.rgb(
                    (int) Math.round(Img.red(c) * (1 + amount) - Img.red(b) * amount),
                    (int) Math.round(Img.green(c) * (1 + amount) - Img.green(b) * amount),
                    (int) Math.round(Img.blue(c) * (1 + amount) - Img.blue(b) * amount));
        }
        return d;
    }

    /** mode: 0 彩色 / 1 灰度 / 2 黑白二值（Otsu，必要时自适应阈值）。 */
    public static Img colorMode(Img s, int mode) {
        if (mode == 0) return s;
        int w = s.w, h = s.h, n = w * h;
        int[] gray = s.gray8();
        if (mode == 1) {
            Img d = new Img(w, h);
            for (int i = 0; i < n; i++) d.px[i] = Img.rgb(gray[i], gray[i], gray[i]);
            return d;
        }
        int[] g = Filters.gaussianGray(gray, w, h, 3, 0);
        int thr = Filters.otsu(g);
        int[] bw = new int[n];
        long sum = 0;
        for (int i = 0; i < n; i++) { bw[i] = g[i] > thr ? 255 : 0; sum += bw[i]; }
        double bg = sum / 255.0 / n;
        if (bg < 0.55 || bg > 0.96) bw = Filters.adaptiveThreshold(g, w, h, 31, 12);
        Img d = new Img(w, h);
        for (int i = 0; i < n; i++) d.px[i] = Img.rgb(bw[i], bw[i], bw[i]);
        return d;
    }
}
