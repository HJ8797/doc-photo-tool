import com.hj.docscan.core.*;

import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Locale;

/**
 * 画质重做对照：生成模拟手机文档大图，量化「旧做法（降分辨率 + 4:2:0）」
 * 与「重做后（全分辨率 + 4:4:4 + 目标体积/SSIM 双约束）」的差异。
 */
public class QualityCompare {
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
        dir.mkdirs();
        double ratio = args.length > 1 ? Double.parseDouble(args[1]) : 0.25;
        double minSsim = 0.95;
        int[][] sizes = {{2600, 3500}, {2200, 3000}, {2800, 3800}};
        String[] names = {"A_白纸黑字", "B_彩色印章", "C_阴影低对比"};
        String tag = String.valueOf((int) (ratio * 100));
        StringBuilder report = new StringBuilder();
        report.append("画质重做对照报告（桌面 JVM 量化）\n");
        report.append("目标体积 = 原图 " + tag + "%，SSIM 硬下限 0.95；旧做法模拟：长边砍到 2000 + JPEG q82(4:2:0)\n");
        report.append(String.format("%-16s %-9s %-9s %-9s %-9s %-9s %-9s %-9s %-9s %-9s%n",
                "样本", "原图长边", "旧长边", "新长边", "旧体积", "新体积", "旧还原SSIM", "新还原SSIM", "旧编码SSIM", "新编码SSIM"));
        report.append("----------------------------------------------------------------------------------------------------------------\n");

        BufferedImage[] thumbs = new BufferedImage[sizes.length * 2];
        int ti = 0;
        for (int s = 0; s < sizes.length; s++) {
            int w = sizes[s][0], h = sizes[s][1];
            BufferedImage bi = makeSample(w, h, s);
            File origFile = new File(dir, "src_" + s + ".jpg");
            writeJpeg420(bi, origFile, 0.95f);
            long origBytes = origFile.length();

            BufferedImage readBack = ImageIO.read(origFile);
            Img src = toImg(readBack);

            // ---- 旧做法 ----
            Img oldIdeal = Img.resizeLanczosByLongSide(src, 2000);
            BufferedImage oldBi = toBuffered(oldIdeal);
            File oldFile = new File(dir, "out_" + s + "_old_" + tag + ".jpg");
            writeJpeg420(oldBi, oldFile, 0.82f);
            Img oldBack = DEC.decode(java.nio.file.Files.readAllBytes(oldFile.toPath()));
            double oldSsim = Quality.ssim(oldIdeal, oldBack);
            double oldPsnr = Quality.psnr(oldIdeal, oldBack);
            // 「还原 SSIM」：把输出放大回原图尺寸后与原图比对，直接反映不可逆的分辨率损失
            double oldRestore = Quality.ssim(src, Img.resizeLanczos(oldBack, src.w, src.h));

            // ---- 重做后 ----
            Processor.Options o = new Processor.Options();
            o.longSide = 0;
            Img full = Processor.process(src, o);
            long target = (long) (origBytes * ratio);
            QualityFit.Result r = QualityFit.solve(full, target, minSsim, 1000, DEC, 18);
            File newFile = new File(dir, "out_" + s + "_new_" + tag + ".jpg");
            double newSsim = -1, newPsnr = -1, newRestore = -1;
            int newSide = -1;
            long newBytes = -1;
            if (r != null) {
                try (java.io.FileOutputStream fo = new java.io.FileOutputStream(newFile)) {
                    fo.write(r.data);
                }
                newSsim = r.ssim; newPsnr = r.psnr; newSide = r.longSide; newBytes = r.data.length;
                Img newBack = DEC.decode(r.data);
                if (newBack != null) newRestore = Quality.ssim(src, Img.resizeLanczos(newBack, src.w, src.h));
            }

            report.append(String.format(Locale.US,
                    "%-16s %-9d %-9d %-9d %-9s %-9s %-10.4f %-10.4f %-10.4f %-10.4f%n",
                    names[s], Math.max(w, h), 2000, newSide,
                    kb(oldFile.length()), kb(newBytes), oldRestore, newRestore, oldSsim, newSsim));
            report.append(String.format(Locale.US,
                    "    └ 目标=%s  旧PSNR=%.2f  新PSNR=%.2f  新q=%d  新达标=%s  新试验=%d  分辨率保留=%.0f%%%n",
                    kb(target), oldPsnr, newPsnr, r == null ? -1 : r.quality,
                    r != null && r.targetMet, r == null ? 0 : r.trials,
                    newSide > 0 ? 100.0 * newSide / Math.max(w, h) : 0));

            thumbs[ti++] = thumb(ImageIO.read(oldFile), 320);
            thumbs[ti++] = r != null ? thumb(ImageIO.read(newFile), 320) : new BufferedImage(320, 320, BufferedImage.TYPE_INT_RGB);
        }
        report.append("\n说明：\n");
        report.append("· 还原 SSIM = 输出放大回原图尺寸后与原图的 SSIM，直接反映不可逆的分辨率/细节损失（越高越好）；\n");
        report.append("· 编码 SSIM = 相对「同尺寸理想 Lanczos 缩放图」的编码/重采样损失；\n");
        report.append("· 旧做法靠砍分辨率 + 4:2:0 换小体积，还原 SSIM 明显偏低；\n");
        report.append("· 重做后优先保留原分辨率，靠 4:4:4 编码去冗余；SSIM 不达 0.95 一律拒绝输出，\n");
        report.append("  目标体积确实做不到时如实标记「达标=false」，绝不偷偷降质。\n");
        java.nio.file.Files.write(new File(dir, "画质重做对照结果_" + tag + ".txt").toPath(),
                report.toString().getBytes("UTF-8"));
        System.out.print(report);

        // 对照图：每个样本一行，左旧右新
        int cellW = 340, cellH = 360;
        BufferedImage canvas = new BufferedImage(cellW * 2, cellH * sizes.length, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        g.setFont(new Font("SansSerif", Font.BOLD, 16));
        for (int i = 0; i < sizes.length; i++) {
            int y = i * cellH;
            g.setColor(new Color(27, 58, 99));
            g.drawString(names[i] + "  旧做法 (2000px / 4:2:0)", 10, y + 20);
            g.drawString(names[i] + "  重做后 (保质缩小)", cellW + 10, y + 20);
            g.drawImage(thumbs[i * 2], 10, y + 30, null);
            g.drawImage(thumbs[i * 2 + 1], cellW + 10, y + 30, null);
        }
        g.dispose();
        ImageIO.write(canvas, "png", new File(dir, "画质重做对照图_" + tag + ".png"));
    }

    private static String kb(long b) { return b < 0 ? "—" : String.format(Locale.US, "%.0fKB", b / 1024.0); }

    private static BufferedImage makeSample(int w, int h, int kind) {
        BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = bi.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(248, 247, 242));
        g.fillRect(0, 0, w, h);
        // 轻微纸面明暗不均（模拟拍摄光照）
        for (int y = 0; y < h; y += 4) {
            float t = y / (float) h;
            int v = (int) (248 - (kind == 2 ? 38 : 14) * t);
            g.setColor(new Color(v, v - 2, v - 6));
            g.fillRect(0, y, w, 4);
        }
        g.setColor(new Color(28, 30, 34));
        g.setFont(new Font("Serif", Font.PLAIN, Math.max(20, w / 42)));
        int lineH = Math.max(46, h / 46);
        int y = lineH * 2;
        int idx = 0;
        while (y < h - lineH) {
            g.setColor(new Color(28, 30, 34, 220));
            g.drawString(String.format("%02d  DOCUMENT SCAN QUALITY TEST  ABCDEFG 1234567890  %.3f", idx, idx * 0.137),
                    w / 14, y);
            // 细线表格，检验走样与摩尔纹
            g.setColor(new Color(90, 95, 105, 150));
            g.drawLine(w / 14, y + 8, w - w / 14, y + 8);
            y += lineH; idx++;
        }
        if (kind == 1) {   // 红色印章：检验 4:2:0 色度抽样
            g.setColor(new Color(205, 30, 40, 210));
            g.setStroke(new BasicStroke(Math.max(8, w / 260)));
            g.drawOval(w * 62 / 100, h * 68 / 100, w / 5, w / 5);
            g.setFont(new Font("Serif", Font.BOLD, w / 22));
            g.drawString("APPROVED", w * 63 / 100, h * 76 / 100);
            g.setColor(new Color(20, 70, 180, 190));
            g.drawString("BLUE INK NOTE", w / 14, h * 84 / 100);
        }
        if (kind == 2) {   // 噪点，检验高压缩伪影
            java.util.Random rnd = new java.util.Random(7);
            for (int i = 0; i < w * h / 90; i++) {
                int x = rnd.nextInt(w), yy = rnd.nextInt(h);
                int v = 190 + rnd.nextInt(50);
                bi.setRGB(x, yy, new Color(v, v, v).getRGB());
            }
        }
        g.dispose();
        return bi;
    }

    private static void writeJpeg420(BufferedImage bi, File f, float quality) throws Exception {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
        ImageWriteParam p = writer.getDefaultWriteParam();
        p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        p.setCompressionQuality(quality);
        try (ImageOutputStream os = ImageIO.createImageOutputStream(f)) {
            writer.setOutput(os);
            writer.write(null, new javax.imageio.IIOImage(bi, null, null), p);
        }
        writer.dispose();
    }

    private static Img toImg(BufferedImage bi) {
        int w = bi.getWidth(), h = bi.getHeight();
        int[] px = bi.getRGB(0, 0, w, h, null, 0, w);
        for (int i = 0; i < px.length; i++) px[i] |= 0xff000000;
        return new Img(w, h, px);
    }

    private static BufferedImage toBuffered(Img im) {
        BufferedImage b = new BufferedImage(im.w, im.h, BufferedImage.TYPE_INT_RGB);
        b.setRGB(0, 0, im.w, im.h, im.px, 0, im.w);
        return b;
    }

    private static BufferedImage thumb(BufferedImage src, int cw) {
        double k = Math.min(cw / (double) src.getWidth(), cw / (double) src.getHeight());
        int nw = Math.max(1, (int) (src.getWidth() * k)), nh = Math.max(1, (int) (src.getHeight() * k));
        BufferedImage b = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(src, 0, 0, nw, nh, null);
        g.dispose();
        return b;
    }
}
