package com.hj.docscan.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 文档四边形检测：自适应阈值 → 连通域 → 凸包 → 四点简化 → 排序。 */
public final class DocQuad {
    private DocQuad() {}

    public static final class P {
        public final double x, y;
        public P(double x, double y) { this.x = x; this.y = y; }
        @Override public String toString() { return String.format("(%.1f,%.1f)", x, y); }
    }

    /** 返回按 [左上, 右上, 右下, 左下] 排序的四点（原图坐标），失败返回 null。 */
    public static P[] find(Img image) {
        int ow = image.w, oh = image.h;
        double scale = 1000.0 / Math.max(ow, oh);
        int sw = Math.max(1, (int) (ow * scale));
        int sh = Math.max(1, (int) (oh * scale));
        Img small = scale < 1.0 ? Img.resizeArea(image, sw, sh) : image;
        sw = small.w; sh = small.h;

        int[] gray = Filters.gaussianGray(small.gray8(), sw, sh, 5, 0);
        int[] bin = Filters.adaptiveThreshold(gray, sw, sh, 51, 10);

        int n = sw * sh;
        int[] label = new int[n];
        int[] next = new int[n];
        int[] first = new int[n + 1];
        int[] last = new int[n + 1];
        int[] cnt = new int[n + 1];
        int[] stack = new int[n];
        int labs = 0;

        for (int i = 0; i < n; i++) {
            if (bin[i] != 255 || label[i] != 0) continue;
            labs++;
            int top = 0;
            stack[top++] = i;
            label[i] = labs;
            first[labs] = i;
            last[labs] = i;
            while (top > 0) {
                int p = stack[--top];
                cnt[labs]++;
                int x = p % sw, y = p / sw;
                for (int dy = -1; dy <= 1; dy++) {
                    int yy = y + dy;
                    if (yy < 0 || yy >= sh) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dy == 0) continue;
                        int xx = x + dx;
                        if (xx < 0 || xx >= sw) continue;
                        int q = yy * sw + xx;
                        if (bin[q] == 255 && label[q] == 0) {
                            label[q] = labs;
                            next[last[labs]] = q;
                            last[labs] = q;
                            stack[top++] = q;
                        }
                    }
                }
            }
        }
        if (labs == 0) return null;

        List<Integer> order = new ArrayList<>();
        for (int l = 1; l <= labs; l++) if (cnt[l] >= 0.12 * sw * sh) order.add(l);
        order.sort(Comparator.comparingInt((Integer l) -> cnt[l]).reversed());
        if (order.size() > 8) order = order.subList(0, 8);

        for (int l : order) {
            List<P> border = new ArrayList<>();
            for (int p = first[l]; ; p = next[p]) {
                int x = p % sw, y = p / sw;
                boolean edge = false;
                if (x == 0 || x == sw - 1 || y == 0 || y == sh - 1) edge = true;
                else if (label[p - 1] != l || label[p + 1] != l
                        || label[p - sw] != l || label[p + sw] != l) edge = true;
                if (edge) border.add(new P(x, y));
                if (p == last[l]) break;
            }
            if (border.size() < 4) continue;

            List<P> hull = convexHull(border);
            if (hull.size() < 4) continue;
            List<P> quad = simplify(hull, 4);
            if (quad.size() != 4) continue;

            double qa = Math.abs(area(quad));
            double ha = Math.abs(area(hull));
            if (ha < 1 || qa / ha < 0.55) continue;

            P[] pts = new P[4];
            for (int i = 0; i < 4; i++) pts[i] = new P(quad.get(i).x / scale, quad.get(i).y / scale);
            return orderPoints(pts);
        }
        return null;
    }

    private static List<P> convexHull(List<P> src) {
        List<P> pts = new ArrayList<>(src);
        pts.sort(Comparator.comparingDouble((P p) -> p.x).thenComparingDouble(p -> p.y));
        List<P> lower = new ArrayList<>();
        for (P p : pts) {
            while (lower.size() >= 2 && cross(lower.get(lower.size() - 2), lower.get(lower.size() - 1), p) <= 0)
                lower.remove(lower.size() - 1);
            lower.add(p);
        }
        List<P> upper = new ArrayList<>();
        for (int i = pts.size() - 1; i >= 0; i--) {
            P p = pts.get(i);
            while (upper.size() >= 2 && cross(upper.get(upper.size() - 2), upper.get(upper.size() - 1), p) <= 0)
                upper.remove(upper.size() - 1);
            upper.add(p);
        }
        lower.remove(lower.size() - 1);
        upper.remove(upper.size() - 1);
        lower.addAll(upper);
        return lower;
    }

    private static double cross(P a, P b, P c) {
        return (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
    }

    /** 迭代删除贡献面积最小的顶点，把凸多边形简化到 target 个点。 */
    private static List<P> simplify(List<P> pts, int target) {
        List<P> out = new ArrayList<>(pts);
        while (out.size() > target) {
            int m = out.size(), best = -1;
            double bestA = Double.MAX_VALUE;
            for (int i = 0; i < m; i++) {
                P a = out.get((i - 1 + m) % m), b = out.get(i), c = out.get((i + 1) % m);
                double a2 = Math.abs((b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x));
                if (a2 < bestA) { bestA = a2; best = i; }
            }
            out.remove(best);
        }
        return out;
    }

    private static double area(List<P> pts) {
        double s = 0;
        for (int i = 0; i < pts.size(); i++) {
            P a = pts.get(i), b = pts.get((i + 1) % pts.size());
            s += a.x * b.y - b.x * a.y;
        }
        return s / 2.0;
    }

    /** 与桌面版 _order_points 一致：sum 定 tl/br，diff(y-x) 定 tr/bl。 */
    public static P[] orderPoints(P[] pts) {
        P tl = null, br = null, tr = null, bl = null;
        double minSum = Double.MAX_VALUE, maxSum = -Double.MAX_VALUE;
        double minDiff = Double.MAX_VALUE, maxDiff = -Double.MAX_VALUE;
        for (P p : pts) {
            double s = p.x + p.y, d = p.y - p.x;
            if (s < minSum) { minSum = s; tl = p; }
            if (s > maxSum) { maxSum = s; br = p; }
            if (d < minDiff) { minDiff = d; tr = p; }
            if (d > maxDiff) { maxDiff = d; bl = p; }
        }
        return new P[]{tl, tr, br, bl};
    }
}
