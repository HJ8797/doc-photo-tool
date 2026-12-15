package com.hj.docscan.core;

/**
 * 纯 Java 图像容器：0xAARRGGBB 打包的 int 数组。
 * 不依赖 Android / JDK 图像库，Android 与桌面 JVM 可直接共用。
 *
 * <p>重采样说明：
 * <ul>
 *   <li>{@link #resizeArea}：小数边界加权的面积平均，对应 OpenCV INTER_AREA；</li>
 *   <li>{@link #resizeLanczos}：可分离 Lanczos3 重采样，缩小时自动展宽滤波核做抗锯齿，
 *       用于最终输出的高质量降采样；</li>
 *   <li>{@link #bicubic}：Catmull-Rom 双三次采样，用于旋转与透视矫正的逆映射。</li>
 * </ul>
 */
public final class Img {
    public final int w;
    public final int h;
    public final int[] px;

    public Img(int w, int h) {
        this.w = w;
        this.h = h;
        this.px = new int[w * h];
    }

    public Img(int w, int h, int[] px) {
        this.w = w;
        this.h = h;
        this.px = px;
    }

    public Img copy() {
        int[] p = new int[px.length];
        System.arraycopy(px, 0, p, 0, p.length);
        return new Img(w, h, p);
    }

    public static int clamp(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }

    public static int rgb(int r, int g, int b) {
        return 0xff000000 | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    /** 四舍五入并夹到 0..255，供重采样使用。 */
    private static int rnd(double v) { return clamp((int) Math.round(v)); }

    public static int red(int c) { return (c >> 16) & 255; }
    public static int green(int c) { return (c >> 8) & 255; }
    public static int blue(int c) { return c & 255; }

    public static int lum(int c) {
        return (77 * red(c) + 150 * green(c) + 29 * blue(c)) >> 8;
    }

    /** 转 8 位灰度数组（0..255）。 */
    public int[] gray8() {
        int[] g = new int[px.length];
        for (int i = 0; i < px.length; i++) g[i] = lum(px[i]);
        return g;
    }

    public static Img fromGray(int[] g, int w, int h) {
        Img d = new Img(w, h);
        for (int i = 0; i < g.length; i++) {
            int v = clamp(g[i]);
            d.px[i] = rgb(v, v, v);
        }
        return d;
    }

    // ---------------- 面积平均缩放（INTER_AREA） ----------------

    /**
     * 小数边界加权面积平均，对应 OpenCV INTER_AREA。
     * 分离成水平/垂直两遍，避免逐像素 O(sx*sy) 且支持非整数缩放比。
     */
    public static Img resizeArea(Img s, int nw, int nh) {
        if (nw == s.w && nh == s.h) return s.copy();
        if (nw < 1 || nh < 1) return s.copy();
        double sx = (double) s.w / nw, sy = (double) s.h / nh;

        // 水平：tmp[(y * nw + x) * 3]
        double[] tmp = new double[s.h * nw * 3];
        for (int y = 0; y < s.h; y++) {
            int base = y * s.w, obase = y * nw * 3;
            for (int x = 0; x < nw; x++) {
                double a = x * sx, b = (x + 1) * sx;
                int i0 = (int) a, i1 = (int) Math.ceil(b);
                double r = 0, g = 0, bl = 0, sum = 0;
                for (int i = i0; i < i1; i++) {
                    double lo = Math.max(a, i), hi = Math.min(b, i + 1);
                    double wt = hi - lo;
                    if (wt <= 0) continue;
                    int xx = Math.max(0, Math.min(s.w - 1, i));
                    int c = s.px[base + xx];
                    r += wt * red(c); g += wt * green(c); bl += wt * blue(c);
                    sum += wt;
                }
                double k = sum > 0 ? 1.0 / sum : 0;
                tmp[obase + x * 3] = r * k;
                tmp[obase + x * 3 + 1] = g * k;
                tmp[obase + x * 3 + 2] = bl * k;
            }
        }

        Img d = new Img(nw, nh);
        for (int y = 0; y < nh; y++) {
            double a = y * sy, b = (y + 1) * sy;
            int i0 = (int) a, i1 = (int) Math.ceil(b);
            double[] wts = new double[Math.max(1, i1 - i0)];
            double sum = 0;
            for (int i = i0; i < i1; i++) {
                double lo = Math.max(a, i), hi = Math.min(b, i + 1);
                double wt = Math.max(0, hi - lo);
                wts[i - i0] = wt;
                sum += wt;
            }
            double k = sum > 0 ? 1.0 / sum : 0;
            for (int x = 0; x < nw; x++) {
                double r = 0, g = 0, bl = 0;
                for (int i = i0; i < i1; i++) {
                    int yy = Math.max(0, Math.min(s.h - 1, i));
                    int p = (yy * nw + x) * 3;
                    double wt = wts[i - i0] * k;
                    r += wt * tmp[p]; g += wt * tmp[p + 1]; bl += wt * tmp[p + 2];
                }
                d.px[y * nw + x] = rgb(rnd(r), rnd(g), rnd(bl));
            }
        }
        return d;
    }

    /** 按长边缩小（面积平均）；longSide<=0 表示不缩放。 */
    public static Img resizeByLongSide(Img s, int longSide) {
        if (longSide <= 0) return s;
        int m = Math.max(s.w, s.h);
        if (m <= longSide) return s;
        double k = (double) longSide / m;
        return resizeArea(s, Math.max(1, (int) Math.round(s.w * k)),
                Math.max(1, (int) Math.round(s.h * k)));
    }

    // ---------------- Lanczos3 高质量重采样 ----------------

    private static double sinc(double x) {
        if (Math.abs(x) < 1e-9) return 1.0;
        double p = Math.PI * x;
        return Math.sin(p) / p;
    }

    /** Lanczos3 核，|x|>=3 时为 0。 */
    private static double lanczos3(double x) {
        double a = Math.abs(x);
        return a < 3.0 ? sinc(x) * sinc(x / 3.0) : 0.0;
    }

    /** 一维重采样权重表：目标像素 -> (源起点, 归一化权重数组)。 */
    private static final class Axis {
        final int[] start;
        final double[][] w;

        Axis(int[] start, double[][] w) { this.start = start; this.w = w; }
    }

    /**
     * 为一维生成 Lanczos 权重。缩小时按 1/scale 展宽滤波核（等效低通预滤波），
     * 避免直接抽样造成的走样与摩尔纹。
     */
    private static Axis axis(int srcN, int dstN) {
        double scale = (double) dstN / srcN;
        double step = 1.0 / scale;
        double radius = 3.0 * Math.max(1.0, step);
        double shrink = Math.min(1.0, scale);
        int[] start = new int[dstN];
        double[][] w = new double[dstN][];
        for (int i = 0; i < dstN; i++) {
            double center = (i + 0.5) * step - 0.5;
            int lo = Math.max(0, (int) Math.floor(center - radius));
            int hi = Math.min(srcN - 1, (int) Math.ceil(center + radius));
            int n = hi - lo + 1;
            double[] ww = new double[n];
            double sum = 0;
            for (int k = 0; k < n; k++) {
                double d = (lo + k - center) * shrink;
                double v = lanczos3(d);
                ww[k] = v;
                sum += v;
            }
            if (sum > 1e-9) for (int k = 0; k < n; k++) ww[k] /= sum;
            else ww[n / 2] = 1.0;
            start[i] = lo;
            w[i] = ww;
        }
        return new Axis(start, w);
    }

    /** 可分离 Lanczos3 重采样，用于最终输出的高质量缩放。 */
    public static Img resizeLanczos(Img s, int nw, int nh) {
        if (nw == s.w && nh == s.h) return s.copy();
        if (nw < 1 || nh < 1) return s.copy();
        Axis ax = axis(s.w, nw), ay = axis(s.h, nh);

        double[] tmp = new double[s.h * nw * 3];
        for (int y = 0; y < s.h; y++) {
            int base = y * s.w, obase = y * nw * 3;
            for (int x = 0; x < nw; x++) {
                double[] ww = ax.w[x];
                int st = ax.start[x];
                double r = 0, g = 0, b = 0;
                for (int k = 0; k < ww.length; k++) {
                    if (ww[k] == 0) continue;
                    int c = s.px[base + st + k];
                    r += ww[k] * red(c); g += ww[k] * green(c); b += ww[k] * blue(c);
                }
                tmp[obase + x * 3] = r;
                tmp[obase + x * 3 + 1] = g;
                tmp[obase + x * 3 + 2] = b;
            }
        }

        Img d = new Img(nw, nh);
        for (int y = 0; y < nh; y++) {
            double[] wy = ay.w[y];
            int sty = ay.start[y];
            for (int x = 0; x < nw; x++) {
                double r = 0, g = 0, b = 0;
                for (int k = 0; k < wy.length; k++) {
                    if (wy[k] == 0) continue;
                    int p = ((sty + k) * nw + x) * 3;
                    r += wy[k] * tmp[p]; g += wy[k] * tmp[p + 1]; b += wy[k] * tmp[p + 2];
                }
                d.px[y * nw + x] = rgb(rnd(r), rnd(g), rnd(b));
            }
        }
        return d;
    }

    /** 按长边做 Lanczos3 缩放；longSide<=0 或已达上限时原样返回。 */
    public static Img resizeLanczosByLongSide(Img s, int longSide) {
        if (longSide <= 0) return s;
        int m = Math.max(s.w, s.h);
        if (m <= longSide) return s;
        double k = (double) longSide / m;
        return resizeLanczos(s, Math.max(1, (int) Math.round(s.w * k)),
                Math.max(1, (int) Math.round(s.h * k)));
    }

    // ---------------- 采样（几何变换用） ----------------

    /** 双线性采样，越界按边缘复制（BORDER_REPLICATE）。 */
    public static int bilinear(Img s, double x, double y) {
        double x2 = x < 0 ? 0 : (x > s.w - 1 ? s.w - 1 : x);
        double y2 = y < 0 ? 0 : (y > s.h - 1 ? s.h - 1 : y);
        int x0 = (int) x2, y0 = (int) y2;
        int x1 = Math.min(x0 + 1, s.w - 1), y1 = Math.min(y0 + 1, s.h - 1);
        double fx = x2 - x0, fy = y2 - y0;
        int a = s.px[y0 * s.w + x0], b = s.px[y0 * s.w + x1];
        int c = s.px[y1 * s.w + x0], d = s.px[y1 * s.w + x1];
        double rr = (1 - fx) * (1 - fy) * red(a) + fx * (1 - fy) * red(b)
                + (1 - fx) * fy * red(c) + fx * fy * red(d);
        double gg = (1 - fx) * (1 - fy) * green(a) + fx * (1 - fy) * green(b)
                + (1 - fx) * fy * green(c) + fx * fy * green(d);
        double bb = (1 - fx) * (1 - fy) * blue(a) + fx * (1 - fy) * blue(b)
                + (1 - fx) * fy * blue(c) + fx * fy * blue(d);
        return rgb(rnd(rr), rnd(gg), rnd(bb));
    }

    /** Catmull-Rom 三次核（OpenCV INTER_CUBIC 的 A=-0.75）。 */
    private static double cubic(double x) {
        double a = Math.abs(x);
        if (a <= 1) return (1.5 * a - 2.5) * a * a + 1;
        if (a < 2) return ((-0.5 * a + 2.5) * a - 4) * a + 2;
        return 0;
    }

    /** 双三次采样，越界按边缘复制；用于旋转/透视，明显优于双线性。 */
    public static int bicubic(Img s, double x, double y) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        double fx = x - xi, fy = y - yi;
        double[] wx = {cubic(fx + 1), cubic(fx), cubic(fx - 1), cubic(fx - 2)};
        double[] wy = {cubic(fy + 1), cubic(fy), cubic(fy - 1), cubic(fy - 2)};
        double r = 0, g = 0, b = 0;
        for (int j = 0; j < 4; j++) {
            int yy = Math.max(0, Math.min(s.h - 1, yi + j - 1));
            int base = yy * s.w;
            for (int i = 0; i < 4; i++) {
                double wt = wx[i] * wy[j];
                if (wt == 0) continue;
                int xx = Math.max(0, Math.min(s.w - 1, xi + i - 1));
                int c = s.px[base + xx];
                r += wt * red(c); g += wt * green(c); b += wt * blue(c);
            }
        }
        return rgb(rnd(r), rnd(g), rnd(b));
    }
}
