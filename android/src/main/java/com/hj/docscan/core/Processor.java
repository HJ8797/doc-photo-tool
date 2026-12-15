package com.hj.docscan.core;

/** 主处理流程：几何矫正 → 增强 → 输出（缩放交由 QualityFit 用 Lanczos3 统一处理）。 */
public final class Processor {
    private Processor() {}

    public static final class Options {
        public boolean perspective = true;
        public boolean autoRotate = true;
        public boolean autoExposure = true;
        /** 质量优先：温和白平衡/CLAHE/锐化，避免网格块效应与锐化白边 */
        public boolean gentle = true;
        public double manualAngle = 0;
        public int brightness = 0;
        public int contrast = 0;
        public double sharpen = 0.3;
        /** 0 彩色 / 1 灰度 / 2 黑白二值 */
        public int colorMode = 0;
        /** 长边上限；0=不缩放。正常由 QualityFit 管理，此处仅作兜底 */
        public int longSide = 0;
    }

    /** 返回处理后的新图像，输入不会被修改。 */
    public static Img process(Img src, Options o) {
        Img out = src;

        if (o.perspective) {
            try {
                DocQuad.P[] quad = DocQuad.find(out);
                if (plausible(quad, out.w, out.h)) {
                    Img warped = Transforms.perspectiveWarp(out, quad, 8);
                    if (warped.w > 100 && warped.h > 100) out = warped;
                }
            } catch (Throwable ignored) { /* 检测失败则跳过，保证后续流程 */ }
        }

        if (o.autoRotate) {
            double ang = Skew.detectAngle(out);
            // 投影法返回与桌面版同符号角度，正角逆时针拉平
            if (Math.abs(ang) > 0.3 && Math.abs(ang) <= 15.0) {
                out = Transforms.rotate(out, ang, true);
                out = Transforms.cropBorder(out);
            }
        }

        if (Math.abs(o.manualAngle) > 0.01) {
            out = Transforms.rotate(out, o.manualAngle, true);
            out = Transforms.cropBorder(out);
        }

        out = Enhance.exposure(out, o.autoExposure, o.brightness, o.contrast, o.gentle);
        out = Enhance.colorMode(out, o.colorMode);
        double sh = o.gentle ? Math.min(o.sharpen, 0.35) : o.sharpen;
        if (sh > 0) out = Enhance.sharpen(out, sh);
        if (o.longSide > 0) out = Img.resizeLanczosByLongSide(out, o.longSide);
        return out;
    }

    /** 文档四边形置信度判定：避免误检把正文裁掉或拉出畸变。 */
    private static boolean plausible(DocQuad.P[] q, int w, int h) {
        if (q == null || q.length != 4) return false;
        double area = Math.abs(area(q));
        double ratio = area / (w * (double) h);
        if (ratio < 0.22 || ratio > 0.995) return false;
        double minEdge = 0.18 * Math.min(w, h);
        for (int i = 0; i < 4; i++) {
            DocQuad.P a = q[i], b = q[(i + 1) % 4];
            if (Math.hypot(b.x - a.x, b.y - a.y) < minEdge) return false;
        }
        for (int i = 0; i < 4; i++) {
            DocQuad.P p = q[i], prev = q[(i + 3) % 4], next = q[(i + 1) % 4];
            double ax = p.x - prev.x, ay = p.y - prev.y;
            double bx = next.x - p.x, by = next.y - p.y;
            double na = Math.hypot(ax, ay), nb = Math.hypot(bx, by);
            if (na < 1 || nb < 1) return false;
            double cos = (ax * bx + ay * by) / (na * nb);
            double deg = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos))));
            if (deg < 40 || deg > 140) return false;
        }
        return true;
    }

    private static double area(DocQuad.P[] p) {
        double s = 0;
        for (int i = 0; i < p.length; i++) {
            DocQuad.P a = p[i], b = p[(i + 1) % p.length];
            s += a.x * b.y - b.x * a.y;
        }
        return s / 2.0;
    }
}
