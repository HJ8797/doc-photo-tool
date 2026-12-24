package com.hj.docscan;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Size;

import com.hj.docscan.core.Img;
import com.hj.docscan.core.JpegEncoder;

import java.io.ByteArrayOutputStream;

/**
 * Android 侧图像编解码。
 *
 * <p>重做要点：
 * <ul>
 *   <li>不再在解码阶段用 {@code setTargetSize} 把原图直接压到输出长边（旧版质量差的主因）；
 *       全分辨率解码，只有超过内存硬上限时才做一次受控的中间缩放；</li>
 *   <li>需要缩小显示/输出时，一律走 {@link Img#resizeLanczosByLongSide} 的高质量 Lanczos3；</li>
 *   <li>JPG 走 {@link JpegEncoder} 的 4:2:0 + 动态 Huffman 优化编码，PNG 为无损。</li>
 * </ul>
 */
public final class ImageIo {
    private ImageIo() {}

    /**
     * 读取 URI 为纯 Java 图像。
     *
     * @param maxSide 期望长边上限，<=0 表示不主动缩放（仍受内存硬上限约束）
     */
    public static Img decode(Context ctx, Uri uri, int maxSide) throws Exception {
        ImageDecoder.Source src = ImageDecoder.createSource(ctx.getContentResolver(), uri);
        final long hard = hardPixelCap();
        Bitmap bm = ImageDecoder.decodeBitmap(src, (decoder, info, s) -> {
            Size sz = info.getSize();
            int w = sz.getWidth(), h = sz.getHeight();
            long px = (long) w * h;
            // 只有超大图才让系统先降到"安全中间尺寸"；随后仍由我们做最终 Lanczos 缩放
            int desired = maxSide > 0 ? (int) (maxSide * 1.5) : 0;
            boolean tooBig = px > hard;
            boolean previewHeavy = desired > 0 && Math.max(w, h) > desired && px > hard / 3;
            if (tooBig || previewHeavy) {
                double k = tooBig ? Math.sqrt((double) hard / px) : 1.0;
                if (desired > 0 && Math.max(w, h) * k > desired) k = desired / (double) Math.max(w, h);
                if (k < 1.0) {
                    decoder.setTargetSize(Math.max(1, (int) Math.round(w * k)),
                            Math.max(1, (int) Math.round(h * k)));
                }
            }
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
        Img im = bitmapToImg(bm);
        bm.recycle();
        if (maxSide > 0 && Math.max(im.w, im.h) > maxSide) {
            im = Img.resizeLanczosByLongSide(im, maxSide);
        }
        return im;
    }

    /** 内存硬上限：每像素按 4B 的 int[] + 4B 的 Bitmap 并留 4 倍余量估算。 */
    private static long hardPixelCap() {
        long mem = Runtime.getRuntime().maxMemory();
        long cap = mem / 16;
        if (cap < 4_000_000L) cap = 4_000_000L;        // 至少 400 万像素
        if (cap > 40_000_000L) cap = 40_000_000L;      // 最多 4000 万像素
        return cap;
    }

    private static Img bitmapToImg(Bitmap bm) {
        int w = bm.getWidth(), h = bm.getHeight();
        int[] px = new int[w * h];
        bm.getPixels(px, 0, w, 0, 0, w, h);
        // 去掉可能的透明通道，保证 0xAARRGGBB
        for (int i = 0; i < px.length; i++) px[i] |= 0xff000000;
        return new Img(w, h, px);
    }

    public static Bitmap toBitmap(Img im) {
        return Bitmap.createBitmap(im.px, im.w, im.h, Bitmap.Config.ARGB_8888);
    }

    /** 解码 JPEG 字节流（供质量求解器计算 SSIM）。 */
    public static Img decodeJpeg(byte[] data) {
        Bitmap bm = BitmapFactory.decodeByteArray(data, 0, data.length);
        if (bm == null) return null;
        Img im = bitmapToImg(bm);
        bm.recycle();
        return im;
    }

    /** QualityFit 的解码器实现。 */
    public static final com.hj.docscan.core.QualityFit.Decoder FIT_DECODER = ImageIo::decodeJpeg;

    /**
     * 压缩输出。fmt: 0=JPG(4:2:0 优化)、1=PNG(无损)。
     * quality 仅对 JPG 有效。
     */
    public static byte[] compress(Img im, int fmt, int quality) {
        if (fmt == 1) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            Bitmap bm = toBitmap(im);
            bm.compress(Bitmap.CompressFormat.PNG, 100, bos);
            bm.recycle();
            return bos.toByteArray();
        }
        return JpegEncoder.encode(im, quality);
    }

    /** 取得显示名与字节数（失败时给默认值）。 */
    public static String[] meta(Context ctx, Uri uri) {
        String name = "照片";
        long size = 0;
        try {
            android.database.Cursor c = ctx.getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int si = c.getColumnIndex(OpenableColumns.SIZE);
                if (c.moveToFirst()) {
                    if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni);
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si);
                }
                c.close();
            }
        } catch (Exception ignored) { }
        return new String[]{name, String.valueOf(size)};
    }

    public static String fmtSize(long bytes) {
        if (bytes <= 0) return "—";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.0f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / 1024.0 / 1024.0);
    }

    public static ContentResolver resolver(Context ctx) { return ctx.getContentResolver(); }
}
