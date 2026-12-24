package com.hj.docscan.core;

/**
 * 「保质缩小」求解器：以目标体积为上限、SSIM 为不可突破的质量底线，
 * 在 (输出长边, 4:2:0 JPEG 质量) 二维上搜索满足双约束且画质最好的组合。
 *
 * <p>优先保持原分辨率（只调编码质量），只有原分辨率下连最低可接受质量都无法
 * 达标时才逐级降低长边——即"先去编码冗余，万不得已才动像素"。
 * 达不到目标时如实返回 targetMet=false，绝不偷偷降质。
 */
public final class QualityFit {
    private QualityFit() {}

    /** 由宿主提供 JPEG 解码（Android: BitmapFactory；桌面 JVM: ImageIO）。 */
    public interface Decoder {
        Img decode(byte[] jpeg);
    }

    public static final class Result {
        public Img pixels;          // 实际输出像素（该档的理想图，未压缩）
        public byte[] data;         // 最终写盘字节
        public int quality;         // 4:2:0 JPEG 质量
        public int longSide;        // 实际输出长边
        public double ssim;         // 相对理想像素的结构相似度
        public double psnr;
        public boolean targetMet;   // 是否真的达到目标体积且满足质量底线
        public int trials;          // 编码试验次数（性能观测）

        Result withTrials(int t) { trials = t; return this; }
    }

    private static final int Q_MAX = 95;
    private static final int Q_MIN = 55;

    /**
     * @param full        全分辨率、已完成几何与增强处理的图（未做最终缩放）
     * @param targetBytes 目标体积上限（字节）
     * @param minSsim     SSIM 硬阈值，低于此值一律拒绝
     * @param minLongSide 允许的最小长边
     * @param dec         JPEG 解码器
     * @param maxTrials   编码试验次数上限，控制移动端耗时
     */
    public static Result solve(Img full, long targetBytes, double minSsim,
                               int minLongSide, Decoder dec, int maxTrials) {
        Result fallback = null;
        int trials = 0;
        int m = Math.max(full.w, full.h);

        int[] candidates = buildSides(m, minLongSide);
        for (int side : candidates) {
            Img ref = side >= m ? full : Img.resizeLanczosByLongSide(full, side);
            if (ref == null || ref.w < 16 || ref.h < 16) continue;

            Result top = eval(ref, side, Q_MAX, targetBytes, minSsim, dec);
            trials++;
            if (top == null) { if (trials >= maxTrials) break; continue; }
            if (top.targetMet) return top.withTrials(trials);

            // Q_MAX 超体积：二分找满足双约束的最高编码质量
            int lo = Q_MIN, hi = Q_MAX - 1, bestQ = -1;
            Result best = null;
            while (lo <= hi && trials < maxTrials) {
                int mid = (lo + hi) >>> 1;
                Result c = eval(ref, side, mid, targetBytes, minSsim, dec);
                trials++;
                if (c != null && c.targetMet) { best = c; bestQ = mid; lo = mid + 1; }
                else hi = mid - 1;
            }
            if (best != null) {
                best.quality = bestQ;
                return best.withTrials(trials);
            }
            // 该档做不到，记下"SSIM 达标且体积尽量小"的保底结果后降档
            if (top.ssim >= minSsim && (fallback == null || top.data.length < fallback.data.length)) {
                fallback = top;
            }
            if (trials >= maxTrials) break;
        }

        if (fallback != null) {
            fallback.targetMet = false;   // 明确告知：无法在保质前提下达到目标体积
            fallback.trials = trials;
        }
        return fallback;
    }

    private static Result eval(Img ref, int side, int q, long targetBytes,
                               double minSsim, Decoder dec) {
        try {
            byte[] data = JpegEncoder.encode(ref, q);
            Img back = dec.decode(data);
            if (back == null || back.w != ref.w || back.h != ref.h) return null;
            double ssim = Quality.ssim(ref, back);
            Result r = new Result();
            r.pixels = ref;
            r.data = data;
            r.quality = q;
            r.longSide = side;
            r.ssim = ssim;
            r.psnr = Quality.psnr(ref, back);
            r.targetMet = data.length <= targetBytes && ssim >= minSsim;
            return r;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 逐级候选长边：先原分辨率，再按比例递减，最后保底最小长边。 */
    private static int[] buildSides(int m, int minSide) {
        double[] ratio = {1.0, 0.85, 0.72, 0.60, 0.50, 0.42};
        int[] out = new int[ratio.length + 1];
        int n = 0;
        int floor = Math.max(400, Math.min(minSide, m));
        for (double k : ratio) {
            int v = (int) Math.round(m * k);
            if (v < floor) continue;
            boolean dup = false;
            for (int i = 0; i < n; i++) if (out[i] == v) { dup = true; break; }
            if (!dup) out[n++] = v;
        }
        if (n == 0 || out[n - 1] != floor) out[n++] = floor;
        int[] res = new int[n];
        System.arraycopy(out, 0, res, 0, n);
        return res;
    }
}
