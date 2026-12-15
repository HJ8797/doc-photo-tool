# -*- coding: utf-8 -*-
"""生成算法对照用合成样本：模拟斜拍文档照片。"""
import os
import cv2
import numpy as np

OUT = r'F:/WorkBuddy/DocPhotoScanAndroid/tools/samples'
os.makedirs(OUT, exist_ok=True)
rng = np.random.default_rng(20261215)

W, H = 1400, 1800          # 拍摄背景尺寸
DW, DH = 1000, 1400        # 文档尺寸


def make_doc():
    """白纸文档：边框、标题条、多行文字条。"""
    d = np.full((DH, DW, 3), 248, np.uint8)
    cv2.rectangle(d, (55, 55), (DW - 55, DH - 55), (205, 205, 205), 2)
    cv2.rectangle(d, (120, 130), (DW - 120, 168), (35, 35, 40), -1)
    cv2.rectangle(d, (120, 195), (520, 207), (80, 80, 85), -1)
    y = 260
    while y < DH - 130:
        ln = int(DW * 0.52 * rng.uniform(0.45, 1.0))
        cv2.rectangle(d, (120, y), (min(120 + ln, DW - 120), y + 11), (32, 32, 38), -1)
        if rng.random() < 0.22:
            cv2.rectangle(d, (120, y + 20), (120 + int(ln * 0.6), y + 27), (70, 70, 75), -1)
        y += 38
    # 纸张轻微纹理
    noise = rng.normal(0, 2.0, (DH, DW, 1))
    d = np.clip(d.astype(np.float32) + noise, 0, 255).astype(np.uint8)
    return d


def background():
    bg = np.zeros((H, W, 3), np.uint8)
    for y in range(H):
        v = 72 + int(18 * y / H)
        bg[y, :] = (v + 8, v + 4, v)
    return bg


def rotate_bound(img, angle):
    h, w = img.shape[:2]
    m = cv2.getRotationMatrix2D((w / 2.0, h / 2.0), angle, 1.0)
    cos, sin = abs(m[0, 0]), abs(m[0, 1])
    nw, nh = int(h * sin + w * cos), int(h * cos + w * sin)
    m[0, 2] += nw / 2 - w / 2
    m[1, 2] += nh / 2 - h / 2
    return cv2.warpAffine(img, m, (nw, nh), flags=cv2.INTER_CUBIC,
                          borderMode=cv2.BORDER_REPLICATE)


def compose(doc, angle=0.0, quad=None, shadow=False, yellow=False, low=False):
    bg = background()
    if quad is not None:
        # 透视：把文档矩形映射到梯形
        src = np.float32([[0, 0], [DW - 1, 0], [DW - 1, DH - 1], [0, DH - 1]])
        dst = np.float32(quad)
        m = cv2.getPerspectiveTransform(src, dst)
        warped = cv2.warpPerspective(doc, m, (W, H), flags=cv2.INTER_CUBIC,
                                     borderMode=cv2.BORDER_CONSTANT, borderValue=(0, 0, 0))
        mask = cv2.warpPerspective(np.full((DH, DW), 255, np.uint8), m, (W, H))
        bg[mask > 128] = warped[mask > 128]
        out = bg
    else:
        d = rotate_bound(doc, angle) if angle else doc
        x = (W - d.shape[1]) // 2
        y = (H - d.shape[0]) // 2
        # 保证居中且能放下
        if d.shape[1] > W or d.shape[0] > H:
            k = min((W - 40) / d.shape[1], (H - 40) / d.shape[0])
            d = cv2.resize(d, None, fx=k, fy=k, interpolation=cv2.INTER_AREA)
            x, y = (W - d.shape[1]) // 2, (H - d.shape[0]) // 2
        roi = bg[y:y + d.shape[0], x:x + d.shape[1]]
        roi[:] = d
        out = bg
    out = out.astype(np.float32)
    if shadow:
        grad = np.ones((H, W, 1), np.float32)
        grad[:, :, 0] = np.linspace(0.62, 1.0, W)[None, :]
        out *= grad
    if yellow:
        out[:, :, 0] *= 0.82       # 蓝通道降低 → 偏黄
        out[:, :, 1] *= 0.96
    if low:
        out = (out - 128) * 0.55 + 108
        out += rng.normal(0, 6, out.shape)
    out = np.clip(out, 0, 255).astype(np.uint8)
    return out


doc = make_doc()
items = {
    '01_flat.png': dict(),
    '02_skew_pos7.png': dict(angle=7.0),
    '03_skew_neg9.png': dict(angle=-9.0),
    '04_perspective.png': dict(quad=[[300, 190], [1100, 240], [1230, 1600], [170, 1540]]),
    '05_yellow_shadow.png': dict(angle=4.0, shadow=True, yellow=True),
    '06_low_contrast.png': dict(angle=-3.0, low=True),
}
for name, kw in items.items():
    img = compose(doc, **kw)
    cv2.imwrite(os.path.join(OUT, name), img)
    print(name, img.shape)
print('samples ->', OUT)
