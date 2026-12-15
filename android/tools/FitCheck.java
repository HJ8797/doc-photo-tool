import com.hj.docscan.core.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Locale;

/** 对真实尺寸样本跑「保质缩小」求解，输出结构化指标供 Python 汇总对照。 */
public class FitCheck {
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
        File dir = new File(args[0]);       // 样本目录（jpg）
        File out = new File(args[1]);       // 输出目录
        double ratio = Double.parseDouble(args[2]);   // 目标体积比例
        double minSsim = Double.parseDouble(args[3]);
        out.mkdirs();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".jpg"));
        java.util.Arrays.sort(files);
        for (File f : files) {
            BufferedImage bi = ImageIO.read(f);
            int w = bi.getWidth(), h = bi.getHeight();
            int[] px = bi.getRGB(0, 0, w, h, null, 0, w);
            for (int i = 0; i < px.length; i++) px[i] |= 0xff000000;
            Img src = new Img(w, h, px);

            Processor.Options o = new Processor.Options();
            o.longSide = 0;
            long t0 = System.currentTimeMillis();
            Img full = Processor.process(src, o);
            long target = (long) (f.length() * ratio);
            QualityFit.Result r = QualityFit.solve(full, target, minSsim, 1000, DEC, 18);
            long ms = System.currentTimeMillis() - t0;
            if (r == null) {
                System.out.printf(Locale.US, "%s|REJECT|%d%n", f.getName(), target);
                continue;
            }
            String name = f.getName().replace(".jpg", "_new.jpg");
            try (java.io.FileOutputStream fo = new java.io.FileOutputStream(new File(out, name))) {
                fo.write(r.data);
            }
            // 同时输出「理想像素」PNG，供 Python 作为 SSIM 参考
            BufferedImage ideal = new BufferedImage(r.pixels.w, r.pixels.h, BufferedImage.TYPE_INT_ARGB);
            ideal.setRGB(0, 0, r.pixels.w, r.pixels.h, r.pixels.px, 0, r.pixels.w);
            ImageIO.write(ideal, "png", new File(out, f.getName().replace(".jpg", "_ideal.png")));
            System.out.printf(Locale.US,
                    "%s|OK|orig=%d|target=%d|bytes=%d|side=%d|q=%d|ssim=%.5f|psnr=%.2f|met=%s|trials=%d|ms=%d|w=%d|h=%d%n",
                    f.getName(), f.length(), target, r.data.length, r.longSide, r.quality,
                    r.ssim, r.psnr, r.targetMet, r.trials, ms, r.pixels.w, r.pixels.h);
        }
    }
}
