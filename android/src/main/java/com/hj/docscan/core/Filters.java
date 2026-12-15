package com.hj.docscan.core;

/** 纯 Java 滤波与阈值工具。 */
public final class Filters {
    private Filters() {}

    /** 可分离高斯模糊（灰度），ksize 为奇数，sigma<=0 时按 OpenCV 默认公式计算。 */
    public static int[] gaussianGray(int[] g, int w, int h, int ksize, double sigma) {
        int r = ksize / 2;
        if (sigma <= 0) sigma = 0.3 * ((ksize - 1) * 0.5 - 1) + 0.8;
        double[] k = kernel(r, sigma);
        int[] tmp = new int[g.length], out = new int[g.length];
        for (int y = 0; y < h; y++) {
            int base = y * w;
            for (int x = 0; x < w; x++) {
                double s = 0;
                for (int t = -r; t <= r; t++) s += k[t + r] * g[base + clampX(x + t, w)];
                tmp[base + x] = (int) Math.round(s);
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double s = 0;
                for (int t = -r; t <= r; t++) s += k[t + r] * tmp[clampX(y + t, h) * w + x];
                out[y * w + x] = (int) Math.round(s);
            }
        }
        return out;
    }

    /** 可分离高斯模糊（彩色），越界边缘复制。 */
    public static Img gaussianImg(Img im, int radius, double sigma) {
        double[] k = kernel(radius, sigma);
        int w = im.w, h = im.h;
        int[] tmp = new int[im.px.length], out = new int[im.px.length];
        for (int y = 0; y < h; y++) {
            int base = y * w;
            for (int x = 0; x < w; x++) {
                double r = 0, g = 0, b = 0;
                for (int t = -radius; t <= radius; t++) {
                    int c = im.px[base + clampX(x + t, w)];
                    r += k[t + radius] * Img.red(c);
                    g += k[t + radius] * Img.green(c);
                    b += k[t + radius] * Img.blue(c);
                }
                tmp[base + x] = Img.rgb((int) Math.round(r), (int) Math.round(g), (int) Math.round(b));
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double r = 0, g = 0, b = 0;
                for (int t = -radius; t <= radius; t++) {
                    int c = tmp[clampX(y + t, h) * w + x];
                    r += k[t + radius] * Img.red(c);
                    g += k[t + radius] * Img.green(c);
                    b += k[t + radius] * Img.blue(c);
                }
                out[y * w + x] = Img.rgb((int) Math.round(r), (int) Math.round(g), (int) Math.round(b));
            }
        }
        return new Img(w, h, out);
    }

    private static double[] kernel(int r, double sigma) {
        double[] k = new double[2 * r + 1];
        double sum = 0;
        for (int t = -r; t <= r; t++) {
            double v = Math.exp(-(double) t * t / (2 * sigma * sigma));
            k[t + r] = v;
            sum += v;
        }
        for (int i = 0; i < k.length; i++) k[i] /= sum;
        return k;
    }

    private static int clampX(int v, int n) { return v < 0 ? 0 : (v >= n ? n - 1 : v); }

    /** 积分图，尺寸 (w+1)*(h+1)。 */
    public static long[] integral(int[] gray, int w, int h) {
        long[] it = new long[(w + 1) * (h + 1)];
        int stride = w + 1;
        for (int y = 1; y <= h; y++) {
            long row = 0;
            for (int x = 1; x <= w; x++) {
                row += gray[(y - 1) * w + (x - 1)];
                it[y * stride + x] = it[(y - 1) * stride + x] + row;
            }
        }
        return it;
    }

    /** 自适应阈值（box mean 近似 Gaussian），返回 255/0 前景。 */
    public static int[] adaptiveThreshold(int[] gray, int w, int h, int block, int c) {
        long[] it = integral(gray, w, h);
        int r = block / 2;
        int[] out = new int[gray.length];
        int stride = w + 1;
        for (int y = 0; y < h; y++) {
            int y0 = Math.max(0, y - r), y1 = Math.min(h, y + r + 1);
            for (int x = 0; x < w; x++) {
                int x0 = Math.max(0, x - r), x1 = Math.min(w, x + r + 1);
                long s = it[y1 * stride + x1] - it[y0 * stride + x1]
                        - it[y1 * stride + x0] + it[y0 * stride + x0];
                int mean = (int) (s / (long) ((x1 - x0) * (y1 - y0)));
                out[y * w + x] = gray[y * w + x] > mean - c ? 255 : 0;
            }
        }
        return out;
    }

    /** 局部均值图（积分图 box 滤波），用于自适应寻找纸面文字。 */
    public static int[] localMean(int[] gray, int w, int h, int block) {
        long[] it = integral(gray, w, h);
        int r = block / 2, stride = w + 1;
        int[] out = new int[gray.length];
        for (int y = 0; y < h; y++) {
            int y0 = Math.max(0, y - r), y1 = Math.min(h, y + r + 1);
            for (int x = 0; x < w; x++) {
                int x0 = Math.max(0, x - r), x1 = Math.min(w, x + r + 1);
                long s = it[y1 * stride + x1] - it[y0 * stride + x1]
                        - it[y1 * stride + x0] + it[y0 * stride + x0];
                out[y * w + x] = (int) (s / (long) ((x1 - x0) * (y1 - y0)));
            }
        }
        return out;
    }

    /** Otsu 全局阈值。 */
    public static int otsu(int[] gray) {
        int[] hist = new int[256];
        for (int v : gray) hist[v]++;
        int total = gray.length;
        double sum = 0;
        for (int i = 0; i < 256; i++) sum += i * (double) hist[i];
        double sumB = 0, max = -1;
        int wB = 0, thr = 0;
        for (int t = 0; t < 256; t++) {
            wB += hist[t];
            if (wB == 0) continue;
            int wF = total - wB;
            if (wF == 0) break;
            sumB += t * (double) hist[t];
            double mB = sumB / wB, mF = (sum - sumB) / wF;
            double between = wB * (double) wF * (mB - mF) * (mB - mF);
            if (between > max) { max = between; thr = t; }
        }
        return thr;
    }
}
