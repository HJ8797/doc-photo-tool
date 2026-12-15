import com.hj.docscan.core.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.Locale;

/** 桌面 JVM 测试工具：读取样本 → 走核心算法 → 输出 PNG 与诊断信息。 */
public class AlgoTest {
    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        File out = new File(args[1]);
        out.mkdirs();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".png"));
        if (files == null) return;
        Arrays.sort(files);
        for (File f : files) {
            BufferedImage bi = ImageIO.read(f);
            int w = bi.getWidth(), h = bi.getHeight();
            int[] argb = bi.getRGB(0, 0, w, h, null, 0, w);
            Img src = new Img(w, h, argb);

            DocQuad.P[] q = DocQuad.find(src);
            double skew = Skew.detectAngle(src);
            System.out.printf(Locale.US,
                    "%s  quad=%s skew=%.2f%n", f.getName(),
                    q == null ? "null" : Arrays.toString(q), skew);

            Processor.Options o = new Processor.Options();
            long t0 = System.currentTimeMillis();
            Img res = Processor.process(src, o);
            long ms = System.currentTimeMillis() - t0;
            write(res, new File(out, f.getName()));
            System.out.printf(Locale.US, "   -> %dx%d  %.1fs%n", res.w, res.h, ms / 1000.0);

            // 覆盖三种颜色模式
            for (int mode = 1; mode <= 2; mode++) {
                o = new Processor.Options();
                o.colorMode = mode;
                Img r2 = Processor.process(src, o);
                write(r2, new File(out, f.getName().replace(".png", "_mode" + mode + ".png")));
            }
        }
    }

    private static void write(Img im, File f) throws Exception {
        BufferedImage bo = new BufferedImage(im.w, im.h, BufferedImage.TYPE_INT_ARGB);
        bo.setRGB(0, 0, im.w, im.h, im.px, 0, im.w);
        ImageIO.write(bo, "png", f);
    }
}
