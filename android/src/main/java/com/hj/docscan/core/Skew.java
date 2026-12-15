package com.hj.docscan.core;

/**
 * 倾斜检测：投影剖面方差法（Postl's method）。
 * 不依赖 Canny/Hough，纯 Java 实现稳定且对文字行敏感。
 * 返回与桌面版 detect_skew_angle 同符号的角度（右端下倾为正），rotate(+ang) 可拉平。
 */
public final class Skew {
    private Skew() {}

    public static double detectAngle(Img image) {
        double scale = 900.0 / Math.max(image.w, image.h);
        int sw, sh;
        Img small;
        if (scale < 1.0) {
            sw = Math.max(1, (int) (image.w * scale));
            sh = Math.max(1, (int) (image.h * scale));
            small = Img.resizeArea(image, sw, sh);
        } else {
            small = image;
            sw = image.w; sh = image.h;
        }
        int[] gray = small.gray8();
        // 文字 = 明显暗于局部均值的像素（排除深色拍摄背景，只保留纸面文字与文档边缘）
        int[] mean = Filters.localMean(gray, sw, sh, 31);
        int count = 0;
        for (int i = 0; i < gray.length; i++) if (gray[i] < mean[i] - 30) count++;
        if (count < 50) return 0.0;
        int stride = Math.max(1, count / 200000);
        int cap = count / stride + 1;
        int[] xs = new int[cap], ys = new int[cap];
        int k = 0, seen = 0;
        for (int i = 0; i < gray.length && k < cap; i++) {
            if (gray[i] < mean[i] - 30) {
                if (seen % stride == 0) { xs[k] = i % sw; ys[k] = i / sw; k++; }
                seen++;
            }
        }
        final int[] fx = xs, fy = ys;
        final int n = k;
        // 固定大范围直方图：覆盖任意 ±15° 旋转后的坐标，避免边界裁剪抬高方差
        final int bins = (int) Math.hypot(sw, sh) + 8;
        final double cx = sw / 2.0, cy = sh / 2.0;

        double best = varianceAt(fx, fy, n, bins, cx, cy, 0);
        double bestAng = 0;
        for (double a = -15; a <= 15; a += 0.5) {
            double v = varianceAt(fx, fy, n, bins, cx, cy, a);
            if (v > best) { best = v; bestAng = a; }
        }
        for (double a = bestAng - 0.5; a <= bestAng + 0.5; a += 0.1) {
            double v = varianceAt(fx, fy, n, bins, cx, cy, a);
            if (v > best) { best = v; bestAng = a; }
        }
        return Math.abs(bestAng) < 0.3 ? 0.0 : bestAng;
    }

    private static double varianceAt(int[] xs, int[] ys, int n, int bins,
                                     double cx, double cy, double deg) {
        double rad = Math.toRadians(deg);
        double c = Math.cos(rad), s = Math.sin(rad);
        int[] hist = new int[bins];
        for (int i = 0; i < n; i++) {
            double yy = (ys[i] - cy) * c - (xs[i] - cx) * s + bins / 2.0;
            int b = (int) Math.round(yy);
            if (b < 0) b = 0; else if (b >= bins) b = bins - 1;
            hist[b]++;
        }
        double sum = 0, sum2 = 0;
        for (int v : hist) { sum += v; sum2 += (double) v * v; }
        double mean = sum / bins;
        return sum2 / bins - mean * mean;
    }
}
