# -*- coding: utf-8 -*-
"""打包裁剪规则：在保证功能的前提下剔除 exe 里用不到的文件。

被 build_exe.spec 与 selftest_exe.spec 共用，只影响打包内容，不改业务代码。
"""
import re

# 按打包后的目标路径匹配（统一把反斜杠换成 /）
DROP_PATTERNS = [
    # --- OpenCV：只留图像处理，去掉视频编解码 ---
    r'^cv2/opencv_videoio_ffmpeg.*\.dll$',
    # --- Pillow：AVIF 不在支持格式内；_imagingtk 仅给 Tk 用 ---
    r'^PIL/_avif',
    r'^PIL/_imagingtk',
    # --- Qt：界面只用 Core/Gui/Widgets，去掉网络、SVG、翻译与多余插件 ---
    r'^PySide6/opengl32sw\.dll$',
    r'^PySide6/Qt6Network\.dll$',
    r'^PySide6/QtNetwork\.pyd$',
    r'^PySide6/Qt6Svg\.dll$',
    r'^PySide6/plugins/tls/',
    r'^PySide6/plugins/networkinformation/',
    r'^PySide6/plugins/imageformats/',
    r'^PySide6/plugins/iconengines/',
    r'^PySide6/plugins/platforms/(?!qwindows\.dll$)',  # 只保留 Windows 平台插件
    r'^PySide6/translations/(?!qtbase_zh_CN\.qm$)',   # 只留简体中文翻译
    # --- 注意：libx265 不能删。虽然它名义上是 HEIC 编码器，但 pillow-heif 的
    #     libheif 在加载时就依赖它，删掉会导致 import pillow_heif 失败、HEIC 无法解码
    #     （已实测，见 _selftest_log.txt）---
    # --- OpenSSL：全程离线，无网络/TLS 调用 ---
    r'^libssl-3.*\.dll$',
    r'^libcrypto-3-x64\.dll$',   # 来自外部 PATH 的那份，Python 自带 libcrypto-3.dll 保留给 hashlib
    r'^_ssl\.pyd$',
]
_RX = [re.compile(p) for p in DROP_PATTERNS]


def keep(name):
    n = name.replace('\\', '/')
    return not any(r.search(n) for r in _RX)


def trim(toc):
    """过滤 PyInstaller TOC（binaries / datas），返回保留项列表。"""
    return [entry for entry in toc if keep(entry[0])]
