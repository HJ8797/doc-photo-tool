# -*- coding: utf-8 -*-
"""桌面版对照：用 imageproc.py 处理同样本，计算量化指标并生成对照表。"""
import os
import sys
import cv2
import numpy as np
from PIL import Image

sys.path.insert(0, r'F:/WorkBuddy/DocPhotoTool')
import imageproc as ip

SAMPLES = r'F:/WorkBuddy/DocPhotoScanAndroid/tools/samples'
JAVA_OUT = r'F:/WorkBuddy/DocPhotoScanAndroid/tools/_java_out'
PY_OUT = r'F:/WorkBuddy/DocPhotoScanAndroid/tools/_py_out'
os.makedirs(PY_OUT, exist_ok=True)

OPTS = dict(perspective=True, auto_rotate=True, manual_angle=0.0,
            auto_exposure=True, brightness=0, contrast=0, sharpen=0.6,
            color_mode='color', long_side=2000, quality=82, fmt='jpg')


def metrics(img, jpg_path):
    g = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY) if img.ndim == 3 else img
    lap = cv2.Laplacian(g, cv2.CV_64F).var()
    ip.save_image(img, jpg_path, quality=82, fmt='jpg')
    return dict(
        size='%dx%d' % (img.shape[1], img.shape[0]),
        long=max(img.shape[:2]),
        lum=round(float(g.mean()), 1),
        sharp=round(float(lap), 1),
        skew=round(ip.detect_skew_angle(img), 2),
        jpg_kb=round(os.path.getsize(jpg_path) / 1024, 1),
    )


rows = []
for name in sorted(os.listdir(SAMPLES)):
    if not name.endswith('.png'):
        continue
    path = os.path.join(SAMPLES, name)
    src = ip.load_image(path)
    out = ip.process_image(src, OPTS)
    ip.save_image(out, os.path.join(PY_OUT, name), fmt='png')
    py = metrics(out, os.path.join(PY_OUT, name.replace('.png', '.jpg')))
    jpath = os.path.join(JAVA_OUT, name)
    jpg = metrics(ip.load_image(jpath), os.path.join(JAVA_OUT, name.replace('.png', '.jpg')))
    rows.append((name, py, jpg))

lines = []
lines.append('%-24s %10s %8s %9s %8s %9s | %10s %8s %9s %8s %9s' %
             ('样本', 'PY尺寸', 'PY亮度', 'PY锐度', 'PY斜角', 'PY体积KB',
              'JAVA尺寸', 'JAVA亮度', 'JAVA锐度', 'JAVA斜角', 'JAVA体积KB'))
lines.append('-' * 130)
for name, py, jp in rows:
    lines.append('%-24s %10s %8s %9s %8s %9s | %10s %8s %9s %8s %9s' %
                 (name, py['size'], py['lum'], py['sharp'], py['skew'], py['jpg_kb'],
                  jp['size'], jp['lum'], jp['sharp'], jp['skew'], jp['jpg_kb']))
lines.append('')
lines.append('说明：斜角为处理后残余整体倾斜（越接近 0 越好）；锐度为拉普拉斯方差（越高文字越锐）；体积为 quality=82 的 JPG。')
txt = '\n'.join(lines)
print(txt)
open(r'F:/WorkBuddy/DocPhotoScanAndroid/tools/对照结果.txt', 'w', encoding='utf-8').write(txt + '\n')

# 拼一张对照图便于目检（每个样本取 PY 与 JAVA 处理后并排缩小）
pairs = []
for name, _, _ in rows:
    a = Image.open(os.path.join(PY_OUT, name)).convert('RGB')
    b = Image.open(os.path.join(JAVA_OUT, name)).convert('RGB')
    a.thumbnail((300, 300)); b.thumbnail((300, 300))
    hh = max(a.height, b.height)
    canvas = Image.new('RGB', (a.width + b.width + 20, hh + 26), (238, 242, 248))
    canvas.paste(a, (0, 26)); canvas.paste(b, (a.width + 20, 26))
    from PIL import ImageDraw
    ImageDraw.Draw(canvas).text((4, 6), name + '  [左:桌面版  右:Java版]', fill=(30, 50, 80))
    pairs.append(canvas)
if pairs:
    cw = max(p.width for p in pairs)
    ch = sum(p.height + 8 for p in pairs)
    board = Image.new('RGB', (cw, ch), (255, 255, 255))
    y = 0
    for p in pairs:
        board.paste(p, (0, y)); y += p.height + 8
    board.save(r'F:/WorkBuddy/DocPhotoScanAndroid/tools/对照图.png')
    print('对照图已生成')
