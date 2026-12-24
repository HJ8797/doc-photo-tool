# -*- coding: utf-8 -*-
"""多页 PDF 导出：A4 纵向白底页面 + JPEG 流直嵌（DCTDecode）。

只用 Pillow 和标准库，不引入第三方 PDF 库。采用流式组装：每处理完一张
就把它编码成 JPEG 直接写入 PDF，不在内存里堆积解码后的大图，因此内存
占用与页数基本无关，体积也接近同等画质的 JPG。

页面为精确 A4（210×297mm = 595.2756×841.8898 pt），图片按比例居中、
四周留白，不会拉伸变形。
"""
import io
import os

from PIL import Image

A4_W_MM, A4_H_MM = 210.0, 297.0
MM_TO_PT = 72.0 / 25.4
A4_W_PT = A4_W_MM * MM_TO_PT
A4_H_PT = A4_H_MM * MM_TO_PT


def page_pixels(dpi=150, margin_mm=10):
    """返回 (页面宽 px, 页面高 px, 留白 px)。"""
    w = int(round(A4_W_MM / 25.4 * dpi))
    h = int(round(A4_H_MM / 25.4 * dpi))
    pad = int(round(margin_mm / 25.4 * dpi))
    return w, h, pad


def _encode_jpeg(page, quality):
    """优化 JPEG 编码：4:2:0 + optimize + progressive + MozJPEG 无损优化。"""
    buf = io.BytesIO()
    page.save(buf, format='JPEG', quality=int(quality), subsampling=2,
              optimize=True, progressive=True)
    data = buf.getvalue()
    try:
        import mozjpeg_lossless_optimization as _mlo
        data = _mlo.optimize(data)
    except Exception:
        pass
    return data


def render_page(img, quality=75, dpi=150, margin_mm=10):
    """把一张 BGR / 灰度 ndarray 渲染成 A4 白底页面，返回 JPEG 字节。

    图片按比例居中缩放（只缩小、不放大，避免无谓的模糊与体积膨胀），
    四周留 margin_mm 白边。JPEG 编码与 imageproc.save_image 同步优化。
    """
    import numpy as np
    arr = np.asarray(img)
    if arr.ndim == 2:
        pil = Image.fromarray(arr, mode='L').convert('RGB')
    else:
        pil = Image.fromarray(arr[:, :, ::-1].copy(), mode='RGB')
    w, h, pad = page_pixels(dpi, margin_mm)
    avail_w, avail_h = w - 2 * pad, h - 2 * pad
    s = min(avail_w / float(pil.width), avail_h / float(pil.height), 1.0)
    if s < 1.0:
        pil = pil.resize((max(1, int(round(pil.width * s))),
                          max(1, int(round(pil.height * s)))), Image.LANCZOS)
    page = Image.new('RGB', (w, h), (255, 255, 255))
    page.paste(pil, (pad + (avail_w - pil.width) // 2,
                     pad + (avail_h - pil.height) // 2))
    return _encode_jpeg(page, quality)


class PdfWriter:
    """流式写多页 PDF：逐页 add_page(jpeg_bytes)，最后 close() 写目录与 xref。"""

    def __init__(self, path):
        self.path = path
        self.f = open(path, 'wb')
        self.offsets = {}
        self._next = 1
        self.page_objs = []
        self.closed = False
        self.catalog_obj = self._alloc()
        self.pages_obj = self._alloc()
        self._write(b'%PDF-1.4\n%\xe2\xe3\xcf\xd3\n')

    def _alloc(self):
        n = self._next
        self._next += 1
        return n

    def _write(self, data):
        self.f.write(data)

    def _obj(self, num, body):
        self.offsets[num] = self.f.tell()
        self._write(('%d 0 obj\n' % num).encode('ascii'))
        self._write(body)
        self._write(b'\nendobj\n')

    def add_page(self, jpeg_bytes):
        """把一张 A4 页面的 JPEG 字节作为新的一页追加。"""
        with Image.open(io.BytesIO(jpeg_bytes)) as im:
            w, h = im.size
        img_obj = self._alloc()
        content_obj = self._alloc()
        page_obj = self._alloc()

        head = ('<< /Type /XObject /Subtype /Image /Width %d /Height %d '
                '/ColorSpace /DeviceRGB /BitsPerComponent 8 '
                '/Filter /DCTDecode /Length %d >>\nstream\n'
                % (w, h, len(jpeg_bytes))).encode('ascii')
        self._obj(img_obj, head + jpeg_bytes + b'\nendstream')

        # 页面画布就是整张 A4（含留白），所以图像直接铺满 MediaBox
        content = ('q %.4f 0 0 %.4f 0 0 cm /Im0 Do Q\n'
                   % (A4_W_PT, A4_H_PT)).encode('ascii')
        self._obj(content_obj,
                  ('<< /Length %d >>\nstream\n' % len(content)).encode('ascii')
                  + content + b'endstream')

        body = ('<< /Type /Page /Parent %d 0 R '
                '/MediaBox [0 0 %.4f %.4f] '
                '/Resources << /XObject << /Im0 %d 0 R >> >> '
                '/Contents %d 0 R >>'
                % (self.pages_obj, A4_W_PT, A4_H_PT,
                   img_obj, content_obj)).encode('ascii')
        self._obj(page_obj, body)
        self.page_objs.append(page_obj)

    def close(self):
        if self.closed:
            return
        self.closed = True
        try:
            if not self.page_objs:
                raise ValueError('没有可导出的页面')
            kids = ' '.join('%d 0 R' % p for p in self.page_objs)
            self._obj(self.pages_obj,
                      ('<< /Type /Pages /Kids [%s] /Count %d >>'
                       % (kids, len(self.page_objs))).encode('ascii'))
            self._obj(self.catalog_obj,
                      ('<< /Type /Catalog /Pages %d 0 R >>'
                       % self.pages_obj).encode('ascii'))
            xref = self.f.tell()
            size = self._next
            self._write(('xref\n0 %d\n' % size).encode('ascii'))
            self._write(b'0000000000 65535 f \n')
            for i in range(1, size):
                self._write(('%010d 00000 n \n' % self.offsets.get(i, 0)).encode('ascii'))
            self._write(('trailer\n<< /Size %d /Root %d 0 R >>\n'
                         'startxref\n%d\n%%%%EOF\n'
                         % (size, self.catalog_obj, xref)).encode('ascii'))
        except Exception:
            self.f.close()
            self._discard()
            raise
        self.f.close()
        if not os.path.exists(self.path) or os.path.getsize(self.path) == 0:
            raise IOError('PDF 写入失败: %s' % self.path)

    def _discard(self):
        try:
            if os.path.exists(self.path):
                os.remove(self.path)
        except Exception:
            pass

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, tb):
        if exc_type is None:
            self.close()
        else:
            try:
                self.f.close()
            except Exception:
                pass
            self._discard()


def save_pdf(images, path, quality=75, dpi=150, margin_mm=10):
    """便捷接口：把一组 BGR 图像按迭代顺序写成一个多页 PDF。

    返回 (页数, 文件字节数)。images 可为列表或生成器（支持大批量流式处理）。
    """
    writer = PdfWriter(path)
    n = 0
    try:
        for img in images:
            writer.add_page(render_page(img, quality=quality, dpi=dpi,
                                       margin_mm=margin_mm))
            n += 1
        writer.close()
    except Exception:
        writer._discard()
        raise
    return n, os.path.getsize(path)
