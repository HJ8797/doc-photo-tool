package com.hj.docscan.core;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 流式多页 PDF 组装：把 JPEG 字节以 /DCTDecode 直接嵌入页面，
 * 不做任何二次编码，与桌面版 pdfout.py 同一路线。
 *
 * <p>页面为精确 A4 纵向（210×297mm），图片等比居中、四周留 10mm 白边，
 * 只缩小、不放大。纯 Java 实现，不依赖 Android 与第三方 PDF 库。
 */
public final class PdfWriter implements Closeable {
    private static final double A4_W = 595.2756, A4_H = 841.8898;
    private static final double MARGIN = 28.3465;    // 10 mm
    private static final byte[] HEAD = new byte[]{
            '%','P','D','F','-','1','.','4','\n','%',
            (byte)0xE2,(byte)0xE3,(byte)0xCF,(byte)0xD3,'\n'};

    private final OutputStream out;
    private final List<Long> offsets = new ArrayList<>();   // 1-based
    private final List<Integer> pageObjs = new ArrayList<>();
    private int next = 1;
    private final int catalogObj, pagesObj;
    private long written = 0;
    private boolean closed = false;

    public PdfWriter(OutputStream out) throws IOException {
        this.out = out;
        catalogObj = alloc();
        pagesObj = alloc();
        raw(HEAD);
    }

    private int alloc() {
        int n = next++;
        offsets.add(0L);
        return n;
    }

    private void raw(byte[] b) throws IOException {
        out.write(b);
        written += b.length;
    }

    private void ascii(String s) throws IOException {
        raw(s.getBytes(StandardCharsets.ISO_8859_1));
    }

    private void obj(int num, byte[] body) throws IOException {
        offsets.set(num - 1, written);
        ascii(num + " 0 obj\n");
        raw(body);
        ascii("\nendobj\n");
    }

    /** 追加一页：jpeg 为已优化编码的 JPEG 字节，imgW/imgH 为其像素尺寸。 */
    public int addPage(byte[] jpeg, int imgW, int imgH) throws IOException {
        if (imgW <= 0 || imgH <= 0 || jpeg == null || jpeg.length == 0) {
            throw new IllegalArgumentException("无效页面图像");
        }
        int imgObj = alloc(), contentObj = alloc(), pageObj = alloc();
        double availW = A4_W - 2 * MARGIN, availH = A4_H - 2 * MARGIN;
        double k = Math.min(Math.min(availW / imgW, availH / imgH), 1.0);
        double w = imgW * k, h = imgH * k;
        double x = (A4_W - w) / 2.0, y = (A4_H - h) / 2.0;

        ByteArrayOutputStream head = new ByteArrayOutputStream();
        String hstr = "<< /Type /XObject /Subtype /Image /Width " + imgW + " /Height " + imgH
                + " /ColorSpace /DeviceRGB /BitsPerComponent 8 "
                + "/Filter /DCTDecode /Length " + jpeg.length + " >>\nstream\n";
        head.write(hstr.getBytes(StandardCharsets.ISO_8859_1));
        head.write(jpeg);
        head.write("\nendstream".getBytes(StandardCharsets.ISO_8859_1));
        obj(imgObj, head.toByteArray());

        String cs = String.format(java.util.Locale.US,
                "q %.4f 0 0 %.4f %.4f %.4f cm /Im0 Do Q\n", w, h, x, y);
        ByteArrayOutputStream cbody = new ByteArrayOutputStream();
        cbody.write(("<< /Length " + cs.length() + " >>\nstream\n").getBytes(StandardCharsets.ISO_8859_1));
        cbody.write(cs.getBytes(StandardCharsets.ISO_8859_1));
        cbody.write("endstream".getBytes(StandardCharsets.ISO_8859_1));
        obj(contentObj, cbody.toByteArray());

        String pbody = String.format(java.util.Locale.US,
                "<< /Type /Page /Parent %d 0 R /MediaBox [0 0 %.4f %.4f] "
                        + "/Resources << /XObject << /Im0 %d 0 R >> >> /Contents %d 0 R >>",
                pagesObj, A4_W, A4_H, imgObj, contentObj);
        obj(pageObj, pbody.getBytes(StandardCharsets.ISO_8859_1));
        pageObjs.add(pageObj);
        return pageObjs.size();
    }

    public int pageCount() { return pageObjs.size(); }

    @Override
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        if (pageObjs.isEmpty()) throw new IOException("没有可导出的页面");
        StringBuilder kids = new StringBuilder();
        for (int p : pageObjs) {
            if (kids.length() > 0) kids.append(' ');
            kids.append(p).append(" 0 R");
        }
        obj(pagesObj, ("<< /Type /Pages /Kids [" + kids + "] /Count "
                + pageObjs.size() + " >>").getBytes(StandardCharsets.ISO_8859_1));
        obj(catalogObj, ("<< /Type /Catalog /Pages " + pagesObj + " 0 R >>")
                .getBytes(StandardCharsets.ISO_8859_1));

        long xref = written;
        int size = next;
        ascii("xref\n0 " + size + "\n");
        ascii("0000000000 65535 f \n");
        for (int i = 1; i < size; i++) {
            ascii(String.format(java.util.Locale.US, "%010d 00000 n \n", offsets.get(i - 1)));
        }
        ascii(String.format(java.util.Locale.US,
                "trailer\n<< /Size %d /Root %d 0 R >>\nstartxref\n%d\n%%%%EOF\n",
                size, catalogObj, xref));
        out.flush();
    }
}
