package com.hj.docscan.core;

/** 几何变换：旋转、裁边、透视矫正。 */
public final class Transforms {
    private Transforms() {}

    /** 视觉逆时针旋转 angle 度，expand=true 时扩充画布，边缘复制。 */
    public static Img rotate(Img s, double angle, boolean expand) {
        if (Math.abs(angle) < 0.01) return s;
        double rad = Math.toRadians(angle);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double cx = s.w / 2.0, cy = s.h / 2.0;
        // 正向变换 F（内容逆时针转 angle），与 cv2.getRotationMatrix2D 一致
        double tx = (1 - cos) * cx - sin * cy;
        double ty = sin * cx + (1 - cos) * cy;
        int nw = s.w, nh = s.h;
        if (expand) {
            nw = (int) (s.h * Math.abs(sin) + s.w * Math.abs(cos));
            nh = (int) (s.h * Math.abs(cos) + s.w * Math.abs(sin));
            tx += nw / 2.0 - cx;
            ty += nh / 2.0 - cy;
        }
        Img d = new Img(nw, nh);
        // warpAffine 反向采样：src = F^-1(dst) = R^-1(dst - t)
        for (int y = 0; y < nh; y++) {
            for (int x = 0; x < nw; x++) {
                double dx = x - tx, dy = y - ty;
                double sx = cos * dx - sin * dy;
                double sy = sin * dx + cos * dy;
                d.px[y * nw + x] = Img.bicubic(s, sx, sy);
            }
        }
        return d;
    }

    /** 旋转后裁掉大面积纯色边框，对应桌面版 auto_crop_border。 */
    public static Img cropBorder(Img s) {
        int w = s.w, h = s.h, n = w * h;
        int[] gray = s.gray8();
        int dark = 0;
        for (int v : gray) if (v < 245) dark++;
        boolean invert = dark / (double) n > 0.6;
        int x0 = w, x1 = -1, y0 = h, y1 = -1;
        for (int y = 0; y < h; y++) {
            int base = y * w;
            for (int x = 0; x < w; x++) {
                boolean fg = invert ? gray[base + x] > 245 : gray[base + x] < 245;
                if (fg) {
                    if (x < x0) x0 = x;
                    if (x > x1) x1 = x;
                    if (y < y0) y0 = y;
                    if (y > y1) y1 = y;
                }
            }
        }
        if (x1 < x0 || y1 < y0) return s;
        int cw = x1 - x0 + 1, ch = y1 - y0 + 1;
        if (cw < w * 0.55 || ch < h * 0.55) return s;
        int pad = 4;
        x0 = Math.max(0, x0 - pad); y0 = Math.max(0, y0 - pad);
        cw = Math.min(w - x0, cw + 2 * pad);
        ch = Math.min(h - y0, ch + 2 * pad);
        Img d = new Img(cw, ch);
        for (int y = 0; y < ch; y++)
            System.arraycopy(s.px, (y0 + y) * w + x0, d.px, y * cw, cw);
        return d;
    }

    /** 按四点透视拉正成矩形，对应桌面版 perspective_warp。 */
    public static Img perspectiveWarp(Img s, DocQuad.P[] quad, int margin) {
        double[][] dst = {{0, 0}, {0, 0}, {0, 0}, {0, 0}};
        double wA = dist(quad[2], quad[3]), wB = dist(quad[1], quad[0]);
        double hA = dist(quad[1], quad[2]), hB = dist(quad[0], quad[3]);
        int maxW = (int) Math.min(Math.max(wA, wB), 4000);
        int maxH = (int) Math.min(Math.max(hA, hB), 4000);
        if (maxW < 10 || maxH < 10) return s;
        dst[1][0] = maxW - 1;
        dst[2][0] = maxW - 1; dst[2][1] = maxH - 1;
        dst[3][1] = maxH - 1;

        double[][] a = new double[8][8];
        double[] b = new double[8];
        for (int i = 0; i < 4; i++) {
            double x = quad[i].x, y = quad[i].y, u = dst[i][0], v = dst[i][1];
            double[] r0 = {x, y, 1, 0, 0, 0, -x * u, -y * u};
            double[] r1 = {0, 0, 0, x, y, 1, -x * v, -y * v};
            System.arraycopy(r0, 0, a[2 * i], 0, 8);
            System.arraycopy(r1, 0, a[2 * i + 1], 0, 8);
            b[2 * i] = u; b[2 * i + 1] = v;
        }
        double[] h = solve8(a, b);
        if (h == null) return s;
        double[][] H = {{h[0], h[1], h[2]}, {h[3], h[4], h[5]}, {h[6], h[7], 1}};
        double[][] inv = inverse3(H);
        if (inv == null) return s;

        Img d = new Img(maxW, maxH);
        for (int y = 0; y < maxH; y++) {
            for (int x = 0; x < maxW; x++) {
                double p2 = inv[2][0] * x + inv[2][1] * y + inv[2][2];
                double p0 = inv[0][0] * x + inv[0][1] * y + inv[0][2];
                double p1 = inv[1][0] * x + inv[1][1] * y + inv[1][2];
                if (Math.abs(p2) < 1e-9) { d.px[y * maxW + x] = 0xffffffff; continue; }
                d.px[y * maxW + x] = Img.bicubic(s, p0 / p2, p1 / p2);
            }
        }
        if (margin > 0 && maxW > 2 * margin && maxH > 2 * margin) {
            int cw = maxW - 2 * margin, ch = maxH - 2 * margin;
            Img c = new Img(cw, ch);
            for (int y = 0; y < ch; y++)
                System.arraycopy(d.px, (y + margin) * maxW + margin, c.px, y * cw, cw);
            return c;
        }
        return d;
    }

    private static double dist(DocQuad.P a, DocQuad.P b) {
        return Math.hypot(a.x - b.x, a.y - b.y);
    }

    /** 8x8 线性方程组高斯消元。 */
    private static double[] solve8(double[][] a, double[] b) {
        int n = 8;
        double[][] m = new double[n][n + 1];
        for (int i = 0; i < n; i++) {
            System.arraycopy(a[i], 0, m[i], 0, n);
            m[i][n] = b[i];
        }
        for (int col = 0; col < n; col++) {
            int piv = col;
            for (int r = col + 1; r < n; r++)
                if (Math.abs(m[r][col]) > Math.abs(m[piv][col])) piv = r;
            if (Math.abs(m[piv][col]) < 1e-12) return null;
            double[] t = m[col]; m[col] = m[piv]; m[piv] = t;
            for (int r = col + 1; r < n; r++) {
                double f = m[r][col] / m[col][col];
                if (f == 0) continue;
                for (int c = col; c <= n; c++) m[r][c] -= f * m[col][c];
            }
        }
        double[] x = new double[n];
        for (int i = n - 1; i >= 0; i--) {
            double s = m[i][n];
            for (int c = i + 1; c < n; c++) s -= m[i][c] * x[c];
            x[i] = s / m[i][i];
        }
        return x;
    }

    private static double[][] inverse3(double[][] m) {
        double det = m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1])
                - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0])
                + m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0]);
        if (Math.abs(det) < 1e-12) return null;
        double[][] c = new double[3][3];
        c[0][0] = (m[1][1] * m[2][2] - m[1][2] * m[2][1]) / det;
        c[0][1] = (m[0][2] * m[2][1] - m[0][1] * m[2][2]) / det;
        c[0][2] = (m[0][1] * m[1][2] - m[0][2] * m[1][1]) / det;
        c[1][0] = (m[1][2] * m[2][0] - m[1][0] * m[2][2]) / det;
        c[1][1] = (m[0][0] * m[2][2] - m[0][2] * m[2][0]) / det;
        c[1][2] = (m[0][2] * m[1][0] - m[0][0] * m[1][2]) / det;
        c[2][0] = (m[1][0] * m[2][1] - m[1][1] * m[2][0]) / det;
        c[2][1] = (m[0][1] * m[2][0] - m[0][0] * m[2][1]) / det;
        c[2][2] = (m[0][0] * m[1][1] - m[0][1] * m[1][0]) / det;
        return c;
    }
}
