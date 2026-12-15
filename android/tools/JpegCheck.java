import com.hj.docscan.core.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Locale;

/** 校验 4:4:4 JPEG 编码器、SSIM/PSNR 与保质缩小求解器（桌面 JVM）。 */
public class JpegCheck {
    private static final QualityFit.Decoder DEC = jpeg -> {
        try {
            BufferedImage bi = ImageIO.read(new java.io.ByteArrayInputStream(jpeg));
            if (bi == null) return null;
            int w = bi.getWidth(), h = bi.getHeight();
            int[] px = bi.getRGB(0, 0, w, h, null, 0, w);
            for (int i = 0; i < px.length; i++) px[i] |= 0xff000000;
            return new Img(w, h, px);
        } catch (Exception e) { return null; }
    };

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        File out = new File(args[1]);
        out.mkdirs();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".png"));
        java.util.Arrays.sort(files);
        int pass = 0, fail = 0;
        for (File f : files) {
            BufferedImage bi = ImageIO.read(f);
            int w = bi.getWidth(), h = bi.getHeight();
            int[] px = bi.getRGB(0, 0, w, h, null, 0, w);
            for (int i = 0; i < px.length; i++) px[i] |= 0xff000000;
            Img src = new Img(w, h, px);

            for (int q : new int[]{95, 82, 70}) {
                byte[] jpg = JpegEncoder.encode(src, q);
                Img back = DEC.decode(jpg);
                boolean ok = back != null && back.w == w && back.h == h;
                double ssim = ok ? Quality.ssim(src, back) : 0;
                double psnr = ok ? Quality.psnr(src, back) : 0;
                boolean samplingOk = check444(jpg);
                System.out.printf(Locale.US,
                        "%-24s q=%d  bytes=%7d  decode=%s  444=%s  SSIM=%.4f  PSNR=%.2f%n",
                        f.getName(), q, jpg.length, ok, samplingOk, ssim, psnr);
                if (q == 95) new java.io.FileOutputStream(new File(out,
                        f.getName().replace(".png", "_q95.jpg"))).write(jpg);
                // 低对比噪点样本对高压缩敏感，按质量档分级设底线
                double floor = q == 95 ? 0.95 : (q == 82 ? 0.86 : 0.84);
                if (ok && samplingOk && ssim > floor) pass++; else fail++;
            }
        }

        // 保质缩小求解器：目标体积设为原 PNG 的 25%，SSIM 下限 0.95
        System.out.println("\n=== 保质缩小求解 ===");
        for (File f : files) {
            BufferedImage bi = ImageIO.read(f);
            int w = bi.getWidth(), h = bi.getHeight();
            int[] px = bi.getRGB(0, 0, w, h, null, 0, w);
            for (int i = 0; i < px.length; i++) px[i] |= 0xff000000;
            Img src = new Img(w, h, px);
            Img full = Processor.process(src, defaultOptions());
            long target = (long) (f.length() * 0.25);
            long t0 = System.currentTimeMillis();
            QualityFit.Result r = QualityFit.solve(full, target, 0.95, 1000, DEC, 18);
            long ms = System.currentTimeMillis() - t0;
            if (r == null) {
                System.out.printf(Locale.US, "%-24s 无法保质达到（%.1fs）%n", f.getName(), ms / 1000.0);
                continue;
            }
            System.out.printf(Locale.US,
                    "%-24s 目标=%d  实得=%d  达标=%s  长边=%d  q=%d  SSIM=%.4f  PSNR=%.2f  试验=%d  %.1fs%n",
                    f.getName(), target, r.data.length, r.targetMet, r.longSide, r.quality,
                    r.ssim, r.psnr, r.trials, ms / 1000.0);
            new java.io.FileOutputStream(new File(out,
                    f.getName().replace(".png", "_fit.jpg"))).write(r.data);
        }
        System.out.printf(Locale.US, "%n编解码校验: 通过 %d / 失败 %d%n", pass, fail);
        if (fail > 0) System.exit(1);
    }

    private static Processor.Options defaultOptions() {
        Processor.Options o = new Processor.Options();
        o.longSide = 0;   // 求解器自己管缩放
        return o;
    }

    /** 解析 SOF0，确认三个分量采样因子均为 0x11（4:4:4）。 */
    private static boolean check444(byte[] jpg) {
        for (int i = 2; i < jpg.length - 10; ) {
            if ((jpg[i] & 255) != 0xFF) { i++; continue; }
            int m = jpg[i + 1] & 255;
            if (m == 0xD8 || m == 0xD9 || (m >= 0xD0 && m <= 0xD7)) { i += 2; continue; }
            int len = ((jpg[i + 2] & 255) << 8) | (jpg[i + 3] & 255);
            if (m == 0xC0) {
                int ncomp = jpg[i + 9] & 255;
                if (ncomp != 3) return false;
                for (int c = 0; c < 3; c++) {
                    int sf = jpg[i + 10 + c * 3 + 1] & 255;
                    if (sf != 0x11) return false;
                }
                return true;
            }
            i += 2 + len;
        }
        return false;
    }
}
