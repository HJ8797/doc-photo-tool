# -*- coding: utf-8 -*-
"""文档照片处理核心算法：透视矫正、倾斜校正、曝光增强、压缩。

依赖: opencv-python, numpy, Pillow, pillow-heif
"""
import os
import math
import numpy as np
import cv2

# 注册 HEIC 解码到 Pillow
try:
    import pillow_heif
    pillow_heif.register_heif_opener()
except Exception:
    pass

# MozJPEG 无损优化（可选，缺失时自动降级为纯 Pillow 优化编码）
try:
    import mozjpeg_lossless_optimization as _mlo
except Exception:
    _mlo = None

IMAGE_EXTS = {'.jpg', '.jpeg', '.png', '.heic', '.heif', '.bmp', '.webp', '.tif', '.tiff'}


def is_image(path):
    return os.path.splitext(path.lower())[1] in IMAGE_EXTS


def load_image(path, max_side=2600):
    """读取图片为 BGR numpy 数组（兼容 HEIC），超大图先缩放以控制内存。"""
    ext = os.path.splitext(path.lower())[1]
    if ext in {'.heic', '.heif'}:
        from PIL import Image
        im = Image.open(path).convert('RGB')
        if max(im.size) > max_side:
            im.thumbnail((max_side, max_side), Image.LANCZOS)
        arr = np.array(im)[:, :, ::-1].copy()
        return arr
    # PIL 优先：cv2.imread 在 Windows 下对中文路径会失败
    from PIL import Image
    try:
        im = Image.open(path).convert('RGB')
        img = np.array(im)[:, :, ::-1].copy()   # RGB -> BGR
    except Exception:
        img = cv2.imread(path, cv2.IMREAD_COLOR)
        if img is None:
            raise IOError(f"无法读取图片: {path}")
    h, w = img.shape[:2]
    if max(h, w) > max_side:
        s = max_side / float(max(h, w))
        img = cv2.resize(img, (int(w * s), int(h * s)), interpolation=cv2.INTER_AREA)
    return img


# ---------------- 文档检测与透视矫正 ----------------

def _order_points(pts):
    """把 4 个点排成 [左上, 右上, 右下, 左下]。"""
    pts = pts.astype('float32')
    s = pts.sum(axis=1)
    tl = pts[np.argmin(s)]
    br = pts[np.argmax(s)]
    diff = np.diff(pts, axis=1)
    tr = pts[np.argmin(diff)]
    bl = pts[np.argmax(diff)]
    return np.array([tl, tr, br, bl], dtype='float32')


def find_document_quad(img):
    """自动检测文档四边形，返回 4 点或 None。"""
    h, w = img.shape[:2]
    scale = 1000.0 / max(h, w)
    small = cv2.resize(img, (int(w * scale), int(h * scale)))
    gray = cv2.cvtColor(small, cv2.COLOR_BGR2GRAY)
    gray = cv2.GaussianBlur(gray, (5, 5), 0)
    # 自适应阈值拿前景，文档通常是画面中最大的矩形亮块
    thr = cv2.adaptiveThreshold(gray, 255, cv2.ADAPTIVE_THRESH_GAUSSIAN_C,
                                cv2.THRESH_BINARY, 51, 10)
    thr = cv2.copyMakeBorder(thr, 2, 2, 2, 2, cv2.BORDER_CONSTANT, value=0)
    cnts, _ = cv2.findContours(thr, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if not cnts:
        return None
    cnts = sorted(cnts, key=cv2.contourArea, reverse=True)
    for c in cnts[:8]:
        area = cv2.contourArea(c)
        if area < 0.12 * small.shape[0] * small.shape[1]:
            continue
        peri = cv2.arcLength(c, True)
        approx = cv2.approxPolyDP(c, 0.02 * peri, True)
        if len(approx) == 4:
            quad = (approx.reshape(4, 2).astype('float32') - 2) / scale
            quad[:, 0] = np.clip(quad[:, 0], 0, w - 1)
            quad[:, 1] = np.clip(quad[:, 1], 0, h - 1)
            return _order_points(quad)
    return None


def plausible_quad(quad, w, h):
    """文档四边形置信度判定，避免误检把正文裁掉或拉出畸变。"""
    if quad is None or len(quad) != 4:
        return False
    q = np.asarray(quad, dtype='float32').reshape(4, 2)
    area = abs(0.5 * np.sum(q[:, 0] * np.roll(q[:, 1], -1)
                            - np.roll(q[:, 0], -1) * q[:, 1]))
    if not (0.22 * w * h <= area <= 1.005 * w * h):
        return False
    min_edge = 0.18 * min(w, h)
    for i in range(4):
        a, b = q[i], q[(i + 1) % 4]
        if np.linalg.norm(b - a) < min_edge:
            return False
    for i in range(4):
        p, prev, nxt = q[i], q[(i + 3) % 4], q[(i + 1) % 4]
        va, vb = p - prev, nxt - p
        na, nb = np.linalg.norm(va), np.linalg.norm(vb)
        if na < 1 or nb < 1:
            return False
        deg = np.degrees(np.arccos(np.clip(np.dot(va, vb) / (na * nb), -1, 1)))
        if deg < 40 or deg > 140:
            return False
    return True


def default_quad(img):
    """返回默认裁切四角（相对坐标 [0,1]，顺序 左上/右上/右下/左下）。

    自动检测失败或置信度不足时退回整图四角，表示"不裁切"。
    """
    h, w = img.shape[:2]
    q = find_document_quad(img)
    if q is not None and plausible_quad(q, w, h):
        return [(max(0.0, min(1.0, float(x) / w)),
                 max(0.0, min(1.0, float(y) / h))) for x, y in q]
    return [(0.0, 0.0), (1.0, 0.0), (1.0, 1.0), (0.0, 1.0)]


def quad_to_pixels(quad_norm, w, h):
    """相对四角转成像素四角（numpy float32 4×2）。"""
    return np.array([[u * w, v * h] for u, v in quad_norm], dtype='float32')


def perspective_warp(img, quad, margin=8):
    """按四边形透视变换拉正成矩形。"""
    tl, tr, br, bl = quad
    wA = np.linalg.norm(br - bl)
    wB = np.linalg.norm(tr - tl)
    hA = np.linalg.norm(tr - br)
    hB = np.linalg.norm(tl - bl)
    maxW = int(max(wA, wB))
    maxH = int(max(hA, hB))
    maxW = min(maxW, 4000)
    maxH = min(maxH, 4000)
    dst = np.array([[0, 0], [maxW - 1, 0], [maxW - 1, maxH - 1], [0, maxH - 1]],
                   dtype='float32')
    M = cv2.getPerspectiveTransform(quad, dst)
    warped = cv2.warpPerspective(img, M, (maxW, maxH))
    if margin > 0:
        warped = warped[margin:warped.shape[0] - margin, margin:warped.shape[1] - margin]
    return warped


def detect_skew_angle(img):
    """用霍夫直线估计整体倾斜角（度），适合整页旋转的检测。"""
    h, w = img.shape[:2]
    scale = 900.0 / max(h, w)
    small = cv2.resize(img, (int(w * scale), int(h * scale)))
    gray = cv2.cvtColor(small, cv2.COLOR_BGR2GRAY)
    edges = cv2.Canny(gray, 50, 150, apertureSize=3)
    lines = cv2.HoughLinesP(edges, 1, np.pi / 180, threshold=80,
                            minLineLength=int(small.shape[1] * 0.18), maxLineGap=12)
    if lines is None:
        return 0.0
    angles = []
    lines = np.asarray(lines).reshape(-1, 4)  # 兼容 OpenCV 4 (N,1,4) 与 5 (N,4)
    for line in lines[:200]:
        x1, y1, x2, y2 = line
        ang = math.degrees(math.atan2(y2 - y1, x2 - x1))
        # 归一化到 -45~45
        while ang > 45: ang -= 90
        while ang < -45: ang += 90
        if abs(ang) < 15:
            angles.append(ang)
    if not angles:
        return 0.0
    return float(np.median(angles))


def rotate_image(img, angle, expand=True):
    """按角度旋转图片（正角为逆时针）。"""
    if abs(angle) < 0.01:
        return img
    h, w = img.shape[:2]
    c = (w / 2.0, h / 2.0)
    M = cv2.getRotationMatrix2D(c, angle, 1.0)
    if expand:
        cos = abs(M[0, 0]); sin = abs(M[0, 1])
        nW = int(h * sin + w * cos); nH = int(h * cos + w * sin)
        M[0, 2] += nW / 2.0 - c[0]
        M[1, 2] += nH / 2.0 - c[1]
        return cv2.warpAffine(img, M, (nW, nH), flags=cv2.INTER_CUBIC,
                              borderMode=cv2.BORDER_REPLICATE)
    return cv2.warpAffine(img, M, (w, h), flags=cv2.INTER_CUBIC,
                          borderMode=cv2.BORDER_REPLICATE)


def auto_crop_border(img, thresh=245, min_ratio=0.55):
    """旋转后裁掉大面积纯色边框（黑边/白边）。"""
    gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    mask = (gray < thresh).astype(np.uint8)
    # 先判断整体明暗：若大部分是亮背景则找亮区
    if mask.mean() > 0.6:
        mask = (gray > thresh).astype(np.uint8)
    cnts, _ = cv2.findContours(mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if not cnts:
        return img
    c = max(cnts, key=cv2.contourArea)
    x, y, cw, ch = cv2.boundingRect(c)
    if cw >= img.shape[1] * min_ratio and ch >= img.shape[0] * min_ratio:
        pad = 4
        x = max(0, x - pad); y = max(0, y - pad)
        cw = min(img.shape[1] - x, cw + 2 * pad)
        ch = min(img.shape[0] - y, ch + 2 * pad)
        return img[y:y + ch, x:x + cw]
    return img


# ---------------- 曝光与画质增强 ----------------

def enhance_exposure(img, brightness=0, contrast=0, auto=True):
    """自动白平衡 + CLAHE 对比度增强 + 手动亮度/对比度。"""
    out = img.copy()
    if auto:
        # 文档白平衡：取高光区（背景纸面）做参考，把纸面拉向纯白。
        # 比灰度世界更适合文档——平均色趋中会把白纸变成灰纸。
        f = out.astype(np.float32)
        b, g, r = f[:, :, 0], f[:, :, 1], f[:, :, 2]
        lum = 0.299 * r + 0.587 * g + 0.114 * b
        hi = lum >= np.percentile(lum, 90)   # 最亮的 10% 视为纸面背景
        if hi.sum() > 100:
            rb, rg, rr = b[hi].mean(), g[hi].mean(), r[hi].mean()
            # 纸面目标亮度固定到 235（近白），同时按通道增益抵消偏黄/偏蓝
            target = 235.0
            gains = np.clip(target / np.maximum(np.array([rb, rg, rr]), 1), 0.7, 2.5)
            f = cv2.merge([b * gains[0], g * gains[1], r * gains[2]])
            f = np.clip(f, 0, 255)
        out = f.astype(np.uint8)
        # LAB 的 L 通道做轻度 CLAHE，提亮暗部文字背景、避免颜色失真
        lab = cv2.cvtColor(out, cv2.COLOR_BGR2LAB)
        l, a, bb = cv2.split(lab)
        clahe = cv2.createCLAHE(clipLimit=1.0, tileGridSize=(16, 16))
        l2 = clahe.apply(l)
        out = cv2.cvtColor(cv2.merge([l2, a, bb]), cv2.COLOR_LAB2BGR)
    if contrast != 0:
        f = (259.0 * (contrast + 255.0)) / (255.0 * (259.0 - contrast))
        out = np.clip((out.astype(np.float32) - 128) * f + 128, 0, 255).astype(np.uint8)
    if brightness != 0:
        out = cv2.convertScaleAbs(out, alpha=1.0, beta=brightness)
    return out


def sharpen(img, amount=0.6):
    """USM 锐化，补偿压缩造成的文字发虚。"""
    if amount <= 0:
        return img
    blur = cv2.GaussianBlur(img, (0, 0), 1.2)
    return cv2.addWeighted(img, 1.0 + amount, blur, -amount, 0)


def apply_color_mode(img, mode):
    """mode: color / gray / bw。bw 用 Otsu 二值化，文件最小、文字最锐利。"""
    if mode == 'gray':
        g = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
        return cv2.cvtColor(g, cv2.COLOR_GRAY2BGR)
    if mode == 'bw':
        g = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
        g = cv2.GaussianBlur(g, (3, 3), 0)
        # 大津法自动阈值；文档背景偏脏时用自适应阈值更稳
        _, bw = cv2.threshold(g, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)
        # 若明暗不均，改用自适应阈值
        bg = float(np.mean(bw)) / 255.0
        if bg < 0.55 or bg > 0.96:
            bw = cv2.adaptiveThreshold(g, 255, cv2.ADAPTIVE_THRESH_GAUSSIAN_C,
                                       cv2.THRESH_BINARY, 31, 12)
        return cv2.cvtColor(bw, cv2.COLOR_GRAY2BGR)
    return img


def resize_by_long_side(img, long_side):
    """按长边缩放；long_side<=0 表示不缩放。"""
    if long_side <= 0:
        return img
    h, w = img.shape[:2]
    m = max(h, w)
    if m <= long_side:
        return img
    s = long_side / float(m)
    return cv2.resize(img, (int(w * s), int(h * s)), interpolation=cv2.INTER_AREA)


def _encode_jpeg_bytes(img, quality):
    """按优化后的编码参数生成 JPEG 字节（与 save_image 保持一致）。"""
    import io
    from PIL import Image
    rgb = cv2.cvtColor(img, cv2.COLOR_BGR2RGB) if img.ndim == 3 else img
    buf = io.BytesIO()
    Image.fromarray(rgb).save(buf, format='JPEG', quality=int(quality),
                              subsampling=2, optimize=True, progressive=True)
    data = buf.getvalue()
    if _mlo is not None:
        try:
            data = _mlo.optimize(data)
        except Exception:
            pass
    return data


def estimate_size_kb(img, quality=75):
    """估算 JPEG 输出体积（KB），与实际保存编码一致。"""
    try:
        return len(_encode_jpeg_bytes(img, quality)) / 1024.0
    except Exception:
        ok, buf = cv2.imencode('.jpg', img, [int(cv2.IMWRITE_JPEG_QUALITY), int(quality)])
        return len(buf.tobytes()) / 1024.0 if ok else 0


# ---------------- 主处理流程 ----------------

def process_image(img, opts):
    """按选项处理图片，返回处理后 BGR 数组。

    opts 字典:
      perspective: bool  是否自动透视矫正
      auto_rotate: bool  是否自动检测倾斜并旋正
      manual_angle: float 手动附加旋转角度（逆时针为正）
      auto_exposure: bool 自动白平衡+CLAHE
      brightness: int [-100,100]
      contrast: int [-100,100]
      sharpen: float [0,2]
      color_mode: 'color'/'gray'/'bw'
      long_side: int 长边像素上限，0=不缩放
    """
    out = img.copy()

    if opts.get('perspective', True):
        quad = opts.get('quad')
        if quad is None:
            quad = find_document_quad(out)
        if quad is not None:
            try:
                warped = perspective_warp(out, np.asarray(quad, dtype='float32'))
                if warped.size and warped.shape[0] > 100 and warped.shape[1] > 100:
                    out = warped
            except Exception:
                pass

    if opts.get('auto_rotate', True):
        ang = detect_skew_angle(out)
        # detect_skew_angle 返回直线相对水平的有符号角；图像坐标 y 向下，
        # rotate_image 正角=逆时针，把"右端下倾 +ang"拉平需逆时针转 +ang
        if abs(ang) > 0.3:
            out = rotate_image(out, ang, expand=True)
            out = auto_crop_border(out)

    ma = float(opts.get('manual_angle', 0) or 0)
    if abs(ma) > 0.01:
        out = rotate_image(out, ma, expand=True)
        out = auto_crop_border(out)

    if opts.get('auto_exposure', True):
        out = enhance_exposure(out,
                               brightness=int(opts.get('brightness', 0) or 0),
                               contrast=int(opts.get('contrast', 0) or 0),
                               auto=True)
    else:
        out = enhance_exposure(out,
                               brightness=int(opts.get('brightness', 0) or 0),
                               contrast=int(opts.get('contrast', 0) or 0),
                               auto=False)

    out = apply_color_mode(out, opts.get('color_mode', 'color'))
    sh = float(opts.get('sharpen', 0.6) or 0)
    if sh > 0:
        out = sharpen(out, sh)
    out = resize_by_long_side(out, int(opts.get('long_side', 2000) or 0))
    return out


def save_image(img, path, quality=75, fmt='jpg'):
    """保存图片，支持 jpg/png。

    用 PIL 保存：cv2.imwrite 在 Windows+OpenCV5 下对含中文/空格路径会
    静默返回 False（不抛异常），导致“提示成功但文件没写入”。PIL 无此问题。

    JPEG 编码优化：4:2:0 色度采样 + optimize + progressive + MozJPEG 无损优化，
    在保持文字清晰的前提下显著减小体积，输出仍是标准 JPEG，兼容性不变。
    """
    from PIL import Image
    if fmt.lower() == 'png':
        rgb = cv2.cvtColor(img, cv2.COLOR_BGR2RGB) if img.ndim == 3 else img
        Image.fromarray(rgb).save(path, format='PNG', compress_level=6)
    else:
        with open(path, 'wb') as f:
            f.write(_encode_jpeg_bytes(img, quality))
    if not os.path.exists(path) or os.path.getsize(path) == 0:
        raise IOError(f"图片写入失败: {path}")
